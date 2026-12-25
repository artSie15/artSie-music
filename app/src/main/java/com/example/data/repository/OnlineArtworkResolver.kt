package com.example.data.repository

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.data.local.RecentPlaysStore
import com.example.data.local.TrackDao
import com.example.data.model.HomeShelfItem
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.playback.DiagnosticLogger
import com.example.playback.PlaybackManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.net.URLEncoder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * A single cover-art search candidate fetched online from YouTube Music (YMusic).
 */
data class OnlineCoverArtResult(
    val id: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String,
    val hdUrl: String,
    val source: String = "YouTube Music"
)

/**
 * Resolves missing cover art for local tracks in priority order:
 * 1. Embedded artwork inside the audio file (MediaMetadataRetriever)
 * 2. Local folder cover image (cover.jpg, folder.jpg, album.jpg, front.jpg)
 * 3. Online match via iTunes Search API (clean artist + title + album scoring, 600x600 artwork)
 * 4. Online fallback via YouTube Music InnerTube searchSongs
 *
 * Successfully found art is cached in app-private storage (filesDir/artwork_cache)
 * and persisted directly onto the Track record in Room, RecentPlaysStore, and active PlaybackManager.
 */
class OnlineArtworkResolver(
    private val context: Context,
    private val trackDao: TrackDao,
    private val recentPlaysStore: RecentPlaysStore,
    private val playbackManager: PlaybackManager,
    private val innerTubeClient: com.example.data.remote.InnerTubeClient,
    private val http: OkHttpClient,
    private val logger: DiagnosticLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val networkSemaphore = Semaphore(2)
    private val inFlightIds = ConcurrentHashMap.newKeySet<String>()
    private val checkedMissIds = ConcurrentHashMap<String, Long>()
    private val albumArtValidityCache = ConcurrentHashMap<String, Boolean>()

    private val cacheDir: File by lazy {
        File(context.filesDir, "artwork_cache").apply { mkdirs() }
    }

    fun scheduleBackfillForTracks(tracks: List<Track>, maxPerPass: Int = 60) {
        val now = System.currentTimeMillis()
        val candidates = tracks.asSequence()
            .filter { it.sourceType == SourceType.LOCAL && !it.id.startsWith("ytm_") }
            .filter { !inFlightIds.contains(it.id) }
            .filter { (checkedMissIds[it.id]?.let { ts -> now - ts < MISS_COOLDOWN_MS } != true) }
            .filter { needsArtworkResolution(it) }
            .take(maxPerPass)
            .toList()

        if (candidates.isEmpty()) return

        candidates.forEach { track ->
            if (!inFlightIds.add(track.id)) return@forEach
            scope.launch {
                try {
                    resolveAndImbueIfMissing(track)
                } finally {
                    inFlightIds.remove(track.id)
                }
            }
        }
    }

    suspend fun resolveAndImbueIfMissing(track: Track): String? = withContext(Dispatchers.IO) {
        if (track.sourceType != SourceType.LOCAL && track.uri.startsWith("http")) {
            return@withContext null
        }
        if (isCustomUserArtwork(track.artworkUri)) {
            return@withContext track.artworkUri
        }
        if (!needsArtworkResolution(track)) {
            return@withContext null
        }

        val safeKey = safeFileKey(track.id)
        val existingUri = track.artworkUri?.trim().orEmpty()
        val isMediaStoreSharedArt = existingUri.startsWith("content://media/external/audio/albumart")
        val latestCustom = cacheDir.listFiles()
            ?.filter { it.isFile && it.length() > 512L && it.name.startsWith("custom_${safeKey}_") }
            ?.maxByOrNull { it.lastModified() }
        val hdEmbeddedCacheFile = File(cacheDir, "emb_hd_$safeKey.jpg")
        val embeddedCacheFile = File(cacheDir, "emb_$safeKey.jpg")
        val cachedFile = File(cacheDir, "art_$safeKey.jpg")
        val existingCache = listOfNotNull(latestCustom, hdEmbeddedCacheFile, embeddedCacheFile, cachedFile)
            .firstOrNull { it.exists() && it.length() > 512L }
        if (existingCache != null) {
            val fileUri = Uri.fromFile(existingCache).toString()
            imbueTrackArtwork(track.id, fileUri)
            return@withContext fileUri
        }

        // 1. Embedded artwork inside the local audio file (always preferred over shared MediaStore albumart)
        val embeddedBytes = extractEmbeddedBytes(track.uri)
        if (embeddedBytes != null && embeddedBytes.size > 512) {
            runCatching { embeddedCacheFile.writeBytes(embeddedBytes) }
            val fileUri = Uri.fromFile(embeddedCacheFile).toString()
            imbueTrackArtwork(track.id, fileUri)
            logger.log("Artwork", "Extracted embedded art for '${track.title}'")
            return@withContext fileUri
        }

        // 2. Sibling folder artwork (cover.jpg, folder.jpg, album.jpg, front.jpg)
        val folderCoverUri = findSiblingFolderCover(track)
        if (folderCoverUri != null) {
            imbueTrackArtwork(track.id, folderCoverUri)
            logger.log("Artwork", "Attached folder cover art for '${track.title}'")
            return@withContext folderCoverUri
        }

        // If MediaStore already provides a readable cover and the file has no embedded/folder art, keep it
        if (isMediaStoreSharedArt && isMediaStoreAlbumArtReadable(existingUri)) {
            checkedMissIds[track.id] = System.currentTimeMillis()
            return@withContext existingUri
        }

        // 3. Online search by title + artist (iTunes first, then YouTube Music fallback)
        val (cleanArtist, cleanTitle) = LyricsEngine.extractArtistTitleForLookup(track)
        if (!isSearchableMusicTitle(cleanTitle)) {
            checkedMissIds[track.id] = System.currentTimeMillis()
            return@withContext null
        }

        val resolvedRemoteUrl = networkSemaphore.withPermit {
            lookupArtworkOnItunes(cleanTitle, cleanArtist, track.album)
                ?: lookupArtworkOnInnerTube(cleanTitle, cleanArtist)
        }

        if (resolvedRemoteUrl.isNullOrBlank()) {
            checkedMissIds[track.id] = System.currentTimeMillis()
            return@withContext null
        }

        val downloaded = downloadImageToCache(resolvedRemoteUrl, cachedFile)
        if (downloaded != null) {
            val fileUri = Uri.fromFile(downloaded).toString()
            imbueTrackArtwork(track.id, fileUri)
            logger.log("Artwork", "Imbued online cover art for '${track.title}' (${cleanArtist.ifBlank { "auto" }})")
            return@withContext fileUri
        }

        checkedMissIds[track.id] = System.currentTimeMillis()
        null
    }

    /**
     * Upgrades Now Playing artwork to crisp HD for the active track:
     * - Local tracks with low-res Android MediaStore albumart URIs or <640px caches extract full-res
     *   embedded album art (or high-res sibling folder / 1200x1200 online art).
     * - Remote tracks with thumbnail URLs get upgraded to 1200px HD and imbued if changed.
     */
    suspend fun resolveHdForNowPlaying(track: Track): String? = withContext(Dispatchers.IO) {
        val existingUri = track.artworkUri?.trim().orEmpty()
        if (isCustomUserArtwork(existingUri)) {
            return@withContext existingUri
        }
        if (existingUri.startsWith("http")) {
            // Keep the already-cached fast artwork URL intact across DB/recents/lists so
            // covers display instantly on frame 1 and unverified upgrades (e.g. YouTube
            // maxresdefault.jpg 404s) never overwrite a working fallback URL.
            // ArtworkImage(preferHd = true) progressively upgrades to HD when available.
            return@withContext existingUri
        }
        if (track.sourceType != SourceType.LOCAL && track.uri.startsWith("http")) {
            return@withContext resolveAndImbueIfMissing(track)
        }

        val safeKey = safeFileKey(track.id)
        val hdEmbeddedFile = File(cacheDir, "emb_hd_$safeKey.jpg")
        if (hdEmbeddedFile.exists() && hdEmbeddedFile.length() > 1024L) {
            val fileUri = Uri.fromFile(hdEmbeddedFile).toString()
            if (existingUri != fileUri) imbueTrackArtwork(track.id, fileUri)
            return@withContext fileUri
        }

        val currentMinDim = measureMinImageDimension(existingUri)
        if (currentMinDim >= 720) {
            return@withContext existingUri
        }

        // Try raw embedded APIC art inside the audio file (often 1000-3000px vs MediaStore's 300px cache)
        val embeddedBytes = extractEmbeddedBytes(track.uri)
        if (embeddedBytes != null && embeddedBytes.size > 512) {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(embeddedBytes, 0, embeddedBytes.size, opts)
            val embDim = minOf(opts.outWidth, opts.outHeight)
            if (embDim > maxOf(currentMinDim, 420) || existingUri.isBlank() || existingUri.startsWith("content://media/external/audio/albumart")) {
                runCatching { hdEmbeddedFile.writeBytes(embeddedBytes) }
                if (hdEmbeddedFile.exists() && hdEmbeddedFile.length() > 512L) {
                    val fileUri = Uri.fromFile(hdEmbeddedFile).toString()
                    imbueTrackArtwork(track.id, fileUri)
                    logger.log("Artwork", "Upgraded Now Playing cover to HD embedded (${opts.outWidth}x${opts.outHeight}) for '${track.title}'")
                    return@withContext fileUri
                }
            }
        }

        // Try sibling folder cover (cover.jpg, folder.jpg, etc.)
        val folderCoverUri = findSiblingFolderCover(track)
        if (folderCoverUri != null && measureMinImageDimension(folderCoverUri) >= maxOf(currentMinDim, 640)) {
            imbueTrackArtwork(track.id, folderCoverUri)
            return@withContext folderCoverUri
        }

        // If still missing or noticeably low-res (<560px), look up 1200x1200 HD art online
        if (currentMinDim < 560) {
            val (cleanArtist, cleanTitle) = LyricsEngine.extractArtistTitleForLookup(track)
            if (isSearchableMusicTitle(cleanTitle)) {
                val cachedFile = File(cacheDir, "art_$safeKey.jpg")
                val hdUrl = networkSemaphore.withPermit {
                    lookupArtworkOnItunes(cleanTitle, cleanArtist, track.album)
                        ?: lookupArtworkOnInnerTube(cleanTitle, cleanArtist)
                }
                if (!hdUrl.isNullOrBlank()) {
                    val downloaded = downloadImageToCache(hdUrl, cachedFile)
                    if (downloaded != null) {
                        val fileUri = Uri.fromFile(downloaded).toString()
                        imbueTrackArtwork(track.id, fileUri)
                        logger.log("Artwork", "Upgraded Now Playing cover to HD online art for '${track.title}'")
                        return@withContext fileUri
                    }
                }
            }
        }

        resolveAndImbueIfMissing(track)
    }

    /**
     * Searches YouTube Music (YMusic) online for cover art candidates matching [query].
     * Deduplicates results and provides both a snappy preview thumbnail and a 1200px HD URL.
     */
    suspend fun searchCoverArtOnYMusic(query: String): Result<List<OnlineCoverArtResult>> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isBlank()) return@withContext Result.success(emptyList())
            val itemsResult = innerTubeClient.searchSongs(clean)
            itemsResult.map { items ->
                val seen = HashSet<String>()
                items.mapNotNull { item ->
                    val rawThumb = item.thumbnailUrl?.trim()?.takeIf { it.startsWith("http") }
                        ?: return@mapNotNull null
                    val hdUrl = upgradeArtworkUrlForHd(rawThumb) ?: return@mapNotNull null
                    if (!seen.add(hdUrl)) return@mapNotNull null
                    val previewUrl = upgradeArtworkUrlForPreview(rawThumb) ?: rawThumb
                    OnlineCoverArtResult(
                        id = "${item.id}_${hdUrl.hashCode()}",
                        title = item.title.ifBlank { "Untitled" },
                        artist = item.primaryArtistName.ifBlank { item.subtitle.ifBlank { "YouTube Music" } },
                        thumbnailUrl = previewUrl,
                        hdUrl = hdUrl,
                        source = "YouTube Music"
                    )
                }
            }
        }

    /**
     * Downloads the selected online cover art into app-private storage with a unique filename
     * and sets it as the song's persistent default cover art across Room, Recents, and PlaybackManager.
     */
    suspend fun setTrackCoverArtFromUrl(track: Track, imageUrl: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeKey = safeFileKey(track.id)
                val targetFile = File(cacheDir, "custom_${safeKey}_${System.currentTimeMillis()}.jpg")
                val hdUrl = upgradeArtworkUrlForHd(imageUrl) ?: imageUrl
                val downloaded: File = downloadImageToCache(hdUrl, targetFile)
                    ?: (if (hdUrl != imageUrl) downloadImageToCache(imageUrl, targetFile) else null)
                    ?: error("Could not download selected cover image")

                // Clean up previous cached covers for this track to avoid orphaned files
                cacheDir.listFiles()?.forEach { file ->
                    if (file.absolutePath != downloaded.absolutePath && (
                            file.name == "art_$safeKey.jpg" ||
                                file.name == "emb_$safeKey.jpg" ||
                                file.name == "emb_hd_$safeKey.jpg" ||
                                file.name.startsWith("custom_${safeKey}_")
                            )
                    ) {
                        runCatching { file.delete() }
                    }
                }

                val fileUri = Uri.fromFile(downloaded).toString()
                imbueTrackArtwork(track.id, fileUri)
                logger.log("Artwork", "Set custom YMusic cover art for '${track.title}'")
                fileUri
            }
        }

    /**
     * Copies a user-picked image URI (from the zero-permission Android Photo Picker) into
     * app-private cache storage and sets it as the song's persistent cover art.
     */
    suspend fun setTrackCoverArtFromUri(track: Track, imageUri: Uri): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val safeKey = safeFileKey(track.id)
                val targetFile = File(cacheDir, "custom_${safeKey}_${System.currentTimeMillis()}.jpg")
                val input = context.contentResolver.openInputStream(imageUri)
                    ?: error("Could not read selected image")
                input.use { src ->
                    targetFile.outputStream().use { dst ->
                        src.copyTo(dst)
                    }
                }
                if (!targetFile.exists() || targetFile.length() == 0L) {
                    runCatching { targetFile.delete() }
                    error("Selected image file was empty")
                }

                cacheDir.listFiles()?.forEach { file ->
                    if (file.absolutePath != targetFile.absolutePath && (
                            file.name == "art_$safeKey.jpg" ||
                                file.name == "emb_$safeKey.jpg" ||
                                file.name == "emb_hd_$safeKey.jpg" ||
                                file.name.startsWith("custom_${safeKey}_")
                            )
                    ) {
                        runCatching { file.delete() }
                    }
                }

                val fileUri = Uri.fromFile(targetFile).toString()
                imbueTrackArtwork(track.id, fileUri)
                logger.log("Artwork", "Set custom picked cover art for '${track.title}'")
                fileUri
            }
        }

    private fun isCustomUserArtwork(uriStr: String?): Boolean {
        val trimmed = uriStr?.trim().orEmpty()
        if (!trimmed.startsWith("file://") || !trimmed.contains("/custom_")) return false
        val path = runCatching { Uri.parse(trimmed).path }.getOrNull() ?: return false
        val file = File(path)
        return file.exists() && file.length() > 512L
    }

    fun evictTrackArtworkCache(trackId: String) {
        val safeKey = safeFileKey(trackId)
        runCatching {
            File(cacheDir, "art_$safeKey.jpg").delete()
            File(cacheDir, "emb_$safeKey.jpg").delete()
            File(cacheDir, "emb_hd_$safeKey.jpg").delete()
            cacheDir.listFiles()?.forEach { file ->
                if (file.name.startsWith("custom_${safeKey}_")) file.delete()
            }
        }
    }

    private fun measureMinImageDimension(uriStr: String): Int {
        if (uriStr.isBlank()) return 0
        if (uriStr.startsWith("http")) return 0
        return runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            if (uriStr.startsWith("file://")) {
                val path = Uri.parse(uriStr).path ?: return@runCatching 0
                BitmapFactory.decodeFile(path, opts)
            } else {
                context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, opts)
                }
            }
            minOf(opts.outWidth, opts.outHeight).coerceAtLeast(0)
        }.getOrDefault(0)
    }

    private fun isMediaStoreAlbumArtReadable(uriStr: String): Boolean {
        return albumArtValidityCache[uriStr] ?: runCatching {
            context.contentResolver.openInputStream(Uri.parse(uriStr))?.use { stream ->
                val buf = ByteArray(128)
                stream.read(buf) > 0
            } ?: false
        }.getOrDefault(false).also { result ->
            albumArtValidityCache[uriStr] = result
        }
    }

    private fun needsArtworkResolution(track: Track): Boolean {
        val uriStr = track.artworkUri?.trim().orEmpty()
        if (uriStr.isBlank()) return true
        if (uriStr.startsWith("http")) return false
        if (uriStr.startsWith("file://")) {
            val path = Uri.parse(uriStr).path ?: return true
            val f = File(path)
            return !(f.exists() && f.length() > 512L)
        }
        if (uriStr.startsWith("content://media/external/audio/albumart")) {
            // Always try to sync tracks using Android's shared albumart URI to their own embedded default art
            return true
        }
        return false
    }

    private suspend fun imbueTrackArtwork(trackId: String, artworkUri: String) {
        runCatching { trackDao.updateArtworkUri(trackId, artworkUri) }
        runCatching { recentPlaysStore.updateTrackArtwork(trackId, artworkUri) }
        playbackManager.updateTrackArtwork(trackId, artworkUri)
    }

    private fun extractEmbeddedBytes(trackUri: String): ByteArray? {
        if (trackUri.isBlank() || trackUri.startsWith("http") || trackUri.startsWith("ytm://") ||
            trackUri.startsWith("ia://") || trackUri.startsWith("jam://") ||
            trackUri.startsWith("sub://") || trackUri.startsWith("jf://")
        ) return null
        val retriever = MediaMetadataRetriever()
        return runCatching {
            val uri = Uri.parse(trackUri)
            when (uri.scheme) {
                "file" -> retriever.setDataSource(uri.path)
                "content" -> retriever.setDataSource(context, uri)
                else -> return@runCatching null
            }
            retriever.embeddedPicture
        }.getOrNull().also {
            runCatching { retriever.release() }
        }
    }

    private fun findSiblingFolderCover(track: Track): String? {
        val folderPath = track.folderPath.takeIf { it.isNotBlank() && it.startsWith("/") } ?: return null
        val dir = File(folderPath)
        if (!dir.exists() || !dir.isDirectory || !dir.canRead()) return null
        val candidates = listOf(
            "cover.jpg", "cover.jpeg", "cover.png",
            "folder.jpg", "folder.jpeg", "folder.png",
            "album.jpg", "front.jpg", "artwork.jpg",
            "Cover.jpg", "Folder.jpg"
        )
        for (name in candidates) {
            val f = File(dir, name)
            if (f.exists() && f.isFile && f.canRead() && f.length() > 512L) {
                return Uri.fromFile(f).toString()
            }
        }
        return null
    }

    private fun lookupArtworkOnItunes(title: String, artist: String, album: String): String? {
        val queries = buildList {
            if (artist.isNotBlank()) add("$title $artist")
            add(title)
        }.distinct()

        for (query in queries) {
            val url = runCatching {
                val enc = URLEncoder.encode(query, "UTF-8")
                val req = Request.Builder()
                    .url("https://itunes.apple.com/search?term=$enc&media=music&entity=song&limit=8")
                    .header("User-Agent", "artSong/1.0")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val body = resp.body?.string().orEmpty()
                    parseAndScoreItunesArtwork(body, title, artist, album)
                }
            }.getOrNull()
            if (!url.isNullOrBlank()) return url
        }
        return null
    }

    private suspend fun lookupArtworkOnInnerTube(title: String, artist: String): String? {
        val query = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (query.isBlank()) return null
        val items = innerTubeClient.searchSongs(query).getOrNull().orEmpty()
        return upgradeArtworkUrlForHd(pickBestInnerTubeArtwork(items, title, artist))
    }

    private fun downloadImageToCache(imageUrl: String, targetFile: File): File? {
        return runCatching {
            val req = Request.Builder()
                .url(imageUrl)
                .header("User-Agent", "artSong/1.0")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val bytes = resp.body?.bytes() ?: return@use null
                if (bytes.size < 512) return@use null
                val tmp = File(targetFile.parentFile, "${targetFile.name}.tmp")
                tmp.writeBytes(bytes)
                if (tmp.renameTo(targetFile)) targetFile else {
                    targetFile.writeBytes(bytes)
                    tmp.delete()
                    targetFile
                }
            }
        }.getOrNull()
    }

    companion object {
        private const val MISS_COOLDOWN_MS = 6 * 60 * 60 * 1000L

        private fun safeFileKey(trackId: String): String =
            trackId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)

        fun isSearchableMusicTitle(title: String): Boolean {
            val t = title.trim()
            if (t.length < 2) return false
            val lower = t.lowercase(Locale.US)
            if (lower.startsWith("voice ") || lower.startsWith("recording") || lower.startsWith("ptt-") || lower.startsWith("aud-")) {
                return false
            }
            return t.any { it.isLetter() }
        }

        private fun normalizeWords(text: String): Set<String> =
            text.lowercase(Locale.US)
                .replace(Regex("[^\\p{L}\\p{N}\\s]"), " ")
                .split(Regex("\\s+"))
                .filter { it.length >= 2 }
                .toSet()

        fun scoreMatch(
            candidateTitle: String,
            candidateArtist: String,
            candidateAlbum: String = "",
            targetTitle: String,
            targetArtist: String,
            targetAlbum: String = ""
        ): Int {
            val cTitle = candidateTitle.lowercase(Locale.US).trim()
            val tTitle = targetTitle.lowercase(Locale.US).trim()
            val cArtist = candidateArtist.lowercase(Locale.US).trim()
            val tArtist = targetArtist.lowercase(Locale.US).trim()

            var score = 0
            if (tTitle.isNotBlank() && cTitle.isNotBlank()) {
                when {
                    cTitle == tTitle -> score += 60
                    cTitle.contains(tTitle) || tTitle.contains(cTitle) -> score += 42
                    else -> {
                        val tWords = normalizeWords(tTitle)
                        val cWords = normalizeWords(cTitle)
                        val overlap = tWords.intersect(cWords).size
                        if (tWords.isNotEmpty() && overlap > 0) {
                            score += ((overlap.toFloat() / tWords.size) * 38f).toInt()
                        } else {
                            return -100
                        }
                    }
                }
            }
            if (tArtist.isNotBlank() && cArtist.isNotBlank()) {
                when {
                    cArtist == tArtist -> score += 45
                    cArtist.contains(tArtist) || tArtist.contains(cArtist) -> score += 32
                    else -> {
                        val aWords = normalizeWords(tArtist)
                        val cWords = normalizeWords(cArtist)
                        val overlap = aWords.intersect(cWords).size
                        if (overlap > 0) score += 22 else score -= 25
                    }
                }
            }
            val cleanAlbum = targetAlbum.trim().lowercase(Locale.US)
            if (cleanAlbum.isNotBlank() && cleanAlbum != "unknown album" && candidateAlbum.isNotBlank()) {
                val cAlb = candidateAlbum.lowercase(Locale.US)
                if (cAlb == cleanAlbum || cAlb.contains(cleanAlbum) || cleanAlbum.contains(cAlb)) {
                    score += 14
                }
            }
            return score
        }

        fun parseAndScoreItunesArtwork(
            jsonText: String,
            targetTitle: String,
            targetArtist: String,
            targetAlbum: String = ""
        ): String? {
            return runCatching {
                val root = Json.parseToJsonElement(jsonText).jsonObject
                val results = root["results"]?.jsonArray ?: return@runCatching null
                var bestScore = Int.MIN_VALUE
                var bestUrl: String? = null
                val minRequiredScore = if (targetArtist.isBlank()) 48 else 42

                for (elem in results) {
                    val obj = elem.jsonObject
                    val art = obj["artworkUrl100"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        .ifBlank { obj["artworkUrl60"]?.jsonPrimitive?.contentOrNull.orEmpty() }
                    if (art.isBlank()) continue
                    val candTitle = obj["trackName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val candArtist = obj["artistName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val candAlbum = obj["collectionName"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val score = scoreMatch(candTitle, candArtist, candAlbum, targetTitle, targetArtist, targetAlbum)
                    if (score >= minRequiredScore && score > bestScore) {
                        bestScore = score
                        bestUrl = art
                            .replace(Regex("100x100bb|60x60bb|30x30bb"), "1200x1200bb")
                            .replace("http://", "https://")
                    }
                }
                bestUrl
            }.getOrNull()
        }

        fun pickBestInnerTubeArtwork(
            items: List<HomeShelfItem>,
            targetTitle: String,
            targetArtist: String
        ): String? {
            if (items.isEmpty()) return null
            val minRequiredScore = if (targetArtist.isBlank()) 45 else 40
            var bestScore = Int.MIN_VALUE
            var bestUrl: String? = null
            for (item in items) {
                val art = item.thumbnailUrl?.takeIf { it.startsWith("http") } ?: continue
                val score = scoreMatch(
                    candidateTitle = item.title,
                    candidateArtist = item.primaryArtistName.ifBlank { item.subtitle },
                    targetTitle = targetTitle,
                    targetArtist = targetArtist
                )
                if (score >= minRequiredScore && score > bestScore) {
                    bestScore = score
                    bestUrl = art
                }
            }
            return upgradeArtworkUrlForHd(bestUrl)
        }

        private val googleSizeRegex = Regex("=[ws]\\d+[^?#\\s]*")
        private val ytimgVariantRegex = Regex("/(default|mqdefault|hqdefault|sddefault|hq720)\\.(jpg|webp)(\\?.*)?$", RegexOption.IGNORE_CASE)
        private val mzstaticSizeRegex = Regex("/\\d+x\\d+bb", RegexOption.IGNORE_CASE)

        fun upgradeArtworkUrlForHd(rawUrl: String?): String? {
            val trimmed = rawUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val normalized = when {
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("http://") -> "https://${trimmed.removePrefix("http://")}"
                else -> trimmed
            }
            if (!normalized.startsWith("https://")) return trimmed
            return when {
                normalized.contains("googleusercontent.com", ignoreCase = true) ||
                    normalized.contains("ggpht.com", ignoreCase = true) -> {
                    if (googleSizeRegex.containsMatchIn(normalized)) {
                        normalized.replace(googleSizeRegex, "=w1200-h1200-l95-rj")
                    } else if (!normalized.contains('=')) {
                        "$normalized=w1200-h1200-l95-rj"
                    } else {
                        normalized
                    }
                }
                normalized.contains("ytimg.com/vi", ignoreCase = true) -> {
                    normalized.replace(ytimgVariantRegex, "/maxresdefault.jpg$3")
                }
                normalized.contains("mzstatic.com", ignoreCase = true) -> {
                    normalized.replace(mzstaticSizeRegex, "/1200x1200bb")
                }
                else -> normalized
            }
        }

        fun upgradeArtworkUrlForPreview(rawUrl: String?): String? {
            val trimmed = rawUrl?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val normalized = when {
                trimmed.startsWith("//") -> "https:$trimmed"
                trimmed.startsWith("http://") -> "https://${trimmed.removePrefix("http://")}"
                else -> trimmed
            }
            if (!normalized.startsWith("https://")) return trimmed
            return when {
                normalized.contains("googleusercontent.com", ignoreCase = true) ||
                    normalized.contains("ggpht.com", ignoreCase = true) -> {
                    if (googleSizeRegex.containsMatchIn(normalized)) {
                        normalized.replace(googleSizeRegex, "=w544-h544-l90-rj")
                    } else if (!normalized.contains('=')) {
                        "$normalized=w544-h544-l90-rj"
                    } else {
                        normalized
                    }
                }
                else -> normalized
            }
        }
    }
}
