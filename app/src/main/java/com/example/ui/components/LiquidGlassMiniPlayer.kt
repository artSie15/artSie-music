@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AudioPipelineState
import com.example.data.model.Track
import com.example.ui.theme.LocalThemePalette
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

private val PillShape = RoundedCornerShape(999.dp)

/**
 * Floating Apple-style Liquid Glass mini-player pill bar.
 * Samples the underlying tab content captured into [backdropLayer] (sibling container)
 * and renders soft Gaussian frosted blur, convex rounded-pill edge refraction, subtle
 * wavy distortion, and RGB chromatic aberration on API 33+ (with clean RenderEffect blur
 * on API 31-32 and layered frosted translucent fallback on API 24-30).
 * Intentionally ignores the global "Reduce Dynamic Blur" setting so the pill keeps its
 * translucent glass optical clarity.
 */
@Composable
fun LiquidGlassMiniPlayer(
    track: Track,
    isPlaying: Boolean,
    positionMs: Long = 0L,
    positionFlow: StateFlow<Long>? = null,
    durationMs: Long,
    pipelineState: AudioPipelineState,
    sharedKey: String? = null,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    miniTranslationY: Float = 0f,
    miniAlpha: Float = 1f,
    miniTranslationYProvider: (() -> Float)? = null,
    miniAlphaProvider: (() -> Float)? = null,
    artworkAlphaProvider: (() -> Float)? = null,
    onArtworkBoundsMeasured: (Rect) -> Unit = {},
    onAnchorTopMeasured: (Float) -> Unit = {},
    onBeginDrag: () -> Unit = {},
    onDragDelta: (Float) -> Unit = {},
    onEndDrag: (Float) -> Unit = {},
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    reduceDynamicBlur: Boolean = false,
    reduceAnimation: Boolean = false,
    modifier: Modifier = Modifier
) {
    val currentOnBeginDrag by rememberUpdatedState(onBeginDrag)
    val currentOnDragDelta by rememberUpdatedState(onDragDelta)
    val currentOnEndDrag by rememberUpdatedState(onEndDrag)
    val currentOnAnchorTopMeasured by rememberUpdatedState(onAnchorTopMeasured)
    val currentOnArtworkBoundsMeasured by rememberUpdatedState(onArtworkBoundsMeasured)

    val palette = LocalThemePalette.current
    val isLight = palette.isLight
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val density = LocalDensity.current
    val bleedPx = remember(density) { with(density) { 26.dp.roundToPx() } }
    val blurRadiusPx = remember(density) { with(density) { 2.6.dp.toPx() } }
    val fallbackBlurRadiusPx = remember(density) { with(density) { 3.5.dp.toPx() } }
    val waveAmpPx = remember(density) { with(density) { 1.95.dp.toPx() } }

    var anchorCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    var pillSizePx by remember { mutableStateOf(IntSize.Zero) }

    // Deliberately ignore reduceDynamicBlur; respect explicit Liquid Glass on/off toggle
    val canUseBackdrop = liquidGlassEnabled &&
        backdropLayer != null &&
        !backdropLayer.isReleased &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val runtimeShader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canUseBackdrop) {
        remember { createLiquidGlassShader() }
    } else {
        null
    }

    val cachedRenderEffect = if (canUseBackdrop && pillSizePx.width > 0 && pillSizePx.height > 0) {
        val wPx = pillSizePx.width.toFloat()
        val hPx = pillSizePx.height.toFloat()
        remember(wPx, hPx, bleedPx, blurRadiusPx, fallbackBlurRadiusPx, waveAmpPx, runtimeShader) {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null -> {
                    runtimeShader.setFloatUniform("uSize", wPx, hPx)
                    runtimeShader.setFloatUniform("uBleed", bleedPx.toFloat())
                    runtimeShader.setFloatUniform("uCornerRadius", minOf(wPx, hPx) * 0.5f)
                    runtimeShader.setFloatUniform("uTime", 0.6f)
                    runtimeShader.setFloatUniform("uWaveAmp", waveAmpPx)
                    val blur = RenderEffect.createBlurEffect(
                        blurRadiusPx,
                        blurRadiusPx,
                        Shader.TileMode.CLAMP
                    )
                    val refract = RenderEffect.createRuntimeShaderEffect(
                        runtimeShader,
                        "content"
                    )
                    RenderEffect.createChainEffect(refract, blur).asComposeRenderEffect()
                }
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
                    RenderEffect.createBlurEffect(
                        fallbackBlurRadiusPx,
                        fallbackBlurRadiusPx,
                        Shader.TileMode.CLAMP
                    ).asComposeRenderEffect()
                }
                else -> null
            }
        }
    } else {
        null
    }

    val lastAnchorTopRef = remember { floatArrayOf(Float.NaN) }
    val lastArtworkBoundsRef = remember { arrayOf<Rect?>(null) }

    val primaryTextColor = if (isLight) Color(0xFF0E131D) else Color.White
    val secondaryTextColor = if (isLight) Color(0xFF2B3445) else Color.White.copy(alpha = 0.80f)
    val textShadow = remember(isLight) {
        Shadow(
            color = if (isLight) Color.White.copy(alpha = 0.55f) else Color.Black.copy(alpha = 0.52f),
            offset = Offset(0f, 1f),
            blurRadius = if (isLight) 4f else 7f
        )
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .onGloballyPositioned { coords ->
                anchorCoords = coords
                val topY = coords.positionInRoot().y
                if (lastAnchorTopRef[0].isNaN() || abs(lastAnchorTopRef[0] - topY) > 0.5f) {
                    lastAnchorTopRef[0] = topY
                    currentOnAnchorTopMeasured(topY)
                }
            }
            .pointerInput(Unit) {
                val velocityTracker = VelocityTracker()
                detectVerticalDragGestures(
                    onDragStart = { _ ->
                        velocityTracker.resetTracking()
                        currentOnBeginDrag()
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        currentOnDragDelta(dragAmount)
                    },
                    onDragEnd = {
                        val vy = runCatching { velocityTracker.calculateVelocity().y }.getOrDefault(0f)
                        currentOnEndDrag(vy)
                    },
                    onDragCancel = {
                        currentOnEndDrag(0f)
                    }
                )
            }
            .testTag("mini_player_bar")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    translationY = miniTranslationYProvider?.invoke() ?: miniTranslationY
                    alpha = miniAlphaProvider?.invoke() ?: miniAlpha
                }
                .shadow(
                    elevation = if (liquidGlassEnabled) {
                        if (isLight) 16.dp else 22.dp
                    } else {
                        if (isLight) 6.dp else 8.dp
                    },
                    shape = PillShape,
                    ambientColor = Color.Black.copy(alpha = if (isLight) 0.18f else 0.52f),
                    spotColor = Color.Black.copy(alpha = if (isLight) 0.22f else 0.62f),
                    clip = false
                )
                .clip(PillShape)
                .then(
                    if (!liquidGlassEnabled) {
                        Modifier
                            .background(
                                color = if (isLight) Color(0xFFF3F6FB) else Color(0xFF171C28),
                                shape = PillShape
                            )
                            .border(
                                width = 1.dp,
                                color = if (isLight) Color.Black.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.14f),
                                shape = PillShape
                            )
                    } else {
                        Modifier
                    }
                )
                .onGloballyPositioned { coords ->
                    if (pillSizePx != coords.size) {
                        pillSizePx = coords.size
                    }
                }
                .clickable(onClickLabel = "Open Now Playing") {
                    val alphaNow = miniAlphaProvider?.invoke() ?: miniAlpha
                    if (alphaNow > 0.05f) onOpenNowPlaying()
                }
        ) {
            // 1. Live refracted & softly blurred backdrop behind the pill
            if (liquidGlassEnabled && canUseBackdrop && backdropLayer != null && pillSizePx.width > 0 && pillSizePx.height > 0) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .layout { measurable, constraints ->
                            val expandedW = constraints.maxWidth + bleedPx * 2
                            val expandedH = constraints.maxHeight + bleedPx * 2
                            val placeable = measurable.measure(Constraints.fixed(expandedW, expandedH))
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.place(-bleedPx, -bleedPx)
                            }
                        }
                        .graphicsLayer {
                            renderEffect = cachedRenderEffect
                        }
                        .drawBehind {
                            val layer = backdropLayer
                            if (layer.isReleased || layer.size.width <= 0 || layer.size.height <= 0) {
                                return@drawBehind
                            }
                            val bgCoords = backdropCoordsProvider?.invoke()
                            val myCoords = anchorCoords
                            if (bgCoords != null && myCoords != null && bgCoords.isAttached && myCoords.isAttached) {
                                val localOffset = runCatching {
                                    bgCoords.localPositionOf(myCoords, Offset.Zero)
                                }.getOrNull() ?: return@drawBehind
                                val liveTy = miniTranslationYProvider?.invoke() ?: miniTranslationY
                                translate(
                                    left = -(localOffset.x - bleedPx),
                                    top = -(localOffset.y + liveTy - bleedPx)
                                ) {
                                    drawLayer(layer)
                                }
                            }
                        }
                )
            } else if (liquidGlassEnabled) {
                // Fallback translucent frosted glass base when backdrop blur is unavailable/disabled
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colors = if (isLight) {
                                    listOf(
                                        Color.White.copy(alpha = 0.74f),
                                        Color(0xFFEFF3F8).copy(alpha = 0.66f),
                                        Color(0xFFE4EBF3).copy(alpha = 0.76f)
                                    )
                                } else {
                                    listOf(
                                        Color(0xFF283142).copy(alpha = 0.68f),
                                        Color(0xFF141A26).copy(alpha = 0.62f),
                                        Color(0xFF0E131D).copy(alpha = 0.72f)
                                    )
                                }
                            )
                        )
                )
            }

            if (liquidGlassEnabled) {
                // 2. Optical translucent glass wash (keeps background text softly readable while grounding controls)
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.verticalGradient(
                                colorStops = if (isLight) {
                                    arrayOf(
                                        0.0f to Color.White.copy(alpha = if (canUseBackdrop) 0.26f else 0.14f),
                                        0.42f to Color.White.copy(alpha = if (canUseBackdrop) 0.10f else 0.05f),
                                        1.0f to Color(0xFFDCE6F4).copy(alpha = if (canUseBackdrop) 0.20f else 0.12f)
                                    )
                                } else {
                                    arrayOf(
                                        0.0f to Color.White.copy(alpha = if (canUseBackdrop) 0.11f else 0.09f),
                                        0.38f to Color(0xFF101622).copy(alpha = if (canUseBackdrop) 0.16f else 0.09f),
                                        1.0f to Color(0xFF090D16).copy(alpha = if (canUseBackdrop) 0.26f else 0.16f)
                                    )
                                }
                            )
                        )
                )

                // 3. Soft white specular highlight band, bottom caustic bounce, and chromatic Fresnel rim
                Spacer(
                    modifier = Modifier
                        .matchParentSize()
                        .drawWithCache {
                            val w = size.width
                            val h = size.height
                            if (w <= 1f || h <= 1f) {
                                return@drawWithCache onDrawBehind { }
                            }
                            val radius = h * 0.5f
                            val topArcOffset = Offset(1.dp.toPx(), 0.75.dp.toPx())
                            val topArcSize = Size(w - 2.dp.toPx(), h - 1.5.dp.toPx())
                            val pillCorner = CornerRadius(radius, radius)

                            val topArcBrush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (isLight) 0.58f else 0.34f),
                                    0.18f to Color.White.copy(alpha = if (isLight) 0.22f else 0.12f),
                                    0.46f to Color.Transparent
                                ),
                                startY = 0f,
                                endY = h
                            )
                            val bottomBounceBrush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.68f to Color.Transparent,
                                    0.94f to Color(0xFFBFE9FF).copy(alpha = if (isLight) 0.18f else 0.11f),
                                    1.0f to Color.White.copy(alpha = if (isLight) 0.28f else 0.16f)
                                ),
                                startY = 0f,
                                endY = h
                            )
                            val insetChroma = 1.6.dp.toPx()
                            val chromaOffset = Offset(insetChroma, insetChroma)
                            val chromaSize = Size(w - insetChroma * 2f, h - insetChroma * 2f)
                            val chromaCorner = CornerRadius(radius - insetChroma, radius - insetChroma)
                            val chromaStroke = Stroke(width = 1.1.dp.toPx())
                            val chromaBrush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color(0xFF7DD3FC).copy(alpha = if (isLight) 0.32f else 0.22f),
                                    Color.Transparent,
                                    Color(0xFFF9A8D4).copy(alpha = if (isLight) 0.28f else 0.20f)
                                )
                            )
                            val strokeW = 1.25.dp.toPx()
                            val halfStroke = strokeW * 0.5f
                            val borderOffset = Offset(halfStroke, halfStroke)
                            val borderSize = Size(w - strokeW, h - strokeW)
                            val borderCorner = CornerRadius(radius - halfStroke, radius - halfStroke)
                            val borderStroke = Stroke(width = strokeW)
                            val borderBrush = Brush.verticalGradient(
                                colorStops = arrayOf(
                                    0.0f to Color.White.copy(alpha = if (isLight) 0.92f else 0.68f),
                                    0.22f to Color.White.copy(alpha = if (isLight) 0.45f else 0.24f),
                                    0.72f to Color.White.copy(alpha = if (isLight) 0.24f else 0.12f),
                                    1.0f to Color.White.copy(alpha = if (isLight) 0.62f else 0.36f)
                                )
                            )
                            val glintInset = radius * 0.72f
                            val drawGlint = w > glintInset * 2f + 16f
                            val glintY = 1.dp.toPx()
                            val glintStrokeW = 1.2.dp.toPx()
                            val glintBrush = if (drawGlint) {
                                Brush.horizontalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = if (isLight) 0.88f else 0.62f),
                                        Color.White.copy(alpha = if (isLight) 0.96f else 0.72f),
                                        Color.White.copy(alpha = if (isLight) 0.88f else 0.62f),
                                        Color.Transparent
                                    ),
                                    startX = glintInset,
                                    endX = w - glintInset
                                )
                            } else null

                            onDrawBehind {
                                drawRoundRect(
                                    brush = topArcBrush,
                                    topLeft = topArcOffset,
                                    size = topArcSize,
                                    cornerRadius = pillCorner
                                )
                                drawRoundRect(
                                    brush = bottomBounceBrush,
                                    cornerRadius = pillCorner
                                )
                                drawRoundRect(
                                    brush = chromaBrush,
                                    topLeft = chromaOffset,
                                    size = chromaSize,
                                    cornerRadius = chromaCorner,
                                    style = chromaStroke
                                )
                                drawRoundRect(
                                    brush = borderBrush,
                                    topLeft = borderOffset,
                                    size = borderSize,
                                    cornerRadius = borderCorner,
                                    style = borderStroke
                                )
                                if (glintBrush != null) {
                                    drawLine(
                                        brush = glintBrush,
                                        start = Offset(glintInset, glintY),
                                        end = Offset(w - glintInset, glintY),
                                        strokeWidth = glintStrokeW
                                    )
                                }
                            }
                        }
                )
            }

            // 4. Foreground controls & inset liquid progress hairline
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 10.dp, end = 6.dp, top = 7.dp, bottom = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtworkImage(
                        artworkUri = track.artworkUri,
                        contentDescription = "${track.title} artwork",
                        fallbackIndex = track.title.hashCode(),
                        targetSizePx = 160,
                        modifier = Modifier
                            .size(44.dp)
                            .onGloballyPositioned { coords ->
                                val rect = coords.boundsInRoot()
                                val prev = lastArtworkBoundsRef[0]
                                if (prev == null ||
                                    abs(prev.left - rect.left) > 0.5f ||
                                    abs(prev.top - rect.top) > 0.5f ||
                                    abs(prev.right - rect.right) > 0.5f ||
                                    abs(prev.bottom - rect.bottom) > 0.5f
                                ) {
                                    lastArtworkBoundsRef[0] = rect
                                    currentOnArtworkBoundsMeasured(rect)
                                }
                            }
                            .graphicsLayer {
                                alpha = artworkAlphaProvider?.invoke() ?: 1f
                            }
                            .sharedArtworkBounds(sharedKey = sharedKey, clipShape = CircleShape)
                            .clip(CircleShape)
                            .border(
                                width = 1.dp,
                                color = Color.White.copy(alpha = if (isLight) 0.7f else 0.35f),
                                shape = CircleShape
                            )
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(1.dp)
                    ) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.SemiBold,
                                shadow = textShadow
                            ),
                            color = primaryTextColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            val sourceBadge = track.onlineSourceBadge
                            if (sourceBadge == null) {
                                MediaTypeEmojiBadge(
                                    videoAvailable = resolveTrackVideoAvailable(track, LocalTrackVideoAvailability.current),
                                    compact = true
                                )
                            } else {
                                val videoAvailable = if (sourceBadge.equals("Y", ignoreCase = true)) {
                                    resolveTrackVideoAvailable(track, LocalTrackVideoAvailability.current)
                                } else {
                                    null
                                }
                                OnlineSourceBadge(
                                    badge = sourceBadge,
                                    compact = true,
                                    videoAvailable = videoAvailable
                                )
                            }
                            Text(
                                text = "${track.artist} • ${pipelineState.badge.label}",
                                style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                                color = secondaryTextColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                        }
                    }
                    IconButton(
                        onClick = onTogglePlayPause,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("mini_player_play_pause")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = "Play or pause",
                            tint = primaryTextColor
                        )
                    }
                    IconButton(
                        onClick = onNext,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.SkipNext,
                            contentDescription = "Next track",
                            tint = primaryTextColor
                        )
                    }
                }

                LiquidGlassProgressHairline(
                    positionFlow = positionFlow,
                    fallbackPositionMs = positionMs,
                    durationMs = durationMs,
                    isLight = isLight,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp)
                        .padding(bottom = 3.dp)
                )
            }
        }
    }
}

@Composable
private fun LiquidGlassProgressHairline(
    positionFlow: StateFlow<Long>?,
    fallbackPositionMs: Long,
    durationMs: Long,
    isLight: Boolean,
    modifier: Modifier = Modifier
) {
    val livePosState = if (positionFlow != null) {
        positionFlow.collectAsStateWithLifecycle()
    } else {
        null
    }
    val accent = if (isLight) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.90f)
    val trackColor = if (isLight) Color.Black.copy(alpha = 0.14f) else Color.White.copy(alpha = 0.22f)

    Spacer(
        modifier = modifier
            .height(2.5.dp)
            .drawBehind {
                val h = size.height
                val r = h * 0.5f
                val corner = CornerRadius(r, r)
                drawRoundRect(color = trackColor, cornerRadius = corner)
                val livePosMs = livePosState?.value ?: fallbackPositionMs
                val progress = if (durationMs > 0L) (livePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                if (progress > 0f) {
                    drawRoundRect(
                        color = accent,
                        size = Size(size.width * progress, h),
                        cornerRadius = corner
                    )
                }
            }
    )
}
