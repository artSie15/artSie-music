package com.example.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.ArrowCircleDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.data.model.AudioCodec
import com.example.data.model.DownloadLocationMode
import com.example.data.model.DownloadQuality
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.repository.DownloadTemplateEngine
import com.example.ui.theme.LocalThemePalette

@Composable
private fun DownloadsSubScreenBackButton(
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(48.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.55f))
            .border(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                shape = CircleShape
            )
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.cd_back),
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(22.dp)
        )
    }
}

@Composable
private fun DownloadsGroupedCard(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun DownloadsCardDivider() {
    HorizontalDivider(
        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f),
        thickness = 1.dp,
        modifier = Modifier.padding(horizontal = 16.dp)
    )
}

@Composable
private fun DownloadsHubRow(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    badge: String? = null,
    trailingValue: String? = null,
    testTag: String,
    onClick: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 64.dp)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(24.dp)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (!badge.isNullOrBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.6.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f),
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        if (trailingContent != null) {
            trailingContent()
        } else if (onClick != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!trailingValue.isNullOrBlank()) {
                    Text(
                        text = trailingValue,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun DownloadsSelectableOptionRow(
    title: String,
    subtitle: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 68.dp)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 14.dp)
            .testTag(testTag)
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
internal fun resolveDownloadLocationLabel(prefs: UserPreferences): String {
    val context = LocalContext.current
    return remember(prefs.downloadLocationMode, prefs.downloadCustomSafUri) {
        when (prefs.downloadLocationMode) {
            DownloadLocationMode.PUBLIC_MUSIC_ARTSONG -> "Music/artSie"
            DownloadLocationMode.PRIVATE_HIDDEN -> "Private (hidden)"
            DownloadLocationMode.CUSTOM_SAF -> {
                val uriStr = prefs.downloadCustomSafUri
                if (uriStr.isNullOrBlank()) {
                    "Choose a folder"
                } else {
                    val docName = runCatching {
                        DocumentFile.fromTreeUri(context, Uri.parse(uriStr))?.name
                    }.getOrNull()
                    docName?.takeIf { it.isNotBlank() }
                        ?: Uri.parse(uriStr).lastPathSegment?.substringAfter(':')
                        ?: "Custom folder"
                }
            }
        }
    }
}

@Composable
fun DownloadsSettingsHubScreen(
    prefs: UserPreferences,
    onBack: () -> Unit,
    onOpenQuality: () -> Unit,
    onOpenSaveTo: () -> Unit,
    onOpenFileTemplate: () -> Unit,
    onOpenPlaylistTemplate: () -> Unit,
    onUpdatePrefs: ((UserPreferences) -> UserPreferences) -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val palette = LocalThemePalette.current
    val locationLabel = resolveDownloadLocationLabel(prefs)
    val switchColors = SwitchDefaults.colors(
        checkedThumbColor = Color.White,
        checkedTrackColor = palette.teal,
        uncheckedThumbColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.92f),
        uncheckedTrackColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.24f),
        uncheckedBorderColor = Color.Transparent
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 140.dp)
            .testTag("downloads_settings_hub_screen"),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        DownloadsSubScreenBackButton(
            onClick = onBack,
            testTag = "downloads_settings_back_btn"
        )

        Text(
            text = stringResource(R.string.settings_downloads_title),
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        DownloadsGroupedCard {
            DownloadsHubRow(
                icon = Icons.Filled.ArrowCircleDown,
                title = stringResource(R.string.downloads_quality_title),
                subtitle = prefs.downloadQuality.summary,
                trailingValue = prefs.downloadQuality.title,
                testTag = "downloads_row_quality",
                onClick = onOpenQuality
            )
            DownloadsCardDivider()

            DownloadsHubRow(
                icon = Icons.Filled.Wifi,
                title = stringResource(R.string.downloads_wifi_only_title),
                badge = stringResource(R.string.downloads_wifi_only_badge),
                testTag = "downloads_row_wifi_only",
                onClick = { onUpdatePrefs { it.copy(downloadWifiOnly = !it.downloadWifiOnly) } },
                trailingContent = {
                    Switch(
                        checked = prefs.downloadWifiOnly,
                        onCheckedChange = { checked ->
                            onUpdatePrefs { it.copy(downloadWifiOnly = checked) }
                        },
                        colors = switchColors,
                        modifier = Modifier.testTag("downloads_wifi_only_switch")
                    )
                }
            )
            DownloadsCardDivider()

            DownloadsHubRow(
                icon = Icons.Filled.FolderOpen,
                title = stringResource(R.string.downloads_save_to_title),
                subtitle = stringResource(R.string.downloads_save_to_subtitle),
                trailingValue = locationLabel,
                testTag = "downloads_row_save_to",
                onClick = onOpenSaveTo
            )
            DownloadsCardDivider()

            DownloadsHubRow(
                icon = Icons.Filled.Description,
                title = stringResource(R.string.downloads_file_template_title),
                subtitle = prefs.downloadPathTemplate.ifBlank { DownloadTemplateEngine.DEFAULT_FILE_PATH_TEMPLATE },
                testTag = "downloads_row_file_template",
                onClick = onOpenFileTemplate
            )
            DownloadsCardDivider()

            DownloadsHubRow(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                title = stringResource(R.string.downloads_playlist_template_title),
                subtitle = prefs.downloadPlaylistTemplate.ifBlank { DownloadTemplateEngine.DEFAULT_PLAYLIST_PATH_TEMPLATE },
                testTag = "downloads_row_playlist_template",
                onClick = onOpenPlaylistTemplate
            )
            DownloadsCardDivider()

            DownloadsHubRow(
                icon = Icons.AutoMirrored.Filled.QueueMusic,
                title = stringResource(R.string.downloads_keep_playlists_updated_title),
                subtitle = stringResource(R.string.downloads_keep_playlists_updated_desc),
                testTag = "downloads_row_keep_playlists_updated",
                onClick = { onUpdatePrefs { it.copy(keepPlaylistsUpdated = !it.keepPlaylistsUpdated) } },
                trailingContent = {
                    Switch(
                        checked = prefs.keepPlaylistsUpdated,
                        onCheckedChange = { checked ->
                            onUpdatePrefs { it.copy(keepPlaylistsUpdated = checked) }
                        },
                        colors = switchColors,
                        modifier = Modifier.testTag("downloads_keep_playlists_switch")
                    )
                }
            )
            DownloadsCardDivider()

            DownloadsHubRow(
                icon = Icons.Filled.FavoriteBorder,
                title = stringResource(R.string.downloads_liked_songs_title),
                subtitle = stringResource(R.string.downloads_liked_songs_desc),
                testTag = "downloads_row_liked_songs",
                onClick = { onUpdatePrefs { it.copy(downloadLikedSongs = !it.downloadLikedSongs) } },
                trailingContent = {
                    Switch(
                        checked = prefs.downloadLikedSongs,
                        onCheckedChange = { checked ->
                            onUpdatePrefs { it.copy(downloadLikedSongs = checked) }
                        },
                        colors = switchColors,
                        modifier = Modifier.testTag("downloads_liked_songs_switch")
                    )
                }
            )
        }
    }
}

@Composable
fun DownloadQualitySettingsScreen(
    selectedQuality: DownloadQuality,
    onSelectQuality: (DownloadQuality) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 140.dp)
            .testTag("downloads_quality_screen"),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        DownloadsSubScreenBackButton(
            onClick = onBack,
            testTag = "downloads_quality_back_btn"
        )

        Text(
            text = stringResource(R.string.downloads_quality_title),
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        DownloadsGroupedCard {
            DownloadQuality.entries.forEachIndexed { index, quality ->
                if (index > 0) DownloadsCardDivider()
                DownloadsSelectableOptionRow(
                    title = quality.title,
                    subtitle = quality.detail,
                    selected = selectedQuality == quality,
                    testTag = "downloads_quality_option_${quality.name.lowercase()}",
                    onClick = { onSelectQuality(quality) }
                )
            }
        }

        Text(
            text = stringResource(R.string.downloads_quality_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
fun DownloadSaveToSettingsScreen(
    prefs: UserPreferences,
    onSelectLocationMode: (DownloadLocationMode) -> Unit,
    onPickSafFolder: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)
    val customLabel = resolveDownloadLocationLabel(prefs)
    val customSubtitle = if (prefs.downloadLocationMode == DownloadLocationMode.CUSTOM_SAF && !prefs.downloadCustomSafUri.isNullOrBlank()) {
        "Current folder: $customLabel • Tap to pick another folder"
    } else {
        stringResource(R.string.downloads_save_to_pick_desc)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .padding(bottom = 140.dp)
            .testTag("downloads_save_to_screen"),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        DownloadsSubScreenBackButton(
            onClick = onBack,
            testTag = "downloads_save_to_back_btn"
        )

        Text(
            text = stringResource(R.string.downloads_save_to_title),
            style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface
        )

        DownloadsGroupedCard {
            DownloadsSelectableOptionRow(
                title = stringResource(R.string.downloads_save_to_public_title),
                subtitle = stringResource(R.string.downloads_save_to_public_desc),
                selected = prefs.downloadLocationMode == DownloadLocationMode.PUBLIC_MUSIC_ARTSONG,
                testTag = "downloads_save_to_public",
                onClick = { onSelectLocationMode(DownloadLocationMode.PUBLIC_MUSIC_ARTSONG) }
            )
            DownloadsCardDivider()

            DownloadsSelectableOptionRow(
                title = stringResource(R.string.downloads_save_to_pick_title),
                subtitle = customSubtitle,
                selected = prefs.downloadLocationMode == DownloadLocationMode.CUSTOM_SAF,
                testTag = "downloads_save_to_saf",
                onClick = onPickSafFolder
            )
            DownloadsCardDivider()

            DownloadsSelectableOptionRow(
                title = stringResource(R.string.downloads_save_to_private_title),
                subtitle = stringResource(R.string.downloads_save_to_private_desc),
                selected = prefs.downloadLocationMode == DownloadLocationMode.PRIVATE_HIDDEN,
                testTag = "downloads_save_to_private",
                onClick = { onSelectLocationMode(DownloadLocationMode.PRIVATE_HIDDEN) }
            )
        }

        Text(
            text = stringResource(R.string.downloads_save_to_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DownloadTemplateEditorScreen(
    title: String,
    initialTemplate: String,
    defaultTemplate: String,
    presets: List<String>,
    samplePlaylistName: String? = "Gym Mix",
    onSave: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    var fieldValue by remember(initialTemplate) {
        val text = initialTemplate.ifBlank { defaultTemplate }
        mutableStateOf(TextFieldValue(text = text, selection = TextRange(text.length)))
    }

    val sampleWithAlbum = remember {
        Track(
            id = "tpl_preview_album",
            title = "Blinding Lights",
            artist = "The Weeknd",
            albumArtist = "The Weeknd",
            album = "After Hours",
            trackNumber = 1,
            uri = "",
            codec = AudioCodec.M4A,
            year = 2020
        )
    }
    val sampleNoAlbum = remember {
        sampleWithAlbum.copy(
            id = "tpl_preview_single",
            album = ""
        )
    }

    val previewFull = remember(fieldValue.text, samplePlaylistName) {
        val (folder, file) = DownloadTemplateEngine.renderPathTemplate(
            pathTemplate = fieldValue.text.ifBlank { defaultTemplate },
            track = sampleWithAlbum,
            playlistName = samplePlaylistName,
            extensionOverride = "m4a",
            isSingleSong = false
        )
        if (folder.isNotBlank()) "$folder/$file" else file
    }
    val previewNoAlbum = remember(fieldValue.text, samplePlaylistName) {
        val (folder, file) = DownloadTemplateEngine.renderPathTemplate(
            pathTemplate = fieldValue.text.ifBlank { defaultTemplate },
            track = sampleNoAlbum,
            playlistName = samplePlaylistName,
            extensionOverride = "m4a",
            isSingleSong = false
        )
        if (folder.isNotBlank()) "$folder/$file" else file
    }

    fun insertChip(chip: String) {
        val current = fieldValue.text
        val start = fieldValue.selection.min.coerceIn(0, current.length)
        val end = fieldValue.selection.max.coerceIn(start, current.length)
        val updated = current.replaceRange(start, end, chip)
        val nextCursor = start + chip.length
        fieldValue = TextFieldValue(
            text = updated,
            selection = TextRange(nextCursor.coerceIn(0, updated.length))
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
            .testTag("downloads_template_editor_screen")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .padding(bottom = 128.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            DownloadsSubScreenBackButton(
                onClick = onBack,
                testTag = "downloads_template_back_btn"
            )

            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )

            OutlinedTextField(
                value = fieldValue,
                onValueChange = { fieldValue = it },
                label = { Text(stringResource(R.string.downloads_template_field_label)) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    fontFamily = FontFamily.Monospace
                ),
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f),
                    focusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unfocusedLabelColor = MaterialTheme.colorScheme.onSurfaceVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("downloads_template_input")
            )

            Text(
                text = stringResource(R.string.downloads_template_tracknumber_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DownloadTemplateEngine.templateEditorChips.forEach { chip ->
                    val isActive = fieldValue.text.contains(chip)
                    Surface(
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                        } else {
                            Color.Transparent
                        },
                        border = BorderStroke(
                            width = 1.dp,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.onSurface.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            }
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { insertChip(chip) }
                            .testTag("downloads_template_chip_$chip")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = chip,
                                style = MaterialTheme.typography.bodyMedium.copy(
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                color = if (isActive) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            // Live preview card
            Surface(
                color = Color.Transparent,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("downloads_template_live_preview")
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.downloads_template_live_preview),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = previewFull,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Medium
                        ),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.downloads_template_without_album, previewNoAlbum),
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Text(
                text = stringResource(R.string.downloads_template_presets),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                presets.forEachIndexed { index, preset ->
                    val isSelected = fieldValue.text.trim() == preset
                    Surface(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.08f)
                        } else {
                            Color.Transparent
                        },
                        shape = CircleShape,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
                            }
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 52.dp)
                            .clip(CircleShape)
                            .clickable {
                                fieldValue = TextFieldValue(
                                    text = preset,
                                    selection = TextRange(preset.length)
                                )
                            }
                            .testTag("downloads_template_preset_$index")
                    ) {
                        Box(
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp)
                        ) {
                            Text(
                                text = preset,
                                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        fieldValue = TextFieldValue(
                            text = defaultTemplate,
                            selection = TextRange(defaultTemplate.length)
                        )
                    },
                    shape = CircleShape,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("downloads_template_reset_btn")
                ) {
                    Text(
                        text = stringResource(R.string.downloads_template_reset),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Button(
                    onClick = {
                        val cleaned = fieldValue.text.trim().ifBlank { defaultTemplate }
                        onSave(cleaned)
                        onBack()
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.surface
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .testTag("downloads_template_save_btn")
                ) {
                    Text(
                        text = stringResource(R.string.downloads_template_save),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}
