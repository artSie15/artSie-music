package com.example.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.CacheDataSink
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.example.data.remote.InnerTubeClient
import com.example.data.remote.StreamRequestHeadersRegistry
import com.example.data.remote.YouTubeCipherSolver
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

@Serializable
data class OfflineCachedStreamEntry(
    val videoId: String,
    val cacheKey: String,
    val streamUrl: String,
    val codecName: String = "OPUS",
    val bitrateKbps: Int = 128,
    val sampleRateHz: Int = 48000,
    val totalBytes: Long = 0L,
    val cachedBytes: Long = 0L,
    val isComplete: Boolean = false,
    val isPinnedLiked: Boolean = false,
    val cachedAtMs: Long = System.currentTimeMillis()
)

/**
 * Shared Media3 SimpleCache + OkHttp DataSource provider used by ExoPlayer playback,
 * stream verification/seeding, and cancellable background preloading for instant tap-to-play.
 */
@OptIn(UnstableApi::class)
class StreamCacheProvider(
    private val context: Context,
    private val sharedHttpClient: OkHttpClient,
    private val authHeadersProvider: ((String) -> Map<String, String>)? = null
) {
    private val lock = Any()

    @Volatile
    private var cacheInstance: SimpleCache? = null

    @Volatile
    private var playbackBusy = false

    @Volatile
    private var configuredMaxCacheBytes: Long = DEFAULT_MAX_CACHE_BYTES

    private val prewarmedStreamKeys = ConcurrentHashMap.newKeySet<String>()
    private val prewarmedHlsKeys = ConcurrentHashMap.newKeySet<String>()
    private val activePrewarmWriters = ConcurrentHashMap<String, CacheWriter>()
    private val offlineIndexScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val offlineIndexFile = File(context.filesDir, OFFLINE_INDEX_FILE_NAME)
    private val offlineIndexJson = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val offlineStreamIndex = ConcurrentHashMap<String, OfflineCachedStreamEntry>()
    private val activeFullCacheIds = ConcurrentHashMap.newKeySet<String>()
    @Volatile private var offlineIndexLoaded = false

    private fun prewarmTrackingKey(videoId: String?, streamUrl: String): String {
        return computeCacheKey(videoId, streamUrl)
            ?: "url_${videoId.orEmpty()}_${streamUrl.substringBefore('?').hashCode()}"
    }

    private fun recordPrewarmedKey(trackingKey: String) {
        if (prewarmedStreamKeys.size > 400) prewarmedStreamKeys.clear()
        prewarmedStreamKeys.add(trackingKey)
    }

    private fun OkHttpClient.Builder.withOriginScopedAuth(): OkHttpClient.Builder {
        val provider = authHeadersProvider ?: return this
        return addNetworkInterceptor { chain ->
            val req = chain.request()
            val extra = provider(req.url.toString())
            if (extra.isEmpty()) {
                chain.proceed(req)
            } else {
                val builder = req.newBuilder()
                for ((k, v) in extra) {
                    if (req.header(k) == null) builder.header(k, v)
                }
                chain.proceed(builder.build())
            }
        }
    }

    // Derived clients inherit sharedHttpClient's ConnectionPool & TLS session cache while isolating Dispatchers.
    private val playbackHttpClient: OkHttpClient = sharedHttpClient.newBuilder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 32
                maxRequestsPerHost = 16
            }
        )
        .withOriginScopedAuth()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val probeHttpClient: OkHttpClient = sharedHttpClient.newBuilder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 16
                maxRequestsPerHost = 8
            }
        )
        .withOriginScopedAuth()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val prewarmHttpClient: OkHttpClient = sharedHttpClient.newBuilder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 6
                maxRequestsPerHost = 2
            }
        )
        .withOriginScopedAuth()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    val streamCallFactory: Call.Factory = createCallFactory(playbackHttpClient)
    private val probeCallFactory: Call.Factory = createCallFactory(probeHttpClient)
    private val prewarmCallFactory: Call.Factory = createCallFactory(prewarmHttpClient)

    private fun createCallFactory(client: OkHttpClient): Call.Factory = Call.Factory { request ->
        val url = request.url.toString()
        val registered = StreamRequestHeadersRegistry.lookup(url)
        val ua = registered?.userAgent ?: InnerTubeClient.userAgentForStreamUrl(url)
        val origin = if (registered != null) registered.originUrl else InnerTubeClient.originForStreamUrl(url)
        val patchedBuilder = request.newBuilder()
            .header("User-Agent", ua)
        if (!origin.isNullOrBlank()) {
            patchedBuilder.header("Origin", origin)
            patchedBuilder.header("Referer", "$origin/")
        }
        client.newCall(patchedBuilder.build())
    }

    private fun getOrCreateCache(): SimpleCache {
        cacheInstance?.let { return it }
        return synchronized(lock) {
            cacheInstance ?: run {
                val cacheDir = File(context.cacheDir, CACHE_DIR_NAME)
                if (!cacheDir.exists()) cacheDir.mkdirs()
                SimpleCache(
                    cacheDir,
                    LeastRecentlyUsedCacheEvictor(configuredMaxCacheBytes),
                    StandaloneDatabaseProvider(context)
                ).also { cacheInstance = it }
            }
        }
    }

    fun warmupCache(initialLimitMb: Int? = null) {
        if (initialLimitMb != null) {
            configuredMaxCacheBytes = initialLimitMb.coerceIn(MIN_CACHE_LIMIT_MB, MAX_CACHE_LIMIT_MB) * BYTES_PER_MB
        }
        runCatching { getOrCreateCache() }
    }

    fun setCacheLimitMb(limitMb: Int) {
        val clamped = limitMb.coerceIn(MIN_CACHE_LIMIT_MB, MAX_CACHE_LIMIT_MB)
        configuredMaxCacheBytes = clamped * BYTES_PER_MB
        val cache = cacheInstance ?: return
        runCatching {
            val targetBytes = configuredMaxCacheBytes
            if (cache.cacheSpace > targetBytes) {
                ensureOfflineIndexLoaded()
                val pinnedKeys = offlineStreamIndex.values
                    .filter { it.isPinnedLiked }
                    .map { it.cacheKey }
                    .toSet()
                val byAge = cache.keys.mapNotNull { key ->
                    val spans = runCatching { cache.getCachedSpans(key) }.getOrNull().orEmpty()
                    if (spans.isEmpty()) null else {
                        val oldestTouch = spans.minOf { it.lastTouchTimestamp }
                        val totalBytes = spans.sumOf { it.length }
                        Triple(key, oldestTouch, totalBytes)
                    }
                }.sortedWith(
                    compareBy<Triple<String, Long, Long>> { if (it.first in pinnedKeys) 1 else 0 }
                        .thenBy { it.second }
                )
                var freed = 0L
                val needToFree = cache.cacheSpace - targetBytes
                for ((key, _, bytes) in byAge) {
                    if (freed >= needToFree) break
                    runCatching { cache.removeResource(key) }
                    removeIndexByCacheKey(key)
                    freed += bytes
                }
            }
        }
    }

    suspend fun getCacheSizeBytes(): Long = withContext(Dispatchers.IO) {
        val reported = cacheInstance?.let { runCatching { it.cacheSpace }.getOrNull() }
        if (reported != null && reported >= 0L) return@withContext reported
        val cacheDir = File(context.cacheDir, CACHE_DIR_NAME)
        calculateDirectorySizeBytes(cacheDir)
    }

    suspend fun getCachedResources(): Map<String, Long> = withContext(Dispatchers.IO) {
        val cache = runCatching { getOrCreateCache() }.getOrNull() ?: return@withContext emptyMap()
        val result = linkedMapOf<String, Long>()
        runCatching {
            for (key in cache.keys) {
                val bytes = runCatching { cache.getCachedSpans(key).sumOf { it.length } }.getOrDefault(0L)
                if (bytes > 0L) {
                    result[key] = bytes
                }
            }
        }
        result
    }

    suspend fun evictByCacheKey(cacheKey: String) = withContext(Dispatchers.IO) {
        prewarmedStreamKeys.remove(cacheKey)
        prewarmedHlsKeys.remove(cacheKey)
        removeIndexByCacheKey(cacheKey)
        val cache = cacheInstance ?: return@withContext
        runCatching { cache.removeResource(cacheKey) }
    }

    suspend fun clearAllCache(): Long = withContext(Dispatchers.IO) {
        cancelAllPrewarms()
        prewarmedStreamKeys.clear()
        prewarmedHlsKeys.clear()
        offlineStreamIndex.clear()
        runCatching { if (offlineIndexFile.exists()) offlineIndexFile.delete() }
        val before = getCacheSizeBytes()
        val cache = cacheInstance
        if (cache != null) {
            runCatching {
                val keys = cache.keys.toList()
                for (key in keys) {
                    runCatching { cache.removeResource(key) }
                }
            }
        } else {
            val cacheDir = File(context.cacheDir, CACHE_DIR_NAME)
            runCatching {
                if (cacheDir.exists()) cacheDir.deleteRecursively()
            }
        }
        before
    }

    fun setPlaybackBusy(busy: Boolean) {
        playbackBusy = busy
        if (busy) {
            cancelAllPrewarms()
        }
    }

    fun cancelPrewarm(videoId: String?) {
        val clean = videoId?.trim()?.takeIf { it.isNotBlank() } ?: return
        activePrewarmWriters.remove(clean)?.cancel()
    }

    fun cancelAllPrewarms() {
        val keys = activePrewarmWriters.keys.toList()
        for (key in keys) {
            activePrewarmWriters.remove(key)?.cancel()
        }
        runCatching { prewarmHttpClient.dispatcher.cancelAll() }
    }

    fun buildUpstreamFactory(): DefaultDataSource.Factory {
        val okHttpFactory = OkHttpDataSource.Factory(streamCallFactory)
        val guardedFactory = NonHtmlGuardDataSource.Factory(okHttpFactory)
        val chunkedFactory = RangeChunkingDataSource.Factory(guardedFactory)
        return DefaultDataSource.Factory(context, chunkedFactory)
    }

    fun buildCacheDataSourceFactory(): CacheDataSource.Factory {
        val cache = getOrCreateCache()
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(buildUpstreamFactory())
            .setCacheWriteDataSinkFactory(
                CacheDataSink.Factory()
                    .setCache(cache)
                    .setFragmentSize(CACHE_FRAGMENT_BYTES)
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private fun buildCacheFactoryForClient(callFactory: Call.Factory): CacheDataSource.Factory {
        val cache = getOrCreateCache()
        val guardedUpstream = NonHtmlGuardDataSource.Factory(OkHttpDataSource.Factory(callFactory))
        val upstream = DefaultDataSource.Factory(context, guardedUpstream)
        return CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(upstream)
            .setCacheWriteDataSinkFactory(
                CacheDataSink.Factory()
                    .setCache(cache)
                    .setFragmentSize(CACHE_FRAGMENT_BYTES)
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    private fun buildProbeCacheDataSourceFactory(): CacheDataSource.Factory =
        buildCacheFactoryForClient(probeCallFactory)

    private fun buildPrewarmCacheDataSourceFactory(): CacheDataSource.Factory =
        buildCacheFactoryForClient(prewarmCallFactory)

    private fun hasCachedAtLeast(cache: SimpleCache, key: String, requiredBytes: Long): Boolean {
        val cached = cache.getCachedBytes(key, 0L, requiredBytes)
        if (cached >= requiredBytes) return true
        val contentLen = ContentMetadata.getContentLength(cache.getContentMetadata(key))
        return contentLen != C.LENGTH_UNSET.toLong() && contentLen > 0L && cached >= contentLen
    }

    fun isOpeningBuffered(videoId: String?, streamUrl: String): Boolean {
        val trackingKey = prewarmTrackingKey(videoId, streamUrl)
        if (trackingKey in prewarmedStreamKeys) return true
        if (InnerTubeClient.isHlsStreamUrl(streamUrl)) return trackingKey in prewarmedHlsKeys
        val cache = cacheInstance ?: return false
        val key = computeCacheKey(videoId, streamUrl) ?: return false
        return runCatching {
            val buffered = hasCachedAtLeast(cache, key, MIN_CONSIDERED_BUFFERED_BYTES)
            if (buffered) recordPrewarmedKey(trackingKey)
            buffered
        }.getOrDefault(false)
    }

    fun hasBufferedTarget(
        videoId: String?,
        streamUrl: String,
        targetBytes: Long = FIRST_SECOND_PREFETCH_BYTES
    ): Boolean {
        if (InnerTubeClient.isHlsStreamUrl(streamUrl)) {
            return prewarmTrackingKey(videoId, streamUrl) in prewarmedHlsKeys
        }
        val cache = cacheInstance ?: return false
        val key = computeCacheKey(videoId, streamUrl) ?: return false
        val required = ((targetBytes * 3L) / 4L).coerceAtLeast(MIN_CONSIDERED_BUFFERED_BYTES)
        return runCatching { hasCachedAtLeast(cache, key, required) }.getOrDefault(false)
    }

    fun hasCachedBytesForStream(
        videoId: String?,
        streamUrl: String,
        minBytes: Long = MIN_CONSIDERED_BUFFERED_BYTES
    ): Boolean {
        val cache = cacheInstance ?: return false
        val key = computeCacheKey(videoId, streamUrl) ?: return false
        return runCatching { cache.getCachedBytes(key, 0L, minBytes) >= minBytes }.getOrDefault(false)
    }

    fun hasCompleteCachedStream(videoId: String?, streamUrl: String): Boolean {
        val cache = cacheInstance ?: return false
        val key = computeCacheKey(videoId, streamUrl) ?: return false
        return runCatching {
            val contentLen = ContentMetadata.getContentLength(cache.getContentMetadata(key))
            contentLen != C.LENGTH_UNSET.toLong() &&
                contentLen > 0L &&
                cache.getCachedBytes(key, 0L, contentLen) >= contentLen
        }.getOrDefault(false)
    }

    /**
     * Verifies a freshly resolved stream URL is accessible (2xx, non-HTML) while seeding
     * the opening bytes straight into [SimpleCache] in the same round-trip so ExoPlayer
     * starts immediately without repeating the initial fetch.
     */
    fun verifyAndSeedOpening(videoId: String?, streamUrl: String): Boolean {
        if (!streamUrl.startsWith("https://") && !streamUrl.startsWith("http://")) {
            return false
        }

        if (InnerTubeClient.isHlsStreamUrl(streamUrl)) {
            return fetchAndCacheHlsOpening(
                playlistUrl = streamUrl,
                targetBytes = VERIFY_SEED_BYTES,
                factory = buildProbeCacheDataSourceFactory(),
                depth = 0,
                writerKey = null
            )
        }

        val cache = getOrCreateCache()
        val key = computeCacheKey(videoId, streamUrl)
        val trackingKey = prewarmTrackingKey(videoId, streamUrl)
        val alreadyCached = if (key != null) {
            runCatching { hasCachedAtLeast(cache, key, MIN_CONSIDERED_BUFFERED_BYTES) }.getOrDefault(false)
        } else {
            false
        }

        if (alreadyCached) {
            // Confirm the signed URL itself is still accepted by the CDN (avoids handing ExoPlayer an expired 403 URL).
            val ok = verifyDirectRangeFallback(streamUrl, rangeEnd = 63L)
            if (ok) recordPrewarmedKey(trackingKey)
            return ok
        }

        cancelPrewarm(videoId)

        val seeded = runCatching {
            var lastBytesCached = 0L
            val ds = buildProbeCacheDataSourceFactory().createDataSourceForDownloading()
            val specBuilder = DataSpec.Builder()
                .setUri(Uri.parse(streamUrl))
                .setPosition(0L)
                .setLength(VERIFY_SEED_BYTES)
            if (!key.isNullOrBlank()) {
                specBuilder.setKey(key)
            }
            val writer = CacheWriter(
                ds,
                specBuilder.build(),
                ByteArray(16 * 1024)
            ) { _, bytesCached, _ ->
                if (bytesCached > lastBytesCached) {
                    lastBytesCached = bytesCached
                }
            }
            writer.cache()
            val finalCached = if (key != null) {
                runCatching { cache.getCachedBytes(key, 0L, VERIFY_SEED_BYTES) }.getOrDefault(lastBytesCached)
            } else {
                lastBytesCached
            }
            if (key != null && hasCachedAtLeast(cache, key, MIN_CONSIDERED_BUFFERED_BYTES)) {
                recordPrewarmedKey(trackingKey)
            } else if (key == null && finalCached >= MIN_CONSIDERED_BUFFERED_BYTES) {
                recordPrewarmedKey(trackingKey)
            }
            finalCached > 0L || lastBytesCached > 0L
        }.getOrDefault(false)

        if (seeded) return true

        // Fallback: if CacheWriter rejected headers/range or timed out on a 64KB seed, retry a lightweight
        // 1KB range check (with Origin stripped and `&range=` query param fallback for googlevideo.com).
        return verifyDirectRangeFallback(streamUrl, rangeEnd = 1023L)
    }

    private fun verifyDirectRangeFallback(streamUrl: String, rangeEnd: Long): Boolean {
        val registered = StreamRequestHeadersRegistry.lookup(streamUrl)
        val ua = registered?.userAgent ?: InnerTubeClient.userAgentForStreamUrl(streamUrl)
        val origin = if (registered != null) registered.originUrl else InnerTubeClient.originForStreamUrl(streamUrl)

        fun tryProbe(targetOrigin: String?, useQueryRange: Boolean): Boolean {
            return runCatching {
                val targetUrl = if (useQueryRange) {
                    YouTubeCipherSolver.replaceQueryParam(streamUrl, "range", "0-$rangeEnd")
                } else {
                    streamUrl
                }
                val builder = Request.Builder()
                    .url(targetUrl)
                    .header("User-Agent", ua)
                    .header("Accept", "*/*")
                    .header("Accept-Encoding", "identity")
                    .get()
                if (!targetOrigin.isNullOrBlank()) {
                    builder.header("Origin", targetOrigin)
                    builder.header("Referer", "$targetOrigin/")
                }
                if (!useQueryRange) {
                    builder.header("Range", "bytes=0-$rangeEnd")
                }
                probeHttpClient.newCall(builder.build()).execute().use { resp ->
                    if (resp.code !in 200..299) return@use false
                    val contentType = resp.header("Content-Type").orEmpty().lowercase()
                    if (contentType.startsWith("text/html") ||
                        contentType.startsWith("application/json") ||
                        contentType.startsWith("text/plain")
                    ) {
                        return@use false
                    }
                    (resp.body?.byteStream()?.read() ?: -1) != -1
                }
            }.getOrDefault(false)
        }

        if (tryProbe(origin, useQueryRange = false)) return true
        if (InnerTubeClient.isGoogleVideoPlaybackUrl(streamUrl)) {
            if (origin != null && tryProbe(targetOrigin = null, useQueryRange = false)) return true
            if (tryProbe(origin, useQueryRange = true)) return true
            if (origin != null && tryProbe(targetOrigin = null, useQueryRange = true)) return true
        }
        return false
    }

    suspend fun prebufferOpeningSegment(
        videoId: String?,
        streamUrl: String,
        targetBytes: Long = FIRST_SECOND_PREFETCH_BYTES
    ): Boolean = withContext(Dispatchers.IO) {
        if (playbackBusy) return@withContext false
        if (!streamUrl.startsWith("https://") && !streamUrl.startsWith("http://")) {
            return@withContext false
        }

        val trackingKey = prewarmTrackingKey(videoId, streamUrl)
        val writerKey = videoId?.trim()?.takeIf { it.isNotBlank() } ?: trackingKey

        if (InnerTubeClient.isHlsStreamUrl(streamUrl)) {
            if (trackingKey in prewarmedHlsKeys) return@withContext true
            val ok = fetchAndCacheHlsOpening(
                playlistUrl = streamUrl,
                targetBytes = targetBytes,
                factory = buildPrewarmCacheDataSourceFactory(),
                depth = 0,
                writerKey = writerKey
            )
            if (ok && !playbackBusy) {
                if (prewarmedHlsKeys.size > 400) prewarmedHlsKeys.clear()
                prewarmedHlsKeys.add(trackingKey)
                recordPrewarmedKey(trackingKey)
                return@withContext true
            }
            return@withContext false
        }

        val cache = getOrCreateCache()
        val key = computeCacheKey(videoId, streamUrl)
        val requiredBytes = ((targetBytes * 3L) / 4L).coerceAtLeast(MIN_CONSIDERED_BUFFERED_BYTES)
        if (key != null) {
            val alreadyEnough = runCatching { hasCachedAtLeast(cache, key, requiredBytes) }.getOrDefault(false)
            if (alreadyEnough) {
                recordPrewarmedKey(trackingKey)
                return@withContext true
            }
        }

        runCatching {
            val ds = buildPrewarmCacheDataSourceFactory().createDataSourceForDownloading()
            val specBuilder = DataSpec.Builder()
                .setUri(Uri.parse(streamUrl))
                .setPosition(0L)
                .setLength(targetBytes)
            if (!key.isNullOrBlank()) {
                specBuilder.setKey(key)
            }
            val writer = CacheWriter(
                ds,
                specBuilder.build(),
                ByteArray(16 * 1024),
                null
            )
            runTrackedPrewarmWriter(writerKey, writer)
            if (playbackBusy) return@runCatching false
            if (key == null) {
                recordPrewarmedKey(trackingKey)
                true
            } else {
                if (hasCachedAtLeast(cache, key, MIN_CONSIDERED_BUFFERED_BYTES)) {
                    recordPrewarmedKey(trackingKey)
                }
                hasCachedAtLeast(cache, key, requiredBytes)
            }
        }.getOrDefault(false)
    }

    private fun runTrackedPrewarmWriter(writerKey: String, writer: CacheWriter) {
        if (playbackBusy) {
            writer.cancel()
            return
        }
        activePrewarmWriters.put(writerKey, writer)?.cancel()
        if (playbackBusy) {
            activePrewarmWriters.remove(writerKey, writer)
            writer.cancel()
            return
        }
        try {
            writer.cache()
        } finally {
            activePrewarmWriters.remove(writerKey, writer)
        }
    }

    private fun fetchAndCacheHlsOpening(
        playlistUrl: String,
        targetBytes: Long,
        factory: CacheDataSource.Factory,
        depth: Int = 0,
        writerKey: String? = null
    ): Boolean {
        if (writerKey != null && playbackBusy) return false
        return runCatching {
            val manifest = readAndCacheManifest(playlistUrl, factory) ?: return@runCatching false
            if (!manifest.trimStart().startsWith("#EXTM3U")) return@runCatching false
            if (writerKey != null && playbackBusy) return@runCatching false

            val firstTarget = InnerTubeClient.extractFirstHlsTargetUrl(playlistUrl, manifest)
                ?: return@runCatching false
            if (firstTarget.isPlaylist && depth < 2) {
                return@runCatching fetchAndCacheHlsOpening(
                    playlistUrl = firstTarget.url,
                    targetBytes = targetBytes,
                    factory = factory,
                    depth = depth + 1,
                    writerKey = writerKey
                )
            }

            if (writerKey != null && playbackBusy) return@runCatching false
            val ds = factory.createDataSourceForDownloading()
            val segSpec = DataSpec.Builder()
                .setUri(Uri.parse(firstTarget.url))
                .setPosition(0L)
                .setLength(targetBytes.coerceAtMost(128_000L))
                .build()
            var cachedAny = false
            val writer = CacheWriter(ds, segSpec, ByteArray(16 * 1024)) { _, bytesCached, _ ->
                if (bytesCached > 0L) cachedAny = true
            }
            if (writerKey != null) {
                runTrackedPrewarmWriter(writerKey, writer)
                if (playbackBusy) return@runCatching false
            } else {
                writer.cache()
            }
            val segCached = runCatching {
                getOrCreateCache().getCachedBytes(segSpec.uri.toString(), 0L, 1L)
            }.getOrDefault(0L)
            cachedAny || segCached > 0L
        }.getOrDefault(false)
    }

    private fun readAndCacheManifest(playlistUrl: String, factory: CacheDataSource.Factory): String? {
        val ds = factory.createDataSourceForDownloading()
        val spec = DataSpec.Builder()
            .setUri(Uri.parse(playlistUrl))
            .build()
        return try {
            ds.open(spec)
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val read = ds.read(buf, 0, buf.size)
                if (read == C.RESULT_END_OF_INPUT) break
                total += read
                if (total > MAX_MANIFEST_BYTES) return null
                out.write(buf, 0, read)
            }
            out.toString(Charsets.UTF_8.name())
        } finally {
            runCatching { ds.close() }
        }
    }

    fun evictStreamKey(videoId: String?, streamUrl: String) {
        cancelPrewarm(videoId)
        val trackingKey = prewarmTrackingKey(videoId, streamUrl)
        prewarmedStreamKeys.remove(trackingKey)
        prewarmedHlsKeys.remove(trackingKey)
        val cache = cacheInstance ?: return
        val key = computeCacheKey(videoId, streamUrl) ?: return
        removeIndexByCacheKey(key)
        runCatching { cache.removeResource(key) }
    }

    private fun ensureOfflineIndexLoaded() {
        if (offlineIndexLoaded) return
        synchronized(offlineIndexFile) {
            if (offlineIndexLoaded) return
            offlineIndexLoaded = true
            if (!offlineIndexFile.exists()) return
            runCatching {
                val decoded = offlineIndexJson.decodeFromString<Map<String, OfflineCachedStreamEntry>>(
                    offlineIndexFile.readText()
                )
                offlineStreamIndex.putAll(decoded)
            }
        }
    }

    private fun persistOfflineIndexAsync() {
        val snapshot = offlineStreamIndex.toMap()
        offlineIndexScope.launch {
            synchronized(offlineIndexFile) {
                runCatching {
                    offlineIndexFile.writeText(offlineIndexJson.encodeToString(snapshot))
                }
            }
        }
    }

    private fun removeIndexByCacheKey(cacheKey: String) {
        ensureOfflineIndexLoaded()
        val toRemove = offlineStreamIndex.entries
            .filter { it.value.cacheKey == cacheKey }
            .map { it.key }
        if (toRemove.isNotEmpty()) {
            toRemove.forEach { offlineStreamIndex.remove(it) }
            persistOfflineIndexAsync()
        }
    }

    fun isDeviceOffline(): Boolean {
        return runCatching {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return@runCatching false
            val active = cm.activeNetwork ?: return@runCatching true
            val caps = cm.getNetworkCapabilities(active) ?: return@runCatching true
            !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(false)
    }

    fun recordPlayedStreamMeta(
        videoId: String?,
        streamUrl: String,
        codecName: String,
        bitrateKbps: Int,
        sampleRateHz: Int,
        isPinnedLiked: Boolean? = null
    ) {
        val cleanId = videoId?.trim()?.takeIf { it.isNotBlank() } ?: return
        val key = computeCacheKey(cleanId, streamUrl) ?: return
        ensureOfflineIndexLoaded()
        val cache = runCatching { getOrCreateCache() }.getOrNull()
        val contentLen = cache?.let {
            runCatching { ContentMetadata.getContentLength(it.getContentMetadata(key)) }.getOrDefault(C.LENGTH_UNSET.toLong())
        } ?: C.LENGTH_UNSET.toLong()
        val cachedBytes = cache?.let {
            runCatching {
                it.getCachedSpans(key).sumOf { span -> span.length }
            }.getOrDefault(0L)
        } ?: 0L
        val isComplete = contentLen > 0L && cachedBytes >= contentLen
        val existing = offlineStreamIndex[cleanId]
        offlineStreamIndex[cleanId] = OfflineCachedStreamEntry(
            videoId = cleanId,
            cacheKey = key,
            streamUrl = streamUrl,
            codecName = codecName.ifBlank { existing?.codecName ?: "OPUS" },
            bitrateKbps = bitrateKbps.takeIf { it > 0 } ?: (existing?.bitrateKbps ?: 128),
            sampleRateHz = sampleRateHz.takeIf { it > 0 } ?: (existing?.sampleRateHz ?: 48000),
            totalBytes = if (contentLen > 0L) contentLen else (existing?.totalBytes ?: 0L),
            cachedBytes = cachedBytes.coerceAtLeast(existing?.cachedBytes ?: 0L),
            isComplete = isComplete || (existing?.isComplete == true && existing.cacheKey == key),
            isPinnedLiked = isPinnedLiked ?: (existing?.isPinnedLiked == true),
            cachedAtMs = System.currentTimeMillis()
        )
        persistOfflineIndexAsync()
    }

    fun setLikedPinned(videoId: String?, isLiked: Boolean) {
        val cleanId = videoId?.trim()?.takeIf { it.isNotBlank() } ?: return
        ensureOfflineIndexLoaded()
        val existing = offlineStreamIndex[cleanId] ?: return
        if (existing.isPinnedLiked != isLiked) {
            offlineStreamIndex[cleanId] = existing.copy(isPinnedLiked = isLiked)
            persistOfflineIndexAsync()
        }
    }

    /**
     * Returns an indexed cached stream for [videoId] if SimpleCache still holds a playable
     * amount of its audio bytes (either complete or >= [MIN_OFFLINE_PLAYABLE_BYTES]).
     */
    fun findPlayableCachedStream(videoId: String?): OfflineCachedStreamEntry? {
        val cleanId = videoId?.trim()?.takeIf { it.isNotBlank() } ?: return null
        ensureOfflineIndexLoaded()
        val entry = offlineStreamIndex[cleanId] ?: return null
        val cache = runCatching { getOrCreateCache() }.getOrNull() ?: return null
        val cachedBytes = runCatching {
            cache.getCachedBytes(entry.cacheKey, 0L, Long.MAX_VALUE)
        }.getOrDefault(0L)
        if (cachedBytes <= 0L) {
            // Check span sum in case cached data has gaps
            val spanSum = runCatching {
                cache.getCachedSpans(entry.cacheKey).sumOf { it.length }
            }.getOrDefault(0L)
            if (spanSum < MIN_OFFLINE_PLAYABLE_BYTES) return null
            return entry.copy(cachedBytes = spanSum)
        }
        val contentLen = runCatching {
            ContentMetadata.getContentLength(cache.getContentMetadata(entry.cacheKey))
        }.getOrDefault(C.LENGTH_UNSET.toLong())
        val isComplete = contentLen > 0L && cachedBytes >= contentLen
        if (!isComplete && cachedBytes < MIN_OFFLINE_PLAYABLE_BYTES) {
            return null
        }
        val refreshed = entry.copy(
            totalBytes = if (contentLen > 0L) contentLen else entry.totalBytes,
            cachedBytes = cachedBytes,
            isComplete = isComplete
        )
        if (refreshed != entry) {
            offlineStreamIndex[cleanId] = refreshed
            persistOfflineIndexAsync()
        }
        return refreshed
    }

    /**
     * Downloads the full audio stream into SimpleCache in the background so played and liked
     * online tracks stay playable offline even without an explicit download.
     */
    fun cacheFullTrackForOffline(
        videoId: String?,
        streamUrl: String,
        codecName: String,
        bitrateKbps: Int,
        sampleRateHz: Int,
        isPinnedLiked: Boolean = false
    ) {
        val cleanId = videoId?.trim()?.takeIf { it.isNotBlank() } ?: return
        if (!streamUrl.startsWith("http://") && !streamUrl.startsWith("https://")) return
        if (InnerTubeClient.isHlsStreamUrl(streamUrl)) return
        val key = computeCacheKey(cleanId, streamUrl) ?: return

        recordPlayedStreamMeta(
            videoId = cleanId,
            streamUrl = streamUrl,
            codecName = codecName,
            bitrateKbps = bitrateKbps,
            sampleRateHz = sampleRateHz,
            isPinnedLiked = if (isPinnedLiked) true else null
        )

        if (!activeFullCacheIds.add(cleanId)) return
        offlineIndexScope.launch {
            try {
                val cache = runCatching { getOrCreateCache() }.getOrNull() ?: return@launch
                val existingLen = runCatching {
                    ContentMetadata.getContentLength(cache.getContentMetadata(key))
                }.getOrDefault(C.LENGTH_UNSET.toLong())
                if (existingLen > 0L && runCatching { cache.getCachedBytes(key, 0L, existingLen) >= existingLen }.getOrDefault(false)) {
                    recordPlayedStreamMeta(cleanId, streamUrl, codecName, bitrateKbps, sampleRateHz, isPinnedLiked = if (isPinnedLiked) true else null)
                    return@launch
                }
                if (isDeviceOffline()) return@launch

                val factory = buildCacheFactoryForClient(prewarmHttpClient)
                val ds = factory.createDataSourceForDownloading()
                val spec = DataSpec.Builder()
                    .setUri(Uri.parse(streamUrl))
                    .setPosition(0L)
                    .setLength(MAX_FULL_OFFLINE_CACHE_BYTES)
                    .setKey(key)
                    .build()
                val writer = CacheWriter(ds, spec, ByteArray(32 * 1024), null)
                runCatching { writer.cache() }
                recordPlayedStreamMeta(
                    videoId = cleanId,
                    streamUrl = streamUrl,
                    codecName = codecName,
                    bitrateKbps = bitrateKbps,
                    sampleRateHz = sampleRateHz,
                    isPinnedLiked = if (isPinnedLiked) true else null
                )
            } finally {
                activeFullCacheIds.remove(cleanId)
            }
        }
    }

    fun release() {
        cancelAllPrewarms()
        synchronized(lock) {
            runCatching { cacheInstance?.release() }
            cacheInstance = null
        }
    }

    companion object {
        const val CACHE_DIR_NAME = "artsong_stream_cache"
        private const val OFFLINE_INDEX_FILE_NAME = "offline_stream_index.json"
        private const val BYTES_PER_MB = 1024L * 1024L
        const val MIN_CACHE_LIMIT_MB = 64
        const val MAX_CACHE_LIMIT_MB = 2048
        private const val DEFAULT_MAX_CACHE_BYTES = 512L * BYTES_PER_MB
        private const val CACHE_FRAGMENT_BYTES = 2L * 1024L * 1024L
        private const val MAX_MANIFEST_BYTES = 512 * 1024
        private const val MAX_FULL_OFFLINE_CACHE_BYTES = 48L * 1024L * 1024L
        private const val MIN_OFFLINE_PLAYABLE_BYTES = 256L * 1024L
        const val VERIFY_SEED_BYTES = 64L * 1024L // ~3-4s seeded during verification probe
        const val FIRST_SECOND_PREFETCH_BYTES = 256L * 1024L // ~12-16s of Opus/M4A audio + container header
        const val NEXT_TRACK_PREFETCH_BYTES = 512L * 1024L // ~25-30s for next-in-queue seamless transitions
        const val LOSSLESS_PREFETCH_BYTES = 384L * 1024L // ~2-4s of lossless FLAC audio + header
        const val LOSSLESS_NEXT_TRACK_PREFETCH_BYTES = 768L * 1024L // ~5-7s for next-in-queue lossless transitions
        private const val MIN_CONSIDERED_BUFFERED_BYTES = 48L * 1024L

        fun calculateDirectorySizeBytes(dir: File): Long {
            if (!dir.exists()) return 0L
            return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        }

        fun computeCacheKey(videoId: String?, streamUrl: String): String? {
            if (!streamUrl.startsWith("http://") && !streamUrl.startsWith("https://")) return null
            if (InnerTubeClient.isHlsStreamUrl(streamUrl)) return null
            val cleanVid = videoId?.trim()?.takeIf { it.isNotBlank() } ?: return null
            val itagMatch = Regex("""(?:[?&]itag=|/itag/)(\d+)""").find(streamUrl)?.groupValues?.getOrNull(1)
            val sig = if (!itagMatch.isNullOrBlank()) {
                "itag$itagMatch"
            } else {
                val pathHash = streamUrl.substringBefore('?').hashCode().toUInt().toString(16)
                "h$pathHash"
            }
            val isOpenPrefixed = cleanVid.startsWith("ia_") ||
                cleanVid.startsWith("jam_") ||
                cleanVid.startsWith("sub_") ||
                cleanVid.startsWith("jf_")
            return if (isOpenPrefixed) {
                "${cleanVid}_$sig"
            } else {
                "ytm_${cleanVid}_$sig"
            }
        }
    }
}

/**
 * Companion audio track metadata used when playing adaptive (non-muxed) online video streams
 * via Media3 [androidx.media3.exoplayer.source.MergingMediaSource].
 */
data class CompanionAudioTrack(
    val url: String,
    val cacheKey: String?,
    val isHls: Boolean = false
)

/**
 * Same-process registry mapping a resolved adaptive video stream URL to its paired audio URL.
 */
object VideoCompanionAudioRegistry {
    private val companionsByVideoUrl = ConcurrentHashMap<String, CompanionAudioTrack>()

    fun register(videoUrl: String, audioUrl: String?, videoId: String?) {
        if (videoUrl.isBlank()) return
        if (audioUrl.isNullOrBlank()) {
            companionsByVideoUrl.remove(videoUrl)
            return
        }
        companionsByVideoUrl[videoUrl] = CompanionAudioTrack(
            url = audioUrl,
            cacheKey = StreamCacheProvider.computeCacheKey(videoId, audioUrl),
            isHls = InnerTubeClient.isHlsStreamUrl(audioUrl)
        )
    }

    fun get(videoUrl: String?): CompanionAudioTrack? {
        if (videoUrl.isNullOrBlank()) return null
        return companionsByVideoUrl[videoUrl]
    }

    fun remove(videoUrl: String?) {
        if (!videoUrl.isNullOrBlank()) {
            companionsByVideoUrl.remove(videoUrl)
        }
    }

    fun clear() {
        companionsByVideoUrl.clear()
    }
}

