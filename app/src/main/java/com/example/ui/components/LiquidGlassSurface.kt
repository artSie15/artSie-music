package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.example.ui.theme.LocalThemePalette
import kotlin.math.roundToInt

private const val LIQUID_GLASS_CARD_AGSL = """
uniform shader content;
uniform float2 uSize;
uniform float uBleed;
uniform float uCornerRadius;
uniform float uTime;
uniform float uWaveAmp;

half4 main(float2 fragCoord) {
    float2 totalSize = uSize + float2(uBleed * 2.0);
    float2 localCoord = fragCoord - float2(uBleed);
    float2 halfSize = max(uSize * 0.5, float2(1.0));
    float2 p = localCoord - halfSize;

    // General rounded-rectangle / pill signed distance field
    float r = clamp(uCornerRadius, 1.0, min(halfSize.x, halfSize.y));
    float2 q = abs(p) - (halfSize - float2(r));
    float2 qMax = max(q, float2(0.0));
    float qLen = length(qMax);
    float sdf = qLen + min(max(q.x, q.y), 0.0) - r;

    // Outward normal from rounded perimeter
    float2 n;
    if (qLen > 0.0001) {
        n = sign(p) * (qMax / qLen);
    } else if (q.x > q.y) {
        n = float2(p.x >= 0.0 ? 1.0 : -1.0, 0.0);
    } else {
        n = float2(0.0, p.y >= 0.0 ? 1.0 : -1.0);
    }

    float distFromEdge = max(-sdf, 0.0);
    float rimWidth = clamp(r * 0.72, 16.0, 48.0);
    float rim = 1.0 - smoothstep(0.0, rimWidth, distFromEdge);
    float bevel = rim * rim * (0.9 + 0.5 * rim);

    // Convex liquid lens refraction bending edge light inward
    float refractStrength = clamp(r * 0.44, 11.0, 28.0);
    float2 refractOffset = -n * bevel * refractStrength;

    // Organic wavy distortion under the glass
    float normDenom = max(min(uSize.x, uSize.y), 1.0);
    float2 normP = localCoord / normDenom;
    float w1 = sin(normP.x * 3.4 + uTime + cos(normP.y * 3.0 - uTime * 0.65));
    float w2 = cos(normP.x * 2.5 - normP.y * 3.8 - uTime * 0.8);
    float waveMask = 0.68 + 0.32 * (1.0 - rim);
    float2 waveOffset = float2(w1 * 0.90 + w2 * 0.48, w2 * 0.98 - w1 * 0.42) * uWaveAmp * waveMask;

    float2 baseUv = fragCoord + refractOffset + waveOffset;
    float2 minUv = float2(0.5);
    float2 maxUv = max(totalSize - float2(0.5), float2(1.0));

    half3 col;
    if (rim > 0.035) {
        // Subtle RGB chromatic dispersion along curved bevel and edge ripples
        float chromaPx = clamp(0.75 + 3.2 * bevel, 0.75, 4.2);
        float2 waveDir = waveOffset / max(length(waveOffset), 0.001);
        float2 dispDir = n * (0.72 + 0.28 * rim) + waveDir * 0.28;
        half rCol = content.eval(clamp(baseUv + dispDir * chromaPx, minUv, maxUv)).r;
        half gCol = content.eval(clamp(baseUv, minUv, maxUv)).g;
        half bCol = content.eval(clamp(baseUv - dispDir * chromaPx, minUv, maxUv)).b;
        col = half3(rCol, gCol, bCol);
    } else {
        // Single-tap fast path across the flat glass interior (cuts texture bandwidth ~60%)
        col = content.eval(clamp(baseUv, minUv, maxUv)).rgb;
    }

    // Subtle optical vibrancy & crisp internal rim caustic sheen
    half luma = dot(col, half3(0.299, 0.587, 0.114));
    col = mix(half3(luma), col, half(1.18));

    if (rim > 0.001) {
        float topFactor = clamp(1.0 - (localCoord.y / max(uSize.y, 1.0)), 0.0, 1.0);
        float bottomFactor = clamp((localCoord.y / max(uSize.y, 1.0)) - 0.55, 0.0, 0.45) / 0.45;
        float rim2 = rim * rim;
        float caustic = (rim2 * rim * (0.8 + 0.2 * rim)) * (0.10 + 0.26 * topFactor + 0.08 * bottomFactor);
        col += half3(half(caustic * 0.96), half(caustic), half(caustic * 1.04));
    }

    return half4(clamp(col, half3(0.0), half3(1.0)), half(1.0));
}
"""

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
internal fun createLiquidGlassShader(): RuntimeShader? =
    runCatching { RuntimeShader(LIQUID_GLASS_CARD_AGSL) }.getOrNull()

val LocalLiquidGlassEnabled = compositionLocalOf { true }

/**
 * Renders the optical Apple-style Liquid Glass background chrome:
 * optional live refracted & softly blurred [backdropLayer] (when same-window coordinates are provided),
 * translucent frosted glass wash, soft top specular arc, bottom internal caustic bounce,
 * cyan/rose chromatic Fresnel rim, crisp white border, and top-center glint line.
 */
@Composable
fun LiquidGlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 24.dp,
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    cardCoordsProvider: (() -> LayoutCoordinates?)? = null,
    translationYProvider: (() -> Float)? = null,
    blurRadiusDp: Dp = 4.5.dp,
    fallbackBlurRadiusDp: Dp = 5.5.dp,
    waveAmpDp: Dp = 1.95.dp,
    bleedDp: Dp = 28.dp,
    accentTint: Color? = null,
    isLightOverride: Boolean? = null,
    reduceAnimation: Boolean = false,
    shadowElevation: Dp = 20.dp,
    fallbackAlphaScale: Float = 1f,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalThemePalette.current
    val isLight = isLightOverride ?: palette.isLight
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val density = LocalDensity.current
    val shape: Shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }

    val bleedPx = remember(density, bleedDp) { with(density) { bleedDp.roundToPx() } }
    val blurRadiusPx = remember(density, blurRadiusDp) { with(density) { blurRadiusDp.toPx() } }
    val fallbackBlurRadiusPx = remember(density, fallbackBlurRadiusDp) { with(density) { fallbackBlurRadiusDp.toPx() } }
    val waveAmpPx = remember(density, waveAmpDp) { with(density) { waveAmpDp.toPx() } }
    val cornerRadiusPx = remember(density, cornerRadius) { with(density) { cornerRadius.toPx() } }

    var measuredSize by remember { mutableStateOf(IntSize.Zero) }
    var internalCardCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }

    val canUseBackdrop = liquidGlassEnabled &&
        backdropLayer != null &&
        !backdropLayer.isReleased &&
        backdropCoordsProvider != null &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    val runtimeShader = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && canUseBackdrop) {
        remember { createLiquidGlassShader() }
    } else {
        null
    }

    val cachedRenderEffect = if (canUseBackdrop && measuredSize.width > 0 && measuredSize.height > 0) {
        val wPx = measuredSize.width.toFloat()
        val hPx = measuredSize.height.toFloat()
        val clampedCornerPx = cornerRadiusPx.coerceAtMost(minOf(wPx, hPx) * 0.5f)
        remember(wPx, hPx, bleedPx, blurRadiusPx, fallbackBlurRadiusPx, clampedCornerPx, waveAmpPx, runtimeShader) {
            when {
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && runtimeShader != null -> {
                    runtimeShader.setFloatUniform("uSize", wPx, hPx)
                    runtimeShader.setFloatUniform("uBleed", bleedPx.toFloat())
                    runtimeShader.setFloatUniform("uCornerRadius", clampedCornerPx)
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

    val solidCardColor = if (isLight) Color(0xFFF3F6FB) else Color(0xFF171C28)
    val solidCardBorderColor = if (isLight) {
        Color.Black.copy(alpha = 0.12f)
    } else {
        Color.White.copy(alpha = 0.14f)
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = if (liquidGlassEnabled) shadowElevation else (shadowElevation * 0.45f).coerceAtMost(8.dp),
                shape = shape,
                ambientColor = Color.Black.copy(alpha = if (isLight) 0.16f else 0.48f),
                spotColor = Color.Black.copy(alpha = if (isLight) 0.22f else 0.58f),
                clip = false
            )
            .clip(shape)
            .then(
                if (!liquidGlassEnabled) {
                    Modifier
                        .background(solidCardColor, shape)
                        .border(1.dp, solidCardBorderColor, shape)
                } else {
                    Modifier
                }
            )
            .onGloballyPositioned { coords ->
                internalCardCoords = coords
                if (measuredSize != coords.size) measuredSize = coords.size
            }
    ) {
        // 1. Live refracted & softly blurred backdrop sampled from same-window GraphicsLayer
        if (liquidGlassEnabled && canUseBackdrop && backdropLayer != null && measuredSize.width > 0 && measuredSize.height > 0) {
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
                        val myCoords = cardCoordsProvider?.invoke() ?: internalCardCoords
                        if (bgCoords != null && myCoords != null && bgCoords.isAttached && myCoords.isAttached) {
                            val localOffset = runCatching {
                                bgCoords.localPositionOf(myCoords, Offset.Zero)
                            }.getOrNull() ?: return@drawBehind
                            val liveTy = translationYProvider?.invoke() ?: 0f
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
            // Translucent frosted liquid glass base when in a separate Popup window or API < 31
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colors = if (isLight) {
                                listOf(
                                    Color.White.copy(alpha = (0.80f * fallbackAlphaScale).coerceIn(0f, 1f)),
                                    Color(0xFFEEF3FA).copy(alpha = (0.74f * fallbackAlphaScale).coerceIn(0f, 1f)),
                                    Color(0xFFE1E9F4).copy(alpha = (0.82f * fallbackAlphaScale).coerceIn(0f, 1f))
                                )
                            } else {
                                listOf(
                                    Color(0xFF283142).copy(alpha = (0.78f * fallbackAlphaScale).coerceIn(0f, 1f)),
                                    Color(0xFF141A26).copy(alpha = (0.74f * fallbackAlphaScale).coerceIn(0f, 1f)),
                                    Color(0xFF0D121B).copy(alpha = (0.84f * fallbackAlphaScale).coerceIn(0f, 1f))
                                )
                            }
                        )
                    )
            )
        }

        if (liquidGlassEnabled) {
            // 2. Optical translucent glass wash (+ optional album-art hue whisper)
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = if (isLight) {
                                arrayOf(
                                    0.0f to Color.White.copy(alpha = if (canUseBackdrop) 0.28f else 0.14f),
                                    0.42f to Color.White.copy(alpha = if (canUseBackdrop) 0.12f else 0.05f),
                                    1.0f to Color(0xFFDCE6F4).copy(alpha = if (canUseBackdrop) 0.24f else 0.12f)
                                )
                            } else {
                                arrayOf(
                                    0.0f to Color.White.copy(alpha = if (canUseBackdrop) 0.13f else 0.09f),
                                    0.36f to (accentTint ?: Color(0xFF101622)).copy(alpha = if (canUseBackdrop) 0.24f else 0.14f),
                                    1.0f to Color(0xFF090D16).copy(alpha = if (canUseBackdrop) 0.36f else 0.20f)
                                )
                            }
                        )
                    )
            )

            // 3. Glossy top specular arc, bottom caustic bounce, chromatic Fresnel rim & bright glint
            Spacer(
                modifier = Modifier
                    .matchParentSize()
                    .drawWithCache {
                        val w = size.width
                        val h = size.height
                        if (w <= 1f || h <= 1f) {
                            return@drawWithCache onDrawBehind { }
                        }
                        val maxR = minOf(w, h) * 0.5f
                        val r = cornerRadiusPx.coerceAtMost(maxR)
                        val topArcOffset = Offset(1.dp.toPx(), 0.75.dp.toPx())
                        val topArcSize = Size(w - 2.dp.toPx(), h - 1.5.dp.toPx())
                        val outerCorner = CornerRadius(r, r)

                        val topArcBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.White.copy(alpha = if (isLight) 0.54f else 0.30f),
                                0.16f to Color.White.copy(alpha = if (isLight) 0.20f else 0.10f),
                                0.42f to Color.Transparent
                            ),
                            startY = 0f,
                            endY = h
                        )
                        val bottomBounceBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.72f to Color.Transparent,
                                0.95f to Color(0xFFBFE9FF).copy(alpha = if (isLight) 0.16f else 0.10f),
                                1.0f to Color.White.copy(alpha = if (isLight) 0.26f else 0.15f)
                            ),
                            startY = 0f,
                            endY = h
                        )
                        val insetChroma = 1.6.dp.toPx()
                        val innerR = (r - insetChroma).coerceAtLeast(0f)
                        val chromaOffset = Offset(insetChroma, insetChroma)
                        val chromaSize = Size(w - insetChroma * 2f, h - insetChroma * 2f)
                        val chromaCorner = CornerRadius(innerR, innerR)
                        val chromaStroke = Stroke(width = 1.1.dp.toPx())
                        val chromaBrush = Brush.horizontalGradient(
                            colors = listOf(
                                Color(0xFF7DD3FC).copy(alpha = if (isLight) 0.30f else 0.22f),
                                Color.Transparent,
                                Color(0xFFF9A8D4).copy(alpha = if (isLight) 0.26f else 0.20f)
                            )
                        )
                        val strokeW = 1.25.dp.toPx()
                        val halfStroke = strokeW * 0.5f
                        val borderR = (r - halfStroke).coerceAtLeast(0f)
                        val borderOffset = Offset(halfStroke, halfStroke)
                        val borderSize = Size(w - strokeW, h - strokeW)
                        val borderCorner = CornerRadius(borderR, borderR)
                        val borderStroke = Stroke(width = strokeW)
                        val borderBrush = Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.White.copy(alpha = if (isLight) 0.90f else 0.64f),
                                0.22f to Color.White.copy(alpha = if (isLight) 0.42f else 0.22f),
                                0.74f to Color.White.copy(alpha = if (isLight) 0.22f else 0.12f),
                                1.0f to Color.White.copy(alpha = if (isLight) 0.58f else 0.34f)
                            )
                        )
                        val glintInset = (r * 0.85f).coerceAtMost(w * 0.28f)
                        val drawGlint = w > glintInset * 2f + 16f
                        val glintY = 1.dp.toPx()
                        val glintStrokeW = 1.15.dp.toPx()
                        val glintBrush = if (drawGlint) {
                            Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    Color.White.copy(alpha = if (isLight) 0.84f else 0.58f),
                                    Color.White.copy(alpha = if (isLight) 0.94f else 0.68f),
                                    Color.White.copy(alpha = if (isLight) 0.84f else 0.58f),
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
                                cornerRadius = outerCorner
                            )
                            drawRoundRect(
                                brush = bottomBounceBrush,
                                cornerRadius = outerCorner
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

        // 4. Foreground card content
        content()
    }
}

private class GlassMenuPositionProvider(
    private val marginPx: Int
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize
    ): IntOffset {
        val rawX = if (anchorBounds.right - popupContentSize.width >= marginPx) {
            anchorBounds.right - popupContentSize.width
        } else {
            anchorBounds.left
        }
        val x = rawX.coerceIn(marginPx, (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx))

        val belowY = anchorBounds.bottom + marginPx / 2
        val aboveY = anchorBounds.top - popupContentSize.height - marginPx / 2
        val y = when {
            belowY + popupContentSize.height <= windowSize.height - marginPx -> belowY
            aboveY >= marginPx -> aboveY
            else -> (windowSize.height - popupContentSize.height - marginPx).coerceAtLeast(marginPx)
        }
        return IntOffset(x, y)
    }
}

/**
 * Drop-in Liquid Glass popup menu replacing Material 3 DropdownMenu with
 * zero full-screen blur, rounded edge-to-edge Liquid Glass chrome, and crisp spring animations.
 */
@Composable
fun LiquidGlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    accentTint: Color? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val expandedState = remember { MutableTransitionState(false) }
    expandedState.targetState = expanded

    if (expandedState.currentState || expandedState.targetState) {
        val density = LocalDensity.current
        val marginPx = remember(density) { with(density) { 12.dp.roundToPx() } }
        val positionProvider = remember(marginPx) { GlassMenuPositionProvider(marginPx) }
        val transition = updateTransition(expandedState, label = "liquid_glass_popup")
        val scale by transition.animateFloat(
            transitionSpec = {
                if (false isTransitioningTo true) {
                    spring(dampingRatio = 0.80f, stiffness = 460f)
                } else {
                    tween(durationMillis = 120)
                }
            },
            label = "popup_scale"
        ) { if (it) 1f else 0.90f }
        val alpha by transition.animateFloat(
            transitionSpec = {
                tween(durationMillis = if (targetState) 140 else 100)
            },
            label = "popup_alpha"
        ) { if (it) 1f else 0f }

        val palette = LocalThemePalette.current
        val isLight = palette.isLight
        val fgColor = if (isLight) Color(0xFF0E131D) else Color.White

        Popup(
            popupPositionProvider = positionProvider,
            onDismissRequest = onDismissRequest,
            properties = PopupProperties(
                focusable = true,
                dismissOnBackPress = true,
                dismissOnClickOutside = true,
                clippingEnabled = true
            )
        ) {
            LiquidGlassCard(
                cornerRadius = 20.dp,
                accentTint = accentTint,
                isLightOverride = isLight,
                shadowElevation = 18.dp,
                fallbackAlphaScale = 0.88f,
                modifier = modifier
                    .padding(horizontal = 4.dp, vertical = 4.dp)
                    .width(IntrinsicSize.Max)
                    .widthIn(min = 216.dp, max = 284.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        this.alpha = alpha
                        transformOrigin = TransformOrigin(0.92f, 0.08f)
                    }
            ) {
                CompositionLocalProvider(LocalContentColor provides fgColor) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 6.dp),
                        content = content
                    )
                }
            }
        }
    }
}

@Composable
fun LiquidGlassDropdownMenuItem(
    text: @Composable () -> Unit,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: (@Composable () -> Unit)? = null,
    enabled: Boolean = true
) {
    val fg = LocalContentColor.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .then(if (enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Start
    ) {
        if (leadingIcon != null) {
            CompositionLocalProvider(LocalContentColor provides fg.copy(alpha = if (enabled) 0.90f else 0.40f)) {
                Box(
                    modifier = Modifier.size(20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    leadingIcon()
                }
            }
            Spacer(Modifier.width(12.dp))
        }
        CompositionLocalProvider(LocalContentColor provides fg.copy(alpha = if (enabled) 0.96f else 0.42f)) {
            ProvideTextStyle(
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
            ) {
                Box(modifier = Modifier.weight(1f, fill = false)) {
                    text()
                }
            }
        }
    }
}
