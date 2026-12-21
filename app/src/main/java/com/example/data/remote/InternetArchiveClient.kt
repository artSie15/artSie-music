package com.example.data.remote

import com.example.data.model.AudioCodec
import com.example.data.model.OpenMusicProvider
import com.example.data.model.ResolvedAudioStream
import com.example.data.model.ServerUrlValidator
import com.example.data.model.SourceTestResult
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.data.remote.OpenMusicHttpUtil.doubleVal
import com.example.data.remote.OpenMusicHttpUtil.intVal
import com.example.data.remote.OpenMusicHttpUtil.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

internal data class ArchiveSearchDoc(
    val identifier: String,
    val title: String,
    val creator: String,
    val year: Int
)

internal data class ArchiveAudioFile(
    val name: String,
    val format: String,
    val title: String,
    val artist: String,
    val album: String,
    val trackNumber: Int,
    val durationMs: Long,
    val bitrateKbps: Int,
    val codec: AudioCodec,
    val sizeBytes: Long
)

internal data class ArchiveItemMetadata(
    val identifier: String,
    val title: String,
    val creator: String,
    val year: Int,
    val primaryServer: String?,
    val backupServer: String?,
    val dir: String?,
    val audioFiles: List<ArchiveAudioFile>,
    val fetchedAtMs: Long = System.currentTimeMillis()
)

data class ArchiveTrackBundle(
    val track: Track,
    val resolved: ResolvedAudioStream? = null
)

/**
 * Official public Internet Archive Audio API client (open-licensed netlabels,
 * Creative Commons releases, public-domain audio, and Live Music Archive).
 * Requires no API key or sign-in.
 */
class InternetArchiveClient(
    sharedHttpClient: OkHttpClient
) {
    private val http: OkHttpClient = sharedHttpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val metadataCache = ConcurrentHashMap<String, ArchiveItemMetadata>()
    private val metadataSemaphore = Semaphore(4)

    suspend fun testConnection(): SourceTestResult = withContext(Dispatchers.IO) {
        val url = "$SEARCH_URL?q=${OpenMusicHttpUtil.encodeQuery("collection:netlabels")}&fl[]=identifier&rows=1&output=json"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    SourceTestResult(OpenMusicProvider.INTERNET_ARCHIVE, true, "Internet Archive is reachable.")
                } else {
                    SourceTestResult(OpenMusicProvider.INTERNET_ARCHIVE, false, "Internet Archive returned HTTP ${resp.code}.")
                }
            }
        }.getOrElse { err ->
            SourceTestResult(
                OpenMusicProvider.INTERNET_ARCHIVE,
                false,
                err.message?.take(100) ?: "Could not reach Internet Archive."
            )
        }
    }

    suspend fun searchTracks(query: String, limit: Int = 18): Result<List<ArchiveTrackBundle>> =
        withContext(Dispatchers.IO) {
            val clean = sanitizeLuceneTerm(query)
            if (clean.isEmpty()) return@withContext Result.success(emptyList())
            val lucene = "($MUSIC_COLLECTION_FILTER) AND (title:($clean) OR creator:($clean) OR subject:($clean))"
            val docs = runAdvancedSearch(lucene, sort = "downloads desc", rows = 10).getOrElse {
                return@withContext Result.failure(it)
            }
            if (docs.isEmpty()) {
                // Broaden fallback across all open audio if strict title/creator matched nothing
                val broad = "($MUSIC_COLLECTION_FILTER) AND ($clean)"
                val broadDocs = runAdvancedSearch(broad, sort = "downloads desc", rows = 8).getOrElse {
                    return@withContext Result.failure(it)
                }
                return@withContext Result.success(expandDocsToBundles(broadDocs, maxExpand = 5, maxTracksPerItem = 3, limit = limit))
            }
            Result.success(expandDocsToBundles(docs, maxExpand = 6, maxTracksPerItem = 3, limit = limit))
        }

    suspend fun getTrendingTracks(limit: Int = 16): Result<List<ArchiveTrackBundle>> =
        withContext(Dispatchers.IO) {
            val docs = runAdvancedSearch(
                luceneQuery = MUSIC_COLLECTION_FILTER,
                sort = "week desc",
                rows = 12
            ).getOrElse { return@withContext Result.failure(it) }
            Result.success(expandDocsToBundles(docs, maxExpand = 8, maxTracksPerItem = 2, limit = limit))
        }

    suspend fun getMixTracks(seedTopics: List<String>, limit: Int = 16): Result<List<ArchiveTrackBundle>> =
        withContext(Dispatchers.IO) {
            val topic = seedTopics.map(::sanitizeLuceneTerm).firstOrNull { it.isNotBlank() } ?: "ambient"
            val lucene = "($MUSIC_COLLECTION_FILTER) AND ($topic)"
            val docs = runAdvancedSearch(
                luceneQuery = lucene,
                sort = "downloads desc",
                rows = 10
            ).getOrElse { return@withContext Result.failure(it) }
            Result.success(expandDocsToBundles(docs.shuffled(), maxExpand = 7, maxTracksPerItem = 2, limit = limit))
        }

    suspend fun resolveStream(track: Track, forceRefresh: Boolean = false): Result<ResolvedAudioStream> =
        withContext(Dispatchers.IO) {
            val parsed = parseLogicalUri(track.canonicalStableUri)
                ?: return@withContext Result.failure(IOException("Invalid Internet Archive track reference."))
            val (identifier, encodedFileName) = parsed
            val requestedFile = encodedFileName?.let { OpenMusicHttpUtil.decodeBase64Url(it) }

            val meta = fetchItemMetadata(identifier, forceRefresh = forceRefresh || requestedFile == null)
            if (requestedFile != null && isSafeArchiveFileName(requestedFile)) {
                val matched = meta?.audioFiles?.firstOrNull { it.name == requestedFile }
                val primaryUrls = buildCandidateUrls(identifier, requestedFile, meta, preferRedirect = forceRefresh)
                val alternates = meta?.audioFiles
                    ?.filter { it.name != requestedFile }
                    ?.sortedBy { streamPreferenceRank(it.codec, it.name) }
                    ?.take(2)
                    ?.flatMap { buildCandidateUrls(identifier, it.name, meta, preferRedirect = true) }
                    .orEmpty()
                val downloadFile = findMatchingLosslessOrBest(requestedFile, meta?.audioFiles.orEmpty())
                val downloadUrl = buildDownloadUrl(identifier, downloadFile?.name ?: requestedFile)
                val codec = matched?.codec ?: AudioCodec.fromExtensionOrMime(requestedFile)
                    .takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.MP3
                return@withContext Result.success(
                    ResolvedAudioStream(
                        streamUrl = primaryUrls.first(),
                        fallbackStreamUrls = (primaryUrls.drop(1) + alternates).distinct(),
                        downloadUrl = downloadUrl,
                        downloadAllowed = true,
                        codec = codec,
                        sampleRateHz = if (codec.isLossless) 44100 else 44100,
                        bitDepth = 16,
                        bitrateKbps = matched?.bitrateKbps?.takeIf { it > 0 } ?: OpenMusicHttpUtil.defaultBitrateKbps(codec),
                        durationMs = matched?.durationMs ?: track.durationMs,
                        fileName = downloadFile?.name?.substringAfterLast('/') ?: requestedFile.substringAfterLast('/')
                    )
                )
            }

            if (meta == null || meta.audioFiles.isEmpty()) {
                return@withContext Result.failure(IOException("No playable audio files found in this Internet Archive item."))
            }
            val chosen = meta.audioFiles.minByOrNull { streamPreferenceRank(it.codec, it.name) }
                ?: meta.audioFiles.first()
            val urls = buildCandidateUrls(identifier, chosen.name, meta, preferRedirect = forceRefresh)
            val downloadFile = findMatchingLosslessOrBest(chosen.name, meta.audioFiles)
            Result.success(
                ResolvedAudioStream(
                    streamUrl = urls.first(),
                    fallbackStreamUrls = urls.drop(1),
                    downloadUrl = buildDownloadUrl(identifier, downloadFile?.name ?: chosen.name),
                    downloadAllowed = true,
                    codec = chosen.codec,
                    sampleRateHz = 44100,
                    bitDepth = 16,
                    bitrateKbps = chosen.bitrateKbps.takeIf { it > 0 } ?: OpenMusicHttpUtil.defaultBitrateKbps(chosen.codec),
                    durationMs = chosen.durationMs.takeIf { it > 0L } ?: track.durationMs,
                    fileName = (downloadFile?.name ?: chosen.name).substringAfterLast('/')
                )
            )
        }

    private suspend fun expandDocsToBundles(
        docs: List<ArchiveSearchDoc>,
        maxExpand: Int,
        maxTracksPerItem: Int,
        limit: Int
    ): List<ArchiveTrackBundle> = coroutineScope {
        val toExpand = docs.take(maxExpand)
        val expanded = toExpand.map { doc ->
            async {
                metadataSemaphore.withPermit {
                    doc to fetchItemMetadata(doc.identifier, forceRefresh = false)
                }
            }
        }.awaitAll()

        val result = ArrayList<ArchiveTrackBundle>(limit)
        for ((doc, meta) in expanded) {
            if (result.size >= limit) break
            if (meta == null || meta.audioFiles.isEmpty()) continue
            val representative = selectRepresentativeTracks(meta.audioFiles, maxTracksPerItem)
            for (file in representative) {
                if (result.size >= limit) break
                val encodedFile = OpenMusicHttpUtil.encodeBase64Url(file.name)
                val shortId = OpenMusicHttpUtil.shortSha256Hex("${meta.identifier}/${file.name}", 10)
                val urls = buildCandidateUrls(meta.identifier, file.name, meta, preferRedirect = false)
                val downloadFile = findMatchingLosslessOrBest(file.name, meta.audioFiles)
                val track = Track(
                    id = "ia_${sanitizeIdToken(meta.identifier)}_$shortId",
                    title = file.title.ifBlank { meta.title.ifBlank { doc.title } },
                    artist = file.artist.ifBlank { meta.creator.ifBlank { doc.creator } },
                    albumArtist = meta.creator.ifBlank { doc.creator },
                    album = file.album.ifBlank { meta.title.ifBlank { doc.title } },
                    trackNumber = file.trackNumber.coerceAtLeast(1),
                    durationMs = file.durationMs,
                    uri = "ia://track/${meta.identifier}/$encodedFile",
                    artworkUri = "$IMAGE_BASE/${OpenMusicHttpUtil.encodePathSegment(meta.identifier)}",
                    folderPath = OpenMusicProvider.INTERNET_ARCHIVE.displayName,
                    fileName = file.name.substringAfterLast('/'),
                    sourceType = SourceType.STREAMING,
                    codec = file.codec,
                    sampleRateHz = 44100,
                    bitDepth = 16,
                    bitrateKbps = file.bitrateKbps.takeIf { it > 0 } ?: OpenMusicHttpUtil.defaultBitrateKbps(file.codec),
                    genre = "Open Audio",
                    year = meta.year.takeIf { it in 1900..2100 } ?: doc.year
                )
                val resolved = ResolvedAudioStream(
                    streamUrl = urls.first(),
                    fallbackStreamUrls = urls.drop(1),
                    downloadUrl = buildDownloadUrl(meta.identifier, downloadFile?.name ?: file.name),
                    downloadAllowed = true,
                    codec = file.codec,
                    sampleRateHz = 44100,
                    bitDepth = 16,
                    bitrateKbps = track.bitrateKbps,
                    durationMs = file.durationMs,
                    fileName = (downloadFile?.name ?: file.name).substringAfterLast('/')
                )
                result.add(ArchiveTrackBundle(track, resolved))
            }
        }
        result
    }

    private fun runAdvancedSearch(luceneQuery: String, sort: String, rows: Int): Result<List<ArchiveSearchDoc>> {
        val url = buildString {
            append(SEARCH_URL)
            append("?q=").append(OpenMusicHttpUtil.encodeQuery(luceneQuery))
            append("&fl[]=identifier&fl[]=title&fl[]=creator&fl[]=year&fl[]=date")
            append("&sort[]=").append(OpenMusicHttpUtil.encodeQuery(sort))
            append("&rows=").append(rows.coerceIn(1, 25))
            append("&output=json")
        }
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    throw IOException("Internet Archive search failed (HTTP ${resp.code}).")
                }
                val body = OpenMusicHttpUtil.readBoundedString(resp.body?.byteStream())
                parseSearchDocs(body)
            }
        }
    }

    private fun fetchItemMetadata(identifier: String, forceRefresh: Boolean): ArchiveItemMetadata? {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = metadataCache[identifier]
            if (cached != null && now - cached.fetchedAtMs < METADATA_TTL_MS) {
                return cached
            }
        }
        val url = "$METADATA_BASE/${OpenMusicHttpUtil.encodePathSegment(identifier)}"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        val parsed = runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = OpenMusicHttpUtil.readBoundedString(resp.body?.byteStream(), maxBytes = 1536 * 1024)
                parseItemMetadata(identifier, body)
            }
        }.getOrNull()
        if (parsed != null) {
            if (metadataCache.size > 120) metadataCache.clear()
            metadataCache[identifier] = parsed
        }
        return parsed
    }

    companion object {
        const val HOST = "archive.org"
        private const val SEARCH_URL = "https://archive.org/advancedsearch.php"
        private const val METADATA_BASE = "https://archive.org/metadata"
        private const val DOWNLOAD_BASE = "https://archive.org/download"
        private const val IMAGE_BASE = "https://archive.org/services/img"
        private const val METADATA_TTL_MS = 30L * 60L * 1000L

        private const val MUSIC_COLLECTION_FILTER =
            "(collection:netlabels OR collection:opensource_audio OR collection:audio_music) AND mediatype:audio AND format:(\"VBR MP3\" OR \"MP3\" OR \"Ogg Vorbis\" OR \"Flac\")"

        internal fun parseSearchDocs(rawJson: String): List<ArchiveSearchDoc> {
            val root = runCatching { OpenMusicHttpUtil.json.parseToJsonElement(rawJson) }.getOrNull() as? JsonObject
                ?: return emptyList()
            val response = root["response"] as? JsonObject ?: return emptyList()
            val docs = response["docs"] as? JsonArray ?: return emptyList()
            val out = ArrayList<ArchiveSearchDoc>(docs.size)
            for (el in docs) {
                val obj = el as? JsonObject ?: continue
                val id = obj.str("identifier") ?: continue
                if (!isSafeIdentifier(id)) continue
                val title = obj.str("title") ?: id
                val creator = obj.str("creator") ?: "Internet Archive"
                val year = obj.str("year", "date")?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2100 } ?: 2024
                out.add(ArchiveSearchDoc(id, title, creator, year))
            }
            return out.distinctBy { it.identifier }
        }

        internal fun parseItemMetadata(identifier: String, rawJson: String): ArchiveItemMetadata? {
            val root = runCatching { OpenMusicHttpUtil.json.parseToJsonElement(rawJson) }.getOrNull() as? JsonObject
                ?: return null
            val meta = root["metadata"] as? JsonObject
            val itemTitle = meta?.str("title") ?: identifier
            val itemCreator = meta?.str("creator", "artist") ?: "Internet Archive"
            val itemYear = meta?.str("year", "date")?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2100 } ?: 2024
            val d1 = root.str("d1")?.takeIf { isSafeArchiveHost(it) }
            val d2 = root.str("d2")?.takeIf { isSafeArchiveHost(it) }
            val dir = root.str("dir")?.takeIf { it.startsWith("/") && !it.contains("..") && !it.any(Char::isWhitespace) }
            val filesArr = root["files"] as? JsonArray ?: return null

            val audio = ArrayList<ArchiveAudioFile>()
            for (el in filesArr) {
                val f = el as? JsonObject ?: continue
                val name = f.str("name") ?: continue
                if (!isSafeArchiveFileName(name)) continue
                val lower = name.lowercase(Locale.US)
                if (lower.endsWith("_64kb.mp3") || lower.contains("spectrogram") || lower.contains("__ia_thumb")) continue
                val format = f.str("format").orEmpty()
                val codec = resolveAudioCodec(lower, format) ?: continue
                val isPrivate = f.str("private")?.equals("true", ignoreCase = true) == true
                if (isPrivate) continue

                val lengthStr = f.str("length")
                val durationMs = parseDurationMs(lengthStr)
                if (durationMs in 1L..9_999L) continue // Skip tiny beep/sample/id files

                val trackRaw = f.str("track")?.substringBefore('/')?.trim()?.toIntOrNull()
                    ?: f.intVal("track") ?: 1
                val cleanBaseTitle = name.substringAfterLast('/')
                    .substringBeforeLast('.')
                    .replace('_', ' ')
                    .replace(Regex("""^\d{1,3}\s*[-._)]\s*"""), "")
                    .trim()
                val title = f.str("title") ?: cleanBaseTitle.ifBlank { itemTitle }
                val artist = f.str("artist", "creator") ?: itemCreator
                val album = f.str("album") ?: itemTitle
                val bitrate = f.doubleVal("bitrate")?.toInt()?.takeIf { it in 32..6000 }
                    ?: OpenMusicHttpUtil.defaultBitrateKbps(codec)
                val sizeBytes = f.str("size")?.toLongOrNull() ?: 0L

                audio.add(
                    ArchiveAudioFile(
                        name = name,
                        format = format,
                        title = title,
                        artist = artist,
                        album = album,
                        trackNumber = trackRaw.coerceAtLeast(1),
                        durationMs = durationMs,
                        bitrateKbps = bitrate,
                        codec = codec,
                        sizeBytes = sizeBytes
                    )
                )
            }
            return ArchiveItemMetadata(
                identifier = identifier,
                title = itemTitle,
                creator = itemCreator,
                year = itemYear,
                primaryServer = d1,
                backupServer = d2,
                dir = dir,
                audioFiles = audio.sortedWith(compareBy<ArchiveAudioFile> { it.trackNumber }.thenBy { it.name })
            )
        }

        internal fun selectRepresentativeTracks(files: List<ArchiveAudioFile>, maxCount: Int): List<ArchiveAudioFile> {
            // Group sibling formats of the same track (e.g. 01.flac, 01.mp3, 01.ogg) and pick the fastest-starting one
            val byStem = LinkedHashMap<String, MutableList<ArchiveAudioFile>>()
            for (file in files) {
                val stem = file.name.substringBeforeLast('.').lowercase(Locale.US)
                byStem.getOrPut(stem) { mutableListOf() }.add(file)
            }
            return byStem.values.take(maxCount).map { group ->
                group.minByOrNull { streamPreferenceRank(it.codec, it.name) } ?: group.first()
            }
        }

        internal fun findMatchingLosslessOrBest(selectedName: String, allFiles: List<ArchiveAudioFile>): ArchiveAudioFile? {
            val stem = selectedName.substringBeforeLast('.').lowercase(Locale.US)
            val siblings = allFiles.filter { it.name.substringBeforeLast('.').lowercase(Locale.US) == stem }
            return siblings.firstOrNull { it.codec == AudioCodec.FLAC && (it.sizeBytes == 0L || it.sizeBytes <= 80L * 1024L * 1024L) }
                ?: siblings.firstOrNull { it.name == selectedName }
                ?: allFiles.firstOrNull { it.name == selectedName }
        }

        private fun streamPreferenceRank(codec: AudioCodec, fileName: String): Int {
            val lower = fileName.lowercase(Locale.US)
            return when {
                codec == AudioCodec.MP3 && !lower.endsWith("_vbr.mp3") -> 0
                codec == AudioCodec.MP3 -> 1
                codec == AudioCodec.M4A -> 2
                codec == AudioCodec.OPUS -> 3
                codec == AudioCodec.FLAC -> 4
                codec == AudioCodec.WAV -> 5
                else -> 6
            }
        }

        private fun resolveAudioCodec(lowerName: String, format: String): AudioCodec? {
            val lowerFmt = format.lowercase(Locale.US)
            return when {
                lowerName.endsWith(".mp3") || lowerFmt.contains("mp3") -> AudioCodec.MP3
                lowerName.endsWith(".m4a") || lowerFmt.contains("aac") -> AudioCodec.M4A
                lowerName.endsWith(".ogg") || lowerName.endsWith(".oga") || lowerName.endsWith(".opus") || lowerFmt.contains("ogg") -> AudioCodec.OPUS
                lowerName.endsWith(".flac") || lowerFmt == "flac" -> AudioCodec.FLAC
                else -> null
            }
        }

        internal fun parseDurationMs(raw: String?): Long {
            val clean = raw?.trim()?.takeIf { it.isNotBlank() } ?: return 0L
            if (clean.contains(':')) {
                val parts = clean.split(':').mapNotNull { it.trim().toDoubleOrNull() }
                val seconds = when (parts.size) {
                    2 -> parts[0] * 60.0 + parts[1]
                    3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
                    else -> 0.0
                }
                return (seconds * 1000.0).toLong().coerceAtLeast(0L)
            }
            val sec = clean.toDoubleOrNull() ?: return 0L
            return (sec * 1000.0).toLong().coerceAtLeast(0L)
        }

        internal fun parseLogicalUri(uri: String): Pair<String, String?>? {
            if (uri.startsWith("ia://track/")) {
                val rest = uri.removePrefix("ia://track/")
                val slash = rest.indexOf('/')
                if (slash <= 0 || slash >= rest.lastIndex) return null
                val id = rest.substring(0, slash)
                val encFile = rest.substring(slash + 1)
                return if (isSafeIdentifier(id)) id to encFile else null
            }
            if (uri.startsWith("ia://item/")) {
                val id = uri.removePrefix("ia://item/").trim()
                return if (isSafeIdentifier(id)) id to null else null
            }
            return null
        }

        fun detailsShareUrl(uriOrId: String): String {
            val id = parseLogicalUri(uriOrId)?.first
                ?: uriOrId.removePrefix("ia_").substringBeforeLast('_')
            return "https://archive.org/details/${OpenMusicHttpUtil.encodePathSegment(id)}"
        }

        internal fun buildDownloadUrl(identifier: String, fileName: String): String {
            val encodedPath = fileName.split('/').joinToString("/") { OpenMusicHttpUtil.encodePathSegment(it) }
            return "$DOWNLOAD_BASE/${OpenMusicHttpUtil.encodePathSegment(identifier)}/$encodedPath"
        }

        private fun buildCandidateUrls(
            identifier: String,
            fileName: String,
            meta: ArchiveItemMetadata?,
            preferRedirect: Boolean
        ): List<String> {
            val encodedPath = fileName.split('/').joinToString("/") { OpenMusicHttpUtil.encodePathSegment(it) }
            val redirectUrl = "$DOWNLOAD_BASE/${OpenMusicHttpUtil.encodePathSegment(identifier)}/$encodedPath"
            val directUrls = buildList {
                val dir = meta?.dir
                if (!dir.isNullOrBlank()) {
                    meta.primaryServer?.let { host ->
                        val u = "https://$host$dir/$encodedPath"
                        if (ServerUrlValidator.isSafeHttpUrl(u)) add(u)
                    }
                    meta.backupServer?.let { host ->
                        val u = "https://$host$dir/$encodedPath"
                        if (ServerUrlValidator.isSafeHttpUrl(u)) add(u)
                    }
                }
            }
            return if (preferRedirect) {
                (listOf(redirectUrl) + directUrls).distinct()
            } else {
                (directUrls + redirectUrl).distinct()
            }
        }

        internal fun isSafeIdentifier(id: String): Boolean =
            id.isNotBlank() && id.length <= 160 && !id.contains("..") && !id.contains('/') && !id.any(Char::isWhitespace)

        internal fun isSafeArchiveFileName(name: String): Boolean {
            if (name.isBlank() || name.startsWith("/") || name.contains('\\')) return false
            return name.split('/').none { it.isEmpty() || it == "." || it == ".." }
        }

        private fun isSafeArchiveHost(host: String): Boolean {
            val lower = host.trim().lowercase(Locale.US)
            return lower == "archive.org" || lower.endsWith(".archive.org")
        }

        private fun sanitizeLuceneTerm(raw: String): String =
            raw.replace(Regex("""[+\-!(){}\[\]^"~*?:\\/]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
                .take(100)

        private fun sanitizeIdToken(raw: String): String =
            raw.replace(Regex("""[^A-Za-z0-9._-]"""), "_").take(48)
    }
}
