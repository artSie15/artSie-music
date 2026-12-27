package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.example.R
import com.example.data.model.EqualizerPreset
import com.example.data.model.ReplayGainMode
import com.example.data.model.UserPreferences
import com.example.ui.components.WallpaperBackgroundLayer
import com.example.ui.theme.AmbientPalette
import com.example.ui.theme.themeGradientBorderBrush
import com.example.ui.theme.themeGradientBorderStroke
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Thick Material 3 expressive bar slider with vertical indicator thumb, gap split,
 * and trailing end-dot matching the EQ Studio and Playback controls design.
 */
@Composable
fun StudioBarSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    enabled: Boolean = true,
    trackHeight: Dp = 16.dp,
    thumbHeight: Dp = 26.dp,
    contentDescriptionLabel: String? = null
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val inactiveColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f)
    val onValueChangeState by rememberUpdatedState(onValueChange)
    val rangeSpan = (valueRange.endInclusive - valueRange.start).coerceAtLeast(0.0001f)
    val fraction = ((value - valueRange.start) / rangeSpan).coerceIn(0f, 1f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.42f)
            .semantics {
                if (contentDescriptionLabel != null) {
                    contentDescription = contentDescriptionLabel
                }
                progressBarRangeInfo = ProgressBarRangeInfo(value, valueRange)
                setProgress { target ->
                    if (!enabled) return@setProgress false
                    onValueChangeState(target.coerceIn(valueRange.start, valueRange.endInclusive))
                    true
                }
            }
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val f = (offset.x / w).coerceIn(0f, 1f)
                    onValueChangeState(valueRange.start + f * rangeSpan)
                }
            }
            .pointerInput(enabled, valueRange) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val f = (change.position.x / w).coerceIn(0f, 1f)
                    onValueChangeState(valueRange.start + f * rangeSpan)
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(thumbHeight)
        ) {
            val w = size.width
            val h = size.height
            val centerY = h / 2f
            val trkH = trackHeight.toPx().coerceAtMost(h)
            val trkTop = centerY - trkH / 2f
            val cornerR = CornerRadius(trkH / 2f, trkH / 2f)
            val smallCornerR = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx())
            val thumbW = 4.dp.toPx()
            val gap = 5.5.dp.toPx()
            val usableW = (w - thumbW).coerceAtLeast(1f)
            val thumbCenterX = (thumbW / 2f) + fraction * usableW

            // Active left bar
            val activeEnd = (thumbCenterX - thumbW / 2f - gap).coerceAtLeast(0f)
            if (activeEnd > 2f) {
                drawRoundRect(
                    color = activeColor,
                    topLeft = Offset(0f, trkTop),
                    size = Size(activeEnd, trkH),
                    cornerRadius = cornerR
                )
            }

            // Inactive right bar
            val inactiveStart = (thumbCenterX + thumbW / 2f + gap).coerceAtMost(w)
            val inactiveW = (w - inactiveStart).coerceAtLeast(0f)
            if (inactiveW > 2f) {
                drawRoundRect(
                    color = inactiveColor,
                    topLeft = Offset(inactiveStart, trkTop),
                    size = Size(inactiveW, trkH),
                    cornerRadius = cornerR
                )
                // Subtle dot indicator near right end
                val dotR = 2.dp.toPx()
                val dotX = (w - trkH / 2f).coerceAtLeast(inactiveStart + dotR)
                if (dotX < w - dotR && inactiveW > trkH) {
                    drawCircle(
                        color = activeColor.copy(alpha = 0.85f),
                        radius = dotR,
                        center = Offset(dotX, centerY)
                    )
                }
            }

            // Crisp vertical indicator thumb
            drawRoundRect(
                color = activeColor,
                topLeft = Offset(thumbCenterX - thumbW / 2f, 0f),
                size = Size(thumbW, h),
                cornerRadius = smallCornerR
            )
        }
    }
}

@Composable
fun EqualizerAndSpatialSection(
    prefs: UserPreferences,
    onOpenEqStudio: () -> Unit,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    modifier: Modifier = Modifier
) {
    val teal = MaterialTheme.colorScheme.secondary
    val inAppEqEnabled = !prefs.useSystemEqualizer
    val bands = prefs.normalizedEqBands

    // Transparent card with no opaque background fill so the app wallpaper shows right through behind it
    Column(
        modifier = modifier
            .fillMaxWidth()
            .border(
                width = 1.dp,
                brush = themeGradientBorderBrush(),
                shape = RoundedCornerShape(22.dp)
            )
            .padding(horizontal = 16.dp, vertical = 16.dp)
            .testTag("settings_eq_spatial_card"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Header: Equalizer title + quick button to full Equalizer presets & L/R balance view
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .clickable(onClick = onOpenEqStudio)
                .padding(vertical = 2.dp)
                .testTag("eq_summary_row"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.eq_modal_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (inAppEqEnabled) prefs.eqPreset.label else "System",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = teal
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = stringResource(R.string.eq_modal_title),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }

        // System sound effects bypass switch matching reference layout
        SystemSoundEffectsToggleRow(
            checked = prefs.useSystemEqualizer,
            onCheckedChange = { useSys ->
                onUpdatePrefs { it.copy(useSystemEqualizer = useSys) }
            }
        )

        // Show equalizer controls only when system sound effects is off
        AnimatedVisibility(
            visible = inAppEqEnabled,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                // 11-column vertical graphic equalizer (PRE + 10 ISO bands), no background fill
                VerticalEqualizerGraphicPanel(
                    preampDb = prefs.eqPreampDb,
                    bandGainsDb = bands,
                    enabled = inAppEqEnabled,
                    onPreampChange = { nextPre ->
                        onUpdatePrefs { it.copy(eqPreampDb = snapEqHalfDb(nextPre)) }
                    },
                    onBandChange = { idx, next ->
                        val updated = bands.toMutableList().apply { set(idx, snapEqHalfDb(next)) }
                        onUpdatePrefs {
                            it.copy(
                                eqPreset = EqualizerPreset.CUSTOM,
                                eqBandGainsDb = updated
                            )
                        }
                    }
                )

                // 3 circular rotary tone dials (Bass, Mid, Treble) matching the reference layout
                ThreeSpecialAudioKnobsRow(
                    prefs = prefs,
                    enabled = inAppEqEnabled,
                    onUpdatePrefs = onUpdatePrefs
                )

                // Spatial audio toggle retained cleanly with no background fill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            onUpdatePrefs { it.copy(spatialAudioEnabled = !it.spatialAudioEnabled) }
                        }
                        .padding(vertical = 2.dp)
                        .testTag("spatial_audio_row"),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.spatial_audio_title),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                        )
                        Text(
                            text = stringResource(R.string.spatial_audio_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Switch(
                        checked = prefs.spatialAudioEnabled,
                        onCheckedChange = { enabled ->
                            onUpdatePrefs { it.copy(spatialAudioEnabled = enabled) }
                        },
                        modifier = Modifier.testTag("spatial_audio_switch")
                    )
                }
            }
        }
    }
}

@Composable
fun PlaybackSettingsSection(
    prefs: UserPreferences,
    sleepTimerRemainingMs: Long?,
    onOpenSleepTimer: () -> Unit,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeColor = MaterialTheme.colorScheme.primary
    val surfacePillColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f)
    val outlineColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)

    Card(
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = themeGradientBorderStroke(),
        shape = RoundedCornerShape(20.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_playback_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = stringResource(R.string.playback_section_title),
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 1.0.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Crossfade
            Column {
                Text(
                    text = stringResource(R.string.playback_crossfade_label, prefs.crossfadeSeconds),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                )
                StudioBarSlider(
                    value = prefs.crossfadeSeconds.toFloat(),
                    onValueChange = { v ->
                        onUpdatePrefs { it.copy(crossfadeSeconds = v.roundToInt().coerceIn(0, 12)) }
                    },
                    valueRange = 0f..12f,
                    trackHeight = 14.dp,
                    thumbHeight = 24.dp,
                    contentDescriptionLabel = "Crossfade ${prefs.crossfadeSeconds} seconds",
                    modifier = Modifier.testTag("playback_crossfade_slider")
                )
            }

            // Fade on play / pause / skip
            Column {
                Text(
                    text = stringResource(R.string.playback_fade_label, prefs.fadeOnPlayPauseSkipMs),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                )
                StudioBarSlider(
                    value = prefs.fadeOnPlayPauseSkipMs.toFloat(),
                    onValueChange = { v ->
                        val snapped = ((v / 20f).roundToInt() * 20).coerceIn(0, 1000)
                        onUpdatePrefs { it.copy(fadeOnPlayPauseSkipMs = snapped) }
                    },
                    valueRange = 0f..1000f,
                    trackHeight = 14.dp,
                    thumbHeight = 24.dp,
                    contentDescriptionLabel = "Fade on play pause skip ${prefs.fadeOnPlayPauseSkipMs} milliseconds",
                    modifier = Modifier.testTag("playback_fade_slider")
                )
            }

            // Skip silence
            CompactSettingsToggleRow(
                title = stringResource(R.string.playback_skip_silence),
                checked = prefs.skipSilenceEnabled,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(skipSilenceEnabled = v) } },
                testTag = "playback_skip_silence_switch"
            )

            // Loudness normalization
            CompactSettingsToggleRow(
                title = stringResource(R.string.playback_loudness_norm),
                checked = prefs.loudnessNormalizationEnabled,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(loudnessNormalizationEnabled = v) } },
                testTag = "playback_loudness_norm_switch"
            )

            // ReplayGain 4-way pill segmented control
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(R.string.playback_replay_gain),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ReplayGainMode.entries.forEach { mode ->
                        val selected = prefs.replayGainMode == mode
                        Surface(
                            color = if (selected) activeColor else surfacePillColor,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                            border = if (selected) null else BorderStroke(1.dp, outlineColor),
                            onClick = { onUpdatePrefs { it.copy(replayGainMode = mode) } },
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("replay_gain_${mode.name.lowercase()}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(vertical = 11.dp, horizontal = 4.dp)
                            ) {
                                Text(
                                    text = mode.label,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Play resets shuffle (linked to !playKeepsShuffle)
            CompactSettingsToggleRow(
                title = stringResource(R.string.playback_play_resets_shuffle),
                checked = !prefs.playKeepsShuffle,
                onCheckedChange = { reset -> onUpdatePrefs { it.copy(playKeepsShuffle = !reset) } },
                testTag = "playback_play_resets_shuffle_switch"
            )

            // Continue to next album
            CompactSettingsToggleRow(
                title = stringResource(R.string.playback_continue_next_album),
                checked = prefs.continueToNextAlbum,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(continueToNextAlbum = v) } },
                testTag = "playback_continue_next_album_switch"
            )

            // Speed pills row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.playback_speed),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EqualizerPreset.speedPresets.forEach { spd ->
                        val selected = abs(prefs.playbackSpeed - spd) < 0.02f
                        val label = if (spd == 1.0f || spd == 1.5f) {
                            String.format(Locale.US, "%.1fx", spd)
                        } else {
                            String.format(Locale.US, "%.2fx", spd)
                        }
                        Surface(
                            color = if (selected) activeColor else surfacePillColor,
                            contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                            shape = CircleShape,
                            border = if (selected) null else BorderStroke(1.dp, outlineColor),
                            onClick = { onUpdatePrefs { it.copy(playbackSpeed = spd) } },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("playback_speed_${label.replace(".", "_")}")
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                    ),
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            // Sleep timer row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.playback_sleep_timer),
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                )
                val timerActive = sleepTimerRemainingMs != null && sleepTimerRemainingMs > 0L
                val timerLabel = if (timerActive) {
                    formatSleepRemaining(sleepTimerRemainingMs!!)
                } else {
                    stringResource(R.string.playback_sleep_timer_off_set)
                }
                Surface(
                    color = if (timerActive) activeColor else surfacePillColor,
                    contentColor = if (timerActive) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                    shape = CircleShape,
                    border = if (timerActive) null else BorderStroke(1.dp, outlineColor),
                    onClick = onOpenSleepTimer,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("playback_sleep_timer_button")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        if (timerActive) {
                            Icon(
                                imageVector = Icons.Filled.Timer,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = timerLabel,
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
                        )
                    }
                }
            }

            // Fade out before pausing toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        onUpdatePrefs { it.copy(sleepTimerFadeOutEnabled = !it.sleepTimerFadeOutEnabled) }
                    }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.playback_sleep_timer_fade_title),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                    )
                    Text(
                        text = stringResource(R.string.playback_sleep_timer_fade_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.width(12.dp))
                Switch(
                    checked = prefs.sleepTimerFadeOutEnabled,
                    onCheckedChange = { v ->
                        onUpdatePrefs { it.copy(sleepTimerFadeOutEnabled = v) }
                    },
                    modifier = Modifier.testTag("playback_sleep_timer_fade_switch")
                )
            }
        }
    }
}

@Composable
private fun CompactSettingsToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

/**
 * Full-screen Equalizer view matching the photo reference with NO opaque card background
 * so the user's wallpaper is completely see-through behind the controls, vertical faders,
 * and 3 circular rotary tone dials.
 */
@Composable
fun EqualizerStudioDialog(
    prefs: UserPreferences,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onDismiss: () -> Unit,
    dynamicAmbientPalette: AmbientPalette? = null
) {
    val teal = MaterialTheme.colorScheme.secondary
    val onSurface = MaterialTheme.colorScheme.onSurface
    val outlineColor = onSurface.copy(alpha = 0.28f)
    val inAppEqEnabled = !prefs.useSystemEqualizer
    val bands = prefs.normalizedEqBands

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        val dialogView = LocalView.current
        SideEffect {
            val window = (dialogView.parent as? DialogWindowProvider)?.window
            window?.setDimAmount(0f)
            window?.setBackgroundDrawableResource(android.R.color.transparent)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .testTag("equalizer_studio_dialog")
        ) {
            // Render the app's live wallpaper directly behind with zero opaque card overlays
            WallpaperBackgroundLayer(
                enabled = prefs.wallpaperEnabled,
                customWallpaperPath = prefs.customWallpaperPath,
                blurDp = prefs.wallpaperBlurDp,
                dimAlpha = prefs.wallpaperDimAlpha,
                useDynamicArtworkColor = prefs.dynamicArtworkWallpaperEnabled,
                dynamicPalette = dynamicAmbientPalette,
                modifier = Modifier.fillMaxSize()
            )

            CompositionLocalProvider(LocalContentColor provides onSurface) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                ) {
                    // Clean transparent top header matching the photo reference
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.eq_modal_title),
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                            color = onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (inAppEqEnabled) {
                            TextButton(
                                onClick = {
                                    onUpdatePrefs {
                                        it.copy(
                                            eqPreampDb = 0f,
                                            eqPreset = EqualizerPreset.FLAT,
                                            eqBandGainsDb = EqualizerPreset.FLAT.gainsDb.toList(),
                                            toneBassDb = 0f,
                                            toneMidDb = 0f,
                                            toneTrebleDb = 0f,
                                            stereoBalance = 0f
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("eq_reset_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.eq_reset),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = onSurface.copy(alpha = 0.85f)
                                )
                            }
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("eq_modal_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_close_equalizer),
                                tint = onSurface
                            )
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = onSurface.copy(alpha = 0.14f)
                    )

                    // Scrollable transparent Equalizer body
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp)
                    ) {
                        // System sound effects bypass switch
                        SystemSoundEffectsToggleRow(
                            checked = prefs.useSystemEqualizer,
                            onCheckedChange = { useSys ->
                                onUpdatePrefs { it.copy(useSystemEqualizer = useSys) }
                            }
                        )

                        // Show equalizer controls only when system sound effects is off
                        AnimatedVisibility(
                            visible = inAppEqEnabled,
                            enter = fadeIn() + expandVertically(),
                            exit = fadeOut() + shrinkVertically()
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                                // Preset chips row (transparent pills with crisp outline)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    EqualizerPreset.selectablePresets.forEach { preset ->
                                        val selected = prefs.eqPreset == preset
                                        Surface(
                                            color = if (selected) teal else Color.Transparent,
                                            contentColor = if (selected) MaterialTheme.colorScheme.onSecondary else onSurface,
                                            shape = CircleShape,
                                            border = if (selected) null else themeGradientBorderStroke(alpha = 0.50f),
                                            onClick = {
                                                onUpdatePrefs {
                                                    it.copy(
                                                        eqPreset = preset,
                                                        eqBandGainsDb = preset.gainsDb.toList()
                                                    )
                                                }
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("eq_preset_${preset.name.lowercase()}")
                                        ) {
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp)
                                            ) {
                                                Text(
                                                    text = preset.label,
                                                    style = MaterialTheme.typography.labelLarge.copy(
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                                    ),
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }

                                // 11-column vertical graphic equalizer panel (PRE + 10 ISO bands)
                                VerticalEqualizerGraphicPanel(
                                    preampDb = prefs.eqPreampDb,
                                    bandGainsDb = bands,
                                    enabled = true,
                                    onPreampChange = { nextPre ->
                                        onUpdatePrefs { it.copy(eqPreampDb = snapEqHalfDb(nextPre)) }
                                    },
                                    onBandChange = { idx, next ->
                                        val updated = bands.toMutableList().apply { set(idx, snapEqHalfDb(next)) }
                                        onUpdatePrefs {
                                            it.copy(
                                                eqPreset = EqualizerPreset.CUSTOM,
                                                eqBandGainsDb = updated
                                            )
                                        }
                                    }
                                )

                                // 3 circular rotary tone dials (Bass, Mid, Treble)
                                ThreeSpecialAudioKnobsRow(
                                    prefs = prefs,
                                    enabled = true,
                                    onUpdatePrefs = onUpdatePrefs
                                )

                                HorizontalDivider(
                                    thickness = 0.75.dp,
                                    color = onSurface.copy(alpha = 0.14f)
                                )

                                // Spatial Audio toggle
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onUpdatePrefs { it.copy(spatialAudioEnabled = !it.spatialAudioEnabled) }
                                        }
                                        .padding(vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.spatial_audio_title),
                                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium)
                                        )
                                        Text(
                                            text = stringResource(R.string.spatial_audio_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Switch(
                                        checked = prefs.spatialAudioEnabled,
                                        onCheckedChange = { enabled ->
                                            onUpdatePrefs { it.copy(spatialAudioEnabled = enabled) }
                                        }
                                    )
                                }

                                // Stereo L/R Balance Header + Center button
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = stringResource(R.string.eq_balance_header),
                                            style = MaterialTheme.typography.labelMedium.copy(
                                                letterSpacing = 1.0.sp,
                                                fontWeight = FontWeight.SemiBold
                                            ),
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        OutlinedButton(
                                            onClick = { onUpdatePrefs { it.copy(stereoBalance = 0f) } },
                                            shape = CircleShape,
                                            border = themeGradientBorderStroke(alpha = 0.55f),
                                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("eq_balance_center_button")
                                        ) {
                                            Text(
                                                text = stringResource(R.string.eq_balance_center),
                                                style = MaterialTheme.typography.labelLarge
                                            )
                                        }
                                    }

                                    val bal = prefs.stereoBalance.coerceIn(-1f, 1f)
                                    val balanceText = when {
                                        abs(bal) < 0.02f -> stringResource(R.string.eq_balance_centered)
                                        bal < 0f -> stringResource(R.string.eq_balance_left, (abs(bal) * 100f).roundToInt())
                                        else -> stringResource(R.string.eq_balance_right, (bal * 100f).roundToInt())
                                    }
                                    Text(
                                        text = balanceText,
                                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                        color = onSurface
                                    )
                                    StudioBarSlider(
                                        value = bal,
                                        onValueChange = { next ->
                                            val snapped = if (abs(next) < 0.04f) 0f else (next * 20f).roundToInt() / 20f
                                            onUpdatePrefs { it.copy(stereoBalance = snapped.coerceIn(-1f, 1f)) }
                                        },
                                        valueRange = -1f..1f,
                                        trackHeight = 14.dp,
                                        thumbHeight = 24.dp,
                                        contentDescriptionLabel = "Stereo Balance $balanceText",
                                        modifier = Modifier.testTag("eq_stereo_balance_slider")
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider(
                        thickness = 0.75.dp,
                        color = onSurface.copy(alpha = 0.14f)
                    )

                    // Bottom action bar with right-aligned teal OK button matching photo reference
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("eq_ok_button")
                        ) {
                            Text(
                                text = stringResource(R.string.eq_ok),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 0.6.sp
                                ),
                                color = teal
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun SleepTimerDialog(
    sleepTimerRemainingMs: Long?,
    onSelectMinutes: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    val presets = listOf(null, 5, 10, 15, 30, 45, 60, 90)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Filled.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text(stringResource(R.string.playback_sleep_timer_dialog_title))
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("sleep_timer_dialog")
            ) {
                if (sleepTimerRemainingMs != null && sleepTimerRemainingMs > 0L) {
                    Text(
                        text = "Active: ${formatSleepRemaining(sleepTimerRemainingMs)} remaining",
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                presets.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { mins ->
                            val isOffOption = mins == null
                            val isSelected = isOffOption && (sleepTimerRemainingMs == null || sleepTimerRemainingMs <= 0L)
                            OutlinedButton(
                                onClick = {
                                    onSelectMinutes(mins)
                                    onDismiss()
                                },
                                shape = RoundedCornerShape(14.dp),
                                colors = if (isSelected) {
                                    ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                    )
                                } else {
                                    ButtonDefaults.outlinedButtonColors()
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .minimumInteractiveComponentSize()
                                    .testTag("sleep_timer_option_${mins ?: "off"}")
                            ) {
                                Text(
                                    text = if (mins == null) {
                                        stringResource(R.string.playback_sleep_timer_off)
                                    } else {
                                        stringResource(R.string.playback_sleep_timer_minutes, mins)
                                    }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.color_picker_cancel))
            }
        }
    )
}

private fun snapHalfDb(value: Float): Float {
    val snapped = ((value * 2f).roundToInt() / 2f).coerceIn(-12f, 12f)
    return if (abs(snapped) < 0.01f) 0f else snapped
}

private fun formatDbSigned(value: Float): String {
    val safe = if (abs(value) < 0.05f) 0f else value
    return if (safe >= 0f) {
        String.format(Locale.US, "+%.1f dB", safe)
    } else {
        String.format(Locale.US, "%.1f dB", safe)
    }
}

private fun formatDbPlain(value: Float): String {
    val safe = if (abs(value) < 0.05f) 0f else value
    return String.format(Locale.US, "%.1f dB", safe)
}

private fun formatSleepRemaining(remainingMs: Long): String {
    val totalSec = (remainingMs / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}
