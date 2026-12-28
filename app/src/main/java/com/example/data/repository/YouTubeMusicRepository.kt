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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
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
    private val offlineVideoUriFile = File(context.filesDir, "offline_video_uris.json")
    private val streamCache = ConcurrentHashMap<String, ResolvedAudioStream>()
    private val videoStreamCache = ConcurrentHashMap<String, ResolvedAudioStream>()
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
    private var offlineVideoUrisLoaded = false
    private val prewarmScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveSemaphore = Semaphore(3)
    private val prewarmSemaphore = Semaphore(1)
    private val resolveAttemptedAtMs = ConcurrentHashMap<String, Long>()
    private val openingBufferedAtMs = ConcurrentHashMap<String, Long>()
    private val inFlightPrewarmIds = ConcurrentHashMap.newKeySet<String>()
    private val playbackBusy = MutableStateFlow(false)

    private val _readyStreamVideoIds = MutableStateFlow<Set<String>>(emptySet())
    val readyStreamVideoIds: StateFlow<Set<String>> = _readyStreamVideoIds.asStateFlow()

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
                return@withContext Result.success(HomeFeedResult(feed = cached, fromCache = true))
            }
        }

        val remote = innerTubeClient.fetchHomeFeed(continuationToken = null)
        remote.fold(
            onSuccess = { fresh ->
                if (fresh.shelves.isNotEmpty()) {
                    val personalized = applyTasteReorderingIfGuest(fresh)
                    saveCachedFeed(personalized)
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

    suspend fun getBrowseDetail(
        browseId: String,
        params: String? = null,
        continuationToken: String? = null
    ): Result<BrowseCollectionDetail> = innerTubeClient.fetchBrowseDetail(browseId, params, continuationToken)

    suspend fun searchSongs(query: String): List<Track> = withContext(Dispatchers.IO) {
        innerTubeClient.searchSongs(query).getOrDefault(emptyList()).map { it.toTrack() }
    }

    suspend fun searchSongsResult(query: String): Result<List<Track>> = withContext(Dispatchers.IO) {
        innerTubeClient.searchSongs(query).map { list -> list.map { it.toTrack() } }
    }

    suspend fun searchVideos(query: String): List<Track> = withContext(Dispatchers.IO) {
        innerTubeClient.searchVideos(query).getOrDefault(emptyList()).map { it.toTrack() }
    }

    suspend fun searchVideosResult(query: String): Result<List<Track>> = withContext(Dispatchers.IO) {
        innerTubeClient.searchVideos(query).map { list -> list.map { it.toTrack() } }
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
        val ext = when (resolved.codec) {
            com.example.data.model.AudioCodec.M4A -> "m4a"
            com.example.data.model.AudioCodec.WEBM -> "webm"
            com.example.data.model.AudioCodec.OPUS -> "opus"
            com.example.data.model.AudioCodec.FLAC -> "flac"
            com.example.data.model.AudioCodec.MP3 -> "mp3"
            else -> track.fileName.substringAfterLast('.', "opus").ifBlank { "opus" }
        }
        val baseName = track.fileName.substringBeforeLast('.', track.title.take(40)).ifBlank { track.title.take(40) }
        val resolvedSampleRate = when {
            resolved.codec == com.example.data.model.AudioCodec.M4A && track.sampleRateHz == 48000 -> 44100
            else -> track.sampleRateHz
        }
        return track.copy(
            uri = resolved.url,
            codec = resolved.codec,
            bitrateKbps = resolved.bitrateKbps.takeIf { it > 0 } ?: track.bitrateKbps,
            sampleRateHz = resolvedSampleRate,
            fileName = "$baseName.$ext"
        )
    }

    fun peekCachedTrack(track: Track): Track? {
        val vid = extractVideoId(track) ?: return if (isTrackPlayableDirectly(track)) track else null
        val cached = streamCache[vid]
        if (cached != null && System.currentTimeMillis() < cached.expiresAtMs - 60_000L) {
            return applyResolvedAudioToTrack(track, cached)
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
        if (!forceRefresh) {
            peekCachedTrack(track)?.let { hit -> return Result.success(hit) }
        }
        val needsResolution = forceRefresh ||
            track.uri.startsWith("ytm://") ||
            track.uri.contains("/streams/")
        if (!needsResolution) return Result.success(track)

        val videoId = extractVideoId(track)
        if (videoId.isNullOrBlank()) return Result.success(track)

        return resolveAudioStream(
            videoId = videoId,
            forceRefresh = forceRefresh,
            trackTitle = track.title,
            trackArtist = track.artist,
            trackDurationMs = track.durationMs
        ).map { resolved ->
            applyResolvedAudioToTrack(track, resolved)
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
            }
        }
    }

    fun registerOfflineVideoUri(track: Track, savedUri: String) {
        val vid = extractVideoId(track) ?: return
        if (savedUri.isBlank()) return
        ensureOfflineVideoUrisLoaded()
        offlineVideoUris[vid] = savedUri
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
     * Returns true when a track's resolved video stream (after already searching for a real
     * widescreen official music video alternate) is still a 1:1 square static Art Track.
     */
    fun isArtTrackOnlyVideo(track: Track): Boolean {
        val vid = extractVideoId(track) ?: return false
        ensureVideoCacheLoaded()
        val cached = videoStreamCache[vid] ?: return false
        return com.example.data.remote.YouTubeVideoSearchHelper.isLikelySquareArtTrackVideo(
            cached.widthPx,
            cached.heightPx
        )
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
        private const val DOWNLOAD_FORMATS_TTL_MS = 5 * 60_000L
        private const val OFFLINE_VIDEO_DIR = "offline_videos"
        private const val MAX_VISIBLE_PREWARM_BATCH = 24
        private const val MAX_OPENING_PREBUFFER_BATCH = 6
        private const val PREWARM_RETRY_COOLDOWN_MS = 3 * 60_000L
    }
}
