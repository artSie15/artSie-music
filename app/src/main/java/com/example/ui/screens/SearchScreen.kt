package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.HomeShelfItem
import com.example.data.model.Track
import com.example.ui.components.TrackRowItem
import com.example.ui.components.trackFocusedInputBounds
import com.example.ui.viewmodel.SearchSource
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    query: String,
    searchSource: SearchSource,
    enabledAddonCount: Int,
    localMatches: List<Track>,
    streamingResults: List<Track>,
    onlinePlaylists: List<HomeShelfItem> = emptyList(),
    streamingSourceNote: String,
    isSearchingStream: Boolean,
    currentTrackId: String?,
    onQueryChange: (String) -> Unit,
    onSearchSourceChange: (SearchSource) -> Unit,
    onSearchStreaming: () -> Unit,
    onOpenPlaylist: (HomeShelfItem) -> Unit = {},
    onImportPlaylistUrl: (String) -> Unit,
    onPlayTrack: (Track, List<Track>, String) -> Unit,
    onShuffleTracks: (List<Track>) -> Unit,
    onToggleLike: (Track) -> Unit,
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onHideTrack: (Track) -> Unit,
    onPrewarmVisibleTracks: (List<Track>) -> Unit = {},
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var importUrl by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val keyboardController = LocalSoftwareKeyboardController.current

    LaunchedEffect(streamingResults, listState, searchSource) {
        if (searchSource == SearchSource.LIBRARY || streamingResults.isEmpty()) return@LaunchedEffect
        val byId = streamingResults.associateBy { "stream_${it.id}" }
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                byId[info.key]
            }
        }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (visible.isNotEmpty()) {
                    onPrewarmVisibleTracks(visible)
                }
            }
    }

    LazyColumn(
        state = listState,
        modifier = modifier
            .fillMaxSize()
            .testTag("search_screen"),
        contentPadding = PaddingValues(16.dp, 10.dp, 16.dp, 140.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "search_bar_header") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (onBack != null) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("search_back_btn")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back),
                            tint = MaterialTheme.colorScheme.onBackground
                        )
                    }
                }
                Text(
                    text = "Search & Import",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(Modifier.height(10.dp))

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color.Transparent,
                contentColor = MaterialTheme.colorScheme.onSurface,
                tonalElevation = 0.dp,
                border = BorderStroke(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.38f)
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = onQueryChange,
                        placeholder = {
                            Text(
                                text = when (searchSource) {
                                    SearchSource.ONLINE -> "Search Online Music..."
                                    SearchSource.LIBRARY -> "Filter title, artist, album, or filename..."
                                    SearchSource.ADDON -> "Search configured add-on servers..."
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Filled.Search,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        },
                        trailingIcon = {
                            if (query.isNotEmpty()) {
                                IconButton(
                                    onClick = { onQueryChange("") },
                                    modifier = Modifier.testTag("search_clear_btn")
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Clear search"
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                keyboardController?.hide()
                                if (searchSource != SearchSource.LIBRARY && query.isNotBlank()) {
                                    onSearchStreaming()
                                }
                            }
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .trackFocusedInputBounds()
                            .testTag("search_query_input")
                    )

                    SingleChoiceSegmentedButtonRow(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("search_source_switcher")
                    ) {
                        SearchSource.entries.forEachIndexed { index, source ->
                            val sourceIcon = when (source) {
                                SearchSource.ONLINE -> Icons.Filled.Public
                                SearchSource.LIBRARY -> Icons.Filled.LibraryMusic
                                SearchSource.ADDON -> Icons.Filled.Dns
                            }
                            SegmentedButton(
                                selected = searchSource == source,
                                onClick = { onSearchSourceChange(source) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index = index,
                                    count = SearchSource.entries.size
                                ),
                                icon = {
                                    SegmentedButtonDefaults.Icon(
                                        active = searchSource == source
                                    ) {
                                        Icon(
                                            imageVector = sourceIcon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        text = source.label,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("search_source_${source.name.lowercase()}")
                            )
                        }
                    }

                    if (searchSource != SearchSource.LIBRARY) {
                        Button(
                            onClick = {
                                keyboardController?.hide()
                                onSearchStreaming()
                            },
                            enabled = query.isNotBlank() &&
                                !isSearchingStream &&
                                (searchSource != SearchSource.ADDON || enabledAddonCount > 0),
                            modifier = Modifier
                                .fillMaxWidth()
                                .minimumInteractiveComponentSize()
                                .testTag("search_streaming_btn")
                        ) {
                            if (isSearchingStream) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = if (searchSource == SearchSource.ONLINE) {
                                        Icons.Filled.Public
                                    } else {
                                        Icons.Filled.Dns
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = when (searchSource) {
                                    SearchSource.ONLINE -> "Search Online Music"
                                    SearchSource.ADDON -> if (enabledAddonCount > 0) {
                                        "Search Add-ons ($enabledAddonCount active)"
                                    } else {
                                        "No Enabled Add-on Servers"
                                    }
                                    SearchSource.LIBRARY -> ""
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    } else {
                        Text(
                            text = if (query.isBlank()) {
                                "Showing ${localMatches.size} tracks in your local library"
                            } else {
                                "Filtering library live • ${localMatches.size} match(es)"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }
        }

        when (searchSource) {
            SearchSource.LIBRARY -> {
                if (localMatches.isNotEmpty()) {
                    item(key = "library_matches_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Library Matches (${localMatches.size})",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(
                                    onClick = {
                                        localMatches.firstOrNull()?.let {
                                            onPlayTrack(it, localMatches, "search_local_${it.id}")
                                        }
                                    },
                                    modifier = Modifier.testTag("search_library_play_btn")
                                ) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Play")
                                }
                                OutlinedButton(
                                    onClick = { onShuffleTracks(localMatches) },
                                    modifier = Modifier.testTag("search_library_shuffle_btn")
                                ) {
                                    Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Shuffle")
                                }
                            }
                        }
                    }
                    items(localMatches.take(50), key = { "loc_${it.id}" }, contentType = { "track_row" }) { track ->
                        val localKey = "search_local_${track.id}"
                        TrackRowItem(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            sharedKey = localKey,
                            onPlay = { onPlayTrack(track, localMatches, localKey) },
                            onToggleLike = { onToggleLike(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onDownload = { onDownload(track) },
                            onEditTags = {},
                            onHide = { onHideTrack(track) },
                            onAddToPlaylist = {}
                        )
                    }
                } else {
                    item(key = "library_empty_state") {
                        SearchSourceEmptyCard(
                            icon = Icons.Filled.LibraryMusic,
                            title = if (query.isBlank()) "Library is empty" else "No library matches",
                            subtitle = if (query.isBlank()) {
                                "Scan local audio folders in the Library tab to search your offline collection."
                            } else {
                                "No local tracks match \"$query\". Try switching to Online or Add-on."
                            }
                        )
                    }
                }
            }

            SearchSource.ONLINE -> {
                if (onlinePlaylists.isNotEmpty()) {
                    item(key = "online_search_playlists", contentType = "search_playlists") {
                        OnlinePlaylistsRowSection(
                            eyebrow = stringResource(R.string.search_playlists_subtitle).uppercase(),
                            title = stringResource(R.string.search_playlists_header),
                            playlists = onlinePlaylists,
                            onPlaylistClick = onOpenPlaylist,
                            modifier = Modifier.testTag("search_online_playlists_section")
                        )
                    }
                }
                if (streamingResults.isNotEmpty()) {
                    item(key = "online_results_header") {
                        Text(
                            text = "Online Results • $streamingSourceNote",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(streamingResults, key = { "stream_${it.id}" }, contentType = { "track_row" }) { track ->
                        val streamKey = "search_stream_${track.id}"
                        TrackRowItem(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            sharedKey = streamKey,
                            onPlay = { onPlayTrack(track, streamingResults, streamKey) },
                            onToggleLike = { onToggleLike(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onDownload = { onDownload(track) },
                            onEditTags = {},
                            onHide = {},
                            onAddToPlaylist = {}
                        )
                    }
                } else if (!isSearchingStream && onlinePlaylists.isEmpty()) {
                    item(key = "online_empty_state") {
                        val hasNote = streamingSourceNote.isNotBlank() && query.isNotBlank()
                        SearchSourceEmptyCard(
                            icon = Icons.Filled.Public,
                            title = if (hasNote) "No online results" else "Search Online Music",
                            subtitle = if (hasNote) {
                                streamingSourceNote
                            } else {
                                "Type a song, artist, or album above and tap Search Online Music to browse."
                            }
                        )
                    }
                }
            }

            SearchSource.ADDON -> {
                if (enabledAddonCount == 0) {
                    item(key = "addon_unconfigured_state") {
                        SearchSourceEmptyCard(
                            icon = Icons.Filled.Dns,
                            title = "No add-on servers configured",
                            subtitle = "Add a third-party music server in Settings to search your add-on sources here."
                        )
                    }
                } else if (streamingResults.isNotEmpty()) {
                    item(key = "addon_results_header") {
                        Text(
                            text = "Add-on Results • $streamingSourceNote",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    items(streamingResults, key = { "stream_${it.id}" }, contentType = { "track_row" }) { track ->
                        val streamKey = "search_stream_${track.id}"
                        TrackRowItem(
                            track = track,
                            isCurrent = track.id == currentTrackId,
                            sharedKey = streamKey,
                            onPlay = { onPlayTrack(track, streamingResults, streamKey) },
                            onToggleLike = { onToggleLike(track) },
                            onPlayNext = { onPlayNext(track) },
                            onAddToQueue = { onAddToQueue(track) },
                            onDownload = { onDownload(track) },
                            onEditTags = {},
                            onHide = {},
                            onAddToPlaylist = {}
                        )
                    }
                } else if (!isSearchingStream) {
                    item(key = "addon_empty_state") {
                        val hasNote = streamingSourceNote.isNotBlank() && query.isNotBlank()
                        SearchSourceEmptyCard(
                            icon = Icons.Filled.Dns,
                            title = if (hasNote) "No add-on results" else "Search Add-on Servers",
                            subtitle = if (hasNote) {
                                streamingSourceNote
                            } else {
                                "Query $enabledAddonCount active add-on server(s) for tracks and hi-res streams."
                            }
                        )
                    }
                }
            }
        }

        // Import Playlist Link Card
        item(key = "import_playlist_card") {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Filled.Link, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text("Import Playlist or Link", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Paste an Apple Music, Spotify, or YouTube Music playlist URL to match tracks locally & via streaming.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = importUrl,
                        onValueChange = { importUrl = it },
                        placeholder = { Text("https://music.apple.com/... or https://open.spotify.com/...") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .trackFocusedInputBounds()
                            .testTag("import_playlist_url_input")
                    )
                    Button(
                        onClick = {
                            onImportPlaylistUrl(importUrl)
                            importUrl = ""
                        },
                        enabled = importUrl.isNotBlank() && !isSearchingStream,
                        modifier = Modifier.testTag("import_playlist_btn")
                    ) {
                        Icon(Icons.Filled.CloudDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Import & Match Playlist")
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchSourceEmptyCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.size(44.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
