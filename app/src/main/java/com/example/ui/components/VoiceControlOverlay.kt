package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private data class VoiceFabBounds(
    val containerWidthPx: Float,
    val minX: Float,
    val maxX: Float,
    val minY: Float,
    val maxY: Float,
    val buttonSizePx: Float,
    val restingX: Float,
    val restingY: Float
)

@Composable
fun FloatingVoiceButton(
    visible: Boolean,
    hasMiniPlayer: Boolean,
    isNowPlayingExpanded: Boolean,
    reduceAnimation: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val layoutDirection = LocalLayoutDirection.current
        val safeInsets = WindowInsets.safeDrawing

        val containerW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val containerH = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val buttonSizeDp = 56.dp
        val buttonSizePx = with(density) { buttonSizeDp.toPx() }
        val edgeMarginPx = with(density) { 16.dp.toPx() }

        val leftSafe = safeInsets.getLeft(density, layoutDirection).toFloat()
        val rightSafe = safeInsets.getRight(density, layoutDirection).toFloat()
        val topSafe = safeInsets.getTop(density).toFloat()
        val bottomSafe = safeInsets.getBottom(density).toFloat()

        val minX = leftSafe + edgeMarginPx
        val maxX = (containerW - rightSafe - edgeMarginPx - buttonSizePx).coerceAtLeast(minX)
        val minY = topSafe + with(density) { 12.dp.toPx() }
        val maxY = (containerH - bottomSafe - with(density) { 16.dp.toPx() } - buttonSizePx)
            .coerceAtLeast(minY)

        val isWideScreen = maxWidth >= 600.dp
        val defaultY = when {
            isNowPlayingExpanded -> topSafe + with(density) { 74.dp.toPx() }
            isWideScreen -> containerH - bottomSafe - with(density) { 28.dp.toPx() } - buttonSizePx
            hasMiniPlayer -> containerH - bottomSafe - with(density) { 172.dp.toPx() } - buttonSizePx
            else -> containerH - bottomSafe - with(density) { 96.dp.toPx() } - buttonSizePx
        }.coerceIn(minY, maxY)

        var hasCustomPosition by rememberSaveable { mutableStateOf(false) }
        var snappedToStart by rememberSaveable { mutableStateOf(false) }
        var customYFraction by rememberSaveable { mutableFloatStateOf(0.5f) }

        val restingX = if (hasCustomPosition && snappedToStart) minX else maxX
        val restingY = if (hasCustomPosition) {
            (minY + (maxY - minY) * customYFraction).coerceIn(minY, maxY)
        } else {
            defaultY
        }

        var isDragging by remember { mutableStateOf(false) }
        var dragX by remember { mutableFloatStateOf(restingX) }
        var dragY by remember { mutableFloatStateOf(restingY) }

        val targetX = if (isDragging) dragX else restingX
        val targetY = if (isDragging) dragY else restingY

        val positionSpec = remember(isDragging, reduceAnimation) {
            if (isDragging || reduceAnimation) {
                snap()
            } else {
                spring<Float>(dampingRatio = 0.78f, stiffness = 420f)
            }
        }
        val animX by animateFloatAsState(targetValue = targetX, animationSpec = positionSpec, label = "voice_fab_x")
        val animY by animateFloatAsState(targetValue = targetY, animationSpec = positionSpec, label = "voice_fab_y")

        val latestBounds by rememberUpdatedState(
            VoiceFabBounds(
                containerWidthPx = containerW,
                minX = minX,
                maxX = maxX,
                minY = minY,
                maxY = maxY,
                buttonSizePx = buttonSizePx,
                restingX = restingX,
                restingY = restingY
            )
        )
        val latestOnClick by rememberUpdatedState(onClick)

        val accent = MaterialTheme.colorScheme.primary
        val containerFill = if (isNowPlayingExpanded) {
            MaterialTheme.colorScheme.scrim.copy(alpha = 0.62f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.90f)
        }

        Box(
            modifier = Modifier
                .offset { IntOffset(animX.roundToInt(), animY.roundToInt()) }
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = if (reduceAnimation) fadeIn(tween(0)) else fadeIn(tween(180)) + scaleIn(initialScale = 0.8f),
                exit = if (reduceAnimation) fadeOut(tween(0)) else fadeOut(tween(140)) + scaleOut(targetScale = 0.8f)
            ) {
                Surface(
                    shape = CircleShape,
                    color = containerFill,
                    tonalElevation = 0.dp,
                    shadowElevation = 8.dp,
                    border = BorderStroke(1.25.dp, accent.copy(alpha = 0.76f)),
                    modifier = Modifier
                        .size(buttonSizeDp)
                        .drawBehind {
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colors = listOf(
                                        accent.copy(alpha = 0.24f),
                                        Color.Transparent
                                    ),
                                    radius = size.maxDimension * 0.72f
                                ),
                                radius = size.maxDimension * 0.72f
                            )
                        }
                        .pointerInput(Unit) {
                            detectDragGestures(
                                onDragStart = {
                                    val b = latestBounds
                                    dragX = b.restingX
                                    dragY = b.restingY
                                    isDragging = true
                                },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    val b = latestBounds
                                    dragX = (dragX + dragAmount.x).coerceIn(b.minX, b.maxX)
                                    dragY = (dragY + dragAmount.y).coerceIn(b.minY, b.maxY)
                                },
                                onDragEnd = {
                                    val b = latestBounds
                                    val centerX = dragX + b.buttonSizePx * 0.5f
                                    snappedToStart = centerX < b.containerWidthPx * 0.5f
                                    val spanY = (b.maxY - b.minY).coerceAtLeast(1f)
                                    customYFraction = ((dragY - b.minY) / spanY).coerceIn(0f, 1f)
                                    hasCustomPosition = true
                                    isDragging = false
                                },
                                onDragCancel = {
                                    isDragging = false
                                }
                            )
                        }
                        .clickable(
                            role = Role.Button,
                            onClick = { latestOnClick() }
                        )
                        .testTag("floating_voice_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Mic,
                            contentDescription = stringResource(R.string.cd_voice_command),
                            tint = accent,
                            modifier = Modifier.size(25.dp)
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun VoiceCommandOverlay(
    state: VoiceSessionState,
    reduceAnimation: Boolean,
    onDismiss: () -> Unit,
    onPrimaryOrbClick: () -> Unit,
    onExampleCommandClick: (String) -> Unit,
    onSearchFallbackClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val isVisible = state !is VoiceSessionState.Hidden
    BackHandler(enabled = isVisible, onBack = onDismiss)

    var lastActiveState by remember { mutableStateOf<VoiceSessionState>(VoiceSessionState.Listening()) }
    if (isVisible) {
        lastActiveState = state
    }

    AnimatedVisibility(
        visible = isVisible,
        enter = if (reduceAnimation) {
            fadeIn(tween(0))
        } else {
            fadeIn(tween(220)) + slideInVertically(tween(240)) { it / 18 }
        },
        exit = if (reduceAnimation) {
            fadeOut(tween(0))
        } else {
            fadeOut(tween(180)) + slideOutVertically(tween(180)) { it / 20 }
        },
        modifier = modifier.fillMaxSize()
    ) {
        val displayState = if (isVisible) state else lastActiveState
        val primaryAccent = lerp(MaterialTheme.colorScheme.primary, Color.White, 0.14f)
        val secondaryAccent = lerp(MaterialTheme.colorScheme.secondary, Color.White, 0.16f)
        val errorAccent = lerp(MaterialTheme.colorScheme.error, Color.White, 0.18f)

        val activeAccent = when (displayState) {
            is VoiceSessionState.Listening,
            is VoiceSessionState.Processing -> primaryAccent
            is VoiceSessionState.Result -> if (displayState.success) secondaryAccent else errorAccent
            is VoiceSessionState.Unavailable -> errorAccent
            VoiceSessionState.Hidden -> primaryAccent
        }

        val statusLabel = when (displayState) {
            is VoiceSessionState.Listening -> stringResource(R.string.voice_status_listening)
            is VoiceSessionState.Processing -> stringResource(R.string.voice_status_searching)
            is VoiceSessionState.Result -> when {
                displayState.isSpeaking -> stringResource(R.string.voice_status_speaking)
                displayState.success -> stringResource(R.string.voice_status_done)
                else -> stringResource(R.string.voice_status_retry)
            }
            is VoiceSessionState.Unavailable -> stringResource(R.string.voice_status_unavailable)
            VoiceSessionState.Hidden -> ""
        }

        val headlineText = when (displayState) {
            is VoiceSessionState.Listening -> displayState.partialText.ifBlank {
                stringResource(R.string.voice_prompt_listening)
            }
            is VoiceSessionState.Processing -> displayState.transcript
            is VoiceSessionState.Result -> displayState.message
            is VoiceSessionState.Unavailable -> displayState.reason
            VoiceSessionState.Hidden -> ""
        }

        val subtitleText = when (displayState) {
            is VoiceSessionState.Listening -> if (displayState.partialText.isBlank()) {
                stringResource(R.string.voice_hint_examples)
            } else {
                ""
            }
            is VoiceSessionState.Processing -> ""
            is VoiceSessionState.Result -> if (displayState.transcript.isNotBlank()) {
                "“${displayState.transcript}”"
            } else {
                ""
            }
            is VoiceSessionState.Unavailable -> ""
            VoiceSessionState.Hidden -> ""
        }

        val orbHint = when (displayState) {
            is VoiceSessionState.Listening -> stringResource(R.string.voice_hint_tap_to_finish)
            is VoiceSessionState.Result -> if (!displayState.success) {
                stringResource(R.string.voice_hint_tap_to_retry)
            } else {
                ""
            }
            is VoiceSessionState.Unavailable -> stringResource(R.string.voice_hint_tap_to_retry)
            is VoiceSessionState.Processing,
            VoiceSessionState.Hidden -> ""
        }

        val showChips = displayState is VoiceSessionState.Listening ||
            displayState is VoiceSessionState.Unavailable ||
            (displayState is VoiceSessionState.Result && !displayState.success)

        val exampleChips = listOf(
            stringResource(R.string.voice_chip_next),
            stringResource(R.string.voice_chip_volume_half),
            stringResource(R.string.voice_chip_shuffle_on),
            stringResource(R.string.voice_chip_sleep_timer)
        )

        val backdropInteraction = remember { MutableInteractionSource() }
        val cardInteraction = remember { MutableInteractionSource() }

        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.78f))
                    .clickable(
                        interactionSource = backdropInteraction,
                        indication = null,
                        onClick = onDismiss
                    )
                    .testTag("voice_command_overlay"),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(activeAccent.copy(alpha = 0.22f), Color.Transparent),
                            center = Offset(size.width * 0.5f, size.height * 0.58f),
                            radius = size.maxDimension * 0.52f
                        ),
                        center = Offset(size.width * 0.5f, size.height * 0.58f),
                        radius = size.maxDimension * 0.52f
                    )
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(secondaryAccent.copy(alpha = 0.10f), Color.Transparent),
                            center = Offset(size.width * 0.2f, size.height * 0.18f),
                            radius = size.maxDimension * 0.4f
                        ),
                        center = Offset(size.width * 0.2f, size.height * 0.18f),
                        radius = size.maxDimension * 0.4f
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 520.dp)
                        .windowInsetsPadding(WindowInsets.safeDrawing)
                        .padding(horizontal = 24.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .border(1.dp, activeAccent.copy(alpha = 0.55f), RoundedCornerShape(999.dp))
                                .background(activeAccent.copy(alpha = 0.12f), RoundedCornerShape(999.dp))
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .background(activeAccent, CircleShape)
                            )
                            Text(
                                text = statusLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White
                            )
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("voice_overlay_close_button")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_voice_close),
                                tint = Color.White,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = cardInteraction,
                                indication = null,
                                onClick = {}
                            ),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        AnimatedContent(
                            targetState = headlineText,
                            transitionSpec = {
                                if (reduceAnimation) {
                                    fadeIn(tween(0)) togetherWith fadeOut(tween(0))
                                } else {
                                    fadeIn(tween(140)) togetherWith fadeOut(tween(100))
                                }
                            },
                            label = "voice_headline"
                        ) { text ->
                            Text(
                                text = text,
                                style = MaterialTheme.typography.headlineMedium,
                                color = if (displayState is VoiceSessionState.Listening && displayState.partialText.isBlank()) {
                                    Color.White.copy(alpha = 0.72f)
                                } else {
                                    Color.White
                                },
                                textAlign = TextAlign.Center,
                                maxLines = 4,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("voice_overlay_transcript")
                            )
                        }

                        if (subtitleText.isNotBlank()) {
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.72f),
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        val fallbackQuery = (displayState as? VoiceSessionState.Result)
                            ?.takeIf { !it.success }
                            ?.fallbackSearchQuery
                            ?.takeIf { it.isNotBlank() }

                        if (fallbackQuery != null) {
                            Spacer(Modifier.height(20.dp))
                            OutlinedButton(
                                onClick = { onSearchFallbackClick(fallbackQuery) },
                                border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.8f)),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("voice_overlay_search_fallback_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Search,
                                    contentDescription = null,
                                    tint = primaryAccent,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.voice_search_instead, fallbackQuery),
                                    color = Color.White,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    VoiceReactiveOrb(
                        state = displayState,
                        accent = activeAccent,
                        secondaryAccent = secondaryAccent,
                        reduceAnimation = reduceAnimation,
                        onClick = onPrimaryOrbClick
                    )

                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = orbHint,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.65f),
                        textAlign = TextAlign.Center,
                        modifier = Modifier.heightIn(min = 16.dp)
                    )

                    Spacer(Modifier.height(20.dp))
                    if (showChips) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            exampleChips.forEachIndexed { index, phrase ->
                                AssistChip(
                                    onClick = { onExampleCommandClick(phrase) },
                                    label = {
                                        Text(
                                            text = phrase,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = Color.White
                                        )
                                    },
                                    colors = AssistChipDefaults.assistChipColors(
                                        containerColor = Color.White.copy(alpha = 0.08f),
                                        labelColor = Color.White
                                    ),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.24f)),
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("voice_chip_$index")
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

@Composable
private fun VoiceReactiveOrb(
    state: VoiceSessionState,
    accent: Color,
    secondaryAccent: Color,
    reduceAnimation: Boolean,
    onClick: () -> Unit
) {
    val targetRms = when (state) {
        is VoiceSessionState.Listening -> state.rmsLevel.coerceIn(0f, 1f)
        is VoiceSessionState.Result -> if (state.isSpeaking) 0.42f else 0f
        else -> 0f
    }
    val smoothRms by animateFloatAsState(
        targetValue = targetRms,
        animationSpec = if (reduceAnimation) snap() else tween(durationMillis = 90),
        label = "voice_rms"
    )

    val phase = if (reduceAnimation || (state !is VoiceSessionState.Listening && (state as? VoiceSessionState.Result)?.isSpeaking != true)) {
        0f
    } else {
        val transition = rememberInfiniteTransition(label = "voice_orb_pulse")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "voice_orb_phase"
        ).value
    }

    val isListeningOrSpeaking = state is VoiceSessionState.Listening ||
        (state is VoiceSessionState.Result && state.isSpeaking)

    Box(
        modifier = Modifier.size(204.dp),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width * 0.5f, size.height * 0.5f)
            val baseRadius = size.minDimension * 0.21f
            val maxRadius = size.minDimension * 0.48f

            if (isListeningOrSpeaking) {
                if (reduceAnimation) {
                    drawCircle(
                        color = accent.copy(alpha = 0.28f),
                        radius = baseRadius + (maxRadius - baseRadius) * 0.35f,
                        center = center,
                        style = Stroke(width = 2.dp.toPx())
                    )
                } else {
                    for (ring in 0..1) {
                        val p = (phase + ring * 0.5f) % 1f
                        val radius = baseRadius + (maxRadius - baseRadius) * (0.2f + p * 0.8f) + smoothRms * 10.dp.toPx()
                        val alpha = (1f - p) * (0.28f + smoothRms * 0.38f)
                        drawCircle(
                            color = accent.copy(alpha = alpha.coerceIn(0f, 0.7f)),
                            radius = radius.coerceAtMost(maxRadius),
                            center = center,
                            style = Stroke(width = (2.dp.toPx() + smoothRms * 1.5.dp.toPx()))
                        )
                    }
                }

                // Side equalizer bars flanking the central orb
                val barCount = 5
                val barWidth = 3.dp.toPx()
                val barGap = 6.dp.toPx()
                val maxBarHalf = 20.dp.toPx() + smoothRms * 16.dp.toPx()
                for (side in listOf(-1f, 1f)) {
                    for (i in 0 until barCount) {
                        val wave = if (reduceAnimation) {
                            0.35f + (1f - abs(i - 2) / 3f) * 0.35f
                        } else {
                            val angle = (phase * 2f * PI + i * 0.85f).toFloat()
                            0.25f + (0.5f + 0.5f * sin(angle)) * (0.35f + smoothRms * 0.65f)
                        }
                        val weight = 1f - (i / (barCount.toFloat() + 1.2f))
                        val halfH = (5.dp.toPx() + maxBarHalf * wave * weight)
                        val x = center.x + side * (baseRadius + 14.dp.toPx() + i * (barWidth + barGap))
                        val barColor = lerp(accent, secondaryAccent, i / barCount.toFloat())
                        drawRoundRect(
                            color = barColor.copy(alpha = 0.78f * weight + 0.15f),
                            topLeft = Offset(x - barWidth * 0.5f, center.y - halfH),
                            size = Size(barWidth, halfH * 2f),
                            cornerRadius = CornerRadius(barWidth, barWidth)
                        )
                    }
                }
            } else {
                drawCircle(
                    color = accent.copy(alpha = 0.24f),
                    radius = baseRadius + 12.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }
        }

        val orbFill = when (state) {
            is VoiceSessionState.Listening -> accent
            is VoiceSessionState.Processing -> Color.White.copy(alpha = 0.14f)
            is VoiceSessionState.Result -> if (state.success) accent else accent.copy(alpha = 0.22f)
            is VoiceSessionState.Unavailable -> accent.copy(alpha = 0.22f)
            VoiceSessionState.Hidden -> accent
        }
        val orbContent = when (state) {
            is VoiceSessionState.Listening -> com.example.ui.theme.contrastingForeground(orbFill)
            is VoiceSessionState.Result -> if (state.success) com.example.ui.theme.contrastingForeground(orbFill) else Color.White
            else -> Color.White
        }
        val orbDescription = when (state) {
            is VoiceSessionState.Listening -> stringResource(R.string.cd_voice_stop)
            is VoiceSessionState.Processing -> stringResource(R.string.cd_voice_processing)
            else -> stringResource(R.string.cd_voice_retry)
        }

        Surface(
            onClick = onClick,
            enabled = state !is VoiceSessionState.Processing,
            shape = CircleShape,
            color = orbFill,
            border = BorderStroke(1.5.dp, accent.copy(alpha = 0.9f)),
            shadowElevation = 10.dp,
            modifier = Modifier
                .size(76.dp)
                .testTag("voice_overlay_mic_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                when (state) {
                    is VoiceSessionState.Listening -> Icon(
                        imageVector = if (state.partialText.isBlank()) Icons.Filled.Mic else Icons.Filled.GraphicEq,
                        contentDescription = orbDescription,
                        tint = orbContent,
                        modifier = Modifier.size(32.dp)
                    )
                    is VoiceSessionState.Processing -> CircularProgressIndicator(
                        color = accent,
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(30.dp)
                    )
                    is VoiceSessionState.Result -> Icon(
                        imageVector = when {
                            state.success && state.isSpeaking -> Icons.AutoMirrored.Filled.VolumeUp
                            state.success -> Icons.Filled.Check
                            else -> Icons.Filled.Refresh
                        },
                        contentDescription = orbDescription,
                        tint = orbContent,
                        modifier = Modifier.size(32.dp)
                    )
                    is VoiceSessionState.Unavailable -> Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = orbDescription,
                        tint = orbContent,
                        modifier = Modifier.size(30.dp)
                    )
                    VoiceSessionState.Hidden -> Unit
                }
            }
        }
    }
}
