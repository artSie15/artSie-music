package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.Track
import com.example.data.model.VinylFinish
import com.example.ui.components.ArtworkImage
import com.example.ui.theme.AmbientPalette

@Composable
fun VinylAppearanceDialog(
    currentFinish: VinylFinish,
    track: Track,
    palette: AmbientPalette,
    isPlaying: Boolean,
    reduceAnimation: Boolean,
    onSelectFinish: (VinylFinish) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedFinish by remember(currentFinish) { mutableStateOf(currentFinish) }
    var previewRotationDeg by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(isPlaying, reduceAnimation) {
        if (!isPlaying || reduceAnimation) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                if (lastNs != 0L) {
                    val dt = (ns - lastNs) / 1_000_000_000f
                    previewRotationDeg = (previewRotationDeg + dt * 28f) % 360f
                }
                lastNs = ns
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            color = Color(0xFF000000),
            modifier = Modifier
                .fillMaxSize()
                .testTag("vinyl_appearance_dialog")
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp)
            ) {
                val isCompactHeight = maxHeight < 640.dp
                val previewHeight = if (isCompactHeight) 196.dp else 258.dp
                val previewDiscSize = if (isCompactHeight) 168.dp else 218.dp
                val finishes = remember { VinylFinish.entries }

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(top = 6.dp, bottom = 22.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    // Header row: "Vinyl appearance" + Done / Close control
                    item(span = { GridItemSpan(3) }) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 2.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Vinyl appearance",
                                style = MaterialTheme.typography.headlineMedium.copy(
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.4).sp
                                ),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Button(
                                    onClick = onDismiss,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = Color(0xFF101114)
                                    ),
                                    shape = RoundedCornerShape(999.dp),
                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("vinyl_appearance_done")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.size(4.dp))
                                    Text("Done", style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold))
                                }
                            }
                        }
                    }

                    // Hero full-vinyl + tonearm live preview card
                    item(span = { GridItemSpan(3) }) {
                        Surface(
                            shape = RoundedCornerShape(24.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)),
                            color = Color(0xFF1A1A1D),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(previewHeight)
                                .padding(bottom = 6.dp)
                                .testTag("vinyl_appearance_preview_card")
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            colors = listOf(
                                                palette.dominant.copy(alpha = 0.56f),
                                                Color(0xFF2B2727),
                                                Color(0xFF17171A)
                                            )
                                        )
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                // Unclipped full-card vinyl drop shadow behind the centered preview record
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val center = Offset(size.width / 2f, size.height / 2f)
                                    val radius = previewDiscSize.toPx() * 0.485f
                                    val shadowCenter = center + Offset(4.dp.toPx(), 10.dp.toPx())
                                    val shadowRadius = radius * 1.14f
                                    drawCircle(
                                        brush = Brush.radialGradient(
                                            0.62f to Color.Black.copy(alpha = 0.68f),
                                            0.84f to Color.Black.copy(alpha = 0.30f),
                                            1.0f to Color.Transparent,
                                            center = shadowCenter,
                                            radius = shadowRadius
                                        ),
                                        radius = shadowRadius,
                                        center = shadowCenter
                                    )
                                }

                                // Centered vinyl record preview
                                Box(
                                    modifier = Modifier.size(previewDiscSize),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selectedFinish == VinylFinish.PICTURE_DISC) {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val center = Offset(size.width / 2f, size.height / 2f)
                                            val radius = size.minDimension * 0.485f
                                            drawCircle(color = Color(0xFF0E0F12), radius = radius * 0.992f, center = center)
                                        }

                                        Box(
                                            modifier = Modifier
                                                .graphicsLayer { rotationZ = previewRotationDeg },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            ArtworkImage(
                                                artworkUri = track.artworkUri,
                                                contentDescription = "${track.title} picture disc preview",
                                                fallbackIndex = track.title.hashCode(),
                                                usePlaceholder = false,
                                                modifier = Modifier
                                                    .size(previewDiscSize * 0.97f)
                                                    .clip(CircleShape)
                                            )
                                        }

                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val center = Offset(size.width / 2f, size.height / 2f)
                                            val radius = size.minDimension * 0.485f
                                            drawVinylSurface(
                                                center = center,
                                                radius = radius,
                                                finish = VinylFinish.PICTURE_DISC,
                                                rotationDeg = previewRotationDeg,
                                                grooveCount = 26
                                            )
                                        }
                                    } else {
                                        Canvas(modifier = Modifier.fillMaxSize()) {
                                            val center = Offset(size.width / 2f, size.height / 2f)
                                            val radius = size.minDimension * 0.485f
                                            drawVinylSurface(
                                                center = center,
                                                radius = radius,
                                                finish = selectedFinish,
                                                rotationDeg = previewRotationDeg,
                                                grooveStartRatio = 0.44f,
                                                labelCollarRatio = 0.43f,
                                                grooveCount = 28
                                            )
                                        }

                                        ArtworkImage(
                                            artworkUri = track.artworkUri,
                                            contentDescription = "${track.title} center label preview",
                                            fallbackIndex = track.title.hashCode(),
                                            usePlaceholder = false,
                                            modifier = Modifier
                                                .size(previewDiscSize * 0.405f)
                                                .clip(CircleShape)
                                        )
                                    }
                                }

                                // Precision preview gimbal mount & aluminum tonearm cueing onto right edge
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val w = size.width
                                    val h = size.height
                                    val discPx = previewDiscSize.toPx()
                                    val vinylRightEdgeX = w * 0.5f + discPx * 0.485f
                                    val pivot = Offset(
                                        x = (vinylRightEdgeX + 20.dp.toPx()).coerceAtMost(w * 0.84f),
                                        y = h * 0.25f
                                    )
                                    val elbow = Offset(pivot.x - 16.dp.toPx(), h * 0.47f)
                                    val headshellStart = Offset(pivot.x - 36.dp.toPx(), h * 0.61f)
                                    val stylus = Offset(headshellStart.x - 10.dp.toPx(), headshellStart.y + 13.dp.toPx())

                                    // Mounting plinth
                                    val plinthW = 19.dp.toPx()
                                    val plinthH = 34.dp.toPx()
                                    drawRoundRect(
                                        color = Color(0xFF141519),
                                        topLeft = Offset(pivot.x - plinthW * 0.5f, pivot.y - plinthH * 0.34f),
                                        size = Size(plinthW, plinthH),
                                        cornerRadius = CornerRadius(plinthW / 2f, plinthW / 2f)
                                    )
                                    drawCircle(color = Color(0xFFD6DBE4), radius = 7.dp.toPx(), center = pivot)
                                    drawCircle(color = Color(0xFF202229), radius = 3.8.dp.toPx(), center = pivot)

                                    // Rear counterweight
                                    drawLine(
                                        color = Color(0xFFE5E9F0),
                                        start = pivot + Offset(2.dp.toPx(), -6.dp.toPx()),
                                        end = pivot + Offset(5.dp.toPx(), -14.dp.toPx()),
                                        strokeWidth = 6.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )

                                    // Shadow & aluminum arm
                                    val armPath = Path().apply {
                                        moveTo(pivot.x, pivot.y)
                                        quadraticTo(elbow.x + 2.dp.toPx(), elbow.y, headshellStart.x, headshellStart.y)
                                    }
                                    drawPath(
                                        path = armPath,
                                        color = Color.Black.copy(alpha = 0.35f),
                                        style = Stroke(width = 4.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )
                                    drawPath(
                                        path = armPath,
                                        brush = Brush.linearGradient(
                                            colors = listOf(Color(0xFFA2A8B5), Color(0xFFF3F6FB), Color(0xFFB5BCC9)),
                                            start = pivot,
                                            end = headshellStart
                                        ),
                                        style = Stroke(width = 2.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                                    )

                                    // Headshell & cartridge
                                    drawLine(
                                        color = Color(0xFF14161A),
                                        start = headshellStart,
                                        end = stylus,
                                        strokeWidth = 6.4.dp.toPx(),
                                        cap = StrokeCap.Round
                                    )
                                    drawCircle(color = Color.White, radius = 1.6.dp.toPx(), center = stylus)
                                }
                            }
                        }
                    }

                    // 3-column grid of vinyl finish presets
                    items(finishes, key = { it.name }) { finish ->
                        val isSelected = selectedFinish == finish
                        VinylAppearanceOptionCard(
                            finish = finish,
                            track = track,
                            selected = isSelected,
                            onClick = {
                                selectedFinish = finish
                                onSelectFinish(finish)
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VinylAppearanceOptionCard(
    finish: VinylFinish,
    track: Track,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        color = Color(0xFF121316),
        shape = RoundedCornerShape(18.dp),
        border = if (selected) {
            BorderStroke(2.2.dp, Color.White)
        } else {
            BorderStroke(1.dp, Color.White.copy(alpha = 0.06f))
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .minimumInteractiveComponentSize()
            .testTag("vinyl_appearance_option_${finish.name.lowercase()}")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier.size(72.dp),
                contentAlignment = Alignment.Center
            ) {
                if (finish == VinylFinish.PICTURE_DISC) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = size.minDimension * 0.485f
                        drawCircle(color = Color(0xFF0E0F12), radius = radius * 0.992f, center = center)
                    }
                    ArtworkImage(
                        artworkUri = track.artworkUri,
                        contentDescription = "${finish.label} thumbnail",
                        fallbackIndex = track.title.hashCode(),
                        usePlaceholder = false,
                        modifier = Modifier
                            .size(72.dp * 0.97f)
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
                            grooveCount = 14
                        )
                    }
                } else {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val center = Offset(size.width / 2f, size.height / 2f)
                        val radius = size.minDimension * 0.485f
                        drawVinylSurface(
                            center = center,
                            radius = radius,
                            finish = finish,
                            rotationDeg = 0f,
                            grooveStartRatio = 0.43f,
                            labelCollarRatio = 0.42f,
                            grooveCount = 15
                        )
                        // Muted dusty-mauve center label matching reference finish tiles
                        drawCircle(
                            color = Color(0xFF9F8892),
                            radius = radius * 0.405f,
                            center = center
                        )
                    }
                }
            }

            Text(
                text = finish.label,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontSize = 13.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
        }
    }
}
