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
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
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

data class ImportMediaResult(
    val importedCount: Int,
    val skippedHiddenCount: Int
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

    suspend fun scanMediaStore(
        options: LocalScanOptions = LocalScanOptions(),
        respectExclusions: Boolean = true
    ): Int = withContext(Dispatchers.IO) {
        if (!hasAudioPermission()) {
            logger.log("Scanner", "MediaStore scan skipped: audio permission not granted")
            return@withContext 0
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
        runCatching {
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
                    if (excludedTracksStore?.isFolderExcluded(folderPath) == true ||
                        excludedTracksStore?.isExcluded(trackId, contentUri.toString(), folderPath, fileName) == true ||
                        existing?.isHidden == true
                    ) {
                        continue
                    }
                    val ext = fileName.substringAfterLast('.', "")
                    val mime = cursor.getString(mimeCol) ?: ""
                    val initialCodec = AudioCodec.fromExtensionOrMime(if (ext.isNotBlank()) ext else mime)
                    val preservedArtwork = existing?.artworkUri
                        ?.takeIf { isValidPreservedArtworkUri(it) }
                        ?: findPreferredCachedArtworkUri(artworkCacheDir, trackId)

                    val audioSpec = probeAudioSpec(
                        uri = contentUri,
                        embeddedCacheTarget = if (preservedArtwork == null) {
                            java.io.File(artworkCacheDir, "emb_$trackId.jpg")
                        } else null
                    )
                    val codec = audioSpec.detectedMime?.takeIf { it.isNotBlank() }
                        ?.let { AudioCodec.fromExtensionOrMime(it) }
                        ?.takeIf { it != AudioCodec.UNKNOWN && (initialCodec == AudioCodec.UNKNOWN || initialCodec == AudioCodec.WEBM) }
                        ?: initialCodec
                    val resolvedArtworkUri = when {
                        preservedArtwork != null -> preservedArtwork
                        !audioSpec.extractedArtworkUri.isNullOrBlank() -> audioSpec.extractedArtworkUri
                        else -> {
                            val albumId = cursor.getLong(albumIdCol)
                            val mediaStoreArtUri = ContentUris.withAppendedId(
                                Uri.parse("content://media/external/audio/albumart"),
                                albumId
                            )
                            val hasAlbumArt = albumArtValidCache.getOrPut(albumId) {
                                isContentUriReadable(mediaStoreArtUri)
                            }
                            if (hasAlbumArt) mediaStoreArtUri.toString() else findCachedArtworkUri(artworkCacheDir, trackId)
                        }
                    }
                    val artist = cursor.getString(artistCol)?.takeIf { it != "<unknown>" } ?: "Unknown Artist"
                    val resolvedAlbumArtist = audioSpec.albumArtist ?: artist
                    if (excludedTracksStore?.isAlbumArtistExcluded(resolvedAlbumArtist) == true) {
                        continue
                    }

                    discovered.add(
                        Track(
                            id = trackId,
                            title = cursor.getString(titleCol) ?: fileName.substringBeforeLast('.'),
                            artist = artist,
                            albumArtist = resolvedAlbumArtist,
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

        discovered.size
    }

    suspend fun importDocumentUris(
        uris: List<Uri>,
        defaultFolderLabel: String,
        forceVideo: Boolean = false
    ): ImportMediaResult = withContext(Dispatchers.IO) {
        if (uris.isEmpty()) return@withContext ImportMediaResult(0, 0)
        val existingById = trackDao.getAllTracksSnapshot().associateBy { it.id }
        val artworkCacheDir = java.io.File(context.filesDir, "artwork_cache").apply { mkdirs() }
        val discovered = mutableListOf<Track>()
        var skippedHidden = 0

        for (uri in uris) {
            val doc = runCatching { DocumentFile.fromSingleUri(context, uri) }.getOrNull()
            val rawName = doc?.name?.takeIf { it.isNotBlank() }
                ?: queryDisplayName(uri)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
                ?: if (forceVideo) "video_${uri.hashCode()}" else "audio_${uri.hashCode()}"
            val mime = runCatching {
                doc?.type?.takeIf { it.isNotBlank() } ?: context.contentResolver.getType(uri)
            }.getOrNull().orEmpty()
            var ext = rawName.substringAfterLast('.', "").lowercase()
            if (ext.isBlank() && mime.isNotBlank()) {
                ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty().lowercase()
            }
            val isDeclaredVideo = forceVideo || ext in videoExtensions || (mime.startsWith("video/") && ext != "webm")
            val fileName = when {
                rawName.contains('.') -> rawName
                ext.isNotBlank() -> "$rawName.$ext"
                isDeclaredVideo -> "$rawName.mp4"
                else -> "$rawName.m4a"
            }
            val resolvedExt = fileName.substringAfterLast('.', "").lowercase()
            val isWebmContainer = resolvedExt == "webm" || mime.equals("video/webm", ignoreCase = true) || mime.equals("audio/webm", ignoreCase = true)
            if (!isDeclaredVideo && !isWebmContainer && resolvedExt !in supportedExtensions && !mime.startsWith("audio/") && mime != "application/ogg") {
                continue
            }

            val trackId = "saf_${uri.toString().hashCode()}"
            val existing = existingById[trackId]
            if (existing?.isHidden == true ||
                excludedTracksStore?.isExcluded(trackId, uri.toString(), defaultFolderLabel, fileName) == true
            ) {
                skippedHidden++
                continue
            }

            val preservedArtwork = existing?.artworkUri
                ?.takeIf { isValidPreservedArtworkUri(it) }
                ?: findPreferredCachedArtworkUri(artworkCacheDir, trackId)
            val spec = probeAudioSpec(
                uri = uri,
                embeddedCacheTarget = if (preservedArtwork == null) {
                    java.io.File(artworkCacheDir, "emb_$trackId.jpg")
                } else null,
                isVideo = isDeclaredVideo,
                checkVideoTrack = isWebmContainer
            )
            val isVideo = isDeclaredVideo || (isWebmContainer && spec.hasVideoTrack)
            val resolvedArt = preservedArtwork
                ?: spec.extractedArtworkUri
                ?: findCachedArtworkUri(artworkCacheDir, trackId)
            val codecInput = if (resolvedExt.isNotBlank()) resolvedExt else mime
            val initialCodec = AudioCodec.fromExtensionOrMime(codecInput).let { detected ->
                if (isVideo && resolvedExt !in setOf("opus", "ogg", "webm") && detected == AudioCodec.OPUS) {
                    AudioCodec.M4A
                } else {
                    detected
                }
            }
            val codec = spec.detectedMime?.takeIf { it.isNotBlank() }
                ?.let { AudioCodec.fromExtensionOrMime(it) }
                ?.takeIf { it != AudioCodec.UNKNOWN && (initialCodec == AudioCodec.UNKNOWN || initialCodec == AudioCodec.WEBM) }
                ?: initialCodec
            val fallbackTitle = fileName.substringBeforeLast('.').ifBlank { fileName }
            val defaultArtist = if (isVideo) "Video" else "Unknown Artist"

            discovered.add(
                Track(
                    id = trackId,
                    title = spec.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
                    artist = spec.artist?.takeIf { it.isNotBlank() } ?: defaultArtist,
                    albumArtist = spec.albumArtist?.takeIf { it.isNotBlank() }
                        ?: spec.artist?.takeIf { it.isNotBlank() }
                        ?: defaultArtist,
                    album = spec.album?.takeIf { it.isNotBlank() } ?: defaultFolderLabel,
                    durationMs = spec.durationMs,
                    uri = uri.toString(),
                    artworkUri = resolvedArt,
                    folderPath = defaultFolderLabel,
                    fileName = fileName,
                    sourceType = SourceType.LOCAL,
                    codec = codec,
                    sampleRateHz = spec.sampleRateHz,
                    bitDepth = spec.bitDepth,
                    bitrateKbps = spec.bitrateKbps,
                    channels = spec.channels,
                    isLiked = existing?.isLiked ?: false,
                    likeOrder = existing?.likeOrder ?: 0,
                    isHidden = false,
                    lyricsOffsetMs = existing?.lyricsOffsetMs ?: 0L,
                    playCount = existing?.playCount ?: 0,
                    lastPlayedAt = existing?.lastPlayedAt ?: 0L,
                    skipCount = existing?.skipCount ?: 0,
                    videoStreamUrl = if (isWebmContainer && spec.hasVideoTrack) uri.toString() else existing?.videoStreamUrl
                )
            )
        }

        if (discovered.isNotEmpty()) {
            trackDao.upsertTracks(discovered)
        }
        logger.log("Scanner", "Manually imported ${discovered.size} file(s) into '$defaultFolderLabel' (skippedHidden=$skippedHidden)")
        ImportMediaResult(discovered.size, skippedHidden)
    }

    suspend fun importOrBuildExternalAudioTrack(uri: Uri): Track? = withContext(Dispatchers.IO) {
        val uriStr = uri.toString()
        val allExisting = trackDao.getAllTracksSnapshot()
        val existingMatch = allExisting.firstOrNull { it.uri == uriStr }
        if (existingMatch != null) return@withContext existingMatch

        val doc = runCatching { DocumentFile.fromSingleUri(context, uri) }.getOrNull()
        val rawName = doc?.name?.takeIf { it.isNotBlank() }
            ?: queryDisplayName(uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() }
            ?: "Audio File"
        val mime = runCatching {
            doc?.type?.takeIf { it.isNotBlank() } ?: context.contentResolver.getType(uri)
        }.getOrNull().orEmpty()
        var ext = rawName.substringAfterLast('.', "").lowercase()
        if (ext.isBlank() && mime.isNotBlank()) {
            ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty().lowercase()
        }
        val fileName = when {
            rawName.contains('.') -> rawName
            ext.isNotBlank() -> "$rawName.$ext"
            else -> "$rawName.m4a"
        }
        val resolvedExt = fileName.substringAfterLast('.', "").lowercase()
        val isWebmContainer = resolvedExt == "webm" || mime.equals("audio/webm", ignoreCase = true) || mime.equals("video/webm", ignoreCase = true)
        val trackId = "ext_${uriStr.hashCode()}"
        val artworkCacheDir = java.io.File(context.filesDir, "artwork_cache").apply { mkdirs() }
        val spec = probeAudioSpec(
            uri = uri,
            embeddedCacheTarget = java.io.File(artworkCacheDir, "emb_$trackId.jpg"),
            isVideo = false,
            checkVideoTrack = isWebmContainer
        )
        val codecInput = if (resolvedExt.isNotBlank()) resolvedExt else mime
        val initialCodec = AudioCodec.fromExtensionOrMime(codecInput)
        val codec = spec.detectedMime?.takeIf { it.isNotBlank() }
            ?.let { AudioCodec.fromExtensionOrMime(it) }
            ?.takeIf { it != AudioCodec.UNKNOWN && (initialCodec == AudioCodec.UNKNOWN || initialCodec == AudioCodec.WEBM) }
            ?: initialCodec
        val fallbackTitle = fileName.substringBeforeLast('.').ifBlank { fileName }
        Track(
            id = trackId,
            title = spec.title?.takeIf { it.isNotBlank() } ?: fallbackTitle,
            artist = spec.artist?.takeIf { it.isNotBlank() } ?: "Unknown Artist",
            albumArtist = spec.albumArtist?.takeIf { it.isNotBlank() }
                ?: spec.artist?.takeIf { it.isNotBlank() }
                ?: "Unknown Artist",
            album = spec.album?.takeIf { it.isNotBlank() } ?: "External Audio",
            durationMs = spec.durationMs,
            uri = uriStr,
            artworkUri = spec.extractedArtworkUri ?: findCachedArtworkUri(artworkCacheDir, trackId),
            folderPath = "External Audio",
            fileName = fileName,
            sourceType = SourceType.LOCAL,
            codec = codec,
            sampleRateHz = spec.sampleRateHz,
            bitDepth = spec.bitDepth,
            bitrateKbps = spec.bitrateKbps,
            channels = spec.channels,
            videoStreamUrl = if (isWebmContainer && spec.hasVideoTrack) uriStr else null
        )
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(
                uri,
                arrayOf(OpenableColumns.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (col >= 0) cursor.getString(col) else null
                } else null
            }
        }.getOrNull()
    }

    suspend fun scanSafFolder(
        treeUri: Uri,
        storageLabel: String = "SAF / External",
        options: LocalScanOptions = LocalScanOptions(),
        respectExclusions: Boolean = true
    ): Int = withContext(Dispatchers.IO) {
        val rootDoc = DocumentFile.fromTreeUri(context, treeUri)
        if (rootDoc == null || !rootDoc.exists() || !rootDoc.canRead()) {
            folderDao.setFolderAvailability(treeUri.toString(), false)
            logger.log("Scanner", "SAF folder unavailable/unmounted: $treeUri")
            return@withContext 0
        }

        val folderName = rootDoc.name ?: "Custom Music Folder"
        if (excludedTracksStore?.isFolderExcluded(folderName, treeUri.toString()) == true) {
            logger.log("Scanner", "SAF folder '$folderName' skipped: currently in Hidden")
            return@withContext 0
        }

        val existingById = trackDao.getAllTracksSnapshot().associateBy { it.id }
        val artworkCacheDir = java.io.File(context.filesDir, "artwork_cache").apply { mkdirs() }
        val discovered = mutableListOf<Track>()
        traverseDocumentTree(rootDoc, folderName, discovered, existingById, artworkCacheDir, options, respectExclusions)

        if (discovered.isNotEmpty()) {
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
        if (excludedTracksStore?.isFolderExcluded(folderPath) == true) return
        val children = dir.listFiles()
        if (options.skipNomediaFolders && children.any { it.isFile && it.name.equals(".nomedia", ignoreCase = true) }) {
            return
        }
        for (child in children) {
            if (child.isDirectory) {
                val childPath = "$folderPath/${child.name ?: "dir"}"
                if (excludedTracksStore?.isFolderExcluded(childPath) != true) {
                    traverseDocumentTree(child, childPath, out, existingById, artworkCacheDir, options, respectExclusions, depth + 1)
                }
            } else if (child.isFile) {
                val name = child.name ?: continue
                val ext = name.substringAfterLast('.', "").lowercase()
                if (ext in supportedExtensions) {
                    if (options.filterNonMusicAudio && isNonMusicAudio(folderPath, name)) {
                        continue
                    }
                    val trackId = "saf_${child.uri.toString().hashCode()}"
                    val existing = existingById[trackId]
                    if (existing?.isHidden == true ||
                        excludedTracksStore?.isExcluded(trackId, child.uri.toString(), folderPath, name) == true
                    ) {
                        continue
                    }
                    val preservedArtwork = existing?.artworkUri
                        ?.takeIf { isValidPreservedArtworkUri(it) }
                        ?: findPreferredCachedArtworkUri(artworkCacheDir, trackId)
                    val isWebmContainer = ext == "webm"
                    val spec = probeAudioSpec(
                        uri = child.uri,
                        embeddedCacheTarget = if (preservedArtwork == null) {
                            java.io.File(artworkCacheDir, "emb_$trackId.jpg")
                        } else null,
                        isVideo = ext in videoExtensions,
                        checkVideoTrack = isWebmContainer
                    )
                    if (shouldSkipForDuration(spec.durationMs, options.ignoreShortAudioSeconds)) {
                        continue
                    }
                    val resolvedArt = preservedArtwork
                        ?: spec.extractedArtworkUri
                        ?: findCachedArtworkUri(artworkCacheDir, trackId)
                    val initialCodec = AudioCodec.fromExtensionOrMime(ext)
                    val codec = spec.detectedMime?.takeIf { it.isNotBlank() }
                        ?.let { AudioCodec.fromExtensionOrMime(it) }
                        ?.takeIf { it != AudioCodec.UNKNOWN && (initialCodec == AudioCodec.UNKNOWN || initialCodec == AudioCodec.WEBM) }
                        ?: initialCodec
                    val fallbackTitle = name.substringBeforeLast('.')
                    val resolvedAlbumArtist = spec.albumArtist ?: spec.artist ?: "Unknown Artist"
                    if (excludedTracksStore?.isAlbumArtistExcluded(resolvedAlbumArtist) == true) {
                        continue
                    }
                    out.add(
                        Track(
                            id = trackId,
                            title = spec.title ?: fallbackTitle,
                            artist = spec.artist ?: "Unknown Artist",
                            albumArtist = resolvedAlbumArtist,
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
                            skipCount = existing?.skipCount ?: 0,
                            videoStreamUrl = if (isWebmContainer && spec.hasVideoTrack) child.uri.toString() else existing?.videoStreamUrl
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

    private fun isValidPreservedArtworkUri(uriStr: String): Boolean {
        val trimmed = uriStr.trim()
        if (trimmed.isBlank()) return false
        if (trimmed.startsWith("content://media/external/audio/albumart")) return false
        if (trimmed.startsWith("file://")) {
            val path = Uri.parse(trimmed).path ?: return false
            val f = java.io.File(path)
            return f.exists() && f.length() > 512L
        }
        return trimmed.startsWith("http")
    }

    private fun findPreferredCachedArtworkUri(cacheDir: java.io.File, trackId: String): String? {
        val safeKey = trackId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)
        val latestCustom = cacheDir.listFiles()
            ?.filter { it.isFile && it.length() > 512L && it.name.startsWith("custom_${safeKey}_") }
            ?.maxByOrNull { it.lastModified() }
        if (latestCustom != null) return Uri.fromFile(latestCustom).toString()

        val preferred = listOf(
            java.io.File(cacheDir, "emb_hd_$safeKey.jpg"),
            java.io.File(cacheDir, "emb_$safeKey.jpg")
        ).firstOrNull { it.exists() && it.length() > 512L }
        return preferred?.let { Uri.fromFile(it).toString() }
    }

    private fun findCachedArtworkUri(cacheDir: java.io.File, trackId: String): String? {
        val preferred = findPreferredCachedArtworkUri(cacheDir, trackId)
        if (preferred != null) return preferred
        val safeKey = trackId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)
        val cached = java.io.File(cacheDir, "art_$safeKey.jpg")
        return cached.takeIf { it.exists() && it.length() > 512L }?.let { Uri.fromFile(it).toString() }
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
        val extractedArtworkUri: String? = null,
        val detectedMime: String? = null,
        val hasVideoTrack: Boolean = false
    )

    private fun probeAudioSpec(
        uri: Uri,
        embeddedCacheTarget: java.io.File? = null,
        isVideo: Boolean = false,
        checkVideoTrack: Boolean = false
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
        var detectedMime: String? = null
        var hasVideoTrack = false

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

        if (sampleRate == 44100 || isVideo || checkVideoTrack || detectedMime == null) {
            val extractor = MediaExtractor()
            runCatching {
                extractor.setDataSource(context, uri, null)
                var foundAudio = false
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("video/") && !mime.contains("image")) {
                        hasVideoTrack = true
                    } else if (mime.startsWith("audio/") && !foundAudio) {
                        foundAudio = true
                        detectedMime = mime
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
                    }
                    if (foundAudio && (!checkVideoTrack || hasVideoTrack)) {
                        break
                    }
                }
            }
            runCatching { extractor.release() }
        }

        return ProbedAudioSpec(title, artist, albumArtist, album, durationMs, sampleRate, bitDepth, bitrateKbps, channels, extractedArtworkUri, detectedMime, hasVideoTrack)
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
