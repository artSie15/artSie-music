package com.example.ui.screens

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.model.LyricsDocument
import com.example.data.model.Track
import com.example.data.model.VideoQualityOption
import com.example.ui.components.ArtworkCutShape
import com.example.ui.components.ArtworkVisualSlot
import com.example.ui.components.CoverSlideState
import com.example.ui.components.SlidingCoverArtwork
import com.example.ui.components.formatDuration
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.abs

/**
 * Creates a curved sweeping arch clip aligned with [CurvedPosterScrubber] (portrait mode).
 * Sweeps gracefully upward from lower-left to higher-right matching the reference video.
 */
fun rememberPosterArchShape(leftLiftPx: Float, rightLiftPx: Float, dipPx: Float): GenericShape =
    GenericShape { size, _ ->
        val w = size.width
        val h = size.height
        val leftY = (h - leftLiftPx).coerceIn(0f, h)
        val rightY = (h - rightLiftPx).coerceIn(0f, h)
        val ctrlX = w * PosterCurveDefaults.PortraitCtrlXRatio
        val ctrlY = ((leftY + rightY) * 0.5f + dipPx).coerceAtMost(h)
        moveTo(0f, 0f)
        lineTo(w, 0f)
        lineTo(w, rightY)
        quadraticTo(ctrlX, ctrlY, 0f, leftY)
        close()
    }

/**
 * Creates a vertical curved right-edge clip aligned with [VerticalCurvedPosterScrubber] (landscape mode).
 * Sweeps gracefully rightward and upward from bottom-left to top-right matching the reference photo.
 */
fun rememberPosterSideArchShape(bottomInsetPx: Float, topInsetPx: Float, bowPx: Float): GenericShape =
    GenericShape { size, _ ->
        val w = size.width
        val h = size.height
        val bottomX = (w - bottomInsetPx).coerceIn(0f, w)
        val topX = (w - topInsetPx).coerceIn(0f, w)
        val ctrlX = ((bottomX + topX) * 0.5f + bowPx).coerceIn(0f, w)
        val ctrlY = h * PosterCurveDefaults.LandscapeCtrlYRatio
        moveTo(0f, 0f)
        lineTo(topX, 0f)
        quadraticTo(ctrlX, ctrlY, bottomX, h)
        lineTo(0f, h)
        close()
    }

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PosterArtworkHeader(
    track: Track,
    seekState: SmoothSeekState,
    accentColor: Color,
    reduceAnimation: Boolean,
    prevTrack: Track? = null,
    nextTrack: Track? = null,
    swipeDirection: Int = 1,
    coverSlideState: CoverSlideState? = null,
    sharedKey: String? = null,
    sheetRootCoords: LayoutCoordinates? = null,
    configKey: String = "",
    allowSlotMeasurement: Boolean = true,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    onLongPressArtwork: () -> Unit = {},
    showTitleOverlay: Boolean = true,
    mediaContent: (@Composable () -> Unit)? = null,
    onExitVideo: (() -> Unit)? = null,
    availableVideoQualities: List<VideoQualityOption> = emptyList(),
    activeVideoUri: String? = null,
    activeVideoQualityLabel: String? = null,
    isAutoVideoQuality: Boolean = true,
    isLoadingVideoQualities: Boolean = false,
    onSelectVideoQuality: ((VideoQualityOption) -> Unit)? = null,
    onBestPartClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val activeSlideState = coverSlideState ?: remember { CoverSlideState() }
    val density = LocalDensity.current
    val (leftLiftPx, rightLiftPx, dipPx) = remember(density) {
        with(density) {
            Triple(
                PosterCurveDefaults.PortraitLeftLift.toPx(),
                PosterCurveDefaults.PortraitRightLift.toPx(),
                PosterCurveDefaults.PortraitDip.toPx()
            )
        }
    }
    val archShape = remember(leftLiftPx, rightLiftPx, dipPx) {
        rememberPosterArchShape(
            leftLiftPx = leftLiftPx,
            rightLiftPx = rightLiftPx,
            dipPx = dipPx
        )
    }

    Box(modifier = modifier.fillMaxWidth()) {
        // Full-bleed poster artwork clipped along graceful bottom arch
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (allowSlotMeasurement &&
                        sheetRootCoords != null &&
                        sheetRootCoords.isAttached &&
                        coords.isAttached &&
                        onTargetArtworkMeasured != null
                    ) {
                        val box = sheetRootCoords.localBoundingBoxOf(coords, clipBounds = false)
                        onTargetArtworkMeasured(
                            ArtworkVisualSlot(
                                leftPx = box.left,
                                topPx = box.top,
                                rightPx = box.right,
                                bottomPx = box.bottom,
                                cutShape = ArtworkCutShape.POSTER_ARCH,
                                posterLeftLiftPx = leftLiftPx,
                                posterRightLiftPx = rightLiftPx,
                                posterDipPx = dipPx,
                                configKey = configKey
                            )
                        )
                    }
                }
                .then(
                    if (mediaContent != null) {
                        Modifier.graphicsLayer {
                            shape = archShape
                            clip = true
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                    } else {
                        Modifier.clip(archShape)
                    }
                )
                .onCoverLongPressNonBlocking(onLongPress = onLongPressArtwork)
        ) {
            if (mediaContent != null) {
                mediaContent()
            } else {
                SlidingCoverArtwork(
                    track = track,
                    prevTrack = prevTrack,
                    nextTrack = nextTrack,
                    state = activeSlideState,
                    reduceAnimation = reduceAnimation,
                    swipeDirection = swipeDirection,
                    sharedKey = sharedKey,
                    sharedClipShape = archShape,
                    slideGap = 14.dp,
                    targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                    contentDescriptionSuffix = "poster cover",
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Soft vignette scrims for top status bar & title contrast
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.44f),
                            0.35f to Color.Transparent,
                            0.68f to Color.Black.copy(alpha = 0.22f),
                            1.0f to Color.Black.copy(alpha = 0.62f)
                        )
                    )
            )

            // Optional title overlay (disabled in upgraded video-matched layout where title sits cleanly below)
            if (showTitleOverlay) {
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .graphicsLayer {
                            if (reduceAnimation) return@graphicsLayer
                            if (activeSlideState.isAnimatingTransition) {
                                val p = activeSlideState.transitionProgress.coerceIn(0f, 1f)
                                val dir = activeSlideState.commitDirection.toFloat()
                                val isOutgoing = track.id == activeSlideState.commitOutgoingTrack?.id
                                if (isOutgoing) {
                                    translationX = -dir * p * 28.dp.toPx()
                                    alpha = (1f - (p / 0.45f).coerceIn(0f, 1f))
                                } else {
                                    translationX = dir * (1f - p) * 28.dp.toPx()
                                    alpha = ((p - 0.30f) / 0.60f).coerceIn(0f, 1f)
                                }
                            } else if (activeSlideState.isDragging || abs(activeSlideState.dragOffsetPx) > 0.5f) {
                                val w = activeSlideState.containerWidthPx.coerceAtLeast(1f)
                                val frac = (activeSlideState.dragOffsetPx / w).coerceIn(-1f, 1f)
                                translationX = frac * 24.dp.toPx()
                                alpha = (1f - abs(frac) * 0.75f).coerceIn(0f, 1f)
                            }
                        }
                        .padding(start = 22.dp, end = 34.dp, top = 54.dp, bottom = 68.dp)
                ) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontFamily = FontFamily.Serif,
                            fontStyle = FontStyle.Italic,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = if (track.title.length > 22) 26.sp else 34.sp,
                            lineHeight = if (track.title.length > 22) 30.sp else 38.sp,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.65f),
                                blurRadius = 14f
                            )
                        ),
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = track.artist,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = FontFamily.Serif,
                            shadow = Shadow(
                                color = Color.Black.copy(alpha = 0.6f),
                                blurRadius = 8f
                            )
                        ),
                        color = Color.White.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (onBestPartClick != null) {
            BestPartArtworkButton(
                onClick = onBestPartClick,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 52.dp)
            )
        }

        if (onExitVideo != null && onSelectVideoQuality != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 6.dp, end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PosterVideoQualityPill(
                    availableQualities = availableVideoQualities,
                    activeVideoUri = activeVideoUri,
                    activeQualityLabel = activeVideoQualityLabel,
                    isAutoQuality = isAutoVideoQuality,
                    isLoading = isLoadingVideoQualities,
                    onSelectQuality = onSelectVideoQuality
                )
            }
        }

        // Curved sweeping arc scrubber hugging the bottom edge of the poster
        CurvedPosterScrubber(
            seekState = seekState,
            accentColor = accentColor,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        )
    }
}

/**
 * Full-bleed left artwork panel for Landscape Poster skin matching the reference photo,
 * clipped with a smooth vertical sweeping curve and paired with [VerticalCurvedPosterScrubber].
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun PosterLandscapeArtworkPanel(
    track: Track,
    seekState: SmoothSeekState,
    accentColor: Color,
    reduceAnimation: Boolean,
    prevTrack: Track? = null,
    nextTrack: Track? = null,
    swipeDirection: Int = 1,
    coverSlideState: CoverSlideState? = null,
    sharedKey: String? = null,
    sheetRootCoords: LayoutCoordinates? = null,
    configKey: String = "",
    allowSlotMeasurement: Boolean = true,
    onTargetArtworkMeasured: ((ArtworkVisualSlot) -> Unit)? = null,
    targetArtworkAlphaProvider: (() -> Float)? = null,
    onLongPressArtwork: () -> Unit = {},
    mediaContent: (@Composable () -> Unit)? = null,
    onExitVideo: (() -> Unit)? = null,
    availableVideoQualities: List<VideoQualityOption> = emptyList(),
    activeVideoUri: String? = null,
    activeVideoQualityLabel: String? = null,
    isAutoVideoQuality: Boolean = true,
    isLoadingVideoQualities: Boolean = false,
    onSelectVideoQuality: ((VideoQualityOption) -> Unit)? = null,
    onBestPartClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val activeSlideState = coverSlideState ?: remember { CoverSlideState() }
    val density = LocalDensity.current
    val (bottomInsetPx, topInsetPx, bowPx) = remember(density) {
        with(density) {
            Triple(
                PosterCurveDefaults.LandscapeBottomInset.toPx(),
                PosterCurveDefaults.LandscapeTopInset.toPx(),
                PosterCurveDefaults.LandscapeBow.toPx()
            )
        }
    }
    val sideArchShape = remember(bottomInsetPx, topInsetPx, bowPx) {
        rememberPosterSideArchShape(
            bottomInsetPx = bottomInsetPx,
            topInsetPx = topInsetPx,
            bowPx = bowPx
        )
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    if (allowSlotMeasurement &&
                        sheetRootCoords != null &&
                        sheetRootCoords.isAttached &&
                        coords.isAttached &&
                        onTargetArtworkMeasured != null
                    ) {
                        val box = sheetRootCoords.localBoundingBoxOf(coords, clipBounds = false)
                        onTargetArtworkMeasured(
                            ArtworkVisualSlot(
                                leftPx = box.left,
                                topPx = box.top,
                                rightPx = box.right,
                                bottomPx = box.bottom,
                                cutShape = ArtworkCutShape.ROUNDED_RECT,
                                configKey = configKey
                            )
                        )
                    }
                }
                .then(
                    if (mediaContent != null) {
                        Modifier.graphicsLayer {
                            shape = sideArchShape
                            clip = true
                            compositingStrategy = CompositingStrategy.Offscreen
                        }
                    } else {
                        Modifier.clip(sideArchShape)
                    }
                )
                .onCoverLongPressNonBlocking(onLongPress = onLongPressArtwork)
        ) {
            if (mediaContent != null) {
                mediaContent()
            } else {
                SlidingCoverArtwork(
                    track = track,
                    prevTrack = prevTrack,
                    nextTrack = nextTrack,
                    state = activeSlideState,
                    reduceAnimation = reduceAnimation,
                    swipeDirection = swipeDirection,
                    sharedKey = sharedKey,
                    sharedClipShape = sideArchShape,
                    slideGap = 14.dp,
                    targetArtworkAlphaProvider = targetArtworkAlphaProvider,
                    contentDescriptionSuffix = "landscape poster cover",
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Soft top vignette so clock / status bar stays crisp
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.28f),
                            0.25f to Color.Transparent,
                            1.0f to Color.Black.copy(alpha = 0.14f)
                        )
                    )
            )
        }

        if (seekState.isDragging) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = "${formatDuration(seekState.displayPositionMs)} / ${formatDuration(seekState.durationMs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accentColor,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }

        if (onBestPartClick != null) {
            BestPartArtworkButton(
                onClick = onBestPartClick,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 14.dp, bottom = 18.dp)
            )
        }

        if (onExitVideo != null && onSelectVideoQuality != null) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .statusBarsPadding()
                    .padding(top = 6.dp, start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PosterVideoQualityPill(
                    availableQualities = availableVideoQualities,
                    activeVideoUri = activeVideoUri,
                    activeQualityLabel = activeVideoQualityLabel,
                    isAutoQuality = isAutoVideoQuality,
                    isLoading = isLoadingVideoQualities,
                    onSelectQuality = onSelectVideoQuality
                )
            }
        }

        // Scoped to the right-edge curved strip so cover art stays freely swipeable and long-pressable
        VerticalCurvedPosterScrubber(
            seekState = seekState,
            accentColor = accentColor,
            showDragPill = false,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(PosterCurveDefaults.LandscapeStripWidth)
                .fillMaxHeight()
        )
    }
}

@Composable
fun BestPartArtworkButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = Color.Black.copy(alpha = 0.56f),
        border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.28f)),
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
            .minimumInteractiveComponentSize()
            .testTag("best_part_btn")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.MusicNote,
                contentDescription = stringResource(R.string.cd_best_part_button),
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = stringResource(R.string.best_part_label),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun PosterVideoQualityPill(
    availableQualities: List<VideoQualityOption>,
    activeVideoUri: String?,
    activeQualityLabel: String?,
    isAutoQuality: Boolean,
    isLoading: Boolean,
    onSelectQuality: (VideoQualityOption) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val activeOption = remember(availableQualities, activeVideoUri) {
        availableQualities.firstOrNull { !activeVideoUri.isNullOrBlank() && it.streamUrl == activeVideoUri }
    }
    val displayText = when {
        isAutoQuality -> stringResource(R.string.video_quality_auto)
        activeOption != null -> activeOption.shortPillLabel
        !activeQualityLabel.isNullOrBlank() -> activeQualityLabel
        isLoading -> "…"
        else -> stringResource(R.string.video_quality_auto)
    }

    Box(modifier = modifier) {
        Surface(
            onClick = { expanded = true },
            color = Color.Black.copy(alpha = 0.48f),
            border = BorderStroke(0.75.dp, Color.White.copy(alpha = 0.24f)),
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("poster_video_quality_btn")
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (isLoading && availableQualities.isEmpty()) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 1.5.dp,
                        modifier = Modifier.size(12.dp)
                    )
                }
                Text(
                    text = displayText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    maxLines = 1
                )
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowDown,
                    contentDescription = stringResource(R.string.cd_video_quality_selector),
                    tint = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = Color(0xF0181A20),
            modifier = Modifier.testTag("poster_video_quality_menu")
        ) {
            Text(
                text = stringResource(R.string.video_quality_picker_title),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
            )
            DropdownMenuItem(
                text = {
                    Column {
                        Text(
                            text = stringResource(R.string.video_quality_auto),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isAutoQuality) FontWeight.Bold else FontWeight.Medium
                            ),
                            color = if (isAutoQuality) Color.White else Color.White.copy(alpha = 0.88f)
                        )
                        Text(
                            text = stringResource(R.string.video_quality_auto_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.56f)
                        )
                    }
                },
                trailingIcon = if (isAutoQuality) {
                    {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = stringResource(R.string.video_quality_auto),
                            tint = Color.White,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                } else {
                    null
                },
                onClick = {
                    expanded = false
                    onSelectQuality(VideoQualityOption.autoOption())
                },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("video_quality_option_auto")
            )
            if (isLoading && availableQualities.isEmpty()) {
                DropdownMenuItem(
                    text = {
                        Text(
                            text = stringResource(R.string.video_quality_loading),
                            color = Color.White.copy(alpha = 0.8f)
                        )
                    },
                    onClick = {},
                    enabled = false
                )
            } else {
                availableQualities.forEachIndexed { index, option ->
                    val isSelected = !isAutoQuality && (
                        option.streamUrl == activeVideoUri ||
                            (activeOption == null && index == 0 && activeQualityLabel == option.shortPillLabel)
                        )
                    DropdownMenuItem(
                        text = {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = option.label,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = if (isSelected) Color.White else Color.White.copy(alpha = 0.88f)
                                )
                                Text(
                                    text = option.container,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White.copy(alpha = 0.56f)
                                )
                            }
                        },
                        trailingIcon = if (isSelected) {
                            {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = option.label,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            expanded = false
                            onSelectQuality(option)
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("video_quality_option_${option.heightPx.takeIf { it > 0 } ?: "auto"}")
                    )
                }
            }
        }
    }
}

@Composable
fun PosterLyricsColumn(
    track: Track,
    positionMs: Long = 0L,
    positionFlow: StateFlow<Long>? = null,
    lyricsDoc: LyricsDocument?,
    accentColor: Color,
    onOpenFullLyrics: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    isPlaying: Boolean = true,
    reduceAnimation: Boolean = false,
    animationStyle: com.example.data.model.LyricsAnimationStyle = com.example.data.model.LyricsAnimationStyle.KARAOKE_GLOW,
    baseLyricFontSize: androidx.compose.ui.unit.TextUnit = 42.sp,
    lyricsPosition: com.example.data.model.PosterLyricsPosition = com.example.data.model.PosterLyricsPosition.BOTTOM,
    maxVisibleLines: Int = 2,
    modifier: Modifier = Modifier
) {
    val livePosMs = if (positionFlow != null) {
        positionFlow.collectAsStateWithLifecycle().value
    } else {
        positionMs
    }
    val smoothPosMs = com.example.ui.components.rememberSmoothLyricsPositionMs(
        basePositionMs = livePosMs,
        isPlaying = isPlaying,
        reduceAnimation = reduceAnimation
    )
    val effectivePosMs = smoothPosMs + (lyricsDoc?.offsetMs ?: 0L)
    val lines = lyricsDoc?.lines.orEmpty()
    val bpm = lyricsDoc?.estimatedBpm ?: 104
    val activeIdx = remember(lines, effectivePosMs) {
        lines.indexOfLast { it.timestampMs <= effectivePosMs }.coerceAtLeast(0)
    }

    val textMeasurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val styleFontFamily = if (animationStyle == com.example.data.model.LyricsAnimationStyle.TYPEWRITER_FADE) {
        FontFamily.Serif
    } else {
        FontFamily.Default
    }

    Box(
        modifier = modifier
            .clickable { onOpenFullLyrics() }
            .testTag("poster_skin"),
        contentAlignment = Alignment.CenterStart
    ) {
        if (lines.isEmpty()) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.Start
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    RhythmCadenceBars(
                        positionMs = effectivePosMs,
                        bpm = bpm,
                        isPlaying = isPlaying,
                        accentColor = accentColor,
                        secondaryColor = Color.White,
                        reduceAnimation = reduceAnimation,
                        beatOffsetMs = lyricsDoc?.beatOffsetMs ?: 0L,
                        modifier = Modifier.size(width = 24.dp, height = 16.dp)
                    )
                    Text(
                        text = "Offline Rhythm • $bpm BPM",
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = accentColor
                    )
                }
                Text(
                    text = "${track.album} • Tap to paste or import .LRC",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.68f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        } else {
            androidx.compose.foundation.layout.BoxWithConstraints(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.CenterStart
            ) {
                val activeLine = lines.getOrNull(activeIdx)
                val nextLine = if (maxVisibleLines >= 2) lines.getOrNull(activeIdx + 1) else null
                val activeWords = remember(activeLine) {
                    activeLine?.text.orEmpty()
                        .trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                }
                val heroIdx = remember(activeWords, activeIdx) {
                    if (activeWords.isNotEmpty()) {
                        com.example.ui.components.pickLineHeroWordIndex(activeWords, activeIdx)
                    } else -1
                }
                val availWidthPx = with(density) { (maxWidth - 4.dp).coerceAtLeast(48.dp).toPx() }
                val availHeightPx = if (constraints.hasBoundedHeight) {
                    with(density) { (maxHeight - 8.dp).coerceAtLeast(48.dp).toPx() }
                } else {
                    with(density) { 260.dp.toPx() }
                }
                val gapBetweenLinesPx = if (nextLine != null) with(density) { 8.dp.toPx() } else 0f
                val wordVertGapPx = with(density) { 2.dp.toPx() }

                val fittedBaseFontSizeSp = remember(
                    activeWords,
                    nextLine?.text,
                    heroIdx,
                    availWidthPx,
                    availHeightPx,
                    maxVisibleLines,
                    styleFontFamily,
                    animationStyle
                ) {
                    if (activeWords.isEmpty()) {
                        28f
                    } else {
                        val minSp = 13f
                        val maxSp = 74f
                        fun fitsAt(candidateSp: Float): Boolean {
                            val spacePx = with(density) { (candidateSp * 0.16f).coerceIn(6f, 12f).dp.toPx() }
                            var rowW = 0f
                            var rowH = 0f
                            var totalActiveH = 0f
                            var maxRows = 1
                            val heroWeight = when (animationStyle) {
                                com.example.data.model.LyricsAnimationStyle.TYPEWRITER_FADE -> FontWeight.Bold
                                com.example.data.model.LyricsAnimationStyle.MINIMAL_FOCUS -> FontWeight.SemiBold
                                com.example.data.model.LyricsAnimationStyle.SPRING_SLIDE -> FontWeight.ExtraBold
                                com.example.data.model.LyricsAnimationStyle.KARAOKE_GLOW -> FontWeight.ExtraBold
                            }
                            val normalWeight = when (animationStyle) {
                                com.example.data.model.LyricsAnimationStyle.TYPEWRITER_FADE -> FontWeight.Medium
                                com.example.data.model.LyricsAnimationStyle.MINIMAL_FOCUS -> FontWeight.Normal
                                com.example.data.model.LyricsAnimationStyle.SPRING_SLIDE -> FontWeight.Bold
                                com.example.data.model.LyricsAnimationStyle.KARAOKE_GLOW -> FontWeight.SemiBold
                            }
                            for (idx in activeWords.indices) {
                                val isHero = idx == heroIdx
                                // Measure hero word at its PEAK expanded 1.36x size so highlighting
                                // never wraps unexpectedly or overlaps neighbors/scrubber/buttons.
                                val wordSp = if (isHero) candidateSp * 1.36f else candidateSp
                                val trackingSp = when {
                                    animationStyle == com.example.data.model.LyricsAnimationStyle.TYPEWRITER_FADE -> 0.4f
                                    isHero -> -1.0f
                                    else -> -0.25f
                                }
                                val measured = textMeasurer.measure(
                                    text = activeWords[idx],
                                    style = TextStyle(
                                        fontSize = wordSp.sp,
                                        lineHeight = (wordSp * 1.04f).sp,
                                        fontWeight = if (isHero) heroWeight else normalWeight,
                                        fontFamily = styleFontFamily,
                                        letterSpacing = trackingSp.sp
                                    ),
                                    maxLines = 1,
                                    softWrap = false
                                )
                                val wPx = measured.size.width.toFloat()
                                val hPx = measured.size.height.toFloat()
                                if (wPx > availWidthPx) return false
                                if (rowW > 0f && rowW + spacePx + wPx > availWidthPx) {
                                    totalActiveH += rowH + wordVertGapPx
                                    maxRows++
                                    rowW = wPx
                                    rowH = hPx
                                } else {
                                    rowW += (if (rowW > 0f) spacePx else 0f) + wPx
                                    if (hPx > rowH) rowH = hPx
                                }
                            }
                            totalActiveH += rowH
                            if (maxRows > 5) return false

                            val nextLineH = if (nextLine != null) {
                                val nextSp = (candidateSp * 0.56f).coerceIn(12f, 26f)
                                val nextMeasured = textMeasurer.measure(
                                    text = nextLine.text,
                                    style = TextStyle(
                                        fontSize = nextSp.sp,
                                        lineHeight = (nextSp * 1.22f).sp,
                                        fontWeight = FontWeight.Medium,
                                        fontFamily = styleFontFamily
                                    ),
                                    maxLines = 2,
                                    constraints = androidx.compose.ui.unit.Constraints(
                                        maxWidth = availWidthPx.toInt().coerceAtLeast(1)
                                    )
                                )
                                nextMeasured.size.height.toFloat() + gapBetweenLinesPx
                            } else 0f

                            // Leave subtle headroom (~6%) for active glow & line transition bleed
                            return (totalActiveH + nextLineH) <= (availHeightPx * 0.94f)
                        }

                        var lo = minSp
                        var hi = maxSp
                        var best = minSp
                        repeat(12) {
                            val mid = (lo + hi) * 0.5f
                            if (fitsAt(mid)) {
                                best = mid
                                lo = mid
                            } else {
                                hi = mid
                            }
                        }
                        best
                    }
                }

                com.example.ui.components.TwoLineKaraokeLyricsView(
                    lines = lines,
                    effectivePosMs = effectivePosMs,
                    accentColor = accentColor,
                    textColor = Color.White,
                    reduceAnimation = reduceAnimation,
                    baseFontSize = fittedBaseFontSizeSp.sp,
                    animationStyle = animationStyle,
                    isPosterHeroMode = true,
                    singleLineMode = false,
                    maxVisibleLines = maxVisibleLines,
                    onLineClick = onSeekToMs,
                    onOpenFullLyrics = onOpenFullLyrics,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
