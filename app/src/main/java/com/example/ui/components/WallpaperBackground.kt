package com.example.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.example.R
import com.example.ui.theme.AmbientPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private const val CUSTOM_WALLPAPER_PREFIX = "custom_wallpaper_"

fun copyWallpaperToInternalStorage(context: Context, uri: Uri): String? = runCatching {
    val filesDir = context.filesDir
    filesDir.listFiles { file ->
        file.isFile && file.name.startsWith(CUSTOM_WALLPAPER_PREFIX)
    }?.forEach { it.delete() }

    val targetFile = File(filesDir, "${CUSTOM_WALLPAPER_PREFIX}${System.currentTimeMillis()}.jpg")
    context.contentResolver.openInputStream(uri)?.use { input ->
        targetFile.outputStream().use { output ->
            input.copyTo(output)
        }
    } ?: return null

    if (targetFile.exists() && targetFile.length() > 0L) targetFile.absolutePath else null
}.getOrNull()

fun clearCustomWallpapers(context: Context) {
    runCatching {
        context.filesDir.listFiles { file ->
            file.isFile && file.name.startsWith(CUSTOM_WALLPAPER_PREFIX)
        }?.forEach { it.delete() }
    }
}

@Composable
fun WallpaperBackgroundLayer(
    enabled: Boolean,
    customWallpaperPath: String?,
    blurDp: Float,
    dimAlpha: Float,
    useDynamicArtworkColor: Boolean = false,
    dynamicPalette: AmbientPalette? = null,
    modifier: Modifier = Modifier
) {
    if (!enabled) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
        )
        return
    }

    val clampedDim = dimAlpha.coerceIn(0f, 0.90f)
    if (useDynamicArtworkColor && dynamicPalette != null) {
        val animSpec = tween<Color>(durationMillis = 550)
        val deepColor by animateColorAsState(dynamicPalette.deepMuted, animSpec, label = "dyn_wp_deep")
        val dominantColor by animateColorAsState(dynamicPalette.dominant, animSpec, label = "dyn_wp_dominant")
        val secondaryColor by animateColorAsState(dynamicPalette.secondary, animSpec, label = "dyn_wp_secondary")
        val tertiaryColor by animateColorAsState(dynamicPalette.tertiary, animSpec, label = "dyn_wp_tertiary")
        val glowColor by animateColorAsState(dynamicPalette.glow, animSpec, label = "dyn_wp_glow")
        val softFactor = (blurDp.coerceIn(0f, 30f) / 30f)

        Box(
            modifier = modifier
                .fillMaxSize()
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                dominantColor.copy(alpha = 0.95f),
                                secondaryColor.copy(alpha = 0.92f),
                                deepColor
                            )
                        )
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                glowColor.copy(alpha = 0.24f + 0.14f * softFactor),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.2f, h * 0.18f),
                            radius = maxOf(w, h) * (0.72f + 0.22f * softFactor)
                        )
                    )
                    drawRect(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                tertiaryColor.copy(alpha = 0.36f + 0.10f * softFactor),
                                Color.Transparent
                            ),
                            center = Offset(w * 0.84f, h * 0.68f),
                            radius = maxOf(w, h) * (0.68f + 0.20f * softFactor)
                        )
                    )
                }
        ) {
            if (clampedDim > 0.005f) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = clampedDim))
                )
            }
        }
        return
    }

    val context = LocalContext.current
    val customFile = remember(customWallpaperPath) {
        customWallpaperPath?.takeIf { it.isNotBlank() }?.let(::File)?.takeIf { it.exists() && it.length() > 0L }
    }
    val clampedBlur = blurDp.coerceIn(0f, 30f)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val blurModifier = if (clampedBlur > 0.25f) {
                Modifier.blur(
                    radius = clampedBlur.dp,
                    edgeTreatment = BlurredEdgeTreatment.Rectangle
                )
            } else {
                Modifier
            }
            if (customFile != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(customFile)
                        .size(720, 720)
                        .precision(coil.size.Precision.INEXACT)
                        .allowRgb565(true)
                        .crossfade(180)
                        .build(),
                    contentDescription = "App wallpaper background",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurModifier)
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.bg_default_wallpaper),
                    contentDescription = "Default app wallpaper background",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .then(blurModifier)
                )
            }
        } else {
            val legacyBlurred by produceState<ImageBitmap?>(
                initialValue = null,
                key1 = customFile?.absolutePath,
                key2 = (clampedBlur * 2f).roundToInt()
            ) {
                value = if (clampedBlur > 0.5f) {
                    withContext(Dispatchers.Default) {
                        decodeAndBoxBlurWallpaper(
                            context = context,
                            customFile = customFile,
                            radiusDp = clampedBlur
                        )?.asImageBitmap()
                    }
                } else {
                    null
                }
            }

            if (legacyBlurred != null) {
                Image(
                    bitmap = legacyBlurred!!,
                    contentDescription = "App wallpaper background",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else if (customFile != null) {
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(customFile)
                        .crossfade(180)
                        .build(),
                    contentDescription = "App wallpaper background",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.bg_default_wallpaper),
                    contentDescription = "Default app wallpaper background",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        if (clampedDim > 0.005f) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = clampedDim))
            )
        }
    }
}

private fun decodeAndBoxBlurWallpaper(
    context: Context,
    customFile: File?,
    radiusDp: Float
): Bitmap? = runCatching {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    if (customFile != null) {
        BitmapFactory.decodeFile(customFile.absolutePath, opts)
    } else {
        BitmapFactory.decodeResource(context.resources, R.drawable.bg_default_wallpaper, opts)
    }

    val maxDim = 260
    var sampleSize = 1
    while (opts.outWidth / sampleSize > maxDim * 2 || opts.outHeight / sampleSize > maxDim * 2) {
        sampleSize *= 2
    }

    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val raw = if (customFile != null) {
        BitmapFactory.decodeFile(customFile.absolutePath, decodeOpts)
    } else {
        BitmapFactory.decodeResource(context.resources, R.drawable.bg_default_wallpaper, decodeOpts)
    } ?: return null

    val scale = (maxDim.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1)).coerceAtMost(1f)
    val w = (raw.width * scale).roundToInt().coerceAtLeast(16)
    val h = (raw.height * scale).roundToInt().coerceAtLeast(16)
    val small = if (w != raw.width || h != raw.height) {
        Bitmap.createScaledBitmap(raw, w, h, true).also {
            if (it != raw) raw.recycle()
        }
    } else {
        raw
    }

    val radius = ((radiusDp / 30f) * 14f).roundToInt().coerceIn(1, 16)
    val pixels = IntArray(w * h)
    small.getPixels(pixels, 0, w, 0, 0, w, h)
    repeat(2) {
        boxBlurHorizontal(pixels, w, h, radius)
        boxBlurVertical(pixels, w, h, radius)
    }
    val output = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    output.setPixels(pixels, 0, w, 0, 0, w, h)
    if (small != output) small.recycle()
    output
}.getOrNull()

private fun boxBlurHorizontal(pixels: IntArray, w: Int, h: Int, radius: Int) {
    val tmp = IntArray(w)
    val window = radius * 2 + 1
    for (y in 0 until h) {
        val rowOffset = y * w
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in -radius..radius) {
            val px = pixels[rowOffset + i.coerceIn(0, w - 1)]
            rSum += (px ushr 16) and 0xFF
            gSum += (px ushr 8) and 0xFF
            bSum += px and 0xFF
        }
        for (x in 0 until w) {
            tmp[x] = (0xFF shl 24) or ((rSum / window) shl 16) or ((gSum / window) shl 8) or (bSum / window)
            val removeIdx = (x - radius).coerceIn(0, w - 1)
            val addIdx = (x + radius + 1).coerceIn(0, w - 1)
            val pOut = pixels[rowOffset + removeIdx]
            val pIn = pixels[rowOffset + addIdx]
            rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
            gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
            bSum += (pIn and 0xFF) - (pOut and 0xFF)
        }
        System.arraycopy(tmp, 0, pixels, rowOffset, w)
    }
}

private fun boxBlurVertical(pixels: IntArray, w: Int, h: Int, radius: Int) {
    val tmp = IntArray(h)
    val window = radius * 2 + 1
    for (x in 0 until w) {
        var rSum = 0
        var gSum = 0
        var bSum = 0
        for (i in -radius..radius) {
            val px = pixels[i.coerceIn(0, h - 1) * w + x]
            rSum += (px ushr 16) and 0xFF
            gSum += (px ushr 8) and 0xFF
            bSum += px and 0xFF
        }
        for (y in 0 until h) {
            tmp[y] = (0xFF shl 24) or ((rSum / window) shl 16) or ((gSum / window) shl 8) or (bSum / window)
            val removeIdx = (y - radius).coerceIn(0, h - 1)
            val addIdx = (y + radius + 1).coerceIn(0, h - 1)
            val pOut = pixels[removeIdx * w + x]
            val pIn = pixels[addIdx * w + x]
            rSum += ((pIn ushr 16) and 0xFF) - ((pOut ushr 16) and 0xFF)
            gSum += ((pIn ushr 8) and 0xFF) - ((pOut ushr 8) and 0xFF)
            bSum += (pIn and 0xFF) - (pOut and 0xFF)
        }
        for (y in 0 until h) {
            pixels[y * w + x] = tmp[y]
        }
    }
}
