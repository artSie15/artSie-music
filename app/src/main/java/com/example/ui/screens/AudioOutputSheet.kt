package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.SurroundSound
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.AudioPipelineState
import com.example.playback.DetectedOutputDevice
import com.example.ui.components.LiquidGlassCard

@Composable
fun AudioOutputBottomSheet(
    availableOutputs: List<DetectedOutputDevice>,
    activeOutput: DetectedOutputDevice,
    pipelineState: AudioPipelineState,
    volumePercent: Int,
    spatialAudioEnabled: Boolean,
    onSelectOutput: (DetectedOutputDevice) -> Unit,
    onOpenCastPicker: () -> Unit,
    onOpenListenTogether: () -> Unit,
    onToggleSpatialAudio: () -> Unit,
    onSetVolumePercent: (Int) -> Unit,
    onOpenAudioPipeline: () -> Unit,
    onDismiss: () -> Unit,
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    accentTint: Color? = null,
    reduceAnimation: Boolean = false
) {
    BackHandler(onBack = onDismiss)

    val accent = accentTint ?: MaterialTheme.colorScheme.primary
    val accentGlow = lerp(accent, Color.White, 0.22f)

    val displayDevices = remember(availableOutputs, activeOutput) {
        val list = availableOutputs.toMutableList()
        if (list.none { it.id == "speaker_builtin" }) {
            list.add(
                0,
                DetectedOutputDevice(
                    id = "speaker_builtin",
                    name = "This phone",
                    typeLabel = "Internal DAC",
                    isUsbDac = false,
                    maxSampleRateHz = 48000,
                    maxBitDepth = 24,
                    supportsBitPerfectDirect = false
                )
            )
        }
        // Keep phone speaker first, then connected headphones/BT/USB DACs
        list.sortedBy {
            when {
                it.id == "speaker_builtin" -> 0
                it.typeLabel.contains("Wired", ignoreCase = true) -> 1
                it.isUsbDac -> 2
                else -> 3
            }
        }
    }

    val pcmSummary = remember(pipelineState) {
        val bits = pipelineState.activeBitDepth.takeIf { it > 0 } ?: 16
        val rate = pipelineState.dspSampleRate.ifBlank { "44.1 kHz" }
        "$bits-bit PCM • $rate"
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.36f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        LiquidGlassCard(
            cornerRadius = 28.dp,
            backdropLayer = backdropLayer,
            backdropCoordsProvider = backdropCoordsProvider,
            blurRadiusDp = 4.6.dp,
            fallbackBlurRadiusDp = 6.dp,
            waveAmpDp = 1.9.dp,
            accentTint = accent,
            isLightOverride = false,
            reduceAnimation = reduceAnimation,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("audio_output_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Centered grabber pill
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(top = 2.dp, bottom = 6.dp)
                        .size(width = 36.dp, height = 4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.32f))
                )

                Text(
                    text = stringResource(R.string.audio_output_title),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 20.sp
                    ),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
                )

                // Output device rows
                displayDevices.forEach { device ->
                    val isSelected = device.id == activeOutput.id
                    val displayName = when {
                        device.id == "speaker_builtin" -> stringResource(R.string.audio_output_this_phone)
                        device.typeLabel.contains("Wired", ignoreCase = true) &&
                            (device.name.equals("Wired Headphones", ignoreCase = true) || device.name.isBlank()) ->
                            stringResource(R.string.audio_output_wired_headphones)
                        else -> device.name
                    }
                    val icon = when {
                        device.id == "speaker_builtin" -> Icons.Filled.Smartphone
                        device.isUsbDac -> Icons.Filled.Usb
                        device.typeLabel.contains("Wired", ignoreCase = true) -> Icons.Filled.Headphones
                        else -> Icons.Filled.BluetoothAudio
                    }
                    OutputSheetRow(
                        icon = icon,
                        title = displayName,
                        subtitle = if (isSelected) stringResource(R.string.audio_output_playing_here) else null,
                        selected = isSelected,
                        accentColor = accent,
                        accentGlow = accentGlow,
                        trailingCheck = isSelected,
                        trailingChevron = false,
                        testTag = "audio_output_device_${device.id}",
                        onClick = { onSelectOutput(device) }
                    )
                }

                // Cast
                OutputSheetRow(
                    icon = Icons.Filled.Cast,
                    title = stringResource(R.string.audio_output_cast_title),
                    subtitle = stringResource(R.string.audio_output_cast_subtitle),
                    selected = false,
                    accentColor = accent,
                    accentGlow = accentGlow,
                    trailingCheck = false,
                    trailingChevron = true,
                    mutedLook = true,
                    testTag = "audio_output_cast_btn",
                    onClick = onOpenCastPicker
                )

                // Listen together
                OutputSheetRow(
                    icon = Icons.Filled.Groups,
                    title = stringResource(R.string.audio_output_listen_together_title),
                    subtitle = stringResource(R.string.audio_output_listen_together_subtitle),
                    selected = false,
                    accentColor = accent,
                    accentGlow = accentGlow,
                    trailingCheck = false,
                    trailingChevron = true,
                    testTag = "audio_output_listen_together_btn",
                    onClick = onOpenListenTogether
                )

                // Spatial audio
                OutputSheetRow(
                    icon = Icons.Filled.SurroundSound,
                    title = stringResource(R.string.audio_output_spatial_title),
                    subtitle = if (spatialAudioEnabled) {
                        stringResource(R.string.audio_output_spatial_on_subtitle)
                    } else {
                        stringResource(R.string.audio_output_spatial_subtitle)
                    },
                    selected = spatialAudioEnabled,
                    accentColor = accent,
                    accentGlow = accentGlow,
                    trailingCheck = spatialAudioEnabled,
                    trailingChevron = !spatialAudioEnabled,
                    testTag = "audio_output_spatial_btn",
                    onClick = onToggleSpatialAudio
                )

                // Volume slider card
                Surface(
                    color = Color.White.copy(alpha = 0.09f),
                    shape = RoundedCornerShape(18.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
                            contentDescription = stringResource(R.string.cd_volume),
                            tint = Color.White.copy(alpha = 0.88f),
                            modifier = Modifier.size(20.dp)
                        )
                        Slider(
                            value = volumePercent.coerceIn(0, 100).toFloat(),
                            onValueChange = { onSetVolumePercent(it.toInt()) },
                            valueRange = 0f..100f,
                            colors = SliderDefaults.colors(
                                thumbColor = Color.White,
                                activeTrackColor = accent,
                                inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("audio_output_volume_slider")
                        )
                    }
                }

                // Audio Pipeline entry row
                OutputSheetRow(
                    icon = Icons.Filled.GraphicEq,
                    title = stringResource(R.string.audio_pipeline_title),
                    subtitle = pcmSummary,
                    selected = false,
                    accentColor = accent,
                    accentGlow = accentGlow,
                    trailingCheck = false,
                    trailingChevron = true,
                    testTag = "audio_output_pipeline_btn",
                    onClick = onOpenAudioPipeline
                )

                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun OutputSheetRow(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    selected: Boolean,
    accentColor: Color,
    accentGlow: Color,
    trailingCheck: Boolean,
    trailingChevron: Boolean,
    mutedLook: Boolean = false,
    testTag: String,
    onClick: () -> Unit
) {
    val containerColor = if (selected) {
        accentColor.copy(alpha = 0.20f)
    } else {
        Color.White.copy(alpha = 0.07f)
    }
    val border = if (selected) {
        BorderStroke(1.dp, accentColor.copy(alpha = 0.48f))
    } else {
        BorderStroke(0.5.dp, Color.White.copy(alpha = 0.08f))
    }
    val iconBgColor = if (selected) {
        accentColor.copy(alpha = 0.28f)
    } else {
        Color.White.copy(alpha = 0.08f)
    }
    val contentAlpha = if (mutedLook && !selected) 0.56f else 1f

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(18.dp),
        border = border,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(iconBgColor),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = if (selected) accentGlow else Color.White.copy(alpha = 0.84f * contentAlpha),
                    modifier = Modifier.size(20.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    ),
                    color = Color.White.copy(alpha = contentAlpha),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                        color = if (selected) {
                            accentGlow.copy(alpha = 0.86f)
                        } else {
                            Color.White.copy(alpha = 0.62f * contentAlpha)
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (trailingCheck) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = stringResource(R.string.cd_selected),
                    tint = accentGlow,
                    modifier = Modifier.size(20.dp)
                )
            } else if (trailingChevron) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = 0.48f * contentAlpha),
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}
