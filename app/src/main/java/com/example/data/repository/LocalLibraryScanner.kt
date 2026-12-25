package com.example.data.repository

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.ExcludedTracksStore
import com.example.data.local.FolderDao
import com.example.data.local.TrackDao
import com.example.data.model.AudioCodec
import com.example.data.model.LibraryFolder
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class LocalScanOptions(
    val filterNonMusicAudio: Boolean = true,
    val skipNomediaFolders: Boolean = true,
    val ignoreShortAudioSeconds: Int = 15
)

class LocalLibraryScanner(
    private val context: Context,
    private val trackDao: TrackDao,
    private val folderDao: FolderDao,
    private val logger: DiagnosticLogger,
    private val excludedTracksStore: ExcludedTracksStore? = null
) {
    private val supportedExtensions = setOf(
        "flac", "alac", "wav", "aiff", "aif", "opus", "mp3", "m4a", "webm", "ogg", "aac",
        "mp4", "m4v", "mkv", "mov", "3gp"
    )

    private val videoExtensions = setOf("mp4", "m4v", "mkv", "mov", "3gp")

    fun hasAudioPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    fun hasVideoPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_VIDEO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    suspend fun scanMediaStore(
        options: LocalScanOptions = LocalScanOptions(),
        respectExclusions: Boolean = true
    ): Int = withContext(Dispatchers.IO) {
        val canReadAudio = hasAudioPermission()
        val canReadVideo = hasVideoPermission()
        if (!canReadAudio && !canReadVideo) {
            logger.log("Scanner", "MediaStore scan skipped: neither audio nor video permission granted")
            return@withContext 0
        }
        if (!respectExclusions) {
            excludedTracksStore?.clearAll()
        }

        val discovered = mutableListOf<Track>()
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATA
        ).let { base ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                base + MediaStore.Audio.Media.RELATIVE_PATH
            } else base
        }

        val existingById = trackDao.getAllTracksSnapshot().associateBy { it.id }
        val albumArtValidCache = HashMap<Long, Boolean>()
        val nomediaDirCache = HashMap<String, Boolean>()
        val artworkCacheDir = java.io.File(context.filesDir, "artwork_cache").apply { mkdirs() }
        var skippedNonMusic = 0
        var skippedNomedia = 0
        var skippedShort = 0

        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0"
        if (canReadAudio) runCatching {
            context.contentResolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                null,
                "${MediaStore.Audio.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val trackCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
                val yearCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
                val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val trackId = "ms_$id"
                    val existing = existingById[trackId]
                    val fileName = cursor.getString(nameCol) ?: "track_$id"
                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    val relPath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty().trimEnd('/') else ""
                    val folderPath = when {
                        rawPath.contains('/') -> rawPath.substringBeforeLast('/')
                        relPath.isNotBlank() -> "/storage/emulated/0/$relPath"
                        else -> "Internal Storage"
                    }
                    val durationMs = cursor.getLong(durCol).coerceAtLeast(0L)

                    if (options.filterNonMusicAudio && isNonMusicAudio(folderPath, fileName)) {
                        skippedNonMusic++
                        continue
                    }
                    if (options.skipNomediaFolders && hasNomediaMarkerCached(folderPath, nomediaDirCache)) {
                        skippedNomedia++
                        continue
                    }
                    if (shouldSkipForDuration(durationMs, options.ignoreShortAudioSeconds)) {
                        skippedShort++
                        continue
                    }

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    if (respectExclusions &&
                        excludedTracksStore?.isExcluded(trackId, contentUri.toString(), folderPath, fileName) == true
                    ) {
                        continue
                    }
                    val ext = fileName.substringAfterLast('.', "")
                    val mime = cursor.getString(mimeCol) ?: ""
                    val codec = AudioCodec.fromExtensionOrMime(if (ext.isNotBlank()) ext else mime)
                    val albumId = cursor.getLong(albumIdCol)
                    val mediaStoreArtUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId
                    )
                    val hasAlbumArt = albumArtValidCache.getOrPut(albumId) {
                        isContentUriReadable(mediaStoreArtUri)
                    }

                    val audioSpec = probeAudioSpec(
                        uri = contentUri,
                        embeddedCacheTarget = if (!hasAlbumArt) {
                            java.io.File(artworkCacheDir, "emb_$trackId.jpg")
                        } else null
                    )
                    val resolvedArtworkUri = when {
                        hasAlbumArt -> mediaStoreArtUri.toString()
                        !audioSpec.extractedArtworkUri.isNullOrBlank() -> audioSpec.extractedArtworkUri
                        !existing?.artworkUri.isNullOrBlank() -> existing?.artworkUri
                        else -> findCachedArtworkUri(artworkCacheDir, trackId)
                    }
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Unknown Artist"

                    discovered.add(
                        Track(
                            id = trackId,
                            title = cursor.getString(titleCol) ?: fileName.substringBeforeLast('.'),
                            artist = artist,
                            albumArtist = audioSpec.albumArtist ?: artist,
                            album = cursor.getString(albumCol) ?: "Unknown Album",
                            trackNumber = (cursor.getInt(trackCol) % 1000).coerceAtLeast(1),
                            durationMs = durationMs,
                            uri = contentUri.toString(),
                            artworkUri = resolvedArtworkUri,
                            folderPath = folderPath,
                            fileName = fileName,
                            sourceType = SourceType.LOCAL,
                            codec = codec,
                            sampleRateHz = audioSpec.sampleRateHz,
                            bitDepth = audioSpec.bitDepth,
                            bitrateKbps = audioSpec.bitrateKbps,
                            year = cursor.getInt(yearCol).takeIf { it > 1900 } ?: 2025,
                            isLiked = existing?.isLiked ?: false,
                            likeOrder = existing?.likeOrder ?: 0,
                            isHidden = existing?.isHidden ?: false,
                            lyricsOffsetMs = existing?.lyricsOffsetMs ?: 0L,
                            playCount = existing?.playCount ?: 0,
                            lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                            skipCount = existing?.skipCount ?: 0
                        )
                    )
                }
            }
        }.onFailure { err ->
            logger.log("Scanner", "MediaStore query failed: ${err.message}")
        }

        if (discovered.isNotEmpty()) {
            trackDao.upsertTracks(discovered)
            folderDao.upsertFolder(
                LibraryFolder(
                    uri = "mediastore://internal",
                    displayName = "Device Audio (MediaStore)",
                    storageType = "Internal",
                    isAvailable = true,
                    trackCount = discovered.size,
                    lastScannedAt = System.currentTimeMillis()
                )
            )
        }
        logger.log(
            "Scanner",
            "Indexed ${discovered.size} MediaStore audio tracks (skipped: nonMusic=$skippedNonMusic, nomedia=$skippedNomedia, short=$skippedShort)"
        )

        val videoCount = if (canReadVideo) {
            scanMediaStoreVideos(existingById, nomediaDirCache, artworkCacheDir, options, respectExclusions)
        } else {
            0
        }
        discovered.size + videoCount
    }

    private suspend fun scanMediaStoreVideos(
        existingById: Map<String, Track>,
        nomediaDirCache: HashMap<String, Boolean>,
        artworkCacheDir: java.io.File,
        options: LocalScanOptions,
        respectExclusions: Boolean
    ): Int {
        val discoveredVideos = mutableListOf<Track>()
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.TITLE,
            MediaStore.Video.Media.ARTIST,
            MediaStore.Video.Media.ALBUM,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.MIME_TYPE,
            MediaStore.Video.Media.WIDTH,
            MediaStore.Video.Media.HEIGHT,
            MediaStore.Video.Media.DATA
        ).let { base ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                base + MediaStore.Video.Media.RELATIVE_PATH
            } else base
        }

        var skipped = 0
        runCatching {
            context.contentResolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                projection,
                null,
                null,
                "${MediaStore.Video.Media.DATE_ADDED} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.ALBUM)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.MIME_TYPE)
                val dataCol = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Video.Media.RELATIVE_PATH)
                } else -1

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val trackId = "msv_$id"
                    val existing = existingById[trackId]
                    val fileName = cursor.getString(nameCol) ?: "video_$id.mp4"
                    val ext = fileName.substringAfterLast('.', "").lowercase()
                    val mime = cursor.getString(mimeCol).orEmpty()
                    if (ext !in videoExtensions && !mime.startsWith("video/")) continue

                    val rawPath = if (dataCol >= 0) cursor.getString(dataCol).orEmpty() else ""
                    val relPath = if (relPathCol >= 0) cursor.getString(relPathCol).orEmpty().trimEnd('/') else ""
                    val folderPath = when {
                        rawPath.contains('/') -> rawPath.substringBeforeLast('/')
                        relPath.isNotBlank() -> "/storage/emulated/0/$relPath"
                        else -> "Movies"
                    }
                    val durationMs = cursor.getLong(durCol).coerceAtLeast(0L)

                    if (options.filterNonMusicAudio && isNonMusicVideo(folderPath, fileName)) {
                        skipped++
                        continue
                    }
                    if (options.skipNomediaFolders && hasNomediaMarkerCached(folderPath, nomediaDirCache)) {
                        skipped++
                        continue
                    }
                    if (shouldSkipForDuration(durationMs, options.ignoreShortAudioSeconds)) {
                        skipped++
                        continue
                    }

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        id
                    )
                    if (respectExclusions &&
                        excludedTracksStore?.isExcluded(trackId, contentUri.toString(), folderPath, fileName) == true
                    ) {
                        continue
                    }
                    val spec = probeAudioSpec(
                        uri = contentUri,
                        embeddedCacheTarget = java.io.File(artworkCacheDir, "emb_$trackId.jpg"),
                        isVideo = true
                    )
                    val resolvedArt = spec.extractedArtworkUri
                        ?: existing?.artworkUri
                        ?: findCachedArtworkUri(artworkCacheDir, trackId)
                    val codec = AudioCodec.fromExtensionOrMime(if (ext.isNotBlank()) ext else mime)
                    val artist = cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: spec.artist?.takeIf { it.isNotBlank() }
                        ?: "Video"
                    val album = cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: folderPath.substringAfterLast('/').ifBlank { "Videos" }
                    val title = cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: spec.title?.takeIf { it.isNotBlank() }
                        ?: fileName.substringBeforeLast('.')

                    discoveredVideos.add(
                        Track(
                            id = trackId,
                            title = title,
                            artist = artist,
                            albumArtist = spec.albumArtist ?: artist,
                            album = album,
                            durationMs = durationMs.takeIf { it > 0L } ?: spec.durationMs,
                            uri = contentUri.toString(),
                            artworkUri = resolvedArt,
                            folderPath = folderPath,
                            fileName = fileName,
                            sourceType = SourceType.LOCAL,
                            codec = codec,
                            sampleRateHz = spec.sampleRateHz,
                            bitDepth = spec.bitDepth,
                            bitrateKbps = spec.bitrateKbps,
                            channels = spec.channels,
                            isLiked = existing?.isLiked ?: false,
                            likeOrder = existing?.likeOrder ?: 0,
                            isHidden = existing?.isHidden ?: false,
                            lyricsOffsetMs = existing?.lyricsOffsetMs ?: 0L,
                            playCount = existing?.playCount ?: 0,
                            lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                            skipCount = existing?.skipCount ?: 0
                        )
                    )
                }
            }
        }.onFailure { err ->
            logger.log("Scanner", "MediaStore video query failed: ${err.message}")
        }

        if (discoveredVideos.isNotEmpty()) {
            trackDao.upsertTracks(discoveredVideos)
            folderDao.upsertFolder(
                LibraryFolder(
                    uri = "mediastore://internal_video",
                    displayName = "Device Videos (MediaStore)",
                    storageType = "Internal",
                    isAvailable = true,
                    trackCount = discoveredVideos.size,
                    lastScannedAt = System.currentTimeMillis()
                )
            )
        }
        logger.log("Scanner", "Indexed ${discoveredVideos.size} MediaStore videos (skipped=$skipped)")
        return discoveredVideos.size
    }

    suspend fun scanSafFolder(
        treeUri: Uri,
        storageLabel: String = "SAF / External",
        options: LocalScanOptions = LocalScanOptions(),
        respectExclusions: Boolean = false
    ): Int = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
        if (rootDoc == null || !rootDoc.exists() || !rootDoc.canRead()) {
            folderDao.setFolderAvailability(treeUri.toString(), false)
            logger.log("Scanner", "SAF folder unavailable/unmounted: $treeUri")
            return@withContext 0
        }

        val existingById = trackDao.getAllTracksSnapshot().associateBy { it.id }
        val artworkCacheDir = java.io.File(context.filesDir, "artwork_cache").apply { mkdirs() }
        val discovered = mutableListOf<Track>()
        val folderName = rootDoc.name ?: "Custom Music Folder"
        traverseDocumentTree(rootDoc, folderName, discovered, existingById, artworkCacheDir, options, respectExclusions)

        if (discovered.isNotEmpty()) {
            if (!respectExclusions) {
                excludedTracksStore?.unexcludeTracks(discovered)
            }
            trackDao.upsertTracks(discovered)
        }
        folderDao.upsertFolder(
            LibraryFolder(
                uri = treeUri.toString(),
                displayName = folderName,
                storageType = storageLabel,
                isAvailable = true,
                trackCount = discovered.size,
                lastScannedAt = System.currentTimeMillis()
            )
        )
        logger.log("Scanner", "Scanned SAF folder '$folderName': ${discovered.size} tracks")
        discovered.size
    }

    private fun traverseDocumentTree(
        dir: DocumentFile,
        folderPath: String,
        out: MutableList<Track>,
        existingById: Map<String, Track>,
        artworkCacheDir: java.io.File,
        options: LocalScanOptions,
        respectExclusions: Boolean,
        depth: Int = 0
    ) {
        if (depth > 6) return
        val children = dir.listFiles()
        if (options.skipNomediaFolders && children.any { it.isFile && it.name.equals(".nomedia", ignoreCase = true) }) {
            return
        }
        for (child in children) {
            if (child.isDirectory) {
                traverseDocumentTree(child, "$folderPath/${child.name ?: "dir"}", out, existingById, artworkCacheDir, options, respectExclusions, depth + 1)
            } else if (child.isFile) {
                val name = child.name ?: continue
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext in supportedExtensions) {
                    if (options.filterNonMusicAudio && isNonMusicAudio(folderPath, name)) {
                        continue
                    }
                    val trackId = "saf_${child.uri.toString().hashCode()}"
                    if (respectExclusions &&
                        excludedTracksStore?.isExcluded(trackId, child.uri.toString(), folderPath, name) == true
                    ) {
                        continue
                    }
                    val existing = existingById[trackId]
                    val spec = probeAudioSpec(
                        uri = child.uri,
                        embeddedCacheTarget = java.io.File(artworkCacheDir, "emb_$trackId.jpg"),
                        isVideo = ext in videoExtensions
                    )
                    if (shouldSkipForDuration(spec.durationMs, options.ignoreShortAudioSeconds)) {
                        continue
                    }
                    val resolvedArt = spec.extractedArtworkUri
                        ?: existing?.artworkUri
                        ?: findCachedArtworkUri(artworkCacheDir, trackId)
                    val codec = AudioCodec.fromExtensionOrMime(ext)
                    val fallbackTitle = name.substringBeforeLast('.')
                    out.add(
                        Track(
                            id = trackId,
                            title = spec.title ?: fallbackTitle,
                            artist = spec.artist ?: "Unknown Artist",
                            albumArtist = spec.albumArtist ?: spec.artist ?: "Unknown Artist",
                            album = spec.album ?: folderPath.substringAfterLast('/'),
                            durationMs = spec.durationMs,
                            uri = child.uri.toString(),
                            artworkUri = resolvedArt,
                            folderPath = folderPath,
                            fileName = name,
                            sourceType = SourceType.LOCAL,
                            codec = codec,
                            sampleRateHz = spec.sampleRateHz,
                            bitDepth = spec.bitDepth,
                            bitrateKbps = spec.bitrateKbps,
                            isLiked = existing?.isLiked ?: false,
                            likeOrder = existing?.likeOrder ?: 0,
                            isHidden = existing?.isHidden ?: false,
                            lyricsOffsetMs = existing?.lyricsOffsetMs ?: 0L,
                            playCount = existing?.playCount ?: 0,
                            lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                            skipCount = existing?.skipCount ?: 0
                        )
                    )
                }
            }
        }
    }

    private fun isContentUriReadable(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val probe = ByteArray(128)
                stream.read(probe) > 0
            } ?: false
        }.getOrDefault(false)
    }

    private fun findCachedArtworkUri(cacheDir: java.io.File, trackId: String): String? {
        val safeKey = trackId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)
        val cached = listOf(
            java.io.File(cacheDir, "art_$safeKey.jpg"),
            java.io.File(cacheDir, "emb_$safeKey.jpg")
        ).firstOrNull { it.exists() && it.length() > 512L }
        return cached?.let { Uri.fromFile(it).toString() }
    }

    private data class ProbedAudioSpec(
        val title: String? = null,
        val artist: String? = null,
        val albumArtist: String? = null,
        val album: String? = null,
        val durationMs: Long = 0L,
        val sampleRateHz: Int = 44100,
        val bitDepth: Int = 16,
        val bitrateKbps: Int = 1411,
        val channels: Int = 2,
        val extractedArtworkUri: String? = null
    )

    private fun probeAudioSpec(
        uri: Uri,
        embeddedCacheTarget: java.io.File? = null,
        isVideo: Boolean = false
    ): ProbedAudioSpec {
        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var durationMs = 0L
        var sampleRate = 44100
        var bitDepth = 16
        var bitrateKbps = if (isVideo) 192 else 1411
        var channels = 2
        var extractedArtworkUri: String? = null

        val retriever = MediaMetadataRetriever()
        runCatching {
            retriever.setDataSource(context, uri)
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
            albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
            val rawBr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
            if (rawBr != null && rawBr > 0) {
                bitrateKbps = rawBr / 1000
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                sampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull() ?: sampleRate
                bitDepth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull() ?: bitDepth
            }
            if (embeddedCacheTarget != null) {
                if (embeddedCacheTarget.exists() && embeddedCacheTarget.length() > 512L) {
                    extractedArtworkUri = Uri.fromFile(embeddedCacheTarget).toString()
                } else {
                    val pic = retriever.embeddedPicture
                    if (pic != null && pic.size > 512) {
                        embeddedCacheTarget.writeBytes(pic)
                        extractedArtworkUri = Uri.fromFile(embeddedCacheTarget).toString()
                    } else if (isVideo) {
                        val frameTimeUs = (durationMs * 250L).coerceIn(0L, 5_000_000L)
                        val frame = runCatching {
                            retriever.getFrameAtTime(frameTimeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        }.getOrNull()
                        if (frame != null) {
                            embeddedCacheTarget.outputStream().use { out ->
                                frame.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, out)
                            }
                            frame.recycle()
                            if (embeddedCacheTarget.exists() && embeddedCacheTarget.length() > 512L) {
                                extractedArtworkUri = Uri.fromFile(embeddedCacheTarget).toString()
                            }
                        }
                    }
                }
            }
        }
        runCatching { retriever.release() }

        if (sampleRate == 44100 || isVideo) {
            val extractor = MediaExtractor()
            runCatching {
                extractor.setDataSource(context, uri, null)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/")) {
                        if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        if (isVideo && format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                            val abr = format.getInteger(MediaFormat.KEY_BIT_RATE)
                            if (abr > 0) bitrateKbps = abr / 1000
                        }
                        if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            val enc = format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            bitDepth = when (enc) {
                                android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                                android.media.AudioFormat.ENCODING_PCM_32BIT,
                                android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                                else -> 16
                            }
                        }
                        break
                    }
                }
            }
            runCatching { extractor.release() }
        }

        return ProbedAudioSpec(title, artist, albumArtist, album, durationMs, sampleRate, bitDepth, bitrateKbps, channels, extractedArtworkUri)
    }

    /**
     * Purges any legacy demo/reference entries from earlier builds so the library
     * only contains real user-scanned local files, liked/downloaded streaming tracks, or imports.
     */
    suspend fun purgeLegacyDemoTracks() = withContext(Dispatchers.IO) {
        val legacyDemoIds = listOf(
            "ref_warm_tube",
            "ref_midnight_rhodes",
            "ref_crystal_overtone",
            "radio_rp_flac",
            "radio_somafm_groove"
        )
        legacyDemoIds.forEach { id -> trackDao.deleteTrackById(id) }
    }

    private fun hasNomediaMarkerCached(folderPath: String, cache: MutableMap<String, Boolean>): Boolean {
        if (!folderPath.startsWith("/")) return false
        var current = java.io.File(folderPath)
        val visited = mutableListOf<String>()
        var found = false
        var steps = 0
        while (steps < 8) {
            val key = current.absolutePath
            val cached = cache[key]
            if (cached != null) {
                found = cached
                break
            }
            visited.add(key)
            val marker = java.io.File(current, ".nomedia")
            if (runCatching { marker.exists() }.getOrDefault(false)) {
                found = true
                break
            }
            val parent = current.parentFile ?: break
            if (parent.absolutePath == "/storage" || parent.absolutePath == "/storage/emulated" || parent.absolutePath == "/") {
                break
            }
            current = parent
            steps++
        }
        visited.forEach { cache[it] = found }
        return found
    }

    companion object {
        private val NON_MUSIC_PATH_TOKENS = listOf(
            "/call/", "/calls/", "/callrec/", "/call recordings", "/call_recordings",
            "/call recording", "/voice recorder", "/voicerecorder",
            "/whatsapp voice notes", "/whatsapp audio", "/whatsapp/media/whatsapp voice notes",
            "/whatsapp/media/whatsapp audio", "/telegram audio", "/telegram voice",
            "/ringtones", "/notifications", "/alarms", "/media/audio/ui", "/sound_recorder"
        )

        private val NON_MUSIC_FILE_PREFIXES = listOf(
            "ptt-", "aud-", "call_", "call-", "rec_", "voicemail", "ringtone"
        )

        private val NON_MUSIC_VIDEO_PATH_TOKENS = listOf(
            "/whatsapp video/sent", "/whatsapp/media/whatsapp video/sent",
            "/telegram video", "/screenrecord", "/screen_record", "/screen recordings",
            "/dcim/screenshots", "/tiktok", "/status/"
        )

        fun isNonMusicVideo(folderPath: String, fileName: String): Boolean {
            val normalizedPath = folderPath.lowercase().replace('\\', '/') + "/"
            if (NON_MUSIC_VIDEO_PATH_TOKENS.any { token -> normalizedPath.contains(token) }) {
                return true
            }
            val lowerFile = fileName.lowercase()
            return lowerFile.startsWith("screenrecording") || lowerFile.startsWith("screen_record")
        }

        fun isNonMusicAudio(folderPath: String, fileName: String): Boolean {
            val normalizedPath = folderPath.lowercase().replace('\\', '/') + "/"
            if (NON_MUSIC_PATH_TOKENS.any { token -> normalizedPath.contains(token) }) {
                return true
            }
            val lowerFile = fileName.lowercase()
            return NON_MUSIC_FILE_PREFIXES.any { prefix -> lowerFile.startsWith(prefix) }
        }

        fun shouldSkipForDuration(durationMs: Long, minDurationSeconds: Int): Boolean {
            if (minDurationSeconds <= 0 || durationMs <= 0L) return false
            return durationMs < minDurationSeconds * 1000L
        }
    }
}
