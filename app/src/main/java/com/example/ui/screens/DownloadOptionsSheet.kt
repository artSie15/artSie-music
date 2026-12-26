package com.example.ui.screens

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.StatFs
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.data.model.DownloadFormatOption
import com.example.data.model.DownloadLocationMode
import com.example.data.model.DownloadOptionsSheetState
import com.example.data.model.UserPreferences
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LocalLiquidGlassEnabled
import com.example.ui.theme.LocalThemePalette

@Composable
fun DownloadOptionsSheet(
    state: DownloadOptionsSheetState,
    prefs: UserPreferences,
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    reduceAnimation: Boolean = false,
    onDismiss: () -> Unit,
    onRename: (String) -> Unit,
    onChangeFolder: () -> Unit,
    onSelectFormat: (String) -> Unit,
    onRetryFormats: () -> Unit,
    onConfirmDownload: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val palette = LocalThemePalette.current
    val liquidGlassEnabled = LocalLiquidGlassEnabled.current
    val isLight = palette.isLight

    var showRenameDialog by remember { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val dismissThresholdPx = remember(density) { with(density) { 120.dp.toPx() } }

    val selected = state.selectedFormat
    val isSelectedVideo = selected?.isVideo == true

    val storageSummary = remember(prefs.downloadLocationMode, prefs.downloadCustomSafUri) {
        readDeviceStorageSummary(context)
    }
    val displayPath = remember(prefs.downloadLocationMode, prefs.downloadCustomSafUri, isSelectedVideo) {
        resolveDisplayFolderPath(context, prefs, isSelectedVideo)
    }

    val accent = MaterialTheme.colorScheme.tertiary
    val onAccent = MaterialTheme.colorScheme.onTertiary

    // Translucent frosted glass inner card styling when Liquid Glass is active
    val innerCardColor = when {
        !liquidGlassEnabled -> MaterialTheme.colorScheme.surface
        isLight -> Color.White.copy(alpha = 0.42f)
        else -> Color.White.copy(alpha = 0.06f)
    }
    val innerCardBorderColor = when {
        !liquidGlassEnabled -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
        isLight -> Color.White.copy(alpha = 0.68f)
        else -> Color.White.copy(alpha = 0.14f)
    }
    val dividerColor = if (liquidGlassEnabled) {
        if (isLight) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.12f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
    }
    val primaryTextColor = if (liquidGlassEnabled && !isLight) Color.White else MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = if (liquidGlassEnabled && !isLight) {
        Color.White.copy(alpha = 0.68f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    BackHandler(onBack = onDismiss)

    // Same-window overlay so LiquidGlassCard can refract the live screen behind the sheet
    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (isLight) 0.18f else 0.34f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            )
            .testTag("download_options_sheet")
    ) {
        LiquidGlassCard(
            cornerRadius = 28.dp,
            backdropLayer = backdropLayer,
            backdropCoordsProvider = backdropCoordsProvider,
            translationYProvider = { dragOffsetPx },
            blurRadiusDp = 12.dp,
            fallbackBlurRadiusDp = 14.dp,
            waveAmpDp = 1.95.dp,
            accentTint = palette.accent.copy(alpha = 0.35f),
            isLightOverride = isLight,
            reduceAnimation = reduceAnimation,
            shadowElevation = 24.dp,
            fallbackAlphaScale = 1.0f,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .graphicsLayer {
                    translationY = dragOffsetPx
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Drag handle (drag down to dismiss)
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (dragOffsetPx >= dismissThresholdPx) {
                                        onDismiss()
                                    }
                                    dragOffsetPx = 0f
                                },
                                onDragCancel = { dragOffsetPx = 0f },
                                onVerticalDrag = { _, dragAmount ->
                                    dragOffsetPx = (dragOffsetPx + dragAmount).coerceAtLeast(0f)
                                }
                            )
                        }
                        .padding(top = 12.dp, bottom = 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .width(40.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(primaryTextColor.copy(alpha = 0.38f))
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 520.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp)
                ) {
                    // Header card: thumbnail + duration badge + title + Rename button
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = innerCardColor,
                        border = BorderStroke(1.dp, innerCardBorderColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 12.dp, end = 6.dp, bottom = 10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(108.dp)
                                        .aspectRatio(16f / 10f)
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(MaterialTheme.colorScheme.surfaceVariant)
                                ) {
                                    ArtworkImage(
                                        artworkUri = state.track.artworkUri,
                                        contentDescription = stringResource(R.string.cd_download_sheet_thumb),
                                        preferHd = true,
                                        modifier = Modifier.matchParentSize()
                                    )
                                    if (state.track.durationMs > 0L) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(5.dp)
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(Color.Black.copy(alpha = 0.72f))
                                                .padding(horizontal = 5.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = DownloadFormatOption.formatDurationBadge(state.track.durationMs),
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelSmall.copy(
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            )
                                        }
                                    }
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = state.customFileName,
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = primaryTextColor,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (state.track.artist.isNotBlank()) {
                                        Spacer(Modifier.height(2.dp))
                                        Text(
                                            text = state.track.artist,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = secondaryTextColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                TextButton(
                                    onClick = { showRenameDialog = true },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("download_sheet_rename_btn")
                                ) {
                                    Text(
                                        text = stringResource(R.string.download_sheet_rename),
                                        color = MaterialTheme.colorScheme.secondary,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
                                    )
                                }
                            }

                            HorizontalDivider(
                                color = dividerColor,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )

                            // Destination path & storage summary row
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 12.dp, top = 8.dp, end = 6.dp, bottom = 8.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(primaryTextColor.copy(alpha = 0.14f))
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Download,
                                        contentDescription = stringResource(R.string.cd_download_path_icon),
                                        tint = primaryTextColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.download_sheet_path_prefix, displayPath),
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                        color = primaryTextColor,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.download_sheet_storage_summary,
                                            storageSummary.first,
                                            storageSummary.second
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = secondaryTextColor,
                                        maxLines = 1
                                    )
                                }

                                TextButton(
                                    onClick = onChangeFolder,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("download_sheet_change_path_btn")
                                ) {
                                    Text(
                                        text = stringResource(R.string.download_sheet_change),
                                        color = MaterialTheme.colorScheme.secondary,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium)
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // Formats card (Music & Video)
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = innerCardColor,
                        border = BorderStroke(1.dp, innerCardBorderColor),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 16.dp)
                        ) {
                            // Music section header
                            FormatSectionHeader(
                                title = stringResource(R.string.download_sheet_music),
                                icon = Icons.Rounded.MusicNote,
                                badgeShape = CircleShape,
                                accentColor = accent,
                                iconTint = onAccent,
                                titleColor = primaryTextColor
                            )
                            Spacer(Modifier.height(10.dp))

                            if (state.audioFormats.isEmpty() && state.isLoadingFormats) {
                                FormatLoadingRow(secondaryTextColor = secondaryTextColor)
                            } else if (state.audioFormats.isNotEmpty()) {
                                FormatOptionGrid(
                                    options = state.audioFormats,
                                    selectedId = selected?.id,
                                    accentColor = accent,
                                    primaryTextColor = primaryTextColor,
                                    secondaryTextColor = secondaryTextColor,
                                    onSelect = onSelectFormat
                                )
                            } else {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp)
                                ) {
                                    Text(
                                        text = state.errorMessage
                                            ?: stringResource(R.string.download_sheet_no_audio),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = secondaryTextColor,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (state.track.isResolvableOnlineTrack && !state.errorMessage.isNullOrBlank()) {
                                        TextButton(
                                            onClick = onRetryFormats,
                                            modifier = Modifier
                                                .heightIn(min = 48.dp)
                                                .testTag("download_sheet_audio_retry_btn")
                                        ) {
                                            Text(
                                                text = stringResource(R.string.download_sheet_retry),
                                                color = accent
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(18.dp))

                            // Video section header
                            FormatSectionHeader(
                                title = stringResource(R.string.download_sheet_video),
                                icon = Icons.Rounded.PlayArrow,
                                badgeShape = RoundedCornerShape(6.dp),
                                accentColor = accent,
                                iconTint = onAccent,
                                titleColor = primaryTextColor
                            )
                            Spacer(Modifier.height(10.dp))

                            when {
                                state.isLoadingFormats && state.videoFormats.isEmpty() -> {
                                    FormatLoadingRow(secondaryTextColor = secondaryTextColor)
                                }
                                state.videoFormats.isNotEmpty() -> {
                                    FormatOptionGrid(
                                        options = state.videoFormats,
                                        selectedId = selected?.id,
                                        accentColor = accent,
                                        primaryTextColor = primaryTextColor,
                                        secondaryTextColor = secondaryTextColor,
                                        onSelect = onSelectFormat
                                    )
                                }
                                else -> {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp)
                                    ) {
                                        Text(
                                            text = state.errorMessage
                                                ?: stringResource(R.string.download_sheet_no_video),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = secondaryTextColor,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (state.track.isYouTubeMusicTrack && !state.errorMessage.isNullOrBlank()) {
                                            TextButton(
                                                onClick = onRetryFormats,
                                                modifier = Modifier
                                                    .heightIn(min = 48.dp)
                                                    .testTag("download_sheet_retry_btn")
                                            ) {
                                                Text(
                                                    text = stringResource(R.string.download_sheet_retry),
                                                    color = accent
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            if (state.isLoadingFormats && (state.audioFormats.isNotEmpty() || state.videoFormats.isNotEmpty())) {
                                Spacer(Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = accent,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.download_sheet_loading_formats),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = secondaryTextColor
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                }

                // Bottom pinned full-width DOWNLOAD pill button
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                ) {
                    Button(
                        onClick = onConfirmDownload,
                        enabled = selected != null,
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = accent,
                            contentColor = onAccent,
                            disabledContainerColor = primaryTextColor.copy(alpha = 0.16f),
                            disabledContentColor = secondaryTextColor
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("download_sheet_confirm_btn")
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(26.dp)
                                .clip(CircleShape)
                                .background(onAccent)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = accent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        val ctaText = if (selected != null && selected.container.isNotBlank()) {
                            stringResource(R.string.download_sheet_cta_format, selected.container.uppercase())
                        } else {
                            stringResource(R.string.download_sheet_cta)
                        }
                        Text(
                            text = ctaText,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                        )
                    }
                }
            }
        }
    }

    if (showRenameDialog) {
        RenameDownloadDialog(
            initialName = state.customFileName,
            extension = selected?.ext ?: "m4a",
            onDismiss = { showRenameDialog = false },
            onSave = { newName ->
                onRename(newName)
                showRenameDialog = false
            }
        )
    }
}

@Composable
private fun FormatSectionHeader(
    title: String,
    icon: ImageVector,
    badgeShape: Shape,
    accentColor: Color,
    iconTint: Color,
    titleColor: Color
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(26.dp)
                .clip(badgeShape)
                .background(accentColor)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
            color = titleColor
        )
    }
}

@Composable
private fun FormatLoadingRow(secondaryTextColor: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
    ) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            color = MaterialTheme.colorScheme.tertiary,
            modifier = Modifier.size(18.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(R.string.download_sheet_loading_formats),
            style = MaterialTheme.typography.bodySmall,
            color = secondaryTextColor
        )
    }
}

@Composable
private fun FormatOptionGrid(
    options: List<DownloadFormatOption>,
    selectedId: String?,
    accentColor: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onSelect: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        options.chunked(2).forEach { rowItems ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                rowItems.forEach { option ->
                    FormatOptionCell(
                        option = option,
                        selected = option.id == selectedId,
                        accentColor = accentColor,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor,
                        onClick = { onSelect(option.id) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rowItems.size == 1) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun FormatOptionCell(
    option: DownloadFormatOption,
    selected: Boolean,
    accentColor: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val labelColor = if (selected) accentColor else primaryTextColor
    val containerColor = if (selected) accentColor.copy(alpha = 0.85f) else secondaryTextColor
    val sizeColor = if (selected) accentColor.copy(alpha = 0.85f) else secondaryTextColor

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp)
            .testTag("download_format_${option.id}")
    ) {
        // Crisp custom radio indicator matching reference screenshot
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(22.dp)
                .border(
                    width = if (selected) 2.dp else 1.5.dp,
                    color = if (selected) accentColor else secondaryTextColor.copy(alpha = 0.5f),
                    shape = CircleShape
                )
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(12.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
        }

        Spacer(Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = buildAnnotatedString {
                    withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.SemiBold)) {
                        append(option.label)
                    }
                    append(" ")
                    withStyle(SpanStyle(color = containerColor, fontWeight = FontWeight.Normal)) {
                        append("(${option.container})")
                    }
                },
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(1.dp))
            Text(
                text = option.formattedSubtitle,
                style = MaterialTheme.typography.labelSmall,
                color = sizeColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun RenameDownloadDialog(
    initialName: String,
    extension: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draft by remember(initialName) { mutableStateOf(initialName) }
    val cleanPreview = DownloadFormatOption.sanitizeBaseFileName(draft, fallback = initialName)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.download_sheet_rename_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text(stringResource(R.string.download_sheet_rename_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("download_rename_input")
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "$cleanPreview.$extension",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(cleanPreview) },
                enabled = draft.isNotBlank(),
                modifier = Modifier.testTag("download_rename_save_btn")
            ) {
                Text(stringResource(R.string.download_sheet_rename_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.download_sheet_rename_cancel))
            }
        }
    )
}

private fun resolveDisplayFolderPath(
    context: Context,
    prefs: UserPreferences,
    isVideo: Boolean
): String {
    return when (prefs.downloadLocationMode) {
        DownloadLocationMode.PUBLIC_MUSIC_ARTSONG -> {
            if (isVideo) "Movies/artSie/" else "Music/artSie/"
        }
        DownloadLocationMode.PRIVATE_HIDDEN -> {
            if (isVideo) "Offline Videos/" else "Private Offline/"
        }
        DownloadLocationMode.CUSTOM_SAF -> {
            val uriStr = prefs.downloadCustomSafUri
            if (uriStr.isNullOrBlank()) {
                "Custom Folder"
            } else {
                val docName = runCatching {
                    DocumentFile.fromTreeUri(context, Uri.parse(uriStr))?.name
                }.getOrNull()
                if (!docName.isNullOrBlank()) {
                    "/$docName/"
                } else {
                    Uri.parse(uriStr).lastPathSegment?.substringAfter(':') ?: "Custom Folder"
                }
            }
        }
    }
}

private fun readDeviceStorageSummary(context: Context): Pair<String, String> {
    return runCatching {
        val target = Environment.getDataDirectory() ?: context.filesDir
        val stat = StatFs(target.path)
        val freeBytes = stat.availableBytes
        val totalBytes = stat.totalBytes
        DownloadFormatOption.formatStorageGb(freeBytes) to DownloadFormatOption.formatStorageGb(totalBytes)
    }.getOrElse {
        "0.0GB" to "0.0GB"
    }
}
