package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.media.AudioManager
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ArtSongApplication
import com.example.data.local.DiscordArtworkSource
import com.example.data.local.DiscordStatusType
import com.example.data.local.GoogleAuthState
import com.example.data.local.HiddenAlbumArtistRecord
import com.example.data.local.HiddenFolderRecord
import com.example.data.local.IntegrationsUiState
import com.example.data.model.AddonServer
import com.example.data.model.AppMode
import com.example.data.model.AudioPipelineState
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.BrowseDetailUiState
import com.example.data.model.DacProfile
import com.example.data.model.DownloadFormatOption
import com.example.data.model.DownloadOptionsSheetState
import com.example.data.model.DownloadQuality
import com.example.data.model.DownloadRequestOptions
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.data.model.HomeFeedUiState
import com.example.data.model.HomeMusicSource
import com.example.data.model.HomeShelfItem
import com.example.data.model.LibraryFolder
import com.example.data.model.LyricsDocument
import com.example.data.model.MoodPlaylistsUiState
import com.example.data.model.MusicSourcesState
import com.example.data.model.OnlineMoodOption
import com.example.data.model.OpenMusicProvider
import com.example.data.model.PartySessionState
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrackCrossRef
import com.example.data.model.ShelfItemType
import com.example.data.model.SourceTestResult
import com.example.data.model.SourceType
import com.example.data.model.TasteMemory
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.remote.OpenMusicFeedHelper
import com.example.data.remote.SpotifyPlaylistSummary
import com.example.data.repository.OnlineCoverArtResult
import com.example.data.repository.SearchNormalizer
import com.example.playback.DetectedOutputDevice
import com.example.playback.PlaybackUiState
import com.example.playback.RepeatModeState
import com.example.playback.VoiceCommandAction
import com.example.playback.VoiceCommandProcessor
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import coil.imageLoader
import com.example.data.repository.LocalScanOptions
import com.example.playback.StreamCacheProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class LibraryTab(val label: String) {
    TRACKS("Tracks"),
    LIKED("Liked & Favorite"),
    ALBUM_ARTISTS("Album Artists"),
    DOWNLOADS("Downloads"),
    HIDDEN("Hidden")
}

enum class SearchSource(val label: String) {
    ONLINE("Online"),
    LIBRARY("Offline"),
    ADDON("Add-on")
}

data class CachedSongEntry(
    val cacheKey: String,
    val track: Track,
    val sizeBytes: Long
)

class ArtSongViewModel(application: Application) : AndroidViewModel(application) {
    private val container = (application as ArtSongApplication).container
    private val trackDao = container.database.trackDao()
    private val playlistDao = container.database.playlistDao()
    private val folderDao = container.database.folderDao()
    private val dacProfileDao = container.database.dacProfileDao()
    private val downloadDao = container.database.downloadDao()
    private val addonServerDao = container.database.addonServerDao()
    private val tasteMemoryDao = container.database.tasteMemoryDao()

    val preferences: StateFlow<UserPreferences> = container.prefsRepo.preferencesFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    val playbackState: StateFlow<PlaybackUiState> = container.playbackManager.uiState
    val playbackPositionMs: StateFlow<Long> = container.playbackManager.positionMs
    val pipelineState: StateFlow<AudioPipelineState> = container.audioPipeline.pipelineState
    val activeOutputDevice: StateFlow<DetectedOutputDevice> = container.audioPipeline.activeDevice
    val availableOutputs: StateFlow<List<DetectedOutputDevice>> = container.audioPipeline.availableOutputs
    val partyState: StateFlow<PartySessionState> = container.playbackManager.partyState
    val diagnosticLogs: StateFlow<List<String>> = container.logger.logs

    private val _downloadSheetState = MutableStateFlow<DownloadOptionsSheetState?>(null)
    val downloadSheetState: StateFlow<DownloadOptionsSheetState?> = _downloadSheetState.asStateFlow()
    private var downloadFormatsJob: Job? = null

    private val _songCacheBytes = MutableStateFlow(0L)
    val songCacheBytes: StateFlow<Long> = _songCacheBytes.asStateFlow()

    private val _imageCacheBytes = MutableStateFlow(0L)
    val imageCacheBytes: StateFlow<Long> = _imageCacheBytes.asStateFlow()

    private val _cachedOnlineSongs = MutableStateFlow<List<CachedSongEntry>>(emptyList())
    val cachedOnlineSongs: StateFlow<List<CachedSongEntry>> = _cachedOnlineSongs.asStateFlow()

    val visibleTracks: StateFlow<List<Track>> = trackDao.observeVisibleTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val likedTracks: StateFlow<List<Track>> = trackDao.observeLikedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hiResTracks: StateFlow<List<Track>> = trackDao.observeHiResTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyAddedTracks: StateFlow<List<Track>> = trackDao.observeRecentlyAddedTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayedTracks: StateFlow<List<Track>> = combine(
        container.recentPlaysStore.recentTracks,
        trackDao.observeRecentlyPlayedTracks()
    ) { storeList, daoList ->
        (storeList + daoList)
            .sortedByDescending { it.lastPlayedAt }
            .distinctBy { it.id }
            .take(24)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hiddenTracks: StateFlow<List<Track>> = trackDao.observeHiddenTracks()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val hiddenFolders: StateFlow<List<HiddenFolderRecord>> = container.excludedTracksStore.hiddenFoldersFlow

    val hiddenAlbumArtists: StateFlow<List<HiddenAlbumArtistRecord>> = container.excludedTracksStore.hiddenAlbumArtistsFlow

    val playlists: StateFlow<List<Playlist>> = playlistDao.observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlistTracksMap: StateFlow<Map<String, List<Track>>> = combine(
        playlistDao.observeAllCrossRefs(),
        visibleTracks
    ) { refs, tracksList ->
        val byId = tracksList.associateBy { it.id }
        refs.groupBy { it.playlistId }
            .mapValues { (_, list) -> list.mapNotNull { byId[it.trackId] } }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val folders: StateFlow<List<LibraryFolder>> = folderDao.observeFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val dacProfiles: StateFlow<List<DacProfile>> = dacProfileDao.observeProfiles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloads: StateFlow<List<DownloadTask>> = downloadDao.observeDownloads()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val downloadMetas: StateFlow<Map<String, com.example.data.repository.DownloadTaskMeta>> =
        container.downloadManager.downloadMetasFlow

    val addonServers: StateFlow<List<AddonServer>> = addonServerDao.observeServers()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val tasteMemory: StateFlow<TasteMemory?> = tasteMemoryDao.observeMemory("Primary Listener")
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _lyricsDoc = MutableStateFlow<LyricsDocument?>(null)
    val lyricsDoc: StateFlow<LyricsDocument?> = _lyricsDoc.asStateFlow()
    private var lyricsLoadJob: Job? = null
    private var lyricsRequestVersion: Long = 0L

    private val _previousLyricsOffsetMs = MutableStateFlow<Long?>(null)
    val canUndoLyricsSync: StateFlow<Boolean> = MutableStateFlow(false).apply {
        viewModelScope.launch {
            _previousLyricsOffsetMs.collect { value = it != null }
        }
    }

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchSource = MutableStateFlow(SearchSource.ONLINE)
    val searchSource: StateFlow<SearchSource> = _searchSource.asStateFlow()

    private val _onlineResults = MutableStateFlow<List<Track>>(emptyList())
    private val _onlinePlaylists = MutableStateFlow<List<HomeShelfItem>>(emptyList())
    private val _onlineSourceNote = MutableStateFlow("")
    private val _addonResults = MutableStateFlow<List<Track>>(emptyList())
    private val _addonSourceNote = MutableStateFlow("")

    val searchOnlinePlaylists: StateFlow<List<HomeShelfItem>> = _onlinePlaylists.asStateFlow()

    private var lastOnlineSearchedQuery: String? = null
    private var lastAddonSearchedQuery: String? = null

    val streamingResults: StateFlow<List<Track>> = combine(
        _searchSource,
        _onlineResults,
        _addonResults
    ) { source, online, addon ->
        when (source) {
            SearchSource.ONLINE -> online
            SearchSource.ADDON -> addon
            SearchSource.LIBRARY -> emptyList()
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val streamingSourceNote: StateFlow<String> = combine(
        _searchSource,
        _onlineSourceNote,
        _addonSourceNote
    ) { source, onlineNote, addonNote ->
        when (source) {
            SearchSource.ONLINE -> onlineNote
            SearchSource.ADDON -> addonNote
            SearchSource.LIBRARY -> ""
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    private val _isSearchingStream = MutableStateFlow(false)
    val isSearchingStream: StateFlow<Boolean> = _isSearchingStream.asStateFlow()

    // Unified Home tab search (Y Music)
    private val _homeSearchQuery = MutableStateFlow("")
    val homeSearchQuery: StateFlow<String> = _homeSearchQuery.asStateFlow()

    private val _homeMusicSource = MutableStateFlow(HomeMusicSource.Y_MUSIC)
    val homeMusicSource: StateFlow<HomeMusicSource> = _homeMusicSource.asStateFlow()

    private val _homeYtmResults = MutableStateFlow<List<Track>>(emptyList())
    private val _homeOpenResults = MutableStateFlow<List<Track>>(emptyList())
    private val _homeOpenCounts = MutableStateFlow<Map<OpenMusicProvider, Int>>(emptyMap())
    private val _homeYtmError = MutableStateFlow<String?>(null)
    private val _homeOpenError = MutableStateFlow<String?>(null)

    private var lastHomeYtmQuery: String? = null
    private var lastHomeOpenQuery: String? = null
    private var homeDebounceJob: Job? = null
    private var homeSearchJob: Job? = null

    private val _isSearchingHome = MutableStateFlow(false)
    val isSearchingHome: StateFlow<Boolean> = _isSearchingHome.asStateFlow()

    val homeSearchResults: StateFlow<List<Track>> = _homeYtmResults.asStateFlow()

    private val _homeSearchPlaylists = MutableStateFlow<List<HomeShelfItem>>(emptyList())
    val homeSearchPlaylists: StateFlow<List<HomeShelfItem>> = _homeSearchPlaylists.asStateFlow()

    val homeSearchSourceNote: StateFlow<String> = _homeYtmResults
        .map { ytm -> if (ytm.isNotEmpty()) "Y Music (${ytm.size})" else "" }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val homeSearchError: StateFlow<String?> = _homeYtmError.asStateFlow()

    // Online tab Mood selection playlists
    private val _selectedMoodId = MutableStateFlow(OnlineMoodOption.DEFAULT_MOODS.first().id)
    val selectedMoodId: StateFlow<String> = _selectedMoodId.asStateFlow()

    private val _moodPlaylistsState = MutableStateFlow<MoodPlaylistsUiState>(MoodPlaylistsUiState.Idle)
    val moodPlaylistsState: StateFlow<MoodPlaylistsUiState> = _moodPlaylistsState.asStateFlow()
    private val moodPlaylistsCache = java.util.concurrent.ConcurrentHashMap<String, List<HomeShelfItem>>()
    private var moodPlaylistsJob: Job? = null

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _statusBanner = MutableStateFlow<String?>(null)
    val statusBanner: StateFlow<String?> = _statusBanner.asStateFlow()

    private val _selectedTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val selectedTrackIds: StateFlow<Set<String>> = _selectedTrackIds.asStateFlow()

    private val _isInitialLoading = MutableStateFlow(true)
    val isInitialLoading: StateFlow<Boolean> = _isInitialLoading.asStateFlow()

    val googleAuthState: StateFlow<GoogleAuthState> = container.youTubeMusicRepository.authState
    val integrationsState: StateFlow<IntegrationsUiState> = container.integrationsStore.state
    private val _integrationBusy = MutableStateFlow(false)
    val integrationBusy: StateFlow<Boolean> = _integrationBusy.asStateFlow()
    private val _spotifyPlaylists = MutableStateFlow<List<SpotifyPlaylistSummary>>(emptyList())
    val spotifyPlaylists: StateFlow<List<SpotifyPlaylistSummary>> = _spotifyPlaylists.asStateFlow()
    val readyStreamVideoIds: StateFlow<Set<String>> = container.youTubeMusicRepository.readyStreamVideoIds
    val trackVideoAvailability: StateFlow<Map<String, Boolean>> = container.youTubeMusicRepository.videoAvailability
    val readyOpenTrackIds: StateFlow<Set<String>> = container.openMusicRepository.readyTrackIds
    val musicSourcesState: StateFlow<MusicSourcesState> = container.openMusicRepository.sourcesState

    private val _sourceActionBusy = MutableStateFlow(false)
    val sourceActionBusy: StateFlow<Boolean> = _sourceActionBusy.asStateFlow()

    private val _lastSourceTestResult = MutableStateFlow<SourceTestResult?>(null)
    val lastSourceTestResult: StateFlow<SourceTestResult?> = _lastSourceTestResult.asStateFlow()

    private val _homeFeedState = MutableStateFlow<HomeFeedUiState>(HomeFeedUiState.Loading)
    val homeFeedState: StateFlow<HomeFeedUiState> = _homeFeedState.asStateFlow()

    private val _openMusicFeedState = MutableStateFlow<HomeFeedUiState>(HomeFeedUiState.Loading)
    val openMusicFeedState: StateFlow<HomeFeedUiState> = _openMusicFeedState.asStateFlow()
    private var openFeedJob: Job? = null
    private var openMixRefreshJob: Job? = null

    private val _browseDetailState = MutableStateFlow<BrowseDetailUiState>(BrowseDetailUiState.Hidden)
    val browseDetailState: StateFlow<BrowseDetailUiState> = _browseDetailState.asStateFlow()

    private val _signInBannerDismissed = MutableStateFlow(false)
    val signInBannerDismissed: StateFlow<Boolean> = _signInBannerDismissed.asStateFlow()

    private val _isNowPlayingOpen = MutableStateFlow(false)
    val isNowPlayingOpen: StateFlow<Boolean> = _isNowPlayingOpen.asStateFlow()

    fun setNowPlayingOpen(open: Boolean) {
        _isNowPlayingOpen.value = open
    }

    fun clearRecentlyPlayed() {
        viewModelScope.launch {
            container.recentPlaysStore.clearHistory()
        }
    }

    val localSearchMatches: StateFlow<List<Track>> = combine(visibleTracks, _searchQuery) { tracks, q ->
        tracks.filter { SearchNormalizer.matchesTrack(it, q) }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    init {
        viewModelScope.launch {
            visibleTracks.collect { list ->
                if (list.isNotEmpty()) {
                    _isInitialLoading.value = false
                    container.onlineArtworkResolver.scheduleBackfillForTracks(list)
                }
            }
        }
        viewModelScope.launch {
            recentlyPlayedTracks.collect { recents ->
                if (recents.isNotEmpty()) {
                    container.onlineArtworkResolver.scheduleBackfillForTracks(recents)
                }
            }
        }
        viewModelScope.launch {
            var lastId: String? = null
            playbackState.collect { state ->
                val cur = state.currentTrack
                if (cur != null && cur.id != lastId) {
                    lastId = cur.id
                    loadLyrics(cur)
                    launch { container.onlineArtworkResolver.resolveHdForNowPlaying(cur) }
                }
            }
        }
        viewModelScope.launch {
            readyStreamVideoIds.collect {
                val currentResults = _onlineResults.value
                if (currentResults.isNotEmpty()) {
                    var changed = false
                    val patched = currentResults.map { track ->
                        if (track.isYouTubeMusicTrack) {
                            val hit = container.youTubeMusicRepository.peekCachedTrack(track)
                            if (hit != null && trackMetadataDiffers(track, hit)) {
                                changed = true
                                hit
                            } else track
                        } else track
                    }
                    if (changed) {
                        _onlineResults.value = patched
                    }
                }
                val currentHomeYtm = _homeYtmResults.value
                if (currentHomeYtm.isNotEmpty()) {
                    var homeChanged = false
                    val patchedHome = currentHomeYtm.map { track ->
                        if (track.isYouTubeMusicTrack) {
                            val hit = container.youTubeMusicRepository.peekCachedTrack(track)
                            if (hit != null && trackMetadataDiffers(track, hit)) {
                                homeChanged = true
                                hit
                            } else track
                        } else track
                    }
                    if (homeChanged) {
                        _homeYtmResults.value = patchedHome
                    }
                }
            }
        }
        viewModelScope.launch {
            readyOpenTrackIds.collect {
                val currentHomeOpen = _homeOpenResults.value
                if (currentHomeOpen.isNotEmpty()) {
                    var changed = false
                    val patched = currentHomeOpen.map { track ->
                        if (track.isOpenMusicTrack) {
                            val hit = container.openMusicRepository.peekCachedTrack(track)
                            if (hit != null && trackMetadataDiffers(track, hit)) {
                                changed = true
                                hit
                            } else track
                        } else track
                    }
                    if (changed) {
                        _homeOpenResults.value = patched
                    }
                }
            }
        }
        container.downloadManager.onDownloadStatusChanged = { _, success, isPublic, message ->
            viewModelScope.launch {
                _statusBanner.value = message
                if (success && isPublic && container.scanner.hasAudioPermission()) {
                    container.scanner.scanMediaStore(currentScanOptions(), respectExclusions = true)
                }
            }
        }
        refreshStorageStats()
        loadHomeFeed(forceRefresh = false)
        selectMood(OnlineMoodOption.DEFAULT_MOODS.first())
        viewModelScope.launch {
            delay(250L)
            syncDownloadedPlaylistsIfDue(force = false)
        }
    }

    override fun onCleared() {
        container.downloadManager.onDownloadStatusChanged = null
        super.onCleared()
    }

    fun dismissSignInBanner() {
        _signInBannerDismissed.value = true
    }

    private var prewarmFlushJob: Job? = null
    private val pendingPrewarmTracks = LinkedHashMap<String, Track>()

    fun prewarmVisibleTracks(tracks: List<Track>) {
        val activeTrackId = playbackState.value.currentTrack?.id
        val ytmRepo = container.youTubeMusicRepository

        val candidates = tracks
            .filter { track ->
                if (track.id == activeTrackId) return@filter false
                if (track.isOpenMusicTrack) return@filter false
                if (!track.uri.startsWith("ytm://") && !track.uri.contains("/streams/")) return@filter false
                if (ytmRepo.isTrackPrewarmed(track)) return@filter false
                track.uri.startsWith("ytm://") || track.uri.contains("/streams/") || track.id.startsWith("ytm_")
            }
            .distinctBy { it.id }
            .take(32)
        if (candidates.isEmpty()) return
        for (c in candidates) {
            pendingPrewarmTracks[c.id] = c
        }
        while (pendingPrewarmTracks.size > 48) {
            val eldestKey = pendingPrewarmTracks.entries.firstOrNull()?.key ?: break
            pendingPrewarmTracks.remove(eldestKey)
        }
        // Accumulate visible tracks across multiple shelves/lists without cancelling in-flight resolution
        if (prewarmFlushJob?.isActive == true) return
        prewarmFlushJob = viewModelScope.launch {
            delay(65)
            while (pendingPrewarmTracks.isNotEmpty()) {
                val batch = pendingPrewarmTracks.values.toList().take(32)
                batch.forEach { pendingPrewarmTracks.remove(it.id) }
                ytmRepo.prewarmVisibleTracks(
                    batch,
                    activeVideoId = container.playbackManager.currentPlayingVideoId()
                )
                if (pendingPrewarmTracks.isNotEmpty()) delay(40)
            }
        }
    }

    fun prewarmVisibleShelfItems(items: List<HomeShelfItem>) {
        val tracks = items
            .filter { !it.videoId.isNullOrBlank() }
            .map { it.toTrack() }
        prewarmVisibleTracks(tracks)
    }

    fun loadHomeFeed(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            val current = _homeFeedState.value
            if (current is HomeFeedUiState.Loaded) {
                _homeFeedState.value = current.copy(isRefreshing = true, errorBanner = null)
            } else {
                _homeFeedState.value = HomeFeedUiState.Loading
            }

            val res = container.youTubeMusicRepository.getHomeFeed(forceRefresh = forceRefresh)
            res.fold(
                onSuccess = { feedResult ->
                    _homeFeedState.value = HomeFeedUiState.Loaded(
                        shelves = feedResult.feed.shelves,
                        continuationToken = feedResult.feed.continuationToken,
                        isRefreshing = false,
                        isLoadingMore = false,
                        isFromCache = feedResult.fromCache,
                        lastUpdatedMs = feedResult.feed.fetchedAtMs,
                        isSignedInFeed = feedResult.feed.isSignedInFeed,
                        errorBanner = feedResult.staleWarning
                    )
                    prewarmVisibleShelfItems(
                        feedResult.feed.shelves.take(5).flatMap { it.items.take(6) }
                    )
                    // Prewarm visible Home playlist/album collections & top moods for instant opens
                    val homeCollections = feedResult.feed.shelves
                        .take(6)
                        .flatMap { it.items }
                        .filter { !it.browseId.isNullOrBlank() && it.itemType != ShelfItemType.SONG }
                    container.youTubeMusicRepository.prewarmBrowseDetails(homeCollections, maxCount = 8)
                    container.youTubeMusicRepository.prewarmMoodPlaylists(OnlineMoodOption.DEFAULT_MOODS.take(4))
                },
                onFailure = { err ->
                    if (current is HomeFeedUiState.Loaded && current.shelves.isNotEmpty()) {
                        _homeFeedState.value = current.copy(
                            isRefreshing = false,
                            errorBanner = err.message ?: "Could not refresh Online Music feed"
                        )
                    } else {
                        _homeFeedState.value = HomeFeedUiState.Error(
                            err.message ?: "Unable to reach Online Music. Check your internet connection."
                        )
                    }
                }
            )
        }
    }

    private fun collectOpenMusicSeedTracks(): List<Track> {
        return (container.recentPlaysStore.recentTracks.value +
            recentlyPlayedTracks.value +
            likedTracks.value)
            .distinctBy { it.id }
            .take(24)
    }

    fun loadOpenMusicFeed(forceRefresh: Boolean = false) {
        openFeedJob?.cancel()
        _openMusicFeedState.value = HomeFeedUiState.Loaded(
            shelves = emptyList(),
            continuationToken = null,
            isRefreshing = false,
            isLoadingMore = false,
            isFromCache = false,
            lastUpdatedMs = System.currentTimeMillis(),
            isSignedInFeed = false,
            errorBanner = null
        )
    }

    fun refreshOpenMusicMix() {
        openMixRefreshJob?.cancel()
    }

    // ---- Music Sources configuration ----

    private fun onMusicSourcesChanged() {
        _homeOpenResults.value = emptyList()
        _homeOpenCounts.value = emptyMap()
        _homeOpenError.value = null
        lastHomeOpenQuery = null
    }

    fun clearLastSourceTestResult() {
        _lastSourceTestResult.value = null
    }

    fun setInternetArchiveEnabled(enabled: Boolean) {
        container.openMusicRepository.setInternetArchiveEnabled(enabled)
        onMusicSourcesChanged()
    }

    fun setJamendoEnabled(enabled: Boolean) {
        container.openMusicRepository.setJamendoEnabled(enabled)
        onMusicSourcesChanged()
    }

    fun setSubsonicEnabled(enabled: Boolean) {
        container.openMusicRepository.setSubsonicEnabled(enabled)
        onMusicSourcesChanged()
    }

    fun setJellyfinEnabled(enabled: Boolean) {
        container.openMusicRepository.setJellyfinEnabled(enabled)
        onMusicSourcesChanged()
    }

    fun testInternetArchive() = runSourceAction { container.openMusicRepository.testInternetArchive() }

    fun testJamendo() = runSourceAction { container.openMusicRepository.testJamendo() }

    fun testSubsonic() = runSourceAction { container.openMusicRepository.testSubsonicSaved() }

    fun testAndSaveSubsonic(url: String, username: String, password: String) =
        runSourceAction(refreshOnSuccess = true) {
            container.openMusicRepository.testAndSaveSubsonic(url, username, password)
        }

    fun disconnectSubsonic() {
        container.openMusicRepository.disconnectSubsonic()
        _lastSourceTestResult.value = null
        _statusBanner.value = "Disconnected Navidrome / Subsonic"
        onMusicSourcesChanged()
    }

    fun testJellyfin() = runSourceAction { container.openMusicRepository.testJellyfin() }

    fun signInAndSaveJellyfin(url: String, username: String, password: String) =
        runSourceAction(refreshOnSuccess = true) {
            container.openMusicRepository.signInAndSaveJellyfin(url, username, password)
        }

    fun disconnectJellyfin() {
        container.openMusicRepository.disconnectJellyfin()
        _lastSourceTestResult.value = null
        _statusBanner.value = "Disconnected Jellyfin"
        onMusicSourcesChanged()
    }

    private fun runSourceAction(
        refreshOnSuccess: Boolean = false,
        block: suspend () -> SourceTestResult
    ) {
        if (_sourceActionBusy.value) return
        viewModelScope.launch {
            _sourceActionBusy.value = true
            try {
                val res = block()
                _lastSourceTestResult.value = res
                _statusBanner.value = res.message
                if (res.ok && refreshOnSuccess) {
                    onMusicSourcesChanged()
                }
            } finally {
                _sourceActionBusy.value = false
            }
        }
    }

    fun loadMoreHomeFeed() {
        val current = _homeFeedState.value as? HomeFeedUiState.Loaded ?: return
        val token = current.continuationToken ?: return
        if (current.isLoadingMore || current.isRefreshing) return

        viewModelScope.launch {
            _homeFeedState.value = current.copy(isLoadingMore = true)
            val res = container.youTubeMusicRepository.loadMoreHome(token)
            res.fold(
                onSuccess = { nextPage ->
                    val latest = _homeFeedState.value as? HomeFeedUiState.Loaded ?: return@fold
                    val combined = (latest.shelves + nextPage.shelves).distinctBy { "${it.title}_${it.id}" }
                    _homeFeedState.value = latest.copy(
                        shelves = combined,
                        continuationToken = nextPage.continuationToken,
                        isLoadingMore = false
                    )
                },
                onFailure = { err ->
                    val latest = _homeFeedState.value as? HomeFeedUiState.Loaded ?: return@fold
                    _homeFeedState.value = latest.copy(
                        isLoadingMore = false,
                        errorBanner = "Could not load more shelves: ${err.message ?: "Network error"}"
                    )
                }
            )
        }
    }

    fun openShelfOrBrowse(
        title: String,
        browseId: String?,
        params: String? = null,
        fallbackItems: List<HomeShelfItem> = emptyList()
    ) {
        if (browseId.isNullOrBlank()) {
            val detail = BrowseCollectionDetail(
                browseId = "shelf_${title.hashCode()}",
                title = title,
                subtitle = "${fallbackItems.size} items",
                itemType = ShelfItemType.PLAYLIST,
                tracks = fallbackItems.filter { it.itemType == ShelfItemType.SONG || !it.videoId.isNullOrBlank() },
                subShelves = emptyList()
            )
            _browseDetailState.value = BrowseDetailUiState.Loaded(detail)
            prewarmVisibleShelfItems(detail.tracks.take(12))
            return
        }

        val cached = container.youTubeMusicRepository.peekCachedBrowseDetail(browseId, params)
        if (cached != null) {
            val populated = if (cached.tracks.isEmpty() && cached.subShelves.isEmpty() && fallbackItems.isNotEmpty()) {
                cached.copy(tracks = fallbackItems)
            } else cached
            _browseDetailState.value = BrowseDetailUiState.Loaded(populated)
            prewarmVisibleShelfItems(populated.tracks.take(20))
            // Silently refresh stale-while-revalidate entries without showing a spinner
            if (!container.youTubeMusicRepository.isBrowseDetailFresh(browseId, params)) {
                viewModelScope.launch {
                    container.youTubeMusicRepository.getBrowseDetail(browseId, params, forceRefresh = true).onSuccess { fresh ->
                        val active = _browseDetailState.value as? BrowseDetailUiState.Loaded
                        if (active?.detail?.browseId == browseId && (fresh.tracks.isNotEmpty() || fresh.subShelves.isNotEmpty())) {
                            _browseDetailState.value = BrowseDetailUiState.Loaded(fresh)
                            prewarmVisibleShelfItems(fresh.tracks.take(20))
                        }
                    }
                }
            }
            return
        }

        viewModelScope.launch {
            _browseDetailState.value = BrowseDetailUiState.Loading(title)
            val res = container.youTubeMusicRepository.getBrowseDetail(browseId, params)
            res.fold(
                onSuccess = { detail ->
                    val populated = if (detail.tracks.isEmpty() && detail.subShelves.isEmpty() && fallbackItems.isNotEmpty()) {
                        detail.copy(tracks = fallbackItems)
                    } else detail
                    _browseDetailState.value = BrowseDetailUiState.Loaded(populated)
                    prewarmVisibleShelfItems(populated.tracks.take(20))
                },
                onFailure = { err ->
                    if (fallbackItems.isNotEmpty()) {
                        _browseDetailState.value = BrowseDetailUiState.Loaded(
                            BrowseCollectionDetail(
                                browseId = browseId,
                                title = title,
                                subtitle = "${fallbackItems.size} items",
                                tracks = fallbackItems
                            )
                        )
                    } else {
                        _browseDetailState.value = BrowseDetailUiState.Error(
                            title = title,
                            message = err.message ?: "Failed to load collection",
                            browseId = browseId,
                            params = params
                        )
                    }
                }
            )
        }
    }

    fun loadMoreBrowseDetail() {
        val current = _browseDetailState.value as? BrowseDetailUiState.Loaded ?: return
        val token = current.detail.continuationToken ?: return
        if (current.isLoadingMore) return

        viewModelScope.launch {
            _browseDetailState.value = current.copy(isLoadingMore = true)
            val res = container.youTubeMusicRepository.getBrowseDetail(
                browseId = current.detail.browseId,
                continuationToken = token
            )
            res.fold(
                onSuccess = { next ->
                    val mergedTracks = (current.detail.tracks + next.tracks).distinctBy { it.id }
                    _browseDetailState.value = BrowseDetailUiState.Loaded(
                        detail = current.detail.copy(
                            tracks = mergedTracks,
                            continuationToken = next.continuationToken
                        ),
                        isLoadingMore = false
                    )
                },
                onFailure = {
                    _browseDetailState.value = current.copy(isLoadingMore = false)
                }
            )
        }
    }

    fun closeBrowseDetail() {
        _browseDetailState.value = BrowseDetailUiState.Hidden
    }

    fun playShelfSong(song: HomeShelfItem, shelfItems: List<HomeShelfItem>) {
        val songQueue = shelfItems
            .filter { !it.videoId.isNullOrBlank() }
            .map { it.toTrack() }
            .ifEmpty { listOf(song.toTrack()) }
        val target = songQueue.firstOrNull { it.id == song.trackId } ?: song.toTrack()
        container.playbackManager.playTrack(target, songQueue)
    }

    fun enqueueShelfSongNext(song: HomeShelfItem) {
        container.playbackManager.enqueueNext(song.toTrack())
        _statusBanner.value = "Playing next: ${song.title}"
    }

    fun enqueueShelfSongLater(song: HomeShelfItem) {
        container.playbackManager.enqueueLater(song.toTrack())
        _statusBanner.value = "Added to queue: ${song.title}"
    }

    fun toggleLikeShelfSong(song: HomeShelfItem) {
        if (song.isOpenMusic) {
            val track = song.toTrack()
            val wasLiked = likedTracks.value.any { it.id == track.id }
            toggleLike(track)
            _statusBanner.value = if (!wasLiked) "Liked '${song.title}'" else "Removed '${song.title}' from Liked"
            return
        }
        viewModelScope.launch {
            val saved = container.youTubeMusicRepository.likeOrSaveSong(song)
            container.playbackManager.updateLikedState(saved.id, saved.isLiked, saved.likeOrder)
            container.youTubeMusicRepository.updateOfflineLikedPin(saved, saved.isLiked)
            if (saved.isLiked && preferences.value.appMode == AppMode.ONLINE_AND_LOCAL && preferences.value.downloadLikedSongs) {
                enqueueAutoDownloadIfMissing(saved)
            }
            _statusBanner.value = if (saved.isLiked) "Liked '${song.title}'" else "Removed '${song.title}' from Liked"
        }
    }

    fun downloadShelfSong(song: HomeShelfItem) {
        downloadTrack(song.toTrack())
    }

    fun onGoogleSessionCaptured(rawCookies: String) {
        viewModelScope.launch {
            container.youTubeMusicRepository.onGoogleCookiesCaptured(rawCookies)
            _signInBannerDismissed.value = false
            _statusBanner.value = "Signed in to Online Music"
            loadHomeFeed(forceRefresh = true)
        }
    }

    fun signOutGoogle() {
        viewModelScope.launch {
            container.youTubeMusicRepository.signOutGoogle()
            _statusBanner.value = "Signed out of Google"
            loadHomeFeed(forceRefresh = true)
        }
    }

    // ---- Spotify Integration ----

    fun saveSpotifySession(
        rawSpDc: String,
        accessToken: String? = null,
        expiresAtMs: Long = 0L,
        fromWebView: Boolean = false,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val clean = rawSpDc.trim()
        if (clean.isEmpty()) {
            _statusBanner.value = "Enter a valid Spotify sp_dc cookie"
            onComplete(false)
            return
        }
        viewModelScope.launch {
            _integrationBusy.value = true
            val result = container.spotifyIntegrationClient.verifyAndFetchProfile(
                spDc = clean,
                preferredAccessToken = accessToken,
                preferredExpiresAtMs = expiresAtMs
            )
            result.onSuccess { profile ->
                container.integrationsStore.saveSpotifySpDc(
                    rawSpDc = clean,
                    displayName = profile.displayName,
                    accessToken = profile.accessToken,
                    accessTokenExpiresAtMs = profile.expiresAtMs
                )
                _statusBanner.value = "Connected Spotify as ${profile.displayName}"
                onComplete(true)
            }.onFailure { err ->
                if (fromWebView) {
                    // User completed Spotify WebView sign-in and received a real sp_dc cookie.
                    container.integrationsStore.saveSpotifySpDc(
                        rawSpDc = clean,
                        displayName = "Spotify Account",
                        accessToken = accessToken,
                        accessTokenExpiresAtMs = expiresAtMs
                    )
                    _statusBanner.value = "Spotify connected"
                    onComplete(true)
                } else {
                    _statusBanner.value = err.message ?: "Could not verify Spotify sp_dc session"
                    onComplete(false)
                }
            }
            _integrationBusy.value = false
        }
    }

    fun saveSpotifySpDc(rawSpDc: String, onComplete: (Boolean) -> Unit = {}) {
        saveSpotifySession(rawSpDc = rawSpDc, fromWebView = false, onComplete = onComplete)
    }

    fun disconnectSpotify() {
        container.integrationsStore.clearSpotify()
        _spotifyPlaylists.value = emptyList()
        _statusBanner.value = "Disconnected Spotify"
    }

    fun setDisableSpotifyCanvas(disabled: Boolean) {
        container.integrationsStore.setDisableSpotifyCanvas(disabled)
    }

    fun setPrioritizeSpotifyCanvas(prioritize: Boolean) {
        container.integrationsStore.setPrioritizeSpotifyCanvas(prioritize)
    }

    fun loadSpotifyPlaylists() {
        val spDc = container.integrationsStore.getSpotifySpDc()
        if (spDc.isNullOrBlank()) {
            _statusBanner.value = "Connect Spotify first"
            return
        }
        val cachedAccessToken = container.integrationsStore.getValidSpotifyAccessToken()
        viewModelScope.launch {
            _integrationBusy.value = true
            container.spotifyIntegrationClient.fetchUserPlaylists(
                spDc = spDc,
                preferredAccessToken = cachedAccessToken,
                onTokenRefreshed = { info ->
                    container.integrationsStore.updateSpotifyAccessToken(info.accessToken, info.expiresAtMs)
                }
            )
                .onSuccess { list ->
                    _spotifyPlaylists.value = list
                    container.integrationsStore.updateSpotifyProfile(null, list.size)
                    _statusBanner.value = "Loaded ${list.size} Spotify playlists"
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Failed to load Spotify playlists"
                }
            _integrationBusy.value = false
        }
    }

    fun importSpotifyPlaylist(summary: SpotifyPlaylistSummary) {
        val spDc = container.integrationsStore.getSpotifySpDc()
        if (spDc.isNullOrBlank()) {
            _statusBanner.value = "Connect Spotify first"
            return
        }
        val cachedAccessToken = container.integrationsStore.getValidSpotifyAccessToken()
        viewModelScope.launch {
            _integrationBusy.value = true
            val tracksResult = container.spotifyIntegrationClient.fetchPlaylistTracks(
                spDc = spDc,
                playlistId = summary.id,
                maxTracks = 40,
                preferredAccessToken = cachedAccessToken,
                onTokenRefreshed = { info ->
                    container.integrationsStore.updateSpotifyAccessToken(info.accessToken, info.expiresAtMs)
                }
            )
            tracksResult.onSuccess { entries ->
                val playlistId = "sp_${summary.id}"
                val matchedTracks = mutableListOf<Track>()
                withContext(Dispatchers.IO) {
                    for (entry in entries) {
                        val query = "${entry.artist} ${entry.title}".trim()
                        val match = runCatching {
                            container.youTubeMusicRepository.searchSongs(query).firstOrNull()
                        }.getOrNull()
                        if (match != null) {
                            matchedTracks.add(match)
                        }
                    }
                    if (matchedTracks.isNotEmpty()) {
                        container.database.trackDao().upsertTracks(matchedTracks)
                        container.database.playlistDao().upsertPlaylist(
                            Playlist(
                                id = playlistId,
                                name = summary.name,
                                description = "Imported from Spotify • Playback via YouTube Music",
                                sourceUrl = "https://open.spotify.com/playlist/${summary.id}",
                                sourcePlatform = "Spotify",
                                artworkUri = summary.artworkUrl ?: matchedTracks.firstOrNull()?.artworkUri
                            )
                        )
                        val refs = matchedTracks.distinctBy { it.id }.mapIndexed { idx, t ->
                            PlaylistTrackCrossRef(playlistId = playlistId, trackId = t.id, sortOrder = idx)
                        }
                        container.database.playlistDao().upsertCrossRefs(refs)
                    }
                }
                _statusBanner.value = if (matchedTracks.isNotEmpty()) {
                    "Imported '${summary.name}' (${matchedTracks.size} tracks)"
                } else {
                    "No playable YouTube Music matches found for '${summary.name}'"
                }
            }.onFailure { err ->
                _statusBanner.value = err.message ?: "Could not import Spotify playlist"
            }
            _integrationBusy.value = false
        }
    }

    // ---- Discord Rich Presence Integration ----

    fun saveDiscordToken(rawToken: String, onComplete: (Boolean) -> Unit = {}) {
        val clean = rawToken.trim().removeSurrounding("\"")
        if (clean.isEmpty()) {
            _statusBanner.value = "Enter a valid Discord token"
            onComplete(false)
            return
        }
        viewModelScope.launch {
            _integrationBusy.value = true
            container.discordPresenceClient.verifyToken(clean)
                .onSuccess { displayName ->
                    container.integrationsStore.saveDiscordToken(clean, displayName)
                    _statusBanner.value = "Connected Discord as $displayName"
                    onComplete(true)
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Discord rejected token"
                    onComplete(false)
                }
            _integrationBusy.value = false
        }
    }

    fun disconnectDiscord() {
        container.discordPresenceClient.clearAndDisconnect()
        container.integrationsStore.clearDiscord()
        _statusBanner.value = "Disconnected Discord"
    }

    fun dismissDiscordWarning() {
        container.integrationsStore.dismissDiscordWarning()
    }

    fun updateDiscordPrefs(
        presenceEnabled: Boolean? = null,
        leadWithSong: Boolean? = null,
        showAudioQuality: Boolean? = null,
        showOutputDevice: Boolean? = null,
        artworkSource: DiscordArtworkSource? = null,
        customCardEnabled: Boolean? = null,
        customStatus: DiscordStatusType? = null,
        customWording: String? = null,
        button1Label: String? = null,
        button1Url: String? = null,
        button2Label: String? = null,
        button2Url: String? = null
    ) {
        container.integrationsStore.updateDiscordPrefs(
            presenceEnabled = presenceEnabled,
            leadWithSong = leadWithSong,
            showAudioQuality = showAudioQuality,
            showOutputDevice = showOutputDevice,
            artworkSource = artworkSource,
            customCardEnabled = customCardEnabled,
            customStatus = customStatus,
            customWording = customWording,
            button1Label = button1Label,
            button1Url = button1Url,
            button2Label = button2Label,
            button2Url = button2Url
        )
    }

    // ---- ListenBrainz Scrobbling Integration ----

    fun saveListenBrainzToken(rawToken: String, onComplete: (Boolean) -> Unit = {}) {
        val clean = rawToken.trim()
        if (clean.isEmpty()) {
            _statusBanner.value = "Enter your ListenBrainz user token"
            onComplete(false)
            return
        }
        viewModelScope.launch {
            _integrationBusy.value = true
            container.listenBrainzClient.validateToken(clean)
                .onSuccess { username ->
                    container.integrationsStore.saveListenBrainzToken(clean, username)
                    _statusBanner.value = "Connected ListenBrainz as $username"
                    onComplete(true)
                }
                .onFailure { err ->
                    _statusBanner.value = err.message ?: "Invalid ListenBrainz token"
                    onComplete(false)
                }
            _integrationBusy.value = false
        }
    }

    fun setListenBrainzEnabled(enabled: Boolean) {
        container.integrationsStore.setListenBrainzEnabled(enabled)
    }

    fun disconnectListenBrainz() {
        container.integrationsStore.clearListenBrainz()
        _statusBanner.value = "Disconnected ListenBrainz"
    }

    fun getMediaController() = container.playbackManager.getMediaController()
    val mediaControllerFlow = container.playbackManager.controllerFlow

    fun dismissBanner() {
        _statusBanner.value = null
    }

    fun clearPlaybackError() = container.playbackManager.clearPlaybackError()

    fun showBanner(msg: String) {
        _statusBanner.value = msg
    }

    fun updatePreferences(transform: (UserPreferences) -> UserPreferences) {
        viewModelScope.launch {
            val prev = preferences.value
            container.prefsRepo.update(transform)
            val latest = container.prefsRepo.preferencesFlow.first()
            if (latest.songCacheLimitMb != prev.songCacheLimitMb) {
                withContext(Dispatchers.IO) {
                    container.streamCacheProvider.setCacheLimitMb(latest.songCacheLimitMb)
                }
                refreshStorageStats()
            }
            if (latest.wifiStreamQuality != prev.wifiStreamQuality ||
                latest.mobileStreamQuality != prev.mobileStreamQuality
            ) {
                container.youTubeMusicRepository.clearStreamCache()
            }
            if (latest.appMode == AppMode.ONLINE_AND_LOCAL && !prev.downloadLikedSongs && latest.downloadLikedSongs) {
                syncLikedSongsDownloads()
            }
            if (latest.appMode == AppMode.ONLINE_AND_LOCAL && !prev.keepPlaylistsUpdated && latest.keepPlaylistsUpdated) {
                syncDownloadedPlaylistsIfDue(force = true)
            }
        }
    }

    private fun isTrackAlreadyDownloaded(trackId: String): Boolean {
        return downloads.value.any {
            it.trackId == trackId && (it.status == DownloadStatus.COMPLETED || it.status == DownloadStatus.DOWNLOADING)
        }
    }

    fun pauseDownload(taskId: String) {
        container.downloadManager.pauseDownload(taskId)
    }

    fun resumeDownload(taskId: String) {
        container.downloadManager.resumeDownload(taskId, preferences.value)
    }

    fun stopDownload(taskId: String) {
        container.downloadManager.stopDownload(taskId)
    }

    fun removeDownload(taskId: String) {
        container.downloadManager.removeDownload(taskId)
    }

    fun deleteDownloadAndStorage(taskId: String, deletedTrack: Track, savedUri: String?) {
        container.downloadManager.removeDownload(taskId)
        viewModelScope.launch {
            val candidateUris = buildSet {
                if (deletedTrack.uri.isNotBlank()) add(deletedTrack.uri.trim())
                if (!savedUri.isNullOrBlank()) add(savedUri.trim())
            }
            val matchingLocalTracks = trackDao.getAllTracksSnapshot().filter { existing ->
                val isLocal = existing.sourceType == SourceType.LOCAL ||
                    existing.uri.startsWith("file://") ||
                    existing.uri.startsWith("content://")
                isLocal && (
                    existing.uri.trim() in candidateUris ||
                        (existing.id == deletedTrack.id && deletedTrack.sourceType == SourceType.LOCAL)
                    )
            }
            matchingLocalTracks.forEach { local ->
                trackDao.deleteTrackById(local.id)
                playlistDao.removeTrackFromAllPlaylists(local.id)
                container.recentPlaysStore.removeTrack(local.id)
                container.onlineArtworkResolver.evictTrackArtworkCache(local.id)
                container.playbackManager.removeTrackCompletely(local.id)
            }
            _statusBanner.value = "Deleted '${deletedTrack.title}' from storage"
        }
    }

    private fun enqueueAutoDownloadIfMissing(track: Track, playlistName: String? = null) {
        if (track.sourceType == SourceType.LOCAL && (track.uri.startsWith("file://") || track.uri.startsWith("content://"))) {
            return
        }
        if (isTrackAlreadyDownloaded(track.id)) return
        val prefs = preferences.value
        val reqOpts = DownloadRequestOptions(isVideo = false)
        container.downloadManager.enqueueDownload(track, prefs, playlistName, reqOpts)
    }

    fun syncLikedSongsDownloads() {
        viewModelScope.launch {
            val prefs = preferences.value
            if (prefs.appMode != AppMode.ONLINE_AND_LOCAL || !prefs.downloadLikedSongs) return@launch
            if (prefs.downloadWifiOnly && !container.downloadManager.isWifiConnected()) {
                _statusBanner.value = "Liked songs download waiting for Wi-Fi"
                return@launch
            }
            val missing = likedTracks.value.filter { track ->
                track.sourceType != SourceType.LOCAL && !isTrackAlreadyDownloaded(track.id)
            }
            if (missing.isEmpty()) {
                _statusBanner.value = "All liked songs are already downloaded"
                return@launch
            }
            missing.forEach { track ->
                enqueueAutoDownloadIfMissing(track)
            }
            _statusBanner.value = "Queued ${missing.size} liked song${if (missing.size == 1) "" else "s"} for download"
        }
    }

    fun syncDownloadedPlaylistsIfDue(force: Boolean = false) {
        viewModelScope.launch {
            val prefs = preferences.value
            if (prefs.appMode != AppMode.ONLINE_AND_LOCAL || !prefs.keepPlaylistsUpdated) return@launch
            val twelveHoursMs = 12L * 60L * 60L * 1000L
            val now = System.currentTimeMillis()
            if (!force && now - prefs.lastPlaylistDownloadSyncMs < twelveHoursMs) return@launch
            if (prefs.downloadWifiOnly && !container.downloadManager.isWifiConnected()) {
                if (force) _statusBanner.value = "Playlist download sync waiting for Wi-Fi"
                return@launch
            }
            val trackedIds = prefs.downloadedPlaylistIds
            val allPlaylists = playlists.value.filter { it.syncEnabled || it.id in trackedIds }
            var queued = 0
            allPlaylists.forEach { pl ->
                val tracksInPl = playlistDao.observeTracksForPlaylist(pl.id).first()
                tracksInPl.forEach { track ->
                    if (track.sourceType != SourceType.LOCAL && !isTrackAlreadyDownloaded(track.id)) {
                        enqueueAutoDownloadIfMissing(track, playlistName = pl.name)
                        queued++
                    }
                }
            }
            container.prefsRepo.update { it.copy(lastPlaylistDownloadSyncMs = now) }
            if (force && queued > 0) {
                _statusBanner.value = "Queued $queued new playlist track${if (queued == 1) "" else "s"} for download"
            } else if (force && allPlaylists.isEmpty()) {
                _statusBanner.value = "Playlist auto-sync enabled (checks twice daily)"
            }
        }
    }

    private fun pickDefaultAudioFormat(
        formats: List<DownloadFormatOption>,
        quality: DownloadQuality
    ): String? {
        val audioOnly = formats.filter { !it.isVideo }
        if (audioOnly.isEmpty()) return formats.firstOrNull()?.id
        val preferred = when (quality) {
            DownloadQuality.LOSSLESS -> audioOnly.maxByOrNull { it.bitrateKbps }
            DownloadQuality.HIGH -> audioOnly
                .filter { it.bitrateKbps in 1..(quality.maxAudioBitrateKbps ?: Int.MAX_VALUE) }
                .maxByOrNull { it.bitrateKbps }
                ?: audioOnly.maxByOrNull { it.bitrateKbps }
            DownloadQuality.STANDARD -> audioOnly
                .filter { it.bitrateKbps in 1..(quality.maxAudioBitrateKbps ?: Int.MAX_VALUE) }
                .maxByOrNull { it.bitrateKbps }
                ?: audioOnly.minByOrNull { it.bitrateKbps.takeIf { b -> b > 0 } ?: Int.MAX_VALUE }
        }
        return preferred?.id ?: audioOnly.first().id
    }

    private fun currentScanOptions(): LocalScanOptions {
        val p = preferences.value
        return LocalScanOptions(
            filterNonMusicAudio = p.filterNonMusicAudio,
            skipNomediaFolders = p.skipNomediaFolders,
            ignoreShortAudioSeconds = p.ignoreShortAudioSeconds
        )
    }

    fun refreshStorageStats() {
        viewModelScope.launch(Dispatchers.IO) {
            val songBytes = container.streamCacheProvider.getCacheSizeBytes()
            val imageDir = File(getApplication<Application>().cacheDir, "image_cache")
            val imgBytes = StreamCacheProvider.calculateDirectorySizeBytes(imageDir)
            val rawKeys = container.streamCacheProvider.getCachedResources()
            val knownTracks = trackDao.getAllTracksSnapshot()
            val cachedEntries = rawKeys.mapNotNull { (key, bytes) ->
                val matched = knownTracks.firstOrNull { track ->
                    val derived = StreamCacheProvider.computeCacheKey(extractTrackVideoId(track), track.uri)
                    derived == key || key.startsWith("ytm_${extractTrackVideoId(track)}_") ||
                        (track.id.isNotBlank() && key.startsWith("${track.id}_"))
                } ?: return@mapNotNull null
                CachedSongEntry(cacheKey = key, track = matched, sizeBytes = bytes)
            }.sortedByDescending { it.sizeBytes }

            _songCacheBytes.value = songBytes
            _imageCacheBytes.value = imgBytes
            _cachedOnlineSongs.value = cachedEntries
        }
    }

    private fun extractTrackVideoId(track: Track): String {
        val raw = track.uri
        return when {
            raw.startsWith("ytm://") -> raw.removePrefix("ytm://").substringBefore('?')
            track.id.startsWith("ytm_") -> track.id.removePrefix("ytm_")
            else -> track.id
        }
    }

    fun clearSongCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val freed = container.streamCacheProvider.clearAllCache()
            refreshStorageStats()
            val mb = String.format(java.util.Locale.US, "%.1f", freed / (1024f * 1024f))
            _statusBanner.value = "Cleared song cache ($mb MB freed)"
        }
    }

    fun clearImageCache() {
        viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val imageDir = File(app.cacheDir, "image_cache")
            val before = StreamCacheProvider.calculateDirectorySizeBytes(imageDir)
            runCatching { app.imageLoader.memoryCache?.clear() }
            runCatching { app.imageLoader.diskCache?.clear() }
            runCatching {
                if (imageDir.exists()) imageDir.deleteRecursively()
            }
            refreshStorageStats()
            val mb = String.format(java.util.Locale.US, "%.1f", before / (1024f * 1024f))
            _statusBanner.value = "Cleared image cache ($mb MB freed)"
        }
    }

    fun removeCachedSong(entry: CachedSongEntry) {
        viewModelScope.launch(Dispatchers.IO) {
            container.streamCacheProvider.evictByCacheKey(entry.cacheKey)
            refreshStorageStats()
            _statusBanner.value = "Removed \"${entry.track.title}\" from song cache"
        }
    }

    fun playTrack(track: Track, contextList: List<Track> = visibleTracks.value) {
        if (track.isHidden) {
            _statusBanner.value = "'${track.title}' is hidden. Remove it from Hidden to play."
            return
        }
        val playableContext = contextList.filter { !it.isHidden }
        if (track.isUnresolvedRemoteUri || track.uri.contains("/streams/")) {
            val queue = if (playableContext.any { it.id == track.id }) playableContext else listOf(track) + playableContext
            container.playbackManager.playTrack(track, queue)
        } else {
            container.playbackManager.playTrack(track, playableContext)
        }
    }

    fun shuffleAll(tracks: List<Track>) {
        val playable = tracks.filter { !it.isHidden }
        if (playable.isEmpty()) {
            _statusBanner.value = "Hidden tracks cannot be played until removed from Hidden."
            return
        }
        container.playbackManager.shuffleAndPlay(playable)
    }

    fun togglePlayPause() = container.playbackManager.togglePlayPause()
    fun seekTo(posMs: Long) = container.playbackManager.seekTo(posMs)
    fun skipNext() = container.playbackManager.skipNext()
    fun skipPrevious() = container.playbackManager.skipPrevious()
    fun skipPreviousTrack() = container.playbackManager.skipPrevious(forcePreviousTrack = true)
    fun toggleShuffle() = container.playbackManager.toggleShuffle()
    fun cycleRepeatMode() = container.playbackManager.cycleRepeatMode()
    fun enqueueNext(track: Track) {
        if (track.isHidden) {
            _statusBanner.value = "'${track.title}' is hidden. Remove it from Hidden to play."
            return
        }
        container.playbackManager.enqueueNext(track)
    }
    fun enqueueLater(track: Track) {
        if (track.isHidden) {
            _statusBanner.value = "'${track.title}' is hidden. Remove it from Hidden to play."
            return
        }
        container.playbackManager.enqueueLater(track)
    }
    fun removeFromQueue(idx: Int) = container.playbackManager.removeFromQueue(idx)
    fun undoQueueChange() = container.playbackManager.undoQueueChange()
    fun setVolumePercent(percent: Int) = container.playbackManager.setVolumePercent(percent)
    fun setVoiceDucking(ducked: Boolean) = container.playbackManager.setVoiceDucking(ducked)
    fun toggleVideoMode() = container.playbackManager.toggleVideoMode()
    fun selectVideoQuality(option: com.example.data.model.VideoQualityOption) =
        container.playbackManager.selectVideoQuality(option)
    fun setSleepTimer(minutes: Int?) = container.playbackManager.setSleepTimerMinutes(minutes)

    private var preMuteVolumePercent: Int = 80

    data class VoiceCommandOutcome(
        val success: Boolean,
        val message: String,
        val unknownQuery: String? = null
    )

    suspend fun executeVoiceCommand(
        rawText: String,
        onOpenSearchScreen: () -> Unit,
        onNavigateTab: (String) -> Unit,
        onSetNowPlayingOpen: (Boolean) -> Unit = {}
    ): VoiceCommandOutcome {
        return when (val action = VoiceCommandProcessor.parse(rawText)) {
            is VoiceCommandAction.PlayTyped -> {
                val match = findTracksForTypedVoiceQuery(action.targetType, action.query)
                if (match != null) {
                    val (chosen, queue, label) = match
                    playTrack(chosen, queue)
                    val msg = "Playing $label"
                    _statusBanner.value = msg
                    VoiceCommandOutcome(true, msg)
                } else {
                    val typeLabel = action.targetType.name.lowercase()
                    VoiceCommandOutcome(
                        success = false,
                        message = "Could not find $typeLabel matching \"${action.query}\".",
                        unknownQuery = action.query
                    )
                }
            }

            is VoiceCommandAction.PlayQuery -> {
                val match = findTracksForVoiceQuery(action.query)
                if (match != null) {
                    val (chosen, queue) = match
                    playTrack(chosen, queue)
                    val msg = "Playing: ${chosen.title} — ${chosen.artist}"
                    _statusBanner.value = msg
                    VoiceCommandOutcome(true, msg)
                } else {
                    VoiceCommandOutcome(
                        success = false,
                        message = "Could not find a song matching \"${action.query}\".",
                        unknownQuery = action.query
                    )
                }
            }

            is VoiceCommandAction.PlayNextQuery -> {
                val match = findTracksForVoiceQuery(action.query)
                if (match != null) {
                    val (chosen, _) = match
                    enqueueNext(chosen)
                    val msg = "Playing next: ${chosen.title}"
                    _statusBanner.value = msg
                    VoiceCommandOutcome(true, msg)
                } else {
                    VoiceCommandOutcome(
                        success = false,
                        message = "Could not find a song matching \"${action.query}\".",
                        unknownQuery = action.query
                    )
                }
            }

            is VoiceCommandAction.SearchQuery -> {
                val targetSource = when (action.sourceKey) {
                    "LIBRARY" -> SearchSource.LIBRARY
                    "ADDON" -> SearchSource.ADDON
                    else -> SearchSource.ONLINE
                }
                _searchSource.value = targetSource
                setSearchQuery(action.query)
                if (targetSource != SearchSource.LIBRARY) {
                    if (targetSource == SearchSource.ADDON && addonServers.value.none { it.isEnabled }) {
                        onOpenSearchScreen()
                        return VoiceCommandOutcome(
                            success = false,
                            message = "No enabled add-on servers. Opened search for \"${action.query}\"."
                        )
                    }
                    searchStreaming(targetSource)
                }
                onOpenSearchScreen()
                val scopeLabel = when (targetSource) {
                    SearchSource.LIBRARY -> "library "
                    SearchSource.ADDON -> "add-ons "
                    SearchSource.ONLINE -> ""
                }
                VoiceCommandOutcome(true, "Searching ${scopeLabel}for \"${action.query}\"")
            }

            VoiceCommandAction.PlayCurrentOrResume -> {
                val state = playbackState.value
                val current = state.currentTrack
                if (current != null) {
                    if (!state.isPlaying) {
                        togglePlayPause()
                        VoiceCommandOutcome(true, "Resumed: ${current.title}")
                    } else {
                        VoiceCommandOutcome(true, "Playing: ${current.title}")
                    }
                } else {
                    val fallbackPool = recentlyPlayedTracks.value.ifEmpty { visibleTracks.value }
                    val first = fallbackPool.firstOrNull()
                    if (first != null) {
                        playTrack(first, fallbackPool)
                        VoiceCommandOutcome(true, "Playing: ${first.title}")
                    } else {
                        VoiceCommandOutcome(false, "No tracks ready. Say \"Play <song name>\".")
                    }
                }
            }

            VoiceCommandAction.Pause -> {
                if (playbackState.value.isPlaying) {
                    togglePlayPause()
                }
                VoiceCommandOutcome(true, "Paused playback")
            }

            VoiceCommandAction.NextTrack -> {
                skipNext()
                VoiceCommandOutcome(true, "Skipped to next track")
            }

            VoiceCommandAction.PreviousTrack -> {
                skipPreviousTrack()
                VoiceCommandOutcome(true, "Playing previous track")
            }

            VoiceCommandAction.RestartTrack -> {
                seekTo(0L)
                VoiceCommandOutcome(true, "Restarted current track")
            }

            is VoiceCommandAction.SetVolumePercent -> {
                val cap = preferences.value.safeVolumeCapPercent
                val target = action.percent.coerceIn(0, cap)
                setVolumePercent(target)
                val msg = "Volume set to $target%"
                _statusBanner.value = msg
                VoiceCommandOutcome(true, msg)
            }

            is VoiceCommandAction.AdjustVolumeDelta -> {
                val currentVol = playbackState.value.volumePercent
                val cap = preferences.value.safeVolumeCapPercent
                val nextVol = (currentVol + action.deltaPercent).coerceIn(0, cap)
                setVolumePercent(nextVol)
                if (action.deltaPercent > 0 && currentVol >= cap) {
                    runCatching {
                        val am = getApplication<Application>().getSystemService(Context.AUDIO_SERVICE) as AudioManager
                        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_RAISE, 0)
                    }
                }
                val msg = if (action.deltaPercent > 0) "Volume raised to $nextVol%" else "Volume lowered to $nextVol%"
                _statusBanner.value = msg
                VoiceCommandOutcome(true, msg)
            }

            VoiceCommandAction.Mute -> {
                val cur = playbackState.value.volumePercent
                if (cur > 0) preMuteVolumePercent = cur
                setVolumePercent(0)
                _statusBanner.value = "Muted"
                VoiceCommandOutcome(true, "Muted audio")
            }

            VoiceCommandAction.Unmute -> {
                val restore = preMuteVolumePercent.coerceIn(20, preferences.value.safeVolumeCapPercent)
                setVolumePercent(restore)
                val msg = "Unmuted ($restore%)"
                _statusBanner.value = msg
                VoiceCommandOutcome(true, msg)
            }

            is VoiceCommandAction.ToggleShuffle -> {
                val currentShuffle = playbackState.value.shuffleEnabled
                val desired = action.enable ?: !currentShuffle
                if (desired != currentShuffle) {
                    toggleShuffle()
                }
                val msg = if (desired) "Shuffle enabled" else "Shuffle disabled"
                _statusBanner.value = msg
                VoiceCommandOutcome(true, msg)
            }

            is VoiceCommandAction.SetRepeatMode -> {
                val target = action.mode
                if (target == null) {
                    cycleRepeatMode()
                } else {
                    repeat(3) {
                        if (playbackState.value.repeatMode != target) {
                            cycleRepeatMode()
                        }
                    }
                }
                val msg = "Repeat: ${playbackState.value.repeatMode.name.lowercase()}"
                _statusBanner.value = msg
                VoiceCommandOutcome(true, msg)
            }

            VoiceCommandAction.LikeCurrent -> {
                val cur = playbackState.value.currentTrack
                if (cur != null) {
                    if (!cur.isLiked) toggleLike(cur)
                    val msg = "Liked: ${cur.title}"
                    _statusBanner.value = msg
                    VoiceCommandOutcome(true, msg)
                } else {
                    VoiceCommandOutcome(false, "No song is currently playing.")
                }
            }

            is VoiceCommandAction.SetSleepTimer -> {
                setSleepTimer(action.minutes)
                val msg = if (action.minutes != null) {
                    "Sleep timer set for ${action.minutes} min"
                } else {
                    "Sleep timer cancelled"
                }
                _statusBanner.value = msg
                VoiceCommandOutcome(true, msg)
            }

            is VoiceCommandAction.OpenTab -> {
                if (action.tabKey == "SEARCH") {
                    onOpenSearchScreen()
                    VoiceCommandOutcome(true, "Opened search")
                } else {
                    onNavigateTab(action.tabKey)
                    VoiceCommandOutcome(true, "Opened ${action.tabKey.lowercase()}")
                }
            }

            is VoiceCommandAction.OpenNowPlaying -> {
                if (action.open) {
                    if (playbackState.value.currentTrack != null) {
                        onSetNowPlayingOpen(true)
                        VoiceCommandOutcome(true, "Opened Now Playing")
                    } else {
                        VoiceCommandOutcome(false, "No song is currently playing.")
                    }
                } else {
                    onSetNowPlayingOpen(false)
                    VoiceCommandOutcome(true, "Minimized player")
                }
            }

            is VoiceCommandAction.Unknown -> {
                VoiceCommandOutcome(false, action.hint, unknownQuery = action.rawText.takeIf { it.isNotBlank() })
            }
        }
    }

    private suspend fun findTracksForTypedVoiceQuery(
        targetType: com.example.playback.VoicePlayTarget,
        query: String
    ): Triple<Track, List<Track>, String>? {
        val localPool = (visibleTracks.value + recentlyPlayedTracks.value).distinctBy { it.id }
        val qLower = query.lowercase()
        when (targetType) {
            com.example.playback.VoicePlayTarget.TITLE -> {
                val localTitleMatches = localPool.filter {
                    it.title.equals(query, ignoreCase = true) || it.title.lowercase().contains(qLower)
                }
                val bestLocal = localTitleMatches.firstOrNull { it.title.equals(query, ignoreCase = true) }
                    ?: localTitleMatches.firstOrNull()
                if (bestLocal != null) {
                    return Triple(bestLocal, localTitleMatches, "${bestLocal.title} — ${bestLocal.artist}")
                }
                val homeTracks = (homeFeedState.value as? HomeFeedUiState.Loaded)?.shelves.orEmpty()
                    .flatMap { it.items }.filter { !it.videoId.isNullOrBlank() }.map { it.toTrack() }.distinctBy { it.id }
                val homeTitleMatches = homeTracks.filter { it.title.lowercase().contains(qLower) }
                val bestHome = homeTitleMatches.firstOrNull { it.title.equals(query, ignoreCase = true) }
                    ?: homeTitleMatches.firstOrNull()
                if (bestHome != null) {
                    return Triple(bestHome, homeTitleMatches, "${bestHome.title} — ${bestHome.artist}")
                }
                val bundle = container.streamingClient.searchStreaming(query, addonServers.value)
                if (bundle.tracks.isNotEmpty()) {
                    _onlineResults.value = bundle.tracks
                    _onlineSourceNote.value = bundle.sourceNote
                    val first = bundle.tracks.first()
                    return Triple(first, bundle.tracks, "${first.title} — ${first.artist}")
                }
                return null
            }

            com.example.playback.VoicePlayTarget.ARTIST -> {
                val localArtistMatches = localPool.filter {
                    it.artist.equals(query, ignoreCase = true) || it.artist.lowercase().contains(qLower)
                }
                if (localArtistMatches.isNotEmpty()) {
                    val ordered = localArtistMatches.sortedWith(
                        compareByDescending<Track> { it.artist.equals(query, ignoreCase = true) }
                            .thenBy { it.album.lowercase() }
                            .thenBy { it.trackNumber }
                    )
                    val first = ordered.first()
                    return Triple(first, ordered, "${first.artist}: ${first.title}")
                }
                val homeTracks = (homeFeedState.value as? HomeFeedUiState.Loaded)?.shelves.orEmpty()
                    .flatMap { it.items }.filter { !it.videoId.isNullOrBlank() }.map { it.toTrack() }.distinctBy { it.id }
                val homeArtistMatches = homeTracks.filter { it.artist.lowercase().contains(qLower) }
                if (homeArtistMatches.isNotEmpty()) {
                    val first = homeArtistMatches.first()
                    return Triple(first, homeArtistMatches, "${first.artist}: ${first.title}")
                }
                val bundle = container.streamingClient.searchStreaming(query, addonServers.value)
                if (bundle.tracks.isNotEmpty()) {
                    _onlineResults.value = bundle.tracks
                    _onlineSourceNote.value = bundle.sourceNote
                    val first = bundle.tracks.first()
                    return Triple(first, bundle.tracks, "${first.artist}: ${first.title}")
                }
                return null
            }

            com.example.playback.VoicePlayTarget.ALBUM -> {
                val localAlbumMatches = localPool.filter {
                    it.album.equals(query, ignoreCase = true) || it.album.lowercase().contains(qLower)
                }.sortedBy { it.trackNumber }
                if (localAlbumMatches.isNotEmpty()) {
                    val first = localAlbumMatches.first()
                    val albumName = first.album.ifBlank { query }
                    return Triple(first, localAlbumMatches, "album $albumName")
                }
                val homeTracks = (homeFeedState.value as? HomeFeedUiState.Loaded)?.shelves.orEmpty()
                    .flatMap { it.items }.filter { !it.videoId.isNullOrBlank() }.map { it.toTrack() }.distinctBy { it.id }
                val homeAlbumMatches = homeTracks.filter { it.album.lowercase().contains(qLower) }
                    .sortedBy { it.trackNumber }
                if (homeAlbumMatches.isNotEmpty()) {
                    val first = homeAlbumMatches.first()
                    return Triple(first, homeAlbumMatches, "album ${first.album.ifBlank { query }}")
                }
                val bundle = container.streamingClient.searchStreaming("$query album", addonServers.value)
                if (bundle.tracks.isNotEmpty()) {
                    _onlineResults.value = bundle.tracks
                    _onlineSourceNote.value = bundle.sourceNote
                    val first = bundle.tracks.first()
                    return Triple(first, bundle.tracks, "album $query")
                }
                return null
            }

            com.example.playback.VoicePlayTarget.PLAYLIST -> {
                val allPlaylists = playlists.value
                val matchedPlaylist = allPlaylists.firstOrNull { it.name.equals(query, ignoreCase = true) }
                    ?: allPlaylists.firstOrNull { it.name.lowercase().contains(qLower) }
                if (matchedPlaylist != null) {
                    val tracksInPlaylist = playlistTracksMap.value[matchedPlaylist.id].orEmpty()
                    val first = tracksInPlaylist.firstOrNull()
                    if (first != null) {
                        return Triple(first, tracksInPlaylist, "playlist ${matchedPlaylist.name}")
                    }
                }
                return null
            }
        }
    }

    private suspend fun findTracksForVoiceQuery(query: String): Pair<Track, List<Track>>? {
        val localPool = (visibleTracks.value + recentlyPlayedTracks.value).distinctBy { it.id }
        val qLower = query.lowercase()
        val localMatches = localPool.filter { SearchNormalizer.matchesTrack(it, query) }
        val strongTitleLocal = localMatches.firstOrNull {
            it.title.equals(query, ignoreCase = true) ||
                it.title.contains(query, ignoreCase = true)
        }
        if (strongTitleLocal != null) {
            return strongTitleLocal to localMatches
        }

        val strongArtistLocal = localPool.filter {
            it.artist.equals(query, ignoreCase = true) || it.artist.lowercase().contains(qLower)
        }
        if (strongArtistLocal.isNotEmpty()) {
            return strongArtistLocal.first() to strongArtistLocal
        }

        val strongAlbumLocal = localPool.filter {
            it.album.equals(query, ignoreCase = true) || it.album.lowercase().contains(qLower)
        }.sortedBy { it.trackNumber }
        if (strongAlbumLocal.isNotEmpty()) {
            return strongAlbumLocal.first() to strongAlbumLocal
        }

        val matchedPlaylist = playlists.value.firstOrNull { it.name.equals(query, ignoreCase = true) }
            ?: playlists.value.firstOrNull { it.name.lowercase().contains(qLower) }
        if (matchedPlaylist != null) {
            val pTracks = playlistTracksMap.value[matchedPlaylist.id].orEmpty()
            if (pTracks.isNotEmpty()) {
                return pTracks.first() to pTracks
            }
        }

        val loadedHome = (homeFeedState.value as? HomeFeedUiState.Loaded)?.shelves.orEmpty()
        val homeTracks = loadedHome.flatMap { it.items }
            .filter { !it.videoId.isNullOrBlank() }
            .map { it.toTrack() }
            .distinctBy { it.id }
        val homeMatches = homeTracks.filter { SearchNormalizer.matchesTrack(it, query) }
        val strongHome = homeMatches.firstOrNull {
            it.title.contains(query, ignoreCase = true)
        }
        if (strongHome != null) {
            return strongHome to homeMatches
        }

        val bundle = container.streamingClient.searchStreaming(query, addonServers.value)
        if (bundle.tracks.isNotEmpty()) {
            _onlineResults.value = bundle.tracks
            _onlineSourceNote.value = bundle.sourceNote
            return bundle.tracks.first() to bundle.tracks
        }

        val anyLocal = localMatches.firstOrNull() ?: homeMatches.firstOrNull()
        return anyLocal?.let { it to (localMatches.ifEmpty { homeMatches }) }
    }

    fun selectOutputDevice(device: DetectedOutputDevice) {
        container.audioPipeline.selectOutputDevice(device)
        container.playbackManager.applyPreferredOutputDevice(device)
        container.audioPipeline.planPath(
            track = container.playbackManager.uiState.value.currentTrack,
            upcomingTracks = emptyList(),
            prefs = preferences.value
        )
    }

    fun refreshAudioDevices() = container.audioPipeline.refreshDevices()

    fun toggleLike(track: Track) {
        viewModelScope.launch {
            val existing = trackDao.getTrackById(track.id)
            val currentlyLiked = existing?.isLiked ?: track.isLiked
            val nextLiked = !currentlyLiked
            val order = if (nextLiked) (likedTracks.value.maxOfOrNull { it.likeOrder } ?: 0) + 1 else 0
            container.playbackManager.updateLikedState(track.id, nextLiked, order)
            val targetForPin = existing ?: track
            if (targetForPin.isOpenMusicTrack) {
                container.openMusicRepository.updateOfflineLikedPin(targetForPin, nextLiked)
            } else {
                container.youTubeMusicRepository.updateOfflineLikedPin(targetForPin, nextLiked)
            }
            if (existing == null && nextLiked) {
                val stableUri = if (track.isOpenMusicTrack) {
                    container.openMusicRepository.canonicalUriFor(track)
                } else {
                    track.canonicalStableUri
                }
                val safeArt = OpenMusicFeedHelper.scrubTokenizedUrl(track.artworkUri)
                val upserted = track.copy(uri = stableUri, artworkUri = safeArt, isLiked = true, likeOrder = order)
                trackDao.upsertTrack(upserted)
                if (preferences.value.appMode == AppMode.ONLINE_AND_LOCAL && preferences.value.downloadLikedSongs) {
                    enqueueAutoDownloadIfMissing(upserted)
                }
            } else {
                trackDao.setLiked(track.id, nextLiked, order)
                if (nextLiked && preferences.value.appMode == AppMode.ONLINE_AND_LOCAL && preferences.value.downloadLikedSongs) {
                    enqueueAutoDownloadIfMissing(existing ?: track.copy(isLiked = true))
                }
            }
        }
    }

    fun moveLikedTrack(trackId: String, moveUp: Boolean) {
        viewModelScope.launch {
            val list = likedTracks.value.toMutableList()
            val idx = list.indexOfFirst { it.id == trackId }
            if (idx == -1) return@launch
            val swapIdx = if (moveUp) idx - 1 else idx + 1
            if (swapIdx !in list.indices) return@launch
            val temp = list[idx]
            list[idx] = list[swapIdx]
            list[swapIdx] = temp
            list.forEachIndexed { i, t ->
                trackDao.setLiked(t.id, true, i + 1)
            }
        }
    }

    fun reorderLikedTracks(orderedSubsetIds: List<String>) {
        if (orderedSubsetIds.size < 2) return
        viewModelScope.launch {
            val current = likedTracks.value
            if (current.size < 2) return@launch
            val subsetSet = orderedSubsetIds.toSet()
            val reorderedSubset = orderedSubsetIds.mapNotNull { id -> current.firstOrNull { it.id == id } }
            if (reorderedSubset.size != orderedSubsetIds.size) return@launch
            var subsetCursor = 0
            val merged = current.map { track ->
                if (track.id in subsetSet && subsetCursor < reorderedSubset.size) {
                    reorderedSubset[subsetCursor++]
                } else {
                    track
                }
            }
            merged.forEachIndexed { i, t ->
                trackDao.setLiked(t.id, true, i + 1)
            }
        }
    }

    fun hideTrack(track: Track) {
        viewModelScope.launch {
            container.excludedTracksStore.excludeTrack(track)
            trackDao.setHidden(track.id, true)
            container.recentPlaysStore.removeTrack(track.id)
            container.playbackManager.removeTrackCompletely(track.id)
            _statusBanner.value = "Moved '${track.title}' to Hidden"
        }
    }

    fun restoreTrack(track: Track) {
        viewModelScope.launch {
            container.excludedTracksStore.unexcludeTracks(listOf(track))
            trackDao.setHidden(track.id, false)
            _statusBanner.value = "Removed '${track.title}' from Hidden"
        }
    }

    fun deleteTrack(track: Track) {
        viewModelScope.launch {
            container.excludedTracksStore.unexcludeTracks(listOf(track))
            trackDao.deleteTrackById(track.id)
            playlistDao.removeTrackFromAllPlaylists(track.id)
            container.recentPlaysStore.removeTrack(track.id)
            container.playbackManager.removeTrackCompletely(track.id)
            _statusBanner.value = "Removed '${track.title}' from Hidden"
        }
    }

    fun removeTrackFromLibrary(track: Track) {
        viewModelScope.launch {
            container.excludedTracksStore.excludeTrack(track)
            trackDao.setHidden(track.id, true)
            container.recentPlaysStore.removeTrack(track.id)
            container.playbackManager.removeTrackCompletely(track.id)
            _statusBanner.value = "Moved '${track.title}' to Hidden"
        }
    }

    fun finalizeDeleteFromMobile(track: Track) {
        viewModelScope.launch {
            container.excludedTracksStore.excludeTrack(track)
            trackDao.deleteTrackById(track.id)
            playlistDao.removeTrackFromAllPlaylists(track.id)
            container.recentPlaysStore.removeTrack(track.id)
            container.onlineArtworkResolver.evictTrackArtworkCache(track.id)
            container.playbackManager.removeTrackCompletely(track.id)
            _statusBanner.value = "Deleted '${track.title}' from mobile storage"
        }
    }

    fun saveEditedTags(
        track: Track,
        title: String,
        artist: String,
        albumArtist: String,
        album: String,
        trackNumber: Int,
        genre: String,
        year: Int
    ) {
        viewModelScope.launch {
            val updated = track.copy(
                title = title.trim().ifBlank { track.title },
                artist = artist.trim().ifBlank { track.artist },
                albumArtist = albumArtist.trim().ifBlank { artist.trim() },
                album = album.trim().ifBlank { track.album },
                trackNumber = trackNumber.coerceAtLeast(1),
                genre = genre.trim().ifBlank { track.genre },
                year = year.coerceIn(1900, 2100)
            )
            trackDao.updateTrack(updated)
            container.playbackManager.updateTrackMetadata(updated)
            container.recentPlaysStore.updateTrackMetadata(updated)
            launch { container.onlineArtworkResolver.resolveHdForNowPlaying(updated) }
            _statusBanner.value = "Updated tags for '${updated.title}'"
        }
    }

    suspend fun searchOnlineCoverArt(query: String): Result<List<OnlineCoverArtResult>> =
        container.onlineArtworkResolver.searchCoverArtOnYMusic(query)

    fun applyOnlineCoverArt(
        track: Track,
        result: OnlineCoverArtResult,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val res = container.onlineArtworkResolver.setTrackCoverArtFromUrl(track, result.hdUrl)
            res.onSuccess {
                _statusBanner.value = "Updated cover art for '${track.title}'"
                onComplete(true, "Cover art updated")
            }.onFailure { err ->
                val msg = err.message?.takeIf { it.isNotBlank() } ?: "Could not save cover art"
                _statusBanner.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun changeTrackArtworkFromUri(
        track: Track,
        imageUri: Uri,
        onComplete: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val res = container.onlineArtworkResolver.setTrackCoverArtFromUri(track, imageUri)
            res.onSuccess {
                _statusBanner.value = "Updated artwork for '${track.title}'"
                onComplete(true, "Artwork updated")
            }.onFailure { err ->
                val msg = err.message?.takeIf { it.isNotBlank() } ?: "Could not update artwork"
                _statusBanner.value = msg
                onComplete(false, msg)
            }
        }
    }

    fun startRadioFromTrack(seed: Track) {
        val pool = visibleTracks.value.filter { it.id != seed.id }
        val seedArtist = seed.artist.trim().lowercase()
        val seedGenre = seed.genre.trim().lowercase()
        val seedAlbum = seed.album.trim().lowercase()

        val strongMatches = pool.filter { candidate ->
            (seedArtist.isNotBlank() && candidate.artist.trim().lowercase() == seedArtist) ||
                (seedGenre.isNotBlank() && !seedGenre.equals("audiophile", true) && candidate.genre.trim().lowercase() == seedGenre) ||
                (seedAlbum.isNotBlank() && !seedAlbum.equals("single", true) && candidate.album.trim().lowercase() == seedAlbum)
        }.shuffled()
        val strongIds = strongMatches.mapTo(HashSet()) { it.id }
        val remaining = pool.filterNot { it.id in strongIds }.shuffled()
        val radioQueue = buildList {
            add(seed)
            addAll(strongMatches)
            addAll(remaining)
        }
        container.playbackManager.playTrack(seed, radioQueue, keepShuffleOverride = false)
        _statusBanner.value = "Started radio from '${seed.title}'"
    }

    fun toggleTrackSelection(id: String) {
        val current = _selectedTrackIds.value.toMutableSet()
        if (!current.add(id)) current.remove(id)
        _selectedTrackIds.value = current
    }

    fun invertSelection(pool: List<Track>) {
        val current = _selectedTrackIds.value
        _selectedTrackIds.value = pool.map { it.id }.filter { it !in current }.toSet()
    }

    fun clearSelection() {
        _selectedTrackIds.value = emptySet()
    }

    fun createPlaylist(name: String, trackIds: List<String> = emptyList()) {
        viewModelScope.launch {
            val id = "pl_${System.currentTimeMillis()}"
            playlistDao.upsertPlaylist(Playlist(id = id, name = name.trim().ifBlank { "New Playlist" }, syncEnabled = true))
            if (trackIds.isNotEmpty()) {
                playlistDao.upsertCrossRefs(
                    trackIds.mapIndexed { idx, tid -> PlaylistTrackCrossRef(id, tid, idx) }
                )
            }
            _statusBanner.value = "Created playlist '$name'"
        }
    }

    fun addTrackToPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch {
            val existing = playlistDao.getRefsForPlaylist(playlistId)
            playlistDao.upsertCrossRefs(
                listOf(PlaylistTrackCrossRef(playlistId, trackId, existing.size))
            )
            _statusBanner.value = "Added track to playlist"
        }
    }

    fun observePlaylistTracks(playlistId: String) = playlistDao.observeTracksForPlaylist(playlistId)

    fun scanLocalDevice(isManual: Boolean = true) {
        viewModelScope.launch {
            _isScanning.value = true
            val count = container.scanner.scanMediaStore(
                options = currentScanOptions(),
                respectExclusions = true
            )
            container.onlineArtworkResolver.scheduleBackfillForTracks(trackDao.getAllTracksSnapshot())
            _isScanning.value = false
            _statusBanner.value = if (count > 0) "Indexed $count local audio tracks" else "Scan complete (use Import for audio, video, or folders)"
        }
    }

    fun importMediaUris(uris: List<Uri>, isVideo: Boolean) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _isScanning.value = true
            val result = container.scanner.importDocumentUris(
                uris = uris,
                defaultFolderLabel = if (isVideo) "Imported Videos" else "Imported Audio",
                forceVideo = isVideo
            )
            container.onlineArtworkResolver.scheduleBackfillForTracks(trackDao.getAllTracksSnapshot())
            _isScanning.value = false
            _statusBanner.value = when {
                result.importedCount > 0 && result.skippedHiddenCount > 0 -> {
                    val noun = if (isVideo) "video(s)" else "track(s)"
                    "Imported ${result.importedCount} $noun • Skipped ${result.skippedHiddenCount} in Hidden"
                }
                result.importedCount > 0 -> {
                    val noun = when {
                        isVideo && result.importedCount == 1 -> "video"
                        isVideo -> "videos"
                        result.importedCount == 1 -> "audio track"
                        else -> "audio tracks"
                    }
                    "Imported ${result.importedCount} $noun"
                }
                result.skippedHiddenCount > 0 -> {
                    "Skipped ${result.skippedHiddenCount} hidden file(s). Remove them from Hidden to import."
                }
                else -> "No supported media files found in selection"
            }
        }
    }

    fun playExternalAudioUri(uri: Uri, onReadyToOpenPlayer: () -> Unit = {}) {
        viewModelScope.launch {
            val track = container.scanner.importOrBuildExternalAudioTrack(uri)
            if (track == null) {
                _statusBanner.value = "Unable to open audio file"
                return@launch
            }
            val queue = visibleTracks.value.filter { !it.isHidden }
                .takeIf { list -> list.any { it.id == track.id } }
                ?: listOf(track)
            container.playbackManager.playTrack(track, queue)
            onReadyToOpenPlayer()
        }
    }

    fun addSafFolder(uri: Uri) {
        viewModelScope.launch {
            _isScanning.value = true
            val isHiddenSaf = container.excludedTracksStore.isFolderExcluded("", uri.toString())
            val count = container.scanner.scanSafFolder(
                treeUri = uri,
                storageLabel = "SAF / SD / USB",
                options = currentScanOptions(),
                respectExclusions = true
            )
            container.onlineArtworkResolver.scheduleBackfillForTracks(trackDao.getAllTracksSnapshot())
            _isScanning.value = false
            _statusBanner.value = if (count == 0 && isHiddenSaf) {
                "This folder is in Hidden. Remove it from Hidden to rescan."
            } else {
                "Indexed $count tracks from selected folder"
            }
        }
    }

    fun removeFolder(folder: LibraryFolder) {
        viewModelScope.launch {
            val record = HiddenFolderRecord(
                path = folder.displayName,
                displayName = folder.displayName,
                safUri = folder.uri,
                storageType = folder.storageType,
                trackCount = folder.trackCount
            )
            container.excludedTracksStore.excludeFolder(record)
            folderDao.deleteFolder(folder.uri)
            _statusBanner.value = "Moved '${folder.displayName}' to Hidden"
        }
    }

    fun removeFolderAndTracks(
        folderPath: String,
        displayName: String,
        tracksInFolder: List<Track>,
        safFolder: LibraryFolder? = null
    ) {
        viewModelScope.launch {
            val normalizedTarget = folderPath.trim().trimEnd('/')
            val allSnapshotTracks = trackDao.getAllTracksSnapshot()
            val idsToRemove = buildSet {
                tracksInFolder.forEach { add(it.id) }
                if (normalizedTarget.isNotBlank()) {
                    allSnapshotTracks.forEach { track ->
                        val rawPath = track.folderPath.trim().trimEnd('/')
                        val resolvedPath = when {
                            rawPath.isNotBlank() -> rawPath
                            track.uri.startsWith("file://") -> {
                                track.uri.removePrefix("file://").substringBeforeLast('/', "").trimEnd('/')
                            }
                            else -> ""
                        }
                        if (resolvedPath.equals(normalizedTarget, ignoreCase = true)) {
                            add(track.id)
                        }
                    }
                }
            }

            val allById = allSnapshotTracks.associateBy { it.id }
            val tracksToExclude = idsToRemove.mapNotNull { id ->
                allById[id] ?: tracksInFolder.firstOrNull { it.id == id }
            }
            val folderRecord = HiddenFolderRecord(
                path = normalizedTarget.ifBlank { displayName },
                displayName = displayName,
                safUri = safFolder?.uri,
                storageType = safFolder?.storageType ?: "Internal",
                trackCount = tracksToExclude.size
            )
            container.excludedTracksStore.excludeFolder(folderRecord)
            if (tracksToExclude.isNotEmpty()) {
                container.excludedTracksStore.excludeTracks(tracksToExclude)
            }

            idsToRemove.forEach { trackId ->
                trackDao.setHidden(trackId, true)
                container.recentPlaysStore.removeTrack(trackId)
                container.playbackManager.removeTrackCompletely(trackId)
            }

            if (safFolder != null) {
                folderDao.deleteFolder(safFolder.uri)
            }

            _statusBanner.value = if (idsToRemove.isEmpty()) {
                "Moved folder '$displayName' to Hidden"
            } else {
                val noun = if (idsToRemove.size == 1) "track" else "tracks"
                "Moved '$displayName' and ${idsToRemove.size} $noun to Hidden"
            }
        }
    }

    fun restoreHiddenFolder(folder: HiddenFolderRecord, folderTracks: List<Track>) {
        viewModelScope.launch {
            container.excludedTracksStore.unexcludeFolder(folder)
            val allSnapshotTracks = trackDao.getAllTracksSnapshot()
            val matchedTracks = (folderTracks + allSnapshotTracks.filter {
                com.example.data.local.ExcludedTracksStore.matchesFolder(folder, it)
            }).distinctBy { it.id }
            if (matchedTracks.isNotEmpty()) {
                container.excludedTracksStore.unexcludeTracks(matchedTracks)
                matchedTracks.forEach { track ->
                    trackDao.setHidden(track.id, false)
                }
            }
            if (!folder.safUri.isNullOrBlank()) {
                folderDao.upsertFolder(
                    LibraryFolder(
                        uri = folder.safUri,
                        displayName = folder.displayName,
                        storageType = folder.storageType,
                        isAvailable = true,
                        trackCount = matchedTracks.size,
                        lastScannedAt = System.currentTimeMillis()
                    )
                )
            }
            _statusBanner.value = if (matchedTracks.isEmpty()) {
                "Removed '${folder.displayName}' from Hidden"
            } else {
                val noun = if (matchedTracks.size == 1) "track" else "tracks"
                "Restored '${folder.displayName}' (${matchedTracks.size} $noun) from Hidden"
            }
        }
    }

    fun deleteHiddenFolder(folder: HiddenFolderRecord, folderTracks: List<Track>) {
        viewModelScope.launch {
            container.excludedTracksStore.unexcludeFolder(folder)
            val allSnapshotTracks = trackDao.getAllTracksSnapshot()
            val matchedTracks = (folderTracks + allSnapshotTracks.filter {
                com.example.data.local.ExcludedTracksStore.matchesFolder(folder, it)
            }).distinctBy { it.id }
            if (matchedTracks.isNotEmpty()) {
                container.excludedTracksStore.unexcludeTracks(matchedTracks)
                matchedTracks.forEach { track ->
                    trackDao.deleteTrackById(track.id)
                    playlistDao.removeTrackFromAllPlaylists(track.id)
                    container.recentPlaysStore.removeTrack(track.id)
                    container.playbackManager.removeTrackCompletely(track.id)
                }
            }
            _statusBanner.value = "Removed '${folder.displayName}' from Hidden"
        }
    }

    fun hideAlbumArtist(artistName: String, artistTracks: List<Track>) {
        val cleanName = artistName.trim().ifBlank { return }
        viewModelScope.launch {
            val allSnapshotTracks = trackDao.getAllTracksSnapshot()
            val record = HiddenAlbumArtistRecord(
                artistName = cleanName,
                trackCount = artistTracks.size
            )
            val matched = (artistTracks + allSnapshotTracks.filter {
                com.example.data.local.ExcludedTracksStore.matchesAlbumArtist(record, it)
            }).distinctBy { it.id }

            container.excludedTracksStore.excludeAlbumArtist(record.copy(trackCount = matched.size))
            if (matched.isNotEmpty()) {
                container.excludedTracksStore.excludeTracks(matched)
                matched.forEach { track ->
                    trackDao.setHidden(track.id, true)
                    container.recentPlaysStore.removeTrack(track.id)
                    container.playbackManager.removeTrackCompletely(track.id)
                }
            }
            _statusBanner.value = if (matched.isEmpty()) {
                "Moved album artist '$cleanName' to Hidden"
            } else {
                val noun = if (matched.size == 1) "track" else "tracks"
                "Moved '$cleanName' and ${matched.size} $noun to Hidden"
            }
        }
    }

    fun restoreHiddenAlbumArtist(record: HiddenAlbumArtistRecord, artistTracks: List<Track>) {
        viewModelScope.launch {
            container.excludedTracksStore.unexcludeAlbumArtist(record)
            val allSnapshotTracks = trackDao.getAllTracksSnapshot()
            val matched = (artistTracks + allSnapshotTracks.filter {
                com.example.data.local.ExcludedTracksStore.matchesAlbumArtist(record, it)
            }).distinctBy { it.id }
            if (matched.isNotEmpty()) {
                container.excludedTracksStore.unexcludeTracks(matched)
                matched.forEach { track ->
                    trackDao.setHidden(track.id, false)
                }
            }
            _statusBanner.value = if (matched.isEmpty()) {
                "Removed '${record.artistName}' from Hidden"
            } else {
                val noun = if (matched.size == 1) "track" else "tracks"
                "Restored '${record.artistName}' (${matched.size} $noun) from Hidden"
            }
        }
    }

    fun deleteHiddenAlbumArtist(record: HiddenAlbumArtistRecord, artistTracks: List<Track>) {
        viewModelScope.launch {
            container.excludedTracksStore.unexcludeAlbumArtist(record)
            val allSnapshotTracks = trackDao.getAllTracksSnapshot()
            val matched = (artistTracks + allSnapshotTracks.filter {
                com.example.data.local.ExcludedTracksStore.matchesAlbumArtist(record, it)
            }).distinctBy { it.id }
            if (matched.isNotEmpty()) {
                container.excludedTracksStore.unexcludeTracks(matched)
                matched.forEach { track ->
                    trackDao.deleteTrackById(track.id)
                    playlistDao.removeTrackFromAllPlaylists(track.id)
                    container.recentPlaysStore.removeTrack(track.id)
                    container.playbackManager.removeTrackCompletely(track.id)
                }
            }
            _statusBanner.value = "Removed '${record.artistName}' from Hidden"
        }
    }

    fun selectMood(mood: OnlineMoodOption, forceRefresh: Boolean = false) {
        _selectedMoodId.value = mood.id
        val cached = moodPlaylistsCache[mood.id]
            ?: container.youTubeMusicRepository.peekCachedMoodPlaylists(mood.id)?.also {
                moodPlaylistsCache[mood.id] = it
            }
        if (!forceRefresh && !cached.isNullOrEmpty()) {
            moodPlaylistsJob?.cancel()
            _moodPlaylistsState.value = MoodPlaylistsUiState.Loaded(
                moodId = mood.id,
                playlists = cached
            )
            container.youTubeMusicRepository.prewarmBrowseDetails(cached, maxCount = 8)
            return
        }
        moodPlaylistsJob?.cancel()
        moodPlaylistsJob = viewModelScope.launch {
            _moodPlaylistsState.value = MoodPlaylistsUiState.Loading(mood.id)
            container.youTubeMusicRepository.searchPlaylistsResult(mood.query, maxItems = 14).fold(
                onSuccess = { list ->
                    if (list.isNotEmpty()) {
                        moodPlaylistsCache[mood.id] = list
                        container.youTubeMusicRepository.cacheMoodPlaylists(mood.id, list)
                        container.youTubeMusicRepository.prewarmBrowseDetails(list, maxCount = 8)
                    }
                    if (_selectedMoodId.value == mood.id) {
                        _moodPlaylistsState.value = MoodPlaylistsUiState.Loaded(
                            moodId = mood.id,
                            playlists = list
                        )
                    }
                },
                onFailure = { err ->
                    if (_selectedMoodId.value == mood.id) {
                        _moodPlaylistsState.value = MoodPlaylistsUiState.Error(
                            moodId = mood.id,
                            message = err.message?.take(120) ?: "Unable to load ${mood.label} playlists right now."
                        )
                    }
                }
            )
        }
    }

    fun retryMoodPlaylists() {
        val current = OnlineMoodOption.DEFAULT_MOODS.firstOrNull { it.id == _selectedMoodId.value }
            ?: OnlineMoodOption.DEFAULT_MOODS.first()
        selectMood(current, forceRefresh = true)
    }

    fun clearLocalLibrary() {
        viewModelScope.launch {
            val allTracks = trackDao.getAllTracksSnapshot()
            val localTracks = allTracks.filter { it.sourceType == com.example.data.model.SourceType.LOCAL }
            trackDao.deleteBySourceType(com.example.data.model.SourceType.LOCAL)
            folderDao.deleteAllFolders()
            localTracks.forEach { track ->
                playlistDao.removeTrackFromAllPlaylists(track.id)
                container.recentPlaysStore.removeTrack(track.id)
                container.playbackManager.removeTrackCompletely(track.id)
            }
            val count = localTracks.size
            _statusBanner.value = if (count == 0) {
                "Local library cleared"
            } else {
                val noun = if (count == 1) "track" else "tracks"
                "Cleared $count local $noun from library"
            }
        }
    }

    fun setHomeSearchQuery(query: String) {
        _homeSearchQuery.value = query
        homeDebounceJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.isEmpty()) {
            clearHomeSearch()
            return
        }
        homeDebounceJob = viewModelScope.launch {
            delay(420L)
            executeHomeSearch(trimmed, _homeMusicSource.value, forceRefresh = false)
        }
    }

    fun setHomeMusicSource(source: HomeMusicSource) {
        _homeMusicSource.value = HomeMusicSource.Y_MUSIC
    }

    fun submitHomeSearch(queryOverride: String? = null) {
        homeDebounceJob?.cancel()
        val q = (queryOverride ?: _homeSearchQuery.value).trim()
        if (queryOverride != null) {
            _homeSearchQuery.value = queryOverride
        }
        if (q.isEmpty()) {
            clearHomeSearch()
            return
        }
        executeHomeSearch(q, _homeMusicSource.value, forceRefresh = true)
    }

    fun clearHomeSearch() {
        homeDebounceJob?.cancel()
        homeSearchJob?.cancel()
        _homeSearchQuery.value = ""
        _homeYtmResults.value = emptyList()
        _homeSearchPlaylists.value = emptyList()
        _homeOpenResults.value = emptyList()
        _homeOpenCounts.value = emptyMap()
        _homeYtmError.value = null
        _homeOpenError.value = null
        lastHomeYtmQuery = null
        lastHomeOpenQuery = null
        _isSearchingHome.value = false
    }

    private fun executeHomeSearch(query: String, source: HomeMusicSource, forceRefresh: Boolean) {
        val needYtm = forceRefresh || lastHomeYtmQuery != query
        val needOpen = false

        if (!needYtm && !needOpen) {
            _isSearchingHome.value = false
            return
        }

        homeSearchJob?.cancel()
        homeSearchJob = viewModelScope.launch {
            _isSearchingHome.value = true
            if (needYtm) {
                if (lastHomeYtmQuery != query) {
                    _homeYtmResults.value = emptyList()
                    _homeSearchPlaylists.value = emptyList()
                }
                _homeYtmError.value = null
            }
            if (needOpen) {
                if (lastHomeOpenQuery != query) {
                    _homeOpenResults.value = emptyList()
                    _homeOpenCounts.value = emptyMap()
                }
                _homeOpenError.value = null
            }

            try {
                coroutineScope {
                    if (needYtm) {
                        val playlistsDeferred = async {
                            container.youTubeMusicRepository.searchPlaylists(query, maxItems = 14)
                        }
                        val tracksDeferred = async {
                            container.youTubeMusicRepository.searchVideosResult(query).fold(
                                onSuccess = { tracks ->
                                    val finalTracks = if (tracks.isEmpty()) {
                                        container.youTubeMusicRepository.searchSongs(query)
                                    } else {
                                        tracks
                                    }.distinctBy { it.id }.map { applyPreloadedMetadata(it) }
                                    if (_homeSearchQuery.value.trim() == query) {
                                        lastHomeYtmQuery = query
                                        _homeYtmResults.value = finalTracks
                                        _homeYtmError.value = null
                                        prewarmVisibleTracks(finalTracks.take(12))
                                    }
                                    finalTracks
                                },
                                onFailure = { err ->
                                    val songFallback = container.youTubeMusicRepository.searchSongs(query)
                                        .map { applyPreloadedMetadata(it) }
                                    if (_homeSearchQuery.value.trim() == query) {
                                        if (songFallback.isNotEmpty()) {
                                            lastHomeYtmQuery = query
                                            _homeYtmResults.value = songFallback
                                            _homeYtmError.value = null
                                            prewarmVisibleTracks(songFallback.take(12))
                                        } else {
                                            _homeYtmResults.value = emptyList()
                                            _homeYtmError.value = "YouTube: ${err.message?.take(120) ?: "search unavailable"}"
                                        }
                                    }
                                    songFallback
                                }
                            )
                        }

                        val candidatePlaylists = playlistsDeferred.await()
                        val matchedTracks = tracksDeferred.await()
                        if (_homeSearchQuery.value.trim() == query) {
                            val verifiedPlaylists = container.youTubeMusicRepository.filterPlaylistsContainingTrack(
                                query = query,
                                candidates = candidatePlaylists,
                                matchedTracks = matchedTracks
                            )
                            if (_homeSearchQuery.value.trim() == query) {
                                _homeSearchPlaylists.value = verifiedPlaylists
                            }
                        }
                    }
                    if (needOpen) {
                        launch {
                            container.openMusicRepository.searchTracks(query, limit = 24).fold(
                                onSuccess = { result ->
                                    if (_homeSearchQuery.value.trim() == query) {
                                        val enriched = result.tracks.map { applyPreloadedMetadata(it) }
                                        lastHomeOpenQuery = query
                                        _homeOpenResults.value = enriched
                                        _homeOpenCounts.value = result.countsByProvider
                                        _homeOpenError.value = result.partialError
                                        prewarmVisibleTracks(enriched.take(6))
                                    }
                                },
                                onFailure = { err ->
                                    if (_homeSearchQuery.value.trim() == query) {
                                        _homeOpenResults.value = emptyList()
                                        _homeOpenCounts.value = emptyMap()
                                        _homeOpenError.value = err.message?.take(140) ?: "Open audio search unavailable."
                                    }
                                }
                            )
                        }
                    }
                }
            } finally {
                if (_homeSearchQuery.value.trim() == query) {
                    _isSearchingHome.value = false
                }
            }
        }
    }

    fun setSearchQuery(q: String) {
        _searchQuery.value = q
    }

    fun setSearchSource(source: SearchSource) {
        _searchSource.value = source
        val q = _searchQuery.value.trim()
        if (q.isNotEmpty()) {
            when (source) {
                SearchSource.ONLINE -> if (q != lastOnlineSearchedQuery) searchStreaming(SearchSource.ONLINE)
                SearchSource.ADDON -> if (q != lastAddonSearchedQuery && addonServers.value.any { it.isEnabled }) {
                    searchStreaming(SearchSource.ADDON)
                }
                SearchSource.LIBRARY -> Unit
            }
        }
    }

    fun searchStreaming(sourceOverride: SearchSource? = null) {
        val q = _searchQuery.value.trim()
        val source = sourceOverride ?: _searchSource.value
        if (q.isEmpty() || source == SearchSource.LIBRARY) return
        viewModelScope.launch {
            _isSearchingStream.value = true
            when (source) {
                SearchSource.ONLINE -> {
                    lastOnlineSearchedQuery = q
                    _onlinePlaylists.value = emptyList()
                    coroutineScope {
                        val playlistsDeferred = async {
                            container.youTubeMusicRepository.searchPlaylists(q, maxItems = 14)
                        }
                        val tracksDeferred = async {
                            val bundle = container.streamingClient.searchStreaming(
                                query = q,
                                enabledAddons = emptyList(),
                                includeOnline = true,
                                includeAddons = false
                            )
                            val enriched = bundle.tracks.map { applyPreloadedMetadata(it) }
                            if (_searchQuery.value.trim() == q) {
                                _onlineResults.value = enriched
                                _onlineSourceNote.value = bundle.sourceNote
                                prewarmVisibleTracks(enriched.take(20))
                            }
                            enriched
                        }
                        val candidatePlaylists = playlistsDeferred.await()
                        val matchedTracks = tracksDeferred.await()
                        if (_searchQuery.value.trim() == q) {
                            val verifiedPlaylists = container.youTubeMusicRepository.filterPlaylistsContainingTrack(
                                query = q,
                                candidates = candidatePlaylists,
                                matchedTracks = matchedTracks
                            )
                            if (_searchQuery.value.trim() == q) {
                                _onlinePlaylists.value = verifiedPlaylists
                            }
                        }
                    }
                }
                SearchSource.ADDON -> {
                    lastAddonSearchedQuery = q
                    val bundle = container.streamingClient.searchStreaming(
                        query = q,
                        enabledAddons = addonServers.value,
                        includeOnline = false,
                        includeAddons = true
                    )
                    _addonResults.value = bundle.tracks
                    _addonSourceNote.value = bundle.sourceNote
                    prewarmVisibleTracks(bundle.tracks.take(20))
                }
                SearchSource.LIBRARY -> Unit
            }
            _isSearchingStream.value = false
        }
    }

    fun importPlaylistUrl(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch {
            _isSearchingStream.value = true
            val playlist = container.streamingClient.importPlaylistFromUrl(url)
            _isSearchingStream.value = false
            _statusBanner.value = "Imported '${playlist.name}'"
        }
    }

    fun addAddonServer(name: String, url: String) {
        viewModelScope.launch {
            addonServerDao.upsertServer(
                AddonServer(
                    id = "srv_${System.currentTimeMillis()}",
                    name = name.trim().ifBlank { "Custom Server" },
                    baseUrl = url.trim()
                )
            )
            _statusBanner.value = "Added add-on server '$name'"
        }
    }

    fun deleteAddonServer(server: AddonServer) {
        viewModelScope.launch { addonServerDao.deleteServer(server.id) }
    }

    fun downloadTrack(track: Track, playlistName: String? = null) {
        openDownloadOptions(track, playlistName)
    }

    private fun trackMetadataDiffers(a: Track, b: Track): Boolean =
        a.uri != b.uri ||
            a.codec != b.codec ||
            a.bitrateKbps != b.bitrateKbps ||
            a.sampleRateHz != b.sampleRateHz ||
            a.bitDepth != b.bitDepth ||
            a.fileName != b.fileName

    private fun applyPreloadedMetadata(track: Track): Track {
        return when {
            track.isYouTubeMusicTrack -> container.youTubeMusicRepository.peekCachedTrack(track) ?: track
            track.isOpenMusicTrack -> container.openMusicRepository.peekCachedTrack(track) ?: track
            else -> track
        }
    }

    fun openDownloadOptions(track: Track, playlistName: String? = null) {
        if (track.sourceType == SourceType.LOCAL ||
            track.uri.startsWith("file://") ||
            track.uri.startsWith("content://")
        ) {
            _statusBanner.value = "This track is already stored offline"
            return
        }
        val enrichedTrack = applyPreloadedMetadata(track)
        val defaultAudio = DownloadFormatOption.defaultAudioOptionForTrack(enrichedTrack)
        val isOnlineWithDynamicFormats = enrichedTrack.isYouTubeMusicTrack || enrichedTrack.isOpenMusicTrack
        val initialFormats = if (enrichedTrack.isYouTubeMusicTrack) {
            emptyList()
        } else {
            listOf(defaultAudio)
        }
        val sanitizedTitle = DownloadFormatOption.sanitizeBaseFileName(enrichedTrack.title, fallback = "track")
        _downloadSheetState.value = DownloadOptionsSheetState(
            track = enrichedTrack,
            playlistName = playlistName,
            customFileName = sanitizedTitle,
            isLoadingFormats = isOnlineWithDynamicFormats,
            formats = initialFormats,
            selectedFormatId = initialFormats.firstOrNull()?.id,
            errorMessage = null
        )
        when {
            enrichedTrack.isYouTubeMusicTrack -> fetchDownloadFormatsForSheet(enrichedTrack)
            enrichedTrack.isOpenMusicTrack -> fetchOpenDownloadFormatForSheet(enrichedTrack)
        }
    }

    private fun fetchOpenDownloadFormatForSheet(track: Track) {
        downloadFormatsJob?.cancel()
        downloadFormatsJob = viewModelScope.launch {
            val result = container.openMusicRepository.resolveTrackForDownloadResult(track)
            val current = _downloadSheetState.value ?: return@launch
            if (current.track.id != track.id) return@launch
            result.fold(
                onSuccess = { resolved ->
                    val option = DownloadFormatOption.defaultAudioOptionForTrack(resolved)
                    val visible = listOf(option)
                    _downloadSheetState.value = current.copy(
                        track = resolved,
                        isLoadingFormats = false,
                        formats = visible,
                        selectedFormatId = visible.firstOrNull()?.id,
                        errorMessage = null
                    )
                },
                onFailure = { err ->
                    val fallback = DownloadFormatOption.defaultAudioOptionForTrack(current.track)
                    val fallbackList = current.formats.ifEmpty { listOf(fallback) }
                    _downloadSheetState.value = current.copy(
                        isLoadingFormats = false,
                        formats = fallbackList,
                        selectedFormatId = current.selectedFormatId
                            ?.takeIf { id -> fallbackList.any { it.id == id } }
                            ?: fallbackList.firstOrNull()?.id,
                        errorMessage = err.message
                    )
                }
            )
        }
    }

    fun retryLoadDownloadFormats() {
        val current = _downloadSheetState.value ?: return
        when {
            current.track.isYouTubeMusicTrack -> {
                _downloadSheetState.value = current.copy(isLoadingFormats = true, errorMessage = null)
                fetchDownloadFormatsForSheet(current.track)
            }
            current.track.isOpenMusicTrack -> {
                _downloadSheetState.value = current.copy(isLoadingFormats = true, errorMessage = null)
                fetchOpenDownloadFormatForSheet(current.track)
            }
        }
    }

    private fun fetchDownloadFormatsForSheet(track: Track) {
        downloadFormatsJob?.cancel()
        downloadFormatsJob = viewModelScope.launch {
            val result = container.youTubeMusicRepository.fetchDownloadFormats(track)
            val current = _downloadSheetState.value ?: return@launch
            if (current.track.id != track.id) return@launch
            result.fold(
                onSuccess = { fetched ->
                    val defaultAudio = DownloadFormatOption.defaultAudioOptionForTrack(track)
                    val merged = if (fetched.any { !it.isVideo }) {
                        fetched
                    } else {
                        listOf(defaultAudio) + fetched
                    }
                    val keepSelected = current.selectedFormatId?.takeIf { id -> merged.any { it.id == id } }
                    val defaultSelected = keepSelected
                        ?: pickDefaultAudioFormat(merged, preferences.value.downloadQuality)
                        ?: merged.firstOrNull()?.id
                    _downloadSheetState.value = current.copy(
                        isLoadingFormats = false,
                        formats = merged,
                        selectedFormatId = defaultSelected,
                        errorMessage = null
                    )
                },
                onFailure = { err ->
                    val fallbackAudio = listOf(DownloadFormatOption.defaultAudioOptionForTrack(track))
                    val existing = current.formats.ifEmpty { fallbackAudio }
                    _downloadSheetState.value = current.copy(
                        isLoadingFormats = false,
                        formats = existing,
                        selectedFormatId = current.selectedFormatId
                            ?.takeIf { id -> existing.any { it.id == id } }
                            ?: existing.firstOrNull()?.id,
                        errorMessage = err.message ?: "Could not load video formats right now."
                    )
                }
            )
        }
    }

    fun dismissDownloadOptions() {
        downloadFormatsJob?.cancel()
        _downloadSheetState.value = null
    }

    fun renamePendingDownload(newName: String) {
        val current = _downloadSheetState.value ?: return
        val sanitized = DownloadFormatOption.sanitizeBaseFileName(newName, fallback = current.customFileName)
        _downloadSheetState.value = current.copy(customFileName = sanitized)
    }

    fun selectDownloadFormat(formatId: String) {
        val current = _downloadSheetState.value ?: return
        if (current.formats.any { it.id == formatId }) {
            _downloadSheetState.value = current.copy(selectedFormatId = formatId)
        }
    }

    fun confirmPendingDownload() {
        val current = _downloadSheetState.value ?: return
        val selected = current.selectedFormat ?: return
        dismissDownloadOptions()
        startDownloadWithOptions(
            track = current.track,
            playlistName = current.playlistName,
            format = selected,
            customFileName = current.customFileName
        )
    }

    private fun startDownloadWithOptions(
        track: Track,
        playlistName: String?,
        format: DownloadFormatOption,
        customFileName: String
    ) {
        val isVideo = format.isVideo
        if (container.downloadManager.isDownloading(track.id, isVideo)) {
            _statusBanner.value = "Already downloading '${track.title}'"
            return
        }
        if (!playlistName.isNullOrBlank()) {
            playlists.value.firstOrNull { it.name.equals(playlistName, ignoreCase = true) }?.let { pl ->
                if (pl.id !in preferences.value.downloadedPlaylistIds) {
                    updatePreferences { it.copy(downloadedPlaylistIds = it.downloadedPlaylistIds + pl.id) }
                }
            }
        }
        val reqOptions = DownloadRequestOptions(
            customFileName = customFileName,
            isVideo = isVideo,
            extensionOverride = format.ext,
            mimeTypeOverride = format.mimeType,
            estimatedSizeBytes = format.estimatedSizeBytes,
            companionAudioUrl = format.companionAudioUrl.takeIf { it.isNotBlank() },
            companionAudioMimeType = format.companionAudioMimeType.takeIf { it.isNotBlank() },
            companionAudioBitrateKbps = format.companionAudioBitrateKbps,
            isAdaptiveVideo = format.isAdaptiveVideo,
            targetHeightPx = format.heightPx,
            preferredContainer = format.container,
            preferredBitrateKbps = format.bitrateKbps,
            clientUsed = format.clientUsed.takeIf { it.isNotBlank() }
        )
        if (isVideo) {
            if (format.streamUrl.startsWith("https://") || format.streamUrl.startsWith("http://")) {
                val prepared = track.copy(uri = format.streamUrl, videoStreamUrl = format.streamUrl)
                val started = container.downloadManager.enqueueDownload(prepared, preferences.value, playlistName, reqOptions)
                _statusBanner.value = if (started) {
                    "Downloading video '${track.title}' (${format.label})..."
                } else {
                    "Already downloading '${track.title}'"
                }
                return
            }
            viewModelScope.launch {
                _statusBanner.value = "Preparing video download: ${track.title}..."
                val result = container.youTubeMusicRepository.resolveVideoTrackForPlaybackResult(
                    track = track,
                    preferredHeightPx = format.heightPx
                )
                result.fold(
                    onSuccess = { resolved ->
                        val vUrl = resolved.videoStreamUrl
                        if (vUrl.isNullOrBlank()) {
                            _statusBanner.value = "Could not resolve video stream for '${track.title}'"
                        } else {
                            val started = container.downloadManager.enqueueDownload(
                                resolved.copy(uri = vUrl),
                                preferences.value,
                                playlistName,
                                reqOptions
                            )
                            _statusBanner.value = if (started) {
                                "Downloading video '${track.title}'..."
                            } else {
                                "Already downloading '${track.title}'"
                            }
                        }
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.message ?: "Could not resolve video stream for '${track.title}'"
                    }
                )
            }
            return
        }
        if (track.isOpenMusicTrack) {
            viewModelScope.launch {
                _statusBanner.value = "Preparing download: ${track.title}..."
                val result = container.openMusicRepository.resolveTrackForDownloadResult(track)
                result.fold(
                    onSuccess = { resolved ->
                        val started = container.downloadManager.enqueueDownload(resolved, preferences.value, playlistName, reqOptions)
                        _statusBanner.value = if (started) {
                            "Downloading '${track.title}'..."
                        } else {
                            "Already downloading '${track.title}'"
                        }
                    },
                    onFailure = { err ->
                        _statusBanner.value = err.message ?: "Could not prepare download for '${track.title}'"
                    }
                )
            }
            return
        }
        if (format.streamUrl.startsWith("https://") || format.streamUrl.startsWith("http://")) {
            val prepared = track.copy(uri = format.streamUrl, codec = format.codec)
            val started = container.downloadManager.enqueueDownload(prepared, preferences.value, playlistName, reqOptions)
            _statusBanner.value = if (started) {
                "Downloading '${track.title}' (${format.label} ${format.container})..."
            } else {
                "Already downloading '${track.title}'"
            }
            return
        }
        val fastTrack = if (track.isUnresolvedRemoteUri) {
            container.youTubeMusicRepository.peekCachedTrack(track)
        } else {
            track
        }
        if (fastTrack != null && !fastTrack.isUnresolvedRemoteUri) {
            val started = container.downloadManager.enqueueDownload(fastTrack, preferences.value, playlistName, reqOptions)
            _statusBanner.value = if (started) {
                "Downloading '${track.title}'..."
            } else {
                "Already downloading '${track.title}'"
            }
            return
        }
        viewModelScope.launch {
            _statusBanner.value = "Preparing download: ${track.title}..."
            val result = container.youTubeMusicRepository.resolveTrackForPlaybackResult(track)
            result.fold(
                onSuccess = { resolved ->
                    if (resolved.isUnresolvedRemoteUri) {
                        _statusBanner.value = "Could not resolve audio stream for '${track.title}'"
                    } else {
                        val started = container.downloadManager.enqueueDownload(resolved, preferences.value, playlistName, reqOptions)
                        _statusBanner.value = if (started) {
                            "Downloading '${track.title}'..."
                        } else {
                            "Already downloading '${track.title}'"
                        }
                    }
                },
                onFailure = { err ->
                    _statusBanner.value = err.message ?: "Could not resolve audio stream for '${track.title}'"
                }
            )
        }
    }

    fun loadLyrics(track: Track) {
        lyricsLoadJob?.cancel()
        val requestVersion = ++lyricsRequestVersion
        lyricsLoadJob = viewModelScope.launch {
            val doc = container.lyricsEngine.loadLyricsForTrack(track, preferences.value.autoRomanizeLyrics)
            if (requestVersion == lyricsRequestVersion && playbackState.value.currentTrack?.id == track.id) {
                _lyricsDoc.value = doc
            }
        }
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        val track = playbackState.value.currentTrack ?: return
        val doc = _lyricsDoc.value ?: return
        _previousLyricsOffsetMs.value = doc.offsetMs
        val updated = doc.offsetMs + deltaMs
        _lyricsDoc.value = doc.copy(offsetMs = updated)
        viewModelScope.launch { container.lyricsEngine.saveOffset(track.id, updated) }
    }

    fun resetLyricsOffset() {
        val track = playbackState.value.currentTrack ?: return
        val doc = _lyricsDoc.value ?: return
        if (doc.offsetMs == 0L) return
        _previousLyricsOffsetMs.value = doc.offsetMs
        _lyricsDoc.value = doc.copy(offsetMs = 0L)
        viewModelScope.launch { container.lyricsEngine.saveOffset(track.id, 0L) }
        _statusBanner.value = "Lyrics offset reset to 0ms"
    }

    fun autoSyncLyricsToCurrentPosition() {
        val track = playbackState.value.currentTrack ?: return
        val doc = _lyricsDoc.value ?: return
        if (doc.lines.isEmpty()) return
        val pos = playbackPositionMs.value
        val nearest = doc.lines.minByOrNull { kotlin.math.abs(it.timestampMs - pos) } ?: return
        _previousLyricsOffsetMs.value = doc.offsetMs
        val newOffset = com.example.data.repository.LyricsEngine.computeAutoSyncOffsetMs(
            currentPositionMs = pos,
            lineTimestampMs = nearest.timestampMs
        )
        _lyricsDoc.value = doc.copy(offsetMs = newOffset)
        viewModelScope.launch { container.lyricsEngine.saveOffset(track.id, newOffset) }
        _statusBanner.value = "Auto-synced lyrics (${com.example.data.repository.LyricsEngine.formatLyricsOffset(newOffset)})"
    }

    fun undoLyricsSync() {
        val prev = _previousLyricsOffsetMs.value ?: return
        val track = playbackState.value.currentTrack ?: return
        val doc = _lyricsDoc.value ?: return
        _previousLyricsOffsetMs.value = null
        _lyricsDoc.value = doc.copy(offsetMs = prev)
        viewModelScope.launch { container.lyricsEngine.saveOffset(track.id, prev) }
    }

    suspend fun loadEditableLyricsForTrack(track: Track): String =
        container.lyricsEngine.loadRawEditableLyrics(track)

    fun formatLrcForExport(rawText: String, trackDurationMs: Long): String =
        container.lyricsEngine.normalizeToLrcForExport(rawText, trackDurationMs)

    fun removeOnlineLyricsForTrack(track: Track) {
        val isCurrent = playbackState.value.currentTrack?.id == track.id
        if (isCurrent) {
            lyricsLoadJob?.cancel()
            lyricsRequestVersion++
        }
        val expectedVersion = lyricsRequestVersion
        viewModelScope.launch {
            val updatedDoc = container.lyricsEngine.removeOnlineLyrics(
                track = track,
                autoRomanize = preferences.value.autoRomanizeLyrics
            )
            if (playbackState.value.currentTrack?.id == track.id && (!isCurrent || expectedVersion == lyricsRequestVersion)) {
                _lyricsDoc.value = updatedDoc
            }
            _statusBanner.value = "Removed online lyrics for '${track.title}'. Paste or import a .LRC to save as main lyrics."
        }
    }

    fun removeOnlineLyrics() {
        val track = playbackState.value.currentTrack ?: return
        removeOnlineLyricsForTrack(track)
    }

    fun restoreOnlineLyrics() {
        val track = playbackState.value.currentTrack ?: return
        lyricsLoadJob?.cancel()
        val expectedVersion = ++lyricsRequestVersion
        viewModelScope.launch {
            val updatedDoc = container.lyricsEngine.restoreOnlineLyrics(
                track = track,
                autoRomanize = preferences.value.autoRomanizeLyrics
            )
            if (playbackState.value.currentTrack?.id == track.id && expectedVersion == lyricsRequestVersion) {
                _lyricsDoc.value = updatedDoc
            }
            _statusBanner.value = if (updatedDoc.hasRealLyrics) {
                "Restored online lyrics for '${track.title}'"
            } else {
                "No online lyrics found for '${track.title}'"
            }
        }
    }

    fun saveCustomLyricsForTrack(track: Track, rawText: String) {
        val isCurrent = playbackState.value.currentTrack?.id == track.id
        if (isCurrent) {
            lyricsLoadJob?.cancel()
            lyricsRequestVersion++
        }
        val expectedVersion = lyricsRequestVersion
        viewModelScope.launch {
            runCatching {
                container.lyricsEngine.saveCustomLyrics(
                    track = track,
                    rawText = rawText,
                    autoRomanize = preferences.value.autoRomanizeLyrics
                )
            }.onSuccess { savedDoc ->
                if (playbackState.value.currentTrack?.id == track.id && (!isCurrent || expectedVersion == lyricsRequestVersion)) {
                    _lyricsDoc.value = savedDoc
                }
                _statusBanner.value = when {
                    savedDoc.lines.isNotEmpty() ->
                        "Saved as main lyrics for '${track.title}' (${savedDoc.lines.size} lines)"
                    rawText.isBlank() ->
                        "Cleared custom main lyrics for '${track.title}'"
                    else ->
                        "Could not find readable lyric lines in the imported text"
                }
            }.onFailure { err ->
                _statusBanner.value = "Failed to save lyrics for '${track.title}': ${err.message ?: "storage error"}"
            }
        }
    }

    fun saveCustomLyrics(rawText: String) {
        val track = playbackState.value.currentTrack ?: return
        saveCustomLyricsForTrack(track, rawText)
    }

    fun tapSyncLine(lineIndex: Int) {
        val track = playbackState.value.currentTrack ?: return
        val doc = _lyricsDoc.value ?: return
        if (lineIndex !in doc.lines.indices) return

        val stampedMs = playbackPositionMs.value.coerceAtLeast(0L)
        val updatedLines = doc.lines.mapIndexed { idx, line ->
            when {
                idx == lineIndex -> line.copy(timestampMs = stampedMs)
                idx > lineIndex && line.timestampMs < stampedMs + (idx - lineIndex) * 400L ->
                    line.copy(timestampMs = stampedMs + (idx - lineIndex) * 1400L)
                else -> line
            }
        }
        val lrcText = container.lyricsEngine.exportLinesToLrc(updatedLines)
        lyricsLoadJob?.cancel()
        val expectedVersion = ++lyricsRequestVersion
        viewModelScope.launch {
            container.lyricsEngine.saveOffset(track.id, 0L)
            val savedDoc = container.lyricsEngine.saveCustomLyrics(
                track = track.copy(lyricsOffsetMs = 0L),
                rawText = lrcText,
                autoRomanize = preferences.value.autoRomanizeLyrics
            )
            if (playbackState.value.currentTrack?.id == track.id && expectedVersion == lyricsRequestVersion) {
                _lyricsDoc.value = savedDoc.copy(offsetMs = 0L)
            }
        }
    }

    fun startParty() = container.playbackManager.startPartySession(preferences.value.activeProfileName)
    fun joinParty(code: String, name: String) = container.playbackManager.joinPartySession(code, name)
    fun leaveParty() = container.playbackManager.leavePartySession()
    fun exportPartyQueue(): String = container.playbackManager.exportPartyQueueText()

    fun exportDiagnosticLogFile(): String {
        val file = container.logger.exportToLocalFile()
        _statusBanner.value = "Saved diagnostic log: ${file.name}"
        return file.absolutePath
    }

    fun exportBackupToUri(uri: Uri) {
        viewModelScope.launch {
            val ok = container.backupRepo.exportBackupToUri(uri)
            _statusBanner.value = if (ok) "Local backup saved" else "Backup export failed"
        }
    }

    fun restoreBackupFromUri(uri: Uri) {
        viewModelScope.launch {
            val ok = container.backupRepo.restoreBackupFromUri(uri)
            _statusBanner.value = if (ok) "Backup restored locally" else "Backup restore failed"
        }
    }

    fun getRediscoverTracks(): List<Track> {
        return visibleTracks.value.sortedByDescending { it.isLiked.compareTo(false) * 10 + it.playCount - it.skipCount }
            .take(6)
    }
}
