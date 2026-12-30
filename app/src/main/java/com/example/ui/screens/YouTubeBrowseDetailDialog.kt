package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.model.BrowseDetailUiState
import com.example.data.model.DownloadStatus
import com.example.data.model.HomeShelfItem
import com.example.data.model.ShelfItemType
import com.example.ui.components.ArtworkImage
import com.example.ui.components.LocalTrackVideoAvailability
import com.example.ui.components.OnlineSourceBadge
import com.example.ui.components.WallpaperBackgroundLayer
import com.example.ui.components.resolveItemVideoAvailable
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun YouTubeBrowseDetailDialog(
    state: BrowseDetailUiState,
    currentTrackId: String?,
    wallpaperEnabled: Boolean = false,
    customWallpaperPath: String? = null,
    wallpaperBlurDp: Float = 0f,
    wallpaperDimAlpha: Float = 0.35f,
    dynamicArtworkWallpaperEnabled: Boolean = false,
    dynamicAmbientPalette: com.example.ui.theme.AmbientPalette? = null,
    onDismiss: () -> Unit,
    onRetry: (title: String, browseId: String, params: String?) -> Unit,
    onLoadMore: () -> Unit,
    onPlaySong: (HomeShelfItem, List<HomeShelfItem>) -> Unit,
    onShuffleSongs: (List<HomeShelfItem>) -> Unit,
    onPlayNext: (HomeShelfItem) -> Unit,
    onAddToQueue: (HomeShelfItem) -> Unit,
    onToggleLike: (HomeShelfItem) -> Unit,
    onDownload: (HomeShelfItem) -> Unit,
    onOpenSubBrowse: (title: String, browseId: String?, params: String?) -> Unit,
    onPrewarmVisibleShelfItems: (List<HomeShelfItem>) -> Unit = {},
    downloadStatusByTrackId: Map<String, DownloadStatus> = emptyMap(),
    likedTrackIds: Set<String> = emptySet()
) {
    if (state is BrowseDetailUiState.Hidden) return

    val context = LocalContext.current
    val listState = rememberLazyListState()

    val loadedDetail = (state as? BrowseDetailUiState.Loaded)?.detail
    LaunchedEffect(loadedDetail?.tracks, listState) {
        val tracks = loadedDetail?.tracks.orEmpty()
        if (tracks.isEmpty()) return@LaunchedEffect
        val byKey = tracks.associateBy { "detail_${it.id}" }
        snapshotFlow {
            listState.layoutInfo.visibleItemsInfo.mapNotNull { info -> byKey[info.key] }
        }
            .distinctUntilChanged()
            .collectLatest { visible ->
                if (visible.isNotEmpty()) {
                    onPrewarmVisibleShelfItems(visible)
                }
            }
    }

    val shouldLoadMore by remember(state) {
        derivedStateOf {
            val loaded = state as? BrowseDetailUiState.Loaded ?: return@derivedStateOf false
            if (loaded.detail.continuationToken.isNullOrBlank() || loaded.isLoadingMore) return@derivedStateOf false
            val total = listState.layoutInfo.totalItemsCount
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            total > 0 && last >= total - 3
        }
    }
    LaunchedEffect(shouldLoadMore) {
        if (shouldLoadMore) onLoadMore()
    }

    val shareSong: (HomeShelfItem) -> Unit = { item ->
        val vid = item.videoId ?: item.id
        val url = if (item.isOpenMusic) item.shareUrl else (item.shareUrl ?: "https://music.youtube.com/watch?v=$vid")
        val text = if (!url.isNullOrBlank()) "${item.title} — ${item.primaryArtistName}\n$url" else "${item.title} — ${item.primaryArtistName}"
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, item.title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Share Song"))
    }

    BackHandler(onBack = onDismiss)

    val headerTitle = when (state) {
        is BrowseDetailUiState.Loading -> state.title
        is BrowseDetailUiState.Loaded -> state.detail.title
        is BrowseDetailUiState.Error -> state.title
        BrowseDetailUiState.Hidden -> ""
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .testTag("ytm_browse_detail_dialog")
    ) {
        WallpaperBackgroundLayer(
            enabled = wallpaperEnabled,
            customWallpaperPath = customWallpaperPath,
            blurDp = wallpaperBlurDp,
            dimAlpha = wallpaperDimAlpha,
            useDynamicArtworkColor = dynamicArtworkWallpaperEnabled,
            dynamicPalette = dynamicAmbientPalette,
            modifier = Modifier.fillMaxSize()
        )
        Scaffold(
            containerColor = if (wallpaperEnabled) Color.Transparent else MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            topBar = {
                TopAppBar(
                    windowInsets = WindowInsets(0, 0, 0, 0),
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = if (wallpaperEnabled) Color.Transparent else MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = if (wallpaperEnabled) Color.Black.copy(alpha = 0.28f) else MaterialTheme.colorScheme.surface,
                        titleContentColor = MaterialTheme.colorScheme.onSurface,
                        navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                        actionIconContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Text(
                            text = headerTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    }
                )
            },
            modifier = Modifier.fillMaxSize()
        ) { innerPadding ->
            when (state) {
                is BrowseDetailUiState.Loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                is BrowseDetailUiState.Error -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(state.message, style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = { onRetry(state.title, state.browseId, state.params) }) {
                            Icon(Icons.Filled.Refresh, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                }

                is BrowseDetailUiState.Loaded -> {
                    val detail = state.detail
                    val playableSongs = remember(detail.tracks) {
                        detail.tracks.filter { !it.videoId.isNullOrBlank() || it.itemType == ShelfItemType.SONG }
                    }
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding),
                        contentPadding = PaddingValues(bottom = 148.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "detail_header") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                                ) {
                                    if (!detail.thumbnailUrl.isNullOrBlank()) {
                                        ArtworkImage(
                                            artworkUri = detail.thumbnailUrl,
                                            contentDescription = detail.title,
                                            modifier = Modifier
                                                .size(96.dp)
                                                .clip(RoundedCornerShape(14.dp))
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(detail.title, style = MaterialTheme.typography.headlineSmall)
                                        if (detail.subtitle.isNotBlank()) {
                                            Text(
                                                detail.subtitle,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (detail.description.isNotBlank()) {
                                            Spacer(Modifier.height(4.dp))
                                            Text(
                                                detail.description,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 3,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                                if (playableSongs.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Button(
                                            onClick = { onPlaySong(playableSongs.first(), playableSongs) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Play All")
                                        }
                                        OutlinedButton(
                                            onClick = { onShuffleSongs(playableSongs) },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Filled.Shuffle, contentDescription = null)
                                            Spacer(Modifier.width(6.dp))
                                            Text("Shuffle")
                                        }
                                    }
                                }
                            }
                        }

                        items(
                            items = detail.tracks,
                            key = { "detail_${it.id}" },
                            contentType = { "browse_detail_track" }
                        ) { item ->
                            val isSong = !item.videoId.isNullOrBlank() || item.itemType == ShelfItemType.SONG
                            val isCurrent = !item.videoId.isNullOrBlank() && currentTrackId == item.trackId
                            val itemDownloadStatus = if (isSong) downloadStatusByTrackId[item.trackId] else null
                            var menuOpen by remember { mutableStateOf(false) }

                            Surface(
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                } else {
                                    Color.Transparent
                                },
                                contentColor = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .combinedClickable(
                                        onClick = {
                                            if (isSong) {
                                                onPlaySong(item, playableSongs.ifEmpty { detail.tracks })
                                            } else {
                                                onOpenSubBrowse(item.title, item.browseId, item.params)
                                            }
                                        },
                                        onLongClick = { if (isSong) menuOpen = true }
                                    )
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    ArtworkImage(
                                        artworkUri = item.thumbnailUrl ?: detail.thumbnailUrl,
                                        contentDescription = item.title,
                                        modifier = Modifier
                                            .size(50.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (isSong) {
                                                val videoAvailable = if (item.sourceBadge.equals("Y", ignoreCase = true)) {
                                                    resolveItemVideoAvailable(item, LocalTrackVideoAvailability.current)
                                                } else {
                                                    null
                                                }
                                                OnlineSourceBadge(
                                                    badge = item.sourceBadge,
                                                    compact = true,
                                                    videoAvailable = videoAvailable
                                                )
                                            }
                                            Text(
                                                text = buildString {
                                                    append(item.primaryArtistName)
                                                    if (!item.durationText.isNullOrBlank()) {
                                                        append(" • ${item.durationText}")
                                                    }
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    if (isSong) {
                                        val isLiked = item.trackId in likedTrackIds
                                        IconButton(
                                            onClick = { onToggleLike(item) },
                                            modifier = Modifier.testTag("detail_like_${item.id}")
                                        ) {
                                            Icon(
                                                imageVector = if (isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                                                contentDescription = stringResource(
                                                    if (isLiked) R.string.cd_unlike_track else R.string.cd_like_track,
                                                    item.title
                                                ),
                                                tint = if (isLiked) {
                                                    MaterialTheme.colorScheme.primary
                                                } else {
                                                    MaterialTheme.colorScheme.onSurfaceVariant
                                                }
                                            )
                                        }
                                        Box {
                                            IconButton(onClick = { menuOpen = true }) {
                                                Icon(Icons.Filled.MoreVert, contentDescription = "Song options")
                                            }
                                            SongActionDropdownMenu(
                                                expanded = menuOpen,
                                                item = item,
                                                downloadStatus = itemDownloadStatus,
                                                onDismiss = { menuOpen = false },
                                                onPlayNext = { onPlayNext(item) },
                                                onAddToQueue = { onAddToQueue(item) },
                                                onToggleLike = { onToggleLike(item) },
                                                onDownload = { onDownload(item) },
                                                onGoToAlbum = {
                                                    item.albumBrowseId?.let { ab ->
                                                        onOpenSubBrowse(item.albumName ?: item.title, ab, null)
                                                    }
                                                },
                                                onGoToArtist = {
                                                    item.primaryArtistBrowseId?.let { ar ->
                                                        onOpenSubBrowse(item.primaryArtistName, ar, null)
                                                    }
                                                },
                                                onShare = { shareSong(item) }
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        items(detail.subShelves, key = { "sub_${it.id}" }) { sub ->
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = sub.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    modifier = Modifier.padding(horizontal = 16.dp)
                                )
                                LazyRow(
                                    contentPadding = PaddingValues(horizontal = 16.dp),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    items(sub.items, key = { "subitem_${it.id}" }) { subItem ->
                                        Card(
                                            colors = CardDefaults.cardColors(
                                                containerColor = Color.Transparent,
                                                contentColor = MaterialTheme.colorScheme.onSurface
                                            ),
                                            shape = RoundedCornerShape(14.dp),
                                            modifier = Modifier
                                                .width(140.dp)
                                                .combinedClickable(
                                                    onClick = {
                                                        if (!subItem.videoId.isNullOrBlank()) {
                                                            onPlaySong(subItem, sub.items)
                                                        } else {
                                                            onOpenSubBrowse(subItem.title, subItem.browseId, subItem.params)
                                                        }
                                                    }
                                                )
                                        ) {
                                            Column(modifier = Modifier.padding(8.dp)) {
                                                ArtworkImage(
                                                    artworkUri = subItem.thumbnailUrl,
                                                    contentDescription = subItem.title,
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .height(120.dp)
                                                        .clip(RoundedCornerShape(10.dp))
                                                )
                                                Spacer(Modifier.height(6.dp))
                                                Text(subItem.title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                Text(
                                                    subItem.subtitle.ifBlank { subItem.primaryArtistName },
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (state.isLoadingMore) {
                            item(key = "detail_loading_more") {
                                Box(
                                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                                }
                            }
                        }
                    }
                }

                BrowseDetailUiState.Hidden -> Unit
            }
        }
    }
}
