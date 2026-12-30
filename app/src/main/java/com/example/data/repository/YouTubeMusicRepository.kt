package com.example.data.repository

import android.content.Context
import com.example.data.local.AuthCookieStore
import com.example.data.local.GoogleAuthState
import com.example.data.local.TasteMemoryDao
import com.example.data.local.TrackDao
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.DownloadFormatOption
import com.example.data.model.HomeFeedData
import com.example.data.model.HomeShelf
import com.example.data.model.HomeShelfItem
import com.example.data.model.ShelfItemType
import com.example.data.model.TasteMemory
import com.example.data.model.Track
import com.example.data.model.VideoQualityOption
import com.example.data.remote.InnerTubeClient
import com.example.data.remote.ResolvedAudioStream
import com.example.playback.DiagnosticLogger
import com.example.playback.StreamCacheProvider
import com.example.playback.VideoCompanionAudioRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class HomeFeedResult(
    val feed: HomeFeedData,
    val fromCache: Boolean,
    val staleWarning: String? = null
)

class YouTubeMusicRepository(
    private val context: Context,
    private val innerTubeClient: InnerTubeClient,
    private val authCookieStore: AuthCookieStore,
    private val trackDao: TrackDao,
    private val tasteMemoryDao: TasteMemoryDao,
    private val logger: DiagnosticLogger,
    private val streamCacheProvider: StreamCacheProvider? = null
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val cacheFile = File(context.cacheDir, "ytm_home_cache_v1.json")
    private val videoCacheFile = File(context.cacheDir, "ytm_video_cache_v1.json")
    private val browseCacheFile = File(context.cacheDir, "ytm_browse_cache_v1.json")
    private val moodPlaylistsCacheFile = File(context.cacheDir, "ytm_mood_playlists_v1.json")
    private val offlineVideoUriFile = File(context.filesDir, "offline_video_uris.json")
    private val streamCache = ConcurrentHashMap<String, ResolvedAudioStream>()
    private val videoStreamCache = ConcurrentHashMap<String, ResolvedAudioStream>()
    private val browseDetailCache = ConcurrentHashMap<String, CachedBrowseEntry>()
    private val inFlightBrowse = ConcurrentHashMap<String, Deferred<Result<BrowseCollectionDetail>>>()
    private val moodPlaylistsMemoryCache = ConcurrentHashMap<String, CachedMoodPlaylistsEntry>()
    private val offlineVideoUris = ConcurrentHashMap<String, String>()
    private val downloadFormatsCache = ConcurrentHashMap<String, Pair<Long, List<DownloadFormatOption>>>()
    private val playableVideoQualitiesCache = ConcurrentHashMap<String, Pair<Long, List<VideoQualityOption>>>()
    private val failedClientsByVideoId = ConcurrentHashMap<String, MutableSet<String>>()
    private val failedUrlsByVideoId = ConcurrentHashMap<String, MutableSet<String>>()
    private val failedVideoClientsByVideoId = ConcurrentHashMap<String, MutableSet<String>>()
    private val failedVideoUrlsByVideoId = ConcurrentHashMap<String, MutableSet<String>>()
    @Volatile
    private var videoCacheLoadedFromDisk = false
    @Volatile
    private var browseCacheLoadedFromDisk = false
    @Volatile
    private var moodCacheLoadedFromDisk = false
    @Volatile
    private var offlineVideoUrisLoaded = false
    private val prewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveSemaphore = Semaphore(3)
    private val prewarmSemaphore = Semaphore(1)
    private val browsePrewarmSemaphore = Semaphore(4)
    private val verifyPlaylistSemaphore = Semaphore(5)
    private val resolveAttemptedAtMs = ConcurrentHashMap<String, Long>()
    private val openingBufferedAtMs = ConcurrentHashMap<String, Long>()
    private val inFlightPrewarmIds = ConcurrentHashMap.newKeySet<String>()
    private val inFlightBrowsePrewarmKeys = ConcurrentHashMap.newKeySet<String>()
    private val playbackBusy = MutableStateFlow(false)

    private val _readyStreamVideoIds = MutableStateFlow<Set<String>>(emptySet())
    val readyStreamVideoIds: StateFlow<Set<String>> = _readyStreamVideoIds.asStateFlow()

    private val authoritativeVideoAvailability = ConcurrentHashMap<String, Boolean>()
    private val videoAvailabilityMap = ConcurrentHashMap<String, Boolean>()
    private val _videoAvailability = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val videoAvailability: StateFlow<Map<String, Boolean>> = _videoAvailability.asStateFlow()

    fun recordVideoAvailability(videoId: String?, available: Boolean, authoritative: Boolean = true) {
        val clean = videoId?.removePrefix("ytm_")?.trim().orEmpty()
        if (clean.isEmpty()) return
        if (authoritative) {
            authoritativeVideoAvailability[clean] = available
            val prev = videoAvailabilityMap.put(clean, available)
            if (prev != available) {
                _videoAvailability.value = videoAvailabilityMap.toMap()
            }
        } else {
            if (authoritativeVideoAvailability.containsKey(clean)) return
            val prev = videoAvailabilityMap.putIfAbsent(clean, available)
            if (prev == null) {
                _videoAvailability.value = videoAvailabilityMap.toMap()
            }
        }
    }

    private fun availabilityKey(track: Track): String = extractVideoId(track) ?: track.id

    fun recordTrackVideoAvailability(track: Track, available: Boolean) {
        val key = availabilityKey(track)
        recordVideoAvailability(key, available, authoritative = true)
    }

    private fun seedVideoAvailabilityFromItems(items: List<HomeShelfItem>) {
        if (items.isEmpty()) return
        var changed = false
        for (item in items) {
            val hasVid = item.hasVideo ?: continue
            val clean = item.videoId?.removePrefix("ytm_")?.trim().orEmpty()
            if (clean.isEmpty() || authoritativeVideoAvailability.containsKey(clean)) continue
            if (videoAvailabilityMap.putIfAbsent(clean, hasVid) == null) {
                changed = true
            }
        }
        if (changed) {
            _videoAvailability.value = videoAvailabilityMap.toMap()
        }
    }

    private fun seedVideoAvailabilityFromFeed(feed: HomeFeedData) {
        val items = feed.shelves.flatMap { it.items }
        seedVideoAvailabilityFromItems(items)
    }

    private fun seedVideoAvailabilityFromDetail(detail: BrowseCollectionDetail) {
        seedVideoAvailabilityFromItems(detail.tracks)
        for (shelf in detail.subShelves) {
            seedVideoAvailabilityFromItems(shelf.items)
        }
    }

    @Volatile
    var onStreamResolved: ((videoId: String, stream: ResolvedAudioStream) -> Unit)? = null

    @Volatile
    var activePlayingVideoIdProvider: (() -> String?)? = null

    @Volatile
    private var memoryFeedCache: HomeFeedData? = null

    val authState: StateFlow<GoogleAuthState> = authCookieStore.authState

    suspend fun getHomeFeed(forceRefresh: Boolean = false): Result<HomeFeedResult> = withContext(Dispatchers.IO) {
        val isSignedIn = authCookieStore.authState.value.isSignedIn
        val cached = loadCachedFeed()

        if (!forceRefresh && cached != null && cached.isSignedInFeed == isSignedIn) {
            val ageMs = System.currentTimeMillis() - cached.fetchedAtMs
            if (ageMs in 0..FEED_CACHE_TTL_MS && cached.shelves.isNotEmpty()) {
                seedVideoAvailabilityFromFeed(cached)
                return@withContext Result.success(HomeFeedResult(feed = cached, fromCache = true))
            }
        }

        val remote = innerTubeClient.fetchHomeFeed(continuationToken = null)
        remote.fold(
            onSuccess = { fresh ->
                if (fresh.shelves.isNotEmpty()) {
                    val personalized = applyTasteReorderingIfGuest(fresh)
                    saveCachedFeed(personalized)
                    seedVideoAvailabilityFromFeed(personalized)
                    logger.log(
                        "YouTubeMusic",
                        "Loaded ${personalized.shelves.size} Home shelves (${if (isSignedIn) "Signed-in" else "Guest"})"
                    )
                    Result.success(HomeFeedResult(feed = personalized, fromCache = false))
                } else if (cached != null && cached.shelves.isNotEmpty()) {
                    Result.success(
                        HomeFeedResult(
                            feed = cached,
                            fromCache = true,
                            staleWarning = "Showing cached feed — Online Music returned an empty update"
                        )
                    )
                } else {
                    Result.failure(IllegalStateException("Online Music returned no shelves"))
                }
            },
            onFailure = { err ->
                if (cached != null && cached.shelves.isNotEmpty() && cached.isSignedInFeed == isSignedIn) {
                    Result.success(
                        HomeFeedResult(
                            feed = cached,
                            fromCache = true,
                            staleWarning = "Offline or connection issue — showing cached Home feed"
                        )
                    )
                } else {
                    Result.failure(err)
                }
            }
        )
    }

    suspend fun loadMoreHome(continuationToken: String): Result<HomeFeedData> = withContext(Dispatchers.IO) {
        innerTubeClient.fetchHomeFeed(continuationToken = continuationToken).onSuccess { page ->
            seedVideoAvailabilityFromFeed(page)
            val current = memoryFeedCache
            if (current != null && page.shelves.isNotEmpty()) {
                val merged = current.copy(
                    shelves = (current.shelves + page.shelves).distinctBy { "${it.title}_${it.id}" },
                    continuationToken = page.continuationToken,
                    fetchedAtMs = System.currentTimeMillis()
                )
                saveCachedFeed(merged)
            }
        }
    }

    private fun browseCacheKey(browseId: String, params: String?): String =
        if (params.isNullOrBlank()) browseId else "$browseId|$params"

    private fun ensureBrowseCacheLoaded() {
        if (browseCacheLoadedFromDisk) return
        synchronized(browseCacheFile) {
            if (browseCacheLoadedFromDisk) return
            browseCacheLoadedFromDisk = true
            if (!browseCacheFile.exists()) return
            runCatching {
                val now = System.currentTimeMillis()
                val map = json.decodeFromString<Map<String, CachedBrowseEntry>>(browseCacheFile.readText())
                for ((k, entry) in map) {
                    if (now - entry.fetchedAtMs <= BROWSE_CACHE_DISK_TTL_MS &&
                        (entry.detail.tracks.isNotEmpty() || entry.detail.subShelves.isNotEmpty())
                    ) {
                        browseDetailCache.putIfAbsent(k, entry)
                    }
                }
            }
        }
    }

    private fun persistBrowseCacheAsync() {
        prewarmScope.launch {
            runCatching {
                synchronized(browseCacheFile) {
                    val snapshot = browseDetailCache.entries
                        .sortedByDescending { it.value.fetchedAtMs }
                        .take(MAX_BROWSE_CACHE_ENTRIES)
                        .associate { it.key to it.value }
                    browseCacheFile.writeText(json.encodeToString(snapshot))
                }
            }
        }
    }

    private fun ensureMoodCacheLoaded() {
        if (moodCacheLoadedFromDisk) return
        synchronized(moodPlaylistsCacheFile) {
            if (moodCacheLoadedFromDisk) return
            moodCacheLoadedFromDisk = true
            if (!moodPlaylistsCacheFile.exists()) return
            runCatching {
                val now = System.currentTimeMillis()
                val map = json.decodeFromString<Map<String, CachedMoodPlaylistsEntry>>(moodPlaylistsCacheFile.readText())
                for ((k, entry) in map) {
                    if (now - entry.fetchedAtMs <= MOOD_CACHE_TTL_MS && entry.items.isNotEmpty()) {
                        moodPlaylistsMemoryCache.putIfAbsent(k, entry)
                    }
                }
            }
        }
    }

    private fun persistMoodCacheAsync() {
        prewarmScope.launch {
            runCatching {
                synchronized(moodPlaylistsCacheFile) {
                    val snapshot = moodPlaylistsMemoryCache.entries.associate { it.key to it.value }
                    moodPlaylistsCacheFile.writeText(json.encodeToString(snapshot))
                }
            }
        }
    }

    fun peekCachedMoodPlaylists(moodId: String): List<HomeShelfItem>? {
        ensureMoodCacheLoaded()
        val entry = moodPlaylistsMemoryCache[moodId] ?: return null
        val age = System.currentTimeMillis() - entry.fetchedAtMs
        return if (age in 0..MOOD_CACHE_TTL_MS && entry.items.isNotEmpty()) entry.items else null
    }

    fun cacheMoodPlaylists(moodId: String, items: List<HomeShelfItem>) {
        if (items.isEmpty()) return
        ensureMoodCacheLoaded()
        moodPlaylistsMemoryCache[moodId] = CachedMoodPlaylistsEntry(
            fetchedAtMs = System.currentTimeMillis(),
            items = items
        )
        persistMoodCacheAsync()
    }

    fun peekCachedBrowseDetail(browseId: String, params: String? = null): BrowseCollectionDetail? {
        ensureBrowseCacheLoaded()
        val key = browseCacheKey(browseId, params)
        val entry = browseDetailCache[key] ?: return null
        val age = System.currentTimeMillis() - entry.fetchedAtMs
        return if (age in 0..BROWSE_CACHE_DISK_TTL_MS &&
            (entry.detail.tracks.isNotEmpty() || entry.detail.subShelves.isNotEmpty())
        ) {
            seedVideoAvailabilityFromDetail(entry.detail)
            entry.detail
        } else {
            null
        }
    }

    fun isBrowseDetailFresh(browseId: String, params: String? = null): Boolean {
        ensureBrowseCacheLoaded()
        val entry = browseDetailCache[browseCacheKey(browseId, params)] ?: return false
        return (System.currentTimeMillis() - entry.fetchedAtMs) in 0..BROWSE_CACHE_TTL_MS
    }

    suspend fun getBrowseDetail(
        browseId: String,
        params: String? = null,
        continuationToken: String? = null,
        forceRefresh: Boolean = false
    ): Result<BrowseCollectionDetail> = withContext(Dispatchers.IO) {
        if (continuationToken != null) {
            return@withContext innerTubeClient.fetchBrowseDetail(browseId, params, continuationToken)
        }
        ensureBrowseCacheLoaded()
        val key = browseCacheKey(browseId, params)
        if (!forceRefresh) {
            val cached = browseDetailCache[key]
            if (cached != null &&
                (System.currentTimeMillis() - cached.fetchedAtMs) in 0..BROWSE_CACHE_TTL_MS &&
                (cached.detail.tracks.isNotEmpty() || cached.detail.subShelves.isNotEmpty())
            ) {
                return@withContext Result.success(cached.detail)
            }
        }
        val existing = inFlightBrowse[key]
        if (existing != null && existing.isActive) {
            return@withContext existing.await()
        }
        val deferred = prewarmScope.async {
            try {
                innerTubeClient.fetchBrowseDetail(browseId, params, null).onSuccess { detail ->
                    if (detail.tracks.isNotEmpty() || detail.subShelves.isNotEmpty()) {
                        seedVideoAvailabilityFromDetail(detail)
                        browseDetailCache[key] = CachedBrowseEntry(
                            fetchedAtMs = System.currentTimeMillis(),
                            detail = detail
                        )
                        if (browseDetailCache.size > MAX_BROWSE_CACHE_ENTRIES + 20) {
                            val toEvict = browseDetailCache.entries
                                .sortedBy { it.value.fetchedAtMs }
                                .take(browseDetailCache.size - MAX_BROWSE_CACHE_ENTRIES)
                            toEvict.forEach { browseDetailCache.remove(it.key) }
                        }
                        persistBrowseCacheAsync()
                    }
                }
            } finally {
                inFlightBrowse.remove(key)
            }
        }
        val raced = inFlightBrowse.putIfAbsent(key, deferred)
        if (raced != null && raced.isActive) {
            deferred.cancel()
            raced.await()
        } else {
            deferred.await()
        }
    }

    fun prewarmBrowseDetails(items: List<HomeShelfItem>, maxCount: Int = 8) {
        if (items.isEmpty()) return
        ensureBrowseCacheLoaded()
        val targets = items
            .filter { !it.browseId.isNullOrBlank() }
            .distinctBy { browseCacheKey(it.browseId!!, it.params) }
            .take(maxCount)
        targets.forEach { item ->
            val bid = item.browseId ?: return@forEach
            val key = browseCacheKey(bid, item.params)
            if (isBrowseDetailFresh(bid, item.params)) return@forEach
            if (!inFlightBrowsePrewarmKeys.add(key)) return@forEach
            prewarmScope.launch {
                try {
                    browsePrewarmSemaphore.withPermit {
                        if (!isBrowseDetailFresh(bid, item.params)) {
                            withTimeoutOrNull(6_000L) {
                                getBrowseDetail(bid, item.params)
                            }
                        }
                    }
                } finally {
                    inFlightBrowsePrewarmKeys.remove(key)
                }
            }
        }
    }

    fun prewarmMoodPlaylists(moods: List<com.example.data.model.OnlineMoodOption>) {
        if (moods.isEmpty()) return
        ensureMoodCacheLoaded()
        moods.forEach { mood ->
            if (peekCachedMoodPlaylists(mood.id) != null) return@forEach
            val lockKey = "mood_${mood.id}"
            if (!inFlightBrowsePrewarmKeys.add(lockKey)) return@forEach
            prewarmScope.launch {
                try {
                    browsePrewarmSemaphore.withPermit {
                        if (peekCachedMoodPlaylists(mood.id) == null) {
                            val items = withTimeoutOrNull(6_000L) {
                                searchPlaylists(mood.query, maxItems = 14)
                            }.orEmpty()
                            if (items.isNotEmpty()) {
                                cacheMoodPlaylists(mood.id, items)
                                prewarmBrowseDetails(items, maxCount = 4)
                            }
                        }
                    }
                } finally {
                    inFlightBrowsePrewarmKeys.remove(lockKey)
                }
            }
        }
    }

    /**
     * Verifies candidate playlists by fetching their track lists concurrently (which also warms
     * the browse detail cache so opening any returned playlist is near-instant) and keeping only
     * playlists that genuinely contain the searched track.
     */
    suspend fun filterPlaylistsContainingTrack(
        query: String,
        candidates: List<HomeShelfItem>,
        matchedTracks: List<Track>
    ): List<HomeShelfItem> = withContext(Dispatchers.IO) {
        if (candidates.isEmpty()) return@withContext emptyList()
        val normQuery = normalizeTrackMatchText(query)
        val queryTokens = tokenizeForMatch(normQuery)
        if (normQuery.isBlank() && matchedTracks.isEmpty()) return@withContext emptyList()

        // Build target video IDs and normalized title/artist signatures from top matching tracks
        val strongMatchedTracks = matchedTracks
            .filter { track ->
                val nt = normalizeTrackMatchText(track.title)
                val na = normalizeTrackMatchText(track.artist)
                val combined = "$nt $na".trim()
                nt == normQuery ||
                    combined.contains(normQuery) ||
                    tokenOverlapRatio(queryTokens, tokenizeForMatch(combined)) >= 0.55
            }
            .ifEmpty { matchedTracks.take(2) }
            .take(6)

        val targetVideoIds = strongMatchedTracks
            .mapNotNull { extractVideoId(it) }
            .toSet()
        val targetTitles = buildList {
            strongMatchedTracks.forEach { t ->
                val cleaned = normalizeTrackMatchText(t.title)
                if (cleaned.length >= 2) add(cleaned)
            }
            if (isEmpty() && normQuery.length >= 2) add(normQuery)
        }.distinct()
        val targetTitleTokenSets = targetTitles.map { tokenizeForMatch(it) }.filter { it.isNotEmpty() }
        val targetArtistTokens = strongMatchedTracks
            .flatMap { tokenizeForMatch(normalizeTrackMatchText(it.artist)) }
            .filter { it.length >= 3 }
            .toSet()

        coroutineScope {
            candidates
                .filter { !it.browseId.isNullOrBlank() }
                .distinctBy { it.browseId!! }
                .map { playlist ->
                    async {
                        val bid = playlist.browseId ?: return@async null
                        val detail = verifyPlaylistSemaphore.withPermit {
                            withTimeoutOrNull(4_500L) {
                                getBrowseDetail(bid, playlist.params).getOrNull()
                            }
                        } ?: return@async null
                        if (detail.tracks.isEmpty()) return@async null

                        val containsTrack = detail.tracks.any { item ->
                            val itemVid = item.videoId?.removePrefix("ytm_")?.trim()
                            if (!itemVid.isNullOrBlank() && itemVid in targetVideoIds) {
                                return@any true
                            }
                            val itemTitle = normalizeTrackMatchText(item.title)
                            if (itemTitle.isBlank()) return@any false
                            val itemTitleTokens = tokenizeForMatch(itemTitle)
                            val titleMatches = targetTitles.any { target ->
                                itemTitle == target ||
                                    (target.length >= 4 && itemTitle.contains(target)) ||
                                    (itemTitle.length >= 4 && target.contains(itemTitle) &&
                                        itemTitle.length.toDouble() / target.length.toDouble() >= 0.72)
                            } || targetTitleTokenSets.any { targetTokens ->
                                tokenOverlapRatio(targetTokens, itemTitleTokens) >= 0.78
                            }
                            if (!titleMatches) return@any false

                            // If we know the artist and the title is short/generic, require artist overlap too
                            if (itemTitleTokens.size <= 2 && targetArtistTokens.isNotEmpty()) {
                                val itemArtistTokens = tokenizeForMatch(normalizeTrackMatchText(item.primaryArtistName))
                                if (itemArtistTokens.isNotEmpty()) {
                                    itemArtistTokens.any { it in targetArtistTokens }
                                } else {
                                    true
                                }
                            } else {
                                true
                            }
                        }
                        if (containsTrack) playlist else null
                    }
                }
                .awaitAll()
                .filterNotNull()
        }
    }

    suspend fun searchSongs(query: String): List<Track> = withContext(Dispatchers.IO) {
        val items = innerTubeClient.searchSongs(query).getOrDefault(emptyList())
        seedVideoAvailabilityFromItems(items)
        items.map { it.toTrack() }
    }

    suspend fun searchSongsResult(query: String): Result<List<Track>> = withContext(Dispatchers.IO) {
        innerTubeClient.searchSongs(query).map { list ->
            seedVideoAvailabilityFromItems(list)
            list.map { it.toTrack() }
        }
    }

    suspend fun searchVideos(query: String): List<Track> = withContext(Dispatchers.IO) {
        val items = innerTubeClient.searchVideos(query).getOrDefault(emptyList())
        seedVideoAvailabilityFromItems(items)
        items.map { it.toTrack() }
    }

    suspend fun searchVideosResult(query: String): Result<List<Track>> = withContext(Dispatchers.IO) {
        innerTubeClient.searchVideos(query).map { list ->
            seedVideoAvailabilityFromItems(list)
            list.map { it.toTrack() }
        }
    }

    suspend fun searchPlaylists(query: String, maxItems: Int = 14): List<HomeShelfItem> = withContext(Dispatchers.IO) {
        innerTubeClient.searchPlaylists(query, maxItems = maxItems).getOrDefault(emptyList())
    }

    suspend fun searchPlaylistsResult(query: String, maxItems: Int = 14): Result<List<HomeShelfItem>> = withContext(Dispatchers.IO) {
        innerTubeClient.searchPlaylists(query, maxItems = maxItems)
    }

    fun isTrackPlayableDirectly(track: Track): Boolean {
        val uri = track.uri
        if (uri.startsWith("ytm://") || uri.contains("/streams/")) return false
        return uri.startsWith("https://") ||
            uri.startsWith("http://") ||
            uri.startsWith("file://") ||
            uri.startsWith("content://")
    }

    private fun applyResolvedAudioToTrack(track: Track, resolved: ResolvedAudioStream): Track {
        val vid = extractVideoId(track)
        val cachedVideo = vid?.let { videoStreamCache[it] }
        val hasRealCachedVideo = cachedVideo != null &&
            !com.example.data.remote.YouTubeVideoSearchHelper.isLikelySquareArtTrackVideo(
                cachedVideo.widthPx,
                cachedVideo.heightPx
            )
        val effectiveCodec = when {
            (resolved.codec == com.example.data.model.AudioCodec.OPUS ||
                resolved.codec == com.example.data.model.AudioCodec.WEBM) && hasRealCachedVideo ->
                com.example.data.model.AudioCodec.WEBM
            resolved.codec == com.example.data.model.AudioCodec.WEBM && !resolved.isVideo ->
                com.example.data.model.AudioCodec.OPUS
            else -> resolved.codec
        }
        val ext = when (effectiveCodec) {
            com.example.data.model.AudioCodec.M4A -> "m4a"
            com.example.data.model.AudioCodec.WEBM -> "webm"
            com.example.data.model.AudioCodec.OPUS -> "opus"
            com.example.data.model.AudioCodec.FLAC -> "flac"
            com.example.data.model.AudioCodec.MP3 -> "mp3"
            else -> track.fileName.substringAfterLast('.', "opus").ifBlank { "opus" }
        }
        val baseName = track.fileName.substringBeforeLast('.', track.title.take(40)).ifBlank { track.title.take(40) }
        val resolvedSampleRate = when {
            effectiveCodec == com.example.data.model.AudioCodec.M4A && track.sampleRateHz == 48000 -> 44100
            else -> track.sampleRateHz
        }
        return track.copy(
            uri = resolved.url,
            codec = effectiveCodec,
            bitrateKbps = resolved.bitrateKbps.takeIf { it > 0 } ?: track.bitrateKbps,
            sampleRateHz = resolvedSampleRate,
            fileName = "$baseName.$ext"
        )
    }

    private fun offlineCachedTrackFallback(track: Track, videoId: String): Track? {
        val entry = streamCacheProvider?.findPlayableCachedStream(videoId) ?: return null
        val codec = com.example.data.model.AudioCodec.fromExtensionOrMime(entry.codecName)
            .takeIf { it != com.example.data.model.AudioCodec.UNKNOWN } ?: track.codec
        val stream = ResolvedAudioStream(
            url = entry.streamUrl,
            codec = codec,
            bitrateKbps = entry.bitrateKbps,
            expiresAtMs = System.currentTimeMillis() + 60 * 60_000L,
            clientUsed = "offline_cache"
        )
        return applyResolvedAudioToTrack(track, stream)
    }

    fun cacheTrackForOffline(track: Track, isPinnedLiked: Boolean = false) {
        val vid = extractVideoId(track) ?: return
        val url = when {
            track.uri.startsWith("http://") || track.uri.startsWith("https://") -> track.uri
            else -> streamCache[vid]?.url
        } ?: return
        streamCacheProvider?.cacheFullTrackForOffline(
            videoId = vid,
            streamUrl = url,
            codecName = track.codec.name,
            bitrateKbps = track.bitrateKbps,
            sampleRateHz = track.sampleRateHz,
            isPinnedLiked = isPinnedLiked
        )
    }

    fun updateOfflineLikedPin(track: Track, isLiked: Boolean) {
        val vid = extractVideoId(track) ?: return
        streamCacheProvider?.setLikedPinned(vid, isLiked)
        if (isLiked) {
            cacheTrackForOffline(track, isPinnedLiked = true)
        }
    }

    fun peekCachedTrack(track: Track): Track? {
        val vid = extractVideoId(track) ?: return if (isTrackPlayableDirectly(track)) track else null
        val cached = streamCache[vid]
        if (cached != null && System.currentTimeMillis() < cached.expiresAtMs - 60_000L) {
            return applyResolvedAudioToTrack(track, cached)
        }
        if (streamCacheProvider?.isDeviceOffline() == true) {
            offlineCachedTrackFallback(track, vid)?.let { return it }
        }
        return if (isTrackPlayableDirectly(track)) track else null
    }

    fun isTrackPrewarmed(track: Track): Boolean {
        if (isTrackPlayableDirectly(track)) return true
        val vid = extractVideoId(track) ?: return false
        val cached = streamCache[vid] ?: return false
        if (System.currentTimeMillis() >= cached.expiresAtMs - 60_000L) return false
        val providerBuffered = streamCacheProvider?.isOpeningBuffered(vid, cached.url) ?: true
        return providerBuffered ||
            (InnerTubeClient.isHlsStreamUrl(cached.url) && openingBufferedAtMs.containsKey(vid))
    }

    fun setPlaybackBusy(busy: Boolean) {
        playbackBusy.value = busy
        streamCacheProvider?.setPlaybackBusy(busy)
    }

    fun cancelPrewarmForVideo(videoId: String) {
        streamCacheProvider?.cancelPrewarm(videoId)
    }

    fun prebufferNextTrack(track: Track) {
        if (!track.uri.startsWith("https://") && !track.uri.startsWith("http://")) return
        val vid = extractVideoId(track) ?: return
        if (vid == activePlayingVideoIdProvider?.invoke()) return
        val provider = streamCacheProvider ?: return
        if (provider.hasBufferedTarget(vid, track.uri, StreamCacheProvider.NEXT_TRACK_PREFETCH_BYTES)) {
            openingBufferedAtMs[vid] = System.currentTimeMillis()
            return
        }
        val lockKey = "next_$vid"
        if (!inFlightPrewarmIds.add(lockKey)) return
        prewarmScope.launch {
            try {
                repeat(3) {
                    playbackBusy.first { !it }
                    var finished = false
                    prewarmSemaphore.withPermit {
                        if (playbackBusy.value) return@withPermit
                        if (vid == activePlayingVideoIdProvider?.invoke()) {
                            finished = true
                            return@withPermit
                        }
                        val ok = provider.prebufferOpeningSegment(
                            videoId = vid,
                            streamUrl = track.uri,
                            targetBytes = StreamCacheProvider.NEXT_TRACK_PREFETCH_BYTES
                        )
                        if (ok) {
                            openingBufferedAtMs[vid] = System.currentTimeMillis()
                            finished = true
                        } else if (!playbackBusy.value) {
                            finished = true
                        }
                    }
                    if (finished) return@launch
                }
            } finally {
                inFlightPrewarmIds.remove(lockKey)
            }
        }
    }

    fun prewarmVisibleTracks(tracks: List<Track>, activeVideoId: String? = activePlayingVideoIdProvider?.invoke()) {
        if (tracks.isEmpty()) return
        val now = System.currentTimeMillis()
        val uniqueTargets = tracks
            .mapNotNull { track ->
                if (isTrackPlayableDirectly(track)) return@mapNotNull null
                val vid = extractVideoId(track) ?: return@mapNotNull null
                if (!track.uri.startsWith("ytm://") && !track.uri.contains("/streams/") && !track.id.startsWith("ytm_")) {
                    return@mapNotNull null
                }
                if (vid == activeVideoId) return@mapNotNull null
                vid to track
            }
            .distinctBy { it.first }
            .take(MAX_VISIBLE_PREWARM_BATCH)

        uniqueTargets.forEachIndexed { index, (vid, track) ->
            if (vid == (activePlayingVideoIdProvider?.invoke() ?: activeVideoId)) return@forEachIndexed
            val shouldPrebufferOpening = index < MAX_OPENING_PREBUFFER_BATCH

            val cached = streamCache[vid]
            val urlValid = cached != null && now < cached.expiresAtMs - 60_000L
            if (urlValid) {
                val cachedStream = cached!!
                markVideoReady(vid)
                onStreamResolved?.invoke(vid, cachedStream)
                val openingReady = (streamCacheProvider?.hasBufferedTarget(
                    vid,
                    cachedStream.url,
                    StreamCacheProvider.FIRST_SECOND_PREFETCH_BYTES
                ) ?: true) ||
                    (InnerTubeClient.isHlsStreamUrl(cachedStream.url) && openingBufferedAtMs.containsKey(vid))
                // Stream URL is already playable & buffered/prewarmed — stop finding stream server!
                if (openingReady || !shouldPrebufferOpening) return@forEachIndexed

                if (!inFlightPrewarmIds.add(vid)) return@forEachIndexed
                prewarmScope.launch {
                    try {
                        playbackBusy.first { !it }
                        prewarmSemaphore.withPermit {
                            if (playbackBusy.value || vid == activePlayingVideoIdProvider?.invoke()) return@withPermit
                            val ok = streamCacheProvider?.prebufferOpeningSegment(
                                videoId = vid,
                                streamUrl = cachedStream.url
                            ) ?: false
                            if (ok) {
                                openingBufferedAtMs[vid] = System.currentTimeMillis()
                            }
                        }
                    } finally {
                        inFlightPrewarmIds.remove(vid)
                    }
                }
                return@forEachIndexed
            }

            val lastAttempt = resolveAttemptedAtMs[vid]
            if (lastAttempt != null && (now - lastAttempt) < PREWARM_RETRY_COOLDOWN_MS) {
                return@forEachIndexed
            }
            if (!inFlightPrewarmIds.add(vid)) return@forEachIndexed

            prewarmScope.launch {
                try {
                    playbackBusy.first { !it }
                    val resolved = resolveSemaphore.withPermit {
                        if (playbackBusy.value || vid == activePlayingVideoIdProvider?.invoke()) return@withPermit null
                        val freshCached = streamCache[vid]
                        if (freshCached != null && System.currentTimeMillis() < freshCached.expiresAtMs - 60_000L) {
                            freshCached
                        } else {
                            resolveAttemptedAtMs[vid] = System.currentTimeMillis()
                            resolveAudioStream(
                                videoId = vid,
                                forceRefresh = false,
                                trackTitle = track.title,
                                trackArtist = track.artist,
                                trackDurationMs = track.durationMs
                            ).getOrNull()
                        }
                    } ?: return@launch

                    if (shouldPrebufferOpening && vid != activePlayingVideoIdProvider?.invoke()) {
                        playbackBusy.first { !it }
                        prewarmSemaphore.withPermit {
                            if (playbackBusy.value || vid == activePlayingVideoIdProvider?.invoke()) return@withPermit
                            val ok = streamCacheProvider?.prebufferOpeningSegment(
                                videoId = vid,
                                streamUrl = resolved.url
                            ) ?: false
                            if (ok) {
                                openingBufferedAtMs[vid] = System.currentTimeMillis()
                            }
                        }
                    }
                } finally {
                    inFlightPrewarmIds.remove(vid)
                }
            }
        }
    }

    suspend fun resolveAudioStream(
        videoId: String,
        forceRefresh: Boolean = false,
        trackTitle: String? = null,
        trackArtist: String? = null,
        trackDurationMs: Long = 0L
    ): Result<ResolvedAudioStream> {
        if (!forceRefresh) {
            val cached = streamCache[videoId]
            if (cached != null && System.currentTimeMillis() < cached.expiresAtMs - 60_000L) {
                markVideoReady(videoId)
                return Result.success(cached)
            }
        }
        val excludedClients = if (forceRefresh) failedClientsByVideoId[videoId]?.toSet().orEmpty() else emptySet()
        val excludedUrls = if (forceRefresh) failedUrlsByVideoId[videoId]?.toSet().orEmpty() else emptySet()
        return innerTubeClient.resolveAudioStream(
            videoId = videoId,
            trackTitle = trackTitle,
            trackArtist = trackArtist,
            trackDurationMs = trackDurationMs,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls
        ).onSuccess { stream ->
            streamCache[videoId] = stream
            markVideoReady(videoId)
            onStreamResolved?.invoke(videoId, stream)
        }.onFailure {
            if (excludedClients.isNotEmpty() || excludedUrls.isNotEmpty()) {
                failedClientsByVideoId.remove(videoId)
                failedUrlsByVideoId.remove(videoId)
            }
        }
    }

    suspend fun resolveTrackForPlaybackResult(track: Track, forceRefresh: Boolean = false): Result<Track> {
        val videoId = extractVideoId(track)
        if (!forceRefresh) {
            peekCachedTrack(track)?.let { hit -> return Result.success(hit) }
            if (videoId != null && streamCacheProvider?.isDeviceOffline() == true) {
                offlineCachedTrackFallback(track, videoId)?.let { return Result.success(it) }
            }
        }
        val needsResolution = forceRefresh ||
            track.uri.startsWith("ytm://") ||
            track.uri.contains("/streams/")
        if (!needsResolution) return Result.success(track)

        if (videoId.isNullOrBlank()) return Result.success(track)

        return resolveAudioStream(
            videoId = videoId,
            forceRefresh = forceRefresh,
            trackTitle = track.title,
            trackArtist = track.artist,
            trackDurationMs = track.durationMs
        ).map { resolved ->
            applyResolvedAudioToTrack(track, resolved)
        }.recoverCatching { err ->
            // Offline/network fallback: serve previously played or liked audio straight from SimpleCache.
            offlineCachedTrackFallback(track, videoId)?.let { cachedHit ->
                logger.log("YouTubeMusic", "Serving offline cached stream for $videoId")
                return@recoverCatching cachedHit
            }
            throw err
        }
    }

    suspend fun resolveTrackForPlayback(track: Track, forceRefresh: Boolean = false): Track {
        return resolveTrackForPlaybackResult(track, forceRefresh).getOrDefault(track)
    }

    private fun markVideoReady(videoId: String) {
        val current = _readyStreamVideoIds.value
        if (videoId !in current) {
            _readyStreamVideoIds.value = current + videoId
        }
    }

    fun markStreamFailed(track: Track, failedUrl: String? = track.uri) {
        val vid = extractVideoId(track) ?: return
        val cached = streamCache.remove(vid)
        resolveAttemptedAtMs.remove(vid)
        openingBufferedAtMs.remove(vid)
        _readyStreamVideoIds.value = _readyStreamVideoIds.value - vid
        val urlSet = failedUrlsByVideoId.getOrPut(vid) { ConcurrentHashMap.newKeySet() }
        val urlToRecord = failedUrl?.takeIf { it.startsWith("http") }
            ?: track.uri.takeIf { it.startsWith("http") }
        if (!urlToRecord.isNullOrBlank()) {
            urlSet.add(urlToRecord)
            VideoCompanionAudioRegistry.remove(urlToRecord)
            streamCacheProvider?.evictStreamKey(vid, urlToRecord)
        }
        val clientSet = failedClientsByVideoId.getOrPut(vid) { ConcurrentHashMap.newKeySet() }
        cached?.clientUsed?.takeIf { it.isNotBlank() }?.let { clientSet.add(it) }
        urlToRecord?.let { InnerTubeClient.extractClientTagFromStreamUrl(it) }?.let { clientSet.add(it) }
        logger.log("YouTubeMusic", "Blacklisted failed stream for $vid (clients=$clientSet)")
    }

    fun clearStreamFailures(track: Track) {
        val vid = extractVideoId(track) ?: return
        failedClientsByVideoId.remove(vid)
        failedUrlsByVideoId.remove(vid)
    }

    fun invalidateStreamCache(track: Track) {
        markStreamFailed(track, track.uri)
    }

    fun clearStreamCache() {
        streamCache.clear()
        resolveAttemptedAtMs.clear()
        openingBufferedAtMs.clear()
        _readyStreamVideoIds.value = emptySet()
    }

    private fun ensureVideoCacheLoaded() {
        if (videoCacheLoadedFromDisk) return
        synchronized(videoCacheFile) {
            if (videoCacheLoadedFromDisk) return
            videoCacheLoadedFromDisk = true
            if (!videoCacheFile.exists()) return
            runCatching {
                val map = json.decodeFromString<Map<String, CachedVideoStreamEntry>>(videoCacheFile.readText())
                for ((vid, entry) in map) {
                    if (entry.url.startsWith("http")) {
                        val stream = ResolvedAudioStream(
                            url = entry.url,
                            codec = com.example.data.model.AudioCodec.fromExtensionOrMime(entry.codecLabel),
                            bitrateKbps = entry.bitrateKbps,
                            expiresAtMs = entry.expiresAtMs,
                            clientUsed = entry.clientUsed,
                            isVideo = true,
                            mimeType = entry.mimeType,
                            companionAudioUrl = entry.companionAudioUrl,
                            heightPx = entry.heightPx,
                            widthPx = entry.widthPx,
                            qualityLabel = entry.qualityLabel,
                            resolvedVideoId = entry.resolvedVideoId
                        )
                        videoStreamCache.putIfAbsent(vid, stream)
                        if (stream.widthPx > 0 && stream.heightPx > 0) {
                            val isArtOnly = com.example.data.remote.YouTubeVideoSearchHelper
                                .isLikelySquareArtTrackVideo(stream.widthPx, stream.heightPx)
                            recordVideoAvailability(vid, !isArtOnly, authoritative = true)
                        }
                        if (!stream.companionAudioUrl.isNullOrBlank()) {
                            VideoCompanionAudioRegistry.register(stream.url, stream.companionAudioUrl, entry.resolvedVideoId ?: vid)
                        }
                    }
                }
            }
        }
    }

    private fun persistVideoCache() {
        runCatching {
            val snapshot = videoStreamCache.entries.take(80).associate { (vid, s) ->
                vid to CachedVideoStreamEntry(
                    url = s.url,
                    codecLabel = s.codec.name,
                    bitrateKbps = s.bitrateKbps,
                    expiresAtMs = s.expiresAtMs,
                    clientUsed = s.clientUsed,
                    mimeType = s.mimeType,
                    companionAudioUrl = s.companionAudioUrl,
                    heightPx = s.heightPx,
                    widthPx = s.widthPx,
                    qualityLabel = s.qualityLabel,
                    resolvedVideoId = s.resolvedVideoId
                )
            }
            videoCacheFile.writeText(json.encodeToString(snapshot))
        }
    }

    private fun ensureOfflineVideoUrisLoaded() {
        if (offlineVideoUrisLoaded) return
        synchronized(offlineVideoUriFile) {
            if (offlineVideoUrisLoaded) return
            offlineVideoUrisLoaded = true
            if (!offlineVideoUriFile.exists()) return
            runCatching {
                val map = json.decodeFromString<Map<String, String>>(offlineVideoUriFile.readText())
                offlineVideoUris.putAll(map)
                for (vid in map.keys) {
                    recordVideoAvailability(vid, true, authoritative = true)
                }
            }
        }
    }

    fun registerOfflineVideoUri(track: Track, savedUri: String) {
        val vid = extractVideoId(track) ?: return
        if (savedUri.isBlank()) return
        ensureOfflineVideoUrisLoaded()
        offlineVideoUris[vid] = savedUri
        recordVideoAvailability(vid, true, authoritative = true)
        runCatching {
            offlineVideoUriFile.writeText(json.encodeToString(offlineVideoUris.toMap()))
        }
        logger.log("YouTubeMusic", "Registered offline video for $vid -> $savedUri")
    }

    private fun findOfflineLocalVideoUri(videoId: String): String? {
        findOfflineLocalVideoFile(videoId)?.let { local ->
            return android.net.Uri.fromFile(local).toString()
        }
        ensureOfflineVideoUrisLoaded()
        val recorded = offlineVideoUris[videoId] ?: return null
        val exists = when {
            recorded.startsWith("file://") -> {
                val p = android.net.Uri.parse(recorded).path
                !p.isNullOrBlank() && File(p).let { it.exists() && it.length() > 1024L }
            }
            recorded.startsWith("content://") -> {
                runCatching {
                    context.contentResolver.openAssetFileDescriptor(android.net.Uri.parse(recorded), "r")?.use { fd ->
                        fd.length != 0L
                    } ?: false
                }.getOrDefault(false)
            }
            else -> false
        }
        return if (exists) {
            recorded
        } else {
            offlineVideoUris.remove(videoId)
            null
        }
    }

    private fun findOfflineLocalVideoFile(videoId: String): File? {
        val dir = File(context.filesDir, OFFLINE_VIDEO_DIR)
        if (!dir.exists()) return null
        val exts = listOf("mp4", "m4v", "webm", "mkv")
        return exts.map { File(dir, "$videoId.$it") }.firstOrNull { it.exists() && it.length() > 1024L }
    }

    suspend fun fetchDownloadFormats(track: Track): Result<List<DownloadFormatOption>> = withContext(Dispatchers.IO) {
        val vid = extractVideoId(track)
            ?: return@withContext Result.failure(IllegalStateException("No online format list for this track."))
        val cached = downloadFormatsCache[vid]
        if (cached != null && System.currentTimeMillis() - cached.first < DOWNLOAD_FORMATS_TTL_MS && cached.second.isNotEmpty()) {
            return@withContext Result.success(cached.second)
        }
        val res = innerTubeClient.fetchDownloadFormats(vid, track.durationMs)
        val altVid = videoStreamCache[vid]?.resolvedVideoId?.takeIf { it.isNotBlank() && it != vid }
        val finalRes = if (altVid != null) {
            val baseList = res.getOrDefault(emptyList())
            val hasVideo = baseList.any { it.isVideo }
            if (!hasVideo) {
                val altFormats = innerTubeClient.fetchDownloadFormats(altVid, track.durationMs).getOrDefault(emptyList())
                val merged = if (baseList.any { !it.isVideo }) {
                    baseList + altFormats.filter { it.isVideo }
                } else {
                    altFormats
                }
                if (merged.isNotEmpty()) Result.success(merged) else res
            } else {
                res
            }
        } else {
            res
        }
        finalRes.onSuccess { list ->
            if (list.isNotEmpty()) {
                downloadFormatsCache[vid] = System.currentTimeMillis() to list
            }
        }
        finalRes
    }

    suspend fun resolveDownloadAudioCandidatesForRetry(
        track: Track,
        preferredContainer: String?,
        preferredBitrateKbps: Int,
        excludedUrls: Set<String>,
        excludedClients: Set<String>
    ): List<DownloadFormatOption> = withContext(Dispatchers.IO) {
        val vid = extractVideoId(track) ?: return@withContext emptyList()
        downloadFormatsCache.remove(vid)
        innerTubeClient.fetchDownloadAudioRetryCandidates(
            videoId = vid,
            preferredContainer = preferredContainer,
            preferredBitrateKbps = preferredBitrateKbps,
            trackDurationMs = track.durationMs,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls
        )
    }

    suspend fun resolveDownloadVideoCandidatesForRetry(
        track: Track,
        targetHeightPx: Int,
        preferredContainer: String?,
        excludedUrls: Set<String>,
        excludedClients: Set<String>
    ): List<DownloadFormatOption> = withContext(Dispatchers.IO) {
        val vid = extractVideoId(track) ?: return@withContext emptyList()
        downloadFormatsCache.remove(vid)
        val primary = innerTubeClient.fetchDownloadVideoRetryCandidates(
            videoId = vid,
            targetHeightPx = targetHeightPx,
            preferredContainer = preferredContainer,
            trackDurationMs = track.durationMs,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls
        )
        if (primary.isNotEmpty()) return@withContext primary
        val altVid = videoStreamCache[vid]?.resolvedVideoId?.takeIf { it.isNotBlank() && it != vid }
            ?: return@withContext emptyList()
        innerTubeClient.fetchDownloadVideoRetryCandidates(
            videoId = altVid,
            targetHeightPx = targetHeightPx,
            preferredContainer = preferredContainer,
            trackDurationMs = track.durationMs,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls
        )
    }

    suspend fun fetchPlayableVideoQualities(
        track: Track,
        forceRefresh: Boolean = false
    ): Result<List<VideoQualityOption>> = withContext(Dispatchers.IO) {
        if (track.hasDirectVideoContainer) {
            return@withContext Result.success(emptyList())
        }
        val vid = extractVideoId(track)
            ?: return@withContext Result.failure(IllegalStateException("No online video qualities for this track."))
        if (findOfflineLocalVideoUri(vid) != null) {
            return@withContext Result.success(emptyList())
        }
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = playableVideoQualitiesCache[vid]
            if (cached != null && now - cached.first < DOWNLOAD_FORMATS_TTL_MS && cached.second.isNotEmpty()) {
                val fresh = cached.second.filter { it.expiresAtMs <= 0L || now < it.expiresAtMs - 60_000L }
                if (fresh.isNotEmpty()) {
                    return@withContext Result.success(fresh)
                }
            }
        }
        val cachedAltVid = videoStreamCache[vid]?.resolvedVideoId
        val targetVid = cachedAltVid?.takeIf { it.isNotBlank() } ?: vid
        val excludedClients = if (forceRefresh) failedVideoClientsByVideoId[vid]?.toSet().orEmpty() else emptySet()
        val excludedUrls = if (forceRefresh) failedVideoUrlsByVideoId[vid]?.toSet().orEmpty() else emptySet()
        val res = innerTubeClient.fetchPlayableVideoQualities(
            videoId = targetVid,
            trackDurationMs = track.durationMs,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls
        )
        res.onSuccess { list ->
            if (list.isNotEmpty()) {
                playableVideoQualitiesCache[vid] = System.currentTimeMillis() to list
            }
        }
        res
    }

    fun cacheSelectedVideoQuality(track: Track, option: VideoQualityOption) {
        val vid = extractVideoId(track) ?: return
        VideoCompanionAudioRegistry.register(option.streamUrl, option.companionAudioUrl, vid)
        videoStreamCache[vid] = ResolvedAudioStream(
            url = option.streamUrl,
            codec = option.codec,
            bitrateKbps = option.bitrateKbps.coerceAtLeast(128),
            expiresAtMs = if (option.expiresAtMs > 0L) option.expiresAtMs else System.currentTimeMillis() + 45 * 60_000L,
            clientUsed = option.clientUsed,
            isVideo = true,
            mimeType = option.mimeType,
            companionAudioUrl = option.companionAudioUrl,
            heightPx = option.heightPx,
            qualityLabel = option.label
        )
        persistVideoCache()
    }

    fun peekCachedVideoTrack(track: Track): Track? {
        if (track.hasDirectVideoContainer) return track
        val vid = extractVideoId(track) ?: return null
        findOfflineLocalVideoUri(vid)?.let { localUri ->
            return track.copy(videoStreamUrl = localUri)
        }
        ensureVideoCacheLoaded()
        val cached = videoStreamCache[vid] ?: return null
        val isFresh = System.currentTimeMillis() < cached.expiresAtMs - 60_000L
        val isCompleteOffline = cached.companionAudioUrl.isNullOrBlank() &&
            streamCacheProvider?.hasCompleteCachedStream(vid, cached.url) == true
        if (isFresh || isCompleteOffline) {
            VideoCompanionAudioRegistry.register(cached.url, cached.companionAudioUrl, cached.resolvedVideoId ?: vid)
            return track.copy(videoStreamUrl = cached.url)
        }
        return null
    }

    fun peekCachedVideoQuality(track: Track): Pair<Int, String?>? {
        val vid = extractVideoId(track) ?: return null
        if (findOfflineLocalVideoUri(vid) != null) return null
        ensureVideoCacheLoaded()
        val cached = videoStreamCache[vid] ?: return null
        val label = cached.qualityLabel ?: DownloadFormatOption.videoQualityLabel(cached.heightPx).takeIf { cached.heightPx > 0 }
        return if (cached.heightPx > 0 || !label.isNullOrBlank()) {
            cached.heightPx to label
        } else {
            null
        }
    }

    /**
     * Returns true when a track is known to be an Art Track / static square video (either from a
     * resolved square stream, explicit playback detection, or metadata such as MUSIC_VIDEO_TYPE_ATV,
     * Topic channel, or square cover art thumbnail) with no real widescreen or offline video.
     */
    fun isArtTrackOnlyVideo(track: Track): Boolean {
        val vid = extractVideoId(track)
        if (vid == null) {
            return if (track.hasDirectVideoContainer) {
                authoritativeVideoAvailability[track.id] == false
            } else {
                false
            }
        }
        if (track.hasDirectVideoContainer || findOfflineLocalVideoUri(vid) != null) return false
        ensureVideoCacheLoaded()
        val cached = videoStreamCache[vid]
        if (cached != null && cached.widthPx > 0 && cached.heightPx > 0) {
            return com.example.data.remote.YouTubeVideoSearchHelper.isLikelySquareArtTrackVideo(
                cached.widthPx,
                cached.heightPx
            )
        }
        authoritativeVideoAvailability[vid]?.let { return !it }
        videoAvailabilityMap[vid]?.let { return !it }
        return false
    }

    suspend fun resolveVideoTrackForPlaybackResult(
        track: Track,
        forceRefresh: Boolean = false,
        preferredHeightPx: Int = 0
    ): Result<Track> = withContext(Dispatchers.IO) {
        if (track.hasDirectVideoContainer) {
            return@withContext Result.success(track)
        }
        val vid = extractVideoId(track)
        if (vid.isNullOrBlank()) {
            return@withContext if (track.hasDirectPlayableVideoUrl) {
                Result.success(track)
            } else {
                Result.failure(IllegalStateException("No video stream available for this track."))
            }
        }

        findOfflineLocalVideoUri(vid)?.let { localUri ->
            return@withContext Result.success(
                track.copy(videoStreamUrl = localUri)
            )
        }

        ensureVideoCacheLoaded()
        if (!forceRefresh) {
            val cached = videoStreamCache[vid]
            val matchesRequestedHeight = preferredHeightPx <= 0 || cached?.heightPx == preferredHeightPx
            if (cached != null && matchesRequestedHeight) {
                val isFresh = System.currentTimeMillis() < cached.expiresAtMs - 60_000L
                val isCompleteOffline = cached.companionAudioUrl.isNullOrBlank() &&
                    streamCacheProvider?.hasCompleteCachedStream(vid, cached.url) == true
                if (isFresh || isCompleteOffline) {
                    VideoCompanionAudioRegistry.register(cached.url, cached.companionAudioUrl, cached.resolvedVideoId ?: vid)
                    return@withContext Result.success(track.copy(videoStreamUrl = cached.url))
                }
            }
        }

        val excludedClients = if (forceRefresh) failedVideoClientsByVideoId[vid]?.toSet().orEmpty() else emptySet()
        val excludedUrls = if (forceRefresh) failedVideoUrlsByVideoId[vid]?.toSet().orEmpty() else emptySet()
        val resolvedResult = innerTubeClient.resolveVideoStream(
            videoId = vid,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls,
            preferredHeightPx = preferredHeightPx,
            trackTitle = track.title,
            trackArtist = track.artist,
            trackDurationMs = track.durationMs,
            allowAlternateVideoSearch = true
        )
        resolvedResult.fold(
            onSuccess = { stream ->
                val effectiveVid = stream.resolvedVideoId ?: vid
                videoStreamCache[vid] = stream
                if (stream.widthPx > 0 && stream.heightPx > 0) {
                    val isArtOnly = com.example.data.remote.YouTubeVideoSearchHelper
                        .isLikelySquareArtTrackVideo(stream.widthPx, stream.heightPx)
                    recordVideoAvailability(vid, !isArtOnly, authoritative = true)
                }
                VideoCompanionAudioRegistry.register(stream.url, stream.companionAudioUrl, effectiveVid)
                persistVideoCache()
                val altSuffix = if (effectiveVid != vid) " [alt=$effectiveVid]" else ""
                logger.log("YouTubeMusic", "Resolved video for $vid$altSuffix via ${stream.clientUsed} (${stream.qualityLabel ?: "${stream.heightPx}p"})")
                Result.success(track.copy(videoStreamUrl = stream.url))
            },
            onFailure = { err ->
                // Offline fallback: if SimpleCache holds the complete progressive video, still play it!
                val staleCached = videoStreamCache[vid]
                if (!forceRefresh && staleCached != null &&
                    staleCached.companionAudioUrl.isNullOrBlank() &&
                    streamCacheProvider?.hasCompleteCachedStream(vid, staleCached.url) == true
                ) {
                    return@fold Result.success(track.copy(videoStreamUrl = staleCached.url))
                }
                if (excludedClients.isNotEmpty() || excludedUrls.isNotEmpty()) {
                    failedVideoClientsByVideoId.remove(vid)
                    failedVideoUrlsByVideoId.remove(vid)
                }
                Result.failure(err)
            }
        )
    }

    fun markVideoStreamFailed(track: Track, failedUrl: String?) {
        val vid = extractVideoId(track) ?: return
        val cached = videoStreamCache.remove(vid)
        playableVideoQualitiesCache.remove(vid)
        val urlSet = failedVideoUrlsByVideoId.getOrPut(vid) { ConcurrentHashMap.newKeySet() }
        val urlToRecord = failedUrl?.takeIf { it.startsWith("http") }
            ?: track.videoStreamUrl?.takeIf { it.startsWith("http") && !InnerTubeClient.isWatchPageUrl(it) }
        if (!urlToRecord.isNullOrBlank()) {
            urlSet.add(urlToRecord)
            streamCacheProvider?.evictStreamKey(vid, urlToRecord)
        }
        val clientSet = failedVideoClientsByVideoId.getOrPut(vid) { ConcurrentHashMap.newKeySet() }
        cached?.clientUsed?.takeIf { it.isNotBlank() }?.let { clientSet.add(it) }
        urlToRecord?.let { InnerTubeClient.extractClientTagFromStreamUrl(it) }?.let { clientSet.add(it) }
        logger.log("YouTubeMusic", "Blacklisted failed video stream for $vid (clients=$clientSet)")
    }

    fun clearVideoStreamFailures(track: Track) {
        val vid = extractVideoId(track) ?: return
        failedVideoClientsByVideoId.remove(vid)
        failedVideoUrlsByVideoId.remove(vid)
    }

    private fun extractVideoId(track: Track): String? {
        return when {
            track.uri.startsWith("ytm://play/") -> track.uri.removePrefix("ytm://play/")
            track.id.startsWith("ytm_") -> track.id.removePrefix("ytm_")
            track.uri.contains("/streams/") -> track.uri.substringAfterLast("/streams/")
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() }
    }

    suspend fun likeOrSaveSong(item: HomeShelfItem): Track = withContext(Dispatchers.IO) {
        val existing = trackDao.getTrackById("ytm_${item.videoId ?: item.id}")
        val nextLiked = !(existing?.isLiked ?: false)
        val track = (existing ?: item.toTrack()).copy(
            isLiked = nextLiked,
            likeOrder = if (nextLiked) (System.currentTimeMillis() / 1000L).toInt() else 0
        )
        trackDao.upsertTrack(track)
        if (!item.videoId.isNullOrBlank()) {
            innerTubeClient.setLikeStatus(item.videoId, nextLiked)
        }
        track
    }

    suspend fun onGoogleCookiesCaptured(rawCookies: String) = withContext(Dispatchers.IO) {
        authCookieStore.saveCookies(rawCookies)
        streamCache.clear()
        videoStreamCache.clear()
        browseDetailCache.clear()
        moodPlaylistsMemoryCache.clear()
        downloadFormatsCache.clear()
        playableVideoQualitiesCache.clear()
        resolveAttemptedAtMs.clear()
        openingBufferedAtMs.clear()
        _readyStreamVideoIds.value = emptySet()
        failedClientsByVideoId.clear()
        failedUrlsByVideoId.clear()
        failedVideoClientsByVideoId.clear()
        failedVideoUrlsByVideoId.clear()
        VideoCompanionAudioRegistry.clear()
        runCatching { if (videoCacheFile.exists()) videoCacheFile.delete() }
        runCatching { if (browseCacheFile.exists()) browseCacheFile.delete() }
        runCatching { if (moodPlaylistsCacheFile.exists()) moodPlaylistsCacheFile.delete() }
        invalidateHomeCache()
        val label = innerTubeClient.fetchAccountLabelIfSignedIn()
        if (!label.isNullOrBlank()) {
            authCookieStore.updateAccountLabel(label)
        }
        logger.log("YouTubeMusic", "Google session connected (${label ?: "Account"})")
    }

    suspend fun signOutGoogle() = withContext(Dispatchers.IO) {
        authCookieStore.clearSession()
        streamCache.clear()
        videoStreamCache.clear()
        browseDetailCache.clear()
        moodPlaylistsMemoryCache.clear()
        downloadFormatsCache.clear()
        playableVideoQualitiesCache.clear()
        resolveAttemptedAtMs.clear()
        openingBufferedAtMs.clear()
        _readyStreamVideoIds.value = emptySet()
        failedClientsByVideoId.clear()
        failedUrlsByVideoId.clear()
        failedVideoClientsByVideoId.clear()
        failedVideoUrlsByVideoId.clear()
        VideoCompanionAudioRegistry.clear()
        runCatching { if (videoCacheFile.exists()) videoCacheFile.delete() }
        runCatching { if (browseCacheFile.exists()) browseCacheFile.delete() }
        runCatching { if (moodPlaylistsCacheFile.exists()) moodPlaylistsCacheFile.delete() }
        invalidateHomeCache()
        logger.log("YouTubeMusic", "Signed out of Google session")
    }

    fun invalidateHomeCache() {
        memoryFeedCache = null
        runCatching { if (cacheFile.exists()) cacheFile.delete() }
    }

    private suspend fun applyTasteReorderingIfGuest(feed: HomeFeedData): HomeFeedData {
        if (feed.isSignedInFeed || feed.shelves.size <= 2) return feed
        val memory: TasteMemory = tasteMemoryDao.getMemory("Primary Listener") ?: return feed
        val preferredArtists = memory.preferredArtistsCsv.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
        if (preferredArtists.isEmpty()) return feed

        // Boost shelves that contain matching artists from durable local taste memory while preserving hero first
        val first = feed.shelves.first()
        val rest = feed.shelves.drop(1).sortedByDescending { shelf ->
            shelf.items.count { item ->
                val artistText = item.primaryArtistName.lowercase()
                preferredArtists.any { artistText.contains(it) }
            }
        }
        return feed.copy(shelves = listOf(first) + rest)
    }

    private fun loadCachedFeed(): HomeFeedData? {
        memoryFeedCache?.let { return it }
        if (!cacheFile.exists()) return null
        return runCatching {
            json.decodeFromString<HomeFeedData>(cacheFile.readText()).also { memoryFeedCache = it }
        }.getOrNull()
    }

    private fun saveCachedFeed(feed: HomeFeedData) {
        memoryFeedCache = feed
        runCatching {
            cacheFile.writeText(json.encodeToString(feed))
        }
    }

    @kotlinx.serialization.Serializable
    private data class CachedBrowseEntry(
        val fetchedAtMs: Long,
        val detail: BrowseCollectionDetail
    )

    @kotlinx.serialization.Serializable
    private data class CachedMoodPlaylistsEntry(
        val fetchedAtMs: Long,
        val items: List<HomeShelfItem>
    )

    @kotlinx.serialization.Serializable
    private data class CachedVideoStreamEntry(
        val url: String,
        val codecLabel: String,
        val bitrateKbps: Int,
        val expiresAtMs: Long,
        val clientUsed: String,
        val mimeType: String? = null,
        val companionAudioUrl: String? = null,
        val heightPx: Int = 0,
        val widthPx: Int = 0,
        val qualityLabel: String? = null,
        val resolvedVideoId: String? = null
    )

    companion object {
        const val FEED_CACHE_TTL_MS = 10 * 60_000L // 10 minutes
        private const val BROWSE_CACHE_TTL_MS = 20 * 60_000L // 20 minutes fresh
        private const val BROWSE_CACHE_DISK_TTL_MS = 6 * 60 * 60_000L // 6 hours stale-while-revalidate
        private const val MOOD_CACHE_TTL_MS = 6 * 60 * 60_000L // 6 hours
        private const val MAX_BROWSE_CACHE_ENTRIES = 100
        private const val DOWNLOAD_FORMATS_TTL_MS = 5 * 60_000L
        private const val OFFLINE_VIDEO_DIR = "offline_videos"
        private const val MAX_VISIBLE_PREWARM_BATCH = 24
        private const val MAX_OPENING_PREBUFFER_BATCH = 6
        private const val PREWARM_RETRY_COOLDOWN_MS = 3 * 60_000L

        private val TITLE_NOISE_REGEX = Regex(
            """\((?:official\s*(?:music\s*)?(?:video|audio|lyric(?:s)?|visualizer|mv|m/v)|lyric(?:s)?(?:\s*video)?|audio|hd|4k|hq|remastered(?:\s*\d{4})?|explicit|clean|live)[^)]*\)|\[(?:official\s*(?:music\s*)?(?:video|audio|lyric(?:s)?|visualizer|mv|m/v)|lyric(?:s)?(?:\s*video)?|audio|hd|4k|hq|remastered(?:\s*\d{4})?|explicit|clean|live)[^]]*]""",
            RegexOption.IGNORE_CASE
        )
        private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
        private val MULTISPACE_REGEX = Regex("""\s+""")
        private val STOPWORDS = setOf("the", "a", "an", "of", "and", "in", "on", "to", "for", "feat", "ft", "by", "official", "video", "audio", "lyrics", "lyric", "mv", "music", "version")

        private fun normalizeTrackMatchText(raw: String): String {
            return raw
                .lowercase(Locale.US)
                .replace(TITLE_NOISE_REGEX, " ")
                .replace(NON_ALNUM_REGEX, " ")
                .replace(MULTISPACE_REGEX, " ")
                .trim()
        }

        private fun tokenizeForMatch(normalized: String): Set<String> {
            return normalized
                .split(' ')
                .map { it.trim() }
                .filter { it.isNotBlank() && it !in STOPWORDS }
                .toSet()
                .ifEmpty { normalized.split(' ').filter { it.isNotBlank() }.toSet() }
        }

        private fun tokenOverlapRatio(target: Set<String>, candidate: Set<String>): Double {
            if (target.isEmpty() || candidate.isEmpty()) return 0.0
            val matches = target.count { it in candidate }
            return matches.toDouble() / target.size.toDouble()
        }
    }
}
