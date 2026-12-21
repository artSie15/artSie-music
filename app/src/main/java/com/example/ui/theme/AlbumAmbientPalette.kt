package com.example.ui.theme

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.example.R
import com.example.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.absoluteValue
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

@Immutable
data class AmbientPalette(
    val dominant: Color,
    val vibrant: Color,
    val deepMuted: Color,
    val glow: Color,
    val secondary: Color = glow,
    val tertiary: Color = vibrant
)

/**
 * Pure-Kotlin RGB->HSL conversion (H in 0..360, S in 0..1, L in 0..1) usable in JVM unit tests.
 */
fun rgbToHsl(argb: Int, out: FloatArray = FloatArray(3)): FloatArray {
    val r = ((argb ushr 16) and 0xFF) / 255f
    val g = ((argb ushr 8) and 0xFF) / 255f
    val b = (argb and 0xFF) / 255f

    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC
    val l = (maxC + minC) * 0.5f

    val s = if (delta < 1e-5f) {
        0f
    } else {
        (delta / (1f - abs(2f * l - 1f)).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
    }

    var h = when {
        delta < 1e-5f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }
    if (h < 0f) h += 360f

    out[0] = h
    out[1] = s
    out[2] = l
    return out
}

/**
 * Pure-Kotlin HSL->opaque ARGB conversion (H in 0..360, S in 0..1, L in 0..1).
 */
fun hslToArgb(h: Float, s: Float, l: Float): Int {
    val hue = ((h % 360f) + 360f) % 360f
    val sat = s.coerceIn(0f, 1f)
    val lum = l.coerceIn(0f, 1f)

    val c = (1f - abs(2f * lum - 1f)) * sat
    val x = c * (1f - abs(((hue / 60f) % 2f) - 1f))
    val m = lum - c * 0.5f

    val (rp, gp, bp) = when {
        hue < 60f -> Triple(c, x, 0f)
        hue < 120f -> Triple(x, c, 0f)
        hue < 180f -> Triple(0f, c, x)
        hue < 240f -> Triple(0f, x, c)
        hue < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    val r = ((rp + m) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((gp + m) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((bp + m) * 255f).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}

/**
 * Shortest angular distance in degrees between two hues on the 0..360 color wheel.
 */
fun hueDistanceDeg(h1: Float, h2: Float): Float {
    val diff = abs(((h1 - h2) % 360f + 540f) % 360f - 180f)
    return diff
}

/**
 * Computes the soft pastel-tinted foreground color (for titles, icons, volume bar, and metadata)
 * matching the album art's ambient hue while guaranteeing crisp readability on dark surfaces.
 */
fun computeAmbientForegroundTint(
    palette: AmbientPalette,
    disableBlendEffects: Boolean = false
): Color {
    if (disableBlendEffects) return Color.White
    val base = lerp(palette.vibrant, palette.glow, 0.25f)
    val hsl = rgbToHsl(base.toArgb())
    // Keep neutral monochrome covers gently warm/neutral silver, chromatic covers soft pastel-tinted
    hsl[1] = if (hsl[1] < 0.10f) hsl[1] * 0.55f else hsl[1].coerceIn(0.28f, 0.68f)
    hsl[2] = hsl[2].coerceIn(0.78f, 0.88f)
    return Color(hslToArgb(hsl[0], hsl[1], hsl[2]))
}

private class ColorBucketAccum {
    var sumR: Long = 0L
    var sumG: Long = 0L
    var sumB: Long = 0L
    var count: Int = 0
    var bottomCount: Int = 0
}

private data class ColorCluster(
    val r: Int,
    val g: Int,
    val b: Int,
    val h: Float,
    val s: Float,
    val l: Float,
    val count: Int,
    val bottomCount: Int,
    val score: Float
)

/**
 * Extracts 2 to 3 perceptually distinct, hue-separated colors from an ARGB pixel buffer
 * using quantized centroid clustering, preserving faithful monochrome tones for neutral art.
 */
fun extractAmbientPaletteFromPixels(
    pixels: IntArray,
    width: Int,
    height: Int,
    fallback: AmbientPalette
): AmbientPalette {
    if (width <= 0 || height <= 0 || pixels.size < width * height) return fallback

    val stepX = (width / 32).coerceAtLeast(1)
    val stepY = (height / 32).coerceAtLeast(1)
    val bottomStartY = (height * 0.62f).toInt()
    val buckets = HashMap<Int, ColorBucketAccum>(192)
    var totalSamples = 0
    var totalBottomSamples = 0

    var y = 0
    while (y < height) {
        val rowOffset = y * width
        val isBottom = y >= bottomStartY
        var x = 0
        while (x < width) {
            val px = pixels[rowOffset + x]
            val alpha = (px ushr 24) and 0xFF
            if (alpha >= 128) {
                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val key = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
                val acc = buckets.getOrPut(key) { ColorBucketAccum() }
                acc.sumR += r
                acc.sumG += g
                acc.sumB += b
                acc.count += 1
                if (isBottom) {
                    acc.bottomCount += 1
                    totalBottomSamples += 1
                }
                totalSamples += 1
            }
            x += stepX
        }
        y += stepY
    }

    if (totalSamples == 0 || buckets.isEmpty()) return fallback

    val hsl = FloatArray(3)
    val rawClusters = ArrayList<ColorCluster>(buckets.size)
    val minMeaningfulCount = maxOf(2, (totalSamples * 0.005f).toInt())

    for (acc in buckets.values) {
        val r = (acc.sumR / acc.count).toInt().coerceIn(0, 255)
        val g = (acc.sumG / acc.count).toInt().coerceIn(0, 255)
        val b = (acc.sumB / acc.count).toInt().coerceIn(0, 255)
        val argb = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        rgbToHsl(argb, hsl)
        val h = hsl[0]
        val s = hsl[1]
        val l = hsl[2]
        val popFrac = acc.count.toFloat() / totalSamples.toFloat()
        val lightnessBalance = (1f - abs(l - 0.46f) * 1.35f).coerceIn(0.10f, 1f)
        val chromaWeight = 0.20f + s * 1.45f
        val extremePenalty = if (l < 0.07f || l > 0.94f) 0.30f else 1f
        // Square-root population lets vibrant secondary/tertiary regions shine beside a large backdrop
        val score = sqrt(popFrac) * chromaWeight * lightnessBalance * extremePenalty
        rawClusters += ColorCluster(r, g, b, h, s, l, acc.count, acc.bottomCount, score)
    }

    val filtered = rawClusters.filter { it.count >= minMeaningfulCount }
    val candidates = (if (filtered.size >= 2) filtered else rawClusters)
        .sortedByDescending { it.score }

    val chromatic = candidates.filter { it.s >= 0.14f && it.l in 0.08f..0.92f }
    val chromaticCoverage = chromatic.sumOf { it.count }.toFloat() / totalSamples.toFloat()

    // Monochrome / neutral cover art: derive refined graphite/slate/silver hierarchy with no fake neon
    if (chromatic.isEmpty() || chromaticCoverage < 0.03f) {
        val base = candidates.first()
        val baseHue = base.h
        val baseSat = base.s.coerceIn(0f, 0.07f)
        val dominant = Color(hslToArgb(baseHue, baseSat, base.l.coerceIn(0.14f, 0.26f)))
        val secondary = Color(hslToArgb((baseHue + 12f) % 360f, (baseSat * 0.9f), (base.l + 0.12f).coerceIn(0.24f, 0.38f)))
        val tertiary = Color(hslToArgb((baseHue + 348f) % 360f, (baseSat * 0.8f), (base.l + 0.22f).coerceIn(0.34f, 0.48f)))
        val deepMuted = Color(hslToArgb(baseHue, baseSat, base.l.coerceIn(0.06f, 0.12f)))
        val vibrant = Color(hslToArgb(baseHue, (baseSat * 0.7f), 0.78f))
        val glow = Color(hslToArgb(baseHue, (baseSat * 0.7f), 0.64f))
        return AmbientPalette(
            dominant = dominant,
            vibrant = vibrant,
            deepMuted = deepMuted,
            glow = glow,
            secondary = secondary,
            tertiary = tertiary
        )
    }

    val bottomDenom = totalBottomSamples.coerceAtLeast(1).toFloat()
    // Color 1 (Primary/Dominant): strongest chromatic region with gentle preference for area + lower edge
    val c1 = chromatic.maxBy { cluster ->
        val areaBoost = 1f + 0.45f * (cluster.count.toFloat() / totalSamples.toFloat())
        val bottomBoost = 1f + 0.30f * (cluster.bottomCount.toFloat() / bottomDenom)
        cluster.score * areaBoost * bottomBoost
    }

    fun pickDistinct(selected: List<ColorCluster>, minHue: Float): ColorCluster? {
        return chromatic.firstOrNull { cand ->
            selected.all { existing ->
                cand !== existing && hueDistanceDeg(cand.h, existing.h) >= minHue
            }
        }
    }

    // Color 2 (Secondary): genuinely distinct hue from c1
    val c2 = pickDistinct(listOf(c1), 42f)
        ?: pickDistinct(listOf(c1), 28f)
        ?: chromatic.firstOrNull { it !== c1 && abs(it.l - c1.l) >= 0.18f }

    // Color 3 (Tertiary): genuinely distinct hue from both c1 and c2
    val c3 = if (c2 != null) {
        pickDistinct(listOf(c1, c2), 42f)
            ?: pickDistinct(listOf(c1, c2), 28f)
    } else {
        null
    }

    val c1Dominant = Color(
        hslToArgb(
            h = c1.h,
            s = c1.s.coerceIn(0.24f, 0.76f),
            l = c1.l.coerceIn(0.18f, 0.32f)
        )
    )

    val (c2Hue, c2Sat, c2Lum) = if (c2 != null) {
        Triple(c2.h, c2.s, c2.l)
    } else {
        // Truly single-hue cover: derive a restrained harmonious analogous companion
        Triple((c1.h + 22f) % 360f, (c1.s * 0.88f).coerceIn(0.18f, 0.74f), (c1.l + 0.10f).coerceIn(0.26f, 0.44f))
    }
    val secondaryColor = Color(
        hslToArgb(
            h = c2Hue,
            s = c2Sat.coerceIn(0.26f, 0.82f),
            l = c2Lum.coerceIn(0.24f, 0.42f)
        )
    )

    val tertiaryColor = if (c3 != null) {
        Color(
            hslToArgb(
                h = c3.h,
                s = c3.s.coerceIn(0.28f, 0.84f),
                l = c3.l.coerceIn(0.30f, 0.50f)
            )
        )
    } else if (c2 != null) {
        // Faithful 2-color cover: soft luminous lift of c2 rather than inventing an unrelated hue
        Color(
            hslToArgb(
                h = c2Hue,
                s = (c2Sat * 0.92f).coerceIn(0.26f, 0.78f),
                l = (c2Lum + 0.14f).coerceIn(0.34f, 0.54f)
            )
        )
    } else {
        Color(
            hslToArgb(
                h = (c1.h + 338f) % 360f,
                s = (c1.s * 0.82f).coerceIn(0.18f, 0.70f),
                l = (c1.l + 0.16f).coerceIn(0.30f, 0.48f)
            )
        )
    }

    // Deep muted anchor blending darkened c1 toward c2 for rich readability behind bottom controls
    val deepBase = lerp(c1Dominant, secondaryColor, if (c2 != null) 0.28f else 0.12f)
    val deepHsl = rgbToHsl(deepBase.toArgb())
    val deepMuted = Color(
        hslToArgb(
            h = deepHsl[0],
            s = deepHsl[1].coerceIn(0.18f, 0.48f),
            l = deepHsl[2].coerceIn(0.06f, 0.13f)
        )
    )

    // Pick the punchiest extracted cluster for primary vibrant accent (scrubber, play/pause, like)
    val extractedPool = listOfNotNull(c1, c2, c3)
    val vibrantSource = extractedPool.maxBy { cl ->
        cl.s * 1.4f + (1f - abs(cl.l - 0.54f)) * 0.75f + sqrt(cl.count.toFloat() / totalSamples.toFloat()) * 0.5f
    }
    val vibrantColor = Color(
        hslToArgb(
            h = vibrantSource.h,
            s = vibrantSource.s.coerceIn(0.50f, 0.88f),
            l = vibrantSource.l.coerceIn(0.60f, 0.74f)
        )
    )

    // Pick a distinct second hue for glow / secondary accent bloom so gradients weave multiple colors
    val glowSource = extractedPool
        .filter { it !== vibrantSource }
        .maxByOrNull { hueDistanceDeg(it.h, vibrantSource.h) }
    val glowColor = if (glowSource != null) {
        Color(
            hslToArgb(
                h = glowSource.h,
                s = glowSource.s.coerceIn(0.46f, 0.86f),
                l = glowSource.l.coerceIn(0.54f, 0.70f)
            )
        )
    } else {
        Color(
            hslToArgb(
                h = c2Hue,
                s = c2Sat.coerceIn(0.42f, 0.80f),
                l = 0.58f
            )
        )
    }

    return AmbientPalette(
        dominant = c1Dominant,
        vibrant = vibrantColor,
        deepMuted = deepMuted,
        glow = glowColor,
        secondary = secondaryColor,
        tertiary = tertiaryColor
    )
}

object AlbumAmbientExtractor {
    private val cache = LruCache<String, AmbientPalette>(64)

    fun fallbackForTrack(track: Track): AmbientPalette {
        val presets = listOf(
            AmbientPalette(
                dominant = Color(0xFF4A2E14),
                vibrant = Color(0xFFF4B961),
                deepMuted = Color(0xFF1A100A),
                glow = Color(0xFFE07A5F),
                secondary = Color(0xFF6B2D3E),
                tertiary = Color(0xFF9E5A3C)
            ),
            AmbientPalette(
                dominant = Color(0xFF15325B),
                vibrant = Color(0xFF60A5FA),
                deepMuted = Color(0xFF091224),
                glow = Color(0xFF38BDF8),
                secondary = Color(0xFF1E4E68),
                tertiary = Color(0xFF4C3575)
            ),
            AmbientPalette(
                dominant = Color(0xFF133D2E),
                vibrant = Color(0xFF4ADE80),
                deepMuted = Color(0xFF071813),
                glow = Color(0xFF2DD4BF),
                secondary = Color(0xFF1B4F5A),
                tertiary = Color(0xFF6B5B2A)
            ),
            AmbientPalette(
                dominant = Color(0xFF3D192B),
                vibrant = Color(0xFFFF7B5F),
                deepMuted = Color(0xFF160912),
                glow = Color(0xFFE879F9),
                secondary = Color(0xFF5A2348),
                tertiary = Color(0xFF8C3B4A)
            )
        )
        return presets[track.id.hashCode().absoluteValue % presets.size]
    }

    fun getCached(track: Track): AmbientPalette? {
        val cacheKey = "${track.id}_${track.artworkUri.orEmpty()}"
        return cache.get(cacheKey)
    }

    suspend fun extract(context: Context, track: Track): AmbientPalette {
        val cacheKey = "${track.id}_${track.artworkUri.orEmpty()}"
        cache.get(cacheKey)?.let { return it }

        val palette = withContext(Dispatchers.Default) {
            val bitmap = loadSmallBitmap(context, track)
            if (bitmap != null) {
                analyzeBitmap(bitmap, fallbackForTrack(track))
            } else {
                fallbackForTrack(track)
            }
        }
        cache.put(cacheKey, palette)
        return palette
    }

    private suspend fun loadSmallBitmap(context: Context, track: Track): Bitmap? {
        val uriStr = track.artworkUri
        if (!uriStr.isNullOrBlank()) {
            val loader = context.imageLoader
            val request = ImageRequest.Builder(context)
                .data(Uri.parse(uriStr))
                .size(64, 64)
                .allowHardware(false)
                .build()
            val result = runCatching { loader.execute(request) }.getOrNull()
            if (result is SuccessResult) {
                val drawable = result.drawable
                if (drawable is android.graphics.drawable.BitmapDrawable && drawable.bitmap != null) {
                    return drawable.bitmap
                }
            }
        }

        val fallbackRes = if (track.title.hashCode() % 2 == 0) {
            R.drawable.img_album_placeholder_1_1796923415371
        } else {
            R.drawable.img_album_placeholder_2_1796923415905
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = 8 }
        return runCatching { BitmapFactory.decodeResource(context.resources, fallbackRes, opts) }.getOrNull()
    }

    fun analyzeBitmap(bitmap: Bitmap, fallback: AmbientPalette): AmbientPalette {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return fallback
        val pixels = IntArray(w * h)
        return runCatching {
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            extractAmbientPaletteFromPixels(pixels, w, h, fallback)
        }.getOrDefault(fallback)
    }
}

@Composable
fun rememberAmbientPalette(track: Track?): AmbientPalette {
    val context = LocalContext.current
    val initial = remember(track?.id, track?.artworkUri) {
        when {
            track == null -> AmbientPalette(
                dominant = Color(0xFF151926),
                vibrant = Color(0xFFF4B961),
                deepMuted = Color(0xFF0A0C12),
                glow = Color(0xFF38BDF8),
                secondary = Color(0xFF1E2D4A),
                tertiary = Color(0xFF3E2A4D)
            )
            else -> AlbumAmbientExtractor.getCached(track) ?: AlbumAmbientExtractor.fallbackForTrack(track)
        }
    }
    var palette by remember(track?.id, track?.artworkUri) { mutableStateOf(initial) }

    LaunchedEffect(track?.id, track?.artworkUri) {
        if (track != null) {
            palette = AlbumAmbientExtractor.extract(context, track)
        }
    }
    return palette
}
