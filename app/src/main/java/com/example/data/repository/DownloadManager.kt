package com.example.data.repository

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.DownloadDao
import com.example.data.model.AudioCodec
import com.example.data.model.DownloadLocationMode
import com.example.data.model.DownloadRequestOptions
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.remote.InnerTubeClient
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object DownloadTemplateEngine {
    val availableChips = listOf(
        "{album_artist}",
        "{artist}",
        "{album}",
        "{title}",
        "{track_num}",
        "{codec}",
        "{year}",
        "{playlist}"
    )

    private val knownExtensionsToMime = mapOf(
        "flac" to "audio/flac",
        "m4a" to "audio/mp4",
        "mp4" to "audio/mp4",
        "aac" to "audio/aac",
        "mp3" to "audio/mpeg",
        "opus" to "audio/ogg",
        "ogg" to "audio/ogg",
        "oga" to "audio/ogg",
        "webm" to "audio/webm",
        "weba" to "audio/webm",
        "wav" to "audio/wav",
        "aiff" to "audio/aiff",
        "aif" to "audio/aiff"
    )

    fun renderPath(
        folderTemplate: String,
        filenameTemplate: String,
        track: Track,
        playlistName: String? = null,
        perPlaylistFolder: Boolean = false,
        extensionOverride: String? = null,
        customFileName: String? = null
    ): Pair<String, String> {
        val rawExt = extensionOverride?.trim()?.trimStart('.')?.lowercase(Locale.US)
            ?.takeIf { it.isNotBlank() }
            ?: resolveExtensionAndMime(track.codec, null, track.uri, track.fileName).first
        val folder = applyTokens(folderTemplate, track, playlistName)
        val prefixedFolder = if (perPlaylistFolder && !playlistName.isNullOrBlank()) {
            "${sanitizeSegment(playlistName)}/$folder"
        } else {
            folder
        }
        val safeExt = sanitizeSegment(rawExt.ifBlank { "m4a" })
        val baseName = if (!customFileName.isNullOrBlank()) {
            val trimmed = customFileName.trim()
            val stripped = if (trimmed.lowercase(Locale.US).endsWith(".$safeExt")) {
                trimmed.dropLast(safeExt.length + 1)
            } else {
                trimmed
            }
            sanitizeSegment(stripped)
        } else {
            applyTokens(filenameTemplate, track, playlistName)
        }
        val filename = "$baseName.$safeExt"
        return prefixedFolder.trim('/') to sanitizeSegment(filename)
    }

    fun isUnsupportedDownloadContentType(contentType: String?, url: String): Boolean {
        val baseMime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        val cleanUrl = url.substringBefore('?').lowercase(Locale.US)
        if (cleanUrl.endsWith(".m3u8") || cleanUrl.endsWith(".mpd")) return true
        return baseMime.startsWith("text/html") ||
            baseMime.startsWith("text/plain") ||
            baseMime.startsWith("application/json") ||
            baseMime.contains("mpegurl") ||
            baseMime.contains("dash+xml")
    }

    fun resolveExtensionAndMime(
        codec: AudioCodec,
        contentType: String?,
        url: String,
        fallbackFileName: String,
        isVideo: Boolean = false
    ): Pair<String, String> {
        val baseMime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
        if (isVideo) {
            if (baseMime.isNotBlank() && baseMime != "application/octet-stream" && baseMime != "binary/octet-stream") {
                when {
                    baseMime.contains("webm") -> return "webm" to "video/webm"
                    baseMime.contains("matroska") || baseMime.contains("mkv") -> return "mkv" to "video/x-matroska"
                    baseMime.contains("3gpp") -> return "3gp" to "video/3gpp"
                    baseMime.contains("mp4") || baseMime.contains("m4v") -> return "mp4" to "video/mp4"
                }
            }
            val cleanPath = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            val urlExt = cleanPath.substringAfterLast('/', "").substringAfterLast('.', "")
            when (urlExt) {
                "webm" -> return "webm" to "video/webm"
                "mkv" -> return "mkv" to "video/x-matroska"
                "3gp" -> return "3gp" to "video/3gpp"
                "mp4", "m4v" -> return "mp4" to "video/mp4"
            }
            val fallbackExt = fallbackFileName.substringAfterLast('.', "").lowercase(Locale.US)
            return when (fallbackExt) {
                "webm" -> "webm" to "video/webm"
                "mkv" -> "mkv" to "video/x-matroska"
                else -> "mp4" to "video/mp4"
            }
        }
        if (baseMime.isNotBlank() && baseMime != "application/octet-stream" && baseMime != "binary/octet-stream") {
            when {
                baseMime.contains("flac") -> return "flac" to "audio/flac"
                baseMime.contains("opus") -> return "opus" to "audio/ogg"
                baseMime == "audio/ogg" || baseMime == "application/ogg" -> return "ogg" to "audio/ogg"
                baseMime == "audio/mpeg" || baseMime.contains("mp3") -> return "mp3" to "audio/mpeg"
                baseMime == "audio/mp4" || baseMime == "audio/x-m4a" || baseMime == "video/mp4" -> return "m4a" to "audio/mp4"
                baseMime == "audio/aac" || baseMime == "audio/aacp" -> return "m4a" to "audio/mp4"
                baseMime.contains("webm") -> return "webm" to "audio/webm"
                baseMime.contains("wav") || baseMime.contains("wave") -> return "wav" to "audio/wav"
                baseMime.contains("aiff") -> return "aiff" to "audio/aiff"
            }
        }

        val cleanPath = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        val urlExt = cleanPath.substringAfterLast('/', "").substringAfterLast('.', "")
        if (urlExt == "mp4") return "m4a" to "audio/mp4"
        if (urlExt == "aac") return "m4a" to "audio/mp4"
        knownExtensionsToMime[urlExt]?.let { return urlExt to it }

        when (codec) {
            AudioCodec.FLAC -> return "flac" to "audio/flac"
            AudioCodec.ALAC -> return "m4a" to "audio/mp4"
            AudioCodec.WAV -> return "wav" to "audio/wav"
            AudioCodec.AIFF -> return "aiff" to "audio/aiff"
            AudioCodec.OPUS -> return "opus" to "audio/ogg"
            AudioCodec.MP3 -> return "mp3" to "audio/mpeg"
            AudioCodec.M4A -> return "m4a" to "audio/mp4"
            AudioCodec.WEBM -> return "webm" to "audio/webm"
            AudioCodec.HLS, AudioCodec.UNKNOWN -> Unit
        }

        val fallbackExt = fallbackFileName.substringAfterLast('.', "").lowercase(Locale.US)
        knownExtensionsToMime[fallbackExt]?.let { return fallbackExt to it }

        return "m4a" to "audio/mp4"
    }

    private fun applyTokens(template: String, track: Track, playlistName: String?): String {
        val replaced = template
            .replace("{album_artist}", sanitizeSegment(track.albumArtist.ifBlank { track.artist }))
            .replace("{artist}", sanitizeSegment(track.artist))
            .replace("{album}", sanitizeSegment(track.album))
            .replace("{title}", sanitizeSegment(track.title))
            .replace("{track_num}", track.trackNumber.toString().padStart(2, '0'))
            .replace("{codec}", sanitizeSegment(track.codec.label))
            .replace("{year}", track.year.toString())
            .replace("{playlist}", sanitizeSegment(playlistName ?: "Library"))
        return replaced.split('/').joinToString("/") { sanitizeSegment(it) }.ifBlank { "artSie" }
    }

    private fun sanitizeSegment(raw: String): String {
        val replaced = raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        if (replaced.isBlank() || replaced == "." || replaced == "..") return "Unknown"
        val collapsed = replaced.replace(Regex("\\.{2,}"), "_").trimStart('.').trim()
        return if (collapsed.isBlank() || collapsed == "." || collapsed == "..") "Unknown" else collapsed
    }
}

private data class OpenedDownloadSource(
    val input: InputStream,
    val contentLength: Long,
    val contentType: String?,
    val resolvedTrack: Track,
    val closeable: Closeable?
) : Closeable {
    override fun close() {
        runCatching { input.close() }
        runCatching { closeable?.close() }
    }
}

class DownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val logger: DiagnosticLogger,
    sharedHttpClient: OkHttpClient = OkHttpClient(),
    private val streamRefresher: (suspend (Track) -> Result<Track>)? = null,
    private val videoStreamRefresher: (suspend (Track) -> Result<Track>)? = null,
    private val authHeadersProvider: ((String) -> Map<String, String>)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val http = sharedHttpClient.newBuilder()
        .apply {
            val provider = authHeadersProvider
            if (provider != null) {
                addNetworkInterceptor { chain ->
                    val req = chain.request()
                    val extra = provider(req.url.toString())
                    if (extra.isEmpty()) {
                        chain.proceed(req)
                    } else {
                        val b = req.newBuilder()
                        for ((k, v) in extra) {
                            if (req.header(k) == null) b.header(k, v)
                        }
                        chain.proceed(b.build())
                    }
                }
            }
        }
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val activeTrackDownloads = ConcurrentHashMap.newKeySet<String>()

    var onDownloadStatusChanged: ((title: String, success: Boolean, isPublic: Boolean, message: String) -> Unit)? = null
    var onVideoDownloaded: ((track: Track, savedUri: String) -> Unit)? = null

    fun isDownloading(trackId: String, isVideo: Boolean = false): Boolean =
        activeKey(trackId, isVideo) in activeTrackDownloads

    private fun activeKey(trackId: String, isVideo: Boolean): String =
        if (isVideo) "${trackId}_video" else trackId

    /**
     * Enqueues a background download for [track]. Returns `false` if this track already has
     * an active download of the same media type in progress.
     */
    fun enqueueDownload(
        track: Track,
        prefs: UserPreferences,
        playlistName: String? = null,
        options: DownloadRequestOptions = DownloadRequestOptions()
    ): Boolean {
        val dlKey = activeKey(track.id, options.isVideo)
        if (!activeTrackDownloads.add(dlKey)) {
            return false
        }
        scope.launch {
            val isPrivate = prefs.downloadLocationMode == DownloadLocationMode.PRIVATE_HIDDEN
            val isPublic = prefs.downloadLocationMode == DownloadLocationMode.PUBLIC_MUSIC_ARTSONG
            val (initialFolder, initialFilename) = DownloadTemplateEngine.renderPath(
                folderTemplate = prefs.downloadFolderTemplate,
                filenameTemplate = prefs.downloadFilenameTemplate,
                track = track,
                playlistName = playlistName,
                perPlaylistFolder = prefs.downloadPerPlaylistFolder,
                extensionOverride = options.extensionOverride ?: if (options.isVideo) "mp4" else null,
                customFileName = options.customFileName
            )
            var displayDest = formatDisplayDest(
                mode = prefs.downloadLocationMode,
                relFolder = initialFolder,
                filename = initialFilename,
                isVideo = options.isVideo
            )
            val taskId = "dl_${track.id}_${System.currentTimeMillis()}"
            val initialTask = DownloadTask(
                id = taskId,
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                albumArtist = if (prefs.tagAlbumArtistOnDownload) track.albumArtist else track.artist,
                album = track.album,
                sourceUri = track.canonicalStableUri,
                destinationPath = displayDest,
                isPrivatePackage = isPrivate,
                progressPercent = 2,
                status = DownloadStatus.DOWNLOADING
            )

            try {
                downloadDao.upsertTask(initialTask)

                // SD Card / SAF unmount safety check
                if (prefs.downloadLocationMode == DownloadLocationMode.CUSTOM_SAF) {
                    val safStr = prefs.downloadCustomSafUri
                    val root = safStr?.let { DocumentFile.fromTreeUri(context, Uri.parse(it)) }
                    if (root == null || !root.exists() || !root.canWrite()) {
                        val msg = "Storage unmounted or SAF permission unavailable"
                        downloadDao.updateProgress(taskId, 0, DownloadStatus.PAUSED_UNMOUNTED, msg)
                        logger.log("Downloads", "Paused download (unmounted SAF target): $displayDest")
                        onDownloadStatusChanged?.invoke(track.title, false, false, msg)
                        return@launch
                    }
                }

                val result = runCatching {
                    val isAdaptiveVideoMux = options.isVideo &&
                        options.isAdaptiveVideo &&
                        !options.companionAudioUrl.isNullOrBlank()

                    if (isAdaptiveVideoMux) {
                        val ext = (options.extensionOverride ?: "mp4").trimStart('.').lowercase(Locale.US)
                            .ifBlank { "mp4" }
                        val mimeType = options.mimeTypeOverride ?: if (ext == "webm") "video/webm" else "video/mp4"
                        val (finalFolder, finalFilename) = DownloadTemplateEngine.renderPath(
                            folderTemplate = prefs.downloadFolderTemplate,
                            filenameTemplate = prefs.downloadFilenameTemplate,
                            track = track,
                            playlistName = playlistName,
                            perPlaylistFolder = prefs.downloadPerPlaylistFolder,
                            extensionOverride = ext,
                            customFileName = options.customFileName
                        )
                        val finalDisplayDest = formatDisplayDest(
                            mode = prefs.downloadLocationMode,
                            relFolder = finalFolder,
                            filename = finalFilename,
                            isVideo = true
                        )
                        if (finalDisplayDest != displayDest) {
                            displayDest = finalDisplayDest
                            downloadDao.upsertTask(
                                initialTask.copy(
                                    sourceUri = initialTask.sourceUri,
                                    destinationPath = finalDisplayDest,
                                    progressPercent = 4
                                )
                            )
                        }
                        var lastReportedPct = 4
                        var lastReportMs = 0L
                        val onProgress: suspend (Int) -> Unit = { pct ->
                            val now = System.currentTimeMillis()
                            if (pct > lastReportedPct && (pct - lastReportedPct >= 2 || now - lastReportMs >= 250L)) {
                                lastReportedPct = pct
                                lastReportMs = now
                                downloadDao.updateProgress(taskId, pct, DownloadStatus.DOWNLOADING, null)
                            }
                        }
                        return@runCatching downloadAndMuxAdaptiveVideo(
                            track = track,
                            prefs = prefs,
                            finalFolder = finalFolder,
                            finalFilename = finalFilename,
                            ext = ext,
                            mimeType = mimeType,
                            videoUrl = track.uri,
                            audioUrl = options.companionAudioUrl!!,
                            onProgress = onProgress
                        )
                    }

                    val preparedTrack = if (options.isVideo && track.isUnresolvedRemoteUri) {
                        val refresher = videoStreamRefresher ?: error("No video stream resolver configured for ${track.title}")
                        val refreshed = refresher(track).getOrElse { throw it }
                        val resolvedVideoUri = refreshed.videoStreamUrl
                            ?: error("Could not resolve video stream for '${track.title}'")
                        refreshed.copy(uri = resolvedVideoUri)
                    } else if (!options.isVideo && (track.isUnresolvedRemoteUri || (track.isOpenMusicTrack && streamRefresher != null))) {
                        val refresher = streamRefresher ?: error("No stream resolver configured for ${track.title}")
                        val seed = if (track.isOpenMusicTrack) track.copy(uri = track.canonicalStableUri) else track
                        val refreshed = refresher(seed).getOrElse { throw it }
                        if (refreshed.isUnresolvedRemoteUri) {
                            error("Could not resolve audio stream for '${track.title}'")
                        }
                        refreshed
                    } else {
                        track
                    }

                    openSourceWithRetry(preparedTrack, isVideo = options.isVideo).use { opened ->
                        val pushback = PushbackInputStream(opened.input, MAGIC_PEEK_BYTES)
                        val header = ByteArray(MAGIC_PEEK_BYTES)
                        val headerRead = readFullyUpTo(pushback, header)
                        if (headerRead <= 0) error(if (options.isVideo) "Empty video stream" else "Empty audio stream")
                        pushback.unread(header, 0, headerRead)

                        val sniffedBytes = header.copyOf(headerRead)
                        if (looksLikeHtmlOrPlaylist(sniffedBytes)) {
                            val asText = sniffedBytes.toString(Charsets.UTF_8).trimStart()
                            if (asText.startsWith("#EXTM3U") || asText.startsWith("<MPD")) {
                                error("Segmented HLS/DASH stream cannot be downloaded directly.")
                            }
                            error("Server returned a web page instead of media.")
                        }

                        val magicCodec = if (options.isVideo) null else detectCodecFromMagic(sniffedBytes)
                        val effectiveCodec = magicCodec ?: opened.resolvedTrack.codec
                        val (ext, mimeType) = if (options.isVideo && !options.extensionOverride.isNullOrBlank() && !options.mimeTypeOverride.isNullOrBlank()) {
                            options.extensionOverride to options.mimeTypeOverride
                        } else {
                            DownloadTemplateEngine.resolveExtensionAndMime(
                                codec = effectiveCodec,
                                contentType = opened.contentType ?: options.mimeTypeOverride,
                                url = opened.resolvedTrack.uri,
                                fallbackFileName = opened.resolvedTrack.fileName,
                                isVideo = options.isVideo
                            )
                        }
                        val taggedTrack = opened.resolvedTrack.copy(codec = effectiveCodec)
                        val (finalFolder, finalFilename) = DownloadTemplateEngine.renderPath(
                            folderTemplate = prefs.downloadFolderTemplate,
                            filenameTemplate = prefs.downloadFilenameTemplate,
                            track = taggedTrack,
                            playlistName = playlistName,
                            perPlaylistFolder = prefs.downloadPerPlaylistFolder,
                            extensionOverride = ext,
                            customFileName = options.customFileName
                        )
                        val finalDisplayDest = formatDisplayDest(
                            mode = prefs.downloadLocationMode,
                            relFolder = finalFolder,
                            filename = finalFilename,
                            isVideo = options.isVideo
                        )
                        if (finalDisplayDest != displayDest) {
                            displayDest = finalDisplayDest
                            downloadDao.upsertTask(
                                initialTask.copy(
                                    sourceUri = initialTask.sourceUri,
                                    destinationPath = finalDisplayDest,
                                    progressPercent = 5
                                )
                            )
                        }

                        val totalBytes = if (opened.contentLength > 0L) opened.contentLength else options.estimatedSizeBytes
                        var lastReportedPct = 5
                        var lastReportMs = 0L
                        val onProgress: suspend (Int) -> Unit = { pct ->
                            val now = System.currentTimeMillis()
                            if (pct > lastReportedPct && (pct - lastReportedPct >= 2 || now - lastReportMs >= 250L)) {
                                lastReportedPct = pct
                                lastReportMs = now
                                downloadDao.updateProgress(taskId, pct, DownloadStatus.DOWNLOADING, null)
                            }
                        }

                        val savedUri = when (prefs.downloadLocationMode) {
                            DownloadLocationMode.PRIVATE_HIDDEN -> {
                                if (options.isVideo) {
                                    savePrivateVideoPackage(taggedTrack, ext, pushback, totalBytes, onProgress)
                                } else {
                                    savePrivatePackage(finalFolder, finalFilename, taggedTrack, prefs, pushback, totalBytes, onProgress)
                                }
                            }
                            DownloadLocationMode.CUSTOM_SAF -> saveToSaf(
                                prefs.downloadCustomSafUri!!, finalFolder, finalFilename, mimeType, pushback, totalBytes, onProgress
                            )
                            DownloadLocationMode.PUBLIC_MUSIC_ARTSONG -> {
                                if (options.isVideo) {
                                    saveToPublicVideo(finalFolder, finalFilename, mimeType, taggedTrack, pushback, totalBytes, onProgress)
                                } else {
                                    saveToPublicMusic(finalFolder, finalFilename, mimeType, taggedTrack, prefs, pushback, totalBytes, onProgress)
                                }
                            }
                        }
                        savedUri
                    }
                }

                result.onSuccess { savedUri ->
                    if (options.isVideo && savedUri.isNotBlank()) {
                        onVideoDownloaded?.invoke(track, savedUri)
                    }
                    downloadDao.updateProgress(taskId, 100, DownloadStatus.COMPLETED, null)
                    logger.log("Downloads", "Completed download to $displayDest")
                    val kindLabel = if (options.isVideo) "video" else "track"
                    onDownloadStatusChanged?.invoke(track.title, true, isPublic, "Downloaded $kindLabel '${track.title}'")
                }.onFailure { err ->
                    val msg = err.message?.take(140)?.ifBlank { null } ?: "Download failed"
                    downloadDao.updateProgress(taskId, 0, DownloadStatus.FAILED, msg)
                    logger.log("Downloads", "Failed download ${track.title}: $msg")
                    onDownloadStatusChanged?.invoke(track.title, false, false, "Download failed: $msg")
                }
            } finally {
                activeTrackDownloads.remove(dlKey)
            }
        }
        return true
    }

    private suspend fun openSourceWithRetry(initialTrack: Track, isVideo: Boolean = false): OpenedDownloadSource {
        var currentTrack = initialTrack
        var lastError: Throwable? = null
        for (attempt in 0..1) {
            val uriStr = currentTrack.uri
            val uri = Uri.parse(uriStr)
            when (uri.scheme?.lowercase(Locale.US)) {
                "http", "https" -> {
                    if (DownloadTemplateEngine.isUnsupportedDownloadContentType(null, uriStr)) {
                        error("Segmented HLS/DASH stream cannot be downloaded directly.")
                    }
                    val reqBuilder = Request.Builder()
                        .url(uriStr)
                        .header("User-Agent", InnerTubeClient.userAgentForStreamUrl(uriStr))
                        .header("Accept", if (isVideo) "video/*, audio/*, */*;q=0.9" else "audio/*, */*;q=0.9")
                    InnerTubeClient.originForStreamUrl(uriStr)?.let { origin ->
                        reqBuilder.header("Origin", origin)
                        reqBuilder.header("Referer", "$origin/")
                    }
                    val resp = http.newCall(reqBuilder.build()).execute()
                    if (!resp.isSuccessful) {
                        val code = resp.code
                        resp.close()
                        val activeRefresher = if (isVideo) videoStreamRefresher else streamRefresher
                        val shouldRefresh = attempt == 0 &&
                            code in RETRYABLE_HTTP_CODES &&
                            activeRefresher != null &&
                            currentTrack.isResolvableOnlineTrack
                        if (shouldRefresh) {
                            logger.log("Downloads", "HTTP $code for ${currentTrack.title}; refreshing stream URL")
                            val refreshed = activeRefresher!!.invoke(currentTrack).getOrNull()
                            val nextUri = if (isVideo) refreshed?.videoStreamUrl else refreshed?.uri
                            if (refreshed != null && !nextUri.isNullOrBlank() && !nextUri.startsWith("ytm://")) {
                                currentTrack = refreshed.copy(uri = nextUri)
                                continue
                            }
                        }
                        lastError = IllegalStateException("HTTP $code while downloading media")
                        throw lastError
                    }
                    val contentType = resp.header("Content-Type")
                    val finalUrl = resp.request.url.toString()
                    if (DownloadTemplateEngine.isUnsupportedDownloadContentType(contentType, finalUrl)) {
                        resp.close()
                        val cleanMime = contentType?.substringBefore(';')?.trim().orEmpty()
                        val msg = if (cleanMime.contains("mpegurl", ignoreCase = true) ||
                            finalUrl.substringBefore('?').endsWith(".m3u8", ignoreCase = true)
                        ) {
                            "Segmented HLS/DASH stream cannot be downloaded directly."
                        } else {
                            "Server returned non-media content (${cleanMime.ifBlank { "unknown" }})"
                        }
                        error(msg)
                    }
                    val body = resp.body
                    if (body == null) {
                        resp.close()
                        error("Empty stream body")
                    }
                    return OpenedDownloadSource(
                        input = body.byteStream(),
                        contentLength = body.contentLength(),
                        contentType = contentType,
                        resolvedTrack = currentTrack.copy(uri = finalUrl),
                        closeable = resp
                    )
                }
                "file" -> {
                    val file = File(uri.path ?: error("Invalid file path"))
                    return OpenedDownloadSource(
                        input = FileInputStream(file),
                        contentLength = file.length(),
                        contentType = null,
                        resolvedTrack = currentTrack,
                        closeable = null
                    )
                }
                "content" -> {
                    val stream = context.contentResolver.openInputStream(uri) ?: error("Cannot open content URI")
                    return OpenedDownloadSource(
                        input = stream,
                        contentLength = -1L,
                        contentType = context.contentResolver.getType(uri),
                        resolvedTrack = currentTrack,
                        closeable = null
                    )
                }
                else -> error("Unsupported URI scheme: ${uri.scheme}")
            }
        }
        throw lastError ?: IllegalStateException("Download failed")
    }

    private suspend fun savePrivateVideoPackage(
        track: Track,
        ext: String,
        input: InputStream,
        contentLength: Long,
        onProgress: suspend (Int) -> Unit
    ): String {
        val dir = File(context.filesDir, "offline_videos").apply { mkdirs() }
        val vid = when {
            track.id.startsWith("ytm_") -> track.id.removePrefix("ytm_")
            else -> track.id
        }.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "video_${System.currentTimeMillis()}" }
        val outFile = File(dir, "$vid.${ext.trimStart('.').ifBlank { "mp4" }}")
        try {
            outFile.outputStream().use { out ->
                copyWithProgress(input, out, contentLength, onProgress)
            }
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            throw t
        }
        return Uri.fromFile(outFile).toString()
    }

    private suspend fun savePrivatePackage(
        relFolder: String,
        filename: String,
        track: Track,
        prefs: UserPreferences,
        input: InputStream,
        contentLength: Long,
        onProgress: suspend (Int) -> Unit
    ): String {
        val root = File(context.filesDir, ".private_offline").apply { mkdirs() }
        val rootCanonical = root.canonicalPath
        val nomedia = File(root, ".nomedia")
        if (!nomedia.exists()) nomedia.createNewFile()
        val targetDir = File(root, relFolder)
        val outFile = File(targetDir, filename)
        val outCanonical = outFile.canonicalPath
        val dirCanonical = targetDir.canonicalPath
        if ((dirCanonical != rootCanonical && !dirCanonical.startsWith(rootCanonical + File.separator)) ||
            !outCanonical.startsWith(rootCanonical + File.separator)
        ) {
            throw SecurityException("Invalid download destination")
        }
        targetDir.mkdirs()
        try {
            outFile.outputStream().use { out ->
                copyWithProgress(input, out, contentLength, onProgress)
            }
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            throw t
        }
        if (prefs.tagAlbumArtistOnDownload) {
            File(targetDir, "$filename.meta.txt").writeText(
                "title=${track.title}\nartist=${track.artist}\nalbum_artist=${track.albumArtist}\nalbum=${track.album}\n"
            )
        }
        return Uri.fromFile(outFile).toString()
    }

    private suspend fun saveToSaf(
        treeUriStr: String,
        relFolder: String,
        filename: String,
        mimeType: String,
        input: InputStream,
        contentLength: Long,
        onProgress: suspend (Int) -> Unit
    ): String {
        var currentDir = DocumentFile.fromTreeUri(context, Uri.parse(treeUriStr))
            ?: error("SAF folder unavailable")
        for (segment in relFolder.split('/').filter { it.isNotBlank() }) {
            currentDir = currentDir.findFile(segment) ?: currentDir.createDirectory(segment)
                ?: error("Cannot create folder $segment")
        }
        val doc = currentDir.createFile(mimeType, filename) ?: error("Cannot create file $filename")
        try {
            context.contentResolver.openOutputStream(doc.uri)?.use { out ->
                copyWithProgress(input, out, contentLength, onProgress)
            } ?: error("Cannot open SAF output stream")
        } catch (t: Throwable) {
            runCatching { doc.delete() }
            throw t
        }
        return doc.uri.toString()
    }

    private suspend fun saveToPublicVideo(
        relFolder: String,
        filename: String,
        mimeType: String,
        track: Track,
        input: InputStream,
        contentLength: Long,
        onProgress: suspend (Int) -> Unit
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, filename)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.TITLE, track.title)
                put(MediaStore.Video.Media.ARTIST, track.artist)
                put(MediaStore.Video.Media.ALBUM, track.album)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/artSie/$relFolder")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore video insert failed")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    copyWithProgress(input, out, contentLength, onProgress)
                } ?: error("Cannot open MediaStore video output stream")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                context.contentResolver.update(uri, doneValues, null, null)
            } catch (t: Throwable) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw t
            }
            return uri.toString()
        } else {
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            val dir = File(base, "artSie/$relFolder").apply { mkdirs() }
            val outFile = File(dir, filename)
            try {
                outFile.outputStream().use { out ->
                    copyWithProgress(input, out, contentLength, onProgress)
                }
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
                throw t
            }
            runCatching {
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            }
            return Uri.fromFile(outFile).toString()
        }
    }

    private suspend fun saveToPublicMusic(
        relFolder: String,
        filename: String,
        mimeType: String,
        track: Track,
        prefs: UserPreferences,
        input: InputStream,
        contentLength: Long,
        onProgress: suspend (Int) -> Unit
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, filename)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.TITLE, track.title)
                put(MediaStore.Audio.Media.ARTIST, track.artist)
                put(MediaStore.Audio.Media.ALBUM, track.album)
                if (prefs.tagAlbumArtistOnDownload) {
                    put("album_artist", track.albumArtist)
                }
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/artSie/$relFolder")
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore insert failed")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    copyWithProgress(input, out, contentLength, onProgress)
                } ?: error("Cannot open MediaStore output stream")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Audio.Media.IS_PENDING, 0)
                }
                context.contentResolver.update(uri, doneValues, null, null)
            } catch (t: Throwable) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw t
            }
            return uri.toString()
        } else {
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val dir = File(base, "artSie/$relFolder").apply { mkdirs() }
            val outFile = File(dir, filename)
            try {
                outFile.outputStream().use { out ->
                    copyWithProgress(input, out, contentLength, onProgress)
                }
            } catch (t: Throwable) {
                runCatching { outFile.delete() }
                throw t
            }
            runCatching {
                MediaScannerConnection.scanFile(context, arrayOf(outFile.absolutePath), arrayOf(mimeType), null)
            }
            return Uri.fromFile(outFile).toString()
        }
    }

    private suspend fun downloadAndMuxAdaptiveVideo(
        track: Track,
        prefs: UserPreferences,
        finalFolder: String,
        finalFilename: String,
        ext: String,
        mimeType: String,
        videoUrl: String,
        audioUrl: String,
        onProgress: suspend (Int) -> Unit
    ): String {
        val stamp = System.currentTimeMillis()
        val tmpDir = File(context.cacheDir, "video_mux_tmp").apply { mkdirs() }
        val tmpVideo = File(tmpDir, "vid_$stamp.$ext")
        val tmpAudio = File(tmpDir, "aud_$stamp.${if (ext == "webm") "webm" else "m4a"}")
        val tmpMuxed = File(tmpDir, "out_$stamp.$ext")

        try {
            // Step 1: Download video stream (4% -> 62%)
            downloadDirectToTempFile(videoUrl, tmpVideo, isVideo = true) { frac ->
                onProgress((4 + (frac * 58f)).toInt().coerceIn(4, 62))
            }
            // Step 2: Download companion audio stream (62% -> 84%)
            downloadDirectToTempFile(audioUrl, tmpAudio, isVideo = false) { frac ->
                onProgress((62 + (frac * 22f)).toInt().coerceIn(62, 84))
            }
            // Step 3: Native MediaMuxer remux without re-encoding (84% -> 95%)
            val outputFormat = if (ext == "webm") {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            }
            muxVideoAndAudioTracks(tmpVideo, tmpAudio, tmpMuxed, outputFormat)
            onProgress(96)

            // Step 4: Save muxed file to destination (96% -> 100%)
            val totalLen = tmpMuxed.length()
            val savedUri = FileInputStream(tmpMuxed).use { input ->
                when (prefs.downloadLocationMode) {
                    DownloadLocationMode.PRIVATE_HIDDEN ->
                        savePrivateVideoPackage(track, ext, input, totalLen) { onProgress(96 + ((it - 5) / 30).coerceIn(0, 3)) }
                    DownloadLocationMode.CUSTOM_SAF ->
                        saveToSaf(prefs.downloadCustomSafUri!!, finalFolder, finalFilename, mimeType, input, totalLen) {
                            onProgress(96 + ((it - 5) / 30).coerceIn(0, 3))
                        }
                    DownloadLocationMode.PUBLIC_MUSIC_ARTSONG ->
                        saveToPublicVideo(finalFolder, finalFilename, mimeType, track, input, totalLen) {
                            onProgress(96 + ((it - 5) / 30).coerceIn(0, 3))
                        }
                }
            }
            return savedUri
        } finally {
            runCatching { tmpVideo.delete() }
            runCatching { tmpAudio.delete() }
            runCatching { tmpMuxed.delete() }
        }
    }

    private suspend fun downloadDirectToTempFile(
        url: String,
        target: File,
        isVideo: Boolean,
        onFraction: suspend (Float) -> Unit
    ) {
        val reqBuilder = Request.Builder()
            .url(url)
            .header("User-Agent", InnerTubeClient.userAgentForStreamUrl(url))
            .header("Accept", if (isVideo) "video/*, */*;q=0.9" else "audio/*, */*;q=0.9")
        InnerTubeClient.originForStreamUrl(url)?.let { origin ->
            reqBuilder.header("Origin", origin)
            reqBuilder.header("Referer", "$origin/")
        }
        http.newCall(reqBuilder.build()).execute().use { resp ->
            if (!resp.isSuccessful) {
                error("HTTP ${resp.code} downloading ${if (isVideo) "video" else "audio"} stream")
            }
            val body = resp.body ?: error("Empty ${if (isVideo) "video" else "audio"} stream body")
            val totalLen = body.contentLength()
            val buf = ByteArray(64 * 1024)
            var copied = 0L
            body.byteStream().use { input ->
                target.outputStream().use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read == -1) break
                        output.write(buf, 0, read)
                        copied += read
                        if (totalLen > 0L) {
                            onFraction((copied.toFloat() / totalLen.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            }
            if (copied <= 0L) error("Downloaded ${if (isVideo) "video" else "audio"} stream was empty")
        }
    }

    private fun muxVideoAndAudioTracks(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        outputFormat: Int
    ) {
        val videoExtractor = MediaExtractor()
        val audioExtractor = MediaExtractor()
        var muxer: MediaMuxer? = null
        try {
            videoExtractor.setDataSource(videoFile.absolutePath)
            audioExtractor.setDataSource(audioFile.absolutePath)

            val videoTrackIdx = findTrackByMimePrefix(videoExtractor, "video/")
            if (videoTrackIdx < 0) error("No playable video track found in stream")
            val audioTrackIdx = findTrackByMimePrefix(audioExtractor, "audio/")
            if (audioTrackIdx < 0) error("No playable audio track found in companion stream")

            videoExtractor.selectTrack(videoTrackIdx)
            audioExtractor.selectTrack(audioTrackIdx)

            val videoFormat = videoExtractor.getTrackFormat(videoTrackIdx)
            val audioFormat = audioExtractor.getTrackFormat(audioTrackIdx)

            val maxVideoInput = if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 0
            val maxAudioInput = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 0
            val bufferSize = maxOf(maxVideoInput, maxAudioInput, 2 * 1024 * 1024)
            val byteBuffer = ByteBuffer.allocateDirect(bufferSize)
            val bufferInfo = MediaCodec.BufferInfo()

            muxer = MediaMuxer(outputFile.absolutePath, outputFormat)
            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            fun copySamples(extractor: MediaExtractor, targetTrack: Int) {
                while (true) {
                    bufferInfo.offset = 0
                    val sampleSize = extractor.readSampleData(byteBuffer, 0)
                    if (sampleSize < 0) break
                    bufferInfo.size = sampleSize
                    bufferInfo.presentationTimeUs = extractor.sampleTime.coerceAtLeast(0L)
                    bufferInfo.flags = extractor.sampleFlags
                    muxer.writeSampleData(targetTrack, byteBuffer, bufferInfo)
                    extractor.advance()
                }
            }

            copySamples(videoExtractor, outVideoTrack)
            copySamples(audioExtractor, outAudioTrack)
            muxer.stop()
        } catch (t: Throwable) {
            runCatching { outputFile.delete() }
            throw IllegalStateException("Could not combine video & audio: ${t.message ?: "unsupported codec"}", t)
        } finally {
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor.release() }
            runCatching { muxer?.release() }
        }
    }

    private fun findTrackByMimePrefix(extractor: MediaExtractor, prefix: String): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith(prefix, ignoreCase = true)) return i
        }
        return -1
    }

    private suspend fun copyWithProgress(
        input: InputStream,
        output: OutputStream,
        contentLength: Long,
        onProgress: suspend (Int) -> Unit
    ) {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var totalRead = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) break
            output.write(buffer, 0, read)
            totalRead += read
            if (contentLength > 0L) {
                val pct = (5 + ((totalRead * 94L) / contentLength)).toInt().coerceIn(5, 99)
                onProgress(pct)
            }
        }
        output.flush()
    }

    private fun formatDisplayDest(
        mode: DownloadLocationMode,
        relFolder: String,
        filename: String,
        isVideo: Boolean = false
    ): String = when (mode) {
        DownloadLocationMode.PUBLIC_MUSIC_ARTSONG ->
            if (isVideo) "Movies/artSie/$relFolder/$filename" else "Music/artSie/$relFolder/$filename"
        DownloadLocationMode.CUSTOM_SAF -> "SAF/$relFolder/$filename"
        DownloadLocationMode.PRIVATE_HIDDEN ->
            if (isVideo) "Offline Videos/$filename" else "Private Offline Package/$relFolder/$filename"
    }

    private fun readFullyUpTo(input: InputStream, target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val r = input.read(target, total, target.size - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun looksLikeHtmlOrPlaylist(bytes: ByteArray): Boolean {
        val text = bytes.toString(Charsets.UTF_8).trimStart().lowercase(Locale.US)
        return text.startsWith("<!doctype") ||
            text.startsWith("<html") ||
            text.startsWith("<head") ||
            text.startsWith("#extm3u") ||
            text.startsWith("<mpd")
    }

    private fun detectCodecFromMagic(bytes: ByteArray): AudioCodec? {
        if (bytes.size < 4) return null
        if (bytes[0] == 0x66.toByte() && bytes[1] == 0x4C.toByte() &&
            bytes[2] == 0x61.toByte() && bytes[3] == 0x43.toByte()
        ) return AudioCodec.FLAC
        if (bytes[0] == 0x4F.toByte() && bytes[1] == 0x67.toByte() &&
            bytes[2] == 0x67.toByte() && bytes[3] == 0x53.toByte()
        ) return AudioCodec.OPUS
        if (bytes[0] == 0x49.toByte() && bytes[1] == 0x44.toByte() && bytes[2] == 0x33.toByte()) {
            return AudioCodec.MP3
        }
        val b0 = bytes[0].toInt() and 0xFF
        val b1 = bytes[1].toInt() and 0xFF
        if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) return AudioCodec.MP3
        if (bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
            bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte()
        ) return AudioCodec.WAV
        if (bytes.size >= 8 &&
            bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() &&
            bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte()
        ) return AudioCodec.M4A
        if (bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
            bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
        ) return AudioCodec.WEBM
        return null
    }

    companion object {
        private const val COPY_BUFFER_BYTES = 16 * 1024
        private const val MAGIC_PEEK_BYTES = 16
        private val RETRYABLE_HTTP_CODES = setOf(401, 403, 404, 410)
    }
}
