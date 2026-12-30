package com.example.ui.screens

import android.content.Intent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FitnessCenter
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Nightlife
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.QueuePlayNext
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SentimentDissatisfied
import androidx.compose.material.icons.filled.SentimentVerySatisfied
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Spa
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.local.GoogleAuthState
import com.example.data.model.AudioPipelineState
import com.example.data.model.DownloadStatus
import com.example.data.model.HomeFeedUiState
import com.example.data.model.HomeShelf
import com.example.data.model.HomeShelfItem
import com.example.data.model.MoodPlaylistsUiState
import com.example.data.model.OnlineMoodOption
import com.example.data.model.ShelfItemType
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LocalTrackVideoAvailability
import com.example.ui.components.MediaTypeEmojiBadge
import com.example.ui.components.OnlineSourceBadge
import com.example.ui.components.QualityBadgePill
import com.example.ui.components.ShimmerTrackSkeleton
import com.example.ui.components.TrackRowItem
import com.example.ui.components.resolveItemVideoAvailable
import com.example.ui.components.resolveTrackVideoAvailable
import com.example.ui.components.trackFocusedInputBounds
import com.example.ui.theme.LocalThemePalette
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

fun computeRecentSwipeCardSideDp(availableWidthDp: Float): Float =
    if (availableWidthDp > 540f) {
        minOf(availableWidthDp - 32f, 460f)
    } else {
        (availableWidthDp - 24f).coerceAtLeast(180f)
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    homeState: HomeFeedUiState,
    authState: GoogleAuthState,
    prefs: UserPreferences,
    pipelineState: AudioPipelineState,
    currentTrackId: String?,
    recentPlayedTracks: List<Track> = emptyList(),
    onPlayRecentTrack: (Track, List<Track>) -> Unit = { _, _ -> },
    onShuffleRecentTracks: (List<Track>) -> Unit = {},
    onRefresh: () -> Unit,
    onLoadMore: () -> Unit,
    onPlaySong: (HomeShelfItem, List<HomeShelfItem>) -> Unit,
    onPlayNext: (HomeShelfItem) -> Unit,
    onAddToQueue: (HomeShelfItem) -> Unit,
    onToggleLike: (HomeShelfItem) -> Unit,
    onDownload: (HomeShelfItem) -> Unit,
    onOpenBrowse: (title: String, browseId: String?, params: String?, fallbackItems: List<HomeShelfItem>) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenPipelineInspector: () -> Unit,
    onPrewarmVisibleTracks: (List<Track>) -> Unit = {},
    onPrewarmVisibleShelfItems: (List<HomeShelfItem>) -> Unit = {},
    searchQuery: String = "",
    searchResults: List<Track> = emptyList(),
    searchPlaylists: List<HomeShelfItem> = emptyList(),
    searchSourceNote: String = "",
    searchError: String? = null,
    isSearching: Boolean = false,
    likedTrackIds: Set<String> = emptySet(),
    selectedMoodId: String = OnlineMoodOption.DEFAULT_MOODS.first().id,
    moodPlaylistsState: MoodPlaylistsUiState = MoodPlaylistsUiState.Idle,
    onSelectMood: (OnlineMoodOption) -> Unit = {},
    onRetryMoodPlaylists: () -> Unit = {},
    onSearchQueryChange: (String) -> Unit = {},
    onSubmitSearch: (String?) -> Unit = {},
    onClearSearch: () -> Unit = {},
    onPlaySearchTrack: (Track, List<Track>) -> Unit = onPlayRecentTrack,
    onToggleLikeTrack: (Track) -> Unit = {},
    onPlayTrackNext: (Track) -> Unit = {},
    onAddTrackToQueue: (Track) -> Unit = {},
    onDownloadTrack: (Track) -> Unit = {},
    onHideTrack: (Track) -> Unit = {},
    downloadStatusByTrackId: Map<String, DownloadStatus> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()
    val isSearchActive = searchQuery.isNotBlank()

    val isRefreshing = if (isSearchActive) {
        false
    } else {
        (homeState as? HomeFeedUiState.Loaded)?.isRefreshing == true
    }

    LaunchedEffect(isSearchActive, searchResults, listState) {
        if (!isSearchActive || searchResults.isEmpty()) return@LaunchedEffect
        val byKey = searchResults.associateBy { "home_search_${it.id}" }
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { info -> byKey[info.key] }
        }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (visible.isNotEmpty()) {
                    onPrewarmVisibleTracks(visible)
                }
            }
    }

    // Infinite scroll trigger when reaching bottom shelves
    val shouldLoadMore by remember(homeState, isSearchActive) {
        derivedStateOf {
            if (isSearchActive) return@derivedStateOf false
            val loaded = homeState as? HomeFeedUiState.Loaded ?: return@derivedStateOf false
            if (loaded.continuationToken.isNullOrBlank() || loaded.isLoadingMore || loaded.isRefreshing) {
                return@derivedStateOf false
            }
            val total = listState.layoutInfo.totalItemsCount
            val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && lastVisible >= total - 2
        }
    }

    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) {
            onLoadMore()
        }
    }

    val filteredRecents = remember(recentPlayedTracks) {
        recentPlayedTracks.filterNot { it.isOpenMusicTrack }
    }

    val shareSong: (HomeShelfItem) -> Unit = { item ->
        val vid = item.videoId ?: item.id
        val url = if (item.isOpenMusic) {
            item.shareUrl
        } else {
            item.shareUrl ?: "https://music.youtube.com/watch?v=$vid"
        }
        val shareText = if (!url.isNullOrBlank()) {
            "${item.title} — ${item.primaryArtistName}\n$url"
        } else {
            "${item.title} — ${item.primaryArtistName}"
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            putExtra(Intent.EXTRA_TEXT, shareText)
        }
        context.startActivity(Intent.createChooser(intent, "Share Song"))
    }

    val renderShelf: @Composable (HomeShelf) -> Unit = { shelf ->
        HomeShelfSection(
            shelf = shelf,
            currentTrackId = currentTrackId,
            downloadStatusByTrackId = downloadStatusByTrackId,
            onRefreshShelf = null,
            onShelfHeaderClick = {
                onOpenBrowse(shelf.title, shelf.browseId, shelf.params, shelf.items)
            },
            onItemClick = { item ->
                if (item.itemType == ShelfItemType.SONG || !item.videoId.isNullOrBlank()) {
                    onPlaySong(item, shelf.items)
                } else {
                    onOpenBrowse(item.title, item.browseId, item.params, emptyList())
                }
            },
            onPlayNext = onPlayNext,
            onAddToQueue = onAddToQueue,
            onToggleLike = onToggleLike,
            onDownload = onDownload,
            onGoToAlbum = { item ->
                item.albumBrowseId?.let { abId ->
                    onOpenBrowse(item.albumName ?: item.title, abId, null, emptyList())
                }
            },
            onGoToArtist = { item ->
                item.primaryArtistBrowseId?.let { arId ->
                    onOpenBrowse(item.primaryArtistName, arId, null, emptyList())
                }
            },
            onShare = shareSong,
            onPrewarmVisibleItems = onPrewarmVisibleShelfItems
        )
    }

    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = {
            if (isSearchActive) {
                onSubmitSearch(null)
            } else {
                onRefresh()
            }
        },
        modifier = modifier
            .fillMaxSize()
            .testTag("home_screen")
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 148.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "home_top_header") {
                HomeTopHeader(
                    authState = authState,
                    pipelineState = pipelineState,
                    onOpenPipelineInspector = onOpenPipelineInspector
                )
            }

            item(key = "home_unified_search_controls") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HomeUnifiedSearchBar(
                        query = searchQuery,
                        isSearching = isSearching,
                        onQueryChange = onSearchQueryChange,
                        onSubmit = { onSubmitSearch(null) },
                        onClear = onClearSearch,
                        onOpenLibrarySearch = onOpenSearch
                    )
                }
            }

            if (isSearchActive) {
                item(key = "home_search_status_header") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.home_search_results_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (searchSourceNote.isNotBlank()) {
                                    Text(
                                        text = searchSourceNote,
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            TextButton(
                                onClick = onClearSearch,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("home_search_clear_results_btn")
                            ) {
                                Text(stringResource(R.string.home_search_clear))
                            }
                        }
                        if (isSearching && searchResults.isNotEmpty()) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(CircleShape)
                            )
                        }
                    }
                }

                if (!searchError.isNullOrBlank()) {
                    item(key = "home_search_error_banner") {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.error.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .testTag("home_search_error_card")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CloudOff,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = searchError,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(
                                    onClick = { onSubmitSearch(null) },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("home_search_retry_btn")
                                ) {
                                    Text(
                                        text = "Retry",
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                if (searchPlaylists.isNotEmpty()) {
                    item(key = "home_search_playlists_section", contentType = "search_playlists") {
                        OnlinePlaylistsRowSection(
                            eyebrow = stringResource(R.string.search_playlists_subtitle).uppercase(),
                            title = stringResource(R.string.search_playlists_header),
                            playlists = searchPlaylists,
                            onPlaylistClick = { playlistItem ->
                                onOpenBrowse(playlistItem.title, playlistItem.browseId, playlistItem.params, emptyList())
                            },
                            modifier = Modifier.testTag("home_search_playlists_section")
                        )
                    }
                }

                if (isSearching && searchResults.isEmpty()) {
                    items(5, key = { "home_search_skel_$it" }) {
                        ShimmerTrackSkeleton()
                    }
                } else if (searchResults.isNotEmpty()) {
                    items(
                        items = searchResults,
                        key = { "home_search_${it.id}" },
                        contentType = { "home_search_track" }
                    ) { track ->
                        val effectiveTrack = if (!track.isLiked && track.id in likedTrackIds) {
                            track.copy(isLiked = true)
                        } else {
                            track
                        }
                        TrackRowItem(
                            track = effectiveTrack,
                            isCurrent = effectiveTrack.id == currentTrackId,
                            downloadStatus = downloadStatusByTrackId[effectiveTrack.id],
                            showQuickDownload = effectiveTrack.isResolvableOnlineTrack,
                            onPlay = { onPlaySearchTrack(effectiveTrack, searchResults) },
                            onToggleLike = { onToggleLikeTrack(effectiveTrack) },
                            onPlayNext = { onPlayTrackNext(effectiveTrack) },
                            onAddToQueue = { onAddTrackToQueue(effectiveTrack) },
                            onDownload = { onDownloadTrack(effectiveTrack) },
                            onEditTags = {},
                            onHide = { onHideTrack(effectiveTrack) },
                            onAddToPlaylist = {},
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                } else if (searchError.isNullOrBlank() && searchPlaylists.isEmpty()) {
                    item(key = "home_search_empty") {
                        HomeSearchEmptyCard(
                            query = searchQuery.trim(),
                            onRetry = { onSubmitSearch(null) }
                        )
                    }
                }
            } else {

                item(key = "home_recent_played_grid", contentType = "recent_played_grid") {
                    RecentlyPlayedSquareGridSection(
                        tracks = filteredRecents,
                        currentTrackId = currentTrackId,
                        onPlayTrack = { track -> onPlayRecentTrack(track, filteredRecents) },
                        onShuffleAll = { onShuffleRecentTracks(filteredRecents) },
                        onPrewarmVisibleTracks = onPrewarmVisibleTracks
                    )
                }

                item(key = "home_mood_selection_section", contentType = "mood_selection_playlists") {
                    MoodSelectionPlaylistSection(
                        moods = OnlineMoodOption.DEFAULT_MOODS,
                        selectedMoodId = selectedMoodId,
                        state = moodPlaylistsState,
                        reduceAnimation = prefs.reduceAnimation,
                        onSelectMood = onSelectMood,
                        onRetry = onRetryMoodPlaylists,
                        onPlaylistClick = { playlistItem ->
                            onOpenBrowse(playlistItem.title, playlistItem.browseId, playlistItem.params, emptyList())
                        }
                    )
                }

                when (homeState) {
                    is HomeFeedUiState.Loading -> {
                        item(key = "shimmer_hero") {
                            HomeShelfShimmerSkeleton(isHero = true, reduceAnimation = prefs.reduceAnimation)
                        }
                        items(3, key = { "shimmer_shelf_$it" }) {
                            HomeShelfShimmerSkeleton(isHero = false, reduceAnimation = prefs.reduceAnimation)
                        }
                    }

                    is HomeFeedUiState.Error -> {
                        item(key = "home_error_state") {
                            HomeErrorCard(
                                message = homeState.message,
                                onRetry = onRefresh
                            )
                        }
                    }

                    is HomeFeedUiState.Loaded -> {
                        if (!homeState.errorBanner.isNullOrBlank()) {
                            item(key = "home_stale_banner") {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Filled.CloudOff, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = homeState.errorBanner,
                                            style = MaterialTheme.typography.bodySmall,
                                            modifier = Modifier.weight(1f)
                                        )
                                        TextButton(onClick = onRefresh) {
                                            Text("Retry")
                                        }
                                    }
                                }
                            }
                        }

                        val displayShelves = homeState.shelves

                        if (displayShelves.isEmpty()) {
                            item(key = "home_empty_state") {
                                HomeErrorCard(
                                    message = "No shelves returned from Online Music right now.",
                                    onRetry = onRefresh
                                )
                            }
                        } else {
                            items(
                                items = displayShelves,
                                key = { shelf -> shelf.id },
                                contentType = { "home_shelf" }
                            ) { shelf ->
                                renderShelf(shelf)
                            }

                            if (homeState.isLoadingMore) {
                                item(key = "home_loading_more") {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 16.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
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

@Composable
private fun HomeTopHeader(
    authState: GoogleAuthState,
    pipelineState: AudioPipelineState,
    onOpenPipelineInspector: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column {
            Text(
                text = "artSie",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
            )
            Text(
                text = if (authState.isSignedIn) {
                    "Y Music • ${authState.accountLabel ?: "Personalized"}"
                } else {
                    "Y Music • Discovery"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            QualityBadgePill(
                badge = pipelineState.badge,
                fidelityScore = pipelineState.fidelityScore,
                modifier = Modifier
                    .clickable { onOpenPipelineInspector() }
                    .testTag("home_pipeline_badge")
            )
            if (pipelineState.usbDacConnected) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Filled.Usb, contentDescription = null, modifier = Modifier.size(14.dp))
                        Text(
                            text = pipelineState.usbDacName ?: "USB DAC",
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeUnifiedSearchBar(
    query: String,
    isSearching: Boolean,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    onOpenLibrarySearch: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val palette = LocalThemePalette.current
    val placeholderText = stringResource(R.string.home_search_placeholder_ymusic)

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (palette.isLight) {
            MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f)
        } else {
            Color.Black.copy(alpha = 0.28f)
        },
        contentColor = MaterialTheme.colorScheme.onSurface,
        tonalElevation = 0.dp,
        border = BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .testTag("home_search_bar")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = "Search music",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Spacer(Modifier.width(10.dp))
            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text(
                        text = placeholderText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            focusManager.clearFocus()
                            onSubmit()
                        }
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .trackFocusedInputBounds()
                        .testTag("home_search_input")
                )
            }
            if (isSearching && query.isNotBlank()) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier
                        .padding(horizontal = 6.dp)
                        .size(18.dp)
                )
            }
            if (query.isNotEmpty()) {
                IconButton(
                    onClick = {
                        onClear()
                        focusManager.clearFocus()
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("home_search_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = stringResource(R.string.cd_clear_search),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                IconButton(
                    onClick = onOpenLibrarySearch,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("home_search_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Tune,
                        contentDescription = stringResource(R.string.cd_library_search_import),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeSearchEmptyCard(
    query: String,
    onRetry: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.5f),
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("home_search_empty_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = "No results for \"$query\"",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "Searched Y Music. Try another song title or artist.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            OutlinedButton(
                onClick = onRetry,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Retry")
            }
        }
    }
}

@Composable
private fun RecentlyPlayedSquareGridSection(
    tracks: List<Track>,
    currentTrackId: String?,
    onPlayTrack: (Track) -> Unit,
    onShuffleAll: () -> Unit,
    onPrewarmVisibleTracks: (List<Track>) -> Unit = {}
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("home_recent_played_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "RECENTLY PLAYED",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Jump Back In",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (tracks.isNotEmpty()) {
                TextButton(
                    onClick = onShuffleAll,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("recent_played_shuffle_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shuffle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Shuffle")
                }
            }
        }

        if (tracks.isEmpty()) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onSurface
                ),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .testTag("recent_played_empty_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(44.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Filled.History,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "No recently played tracks yet",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Text(
                            text = "Play any local or streaming song and swipe left or right to replay it.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        } else {
            val pagerState = rememberPagerState(pageCount = { tracks.size })

            LaunchedEffect(pagerState, tracks) {
                snapshotFlow { pagerState.currentPage }
                    .distinctUntilChanged()
                    .collectLatest { page ->
                        val window = listOfNotNull(
                            tracks.getOrNull(page),
                            tracks.getOrNull(page + 1),
                            tracks.getOrNull(page - 1)
                        )
                        if (window.isNotEmpty()) {
                            onPrewarmVisibleTracks(window)
                        }
                    }
            }

            BoxWithConstraints(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                val squareSize = computeRecentSwipeCardSideDp(maxWidth.value).dp

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    HorizontalPager(
                        state = pagerState,
                        pageSpacing = 12.dp,
                        modifier = Modifier
                            .width(squareSize)
                            .aspectRatio(1f)
                            .testTag("recent_played_square_grid")
                    ) { pageIdx ->
                        val itemTrack = tracks[pageIdx]
                        RecentPlayedSquareCard(
                            track = itemTrack,
                            isCurrent = itemTrack.id == currentTrackId,
                            pageIndex = pageIdx,
                            totalCount = tracks.size,
                            onClick = { onPlayTrack(itemTrack) },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (tracks.size > 1) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val dotCount = tracks.size.coerceAtMost(10)
                            val activeDot = if (tracks.size <= 10) {
                                pagerState.currentPage
                            } else {
                                ((pagerState.currentPage.toFloat() / (tracks.lastIndex.coerceAtLeast(1))) * (dotCount - 1)).toInt()
                            }
                            repeat(dotCount) { idx ->
                                val selected = activeDot == idx
                                Box(
                                    modifier = Modifier
                                        .size(width = if (selected) 20.dp else 6.dp, height = 6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (selected) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                        )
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
private fun RecentPlayedSquareCard(
    track: Track,
    isCurrent: Boolean,
    pageIndex: Int,
    totalCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        border = if (isCurrent) BorderStroke(2.5.dp, MaterialTheme.colorScheme.primary) else null,
        tonalElevation = 0.dp,
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .clickable(onClick = onClick)
            .testTag("recent_grid_tile_${track.id}")
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            ArtworkImage(
                artworkUri = track.artworkUri,
                contentDescription = "${track.title} by ${track.artist}",
                fallbackIndex = track.title.hashCode(),
                targetSizePx = 384,
                enableCrossfade = false,
                modifier = Modifier.fillMaxSize()
            )

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to Color.Black.copy(alpha = 0.32f),
                                0.38f to Color.Transparent,
                                0.70f to Color.Black.copy(alpha = 0.42f),
                                1.0f to Color.Black.copy(alpha = 0.88f)
                            )
                        )
                    )
            )

            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else Color.Black.copy(alpha = 0.56f),
                    shape = RoundedCornerShape(999.dp)
                ) {
                    Text(
                        text = if (isCurrent) "NOW PLAYING • ${pageIndex + 1}/$totalCount" else "${pageIndex + 1} / $totalCount",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isCurrent) MaterialTheme.colorScheme.onPrimary else Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val sourceBadge = track.onlineSourceBadge
                    if (sourceBadge == null) {
                        MediaTypeEmojiBadge(
                            videoAvailable = resolveTrackVideoAvailable(track, LocalTrackVideoAvailability.current),
                            onArtwork = true
                        )
                    } else {
                        val videoAvailable = if (sourceBadge.equals("Y", ignoreCase = true)) {
                            resolveTrackVideoAvailable(track, LocalTrackVideoAvailability.current)
                        } else {
                            null
                        }
                        OnlineSourceBadge(
                            badge = sourceBadge,
                            videoAvailable = videoAvailable,
                            onArtwork = true
                        )
                    }
                    Surface(
                        color = Color.Black.copy(alpha = 0.56f),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text(
                            text = if (track.isHiRes) "HI-RES • ${track.codec.label}" else track.codec.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            append(track.artist)
                            if (track.album.isNotBlank() && !track.album.equals("Unknown Album", ignoreCase = true)) {
                                append(" • ")
                                append(track.album)
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color.White.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = CircleShape,
                    modifier = Modifier.size(48.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Play ${track.title}",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}


@Composable
private fun HomeShelfSection(
    shelf: HomeShelf,
    currentTrackId: String?,
    downloadStatusByTrackId: Map<String, DownloadStatus> = emptyMap(),
    onRefreshShelf: (() -> Unit)? = null,
    onShelfHeaderClick: () -> Unit,
    onItemClick: (HomeShelfItem) -> Unit,
    onPlayNext: (HomeShelfItem) -> Unit,
    onAddToQueue: (HomeShelfItem) -> Unit,
    onToggleLike: (HomeShelfItem) -> Unit,
    onDownload: (HomeShelfItem) -> Unit,
    onGoToAlbum: (HomeShelfItem) -> Unit,
    onGoToArtist: (HomeShelfItem) -> Unit,
    onShare: (HomeShelfItem) -> Unit,
    onPrewarmVisibleItems: (List<HomeShelfItem>) -> Unit = {}
) {
    val rowState = rememberLazyListState()
    val isOpenMusicShelf = shelf.id.startsWith("open_")
    LaunchedEffect(shelf.id, shelf.items, rowState) {
        snapshotFlow {
            rowState.layoutInfo.visibleItemsInfo.mapNotNull { info ->
                shelf.items.getOrNull(info.index)
            }
        }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (visible.isNotEmpty()) {
                    onPrewarmVisibleItems(visible)
                }
            }
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .clickable { onShelfHeaderClick() }
                    .padding(vertical = 2.dp)
            ) {
                if (!shelf.subtitle.isNullOrBlank()) {
                    Text(
                        text = shelf.subtitle.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = shelf.title,
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (isOpenMusicShelf) {
                        OnlineSourceBadge(badge = "O", compact = true)
                    }
                }
            }
            if (onRefreshShelf != null) {
                IconButton(
                    onClick = onRefreshShelf,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("home_refresh_song_mix_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh_song_mix),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { onShelfHeaderClick() }
                    .padding(horizontal = 8.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "Show all",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = "Show all ${shelf.title}",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }

        LazyRow(
            state = rowState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = shelf.items,
                key = { item -> "${shelf.id}_${item.id}" },
                contentType = { "home_shelf_item" }
            ) { item ->
                val isSong = item.itemType == ShelfItemType.SONG || !item.videoId.isNullOrBlank()
                val isPlayingThis = !item.videoId.isNullOrBlank() && currentTrackId == item.trackId
                HomeShelfCard(
                    item = item,
                    isHero = shelf.isHeroStyle,
                    isCurrent = isPlayingThis,
                    downloadStatus = if (isSong) downloadStatusByTrackId[item.trackId] else null,
                    onClick = { onItemClick(item) },
                    onPlayNext = { onPlayNext(item) },
                    onAddToQueue = { onAddToQueue(item) },
                    onToggleLike = { onToggleLike(item) },
                    onDownload = { onDownload(item) },
                    onGoToAlbum = { onGoToAlbum(item) },
                    onGoToArtist = { onGoToArtist(item) },
                    onShare = { onShare(item) }
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HomeShelfCard(
    item: HomeShelfItem,
    isHero: Boolean,
    isCurrent: Boolean,
    downloadStatus: DownloadStatus? = null,
    onClick: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onDownload: () -> Unit,
    onGoToAlbum: () -> Unit,
    onGoToArtist: () -> Unit,
    onShare: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val cardWidth = if (isHero) 200.dp else 154.dp
    val artHeight = if (isHero) 184.dp else 140.dp
    val isArtist = item.itemType == ShelfItemType.ARTIST
    val isSong = item.itemType == ShelfItemType.SONG || !item.videoId.isNullOrBlank()

    Card(
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = if (isCurrent) {
            BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        } else {
            null
        },
        shape = RoundedCornerShape(18.dp),
        modifier = Modifier
            .width(cardWidth)
            .combinedClickable(
                onClick = onClick,
                onLongClick = { if (isSong) menuExpanded = true }
            )
            .testTag("home_item_${item.id}")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(artHeight)
            ) {
                val artShape = if (isArtist) CircleShape else RoundedCornerShape(12.dp)
                ArtworkImage(
                    artworkUri = item.thumbnailUrl,
                    contentDescription = item.title,
                    fallbackIndex = item.title.hashCode(),
                    targetSizePx = 384,
                    enableCrossfade = false,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(artShape)
                )

                if (isHero) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(artShape)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))
                                )
                            )
                    )
                }

                if (isSong && !item.durationText.isNullOrBlank()) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = item.durationText,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                } else if (!isSong) {
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = when (item.itemType) {
                                ShelfItemType.ALBUM -> "Album"
                                ShelfItemType.PLAYLIST -> "Playlist"
                                ShelfItemType.ARTIST -> "Artist"
                                ShelfItemType.SONG -> "Song"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                if (isSong) {
                    val videoAvailable = if (item.sourceBadge.equals("Y", ignoreCase = true)) {
                        resolveItemVideoAvailable(item, LocalTrackVideoAvailability.current)
                    } else {
                        null
                    }
                    OnlineSourceBadge(
                        badge = item.sourceBadge,
                        compact = true,
                        videoAvailable = videoAvailable,
                        onArtwork = true,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                    )
                    if (downloadStatus == DownloadStatus.COMPLETED ||
                        downloadStatus == DownloadStatus.DOWNLOADING ||
                        downloadStatus == DownloadStatus.QUEUED
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.72f),
                            shape = CircleShape,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(6.dp)
                        ) {
                            Box(
                                modifier = Modifier.padding(4.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                if (downloadStatus == DownloadStatus.COMPLETED) {
                                    Icon(
                                        imageVector = Icons.Filled.DownloadDone,
                                        contentDescription = stringResource(R.string.cd_downloaded_track, item.title),
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                } else {
                                    CircularProgressIndicator(
                                        strokeWidth = 2.dp,
                                        color = Color.White,
                                        modifier = Modifier.size(14.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                if (isCurrent) {
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = CircleShape,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.PlayArrow,
                            contentDescription = "Now playing",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier
                                .padding(4.dp)
                                .size(16.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                verticalAlignment = Alignment.Top,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (isSong) item.primaryArtistName else item.subtitle.ifBlank { item.primaryArtistName },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (isSong) {
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("home_item_menu_${item.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Filled.MoreVert,
                                contentDescription = "More options for ${item.title}",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        SongActionDropdownMenu(
                            expanded = menuExpanded,
                            item = item,
                            downloadStatus = downloadStatus,
                            onDismiss = { menuExpanded = false },
                            onPlayNext = onPlayNext,
                            onAddToQueue = onAddToQueue,
                            onToggleLike = onToggleLike,
                            onDownload = onDownload,
                            onGoToAlbum = onGoToAlbum,
                            onGoToArtist = onGoToArtist,
                            onShare = onShare
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SongActionDropdownMenu(
    expanded: Boolean,
    item: HomeShelfItem,
    downloadStatus: DownloadStatus? = null,
    onDismiss: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onToggleLike: () -> Unit,
    onDownload: () -> Unit,
    onGoToAlbum: () -> Unit,
    onGoToArtist: () -> Unit,
    onShare: () -> Unit
) {
    com.example.ui.components.LiquidGlassDropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismiss
    ) {
        com.example.ui.components.LiquidGlassDropdownMenuItem(
            text = { Text("Play next") },
            leadingIcon = { Icon(Icons.Filled.QueuePlayNext, contentDescription = null) },
            onClick = { onDismiss(); onPlayNext() }
        )
        com.example.ui.components.LiquidGlassDropdownMenuItem(
            text = { Text("Add to queue") },
            leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
            onClick = { onDismiss(); onAddToQueue() }
        )
        com.example.ui.components.LiquidGlassDropdownMenuItem(
            text = { Text("Like") },
            leadingIcon = { Icon(Icons.Filled.ThumbUp, contentDescription = null) },
            onClick = { onDismiss(); onToggleLike() }
        )
        val downloadLabel = when (downloadStatus) {
            DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> "Downloading…"
            DownloadStatus.COMPLETED -> "Download again"
            else -> "Download"
        }
        com.example.ui.components.LiquidGlassDropdownMenuItem(
            text = { Text(downloadLabel) },
            leadingIcon = {
                Icon(
                    imageVector = if (downloadStatus == DownloadStatus.COMPLETED) Icons.Filled.DownloadDone else Icons.Filled.Download,
                    contentDescription = null
                )
            },
            onClick = { onDismiss(); onDownload() }
        )
        if (!item.albumBrowseId.isNullOrBlank()) {
            com.example.ui.components.LiquidGlassDropdownMenuItem(
                text = { Text("Go to album") },
                leadingIcon = { Icon(Icons.Filled.Album, contentDescription = null) },
                onClick = { onDismiss(); onGoToAlbum() }
            )
        }
        if (!item.primaryArtistBrowseId.isNullOrBlank()) {
            com.example.ui.components.LiquidGlassDropdownMenuItem(
                text = { Text("Go to artist") },
                leadingIcon = { Icon(Icons.Filled.Person, contentDescription = null) },
                onClick = { onDismiss(); onGoToArtist() }
            )
        }
        com.example.ui.components.LiquidGlassDropdownMenuItem(
            text = { Text("Share") },
            leadingIcon = { Icon(Icons.Filled.Share, contentDescription = null) },
            onClick = { onDismiss(); onShare() }
        )
    }
}

@Composable
private fun HomeErrorCard(
    message: String,
    onRetry: () -> Unit,
    title: String = "Online Music Unavailable"
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = Color.Transparent,
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
        shape = RoundedCornerShape(20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .testTag("home_error_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.CloudOff,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onRetry,
                modifier = Modifier.testTag("home_retry_button")
            ) {
                Icon(Icons.Filled.Refresh, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Retry")
            }
        }
    }
}

@Composable
private fun HomeShelfShimmerSkeleton(
    isHero: Boolean,
    reduceAnimation: Boolean
) {
    val alphaState = if (reduceAnimation) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "home_shimmer")
        transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 0.55f,
            animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
            label = "home_shimmer_alpha"
        )
    }

    val cardWidth = if (isHero) 200.dp else 154.dp
    val artHeight = if (isHero) 184.dp else 140.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = alphaState?.value ?: 0.35f },
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .padding(horizontal = 16.dp)
                .width(168.dp)
                .height(20.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            userScrollEnabled = false
        ) {
            items(4) {
                Column(modifier = Modifier.width(cardWidth)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(artHeight)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    )
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.75f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    )
                    Spacer(Modifier.height(6.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.5f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    )
                }
            }
        }
    }
}

@Composable
private fun moodIconFor(moodId: String): androidx.compose.ui.graphics.vector.ImageVector {
    return when (moodId) {
        "chill" -> Icons.Filled.Spa
        "focus" -> Icons.Filled.MenuBook
        "workout" -> Icons.Filled.FitnessCenter
        "happy" -> Icons.Filled.SentimentVerySatisfied
        "sad" -> Icons.Filled.SentimentDissatisfied
        "party" -> Icons.Filled.Nightlife
        "sleep" -> Icons.Filled.Bedtime
        "romance" -> Icons.Filled.Favorite
        "commute" -> Icons.Filled.DirectionsCar
        "indie" -> Icons.Filled.MusicNote
        else -> Icons.Filled.QueueMusic
    }
}

@Composable
private fun MoodSelectionPlaylistSection(
    moods: List<OnlineMoodOption>,
    selectedMoodId: String,
    state: MoodPlaylistsUiState,
    reduceAnimation: Boolean,
    onSelectMood: (OnlineMoodOption) -> Unit,
    onRetry: () -> Unit,
    onPlaylistClick: (HomeShelfItem) -> Unit,
    modifier: Modifier = Modifier
) {
    val activeMood = moods.firstOrNull { it.id == selectedMoodId } ?: moods.first()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("home_mood_selection_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.home_mood_eyebrow),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.home_mood_title),
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(
                onClick = onRetry,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("home_mood_refresh_btn")
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = "Refresh ${activeMood.label} playlists",
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text(activeMood.label)
            }
        }

        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.testTag("home_mood_chips_row")
        ) {
            items(moods, key = { it.id }) { mood ->
                val isSelected = mood.id == selectedMoodId
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.65f)
                    },
                    contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    border = if (isSelected) {
                        null
                    } else {
                        BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))
                    },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onSelectMood(mood) }
                        .testTag("home_mood_chip_${mood.id}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = moodIconFor(mood.id),
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = mood.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                            maxLines = 1
                        )
                    }
                }
            }
        }

        when (state) {
            is MoodPlaylistsUiState.Idle,
            is MoodPlaylistsUiState.Loading -> {
                MoodPlaylistsShimmerRow(reduceAnimation = reduceAnimation)
            }
            is MoodPlaylistsUiState.Error -> {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.6f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = onRetry,
                            modifier = Modifier.minimumInteractiveComponentSize()
                        ) {
                            Text(stringResource(R.string.home_mood_retry))
                        }
                    }
                }
            }
            is MoodPlaylistsUiState.Loaded -> {
                if (state.playlists.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.QueueMusic,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.home_mood_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onRetry,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Text(stringResource(R.string.home_mood_retry))
                            }
                        }
                    }
                } else {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.testTag("home_mood_playlists_row")
                    ) {
                        items(
                            items = state.playlists,
                            key = { "mood_${state.moodId}_${it.browseId ?: it.id}" }
                        ) { item ->
                            OnlinePlaylistCarouselCard(
                                item = item,
                                onClick = { onPlaylistClick(item) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MoodPlaylistsShimmerRow(reduceAnimation: Boolean) {
    val alphaState = if (reduceAnimation) {
        null
    } else {
        val transition = rememberInfiniteTransition(label = "mood_shimmer")
        transition.animateFloat(
            initialValue = 0.22f,
            targetValue = 0.55f,
            animationSpec = infiniteRepeatable(tween(850), RepeatMode.Reverse),
            label = "mood_shimmer_alpha"
        )
    }
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        userScrollEnabled = false,
        modifier = Modifier.graphicsLayer { alpha = alphaState?.value ?: 0.35f }
    ) {
        items(4) {
            Column(modifier = Modifier.width(152.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.78f)
                        .height(13.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.52f)
                        .height(10.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                )
            }
        }
    }
}

@Composable
fun OnlinePlaylistsRowSection(
    eyebrow: String,
    title: String,
    playlists: List<HomeShelfItem>,
    onPlaylistClick: (HomeShelfItem) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(
                items = playlists,
                key = { "pl_row_${it.browseId ?: it.id}" }
            ) { item ->
                OnlinePlaylistCarouselCard(
                    item = item,
                    onClick = { onPlaylistClick(item) }
                )
            }
        }
    }
}

@Composable
fun OnlinePlaylistCarouselCard(
    item: HomeShelfItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.55f),
            contentColor = MaterialTheme.colorScheme.onSurface
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)),
        shape = RoundedCornerShape(18.dp),
        modifier = modifier
            .width(152.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .testTag("online_playlist_card_${item.browseId ?: item.id}")
    ) {
        Column(modifier = Modifier.padding(8.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(136.dp)
            ) {
                ArtworkImage(
                    artworkUri = item.thumbnailUrl,
                    contentDescription = item.title,
                    fallbackIndex = item.title.hashCode(),
                    targetSizePx = 384,
                    enableCrossfade = false,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.45f))
                            )
                        )
                )
                Surface(
                    color = Color.Black.copy(alpha = 0.68f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.QueueMusic,
                            contentDescription = null,
                            tint = Color.White,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = "Playlist",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = item.subtitle.ifBlank { item.primaryArtistName }.ifBlank { "Playlist" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

