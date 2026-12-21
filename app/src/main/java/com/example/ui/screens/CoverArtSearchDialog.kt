package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ImageSearch
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.data.model.Track
import com.example.data.repository.OnlineCoverArtResult
import com.example.ui.components.LiquidGlassCard
import com.example.ui.theme.AmbientPalette
import kotlinx.coroutines.launch

@Composable
fun CoverArtSearchDialog(
    track: Track,
    palette: AmbientPalette,
    onSearch: suspend (String) -> Result<List<OnlineCoverArtResult>>,
    onApplyCover: (OnlineCoverArtResult, (Boolean, String) -> Unit) -> Unit,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current

    val initialQuery = remember(track.id, track.title, track.artist) {
        val cleanArtist = track.artist
            .takeUnless { it.isBlank() || it.equals("Unknown Artist", ignoreCase = true) || it.equals("<unknown>", ignoreCase = true) }
            .orEmpty()
        listOf(track.title.trim(), cleanArtist.trim())
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    var query by remember(track.id) { mutableStateOf(initialQuery) }
    var isLoading by remember { mutableStateOf(false) }
    var isApplying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var results by remember { mutableStateOf<List<OnlineCoverArtResult>>(emptyList()) }
    var selected by remember { mutableStateOf<OnlineCoverArtResult?>(null) }
    var hasSearched by remember { mutableStateOf(false) }

    fun performSearch(searchText: String) {
        val trimmed = searchText.trim()
        if (trimmed.isBlank()) return
        keyboard?.hide()
        scope.launch {
            isLoading = true
            errorMessage = null
            hasSearched = true
            val res = onSearch(trimmed)
            isLoading = false
            res.onSuccess { list ->
                results = list
                if (selected != null && list.none { it.hdUrl == selected?.hdUrl }) {
                    selected = list.firstOrNull()
                } else if (selected == null) {
                    selected = list.firstOrNull()
                }
            }.onFailure { err ->
                results = emptyList()
                errorMessage = err.message?.takeIf { it.isNotBlank() }
                    ?: "Could not reach YouTube Music. Check your connection."
            }
        }
    }

    LaunchedEffect(track.id) {
        if (initialQuery.isNotBlank()) {
            performSearch(initialQuery)
        }
    }

    Dialog(
        onDismissRequest = { if (!isApplying) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        LiquidGlassCard(
            cornerRadius = 28.dp,
            accentTint = palette.dominant,
            isLightOverride = false,
            shadowElevation = 24.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .widthIn(max = 520.dp)
                .heightIn(min = 380.dp, max = 660.dp)
                .testTag("cover_art_search_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 16.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.vibrant.copy(alpha = 0.22f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ImageSearch,
                            contentDescription = null,
                            tint = palette.vibrant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Search cover art",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "YouTube Music online • ${track.title}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White.copy(alpha = 0.68f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(
                        onClick = { if (!isApplying) onDismiss() },
                        enabled = !isApplying,
                        modifier = Modifier.minimumInteractiveComponentSize()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = "Close cover art search",
                            tint = Color.White.copy(alpha = 0.82f)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Search input row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        placeholder = {
                            Text(
                                "Song title or artist…",
                                color = Color.White.copy(alpha = 0.48f)
                            )
                        },
                        singleLine = true,
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = Color.White.copy(alpha = 0.72f)
                            )
                        },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = { query = "" },
                                    modifier = Modifier.minimumInteractiveComponentSize()
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear search",
                                        tint = Color.White.copy(alpha = 0.64f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { performSearch(query) }),
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White,
                            focusedBorderColor = palette.vibrant.copy(alpha = 0.88f),
                            unfocusedBorderColor = Color.White.copy(alpha = 0.22f),
                            focusedContainerColor = Color.White.copy(alpha = 0.08f),
                            unfocusedContainerColor = Color.White.copy(alpha = 0.06f),
                            cursorColor = palette.vibrant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("cover_art_search_input")
                    )

                    Surface(
                        color = palette.vibrant,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(54.dp)
                            .clickable(enabled = !isLoading && query.isNotBlank()) { performSearch(query) }
                            .testTag("cover_art_search_button")
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = "Search YouTube Music",
                                tint = Color(0xFF0A0E16)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Results area
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .heightIn(min = 210.dp, max = 420.dp),
                    contentAlignment = Alignment.Center
                ) {
                    when {
                        isLoading -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = palette.vibrant,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(32.dp)
                                )
                                Text(
                                    text = "Searching YouTube Music…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.72f)
                                )
                            }
                        }
                        errorMessage != null -> {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.padding(horizontal = 20.dp)
                            ) {
                                Text(
                                    text = errorMessage ?: "Search failed",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFFFB4B4)
                                )
                                TextButton(onClick = { performSearch(query) }) {
                                    Text("Retry", color = palette.vibrant)
                                }
                            }
                        }
                        results.isEmpty() && hasSearched -> {
                            Text(
                                text = "No cover art found. Try a shorter title or artist name.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White.copy(alpha = 0.68f),
                                modifier = Modifier.padding(horizontal = 20.dp)
                            )
                        }
                        else -> {
                            LazyVerticalGrid(
                                columns = GridCells.Fixed(2),
                                contentPadding = PaddingValues(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                items(results, key = { it.id }) { item ->
                                    val isSelected = selected?.hdUrl == item.hdUrl
                                    CoverArtResultCard(
                                        item = item,
                                        selected = isSelected,
                                        accent = palette.vibrant,
                                        onClick = { if (!isApplying) selected = item }
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // Error hint when applying fails
                var applyError by remember { mutableStateOf<String?>(null) }
                AnimatedVisibility(visible = applyError != null, enter = fadeIn(), exit = fadeOut()) {
                    Text(
                        text = applyError.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFFFB4B4),
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }

                // Bottom action row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = { if (!isApplying) onDismiss() },
                        enabled = !isApplying
                    ) {
                        Text("Cancel", color = Color.White.copy(alpha = 0.78f))
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        onClick = {
                            val chosen = selected ?: return@Button
                            isApplying = true
                            applyError = null
                            onApplyCover(chosen) { ok, message ->
                                isApplying = false
                                if (ok) {
                                    onDismiss()
                                } else {
                                    applyError = message
                                }
                            }
                        },
                        enabled = selected != null && !isApplying && !isLoading,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.vibrant,
                            contentColor = Color(0xFF0A0E16),
                            disabledContainerColor = Color.White.copy(alpha = 0.14f),
                            disabledContentColor = Color.White.copy(alpha = 0.38f)
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("cover_art_apply_button")
                    ) {
                        if (isApplying) {
                            CircularProgressIndicator(
                                color = Color(0xFF0A0E16),
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Saving…", fontWeight = FontWeight.SemiBold)
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Set as Default", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverArtResultCard(
    item: OnlineCoverArtResult,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Color.White.copy(alpha = if (selected) 0.14f else 0.06f))
            .border(
                border = BorderStroke(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) accent else Color.White.copy(alpha = 0.14f)
                ),
                shape = shape
            )
            .clickable(onClick = onClick)
            .testTag("cover_art_option_${item.id}")
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    .background(Color(0xFF141821))
            ) {
                AsyncImage(
                    model = item.thumbnailUrl,
                    contentDescription = "${item.title} cover art",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                // Subtle bottom readability gradient
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(34.dp)
                        .align(Alignment.BottomCenter)
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.56f))
                            )
                        )
                )
                // HD badge
                Surface(
                    color = Color.Black.copy(alpha = 0.58f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = "HD",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
                if (selected) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(accent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Selected",
                            tint = Color(0xFF0A0E16),
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 7.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = item.artist,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.64f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
