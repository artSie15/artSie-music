package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.EqualizerPreset
import com.example.data.model.UserPreferences
import com.example.ui.theme.themeGradientBorderStroke
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private const val EQ_MIN_DB = -12f
private const val EQ_MAX_DB = 12f
private const val EQ_SPAN_DB = EQ_MAX_DB - EQ_MIN_DB
private const val KNOB_START_ANGLE_DEG = 135f
private const val KNOB_SWEEP_ANGLE_DEG = 270f

@Composable
internal fun SystemSoundEffectsToggleRow(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val teal = MaterialTheme.colorScheme.primary
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp)
            .testTag("eq_system_fx_row"),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = stringResource(R.string.eq_system_fx_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.eq_system_fx_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(14.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = teal,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                uncheckedTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                uncheckedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
            ),
            modifier = Modifier.testTag("eq_system_fx_switch")
        )
    }
}

/**
 * Transparent 11-column vertical graphic equalizer (PRE + 10 ISO bands) modeled after
 * the reference layout with no opaque background fill so the wallpaper shows through behind it.
 */
@Composable
internal fun VerticalEqualizerGraphicPanel(
    preampDb: Float,
    bandGainsDb: List<Float>,
    enabled: Boolean,
    onPreampChange: (Float) -> Unit,
    onBandChange: (Int, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val teal = MaterialTheme.colorScheme.primary
    val borderStroke = themeGradientBorderStroke(alpha = if (enabled) 0.72f else 0.30f)
    val gridLineColor = onSurface.copy(alpha = if (enabled) 0.15f else 0.08f)
    val preLabel = stringResource(R.string.eq_preamp_short)
    val bandLabels = EqualizerPreset.shortBandLabels

    Surface(
        color = Color.Transparent,
        border = borderStroke,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.42f)
            .testTag("eq_vertical_panel")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp)
        ) {
            // Top numeric dB readouts aligned with each column
            Row(modifier = Modifier.fillMaxWidth()) {
                EqValueLabel(
                    valueDb = preampDb,
                    isActive = enabled && abs(preampDb) > 0.05f,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                for (i in 0 until 10) {
                    val g = bandGainsDb.getOrElse(i) { 0f }
                    EqValueLabel(
                        valueDb = g,
                        isActive = enabled && abs(g) > 0.05f,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Vertical sliders row with shared subtle grid lines behind the 10 ISO bands
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(178.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val totalCols = 11f
                    val colW = (size.width - 6.dp.toPx()) / totalCols
                    val dividerX = colW + 3.dp.toPx()
                    val vPad = 14.dp.toPx()
                    val usableH = (size.height - vPad * 2f).coerceAtLeast(1f)
                    val topY = vPad
                    val midY = vPad + usableH * 0.5f
                    val botY = vPad + usableH

                    // Thin vertical separator between PRE and 31 Hz
                    drawLine(
                        color = gridLineColor.copy(alpha = (gridLineColor.alpha * 1.4f).coerceAtMost(0.35f)),
                        start = Offset(dividerX, topY - 4.dp.toPx()),
                        end = Offset(dividerX, botY + 4.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )

                    // Horizontal reference grid lines (+12, 0, -12) across the 10 EQ bands
                    val startX = dividerX + 2.dp.toPx()
                    val endX = size.width - 2.dp.toPx()
                    drawLine(
                        color = gridLineColor,
                        start = Offset(startX, topY),
                        end = Offset(endX, topY),
                        strokeWidth = 0.8.dp.toPx()
                    )
                    drawLine(
                        color = gridLineColor.copy(alpha = (gridLineColor.alpha * 1.35f).coerceAtMost(0.35f)),
                        start = Offset(startX, midY),
                        end = Offset(endX, midY),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = gridLineColor,
                        start = Offset(startX, botY),
                        end = Offset(endX, botY),
                        strokeWidth = 0.8.dp.toPx()
                    )
                }

                Row(modifier = Modifier.fillMaxSize()) {
                    VerticalEqFader(
                        valueDb = preampDb,
                        enabled = enabled,
                        isPreamp = true,
                        accentColor = teal,
                        onSurfaceColor = onSurface,
                        contentDescriptionLabel = "Preamp ${formatKnobDb(preampDb)}",
                        onValueChange = onPreampChange,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .testTag("eq_preamp_slider")
                    )
                    Spacer(Modifier.width(6.dp))
                    for (i in 0 until 10) {
                        val g = bandGainsDb.getOrElse(i) { 0f }
                        val freqLabel = EqualizerPreset.bandLabels.getOrElse(i) { "${i + 1}" }
                        VerticalEqFader(
                            valueDb = g,
                            enabled = enabled,
                            isPreamp = false,
                            accentColor = teal,
                            onSurfaceColor = onSurface,
                            contentDescriptionLabel = "$freqLabel ${formatKnobDb(g)}",
                            onValueChange = { next -> onBandChange(i, next) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("eq_band_slider_$i")
                        )
                    }
                }
            }

            Spacer(Modifier.height(6.dp))

            // Bottom frequency labels
            Row(modifier = Modifier.fillMaxWidth()) {
                EqFreqLabel(text = preLabel, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                for (i in 0 until 10) {
                    EqFreqLabel(
                        text = bandLabels.getOrElse(i) { "" },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun EqValueLabel(
    valueDb: Float,
    isActive: Boolean,
    modifier: Modifier = Modifier
) {
    val safe = if (abs(valueDb) < 0.05f) 0f else valueDb
    val text = when {
        abs(safe) < 0.05f -> "0"
        abs(safe - safe.roundToInt()) < 0.05f -> {
            val n = safe.roundToInt()
            if (n > 0) "+$n" else "$n"
        }
        else -> {
            if (safe > 0f) String.format(Locale.US, "+%.0f", safe)
            else String.format(Locale.US, "%.0f", safe)
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium
        ),
        color = if (isActive) {
            MaterialTheme.colorScheme.secondary
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
        },
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = modifier
    )
}

@Composable
private fun EqFreqLabel(
    text: String,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            fontWeight = FontWeight.Medium
        ),
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.88f),
        textAlign = TextAlign.Center,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = modifier
    )
}

@Composable
private fun VerticalEqFader(
    valueDb: Float,
    enabled: Boolean,
    isPreamp: Boolean,
    accentColor: Color,
    onSurfaceColor: Color,
    contentDescriptionLabel: String,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val onValueChangeState by rememberUpdatedState(onValueChange)
    val clamped = valueDb.coerceIn(EQ_MIN_DB, EQ_MAX_DB)
    val fraction = ((clamped - EQ_MIN_DB) / EQ_SPAN_DB).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .semantics {
                contentDescription = contentDescriptionLabel
                progressBarRangeInfo = ProgressBarRangeInfo(clamped, EQ_MIN_DB..EQ_MAX_DB)
                setProgress { target ->
                    if (!enabled) return@setProgress false
                    onValueChangeState(snapEqHalfDb(target))
                    true
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onDoubleTap = { onValueChangeState(0f) },
                    onTap = { offset ->
                        val vPad = 14.dp.toPx()
                        val usableH = (size.height - vPad * 2f).coerceAtLeast(1f)
                        val normFromTop = ((offset.y - vPad) / usableH).coerceIn(0f, 1f)
                        val db = EQ_MAX_DB - normFromTop * EQ_SPAN_DB
                        onValueChangeState(snapEqHalfDb(db))
                    }
                )
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val touchSlop = viewConfiguration.touchSlop
                    var started = false
                    var totalDx = 0f
                    var totalDy = 0f
                    val vPad = 14.dp.toPx()
                    val usableH = (size.height - vPad * 2f).coerceAtLeast(1f)

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        val delta = change.positionChange()
                        totalDx += delta.x
                        totalDy += delta.y
                        if (!started) {
                            if (abs(totalDy) > touchSlop * 0.45f && abs(totalDy) >= abs(totalDx) * 0.7f) {
                                started = true
                                change.consume()
                                val normFromTop = ((change.position.y - vPad) / usableH).coerceIn(0f, 1f)
                                onValueChangeState(snapEqHalfDb(EQ_MAX_DB - normFromTop * EQ_SPAN_DB))
                            } else if (abs(totalDx) > touchSlop * 1.4f && abs(totalDx) > abs(totalDy) * 1.8f) {
                                // Yield accidental wide horizontal scroll
                                break
                            }
                        } else {
                            change.consume()
                            val normFromTop = ((change.position.y - vPad) / usableH).coerceIn(0f, 1f)
                            onValueChangeState(snapEqHalfDb(EQ_MAX_DB - normFromTop * EQ_SPAN_DB))
                        }
                    }
                }
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val centerX = w * 0.5f
            val vPad = 14.dp.toPx()
            val usableH = (h - vPad * 2f).coerceAtLeast(1f)
            val trackW = 5.dp.toPx()
            val thumbY = vPad + (1f - fraction) * usableH
            val midY = vPad + usableH * 0.5f

            // Subtle vertical capsule track (see-through over wallpaper)
            drawRoundRect(
                color = onSurfaceColor.copy(alpha = 0.22f),
                topLeft = Offset(centerX - trackW * 0.5f, vPad),
                size = Size(trackW, usableH),
                cornerRadius = CornerRadius(trackW * 0.5f, trackW * 0.5f)
            )

            // Active teal segment from 0 dB center line to current thumb position
            if (abs(clamped) > 0.05f && enabled) {
                val segTop = minOf(midY, thumbY)
                val segH = abs(midY - thumbY)
                if (segH > 1f) {
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.85f),
                        topLeft = Offset(centerX - trackW * 0.5f, segTop),
                        size = Size(trackW, segH),
                        cornerRadius = CornerRadius(trackW * 0.5f, trackW * 0.5f)
                    )
                }
            }

            // Rectangular beveled fader cap matching the reference photo
            val capW = (w * 0.78f).coerceIn(16.dp.toPx(), 24.dp.toPx())
            val capH = 12.dp.toPx()
            val capTop = thumbY - capH * 0.5f
            val capLeft = centerX - capW * 0.5f
            val capRadius = CornerRadius(3.5.dp.toPx(), 3.5.dp.toPx())

            if (isPreamp) {
                // Hollow dark-tinted glass cap with crisp rim matching PRE in the photo reference
                drawRoundRect(
                    color = Color.Black.copy(alpha = 0.34f),
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = capRadius
                )
                drawRoundRect(
                    color = if (abs(clamped) > 0.05f && enabled) {
                        accentColor.copy(alpha = 0.85f)
                    } else {
                        onSurfaceColor.copy(alpha = 0.42f)
                    },
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = capRadius,
                    style = Stroke(width = 1.dp.toPx())
                )
                drawLine(
                    color = if (abs(clamped) > 0.05f && enabled) accentColor else onSurfaceColor.copy(alpha = 0.78f),
                    start = Offset(capLeft + 4.dp.toPx(), thumbY),
                    end = Offset(capLeft + capW - 4.dp.toPx(), thumbY),
                    strokeWidth = 1.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            } else {
                // Translucent light-metallic cap with dark center groove matching the 10 EQ faders
                drawRoundRect(
                    color = onSurfaceColor.copy(alpha = 0.56f),
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = capRadius
                )
                drawRoundRect(
                    color = if (abs(clamped) > 0.05f && enabled) {
                        accentColor.copy(alpha = 0.85f)
                    } else {
                        onSurfaceColor.copy(alpha = 0.25f)
                    },
                    topLeft = Offset(capLeft, capTop),
                    size = Size(capW, capH),
                    cornerRadius = capRadius,
                    style = Stroke(width = 0.8.dp.toPx())
                )
                drawLine(
                    color = Color.Black.copy(alpha = 0.52f),
                    start = Offset(capLeft + 4.dp.toPx(), thumbY),
                    end = Offset(capLeft + capW - 4.dp.toPx(), thumbY),
                    strokeWidth = 1.5.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/**
 * 3-knob row for the app's 3 special audio tone controls (Bass, Mid, Treble)
 * styled as transparent circular arc rotary dials matching the photo reference.
 */
@Composable
internal fun ThreeSpecialAudioKnobsRow(
    prefs: UserPreferences,
    enabled: Boolean,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (enabled) 1f else 0.42f)
            .testTag("special_audio_knobs_row"),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.Top
    ) {
        CircularAudioKnob(
            label = stringResource(R.string.tone_bass),
            valueDb = prefs.toneBassDb,
            enabled = enabled,
            onValueChange = { v -> onUpdatePrefs { it.copy(toneBassDb = snapEqHalfDb(v)) } },
            testTag = "tone_bass_slider",
            modifier = Modifier.weight(1f)
        )
        CircularAudioKnob(
            label = stringResource(R.string.tone_mid),
            valueDb = prefs.toneMidDb,
            enabled = enabled,
            onValueChange = { v -> onUpdatePrefs { it.copy(toneMidDb = snapEqHalfDb(v)) } },
            testTag = "tone_mid_slider",
            modifier = Modifier.weight(1f)
        )
        CircularAudioKnob(
            label = stringResource(R.string.tone_treble),
            valueDb = prefs.toneTrebleDb,
            enabled = enabled,
            onValueChange = { v -> onUpdatePrefs { it.copy(toneTrebleDb = snapEqHalfDb(v)) } },
            testTag = "tone_treble_slider",
            modifier = Modifier.weight(1f)
        )
    }
}

/**
 * Transparent circular rotary dial matching the reference screenshot:
 * - Outer 270° open progress arc (at 0 dB it fills cleanly from bottom-left to 12 o'clock)
 * - Thin inner circle with no background fill so the wallpaper shows through
 * - Inner indicator dot orbiting with the current value
 * - Centered dB value text and label beneath
 */
@Composable
internal fun CircularAudioKnob(
    label: String,
    valueDb: Float,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = EQ_MIN_DB..EQ_MAX_DB
) {
    val onValueChangeState by rememberUpdatedState(onValueChange)
    val teal = MaterialTheme.colorScheme.primary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.001f)
    val clamped = valueDb.coerceIn(valueRange.start, valueRange.endInclusive)
    val fraction = ((clamped - valueRange.start) / span).coerceIn(0f, 1f)
    val formattedValue = formatKnobDb(clamped)

    Column(
        modifier = modifier.padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        BoxWithConstraints(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 104.dp)
                .aspectRatio(1f)
                .semantics {
                    contentDescription = "$label $formattedValue"
                    progressBarRangeInfo = ProgressBarRangeInfo(clamped, valueRange)
                    setProgress { target ->
                        if (!enabled) return@setProgress false
                        onValueChangeState(target.coerceIn(valueRange.start, valueRange.endInclusive))
                        true
                    }
                }
                .pointerInput(enabled, valueRange) {
                    if (!enabled) return@pointerInput
                    detectTapGestures(
                        onDoubleTap = { onValueChangeState(0f) },
                        onTap = { offset ->
                            val center = Offset(size.width * 0.5f, size.height * 0.5f)
                            val frac = knobFractionFromPoint(offset, center) ?: return@detectTapGestures
                            onValueChangeState(valueRange.start + frac * span)
                        }
                    )
                }
                .pointerInput(enabled, valueRange) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val touchSlop = viewConfiguration.touchSlop
                        val center = Offset(size.width * 0.5f, size.height * 0.5f)
                        var active = false
                        var totalDx = 0f
                        var totalDy = 0f

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) break
                            val delta = change.positionChange()
                            totalDx += delta.x
                            totalDy += delta.y
                            if (!active) {
                                if (hypot(totalDx, totalDy) > touchSlop * 0.4f) {
                                    active = true
                                    change.consume()
                                    knobFractionFromPoint(change.position, center)?.let { frac ->
                                        onValueChangeState(valueRange.start + frac * span)
                                    }
                                }
                            } else {
                                change.consume()
                                knobFractionFromPoint(change.position, center)?.let { frac ->
                                    onValueChangeState(valueRange.start + frac * span)
                                }
                            }
                        }
                    }
                }
                .testTag(testTag)
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val strokeW = 7.dp.toPx()
                val arcInset = strokeW * 0.5f + 2.dp.toPx()
                val arcSize = (size.minDimension - arcInset * 2f).coerceAtLeast(1f)
                val arcTopLeft = Offset(
                    (size.width - arcSize) * 0.5f,
                    (size.height - arcSize) * 0.5f
                )

                // Inactive open ring track
                drawArc(
                    color = onSurface.copy(alpha = 0.22f),
                    startAngle = KNOB_START_ANGLE_DEG,
                    sweepAngle = KNOB_SWEEP_ANGLE_DEG,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = Size(arcSize, arcSize),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )

                // Active teal arc fill
                val activeSweep = (KNOB_SWEEP_ANGLE_DEG * fraction).coerceAtLeast(0.5f)
                drawArc(
                    color = teal,
                    startAngle = KNOB_START_ANGLE_DEG,
                    sweepAngle = activeSweep,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = Size(arcSize, arcSize),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )

                // Inner thin circle outline (transparent inside so wallpaper shows through)
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val innerRadius = (arcSize * 0.5f - strokeW * 0.95f - 2.dp.toPx()).coerceAtLeast(1f)
                drawCircle(
                    color = onSurface.copy(alpha = 0.26f),
                    radius = innerRadius,
                    center = center,
                    style = Stroke(width = 1.dp.toPx())
                )

                // Indicator dot near the inner edge pointing to the current angle
                val indicatorDeg = KNOB_START_ANGLE_DEG + KNOB_SWEEP_ANGLE_DEG * fraction
                val indicatorRad = Math.toRadians(indicatorDeg.toDouble())
                val dotOrbitR = (innerRadius - 7.5.dp.toPx()).coerceAtLeast(innerRadius * 0.55f)
                val dotCenter = Offset(
                    x = center.x + (cos(indicatorRad) * dotOrbitR).toFloat(),
                    y = center.y + (sin(indicatorRad) * dotOrbitR).toFloat()
                )
                drawCircle(
                    color = teal,
                    radius = 3.2.dp.toPx(),
                    center = dotCenter
                )
            }

            // Centered numeric dB label inside the transparent dial
            Text(
                text = formattedValue,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                ),
                color = if (abs(clamped) > 0.05f && enabled) {
                    onSurface
                } else {
                    onSurface.copy(alpha = 0.78f)
                },
                maxLines = 1,
                softWrap = false
            )
        }

        Spacer(Modifier.height(4.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
            color = onSurface.copy(alpha = 0.76f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun knobFractionFromPoint(touch: Offset, center: Offset): Float? {
    val dx = touch.x - center.x
    val dy = touch.y - center.y
    if (hypot(dx, dy) < 4f) return null
    var deg = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
    if (deg < 0f) deg += 360f
    // Offset relative to start angle 135° clockwise around the 270° sweep (135° -> 405°/45°)
    var rel = deg - KNOB_START_ANGLE_DEG
    if (rel < 0f) rel += 360f
    if (rel > KNOB_SWEEP_ANGLE_DEG) {
        // Clamp cleanly to the nearest endpoint inside the 90° bottom dead zone
        val distToEnd = rel - KNOB_SWEEP_ANGLE_DEG
        val distToStart = 360f - rel
        return if (distToEnd < distToStart) 1f else 0f
    }
    return (rel / KNOB_SWEEP_ANGLE_DEG).coerceIn(0f, 1f)
}

internal fun snapEqHalfDb(value: Float): Float {
    val snapped = ((value * 2f).roundToInt() / 2f).coerceIn(EQ_MIN_DB, EQ_MAX_DB)
    return if (abs(snapped) < 0.01f) 0f else snapped
}

internal fun formatKnobDb(value: Float): String {
    val safe = if (abs(value) < 0.05f) 0f else value
    return if (abs(safe - safe.roundToInt()) < 0.05f) {
        val n = safe.roundToInt()
        if (n > 0) "+$n dB" else "$n dB"
    } else {
        if (safe > 0f) String.format(Locale.US, "+%.1f dB", safe)
        else String.format(Locale.US, "%.1f dB", safe)
    }
}
