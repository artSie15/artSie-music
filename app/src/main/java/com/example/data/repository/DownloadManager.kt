package com.example.data.repository

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaScannerConnection
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.DownloadDao
import com.example.data.model.AudioCodec
import com.example.data.model.DownloadFormatOption
import com.example.data.model.DownloadLocationMode
import com.example.data.model.DownloadRequestOptions
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.remote.InnerTubeClient
import com.example.data.remote.StreamRequestHeadersRegistry
import com.example.data.remote.YouTubeCipherSolver
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.PushbackInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

object DownloadTemplateEngine {
    const val DEFAULT_FILE_PATH_TEMPLATE = "{albumartist}/{album}/{artist} - {title}"
    const val DEFAULT_PLAYLIST_PATH_TEMPLATE = "Playlists/{playlist}/{tracknumber} - {artist} - {title}"

    val templateEditorChips = listOf(
        "{artist}",
        "{albumartist}",
        "{title}",
        "{album}",
        "{tracknumber}",
        "{playlist}"
    )

    val fileTemplatePresets = listOf(
        "{albumartist}/{album}/{artist} - {title}",
        "{artist} - {title}",
        "{albumartist}/{album}/{title}",
        "{albumartist}/{artist} - {album}/{artist} - {title}"
    )

    val playlistTemplatePresets = listOf(
        "Playlists/{playlist}/{tracknumber} - {artist} - {title}",
        "Playlists/{playlist}/{artist} - {title}"
    )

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
                baseMime.contains("webm") && (codec == AudioCodec.OPUS || baseMime.contains("opus")) -> return "opus" to "audio/ogg"
                baseMime.contains("webm") -> return "webm" to "audio/webm"
                baseMime.contains("opus") -> return "opus" to "audio/ogg"
                baseMime == "audio/ogg" || baseMime == "application/ogg" -> return "ogg" to "audio/ogg"
                baseMime == "audio/mpeg" || baseMime.contains("mp3") -> return "mp3" to "audio/mpeg"
                baseMime == "audio/mp4" || baseMime == "audio/x-m4a" || baseMime == "video/mp4" -> return "m4a" to "audio/mp4"
                baseMime == "audio/aac" || baseMime == "audio/aacp" -> return "m4a" to "audio/mp4"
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

    fun renderPathTemplate(
        pathTemplate: String,
        track: Track,
        playlistName: String? = null,
        extensionOverride: String? = null,
        customFileName: String? = null,
        isSingleSong: Boolean = false
    ): Pair<String, String> {
        val rawExt = extensionOverride?.trim()?.trimStart('.')?.lowercase(Locale.US)
            ?.takeIf { it.isNotBlank() }
            ?: resolveExtensionAndMime(track.codec, null, track.uri, track.fileName).first
        val safeExt = sanitizeSegment(rawExt.ifBlank { "m4a" })

        val trackNumToken = when {
            isSingleSong && playlistName.isNullOrBlank() -> ""
            track.trackNumber > 0 -> track.trackNumber.toString().padStart(2, '0')
            else -> ""
        }
        val albumValue = track.album.trim().takeUnless {
            it.equals("Unknown Album", ignoreCase = true) || it.equals("Single", ignoreCase = true)
        }.orEmpty()
        val artistValue = track.artist.trim().ifBlank { "Unknown Artist" }
        val albumArtistValue = track.albumArtist.trim().ifBlank { artistValue }
        val titleValue = track.title.trim().ifBlank { "Track" }
        val playlistValue = playlistName?.trim().orEmpty().ifBlank { "Library" }

        val replaced = pathTemplate.trim()
            .replace("{album_artist}", albumArtistValue)
            .replace("{albumartist}", albumArtistValue)
            .replace("{artist}", artistValue)
            .replace("{album}", albumValue)
            .replace("{title}", titleValue)
            .replace("{track_num}", trackNumToken)
            .replace("{tracknumber}", trackNumToken)
            .replace("{codec}", track.codec.label)
            .replace("{year}", track.year.toString())
            .replace("{playlist}", playlistValue)

        val cleanedSegments = replaced.split('/')
            .map { rawSeg ->
                rawSeg
                    .replace(Regex("^\\s*[-–—]+\\s*"), "")
                    .replace(Regex("\\s*[-–—]+\\s*$"), "")
                    .replace(Regex("\\s{2,}"), " ")
                    .trim()
            }
            .filter { it.isNotBlank() }
            .map { sanitizeSegment(it) }

        val folder = if (cleanedSegments.size > 1) {
            cleanedSegments.dropLast(1).joinToString("/")
        } else {
            ""
        }
        val baseName = if (!customFileName.isNullOrBlank()) {
            val trimmed = customFileName.trim()
            val stripped = if (trimmed.lowercase(Locale.US).endsWith(".$safeExt")) {
                trimmed.dropLast(safeExt.length + 1)
            } else {
                trimmed
            }
            sanitizeSegment(stripped)
        } else {
            cleanedSegments.lastOrNull() ?: sanitizeSegment(titleValue)
        }
        val filename = "$baseName.$safeExt"
        return folder to sanitizeSegment(filename)
    }

    fun renderPathForPrefs(
        prefs: UserPreferences,
        track: Track,
        playlistName: String? = null,
        extensionOverride: String? = null,
        customFileName: String? = null
    ): Pair<String, String> {
        val activeTemplate = if (!playlistName.isNullOrBlank()) {
            prefs.downloadPlaylistTemplate.ifBlank { DEFAULT_PLAYLIST_PATH_TEMPLATE }
        } else {
            prefs.downloadPathTemplate.ifBlank { DEFAULT_FILE_PATH_TEMPLATE }
        }
        return renderPathTemplate(
            pathTemplate = activeTemplate,
            track = track,
            playlistName = playlistName,
            extensionOverride = extensionOverride,
            customFileName = customFileName,
            isSingleSong = playlistName.isNullOrBlank() && track.trackNumber <= 0
        )
    }

    private fun applyTokens(template: String, track: Track, playlistName: String?): String {
        val replaced = template
            .replace("{album_artist}", sanitizeSegment(track.albumArtist.ifBlank { track.artist }))
            .replace("{albumartist}", sanitizeSegment(track.albumArtist.ifBlank { track.artist }))
            .replace("{artist}", sanitizeSegment(track.artist))
            .replace("{album}", sanitizeSegment(track.album))
            .replace("{title}", sanitizeSegment(track.title))
            .replace("{track_num}", track.trackNumber.toString().padStart(2, '0'))
            .replace("{tracknumber}", if (track.trackNumber > 0) track.trackNumber.toString().padStart(2, '0') else "")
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

private data class GoogleVideoFetchStrategy(
    val useOriginHeader: Boolean,
    val useQueryRange: Boolean,
    val useRangeHeader: Boolean
)

private class HttpStreamFailureException(
    val httpCode: Int,
    val failedUrl: String,
    val isVideo: Boolean,
    message: String
) : IllegalStateException(message)

private class VideoCandidateMismatchException(
    val failedUrl: String,
    message: String
) : IllegalStateException(message)

private class DownloadPausedException : CancellationException("Download paused")

private class DownloadStoppedException : CancellationException("Download stopped")

private class DownloadControlState(
    val taskId: String,
    val dlKey: String,
    initialProgress: Int = 0
) {
    val paused = AtomicBoolean(false)
    val stopped = AtomicBoolean(false)
    @Volatile var job: Job? = null
    @Volatile var lastProgress: Int = initialProgress
    @Volatile var currentTask: DownloadTask? = null
    @Volatile var activePartialPath: String? = null
    @Volatile var activeStreamUrl: String? = null
    private val activeCalls = ConcurrentHashMap.newKeySet<Call>()

    fun registerCall(call: Call) {
        activeCalls.add(call)
        if (paused.get() || stopped.get()) {
            runCatching { call.cancel() }
        }
    }

    fun unregisterCall(call: Call) {
        activeCalls.remove(call)
    }

    fun cancelActiveCalls() {
        activeCalls.forEach { runCatching { it.cancel() } }
    }

    fun checkActive() {
        if (stopped.get()) throw DownloadStoppedException()
        if (paused.get()) throw DownloadPausedException()
    }
}

private data class VerifiedVideoInfo(
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val rotation: Int,
    val videoMime: String,
    val audioMime: String?,
    val containerExt: String,
    val containerMime: String
) {
    val displayHeightPx: Int
        get() = when {
            width > 0 && height > 0 -> minOf(width, height)
            else -> height.coerceAtLeast(0)
        }
}

private data class VideoDownloadOutcome(
    val savedUri: String,
    val actualWidthPx: Int = 0,
    val actualHeightPx: Int = 0,
    val actualExt: String = "mp4",
    val actualSizeBytes: Long = -1L,
    val actualFileName: String = ""
) {
    fun summaryTag(requestedHeightPx: Int): String {
        val extTag = actualExt.uppercase(Locale.US).ifBlank { "MP4" }
        val resHeight = if (actualWidthPx > 0 && actualHeightPx > 0) {
            DownloadManager.canonicalVideoTierHeight(actualWidthPx, actualHeightPx)
        } else {
            requestedHeightPx
        }
        val tierTag = when {
            resHeight >= 2160 -> "4K"
            resHeight >= 1440 -> "2K"
            resHeight > 0 -> "${resHeight}P"
            else -> ""
        }
        val dimsTag = if (actualWidthPx > 0 && actualHeightPx > 0) "${actualWidthPx}×${actualHeightPx}" else ""
        val sizeTag = DownloadFormatOption.formatDownloadSize(actualSizeBytes).takeIf { actualSizeBytes > 0L }.orEmpty()
        return listOf(tierTag, dimsTag, extTag, sizeTag).filter { it.isNotBlank() }.joinToString(" • ")
    }
}

class DownloadManager(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val logger: DiagnosticLogger,
    sharedHttpClient: OkHttpClient = OkHttpClient(),
    private val streamRefresher: (suspend (Track) -> Result<Track>)? = null,
    private val videoStreamRefresher: (suspend (Track) -> Result<Track>)? = null,
    private val videoHeightStreamRefresher: (suspend (Track, Int) -> Result<Track>)? = null,
    private val audioFormatRefresher: (
        suspend (
            track: Track,
            preferredContainer: String?,
            preferredBitrateKbps: Int,
            excludedUrls: Set<String>,
            excludedClients: Set<String>
        ) -> List<DownloadFormatOption>
    )? = null,
    private val videoFormatRefresher: (
        suspend (
            track: Track,
            targetHeightPx: Int,
            preferredContainer: String?,
            excludedUrls: Set<String>,
            excludedClients: Set<String>
        ) -> List<DownloadFormatOption>
    )? = null,
    private val authHeadersProvider: ((String) -> Map<String, String>)? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val downloadDispatcher = Dispatcher().apply {
        maxRequests = 48
        maxRequestsPerHost = 24
    }
    private val http = sharedHttpClient.newBuilder()
        .dispatcher(downloadDispatcher)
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
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(35, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val activeTrackDownloads = ConcurrentHashMap<String, DownloadControlState>()
    private val activeControllers = ConcurrentHashMap<String, DownloadControlState>()
    private val activeKeepAliveTaskIds = LinkedHashSet<String>()
    private var foregroundTaskId: String? = null
    private val wakeLockGuard = Any()
    private var downloadWakeLock: PowerManager.WakeLock? = null
    private var downloadWifiLock: WifiManager.WifiLock? = null
    private val metaStore = DownloadTaskMetaStore(context)
    private val partialsDir by lazy {
        File(context.filesDir, "download_partials").apply { mkdirs() }
    }
    private val notificationController by lazy {
        DownloadNotificationController(
            context = context,
            onPause = { taskId -> pauseDownload(taskId) },
            onResume = { taskId -> resumeDownload(taskId, prefsProvider?.invoke()) },
            onStop = { taskId -> stopDownload(taskId) },
            onRemove = { taskId -> removeDownload(taskId) }
        )
    }

    var onDownloadStatusChanged: ((title: String, success: Boolean, isPublic: Boolean, message: String) -> Unit)? = null
    var onVideoDownloaded: ((track: Track, savedUri: String) -> Unit)? = null
    var onPublicFileSaved: ((savedUri: String, fileName: String) -> Unit)? = null
    var prefsProvider: (() -> UserPreferences)? = null

    val downloadMetasFlow: kotlinx.coroutines.flow.StateFlow<Map<String, DownloadTaskMeta>>
        get() = metaStore.metasFlow

    fun getDownloadMeta(taskId: String): DownloadTaskMeta? = metaStore.get(taskId)

    fun isDownloading(trackId: String, isVideo: Boolean = false): Boolean =
        activeTrackDownloads.containsKey(activeKey(trackId, isVideo))

    private fun activeKey(trackId: String, isVideo: Boolean): String =
        if (isVideo) "${trackId}_video" else trackId

    private fun safeTaskFileToken(taskId: String): String =
        taskId.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(80).ifBlank { "dl" }

    private fun partialFileFor(taskId: String, prefix: String, ext: String): File {
        val cleanExt = ext.trimStart('.').lowercase(Locale.US).ifBlank { "tmp" }
        return File(partialsDir, "${prefix}_${safeTaskFileToken(taskId)}.$cleanExt")
    }

    private fun acquireKeepAlive(task: DownloadTask, status: DownloadStatus, progress: Int) {
        notificationController.ensureInitialized()
        val isForegroundHost: Boolean
        synchronized(wakeLockGuard) {
            activeKeepAliveTaskIds.add(task.id)
            if (foregroundTaskId == null) {
                foregroundTaskId = task.id
            }
            isForegroundHost = foregroundTaskId == task.id
            runCatching {
                val pm = context.getSystemService(PowerManager::class.java)
                if (pm != null) {
                    val wl = downloadWakeLock ?: pm.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "artSie:DownloadWakeLock"
                    ).apply {
                        setReferenceCounted(false)
                        downloadWakeLock = this
                    }
                    wl.acquire(WAKE_LOCK_TIMEOUT_MS)
                }
            }
            runCatching {
                val wm = context.applicationContext.getSystemService(WifiManager::class.java)
                if (wm != null) {
                    val lockMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                    } else {
                        @Suppress("DEPRECATION")
                        WifiManager.WIFI_MODE_FULL_HIGH_PERF
                    }
                    val wifi = downloadWifiLock ?: wm.createWifiLock(
                        lockMode,
                        "artSie:DownloadWifiLock"
                    ).apply {
                        setReferenceCounted(false)
                        downloadWifiLock = this
                    }
                    if (!wifi.isHeld) wifi.acquire()
                }
            }
        }
        if (isForegroundHost) {
            notificationController.cancel(task.id)
            val started = DownloadKeepAliveService.startOrUpdate(context, task, status, progress)
            if (!started) {
                synchronized(wakeLockGuard) {
                    if (foregroundTaskId == task.id) foregroundTaskId = null
                }
                notificationController.showOrUpdate(task, statusOverride = status, progressOverride = progress)
            }
        } else {
            notificationController.showOrUpdate(task, statusOverride = status, progressOverride = progress)
        }
    }

    private fun updateDownloadNotification(
        task: DownloadTask,
        status: DownloadStatus,
        progress: Int,
        detailMessage: String? = null
    ) {
        val isActive = status == DownloadStatus.QUEUED || status == DownloadStatus.DOWNLOADING
        val isForegroundHost = synchronized(wakeLockGuard) { foregroundTaskId == task.id }
        if (isActive && isForegroundHost) {
            notificationController.cancel(task.id)
            val started = DownloadKeepAliveService.startOrUpdate(context, task, status, progress, detailMessage)
            if (!started) {
                synchronized(wakeLockGuard) {
                    if (foregroundTaskId == task.id) foregroundTaskId = null
                }
                notificationController.showOrUpdate(
                    task = task,
                    statusOverride = status,
                    progressOverride = progress,
                    detailMessage = detailMessage
                )
            }
        } else {
            notificationController.showOrUpdate(
                task = task,
                statusOverride = status,
                progressOverride = progress,
                detailMessage = detailMessage
            )
        }
    }

    private fun releaseKeepAlive(taskId: String) {
        var stopService = false
        var promoteTask: DownloadTask? = null
        var promoteStatus: DownloadStatus = DownloadStatus.DOWNLOADING
        var promoteProgress = 0
        synchronized(wakeLockGuard) {
            activeKeepAliveTaskIds.remove(taskId)
            if (activeKeepAliveTaskIds.isEmpty()) {
                foregroundTaskId = null
                runCatching {
                    downloadWakeLock?.let { if (it.isHeld) it.release() }
                }
                runCatching {
                    downloadWifiLock?.let { if (it.isHeld) it.release() }
                }
                stopService = true
            } else if (foregroundTaskId == taskId) {
                val nextTaskId = activeKeepAliveTaskIds.first()
                foregroundTaskId = nextTaskId
                val nextCtrl = activeControllers[nextTaskId]
                val nextTask = nextCtrl?.currentTask
                if (nextTask != null) {
                    promoteTask = nextTask
                    promoteStatus = nextTask.status
                    promoteProgress = nextCtrl.lastProgress
                } else {
                    foregroundTaskId = null
                    stopService = true
                }
            }
        }
        when {
            stopService -> DownloadKeepAliveService.stop(context)
            promoteTask != null -> {
                val taskToPromote = promoteTask!!
                notificationController.cancel(taskToPromote.id)
                val started = DownloadKeepAliveService.startOrUpdate(
                    context = context,
                    task = taskToPromote,
                    status = promoteStatus,
                    progress = promoteProgress
                )
                if (!started) {
                    synchronized(wakeLockGuard) {
                        if (foregroundTaskId == taskToPromote.id) foregroundTaskId = null
                    }
                    notificationController.showOrUpdate(
                        task = taskToPromote,
                        statusOverride = promoteStatus,
                        progressOverride = promoteProgress
                    )
                }
            }
        }
    }

    private fun cleanupPartialsForTask(taskId: String) {
        val token = safeTaskFileToken(taskId)
        metaStore.get(taskId)?.partialFilePath?.let { path ->
            runCatching { File(path).delete() }
        }
        runCatching {
            partialsDir.listFiles()?.forEach { f ->
                if (f.isFile && f.name.contains("_${token}.")) {
                    runCatching { f.delete() }
                }
            }
        }
    }

    private fun executeTracked(req: Request, control: DownloadControlState?): okhttp3.Response {
        control?.checkActive()
        val call = http.newCall(req)
        control?.registerCall(call)
        return try {
            val resp = call.execute()
            if (control != null && (control.paused.get() || control.stopped.get())) {
                resp.close()
                control.checkActive()
            }
            resp
        } catch (t: Throwable) {
            control?.checkActive()
            throw t
        } finally {
            control?.unregisterCall(call)
        }
    }

    fun pauseDownload(taskId: String) {
        val controller = activeControllers[taskId]
        if (controller != null) {
            if (controller.stopped.get()) return
            controller.paused.set(true)
            controller.cancelActiveCalls()
            val pct = controller.lastProgress.coerceIn(0, 99)
            val snapshotTask = controller.currentTask
            controller.activePartialPath?.let { path ->
                metaStore.update(taskId) {
                    it.copy(
                        partialFilePath = path,
                        partialStreamUrl = controller.activeStreamUrl ?: it.partialStreamUrl,
                        progressPercent = pct
                    )
                }
            }
            scope.launch {
                downloadDao.updateProgress(taskId, pct, DownloadStatus.PAUSED, null)
                releaseKeepAlive(taskId)
                val task = snapshotTask ?: downloadDao.getTaskById(taskId)
                if (task != null) {
                    notificationController.showOrUpdate(
                        task = task,
                        statusOverride = DownloadStatus.PAUSED,
                        progressOverride = pct
                    )
                }
            }
        } else {
            scope.launch {
                val task = downloadDao.getTaskById(taskId) ?: return@launch
                if (task.status == DownloadStatus.QUEUED || task.status == DownloadStatus.DOWNLOADING) {
                    val pct = task.progressPercent.coerceIn(0, 99)
                    downloadDao.updateProgress(taskId, pct, DownloadStatus.PAUSED, null)
                    notificationController.showOrUpdate(
                        task = task,
                        statusOverride = DownloadStatus.PAUSED,
                        progressOverride = pct
                    )
                }
            }
        }
    }

    fun stopDownload(taskId: String) {
        val controller = activeControllers[taskId]
        if (controller != null) {
            controller.stopped.set(true)
            controller.paused.set(false)
            controller.cancelActiveCalls()
            controller.job?.cancel()
            val pct = controller.lastProgress.coerceIn(0, 99)
            val snapshotTask = controller.currentTask
            scope.launch {
                cleanupPartialsForTask(taskId)
                metaStore.update(taskId) {
                    it.copy(partialFilePath = null, partialStreamUrl = null, progressPercent = 0)
                }
                downloadDao.updateProgress(taskId, pct, DownloadStatus.STOPPED, null)
                releaseKeepAlive(taskId)
                val task = snapshotTask ?: downloadDao.getTaskById(taskId)
                if (task != null) {
                    notificationController.showOrUpdate(
                        task = task,
                        statusOverride = DownloadStatus.STOPPED,
                        progressOverride = pct
                    )
                }
            }
        } else {
            scope.launch {
                cleanupPartialsForTask(taskId)
                metaStore.update(taskId) {
                    it.copy(partialFilePath = null, partialStreamUrl = null, progressPercent = 0)
                }
                val task = downloadDao.getTaskById(taskId) ?: return@launch
                if (task.status != DownloadStatus.COMPLETED) {
                    downloadDao.updateProgress(taskId, task.progressPercent.coerceIn(0, 99), DownloadStatus.STOPPED, null)
                    releaseKeepAlive(taskId)
                    notificationController.showOrUpdate(
                        task = task,
                        statusOverride = DownloadStatus.STOPPED,
                        progressOverride = task.progressPercent.coerceIn(0, 99)
                    )
                }
            }
        }
    }

    fun removeDownload(taskId: String) {
        val controller = activeControllers.remove(taskId)
        if (controller != null) {
            controller.stopped.set(true)
            controller.paused.set(false)
            controller.cancelActiveCalls()
            controller.job?.cancel()
            activeTrackDownloads.remove(controller.dlKey, controller)
        }
        releaseKeepAlive(taskId)
        notificationController.cancel(taskId)
        scope.launch {
            cleanupPartialsForTask(taskId)
            metaStore.remove(taskId)
            downloadDao.deleteTask(taskId)
        }
    }

    fun resumeDownload(taskId: String, prefsOverride: UserPreferences? = null): Boolean {
        val existingController = activeControllers[taskId]
        if (existingController != null && !existingController.paused.get() && !existingController.stopped.get()) {
            return false
        }
        val activePrefs = prefsOverride ?: prefsProvider?.invoke() ?: UserPreferences()
        if (activePrefs.downloadWifiOnly && !isWifiConnected()) {
            onDownloadStatusChanged?.invoke(
                "Download",
                false,
                false,
                "Download blocked: Wi-Fi only is enabled"
            )
            return false
        }
        scope.launch {
            val task = downloadDao.getTaskById(taskId)
            val meta = metaStore.get(taskId)
            val resumeTrack = meta?.track ?: if (task != null) {
                Track(
                    id = task.trackId,
                    title = task.title,
                    artist = task.artist,
                    albumArtist = task.albumArtist,
                    album = task.album,
                    uri = task.sourceUri,
                    fileName = task.destinationPath.substringAfterLast('/')
                )
            } else {
                return@launch
            }
            val resumeOptions = meta?.options ?: DownloadRequestOptions(
                isVideo = task?.destinationPath?.contains("Movies/", ignoreCase = true) == true ||
                    task?.destinationPath?.contains("Offline Videos", ignoreCase = true) == true
            )
            val resumePlaylist = meta?.playlistName
            val startProgress = (task?.progressPercent ?: meta?.progressPercent ?: 0).coerceIn(0, 99)
            launchDownloadTask(
                taskId = taskId,
                track = resumeTrack,
                prefs = activePrefs,
                playlistName = resumePlaylist,
                options = resumeOptions,
                createdAt = task?.createdAt ?: meta?.createdAt ?: System.currentTimeMillis(),
                initialProgress = startProgress,
                resumeFromPartial = !meta?.partialFilePath.isNullOrBlank(),
                resumePartialPath = meta?.partialFilePath,
                resumeStreamUrl = meta?.partialStreamUrl
            )
        }
        return true
    }

    /**
     * Enqueues a background download for [track]. Returns `false` if this track already has
     * an active download of the same media type in progress.
     */
    fun isWifiConnected(): Boolean {
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching true
            val network = cm.activeNetwork ?: return@runCatching false
            val caps = cm.getNetworkCapabilities(network) ?: return@runCatching false
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        }.getOrDefault(true)
    }

    fun enqueueDownload(
        track: Track,
        prefs: UserPreferences,
        playlistName: String? = null,
        options: DownloadRequestOptions = DownloadRequestOptions()
    ): Boolean {
        if (prefs.downloadWifiOnly && !isWifiConnected()) {
            onDownloadStatusChanged?.invoke(
                track.title,
                false,
                false,
                "Download blocked: Wi-Fi only is enabled"
            )
            return false
        }
        val dlKey = activeKey(track.id, options.isVideo)
        val taskId = "dl_${track.id}_${System.currentTimeMillis()}"
        val control = DownloadControlState(taskId, dlKey, initialProgress = 2)
        if (activeTrackDownloads.putIfAbsent(dlKey, control) != null) {
            return false
        }
        val job = launchDownloadTaskInternal(
            control = control,
            track = track,
            prefs = prefs,
            playlistName = playlistName,
            options = options,
            createdAt = System.currentTimeMillis(),
            initialProgress = 2,
            resumeFromPartial = false,
            resumePartialPath = null,
            resumeStreamUrl = null
        )
        control.job = job
        return true
    }

    private fun launchDownloadTask(
        taskId: String,
        track: Track,
        prefs: UserPreferences,
        playlistName: String?,
        options: DownloadRequestOptions,
        createdAt: Long,
        initialProgress: Int,
        resumeFromPartial: Boolean,
        resumePartialPath: String?,
        resumeStreamUrl: String?
    ): Boolean {
        val dlKey = activeKey(track.id, options.isVideo)
        val existingOwner = activeTrackDownloads[dlKey]
        if (existingOwner != null && existingOwner.taskId != taskId) {
            return false
        }
        val control = DownloadControlState(taskId, dlKey, initialProgress)
        activeTrackDownloads[dlKey] = control
        val job = launchDownloadTaskInternal(
            control = control,
            track = track,
            prefs = prefs,
            playlistName = playlistName,
            options = options,
            createdAt = createdAt,
            initialProgress = initialProgress,
            resumeFromPartial = resumeFromPartial,
            resumePartialPath = resumePartialPath,
            resumeStreamUrl = resumeStreamUrl
        )
        control.job = job
        return true
    }

    private fun launchDownloadTaskInternal(
        control: DownloadControlState,
        track: Track,
        prefs: UserPreferences,
        playlistName: String?,
        options: DownloadRequestOptions,
        createdAt: Long,
        initialProgress: Int,
        resumeFromPartial: Boolean,
        resumePartialPath: String?,
        resumeStreamUrl: String?
    ): Job {
        val taskId = control.taskId
        val dlKey = control.dlKey
        activeControllers[taskId] = control

        return scope.launch {
            val isPrivate = prefs.downloadLocationMode == DownloadLocationMode.PRIVATE_HIDDEN
            val isPublic = prefs.downloadLocationMode == DownloadLocationMode.PUBLIC_MUSIC_ARTSONG
            val (initialFolder, initialFilename) = DownloadTemplateEngine.renderPathForPrefs(
                prefs = prefs,
                track = track,
                playlistName = playlistName,
                extensionOverride = options.extensionOverride ?: if (options.isVideo) "mp4" else null,
                customFileName = options.customFileName
            )
            var displayDest = formatDisplayDest(
                mode = prefs.downloadLocationMode,
                relFolder = initialFolder,
                filename = initialFilename,
                isVideo = options.isVideo
            )
            var currentTask = DownloadTask(
                id = taskId,
                trackId = track.id,
                title = track.title,
                artist = track.artist,
                albumArtist = if (prefs.tagAlbumArtistOnDownload) track.albumArtist else track.artist,
                album = track.album,
                sourceUri = track.canonicalStableUri,
                destinationPath = displayDest,
                isPrivatePackage = isPrivate,
                progressPercent = initialProgress.coerceIn(0, 99),
                status = DownloadStatus.DOWNLOADING,
                createdAt = createdAt
            )
            control.currentTask = currentTask

            metaStore.put(
                DownloadTaskMeta(
                    taskId = taskId,
                    track = track,
                    playlistName = playlistName,
                    options = options,
                    partialFilePath = if (resumeFromPartial) resumePartialPath else null,
                    partialStreamUrl = if (resumeFromPartial) resumeStreamUrl else null,
                    progressPercent = initialProgress.coerceIn(0, 99),
                    isVideo = options.isVideo,
                    createdAt = createdAt
                )
            )

            try {
                downloadDao.upsertTask(currentTask)
                acquireKeepAlive(
                    task = currentTask,
                    status = DownloadStatus.DOWNLOADING,
                    progress = currentTask.progressPercent
                )

                // SD Card / SAF unmount safety check
                if (prefs.downloadLocationMode == DownloadLocationMode.CUSTOM_SAF) {
                    val safStr = prefs.downloadCustomSafUri
                    val root = safStr?.let { DocumentFile.fromTreeUri(context, Uri.parse(it)) }
                    if (root == null || !root.exists() || !root.canWrite()) {
                        val msg = "Storage unmounted or SAF permission unavailable"
                        downloadDao.updateProgress(taskId, initialProgress, DownloadStatus.PAUSED_UNMOUNTED, msg)
                        releaseKeepAlive(taskId)
                        notificationController.showOrUpdate(
                            task = currentTask,
                            statusOverride = DownloadStatus.PAUSED_UNMOUNTED,
                            progressOverride = initialProgress,
                            detailMessage = msg
                        )
                        logger.log("Downloads", "Paused download (unmounted SAF target): $displayDest")
                        onDownloadStatusChanged?.invoke(track.title, false, false, msg)
                        return@launch
                    }
                }

                val result = runCatching {
                    var lastReportedPct = initialProgress.coerceIn(0, 99)
                    var lastReportMs = 0L
                    var lastNotifMs = 0L
                    val onProgress: suspend (Int) -> Unit = { pct ->
                        control.checkActive()
                        val clamped = pct.coerceIn(0, 99)
                        val monotonic = maxOf(lastReportedPct, clamped)
                        control.lastProgress = monotonic
                        val now = System.currentTimeMillis()
                        if (monotonic > lastReportedPct && (monotonic - lastReportedPct >= 1 || now - lastReportMs >= 200L || monotonic >= 99)) {
                            lastReportedPct = monotonic
                            lastReportMs = now
                            currentTask = currentTask.copy(progressPercent = monotonic, status = DownloadStatus.DOWNLOADING)
                            control.currentTask = currentTask
                            downloadDao.updateProgress(taskId, monotonic, DownloadStatus.DOWNLOADING, null)
                            if (now - lastNotifMs >= 450L || monotonic >= 99) {
                                lastNotifMs = now
                                updateDownloadNotification(
                                    task = currentTask,
                                    status = DownloadStatus.DOWNLOADING,
                                    progress = monotonic
                                )
                            }
                        }
                    }

                    if (options.isVideo && track.isYouTubeMusicTrack && !track.uri.startsWith("file://") && !track.uri.startsWith("content://")) {
                        return@runCatching downloadVideoWithResolutionFallback(
                            track = track,
                            prefs = prefs,
                            playlistName = playlistName,
                            options = options,
                            initialTask = currentTask,
                            control = control,
                            resumePartialPath = if (resumeFromPartial) resumePartialPath else null,
                            resumeStreamUrl = if (resumeFromPartial) resumeStreamUrl else null,
                            onDisplayDestChanged = { nextDest ->
                                if (nextDest != displayDest) {
                                    displayDest = nextDest
                                    currentTask = currentTask.copy(
                                        destinationPath = nextDest,
                                        progressPercent = lastReportedPct.coerceAtLeast(4)
                                    )
                                    control.currentTask = currentTask
                                    downloadDao.upsertTask(currentTask)
                                }
                            },
                            onProgress = onProgress
                        )
                    }

                    if (!options.isVideo && track.isYouTubeMusicTrack && !track.uri.startsWith("file://") && !track.uri.startsWith("content://")) {
                        return@runCatching downloadAudioWithFormatFallback(
                            track = track,
                            prefs = prefs,
                            playlistName = playlistName,
                            options = options,
                            control = control,
                            resumePartialPath = if (resumeFromPartial) resumePartialPath else null,
                            resumeStreamUrl = if (resumeFromPartial) resumeStreamUrl else null,
                            onDisplayDestChanged = { nextDest ->
                                if (nextDest != displayDest) {
                                    displayDest = nextDest
                                    currentTask = currentTask.copy(
                                        destinationPath = nextDest,
                                        progressPercent = lastReportedPct.coerceAtLeast(4)
                                    )
                                    control.currentTask = currentTask
                                    downloadDao.upsertTask(currentTask)
                                }
                            },
                            onProgress = onProgress
                        )
                    }

                    val isAdaptiveVideoMux = options.isVideo &&
                        options.isAdaptiveVideo &&
                        !options.companionAudioUrl.isNullOrBlank()

                    if (isAdaptiveVideoMux) {
                        val ext = (options.extensionOverride ?: "mp4").trimStart('.').lowercase(Locale.US)
                            .ifBlank { "mp4" }
                        val (finalFolder, finalFilename) = DownloadTemplateEngine.renderPathForPrefs(
                            prefs = prefs,
                            track = track,
                            playlistName = playlistName,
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
                            currentTask = currentTask.copy(
                                destinationPath = finalDisplayDest,
                                progressPercent = lastReportedPct.coerceAtLeast(4)
                            )
                            control.currentTask = currentTask
                            downloadDao.upsertTask(currentTask)
                        }
                        return@runCatching downloadAndMuxAdaptiveVideo(
                            track = track,
                            prefs = prefs,
                            playlistName = playlistName,
                            customFileName = options.customFileName,
                            expectedExt = ext,
                            targetHeightPx = options.targetHeightPx,
                            strictHeightCheck = false,
                            requireMp4 = ext == "mp4",
                            videoUrl = track.uri,
                            audioUrl = options.companionAudioUrl!!,
                            control = control,
                            onDisplayDestChanged = { nextDest ->
                                if (nextDest != displayDest) {
                                    displayDest = nextDest
                                    currentTask = currentTask.copy(
                                        destinationPath = nextDest,
                                        progressPercent = lastReportedPct.coerceAtLeast(4)
                                    )
                                    control.currentTask = currentTask
                                    downloadDao.upsertTask(currentTask)
                                }
                            },
                            onProgress = onProgress
                        )
                    }

                    val preparedTrack = if (options.isVideo && track.isUnresolvedRemoteUri) {
                        val refreshed = if (options.targetHeightPx > 0 && videoHeightStreamRefresher != null) {
                            videoHeightStreamRefresher.invoke(track, options.targetHeightPx).getOrElse { throw it }
                        } else {
                            val refresher = videoStreamRefresher ?: error("No video stream resolver configured for ${track.title}")
                            refresher(track).getOrElse { throw it }
                        }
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

                    openSourceWithRetry(preparedTrack, isVideo = options.isVideo, control = control).use { opened ->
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
                        val effectiveCodec = when {
                            magicCodec == AudioCodec.WEBM && opened.resolvedTrack.codec == AudioCodec.OPUS -> AudioCodec.OPUS
                            magicCodec != null -> magicCodec
                            else -> opened.resolvedTrack.codec
                        }
                        val serverMime = opened.contentType?.substringBefore(';')?.trim()?.lowercase(Locale.US).orEmpty()
                        val hasConcreteServerMime = serverMime.isNotBlank() &&
                            serverMime != "application/octet-stream" &&
                            serverMime != "binary/octet-stream"
                        val (ext, mimeType) = when {
                            options.isVideo -> {
                                val videoMagic = detectVideoContainerFromMagic(sniffedBytes)
                                when {
                                    videoMagic != null -> videoMagic
                                    !options.extensionOverride.isNullOrBlank() && !options.mimeTypeOverride.isNullOrBlank() ->
                                        options.extensionOverride.trimStart('.').lowercase(Locale.US) to options.mimeTypeOverride
                                    else -> DownloadTemplateEngine.resolveExtensionAndMime(
                                        codec = effectiveCodec,
                                        contentType = if (hasConcreteServerMime) opened.contentType else options.mimeTypeOverride,
                                        url = opened.resolvedTrack.uri,
                                        fallbackFileName = opened.resolvedTrack.fileName,
                                        isVideo = true
                                    )
                                }
                            }
                            magicCodec != null -> {
                                DownloadTemplateEngine.resolveExtensionAndMime(
                                    codec = effectiveCodec,
                                    contentType = null,
                                    url = "",
                                    fallbackFileName = "",
                                    isVideo = false
                                )
                            }
                            else -> {
                                DownloadTemplateEngine.resolveExtensionAndMime(
                                    codec = effectiveCodec,
                                    contentType = if (hasConcreteServerMime) opened.contentType else options.mimeTypeOverride,
                                    url = opened.resolvedTrack.uri,
                                    fallbackFileName = opened.resolvedTrack.fileName,
                                    isVideo = false
                                )
                            }
                        }
                        val taggedTrack = opened.resolvedTrack.copy(codec = effectiveCodec)
                        val (finalFolder, finalFilename) = DownloadTemplateEngine.renderPathForPrefs(
                            prefs = prefs,
                            track = taggedTrack,
                            playlistName = playlistName,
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
                            currentTask = currentTask.copy(
                                destinationPath = finalDisplayDest,
                                progressPercent = lastReportedPct.coerceAtLeast(5)
                            )
                            control.currentTask = currentTask
                            downloadDao.upsertTask(currentTask)
                        }

                        val totalBytes = if (opened.contentLength > 0L) opened.contentLength else options.estimatedSizeBytes
                        val savedUri = when (prefs.downloadLocationMode) {
                            DownloadLocationMode.PRIVATE_HIDDEN -> {
                                if (options.isVideo) {
                                    savePrivateVideoPackage(taggedTrack, ext, pushback, totalBytes, control, onProgress)
                                } else {
                                    savePrivatePackage(finalFolder, finalFilename, taggedTrack, prefs, pushback, totalBytes, control, onProgress)
                                }
                            }
                            DownloadLocationMode.CUSTOM_SAF -> saveToSaf(
                                prefs.downloadCustomSafUri!!, finalFolder, finalFilename, mimeType, pushback, totalBytes, control, onProgress
                            )
                            DownloadLocationMode.PUBLIC_MUSIC_ARTSONG -> {
                                if (options.isVideo) {
                                    saveToPublicVideo(finalFolder, finalFilename, mimeType, taggedTrack, pushback, totalBytes, control = control, onProgress = onProgress)
                                } else {
                                    saveToPublicMusic(finalFolder, finalFilename, mimeType, taggedTrack, prefs, pushback, totalBytes, control, onProgress)
                                }
                            }
                        }
                        VideoDownloadOutcome(
                            savedUri = savedUri,
                            actualExt = ext,
                            actualSizeBytes = totalBytes,
                            actualFileName = finalFilename
                        )
                    }
                }

                result.onSuccess { outcome ->
                    val savedUri = outcome.savedUri
                    if (options.isVideo && savedUri.isNotBlank()) {
                        onVideoDownloaded?.invoke(track, savedUri)
                    }
                    if (isPublic && savedUri.isNotBlank()) {
                        onPublicFileSaved?.invoke(savedUri, outcome.actualFileName)
                    }
                    cleanupPartialsForTask(taskId)
                    metaStore.update(taskId) {
                        it.copy(partialFilePath = null, partialStreamUrl = null, savedUri = savedUri, progressPercent = 100)
                    }
                    downloadDao.updateProgress(taskId, 100, DownloadStatus.COMPLETED, null)
                    logger.log("Downloads", "Completed download to $displayDest")
                    val message = if (options.isVideo) {
                        "Downloaded video '${track.title}' (${outcome.summaryTag(options.targetHeightPx)})"
                    } else {
                        val extTag = outcome.actualExt.uppercase(Locale.US).ifBlank { "" }
                        val sizeTag = DownloadFormatOption.formatDownloadSize(outcome.actualSizeBytes)
                            .takeIf { outcome.actualSizeBytes > 0L }.orEmpty()
                        val badge = listOf(extTag, sizeTag).filter { it.isNotBlank() }.joinToString(" • ")
                        if (badge.isNotBlank()) "Downloaded '${track.title}' ($badge)" else "Downloaded track '${track.title}'"
                    }
                    releaseKeepAlive(taskId)
                    notificationController.showOrUpdate(
                        task = currentTask.copy(progressPercent = 100, status = DownloadStatus.COMPLETED),
                        statusOverride = DownloadStatus.COMPLETED,
                        progressOverride = 100,
                        detailMessage = message
                    )
                    onDownloadStatusChanged?.invoke(track.title, true, isPublic, message)
                }.onFailure { err ->
                    when {
                        err is DownloadStoppedException || control.stopped.get() -> {
                            cleanupPartialsForTask(taskId)
                            metaStore.update(taskId) {
                                it.copy(partialFilePath = null, partialStreamUrl = null, progressPercent = 0)
                            }
                            releaseKeepAlive(taskId)
                            if (activeControllers.containsKey(taskId)) {
                                val pct = control.lastProgress.coerceIn(0, 99)
                                downloadDao.updateProgress(taskId, pct, DownloadStatus.STOPPED, null)
                                notificationController.showOrUpdate(
                                    task = currentTask.copy(progressPercent = pct, status = DownloadStatus.STOPPED),
                                    statusOverride = DownloadStatus.STOPPED,
                                    progressOverride = pct
                                )
                            }
                        }
                        err is DownloadPausedException || control.paused.get() -> {
                            val pct = control.lastProgress.coerceIn(0, 99)
                            metaStore.update(taskId) {
                                it.copy(
                                    partialFilePath = control.activePartialPath ?: it.partialFilePath,
                                    partialStreamUrl = control.activeStreamUrl ?: it.partialStreamUrl,
                                    progressPercent = pct
                                )
                            }
                            downloadDao.updateProgress(taskId, pct, DownloadStatus.PAUSED, null)
                            releaseKeepAlive(taskId)
                            notificationController.showOrUpdate(
                                task = currentTask.copy(progressPercent = pct, status = DownloadStatus.PAUSED),
                                statusOverride = DownloadStatus.PAUSED,
                                progressOverride = pct
                            )
                        }
                        else -> {
                            val msg = err.message?.take(140)?.ifBlank { null } ?: "Download failed"
                            val keepPartial = err is IOException &&
                                !control.activePartialPath.isNullOrBlank() &&
                                File(control.activePartialPath!!).let { it.exists() && it.length() > 0L }
                            val preservedPct = if (keepPartial) control.lastProgress.coerceIn(0, 99) else 0
                            if (keepPartial) {
                                metaStore.update(taskId) {
                                    it.copy(
                                        partialFilePath = control.activePartialPath ?: it.partialFilePath,
                                        partialStreamUrl = control.activeStreamUrl ?: it.partialStreamUrl,
                                        progressPercent = preservedPct
                                    )
                                }
                            } else {
                                cleanupPartialsForTask(taskId)
                                metaStore.update(taskId) {
                                    it.copy(partialFilePath = null, partialStreamUrl = null, progressPercent = 0)
                                }
                            }
                            downloadDao.updateProgress(taskId, preservedPct, DownloadStatus.FAILED, msg)
                            releaseKeepAlive(taskId)
                            notificationController.showOrUpdate(
                                task = currentTask.copy(progressPercent = preservedPct, status = DownloadStatus.FAILED, errorMessage = msg),
                                statusOverride = DownloadStatus.FAILED,
                                progressOverride = preservedPct,
                                detailMessage = msg
                            )
                            logger.log("Downloads", "Failed download ${track.title}: $msg")
                            onDownloadStatusChanged?.invoke(track.title, false, false, "Download failed: $msg")
                        }
                    }
                }
            } finally {
                activeControllers.remove(taskId, control)
                activeTrackDownloads.remove(dlKey, control)
                releaseKeepAlive(taskId)
            }
        }
    }

    private suspend fun downloadAudioWithFormatFallback(
        track: Track,
        prefs: UserPreferences,
        playlistName: String?,
        options: DownloadRequestOptions,
        control: DownloadControlState? = null,
        resumePartialPath: String? = null,
        resumeStreamUrl: String? = null,
        onDisplayDestChanged: suspend (String) -> Unit,
        onProgress: suspend (Int) -> Unit
    ): VideoDownloadOutcome {
        val excludedUrls = LinkedHashSet<String>()
        val excludedClients = LinkedHashSet<String>()
        val preferredContainer = options.preferredContainer ?: options.extensionOverride
        val preferredBitrateKbps = options.preferredBitrateKbps.takeIf { it > 0 }
            ?: prefs.downloadQuality.maxAudioBitrateKbps
            ?: track.bitrateKbps

        val initialQueue = ArrayDeque<DownloadFormatOption>()
        val initialSeedUrl = resumeStreamUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: track.uri.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        if (initialSeedUrl != null) {
            val (initExt, initMime) = DownloadTemplateEngine.resolveExtensionAndMime(
                codec = track.codec,
                contentType = options.mimeTypeOverride,
                url = initialSeedUrl,
                fallbackFileName = track.fileName,
                isVideo = false
            )
            val chosenExt = options.extensionOverride?.trim()?.trimStart('.')?.lowercase(Locale.US)
                ?.takeIf { it.isNotBlank() } ?: initExt
            val chosenMime = options.mimeTypeOverride?.takeIf { it.isNotBlank() } ?: initMime
            initialQueue.add(
                DownloadFormatOption(
                    id = "initial_audio",
                    isVideo = false,
                    label = if (preferredBitrateKbps > 0) "${preferredBitrateKbps}K" else chosenExt.uppercase(Locale.US),
                    container = preferredContainer?.uppercase(Locale.US) ?: chosenExt.uppercase(Locale.US),
                    bitrateKbps = preferredBitrateKbps.coerceAtLeast(32),
                    mimeType = chosenMime,
                    ext = chosenExt,
                    estimatedSizeBytes = options.estimatedSizeBytes,
                    streamUrl = initialSeedUrl,
                    codec = track.codec,
                    clientUsed = options.clientUsed.orEmpty()
                )
            )
        }

        var lastError: Throwable? = null
        var refreshAttempts = 0
        val maxRefreshAttempts = 3

        while (true) {
            if (initialQueue.isEmpty()) {
                if (refreshAttempts >= maxRefreshAttempts) break
                refreshAttempts++
                val refreshed = try {
                    val fromFormats = audioFormatRefresher?.invoke(
                        track,
                        preferredContainer,
                        preferredBitrateKbps,
                        excludedUrls.toSet(),
                        excludedClients.toSet()
                    ).orEmpty()
                    if (fromFormats.isNotEmpty()) {
                        fromFormats
                    } else if (excludedUrls.isNotEmpty() || excludedClients.isNotEmpty()) {
                        audioFormatRefresher?.invoke(
                            track,
                            preferredContainer,
                            preferredBitrateKbps,
                            excludedUrls.toSet(),
                            emptySet()
                        ).orEmpty()
                    } else {
                        emptyList()
                    }
                } catch (t: Throwable) {
                    lastError = t
                    emptyList()
                }
                if (refreshed.isNotEmpty()) {
                    initialQueue.addAll(refreshed.filter { it.streamUrl !in excludedUrls })
                } else if (streamRefresher != null) {
                    val fallbackTrack = streamRefresher.invoke(track).getOrNull()
                    val fallbackUrl = fallbackTrack?.uri
                    if (!fallbackUrl.isNullOrBlank() && fallbackUrl !in excludedUrls && !fallbackUrl.startsWith("ytm://")) {
                        val (ext, mime) = DownloadTemplateEngine.resolveExtensionAndMime(
                            codec = fallbackTrack.codec,
                            contentType = null,
                            url = fallbackUrl,
                            fallbackFileName = fallbackTrack.fileName,
                            isVideo = false
                        )
                        initialQueue.add(
                            DownloadFormatOption(
                                id = "fallback_audio",
                                isVideo = false,
                                label = if (fallbackTrack.bitrateKbps > 0) "${fallbackTrack.bitrateKbps}K" else ext.uppercase(Locale.US),
                                container = ext.uppercase(Locale.US),
                                bitrateKbps = fallbackTrack.bitrateKbps.coerceAtLeast(32),
                                mimeType = mime,
                                ext = ext,
                                streamUrl = fallbackUrl,
                                codec = fallbackTrack.codec
                            )
                        )
                    }
                }
                if (initialQueue.isEmpty()) break
            }

            val candidate = initialQueue.removeFirst()
            if (candidate.streamUrl in excludedUrls) continue

            val tmpExt = candidate.ext.trimStart('.').lowercase(Locale.US).ifBlank { "m4a" }
            val existingResumeFile = resumePartialPath?.let { File(it) }
                ?.takeIf {
                    it.exists() && it.length() > 0L &&
                        (resumeStreamUrl == null || resumeStreamUrl == candidate.streamUrl)
                }
            val tmpAudio = existingResumeFile ?: if (control != null) {
                partialFileFor(control.taskId, "aud", tmpExt)
            } else {
                val stamp = System.currentTimeMillis()
                val tmpDir = File(context.cacheDir, "audio_dl_tmp").apply { mkdirs() }
                pruneStaleTempFiles(tmpDir, stamp)
                File(tmpDir, "aud_dl_$stamp.$tmpExt")
            }
            val previousStreamUrl = control?.activeStreamUrl
            if (control != null) {
                if (existingResumeFile == null && previousStreamUrl != null && previousStreamUrl != candidate.streamUrl && tmpAudio.exists()) {
                    runCatching { deletePartialWithSidecar(tmpAudio) }
                }
                control.activePartialPath = tmpAudio.absolutePath
                control.activeStreamUrl = candidate.streamUrl
            }
            try {
                control?.checkActive()
                val allowResumeThisAttempt = existingResumeFile != null ||
                    (tmpAudio.exists() && tmpAudio.length() > 0L && previousStreamUrl == candidate.streamUrl)
                val maxFractionScaled = AtomicInteger(0)
                var retrySameUrlOnce = true
                while (true) {
                    try {
                        downloadDirectToTempFile(
                            url = candidate.streamUrl,
                            target = tmpAudio,
                            isVideo = false,
                            knownHintBytes = candidate.estimatedSizeBytes,
                            allowResume = allowResumeThisAttempt || (tmpAudio.exists() && tmpAudio.length() > 0L),
                            control = control
                        ) { frac ->
                            val scaled = (frac * 1000f).toInt().coerceIn(0, 1000)
                            val prev = maxFractionScaled.get()
                            if (scaled > prev) {
                                maxFractionScaled.compareAndSet(prev, scaled)
                                onProgress((4 + (scaled * 88f / 1000f)).toInt().coerceIn(4, 92))
                            }
                        }
                        break
                    } catch (ioe: IOException) {
                        control?.checkActive()
                        if (retrySameUrlOnce && tmpAudio.exists() && tmpAudio.length() > 0L) {
                            retrySameUrlOnce = false
                            logger.log("Downloads", "Resuming audio stream for ${track.title} from ${tmpAudio.length()} bytes")
                            delay(retryBackoffMs(0))
                            continue
                        }
                        throw ioe
                    }
                }
                val sniffed = readFileMagicBytes(tmpAudio)
                if (sniffed.isEmpty()) {
                    throw IOException("Downloaded audio stream was empty")
                }
                if (looksLikeHtmlOrPlaylist(sniffed)) {
                    val asText = sniffed.toString(Charsets.UTF_8).trimStart()
                    val reason = if (asText.startsWith("#EXTM3U") || asText.startsWith("<MPD")) {
                        "Segmented HLS/DASH stream cannot be downloaded directly."
                    } else {
                        "Server returned a web page instead of audio media."
                    }
                    throw HttpStreamFailureException(403, candidate.streamUrl, isVideo = false, message = reason)
                }

                val magicCodec = detectCodecFromMagic(sniffed)
                val isOpusCandidate = candidate.codec == AudioCodec.OPUS ||
                    candidate.ext.equals("opus", ignoreCase = true) ||
                    candidate.container.equals("OPUS", ignoreCase = true) ||
                    candidate.codecLabel.equals("Opus", ignoreCase = true) ||
                    track.codec == AudioCodec.OPUS
                val effectiveCodec = when {
                    magicCodec == AudioCodec.WEBM && isOpusCandidate -> AudioCodec.OPUS
                    magicCodec != null -> magicCodec
                    else -> candidate.codec
                }
                val (actualExt, actualMime) = when {
                    magicCodec != null -> DownloadTemplateEngine.resolveExtensionAndMime(
                        codec = effectiveCodec,
                        contentType = null,
                        url = "",
                        fallbackFileName = "",
                        isVideo = false
                    )
                    else -> DownloadTemplateEngine.resolveExtensionAndMime(
                        codec = effectiveCodec,
                        contentType = candidate.mimeType,
                        url = candidate.streamUrl,
                        fallbackFileName = track.fileName,
                        isVideo = false
                    )
                }
                val taggedTrack = track.copy(codec = effectiveCodec, uri = candidate.streamUrl)
                val (finalFolder, finalFilename) = DownloadTemplateEngine.renderPathForPrefs(
                    prefs = prefs,
                    track = taggedTrack,
                    playlistName = playlistName,
                    extensionOverride = actualExt,
                    customFileName = options.customFileName
                )
                onDisplayDestChanged(
                    formatDisplayDest(
                        mode = prefs.downloadLocationMode,
                        relFolder = finalFolder,
                        filename = finalFilename,
                        isVideo = false
                    )
                )
                onProgress(94)
                val actualSize = tmpAudio.length().takeIf { it > 0L } ?: candidate.estimatedSizeBytes
                val savedUri = FileInputStream(tmpAudio).use { input ->
                    when (prefs.downloadLocationMode) {
                        DownloadLocationMode.PRIVATE_HIDDEN ->
                            savePrivatePackage(finalFolder, finalFilename, taggedTrack, prefs, input, actualSize, control) {
                                onProgress(94 + ((it - 5) / 18).coerceIn(0, 5))
                            }
                        DownloadLocationMode.CUSTOM_SAF ->
                            saveToSaf(prefs.downloadCustomSafUri!!, finalFolder, finalFilename, actualMime, input, actualSize, control) {
                                onProgress(94 + ((it - 5) / 18).coerceIn(0, 5))
                            }
                        DownloadLocationMode.PUBLIC_MUSIC_ARTSONG ->
                            saveToPublicMusic(finalFolder, finalFilename, actualMime, taggedTrack, prefs, input, actualSize, control) {
                                onProgress(94 + ((it - 5) / 18).coerceIn(0, 5))
                            }
                    }
                }
                return VideoDownloadOutcome(
                    savedUri = savedUri,
                    actualExt = actualExt,
                    actualSizeBytes = actualSize,
                    actualFileName = finalFilename
                )
            } catch (e: DownloadPausedException) {
                throw e
            } catch (e: DownloadStoppedException) {
                runCatching { tmpAudio.delete() }
                throw e
            } catch (e: HttpStreamFailureException) {
                lastError = e
                excludedUrls.add(e.failedUrl)
                if (candidate.clientUsed.isNotBlank() && (e.httpCode == 403 || e.httpCode == 401)) {
                    val tag = InnerTubeClient.extractClientTagFromStreamUrl(e.failedUrl) ?: candidate.clientUsed
                    excludedClients.add(tag)
                }
                logger.log(
                    "Downloads",
                    "Audio HTTP ${e.httpCode} (${candidate.label} ${candidate.ext}) for ${track.title}; trying fallback"
                )
                if (e.httpCode !in RETRYABLE_HTTP_CODES && e.httpCode !in 500..599 &&
                    initialQueue.isEmpty() && refreshAttempts >= maxRefreshAttempts
                ) {
                    throw e
                }
            } catch (t: Throwable) {
                control?.checkActive()
                lastError = t
                val msg = t.message.orEmpty()
                val retryable = t is IOException ||
                    msg.contains("HTTP 403") ||
                    msg.contains("HTTP 401") ||
                    msg.contains("HTTP 404") ||
                    msg.contains("HTTP 410") ||
                    msg.contains("HTTP 5") ||
                    msg.contains("empty", ignoreCase = true) ||
                    msg.contains("timeout", ignoreCase = true) ||
                    msg.contains("connection reset", ignoreCase = true)
                if (retryable) {
                    excludedUrls.add(candidate.streamUrl)
                    logger.log("Downloads", "Retrying audio download for ${track.title} after: $msg")
                } else {
                    throw t
                }
            } finally {
                if (control?.paused?.get() != true) {
                    runCatching { tmpAudio.delete() }
                }
            }
        }

        val detail = lastError?.message.orEmpty()
        if (detail.contains("403")) {
            error("Audio download blocked (HTTP 403) across available servers. Please retry or sign in via Settings.")
        }
        throw lastError ?: IllegalStateException("Could not download audio stream for '${track.title}'.")
    }

    private suspend fun openSourceWithRetry(
        initialTrack: Track,
        isVideo: Boolean = false,
        control: DownloadControlState? = null
    ): OpenedDownloadSource {
        var currentTrack = initialTrack
        var lastError: Throwable? = null
        for (attempt in 0..1) {
            control?.checkActive()
            val uriStr = currentTrack.uri
            val uri = Uri.parse(uriStr)
            when (uri.scheme?.lowercase(Locale.US)) {
                "http", "https" -> {
                    if (DownloadTemplateEngine.isUnsupportedDownloadContentType(null, uriStr)) {
                        error("Segmented HLS/DASH stream cannot be downloaded directly.")
                    }
                    val (userAgent, origin) = resolveHeadersForUrl(uriStr)
                    val headerVariants = buildList {
                        add(origin to false)
                        if (!origin.isNullOrBlank()) add(null to false)
                        add(origin to true)
                        if (!origin.isNullOrBlank()) add(null to true)
                    }
                    var lastCode = 0
                    var openedResp: okhttp3.Response? = null
                    for ((variantOrigin, useRange) in headerVariants) {
                        val reqBuilder = Request.Builder()
                            .url(uriStr)
                            .header("User-Agent", userAgent)
                            .header("Accept", if (isVideo) "video/*, audio/*, */*;q=0.9" else "audio/*, */*;q=0.9")
                            .header("Accept-Encoding", "identity")
                        if (!variantOrigin.isNullOrBlank()) {
                            reqBuilder.header("Origin", variantOrigin)
                            reqBuilder.header("Referer", "$variantOrigin/")
                        }
                        if (useRange) {
                            reqBuilder.header("Range", "bytes=0-")
                        }
                        val resp = executeTracked(reqBuilder.build(), control)
                        if (resp.isSuccessful) {
                            openedResp = resp
                            break
                        }
                        lastCode = resp.code
                        resp.close()
                        if (lastCode !in RETRYABLE_HTTP_CODES) break
                    }
                    if (openedResp == null) {
                        val code = lastCode.takeIf { it > 0 } ?: 403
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
                    val resp = openedResp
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
                    val totalSize = parseDocumentSizeFromContentRange(resp.header("Content-Range"))
                        .takeIf { it > 0L }
                        ?: body.contentLength()
                    return OpenedDownloadSource(
                        input = body.byteStream(),
                        contentLength = totalSize,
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
        control: DownloadControlState? = null,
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
                copyWithProgress(input, out, contentLength, control, onProgress)
            }
            listOf("mp4", "m4v", "webm", "mkv").forEach { otherExt ->
                val sibling = File(dir, "$vid.$otherExt")
                if (sibling.absolutePath != outFile.absolutePath && sibling.exists()) {
                    runCatching { sibling.delete() }
                }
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
        control: DownloadControlState? = null,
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
                copyWithProgress(input, out, contentLength, control, onProgress)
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
        control: DownloadControlState? = null,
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
                copyWithProgress(input, out, contentLength, control, onProgress)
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
        videoInfo: VerifiedVideoInfo? = null,
        control: DownloadControlState? = null,
        onProgress: suspend (Int) -> Unit
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, filename)
                put(MediaStore.Video.Media.MIME_TYPE, mimeType)
                put(MediaStore.Video.Media.TITLE, track.title)
                put(MediaStore.Video.Media.ARTIST, track.artist)
                put(MediaStore.Video.Media.ALBUM, track.album)
                if (videoInfo != null) {
                    if (videoInfo.width > 0) put(MediaStore.Video.Media.WIDTH, videoInfo.width)
                    if (videoInfo.height > 0) put(MediaStore.Video.Media.HEIGHT, videoInfo.height)
                    if (videoInfo.width > 0 && videoInfo.height > 0) {
                        put(MediaStore.Video.Media.RESOLUTION, "${videoInfo.width}x${videoInfo.height}")
                    }
                    if (videoInfo.durationMs > 0L) put(MediaStore.Video.Media.DURATION, videoInfo.durationMs)
                }
                put(MediaStore.Video.Media.RELATIVE_PATH, buildPublicRelativePath(Environment.DIRECTORY_MOVIES, relFolder))
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("MediaStore video insert failed")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    copyWithProgress(input, out, contentLength, control, onProgress)
                } ?: error("Cannot open MediaStore video output stream")
                val doneValues = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                    if (videoInfo != null) {
                        if (videoInfo.width > 0) put(MediaStore.Video.Media.WIDTH, videoInfo.width)
                        if (videoInfo.height > 0) put(MediaStore.Video.Media.HEIGHT, videoInfo.height)
                        if (videoInfo.width > 0 && videoInfo.height > 0) {
                            put(MediaStore.Video.Media.RESOLUTION, "${videoInfo.width}x${videoInfo.height}")
                        }
                        if (videoInfo.durationMs > 0L) put(MediaStore.Video.Media.DURATION, videoInfo.durationMs)
                    }
                }
                context.contentResolver.update(uri, doneValues, null, null)
            } catch (t: Throwable) {
                runCatching { context.contentResolver.delete(uri, null, null) }
                throw t
            }
            return uri.toString()
        } else {
            val base = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES)
            val relSub = relFolder.trim().trim('/')
            val dir = File(base, if (relSub.isEmpty()) "artSie" else "artSie/$relSub").apply { mkdirs() }
            val outFile = File(dir, filename)
            try {
                outFile.outputStream().use { out ->
                    copyWithProgress(input, out, contentLength, control, onProgress)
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
        control: DownloadControlState? = null,
        onProgress: suspend (Int) -> Unit
    ): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, filename)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.TITLE, track.title)
                put(MediaStore.Audio.Media.ARTIST, track.artist)
                put(MediaStore.Audio.Media.ALBUM, track.album)
                if (prefs.tagAlbumArtistOnDownload &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    track.albumArtist.isNotBlank()
                ) {
                    put(MediaStore.Audio.AudioColumns.ALBUM_ARTIST, track.albumArtist)
                }
                put(MediaStore.Audio.Media.RELATIVE_PATH, buildPublicRelativePath(Environment.DIRECTORY_MUSIC, relFolder))
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = try {
                context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            } catch (_: IllegalArgumentException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    values.remove(MediaStore.Audio.AudioColumns.ALBUM_ARTIST)
                } else {
                    values.remove("album_artist")
                }
                context.contentResolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
            } ?: error("MediaStore insert failed")
            try {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    copyWithProgress(input, out, contentLength, control, onProgress)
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
            val relSub = relFolder.trim().trim('/')
            val dir = File(base, if (relSub.isEmpty()) "artSie" else "artSie/$relSub").apply { mkdirs() }
            val outFile = File(dir, filename)
            try {
                outFile.outputStream().use { out ->
                    copyWithProgress(input, out, contentLength, control, onProgress)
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

    private suspend fun downloadVideoWithResolutionFallback(
        track: Track,
        prefs: UserPreferences,
        playlistName: String?,
        options: DownloadRequestOptions,
        initialTask: DownloadTask,
        control: DownloadControlState? = null,
        resumePartialPath: String? = null,
        resumeStreamUrl: String? = null,
        onDisplayDestChanged: suspend (String) -> Unit,
        onProgress: suspend (Int) -> Unit
    ): VideoDownloadOutcome {
        val excludedUrls = LinkedHashSet<String>()
        val excludedClients = LinkedHashSet<String>()
        val targetHeight = options.targetHeightPx
        val preferredContainer = options.preferredContainer ?: options.extensionOverride
        val wantMp4 = preferredContainer.isNullOrBlank() ||
            preferredContainer.equals("MP4", ignoreCase = true) ||
            preferredContainer.equals("mp4", ignoreCase = true)

        // Build initial candidate list starting with what the user picked (if already resolved HTTP URL).
        val initialQueue = ArrayDeque<DownloadFormatOption>()
        val seedVideoUrl = resumeStreamUrl?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: track.uri.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        if (seedVideoUrl != null) {
            val initExt = (options.extensionOverride ?: "mp4").trimStart('.').lowercase(Locale.US).ifBlank { "mp4" }
            val initMime = options.mimeTypeOverride ?: if (initExt == "webm") "video/webm" else "video/mp4"
            initialQueue.add(
                DownloadFormatOption(
                    id = "initial_video",
                    isVideo = true,
                    label = if (targetHeight > 0) "${targetHeight}P" else "VIDEO",
                    container = preferredContainer?.uppercase(Locale.US) ?: initExt.uppercase(Locale.US),
                    bitrateKbps = 1000,
                    heightPx = targetHeight,
                    mimeType = initMime,
                    ext = initExt,
                    estimatedSizeBytes = options.estimatedSizeBytes,
                    streamUrl = seedVideoUrl,
                    codec = if (initExt == "webm") AudioCodec.WEBM else AudioCodec.M4A,
                    clientUsed = options.clientUsed.orEmpty(),
                    companionAudioUrl = options.companionAudioUrl.orEmpty(),
                    companionAudioMimeType = options.companionAudioMimeType.orEmpty(),
                    companionAudioBitrateKbps = options.companionAudioBitrateKbps,
                    isAdaptiveVideo = options.isAdaptiveVideo && !options.companionAudioUrl.isNullOrBlank()
                )
            )
        }

        var lastError: Throwable? = null
        var refreshAttempts = 0
        val maxRefreshAttempts = 3

        while (true) {
            if (initialQueue.isEmpty()) {
                if (refreshAttempts >= maxRefreshAttempts) break
                refreshAttempts++
                val refreshed = try {
                    val fromFormats = videoFormatRefresher?.invoke(
                        track,
                        targetHeight,
                        preferredContainer,
                        excludedUrls.toSet(),
                        excludedClients.toSet()
                    ).orEmpty()
                    if (fromFormats.isNotEmpty()) {
                        fromFormats
                    } else if (excludedUrls.isNotEmpty() || excludedClients.isNotEmpty()) {
                        // Retry once with only URL exclusions (not client exclusions) in case another format from same client works.
                        videoFormatRefresher?.invoke(
                            track,
                            targetHeight,
                            preferredContainer,
                            excludedUrls.toSet(),
                            emptySet()
                        ).orEmpty()
                    } else {
                        emptyList()
                    }
                } catch (t: Throwable) {
                    lastError = t
                    emptyList()
                }
                if (refreshed.isNotEmpty()) {
                    initialQueue.addAll(refreshed.filter { it.streamUrl !in excludedUrls })
                } else if (targetHeight > 0 && videoHeightStreamRefresher != null) {
                    // Preserve requested targetHeightPx so retry never silently downgrades to the lowest playback resolution
                    val fallbackRes = videoHeightStreamRefresher.invoke(track, targetHeight).getOrNull()
                    val fallbackUrl = fallbackRes?.videoStreamUrl
                    if (!fallbackUrl.isNullOrBlank() && fallbackUrl !in excludedUrls && !fallbackUrl.startsWith("ytm://")) {
                        val (ext, mime) = DownloadTemplateEngine.resolveExtensionAndMime(
                            codec = fallbackRes.codec,
                            contentType = null,
                            url = fallbackUrl,
                            fallbackFileName = fallbackRes.fileName,
                            isVideo = true
                        )
                        initialQueue.add(
                            DownloadFormatOption(
                                id = "fallback_video_h$targetHeight",
                                isVideo = true,
                                label = "${targetHeight}P",
                                container = ext.uppercase(Locale.US),
                                bitrateKbps = 1000,
                                heightPx = targetHeight,
                                mimeType = mime,
                                ext = ext,
                                streamUrl = fallbackUrl,
                                codec = fallbackRes.codec
                            )
                        )
                    }
                } else if (videoStreamRefresher != null) {
                    val fallbackRes = videoStreamRefresher.invoke(track).getOrNull()
                    val fallbackUrl = fallbackRes?.videoStreamUrl
                    if (!fallbackUrl.isNullOrBlank() && fallbackUrl !in excludedUrls && !fallbackUrl.startsWith("ytm://")) {
                        val (ext, mime) = DownloadTemplateEngine.resolveExtensionAndMime(
                            codec = fallbackRes.codec,
                            contentType = null,
                            url = fallbackUrl,
                            fallbackFileName = fallbackRes.fileName,
                            isVideo = true
                        )
                        initialQueue.add(
                            DownloadFormatOption(
                                id = "fallback_video",
                                isVideo = true,
                                label = "VIDEO",
                                container = ext.uppercase(Locale.US),
                                bitrateKbps = 1000,
                                heightPx = 0,
                                mimeType = mime,
                                ext = ext,
                                streamUrl = fallbackUrl,
                                codec = fallbackRes.codec
                            )
                        )
                    }
                }
                if (initialQueue.isEmpty()) break
            }

            val candidate = initialQueue.removeFirst()
            if (candidate.streamUrl in excludedUrls) continue
            if (candidate.isAdaptiveVideo && candidate.companionAudioUrl in excludedUrls) continue

            val ext = candidate.ext.trimStart('.').lowercase(Locale.US).ifBlank { "mp4" }
            val hasMoreExactMp4InQueue = initialQueue.any {
                (targetHeight <= 0 || it.heightPx == targetHeight) && it.ext.equals("mp4", ignoreCase = true)
            }
            val strictMp4 = wantMp4 && (ext == "mp4" || hasMoreExactMp4InQueue || refreshAttempts < maxRefreshAttempts)
            val hasMoreExactHeightInQueue = targetHeight > 0 && initialQueue.any { it.heightPx == targetHeight }
            val strictHeightCheck = targetHeight > 0 && (hasMoreExactHeightInQueue || refreshAttempts < maxRefreshAttempts || candidate.heightPx == targetHeight)

            val (initialFolder, initialFilename) = DownloadTemplateEngine.renderPathForPrefs(
                prefs = prefs,
                track = track,
                playlistName = playlistName,
                extensionOverride = ext,
                customFileName = options.customFileName
            )
            onDisplayDestChanged(
                formatDisplayDest(
                    mode = prefs.downloadLocationMode,
                    relFolder = initialFolder,
                    filename = initialFilename,
                    isVideo = true
                )
            )

            try {
                control?.checkActive()
                return if (candidate.isAdaptiveVideo && candidate.companionAudioUrl.isNotBlank()) {
                    val estVideoBytes = estimateAdaptiveVideoOnlyBytes(
                        totalEstimatedBytes = candidate.estimatedSizeBytes,
                        companionBitrateKbps = candidate.companionAudioBitrateKbps,
                        durationMs = track.durationMs
                    )
                    downloadAndMuxAdaptiveVideo(
                        track = track,
                        prefs = prefs,
                        playlistName = playlistName,
                        customFileName = options.customFileName,
                        expectedExt = ext,
                        targetHeightPx = targetHeight,
                        strictHeightCheck = strictHeightCheck,
                        requireMp4 = strictMp4 && ext == "mp4",
                        videoUrl = candidate.streamUrl,
                        audioUrl = candidate.companionAudioUrl,
                        estimatedVideoBytes = estVideoBytes,
                        control = control,
                        resumePartialPath = resumePartialPath,
                        resumeStreamUrl = resumeStreamUrl,
                        onDisplayDestChanged = onDisplayDestChanged,
                        onProgress = onProgress
                    )
                } else {
                    downloadSingleVideoToDestination(
                        track = track,
                        prefs = prefs,
                        playlistName = playlistName,
                        customFileName = options.customFileName,
                        expectedExt = ext,
                        targetHeightPx = targetHeight,
                        strictHeightCheck = strictHeightCheck,
                        requireMp4 = strictMp4 && ext == "mp4",
                        videoUrl = candidate.streamUrl,
                        estimatedBytes = candidate.estimatedSizeBytes,
                        control = control,
                        resumePartialPath = resumePartialPath,
                        resumeStreamUrl = resumeStreamUrl,
                        onDisplayDestChanged = onDisplayDestChanged,
                        onProgress = onProgress
                    )
                }
            } catch (e: DownloadPausedException) {
                throw e
            } catch (e: DownloadStoppedException) {
                throw e
            } catch (e: HttpStreamFailureException) {
                lastError = e
                excludedUrls.add(e.failedUrl)
                if (e.failedUrl == candidate.streamUrl && candidate.clientUsed.isNotBlank()) {
                    val tag = InnerTubeClient.extractClientTagFromStreamUrl(e.failedUrl) ?: candidate.clientUsed
                    if (e.httpCode == 403 || e.httpCode == 401) {
                        excludedClients.add(tag)
                    }
                }
                logger.log(
                    "Downloads",
                    "Video HTTP ${e.httpCode} (${if (e.isVideo) "video" else "audio"}, ${candidate.label} ${candidate.ext}) for ${track.title}; trying fallback"
                )
                if (e.httpCode !in RETRYABLE_HTTP_CODES && e.httpCode !in 500..599 &&
                    initialQueue.isEmpty() && refreshAttempts >= maxRefreshAttempts
                ) {
                    throw e
                }
            } catch (e: VideoCandidateMismatchException) {
                lastError = e
                excludedUrls.add(e.failedUrl)
                logger.log(
                    "Downloads",
                    "Video mismatch (${candidate.label} ${candidate.ext}) for ${track.title}: ${e.message}; trying next candidate"
                )
            } catch (t: Throwable) {
                control?.checkActive()
                lastError = t
                val msg = t.message.orEmpty()
                val retryableFailure = t is IOException ||
                    msg.contains("HTTP 403") ||
                    msg.contains("HTTP 401") ||
                    msg.contains("HTTP 404") ||
                    msg.contains("HTTP 410") ||
                    msg.contains("HTTP 5") ||
                    msg.contains("Could not combine video & audio") ||
                    msg.contains("Incompatible codec") ||
                    msg.contains("No playable video track") ||
                    msg.contains("No playable audio track") ||
                    msg.contains("Downloaded video has no audio track") ||
                    msg.contains("Downloaded video track has invalid dimensions") ||
                    msg.contains("Downloaded video stream was") ||
                    msg.contains("Muxed output container") ||
                    msg.contains("did not match") ||
                    msg.contains("not a valid MP4/WebM") ||
                    msg.contains("Failed to instantiate extractor") ||
                    msg.contains("setDataSource failed") ||
                    msg.contains("timeout", ignoreCase = true) ||
                    msg.contains("connection reset", ignoreCase = true)
                if (retryableFailure) {
                    excludedUrls.add(candidate.streamUrl)
                    logger.log("Downloads", "Retrying video download for ${track.title} after: $msg")
                } else {
                    throw t
                }
            }
        }

        val detail = lastError?.message.orEmpty()
        if (detail.contains("403")) {
            error("Video download blocked (HTTP 403) across available servers. Sign in via Settings or try another resolution.")
        }
        throw lastError ?: IllegalStateException("Could not download video stream for '${track.title}'.")
    }

    private suspend fun downloadSingleVideoToDestination(
        track: Track,
        prefs: UserPreferences,
        playlistName: String?,
        customFileName: String?,
        expectedExt: String,
        targetHeightPx: Int,
        strictHeightCheck: Boolean,
        requireMp4: Boolean,
        videoUrl: String,
        estimatedBytes: Long,
        control: DownloadControlState? = null,
        resumePartialPath: String? = null,
        resumeStreamUrl: String? = null,
        onDisplayDestChanged: suspend (String) -> Unit,
        onProgress: suspend (Int) -> Unit
    ): VideoDownloadOutcome {
        val existingResumeFile = resumePartialPath?.let { File(it) }
            ?.takeIf {
                it.exists() && it.length() > 0L &&
                    (resumeStreamUrl == null || resumeStreamUrl == videoUrl)
            }
        val tmpVideo = existingResumeFile ?: if (control != null) {
            partialFileFor(control.taskId, "vid", expectedExt)
        } else {
            val stamp = System.currentTimeMillis()
            val tmpDir = File(context.cacheDir, "video_mux_tmp").apply { mkdirs() }
            pruneStaleTempFiles(tmpDir, stamp)
            File(tmpDir, "single_vid_$stamp.$expectedExt")
        }
        if (control != null) {
            control.activePartialPath = tmpVideo.absolutePath
            control.activeStreamUrl = videoUrl
        }
        try {
            downloadDirectToTempFile(
                url = videoUrl,
                target = tmpVideo,
                isVideo = true,
                knownHintBytes = estimatedBytes,
                allowResume = existingResumeFile != null,
                control = control
            ) { frac ->
                onProgress((5 + (frac * 87f)).toInt().coerceIn(5, 92))
            }
            val info = inspectVideoFile(tmpVideo, requireAudio = true)
            if (requireMp4 && info.containerExt != "mp4") {
                throw VideoCandidateMismatchException(
                    videoUrl,
                    "Stream container was ${info.containerExt.uppercase(Locale.US)} instead of MP4"
                )
            }
            if (strictHeightCheck && targetHeightPx > 0 && !isResolutionMatch(targetHeightPx, info.width, info.height)) {
                throw VideoCandidateMismatchException(
                    videoUrl,
                    "Stream resolution ${info.width}x${info.height} did not match requested ${targetHeightPx}P"
                )
            }
            val actualExt = info.containerExt
            val actualMime = info.containerMime
            val (finalFolder, finalFilename) = DownloadTemplateEngine.renderPathForPrefs(
                prefs = prefs,
                track = track,
                playlistName = playlistName,
                extensionOverride = actualExt,
                customFileName = customFileName
            )
            onDisplayDestChanged(
                formatDisplayDest(
                    mode = prefs.downloadLocationMode,
                    relFolder = finalFolder,
                    filename = finalFilename,
                    isVideo = true
                )
            )
            onProgress(94)
            val totalLen = tmpVideo.length().takeIf { it > 0L } ?: estimatedBytes
            val savedUri = FileInputStream(tmpVideo).use { input ->
                when (prefs.downloadLocationMode) {
                    DownloadLocationMode.PRIVATE_HIDDEN ->
                        savePrivateVideoPackage(track, actualExt, input, totalLen, control) { onProgress(94 + ((it - 5) / 18).coerceIn(0, 5)) }
                    DownloadLocationMode.CUSTOM_SAF ->
                        saveToSaf(prefs.downloadCustomSafUri!!, finalFolder, finalFilename, actualMime, input, totalLen, control) {
                            onProgress(94 + ((it - 5) / 18).coerceIn(0, 5))
                        }
                    DownloadLocationMode.PUBLIC_MUSIC_ARTSONG ->
                        saveToPublicVideo(finalFolder, finalFilename, actualMime, track, input, totalLen, videoInfo = info, control = control) {
                            onProgress(94 + ((it - 5) / 18).coerceIn(0, 5))
                        }
                }
            }
            return VideoDownloadOutcome(
                savedUri = savedUri,
                actualWidthPx = info.width,
                actualHeightPx = info.height,
                actualExt = actualExt,
                actualSizeBytes = totalLen,
                actualFileName = finalFilename
            )
        } finally {
            if (control?.paused?.get() != true) {
                runCatching { tmpVideo.delete() }
            }
        }
    }

    private suspend fun downloadAndMuxAdaptiveVideo(
        track: Track,
        prefs: UserPreferences,
        playlistName: String?,
        customFileName: String?,
        expectedExt: String,
        targetHeightPx: Int,
        strictHeightCheck: Boolean,
        requireMp4: Boolean,
        videoUrl: String,
        audioUrl: String,
        estimatedVideoBytes: Long = -1L,
        control: DownloadControlState? = null,
        resumePartialPath: String? = null,
        resumeStreamUrl: String? = null,
        onDisplayDestChanged: suspend (String) -> Unit,
        onProgress: suspend (Int) -> Unit
    ): VideoDownloadOutcome {
        val stamp = System.currentTimeMillis()
        val tmpDir = File(context.cacheDir, "video_mux_tmp").apply { mkdirs() }
        pruneStaleTempFiles(tmpDir, stamp)
        val audioExt = if (expectedExt == "webm") "webm" else "m4a"
        val existingVideoPartial = resumePartialPath?.let { File(it) }
            ?.takeIf {
                it.exists() && it.length() > 0L &&
                    (resumeStreamUrl == null || resumeStreamUrl == videoUrl)
            }
        val tmpVideo = existingVideoPartial ?: if (control != null) {
            partialFileFor(control.taskId, "vid", expectedExt)
        } else {
            File(tmpDir, "vid_$stamp.$expectedExt")
        }
        val tmpAudio = if (control != null) {
            partialFileFor(control.taskId, "aud", audioExt)
        } else {
            File(tmpDir, "aud_$stamp.$audioExt")
        }
        var tmpMuxed: File? = null
        var deleteVideoPartial = false
        var deleteAudioPartial = false

        try {
            control?.checkActive()
            val previousStreamUrl = control?.activeStreamUrl
            if (control != null) {
                control.activePartialPath = tmpVideo.absolutePath
                control.activeStreamUrl = videoUrl
            }
            val videoResumeAllowed = existingVideoPartial != null ||
                (control != null && tmpVideo.exists() && tmpVideo.length() > 0L && previousStreamUrl == videoUrl)
            val audioResumeAllowed = control != null && tmpAudio.exists() && tmpAudio.length() > 0L

            // Step 1 & 2: Download video + companion audio concurrently for maximum throughput (4% -> 82%)
            val videoPctScaled = AtomicInteger(0)
            val audioPctScaled = AtomicInteger(0)
            val lastReportedPct = AtomicInteger(4)
            suspend fun reportCombinedProgress() {
                val combined = (videoPctScaled.get() * 0.72f + audioPctScaled.get() * 0.28f) / 1000f
                val pct = (4 + (combined * 78f)).toInt().coerceIn(4, 82)
                val prev = lastReportedPct.get()
                if (pct > prev && lastReportedPct.compareAndSet(prev, pct)) {
                    onProgress(pct)
                }
            }

            val concurrentAudioErr = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
            var concurrentAudioDone = false
            coroutineScope {
                val videoJob = async(Dispatchers.IO) {
                    downloadDirectToTempFile(
                        url = videoUrl,
                        target = tmpVideo,
                        isVideo = true,
                        knownHintBytes = estimatedVideoBytes,
                        allowResume = videoResumeAllowed,
                        control = control
                    ) { frac ->
                        videoPctScaled.set((frac * 1000f).toInt().coerceIn(0, 1000))
                        reportCombinedProgress()
                    }
                }
                val audioJob = async(Dispatchers.IO) {
                    try {
                        downloadDirectToTempFile(
                            url = audioUrl,
                            target = tmpAudio,
                            isVideo = false,
                            allowResume = audioResumeAllowed,
                            control = control
                        ) { frac ->
                            audioPctScaled.set((frac * 1000f).toInt().coerceIn(0, 1000))
                            reportCombinedProgress()
                        }
                        true
                    } catch (e: DownloadPausedException) {
                        throw e
                    } catch (e: DownloadStoppedException) {
                        throw e
                    } catch (t: Throwable) {
                        control?.checkActive()
                        concurrentAudioErr.set(t)
                        runCatching { deletePartialWithSidecar(tmpAudio) }
                        logger.log("Downloads", "Concurrent companion audio failed for ${track.title}: ${t.message}")
                        false
                    }
                }
                videoJob.await()
                concurrentAudioDone = audioJob.await()
            }

            val vidMagic = peekFileMagicContainer(tmpVideo) ?: run {
                deleteVideoPartial = true
                throw VideoCandidateMismatchException(videoUrl, "Downloaded video stream is not a valid MP4/WebM container")
            }
            if (requireMp4 && vidMagic.first != "mp4") {
                deleteVideoPartial = true
                throw VideoCandidateMismatchException(videoUrl, "Downloaded video stream was ${vidMagic.first.uppercase(Locale.US)} instead of MP4")
            }

            control?.checkActive()
            val triedAudioUrls = LinkedHashSet<String>()
            var resolvedAudioFile: File? = null
            var audMagic: Pair<String, String>? = null
            var lastAudioErr: Throwable? = concurrentAudioErr.get()
            var refreshedAudioOnce = false

            if (concurrentAudioDone && tmpAudio.exists() && tmpAudio.length() > 0L) {
                triedAudioUrls.add(audioUrl)
                val magic = peekFileMagicContainer(tmpAudio)
                if (magic != null && (!requireMp4 || (vidMagic.first == "mp4" && magic.first == "mp4"))) {
                    audMagic = magic
                    resolvedAudioFile = tmpAudio
                } else {
                    lastAudioErr = VideoCandidateMismatchException(
                        audioUrl,
                        if (magic == null) "Downloaded companion audio stream is not a valid MP4/WebM container"
                        else "Video/audio containers (${vidMagic.first}/${magic.first}) cannot produce a compatible MP4"
                    )
                    runCatching { deletePartialWithSidecar(tmpAudio) }
                }
            }

            // Fallback retry loop if concurrent companion audio failed or had incompatible container
            val audioCandidates = ArrayDeque<String>()
            while (resolvedAudioFile == null) {
                control?.checkActive()
                if (audioCandidates.isEmpty()) {
                    if (!refreshedAudioOnce && (audioFormatRefresher != null || streamRefresher != null)) {
                        refreshedAudioOnce = true
                        val preferredAudioExt = if (vidMagic.first == "mp4") "m4a" else "webm"
                        val refreshedList = runCatching {
                            audioFormatRefresher?.invoke(track, preferredAudioExt, 0, triedAudioUrls.toSet(), emptySet()).orEmpty()
                        }.getOrDefault(emptyList())
                        refreshedList
                            .filter { opt ->
                                val isMatching = if (vidMagic.first == "mp4") {
                                    opt.ext.equals("m4a", ignoreCase = true)
                                } else {
                                    opt.ext.equals("webm", ignoreCase = true) ||
                                        opt.ext.equals("opus", ignoreCase = true) ||
                                        opt.codec == AudioCodec.OPUS ||
                                        opt.mimeType.equals("audio/webm", ignoreCase = true)
                                }
                                isMatching && opt.streamUrl !in triedAudioUrls
                            }
                            .forEach { audioCandidates.add(it.streamUrl) }
                        if (audioCandidates.isEmpty() && streamRefresher != null) {
                            streamRefresher.invoke(track).getOrNull()?.uri
                                ?.takeIf { it.startsWith("http") && it !in triedAudioUrls }
                                ?.let { audioCandidates.add(it) }
                        }
                    }
                    if (audioCandidates.isEmpty()) break
                }

                val candidateAudioUrl = audioCandidates.removeFirst()
                if (!triedAudioUrls.add(candidateAudioUrl)) continue
                try {
                    val retryResumeAllowed = tmpAudio.exists() && tmpAudio.length() > 0L && candidateAudioUrl == audioUrl
                    downloadDirectToTempFile(
                        url = candidateAudioUrl,
                        target = tmpAudio,
                        isVideo = false,
                        allowResume = retryResumeAllowed,
                        control = control
                    ) { frac ->
                        audioPctScaled.set((frac * 1000f).toInt().coerceIn(0, 1000))
                        reportCombinedProgress()
                    }
                    val magic = peekFileMagicContainer(tmpAudio)
                        ?: throw VideoCandidateMismatchException(candidateAudioUrl, "Downloaded companion audio stream is not a valid MP4/WebM container")
                    if (requireMp4 && (vidMagic.first != "mp4" || magic.first != "mp4")) {
                        throw VideoCandidateMismatchException(
                            candidateAudioUrl,
                            "Video/audio containers (${vidMagic.first}/${magic.first}) cannot produce a compatible MP4"
                        )
                    }
                    audMagic = magic
                    resolvedAudioFile = tmpAudio
                } catch (e: DownloadPausedException) {
                    throw e
                } catch (e: DownloadStoppedException) {
                    throw e
                } catch (t: Throwable) {
                    control?.checkActive()
                    lastAudioErr = t
                    runCatching { deletePartialWithSidecar(tmpAudio) }
                    logger.log("Downloads", "Companion audio attempt failed for ${track.title}: ${t.message}")
                }
            }

            if (resolvedAudioFile == null || audMagic == null) {
                throw lastAudioErr ?: VideoCandidateMismatchException(
                    audioUrl,
                    "Could not download compatible companion audio stream"
                )
            }

            val isMp4Output = vidMagic.first == "mp4" && audMagic.first == "mp4"
            val outExt = if (isMp4Output) "mp4" else "webm"
            val outputFormat = if (isMp4Output) {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            } else {
                MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM
            }
            val outMuxedFile = File(tmpDir, "out_$stamp.$outExt")
            tmpMuxed = outMuxedFile

            // Step 3: Native interleaved MediaMuxer remux without re-encoding (82% -> 94%)
            muxVideoAndAudioTracks(tmpVideo, resolvedAudioFile, outMuxedFile, outputFormat, control)
            val info = inspectVideoFile(outMuxedFile, requireAudio = true)
            if (requireMp4 && info.containerExt != "mp4") {
                deleteVideoPartial = true
                deleteAudioPartial = true
                throw VideoCandidateMismatchException(
                    videoUrl,
                    "Muxed output container was ${info.containerExt.uppercase(Locale.US)} instead of MP4"
                )
            }
            if (strictHeightCheck && targetHeightPx > 0 && !isResolutionMatch(targetHeightPx, info.width, info.height)) {
                deleteVideoPartial = true
                deleteAudioPartial = true
                throw VideoCandidateMismatchException(
                    videoUrl,
                    "Muxed resolution ${info.width}x${info.height} did not match requested ${targetHeightPx}P"
                )
            }

            val actualExt = info.containerExt
            val actualMime = info.containerMime
            val (finalFolder, finalFilename) = DownloadTemplateEngine.renderPathForPrefs(
                prefs = prefs,
                track = track,
                playlistName = playlistName,
                extensionOverride = actualExt,
                customFileName = customFileName
            )
            onDisplayDestChanged(
                formatDisplayDest(
                    mode = prefs.downloadLocationMode,
                    relFolder = finalFolder,
                    filename = finalFilename,
                    isVideo = true
                )
            )
            onProgress(95)

            // Step 4: Save muxed file to destination (95% -> 100%)
            val totalLen = outMuxedFile.length()
            val savedUri = FileInputStream(outMuxedFile).use { input ->
                when (prefs.downloadLocationMode) {
                    DownloadLocationMode.PRIVATE_HIDDEN ->
                        savePrivateVideoPackage(track, actualExt, input, totalLen, control) { onProgress(95 + ((it - 5) / 25).coerceIn(0, 4)) }
                    DownloadLocationMode.CUSTOM_SAF ->
                        saveToSaf(prefs.downloadCustomSafUri!!, finalFolder, finalFilename, actualMime, input, totalLen, control) {
                            onProgress(95 + ((it - 5) / 25).coerceIn(0, 4))
                        }
                    DownloadLocationMode.PUBLIC_MUSIC_ARTSONG ->
                        saveToPublicVideo(finalFolder, finalFilename, actualMime, track, input, totalLen, videoInfo = info, control = control) {
                            onProgress(95 + ((it - 5) / 25).coerceIn(0, 4))
                        }
                }
            }
            deleteVideoPartial = true
            deleteAudioPartial = true
            return VideoDownloadOutcome(
                savedUri = savedUri,
                actualWidthPx = info.width,
                actualHeightPx = info.height,
                actualExt = actualExt,
                actualSizeBytes = totalLen,
                actualFileName = finalFilename
            )
        } finally {
            val isPaused = control?.paused?.get() == true
            val isStopped = control?.stopped?.get() == true
            if (isStopped || deleteVideoPartial || (!isPaused && control == null)) {
                runCatching { deletePartialWithSidecar(tmpVideo) }
            }
            if (isStopped || deleteAudioPartial || (!isPaused && control == null)) {
                runCatching { deletePartialWithSidecar(tmpAudio) }
            }
            runCatching { tmpMuxed?.delete() }
        }
    }

    private fun resolveHeadersForUrl(url: String): Pair<String, String?> {
        val registered = StreamRequestHeadersRegistry.lookup(url)
        return if (registered != null) {
            registered.userAgent to registered.originUrl
        } else {
            InnerTubeClient.userAgentForStreamUrl(url) to InnerTubeClient.originForStreamUrl(url)
        }
    }

    private fun pruneStaleTempFiles(dir: File, nowMs: Long) {
        runCatching {
            val cutoff = nowMs - STALE_TEMP_MAX_AGE_MS
            dir.listFiles()?.forEach { f ->
                if (f.isFile && f.lastModified() < cutoff) {
                    runCatching { f.delete() }
                }
            }
        }
    }

    private fun buildStreamRequest(
        url: String,
        isVideo: Boolean,
        strategy: GoogleVideoFetchStrategy,
        startByte: Long,
        endByte: Long?
    ): Request {
        val targetUrl = if (strategy.useQueryRange && endByte != null) {
            YouTubeCipherSolver.replaceQueryParam(url, "range", "$startByte-$endByte")
        } else {
            url
        }
        val (userAgent, origin) = resolveHeadersForUrl(url)
        val reqBuilder = Request.Builder()
            .url(targetUrl)
            .header("User-Agent", userAgent)
            .header("Accept", "*/*")
            .header("Accept-Encoding", "identity")
        if (strategy.useOriginHeader && !origin.isNullOrBlank()) {
            reqBuilder.header("Origin", origin)
            reqBuilder.header("Referer", "$origin/")
        }
        if (strategy.useRangeHeader && !strategy.useQueryRange) {
            val rangeValue = if (endByte != null) "bytes=$startByte-$endByte" else "bytes=$startByte-"
            reqBuilder.header("Range", rangeValue)
        }
        return reqBuilder.build()
    }

    private suspend fun downloadDirectToTempFile(
        url: String,
        target: File,
        isVideo: Boolean,
        knownHintBytes: Long = -1L,
        allowResume: Boolean = false,
        control: DownloadControlState? = null,
        onFraction: suspend (Float) -> Unit
    ) {
        if (!InnerTubeClient.isGoogleVideoPlaybackUrl(url)) {
            downloadPlainToTempFile(url, target, isVideo, allowResume, control, onFraction)
            return
        }

        val registered = StreamRequestHeadersRegistry.lookup(url)
        val hasOrigin = !resolveHeadersForUrl(url).second.isNullOrBlank()
        val preferQuery = registered?.preferQueryRange == true
        val strategies = buildList {
            if (preferQuery) {
                add(GoogleVideoFetchStrategy(useOriginHeader = hasOrigin, useQueryRange = true, useRangeHeader = false))
                if (hasOrigin) {
                    add(GoogleVideoFetchStrategy(useOriginHeader = false, useQueryRange = true, useRangeHeader = false))
                }
            }
            add(GoogleVideoFetchStrategy(useOriginHeader = hasOrigin, useQueryRange = false, useRangeHeader = true))
            if (hasOrigin) {
                add(GoogleVideoFetchStrategy(useOriginHeader = false, useQueryRange = false, useRangeHeader = true))
            }
            if (!preferQuery) {
                add(GoogleVideoFetchStrategy(useOriginHeader = hasOrigin, useQueryRange = true, useRangeHeader = false))
                if (hasOrigin) {
                    add(GoogleVideoFetchStrategy(useOriginHeader = false, useQueryRange = true, useRangeHeader = false))
                }
            }
            add(GoogleVideoFetchStrategy(useOriginHeader = hasOrigin, useQueryRange = false, useRangeHeader = false))
            if (hasOrigin) {
                add(GoogleVideoFetchStrategy(useOriginHeader = false, useQueryRange = false, useRangeHeader = false))
            }
        }

        var knownTotal = parseClenFromUrl(url).takeIf { it > 0L } ?: -1L
        val estimatedTotal = knownHintBytes.takeIf { it > 0L } ?: -1L
        val metaFile = File("${target.absolutePath}.pmeta")
        if (!allowResume) {
            runCatching { metaFile.delete() }
        }

        // Resume an interrupted parallel download directly from its completed-chunk sidecar
        val savedParallelState = if (allowResume) readParallelChunkMeta(metaFile) else null
        if (savedParallelState != null && savedParallelState.totalBytes > 0L && target.exists()) {
            knownTotal = savedParallelState.totalBytes
            val ok = runParallelRangeDownload(
                url = url,
                target = target,
                metaFile = metaFile,
                isVideo = isVideo,
                strategies = strategies,
                preferredStrategy = strategies.firstOrNull {
                    it.useOriginHeader == savedParallelState.useOrigin &&
                        it.useQueryRange == savedParallelState.useQueryRange &&
                        it.useRangeHeader == savedParallelState.useRangeHeader
                } ?: strategies.first(),
                totalBytes = savedParallelState.totalBytes,
                chunkSize = savedParallelState.chunkSize,
                alreadyDoneChunks = savedParallelState.completedChunks,
                control = control,
                onFraction = onFraction
            )
            if (ok) {
                runCatching { metaFile.delete() }
                return
            }
        }

        val resumeStart = if (allowResume && savedParallelState == null && target.exists()) target.length().coerceAtLeast(0L) else 0L
        var position = if (knownTotal > 0L && resumeStart >= knownTotal) 0L else resumeStart
        var chunkIndex = if (position > 0L) 1 else 0
        var activeStrategy: GoogleVideoFetchStrategy? = null
        var lastHttpCode = 0
        val buf = ByteArray(IO_CHUNK_BUFFER_BYTES)

        FileOutputStream(target, position > 0L).use { output ->
            while (true) {
                control?.checkActive()
                if (knownTotal > 0L && position >= knownTotal) break
                val reqChunkSize = if (chunkIndex == 0) INITIAL_DOWNLOAD_CHUNK_BYTES else STEADY_DOWNLOAD_CHUNK_BYTES
                val desiredEnd = if (knownTotal > 0L) {
                    minOf(position + reqChunkSize - 1L, knownTotal - 1L)
                } else {
                    position + reqChunkSize - 1L
                }

                val candidates = if (activeStrategy != null) {
                    val active = activeStrategy!!
                    listOf(active) + strategies.filter { it != active && (it.useRangeHeader || it.useQueryRange || chunkIndex == 0) }
                } else {
                    strategies
                }

                var chunkSucceeded = false
                var reachedServerEnd = false
                var switchToParallelWith: GoogleVideoFetchStrategy? = null
                var lastChunkErr: Throwable? = null

                for (strategy in candidates) {
                    control?.checkActive()
                    val useEnd = if (strategy.useRangeHeader || strategy.useQueryRange) desiredEnd else null
                    val maxAttempts = if (activeStrategy != null) 4 else 2
                    for (attempt in 0 until maxAttempts) {
                        control?.checkActive()
                        val startForAttempt = position
                        val req = buildStreamRequest(url, isVideo, strategy, startForAttempt, useEnd)
                        try {
                            executeTracked(req, control).use { resp ->
                                val code = resp.code
                                if (!resp.isSuccessful) {
                                    lastHttpCode = code
                                    lastChunkErr = HttpStreamFailureException(
                                        httpCode = code,
                                        failedUrl = url,
                                        isVideo = isVideo,
                                        message = "HTTP $code downloading ${if (isVideo) "video" else "audio"} stream"
                                    )
                                    if (code == 416 && chunkIndex > 0 && (knownTotal <= 0L || position >= knownTotal)) {
                                        reachedServerEnd = true
                                        chunkSucceeded = true
                                        return@use
                                    }
                                    if ((code in 500..599 || code == 408 || code == 429) && attempt + 1 < maxAttempts) {
                                        delay(retryBackoffMs(attempt))
                                        return@use
                                    }
                                    return@use
                                }

                                val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                                if (contentType.startsWith("text/html") ||
                                    contentType.startsWith("application/json") ||
                                    contentType.startsWith("text/plain")
                                ) {
                                    lastChunkErr = HttpStreamFailureException(
                                        httpCode = 403,
                                        failedUrl = url,
                                        isVideo = isVideo,
                                        message = "Server returned non-media response ($contentType)"
                                    )
                                    return@use
                                }

                                val body = resp.body ?: run {
                                    lastChunkErr = IllegalStateException("Empty ${if (isVideo) "video" else "audio"} stream body")
                                    return@use
                                }

                                val contentRange = resp.header("Content-Range")
                                val docSize = parseDocumentSizeFromContentRange(contentRange)
                                if (docSize > 0L) knownTotal = docSize

                                val isPartialChunk = isPartialChunkResponse(
                                    httpCode = code,
                                    contentRange = contentRange,
                                    useQueryRange = strategy.useQueryRange,
                                    hasRequestedEnd = useEnd != null
                                )
                                val bodyLen = body.contentLength()
                                if (!isPartialChunk && startForAttempt > 0L) {
                                    // Avoid wiping partial progress and restarting from byte 0 when
                                    // a range-capable strategy is still available to resume cleanly.
                                    val hasRemainingRangeCandidate = (strategy.useRangeHeader || strategy.useQueryRange) &&
                                        candidates.dropWhile { it != strategy }.drop(1).any { it.useRangeHeader || it.useQueryRange }
                                    if (hasRemainingRangeCandidate) {
                                        lastChunkErr = IOException("Server ignored byte range at offset $startForAttempt")
                                        return@use
                                    }
                                    output.flush()
                                    output.channel.truncate(0L)
                                    output.channel.position(0L)
                                    position = 0L
                                }
                                if (!isPartialChunk && bodyLen > 0L && (startForAttempt == 0L || position == 0L)) {
                                    knownTotal = bodyLen
                                }

                                var readInChunk = 0L
                                body.byteStream().use { input ->
                                    while (true) {
                                        control?.checkActive()
                                        val read = input.read(buf)
                                        if (read == -1) break
                                        output.write(buf, 0, read)
                                        readInChunk += read
                                        position += read
                                        val progressTotal = if (knownTotal > 0L) knownTotal else estimatedTotal
                                        if (progressTotal > 0L) {
                                            onFraction((position.toFloat() / progressTotal.toFloat()).coerceIn(0f, 1f))
                                        }
                                    }
                                }
                                output.flush()

                                if (readInChunk == 0L) {
                                    if (chunkIndex > 0 && (knownTotal <= 0L || position >= knownTotal)) {
                                        reachedServerEnd = true
                                        chunkSucceeded = true
                                    } else {
                                        lastChunkErr = IOException("Empty ${if (isVideo) "video" else "audio"} chunk at offset $position")
                                        if (attempt + 1 < maxAttempts) {
                                            delay(retryBackoffMs(attempt))
                                        }
                                    }
                                    return@use
                                }

                                activeStrategy = strategy
                                chunkSucceeded = true
                                if (shouldMarkServerEnd(
                                        isPartialChunk = isPartialChunk,
                                        useEnd = useEnd,
                                        startByte = startForAttempt,
                                        readInChunk = readInChunk,
                                        position = position,
                                        knownTotal = knownTotal
                                    )
                                ) {
                                    reachedServerEnd = true
                                } else if (
                                    chunkIndex == 0 &&
                                    isPartialChunk &&
                                    knownTotal >= PARALLEL_DOWNLOAD_THRESHOLD_BYTES &&
                                    (knownTotal - position) >= PARALLEL_MIN_REMAINING_BYTES &&
                                    (strategy.useRangeHeader || strategy.useQueryRange)
                                ) {
                                    switchToParallelWith = strategy
                                }
                            }
                            if (chunkSucceeded) break
                            if (lastHttpCode in HARD_REDIRECT_HTTP_CODES) break
                        } catch (e: DownloadPausedException) {
                            output.flush()
                            throw e
                        } catch (e: DownloadStoppedException) {
                            throw e
                        } catch (ioe: Throwable) {
                            output.flush()
                            control?.checkActive()
                            lastChunkErr = ioe
                            if (attempt + 1 < maxAttempts) {
                                delay(retryBackoffMs(attempt))
                            }
                        }
                    }
                    if (chunkSucceeded) break
                }

                if (!chunkSucceeded) {
                    if (position > 0L && knownTotal > 0L && position >= knownTotal) {
                        break
                    }
                    throw lastChunkErr ?: HttpStreamFailureException(
                        httpCode = if (lastHttpCode > 0) lastHttpCode else 403,
                        failedUrl = url,
                        isVideo = isVideo,
                        message = "HTTP ${if (lastHttpCode > 0) lastHttpCode else 403} downloading ${if (isVideo) "video" else "audio"} stream"
                    )
                }
                if (reachedServerEnd) break
                val parallelStrategy = switchToParallelWith
                if (parallelStrategy != null) {
                    // Close sequential stream before launching concurrent FileChannel workers
                    output.flush()
                    break
                }
                chunkIndex++
            }
            output.flush()
        }

        val activeParallelStrategy = activeStrategy
        if (knownTotal >= PARALLEL_DOWNLOAD_THRESHOLD_BYTES &&
            position in 1 until knownTotal &&
            activeParallelStrategy != null &&
            (activeParallelStrategy.useRangeHeader || activeParallelStrategy.useQueryRange)
        ) {
            val parallelChunkSize = pickParallelChunkSize(knownTotal, isVideo)
            // Chunk 0..N-1 covering [0, position) is already completely written on disk
            val doneRanges = LinkedHashSet<Int>()
            val prefixBytes = position
            // Align remaining chunks starting right after prefixBytes so we never re-download chunk 0
            val ok = runParallelRangeDownload(
                url = url,
                target = target,
                metaFile = metaFile,
                isVideo = isVideo,
                strategies = strategies,
                preferredStrategy = activeParallelStrategy,
                totalBytes = knownTotal,
                chunkSize = parallelChunkSize,
                alreadyDoneChunks = doneRanges,
                baseOffset = prefixBytes,
                control = control,
                onFraction = onFraction
            )
            if (ok) {
                runCatching { metaFile.delete() }
                return
            }
            // Fall through to sequential completion from current contiguous position if parallel failed
        }

        if (position <= 0L) {
            throw HttpStreamFailureException(
                httpCode = if (lastHttpCode > 0) lastHttpCode else 403,
                failedUrl = url,
                isVideo = isVideo,
                message = "Downloaded ${if (isVideo) "video" else "audio"} stream was empty"
            )
        }
        if (knownTotal > 0L && position < knownTotal) {
            throw IOException("Incomplete ${if (isVideo) "video" else "audio"} download ($position of $knownTotal bytes)")
        }
        runCatching { metaFile.delete() }
    }

    private data class ParallelChunkMeta(
        val totalBytes: Long,
        val baseOffset: Long,
        val chunkSize: Long,
        val useOrigin: Boolean,
        val useQueryRange: Boolean,
        val useRangeHeader: Boolean,
        val completedChunks: MutableSet<Int>
    )

    private fun deletePartialWithSidecar(file: File) {
        runCatching { file.delete() }
        runCatching { File("${file.absolutePath}.pmeta").delete() }
    }

    private fun pickParallelChunkSize(totalBytes: Long, isVideo: Boolean): Long = when {
        isVideo && totalBytes >= 32L * 1024L * 1024L -> 4L * 1024L * 1024L
        isVideo && totalBytes >= 12L * 1024L * 1024L -> 2L * 1024L * 1024L
        totalBytes >= 4L * 1024L * 1024L -> 1L * 1024L * 1024L
        else -> 512L * 1024L
    }

    private fun pickParallelWorkerCount(remainingBytes: Long, isVideo: Boolean): Int = when {
        isVideo && remainingBytes >= 16L * 1024L * 1024L -> PARALLEL_MAX_WORKERS_VIDEO
        remainingBytes >= 3L * 1024L * 1024L -> PARALLEL_MAX_WORKERS_DEFAULT
        else -> 3
    }

    private fun readParallelChunkMeta(metaFile: File): ParallelChunkMeta? {
        if (!metaFile.exists()) return null
        return runCatching {
            val parts = metaFile.readText().trim().split('|')
            if (parts.size < 7) return null
            val total = parts[0].toLong()
            val baseOffset = parts[1].toLong()
            val chunkSize = parts[2].toLong()
            val useOrigin = parts[3] == "1"
            val useQuery = parts[4] == "1"
            val useHeader = parts[5] == "1"
            val done = if (parts[6].isBlank()) {
                mutableSetOf()
            } else {
                parts[6].split(',').mapNotNull { it.toIntOrNull() }.toMutableSet()
            }
            ParallelChunkMeta(total, baseOffset, chunkSize, useOrigin, useQuery, useHeader, done)
        }.getOrNull()
    }

    private fun writeParallelChunkMeta(
        metaFile: File,
        totalBytes: Long,
        baseOffset: Long,
        chunkSize: Long,
        strategy: GoogleVideoFetchStrategy,
        completedChunks: Set<Int>
    ) {
        runCatching {
            val doneCsv = completedChunks.sorted().joinToString(",")
            metaFile.writeText(
                "$totalBytes|$baseOffset|$chunkSize|" +
                    "${if (strategy.useOriginHeader) 1 else 0}|" +
                    "${if (strategy.useQueryRange) 1 else 0}|" +
                    "${if (strategy.useRangeHeader) 1 else 0}|$doneCsv"
            )
        }
    }

    private suspend fun runParallelRangeDownload(
        url: String,
        target: File,
        metaFile: File,
        isVideo: Boolean,
        strategies: List<GoogleVideoFetchStrategy>,
        preferredStrategy: GoogleVideoFetchStrategy,
        totalBytes: Long,
        chunkSize: Long,
        alreadyDoneChunks: Set<Int>,
        baseOffset: Long = readParallelChunkMeta(metaFile)?.baseOffset ?: 0L,
        control: DownloadControlState?,
        onFraction: suspend (Float) -> Unit
    ): Boolean {
        val remainingSpan = (totalBytes - baseOffset).coerceAtLeast(0L)
        if (remainingSpan <= 0L) return true
        val totalChunks = ((remainingSpan + chunkSize - 1L) / chunkSize).toInt().coerceAtLeast(1)
        val completedSet = java.util.Collections.synchronizedSet(HashSet(alreadyDoneChunks))
        val pendingQueue = ConcurrentLinkedQueue<Int>()
        var preDownloadedBytes = baseOffset
        for (idx in 0 until totalChunks) {
            if (idx in completedSet) {
                val start = baseOffset + idx * chunkSize
                val end = minOf(start + chunkSize - 1L, totalBytes - 1L)
                preDownloadedBytes += (end - start + 1L)
            } else {
                pendingQueue.add(idx)
            }
        }
        if (pendingQueue.isEmpty()) return true

        val downloadedBytes = AtomicLong(preDownloadedBytes)
        val lastProgressMs = AtomicLong(0L)
        val fatalError = java.util.concurrent.atomic.AtomicReference<Throwable?>(null)
        val workerCount = minOf(pickParallelWorkerCount(remainingSpan, isVideo), pendingQueue.size)
        val metaLock = Any()

        RandomAccessFile(target, "rw").use { raf ->
            if (raf.length() < totalBytes) {
                runCatching { raf.setLength(totalBytes) }
            }
            val channel = raf.channel
            val candidateStrategies = listOf(preferredStrategy) + strategies.filter {
                it != preferredStrategy && (it.useRangeHeader || it.useQueryRange)
            }

            try {
                coroutineScope {
                    val workers = (0 until workerCount).map {
                        async(Dispatchers.IO) {
                            val buf = ByteArray(IO_CHUNK_BUFFER_BYTES)
                            while (fatalError.get() == null) {
                                control?.checkActive()
                                val chunkIdx = pendingQueue.poll() ?: break
                                val start = baseOffset + chunkIdx * chunkSize
                                val end = minOf(start + chunkSize - 1L, totalBytes - 1L)
                                val expectedLen = end - start + 1L
                                var writtenForChunk = 0L
                                var chunkOk = false
                                var lastErr: Throwable? = null

                                for (strategy in candidateStrategies) {
                                    if (fatalError.get() != null) break
                                    val maxAttempts = if (strategy == preferredStrategy) 4 else 2
                                    for (attempt in 0 until maxAttempts) {
                                        if (fatalError.get() != null) break
                                        control?.checkActive()
                                        val reqStart = start + writtenForChunk
                                        if (reqStart > end) {
                                            chunkOk = true
                                            break
                                        }
                                        val req = buildStreamRequest(url, isVideo, strategy, reqStart, end)
                                        try {
                                            executeTracked(req, control).use { resp ->
                                                if (!resp.isSuccessful) {
                                                    lastErr = HttpStreamFailureException(
                                                        httpCode = resp.code,
                                                        failedUrl = url,
                                                        isVideo = isVideo,
                                                        message = "HTTP ${resp.code} downloading ${if (isVideo) "video" else "audio"} chunk"
                                                    )
                                                    if ((resp.code in 500..599 || resp.code == 408 || resp.code == 429) && attempt + 1 < maxAttempts) {
                                                        delay(retryBackoffMs(attempt))
                                                    }
                                                    return@use
                                                }
                                                val contentRange = resp.header("Content-Range")
                                                val isPartial = isPartialChunkResponse(
                                                    httpCode = resp.code,
                                                    contentRange = contentRange,
                                                    useQueryRange = strategy.useQueryRange,
                                                    hasRequestedEnd = true
                                                )
                                                if (!isPartial) {
                                                    lastErr = IOException("Server ignored range header for parallel chunk")
                                                    return@use
                                                }
                                                val body = resp.body ?: return@use
                                                body.byteStream().use { input ->
                                                    while (writtenForChunk < expectedLen) {
                                                        control?.checkActive()
                                                        val toRead = minOf(buf.size.toLong(), expectedLen - writtenForChunk).toInt()
                                                        val read = input.read(buf, 0, toRead)
                                                        if (read == -1) break
                                                        val writePos = start + writtenForChunk
                                                        val bb = ByteBuffer.wrap(buf, 0, read)
                                                        var off = 0L
                                                        while (bb.hasRemaining()) {
                                                            val w = channel.write(bb, writePos + off)
                                                            off += w
                                                        }
                                                        writtenForChunk += read
                                                        val totalNow = downloadedBytes.addAndGet(read.toLong())
                                                        val now = System.currentTimeMillis()
                                                        val prevMs = lastProgressMs.get()
                                                        if (now - prevMs >= 65L && lastProgressMs.compareAndSet(prevMs, now)) {
                                                            onFraction((totalNow.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                                                        }
                                                    }
                                                }
                                                if (writtenForChunk >= expectedLen) {
                                                    chunkOk = true
                                                } else if (attempt + 1 < maxAttempts) {
                                                    delay(retryBackoffMs(attempt))
                                                }
                                            }
                                            if (chunkOk) break
                                        } catch (e: DownloadPausedException) {
                                            throw e
                                        } catch (e: DownloadStoppedException) {
                                            throw e
                                        } catch (t: Throwable) {
                                            control?.checkActive()
                                            lastErr = t
                                            if (attempt + 1 < maxAttempts) {
                                                delay(retryBackoffMs(attempt))
                                            }
                                        }
                                    }
                                    if (chunkOk) break
                                }

                                if (chunkOk) {
                                    completedSet.add(chunkIdx)
                                    synchronized(metaLock) {
                                        writeParallelChunkMeta(
                                            metaFile = metaFile,
                                            totalBytes = totalBytes,
                                            baseOffset = baseOffset,
                                            chunkSize = chunkSize,
                                            strategy = preferredStrategy,
                                            completedChunks = completedSet
                                        )
                                    }
                                } else {
                                    fatalError.compareAndSet(null, lastErr ?: IOException("Parallel chunk $chunkIdx failed"))
                                    break
                                }
                            }
                        }
                    }
                    workers.awaitAll()
                }
            } catch (e: DownloadPausedException) {
                synchronized(metaLock) {
                    writeParallelChunkMeta(
                        metaFile = metaFile,
                        totalBytes = totalBytes,
                        baseOffset = baseOffset,
                        chunkSize = chunkSize,
                        strategy = preferredStrategy,
                        completedChunks = completedSet
                    )
                }
                throw e
            } catch (e: DownloadStoppedException) {
                throw e
            }

            val err = fatalError.get()
            if (err != null) {
                throw err
            }
            onFraction(1f)
            return completedSet.size == totalChunks
        }
    }

    private suspend fun downloadPlainToTempFile(
        url: String,
        target: File,
        isVideo: Boolean,
        allowResume: Boolean = false,
        control: DownloadControlState? = null,
        onFraction: suspend (Float) -> Unit
    ) {
        val (userAgent, origin) = resolveHeadersForUrl(url)
        var currentOffset = if (allowResume && target.exists()) target.length().coerceAtLeast(0L) else 0L
        var knownTotal = -1L
        val maxRetries = 4
        var lastError: Throwable? = null
        var lastCode = 0

        for (retry in 0..maxRetries) {
            control?.checkActive()
            val variants = buildList {
                if (currentOffset > 0L) {
                    add(origin to true)
                    if (!origin.isNullOrBlank()) add(null to true)
                }
                add(origin to false)
                if (!origin.isNullOrBlank()) add(null to false)
                if (currentOffset == 0L) {
                    add(origin to true)
                    if (!origin.isNullOrBlank()) add(null to true)
                }
            }
            var shouldRetryAfterBackoff = false
            for ((variantOrigin, useRange) in variants) {
                control?.checkActive()
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", userAgent)
                    .header("Accept", "*/*")
                    .header("Accept-Encoding", "identity")
                if (!variantOrigin.isNullOrBlank()) {
                    reqBuilder.header("Origin", variantOrigin)
                    reqBuilder.header("Referer", "$variantOrigin/")
                }
                if (useRange) {
                    reqBuilder.header("Range", "bytes=$currentOffset-")
                }
                try {
                    executeTracked(reqBuilder.build(), control).use { resp ->
                        if (!resp.isSuccessful) {
                            lastCode = resp.code
                            if (resp.code == 416 && currentOffset > 0L && (knownTotal <= 0L || currentOffset >= knownTotal)) {
                                return
                            }
                            if (lastCode !in RETRYABLE_HTTP_CODES && lastCode !in 500..599) {
                                throw HttpStreamFailureException(
                                    httpCode = resp.code,
                                    failedUrl = url,
                                    isVideo = isVideo,
                                    message = "HTTP ${resp.code} downloading ${if (isVideo) "video" else "audio"} stream"
                                )
                            }
                            if (lastCode in 500..599 || lastCode == 408 || lastCode == 429) {
                                shouldRetryAfterBackoff = true
                            }
                            return@use
                        }
                        val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.US)
                        if (contentType.startsWith("text/html") ||
                            contentType.startsWith("application/json") ||
                            contentType.startsWith("text/plain")
                        ) {
                            throw HttpStreamFailureException(
                                httpCode = 403,
                                failedUrl = url,
                                isVideo = isVideo,
                                message = "Server returned non-media response ($contentType)"
                            )
                        }
                        val body = resp.body ?: throw IOException("Empty ${if (isVideo) "video" else "audio"} stream body")
                        val contentRange = resp.header("Content-Range")
                        val isPartial = resp.code == 206 || contentRange != null
                        val append = useRange && isPartial && currentOffset > 0L
                        val totalLen = parseDocumentSizeFromContentRange(contentRange)
                            .takeIf { it > 0L } ?: body.contentLength()
                        if (totalLen > 0L) knownTotal = totalLen

                        val buf = ByteArray(IO_CHUNK_BUFFER_BYTES)
                        var copied = if (append) currentOffset else 0L
                        body.byteStream().use { input ->
                            FileOutputStream(target, append).use { output ->
                                while (true) {
                                    control?.checkActive()
                                    val read = input.read(buf)
                                    if (read == -1) break
                                    output.write(buf, 0, read)
                                    copied += read
                                    currentOffset = copied
                                    if (knownTotal > 0L) {
                                        onFraction((copied.toFloat() / knownTotal.toFloat()).coerceIn(0f, 1f))
                                    }
                                }
                                output.flush()
                            }
                        }
                        if (copied <= 0L) throw IOException("Downloaded ${if (isVideo) "video" else "audio"} stream was empty")
                        if (knownTotal > 0L && copied < knownTotal) {
                            throw IOException("Incomplete ${if (isVideo) "video" else "audio"} download ($copied of $knownTotal bytes)")
                        }
                        return
                    }
                } catch (e: DownloadPausedException) {
                    throw e
                } catch (e: DownloadStoppedException) {
                    throw e
                } catch (e: HttpStreamFailureException) {
                    throw e
                } catch (ioe: IOException) {
                    control?.checkActive()
                    lastError = ioe
                    shouldRetryAfterBackoff = true
                    continue
                }
            }
            if (shouldRetryAfterBackoff && retry < maxRetries) {
                delay(retryBackoffMs(retry))
                continue
            }
            break
        }
        val err = lastError
        if (err != null) throw err
        throw HttpStreamFailureException(
            httpCode = lastCode.takeIf { it > 0 } ?: 403,
            failedUrl = url,
            isVideo = isVideo,
            message = "HTTP ${lastCode.takeIf { it > 0 } ?: 403} downloading ${if (isVideo) "video" else "audio"} stream"
        )
    }

    private fun readFileMagicBytes(file: File): ByteArray {
        return runCatching {
            FileInputStream(file).use { input ->
                val header = ByteArray(MAGIC_PEEK_BYTES)
                val read = readFullyUpTo(input, header)
                if (read <= 0) ByteArray(0) else header.copyOf(read)
            }
        }.getOrDefault(ByteArray(0))
    }

    private fun peekFileMagicContainer(file: File): Pair<String, String>? {
        val bytes = readFileMagicBytes(file)
        if (bytes.isEmpty()) return null
        return detectVideoContainerFromMagic(bytes)
    }

    private fun inspectVideoFile(file: File, requireAudio: Boolean): VerifiedVideoInfo {
        if (!file.exists() || file.length() <= 0L) {
            error("Downloaded video file is empty")
        }
        val container = peekFileMagicContainer(file)
            ?: error("Downloaded file is not a valid MP4/WebM video container")
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val videoIdx = findTrackByMimePrefix(extractor, "video/")
            if (videoIdx < 0) error("No playable video track found in downloaded file")
            val videoFormat = extractor.getTrackFormat(videoIdx)
            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val width = if (videoFormat.containsKey(MediaFormat.KEY_WIDTH)) videoFormat.getInteger(MediaFormat.KEY_WIDTH) else 0
            val height = if (videoFormat.containsKey(MediaFormat.KEY_HEIGHT)) videoFormat.getInteger(MediaFormat.KEY_HEIGHT) else 0
            if (width <= 0 || height <= 0) error("Downloaded video track has invalid dimensions (${width}x$height)")
            val rotation = if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) videoFormat.getInteger(MediaFormat.KEY_ROTATION) else 0
            val videoDurUs = if (videoFormat.containsKey(MediaFormat.KEY_DURATION)) videoFormat.getLong(MediaFormat.KEY_DURATION) else 0L

            val audioIdx = findTrackByMimePrefix(extractor, "audio/")
            val audioFormat = if (audioIdx >= 0) extractor.getTrackFormat(audioIdx) else null
            val audioMime = audioFormat?.getString(MediaFormat.KEY_MIME)
            if (requireAudio && audioMime.isNullOrBlank()) {
                error("Downloaded video has no audio track")
            }
            val audioDurUs = if (audioFormat != null && audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            val durationMs = (maxOf(videoDurUs, audioDurUs) / 1000L).coerceAtLeast(0L)

            return VerifiedVideoInfo(
                width = width,
                height = height,
                durationMs = durationMs,
                rotation = rotation,
                videoMime = videoMime,
                audioMime = audioMime,
                containerExt = container.first,
                containerMime = container.second
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun muxVideoAndAudioTracks(
        videoFile: File,
        audioFile: File,
        outputFile: File,
        outputFormat: Int,
        control: DownloadControlState? = null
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
            val videoMime = videoFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val audioMime = audioFormat.getString(MediaFormat.KEY_MIME).orEmpty()
            val isMp4Output = outputFormat == MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4
            if (!isMuxerTrackCompatible(isMp4Output, videoMime, audioMime)) {
                error("Incompatible codec for ${if (isMp4Output) "MP4" else "WebM"} container: $videoMime + $audioMime")
            }

            val maxVideoInput = if (videoFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                videoFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 0
            val maxAudioInput = if (audioFormat.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) {
                audioFormat.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE)
            } else 0
            var byteBuffer = ByteBuffer.allocateDirect(maxOf(maxVideoInput, maxAudioInput, 2 * 1024 * 1024))
            val bufferInfo = MediaCodec.BufferInfo()

            muxer = MediaMuxer(outputFile.absolutePath, outputFormat)
            if (videoFormat.containsKey(MediaFormat.KEY_ROTATION)) {
                val rotation = videoFormat.getInteger(MediaFormat.KEY_ROTATION)
                if (rotation in setOf(0, 90, 180, 270)) {
                    muxer.setOrientationHint(rotation)
                }
            }
            val outVideoTrack = muxer.addTrack(videoFormat)
            val outAudioTrack = muxer.addTrack(audioFormat)
            muxer.start()

            // Interleave video and audio samples in presentation-timestamp order for smooth seeking and playback
            var videoPts = videoExtractor.sampleTime
            var audioPts = audioExtractor.sampleTime
            var videoDone = videoPts < 0L
            var audioDone = audioPts < 0L
            val basePts = listOfNotNull(
                videoPts.takeIf { !videoDone },
                audioPts.takeIf { !audioDone }
            ).minOrNull() ?: 0L
            var lastVideoPts = -1L
            var lastAudioPts = -1L

            while (!videoDone || !audioDone) {
                control?.checkActive()
                val pickVideo = when {
                    videoDone -> false
                    audioDone -> true
                    else -> videoPts <= audioPts
                }
                val extractor = if (pickVideo) videoExtractor else audioExtractor
                val targetTrack = if (pickVideo) outVideoTrack else outAudioTrack
                bufferInfo.offset = 0
                val sampleSize = try {
                    extractor.readSampleData(byteBuffer, 0)
                } catch (_: IllegalArgumentException) {
                    // Grow buffer once for oversized 1080p/2K/4K keyframes
                    val largerSize = (byteBuffer.capacity() * 2).coerceAtMost(16 * 1024 * 1024)
                    if (largerSize <= byteBuffer.capacity()) throw IllegalStateException("Video frame exceeded mux buffer size")
                    byteBuffer = ByteBuffer.allocateDirect(largerSize)
                    extractor.readSampleData(byteBuffer, 0)
                }
                if (sampleSize < 0) {
                    if (pickVideo) videoDone = true else audioDone = true
                    continue
                }
                bufferInfo.size = sampleSize
                val normalizedPts = (extractor.sampleTime - basePts).coerceAtLeast(0L)
                val safePts = if (pickVideo) {
                    (if (normalizedPts <= lastVideoPts) lastVideoPts + 1L else normalizedPts).also { lastVideoPts = it }
                } else {
                    (if (normalizedPts <= lastAudioPts) lastAudioPts + 1L else normalizedPts).also { lastAudioPts = it }
                }
                bufferInfo.presentationTimeUs = safePts
                bufferInfo.flags = if ((extractor.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC) != 0) {
                    MediaCodec.BUFFER_FLAG_KEY_FRAME
                } else {
                    0
                }
                muxer.writeSampleData(targetTrack, byteBuffer, bufferInfo)
                val hasNext = extractor.advance()
                if (pickVideo) {
                    if (!hasNext) {
                        videoDone = true
                    } else {
                        videoPts = videoExtractor.sampleTime
                        if (videoPts < 0L) videoDone = true
                    }
                } else {
                    if (!hasNext) {
                        audioDone = true
                    } else {
                        audioPts = audioExtractor.sampleTime
                        if (audioPts < 0L) audioDone = true
                    }
                }
            }
            muxer.stop()
            if (!outputFile.exists() || outputFile.length() <= 1024L) {
                error("Muxed output file was empty")
            }
        } catch (e: DownloadPausedException) {
            runCatching { outputFile.delete() }
            throw e
        } catch (e: DownloadStoppedException) {
            runCatching { outputFile.delete() }
            throw e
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
        control: DownloadControlState? = null,
        onProgress: suspend (Int) -> Unit
    ) {
        val buffer = ByteArray(COPY_BUFFER_BYTES)
        var totalRead = 0L
        while (true) {
            control?.checkActive()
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
    ): String {
        val cleanRel = relFolder.trim().trim('/')
        return when (mode) {
            DownloadLocationMode.PUBLIC_MUSIC_ARTSONG -> {
                val base = if (isVideo) "Movies/artSie" else "Music/artSie"
                if (cleanRel.isEmpty()) "$base/$filename" else "$base/$cleanRel/$filename"
            }
            DownloadLocationMode.CUSTOM_SAF ->
                if (cleanRel.isEmpty()) "SAF/$filename" else "SAF/$cleanRel/$filename"
            DownloadLocationMode.PRIVATE_HIDDEN ->
                if (isVideo) "Offline Videos/$filename"
                else if (cleanRel.isEmpty()) "Private Offline Package/$filename"
                else "Private Offline Package/$cleanRel/$filename"
        }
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

    private fun detectCodecFromMagic(bytes: ByteArray): AudioCodec? =
        detectAudioCodecFromMagicBytes(bytes)

    companion object {
        private const val COPY_BUFFER_BYTES = 128 * 1024
        private const val IO_CHUNK_BUFFER_BYTES = 128 * 1024
        private const val MAGIC_PEEK_BYTES = 64
        private const val STALE_TEMP_MAX_AGE_MS = 60L * 60L * 1000L
        private const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
        internal const val INITIAL_DOWNLOAD_CHUNK_BYTES = 1024L * 1024L
        internal const val STEADY_DOWNLOAD_CHUNK_BYTES = 4L * 1024L * 1024L
        private const val PARALLEL_DOWNLOAD_THRESHOLD_BYTES = 1024L * 1024L
        private const val PARALLEL_MIN_REMAINING_BYTES = 512L * 1024L
        private const val PARALLEL_MAX_WORKERS_DEFAULT = 6
        private const val PARALLEL_MAX_WORKERS_VIDEO = 8
        private val HARD_REDIRECT_HTTP_CODES = setOf(401, 403, 404, 410, 416)
        private val RETRYABLE_HTTP_CODES = setOf(401, 403, 404, 408, 410, 416, 429)
        private val CLEN_QUERY_REGEX = Regex("""(?:^|[?&])clen=(\d+)""")
        private val CLEN_PATH_REGEX = Regex("""/clen/(\d+)""")

        internal fun retryBackoffMs(attempt: Int): Long = when (attempt) {
            0 -> 300L
            1 -> 800L
            2 -> 1600L
            else -> 3000L
        }

        internal fun buildPublicRelativePath(baseDir: String, relFolder: String): String {
            val cleanBase = baseDir.trim().trim('/')
            val cleanRel = relFolder.trim().trim('/')
            return if (cleanRel.isEmpty()) "$cleanBase/artSie" else "$cleanBase/artSie/$cleanRel"
        }

        internal fun isPartialChunkResponse(
            httpCode: Int,
            contentRange: String?,
            useQueryRange: Boolean,
            hasRequestedEnd: Boolean
        ): Boolean = httpCode == 206 || contentRange != null || (useQueryRange && hasRequestedEnd)

        internal fun shouldMarkServerEnd(
            isPartialChunk: Boolean,
            useEnd: Long?,
            startByte: Long,
            readInChunk: Long,
            position: Long,
            knownTotal: Long
        ): Boolean {
            if (knownTotal > 0L && position >= knownTotal) return true
            if (!isPartialChunk) return true
            if (useEnd != null && readInChunk < (useEnd - startByte + 1L)) return true
            return false
        }

        internal fun estimateAdaptiveVideoOnlyBytes(
            totalEstimatedBytes: Long,
            companionBitrateKbps: Int,
            durationMs: Long
        ): Long {
            if (totalEstimatedBytes <= 0L) return -1L
            if (companionBitrateKbps <= 0 || durationMs <= 0L) return totalEstimatedBytes
            val estAudioBytes = (companionBitrateKbps.toLong() * 1000L * durationMs) / 8_000L
            return (totalEstimatedBytes - estAudioBytes).takeIf { it > 0L } ?: -1L
        }

        internal fun detectAudioCodecFromMagicBytes(bytes: ByteArray): AudioCodec? {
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
            if (bytes.size >= 12 &&
                bytes[0] == 0x52.toByte() && bytes[1] == 0x49.toByte() &&
                bytes[2] == 0x46.toByte() && bytes[3] == 0x46.toByte() &&
                bytes[8] == 0x57.toByte() && bytes[9] == 0x41.toByte() &&
                bytes[10] == 0x56.toByte() && bytes[11] == 0x45.toByte()
            ) return AudioCodec.WAV
            if (bytes.size >= 12 &&
                bytes[0] == 0x46.toByte() && bytes[1] == 0x4F.toByte() &&
                bytes[2] == 0x52.toByte() && bytes[3] == 0x4D.toByte() &&
                bytes[8] == 0x41.toByte() && bytes[9] == 0x49.toByte() &&
                bytes[10] == 0x46.toByte() && (bytes[11] == 0x46.toByte() || bytes[11] == 0x43.toByte())
            ) return AudioCodec.AIFF
            if (bytes.size >= 8 &&
                bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() &&
                bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte()
            ) return AudioCodec.M4A
            if (bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
                bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
            ) return AudioCodec.WEBM
            return null
        }

        internal fun parseClenFromUrl(url: String): Long {
            val match = CLEN_QUERY_REGEX.find(url) ?: CLEN_PATH_REGEX.find(url)
            return match?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L } ?: -1L
        }

        internal fun parseDocumentSizeFromContentRange(header: String?): Long {
            if (header.isNullOrBlank()) return -1L
            val slashIdx = header.lastIndexOf('/')
            if (slashIdx < 0 || slashIdx >= header.lastIndex) return -1L
            return header.substring(slashIdx + 1).trim().toLongOrNull()?.takeIf { it > 0L } ?: -1L
        }

        internal fun detectVideoContainerFromMagic(bytes: ByteArray): Pair<String, String>? {
            if (bytes.size >= 8 &&
                bytes[4] == 0x66.toByte() && bytes[5] == 0x74.toByte() &&
                bytes[6] == 0x79.toByte() && bytes[7] == 0x70.toByte()
            ) {
                return "mp4" to "video/mp4"
            }
            if (bytes.size >= 4 &&
                bytes[0] == 0x1A.toByte() && bytes[1] == 0x45.toByte() &&
                bytes[2] == 0xDF.toByte() && bytes[3] == 0xA3.toByte()
            ) {
                val asciiHeader = String(bytes, 0, minOf(bytes.size, 64), Charsets.ISO_8859_1)
                    .lowercase(Locale.US)
                if (asciiHeader.contains("matroska") && !asciiHeader.contains("webm")) {
                    return "mkv" to "video/x-matroska"
                }
                return "webm" to "video/webm"
            }
            return null
        }

        internal fun canonicalVideoTierHeight(widthPx: Int, heightPx: Int): Int {
            if (widthPx <= 0 || heightPx <= 0) return heightPx.coerceAtLeast(0)
            val shortSide = minOf(widthPx, heightPx)
            val longSide = maxOf(widthPx, heightPx)
            val tiers = listOf(144, 240, 360, 480, 720, 1080, 1440, 2160)
            tiers.filter { isResolutionMatch(it, widthPx, heightPx) }
                .minByOrNull { tier ->
                    val expectedLongSide = (tier * 16) / 9
                    val shortDelta = kotlin.math.abs(shortSide - tier).toDouble() / tier.toDouble()
                    val longDelta = kotlin.math.abs(longSide - expectedLongSide).toDouble() / expectedLongSide.toDouble()
                    minOf(shortDelta, longDelta)
                }?.let { return it }
            return if (longSide >= (shortSide * 16) / 9) {
                ((longSide * 9) / 16).coerceAtLeast(shortSide)
            } else {
                shortSide
            }
        }

        internal fun isResolutionMatch(
            expectedHeightPx: Int,
            actualWidthPx: Int,
            actualHeightPx: Int
        ): Boolean {
            if (actualWidthPx <= 0 || actualHeightPx <= 0) return false
            if (expectedHeightPx <= 0) return true
            val shortSide = minOf(actualWidthPx, actualHeightPx)
            val longSide = maxOf(actualWidthPx, actualHeightPx)
            val expectedLongSide = (expectedHeightPx * 16) / 9
            val shortTolerance = maxOf(12, (expectedHeightPx * 8) / 100)
            val longTolerance = maxOf(20, (expectedLongSide * 8) / 100)
            return kotlin.math.abs(shortSide - expectedHeightPx) <= shortTolerance ||
                kotlin.math.abs(longSide - expectedLongSide) <= longTolerance
        }

        internal fun isMuxerTrackCompatible(
            isMp4Output: Boolean,
            videoMime: String,
            audioMime: String
        ): Boolean {
            val v = videoMime.lowercase(Locale.US)
            val a = audioMime.lowercase(Locale.US)
            return if (isMp4Output) {
                val videoOk = v == "video/avc" || v == "video/mp4v-es" || v == "video/hevc" || v == "video/3gpp"
                val audioOk = a == "audio/mp4a-latm" || a == "audio/mpeg" || a == "audio/amr-wb" || a == "audio/3gpp"
                videoOk && audioOk
            } else {
                val videoOk = v == "video/x-vnd.on2.vp9" || v == "video/x-vnd.on2.vp8"
                val audioOk = a == "audio/opus" || a == "audio/vorbis"
                videoOk && audioOk
            }
        }
    }
}
