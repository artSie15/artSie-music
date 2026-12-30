package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.OndemandVideo
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.model.NowPlayingSkin
import com.example.data.model.PosterLyricsPosition
import com.example.data.model.SpeakerDesign
import com.example.data.model.Track
import com.example.data.model.VinylFinish
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.formatDuration
import com.example.ui.theme.AmbientPalette
import com.example.ui.theme.computeAmbientForegroundTint
import java.util.Locale
import kotlin.math.roundToInt

private val PickerCardBorder = Color.White.copy(alpha = 0.12f)
private val PickerRowBg = Color.White.copy(alpha = 0.08f)
private val PickerSegmentTrackBg = Color.White.copy(alpha = 0.07f)
private val PickerSegmentActiveBg = Color.White.copy(alpha = 0.22f)
private val PickerChipIdleBg = Color.White.copy(alpha = 0.06f)
private val PickerChipSelectedBg = Color(0xFF38B6FF).copy(alpha = 0.18f)
private val PickerCyanAccent = Color(0xFF38B6FF)
private val PickerSubtitleGray = Color(0xFF9EA4AE)
private val PickerApplyDarkText = Color(0xFF121316)

@Composable
fun NowPlayingLayoutPickerDialog(
    currentSkin: NowPlayingSkin,
    track: Track,
    palette: AmbientPalette,
    foregroundTint: Color = computeAmbientForegroundTint(palette),
    vinylFinish: VinylFinish = VinylFinish.CLASSIC_BLACK,
    speakerDesign: SpeakerDesign = SpeakerDesign.STUDIO_WOOFER,
    spinCoverArt: Boolean = true,
    vinylCoverDynamicBlur: Boolean = true,
    showVolumeSlider: Boolean = true,
    positionMs: Long = 0L,
    durationMs: Long = track.durationMs,
    audioSpecLabel: String? = null,
    playingFromText: String? = null,
    outputDeviceLabel: String? = null,
    currentLyricLine: String? = null,
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    reduceAnimation: Boolean = false,
    onOpenVinylAppearance: (() -> Unit)? = null,
    onSelectVinylFinish: ((VinylFinish) -> Unit)? = null,
    onOpenSpeakerAppearance: (() -> Unit)? = null,
    onSelectSpeakerDesign: ((SpeakerDesign) -> Unit)? = null,
    onToggleSpinCoverArt: ((Boolean) -> Unit)? = null,
    onToggleVinylCoverDynamicBlur: ((Boolean) -> Unit)? = null,
    posterLyricsFontSizeSp: Float = 42f,
    posterLyricsPosition: PosterLyricsPosition = PosterLyricsPosition.BOTTOM,
    posterLyricsLineCount: Int = 2,
    onUpdatePosterLyricsOptions: ((fontSizeSp: Float, position: PosterLyricsPosition, lineCount: Int) -> Unit)? = null,
    onApply: (NowPlayingSkin) -> Unit,
    onDismiss: () -> Unit
) {
    val skins = NowPlayingSkin.entries
    var selectedSkin by remember(currentSkin) { mutableStateOf(currentSkin) }
    var pendingFinish by remember(vinylFinish) { mutableStateOf(vinylFinish) }
    var pendingSpeakerDesign by remember(speakerDesign) { mutableStateOf(speakerDesign) }
    var pendingSpinCoverArt by remember(spinCoverArt) { mutableStateOf(spinCoverArt) }
    var pendingVinylCoverDynamicBlur by remember(vinylCoverDynamicBlur) { mutableStateOf(vinylCoverDynamicBlur) }
    var pendingPosterFontSize by remember(posterLyricsFontSizeSp) { mutableStateOf(posterLyricsFontSizeSp) }
    var pendingPosterPosition by remember(posterLyricsPosition) { mutableStateOf(posterLyricsPosition) }
    var pendingPosterLineCount by remember(posterLyricsLineCount) { mutableStateOf(posterLyricsLineCount) }

    val orderedFinishes = remember {
        val featured = VinylFinish.featuredEntries
        val rest = VinylFinish.entries.filter { it != VinylFinish.CLASSIC_BLACK && it !in featured }
        listOf(VinylFinish.CLASSIC_BLACK) + featured + rest
    }
    val chipListState = rememberLazyListState()
    val speakerChipListState = rememberLazyListState()
    LaunchedEffect(selectedSkin) {
        if (selectedSkin == NowPlayingSkin.VINYL) {
            val idx = orderedFinishes.indexOf(pendingFinish)
            if (idx > 1) {
                chipListState.scrollToItem((idx - 1).coerceAtLeast(0))
            }
        } else if (selectedSkin == NowPlayingSkin.SPEAKER) {
            val idx = SpeakerDesign.entries.indexOf(pendingSpeakerDesign)
            if (idx > 1) {
                speakerChipListState.scrollToItem((idx - 1).coerceAtLeast(0))
            }
        }
    }

    val resolvedSpec = remember(audioSpecLabel, track) {
        audioSpecLabel?.takeIf { it.isNotBlank() } ?: buildFallbackAudioSpec(track)
    }
    val resolvedPlayingFrom = remember(playingFromText, track) {
        playingFromText?.takeIf { it.isNotBlank() } ?: when {
            track.isOpenMusicTrack -> "Playing from ${track.onlineSourceDisplayName ?: "Open Audio"}"
            track.isYouTubeMusicTrack -> "Playing from Y Music"
            else -> "Playing from ${track.album}"
        }
    }
    val resolvedOutput = outputDeviceLabel?.takeIf { it.isNotBlank() } ?: "Device Speaker"
    val resolvedLyric = currentLyricLine?.trim()?.takeIf { it.isNotEmpty() }

    val safeDuration = if (durationMs > 0L) durationMs else 203_000L
    val safePosition = if (positionMs > 0L) positionMs.coerceIn(0L, safeDuration) else (safeDuration * 0.34f).toLong()
    val progressFraction = (safePosition.toFloat() / safeDuration.toFloat()).coerceIn(0.06f, 0.94f)
    val elapsedText = formatDuration(safePosition)
    val remainingText = "-${formatDuration((safeDuration - safePosition).coerceAtLeast(0L))}"

    val openFullVinylPicker: (() -> Unit)? = if (onOpenVinylAppearance != null) {
        {
            if (pendingFinish != vinylFinish) onSelectVinylFinish?.invoke(pendingFinish)
            if (pendingSpinCoverArt != spinCoverArt) onToggleSpinCoverArt?.invoke(pendingSpinCoverArt)
            if (pendingVinylCoverDynamicBlur != vinylCoverDynamicBlur) {
                onToggleVinylCoverDynamicBlur?.invoke(pendingVinylCoverDynamicBlur)
            }
            onOpenVinylAppearance()
        }
    } else {
        null
    }

    val openFullSpeakerPicker: (() -> Unit)? = if (onOpenSpeakerAppearance != null) {
        {
            if (pendingSpeakerDesign != speakerDesign) {
                onSelectSpeakerDesign?.invoke(pendingSpeakerDesign)
            }
            onOpenSpeakerAppearance()
        }
    } else {
        null
    }

    BackHandler(onBack = onDismiss)

    // Transparent unblurred outer background so the Now Playing screen stays crisp and visible behind the Liquid Glass card
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding(),
            contentAlignment = Alignment.Center
        ) {
            val isLandscape = maxWidth > maxHeight
            val modalMaxWidth = if (isLandscape) 600.dp else 420.dp
            val modalMaxHeight = (maxHeight - 16.dp).coerceAtLeast(240.dp)

            LiquidGlassCard(
                cornerRadius = 28.dp,
                backdropLayer = backdropLayer,
                backdropCoordsProvider = backdropCoordsProvider,
                blurRadiusDp = 4.2.dp,
                fallbackBlurRadiusDp = 5.5.dp,
                waveAmpDp = 1.95.dp,
                accentTint = palette.dominant,
                isLightOverride = false,
                reduceAnimation = reduceAnimation,
                shadowElevation = 22.dp,
                fallbackAlphaScale = 0.58f,
                modifier = Modifier
                    .widthIn(max = modalMaxWidth)
                    .fillMaxWidth()
                    .padding(horizontal = if (isLandscape) 16.dp else 10.dp, vertical = 8.dp)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .testTag("now_playing_layout_picker")
            ) {
                CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(
                            top = if (isLandscape) 14.dp else 20.dp,
                            bottom = if (isLandscape) 12.dp else 16.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = stringResource(R.string.layout_picker_title),
                        style = (if (isLandscape) MaterialTheme.typography.titleMedium else MaterialTheme.typography.titleLarge)
                            .copy(
                                fontWeight = FontWeight.SemiBold,
                                fontSize = if (isLandscape) 17.sp else 19.sp
                            ),
                        color = Color.White,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    )

                    Spacer(Modifier.height(if (isLandscape) 10.dp else 16.dp))

                    // All 4 tall miniature phone previews side-by-side simultaneously
                    val landscapeHeight = (modalMaxHeight - 210.dp).coerceIn(118.dp, 168.dp)
                    val landscapeWidth = (landscapeHeight * 0.49f).coerceIn(70.dp, 108.dp)
                    val outerDensity = LocalDensity.current
                    val previewDensity = remember(outerDensity) {
                        Density(
                            density = outerDensity.density,
                            fontScale = outerDensity.fontScale.coerceAtMost(1.05f)
                        )
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = if (isLandscape) 14.dp else 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(
                            space = if (isLandscape) 8.dp else 6.dp,
                            alignment = Alignment.CenterHorizontally
                        ),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        skins.forEach { skin ->
                            val isSelected = selectedSkin == skin
                            val cardModifier = if (isLandscape) {
                                Modifier.size(width = landscapeWidth, height = landscapeHeight)
                            } else {
                                Modifier
                                    .weight(1f)
                                    .aspectRatio(0.47f)
                            }
                            Surface(
                                shape = RoundedCornerShape(if (isLandscape) 14.dp else 16.dp),
                                border = if (isSelected) {
                                    BorderStroke(2.dp, Color.White)
                                } else {
                                    BorderStroke(1.dp, Color.White.copy(alpha = 0.16f))
                                },
                                color = Color(0xFF0E0D10),
                                modifier = cardModifier
                                    .graphicsLayer {
                                        alpha = if (isSelected) 1f else 0.84f
                                    }
                                    .semantics { selected = isSelected }
                                    .clickable(
                                        role = Role.RadioButton,
                                        onClickLabel = skin.label,
                                        onClick = { selectedSkin = skin }
                                    )
                                    .testTag("layout_preview_${skin.name.lowercase()}")
                            ) {
                                CompositionLocalProvider(LocalDensity provides previewDensity) {
                                    when (skin) {
                                        NowPlayingSkin.DEFAULT -> DefaultSkinLivePreview(
                                            track = track,
                                            palette = palette,
                                            foregroundTint = foregroundTint,
                                            audioSpec = resolvedSpec,
                                            playingFrom = resolvedPlayingFrom,
                                            outputDevice = resolvedOutput,
                                            lyricLine = resolvedLyric,
                                            progressFraction = progressFraction,
                                            elapsedText = elapsedText,
                                            remainingText = remainingText,
                                            showVolumeSlider = showVolumeSlider
                                        )
                                        NowPlayingSkin.VINYL -> VinylSkinLivePreview(
                                            track = track,
                                            palette = palette,
                                            foregroundTint = foregroundTint,
                                            vinylFinish = pendingFinish,
                                            vinylCoverDynamicBlur = pendingVinylCoverDynamicBlur,
                                            audioSpec = resolvedSpec,
                                            playingFrom = resolvedPlayingFrom,
                                            outputDevice = resolvedOutput,
                                            lyricLine = resolvedLyric,
                                            showVolumeSlider = showVolumeSlider
                                        )
                                        NowPlayingSkin.POSTER -> PosterSkinLivePreview(
                                            track = track,
                                            palette = palette,
                                            foregroundTint = foregroundTint,
                                            audioSpec = resolvedSpec,
                                            playingFrom = resolvedPlayingFrom,
                                            outputDevice = resolvedOutput,
                                            lyricLine = resolvedLyric,
                                            elapsedText = elapsedText,
                                            showVolumeSlider = showVolumeSlider,
                                            lyricsFontSizeSp = pendingPosterFontSize,
                                            lyricsPosition = pendingPosterPosition,
                                            lyricsLineCount = pendingPosterLineCount
                                        )
                                        NowPlayingSkin.SPEAKER -> SpeakerSkinLivePreview(
                                            track = track,
                                            palette = palette,
                                            foregroundTint = foregroundTint,
                                            speakerDesign = pendingSpeakerDesign,
                                            audioSpec = resolvedSpec,
                                            outputDevice = resolvedOutput,
                                            lyricLine = resolvedLyric,
                                            progressFraction = progressFraction,
                                            showVolumeSlider = showVolumeSlider
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(if (isLandscape) 12.dp else 16.dp))

                    // Segmented capsule control: Default | Poster | Vinyl | Speaker
                    Surface(
                        color = PickerSegmentTrackBg,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp)
                            .heightIn(min = 48.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(IntrinsicSize.Min)
                                .padding(4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            skins.forEach { skin ->
                                val active = selectedSkin == skin
                                val pillBg by animateColorAsState(
                                    targetValue = if (active) PickerSegmentActiveBg else Color.Transparent,
                                    label = "layout_seg_pill"
                                )
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 40.dp)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(pillBg)
                                        .semantics { selected = active }
                                        .clickable(
                                            role = Role.Tab,
                                            onClick = { selectedSkin = skin }
                                        )
                                        .padding(horizontal = 4.dp)
                                        .testTag("layout_tab_${skin.name.lowercase()}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = skin.label,
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                                            fontSize = 12.5.sp
                                        ),
                                        color = if (active) Color.White else Color.White.copy(alpha = 0.86f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    // Poster-specific lyrics options
                    AnimatedVisibility(
                        visible = selectedSkin == NowPlayingSkin.POSTER,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            // Lyrics size slider
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(PickerRowBg)
                                    .border(1.dp, PickerCardBorder, RoundedCornerShape(16.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = stringResource(R.string.poster_lyrics_size_label),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 14.sp
                                        ),
                                        color = Color.White
                                    )
                                    Text(
                                        text = "${pendingPosterFontSize.roundToInt()} sp",
                                        style = MaterialTheme.typography.labelMedium.copy(
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                Slider(
                                    value = pendingPosterFontSize.coerceIn(18f, 60f),
                                    onValueChange = { pendingPosterFontSize = it },
                                    valueRange = 18f..60f,
                                    colors = SliderDefaults.colors(
                                        thumbColor = Color.White,
                                        activeTrackColor = MaterialTheme.colorScheme.primary,
                                        inactiveTrackColor = Color.White.copy(alpha = 0.2f)
                                    ),
                                    modifier = Modifier.testTag("poster_lyrics_size_slider")
                                )
                            }

                            // Lyrics position: Top / Center / Bottom
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.poster_lyrics_position_label),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = PickerSubtitleGray,
                                    modifier = Modifier.padding(start = 4.dp)
                                )
                                Surface(
                                    color = PickerSegmentTrackBg,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        PosterLyricsPosition.entries.forEach { pos ->
                                            val active = pendingPosterPosition == pos
                                            val bg by animateColorAsState(
                                                targetValue = if (active) PickerSegmentActiveBg else Color.Transparent,
                                                label = "poster_pos_bg"
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .minimumInteractiveComponentSize()
                                                    .heightIn(min = 40.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(bg)
                                                    .semantics { selected = active }
                                                    .clickable(role = Role.Tab) { pendingPosterPosition = pos }
                                                    .testTag("poster_lyrics_pos_${pos.name.lowercase()}"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = pos.label,
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                                    ),
                                                    color = if (active) Color.White else Color.White.copy(alpha = 0.78f),
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Lyrics visible lines: 1 line / 2 lines
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.poster_lyrics_lines_label),
                                    style = MaterialTheme.typography.labelMedium.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = PickerSubtitleGray,
                                    modifier = Modifier.padding(start = 4.dp)
                                )
                                Surface(
                                    color = PickerSegmentTrackBg,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        listOf(1, 2).forEach { count ->
                                            val active = pendingPosterLineCount == count
                                            val bg by animateColorAsState(
                                                targetValue = if (active) PickerSegmentActiveBg else Color.Transparent,
                                                label = "poster_lines_bg"
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .minimumInteractiveComponentSize()
                                                    .heightIn(min = 40.dp)
                                                    .clip(RoundedCornerShape(999.dp))
                                                    .background(bg)
                                                    .semantics { selected = active }
                                                    .clickable(role = Role.Tab) { pendingPosterLineCount = count }
                                                    .testTag("poster_lyrics_lines_$count"),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                Text(
                                                    text = if (count == 1) {
                                                        stringResource(R.string.poster_lyrics_one_line)
                                                    } else {
                                                        stringResource(R.string.poster_lyrics_two_lines)
                                                    },
                                                    style = MaterialTheme.typography.labelMedium.copy(
                                                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium
                                                    ),
                                                    color = if (active) Color.White else Color.White.copy(alpha = 0.78f),
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Vinyl-specific appearance picker & cover spin toggle
                    AnimatedVisibility(
                        visible = selectedSkin == NowPlayingSkin.VINYL,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                        ) {
                            // "Vinyl appearance" summary row card
                            Surface(
                                color = PickerRowBg,
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, PickerCardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .heightIn(min = 58.dp)
                                    .then(
                                        if (openFullVinylPicker != null) {
                                            Modifier.clickable(
                                                onClickLabel = stringResource(R.string.layout_picker_choose),
                                                onClick = openFullVinylPicker
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .testTag("layout_picker_vinyl_appearance")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MiniVinylFinishDisc(
                                        finish = pendingFinish,
                                        artworkUri = track.artworkUri,
                                        fallbackSeed = track.title.hashCode(),
                                        size = 36.dp
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.layout_picker_vinyl_appearance),
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.5.sp
                                            ),
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = pendingFinish.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = PickerSubtitleGray,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (openFullVinylPicker != null) {
                                        TextButton(
                                            onClick = openFullVinylPicker,
                                            modifier = Modifier.testTag("layout_picker_vinyl_choose")
                                        ) {
                                            Text(
                                                text = stringResource(R.string.layout_picker_choose),
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(6.dp))

                            // Horizontally scrollable vinyl finish pill chips
                            LazyRow(
                                state = chipListState,
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(orderedFinishes, key = { it.name }) { finish ->
                                    val isChipSelected = pendingFinish == finish
                                    val chipBg by animateColorAsState(
                                        targetValue = if (isChipSelected) PickerChipSelectedBg else PickerChipIdleBg,
                                        label = "vinyl_chip_bg"
                                    )
                                    val chipBorder by animateColorAsState(
                                        targetValue = if (isChipSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f),
                                        label = "vinyl_chip_border"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(chipBg)
                                            .border(
                                                width = if (isChipSelected) 1.5.dp else 1.dp,
                                                color = chipBorder,
                                                shape = RoundedCornerShape(999.dp)
                                            )
                                            .semantics { selected = isChipSelected }
                                            .clickable(
                                                role = Role.RadioButton,
                                                onClick = { pendingFinish = finish }
                                            )
                                            .padding(start = 6.dp, end = 12.dp)
                                            .testTag("layout_picker_finish_${finish.name.lowercase()}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            MiniVinylFinishDisc(
                                                finish = finish,
                                                artworkUri = track.artworkUri,
                                                fallbackSeed = track.title.hashCode(),
                                                size = 20.dp
                                            )
                                            Text(
                                                text = finish.label,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = if (isChipSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                    fontSize = 12.5.sp
                                                ),
                                                color = Color.White,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(10.dp))

                            // "Spin Cover Art" toggle row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.layout_picker_spin_cover_art),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp
                                        ),
                                        color = Color.White
                                    )
                                    Text(
                                        text = stringResource(R.string.layout_picker_spin_cover_art_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PickerSubtitleGray
                                    )
                                }
                                Switch(
                                    checked = pendingSpinCoverArt,
                                    onCheckedChange = { pendingSpinCoverArt = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                                        checkedBorderColor = Color.Transparent,
                                        uncheckedThumbColor = Color(0xFFD1D5DB),
                                        uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                                        uncheckedBorderColor = Color.White.copy(alpha = 0.14f)
                                    ),
                                    modifier = Modifier.testTag("layout_picker_spin_cover_art_switch")
                                )
                            }

                            Spacer(Modifier.height(10.dp))

                            // "Dynamic Cover Blur" toggle row
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.layout_picker_vinyl_dynamic_blur),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 15.sp
                                        ),
                                        color = Color.White
                                    )
                                    Text(
                                        text = stringResource(R.string.layout_picker_vinyl_dynamic_blur_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = PickerSubtitleGray
                                    )
                                }
                                Switch(
                                    checked = pendingVinylCoverDynamicBlur,
                                    onCheckedChange = { pendingVinylCoverDynamicBlur = it },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                        checkedTrackColor = MaterialTheme.colorScheme.primary,
                                        checkedBorderColor = Color.Transparent,
                                        uncheckedThumbColor = Color(0xFFD1D5DB),
                                        uncheckedTrackColor = Color.White.copy(alpha = 0.14f),
                                        uncheckedBorderColor = Color.White.copy(alpha = 0.14f)
                                    ),
                                    modifier = Modifier.testTag("layout_picker_vinyl_dynamic_blur_switch")
                                )
                            }
                        }
                    }

                    // Speaker-specific design picker
                    AnimatedVisibility(
                        visible = selectedSkin == NowPlayingSkin.SPEAKER,
                        enter = fadeIn() + expandVertically(),
                        exit = fadeOut() + shrinkVertically()
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 12.dp)
                        ) {
                            Surface(
                                color = PickerRowBg,
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, PickerCardBorder),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                                    .heightIn(min = 58.dp)
                                    .then(
                                        if (openFullSpeakerPicker != null) {
                                            Modifier.clickable(
                                                onClickLabel = stringResource(R.string.layout_picker_choose),
                                                onClick = openFullSpeakerPicker
                                            )
                                        } else {
                                            Modifier
                                        }
                                    )
                                    .testTag("layout_picker_speaker_design")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    MiniSpeakerDesignIcon(
                                        design = pendingSpeakerDesign,
                                        ambientPalette = palette,
                                        artworkUri = track.artworkUri,
                                        fallbackSeed = track.title.hashCode(),
                                        size = 36.dp
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(1.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.layout_picker_speaker_design),
                                            style = MaterialTheme.typography.titleSmall.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 14.5.sp
                                            ),
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = pendingSpeakerDesign.label,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = PickerSubtitleGray,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (openFullSpeakerPicker != null) {
                                        TextButton(
                                            onClick = openFullSpeakerPicker,
                                            modifier = Modifier.testTag("layout_picker_speaker_choose")
                                        ) {
                                            Text(
                                                text = stringResource(R.string.layout_picker_choose),
                                                color = MaterialTheme.colorScheme.primary,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(Modifier.height(6.dp))

                            LazyRow(
                                state = speakerChipListState,
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                items(SpeakerDesign.entries, key = { it.name }) { design ->
                                    val isChipSelected = pendingSpeakerDesign == design
                                    val chipBg by animateColorAsState(
                                        targetValue = if (isChipSelected) PickerChipSelectedBg else PickerChipIdleBg,
                                        label = "speaker_chip_bg"
                                    )
                                    val chipBorder by animateColorAsState(
                                        targetValue = if (isChipSelected) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.14f),
                                        label = "speaker_chip_border"
                                    )
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .height(34.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(chipBg)
                                            .border(
                                                width = if (isChipSelected) 1.5.dp else 1.dp,
                                                color = chipBorder,
                                                shape = RoundedCornerShape(999.dp)
                                            )
                                            .semantics { selected = isChipSelected }
                                            .clickable(
                                                role = Role.RadioButton,
                                                onClick = { pendingSpeakerDesign = design }
                                            )
                                            .padding(start = 6.dp, end = 12.dp)
                                            .testTag("layout_picker_speaker_${design.name.lowercase()}"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            MiniSpeakerDesignIcon(
                                                design = design,
                                                ambientPalette = palette,
                                                artworkUri = track.artworkUri,
                                                fallbackSeed = track.title.hashCode(),
                                                size = 20.dp
                                            )
                                            Text(
                                                text = design.label,
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = if (isChipSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                    fontSize = 12.5.sp
                                                ),
                                                color = Color.White,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(if (isLandscape) 12.dp else 18.dp))

                    // Bottom-right Cancel / Apply action buttons
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.End,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("layout_picker_cancel")
                        ) {
                            Text(
                                text = stringResource(R.string.color_picker_cancel),
                                color = Color.White.copy(alpha = 0.90f),
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Button(
                            onClick = {
                                if (pendingFinish != vinylFinish) {
                                    onSelectVinylFinish?.invoke(pendingFinish)
                                }
                                if (pendingSpeakerDesign != speakerDesign) {
                                    onSelectSpeakerDesign?.invoke(pendingSpeakerDesign)
                                }
                                if (pendingSpinCoverArt != spinCoverArt) {
                                    onToggleSpinCoverArt?.invoke(pendingSpinCoverArt)
                                }
                                if (pendingVinylCoverDynamicBlur != vinylCoverDynamicBlur) {
                                    onToggleVinylCoverDynamicBlur?.invoke(pendingVinylCoverDynamicBlur)
                                }
                                if (pendingPosterFontSize != posterLyricsFontSizeSp ||
                                    pendingPosterPosition != posterLyricsPosition ||
                                    pendingPosterLineCount != posterLyricsLineCount
                                ) {
                                    onUpdatePosterLyricsOptions?.invoke(
                                        pendingPosterFontSize.coerceIn(18f, 60f),
                                        pendingPosterPosition,
                                        pendingPosterLineCount.coerceIn(1, 2)
                                    )
                                }
                                onApply(selectedSkin)
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White,
                                contentColor = PickerApplyDarkText
                            ),
                            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 10.dp),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier.testTag("layout_picker_apply")
                        ) {
                            Text(
                                text = stringResource(R.string.color_picker_apply),
                                fontWeight = FontWeight.SemiBold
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
private fun MiniVinylFinishDisc(
    finish: VinylFinish,
    artworkUri: String?,
    fallbackSeed: Int,
    size: Dp,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        if (finish == VinylFinish.PICTURE_DISC) {
            ArtworkImage(
                artworkUri = artworkUri,
                contentDescription = "",
                fallbackIndex = fallbackSeed,
                usePlaceholder = false,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val radius = this.size.minDimension * 0.49f
                drawVinylSurface(
                    center = center,
                    radius = radius,
                    finish = VinylFinish.PICTURE_DISC,
                    rotationDeg = 0f,
                    grooveCount = 6
                )
            }
        } else {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(this.size.width / 2f, this.size.height / 2f)
                val radius = this.size.minDimension * 0.49f
                drawVinylSurface(
                    center = center,
                    radius = radius,
                    finish = finish,
                    rotationDeg = 0f,
                    grooveStartRatio = 0.44f,
                    labelCollarRatio = 0.42f,
                    grooveCount = 7
                )
                drawCircle(
                    color = Color(0xFFD0D4DC).copy(alpha = 0.72f),
                    radius = radius * 0.34f,
                    center = center
                )
                drawCircle(
                    color = Color(0xFF1A1C22),
                    radius = radius * 0.12f,
                    center = center
                )
            }
        }
    }
}

@Composable
private fun DefaultSkinLivePreview(
    track: Track,
    palette: AmbientPalette,
    foregroundTint: Color,
    audioSpec: String,
    playingFrom: String,
    outputDevice: String,
    lyricLine: String?,
    progressFraction: Float,
    elapsedText: String,
    remainingText: String,
    showVolumeSlider: Boolean = true
) {
    val bgTop = lerp(palette.dominant, Color(0xFF28121A), 0.38f)
    val bgMid = lerp(palette.deepMuted, Color(0xFF1E0E13), 0.45f)
    val ink = lerp(Color.White, foregroundTint, 0.25f)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgMid, Color(0xFF0A080A))))
    ) {
        val compact = maxHeight < 175.dp

        // Upper full-bleed artwork softly melting into deep ambient gradient
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.47f)
        ) {
            ArtworkImage(
                artworkUri = track.artworkUri,
                contentDescription = track.title,
                fallbackIndex = track.title.hashCode(),
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color.Black.copy(alpha = 0.28f),
                            0.60f to Color.Transparent,
                            1.0f to bgMid
                        )
                    )
            )
            PreviewGrabberPill(
                tint = ink,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
            )
            if (!compact) {
                Text(
                    text = playingFrom,
                    fontSize = 4.sp,
                    lineHeight = 5.sp,
                    color = ink.copy(alpha = 0.80f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 11.dp, start = 6.dp, end = 6.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = if (compact) 5.dp else 6.dp, vertical = if (compact) 4.dp else 5.dp),
            verticalArrangement = Arrangement.Bottom
        ) {
            if (!compact) {
                Text(
                    text = audioSpec,
                    fontSize = 3.6.sp,
                    lineHeight = 4.5.sp,
                    color = ink.copy(alpha = 0.66f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(7.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = track.title,
                        fontSize = if (compact) 5.2.sp else 5.6.sp,
                        lineHeight = if (compact) 6.sp else 6.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        fontSize = if (compact) 4.sp else 4.5.sp,
                        lineHeight = if (compact) 4.8.sp else 5.4.sp,
                        color = ink.copy(alpha = 0.70f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!compact) {
                    PreviewMiniCircleIcon(Icons.Outlined.FavoriteBorder, ink, size = 9.5.dp, iconSize = 5.5.dp)
                }
                PreviewMiniCircleIcon(Icons.Filled.MoreHoriz, ink, size = 9.5.dp, iconSize = 5.5.dp)
            }

            if (!compact) {
                Spacer(Modifier.height(if (lyricLine != null) 7.dp else 5.dp))
                if (lyricLine != null) {
                    Text(
                        text = lyricLine,
                        fontSize = 4.4.sp,
                        lineHeight = 5.2.sp,
                        color = ink.copy(alpha = 0.88f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(4.dp))
                }
            } else {
                Spacer(Modifier.height(4.dp))
            }

            PreviewThumbBar(
                fraction = progressFraction,
                activeColor = ink,
                trackColor = ink.copy(alpha = 0.24f),
                thumbRadius = if (compact) 1.5.dp else 1.8.dp,
                modifier = Modifier.fillMaxWidth()
            )

            if (!compact) {
                Spacer(Modifier.height(2.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(elapsedText, fontSize = 3.5.sp, lineHeight = 4.sp, color = ink.copy(alpha = 0.62f))
                    Text(remainingText, fontSize = 3.5.sp, lineHeight = 4.sp, color = ink.copy(alpha = 0.62f))
                }
                Spacer(Modifier.height(5.dp))
            } else {
                Spacer(Modifier.height(4.dp))
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Repeat, contentDescription = null, tint = ink, modifier = Modifier.size(if (compact) 8.dp else 10.dp))
                Icon(Icons.Filled.PlayArrow, contentDescription = null, tint = ink, modifier = Modifier.size(if (compact) 10.dp else 13.dp))
                Icon(Icons.Filled.OndemandVideo, contentDescription = null, tint = ink, modifier = Modifier.size(if (compact) 8.dp else 10.dp))
            }

            if (showVolumeSlider) {
                Spacer(Modifier.height(if (compact) 3.dp else 5.dp))
                PreviewVolumeRow(ink = ink, fraction = 0.68f, compact = compact)
            }

            if (!compact) {
                Spacer(Modifier.height(4.dp))
                PreviewBottomToolbar(ink = ink, outputDevice = outputDevice)
            }
        }
    }
}

@Composable
private fun VinylSkinLivePreview(
    track: Track,
    palette: AmbientPalette,
    foregroundTint: Color,
    vinylFinish: VinylFinish,
    vinylCoverDynamicBlur: Boolean,
    audioSpec: String,
    playingFrom: String,
    outputDevice: String,
    lyricLine: String?,
    showVolumeSlider: Boolean = true
) {
    val bgTop = lerp(palette.dominant, Color(0xFF2B1018), 0.56f)
    val bgMid = lerp(palette.deepMuted, Color(0xFF210D13), 0.60f)
    val ink = lerp(Color.White, foregroundTint, 0.25f)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Brush.verticalGradient(listOf(bgTop, bgMid, Color(0xFF0A080A))))
    ) {
        val compact = maxHeight < 175.dp
        val discSize = maxWidth * if (compact) 0.90f else 1.00f
        val labelSize = discSize * 0.49f

        // Left-cropped oversized vinyl disc reflecting pending VinylFinish
        Box(
            modifier = Modifier
                .size(discSize)
                .offset(x = -discSize * 0.30f, y = if (compact) 4.dp else 7.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.requiredSize(discSize * 1.45f)) {
                val center = Offset(size.width / 2f, size.height / 2f)
                val radius = discSize.toPx() * 0.485f
                val shadowOffset = Offset(4.dp.toPx(), 6.dp.toPx())
                val shadowRadius = radius * 1.13f
                drawCircle(
                    brush = Brush.radialGradient(
                        0.66f to Color.Black.copy(alpha = 0.84f),
                        0.86f to Color.Black.copy(alpha = 0.36f),
                        1.0f to Color.Transparent,
                        center = center + shadowOffset,
                        radius = shadowRadius
                    ),
                    radius = shadowRadius,
                    center = center + shadowOffset
                )
            }
            if (vinylFinish == VinylFinish.PICTURE_DISC) {
                ArtworkImage(
                    artworkUri = track.artworkUri,
                    contentDescription = track.title,
                    fallbackIndex = track.title.hashCode(),
                    usePlaceholder = false,
                    modifier = Modifier
                        .size(discSize * 0.97f)
                        .clip(CircleShape)
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension * 0.485f
                    drawVinylSurface(
                        center = center,
                        radius = radius,
                        finish = VinylFinish.PICTURE_DISC,
                        rotationDeg = 0f,
                        grooveCount = 10
                    )
                }
            } else {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val radius = size.minDimension * 0.485f
                    drawVinylSurface(
                        center = center,
                        radius = radius,
                        finish = vinylFinish,
                        rotationDeg = 0f,
                        grooveStartRatio = 0.48f,
                        labelCollarRatio = 0.47f,
                        grooveCount = 10,
                        baseOnly = vinylCoverDynamicBlur
                    )
                }
                if (vinylCoverDynamicBlur) {
                    VinylCoverColorBlurLayer(
                        track = track,
                        discSize = discSize,
                        vinylFinish = vinylFinish,
                        rotationDeg = 0f,
                        reduceAnimation = true,
                        ambientPalette = palette
                    )
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = size.minDimension * 0.485f
                        drawVinylSurface(
                            center = center,
                            radius = radius,
                            finish = vinylFinish,
                            rotationDeg = 0f,
                            grooveStartRatio = 0.48f,
                            labelCollarRatio = 0.47f,
                            grooveCount = 10,
                            overlayOnly = true,
                            hasCoverColorBlur = true
                        )
                    }
                }
                ArtworkImage(
                    artworkUri = track.artworkUri,
                    contentDescription = track.title,
                    fallbackIndex = track.title.hashCode(),
                    usePlaceholder = false,
                    modifier = Modifier
                        .size(labelSize)
                        .clip(CircleShape)
                )
            }
        }

        // Minimalist white hollow-ring pivot + gently curved tonearm sweeping toward vinyl rim
        Canvas(modifier = Modifier.fillMaxSize()) {
            val scale = (size.height / 220.dp.toPx()).coerceIn(0.55f, 1.05f)
            val pivot = Offset(size.width * 0.875f, size.height * 0.11f)
            val pivotRadius = 4.2.dp.toPx() * scale
            val tip = Offset(size.width * 0.655f, size.height * 0.395f)
            val ctrl = Offset(size.width * 0.855f, size.height * 0.27f)

            drawCircle(
                color = Color.White.copy(alpha = 0.94f),
                radius = pivotRadius,
                center = pivot,
                style = Stroke(width = 1.25.dp.toPx() * scale)
            )
            val armPath = Path().apply {
                moveTo(pivot.x, pivot.y)
                quadraticTo(ctrl.x, ctrl.y, tip.x, tip.y)
            }
            drawPath(
                path = armPath,
                color = Color.White.copy(alpha = 0.94f),
                style = Stroke(width = 1.4.dp.toPx() * scale, cap = StrokeCap.Round)
            )
        }

        PreviewGrabberPill(
            tint = ink,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 4.dp)
        )

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = if (compact) 5.dp else 6.dp, vertical = if (compact) 4.dp else 5.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.5.dp else 4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 1.5.dp else 4.dp)
                ) {
                    if (!compact && lyricLine != null) {
                        Text(
                            text = lyricLine,
                            fontSize = 4.8.sp,
                            lineHeight = 5.6.sp,
                            color = ink.copy(alpha = 0.92f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                    Text(
                        text = track.title,
                        fontSize = if (compact) 5.2.sp else 5.6.sp,
                        lineHeight = if (compact) 6.sp else 6.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        fontSize = if (compact) 4.sp else 4.4.sp,
                        lineHeight = if (compact) 4.8.sp else 5.2.sp,
                        color = ink.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!compact) {
                        Text(
                            text = playingFrom,
                            fontSize = 3.9.sp,
                            lineHeight = 4.6.sp,
                            color = ink.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                PreviewSideControlStack(ink = ink, compact = compact)
            }

            if (!compact) {
                Text(
                    text = audioSpec,
                    fontSize = 3.6.sp,
                    lineHeight = 4.4.sp,
                    color = ink.copy(alpha = 0.66f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (showVolumeSlider) {
                PreviewVolumeRow(ink = ink, fraction = 0.68f, compact = compact)
            }

            if (!compact) {
                PreviewBottomToolbar(ink = ink, outputDevice = outputDevice)
            }
        }
    }
}

@Composable
private fun PosterSkinLivePreview(
    track: Track,
    palette: AmbientPalette,
    foregroundTint: Color,
    audioSpec: String,
    playingFrom: String,
    outputDevice: String,
    lyricLine: String?,
    elapsedText: String,
    showVolumeSlider: Boolean = true,
    lyricsFontSizeSp: Float = 42f,
    lyricsPosition: PosterLyricsPosition = PosterLyricsPosition.BOTTOM,
    lyricsLineCount: Int = 2
) {
    val bgTop = lerp(palette.dominant, Color(0xFF2E121B), 0.50f)
    val bgMid = lerp(palette.deepMuted, Color(0xFF210D13), 0.56f)
    val ink = lerp(Color.White, foregroundTint, 0.25f)

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgMid, Color(0xFF0A080A))))
    ) {
        val compact = maxHeight < 175.dp

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.49f)
                .clip(PosterPreviewArchShape)
        ) {
            ArtworkImage(
                artworkUri = track.artworkUri,
                contentDescription = track.title,
                fallbackIndex = track.title.hashCode(),
                modifier = Modifier.fillMaxSize()
            )
            PreviewGrabberPill(
                tint = ink,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp)
            )
        }

        // Crisp curved edge highlight tracing the poster arch
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height * 0.49f
            val archPath = Path().apply {
                moveTo(0f, h * 0.99f)
                quadraticTo(w * 0.52f, h * 0.96f, w, h * 0.72f)
            }
            drawPath(
                path = archPath,
                color = ink.copy(alpha = 0.86f),
                style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = if (compact) 5.dp else 6.dp, vertical = if (compact) 4.dp else 5.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.5.dp else 4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(if (compact) 1.5.dp else 3.5.dp)
                ) {
                    if (!compact) {
                        Text(
                            text = elapsedText,
                            fontSize = 3.5.sp,
                            lineHeight = 4.sp,
                            color = ink.copy(alpha = 0.62f)
                        )
                        if (lyricLine != null) {
                            val previewSize = (lyricsFontSizeSp / 8f).coerceIn(3.6f, 7.2f).sp
                            val previewAlign = when (lyricsPosition) {
                                PosterLyricsPosition.TOP -> TextAlign.Start
                                PosterLyricsPosition.CENTER -> TextAlign.Center
                                PosterLyricsPosition.BOTTOM -> TextAlign.Start
                            }
                            Text(
                                text = lyricLine,
                                fontSize = previewSize,
                                lineHeight = (previewSize.value * 1.18f).sp,
                                fontWeight = FontWeight.Medium,
                                color = ink.copy(alpha = 0.94f),
                                textAlign = previewAlign,
                                maxLines = lyricsLineCount.coerceIn(1, 2),
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    Text(
                        text = track.title,
                        fontSize = if (compact) 5.2.sp else 5.4.sp,
                        lineHeight = if (compact) 6.sp else 6.3.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = track.artist,
                        fontSize = if (compact) 4.sp else 4.4.sp,
                        lineHeight = if (compact) 4.8.sp else 5.2.sp,
                        color = ink.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!compact) {
                        Text(
                            text = playingFrom,
                            fontSize = 3.9.sp,
                            lineHeight = 4.6.sp,
                            color = ink.copy(alpha = 0.62f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                PreviewSideControlStack(ink = ink, compact = compact)
            }

            if (!compact) {
                Text(
                    text = audioSpec,
                    fontSize = 3.6.sp,
                    lineHeight = 4.4.sp,
                    color = ink.copy(alpha = 0.66f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (showVolumeSlider) {
                PreviewVolumeRow(ink = ink, fraction = 0.68f, compact = compact)
            }

            if (!compact) {
                PreviewBottomToolbar(ink = ink, outputDevice = outputDevice)
            }
        }
    }
}

@Composable
private fun SpeakerSkinLivePreview(
    track: Track,
    palette: AmbientPalette,
    foregroundTint: Color,
    speakerDesign: SpeakerDesign,
    audioSpec: String,
    outputDevice: String,
    lyricLine: String?,
    progressFraction: Float,
    showVolumeSlider: Boolean = true
) {
    val bgTop = lerp(palette.dominant, Color(0xFF1F1418), 0.56f)
    val bgMid = lerp(palette.deepMuted, Color(0xFF160E12), 0.62f)
    val ink = lerp(Color.White, foregroundTint, 0.22f)
    val spPalette = remember(speakerDesign, palette) { speakerPaletteFor(speakerDesign, palette) }

    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .background(Brush.verticalGradient(listOf(bgTop, bgMid, Color(0xFF090709))))
    ) {
        val compact = maxHeight < 175.dp
        val w = maxWidth
        val h = maxHeight
        val outerR = minOf(w * 0.665f, h * 0.34f)
        val cx = w * 0.13f
        val cy = h * 0.285f
        val capDiameter = outerR * 0.64f

        // Left-bleed woofer assembly preview
        Canvas(modifier = Modifier.fillMaxSize()) {
            val centerPx = Offset(cx.toPx(), cy.toPx())
            val outerRPx = outerR.toPx()
            drawSpeakerAssembly(
                center = centerPx,
                outerRadius = outerRPx,
                palette = spPalette,
                excursion = 0f,
                showArc = true,
                progressFraction = progressFraction,
                grooveCount = 14,
                boltCount = 8,
                miniMode = true
            )
        }

        // Circular album-art dust cap centered on the woofer axis
        Box(
            modifier = Modifier
                .offset(x = cx - capDiameter / 2f, y = cy - capDiameter / 2f)
                .size(capDiameter)
                .clip(CircleShape)
                .background(spPalette.dustCapCollar)
        ) {
            ArtworkImage(
                artworkUri = track.artworkUri,
                contentDescription = track.title,
                fallbackIndex = track.title.hashCode(),
                targetSizePx = 180,
                usePlaceholder = false,
                modifier = Modifier.fillMaxSize()
            )
        }

        // Right-edge vertical rail of mini frosted buttons
        val railIcons = if (compact) {
            listOf(
                Icons.Outlined.FavoriteBorder,
                Icons.Filled.Repeat,
                Icons.Filled.PlayArrow,
                Icons.Filled.SkipNext
            )
        } else {
            listOf(
                Icons.Filled.ScreenRotation,
                Icons.Filled.MoreHoriz,
                Icons.Outlined.FavoriteBorder,
                Icons.Filled.Repeat,
                Icons.Filled.PlayArrow,
                Icons.Filled.SkipNext
            )
        }
        Column(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = if (compact) 3.dp else 4.dp, bottom = if (compact) 26.dp else 32.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 2.5.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            railIcons.forEach { icon ->
                PreviewMiniCircleIcon(
                    icon = icon,
                    ink = ink,
                    size = if (compact) 8.dp else 9.5.dp,
                    iconSize = if (compact) 4.6.dp else 5.5.dp
                )
            }
        }

        // Bottom track info & controls
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = if (compact) 4.5.dp else 5.5.dp, vertical = if (compact) 4.dp else 5.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 1.5.dp else 2.dp)
        ) {
            Text(
                text = track.title,
                fontSize = if (compact) 5.2.sp else 5.8.sp,
                lineHeight = if (compact) 6.sp else 6.6.sp,
                fontWeight = FontWeight.Bold,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist.uppercase(Locale.getDefault()),
                fontSize = if (compact) 3.4.sp else 3.8.sp,
                lineHeight = if (compact) 4.sp else 4.5.sp,
                color = ink.copy(alpha = 0.72f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!compact && lyricLine != null) {
                Text(
                    text = lyricLine,
                    fontSize = 3.8.sp,
                    lineHeight = 4.6.sp,
                    color = ink.copy(alpha = 0.90f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!compact) {
                Text(
                    text = audioSpec,
                    fontSize = 3.1.sp,
                    lineHeight = 3.8.sp,
                    color = ink.copy(alpha = 0.62f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            if (showVolumeSlider) {
                PreviewVolumeRow(ink = ink, fraction = 0.68f, compact = compact)
            }
            if (!compact) {
                PreviewBottomToolbar(ink = ink, outputDevice = outputDevice)
            }
        }
    }
}

@Composable
private fun PreviewGrabberPill(
    tint: Color,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .width(12.dp)
            .height(1.8.dp)
            .background(tint.copy(alpha = 0.44f), CircleShape)
    )
}

@Composable
private fun PreviewSideControlStack(
    ink: Color,
    compact: Boolean
) {
    val icons = if (compact) {
        listOf(
            Icons.Outlined.FavoriteBorder,
            Icons.Filled.Repeat,
            Icons.Filled.PlayArrow,
            Icons.Filled.OndemandVideo
        )
    } else {
        listOf(
            Icons.Filled.ScreenRotation,
            Icons.Filled.MoreHoriz,
            Icons.Outlined.FavoriteBorder,
            Icons.Filled.Repeat,
            Icons.Filled.PlayArrow,
            Icons.Filled.OndemandVideo
        )
    }
    Column(
        verticalArrangement = Arrangement.spacedBy(if (compact) 1.5.dp else 2.5.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        icons.forEach { icon ->
            PreviewMiniCircleIcon(
                icon = icon,
                ink = ink,
                size = if (compact) 8.5.dp else 10.dp,
                iconSize = if (compact) 5.dp else 5.8.dp
            )
        }
    }
}

@Composable
private fun PreviewMiniCircleIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    ink: Color,
    size: Dp,
    iconSize: Dp
) {
    Surface(
        color = ink.copy(alpha = 0.14f),
        shape = CircleShape,
        modifier = Modifier.size(size)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = ink.copy(alpha = 0.92f),
                modifier = Modifier.size(iconSize)
            )
        }
    }
}

@Composable
private fun PreviewThumbBar(
    fraction: Float,
    activeColor: Color,
    trackColor: Color,
    thumbRadius: Dp,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.height(thumbRadius * 2.4f)) {
        val cy = size.height / 2f
        val stroke = 1.1.dp.toPx()
        val endX = size.width * fraction.coerceIn(0f, 1f)
        drawLine(
            color = trackColor,
            start = Offset(0f, cy),
            end = Offset(size.width, cy),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawLine(
            color = activeColor,
            start = Offset(0f, cy),
            end = Offset(endX, cy),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
        drawCircle(
            color = activeColor,
            radius = thumbRadius.toPx(),
            center = Offset(endX.coerceIn(thumbRadius.toPx(), (size.width - thumbRadius.toPx()).coerceAtLeast(thumbRadius.toPx())), cy)
        )
    }
}

@Composable
private fun PreviewVolumeRow(
    ink: Color,
    fraction: Float,
    compact: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.5.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.VolumeDown,
            contentDescription = null,
            tint = ink.copy(alpha = 0.72f),
            modifier = Modifier.size(if (compact) 5.5.dp else 6.dp)
        )
        PreviewThumbBar(
            fraction = fraction,
            activeColor = ink.copy(alpha = 0.88f),
            trackColor = ink.copy(alpha = 0.22f),
            thumbRadius = if (compact) 1.3.dp else 1.5.dp,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.VolumeUp,
            contentDescription = null,
            tint = ink.copy(alpha = 0.72f),
            modifier = Modifier.size(if (compact) 5.5.dp else 6.dp)
        )
    }
}

@Composable
private fun PreviewBottomToolbar(
    ink: Color,
    outputDevice: String
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.Lyrics, contentDescription = null, tint = ink.copy(alpha = 0.80f), modifier = Modifier.size(6.5.dp))
            Icon(Icons.Filled.Headphones, contentDescription = null, tint = ink.copy(alpha = 0.80f), modifier = Modifier.size(6.5.dp))
            Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = ink.copy(alpha = 0.80f), modifier = Modifier.size(6.5.dp))
        }
        Text(
            text = outputDevice,
            fontSize = 3.2.sp,
            lineHeight = 3.8.sp,
            color = ink.copy(alpha = 0.56f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
    }
}

private fun buildFallbackAudioSpec(track: Track): String {
    val khz = if (track.sampleRateHz % 1000 == 0) {
        "${track.sampleRateHz / 1000} kHz"
    } else {
        String.format(Locale.US, "%.1f kHz", track.sampleRateHz / 1000f)
    }
    val bitratePart = if (track.bitrateKbps > 0) " • ${track.bitrateKbps} kbps" else ""
    val ch = if (track.channels == 1) "Mono" else "Stereo"
    return "${track.codec.label} • $khz$bitratePart • $ch"
}

private val PosterPreviewArchShape = GenericShape { size, _ ->
    moveTo(0f, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height * 0.72f)
    quadraticTo(
        size.width * 0.52f,
        size.height * 0.96f,
        0f,
        size.height * 0.99f
    )
    close()
}
