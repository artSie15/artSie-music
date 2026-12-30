package com.example.ui.screens

import android.app.Activity
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.LibraryAdd
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.FolderOff
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PersonOff
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.data.local.ExcludedTracksStore
import com.example.data.local.HiddenAlbumArtistRecord
import com.example.data.local.HiddenFolderRecord
import com.example.data.model.AudioCodec
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.data.model.LibraryFastScrollMode
import com.example.data.model.LibraryFolder
import com.example.data.model.Playlist
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LocalLiquidGlassEnabled
import com.example.ui.components.TagEditorDialog
import com.example.ui.components.TrackRowItem
import com.example.ui.components.autoDismissKeyboardOnTapOutside
import com.example.ui.components.executeDeleteFromMobile
import com.example.ui.components.isTrackDeletableFromMobile
import com.example.ui.components.resolveFolderDisplayName
import com.example.ui.components.trackFocusedInputBounds
import com.example.ui.theme.LocalThemePalette
import com.example.ui.viewmodel.CachedSongEntry
import com.example.ui.viewmodel.LibraryTab
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

data class LocalAudioFolderEntry(
    val path: String,
    val displayName: String,
    val tracks: List<Track>,
    val removableSafFolder: LibraryFolder? = null,
    val isAvailable: Boolean = true
)

private enum class LikedFavoriteFilter {
    BOTH,
    LIKED,
    FAVORITE
}

private enum class TracksContentFilter {
    BOTH,
    VIDEO
}

private enum class TracksSortOption(val labelRes: Int) {
    TITLE_ASC(R.string.tracks_sort_title_asc),
    TITLE_DESC(R.string.tracks_sort_title_desc),
    ARTIST_ASC(R.string.tracks_sort_artist_asc),
    ALBUM_ASC(R.string.tracks_sort_album_asc),
    RECENTLY_ADDED(R.string.tracks_sort_recent),
    DURATION_DESC(R.string.tracks_sort_duration),
    QUALITY_DESC(R.string.tracks_sort_quality)
}

private enum class AlbumArtistsSubTab {
    ARTISTS,
    PLAYLISTS,
    FOLDERS
}

/**
 * Groups local audio tracks by their actual device/SAF directory path so the Folders tab
 * displays every directory containing audio files, plus any user-added empty/unmounted SAF roots.
 */
fun buildLocalFolderEntries(
    tracks: List<Track>,
    registeredFolders: List<LibraryFolder>
): List<LocalAudioFolderEntry> {
    val safFolders = registeredFolders.filter { folder ->
        !folder.uri.startsWith("mediastore://") &&
            !folder.uri.startsWith("http://") &&
            !folder.uri.startsWith("https://")
    }
    val safByName = safFolders.associateBy { it.displayName.trim() }

    val localTracks = tracks.filter { track ->
        track.sourceType == SourceType.LOCAL || track.folderPath.isNotBlank()
    }

    val grouped = linkedMapOf<String, MutableList<Track>>()
    for (track in localTracks) {
        val rawPath = track.folderPath.trim().trimEnd('/')
        val resolvedPath = when {
            rawPath.isNotBlank() -> rawPath
            track.uri.startsWith("file://") -> {
                track.uri.removePrefix("file://").substringBeforeLast('/', "").ifBlank { "Device Music" }
            }
            else -> "Device Music"
        }
        grouped.getOrPut(resolvedPath) { mutableListOf() }.add(track)
    }

    val matchedSafUris = mutableSetOf<String>()
    val entries = grouped.entries.map { (path, folderTracks) ->
        val displayName = path.substringAfterLast('/').ifBlank { path }
        val matchedSaf = safByName[displayName]?.also { matchedSafUris.add(it.uri) }
        LocalAudioFolderEntry(
            path = path,
            displayName = displayName,
            tracks = folderTracks.sortedWith(compareBy<Track> { it.trackNumber }.thenBy { it.title.lowercase() }),
            removableSafFolder = matchedSaf,
            isAvailable = matchedSaf?.isAvailable ?: true
        )
    }.toMutableList()

    // Preserve empty or unmounted user-added SAF folders so they can still be browsed or removed
    for (saf in safFolders) {
        if (saf.uri !in matchedSafUris) {
            val existingSubfolderHasPrefix = entries.any {
                it.path == saf.displayName || it.path.startsWith("${saf.displayName}/")
            }
            if (!existingSubfolderHasPrefix || !saf.isAvailable) {
                entries.add(
                    LocalAudioFolderEntry(
                        path = saf.displayName,
                        displayName = saf.displayName,
                        tracks = emptyList(),
                        removableSafFolder = saf,
                        isAvailable = saf.isAvailable
                    )
                )
            }
        }
    }

    return entries.sortedWith(
        compareBy<LocalAudioFolderEntry> { it.displayName.lowercase() }.thenBy { it.path.lowercase() }
    )
}

private val KNOWN_VIDEO_EXTS = setOf("mp4", "m4v", "mkv", "mov", "3gp")

private fun String.hasVideoExtensionSuffix(): Boolean {
    val clean = substringBefore('?').substringBefore('#').lowercase()
    val ext = clean.substringAfterLast('/', "").substringAfterLast('.', "")
    return ext in KNOWN_VIDEO_EXTS
}

fun resolvePlayableDownloadedTrack(
    task: DownloadTask,
    knownTracks: List<Track>,
    meta: com.example.data.repository.DownloadTaskMeta? = null
): Track {
    val existing = knownTracks.firstOrNull { it.id == task.trackId }
    val metaUri = meta?.savedUri?.trim()?.takeIf { it.isNotBlank() }
    val metaFileExists = when {
        metaUri == null -> false
        metaUri.startsWith("file://") -> {
            val path = Uri.parse(metaUri).path
            !path.isNullOrBlank() && File(path).let { it.exists() && it.length() > 0L }
        }
        metaUri.startsWith("content://") -> true
        metaUri.startsWith("/") -> File(metaUri).let { it.exists() && it.length() > 0L }
        else -> false
    }
    val localDestFile = if (task.destinationPath.startsWith("/")) File(task.destinationPath) else null
    val resolvedUri = when {
        metaUri != null && metaFileExists -> {
            if (metaUri.startsWith("/")) Uri.fromFile(File(metaUri)).toString() else metaUri
        }
        task.destinationPath.startsWith("content://") -> task.destinationPath
        localDestFile != null && localDestFile.exists() -> Uri.fromFile(localDestFile).toString()
        existing != null -> existing.uri
        else -> task.sourceUri
    }
    val isRemoteUri = resolvedUri.startsWith("http") ||
        resolvedUri.startsWith("ytm://") ||
        resolvedUri.startsWith("ia://") ||
        resolvedUri.startsWith("jam://") ||
        resolvedUri.startsWith("sub://") ||
        resolvedUri.startsWith("jf://")
    val isVideoDownload = meta?.isVideo == true ||
        meta?.options?.isVideo == true ||
        (resolvedUri.startsWith("content://media/") && resolvedUri.contains("/video/")) ||
        resolvedUri.hasVideoExtensionSuffix() ||
        task.destinationPath.hasVideoExtensionSuffix() ||
        task.destinationPath.startsWith("Offline Videos/", ignoreCase = true) ||
        task.destinationPath.startsWith("Movies/", ignoreCase = true)
    val rawFileName = task.destinationPath.substringAfterLast('/')
    val resolvedFileName = when {
        rawFileName.hasVideoExtensionSuffix() -> rawFileName
        resolvedUri.hasVideoExtensionSuffix() -> resolvedUri.substringBefore('?').substringAfterLast('/')
        isVideoDownload -> {
            val ext = (meta?.options?.extensionOverride ?: "mp4").trimStart('.').lowercase()
                .takeIf { it in KNOWN_VIDEO_EXTS } ?: "mp4"
            val base = rawFileName.substringBeforeLast('.').ifBlank { task.title }
            "$base.$ext"
        }
        else -> rawFileName
    }
    val resolvedCodec = if (isVideoDownload) {
        AudioCodec.fromExtensionOrMime(resolvedFileName).takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.M4A
    } else {
        existing?.codec ?: AudioCodec.fromExtensionOrMime(resolvedFileName)
    }
    val baseTrack = existing ?: meta?.track
    return (baseTrack?.copy(
        id = if (isVideoDownload && !isRemoteUri && existing?.id?.startsWith("ytm_") == true) {
            "dlv_${existing.id.removePrefix("ytm_")}"
        } else {
            task.trackId
        },
        title = task.title.ifBlank { baseTrack.title },
        artist = task.artist.ifBlank { baseTrack.artist },
        albumArtist = task.albumArtist.ifBlank { baseTrack.albumArtist },
        album = task.album.ifBlank { baseTrack.album },
        uri = resolvedUri,
        fileName = resolvedFileName,
        folderPath = task.destinationPath.substringBeforeLast('/', baseTrack.folderPath),
        codec = resolvedCodec,
        videoStreamUrl = if (isVideoDownload && !isRemoteUri) resolvedUri else baseTrack.videoStreamUrl,
        sourceType = if (isRemoteUri) SourceType.STREAMING else SourceType.LOCAL
    )) ?: Track(
        id = task.trackId,
        title = task.title,
        artist = task.artist,
        albumArtist = task.albumArtist,
        album = task.album,
        uri = resolvedUri,
        fileName = resolvedFileName,
        folderPath = task.destinationPath.substringBeforeLast('/', ""),
        codec = resolvedCodec,
        videoStreamUrl = if (isVideoDownload && !isRemoteUri) resolvedUri else null,
        sourceType = if (isRemoteUri) SourceType.STREAMING else SourceType.LOCAL
    )
}

@Composable
fun LibraryScreen(
    tracks: List<Track>,
    likedTracks: List<Track>,
    hiddenTracks: List<Track>,
    hiddenFolders: List<HiddenFolderRecord> = emptyList(),
    hiddenAlbumArtists: List<HiddenAlbumArtistRecord> = emptyList(),
    folders: List<LibraryFolder>,
    playlists: List<Playlist>,
    playlistTracksMap: Map<String, List<Track>> = emptyMap(),
    downloads: List<DownloadTask>,
    downloadMetas: Map<String, com.example.data.repository.DownloadTaskMeta> = emptyMap(),
    selectedTrackIds: Set<String>,
    currentTrackId: String?,
    isScanning: Boolean,
    onPlayTrack: (Track, List<Track>, String) -> Unit,
    onShuffleTracks: (List<Track>) -> Unit = { list ->
        val shuffled = list.shuffled()
        shuffled.firstOrNull()?.let { first -> onPlayTrack(first, shuffled, "shuffle_${first.id}") }
    },
    onToggleLike: (Track) -> Unit,
    onMoveLiked: (String, Boolean) -> Unit,
    onReorderLikedTracks: (List<String>) -> Unit = {},
    onPlayNext: (Track) -> Unit,
    onAddToQueue: (Track) -> Unit,
    onDownload: (Track) -> Unit,
    onSaveTags: (Track, String, String, String, String, Int, String, Int) -> Unit,
    onLoadEditableLyrics: suspend (Track) -> String = { "" },
    onFormatLrcForExport: (String, Long) -> String = { raw, _ -> raw },
    onSaveTrackLyrics: (Track, String) -> Unit = { _, _ -> },
    onRemoveOnlineLyrics: ((Track) -> Unit)? = null,
    onHideTrack: (Track) -> Unit,
    onRestoreTrack: (Track) -> Unit,
    onDeleteTrack: (Track) -> Unit,
    onStartRadio: (Track) -> Unit = {},
    onChangeArtworkFromUri: (Track, Uri) -> Unit = { _, _ -> },
    onRemoveFromLibrary: (Track) -> Unit = onDeleteTrack,
    onFinalizeDeleteFromMobile: (Track) -> Unit = onDeleteTrack,
    onToggleSelection: (String) -> Unit,
    onInvertSelection: (List<Track>) -> Unit,
    onClearSelection: () -> Unit,
    onCreatePlaylist: (String, List<String>) -> Unit,
    onAddTrackToPlaylist: (String, String) -> Unit,
    onOpenPlaylist: (Playlist) -> Unit,
    onScanDevice: () -> Unit,
    onImportAudio: () -> Unit,
    onImportVideo: () -> Unit,
    onImportFolder: () -> Unit,
    onRemoveFolder: (LibraryFolder) -> Unit,
    onRemoveFolderAndTracks: (LocalAudioFolderEntry) -> Unit = { entry ->
        entry.removableSafFolder?.let(onRemoveFolder)
    },
    onRestoreHiddenFolder: (HiddenFolderRecord, List<Track>) -> Unit = { _, _ -> },
    onDeleteHiddenFolder: (HiddenFolderRecord, List<Track>) -> Unit = { _, _ -> },
    onHideAlbumArtist: (String, List<Track>) -> Unit = { _, _ -> },
    onRestoreHiddenAlbumArtist: (HiddenAlbumArtistRecord, List<Track>) -> Unit = { _, _ -> },
    onDeleteHiddenAlbumArtist: (HiddenAlbumArtistRecord, List<Track>) -> Unit = { _, _ -> },
    fastScrollMode: LibraryFastScrollMode = LibraryFastScrollMode.ALPHABET,
    showCachedSongsFolder: Boolean = false,
    cachedOnlineSongs: List<CachedSongEntry> = emptyList(),
    onRemoveCachedSong: (CachedSongEntry) -> Unit = {},
    onPauseDownload: (DownloadTask) -> Unit = {},
    onResumeDownload: (DownloadTask) -> Unit = {},
    onStopDownload: (DownloadTask) -> Unit = {},
    onRemoveDownload: (DownloadTask) -> Unit = {},
    onDeleteDownloadFromStorage: (DownloadTask, Track, String?) -> Unit = { dl, _, _ -> onRemoveDownload(dl) },
    requestedTab: LibraryTab? = null,
    requestedTabToken: Int = 0,
    playNextOnSwipe: Boolean = false,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(LibraryTab.TRACKS) }
    var tracksContentFilter by remember { mutableStateOf(TracksContentFilter.BOTH) }
    var tracksSortOption by remember { mutableStateOf(TracksSortOption.TITLE_ASC) }
    var showTracksSortMenu by remember { mutableStateOf(false) }
    var albumArtistsSubTab by remember { mutableStateOf(AlbumArtistsSubTab.ARTISTS) }
    var likedFavoriteFilter by remember { mutableStateOf(LikedFavoriteFilter.BOTH) }
    val tabsRowState = rememberLazyListState()
    var hiResOnly by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var editingTrack by remember { mutableStateOf<Track?>(null) }
    var playlistPickerTrack by remember { mutableStateOf<Track?>(null) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var openedFolderPath by remember { mutableStateOf<String?>(null) }
    var openedCachedFolder by remember { mutableStateOf(false) }
    LaunchedEffect(requestedTabToken) {
        if (requestedTabToken > 0 && requestedTab != null) {
            openedFolderPath = null
            openedCachedFolder = false
            activeTab = requestedTab
            val idx = LibraryTab.entries.indexOf(requestedTab)
            if (idx >= 0) {
                tabsRowState.animateScrollToItem(idx)
            }
        }
    }
    var artworkPickerTrack by remember { mutableStateOf<Track?>(null) }
    var removeLibraryConfirmTrack by remember { mutableStateOf<Track?>(null) }
    var deleteDeviceConfirmTrack by remember { mutableStateOf<Track?>(null) }
    var pendingSystemDeleteTrack by remember { mutableStateOf<Track?>(null) }
    var pendingFolderDeleteQueue by remember { mutableStateOf<List<Track>>(emptyList()) }
    var pendingFolderDeleteMeta by remember { mutableStateOf<Pair<HiddenFolderRecord, List<Track>>?>(null) }
    var pendingArtistDeleteMeta by remember { mutableStateOf<Pair<HiddenAlbumArtistRecord, List<Track>>?>(null) }
    var removeDownloadConfirmTarget by remember { mutableStateOf<Triple<DownloadTask, Track?, String?>?>(null) }
    var pendingSystemDeleteDownload by remember { mutableStateOf<Triple<DownloadTask, Track, String?>?>(null) }
    var openedGroupDialog by remember { mutableStateOf<Pair<String, List<Track>>?>(null) }
    var removeFolderConfirmEntry by remember { mutableStateOf<LocalAudioFolderEntry?>(null) }
    var showImportMenu by remember { mutableStateOf(false) }
    var expandedHiddenFolderKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var expandedHiddenArtistKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var deleteHiddenFolderConfirm by remember { mutableStateOf<Pair<HiddenFolderRecord, List<Track>>?>(null) }
    var deleteHiddenArtistConfirm by remember { mutableStateOf<Pair<HiddenAlbumArtistRecord, List<Track>>?>(null) }
    var deleteHiddenTrackConfirm by remember { mutableStateOf<Track?>(null) }

    val artworkPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        val target = artworkPickerTrack
        artworkPickerTrack = null
        if (uri != null && target != null) {
            onChangeArtworkFromUri(target, uri)
        }
    }

    val scope = rememberCoroutineScope()
    var pendingFolderDeleteAdvanceNonce by remember { mutableStateOf(0) }
    val deleteIntentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        val targetTrack = pendingSystemDeleteTrack
        pendingSystemDeleteTrack = null
        val targetDownload = pendingSystemDeleteDownload
        pendingSystemDeleteDownload = null
        if (result.resultCode == Activity.RESULT_OK) {
            if (targetTrack != null) {
                onFinalizeDeleteFromMobile(targetTrack)
            }
            if (targetDownload != null) {
                onDeleteDownloadFromStorage(targetDownload.first, targetDownload.second, targetDownload.third)
            }
            val meta = pendingFolderDeleteMeta
            val artistMeta = pendingArtistDeleteMeta
            if (meta != null || artistMeta != null) {
                if (pendingFolderDeleteQueue.isEmpty()) {
                    pendingFolderDeleteMeta = null
                    pendingArtistDeleteMeta = null
                    if (meta != null) onDeleteHiddenFolder(meta.first, meta.second)
                    if (artistMeta != null) onDeleteHiddenAlbumArtist(artistMeta.first, artistMeta.second)
                } else {
                    pendingFolderDeleteAdvanceNonce += 1
                }
            }
        } else {
            pendingFolderDeleteQueue = emptyList()
            pendingFolderDeleteMeta = null
            pendingArtistDeleteMeta = null
        }
    }

    LaunchedEffect(pendingFolderDeleteAdvanceNonce) {
        if (pendingFolderDeleteAdvanceNonce == 0) return@LaunchedEffect
        val meta = pendingFolderDeleteMeta
        val artistMeta = pendingArtistDeleteMeta
        if (meta == null && artistMeta == null) return@LaunchedEffect
        val remaining = pendingFolderDeleteQueue
        if (remaining.isEmpty()) {
            pendingFolderDeleteMeta = null
            pendingArtistDeleteMeta = null
            if (meta != null) onDeleteHiddenFolder(meta.first, meta.second)
            if (artistMeta != null) onDeleteHiddenAlbumArtist(artistMeta.first, artistMeta.second)
            return@LaunchedEffect
        }
        var awaitingNext = false
        var failedNext = false
        for ((idx, nextTrack) in remaining.withIndex()) {
            var paused = false
            executeDeleteFromMobile(
                context = context,
                track = nextTrack,
                onNeedIntentSender = { sender ->
                    paused = true
                    awaitingNext = true
                    pendingSystemDeleteTrack = nextTrack
                    pendingFolderDeleteQueue = remaining.drop(idx + 1)
                    deleteIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                },
                onDeleted = { onFinalizeDeleteFromMobile(nextTrack) },
                onFailed = { reason ->
                    failedNext = true
                    Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                }
            )
            if (paused) break
        }
        if (!awaitingNext) {
            pendingFolderDeleteQueue = emptyList()
            pendingFolderDeleteMeta = null
            pendingArtistDeleteMeta = null
            if (!failedNext) {
                if (meta != null) onDeleteHiddenFolder(meta.first, meta.second)
                if (artistMeta != null) onDeleteHiddenAlbumArtist(artistMeta.first, artistMeta.second)
            }
        }
    }

    val listState = rememberLazyListState()

    val audioTracks = remember(tracks) {
        tracks.filter { !it.hasDirectVideoContainer }
    }
    val videoTracks = remember(tracks) {
        tracks.filter { it.hasDirectVideoContainer }.sortedBy { it.title.lowercase() }
    }
    val displayedTracks = remember(tracks, videoTracks, tracksContentFilter, hiResOnly, tracksSortOption) {
        val base = when (tracksContentFilter) {
            TracksContentFilter.BOTH -> tracks
            TracksContentFilter.VIDEO -> videoTracks
        }
        val filtered = if (hiResOnly) base.filter { it.isHiRes } else base
        when (tracksSortOption) {
            TracksSortOption.TITLE_ASC -> filtered.sortedBy { it.title.lowercase() }
            TracksSortOption.TITLE_DESC -> filtered.sortedByDescending { it.title.lowercase() }
            TracksSortOption.ARTIST_ASC -> filtered.sortedWith(
                compareBy<Track> { it.artist.lowercase() }.thenBy { it.title.lowercase() }
            )
            TracksSortOption.ALBUM_ASC -> filtered.sortedWith(
                compareBy<Track> { it.album.lowercase() }.thenBy { it.trackNumber }.thenBy { it.title.lowercase() }
            )
            TracksSortOption.RECENTLY_ADDED -> filtered.sortedByDescending { it.addedAt }
            TracksSortOption.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
            TracksSortOption.QUALITY_DESC -> filtered.sortedWith(
                compareByDescending<Track> { it.isHiRes }
                    .thenByDescending { it.bitDepth }
                    .thenByDescending { it.sampleRateHz }
                    .thenByDescending { it.bitrateKbps }
                    .thenBy { it.title.lowercase() }
            )
        }
    }

    val localFolderEntries = remember(tracks, folders) {
        buildLocalFolderEntries(tracks = tracks, registeredFolders = folders)
    }
    val openFolderForTrack: (Track) -> Unit = { track ->
        val rawFolder = track.folderPath.trim().trimEnd('/')
        val folderName = resolveFolderDisplayName(track)
        val matched = localFolderEntries.firstOrNull { entry ->
            (rawFolder.isNotBlank() && entry.path.equals(rawFolder, ignoreCase = true)) ||
                (folderName.isNotBlank() && entry.displayName.equals(folderName, ignoreCase = true)) ||
                entry.tracks.any { it.id == track.id }
        }
        if (matched != null) {
            openedCachedFolder = false
            openedFolderPath = matched.path
            activeTab = LibraryTab.ALBUM_ARTISTS
            albumArtistsSubTab = AlbumArtistsSubTab.FOLDERS
        } else {
            Toast.makeText(context, "Folder not found in local library", Toast.LENGTH_SHORT).show()
        }
    }
    val openAlbumForTrack: (Track) -> Unit = { track ->
        val albumMatches = tracks.filter { it.album.equals(track.album, ignoreCase = true) }
            .sortedWith(compareBy<Track> { it.trackNumber }.thenBy { it.title.lowercase() })
        if (albumMatches.isNotEmpty()) {
            openedGroupDialog = "Album • ${track.album}" to albumMatches
        }
    }
    val openArtistForTrack: (Track) -> Unit = { track ->
        val artistMatches = tracks.filter { it.artist.equals(track.artist, ignoreCase = true) }
            .sortedBy { it.title.lowercase() }
        if (artistMatches.isNotEmpty()) {
            openedGroupDialog = "Artist • ${track.artist}" to artistMatches
        }
    }
    val openedFolder = remember(localFolderEntries, openedFolderPath) {
        openedFolderPath?.let { path -> localFolderEntries.firstOrNull { it.path == path } }
    }
    BackHandler(
        enabled = activeTab == LibraryTab.ALBUM_ARTISTS &&
            albumArtistsSubTab == AlbumArtistsSubTab.FOLDERS &&
            (openedFolder != null || openedCachedFolder)
    ) {
        openedFolderPath = null
        openedCachedFolder = false
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .testTag("library_screen")
    ) {
        // Header + Scan Controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Offline", style = MaterialTheme.typography.headlineMedium)
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onScanDevice,
                    enabled = !isScanning,
                    modifier = Modifier.testTag("scan_device_btn")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isScanning) "Scanning" else "Scan", maxLines = 1, softWrap = false)
                }
                Box {
                    OutlinedButton(
                        onClick = { showImportMenu = true },
                        modifier = Modifier.testTag("import_media_btn")
                    ) {
                        Icon(
                            Icons.Filled.LibraryAdd,
                            contentDescription = stringResource(R.string.offline_import_button_cd),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.offline_import_button),
                            maxLines = 1,
                            softWrap = false
                        )
                    }
                    DropdownMenu(
                        expanded = showImportMenu,
                        onDismissRequest = { showImportMenu = false }
                    ) {
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        stringResource(R.string.offline_import_audio_title),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        stringResource(R.string.offline_import_audio_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.AudioFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            onClick = {
                                showImportMenu = false
                                onImportAudio()
                            },
                            modifier = Modifier.testTag("import_audio_option")
                        )
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        stringResource(R.string.offline_import_video_title),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        stringResource(R.string.offline_import_video_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.VideoFile,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            onClick = {
                                showImportMenu = false
                                onImportVideo()
                            },
                            modifier = Modifier.testTag("import_video_option")
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        DropdownMenuItem(
                            text = {
                                Column {
                                    Text(
                                        stringResource(R.string.offline_import_folder_title),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        stringResource(R.string.offline_import_folder_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.CreateNewFolder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            },
                            onClick = {
                                showImportMenu = false
                                onImportFolder()
                            },
                            modifier = Modifier.testTag("import_folder_option")
                        )
                    }
                }
            }
        }

        // Tabs
        LazyRow(
            state = tabsRowState,
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibraryTab.entries) { tab ->
                val isSelected = activeTab == tab
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        activeTab = tab
                        if (tab != LibraryTab.ALBUM_ARTISTS) {
                            openedFolderPath = null
                            openedCachedFolder = false
                        }
                    },
                    label = {
                        Text(
                            text = tab.label,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    border = null,
                    modifier = Modifier.testTag("lib_tab_${tab.name.lowercase()}")
                )
            }
        }

        // Sub-toolbar for Tracks tab: Both / Video / Hi-Res Only / Shuffle All / Sort
        if (activeTab == LibraryTab.TRACKS) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val bothSelected = tracksContentFilter == TracksContentFilter.BOTH
                FilterChip(
                    selected = bothSelected,
                    onClick = { tracksContentFilter = TracksContentFilter.BOTH },
                    label = {
                        Text(
                            text = stringResource(R.string.tracks_filter_both),
                            fontWeight = if (bothSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    border = null,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tracks_filter_both")
                )
                val videoSelected = tracksContentFilter == TracksContentFilter.VIDEO
                FilterChip(
                    selected = videoSelected,
                    onClick = { tracksContentFilter = TracksContentFilter.VIDEO },
                    label = {
                        Text(
                            text = stringResource(R.string.tracks_filter_video),
                            fontWeight = if (videoSelected) FontWeight.SemiBold else FontWeight.Medium
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.Videocam,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    border = null,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tracks_filter_video")
                )
                FilterChip(
                    selected = hiResOnly,
                    onClick = { hiResOnly = !hiResOnly },
                    label = {
                        Text(
                            text = stringResource(R.string.tracks_filter_hires),
                            fontWeight = if (hiResOnly) FontWeight.SemiBold else FontWeight.Medium
                        )
                    },
                    leadingIcon = {
                        Icon(
                            Icons.Filled.HighQuality,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = MaterialTheme.colorScheme.surface,
                        labelColor = MaterialTheme.colorScheme.onSurface,
                        iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    border = null,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tracks_filter_hires")
                )
                FilledTonalButton(
                    onClick = { onShuffleTracks(displayedTracks) },
                    enabled = displayedTracks.isNotEmpty(),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("tracks_shuffle_all_btn")
                ) {
                    Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.tracks_shuffle_all))
                }
                Box {
                    val sortActive = tracksSortOption != TracksSortOption.TITLE_ASC
                    FilterChip(
                        selected = sortActive,
                        onClick = { showTracksSortMenu = true },
                        label = {
                            Text(
                                text = stringResource(R.string.tracks_sort_label),
                                fontWeight = if (sortActive) FontWeight.SemiBold else FontWeight.Medium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                Icons.AutoMirrored.Filled.Sort,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = MaterialTheme.colorScheme.surface,
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            selectedContainerColor = MaterialTheme.colorScheme.primary,
                            selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                            selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        border = null,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("tracks_sort_btn")
                    )
                    DropdownMenu(
                        expanded = showTracksSortMenu,
                        onDismissRequest = { showTracksSortMenu = false }
                    ) {
                        TracksSortOption.entries.forEach { option ->
                            val isOptionSelected = tracksSortOption == option
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = stringResource(option.labelRes),
                                        fontWeight = if (isOptionSelected) FontWeight.SemiBold else FontWeight.Normal
                                    )
                                },
                                trailingIcon = if (isOptionSelected) {
                                    {
                                        Icon(
                                            Icons.Filled.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                } else null,
                                onClick = {
                                    tracksSortOption = option
                                    showTracksSortMenu = false
                                },
                                modifier = Modifier.testTag("tracks_sort_option_${option.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        }

        // Content by tab
        when (activeTab) {
            LibraryTab.TRACKS -> {
                val trackSectionMap = remember(displayedTracks, tracksSortOption) {
                    if (tracksSortOption == TracksSortOption.TITLE_ASC) {
                        buildAlphabetIndexMap(displayedTracks) { it.title }
                    } else {
                        emptyMap()
                    }
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(
                            start = 4.dp,
                            end = if (displayedTracks.size > 6 && (fastScrollMode == LibraryFastScrollMode.SCROLL_BAR || trackSectionMap.size > 1)) 38.dp else 4.dp,
                            bottom = 140.dp
                        ),
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag(if (tracksContentFilter == TracksContentFilter.VIDEO) "offline_videos_list" else "library_tracks_list")
                    ) {
                        if (displayedTracks.isEmpty()) {
                            item(key = "tracks_empty_state") {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 24.dp, vertical = 32.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = if (tracksContentFilter == TracksContentFilter.VIDEO) Icons.Filled.Videocam else Icons.Filled.AudioFile,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(36.dp)
                                    )
                                    Text(
                                        text = when {
                                            tracksContentFilter == TracksContentFilter.VIDEO && hiResOnly -> stringResource(R.string.tracks_empty_hires)
                                            tracksContentFilter == TracksContentFilter.VIDEO -> stringResource(R.string.offline_videos_empty)
                                            hiResOnly -> stringResource(R.string.tracks_empty_hires)
                                            else -> stringResource(R.string.tracks_empty_both)
                                        },
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        items(displayedTracks, key = { it.id }, contentType = { if (it.hasDirectVideoContainer) "video_track_row" else "track_row" }) { track ->
                            val key = if (track.hasDirectVideoContainer) "lib_video_${track.id}" else "lib_track_${track.id}"
                            SwipeToHideTrackRow(
                                enabled = !selectionMode,
                                onHide = { onHideTrack(track) },
                                onAddToQueue = { if (playNextOnSwipe) onPlayNext(track) else onAddToQueue(track) },
                                playNextMode = playNextOnSwipe
                            ) {
                                TrackRowItem(
                                    track = track,
                                    isCurrent = track.id == currentTrackId,
                                    sharedKey = key,
                                    isSelectionMode = selectionMode,
                                    isSelected = track.id in selectedTrackIds,
                                    onSelectToggle = { onToggleSelection(track.id) },
                                    onPlay = { onPlayTrack(track, displayedTracks, key) },
                                    onToggleLike = { onToggleLike(track) },
                                    onPlayNext = { onPlayNext(track) },
                                    onAddToQueue = { onAddToQueue(track) },
                                    onDownload = { onDownload(track) },
                                    onEditTags = { editingTrack = track },
                                    onHide = { onHideTrack(track) },
                                    onAddToPlaylist = { playlistPickerTrack = track },
                                    onStartRadio = { onStartRadio(track) },
                                    onChangeArtwork = {
                                        artworkPickerTrack = track
                                        artworkPhotoPicker.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                        )
                                    },
                                    onRemoveFromLibrary = { removeLibraryConfirmTrack = track },
                                    onDeleteFromDevice = { deleteDeviceConfirmTrack = track },
                                    onOpenAlbum = { openAlbumForTrack(track) },
                                    onOpenArtist = { openArtistForTrack(track) },
                                    onOpenFolder = { openFolderForTrack(track) }
                                )
                            }
                        }
                    }

                    // Fast scroll rail: either A–Z Alphabet Jump Rail or draggable Scroll bar
                    if (displayedTracks.size > 6) {
                        if (fastScrollMode == LibraryFastScrollMode.SCROLL_BAR) {
                            LibraryFastScrollBar(
                                listState = listState,
                                totalCount = displayedTracks.size,
                                labelForIndex = { idx ->
                                    displayedTracks.getOrNull(idx)?.title?.firstOrNull()?.uppercaseChar()?.toString()
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(top = 6.dp, bottom = 112.dp, end = 4.dp)
                                    .testTag("library_fast_scroll_bar")
                            )
                        } else if (trackSectionMap.size > 1) {
                            AlphabetJumpRail(
                                letters = trackSectionMap.keys.toList(),
                                onJumpToLetter = { letter, animate ->
                                    val idx = trackSectionMap[letter] ?: return@AlphabetJumpRail
                                    scope.launch {
                                        if (animate) listState.animateScrollToItem(idx)
                                        else listState.scrollToItem(idx)
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(top = 6.dp, bottom = 112.dp, end = 2.dp)
                                    .testTag("library_alphabet_rail")
                            )
                        }
                    }
                }
            }

            LibraryTab.ALBUM_ARTISTS -> {
                val hiddenArtistKeys = remember(hiddenAlbumArtists) {
                    hiddenAlbumArtists.map { ExcludedTracksStore.normalizeAlbumArtistKey(it.artistName) }.toSet()
                }
                val grouped = remember(audioTracks, hiddenArtistKeys) {
                    audioTracks
                        .filter { track ->
                            val key = ExcludedTracksStore.normalizeAlbumArtistKey(track.albumArtist.ifBlank { track.artist })
                            key !in hiddenArtistKeys
                        }
                        .groupBy { it.albumArtist.ifBlank { it.artist } }
                        .toSortedMap(compareBy(String.CASE_INSENSITIVE_ORDER) { it })
                }
                val groupedEntries = remember(grouped) { grouped.entries.toList() }
                val visibleArtistTracks = remember(groupedEntries) {
                    groupedEntries.flatMap { it.value }
                }
                val allPlaylistTracks = remember(playlistTracksMap) {
                    playlistTracksMap.values.flatten().distinctBy { it.id }
                }
                val allFolderTracks = remember(localFolderEntries) {
                    localFolderEntries.flatMap { it.tracks }.distinctBy { it.id }
                }
                val activeSubTabShuffleTracks = remember(
                    albumArtistsSubTab,
                    visibleArtistTracks,
                    allPlaylistTracks,
                    allFolderTracks,
                    openedFolder,
                    openedCachedFolder,
                    showCachedSongsFolder,
                    cachedOnlineSongs
                ) {
                    when (albumArtistsSubTab) {
                        AlbumArtistsSubTab.ARTISTS -> visibleArtistTracks
                        AlbumArtistsSubTab.PLAYLISTS -> allPlaylistTracks
                        AlbumArtistsSubTab.FOLDERS -> when {
                            openedCachedFolder && showCachedSongsFolder -> cachedOnlineSongs.map { it.track }
                            openedFolder != null -> openedFolder.tracks
                            else -> allFolderTracks
                        }
                    }
                }
                val artistSectionMap = remember(groupedEntries) {
                    buildAlphabetIndexMap(groupedEntries, indexOffset = 0) { it.key }
                }
                val artistListState = rememberLazyListState()
                var expandedArtist by remember { mutableStateOf<String?>(null) }

                Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    // Sub-toolbar: Playlists / Folders / Shuffle All
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val playlistsSelected = albumArtistsSubTab == AlbumArtistsSubTab.PLAYLISTS
                        FilterChip(
                            selected = playlistsSelected,
                            onClick = {
                                openedFolderPath = null
                                openedCachedFolder = false
                                albumArtistsSubTab = if (playlistsSelected) AlbumArtistsSubTab.ARTISTS else AlbumArtistsSubTab.PLAYLISTS
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.artists_subtab_playlists),
                                    fontWeight = if (playlistsSelected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.AutoMirrored.Filled.QueueMusic,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            border = null,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("artists_subtab_playlists")
                        )
                        val foldersSelected = albumArtistsSubTab == AlbumArtistsSubTab.FOLDERS
                        FilterChip(
                            selected = foldersSelected,
                            onClick = {
                                openedFolderPath = null
                                openedCachedFolder = false
                                albumArtistsSubTab = if (foldersSelected) AlbumArtistsSubTab.ARTISTS else AlbumArtistsSubTab.FOLDERS
                            },
                            label = {
                                Text(
                                    text = stringResource(R.string.artists_subtab_folders),
                                    fontWeight = if (foldersSelected) FontWeight.SemiBold else FontWeight.Medium
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surface,
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                iconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                selectedContainerColor = MaterialTheme.colorScheme.primary,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            border = null,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("artists_subtab_folders")
                        )
                        FilledTonalButton(
                            onClick = { onShuffleTracks(activeSubTabShuffleTracks) },
                            enabled = activeSubTabShuffleTracks.isNotEmpty(),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("artists_shuffle_all_btn")
                        ) {
                            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.tracks_shuffle_all))
                        }
                    }

                    when (albumArtistsSubTab) {
                        AlbumArtistsSubTab.ARTISTS -> {
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = artistListState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            top = 8.dp,
                            end = if (artistSectionMap.size > 1 && groupedEntries.size > 6) 42.dp else 16.dp,
                            bottom = 140.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(groupedEntries, key = { it.key }, contentType = { "artist_group" }) { (artist, artistTracks) ->
                        val isExpanded = expandedArtist == artist
                        SwipeToHideTrackRow(
                            enabled = true,
                            onHide = {
                                if (expandedArtist == artist) expandedArtist = null
                                onHideAlbumArtist(artist, artistTracks)
                            }
                        ) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface, contentColor = MaterialTheme.colorScheme.onSurface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("album_artist_card_$artist")
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            expandedArtist = if (isExpanded) null else artist
                                        }
                                        .padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(artist, style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "${artistTracks.size} tracks • ${artistTracks.map { it.album }.distinct().size} albums",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = if (artistTracks.any { it.isHiRes }) "HI-RES" else "STANDARD",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.secondary
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    IconButton(
                                        onClick = { onShuffleTracks(artistTracks) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Filled.Shuffle, contentDescription = "Shuffle $artist")
                                    }
                                    TextButton(
                                        onClick = {
                                            artistTracks.firstOrNull()?.let {
                                                onPlayTrack(it, artistTracks, "lib_artist_${it.id}")
                                            }
                                        }
                                    ) {
                                        Text("Play")
                                    }
                                }
                                AnimatedVisibility(visible = isExpanded) {
                                    Column(modifier = Modifier.padding(bottom = 8.dp)) {
                                        artistTracks.forEach { track ->
                                            val artistTrackKey = "lib_artist_${artist}_${track.id}"
                                            TrackRowItem(
                                                track = track,
                                                isCurrent = track.id == currentTrackId,
                                                sharedKey = artistTrackKey,
                                                onPlay = { onPlayTrack(track, artistTracks, artistTrackKey) },
                                                onToggleLike = { onToggleLike(track) },
                                                onPlayNext = { onPlayNext(track) },
                                                onAddToQueue = { onAddToQueue(track) },
                                                onDownload = { onDownload(track) },
                                                onEditTags = { editingTrack = track },
                                                onHide = { onHideTrack(track) },
                                                onAddToPlaylist = { playlistPickerTrack = track },
                                                onStartRadio = { onStartRadio(track) },
                                                onChangeArtwork = {
                                                    artworkPickerTrack = track
                                                    artworkPhotoPicker.launch(
                                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                    )
                                                },
                                                onRemoveFromLibrary = { removeLibraryConfirmTrack = track },
                                                onDeleteFromDevice = { deleteDeviceConfirmTrack = track },
                                                onOpenAlbum = { openAlbumForTrack(track) },
                                                onOpenArtist = { openArtistForTrack(track) },
                                                onOpenFolder = { openFolderForTrack(track) }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                        }
                    }
                    }

                    if (groupedEntries.size > 6) {
                        if (fastScrollMode == LibraryFastScrollMode.SCROLL_BAR) {
                            LibraryFastScrollBar(
                                listState = artistListState,
                                totalCount = groupedEntries.size,
                                labelForIndex = { idx ->
                                    groupedEntries.getOrNull(idx)?.key?.firstOrNull()?.uppercaseChar()?.toString()
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(top = 6.dp, bottom = 112.dp, end = 4.dp)
                                    .testTag("library_artists_fast_scroll_bar")
                            )
                        } else if (artistSectionMap.size > 1) {
                            AlphabetJumpRail(
                                letters = artistSectionMap.keys.toList(),
                                onJumpToLetter = { letter, animate ->
                                    val idx = artistSectionMap[letter] ?: return@AlphabetJumpRail
                                    scope.launch {
                                        if (animate) artistListState.animateScrollToItem(idx)
                                        else artistListState.scrollToItem(idx)
                                    }
                                },
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .padding(top = 6.dp, bottom = 112.dp, end = 2.dp)
                                    .testTag("library_artists_alphabet_rail")
                            )
                        }
                    }
                }
                        }

                        AlbumArtistsSubTab.FOLDERS -> {
                if (openedCachedFolder && showCachedSongsFolder) {
                    val cachedTotalMb = remember(cachedOnlineSongs) {
                        String.format(Locale.US, "%.1f", cachedOnlineSongs.sumOf { it.sizeBytes } / (1024f * 1024f))
                    }
                    val cachedTracksList = remember(cachedOnlineSongs) { cachedOnlineSongs.map { it.track } }
                    Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = { openedCachedFolder = false },
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("cached_folder_back_btn")
                                ) {
                                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to folders")
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.folder_cached_songs_title),
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${cachedOnlineSongs.size} cached songs • $cachedTotalMb MB",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (cachedOnlineSongs.isEmpty()) {
                                item {
                                    Text(
                                        text = "No online songs are cached right now. Stream songs to cache them for instant replay.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(20.dp)
                                    )
                                }
                            } else {
                                items(cachedOnlineSongs, key = { it.cacheKey }) { entry ->
                                    val sizeMb = String.format(Locale.US, "%.1f MB", entry.sizeBytes / (1024f * 1024f))
                                    Card(
                                        colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                onPlayTrack(entry.track, cachedTracksList, "cached_${entry.cacheKey}")
                                            }
                                            .testTag("cached_song_${entry.cacheKey}")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Icon(
                                                Icons.Filled.CloudDone,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.secondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                            Spacer(Modifier.width(12.dp))
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = entry.track.title,
                                                    style = MaterialTheme.typography.bodyLarge,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                Text(
                                                    text = "${entry.track.artist} • $sizeMb",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            IconButton(
                                                onClick = { onRemoveCachedSong(entry) },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("remove_cached_song_${entry.cacheKey}")
                                            ) {
                                                Icon(
                                                    Icons.Filled.Delete,
                                                    contentDescription = "Remove ${entry.track.title} from cache"
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                            item { Spacer(Modifier.height(140.dp)) }
                        }
                    }
                } else if (openedFolder != null) {
                    Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    IconButton(
                                        onClick = { openedFolderPath = null },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("folder_back_btn")
                                    ) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to folders")
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = openedFolder.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${openedFolder.tracks.size} audio files • ${openedFolder.path}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { removeFolderConfirmEntry = openedFolder },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("opened_folder_remove_btn")
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = stringResource(R.string.cd_remove_folder, openedFolder.displayName),
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                                if (openedFolder.tracks.isNotEmpty()) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(
                                            onClick = { onShuffleTracks(openedFolder.tracks) },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                                .testTag("folder_shuffle_all_btn")
                                        ) {
                                            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Shuffle All")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                openedFolder.tracks.firstOrNull()?.let { first ->
                                                    onPlayTrack(first, openedFolder.tracks, "lib_folder_${first.id}")
                                                }
                                            },
                                            modifier = Modifier
                                                .weight(1f)
                                                .heightIn(min = 48.dp)
                                        ) {
                                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Play All")
                                        }
                                    }
                                }
                            }
                        }

                        LazyColumn(
                            modifier = Modifier.weight(1f).fillMaxWidth(),
                            contentPadding = PaddingValues(start = 4.dp, end = 4.dp, top = 4.dp, bottom = 140.dp)
                        ) {
                            if (openedFolder.tracks.isEmpty()) {
                                item {
                                    Text(
                                        text = "No indexed audio tracks inside this folder yet.",
                                        style = MaterialTheme.typography.bodyLarge,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(20.dp)
                                    )
                                }
                            } else {
                                items(openedFolder.tracks, key = { it.id }, contentType = { "track_row" }) { track ->
                                    val key = "lib_folder_${openedFolder.path}_${track.id}"
                                    SwipeToHideTrackRow(
                                        enabled = true,
                                        onHide = { onHideTrack(track) },
                                        onAddToQueue = { if (playNextOnSwipe) onPlayNext(track) else onAddToQueue(track) },
                                        playNextMode = playNextOnSwipe
                                    ) {
                                        TrackRowItem(
                                            track = track,
                                            isCurrent = track.id == currentTrackId,
                                            sharedKey = key,
                                            onPlay = { onPlayTrack(track, openedFolder.tracks, key) },
                                            onToggleLike = { onToggleLike(track) },
                                            onPlayNext = { onPlayNext(track) },
                                            onAddToQueue = { onAddToQueue(track) },
                                            onDownload = { onDownload(track) },
                                            onEditTags = { editingTrack = track },
                                            onHide = { onHideTrack(track) },
                                            onAddToPlaylist = { playlistPickerTrack = track },
                                            onStartRadio = { onStartRadio(track) },
                                            onChangeArtwork = {
                                                artworkPickerTrack = track
                                                artworkPhotoPicker.launch(
                                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                                )
                                            },
                                            onRemoveFromLibrary = { removeLibraryConfirmTrack = track },
                                            onDeleteFromDevice = { deleteDeviceConfirmTrack = track },
                                            onOpenAlbum = { openAlbumForTrack(track) },
                                            onOpenArtist = { openArtistForTrack(track) },
                                            onOpenFolder = { openFolderForTrack(track) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 140.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (showCachedSongsFolder) {
                            item(key = "folder_cached_online_songs") {
                                val cachedMb = String.format(Locale.US, "%.1f", cachedOnlineSongs.sumOf { it.sizeBytes } / (1024f * 1024f))
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { openedCachedFolder = true }
                                        .testTag("local_folder_cached_online_songs")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(14.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.CloudDone, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = stringResource(R.string.folder_cached_songs_title),
                                                style = MaterialTheme.typography.titleMedium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${cachedOnlineSongs.size} cached songs • $cachedMb MB",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Icon(
                                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                            contentDescription = "Open cached online songs",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                        if (localFolderEntries.isEmpty()) {
                            item {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text("No local audio folders indexed yet.", style = MaterialTheme.typography.titleMedium)
                                        Text(
                                            "Tap Scan to discover audio on your device, or Import to add audio files, videos, or folders.",
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Button(onClick = onScanDevice) {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(Modifier.width(6.dp))
                                            Text("Scan Device Audio")
                                        }
                                    }
                                }
                            }
                        }
                        items(localFolderEntries, key = { it.path }, contentType = { "folder_entry" }) { entry ->
                            Card(
                                colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { openedFolderPath = entry.path }
                                    .testTag("local_folder_${entry.displayName}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = entry.displayName,
                                            style = MaterialTheme.typography.titleMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = buildString {
                                                append("${entry.tracks.size} songs")
                                                if (!entry.isAvailable) append(" • Unmounted")
                                                append(" • ${entry.path}")
                                            },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = if (entry.isAvailable) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (entry.tracks.any { it.isHiRes }) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.secondaryContainer,
                                            shape = RoundedCornerShape(6.dp)
                                        ) {
                                            Text(
                                                text = "HI-RES",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    IconButton(
                                        onClick = { removeFolderConfirmEntry = entry },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("remove_folder_${entry.displayName}")
                                    ) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = stringResource(R.string.cd_remove_folder, entry.displayName),
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Icon(
                                        Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = "Open ${entry.displayName}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                        }

                        AlbumArtistsSubTab.PLAYLISTS -> {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 140.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        OutlinedButton(
                            onClick = { showNewPlaylistDialog = true },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Create New Playlist", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    items(playlists, key = { it.id }) { pl ->
                        val plTracks = playlistTracksMap[pl.id].orEmpty()
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenPlaylist(pl) }
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pl.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "${plTracks.size} songs • ${pl.description.ifBlank { "Local synced playlist" }}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (plTracks.isNotEmpty()) {
                                    IconButton(
                                        onClick = { onShuffleTracks(plTracks) },
                                        modifier = Modifier.minimumInteractiveComponentSize()
                                    ) {
                                        Icon(Icons.Filled.Shuffle, contentDescription = "Shuffle ${pl.name}")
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

            LibraryTab.LIKED -> {
                val filteredLikedFavoriteTracks = remember(likedTracks, likedFavoriteFilter) {
                    when (likedFavoriteFilter) {
                        LikedFavoriteFilter.BOTH -> likedTracks
                        LikedFavoriteFilter.LIKED -> likedTracks.filter { it.isResolvableOnlineTrack || it.sourceType != SourceType.LOCAL }
                        LikedFavoriteFilter.FAVORITE -> likedTracks.filter { !it.isResolvableOnlineTrack && it.sourceType == SourceType.LOCAL }
                    }
                }
                val haptic = LocalHapticFeedback.current
                val likedListState = rememberLazyListState()
                var draggingTrackId by remember { mutableStateOf<String?>(null) }
                var draggingOffsetY by remember { mutableFloatStateOf(0f) }
                var localOrderIds by remember { mutableStateOf<List<String>?>(null) }
                val itemHeights = remember { mutableStateMapOf<String, Int>() }
                val displayedLikedTracks = remember(filteredLikedFavoriteTracks, localOrderIds) {
                    val order = localOrderIds
                    if (order == null) {
                        filteredLikedFavoriteTracks
                    } else {
                        val byId = filteredLikedFavoriteTracks.associateBy { it.id }
                        val orderSet = order.toSet()
                        order.mapNotNull { byId[it] } + filteredLikedFavoriteTracks.filter { it.id !in orderSet }
                    }
                }
                LaunchedEffect(filteredLikedFavoriteTracks) {
                    if (draggingTrackId == null) {
                        localOrderIds = null
                    }
                }
                val currentDisplayedLiked by rememberUpdatedState(displayedLikedTracks)
                val currentFilteredIds by rememberUpdatedState(filteredLikedFavoriteTracks.map { it.id })
                val currentOnReorder by rememberUpdatedState(onReorderLikedTracks)

                Column(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LikedFavoriteFilter.entries.forEach { filter ->
                            val isSelected = likedFavoriteFilter == filter
                            FilterChip(
                                selected = isSelected,
                                onClick = { likedFavoriteFilter = filter },
                                label = {
                                    Text(
                                        text = when (filter) {
                                            LikedFavoriteFilter.BOTH -> stringResource(R.string.liked_fav_filter_both)
                                            LikedFavoriteFilter.LIKED -> stringResource(R.string.liked_fav_filter_liked)
                                            LikedFavoriteFilter.FAVORITE -> stringResource(R.string.liked_fav_filter_favorite)
                                        },
                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = MaterialTheme.colorScheme.surface,
                                    labelColor = MaterialTheme.colorScheme.onSurface,
                                    selectedContainerColor = MaterialTheme.colorScheme.primary,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                border = null,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("liked_fav_filter_${filter.name.lowercase()}")
                            )
                        }
                        FilledTonalButton(
                            onClick = { onShuffleTracks(displayedLikedTracks) },
                            enabled = displayedLikedTracks.isNotEmpty(),
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("liked_shuffle_all_btn")
                        ) {
                            Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.tracks_shuffle_all))
                        }
                    }
                    LazyColumn(
                        state = likedListState,
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentPadding = PaddingValues(12.dp, 4.dp, 12.dp, 140.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (displayedLikedTracks.isEmpty()) {
                            item(key = "liked_empty_state") {
                                val emptyMessage = when (likedFavoriteFilter) {
                                    LikedFavoriteFilter.BOTH -> stringResource(R.string.liked_fav_empty_both)
                                    LikedFavoriteFilter.LIKED -> stringResource(R.string.liked_fav_empty_liked)
                                    LikedFavoriteFilter.FAVORITE -> stringResource(R.string.liked_fav_empty_favorite)
                                }
                                Text(
                                    text = emptyMessage,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 24.dp)
                                )
                            }
                        }
                        items(displayedLikedTracks, key = { it.id }, contentType = { "liked_track_row" }) { track ->
                            val isDragging = draggingTrackId == track.id
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .zIndex(if (isDragging) 1f else 0f)
                                    .onSizeChanged { itemHeights[track.id] = it.height }
                                    .graphicsLayer {
                                        translationY = if (isDragging) draggingOffsetY else 0f
                                        shadowElevation = if (isDragging) 12f else 0f
                                        val s = if (isDragging) 1.015f else 1f
                                        scaleX = s
                                        scaleY = s
                                    }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(
                                        if (isDragging) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.96f)
                                        else Color.Transparent
                                    )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .size(48.dp)
                                        .pointerInput(track.id) {
                                            detectDragGestures(
                                                onDragStart = {
                                                    draggingTrackId = track.id
                                                    draggingOffsetY = 0f
                                                    localOrderIds = currentDisplayedLiked.map { it.id }
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    if (draggingTrackId != track.id) return@detectDragGestures
                                                    draggingOffsetY += dragAmount.y
                                                    val order = (localOrderIds ?: currentDisplayedLiked.map { it.id }).toMutableList()
                                                    val currentIdx = order.indexOf(track.id)
                                                    if (currentIdx == -1) return@detectDragGestures
                                                    if (currentIdx < order.lastIndex) {
                                                        val nextId = order[currentIdx + 1]
                                                        val nextHeight = itemHeights[nextId]?.takeIf { it > 0 } ?: 160
                                                        if (draggingOffsetY > nextHeight * 0.5f) {
                                                            order[currentIdx] = nextId
                                                            order[currentIdx + 1] = track.id
                                                            localOrderIds = order
                                                            draggingOffsetY -= nextHeight
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                    }
                                                    val updatedIdx = order.indexOf(track.id)
                                                    if (updatedIdx > 0) {
                                                        val prevId = order[updatedIdx - 1]
                                                        val prevHeight = itemHeights[prevId]?.takeIf { it > 0 } ?: 160
                                                        if (draggingOffsetY < -prevHeight * 0.5f) {
                                                            order[updatedIdx] = prevId
                                                            order[updatedIdx - 1] = track.id
                                                            localOrderIds = order
                                                            draggingOffsetY += prevHeight
                                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                        }
                                                    }
                                                },
                                                onDragEnd = {
                                                    val finalOrder = localOrderIds
                                                    draggingTrackId = null
                                                    draggingOffsetY = 0f
                                                    if (finalOrder != null && finalOrder != currentFilteredIds) {
                                                        currentOnReorder(finalOrder)
                                                    } else {
                                                        localOrderIds = null
                                                    }
                                                },
                                                onDragCancel = {
                                                    draggingTrackId = null
                                                    draggingOffsetY = 0f
                                                    localOrderIds = null
                                                }
                                            )
                                        }
                                        .testTag("liked_drag_handle_${track.id}"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.DragHandle,
                                        contentDescription = stringResource(R.string.cd_drag_reorder_track, track.title),
                                        tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                                Box(modifier = Modifier.weight(1f)) {
                                    val likedKey = "lib_liked_${track.id}"
                                    TrackRowItem(
                                        track = track,
                                        isCurrent = track.id == currentTrackId,
                                        sharedKey = likedKey,
                                        onPlay = { onPlayTrack(track, displayedLikedTracks, likedKey) },
                                        onToggleLike = { onToggleLike(track) },
                                        onPlayNext = { onPlayNext(track) },
                                        onAddToQueue = { onAddToQueue(track) },
                                        onDownload = { onDownload(track) },
                                        onEditTags = { editingTrack = track },
                                        onHide = { onHideTrack(track) },
                                        onAddToPlaylist = { playlistPickerTrack = track },
                                        onStartRadio = { onStartRadio(track) },
                                        onChangeArtwork = {
                                            artworkPickerTrack = track
                                            artworkPhotoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        onRemoveFromLibrary = { removeLibraryConfirmTrack = track },
                                        onDeleteFromDevice = { deleteDeviceConfirmTrack = track },
                                        onOpenAlbum = { openAlbumForTrack(track) },
                                        onOpenArtist = { openArtistForTrack(track) },
                                        onOpenFolder = { openFolderForTrack(track) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.DOWNLOADS -> {
                val knownPool = remember(tracks, hiddenTracks) { tracks + hiddenTracks }
                val completedDownloadTracks = remember(downloads, knownPool, downloadMetas) {
                    downloads
                        .filter { it.status == DownloadStatus.COMPLETED }
                        .map { resolvePlayableDownloadedTrack(it, knownPool, downloadMetas[it.id]) }
                }
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 140.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (completedDownloadTracks.isNotEmpty()) {
                        item(key = "downloads_shuffle_all") {
                            ShuffleAllTabBanner(
                                trackCount = completedDownloadTracks.size,
                                label = "Shuffle All Downloads",
                                testTag = "downloads_shuffle_all_btn",
                                onClick = { onShuffleTracks(completedDownloadTracks) }
                            )
                        }
                    }
                    if (downloads.isEmpty()) {
                        item {
                            Text(
                                "No downloads yet. Tap the menu on any track to download with your folder & filename templates.",
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    items(downloads, key = { it.id }) { dl ->
                        val playableTrack = if (dl.status == DownloadStatus.COMPLETED) {
                            resolvePlayableDownloadedTrack(dl, knownPool, downloadMetas[dl.id])
                        } else null
                        Card(
                            colors = CardDefaults.cardColors(containerColor = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (playableTrack != null) {
                                        Modifier.clickable {
                                            onPlayTrack(playableTrack, completedDownloadTracks, "lib_dl_${playableTrack.id}")
                                        }
                                    } else {
                                        Modifier
                                    }
                                )
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        dl.title,
                                        style = MaterialTheme.typography.titleMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    val statusLabel = when (dl.status) {
                                        DownloadStatus.DOWNLOADING ->
                                            if (dl.progressPercent > 0) "DOWNLOADING • ${dl.progressPercent}%" else "DOWNLOADING"
                                        DownloadStatus.PAUSED -> "PAUSED • ${dl.progressPercent}%"
                                        DownloadStatus.PAUSED_UNMOUNTED -> "PAUSED"
                                        DownloadStatus.QUEUED -> "QUEUED"
                                        DownloadStatus.STOPPED -> "STOPPED"
                                        DownloadStatus.COMPLETED -> "COMPLETED"
                                        DownloadStatus.FAILED -> "FAILED"
                                    }
                                    Text(
                                        statusLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = when (dl.status) {
                                            DownloadStatus.COMPLETED -> MaterialTheme.colorScheme.secondary
                                            DownloadStatus.FAILED, DownloadStatus.PAUSED_UNMOUNTED -> MaterialTheme.colorScheme.error
                                            DownloadStatus.STOPPED -> MaterialTheme.colorScheme.onSurfaceVariant
                                            else -> MaterialTheme.colorScheme.primary
                                        }
                                    )
                                }
                                Text(
                                    "Album Artist: ${dl.albumArtist} • ${if (dl.isPrivatePackage) "Private Package" else "Storage-Scoped"}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    dl.destinationPath,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (dl.status == DownloadStatus.QUEUED ||
                                    dl.status == DownloadStatus.DOWNLOADING ||
                                    dl.status == DownloadStatus.PAUSED
                                ) {
                                    Spacer(Modifier.height(6.dp))
                                    if (dl.status == DownloadStatus.QUEUED ||
                                        (dl.status == DownloadStatus.DOWNLOADING && dl.progressPercent <= 0)
                                    ) {
                                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    } else {
                                        LinearProgressIndicator(
                                            progress = { (dl.progressPercent / 100f).coerceIn(0f, 1f) },
                                            modifier = Modifier.fillMaxWidth()
                                        )
                                    }
                                }
                                dl.errorMessage?.let { err ->
                                    Spacer(Modifier.height(4.dp))
                                    Text(err, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                                Spacer(Modifier.height(4.dp))
                                @OptIn(ExperimentalLayoutApi::class)
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    when (dl.status) {
                                        DownloadStatus.QUEUED, DownloadStatus.DOWNLOADING -> {
                                            TextButton(
                                                onClick = { onPauseDownload(dl) },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("download_pause_${dl.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Pause,
                                                    contentDescription = stringResource(R.string.cd_download_pause, dl.title),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.download_action_pause))
                                            }
                                            TextButton(
                                                onClick = { onStopDownload(dl) },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("download_stop_${dl.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Stop,
                                                    contentDescription = stringResource(R.string.cd_download_stop, dl.title),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.download_action_stop))
                                            }
                                        }
                                        DownloadStatus.PAUSED, DownloadStatus.PAUSED_UNMOUNTED -> {
                                            TextButton(
                                                onClick = { onResumeDownload(dl) },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("download_resume_${dl.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.PlayArrow,
                                                    contentDescription = stringResource(R.string.cd_download_resume, dl.title),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.download_action_resume))
                                            }
                                            TextButton(
                                                onClick = { onStopDownload(dl) },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("download_stop_${dl.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Stop,
                                                    contentDescription = stringResource(R.string.cd_download_stop, dl.title),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.download_action_stop))
                                            }
                                        }
                                        DownloadStatus.STOPPED, DownloadStatus.FAILED -> {
                                            TextButton(
                                                onClick = { onResumeDownload(dl) },
                                                modifier = Modifier
                                                    .minimumInteractiveComponentSize()
                                                    .testTag("download_resume_${dl.id}")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.Refresh,
                                                    contentDescription = stringResource(R.string.cd_download_resume, dl.title),
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(stringResource(R.string.download_action_resume))
                                            }
                                        }
                                        DownloadStatus.COMPLETED -> Unit
                                    }
                                    TextButton(
                                        onClick = {
                                            val metaSavedUri = downloadMetas[dl.id]?.savedUri?.trim()?.takeIf { it.isNotBlank() }
                                            val deletableTrack = playableTrack?.takeIf { isTrackDeletableFromMobile(it) }
                                            removeDownloadConfirmTarget = Triple(dl, deletableTrack, metaSavedUri)
                                        },
                                        colors = ButtonDefaults.textButtonColors(
                                            contentColor = MaterialTheme.colorScheme.error
                                        ),
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("download_remove_${dl.id}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.DeleteOutline,
                                            contentDescription = stringResource(R.string.cd_download_remove, dl.title),
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.download_action_remove))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            LibraryTab.HIDDEN -> {
                val groupedHiddenFolders = remember(hiddenFolders, hiddenTracks) {
                    hiddenFolders.map { folder ->
                        folder to hiddenTracks.filter { track ->
                            ExcludedTracksStore.matchesFolder(folder, track)
                        }
                    }
                }
                val folderGroupedTrackIds = remember(groupedHiddenFolders) {
                    groupedHiddenFolders.flatMap { (_, list) -> list.map { it.id } }.toSet()
                }
                val groupedHiddenAlbumArtists = remember(hiddenAlbumArtists, hiddenTracks, folderGroupedTrackIds) {
                    hiddenAlbumArtists.map { artistRecord ->
                        artistRecord to hiddenTracks.filter { track ->
                            track.id !in folderGroupedTrackIds &&
                                ExcludedTracksStore.matchesAlbumArtist(artistRecord, track)
                        }
                    }
                }
                val artistGroupedTrackIds = remember(groupedHiddenAlbumArtists) {
                    groupedHiddenAlbumArtists.flatMap { (_, list) -> list.map { it.id } }.toSet()
                }
                val standaloneHiddenTracks = remember(hiddenTracks, folderGroupedTrackIds, artistGroupedTrackIds) {
                    hiddenTracks.filter { it.id !in folderGroupedTrackIds && it.id !in artistGroupedTrackIds }
                }
                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .testTag("hidden_tab_list"),
                    contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, 140.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "hidden_info_banner") {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.hidden_info_banner_updated),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (groupedHiddenFolders.isEmpty() && groupedHiddenAlbumArtists.isEmpty() && standaloneHiddenTracks.isEmpty()) {
                        item(key = "hidden_empty_state") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 36.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VisibilityOff,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(36.dp)
                                )
                                Text(
                                    text = stringResource(R.string.hidden_empty_message_updated),
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (groupedHiddenFolders.isNotEmpty()) {
                        item(key = "hidden_folders_header") {
                            Text(
                                text = stringResource(R.string.hidden_folders_header, groupedHiddenFolders.size),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        items(
                            items = groupedHiddenFolders,
                            key = { (folder, _) -> "hidden_folder_${folder.safUri ?: folder.path}" }
                        ) { (folder, folderTracks) ->
                            val folderKey = folder.safUri ?: folder.path
                            val isExpanded = folderKey in expandedHiddenFolderKeys
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("hidden_folder_card_${folder.displayName}")
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = folderTracks.isNotEmpty()) {
                                                expandedHiddenFolderKeys = if (isExpanded) {
                                                    expandedHiddenFolderKeys - folderKey
                                                } else {
                                                    expandedHiddenFolderKeys + folderKey
                                                }
                                            }
                                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.FolderOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = folder.displayName,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = when (folderTracks.size) {
                                                    0 -> stringResource(R.string.hidden_folder_meta_empty)
                                                    1 -> stringResource(R.string.hidden_folder_meta_single)
                                                    else -> stringResource(R.string.hidden_folder_meta_plural, folderTracks.size)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (folder.path.isNotBlank() && folder.path != folder.displayName) {
                                                Text(
                                                    text = folder.path,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                        if (folderTracks.isNotEmpty()) {
                                            IconButton(
                                                onClick = {
                                                    expandedHiddenFolderKeys = if (isExpanded) {
                                                        expandedHiddenFolderKeys - folderKey
                                                    } else {
                                                        expandedHiddenFolderKeys + folderKey
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                    contentDescription = if (isExpanded) "Collapse hidden folder" else "Expand hidden folder"
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onRestoreHiddenFolder(folder, folderTracks) },
                                            modifier = Modifier.testTag("restore_hidden_folder_${folder.displayName}")
                                        ) {
                                            Icon(
                                                Icons.Filled.RestoreFromTrash,
                                                contentDescription = stringResource(R.string.hidden_remove_from_hidden_cd),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(
                                            onClick = { deleteHiddenFolderConfirm = folder to folderTracks },
                                            modifier = Modifier.testTag("delete_hidden_folder_${folder.displayName}")
                                        ) {
                                            Icon(
                                                Icons.Filled.DeleteForever,
                                                contentDescription = stringResource(R.string.hidden_delete_cd),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }

                                    AnimatedVisibility(visible = isExpanded && folderTracks.isNotEmpty()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                                modifier = Modifier.padding(bottom = 4.dp)
                                            )
                                            folderTracks.forEach { track ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.VisibilityOff,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = track.title,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = track.artist,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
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

                    if (groupedHiddenAlbumArtists.isNotEmpty()) {
                        item(key = "hidden_album_artists_header") {
                            Text(
                                text = stringResource(R.string.hidden_album_artists_header, groupedHiddenAlbumArtists.size),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(
                            items = groupedHiddenAlbumArtists,
                            key = { (artistRecord, _) -> "hidden_album_artist_${ExcludedTracksStore.normalizeAlbumArtistKey(artistRecord.artistName)}" }
                        ) { (artistRecord, artistTracks) ->
                            val artistKey = ExcludedTracksStore.normalizeAlbumArtistKey(artistRecord.artistName)
                            val isExpanded = artistKey in expandedHiddenArtistKeys
                            val displayCount = if (artistTracks.isNotEmpty()) artistTracks.size else artistRecord.trackCount
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.25f),
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("hidden_album_artist_card_${artistRecord.artistName}")
                            ) {
                                Column {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable(enabled = artistTracks.isNotEmpty()) {
                                                expandedHiddenArtistKeys = if (isExpanded) {
                                                    expandedHiddenArtistKeys - artistKey
                                                } else {
                                                    expandedHiddenArtistKeys + artistKey
                                                }
                                            }
                                            .padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.PersonOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f),
                                            modifier = Modifier.size(24.dp)
                                        )
                                        Spacer(Modifier.width(12.dp))
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = artistRecord.artistName,
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = if (displayCount == 1) {
                                                    stringResource(R.string.hidden_album_artist_meta_single)
                                                } else {
                                                    stringResource(R.string.hidden_album_artist_meta_plural, displayCount)
                                                },
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        if (artistTracks.isNotEmpty()) {
                                            IconButton(
                                                onClick = {
                                                    expandedHiddenArtistKeys = if (isExpanded) {
                                                        expandedHiddenArtistKeys - artistKey
                                                    } else {
                                                        expandedHiddenArtistKeys + artistKey
                                                    }
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = if (isExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                    contentDescription = if (isExpanded) "Collapse hidden album artist" else "Expand hidden album artist"
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { onRestoreHiddenAlbumArtist(artistRecord, artistTracks) },
                                            modifier = Modifier.testTag("restore_hidden_album_artist_${artistRecord.artistName}")
                                        ) {
                                            Icon(
                                                Icons.Filled.RestoreFromTrash,
                                                contentDescription = stringResource(R.string.hidden_remove_from_hidden_cd),
                                                tint = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        IconButton(
                                            onClick = { deleteHiddenArtistConfirm = artistRecord to artistTracks },
                                            modifier = Modifier.testTag("delete_hidden_album_artist_${artistRecord.artistName}")
                                        ) {
                                            Icon(
                                                Icons.Filled.DeleteForever,
                                                contentDescription = stringResource(R.string.hidden_delete_cd),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }

                                    AnimatedVisibility(visible = isExpanded && artistTracks.isNotEmpty()) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 16.dp, end = 8.dp, bottom = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            HorizontalDivider(
                                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f),
                                                modifier = Modifier.padding(bottom = 4.dp)
                                            )
                                            artistTracks.forEach { track ->
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Filled.VisibilityOff,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                    Spacer(Modifier.width(10.dp))
                                                    Column(modifier = Modifier.weight(1f)) {
                                                        Text(
                                                            text = track.title,
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.72f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
                                                        )
                                                        Text(
                                                            text = track.album.ifBlank { track.artist },
                                                            style = MaterialTheme.typography.bodySmall,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                                            maxLines = 1,
                                                            overflow = TextOverflow.Ellipsis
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

                    if (standaloneHiddenTracks.isNotEmpty()) {
                        item(key = "hidden_tracks_header") {
                            Text(
                                text = stringResource(R.string.hidden_tracks_header, standaloneHiddenTracks.size),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 6.dp)
                            )
                        }
                        items(standaloneHiddenTracks, key = { it.id }) { track ->
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = Color.Transparent,
                                    contentColor = MaterialTheme.colorScheme.onSurface
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("hidden_track_card_${track.id}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.VisibilityOff,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(Modifier.width(12.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = listOfNotNull(
                                                track.artist.takeIf { it.isNotBlank() },
                                                resolveFolderDisplayName(track).takeIf { it.isNotBlank() }
                                            ).joinToString(" • "),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = { onRestoreTrack(track) },
                                        modifier = Modifier.testTag("restore_hidden_track_${track.id}")
                                    ) {
                                        Icon(
                                            Icons.Filled.RestoreFromTrash,
                                            contentDescription = stringResource(R.string.hidden_remove_from_hidden_cd),
                                            tint = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    IconButton(
                                        onClick = { deleteHiddenTrackConfirm = track },
                                        modifier = Modifier.testTag("delete_hidden_track_${track.id}")
                                    ) {
                                        Icon(
                                            Icons.Filled.DeleteForever,
                                            contentDescription = stringResource(R.string.hidden_delete_cd),
                                            tint = MaterialTheme.colorScheme.error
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

    // Embedded Tag + Lyrics Editor Dialog
    editingTrack?.let { track ->
        TagEditorDialog(
            track = track,
            onLoadEditableLyrics = onLoadEditableLyrics,
            onFormatLrcForExport = onFormatLrcForExport,
            onSaveLyrics = onSaveTrackLyrics,
            onRemoveOnlineLyrics = onRemoveOnlineLyrics,
            onDismiss = { editingTrack = null },
            onSave = { t, a, aa, al, num, g, yr ->
                onSaveTags(track, t, a, aa, al, num, g, yr)
                editingTrack = null
            }
        )
    }

    // Add to Playlist Dialog
    playlistPickerTrack?.let { track ->
        AlertDialog(
            onDismissRequest = { playlistPickerTrack = null },
            title = { Text("Add to Playlist") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    playlists.forEach { pl ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onAddTrackToPlaylist(pl.id, track.id)
                                    playlistPickerTrack = null
                                }
                        ) {
                            Text(pl.name, modifier = Modifier.padding(12.dp))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { playlistPickerTrack = null }) { Text("Close") }
            }
        )
    }

    // Remove from Library Confirmation Dialog
    removeLibraryConfirmTrack?.let { target ->
        AlertDialog(
            onDismissRequest = { removeLibraryConfirmTrack = null },
            title = { Text("Move to Hidden?") },
            text = {
                Text("'${target.title}' will be moved to the Hidden tab and cannot be played or rescanned until removed from Hidden. The file on your device will not be deleted.")
            },
            confirmButton = {
                Button(onClick = {
                    removeLibraryConfirmTrack = null
                    onRemoveFromLibrary(target)
                }) { Text("Move to Hidden") }
            },
            dismissButton = {
                TextButton(onClick = { removeLibraryConfirmTrack = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Hidden Folder from Storage Confirmation Dialog
    deleteHiddenFolderConfirm?.let { (folder, folderTracks) ->
        AlertDialog(
            onDismissRequest = { deleteHiddenFolderConfirm = null },
            title = { Text(stringResource(R.string.hidden_delete_folder_title)) },
            text = { Text(stringResource(R.string.hidden_delete_folder_message, folder.displayName)) },
            confirmButton = {
                Button(
                    onClick = {
                        deleteHiddenFolderConfirm = null
                        val deletables = folderTracks.filter { isTrackDeletableFromMobile(it) }
                        if (deletables.isEmpty()) {
                            onDeleteHiddenFolder(folder, folderTracks)
                        } else {
                            scope.launch {
                                var awaitingSystemPrompt = false
                                var failedAny = false
                                for ((idx, t) in deletables.withIndex()) {
                                    var pausedForPrompt = false
                                    executeDeleteFromMobile(
                                        context = context,
                                        track = t,
                                        onNeedIntentSender = { sender ->
                                            pausedForPrompt = true
                                            awaitingSystemPrompt = true
                                            pendingSystemDeleteTrack = t
                                            pendingFolderDeleteMeta = folder to folderTracks
                                            pendingFolderDeleteQueue = deletables.drop(idx + 1)
                                            deleteIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                        },
                                        onDeleted = { onFinalizeDeleteFromMobile(t) },
                                        onFailed = { reason ->
                                            failedAny = true
                                            Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    if (pausedForPrompt) break
                                }
                                if (!awaitingSystemPrompt && !failedAny) {
                                    onDeleteHiddenFolder(folder, folderTracks)
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text(stringResource(R.string.hidden_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteHiddenFolderConfirm = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Hidden Album Artist Confirmation Dialog
    deleteHiddenArtistConfirm?.let { (artistRecord, artistTracks) ->
        AlertDialog(
            onDismissRequest = { deleteHiddenArtistConfirm = null },
            title = { Text(stringResource(R.string.hidden_delete_album_artist_title)) },
            text = { Text(stringResource(R.string.hidden_delete_album_artist_message, artistRecord.artistName)) },
            confirmButton = {
                Button(
                    onClick = {
                        deleteHiddenArtistConfirm = null
                        val deletables = artistTracks.filter { isTrackDeletableFromMobile(it) }
                        if (deletables.isEmpty()) {
                            onDeleteHiddenAlbumArtist(artistRecord, artistTracks)
                        } else {
                            scope.launch {
                                var awaitingSystemPrompt = false
                                var failedAny = false
                                for ((idx, t) in deletables.withIndex()) {
                                    var pausedForPrompt = false
                                    executeDeleteFromMobile(
                                        context = context,
                                        track = t,
                                        onNeedIntentSender = { sender ->
                                            pausedForPrompt = true
                                            awaitingSystemPrompt = true
                                            pendingSystemDeleteTrack = t
                                            pendingArtistDeleteMeta = artistRecord to artistTracks
                                            pendingFolderDeleteQueue = deletables.drop(idx + 1)
                                            deleteIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                        },
                                        onDeleted = { onFinalizeDeleteFromMobile(t) },
                                        onFailed = { reason ->
                                            failedAny = true
                                            Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                                        }
                                    )
                                    if (pausedForPrompt) break
                                }
                                if (!awaitingSystemPrompt && !failedAny) {
                                    onDeleteHiddenAlbumArtist(artistRecord, artistTracks)
                                }
                            }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text(stringResource(R.string.hidden_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteHiddenArtistConfirm = null }) { Text("Cancel") }
            }
        )
    }

    // Delete Hidden Track from Storage Confirmation Dialog
    deleteHiddenTrackConfirm?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteHiddenTrackConfirm = null },
            title = { Text(stringResource(R.string.hidden_delete_track_title)) },
            text = { Text(stringResource(R.string.hidden_delete_track_message, target.title)) },
            confirmButton = {
                Button(
                    onClick = {
                        deleteHiddenTrackConfirm = null
                        if (isTrackDeletableFromMobile(target)) {
                            scope.launch {
                                executeDeleteFromMobile(
                                    context = context,
                                    track = target,
                                    onNeedIntentSender = { sender ->
                                        pendingSystemDeleteTrack = target
                                        deleteIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                    },
                                    onDeleted = { onFinalizeDeleteFromMobile(target) },
                                    onFailed = { reason ->
                                        Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        } else {
                            onDeleteTrack(target)
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) { Text(stringResource(R.string.hidden_delete_confirm)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteHiddenTrackConfirm = null }) { Text("Cancel") }
            }
        )
    }

    // Delete from Device Confirmation Dialog
    deleteDeviceConfirmTrack?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteDeviceConfirmTrack = null },
            title = { Text("Delete from device?") },
            text = {
                Text("This permanently deletes '${target.title}' from your device storage and removes it from your library. This cannot be undone.")
            },
            confirmButton = {
                Button(
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    onClick = {
                        deleteDeviceConfirmTrack = null
                        scope.launch {
                            executeDeleteFromMobile(
                                context = context,
                                track = target,
                                onNeedIntentSender = { sender ->
                                    pendingSystemDeleteTrack = target
                                    deleteIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                },
                                onDeleted = { onFinalizeDeleteFromMobile(target) },
                                onFailed = { reason ->
                                    Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                                }
                            )
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteDeviceConfirmTrack = null }) { Text("Cancel") }
            }
        )
    }

    // Remove Download Confirmation Dialog (with optional Delete from Storage)
    removeDownloadConfirmTarget?.let { (dl, deletableTrack, savedUri) ->
        var alsoDeleteFromStorage by remember(dl.id) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { removeDownloadConfirmTarget = null },
            title = { Text(stringResource(R.string.download_remove_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(R.string.download_remove_dialog_message, dl.title),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    if (deletableTrack != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(role = Role.Checkbox) {
                                    alsoDeleteFromStorage = !alsoDeleteFromStorage
                                }
                                .padding(end = 8.dp)
                                .testTag("download_remove_delete_storage_row")
                        ) {
                            Checkbox(
                                checked = alsoDeleteFromStorage,
                                onCheckedChange = { alsoDeleteFromStorage = it },
                                modifier = Modifier.testTag("download_remove_delete_storage_checkbox")
                            )
                            Text(
                                text = stringResource(R.string.download_remove_dialog_delete_storage),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                        if (alsoDeleteFromStorage) {
                            Text(
                                text = stringResource(R.string.download_remove_dialog_delete_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    colors = if (alsoDeleteFromStorage) {
                        ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error,
                            contentColor = MaterialTheme.colorScheme.onError
                        )
                    } else {
                        ButtonDefaults.buttonColors()
                    },
                    onClick = {
                        removeDownloadConfirmTarget = null
                        if (alsoDeleteFromStorage && deletableTrack != null) {
                            scope.launch {
                                executeDeleteFromMobile(
                                    context = context,
                                    track = deletableTrack,
                                    onNeedIntentSender = { sender ->
                                        pendingSystemDeleteDownload = Triple(dl, deletableTrack, savedUri)
                                        deleteIntentLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                    },
                                    onDeleted = {
                                        onDeleteDownloadFromStorage(dl, deletableTrack, savedUri)
                                    },
                                    onFailed = { reason ->
                                        Toast.makeText(context, reason, Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        } else {
                            onRemoveDownload(dl)
                        }
                    },
                    modifier = Modifier.testTag("download_remove_confirm_btn")
                ) {
                    Text(
                        stringResource(
                            if (alsoDeleteFromStorage) {
                                R.string.download_remove_dialog_confirm_delete
                            } else {
                                R.string.download_remove_dialog_confirm_remove
                            }
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { removeDownloadConfirmTarget = null },
                    modifier = Modifier.testTag("download_remove_cancel_btn")
                ) {
                    Text(stringResource(R.string.download_remove_dialog_cancel))
                }
            }
        )
    }

    // Open Album / Open Artist quick view dialog
    openedGroupDialog?.let { (heading, groupTracks) ->
        val palette = LocalThemePalette.current
        val isLight = palette.isLight
        val liquidGlassEnabled = LocalLiquidGlassEnabled.current
        val fgColor = if (isLight) Color(0xFF111318) else Color(0xFFF4F6FA)
        val mutedColor = if (isLight) Color(0xFF4F5766) else Color(0xFFB4BCCB)
        val rowBg = when {
            liquidGlassEnabled && isLight -> Color.White.copy(alpha = 0.45f)
            liquidGlassEnabled -> Color.White.copy(alpha = 0.07f)
            else -> MaterialTheme.colorScheme.surfaceContainerHigh
        }
        val rowBorder = when {
            liquidGlassEnabled && isLight -> BorderStroke(1.dp, Color.Black.copy(alpha = 0.08f))
            liquidGlassEnabled -> BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
            else -> null
        }

        Dialog(
            onDismissRequest = { openedGroupDialog = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            LiquidGlassCard(
                cornerRadius = 28.dp,
                isLightOverride = isLight,
                shadowElevation = 24.dp,
                fallbackAlphaScale = 0.90f,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 520.dp)
                    .padding(horizontal = 20.dp, vertical = 24.dp)
                    .testTag("group_tracks_dialog")
            ) {
                CompositionLocalProvider(LocalContentColor provides fgColor) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp)
                    ) {
                        Text(
                            text = heading,
                            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Medium),
                            color = fgColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(14.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(max = 380.dp)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            groupTracks.forEach { item ->
                                Surface(
                                    color = rowBg,
                                    contentColor = fgColor,
                                    shape = RoundedCornerShape(12.dp),
                                    border = rowBorder,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable {
                                            openedGroupDialog = null
                                            onPlayTrack(item, groupTracks, "group_${item.id}")
                                        }
                                ) {
                                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.Medium,
                                            color = fgColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${item.artist} • ${item.album}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = mutedColor,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(
                                onClick = { openedGroupDialog = null },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("group_dialog_close_btn")
                            ) {
                                Text("Close")
                            }
                            Spacer(Modifier.width(8.dp))
                            Button(
                                onClick = {
                                    openedGroupDialog = null
                                    onShuffleTracks(groupTracks)
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("group_dialog_shuffle_btn")
                            ) {
                                Text("Shuffle")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewPlaylistDialog) {
        var plName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            title = { Text("Create Playlist") },
            text = {
                val dialogRegistry = remember { com.example.ui.components.FocusedTextBoundsRegistry() }
                androidx.compose.runtime.CompositionLocalProvider(
                    com.example.ui.components.LocalFocusedTextBoundsRegistry provides dialogRegistry
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .autoDismissKeyboardOnTapOutside(dialogRegistry)
                    ) {
                        OutlinedTextField(
                            value = plName,
                            onValueChange = { plName = it },
                            label = { Text("Playlist Name") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .trackFocusedInputBounds()
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    onCreatePlaylist(plName, selectedTrackIds.toList())
                    onClearSelection()
                    selectionMode = false
                    showNewPlaylistDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) { Text("Cancel") }
            }
        )
    }

    removeFolderConfirmEntry?.let { entry ->
        AlertDialog(
            onDismissRequest = { removeFolderConfirmEntry = null },
            modifier = Modifier.testTag("confirm_remove_folder_dialog"),
            title = { Text(stringResource(R.string.remove_folder_dialog_title)) },
            text = {
                val message = if (entry.tracks.isEmpty()) {
                    stringResource(R.string.remove_folder_dialog_message_empty, entry.displayName)
                } else {
                    stringResource(
                        R.string.remove_folder_dialog_message_with_tracks,
                        entry.displayName,
                        entry.tracks.size
                    )
                }
                Text(message)
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (openedFolderPath == entry.path) {
                            openedFolderPath = null
                        }
                        onRemoveFolderAndTracks(entry)
                        removeFolderConfirmEntry = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_remove_folder_btn")
                ) {
                    Text(stringResource(R.string.remove_folder_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { removeFolderConfirmEntry = null },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("cancel_remove_folder_btn")
                ) {
                    Text(stringResource(R.string.remove_folder_cancel))
                }
            }
        )
    }
}

@Composable
private fun ShuffleAllTabBanner(
    trackCount: Int,
    label: String,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    FilledTonalButton(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(testTag)
    ) {
        Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("$label ($trackCount)")
    }
}

private fun <T> buildAlphabetIndexMap(
    items: List<T>,
    indexOffset: Int = 0,
    keySelector: (T) -> String
): LinkedHashMap<Char, Int> {
    val map = LinkedHashMap<Char, Int>()
    items.forEachIndexed { idx, item ->
        val first = keySelector(item).trimStart().firstOrNull()?.uppercaseChar()
        val bucket = if (first != null && first in 'A'..'Z') first else '#'
        if (bucket !in map) {
            map[bucket] = idx + indexOffset
        }
    }
    val ordered = LinkedHashMap<Char, Int>()
    for (c in 'A'..'Z') {
        map[c]?.let { ordered[c] = it }
    }
    map['#']?.let { ordered['#'] = it }
    return ordered
}

@Composable
private fun AlphabetJumpRail(
    letters: List<Char>,
    onJumpToLetter: (Char, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    if (letters.isEmpty()) return
    val haptic = LocalHapticFeedback.current
    var activeLetter by remember { mutableStateOf<Char?>(null) }
    var railHeightPx by remember { mutableStateOf(0) }

    fun letterAtY(y: Float): Char? {
        if (railHeightPx <= 0 || letters.isEmpty()) return null
        val frac = (y / railHeightPx.toFloat()).coerceIn(0f, 0.9999f)
        val index = (frac * letters.size).toInt().coerceIn(0, letters.lastIndex)
        return letters[index]
    }

    Row(
        modifier = modifier.fillMaxHeight(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(visible = activeLetter != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 6.dp,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = activeLetter?.toString().orEmpty(),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxHeight()
                .width(38.dp)
                .clip(RoundedCornerShape(19.dp))
                .background(
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                        alpha = if (activeLetter != null) 0.78f else 0.36f
                    )
                )
                .onSizeChanged { railHeightPx = it.height }
                .pointerInput(letters) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        val initialHit = letterAtY(down.position.y)
                        if (initialHit != null) {
                            activeLetter = initialHit
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onJumpToLetter(initialHit, true)
                        }
                        var currentHit = initialHit
                        val pointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            val hit = letterAtY(change.position.y)
                            if (hit != null && hit != currentHit) {
                                currentHit = hit
                                activeLetter = hit
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onJumpToLetter(hit, false)
                            }
                        }
                        activeLetter = null
                    }
                }
        ) {
            val perLetterHeight = maxHeight / letters.size.coerceAtLeast(1)
            val fontSize = when {
                perLetterHeight >= 22.dp -> 14.sp
                perLetterHeight >= 18.dp -> 13.sp
                perLetterHeight >= 14.dp -> 12.sp
                else -> 10.5.sp
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.SpaceEvenly,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                letters.forEach { letter ->
                    val isActive = letter == activeLetter
                    Text(
                        text = letter.toString(),
                        fontSize = if (isActive) (fontSize.value + 1.5f).sp else fontSize,
                        lineHeight = fontSize,
                        fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.SemiBold,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier
                            .background(
                                color = if (isActive) MaterialTheme.colorScheme.primary.copy(alpha = 0.24f) else Color.Transparent,
                                shape = CircleShape
                            )
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun LibraryFastScrollBar(
    listState: androidx.compose.foundation.lazy.LazyListState,
    totalCount: Int,
    labelForIndex: (Int) -> String? = { null },
    modifier: Modifier = Modifier
) {
    if (totalCount <= 1) return
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableStateOf(0f) }
    var trackHeightPx by remember { mutableStateOf(0) }
    var lastHapticIndex by remember { mutableStateOf(-1) }

    val scrollFraction by remember(listState, totalCount) {
        derivedStateOf {
            val maxIndex = (totalCount - 1).coerceAtLeast(1)
            (listState.firstVisibleItemIndex.toFloat() / maxIndex.toFloat()).coerceIn(0f, 1f)
        }
    }
    val displayFraction = if (isDragging) dragFraction else scrollFraction
    val activeIdx = (displayFraction * (totalCount - 1)).roundToInt().coerceIn(0, (totalCount - 1).coerceAtLeast(0))
    val activeBubbleLabel = if (isDragging) labelForIndex(activeIdx) ?: "${activeIdx + 1}" else null

    val thumbHeightDp = 52.dp
    val thumbHeightPx = remember(density) { with(density) { thumbHeightDp.roundToPx() } }

    Row(
        modifier = modifier.fillMaxHeight(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        AnimatedVisibility(visible = activeBubbleLabel != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shadowElevation = 6.dp,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = activeBubbleLabel.orEmpty(),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .fillMaxHeight()
                .width(34.dp)
                .onSizeChanged { trackHeightPx = it.height }
                .pointerInput(totalCount) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                        isDragging = true
                        val maxTravel = (trackHeightPx - thumbHeightPx).coerceAtLeast(1)
                        fun applyY(y: Float, animate: Boolean) {
                            val frac = ((y - thumbHeightPx * 0.5f) / maxTravel.toFloat()).coerceIn(0f, 1f)
                            dragFraction = frac
                            val idx = (frac * (totalCount - 1)).roundToInt().coerceIn(0, totalCount - 1)
                            if (idx != lastHapticIndex) {
                                lastHapticIndex = idx
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            scope.launch {
                                if (animate) listState.animateScrollToItem(idx)
                                else listState.scrollToItem(idx)
                            }
                        }
                        applyY(down.position.y, true)
                        val pointerId = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pointerId }
                                ?: event.changes.firstOrNull()
                                ?: break
                            if (!change.pressed) {
                                change.consume()
                                break
                            }
                            change.consume()
                            applyY(change.position.y, false)
                        }
                        isDragging = false
                        lastHapticIndex = -1
                    }
                },
            contentAlignment = Alignment.TopEnd
        ) {
            // Subtle vertical track
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp)
                    .width(4.dp)
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.30f))
            )
            // Draggable glowing pill thumb
            val thumbOffsetY = ((trackHeightPx - thumbHeightPx).coerceAtLeast(0) * displayFraction).roundToInt()
            Box(
                modifier = Modifier
                    .offset { IntOffset(0, thumbOffsetY) }
                    .padding(end = 2.dp)
                    .width(if (isDragging) 10.dp else 8.dp)
                    .height(thumbHeightDp)
                    .clip(CircleShape)
                    .background(
                        MaterialTheme.colorScheme.primary.copy(alpha = if (isDragging) 1f else 0.78f)
                    )
            )
        }
    }
}

@Composable
private fun SwipeToHideTrackRow(
    enabled: Boolean,
    onHide: () -> Unit,
    onAddToQueue: (() -> Unit)? = null,
    playNextMode: Boolean = false,
    content: @Composable () -> Unit
) {
    if (!enabled) {
        content()
        return
    }
    val haptic = LocalHapticFeedback.current
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onHide()
                    true
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    if (onAddToQueue != null) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        onAddToQueue()
                    }
                    false
                }
                else -> false
            }
        }
    )
    SwipeToDismissBox(
        state = dismissState,
        enableDismissFromStartToEnd = true,
        enableDismissFromEndToStart = onAddToQueue != null,
        backgroundContent = {
            val dir = dismissState.dismissDirection
            val isHide = dir == SwipeToDismissBoxValue.StartToEnd
            val isQueue = dir == SwipeToDismissBoxValue.EndToStart && onAddToQueue != null
            val bgColor = when {
                isHide -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.88f)
                isQueue -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.90f)
                else -> Color.Transparent
            }
            val contentColor = when {
                isQueue -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSecondaryContainer
            }
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 8.dp, vertical = 2.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(bgColor)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (isQueue) Arrangement.End else Arrangement.Start
            ) {
                if (isHide) {
                    Icon(
                        imageVector = Icons.Filled.VisibilityOff,
                        contentDescription = stringResource(R.string.hidden_move_to_hidden_swipe),
                        tint = contentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.hidden_move_to_hidden_swipe),
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                } else if (isQueue) {
                    val queueLabel = stringResource(if (playNextMode) R.string.swipe_play_next else R.string.swipe_add_to_queue)
                    Text(
                        text = queueLabel,
                        style = MaterialTheme.typography.labelLarge,
                        color = contentColor,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Spacer(Modifier.width(10.dp))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                        contentDescription = queueLabel,
                        tint = contentColor,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        },
        content = { content() }
    )
}

