package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

enum class ArtworkCutShape {
    RECTANGLE,
    ROUNDED_RECT,
    CIRCLE,
    POSTER_ARCH
}

data class ArtworkVisualSlot(
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float,
    val cutShape: ArtworkCutShape,
    val cornerRadiusPx: Float = 0f,
    val posterLeftLiftPx: Float = 0f,
    val posterRightLiftPx: Float = 0f,
    val posterDipPx: Float = 0f,
    val configKey: String = ""
) {
    val widthPx: Float get() = (rightPx - leftPx).coerceAtLeast(1f)
    val heightPx: Float get() = (bottomPx - topPx).coerceAtLeast(1f)
    val isValid: Boolean get() = widthPx > 2f && heightPx > 2f
}

data class MorphingArtworkRect(
    val leftPx: Float,
    val topPx: Float,
    val rightPx: Float,
    val bottomPx: Float
) {
    val widthPx: Float get() = (rightPx - leftPx).coerceAtLeast(1f)
    val heightPx: Float get() = (bottomPx - topPx).coerceAtLeast(1f)
}

/**
 * Pure gesture & transition math for interactive finger-following MiniPlayer <-> NowPlaying sheet.
 */
fun computeSheetExpandProgress(
    offsetPx: Float,
    containerHeightPx: Float
): Float {
    val safeHeight = containerHeightPx.coerceAtLeast(1f)
    return (1f - (offsetPx / safeHeight)).coerceIn(0f, 1f)
}

fun computeArtworkMorphProgress(
    offsetPx: Float,
    anchorTopPx: Float
): Float {
    val safeAnchor = anchorTopPx.coerceAtLeast(1f)
    return (1f - (offsetPx / safeAnchor)).coerceIn(0f, 1f)
}

/**
 * Computes the vertical sheet translation [offsetPx] (in 0..anchorTopPx) where cover art
 * transitions between riding rigidly attached inside Now Playing and detaching into the
 * MiniPlayer (and vice versa when opening).
 *
 * Above [detachOffsetPx] (`offsetPx <= detachOffsetPx`), cover art remains attached inside
 * the full-opacity Now Playing sheet as it follows the finger 1:1. Inside
 * `[detachOffsetPx, anchorTopPx]` at the bottom, where Now Playing's cover art reaches/touches
 * the MiniPlayer cover art, it detaches and morphs cleanly between `targetSlot + detachOffsetPx`
 * and `miniSlot`.
 */
fun computeArtworkDetachOffsetPx(
    anchorTopPx: Float,
    miniSlot: ArtworkVisualSlot,
    targetSlot: ArtworkVisualSlot,
    handoffSpanPx: Float
): Float {
    val safeAnchor = anchorTopPx.coerceAtLeast(1f)
    val safeSpan = handoffSpanPx.coerceIn(1f, safeAnchor * 0.40f)
    val baseDetach = safeAnchor - safeSpan
    val topReachOffset = miniSlot.topPx - targetSlot.topPx - safeSpan * 0.30f
    return minOf(baseDetach, topReachOffset)
        .coerceIn(safeAnchor * 0.42f, (safeAnchor - 1f).coerceAtLeast(0f))
}

/**
 * Local 0..1 progress across only the bottom cover-art detach/attach zone:
 * - `0f` at/below [anchorTopPx] (docked in MiniPlayer)
 * - `1f` at/above [detachOffsetPx] (attached inside Now Playing)
 */
fun computeArtworkHandoffProgress(
    offsetPx: Float,
    detachOffsetPx: Float,
    anchorTopPx: Float
): Float {
    val safeAnchor = anchorTopPx.coerceAtLeast(1f)
    val clampedDetach = detachOffsetPx.coerceIn(0f, (safeAnchor - 1f).coerceAtLeast(0f))
    if (offsetPx <= clampedDetach) return 1f
    if (offsetPx >= safeAnchor) return 0f
    val span = (safeAnchor - clampedDetach).coerceAtLeast(1f)
    return ((safeAnchor - offsetPx) / span).coerceIn(0f, 1f)
}

fun lerpArtworkSlotRect(
    from: ArtworkVisualSlot,
    to: ArtworkVisualSlot,
    progress: Float
): MorphingArtworkRect {
    val t = progress.coerceIn(0f, 1f)
    return MorphingArtworkRect(
        leftPx = from.leftPx + (to.leftPx - from.leftPx) * t,
        topPx = from.topPx + (to.topPx - from.topPx) * t,
        rightPx = from.rightPx + (to.rightPx - from.rightPx) * t,
        bottomPx = from.bottomPx + (to.bottomPx - from.bottomPx) * t
    )
}

fun unscaleRectFromCenteredContainer(
    leftPx: Float,
    topPx: Float,
    rightPx: Float,
    bottomPx: Float,
    containerWidthPx: Float,
    containerHeightPx: Float,
    scale: Float,
    translationY: Float = 0f
): MorphingArtworkRect {
    val safeScale = scale.coerceAtLeast(0.5f)
    val cx = containerWidthPx * 0.5f
    val cy = containerHeightPx * 0.5f
    return MorphingArtworkRect(
        leftPx = ((leftPx - cx) / safeScale) + cx,
        topPx = ((topPx - cy) / safeScale) + cy - translationY,
        rightPx = ((rightPx - cx) / safeScale) + cx,
        bottomPx = ((bottomPx - cy) / safeScale) + cy - translationY
    )
}

fun computeMiniSwipeSheetOffset(
    anchorTopPx: Float,
    cumulativeDragYPx: Float,
    containerHeightPx: Float
): Float {
    return if (cumulativeDragYPx < 0f) {
        (anchorTopPx + cumulativeDragYPx).coerceIn(0f, anchorTopPx.coerceAtLeast(0f))
    } else {
        containerHeightPx.coerceAtLeast(0f)
    }
}

fun computeMiniRubberBandOffset(
    cumulativeDragYPx: Float,
    maxDownPx: Float
): Float {
    return if (cumulativeDragYPx > 0f) {
        (cumulativeDragYPx * 0.24f).coerceIn(0f, maxDownPx.coerceAtLeast(0f))
    } else {
        0f
    }
}

fun shouldOpenFromMiniDrag(
    offsetPx: Float,
    anchorTopPx: Float,
    velocityYPx: Float,
    openThresholdPx: Float
): Boolean {
    if (velocityYPx < -550f) return true
    if (velocityYPx > 450f) return false
    return (anchorTopPx - offsetPx) >= openThresholdPx
}

fun shouldCloseFromSheetDrag(
    offsetPx: Float,
    velocityYPx: Float,
    dismissThresholdPx: Float
): Boolean {
    if (velocityYPx > 600f) return true
    if (velocityYPx < -550f) return false
    return offsetPx >= dismissThresholdPx
}

fun computeSheetCardAlpha(
    offsetPx: Float,
    anchorTopPx: Float,
    containerHeightPx: Float,
    isOpeningFromMini: Boolean,
    openFadeSpanPx: Float,
    detachOffsetPx: Float = -1f
): Float {
    val safeAnchor = anchorTopPx.coerceAtLeast(1f)
    val clampedDetach = if (detachOffsetPx >= 0f) {
        detachOffsetPx.coerceIn(0f, (safeAnchor - 1f).coerceAtLeast(0f))
    } else {
        safeAnchor * 0.78f
    }
    return if (isOpeningFromMini) {
        val effectiveSpan = minOf(
            openFadeSpanPx.coerceAtLeast(1f),
            (safeAnchor - clampedDetach).coerceAtLeast(1f)
        )
        ((safeAnchor - offsetPx) / effectiveSpan).coerceIn(0f, 1f)
    } else {
        if (offsetPx <= clampedDetach) {
            1f
        } else {
            val fadeSpan = (safeAnchor - clampedDetach).coerceAtLeast(1f)
            (1f - ((offsetPx - clampedDetach) / fadeSpan)).coerceIn(0f, 1f)
        }
    }
}

fun computeMiniPlayerVisualState(
    offsetPx: Float,
    anchorTopPx: Float,
    containerHeightPx: Float,
    isOpeningFromMini: Boolean,
    rubberBandPx: Float,
    fadeSpanPx: Float,
    detachOffsetPx: Float = -1f
): Pair<Float, Float> {
    if (offsetPx >= containerHeightPx - 1f) {
        return rubberBandPx to 1f
    }
    val safeAnchor = anchorTopPx.coerceAtLeast(1f)
    val clampedDetach = if (detachOffsetPx >= 0f) {
        detachOffsetPx.coerceIn(0f, (safeAnchor - 1f).coerceAtLeast(0f))
    } else {
        safeAnchor * 0.78f
    }
    return if (isOpeningFromMini) {
        val travelUp = (safeAnchor - offsetPx).coerceAtLeast(0f)
        val effectiveSpan = minOf(
            fadeSpanPx.coerceAtLeast(1f),
            (safeAnchor - clampedDetach).coerceAtLeast(1f)
        )
        val fadeProgress = (travelUp / effectiveSpan).coerceIn(0f, 1f)
        0f to (1f - fadeProgress).coerceIn(0f, 1f)
    } else {
        if (offsetPx <= clampedDetach) {
            0f to 0f
        } else {
            val span = (safeAnchor - clampedDetach).coerceAtLeast(1f)
            val revealAlpha = ((offsetPx - clampedDetach) / span).coerceIn(0f, 1f)
            0f to revealAlpha
        }
    }
}

@Stable
class NowPlayingSheetController(
    private val scope: CoroutineScope,
    private val density: Density,
    initialExpanded: Boolean = false,
    private val onExpandedChanged: (Boolean) -> Unit = {}
) {
    var containerHeightPx by mutableFloatStateOf(0f)
        private set

    var containerWidthPx by mutableFloatStateOf(0f)
        private set

    var measuredAnchorTopPx by mutableFloatStateOf(-1f)
        private set

    var currentOffsetPx by mutableFloatStateOf(0f)
        private set

    var isExpanded by mutableStateOf(initialExpanded)
        private set

    var miniArtSlot by mutableStateOf<ArtworkVisualSlot?>(null)
        private set

    var targetArtSlot by mutableStateOf<ArtworkVisualSlot?>(null)
        private set

    private fun setExpandedState(expanded: Boolean) {
        if (isExpanded != expanded) {
            isExpanded = expanded
            onExpandedChanged(expanded)
        }
    }

    var isDraggingSheet by mutableStateOf(false)
        private set

    var isOpeningFromMini by mutableStateOf(false)
        private set

    var miniRubberBandPx by mutableFloatStateOf(0f)
        private set

    private var cumulativeMiniDragY = 0f
    private var animGeneration = 0
    private val settleAnim = Animatable(0f)
    private val rubberBandAnim = Animatable(0f)

    val effectiveAnchorTopPx: Float
        get() {
            val h = containerHeightPx.coerceAtLeast(1f)
            return if (measuredAnchorTopPx in (h * 0.30f)..h) {
                measuredAnchorTopPx
            } else {
                with(density) { (h - 156.dp.toPx()).coerceIn(h * 0.45f, h) }
            }
        }

    val expandProgress: Float
        get() = if (containerHeightPx <= 0f) {
            if (isExpanded) 1f else 0f
        } else {
            computeSheetExpandProgress(currentOffsetPx, containerHeightPx)
        }

    val artworkMorphProgress: Float
        get() = if (containerHeightPx <= 0f) {
            if (isExpanded) 1f else 0f
        } else {
            computeArtworkMorphProgress(currentOffsetPx, effectiveAnchorTopPx)
        }

    val effectiveDetachOffsetPx: Float
        get() {
            val anchor = effectiveAnchorTopPx
            val maxSpan = with(density) { minOf(anchor * 0.22f, 140.dp.toPx()).coerceAtLeast(1f) }
            val from = miniArtSlot
            val to = targetArtSlot
            return if (from != null && to != null && from.isValid && to.isValid) {
                computeArtworkDetachOffsetPx(
                    anchorTopPx = anchor,
                    miniSlot = from,
                    targetSlot = to,
                    handoffSpanPx = maxSpan
                )
            } else {
                (anchor - maxSpan).coerceAtLeast(0f)
            }
        }

    val artworkHandoffProgress: Float
        get() = if (containerHeightPx <= 0f) {
            if (isExpanded) 1f else 0f
        } else {
            computeArtworkHandoffProgress(
                offsetPx = currentOffsetPx,
                detachOffsetPx = effectiveDetachOffsetPx,
                anchorTopPx = effectiveAnchorTopPx
            )
        }

    val isSheetVisible: Boolean
        get() = containerHeightPx > 0f && (isExpanded || isDraggingSheet || currentOffsetPx < containerHeightPx - 0.5f)

    val sheetCardAlpha: Float
        get() = if (containerHeightPx <= 0f) {
            if (isExpanded) 1f else 0f
        } else {
            computeSheetCardAlpha(
                offsetPx = currentOffsetPx,
                anchorTopPx = effectiveAnchorTopPx,
                containerHeightPx = containerHeightPx,
                isOpeningFromMini = isOpeningFromMini,
                openFadeSpanPx = with(density) { 56.dp.toPx() },
                detachOffsetPx = effectiveDetachOffsetPx
            )
        }

    val sheetCornerRadiusDp: Float
        get() {
            if (currentOffsetPx <= 1f || containerHeightPx <= 0f) return 0f
            val aboveAnchor = (1f - (currentOffsetPx / effectiveAnchorTopPx.coerceAtLeast(1f))).coerceIn(0f, 1f)
            return (28f * (1f - aboveAnchor * 0.72f)).coerceIn(8f, 28f)
        }

    /**
     * Exact screen-space rect of Now Playing's cover art at the moment it detaches from /
     * attaches to the sliding sheet (`offsetPx == effectiveDetachOffsetPx`), guaranteeing a
     * zero-pixel seam with the attached cover art inside the sheet.
     */
    fun detachedTargetArtSlot(): ArtworkVisualSlot? {
        val to = targetArtSlot ?: return null
        if (!to.isValid) return null
        val detach = effectiveDetachOffsetPx
        return to.copy(
            topPx = to.topPx + detach,
            bottomPx = to.bottomPx + detach
        )
    }

    fun isArtworkMorphActiveFor(expectedTargetConfigKey: String, isVideoMode: Boolean = false): Boolean {
        if (isVideoMode || !isSheetVisible) return false
        val from = miniArtSlot ?: return false
        val to = targetArtSlot ?: return false
        if (!from.isValid || !to.isValid) return false
        if (expectedTargetConfigKey.isNotEmpty() && to.configKey != expectedTargetConfigKey) return false
        return artworkHandoffProgress in 0.002f..0.998f
    }

    fun miniArtworkAlpha(expectedTargetConfigKey: String, isVideoMode: Boolean = false): Float {
        return if (isArtworkMorphActiveFor(expectedTargetConfigKey, isVideoMode)) 0f else 1f
    }

    fun morphOverlayAlpha(expectedTargetConfigKey: String = "", isVideoMode: Boolean = false): Float {
        if (!isArtworkMorphActiveFor(expectedTargetConfigKey, isVideoMode)) return 0f
        val t = artworkHandoffProgress
        return when {
            t <= 0.002f || t >= 0.998f -> 0f
            t < 0.95f -> 1f
            else -> ((1f - t) / 0.05f).coerceIn(0f, 1f)
        }
    }

    fun targetArtworkAlpha(expectedTargetConfigKey: String, isVideoMode: Boolean = false): Float {
        if (!isArtworkMorphActiveFor(expectedTargetConfigKey, isVideoMode)) return 1f
        val t = artworkHandoffProgress
        return if (t < 0.90f) 0f else ((t - 0.90f) / 0.06f).coerceIn(0f, 1f)
    }

    fun miniPlayerVisuals(): Pair<Float, Float> {
        if (containerHeightPx <= 0f) return 0f to 1f
        return computeMiniPlayerVisualState(
            offsetPx = currentOffsetPx,
            anchorTopPx = effectiveAnchorTopPx,
            containerHeightPx = containerHeightPx,
            isOpeningFromMini = isOpeningFromMini,
            rubberBandPx = miniRubberBandPx,
            fadeSpanPx = with(density) { 72.dp.toPx() },
            detachOffsetPx = effectiveDetachOffsetPx
        )
    }

    fun updateContainerSize(widthPx: Float, heightPx: Float) {
        if (widthPx > 0f) {
            containerWidthPx = widthPx
        }
        updateContainerHeight(heightPx)
    }

    fun updateContainerHeight(heightPx: Float) {
        if (heightPx <= 0f) return
        val wasUninitialized = containerHeightPx <= 0f
        val heightChanged = kotlin.math.abs(containerHeightPx - heightPx) > 1f
        containerHeightPx = heightPx
        if (wasUninitialized || (heightChanged && !isDraggingSheet && !settleAnim.isRunning)) {
            currentOffsetPx = if (isExpanded) 0f else heightPx
            scope.launch { settleAnim.snapTo(currentOffsetPx) }
        } else if (heightChanged && isExpanded && !isDraggingSheet) {
            currentOffsetPx = 0f
        }
    }

    fun updateMiniAnchorTop(anchorTopPx: Float) {
        if (anchorTopPx > 0f) {
            measuredAnchorTopPx = anchorTopPx
        }
    }

    fun updateMiniArtSlot(slot: ArtworkVisualSlot) {
        if (slot.isValid) {
            miniArtSlot = slot
        }
    }

    fun updateTargetArtSlot(slot: ArtworkVisualSlot) {
        if (slot.isValid) {
            targetArtSlot = slot
        }
    }

    fun resetClosedImmediate() {
        animGeneration++
        isDraggingSheet = false
        isOpeningFromMini = false
        setExpandedState(false)
        miniRubberBandPx = 0f
        cumulativeMiniDragY = 0f
        currentOffsetPx = containerHeightPx.coerceAtLeast(0f)
        scope.launch {
            settleAnim.stop()
            settleAnim.snapTo(currentOffsetPx)
            rubberBandAnim.stop()
            rubberBandAnim.snapTo(0f)
        }
    }

    fun open(reduceAnimation: Boolean) {
        animGeneration++
        val myGen = animGeneration
        if (containerHeightPx <= 0f) {
            setExpandedState(true)
            currentOffsetPx = 0f
            return
        }
        isDraggingSheet = false
        isOpeningFromMini = !reduceAnimation
        miniRubberBandPx = 0f
        if (reduceAnimation) {
            setExpandedState(true)
            currentOffsetPx = 0f
            scope.launch {
                settleAnim.stop()
                settleAnim.snapTo(0f)
            }
            return
        }
        val startOffset = if (currentOffsetPx >= containerHeightPx - 1f) {
            effectiveAnchorTopPx
        } else {
            currentOffsetPx
        }
        currentOffsetPx = startOffset
        setExpandedState(true)
        scope.launch {
            settleAnim.stop()
            settleAnim.snapTo(startOffset)
            settleAnim.animateTo(
                targetValue = 0f,
                animationSpec = spring(
                    dampingRatio = 0.88f,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) {
                if (animGeneration == myGen) currentOffsetPx = value
            }
            if (animGeneration == myGen) {
                isOpeningFromMini = false
                currentOffsetPx = 0f
            }
        }
    }

    fun close(reduceAnimation: Boolean) {
        animGeneration++
        val myGen = animGeneration
        if (containerHeightPx <= 0f) {
            setExpandedState(false)
            currentOffsetPx = 0f
            return
        }
        isDraggingSheet = false
        isOpeningFromMini = false
        miniRubberBandPx = 0f
        if (reduceAnimation) {
            setExpandedState(false)
            currentOffsetPx = containerHeightPx
            scope.launch {
                settleAnim.stop()
                settleAnim.snapTo(containerHeightPx)
            }
            return
        }
        val anchor = effectiveAnchorTopPx
        val startOffset = currentOffsetPx.coerceAtMost(anchor)
        if (startOffset >= anchor - 0.5f) {
            setExpandedState(false)
            currentOffsetPx = containerHeightPx
            scope.launch {
                settleAnim.stop()
                settleAnim.snapTo(containerHeightPx)
            }
            return
        }
        scope.launch {
            settleAnim.stop()
            settleAnim.snapTo(startOffset)
            settleAnim.animateTo(
                targetValue = anchor,
                animationSpec = spring(
                    dampingRatio = 0.94f,
                    stiffness = 380f
                )
            ) {
                if (animGeneration == myGen) currentOffsetPx = value
            }
            if (animGeneration == myGen) {
                setExpandedState(false)
                currentOffsetPx = containerHeightPx
            }
        }
    }

    fun beginMiniDrag() {
        animGeneration++
        if (containerHeightPx <= 0f) return
        cumulativeMiniDragY = if (currentOffsetPx < containerHeightPx - 1f && isOpeningFromMini) {
            (currentOffsetPx - effectiveAnchorTopPx).coerceAtMost(0f)
        } else {
            0f
        }
        isDraggingSheet = true
        isOpeningFromMini = true
        scope.launch {
            settleAnim.stop()
            rubberBandAnim.stop()
        }
    }

    fun dragMiniBy(deltaY: Float) {
        if (containerHeightPx <= 0f) return
        cumulativeMiniDragY = (cumulativeMiniDragY + deltaY).coerceIn(-effectiveAnchorTopPx, with(density) { 80.dp.toPx() })
        val anchor = effectiveAnchorTopPx
        currentOffsetPx = computeMiniSwipeSheetOffset(
            anchorTopPx = anchor,
            cumulativeDragYPx = cumulativeMiniDragY,
            containerHeightPx = containerHeightPx
        )
        miniRubberBandPx = computeMiniRubberBandOffset(
            cumulativeDragYPx = cumulativeMiniDragY,
            maxDownPx = with(density) { 18.dp.toPx() }
        )
    }

    fun endMiniDrag(velocityY: Float, reduceAnimation: Boolean) {
        animGeneration++
        val myGen = animGeneration
        if (containerHeightPx <= 0f) return
        isDraggingSheet = false
        val anchor = effectiveAnchorTopPx
        val openThreshold = minOf(anchor * 0.18f, with(density) { 92.dp.toPx() })
        val open = shouldOpenFromMiniDrag(
            offsetPx = currentOffsetPx,
            anchorTopPx = anchor,
            velocityYPx = velocityY,
            openThresholdPx = openThreshold
        )
        if (miniRubberBandPx > 0.5f) {
            val startRb = miniRubberBandPx
            scope.launch {
                rubberBandAnim.snapTo(startRb)
                rubberBandAnim.animateTo(0f, spring(dampingRatio = 0.78f, stiffness = 380f)) {
                    if (animGeneration == myGen) miniRubberBandPx = value
                }
                if (animGeneration == myGen) miniRubberBandPx = 0f
            }
        } else {
            miniRubberBandPx = 0f
        }

        if (open) {
            setExpandedState(true)
            isOpeningFromMini = true
            val start = if (currentOffsetPx >= containerHeightPx - 1f) anchor else currentOffsetPx
            if (reduceAnimation) {
                currentOffsetPx = 0f
                isOpeningFromMini = false
                return
            }
            scope.launch {
                settleAnim.stop()
                settleAnim.snapTo(start)
                settleAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.88f, stiffness = 360f),
                    initialVelocity = velocityY.coerceAtMost(0f)
                ) {
                    if (animGeneration == myGen) currentOffsetPx = value
                }
                if (animGeneration == myGen) {
                    currentOffsetPx = 0f
                    isOpeningFromMini = false
                }
            }
        } else {
            setExpandedState(false)
            if (currentOffsetPx >= containerHeightPx - 1f || reduceAnimation) {
                currentOffsetPx = containerHeightPx
                isOpeningFromMini = false
                return
            }
            val start = currentOffsetPx
            scope.launch {
                settleAnim.stop()
                settleAnim.snapTo(start)
                settleAnim.animateTo(
                    targetValue = anchor,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f),
                    initialVelocity = velocityY.coerceAtLeast(0f)
                ) {
                    if (animGeneration == myGen) currentOffsetPx = value
                }
                if (animGeneration == myGen) {
                    currentOffsetPx = containerHeightPx
                    isOpeningFromMini = false
                }
            }
        }
    }

    fun beginSheetCollapseDrag() {
        animGeneration++
        if (containerHeightPx <= 0f) return
        isDraggingSheet = true
        isOpeningFromMini = false
        scope.launch { settleAnim.stop() }
    }

    fun dragSheetCollapseBy(deltaY: Float) {
        if (containerHeightPx <= 0f) return
        isDraggingSheet = true
        isOpeningFromMini = false
        currentOffsetPx = (currentOffsetPx + deltaY).coerceIn(0f, effectiveAnchorTopPx)
    }

    fun endSheetCollapseDrag(velocityY: Float, reduceAnimation: Boolean) {
        animGeneration++
        val myGen = animGeneration
        if (containerHeightPx <= 0f) {
            isDraggingSheet = false
            return
        }
        isDraggingSheet = false
        isOpeningFromMini = false
        val dismissThreshold = minOf(containerHeightPx * 0.22f, with(density) { 156.dp.toPx() })
        val close = shouldCloseFromSheetDrag(
            offsetPx = currentOffsetPx,
            velocityYPx = velocityY,
            dismissThresholdPx = dismissThreshold
        )
        if (close) {
            val anchor = effectiveAnchorTopPx
            if (reduceAnimation || currentOffsetPx >= anchor - 0.5f) {
                setExpandedState(false)
                currentOffsetPx = containerHeightPx
                return
            }
            val start = currentOffsetPx.coerceAtMost(anchor)
            scope.launch {
                settleAnim.stop()
                settleAnim.snapTo(start)
                settleAnim.animateTo(
                    targetValue = anchor,
                    animationSpec = spring(dampingRatio = 0.94f, stiffness = 360f),
                    initialVelocity = velocityY.coerceAtLeast(0f)
                ) {
                    if (animGeneration == myGen) currentOffsetPx = value
                }
                if (animGeneration == myGen) {
                    setExpandedState(false)
                    currentOffsetPx = containerHeightPx
                }
            }
        } else {
            setExpandedState(true)
            if (reduceAnimation) {
                currentOffsetPx = 0f
                return
            }
            val start = currentOffsetPx
            scope.launch {
                settleAnim.stop()
                settleAnim.snapTo(start)
                settleAnim.animateTo(
                    targetValue = 0f,
                    animationSpec = spring(dampingRatio = 0.86f, stiffness = 380f),
                    initialVelocity = velocityY.coerceAtMost(0f)
                ) {
                    if (animGeneration == myGen) currentOffsetPx = value
                }
                if (animGeneration == myGen) currentOffsetPx = 0f
            }
        }
    }
}

@Composable
fun rememberNowPlayingSheetController(
    initialExpanded: Boolean = false,
    onExpandedChanged: (Boolean) -> Unit = {}
): NowPlayingSheetController {
    val scope = rememberCoroutineScope()
    val density = androidx.compose.ui.platform.LocalDensity.current
    var savedExpanded by rememberSaveable { mutableStateOf(initialExpanded) }
    val controller = remember(scope, density) {
        NowPlayingSheetController(
            scope = scope,
            density = density,
            initialExpanded = savedExpanded || initialExpanded,
            onExpandedChanged = { expanded ->
                savedExpanded = expanded
                onExpandedChanged(expanded)
            }
        )
    }
    return controller
}
