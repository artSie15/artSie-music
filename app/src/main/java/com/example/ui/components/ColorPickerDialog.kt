package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.ui.theme.CustomColorRole
import com.example.ui.theme.colorToOpaqueArgbLong
import kotlin.math.max
import kotlin.math.min

private data class QuickColorOption(val name: String, val color: Color)

private val QuickColorSwatches = listOf(
    QuickColorOption("White", Color(0xFFFFFFFF)),
    QuickColorOption("Warm Cream", Color(0xFFFFF3D6)),
    QuickColorOption("Soft Silver", Color(0xFFCBD5E1)),
    QuickColorOption("Magenta", Color(0xFFF500D0)),
    QuickColorOption("Rose", Color(0xFFFB7185)),
    QuickColorOption("Coral", Color(0xFFFF5A36)),
    QuickColorOption("Amber Gold", Color(0xFFF4B961)),
    QuickColorOption("Emerald", Color(0xFF39D98A)),
    QuickColorOption("Cyan", Color(0xFF00D8FF)),
    QuickColorOption("Sky Blue", Color(0xFF38BDF8)),
    QuickColorOption("Violet", Color(0xFFA855F7)),
    QuickColorOption("Charcoal", Color(0xFF111827))
)

private val HueSpectrumColors = listOf(
    Color(0xFFFF0000),
    Color(0xFFFFFF00),
    Color(0xFF00FF00),
    Color(0xFF00FFFF),
    Color(0xFF0000FF),
    Color(0xFFFF00FF),
    Color(0xFFFF0000)
)

/**
 * Pure Kotlin RGB -> HSV conversion (0..360, 0..1, 0..1) safe in local JVM tests.
 */
fun rgbColorToHsv(color: Color): Triple<Float, Float, Float> {
    val r = color.red.coerceIn(0f, 1f)
    val g = color.green.coerceIn(0f, 1f)
    val b = color.blue.coerceIn(0f, 1f)
    val maxC = max(r, max(g, b))
    val minC = min(r, min(g, b))
    val delta = maxC - minC

    val hue = when {
        delta < 1e-5f -> 0f
        maxC == r -> 60f * (((g - b) / delta) % 6f)
        maxC == g -> 60f * (((b - r) / delta) + 2f)
        else -> 60f * (((r - g) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }

    val sat = if (maxC < 1e-5f) 0f else (delta / maxC).coerceIn(0f, 1f)
    return Triple(hue.coerceIn(0f, 360f), sat, maxC.coerceIn(0f, 1f))
}

/**
 * Formats an opaque Compose [Color] as uppercase `#RRGGBB`.
 */
fun formatHexColor(color: Color): String {
    val rgb = colorToOpaqueArgbLong(color) and 0x00FFFFFFL
    return "#%06X".format(rgb)
}

/**
 * Parses a 6-digit hex color string (with or without leading `#`) into an opaque [Color].
 */
fun parseHexColor(raw: String): Color? {
    val cleaned = raw.trim().removePrefix("#")
    if (cleaned.length != 6) return null
    val rgb = cleaned.toLongOrNull(16) ?: return null
    return Color(rgb or 0xFF000000L)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CustomColorPickerDialog(
    role: CustomColorRole,
    initialColor: Color,
    onDismiss: () -> Unit,
    onConfirm: (Color) -> Unit
) {
    val initialHsv = remember(initialColor) { rgbColorToHsv(initialColor) }
    var hue by remember(initialColor) { mutableFloatStateOf(initialHsv.first) }
    var saturation by remember(initialColor) { mutableFloatStateOf(initialHsv.second) }
    var brightness by remember(initialColor) { mutableFloatStateOf(initialHsv.third) }
    var hexInput by remember(initialColor) { mutableStateOf(formatHexColor(initialColor)) }
    var hexError by remember(initialColor) { mutableStateOf(false) }

    val selectedColor = remember(hue, saturation, brightness) {
        Color.hsv(hue.coerceIn(0f, 360f), saturation.coerceIn(0f, 1f), brightness.coerceIn(0f, 1f))
    }

    fun applyHsv(newH: Float, newS: Float, newV: Float) {
        hue = newH.coerceIn(0f, 360f)
        saturation = newS.coerceIn(0f, 1f)
        brightness = newV.coerceIn(0f, 1f)
        hexInput = formatHexColor(Color.hsv(hue, saturation, brightness))
        hexError = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassCard(
            cornerRadius = 28.dp,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 520.dp)
                .heightIn(max = 760.dp)
                .testTag("custom_color_picker_dialog")
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Palette,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.color_picker_title, role.label),
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                // Live preview strip
                val previewBg = if (role == CustomColorRole.TEXT && selectedColor.luminance() < 0.12f) {
                    Color(0xFFF1F5F9)
                } else {
                    Color(0xFF0C1018)
                }
                val previewOnBg = if (previewBg.luminance() > 0.5f) Color(0xFF0B111E) else Color.White
                val onSelected = if (selectedColor.luminance() > 0.48f) Color(0xFF0B111E) else Color.White
                Surface(
                    color = previewBg,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        when (role) {
                            CustomColorRole.TEXT -> {
                                Text(
                                    text = stringResource(R.string.color_picker_preview_text),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = selectedColor
                                )
                            }
                            CustomColorRole.ACCENT -> {
                                Surface(color = selectedColor, shape = CircleShape) {
                                    Text(
                                        text = stringResource(R.string.color_picker_preview_accent),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = onSelected,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                    )
                                }
                            }
                            CustomColorRole.TEAL -> {
                                Surface(
                                    color = selectedColor.copy(alpha = 0.22f),
                                    shape = RoundedCornerShape(8.dp),
                                    border = BorderStroke(1.dp, selectedColor.copy(alpha = 0.7f))
                                ) {
                                    Text(
                                        text = stringResource(R.string.color_picker_preview_teal),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = selectedColor,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = formatHexColor(selectedColor),
                                style = MaterialTheme.typography.labelMedium,
                                color = previewOnBg.copy(alpha = 0.85f)
                            )
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(selectedColor)
                                    .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape)
                            )
                        }
                    }
                }

                // 2D Saturation / Brightness canvas
                SaturationValuePanel(
                    hue = hue,
                    saturation = saturation,
                    brightness = brightness,
                    onChange = { s, v -> applyHsv(hue, s, v) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(176.dp)
                        .testTag("color_picker_sv_panel")
                )

                // Hue spectrum bar inside a 48dp touch area
                HueSliderBar(
                    hue = hue,
                    onChange = { h -> applyHsv(h, saturation, brightness) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("color_picker_hue_bar")
                )

                // Hex text input
                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { next ->
                        val filtered = next.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(7)
                        hexInput = filtered
                        val parsed = parseHexColor(filtered)
                        if (parsed != null) {
                            val (h, s, v) = rgbColorToHsv(parsed)
                            hue = h
                            saturation = s
                            brightness = v
                            hexError = false
                        } else {
                            hexError = filtered.isNotEmpty()
                        }
                    },
                    label = { Text(stringResource(R.string.color_picker_hex_label)) },
                    isError = hexError,
                    supportingText = if (hexError) {
                        { Text(stringResource(R.string.color_picker_hex_error)) }
                    } else null,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("color_picker_hex_input")
                )

                // Quick swatches
                Text(
                    text = stringResource(R.string.color_picker_quick_swatches),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val selectedHex = formatHexColor(selectedColor)
                    QuickColorSwatches.forEach { option ->
                        val isMatch = formatHexColor(option.color) == selectedHex
                        val cd = stringResource(R.string.cd_quick_color_swatch, option.name)
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(34.dp)
                                .clip(CircleShape)
                                .clickable {
                                    val (h, s, v) = rgbColorToHsv(option.color)
                                    applyHsv(h, s, v)
                                }
                                .semantics {
                                    contentDescription = cd
                                    this.role = Role.Button
                                }
                                .testTag("color_picker_swatch_${option.name.lowercase().replace(' ', '_')}")
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (isMatch) 30.dp else 26.dp)
                                    .clip(CircleShape)
                                    .background(option.color)
                                    .border(
                                        width = if (isMatch) 2.5.dp else 1.dp,
                                        color = if (isMatch) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.75f),
                                        shape = CircleShape
                                    )
                            )
                        }
                    }
                }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("color_picker_cancel_button")
                        ) {
                            Text(stringResource(R.string.color_picker_cancel))
                        }
                        Spacer(Modifier.width(8.dp))
                        Button(
                            onClick = { onConfirm(selectedColor) },
                            enabled = !hexError,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("color_picker_apply_button")
                        ) {
                            Text(stringResource(R.string.color_picker_apply))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SaturationValuePanel(
    hue: Float,
    saturation: Float,
    brightness: Float,
    onChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val hueColor = Color.hsv(hue.coerceIn(0f, 360f), 1f, 1f)
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    val currentOnChange by rememberUpdatedState(onChange)
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, outlineColor, RoundedCornerShape(14.dp))
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val w = size.width.coerceAtLeast(1).toFloat()
                    val h = size.height.coerceAtLeast(1).toFloat()
                    currentOnChange(
                        (down.position.x / w).coerceIn(0f, 1f),
                        (1f - down.position.y / h).coerceIn(0f, 1f)
                    )
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        currentOnChange(
                            (change.position.x / w).coerceIn(0f, 1f),
                            (1f - change.position.y / h).coerceIn(0f, 1f)
                        )
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawRect(brush = Brush.horizontalGradient(listOf(Color.White, hueColor)))
            drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            val cx = (saturation.coerceIn(0f, 1f)) * size.width
            val cy = (1f - brightness.coerceIn(0f, 1f)) * size.height
            drawCircle(
                color = Color.Black.copy(alpha = 0.65f),
                radius = 11.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 3.dp.toPx())
            )
            drawCircle(
                color = Color.White,
                radius = 9.5.dp.toPx(),
                center = Offset(cx, cy),
                style = Stroke(width = 2.5.dp.toPx())
            )
        }
    }
}

@Composable
private fun HueSliderBar(
    hue: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
    val currentOnChange by rememberUpdatedState(onChange)
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .height(48.dp)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    val w = size.width.coerceAtLeast(1).toFloat()
                    currentOnChange(((down.position.x / w) * 360f).coerceIn(0f, 360f))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        change.consume()
                        currentOnChange(((change.position.x / w) * 360f).coerceIn(0f, 360f))
                    }
                }
            }
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
        ) {
            val radius = size.height * 0.5f
            val trackTop = 4.dp.toPx()
            val trackHeight = (size.height - trackTop * 2f).coerceAtLeast(8f)
            val trackRadius = trackHeight * 0.5f
            drawRoundRect(
                brush = Brush.horizontalGradient(HueSpectrumColors),
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeight),
                cornerRadius = CornerRadius(trackRadius, trackRadius)
            )
            drawRoundRect(
                color = outlineColor,
                topLeft = Offset(0f, trackTop),
                size = Size(size.width, trackHeight),
                cornerRadius = CornerRadius(trackRadius, trackRadius),
                style = Stroke(width = 1.dp.toPx())
            )
            val thumbX = ((hue.coerceIn(0f, 360f) / 360f) * size.width).coerceIn(radius, (size.width - radius).coerceAtLeast(radius))
            val thumbColor = Color.hsv(hue.coerceIn(0f, 360f), 1f, 1f)
            drawCircle(
                color = Color.Black.copy(alpha = 0.45f),
                radius = radius,
                center = Offset(thumbX, size.height * 0.5f)
            )
            drawCircle(
                color = thumbColor,
                radius = radius - 2.dp.toPx(),
                center = Offset(thumbX, size.height * 0.5f)
            )
            drawCircle(
                color = Color.White,
                radius = radius - 1.5.dp.toPx(),
                center = Offset(thumbX, size.height * 0.5f),
                style = Stroke(width = 2.5.dp.toPx())
            )
        }
    }
}
