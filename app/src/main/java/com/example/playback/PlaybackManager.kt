package com.example.playback

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionToken
import com.example.data.local.DacProfileDao
import com.example.data.local.RecentPlaysStore
import com.example.data.local.TasteMemoryDao
import com.example.data.local.TrackDao
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.AudioCodec
import com.example.data.model.AutoplayMode
import com.example.data.model.PartySessionState
import com.example.data.model.TasteMemory
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.model.VideoQualityOption
import com.example.data.remote.InnerTubeClient
import com.example.data.remote.YouTubeVideoSearchHelper
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class RepeatModeState {
    OFF,
    ALL,
    ONE
}

data class PlaybackUiState(
    val currentTrack: Track? = null,
    val queue: List<Track> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatModeState = RepeatModeState.OFF,
    val volumePercent: Int = 100,
    val showFloatingVolumeBar: Boolean = false,
    val sleepTimerRemainingMs: Long? = null,
    val isVideoModeActive: Boolean = false,
    val isLoadingVideo: Boolean = false,
    val activeVideoUri: String? = null,
    val availableVideoQualities: List<VideoQualityOption> = emptyList(),
    val isLoadingVideoQualities: Boolean = false,
    val activeVideoHeightPx: Int = 0,
    val activeVideoQualityLabel: String? = null,
    val isAutoVideoQuality: Boolean = true,
    val queueHistory: List<Track> = emptyList(),
    val isCurrentTrackArtTrackOnly: Boolean = false,
    val canUndoQueueChange: Boolean = false,
    val playbackError: String? = null,
    val requiresGoogleSignIn: Boolean = false
) {
    val activeVideoShortLabel: String?
        get() = when {
            isAutoVideoQuality -> "AUTO"
            activeVideoHeightPx >= 2160 -> "4K"
            activeVideoHeightPx >= 1440 -> "2K"
            activeVideoHeightPx > 0 -> "${activeVideoHeightPx}P"
            !activeVideoQualityLabel.isNullOrBlank() -> activeVideoQualityLabel.uppercase(java.util.Locale.US).removeSuffix(" HD").trim()
            else -> availableVideoQualities.firstOrNull { it.streamUrl == activeVideoUri }?.shortPillLabel
        }
}

class PlaybackManager(
    private val context: Context,
    private val trackDao: TrackDao,
    private val dacProfileDao: DacProfileDao,
    private val tasteMemoryDao: TasteMemoryDao,
    private val prefsRepo: UserPreferencesRepository,
    val audioPipeline: AudioPipelineEngine,
    val logger: DiagnosticLogger,
    private val recentPlaysStore: RecentPlaysStore? = null
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val _controllerFlow = MutableStateFlow<MediaController?>(null)
    val controllerFlow: StateFlow<MediaController?> = _controllerFlow.asStateFlow()

    private val _uiState = MutableStateFlow(PlaybackUiState())
    val uiState: StateFlow<PlaybackUiState> = _uiState.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    val librarySnapshot = MutableStateFlow<List<Track>>(emptyList())

    private val _partyState = MutableStateFlow(PartySessionState())
    val partyState: StateFlow<PartySessionState> = _partyState.asStateFlow()

    private var prefs: UserPreferences = UserPreferences()
    private var previousQueueSnapshot: Pair<List<Track>, Int>? = null
    private var positionTickerJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var floatingVolJob: Job? = null
    private var queueBuildJob: Job? = null
    private var seekResolveJob: Job? = null
    private var lookaheadJob: Job? = null
    private var bufferingWatchdogJob: Job? = null
    private var videoResolveJob: Job? = null
    private var videoQualitiesJob: Job? = null
    private var isResolvingActiveTrack = false
    private var isBufferingActiveTrack = false
    private var lastPlaybackBusyReported = false
    private var stallRecoveryCount = 0
    private val retryCountByTrackId = mutableMapOf<String, Int>()
    private val videoRetryCountByTrackId = mutableMapOf<String, Int>()
    private val audioTrackBackupById = mutableMapOf<String, Track>()
    private val resolvedVideoUrlById = mutableMapOf<String, String>()
    private val selectedVideoHeightById = mutableMapOf<String, Int>()
    private val sessionPlayedOrSuggestedIds = mutableSetOf<String>()
    @Volatile private var swappingVideoQualityTrackId: String? = null
    @Volatile private var swappingVideoQualityAtMs: Long = 0L
    @Volatile private var lastObservedLikedIds: Set<String> = emptySet()
    private var consecutiveFailureCount = 0
    private var lastRecordedPlayTrackId: String? = null
    private var lastRecordedPlayAtMs: Long = 0L
    private var voiceDuckingActive = false
    private var preDuckVolumePercent: Int? = null
    private var volumeFadeJob: Job? = null
    private var lastSkipSilenceApplied: Boolean? = null
    private var lastDolbyAtmosApplied: Boolean? = null
    private var pendingPreferredOutputDevice: DetectedOutputDevice? = null
    private var lastSpeedApplied: Float? = null
    private var sleepFadeMultiplier: Float = 1f
    private var lastCrossfadeInTrackId: String? = null

    private fun refreshPlaybackBusyState() {
        val busy = isResolvingActiveTrack || isBufferingActiveTrack
        if (busy != lastPlaybackBusyReported) {
            lastPlaybackBusyReported = busy
            onPlaybackBusyChanged?.invoke(busy)
        }
    }

    private fun isRemoteTrack(track: Track?): Boolean {
        val t = track ?: return false
        return t.isUnresolvedRemoteUri || t.uri.startsWith("http://") || t.uri.startsWith("https://")
    }

    fun currentPlayingVideoId(): String? = _uiState.value.currentTrack?.let { extractVideoId(it) }

    private fun recordPlayedTrackAsync(track: Track) {
        val now = System.currentTimeMillis()
        if (track.id == lastRecordedPlayTrackId && (now - lastRecordedPlayAtMs) < 1500L) {
            return
        }
        lastRecordedPlayTrackId = track.id
        lastRecordedPlayAtMs = now
        sessionPlayedOrSuggestedIds.add(track.id)
        if (track.uri.startsWith("http://") || track.uri.startsWith("https://")) {
            onCachePlayedTrackForOffline?.invoke(track)
        }
        scope.launch(Dispatchers.IO) {
            trackDao.recordPlay(track.id)
            recentPlaysStore?.recordPlay(track)
            updateTasteMemory(track, skipped = false)
        }
    }

    var streamingFastPeek: ((Track) -> Track?)? = null
    var streamingUriResolver: (suspend (Track, Boolean) -> Track)? = null
    var streamingResultResolver: (suspend (Track, Boolean) -> Result<Track>)? = null
    var streamingVideoFastPeek: ((Track) -> Track?)? = null
    var streamingVideoQualityPeek: ((Track) -> Pair<Int, String?>?)? = null
    var streamingIsArtTrackOnlyPeek: ((Track) -> Boolean)? = null
    var onTrackVideoAvailabilityDetected: ((Track, Boolean) -> Unit)? = null
    var streamingVideoResolver: (suspend (Track, Boolean) -> Result<Track>)? = null
    var streamingVideoByHeightResolver: (suspend (Track, Boolean, Int) -> Result<Track>)? = null
    var streamingVideoQualitiesResolver: (suspend (Track, Boolean) -> Result<List<VideoQualityOption>>)? = null
    var onVideoQualitySelected: ((Track, VideoQualityOption) -> Unit)? = null
    private val artTrackOnlyVideoIds = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    private fun isTrackArtTrackOnly(track: Track?): Boolean {
        if (track == null) return false
        val peek = streamingIsArtTrackOnlyPeek
        if (peek != null) {
            return peek(track)
        }
        return track.id in artTrackOnlyVideoIds
    }

    private fun shouldAutoStartVideo(track: Track?, artTrackOnly: Boolean, activePrefs: UserPreferences = prefs): Boolean =
        track != null &&
            track.canPlayVideoMode &&
            !artTrackOnly &&
            !activePrefs.preferMusicOnly
    var onStreamPlaybackError: ((Track) -> Unit)? = null
    var onStreamPlaybackSuccess: ((Track) -> Unit)? = null
    var onVideoStreamPlaybackError: ((Track, String?) -> Unit)? = null
    var onVideoStreamPlaybackSuccess: ((Track) -> Unit)? = null
    var onPlaybackBusyChanged: ((Boolean) -> Unit)? = null
    var onCancelPrewarmForVideo: ((String) -> Unit)? = null
    var onPrebufferNextTrack: ((Track) -> Unit)? = null
    var onCachePlayedTrackForOffline: ((Track) -> Unit)? = null

    fun updateLikedState(trackId: String, isLiked: Boolean, likeOrder: Int = 0) {
        lastObservedLikedIds = if (isLiked) lastObservedLikedIds + trackId else lastObservedLikedIds - trackId
        audioTrackBackupById[trackId]?.let { backup ->
            audioTrackBackupById[trackId] = backup.copy(isLiked = isLiked, likeOrder = likeOrder)
        }
        val state = _uiState.value
        val updatedCurrent = state.currentTrack?.let { cur ->
            if (cur.id == trackId) cur.copy(isLiked = isLiked, likeOrder = likeOrder) else cur
        }
        val updatedQueue = state.queue.map { item ->
            if (item.id == trackId) item.copy(isLiked = isLiked, likeOrder = likeOrder) else item
        }
        val updatedHistory = state.queueHistory.map { item ->
            if (item.id == trackId) item.copy(isLiked = isLiked, likeOrder = likeOrder) else item
        }
        if (updatedCurrent != state.currentTrack || updatedQueue != state.queue || updatedHistory != state.queueHistory) {
            _uiState.value = state.copy(
                currentTrack = updatedCurrent,
                queue = updatedQueue,
                queueHistory = updatedHistory
            )
        }
    }

    private suspend fun resolveTrackResult(track: Track, forceRefresh: Boolean): Result<Track> {
        streamingResultResolver?.let { return it.invoke(track, forceRefresh) }
        val resolved = streamingUriResolver?.invoke(track, forceRefresh) ?: track
        return if (resolved.isUnresolvedRemoteUri) {
            Result.failure(IllegalStateException("Could not load stream for '${track.title}'."))
        } else {
            Result.success(resolved)
        }
    }

    fun clearPlaybackError() {
        if (_uiState.value.playbackError != null || _uiState.value.requiresGoogleSignIn) {
            _uiState.value = _uiState.value.copy(
                playbackError = null,
                requiresGoogleSignIn = false
            )
        }
    }

    init {
        scope.launch {
            prefsRepo.preferencesFlow.collect { latest ->
                prefs = latest
                StudioDspController.updateFromPreferences(latest)
                applyPlaybackSpeed(latest.playbackSpeed)
                applySkipSilence(latest.skipSilenceEnabled)
                applyDolbyAtmos(latest.dolbyAtmosEnabled || latest.spatialAudioEnabled)
                updatePipelineForCurrent()
            }
        }
        scope.launch {
            trackDao.observeVisibleTracks().collect { tracks ->
                librarySnapshot.value = tracks
            }
        }
        scope.launch {
            trackDao.observeLikedTracks().collect { liked ->
                val likedIds = liked.map { it.id }.toSet()
                lastObservedLikedIds = likedIds
                val state = _uiState.value
                val nextCur = state.currentTrack?.let { cur ->
                    val shouldBeLiked = cur.id in likedIds
                    if (cur.isLiked != shouldBeLiked) cur.copy(isLiked = shouldBeLiked) else cur
                }
                val nextQueue = state.queue.map { item ->
                    val shouldBeLiked = item.id in likedIds
                    if (item.isLiked != shouldBeLiked) item.copy(isLiked = shouldBeLiked) else item
                }
                val nextHistory = state.queueHistory.map { item ->
                    val shouldBeLiked = item.id in likedIds
                    if (item.isLiked != shouldBeLiked) item.copy(isLiked = shouldBeLiked) else item
                }
                if (nextCur != state.currentTrack || nextQueue != state.queue || nextHistory != state.queueHistory) {
                    _uiState.value = state.copy(
                        currentTrack = nextCur,
                        queue = nextQueue,
                        queueHistory = nextHistory
                    )
                }
            }
        }
        connectController()
        registerCallStateWatcher()
    }

    fun getMediaController(): MediaController? = controller

    private fun connectController() {
        val token = SessionToken(context, ComponentName(context, ArtSongPlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        controllerFuture = future
        future.addListener({
            runCatching {
                val ctrl = future.get()
                controller = ctrl
                _controllerFlow.value = ctrl
                attachPlayerListener(ctrl)
                lastSpeedApplied = null
                lastSkipSilenceApplied = null
                lastDolbyAtmosApplied = null
                applyPlaybackSpeed(prefs.playbackSpeed)
                applySkipSilence(prefs.skipSilenceEnabled)
                applyDolbyAtmos(prefs.dolbyAtmosEnabled || prefs.spatialAudioEnabled)
                pendingPreferredOutputDevice?.let { sendPreferredOutputDeviceCommand(ctrl, it) }
                logger.log("Playback", "Connected to ArtSongPlaybackService MediaController")
            }.onFailure { err ->
                logger.log("Playback", "Controller connect error: ${err.message}")
            }
        }, ContextCompat.getMainExecutor(context))
    }

    private fun attachPlayerListener(player: Player) {
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    consecutiveFailureCount = 0
                    stallRecoveryCount = 0
                    isBufferingActiveTrack = false
                    bufferingWatchdogJob?.cancel()
                    refreshPlaybackBusyState()
                    _uiState.value.currentTrack?.let { active ->
                        retryCountByTrackId.remove(active.id)
                        if (_uiState.value.isVideoModeActive && _uiState.value.activeVideoUri != null) {
                            videoRetryCountByTrackId.remove(active.id)
                            onVideoStreamPlaybackSuccess?.invoke(active)
                        } else {
                            onStreamPlaybackSuccess?.invoke(active)
                        }
                        recordPlayedTrackAsync(active)
                    }
                } else {
                    updateBufferingStateAndWatchdog(player)
                }
                _uiState.value = _uiState.value.copy(isPlaying = isPlaying)
                if (isPlaying) startPositionTicker() else positionTickerJob?.cancel()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                stallRecoveryCount = 0
                bufferingWatchdogJob?.cancel()
                val idx = player.currentMediaItemIndex
                val queue = _uiState.value.queue
                var current = queue.getOrNull(idx)
                current?.let { extractVideoId(it) }?.let { onCancelPrewarmForVideo?.invoke(it) }
                if (current != null && current.isUnresolvedRemoteUri) {
                    val fastHit = streamingFastPeek?.invoke(current)?.takeIf { !it.isUnresolvedRemoteUri }
                    if (fastHit != null) {
                        current = fastHit
                        updateQueueTrackAt(idx, fastHit)
                        if (idx in 0 until player.mediaItemCount) {
                            player.replaceMediaItem(idx, toMediaItem(fastHit))
                            player.prepare()
                            player.play()
                        }
                    } else if (streamingResultResolver != null || streamingUriResolver != null) {
                        val target = current
                        seekResolveJob?.cancel()
                        seekResolveJob = scope.launch {
                            isResolvingActiveTrack = true
                            refreshPlaybackBusyState()
                            try {
                                val result = resolveTrackResult(target, false)
                                val resolved = result.getOrNull()
                                if (resolved != null && !resolved.isUnresolvedRemoteUri &&
                                    player.currentMediaItemIndex == idx &&
                                    _uiState.value.queue.getOrNull(idx)?.id == target.id &&
                                    !player.isPlaying &&
                                    !(_uiState.value.isVideoModeActive && _uiState.value.activeVideoUri != null)
                                ) {
                                    updateQueueTrackAt(idx, resolved)
                                    if (idx in 0 until player.mediaItemCount) {
                                        player.replaceMediaItem(idx, toMediaItem(resolved, forceAudioOnly = !_uiState.value.isVideoModeActive))
                                        player.prepare()
                                        player.play()
                                    }
                                } else if (resolved == null &&
                                    _uiState.value.queue.getOrNull(idx)?.id == target.id
                                ) {
                                    val errMsg = result.exceptionOrNull()?.message
                                        ?.takeIf { it.isNotBlank() && !InnerTubeClient.isBotCheckError(it) }
                                        ?: "Could not load stream for '${target.title}'."
                                    _uiState.value = _uiState.value.copy(
                                        playbackError = errMsg,
                                        requiresGoogleSignIn = false
                                    )
                                }
                            } finally {
                                isResolvingActiveTrack = false
                                refreshPlaybackBusyState()
                            }
                        }
                    }
                }
                _positionMs.value = player.currentPosition.coerceAtLeast(0L)
                val prevTrack = _uiState.value.currentTrack
                val artTrackOnly = isTrackArtTrackOnly(current)
                val sameTrack = current?.id != null && current.id == prevTrack?.id
                val inVideoQualitySwap = sameTrack &&
                    swappingVideoQualityTrackId == current?.id &&
                    (System.currentTimeMillis() - swappingVideoQualityAtMs) < 10_000L
                val transitioningUri = mediaItem?.localConfiguration?.uri?.toString()
                val expectedVideoUri = if (current != null) {
                    resolvedVideoUrlById[current.id]
                        ?: _uiState.value.activeVideoUri
                        ?: current.videoStreamUrl?.takeIf { !InnerTubeClient.isWatchPageUrl(it) && it.isNotBlank() }
                } else {
                    null
                }
                val isSwappingSameTrackToVideo = sameTrack &&
                    _uiState.value.isVideoModeActive &&
                    !artTrackOnly &&
                    (
                        inVideoQualitySwap ||
                            reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED ||
                            (!expectedVideoUri.isNullOrBlank() && transitioningUri == expectedVideoUri)
                        )
                val autoStartVideo = !sameTrack && shouldAutoStartVideo(current, artTrackOnly)
                val keepVideoForNext = isSwappingSameTrackToVideo || autoStartVideo
                val nextActiveVideoUri = when {
                    !keepVideoForNext || current == null -> null
                    current.hasDirectVideoContainer -> current.uri
                    else -> expectedVideoUri
                }
                if (!sameTrack) {
                    videoQualitiesJob?.cancel()
                    swappingVideoQualityTrackId = null
                }
                val nextHistory = if (!sameTrack && prevTrack != null) {
                    (listOf(prevTrack) + _uiState.value.queueHistory.filter { it.id != prevTrack.id && it.id != current?.id })
                        .take(MAX_QUEUE_HISTORY)
                } else {
                    _uiState.value.queueHistory
                }
                val normalizedCurrent = current?.let { c ->
                    val liked = c.id in lastObservedLikedIds || (c.isLiked && lastObservedLikedIds.isEmpty())
                    if (c.isLiked != liked) c.copy(isLiked = liked) else c
                }
                val cachedQualityInfo = if (keepVideoForNext && normalizedCurrent != null && !normalizedCurrent.hasDirectVideoContainer && nextActiveVideoUri != null) {
                    if (sameTrack && (_uiState.value.activeVideoHeightPx > 0 || !_uiState.value.activeVideoQualityLabel.isNullOrBlank())) {
                        _uiState.value.activeVideoHeightPx to _uiState.value.activeVideoQualityLabel
                    } else {
                        streamingVideoQualityPeek?.invoke(normalizedCurrent)
                    }
                } else {
                    null
                }
                _uiState.value = _uiState.value.copy(
                    currentTrack = normalizedCurrent,
                    currentIndex = idx,
                    durationMs = normalizedCurrent?.durationMs ?: player.duration.coerceAtLeast(0L),
                    isVideoModeActive = keepVideoForNext,
                    isLoadingVideo = keepVideoForNext && nextActiveVideoUri == null,
                    activeVideoUri = nextActiveVideoUri,
                    availableVideoQualities = if (keepVideoForNext && sameTrack) _uiState.value.availableVideoQualities else emptyList(),
                    isLoadingVideoQualities = if (keepVideoForNext && sameTrack) _uiState.value.isLoadingVideoQualities else false,
                    activeVideoHeightPx = cachedQualityInfo?.first ?: 0,
                    activeVideoQualityLabel = cachedQualityInfo?.second,
                    isAutoVideoQuality = if (keepVideoForNext && sameTrack) _uiState.value.isAutoVideoQuality else true,
                    queueHistory = nextHistory,
                    isCurrentTrackArtTrackOnly = artTrackOnly,
                    playbackError = null,
                    requiresGoogleSignIn = false
                )
                if (current != null) {
                    if (keepVideoForNext && !current.hasDirectVideoContainer) {
                        if (nextActiveVideoUri == null) {
                            resolveAndSwitchToVideo(
                                track = current,
                                index = idx,
                                forceRefresh = false,
                                fallbackToAudioOnFailure = autoStartVideo,
                                silentFallback = autoStartVideo
                            )
                        } else if (!sameTrack || _uiState.value.availableVideoQualities.isEmpty()) {
                            loadAvailableVideoQualities(current, forceRefresh = false)
                        }
                    }
                    recordPlayedTrackAsync(current)
                    handleDacLeadInAndPipeline(current, _uiState.value.queue, idx)
                    scheduleLookahead(idx, delayMs = 600L)
                    if (prefs.crossfadeSeconds > 0 &&
                        reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                        current.id != lastCrossfadeInTrackId
                    ) {
                        lastCrossfadeInTrackId = current.id
                        animateControllerVolume(
                            from = 0f,
                            to = targetEffectiveVolume(),
                            durationMs = (prefs.crossfadeSeconds * 1000L).coerceAtMost(2500L)
                        )
                    }
                }
                updateBufferingStateAndWatchdog(player)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) {
                    consecutiveFailureCount = 0
                    stallRecoveryCount = 0
                    val idx = player.currentMediaItemIndex
                    if (idx in _uiState.value.queue.indices) {
                        scheduleLookahead(idx, delayMs = 450L)
                    }
                }
                updateBufferingStateAndWatchdog(player)
                if (playbackState == Player.STATE_ENDED &&
                    (prefs.autoplayMode != AutoplayMode.OFF || prefs.continueToNextAlbum)
                ) {
                    triggerAutoplay()
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updateBufferingStateAndWatchdog(player)
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width <= 0 || videoSize.height <= 0) return
                val current = _uiState.value.currentTrack ?: return
                if (!YouTubeVideoSearchHelper.isLikelySquareArtTrackVideo(videoSize.width, videoSize.height)) {
                    if (_uiState.value.isVideoModeActive || current.hasDirectVideoContainer) {
                        artTrackOnlyVideoIds.remove(current.id)
                        onTrackVideoAvailabilityDetected?.invoke(current, true)
                    }
                    return
                }
                if (!current.hasDirectVideoContainer && !_uiState.value.isVideoModeActive) return
                artTrackOnlyVideoIds.add(current.id)
                onTrackVideoAvailabilityDetected?.invoke(current, false)
                resolvedVideoUrlById.remove(current.id)
                val wasVideoActive = _uiState.value.isVideoModeActive
                val normalizedTrack = if (current.codec == AudioCodec.WEBM || current.codec == AudioCodec.OPUS) {
                    val base = current.fileName.substringBeforeLast('.', current.title.take(40)).ifBlank { current.title.take(40) }
                    val opusTrack = current.copy(codec = AudioCodec.OPUS, fileName = "$base.opus", videoStreamUrl = null)
                    updateQueueTrackAt(_uiState.value.currentIndex, opusTrack)
                    opusTrack
                } else {
                    current
                }
                if (wasVideoActive && !current.hasDirectVideoContainer) {
                    fallBackVideoToAudio(
                        track = normalizedTrack,
                        index = _uiState.value.currentIndex,
                        resumePosMs = player.currentPosition.coerceAtLeast(0L),
                        message = "Album cover only — no music video available."
                    )
                    _uiState.value = _uiState.value.copy(
                        currentTrack = normalizedTrack,
                        isCurrentTrackArtTrackOnly = true
                    )
                } else {
                    _uiState.value = _uiState.value.copy(
                        currentTrack = normalizedTrack,
                        isVideoModeActive = false,
                        isLoadingVideo = false,
                        activeVideoUri = null,
                        availableVideoQualities = emptyList(),
                        isLoadingVideoQualities = false,
                        activeVideoHeightPx = 0,
                        activeVideoQualityLabel = null,
                        isCurrentTrackArtTrackOnly = true,
                        playbackError = if (wasVideoActive) "Album cover only — no music video available." else _uiState.value.playbackError
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                logger.log("Playback", "Player error: ${error.errorCodeName} - ${error.message}")
                bufferingWatchdogJob?.cancel()
                isBufferingActiveTrack = false
                refreshPlaybackBusyState()

                val idx = player.currentMediaItemIndex
                val current = _uiState.value.queue.getOrNull(idx)
                val resumePositionMs = player.currentPosition.coerceAtLeast(0L)

                // If Video Mode failed on a resolved video stream, retry video resolution first and
                // then gracefully fall back to audio-only so playback never breaks.
                val failedVideoUri = _uiState.value.activeVideoUri
                val isRecentQualitySwap = current != null &&
                    swappingVideoQualityTrackId == current.id &&
                    (System.currentTimeMillis() - swappingVideoQualityAtMs) < 10_000L
                if (current != null &&
                    (_uiState.value.isVideoModeActive || isRecentQualitySwap) &&
                    !current.hasDirectVideoContainer &&
                    (streamingVideoByHeightResolver != null || streamingVideoResolver != null)
                ) {
                    val vAttempts = videoRetryCountByTrackId[current.id] ?: 0
                    val activeHeight = selectedVideoHeightById[current.id] ?: _uiState.value.activeVideoHeightPx
                    if (!failedVideoUri.isNullOrBlank()) {
                        onVideoStreamPlaybackError?.invoke(current, failedVideoUri)
                    }
                    resolvedVideoUrlById.remove(current.id)
                    swappingVideoQualityTrackId = null
                    if (vAttempts < 2) {
                        videoRetryCountByTrackId[current.id] = vAttempts + 1
                        val transient = isTransientNetworkPlaybackError(error)
                        val forceRefresh = !transient || vAttempts >= 1
                        val retryHeight = if (vAttempts == 0 && activeHeight > 0 && !isRecentQualitySwap) activeHeight else 0
                        if (retryHeight == 0) {
                            selectedVideoHeightById.remove(current.id)
                            _uiState.value = _uiState.value.copy(isAutoVideoQuality = true)
                        }
                        resolveAndSwitchToVideo(
                            track = current,
                            index = idx,
                            forceRefresh = forceRefresh,
                            fallbackToAudioOnFailure = true,
                            preferredHeightPx = retryHeight
                        )
                        return
                    } else {
                        fallBackVideoToAudio(current, idx, resumePositionMs, "Video stream interrupted — switched to audio only.")
                        return
                    }
                }

                val hasResolver = streamingResultResolver != null || streamingUriResolver != null
                val isUnresolvedRemote = current != null && current.isUnresolvedRemoteUri
                val attemptsUsed = current?.let { retryCountByTrackId[it.id] ?: 0 } ?: 0
                val isResolvableRemote = current != null &&
                    (current.id.startsWith("ytm_") || current.isOpenMusicTrack || isUnresolvedRemote)
                val maxFailoverAttempts = if (current?.isOpenMusicTrack == true) 3 else MAX_STREAM_FAILOVER_ATTEMPTS

                // Retry the SAME stream silently at the current position on transient network errors
                // without blacklisting a healthy URL or evicting cached bytes from SimpleCache.
                if (!isUnresolvedRemote &&
                    current != null &&
                    attemptsUsed < 2 &&
                    isTransientNetworkPlaybackError(error)
                ) {
                    retryCountByTrackId[current.id] = attemptsUsed + 1
                    val backoffMs = if (attemptsUsed == 0) 150L else 550L
                    logger.log("Playback", "Transient network drop at ${resumePositionMs}ms; resuming in ${backoffMs}ms")
                    scope.launch {
                        delay(backoffMs)
                        if (player.currentMediaItemIndex == idx &&
                            _uiState.value.queue.getOrNull(idx)?.id == current.id &&
                            !player.isPlaying
                        ) {
                            player.seekTo(idx, resumePositionMs)
                            player.prepare()
                            player.play()
                        }
                    }
                    return
                }

                val canRetry = current != null &&
                    isResolvableRemote &&
                    hasResolver &&
                    (isUnresolvedRemote || attemptsUsed < maxFailoverAttempts)
                if (canRetry && current != null) {
                    if (!isUnresolvedRemote) {
                        retryCountByTrackId[current.id] = attemptsUsed + 1
                    }
                    _uiState.value = _uiState.value.copy(
                        playbackError = null,
                        requiresGoogleSignIn = false
                    )
                    scope.launch {
                        if (player.currentMediaItemIndex != idx || player.isPlaying) {
                            return@launch
                        }
                        val isFatalHttp = error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ||
                            error.errorCode == PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE ||
                            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                            error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                        if (!isUnresolvedRemote && (attemptsUsed >= 1 || isFatalHttp)) {
                            onStreamPlaybackError?.invoke(current)
                        }
                        isResolvingActiveTrack = true
                        refreshPlaybackBusyState()
                        val result = try {
                            resolveTrackResult(current, !isUnresolvedRemote)
                        } finally {
                            isResolvingActiveTrack = false
                            refreshPlaybackBusyState()
                        }
                        val refreshed = result.getOrNull()
                        val urlChangedOrRetriable = refreshed != null && (
                            refreshed.uri != current.uri ||
                                attemptsUsed <= 1 ||
                                isUnresolvedRemote
                            )
                        if (refreshed != null &&
                            !refreshed.isUnresolvedRemoteUri &&
                            urlChangedOrRetriable
                        ) {
                            if (idx in 0 until player.mediaItemCount &&
                                player.currentMediaItemIndex == idx &&
                                !player.isPlaying
                            ) {
                                updateQueueTrackAt(idx, refreshed)
                                player.replaceMediaItem(idx, toMediaItem(refreshed))
                                if (resumePositionMs > 1_500L) {
                                    player.seekTo(idx, resumePositionMs)
                                }
                                player.prepare()
                                player.play()
                            }
                            _uiState.value = _uiState.value.copy(playbackError = null, requiresGoogleSignIn = false)
                            return@launch
                        }
                        val err = result.exceptionOrNull()
                        val rawMsg = err?.message?.takeIf { it.isNotBlank() && !InnerTubeClient.isBotCheckError(it) }
                        val msg = rawMsg ?: if (current.isOpenMusicTrack) {
                            "Unable to stream '${current.title}' from ${current.onlineSourceDisplayName ?: "online source"}."
                        } else {
                            "Could not load audio stream for '${current.title}'"
                        }
                        fallbackAfterPlayerError(
                            player = player,
                            reason = msg,
                            requiresSignIn = false,
                            autoAdvance = !current.isOpenMusicTrack
                        )
                    }
                    return
                }
                val fallbackMsg = if (current?.isOpenMusicTrack == true) {
                    "Unable to stream '${current.title}' from ${current.onlineSourceDisplayName ?: "online source"} (${error.errorCodeName})."
                } else {
                    "Unable to play '${current?.title ?: "track"}' (${error.errorCodeName})"
                }
                fallbackAfterPlayerError(
                    player = player,
                    reason = fallbackMsg,
                    autoAdvance = current?.isOpenMusicTrack != true
                )
            }
        })
    }

    private fun updateBufferingStateAndWatchdog(player: Player) {
        val idx = player.currentMediaItemIndex
        val current = _uiState.value.queue.getOrNull(idx) ?: _uiState.value.currentTrack
        val activeBuffering = player.playbackState == Player.STATE_BUFFERING &&
            player.playWhenReady &&
            isRemoteTrack(current) &&
            !isResolvingActiveTrack
        isBufferingActiveTrack = activeBuffering
        refreshPlaybackBusyState()

        if (!activeBuffering) {
            bufferingWatchdogJob?.cancel()
            bufferingWatchdogJob = null
            return
        }
        if (bufferingWatchdogJob?.isActive == true || current == null) return
        val trackId = current.id
        bufferingWatchdogJob = scope.launch {
            val startPos = player.currentPosition.coerceAtLeast(0L)
            var lastBuffered = player.bufferedPosition.coerceAtLeast(0L)
            var progressExtensions = 0
            val waitMs = if (startPos < 1_000L) 5_000L else 6_500L

            while (true) {
                delay(waitMs)
                val latest = _uiState.value.queue.getOrNull(idx)
                if (player.playbackState != Player.STATE_BUFFERING ||
                    !player.playWhenReady ||
                    player.currentMediaItemIndex != idx ||
                    latest?.id != trackId
                ) {
                    return@launch
                }
                val curPos = player.currentPosition.coerceAtLeast(0L)
                if (curPos > startPos + 300L) {
                    return@launch
                }
                val curBuffered = player.bufferedPosition.coerceAtLeast(0L)
                if (curBuffered > lastBuffered + 600L && progressExtensions < 2) {
                    lastBuffered = curBuffered
                    progressExtensions++
                    continue
                }
                if (stallRecoveryCount == 0 && !latest.isUnresolvedRemoteUri) {
                    stallRecoveryCount = 1
                    logger.log("Playback", "Buffering stall detected at ${curPos}ms; reopening stream")
                    player.seekTo(idx, curPos)
                    player.prepare()
                    player.play()
                    return@launch
                }
                if (stallRecoveryCount <= 1 &&
                    _uiState.value.isVideoModeActive &&
                    !latest.hasDirectVideoContainer &&
                    !_uiState.value.activeVideoUri.isNullOrBlank() &&
                    (streamingVideoByHeightResolver != null || streamingVideoResolver != null)
                ) {
                    stallRecoveryCount = 2
                    val stalledVideoUri = _uiState.value.activeVideoUri!!
                    logger.log("Playback", "Persistent video stall at ${curPos}ms; refreshing video stream")
                    onVideoStreamPlaybackError?.invoke(latest, stalledVideoUri)
                    resolvedVideoUrlById.remove(latest.id)
                    selectedVideoHeightById.remove(latest.id)
                    resolveAndSwitchToVideo(
                        track = latest,
                        index = idx,
                        forceRefresh = true,
                        fallbackToAudioOnFailure = true,
                        preferredHeightPx = 0
                    )
                    return@launch
                }
                if (stallRecoveryCount <= 1 &&
                    (latest.id.startsWith("ytm_") || latest.isOpenMusicTrack) &&
                    (streamingResultResolver != null || streamingUriResolver != null)
                ) {
                    stallRecoveryCount = 2
                    logger.log("Playback", "Persistent stall at ${curPos}ms; refreshing stream URL")
                    onStreamPlaybackError?.invoke(latest)
                    isResolvingActiveTrack = true
                    refreshPlaybackBusyState()
                    val refreshed = try {
                        resolveTrackResult(latest, true).getOrNull()
                    } finally {
                        isResolvingActiveTrack = false
                        refreshPlaybackBusyState()
                    }
                    if (refreshed != null &&
                        !refreshed.isUnresolvedRemoteUri &&
                        player.currentMediaItemIndex == idx &&
                        _uiState.value.queue.getOrNull(idx)?.id == trackId &&
                        !player.isPlaying
                    ) {
                        updateQueueTrackAt(idx, refreshed)
                        if (idx in 0 until player.mediaItemCount) {
                            player.replaceMediaItem(idx, toMediaItem(refreshed))
                            if (curPos > 1_500L) {
                                player.seekTo(idx, curPos)
                            }
                            player.prepare()
                            player.play()
                        }
                    }
                }
                return@launch
            }
        }
    }

    private fun fallbackAfterPlayerError(
        player: Player,
        reason: String = "Playback error. Advancing if available...",
        requiresSignIn: Boolean = false,
        autoAdvance: Boolean = true
    ) {
        consecutiveFailureCount++
        _uiState.value = _uiState.value.copy(
            playbackError = reason,
            requiresGoogleSignIn = requiresSignIn
        )
        if (_partyState.value.isActive) {
            _partyState.value = _partyState.value.copy(
                lastError = "Recovered party queue after stream interruption",
                statusNote = "Active • Auto-recovered"
            )
        }
        if (autoAdvance && !requiresSignIn && consecutiveFailureCount < 2 && player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.prepare()
            player.play()
        } else {
            player.pause()
        }
    }

    private fun handleDacLeadInAndPipeline(current: Track, queue: List<Track>, idx: Int) {
        val upcoming = if (idx + 1 < queue.size) queue.subList(idx + 1, queue.size) else emptyList()
        val rateChanged = audioPipeline.planPath(current, upcoming, prefs)
        if (rateChanged && prefs.leadInSilenceMs > 0) {
            scope.launch {
                val ctrl = controller ?: return@launch
                val savedVol = ctrl.volume
                ctrl.volume = 0f
                delay(prefs.leadInSilenceMs.toLong())
                ctrl.volume = savedVol
                audioPipeline.clearLeadInFlag()
            }
        }
    }

    private fun updatePipelineForCurrent() {
        val state = _uiState.value
        val upcoming = if (state.currentIndex >= 0 && state.currentIndex + 1 < state.queue.size) {
            state.queue.subList(state.currentIndex + 1, state.queue.size)
        } else emptyList()
        audioPipeline.planPath(state.currentTrack, upcoming, prefs)
    }

    fun playTrack(track: Track, contextQueue: List<Track> = listOf(track), keepShuffleOverride: Boolean? = null) {
        if (track.isHidden) {
            logger.log("Playback", "Blocked playback of hidden track: ${track.title}")
            return
        }
        val safeContext = contextQueue.filter { !it.isHidden }
        val useShuffle = keepShuffleOverride ?: (if (prefs.playKeepsShuffle) _uiState.value.shuffleEnabled else false)
        val baseList = if (safeContext.any { it.id == track.id }) safeContext else listOf(track) + safeContext
        val orderedQueue = if (useShuffle) {
            val rest = baseList.filter { it.id != track.id }.shuffled()
            listOf(track) + rest
        } else {
            baseList
        }
        val startIndex = orderedQueue.indexOfFirst { it.id == track.id }.coerceAtLeast(0)
        saveQueueForUndo()
        setQueueAndPlay(orderedQueue, startIndex, useShuffle)
    }

    fun shuffleAndPlay(tracks: List<Track>) {
        val playable = tracks.filter { !it.isHidden }
        if (playable.isEmpty()) return
        saveQueueForUndo()
        val shuffled = playable.shuffled()
        setQueueAndPlay(shuffled, 0, true)
    }

    private fun setQueueAndPlay(queue: List<Track>, startIndex: Int, shuffle: Boolean) {
        queueBuildJob?.cancel()
        seekResolveJob?.cancel()
        lookaheadJob?.cancel()
        bufferingWatchdogJob?.cancel()
        videoResolveJob?.cancel()
        retryCountByTrackId.clear()
        videoRetryCountByTrackId.clear()
        consecutiveFailureCount = 0
        stallRecoveryCount = 0
        val initialWorkingQueue = queue.map { item ->
            if (item.isUnresolvedRemoteUri) {
                streamingFastPeek?.invoke(item)?.takeIf { !it.isUnresolvedRemoteUri } ?: item
            } else {
                item
            }
        }.toMutableList()
        val initialCurrent = initialWorkingQueue.getOrNull(startIndex)
        initialCurrent?.let { extractVideoId(it) }?.let { onCancelPrewarmForVideo?.invoke(it) }
        val needsRemoteStart = isRemoteTrack(initialCurrent)
        val artTrackOnly = isTrackArtTrackOnly(initialCurrent)
        val startInVideoMode = shouldAutoStartVideo(initialCurrent, artTrackOnly)
        val initialVideoUri = when {
            !startInVideoMode || initialCurrent == null -> null
            initialCurrent.hasDirectVideoContainer -> initialCurrent.uri
            else -> resolvedVideoUrlById[initialCurrent.id]
                ?: initialCurrent.videoStreamUrl?.takeIf { !InnerTubeClient.isWatchPageUrl(it) && it.isNotBlank() }
        }
        isResolvingActiveTrack = needsRemoteStart
        isBufferingActiveTrack = false
        refreshPlaybackBusyState()

        _positionMs.value = 0L
        _uiState.value = _uiState.value.copy(
            queue = initialWorkingQueue.toList(),
            currentIndex = startIndex,
            currentTrack = initialCurrent,
            shuffleEnabled = shuffle,
            durationMs = initialCurrent?.durationMs ?: 0L,
            positionMs = 0L,
            isVideoModeActive = startInVideoMode,
            isLoadingVideo = startInVideoMode && initialVideoUri == null,
            activeVideoUri = initialVideoUri,
            isCurrentTrackArtTrackOnly = artTrackOnly,
            playbackError = null,
            requiresGoogleSignIn = false
        )

        queueBuildJob = scope.launch {
            try {
                val workingQueue = initialWorkingQueue
                val hasResolver = streamingResultResolver != null || streamingUriResolver != null
                if (initialCurrent != null && hasResolver && initialCurrent.isUnresolvedRemoteUri) {
                    if (controller?.isPlaying == true) {
                        controller?.pause()
                    }
                    val result = resolveTrackResult(initialCurrent, false)
                    val resolved = result.getOrNull()
                    if (resolved == null || resolved.isUnresolvedRemoteUri) {
                        val err = result.exceptionOrNull()
                        val rawMsg = err?.message?.takeIf { it.isNotBlank() && !InnerTubeClient.isBotCheckError(it) }
                        val msg = rawMsg ?: "Could not load stream for '${initialCurrent.title}'."
                        _uiState.value = _uiState.value.copy(
                            playbackError = msg,
                            requiresGoogleSignIn = false
                        )
                        return@launch
                    }
                    workingQueue[startIndex] = resolved
                    _uiState.value = _uiState.value.copy(
                        queue = workingQueue.toList(),
                        currentTrack = resolved
                    )
                }

                var ctrl = controller
                if (ctrl == null) {
                    repeat(100) {
                        delay(25)
                        ctrl = controller
                        if (ctrl != null) return@repeat
                    }
                }
                if (ctrl != null) {
                    val activeCtrl = ctrl!!
                    val liveVideoActive = _uiState.value.isVideoModeActive &&
                        initialCurrent != null &&
                        initialCurrent.canPlayVideoMode &&
                        !_uiState.value.isCurrentTrackArtTrackOnly &&
                        !isTrackArtTrackOnly(initialCurrent)
                    val liveVideoUri = _uiState.value.activeVideoUri ?: initialVideoUri
                    val useInitialVideo = liveVideoActive &&
                        (initialCurrent!!.hasDirectVideoContainer || liveVideoUri != null)
                    val mediaItems = workingQueue.mapIndexed { idx, item ->
                        toMediaItem(
                            item,
                            useVideo = useInitialVideo && idx == startIndex,
                            forceAudioOnly = !liveVideoActive && idx == startIndex
                        )
                    }
                    activeCtrl.setMediaItems(mediaItems, startIndex, 0L)
                    activeCtrl.prepare()
                    activeCtrl.play()
                    updateBufferingStateAndWatchdog(activeCtrl)
                } else {
                    logger.log("Playback", "Controller not yet bound; could not start playback")
                    _uiState.value = _uiState.value.copy(
                        playbackError = "Playback service is still initializing. Tap play again."
                    )
                }

                val current = workingQueue.getOrNull(startIndex)
                if (current != null) {
                    val liveVideoActive = _uiState.value.isVideoModeActive &&
                        current.canPlayVideoMode &&
                        !_uiState.value.isCurrentTrackArtTrackOnly &&
                        !isTrackArtTrackOnly(current)
                    val liveVideoUri = _uiState.value.activeVideoUri ?: initialVideoUri
                    if (liveVideoActive && !current.hasDirectVideoContainer && liveVideoUri == null) {
                        resolveAndSwitchToVideo(
                            track = current,
                            index = startIndex,
                            forceRefresh = false,
                            fallbackToAudioOnFailure = true,
                            silentFallback = true
                        )
                    }
                    handleDacLeadInAndPipeline(current, workingQueue, startIndex)
                    scheduleLookahead(startIndex, delayMs = 650L)
                }
            } finally {
                isResolvingActiveTrack = false
                refreshPlaybackBusyState()
            }
        }
    }

    fun onExternalStreamResolved(videoId: String, streamUrl: String, codec: AudioCodec, bitrateKbps: Int) {
        if (videoId.isBlank() || streamUrl.startsWith("ytm://") ||
            streamUrl.startsWith("ia://") || streamUrl.startsWith("jam://") ||
            streamUrl.startsWith("sub://") || streamUrl.startsWith("jf://")
        ) return
        scope.launch {
            val state = _uiState.value
            val ctrl = controller
            val activeIdx = state.currentIndex
            state.queue.forEachIndexed { idx, track ->
                if (idx != activeIdx && track.isUnresolvedRemoteUri && extractVideoId(track) == videoId) {
                    val updated = track.copy(uri = streamUrl, codec = codec, bitrateKbps = bitrateKbps)
                    updateQueueTrackAt(idx, updated)
                    if (ctrl != null && idx in 0 until ctrl.mediaItemCount && ctrl.currentMediaItemIndex != idx) {
                        ctrl.replaceMediaItem(idx, toMediaItem(updated))
                    }
                }
            }
        }
    }

    private fun scheduleLookahead(activeIndex: Int, delayMs: Long = 500L) {
        if (streamingResultResolver == null && streamingUriResolver == null) return
        lookaheadJob?.cancel()
        lookaheadJob = scope.launch {
            delay(delayMs)
            // Wait until the active track is no longer resolving or buffering before pulling lookahead tracks.
            var waited = 0
            while ((isResolvingActiveTrack || isBufferingActiveTrack) && waited < 40) {
                delay(250L)
                waited++
            }
            if (_uiState.value.currentIndex != activeIndex) return@launch
            preResolveLookahead(activeIndex + 1, activeIndex - 1, activeIndex + 2, activeIndex + 3)
        }
    }

    private fun preResolveLookahead(vararg indices: Int) {
        if (streamingResultResolver == null && streamingUriResolver == null) return
        val activeIndex = _uiState.value.currentIndex
        val ordered = indices.distinct().filter { it != activeIndex }
        scope.launch {
            for (idx in ordered) {
                if (_uiState.value.currentIndex != activeIndex) return@launch
                if (isResolvingActiveTrack || isBufferingActiveTrack) return@launch
                val q = _uiState.value.queue
                val candidate = q.getOrNull(idx) ?: continue
                if (!candidate.isUnresolvedRemoteUri) {
                    if (idx == activeIndex + 1 && isRemoteTrack(candidate)) {
                        onPrebufferNextTrack?.invoke(candidate)
                    }
                    continue
                }

                val fastHit = streamingFastPeek?.invoke(candidate)?.takeIf { !it.isUnresolvedRemoteUri }
                val resolved = fastHit ?: resolveTrackResult(candidate, false).getOrNull() ?: continue
                if (resolved.isUnresolvedRemoteUri) continue

                val latestQueue = _uiState.value.queue
                val latestCandidate = latestQueue.getOrNull(idx) ?: continue
                if (latestCandidate.id != candidate.id || !latestCandidate.isUnresolvedRemoteUri) {
                    continue
                }
                val ctrl = controller
                if (ctrl != null && ctrl.currentMediaItemIndex == idx &&
                    (ctrl.isPlaying || ctrl.playbackState == Player.STATE_READY || ctrl.playbackState == Player.STATE_BUFFERING)
                ) {
                    continue
                }
                updateQueueTrackAt(idx, resolved)
                if (ctrl != null && idx in 0 until ctrl.mediaItemCount && ctrl.currentMediaItemIndex != idx) {
                    ctrl.replaceMediaItem(idx, toMediaItem(resolved))
                }
                if (idx == activeIndex + 1) {
                    onPrebufferNextTrack?.invoke(resolved)
                }
            }
        }
    }

    private fun updateQueueTrackAt(index: Int, updated: Track) {
        val q = _uiState.value.queue.toMutableList()
        if (index !in q.indices) return
        q[index] = updated
        val currentIdx = _uiState.value.currentIndex
        _uiState.value = _uiState.value.copy(
            queue = q,
            currentTrack = if (index == currentIdx) updated else _uiState.value.currentTrack
        )
    }

    fun updateTrackArtwork(trackId: String, artworkUri: String) {
        scope.launch {
            val state = _uiState.value
            var changed = false
            val updatedQueue = state.queue.map { t ->
                if (t.id == trackId && t.artworkUri != artworkUri) {
                    changed = true
                    t.copy(artworkUri = artworkUri)
                } else t
            }
            val updatedCurrent = if (state.currentTrack?.id == trackId && state.currentTrack.artworkUri != artworkUri) {
                changed = true
                state.currentTrack.copy(artworkUri = artworkUri)
            } else {
                state.currentTrack
            }
            if (changed) {
                _uiState.value = state.copy(
                    queue = updatedQueue,
                    currentTrack = updatedCurrent
                )
            }
        }
    }

    fun updateTrackMetadata(updated: Track) {
        scope.launch {
            val state = _uiState.value
            var changed = false
            val nextQueue = state.queue.map { t ->
                if (t.id == updated.id) {
                    changed = true
                    t.copy(
                        title = updated.title,
                        artist = updated.artist,
                        albumArtist = updated.albumArtist,
                        album = updated.album,
                        trackNumber = updated.trackNumber,
                        genre = updated.genre,
                        year = updated.year
                    )
                } else t
            }
            val nextCurrent = if (state.currentTrack?.id == updated.id) {
                changed = true
                state.currentTrack.copy(
                    title = updated.title,
                    artist = updated.artist,
                    albumArtist = updated.albumArtist,
                    album = updated.album,
                    trackNumber = updated.trackNumber,
                    genre = updated.genre,
                    year = updated.year
                )
            } else state.currentTrack
            if (changed) {
                _uiState.value = state.copy(
                    queue = nextQueue,
                    currentTrack = nextCurrent
                )
            }
        }
    }

    fun removeTrackCompletely(trackId: String) {
        scope.launch {
            previousQueueSnapshot = previousQueueSnapshot?.let { (q, idx) ->
                val filtered = q.filterNot { it.id == trackId }
                if (filtered.isEmpty()) null else filtered to idx.coerceIn(0, filtered.lastIndex)
            }
            val state = _uiState.value
            val matchingIndices = state.queue.mapIndexedNotNull { idx, t -> if (t.id == trackId) idx else null }
            if (matchingIndices.isEmpty() && state.currentTrack?.id != trackId) return@launch

            val remaining = state.queue.filterNot { it.id == trackId }
            val ctrl = controller
            if (remaining.isEmpty()) {
                ctrl?.stop()
                ctrl?.clearMediaItems()
                _positionMs.value = 0L
                _uiState.value = state.copy(
                    queue = emptyList(),
                    currentIndex = -1,
                    currentTrack = null,
                    isPlaying = false,
                    durationMs = 0L,
                    positionMs = 0L,
                    isVideoModeActive = false,
                    canUndoQueueChange = previousQueueSnapshot != null
                )
                audioPipeline.planPath(null, emptyList(), prefs)
            } else if (state.currentTrack?.id == trackId) {
                val nextIdx = state.currentIndex.coerceIn(0, remaining.lastIndex)
                setQueueAndPlay(remaining, nextIdx, state.shuffleEnabled)
            } else {
                val curId = state.currentTrack?.id
                val newCurIdx = remaining.indexOfFirst { it.id == curId }.coerceAtLeast(0)
                _uiState.value = state.copy(
                    queue = remaining,
                    currentIndex = newCurIdx,
                    currentTrack = remaining.getOrNull(newCurIdx),
                    canUndoQueueChange = previousQueueSnapshot != null
                )
                if (ctrl != null) {
                    for (idx in matchingIndices.asReversed()) {
                        if (idx in 0 until ctrl.mediaItemCount) {
                            ctrl.removeMediaItem(idx)
                        }
                    }
                }
                updatePipelineForCurrent()
            }
        }
    }

    private fun extractVideoId(track: Track): String? {
        if (track.isOpenMusicTrack) {
            return track.openMusicCacheId
        }
        return when {
            track.uri.startsWith("ytm://play/") -> track.uri.removePrefix("ytm://play/")
            track.id.startsWith("ytm_") -> track.id.removePrefix("ytm_")
            track.uri.contains("/streams/") -> track.uri.substringAfterLast("/streams/")
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    private fun toMediaItem(
        track: Track,
        useVideo: Boolean = false,
        forceAudioOnly: Boolean = false
    ): MediaItem {
        val candidateVideoUrl = resolvedVideoUrlById[track.id] ?: track.videoStreamUrl
        val playableVideoUrl = candidateVideoUrl?.takeIf {
            it.isNotBlank() && !InnerTubeClient.isWatchPageUrl(it)
        }
        val effectiveUri = when {
            forceAudioOnly -> if (prefs.seamlessQualityUpgrade && !track.upgradeFlacUri.isNullOrBlank()) {
                track.upgradeFlacUri
            } else {
                track.uri
            }
            useVideo && track.canPlayVideoMode && track.hasDirectVideoContainer -> track.uri
            useVideo && track.canPlayVideoMode && playableVideoUrl != null -> playableVideoUrl
            prefs.seamlessQualityUpgrade && !track.upgradeFlacUri.isNullOrBlank() -> track.upgradeFlacUri
            else -> track.uri
        }
        val isPlayingVideoOverride = playableVideoUrl != null && effectiveUri == playableVideoUrl && effectiveUri != track.uri
        val builder = MediaItem.Builder()
            .setMediaId(track.id)
            .setUri(Uri.parse(effectiveUri))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(track.title)
                    .setArtist(track.artist)
                    .setAlbumTitle(track.album)
                    .setAlbumArtist(track.albumArtist)
                    .setArtworkUri(track.artworkUri?.let { Uri.parse(it) })
                    .build()
            )
        StreamCacheProvider.computeCacheKey(extractVideoId(track), effectiveUri)?.let { cacheKey ->
            builder.setCustomCacheKey(cacheKey)
        }
        // Explicitly tag MIME type for HLS and extensionless GoogleVideo WebM/MP4 streams so
        // Media3 selects the exact extractor (Matroska/WebM, MP4, or HLS) immediately.
        val queryMime = runCatching {
            Uri.parse(effectiveUri).getQueryParameter("mime")?.substringBefore(';')?.trim()?.lowercase(java.util.Locale.US)
        }.getOrNull().orEmpty()
        val cleanPath = effectiveUri.substringBefore('?').substringBefore('#').lowercase(java.util.Locale.US)
        when {
            InnerTubeClient.isHlsStreamUrl(effectiveUri) || (!isPlayingVideoOverride && track.codec == AudioCodec.HLS) ->
                builder.setMimeType(MimeTypes.APPLICATION_M3U8)
            queryMime == "video/webm" || (isPlayingVideoOverride && cleanPath.endsWith(".webm")) ->
                builder.setMimeType(MimeTypes.VIDEO_WEBM)
            queryMime == "video/mp4" || (isPlayingVideoOverride && cleanPath.endsWith(".mp4")) ->
                builder.setMimeType(MimeTypes.VIDEO_MP4)
            queryMime == "audio/webm" ->
                builder.setMimeType(MimeTypes.AUDIO_WEBM)
            queryMime == "audio/mp4" ->
                builder.setMimeType(MimeTypes.AUDIO_MP4)
        }
        return builder.build()
    }

    private fun swapActiveMediaItemPreservingPosition(
        ctrl: MediaController,
        index: Int,
        track: Track,
        useVideo: Boolean,
        overrideResumePosMs: Long? = null
    ) {
        val state = _uiState.value
        val liveIdx = state.queue.indexOfFirst { it.id == track.id }
            .takeIf { it in 0 until ctrl.mediaItemCount }
            ?: index.takeIf { it in 0 until ctrl.mediaItemCount && ctrl.getMediaItemAt(it).mediaId == track.id }
            ?: ctrl.currentMediaItemIndex.takeIf { it in 0 until ctrl.mediaItemCount && ctrl.getMediaItemAt(it).mediaId == track.id }
            ?: return
        val resumePos = (overrideResumePosMs ?: _positionMs.value.takeIf { prefs.smartAudioAlignment && it > 0L } ?: ctrl.currentPosition).coerceAtLeast(0L)
        val wasPlaying = ctrl.isPlaying || ctrl.playWhenReady
        val mediaItem = toMediaItem(track, useVideo = useVideo, forceAudioOnly = !useVideo)
        if (useVideo) {
            swappingVideoQualityTrackId = track.id
            swappingVideoQualityAtMs = System.currentTimeMillis()
        }
        val wasOnSameIndex = ctrl.currentMediaItemIndex == liveIdx
        ctrl.replaceMediaItem(liveIdx, mediaItem)
        if (!wasOnSameIndex || resumePos > 0L) {
            ctrl.seekTo(liveIdx, resumePos)
        }
        ctrl.prepare()
        ctrl.volume = targetEffectiveVolume()
        if (wasPlaying) {
            ctrl.play()
        }
    }

    fun togglePlayPause() {
        val ctrl = controller ?: return
        val fadeMs = prefs.fadeOnPlayPauseSkipMs.coerceIn(0, 1000).toLong()
        if (ctrl.isPlaying) {
            if (fadeMs > 0L) {
                animateControllerVolume(from = ctrl.volume, to = 0f, durationMs = fadeMs) {
                    ctrl.pause()
                    ctrl.volume = targetEffectiveVolume()
                }
            } else {
                ctrl.pause()
            }
        } else {
            val state = _uiState.value
            val cur = state.currentTrack
            if (cur != null && cur.isUnresolvedRemoteUri && ctrl.playbackState == Player.STATE_IDLE) {
                setQueueAndPlay(
                    state.queue.ifEmpty { listOf(cur) },
                    state.currentIndex.coerceAtLeast(0),
                    state.shuffleEnabled
                )
            } else {
                if (ctrl.playbackState == Player.STATE_IDLE) ctrl.prepare()
                if (fadeMs > 0L) {
                    ctrl.volume = 0f
                    ctrl.play()
                    animateControllerVolume(from = 0f, to = targetEffectiveVolume(), durationMs = fadeMs)
                } else {
                    ctrl.volume = targetEffectiveVolume()
                    ctrl.play()
                }
            }
        }
    }

    fun seekTo(positionMs: Long) {
        val clamped = positionMs.coerceIn(0L, (_uiState.value.durationMs).coerceAtLeast(1L))
        controller?.seekTo(clamped)
        _positionMs.value = clamped
    }

    fun skipNext() {
        val state = _uiState.value
        state.currentTrack?.let { current ->
            if (_positionMs.value < 15_000L) {
                scope.launch(Dispatchers.IO) {
                    trackDao.recordSkip(current.id)
                    updateTasteMemory(current, skipped = true)
                }
            }
        }
        val ctrl = controller
        if (ctrl != null && ctrl.hasNextMediaItem()) {
            seekToQueueIndexSafely(ctrl, state.currentIndex + 1)
        } else if (state.queue.isNotEmpty() && state.repeatMode == RepeatModeState.ALL) {
            if (ctrl != null) seekToQueueIndexSafely(ctrl, 0)
        } else if (prefs.autoplayMode != AutoplayMode.OFF) {
            triggerAutoplay()
        }
    }

    fun skipPrevious(forcePreviousTrack: Boolean = false) {
        val state = _uiState.value
        val ctrl = controller
        if (!forcePreviousTrack && ctrl != null && ctrl.currentPosition > 3_500L) {
            ctrl.seekTo(0L)
        } else if (ctrl != null && ctrl.hasPreviousMediaItem()) {
            seekToQueueIndexSafely(ctrl, (state.currentIndex - 1).coerceAtLeast(0))
        } else if (forcePreviousTrack && state.queue.isNotEmpty() && state.repeatMode == RepeatModeState.ALL) {
            if (ctrl != null) seekToQueueIndexSafely(ctrl, state.queue.lastIndex)
        } else if (ctrl != null) {
            ctrl.seekTo(0L)
        }
    }

    private fun seekToQueueIndexSafely(ctrl: MediaController, targetIndex: Int) {
        seekResolveJob?.cancel()
        val rawTarget = _uiState.value.queue.getOrNull(targetIndex)
        rawTarget?.let { extractVideoId(it) }?.let { onCancelPrewarmForVideo?.invoke(it) }
        val fastHit = if (rawTarget != null && rawTarget.isUnresolvedRemoteUri) {
            streamingFastPeek?.invoke(rawTarget)?.takeIf { !it.isUnresolvedRemoteUri }
        } else null
        val target = if (fastHit != null) {
            updateQueueTrackAt(targetIndex, fastHit)
            if (targetIndex < ctrl.mediaItemCount) {
                ctrl.replaceMediaItem(targetIndex, toMediaItem(fastHit))
            }
            fastHit
        } else rawTarget

        val hasResolver = streamingResultResolver != null || streamingUriResolver != null
        if (target != null && target.isUnresolvedRemoteUri && hasResolver) {
            _uiState.value = _uiState.value.copy(
                currentTrack = target,
                currentIndex = targetIndex,
                positionMs = 0L,
                durationMs = target.durationMs,
                playbackError = null,
                requiresGoogleSignIn = false
            )
            _positionMs.value = 0L
            seekResolveJob = scope.launch {
                isResolvingActiveTrack = true
                refreshPlaybackBusyState()
                try {
                    val result = resolveTrackResult(target, false)
                    val resolved = result.getOrNull()
                    if (_uiState.value.queue.getOrNull(targetIndex)?.id != target.id) return@launch
                    if (resolved != null && !resolved.isUnresolvedRemoteUri) {
                        updateQueueTrackAt(targetIndex, resolved)
                        if (targetIndex < ctrl.mediaItemCount) {
                            ctrl.replaceMediaItem(targetIndex, toMediaItem(resolved))
                        }
                        ctrl.seekTo(targetIndex, 0L)
                        ctrl.prepare()
                        ctrl.play()
                    } else {
                        val err = result.exceptionOrNull()
                        val rawMsg = err?.message?.takeIf { it.isNotBlank() && !InnerTubeClient.isBotCheckError(it) }
                        val msg = rawMsg ?: "Could not load stream for '${target.title}'."
                        _uiState.value = _uiState.value.copy(
                            playbackError = msg,
                            requiresGoogleSignIn = false
                        )
                    }
                } finally {
                    isResolvingActiveTrack = false
                    refreshPlaybackBusyState()
                }
            }
        } else {
            val fadeMs = prefs.fadeOnPlayPauseSkipMs.coerceIn(0, 1000).toLong()
            if (fadeMs > 0L && ctrl.isPlaying) {
                animateControllerVolume(from = ctrl.volume, to = 0f, durationMs = (fadeMs / 2).coerceAtLeast(40L)) {
                    ctrl.seekTo(targetIndex, 0L)
                    if (ctrl.playbackState == Player.STATE_IDLE) ctrl.prepare()
                    ctrl.play()
                    animateControllerVolume(from = 0f, to = targetEffectiveVolume(), durationMs = fadeMs)
                }
            } else {
                ctrl.seekTo(targetIndex, 0L)
                if (ctrl.playbackState == Player.STATE_IDLE) {
                    ctrl.prepare()
                }
                ctrl.volume = targetEffectiveVolume()
                ctrl.play()
            }
        }
    }

    fun toggleShuffle() {
        val next = !_uiState.value.shuffleEnabled
        _uiState.value = _uiState.value.copy(shuffleEnabled = next)
        val state = _uiState.value
        val current = state.currentTrack ?: return
        saveQueueForUndo()
        val reordered = if (next) {
            listOf(current) + state.queue.filter { it.id != current.id }.shuffled()
        } else {
            state.queue
        }
        if (next) {
            setQueueAndPlay(reordered, 0, true)
        }
    }

    fun cycleRepeatMode() {
        val next = when (_uiState.value.repeatMode) {
            RepeatModeState.OFF -> RepeatModeState.ALL
            RepeatModeState.ALL -> RepeatModeState.ONE
            RepeatModeState.ONE -> RepeatModeState.OFF
        }
        _uiState.value = _uiState.value.copy(repeatMode = next)
        controller?.repeatMode = when (next) {
            RepeatModeState.OFF -> Player.REPEAT_MODE_OFF
            RepeatModeState.ALL -> Player.REPEAT_MODE_ALL
            RepeatModeState.ONE -> Player.REPEAT_MODE_ONE
        }
    }

    fun enqueueNext(track: Track) {
        if (track.isHidden) return
        saveQueueForUndo()
        val state = _uiState.value
        if (state.queue.isEmpty()) {
            playTrack(track)
            return
        }
        val insertIdx = (state.currentIndex + 1).coerceIn(0, state.queue.size)
        val updated = state.queue.toMutableList().apply { add(insertIdx, track) }
        _uiState.value = state.copy(queue = updated)
        controller?.addMediaItem(insertIdx, toMediaItem(track))
        updatePipelineForCurrent()
        preResolveLookahead(insertIdx)
    }

    fun enqueueLater(track: Track) {
        if (track.isHidden) return
        saveQueueForUndo()
        val state = _uiState.value
        if (state.queue.isEmpty()) {
            playTrack(track)
            return
        }
        val insertIdx = state.queue.size
        val updated = state.queue + track
        _uiState.value = state.copy(queue = updated)
        controller?.addMediaItem(toMediaItem(track))
        updatePipelineForCurrent()
        preResolveLookahead(insertIdx)
    }

    fun removeFromQueue(index: Int) {
        val state = _uiState.value
        if (index !in state.queue.indices || index == state.currentIndex) return
        saveQueueForUndo()
        val updated = state.queue.toMutableList().apply { removeAt(index) }
        val newCurrentIdx = if (index < state.currentIndex) state.currentIndex - 1 else state.currentIndex
        _uiState.value = state.copy(queue = updated, currentIndex = newCurrentIdx)
        controller?.removeMediaItem(index)
        updatePipelineForCurrent()
    }

    fun undoQueueChange() {
        val snap = previousQueueSnapshot ?: return
        previousQueueSnapshot = null
        setQueueAndPlay(snap.first, snap.second, _uiState.value.shuffleEnabled)
        _uiState.value = _uiState.value.copy(canUndoQueueChange = false)
    }

    private fun saveQueueForUndo() {
        val state = _uiState.value
        if (state.queue.isNotEmpty()) {
            previousQueueSnapshot = state.queue to state.currentIndex.coerceAtLeast(0)
            _uiState.value = state.copy(canUndoQueueChange = true)
        }
    }

    fun setVolumePercent(percent: Int) {
        voiceDuckingActive = false
        preDuckVolumePercent = null
        val capped = percent.coerceIn(0, prefs.safeVolumeCapPercent)
        val floatVol = audioPipeline.applySafeVolume(capped, prefs)
        controller?.volume = floatVol
        _uiState.value = _uiState.value.copy(
            volumePercent = capped,
            showFloatingVolumeBar = true
        )
        floatingVolJob?.cancel()
        floatingVolJob = scope.launch {
            delay(2500)
            _uiState.value = _uiState.value.copy(showFloatingVolumeBar = false)
        }
    }

    fun setVoiceDucking(ducked: Boolean) {
        if (ducked) {
            if (!voiceDuckingActive) {
                voiceDuckingActive = true
                preDuckVolumePercent = _uiState.value.volumePercent
                val duckedGain = (audioPipeline.applySafeVolume(_uiState.value.volumePercent, prefs) * 0.18f)
                    .coerceIn(0f, 0.25f)
                controller?.volume = duckedGain
            }
        } else if (voiceDuckingActive) {
            voiceDuckingActive = false
            val restorePercent = preDuckVolumePercent ?: _uiState.value.volumePercent
            preDuckVolumePercent = null
            controller?.volume = audioPipeline.applySafeVolume(restorePercent, prefs)
        }
    }

    fun toggleVideoMode() {
        val state = _uiState.value
        val current = state.currentTrack ?: return
        if (!current.canPlayVideoMode || isTrackArtTrackOnly(current)) return
        val idx = state.currentIndex
        val ctrl = controller
        videoResolveJob?.cancel()
        videoQualitiesJob?.cancel()

        if (state.isVideoModeActive) {
            // Switch back to Audio Only cleanly without losing playback position
            val activeVideoUri = state.activeVideoUri
            _uiState.value = state.copy(
                isVideoModeActive = false,
                isLoadingVideo = false,
                activeVideoUri = null,
                availableVideoQualities = emptyList(),
                isLoadingVideoQualities = false,
                activeVideoHeightPx = 0,
                activeVideoQualityLabel = null
            )
            if (current.hasDirectVideoContainer || ctrl == null) return
            val currentMediaUri = ctrl.currentMediaItem?.localConfiguration?.uri?.toString()
            if (activeVideoUri != null && currentMediaUri == activeVideoUri) {
                val audioBackup = audioTrackBackupById[current.id] ?: current
                if (!audioBackup.isUnresolvedRemoteUri && !audioBackup.hasDirectVideoContainer) {
                    updateQueueTrackAt(idx, audioBackup)
                    swapActiveMediaItemPreservingPosition(ctrl, idx, audioBackup, useVideo = false)
                } else {
                    fallBackVideoToAudio(current, idx, ctrl.currentPosition.coerceAtLeast(0L), null)
                }
            }
            return
        }

        // Turning Video Mode ON
        if (!current.hasDirectVideoContainer && !current.isUnresolvedRemoteUri) {
            audioTrackBackupById[current.id] = current
        }

        if (current.hasDirectVideoContainer) {
            _uiState.value = state.copy(
                isVideoModeActive = true,
                isLoadingVideo = false,
                activeVideoUri = current.uri,
                availableVideoQualities = emptyList(),
                isLoadingVideoQualities = false,
                activeVideoHeightPx = 0,
                activeVideoQualityLabel = null,
                playbackError = null
            )
            if (ctrl != null) {
                val activeUri = ctrl.currentMediaItem?.localConfiguration?.uri?.toString()
                if (activeUri != current.uri && idx in 0 until ctrl.mediaItemCount) {
                    swapActiveMediaItemPreservingPosition(ctrl, idx, current, useVideo = true)
                } else if (ctrl.playbackState == Player.STATE_IDLE) {
                    ctrl.prepare()
                    ctrl.play()
                }
            }
            return
        }

        val fastVideoTrack = (
            resolvedVideoUrlById[current.id]?.let { current.copy(videoStreamUrl = it) }
                ?: current.takeIf { it.hasDirectPlayableVideoUrl }
                ?: streamingVideoFastPeek?.invoke(current)?.takeIf { it.hasDirectPlayableVideoUrl }
            )
        if (fastVideoTrack != null && ctrl != null && idx in 0 until ctrl.mediaItemCount) {
            val videoUrl = fastVideoTrack.videoStreamUrl!!
            resolvedVideoUrlById[current.id] = videoUrl
            val cachedQuality = streamingVideoQualityPeek?.invoke(current)
            updateQueueTrackAt(idx, fastVideoTrack)
            _uiState.value = _uiState.value.copy(
                isVideoModeActive = true,
                isLoadingVideo = false,
                activeVideoUri = videoUrl,
                activeVideoHeightPx = cachedQuality?.first ?: 0,
                activeVideoQualityLabel = cachedQuality?.second,
                playbackError = null
            )
            swapActiveMediaItemPreservingPosition(ctrl, idx, fastVideoTrack, useVideo = true)
            loadAvailableVideoQualities(current, forceRefresh = false)
            return
        }

        // Default to lowest available resolution (0) so video playback starts almost instantaneously.
        selectedVideoHeightById.remove(current.id)
        _uiState.value = state.copy(
            isVideoModeActive = true,
            isLoadingVideo = true,
            activeVideoUri = null,
            availableVideoQualities = emptyList(),
            isLoadingVideoQualities = false,
            activeVideoHeightPx = 0,
            activeVideoQualityLabel = null,
            playbackError = null
        )
        resolveAndSwitchToVideo(
            track = current,
            index = idx,
            forceRefresh = false,
            fallbackToAudioOnFailure = false,
            preferredHeightPx = 0
        )
    }

    fun selectVideoQuality(option: VideoQualityOption) {
        val state = _uiState.value
        val current = state.currentTrack ?: return
        if (!state.isVideoModeActive || current.hasDirectVideoContainer) return
        val ctrl = controller ?: return
        if (option.id == VideoQualityOption.AUTO_OPTION_ID) {
            selectAutoVideoQuality()
            return
        }
        val liveIdx = state.queue.indexOfFirst { it.id == current.id }
            .takeIf { it in 0 until ctrl.mediaItemCount }
            ?: state.currentIndex
        if (liveIdx !in 0 until ctrl.mediaItemCount) return
        if (option.streamUrl.isBlank()) return
        if (option.streamUrl == state.activeVideoUri && !state.isAutoVideoQuality) return

        videoResolveJob?.cancel()
        onVideoQualitySelected?.invoke(current, option)
        resolvedVideoUrlById[current.id] = option.streamUrl
        if (option.heightPx > 0) {
            selectedVideoHeightById[current.id] = option.heightPx
        } else {
            selectedVideoHeightById.remove(current.id)
        }
        videoRetryCountByTrackId[current.id] = 0
        swappingVideoQualityTrackId = current.id
        swappingVideoQualityAtMs = System.currentTimeMillis()
        if (!current.hasDirectVideoContainer && !current.isUnresolvedRemoteUri) {
            audioTrackBackupById.putIfAbsent(current.id, current)
        }
        val merged = current.copy(videoStreamUrl = option.streamUrl)
        updateQueueTrackAt(liveIdx, merged)
        _uiState.value = _uiState.value.copy(
            isLoadingVideo = false,
            activeVideoUri = option.streamUrl,
            activeVideoHeightPx = option.heightPx,
            activeVideoQualityLabel = option.label,
            isAutoVideoQuality = false,
            playbackError = null
        )
        swapActiveMediaItemPreservingPosition(ctrl, liveIdx, merged, useVideo = true)
    }

    fun selectAutoVideoQuality() {
        val state = _uiState.value
        val current = state.currentTrack ?: return
        if (!state.isVideoModeActive || current.hasDirectVideoContainer) return
        val ctrl = controller ?: return
        val liveIdx = state.queue.indexOfFirst { it.id == current.id }
            .takeIf { it in 0 until ctrl.mediaItemCount }
            ?: state.currentIndex
        if (liveIdx !in 0 until ctrl.mediaItemCount) return

        selectedVideoHeightById.remove(current.id)
        videoRetryCountByTrackId[current.id] = 0
        val autoCandidate = VideoQualityOption.pickDefaultLowestQuality(state.availableVideoQualities)
        if (autoCandidate != null && autoCandidate.streamUrl.isNotBlank()) {
            onVideoQualitySelected?.invoke(current, autoCandidate)
            resolvedVideoUrlById[current.id] = autoCandidate.streamUrl
            val merged = current.copy(videoStreamUrl = autoCandidate.streamUrl)
            updateQueueTrackAt(liveIdx, merged)
            _uiState.value = _uiState.value.copy(
                isLoadingVideo = false,
                activeVideoUri = autoCandidate.streamUrl,
                activeVideoHeightPx = autoCandidate.heightPx,
                activeVideoQualityLabel = autoCandidate.label,
                isAutoVideoQuality = true,
                playbackError = null
            )
            if (ctrl.currentMediaItem?.localConfiguration?.uri?.toString() != autoCandidate.streamUrl) {
                swapActiveMediaItemPreservingPosition(ctrl, liveIdx, merged, useVideo = true)
            }
            return
        }
        _uiState.value = _uiState.value.copy(
            isLoadingVideo = true,
            isAutoVideoQuality = true,
            playbackError = null
        )
        resolveAndSwitchToVideo(
            track = current,
            index = liveIdx,
            forceRefresh = false,
            fallbackToAudioOnFailure = true,
            preferredHeightPx = 0
        )
    }

    private fun loadAvailableVideoQualities(track: Track, forceRefresh: Boolean = false) {
        val qualitiesResolver = streamingVideoQualitiesResolver ?: return
        if (track.hasDirectVideoContainer) return
        videoQualitiesJob?.cancel()
        _uiState.value = _uiState.value.copy(isLoadingVideoQualities = true)
        videoQualitiesJob = scope.launch {
            val result = qualitiesResolver.invoke(track, forceRefresh)
            val latest = _uiState.value
            if (latest.currentTrack?.id != track.id || !latest.isVideoModeActive) {
                return@launch
            }
            val list = result.getOrNull().orEmpty()
            val sorted = VideoQualityOption.dedupeByResolutionLowestFirst(list)
            val matched = sorted.firstOrNull { it.streamUrl == latest.activeVideoUri }
                ?: sorted.firstOrNull { latest.activeVideoHeightPx > 0 && it.heightPx == latest.activeVideoHeightPx }
            _uiState.value = latest.copy(
                availableVideoQualities = sorted,
                isLoadingVideoQualities = false,
                activeVideoHeightPx = matched?.heightPx ?: latest.activeVideoHeightPx,
                activeVideoQualityLabel = matched?.label ?: latest.activeVideoQualityLabel
            )
        }
    }

    private fun resolveAndSwitchToVideo(
        track: Track,
        index: Int,
        forceRefresh: Boolean,
        fallbackToAudioOnFailure: Boolean = false,
        preferredHeightPx: Int = 0,
        silentFallback: Boolean = false
    ) {
        if (isTrackArtTrackOnly(track)) {
            _uiState.value = _uiState.value.copy(
                isVideoModeActive = false,
                isLoadingVideo = false,
                activeVideoUri = null,
                availableVideoQualities = emptyList(),
                isLoadingVideoQualities = false,
                activeVideoHeightPx = 0,
                activeVideoQualityLabel = null,
                isCurrentTrackArtTrackOnly = true,
                playbackError = if (silentFallback) null else "Album cover only — no music video available."
            )
            return
        }
        val hasResolver = streamingVideoByHeightResolver != null || streamingVideoResolver != null
        if (!hasResolver) {
            _uiState.value = _uiState.value.copy(
                isVideoModeActive = false,
                isLoadingVideo = false,
                activeVideoUri = null,
                availableVideoQualities = emptyList(),
                isLoadingVideoQualities = false,
                activeVideoHeightPx = 0,
                activeVideoQualityLabel = null,
                playbackError = if (silentFallback) null else "Video streaming is not available for this track."
            )
            return
        }
        videoResolveJob?.cancel()
        videoResolveJob = scope.launch {
            val result = streamingVideoByHeightResolver?.invoke(track, forceRefresh, preferredHeightPx)
                ?: streamingVideoResolver!!.invoke(track, forceRefresh)
            val latestState = _uiState.value
            if (latestState.currentTrack?.id != track.id || !latestState.isVideoModeActive) {
                return@launch
            }
            val resolved = result.getOrNull()
            val videoUrl = resolved?.videoStreamUrl?.takeIf {
                it.isNotBlank() && !InnerTubeClient.isWatchPageUrl(it)
            }
            val ctrl = controller
            val liveIdx = latestState.queue.indexOfFirst { it.id == track.id }
                .takeIf { it >= 0 } ?: latestState.currentIndex
            if (resolved != null && videoUrl != null && isTrackArtTrackOnly(track)) {
                resolvedVideoUrlById.remove(track.id)
                val normalizedTrack = if (track.codec == AudioCodec.WEBM || track.codec == AudioCodec.OPUS) {
                    val base = track.fileName.substringBeforeLast('.', track.title.take(40)).ifBlank { track.title.take(40) }
                    val opusTrack = track.copy(codec = AudioCodec.OPUS, fileName = "$base.opus", videoStreamUrl = null)
                    updateQueueTrackAt(liveIdx, opusTrack)
                    opusTrack
                } else {
                    track
                }
                _uiState.value = _uiState.value.copy(
                    currentTrack = normalizedTrack,
                    isVideoModeActive = false,
                    isLoadingVideo = false,
                    activeVideoUri = null,
                    availableVideoQualities = emptyList(),
                    isLoadingVideoQualities = false,
                    activeVideoHeightPx = 0,
                    activeVideoQualityLabel = null,
                    isCurrentTrackArtTrackOnly = true,
                    playbackError = if (silentFallback) null else "Album cover only — no music video available."
                )
                return@launch
            }
            if (resolved != null && videoUrl != null && ctrl != null &&
                liveIdx in 0 until ctrl.mediaItemCount &&
                ctrl.currentMediaItemIndex == liveIdx
            ) {
                resolvedVideoUrlById[track.id] = videoUrl
                if (!track.hasDirectVideoContainer && !track.isUnresolvedRemoteUri) {
                    audioTrackBackupById.putIfAbsent(track.id, track)
                }
                val qualityInfo = streamingVideoQualityPeek?.invoke(track)
                val merged = resolved.copy(videoStreamUrl = videoUrl)
                updateQueueTrackAt(liveIdx, merged)
                _uiState.value = _uiState.value.copy(
                    isLoadingVideo = false,
                    activeVideoUri = videoUrl,
                    activeVideoHeightPx = qualityInfo?.first ?: preferredHeightPx,
                    activeVideoQualityLabel = qualityInfo?.second,
                    isCurrentTrackArtTrackOnly = false,
                    playbackError = null
                )
                if (ctrl.currentMediaItem?.localConfiguration?.uri?.toString() != videoUrl) {
                    swapActiveMediaItemPreservingPosition(ctrl, liveIdx, merged, useVideo = true)
                } else if (ctrl.playbackState == Player.STATE_IDLE) {
                    ctrl.prepare()
                    ctrl.play()
                }
                loadAvailableVideoQualities(track, forceRefresh = forceRefresh)
            } else if (resolved != null && videoUrl != null) {
                // Keep resolved URL so setQueueAndPlay picks it up if controller is still binding
                resolvedVideoUrlById[track.id] = videoUrl
                val qualityInfo = streamingVideoQualityPeek?.invoke(track)
                _uiState.value = _uiState.value.copy(
                    isLoadingVideo = false,
                    activeVideoUri = videoUrl,
                    activeVideoHeightPx = qualityInfo?.first ?: preferredHeightPx,
                    activeVideoQualityLabel = qualityInfo?.second,
                    playbackError = null
                )
                loadAvailableVideoQualities(track, forceRefresh = forceRefresh)
            } else {
                val err = result.exceptionOrNull()
                val msg = if (isLikelyOfflineError(err)) {
                    "Video unavailable offline — connect to stream music video."
                } else {
                    err?.message?.takeIf { it.isNotBlank() && !InnerTubeClient.isBotCheckError(it) }
                        ?: "Could not load video — playing audio only."
                }
                if (fallbackToAudioOnFailure) {
                    fallBackVideoToAudio(track, index, ctrl?.currentPosition ?: 0L, if (silentFallback) null else msg)
                } else {
                    _uiState.value = _uiState.value.copy(
                        isVideoModeActive = false,
                        isLoadingVideo = false,
                        activeVideoUri = null,
                        availableVideoQualities = emptyList(),
                        isLoadingVideoQualities = false,
                        activeVideoHeightPx = 0,
                        activeVideoQualityLabel = null,
                        playbackError = if (silentFallback) null else msg
                    )
                }
            }
        }
    }

    private fun fallBackVideoToAudio(
        track: Track,
        index: Int,
        resumePosMs: Long,
        message: String?
    ) {
        videoQualitiesJob?.cancel()
        _uiState.value = _uiState.value.copy(
            isVideoModeActive = false,
            isLoadingVideo = false,
            activeVideoUri = null,
            availableVideoQualities = emptyList(),
            isLoadingVideoQualities = false,
            activeVideoHeightPx = 0,
            activeVideoQualityLabel = null,
            playbackError = message
        )
        val ctrl = controller ?: return
        val backup = audioTrackBackupById[track.id]
        if (backup != null && !backup.isUnresolvedRemoteUri) {
            updateQueueTrackAt(index, backup)
            swapActiveMediaItemPreservingPosition(ctrl, index, backup, useVideo = false, overrideResumePosMs = resumePosMs)
            return
        }
        scope.launch {
            val audioResult = resolveTrackResult(track, false)
            val audioTrack = audioResult.getOrNull() ?: return@launch
            if (_uiState.value.currentTrack?.id != track.id) return@launch
            updateQueueTrackAt(index, audioTrack)
            swapActiveMediaItemPreservingPosition(ctrl, index, audioTrack, useVideo = false, overrideResumePosMs = resumePosMs)
        }
    }

    private fun isLikelyOfflineError(err: Throwable?): Boolean {
        var cur: Throwable? = err
        while (cur != null) {
            if (cur is java.net.UnknownHostException ||
                cur is java.net.ConnectException ||
                cur is java.net.SocketTimeoutException
            ) {
                return true
            }
            cur = cur.cause
        }
        val msg = err?.message.orEmpty().lowercase()
        return msg.contains("unable to resolve host") ||
            msg.contains("failed to connect") ||
            msg.contains("network is unreachable")
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        sleepTimerJob?.cancel()
        sleepFadeMultiplier = 1f
        if (minutes == null || minutes <= 0) {
            _uiState.value = _uiState.value.copy(sleepTimerRemainingMs = null)
            controller?.volume = targetEffectiveVolume()
            return
        }
        val totalMs = minutes * 60_000L
        _uiState.value = _uiState.value.copy(sleepTimerRemainingMs = totalMs)
        sleepTimerJob = scope.launch {
            var remaining = totalMs
            val fadeWindowMs = 30_000L
            while (remaining > 0) {
                delay(1000)
                remaining -= 1000
                val clamped = remaining.coerceAtLeast(0L)
                _uiState.value = _uiState.value.copy(sleepTimerRemainingMs = clamped)
                if (prefs.sleepTimerFadeOutEnabled && clamped <= fadeWindowMs) {
                    sleepFadeMultiplier = (clamped.toFloat() / fadeWindowMs.toFloat()).coerceIn(0f, 1f)
                    if (volumeFadeJob?.isActive != true) {
                        controller?.volume = targetEffectiveVolume()
                    }
                } else if (sleepFadeMultiplier < 1f) {
                    sleepFadeMultiplier = 1f
                    if (volumeFadeJob?.isActive != true) {
                        controller?.volume = targetEffectiveVolume()
                    }
                }
            }
            controller?.pause()
            sleepFadeMultiplier = 1f
            controller?.volume = targetEffectiveVolume()
            _uiState.value = _uiState.value.copy(sleepTimerRemainingMs = null)
        }
    }

    private fun targetEffectiveVolume(): Float {
        val base = audioPipeline.applySafeVolume(_uiState.value.volumePercent, prefs)
        val duck = if (voiceDuckingActive) 0.18f else 1f
        return (base * duck * sleepFadeMultiplier).coerceIn(0f, 1f)
    }

    private fun animateControllerVolume(
        from: Float,
        to: Float,
        durationMs: Long,
        onComplete: (() -> Unit)? = null
    ) {
        volumeFadeJob?.cancel()
        val ctrl = controller ?: run {
            onComplete?.invoke()
            return
        }
        if (durationMs <= 16L) {
            ctrl.volume = to.coerceIn(0f, 1f)
            onComplete?.invoke()
            return
        }
        volumeFadeJob = scope.launch {
            val steps = (durationMs / 20L).toInt().coerceIn(2, 60)
            val stepDelay = (durationMs / steps).coerceAtLeast(10L)
            for (i in 1..steps) {
                val frac = i.toFloat() / steps.toFloat()
                ctrl.volume = (from + (to - from) * frac).coerceIn(0f, 1f)
                delay(stepDelay)
            }
            ctrl.volume = to.coerceIn(0f, 1f)
            onComplete?.invoke()
        }
    }

    private fun applyPlaybackSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.5f, 2.0f)
        val ctrl = controller ?: return
        if (lastSpeedApplied == clamped) return
        lastSpeedApplied = clamped
        ctrl.setPlaybackSpeed(clamped)
    }

    private fun applySkipSilence(enabled: Boolean) {
        val ctrl = controller ?: return
        if (lastSkipSilenceApplied == enabled) return
        lastSkipSilenceApplied = enabled
        val args = Bundle().apply {
            putBoolean(ArtSongPlaybackService.ARG_SKIP_SILENCE_ENABLED, enabled)
        }
        ctrl.sendCustomCommand(
            SessionCommand(ArtSongPlaybackService.CMD_SET_SKIP_SILENCE, Bundle.EMPTY),
            args
        )
    }

    private fun applyDolbyAtmos(enabled: Boolean) {
        val ctrl = controller ?: return
        if (lastDolbyAtmosApplied == enabled) return
        lastDolbyAtmosApplied = enabled
        val args = Bundle().apply {
            putBoolean(ArtSongPlaybackService.ARG_DOLBY_ATMOS_ENABLED, enabled)
        }
        ctrl.sendCustomCommand(
            SessionCommand(ArtSongPlaybackService.CMD_SET_DOLBY_ATMOS, Bundle.EMPTY),
            args
        )
    }

    fun applyPreferredOutputDevice(device: DetectedOutputDevice) {
        pendingPreferredOutputDevice = device
        val ctrl = controller ?: return
        sendPreferredOutputDeviceCommand(ctrl, device)
    }

    private fun sendPreferredOutputDeviceCommand(ctrl: MediaController, device: DetectedOutputDevice) {
        val isBuiltinSpeaker = device.id == "speaker_builtin"
        val args = Bundle().apply {
            putInt(ArtSongPlaybackService.ARG_OUTPUT_DEVICE_ID, device.androidDeviceId ?: -1)
            putBoolean(ArtSongPlaybackService.ARG_OUTPUT_IS_BUILTIN_SPEAKER, isBuiltinSpeaker)
        }
        ctrl.sendCustomCommand(
            SessionCommand(ArtSongPlaybackService.CMD_SET_PREFERRED_OUTPUT_DEVICE, Bundle.EMPTY),
            args
        )
    }

    private fun triggerAutoplay() {
        scope.launch {
            val all = librarySnapshot.value
            val currentIds = _uiState.value.queue.map { it.id }.toSet()
            val excludedSessionIds = if (prefs.dontRepeatSongsInSession) sessionPlayedOrSuggestedIds else emptySet()
            val candidates = all.filter { it.id !in currentIds && it.id !in excludedSessionIds }
                .ifEmpty { if (prefs.dontRepeatSongsInSession) emptyList() else all.filter { it.id !in currentIds } }
            if (candidates.isEmpty()) return@launch

            if (prefs.continueToNextAlbum) {
                val currentAlbum = _uiState.value.currentTrack?.album.orEmpty()
                val nextAlbumTrack = candidates
                    .filter { it.album.isNotBlank() && !it.album.equals(currentAlbum, ignoreCase = true) }
                    .minByOrNull { it.album.lowercase() + "_" + it.trackNumber.toString().padStart(3, '0') }
                if (nextAlbumTrack != null) {
                    val albumTracks = all
                        .filter { it.album.equals(nextAlbumTrack.album, ignoreCase = true) }
                        .sortedBy { it.trackNumber }
                    val startTrack = albumTracks.firstOrNull() ?: nextAlbumTrack
                    sessionPlayedOrSuggestedIds.add(startTrack.id)
                    enqueueLater(startTrack)
                    controller?.seekToNextMediaItem()
                    controller?.play()
                    return@launch
                }
            }

            val nextTrack = when (prefs.autoplayMode) {
                AutoplayMode.FAMILIAR -> candidates.maxByOrNull { it.playCount - it.skipCount + (if (it.isLiked) 5 else 0) }
                AutoplayMode.DISCOVERY -> candidates.minByOrNull { it.playCount }
                AutoplayMode.OFF -> null
            } ?: return@launch

            sessionPlayedOrSuggestedIds.add(nextTrack.id)
            enqueueLater(nextTrack)
            controller?.seekToNextMediaItem()
            controller?.play()
        }
    }

    private suspend fun updateTasteMemory(track: Track, skipped: Boolean) {
        val profileName = prefs.activeProfileName
        val existing = tasteMemoryDao.getMemory(profileName) ?: TasteMemory(profileName = profileName)
        val artists = existing.preferredArtistsCsv.split(",").filter { it.isNotBlank() }.toMutableSet()
        val genres = existing.preferredGenresCsv.split(",").filter { it.isNotBlank() }.toMutableSet()
        if (!skipped) {
            artists.add(track.artist)
            genres.add(track.genre)
        }
        tasteMemoryDao.upsertMemory(
            existing.copy(
                preferredArtistsCsv = artists.take(30).joinToString(","),
                preferredGenresCsv = genres.take(15).joinToString(","),
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    // Listen Together / Party Mode (local manual queue sharing + recovery)
    fun startPartySession(hostName: String = prefs.activeProfileName) {
        val code = "ART-" + (1000..9999).random()
        _partyState.value = PartySessionState(
            roomCode = code,
            hostName = hostName,
            isHost = true,
            isActive = true,
            connectedPeers = listOf("$hostName (Host)"),
            statusNote = "Party active • Share code $code or export queue link"
        )
        logger.log("Party", "Started Listen Together session $code")
    }

    fun joinPartySession(code: String, peerName: String) {
        val clean = code.trim().uppercase()
        if (clean.length < 4) {
            _partyState.value = _partyState.value.copy(lastError = "Enter a valid party room code")
            return
        }
        _partyState.value = PartySessionState(
            roomCode = clean,
            hostName = "Remote Host",
            isHost = false,
            isActive = true,
            connectedPeers = listOf("Remote Host", peerName.ifBlank { "Guest" }),
            statusNote = "Synced to room $clean • Clean queue mode enabled"
        )
        logger.log("Party", "Joined Listen Together room $clean")
    }

    fun leavePartySession() {
        _partyState.value = PartySessionState()
    }

    fun exportPartyQueueText(): String {
        val queue = _uiState.value.queue
        val code = _partyState.value.roomCode.ifBlank { "LOCAL" }
        return buildString {
            appendLine("artSie Listen Together [$code]")
            queue.forEachIndexed { i, t ->
                appendLine("${i + 1}. ${t.title} — ${t.artist} [${t.formatBadge}]")
            }
        }
    }

    private fun startPositionTicker() {
        positionTickerJob?.cancel()
        positionTickerJob = scope.launch {
            while (true) {
                val ctrl = controller
                if (ctrl != null) {
                    val pos = ctrl.currentPosition.coerceAtLeast(0L)
                    if (pos != _positionMs.value) {
                        _positionMs.value = pos
                    }
                    val dur = ctrl.duration
                    if (dur > 0 && dur != _uiState.value.durationMs) {
                        _uiState.value = _uiState.value.copy(durationMs = dur)
                    }
                    // Smooth crossfade-out near end of track when enabled
                    val cfMs = prefs.crossfadeSeconds * 1000L
                    if (cfMs > 0L &&
                        dur > cfMs + 3000L &&
                        ctrl.isPlaying &&
                        ctrl.hasNextMediaItem() &&
                        volumeFadeJob?.isActive != true
                    ) {
                        val remainingMs = (dur - pos).coerceAtLeast(0L)
                        if (remainingMs <= cfMs) {
                            val cfFactor = (remainingMs.toFloat() / cfMs.toFloat()).coerceIn(0.08f, 1f)
                            ctrl.volume = (targetEffectiveVolume() * cfFactor).coerceIn(0f, 1f)
                        } else if (sleepFadeMultiplier >= 0.999f) {
                            ctrl.volume = targetEffectiveVolume()
                        }
                    }
                }
                delay(if (controller?.isPlaying == true) 33L else 200L)
            }
        }
    }

    private fun registerCallStateWatcher() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                val tm = context.getSystemService(Context.TELEPHONY_SERVICE) as TelephonyManager
                tm.registerTelephonyCallback(
                    ContextCompat.getMainExecutor(context),
                    object : TelephonyCallback(), TelephonyCallback.CallStateListener {
                        override fun onCallStateChanged(state: Int) {
                            if (prefs.pauseOnPhoneCall && state != TelephonyManager.CALL_STATE_IDLE) {
                                if (controller?.isPlaying == true) {
                                    controller?.pause()
                                    logger.log("Playback", "Paused playback due to incoming/active phone call")
                                }
                            }
                        }
                    }
                )
            }
        }
    }

    private fun isTransientNetworkPlaybackError(error: PlaybackException): Boolean {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
            PlaybackException.ERROR_CODE_TIMEOUT -> true
            else -> false
        }
    }

    companion object {
        private const val MAX_STREAM_FAILOVER_ATTEMPTS = 4
        private const val MAX_QUEUE_HISTORY = 25
    }
}
