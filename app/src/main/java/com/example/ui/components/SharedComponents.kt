@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.example.ui.components

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import coil.request.ImageRequest
import com.example.R
import com.example.data.model.AudioPipelineState
import com.example.data.model.DownloadStatus
import com.example.data.model.HomeShelfItem
import com.example.data.model.QualityBadge
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.data.repository.LyricsEngine
import com.example.data.repository.OnlineArtworkResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }
val LocalTrackVideoAvailability = compositionLocalOf<Map<String, Boolean>> { emptyMap() }

fun resolveTrackVideoAvailable(track: Track, availabilityMap: Map<String, Boolean>): Boolean {
    val vid = when {
        track.uri.startsWith("ytm://play/") -> track.uri.removePrefix("ytm://play/")
        track.id.startsWith("ytm_") -> track.id.removePrefix("ytm_")
        track.uri.contains("/streams/") -> track.uri.substringAfterLast("/streams/")
        else -> null
    }?.trim()?.takeIf { it.isNotBlank() }
    val key = vid ?: track.id
    availabilityMap[key]?.let { return it }
    return track.hasDirectVideoContainer || track.hasDirectPlayableVideoUrl
}

fun resolveItemVideoAvailable(item: HomeShelfItem, availabilityMap: Map<String, Boolean>): Boolean {
    val vid = item.videoId?.removePrefix("ytm_")?.trim()?.takeIf { it.isNotBlank() }
    if (vid != null) {
        availabilityMap[vid]?.let { return it }
    }
    return item.hasVideo == true
}

@Composable
fun Modifier.sharedArtworkBounds(
    sharedKey: String?,
    clipShape: Shape
): Modifier {
    if (sharedKey.isNullOrBlank()) return this
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    val visScope = LocalAnimatedVisibilityScope.current ?: return this
    return with(sharedScope) {
        this@sharedArtworkBounds.sharedBounds(
            sharedContentState = rememberSharedContentState(key = sharedKey),
            animatedVisibilityScope = visScope,
            boundsTransform = { _, _ ->
                spring(
                    dampingRatio = 0.86f,
                    stiffness = Spring.StiffnessMediumLow
                )
            },
            clipInOverlayDuringTransition = OverlayClip(clipShape)
        )
    }
}

private fun findCachedArtworkKey(
    context: Context,
    rawUri: String,
    hdUri: String?
): Pair<MemoryCache.Key, Boolean>? {
    val memCache = context.imageLoader.memoryCache ?: return null
    var rawMatch: MemoryCache.Key? = null
    for (k in memCache.keys) {
        val keyStr = k.key
        if (hdUri != null && keyStr == hdUri) return k to true
        if (rawMatch == null && keyStr == rawUri) {
            rawMatch = k
        }
    }
    return rawMatch?.let { it to false }
}

@Composable
fun ArtworkImage(
    artworkUri: String?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    fallbackIndex: Int = 0,
    usePlaceholder: Boolean = true,
    targetSizePx: Int? = null,
    preferHd: Boolean = false,
    enableCrossfade: Boolean = true
) {
    val context = LocalContext.current
    val fallbackRes = if (fallbackIndex % 2 == 0) {
        R.drawable.img_album_placeholder_1_1796923415371
    } else {
        R.drawable.img_album_placeholder_2_1796923415905
    }

    if (artworkUri.isNullOrBlank()) {
        Image(
            painter = painterResource(id = fallbackRes),
            contentDescription = contentDescription,
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        val hdUri = remember(artworkUri, preferHd) {
            if (preferHd) OnlineArtworkResolver.upgradeArtworkUrlForHd(artworkUri) ?: artworkUri else artworkUri
        }
        val shouldProgressiveUpgrade = preferHd && hdUri != artworkUri
        val cachedHit = remember(artworkUri, hdUri, preferHd) {
            findCachedArtworkKey(context, artworkUri, if (preferHd) hdUri else null)
        }
        val hdAlreadyInMemory = cachedHit?.second == true
        val placeholderKey = cachedHit?.first

        if (!shouldProgressiveUpgrade || hdAlreadyInMemory) {
            val requestUri = if (preferHd) hdUri else artworkUri
            val request = remember(requestUri, targetSizePx, preferHd, enableCrossfade, placeholderKey) {
                ImageRequest.Builder(context)
                    .data(requestUri)
                    .allowRgb565(true)
                    .apply {
                        if (placeholderKey != null) {
                            placeholderMemoryCacheKey(placeholderKey)
                        }
                        when {
                            targetSizePx != null && targetSizePx > 0 -> {
                                size(targetSizePx, targetSizePx)
                                precision(coil.size.Precision.INEXACT)
                            }
                            preferHd -> {
                                size(1440, 1440)
                                precision(coil.size.Precision.INEXACT)
                            }
                            else -> precision(coil.size.Precision.INEXACT)
                        }
                        if (enableCrossfade && placeholderKey == null) crossfade(120) else crossfade(false)
                    }
                    .build()
            }
            var fallbackToRaw by remember(artworkUri, requestUri) { mutableStateOf(false) }
            val effectiveRequest = remember(request, fallbackToRaw, artworkUri) {
                if (fallbackToRaw && requestUri != artworkUri) {
                    ImageRequest.Builder(context)
                        .data(artworkUri)
                        .allowRgb565(true)
                        .precision(coil.size.Precision.INEXACT)
                        .crossfade(false)
                        .build()
                } else {
                    request
                }
            }
            AsyncImage(
                model = effectiveRequest,
                contentDescription = contentDescription,
                placeholder = if (usePlaceholder) painterResource(id = fallbackRes) else null,
                error = painterResource(id = fallbackRes),
                onError = {
                    if (preferHd && !fallbackToRaw && requestUri != artworkUri) {
                        fallbackToRaw = true
                    }
                },
                filterQuality = if (preferHd) FilterQuality.High else FilterQuality.Low,
                contentScale = ContentScale.Crop,
                modifier = modifier
            )
        } else {
            // Progressive HD upgrade: render the cached fast URL immediately on frame 1
            // underneath, and seamlessly layer the HD URL on top once it loads. If HD
            // fails (e.g. YouTube maxresdefault.jpg 404), the working cover stays intact.
            var hdLoaded by remember(artworkUri, hdUri) { mutableStateOf(false) }
            var hdFailed by remember(artworkUri, hdUri) { mutableStateOf(false) }
            val basePlaceholderKey = remember(artworkUri) {
                findCachedArtworkKey(context, artworkUri, null)?.first
            }
            val baseRequest = remember(artworkUri, targetSizePx, basePlaceholderKey) {
                ImageRequest.Builder(context)
                    .data(artworkUri)
                    .allowRgb565(true)
                    .apply {
                        if (basePlaceholderKey != null) {
                            placeholderMemoryCacheKey(basePlaceholderKey)
                        }
                        if (targetSizePx != null && targetSizePx > 0) {
                            size(targetSizePx, targetSizePx)
                        }
                        precision(coil.size.Precision.INEXACT)
                        crossfade(false)
                    }
                    .build()
            }
            val hdRequest = remember(hdUri, targetSizePx) {
                ImageRequest.Builder(context)
                    .data(hdUri)
                    .allowRgb565(true)
                    .apply {
                        if (targetSizePx != null && targetSizePx > 0) {
                            size(targetSizePx, targetSizePx)
                        } else {
                            size(1440, 1440)
                        }
                        precision(coil.size.Precision.INEXACT)
                        crossfade(false)
                    }
                    .build()
            }
            Box(modifier = modifier) {
                if (!hdLoaded) {
                    AsyncImage(
                        model = baseRequest,
                        contentDescription = contentDescription,
                        placeholder = if (usePlaceholder) painterResource(id = fallbackRes) else null,
                        error = painterResource(id = fallbackRes),
                        filterQuality = FilterQuality.Low,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                }
                if (!hdFailed) {
                    AsyncImage(
                        model = hdRequest,
                        contentDescription = if (hdLoaded) contentDescription else null,
                        onSuccess = { hdLoaded = true },
                        onError = { hdFailed = true },
                        filterQuality = FilterQuality.High,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.matchParentSize()
                    )
                }
            }
        }
    }
}

@Composable
fun ShimmerTrackSkeleton(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val alphaState = transition.animateFloat(
        initialValue = 0.25f,
        targetValue = 0.65f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "shimmer_alpha"
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = alphaState.value }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(52.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.65f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            )
            Spacer(Modifier.height(8.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.4f)
                    .height(10.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            )
        }
    }
}

@Composable
fun QualityBadgePill(
    badge: QualityBadge,
    fidelityScore: Int? = null,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (badge) {
        QualityBadge.BIT_PERFECT -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        QualityBadge.LOSSLESS_UPGRADED -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        QualityBadge.ORIGINAL_QUALITY -> MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.primary
        QualityBadge.ADAPTIVE_MIX -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(
        color = bg,
        shape = RoundedCornerShape(999.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Filled.GraphicEq,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(13.dp)
            )
            Text(
                text = if (fidelityScore != null) "${badge.label} • $fidelityScore" else badge.label,
                style = MaterialTheme.typography.labelMedium,
                color = fg
            )
        }
    }
}

@Composable
fun MediaTypeEmojiBadge(
    videoAvailable: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onArtwork: Boolean = false,
    tag: String = if (videoAvailable) "media_badge_video" else "media_badge_audio"
) {
    val emoji = if (videoAvailable) "🎬" else "🎶"
    val cdText = stringResource(
        if (videoAvailable) R.string.cd_source_video_available else R.string.cd_source_audio_only
    )
    val emojiSize = if (compact) 12.sp else 14.sp
    if (onArtwork) {
        Surface(
            color = Color.Black.copy(alpha = 0.56f),
            shape = RoundedCornerShape(if (compact) 5.dp else 6.dp),
            modifier = modifier
                .semantics { contentDescription = cdText }
                .testTag(tag)
        ) {
            Text(
                text = emoji,
                fontSize = emojiSize,
                lineHeight = emojiSize,
                modifier = Modifier.padding(
                    horizontal = if (compact) 3.dp else 4.dp,
                    vertical = if (compact) 1.5.dp else 2.dp
                )
            )
        }
    } else {
        Text(
            text = emoji,
            fontSize = emojiSize,
            lineHeight = emojiSize,
            modifier = modifier
                .semantics { contentDescription = cdText }
                .testTag(tag)
        )
    }
}

@Composable
fun OnlineSourceBadge(
    badge: String,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    videoAvailable: Boolean? = null,
    onArtwork: Boolean = false
) {
    val label = badge.uppercase()
    if (label == "Y") {
        MediaTypeEmojiBadge(
            videoAvailable = videoAvailable == true,
            modifier = modifier,
            compact = compact,
            onArtwork = onArtwork,
            tag = "source_badge_y"
        )
        return
    }
    val bgColor = when (label) {
        "IA" -> Color(0xFF9A5B13)
        "JAM" -> Color(0xFF0F766E)
        "SUB" -> Color(0xFF3730A3)
        "JF" -> Color(0xFF6D28D9)
        "OPEN", "O" -> Color(0xFF0E7490)
        else -> Color(0xFF334155)
    }
    val borderColor = Color.White.copy(alpha = 0.35f)
    Surface(
        color = bgColor,
        contentColor = Color.White,
        shape = RoundedCornerShape(if (compact) 4.dp else 5.dp),
        border = BorderStroke(0.75.dp, borderColor),
        modifier = modifier.testTag("source_badge_${label.lowercase()}")
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(
                fontWeight = FontWeight.ExtraBold,
                fontSize = if (compact) 9.sp else 10.sp,
                lineHeight = if (compact) 10.sp else 12.sp
            ),
            color = Color.White,
            modifier = Modifier.padding(
                horizontal = if (compact) 4.dp else 5.dp,
                vertical = if (compact) 1.dp else 1.5.dp
            )
        )
    }
}

@Composable
fun TrackRowItem(
    track: Track,
    isCurrent: Boolean,
    sharedKey: String? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onSelectToggle: () -> Unit = {},
    onPlay: () -> Unit,
    onToggleLike: () -> Unit,
    onPlayNext: () -> Unit,
    onAddToQueue: () -> Unit,
    onDownload: () -> Unit,
    onEditTags: () -> Unit,
    onHide: () -> Unit,
    onAddToPlaylist: () -> Unit,
    onStartRadio: (() -> Unit)? = null,
    onChangeArtwork: (() -> Unit)? = null,
    onRemoveFromLibrary: (() -> Unit)? = null,
    onDeleteFromDevice: (() -> Unit)? = null,
    onOpenAlbum: (() -> Unit)? = null,
    onOpenArtist: (() -> Unit)? = null,
    onOpenFolder: (() -> Unit)? = null,
    showSongInfo: Boolean = true,
    downloadStatus: DownloadStatus? = null,
    showQuickDownload: Boolean = false,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var showSongInfoDialog by remember { mutableStateOf(false) }

    val canDownload = remember(track.id, track.uri, track.sourceType) {
        track.sourceType != com.example.data.model.SourceType.LOCAL && !isTrackDeletableFromMobile(track)
    }
    val effectiveShowQuickDownload = showQuickDownload && canDownload

    Surface(
        color = if (isCurrent) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surface.copy(alpha = 0.0f)
        },
        contentColor = MaterialTheme.colorScheme.onSurface,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .clickable {
                if (isSelectionMode) onSelectToggle() else onPlay()
            }
            .testTag("track_row_${track.id}")
    ) {
        Row(
            modifier = Modifier
                .padding(start = 12.dp, end = if (effectiveShowQuickDownload && !isSelectionMode) 2.dp else 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isSelectionMode) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onSelectToggle() }
                )
            }
            ArtworkImage(
                artworkUri = track.artworkUri,
                contentDescription = "${track.title} artwork",
                fallbackIndex = track.title.hashCode(),
                targetSizePx = 160,
                enableCrossfade = false,
                modifier = Modifier
                    .size(52.dp)
                    .sharedArtworkBounds(sharedKey = sharedKey, clipShape = RoundedCornerShape(10.dp))
                    .clip(RoundedCornerShape(10.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${track.artist} • ${track.album}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val sourceBadge = track.onlineSourceBadge
                    if (sourceBadge == null) {
                        MediaTypeEmojiBadge(
                            videoAvailable = resolveTrackVideoAvailable(track, LocalTrackVideoAvailability.current)
                        )
                    } else {
                        val videoAvailable = if (sourceBadge.equals("Y", ignoreCase = true)) {
                            resolveTrackVideoAvailable(track, LocalTrackVideoAvailability.current)
                        } else {
                            null
                        }
                        OnlineSourceBadge(
                            badge = sourceBadge,
                            videoAvailable = videoAvailable
                        )
                    }
                    Surface(
                        color = if (track.isHiRes) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        },
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text(
                            text = if (track.isHiRes) "HI-RES • ${track.formatBadge}" else track.formatBadge,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (track.isHiRes) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                    if (!track.upgradeFlacUri.isNullOrBlank()) {
                        Text(
                            text = "FLAC Ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (effectiveShowQuickDownload && !isSelectionMode) {
                IconButton(
                    onClick = onDownload,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("track_row_download_${track.id}")
                ) {
                    when (downloadStatus) {
                        DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        DownloadStatus.COMPLETED -> {
                            Icon(
                                imageVector = Icons.Filled.DownloadDone,
                                contentDescription = stringResource(R.string.cd_downloaded_track, track.title),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                        else -> {
                            Icon(
                                imageVector = Icons.Outlined.Download,
                                contentDescription = stringResource(R.string.cd_download_track, track.title),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            val isOnlineTrack = track.isResolvableOnlineTrack || track.sourceType != SourceType.LOCAL
            IconButton(
                onClick = onToggleLike,
                modifier = Modifier.minimumInteractiveComponentSize()
            ) {
                Icon(
                    imageVector = if (isOnlineTrack) {
                        if (track.isLiked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp
                    } else {
                        if (track.isLiked) Icons.Filled.Favorite else Icons.Outlined.FavoriteBorder
                    },
                    contentDescription = if (isOnlineTrack) "Toggle like" else "Toggle favorite",
                    tint = if (track.isLiked) {
                        if (isOnlineTrack) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }

            Box {
                IconButton(
                    onClick = { menuExpanded = true },
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Filled.MoreVert,
                        contentDescription = "Track options"
                    )
                }
                LiquidGlassDropdownMenu(
                    expanded = menuExpanded,
                    onDismissRequest = { menuExpanded = false }
                ) {
                    val dividerColor = LocalContentColor.current.copy(alpha = 0.12f)
                    val folderDisplay = remember(track.folderPath, track.uri) {
                        resolveFolderDisplayName(track)
                    }
                    val canDeleteFromDevice = onDeleteFromDevice != null && isTrackDeletableFromMobile(track)

                    LiquidGlassDropdownMenuItem(
                        text = { Text("Add to playlist") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null) },
                        onClick = { menuExpanded = false; onAddToPlaylist() }
                    )

                    HorizontalDivider(
                        color = dividerColor,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )

                    if (onStartRadio != null) {
                        LiquidGlassDropdownMenuItem(
                            text = { Text("Start radio") },
                            leadingIcon = { Icon(Icons.Filled.Radio, contentDescription = null) },
                            onClick = { menuExpanded = false; onStartRadio() }
                        )
                    }
                    LiquidGlassDropdownMenuItem(
                        text = { Text("Play next") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.PlaylistPlay, contentDescription = null) },
                        onClick = { menuExpanded = false; onPlayNext() }
                    )
                    LiquidGlassDropdownMenuItem(
                        text = { Text("Add to queue") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null) },
                        onClick = { menuExpanded = false; onAddToQueue() }
                    )
                    if (canDownload) {
                        val downloadLabel = when (downloadStatus) {
                            DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> "Downloading…"
                            DownloadStatus.COMPLETED -> "Download again"
                            else -> "Download"
                        }
                        LiquidGlassDropdownMenuItem(
                            text = { Text(downloadLabel) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (downloadStatus == DownloadStatus.COMPLETED) Icons.Filled.DownloadDone else Icons.Filled.Download,
                                    contentDescription = null
                                )
                            },
                            onClick = { menuExpanded = false; onDownload() }
                        )
                    }
                    LiquidGlassDropdownMenuItem(
                        text = { Text("Edit tags") },
                        leadingIcon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                        onClick = { menuExpanded = false; onEditTags() }
                    )
                    if (onChangeArtwork != null) {
                        LiquidGlassDropdownMenuItem(
                            text = { Text("Change artwork") },
                            leadingIcon = { Icon(Icons.Filled.Image, contentDescription = null) },
                            onClick = { menuExpanded = false; onChangeArtwork() }
                        )
                    }
                    if (onRemoveFromLibrary != null) {
                        LiquidGlassDropdownMenuItem(
                            text = { Text("Remove from library") },
                            leadingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
                            onClick = { menuExpanded = false; onRemoveFromLibrary() }
                        )
                    } else {
                        LiquidGlassDropdownMenuItem(
                            text = { Text("Hide from library") },
                            leadingIcon = { Icon(Icons.Filled.DeleteOutline, contentDescription = null) },
                            onClick = { menuExpanded = false; onHide() }
                        )
                    }
                    if (canDeleteFromDevice) {
                        LiquidGlassDropdownMenuItem(
                            text = {
                                Text(
                                    "Delete from device",
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.DeleteForever,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = { menuExpanded = false; onDeleteFromDevice?.invoke() }
                        )
                    }

                    val hasNavigationSection =
                        (onOpenAlbum != null && track.album.isNotBlank()) ||
                            (onOpenArtist != null && track.artist.isNotBlank()) ||
                            (onOpenFolder != null && folderDisplay.isNotBlank()) ||
                            showSongInfo

                    if (hasNavigationSection) {
                        HorizontalDivider(
                            color = dividerColor,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                        )
                    }

                    if (onOpenAlbum != null && track.album.isNotBlank()) {
                        LiquidGlassDropdownMenuItem(
                            text = {
                                TrackMenuSubtitledLabel(title = "Open album", subtitle = track.album)
                            },
                            leadingIcon = { Icon(Icons.Filled.Album, contentDescription = null) },
                            onClick = { menuExpanded = false; onOpenAlbum() }
                        )
                    }
                    if (onOpenArtist != null && track.artist.isNotBlank()) {
                        LiquidGlassDropdownMenuItem(
                            text = {
                                TrackMenuSubtitledLabel(title = "Open artist", subtitle = track.artist)
                            },
                            leadingIcon = { Icon(Icons.Filled.Mic, contentDescription = null) },
                            onClick = { menuExpanded = false; onOpenArtist() }
                        )
                    }
                    if (onOpenFolder != null && folderDisplay.isNotBlank()) {
                        LiquidGlassDropdownMenuItem(
                            text = {
                                TrackMenuSubtitledLabel(title = "Open folder", subtitle = folderDisplay)
                            },
                            leadingIcon = { Icon(Icons.Filled.Folder, contentDescription = null) },
                            onClick = { menuExpanded = false; onOpenFolder() }
                        )
                    }
                    if (showSongInfo) {
                        LiquidGlassDropdownMenuItem(
                            text = { Text("Song Info") },
                            leadingIcon = { Icon(Icons.Filled.Info, contentDescription = null) },
                            onClick = { menuExpanded = false; showSongInfoDialog = true }
                        )
                    }
                }
            }
        }
    }

    if (showSongInfoDialog) {
        SongInfoDialog(
            track = track,
            onDismiss = { showSongInfoDialog = false },
            onEditTags = onEditTags
        )
    }
}

@Composable
private fun TrackMenuSubtitledLabel(title: String, subtitle: String) {
    Column {
        Text(
            text = title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = LocalContentColor.current.copy(alpha = 0.65f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun MiniPlayerBar(
    track: Track,
    isPlaying: Boolean,
    positionMs: Long = 0L,
    positionFlow: StateFlow<Long>? = null,
    durationMs: Long,
    pipelineState: AudioPipelineState,
    sharedKey: String? = null,
    onOpenNowPlaying: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onNext: () -> Unit,
    miniTranslationY: Float = 0f,
    miniAlpha: Float = 1f,
    miniTranslationYProvider: (() -> Float)? = null,
    miniAlphaProvider: (() -> Float)? = null,
    artworkAlphaProvider: (() -> Float)? = null,
    onArtworkBoundsMeasured: (Rect) -> Unit = {},
    onAnchorTopMeasured: (Float) -> Unit = {},
    onBeginDrag: () -> Unit = {},
    onDragDelta: (Float) -> Unit = {},
    onEndDrag: (Float) -> Unit = {},
    backdropLayer: GraphicsLayer? = null,
    backdropCoordsProvider: (() -> LayoutCoordinates?)? = null,
    reduceDynamicBlur: Boolean = false,
    reduceAnimation: Boolean = false,
    modifier: Modifier = Modifier
) {
    LiquidGlassMiniPlayer(
        track = track,
        isPlaying = isPlaying,
        positionMs = positionMs,
        positionFlow = positionFlow,
        durationMs = durationMs,
        pipelineState = pipelineState,
        sharedKey = sharedKey,
        onOpenNowPlaying = onOpenNowPlaying,
        onTogglePlayPause = onTogglePlayPause,
        onNext = onNext,
        miniTranslationY = miniTranslationY,
        miniAlpha = miniAlpha,
        miniTranslationYProvider = miniTranslationYProvider,
        miniAlphaProvider = miniAlphaProvider,
        artworkAlphaProvider = artworkAlphaProvider,
        onArtworkBoundsMeasured = onArtworkBoundsMeasured,
        onAnchorTopMeasured = onAnchorTopMeasured,
        onBeginDrag = onBeginDrag,
        onDragDelta = onDragDelta,
        onEndDrag = onEndDrag,
        backdropLayer = backdropLayer,
        backdropCoordsProvider = backdropCoordsProvider,
        reduceDynamicBlur = reduceDynamicBlur,
        reduceAnimation = reduceAnimation,
        modifier = modifier
    )
}

fun computeMorphCornerRadiusPx(
    progress: Float,
    miniCornerPx: Float,
    targetSlot: ArtworkVisualSlot,
    boxWidthPx: Float,
    boxHeightPx: Float
): Float {
    val t = progress.coerceIn(0f, 1f)
    val minDim = minOf(boxWidthPx, boxHeightPx).coerceAtLeast(1f)
    return when (targetSlot.cutShape) {
        ArtworkCutShape.RECTANGLE -> (miniCornerPx * (1f - t)).coerceAtLeast(0f)
        ArtworkCutShape.ROUNDED_RECT -> (miniCornerPx + (targetSlot.cornerRadiusPx - miniCornerPx) * t).coerceAtLeast(0f)
        ArtworkCutShape.CIRCLE -> {
            val circleRadius = minDim * 0.5f
            (miniCornerPx + (circleRadius - miniCornerPx) * t).coerceIn(0f, circleRadius)
        }
        ArtworkCutShape.POSTER_ARCH -> (miniCornerPx * (1f - t)).coerceAtLeast(0f)
    }
}

data class PosterArchCutGeometry(
    val cornerRadiusPx: Float,
    val leftY: Float,
    val rightY: Float,
    val controlX: Float,
    val controlY: Float
)

fun computePosterArchCutGeometry(
    progress: Float,
    miniCornerPx: Float,
    targetSlot: ArtworkVisualSlot,
    boxWidthPx: Float,
    boxHeightPx: Float
): PosterArchCutGeometry {
    val t = progress.coerceIn(0f, 1f)
    val w = boxWidthPx.coerceAtLeast(1f)
    val h = boxHeightPx.coerceAtLeast(1f)
    val r = (miniCornerPx * (1f - t)).coerceIn(0f, minOf(w, h) * 0.5f)
    val leftY = (h - targetSlot.posterLeftLiftPx * t).coerceIn(r, h)
    val rightY = (h - targetSlot.posterRightLiftPx * t).coerceIn(r, h)
    val dip = targetSlot.posterDipPx * t
    val ctrlX = w * 0.48f
    val ctrlY = ((leftY + rightY) * 0.5f + dip).coerceAtMost(h)
    return PosterArchCutGeometry(
        cornerRadiusPx = r,
        leftY = leftY,
        rightY = rightY,
        controlX = ctrlX,
        controlY = ctrlY
    )
}

data class MorphingArtworkCutShape(
    val progress: Float,
    val miniCornerPx: Float,
    val targetSlot: ArtworkVisualSlot
) : Shape {
    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density
    ): Outline {
        val t = progress.coerceIn(0f, 1f)
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)

        return when (targetSlot.cutShape) {
            ArtworkCutShape.RECTANGLE,
            ArtworkCutShape.ROUNDED_RECT,
            ArtworkCutShape.CIRCLE -> {
                val r = computeMorphCornerRadiusPx(t, miniCornerPx, targetSlot, w, h)
                if (r <= 0.5f) {
                    Outline.Rectangle(Rect(0f, 0f, w, h))
                } else {
                    Outline.Rounded(RoundRect(0f, 0f, w, h, r, r))
                }
            }

            ArtworkCutShape.POSTER_ARCH -> {
                val arch = computePosterArchCutGeometry(t, miniCornerPx, targetSlot, w, h)
                val r = arch.cornerRadiusPx
                val leftY = arch.leftY
                val rightY = arch.rightY
                val ctrlX = arch.controlX
                val ctrlY = arch.controlY
                val path = Path().apply {
                    if (r > 0.5f) {
                        moveTo(r, 0f)
                        lineTo(w - r, 0f)
                        quadraticTo(w, 0f, w, r)
                    } else {
                        moveTo(0f, 0f)
                        lineTo(w, 0f)
                    }
                    if (r > 0.5f) {
                        lineTo(w, (rightY - r).coerceAtLeast(r))
                        quadraticTo(w, rightY, (w - r).coerceAtLeast(0f), rightY)
                        quadraticTo(ctrlX, ctrlY, r.coerceAtMost(w), leftY)
                        quadraticTo(0f, leftY, 0f, (leftY - r).coerceAtLeast(r))
                    } else {
                        lineTo(w, rightY)
                        quadraticTo(ctrlX, ctrlY, 0f, leftY)
                    }
                    if (r > 0.5f) {
                        lineTo(0f, r)
                        quadraticTo(0f, 0f, r, 0f)
                    }
                    close()
                }
                Outline.Generic(path)
            }
        }
    }
}

@Composable
fun FloatingMorphingArtworkOverlay(
    track: Track,
    fromSlotProvider: () -> ArtworkVisualSlot?,
    toSlotProvider: () -> ArtworkVisualSlot?,
    progressProvider: () -> Float,
    alphaProvider: () -> Float,
    miniCornerPx: Float,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
    ) {
        ArtworkImage(
            artworkUri = track.artworkUri,
            contentDescription = "${track.title} artwork transition",
            fallbackIndex = track.title.hashCode(),
            usePlaceholder = true,
            preferHd = true,
            modifier = Modifier
                .layout { measurable, _ ->
                    val from = fromSlotProvider()
                    val to = toSlotProvider()
                    if (from == null || to == null || alphaProvider() <= 0.001f) {
                        val empty = measurable.measure(Constraints.fixed(0, 0))
                        layout(0, 0) { empty.placeRelative(0, 0) }
                    } else {
                        val rect = lerpArtworkSlotRect(from, to, progressProvider())
                        val w = rect.widthPx.roundToInt().coerceAtLeast(1)
                        val h = rect.heightPx.roundToInt().coerceAtLeast(1)
                        val placeable = measurable.measure(Constraints.fixed(w, h))
                        layout(0, 0) {
                            placeable.placeRelative(
                                x = rect.leftPx.roundToInt(),
                                y = rect.topPx.roundToInt()
                            )
                        }
                    }
                }
                .graphicsLayer {
                    val from = fromSlotProvider()
                    val to = toSlotProvider()
                    val alphaNow = alphaProvider().coerceIn(0f, 1f)
                    if (from == null || to == null || alphaNow <= 0.001f) {
                        alpha = 0f
                    } else {
                        alpha = alphaNow
                        shape = MorphingArtworkCutShape(
                            progress = progressProvider(),
                            miniCornerPx = miniCornerPx,
                            targetSlot = to
                        )
                        clip = true
                    }
                }
        )
    }
}

@Composable
private fun MiniPlayerProgressBar(
    positionFlow: StateFlow<Long>?,
    fallbackPositionMs: Long,
    durationMs: Long
) {
    val livePosMs = if (positionFlow != null) {
        positionFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackPositionMs
    }
    val progress = if (durationMs > 0) (livePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier
            .fillMaxWidth()
            .height(2.5.dp),
        color = MaterialTheme.colorScheme.primary,
        trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)
    )
}

fun formatDuration(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}

@Composable
fun TagEditorDialog(
    track: Track,
    onLoadEditableLyrics: suspend (Track) -> String,
    onFormatLrcForExport: (String, Long) -> String,
    onSaveLyrics: (Track, String) -> Unit,
    onRemoveOnlineLyrics: ((Track) -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (String, String, String, String, Int, String, Int) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var title by remember(track.id) { mutableStateOf(track.title) }
    var artist by remember(track.id) { mutableStateOf(track.artist) }
    var albumArtist by remember(track.id) { mutableStateOf(track.albumArtist) }
    var album by remember(track.id) { mutableStateOf(track.album) }
    var trackNum by remember(track.id) { mutableStateOf(track.trackNumber.toString()) }
    var genre by remember(track.id) { mutableStateOf(track.genre) }
    var year by remember(track.id) { mutableStateOf(track.year.toString()) }

    var lyricsText by remember(track.id) { mutableStateOf("") }
    var lyricsTouched by remember(track.id) { mutableStateOf(false) }
    var ignoreInitialLyricsLoad by remember(track.id) { mutableStateOf(false) }
    var isLoadingLyrics by remember(track.id) { mutableStateOf(true) }
    var lrcStatusNote by remember(track.id) { mutableStateOf<String?>(null) }

    LaunchedEffect(track.id) {
        isLoadingLyrics = true
        val loaded = runCatching { onLoadEditableLyrics(track) }.getOrDefault("")
        if (!lyricsTouched && !ignoreInitialLyricsLoad) {
            lyricsText = loaded
        }
        isLoadingLyrics = false
    }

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
                        lyricsText = text
                        lyricsTouched = true
                        ignoreInitialLyricsLoad = true
                        val lineCount = text.lines().count { it.isNotBlank() }
                        lrcStatusNote = "Imported .lrc ($lineCount lines) — tap Save Tags to apply"
                    } else {
                        lrcStatusNote = "Selected .lrc file was empty"
                    }
                }.onFailure {
                    lrcStatusNote = "Could not read .lrc file"
                }
            }
        }
    }

    val exportLrcLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null) {
            val formatted = onFormatLrcForExport(lyricsText, track.durationMs)
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(formatted.toByteArray(Charsets.UTF_8))
                }
            }.onSuccess {
                lrcStatusNote = "Exported .lrc successfully"
            }.onFailure {
                lrcStatusNote = "Could not export .lrc file"
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit Embedded Tags") },
        text = {
            val dialogBoundsRegistry = remember { FocusedTextBoundsRegistry() }
            CompositionLocalProvider(LocalFocusedTextBoundsRegistry provides dialogBoundsRegistry) {
                Column(
                    modifier = Modifier
                        .autoDismissKeyboardOnTapOutside(dialogBoundsRegistry)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(value = title, onValueChange = { title = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth().trackFocusedInputBounds())
                    OutlinedTextField(value = artist, onValueChange = { artist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth().trackFocusedInputBounds())
                    OutlinedTextField(value = albumArtist, onValueChange = { albumArtist = it }, label = { Text("Album Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth().trackFocusedInputBounds())
                    OutlinedTextField(value = album, onValueChange = { album = it }, label = { Text("Album") }, singleLine = true, modifier = Modifier.fillMaxWidth().trackFocusedInputBounds())
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(value = trackNum, onValueChange = { trackNum = it }, label = { Text("Track #") }, modifier = Modifier.weight(1f).trackFocusedInputBounds(), singleLine = true)
                        OutlinedTextField(value = year, onValueChange = { year = it }, label = { Text("Year") }, modifier = Modifier.weight(1f).trackFocusedInputBounds(), singleLine = true)
                    }
                    OutlinedTextField(value = genre, onValueChange = { genre = it }, label = { Text("Genre") }, singleLine = true, modifier = Modifier.fillMaxWidth().trackFocusedInputBounds())

                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "Lyrics & .LRC",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    if (isLoadingLyrics) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { importLrcLauncher.launch(arrayOf("text/plain", "application/octet-stream", "*/*")) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("tag_import_lrc_btn")
                        ) {
                            Icon(Icons.Filled.UploadFile, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Import .LRC", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = {
                                val safeName = "${artist.ifBlank { track.artist }} - ${title.ifBlank { track.title }}"
                                    .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                                    .trim()
                                    .ifBlank { "lyrics" }
                                exportLrcLauncher.launch("$safeName.lrc")
                            },
                            enabled = lyricsText.isNotBlank(),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("tag_export_lrc_btn")
                        ) {
                            Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Export .LRC", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (onRemoveOnlineLyrics != null) {
                        OutlinedButton(
                            onClick = {
                                onRemoveOnlineLyrics(track)
                                lyricsText = ""
                                lyricsTouched = false
                                ignoreInitialLyricsLoad = true
                                lrcStatusNote = "Removed online lyrics — paste or import a .LRC, then tap Save Tags"
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("tag_remove_online_lyrics_btn")
                        ) {
                            Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Remove Online Lyrics", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    lrcStatusNote?.let { note ->
                        Text(
                            text = note,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.secondary
                        )
                    }
                    OutlinedTextField(
                        value = lyricsText,
                        onValueChange = {
                            lyricsText = it
                            lyricsTouched = true
                        },
                        label = { Text("Lyrics (.lrc or plain text)") },
                        placeholder = { Text("[00:12.34] Enter synced LRC or plain lyrics...") },
                        minLines = 5,
                        maxLines = 9,
                        modifier = Modifier
                            .fillMaxWidth()
                            .trackFocusedInputBounds()
                            .testTag("tag_lyrics_input")
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                if (lyricsTouched) {
                    onSaveLyrics(track, lyricsText)
                }
                onSave(
                    title,
                    artist,
                    albumArtist,
                    album,
                    trackNum.toIntOrNull() ?: track.trackNumber,
                    genre,
                    year.toIntOrNull() ?: track.year
                )
            }) { Text("Save Tags") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
