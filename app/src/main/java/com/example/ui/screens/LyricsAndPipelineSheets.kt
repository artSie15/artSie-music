package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.IconButton
import com.example.data.model.FidelityTier
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import com.example.R
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextFieldDefaults
import com.example.ui.theme.contrastingForeground
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AudioPipelineState
import com.example.data.model.LyricLine
import com.example.data.model.LyricsAnimationStyle
import com.example.data.model.LyricsDocument
import com.example.data.model.Track
import com.example.data.repository.LyricsEngine
import com.example.playback.DetectedOutputDevice
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.QualityBadgePill
import com.example.ui.theme.LocalThemePalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

/**
 * Computes a smooth 0f..1f downbeat envelope synchronized to [positionMs] and [bpm].
 */
fun computeRhythmBeatPulse(
    positionMs: Long,
    bpm: Int,
    isPlaying: Boolean = true,
    beatOffsetMs: Long = 0L
): Float {
    if (!isPlaying || bpm <= 0) return 0.18f
    val beatMs = (60_000f / bpm.coerceIn(50, 180)).coerceAtLeast(250f)
    val shifted = (positionMs - beatOffsetMs).coerceAtLeast(0L)
    val phase = ((shifted % beatMs.toLong()).toFloat() / beatMs).coerceIn(0f, 1f)
    return (1f - phase).pow(2.2f).coerceIn(0f, 1f)
}

/**
 * Builds an annotated karaoke-rhythm text span highlighting spoken and currently singing words.
 */
fun buildRhythmAnnotatedLine(
    line: LyricLine,
    effectivePosMs: Long,
    spokenColor: Color,
    activeWordColor: Color,
    upcomingColor: Color
): AnnotatedString = buildAnnotatedString {
    if (line.words.isEmpty()) {
        withStyle(SpanStyle(color = spokenColor, fontWeight = FontWeight.Bold)) {
            append(line.text)
        }
        return@buildAnnotatedString
    }
    line.words.forEach { w ->
        val isSpoken = effectivePosMs >= w.endMs
        val isSingingNow = effectivePosMs in w.startMs until w.endMs
        when {
            isSingingNow -> withStyle(
                SpanStyle(
                    color = activeWordColor,
                    fontWeight = FontWeight.ExtraBold
                )
            ) {
                append(w.text)
            }
            isSpoken -> withStyle(
                SpanStyle(
                    color = spokenColor,
                    fontWeight = FontWeight.Bold
                )
            ) {
                append(w.text)
            }
            else -> withStyle(
                SpanStyle(
                    color = upcomingColor,
                    fontWeight = FontWeight.Medium
                )
            ) {
                append(w.text)
            }
        }
    }
}

@Composable
fun RhythmCadenceBars(
    positionMs: Long,
    bpm: Int,
    isPlaying: Boolean,
    accentColor: Color,
    secondaryColor: Color,
    reduceAnimation: Boolean,
    beatOffsetMs: Long = 0L,
    modifier: Modifier = Modifier
) {
    val pulse = if (reduceAnimation) 0.35f else computeRhythmBeatPulse(positionMs, bpm, isPlaying, beatOffsetMs)
    Canvas(modifier = modifier) {
        val barCount = 5
        val gap = size.width * 0.10f
        val barW = ((size.width - gap * (barCount - 1)) / barCount).coerceAtLeast(2f)
        val tSec = ((positionMs - beatOffsetMs).coerceAtLeast(0L)) / 1000f
        for (i in 0 until barCount) {
            val wave = if (isPlaying && !reduceAnimation) {
                0.35f + 0.65f * ((sin(tSec * (bpm / 60f) * PI + i * 0.9).toFloat() + 1f) * 0.5f)
            } else {
                0.28f
            }
            val heightFrac = (0.28f + wave * (0.45f + 0.27f * pulse)).coerceIn(0.22f, 1f)
            val barH = size.height * heightFrac
            val x = i * (barW + gap)
            val y = (size.height - barH) * 0.5f
            val color = if (i % 2 == 0) accentColor else secondaryColor
            drawRoundRect(
                color = color.copy(alpha = if (isPlaying) 0.92f else 0.45f),
                topLeft = Offset(x, y),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW * 0.5f, barW * 0.5f)
            )
        }
    }
}

@Composable
fun ExpandedLyricsDialog(
    track: Track,
    lyricsDoc: LyricsDocument?,
    positionMs: Long = 0L,
    positionFlow: StateFlow<Long>? = null,
    autoRomanize: Boolean,
    animationStyle: LyricsAnimationStyle,
    canUndoSync: Boolean,
    isPlaying: Boolean = true,
    reduceAnimation: Boolean = false,
    onToggleRomanize: (Boolean) -> Unit,
    onSelectAnimationStyle: (LyricsAnimationStyle) -> Unit,
    onAdjustOffset: (Long) -> Unit,
    onResetOffset: () -> Unit = {},
    onAutoSync: () -> Unit,
    onUndoSync: () -> Unit,
    onSeekToMs: (Long) -> Unit,
    onSaveCustomLyrics: (String) -> Unit = {},
    onRemoveOnlineLyrics: () -> Unit = {},
    onRestoreOnlineLyrics: () -> Unit = {},
    onTapSyncLine: (Int) -> Unit = {},
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    accentTint: Color? = null,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = LocalThemePalette.current
    var showShareCard by remember { mutableStateOf(false) }
    var showLyricVideoPreview by remember { mutableStateOf(false) }
    var showEditLyricsDialog by remember { mutableStateOf(false) }
    var tapSyncMode by remember { mutableStateOf(false) }
    var tapSyncCursor by remember(track.id) { mutableIntStateOf(0) }

    val livePositionMs = if (positionFlow != null) {
        positionFlow.collectAsStateWithLifecycle().value
    } else {
        positionMs
    }
    val lines = lyricsDoc?.lines.orEmpty()
    val bpm = lyricsDoc?.estimatedBpm ?: 104
    val beatOffsetMs = lyricsDoc?.beatOffsetMs ?: 0L
    val smoothPositionMs = com.example.ui.components.rememberSmoothLyricsPositionMs(
        basePositionMs = livePositionMs,
        isPlaying = isPlaying,
        reduceAnimation = reduceAnimation
    )
    val effectivePos = smoothPositionMs + (lyricsDoc?.offsetMs ?: 0L)
    val activeIdx = remember(lines, effectivePos) {
        lines.indexOfLast { it.timestampMs <= effectivePos }.coerceAtLeast(0)
    }
    val beatPulse = if (reduceAnimation) 0.25f else computeRhythmBeatPulse(effectivePos, bpm, isPlaying, beatOffsetMs)

    val listState = rememberLazyListState()
    LaunchedEffect(activeIdx, tapSyncMode, tapSyncCursor) {
        if (lines.isNotEmpty()) {
            val targetIdx = if (tapSyncMode) tapSyncCursor.coerceIn(0, lines.lastIndex) else activeIdx
            if (targetIdx in lines.indices) {
                runCatching { listState.animateScrollToItem((targetIdx - 1).coerceAtLeast(0)) }
            }
        }
    }

    val isOnlineLyrics = lyricsDoc?.isOnlineSource == true || LyricsEngine.isOnlineLyricsProvider(lyricsDoc?.provider)
    val isOnlineRemoved = lyricsDoc?.onlineLyricsRemoved == true
    val offsetMs = lyricsDoc?.offsetMs ?: 0L
    val importLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    withContext(Dispatchers.IO) {
                        LyricsEngine.readLyricsFromUri(context, uri)
                    }
                }.onSuccess { text ->
                    if (text.isNotBlank()) {
                        onSaveCustomLyrics(text)
                    } else {
                        Toast.makeText(context, "Selected .LRC file was empty", Toast.LENGTH_SHORT).show()
                    }
                }.onFailure {
                    Toast.makeText(context, "Could not read .LRC file", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    val glassAccent = accentTint ?: palette.accent
    val glassFilterChipColors = FilterChipDefaults.filterChipColors(
        containerColor = Color.White.copy(alpha = 0.08f),
        labelColor = Color.White,
        iconColor = Color.White.copy(alpha = 0.85f),
        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
        selectedLabelColor = Color.White,
        selectedLeadingIconColor = Color.White
    )
    val glassFilterChipBorder = FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = false,
        borderColor = Color.White.copy(alpha = 0.22f),
        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
    )
    val glassOutlinedColors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)
    val glassOutlinedBorder = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
    val glassTextButtonColors = ButtonDefaults.textButtonColors(contentColor = Color.White.copy(alpha = 0.90f))

    BackHandler(enabled = !showEditLyricsDialog && !showShareCard && !showLyricVideoPreview) {
        onDismiss()
    }

    // Transparent unblurred outer background so the screen behind stays sharp; Liquid Glass applies only to the card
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
        LiquidGlassCard(
            cornerRadius = 26.dp,
            backdropLayer = backdropLayer,
            backdropCoordsProvider = backdropCoordsProvider,
            blurRadiusDp = 4.2.dp,
            fallbackBlurRadiusDp = 5.5.dp,
            waveAmpDp = 1.95.dp,
            accentTint = glassAccent,
            isLightOverride = false,
            reduceAnimation = reduceAnimation,
            shadowElevation = 22.dp,
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 500.dp)
                .heightIn(max = 680.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("expanded_lyrics_dialog")
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = track.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = Color.White
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            RhythmCadenceBars(
                                positionMs = effectivePos,
                                bpm = bpm,
                                isPlaying = isPlaying,
                                accentColor = MaterialTheme.colorScheme.primary,
                                secondaryColor = lerp(MaterialTheme.colorScheme.primary, Color.White, 0.24f),
                                reduceAnimation = reduceAnimation,
                                beatOffsetMs = beatOffsetMs,
                                modifier = Modifier.size(width = 22.dp, height = 14.dp)
                            )
                            Text(
                                text = "${lyricsDoc?.provider ?: "Offline Lyrics"} • $bpm BPM • Offset ${LyricsEngine.formatLyricsOffset(offsetMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = lerp(MaterialTheme.colorScheme.primary, Color.White, 0.22f)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(min = 300.dp, max = 460.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Primary controls row (horizontally scrollable for compact screens)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilterChip(
                                selected = autoRomanize,
                                onClick = { onToggleRomanize(!autoRomanize) },
                                label = { Text("Romanize") },
                                leadingIcon = { Icon(Icons.Filled.Translate, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                colors = glassFilterChipColors,
                                border = glassFilterChipBorder
                            )
                            if (lines.isNotEmpty()) {
                                FilterChip(
                                    selected = tapSyncMode,
                                    onClick = {
                                        tapSyncMode = !tapSyncMode
                                        tapSyncCursor = activeIdx.coerceIn(0, lines.lastIndex)
                                    },
                                    label = { Text("Tap Sync") },
                                    leadingIcon = { Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(14.dp)) },
                                    colors = glassFilterChipColors,
                                    border = glassFilterChipBorder,
                                    modifier = Modifier.testTag("lyrics_tap_sync_chip")
                                )
                                OutlinedButton(
                                    onClick = onAutoSync,
                                    colors = glassOutlinedColors,
                                    border = glassOutlinedBorder,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Filled.AutoFixHigh, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Auto-Sync")
                                }
                            }
                            OutlinedButton(
                                onClick = { showEditLyricsDialog = true },
                                colors = glassOutlinedColors,
                                border = glassOutlinedBorder,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("lyrics_edit_button")
                            ) {
                                Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (lines.isEmpty()) "Paste" else "Edit")
                            }
                            OutlinedButton(
                                onClick = { importLrcLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                                colors = glassOutlinedColors,
                                border = glassOutlinedBorder,
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                modifier = Modifier.testTag("lyrics_import_button")
                            ) {
                                Icon(Icons.Filled.FileOpen, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(".LRC")
                            }
                            if (isOnlineLyrics) {
                                OutlinedButton(
                                    onClick = onRemoveOnlineLyrics,
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFB4AB)),
                                    border = BorderStroke(1.dp, Color(0xFFFFB4AB).copy(alpha = 0.45f)),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("lyrics_remove_online_button")
                                ) {
                                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Remove Online")
                                }
                            } else if (isOnlineRemoved) {
                                OutlinedButton(
                                    onClick = onRestoreOnlineLyrics,
                                    colors = glassOutlinedColors,
                                    border = glassOutlinedBorder,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                    modifier = Modifier.testTag("lyrics_restore_online_button")
                                ) {
                                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Restore Online")
                                }
                            }
                            if (canUndoSync) {
                                OutlinedButton(
                                    onClick = onUndoSync,
                                    colors = glassOutlinedColors,
                                    border = glassOutlinedBorder,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.Undo, contentDescription = "Undo sync", modifier = Modifier.size(14.dp))
                                }
                            }
                        }

                        // Offset (persisted per track) & Rhythm Style row
                        if (lines.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { onAdjustOffset(-500L) }, colors = glassTextButtonColors) { Text("-500") }
                                TextButton(onClick = { onAdjustOffset(-100L) }, colors = glassTextButtonColors) { Text("-100") }
                                if (offsetMs != 0L) {
                                    TextButton(
                                        onClick = onResetOffset,
                                        colors = glassTextButtonColors,
                                        modifier = Modifier.testTag("lyrics_reset_offset_button")
                                    ) {
                                        Icon(Icons.Filled.RestartAlt, contentDescription = "Reset offset", modifier = Modifier.size(14.dp))
                                        Spacer(Modifier.width(2.dp))
                                        Text(LyricsEngine.formatLyricsOffset(offsetMs))
                                    }
                                }
                                TextButton(onClick = { onAdjustOffset(100L) }, colors = glassTextButtonColors) { Text("+100") }
                                TextButton(onClick = { onAdjustOffset(500L) }, colors = glassTextButtonColors) { Text("+500") }
                                TextButton(
                                    onClick = {
                                        val nextIdx = (animationStyle.ordinal + 1) % LyricsAnimationStyle.entries.size
                                        onSelectAnimationStyle(LyricsAnimationStyle.entries[nextIdx])
                                    },
                                    colors = glassTextButtonColors
                                ) {
                                    Text(animationStyle.label)
                                }
                            }
                        }

                        if (lines.isEmpty()) {
                            // Offline Instrumental / Untagged Local Rhythm Card (frosted inner glass)
                            Surface(
                                color = Color.White.copy(alpha = 0.06f),
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth()
                                    .testTag("lyrics_offline_rhythm_empty")
                            ) {
                                Column(
                                    modifier = Modifier.padding(20.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(72.dp)
                                            .scale(1f + beatPulse * 0.14f)
                                            .clip(CircleShape)
                                            .background(palette.accent.copy(alpha = 0.18f + beatPulse * 0.16f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.GraphicEq,
                                            contentDescription = "Offline rhythm pulse",
                                            tint = lerp(palette.accent, Color.White, 0.18f),
                                            modifier = Modifier.size(34.dp)
                                        )
                                    }
                                    Spacer(Modifier.height(14.dp))
                                    Text(
                                        text = if (isOnlineRemoved) "Online Lyrics Removed" else "Offline Rhythm Pulse • $bpm BPM",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = Color.White
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        text = if (isOnlineRemoved) {
                                            "Online lyrics have been removed for this track. Paste lyrics or import a .LRC file to save as main lyrics."
                                        } else {
                                            "No embedded or .LRC lyrics found for this local track yet. Import a .LRC/.TXT file or paste lyrics to save as main lyrics."
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.74f),
                                        textAlign = TextAlign.Center
                                    )
                                    Spacer(Modifier.height(16.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { showEditLyricsDialog = true },
                                            modifier = Modifier.testTag("lyrics_empty_paste_btn")
                                        ) {
                                            Text("Paste Lyrics")
                                        }
                                        OutlinedButton(
                                            onClick = { importLrcLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*")) },
                                            colors = glassOutlinedColors,
                                            border = glassOutlinedBorder,
                                            modifier = Modifier.testTag("lyrics_empty_import_btn")
                                        ) {
                                            Text("Import .LRC")
                                        }
                                    }
                                    if (isOnlineRemoved) {
                                        Spacer(Modifier.height(6.dp))
                                        TextButton(
                                            onClick = onRestoreOnlineLyrics,
                                            colors = glassTextButtonColors
                                        ) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(14.dp))
                                            Spacer(Modifier.width(4.dp))
                                            Text("Fetch Online Lyrics Again")
                                        }
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                itemsIndexed(
                                    items = lines,
                                    key = { idx, line -> "${idx}_${line.timestampMs}" },
                                    contentType = { _, _ -> "lyric_line" }
                                ) { idx, line ->
                                    val isActive = if (tapSyncMode) idx == tapSyncCursor else idx == activeIdx
                                    val isSpringSlide = animationStyle == LyricsAnimationStyle.SPRING_SLIDE
                                    val isEditorial = animationStyle == LyricsAnimationStyle.TYPEWRITER_FADE
                                    val isMinimal = animationStyle == LyricsAnimationStyle.MINIMAL_FOCUS
                                    val isRiseGlow = animationStyle == LyricsAnimationStyle.KARAOKE_GLOW

                                    val scale by animateFloatAsState(
                                        targetValue = when {
                                            isActive && isSpringSlide && !reduceAnimation ->
                                                1.045f + beatPulse * 0.03f
                                            isActive && isRiseGlow && !reduceAnimation -> 1.015f
                                            else -> 1f
                                        },
                                        animationSpec = if (isSpringSlide) {
                                            spring(
                                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                                stiffness = Spring.StiffnessLow
                                            )
                                        } else {
                                            spring()
                                        },
                                        label = "lyric_scale"
                                    )
                                    val slideOffsetX by animateDpAsState(
                                        targetValue = if (isActive && isSpringSlide && !reduceAnimation) 10.dp else 0.dp,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioMediumBouncy,
                                            stiffness = Spring.StiffnessLow
                                        ),
                                        label = "lyric_slide_x"
                                    )
                                    val lineTint by animateColorAsState(
                                        targetValue = when {
                                            isActive -> lerp(MaterialTheme.colorScheme.primary, Color.White, 0.25f)
                                            isMinimal -> Color.White.copy(alpha = 0.56f)
                                            isEditorial -> Color.White.copy(alpha = 0.62f)
                                            else -> Color.White.copy(alpha = 0.72f)
                                        },
                                        label = "lyric_color"
                                    )
                                    val inactiveAlpha = when {
                                        isActive || tapSyncMode -> 1f
                                        isMinimal -> 0.24f
                                        isEditorial -> 0.52f
                                        else -> 0.88f
                                    }
                                    val lineFontFamily = if (isEditorial) FontFamily.Serif else FontFamily.Default

                                    Surface(
                                        color = when {
                                            !isActive -> Color.Transparent
                                            isMinimal -> Color.Transparent
                                            isEditorial -> Color.White.copy(alpha = 0.06f)
                                            isSpringSlide -> MaterialTheme.colorScheme.primary.copy(alpha = 0.20f)
                                            else -> Color.White.copy(alpha = 0.14f)
                                        },
                                        border = when {
                                            !isActive -> null
                                            isMinimal || isEditorial -> null
                                            isSpringSlide -> BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.55f))
                                            else -> BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
                                        },
                                        shape = RoundedCornerShape(if (isEditorial) 6.dp else 12.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .offset(x = slideOffsetX)
                                            .scale(scale)
                                            .alpha(inactiveAlpha)
                                            .clickable {
                                                if (tapSyncMode) {
                                                    tapSyncCursor = idx
                                                } else {
                                                    onSeekToMs(line.timestampMs)
                                                }
                                            }
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                        ) {
                                            if (isActive && (isEditorial || isSpringSlide) && !tapSyncMode) {
                                                Box(
                                                    modifier = Modifier
                                                        .width(if (isSpringSlide) 4.dp else 2.dp)
                                                        .height(22.dp)
                                                        .clip(CircleShape)
                                                        .background(
                                                            if (isSpringSlide) MaterialTheme.colorScheme.primary
                                                            else Color.White.copy(alpha = 0.85f)
                                                        )
                                                )
                                                Spacer(Modifier.width(10.dp))
                                            }
                                            Column(modifier = Modifier.weight(1f)) {
                                                if (isActive && !tapSyncMode) {
                                                    val nextTs = lines.getOrNull(idx + 1)?.timestampMs
                                                    com.example.ui.components.KaraokeSweepLine(
                                                        line = line,
                                                        lineIndex = idx,
                                                        nextLineTimestampMs = nextTs,
                                                        effectivePosMs = effectivePos,
                                                        baseFontSize = if (isMinimal) 19.sp else 17.sp,
                                                        spokenColor = Color.White,
                                                        activeWordColor = lerp(MaterialTheme.colorScheme.primary, palette.teal, 0.35f),
                                                        upcomingColor = Color.White.copy(alpha = 0.45f),
                                                        reduceAnimation = reduceAnimation,
                                                        animationStyle = animationStyle,
                                                        isPosterHeroMode = false
                                                    )
                                                    if (!isMinimal) {
                                                        val resolvedWords = remember(line.timestampMs, line.text, line.words, nextTs) {
                                                            com.example.ui.components.resolveKaraokeWords(line, nextTs)
                                                        }
                                                        val firstWordStart = resolvedWords.firstOrNull()?.startMs ?: line.timestampMs
                                                        val lastWordEnd = (resolvedWords.lastOrNull()?.endMs ?: (firstWordStart + 2400L))
                                                            .coerceAtLeast(firstWordStart + 400L)
                                                        val lineFrac = ((effectivePos - firstWordStart).toFloat() / (lastWordEnd - firstWordStart).toFloat()).coerceIn(0f, 1f)
                                                        Spacer(Modifier.height(4.dp))
                                                        LinearProgressIndicator(
                                                            progress = { lineFrac },
                                                            modifier = Modifier
                                                                .fillMaxWidth(if (isEditorial) 0.38f else 0.55f)
                                                                .height(if (isEditorial) 1.5.dp else 2.5.dp)
                                                                .clip(CircleShape),
                                                            color = if (isEditorial) Color.White.copy(alpha = 0.72f) else MaterialTheme.colorScheme.primary,
                                                            trackColor = Color.White.copy(alpha = 0.16f)
                                                        )
                                                    }
                                                } else {
                                                    Row(
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                                    ) {
                                                        if (tapSyncMode) {
                                                            Text(
                                                                text = LyricsEngine.formatLrcTimestamp(line.timestampMs),
                                                                style = MaterialTheme.typography.labelSmall,
                                                                color = palette.teal
                                                            )
                                                        }
                                                        Text(
                                                            text = line.text,
                                                            style = (if (isActive) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
                                                                .copy(fontFamily = lineFontFamily),
                                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                                            color = lineTint
                                                        )
                                                    }
                                                }
                                                if (autoRomanize && !line.romanizedText.isNullOrBlank()) {
                                                    Text(
                                                        text = line.romanizedText,
                                                        style = MaterialTheme.typography.labelMedium.copy(fontFamily = lineFontFamily),
                                                        color = palette.teal.copy(alpha = 0.90f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        // Tap-sync stamp button OR Share Card & Lyric Video buttons
                        if (tapSyncMode && lines.isNotEmpty()) {
                            Button(
                                onClick = {
                                    val idxToStamp = tapSyncCursor.coerceIn(0, lines.lastIndex)
                                    onTapSyncLine(idxToStamp)
                                    if (idxToStamp < lines.lastIndex) {
                                        tapSyncCursor = idxToStamp + 1
                                    } else {
                                        tapSyncMode = false
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("lyrics_stamp_line_btn")
                            ) {
                                Icon(Icons.Filled.TouchApp, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Stamp Line ${tapSyncCursor + 1}/${lines.size} at Current Beat")
                            }
                        } else if (lines.isNotEmpty()) {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = { showShareCard = true },
                                    colors = glassOutlinedColors,
                                    border = glassOutlinedBorder,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share Card")
                                }
                                OutlinedButton(
                                    onClick = { showLyricVideoPreview = true },
                                    colors = glassOutlinedColors,
                                    border = glassOutlinedBorder,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Filled.Movie, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Lyric Video")
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Button(onClick = onDismiss) { Text("Close") }
                    }
                }
            }
        }
        // In-window full-screen frosted glass Edit Lyrics overlay (matching Up Next & Voice Command)
        AnimatedVisibility(
            visible = showEditLyricsDialog,
            enter = fadeIn(tween(if (reduceAnimation) 0 else 160)),
            exit = fadeOut(tween(if (reduceAnimation) 0 else 140)),
            modifier = Modifier.fillMaxSize()
        ) {
            BackHandler { showEditLyricsDialog = false }
            var editorText by remember(track.id) {
                mutableStateOf(
                    if (lines.isNotEmpty()) {
                        lines.joinToString("\n") { "${LyricsEngine.formatLrcTimestamp(it.timestampMs)}${it.text}" }
                    } else ""
                )
            }
            var editorTouched by remember(track.id) { mutableStateOf(false) }
            var editorImportNote by remember(track.id) { mutableStateOf<String?>(null) }
            LaunchedEffect(track.id, lines) {
                if (!editorTouched) {
                    editorText = if (lines.isNotEmpty()) {
                        lines.joinToString("\n") { "${LyricsEngine.formatLrcTimestamp(it.timestampMs)}${it.text}" }
                    } else ""
                }
            }
            val editorImportLrcLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    scope.launch {
                        runCatching {
                            withContext(Dispatchers.IO) {
                                LyricsEngine.readLyricsFromUri(context, uri)
                            }
                        }.onSuccess { text ->
                            if (text.isNotBlank()) {
                                editorText = text
                                editorTouched = true
                                val lineCount = text.lines().count { it.isNotBlank() }
                                editorImportNote = "Imported .LRC ($lineCount lines) — tap Save as Main Lyrics"
                            } else {
                                editorImportNote = "Selected .LRC file was empty"
                                Toast.makeText(context, "Selected .LRC file was empty", Toast.LENGTH_SHORT).show()
                            }
                        }.onFailure {
                            editorImportNote = "Could not read .LRC file"
                            Toast.makeText(context, "Could not read .LRC file", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            val primaryAccent = lerp(glassAccent, Color.White, 0.14f)
            val secondaryAccent = lerp(MaterialTheme.colorScheme.primary, Color.White, 0.22f)
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                        .testTag("edit_lyrics_fullscreen_overlay")
                ) {
                    if (backdropLayer != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    renderEffect = android.graphics.RenderEffect.createBlurEffect(
                                        46f,
                                        46f,
                                        android.graphics.Shader.TileMode.CLAMP
                                    ).asComposeRenderEffect()
                                }
                                .drawWithCache {
                                    onDrawWithContent {
                                        if (!backdropLayer.isReleased && backdropLayer.size.width > 0 && backdropLayer.size.height > 0) {
                                            drawLayer(backdropLayer)
                                        }
                                    }
                                }
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.68f))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.80f))
                        )
                    }
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(primaryAccent.copy(alpha = 0.24f), Color.Transparent),
                                center = Offset(size.width * 0.5f, size.height * 0.62f),
                                radius = size.maxDimension * 0.56f
                            ),
                            center = Offset(size.width * 0.5f, size.height * 0.62f),
                            radius = size.maxDimension * 0.56f
                        )
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(secondaryAccent.copy(alpha = 0.12f), Color.Transparent),
                                center = Offset(size.width * 0.18f, size.height * 0.16f),
                                radius = size.maxDimension * 0.42f
                            ),
                            center = Offset(size.width * 0.18f, size.height * 0.16f),
                            radius = size.maxDimension * 0.42f
                        )
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 560.dp)
                            .align(Alignment.Center)
                            .windowInsetsPadding(WindowInsets.safeDrawing)
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Top bar matching Voice Command layout
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .border(1.dp, primaryAccent.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                                    .background(primaryAccent.copy(alpha = 0.14f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .background(primaryAccent, CircleShape)
                                )
                                Text(
                                    text = "Edit Lyrics",
                                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = Color.White
                                )
                            }
                            IconButton(
                                onClick = { showEditLyricsDialog = false },
                                modifier = Modifier.testTag("lyrics_editor_close_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Close,
                                    contentDescription = "Close editor",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 1
                            )
                            Text(
                                text = "Paste [mm:ss.xx] LRC or plain lyrics, or import a .LRC file. Saved lyrics become this track's main lyrics.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.68f)
                            )
                        }

                        // Frosted glass action buttons
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                color = Color.White.copy(alpha = 0.10f),
                                shape = RoundedCornerShape(999.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable {
                                        editorImportLrcLauncher.launch(arrayOf("text/*", "application/octet-stream", "*/*"))
                                    }
                                    .testTag("lyrics_editor_import_lrc_btn")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.FileOpen, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Import .LRC", color = Color.White, style = MaterialTheme.typography.labelLarge)
                                }
                            }
                            if (isOnlineLyrics) {
                                Surface(
                                    color = MaterialTheme.colorScheme.error.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(999.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
                                    modifier = Modifier
                                        .weight(1f)
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(999.dp))
                                        .clickable {
                                            onRemoveOnlineLyrics()
                                            editorText = ""
                                            editorTouched = true
                                            editorImportNote = "Removed online lyrics — paste or import a .LRC, then tap Save"
                                        }
                                        .testTag("lyrics_editor_remove_online_btn")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                        horizontalArrangement = Arrangement.Center,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.DeleteOutline, contentDescription = null, tint = Color(0xFFFFB4AB), modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Remove Online", color = Color(0xFFFFB4AB), style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }

                        editorImportNote?.let { note ->
                            Text(
                                text = note,
                                style = MaterialTheme.typography.labelSmall,
                                color = primaryAccent
                            )
                        }

                        // Full-height frosted glass text editor
                        OutlinedTextField(
                            value = editorText,
                            onValueChange = {
                                editorText = it
                                editorTouched = true
                            },
                            placeholder = {
                                Text(
                                    text = "[00:12.40] Paste synced .LRC or plain lyrics here…",
                                    color = Color.White.copy(alpha = 0.42f)
                                )
                            },
                            shape = RoundedCornerShape(22.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White.copy(alpha = 0.94f),
                                focusedContainerColor = Color.White.copy(alpha = 0.08f),
                                unfocusedContainerColor = Color.White.copy(alpha = 0.06f),
                                focusedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.78f),
                                unfocusedBorderColor = Color.White.copy(alpha = 0.20f),
                                cursorColor = primaryAccent
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .testTag("lyrics_editor_textfield")
                        )

                        // Bottom action bar
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showEditLyricsDialog = false },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.26f)),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 50.dp)
                            ) {
                                Text("Cancel", fontWeight = FontWeight.Medium)
                            }
                            Button(
                                onClick = {
                                    onSaveCustomLyrics(editorText)
                                    showEditLyricsDialog = false
                                },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = contrastingForeground(MaterialTheme.colorScheme.primary)
                                ),
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier
                                    .weight(1.4f)
                                    .heightIn(min = 50.dp)
                                    .testTag("lyrics_editor_save_main_btn")
                            ) {
                                Text("Save as Main Lyrics", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }

    if (showShareCard) {
        val selectedText = lines.getOrNull(activeIdx)?.text ?: track.title
        val cardStart = lerp(Color(0xFF10131E), palette.accent, 0.16f)
        val cardEnd = lerp(Color(0xFF141826), palette.teal, 0.14f)
        AlertDialog(
            onDismissRequest = { showShareCard = false },
            title = { Text("Lyrics Share Card") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(listOf(cardStart, cardEnd)),
                            RoundedCornerShape(18.dp)
                        )
                        .padding(20.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("artSie • ${track.formatBadge} • $bpm BPM", style = MaterialTheme.typography.labelSmall, color = palette.accent)
                        Text("“$selectedText”", style = MaterialTheme.typography.titleLarge, color = Color.White)
                        lines.getOrNull(activeIdx)?.romanizedText?.let { rom ->
                            Text(rom, style = MaterialTheme.typography.bodyMedium, color = palette.teal)
                        }
                        Text("${track.title} — ${track.artist}", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.78f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, "“$selectedText”\n— ${track.title} by ${track.artist} (via artSie)")
                    }
                    context.startActivity(Intent.createChooser(shareIntent, "Share Lyrics Card"))
                    showShareCard = false
                }) { Text("Share") }
            },
            dismissButton = {
                TextButton(onClick = { showShareCard = false }) { Text("Close") }
            }
        )
    }

    if (showLyricVideoPreview) {
        val currentLine = lines.getOrNull(activeIdx)?.text ?: track.title
        val nextLine = lines.getOrNull(activeIdx + 1)?.text ?: ""
        val radialEdge = Color(0xFF0A0C12)
        val radialCore = lerp(radialEdge, palette.accent, 0.24f)
        AlertDialog(
            onDismissRequest = { showLyricVideoPreview = false },
            title = { Text("Lyric Video Preview") },
            text = {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(
                            Brush.radialGradient(listOf(radialCore, radialEdge)),
                            RoundedCornerShape(18.dp)
                        )
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(currentLine, style = MaterialTheme.typography.titleLarge, color = palette.accent, textAlign = TextAlign.Center)
                        if (nextLine.isNotBlank()) {
                            Text(nextLine, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.58f), textAlign = TextAlign.Center)
                        }
                        Text("${track.title} • $bpm BPM • 60fps Canvas", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.65f))
                    }
                }
            },
            confirmButton = {
                Button(onClick = { showLyricVideoPreview = false }) { Text("Done") }
            }
        )
    }
}

private data class FidelityVisualStyle(
    val ringColor: Color,
    val pillTextColor: Color,
    val captionColor: Color
)

private fun fidelityStyleFor(tier: FidelityTier): FidelityVisualStyle = when (tier) {
    FidelityTier.BIT_PERFECT -> FidelityVisualStyle(
        ringColor = Color(0xFF7BE09B),
        pillTextColor = Color(0xFF8EF0AC),
        captionColor = Color(0xFF7CE09B)
    )
    FidelityTier.DIRECT_OUTPUT -> FidelityVisualStyle(
        ringColor = Color(0xFF69C9FF),
        pillTextColor = Color(0xFF8AD7FF),
        captionColor = Color(0xFF69C9FF)
    )
    FidelityTier.ORIGINAL_QUALITY -> FidelityVisualStyle(
        ringColor = Color(0xFFF0F3F8),
        pillTextColor = Color(0xFFE6EBF2),
        captionColor = Color(0xFFD5DCE5)
    )
    FidelityTier.BLUETOOTH -> FidelityVisualStyle(
        ringColor = Color(0xFF9EB2FF),
        pillTextColor = Color(0xFFB5C5FF),
        captionColor = Color(0xFF9EB2FF)
    )
    FidelityTier.MODIFIED -> FidelityVisualStyle(
        ringColor = Color(0xFFF4B25A),
        pillTextColor = Color(0xFFFFC97A),
        captionColor = Color(0xFFF4B25A)
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioPipelineInspectorDialog(
    pipelineState: AudioPipelineState,
    availableOutputs: List<DetectedOutputDevice>,
    activeOutput: DetectedOutputDevice,
    onSelectOutput: (DetectedOutputDevice) -> Unit,
    onRefreshDevices: () -> Unit,
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    accentTint: Color? = null,
    reduceAnimation: Boolean = false,
    onOpenAudioSettings: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val mutedLabel = Color(0xFF9EA5B0)
    val sectionHeaderColor = Color(0xFF98A0AB)
    val dividerColor = Color.White.copy(alpha = 0.09f)
    val tierStyle = fidelityStyleFor(pipelineState.fidelityTier)
    val scoreColor = tierStyle.ringColor
    var showFidelityGuide by remember { mutableStateOf(false) }

    val pulseProgress = if (reduceAnimation) {
        0f
    } else {
        val infiniteTransition = rememberInfiniteTransition(label = "pipeline_running_light")
        val animated by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "pipeline_pulse_phase"
        )
        animated
    }

    val outputIcon = when {
        activeOutput.isUsbDac -> Icons.Filled.Usb
        activeOutput.typeLabel.contains("Wired", ignoreCase = true) -> Icons.Filled.Headphones
        else -> Icons.Filled.Speaker
    }

    BackHandler {
        if (showFidelityGuide) showFidelityGuide = false else onDismiss()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        LiquidGlassCard(
            cornerRadius = 26.dp,
            backdropLayer = backdropLayer,
            backdropCoordsProvider = backdropCoordsProvider,
            blurRadiusDp = 4.6.dp,
            fallbackBlurRadiusDp = 6.dp,
            waveAmpDp = 1.9.dp,
            accentTint = accentTint ?: MaterialTheme.colorScheme.primary,
            isLightOverride = false,
            reduceAnimation = reduceAnimation,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth(0.88f)
                .widthIn(max = 380.dp)
                .heightIn(max = 640.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("pipeline_inspector_dialog")
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 18.dp, bottom = 14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Centered Header
                    Text(
                        text = stringResource(R.string.audio_pipeline_title),
                        style = MaterialTheme.typography.titleLarge.copy(
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 18.sp
                        ),
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = stringResource(R.string.audio_pipeline_subtitle),
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                        color = mutedLabel,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(12.dp))

                    // Scrollable body
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .padding(horizontal = 14.dp),
                        contentPadding = PaddingValues(bottom = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(0.dp)
                    ) {
                        // Fidelity Card (tap to open Fidelity Guide)
                        item {
                            Surface(
                                color = Color.White.copy(alpha = 0.06f),
                                shape = RoundedCornerShape(16.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.09f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { showFidelityGuide = true }
                                    .testTag("audio_pipeline_fidelity_card")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 11.dp, bottom = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Circular Fidelity Gauge
                                    Box(
                                        modifier = Modifier.size(58.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val strokePx = 5.dp.toPx()
                                            val inset = strokePx / 2f
                                            val arcSize = Size(size.width - strokePx, size.height - strokePx)
                                            val arcTopLeft = Offset(inset, inset)
                                            drawArc(
                                                color = Color.White.copy(alpha = 0.14f),
                                                startAngle = -90f,
                                                sweepAngle = 360f,
                                                useCenter = false,
                                                topLeft = arcTopLeft,
                                                size = arcSize,
                                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                            )
                                            val sweep = (pipelineState.fidelityScore.coerceIn(0, 100) / 100f) * 360f
                                            drawArc(
                                                color = scoreColor,
                                                startAngle = -90f,
                                                sweepAngle = sweep,
                                                useCenter = false,
                                                topLeft = arcTopLeft,
                                                size = arcSize,
                                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                            )
                                        }
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(
                                                text = "${pipelineState.fidelityScore}",
                                                style = MaterialTheme.typography.titleMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 15.sp
                                                ),
                                                color = Color.White
                                            )
                                            Text(
                                                text = "/100",
                                                style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp),
                                                color = mutedLabel
                                            )
                                        }
                                    }

                                    Spacer(Modifier.width(12.dp))

                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.audio_pipeline_fidelity_label),
                                            style = MaterialTheme.typography.labelSmall.copy(
                                                letterSpacing = 1.1.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 9.5.sp
                                            ),
                                            color = mutedLabel
                                        )
                                        Text(
                                            text = pipelineState.fidelityTitle,
                                            style = MaterialTheme.typography.titleMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 15.sp,
                                                lineHeight = 18.sp
                                            ),
                                            color = Color.White
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            FidelityPillBadge(
                                                text = pipelineState.fidelityPillLabel,
                                                accentColor = scoreColor,
                                                textColor = tierStyle.pillTextColor
                                            )
                                            pipelineState.fidelitySecondaryPill?.let { secondary ->
                                                FidelityPillBadge(
                                                    text = secondary,
                                                    accentColor = scoreColor,
                                                    textColor = tierStyle.pillTextColor
                                                )
                                            }
                                        }
                                    }

                                    IconButton(
                                        onClick = { showFidelityGuide = true },
                                        modifier = Modifier.testTag("audio_pipeline_fidelity_info_btn")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Outlined.Info,
                                            contentDescription = stringResource(R.string.cd_fidelity_guide),
                                            tint = mutedLabel,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }

                            Spacer(Modifier.height(8.dp))

                            Text(
                                text = pipelineState.fidelityCaption,
                                style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.5.sp),
                                color = tierStyle.captionColor,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )

                            Spacer(Modifier.height(12.dp))
                        }

                        // 1. TRACK INFO
                        item {
                            PipelineTimelineSection(
                                icon = Icons.Filled.AudioFile,
                                header = stringResource(R.string.audio_pipeline_section_track_info),
                                headerColor = sectionHeaderColor,
                                labelColor = mutedLabel,
                                dividerColor = dividerColor,
                                showConnectorBelow = true,
                                pulseProgress = pulseProgress,
                                stageIndex = 0,
                                pulseColor = scoreColor,
                                reduceAnimation = reduceAnimation,
                                rows = listOf(
                                    "Source:" to pipelineState.sourceLabel,
                                    "Format:" to pipelineState.formatLabel,
                                    "Bit Depth:" to pipelineState.bitDepthLabel,
                                    "Sample Rate:" to pipelineState.sampleRateLabel,
                                    "Bitrate:" to pipelineState.bitrateLabel,
                                    "PCM Data Rate:" to pipelineState.pcmDataRateLabel,
                                    "Channels:" to pipelineState.channelsLabel
                                )
                            )
                        }

                        // 2. DECODER
                        item {
                            PipelineTimelineSection(
                                icon = Icons.Filled.Memory,
                                header = stringResource(R.string.audio_pipeline_section_decoder),
                                headerColor = sectionHeaderColor,
                                labelColor = mutedLabel,
                                dividerColor = dividerColor,
                                showConnectorBelow = true,
                                pulseProgress = pulseProgress,
                                stageIndex = 1,
                                pulseColor = scoreColor,
                                reduceAnimation = reduceAnimation,
                                rows = listOf(
                                    "Decoder Name:" to pipelineState.decoderName
                                )
                            )
                        }

                        // 3. RESAMPLER
                        item {
                            PipelineTimelineSection(
                                icon = Icons.Filled.Tune,
                                header = stringResource(R.string.audio_pipeline_section_resampler),
                                headerColor = sectionHeaderColor,
                                labelColor = mutedLabel,
                                dividerColor = dividerColor,
                                showConnectorBelow = true,
                                pulseProgress = pulseProgress,
                                stageIndex = 2,
                                pulseColor = scoreColor,
                                reduceAnimation = reduceAnimation,
                                rows = listOf(
                                    "I/O Rate:" to pipelineState.resamplerIoRate,
                                    "Type:" to pipelineState.resamplerType,
                                    "Cutoff:" to pipelineState.resamplerCutoff,
                                    "Quality:" to pipelineState.resamplerQuality
                                )
                            )
                        }

                        // 4. DSP
                        item {
                            PipelineTimelineSection(
                                icon = Icons.Filled.Equalizer,
                                header = stringResource(R.string.audio_pipeline_section_dsp),
                                headerColor = sectionHeaderColor,
                                labelColor = mutedLabel,
                                dividerColor = dividerColor,
                                showConnectorBelow = true,
                                pulseProgress = pulseProgress,
                                stageIndex = 3,
                                pulseColor = scoreColor,
                                reduceAnimation = reduceAnimation,
                                rows = listOf(
                                    "PCM Format:" to pipelineState.dspPcmFormat,
                                    "Sample Rate:" to pipelineState.dspSampleRate,
                                    "Processing:" to pipelineState.dspProcessing,
                                    "Output API:" to pipelineState.outputApi,
                                    "Bit-exact to DAC:" to pipelineState.bitExactLabel
                                )
                            )
                        }

                        // 5. OUTPUT DEVICE
                        item {
                            PipelineTimelineSection(
                                icon = outputIcon,
                                header = stringResource(R.string.audio_pipeline_section_output_device),
                                headerColor = sectionHeaderColor,
                                labelColor = mutedLabel,
                                dividerColor = dividerColor,
                                showConnectorBelow = false,
                                pulseProgress = pulseProgress,
                                stageIndex = 4,
                                pulseColor = scoreColor,
                                reduceAnimation = reduceAnimation,
                                rows = listOf(
                                    "Device Name:" to pipelineState.outputDeviceName,
                                    "Route:" to pipelineState.outputRoute,
                                    "Transport:" to pipelineState.outputTransport,
                                    "Decoded PCM:" to pipelineState.decodedPcmSpec,
                                    "Active DAC output:" to pipelineState.activeDacOutputSpec
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Pinned bottom action buttons: Audio Settings | Done
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = {
                                if (onOpenAudioSettings != null) {
                                    onOpenAudioSettings()
                                } else {
                                    onRefreshDevices()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color.White.copy(alpha = 0.12f),
                                contentColor = Color.White
                            ),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("audio_pipeline_settings_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.audio_pipeline_settings_btn),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1
                            )
                        }
                        Button(
                            onClick = onDismiss,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = accentTint ?: MaterialTheme.colorScheme.primary,
                                contentColor = contrastingForeground(accentTint ?: MaterialTheme.colorScheme.primary)
                            ),
                            shape = RoundedCornerShape(999.dp),
                            contentPadding = PaddingValues(vertical = 10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("audio_pipeline_done_btn")
                        ) {
                            Text(
                                text = stringResource(R.string.action_done),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }

    if (showFidelityGuide) {
        AudioFidelityGuideDialog(
            onDismiss = { showFidelityGuide = false }
        )
    }
}

@Composable
private fun FidelityPillBadge(
    text: String,
    accentColor: Color,
    textColor: Color
) {
    Surface(
        color = accentColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.42f)),
        shape = RoundedCornerShape(999.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.SemiBold,
                fontSize = 10.sp
            ),
            color = textColor,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.5.dp)
        )
    }
}

@Composable
private fun PipelineTimelineSection(
    icon: ImageVector,
    header: String,
    headerColor: Color,
    labelColor: Color,
    dividerColor: Color,
    showConnectorBelow: Boolean,
    pulseProgress: Float,
    stageIndex: Int,
    pulseColor: Color,
    reduceAnimation: Boolean,
    rows: List<Pair<String, String>>
) {
    // Stagger running light cleanly across the 4 connector segments
    val stageCount = 4f
    val localPhase = ((pulseProgress * stageCount) - stageIndex).coerceIn(-0.4f, 1.4f)
    val nodeGlow = if (!reduceAnimation && localPhase in -0.25f..0.25f) {
        1f - kotlin.math.abs(localPhase) / 0.25f
    } else {
        0f
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
    ) {
        // Left timeline node + animated running-light vertical connector
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.width(28.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(25.dp)
                    .clip(CircleShape)
                    .background(
                        lerp(
                            Color.White.copy(alpha = 0.08f),
                            pulseColor.copy(alpha = 0.30f),
                            nodeGlow
                        )
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = header,
                    tint = lerp(
                        Color.White.copy(alpha = 0.78f),
                        pulseColor,
                        nodeGlow
                    ),
                    modifier = Modifier.size(13.5.dp)
                )
            }
            if (showConnectorBelow) {
                Canvas(
                    modifier = Modifier
                        .width(8.dp)
                        .weight(1f)
                        .padding(vertical = 3.dp)
                ) {
                    val centerX = size.width / 2f
                    val trackWidth = 1.6.dp.toPx()
                    drawLine(
                        color = Color.White.copy(alpha = 0.14f),
                        start = Offset(centerX, 0f),
                        end = Offset(centerX, size.height),
                        strokeWidth = trackWidth,
                        cap = StrokeCap.Round
                    )
                    if (!reduceAnimation && localPhase in -0.35f..1.35f && size.height > 4f) {
                        val headY = (localPhase * size.height).coerceIn(0f, size.height)
                        val beamHalf = (size.height * 0.28f).coerceIn(10.dp.toPx(), 34.dp.toPx())
                        val segStart = (headY - beamHalf).coerceAtLeast(0f)
                        val segEnd = (headY + beamHalf * 0.35f).coerceAtMost(size.height)
                        if (segEnd > segStart) {
                            drawLine(
                                brush = Brush.verticalGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        pulseColor.copy(alpha = 0.92f),
                                        Color.White.copy(alpha = 0.95f),
                                        Color.Transparent
                                    ),
                                    startY = segStart,
                                    endY = segEnd
                                ),
                                start = Offset(centerX, segStart),
                                end = Offset(centerX, segEnd),
                                strokeWidth = 2.6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                            drawCircle(
                                color = pulseColor.copy(alpha = 0.32f),
                                radius = 4.dp.toPx(),
                                center = Offset(centerX, headY)
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.95f),
                                radius = 1.6.dp.toPx(),
                                center = Offset(centerX, headY)
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.width(8.dp))

        // Right section header + key-value rows
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (showConnectorBelow) 11.dp else 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = header,
                style = MaterialTheme.typography.labelSmall.copy(
                    letterSpacing = 0.9.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.sp
                ),
                color = headerColor,
                modifier = Modifier.padding(top = 4.dp, bottom = 2.dp)
            )
            rows.forEach { (label, value) ->
                Text(
                    text = buildAnnotatedString {
                        withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Normal)) {
                            append(label)
                            append(" ")
                        }
                        withStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold)) {
                            append(value)
                        }
                    },
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp
                    )
                )
            }
            if (showConnectorBelow) {
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp)
                        .background(dividerColor)
                )
            }
        }
    }
}

private data class FidelityGuideItem(
    val tier: FidelityTier,
    val score: Int,
    val pills: List<String>,
    val titleRes: Int,
    val captionRes: Int,
    val note1Res: Int,
    val note2Res: Int
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AudioFidelityGuideDialog(
    onDismiss: () -> Unit
) {
    val items = remember {
        listOf(
            FidelityGuideItem(
                tier = FidelityTier.BIT_PERFECT,
                score = 100,
                pills = listOf("Direct USB", "Native DSD", "USB DoP", "Android 14+ USB", "Direct PCM", "AAudio Exclusive"),
                titleRes = R.string.fidelity_tier_bit_perfect_title,
                captionRes = R.string.fidelity_tier_bit_perfect_caption,
                note1Res = R.string.fidelity_tier_bit_perfect_note_1,
                note2Res = R.string.fidelity_tier_bit_perfect_note_2
            ),
            FidelityGuideItem(
                tier = FidelityTier.DIRECT_OUTPUT,
                score = 100,
                pills = listOf("Direct USB (Host-paced)", "Wired Hi-Res", "HDMI Hi-Res", "USB Audio"),
                titleRes = R.string.fidelity_tier_direct_title,
                captionRes = R.string.fidelity_tier_direct_caption,
                note1Res = R.string.fidelity_tier_direct_note_1,
                note2Res = R.string.fidelity_tier_direct_note_2
            ),
            FidelityGuideItem(
                tier = FidelityTier.ORIGINAL_QUALITY,
                score = 100,
                pills = listOf("Standard Output"),
                titleRes = R.string.fidelity_tier_original_title,
                captionRes = R.string.fidelity_tier_original_caption,
                note1Res = R.string.fidelity_tier_original_note_1,
                note2Res = R.string.fidelity_tier_original_note_2
            ),
            FidelityGuideItem(
                tier = FidelityTier.BLUETOOTH,
                score = 88,
                pills = listOf("Bluetooth"),
                titleRes = R.string.fidelity_tier_bt_title,
                captionRes = R.string.fidelity_tier_bt_caption,
                note1Res = R.string.fidelity_tier_bt_note_1,
                note2Res = R.string.fidelity_tier_bt_note_2
            ),
            FidelityGuideItem(
                tier = FidelityTier.MODIFIED,
                score = 92,
                pills = listOf("Modified", "Converted"),
                titleRes = R.string.fidelity_tier_modified_title,
                captionRes = R.string.fidelity_tier_modified_caption,
                note1Res = R.string.fidelity_tier_modified_note_1,
                note2Res = R.string.fidelity_tier_modified_note_2
            )
        )
    }

    BackHandler { onDismiss() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = Color(0xFF0D1117),
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .widthIn(max = 420.dp)
                .heightIn(max = 680.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .testTag("audio_fidelity_guide_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 18.dp)
            ) {
                Text(
                    text = stringResource(R.string.fidelity_guide_title),
                    style = MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        fontSize = 20.sp
                    ),
                    color = Color.White
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(R.string.fidelity_guide_subtitle),
                    style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.5.sp),
                    color = Color(0xFF8B949E)
                )

                Spacer(Modifier.height(14.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(items) { _, item ->
                        val style = fidelityStyleFor(item.tier)
                        Surface(
                            color = Color(0xFF151B23),
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Ring score gauge matching the reference photo
                                Box(
                                    modifier = Modifier.size(62.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Canvas(modifier = Modifier.fillMaxSize()) {
                                        val strokePx = 6.dp.toPx()
                                        val inset = strokePx / 2f
                                        val arcSize = Size(size.width - strokePx, size.height - strokePx)
                                        val arcTopLeft = Offset(inset, inset)
                                        drawArc(
                                            color = Color.White.copy(alpha = 0.14f),
                                            startAngle = -90f,
                                            sweepAngle = 360f,
                                            useCenter = false,
                                            topLeft = arcTopLeft,
                                            size = arcSize,
                                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                        )
                                        drawArc(
                                            color = style.ringColor,
                                            startAngle = -90f,
                                            sweepAngle = (item.score / 100f) * 360f,
                                            useCenter = false,
                                            topLeft = arcTopLeft,
                                            size = arcSize,
                                            style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                        )
                                    }
                                    Text(
                                        text = "${item.score}",
                                        style = MaterialTheme.typography.titleMedium.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 19.sp
                                        ),
                                        color = Color.White
                                    )
                                }

                                Spacer(Modifier.width(12.dp))

                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        item.pills.forEach { pill ->
                                            FidelityPillBadge(
                                                text = pill,
                                                accentColor = style.ringColor,
                                                textColor = style.pillTextColor
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(1.dp))
                                    Text(
                                        text = stringResource(item.titleRes),
                                        style = MaterialTheme.typography.titleSmall.copy(
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 14.5.sp
                                        ),
                                        color = Color.White
                                    )
                                    Text(
                                        text = stringResource(item.captionRes),
                                        style = MaterialTheme.typography.labelSmall.copy(
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        color = style.captionColor
                                    )
                                    Spacer(Modifier.height(1.dp))
                                    Text(
                                        text = "• ${stringResource(item.note1Res)}",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 10.5.sp,
                                            lineHeight = 14.sp
                                        ),
                                        color = Color(0xFFB3BCC8)
                                    )
                                    Text(
                                        text = "• ${stringResource(item.note2Res)}",
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = 10.5.sp,
                                            lineHeight = 14.sp
                                        ),
                                        color = Color(0xFFB3BCC8)
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))

                Text(
                    text = stringResource(R.string.fidelity_guide_footer),
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.5.sp),
                    color = Color(0xFF7D8590),
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )

                Spacer(Modifier.height(10.dp))

                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFE6E9EE),
                        contentColor = Color(0xFF15181C)
                    ),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("fidelity_guide_done_btn")
                ) {
                    Text(
                        text = stringResource(R.string.action_done),
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}


