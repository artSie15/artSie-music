package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.model.Track
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

private val ElegantSlideEasing = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * Coordinates interactive drag-to-skip and button-triggered horizontal slide transitions
 * between [com.example.ui.screens.NowPlayingScreen] and cover-art surfaces (Default & Poster).
 */
@Stable
class CoverSlideState {
    var isDragging by mutableStateOf(false)
    var dragOffsetPx by mutableFloatStateOf(0f)
    var containerWidthPx by mutableFloatStateOf(0f)
    var isAnimatingTransition by mutableStateOf(false)
    var transitionProgress by mutableFloatStateOf(1f)
    var commitDirection by mutableIntStateOf(1) // +1 = next (swipe R->L), -1 = prev (swipe L->R)
    var commitFromFraction by mutableFloatStateOf(0f)
    var commitVelocityFracPerSec by mutableFloatStateOf(0f)
    var commitOutgoingTrack by mutableStateOf<Track?>(null)
    var commitIncomingTrack by mutableStateOf<Track?>(null)
    var lastSettledTrackId by mutableStateOf<String?>(null)
    var commitNonce by mutableIntStateOf(0)
        private set

    val isActive: Boolean
        get() = isDragging || isAnimatingTransition || abs(dragOffsetPx) > 0.5f

    fun triggerTransition(
        direction: Int,
        outgoingTrack: Track,
        incomingTrack: Track,
        fromFraction: Float = 0f,
        velocityFracPerSec: Float = 0f
    ) {
        if (outgoingTrack.id == incomingTrack.id) return
        val clampedFrom = fromFraction.coerceIn(0f, 0.96f)
        commitDirection = if (direction >= 0) 1 else -1
        commitOutgoingTrack = outgoingTrack
        commitIncomingTrack = incomingTrack
        commitFromFraction = clampedFrom
        commitVelocityFracPerSec = velocityFracPerSec.coerceIn(0f, 8f)
        transitionProgress = clampedFrom
        isDragging = false
        dragOffsetPx = 0f
        isAnimatingTransition = true
        commitNonce += 1
    }

    fun reset() {
        isDragging = false
        dragOffsetPx = 0f
        isAnimatingTransition = false
        transitionProgress = 1f
        commitOutgoingTrack = null
        commitIncomingTrack = null
    }
}

/**
 * Tracks finger movement 1:1 horizontally when a neighboring track exists,
 * and applies smooth hyperbolic rubber-band damping when pulling past the queue edge.
 */
fun computeCoverSlideDragOffset(
    rawDragPx: Float,
    containerWidthPx: Float,
    hasTarget: Boolean
): Float {
    val width = containerWidthPx.coerceAtLeast(1f)
    return if (hasTarget) {
        val maxSpan = width * 1.12f
        rawDragPx.coerceIn(-maxSpan, maxSpan)
    } else {
        val limit = maxOf(width * 0.22f, 72f)
        val damped = rawDragPx / (1f + abs(rawDragPx) / limit)
        damped.coerceIn(-limit, limit)
    }
}

/**
 * Applies a C2-continuous quintic smootherstep alpha feather along the bottom edge
 * via [BlendMode.DstIn] so album artwork melts completely into the ambient background
 * with zero visible edge or Mach-band seam.
 */
fun Modifier.bottomSmoothFadeMask(
    fadeStartFraction: Float = 0.48f,
    fadeEndFraction: Float = 0.985f
): Modifier = this
    .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
    .drawWithContent {
        drawContent()
        val start = fadeStartFraction.coerceIn(0f, 0.94f)
        val end = fadeEndFraction.coerceIn(start + 0.04f, 1f)
        val steps = 16
        val stops = ArrayList<Pair<Float, Color>>(steps + 3)
        stops += 0.0f to Color.Black
        stops += start to Color.Black
        for (i in 1..steps) {
            val u = i.toFloat() / steps.toFloat()
            val smooth = u * u * u * (u * (u * 6f - 15f) + 10f)
            val alpha = (1f - smooth).coerceIn(0f, 1f)
            val pos = start + (end - start) * u
            stops += pos to Color.Black.copy(alpha = alpha)
        }
        if (end < 1f) {
            stops += 1.0f to Color.Transparent
        }
        drawRect(
            brush = Brush.verticalGradient(colorStops = stops.toTypedArray()),
            blendMode = BlendMode.DstIn
        )
    }

/**
 * Renders full-width sliding cover artwork with live neighbor peeking during drags,
 * velocity-carrying spring settle on swipe release, and smooth ease-out slide on skips.
 */
@Composable
fun SlidingCoverArtwork(
    track: Track,
    prevTrack: Track?,
    nextTrack: Track?,
    state: CoverSlideState,
    reduceAnimation: Boolean,
    swipeDirection: Int = 1,
    sharedKey: String? = null,
    sharedClipShape: Shape = RoundedCornerShape(0.dp),
    slideGap: Dp = 14.dp,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    contentDescriptionSuffix: String = "cover art",
    modifier: Modifier = Modifier
) {
    val currentTrackState by rememberUpdatedState(track)
    val currentReduceAnim by rememberUpdatedState(reduceAnimation)
    var previousObservedTrack by remember { mutableStateOf(track) }
    val progressAnim = remember { Animatable(1f) }

    // Detect external track changes (auto-advance, voice, queue pick, notification) and glide cleanly
    LaunchedEffect(track.id) {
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

    // Drive committed transitions smoothly to completion
    LaunchedEffect(state.commitNonce) {
        if (state.commitNonce == 0 || !state.isAnimatingTransition) return@LaunchedEffect
        val fromFrac = state.commitFromFraction.coerceIn(0f, 0.96f)
        val velFrac = state.commitVelocityFracPerSec.coerceIn(0f, 8f)
        val incomingId = state.commitIncomingTrack?.id

        if (currentReduceAnim) {
            progressAnim.snapTo(1f)
            state.transitionProgress = 1f
        } else {
            progressAnim.snapTo(fromFrac)
            val fromGesture = fromFrac > 0.008f || velFrac > 0.15f
            if (fromGesture) {
                progressAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(dampingRatio = 0.92f, stiffness = 340f),
                    initialVelocity = velFrac
                ) {
                    state.transitionProgress = value
                }
            } else {
                progressAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 390, easing = ElegantSlideEasing)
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

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { sz ->
                if (sz.width > 0) {
                    state.containerWidthPx = sz.width.toFloat()
                }
            }
            .graphicsLayer {
                alpha = targetArtworkAlphaProvider?.invoke() ?: 1f
            }
    ) {
        val isTransitioning = state.isAnimatingTransition &&
            state.commitOutgoingTrack != null &&
            state.commitIncomingTrack != null

        if (isTransitioning) {
            val outgoing = state.commitOutgoingTrack!!
            val incoming = state.commitIncomingTrack!!
            val dir = state.commitDirection.toFloat()

            key("slide_${outgoing.id}") {
                SlidingCoverPane(
                    track = outgoing,
                    contentDescriptionSuffix = contentDescriptionSuffix,
                    slideGap = slideGap,
                    positionFractionProvider = { -dir * state.transitionProgress }
                )
            }
            key("slide_${incoming.id}") {
                SlidingCoverPane(
                    track = incoming,
                    contentDescriptionSuffix = contentDescriptionSuffix,
                    slideGap = slideGap,
                    positionFractionProvider = { dir * (1f - state.transitionProgress) }
                )
            }
        } else {
            val showInteractiveDrag = !reduceAnimation && (state.isDragging || abs(state.dragOffsetPx) > 0.5f)
            if (showInteractiveDrag && prevTrack != null && prevTrack.id != track.id && state.dragOffsetPx > 0.5f) {
                key("slide_${prevTrack.id}") {
                    SlidingCoverPane(
                        track = prevTrack,
                        contentDescriptionSuffix = contentDescriptionSuffix,
                        slideGap = slideGap,
                        positionFractionProvider = {
                            val w = state.containerWidthPx.coerceAtLeast(1f)
                            -1f + (state.dragOffsetPx / w).coerceIn(-1.15f, 1.15f)
                        }
                    )
                }
            }
            if (showInteractiveDrag && nextTrack != null && nextTrack.id != track.id && state.dragOffsetPx < -0.5f) {
                key("slide_${nextTrack.id}") {
                    SlidingCoverPane(
                        track = nextTrack,
                        contentDescriptionSuffix = contentDescriptionSuffix,
                        slideGap = slideGap,
                        positionFractionProvider = {
                            val w = state.containerWidthPx.coerceAtLeast(1f)
                            1f + (state.dragOffsetPx / w).coerceIn(-1.15f, 1.15f)
                        }
                    )
                }
            }
            key("slide_${track.id}") {
                SlidingCoverPane(
                    track = track,
                    contentDescriptionSuffix = contentDescriptionSuffix,
                    slideGap = slideGap,
                    positionFractionProvider = {
                        if (!showInteractiveDrag) 0f
                        else {
                            val w = state.containerWidthPx.coerceAtLeast(1f)
                            (state.dragOffsetPx / w).coerceIn(-1.15f, 1.15f)
                        }
                    },
                    artworkModifier = Modifier.sharedArtworkBounds(
                        sharedKey = sharedKey,
                        clipShape = sharedClipShape
                    )
                )
            }
        }
    }
}

@Composable
private fun SlidingCoverPane(
    track: Track,
    contentDescriptionSuffix: String,
    slideGap: Dp,
    positionFractionProvider: () -> Float,
    artworkModifier: Modifier = Modifier
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                val pos = positionFractionProvider()
                val absP = abs(pos).coerceIn(0f, 1.15f)
                val t = absP.coerceAtMost(1f)
                val stride = size.width + slideGap.toPx()
                translationX = pos * stride
                val scale = 1f - 0.045f * t
                scaleX = scale
                scaleY = scale
                alpha = (1f - t * t * 0.44f).coerceIn(0f, 1f)
            }
    ) {
        ArtworkImage(
            artworkUri = track.artworkUri,
            contentDescription = "${track.title} $contentDescriptionSuffix",
            fallbackIndex = track.title.hashCode(),
            usePlaceholder = false,
            preferHd = true,
            modifier = artworkModifier.fillMaxSize()
        )
    }
}
