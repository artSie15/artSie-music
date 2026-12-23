package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.model.SpeakerDesign
import com.example.data.model.Track
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LiquidGlassCard
import com.example.ui.theme.AmbientPalette

@Composable
fun SpeakerAppearanceDialog(
    currentDesign: SpeakerDesign,
    track: Track,
    palette: AmbientPalette,
    isPlaying: Boolean,
    reduceAnimation: Boolean,
    onSelectDesign: (SpeakerDesign) -> Unit,
    onDismiss: () -> Unit
) {
    val liveExcursion = rememberSpeakerBassExcursion(
        isPlaying = isPlaying,
        reduceAnimation = reduceAnimation
    )
    val previewPalette = remember(currentDesign, palette) {
        speakerPaletteFor(currentDesign, palette)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassCard(
            cornerRadius = 28.dp,
            accentTint = palette.dominant,
            isLightOverride = false,
            reduceAnimation = reduceAnimation,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 20.dp)
                .widthIn(max = 500.dp)
                .heightIn(max = 720.dp)
                .testTag("speaker_appearance_dialog")
        ) {
            CompositionLocalProvider(LocalContentColor provides Color.White) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.speaker_appearance_title),
                                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                                color = Color.White
                            )
                            Text(
                                text = stringResource(R.string.speaker_appearance_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.68f)
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("speaker_appearance_close")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = stringResource(R.string.cd_back),
                                tint = Color.White
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Live bass-reactive hero preview of currently selected speaker design
                    Box(
                        modifier = Modifier.size(168.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            drawSpeakerAssembly(
                                center = Offset(size.width * 0.5f, size.height * 0.5f),
                                outerRadius = size.minDimension * 0.48f,
                                palette = previewPalette,
                                excursion = liveExcursion.value,
                                showArc = false,
                                progressFraction = 0f,
                                grooveCount = 24,
                                boltCount = 8
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .graphicsLayer {
                                    val s = 1f + liveExcursion.value * 0.095f
                                    scaleX = s
                                    scaleY = s
                                }
                                .clip(CircleShape)
                                .background(previewPalette.dustCapCollar)
                        ) {
                            ArtworkImage(
                                artworkUri = track.artworkUri,
                                contentDescription = currentDesign.label,
                                fallbackIndex = track.title.hashCode(),
                                targetSizePx = 320,
                                usePlaceholder = false,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Text(
                        text = currentDesign.label,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White
                    )
                    Text(
                        text = currentDesign.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.65f)
                    )

                    Spacer(Modifier.height(16.dp))

                    // 2-column grid of all 6 speaker designs
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 320.dp)
                    ) {
                        items(SpeakerDesign.entries, key = { it.name }) { design ->
                            val isSelected = design == currentDesign
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = if (isSelected) {
                                    Color(0xFF38B6FF).copy(alpha = 0.18f)
                                } else {
                                    Color.White.copy(alpha = 0.06f)
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) {
                                        Color(0xFF38B6FF)
                                    } else {
                                        Color.White.copy(alpha = 0.14f)
                                    }
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .aspectRatio(1.48f)
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable { onSelectDesign(design) }
                                    .testTag("speaker_design_card_${design.name.lowercase()}")
                            ) {
                                Box(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                                    Column(
                                        modifier = Modifier.align(Alignment.CenterStart),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        MiniSpeakerDesignIcon(
                                            design = design,
                                            ambientPalette = palette,
                                            artworkUri = track.artworkUri,
                                            fallbackSeed = track.title.hashCode(),
                                            size = 44.dp,
                                            excursion = if (isSelected) liveExcursion.value * 0.7f else 0f
                                        )
                                        Text(
                                            text = design.label,
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = Color.White,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (isSelected) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.TopEnd)
                                                .size(20.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xFF38B6FF)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Check,
                                                contentDescription = design.label,
                                                tint = Color.White,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
