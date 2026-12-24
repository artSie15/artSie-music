package com.example.ui.screens

import android.os.Build
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.Track
import com.example.data.model.VinylFinish
import com.example.ui.components.ArtworkCutShape
import com.example.ui.components.ArtworkImage
import com.example.ui.components.ArtworkVisualSlot
import com.example.ui.components.LocalAnimatedVisibilityScope
import com.example.ui.components.formatDuration
import com.example.ui.components.sharedArtworkBounds
import com.example.ui.theme.AmbientPalette
import com.example.ui.theme.rememberAmbientPalette
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/**
 * Shared physics & gesture coordinator between NowPlayingScreen's swipe detector
 * and VinylTurntableSkin's dual-record carousel and tonearm cueing animation.
 */
@Stable
class VinylSwipeState {
    var isDragging by mutableStateOf(false)
    var dragOffsetPx by mutableFloatStateOf(0f)
    var dragVelocityPxPerSec by mutableFloatStateOf(0f)
    var activeSlideSpanPx by mutableFloatStateOf(0f)
    var swipeDirection by mutableIntStateOf(1) // +1 = Next (swipe R->L), -1 = Prev (swipe L->R)
    var committedFromFraction by mutableFloatStateOf(0f)
    var committedVelocityFracPerSec by mutableFloatStateOf(0f)
    var committedTargetTrack by mutableStateOf<Track?>(null)
    var commitNonce by mutableIntStateOf(0)
        private set

    fun triggerTrackTransition(
        direction: Int,
        fromFraction: Float = 0f,
        velocityFracPerSec: Float = 0f,
        targetTrack: Track? = null
    ) {
        swipeDirection = if (direction >= 0) 1 else -1
        committedFromFraction = fromFraction.coerceIn(0f, 0.94f)
        committedVelocityFracPerSec = velocityFracPerSec.coerceIn(0f, 7.5f)
        committedTargetTrack = targetTrack
        commitNonce += 1
    }
}

data class VinylMotionFrame(
    val translationX: Float,
    val translationY: Float,
    val rotationDeg: Float,
    val scale: Float,
    val discAlpha: Float,
    val labelAlpha: Float,
    val labelScale: Float
)

/**
 * Computes natural curved trajectory, subtle rolling rotation, depth scale,
 * and smooth label crossfade values for a vinyl disc at normalized position [offsetFraction]:
 * - `-1f`: off-screen left
 * - `0f`: seated on the turntable spindle
 * - `+1f`: off-screen right
 */
fun computeVinylMotionFrame(
    offsetFraction: Float,
    slideSpanPx: Float,
    liftArcPx: Float
): VinylMotionFrame {
    val clamped = offsetFraction.coerceIn(-1.25f, 1.25f)
    val absT = abs(clamped).coerceIn(0f, 1.15f)
    val arcFactor = sin(absT.coerceAtMost(1f) * PI).toFloat()

    val translationX = clamped * slideSpanPx
    val translationY = -arcFactor * liftArcPx
    // Rolling rotation: moving left rotates CCW (-20 deg), moving right rotates CW (+20 deg)
    val rotationDeg = clamped * 20f
    val scale = 1f - 0.06f * absT.coerceAtMost(1f)
    val discAlpha = (1f - ((absT - 0.56f).coerceAtLeast(0f) / 0.44f) * 0.38f).coerceIn(0f, 1f)
    val labelAlpha = (1f - absT.coerceAtMost(1f) * 0.50f).coerceIn(0.32f, 1f)
    val labelScale = 1f - 0.045f * absT.coerceAtMost(1f)

    return VinylMotionFrame(
        translationX = translationX,
        translationY = translationY,
        rotationDeg = rotationDeg,
        scale = scale,
        discAlpha = discAlpha,
        labelAlpha = labelAlpha,
        labelScale = labelScale
    )
}

fun computeMotionBlurFactor(speedNormPerSec: Float): Float {
    return ((abs(speedNormPerSec) - 0.16f) / 2.25f).coerceIn(0f, 1f)
}

fun computeVinylSlideSpanPx(viewportWidthPx: Float, discSizePx: Float): Float {
    return maxOf(viewportWidthPx * 0.88f + discSizePx * 0.56f, discSizePx * 1.12f, 1f)
}

/**
 * Applies full 1:1 follow-the-finger movement when a target track exists,
 * and a velvety hyperbolic rubber-band resistance when pulling past the start/end of the queue.
 */
fun computeVinylBoundaryDragOffset(
    rawDragPx: Float,
    viewportWidthPx: Float,
    hasTarget: Boolean
): Float {
    return if (hasTarget) {
        val maxSpan = maxOf(viewportWidthPx * 1.35f, 420f)
        rawDragPx.coerceIn(-maxSpan, maxSpan)
    } else {
        val limit = maxOf(viewportWidthPx * 0.24f, 88f)
        val damped = rawDragPx / (1f + abs(rawDragPx) / limit)
        damped.coerceIn(-limit, limit)
    }
}

/**
 * Detects a stationary long-press on cover art / vinyl without consuming the initial pointer-down
 * event, so parent swipe-to-skip and vertical collapse drag detectors keep receiving every swipe.
 */
@Composable
internal fun Modifier.onCoverLongPressNonBlocking(
    vararg keys: Any?,
    shouldStartAt: (Offset) -> Boolean = { true },
    onLongPress: () -> Unit
): Modifier {
    val haptic = LocalHapticFeedback.current
    val currentShouldStart by rememberUpdatedState(shouldStartAt)
    val currentOnLongPress by rememberUpdatedState(onLongPress)
    return pointerInput(*keys) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = true)
            if (!currentShouldStart(down.position)) return@awaitEachGesture

            val touchSlop = viewConfiguration.touchSlop
            var aborted = false

            withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id }
                    if (change == null ||
                        !change.pressed ||
                        change.isConsumed ||
                        (change.position - down.position).getDistance() > touchSlop ||
                        event.changes.count { it.pressed } > 1
                    ) {
                        aborted = true
                        break
                    }
                }
            }

            if (!aborted) {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                currentOnLongPress()
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    if (!change.pressed) break
                }
            }
        }
    }
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun VinylTurntableSkin(
    track: Track,
    isPlaying: Boolean,
    seekState: SmoothSeekState,
    vinylFinish: VinylFinish,
    accentColor: Color,
    isLandscape: Boolean,
    landscapeFullDisc: Boolean,
    reduceAnimation: Boolean,
    reduceDynamicBlur: Boolean = false,
    spinCoverArt: Boolean = true,
    vinylCoverDynamicBlur: Boolean = true,
    prevTrack: Track? = null,
    nextTrack: Track? = null,
    swipeState: VinylSwipeState = remember { VinylSwipeState() },
    sharedKey: String? = null,
    sheetRootCoords: LayoutCoordinates? = null,
    configKey: String = "",
    allowSlotMeasurement: Boolean = true,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    onLongPressArtwork: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val rotationDegState = remember { mutableFloatStateOf(0f) }
    val glitterTimeSecState = remember { mutableFloatStateOf(0f) }
    var isDraggingStylus by remember { mutableStateOf(false) }

    // Dual-record carousel + physics transition state
    var settledTrack by remember { mutableStateOf(track) }
    var outgoingTrack by remember { mutableStateOf<Track?>(null) }
    var activeDirection by remember { mutableIntStateOf(1) }
    val transitionAnim = remember { Animatable(1f) }
    val armLiftAnim = remember { Animatable(if (isPlaying) 0f else 0.12f) }
    val armParkAnim = remember { Animatable(if (isPlaying) 0f else 1f) }
    var hasInitializedPlayState by remember { mutableStateOf(false) }
    // Dedicated scope/job keeps an in-flight slide alive when track.id catches up to settledTrack.id
    val transitionScope = rememberCoroutineScope()
    var transitionJob by remember { mutableStateOf<Job?>(null) }
    val latestIsPlaying by rememberUpdatedState(isPlaying)
    // Plain array ref avoids triggering recomposition on every spring frame while still driving draw-phase trails
    val motionSpeedNormRef = remember { floatArrayOf(0f) }

    // Clear any stale pending swipe state when leaving composition (e.g. rotation or skin switch)
    // so a future VinylTurntableSkin mount never transitions to an outdated target track.
    DisposableEffect(swipeState) {
        onDispose {
            transitionJob?.cancel()
            swipeState.isDragging = false
            swipeState.dragOffsetPx = 0f
            swipeState.dragVelocityPxPerSec = 0f
            swipeState.committedFromFraction = 0f
            swipeState.committedVelocityFracPerSec = 0f
            swipeState.committedTargetTrack = null
        }
    }

    // Smooth 60/120 fps platter rotation — read exclusively inside graphicsLayer/draw lambdas (zero recomposition!)
    LaunchedEffect(isPlaying, reduceAnimation) {
        if (!isPlaying || reduceAnimation) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = (ns - lastNs) / 1_000_000_000f
                    rotationDegState.floatValue = (rotationDegState.floatValue + dt * 36f) % 360f
                }
                lastNs = ns
            }
        }
    }

    // Live random-glitter sparkle clock — read strictly inside drawBehind for zero recomposition!
    LaunchedEffect(vinylFinish, reduceAnimation) {
        if (vinylFinish != VinylFinish.GLITTER || reduceAnimation) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    glitterTimeSecState.floatValue += dt
                }
                lastNs = ns
            }
        }
    }

    // Play/Pause tonearm choreography:
    // - Not playing: tonearm swings cleanly outside the black vinyl onto the rest clip
    // - Playing: tonearm swings in to the outer edge of the black vinyl (or active groove) and gently drops
    LaunchedEffect(isPlaying, reduceAnimation) {
        if (!hasInitializedPlayState) {
            hasInitializedPlayState = true
            armParkAnim.snapTo(if (isPlaying) 0f else 1f)
            armLiftAnim.snapTo(if (isPlaying) 0f else 0.12f)
            return@LaunchedEffect
        }
        if (reduceAnimation) {
            armParkAnim.snapTo(if (isPlaying) 0f else 1f)
            armLiftAnim.snapTo(if (isPlaying) 0f else 0.12f)
            return@LaunchedEffect
        }
        if (isPlaying) {
            // Lift off rest clip -> swing inward to black vinyl edge -> gentle stylus drop
            armLiftAnim.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 540f))
            armParkAnim.animateTo(0f, spring(dampingRatio = 0.82f, stiffness = 210f))
            armLiftAnim.animateTo(0f, spring(dampingRatio = 0.64f, stiffness = 175f))
        } else {
            // Lift off vinyl groove -> swing outward off record -> settle onto rest post
            armLiftAnim.animateTo(1f, spring(dampingRatio = 0.78f, stiffness = 540f))
            armParkAnim.animateTo(1f, spring(dampingRatio = 0.82f, stiffness = 210f))
            armLiftAnim.animateTo(0.12f, spring(dampingRatio = 0.68f, stiffness = 190f))
        }
    }

    // Orchestrates physics-based vinyl swap + tonearm lift & gentle drop.
    // The animation runs on transitionScope instead of directly inside LaunchedEffect so that
    // asynchronous track.id confirmation from the ViewModel NEVER cancels an in-flight slide
    // and leaves the vinyl stuck off-center.
    LaunchedEffect(swipeState.commitNonce, track.id) {
        val committedTarget = swipeState.committedTargetTrack
        val target = when {
            committedTarget != null && committedTarget.id != settledTrack.id -> committedTarget
            track.id != settledTrack.id -> track
            else -> null
        }

        if (target == null) {
            swipeState.committedTargetTrack = null
            swipeState.committedFromFraction = 0f
            swipeState.committedVelocityFracPerSec = 0f
            return@LaunchedEffect
        }

        val previous = settledTrack
        val nextDirection = swipeState.swipeDirection
        val startFrac = swipeState.committedFromFraction.coerceIn(0f, 0.94f)
        val initVel = swipeState.committedVelocityFracPerSec.coerceIn(0f, 7.5f)
        swipeState.committedFromFraction = 0f
        swipeState.committedVelocityFracPerSec = 0f
        swipeState.committedTargetTrack = null

        transitionJob?.cancel()
        transitionJob = transitionScope.launch {
            if (reduceAnimation) {
                activeDirection = nextDirection
                settledTrack = target
                outgoingTrack = null
                transitionAnim.snapTo(1f)
                swipeState.dragOffsetPx = 0f
                armLiftAnim.snapTo(if (latestIsPlaying) 0f else 0.12f)
                motionSpeedNormRef[0] = 0f
                return@launch
            }

            // Update direction, snap animation to drag handoff fraction, and swap slots atomically
            // so the incoming disc never flashes at 0f before sliding in.
            activeDirection = nextDirection
            transitionAnim.snapTo(startFrac)
            outgoingTrack = previous
            settledTrack = target
            swipeState.dragOffsetPx = 0f

            // Step 1: Tonearm lifts concurrently off the current groove
            val liftJob = launch {
                if (armLiftAnim.value < 0.92f) {
                    armLiftAnim.animateTo(
                        targetValue = 1f,
                        animationSpec = spring(dampingRatio = 0.78f, stiffness = 560f)
                    )
                }
            }

            // Step 2: Crisp critically-damped glide onto the spindle with zero horizontal bounce/overshoot
            val trackBlurVelocity = !reduceDynamicBlur
            var lastVal = startFrac
            var lastNs = if (trackBlurVelocity) System.nanoTime() else 0L
            var dropStarted = false
            transitionAnim.animateTo(
                targetValue = 1f,
                animationSpec = spring(
                    dampingRatio = 0.90f,
                    stiffness = 310f
                ),
                initialVelocity = initVel
            ) {
                if (trackBlurVelocity) {
                    val now = System.nanoTime()
                    val dt = ((now - lastNs) / 1_000_000_000f).coerceIn(0.004f, 0.05f)
                    val instSpeed = abs(value - lastVal) / dt
                    motionSpeedNormRef[0] = motionSpeedNormRef[0] * 0.45f + instSpeed * 0.55f
                    lastVal = value
                    lastNs = now
                }

                if (!dropStarted && value >= 0.74f) {
                    dropStarted = true
                    liftJob.cancel()
                    launch {
                        val restLift = if (latestIsPlaying) 0f else 0.12f
                        armLiftAnim.animateTo(
                            targetValue = restLift,
                            animationSpec = spring(dampingRatio = 0.64f, stiffness = 175f)
                        )
                    }
                }
            }

            motionSpeedNormRef[0] = 0f
            outgoingTrack = null
            transitionAnim.snapTo(1f)
            val finalRestLift = if (latestIsPlaying) 0f else 0.12f
            if (!dropStarted || abs(armLiftAnim.value - finalRestLift) > 0.01f) {
                liftJob.cancel()
                armLiftAnim.animateTo(
                    targetValue = finalRestLift,
                    animationSpec = spring(dampingRatio = 0.64f, stiffness = 175f)
                )
            }
        }
    }

    // Keep displayed disc cover art & metadata immediately synced when the same track updates
    // (e.g. async online artwork resolution, HD upgrades, tag edits, or manual cover art search).
    LaunchedEffect(track) {
        if (settledTrack.id == track.id && settledTrack != track) {
            settledTrack = track
        }
        val out = outgoingTrack
        if (out != null && out.id == track.id && out != track) {
            outgoingTrack = track
        }
    }

    // Recovery guard if a queued remote track fails to resolve after preview transition
    LaunchedEffect(settledTrack.id, track.id) {
        if (settledTrack.id != track.id) {
            delay(1800L)
            if (settledTrack.id != track.id) {
                transitionJob?.cancel()
                outgoingTrack = null
                settledTrack = track
                motionSpeedNormRef[0] = 0f
                swipeState.dragOffsetPx = 0f
                transitionAnim.snapTo(1f)
                armLiftAnim.animateTo(
                    if (latestIsPlaying) 0f else 0.12f,
                    spring(dampingRatio = 0.70f, stiffness = 200f)
                )
            }
        }
    }

    val (discColor, grooveTint, sheenColor) = vinylFinishColors(vinylFinish)

    val visScope = LocalAnimatedVisibilityScope.current
    val platterTransitionModifier = if (visScope != null && !reduceAnimation) {
        with(visScope) {
            Modifier.animateEnterExit(
                enter = fadeIn(tween(380, delayMillis = 60)) + scaleIn(
                    initialScale = 0.88f,
                    animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow)
                ),
                exit = fadeOut(tween(200)) + scaleOut(targetScale = 0.92f)
            )
        }
    } else Modifier

    BoxWithConstraints(
        modifier = modifier
            .testTag("vinyl_turntable_skin")
    ) {
        val showCropped = !isLandscape || !landscapeFullDisc
        val discSize = when {
            isLandscape && !landscapeFullDisc -> maxHeight * 1.16f
            isLandscape -> minOf(maxWidth * 0.86f, maxHeight * 0.94f)
            else -> minOf(maxWidth * 1.56f, maxHeight * 0.75f)
        }

        // Portrait: full-bleed oversized vinyl extending above status bar & cropped off left edge
        val discCenterX = if (showCropped) {
            if (isLandscape) maxWidth * 0.14f else maxWidth * 0.125f
        } else {
            maxWidth * 0.42f
        }
        val discCenterY = if (isLandscape) maxHeight * 0.50f else maxHeight * 0.285f

        val viewportWidthPx = with(density) { maxWidth.toPx() }
        val viewportHeightPx = with(density) { maxHeight.toPx() }
        val discSizePx = with(density) { discSize.toPx() }
        val centerXPx = with(density) { discCenterX.toPx() }
        val centerYPx = with(density) { discCenterY.toPx() }
        val slideSpanPx = remember(viewportWidthPx, discSizePx) {
            computeVinylSlideSpanPx(viewportWidthPx, discSizePx)
        }
        SideEffect {
            if (abs(swipeState.activeSlideSpanPx - slideSpanPx) > 0.5f) {
                swipeState.activeSlideSpanPx = slideSpanPx
            }
        }
        val liftArcPx = remember(density) { with(density) { 20.dp.toPx() } }
        val dragLiftThresholdPx = remember(density) { with(density) { 32.dp.toPx() } }

        // Coarse derived states: ONLY recompose when transition begins/ends or preview disc enters/exits!
        val isTransitionRunning by remember {
            derivedStateOf { transitionAnim.value < 0.998f && outgoingTrack != null }
        }
        val previewDirSign by remember(slideSpanPx, reduceAnimation) {
            derivedStateOf {
                if (isTransitionRunning || reduceAnimation) 0
                else {
                    val frac = (swipeState.dragOffsetPx / slideSpanPx).coerceIn(-1f, 1f)
                    when {
                        frac < -0.005f -> -1
                        frac > 0.005f -> 1
                        else -> 0
                    }
                }
            }
        }

        // Pure read providers evaluated inside graphicsLayer/draw phases for zero-recomposition 120fps sliding & spinning
        val spinDegProvider = remember { { rotationDegState.floatValue } }
        val glitterTimeProvider = remember { { glitterTimeSecState.floatValue } }
        val liveDragOffsetPxProvider = remember(reduceAnimation) {
            {
                if (!isTransitionRunning && !reduceAnimation) swipeState.dragOffsetPx else 0f
            }
        }
        val liveDragFracProvider = remember(slideSpanPx, reduceAnimation) {
            {
                val dx = if (!isTransitionRunning && !reduceAnimation) swipeState.dragOffsetPx else 0f
                (dx / slideSpanPx).coerceIn(-1f, 1f)
            }
        }
        val effectiveArmLiftProvider = remember(dragLiftThresholdPx, reduceAnimation) {
            {
                val dx = if (!isTransitionRunning && !reduceAnimation) swipeState.dragOffsetPx else 0f
                val dragLift = (abs(dx) / dragLiftThresholdPx).coerceIn(0f, 1f)
                maxOf(armLiftAnim.value, dragLift).coerceIn(0f, 1f)
            }
        }
        val blurFactorProvider = remember(slideSpanPx, reduceAnimation, reduceDynamicBlur) {
            {
                if (reduceAnimation || reduceDynamicBlur) 0f
                else {
                    val liveSpeedNorm = if (swipeState.isDragging) abs(swipeState.dragVelocityPxPerSec) / slideSpanPx else 0f
                    computeMotionBlurFactor(maxOf(motionSpeedNormRef[0], liveSpeedNorm * 0.55f))
                }
            }
        }
        val motionDirectionSignProvider = remember(reduceAnimation) {
            {
                when {
                    isTransitionRunning -> -activeDirection.toFloat()
                    !reduceAnimation && abs(swipeState.dragOffsetPx) > 1f -> sign(swipeState.dragOffsetPx)
                    else -> 0f
                }
            }
        }

        // Hold directly on the vinyl disc / cover art to switch Now Playing UI skin without blocking swipes
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onCoverLongPressNonBlocking(
                    centerXPx,
                    centerYPx,
                    discSizePx,
                    shouldStartAt = { pos ->
                        hypot(pos.x - centerXPx, pos.y - centerYPx) <= discSizePx * 0.495f
                    },
                    onLongPress = onLongPressArtwork
                )
        ) {
        // Keep active discs in stable track-ID-keyed slots so drag -> release -> settle
        // NEVER tears down or reloads ArtworkImage, blur layers, or cached vinyl textures!
        val previewTrack = if (!isTransitionRunning) {
            when {
                previewDirSign < 0 -> nextTrack
                previewDirSign > 0 -> prevTrack
                else -> null
            }
        } else {
            null
        }
        val outgoingOffsetFracProvider = remember(activeDirection) {
            {
                val p = transitionAnim.value
                if (activeDirection >= 0) -p else p
            }
        }
        val incomingOffsetFracProvider = remember(activeDirection) {
            {
                val p = transitionAnim.value
                if (activeDirection >= 0) 1f - p else -1f + p
            }
        }
        val previewOffsetFracProvider = remember(previewDirSign, slideSpanPx, reduceAnimation) {
            {
                val frac = liveDragFracProvider()
                if (previewDirSign < 0) 1f + frac else -1f + frac
            }
        }
        val canMeasureSettledDisc = allowSlotMeasurement &&
            !isTransitionRunning &&
            !swipeState.isDragging &&
            previewDirSign == 0

        val visibleSlots = buildList(2) {
            if (isTransitionRunning) {
                val out = outgoingTrack
                if (out != null && out.id != settledTrack.id) {
                    add(VinylDiscSlot(out, isPrimary = false, isOutgoing = true))
                }
                add(VinylDiscSlot(settledTrack, isPrimary = true, isOutgoing = false))
            } else {
                if (previewTrack != null && previewTrack.id != settledTrack.id) {
                    add(VinylDiscSlot(previewTrack, isPrimary = false, isOutgoing = false))
                }
                add(VinylDiscSlot(settledTrack, isPrimary = true, isOutgoing = false))
            }
        }

        visibleSlots.forEach { slot ->
            key(slot.track.id) {
                val slotOffsetProvider = when {
                    isTransitionRunning && slot.isOutgoing -> outgoingOffsetFracProvider
                    isTransitionRunning && slot.isPrimary -> incomingOffsetFracProvider
                    slot.isPrimary -> liveDragFracProvider
                    else -> previewOffsetFracProvider
                }
                VinylPlatterDisc(
                    discTrack = slot.track,
                    discSize = discSize,
                    discCenterX = discCenterX,
                    discCenterY = discCenterY,
                    slideSpanPx = slideSpanPx,
                    liftArcPx = liftArcPx,
                    offsetFracProvider = slotOffsetProvider,
                    spinDegProvider = spinDegProvider,
                    glitterTimeProvider = glitterTimeProvider,
                    vinylFinish = vinylFinish,
                    discColor = discColor,
                    grooveTint = grooveTint,
                    sheenColor = sheenColor,
                    isLandscape = isLandscape,
                    reduceAnimation = reduceAnimation,
                    reduceDynamicBlur = reduceDynamicBlur,
                    spinCoverArt = spinCoverArt,
                    vinylCoverDynamicBlur = vinylCoverDynamicBlur,
                    blurFactorProvider = blurFactorProvider,
                    motionDirectionSignProvider = motionDirectionSignProvider,
                    sharedKey = if (slot.isPrimary) sharedKey else null,
                    sheetRootCoords = if (slot.isPrimary) sheetRootCoords else null,
                    configKey = if (slot.isPrimary) configKey else "",
                    allowSlotMeasurement = slot.isPrimary && canMeasureSettledDisc,
                    onTargetArtworkMeasured = if (slot.isPrimary) onTargetArtworkMeasured else null,
                    targetArtworkAlphaProvider = if (slot.isPrimary) targetArtworkAlphaProvider else null,
                    platterModifier = if (slot.isPrimary) platterTransitionModifier else Modifier
                )
            }
        }

        val needleScrubberAlpha by animateFloatAsState(
            targetValue = if (isDraggingStylus) 1f else 0f,
            animationSpec = tween(durationMillis = if (isDraggingStylus) 110 else 200),
            label = "needle_scrubber_alpha"
        )

        // Precompute invariant tonearm geometry once per layout size instead of 3×24 trig binary searches every frame!
        val tonearmBase = remember(viewportWidthPx, viewportHeightPx, isLandscape, landscapeFullDisc) {
            computeTonearmBaseGeometry(
                width = viewportWidthPx,
                height = viewportHeightPx,
                isLandscape = isLandscape,
                landscapeFullDisc = landscapeFullDisc
            )
        }
        val reusableShadowPath = remember { Path() }
        val reusableArmPath = remember { Path() }
        val reusableHighlightPath = remember { Path() }
        val reusableLiftPath = remember { Path() }
        val reusableScrubberFullPath = remember { Path() }
        val reusableScrubberProgressPath = remember { Path() }

        // Redesigned Gimbal Base + Rest Clip + Smooth J-Curved Brushed Tonearm + Cartridge & Stylus Seek
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(track.id, seekState, isLandscape, landscapeFullDisc, isPlaying) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val liftNow = effectiveArmLiftProvider()
                        if (liftNow > 0.45f) return@awaitEachGesture
                        val parkNow = if (isDraggingStylus) 0f else armParkAnim.value.coerceIn(0f, 1f)
                        val w = size.width.toFloat()
                        val h = size.height.toFloat()
                        val base = computeTonearmBaseGeometry(
                            width = w,
                            height = h,
                            isLandscape = isLandscape,
                            landscapeFullDisc = landscapeFullDisc
                        )
                        val geom = buildTonearmGeometry(
                            base = base,
                            fraction = seekState.fraction,
                            parkFactor = parkNow,
                            armLift = liftNow,
                            densityScale = this.density
                        )

                        // Strictly respond ONLY within 56.dp of the headshell/stylus tip
                        // Touches anywhere else do NOT consume so horizontal swipe-to-skip & collapse work cleanly.
                        val distToStylus = hypot(down.position.x - geom.stylus.x, down.position.y - geom.stylus.y)
                        if (distToStylus > 56.dp.toPx()) {
                            return@awaitEachGesture
                        }

                        down.consume()
                        isDraggingStylus = true
                        seekState.startOrUpdateDrag(seekState.fraction)

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                seekState.finishDrag()
                                isDraggingStylus = false
                                break
                            }
                            if (change.positionChange() != Offset.Zero) {
                                change.consume()
                                val dx = change.position.x - geom.pivot.x
                                val dy = change.position.y - geom.pivot.y
                                val deg = (atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                                val normalized = ((deg - geom.playStartDeg) / (geom.playEndDeg - geom.playStartDeg)).coerceIn(0f, 1f)
                                seekState.startOrUpdateDrag(normalized)
                            }
                        }
                        isDraggingStylus = false
                    }
                }
                .testTag("vinyl_tonearm_canvas")
        ) {
            val effectiveArmLift = effectiveArmLiftProvider()
            val effectiveParkFactor = if (isDraggingStylus) 0f else armParkAnim.value.coerceIn(0f, 1f)
            val activeFraction = seekState.fraction
            val geom = buildTonearmGeometry(
                base = tonearmBase,
                fraction = activeFraction,
                parkFactor = effectiveParkFactor,
                armLift = effectiveArmLift,
                densityScale = density.density
            )
            val pivot = geom.pivot
            val curveAnchor = geom.curveAnchor
            val elbow = geom.elbow
            val headshellStart = geom.headshellStart
            val stylus = geom.stylus
            val mainDir = geom.mainDir
            val headDir = geom.headDir
            val headPerp = Offset(-headDir.y, headDir.x)
            val restPost = geom.restPost

            // 0. Tonearm Rest Post / Cradle (positioned cleanly outside the black vinyl rim)
            drawCircle(
                color = Color.Black.copy(alpha = 0.55f),
                radius = 11.dp.toPx(),
                center = restPost + Offset(2.dp.toPx(), 4.dp.toPx())
            )
            drawCircle(
                color = Color(0xFF191B20),
                radius = 9.5.dp.toPx(),
                center = restPost
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.14f),
                radius = 9.5.dp.toPx(),
                center = restPost,
                style = Stroke(width = 1.dp.toPx())
            )
            // Brushed metallic U-cradle clip around the rest shaft
            val cradlePerp = Offset(-geom.parkDir.y, geom.parkDir.x)
            drawLine(
                color = Color(0xFFA9B0BD),
                start = restPost - cradlePerp * 6.5.dp.toPx(),
                end = restPost + cradlePerp * 6.5.dp.toPx(),
                strokeWidth = 4.5.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = Color(0xFF2B2E36), radius = 3.2.dp.toPx(), center = restPost)

            // 1. Sculpted Dark Anodized Gimbal Mounting Plinth
            val plinthWidth = 44.dp.toPx()
            val plinthHeight = 80.dp.toPx()
            val plinthTopLeft = Offset(pivot.x - plinthWidth * 0.56f, pivot.y - plinthHeight * 0.36f)
            drawRoundRect(
                color = Color.Black.copy(alpha = 0.50f),
                topLeft = plinthTopLeft + Offset(2.5.dp.toPx(), 6.dp.toPx()),
                size = Size(plinthWidth, plinthHeight),
                cornerRadius = CornerRadius(plinthWidth / 2f, plinthWidth / 2f)
            )
            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(Color(0xFF23252C), Color(0xFF14161A)),
                    startY = plinthTopLeft.y,
                    endY = plinthTopLeft.y + plinthHeight
                ),
                topLeft = plinthTopLeft,
                size = Size(plinthWidth, plinthHeight),
                cornerRadius = CornerRadius(plinthWidth / 2f, plinthWidth / 2f)
            )
            drawRoundRect(
                color = Color.White.copy(alpha = 0.14f),
                topLeft = plinthTopLeft,
                size = Size(plinthWidth, plinthHeight),
                cornerRadius = CornerRadius(plinthWidth / 2f, plinthWidth / 2f),
                style = Stroke(width = 1.dp.toPx())
            )

            // Mechanical silicone cueing lever tilts smoothly upward when arm lifts
            val cueStart = pivot + Offset(9.dp.toPx(), 19.dp.toPx())
            val cueEnd = cueStart + Offset(16.dp.toPx(), 6.dp.toPx() - 10.dp.toPx() * effectiveArmLift)
            drawLine(
                color = Color(0xFFA9B0BD),
                start = cueStart,
                end = cueEnd,
                strokeWidth = 2.6.dp.toPx(),
                cap = StrokeCap.Round
            )
            drawCircle(color = Color.White, radius = 2.6.dp.toPx(), center = cueEnd)

            // 2. Precision Gimbal Ring Assembly
            drawCircle(color = Color(0xFF3E424B), radius = 19.5.dp.toPx(), center = pivot)
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFFE5E9F0), Color(0xFF8F96A3)),
                    start = pivot - Offset(16.dp.toPx(), 16.dp.toPx()),
                    end = pivot + Offset(16.dp.toPx(), 16.dp.toPx())
                ),
                radius = 15.5.dp.toPx(),
                center = pivot
            )
            drawCircle(color = Color(0xFF1B1D23), radius = 10.8.dp.toPx(), center = pivot)

            // Smooth J-curve path helpers (reusing pre-allocated Path objects to avoid per-frame GC churn)
            val armScale = 1f + 0.022f * effectiveArmLift
            val shadowOffset = Offset(
                x = (4.dp + 13.dp * effectiveArmLift).toPx(),
                y = (8.dp + 21.dp * effectiveArmLift).toPx()
            )
            reusableShadowPath.reset()
            reusableShadowPath.moveTo(pivot.x + shadowOffset.x * 0.25f, pivot.y + shadowOffset.y * 0.25f)
            reusableShadowPath.lineTo(curveAnchor.x + shadowOffset.x * 0.72f, curveAnchor.y + shadowOffset.y * 0.72f)
            reusableShadowPath.quadraticTo(
                elbow.x + shadowOffset.x,
                elbow.y + shadowOffset.y,
                headshellStart.x + shadowOffset.x,
                headshellStart.y + shadowOffset.y
            )
            reusableShadowPath.lineTo(stylus.x + shadowOffset.x, stylus.y + shadowOffset.y)
            drawPath(
                path = reusableShadowPath,
                color = Color.Black.copy(alpha = 0.44f - 0.17f * effectiveArmLift),
                style = Stroke(
                    width = (6.8.dp + 4.dp * effectiveArmLift).toPx(),
                    cap = StrokeCap.Round,
                    join = StrokeJoin.Round
                )
            )

            // 3. Smooth J-Curved Brushed Aluminum Arm Shaft (cylindrical body + specular highlight)
            reusableArmPath.reset()
            reusableArmPath.moveTo(pivot.x, pivot.y)
            reusableArmPath.lineTo(curveAnchor.x, curveAnchor.y)
            reusableArmPath.quadraticTo(elbow.x, elbow.y, headshellStart.x, headshellStart.y)
            drawPath(
                path = reusableArmPath,
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF7D8490), Color(0xFFDDE2EB), Color(0xFF9198A5)),
                    start = pivot,
                    end = headshellStart
                ),
                style = Stroke(width = 5.4.dp.toPx() * armScale, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // Specular highlight ridge along the tube for machined metallic sheen
            val highlightOffset = Offset(-0.9.dp.toPx(), -0.9.dp.toPx())
            reusableHighlightPath.reset()
            reusableHighlightPath.moveTo(pivot.x + highlightOffset.x, pivot.y + highlightOffset.y)
            reusableHighlightPath.lineTo(curveAnchor.x + highlightOffset.x, curveAnchor.y + highlightOffset.y)
            reusableHighlightPath.quadraticTo(
                elbow.x + highlightOffset.x,
                elbow.y + highlightOffset.y,
                headshellStart.x + highlightOffset.x,
                headshellStart.y + highlightOffset.y
            )
            drawPath(
                path = reusableHighlightPath,
                color = Color(0xFFF6F8FC).copy(alpha = 0.85f),
                style = Stroke(width = 2.0.dp.toPx() * armScale, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )

            // 4. Calibrated Rear Counterweight Cylinder + Tracking-Force Ring
            val cwStart = pivot - mainDir * 8.dp.toPx()
            val cwEnd = pivot - mainDir * 29.dp.toPx()
            drawLine(
                brush = Brush.linearGradient(
                    colors = listOf(Color(0xFF8C929E), Color(0xFFEBEEF5), Color(0xFF6B717D)),
                    start = cwStart,
                    end = cwEnd
                ),
                start = cwStart,
                end = cwEnd,
                strokeWidth = 12.dp.toPx(),
                cap = StrokeCap.Butt
            )
            // Matte black tracking-force dial collar
            drawLine(
                color = Color(0xFF1F2229),
                start = cwStart - mainDir * 2.dp.toPx(),
                end = cwStart - mainDir * 6.5.dp.toPx(),
                strokeWidth = 12.6.dp.toPx(),
                cap = StrokeCap.Butt
            )
            drawLine(
                color = Color(0xFF424752),
                start = cwEnd,
                end = cwEnd - mainDir * 4.dp.toPx(),
                strokeWidth = 7.5.dp.toPx(),
                cap = StrokeCap.Round
            )

            // Silver gimbal bridge cap over pivot
            rotate(degrees = 12f, pivot = pivot) {
                val capW = 20.dp.toPx()
                val capH = 26.dp.toPx()
                drawRoundRect(
                    brush = Brush.linearGradient(
                        colors = listOf(Color(0xFFF0F3F8), Color(0xFFA0A7B4)),
                        start = pivot - Offset(capW / 2f, capH / 2f),
                        end = pivot + Offset(capW / 2f, capH / 2f)
                    ),
                    topLeft = Offset(pivot.x - capW / 2f, pivot.y - capH / 2f),
                    size = Size(capW, capH),
                    cornerRadius = CornerRadius(5.dp.toPx(), 5.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFF2B2E36),
                    radius = 2.dp.toPx(),
                    center = pivot + Offset(0f, -5.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFF5D626E),
                    radius = 2.dp.toPx(),
                    center = pivot + Offset(0f, 5.dp.toPx())
                )
            }

            // 5. Machined SME Bayonet Locking Collar before Headshell
            val collarEnd = headshellStart + headDir * 6.5.dp.toPx()
            drawLine(
                color = Color(0xFFDDE1EA),
                start = headshellStart,
                end = collarEnd,
                strokeWidth = 7.6.dp.toPx() * armScale,
                cap = StrokeCap.Butt
            )
            drawLine(
                color = Color(0xFF6B717D),
                start = headshellStart + headDir * 2.8.dp.toPx(),
                end = headshellStart + headDir * 3.8.dp.toPx(),
                strokeWidth = 7.6.dp.toPx() * armScale,
                cap = StrokeCap.Butt
            )

            // 6. Matte-Carbon Angled Headshell + Chrome Finger Lift + Cartridge + Stylus
            val shellTip = stylus - headDir * 4.5.dp.toPx()
            val fingerLiftStart = collarEnd + headDir * 14.dp.toPx() - headPerp * 3.dp.toPx()
            val fingerLiftCtrl = fingerLiftStart - headPerp * 11.dp.toPx() + headDir * 2.dp.toPx()
            val fingerLiftEnd = fingerLiftStart - headPerp * 12.dp.toPx() + headDir * 10.dp.toPx()
            reusableLiftPath.reset()
            reusableLiftPath.moveTo(fingerLiftStart.x, fingerLiftStart.y)
            reusableLiftPath.quadraticTo(fingerLiftCtrl.x, fingerLiftCtrl.y, fingerLiftEnd.x, fingerLiftEnd.y)
            drawPath(
                path = reusableLiftPath,
                color = Color(0xFFECEFF5),
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            )

            // Headshell body
            drawLine(
                color = Color(0xFF141519),
                start = collarEnd,
                end = shellTip,
                strokeWidth = 11.4.dp.toPx() * armScale,
                cap = StrokeCap.Round
            )
            // Subtle warm gold cartridge accent peek near the front of headshell
            drawLine(
                color = Color(0xFFD2A85C),
                start = shellTip - headDir * 5.dp.toPx(),
                end = shellTip,
                strokeWidth = 6.2.dp.toPx() * armScale,
                cap = StrokeCap.Butt
            )

            // Two tiny silver mounting screws on headshell
            val screwCenter = collarEnd + headDir * 8.dp.toPx()
            drawCircle(color = Color(0xFFCFD4DE), radius = 1.4.dp.toPx(), center = screwCenter + headPerp * 2.4.dp.toPx())
            drawCircle(color = Color(0xFFCFD4DE), radius = 1.4.dp.toPx(), center = screwCenter - headPerp * 2.4.dp.toPx())

            // Stylus shadow dot separated on the platter surface while lifted
            if (effectiveArmLift > 0.04f) {
                drawCircle(
                    color = Color.Black.copy(alpha = 0.42f * effectiveArmLift),
                    radius = (3.5.dp + 2.dp * effectiveArmLift).toPx(),
                    center = stylus + Offset(8.dp.toPx() * effectiveArmLift, 14.dp.toPx() * effectiveArmLift)
                )
            }

            // Tiny curved scrubber bar directly along the needle's sweep path (shown only when dragging tonearm)
            if (needleScrubberAlpha > 0.01f) {
                val trackSteps = 28
                reusableScrubberFullPath.reset()
                reusableScrubberProgressPath.reset()
                var startPt = stylus
                var endPt = stylus
                val clampedActive = activeFraction.coerceIn(0f, 1f)
                val tickPoints = ArrayList<Offset>(5)

                for (i in 0..trackSteps) {
                    val f = i.toFloat() / trackSteps.toFloat()
                    val sampleGeom = buildTonearmGeometry(
                        base = tonearmBase,
                        fraction = f,
                        parkFactor = 0f,
                        armLift = 0f,
                        densityScale = density.density
                    )
                    val pt = sampleGeom.stylus
                    if (i == 0) {
                        startPt = pt
                        reusableScrubberFullPath.moveTo(pt.x, pt.y)
                        reusableScrubberProgressPath.moveTo(pt.x, pt.y)
                    } else {
                        reusableScrubberFullPath.lineTo(pt.x, pt.y)
                        if (f <= clampedActive) {
                            reusableScrubberProgressPath.lineTo(pt.x, pt.y)
                        }
                    }
                    if (i == trackSteps) endPt = pt
                    if (i % 7 == 0) tickPoints += pt
                }
                // Connect progress path cleanly right up to the live stylus position
                reusableScrubberProgressPath.lineTo(stylus.x, stylus.y)

                // Dark bed for crisp readability over metallic/light/dark vinyl finishes
                drawPath(
                    path = reusableScrubberFullPath,
                    color = Color.Black.copy(alpha = 0.44f * needleScrubberAlpha),
                    style = Stroke(width = 5.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Subtle translucent groove track rail
                drawPath(
                    path = reusableScrubberFullPath,
                    color = Color.White.copy(alpha = 0.30f * needleScrubberAlpha),
                    style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Micro quartile markers along the needle path
                tickPoints.forEach { tp ->
                    drawCircle(
                        color = Color.White.copy(alpha = 0.48f * needleScrubberAlpha),
                        radius = 1.4.dp.toPx(),
                        center = tp
                    )
                }
                // Soft outer glow & crisp active progress bar along the dragged arc
                drawPath(
                    path = reusableScrubberProgressPath,
                    color = accentColor.copy(alpha = 0.24f * needleScrubberAlpha),
                    style = Stroke(width = 6.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                drawPath(
                    path = reusableScrubberProgressPath,
                    color = accentColor.copy(alpha = 0.96f * needleScrubberAlpha),
                    style = Stroke(width = 3.0.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
                // Start & end groove dots
                drawCircle(
                    color = accentColor.copy(alpha = 0.90f * needleScrubberAlpha),
                    radius = 2.6.dp.toPx(),
                    center = startPt
                )
                drawCircle(
                    color = Color.White.copy(alpha = 0.72f * needleScrubberAlpha),
                    radius = 2.2.dp.toPx(),
                    center = endPt
                )
            }

            // Stylus cantilever needle & drag feedback halo
            val stylusColor = when {
                isDraggingStylus -> accentColor
                effectiveParkFactor > 0.5f -> Color(0xFFB5BBC7)
                else -> Color.White
            }
            drawLine(
                color = stylusColor,
                start = shellTip,
                end = stylus,
                strokeWidth = 2.2.dp.toPx(),
                cap = StrokeCap.Round
            )
            if (needleScrubberAlpha > 0.01f) {
                drawCircle(
                    color = accentColor.copy(alpha = 0.28f * needleScrubberAlpha),
                    radius = 18.dp.toPx(),
                    center = stylus
                )
            }
            drawCircle(
                color = stylusColor,
                radius = if (isDraggingStylus) 4.4.dp.toPx() else (2.5.dp + 0.7.dp * effectiveArmLift).toPx(),
                center = stylus
            )
        }

        // Live seek timestamp pill while dragging the headshell
        if (isDraggingStylus) {
            Surface(
                color = Color.Black.copy(alpha = 0.76f),
                shape = CircleShape,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(start = 18.dp, top = 12.dp)
            ) {
                Text(
                    text = "${formatDuration(seekState.displayPositionMs)} / ${formatDuration(seekState.durationMs)}",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }
        }
    }
}

private data class VinylDiscSlot(
    val track: Track,
    val isPrimary: Boolean,
    val isOutgoing: Boolean
)

private data class VinylSurfaceCacheKey(
    val widthPx: Int,
    val heightPx: Int,
    val finish: VinylFinish,
    val grooveStartRatio: Float,
    val labelCollarRatio: Float,
    val baseOnly: Boolean,
    val overlayOnly: Boolean,
    val hasCoverColorBlur: Boolean
)

@Composable
private fun CachedVinylSurfaceLayer(
    finish: VinylFinish,
    grooveStartRatio: Float,
    labelCollarRatio: Float,
    baseOnly: Boolean = false,
    overlayOnly: Boolean = false,
    hasCoverColorBlur: Boolean = false,
    modifier: Modifier = Modifier
) {
    val cachedLayer = rememberGraphicsLayer()
    val lastKeyRef = remember { arrayOf<VinylSurfaceCacheKey?>(null) }

    Spacer(
        modifier = modifier
            .drawBehind {
                val w = size.width.roundToInt()
                val h = size.height.roundToInt()
                if (w <= 0 || h <= 0 || cachedLayer.isReleased) return@drawBehind
                val key = VinylSurfaceCacheKey(
                    widthPx = w,
                    heightPx = h,
                    finish = finish,
                    grooveStartRatio = grooveStartRatio,
                    labelCollarRatio = labelCollarRatio,
                    baseOnly = baseOnly,
                    overlayOnly = overlayOnly,
                    hasCoverColorBlur = hasCoverColorBlur
                )
                if (lastKeyRef[0] != key) {
                    lastKeyRef[0] = key
                    cachedLayer.record {
                        drawVinylSurface(
                            center = Offset(size.width / 2f, size.height / 2f),
                            radius = size.minDimension * 0.485f,
                            finish = finish,
                            rotationDeg = 0f,
                            grooveStartRatio = grooveStartRatio,
                            labelCollarRatio = labelCollarRatio,
                            baseOnly = baseOnly,
                            overlayOnly = overlayOnly,
                            hasCoverColorBlur = hasCoverColorBlur
                        )
                    }
                }
                drawLayer(cachedLayer)
            }
    )
}

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
private fun VinylPlatterDisc(
    discTrack: Track,
    discSize: Dp,
    discCenterX: Dp,
    discCenterY: Dp,
    slideSpanPx: Float,
    liftArcPx: Float,
    offsetFracProvider: () -> Float,
    spinDegProvider: () -> Float,
    glitterTimeProvider: () -> Float = { 0f },
    vinylFinish: VinylFinish,
    discColor: Color,
    grooveTint: Color,
    sheenColor: Color,
    isLandscape: Boolean,
    reduceAnimation: Boolean,
    reduceDynamicBlur: Boolean,
    spinCoverArt: Boolean = true,
    vinylCoverDynamicBlur: Boolean = true,
    blurFactorProvider: () -> Float,
    motionDirectionSignProvider: () -> Float,
    sharedKey: String?,
    sheetRootCoords: LayoutCoordinates? = null,
    configKey: String = "",
    allowSlotMeasurement: Boolean = false,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    platterModifier: Modifier
) {
    // Keep latest role-dependent callbacks so a track-keyed disc smoothly transitions
    // preview -> incoming -> settled -> outgoing without ever tearing down or reloading!
    val currentOffsetFracProvider by rememberUpdatedState(offsetFracProvider)
    val currentSpinDegProvider by rememberUpdatedState(spinDegProvider)
    val currentBlurFactorProvider by rememberUpdatedState(blurFactorProvider)
    val currentMotionDirProvider by rememberUpdatedState(motionDirectionSignProvider)
    val currentAllowMeasurement by rememberUpdatedState(allowSlotMeasurement)
    val currentOnTargetMeasured by rememberUpdatedState(onTargetArtworkMeasured)
    val currentTargetAlphaProvider by rememberUpdatedState(targetArtworkAlphaProvider)
    val currentSheetRootCoords by rememberUpdatedState(sheetRootCoords)
    val currentConfigKey by rememberUpdatedState(configKey)

    val isPictureDisc = vinylFinish == VinylFinish.PICTURE_DISC
    val grooveStartRatio = if (isLandscape) 0.482f else 0.515f
    val labelCollarRatio = if (isLandscape) 0.474f else 0.508f
    val trackPalette = rememberAmbientPalette(discTrack)

    // Generous bleed margin around the disc so the full directional shadow and motion trail
    // always stay inside this node's graphicsLayer bounds without cropping.
    val shadowPad = discSize * 0.14f + 56.dp
    val paddedSize = discSize + shadowPad * 2f

    // Placed via unconstrained fixed Constraints so paddedSize > maxWidth is NEVER clamped by parent bounds.
    // ALL motion (translationX, translationY, scale, alpha, rotation) runs purely in graphicsLayer for 120fps zero-recomposition sliding!
    Box(
        modifier = Modifier
            .layout { measurable, _ ->
                val px = paddedSize.roundToPx().coerceAtLeast(1)
                val placeable = measurable.measure(Constraints.fixed(px, px))
                val leftPx = (discCenterX.toPx() - px / 2f).roundToInt()
                val topPx = (discCenterY.toPx() - px / 2f).roundToInt()
                layout(0, 0) {
                    placeable.placeRelative(leftPx, topPx)
                }
            }
            .graphicsLayer {
                val frame = computeVinylMotionFrame(currentOffsetFracProvider(), slideSpanPx, liftArcPx)
                translationX = frame.translationX
                translationY = frame.translationY
                scaleX = frame.scale
                scaleY = frame.scale
                alpha = frame.discAlpha
                clip = false
            }
            .then(platterModifier),
        contentAlignment = Alignment.Center
    ) {
        // Lightweight kinetic motion trail isolated from the heavy radial drop shadow
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = (discSize * 0.485f).toPx()
                    val trailStroke = Stroke(width = 3.dp.toPx())
                    val trailShiftMaxPx = 16.dp.toPx()

                    onDrawBehind {
                        val bf = currentBlurFactorProvider()
                        val dir = currentMotionDirProvider()
                        if (bf > 0.05f && dir != 0f) {
                            val trailShift = -dir * bf * trailShiftMaxPx
                            drawCircle(
                                color = discColor.copy(alpha = 0.14f * bf),
                                radius = radius * 0.99f,
                                center = center + Offset(trailShift, 0f)
                            )
                            drawCircle(
                                color = sheenColor.copy(alpha = sheenColor.alpha * 0.30f * bf),
                                radius = radius * 0.97f,
                                center = center + Offset(trailShift * 1.4f, 0f),
                                style = trailStroke
                            )
                        }
                    }
                }
        )

        // Static studio drop shadow cached ONCE in a dedicated GraphicsLayer (never invalidated during slide/spin!)
        val shadowLayer = rememberGraphicsLayer()
        val lastShadowSizeRef = remember { intArrayOf(-1, -1) }
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val w = size.width.roundToInt()
                    val h = size.height.roundToInt()
                    if (w <= 0 || h <= 0 || shadowLayer.isReleased) return@drawBehind
                    if (lastShadowSizeRef[0] != w || lastShadowSizeRef[1] != h) {
                        lastShadowSizeRef[0] = w
                        lastShadowSizeRef[1] = h
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = (discSize * 0.485f).toPx()
                        val penumbraCenter = center + Offset(18.dp.toPx(), 28.dp.toPx())
                        val penumbraRadius = radius * 1.17f
                        val penumbraBrush = Brush.radialGradient(
                            0.62f to Color.Black.copy(alpha = 0.62f),
                            0.80f to Color.Black.copy(alpha = 0.34f),
                            0.92f to Color.Black.copy(alpha = 0.12f),
                            1.0f to Color.Transparent,
                            center = penumbraCenter,
                            radius = penumbraRadius
                        )
                        val midShadowCenter = center + Offset(10.dp.toPx(), 17.dp.toPx())
                        val midShadowRadius = radius * 1.065f
                        val midShadowBrush = Brush.radialGradient(
                            0.74f to Color.Black.copy(alpha = 0.88f),
                            0.89f to Color.Black.copy(alpha = 0.52f),
                            1.0f to Color.Transparent,
                            center = midShadowCenter,
                            radius = midShadowRadius
                        )
                        val contactCenter = center + Offset(4.dp.toPx(), 6.5.dp.toPx())
                        val contactRadius = radius * 1.015f
                        val contactBrush = Brush.radialGradient(
                            0.86f to Color.Black.copy(alpha = 0.82f),
                            1.0f to Color.Transparent,
                            center = contactCenter,
                            radius = contactRadius
                        )
                        shadowLayer.record {
                            drawCircle(brush = penumbraBrush, radius = penumbraRadius, center = penumbraCenter)
                            drawCircle(brush = midShadowBrush, radius = midShadowRadius, center = midShadowCenter)
                            drawCircle(brush = contactBrush, radius = contactRadius, center = contactCenter)
                        }
                    }
                    drawLayer(shadowLayer)
                }
        )

        // Exact discSize inner container keeps vinyl surface, cover blur, and shared-element bounds unchanged
        Box(
            modifier = Modifier.size(discSize),
            contentAlignment = Alignment.Center
        ) {
            if (isPictureDisc) {
                // Picture disc base ring (cached once)
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val radius = size.minDimension * 0.485f
                            onDrawBehind {
                                drawCircle(color = Color(0xFF0E0F12), radius = radius * 0.992f, center = center)
                            }
                        }
                )

                // Non-rotated measurement wrapper so CircleShape bounds stay exact regardless of platter spin
                val picDiscDiameter = discSize * 0.97f
                Box(
                    modifier = Modifier
                        .size(picDiscDiameter)
                        .onGloballyPositioned { coords ->
                            val root = currentSheetRootCoords
                            val cb = currentOnTargetMeasured
                            if (currentAllowMeasurement &&
                                root != null &&
                                root.isAttached &&
                                coords.isAttached &&
                                cb != null
                            ) {
                                val box = root.localBoundingBoxOf(coords, clipBounds = false)
                                cb(
                                    ArtworkVisualSlot(
                                        leftPx = box.left,
                                        topPx = box.top,
                                        rightPx = box.right,
                                        bottomPx = box.bottom,
                                        cutShape = ArtworkCutShape.CIRCLE,
                                        configKey = currentConfigKey
                                    )
                                )
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val absT = abs(currentOffsetFracProvider().coerceIn(-1.25f, 1.25f)).coerceIn(0f, 1f)
                                val rollDeg = currentOffsetFracProvider().coerceIn(-1.25f, 1.25f) * 20f
                                rotationZ = if (spinCoverArt) currentSpinDegProvider() + rollDeg else rollDeg
                                alpha = (1f - absT * 0.50f).coerceIn(0.32f, 1f) * (currentTargetAlphaProvider?.invoke() ?: 1f)
                                val s = 1f - 0.045f * absT
                                scaleX = s
                                scaleY = s
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        key(discTrack.id, discTrack.artworkUri) {
                            ArtworkImage(
                                artworkUri = discTrack.artworkUri,
                                contentDescription = "${discTrack.title} picture disc",
                                fallbackIndex = discTrack.title.hashCode(),
                                usePlaceholder = false,
                                preferHd = true,
                                enableCrossfade = false,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .sharedArtworkBounds(sharedKey = sharedKey, clipShape = CircleShape)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }

                // Translucent embossed grooves cached in a single GPU texture and rotated on GPU
                CachedVinylSurfaceLayer(
                    finish = VinylFinish.PICTURE_DISC,
                    grooveStartRatio = grooveStartRatio,
                    labelCollarRatio = labelCollarRatio,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val rollDeg = currentOffsetFracProvider().coerceIn(-1.25f, 1.25f) * 20f
                            rotationZ = currentSpinDegProvider() + rollDeg
                        }
                )
            } else {
                // Single rotating GPU layer wraps base disc, cover blur wash, and overlay grooves (saves 2 layer rotations!)
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val rollDeg = currentOffsetFracProvider().coerceIn(-1.25f, 1.25f) * 20f
                            rotationZ = currentSpinDegProvider() + rollDeg
                        },
                    contentAlignment = Alignment.Center
                ) {
                    CachedVinylSurfaceLayer(
                        finish = vinylFinish,
                        grooveStartRatio = grooveStartRatio,
                        labelCollarRatio = labelCollarRatio,
                        baseOnly = vinylCoverDynamicBlur,
                        modifier = Modifier.fillMaxSize()
                    )

                    if (vinylCoverDynamicBlur) {
                        VinylCoverColorBlurLayer(
                            track = discTrack,
                            discSize = discSize,
                            vinylFinish = vinylFinish,
                            reduceDynamicBlur = reduceDynamicBlur,
                            ambientPalette = trackPalette
                        )

                        CachedVinylSurfaceLayer(
                            finish = vinylFinish,
                            grooveStartRatio = grooveStartRatio,
                            labelCollarRatio = labelCollarRatio,
                            overlayOnly = true,
                            hasCoverColorBlur = true,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (vinylFinish == VinylFinish.GLITTER) {
                        VinylGlitterSparkleOverlay(
                            grooveStartRatio = grooveStartRatio,
                            glitterTimeProvider = glitterTimeProvider,
                            reduceAnimation = reduceAnimation,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                // Large album-art center label rolling smoothly with the record (zero redundant Crossfade!)
                val labelDiameter = discSize * if (isLandscape) 0.455f else 0.49f
                Box(
                    modifier = Modifier
                        .size(labelDiameter)
                        .onGloballyPositioned { coords ->
                            val root = currentSheetRootCoords
                            val cb = currentOnTargetMeasured
                            if (currentAllowMeasurement &&
                                root != null &&
                                root.isAttached &&
                                coords.isAttached &&
                                cb != null
                            ) {
                                val box = root.localBoundingBoxOf(coords, clipBounds = false)
                                cb(
                                    ArtworkVisualSlot(
                                        leftPx = box.left,
                                        topPx = box.top,
                                        rightPx = box.right,
                                        bottomPx = box.bottom,
                                        cutShape = ArtworkCutShape.CIRCLE,
                                        configKey = currentConfigKey
                                    )
                                )
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                val clamped = currentOffsetFracProvider().coerceIn(-1.25f, 1.25f)
                                val absT = abs(clamped).coerceIn(0f, 1f)
                                val rollDeg = clamped * 20f
                                rotationZ = if (spinCoverArt) currentSpinDegProvider() + rollDeg else rollDeg
                                alpha = (1f - absT * 0.50f).coerceIn(0.32f, 1f) * (currentTargetAlphaProvider?.invoke() ?: 1f)
                                val s = 1f - 0.045f * absT
                                scaleX = s
                                scaleY = s
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        key(discTrack.id, discTrack.artworkUri) {
                            ArtworkImage(
                                artworkUri = discTrack.artworkUri,
                                contentDescription = "${discTrack.title} vinyl label",
                                fallbackIndex = discTrack.title.hashCode(),
                                usePlaceholder = false,
                                preferHd = true,
                                enableCrossfade = false,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .sharedArtworkBounds(sharedKey = sharedKey, clipShape = CircleShape)
                                    .clip(CircleShape)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VinylCoverColorBlurLayer(
    track: Track,
    discSize: Dp,
    vinylFinish: VinylFinish,
    rotationDeg: Float = 0f,
    reduceAnimation: Boolean = false,
    reduceDynamicBlur: Boolean = false,
    ambientPalette: AmbientPalette = rememberAmbientPalette(track),
    modifier: Modifier = Modifier,
    spinDegProvider: (() -> Float)? = null,
    offsetFracProvider: (() -> Float)? = null,
    slideSpanPx: Float = 1f,
    liftArcPx: Float = 0f
) {
    val discDiameter = discSize * 0.97f
    val blurRadius = (discSize * 0.036f).coerceIn(8.dp, 16.dp)
    val isClassicBlack = vinylFinish == VinylFinish.CLASSIC_BLACK
    val artworkWashAlpha = if (isClassicBlack) 0.72f else 0.48f
    val paletteWashAlpha = if (isClassicBlack) 0.56f else 0.36f
    val useHardwareBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && !reduceDynamicBlur
    val needsInternalRotation = spinDegProvider != null || offsetFracProvider != null || rotationDeg != 0f

    Box(
        modifier = modifier
            .size(discDiameter)
            .clip(CircleShape),
        contentAlignment = Alignment.Center
    ) {
        // Cached dynamic cover-art color gradient wash (inherits parent rotation when hosted inside VinylPlatterDisc)
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (needsInternalRotation) {
                        Modifier.graphicsLayer {
                            rotationZ = if (spinDegProvider != null) {
                                val extra = if (offsetFracProvider != null) {
                                    offsetFracProvider().coerceIn(-1.25f, 1.25f) * 20f
                                } else 0f
                                spinDegProvider() + extra
                            } else {
                                rotationDeg
                            }
                        }
                    } else Modifier
                )
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension / 2f
                    val sweepBrush = Brush.sweepGradient(
                        colors = listOf(
                            ambientPalette.dominant.copy(alpha = paletteWashAlpha),
                            ambientPalette.vibrant.copy(alpha = paletteWashAlpha * 0.95f),
                            ambientPalette.glow.copy(alpha = paletteWashAlpha * 0.85f),
                            ambientPalette.secondary.copy(alpha = paletteWashAlpha),
                            ambientPalette.tertiary.copy(alpha = paletteWashAlpha * 0.92f),
                            ambientPalette.dominant.copy(alpha = paletteWashAlpha)
                        ),
                        center = center
                    )
                    val radialBrush = Brush.radialGradient(
                        0.0f to ambientPalette.vibrant.copy(alpha = paletteWashAlpha * 0.42f),
                        0.62f to ambientPalette.glow.copy(alpha = paletteWashAlpha * 0.16f),
                        1.0f to Color.Transparent,
                        center = center,
                        radius = radius
                    )
                    onDrawBehind {
                        drawCircle(brush = sweepBrush, radius = radius, center = center)
                        drawCircle(brush = radialBrush, radius = radius, center = center)
                    }
                }
        )

        // Lightweight 96px blurred cover wash: cached smoothly inside the rotating platter GPU layer
        if (useHardwareBlur) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        if (needsInternalRotation) {
                            rotationZ = if (spinDegProvider != null) {
                                val extra = if (offsetFracProvider != null) {
                                    offsetFracProvider().coerceIn(-1.25f, 1.25f) * 20f
                                } else 0f
                                spinDegProvider() + extra
                            } else {
                                rotationDeg
                            }
                        }
                        scaleX = 1.32f
                        scaleY = 1.32f
                        alpha = artworkWashAlpha
                        compositingStrategy = CompositingStrategy.Offscreen
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(
                            radius = blurRadius,
                            edgeTreatment = BlurredEdgeTreatment.Rectangle
                        )
                ) {
                    key(track.id, track.artworkUri) {
                        ArtworkImage(
                            artworkUri = track.artworkUri,
                            contentDescription = "",
                            fallbackIndex = track.title.hashCode(),
                            usePlaceholder = false,
                            targetSizePx = 96,
                            preferHd = false,
                            enableCrossfade = false,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
        }

        // Cached outer rim vignette keeping deep 3D pressed-vinyl silhouette
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension / 2f
                    val vignetteBrush = Brush.radialGradient(
                        0.0f to Color.Transparent,
                        0.68f to Color.Black.copy(alpha = 0.08f),
                        0.92f to Color.Black.copy(alpha = 0.34f),
                        1.0f to Color.Black.copy(alpha = 0.52f),
                        center = center,
                        radius = radius
                    )
                    onDrawBehind {
                        drawCircle(brush = vignetteBrush, radius = radius, center = center)
                    }
                }
        )
    }
}

internal fun vinylFinishColors(finish: VinylFinish): Triple<Color, Color, Color> {
    return when (finish) {
        VinylFinish.SHIMMER -> Triple(Color(0xFF17181D), Color(0xFF3E424C), Color(0x52E6EBF5))
        VinylFinish.METALLIC -> Triple(Color(0xFF282C34), Color(0xFF8C93A1), Color(0x78FFFFFF))
        VinylFinish.GLITTER -> Triple(Color(0xFF0B0C10), Color(0xFF242730), Color(0x2EFFFFFF))
        VinylFinish.PICTURE_DISC -> Triple(Color(0xFF121317), Color(0x55121316), Color(0x3DFFFFFF))
        VinylFinish.PINWHEEL -> Triple(Color(0xFF18191E), Color(0xFF343842), Color(0x40FFFFFF))
        VinylFinish.TRI_COLOR -> Triple(Color(0xFF16171C), Color(0xFF333640), Color(0x40FFFFFF))
        VinylFinish.CLASSIC_BLACK -> Triple(Color(0xFF0E0F12), Color(0xFF282B33), Color(0x30FFFFFF))
        VinylFinish.AMBER_TRANSLUCENT -> Triple(Color(0xFF3A220B), Color(0xFF7D4B16), Color(0x4DF4B961))
        VinylFinish.BRUSHED_GOLD -> Triple(Color(0xFF3E3114), Color(0xFF9C7B2D), Color(0x55FFE49E))
        VinylFinish.COBALT_CLEAR -> Triple(Color(0xFF0D1D3B), Color(0xFF24498C), Color(0x4D6AA2FF))
    }
}

private fun DrawScope.drawVinylMotionShadowAndStreak(
    center: Offset,
    radius: Float,
    discColor: Color,
    sheenColor: Color,
    blurFactor: Float,
    motionDirectionSign: Float
) {
    if (blurFactor > 0.05f && motionDirectionSign != 0f) {
        val trailShift = -motionDirectionSign * blurFactor * 16.dp.toPx()
        drawCircle(
            color = discColor.copy(alpha = 0.16f * blurFactor),
            radius = radius * 0.99f,
            center = center + Offset(trailShift, 0f)
        )
        drawCircle(
            color = sheenColor.copy(alpha = sheenColor.alpha * 0.35f * blurFactor),
            radius = radius * 0.97f,
            center = center + Offset(trailShift * 1.4f, 0f),
            style = Stroke(width = 3.dp.toPx())
        )
    }

    // Multi-layered bottom-right directional drop shadow giving deep studio relief under the vinyl rim
    val penumbraCenter = center + Offset(18.dp.toPx(), 28.dp.toPx())
    val penumbraRadius = radius * 1.17f
    drawCircle(
        brush = Brush.radialGradient(
            0.62f to Color.Black.copy(alpha = 0.62f),
            0.80f to Color.Black.copy(alpha = 0.34f),
            0.92f to Color.Black.copy(alpha = 0.12f),
            1.0f to Color.Transparent,
            center = penumbraCenter,
            radius = penumbraRadius
        ),
        radius = penumbraRadius,
        center = penumbraCenter
    )

    val midShadowCenter = center + Offset(10.dp.toPx(), 17.dp.toPx())
    val midShadowRadius = radius * 1.065f
    drawCircle(
        brush = Brush.radialGradient(
            0.74f to Color.Black.copy(alpha = 0.88f),
            0.89f to Color.Black.copy(alpha = 0.52f),
            1.0f to Color.Transparent,
            center = midShadowCenter,
            radius = midShadowRadius
        ),
        radius = midShadowRadius,
        center = midShadowCenter
    )

    val contactCenter = center + Offset(4.dp.toPx(), 6.5.dp.toPx())
    val contactRadius = radius * 1.015f
    drawCircle(
        brush = Brush.radialGradient(
            0.86f to Color.Black.copy(alpha = 0.82f),
            1.0f to Color.Transparent,
            center = contactCenter,
            radius = contactRadius
        ),
        radius = contactRadius,
        center = contactCenter
    )
}

internal fun DrawScope.drawVinylSurface(
    center: Offset,
    radius: Float,
    finish: VinylFinish,
    rotationDeg: Float,
    grooveStartRatio: Float = 0.48f,
    labelCollarRatio: Float = 0.47f,
    grooveCount: Int = 36,
    baseOnly: Boolean = false,
    overlayOnly: Boolean = false,
    hasCoverColorBlur: Boolean = false
) {
    val (discColor, grooveTint, sheenColor) = vinylFinishColors(finish)
    val rimStroke = (radius * 0.012f).coerceAtLeast(1.2f)

    rotate(degrees = rotationDeg, pivot = center) {
        if (!overlayOnly) {
            when (finish) {
                VinylFinish.PICTURE_DISC -> {
                // Edge-to-edge full-bleed picture disc with whisper-thin dark pressed bevel (no white border)
                drawCircle(
                    color = Color.Black.copy(alpha = 0.34f),
                    radius = radius - rimStroke * 0.35f,
                    center = center,
                    style = Stroke(width = rimStroke * 0.7f)
                )

                // Glossy lacquer specular sweep over the pressed picture art
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.16f),
                            Color.Transparent,
                            Color.Transparent,
                            Color.White.copy(alpha = 0.10f),
                            Color.Transparent
                        ),
                        center = center
                    ),
                    radius = radius,
                    center = center
                )

                // Embossed translucent vinyl grooves spanning all the way to the outer edge
                val span = 0.972f - 0.28f
                for (step in 1..grooveCount) {
                    val frac = step / grooveCount.toFloat()
                    val r = radius * (0.28f + frac * span)
                    val isBreak = step % 6 == 0
                    drawCircle(
                        color = if (isBreak) Color.Black.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.10f),
                        radius = r,
                        center = center,
                        style = Stroke(width = if (isBreak) (radius * 0.007f).coerceAtLeast(1.0f) else (radius * 0.0035f).coerceAtLeast(0.65f))
                    )
                }

                // Subtle center stamping ring matching pressed picture discs
                drawCircle(
                    color = Color.Black.copy(alpha = 0.20f),
                    radius = radius * 0.34f,
                    center = center,
                    style = Stroke(width = (radius * 0.008f).coerceAtLeast(1.0f))
                )
                return@rotate
            }

            VinylFinish.METALLIC -> {
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color(0xFF1A1C21),
                            Color(0xFF5D6370),
                            Color(0xFFD2D7E0),
                            Color(0xFF353942),
                            Color(0xFF14161A),
                            Color(0xFF7B8291),
                            Color(0xFFCFD4DE),
                            Color(0xFF282B33),
                            Color(0xFF1A1C21)
                        ),
                        center = center
                    ),
                    radius = radius,
                    center = center
                )
            }

            VinylFinish.SHIMMER -> {
                drawCircle(color = discColor, radius = radius, center = center)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFF2B2E36), Color(0xFF15161B)),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )
                drawCircle(
                    brush = Brush.sweepGradient(
                        colors = listOf(
                            Color.Transparent,
                            Color.White.copy(alpha = 0.30f),
                            Color(0xFFD0D6E2).copy(alpha = 0.12f),
                            Color.Transparent,
                            Color.White.copy(alpha = 0.24f),
                            Color.Transparent
                        ),
                        center = center
                    ),
                    radius = radius,
                    center = center
                )
            }

            VinylFinish.PINWHEEL -> {
                val sliceCount = 16
                val sweep = 360f / sliceCount
                val topLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(radius * 2f, radius * 2f)
                for (slice in 0 until sliceCount) {
                    val color = if (slice % 2 == 0) Color(0xFF141519) else Color(0xFF525661)
                    drawArc(
                        color = color,
                        startAngle = slice * sweep,
                        sweepAngle = sweep + 0.4f,
                        useCenter = true,
                        topLeft = topLeft,
                        size = arcSize
                    )
                }
            }

            VinylFinish.TRI_COLOR -> {
                val topLeft = Offset(center.x - radius, center.y - radius)
                val arcSize = Size(radius * 2f, radius * 2f)
                drawArc(
                    color = Color(0xFF2D3038),
                    startAngle = -145f,
                    sweepAngle = 145f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = arcSize
                )
                drawArc(
                    color = Color(0xFF0C0D11),
                    startAngle = 0f,
                    sweepAngle = 115f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = arcSize
                )
                drawArc(
                    color = Color(0xFF595D68),
                    startAngle = 115f,
                    sweepAngle = 101f,
                    useCenter = true,
                    topLeft = topLeft,
                    size = arcSize
                )
            }

                else -> {
                    drawCircle(color = discColor, radius = radius, center = center)
                }
            }
        }

        if (baseOnly) return@rotate

        // Specular glare sheen (non-metallic/non-shimmer use standard twin-axis sheen)
        if (finish != VinylFinish.METALLIC && finish != VinylFinish.SHIMMER || hasCoverColorBlur) {
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(
                        Color.Transparent,
                        sheenColor,
                        Color.Transparent,
                        Color.Transparent,
                        sheenColor.copy(alpha = sheenColor.alpha * 0.72f),
                        Color.Transparent
                    ),
                    center = center
                ),
                radius = radius,
                center = center
            )
        }

        // Embedded multi-color, multi-size random glitter flakes (rotating smoothly with the record)
        if (finish == VinylFinish.GLITTER) {
            drawEmbeddedVinylGlitter(
                center = center,
                radius = radius,
                grooveStartRatio = grooveStartRatio,
                flakeCount = 190,
                seed = 0x517CC1B7
            )
        }

        // Outer pressed bevel rim
        drawCircle(
            color = if (finish == VinylFinish.METALLIC) Color(0xFFE9EDF5).copy(alpha = 0.45f) else Color.White.copy(alpha = 0.14f),
            radius = radius - rimStroke * 0.6f,
            center = center,
            style = Stroke(width = rimStroke)
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.55f),
            radius = radius - rimStroke * 2.1f,
            center = center,
            style = Stroke(width = rimStroke * 0.9f)
        )

        // Precision micro-grooves + track separation bands
        val grooveSpan = 0.962f - grooveStartRatio
        for (step in 1..grooveCount) {
            val frac = step / grooveCount.toFloat()
            val r = radius * (grooveStartRatio + frac * grooveSpan)
            val isTrackBreak = step % 9 == 0
            val strokeW = if (isTrackBreak) (radius * 0.007f).coerceAtLeast(1.4f) else (radius * 0.0032f).coerceAtLeast(0.8f)
            drawCircle(
                color = if (hasCoverColorBlur) {
                    if (isTrackBreak) Color.Black.copy(alpha = 0.44f) else Color.White.copy(alpha = 0.14f)
                } else {
                    grooveTint.copy(alpha = if (isTrackBreak) 0.54f else 0.24f)
                },
                radius = r,
                center = center,
                style = Stroke(width = strokeW)
            )
        }

        // Recessed dark collar around the center album label
        drawCircle(
            color = Color.Black.copy(alpha = 0.65f),
            radius = radius * labelCollarRatio,
            center = center,
            style = Stroke(width = (radius * 0.013f).coerceAtLeast(1.8f))
        )
    }
}

internal val VINYL_GLITTER_PALETTE = listOf(
    Color(0xFFFFFFFF), // Pure diamond white
    Color(0xFFFFE599), // Warm champagne gold
    Color(0xFFFFB7D5), // Soft rose pink
    Color(0xFFFF66C4), // Vibrant magenta
    Color(0xFFFF9E7A), // Coral peach
    Color(0xFF9BE7FF), // Ice cyan
    Color(0xFF66B2FF), // Electric sky blue
    Color(0xFFD1B3FF), // Soft lavender
    Color(0xFF9B6BFF), // Royal violet
    Color(0xFF7CFFD1), // Mint emerald
    Color(0xFF5CF2E8), // Holographic aqua
    Color(0xFFD8DEEB)  // Silver starlight
)

internal data class GlitterParticle(
    val radiusFrac: Float,
    val angleRad: Float,
    val sizeScale: Float,
    val color: Color,
    val baseAlpha: Float,
    val isStarburst: Boolean,
    val tiltRad: Float,
    val periodSec: Float,
    val phaseSec: Float
)

private fun mixGlitterHash(a: Int, b: Int, c: Int): Int {
    var h = a * -0x61c88647
    h = (h xor (b * 0x27d4eb2d)) * 0x165667b1
    h = (h xor (c * -0x4498517b))
    h = h xor (h ushr 15)
    h *= 0x2c1b3c6d
    h = h xor (h ushr 12)
    h *= 0x297a2d39
    h = h xor (h ushr 15)
    return h
}

private fun hashToUnitFloat(hash: Int): Float {
    return (hash ushr 8).toFloat() / (1 shl 24).toFloat()
}

internal fun sampleGlitterParticle(
    seed: Int,
    index: Int,
    cycle: Int
): GlitterParticle {
    val h0 = mixGlitterHash(seed, index, cycle * 17 + 1)
    val h1 = mixGlitterHash(seed xor 0x3C6EF372, index * 3 + 7, cycle * 31 + 3)
    val h2 = mixGlitterHash(seed + 0x7F4A7C15, index * 5 + 13, cycle * 43 + 5)
    val h3 = mixGlitterHash(seed xor -0x50693481, index * 11 + 19, cycle * 59 + 11)
    val h4 = mixGlitterHash(seed + 0x1B873593, index * 13 + 23, cycle * 71 + 13)

    // Uniform radial area distribution between inner groove edge and outer rim
    val radiusFrac = sqrt(hashToUnitFloat(h0).coerceIn(0f, 1f))
    val angleRad = hashToUnitFloat(h1) * (2.0 * PI).toFloat()

    // Heavy-tailed random size: lots of fine micro-dust plus occasional larger hero sparkles
    val rawSize = hashToUnitFloat(h2)
    val sizeScale = 0.40f + rawSize.pow(1.75f) * 1.95f

    val colorIdx = (h3 and 0x7FFFFFFF) % VINYL_GLITTER_PALETTE.size
    val color = VINYL_GLITTER_PALETTE[colorIdx]
    val baseAlpha = 0.42f + hashToUnitFloat(h4) * 0.56f

    val starRoll = hashToUnitFloat(mixGlitterHash(h1, h3, cycle + 9))
    val isStarburst = starRoll > 0.72f || sizeScale > 1.48f
    val tiltRad = hashToUnitFloat(mixGlitterHash(h2, h4, index)) * (PI / 2.0).toFloat()

    // Per-slot timing stays anchored to index (cycle = 0) so cycles advance monotonically
    val tHash = mixGlitterHash(seed, index, 0x9E3779B)
    val pHash = mixGlitterHash(seed xor 0x6A09E667, index, 0x243F6A88)
    val periodSec = 1.25f + hashToUnitFloat(tHash) * 2.55f
    val phaseSec = hashToUnitFloat(pHash) * periodSec

    return GlitterParticle(
        radiusFrac = radiusFrac,
        angleRad = angleRad,
        sizeScale = sizeScale,
        color = color,
        baseAlpha = baseAlpha,
        isStarburst = isStarburst,
        tiltRad = tiltRad,
        periodSec = periodSec,
        phaseSec = phaseSec
    )
}

private fun DrawScope.drawGlitterStarburst(
    pos: Offset,
    armLength: Float,
    color: Color,
    alpha: Float,
    tiltRad: Float
) {
    val clampedAlpha = alpha.coerceIn(0f, 1f)
    if (clampedAlpha <= 0.02f || armLength <= 0.5f) return

    // Soft colored halo glow behind bright sparkles
    drawCircle(
        color = color.copy(alpha = clampedAlpha * 0.28f),
        radius = armLength * 0.85f,
        center = pos
    )

    val halfThickness = (armLength * 0.16f).coerceAtLeast(0.7f)
    val c1 = cos(tiltRad)
    val s1 = sin(tiltRad)
    val c2 = -s1
    val s2 = c1

    // Crossed sharp 4-point star glint arms
    drawLine(
        color = color.copy(alpha = clampedAlpha * 0.90f),
        start = Offset(pos.x - c1 * armLength, pos.y - s1 * armLength),
        end = Offset(pos.x + c1 * armLength, pos.y + s1 * armLength),
        strokeWidth = halfThickness * 1.45f,
        cap = StrokeCap.Round
    )
    drawLine(
        color = color.copy(alpha = clampedAlpha * 0.90f),
        start = Offset(pos.x - c2 * armLength * 0.82f, pos.y - s2 * armLength * 0.82f),
        end = Offset(pos.x + c2 * armLength * 0.82f, pos.y + s2 * armLength * 0.82f),
        strokeWidth = halfThickness * 1.3f,
        cap = StrokeCap.Round
    )

    // White-hot specular core
    drawCircle(
        color = Color.White.copy(alpha = (clampedAlpha * 1.1f).coerceAtMost(1f)),
        radius = (armLength * 0.24f).coerceAtLeast(0.9f),
        center = pos
    )
}

private fun DrawScope.drawEmbeddedVinylGlitter(
    center: Offset,
    radius: Float,
    grooveStartRatio: Float,
    flakeCount: Int,
    seed: Int
) {
    val innerR = radius * grooveStartRatio
    val outerR = radius * 0.958f
    val ringSpan = outerR - innerR
    val baseDotR = (radius * 0.0046f).coerceAtLeast(0.7f)

    for (i in 0 until flakeCount) {
        val flake = sampleGlitterParticle(seed = seed, index = i, cycle = 0)
        val r = innerR + flake.radiusFrac * ringSpan
        val pos = Offset(
            x = center.x + cos(flake.angleRad) * r,
            y = center.y + sin(flake.angleRad) * r
        )
        val dotR = (baseDotR * flake.sizeScale).coerceAtLeast(0.65f)
        if (flake.isStarburst && radius >= 80f) {
            drawGlitterStarburst(
                pos = pos,
                armLength = dotR * 2.5f,
                color = flake.color,
                alpha = flake.baseAlpha * 0.72f,
                tiltRad = flake.tiltRad
            )
        } else {
            drawCircle(
                color = flake.color.copy(alpha = flake.baseAlpha * 0.68f),
                radius = dotR,
                center = pos
            )
        }
    }
}

@Composable
private fun VinylGlitterSparkleOverlay(
    grooveStartRatio: Float,
    glitterTimeProvider: () -> Float,
    reduceAnimation: Boolean,
    modifier: Modifier = Modifier
) {
    val sessionSeed = remember { Random.nextInt() }
    val currentTimeProvider by rememberUpdatedState(glitterTimeProvider)

    Spacer(
        modifier = modifier.drawBehind {
            if (reduceAnimation) return@drawBehind
            val center = Offset(size.width / 2f, size.height / 2f)
            val radius = size.minDimension * 0.485f
            if (radius <= 0f) return@drawBehind

            val innerR = radius * grooveStartRatio
            val outerR = radius * 0.958f
            val ringSpan = outerR - innerR
            val baseDotR = (radius * 0.0052f).coerceAtLeast(0.8f)
            val timeSec = currentTimeProvider()
            val sparkleSlots = 96

            for (i in 0 until sparkleSlots) {
                val slotTiming = sampleGlitterParticle(seed = sessionSeed, index = i, cycle = 0)
                val shifted = timeSec + slotTiming.phaseSec
                val cycle = floor(shifted / slotTiming.periodSec).toInt()
                val localPhase = (shifted / slotTiming.periodSec) - cycle

                // Each flake spends ~65% of its cycle fading smoothly in, flashing, and fading out,
                // then stays hidden briefly before popping up at a brand-new random position, color & size!
                val activeWindow = 0.68f
                if (localPhase > activeWindow) continue
                val u = localPhase / activeWindow
                val twinkle = sin(u * PI.toFloat()).coerceIn(0f, 1f).pow(1.45f)
                if (twinkle <= 0.03f) continue

                val flake = if (cycle == 0) slotTiming else sampleGlitterParticle(seed = sessionSeed, index = i, cycle = cycle)
                val r = innerR + flake.radiusFrac * ringSpan
                val pos = Offset(
                    x = center.x + cos(flake.angleRad) * r,
                    y = center.y + sin(flake.angleRad) * r
                )
                val alpha = (flake.baseAlpha * twinkle).coerceIn(0f, 1f)
                val dynamicScale = 0.72f + 0.46f * twinkle
                val dotR = (baseDotR * flake.sizeScale * dynamicScale).coerceAtLeast(0.75f)

                if (flake.isStarburst) {
                    drawGlitterStarburst(
                        pos = pos,
                        armLength = dotR * 3.1f,
                        color = flake.color,
                        alpha = alpha,
                        tiltRad = flake.tiltRad + timeSec * 0.35f
                    )
                } else {
                    drawCircle(
                        color = flake.color.copy(alpha = alpha * 0.34f),
                        radius = dotR * 2.0f,
                        center = pos
                    )
                    drawCircle(
                        color = flake.color.copy(alpha = alpha),
                        radius = dotR,
                        center = pos
                    )
                    if (twinkle > 0.62f) {
                        drawCircle(
                            color = Color.White.copy(alpha = (twinkle - 0.5f) * 1.4f),
                            radius = (dotR * 0.48f).coerceAtLeast(0.6f),
                            center = pos
                        )
                    }
                }
            }
        }
    )
}

data class TonearmGeometry(
    val pivot: Offset,
    val curveAnchor: Offset,
    val elbow: Offset,
    val headshellStart: Offset,
    val stylus: Offset,
    val mainDir: Offset,
    val headDir: Offset,
    val restPost: Offset,
    val parkDir: Offset,
    val playStartDeg: Float,
    val playEndDeg: Float,
    val parkDeg: Float,
    val vinylCenter: Offset,
    val vinylRadius: Float
)

private fun stylusPointForArmAngle(
    pivot: Offset,
    armLength: Float,
    angleDeg: Float
): Offset {
    val rad = angleDeg * (PI / 180.0)
    val mainDir = Offset(cos(rad).toFloat(), sin(rad).toFloat())
    val elbow = pivot + mainDir * (armLength * 0.78f)
    val headRad = (angleDeg + 18f) * (PI / 180.0)
    val headDir = Offset(cos(headRad).toFloat(), sin(headRad).toFloat())
    return elbow + headDir * (armLength * 0.25f)
}

private fun solveArmAngleForVinylRadius(
    pivot: Offset,
    armLength: Float,
    vinylCenter: Offset,
    targetRadius: Float
): Float {
    val dirToCenterDeg = (atan2(
        (vinylCenter.y - pivot.y).toDouble(),
        (vinylCenter.x - pivot.x).toDouble()
    ) * 180.0 / PI).toFloat()
    // Stylus vector leads main arm angle by ~4.34 deg due to the 18 deg headshell offset.
    val closestDeg = dirToCenterDeg - 4.4f
    var lo = closestDeg - 92f
    var hi = closestDeg
    repeat(24) {
        val mid = 0.5f * (lo + hi)
        val s = stylusPointForArmAngle(pivot, armLength, mid)
        val dist = hypot(s.x - vinylCenter.x, s.y - vinylCenter.y)
        if (dist > targetRadius) {
            lo = mid
        } else {
            hi = mid
        }
    }
    return 0.5f * (lo + hi)
}

private data class TonearmBaseGeometry(
    val pivot: Offset,
    val armLength: Float,
    val vinylCenter: Offset,
    val vinylRadius: Float,
    val parkDeg: Float,
    val playStartDeg: Float,
    val playEndDeg: Float,
    val parkDir: Offset,
    val restPost: Offset
)

private fun computeTonearmBaseGeometry(
    width: Float,
    height: Float,
    isLandscape: Boolean,
    landscapeFullDisc: Boolean
): TonearmBaseGeometry {
    val showCropped = !isLandscape || !landscapeFullDisc
    val discSize = when {
        isLandscape && !landscapeFullDisc -> height * 1.16f
        isLandscape -> minOf(width * 0.86f, height * 0.94f)
        else -> minOf(width * 1.56f, height * 0.75f)
    }
    val vinylRadius = discSize * 0.485f
    val vinylCenter = Offset(
        x = if (showCropped) {
            if (isLandscape) width * 0.14f else width * 0.125f
        } else {
            width * 0.42f
        },
        y = if (isLandscape) height * 0.50f else height * 0.285f
    )

    val pivot = if (isLandscape) {
        Offset(
            x = minOf(width * 0.88f, vinylCenter.x + vinylRadius * 1.18f),
            y = maxOf(height * 0.13f, vinylCenter.y - vinylRadius * 0.68f)
        )
    } else {
        Offset(width * 0.905f, height * 0.095f)
    }

    val distPivotToCenter = hypot(pivot.x - vinylCenter.x, pivot.y - vinylCenter.y)
    val armLength = if (isLandscape) {
        maxOf(minOf(width, height) * 0.66f, distPivotToCenter * 0.96f)
    } else {
        maxOf(minOf(width * 0.88f, height * 0.41f), distPivotToCenter * 0.92f)
    }

    val parkDeg = solveArmAngleForVinylRadius(pivot, armLength, vinylCenter, vinylRadius * 1.13f)
    val playStartDeg = solveArmAngleForVinylRadius(pivot, armLength, vinylCenter, vinylRadius * 0.968f)
    val playEndDeg = solveArmAngleForVinylRadius(pivot, armLength, vinylCenter, vinylRadius * 0.555f)
    val parkRad = parkDeg * (PI / 180.0)
    val parkDir = Offset(cos(parkRad).toFloat(), sin(parkRad).toFloat())
    val restPost = pivot + parkDir * (armLength * 0.70f)

    return TonearmBaseGeometry(
        pivot = pivot,
        armLength = armLength,
        vinylCenter = vinylCenter,
        vinylRadius = vinylRadius,
        parkDeg = parkDeg,
        playStartDeg = playStartDeg,
        playEndDeg = playEndDeg,
        parkDir = parkDir,
        restPost = restPost
    )
}

private fun buildTonearmGeometry(
    base: TonearmBaseGeometry,
    fraction: Float,
    parkFactor: Float,
    armLift: Float,
    densityScale: Float
): TonearmGeometry {
    val activePlayDeg = base.playStartDeg + fraction.coerceIn(0f, 1f) * (base.playEndDeg - base.playStartDeg)
    val p = parkFactor.coerceIn(0f, 1f)
    val liftSwingDeg = -6.5f * armLift.coerceIn(0f, 1f) * (1f - p)
    val angleDeg = activePlayDeg * (1f - p) + base.parkDeg * p + liftSwingDeg

    val rad = angleDeg * (PI / 180.0)
    val mainDir = Offset(cos(rad).toFloat(), sin(rad).toFloat())

    val liftShift = Offset(
        x = -2.5f * densityScale * armLift,
        y = -5.5f * densityScale * armLift
    )

    val curveAnchor = base.pivot + mainDir * (base.armLength * 0.56f) + liftShift * 0.45f
    val elbow = base.pivot + mainDir * (base.armLength * 0.78f) + liftShift * 0.65f
    val headRad = (angleDeg + 18f) * (PI / 180.0)
    val headDir = Offset(cos(headRad).toFloat(), sin(headRad).toFloat())

    val headshellStart = elbow + headDir * (base.armLength * 0.11f) + liftShift * 0.2f
    val stylus = headshellStart + headDir * (base.armLength * 0.14f) + liftShift * 0.15f

    return TonearmGeometry(
        pivot = base.pivot,
        curveAnchor = curveAnchor,
        elbow = elbow,
        headshellStart = headshellStart,
        stylus = stylus,
        mainDir = mainDir,
        headDir = headDir,
        restPost = base.restPost,
        parkDir = base.parkDir,
        playStartDeg = base.playStartDeg,
        playEndDeg = base.playEndDeg,
        parkDeg = base.parkDeg,
        vinylCenter = base.vinylCenter,
        vinylRadius = base.vinylRadius
    )
}

fun computeTonearmGeometry(
    width: Float,
    height: Float,
    isLandscape: Boolean,
    landscapeFullDisc: Boolean,
    fraction: Float,
    parkFactor: Float,
    armLift: Float,
    densityScale: Float
): TonearmGeometry {
    return buildTonearmGeometry(
        base = computeTonearmBaseGeometry(width, height, isLandscape, landscapeFullDisc),
        fraction = fraction,
        parkFactor = parkFactor,
        armLift = armLift,
        densityScale = densityScale
    )
}
