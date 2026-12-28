package com.example.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.documentfile.provider.DocumentFile
import com.example.R
import com.example.data.model.AudioCodec
import com.example.data.model.DownloadFormatOption
import com.example.data.model.DownloadLocationMode
import com.example.data.model.DownloadOptionsSheetState
import com.example.data.model.UserPreferences
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LocalLiquidGlassEnabled
import com.example.ui.theme.LocalThemePalette
import java.util.Locale

private data class AudioFormatFamily(
    val key: String,
    val displayName: String,
    val codecDescription: String,
    val extension: String,
    val options: List<DownloadFormatOption>
) {
    val bestOption: DownloadFormatOption
        get() = options.maxWithOrNull(
            compareBy<DownloadFormatOption> { it.bitrateKbps }.thenBy { it.estimatedSizeBytes }
        ) ?: options.first()
}

private data class VideoTierChoice(
    val tierHeight: Int,
    val shortLabel: String,
    val option: DownloadFormatOption
)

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
    var showQualityPicker by remember { mutableStateOf(false) }
    var showContainerPicker by remember { mutableStateOf(false) }
    var expandAllVideoQualities by remember(state.track.id) { mutableStateOf(false) }
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }
    val dismissThresholdPx = remember(density) { with(density) { 120.dp.toPx() } }

    val selected = state.selectedFormat
    // Track active mode tab explicitly so switching to Video before formats arrive or toggling back works smoothly
    var activeTabIsVideo by remember(state.track.id) {
        mutableStateOf(selected?.isVideo == true)
    }

    val audioFamilies = remember(state.audioFormats) {
        groupAudioFormatFamilies(state.audioFormats)
    }
    val videoContainers = remember(state.videoFormats) {
        groupVideoContainers(state.videoFormats)
    }

    val activeAudioFamily = remember(audioFamilies, selected) {
        audioFamilies.firstOrNull { family ->
            family.options.any { it.id == selected?.id }
        } ?: audioFamilies.firstOrNull()
    }
    val activeAudioOption = remember(activeAudioFamily, selected) {
        activeAudioFamily?.options?.firstOrNull { it.id == selected?.id }
            ?: activeAudioFamily?.bestOption
    }

    val activeVideoContainer = remember(videoContainers, selected) {
        videoContainers.keys.firstOrNull { key ->
            videoContainers[key].orEmpty().any { it.option.id == selected?.id }
        } ?: videoContainers.keys.firstOrNull() ?: "MP4"
    }
    val activeVideoTiers = remember(videoContainers, activeVideoContainer) {
        videoContainers[activeVideoContainer].orEmpty()
    }
    val activeVideoChoice = remember(activeVideoTiers, selected) {
        activeVideoTiers.firstOrNull { it.option.id == selected?.id }
            ?: activeVideoTiers.firstOrNull { it.tierHeight == 720 }
            ?: activeVideoTiers.firstOrNull()
    }

    val effectiveSelected = if (activeTabIsVideo) activeVideoChoice?.option else activeAudioOption
    val headerExtension = (effectiveSelected?.ext?.takeIf { it.isNotBlank() }
        ?: if (activeTabIsVideo) "mp4" else "opus").lowercase(Locale.US)

    val saveFolderName = remember(prefs.downloadLocationMode, prefs.downloadCustomSafUri, activeTabIsVideo) {
        resolveShortFolderName(context, prefs, activeTabIsVideo)
    }

    val accent = MaterialTheme.colorScheme.tertiary
    val onAccent = MaterialTheme.colorScheme.onTertiary

    val primaryTextColor = if (liquidGlassEnabled && !isLight) Color.White else MaterialTheme.colorScheme.onSurface
    val secondaryTextColor = if (liquidGlassEnabled && !isLight) {
        Color.White.copy(alpha = 0.68f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val trackBgColor = if (liquidGlassEnabled) {
        if (isLight) Color.Black.copy(alpha = 0.06f) else Color.White.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    }
    val activeSegmentColor = if (liquidGlassEnabled) {
        if (isLight) Color.White.copy(alpha = 0.78f) else Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardUnselectedBg = if (liquidGlassEnabled) {
        if (isLight) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.04f)
    } else {
        MaterialTheme.colorScheme.surface
    }
    val cardSelectedBg = accent.copy(alpha = if (isLight) 0.12f else 0.14f)
    val cardUnselectedBorder = if (liquidGlassEnabled) {
        if (isLight) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
    }

    BackHandler(onBack = onDismiss)

    Box(
        contentAlignment = Alignment.BottomCenter,
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = if (isLight) 0.20f else 0.42f))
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
            accentTint = palette.accent.copy(alpha = 0.28f),
            isLightOverride = isLight,
            reduceAnimation = reduceAnimation,
            shadowElevation = 24.dp,
            fallbackAlphaScale = 1.0f,
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .graphicsLayer { translationY = dragOffsetPx }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                // Drag handle
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = {
                                    if (dragOffsetPx >= dismissThresholdPx) onDismiss()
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
                            .width(38.dp)
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(primaryTextColor.copy(alpha = 0.36f))
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 560.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 18.dp)
                ) {
                    // Header row: square thumbnail + duration badge | title + .ext | pencil edit
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 18.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(64.dp)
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
                                        .padding(4.dp)
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Color.Black.copy(alpha = 0.78f))
                                        .padding(horizontal = 5.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = formatCompactDurationBadge(state.track.durationMs),
                                        color = Color.White,
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.width(14.dp))

                        Text(
                            text = buildAnnotatedString {
                                withStyle(
                                    SpanStyle(
                                        color = primaryTextColor,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                ) {
                                    append(state.customFileName)
                                }
                                withStyle(
                                    SpanStyle(
                                        color = secondaryTextColor,
                                        fontWeight = FontWeight.Normal
                                    )
                                ) {
                                    append(".$headerExtension")
                                }
                            },
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 16.sp,
                                lineHeight = 22.sp
                            ),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )

                        Spacer(Modifier.width(4.dp))

                        IconButton(
                            onClick = { showRenameDialog = true },
                            modifier = Modifier.testTag("download_rename_btn")
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Edit,
                                contentDescription = stringResource(R.string.download_sheet_cd_edit_name),
                                tint = secondaryTextColor,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // Segmented Audio only | Video pill toggle
                    ModeSegmentedToggle(
                        isVideoSelected = activeTabIsVideo,
                        trackBgColor = trackBgColor,
                        activeSegmentColor = activeSegmentColor,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor,
                        onSelectAudio = {
                            activeTabIsVideo = false
                            activeAudioOption?.let { onSelectFormat(it.id) }
                        },
                        onSelectVideo = {
                            activeTabIsVideo = true
                            activeVideoChoice?.option?.let { onSelectFormat(it.id) }
                        }
                    )

                    Spacer(Modifier.height(18.dp))

                    AnimatedContent(
                        targetState = activeTabIsVideo,
                        transitionSpec = {
                            val dur = if (reduceAnimation) 0 else 160
                            fadeIn(tween(dur)) togetherWith fadeOut(tween(dur))
                        },
                        label = "download_mode_body"
                    ) { isVideoMode ->
                        if (!isVideoMode) {
                            // Audio only mode
                            Column(modifier = Modifier.fillMaxWidth()) {
                                SectionEyebrow(
                                    text = stringResource(R.string.download_sheet_section_format),
                                    color = secondaryTextColor
                                )
                                Spacer(Modifier.height(10.dp))

                                when {
                                    audioFamilies.isNotEmpty() -> {
                                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                            audioFamilies.forEach { family ->
                                                val isFamilySelected = family.key == activeAudioFamily?.key
                                                AudioFormatRadioCard(
                                                    family = family,
                                                    selected = isFamilySelected,
                                                    accentColor = accent,
                                                    selectedBg = cardSelectedBg,
                                                    unselectedBg = cardUnselectedBg,
                                                    unselectedBorder = cardUnselectedBorder,
                                                    primaryTextColor = primaryTextColor,
                                                    secondaryTextColor = secondaryTextColor,
                                                    onClick = {
                                                        onSelectFormat(family.bestOption.id)
                                                    }
                                                )
                                            }
                                        }
                                        if (state.isLoadingFormats) {
                                            Spacer(Modifier.height(8.dp))
                                            LoadingFormatsInlineRow(
                                                accentColor = accent,
                                                secondaryTextColor = secondaryTextColor
                                            )
                                        }
                                    }
                                    state.isLoadingFormats -> {
                                        LoadingFormatsInlineRow(
                                            accentColor = accent,
                                            secondaryTextColor = secondaryTextColor
                                        )
                                    }
                                    else -> {
                                        EmptyFormatsMessage(
                                            text = state.errorMessage ?: stringResource(R.string.download_sheet_no_audio),
                                            secondaryTextColor = secondaryTextColor,
                                            accentColor = accent,
                                            onRetry = onRetryFormats
                                        )
                                    }
                                }

                                Spacer(Modifier.height(18.dp))

                                // Quality chevron row
                                val familyOptions = activeAudioFamily?.options.orEmpty()
                                val hasMultipleQualities = familyOptions.size > 1
                                val qualitySummary = activeAudioOption?.let { opt ->
                                    val isBest = opt.id == activeAudioFamily?.bestOption?.id
                                    val qualityTag = if (isBest) {
                                        stringResource(R.string.download_sheet_quality_best)
                                    } else {
                                        "${opt.bitrateKbps} kbps"
                                    }
                                    val sizeLabel = formatCompactSize(opt.estimatedSizeBytes)
                                    if (sizeLabel != null) "$qualityTag · $sizeLabel" else qualityTag
                                } ?: "—"

                                SheetSettingRow(
                                    icon = Icons.Outlined.HighQuality,
                                    label = stringResource(R.string.download_sheet_row_quality),
                                    value = qualitySummary,
                                    showChevron = hasMultipleQualities,
                                    primaryTextColor = primaryTextColor,
                                    secondaryTextColor = secondaryTextColor,
                                    onClick = if (hasMultipleQualities) {
                                        { showQualityPicker = true }
                                    } else null,
                                    testTag = "download_quality_row"
                                )

                                // Save to chevron row
                                SheetSettingRow(
                                    icon = Icons.Outlined.Folder,
                                    label = stringResource(R.string.download_sheet_row_save_to),
                                    value = saveFolderName,
                                    showChevron = true,
                                    primaryTextColor = primaryTextColor,
                                    secondaryTextColor = secondaryTextColor,
                                    onClick = onChangeFolder,
                                    testTag = "download_change_folder_btn"
                                )
                            }
                        } else {
                            // Video mode
                            Column(modifier = Modifier.fillMaxWidth()) {
                                SectionEyebrow(
                                    text = stringResource(R.string.download_sheet_section_quality),
                                    color = secondaryTextColor
                                )
                                Spacer(Modifier.height(10.dp))

                                when {
                                    state.isLoadingFormats && activeVideoTiers.isEmpty() -> {
                                        LoadingFormatsInlineRow(
                                            accentColor = accent,
                                            secondaryTextColor = secondaryTextColor
                                        )
                                    }
                                    activeVideoTiers.isEmpty() -> {
                                        EmptyFormatsMessage(
                                            text = state.errorMessage ?: stringResource(R.string.download_sheet_no_video),
                                            secondaryTextColor = secondaryTextColor,
                                            accentColor = accent,
                                            onRetry = onRetryFormats
                                        )
                                    }
                                    else -> {
                                        VideoQualityGrid(
                                            tiers = activeVideoTiers,
                                            selectedOptionId = activeVideoChoice?.option?.id,
                                            expanded = expandAllVideoQualities,
                                            accentColor = accent,
                                            selectedBg = cardSelectedBg,
                                            unselectedBg = cardUnselectedBg,
                                            unselectedBorder = cardUnselectedBorder,
                                            primaryTextColor = primaryTextColor,
                                            secondaryTextColor = secondaryTextColor,
                                            onSelectTier = { optionId -> onSelectFormat(optionId) },
                                            onToggleExpand = { expandAllVideoQualities = !expandAllVideoQualities }
                                        )
                                    }
                                }

                                Spacer(Modifier.height(18.dp))

                                // Container chevron row
                                val hasMultipleContainers = videoContainers.size > 1
                                SheetSettingRow(
                                    icon = Icons.Outlined.Description,
                                    label = stringResource(R.string.download_sheet_row_container),
                                    value = activeVideoContainer,
                                    showChevron = hasMultipleContainers,
                                    primaryTextColor = primaryTextColor,
                                    secondaryTextColor = secondaryTextColor,
                                    onClick = if (hasMultipleContainers) {
                                        { showContainerPicker = true }
                                    } else null,
                                    testTag = "download_container_row"
                                )

                                // Save to chevron row
                                SheetSettingRow(
                                    icon = Icons.Outlined.Folder,
                                    label = stringResource(R.string.download_sheet_row_save_to),
                                    value = saveFolderName,
                                    showChevron = true,
                                    primaryTextColor = primaryTextColor,
                                    secondaryTextColor = secondaryTextColor,
                                    onClick = onChangeFolder,
                                    testTag = "download_change_folder_btn"
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                }

                // Bottom pinned full-width pill CTA
                val ctaTargetLabel = if (activeTabIsVideo) {
                    activeVideoChoice?.shortLabel
                } else {
                    activeAudioFamily?.displayName
                }
                val ctaSizeLabel = formatCompactSize(effectiveSelected?.estimatedSizeBytes ?: -1L)
                val ctaText = when {
                    ctaTargetLabel != null && ctaSizeLabel != null ->
                        stringResource(R.string.download_sheet_cta_download_with_size, ctaTargetLabel, ctaSizeLabel)
                    ctaTargetLabel != null ->
                        stringResource(R.string.download_sheet_cta_download_plain, ctaTargetLabel)
                    else -> stringResource(R.string.download_sheet_cta)
                }
                val canDownload = effectiveSelected != null && !state.isLoadingFormats

                Button(
                    onClick = {
                        // Ensure ViewModel's selected format matches the visible tab before confirming
                        effectiveSelected?.let { onSelectFormat(it.id) }
                        onConfirmDownload()
                    },
                    enabled = canDownload,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = onAccent,
                        disabledContainerColor = accent.copy(alpha = 0.35f),
                        disabledContentColor = onAccent.copy(alpha = 0.65f)
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 18.dp, end = 18.dp, top = 4.dp, bottom = 18.dp)
                        .height(52.dp)
                        .testTag("download_confirm_btn")
                ) {
                    Text(
                        text = ctaText,
                        style = MaterialTheme.typography.titleSmall.copy(
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.2.sp
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    if (showRenameDialog) {
        RenameDownloadDialog(
            initialName = state.customFileName,
            extension = headerExtension,
            onDismiss = { showRenameDialog = false },
            onSave = { updated ->
                onRename(updated)
                showRenameDialog = false
            }
        )
    }

    if (showQualityPicker && activeAudioFamily != null) {
        AudioQualityPickerDialog(
            family = activeAudioFamily,
            selectedOptionId = activeAudioOption?.id,
            onDismiss = { showQualityPicker = false },
            onSelect = { optionId ->
                onSelectFormat(optionId)
                showQualityPicker = false
            }
        )
    }

    if (showContainerPicker && videoContainers.size > 1) {
        VideoContainerPickerDialog(
            containers = videoContainers.keys.toList(),
            selectedContainer = activeVideoContainer,
            onDismiss = { showContainerPicker = false },
            onSelect = { container ->
                val targetTiers = videoContainers[container].orEmpty()
                val sameTier = activeVideoChoice?.let { cur ->
                    targetTiers.firstOrNull { it.tierHeight == cur.tierHeight }
                }
                val chosen = sameTier ?: targetTiers.firstOrNull { it.tierHeight == 720 } ?: targetTiers.firstOrNull()
                chosen?.option?.id?.let(onSelectFormat)
                showContainerPicker = false
            }
        )
    }
}

@Composable
private fun ModeSegmentedToggle(
    isVideoSelected: Boolean,
    trackBgColor: Color,
    activeSegmentColor: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onSelectAudio: () -> Unit,
    onSelectVideo: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = trackBgColor,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SegmentedTogglePill(
                label = stringResource(R.string.download_sheet_audio_only),
                icon = Icons.Rounded.Headphones,
                selected = !isVideoSelected,
                activeBgColor = activeSegmentColor,
                primaryTextColor = primaryTextColor,
                secondaryTextColor = secondaryTextColor,
                onClick = onSelectAudio,
                testTag = "download_mode_audio_tab",
                modifier = Modifier.weight(1f)
            )
            SegmentedTogglePill(
                label = stringResource(R.string.download_sheet_video),
                icon = Icons.Rounded.Videocam,
                selected = isVideoSelected,
                activeBgColor = activeSegmentColor,
                primaryTextColor = primaryTextColor,
                secondaryTextColor = secondaryTextColor,
                onClick = onSelectVideo,
                testTag = "download_mode_video_tab",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SegmentedTogglePill(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    activeBgColor: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val contentColor = if (selected) primaryTextColor else secondaryTextColor
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) activeBgColor else Color.Transparent,
        tonalElevation = if (selected) 2.dp else 0.dp,
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Tab, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge.copy(
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = contentColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SectionEyebrow(
    text: String,
    color: Color
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium.copy(
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.8.sp
        ),
        color = color
    )
}

@Composable
private fun AudioFormatRadioCard(
    family: AudioFormatFamily,
    selected: Boolean,
    accentColor: Color,
    selectedBg: Color,
    unselectedBg: Color,
    unselectedBorder: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onClick: () -> Unit
) {
    val borderColor = if (selected) accentColor else unselectedBorder
    val borderWidth = if (selected) 2.dp else 1.dp
    val bgColor = if (selected) selectedBg else unselectedBg

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(borderWidth, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag("download_format_family_${family.key}")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            // Circular radio indicator
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(22.dp)
                    .border(
                        width = if (selected) 2.dp else 1.6.dp,
                        color = if (selected) accentColor else secondaryTextColor.copy(alpha = 0.72f),
                        shape = CircleShape
                    )
            ) {
                if (selected) {
                    Box(
                        modifier = Modifier
                            .size(11.dp)
                            .clip(CircleShape)
                            .background(accentColor)
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = family.displayName,
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold
                    ),
                    color = primaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(1.dp))
                Text(
                    text = stringResource(
                        R.string.download_sheet_format_original_stream,
                        family.codecDescription
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = secondaryTextColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun VideoQualityGrid(
    tiers: List<VideoTierChoice>,
    selectedOptionId: String?,
    expanded: Boolean,
    accentColor: Color,
    selectedBg: Color,
    unselectedBg: Color,
    unselectedBorder: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onSelectTier: (String) -> Unit,
    onToggleExpand: () -> Unit
) {
    val shouldCollapse = !expanded && tiers.size > 6
    val visibleTiers = if (shouldCollapse) tiers.take(5) else tiers
    val hiddenCount = (tiers.size - visibleTiers.size).coerceAtLeast(0)
    val lowestLabel = tiers.lastOrNull()?.shortLabel.orEmpty()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val cells: List<@Composable (Modifier) -> Unit> = buildList {
            visibleTiers.forEach { choice ->
                add { mod ->
                    VideoQualityTile(
                        title = choice.shortLabel,
                        subtitle = formatCompactSize(choice.option.estimatedSizeBytes) ?: "—",
                        selected = choice.option.id == selectedOptionId,
                        accentColor = accentColor,
                        selectedBg = selectedBg,
                        unselectedBg = unselectedBg,
                        unselectedBorder = unselectedBorder,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor,
                        onClick = { onSelectTier(choice.option.id) },
                        testTag = "download_video_tier_${choice.tierHeight}",
                        modifier = mod
                    )
                }
            }
            if (shouldCollapse && hiddenCount > 0) {
                add { mod ->
                    VideoQualityTile(
                        title = stringResource(R.string.download_sheet_more_qualities, hiddenCount),
                        subtitle = stringResource(R.string.download_sheet_down_to, lowestLabel),
                        selected = false,
                        accentColor = accentColor,
                        selectedBg = selectedBg,
                        unselectedBg = unselectedBg,
                        unselectedBorder = unselectedBorder,
                        primaryTextColor = primaryTextColor,
                        secondaryTextColor = secondaryTextColor,
                        onClick = onToggleExpand,
                        testTag = "download_video_more_tiers_btn",
                        modifier = mod
                    )
                }
            }
        }

        cells.chunked(3).forEach { rowCells ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                rowCells.forEach { cell -> cell(Modifier.weight(1f)) }
                repeat(3 - rowCells.size) {
                    Spacer(Modifier.weight(1f))
                }
            }
        }

        if (expanded && tiers.size > 6) {
            TextButton(
                onClick = onToggleExpand,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(
                    text = stringResource(R.string.download_sheet_show_less),
                    color = accentColor,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}

@Composable
private fun VideoQualityTile(
    title: String,
    subtitle: String,
    selected: Boolean,
    accentColor: Color,
    selectedBg: Color,
    unselectedBg: Color,
    unselectedBorder: Color,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) selectedBg else unselectedBg,
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) accentColor else unselectedBorder
        ),
        modifier = modifier
            .heightIn(min = 66.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.RadioButton, onClick = onClick)
            .testTag(testTag)
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = primaryTextColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
                color = secondaryTextColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SheetSettingRow(
    icon: ImageVector,
    label: String,
    value: String,
    showChevron: Boolean,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    onClick: (() -> Unit)?,
    testTag: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .clip(RoundedCornerShape(12.dp))
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = 4.dp, vertical = 10.dp)
            .testTag(testTag)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = secondaryTextColor,
            modifier = Modifier.size(21.dp)
        )
        Spacer(Modifier.width(14.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge.copy(
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium
            ),
            color = primaryTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            color = secondaryTextColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (showChevron) {
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = stringResource(R.string.download_sheet_cd_open_setting, label),
                tint = secondaryTextColor.copy(alpha = 0.72f),
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
private fun LoadingFormatsInlineRow(
    accentColor: Color,
    secondaryTextColor: Color
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 14.dp)
    ) {
        CircularProgressIndicator(
            strokeWidth = 2.dp,
            color = accentColor,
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
private fun EmptyFormatsMessage(
    text: String,
    secondaryTextColor: Color,
    accentColor: Color,
    onRetry: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = secondaryTextColor,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        TextButton(
            onClick = onRetry,
            modifier = Modifier.testTag("download_retry_formats_btn")
        ) {
            Text(
                text = stringResource(R.string.download_sheet_retry),
                color = accentColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
private fun AudioQualityPickerDialog(
    family: AudioFormatFamily,
    selectedOptionId: String?,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    val bestId = family.bestOption.id
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.download_sheet_quality_picker_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                family.options.sortedByDescending { it.bitrateKbps }.forEach { opt ->
                    val isSelected = opt.id == selectedOptionId
                    val isBest = opt.id == bestId
                    val label = if (isBest) {
                        "${stringResource(R.string.download_sheet_quality_best)} · ${opt.bitrateKbps} kbps"
                    } else {
                        "${opt.bitrateKbps} kbps"
                    }
                    val size = formatCompactSize(opt.estimatedSizeBytes)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(opt.id) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(20.dp)
                                .border(
                                    width = if (isSelected) 2.dp else 1.5.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                        ) {
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.tertiary)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        if (size != null) {
                            Text(
                                text = size,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.download_sheet_rename_cancel))
            }
        }
    )
}

@Composable
private fun VideoContainerPickerDialog(
    containers: List<String>,
    selectedContainer: String,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.download_sheet_container_picker_title),
                style = MaterialTheme.typography.titleMedium
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                containers.forEach { container ->
                    val isSelected = container == selectedContainer
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { onSelect(container) }
                            .padding(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(20.dp)
                                .border(
                                    width = if (isSelected) 2.dp else 1.5.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outline,
                                    shape = CircleShape
                                )
                        ) {
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.tertiary)
                                )
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = container,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.download_sheet_rename_cancel))
            }
        }
    )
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

private fun groupAudioFormatFamilies(options: List<DownloadFormatOption>): List<AudioFormatFamily> {
    if (options.isEmpty()) return emptyList()
    val grouped = options.groupBy { opt ->
        val ext = opt.ext.lowercase(Locale.US)
        when {
            ext == "opus" || opt.codec == AudioCodec.OPUS || opt.codecLabel.contains("opus", ignoreCase = true) -> "opus"
            ext == "m4a" || ext == "mp4" || opt.codec == AudioCodec.M4A || opt.codecLabel.contains("aac", ignoreCase = true) -> "m4a"
            ext == "mp3" || opt.codec == AudioCodec.MP3 -> "mp3"
            ext == "flac" || opt.codec == AudioCodec.FLAC -> "flac"
            ext == "webm" || ext == "weba" -> "webm"
            else -> ext.ifBlank { opt.container.lowercase(Locale.US) }
        }
    }
    val preferredOrder = listOf("opus", "m4a", "flac", "mp3", "webm")
    return grouped.entries
        .sortedBy { (key, _) -> preferredOrder.indexOf(key).let { if (it == -1) 99 else it } }
        .map { (key, list) ->
            val display = when (key) {
                "opus" -> "Opus"
                "m4a" -> "M4A"
                "mp3" -> "MP3"
                "flac" -> "FLAC"
                "webm" -> "WebM"
                else -> key.uppercase(Locale.US)
            }
            val codecDesc = when (key) {
                "opus" -> "Opus"
                "m4a" -> "AAC"
                "mp3" -> "MP3"
                "flac" -> "FLAC"
                "webm" -> "WebM"
                else -> list.first().codecLabel.ifBlank { display }
            }
            AudioFormatFamily(
                key = key,
                displayName = display,
                codecDescription = codecDesc,
                extension = list.first().ext.lowercase(Locale.US).ifBlank { key },
                options = list.sortedByDescending { it.bitrateKbps }
            )
        }
}

private fun groupVideoContainers(options: List<DownloadFormatOption>): Map<String, List<VideoTierChoice>> {
    if (options.isEmpty()) return emptyMap()
    val byContainer = options.groupBy { opt ->
        val ext = opt.ext.lowercase(Locale.US)
        when {
            ext == "mp4" || opt.container.equals("mp4", ignoreCase = true) -> "MP4"
            ext == "webm" || opt.container.equals("webm", ignoreCase = true) -> "WEBM"
            else -> opt.container.uppercase(Locale.US).ifBlank { "MP4" }
        }
    }
    val order = listOf("MP4", "WEBM")
    val sortedKeys = byContainer.keys.sortedBy { k -> order.indexOf(k).let { if (it == -1) 99 else it } }
    val result = LinkedHashMap<String, List<VideoTierChoice>>()
    for (key in sortedKeys) {
        val tiers = byContainer[key].orEmpty()
            .groupBy { opt -> canonicalShortTierHeight(opt) }
            .map { (height, group) ->
                val best = group.maxWithOrNull(
                    compareBy<DownloadFormatOption> { !it.isAdaptiveVideo }
                        .thenBy { it.bitrateKbps }
                        .thenBy { it.estimatedSizeBytes }
                ) ?: group.first()
                VideoTierChoice(
                    tierHeight = height,
                    shortLabel = shortVideoTierLabel(height, best.label),
                    option = best
                )
            }
            .sortedByDescending { it.tierHeight }
        if (tiers.isNotEmpty()) {
            result[key] = tiers
        }
    }
    return result
}

private fun canonicalShortTierHeight(opt: DownloadFormatOption): Int {
    val h = opt.heightPx
    val w = opt.widthPx
    val shortSide = if (w > 0 && h > 0) minOf(w, h) else h
    return when {
        shortSide >= 2000 -> 2160
        shortSide >= 1350 -> 1440
        shortSide >= 950 -> 1080
        shortSide >= 650 -> 720
        shortSide >= 420 -> 480
        shortSide >= 320 -> 360
        shortSide >= 200 -> 240
        shortSide >= 120 -> 144
        shortSide > 0 -> shortSide
        else -> 0
    }
}

private fun shortVideoTierLabel(tierHeight: Int, fallback: String): String = when {
    tierHeight >= 2160 -> "4K"
    tierHeight >= 1440 -> "1440p"
    tierHeight >= 1080 -> "1080p"
    tierHeight >= 720 -> "720p"
    tierHeight >= 480 -> "480p"
    tierHeight >= 360 -> "360p"
    tierHeight >= 240 -> "240p"
    tierHeight >= 144 -> "144p"
    tierHeight > 0 -> "${tierHeight}p"
    fallback.isNotBlank() -> fallback.replace(" HD", "", ignoreCase = true)
    else -> "Video"
}

private fun formatCompactSize(bytes: Long): String? {
    if (bytes <= 0L) return null
    val mb = bytes / (1024.0 * 1024.0)
    return when {
        mb >= 1024.0 -> String.format(Locale.US, "%.1f GB", mb / 1024.0)
        mb >= 100.0 -> String.format(Locale.US, "%.0f MB", mb)
        mb >= 10.0 -> String.format(Locale.US, "%.0f MB", mb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", (bytes / 1024.0).coerceAtLeast(1.0))
    }
}

private fun formatCompactDurationBadge(durationMs: Long): String {
    if (durationMs <= 0L) return "0:00"
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%d:%02d", minutes, seconds)
    }
}

private fun resolveShortFolderName(
    context: Context,
    prefs: UserPreferences,
    isVideo: Boolean
): String {
    return when (prefs.downloadLocationMode) {
        DownloadLocationMode.PUBLIC_MUSIC_ARTSONG -> "artSie"
        DownloadLocationMode.PRIVATE_HIDDEN -> if (isVideo) "Offline Videos" else "Private"
        DownloadLocationMode.CUSTOM_SAF -> {
            val uriStr = prefs.downloadCustomSafUri
            if (uriStr.isNullOrBlank()) {
                "Custom"
            } else {
                runCatching {
                    DocumentFile.fromTreeUri(context, Uri.parse(uriStr))?.name
                }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: Uri.parse(uriStr).lastPathSegment?.substringAfter(':')
                    ?: "Custom"
            }
        }
    }
}
