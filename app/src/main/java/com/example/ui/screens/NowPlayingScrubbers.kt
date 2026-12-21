package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.components.formatDuration
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Stable
class SmoothSeekState(
    val durationMs: Long,
    initialPositionMs: Long,
    private val onCommitSeek: (Long) -> Unit
) {
    var isDragging by mutableStateOf(false)
        private set
    var displayPositionMs by mutableLongStateOf(initialPositionMs.coerceIn(0L, durationMs.coerceAtLeast(1L)))
        private set
    internal var pendingTargetMs by mutableStateOf<Long?>(null)

    val fraction: Float
        get() {
            val d = durationMs.coerceAtLeast(1L)
            return (displayPositionMs.toFloat() / d.toFloat()).coerceIn(0f, 1f)
        }

    fun startOrUpdateDrag(fraction: Float) {
        val d = durationMs.coerceAtLeast(1L)
        isDragging = true
        pendingTargetMs = null
        displayPositionMs = (fraction.coerceIn(0f, 1f) * d).toLong()
    }

    fun finishDrag() {
        if (!isDragging) return
        val target = displayPositionMs
        isDragging = false
        pendingTargetMs = target
        onCommitSeek(target)
    }

    fun cancelDrag(fallbackPositionMs: Long) {
        isDragging = false
        pendingTargetMs = null
        displayPositionMs = fallbackPositionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
    }

    fun seekImmediatelyToFraction(fraction: Float) {
        val d = durationMs.coerceAtLeast(1L)
        val target = (fraction.coerceIn(0f, 1f) * d).toLong()
        isDragging = false
        pendingTargetMs = target
        displayPositionMs = target
        onCommitSeek(target)
    }

    fun syncPlayerPosition(playerPositionMs: Long) {
        if (isDragging) return
        val clamped = playerPositionMs.coerceIn(0L, durationMs.coerceAtLeast(1L))
        val target = pendingTargetMs
        if (target != null) {
            if (abs(clamped - target) <= 1200L) {
                pendingTargetMs = null
                displayPositionMs = clamped
            }
        } else {
            displayPositionMs = clamped
        }
    }
}

@Composable
fun rememberSmoothSeekState(
    trackId: String,
    positionMs: Long = 0L,
    positionFlow: StateFlow<Long>? = null,
    durationMs: Long,
    onSeekTo: (Long) -> Unit
): SmoothSeekState {
    val safeDur = durationMs.coerceAtLeast(1L)
    val initialPos = positionFlow?.value ?: positionMs
    val state = remember(trackId, safeDur) {
        SmoothSeekState(
            durationMs = safeDur,
            initialPositionMs = initialPos,
            onCommitSeek = onSeekTo
        )
    }

    LaunchedEffect(positionFlow, state) {
        if (positionFlow != null) {
            positionFlow.collect { latestPos ->
                state.syncPlayerPosition(latestPos)
            }
        }
    }

    LaunchedEffect(positionMs, positionFlow) {
        if (positionFlow == null) {
            state.syncPlayerPosition(positionMs)
        }
    }

    // Clear pending seek guard after short timeout if player is paused or slow to seek
    LaunchedEffect(state.pendingTargetMs) {
        if (state.pendingTargetMs != null) {
            delay(650)
            state.pendingTargetMs = null
            state.syncPlayerPosition(positionFlow?.value ?: positionMs)
        }
    }

    return state
}

fun formatRemainingDuration(positionMs: Long, durationMs: Long): String {
    val rem = (durationMs - positionMs).coerceAtLeast(0L)
    return "-${formatDuration(rem)}"
}

/**
 * Sleek rounded capsule progress scrubber used by Default skin (and optional bar).
 * Consumes drag gestures so horizontal track-skip swipes do not fire when scrubbing.
 */
@Composable
fun SlimCapsuleScrubber(
    seekState: SmoothSeekState,
    accentColor: Color,
    trackColor: Color = Color.White.copy(alpha = 0.22f),
    labelColor: Color = Color.White.copy(alpha = 0.78f),
    showRemainingOnRight: Boolean = true,
    centerBadge: String? = null,
    modifier: Modifier = Modifier
) {
    val frac = seekState.fraction
    Column(modifier = modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .pointerInput(seekState) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        seekState.seekImmediatelyToFraction(offset.x / w)
                    }
                }
                .pointerInput(seekState) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            seekState.startOrUpdateDrag(offset.x / w)
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val w = size.width.toFloat().coerceAtLeast(1f)
                            seekState.startOrUpdateDrag(change.position.x / w)
                        },
                        onDragEnd = { seekState.finishDrag() },
                        onDragCancel = { seekState.cancelDrag(seekState.displayPositionMs) }
                    )
                }
                .testTag("default_scrubber"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackHeight = 4.dp.toPx()
                val cy = size.height / 2f
                val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(0f, cy - trackHeight / 2f),
                    size = Size(size.width, trackHeight),
                    cornerRadius = corner
                )
                val fillW = (size.width * frac).coerceIn(0f, size.width)
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(0f, cy - trackHeight / 2f),
                    size = Size(fillW, trackHeight),
                    cornerRadius = corner
                )
                val thumbRadius = if (seekState.isDragging) 7.5.dp.toPx() else 5.5.dp.toPx()
                drawCircle(
                    color = accentColor,
                    radius = thumbRadius,
                    center = Offset(fillW.coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius)), cy)
                )
                if (seekState.isDragging) {
                    drawCircle(
                        color = Color.White.copy(alpha = 0.25f),
                        radius = 12.dp.toPx(),
                        center = Offset(fillW.coerceIn(thumbRadius, (size.width - thumbRadius).coerceAtLeast(thumbRadius)), cy)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = formatDuration(seekState.displayPositionMs),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (seekState.isDragging) FontWeight.Bold else FontWeight.Medium
                ),
                color = if (seekState.isDragging) accentColor else labelColor
            )
            if (!centerBadge.isNullOrBlank()) {
                Text(
                    text = centerBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor.copy(alpha = 0.72f)
                )
            }
            Text(
                text = if (showRemainingOnRight) {
                    formatRemainingDuration(seekState.displayPositionMs, seekState.durationMs)
                } else {
                    formatDuration(seekState.durationMs)
                },
                style = MaterialTheme.typography.labelSmall,
                color = labelColor
            )
        }
    }
}

/**
 * Single source of truth for Poster skin curve geometry (shared between artwork clip shapes,
 * scrubbers, hit-testing, and endpoint-aligned timestamp labels).
 */
object PosterCurveDefaults {
    // Portrait horizontal bottom arch (gentle tilt, refined sweep)
    val PortraitLeftLift = 16.dp
    val PortraitRightLift = 66.dp
    val PortraitDip = 18.dp
    const val PortraitCtrlXRatio = 0.56f
    val PortraitScrubberDrop = 6.dp
    val PortraitScrubberBoxHeight = 96.dp
    val PortraitEndpointInsetX = 12.dp

    // Landscape vertical right-edge arch (gentle tilt, clean right-edge strip so cover stays swipeable)
    val LandscapeBottomInset = 56.dp
    val LandscapeTopInset = 24.dp
    val LandscapeBow = 15.dp
    const val LandscapeCtrlYRatio = 0.46f
    val LandscapeScrubberGap = 5.dp
    val LandscapeEndpointInsetY = 26.dp
    val LandscapeStripWidth = 98.dp
}

/**
 * Curved quadratic arc progress scrubber hugging the bottom arch of the Poster cover.
 */
object PosterCurveGeometry {
    /**
     * Portrait horizontal arch: sweeps gracefully from lower-left to higher-right.
     */
    fun pointOnCurve(
        t: Float,
        width: Float,
        leftY: Float,
        rightY: Float,
        ctrlXRatio: Float = PosterCurveDefaults.PortraitCtrlXRatio,
        ctrlYOffset: Float = 18f
    ): Offset {
        val clamped = t.coerceIn(0f, 1f)
        val inv = 1f - clamped
        val ctrlX = width * ctrlXRatio
        val ctrlY = (leftY + rightY) * 0.5f + ctrlYOffset
        val x = 2f * inv * clamped * ctrlX + clamped * clamped * width
        val y = inv * inv * leftY + 2f * inv * clamped * ctrlY + clamped * clamped * rightY
        return Offset(x, y)
    }

    /**
     * Inverse of horizontal curve X(t) -> t in [0..1] for accurate tap/drag/endpoint mapping.
     */
    fun tForHorizontalX(
        targetX: Float,
        width: Float,
        ctrlXRatio: Float = PosterCurveDefaults.PortraitCtrlXRatio
    ): Float {
        if (width <= 0f) return 0f
        val x = (targetX / width).coerceIn(0f, 1f)
        val a = 1f - 2f * ctrlXRatio
        val b = 2f * ctrlXRatio
        if (abs(a) < 1e-4f) return (x / b).coerceIn(0f, 1f)
        val disc = (b * b + 4f * a * x).coerceAtLeast(0f)
        return ((-b + sqrt(disc)) / (2f * a)).coerceIn(0f, 1f)
    }

    /**
     * Landscape vertical arch: sweeps gracefully from lower-left (t=0, bottom)
     * rightward & upward to upper-right (t=1, top).
     */
    fun pointOnVerticalCurve(
        t: Float,
        height: Float,
        bottomX: Float,
        topX: Float,
        ctrlYRatio: Float = PosterCurveDefaults.LandscapeCtrlYRatio,
        ctrlXBow: Float = 15f
    ): Offset {
        val clamped = t.coerceIn(0f, 1f)
        val inv = 1f - clamped
        val ctrlX = (bottomX + topX) * 0.5f + ctrlXBow
        val ctrlY = height * ctrlYRatio
        val x = inv * inv * bottomX + 2f * inv * clamped * ctrlX + clamped * clamped * topX
        val y = inv * inv * height + 2f * inv * clamped * ctrlY
        return Offset(x, y)
    }

    /**
     * Inverse of vertical curve Y(t) -> t in [0..1] (t=0 at bottom y=height, t=1 at top y=0).
     */
    fun tForVerticalY(
        targetY: Float,
        height: Float,
        ctrlYRatio: Float = PosterCurveDefaults.LandscapeCtrlYRatio
    ): Float {
        if (height <= 0f) return 0f
        val y = (targetY / height).coerceIn(0f, 1f)
        val a = 1f - 2f * ctrlYRatio
        val b = 2f * (ctrlYRatio - 1f)
        if (abs(a) < 1e-4f) return ((1f - y) / -b).coerceIn(0f, 1f)
        val disc = (b * b - 4f * a * (1f - y)).coerceAtLeast(0f)
        return ((-b - sqrt(disc)) / (2f * a)).coerceIn(0f, 1f)
    }
}

@Composable
fun CurvedPosterScrubber(
    seekState: SmoothSeekState,
    accentColor: Color,
    trackColor: Color = Color.White.copy(alpha = 0.28f),
    labelColor: Color = Color.White.copy(alpha = 0.88f),
    modifier: Modifier = Modifier
) {
    val frac = seekState.fraction
    val density = LocalDensity.current
    val labelShadow = remember {
        Shadow(color = Color.Black.copy(alpha = 0.72f), offset = Offset(0f, 1f), blurRadius = 8f)
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(PosterCurveDefaults.PortraitScrubberBoxHeight)
            .pointerInput(seekState, density) {
                val touchSlop = viewConfiguration.touchSlop
                val hitHalfPx = with(density) { 30.dp.toPx() }
                val leftLiftPx = with(density) { PosterCurveDefaults.PortraitLeftLift.toPx() }
                val rightLiftPx = with(density) { PosterCurveDefaults.PortraitRightLift.toPx() }
                val dipPx = with(density) { PosterCurveDefaults.PortraitDip.toPx() }
                val dropPx = with(density) { PosterCurveDefaults.PortraitScrubberDrop.toPx() }
                val insetXPx = with(density) { PosterCurveDefaults.PortraitEndpointInsetX.toPx() }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val leftY = (h - leftLiftPx + dropPx).coerceIn(4f, h - 2f)
                    val rightY = (h - rightLiftPx + dropPx).coerceIn(4f, h - 2f)
                    val tStart = PosterCurveGeometry.tForHorizontalX(insetXPx, w)
                    val tEnd = PosterCurveGeometry.tForHorizontalX(w - insetXPx, w)
                    val tSpan = (tEnd - tStart).coerceAtLeast(0.05f)
                    val tDown = PosterCurveGeometry.tForHorizontalX(down.position.x, w)
                    val curvePt = PosterCurveGeometry.pointOnCurve(
                        t = tDown,
                        width = w,
                        leftY = leftY,
                        rightY = rightY,
                        ctrlYOffset = dipPx
                    )
                    // Pass touches far above/away from the curve straight through to swipe/cover art
                    if (abs(down.position.y - curvePt.y) > hitHalfPx ||
                        down.position.x < insetXPx - hitHalfPx ||
                        down.position.x > w - insetXPx + hitHalfPx
                    ) {
                        return@awaitEachGesture
                    }

                    fun fracAtX(x: Float): Float {
                        val t = PosterCurveGeometry.tForHorizontalX(x, w)
                        return ((t - tStart) / tSpan).coerceIn(0f, 1f)
                    }

                    var dragged = false
                    var totalMove = 0f
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (dragged) {
                                    seekState.finishDrag()
                                } else if (!change.isConsumed) {
                                    seekState.seekImmediatelyToFraction(fracAtX(change.position.x))
                                }
                                break
                            }
                            val delta = change.positionChange()
                            totalMove += abs(delta.x) + abs(delta.y)
                            if (!dragged && totalMove > touchSlop) {
                                dragged = true
                                seekState.startOrUpdateDrag(fracAtX(change.position.x))
                            }
                            if (dragged) {
                                change.consume()
                                seekState.startOrUpdateDrag(fracAtX(change.position.x))
                            }
                        }
                    } finally {
                        if (dragged && seekState.isDragging) {
                            seekState.finishDrag()
                        }
                    }
                }
            }
            .testTag("poster_curved_scrubber")
    ) {
        val wPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val hPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val leftY = with(density) {
            (hPx - PosterCurveDefaults.PortraitLeftLift.toPx() + PosterCurveDefaults.PortraitScrubberDrop.toPx())
                .coerceIn(4f, hPx - 2f)
        }
        val rightY = with(density) {
            (hPx - PosterCurveDefaults.PortraitRightLift.toPx() + PosterCurveDefaults.PortraitScrubberDrop.toPx())
                .coerceIn(4f, hPx - 2f)
        }
        val archDip = with(density) { PosterCurveDefaults.PortraitDip.toPx() }
        val insetXPx = with(density) { PosterCurveDefaults.PortraitEndpointInsetX.toPx() }
        val tStart = PosterCurveGeometry.tForHorizontalX(insetXPx, wPx)
        val tEnd = PosterCurveGeometry.tForHorizontalX((wPx - insetXPx).coerceAtLeast(insetXPx + 1f), wPx)
        val tSpan = (tEnd - tStart).coerceAtLeast(0.05f)
        val startPt = PosterCurveGeometry.pointOnCurve(tStart, wPx, leftY, rightY, ctrlYOffset = archDip)
        val endPt = PosterCurveGeometry.pointOnCurve(tEnd, wPx, leftY, rightY, ctrlYOffset = archDip)
        val labelGapPx = with(density) { 8.dp.toPx() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cLeftY = (h - PosterCurveDefaults.PortraitLeftLift.toPx() + PosterCurveDefaults.PortraitScrubberDrop.toPx())
                .coerceIn(4f, h - 2f)
            val cRightY = (h - PosterCurveDefaults.PortraitRightLift.toPx() + PosterCurveDefaults.PortraitScrubberDrop.toPx())
                .coerceIn(4f, h - 2f)
            val cDip = PosterCurveDefaults.PortraitDip.toPx()
            val cInsetX = PosterCurveDefaults.PortraitEndpointInsetX.toPx()
            val cStart = PosterCurveGeometry.tForHorizontalX(cInsetX, w)
            val cEnd = PosterCurveGeometry.tForHorizontalX((w - cInsetX).coerceAtLeast(cInsetX + 1f), w)
            val cSpan = (cEnd - cStart).coerceAtLeast(0.05f)

            val steps = 48
            val bgPath = Path()
            val p0 = PosterCurveGeometry.pointOnCurve(cStart, w, cLeftY, cRightY, ctrlYOffset = cDip)
            bgPath.moveTo(p0.x, p0.y)
            for (i in 1..steps) {
                val t = cStart + cSpan * (i.toFloat() / steps)
                val pt = PosterCurveGeometry.pointOnCurve(t, w, cLeftY, cRightY, ctrlYOffset = cDip)
                bgPath.lineTo(pt.x, pt.y)
            }
            drawPath(
                path = bgPath,
                color = trackColor,
                style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
            )

            // Active portion drawn cleanly from tStart to tThumb
            val tThumb = cStart + cSpan * frac
            val maxStep = (steps * frac).toInt().coerceAtLeast(0)
            val activePath = Path()
            activePath.moveTo(p0.x, p0.y)
            for (i in 1..maxStep) {
                val t = cStart + cSpan * (i.toFloat() / steps)
                val pt = PosterCurveGeometry.pointOnCurve(t, w, cLeftY, cRightY, ctrlYOffset = cDip)
                activePath.lineTo(pt.x, pt.y)
            }
            val thumb = PosterCurveGeometry.pointOnCurve(tThumb, w, cLeftY, cRightY, ctrlYOffset = cDip)
            activePath.lineTo(thumb.x, thumb.y)

            drawPath(
                path = activePath,
                color = accentColor,
                style = Stroke(width = 3.4.dp.toPx(), cap = StrokeCap.Round)
            )

            if (seekState.isDragging) {
                drawCircle(
                    color = accentColor.copy(alpha = 0.28f),
                    radius = 12.dp.toPx(),
                    center = thumb
                )
                drawCircle(
                    color = accentColor,
                    radius = 6.5.dp.toPx(),
                    center = thumb
                )
            } else {
                drawCircle(
                    color = accentColor.copy(alpha = 0.24f),
                    radius = 7.dp.toPx(),
                    center = thumb
                )
                drawCircle(
                    color = accentColor,
                    radius = 3.8.dp.toPx(),
                    center = thumb
                )
            }
        }

        // Elapsed time aligned snugly over the exact starting point of the scrubber curve
        Text(
            text = formatDuration(seekState.displayPositionMs),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (seekState.isDragging) FontWeight.Bold else FontWeight.Medium,
                shadow = labelShadow
            ),
            color = if (seekState.isDragging) accentColor else labelColor,
            modifier = Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val x = startPt.x.roundToInt().coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
                val y = (startPt.y - placeable.height - labelGapPx).roundToInt()
                    .coerceIn(0, (constraints.maxHeight - placeable.height).coerceAtLeast(0))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeRelative(x, y)
                }
            }
        )

        // Total duration aligned snugly over the exact ending point of the scrubber curve
        Text(
            text = formatDuration(seekState.durationMs),
            style = MaterialTheme.typography.labelSmall.copy(shadow = labelShadow),
            color = labelColor,
            modifier = Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val x = (endPt.x - placeable.width).roundToInt()
                    .coerceIn(0, (constraints.maxWidth - placeable.width).coerceAtLeast(0))
                val y = (endPt.y - placeable.height - labelGapPx).roundToInt()
                    .coerceIn(0, (constraints.maxHeight - placeable.height).coerceAtLeast(0))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeRelative(x, y)
                }
            }
        )

        if (seekState.isDragging) {
            Surface(
                color = Color.Black.copy(alpha = 0.65f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.align(Alignment.TopCenter)
            ) {
                Text(
                    text = "${formatDuration(seekState.displayPositionMs)} / ${formatDuration(seekState.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                )
            }
        }
    }
}

/**
 * Vertical curved arc progress scrubber hugging the sweeping right edge of the landscape Poster cover.
 * Uses curve-proximity hit-testing so swipes and long-presses on the cover art pass right through.
 */
@Composable
fun VerticalCurvedPosterScrubber(
    seekState: SmoothSeekState,
    accentColor: Color,
    trackColor: Color = Color.White.copy(alpha = 0.28f),
    labelColor: Color = Color.White.copy(alpha = 0.88f),
    showDragPill: Boolean = true,
    modifier: Modifier = Modifier
) {
    val frac = seekState.fraction
    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(seekState, density) {
                val touchSlop = viewConfiguration.touchSlop
                val hitHalfPx = with(density) { 28.dp.toPx() }
                val bottomInsetPx = with(density) {
                    (PosterCurveDefaults.LandscapeBottomInset - PosterCurveDefaults.LandscapeScrubberGap).toPx()
                }
                val topInsetPx = with(density) {
                    (PosterCurveDefaults.LandscapeTopInset - PosterCurveDefaults.LandscapeScrubberGap).toPx()
                }
                val bowPx = with(density) { PosterCurveDefaults.LandscapeBow.toPx() }
                val endInsetYPx = with(density) { PosterCurveDefaults.LandscapeEndpointInsetY.toPx() }

                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = true)
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val h = size.height.toFloat().coerceAtLeast(1f)
                    val bottomX = (w - bottomInsetPx).coerceAtLeast(4f)
                    val topX = (w - topInsetPx).coerceAtLeast(bottomX + 6f)
                    val tStart = PosterCurveGeometry.tForVerticalY(h - endInsetYPx, h)
                    val tEnd = PosterCurveGeometry.tForVerticalY(endInsetYPx, h)
                    val tSpan = (tEnd - tStart).coerceAtLeast(0.05f)
                    val tDown = PosterCurveGeometry.tForVerticalY(down.position.y, h)
                    val curvePt = PosterCurveGeometry.pointOnVerticalCurve(
                        t = tDown,
                        height = h,
                        bottomX = bottomX,
                        topX = topX,
                        ctrlXBow = bowPx
                    )
                    // Pass touches away from the curved track straight through so cover art stays swipeable
                    if (abs(down.position.x - curvePt.x) > hitHalfPx ||
                        down.position.y < endInsetYPx - hitHalfPx ||
                        down.position.y > h - endInsetYPx + hitHalfPx
                    ) {
                        return@awaitEachGesture
                    }

                    fun fracAtY(y: Float): Float {
                        val t = PosterCurveGeometry.tForVerticalY(y, h)
                        return ((t - tStart) / tSpan).coerceIn(0f, 1f)
                    }

                    var dragged = false
                    var totalMove = 0f
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (dragged) {
                                    seekState.finishDrag()
                                } else if (!change.isConsumed) {
                                    seekState.seekImmediatelyToFraction(fracAtY(change.position.y))
                                }
                                break
                            }
                            val delta = change.positionChange()
                            totalMove += abs(delta.x) + abs(delta.y)
                            if (!dragged && totalMove > touchSlop) {
                                dragged = true
                                seekState.startOrUpdateDrag(fracAtY(change.position.y))
                            }
                            if (dragged) {
                                change.consume()
                                seekState.startOrUpdateDrag(fracAtY(change.position.y))
                            }
                        }
                    } finally {
                        if (dragged && seekState.isDragging) {
                            seekState.finishDrag()
                        }
                    }
                }
            }
            .testTag("poster_vertical_curved_scrubber")
    ) {
        val wPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val hPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val bottomX = with(density) {
            (wPx - (PosterCurveDefaults.LandscapeBottomInset - PosterCurveDefaults.LandscapeScrubberGap).toPx())
                .coerceAtLeast(4f)
        }
        val topX = with(density) {
            (wPx - (PosterCurveDefaults.LandscapeTopInset - PosterCurveDefaults.LandscapeScrubberGap).toPx())
                .coerceAtLeast(bottomX + 6f)
        }
        val bowPx = with(density) { PosterCurveDefaults.LandscapeBow.toPx() }
        val endInsetYPx = with(density) { PosterCurveDefaults.LandscapeEndpointInsetY.toPx() }
        val tStart = PosterCurveGeometry.tForVerticalY((hPx - endInsetYPx).coerceAtLeast(0f), hPx)
        val tEnd = PosterCurveGeometry.tForVerticalY(endInsetYPx.coerceAtMost(hPx), hPx)
        val startPt = PosterCurveGeometry.pointOnVerticalCurve(tStart, hPx, bottomX, topX, ctrlXBow = bowPx)
        val endPt = PosterCurveGeometry.pointOnVerticalCurve(tEnd, hPx, bottomX, topX, ctrlXBow = bowPx)
        val labelGapPx = with(density) { 6.dp.toPx() }
        val edgePadPx = with(density) { 4.dp.toPx() }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val cBottomX = (w - (PosterCurveDefaults.LandscapeBottomInset - PosterCurveDefaults.LandscapeScrubberGap).toPx())
                .coerceAtLeast(4f)
            val cTopX = (w - (PosterCurveDefaults.LandscapeTopInset - PosterCurveDefaults.LandscapeScrubberGap).toPx())
                .coerceAtLeast(cBottomX + 6f)
            val cBow = PosterCurveDefaults.LandscapeBow.toPx()
            val cInsetY = PosterCurveDefaults.LandscapeEndpointInsetY.toPx()
            val cStart = PosterCurveGeometry.tForVerticalY((h - cInsetY).coerceAtLeast(0f), h)
            val cEnd = PosterCurveGeometry.tForVerticalY(cInsetY.coerceAtMost(h), h)
            val cSpan = (cEnd - cStart).coerceAtLeast(0.05f)

            val steps = 48
            val p0 = PosterCurveGeometry.pointOnVerticalCurve(cStart, h, cBottomX, cTopX, ctrlXBow = cBow)
            val bgPath = Path().apply { moveTo(p0.x, p0.y) }
            for (i in 1..steps) {
                val t = cStart + cSpan * (i.toFloat() / steps)
                val pt = PosterCurveGeometry.pointOnVerticalCurve(t, h, cBottomX, cTopX, ctrlXBow = cBow)
                bgPath.lineTo(pt.x, pt.y)
            }
            drawPath(
                path = bgPath,
                color = trackColor,
                style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round)
            )

            // Active progress fills upward from bottom starting point (0%) toward top ending point (100%)
            val tThumb = cStart + cSpan * frac
            val maxStep = (steps * frac).toInt().coerceAtLeast(0)
            val activePath = Path().apply { moveTo(p0.x, p0.y) }
            for (i in 1..maxStep) {
                val t = cStart + cSpan * (i.toFloat() / steps)
                val pt = PosterCurveGeometry.pointOnVerticalCurve(t, h, cBottomX, cTopX, ctrlXBow = cBow)
                activePath.lineTo(pt.x, pt.y)
            }
            val thumb = PosterCurveGeometry.pointOnVerticalCurve(tThumb, h, cBottomX, cTopX, ctrlXBow = cBow)
            activePath.lineTo(thumb.x, thumb.y)

            drawPath(
                path = activePath,
                color = accentColor,
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round)
            )

            if (seekState.isDragging) {
                drawCircle(
                    color = accentColor.copy(alpha = 0.28f),
                    radius = 12.dp.toPx(),
                    center = thumb
                )
                drawCircle(
                    color = accentColor,
                    radius = 6.5.dp.toPx(),
                    center = thumb
                )
            } else {
                drawCircle(
                    color = accentColor.copy(alpha = 0.24f),
                    radius = 6.5.dp.toPx(),
                    center = thumb
                )
                drawCircle(
                    color = accentColor,
                    radius = 3.6.dp.toPx(),
                    center = thumb
                )
            }
        }

        // Elapsed time centered cleanly under the exact bottom starting point of the curve
        Text(
            text = formatDuration(seekState.displayPositionMs),
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = if (seekState.isDragging) FontWeight.Bold else FontWeight.Medium
            ),
            color = if (seekState.isDragging) accentColor else labelColor,
            modifier = Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val maxX = (constraints.maxWidth - placeable.width - edgePadPx.roundToInt()).coerceAtLeast(0)
                val x = (startPt.x - placeable.width * 0.5f).roundToInt().coerceIn(0, maxX)
                val maxY = (constraints.maxHeight - placeable.height - edgePadPx.roundToInt()).coerceAtLeast(0)
                val y = (startPt.y + labelGapPx).roundToInt().coerceIn(0, maxY)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeRelative(x, y)
                }
            }
        )

        // Total duration centered cleanly above the exact top ending point of the curve
        Text(
            text = formatDuration(seekState.durationMs),
            style = MaterialTheme.typography.labelSmall,
            color = labelColor,
            modifier = Modifier.layout { measurable, constraints ->
                val placeable = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0))
                val maxX = (constraints.maxWidth - placeable.width - edgePadPx.roundToInt()).coerceAtLeast(0)
                val x = (endPt.x - placeable.width * 0.5f).roundToInt().coerceIn(0, maxX)
                val minY = edgePadPx.roundToInt()
                val maxY = (constraints.maxHeight - placeable.height).coerceAtLeast(minY)
                val y = (endPt.y - placeable.height - labelGapPx).roundToInt().coerceIn(minY, maxY)
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.placeRelative(x, y)
                }
            }
        )

        if (showDragPill && seekState.isDragging) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = "${formatDuration(seekState.displayPositionMs)} / ${formatDuration(seekState.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }
    }
}

/**
 * Slim minimalist volume bar matching the reference screenshots.
 */
@Composable
fun SlimVolumeBar(
    volumePercent: Int,
    accentColor: Color,
    onVolumeChange: (Int) -> Unit,
    trackColor: Color = Color.White.copy(alpha = 0.18f),
    modifier: Modifier = Modifier
) {
    val frac = (volumePercent / 100f).coerceIn(0f, 1f)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.VolumeDown,
            contentDescription = "Volume down",
            tint = accentColor.copy(alpha = 0.78f),
            modifier = Modifier.size(18.dp)
        )
        Box(
            modifier = Modifier
                .weight(1f)
                .height(28.dp)
                .pointerInput(Unit) {
                    detectTapGestures { offset ->
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        onVolumeChange(((offset.x / w).coerceIn(0f, 1f) * 100f).toInt())
                    }
                }
                .pointerInput(Unit) {
                    detectDragGestures { change, _ ->
                        change.consume()
                        val w = size.width.toFloat().coerceAtLeast(1f)
                        onVolumeChange(((change.position.x / w).coerceIn(0f, 1f) * 100f).toInt())
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val trackH = 3.dp.toPx()
                val cy = size.height / 2f
                val corner = CornerRadius(trackH / 2f, trackH / 2f)
                drawRoundRect(
                    color = trackColor,
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(size.width, trackH),
                    cornerRadius = corner
                )
                val fillW = (size.width * frac).coerceIn(0f, size.width)
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.9f),
                    topLeft = Offset(0f, cy - trackH / 2f),
                    size = Size(fillW, trackH),
                    cornerRadius = corner
                )
                val thumbR = 4.5.dp.toPx()
                drawCircle(
                    color = accentColor,
                    radius = thumbR,
                    center = Offset(fillW.coerceIn(thumbR, (size.width - thumbR).coerceAtLeast(thumbR)), cy)
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = "Volume up",
            tint = accentColor.copy(alpha = 0.78f),
            modifier = Modifier.size(18.dp)
        )
    }
}
