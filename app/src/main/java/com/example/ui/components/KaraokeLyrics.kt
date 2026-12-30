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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.LyricLine
import com.example.data.model.LyricWord
import com.example.data.model.LyricsAnimationStyle
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private val WHITESPACE_REGEX = Regex("\\s+")
private val RISE_ENTER_EASE = CubicBezierEasing(0.16f, 1.0f, 0.28f, 1.0f)
private val RISE_EXIT_EASE = CubicBezierEasing(0.32f, 0.0f, 0.22f, 1.0f)
private val SPRING_OVERSHOOT_EASE = CubicBezierEasing(0.30f, 1.48f, 0.54f, 1.0f)
private val SPRING_EXIT_EASE = CubicBezierEasing(0.42f, 0.0f, 0.78f, 0.20f)
private val INTERLUDE_DOT_EASE = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)

private const val LINE_ENTER_DURATION_MS = 280
private const val LINE_EXIT_DURATION_MS = 320L
private const val INTERLUDE_MIN_GAP_MS = 3400L
private const val INTERLUDE_POST_LINE_HOLD_MS = 120L
private const val INTERLUDE_DOTS_EXIT_LEAD_MS = 320L
private const val INTRO_DOTS_MIN_LEAD_MS = 1500L
private const val INTRO_DOTS_EXIT_LEAD_MS = 300L

/**
 * Smoothly interpolates [basePositionMs] at display frame rate while [isPlaying] is true
 * using monotonic frame time so word-by-word sweeps track the vocal rhythm without polling stutter.
 * Snaps immediately on seeks/jumps and runs zero frame loop when paused.
 */
@Composable
fun rememberSmoothLyricsPositionMs(
    basePositionMs: Long,
    isPlaying: Boolean,
    reduceAnimation: Boolean = false
): Long {
    var displayPosMs by remember { mutableLongStateOf(basePositionMs.coerceAtLeast(0L)) }
    val latestBasePosMs by rememberUpdatedState(basePositionMs.coerceAtLeast(0L))
    var anchorPosMs by remember { mutableLongStateOf(basePositionMs.coerceAtLeast(0L)) }
    var anchorFrameNs by remember { mutableLongStateOf(0L) }

    LaunchedEffect(basePositionMs) {
        val safeBase = basePositionMs.coerceAtLeast(0L)
        if (!isPlaying || reduceAnimation) {
            displayPosMs = safeBase
            anchorPosMs = safeBase
            anchorFrameNs = 0L
        } else {
            val drift = abs(safeBase - displayPosMs)
            // Snap immediately on seeks/skips; re-anchor smoothly on small clock jitter
            if (drift > 180L || anchorFrameNs == 0L) {
                displayPosMs = safeBase
                anchorPosMs = safeBase
                anchorFrameNs = 0L
            } else {
                // Blend anchor toward the player clock to stay drift-free with zero backwards jump
                anchorPosMs = maxOf(displayPosMs - 16L, safeBase)
                anchorFrameNs = 0L
            }
        }
    }

    LaunchedEffect(isPlaying, reduceAnimation) {
        if (!isPlaying || reduceAnimation) {
            displayPosMs = latestBasePosMs
            anchorFrameNs = 0L
            return@LaunchedEffect
        }
        while (true) {
            withFrameNanos { ns ->
                if (anchorFrameNs == 0L) {
                    anchorFrameNs = ns
                    anchorPosMs = latestBasePosMs
                    if (abs(anchorPosMs - displayPosMs) > 180L) {
                        displayPosMs = anchorPosMs
                    }
                } else {
                    val elapsedMs = ((ns - anchorFrameNs) / 1_000_000L).coerceIn(0L, 1200L)
                    val extrapolated = anchorPosMs + elapsedMs
                    val clamped = extrapolated.coerceAtMost(latestBasePosMs + 160L)
                    if (clamped >= displayPosMs || abs(clamped - displayPosMs) > 180L) {
                        displayPosMs = clamped
                    }
                }
            }
        }
    }

    return if (!isPlaying || reduceAnimation) basePositionMs.coerceAtLeast(0L) else displayPosMs
}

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
 * Legacy constant kept for API compatibility.
 */
val KARAOKE_WORD_SIZE_TIERS = floatArrayOf(1.36f, 1.00f, 1.00f, 1.00f, 1.00f)

private val COMMON_CONNECTOR_WORDS = setOf(
    "sa", "ng", "na", "ni", "si", "ay", "ko", "mo", "ka", "pa", "ba", "at", "o",
    "a", "an", "the", "of", "to", "in", "on", "at", "by", "for", "and", "or", "is", "it", "be", "as", "so"
)

/**
 * Returns normal uniform size (1.0f) for regular lyrics, and boosts only the single
 * hero word per line when [isPosterHeroMode] is enabled in the Poster layout.
 */
fun karaokeWordSizeMultiplier(
    wordText: String,
    lineIndex: Int,
    wordIndex: Int,
    lineWords: List<String> = emptyList(),
    isPosterHeroMode: Boolean = false
): Float {
    if (!isPosterHeroMode || lineWords.isEmpty()) return 1.0f
    val heroIndex = pickLineHeroWordIndex(lineWords, lineIndex)
    return if (wordIndex == heroIndex) 1.36f else 1.0f
}

internal fun pickLineHeroWordIndex(words: List<String>, lineIndex: Int): Int {
    if (words.size <= 1) return 0
    val contentIndices = words.indices.filter { idx ->
        val clean = words[idx].trim { !it.isLetterOrDigit() }.lowercase()
        clean.length >= 3 && clean !in COMMON_CONNECTOR_WORDS
    }
    val pool = if (contentIndices.isNotEmpty()) contentIndices else words.indices.toList()
    // Deterministically vary which content word becomes the single bigger hero word on each line
    val seed = abs(stableWordHash(words.joinToString("|"), lineIndex, pool.size))
    return pool[seed % pool.size]
}

private fun stableWordHash(word: String, lineIndex: Int, wordIndex: Int): Int {
    var h = word.hashCode()
    h = 31 * h + lineIndex * 19
    h = 31 * h + wordIndex * 41
    return h xor (h ushr 15)
}

@Suppress("UNUSED_PARAMETER")
fun karaokeLineVerticalOffsetFraction(
    lineText: String,
    lineIndex: Int,
    previousLineText: String? = null
): Float = 0f

private val PICKUP_CONNECTOR_WORDS = setOf(
    "a", "an", "the", "in", "on", "at", "to", "of", "for", "and", "or",
    "but", "is", "am", "are", "was", "were", "it", "my", "you", "i", "we", "me", "so",
    "sa", "ng", "na", "ni", "si", "ay", "ko", "mo", "ka", "pa", "ba", "o"
)

private fun estimateWordSyllables(word: String): Int {
    var count = 0
    var inVowelCluster = false
    for (ch in word) {
        val code = ch.code
        val isNonLatinSyllable =
            code in 0xAC00..0xD7A3 ||
                code in 0x3041..0x30FF ||
                code in 0x4E00..0x9FFF
        if (isNonLatinSyllable) {
            count++
            inVowelCluster = false
        } else {
            val lower = ch.lowercaseChar()
            val isVowel = lower == 'a' || lower == 'e' || lower == 'i' || lower == 'o' || lower == 'u' || lower == 'y'
            if (isVowel && !inVowelCluster) {
                count++
                inVowelCluster = true
            } else if (!isVowel) {
                inVowelCluster = false
            }
        }
    }
    return count.coerceAtLeast(1)
}

/**
 * Resolves word-level timing spans for [line].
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
    val fallbackDur = (tokens.size * 340L).coerceIn(1400L, 4200L)
    val rawEnd = nextLineTimestampMs?.takeIf { it > startMs + 160L } ?: (startMs + fallbackDur)
    val gapMs = (rawEnd - startMs).coerceAtLeast(tokens.size * 60L)
    val naturalSpanCap = (tokens.size * 520L + 500L).coerceIn(1800L, 4400L)
    val safeMaxSpan = (gapMs - 40L).coerceAtLeast(tokens.size * 50L).coerceAtMost(gapMs)
    val activeSpanMs = if (gapMs > naturalSpanCap + 1800L) {
        naturalSpanCap.coerceAtMost(safeMaxSpan)
    } else {
        (gapMs * 0.92f).toLong().coerceIn(tokens.size * 55L, safeMaxSpan)
    }

    val weights = tokens.mapIndexed { idx, tok ->
        val clean = tok.lowercase().trim(',', '.', '!', '?', ';', ':', '—', '-', '"', '\'')
        val syllables = estimateWordSyllables(clean).coerceAtLeast(1).toFloat()
        val pickupFactor = if (clean in PICKUP_CONNECTOR_WORDS) 0.68f else 1.0f
        val pauseBonus = when {
            tok.endsWith('.') || tok.endsWith('!') || tok.endsWith('?') || tok.endsWith('…') -> 1.0f
            tok.endsWith(',') || tok.endsWith(';') || tok.endsWith(':') || tok.endsWith('—') -> 0.55f
            idx == tokens.lastIndex -> 0.25f
            else -> 0f
        }
        (syllables * pickupFactor) + pauseBonus
    }
    val totalWeight = weights.sum().coerceAtLeast(1f)
    val endBoundMs = startMs + activeSpanMs

    var cursor = startMs.toFloat()
    var prevEndMs = startMs
    return tokens.mapIndexed { idx, tok ->
        val wMs = (weights[idx] / totalWeight) * activeSpanMs.toFloat()
        val wStart = if (idx == 0) startMs else prevEndMs
        cursor += wMs
        val wEnd = if (idx == tokens.lastIndex) {
            endBoundMs.coerceAtLeast(wStart + 50L)
        } else {
            cursor.toLong().coerceIn(wStart + 50L, endBoundMs)
        }
        prevEndMs = wEnd
        LyricWord(text = tok, startMs = wStart, endMs = wEnd)
    }
}

fun computeWordSweepProgress(word: LyricWord, effectivePosMs: Long): Float {
    val dur = (word.endMs - word.startMs).coerceAtLeast(1L)
    return ((effectivePosMs - word.startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
}

/**
 * Returns 0..1 indicating how strongly a Poster hero word should expand in layout:
 * 0f before highlight, smoothly ramps up to 1f as the word highlights, holds while active,
 * and smoothly settles back to 0f shortly after the word finishes.
 */
fun computeHeroHighlightFactor(
    word: LyricWord,
    effectivePosMs: Long,
    reduceAnimation: Boolean = false
): Float {
    if (effectivePosMs < word.startMs) return 0f
    if (reduceAnimation) {
        return if (effectivePosMs <= word.endMs) 1f else 0f
    }
    val dur = (word.endMs - word.startMs).coerceAtLeast(1L)
    if (effectivePosMs <= word.endMs) {
        val p = ((effectivePosMs - word.startMs).toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        val rampIn = (p / 0.22f).coerceIn(0f, 1f)
        return RISE_ENTER_EASE.transform(rampIn)
    }
    val settleMs = 260f
    val elapsedAfter = (effectivePosMs - word.endMs).toFloat()
    if (elapsedAfter >= settleMs) return 0f
    val outP = (elapsedAfter / settleMs).coerceIn(0f, 1f)
    return (1f - RISE_EXIT_EASE.transform(outP)).coerceIn(0f, 1f)
}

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
 * Renders a single line of synced lyrics with distinct typography, sweep, and motion
 * tailored to [animationStyle]:
 * - [LyricsAnimationStyle.KARAOKE_GLOW]: Normal uniform size (one hero word in Poster),
 *   luminous feathered sweep + Gaussian blur focus-rack rise entrance & dissolve exit.
 * - [LyricsAnimationStyle.SPRING_SLIDE]: Bouncy horizontal spring slide, solid accent color
 *   sweep, and lively active-word spring hop (no blur or glow).
 * - [LyricsAnimationStyle.TYPEWRITER_FADE]: Editorial serif typography, italic active reveal,
 *   ghosted-to-opaque typewriter fade per word, gentle opacity crossfade (no bounce/blur).
 * - [LyricsAnimationStyle.MINIMAL_FOCUS]: Ultra-clean calm contrast focus with crisp fade
 *   transitions and zero glow, sweep gradient, blur, or motion noise.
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
    animationStyle: LyricsAnimationStyle = LyricsAnimationStyle.KARAOKE_GLOW,
    isPosterHeroMode: Boolean = false,
    singleLineMode: Boolean = false,
    enterProgressProvider: (() -> Float)? = null,
    exitProgressProvider: (() -> Float)? = null,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val isPosterLine = isPosterHeroMode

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
    val springSlidePx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 38.dp else 22.dp).toPx() }
    }
    val exitZoomDelta = if (isPosterLine) 0.04f else 0.03f

    // Grounded line transitions: zero vertical floating or rising drift across all styles
    val lineTransitionModifier = Modifier.graphicsLayer {
        clip = false
        when {
            !reduceAnimation && exitProgressProvider != null -> {
                val raw = exitProgressProvider().coerceIn(0f, 1f)
                when (animationStyle) {
                    LyricsAnimationStyle.KARAOKE_GLOW -> {
                        val eased = RISE_EXIT_EASE.transform(raw)
                        val s = 1f + exitZoomDelta * eased
                        translationY = 0f
                        translationX = 0f
                        scaleX = s
                        scaleY = s
                        alpha = (1f - raw).pow(1.25f).coerceIn(0f, 1f)
                        renderEffect = getCachedBlurEffect(exitBlurPx * 0.75f * eased.pow(0.85f))
                    }
                    LyricsAnimationStyle.SPRING_SLIDE -> {
                        val eased = SPRING_EXIT_EASE.transform(raw)
                        translationX = -springSlidePx * eased
                        translationY = 0f
                        scaleX = 1f - 0.03f * eased
                        scaleY = 1f - 0.03f * eased
                        alpha = (1f - raw * 1.35f).coerceIn(0f, 1f)
                        renderEffect = null
                    }
                    LyricsAnimationStyle.TYPEWRITER_FADE -> {
                        translationX = 0f
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        alpha = (1f - raw * 1.35f).coerceIn(0f, 1f)
                        renderEffect = null
                    }
                    LyricsAnimationStyle.MINIMAL_FOCUS -> {
                        translationX = 0f
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        alpha = (1f - raw * 1.6f).coerceIn(0f, 1f)
                        renderEffect = null
                    }
                }
            }
            !reduceAnimation && enterProgressProvider != null -> {
                val rawBase = enterProgressProvider().coerceIn(0f, 1f)
                when (animationStyle) {
                    LyricsAnimationStyle.KARAOKE_GLOW -> {
                        val raw = (rawBase / 0.78f).coerceIn(0f, 1f)
                        val eased = RISE_ENTER_EASE.transform(raw)
                        val inv = 1f - eased
                        val s = 0.97f + 0.03f * eased
                        translationY = 0f
                        translationX = 0f
                        scaleX = s
                        scaleY = s
                        alpha = eased.pow(0.80f).coerceIn(0f, 1f)
                        renderEffect = getCachedBlurEffect(enterBlurPx * 0.75f * inv.pow(1.1f))
                    }
                    LyricsAnimationStyle.SPRING_SLIDE -> {
                        val eased = SPRING_OVERSHOOT_EASE.transform((rawBase / 0.85f).coerceIn(0f, 1f))
                        val inv = 1f - eased
                        translationX = springSlidePx * inv
                        translationY = 0f
                        scaleX = (0.96f + 0.04f * eased).coerceIn(0.92f, 1.04f)
                        scaleY = (0.96f + 0.04f * eased).coerceIn(0.92f, 1.04f)
                        alpha = (rawBase / 0.45f).coerceIn(0f, 1f)
                        renderEffect = null
                    }
                    LyricsAnimationStyle.TYPEWRITER_FADE -> {
                        val eased = RISE_ENTER_EASE.transform(rawBase)
                        translationX = 0f
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        alpha = eased.coerceIn(0f, 1f)
                        renderEffect = null
                    }
                    LyricsAnimationStyle.MINIMAL_FOCUS -> {
                        translationX = 0f
                        translationY = 0f
                        scaleX = 1f
                        scaleY = 1f
                        alpha = (rawBase / 0.6f).coerceIn(0f, 1f)
                        renderEffect = null
                    }
                }
            }
            else -> {
                translationX = 0f
                translationY = 0f
                scaleX = 1f
                scaleY = 1f
                alpha = 1f
                renderEffect = null
            }
        }
    }

    // Only expand offscreen layer bleed when blur/zoom/overshoot requires extra room
    val needsBleed = !reduceAnimation && (
        animationStyle == LyricsAnimationStyle.KARAOKE_GLOW ||
            animationStyle == LyricsAnimationStyle.SPRING_SLIDE
        )
    val verticalBleedDp = when {
        !needsBleed -> 0.dp
        animationStyle == LyricsAnimationStyle.SPRING_SLIDE -> if (isPosterLine) 12.dp else 8.dp
        isPosterLine -> 36.dp
        else -> 20.dp
    }
    val horizontalBleedDp = when {
        !needsBleed -> 0.dp
        animationStyle == LyricsAnimationStyle.SPRING_SLIDE -> if (isPosterLine) 36.dp else 22.dp
        isPosterLine -> 36.dp
        else -> 20.dp
    }
    val verticalBleedPx = remember(density, verticalBleedDp) {
        with(density) { verticalBleedDp.roundToPx() }
    }
    val horizontalBleedPx = remember(density, horizontalBleedDp) {
        with(density) { horizontalBleedDp.roundToPx() }
    }

    val unclippedTransitionModifier = if (needsBleed) {
        Modifier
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
    } else {
        lineTransitionModifier
    }

    val words = remember(line.timestampMs, line.text, line.words, nextLineTimestampMs, maxWordsPerFlow) {
        resolveKaraokeWords(line, nextLineTimestampMs).take(maxWordsPerFlow)
    }
    val styleFontFamily = if (animationStyle == LyricsAnimationStyle.TYPEWRITER_FADE) {
        FontFamily.Serif
    } else {
        FontFamily.Default
    }

    if (words.isEmpty()) {
        val fallbackStyle = remember(baseFontSize, spokenColor, styleFontFamily) {
            TextStyle(
                color = spokenColor,
                fontSize = baseFontSize,
                fontFamily = styleFontFamily,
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
    val effectiveSpacing = if (isPosterLine && horizontalSpacing == 5.dp) {
        (baseFontSize.value * 0.16f).coerceIn(6f, 12f).dp
    } else {
        horizontalSpacing
    }
    val wordVerticalGap = if (isPosterLine) 2.dp else 1.dp

    val liftPx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 3.8.dp else 1.8.dp).toPx() }
    }
    val wordEnterRisePx = remember(density, isPosterLine) {
        with(density) { (if (isPosterLine) 14.dp else 6.dp).toPx() }
    }

    val activeGlowShadow = remember(activeWordColor, isPosterLine, animationStyle) {
        if (animationStyle == LyricsAnimationStyle.KARAOKE_GLOW) {
            Shadow(
                color = activeWordColor.copy(alpha = 0.62f),
                offset = Offset.Zero,
                blurRadius = if (isPosterLine) 30f else 18f
            )
        } else {
            null
        }
    }
    val spokenGlowShadow = remember(spokenColor, isPosterLine, animationStyle) {
        if (animationStyle == LyricsAnimationStyle.KARAOKE_GLOW) {
            Shadow(
                color = spokenColor.copy(alpha = 0.34f),
                offset = Offset.Zero,
                blurRadius = if (isPosterLine) 18f else 10f
            )
        } else {
            null
        }
    }

    val heroIndex = remember(wordTextList, lineIndex, isPosterHeroMode) {
        if (isPosterHeroMode) pickLineHeroWordIndex(wordTextList, lineIndex) else -1
    }

    val wordsContent: @Composable (Modifier) -> Unit = { wordModifier ->
        val totalWords = words.size
        words.forEachIndexed { wordIdx, word ->
            val peakMult = remember(word.text, lineIndex, wordIdx, wordTextList, isPosterHeroMode) {
                karaokeWordSizeMultiplier(
                    wordText = word.text,
                    lineIndex = lineIndex,
                    wordIndex = wordIdx,
                    lineWords = wordTextList,
                    isPosterHeroMode = isPosterHeroMode
                )
            }
            val isHeroWord = isPosterHeroMode && wordIdx == heroIndex
            val heroFactor = if (isHeroWord) {
                computeHeroHighlightFactor(
                    word = word,
                    effectivePosMs = effectivePosMs,
                    reduceAnimation = reduceAnimation
                )
            } else 0f
            // In Poster mode, hero word stays normal 1.0f until highlighted, then grows in REAL
            // layout fontSize so the next word automatically shifts right without overlapping.
            val dynamicMult = if (isHeroWord) {
                1f + (peakMult - 1f) * heroFactor
            } else {
                peakMult
            }
            val dynamicWordSize = (baseFontSize.value * dynamicMult).sp
            val staticWeight = remember(isHeroWord, animationStyle) {
                when (animationStyle) {
                    LyricsAnimationStyle.TYPEWRITER_FADE -> if (isHeroWord) FontWeight.Bold else FontWeight.Medium
                    LyricsAnimationStyle.MINIMAL_FOCUS -> if (isHeroWord) FontWeight.SemiBold else FontWeight.Normal
                    LyricsAnimationStyle.SPRING_SLIDE -> if (isHeroWord) FontWeight.ExtraBold else FontWeight.Bold
                    LyricsAnimationStyle.KARAOKE_GLOW -> if (isHeroWord) FontWeight.ExtraBold else FontWeight.SemiBold
                }
            }
            val staticTracking = remember(isHeroWord, animationStyle) {
                when {
                    animationStyle == LyricsAnimationStyle.TYPEWRITER_FADE -> 0.4.sp
                    isHeroWord -> (-1.0).sp
                    else -> (-0.25).sp
                }
            }
            val progress = computeWordSweepProgress(word, effectivePosMs)

            StyledLyricWord(
                text = word.text,
                fontSize = dynamicWordSize,
                fontWeight = staticWeight,
                fontFamily = styleFontFamily,
                letterSpacing = staticTracking,
                progress = progress,
                wordIndex = wordIdx,
                wordCount = totalWords,
                isHeroWord = isHeroWord,
                isPosterHeroMode = isPosterHeroMode,
                animationStyle = animationStyle,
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
                modifier = wordModifier
            )
        }
    }

    if (singleLineMode) {
        Row(
            modifier = modifier.then(unclippedTransitionModifier),
            horizontalArrangement = Arrangement.spacedBy(effectiveSpacing),
            verticalAlignment = Alignment.CenterVertically
        ) {
            wordsContent(Modifier)
        }
    } else {
        FlowRow(
            modifier = modifier.then(unclippedTransitionModifier),
            horizontalArrangement = Arrangement.spacedBy(effectiveSpacing),
            verticalArrangement = Arrangement.spacedBy(wordVerticalGap)
        ) {
            wordsContent(Modifier.align(Alignment.Bottom))
        }
    }
}

@Composable
private fun StyledLyricWord(
    text: String,
    fontSize: TextUnit,
    fontWeight: FontWeight,
    fontFamily: FontFamily,
    letterSpacing: TextUnit,
    progress: Float,
    wordIndex: Int,
    wordCount: Int,
    isHeroWord: Boolean,
    isPosterHeroMode: Boolean,
    animationStyle: LyricsAnimationStyle,
    spokenColor: Color,
    activeWordColor: Color,
    upcomingColor: Color,
    activeShadow: Shadow?,
    spokenShadow: Shadow?,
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
    val tightLineHeight = remember(fontSize) { (fontSize.value * 1.02f).sp }

    val upcomingStyle = remember(fontSize, fontWeight, fontFamily, letterSpacing, tightLineHeight, upcomingColor, animationStyle) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = if (animationStyle == LyricsAnimationStyle.MINIMAL_FOCUS) FontWeight.Normal else fontWeight,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
            lineHeight = tightLineHeight,
            color = if (animationStyle == LyricsAnimationStyle.TYPEWRITER_FADE) {
                upcomingColor.copy(alpha = upcomingColor.alpha * 0.28f)
            } else {
                upcomingColor
            }
        )
    }
    val spokenStyle = remember(fontSize, fontWeight, fontFamily, letterSpacing, tightLineHeight, spokenColor, spokenShadow, animationStyle) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = if (animationStyle == LyricsAnimationStyle.MINIMAL_FOCUS) FontWeight.SemiBold else fontWeight,
            fontFamily = fontFamily,
            letterSpacing = letterSpacing,
            lineHeight = tightLineHeight,
            color = spokenColor,
            shadow = spokenShadow
        )
    }
    val activeStyle = remember(fontSize, fontWeight, fontFamily, letterSpacing, tightLineHeight, activeWordColor, activeShadow, animationStyle) {
        TextStyle(
            fontSize = fontSize,
            fontWeight = when (animationStyle) {
                LyricsAnimationStyle.SPRING_SLIDE -> FontWeight.ExtraBold
                LyricsAnimationStyle.MINIMAL_FOCUS -> FontWeight.SemiBold
                else -> fontWeight
            },
            fontFamily = fontFamily,
            fontStyle = if (animationStyle == LyricsAnimationStyle.TYPEWRITER_FADE) FontStyle.Italic else FontStyle.Normal,
            letterSpacing = letterSpacing,
            lineHeight = tightLineHeight,
            color = activeWordColor,
            shadow = activeShadow
        )
    }

    Box(
        modifier = modifier.graphicsLayer {
            transformOrigin = TransformOrigin(if (wordIndex == 0) 0.06f else 0.45f, 0.84f)
            var s = 1f
            var ty = 0f

            if (!reduceAnimation) {
                when (animationStyle) {
                    LyricsAnimationStyle.KARAOKE_GLOW -> {
                        // In Poster hero mode, growth is handled strictly by layout fontSize so
                        // neighboring words shift cleanly with zero overlap.
                        if (!isPosterHeroMode) {
                            s = 1f + 0.01f * settleMix
                            if (arcPulse > 0f) {
                                s += 0.03f * arcPulse
                            }
                        }
                        ty = 0f
                        translationX = 0f
                    }
                    LyricsAnimationStyle.SPRING_SLIDE -> {
                        if (!isPosterHeroMode) {
                            s = 1f + 0.02f * settleMix
                            if (arcPulse > 0f) {
                                s += 0.04f * arcPulse
                            }
                        }
                        ty = 0f
                        if (enterProgressProvider != null && exitProgressProvider == null) {
                            val wp = staggeredWordProgress(
                                globalProgress = enterProgressProvider(),
                                wordIndex = wordIndex,
                                wordCount = wordCount,
                                window = 0.62f,
                                easing = SPRING_OVERSHOOT_EASE
                            )
                            translationX = wordEnterRisePx * 1.4f * (1f - wp)
                        } else {
                            translationX = 0f
                        }
                    }
                    LyricsAnimationStyle.TYPEWRITER_FADE -> {
                        s = 1f
                        ty = 0f
                        translationX = 0f
                    }
                    LyricsAnimationStyle.MINIMAL_FOCUS -> {
                        s = 1f
                        ty = 0f
                        translationX = 0f
                    }
                }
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
            animationStyle == LyricsAnimationStyle.TYPEWRITER_FADE -> {
                // Smooth typewriter opacity fade-in (word appears out of faint ghosted print)
                Text(
                    text = text,
                    style = upcomingStyle,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = text,
                    style = activeStyle,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.graphicsLayer {
                        alpha = p.pow(0.75f).coerceIn(0f, 1f)
                    }
                )
            }
            animationStyle == LyricsAnimationStyle.MINIMAL_FOCUS -> {
                // Ultra-clean instant color/weight focus with zero feathered sweep gradient
                Text(
                    text = text,
                    style = activeStyle,
                    maxLines = 1,
                    softWrap = false
                )
            }
            animationStyle == LyricsAnimationStyle.SPRING_SLIDE -> {
                // Crisp sharp left-to-right color wipe (no wide dreamy feather)
                Text(
                    text = text,
                    style = upcomingStyle,
                    maxLines = 1,
                    softWrap = false
                )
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
                            val feather = (w * 0.14f).coerceIn(6f, 18f)
                            val edge = p * (w + feather)
                            val solidStop = ((edge - feather) / w).coerceIn(0f, 0.98f)
                            val fadeStop = (edge / w).coerceIn(solidStop + 0.01f, 1f)
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    0.0f to Color.Black,
                                    solidStop to Color.Black,
                                    fadeStop to Color.Transparent,
                                    1.0f to Color.Transparent
                                ),
                                blendMode = BlendMode.DstIn
                            )
                        }
                )
            }
            else -> {
                // KARAOKE_GLOW: feathered left-to-right pure luminous glow sweep
                Text(
                    text = text,
                    style = upcomingStyle,
                    maxLines = 1,
                    softWrap = false
                )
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
        (baseFontSize.value * 0.24f).coerceIn(7f, 14f).dp
    }
    val dotSpacing = remember(baseFontSize) {
        (baseFontSize.value * 0.16f).coerceIn(5f, 10f).dp
    }
    val density = LocalDensity.current
    val blurPx = remember(density) { with(density) { 6.dp.toPx() } }
    val phaseRad = (effectivePosMs / 1000f) * 2.4f

    Row(
        modifier = modifier.graphicsLayer {
            val a = dotsAlpha.coerceIn(0f, 1f)
            alpha = a
            translationY = 0f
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
                            val s = 0.86f + 0.24f * wave
                            scaleX = s
                            scaleY = s
                            translationY = 0f
                            alpha = 0.30f + 0.70f * wave
                        }
                    }
                    .background(dotColor, CircleShape)
            )
        }
    }
}

/**
 * Displays synced Now Playing lyrics using the selected [animationStyle].
 * When [isPosterHeroMode] is true, one hero word per lyric line grows bigger.
 */
@Composable
fun TwoLineKaraokeLyricsView(
    lines: List<LyricLine>,
    effectivePosMs: Long,
    accentColor: Color,
    textColor: Color,
    reduceAnimation: Boolean,
    baseFontSize: TextUnit = 14.sp,
    animationStyle: LyricsAnimationStyle = LyricsAnimationStyle.KARAOKE_GLOW,
    isPosterHeroMode: Boolean = false,
    singleLineMode: Boolean = false,
    maxVisibleLines: Int = 1,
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
    val enterDurationMs = when (animationStyle) {
        LyricsAnimationStyle.SPRING_SLIDE -> 260
        LyricsAnimationStyle.TYPEWRITER_FADE -> 240
        LyricsAnimationStyle.MINIMAL_FOCUS -> 160
        LyricsAnimationStyle.KARAOKE_GLOW -> LINE_ENTER_DURATION_MS
    }
    val exitDurationMs = when (animationStyle) {
        LyricsAnimationStyle.SPRING_SLIDE -> 260
        LyricsAnimationStyle.TYPEWRITER_FADE -> 240
        LyricsAnimationStyle.MINIMAL_FOCUS -> 160
        LyricsAnimationStyle.KARAOKE_GLOW -> LINE_EXIT_DURATION_MS.toInt()
    }

    LaunchedEffect(activeIdx, lines, hideCurrentDuringInterlude, animationStyle) {
        if (hideCurrentDuringInterlude) {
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
                animationSpec = tween(durationMillis = enterDurationMs, easing = LinearEasing)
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
                animationSpec = tween(durationMillis = exitDurationMs, easing = LinearEasing)
            )
            outgoingLine = null
        } else {
            outgoingLine = null
            displayedIdx = activeIdx
            slideAnim.snapTo(if (reduceAnimation) 1f else 0f)
            if (!reduceAnimation) {
                slideAnim.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = enterDurationMs.coerceAtMost(480), easing = LinearEasing)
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

    val spokenColor = when (animationStyle) {
        LyricsAnimationStyle.SPRING_SLIDE -> textColor
        LyricsAnimationStyle.TYPEWRITER_FADE -> textColor
        LyricsAnimationStyle.MINIMAL_FOCUS -> textColor
        LyricsAnimationStyle.KARAOKE_GLOW -> textColor
    }
    val activeWordColor = when (animationStyle) {
        LyricsAnimationStyle.SPRING_SLIDE -> accentColor
        LyricsAnimationStyle.TYPEWRITER_FADE -> textColor
        LyricsAnimationStyle.MINIMAL_FOCUS -> accentColor
        LyricsAnimationStyle.KARAOKE_GLOW -> textColor
    }
    val upcomingColor = when (animationStyle) {
        LyricsAnimationStyle.SPRING_SLIDE -> textColor.copy(alpha = 0.40f)
        LyricsAnimationStyle.TYPEWRITER_FADE -> textColor.copy(alpha = 0.30f)
        LyricsAnimationStyle.MINIMAL_FOCUS -> textColor.copy(alpha = 0.38f)
        LyricsAnimationStyle.KARAOKE_GLOW -> textColor.copy(alpha = 0.34f)
    }

    val showTwoLines = maxVisibleLines >= 2
    val density = LocalDensity.current
    val nextLineSlideUpPx = remember(density, baseFontSize) {
        with(density) { (baseFontSize.value * 1.35f).dp.toPx() }
    }
    val nextLineFontSize = remember(baseFontSize, showTwoLines, isPosterHeroMode) {
        if (showTwoLines) {
            if (isPosterHeroMode) {
                (baseFontSize.value * 0.56f).coerceIn(12f, 26f).sp
            } else {
                (baseFontSize.value * 0.68f).coerceIn(11f, 18f).sp
            }
        } else {
            baseFontSize
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onOpenFullLyrics() }
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(if (showTwoLines) 6.dp else 0.dp)
    ) {
        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.BottomStart
        ) {
            if (!hideCurrentDuringInterlude && outPair != null) {
                val (outIdx, outLine) = outPair
                Box(modifier = Modifier.fillMaxWidth()) {
                    KaraokeSweepLine(
                        line = outLine,
                        lineIndex = outIdx,
                        nextLineTimestampMs = currentLine?.timestampMs,
                        effectivePosMs = Long.MAX_VALUE / 2,
                        baseFontSize = baseFontSize,
                        spokenColor = spokenColor,
                        activeWordColor = activeWordColor,
                        upcomingColor = upcomingColor,
                        reduceAnimation = reduceAnimation,
                        animationStyle = animationStyle,
                        isPosterHeroMode = isPosterHeroMode,
                        singleLineMode = singleLineMode,
                        exitProgressProvider = transitionProvider
                    )
                }
            }

            if (breakState.isInExitWindow && currentLine != null) {
                val exitProvider: () -> Float = { breakState.exitingLineProgress }
                Box(modifier = Modifier.fillMaxWidth()) {
                    KaraokeSweepLine(
                        line = currentLine,
                        lineIndex = activeIdx,
                        nextLineTimestampMs = lines.getOrNull(activeIdx + 1)?.timestampMs,
                        effectivePosMs = Long.MAX_VALUE / 2,
                        baseFontSize = baseFontSize,
                        spokenColor = spokenColor,
                        activeWordColor = activeWordColor,
                        upcomingColor = upcomingColor,
                        reduceAnimation = reduceAnimation,
                        animationStyle = animationStyle,
                        isPosterHeroMode = isPosterHeroMode,
                        singleLineMode = singleLineMode,
                        exitProgressProvider = exitProvider
                    )
                }
            }

            if (!hideCurrentDuringInterlude && currentLine != null) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .graphicsLayer {
                            if (showTwoLines && outPair != null && !reduceAnimation) {
                                val t = slideAnim.value.coerceIn(0f, 1f)
                                val eased = 1f - (1f - t) * (1f - t)
                                translationY = (1f - eased) * nextLineSlideUpPx
                            }
                        }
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
                        spokenColor = spokenColor,
                        activeWordColor = activeWordColor,
                        upcomingColor = upcomingColor,
                        reduceAnimation = reduceAnimation,
                        animationStyle = animationStyle,
                        isPosterHeroMode = isPosterHeroMode,
                        singleLineMode = singleLineMode,
                        enterProgressProvider = if (showEnterTransition && !showTwoLines) transitionProvider else null
                    )
                }
            }

            if (breakState.showDots) {
                InstrumentalBreathingDots(
                    effectivePosMs = effectivePosMs,
                    dotColor = activeWordColor,
                    baseFontSize = baseFontSize,
                    reduceAnimation = reduceAnimation,
                    dotsAlpha = breakState.dotsAlpha,
                    modifier = Modifier.padding(vertical = 8.dp)
                )
            }
        }

        if (showTwoLines && !hideCurrentDuringInterlude && nextLine != null) {
            Text(
                text = nextLine.text,
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = nextLineFontSize,
                    lineHeight = (nextLineFontSize.value * 1.22f).sp,
                    fontWeight = FontWeight.Medium
                ),
                color = upcomingColor.copy(alpha = 0.56f),
                maxLines = if (isPosterHeroMode) 2 else 1,
                softWrap = isPosterHeroMode,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        if (outPair != null && !reduceAnimation) {
                            val t = slideAnim.value.coerceIn(0f, 1f)
                            alpha = t
                            translationY = (1f - t) * 18f
                        }
                    }
                    .then(
                        if (onLineClick != null) {
                            Modifier.clickable { onLineClick(nextLine.timestampMs) }
                        } else Modifier
                    )
            )
        }
    }
}
