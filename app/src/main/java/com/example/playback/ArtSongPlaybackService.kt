package com.example.playback

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.ParserException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.drm.DrmSessionManagerProvider
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.ArtSongApplication
import com.example.MainActivity
import com.example.data.remote.InnerTubeClient
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import okhttp3.Call
import okhttp3.OkHttpClient
import java.io.FileNotFoundException
import java.util.concurrent.TimeUnit

@OptIn(UnstableApi::class)
class ArtSongPlaybackService : MediaLibraryService() {

    private var mediaLibrarySession: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer
    private val playheadSyncHandler = Handler(Looper.getMainLooper())
    private val playheadSyncRunnable = object : Runnable {
        override fun run() {
            if (::player.isInitialized && player.isPlaying) {
                StudioBassTelemetry.syncPlayhead(
                    positionMs = player.currentPosition,
                    speed = player.playbackParameters.speed
                )
                playheadSyncHandler.postDelayed(this, 100L)
            }
        }
    }

    companion object {
        const val CHANNEL_ID = "artsong_playback_channel"
        const val ROOT_ID = "artsong_root"
        const val NODE_LOCAL = "artsong_local"
        const val NODE_LIKED = "artsong_liked"
        const val NODE_HIRES = "artsong_hires"
        const val CMD_TOGGLE_BIT_PERFECT = "com.artsong.CMD_TOGGLE_BIT_PERFECT"
        const val CMD_SET_SKIP_SILENCE = "com.artsong.CMD_SET_SKIP_SILENCE"
        const val ARG_SKIP_SILENCE_ENABLED = "skip_silence_enabled"
        const val CMD_SET_DOLBY_ATMOS = "com.artsong.CMD_SET_DOLBY_ATMOS"
        const val ARG_DOLBY_ATMOS_ENABLED = "dolby_atmos_enabled"
        const val CMD_SET_PREFERRED_OUTPUT_DEVICE = "com.artsong.CMD_SET_PREFERRED_OUTPUT_DEVICE"
        const val ARG_OUTPUT_DEVICE_ID = "output_device_id"
        const val ARG_OUTPUT_IS_BUILTIN_SPEAKER = "output_is_builtin_speaker"
    }

    private fun applyPreferredOutputDevice(androidDeviceId: Int, isBuiltinSpeaker: Boolean) {
        val audioManager = getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val targetDevice: AudioDeviceInfo? = when {
            isBuiltinSpeaker -> outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            androidDeviceId > 0 -> outputs.firstOrNull { it.id == androidDeviceId }
            else -> null
        }
        runCatching {
            if (isBuiltinSpeaker && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                audioManager.clearCommunicationDevice()
            }
            if (targetDevice != null) {
                player.setPreferredAudioDevice(targetDevice)
            } else {
                player.setPreferredAudioDevice(null)
            }
        }
    }

    private fun buildAudioAttributes(dolbyAtmosEnabled: Boolean): AudioAttributes {
        return AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setSpatializationBehavior(
                if (dolbyAtmosEnabled) C.SPATIALIZATION_BEHAVIOR_AUTO else C.SPATIALIZATION_BEHAVIOR_NEVER
            )
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: android.content.Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): DefaultAudioSink {
                return DefaultAudioSink.Builder(context)
                    .setEnableFloatOutput(true)
                    .setEnableAudioTrackPlaybackParams(true)
                    .setAudioProcessors(arrayOf(StudioAudioProcessor()))
                    .build()
            }
        }.setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .forceEnableMediaCodecAsynchronousQueueing()

        // Keep startup nearly instant (200ms) while buffering up to 3 minutes ahead so
        // online audio keeps playing smoothly through brief network drops and CDN stalls.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 60_000,
                /* maxBufferMs = */ 180_000,
                /* bufferForPlaybackMs = */ 200,
                /* bufferForPlaybackAfterRebufferMs = */ 2_500
            )
            .setBackBuffer(/* backBufferDurationMs = */ 30_000, /* retainBackBufferFromKeyframe = */ true)
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()

        val cfg = StudioDspController.activeConfig
        val audioAttributes = buildAudioAttributes(cfg.dolbyAtmosEnabled || cfg.spatialAudioEnabled)

        val appContainer = (applicationContext as? ArtSongApplication)?.container
        val dataSourceFactory = if (appContainer != null) {
            appContainer.streamCacheProvider.buildCacheDataSourceFactory()
        } else {
            val baseHttpClient = OkHttpClient.Builder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .pingInterval(20, TimeUnit.SECONDS)
                .retryOnConnectionFailure(true)
                .followRedirects(true)
                .followSslRedirects(true)
                .build()

            val streamCallFactory = Call.Factory { request ->
                val url = request.url.toString()
                val registered = com.example.data.remote.StreamRequestHeadersRegistry.lookup(url)
                val ua = registered?.userAgent ?: InnerTubeClient.userAgentForStreamUrl(url)
                val origin = if (registered != null) registered.originUrl else InnerTubeClient.originForStreamUrl(url)
                val patchedBuilder = request.newBuilder()
                    .header("User-Agent", ua)
                if (!origin.isNullOrBlank()) {
                    patchedBuilder.header("Origin", origin)
                    patchedBuilder.header("Referer", "$origin/")
                }
                baseHttpClient.newCall(patchedBuilder.build())
            }

            DefaultDataSource.Factory(
                this,
                RangeChunkingDataSource.Factory(OkHttpDataSource.Factory(streamCallFactory))
            )
        }

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)

        // Retry transient network hiccups quickly; fail fast on expired/fatal HTTP statuses
        // so PlaybackManager immediately refreshes the signed stream URL.
        val loadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(6) {
            override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val cause = loadErrorInfo.exception
                if (cause is HttpDataSource.InvalidResponseCodeException) {
                    val code = cause.responseCode
                    if (code == 400 || code == 401 || code == 403 || code == 404 || code == 410 || code == 416) {
                        return C.TIME_UNSET
                    }
                }
                if (cause is DataSourceException && cause.reason == DataSourceException.POSITION_OUT_OF_RANGE) {
                    return C.TIME_UNSET
                }
                if (cause is ParserException || cause is FileNotFoundException) {
                    return C.TIME_UNSET
                }
                return ((loadErrorInfo.errorCount - 1) * 400L).coerceAtMost(2_500L)
            }
        }

        val baseMediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory, extractorsFactory)
            .setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)

        val mediaSourceFactory = object : MediaSource.Factory {
            override fun setDrmSessionManagerProvider(
                drmSessionManagerProvider: DrmSessionManagerProvider
            ): MediaSource.Factory {
                baseMediaSourceFactory.setDrmSessionManagerProvider(drmSessionManagerProvider)
                return this
            }

            override fun setLoadErrorHandlingPolicy(
                loadErrorHandlingPolicy: LoadErrorHandlingPolicy
            ): MediaSource.Factory {
                baseMediaSourceFactory.setLoadErrorHandlingPolicy(loadErrorHandlingPolicy)
                return this
            }

            override fun getSupportedTypes(): IntArray = baseMediaSourceFactory.supportedTypes

            override fun createMediaSource(mediaItem: MediaItem): MediaSource {
                val videoUri = mediaItem.localConfiguration?.uri?.toString()
                val companion = VideoCompanionAudioRegistry.get(videoUri)
                    ?: return baseMediaSourceFactory.createMediaSource(mediaItem)
                val videoItemToPlay = if (mediaItem.localConfiguration?.mimeType.isNullOrBlank() && !videoUri.isNullOrBlank()) {
                    val vQueryMime = runCatching {
                        Uri.parse(videoUri).getQueryParameter("mime")?.substringBefore(';')?.trim()?.lowercase(java.util.Locale.US)
                    }.getOrNull().orEmpty()
                    val vCleanPath = videoUri.substringBefore('?').substringBefore('#').lowercase(java.util.Locale.US)
                    val explicitVideoMime = when {
                        vQueryMime == "video/webm" || vCleanPath.endsWith(".webm") -> MimeTypes.VIDEO_WEBM
                        vQueryMime == "video/mp4" || vCleanPath.endsWith(".mp4") -> MimeTypes.VIDEO_MP4
                        else -> null
                    }
                    if (explicitVideoMime != null) {
                        mediaItem.buildUpon().setMimeType(explicitVideoMime).build()
                    } else {
                        mediaItem
                    }
                } else {
                    mediaItem
                }
                val videoSource = baseMediaSourceFactory.createMediaSource(videoItemToPlay)
                val audioItemBuilder = MediaItem.Builder()
                    .setMediaId("${mediaItem.mediaId}_video_audio")
                    .setUri(Uri.parse(companion.url))
                companion.cacheKey?.let { audioItemBuilder.setCustomCacheKey(it) }
                val aQueryMime = runCatching {
                    Uri.parse(companion.url).getQueryParameter("mime")?.substringBefore(';')?.trim()?.lowercase(java.util.Locale.US)
                }.getOrNull().orEmpty()
                val aCleanPath = companion.url.substringBefore('?').substringBefore('#').lowercase(java.util.Locale.US)
                when {
                    companion.isHls -> audioItemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
                    aQueryMime == "audio/webm" || aCleanPath.endsWith(".webm") -> audioItemBuilder.setMimeType(MimeTypes.AUDIO_WEBM)
                    aQueryMime == "audio/mp4" || aCleanPath.endsWith(".m4a") -> audioItemBuilder.setMimeType(MimeTypes.AUDIO_MP4)
                    aQueryMime == "audio/ogg" || aCleanPath.endsWith(".opus") -> audioItemBuilder.setMimeType(MimeTypes.AUDIO_OPUS)
                }
                val audioSource = baseMediaSourceFactory.createMediaSource(audioItemBuilder.build())
                return MergingMediaSource(/* adjustPeriodTimeOffsets = */ true, videoSource, audioSource)
            }
        }

        player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000L)
            .setSeekForwardIncrementMs(10_000L)
            .build()

        val sessionActivityIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                playheadSyncHandler.removeCallbacks(playheadSyncRunnable)
                StudioBassTelemetry.setPlaybackState(
                    isPlaying = isPlaying,
                    positionMs = player.currentPosition,
                    speed = player.playbackParameters.speed
                )
                if (isPlaying) {
                    playheadSyncHandler.post(playheadSyncRunnable)
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                StudioBassTelemetry.onSeek(
                    positionMs = newPosition.positionMs,
                    isPlaying = player.isPlaying,
                    speed = player.playbackParameters.speed
                )
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                StudioBassTelemetry.onSeek(
                    positionMs = player.currentPosition,
                    isPlaying = player.isPlaying,
                    speed = player.playbackParameters.speed
                )
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED || playbackState == Player.STATE_IDLE) {
                    playheadSyncHandler.removeCallbacks(playheadSyncRunnable)
                    StudioBassTelemetry.setPlaybackState(
                        isPlaying = false,
                        positionMs = player.currentPosition,
                        speed = player.playbackParameters.speed
                    )
                }
            }
        })

        mediaLibrarySession = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(sessionActivityIntent)
            .build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? {
        return mediaLibrarySession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val stopOnRecents = (applicationContext as? ArtSongApplication)
            ?.container?.latestPreferences?.stopMusicOnCloseFromRecents ?: true
        val p = mediaLibrarySession?.player
        if (stopOnRecents) {
            p?.pause()
            p?.stop()
            stopSelf()
        } else if (p == null || !p.playWhenReady || p.mediaItemCount == 0 || p.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        playheadSyncHandler.removeCallbacks(playheadSyncRunnable)
        StudioBassTelemetry.clear()
        mediaLibrarySession?.run {
            player.release()
            release()
            mediaLibrarySession = null
        }
        super.onDestroy()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)
            if (manager.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "artSie Playback",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "High-fidelity playback controls and background audio service"
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession,
            controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult {
            val sessionCommands = MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS
                .buildUpon()
                .add(SessionCommand(CMD_TOGGLE_BIT_PERFECT, Bundle.EMPTY))
                .add(SessionCommand(CMD_SET_SKIP_SILENCE, Bundle.EMPTY))
                .add(SessionCommand(CMD_SET_DOLBY_ATMOS, Bundle.EMPTY))
                .add(SessionCommand(CMD_SET_PREFERRED_OUTPUT_DEVICE, Bundle.EMPTY))
                .build()
            return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(sessionCommands)
                .build()
        }

        override fun onCustomCommand(
            session: MediaSession,
            controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand,
            args: Bundle
        ): ListenableFuture<SessionResult> {
            when (customCommand.customAction) {
                CMD_SET_SKIP_SILENCE -> {
                    val enabled = args.getBoolean(ARG_SKIP_SILENCE_ENABLED, false)
                    player.skipSilenceEnabled = enabled
                }
                CMD_SET_DOLBY_ATMOS -> {
                    val enabled = args.getBoolean(ARG_DOLBY_ATMOS_ENABLED, false)
                    player.setAudioAttributes(buildAudioAttributes(enabled), true)
                }
                CMD_SET_PREFERRED_OUTPUT_DEVICE -> {
                    val deviceId = args.getInt(ARG_OUTPUT_DEVICE_ID, -1)
                    val isBuiltinSpeaker = args.getBoolean(ARG_OUTPUT_IS_BUILTIN_SPEAKER, false)
                    applyPreferredOutputDevice(deviceId, isBuiltinSpeaker)
                }
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val rootItem = MediaItem.Builder()
                .setMediaId(ROOT_ID)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle("artSie")
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build()
                )
                .build()
            return Futures.immediateFuture(LibraryResult.ofItem(rootItem, params))
        }

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val app = applicationContext as? ArtSongApplication
            val items = when (parentId) {
                ROOT_ID -> listOf(
                    browsableNode(NODE_LOCAL, "Local Hi-Res Library"),
                    browsableNode(NODE_HIRES, "Hi-Res Masters (24-bit+)"),
                    browsableNode(NODE_LIKED, "Liked Music")
                )
                NODE_LOCAL, NODE_HIRES, NODE_LIKED -> {
                    val snapshot = app?.container?.playbackManager?.librarySnapshot?.value.orEmpty()
                    val filtered = when (parentId) {
                        NODE_HIRES -> snapshot.filter { it.isHiRes }
                        NODE_LIKED -> snapshot.filter { it.isLiked }
                        else -> snapshot
                    }
                    filtered.take(50).map { track ->
                        MediaItem.Builder()
                            .setMediaId(track.id)
                            .setUri(track.uri)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(track.title)
                                    .setArtist(track.artist)
                                    .setAlbumTitle(track.album)
                                    .setIsBrowsable(false)
                                    .setIsPlayable(true)
                                    .build()
                            )
                            .build()
                    }
                }
                else -> emptyList()
            }
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(items), params))
        }

        private fun browsableNode(id: String, title: String): MediaItem {
            return MediaItem.Builder()
                .setMediaId(id)
                .setMediaMetadata(
                    MediaMetadata.Builder()
                        .setTitle(title)
                        .setIsBrowsable(true)
                        .setIsPlayable(false)
                        .build()
                )
                .build()
        }
    }
}
