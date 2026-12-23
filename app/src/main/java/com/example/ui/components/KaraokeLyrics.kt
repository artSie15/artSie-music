@file:OptIn(ExperimentalLayoutApi::class)

package com.example.ui.components

import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import android.util.LruCache
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
private val RISE_ENTER_EASE = CubicBezierEasing(0.16f, 1.0f, 0.28f, 1.0f)
private val RISE_EXIT_EASE = CubicBezierEasing(0.32f, 0.0f, 0.22f, 1.0f)
private val INTERLUDE_DOT_EASE = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

private const val LINE_ENTER_DURATION_MS = 620
private const val LINE_EXIT_DURATION_MS = 740L
private const val INTERLUDE_MIN_GAP_MS = 3400L
private const val INTERLUDE_POST_LINE_HOLD_MS = 180L
private const val INTERLUDE_DOTS_EXIT_LEAD_MS = 420L
private const val INTRO_DOTS_MIN_LEAD_MS = 1500L
private const val INTRO_DOTS_EXIT_LEAD_MS = 380L

// Small bounded cache of quantized GPU blur RenderEffects (API 31+) so animated
// Rise & Glow focus-rack entrances & blur-dissolve exits never allocate kernels per frame.
private val blurEffectCache = LruCache<Int, ComposeRenderEffect>(36)

private fun getCachedBlurEffect(radiusPx: Float): ComposeRenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    val quantized = radiusPx.roundToInt().coerceIn(0, 56)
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
 * 5 discrete editorial scale tiers for Rise & Glow kinetic typography,
 * matching the bold hero-word / compact-connector contrast in the video reference.
 */
val KARAOKE_WORD_SIZE_TIERS = floatArrayOf(1.78f, 1.28f, 1.00f, 0.82f, 0.68f)

private val COMMON_CONNECTOR_WORDS = setOf(
    "sa", "ng", "na", "ni", "si", "ay", "ko", "mo", "ka", "pa", "ba", "at", "o",
    "a", "an", "the", "of", "to", "in", "on", "at", "by", "for", "and", "or", "is", "it", "be", "as", "so"
)

/**
 * Returns one of 5 deterministic editorial size multipliers for a lyric word.
 * Gives punchy content words strong hero presence (1.52x / 1.24x) while keeping
 * tiny connectors & filler words restrained (0.76x / 0.88x) on a shared baseline.
 */
fun karaokeWordSizeMultiplier(
    wordText: String,
    lineIndex: Int,
    wordIndex: Int,
    lineWords: List<String> = emptyList()
): Float {
    val clean = wordText.trim { !it.isLetterOrDigit() }
    val lower = clean.lowercase()
    val letters = clean.length

    val tierIdx = if (lineWords.isNotEmpty()) {
        val heroIndex = pickLineHeroWordIndex(lineWords, lineIndex)
        when {
            wordIndex == heroIndex -> 0
            letters <= 2 && lower in COMMON_CONNECTOR_WORDS -> {
                val roll = abs(stableWordHash(lower, lineIndex, wordIndex)) % 4
                if (roll == 0) 3 else 4
            }
            letters <= 2 -> 3
            else -> {
                val h = abs(stableWordHash(lower, lineIndex, wordIndex))
                val secondaryBoost = wordIndex == lineWords.lastIndex && lineWords.size >= 4 && h % 2 == 0
                when {
                    secondaryBoost -> 1
                    letters <= 4 -> if (h % 3 == 0) 1 else if (h % 3 == 1) 2 else 3
                    letters <= 6 -> if (h % 3 == 0) 1 else 2
                    else -> if (h % 2 == 0) 2 else 3
                }
            }
        }
    } else {
        when {
            letters <= 2 && lower in COMMON_CONNECTOR_WORDS -> 4
            letters <= 2 -> 3
            letters in 3..4 -> if (abs(stableWordHash(lower, lineIndex, wordIndex)) % 3 == 0) 0 else 2
            letters <= 6 -> if (abs(stableWordHash(lower, lineIndex, wordIndex)) % 3 == 0) 1 else 2
            else -> 3
        }
    }
    return KARAOKE_WORD_SIZE_TIERS[tierIdx.coerceIn(0, KARAOKE_WORD_SIZE_TIERS.lastIndex)]
}

internal fun pickLineHeroWordIndex(words: List<String>, lineIndex: Int): Int {
    if (words.size <= 1) return 0
    val contentIndices = words.indices.filter { idx ->
        val clean = words[idx].trim { !it.isLetterOrDigit() }.lowercase()
        clean.length >= 3 && clean !in COMMON_CONNECTOR_WORDS
    }
    val pool = if (contentIndices.isNotEmpty()) contentIndices else words.indices.toList()
    // Deterministically vary which content word becomes the oversized hero word on each line
    val seed = abs(stableWordHash(words.joinToString("|"), lineIndex, pool.size))
    return pool[seed % pool.size]
}

private fun stableWordHash(word: String, lineIndex: Int, wordIndex: Int): Int {
    var h = word.hashCode()
    h = 31 * h + lineIndex * 19
    h = 31 * h + wordIndex * 41
    return h xor (h ushr 15)
}

/**
 * Kept for API compatibility; Rise & Glow anchors lyrics cleanly at the bottom-left
 * baseline without random vertical line jumping.
 */
@Suppress("UNUSED_PARAMETER")
fun karaokeLineVerticalOffsetFraction(
    lineText: String,
    lineIndex: Int,
    previousLineText: String? = null
): Float = 0f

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
    val fallbackDur = (tokens.size * 380L).coerceIn(1800L, 4600L)
    val rawEnd = nextLineTimestampMs?.takeIf { it > startMs + 500L } ?: (startMs + fallbackDur)
    val gapMs = rawEnd - startMs
    // Cap synthetic line durations so mid-song instrumental breaks finish singing cleanly
    // and transition into the 3 breathing dots just like the video reference (00:28 -> 00:34).
    val naturalSpanCap = (tokens.size * 560L + 650L).coerceIn(2200L, 4600L)
    val activeSpanMs = if (gapMs > naturalSpanCap + 2000L) {
        naturalSpanCap
    } else {
        (gapMs * 0.88f).toLong().coerceAtLeast(tokens.size * 180L)
    }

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
 * Represents whether playback is currently inside an instrumental intro or mid-song break
 * where the 3 breathing dots should appear.
 */
data class InstrumentalBreakState(
    val showDots: Boolean = false,
    val dotsAlpha: Float = 0f,
    val exitingLineProgress: Float = 0f,
    val isInExitWindow: Boolean = false
)

fun computeInstrumentalBreakState(
    lines: List<LyricLine>,
    activeIdx: Int,
    effectivePosMs: Long
): InstrumentalBreakState {
    if (lines.isEmpty()) return InstrumentalBreakState()

    val firstLineTs = lines.first().timestampMs
    if (firstLineTs >= INTRO_DOTS_MIN_LEAD_MS && effectivePosMs < firstLineTs - INTRO_DOTS_EXIT_LEAD_MS) {
        val remainingMs = (firstLineTs - INTRO_DOTS_EXIT_LEAD_MS) - effectivePosMs
        val fadeOut = (remainingMs / 500f).coerceIn(0f, 1f)
        val fadeIn = ((effectivePosMs.coerceAtLeast(0L)) / 360f).coerceIn(0f, 1f)
        return InstrumentalBreakState(
            showDots = true,
            dotsAlpha = minOf(fadeIn, fadeOut)
        )
    }

    val currentLine = lines.getOrNull(activeIdx) ?: return InstrumentalBreakState()
    val nextLine = lines.getOrNull(activeIdx + 1) ?: return InstrumentalBreakState()
    val words = resolveKaraokeWords(currentLine, nextLine.timestampMs)
    val lastWordEndMs = words.lastOrNull()?.endMs ?: return InstrumentalBreakState()
    val gapMs = nextLine.timestampMs - lastWordEndMs
    if (gapMs < INTERLUDE_MIN_GAP_MS) return InstrumentalBreakState()

    val exitStartMs = lastWordEndMs + INTERLUDE_POST_LINE_HOLD_MS
    val exitEndMs = exitStartMs + LINE_EXIT_DURATION_MS
    val dotsEndMs = nextLine.timestampMs - INTERLUDE_DOTS_EXIT_LEAD_MS

    if (effectivePosMs < exitStartMs || effectivePosMs >= dotsEndMs) {
        return InstrumentalBreakState()
    }
    if (effectivePosMs < exitEndMs) {
        val exitP = ((effectivePosMs - exitStartMs).toFloat() / LINE_EXIT_DURATION_MS.toFloat()).coerceIn(0f, 1f)
        // Crossfade dots gently in during the second half of the line's blur-dissolve exit
        val dotsIn = ((exitP - 0.58f) / 0.42f).coerceIn(0f, 1f)
        return InstrumentalBreakState(
            showDots = dotsIn > 0.01f,
            dotsAlpha = INTERLUDE_DOT_EASE.transform(dotsIn),
            exitingLineProgress = exitP,
            isInExitWindow = true
        )
    }
    val remainingToDotsEnd = dotsEndMs - effectivePosMs
    val fadeOut = (remainingToDotsEnd / 420f).coerceIn(0f, 1f)
    return InstrumentalBreakState(
        showDots = true,
        dotsAlpha = fadeOut
    )
}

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

/**
 * Renders a single line of lyrics in the Rise & Glow style:
 * - Dramatic 5-tier editorial word sizing on a shared tight baseline
 * - Feathered left-to-right pure luminous glow sweep with persistent spoken glow
 * - Optical Gaussian blur focus-rack rise entrance and rise + zoom + blur dissolve exit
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
    val isPosterLine = baseFontSize.value >= 24f

    val enterBlurPx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 15.dp else 7.dp).toPx() }
    }
    val exitBlurPx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 17.dp else 8.dp).toPx() }
    }
    val enterRisePx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 28.dp else 13.dp).toPx() }
    }
    val exitRisePx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 34.dp else 14.dp).toPx() }
    }
    val exitZoomDelta = if (isPosterLine) 0.13f else 0.08f

    val lineTransitionModifier = Modifier.graphicsLayer {
        clip = false
        when {
            !reduceAnimation && exitProgressProvider != null -> {
                // Outgoing line rises cleanly upward, gently blooms outward, blurs heavily, and dissolves
                val raw = exitProgressProvider().coerceIn(0f, 1f)
                val eased = RISE_EXIT_EASE.transform(raw)
                val s = 1f + exitZoomDelta * eased
                translationY = -exitRisePx * eased
                scaleX = s
                scaleY = s
                alpha = (1f - raw).pow(1.25f).coerceIn(0f, 1f)
                renderEffect = getCachedBlurEffect(exitBlurPx * eased.pow(0.85f))
            }
            !reduceAnimation && enterProgressProvider != null -> {
                // Incoming line rises smoothly up from below, snaps into crisp focus slightly ahead
                // of the outgoing blur-dissolve tail, and lights up cleanly (matches frame 00:12).
                val raw = (enterProgressProvider() / 0.72f).coerceIn(0f, 1f)
                val eased = RISE_ENTER_EASE.transform(raw)
                val inv = 1f - eased
                val s = 0.945f + 0.055f * eased
                translationY = enterRisePx * inv
                scaleX = s
                scaleY = s
                alpha = eased.pow(0.80f).coerceIn(0f, 1f)
                renderEffect = getCachedBlurEffect(enterBlurPx * inv.pow(1.1f))
            }
            else -> {
                translationY = 0f
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
                renderEffect = null
            }
        }
    }

    // Offscreen layers created by alpha < 1f or RenderEffect clip strictly to the composable's
    // own layout bounds. Expand the graphicsLayer box outward (and pull it back in .layout)
    // so heavy blur halos, rising words, and zoom bloom fade smoothly with zero edge clipping.
    val verticalBleedDp = if (isPosterLine) 92.dp else 44.dp
    val horizontalBleedDp = if (isPosterLine) 56.dp else 28.dp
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
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
        }
        return
    }

    val wordTextList = remember(words) { words.map { it.text } }
    val effectiveSpacing = if (isPosterLine && horizontalSpacing == 5.dp) 8.dp else horizontalSpacing
    val wordVerticalGap = if (isPosterLine) 0.dp else 1.dp

    val liftPx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 3.4.dp else 1.8.dp).toPx() }
    }
    val wordEnterRisePx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 12.dp else 6.dp).toPx() }
    }

    val activeGlowShadow = remember(activeWordColor, isPosterLine) {
        Shadow(
            color = activeWordColor.copy(alpha = 0.62f),
            offset = Offset.Zero,
            blurRadius = if (isPosterLine) 30f else 18f
        )
    }
    val spokenGlowShadow = remember(spokenColor, isPosterLine) {
        Shadow(
            color = spokenColor.copy(alpha = 0.36f),
            offset = Offset.Zero,
            blurRadius = if (isPosterLine) 18f else 10f
        )
    }

    val heroIndex = remember(wordTextList, lineIndex) {
        pickLineHeroWordIndex(wordTextList, lineIndex)
    }

    FlowRow(
        modifier = modifier.then(unclippedTransitionModifier),
        horizontalArrangement = Arrangement.spacedBy(effectiveSpacing),
        verticalArrangement = Arrangement.spacedBy(wordVerticalGap)
    ) {
        val totalWords = words.size
        words.forEachIndexed { wordIdx, word ->
            val mult = remember(word.text, lineIndex, wordIdx, wordTextList) {
                karaokeWordSizeMultiplier(word.text, lineIndex, wordIdx, wordTextList)
            }
            val isHeroWord = wordIdx == heroIndex
            val staticWordSize = remember(baseFontSize, mult) {
                (baseFontSize.value * mult).sp
            }
            val staticWeight = remember(mult) {
                when {
                    mult >= 1.40f -> FontWeight.ExtraBold
                    mult >= 1.15f -> FontWeight.Bold
                    mult >= 0.95f -> FontWeight.SemiBold
                    else -> FontWeight.Medium
                }
            }
            val staticTracking = remember(mult) {
                when {
                    mult >= 1.40f -> (-1.0).sp
                    mult >= 1.15f -> (-0.5).sp
                    else -> (-0.25).sp
                }
            }
            val progress = computeWordSweepProgress(word, effectivePosMs)

            RiseGlowWord(
                text = word.text,
                fontSize = staticWordSize,
                fontWeight = staticWeight,
                letterSpacing = staticTracking,
                progress = progress,
                wordIndex = wordIdx,
                wordCount = totalWords,
                isHeroWord = isHeroWord,
                spokenColor = spokenColor,
                activeWordColor = activeWordColor,
                upcomingColor = upcomingColor,
                activeShadow = activeGlowShadow,
                spokenShadow = spokenGlowShadow,
                liftPx = liftPx,
                wordEnterRisePx = wordEnterRisePx,
                reduceAnimation = reduceAnimation,
                enterProgressProvider = enterProgressProvider,
                exitProgressProvider = exitProgressProvider,
                modifier = Modifier.alignByBaseline()
            )
        }
    }
}

@Composable
private fun RiseGlowWord(
    text: String,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    letterSpacing: TextUnit,
    progress: Float,
    wordIndex: Int,
    wordCount: Int,
    isHeroWord: Boolean,
    spokenColor: Color,
    activeWordColor: Color,
    upcomingColor: Color,
    activeShadow: Shadow,
    spokenShadow: Shadow,
    liftPx: Float,
    wordEnterRisePx: Float,
    reduceAnimation: Boolean,
    enterProgressProvider: (() -> Float)?,
    exitProgressProvider: (() -> Float)?,
    modifier: Modifier = Modifier
) {
    val p = progress.coerceIn(0f, 1f)
    val arcPulse = if (p > 0.001f && p < 0.999f && !reduceAnimation) {
        sin(p.pow(0.84f) * PI).toFloat()
    } else {
        0f
    }
    val settleMix = if (!reduceAnimation) p.pow(0.88f) else 0f
    val tightLineHeight = remember(fontSize) { (fontSize.value * 1.00f).sp }

    val upcomingStyle = remember(fontSize, fontWeight, letterSpacing, tightLineHeight, upcomingColor) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            letterSpacing = letterSpacing,
            lineHeight = tightLineHeight,
            color = upcomingColor
        )
    }
    val spokenStyle = remember(fontSize, fontWeight, letterSpacing, tightLineHeight, spokenColor, spokenShadow) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            letterSpacing = letterSpacing,
            lineHeight = tightLineHeight,
            color = spokenColor,
            shadow = spokenShadow
        )
    }
    val activeStyle = remember(fontSize, fontWeight, letterSpacing, tightLineHeight, activeWordColor, activeShadow) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = fontWeight,
            letterSpacing = letterSpacing,
            lineHeight = tightLineHeight,
            color = activeWordColor,
            shadow = activeShadow
        )
    }

    Box(
        modifier = modifier.graphicsLayer {
            // Anchor growth near the shared baseline so the hero word blooms upward & rightward cleanly
            transformOrigin = TransformOrigin(if (wordIndex == 0) 0.06f else 0.45f, 0.84f)
            var s = 1f + (if (isHeroWord) 0.060f else 0.015f) * settleMix
            var ty = 0f

            if (!reduceAnimation && arcPulse > 0f) {
                s += (if (isHeroWord) 0.185f else 0.072f) * arcPulse
                ty -= (if (isHeroWord) liftPx * 1.45f else liftPx) * arcPulse
            }

            // Gentle staggered vertical wave rise during line entrance
            if (!reduceAnimation && enterProgressProvider != null && exitProgressProvider == null) {
                val wp = staggeredWordProgress(
                    globalProgress = enterProgressProvider(),
                    wordIndex = wordIndex,
                    wordCount = wordCount,
                    window = 0.70f,
                    easing = RISE_ENTER_EASE
                )
                ty += wordEnterRisePx * (1f - wp)
            }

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
                // Base unlit word softly visible ahead of the luminous sweep front
                Text(
                    text = text,
                    style = upcomingStyle,
                    maxLines = 1,
                    softWrap = false
                )
                // Feathered left-to-right pure white luminous glow sweep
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
                            val feather = (w * 0.52f).coerceIn(20f, 76f)
                            val edge = p * (w + feather)
                            val solidStop = ((edge - feather) / w).coerceIn(0f, 0.97f)
                            val midHighStop = ((edge - feather * 0.62f) / w).coerceIn(solidStop + 0.005f, 0.98f)
                            val midLowStop = ((edge - feather * 0.28f) / w).coerceIn(midHighStop + 0.005f, 0.99f)
                            val fadeStop = (edge / w).coerceIn(midLowStop + 0.005f, 1f)
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0.0f to Color.Black,
                                    solidStop to Color.Black,
                                    midHighStop to Color.Black.copy(alpha = 0.78f),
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
 * Three softly breathing white circular dots shown during instrumental intros and
 * mid-song instrumental breaks, driven strictly by [effectivePosMs] so motion pauses
 * cleanly whenever playback pauses.
 */
@Composable
private fun InstrumentalBreathingDots(
    effectivePosMs: Long,
    dotColor: Color,
    baseFontSize: TextUnit,
    reduceAnimation: Boolean,
    dotsAlpha: Float,
    modifier: Modifier = Modifier
) {
    val dotDiameter = remember(baseFontSize) {
        (baseFontSize.value * 0.34f).coerceIn(7f, 14f).dp
    }
    val dotSpacing = remember(baseFontSize) {
        (baseFontSize.value * 0.22f).coerceIn(5f, 10f).dp
    }
    val density = LocalDensity.current
    val bobPx = remember(density, dotDiameter) {
        with(density) { (dotDiameter.value * 0.22f).dp.toPx() }
    }
    val blurPx = remember(density) { with(density) { 8.dp.toPx() } }
    val risePx = remember(density) { with(density) { 10.dp.toPx() } }
    val phaseRad = (effectivePosMs / 1000f) * 2.4f

    Row(
        modifier = modifier.graphicsLayer {
            val a = dotsAlpha.coerceIn(0f, 1f)
            alpha = a
            translationY = risePx * (1f - a)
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
                            val wave = (sin(phaseRad - idx * 0.95f) + 1f) * 0.5f
                            val s = 0.84f + 0.28f * wave
                            scaleX = s
                            scaleY = s
                            translationY = -bobPx * wave
                            alpha = 0.30f + 0.70f * wave
                        }
                    }
                    .background(dotColor, CircleShape)
            )
        }
    }
}

/**
 * Displays synced Now Playing lyrics in the exact "Rise & Glow" style:
 * - Grounded bottom-left alignment with dramatic 5-tier editorial word sizing
 * - Overlapping rise + zoom + Gaussian blur dissolve exit and rise + focus entrance
 * - Feathered left-to-right pure white luminous glow sweep with persistent spoken glow
 * - Three breathing white dots during both instrumental intros and mid-song breaks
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

    val activeIdx = remember(lines, effectivePosMs) {
        lines.indexOfLast { it.timestampMs <= effectivePosMs }.coerceAtLeast(0)
    }
    val breakState = remember(lines, activeIdx, effectivePosMs) {
        computeInstrumentalBreakState(lines, activeIdx, effectivePosMs)
    }
    val isPureIntroOrInterludeDots = breakState.showDots && !breakState.isInExitWindow
    val hideCurrentDuringInterlude = breakState.isInExitWindow || isPureIntroOrInterludeDots

    var displayedIdx by remember(lines) { mutableIntStateOf(activeIdx) }
    var outgoingLine by remember(lines) { mutableStateOf<Pair<Int, LyricLine>?>(null) }
    var wasInBreak by remember(lines) { mutableStateOf(hideCurrentDuringInterlude) }
    val slideAnim = remember { Animatable(1f) }
    val density = LocalDensity.current

    val isPosterScale = baseFontSize.value >= 24f
    val floatAmpPx = remember(density, isPosterScale) {
        if (isPosterScale) with(density) { 1.4.dp.toPx() } else 0f
    }

    LaunchedEffect(activeIdx, lines, hideCurrentDuringInterlude) {
        if (hideCurrentDuringInterlude) {
            // Track break state so the very next lyric line enters with a fresh rise+focus animation
            outgoingLine = null
            wasInBreak = true
            displayedIdx = activeIdx
            slideAnim.snapTo(0f)
            return@LaunchedEffect
        }
        val enteringFromBreak = wasInBreak
        wasInBreak = false
        if (enteringFromBreak && !reduceAnimation) {
            outgoingLine = null
            displayedIdx = activeIdx
            slideAnim.snapTo(0f)
            slideAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = LINE_ENTER_DURATION_MS, easing = LinearEasing)
            )
            return@LaunchedEffect
        }
        if (activeIdx == displayedIdx) return@LaunchedEffect
        val isForwardStep = activeIdx == displayedIdx + 1
        if (isForwardStep && !reduceAnimation && displayedIdx in lines.indices) {
            outgoingLine = displayedIdx to lines[displayedIdx]
            displayedIdx = activeIdx
            slideAnim.snapTo(0f)
            slideAnim.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = LINE_EXIT_DURATION_MS.toInt(),
                    easing = LinearEasing
                )
            )
            outgoingLine = null
        } else {
            outgoingLine = null
            displayedIdx = activeIdx
            slideAnim.snapTo(if (reduceAnimation) 1f else 0f)
            if (!reduceAnimation) {
                slideAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 480, easing = LinearEasing)
                )
            }
        }
    }

    val currentLine = lines.getOrNull(displayedIdx)
    val nextLine = lines.getOrNull(displayedIdx + 1)
    val currentNextTs = nextLine?.timestampMs
    val outPair = outgoingLine
    val transitionProvider: () -> Float = remember(slideAnim) { { slideAnim.value } }
    val showEnterTransition = !reduceAnimation && !hideCurrentDuringInterlude && (outPair != null || slideAnim.value < 0.999f)

    // Keep luminous glow pure white/text-tinted like the video reference (no muddy tint shift)
    val glowTextColor = textColor
    val upcomingGlowColor = textColor.copy(alpha = 0.34f)
    val subtleFloatY = if (!reduceAnimation && floatAmpPx > 0f) {
        sin((effectivePosMs / 1000f) * 1.15f) * floatAmpPx
    } else {
        0f
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpenFullLyrics() }
            .padding(vertical = 2.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        // Outgoing line during a normal forward transition: overlaps simultaneously, rises up, zooms, blurs, dissolves
        if (!hideCurrentDuringInterlude && outPair != null) {
            val (outIdx, outLine) = outPair
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = subtleFloatY }
            ) {
                KaraokeSweepLine(
                    line = outLine,
                    lineIndex = outIdx,
                    nextLineTimestampMs = currentLine?.timestampMs,
                    effectivePosMs = Long.MAX_VALUE / 2,
                    baseFontSize = baseFontSize,
                    spokenColor = glowTextColor,
                    activeWordColor = glowTextColor,
                    upcomingColor = upcomingGlowColor,
                    reduceAnimation = reduceAnimation,
                    exitProgressProvider = transitionProvider
                )
            }
        }

        // Line dissolving out at the start of a mid-song instrumental break (e.g., 00:29 in video)
        if (breakState.isInExitWindow && currentLine != null) {
            val exitProvider: () -> Float = { breakState.exitingLineProgress }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = subtleFloatY }
            ) {
                KaraokeSweepLine(
                    line = currentLine,
                    lineIndex = activeIdx,
                    nextLineTimestampMs = lines.getOrNull(activeIdx + 1)?.timestampMs,
                    effectivePosMs = Long.MAX_VALUE / 2,
                    baseFontSize = baseFontSize,
                    spokenColor = glowTextColor,
                    activeWordColor = glowTextColor,
                    upcomingColor = upcomingGlowColor,
                    reduceAnimation = reduceAnimation,
                    exitProgressProvider = exitProvider
                )
            }
        }

        // Active glowing phrase anchored cleanly at bottom-left
        if (!hideCurrentDuringInterlude && currentLine != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { translationY = subtleFloatY }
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
                    spokenColor = glowTextColor,
                    activeWordColor = glowTextColor,
                    upcomingColor = upcomingGlowColor,
                    reduceAnimation = reduceAnimation,
                    enterProgressProvider = if (showEnterTransition) transitionProvider else null
                )
            }
        }

        // Three breathing white dots for instrumental intros & mid-song interludes
        if (breakState.showDots) {
            InstrumentalBreathingDots(
                effectivePosMs = effectivePosMs,
                dotColor = glowTextColor,
                baseFontSize = baseFontSize,
                reduceAnimation = reduceAnimation,
                dotsAlpha = breakState.dotsAlpha,
                modifier = Modifier
                    .padding(vertical = 8.dp)
                    .graphicsLayer { translationY = subtleFloatY }
            )
        }
    }
}
