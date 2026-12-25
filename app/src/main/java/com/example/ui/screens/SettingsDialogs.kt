package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.model.NowPlayingSkin
import com.example.data.model.SpeakerDesign
import com.example.data.model.ThemeMode
import com.example.data.model.UserPreferences
import com.example.data.model.VinylFinish
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.WallpaperBackgroundLayer
import com.example.ui.theme.CustomColorRole
import com.example.ui.theme.LocalThemePalette
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NowPlayingSkinSettingsDialog(
    prefs: UserPreferences,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onOpenVinylPreview: () -> Unit,
    onOpenSpeakerPreview: () -> Unit,
    onDismiss: () -> Unit
) {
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
                .heightIn(max = 720.dp)
                .testTag("now_playing_skin_settings_modal")
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Album, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Now Playing Skin & Vinyl",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    Text(
                        "Now Playing Skin",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NowPlayingSkin.entries.forEach { skin ->
                            FilterChip(
                                selected = prefs.nowPlayingSkin == skin,
                                onClick = { onUpdatePrefs { it.copy(nowPlayingSkin = skin) } },
                                label = { Text(skin.label) }
                            )
                        }
                    }

                    val blendEffectsEnabled = !prefs.disableBlendEffects
                    Text(
                        text = stringResource(R.string.settings_np_bg_section_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    DialogSwitchRow(
                        title = stringResource(R.string.settings_dynamic_cover_color_bg_title),
                        subtitle = stringResource(R.string.settings_dynamic_cover_color_bg_subtitle),
                        checked = prefs.dynamicCoverColorBgEnabled,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(dynamicCoverColorBgEnabled = v) } },
                        modifier = Modifier.testTag("settings_dynamic_cover_color_bg_switch")
                    )
                    DialogSwitchRow(
                        title = stringResource(R.string.settings_np_bg_blur_title),
                        subtitle = stringResource(R.string.settings_np_bg_blur_subtitle),
                        checked = prefs.nowPlayingBgBlurEnabled,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(nowPlayingBgBlurEnabled = v) } },
                        modifier = Modifier.testTag("settings_now_playing_bg_blur_switch")
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.settings_np_bg_blur_amount),
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (blendEffectsEnabled && prefs.nowPlayingBgBlurEnabled) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f)
                                }
                            )
                            Text(
                                text = stringResource(
                                    R.string.settings_np_bg_blur_value,
                                    prefs.nowPlayingBgBlurDp.roundToInt()
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = if (blendEffectsEnabled && prefs.nowPlayingBgBlurEnabled) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                                }
                            )
                        }
                        Slider(
                            value = prefs.nowPlayingBgBlurDp.coerceIn(0f, 36f),
                            onValueChange = { blur -> onUpdatePrefs { it.copy(nowPlayingBgBlurDp = blur) } },
                            valueRange = 0f..36f,
                            enabled = blendEffectsEnabled && prefs.nowPlayingBgBlurEnabled,
                            modifier = Modifier.testTag("settings_now_playing_bg_blur_slider")
                        )
                    }
                    if (!blendEffectsEnabled) {
                        Text(
                            text = stringResource(R.string.settings_np_bg_blend_disabled_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Text(
                        text = stringResource(R.string.settings_np_controls_section_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    DialogSwitchRow(
                        title = stringResource(R.string.settings_np_volume_slider_title),
                        subtitle = stringResource(R.string.settings_np_volume_slider_subtitle),
                        checked = prefs.showNowPlayingVolumeSlider,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(showNowPlayingVolumeSlider = v) } },
                        modifier = Modifier.testTag("settings_now_playing_volume_slider_switch")
                    )

                    Text(
                        "Vinyl Finish",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        VinylFinish.entries.forEach { finish ->
                            FilterChip(
                                selected = prefs.vinylFinish == finish,
                                onClick = { onUpdatePrefs { it.copy(vinylFinish = finish) } },
                                label = { Text(finish.label) }
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenVinylPreview,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("settings_open_vinyl_appearance_button")
                    ) {
                        Icon(Icons.Filled.Album, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Vinyl Appearance Preview")
                    }

                    DialogSwitchRow(
                        title = "Vinyl Landscape Full-Disc Mode",
                        subtitle = "Show complete rotating platter instead of cropped disc in landscape",
                        checked = prefs.vinylLandscapeFullDisc,
                        onCheckedChange = { v -> onUpdatePrefs { it.copy(vinylLandscapeFullDisc = v) } }
                    )

                    Text(
                        text = stringResource(R.string.layout_picker_speaker_design),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpeakerDesign.entries.forEach { design ->
                            FilterChip(
                                selected = prefs.speakerDesign == design,
                                onClick = { onUpdatePrefs { it.copy(speakerDesign = design) } },
                                label = { Text(design.label) },
                                modifier = Modifier.testTag("settings_speaker_design_${design.name.lowercase()}")
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onOpenSpeakerPreview,
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("settings_open_speaker_appearance_button")
                    ) {
                        Icon(Icons.Filled.Speaker, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Open Speaker Design Preview")
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("now_playing_skin_settings_done_button")
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun WallpaperSettingsDialog(
    prefs: UserPreferences,
    onPickWallpaper: () -> Unit,
    onRemoveWallpaper: () -> Unit,
    onResetDefaultWallpaper: () -> Unit,
    onBlurChange: (Float) -> Unit,
    onDimChange: (Float) -> Unit,
    onDismiss: () -> Unit
) {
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
                .heightIn(max = 720.dp)
                .testTag("wallpaper_settings_modal")
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 20.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Filled.Wallpaper, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Background Wallpaper",
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(152.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                RoundedCornerShape(16.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        WallpaperBackgroundLayer(
                            enabled = prefs.wallpaperEnabled,
                            customWallpaperPath = prefs.customWallpaperPath,
                            blurDp = prefs.wallpaperBlurDp,
                            dimAlpha = prefs.wallpaperDimAlpha,
                            modifier = Modifier.fillMaxSize()
                        )
                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = when {
                                    !prefs.wallpaperEnabled -> "Wallpaper Removed"
                                    !prefs.customWallpaperPath.isNullOrBlank() -> "Custom Wallpaper"
                                    else -> "Default Wallpaper"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = if (prefs.wallpaperEnabled) Color.White else MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = if (prefs.wallpaperEnabled) {
                                    "Blur ${prefs.wallpaperBlurDp.roundToInt()} dp • Dim ${(prefs.wallpaperDimAlpha * 100f).roundToInt()}%"
                                } else {
                                    "Using solid theme background"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (prefs.wallpaperEnabled) Color.White.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onPickWallpaper,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("wallpaper_choose_button")
                        ) {
                            Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Choose", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = onRemoveWallpaper,
                            enabled = prefs.wallpaperEnabled,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .testTag("wallpaper_remove_button")
                        ) {
                            Icon(Icons.Filled.HideImage, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Remove", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }

                    if (!prefs.wallpaperEnabled || !prefs.customWallpaperPath.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = onResetDefaultWallpaper,
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("wallpaper_reset_default_button")
                        ) {
                            Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Use Default Wallpaper")
                        }
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Blur", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "${prefs.wallpaperBlurDp.roundToInt()} dp",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = prefs.wallpaperBlurDp.coerceIn(0f, 30f),
                            onValueChange = onBlurChange,
                            valueRange = 0f..30f,
                            enabled = prefs.wallpaperEnabled,
                            modifier = Modifier.testTag("wallpaper_blur_slider")
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Dim", style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = "${(prefs.wallpaperDimAlpha * 100f).roundToInt()}%",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Slider(
                            value = prefs.wallpaperDimAlpha.coerceIn(0f, 0.85f),
                            onValueChange = onDimChange,
                            valueRange = 0f..0.85f,
                            enabled = prefs.wallpaperEnabled,
                            modifier = Modifier.testTag("wallpaper_dim_slider")
                        )
                    }

                    Text(
                        text = "Wallpaper applies across tabs and browse views, while Now Playing keeps its dedicated album art skins.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("wallpaper_modal_done_button")
                        ) {
                            Text("Done")
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PresetsAndPalettePicker(
    selectedMode: ThemeMode,
    onSelectMode: (ThemeMode) -> Unit,
    onEditColor: (CustomColorRole) -> Unit
) {
    val palette = LocalThemePalette.current
    val isCustomSelected = selectedMode == ThemeMode.CUSTOM
    Surface(
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("presets_palette_panel")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "PRESETS & PALETTE",
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 1.1.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    val isSelected = mode == selectedMode
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .defaultMinSize(minHeight = 40.dp)
                            .clip(CircleShape)
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f) else Color.Transparent
                            )
                            .border(
                                width = if (isSelected) 1.8.dp else 1.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                shape = CircleShape
                            )
                            .clickable { onSelectMode(mode) }
                            .padding(horizontal = 16.dp, vertical = 9.dp)
                            .testTag("theme_preset_${mode.name.lowercase()}")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (mode == ThemeMode.CUSTOM) {
                                Icon(
                                    imageVector = Icons.Filled.Palette,
                                    contentDescription = null,
                                    tint = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                ),
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            HorizontalDivider(
                thickness = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PalettePreviewSwatch(
                    label = "BG",
                    swatch = palette.bg,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface
                )
                PalettePreviewSwatch(
                    label = "Card",
                    swatch = palette.card,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface
                )
                PaletteSwatchToken(
                    role = CustomColorRole.TEXT,
                    swatch = palette.text,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    highlightEditable = isCustomSelected,
                    onClick = { onEditColor(CustomColorRole.TEXT) }
                )
                PaletteSwatchToken(
                    role = CustomColorRole.ACCENT,
                    swatch = palette.accent,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    highlightEditable = isCustomSelected,
                    onClick = { onEditColor(CustomColorRole.ACCENT) }
                )
                PaletteSwatchToken(
                    role = CustomColorRole.TEAL,
                    swatch = palette.teal,
                    outline = MaterialTheme.colorScheme.outline,
                    textColor = MaterialTheme.colorScheme.onSurface,
                    highlightEditable = isCustomSelected,
                    onClick = { onEditColor(CustomColorRole.TEAL) }
                )
            }

            Text(
                text = stringResource(
                    if (isCustomSelected) R.string.theme_palette_custom_hint else R.string.theme_palette_edit_hint
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PaletteSwatchToken(
    role: CustomColorRole,
    swatch: Color,
    outline: Color,
    textColor: Color,
    highlightEditable: Boolean,
    onClick: () -> Unit
) {
    val editDescription = stringResource(R.string.cd_edit_color_swatch, role.label)
    val pillBorder = if (highlightEditable) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    } else {
        outline.copy(alpha = 0.35f)
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, pillBorder, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
            .semantics {
                contentDescription = editDescription
                this.role = Role.Button
            }
            .testTag("palette_swatch_${role.name.lowercase()}")
    ) {
        Text(
            text = role.label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = textColor
        )
        Box(
            modifier = Modifier
                .size(width = 28.dp, height = 22.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(1.dp, outline.copy(alpha = 0.85f), RoundedCornerShape(7.dp))
                .padding(2.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(swatch)
        )
        if (highlightEditable) {
            Icon(
                imageVector = Icons.Filled.Edit,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@Composable
private fun PalettePreviewSwatch(
    label: String,
    swatch: Color,
    outline: Color,
    textColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
            color = textColor
        )
        Box(
            modifier = Modifier
                .size(width = 26.dp, height = 22.dp)
                .clip(RoundedCornerShape(7.dp))
                .border(1.dp, outline.copy(alpha = 0.85f), RoundedCornerShape(7.dp))
                .padding(2.dp)
                .clip(RoundedCornerShape(5.dp))
                .background(swatch)
        )
    }
}

@Composable
private fun DialogSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
