package com.example.data.remote

import com.example.data.local.MusicSourceConfigStore
import com.example.data.model.AudioCodec
import com.example.data.model.HomeFeedData
import com.example.data.model.HomeShelf
import com.example.data.model.MusicSourcesState
import com.example.data.model.OpenMusicFeedResult
import com.example.data.model.OpenMusicProvider
import com.example.data.model.ResolvedAudioStream
import com.example.data.model.ServerUrlValidator
import com.example.data.model.SourceTestResult
import com.example.data.model.Track
import com.example.data.model.toHomeShelfItem
import com.example.playback.DiagnosticLogger
import com.example.playback.StreamCacheProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class OpenMusicSearchResult(
    val tracks: List<Track>,
    val countsByProvider: Map<OpenMusicProvider, Int> = emptyMap(),
    val partialError: String? = null
)

private data class CachedStreamEntry(
    val resolved: ResolvedAudioStream,
    val canonicalUri: String,
    val cachedAtMs: Long
)

/**
 * Unified repository combining legitimate open-licensed catalogs (Internet Archive, Jamendo)
 * and user-owned personal servers (Navidrome/OpenSubsonic, Jellyfin) with zero-latency
 * stream lookup, opening-segment prebuffering, failover, and download resolution.
 */
class OpenMusicRepository(
    private val configStore: MusicSourceConfigStore,
    sharedHttpClient: OkHttpClient,
    private val logger: DiagnosticLogger,
    private val streamCacheProvider: StreamCacheProvider,
    private val cacheDir: File?
) {
    private val archiveClient = InternetArchiveClient(sharedHttpClient)
    private val jamendoClient = JamendoClient(sharedHttpClient) { configStore.getJamendoClientId() }
    private val subsonicClient = SubsonicClient(sharedHttpClient) { configStore.getSubsonicCredentials() }
    private val jellyfinClient = JellyfinClient(
        sharedHttpClient = sharedHttpClient,
        credentialsProvider = { configStore.getJellyfinCredentials() },
        deviceIdProvider = { configStore.getOrCreateJellyfinDeviceId() }
    )

    private val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val resolveSemaphore = Semaphore(3)
    private val prewarmSemaphore = Semaphore(2)
    private val streamCache = ConcurrentHashMap<String, CachedStreamEntry>()
    private val canonicalUriById = ConcurrentHashMap<String, String>()
    private val failedUrlsByTrackId = ConcurrentHashMap<String, MutableSet<String>>()
    private val inFlightResolves = ConcurrentHashMap<String, kotlinx.coroutines.Deferred<Result<ResolvedAudioStream>>>()
    private val mixRotationCounter = AtomicInteger(0)

    @Volatile
    private var playbackBusy = false

    @Volatile
    private var prewarmBatchJob: Job? = null

    @Volatile
    private var nextTrackPrebufferJob: Job? = null

    val sourcesState: StateFlow<MusicSourcesState> = configStore.state

    private val _readyTrackIds = MutableStateFlow<Set<String>>(emptySet())
    val readyTrackIds: StateFlow<Set<String>> = _readyTrackIds.asStateFlow()

    var onStreamResolved: ((cacheId: String, url: String, codec: AudioCodec, bitrateKbps: Int) -> Unit)? = null
    var activePlayingCacheIdProvider: (() -> String?)? = null

    fun setPlaybackBusy(busy: Boolean) {
        playbackBusy = busy
        streamCacheProvider.setPlaybackBusy(busy)
        if (busy) {
            prewarmBatchJob?.cancel()
            prewarmBatchJob = null
        }
    }

    fun cancelPrewarm(cacheId: String?) {
        streamCacheProvider.cancelPrewarm(cacheId)
    }

    fun warmupForInstantPlayback() {
        OpenMusicFeedHelper.cleanupLegacyCache(cacheDir)
        val hosts = LinkedHashSet<String>()
        val state = configStore.state.value
        if (state.internetArchiveEnabled) hosts.add(InternetArchiveClient.HOST)
        if (state.jamendoConfigured && state.jamendoEnabled) hosts.add(JamendoClient.HOST)
        extractHost(state.subsonicServerUrl)?.let { if (state.subsonicEnabled) hosts.add(it) }
        extractHost(state.jellyfinServerUrl)?.let { if (state.jellyfinEnabled) hosts.add(it) }
        for (host in hosts) {
            repoScope.launch {
                runCatching { InetAddress.getAllByName(host) }
            }
        }
    }

    fun canonicalUriFor(track: Track): String {
        val candidate = track.canonicalStableUri
        if (candidate.startsWith("ia://track/")) {
            canonicalUriById[track.id] = candidate
            return candidate
        }
        return canonicalUriById[track.id] ?: candidate
    }

    suspend fun searchTracks(query: String, limit: Int = 24): Result<OpenMusicSearchResult> =
        withContext(Dispatchers.IO) {
            val clean = query.trim()
            if (clean.isEmpty()) return@withContext Result.success(OpenMusicSearchResult(emptyList()))
            val active = configStore.state.value.activeProviders
            if (active.isEmpty()) {
                return@withContext Result.failure(IOException("No open or personal music sources enabled. Tap Sources to connect one."))
            }
            val perProviderLimit = (limit / active.size.coerceAtLeast(1) + 6).coerceIn(10, 20)
            val outcomes = coroutineScope {
                active.map { provider ->
                    async {
                        provider to runCatching {
                            when (provider) {
                                OpenMusicProvider.INTERNET_ARCHIVE -> {
                                    val bundles = archiveClient.searchTracks(clean, perProviderLimit).getOrThrow()
                                    bundles.forEach { rememberBundle(it.track, it.resolved) }
                                    bundles.map { it.track }
                                }
                                OpenMusicProvider.JAMENDO -> {
                                    val bundles = jamendoClient.searchTracks(clean, perProviderLimit).getOrThrow()
                                    bundles.forEach { rememberBundle(it.track, it.resolved) }
                                    bundles.map { it.track }
                                }
                                OpenMusicProvider.SUBSONIC -> {
                                    val tracks = subsonicClient.searchTracks(clean, perProviderLimit).getOrThrow()
                                    tracks.forEach { rememberBundle(it, null) }
                                    tracks
                                }
                                OpenMusicProvider.JELLYFIN -> {
                                    val tracks = jellyfinClient.searchTracks(clean, perProviderLimit).getOrThrow()
                                    tracks.forEach { rememberBundle(it, null) }
                                    tracks
                                }
                            }
                        }
                    }
                }.awaitAll()
            }

            val lists = mutableListOf<List<Track>>()
            val counts = LinkedHashMap<OpenMusicProvider, Int>()
            val failures = mutableListOf<String>()
            var anySuccess = false
            for ((provider, res) in outcomes) {
                res.onSuccess { list ->
                    anySuccess = true
                    if (list.isNotEmpty()) {
                        lists.add(list)
                        counts[provider] = list.size
                    }
                }.onFailure { err ->
                    failures.add("${provider.shortName}: ${err.message?.take(60) ?: "unavailable"}")
                    logger.log("OpenMusic", "Search ${provider.id} failed: ${err.message?.take(120)}")
                }
            }
            if (!anySuccess) {
                return@withContext Result.failure(IOException(failures.firstOrNull() ?: "Could not search music sources."))
            }
            val merged = OpenMusicFeedHelper.diversifyTracks(lists, maxPerArtist = 2, limit = limit)
            val partial = failures.takeIf { it.isNotEmpty() }?.joinToString(" • ")
            Result.success(OpenMusicSearchResult(merged, counts, partial))
        }

    suspend fun getHomeShelves(
        seedTracks: List<Track>,
        forceRefresh: Boolean = false
    ): Result<OpenMusicFeedResult> = withContext(Dispatchers.IO) {
        val active = configStore.state.value.activeProviders
        if (active.isEmpty()) {
            return@withContext Result.success(
                OpenMusicFeedResult(
                    feed = HomeFeedData(shelves = emptyList(), fetchedAtMs = System.currentTimeMillis()),
                    fromCache = false
                )
            )
        }

        val now = System.currentTimeMillis()
        val cached = OpenMusicFeedHelper.readCachedFeed(cacheDir)
        val cacheFresh = cached != null &&
            cached.shelves.isNotEmpty() &&
            (now - cached.fetchedAtMs) < OpenMusicFeedHelper.HOME_CACHE_TTL_MS &&
            cachedMatchesActiveProviders(cached, active)
        if (!forceRefresh && cacheFresh) {
            seedCanonicalUrisFromFeed(cached!!)
            return@withContext Result.success(OpenMusicFeedResult(cached, fromCache = true))
        }

        val (mixTopics, mixSubtitle) = OpenMusicFeedHelper.buildMixTopics(
            seedTracks = seedTracks,
            rotationSeed = ((now / (15L * 60L * 1000L)).toInt()) + mixRotationCounter.get()
        )
        val perProvider = (16 / active.size.coerceAtLeast(1) + 4).coerceIn(8, 16)

        val mixLists = mutableListOf<List<Track>>()
        val trendLists = mutableListOf<List<Track>>()
        val errors = mutableListOf<String>()

        coroutineScope {
            val mixJobs = active.map { provider ->
                async {
                    provider to runCatching { fetchMixForProvider(provider, mixTopics, perProvider) }
                }
            }
            val trendJobs = active.map { provider ->
                async {
                    provider to runCatching { fetchTrendingForProvider(provider, perProvider) }
                }
            }
            for ((provider, res) in mixJobs.awaitAll()) {
                res.onSuccess { if (it.isNotEmpty()) mixLists.add(it) }
                    .onFailure {
                        errors.add("${provider.shortName} mix failed")
                        logger.log("OpenMusic", "Mix ${provider.id} failed: ${it.message?.take(120)}")
                    }
            }
            for ((provider, res) in trendJobs.awaitAll()) {
                res.onSuccess { if (it.isNotEmpty()) trendLists.add(it) }
                    .onFailure {
                        errors.add("${provider.shortName} trending failed")
                        logger.log("OpenMusic", "Trending ${provider.id} failed: ${it.message?.take(120)}")
                    }
            }
        }

        val mixTracks = OpenMusicFeedHelper.diversifyTracks(mixLists, maxPerArtist = 2, limit = 18)
        val trendTracks = OpenMusicFeedHelper.diversifyTracks(
            trendLists,
            excludeIds = mixTracks.take(4).map { it.id }.toSet(),
            maxPerArtist = 2,
            limit = 18
        )

        val shelves = buildList {
            if (mixTracks.isNotEmpty()) {
                add(
                    HomeShelf(
                        id = OpenMusicFeedHelper.SONG_MIX_SHELF_ID,
                        title = "Song Mix",
                        subtitle = mixSubtitle,
                        isHeroStyle = true,
                        items = mixTracks.map { it.toHomeShelfItem() }
                    )
                )
            }
            if (trendTracks.isNotEmpty()) {
                val activeLabel = active.joinToString(" • ") { it.shortName.uppercase() }
                add(
                    HomeShelf(
                        id = OpenMusicFeedHelper.NEW_TRENDING_SHELF_ID,
                        title = "New & Trending",
                        subtitle = activeLabel,
                        isHeroStyle = false,
                        items = trendTracks.map { it.toHomeShelfItem() }
                    )
                )
            }
        }

        if (shelves.isEmpty()) {
            if (cached != null && cached.shelves.isNotEmpty()) {
                seedCanonicalUrisFromFeed(cached)
                return@withContext Result.success(
                    OpenMusicFeedResult(
                        feed = cached,
                        fromCache = true,
                        staleWarning = "Showing saved picks — couldn't refresh right now."
                    )
                )
            }
            return@withContext Result.failure(IOException(errors.firstOrNull() ?: "No tracks returned from active sources."))
        }

        val feed = HomeFeedData(shelves = shelves, fetchedAtMs = System.currentTimeMillis())
        OpenMusicFeedHelper.writeCachedFeed(cacheDir, feed)
        val warning = errors.takeIf { it.isNotEmpty() && errors.size < active.size * 2 }
            ?.distinct()?.take(2)?.joinToString(" • ")
        Result.success(OpenMusicFeedResult(feed, fromCache = false, staleWarning = warning))
    }

    suspend fun refreshSongMix(
        seedTracks: List<Track>,
        excludeIds: Set<String> = emptySet()
    ): Result<HomeShelf> = withContext(Dispatchers.IO) {
        val active = configStore.state.value.activeProviders
        if (active.isEmpty()) {
            return@withContext Result.failure(IOException("Enable a music source first."))
        }
        val step = mixRotationCounter.incrementAndGet()
        val (topics, subtitle) = OpenMusicFeedHelper.buildMixTopics(seedTracks, rotationSeed = step * 3)
        val rotatedTopics = if (topics.size > 1) topics.drop(1) + topics.first() else topics
        val perProvider = (16 / active.size.coerceAtLeast(1) + 4).coerceIn(8, 16)
        val lists = coroutineScope {
            active.map { provider ->
                async {
                    runCatching { fetchMixForProvider(provider, rotatedTopics, perProvider) }.getOrDefault(emptyList())
                }
            }.awaitAll().filter { it.isNotEmpty() }
        }
        val tracks = OpenMusicFeedHelper.diversifyTracks(lists, excludeIds = excludeIds, maxPerArtist = 2, limit = 18)
            .ifEmpty { OpenMusicFeedHelper.diversifyTracks(lists, maxPerArtist = 2, limit = 18) }
        if (tracks.isEmpty()) {
            return@withContext Result.failure(IOException("Could not refresh Song Mix right now."))
        }
        Result.success(
            HomeShelf(
                id = OpenMusicFeedHelper.SONG_MIX_SHELF_ID,
                title = "Song Mix",
                subtitle = subtitle,
                isHeroStyle = true,
                items = tracks.map { it.toHomeShelfItem() }
            )
        )
    }

    /**
     * Zero-latency lookup for instant tap-to-play.
     */
    private fun offlineCachedTrackFallback(track: Track, cacheId: String): Track? {
        val entry = streamCacheProvider.findPlayableCachedStream(cacheId) ?: return null
        val codec = com.example.data.model.AudioCodec.fromExtensionOrMime(entry.codecName)
            .takeIf { it != com.example.data.model.AudioCodec.UNKNOWN } ?: track.codec
        return track.copy(
            uri = entry.streamUrl,
            codec = codec,
            bitrateKbps = entry.bitrateKbps.takeIf { it > 0 } ?: track.bitrateKbps,
            sampleRateHz = entry.sampleRateHz.takeIf { it > 0 } ?: track.sampleRateHz
        )
    }

    fun cacheTrackForOffline(track: Track, isPinnedLiked: Boolean = false) {
        val cacheId = track.openMusicCacheId ?: return
        val url = when {
            track.uri.startsWith("http://") || track.uri.startsWith("https://") -> track.uri
            else -> streamCache[cacheId]?.resolved?.streamUrl
        } ?: return
        streamCacheProvider.cacheFullTrackForOffline(
            videoId = cacheId,
            streamUrl = url,
            codecName = track.codec.name,
            bitrateKbps = track.bitrateKbps,
            sampleRateHz = track.sampleRateHz,
            isPinnedLiked = isPinnedLiked
        )
    }

    fun updateOfflineLikedPin(track: Track, isLiked: Boolean) {
        val cacheId = track.openMusicCacheId ?: return
        streamCacheProvider.setLikedPinned(cacheId, isLiked)
        if (isLiked) {
            cacheTrackForOffline(track, isPinnedLiked = true)
        }
    }

    fun peekCachedTrack(track: Track): Track? {
        val provider = track.openMusicProvider ?: return null
        val cacheId = track.openMusicCacheId ?: return null
        val normalized = normalizeIncomingTrack(track)
        val failed = failedUrlsByTrackId[cacheId].orEmpty()

        val entry = streamCache[cacheId]
        val now = System.currentTimeMillis()
        if (entry != null && now - entry.cachedAtMs < STREAM_CACHE_TTL_MS) {
            val pick = pickPlayableUrl(entry.resolved, failed)
            if (pick != null) return applyResolved(normalized, entry.resolved, pick)
        }

        if (streamCacheProvider.isDeviceOffline()) {
            offlineCachedTrackFallback(normalized, cacheId)?.let { return it }
        }

        // Subsonic & Jellyfin stream URLs are deterministic and computed locally with 0 network latency.
        if (provider == OpenMusicProvider.SUBSONIC || provider == OpenMusicProvider.JELLYFIN) {
            val resolved = when (provider) {
                OpenMusicProvider.SUBSONIC -> subsonicClient.resolveStream(normalized, transcodeFallback = false).getOrNull()
                OpenMusicProvider.JELLYFIN -> jellyfinClient.resolveStream(normalized, transcodeFallback = false).getOrNull()
                else -> null
            } ?: return null
            rememberBundle(normalized, resolved)
            val pick = pickPlayableUrl(resolved, failed) ?: return null
            return applyResolved(normalized, resolved, pick)
        }

        if (provider == OpenMusicProvider.JAMENDO) {
            val jamHit = jamendoClient.peekCached(normalized) ?: return null
            rememberBundle(normalized, jamHit)
            val pick = pickPlayableUrl(jamHit, failed) ?: return null
            return applyResolved(normalized, jamHit, pick)
        }
        return null
    }

    fun isTrackPrewarmed(track: Track): Boolean {
        val cacheId = track.openMusicCacheId ?: return false
        val entry = streamCache[cacheId] ?: return false
        if (System.currentTimeMillis() - entry.cachedAtMs >= STREAM_CACHE_TTL_MS) return false
        return streamCacheProvider.isOpeningBuffered(cacheId, entry.resolved.streamUrl)
    }

    fun markStreamFailed(track: Track) {
        val cacheId = track.openMusicCacheId ?: return
        if (track.uri.startsWith("http://") || track.uri.startsWith("https://")) {
            failedUrlsByTrackId.getOrPut(cacheId) { ConcurrentHashMap.newKeySet() }.add(track.uri)
            streamCacheProvider.evictStreamKey(cacheId, track.uri)
            logger.log("OpenMusic", "Marked stream failed for $cacheId (${ServerUrlValidator.redactForLog(track.uri)})")
        }
        val entry = streamCache[cacheId]
        if (entry != null) {
            val failed = failedUrlsByTrackId[cacheId].orEmpty()
            if (pickPlayableUrl(entry.resolved, failed) == null) {
                streamCache.remove(cacheId)
                removeReadyTrackId(cacheId)
            }
        }
    }

    fun clearStreamFailures(track: Track) {
        val cacheId = track.openMusicCacheId ?: return
        failedUrlsByTrackId.remove(cacheId)
    }

    suspend fun resolveTrackForPlaybackResult(
        track: Track,
        forceRefresh: Boolean = false
    ): Result<Track> = withContext(Dispatchers.IO) {
        val provider = track.openMusicProvider
            ?: return@withContext Result.failure(IOException("Unsupported track source."))
        val cacheId = track.openMusicCacheId
            ?: return@withContext Result.failure(IOException("Missing track identifier."))
        val normalized = normalizeIncomingTrack(track)
        val failed = failedUrlsByTrackId[cacheId].orEmpty()

        if (!forceRefresh && streamCacheProvider.isDeviceOffline()) {
            offlineCachedTrackFallback(normalized, cacheId)?.let { cachedHit ->
                return@withContext Result.success(cachedHit)
            }
        }

        val resolved = resolveStreamDeduped(normalized, provider, cacheId, forceRefresh).getOrElse { err ->
            offlineCachedTrackFallback(normalized, cacheId)?.let { cachedHit ->
                logger.log("OpenMusic", "Serving offline cached stream for $cacheId")
                return@withContext Result.success(cachedHit)
            }
            return@withContext Result.failure(err)
        }
        val candidates = (listOf(resolved.streamUrl) + resolved.fallbackStreamUrls)
            .distinct()
            .filter { ServerUrlValidator.isSafeHttpUrl(it) && it !in failed }
            .ifEmpty {
                (listOf(resolved.streamUrl) + resolved.fallbackStreamUrls)
                    .distinct()
                    .filter { ServerUrlValidator.isSafeHttpUrl(it) }
            }
        if (candidates.isEmpty()) {
            return@withContext Result.failure(IOException("No playable stream URL available from ${provider.displayName}."))
        }

        // For already-prewarmed tracks on first try, return immediately without an extra probe round-trip.
        val primary = candidates.first()
        if (!forceRefresh && (streamCacheProvider.isOpeningBuffered(cacheId, primary) ||
                provider == OpenMusicProvider.SUBSONIC || provider == OpenMusicProvider.JELLYFIN)
        ) {
            val updated = applyResolved(normalized, resolved, primary)
            onStreamResolved?.invoke(cacheId, primary, updated.codec, updated.bitrateKbps)
            return@withContext Result.success(updated)
        }

        // For Internet Archive & Jamendo, verify and seed opening 64 KB so ExoPlayer starts cleanly & fails over across mirrors.
        var lastCandidate = primary
        for (candidate in candidates.take(4)) {
            lastCandidate = candidate
            val ok = streamCacheProvider.verifyAndSeedOpening(cacheId, candidate)
            if (ok) {
                addReadyTrackId(cacheId)
                val updated = applyResolved(normalized, resolved, candidate)
                onStreamResolved?.invoke(cacheId, candidate, updated.codec, updated.bitrateKbps)
                logger.log("OpenMusic", "Verified ${provider.id} stream $cacheId -> ${ServerUrlValidator.redactForLog(candidate)}")
                return@withContext Result.success(updated)
            } else {
                failedUrlsByTrackId.getOrPut(cacheId) { ConcurrentHashMap.newKeySet() }.add(candidate)
                logger.log("OpenMusic", "Mirror probe failed ${provider.id} $cacheId -> ${ServerUrlValidator.redactForLog(candidate)}")
            }
        }

        // For Subsonic/Jellyfin on forceRefresh, hand over the candidate URL directly (ExoPlayer reports exact HTTP error if any).
        if (provider == OpenMusicProvider.SUBSONIC || provider == OpenMusicProvider.JELLYFIN) {
            val updated = applyResolved(normalized, resolved, lastCandidate)
            onStreamResolved?.invoke(cacheId, lastCandidate, updated.codec, updated.bitrateKbps)
            return@withContext Result.success(updated)
        }

        offlineCachedTrackFallback(normalized, cacheId)?.let { cachedHit ->
            return@withContext Result.success(cachedHit)
        }
        Result.failure(IOException("Could not open audio from ${provider.displayName}. Please try again."))
    }

    suspend fun resolveTrackForDownloadResult(
        track: Track,
        forceRefresh: Boolean = false
    ): Result<Track> = withContext(Dispatchers.IO) {
        val provider = track.openMusicProvider
            ?: return@withContext Result.failure(IOException("Unsupported track source."))
        val cacheId = track.openMusicCacheId
            ?: return@withContext Result.failure(IOException("Missing track identifier."))
        val normalized = normalizeIncomingTrack(track)

        val resolved = resolveStreamDeduped(normalized, provider, cacheId, forceRefresh = forceRefresh).getOrElse {
            return@withContext Result.failure(it)
        }
        if (!resolved.downloadAllowed || resolved.downloadUrl.isNullOrBlank()) {
            val reason = resolved.downloadBlockedReason
                ?: "Downloads are disabled for '${track.title}' by ${provider.displayName}."
            return@withContext Result.failure(IOException(reason))
        }
        if (!ServerUrlValidator.isSafeHttpUrl(resolved.downloadUrl)) {
            return@withContext Result.failure(IOException("Invalid download URL from ${provider.displayName}."))
        }
        val dlCodec = resolved.fileName?.let { AudioCodec.fromExtensionOrMime(it) }
            ?.takeIf { it != AudioCodec.UNKNOWN }
            ?: resolved.codec
        val ext = OpenMusicHttpUtil.extensionForCodec(dlCodec)
        val fileName = resolved.fileName?.takeIf { it.isNotBlank() }
            ?: "${normalized.title.take(40).ifBlank { cacheId }}.$ext"
        logger.log("OpenMusic", "Resolved download ${provider.id} $cacheId -> ${ServerUrlValidator.redactForLog(resolved.downloadUrl)}")
        Result.success(
            normalized.copy(
                uri = resolved.downloadUrl,
                codec = dlCodec,
                sampleRateHz = resolved.sampleRateHz.takeIf { it > 0 } ?: normalized.sampleRateHz,
                bitDepth = resolved.bitDepth.takeIf { it > 0 } ?: normalized.bitDepth,
                bitrateKbps = if (dlCodec.isLossless) maxOf(resolved.bitrateKbps, 900) else resolved.bitrateKbps.takeIf { it > 0 } ?: normalized.bitrateKbps,
                durationMs = resolved.durationMs.takeIf { it > 0L } ?: normalized.durationMs,
                fileName = fileName
            )
        )
    }

    fun prewarmVisibleTracks(tracks: List<Track>, activeCacheId: String? = null) {
        if (playbackBusy) return
        val targets = tracks.asSequence()
            .filter { it.isOpenMusicTrack }
            .filter { it.openMusicCacheId != activeCacheId }
            .distinctBy { it.id }
            .take(6)
            .toList()
        if (targets.isEmpty()) return

        prewarmBatchJob?.cancel()
        prewarmBatchJob = repoScope.launch {
            for (track in targets) {
                if (playbackBusy) break
                val cacheId = track.openMusicCacheId ?: continue
                if (activePlayingCacheIdProvider?.invoke() == cacheId) continue
                launch {
                    try {
                        val resolved = resolveSemaphore.withPermit {
                            if (playbackBusy) return@withPermit null
                            val provider = track.openMusicProvider ?: return@withPermit null
                            resolveStreamDeduped(normalizeIncomingTrack(track), provider, cacheId, forceRefresh = false).getOrNull()
                        } ?: return@launch
                        if (playbackBusy) return@launch
                        val targetBytes = if (resolved.codec.isLossless) {
                            StreamCacheProvider.LOSSLESS_PREFETCH_BYTES
                        } else {
                            LOSSY_VISIBLE_PREFETCH_BYTES
                        }
                        prewarmSemaphore.withPermit {
                            if (playbackBusy) return@withPermit
                            val ok = streamCacheProvider.prebufferOpeningSegment(cacheId, resolved.streamUrl, targetBytes)
                            if (ok) addReadyTrackId(cacheId)
                        }
                    } catch (_: CancellationException) {
                        // Ignore normal prewarm cancellation
                    } catch (_: Throwable) {
                        // Best-effort prewarm
                    }
                }
            }
        }
    }

    fun prebufferNextTrack(track: Track) {
        if (playbackBusy || !track.isOpenMusicTrack) return
        val provider = track.openMusicProvider ?: return
        val cacheId = track.openMusicCacheId ?: return
        nextTrackPrebufferJob?.cancel()
        nextTrackPrebufferJob = repoScope.launch {
            try {
                if (playbackBusy) return@launch
                val resolved = resolveStreamDeduped(normalizeIncomingTrack(track), provider, cacheId, forceRefresh = false).getOrNull()
                    ?: return@launch
                if (playbackBusy) return@launch
                val targetBytes = if (resolved.codec.isLossless) {
                    StreamCacheProvider.LOSSLESS_NEXT_TRACK_PREFETCH_BYTES
                } else {
                    StreamCacheProvider.NEXT_TRACK_PREFETCH_BYTES
                }
                val ok = streamCacheProvider.prebufferOpeningSegment(cacheId, resolved.streamUrl, targetBytes)
                if (ok) addReadyTrackId(cacheId)
            } catch (_: CancellationException) {
                // Superseded by newer queue item
            } catch (_: Throwable) {
                // Best-effort next-track prebuffer
            }
        }
    }

    // ---- Source management ----

    fun invalidateFeedCache() {
        OpenMusicFeedHelper.clearCachedFeed(cacheDir)
    }

    fun setInternetArchiveEnabled(enabled: Boolean) {
        configStore.setInternetArchiveEnabled(enabled)
        invalidateFeedCache()
        if (!enabled) evictProviderCache(OpenMusicProvider.INTERNET_ARCHIVE)
    }

    fun setJamendoEnabled(enabled: Boolean) {
        configStore.setJamendoEnabled(enabled)
        invalidateFeedCache()
        if (!enabled) evictProviderCache(OpenMusicProvider.JAMENDO)
    }

    fun setSubsonicEnabled(enabled: Boolean) {
        configStore.setSubsonicEnabled(enabled)
        invalidateFeedCache()
        if (!enabled) evictProviderCache(OpenMusicProvider.SUBSONIC)
    }

    fun setJellyfinEnabled(enabled: Boolean) {
        configStore.setJellyfinEnabled(enabled)
        invalidateFeedCache()
        if (!enabled) evictProviderCache(OpenMusicProvider.JELLYFIN)
    }

    suspend fun testInternetArchive(): SourceTestResult = archiveClient.testConnection()

    suspend fun testJamendo(): SourceTestResult = jamendoClient.testConnection()

    suspend fun testAndSaveSubsonic(
        rawUrl: String,
        username: String,
        password: String
    ): SourceTestResult {
        val result = subsonicClient.testConnection(rawUrl, username, password)
        if (result.ok) {
            configStore.saveSubsonic(
                baseUrl = rawUrl,
                username = username,
                password = password,
                serverLabel = result.serverLabel.orEmpty(),
                enabled = true
            )
            evictProviderCache(OpenMusicProvider.SUBSONIC)
            invalidateFeedCache()
            logger.log("OpenMusic", "Connected Subsonic server (${result.serverLabel.orEmpty()})")
        }
        return result
    }

    suspend fun testSubsonicSaved(): SourceTestResult {
        val creds = configStore.getSubsonicCredentials()
            ?: return SourceTestResult(OpenMusicProvider.SUBSONIC, false, "Navidrome / Subsonic is not connected.")
        return subsonicClient.testConnection(creds.baseUrl, creds.username, creds.password)
    }

    fun disconnectSubsonic() {
        configStore.clearSubsonic()
        evictProviderCache(OpenMusicProvider.SUBSONIC)
        invalidateFeedCache()
        logger.log("OpenMusic", "Disconnected Subsonic server")
    }

    suspend fun signInAndSaveJellyfin(
        rawUrl: String,
        username: String,
        password: String
    ): SourceTestResult {
        val auth = jellyfinClient.authenticate(rawUrl, username, password).getOrElse { err ->
            return SourceTestResult(
                OpenMusicProvider.JELLYFIN,
                false,
                err.message?.take(120) ?: "Jellyfin sign-in failed."
            )
        }
        val deviceId = configStore.getOrCreateJellyfinDeviceId()
        configStore.saveJellyfinSession(
            baseUrl = rawUrl,
            username = username,
            userId = auth.userId,
            accessToken = auth.accessToken,
            deviceId = deviceId,
            serverLabel = auth.serverLabel,
            enabled = true
        )
        evictProviderCache(OpenMusicProvider.JELLYFIN)
        invalidateFeedCache()
        logger.log("OpenMusic", "Connected Jellyfin server (${auth.serverLabel})")
        return SourceTestResult(
            OpenMusicProvider.JELLYFIN,
            true,
            "Signed in to ${auth.serverLabel}.",
            serverLabel = auth.serverLabel
        )
    }

    suspend fun testJellyfin(): SourceTestResult = jellyfinClient.testConnection()

    fun disconnectJellyfin() {
        configStore.clearJellyfin()
        evictProviderCache(OpenMusicProvider.JELLYFIN)
        invalidateFeedCache()
        logger.log("OpenMusic", "Disconnected Jellyfin server")
    }

    // ---- Internal helpers ----

    private suspend fun fetchMixForProvider(
        provider: OpenMusicProvider,
        topics: List<String>,
        limit: Int
    ): List<Track> = when (provider) {
        OpenMusicProvider.INTERNET_ARCHIVE -> {
            val bundles = archiveClient.getMixTracks(topics, limit).getOrThrow()
            bundles.forEach { rememberBundle(it.track, it.resolved) }
            bundles.map { it.track }
        }
        OpenMusicProvider.JAMENDO -> {
            val bundles = jamendoClient.getMixTracks(topics, limit).getOrThrow()
            bundles.forEach { rememberBundle(it.track, it.resolved) }
            bundles.map { it.track }
        }
        OpenMusicProvider.SUBSONIC -> {
            val tracks = subsonicClient.getRandomTracks(limit).getOrThrow()
            tracks.forEach { rememberBundle(it, null) }
            tracks
        }
        OpenMusicProvider.JELLYFIN -> {
            val tracks = jellyfinClient.getRandomTracks(limit).getOrThrow()
            tracks.forEach { rememberBundle(it, null) }
            tracks
        }
    }

    private suspend fun fetchTrendingForProvider(
        provider: OpenMusicProvider,
        limit: Int
    ): List<Track> = when (provider) {
        OpenMusicProvider.INTERNET_ARCHIVE -> {
            val bundles = archiveClient.getTrendingTracks(limit).getOrThrow()
            bundles.forEach { rememberBundle(it.track, it.resolved) }
            bundles.map { it.track }
        }
        OpenMusicProvider.JAMENDO -> {
            val bundles = jamendoClient.getTrendingTracks(limit).getOrThrow()
            bundles.forEach { rememberBundle(it.track, it.resolved) }
            bundles.map { it.track }
        }
        OpenMusicProvider.SUBSONIC -> {
            val tracks = subsonicClient.getNewestTracks(limit).getOrThrow()
            tracks.forEach { rememberBundle(it, null) }
            tracks
        }
        OpenMusicProvider.JELLYFIN -> {
            val tracks = jellyfinClient.getNewestTracks(limit).getOrThrow()
            tracks.forEach { rememberBundle(it, null) }
            tracks
        }
    }

    private suspend fun resolveStreamDeduped(
        track: Track,
        provider: OpenMusicProvider,
        cacheId: String,
        forceRefresh: Boolean
    ): Result<ResolvedAudioStream> {
        val now = System.currentTimeMillis()
        if (!forceRefresh) {
            val cached = streamCache[cacheId]
            val failed = failedUrlsByTrackId[cacheId].orEmpty()
            if (cached != null && now - cached.cachedAtMs < STREAM_CACHE_TTL_MS &&
                pickPlayableUrl(cached.resolved, failed) != null
            ) {
                return Result.success(cached.resolved)
            }
        }
        val key = "$cacheId:$forceRefresh"
        val existing = inFlightResolves[key]
        if (existing != null && existing.isActive) {
            return existing.await()
        }
        val deferred = repoScope.async {
            val res = when (provider) {
                OpenMusicProvider.INTERNET_ARCHIVE -> archiveClient.resolveStream(track, forceRefresh)
                OpenMusicProvider.JAMENDO -> jamendoClient.resolveStream(track, forceRefresh)
                OpenMusicProvider.SUBSONIC -> subsonicClient.resolveStream(track, transcodeFallback = forceRefresh)
                OpenMusicProvider.JELLYFIN -> jellyfinClient.resolveStream(track, transcodeFallback = forceRefresh)
            }
            res.onSuccess { resolved ->
                rememberBundle(track, resolved)
            }
            res
        }
        val winner = inFlightResolves.putIfAbsent(key, deferred) ?: deferred
        if (winner !== deferred) {
            deferred.cancel()
        }
        return try {
            winner.await()
        } finally {
            inFlightResolves.remove(key, winner)
        }
    }

    private fun rememberBundle(track: Track, resolved: ResolvedAudioStream?) {
        val canonical = track.canonicalStableUri
        if (canonical.startsWith("ia://track/") || canonical !in setOf(canonicalUriById[track.id])) {
            if (canonicalUriById.size > 600) canonicalUriById.clear()
            canonicalUriById[track.id] = canonical
        }
        val cacheId = track.openMusicCacheId ?: return
        if (resolved != null) {
            if (streamCache.size > 400) streamCache.clear()
            streamCache[cacheId] = CachedStreamEntry(resolved, canonical, System.currentTimeMillis())
        }
    }

    private fun normalizeIncomingTrack(track: Track): Track {
        val remembered = canonicalUriById[track.id]
        val currentStable = track.canonicalStableUri
        val bestStable = if (currentStable.startsWith("ia://track/")) currentStable else (remembered ?: currentStable)
        return if (bestStable != track.uri && track.isUnresolvedRemoteUri) {
            track.copy(uri = bestStable)
        } else if (track.openMusicProvider == OpenMusicProvider.INTERNET_ARCHIVE &&
            !track.uri.startsWith("ia://track/") &&
            remembered != null && remembered.startsWith("ia://track/")
        ) {
            track.copy(uri = remembered)
        } else {
            track
        }
    }

    private fun applyResolved(track: Track, resolved: ResolvedAudioStream, chosenUrl: String): Track =
        track.copy(
            uri = chosenUrl,
            codec = resolved.codec,
            sampleRateHz = resolved.sampleRateHz.takeIf { it > 0 } ?: track.sampleRateHz,
            bitDepth = resolved.bitDepth.takeIf { it > 0 } ?: track.bitDepth,
            bitrateKbps = resolved.bitrateKbps.takeIf { it > 0 } ?: track.bitrateKbps,
            durationMs = resolved.durationMs.takeIf { it > 0L } ?: track.durationMs,
            fileName = resolved.fileName?.takeIf { it.isNotBlank() } ?: track.fileName
        )

    private fun pickPlayableUrl(resolved: ResolvedAudioStream, failed: Set<String>): String? =
        (listOf(resolved.streamUrl) + resolved.fallbackStreamUrls)
            .firstOrNull { ServerUrlValidator.isSafeHttpUrl(it) && it !in failed }

    private fun cachedMatchesActiveProviders(feed: HomeFeedData, active: List<OpenMusicProvider>): Boolean {
        val activeIds = active.map { it.id }.toSet()
        val cachedIds = feed.shelves.flatMap { it.items }.mapNotNull { it.sourceProvider }.toSet()
        return cachedIds.isNotEmpty() && cachedIds.all { it in activeIds }
    }

    private fun seedCanonicalUrisFromFeed(feed: HomeFeedData) {
        for (shelf in feed.shelves) {
            for (item in shelf.items) {
                val uri = item.trackUri ?: continue
                if (uri.startsWith("ia://") || uri.startsWith("jam://") || uri.startsWith("sub://") || uri.startsWith("jf://")) {
                    canonicalUriById[item.trackId] = uri
                }
            }
        }
    }

    private fun evictProviderCache(provider: OpenMusicProvider) {
        val prefix = provider.idPrefix
        val keys = streamCache.keys.filter { it.startsWith(prefix) }
        for (k in keys) {
            val entry = streamCache.remove(k)
            if (entry != null) {
                streamCacheProvider.evictStreamKey(k, entry.resolved.streamUrl)
            }
            failedUrlsByTrackId.remove(k)
            removeReadyTrackId(k)
        }
    }

    private fun addReadyTrackId(cacheId: String) {
        val current = _readyTrackIds.value
        if (cacheId !in current) {
            _readyTrackIds.value = if (current.size > 300) setOf(cacheId) else current + cacheId
        }
    }

    private fun removeReadyTrackId(cacheId: String) {
        val current = _readyTrackIds.value
        if (cacheId in current) {
            _readyTrackIds.value = current - cacheId
        }
    }

    private fun extractHost(rawUrl: String): String? {
        if (rawUrl.isBlank()) return null
        return runCatching { URI(rawUrl).host?.takeIf { it.isNotBlank() } }.getOrNull()
    }

    companion object {
        private const val STREAM_CACHE_TTL_MS = 30L * 60L * 1000L
        private const val LOSSY_VISIBLE_PREFETCH_BYTES = 192L * 1024L
    }
}
