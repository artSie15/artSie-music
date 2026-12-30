package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.HideImage
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.MusicOff
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.data.model.AddonServer
import com.example.data.model.DacProfile
import com.example.data.model.DownloadQuality
import com.example.data.model.KeepScreenOnMode
import com.example.data.model.LibraryFastScrollMode
import com.example.data.model.LyricsAnimationStyle
import com.example.data.model.NowPlayingSkin
import com.example.data.model.SecureDnsMode
import com.example.data.model.SpeakerDesign
import com.example.data.model.ThemeMode
import com.example.data.model.UserPreferences
import com.example.data.model.VinylFinish
import com.example.data.remote.SecureDnsResolver
import com.example.ui.components.WallpaperBackgroundLayer
import com.example.ui.theme.AmbientPalette
import com.example.ui.theme.CustomColorRole
import com.example.ui.theme.LocalThemePalette
import com.example.ui.theme.argbLongToOpaqueColor
import com.example.ui.theme.colorToOpaqueArgbLong
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun SettingsSubScreenScaffold(
    title: String,
    subtitle: String? = null,
    onBack: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit
) {
    BackHandler(onBack = onBack)
    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag(testTag),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 148.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "subscreen_header") {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                        text = title,
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 30.sp,
                            lineHeight = 36.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
            }
        }
        content()
    }
}

@Composable
internal fun StreamQualitySettingsScreen(
    title: String,
    subtitle: String,
    selectedQuality: DownloadQuality,
    isNetworkInUse: Boolean,
    onSelectQuality: (DownloadQuality) -> Unit,
    onBack: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    SettingsSubScreenScaffold(
        title = title,
        subtitle = subtitle,
        onBack = onBack,
        testTag = testTag,
        modifier = modifier
    ) {
        if (isNetworkInUse) {
            item(key = "in_use_banner") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(start = 6.dp)
                ) {
                    SettingsInUseBadge()
                    Text(
                        text = stringResource(R.string.settings_stream_quality_active_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        item(key = "quality_options") {
            SettingsGroupedCard {
                DownloadQuality.entries.forEachIndexed { idx, quality ->
                    if (idx > 0) SettingsHairlineDivider(indented = false)
                    val selected = selectedQuality == quality
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clickable(role = Role.RadioButton) { onSelectQuality(quality) }
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                            .testTag("${testTag}_${quality.name.lowercase()}"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = quality.title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = quality.detail,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(
                                    if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)
                                )
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PlaybackCategoryScreen(
    prefs: UserPreferences,
    sleepTimerRemainingMs: Long?,
    onOpenEqStudio: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_playback),
        subtitle = stringResource(R.string.settings_playback_subtitle),
        onBack = onBack,
        testTag = "settings_sub_playback",
        modifier = modifier
    ) {
        item(key = "playback_eq_section") {
            EqualizerAndSpatialSection(
                prefs = prefs,
                onOpenEqStudio = onOpenEqStudio,
                onUpdatePrefs = onUpdatePrefs
            )
        }
        item(key = "playback_controls_section") {
            PlaybackSettingsSection(
                prefs = prefs,
                sleepTimerRemainingMs = sleepTimerRemainingMs,
                onOpenSleepTimer = onOpenSleepTimer,
                onUpdatePrefs = onUpdatePrefs
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ContentPreferencesCategoryScreen(
    prefs: UserPreferences,
    addonServers: List<AddonServer>,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onAddAddonServer: (String, String) -> Unit,
    onDeleteAddonServer: (AddonServer) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var serverName by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf("") }

    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_content),
        subtitle = stringResource(R.string.settings_content_subtitle),
        onBack = onBack,
        testTag = "settings_sub_content",
        modifier = modifier
    ) {
        item(key = "content_media_group") {
            SettingsSectionLabel("PLAYBACK & LYRICS")
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                SettingsToggleRow(
                    title = "Prefer Music-Only Mode",
                    subtitle = "Audio-first playback for local video files (online video disabled)",
                    checked = prefs.preferMusicOnly,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(preferMusicOnly = v) } },
                    testTag = "settings_prefer_music_only_switch"
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = "Auto-Romanize Lyrics",
                    subtitle = "Show readable Latin pronunciation below non-Latin synced lyrics",
                    checked = prefs.autoRomanizeLyrics,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(autoRomanizeLyrics = v) } },
                    testTag = "settings_auto_romanize_switch"
                )
                SettingsHairlineDivider(indented = false)
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Lyrics Animation Style",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        LyricsAnimationStyle.entries.forEach { style ->
                            FilterChip(
                                selected = prefs.lyricsAnimationStyle == style,
                                onClick = { onUpdatePrefs { it.copy(lyricsAnimationStyle = style) } },
                                label = { Text(style.label) }
                            )
                        }
                    }
                }
            }
        }

        item(key = "content_addons_group") {
            SettingsSectionLabel("ADD-ON SERVERS & TASTE PROFILE")
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = prefs.activeProfileName,
                        onValueChange = { v -> onUpdatePrefs { it.copy(activeProfileName = v) } },
                        label = { Text("Local Taste Profile (No Account Required)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = serverName,
                            onValueChange = { serverName = it },
                            label = { Text("Server Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f)
                        )
                        OutlinedTextField(
                            value = serverUrl,
                            onValueChange = { serverUrl = it },
                            label = { Text("Base URL") },
                            singleLine = true,
                            modifier = Modifier.weight(1.4f)
                        )
                    }
                    Button(
                        onClick = {
                            if (serverUrl.isNotBlank()) {
                                onAddAddonServer(serverName, serverUrl)
                                serverName = ""
                                serverUrl = ""
                            }
                        },
                        enabled = serverUrl.isNotBlank(),
                        modifier = Modifier.testTag("settings_add_addon_server_btn")
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Add Third-Party Server")
                    }

                    addonServers.forEach { srv ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(srv.name, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    srv.baseUrl,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteAddonServer(srv) }) {
                                Icon(Icons.Filled.Delete, contentDescription = "Delete server")
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AppearanceCategoryScreen(
    prefs: UserPreferences,
    dynamicAmbientPalette: AmbientPalette? = null,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onOpenWallpaperSettings: () -> Unit,
    onOpenNowPlayingSkinSettings: () -> Unit,
    onEditColor: (CustomColorRole, androidx.compose.ui.graphics.Color) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val activePalette = LocalThemePalette.current

    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_appearance),
        subtitle = stringResource(R.string.settings_theme_appearance_subtitle),
        onBack = onBack,
        testTag = "settings_sub_appearance",
        modifier = modifier
    ) {
        item(key = "appearance_presets") {
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PresetsAndPalettePicker(
                        selectedMode = prefs.themeMode,
                        onSelectMode = { mode -> onUpdatePrefs { it.copy(themeMode = mode) } },
                        onEditColor = { role ->
                            val startColor = if (prefs.themeMode == ThemeMode.CUSTOM) {
                                when (role) {
                                    CustomColorRole.TEXT -> argbLongToOpaqueColor(prefs.customTextColorArgb)
                                    CustomColorRole.ACCENT -> argbLongToOpaqueColor(prefs.customAccentColorArgb)
                                    CustomColorRole.TEAL -> argbLongToOpaqueColor(prefs.customTealColorArgb)
                                }
                            } else {
                                when (role) {
                                    CustomColorRole.TEXT -> activePalette.text
                                    CustomColorRole.ACCENT -> activePalette.accent
                                    CustomColorRole.TEAL -> activePalette.teal
                                }
                            }
                            if (prefs.themeMode != ThemeMode.CUSTOM) {
                                val textArgb = colorToOpaqueArgbLong(activePalette.text)
                                val accentArgb = colorToOpaqueArgbLong(activePalette.accent)
                                val tealArgb = colorToOpaqueArgbLong(activePalette.teal)
                                onUpdatePrefs {
                                    it.copy(
                                        themeMode = ThemeMode.CUSTOM,
                                        customTextColorArgb = textArgb,
                                        customAccentColorArgb = accentArgb,
                                        customTealColorArgb = tealArgb
                                    )
                                }
                            }
                            onEditColor(role, startColor)
                        }
                    )
                }
            }
        }

        item(key = "appearance_wallpaper_skin") {
            SettingsGroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenWallpaperSettings)
                        .padding(16.dp)
                        .testTag("settings_open_wallpaper_modal_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                                RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        if (prefs.wallpaperEnabled) {
                            WallpaperBackgroundLayer(
                                enabled = true,
                                customWallpaperPath = prefs.customWallpaperPath,
                                blurDp = prefs.wallpaperBlurDp,
                                dimAlpha = prefs.wallpaperDimAlpha,
                                useDynamicArtworkColor = prefs.dynamicArtworkWallpaperEnabled,
                                dynamicPalette = dynamicAmbientPalette,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.HideImage,
                                contentDescription = "No wallpaper active",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = when {
                                !prefs.wallpaperEnabled -> "No Wallpaper (Theme Color)"
                                prefs.dynamicArtworkWallpaperEnabled -> "Dynamic Artwork Color"
                                !prefs.customWallpaperPath.isNullOrBlank() -> "Custom Wallpaper"
                                else -> "Default Wallpaper"
                            },
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (prefs.wallpaperEnabled) {
                                "Blur ${prefs.wallpaperBlurDp.roundToInt()} dp • Dim ${(prefs.wallpaperDimAlpha * 100f).roundToInt()}%"
                            } else {
                                "Tap to choose image, blur & dim"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    )
                }

                SettingsHairlineDivider(indented = false)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(onClick = onOpenNowPlayingSkinSettings)
                        .padding(16.dp)
                        .testTag("settings_open_now_playing_skin_modal_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f))
                            .border(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                                RoundedCornerShape(10.dp)
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Album,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Now Playing Skin · ${prefs.nowPlayingSkin.label}",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = when (prefs.nowPlayingSkin) {
                                NowPlayingSkin.VINYL -> "${prefs.vinylFinish.label} • ${if (prefs.vinylLandscapeFullDisc) "Full disc" else "Cropped"}"
                                NowPlayingSkin.SPEAKER -> "${prefs.speakerDesign.label} • Bass-reactive woofer"
                                else -> "Skin, cover background, blur & volume slider"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                    )
                }

                SettingsHairlineDivider(indented = false)

                OutlinedButton(
                    onClick = onOpenWallpaperSettings,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .minimumInteractiveComponentSize()
                        .testTag("settings_open_wallpaper_modal_button")
                ) {
                    Icon(Icons.Filled.Wallpaper, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Wallpaper Settings (Choose / Blur / Dim)")
                }
            }
        }

        item(key = "appearance_effects") {
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Keep Screen On",
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        KeepScreenOnMode.entries.forEach { mode ->
                            FilterChip(
                                selected = prefs.keepScreenOnMode == mode,
                                onClick = { onUpdatePrefs { it.copy(keepScreenOnMode = mode) } },
                                label = { Text(mode.label) }
                            )
                        }
                    }
                }
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = "Disable Blend Effects",
                    subtitle = "Use flat background instead of album color gradients",
                    checked = prefs.disableBlendEffects,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(disableBlendEffects = v) } }
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = stringResource(R.string.settings_liquid_glass_title),
                    subtitle = stringResource(R.string.settings_liquid_glass_subtitle),
                    checked = prefs.liquidGlassEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(liquidGlassEnabled = v) } },
                    testTag = "settings_liquid_glass_switch"
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NowPlayingSkinSettingsSubScreen(
    prefs: UserPreferences,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onOpenVinylPreview: () -> Unit,
    onOpenSpeakerPreview: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val blendEffectsEnabled = !prefs.disableBlendEffects

    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_now_playing_skin_title),
        subtitle = stringResource(R.string.settings_now_playing_skin_subtitle),
        onBack = onBack,
        testTag = "settings_sub_now_playing_skin",
        modifier = modifier
    ) {
        item(key = "np_skin_picker_card") {
            SettingsSectionLabel("NOW PLAYING SKIN")
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                FlowRow(
                    modifier = Modifier.padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    NowPlayingSkin.entries.forEach { skin ->
                        FilterChip(
                            selected = prefs.nowPlayingSkin == skin,
                            onClick = { onUpdatePrefs { it.copy(nowPlayingSkin = skin) } },
                            label = { Text(skin.label) },
                            modifier = Modifier.testTag("settings_np_skin_${skin.name.lowercase()}")
                        )
                    }
                }
            }
        }

        item(key = "np_background_card") {
            SettingsSectionLabel(stringResource(R.string.settings_np_bg_section_title))
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                SettingsToggleRow(
                    title = stringResource(R.string.settings_dynamic_cover_color_bg_title),
                    subtitle = stringResource(R.string.settings_dynamic_cover_color_bg_subtitle),
                    checked = prefs.dynamicCoverColorBgEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(dynamicCoverColorBgEnabled = v) } },
                    testTag = "settings_dynamic_cover_color_bg_switch"
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = stringResource(R.string.settings_np_bg_blur_title),
                    subtitle = stringResource(R.string.settings_np_bg_blur_subtitle),
                    checked = prefs.nowPlayingBgBlurEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(nowPlayingBgBlurEnabled = v) } },
                    testTag = "settings_now_playing_bg_blur_switch"
                )
                SettingsHairlineDivider(indented = false)
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_np_bg_blur_amount),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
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
                    if (!blendEffectsEnabled) {
                        Text(
                            text = stringResource(R.string.settings_np_bg_blend_disabled_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item(key = "np_controls_card") {
            SettingsSectionLabel(stringResource(R.string.settings_np_controls_section_title))
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                SettingsToggleRow(
                    title = stringResource(R.string.settings_np_volume_slider_title),
                    subtitle = stringResource(R.string.settings_np_volume_slider_subtitle),
                    checked = prefs.showNowPlayingVolumeSlider,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(showNowPlayingVolumeSlider = v) } },
                    testTag = "settings_now_playing_volume_slider_switch"
                )
            }
        }

        item(key = "np_vinyl_card") {
            SettingsSectionLabel("VINYL FINISH")
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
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
                }
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = "Vinyl Landscape Full-Disc Mode",
                    subtitle = "Show complete rotating platter instead of cropped disc in landscape",
                    checked = prefs.vinylLandscapeFullDisc,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(vinylLandscapeFullDisc = v) } }
                )
            }
        }

        item(key = "np_speaker_card") {
            SettingsSectionLabel(stringResource(R.string.layout_picker_speaker_design))
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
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
                }
            }
        }
    }
}

@Composable
internal fun WallpaperSettingsSubScreen(
    prefs: UserPreferences,
    dynamicAmbientPalette: AmbientPalette? = null,
    onPickWallpaper: () -> Unit,
    onRemoveWallpaper: () -> Unit,
    onResetDefaultWallpaper: () -> Unit,
    onToggleDynamicArtworkColor: (Boolean) -> Unit,
    onBlurChange: (Float) -> Unit,
    onDimChange: (Float) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_wallpaper_title),
        subtitle = stringResource(R.string.settings_wallpaper_subtitle),
        onBack = onBack,
        testTag = "settings_sub_wallpaper",
        modifier = modifier
    ) {
        item(key = "wallpaper_preview_card") {
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(176.dp)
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
                            useDynamicArtworkColor = prefs.dynamicArtworkWallpaperEnabled,
                            dynamicPalette = dynamicAmbientPalette,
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
                                    prefs.dynamicArtworkWallpaperEnabled -> "Dynamic Artwork Color"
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

                    if (!prefs.wallpaperEnabled || !prefs.customWallpaperPath.isNullOrBlank() || prefs.dynamicArtworkWallpaperEnabled) {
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
                }
            }
        }

        item(key = "wallpaper_controls_card") {
            SettingsGroupedCard {
                // Dynamic artwork color option directly on top of the Blur slider
                SettingsToggleRow(
                    title = stringResource(R.string.settings_wallpaper_dynamic_artwork_title),
                    subtitle = stringResource(R.string.settings_wallpaper_dynamic_artwork_subtitle),
                    checked = prefs.dynamicArtworkWallpaperEnabled,
                    onCheckedChange = onToggleDynamicArtworkColor,
                    testTag = "wallpaper_dynamic_artwork_switch"
                )
                SettingsHairlineDivider(indented = false)
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Blur",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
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
                SettingsHairlineDivider(indented = false)
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Dim",
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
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
            }
        }

        item(key = "wallpaper_note") {
            Text(
                text = "Wallpaper applies across tabs and browse views, while Now Playing keeps its dedicated album art skins.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}

@Composable
internal fun PerformanceCategoryScreen(
    prefs: UserPreferences,
    dacProfiles: List<DacProfile>,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_performance),
        subtitle = stringResource(R.string.settings_performance_subtitle),
        onBack = onBack,
        testTag = "settings_sub_performance",
        modifier = modifier
    ) {
        item(key = "perf_motion") {
            SettingsSectionLabel("GRAPHICS & MOTION")
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                SettingsToggleRow(
                    title = "Reduce Dynamic Blur",
                    subtitle = "Lower GPU overdraw in Now Playing & overlays (excludes mini player)",
                    checked = prefs.reduceDynamicBlur,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(reduceDynamicBlur = v) } },
                    testTag = "settings_reduce_blur_switch"
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = "Reduce Animation",
                    subtitle = "Disable vinyl spin & 60fps rim visualizer motion",
                    checked = prefs.reduceAnimation,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(reduceAnimation = v) } },
                    testTag = "settings_reduce_animation_switch"
                )
            }
        }

        item(key = "perf_audio_engine") {
            SettingsSectionLabel("AUDIOPHILE PLAYBACK ENGINE & DAC")
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                OutlinedButton(
                    onClick = onOpenPipelineInspector,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("settings_open_pipeline_inspector_btn")
                ) {
                    Icon(Icons.Filled.GraphicEq, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Inspect Live Audio Pipeline & Output Routes")
                }
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = "Bit-Perfect Path Planning",
                    subtitle = "Bypass DSP & resampling when output matches source sample rate",
                    checked = prefs.bitPerfectMode,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(bitPerfectMode = v) } }
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = "Direct USB DAC Support (up to 32-bit / 384 kHz)",
                    subtitle = "Prefer UAC2 hardware path when a USB DAC is attached",
                    checked = prefs.directUsbDacEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(directUsbDacEnabled = v) } }
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = "Hardware Volume Control",
                    subtitle = "Use hardware mixer when supported; fallback to software gain",
                    checked = prefs.hardwareVolumeControl,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(hardwareVolumeControl = v) } }
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = "Pause on Headphone Unplug / Phone Call",
                    subtitle = "Protect ears & interrupt playback cleanly",
                    checked = prefs.pauseOnHeadphoneUnplug && prefs.pauseOnPhoneCall,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(pauseOnHeadphoneUnplug = v, pauseOnPhoneCall = v) } }
                )
                SettingsHairlineDivider(indented = false)
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "DAC Stability Lead-In Silence: ${prefs.leadInSilenceMs} ms",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = prefs.leadInSilenceMs / 1000f,
                        onValueChange = { frac -> onUpdatePrefs { it.copy(leadInSilenceMs = (frac * 1000).toInt()) } }
                    )

                    Text(
                        "Per-DAC Safe Volume Cap: ${prefs.safeVolumeCapPercent}%",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Slider(
                        value = ((prefs.safeVolumeCapPercent - 50) / 50f).coerceIn(0f, 1f),
                        onValueChange = { frac ->
                            val next = (50 + kotlin.math.round(frac * 50f).toInt()).coerceIn(50, 100)
                            onUpdatePrefs { it.copy(safeVolumeCapPercent = next) }
                        }
                    )

                    if (dacProfiles.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Saved DAC Volume Profiles",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        dacProfiles.forEach { profile ->
                            Text(
                                "• ${profile.deviceName}: ${profile.savedVolumePercent}% (Cap ${profile.safeVolumeCapPercent}%, Max ${profile.maxBitDepth}b/${profile.maxSampleRateHz / 1000}kHz)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LocalMusicCategoryScreen(
    prefs: UserPreferences,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onClearLocalLibrary: () -> Unit = {},
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showClearConfirm by remember { mutableStateOf(false) }

    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_local_music),
        subtitle = stringResource(R.string.settings_local_music_subtitle),
        onBack = onBack,
        testTag = "settings_sub_local_music",
        modifier = modifier
    ) {
        item(key = "local_music_card") {
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_library_fast_scroll),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LibraryFastScrollMode.entries.forEach { mode ->
                            val active = prefs.libraryFastScrollMode == mode
                            Surface(
                                shape = CircleShape,
                                color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                                contentColor = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                border = if (active) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(CircleShape)
                                    .clickable { onUpdatePrefs { it.copy(libraryFastScrollMode = mode) } }
                                    .testTag("settings_fast_scroll_${mode.name.lowercase()}")
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                                ) {
                                    Text(
                                        text = mode.label,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = stringResource(R.string.settings_filter_non_music_title),
                    subtitle = stringResource(R.string.settings_filter_non_music_subtitle),
                    checked = prefs.filterNonMusicAudio,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(filterNonMusicAudio = v) } },
                    testTag = "settings_filter_non_music_switch"
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = stringResource(R.string.settings_skip_nomedia_title),
                    subtitle = stringResource(R.string.settings_skip_nomedia_subtitle),
                    checked = prefs.skipNomediaFolders,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(skipNomediaFolders = v) } },
                    testTag = "settings_skip_nomedia_switch"
                )
                SettingsHairlineDivider(indented = false)
                val shortLabel = if (prefs.ignoreShortAudioSeconds <= 0) {
                    stringResource(R.string.settings_ignore_short_audio_off)
                } else {
                    stringResource(R.string.settings_ignore_short_audio, prefs.ignoreShortAudioSeconds)
                }
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = shortLabel,
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Slider(
                        value = prefs.ignoreShortAudioSeconds.toFloat().coerceIn(0f, 120f),
                        onValueChange = { value ->
                            onUpdatePrefs { it.copy(ignoreShortAudioSeconds = value.roundToInt().coerceIn(0, 120)) }
                        },
                        valueRange = 0f..120f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
                        ),
                        modifier = Modifier.testTag("settings_ignore_short_audio_slider")
                    )
                }
            }
        }

        item(key = "local_music_clear_library") {
            SettingsGroupedCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = stringResource(R.string.settings_clear_library_title),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_clear_library_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = { showClearConfirm = true },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .minimumInteractiveComponentSize()
                            .testTag("settings_clear_local_library_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.settings_clear_library_button))
                    }
                }
            }
        }
    }

    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text(stringResource(R.string.settings_clear_library_confirm_title)) },
            text = { Text(stringResource(R.string.settings_clear_library_confirm_message)) },
            confirmButton = {
                Button(
                    onClick = {
                        showClearConfirm = false
                        onClearLocalLibrary()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("settings_clear_local_library_confirm_btn")
                ) {
                    Text(stringResource(R.string.settings_clear_library_confirm_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) {
                    Text(stringResource(R.string.color_picker_cancel))
                }
            }
        )
    }
}

@Composable
internal fun StorageCategoryScreen(
    prefs: UserPreferences,
    songCacheBytes: Long,
    imageCacheBytes: Long,
    onRefreshStorageStats: () -> Unit,
    onClearSongCache: () -> Unit,
    onClearImageCache: () -> Unit,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val songMbText = remember(songCacheBytes) {
        String.format(Locale.US, "%.1f", songCacheBytes / (1024f * 1024f))
    }
    val imageMbText = remember(imageCacheBytes) {
        String.format(Locale.US, "%.1f", imageCacheBytes / (1024f * 1024f))
    }

    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_storage),
        subtitle = stringResource(R.string.settings_storage_subtitle),
        onBack = onBack,
        testTag = "settings_sub_storage",
        modifier = modifier
    ) {
        item(key = "storage_card") {
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_song_cache_limit, prefs.songCacheLimitMb),
                        style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Slider(
                        value = prefs.songCacheLimitMb.toFloat().coerceIn(64f, 2048f),
                        onValueChange = { value ->
                            val snapped = ((value / 64f).roundToInt() * 64).coerceIn(64, 2048)
                            onUpdatePrefs { it.copy(songCacheLimitMb = snapped) }
                        },
                        valueRange = 64f..2048f,
                        colors = SliderDefaults.colors(
                            thumbColor = MaterialTheme.colorScheme.primary,
                            activeTrackColor = MaterialTheme.colorScheme.primary,
                            inactiveTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.16f)
                        ),
                        modifier = Modifier.testTag("settings_song_cache_limit_slider")
                    )
                }
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = stringResource(R.string.settings_show_cached_folder_title),
                    subtitle = stringResource(R.string.settings_show_cached_folder_subtitle),
                    checked = prefs.showCachedSongsFolder,
                    onCheckedChange = { v ->
                        onUpdatePrefs { it.copy(showCachedSongsFolder = v) }
                        if (v) onRefreshStorageStats()
                    },
                    testTag = "settings_show_cached_folder_switch"
                )
                SettingsHairlineDivider(indented = false)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClearSongCache)
                            .testTag("settings_clear_song_cache_btn")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_clear_song_cache, songMbText),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.78f),
                        contentColor = MaterialTheme.colorScheme.onSurface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.50f)),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .clip(CircleShape)
                            .clickable(onClick = onClearImageCache)
                            .testTag("settings_clear_image_cache_btn")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.settings_clear_image_cache, imageMbText),
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun BackupRestoreCategoryScreen(
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_backup),
        subtitle = stringResource(R.string.settings_backup_subtitle),
        onBack = onBack,
        testTag = "settings_sub_backup",
        modifier = modifier
    ) {
        item(key = "backup_actions") {
            SettingsGroupedCard {
                SettingsNavRow(
                    title = "Export Backup",
                    subtitle = "Save playlists, library metadata, and app settings to a JSON file",
                    icon = Icons.Filled.Backup,
                    onClick = onExportBackup,
                    testTag = "settings_export_backup_btn"
                )
                SettingsHairlineDivider()
                SettingsNavRow(
                    title = "Restore Backup",
                    subtitle = "Load a previously exported artSie backup file",
                    icon = Icons.Filled.Restore,
                    onClick = onRestoreBackup,
                    testTag = "settings_restore_backup_btn"
                )
            }
        }
    }
}

@Composable
private fun MiscToggleRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .clickable(role = Role.Switch) { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 16.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                checkedTrackColor = MaterialTheme.colorScheme.primary,
                checkedBorderColor = Color.Transparent,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f),
                uncheckedBorderColor = Color.Transparent
            )
        )
    }
}

@Composable
internal fun MiscellaneousCategoryScreen(
    prefs: UserPreferences,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onOpenSecureDns: () -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_misc),
        subtitle = stringResource(R.string.settings_misc_subtitle),
        onBack = onBack,
        testTag = "settings_sub_misc",
        modifier = modifier
    ) {
        item(key = "misc_primary_card") {
            SettingsGroupedCard {
                MiscToggleRow(
                    icon = Icons.AutoMirrored.Filled.PlaylistPlay,
                    title = stringResource(R.string.misc_play_next_on_swipe_title),
                    subtitle = stringResource(R.string.misc_play_next_on_swipe_subtitle),
                    checked = prefs.playNextOnSwipe,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(playNextOnSwipe = v) } },
                    testTag = "misc_play_next_on_swipe_switch"
                )
                SettingsHairlineDivider(indented = true)
                MiscToggleRow(
                    icon = Icons.Filled.History,
                    title = stringResource(R.string.misc_dont_repeat_session_title),
                    subtitle = stringResource(R.string.misc_dont_repeat_session_subtitle),
                    checked = prefs.dontRepeatSongsInSession,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(dontRepeatSongsInSession = v) } },
                    testTag = "misc_dont_repeat_session_switch"
                )
                SettingsHairlineDivider(indented = true)
                MiscToggleRow(
                    icon = Icons.Filled.MusicOff,
                    title = stringResource(R.string.misc_stop_on_recents_title),
                    subtitle = stringResource(R.string.misc_stop_on_recents_subtitle),
                    checked = prefs.stopMusicOnCloseFromRecents,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(stopMusicOnCloseFromRecents = v) } },
                    testTag = "misc_stop_on_recents_switch"
                )
                SettingsHairlineDivider(indented = true)
                MiscToggleRow(
                    icon = Icons.Filled.Fullscreen,
                    title = stringResource(R.string.misc_hide_status_bar_title),
                    subtitle = stringResource(R.string.misc_hide_status_bar_subtitle),
                    checked = prefs.hideStatusBarInPlayer,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(hideStatusBarInPlayer = v) } },
                    testTag = "misc_hide_status_bar_switch"
                )
                SettingsHairlineDivider(indented = true)
                MiscToggleRow(
                    icon = Icons.Filled.History,
                    title = stringResource(R.string.misc_show_queue_history_title),
                    subtitle = stringResource(R.string.misc_show_queue_history_subtitle),
                    checked = prefs.showQueueHistory,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(showQueueHistory = v) } },
                    testTag = "misc_show_queue_history_switch"
                )
                SettingsHairlineDivider(indented = true)
                MiscToggleRow(
                    icon = Icons.Filled.VisibilityOff,
                    title = stringResource(R.string.misc_hide_song_status_title),
                    subtitle = stringResource(R.string.misc_hide_song_status_subtitle),
                    checked = prefs.hideSongStatus,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(hideSongStatus = v) } },
                    testTag = "misc_hide_song_status_switch"
                )
                SettingsHairlineDivider(indented = true)
                MiscToggleRow(
                    icon = Icons.Filled.GraphicEq,
                    title = stringResource(R.string.misc_smart_audio_alignment_title),
                    subtitle = stringResource(R.string.misc_smart_audio_alignment_subtitle),
                    checked = prefs.smartAudioAlignment,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(smartAudioAlignment = v) } },
                    testTag = "misc_smart_audio_alignment_switch"
                )
                SettingsHairlineDivider(indented = true)
                MiscToggleRow(
                    icon = Icons.Filled.MusicNote,
                    title = stringResource(R.string.misc_best_part_button_title),
                    subtitle = stringResource(R.string.misc_best_part_button_subtitle),
                    checked = prefs.bestPartButton,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(bestPartButton = v) } },
                    testTag = "misc_best_part_button_switch"
                )
                SettingsHairlineDivider(indented = true)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable(role = Role.Button, onClick = onOpenSecureDns)
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .testTag("misc_secure_dns_row"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Icon(
                        imageVector = Icons.Filled.Dns,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(22.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.misc_secure_dns_title),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = prefs.secureDnsMode.summarySubtitle(prefs.customDnsUrl),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(
                        imageVector = Icons.Filled.ChevronRight,
                        contentDescription = stringResource(R.string.misc_secure_dns_title),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                SettingsHairlineDivider(indented = true)
                MiscToggleRow(
                    icon = Icons.Filled.BarChart,
                    title = stringResource(R.string.misc_stats_for_nerds_title),
                    subtitle = stringResource(R.string.misc_stats_for_nerds_subtitle),
                    checked = prefs.showStatsForNerds,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(showStatsForNerds = v) } },
                    testTag = "misc_stats_for_nerds_switch"
                )
            }
        }
        item(key = "misc_voice") {
            SettingsSectionLabel(stringResource(R.string.settings_voice_title))
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                SettingsToggleRow(
                    title = stringResource(R.string.settings_voice_button_title),
                    subtitle = stringResource(R.string.settings_voice_button_subtitle),
                    checked = prefs.voiceButtonEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(voiceButtonEnabled = v) } },
                    testTag = "settings_voice_button_switch"
                )
                SettingsHairlineDivider(indented = false)
                SettingsToggleRow(
                    title = stringResource(R.string.settings_voice_tts_title),
                    subtitle = stringResource(R.string.settings_voice_tts_subtitle),
                    checked = prefs.voiceSpokenFeedbackEnabled,
                    onCheckedChange = { v -> onUpdatePrefs { it.copy(voiceSpokenFeedbackEnabled = v) } },
                    testTag = "settings_voice_tts_switch"
                )
            }
        }
        item(key = "misc_tools") {
            SettingsSectionLabel("UTILITIES")
            Spacer(Modifier.height(6.dp))
            SettingsGroupedCard {
                SettingsNavRow(
                    title = "Live Audio Pipeline Inspector",
                    subtitle = "View active decoder, DSP path, and output sample rate",
                    icon = Icons.Filled.GraphicEq,
                    onClick = onOpenPipelineInspector,
                    testTag = "settings_misc_pipeline_btn"
                )
            }
        }
    }
}

@Composable
internal fun SecureDnsSettingsScreen(
    prefs: UserPreferences,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var showCustomDialog by remember { mutableStateOf(false) }
    var customDraft by remember(prefs.customDnsUrl) { mutableStateOf(prefs.customDnsUrl) }
    var customError by remember { mutableStateOf(false) }

    BackHandler(onBack = onBack)

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("settings_sub_secure_dns"),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 148.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "secure_dns_header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                SettingsBackButton(
                    onClick = onBack,
                    testTag = "secure_dns_back_btn"
                )
                Text(
                    text = stringResource(R.string.misc_secure_dns_title),
                    style = MaterialTheme.typography.displayLarge.copy(
                        fontSize = 30.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        item(key = "secure_dns_options") {
            SettingsGroupedCard {
                SecureDnsMode.entries.forEachIndexed { index, mode ->
                    val isSelected = prefs.secureDnsMode == mode
                    val subtitleText = if (mode == SecureDnsMode.CUSTOM && prefs.customDnsUrl.isNotBlank()) {
                        prefs.customDnsUrl
                    } else {
                        mode.subtitle
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 64.dp)
                            .clickable(role = Role.RadioButton) {
                                if (mode == SecureDnsMode.CUSTOM) {
                                    customDraft = prefs.customDnsUrl
                                    customError = false
                                    showCustomDialog = true
                                } else {
                                    onUpdatePrefs { it.copy(secureDnsMode = mode) }
                                }
                            }
                            .padding(horizontal = 18.dp, vertical = 14.dp)
                            .testTag("secure_dns_option_${mode.name.lowercase(Locale.US)}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = mode.title,
                                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = stringResource(R.string.cd_selected),
                                tint = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    if (index < SecureDnsMode.entries.lastIndex) {
                        SettingsHairlineDivider(indented = false)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                text = stringResource(R.string.secure_dns_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                lineHeight = 18.sp,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
        }
    }

    if (showCustomDialog) {
        AlertDialog(
            onDismissRequest = { showCustomDialog = false },
            title = { Text(stringResource(R.string.secure_dns_custom_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = customDraft,
                        onValueChange = {
                            customDraft = it
                            if (customError) customError = false
                        },
                        label = { Text(stringResource(R.string.secure_dns_custom_dialog_label)) },
                        placeholder = { Text(stringResource(R.string.secure_dns_custom_dialog_hint)) },
                        isError = customError,
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("secure_dns_custom_input")
                    )
                    if (customError) {
                        Text(
                            text = stringResource(R.string.secure_dns_custom_dialog_error),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = customDraft.trim()
                        if (SecureDnsResolver.isValidCustomDohUrl(trimmed)) {
                            onUpdatePrefs {
                                it.copy(
                                    secureDnsMode = SecureDnsMode.CUSTOM,
                                    customDnsUrl = trimmed
                                )
                            }
                            showCustomDialog = false
                        } else {
                            customError = true
                        }
                    },
                    modifier = Modifier.testTag("secure_dns_custom_save_btn")
                ) {
                    Text(stringResource(R.string.action_done))
                }
            },
            dismissButton = {
                TextButton(onClick = { showCustomDialog = false }) {
                    Text(stringResource(R.string.party_cancel))
                }
            }
        )
    }
}

@Composable
internal fun DiagnosticsCategoryScreen(
    diagnosticLogs: List<String>,
    onExportDiagnostics: () -> String,
    onOpenPipelineInspector: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    var lastLogPath by remember { mutableStateOf<String?>(null) }

    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_diagnostics),
        subtitle = stringResource(R.string.settings_diagnostics_subtitle),
        onBack = onBack,
        testTag = "settings_sub_diagnostics",
        modifier = modifier
    ) {
        item(key = "diagnostics_actions") {
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { lastLogPath = onExportDiagnostics() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_export_diagnostics_btn")
                    ) {
                        Icon(Icons.Filled.BugReport, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Export Local Diagnostic Log (${diagnosticLogs.size} events)")
                    }
                    OutlinedButton(
                        onClick = onOpenPipelineInspector,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Filled.GraphicEq, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Inspect Live Audio Pipeline")
                    }
                    lastLogPath?.let { path ->
                        Text(
                            text = "Saved locally: $path",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                }
            }
        }

        if (diagnosticLogs.isNotEmpty()) {
            item(key = "diagnostics_recent_events") {
                SettingsSectionLabel("RECENT EVENTS")
                Spacer(Modifier.height(6.dp))
                SettingsGroupedCard {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        diagnosticLogs.takeLast(20).reversed().forEach { line ->
                            Text(
                                text = line,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun LanguageCategoryScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_language),
        subtitle = stringResource(R.string.settings_language_subtitle),
        onBack = onBack,
        testTag = "settings_sub_language",
        modifier = modifier
    ) {
        item(key = "language_options") {
            SettingsGroupedCard {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp)
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.settings_language_english_title),
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_language_english_subtitle),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.settings_language_footer),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        }
    }
}

@Composable
internal fun CreditsCategoryScreen(
    onOpenBuyMeACoffee: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    SettingsSubScreenScaffold(
        title = stringResource(R.string.settings_category_credits),
        subtitle = "artSie ${BuildConfig.VERSION_NAME} · ${stringResource(R.string.settings_credits_subtitle)}",
        onBack = onBack,
        testTag = "settings_sub_credits",
        modifier = modifier
    ) {
        item(key = "credits_info") {
            SettingsGroupedCard {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.settings_credits_privacy_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_credits_privacy_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SettingsHairlineDivider(indented = false)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.settings_credits_license_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_credits_license_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    SettingsHairlineDivider(indented = false)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = stringResource(R.string.settings_credits_stack_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.settings_credits_stack_body),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        item(key = "credits_support") {
            SettingsGroupedCard {
                SettingsNavRow(
                    title = stringResource(R.string.settings_support_title),
                    subtitle = stringResource(R.string.settings_support_subtitle),
                    icon = Icons.Filled.FavoriteBorder,
                    onClick = onOpenBuyMeACoffee,
                    testTag = "settings_credits_support_btn"
                )
            }
        }
    }
}
