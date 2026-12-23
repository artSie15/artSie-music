package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.SpeakerDesign
import com.example.data.model.Track
import com.example.playback.StudioBassTelemetry
import com.example.ui.components.ArtworkCutShape
import com.example.ui.components.ArtworkImage
import com.example.ui.components.ArtworkVisualSlot
import com.example.ui.components.CoverSlideState
import com.example.ui.components.sharedArtworkBounds
import com.example.ui.theme.AmbientPalette
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

internal const val SPEAKER_ARC_START_DEG = -50f
internal const val SPEAKER_ARC_SWEEP_DEG = 124f
internal const val SPEAKER_BOLT_RING_RATIO = 0.942f
internal const val SPEAKER_ARC_RING_RATIO = 1.042f
private const val SPEAKER_MAX_CONE_GAIN = 0.132f
private const val SPEAKER_MAX_SURROUND_GAIN = 0.056f
private const val SPEAKER_WAVE_RING_COUNT = 6
private const val SPEAKER_WAVE_RING_LIFETIME_SEC = 0.78f
private const val SPEAKER_WAVE_COOLDOWN_NS = 135_000_000L
private val SpeakerSlideEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

internal data class SpeakerPalette(
    val flangeOuter: Color,
    val flangeMid: Color,
    val flangeInner: Color,
    val flangeEdgeHighlight: Color,
    val boltBody: Color,
    val boltHighlight: Color,
    val boltSlot: Color,
    val surroundBase: Color,
    val surroundHighlight: Color,
    val surroundShadow: Color,
    val conePrimary: Color,
    val coneSecondary: Color,
    val coneDark: Color,
    val dustCapCollar: Color,
    val accentGlow: Color?,
    val pleatedSurround: Boolean = false,
    val wovenPattern: Boolean = false,
    val brushedRadial: Boolean = false
)

internal fun speakerPaletteFor(
    design: SpeakerDesign,
    ambientPalette: AmbientPalette
): SpeakerPalette = when (design) {
    SpeakerDesign.STUDIO_WOOFER -> SpeakerPalette(
        flangeOuter = Color(0xFF17181B),
        flangeMid = Color(0xFF3E4047),
        flangeInner = Color(0xFF101114),
        flangeEdgeHighlight = Color(0xFFC8CCD4),
        boltBody = Color(0xFF9EA3AC),
        boltHighlight = Color(0xFFEFF2F7),
        boltSlot = Color(0xFF23252A),
        surroundBase = Color(0xFF161619),
        surroundHighlight = Color(0xFF565962),
        surroundShadow = Color(0xFF070709),
        conePrimary = lerp(ambientPalette.vibrant, Color(0xFF8C747D), 0.52f),
        coneSecondary = lerp(ambientPalette.dominant, Color(0xFF6B555E), 0.55f),
        coneDark = lerp(ambientPalette.deepMuted, Color(0xFF2A1D23), 0.50f),
        dustCapCollar = lerp(ambientPalette.dominant, Color(0xFF1D181B), 0.65f),
        accentGlow = null
    )
    SpeakerDesign.CARBON_KEVLAR -> SpeakerPalette(
        flangeOuter = Color(0xFF121316),
        flangeMid = Color(0xFF2B2D33),
        flangeInner = Color(0xFF0B0C0E),
        flangeEdgeHighlight = Color(0xFFD2B46A),
        boltBody = Color(0xFFC69C46),
        boltHighlight = Color(0xFFF6E0A2),
        boltSlot = Color(0xFF2E220E),
        surroundBase = Color(0xFF141518),
        surroundHighlight = Color(0xFF4A4E57),
        surroundShadow = Color(0xFF060608),
        conePrimary = Color(0xFFD8AE34),
        coneSecondary = Color(0xFF9E7818),
        coneDark = Color(0xFF3C2C08),
        dustCapCollar = Color(0xFF1D1B17),
        accentGlow = Color(0xFFF2C94C).copy(alpha = 0.25f),
        wovenPattern = true
    )
    SpeakerDesign.TITANIUM_SILVER -> SpeakerPalette(
        flangeOuter = Color(0xFF58606A),
        flangeMid = Color(0xFFBAC2CC),
        flangeInner = Color(0xFF383E46),
        flangeEdgeHighlight = Color(0xFFF5F8FC),
        boltBody = Color(0xFFDCE2E9),
        boltHighlight = Color(0xFFFFFFFF),
        boltSlot = Color(0xFF3B4048),
        surroundBase = Color(0xFF23272E),
        surroundHighlight = Color(0xFF6B737F),
        surroundShadow = Color(0xFF0D0F12),
        conePrimary = Color(0xFFCDD4DE),
        coneSecondary = Color(0xFF8B94A1),
        coneDark = Color(0xFF3B414B),
        dustCapCollar = Color(0xFFE7ECF2),
        accentGlow = null,
        brushedRadial = true
    )
    SpeakerDesign.AMBER_VINTAGE -> SpeakerPalette(
        flangeOuter = Color(0xFF3A2518),
        flangeMid = Color(0xFF7B5438),
        flangeInner = Color(0xFF26170E),
        flangeEdgeHighlight = Color(0xFFE5C18A),
        boltBody = Color(0xFFD1A45E),
        boltHighlight = Color(0xFFFFE5B8),
        boltSlot = Color(0xFF3B2810),
        surroundBase = Color(0xFF2A211C),
        surroundHighlight = Color(0xFF6E594C),
        surroundShadow = Color(0xFF120C09),
        conePrimary = Color(0xFFD9C7B0),
        coneSecondary = Color(0xFFA69076),
        coneDark = Color(0xFF4F4030),
        dustCapCollar = Color(0xFF573B28),
        accentGlow = null,
        pleatedSurround = true
    )
    SpeakerDesign.OBSIDIAN_NEON -> SpeakerPalette(
        flangeOuter = Color(0xFF0C0D10),
        flangeMid = Color(0xFF23262E),
        flangeInner = Color(0xFF050608),
        flangeEdgeHighlight = lerp(ambientPalette.vibrant, Color.White, 0.35f),
        boltBody = Color(0xFF3A3F4B),
        boltHighlight = Color(0xFF8A94A8),
        boltSlot = Color(0xFF12141A),
        surroundBase = Color(0xFF101116),
        surroundHighlight = Color(0xFF3F4554),
        surroundShadow = Color(0xFF030305),
        conePrimary = Color(0xFF363B47),
        coneSecondary = Color(0xFF1E222B),
        coneDark = Color(0xFF0A0B0F),
        dustCapCollar = lerp(ambientPalette.vibrant, Color.White, 0.25f),
        accentGlow = lerp(ambientPalette.vibrant, ambientPalette.glow, 0.45f)
    )
    SpeakerDesign.PEARL_CERAMIC -> SpeakerPalette(
        flangeOuter = Color(0xFF8D939C),
        flangeMid = Color(0xFFE7EAEE),
        flangeInner = Color(0xFF6E737C),
        flangeEdgeHighlight = Color(0xFFFFFFFF),
        boltBody = Color(0xFFC2C7D0),
        boltHighlight = Color(0xFFFFFFFF),
        boltSlot = Color(0xFF60656E),
        surroundBase = Color(0xFF8A9099),
        surroundHighlight = Color(0xFFD5DAE1),
        surroundShadow = Color(0xFF4A4E56),
        conePrimary = lerp(Color(0xFFF0EFEA), ambientPalette.vibrant, 0.14f),
        coneSecondary = lerp(Color(0xFFC9C7C0), ambientPalette.dominant, 0.18f),
        coneDark = lerp(Color(0xFF7B7973), ambientPalette.deepMuted, 0.22f),
        dustCapCollar = Color(0xFFDADDE2),
        accentGlow = null,
        brushedRadial = true
    )
}

/**
 * Zero-allocation animated motion & acoustic wave state read strictly inside Canvas/graphicsLayer
 * draw lambdas so 60/120fps speaker bounce & sound waves never trigger Compose recomposition.
 */
@Stable
internal class SpeakerMotionState {
    val excursionState = mutableFloatStateOf(0f)
    val surroundFlexState = mutableFloatStateOf(0f)
    val waveEnergyState = mutableFloatStateOf(0f)
    val wavePhaseState = mutableFloatStateOf(0f)
    val ringAgeSec = FloatArray(SPEAKER_WAVE_RING_COUNT) { 1f } // 0f..1f progress; >= 1f = inactive
    val ringStrength = FloatArray(SPEAKER_WAVE_RING_COUNT) { 0f }
    val ringVersionState = mutableFloatStateOf(0f)
    private var nextRingIdx = 0
    private var lastWaveTriggerNs = 0L

    fun spawnRing(strength: Float, nowNs: Long) {
        ringAgeSec[nextRingIdx] = 0f
        ringStrength[nextRingIdx] = strength.coerceIn(0.25f, 1f)
        nextRingIdx = (nextRingIdx + 1) % SPEAKER_WAVE_RING_COUNT
        lastWaveTriggerNs = nowNs
    }

    fun canSpawnRing(nowNs: Long): Boolean = (nowNs - lastWaveTriggerNs) >= SPEAKER_WAVE_COOLDOWN_NS

    fun advanceRings(dtSeconds: Float): Boolean {
        var anyActive = false
        val step = dtSeconds / SPEAKER_WAVE_RING_LIFETIME_SEC
        for (i in 0 until SPEAKER_WAVE_RING_COUNT) {
            if (ringAgeSec[i] < 1f) {
                ringAgeSec[i] = (ringAgeSec[i] + step).coerceAtMost(1f)
                anyActive = true
            }
        }
        return anyActive
    }

    fun reset() {
        excursionState.floatValue = 0f
        surroundFlexState.floatValue = 0f
        waveEnergyState.floatValue = 0f
        ringAgeSec.fill(1f)
        ringStrength.fill(0f)
        ringVersionState.floatValue = 0f
    }
}

@Composable
internal fun rememberSpeakerMotionState(
    isPlaying: Boolean,
    reduceAnimation: Boolean
): SpeakerMotionState {
    val state = remember { SpeakerMotionState() }
    LaunchedEffect(isPlaying, reduceAnimation) {
        if (!isPlaying || reduceAnimation) {
            var lastNs = 0L
            while (
                state.excursionState.floatValue > 0.004f ||
                state.surroundFlexState.floatValue > 0.004f ||
                state.waveEnergyState.floatValue > 0.004f ||
                state.ringAgeSec.any { it < 1f }
            ) {
                withFrameNanos { ns ->
                    val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    lastNs = ns
                    val step = StudioBassTelemetry.stepBounceAndWave(
                        currentExcursion = state.excursionState.floatValue,
                        currentSurroundFlex = state.surroundFlexState.floatValue,
                        currentWaveEnergy = state.waveEnergyState.floatValue,
                        sample = StudioBassTelemetry.BassSample(),
                        dtSeconds = dt,
                        canTriggerWave = false
                    )
                    state.excursionState.floatValue = step.excursion
                    state.surroundFlexState.floatValue = step.surroundFlex
                    state.waveEnergyState.floatValue = step.waveEnergy
                    state.advanceRings(dt)
                    state.ringVersionState.floatValue += 1f
                }
            }
            state.reset()
            return@LaunchedEffect
        }

        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                lastNs = ns
                val audibleMs = StudioBassTelemetry.currentAudiblePositionMs(ns)
                val sample = StudioBassTelemetry.sampleForAudibleTime(
                    audibleMs = audibleMs,
                    nowNs = ns,
                    fallbackLatencyMs = 165L
                )
                val step = StudioBassTelemetry.stepBounceAndWave(
                    currentExcursion = state.excursionState.floatValue,
                    currentSurroundFlex = state.surroundFlexState.floatValue,
                    currentWaveEnergy = state.waveEnergyState.floatValue,
                    sample = sample,
                    dtSeconds = dt,
                    canTriggerWave = state.canSpawnRing(ns)
                )
                if (step.triggeredBeatWave) {
                    val strength = maxOf(step.excursion, sample.punchLevel * 0.9f, sample.waveLevel * 0.72f)
                    state.spawnRing(strength, ns)
                }
                state.excursionState.floatValue = step.excursion
                state.surroundFlexState.floatValue = step.surroundFlex
                state.waveEnergyState.floatValue = step.waveEnergy
                state.wavePhaseState.floatValue = (state.wavePhaseState.floatValue + dt * (2.6f + step.waveEnergy * 5.4f)) % (PI.toFloat() * 2f)
                state.advanceRings(dt)
                state.ringVersionState.floatValue += 1f
            }
        }
    }
    return state
}

/**
 * Samples real-time bass excursion from [StudioBassTelemetry] at display frame rate
 * with zero allocations or Compose recompositions. Smoothly rests at 0f when paused.
 */
@Composable
fun rememberSpeakerBassExcursion(
    isPlaying: Boolean,
    reduceAnimation: Boolean
): State<Float> {
    return rememberSpeakerMotionState(isPlaying = isPlaying, reduceAnimation = reduceAnimation).excursionState
}

internal enum class SpeakerArcTouchZone { NONE, TRACK, THUMB }

/**
 * Pure geometry classifier ensuring touches outside the visible curved scrubber arc
 * (or far from the thumb) NEVER steal swipe-down-to-close or swipe-left/right track changes.
 */
internal fun speakerClassifyArcTouch(
    touch: Offset,
    center: Offset,
    arcRadiusPx: Float,
    progressFraction: Float,
    trackSlopPx: Float,
    thumbSlopPx: Float
): SpeakerArcTouchZone {
    val thumbAngleDeg = SPEAKER_ARC_START_DEG + SPEAKER_ARC_SWEEP_DEG * progressFraction.coerceIn(0f, 1f)
    val thumbRad = Math.toRadians(thumbAngleDeg.toDouble())
    val thumbPos = Offset(
        x = center.x + (cos(thumbRad) * arcRadiusPx).toFloat(),
        y = center.y + (sin(thumbRad) * arcRadiusPx).toFloat()
    )
    if (hypot(touch.x - thumbPos.x, touch.y - thumbPos.y) <= thumbSlopPx) {
        return SpeakerArcTouchZone.THUMB
    }

    val dx = touch.x - center.x
    val dy = touch.y - center.y
    val dist = hypot(dx, dy)
    if (abs(dist - arcRadiusPx) > trackSlopPx) return SpeakerArcTouchZone.NONE
    val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    val minDeg = SPEAKER_ARC_START_DEG - 8f
    val maxDeg = SPEAKER_ARC_START_DEG + SPEAKER_ARC_SWEEP_DEG + 8f
    return if (deg in minDeg..maxDeg) SpeakerArcTouchZone.TRACK else SpeakerArcTouchZone.NONE
}

/**
 * Pure geometry helper for the curved speaker progress scrubber ring.
 */
internal fun speakerProgressFractionFromPoint(
    touch: Offset,
    center: Offset
): Float? {
    val dx = touch.x - center.x
    val dy = touch.y - center.y
    val deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    val clamped = deg.coerceIn(SPEAKER_ARC_START_DEG, SPEAKER_ARC_START_DEG + SPEAKER_ARC_SWEEP_DEG)
    return ((clamped - SPEAKER_ARC_START_DEG) / SPEAKER_ARC_SWEEP_DEG).coerceIn(0f, 1f)
}

/**
 * Photorealistic bass-reactive woofer speaker centerpiece matching the video reference.
 *
 * - Outer bolted metallic flange, mounting screws, and curved progress ring remain rigidly fixed.
 * - Roll surround flexes dynamically outward on kick hits.
 * - Ribbed/woven woofer cone & circular album-art dust cap punch forward in 100% real-time sync
 *   with decoded low-frequency PCM bass from [StudioBassTelemetry].
 */
@Composable
fun SpeakerWooferSkin(
    track: Track,
    prevTrack: Track? = null,
    nextTrack: Track? = null,
    swipeDirection: Int = 1,
    coverSlideState: CoverSlideState? = null,
    design: SpeakerDesign,
    ambientPalette: AmbientPalette,
    isPlaying: Boolean,
    seekState: SmoothSeekState,
    reduceAnimation: Boolean,
    isLandscape: Boolean,
    sharedKey: String? = null,
    sheetRootCoords: LayoutCoordinates? = null,
    configKey: String = "",
    allowSlotMeasurement: Boolean = true,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    onLongPressArtwork: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val motionState = rememberSpeakerMotionState(
        isPlaying = isPlaying,
        reduceAnimation = reduceAnimation
    )
    val spPalette = remember(design, ambientPalette) {
        speakerPaletteFor(design, ambientPalette)
    }
    val density = LocalDensity.current
    val currentSeekState by rememberUpdatedState(seekState)
    val currentOnLongPress by rememberUpdatedState(onLongPressArtwork)
    val currentTrackState by rememberUpdatedState(track)
    val currentReduceAnim by rememberUpdatedState(reduceAnimation)
    val speakerCd = stringResource(R.string.cd_speaker_woofer)

    // Smooth circular cross-slide state driven by NowPlayingScreen's shared horizontal swipe gesture
    var previousObservedTrack by remember { mutableStateOf(track) }
    val slideProgressAnim = remember { Animatable(1f) }
    LaunchedEffect(track.id, coverSlideState) {
        val state = coverSlideState ?: return@LaunchedEffect
        val prev = previousObservedTrack
        previousObservedTrack = track
        if (prev.id == track.id) return@LaunchedEffect
        val alreadySettled = state.lastSettledTrackId == track.id
        if (alreadySettled) {
            state.lastSettledTrackId = null
            return@LaunchedEffect
        }
        val alreadyAnimatingToTrack = state.isAnimatingTransition && state.commitIncomingTrack?.id == track.id
        if (!alreadyAnimatingToTrack && !currentReduceAnim) {
            state.triggerTransition(
                direction = if (swipeDirection >= 0) 1 else -1,
                outgoingTrack = prev,
                incomingTrack = track,
                fromFraction = 0f,
                velocityFracPerSec = 0f
            )
        }
    }
    LaunchedEffect(coverSlideState?.commitNonce) {
        val state = coverSlideState ?: return@LaunchedEffect
        if (state.commitNonce == 0 || !state.isAnimatingTransition) return@LaunchedEffect
        val fromFrac = state.commitFromFraction.coerceIn(0f, 0.96f)
        val velFrac = state.commitVelocityFracPerSec.coerceIn(0f, 8f)
        val incomingId = state.commitIncomingTrack?.id
        if (currentReduceAnim) {
            slideProgressAnim.snapTo(1f)
            state.transitionProgress = 1f
        } else {
            slideProgressAnim.snapTo(fromFrac)
            val fromGesture = fromFrac > 0.008f || velFrac > 0.15f
            if (fromGesture) {
                slideProgressAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.92f, stiffness = 340f),
                    initialVelocity = velFrac
                ) {
                    state.transitionProgress = value
                }
            } else {
                slideProgressAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 390, easing = SpeakerSlideEasing)
                ) {
                    state.transitionProgress = value
                }
            }
            state.transitionProgress = 1f
        }
        if (incomingId != null) {
            if (currentTrackState.id != incomingId) {
                withTimeoutOrNull(260L) {
                    snapshotFlow { currentTrackState.id }.first { it == incomingId }
                }
            }
            state.lastSettledTrackId = if (currentTrackState.id == incomingId) null else incomingId
        }
        state.isAnimatingTransition = false
        state.commitOutgoingTrack = null
        state.commitIncomingTrack = null
    }

    BoxWithConstraints(
        modifier = modifier.onSizeChanged { sz ->
            if (sz.width > 0 && coverSlideState != null) {
                coverSlideState.containerWidthPx = sz.width.toFloat()
            }
        }
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        // Portrait: lifted upward behind/under the status bar matching Vinyl layout (centerY = 0.285 * H)
        // Landscape: balanced full-height speaker on the left panel with margin for the outer scrubber ring
        val outerRadiusPx = if (isLandscape) {
            minOf(widthPx * 0.42f, heightPx * 0.43f)
        } else {
            minOf(widthPx * 0.665f, heightPx * 0.34f)
        }.coerceAtLeast(10f)

        val centerPx = if (isLandscape) {
            Offset(widthPx * 0.47f, heightPx * 0.50f)
        } else {
            Offset(widthPx * 0.13f, heightPx * 0.285f)
        }

        val dustCapBaseRadiusPx = outerRadiusPx * 0.32f
        val dustCapBaseSizeDp = with(density) { (dustCapBaseRadiusPx * 2f).toDp() }
        val arcRadiusPx = outerRadiusPx * SPEAKER_ARC_RING_RATIO
        val trackHitSlopPx = with(density) { 15.dp.toPx() }
        val thumbHitSlopPx = with(density) { 26.dp.toPx() }
        val rootCoordsRef = rememberUpdatedState(sheetRootCoords)
        val allowMeasureRef = rememberUpdatedState(allowSlotMeasurement)
        val configKeyRef = rememberUpdatedState(configKey)
        val onMeasuredRef = rememberUpdatedState(onTargetArtworkMeasured)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (onLongPressArtwork != null) {
                        Modifier.onCoverLongPressNonBlocking(
                            onLongPress = { currentOnLongPress?.invoke() }
                        )
                    } else {
                        Modifier
                    }
                )
                .pointerInput(centerPx, arcRadiusPx) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val zone = speakerClassifyArcTouch(
                            touch = down.position,
                            center = centerPx,
                            arcRadiusPx = arcRadiusPx,
                            progressFraction = currentSeekState.fraction,
                            trackSlopPx = trackHitSlopPx,
                            thumbSlopPx = thumbHitSlopPx
                        )
                        if (zone == SpeakerArcTouchZone.NONE) return@awaitEachGesture

                        // Only grab immediately when pressing right on the pearl thumb dot.
                        // On the arc track itself, wait for touchSlop so swipe-down & swipe-left/right still work!
                        var scrubbingActive = zone == SpeakerArcTouchZone.THUMB
                        var totalDx = 0f
                        var totalDy = 0f
                        if (scrubbingActive) {
                            down.consume()
                            speakerProgressFractionFromPoint(down.position, centerPx)?.let { frac ->
                                currentSeekState.startOrUpdateDrag(frac)
                            }
                        }
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!change.pressed) {
                                    if (scrubbingActive) {
                                        currentSeekState.finishDrag()
                                    } else if (hypot(totalDx, totalDy) <= touchSlop) {
                                        // Clean tap directly on the progress arc seeks immediately
                                        speakerProgressFractionFromPoint(change.position, centerPx)?.let { frac ->
                                            currentSeekState.seekImmediatelyToFraction(frac)
                                        }
                                    }
                                    break
                                }
                                val delta = change.positionChange()
                                totalDx += delta.x
                                totalDy += delta.y
                                if (!scrubbingActive) {
                                    val moved = hypot(totalDx, totalDy)
                                    if (moved > touchSlop) {
                                        // Compare drag vector against arc unit tangent so perpendicular swipes go to parent
                                        val rx = down.position.x - centerPx.x
                                        val ry = down.position.y - centerPx.y
                                        val rLen = hypot(rx, ry).coerceAtLeast(1f)
                                        val nx = rx / rLen
                                        val ny = ry / rLen
                                        val tx = -ny
                                        val ty = nx
                                        val tang = abs(totalDx * tx + totalDy * ty)
                                        val norm = abs(totalDx * nx + totalDy * ny)
                                        val clearlyVerticalDismiss = abs(totalDy) > abs(totalDx) * 1.15f && totalDy > 0f && abs(nx) < 0.78f
                                        val clearlyHorizontalSkip = abs(totalDx) > abs(totalDy) * 1.25f && abs(ny) > 0.62f
                                        if (tang > norm * 1.35f && !clearlyVerticalDismiss && !clearlyHorizontalSkip) {
                                            scrubbingActive = true
                                            change.consume()
                                            speakerProgressFractionFromPoint(change.position, centerPx)?.let { frac ->
                                                currentSeekState.startOrUpdateDrag(frac)
                                            }
                                        } else {
                                            // Yield cleanly to parent NowPlayingScreen swipe-down / swipe-left-right
                                            return@awaitEachGesture
                                        }
                                    }
                                } else {
                                    change.consume()
                                    speakerProgressFractionFromPoint(change.position, centerPx)?.let { frac ->
                                        currentSeekState.startOrUpdateDrag(frac)
                                    }
                                }
                            }
                        } catch (_: Throwable) {
                            if (scrubbingActive) {
                                currentSeekState.cancelDrag(currentSeekState.displayPositionMs)
                            }
                        }
                    }
                }
        ) {
            // Multi-layer GPU-drawn photorealistic speaker basket, bolts, flexing surround, cone & acoustic sound waves
            Canvas(modifier = Modifier.fillMaxSize()) {
                val exc = motionState.excursionState.floatValue
                val surroundFlex = motionState.surroundFlexState.floatValue
                val waveEnergy = motionState.waveEnergyState.floatValue
                val wavePhase = motionState.wavePhaseState.floatValue
                // Read ring tick so Compose invalidates the draw pass smoothly every frame
                @Suppress("UNUSED_VARIABLE")
                val ringTick = motionState.ringVersionState.floatValue

                drawSpeakerAssembly(
                    center = centerPx,
                    outerRadius = outerRadiusPx,
                    palette = spPalette,
                    excursion = exc,
                    surroundFlex = surroundFlex,
                    waveEnergy = waveEnergy,
                    wavePhase = wavePhase,
                    ringAges = motionState.ringAgeSec,
                    ringStrengths = motionState.ringStrength,
                    showArc = true,
                    progressFraction = seekState.fraction
                )
            }

            // Center album-art dust cap locked 1:1 with the bass-reactive woofer cone excursion
            val dustTopLeftX = (centerPx.x - dustCapBaseRadiusPx).roundToInt()
            val dustTopLeftY = (centerPx.y - dustCapBaseRadiusPx).roundToInt()
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .offset { IntOffset(dustTopLeftX, dustTopLeftY) }
                    .size(dustCapBaseSizeDp)
                    .onGloballyPositioned { coords ->
                        val root = rootCoordsRef.value
                        val cb = onMeasuredRef.value
                        if (allowMeasureRef.value && root != null && root.isAttached && coords.isAttached && cb != null) {
                            val topLeft = root.localPositionOf(coords, Offset.Zero)
                            val w = coords.size.width.toFloat()
                            val h = coords.size.height.toFloat()
                            cb(
                                ArtworkVisualSlot(
                                    leftPx = topLeft.x,
                                    topPx = topLeft.y,
                                    rightPx = topLeft.x + w,
                                    bottomPx = topLeft.y + h,
                                    cutShape = ArtworkCutShape.CIRCLE,
                                    cornerRadiusPx = minOf(w, h) * 0.5f,
                                    configKey = configKeyRef.value
                                )
                            )
                        }
                    }
                    .graphicsLayer {
                        val exc = motionState.excursionState.floatValue
                        val s = 1f + exc * SPEAKER_MAX_CONE_GAIN
                        scaleX = s
                        scaleY = s
                        alpha = targetArtworkAlphaProvider?.invoke() ?: 1f
                    }
                    .clip(CircleShape)
                    .then(
                        if (sharedKey != null && onTargetArtworkMeasured == null) {
                            Modifier.sharedArtworkBounds(sharedKey, CircleShape)
                        } else {
                            Modifier
                        }
                    )
            ) {
                // Smooth horizontal cross-slide inside the circular dust cap when swiping prev/next tracks
                val state = coverSlideState
                val isTransitioning = state != null &&
                    state.isAnimatingTransition &&
                    state.commitOutgoingTrack != null &&
                    state.commitIncomingTrack != null
                val showInteractiveDrag = state != null &&
                    !reduceAnimation &&
                    (state.isDragging || abs(state.dragOffsetPx) > 0.5f)

                if (isTransitioning && state != null) {
                    val outgoing = state.commitOutgoingTrack!!
                    val incoming = state.commitIncomingTrack!!
                    val dir = state.commitDirection.toFloat()
                    key("sp_cap_${outgoing.id}") {
                        DustCapArtworkPane(
                            track = outgoing,
                            contentDescription = speakerCd,
                            fractionProvider = { -dir * state.transitionProgress }
                        )
                    }
                    key("sp_cap_${incoming.id}") {
                        DustCapArtworkPane(
                            track = incoming,
                            contentDescription = speakerCd,
                            fractionProvider = { dir * (1f - state.transitionProgress) }
                        )
                    }
                } else {
                    if (showInteractiveDrag && state != null && prevTrack != null && prevTrack.id != track.id && state.dragOffsetPx > 0.5f) {
                        key("sp_cap_${prevTrack.id}") {
                            DustCapArtworkPane(
                                track = prevTrack,
                                contentDescription = speakerCd,
                                fractionProvider = {
                                    val w = state.containerWidthPx.coerceAtLeast(1f)
                                    -1f + (state.dragOffsetPx / w).coerceIn(-1.15f, 1.15f)
                                }
                            )
                        }
                    }
                    if (showInteractiveDrag && state != null && nextTrack != null && nextTrack.id != track.id && state.dragOffsetPx < -0.5f) {
                        key("sp_cap_${nextTrack.id}") {
                            DustCapArtworkPane(
                                track = nextTrack,
                                contentDescription = speakerCd,
                                fractionProvider = {
                                    val w = state.containerWidthPx.coerceAtLeast(1f)
                                    1f + (state.dragOffsetPx / w).coerceIn(-1.15f, 1.15f)
                                }
                            )
                        }
                    }
                    key("sp_cap_${track.id}") {
                        DustCapArtworkPane(
                            track = track,
                            contentDescription = speakerCd,
                            fractionProvider = {
                                if (!showInteractiveDrag || state == null) 0f
                                else {
                                    val w = state.containerWidthPx.coerceAtLeast(1f)
                                    (state.dragOffsetPx / w).coerceIn(-1.15f, 1.15f)
                                }
                            }
                        )
                    }
                }

                // Glossy convex dust cap dome shading, collar seam, and bass-hit specular flare
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val exc = motionState.excursionState.floatValue
                    val waveE = motionState.waveEnergyState.floatValue
                    val r = size.minDimension * 0.5f
                    val c = Offset(size.width * 0.5f, size.height * 0.5f)
                    // Subtle convex shadow framing the circular dome
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to Color.Transparent,
                            0.66f to Color.Transparent,
                            0.86f to Color.Black.copy(alpha = 0.28f + exc * 0.08f),
                            1.0f to Color.Black.copy(alpha = 0.58f),
                            center = c,
                            radius = r
                        ),
                        radius = r,
                        center = c
                    )
                    // Crisp upper-left dome specular highlight that blooms brighter on kick hits
                    val highlightAlpha = (0.20f + exc * 0.24f + waveE * 0.06f).coerceIn(0f, 0.52f)
                    drawCircle(
                        brush = Brush.radialGradient(
                            0.0f to Color.White.copy(alpha = highlightAlpha),
                            0.42f to Color.White.copy(alpha = highlightAlpha * 0.34f),
                            1.0f to Color.Transparent,
                            center = Offset(c.x - r * 0.28f, c.y - r * 0.32f),
                            radius = r * 0.88f
                        ),
                        radius = r,
                        center = c
                    )
                    // Thin metallic dust-cap collar glue ring with subtle sound-wave rim gleam
                    drawCircle(
                        color = lerp(spPalette.dustCapCollar, Color.White, waveE * 0.22f + exc * 0.14f)
                            .copy(alpha = 0.92f),
                        radius = r - 1.5.dp.toPx(),
                        center = c,
                        style = Stroke(width = 3.dp.toPx())
                    )
                }
            }
        }
    }
}

@Composable
private fun DustCapArtworkPane(
    track: Track,
    contentDescription: String,
    fractionProvider: () -> Float
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val pos = fractionProvider()
                val t = abs(pos).coerceIn(0f, 1f)
                translationX = pos * size.width * 1.05f
                val s = 1f - 0.06f * t
                scaleX = s
                scaleY = s
                alpha = (1f - t * t * 0.45f).coerceIn(0f, 1f)
            }
    ) {
        ArtworkImage(
            artworkUri = track.artworkUri,
            contentDescription = contentDescription,
            fallbackIndex = track.title.hashCode(),
            targetSizePx = 1024,
            usePlaceholder = false,
            preferHd = true,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Draws a compact standalone speaker thumbnail used in the layout picker & design selector grid.
 */
@Composable
fun MiniSpeakerDesignIcon(
    design: SpeakerDesign,
    ambientPalette: AmbientPalette,
    artworkUri: String? = null,
    fallbackSeed: Int = 0,
    size: Dp = 40.dp,
    excursion: Float = 0f,
    modifier: Modifier = Modifier
) {
    val spPalette = remember(design, ambientPalette) { speakerPaletteFor(design, ambientPalette) }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawSpeakerAssembly(
                center = Offset(this.size.width * 0.5f, this.size.height * 0.5f),
                outerRadius = this.size.minDimension * 0.49f,
                palette = spPalette,
                excursion = excursion,
                showArc = false,
                progressFraction = 0f,
                grooveCount = 12,
                boltCount = 8,
                miniMode = true
            )
        }
        val capSize = size * (0.31f * (1f + excursion * SPEAKER_MAX_CONE_GAIN))
        Box(
            modifier = Modifier
                .size(capSize)
                .clip(CircleShape)
                .background(spPalette.dustCapCollar)
        ) {
            ArtworkImage(
                artworkUri = artworkUri,
                contentDescription = design.label,
                fallbackIndex = fallbackSeed,
                targetSizePx = 160,
                usePlaceholder = false,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

internal fun DrawScope.drawSpeakerAssembly(
    center: Offset,
    outerRadius: Float,
    palette: SpeakerPalette,
    excursion: Float,
    showArc: Boolean,
    progressFraction: Float,
    surroundFlex: Float = excursion,
    waveEnergy: Float = 0f,
    wavePhase: Float = 0f,
    ringAges: FloatArray? = null,
    ringStrengths: FloatArray? = null,
    grooveCount: Int = 30,
    boltCount: Int = 8,
    miniMode: Boolean = false
) {
    val exc = excursion.coerceIn(0f, 1f)
    val sFlex = surroundFlex.coerceIn(0f, 1f)
    val waveE = waveEnergy.coerceIn(0f, 1f)
    val coneScale = 1f + exc * SPEAKER_MAX_CONE_GAIN
    val surroundScale = 1f + sFlex * SPEAKER_MAX_SURROUND_GAIN

    // 0. Radiating acoustic sound-wave shockwave rings & breathing bass halo outside the flange
    if (!miniMode) {
        val waveTint = palette.accentGlow ?: lerp(Color.White, palette.conePrimary, 0.28f)
        val haloAlpha = (0.04f + exc * 0.14f + waveE * 0.06f).coerceIn(0f, 0.26f)
        if (haloAlpha > 0.01f) {
            drawCircle(
                brush = Brush.radialGradient(
                    0.76f to Color.Transparent,
                    0.86f to waveTint.copy(alpha = haloAlpha),
                    0.96f to waveTint.copy(alpha = haloAlpha * 0.35f),
                    1.00f to Color.Transparent,
                    center = center,
                    radius = outerRadius * (1.28f + exc * 0.10f)
                ),
                radius = outerRadius * (1.28f + exc * 0.10f),
                center = center
            )
        }
        if (ringAges != null && ringStrengths != null) {
            val count = minOf(ringAges.size, ringStrengths.size)
            for (i in 0 until count) {
                val age = ringAges[i]
                if (age >= 1f || age < 0f) continue
                val str = ringStrengths[i]
                // Ease-out radial expansion mimicking an acoustic pressure wave
                val eased = 1f - (1f - age) * (1f - age)
                val ringR = outerRadius * (0.98f + eased * 0.56f)
                val fade = ((1f - age) * (1f - age) * str).coerceIn(0f, 1f)
                if (fade < 0.01f) continue
                // Outer feathered glow wave
                drawCircle(
                    color = waveTint.copy(alpha = fade * 0.16f),
                    radius = ringR,
                    center = center,
                    style = Stroke(width = (outerRadius * (0.026f + eased * 0.020f)).coerceAtLeast(3f))
                )
                // Crisp inner wavefront crest
                drawCircle(
                    color = Color.White.copy(alpha = fade * 0.32f),
                    radius = ringR,
                    center = center,
                    style = Stroke(width = (outerRadius * (0.0085f * (1f - age * 0.45f))).coerceAtLeast(1.4f))
                )
            }
        }
    }

    // 1. Cast drop shadow on the ambient background (deepens subtly as cone pushes toward viewer)
    if (!miniMode) {
        val shadowOffset = Offset(outerRadius * 0.045f, outerRadius * 0.055f)
        drawCircle(
            brush = Brush.radialGradient(
                0.76f to Color.Black.copy(alpha = (0.78f + exc * 0.10f).coerceAtMost(0.92f)),
                0.90f to Color.Black.copy(alpha = 0.34f),
                1.0f to Color.Transparent,
                center = center + shadowOffset,
                radius = outerRadius * 1.14f
            ),
            radius = outerRadius * 1.14f,
            center = center + shadowOffset
        )
    }

    // 2. Outer metallic mounting flange / basket ring
    val flangeOuterR = outerRadius
    val surroundOuterR = outerRadius * 0.875f
    drawCircle(
        brush = Brush.sweepGradient(
            0.00f to palette.flangeOuter,
            0.12f to palette.flangeMid,
            0.24f to palette.flangeOuter,
            0.38f to palette.flangeEdgeHighlight.copy(alpha = 0.75f),
            0.52f to palette.flangeOuter,
            0.66f to palette.flangeMid,
            0.80f to palette.flangeOuter,
            0.91f to palette.flangeEdgeHighlight.copy(alpha = 0.82f),
            1.00f to palette.flangeOuter,
            center = center
        ),
        radius = flangeOuterR,
        center = center
    )
    // Chamfered bright outer edge lip
    drawCircle(
        color = palette.flangeEdgeHighlight.copy(alpha = if (miniMode) 0.45f else 0.55f),
        radius = flangeOuterR - (outerRadius * 0.008f),
        center = center,
        style = Stroke(width = (outerRadius * 0.016f).coerceAtLeast(1f))
    )
    // Dark recessed mounting gasket seam around outer surround
    drawCircle(
        color = palette.flangeInner,
        radius = surroundOuterR + outerRadius * 0.015f,
        center = center
    )

    // 3. Optional bass-reactive LED ring (Sub Glow design)
    val accentGlow = palette.accentGlow
    if (accentGlow != null) {
        val glowAlpha = if (miniMode) 0.55f else (0.30f + exc * 0.70f).coerceIn(0f, 1f)
        val glowRadius = outerRadius * 0.892f
        drawCircle(
            color = accentGlow.copy(alpha = glowAlpha),
            radius = glowRadius,
            center = center,
            style = Stroke(width = (outerRadius * (0.018f + exc * 0.012f)).coerceAtLeast(1.5f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                0.78f to Color.Transparent,
                0.88f to accentGlow.copy(alpha = glowAlpha * 0.45f),
                0.96f to accentGlow.copy(alpha = glowAlpha * 0.16f),
                1.0f to Color.Transparent,
                center = center,
                radius = outerRadius * 1.03f
            ),
            radius = outerRadius * 1.03f,
            center = center
        )
    }

    // 4. Recessed mounting bolts centered cleanly on the metallic flange (inside the outer scrubber ring)
    val boltRingR = outerRadius * SPEAKER_BOLT_RING_RATIO
    val boltR = outerRadius * 0.024f
    val startBoltAngle = -52.0
    for (i in 0 until boltCount) {
        val deg = startBoltAngle + (360.0 / boltCount) * i
        val rad = Math.toRadians(deg)
        val bx = center.x + (cos(rad) * boltRingR).toFloat()
        val by = center.y + (sin(rad) * boltRingR).toFloat()
        val bc = Offset(bx, by)

        // Bolt socket recess
        drawCircle(
            color = Color.Black.copy(alpha = 0.72f),
            radius = boltR * 1.25f,
            center = bc
        )
        // Metallic dome head
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to palette.boltHighlight,
                0.55f to palette.boltBody,
                1.0f to Color.Black.copy(alpha = 0.78f),
                center = Offset(bx - boltR * 0.25f, by - boltR * 0.25f),
                radius = boltR * 1.2f
            ),
            radius = boltR,
            center = bc
        )
        if (!miniMode) {
            val slotLen = boltR * 0.56f
            val rotRad = rad + 0.4
            val dx = (cos(rotRad) * slotLen).toFloat()
            val dy = (sin(rotRad) * slotLen).toFloat()
            drawLine(
                color = palette.boltSlot,
                start = Offset(bx - dx, by - dy),
                end = Offset(bx + dx, by + dy),
                strokeWidth = (boltR * 0.28f).coerceAtLeast(1f),
                cap = StrokeCap.Round
            )
            drawLine(
                color = palette.boltSlot,
                start = Offset(bx + dy, by - dx),
                end = Offset(bx - dy, by + dx),
                strokeWidth = (boltR * 0.28f).coerceAtLeast(1f),
                cap = StrokeCap.Round
            )
        }
    }

    // 5. Flexing roll surround (rubber or pleated cloth)
    val coneOuterBaseR = outerRadius * 0.69f
    val activeSurroundOuterR = surroundOuterR * (1f + (surroundScale - 1f) * 0.45f)
    val activeConeOuterR = coneOuterBaseR * coneScale

    // Deep surround outer trough
    drawCircle(
        color = palette.surroundShadow,
        radius = activeSurroundOuterR,
        center = center
    )

    if (palette.pleatedSurround) {
        // Vintage accordion-pleated cloth surround (5 crisp concentric ridges)
        val pleats = 5
        val span = (activeSurroundOuterR - activeConeOuterR * 0.96f).coerceAtLeast(2f)
        for (p in 0 until pleats) {
            val t = p.toFloat() / pleats.toFloat()
            val r = activeSurroundOuterR - span * (t + 0.1f)
            val ridgeW = (span / pleats) * 0.9f
            drawCircle(
                color = if (p % 2 == 0) palette.surroundHighlight.copy(alpha = 0.72f) else palette.surroundBase,
                radius = r,
                center = center,
                style = Stroke(width = ridgeW.coerceAtLeast(1f))
            )
        }
    } else {
        // Sculpted glossy rubber half-roll surround
        val rollR = (activeSurroundOuterR + activeConeOuterR * 0.97f) * 0.5f
        val rollW = (activeSurroundOuterR - activeConeOuterR * 0.95f).coerceAtLeast(2f)
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to palette.surroundShadow,
                0.76f to palette.surroundShadow,
                0.84f to palette.surroundBase,
                0.90f to lerp(palette.surroundHighlight, Color.White, exc * 0.18f),
                0.95f to palette.surroundBase,
                1.0f to palette.surroundShadow,
                center = center,
                radius = activeSurroundOuterR
            ),
            radius = rollR,
            center = center,
            style = Stroke(width = rollW)
        )
        // Curved specular highlight arc along the upper-right crest of the rubber surround
        drawArc(
            color = Color.White.copy(alpha = 0.18f + exc * 0.28f + sFlex * 0.12f),
            startAngle = -68f,
            sweepAngle = 112f,
            useCenter = false,
            topLeft = Offset(center.x - rollR * 1.02f, center.y - rollR * 1.02f),
            size = Size(rollR * 2.04f, rollR * 2.04f),
            style = Stroke(width = (rollW * (0.18f + exc * 0.08f)).coerceAtLeast(1f), cap = StrokeCap.Round)
        )
    }

    // 6. Bass-reactive concentric ribbed woofer cone
    val coneClipPath = Path().apply {
        addOval(Rect(center = center, radius = activeConeOuterR))
    }
    clipPath(coneClipPath) {
        // Base 3D curved cone shading (deep center shadow plunging into dust cap, bright outer slope)
        val brightnessLift = exc * 0.18f + waveE * 0.06f
        val cPrimary = lerp(palette.conePrimary, Color.White, brightnessLift.coerceAtMost(0.30f))
        val cSecondary = lerp(palette.coneSecondary, Color.White, (brightnessLift * 0.52f).coerceAtMost(0.18f))
        drawCircle(
            brush = Brush.radialGradient(
                0.00f to palette.coneDark,
                0.38f to palette.coneDark,
                0.56f to cSecondary,
                0.82f to cPrimary,
                0.96f to lerp(cSecondary, palette.coneDark, 0.55f),
                1.00f to palette.coneDark,
                center = center,
                radius = activeConeOuterR
            ),
            radius = activeConeOuterR,
            center = center
        )

        // Directional studio cone sheen (gives unmistakable photorealistic conical curvature)
        drawCircle(
            brush = Brush.sweepGradient(
                0.00f to Color.White.copy(alpha = 0.22f + exc * 0.14f),
                0.15f to Color.Black.copy(alpha = 0.26f),
                0.32f to Color.White.copy(alpha = 0.08f + waveE * 0.06f),
                0.48f to Color.Black.copy(alpha = 0.34f),
                0.68f to Color.White.copy(alpha = 0.28f + exc * 0.16f),
                0.84f to Color.Black.copy(alpha = 0.20f),
                1.00f to Color.White.copy(alpha = 0.22f + exc * 0.14f),
                center = center
            ),
            radius = activeConeOuterR,
            center = center
        )

        // Fine concentric acoustic corrugation ribs with traveling radial sound-wave crests
        val dustCapInnerR = outerRadius * 0.32f * coneScale
        val ribStep = (activeConeOuterR - dustCapInnerR) / grooveCount.coerceAtLeast(1)
        val ribStroke = (ribStep * 0.38f).coerceAtLeast(0.7f)
        for (i in 1 until grooveCount) {
            val t = i.toFloat() / grooveCount.toFloat()
            val r = dustCapInnerR + i * ribStep
            val isLight = i % 2 == 0
            val baseAlpha = if (palette.brushedRadial) 0.12f else 0.20f
            // Traveling acoustic ripple propagating outward from the dust cap collar toward the surround
            val waveCrest = if (!miniMode && waveE > 0.01f) {
                val s = sin((t * 11f - wavePhase).toDouble()).toFloat()
                ((s * 0.5f + 0.5f) * waveE * (1f - t * 0.35f)).coerceIn(0f, 1f)
            } else {
                0f
            }
            drawCircle(
                color = if (isLight) {
                    Color.White.copy(alpha = (baseAlpha * (0.75f + exc * 0.65f) + waveCrest * 0.22f).coerceIn(0f, 0.68f))
                } else {
                    Color.Black.copy(alpha = (baseAlpha * 1.45f * (1f - waveCrest * 0.25f)).coerceIn(0f, 0.55f))
                },
                radius = r,
                center = center,
                style = Stroke(width = ribStroke)
            )
        }

        // Woven Kevlar crosshatch texture overlay for CARBON_KEVLAR design
        if (palette.wovenPattern && !miniMode) {
            val gridLines = 26
            val step = (activeConeOuterR * 2f) / gridLines
            for (g in -gridLines..gridLines) {
                val off = g * step
                drawLine(
                    color = Color.Black.copy(alpha = 0.22f),
                    start = Offset(center.x - activeConeOuterR, center.y + off),
                    end = Offset(center.x + activeConeOuterR, center.y + off - activeConeOuterR * 0.6f),
                    strokeWidth = step * 0.24f
                )
            }
        }

        // Inner contact shadow ring right beneath the raised dust cap collar
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color.Transparent,
                0.76f to Color.Black.copy(alpha = 0.55f),
                1.0f to Color.Transparent,
                center = center,
                radius = dustCapInnerR * 1.24f
            ),
            radius = dustCapInnerR * 1.24f,
            center = center
        )
    }

    // 7. Curved white progress arc & glowing pearl thumb floating cleanly OUTSIDE the bolted metallic flange
    if (showArc) {
        val arcR = outerRadius * SPEAKER_ARC_RING_RATIO
        val topLeft = Offset(center.x - arcR, center.y - arcR)
        val arcSize = Size(arcR * 2f, arcR * 2f)
        val trackWidth = (outerRadius * 0.011f).coerceIn(2.5f, 4.5f)
        val activeWidth = (outerRadius * 0.015f).coerceIn(3.5f, 6.0f)

        // Soft recessed dark halo behind the arc so the white scrubber pops cleanly off the ambient background
        if (!miniMode) {
            drawArc(
                color = Color.Black.copy(alpha = 0.28f),
                startAngle = SPEAKER_ARC_START_DEG,
                sweepAngle = SPEAKER_ARC_SWEEP_DEG,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = trackWidth * 2.8f, cap = StrokeCap.Round)
            )
        }

        // Subtle translucent track curve
        drawArc(
            color = Color.White.copy(alpha = 0.26f),
            startAngle = SPEAKER_ARC_START_DEG,
            sweepAngle = SPEAKER_ARC_SWEEP_DEG,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = trackWidth, cap = StrokeCap.Round)
        )

        val clamped = progressFraction.coerceIn(0f, 1f)
        val progressSweep = SPEAKER_ARC_SWEEP_DEG * clamped
        if (progressSweep > 0.3f) {
            drawArc(
                color = Color.White.copy(alpha = 0.96f),
                startAngle = SPEAKER_ARC_START_DEG,
                sweepAngle = progressSweep,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = activeWidth, cap = StrokeCap.Round)
            )
        }

        val thumbRad = Math.toRadians((SPEAKER_ARC_START_DEG + progressSweep).toDouble())
        val tx = center.x + (cos(thumbRad) * arcR).toFloat()
        val ty = center.y + (sin(thumbRad) * arcR).toFloat()
        val thumbCenter = Offset(tx, ty)
        val glowR = (outerRadius * 0.044f).coerceIn(10f, 22f)
        drawCircle(
            brush = Brush.radialGradient(
                0.0f to Color.White.copy(alpha = 0.85f),
                0.45f to Color.White.copy(alpha = 0.28f),
                1.0f to Color.Transparent,
                center = thumbCenter,
                radius = glowR
            ),
            radius = glowR,
            center = thumbCenter
        )
        drawCircle(
            color = Color.White,
            radius = (outerRadius * 0.020f).coerceIn(5.5f, 9.5f),
            center = thumbCenter
        )
    }
}
