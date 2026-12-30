package com.example.ui.screens

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.content.pm.ActivityInfo
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.view.LayoutInflater
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Nightlight
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.media3.ui.PlayerView
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Precision
import com.example.R
import com.example.data.model.AudioPipelineState
import com.example.data.model.LyricsAnimationStyle
import com.example.data.model.LyricsDocument
import com.example.data.model.NowPlayingSkin
import com.example.data.model.SourceType
import com.example.data.model.SpeakerDesign
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.model.VideoQualityOption
import com.example.data.model.VinylFinish
import com.example.data.repository.OnlineArtworkResolver
import com.example.data.repository.OnlineCoverArtResult
import com.example.playback.PlaybackUiState
import com.example.playback.RepeatModeState
import com.example.ui.components.ArtworkCutShape
import com.example.ui.components.ArtworkImage
import com.example.ui.components.ArtworkVisualSlot
import com.example.ui.components.CoverSlideState
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LocalAnimatedVisibilityScope
import com.example.ui.components.QualityBadgePill
import com.example.ui.components.SlidingCoverArtwork
import com.example.ui.components.TagEditorDialog
import com.example.ui.components.TwoLineKaraokeLyricsView
import com.example.ui.components.bottomSmoothFadeMask
import com.example.ui.components.computeCoverSlideDragOffset
import com.example.ui.components.executeDeleteFromMobile
import com.example.ui.components.formatDuration
import com.example.ui.components.isTrackDeletableFromMobile
import com.example.ui.components.sharedArtworkBounds
import com.example.ui.theme.AmbientPalette
import com.example.ui.theme.computeAmbientForegroundTint
import com.example.ui.theme.rememberAmbientPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun NowPlayingScreen(
    playbackState: PlaybackUiState,
    positionFlow: StateFlow<Long>? = null,
    pipelineState: AudioPipelineState,
    prefs: UserPreferences,
    lyricsDoc: LyricsDocument?,
    canUndoSync: Boolean,
    mediaController: MediaController?,
    sharedKey: String? = null,
    onBack: () -> Unit,
    onSelectSkin: (NowPlayingSkin) -> Unit,
    onSelectVinylFinish: (VinylFinish) -> Unit,
    onSelectSpeakerDesign: (SpeakerDesign) -> Unit = {},
    onToggleSpinCoverArt: (Boolean) -> Unit = {},
    onToggleVinylCoverDynamicBlur: (Boolean) -> Unit = {},
    onToggleVinylFullDisc: (Boolean) -> Unit = {},
    onSelectQueueTrack: (Track) -> Unit = {},
    onPrewarmVisibleTracks: (List<Track>) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSwipePrevious: () -> Unit = onPrevious,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onSetVolumePercent: (Int) -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onToggleVideoMode: () -> Unit,
    onSelectVideoQuality: (VideoQualityOption) -> Unit = {},
    onOpenPipelineInspector: () -> Unit,
    onOpenAudioOutput: () -> Unit = onOpenPipelineInspector,
    onOpenVoiceCommand: (() -> Unit)? = null,
    onUpdatePosterLyricsOptions: (fontSizeSp: Float, position: com.example.data.model.PosterLyricsPosition, lineCount: Int) -> Unit = { _, _, _ -> },
    onToggleRomanize: (Boolean) -> Unit,
    onSelectLyricsStyle: (LyricsAnimationStyle) -> Unit,
    onAdjustLyricsOffset: (Long) -> Unit,
    onResetLyricsOffset: () -> Unit = {},
    onAutoSyncLyrics: () -> Unit,
    onUndoLyricsSync: () -> Unit,
    onSaveCustomLyrics: (String) -> Unit = {},
    onRemoveOnlineLyrics: () -> Unit = {},
    onRestoreOnlineLyrics: () -> Unit = {},
    onTapSyncLine: (Int) -> Unit = {},
    onSaveEditedTags: (Track, String, String, String, String, Int, String, Int) -> Unit = { _, _, _, _, _, _, _, _ -> },
    onLoadEditableLyrics: suspend (Track) -> String = { "" },
    onFormatLrcForExport: (String, Long) -> String = { raw, _ -> raw },
    onSaveTrackLyrics: (Track, String) -> Unit = { _, _ -> },
    onRemoveOnlineLyricsForTrack: ((Track) -> Unit)? = null,
    onSearchCoverArt: suspend (String) -> Result<List<OnlineCoverArtResult>> = { Result.success(emptyList()) },
    onApplyCoverArt: (Track, OnlineCoverArtResult, (Boolean, String) -> Unit) -> Unit = { _, _, cb -> cb(false, "Unavailable") },
    onRemoveFromLibrary: (Track) -> Unit = {},
    onFinalizeDeleteFromMobile: (Track) -> Unit = {},
    sheetOffsetPx: Float = 0f,
    sheetAlpha: Float = 1f,
    sheetCornerRadiusDp: Float = 0f,
    sheetOffsetPxProvider: (() -> Float)? = null,
    sheetAlphaProvider: (() -> Float)? = null,
    sheetCornerRadiusDpProvider: (() -> Float)? = null,
    expectedSlotConfigKey: String = "",
    onTargetArtworkSlotMeasured: (ArtworkVisualSlot) -> Unit = {},
    targetArtworkAlphaProvider: (() -> Float)? = null,
    onCollapseDragStart: () -> Unit = {},
    onCollapseDragDelta: (Float) -> Unit = {},
    onCollapseDragEnd: (Float) -> Unit = { _ -> },
    modifier: Modifier = Modifier
) {
    val track = playbackState.currentTrack ?: return
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var showLyricsDialog by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showLayoutPicker by remember { mutableStateOf(false) }
    var showVinylAppearance by remember { mutableStateOf(false) }
    var showSpeakerAppearance by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showEditTagDialog by remember { mutableStateOf(false) }
    var showCoverArtSearch by remember { mutableStateOf(false) }
    var showRemoveLibraryConfirm by remember { mutableStateOf(false) }
    var pendingDeleteMobileTrack by remember { mutableStateOf<Track?>(null) }
    var pendingSystemDeleteTrack by remember { mutableStateOf<Track?>(null) }
    var swipeDirection by remember { mutableStateOf(1) } // 1 = next (left swipe), -1 = prev (right swipe)

    val deleteIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { res ->
        val target = pendingSystemDeleteTrack
        pendingSystemDeleteTrack = null
        if (target != null && res.resultCode == Activity.RESULT_OK) {
            onFinalizeDeleteFromMobile(target)
        }
    }

    val queue = playbackState.queue
    val currentIndex = playbackState.currentIndex
    val prevTrack = remember(queue, currentIndex, playbackState.repeatMode) {
        queue.getOrNull(currentIndex - 1)
            ?: if (playbackState.repeatMode == RepeatModeState.ALL && queue.size > 1) queue.lastOrNull() else null
    }
    val nextTrack = remember(queue, currentIndex, playbackState.repeatMode) {
        queue.getOrNull(currentIndex + 1)
            ?: if (playbackState.repeatMode == RepeatModeState.ALL && queue.size > 1) queue.firstOrNull() else null
    }
    val vinylSwipeState = remember { VinylSwipeState() }
    val vinylSnapBackAnim = remember { Animatable(0f) }
    val coverSlideState = remember { CoverSlideState() }
    val coverSnapBackAnim = remember { Animatable(0f) }

    // Pre-fetch HD previous, current, and next track artwork to keep covers razor-sharp on swipe
    LaunchedEffect(track.id, playbackState.currentIndex, playbackState.queue) {
        val q = playbackState.queue
        val idx = playbackState.currentIndex
        listOfNotNull(
            q.getOrNull(idx - 1)?.artworkUri,
            track.artworkUri,
            q.getOrNull(idx + 1)?.artworkUri,
            q.getOrNull(idx + 2)?.artworkUri
        ).mapNotNull { raw ->
            OnlineArtworkResolver.upgradeArtworkUrlForHd(raw) ?: raw
        }.distinct().forEach { hdUri ->
            context.imageLoader.enqueue(
                ImageRequest.Builder(context)
                    .data(hdUri)
                    .size(1440, 1440)
                    .precision(Precision.INEXACT)
                    .build()
            )
        }
    }

    // Jump-free shared seek state across Default, Vinyl, and Poster scrubbers
    val seekState = rememberSmoothSeekState(
        trackId = track.id,
        positionMs = playbackState.positionMs,
        positionFlow = positionFlow,
        durationMs = playbackState.durationMs,
        onSeekTo = onSeekTo
    )

    // Dynamic ambient palette extracted from current album art
    val extracted = rememberAmbientPalette(track)
    val colorDurationMs = if (prefs.reduceAnimation) 0 else 720

    val useDynamicCoverColor = prefs.dynamicCoverColorBgEnabled && !prefs.disableBlendEffects
    val animDominant by animateColorAsState(
        targetValue = if (!useDynamicCoverColor) Color(0xFF121316) else extracted.dominant,
        animationSpec = tween(colorDurationMs),
        label = "ambient_dominant"
    )
    val animVibrant by animateColorAsState(
        targetValue = if (prefs.disableBlendEffects) MaterialTheme.colorScheme.primary else extracted.vibrant,
        animationSpec = tween(colorDurationMs),
        label = "ambient_vibrant"
    )
    val animDeepMuted by animateColorAsState(
        targetValue = if (!useDynamicCoverColor) Color(0xFF0A0B0D) else extracted.deepMuted,
        animationSpec = tween(colorDurationMs),
        label = "ambient_muted"
    )
    val animSecondary by animateColorAsState(
        targetValue = if (!useDynamicCoverColor) Color(0xFF101114) else extracted.secondary,
        animationSpec = tween(colorDurationMs),
        label = "ambient_secondary"
    )
    val animTertiary by animateColorAsState(
        targetValue = if (!useDynamicCoverColor) Color(0xFF14161A) else extracted.tertiary,
        animationSpec = tween(colorDurationMs),
        label = "ambient_tertiary"
    )
    val animGlow by animateColorAsState(
        targetValue = if (prefs.disableBlendEffects) MaterialTheme.colorScheme.secondary else extracted.glow,
        animationSpec = tween(colorDurationMs),
        label = "ambient_glow"
    )
    val animForegroundTint by animateColorAsState(
        targetValue = computeAmbientForegroundTint(extracted, !useDynamicCoverColor),
        animationSpec = tween(colorDurationMs),
        label = "ambient_foreground_tint"
    )
    val animatedPalette = AmbientPalette(
        dominant = animDominant,
        vibrant = animVibrant,
        deepMuted = animDeepMuted,
        glow = animGlow,
        secondary = animSecondary,
        tertiary = animTertiary
    )

    val visScope = LocalAnimatedVisibilityScope.current
    val backdropEnterExit = if (visScope != null && !prefs.reduceAnimation) {
        with(visScope) {
            Modifier.animateEnterExit(
                enter = fadeIn(tween(400)),
                exit = fadeOut(tween(240))
            )
        }
    } else Modifier

    val headerEnterExit = if (visScope != null && !prefs.reduceAnimation) {
        with(visScope) {
            Modifier.animateEnterExit(
                enter = fadeIn(tween(340, delayMillis = 60)) + slideInVertically(
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
                ) { -it / 4 },
                exit = fadeOut(tween(180)) + slideOutVertically { -it / 4 }
            )
        }
    } else Modifier

    val controlsEnterExit = if (visScope != null && !prefs.reduceAnimation) {
        with(visScope) {
            Modifier.animateEnterExit(
                enter = fadeIn(tween(380, delayMillis = 100)) + slideInVertically(
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                ) { it / 4 },
                exit = fadeOut(tween(180)) + slideOutVertically { it / 4 }
            )
        }
    } else Modifier

    // Gesture states: vertical swipe down follows finger to collapse, horizontal swipe skips next/prev
    val currentSkinState by rememberUpdatedState(prefs.nowPlayingSkin)
    val currentReduceAnimation by rememberUpdatedState(prefs.reduceAnimation)
    val currentTrackState by rememberUpdatedState(track)
    val currentPrevTrack by rememberUpdatedState(prevTrack)
    val currentNextTrack by rememberUpdatedState(nextTrack)
    val currentOnNext by rememberUpdatedState(onNext)
    val currentOnPrevious by rememberUpdatedState(onPrevious)
    val currentOnSwipePrevious by rememberUpdatedState(onSwipePrevious)
    val currentOnCollapseDragStart by rememberUpdatedState(onCollapseDragStart)
    val currentOnCollapseDragDelta by rememberUpdatedState(onCollapseDragDelta)
    val currentOnCollapseDragEnd by rememberUpdatedState(onCollapseDragEnd)
    val currentSheetOffsetPxProvider by rememberUpdatedState(sheetOffsetPxProvider)
    val currentSheetOffsetPx by rememberUpdatedState(sheetOffsetPx)

    val playingFromText = remember(track) {
        when {
            track.isOpenMusicTrack -> "Playing from ${track.onlineSourceDisplayName ?: "Open Audio"}"
            track.isYouTubeMusicTrack -> "Playing from Y Music"
            else -> {
                val folder = track.folderPath.substringAfterLast('/').takeIf { it.isNotBlank() }
                if (folder != null) "Playing from $folder" else "Playing from ${track.album}"
            }
        }
    }

    val shareCurrentTrack: () -> Unit = {
        val shareText = if (track.videoStreamUrl != null) {
            "${track.title} — ${track.artist}\n${track.videoStreamUrl}"
        } else {
            "Listening to ${track.title} by ${track.artist} [${track.formatBadge}] on artSie"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, track.title)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        context.startActivity(Intent.createChooser(intent, "Share Track"))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            // Stationary gesture surface so visual translationY never causes pointer coordinate jitter
            // Unified directional gesture lock: swipe left (next) / right (prev) / down (collapse)
            .pointerInput(Unit) {
                val touchSlop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val velocityTracker = VelocityTracker()
                    velocityTracker.addPosition(down.uptimeMillis, down.position)
                    var totalDx = 0f
                    var totalDy = 0f
                    var rawVinylDragPx = 0f
                    var rawCoverDragPx = 0f
                    var axisLocked = 0 // 0 = undecided, 1 = horizontal track skip, 2 = vertical collapse
                    var collapseSettled = false
                    var vinylDragSettled = false
                    var coverDragSettled = false
                    val isVinylSkin = currentSkinState == NowPlayingSkin.VINYL
                    scope.launch {
                        vinylSnapBackAnim.stop()
                        coverSnapBackAnim.stop()
                    }
                    if (isVinylSkin && abs(vinylSwipeState.dragOffsetPx) > 0.5f) {
                        rawVinylDragPx = vinylSwipeState.dragOffsetPx
                    } else if (!isVinylSkin && abs(coverSlideState.dragOffsetPx) > 0.5f) {
                        rawCoverDragPx = coverSlideState.dragOffsetPx
                    }

                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (axisLocked == 1) {
                                    val targetNext = currentNextTrack
                                    val targetPrev = currentPrevTrack
                                    if (isVinylSkin) {
                                        vinylDragSettled = true
                                        val vx = runCatching { velocityTracker.calculateVelocity().x }.getOrDefault(0f)
                                        val currentOffset = vinylSwipeState.dragOffsetPx
                                        val thresholdPx = size.width * 0.16f
                                        val slideSpanPx = if (vinylSwipeState.activeSlideSpanPx > 1f) {
                                            vinylSwipeState.activeSlideSpanPx
                                        } else {
                                            maxOf(size.width * 1.48f, size.height * 0.85f, 1f)
                                        }
                                        val wantsNext = (currentOffset < -thresholdPx || vx < -460f) && targetNext != null
                                        val wantsPrev = (currentOffset > thresholdPx || vx > 460f) && targetPrev != null

                                        vinylSwipeState.isDragging = false
                                        vinylSwipeState.dragVelocityPxPerSec = 0f

                                        if (wantsNext) {
                                            swipeDirection = 1
                                            vinylSwipeState.triggerTrackTransition(
                                                direction = 1,
                                                fromFraction = (abs(currentOffset) / slideSpanPx).coerceIn(0f, 0.94f),
                                                velocityFracPerSec = (abs(vx) / slideSpanPx).coerceIn(0f, 7.5f),
                                                targetTrack = targetNext
                                            )
                                            currentOnNext()
                                        } else if (wantsPrev) {
                                            swipeDirection = -1
                                            vinylSwipeState.triggerTrackTransition(
                                                direction = -1,
                                                fromFraction = (abs(currentOffset) / slideSpanPx).coerceIn(0f, 0.94f),
                                                velocityFracPerSec = (abs(vx) / slideSpanPx).coerceIn(0f, 7.5f),
                                                targetTrack = targetPrev
                                            )
                                            currentOnSwipePrevious()
                                        } else {
                                            scope.launch {
                                                vinylSnapBackAnim.snapTo(currentOffset)
                                                vinylSnapBackAnim.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec = spring(dampingRatio = 0.90f, stiffness = 320f),
                                                    initialVelocity = vx * 0.45f
                                                ) {
                                                    vinylSwipeState.dragOffsetPx = value
                                                }
                                                vinylSwipeState.dragOffsetPx = 0f
                                            }
                                        }
                                    } else {
                                        coverDragSettled = true
                                        val vx = runCatching { velocityTracker.calculateVelocity().x }.getOrDefault(0f)
                                        val currentOffset = coverSlideState.dragOffsetPx
                                        val spanWidth = coverSlideState.containerWidthPx
                                            .takeIf { it > 1f }
                                            ?: size.width.toFloat().coerceAtLeast(1f)
                                        val thresholdPx = spanWidth * 0.18f
                                        val wantsNext = (currentOffset < -thresholdPx || vx < -460f) && targetNext != null
                                        val wantsPrev = (currentOffset > thresholdPx || vx > 460f) && targetPrev != null

                                        if (wantsNext && targetNext != null) {
                                            swipeDirection = 1
                                            if (!currentReduceAnimation) {
                                                coverSlideState.triggerTransition(
                                                    direction = 1,
                                                    outgoingTrack = currentTrackState,
                                                    incomingTrack = targetNext,
                                                    fromFraction = (abs(currentOffset) / spanWidth).coerceIn(0f, 0.94f),
                                                    velocityFracPerSec = (abs(vx) / spanWidth).coerceIn(0f, 7.5f)
                                                )
                                            } else {
                                                coverSlideState.reset()
                                            }
                                            currentOnNext()
                                        } else if (wantsPrev && targetPrev != null) {
                                            swipeDirection = -1
                                            if (!currentReduceAnimation) {
                                                coverSlideState.triggerTransition(
                                                    direction = -1,
                                                    outgoingTrack = currentTrackState,
                                                    incomingTrack = targetPrev,
                                                    fromFraction = (abs(currentOffset) / spanWidth).coerceIn(0f, 0.94f),
                                                    velocityFracPerSec = (abs(vx) / spanWidth).coerceIn(0f, 7.5f)
                                                )
                                            } else {
                                                coverSlideState.reset()
                                            }
                                            currentOnSwipePrevious()
                                        } else {
                                            coverSlideState.isDragging = false
                                            scope.launch {
                                                coverSnapBackAnim.snapTo(currentOffset)
                                                coverSnapBackAnim.animateTo(
                                                    targetValue = 0f,
                                                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 340f),
                                                    initialVelocity = vx * 0.45f
                                                ) {
                                                    coverSlideState.dragOffsetPx = value
                                                }
                                                coverSlideState.dragOffsetPx = 0f
                                            }
                                        }
                                    }
                                } else if (axisLocked == 2) {
                                    collapseSettled = true
                                    val vy = runCatching { velocityTracker.calculateVelocity().y }.getOrDefault(0f)
                                    currentOnCollapseDragEnd(vy)
                                } else if (isVinylSkin && (vinylSwipeState.isDragging || abs(vinylSwipeState.dragOffsetPx) > 0.5f)) {
                                    vinylDragSettled = true
                                    vinylSwipeState.isDragging = false
                                    vinylSwipeState.dragVelocityPxPerSec = 0f
                                    val remaining = vinylSwipeState.dragOffsetPx
                                    scope.launch {
                                        vinylSnapBackAnim.snapTo(remaining)
                                        vinylSnapBackAnim.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.90f, stiffness = 320f)
                                        ) {
                                            vinylSwipeState.dragOffsetPx = value
                                        }
                                        vinylSwipeState.dragOffsetPx = 0f
                                    }
                                } else if (!isVinylSkin && (coverSlideState.isDragging || abs(coverSlideState.dragOffsetPx) > 0.5f)) {
                                    coverDragSettled = true
                                    coverSlideState.isDragging = false
                                    val remaining = coverSlideState.dragOffsetPx
                                    scope.launch {
                                        coverSnapBackAnim.snapTo(remaining)
                                        coverSnapBackAnim.animateTo(
                                            targetValue = 0f,
                                            animationSpec = spring(dampingRatio = 0.88f, stiffness = 340f)
                                        ) {
                                            coverSlideState.dragOffsetPx = value
                                        }
                                        coverSlideState.dragOffsetPx = 0f
                                    }
                                }
                                break
                            }

                            if (change.isConsumed) break
                            velocityTracker.addPosition(change.uptimeMillis, change.position)
                            val delta = change.positionChange()
                            if (delta == Offset.Zero) continue

                            totalDx += delta.x
                            totalDy += delta.y

                            var justLockedVertical = false
                            if (axisLocked == 0) {
                                val ax = abs(totalDx)
                                val ay = abs(totalDy)
                                val offsetNow = currentSheetOffsetPxProvider?.invoke() ?: currentSheetOffsetPx
                                val wantsVertical = (totalDy > touchSlop || (offsetNow > 1f && totalDy < -touchSlop)) && ay > ax * 1.15f
                                if (ax > touchSlop && ax > ay * 1.15f) {
                                    axisLocked = 1
                                    if (isVinylSkin) {
                                        vinylSwipeState.isDragging = true
                                    } else {
                                        if (coverSlideState.isAnimatingTransition) {
                                            coverSlideState.reset()
                                            rawCoverDragPx = 0f
                                        }
                                        coverSlideState.isDragging = true
                                    }
                                } else if (wantsVertical) {
                                    axisLocked = 2
                                    justLockedVertical = true
                                    currentOnCollapseDragStart()
                                }
                            }

                            if (axisLocked == 1) {
                                change.consume()
                                if (isVinylSkin) {
                                    rawVinylDragPx += delta.x
                                    val hasTargetInDir = if (rawVinylDragPx < 0f) currentNextTrack != null else currentPrevTrack != null
                                    val damped = computeVinylBoundaryDragOffset(
                                        rawDragPx = rawVinylDragPx,
                                        viewportWidthPx = size.width.toFloat(),
                                        hasTarget = hasTargetInDir
                                    )
                                    vinylSwipeState.isDragging = true
                                    vinylSwipeState.dragOffsetPx = damped
                                    vinylSwipeState.dragVelocityPxPerSec =
                                        runCatching { velocityTracker.calculateVelocity().x }.getOrDefault(0f)
                                } else {
                                    rawCoverDragPx += delta.x
                                    val hasTargetInDir = if (rawCoverDragPx < 0f) currentNextTrack != null else currentPrevTrack != null
                                    val spanWidth = coverSlideState.containerWidthPx
                                        .takeIf { it > 1f }
                                        ?: size.width.toFloat().coerceAtLeast(1f)
                                    coverSlideState.isDragging = true
                                    coverSlideState.dragOffsetPx = computeCoverSlideDragOffset(
                                        rawDragPx = rawCoverDragPx,
                                        containerWidthPx = spanWidth,
                                        hasTarget = hasTargetInDir
                                    )
                                }
                            } else if (axisLocked == 2) {
                                change.consume()
                                val stepY = if (justLockedVertical) {
                                    if (totalDy > 0f) totalDy - touchSlop else totalDy + touchSlop
                                } else {
                                    delta.y
                                }
                                if (stepY != 0f) currentOnCollapseDragDelta(stepY)
                            }
                        }
                    } finally {
                        if (axisLocked == 2 && !collapseSettled) {
                            currentOnCollapseDragEnd(0f)
                        }
                        if (isVinylSkin && !vinylDragSettled && (vinylSwipeState.isDragging || abs(vinylSwipeState.dragOffsetPx) > 0.5f)) {
                            vinylSwipeState.isDragging = false
                            vinylSwipeState.dragVelocityPxPerSec = 0f
                            val remaining = vinylSwipeState.dragOffsetPx
                            if (abs(remaining) > 0.5f) {
                                scope.launch {
                                    vinylSnapBackAnim.snapTo(remaining)
                                    vinylSnapBackAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(dampingRatio = 0.90f, stiffness = 320f)
                                    ) {
                                        vinylSwipeState.dragOffsetPx = value
                                    }
                                    vinylSwipeState.dragOffsetPx = 0f
                                }
                            } else {
                                vinylSwipeState.dragOffsetPx = 0f
                            }
                        }
                        if (!isVinylSkin && axisLocked == 1 && !coverDragSettled && !coverSlideState.isAnimatingTransition) {
                            coverSlideState.isDragging = false
                            val remaining = coverSlideState.dragOffsetPx
                            if (abs(remaining) > 0.5f) {
                                scope.launch {
                                    coverSnapBackAnim.snapTo(remaining)
                                    coverSnapBackAnim.animateTo(
                                        targetValue = 0f,
                                        animationSpec = spring(dampingRatio = 0.88f, stiffness = 340f)
                                    ) {
                                        coverSlideState.dragOffsetPx = value
                                    }
                                    coverSlideState.dragOffsetPx = 0f
                                }
                            }
                        }
                    }
                }
            }
            .testTag("now_playing_screen")
    ) {
        val useBgBlurLayer = prefs.nowPlayingBgBlurEnabled && !prefs.disableBlendEffects
        val bgBlurDp = prefs.nowPlayingBgBlurDp.coerceIn(0f, 36f)
        val cornerShapeCache = remember { arrayOf<Pair<Int, RoundedCornerShape>?>(null) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val offsetNow = sheetOffsetPxProvider?.invoke() ?: sheetOffsetPx
                    val alphaNow = sheetAlphaProvider?.invoke() ?: sheetAlpha
                    val cornerNow = sheetCornerRadiusDpProvider?.invoke() ?: sheetCornerRadiusDp
                    translationY = offsetNow
                    alpha = alphaNow
                    val cornerKey = cornerNow.roundToInt()
                    shape = if (cornerNow > 0.5f) {
                        val cached = cornerShapeCache[0]
                        if (cached != null && cached.first == cornerKey) {
                            cached.second
                        } else {
                            RoundedCornerShape(topStart = cornerKey.dp, topEnd = cornerKey.dp).also {
                                cornerShapeCache[0] = cornerKey to it
                            }
                        }
                    } else {
                        RectangleShape
                    }
                    clip = cornerNow > 0.5f
                    shadowElevation = if (offsetNow > 1f) 18.dp.toPx() else 0f
                }
                .background(
                    if (useDynamicCoverColor) {
                        lerp(animDeepMuted, animDominant, 0.42f)
                    } else {
                        Color(0xFF0A0B0D)
                    }
                )
        ) {
        val isAnyModalOpen = showVinylAppearance ||
            showSpeakerAppearance ||
            showSleepTimerDialog ||
            showEditTagDialog ||
            showCoverArtSearch ||
            showRemoveLibraryConfirm ||
            pendingDeleteMobileTrack != null
        val modalBackdropBlurDp by animateDpAsState(
            targetValue = if (isAnyModalOpen && !prefs.reduceDynamicBlur) 18.dp else 0.dp,
            animationSpec = tween(if (prefs.reduceAnimation) 0 else 200),
            label = "now_playing_modal_blur"
        )
        val modalScrimAlpha by animateFloatAsState(
            targetValue = if (isAnyModalOpen) 0.30f else 0f,
            animationSpec = tween(if (prefs.reduceAnimation) 0 else 220),
            label = "now_playing_modal_scrim"
        )
        val nowPlayingBackdropLayer = rememberGraphicsLayer()
        val shouldCaptureNowPlayingBackdrop =
            prefs.liquidGlassEnabled &&
                (showMoreMenu || showQueueSheet || showLyricsDialog || showLayoutPicker) &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        var sheetInnerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (modalBackdropBlurDp > 0.5.dp && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Modifier.blur(modalBackdropBlurDp)
                    } else {
                        Modifier
                    }
                )
                .onGloballyPositioned { coords ->
                    sheetInnerCoords = coords
                }
                .drawWithContent {
                    if (shouldCaptureNowPlayingBackdrop &&
                        !nowPlayingBackdropLayer.isReleased &&
                        size.width >= 1f &&
                        size.height >= 1f
                    ) {
                        nowPlayingBackdropLayer.record {
                            this@drawWithContent.drawContent()
                        }
                        drawLayer(nowPlayingBackdropLayer)
                    } else {
                        drawContent()
                    }
                }
        ) {
        // Dynamic cover-art color & adjustable blur background shared across Default, Vinyl, and Poster
        if (useDynamicCoverColor || useBgBlurLayer) {
            val dynamicBlurEnabled = useBgBlurLayer && !prefs.reduceDynamicBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            val animateAmbientDrift = (dynamicBlurEnabled || useDynamicCoverColor) &&
                !prefs.reduceAnimation &&
                playbackState.isPlaying &&
                !playbackState.isVideoModeActive &&
                !isAnyModalOpen &&
                !shouldCaptureNowPlayingBackdrop
            val ambientPhaseState = if (animateAmbientDrift) {
                val infinite = rememberInfiniteTransition(label = "now_playing_ambient_drift")
                infinite.animateFloat(
                    initialValue = 0f,
                    targetValue = (2.0 * PI).toFloat(),
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 24_000, easing = LinearEasing),
                        repeatMode = RepeatMode.Restart
                    ),
                    label = "now_playing_ambient_phase"
                )
            } else {
                null
            }

            val ambientArtKey = remember(track.id, track.artworkUri) { track }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RectangleShape)
                    .then(backdropEnterExit)
            ) {
                if (useBgBlurLayer) {
                    Crossfade(
                        targetState = ambientArtKey,
                        animationSpec = tween(if (prefs.reduceAnimation) 0 else 650),
                        label = "ambient_art_crossfade"
                    ) { artTrack ->
                        if (dynamicBlurEnabled) {
                            val blurScaleBoost = (bgBlurDp / 36f).coerceIn(0f, 1f)
                            val baseScale = 1.04f + 0.24f * blurScaleBoost
                            Box(modifier = Modifier.fillMaxSize()) {
                                // Blur sits INSIDE the drifting graphicsLayer so HWUI caches the blurred texture ONCE per track
                                // instead of re-running full-screen Unbounded Gaussian blurs on every animation frame!
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val phase = ambientPhaseState?.value ?: 0f
                                            val pulseScale = baseScale + 0.04f * sin(phase)
                                            scaleX = pulseScale
                                            scaleY = pulseScale
                                            translationX = size.width * (sin(phase) * 0.03f * blurScaleBoost)
                                            translationY = size.height * (cos(phase * 0.9f) * 0.025f * blurScaleBoost)
                                            alpha = if (useDynamicCoverColor) 0.72f else 0.50f
                                        }
                                ) {
                                    ArtworkImage(
                                        artworkUri = artTrack.artworkUri,
                                        contentDescription = "",
                                        fallbackIndex = artTrack.title.hashCode(),
                                        usePlaceholder = false,
                                        targetSizePx = 320,
                                        enableCrossfade = false,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .then(
                                                if (bgBlurDp > 0.5f) {
                                                    Modifier.blur(
                                                        radius = bgBlurDp.dp,
                                                        edgeTreatment = BlurredEdgeTreatment.Unbounded
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                    )
                                }
                                // Counter-drifting soft aura echo fades in gently when blur is active to avoid ghosting at 0 dp
                                if (bgBlurDp >= 4f) {
                                    val echoAlpha = (0.24f * ((bgBlurDp - 4f) / 14f).coerceIn(0f, 1f))
                                    val echoBlurDp = (bgBlurDp * 1.25f).coerceAtMost(42f).dp
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                val phase = ambientPhaseState?.value ?: 0f
                                                val echoScale = 1.38f + 0.08f * cos(phase * 0.8f)
                                                scaleX = echoScale
                                                scaleY = echoScale
                                                rotationZ = 18f + sin(phase * 0.7f) * 14f
                                                translationX = -size.width * (sin(phase) * 0.063f)
                                                translationY = size.height * (sin(phase * 0.6f) * 0.05f)
                                                alpha = if (useDynamicCoverColor) echoAlpha else echoAlpha * 0.6f
                                            }
                                    ) {
                                        ArtworkImage(
                                            artworkUri = artTrack.artworkUri,
                                            contentDescription = "",
                                            fallbackIndex = artTrack.title.hashCode(),
                                            usePlaceholder = false,
                                            targetSizePx = 160,
                                            enableCrossfade = false,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .blur(
                                                    radius = echoBlurDp,
                                                    edgeTreatment = BlurredEdgeTreatment.Unbounded
                                                )
                                        )
                                    }
                                }
                            }
                        } else {
                            // Software / reduced-blur fallback: scale downsampling with blur slider
                            val fallbackSizePx = if (prefs.reduceDynamicBlur) {
                                96
                            } else {
                                (320f - (bgBlurDp / 36f) * 292f).roundToInt().coerceIn(28, 320)
                            }
                            ArtworkImage(
                                artworkUri = artTrack.artworkUri,
                                contentDescription = "",
                                fallbackIndex = artTrack.title.hashCode(),
                                usePlaceholder = false,
                                targetSizePx = fallbackSizePx,
                                enableCrossfade = false,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .alpha(
                                        when {
                                            prefs.reduceDynamicBlur && useDynamicCoverColor -> 0.26f
                                            prefs.reduceDynamicBlur -> 0.20f
                                            useDynamicCoverColor -> 0.50f
                                            else -> 0.42f
                                        }
                                    )
                            )
                        }
                    }
                }

                if (useDynamicCoverColor) {
                    // Dynamic cover-art color wash keeping extracted hues vivid while letting blur breathe through
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .drawWithCache {
                                val upperMid = lerp(animDominant, animTertiary, 0.38f)
                                val midBlend = lerp(animDominant, animSecondary, 0.56f)
                                val lowerBlend = lerp(animSecondary, animDeepMuted, 0.48f)
                                val baseAlphaTop = when {
                                    !useBgBlurLayer -> 0.94f
                                    dynamicBlurEnabled -> 0.30f
                                    else -> 0.52f
                                }
                                val baseAlphaMid = when {
                                    !useBgBlurLayer -> 0.96f
                                    dynamicBlurEnabled -> 0.42f
                                    else -> 0.64f
                                }
                                val baseAlphaLow = when {
                                    !useBgBlurLayer -> 1.00f
                                    dynamicBlurEnabled -> 0.62f
                                    else -> 0.78f
                                }
                                val lowStopColor = lerp(animDominant, animDeepMuted, 0.58f)
                                val baseBrush = Brush.verticalGradient(
                                    0.00f to animDominant.copy(alpha = baseAlphaTop),
                                    0.28f to upperMid.copy(alpha = (baseAlphaTop - 0.02f).coerceAtLeast(0.18f)),
                                    0.56f to midBlend.copy(alpha = baseAlphaMid),
                                    0.79f to lowerBlend.copy(alpha = (baseAlphaMid + 0.14f).coerceAtMost(0.96f)),
                                    1.00f to lowStopColor.copy(alpha = baseAlphaLow)
                                )
                                onDrawBehind {
                                    drawRect(brush = baseBrush)
                                }
                            }
                    )

                    // Cached atmospheric blooms drifted purely on GPU via graphicsLayer (zero per-frame Brush allocation!)
                    CachedAmbientBloomLayer(
                        color = animSecondary,
                        alphaTop = if (useBgBlurLayer && dynamicBlurEnabled) 0.34f else 0.46f,
                        alphaMid = if (useBgBlurLayer && dynamicBlurEnabled) 0.18f else 0.24f,
                        alphaLow = 0.05f,
                        baseRadiusFraction = 0.68f,
                        useScreenBlend = false,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val phase = ambientPhaseState?.value ?: 0f
                                val maxDim = size.maxDimension
                                val s = 1f + 0.06f * cos(phase * 0.85f + 2.3f)
                                scaleX = s
                                scaleY = s
                                translationX = size.width * (0.14f - 0.5f + 0.12f * sin(phase))
                                translationY = size.height * (0.50f - 0.5f + 0.08f * cos(phase))
                                transformOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
                                cameraDistance = 8f * density
                                if (maxDim <= 0f) alpha = 0f
                            }
                    )
                    CachedAmbientBloomLayer(
                        color = animTertiary,
                        alphaTop = if (useBgBlurLayer && dynamicBlurEnabled) 0.30f else 0.40f,
                        alphaMid = if (useBgBlurLayer && dynamicBlurEnabled) 0.16f else 0.20f,
                        alphaLow = 0.04f,
                        baseRadiusFraction = 0.64f,
                        useScreenBlend = false,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val phase = ambientPhaseState?.value ?: 0f
                                val s = 1f + 0.05f * sin(phase)
                                scaleX = s
                                scaleY = s
                                translationX = size.width * (0.86f - 0.5f - 0.10f * cos(phase))
                                translationY = size.height * (0.40f - 0.5f + 0.10f * sin(phase * 1.3f + 1.1f))
                            }
                    )
                    CachedAmbientBloomLayer(
                        color = animVibrant,
                        alphaTop = if (dynamicBlurEnabled) 0.24f else 0.20f,
                        alphaMid = if (dynamicBlurEnabled) 0.10f else 0.08f,
                        alphaLow = 0f,
                        baseRadiusFraction = 0.56f,
                        useScreenBlend = true,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val phase = ambientPhaseState?.value ?: 0f
                                val s = 1f + 0.05f * sin(phase * 1.3f + 1.1f)
                                scaleX = s
                                scaleY = s
                                translationX = size.width * (0.24f - 0.5f + 0.14f * cos(phase * 0.85f + 2.3f))
                                translationY = size.height * (0.22f - 0.5f + 0.09f * sin(phase))
                            }
                    )
                    CachedAmbientBloomLayer(
                        color = animGlow,
                        alphaTop = if (dynamicBlurEnabled) 0.22f else 0.18f,
                        alphaMid = if (dynamicBlurEnabled) 0.09f else 0.07f,
                        alphaLow = 0f,
                        baseRadiusFraction = 0.58f,
                        useScreenBlend = true,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val phase = ambientPhaseState?.value ?: 0f
                                val s = 1f + 0.06f * cos(phase)
                                scaleX = s
                                scaleY = s
                                translationX = size.width * (0.76f - 0.5f + 0.10f * sin(phase * 1.3f + 1.1f))
                                translationY = size.height * (0.76f - 0.5f - 0.08f * cos(phase * 0.85f + 2.3f))
                            }
                    )
                } else {
                    // Neutral dark wash when Dynamic Cover Color BG is off while Background Blur stays on
                    Spacer(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.00f to Color(0xFF0A0B0D).copy(alpha = 0.40f),
                                    0.55f to Color(0xFF0A0B0D).copy(alpha = 0.48f),
                                    1.00f to Color(0xFF0A0B0D).copy(alpha = 0.68f)
                                )
                            )
                    )
                }

                // Adaptive readability vignette keeping top bar, lyrics, and controls crisp even on bright covers
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val brightBoost = if (useDynamicCoverColor) {
                                ((animDominant.luminance() - 0.14f).coerceIn(0f, 0.36f) * 0.55f)
                            } else {
                                0f
                            }
                            val topVignette = 0.16f + brightBoost * 0.45f
                            val lowVignette = 0.18f + brightBoost * 0.65f
                            val endVignette = 0.24f + brightBoost * 0.75f
                            val tintedEdge = if (useDynamicCoverColor) {
                                lerp(animDeepMuted, Color.Black, 0.35f)
                            } else {
                                Color.Black
                            }
                            val vignetteBrush = Brush.verticalGradient(
                                0.00f to tintedEdge.copy(alpha = topVignette.coerceAtMost(0.46f)),
                                0.18f to tintedEdge.copy(alpha = brightBoost * 0.35f),
                                0.62f to tintedEdge.copy(alpha = brightBoost * 0.25f),
                                0.86f to animDeepMuted.copy(alpha = lowVignette.coerceAtMost(0.56f)),
                                1.00f to tintedEdge.copy(alpha = endVignette.coerceAtMost(0.60f))
                            )
                            onDrawBehind {
                                drawRect(brush = vignetteBrush)
                            }
                        }
                )
            }
        }

        // Main Skin Surface (Default, Vinyl, or Poster)
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
        ) {
            val isLandscape = maxWidth > maxHeight && maxWidth > 520.dp
            val allowSlotMeasurementBase = !coverSlideState.isActive &&
                !vinylSwipeState.isDragging &&
                abs(vinylSwipeState.dragOffsetPx) < 0.5f

            if (playbackState.isVideoModeActive && mediaController != null && track.canPlayVideoMode && !playbackState.isCurrentTrackArtTrackOnly) {
                PosterNowPlayingSkin(
                    track = track,
                    prevTrack = prevTrack,
                    nextTrack = nextTrack,
                    swipeDirection = swipeDirection,
                    coverSlideState = coverSlideState,
                    playbackState = playbackState,
                    positionFlow = positionFlow,
                    pipelineState = pipelineState,
                    prefs = prefs,
                    lyricsDoc = lyricsDoc,
                    seekState = seekState,
                    palette = animatedPalette,
                    foregroundTint = animForegroundTint,
                    playingFromText = playingFromText,
                    isLandscape = isLandscape,
                    sharedKey = null,
                    headerModifier = headerEnterExit,
                    controlsModifier = controlsEnterExit,
                    sheetRootCoords = sheetInnerCoords,
                    expectedSlotConfigKey = expectedSlotConfigKey,
                    allowSlotMeasurement = false,
                    onTargetArtworkMeasured = null,
                    targetArtworkAlphaProvider = null,
                    videoContent = {
                        PosterVideoSurface(
                            track = track,
                            mediaController = mediaController,
                            activeVideoUri = playbackState.activeVideoUri,
                            isLoadingVideo = playbackState.isLoadingVideo,
                            modifier = Modifier.fillMaxSize()
                        )
                    },
                    onExitVideo = onToggleVideoMode,
                    onSelectVideoQuality = onSelectVideoQuality,
                    onBack = onBack,
                    onOpenLayoutPicker = { showLayoutPicker = true },
                    onOpenMoreMenu = { showMoreMenu = true },
                    onOpenLyrics = { showLyricsDialog = true },
                    onSeekToMs = onSeekTo,
                    onOpenPipelineInspector = onOpenPipelineInspector,
                    onOpenAudioOutput = onOpenAudioOutput,
                    onOpenVoiceCommand = onOpenVoiceCommand,
                    onOpenQueue = { showQueueSheet = true },
                    onTogglePlayPause = onTogglePlayPause,
                    onCycleRepeat = onCycleRepeat,
                    onToggleVideoMode = onToggleVideoMode,
                    onToggleLike = { onToggleLike(track) },
                    onSetVolumePercent = onSetVolumePercent
                )
            } else {
                Crossfade(
                    targetState = prefs.nowPlayingSkin,
                    animationSpec = tween(if (prefs.reduceAnimation) 0 else 280),
                    label = "now_playing_skin_switch"
                ) { activeSkin ->
                    val allowSlotMeasurement = allowSlotMeasurementBase && activeSkin == prefs.nowPlayingSkin
                    when (activeSkin) {
                        NowPlayingSkin.DEFAULT -> DefaultNowPlayingSkin(
                            track = track,
                            prevTrack = prevTrack,
                            nextTrack = nextTrack,
                            coverSlideState = coverSlideState,
                            playbackState = playbackState,
                            positionFlow = positionFlow,
                            pipelineState = pipelineState,
                            prefs = prefs,
                            lyricsDoc = lyricsDoc,
                            seekState = seekState,
                            palette = animatedPalette,
                            foregroundTint = animForegroundTint,
                            playingFromText = playingFromText,
                            isLandscape = isLandscape,
                            sharedKey = sharedKey,
                            swipeDirection = swipeDirection,
                            headerModifier = headerEnterExit,
                            controlsModifier = controlsEnterExit,
                            sheetRootCoords = sheetInnerCoords,
                            expectedSlotConfigKey = expectedSlotConfigKey,
                            allowSlotMeasurement = allowSlotMeasurement,
                            onTargetArtworkMeasured = onTargetArtworkSlotMeasured,
                            targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                            onBack = onBack,
                            onOpenLayoutPicker = { showLayoutPicker = true },
                            onOpenMoreMenu = { showMoreMenu = true },
                            onOpenLyrics = { showLyricsDialog = true },
                            onOpenPipelineInspector = onOpenPipelineInspector,
                            onOpenAudioOutput = onOpenAudioOutput,
                            onOpenVoiceCommand = onOpenVoiceCommand,
                            onOpenQueue = { showQueueSheet = true },
                            onSeekToMs = onSeekTo,
                            onTogglePlayPause = onTogglePlayPause,
                            onCycleRepeat = onCycleRepeat,
                            onToggleVideoMode = onToggleVideoMode,
                            onToggleLike = { onToggleLike(track) },
                            onSetVolumePercent = onSetVolumePercent
                        )

                        NowPlayingSkin.VINYL -> VinylNowPlayingSkin(
                            track = track,
                            prevTrack = prevTrack,
                            nextTrack = nextTrack,
                            vinylSwipeState = vinylSwipeState,
                            playbackState = playbackState,
                            positionFlow = positionFlow,
                            pipelineState = pipelineState,
                            prefs = prefs,
                            lyricsDoc = lyricsDoc,
                            seekState = seekState,
                            palette = animatedPalette,
                            foregroundTint = animForegroundTint,
                            playingFromText = playingFromText,
                            isLandscape = isLandscape,
                            sharedKey = sharedKey,
                            headerModifier = headerEnterExit,
                            controlsModifier = controlsEnterExit,
                            sheetRootCoords = sheetInnerCoords,
                            expectedSlotConfigKey = expectedSlotConfigKey,
                            allowSlotMeasurement = allowSlotMeasurement,
                            onTargetArtworkMeasured = onTargetArtworkSlotMeasured,
                            targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                            onBack = onBack,
                            onOpenLayoutPicker = { showLayoutPicker = true },
                            onOpenMoreMenu = { showMoreMenu = true },
                            onOpenLyrics = { showLyricsDialog = true },
                            onOpenPipelineInspector = onOpenPipelineInspector,
                            onOpenAudioOutput = onOpenAudioOutput,
                            onOpenVoiceCommand = onOpenVoiceCommand,
                            onOpenQueue = { showQueueSheet = true },
                            onSeekToMs = onSeekTo,
                            onTogglePlayPause = onTogglePlayPause,
                            onCycleRepeat = onCycleRepeat,
                            onToggleVideoMode = onToggleVideoMode,
                            onToggleLike = { onToggleLike(track) },
                            onSetVolumePercent = onSetVolumePercent
                        )

                        NowPlayingSkin.POSTER -> PosterNowPlayingSkin(
                            track = track,
                            prevTrack = prevTrack,
                            nextTrack = nextTrack,
                            swipeDirection = swipeDirection,
                            coverSlideState = coverSlideState,
                            playbackState = playbackState,
                            positionFlow = positionFlow,
                            pipelineState = pipelineState,
                            prefs = prefs,
                            lyricsDoc = lyricsDoc,
                            seekState = seekState,
                            palette = animatedPalette,
                            foregroundTint = animForegroundTint,
                            playingFromText = playingFromText,
                            isLandscape = isLandscape,
                            sharedKey = sharedKey,
                            headerModifier = headerEnterExit,
                            controlsModifier = controlsEnterExit,
                            sheetRootCoords = sheetInnerCoords,
                            expectedSlotConfigKey = expectedSlotConfigKey,
                            allowSlotMeasurement = allowSlotMeasurement,
                            onTargetArtworkMeasured = onTargetArtworkSlotMeasured,
                            targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                            onBack = onBack,
                            onOpenLayoutPicker = { showLayoutPicker = true },
                            onOpenMoreMenu = { showMoreMenu = true },
                            onOpenLyrics = { showLyricsDialog = true },
                            onSeekToMs = onSeekTo,
                            onOpenPipelineInspector = onOpenPipelineInspector,
                            onOpenAudioOutput = onOpenAudioOutput,
                            onOpenVoiceCommand = onOpenVoiceCommand,
                            onOpenQueue = { showQueueSheet = true },
                            onTogglePlayPause = onTogglePlayPause,
                            onCycleRepeat = onCycleRepeat,
                            onToggleVideoMode = onToggleVideoMode,
                            onToggleLike = { onToggleLike(track) },
                            onSetVolumePercent = onSetVolumePercent
                        )

                        NowPlayingSkin.SPEAKER -> SpeakerNowPlayingSkin(
                            track = track,
                            prevTrack = prevTrack,
                            nextTrack = nextTrack,
                            swipeDirection = swipeDirection,
                            coverSlideState = coverSlideState,
                            playbackState = playbackState,
                            positionFlow = positionFlow,
                            pipelineState = pipelineState,
                            prefs = prefs,
                            lyricsDoc = lyricsDoc,
                            seekState = seekState,
                            palette = animatedPalette,
                            foregroundTint = animForegroundTint,
                            isLandscape = isLandscape,
                            sharedKey = sharedKey,
                            headerModifier = headerEnterExit,
                            controlsModifier = controlsEnterExit,
                            sheetRootCoords = sheetInnerCoords,
                            expectedSlotConfigKey = expectedSlotConfigKey,
                            allowSlotMeasurement = allowSlotMeasurement,
                            onTargetArtworkMeasured = onTargetArtworkSlotMeasured,
                            targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                            onBack = onBack,
                            onOpenLayoutPicker = { showLayoutPicker = true },
                            onOpenMoreMenu = { showMoreMenu = true },
                            onOpenLyrics = { showLyricsDialog = true },
                            onOpenPipelineInspector = onOpenPipelineInspector,
                            onOpenAudioOutput = onOpenAudioOutput,
                            onOpenVoiceCommand = onOpenVoiceCommand,
                            onOpenQueue = { showQueueSheet = true },
                            onSeekToMs = onSeekTo,
                            onTogglePlayPause = onTogglePlayPause,
                            onToggleVideoMode = onToggleVideoMode,
                            onCycleRepeat = onCycleRepeat,
                            onToggleLike = { onToggleLike(track) },
                            onSetVolumePercent = onSetVolumePercent
                        )
                    }
                }
            }
        }
        }

        // Real-time floating volume bar pill overlay
        AnimatedVisibility(
            visible = playbackState.showFloatingVolumeBar,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = 48.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(999.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = null, tint = animVibrant)
                    Text(
                        "${playbackState.volumePercent}% (Cap ${prefs.safeVolumeCapPercent}%)",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        }

        if (modalScrimAlpha > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = modalScrimAlpha))
            )
        }

        // In-window Liquid Glass More Options overlay — background stays 100% sharp & transparent (no full-screen blur)
        AnimatedVisibility(
            visible = showMoreMenu,
            enter = fadeIn(tween(if (prefs.reduceAnimation) 0 else 160)),
            exit = fadeOut(tween(if (prefs.reduceAnimation) 0 else 120)),
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler { showMoreMenu = false }
            val isStoredOnDevice = isTrackDeletableFromMobile(track)
            NowPlayingMoreMenuOverlay(
                track = track,
                prefs = prefs,
                palette = animatedPalette,
                isStoredOnDevice = isStoredOnDevice,
                sleepTimerRemainingMs = playbackState.sleepTimerRemainingMs,
                backdropLayer = if (shouldCaptureNowPlayingBackdrop) nowPlayingBackdropLayer else null,
                backdropCoordsProvider = { sheetInnerCoords },
                onDismiss = { showMoreMenu = false },
                onOpenLayoutPicker = { showMoreMenu = false; showLayoutPicker = true },
                onOpenVinylAppearance = {
                    showMoreMenu = false
                    showVinylAppearance = true
                },
                onOpenSpeakerAppearance = {
                    showMoreMenu = false
                    showSpeakerAppearance = true
                },
                onEditTags = {
                    showMoreMenu = false
                    showEditTagDialog = true
                },
                onSearchCoverArt = {
                    showMoreMenu = false
                    showCoverArtSearch = true
                },
                onShare = { showMoreMenu = false; shareCurrentTrack() },
                onDownload = { showMoreMenu = false; onDownload(track) },
                onOpenSleepTimer = { showMoreMenu = false; showSleepTimerDialog = true },
                onToggleShuffle = { onToggleShuffle() },
                onCopyLog = {
                    clipboard.setText(
                        AnnotatedString(
                            "artSie Track Info\nTitle: ${track.title}\nArtist: ${track.artist}\nAlbum: ${track.album}\nFormat: ${track.formatBadge}\nPath: ${pipelineState.badge.label} (${pipelineState.fidelityScore})"
                        )
                    )
                    showMoreMenu = false
                },
                onRemoveFromLibrary = {
                    showMoreMenu = false
                    showRemoveLibraryConfirm = true
                },
                onDeleteFromMobile = {
                    showMoreMenu = false
                    pendingDeleteMobileTrack = track
                }
            )
        }

        // Up Next Queue in-window overlay (transparent unblurred background, live Liquid Glass card)
        AnimatedVisibility(
            visible = showQueueSheet,
            enter = fadeIn(tween(if (prefs.reduceAnimation) 0 else 160)),
            exit = fadeOut(tween(if (prefs.reduceAnimation) 0 else 140)),
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler { showQueueSheet = false }
            NowPlayingQueueOverlay(
                queue = playbackState.queue,
                queueHistory = playbackState.queueHistory,
                showQueueHistory = prefs.showQueueHistory,
                currentIndex = playbackState.currentIndex,
                accentTint = animatedPalette.dominant,
                reduceAnimation = prefs.reduceAnimation,
                backdropLayer = if (shouldCaptureNowPlayingBackdrop) nowPlayingBackdropLayer else null,
                backdropCoordsProvider = { sheetInnerCoords },
                onPrewarmVisibleTracks = onPrewarmVisibleTracks,
                onSelectTrack = { chosen ->
                    onSelectQueueTrack(chosen)
                    showQueueSheet = false
                },
                onDismiss = { showQueueSheet = false }
            )
        }

        // Expanded Lyrics in-window overlay (transparent unblurred background, live Liquid Glass card)
        AnimatedVisibility(
            visible = showLyricsDialog,
            enter = fadeIn(tween(if (prefs.reduceAnimation) 0 else 160)),
            exit = fadeOut(tween(if (prefs.reduceAnimation) 0 else 140)),
            modifier = Modifier.fillMaxSize()
        ) {
            ExpandedLyricsDialog(
                track = track,
                lyricsDoc = lyricsDoc,
                positionMs = playbackState.positionMs,
                positionFlow = positionFlow,
                autoRomanize = prefs.autoRomanizeLyrics,
                animationStyle = prefs.lyricsAnimationStyle,
                canUndoSync = canUndoSync,
                isPlaying = playbackState.isPlaying,
                reduceAnimation = prefs.reduceAnimation,
                onToggleRomanize = onToggleRomanize,
                onSelectAnimationStyle = onSelectLyricsStyle,
                onAdjustOffset = onAdjustLyricsOffset,
                onResetOffset = onResetLyricsOffset,
                onAutoSync = onAutoSyncLyrics,
                onUndoSync = onUndoLyricsSync,
                onSeekToMs = onSeekTo,
                onSaveCustomLyrics = onSaveCustomLyrics,
                onRemoveOnlineLyrics = onRemoveOnlineLyrics,
                onRestoreOnlineLyrics = onRestoreOnlineLyrics,
                onTapSyncLine = onTapSyncLine,
                backdropLayer = if (shouldCaptureNowPlayingBackdrop) nowPlayingBackdropLayer else null,
                backdropCoordsProvider = { sheetInnerCoords },
                accentTint = animatedPalette.dominant,
                onDismiss = { showLyricsDialog = false }
            )
        }

        // 1. Now Playing Layout Picker in-window overlay (transparent unblurred background, live Liquid Glass card)
        AnimatedVisibility(
            visible = showLayoutPicker,
            enter = fadeIn(tween(if (prefs.reduceAnimation) 0 else 160)),
            exit = fadeOut(tween(if (prefs.reduceAnimation) 0 else 140)),
            modifier = Modifier.fillMaxSize()
        ) {
            val currentPosMs = positionFlow?.value ?: playbackState.positionMs
            val activeLyricLine = remember(lyricsDoc, currentPosMs) {
                val doc = lyricsDoc ?: return@remember null
                if (!doc.hasRealLyrics || doc.lines.isEmpty()) return@remember null
                if (doc.isSynced) {
                    val adjusted = currentPosMs + doc.offsetMs
                    val active = doc.lines.lastOrNull { it.timestampMs <= adjusted && it.text.isNotBlank() }
                        ?: doc.lines.firstOrNull { it.text.isNotBlank() }
                    active?.text?.trim()
                } else {
                    doc.lines.firstOrNull { it.text.isNotBlank() }?.text?.trim()
                }
            }
            val formattedAudioSpec = remember(track) {
                val khz = if (track.sampleRateHz % 1000 == 0) {
                    "${track.sampleRateHz / 1000} kHz"
                } else {
                    String.format(java.util.Locale.US, "%.1f kHz", track.sampleRateHz / 1000f)
                }
                val bitratePart = if (track.bitrateKbps > 0) " • ${track.bitrateKbps} kbps" else ""
                val ch = if (track.channels == 1) "Mono" else "Stereo"
                "${track.codec.label} • $khz$bitratePart • $ch"
            }
            NowPlayingLayoutPickerDialog(
                currentSkin = prefs.nowPlayingSkin,
                track = track,
                palette = animatedPalette,
                foregroundTint = animForegroundTint,
                vinylFinish = prefs.vinylFinish,
                speakerDesign = prefs.speakerDesign,
                spinCoverArt = prefs.spinCoverArt,
                vinylCoverDynamicBlur = prefs.vinylCoverDynamicBlur,
                showVolumeSlider = prefs.showNowPlayingVolumeSlider,
                positionMs = currentPosMs,
                durationMs = playbackState.durationMs.takeIf { it > 0L } ?: track.durationMs,
                audioSpecLabel = formattedAudioSpec,
                playingFromText = playingFromText,
                outputDeviceLabel = pipelineState.outputStage.detail,
                currentLyricLine = activeLyricLine,
                backdropLayer = if (shouldCaptureNowPlayingBackdrop) nowPlayingBackdropLayer else null,
                backdropCoordsProvider = { sheetInnerCoords },
                reduceAnimation = prefs.reduceAnimation,
                onOpenVinylAppearance = {
                    showLayoutPicker = false
                    showVinylAppearance = true
                },
                onSelectVinylFinish = onSelectVinylFinish,
                onOpenSpeakerAppearance = {
                    showLayoutPicker = false
                    showSpeakerAppearance = true
                },
                onSelectSpeakerDesign = onSelectSpeakerDesign,
                onToggleSpinCoverArt = onToggleSpinCoverArt,
                onToggleVinylCoverDynamicBlur = onToggleVinylCoverDynamicBlur,
                posterLyricsFontSizeSp = prefs.posterLyricsFontSizeSp,
                posterLyricsPosition = prefs.posterLyricsPosition,
                posterLyricsLineCount = prefs.posterLyricsLineCount,
                onUpdatePosterLyricsOptions = onUpdatePosterLyricsOptions,
                onApply = { chosen ->
                    onSelectSkin(chosen)
                    showLayoutPicker = false
                },
                onDismiss = { showLayoutPicker = false }
            )
        }
        }
    }

    // 1b. Vinyl Appearance Picker Dialog (Shimmer / Metallic / Glitter / Picture disc / Pinwheel / Tri-Color + classic)
    if (showVinylAppearance) {
        VinylAppearanceDialog(
            currentFinish = prefs.vinylFinish,
            track = track,
            palette = animatedPalette,
            isPlaying = playbackState.isPlaying,
            reduceAnimation = prefs.reduceAnimation,
            onSelectFinish = onSelectVinylFinish,
            onDismiss = { showVinylAppearance = false }
        )
    }

    // 1c. Speaker Design Picker Dialog (Studio Woofer + 5 custom bass-reactive speaker designs)
    if (showSpeakerAppearance) {
        SpeakerAppearanceDialog(
            currentDesign = prefs.speakerDesign,
            track = track,
            palette = animatedPalette,
            isPlaying = playbackState.isPlaying,
            reduceAnimation = prefs.reduceAnimation,
            onSelectDesign = onSelectSpeakerDesign,
            onDismiss = { showSpeakerAppearance = false }
        )
    }

    if (showCoverArtSearch) {
        CoverArtSearchDialog(
            track = track,
            palette = animatedPalette,
            onSearch = onSearchCoverArt,
            onApplyCover = { result, onDone ->
                onApplyCoverArt(track, result, onDone)
            },
            onDismiss = { showCoverArtSearch = false }
        )
    }

    if (showEditTagDialog) {
        TagEditorDialog(
            track = track,
            onLoadEditableLyrics = onLoadEditableLyrics,
            onFormatLrcForExport = onFormatLrcForExport,
            onSaveLyrics = onSaveTrackLyrics,
            onRemoveOnlineLyrics = onRemoveOnlineLyricsForTrack,
            onDismiss = { showEditTagDialog = false },
            onSave = { title, artist, albumArtist, album, num, genre, year ->
                onSaveEditedTags(track, title, artist, albumArtist, album, num, genre, year)
                showEditTagDialog = false
            }
        )
    }

    if (showRemoveLibraryConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveLibraryConfirm = false },
            title = { Text("Remove from library?") },
            text = {
                Text("'${track.title}' will be removed from your library and queue, while keeping the audio file on your phone.")
            },
            confirmButton = {
                Button(onClick = {
                    showRemoveLibraryConfirm = false
                    onRemoveFromLibrary(track)
                }) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRemoveLibraryConfirm = false }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteMobileTrack?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteMobileTrack = null },
            title = { Text("Delete from mobile?") },
            text = {
                Text("This permanently deletes '${target.title}' from your phone storage and removes it from your library. This cannot be undone.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        pendingDeleteMobileTrack = null
                        scope.launch {
                            executeDeleteFromMobile(
                                context = context,
                                track = target,
                                onNeedIntentSender = { sender ->
                                    pendingSystemDeleteTrack = target
                                    deleteIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                },
                                onDeleted = {
                                    onFinalizeDeleteFromMobile(target)
                                },
                                onFailed = { reason ->
                                    Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteMobileTrack = null }) { Text("Cancel") }
            }
        )
    }

    if (showSleepTimerDialog) {
        AlertDialog(
            onDismissRequest = { showSleepTimerDialog = false },
            title = { Text("Sleep Timer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(null to "Off", 15 to "15 minutes", 30 to "30 minutes", 45 to "45 minutes", 60 to "60 minutes").forEach { (mins, label) ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSetSleepTimer(mins)
                                    showSleepTimerDialog = false
                                }
                        ) {
                            Text(label, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepTimerDialog = false }) { Text("Close") }
            }
        )
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun DefaultNowPlayingSkin(
    track: Track,
    prevTrack: Track?,
    nextTrack: Track?,
    coverSlideState: CoverSlideState,
    playbackState: PlaybackUiState,
    positionFlow: StateFlow<Long>? = null,
    pipelineState: AudioPipelineState,
    prefs: UserPreferences,
    lyricsDoc: LyricsDocument?,
    seekState: SmoothSeekState,
    palette: AmbientPalette,
    foregroundTint: Color,
    playingFromText: String,
    isLandscape: Boolean,
    sharedKey: String?,
    swipeDirection: Int,
    headerModifier: Modifier,
    controlsModifier: Modifier,
    sheetRootCoords: LayoutCoordinates? = null,
    expectedSlotConfigKey: String = "",
    allowSlotMeasurement: Boolean = true,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    onBack: () -> Unit,
    onOpenLayoutPicker: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onOpenAudioOutput: () -> Unit = onOpenPipelineInspector,
    onOpenVoiceCommand: (() -> Unit)? = null,
    onOpenQueue: () -> Unit,
    onSeekToMs: (Long) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleVideoMode: () -> Unit,
    onToggleLike: () -> Unit,
    onSetVolumePercent: (Int) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val landscapeCornerPx = remember(density) { with(density) { 22.dp.toPx() } }
    val audioSpecLabel = "${track.codec.label} • ${
        if (track.sampleRateHz % 1000 == 0) "${track.sampleRateHz / 1000}.0 kHz"
        else String.format(java.util.Locale.US, "%.1f kHz", track.sampleRateHz / 1000f)
    } • ${if (track.channels == 1) "Mono" else "Stereo"}"
    val toggleOrientation: () -> Unit = {
        val activity = context as? Activity
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }
    val bestPartPosMs = remember(lyricsDoc, seekState.durationMs, track.id) {
        estimateBestPartPositionMs(lyricsDoc, seekState.durationMs)
    }

    if (isLandscape) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 22.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(0.9f)
                    .fillMaxHeight(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val artSide = (minOf(maxWidth, 248.dp)).coerceAtLeast(140.dp)
                    Box(
                        modifier = Modifier
                            .size(artSide)
                            .onGloballyPositioned { coords ->
                                if (allowSlotMeasurement &&
                                    sheetRootCoords != null &&
                                    sheetRootCoords.isAttached &&
                                    coords.isAttached &&
                                    onTargetArtworkMeasured != null
                                ) {
                                    val box = sheetRootCoords.localBoundingBoxOf(coords, clipBounds = false)
                                    onTargetArtworkMeasured(
                                        ArtworkVisualSlot(
                                            leftPx = box.left,
                                            topPx = box.top,
                                            rightPx = box.right,
                                            bottomPx = box.bottom,
                                            cutShape = ArtworkCutShape.ROUNDED_RECT,
                                            cornerRadiusPx = landscapeCornerPx,
                                            configKey = expectedSlotConfigKey
                                        )
                                    )
                                }
                            }
                            .clip(RoundedCornerShape(22.dp))
                            .onCoverLongPressNonBlocking(onLongPress = onOpenLayoutPicker)
                    ) {
                        SlidingCoverArtwork(
                            track = track,
                            prevTrack = prevTrack,
                            nextTrack = nextTrack,
                            state = coverSlideState,
                            reduceAnimation = prefs.reduceAnimation,
                            swipeDirection = swipeDirection,
                            sharedKey = sharedKey,
                            sharedClipShape = RoundedCornerShape(22.dp),
                            slideGap = 12.dp,
                            targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                            modifier = Modifier.fillMaxSize()
                        )
                        if (prefs.bestPartButton) {
                            BestPartArtworkButton(
                                onClick = { onSeekToMs(bestPartPosMs) },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                            )
                        }
                    }
                }
                if (prefs.showStatsForNerds) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = audioSpecLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = foregroundTint.copy(alpha = 0.72f)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .weight(1.1f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                TopNowPlayingBar(
                    playingFromText = playingFromText,
                    foregroundTint = foregroundTint,
                    showSongStatus = !prefs.hideSongStatus,
                    onBack = onBack,
                    modifier = headerModifier
                )

                DefaultControlsBody(
                    track = track,
                    playbackState = playbackState,
                    positionFlow = positionFlow,
                    pipelineState = pipelineState,
                    lyricsDoc = lyricsDoc,
                    seekState = seekState,
                    accentColor = palette.vibrant,
                    foregroundTint = foregroundTint,
                    reduceAnimation = prefs.reduceAnimation,
                    lyricsAnimationStyle = prefs.lyricsAnimationStyle,
                    isCompact = true,
                    showVolumeSlider = prefs.showNowPlayingVolumeSlider,
                    onOpenMoreMenu = onOpenMoreMenu,
                    onOpenLyrics = onOpenLyrics,
                    onOpenPipelineInspector = onOpenPipelineInspector,
                    onOpenAudioOutput = onOpenAudioOutput,
                    onOpenVoiceCommand = onOpenVoiceCommand,
                    onOpenQueue = onOpenQueue,
                    onToggleOrientation = toggleOrientation,
                    onTogglePlayPause = onTogglePlayPause,
                    onCycleRepeat = onCycleRepeat,
                    onToggleVideoMode = onToggleVideoMode,
                    onToggleLike = onToggleLike,
                    onSetVolumePercent = onSetVolumePercent,
                    modifier = controlsModifier
                )
            }
        }
    } else {
        // Portrait Default Skin matching Screenshot 3 & 2
        Box(modifier = Modifier.fillMaxSize()) {
            // Full-bleed top album art dissolving seamlessly into the multi-color ambient mesh
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .onGloballyPositioned { coords ->
                        if (allowSlotMeasurement &&
                            sheetRootCoords != null &&
                            sheetRootCoords.isAttached &&
                            coords.isAttached &&
                            onTargetArtworkMeasured != null
                        ) {
                            val box = sheetRootCoords.localBoundingBoxOf(coords, clipBounds = false)
                            onTargetArtworkMeasured(
                                ArtworkVisualSlot(
                                    leftPx = box.left,
                                    topPx = box.top,
                                    rightPx = box.right,
                                    bottomPx = box.bottom,
                                    cutShape = ArtworkCutShape.RECTANGLE,
                                    cornerRadiusPx = 0f,
                                    configKey = expectedSlotConfigKey
                                )
                            )
                        }
                    }
                    .onCoverLongPressNonBlocking(onLongPress = onOpenLayoutPicker)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .bottomSmoothFadeMask(
                            fadeStartFraction = 0.46f,
                            fadeEndFraction = 0.985f
                        )
                ) {
                    SlidingCoverArtwork(
                        track = track,
                        prevTrack = prevTrack,
                        nextTrack = nextTrack,
                        state = coverSlideState,
                        reduceAnimation = prefs.reduceAnimation,
                        swipeDirection = swipeDirection,
                        sharedKey = sharedKey,
                        sharedClipShape = RoundedCornerShape(0.dp),
                        slideGap = 14.dp,
                        targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Soft top vignette only (for TopNowPlayingBar legibility); bottom melts via alpha feather
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0.00f to Color.Black.copy(alpha = 0.40f),
                                0.16f to Color.Black.copy(alpha = 0.16f),
                                0.34f to Color.Transparent
                            )
                        )
                )

                if (prefs.bestPartButton) {
                    BestPartArtworkButton(
                        onClick = { onSeekToMs(bestPartPosMs) },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 18.dp, bottom = 68.dp)
                    )
                }

                if (prefs.showStatsForNerds) {
                    Text(
                        text = audioSpecLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = foregroundTint.copy(alpha = 0.78f),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 42.dp)
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                TopNowPlayingBar(
                    playingFromText = playingFromText,
                    foregroundTint = foregroundTint,
                    showSongStatus = !prefs.hideSongStatus,
                    onBack = onBack,
                    modifier = headerModifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )

                Spacer(Modifier.weight(1f))

                DefaultControlsBody(
                    track = track,
                    playbackState = playbackState,
                    positionFlow = positionFlow,
                    pipelineState = pipelineState,
                    lyricsDoc = lyricsDoc,
                    seekState = seekState,
                    accentColor = palette.vibrant,
                    foregroundTint = foregroundTint,
                    reduceAnimation = prefs.reduceAnimation,
                    lyricsAnimationStyle = prefs.lyricsAnimationStyle,
                    isCompact = false,
                    showVolumeSlider = prefs.showNowPlayingVolumeSlider,
                    onOpenMoreMenu = onOpenMoreMenu,
                    onOpenLyrics = onOpenLyrics,
                    onOpenPipelineInspector = onOpenPipelineInspector,
                    onOpenAudioOutput = onOpenAudioOutput,
                    onOpenVoiceCommand = onOpenVoiceCommand,
                    onOpenQueue = onOpenQueue,
                    onToggleOrientation = toggleOrientation,
                    onTogglePlayPause = onTogglePlayPause,
                    onCycleRepeat = onCycleRepeat,
                    onToggleVideoMode = onToggleVideoMode,
                    onToggleLike = onToggleLike,
                    onSetVolumePercent = onSetVolumePercent,
                    modifier = controlsModifier.padding(horizontal = 22.dp, vertical = 12.dp)
                )
            }
        }
    }
}

@Composable
private fun DefaultControlsBody(
    track: Track,
    playbackState: PlaybackUiState,
    positionFlow: StateFlow<Long>? = null,
    pipelineState: AudioPipelineState,
    lyricsDoc: LyricsDocument?,
    seekState: SmoothSeekState,
    accentColor: Color,
    foregroundTint: Color,
    reduceAnimation: Boolean,
    lyricsAnimationStyle: LyricsAnimationStyle = LyricsAnimationStyle.KARAOKE_GLOW,
    isCompact: Boolean,
    showVolumeSlider: Boolean,
    onOpenMoreMenu: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onOpenAudioOutput: () -> Unit = onOpenPipelineInspector,
    onOpenVoiceCommand: (() -> Unit)? = null,
    onOpenQueue: () -> Unit,
    onToggleOrientation: () -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleVideoMode: () -> Unit,
    onToggleLike: () -> Unit,
    onSetVolumePercent: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 12.dp)
    ) {
        // Title, Artist, Like, Rotate & (...) Menu
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AnimatedContent(
                targetState = track.id,
                transitionSpec = {
                    val dur = if (reduceAnimation) 0 else 240
                    fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                },
                modifier = Modifier.weight(1f),
                label = "default_meta_anim"
            ) { _ ->
                Column {
                    Text(
                        text = track.title,
                        style = if (isCompact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = foregroundTint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = foregroundTint.copy(alpha = 0.74f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            IconButton(
                onClick = onToggleOrientation,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("default_rotate_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.ScreenRotation,
                    contentDescription = "Toggle orientation",
                    tint = foregroundTint.copy(alpha = 0.85f)
                )
            }

            val isOnlineDefault = track.isResolvableOnlineTrack || track.sourceType != SourceType.LOCAL
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("now_playing_like_btn")
            ) {
                Icon(
                    imageVector = if (isOnlineDefault) {
                        if (track.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                    } else {
                        if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                    },
                    contentDescription = if (isOnlineDefault) "Like track" else "Favorite track",
                    tint = if (track.isLiked) accentColor else foregroundTint.copy(alpha = 0.85f)
                )
            }

            Surface(
                color = foregroundTint.copy(alpha = 0.14f),
                shape = CircleShape,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable { onOpenMoreMenu() }
                    .testTag("now_playing_more_btn")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.MoreHoriz, contentDescription = "More options", tint = foregroundTint)
                }
            }
        }

        // Lyrics & offline rhythm quick bar — unified with foregroundTint like Vinyl/Poster/Speaker
        QuickLyricsRhythmPill(
            lyricsDoc = lyricsDoc,
            positionMs = playbackState.positionMs,
            positionFlow = positionFlow,
            isPlaying = playbackState.isPlaying,
            reduceAnimation = reduceAnimation,
            animationStyle = lyricsAnimationStyle,
            fallbackLabel = "Lyrics & Rhythm",
            accentColor = foregroundTint,
            textColor = foregroundTint,
            onClick = onOpenLyrics
        )

        // Thin Capsule Scrubber — unified with foregroundTint
        SlimCapsuleScrubber(
            seekState = seekState,
            accentColor = foregroundTint
        )

        // Main Transport Controls (Repeat | Play/Pause | Audio/Video switch)
        val repeatIcon = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
        val repeatActive = playbackState.repeatMode != RepeatModeState.OFF
        val canToggleVideo = track.canPlayVideoMode && !playbackState.isCurrentTrackArtTrackOnly
        val isVideoActive = playbackState.isVideoModeActive
        val videoToggleIcon = if (isVideoActive) Icons.Filled.MusicNote else Icons.Filled.OndemandVideo
        val videoToggleDesc = audioVideoSwitchContentDescription(canToggleVideo, isVideoActive)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onCycleRepeat,
                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_repeat_btn")
            ) {
                Icon(
                    imageVector = repeatIcon,
                    contentDescription = repeatDesc(playbackState.repeatMode),
                    tint = if (repeatActive) accentColor else foregroundTint.copy(alpha = 0.65f),
                    modifier = Modifier.size(if (isCompact) 28.dp else 32.dp)
                )
            }
            IconButton(
                onClick = onTogglePlayPause,
                modifier = Modifier
                    .size(if (isCompact) 58.dp else 68.dp)
                    .clip(CircleShape)
                    .testTag("now_playing_play_pause")
            ) {
                Icon(
                    imageVector = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = "Play or pause",
                    tint = foregroundTint,
                    modifier = Modifier.size(if (isCompact) 42.dp else 50.dp)
                )
            }
            if (canToggleVideo) {
                IconButton(
                    onClick = onToggleVideoMode,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_av_switch_btn")
                ) {
                    if (playbackState.isLoadingVideo) {
                        CircularProgressIndicator(
                            color = foregroundTint,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(if (isCompact) 22.dp else 24.dp)
                        )
                    } else {
                        Icon(
                            imageVector = videoToggleIcon,
                            contentDescription = videoToggleDesc,
                            tint = if (isVideoActive) accentColor else foregroundTint.copy(alpha = 0.85f),
                            modifier = Modifier.size(if (isCompact) 28.dp else 32.dp)
                        )
                    }
                }
            }
        }

        // Volume Bar — unified with foregroundTint
        if (showVolumeSlider) {
            SlimVolumeBar(
                volumePercent = playbackState.volumePercent,
                accentColor = foregroundTint,
                trackColor = foregroundTint.copy(alpha = 0.20f),
                onVolumeChange = onSetVolumePercent
            )
        }

        // Bottom Utility Bar (Lyrics | Output Route | Mic | Queue) + Device Name
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onOpenLyrics,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("open_lyrics_btn")
                ) {
                    Icon(Icons.Filled.Lyrics, contentDescription = "Lyrics", tint = foregroundTint.copy(alpha = 0.86f))
                }
                IconButton(
                    onClick = onOpenAudioOutput,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_pipeline_badge")
                ) {
                    Icon(Icons.Filled.Headphones, contentDescription = "Audio output", tint = foregroundTint.copy(alpha = 0.86f))
                }
                if (onOpenVoiceCommand != null) {
                    IconButton(
                        onClick = onOpenVoiceCommand,
                        modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_voice_btn")
                    ) {
                        Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.cd_voice_command), tint = foregroundTint.copy(alpha = 0.86f))
                    }
                }
                IconButton(
                    onClick = onOpenQueue,
                    modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_queue_btn")
                ) {
                    Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = foregroundTint.copy(alpha = 0.86f))
                }
            }
            Text(
                text = pipelineState.outputStage.detail,
                style = MaterialTheme.typography.labelSmall,
                color = foregroundTint.copy(alpha = 0.56f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun repeatDesc(mode: RepeatModeState): String = repeatModeContentDescription(mode)

private fun estimateBestPartPositionMs(lyricsDoc: LyricsDocument?, durationMs: Long): Long {
    val safeDuration = durationMs.coerceAtLeast(0L)
    if (safeDuration <= 30_000L) return (safeDuration / 3L).coerceAtLeast(0L)
    val lines = lyricsDoc?.lines.orEmpty()
    if (lines.size >= 6) {
        val grouped = lines
            .filter { it.timestampMs >= 10_000L && it.text.trim().length >= 8 }
            .groupBy { it.text.trim().lowercase().replace(Regex("[^a-z0-9\\s]"), "") }
            .filterKeys { it.isNotBlank() }
        val chorusEntry = grouped.entries
            .filter { it.value.size >= 2 }
            .maxWithOrNull(
                compareBy<Map.Entry<String, List<com.example.data.model.LyricLine>>> { it.value.size }
                    .thenBy { -it.value.first().timestampMs }
            )
        val chorusTs = chorusEntry?.value?.firstOrNull()?.timestampMs
        if (chorusTs != null && chorusTs in 10_000L..(safeDuration - 10_000L)) {
            return chorusTs
        }
    }
    return (safeDuration * 0.36f).toLong().coerceIn(15_000L, (safeDuration - 15_000L).coerceAtLeast(15_000L))
}

@Composable
private fun VinylNowPlayingSkin(
    track: Track,
    prevTrack: Track?,
    nextTrack: Track?,
    vinylSwipeState: VinylSwipeState,
    playbackState: PlaybackUiState,
    positionFlow: StateFlow<Long>? = null,
    pipelineState: AudioPipelineState,
    prefs: UserPreferences,
    lyricsDoc: LyricsDocument?,
    seekState: SmoothSeekState,
    palette: AmbientPalette,
    foregroundTint: Color,
    playingFromText: String,
    isLandscape: Boolean,
    sharedKey: String?,
    headerModifier: Modifier,
    controlsModifier: Modifier,
    sheetRootCoords: LayoutCoordinates? = null,
    expectedSlotConfigKey: String = "",
    allowSlotMeasurement: Boolean = true,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    onBack: () -> Unit,
    onOpenLayoutPicker: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onOpenAudioOutput: () -> Unit = onOpenPipelineInspector,
    onOpenVoiceCommand: (() -> Unit)? = null,
    onOpenQueue: () -> Unit,
    onSeekToMs: (Long) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleVideoMode: () -> Unit,
    onToggleLike: () -> Unit,
    onSetVolumePercent: (Int) -> Unit
) {
    val context = LocalContext.current
    val accent = palette.vibrant
    val audioSpecLabel = "${track.codec.label} • ${
        if (track.sampleRateHz % 1000 == 0) "${track.sampleRateHz / 1000}.0 kHz"
        else String.format(java.util.Locale.US, "%.1f kHz", track.sampleRateHz / 1000f)
    } • ${if (track.channels == 1) "Mono" else "Stereo"}"
    val bestPartPosMs = remember(lyricsDoc, seekState.durationMs, track.id) {
        estimateBestPartPositionMs(lyricsDoc, seekState.durationMs)
    }

    val toggleOrientation: () -> Unit = {
        val activity = context as? Activity
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        // Soft studio tint overlay that preserves the shared dynamic cover-art color and blur background on Vinyl
        val showVinylDynamicBg = !prefs.disableBlendEffects && (prefs.dynamicCoverColorBgEnabled || prefs.nowPlayingBgBlurEnabled)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (showVinylDynamicBg) {
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.08f),
                            0.55f to Color(0xFF151310).copy(alpha = 0.14f),
                            1.0f to Color(0xFF0E0D0B).copy(alpha = 0.26f)
                        )
                    } else {
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.24f),
                            0.55f to Color(0xFF151310).copy(alpha = 0.56f),
                            1.0f to Color(0xFF0E0D0B).copy(alpha = 0.88f)
                        )
                    }
                )
        )

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                VinylTurntableSkin(
                    track = track,
                    isPlaying = playbackState.isPlaying,
                    seekState = seekState,
                    vinylFinish = prefs.vinylFinish,
                    accentColor = foregroundTint,
                    isLandscape = true,
                    landscapeFullDisc = prefs.vinylLandscapeFullDisc,
                    reduceAnimation = prefs.reduceAnimation,
                    reduceDynamicBlur = prefs.reduceDynamicBlur,
                    spinCoverArt = prefs.spinCoverArt,
                    vinylCoverDynamicBlur = prefs.vinylCoverDynamicBlur,
                    prevTrack = prevTrack,
                    nextTrack = nextTrack,
                    swipeState = vinylSwipeState,
                    sharedKey = sharedKey,
                    sheetRootCoords = sheetRootCoords,
                    configKey = expectedSlotConfigKey,
                    allowSlotMeasurement = allowSlotMeasurement,
                    onTargetArtworkMeasured = onTargetArtworkMeasured,
                    targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                    onLongPressArtwork = onOpenLayoutPicker,
                    modifier = Modifier
                        .weight(0.47f)
                        .fillMaxHeight()
                )

                Column(
                    modifier = Modifier
                        .weight(0.53f)
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 10.dp, end = 24.dp, top = 6.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // Subtle top centered grabber pill
                    Box(
                        modifier = headerModifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(foregroundTint.copy(alpha = 0.42f))
                                .clickable { onBack() }
                                .testTag("now_playing_back_btn")
                        )
                    }

                    // Metadata + 6-button horizontal ambient-tinted glass row + spec + ambient volume bar
                    Column(
                        modifier = controlsModifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = foregroundTint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                style = MaterialTheme.typography.bodyLarge,
                                color = foregroundTint.copy(alpha = 0.80f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (!prefs.hideSongStatus) {
                                Text(
                                    text = playingFromText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = foregroundTint.copy(alpha = 0.70f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            QuickLyricsRhythmPill(
                                lyricsDoc = lyricsDoc,
                                positionMs = playbackState.positionMs,
                                positionFlow = positionFlow,
                                isPlaying = playbackState.isPlaying,
                                reduceAnimation = prefs.reduceAnimation,
                                animationStyle = prefs.lyricsAnimationStyle,
                                fallbackLabel = "Lyrics not available",
                                accentColor = foregroundTint,
                                textColor = foregroundTint,
                                onClick = onOpenLyrics
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val repeatIcon = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
                            val repeatActive = playbackState.repeatMode != RepeatModeState.OFF
                            val canToggleVideo = track.canPlayVideoMode && !playbackState.isCurrentTrackArtTrackOnly
                            val isVideoActive = playbackState.isVideoModeActive
                            VinylGlassCircleButton(
                                icon = repeatIcon,
                                contentDescription = repeatModeContentDescription(playbackState.repeatMode),
                                onClick = onCycleRepeat,
                                tintColor = foregroundTint,
                                iconTint = if (repeatActive) accent else foregroundTint,
                                isActive = repeatActive,
                                tag = "now_playing_repeat_btn"
                            )
                            VinylGlassCircleButton(
                                icon = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "Play or pause",
                                onClick = onTogglePlayPause,
                                tintColor = foregroundTint,
                                tag = "now_playing_play_pause"
                            )
                            if (canToggleVideo) {
                                VinylGlassCircleButton(
                                    icon = if (isVideoActive) Icons.Filled.MusicNote else Icons.Filled.OndemandVideo,
                                    contentDescription = audioVideoSwitchContentDescription(canToggleVideo, isVideoActive),
                                    onClick = onToggleVideoMode,
                                    tintColor = foregroundTint,
                                    iconTint = if (isVideoActive) accent else foregroundTint,
                                    enabled = true,
                                    isActive = isVideoActive,
                                    isLoading = playbackState.isLoadingVideo,
                                    tag = "now_playing_av_switch_btn"
                                )
                            }
                            val isOnlineVinylLand = track.isResolvableOnlineTrack || track.sourceType != SourceType.LOCAL
                            VinylGlassCircleButton(
                                icon = if (isOnlineVinylLand) {
                                    if (track.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                                } else {
                                    if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                                },
                                contentDescription = if (isOnlineVinylLand) "Like track" else "Favorite track",
                                onClick = onToggleLike,
                                tintColor = foregroundTint,
                                iconTint = if (track.isLiked) accent else foregroundTint,
                                isActive = track.isLiked
                            )
                            VinylGlassCircleButton(
                                icon = Icons.Filled.MoreHoriz,
                                contentDescription = "More options",
                                onClick = onOpenMoreMenu,
                                tintColor = foregroundTint,
                                tag = "now_playing_more_btn"
                            )
                            VinylGlassCircleButton(
                                icon = Icons.Filled.ScreenRotation,
                                contentDescription = "Toggle orientation",
                                onClick = toggleOrientation,
                                tintColor = foregroundTint
                            )
                        }

                        if (prefs.showStatsForNerds) {
                            Text(
                                text = audioSpecLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = foregroundTint.copy(alpha = 0.72f),
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onOpenPipelineInspector() }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }

                        if (prefs.showNowPlayingVolumeSlider) {
                            SlimVolumeBar(
                                volumePercent = playbackState.volumePercent,
                                accentColor = foregroundTint,
                                trackColor = foregroundTint.copy(alpha = 0.20f),
                                onVolumeChange = onSetVolumePercent
                            )
                        }
                    }

                    // Bottom utility icons (Lyrics | Headphones | Queue)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onOpenLyrics,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("open_lyrics_btn")
                        ) {
                            Icon(Icons.Filled.Lyrics, contentDescription = "Lyrics", tint = foregroundTint.copy(alpha = 0.86f))
                        }
                        IconButton(
                            onClick = onOpenAudioOutput,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_pipeline_badge")
                        ) {
                            Icon(Icons.Filled.Headphones, contentDescription = "Audio output", tint = foregroundTint.copy(alpha = 0.86f))
                        }
                        if (onOpenVoiceCommand != null) {
                            IconButton(
                                onClick = onOpenVoiceCommand,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_voice_btn")
                            ) {
                                Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.cd_voice_command), tint = foregroundTint.copy(alpha = 0.86f))
                            }
                        }
                        IconButton(
                            onClick = onOpenQueue,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_queue_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = foregroundTint.copy(alpha = 0.86f))
                        }
                    }
                }
            }
        } else {
            // Portrait Vinyl Skin matching reference screenshot
            Box(modifier = Modifier.fillMaxSize()) {
                // Upper full-bleed oversized turntable + J-bent tonearm spanning full canvas behind controls
                VinylTurntableSkin(
                    track = track,
                    isPlaying = playbackState.isPlaying,
                    seekState = seekState,
                    vinylFinish = prefs.vinylFinish,
                    accentColor = foregroundTint,
                    isLandscape = false,
                    landscapeFullDisc = false,
                    reduceAnimation = prefs.reduceAnimation,
                    reduceDynamicBlur = prefs.reduceDynamicBlur,
                    spinCoverArt = prefs.spinCoverArt,
                    vinylCoverDynamicBlur = prefs.vinylCoverDynamicBlur,
                    prevTrack = prevTrack,
                    nextTrack = nextTrack,
                    swipeState = vinylSwipeState,
                    sharedKey = sharedKey,
                    sheetRootCoords = sheetRootCoords,
                    configKey = expectedSlotConfigKey,
                    allowSlotMeasurement = allowSlotMeasurement,
                    onTargetArtworkMeasured = onTargetArtworkMeasured,
                    targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                    onLongPressArtwork = onOpenLayoutPicker,
                    modifier = Modifier.fillMaxSize()
                )

                // Subtle centered top grabber pill inside status bar safe area
                Box(
                    modifier = headerModifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 6.dp)
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(foregroundTint.copy(alpha = 0.42f))
                        .clickable { onBack() }
                        .testTag("now_playing_back_btn")
                )

                if (prefs.bestPartButton) {
                    BestPartArtworkButton(
                        onClick = { onSeekToMs(bestPartPosMs) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 12.dp, end = 14.dp)
                    )
                }

                // Bottom metadata + right vertical 6-button stack + spec + ambient volume + bottom 3 icons
                Column(
                    modifier = controlsModifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(bottom = 6.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            AnimatedContent(
                                targetState = track.id,
                                transitionSpec = {
                                    val dur = if (prefs.reduceAnimation) 0 else 280
                                    fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                                },
                                label = "vinyl_portrait_meta"
                            ) { _ ->
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                        color = foregroundTint,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = foregroundTint.copy(alpha = 0.80f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!prefs.hideSongStatus) {
                                        Text(
                                            text = playingFromText,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = foregroundTint.copy(alpha = 0.70f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                            QuickLyricsRhythmPill(
                                lyricsDoc = lyricsDoc,
                                positionMs = playbackState.positionMs,
                                positionFlow = positionFlow,
                                isPlaying = playbackState.isPlaying,
                                reduceAnimation = prefs.reduceAnimation,
                                animationStyle = prefs.lyricsAnimationStyle,
                                fallbackLabel = "Lyrics not available",
                                accentColor = foregroundTint,
                                textColor = foregroundTint,
                                onClick = onOpenLyrics
                            )
                        }

                        // Right-side vertical circular ambient-tinted glass button stack (6 buttons)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            VinylGlassCircleButton(
                                icon = Icons.Filled.ScreenRotation,
                                contentDescription = "Toggle orientation",
                                onClick = toggleOrientation,
                                tintColor = foregroundTint
                            )
                            VinylGlassCircleButton(
                                icon = Icons.Filled.MoreHoriz,
                                contentDescription = "More options",
                                onClick = onOpenMoreMenu,
                                tintColor = foregroundTint,
                                tag = "now_playing_more_btn"
                            )
                            val isOnlineVinylPort = track.isResolvableOnlineTrack || track.sourceType != SourceType.LOCAL
                            VinylGlassCircleButton(
                                icon = if (isOnlineVinylPort) {
                                    if (track.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                                } else {
                                    if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                                },
                                contentDescription = if (isOnlineVinylPort) "Like track" else "Favorite track",
                                onClick = onToggleLike,
                                tintColor = foregroundTint,
                                iconTint = if (track.isLiked) accent else foregroundTint,
                                isActive = track.isLiked
                            )
                            val repeatIcon = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
                            val repeatActive = playbackState.repeatMode != RepeatModeState.OFF
                            val canToggleVideo = track.canPlayVideoMode && !playbackState.isCurrentTrackArtTrackOnly
                            val isVideoActive = playbackState.isVideoModeActive
                            VinylGlassCircleButton(
                                icon = repeatIcon,
                                contentDescription = repeatModeContentDescription(playbackState.repeatMode),
                                onClick = onCycleRepeat,
                                tintColor = foregroundTint,
                                iconTint = if (repeatActive) accent else foregroundTint,
                                isActive = repeatActive,
                                tag = "now_playing_repeat_btn"
                            )
                            VinylGlassCircleButton(
                                icon = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "Play or pause",
                                onClick = onTogglePlayPause,
                                tintColor = foregroundTint,
                                tag = "now_playing_play_pause"
                            )
                            if (canToggleVideo) {
                                VinylGlassCircleButton(
                                    icon = if (isVideoActive) Icons.Filled.MusicNote else Icons.Filled.OndemandVideo,
                                    contentDescription = audioVideoSwitchContentDescription(canToggleVideo, isVideoActive),
                                    onClick = onToggleVideoMode,
                                    tintColor = foregroundTint,
                                    iconTint = if (isVideoActive) accent else foregroundTint,
                                    enabled = true,
                                    isActive = isVideoActive,
                                    isLoading = playbackState.isLoadingVideo,
                                    tag = "now_playing_av_switch_btn"
                                )
                            }
                        }
                    }

                    if (prefs.showStatsForNerds) {
                        Text(
                            text = audioSpecLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = foregroundTint.copy(alpha = 0.72f),
                            modifier = Modifier
                                .align(Alignment.CenterHorizontally)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onOpenPipelineInspector() }
                                .padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }

                    if (prefs.showNowPlayingVolumeSlider) {
                        SlimVolumeBar(
                            volumePercent = playbackState.volumePercent,
                            accentColor = foregroundTint,
                            trackColor = foregroundTint.copy(alpha = 0.20f),
                            onVolumeChange = onSetVolumePercent
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onOpenLyrics,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("open_lyrics_btn")
                            ) {
                                Icon(Icons.Filled.Lyrics, contentDescription = "Lyrics", tint = foregroundTint.copy(alpha = 0.86f))
                            }
                            IconButton(
                                onClick = onOpenAudioOutput,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_pipeline_badge")
                            ) {
                                Icon(Icons.Filled.Headphones, contentDescription = "Audio output", tint = foregroundTint.copy(alpha = 0.86f))
                            }
                            if (onOpenVoiceCommand != null) {
                                IconButton(
                                    onClick = onOpenVoiceCommand,
                                    modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_voice_btn")
                                ) {
                                    Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.cd_voice_command), tint = foregroundTint.copy(alpha = 0.86f))
                                }
                            }
                            IconButton(
                                onClick = onOpenQueue,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_queue_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = foregroundTint.copy(alpha = 0.86f))
                            }
                        }
                        Text(
                            text = pipelineState.outputStage.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = foregroundTint.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeakerNowPlayingSkin(
    track: Track,
    prevTrack: Track?,
    nextTrack: Track?,
    swipeDirection: Int,
    coverSlideState: CoverSlideState,
    playbackState: PlaybackUiState,
    positionFlow: StateFlow<Long>? = null,
    pipelineState: AudioPipelineState,
    prefs: UserPreferences,
    lyricsDoc: LyricsDocument?,
    seekState: SmoothSeekState,
    palette: AmbientPalette,
    foregroundTint: Color,
    isLandscape: Boolean,
    sharedKey: String?,
    headerModifier: Modifier,
    controlsModifier: Modifier,
    sheetRootCoords: LayoutCoordinates? = null,
    expectedSlotConfigKey: String = "",
    allowSlotMeasurement: Boolean = true,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    onBack: () -> Unit,
    onOpenLayoutPicker: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onOpenLyrics: () -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onOpenAudioOutput: () -> Unit = onOpenPipelineInspector,
    onOpenVoiceCommand: (() -> Unit)? = null,
    onOpenQueue: () -> Unit,
    onSeekToMs: (Long) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onToggleVideoMode: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleLike: () -> Unit,
    onSetVolumePercent: (Int) -> Unit
) {
    val context = LocalContext.current
    val accent = palette.vibrant
    val bitratePart = if (track.bitrateKbps > 0) " • ${track.bitrateKbps} kbps" else ""
    val sampleKhz = if (track.sampleRateHz % 1000 == 0) {
        "${track.sampleRateHz / 1000} kHz"
    } else {
        String.format(java.util.Locale.US, "%.1f kHz", track.sampleRateHz / 1000f)
    }
    val audioSpecLabel = "${track.codec.label} • ${track.bitDepth}-bit • $sampleKhz$bitratePart • ${if (track.channels == 1) "Mono" else "Stereo"}"
    val bestPartPosMs = remember(lyricsDoc, seekState.durationMs, track.id) {
        estimateBestPartPositionMs(lyricsDoc, seekState.durationMs)
    }

    val toggleOrientation: () -> Unit = {
        val activity = context as? Activity
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    Box(modifier = Modifier.fillMaxSize().testTag("speaker_skin")) {
        // Subtle studio dark wash preserving dynamic album ambient tint
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to Color.Black.copy(alpha = 0.06f),
                        0.55f to palette.deepMuted.copy(alpha = 0.18f),
                        1.0f to Color(0xFF0A090B).copy(alpha = 0.34f)
                    )
                )
        )

        if (isLandscape) {
            Row(
                modifier = Modifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SpeakerWooferSkin(
                    track = track,
                    prevTrack = prevTrack,
                    nextTrack = nextTrack,
                    swipeDirection = swipeDirection,
                    coverSlideState = coverSlideState,
                    design = prefs.speakerDesign,
                    ambientPalette = palette,
                    isPlaying = playbackState.isPlaying,
                    seekState = seekState,
                    reduceAnimation = prefs.reduceAnimation,
                    isLandscape = true,
                    sharedKey = sharedKey,
                    sheetRootCoords = sheetRootCoords,
                    configKey = expectedSlotConfigKey,
                    allowSlotMeasurement = allowSlotMeasurement,
                    onTargetArtworkMeasured = onTargetArtworkMeasured,
                    targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                    onLongPressArtwork = onOpenLayoutPicker,
                    modifier = Modifier
                        .weight(0.48f)
                        .fillMaxHeight()
                )
                Column(
                    modifier = Modifier
                        .weight(0.52f)
                        .fillMaxHeight()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(start = 10.dp, end = 24.dp, top = 6.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Box(
                        modifier = headerModifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .width(38.dp)
                                .height(4.dp)
                                .clip(CircleShape)
                                .background(foregroundTint.copy(alpha = 0.42f))
                                .clickable { onBack() }
                                .testTag("now_playing_back_btn")
                        )
                    }

                    Column(
                        modifier = controlsModifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = foregroundTint,
                                maxLines = 1,
                                modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                            )
                            Text(
                                text = track.artist.uppercase(java.util.Locale.US),
                                style = MaterialTheme.typography.bodyMedium.copy(letterSpacing = 0.6.sp),
                                color = foregroundTint.copy(alpha = 0.78f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            QuickLyricsRhythmPill(
                                lyricsDoc = lyricsDoc,
                                positionMs = playbackState.positionMs,
                                positionFlow = positionFlow,
                                isPlaying = playbackState.isPlaying,
                                reduceAnimation = prefs.reduceAnimation,
                                animationStyle = prefs.lyricsAnimationStyle,
                                fallbackLabel = "Lyrics not available",
                                accentColor = foregroundTint,
                                textColor = foregroundTint,
                                onClick = onOpenLyrics
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val repeatIcon = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
                            val repeatActive = playbackState.repeatMode != RepeatModeState.OFF
                            VinylGlassCircleButton(
                                icon = Icons.Filled.ScreenRotation,
                                contentDescription = "Toggle orientation",
                                onClick = toggleOrientation,
                                tintColor = foregroundTint
                            )
                            VinylGlassCircleButton(
                                icon = Icons.Filled.MoreHoriz,
                                contentDescription = "More options",
                                onClick = onOpenMoreMenu,
                                tintColor = foregroundTint,
                                tag = "now_playing_more_btn"
                            )
                            val isOnlineSpeakerLand = track.isResolvableOnlineTrack || track.sourceType != SourceType.LOCAL
                            VinylGlassCircleButton(
                                icon = if (isOnlineSpeakerLand) {
                                    if (track.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                                } else {
                                    if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                                },
                                contentDescription = if (isOnlineSpeakerLand) "Like track" else "Favorite track",
                                onClick = onToggleLike,
                                tintColor = foregroundTint,
                                iconTint = if (track.isLiked) accent else foregroundTint,
                                isActive = track.isLiked
                            )
                            VinylGlassCircleButton(
                                icon = repeatIcon,
                                contentDescription = repeatModeContentDescription(playbackState.repeatMode),
                                onClick = onCycleRepeat,
                                tintColor = foregroundTint,
                                iconTint = if (repeatActive) accent else foregroundTint,
                                isActive = repeatActive,
                                tag = "now_playing_repeat_btn"
                            )
                            VinylGlassCircleButton(
                                icon = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "Play or pause",
                                onClick = onTogglePlayPause,
                                tintColor = foregroundTint,
                                tag = "now_playing_play_pause"
                            )
                            val canToggleVideo = track.canPlayVideoMode && !playbackState.isCurrentTrackArtTrackOnly
                            val isVideoActive = playbackState.isVideoModeActive
                            if (canToggleVideo) {
                                VinylGlassCircleButton(
                                    icon = if (isVideoActive) Icons.Filled.MusicNote else Icons.Filled.OndemandVideo,
                                    contentDescription = audioVideoSwitchContentDescription(canToggleVideo, isVideoActive),
                                    onClick = onToggleVideoMode,
                                    tintColor = foregroundTint,
                                    iconTint = if (isVideoActive) accent else foregroundTint,
                                    enabled = true,
                                    isActive = isVideoActive,
                                    isLoading = playbackState.isLoadingVideo,
                                    tag = "now_playing_av_switch_btn"
                                )
                            }
                        }

                        if (prefs.showStatsForNerds) {
                            Text(
                                text = audioSpecLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = foregroundTint.copy(alpha = 0.70f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier
                                    .align(Alignment.CenterHorizontally)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onOpenPipelineInspector() }
                                    .padding(horizontal = 8.dp, vertical = 2.dp)
                            )
                        }

                        if (prefs.showNowPlayingVolumeSlider) {
                            SlimVolumeBar(
                                volumePercent = playbackState.volumePercent,
                                accentColor = foregroundTint,
                                trackColor = foregroundTint.copy(alpha = 0.20f),
                                onVolumeChange = onSetVolumePercent
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onOpenLyrics,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("open_lyrics_btn")
                        ) {
                            Icon(Icons.Filled.Lyrics, contentDescription = "Lyrics", tint = foregroundTint.copy(alpha = 0.86f))
                        }
                        IconButton(
                            onClick = onOpenAudioOutput,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_pipeline_badge")
                        ) {
                            Icon(Icons.Filled.Headphones, contentDescription = "Audio output", tint = foregroundTint.copy(alpha = 0.86f))
                        }
                        if (onOpenVoiceCommand != null) {
                            IconButton(
                                onClick = onOpenVoiceCommand,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_voice_btn")
                            ) {
                                Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.cd_voice_command), tint = foregroundTint.copy(alpha = 0.86f))
                            }
                        }
                        IconButton(
                            onClick = onOpenQueue,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_queue_btn")
                        ) {
                            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = foregroundTint.copy(alpha = 0.86f))
                        }
                    }
                }
            }
        } else {
            // Portrait Speaker Skin matching the video reference 1:1
            Box(modifier = Modifier.fillMaxSize()) {
                SpeakerWooferSkin(
                    track = track,
                    prevTrack = prevTrack,
                    nextTrack = nextTrack,
                    swipeDirection = swipeDirection,
                    coverSlideState = coverSlideState,
                    design = prefs.speakerDesign,
                    ambientPalette = palette,
                    isPlaying = playbackState.isPlaying,
                    seekState = seekState,
                    reduceAnimation = prefs.reduceAnimation,
                    isLandscape = false,
                    sharedKey = sharedKey,
                    sheetRootCoords = sheetRootCoords,
                    configKey = expectedSlotConfigKey,
                    allowSlotMeasurement = allowSlotMeasurement,
                    onTargetArtworkMeasured = onTargetArtworkMeasured,
                    targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                    onLongPressArtwork = onOpenLayoutPicker,
                    modifier = Modifier.fillMaxSize()
                )

                // Subtle top centered grabber pill
                Box(
                    modifier = headerModifier
                        .align(Alignment.TopCenter)
                        .statusBarsPadding()
                        .padding(top = 6.dp)
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(foregroundTint.copy(alpha = 0.42f))
                        .clickable { onBack() }
                        .testTag("now_playing_back_btn")
                )

                if (prefs.bestPartButton) {
                    BestPartArtworkButton(
                        onClick = { onSeekToMs(bestPartPosMs) },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 12.dp, end = 14.dp)
                    )
                }

                // Bottom scrolling marquee title, artist, quick lyrics + right vertical button stack matching Vinyl/Poster
                Column(
                    modifier = controlsModifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(bottom = 6.dp)
                                .graphicsLayer {
                                    if (!prefs.reduceAnimation && (coverSlideState.isDragging || abs(coverSlideState.dragOffsetPx) > 0.5f)) {
                                        val w = coverSlideState.containerWidthPx.coerceAtLeast(1f)
                                        val frac = (coverSlideState.dragOffsetPx / w).coerceIn(-1f, 1f)
                                        translationX = coverSlideState.dragOffsetPx * 0.42f
                                        alpha = (1f - abs(frac) * 0.55f).coerceIn(0.35f, 1f)
                                    }
                                },
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            AnimatedContent(
                                targetState = track.id,
                                transitionSpec = {
                                    val dur = if (prefs.reduceAnimation) 0 else 280
                                    fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                                },
                                label = "speaker_portrait_meta"
                            ) { _ ->
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(
                                        text = track.title,
                                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                        color = foregroundTint,
                                        maxLines = 1,
                                        modifier = Modifier.basicMarquee(iterations = Int.MAX_VALUE)
                                    )
                                    Text(
                                        text = track.artist.uppercase(java.util.Locale.US),
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.Medium,
                                            letterSpacing = 0.6.sp
                                        ),
                                        color = foregroundTint.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            QuickLyricsRhythmPill(
                                lyricsDoc = lyricsDoc,
                                positionMs = playbackState.positionMs,
                                positionFlow = positionFlow,
                                isPlaying = playbackState.isPlaying,
                                reduceAnimation = prefs.reduceAnimation,
                                animationStyle = prefs.lyricsAnimationStyle,
                                fallbackLabel = "Lyrics not available",
                                accentColor = foregroundTint,
                                textColor = foregroundTint,
                                onClick = onOpenLyrics
                            )
                        }

                        // Right vertical rail aligned cleanly downward with other layouts (Vinyl / Poster)
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            val repeatIcon = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
                            val repeatActive = playbackState.repeatMode != RepeatModeState.OFF
                            VinylGlassCircleButton(
                                icon = Icons.Filled.ScreenRotation,
                                contentDescription = "Toggle orientation",
                                onClick = toggleOrientation,
                                tintColor = foregroundTint
                            )
                            VinylGlassCircleButton(
                                icon = Icons.Filled.MoreHoriz,
                                contentDescription = "More options",
                                onClick = onOpenMoreMenu,
                                tintColor = foregroundTint,
                                tag = "now_playing_more_btn"
                            )
                            val isOnlineSpeakerPort = track.isResolvableOnlineTrack || track.sourceType != SourceType.LOCAL
                            VinylGlassCircleButton(
                                icon = if (isOnlineSpeakerPort) {
                                    if (track.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                                } else {
                                    if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                                },
                                contentDescription = if (isOnlineSpeakerPort) "Like track" else "Favorite track",
                                onClick = onToggleLike,
                                tintColor = foregroundTint,
                                iconTint = if (track.isLiked) accent else foregroundTint,
                                isActive = track.isLiked
                            )
                            VinylGlassCircleButton(
                                icon = repeatIcon,
                                contentDescription = repeatModeContentDescription(playbackState.repeatMode),
                                onClick = onCycleRepeat,
                                tintColor = foregroundTint,
                                iconTint = if (repeatActive) accent else foregroundTint,
                                isActive = repeatActive,
                                tag = "now_playing_repeat_btn"
                            )
                            VinylGlassCircleButton(
                                icon = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                                contentDescription = "Play or pause",
                                onClick = onTogglePlayPause,
                                tintColor = foregroundTint,
                                tag = "now_playing_play_pause"
                            )
                            val canToggleVideo = track.canPlayVideoMode && !playbackState.isCurrentTrackArtTrackOnly
                            val isVideoActive = playbackState.isVideoModeActive
                            if (canToggleVideo) {
                                VinylGlassCircleButton(
                                    icon = if (isVideoActive) Icons.Filled.MusicNote else Icons.Filled.OndemandVideo,
                                    contentDescription = audioVideoSwitchContentDescription(canToggleVideo, isVideoActive),
                                    onClick = onToggleVideoMode,
                                    tintColor = foregroundTint,
                                    iconTint = if (isVideoActive) accent else foregroundTint,
                                    enabled = true,
                                    isActive = isVideoActive,
                                    isLoading = playbackState.isLoadingVideo,
                                    tag = "now_playing_av_switch_btn"
                                )
                            }
                        }
                    }

                    // Audio spec + Lossless tag centered just like the video reference
                    if (prefs.showStatsForNerds) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onOpenPipelineInspector() }
                                .padding(vertical = 2.dp)
                        ) {
                            Text(
                                text = audioSpecLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = foregroundTint.copy(alpha = 0.68f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (track.isLossless || track.isHiRes) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = if (track.isHiRes) "Hi-Res Lossless" else "Lossless",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = foregroundTint.copy(alpha = 0.86f)
                                )
                            }
                        }
                    }

                    if (prefs.showNowPlayingVolumeSlider) {
                        SlimVolumeBar(
                            volumePercent = playbackState.volumePercent,
                            accentColor = foregroundTint,
                            trackColor = foregroundTint.copy(alpha = 0.20f),
                            onVolumeChange = onSetVolumePercent
                        )
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = onOpenLyrics,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("open_lyrics_btn")
                            ) {
                                Icon(Icons.Filled.Lyrics, contentDescription = "Lyrics", tint = foregroundTint.copy(alpha = 0.86f))
                            }
                            IconButton(
                                onClick = onOpenAudioOutput,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_pipeline_badge")
                            ) {
                                Icon(Icons.Filled.Headphones, contentDescription = "Audio output", tint = foregroundTint.copy(alpha = 0.86f))
                            }
                            if (onOpenVoiceCommand != null) {
                                IconButton(
                                    onClick = onOpenVoiceCommand,
                                    modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_voice_btn")
                                ) {
                                    Icon(Icons.Filled.Mic, contentDescription = stringResource(R.string.cd_voice_command), tint = foregroundTint.copy(alpha = 0.86f))
                                }
                            }
                            IconButton(
                                onClick = onOpenQueue,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_queue_btn")
                            ) {
                                Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = "Queue", tint = foregroundTint.copy(alpha = 0.86f))
                            }
                        }
                        Text(
                            text = pipelineState.outputStage.detail,
                            style = MaterialTheme.typography.labelSmall,
                            color = foregroundTint.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun repeatModeContentDescription(mode: RepeatModeState): String = when (mode) {
    RepeatModeState.OFF -> stringResource(R.string.cd_repeat_off)
    RepeatModeState.ALL -> stringResource(R.string.cd_repeat_all)
    RepeatModeState.ONE -> stringResource(R.string.cd_repeat_one)
}

@Composable
private fun audioVideoSwitchContentDescription(canToggleVideo: Boolean, isVideoActive: Boolean): String = when {
    !canToggleVideo -> stringResource(R.string.cd_video_unavailable)
    isVideoActive -> stringResource(R.string.cd_exit_video_mode)
    else -> stringResource(R.string.cd_switch_to_video)
}

@Composable
private fun VinylGlassCircleButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    tintColor: Color = Color.White,
    iconTint: Color = tintColor,
    enabled: Boolean = true,
    isActive: Boolean = false,
    isLoading: Boolean = false,
    tag: String? = null
) {
    val containerColor = if (isActive) iconTint.copy(alpha = 0.22f) else tintColor.copy(alpha = 0.12f)
    val borderColor = if (isActive) iconTint.copy(alpha = 0.55f) else tintColor.copy(alpha = 0.14f)
    Surface(
        color = containerColor,
        border = BorderStroke(if (isActive) 1.dp else 0.6.dp, borderColor),
        shape = CircleShape,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(42.dp)
            .alpha(if (enabled || isLoading) 1f else 0.38f)
            .clip(CircleShape)
            .clickable(enabled = enabled && !isLoading) { onClick() }
            .let { m -> if (tag != null) m.testTag(tag) else m }
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isLoading) {
                CircularProgressIndicator(
                    color = iconTint,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(16.dp)
                )
            } else {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = iconTint,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun PosterNowPlayingSkin(
    track: Track,
    prevTrack: Track?,
    nextTrack: Track?,
    swipeDirection: Int,
    coverSlideState: CoverSlideState,
    playbackState: PlaybackUiState,
    positionFlow: StateFlow<Long>? = null,
    pipelineState: AudioPipelineState,
    prefs: UserPreferences,
    lyricsDoc: LyricsDocument?,
    seekState: SmoothSeekState,
    palette: AmbientPalette,
    foregroundTint: Color,
    playingFromText: String,
    isLandscape: Boolean,
    sharedKey: String?,
    headerModifier: Modifier,
    controlsModifier: Modifier,
    sheetRootCoords: LayoutCoordinates? = null,
    expectedSlotConfigKey: String = "",
    allowSlotMeasurement: Boolean = true,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    videoContent: (@Composable () -> Unit)? = null,
    onExitVideo: (() -> Unit)? = null,
    onSelectVideoQuality: ((VideoQualityOption) -> Unit)? = null,
    onBack: () -> Unit,
    onOpenLayoutPicker: () -> Unit,
    onOpenMoreMenu: () -> Unit,
    onOpenLyrics: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onOpenAudioOutput: () -> Unit = onOpenPipelineInspector,
    onOpenVoiceCommand: (() -> Unit)? = null,
    onOpenQueue: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onCycleRepeat: () -> Unit,
    onToggleVideoMode: () -> Unit,
    onToggleLike: () -> Unit,
    onSetVolumePercent: (Int) -> Unit
) {
    val context = LocalContext.current
    val accent = palette.vibrant
    val bitratePart = if (track.bitrateKbps > 0) " • ${track.bitrateKbps} kbps" else ""
    val sampleRateLabel = if (track.sampleRateHz % 1000 == 0) {
        "${track.sampleRateHz / 1000}.0 kHz"
    } else {
        String.format(java.util.Locale.US, "%.1f kHz", track.sampleRateHz / 1000f)
    }
    val audioSpecLabel = "${track.codec.label} • $sampleRateLabel$bitratePart • ${if (track.channels == 1) "Mono" else "Stereo"}"

    val toggleOrientation: () -> Unit = {
        val activity = context as? Activity
        activity?.requestedOrientation = if (isLandscape) {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        } else {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        }
    }

    if (isLandscape) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left ~44%: Full-bleed artwork with vertical sweeping curved edge and scrubber
            Box(
                modifier = Modifier
                    .weight(0.44f)
                    .fillMaxHeight()
            ) {
                PosterLandscapeArtworkPanel(
                    track = track,
                    seekState = seekState,
                    accentColor = foregroundTint,
                    reduceAnimation = prefs.reduceAnimation,
                    prevTrack = prevTrack,
                    nextTrack = nextTrack,
                    swipeDirection = swipeDirection,
                    coverSlideState = coverSlideState,
                    sharedKey = sharedKey,
                    sheetRootCoords = sheetRootCoords,
                    configKey = expectedSlotConfigKey,
                    allowSlotMeasurement = allowSlotMeasurement,
                    onTargetArtworkMeasured = onTargetArtworkMeasured,
                    targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                    onLongPressArtwork = onOpenLayoutPicker,
                    mediaContent = videoContent,
                    onExitVideo = onExitVideo,
                    availableVideoQualities = playbackState.availableVideoQualities,
                    activeVideoUri = playbackState.activeVideoUri,
                    activeVideoQualityLabel = playbackState.activeVideoShortLabel,
                    isAutoVideoQuality = playbackState.isAutoVideoQuality,
                    isLoadingVideoQualities = playbackState.isLoadingVideoQualities,
                    onSelectVideoQuality = onSelectVideoQuality,
                    onBestPartClick = if (prefs.bestPartButton) {
                        { onSeekToMs(estimateBestPartPositionMs(lyricsDoc, seekState.durationMs)) }
                    } else null,
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Right ~56%: Ambient dark panel with drag handle, metadata, karaoke lyrics, 6 horizontal controls, spec, volume & action bar
            Column(
                modifier = Modifier
                    .weight(0.56f)
                    .fillMaxHeight()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    // Subtle collapse grabber pill matching landscape reference
                    Box(
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .width(42.dp)
                            .height(24.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onBack() }
                            .testTag("poster_landscape_collapse_btn"),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        Box(
                            modifier = Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(foregroundTint.copy(alpha = 0.42f))
                        )
                    }

                    // Track metadata block
                    Column(
                        modifier = headerModifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                            color = foregroundTint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = foregroundTint.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!prefs.hideSongStatus) {
                            Text(
                                text = playingFromText,
                                style = MaterialTheme.typography.labelSmall,
                                color = foregroundTint.copy(alpha = 0.54f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Auto-resized Rise & Glow lyrics filling the safe area between metadata and controls
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 10.dp)
                        .clipToBounds(),
                    contentAlignment = Alignment.CenterStart
                ) {
                    PosterLyricsColumn(
                        track = track,
                        positionMs = if (positionFlow == null) seekState.displayPositionMs else 0L,
                        positionFlow = positionFlow,
                        lyricsDoc = lyricsDoc,
                        accentColor = accent,
                        onOpenFullLyrics = onOpenLyrics,
                        onSeekToMs = onSeekToMs,
                        isPlaying = playbackState.isPlaying,
                        reduceAnimation = prefs.reduceAnimation,
                        animationStyle = prefs.lyricsAnimationStyle,
                        maxVisibleLines = prefs.posterLyricsLineCount.coerceIn(1, 2),
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Controls block matching landscape reference
                Column(
                    modifier = controlsModifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val repeatIcon = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
                        val repeatActive = playbackState.repeatMode != RepeatModeState.OFF
                        val canToggleVideo = track.canPlayVideoMode && !playbackState.isCurrentTrackArtTrackOnly
                        val isVideoActive = playbackState.isVideoModeActive
                        VinylGlassCircleButton(
                            icon = repeatIcon,
                            contentDescription = repeatModeContentDescription(playbackState.repeatMode),
                            onClick = onCycleRepeat,
                            tintColor = foregroundTint,
                            iconTint = if (repeatActive) accent else foregroundTint,
                            isActive = repeatActive,
                            tag = "now_playing_repeat_btn"
                        )
                        VinylGlassCircleButton(
                            icon = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Play or pause",
                            onClick = onTogglePlayPause,
                            tintColor = foregroundTint,
                            tag = "now_playing_play_pause"
                        )
                        if (canToggleVideo) {
                            VinylGlassCircleButton(
                                icon = if (isVideoActive) Icons.Filled.MusicNote else Icons.Filled.OndemandVideo,
                                contentDescription = audioVideoSwitchContentDescription(canToggleVideo, isVideoActive),
                                onClick = onToggleVideoMode,
                                tintColor = foregroundTint,
                                iconTint = if (isVideoActive) accent else foregroundTint,
                                enabled = true,
                                isActive = isVideoActive,
                                isLoading = playbackState.isLoadingVideo,
                                tag = "now_playing_av_switch_btn"
                            )
                        }
                        val isOnlinePosterLand = track.isResolvableOnlineTrack || track.sourceType != SourceType.LOCAL
                        VinylGlassCircleButton(
                            icon = if (isOnlinePosterLand) {
                                if (track.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                            } else {
                                if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                            },
                            contentDescription = if (isOnlinePosterLand) "Like track" else "Favorite track",
                            onClick = onToggleLike,
                            tintColor = foregroundTint,
                            iconTint = if (track.isLiked) accent else foregroundTint,
                            isActive = track.isLiked,
                            tag = "now_playing_like_btn"
                        )
                        VinylGlassCircleButton(
                            icon = Icons.Filled.MoreHoriz,
                            contentDescription = "More options",
                            onClick = onOpenMoreMenu,
                            tintColor = foregroundTint,
                            tag = "now_playing_more_btn"
                        )
                        VinylGlassCircleButton(
                            icon = Icons.Filled.ScreenRotation,
                            contentDescription = "Rotate to portrait",
                            onClick = toggleOrientation,
                            tintColor = foregroundTint,
                            tag = "poster_rotate_button"
                        )
                    }

                    if (prefs.showStatsForNerds) {
                        Text(
                            text = audioSpecLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = foregroundTint.copy(alpha = 0.64f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .clickable { onOpenPipelineInspector() }
                                .padding(horizontal = 10.dp, vertical = 2.dp)
                                .testTag("poster_audio_spec_label")
                        )
                    }

                    if (prefs.showNowPlayingVolumeSlider) {
                        SlimVolumeBar(
                            volumePercent = playbackState.volumePercent,
                            accentColor = foregroundTint,
                            trackColor = foregroundTint.copy(alpha = 0.20f),
                            onVolumeChange = onSetVolumePercent
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onOpenLyrics,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("poster_lyrics_btn")
                        ) {
                            Icon(
                                Icons.Filled.Lyrics,
                                contentDescription = "Lyrics",
                                tint = foregroundTint.copy(alpha = 0.84f)
                            )
                        }
                        IconButton(
                            onClick = onOpenAudioOutput,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_pipeline_badge")
                        ) {
                            Icon(
                                Icons.Filled.Headphones,
                                contentDescription = "Audio output",
                                tint = foregroundTint.copy(alpha = 0.84f)
                            )
                        }
                        if (onOpenVoiceCommand != null) {
                            IconButton(
                                onClick = onOpenVoiceCommand,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_voice_btn")
                            ) {
                                Icon(
                                    Icons.Filled.Mic,
                                    contentDescription = stringResource(R.string.cd_voice_command),
                                    tint = foregroundTint.copy(alpha = 0.84f)
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenQueue,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_queue_btn")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = "Queue",
                                tint = foregroundTint.copy(alpha = 0.84f)
                            )
                        }
                    }
                }
            }
        }
    } else {
        // Portrait Poster Skin matching reference video:
        // Sweeping curved artwork (low-left to high-right), lyrics + metadata on left,
        // 6 frosted vertical buttons tucked cleanly under the raised curve on right.
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            // Compute exact overlap between the 0.56f header and 0.55f lower panel so portrait lyrics
            // always start strictly below the curved scrubber slider while buttons tuck into the notch.
            val lyricsTopClearance = (maxHeight * 0.11f + 10.dp).coerceAtLeast(16.dp)
            // Top curved full-bleed poster with curved scrubber hugging bottom edge
            PosterArtworkHeader(
                track = track,
                seekState = seekState,
                accentColor = foregroundTint,
                reduceAnimation = prefs.reduceAnimation,
                prevTrack = prevTrack,
                nextTrack = nextTrack,
                swipeDirection = swipeDirection,
                coverSlideState = coverSlideState,
                sharedKey = sharedKey,
                sheetRootCoords = sheetRootCoords,
                configKey = expectedSlotConfigKey,
                allowSlotMeasurement = allowSlotMeasurement,
                onTargetArtworkMeasured = onTargetArtworkMeasured,
                targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                onLongPressArtwork = onOpenLayoutPicker,
                showTitleOverlay = true,
                mediaContent = videoContent,
                onExitVideo = onExitVideo,
                availableVideoQualities = playbackState.availableVideoQualities,
                activeVideoUri = playbackState.activeVideoUri,
                activeVideoQualityLabel = playbackState.activeVideoShortLabel,
                isAutoVideoQuality = playbackState.isAutoVideoQuality,
                isLoadingVideoQualities = playbackState.isLoadingVideoQualities,
                onSelectVideoQuality = onSelectVideoQuality,
                onBestPartClick = if (prefs.bestPartButton) {
                    { onSeekToMs(estimateBestPartPositionMs(lyricsDoc, seekState.durationMs)) }
                } else null,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.56f)
            )

            // Lower ambient overlay: allows the right button rail to tuck gracefully into the raised curve notch
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .fillMaxHeight(0.55f)
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.Bottom
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Left column: auto-resized Rise & Glow lyrics kept strictly below the scrubber
                    // and to the left of the vertical frosted button rail.
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .padding(top = lyricsTopClearance, bottom = 10.dp)
                            .clipToBounds(),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        PosterLyricsColumn(
                            track = track,
                            positionMs = if (positionFlow == null) seekState.displayPositionMs else 0L,
                            positionFlow = positionFlow,
                            lyricsDoc = lyricsDoc,
                            accentColor = accent,
                            onOpenFullLyrics = onOpenLyrics,
                            onSeekToMs = onSeekToMs,
                            isPlaying = playbackState.isPlaying,
                            reduceAnimation = prefs.reduceAnimation,
                            animationStyle = prefs.lyricsAnimationStyle,
                            maxVisibleLines = prefs.posterLyricsLineCount.coerceIn(1, 2),
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Right vertical rail of 6 frosted circular buttons (Rotate at top -> Next at bottom)
                    Column(
                        modifier = controlsModifier.padding(bottom = 2.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.Bottom),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        VinylGlassCircleButton(
                            icon = Icons.Filled.ScreenRotation,
                            contentDescription = "Rotate to landscape",
                            onClick = toggleOrientation,
                            tintColor = foregroundTint,
                            tag = "poster_rotate_button"
                        )
                        VinylGlassCircleButton(
                            icon = Icons.Filled.MoreHoriz,
                            contentDescription = "More options",
                            onClick = onOpenMoreMenu,
                            tintColor = foregroundTint,
                            tag = "now_playing_more_btn"
                        )
                        val isOnlinePosterPort = track.isResolvableOnlineTrack || track.sourceType != SourceType.LOCAL
                        VinylGlassCircleButton(
                            icon = if (isOnlinePosterPort) {
                                if (track.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                            } else {
                                if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                            },
                            contentDescription = if (isOnlinePosterPort) "Like track" else "Favorite track",
                            onClick = onToggleLike,
                            tintColor = foregroundTint,
                            iconTint = if (track.isLiked) accent else foregroundTint,
                            isActive = track.isLiked,
                            tag = "now_playing_like_btn"
                        )
                        val repeatIcon = if (playbackState.repeatMode == RepeatModeState.ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat
                        val repeatActive = playbackState.repeatMode != RepeatModeState.OFF
                        val canToggleVideo = track.canPlayVideoMode && !playbackState.isCurrentTrackArtTrackOnly
                        val isVideoActive = playbackState.isVideoModeActive
                        VinylGlassCircleButton(
                            icon = repeatIcon,
                            contentDescription = repeatModeContentDescription(playbackState.repeatMode),
                            onClick = onCycleRepeat,
                            tintColor = foregroundTint,
                            iconTint = if (repeatActive) accent else foregroundTint,
                            isActive = repeatActive,
                            tag = "now_playing_repeat_btn"
                        )
                        VinylGlassCircleButton(
                            icon = if (playbackState.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Play or pause",
                            onClick = onTogglePlayPause,
                            tintColor = foregroundTint,
                            tag = "now_playing_play_pause"
                        )
                        if (canToggleVideo) {
                            VinylGlassCircleButton(
                                icon = if (isVideoActive) Icons.Filled.MusicNote else Icons.Filled.OndemandVideo,
                                contentDescription = audioVideoSwitchContentDescription(canToggleVideo, isVideoActive),
                                onClick = onToggleVideoMode,
                                tintColor = foregroundTint,
                                iconTint = if (isVideoActive) accent else foregroundTint,
                                enabled = true,
                                isActive = isVideoActive,
                                isLoading = playbackState.isLoadingVideo,
                                tag = "now_playing_av_switch_btn"
                            )
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))

                if (prefs.showStatsForNerds) {
                    Text(
                        text = audioSpecLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = foregroundTint.copy(alpha = 0.66f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { onOpenPipelineInspector() }
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                            .testTag("poster_audio_spec_label")
                    )
                }

                if (prefs.showNowPlayingVolumeSlider) {
                    SlimVolumeBar(
                        volumePercent = playbackState.volumePercent,
                        accentColor = foregroundTint,
                        trackColor = foregroundTint.copy(alpha = 0.20f),
                        onVolumeChange = onSetVolumePercent
                    )
                }

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(
                            onClick = onOpenLyrics,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("poster_lyrics_btn")
                        ) {
                            Icon(
                                Icons.Filled.Lyrics,
                                contentDescription = "Lyrics",
                                tint = foregroundTint.copy(alpha = 0.86f)
                            )
                        }
                        IconButton(
                            onClick = onOpenAudioOutput,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_pipeline_badge")
                        ) {
                            Icon(
                                Icons.Filled.Headphones,
                                contentDescription = "Audio output",
                                tint = foregroundTint.copy(alpha = 0.86f)
                            )
                        }
                        if (onOpenVoiceCommand != null) {
                            IconButton(
                                onClick = onOpenVoiceCommand,
                                modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_voice_btn")
                            ) {
                                Icon(
                                    Icons.Filled.Mic,
                                    contentDescription = stringResource(R.string.cd_voice_command),
                                    tint = foregroundTint.copy(alpha = 0.86f)
                                )
                            }
                        }
                        IconButton(
                            onClick = onOpenQueue,
                            modifier = Modifier.minimumInteractiveComponentSize().testTag("now_playing_queue_btn")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.QueueMusic,
                                contentDescription = "Queue",
                                tint = foregroundTint.copy(alpha = 0.86f)
                            )
                        }
                    }
                    Text(
                        text = pipelineState.outputStage.detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = foregroundTint.copy(alpha = 0.62f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Floating status-bar-safe top bar overlaid cleanly over top scrim
            TopNowPlayingBar(
                playingFromText = playingFromText,
                foregroundTint = foregroundTint,
                showSongStatus = !prefs.hideSongStatus,
                onBack = onBack,
                modifier = headerModifier
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }
    }
}

@Composable
private fun TopNowPlayingBar(
    playingFromText: String,
    foregroundTint: Color = Color.White,
    showSongStatus: Boolean = true,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Grabber pill matching screenshots
        Box(
            modifier = Modifier
                .width(38.dp)
                .height(4.dp)
                .clip(CircleShape)
                .background(foregroundTint.copy(alpha = 0.44f))
                .clickable { onBack() }
                .testTag("now_playing_back_btn")
        )
        if (showSongStatus) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = playingFromText,
                style = MaterialTheme.typography.labelSmall,
                color = foregroundTint.copy(alpha = 0.80f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

@Composable
private fun FloatingCircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    accent: Color,
    foregroundTint: Color,
    onClick: () -> Unit,
    isPrimary: Boolean = false,
    tag: String? = null
) {
    Surface(
        color = if (isPrimary) accent else foregroundTint.copy(alpha = 0.16f),
        shape = CircleShape,
        modifier = Modifier
            .size(if (isPrimary) 46.dp else 40.dp)
            .minimumInteractiveComponentSize()
            .clip(CircleShape)
            .clickable { onClick() }
            .let { m -> if (tag != null) m.testTag(tag) else m }
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (isPrimary) Color(0xFF14120E) else foregroundTint,
                modifier = Modifier.size(if (isPrimary) 24.dp else 19.dp)
            )
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PosterVideoSurface(
    track: Track,
    mediaController: MediaController,
    activeVideoUri: String?,
    isLoadingVideo: Boolean,
    modifier: Modifier = Modifier
) {
    fun playerHasVideoTrack(): Boolean =
        mediaController.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO) ||
            (mediaController.videoSize.width > 0 && mediaController.videoSize.height > 0)

    fun playerHasVideoSize(): Boolean =
        mediaController.videoSize.width > 0 && mediaController.videoSize.height > 0

    fun refreshPlayerVideoView(view: PlayerView?) {
        view ?: return
        view.videoSurfaceView?.let { surfaceView ->
            surfaceView.visibility = android.view.View.VISIBLE
            surfaceView.requestLayout()
            surfaceView.invalidate()
        }
        view.requestLayout()
        view.invalidate()
    }

    var hasVideoTrack by remember(mediaController, track.id, activeVideoUri) {
        mutableStateOf(playerHasVideoTrack())
    }
    var hasRenderedFrame by remember(mediaController, track.id, activeVideoUri) {
        mutableStateOf(
            playerHasVideoTrack() &&
                playerHasVideoSize() &&
                mediaController.playbackState != Player.STATE_IDLE
        )
    }
    var isBuffering by remember(mediaController, track.id, activeVideoUri) {
        mutableStateOf(mediaController.playbackState == Player.STATE_BUFFERING)
    }
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var timedOutWithoutVideo by remember(mediaController, track.id, activeVideoUri) {
        mutableStateOf(false)
    }
    var didRebindForCurrentVideo by remember(mediaController, track.id, activeVideoUri) {
        mutableStateOf(false)
    }

    fun syncFromPlayer(view: PlayerView? = playerViewRef) {
        val videoSelected = mediaController.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        val sizeValid = playerHasVideoSize()
        val state = mediaController.playbackState
        isBuffering = state == Player.STATE_BUFFERING
        if (videoSelected || sizeValid) {
            hasVideoTrack = true
            timedOutWithoutVideo = false
        }
        if ((videoSelected || sizeValid) && sizeValid && state != Player.STATE_IDLE) {
            hasRenderedFrame = true
            refreshPlayerVideoView(view)
        }
    }

    DisposableEffect(mediaController, track.id, activeVideoUri) {
        syncFromPlayer()
        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                if (tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)) {
                    hasVideoTrack = true
                    timedOutWithoutVideo = false
                    refreshPlayerVideoView(playerViewRef)
                    if (playerHasVideoSize() && mediaController.playbackState != Player.STATE_IDLE) {
                        hasRenderedFrame = true
                    }
                }
            }

            override fun onVideoSizeChanged(videoSize: VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    hasVideoTrack = true
                    timedOutWithoutVideo = false
                    if (mediaController.playbackState != Player.STATE_IDLE) {
                        hasRenderedFrame = true
                    }
                    refreshPlayerVideoView(playerViewRef)
                }
            }

            override fun onRenderedFirstFrame() {
                hasVideoTrack = true
                hasRenderedFrame = true
                timedOutWithoutVideo = false
                refreshPlayerVideoView(playerViewRef)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                isBuffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_READY || playbackState == Player.STATE_ENDED) {
                    syncFromPlayer()
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val itemUri = mediaItem?.localConfiguration?.uri?.toString()
                syncFromPlayer()
                val matchesActiveVideo = !activeVideoUri.isNullOrBlank() && itemUri == activeVideoUri
                if (!matchesActiveVideo && (!playerHasVideoTrack() || !playerHasVideoSize())) {
                    hasRenderedFrame = false
                }
            }
        }
        mediaController.addListener(listener)
        onDispose {
            mediaController.removeListener(listener)
        }
    }

    val showVideoLayer = hasRenderedFrame && !isLoadingVideo

    // MediaController over binder IPC can occasionally deliver track/videoSize state slightly after
    // surface attachment when switching skins into Video Mode. Poll briefly and rebind the TextureView
    // once if needed so video never stays hidden behind artwork.
    LaunchedEffect(mediaController, track.id, activeVideoUri, isLoadingVideo, showVideoLayer) {
        if (isLoadingVideo || showVideoLayer) return@LaunchedEffect
        var elapsedMs = 0L
        while (!showVideoLayer && elapsedMs < 12_000L) {
            syncFromPlayer()
            if (hasRenderedFrame) {
                refreshPlayerVideoView(playerViewRef)
                break
            }
            val currentUri = mediaController.currentMediaItem?.localConfiguration?.uri?.toString()
            val isOnVideoItem = !activeVideoUri.isNullOrBlank() && currentUri == activeVideoUri
            val isReady = mediaController.playbackState == Player.STATE_READY ||
                mediaController.playbackState == Player.STATE_ENDED
            if (!didRebindForCurrentVideo && (hasVideoTrack || isOnVideoItem) && isReady && elapsedMs >= 840L) {
                didRebindForCurrentVideo = true
                playerViewRef?.let { view ->
                    view.player = null
                    view.player = mediaController
                    refreshPlayerVideoView(view)
                }
            }
            // If playback is actively ready/playing with a selected video track for >1.2s, reveal the
            // video surface even if onRenderedFirstFrame was missed during skin transition.
            if (hasVideoTrack && isReady && elapsedMs >= 1_200L) {
                hasRenderedFrame = true
                refreshPlayerVideoView(playerViewRef)
                break
            }
            if (!hasVideoTrack && isReady && elapsedMs >= 8_000L) {
                timedOutWithoutVideo = true
                break
            }
            kotlinx.coroutines.delay(120L)
            elapsedMs += 120L
        }
    }

    val fallbackArtworkAlpha by animateFloatAsState(
        targetValue = if (showVideoLayer) 0f else 1f,
        animationSpec = tween(durationMillis = 220),
        label = "video_fallback_artwork_alpha"
    )

    Box(
        modifier = modifier
            .background(Color.Black)
            .testTag("poster_video_surface")
    ) {
        AndroidView(
            factory = { ctx ->
                (LayoutInflater.from(ctx).inflate(R.layout.poster_video_player_view, null, false) as PlayerView).apply {
                    player = mediaController
                    useController = false
                    artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_OFF
                    isClickable = false
                    isFocusable = false
                    keepScreenOn = true
                    setKeepContentOnPlayerReset(false)
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    playerViewRef = this
                    refreshPlayerVideoView(this)
                }
            },
            update = { view ->
                playerViewRef = view
                if (view.player !== mediaController) {
                    view.player = mediaController
                    refreshPlayerVideoView(view)
                } else if (hasVideoTrack || showVideoLayer) {
                    refreshPlayerVideoView(view)
                }
                view.useController = false
                view.artworkDisplayMode = PlayerView.ARTWORK_DISPLAY_MODE_OFF
                view.keepScreenOn = true
                view.setKeepContentOnPlayerReset(false)
            },
            onRelease = { view ->
                if (playerViewRef === view) playerViewRef = null
                view.player = null
            },
            modifier = Modifier.fillMaxSize()
        )

        if (fallbackArtworkAlpha > 0.01f) {
            ArtworkImage(
                artworkUri = track.artworkUri,
                contentDescription = "${track.title} artwork",
                preferHd = true,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = fallbackArtworkAlpha }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = fallbackArtworkAlpha }
                    .background(Color.Black.copy(alpha = 0.28f))
            )
        }

        if (isLoadingVideo || (isBuffering && !showVideoLayer)) {
            Surface(
                color = Color.Black.copy(alpha = 0.56f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("poster_video_loading_pill")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Loading video…",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White
                    )
                }
            }
        } else if (timedOutWithoutVideo && !showVideoLayer) {
            Surface(
                color = Color.Black.copy(alpha = 0.64f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier
                    .align(Alignment.Center)
                    .testTag("poster_video_unavailable_pill")
            ) {
                Text(
                    text = "No video frame available for this stream",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun NowPlayingMoreMenuOverlay(
    track: Track,
    prefs: UserPreferences,
    palette: AmbientPalette,
    isStoredOnDevice: Boolean,
    sleepTimerRemainingMs: Long?,
    backdropLayer: GraphicsLayer?,
    backdropCoordsProvider: (() -> LayoutCoordinates?)?,
    onDismiss: () -> Unit,
    onOpenLayoutPicker: () -> Unit,
    onOpenVinylAppearance: () -> Unit,
    onOpenSpeakerAppearance: () -> Unit = {},
    onEditTags: () -> Unit,
    onSearchCoverArt: () -> Unit,
    onShare: () -> Unit,
    onDownload: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCopyLog: () -> Unit,
    onRemoveFromLibrary: () -> Unit,
    onDeleteFromMobile: () -> Unit
) {
    // Transparent unblurred outer area so the Now Playing screen stays completely crisp behind the card
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassCard(
            cornerRadius = 24.dp,
            backdropLayer = backdropLayer,
            backdropCoordsProvider = backdropCoordsProvider,
            blurRadiusDp = 4.2.dp,
            fallbackBlurRadiusDp = 5.5.dp,
            waveAmpDp = 1.95.dp,
            accentTint = palette.dominant,
            isLightOverride = false,
            reduceAnimation = prefs.reduceAnimation,
            shadowElevation = 22.dp,
            modifier = Modifier
                .widthIn(min = 238.dp, max = 286.dp)
                .fillMaxWidth(0.78f)
                .heightIn(max = 580.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("now_playing_more_menu")
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(vertical = 8.dp)
            ) {
                MenuActionRow(
                    icon = Icons.Filled.Brush,
                    title = "Now Playing layout",
                    subtitle = prefs.nowPlayingSkin.label,
                    onClick = onOpenLayoutPicker
                )
                if (prefs.nowPlayingSkin == NowPlayingSkin.VINYL) {
                    MenuActionRow(
                        icon = Icons.Filled.Album,
                        title = "Vinyl appearance",
                        subtitle = prefs.vinylFinish.label,
                        onClick = onOpenVinylAppearance
                    )
                }
                if (prefs.nowPlayingSkin == NowPlayingSkin.SPEAKER) {
                    MenuActionRow(
                        icon = Icons.Filled.Speaker,
                        title = "Speaker design",
                        subtitle = prefs.speakerDesign.label,
                        onClick = onOpenSpeakerAppearance
                    )
                }
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 4.dp))
                MenuActionRow(
                    icon = Icons.Filled.Edit,
                    title = "Edit tag",
                    subtitle = "Tags & .LRC lyrics",
                    testTag = "more_menu_edit_tag",
                    onClick = onEditTags
                )
                MenuActionRow(
                    icon = Icons.Filled.ImageSearch,
                    title = "Search cover art",
                    subtitle = "YouTube Music online",
                    testTag = "more_menu_search_cover_art",
                    onClick = onSearchCoverArt
                )
                MenuActionRow(icon = Icons.Filled.Share, title = "Share", onClick = onShare)
                if (!isStoredOnDevice && track.sourceType != SourceType.LOCAL) {
                    MenuActionRow(icon = Icons.Filled.Download, title = "Download", onClick = onDownload)
                }
                MenuActionRow(icon = Icons.Filled.Shuffle, title = "Toggle shuffle", onClick = onToggleShuffle)
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 4.dp))
                MenuActionRow(
                    icon = Icons.Filled.Nightlight,
                    title = "Sleep timer",
                    subtitle = sleepTimerRemainingMs?.let { formatDuration(it) } ?: "Off",
                    onClick = onOpenSleepTimer
                )
                MenuActionRow(icon = Icons.Filled.BugReport, title = "Copy log", onClick = onCopyLog)
                HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(vertical = 4.dp))
                MenuActionRow(
                    icon = Icons.Filled.RemoveCircleOutline,
                    title = "Remove from library",
                    testTag = "more_menu_remove_library",
                    onClick = onRemoveFromLibrary
                )
                MenuActionRow(
                    icon = Icons.Filled.DeleteForever,
                    title = "Delete from mobile",
                    subtitle = if (isStoredOnDevice) null else "Online stream only",
                    tint = if (isStoredOnDevice) Color(0xFFFF7B7B) else Color.White.copy(alpha = 0.42f),
                    enabled = isStoredOnDevice,
                    testTag = "more_menu_delete_mobile",
                    onClick = onDeleteFromMobile
                )
            }
        }
    }
}

@Composable
private fun MenuActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    tint: Color = Color.White,
    enabled: Boolean = true,
    testTag: String? = null,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(
                if (enabled) Modifier.clickable { onClick() } else Modifier
            )
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .let { m -> if (testTag != null) m.testTag(testTag) else m },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = tint.copy(alpha = if (enabled) 0.90f else 0.45f),
            modifier = Modifier.size(19.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = tint.copy(alpha = if (enabled) 0.96f else 0.48f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = tint.copy(alpha = if (enabled) 0.62f else 0.36f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun NowPlayingQueueOverlay(
    queue: List<Track>,
    queueHistory: List<Track> = emptyList(),
    showQueueHistory: Boolean = false,
    currentIndex: Int,
    accentTint: Color? = null,
    reduceAnimation: Boolean = false,
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    onPrewarmVisibleTracks: (List<Track>) -> Unit = {},
    onSelectTrack: (Track) -> Unit,
    onDismiss: () -> Unit
) {
    val visibleHistory = remember(queueHistory, showQueueHistory) {
        if (showQueueHistory) queueHistory.takeLast(25) else emptyList()
    }
    val historyOffset = if (visibleHistory.isNotEmpty()) visibleHistory.size + 2 else 0
    val queueListState = rememberLazyListState(
        initialFirstVisibleItemIndex = (historyOffset + currentIndex.coerceAtLeast(0))
            .coerceIn(0, (historyOffset + queue.size - 1).coerceAtLeast(0))
    )
    LaunchedEffect(queue, visibleHistory, queueListState) {
        if (queue.isEmpty()) return@LaunchedEffect
        snapshotFlow {
            queueListState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                val queueIdx = info.index - historyOffset
                if (queueIdx >= 0) queue.getOrNull(queueIdx) else null
            }
        }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (visible.isNotEmpty()) {
                    onPrewarmVisibleTracks(visible)
                }
            }
    }

    val highlightAccent = accentTint ?: MaterialTheme.colorScheme.primary
    val primaryGlow = lerp(highlightAccent, Color.White, 0.14f)
    val secondaryGlow = lerp(MaterialTheme.colorScheme.primary, Color.White, 0.22f)

    // Full-screen frosted glass overlay matching the Voice Command layout
    Box(
        modifier = Modifier
            .fillMaxSize()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {}
            )
            .testTag("now_playing_queue_overlay")
    ) {
        if (backdropLayer != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        renderEffect = android.graphics.RenderEffect.createBlurEffect(
                            46f,
                            46f,
                            android.graphics.Shader.TileMode.CLAMP
                        ).asComposeRenderEffect()
                    }
                    .drawWithCache {
                        onDrawWithContent {
                            if (!backdropLayer.isReleased && backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                drawLayer(backdropLayer)
                            }
                        }
                    }
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.68f))
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.80f))
            )
        }

        // Ambient radial glows matching VoiceCommandOverlay
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(primaryGlow.copy(alpha = 0.22f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.58f),
                    radius = size.maxDimension * 0.54f
                ),
                center = Offset(size.width * 0.5f, size.height * 0.58f),
                radius = size.maxDimension * 0.54f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(secondaryGlow.copy(alpha = 0.12f), Color.Transparent),
                    center = Offset(size.width * 0.2f, size.height * 0.16f),
                    radius = size.maxDimension * 0.40f
                ),
                center = Offset(size.width * 0.2f, size.height * 0.16f),
                radius = size.maxDimension * 0.40f
            )
        }

        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Color.White) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 560.dp)
                    .align(Alignment.Center)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(horizontal = 20.dp, vertical = 14.dp)
            ) {
                // Header bar matching Voice Command layout
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .border(1.dp, primaryGlow.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                            .background(primaryGlow.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .background(primaryGlow, CircleShape)
                        )
                        Text(
                            text = "Up Next • ${queue.size}",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close queue",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                LazyColumn(
                    state = queueListState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (visibleHistory.isNotEmpty()) {
                        item(key = "history_header") {
                            Text(
                                text = stringResource(R.string.queue_history_header, visibleHistory.size),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White.copy(alpha = 0.62f),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                        items(
                            count = visibleHistory.size,
                            key = { idx -> "hist_${idx}_${visibleHistory[idx].id}" },
                            contentType = { "queue_history_track" }
                        ) { idx ->
                            val item = visibleHistory[idx]
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .clickable { onSelectTrack(item) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                ArtworkImage(
                                    artworkUri = item.artworkUri,
                                    contentDescription = item.title,
                                    targetSizePx = 128,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.title,
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = Color.White.copy(alpha = 0.72f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = item.artist,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.50f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        item(key = "now_playing_divider") {
                            HorizontalDivider(
                                color = Color.White.copy(alpha = 0.14f),
                                modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp)
                            )
                        }
                    }
                    items(
                        count = queue.size,
                        key = { idx -> "${idx}_${queue[idx].id}" },
                        contentType = { "queue_track" }
                    ) { idx ->
                        val item = queue[idx]
                        val isCurrent = idx == currentIndex
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(
                                    if (isCurrent) highlightAccent.copy(alpha = 0.24f)
                                    else Color.White.copy(alpha = 0.07f)
                                )
                                .border(
                                    width = if (isCurrent) 1.dp else 0.5.dp,
                                    color = if (isCurrent) primaryGlow.copy(alpha = 0.62f)
                                    else Color.White.copy(alpha = 0.10f),
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .clickable { onSelectTrack(item) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ArtworkImage(
                                artworkUri = item.artworkUri,
                                contentDescription = item.title,
                                targetSizePx = 128,
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    color = if (isCurrent) lerp(highlightAccent, Color.White, 0.45f) else Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = item.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.68f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (isCurrent) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .background(primaryGlow, CircleShape)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickLyricsRhythmPill(
    lyricsDoc: LyricsDocument?,
    positionMs: Long = 0L,
    positionFlow: StateFlow<Long>? = null,
    isPlaying: Boolean,
    reduceAnimation: Boolean,
    animationStyle: LyricsAnimationStyle = LyricsAnimationStyle.KARAOKE_GLOW,
    fallbackLabel: String,
    accentColor: Color,
    textColor: Color,
    onClick: () -> Unit
) {
    val livePositionMs = if (positionFlow != null) {
        positionFlow.collectAsStateWithLifecycle().value
    } else {
        positionMs
    }
    val smoothPositionMs = com.example.ui.components.rememberSmoothLyricsPositionMs(
        basePositionMs = livePositionMs,
        isPlaying = isPlaying,
        reduceAnimation = reduceAnimation
    )
    val lines = lyricsDoc?.lines.orEmpty()
    val bpm = lyricsDoc?.estimatedBpm ?: 104
    val effectivePos = smoothPositionMs + (lyricsDoc?.offsetMs ?: 0L)
    if (lines.isNotEmpty()) {
        val activeIdx = remember(lines, effectivePos) {
            lines.indexOfLast { it.timestampMs <= effectivePos }.coerceAtLeast(0)
        }
        val activeLineText = lines.getOrNull(activeIdx)?.text.orEmpty().trim()
        val textMeasurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val styleFontFamily = if (animationStyle == LyricsAnimationStyle.TYPEWRITER_FADE) {
            FontFamily.Serif
        } else {
            FontFamily.Default
        }
        val lineWeight = when (animationStyle) {
            LyricsAnimationStyle.TYPEWRITER_FADE -> FontWeight.Medium
            LyricsAnimationStyle.MINIMAL_FOCUS -> FontWeight.SemiBold
            LyricsAnimationStyle.SPRING_SLIDE -> FontWeight.ExtraBold
            LyricsAnimationStyle.KARAOKE_GLOW -> FontWeight.SemiBold
        }
        val lineTracking = if (animationStyle == LyricsAnimationStyle.TYPEWRITER_FADE) 0.4.sp else (-0.25).sp

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val availWidthPx = with(density) { (maxWidth - 2.dp).coerceAtLeast(48.dp).toPx() }
            val fittedSingleLineFontSizeSp = remember(
                activeLineText,
                availWidthPx,
                styleFontFamily,
                lineWeight,
                lineTracking
            ) {
                val words = activeLineText.split(Regex("\\s+")).filter { it.isNotBlank() }
                if (words.isEmpty()) {
                    24f
                } else {
                    val wordSpacingPx = with(density) { 5.dp.toPx() }
                    val minSp = 11f
                    val maxSp = 28f
                    fun fitsSingleLine(candidateSp: Float): Boolean {
                        val totalWordsW = words.sumOf { w ->
                            textMeasurer.measure(
                                text = w,
                                style = TextStyle(
                                    fontSize = candidateSp.sp,
                                    fontWeight = lineWeight,
                                    fontFamily = styleFontFamily,
                                    letterSpacing = lineTracking
                                ),
                                maxLines = 1,
                                softWrap = false
                            ).size.width.toDouble()
                        }.toFloat()
                        val totalSpacing = (words.size - 1).coerceAtLeast(0) * wordSpacingPx
                        return (totalWordsW + totalSpacing) <= availWidthPx * 0.96f
                    }
                    var lo = minSp
                    var hi = maxSp
                    var best = minSp
                    repeat(10) {
                        val mid = (lo + hi) * 0.5f
                        if (fitsSingleLine(mid)) {
                            best = mid
                            lo = mid
                        } else {
                            hi = mid
                        }
                    }
                    best
                }
            }

            TwoLineKaraokeLyricsView(
                lines = lines,
                effectivePosMs = effectivePos,
                accentColor = accentColor,
                textColor = textColor,
                reduceAnimation = reduceAnimation,
                baseFontSize = fittedSingleLineFontSizeSp.sp,
                animationStyle = animationStyle,
                isPosterHeroMode = false,
                singleLineMode = true,
                maxVisibleLines = 2,
                onOpenFullLyrics = onClick,
                modifier = Modifier.fillMaxWidth()
            )
        }
    } else {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .clickable { onClick() }
                .padding(vertical = 3.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RhythmCadenceBars(
                positionMs = effectivePos,
                bpm = bpm,
                isPlaying = isPlaying,
                accentColor = accentColor,
                secondaryColor = textColor.copy(alpha = 0.8f),
                reduceAnimation = reduceAnimation,
                beatOffsetMs = lyricsDoc?.beatOffsetMs ?: 0L,
                modifier = Modifier.size(width = 18.dp, height = 14.dp)
            )
            Text(
                text = if (lyricsDoc?.hasRealLyrics == false) "Offline Rhythm • $bpm BPM" else fallbackLabel,
                style = MaterialTheme.typography.bodyLarge,
                color = textColor.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "Open synced lyrics",
                tint = textColor.copy(alpha = 0.68f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun CachedAmbientBloomLayer(
    color: Color,
    alphaTop: Float,
    alphaMid: Float,
    alphaLow: Float,
    baseRadiusFraction: Float,
    useScreenBlend: Boolean,
    modifier: Modifier = Modifier
) {
    Spacer(
        modifier = modifier.drawWithCache {
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val radius = size.maxDimension * baseRadiusFraction
            val brush = if (radius > 1f) {
                if (alphaLow > 0f) {
                    Brush.radialGradient(
                        0.00f to color.copy(alpha = alphaTop),
                        0.38f to color.copy(alpha = alphaMid),
                        0.72f to color.copy(alpha = alphaLow),
                        1.00f to Color.Transparent,
                        center = center,
                        radius = radius
                    )
                } else {
                    Brush.radialGradient(
                        0.00f to color.copy(alpha = alphaTop),
                        0.46f to color.copy(alpha = alphaMid),
                        1.00f to Color.Transparent,
                        center = center,
                        radius = radius
                    )
                }
            } else null
            val blendMode = if (useScreenBlend) BlendMode.Screen else BlendMode.SrcOver
            onDrawBehind {
                if (brush != null) {
                    drawCircle(
                        brush = brush,
                        radius = radius,
                        center = center,
                        blendMode = blendMode
                    )
                }
            }
        }
    )
}

