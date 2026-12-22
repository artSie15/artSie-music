@file:OptIn(ExperimentalLayoutApi::class)

package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RenderEffect as ComposeRenderEffect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.LyricLine
import com.example.data.model.LyricWord
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private val WHITESPACE_REGEX = Regex("\\s+")
private val FLUID_ENTER_EASE = CubicBezierEasing(0.16f, 1f, 0.30f, 1f)
private val FLUID_EXIT_EASE = CubicBezierEasing(0.36f, 0f, 0.24f, 1f)
private const val LINE_TRANSITION_DURATION_MS = 640
private const val LINE_EXIT_DURATION_MS = 760L
private const val PRE_EXIT_SETTLE_MS = 120L
private const val PRE_EXIT_MIN_GAP_MS = 260L
private const val INTRO_DOTS_MIN_LEAD_MS = 1500L
private const val INTRO_DOTS_EXIT_LEAD_MS = 380L

// Small bounded cache of quantized GPU blur RenderEffects (API 31+) so animated
// focus-rack entrances & blur-dissolve exits never allocate kernels every frame.
private val blurEffectCache = LruCache<Int, ComposeRenderEffect>(28)

private fun getCachedBlurEffect(radiusPx: Float): ComposeRenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val quantized = radiusPx.roundToInt().coerceIn(0, 48)
    if (quantized < 1) return null
    synchronized(blurEffectCache) {
        blurEffectCache.get(quantized)?.let { return it }
        val fx = RenderEffect.createBlurEffect(
            quantized.toFloat(),
            quantized.toFloat(),
            Shader.TileMode.DECAL
        ).asComposeRenderEffect()
        blurEffectCache.put(quantized, fx)
        return fx
    }
}

/**
 * 5 discrete size multipliers ordered from largest (tier 0: fewest letters)
 * to smallest (tier 4: most letters).
 */
val KARAOKE_WORD_SIZE_TIERS = floatArrayOf(1.52f, 1.32f, 1.12f, 0.96f, 0.84f)

/**
 * Returns one of 5 deterministic pseudo-random size multipliers for a lyric word.
 * Key short/punchy words bloom prominently while longer words stay compact and balanced,
 * echoing kinetic editorial typography with zero flicker across frames.
 */
fun karaokeWordSizeMultiplier(
    wordText: String,
    lineIndex: Int,
    wordIndex: Int
): Float {
    val letters = wordText.count { it.isLetterOrDigit() }
    val baseTier = when {
        letters <= 3 -> 0
        letters <= 4 -> 1
        letters <= 6 -> 2
        letters <= 8 -> 3
        else -> 4
    }
    var h = wordText.hashCode()
    h = 31 * h + lineIndex * 19
    h = 31 * h + wordIndex * 41
    val roll = abs(h) % 10
    val jitter = when {
        letters <= 2 -> if (roll < 4) 1 else 0
        letters >= 9 -> if (roll < 3) -1 else 0
        roll <= 1 -> -1
        roll == 9 -> 1
        else -> 0
    }
    val tierIdx = (baseTier + jitter).coerceIn(0, KARAOKE_WORD_SIZE_TIERS.lastIndex)
    return KARAOKE_WORD_SIZE_TIERS[tierIdx]
}

/**
 * Returns a deterministic pseudo-random vertical offset fraction in [-1f, 1f] for [lineIndex].
 * Guarantees consecutive lines visibly alternate up and down so the lyric block glides
 * organically between high, center, and low vertical positions without random jitter on recomposition.
 */
fun karaokeLineVerticalOffsetFraction(
    lineText: String,
    lineIndex: Int,
    previousLineText: String? = null
): Float {
    val raw = rawVerticalFraction(lineText, lineIndex)
    if (lineIndex <= 0 || previousLineText == null) return raw
    val prev = rawVerticalFraction(previousLineText, lineIndex - 1)
    // Ensure a clearly perceptible vertical shift between consecutive lines
    if (abs(raw - prev) < 0.62f) {
        val flipped = if (prev >= 0f) -abs(raw).coerceAtLeast(0.55f) else abs(raw).coerceAtLeast(0.55f)
        return flipped.coerceIn(-1f, 1f)
    }
    return raw
}

private fun rawVerticalFraction(lineText: String, lineIndex: Int): Float {
    var h = lineText.hashCode()
    h = 31 * h + (lineIndex + 7) * 97
    h = h xor (h ushr 16)
    val norm = (abs(h) % 1001) / 500f - 1f // [-1f, 1f]
    // Push gently away from dead-center so movement feels intentional and fluid
    val shaped = if (abs(norm) < 0.28f) {
        if (lineIndex % 2 == 0) 0.42f + abs(norm) * 0.6f else -(0.42f + abs(norm) * 0.6f)
    } else {
        norm
    }
    return shaped.coerceIn(-1f, 1f)
}

/**
 * Computes the maximum safe vertical drift in dp for a line given font size and word count,
 * keeping larger multi-row lines comfortably clear of surrounding UI chrome.
 */
private fun lineMaxVerticalDriftDp(baseFontSize: TextUnit, wordCount: Int): Float {
    if (baseFontSize.value < 24f) return 0f
    return when {
        wordCount <= 4 -> 32f
        wordCount <= 6 -> 26f
        wordCount <= 8 -> 20f
        else -> 14f
    }
}

/**
 * Resolves word-level timing spans for [line].
 * Uses native enhanced LRC [LyricLine.words] when present, otherwise distributes
 * word sweep durations cleanly across the line window weighted by letter count.
 */
fun resolveKaraokeWords(
    line: LyricLine,
    nextLineTimestampMs: Long?
): List<LyricWord> {
    if (line.words.isNotEmpty()) {
        return line.words.mapNotNull { w ->
            val trimmed = w.text.trim()
            if (trimmed.isEmpty()) null else w.copy(text = trimmed)
        }
    }
    val tokens = line.text.trim().split(WHITESPACE_REGEX).filter { it.isNotBlank() }
    if (tokens.isEmpty()) return emptyList()

    val startMs = line.timestampMs
    val fallbackDur = (tokens.size * 380L).coerceIn(1800L, 4800L)
    val rawEnd = nextLineTimestampMs?.takeIf { it > startMs + 500L } ?: (startMs + fallbackDur)
    // Finish sweeping slightly before the next line starts so the blur-dissolve exit breathes cleanly
    val activeSpanMs = ((rawEnd - startMs) * 0.90f).toLong().coerceAtLeast(tokens.size * 180L)

    val weights = tokens.map { tok ->
        val letters = tok.count { it.isLetterOrDigit() }.coerceAtLeast(1)
        val pauseBonus = if (tok.endsWith(",") || tok.endsWith(";") || tok.endsWith(".")) 1.3f else 0f
        letters.toFloat() * 0.72f + 1.2f + pauseBonus
    }
    val totalWeight = weights.sum().coerceAtLeast(1f)

    var cursor = startMs.toFloat()
    return tokens.mapIndexed { idx, tok ->
        val wMs = (weights[idx] / totalWeight) * activeSpanMs.toFloat()
        val wStart = cursor.toLong()
        cursor += wMs
        val wEnd = cursor.toLong().coerceAtLeast(wStart + 80L)
        LyricWord(text = tok, startMs = wStart, endMs = wEnd)
    }
}

/**
 * Computes per-word karaoke sweep progress in [0f, 1f] for [effectivePosMs].
 */
fun computeWordSweepProgress(word: LyricWord, effectivePosMs: Long): Float {
    val dur = (word.endMs - word.startMs).coerceAtLeast(1L)
    return ((effectivePosMs - word.startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
}

/**
 * Computes staggered per-word progress in [0f, 1f] for smooth overlapping word-wave
 * entrance and exit transitions purely on the GPU layer phase.
 */
private fun staggeredWordProgress(
    globalProgress: Float,
    wordIndex: Int,
    wordCount: Int,
    window: Float,
    easing: CubicBezierEasing
): Float {
    val clamped = globalProgress.coerceIn(0f, 1f)
    if (wordCount <= 1) return easing.transform(clamped)
    val maxStart = (1f - window).coerceAtLeast(0f)
    val start = (wordIndex.toFloat() / (wordCount - 1).coerceAtLeast(1)) * maxStart
    val local = ((clamped - start) / window).coerceIn(0f, 1f)
    return easing.transform(local)
}

private fun staggeredWordProgressLinear(
    globalProgress: Float,
    wordIndex: Int,
    wordCount: Int,
    window: Float
): Float {
    val clamped = globalProgress.coerceIn(0f, 1f)
    if (wordCount <= 1) return clamped
    val maxStart = (1f - window).coerceAtLeast(0f)
    val start = (wordIndex.toFloat() / (wordCount - 1).coerceAtLeast(1)) * maxStart
    return ((clamped - start) / window).coerceIn(0f, 1f)
}

private data class WordExitTransform(
    val translationYPx: Float,
    val scale: Float
)

/**
 * Staggered per-word exit motion for local word progress [localT] in [0f, 1f]:
 * 1) slide upward smoothly, 2) zoom in cleanly.
 * Fading is applied at the line level so the entire line dissolves smoothly together.
 */
private fun computeWordExitTransform(
    localT: Float,
    slideUpPx: Float,
    maxZoomDelta: Float
): WordExitTransform {
    val t = localT.coerceIn(0f, 1f)
    // Phase 1: Slide upward (0.00 -> 0.44 brisk glide, gently coasting through the tail)
    val slideMain = FLUID_ENTER_EASE.transform((t / 0.44f).coerceIn(0f, 1f))
    val slideTail = ((t - 0.44f).coerceAtLeast(0f) / 0.56f).coerceIn(0f, 1f)
    val slideFraction = (slideMain * 0.78f + slideTail * 0.22f).coerceIn(0f, 1f)
    val ty = -slideUpPx * slideFraction

    // Phase 2: Zoom in (0.20 -> 0.76 smooth expansion right after word lifts upward)
    val zoomP = FLUID_EXIT_EASE.transform(((t - 0.20f) / 0.56f).coerceIn(0f, 1f))
    val scale = 1f + maxZoomDelta * zoomP

    return WordExitTransform(translationYPx = ty, scale = scale)
}

/**
 * Renders a single line of lyrics with GPU-accelerated word-by-word feathered ink sweep,
 * line-level optical Gaussian blur focus-rack entrance / dissolve exit (API 31+, smooth fade
 * fallback on older versions), staggered overlapping word-wave motion, and 5 dynamic
 * letter-count-based word sizes on a shared baseline.
 */
@Composable
fun KaraokeSweepLine(
    line: LyricLine,
    lineIndex: Int,
    nextLineTimestampMs: Long?,
    effectivePosMs: Long,
    baseFontSize: TextUnit,
    spokenColor: Color,
    activeWordColor: Color,
    upcomingColor: Color,
    reduceAnimation: Boolean = false,
    maxWordsPerFlow: Int = Int.MAX_VALUE,
    horizontalSpacing: Dp = 5.dp,
    enterProgressProvider: (() -> Float)? = null,
    exitProgressProvider: (() -> Float)? = null,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val maxBlurPx = remember(density, baseFontSize) {
        val dp = if (baseFontSize.value >= 28f) 13.dp else 6.dp
        with(density) { dp.toPx() }
    }
    val lineEnterShiftPx = remember(density, baseFontSize) {
        val dp = if (baseFontSize.value >= 28f) 24.dp else 12.dp
        with(density) { dp.toPx() }
    }
    val lineExitShiftPx = remember(density, baseFontSize) {
        val dp = if (baseFontSize.value >= 28f) 20.dp else 10.dp
        with(density) { dp.toPx() }
    }

    val lineTransitionModifier = Modifier.graphicsLayer {
        clip = false
        if (!reduceAnimation && exitProgressProvider != null) {
            // Keep line wrapper unscaled & unshifted so each word visibly slides up and zooms in
            // sequentially, while fading and softly blurring the entire line together.
            val raw = exitProgressProvider().coerceIn(0f, 1f)
            val fadePhase = ((raw - 0.36f) / 0.64f).coerceIn(0f, 1f)
            scaleX = 1f
            scaleY = 1f
            translationY = 0f
            alpha = (1f - fadePhase).pow(1.45f).coerceIn(0f, 1f)
            renderEffect = getCachedBlurEffect(maxBlurPx * 0.72f * fadePhase)
        } else if (!reduceAnimation && enterProgressProvider != null) {
            val raw = enterProgressProvider().coerceIn(0f, 1f)
            val wp = FLUID_ENTER_EASE.transform(raw)
            val inv = 1f - wp
            val s = 0.945f + 0.055f * wp
            scaleX = s
            scaleY = s
            translationY = lineEnterShiftPx * inv
            alpha = wp.pow(0.86f).coerceIn(0f, 1f)
            renderEffect = getCachedBlurEffect(maxBlurPx * inv.pow(1.15f))
        } else {
            scaleX = 1f
            scaleY = 1f
            translationY = 0f
            alpha = 1f
            renderEffect = null
        }
    }

    // Offscreen layers created by alpha < 1f or RenderEffect clip strictly to the composable's
    // own layout bounds. Expand the graphicsLayer box outward (and pull it back in .layout)
    // so words sliding upward, zooming in, and blurring fade smoothly with zero edge clipping
    // while keeping text wrapping and placement pixel-identical.
    val isPosterLine = baseFontSize.value >= 28f
    val verticalBleedDp = if (isPosterLine) 72.dp else 36.dp
    val horizontalBleedDp = if (isPosterLine) 48.dp else 24.dp
    val verticalBleedPx = remember(density, verticalBleedDp) {
        with(density) { verticalBleedDp.roundToPx() }
    }
    val horizontalBleedPx = remember(density, horizontalBleedDp) {
        with(density) { horizontalBleedDp.roundToPx() }
    }

    val unclippedTransitionModifier = Modifier
        .layout { measurable, constraints ->
            val extraW = horizontalBleedPx * 2
            val extraH = verticalBleedPx * 2
            val expandedConstraints = Constraints(
                minWidth = (constraints.minWidth + extraW).coerceAtLeast(0),
                maxWidth = if (constraints.hasBoundedWidth) {
                    (constraints.maxWidth + extraW).coerceAtLeast(constraints.minWidth + extraW)
                } else {
                    Constraints.Infinity
                },
                minHeight = (constraints.minHeight + extraH).coerceAtLeast(0),
                maxHeight = if (constraints.hasBoundedHeight) {
                    (constraints.maxHeight + extraH).coerceAtLeast(constraints.minHeight + extraH)
                } else {
                    Constraints.Infinity
                }
            )
            val placeable = measurable.measure(expandedConstraints)
            val reportedW = (placeable.width - extraW).coerceAtLeast(0)
            val reportedH = (placeable.height - extraH).coerceAtLeast(0)
            layout(reportedW, reportedH) {
                placeable.place(-horizontalBleedPx, -verticalBleedPx)
            }
        }
        .then(lineTransitionModifier)
        .padding(horizontal = horizontalBleedDp, vertical = verticalBleedDp)

    val words = remember(line.timestampMs, line.text, line.words, nextLineTimestampMs, maxWordsPerFlow) {
        resolveKaraokeWords(line, nextLineTimestampMs).take(maxWordsPerFlow)
    }
    if (words.isEmpty()) {
        val fallbackStyle = remember(baseFontSize, spokenColor) {
            TextStyle(
                color = spokenColor,
                fontSize = baseFontSize,
                fontWeight = FontWeight.Bold
            )
        }
        Box(modifier = modifier.then(unclippedTransitionModifier)) {
            Text(
                text = line.text,
                style = fallbackStyle,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }

    val effectiveSpacing = if (baseFontSize.value >= 30f && horizontalSpacing == 5.dp) {
        9.dp
    } else {
        horizontalSpacing
    }
    val liftPx = remember(density, baseFontSize) {
        val dp = if (baseFontSize.value >= 28f) 4.2.dp else 2.2.dp
        with(density) { dp.toPx() }
    }
    val enterShiftXPx = remember(density) { with(density) { 8.dp.toPx() } }
    val enterShiftYPx = remember(density) { with(density) { 10.dp.toPx() } }
    val exitShiftYPx = remember(density, baseFontSize) {
        val dp = if (baseFontSize.value >= 28f) 28.dp else 14.dp
        with(density) { dp.toPx() }
    }
    val exitZoomDelta = if (baseFontSize.value >= 28f) 0.34f else 0.22f
    val activeShadow = remember(activeWordColor) {
        Shadow(
            color = activeWordColor.copy(alpha = 0.48f),
            offset = Offset(0f, 1.5f),
            blurRadius = 18f
        )
    }
    val spokenShadow = remember(activeWordColor) {
        Shadow(
            color = activeWordColor.copy(alpha = 0.18f),
            offset = Offset(0f, 1.2f),
            blurRadius = 6f
        )
    }

    FlowRow(
        modifier = modifier.then(unclippedTransitionModifier),
        horizontalArrangement = Arrangement.spacedBy(effectiveSpacing),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        val totalWords = words.size
        words.forEachIndexed { wordIdx, word ->
            val mult = remember(word.text, lineIndex, wordIdx) {
                karaokeWordSizeMultiplier(word.text, lineIndex, wordIdx)
            }
            val staticWordSize = remember(baseFontSize, mult) {
                (baseFontSize.value * mult).sp
            }
            val staticWeight = remember(mult) {
                if (mult >= 1.18f) FontWeight.Bold else FontWeight.SemiBold
            }
            val progress = computeWordSweepProgress(word, effectivePosMs)

            KaraokeSweepWord(
                text = word.text,
                fontSize = staticWordSize,
                fontWeight = staticWeight,
                progress = progress,
                wordIndex = wordIdx,
                wordCount = totalWords,
                spokenColor = spokenColor,
                activeWordColor = activeWordColor,
                upcomingColor = upcomingColor,
                activeShadow = activeShadow,
                spokenShadow = spokenShadow,
                liftPx = liftPx,
                enterShiftXPx = enterShiftXPx,
                enterShiftYPx = enterShiftYPx,
                exitShiftYPx = exitShiftYPx,
                exitZoomDelta = exitZoomDelta,
                reduceAnimation = reduceAnimation,
                enterProgressProvider = enterProgressProvider,
                exitProgressProvider = exitProgressProvider,
                modifier = Modifier.alignByBaseline()
            )
        }
    }
}

@Composable
private fun KaraokeSweepWord(
    text: String,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    progress: Float,
    wordIndex: Int,
    wordCount: Int,
    spokenColor: Color,
    activeWordColor: Color,
    upcomingColor: Color,
    activeShadow: Shadow,
    spokenShadow: Shadow,
    liftPx: Float,
    enterShiftXPx: Float,
    enterShiftYPx: Float,
    exitShiftYPx: Float,
    exitZoomDelta: Float,
    reduceAnimation: Boolean,
    enterProgressProvider: (() -> Float)?,
    exitProgressProvider: (() -> Float)?,
    modifier: Modifier = Modifier
) {
    val p = progress.coerceIn(0f, 1f)
    // Smooth asymmetric swell that eases naturally into the settled spoken scale without popping
    val arcPulse = if (p > 0.001f && p < 0.999f && !reduceAnimation) {
        sin(p.pow(0.82f) * PI).toFloat()
    } else {
        0f
    }
    val settleMix = if (!reduceAnimation) p.pow(0.9f) else 0f

    val upcomingStyle = remember(fontSize, fontWeight, upcomingColor) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            letterSpacing = (-0.3).sp,
            lineHeight = (fontSize.value * 1.12f).sp,
            color = upcomingColor
        )
    }
    val spokenStyle = remember(fontSize, fontWeight, spokenColor, spokenShadow) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            letterSpacing = (-0.3).sp,
            lineHeight = (fontSize.value * 1.12f).sp,
            color = spokenColor,
            shadow = spokenShadow
        )
    }
    val activeStyle = remember(fontSize, fontWeight, activeWordColor, activeShadow) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            letterSpacing = (-0.3).sp,
            lineHeight = (fontSize.value * 1.12f).sp,
            color = activeWordColor,
            shadow = activeShadow
        )
    }

    Box(
        modifier = modifier.graphicsLayer {
            // Smooth liquid singing swell & lift (GPU transform only — zero FlowRow relayout)
            var s = 1f + 0.025f * settleMix
            var tx = 0f
            var ty = 0f

            if (!reduceAnimation && arcPulse > 0f) {
                s += 0.115f * arcPulse
                ty -= liftPx * arcPulse
            }

            // Overlapping word-by-word gentle sweep-in wave (fade stays line-level)
            if (!reduceAnimation && enterProgressProvider != null && exitProgressProvider == null) {
                val wp = staggeredWordProgress(
                    globalProgress = enterProgressProvider(),
                    wordIndex = wordIndex,
                    wordCount = wordCount,
                    window = 0.66f,
                    easing = FLUID_ENTER_EASE
                )
                tx -= enterShiftXPx * (1f - wp)
                ty += enterShiftYPx * (1f - wp)
                s *= 0.92f + 0.08f * wp
            }

            // Staggered word-by-word exit motion: slide upward -> zoom in (fade stays line-level)
            if (!reduceAnimation && exitProgressProvider != null) {
                val localT = staggeredWordProgressLinear(
                    globalProgress = exitProgressProvider(),
                    wordIndex = wordIndex,
                    wordCount = wordCount,
                    window = 0.56f
                )
                val xform = computeWordExitTransform(
                    localT = localT,
                    slideUpPx = exitShiftYPx,
                    maxZoomDelta = exitZoomDelta
                )
                ty += xform.translationYPx
                s *= xform.scale
            }

            translationX = tx
            translationY = ty
            scaleX = s
            scaleY = s
            alpha = 1f
        }
    ) {
        when {
            p <= 0.001f -> {
                Text(
                    text = text,
                    style = upcomingStyle,
                    maxLines = 1,
                    softWrap = false
                )
            }
            p >= 0.999f -> {
                Text(
                    text = text,
                    style = spokenStyle,
                    maxLines = 1,
                    softWrap = false
                )
            }
            else -> {
                // Base unlit word softly visible ahead of the sweep front
                Text(
                    text = text,
                    style = upcomingStyle,
                    maxLines = 1,
                    softWrap = false
                )
                // Creamy, wide feathered left-to-right luminous ink sweep mask
                Text(
                    text = text,
                    style = activeStyle,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier
                        .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
                        .drawWithContent {
                            drawContent()
                            val w = size.width.coerceAtLeast(1f)
                            val feather = (w * 0.48f).coerceIn(18f, 64f)
                            val edge = p * (w + feather)
                            val solidStop = ((edge - feather) / w).coerceIn(0f, 0.97f)
                            val midHighStop = ((edge - feather * 0.62f) / w).coerceIn(solidStop + 0.005f, 0.98f)
                            val midLowStop = ((edge - feather * 0.28f) / w).coerceIn(midHighStop + 0.005f, 0.99f)
                            val fadeStop = (edge / w).coerceIn(midLowStop + 0.005f, 1f)
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0.0f to Color.Black,
                                    solidStop to Color.Black,
                                    midHighStop to Color.Black.copy(alpha = 0.76f),
                                    midLowStop to Color.Black.copy(alpha = 0.30f),
                                    fadeStop to Color.Transparent,
                                    1.0f to Color.Transparent
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                )
            }
        }
    }
}

/**
 * Three softly breathing circular dots shown during instrumental intros before the first lyric enters.
 * Driven strictly by [effectivePosMs] so motion pauses cleanly when playback pauses.
 */
@Composable
private fun InstrumentalBreathingDots(
    effectivePosMs: Long,
    dotColor: Color,
    baseFontSize: TextUnit,
    reduceAnimation: Boolean,
    exitAlpha: Float,
    modifier: Modifier = Modifier
) {
    val dotDiameter = remember(baseFontSize) {
        (baseFontSize.value * 0.34f).coerceIn(6f, 14f).dp
    }
    val dotSpacing = remember(baseFontSize) {
        (baseFontSize.value * 0.24f).coerceIn(5f, 11f).dp
    }
    val density = LocalDensity.current
    val bobPx = remember(density, dotDiameter) {
        with(density) { (dotDiameter.value * 0.20f).dp.toPx() }
    }
    val blurPx = remember(density) { with(density) { 8.dp.toPx() } }
    val phaseRad = (effectivePosMs / 1000f) * 2.5f

    Row(
        modifier = modifier.graphicsLayer {
            val a = exitAlpha.coerceIn(0f, 1f)
            alpha = a
            renderEffect = if (!reduceAnimation && a < 0.99f) {
                getCachedBlurEffect(blurPx * (1f - a))
            } else {
                null
            }
        },
        horizontalArrangement = Arrangement.spacedBy(dotSpacing),
        verticalAlignment = Alignment.CenterVertically
    ) {
        repeat(3) { idx ->
            Box(
                modifier = Modifier
                    .size(dotDiameter)
                    .graphicsLayer {
                        if (reduceAnimation) {
                            alpha = 0.72f
                            scaleX = 1f
                            scaleY = 1f
                            translationY = 0f
                        } else {
                            val wave = (sin(phaseRad - idx * 0.9f) + 1f) * 0.5f // [0, 1]
                            val s = 0.80f + 0.32f * wave
                            scaleX = s
                            scaleY = s
                            translationY = -bobPx * wave
                            alpha = 0.32f + 0.66f * wave
                        }
                    }
                    .background(dotColor, CircleShape)
            )
        }
    }
}

/**
 * Displays synced karaoke lyrics with:
 * - Three breathing intro dots before the first lyric line (matching instrumental intro cadence)
 * - Deterministic pseudo-random up/down vertical position glide per line via damped spring physics
 * - Optical Gaussian blur focus-rack entrance and soft blur-dissolve exit (API 31+, smooth fade fallback)
 * - Feathered left-to-right word-by-word luminous ink sweep with 5 dynamic letter-count sizes
 * - Upcoming 2nd line preview gliding softly in compact/short-line layouts
 */
@Composable
fun TwoLineKaraokeLyricsView(
    lines: List<LyricLine>,
    effectivePosMs: Long,
    accentColor: Color,
    textColor: Color,
    reduceAnimation: Boolean,
    baseFontSize: TextUnit = 14.sp,
    onLineClick: ((Long) -> Unit)? = null,
    onOpenFullLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (lines.isEmpty()) return

    val firstLineTs = lines.first().timestampMs
    val showIntroDots = firstLineTs >= INTRO_DOTS_MIN_LEAD_MS &&
        effectivePosMs < firstLineTs - INTRO_DOTS_EXIT_LEAD_MS
    val introDotsAlpha = if (!showIntroDots) {
        0f
    } else {
        val remainingMs = (firstLineTs - INTRO_DOTS_EXIT_LEAD_MS) - effectivePosMs
        (remainingMs / 550f).coerceIn(0f, 1f)
    }

    val activeIdx = remember(lines, effectivePosMs) {
        lines.indexOfLast { it.timestampMs <= effectivePosMs }.coerceAtLeast(0)
    }

    var displayedIdx by remember(lines) { mutableIntStateOf(activeIdx) }
    var outgoingLine by remember(lines) { mutableStateOf<Pair<Int, LyricLine>?>(null) }
    var outgoingDriftY by remember(lines) { mutableStateOf(0f) }
    var outgoingStartExitProgress by remember(lines) { mutableStateOf(0f) }
    val slideAnim = remember { Animatable(1f) }
    val verticalDriftAnim = remember { Animatable(0f) }
    val density = LocalDensity.current

    val isPosterScale = baseFontSize.value >= 24f
    val previewShiftPx = remember(density, baseFontSize) {
        with(density) { (baseFontSize.value * 1.25f).dp.toPx() }
    }
    val previewMaxBlurPx = remember(density, isPosterScale) {
        with(density) { (if (isPosterScale) 6.dp else 3.dp).toPx() }
    }
    val floatAmpPx = remember(density, isPosterScale) {
        if (isPosterScale) with(density) { 2.6.dp.toPx() } else 0f
    }

    val activeLineForPreExit = lines.getOrNull(displayedIdx)
    val activeNextTsForPreExit = lines.getOrNull(displayedIdx + 1)?.timestampMs
    val currentLineWords = remember(activeLineForPreExit?.timestampMs, activeLineForPreExit?.text, activeLineForPreExit?.words, activeNextTsForPreExit) {
        activeLineForPreExit?.let { resolveKaraokeWords(it, activeNextTsForPreExit) }.orEmpty()
    }
    val currentPreExitProgress = if (!reduceAnimation && !showIntroDots && currentLineWords.isNotEmpty()) {
        val lastEndMs = currentLineWords.last().endMs
        val hasPauseAfter = activeNextTsForPreExit == null || activeNextTsForPreExit - lastEndMs >= PRE_EXIT_MIN_GAP_MS
        val startExitMs = lastEndMs + PRE_EXIT_SETTLE_MS
        if (hasPauseAfter && effectivePosMs > startExitMs) {
            ((effectivePosMs - startExitMs).toFloat() / LINE_EXIT_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
    } else {
        0f
    }

    fun targetDriftPxFor(idx: Int): Float {
        if (!isPosterScale || reduceAnimation || idx !in lines.indices) return 0f
        val line = lines[idx]
        val prevText = lines.getOrNull(idx - 1)?.text
        val wordCount = line.text.trim().split(WHITESPACE_REGEX).count { it.isNotBlank() }
        val maxDp = lineMaxVerticalDriftDp(baseFontSize, wordCount)
        val frac = karaokeLineVerticalOffsetFraction(line.text, idx, prevText)
        return with(density) { (frac * maxDp).dp.toPx() }
    }

    // Seed initial drift position cleanly when track lyrics load
    LaunchedEffect(lines) {
        verticalDriftAnim.snapTo(targetDriftPxFor(activeIdx))
    }

    // Smoothly glide the active lyric line's vertical position up/down with spring inertia
    LaunchedEffect(activeIdx, lines, reduceAnimation, isPosterScale) {
        val targetY = targetDriftPxFor(activeIdx)
        if (reduceAnimation || !isPosterScale) {
            verticalDriftAnim.snapTo(targetY)
        } else {
            verticalDriftAnim.animateTo(
                targetValue = targetY,
                animationSpec = spring(
                    dampingRatio = 0.78f,
                    stiffness = 135f
                )
            )
        }
    }

    LaunchedEffect(activeIdx, lines, showIntroDots) {
        if (showIntroDots) {
            outgoingLine = null
            outgoingStartExitProgress = 0f
            displayedIdx = 0
            slideAnim.snapTo(0f)
            return@LaunchedEffect
        }
        val enteringFromIntro = displayedIdx == 0 && slideAnim.value < 0.05f && activeIdx == 0
        if (enteringFromIntro && !reduceAnimation) {
            outgoingLine = null
            outgoingStartExitProgress = 0f
            slideAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = LINE_TRANSITION_DURATION_MS, easing = FLUID_ENTER_EASE)
            )
            return@LaunchedEffect
        }
        if (activeIdx == displayedIdx) return@LaunchedEffect
        val isForwardStep = activeIdx == displayedIdx + 1
        if (isForwardStep && !reduceAnimation && displayedIdx in lines.indices) {
            outgoingLine = displayedIdx to lines[displayedIdx]
            outgoingDriftY = verticalDriftAnim.value
            outgoingStartExitProgress = currentPreExitProgress
            displayedIdx = activeIdx
            slideAnim.snapTo(0f)
            slideAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = LINE_EXIT_DURATION_MS.toInt(),
                    easing = androidx.compose.animation.core.LinearEasing
                )
            )
            outgoingLine = null
            outgoingStartExitProgress = 0f
        } else {
            outgoingLine = null
            outgoingStartExitProgress = 0f
            displayedIdx = activeIdx
            slideAnim.snapTo(if (reduceAnimation) 1f else 0f)
            if (!reduceAnimation) {
                slideAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 420, easing = FLUID_ENTER_EASE)
                )
            }
        }
    }

    val currentLine = lines.getOrNull(displayedIdx)
    val nextLine = lines.getOrNull(displayedIdx + 1)
    val nextNextTs = lines.getOrNull(displayedIdx + 2)?.timestampMs
    val currentNextTs = nextLine?.timestampMs
    val outPair = outgoingLine
    val transitionProvider: () -> Float = remember(slideAnim) { { slideAnim.value } }
    val outgoingExitProvider: () -> Float = remember(slideAnim, outgoingStartExitProgress) {
        {
            val start = outgoingStartExitProgress.coerceIn(0f, 1f)
            (start + (1f - start) * slideAnim.value).coerceIn(0f, 1f)
        }
    }
    val currentExitProvider: (() -> Float)? = if (currentPreExitProgress > 0.001f && !reduceAnimation) {
        { currentPreExitProgress }
    } else {
        null
    }
    val showEnterTransition = !reduceAnimation && (outPair != null || slideAnim.value < 0.999f)

    // Continuous subtle organic buoyancy while a line lingers on screen
    val gentleFloatY = if (!reduceAnimation && floatAmpPx > 0f) {
        sin((effectivePosMs / 1000f) * 1.15f) * floatAmpPx
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpenFullLyrics() }
            .padding(vertical = 4.dp)
    ) {
        if (showIntroDots) {
            InstrumentalBreathingDots(
                effectivePosMs = effectivePosMs,
                dotColor = textColor,
                baseFontSize = baseFontSize,
                reduceAnimation = reduceAnimation,
                exitAlpha = introDotsAlpha,
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .graphicsLayer {
                        translationY = gentleFloatY
                    }
            )
        } else {
            // Outgoing finished line: stays at its previous vertical slot while softly dissolving out
            if (outPair != null) {
                val (outIdx, outLine) = outPair
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            translationY = outgoingDriftY + gentleFloatY
                        }
                ) {
                    KaraokeSweepLine(
                        line = outLine,
                        lineIndex = outIdx,
                        nextLineTimestampMs = currentLine?.timestampMs,
                        effectivePosMs = Long.MAX_VALUE / 2,
                        baseFontSize = baseFontSize,
                        spokenColor = textColor,
                        activeWordColor = textColor,
                        upcomingColor = textColor.copy(alpha = 0.55f),
                        reduceAnimation = reduceAnimation,
                        exitProgressProvider = outgoingExitProvider
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        translationY = verticalDriftAnim.value + gentleFloatY
                    },
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                // Top slot: Current active line sweeps & focuses smoothly in at its new vertical slot,
                // then immediately slides word-by-word upward, zooms in, and fades out once done sweeping.
                if (currentLine != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (onLineClick != null) {
                                    Modifier.clickable { onLineClick(currentLine.timestampMs) }
                                } else Modifier
                            )
                    ) {
                        KaraokeSweepLine(
                            line = currentLine,
                            lineIndex = displayedIdx,
                            nextLineTimestampMs = currentNextTs,
                            effectivePosMs = effectivePosMs,
                            baseFontSize = baseFontSize,
                            spokenColor = spokenColorOrDefault(accentColor, textColor),
                            activeWordColor = textColor,
                            upcomingColor = textColor.copy(alpha = 0.36f),
                            reduceAnimation = reduceAnimation,
                            enterProgressProvider = if (showEnterTransition && currentExitProvider == null) transitionProvider else null,
                            exitProgressProvider = currentExitProvider
                        )
                    }
                }

                // Bottom slot: 2nd upcoming line preview for compact layouts (Poster mode focuses purely on the floating active phrase like the video reference)
                val showNextPreview = nextLine != null && !isPosterScale
                if (showNextPreview && nextLine != null) {
                    val previewWords = remember(nextLine.text, displayedIdx + 1) {
                        nextLine.text.trim().split(WHITESPACE_REGEX).filter { it.isNotBlank() }
                    }
                    val previewSize = remember(baseFontSize) { (baseFontSize.value * 0.80f).sp }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                if (!reduceAnimation && slideAnim.value < 0.999f) {
                                    val t = FLUID_ENTER_EASE.transform(slideAnim.value.coerceIn(0f, 1f))
                                    val inv = 1f - t
                                    translationY = previewShiftPx * inv
                                    alpha = (0.38f * t).coerceIn(0f, 0.38f)
                                    renderEffect = getCachedBlurEffect(previewMaxBlurPx * inv)
                                } else {
                                    translationY = 0f
                                    alpha = 0.38f
                                    renderEffect = null
                                }
                            }
                            .then(
                                if (onLineClick != null) {
                                    Modifier.clickable { onLineClick(nextLine.timestampMs) }
                                } else Modifier
                            )
                    ) {
                        if (previewWords.isEmpty()) {
                            Text(
                                text = nextLine.text,
                                fontSize = previewSize,
                                color = textColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            val previewAnnotated = remember(previewWords, displayedIdx + 1, previewSize) {
                                buildAnnotatedString {
                                    previewWords.take(10).forEachIndexed { wIdx, w ->
                                        if (wIdx > 0) append(" ")
                                        val mult = 1f + (karaokeWordSizeMultiplier(w, displayedIdx + 1, wIdx) - 1f) * 0.50f
                                        withStyle(
                                            SpanStyle(
                                                fontSize = (previewSize.value * mult).sp,
                                                fontWeight = FontWeight.Medium
                                            )
                                        ) {
                                            append(w)
                                        }
                                    }
                                }
                            }
                            Text(
                                text = previewAnnotated,
                                color = textColor,
                                lineHeight = (previewSize.value * 1.15f).sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                } else if (nextNextTs == null && lines.size > 1) {
                    // Keep subtle breathing space on the very last lyric line
                    Box(modifier = Modifier.padding(vertical = 4.dp))
                }
            }
        }
    }
}

private fun spokenColorOrDefault(accentColor: Color, textColor: Color): Color {
    return lerp(textColor, accentColor, 0.14f)
}
