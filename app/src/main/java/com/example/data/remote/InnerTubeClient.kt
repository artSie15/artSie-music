package com.example.data.remote

import android.content.Context
import com.example.data.local.AuthCookieStore
import com.example.data.model.AudioCodec
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.DownloadFormatOption
import com.example.data.model.HomeFeedData
import com.example.data.model.HomeShelfItem
import com.example.data.model.VideoQualityOption
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.Dispatcher
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class ResolvedAudioStream(
    val url: String,
    val codec: AudioCodec,
    val bitrateKbps: Int,
    val expiresAtMs: Long,
    val clientUsed: String,
    val isVideo: Boolean = false,
    val mimeType: String? = null,
    val companionAudioUrl: String? = null,
    val heightPx: Int = 0,
    val widthPx: Int = 0,
    val qualityLabel: String? = null,
    val resolvedVideoId: String? = null
)

class BotCheckRequiredException(message: String) : IllegalStateException(message)

/**
 * Direct Kotlin InnerTube client for YouTube Music (browse, continuation, search, player, like).
 * Supports guest and authenticated sessions, visitorData persistence, multi-client player
 * extraction (including progressive AAC fallback when adaptiveFormats is SABR-only),
 * signatureCipher/n-param resolution, WebView BotGuard extraction, and Piped/Invidious fallbacks.
 */
class InnerTubeClient(
    private val authCookieStore: AuthCookieStore,
    private val logger: DiagnosticLogger,
    context: Context? = null,
    sharedHttpClient: OkHttpClient? = null,
    private val streamOpeningSeeder: ((videoId: String?, url: String) -> Boolean)? = null,
    private val maxAudioBitrateKbpsProvider: (() -> Int?)? = null
) {
    private val json = Json { ignoreUnknownKeys = true }

    private val http: OkHttpClient = sharedHttpClient ?: OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val fallbackHttp: OkHttpClient = http.newBuilder()
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .build()

    private val probeHttp: OkHttpClient = http.newBuilder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 16
                maxRequestsPerHost = 8
            }
        )
        .connectTimeout(3, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val cipherSolver = YouTubeCipherSolver(http, context?.cacheDir)

    private val openAudioFallbackResolver = OpenAudioFallbackResolver(
        http = http,
        fallbackHttp = fallbackHttp,
        log = { tag, msg -> logger.log(tag, msg) },
        verifyStream = { url, ua -> verifyStreamAccessible(url, ua) }
    )

    @Volatile
    private var cachedVisitorData: String? = null

    private val resolutionScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val inFlightResolutions = ConcurrentHashMap<String, Deferred<Result<ResolvedAudioStream>>>()
    private val inFlightVideoResolutions = ConcurrentHashMap<String, Deferred<Result<ResolvedAudioStream>>>()
    private val clientCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val videoClientCooldownUntilMs = ConcurrentHashMap<String, Long>()
    private val pipedHealthTracker = FallbackInstanceHealthTracker()
    private val invidiousHealthTracker = FallbackInstanceHealthTracker()

    @Volatile
    private var lastCipherInvalidateAtMs: Long = 0L

    @Volatile
    private var preferredGuestClient: String? = null

    @Volatile
    private var preferredAuthClient: String? = null

    @Volatile
    private var preferredGuestVideoClient: String? = null

    @Volatile
    private var preferredAuthVideoClient: String? = null

    private data class PooledFormatCandidate(
        val json: JsonObject,
        val videoId: String,
        val clientTag: String,
        val userAgent: String,
        val originUrl: String?,
        val poToken: String?,
        val cookieHeader: String?
    )

    private class CrossClientVideoPool {
        val videoCandidates = java.util.concurrent.CopyOnWriteArrayList<PooledFormatCandidate>()
        val audioCandidates = java.util.concurrent.CopyOnWriteArrayList<PooledFormatCandidate>()
    }

    fun warmupForInstantPlayback() {
        cipherSolver.warmupAsync()
        val preconnectUrls = listOf(
            "$YT_BASE/generate_204",
            "$YTM_BASE/generate_204"
        )
        for (target in preconnectUrls) {
            resolutionScope.launch {
                runCatching {
                    val req = Request.Builder()
                        .url(target)
                        .header("User-Agent", USER_AGENT_ANDROID_VR)
                        .get()
                        .build()
                    probeHttp.newCall(req).execute().use { it.body?.close() }
                }
            }
        }
    }

    suspend fun fetchHomeFeed(continuationToken: String? = null): Result<HomeFeedData> = withContext(Dispatchers.IO) {
        runCatching {
            val isSignedIn = authCookieStore.authState.value.isSignedIn
            val payload = buildWebRemixBody(
                browseId = if (continuationToken == null) "FEmusic_home" else null,
                continuation = continuationToken
            )
            val endpoint = buildString {
                append("$YTM_BASE/youtubei/v1/browse?prettyPrint=false")
                if (!continuationToken.isNullOrBlank()) {
                    val enc = URLEncoder.encode(continuationToken, "UTF-8")
                    append("&ctoken=$enc&continuation=$enc&type=next")
                }
            }
            val root = executeInnerTubePost(endpoint, payload, includeAuth = isSignedIn)
            if (continuationToken == null) {
                InnerTubeParser.parseHomeFeedResponse(root, isSignedInFeed = isSignedIn)
            } else {
                InnerTubeParser.parseHomeContinuationResponse(root, isSignedInFeed = isSignedIn)
            }
        }
    }

    suspend fun fetchBrowseDetail(
        browseId: String,
        params: String? = null,
        continuationToken: String? = null
    ): Result<BrowseCollectionDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val isSignedIn = authCookieStore.authState.value.isSignedIn
            val payload = buildWebRemixBody(
                browseId = if (continuationToken == null) browseId else null,
                params = if (continuationToken == null) params else null,
                continuation = continuationToken
            )
            val endpoint = buildString {
                append("$YTM_BASE/youtubei/v1/browse?prettyPrint=false")
                if (!continuationToken.isNullOrBlank()) {
                    val enc = URLEncoder.encode(continuationToken, "UTF-8")
                    append("&ctoken=$enc&continuation=$enc&type=next")
                }
            }
            val root = executeInnerTubePost(endpoint, payload, includeAuth = isSignedIn)
            InnerTubeParser.parseBrowseDetailResponse(browseId, root)
        }
    }

    suspend fun searchSongs(query: String): Result<List<HomeShelfItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = buildJsonObject {
                putJsonObject("context") {
                    putWebRemixClientContext()
                }
                put("query", query)
                put("params", "EgWKAQIIAWoKEAMQBBAJEAoQBQ==")
            }.toString()
            val root = executeInnerTubePost(
                url = "$YTM_BASE/youtubei/v1/search?prettyPrint=false",
                jsonBody = payload,
                includeAuth = authCookieStore.authState.value.isSignedIn
            )
            InnerTubeParser.parseSearchSongsResponse(root)
        }
    }

    /**
     * Searches playlists matching a track or mood query using YouTube Music mixed search,
     * falling back to YouTube main playlist search if empty.
     */
    suspend fun searchPlaylists(query: String, maxItems: Int = 14): Result<List<HomeShelfItem>> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext Result.success(emptyList())
        runCatching {
            val isSignedIn = authCookieStore.authState.value.isSignedIn
            coroutineScope {
                val ytmDeferred = async {
                    runCatching {
                        val payload = buildJsonObject {
                            putJsonObject("context") {
                                putWebRemixClientContext()
                            }
                            put("query", clean)
                        }.toString()
                        val root = executeInnerTubePost(
                            url = "$YTM_BASE/youtubei/v1/search?prettyPrint=false",
                            jsonBody = payload,
                            includeAuth = isSignedIn
                        )
                        InnerTubeParser.parseSearchPlaylistsResponse(root, maxItems = maxItems)
                    }.getOrDefault(emptyList())
                }
                val ytDeferred = async {
                    runCatching {
                        val payload = buildJsonObject {
                            putJsonObject("context") {
                                putJsonObject("client") {
                                    put("clientName", "WEB")
                                    put("clientVersion", WEB_VERSION)
                                    cachedVisitorData?.takeIf { it.isNotBlank() }?.let { put("visitorData", it) }
                                    put("hl", "en")
                                    put("gl", "US")
                                }
                            }
                            put("query", if (clean.contains("playlist", ignoreCase = true)) clean else "$clean playlist")
                        }.toString()
                        val root = executeInnerTubePost(
                            url = "$YT_BASE/youtubei/v1/search?prettyPrint=false",
                            jsonBody = payload,
                            includeAuth = false,
                            userAgent = USER_AGENT_WEB,
                            clientNameHeader = "1",
                            clientVersionHeader = WEB_VERSION,
                            originUrl = YT_BASE
                        )
                        YouTubeVideoSearchHelper.parseYouTubeSearchPlaylists(root, maxItems = maxItems)
                    }.getOrDefault(emptyList())
                }

                val ytmPlaylists = ytmDeferred.await()
                val ytPlaylists = ytDeferred.await()
                (ytmPlaylists + ytPlaylists)
                    .distinctBy { it.browseId ?: it.id }
                    .take(maxItems)
            }
        }
    }

    /**
     * Searches playable tracks and music videos using YouTube main search (`www.youtube.com`),
     * falling back to YouTube Music only if YouTube returns no results.
     */
    suspend fun searchVideos(query: String): Result<List<HomeShelfItem>> = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext Result.success(emptyList())
        runCatching {
            val ytVideos = runCatching {
                val payload = buildJsonObject {
                    putJsonObject("context") {
                        putJsonObject("client") {
                            put("clientName", "WEB")
                            put("clientVersion", WEB_VERSION)
                            cachedVisitorData?.takeIf { it.isNotBlank() }?.let { put("visitorData", it) }
                            put("hl", "en")
                            put("gl", "US")
                        }
                    }
                    put("query", clean)
                }.toString()
                val root = executeInnerTubePost(
                    url = "$YT_BASE/youtubei/v1/search?prettyPrint=false",
                    jsonBody = payload,
                    includeAuth = false,
                    userAgent = USER_AGENT_WEB,
                    clientNameHeader = "1",
                    clientVersionHeader = WEB_VERSION,
                    originUrl = YT_BASE
                )
                YouTubeVideoSearchHelper.parseYouTubeSearchVideos(root)
            }.getOrDefault(emptyList())

            if (ytVideos.isNotEmpty()) {
                return@runCatching ytVideos
                    .filter { !it.videoId.isNullOrBlank() }
                    .distinctBy { it.videoId }
            }

            // Fallback to YouTube Music only if main YouTube search returned empty
            val isSignedIn = authCookieStore.authState.value.isSignedIn
            val ytmPayload = buildJsonObject {
                putJsonObject("context") {
                    putWebRemixClientContext()
                }
                put("query", clean)
                put("params", YTM_SEARCH_VIDEOS_PARAMS)
            }.toString()
            val ytmRoot = executeInnerTubePost(
                url = "$YTM_BASE/youtubei/v1/search?prettyPrint=false",
                jsonBody = ytmPayload,
                includeAuth = isSignedIn
            )
            InnerTubeParser.parseSearchSongsResponse(ytmRoot)
                .filter { !it.videoId.isNullOrBlank() }
                .distinctBy { it.videoId }
        }
    }

    /**
     * Searches for alternate playable music-video IDs matching a track whose primary videoId failed
     * (e.g. audio-only Topic track, age/region lock, embed block, or missing video streams).
     */
    suspend fun findAlternateVideoCandidates(
        title: String,
        artist: String,
        originalVideoId: String?,
        durationMs: Long = 0L,
        maxResults: Int = 3
    ): List<HomeShelfItem> = withContext(Dispatchers.IO) {
        val searchQuery = YouTubeVideoSearchHelper.buildAlternateVideoSearchQuery(title, artist)
        if (searchQuery.isBlank()) return@withContext emptyList()
        val raw = withTimeoutOrNull(4_500L) {
            searchVideos(searchQuery).getOrDefault(emptyList())
        }.orEmpty()
        YouTubeVideoSearchHelper.rankAlternateVideoCandidates(
            targetTitle = title,
            targetArtist = artist,
            targetDurationMs = durationMs,
            originalVideoId = originalVideoId,
            candidates = raw,
            maxResults = maxResults
        )
    }

    suspend fun setLikeStatus(videoId: String, liked: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!authCookieStore.authState.value.isSignedIn) return@withContext false
        val action = if (liked) "like/like" else "like/removelike"
        val payload = buildJsonObject {
            putJsonObject("context") { putWebRemixClientContext() }
            putJsonObject("target") { put("videoId", videoId) }
        }.toString()
        runCatching {
            executeInnerTubePost("$YTM_BASE/youtubei/v1/$action?prettyPrint=false", payload, includeAuth = true)
            true
        }.getOrDefault(false)
    }

    suspend fun fetchAccountLabelIfSignedIn(): String? = withContext(Dispatchers.IO) {
        if (!authCookieStore.authState.value.isSignedIn) return@withContext null
        val payload = buildJsonObject {
            putJsonObject("context") { putWebRemixClientContext() }
        }.toString()
        runCatching {
            val root = executeInnerTubePost("$YTM_BASE/youtubei/v1/account/account_menu?prettyPrint=false", payload, includeAuth = true)
            val raw = root.toString()
            val nameMatch = Regex("\"accountName\"\\s*:\\s*\\{\"runs\"\\s*:\\s*\\[\\{\"text\"\\s*:\\s*\"([^\"]{1,60})\"").find(raw)
            nameMatch?.groupValues?.get(1)
        }.getOrNull()
    }

    /**
     * Resilient multi-client audio stream resolver with in-flight request coalescing,
     * working-client affinity, failure cooldowns, and staggered hedged racing of the top 2 fast clients.
     */
    suspend fun resolveAudioStream(
        videoId: String,
        trackTitle: String? = null,
        trackArtist: String? = null,
        trackDurationMs: Long = 0L,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet()
    ): Result<ResolvedAudioStream> {
        val canCoalesce = excludedClients.isEmpty() && excludedUrls.isEmpty()
        if (!canCoalesce) {
            return resolveAudioStreamInternal(
                videoId = videoId,
                trackTitle = trackTitle,
                trackArtist = trackArtist,
                trackDurationMs = trackDurationMs,
                excludedClients = excludedClients,
                excludedUrls = excludedUrls
            )
        }

        val deferred = inFlightResolutions.computeIfAbsent(videoId) {
            resolutionScope.async {
                resolveAudioStreamInternal(
                    videoId = videoId,
                    trackTitle = trackTitle,
                    trackArtist = trackArtist,
                    trackDurationMs = trackDurationMs,
                    excludedClients = emptySet(),
                    excludedUrls = emptySet()
                )
            }
        }
        deferred.invokeOnCompletion { inFlightResolutions.remove(videoId, deferred) }
        return try {
            deferred.await()
        } finally {
            if (deferred.isCompleted) {
                inFlightResolutions.remove(videoId, deferred)
            }
        }
    }

    /**
     * Resilient multi-client video stream resolver for Video Mode.
     * By default (`preferredHeightPx <= 0`), selects the lowest available verified resolution
     * so playback starts almost instantaneously when switching to video.
     * Pass `preferredHeightPx > 0` to target a specific resolution tier (144p through 4K).
     */
    suspend fun resolveVideoStream(
        videoId: String,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet(),
        preferredHeightPx: Int = 0,
        trackTitle: String? = null,
        trackArtist: String? = null,
        trackDurationMs: Long = 0L,
        allowAlternateVideoSearch: Boolean = true
    ): Result<ResolvedAudioStream> {
        val canCoalesce = excludedClients.isEmpty() && excludedUrls.isEmpty()
        if (!canCoalesce) {
            return resolveAudioStreamInternal(
                videoId = videoId,
                trackTitle = trackTitle,
                trackArtist = trackArtist,
                trackDurationMs = trackDurationMs,
                excludedClients = excludedClients,
                excludedUrls = excludedUrls,
                preferVideo = true,
                preferredHeightPx = preferredHeightPx,
                allowAlternateVideoSearch = allowAlternateVideoSearch
            )
        }

        val coalesceKey = if (preferredHeightPx <= 0) videoId else "${videoId}_h$preferredHeightPx"
        val deferred = inFlightVideoResolutions.computeIfAbsent(coalesceKey) {
            resolutionScope.async {
                resolveAudioStreamInternal(
                    videoId = videoId,
                    trackTitle = trackTitle,
                    trackArtist = trackArtist,
                    trackDurationMs = trackDurationMs,
                    excludedClients = emptySet(),
                    excludedUrls = emptySet(),
                    preferVideo = true,
                    preferredHeightPx = preferredHeightPx,
                    allowAlternateVideoSearch = allowAlternateVideoSearch
                )
            }
        }
        deferred.invokeOnCompletion { inFlightVideoResolutions.remove(coalesceKey, deferred) }
        return try {
            deferred.await()
        } finally {
            if (deferred.isCompleted) {
                inFlightVideoResolutions.remove(coalesceKey, deferred)
            }
        }
    }

    /**
     * Fetches all verified playable video resolution options (144p up to 4K + HLS when present),
     * deduplicated per height tier and sorted lowest-resolution first.
     */
    suspend fun fetchPlayableVideoQualities(
        videoId: String,
        trackDurationMs: Long = 0L,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet()
    ): Result<List<VideoQualityOption>> = withContext(Dispatchers.IO) {
        val formatsResult = fetchDownloadFormats(
            videoId = videoId,
            trackDurationMs = trackDurationMs,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls
        )
        formatsResult.fold(
            onSuccess = { list ->
                val videoOptions = list
                    .filter { it.isVideo && it.streamUrl.isNotBlank() && it.streamUrl !in excludedUrls }
                    .map { opt ->
                        VideoQualityOption.fromDownloadFormat(
                            option = opt,
                            expiresAtMs = computeStreamExpiresAtMs(opt.streamUrl, 45 * 60_000L)
                        )
                    }
                val deduped = VideoQualityOption.dedupeByResolutionLowestFirst(videoOptions)
                if (deduped.isNotEmpty()) {
                    Result.success(deduped)
                } else {
                    Result.failure(IllegalStateException("No playable video resolutions available."))
                }
            },
            onFailure = { err ->
                Result.failure(err)
            }
        )
    }

    private fun buildPlayerClientProfiles(isSignedIn: Boolean): Map<String, PlayerClientProfile> {
        val androidVr = PlayerClientProfile(
            clientName = "ANDROID_VR",
            clientId = "28",
            clientVersion = ANDROID_VR_VERSION,
            deviceMake = "Oculus",
            deviceModel = "Quest 3",
            osName = "Android",
            osVersion = "12L",
            androidSdkVersion = 32,
            userAgent = USER_AGENT_ANDROID_VR,
            endpointBase = YT_BASE,
            originUrl = null,
            useAuth = false,
            needsSignatureTimestamp = false,
            sendVisitorData = false
        )
        val ios = PlayerClientProfile(
            clientName = "IOS",
            clientId = "5",
            clientVersion = IOS_VERSION,
            deviceMake = "Apple",
            deviceModel = "iPhone16,2",
            osName = "iPhone",
            osVersion = "18.3.2.22D82",
            androidSdkVersion = null,
            userAgent = USER_AGENT_IOS,
            endpointBase = YT_BASE,
            originUrl = null,
            useAuth = false,
            needsSignatureTimestamp = false,
            sendVisitorData = false
        )
        val android = PlayerClientProfile(
            clientName = "ANDROID",
            clientId = "3",
            clientVersion = ANDROID_VERSION,
            deviceMake = "Google",
            deviceModel = "Pixel 8",
            osName = "Android",
            osVersion = "14",
            androidSdkVersion = 34,
            userAgent = USER_AGENT_ANDROID,
            endpointBase = YT_BASE,
            originUrl = null,
            useAuth = false,
            needsSignatureTimestamp = false,
            sendVisitorData = false
        )
        val webRemix = PlayerClientProfile(
            clientName = "WEB_REMIX",
            clientId = "67",
            clientVersion = WEB_REMIX_VERSION,
            deviceMake = null,
            deviceModel = null,
            osName = null,
            osVersion = null,
            androidSdkVersion = null,
            userAgent = USER_AGENT_WEB,
            endpointBase = YTM_BASE,
            originUrl = YTM_BASE,
            useAuth = isSignedIn,
            needsSignatureTimestamp = true,
            sendVisitorData = true
        )
        val mweb = PlayerClientProfile(
            clientName = "MWEB",
            clientId = "2",
            clientVersion = MWEB_VERSION,
            deviceMake = null,
            deviceModel = null,
            osName = "Android",
            osVersion = "14",
            androidSdkVersion = null,
            userAgent = USER_AGENT_MWEB,
            endpointBase = YT_BASE,
            originUrl = YT_BASE,
            useAuth = isSignedIn,
            needsSignatureTimestamp = true,
            sendVisitorData = true
        )
        val web = PlayerClientProfile(
            clientName = "WEB",
            clientId = "1",
            clientVersion = WEB_VERSION,
            deviceMake = null,
            deviceModel = null,
            osName = null,
            osVersion = null,
            androidSdkVersion = null,
            userAgent = USER_AGENT_WEB,
            endpointBase = YT_BASE,
            originUrl = YT_BASE,
            useAuth = isSignedIn,
            needsSignatureTimestamp = true,
            sendVisitorData = true
        )
        val tvHtml5 = PlayerClientProfile(
            clientName = "TVHTML5",
            clientId = "7",
            clientVersion = TVHTML5_VERSION,
            deviceMake = null,
            deviceModel = "TV",
            osName = null,
            osVersion = null,
            androidSdkVersion = null,
            userAgent = USER_AGENT_TV,
            endpointBase = YT_BASE,
            originUrl = YT_BASE,
            useAuth = isSignedIn,
            needsSignatureTimestamp = true,
            sendVisitorData = true
        )

        val tvSimplyEmbedded = PlayerClientProfile(
            clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientId = "85",
            clientVersion = TVHTML5_SIMPLY_EMBEDDED_VERSION,
            deviceMake = null,
            deviceModel = "TV",
            osName = null,
            osVersion = null,
            androidSdkVersion = null,
            userAgent = USER_AGENT_TV,
            endpointBase = YT_BASE,
            originUrl = YT_BASE,
            useAuth = false,
            needsSignatureTimestamp = true,
            sendVisitorData = false,
            thirdPartyEmbedUrl = "$YT_BASE/"
        )
        val webEmbedded = PlayerClientProfile(
            clientName = "WEB_EMBEDDED_PLAYER",
            clientId = "56",
            clientVersion = WEB_EMBEDDED_VERSION,
            deviceMake = null,
            deviceModel = null,
            osName = null,
            osVersion = null,
            androidSdkVersion = null,
            userAgent = USER_AGENT_WEB,
            endpointBase = YT_BASE,
            originUrl = YT_BASE,
            useAuth = isSignedIn,
            needsSignatureTimestamp = true,
            sendVisitorData = true,
            thirdPartyEmbedUrl = "$YT_BASE/"
        )
        val androidTestSuite = PlayerClientProfile(
            clientName = "ANDROID_TESTSUITE",
            clientId = "30",
            clientVersion = ANDROID_TESTSUITE_VERSION,
            deviceMake = "Google",
            deviceModel = "Pixel 8",
            osName = "Android",
            osVersion = "11",
            androidSdkVersion = 30,
            userAgent = USER_AGENT_ANDROID_TESTSUITE,
            endpointBase = YT_BASE,
            originUrl = null,
            useAuth = false,
            needsSignatureTimestamp = false,
            sendVisitorData = false
        )

        return mapOf(
            "ANDROID_VR" to androidVr,
            "IOS" to ios,
            "ANDROID" to android,
            "ANDROID_TESTSUITE" to androidTestSuite,
            "TVHTML5_SIMPLY_EMBEDDED_PLAYER" to tvSimplyEmbedded,
            "WEB_EMBEDDED_PLAYER" to webEmbedded,
            "WEB_REMIX" to webRemix,
            "MWEB" to mweb,
            "WEB" to web,
            "TVHTML5" to tvHtml5
        )
    }

    suspend fun fetchDownloadFormats(
        videoId: String,
        trackDurationMs: Long = 0L,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet(),
        targetHeightPx: Int = 0,
        preferredContainer: String? = null,
        audioOnly: Boolean = false
    ): Result<List<DownloadFormatOption>> = withContext(Dispatchers.IO) {
        val isSignedIn = authCookieStore.authState.value.isSignedIn
        val profilesByName = buildPlayerClientProfiles(isSignedIn)
        val preferredOrder = if (isSignedIn) {
            listOf(
                "ANDROID_VR",
                "IOS",
                "ANDROID",
                "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                "WEB_EMBEDDED_PLAYER",
                "TVHTML5",
                "MWEB",
                "WEB_REMIX",
                "WEB",
                "ANDROID_TESTSUITE"
            )
        } else {
            listOf(
                "ANDROID_VR",
                "IOS",
                "ANDROID",
                "ANDROID_TESTSUITE",
                "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                "WEB_EMBEDDED_PLAYER",
                "TVHTML5",
                "MWEB",
                "WEB_REMIX",
                "WEB"
            )
        }
        val orderedNames = reorderClientNames(
            baseOrder = preferredOrder,
            preferredClient = if (isSignedIn) preferredAuthVideoClient ?: preferredAuthClient
            else preferredGuestVideoClient ?: preferredGuestClient,
            cooldownUntilMs = videoClientCooldownUntilMs,
            excludedClients = excludedClients,
            nowMs = System.currentTimeMillis()
        )
        val cookieHeader = if (isSignedIn) authCookieStore.getCookieHeader() else null
        var cachedSts: Int? = null

        val rawAudio = mutableListOf<DownloadFormatOption>()
        val rawVideo = mutableListOf<DownloadFormatOption>()
        val verifiedAudio = mutableListOf<DownloadFormatOption>()
        val verifiedVideo = mutableListOf<DownloadFormatOption>()
        var lastError: Throwable? = null

        suspend fun ingestCandidates(candidates: List<DownloadFormatOption>, clientName: String) {
            if (candidates.isEmpty()) return
            val fresh = candidates.filter { it.streamUrl !in excludedUrls }
            if (fresh.isEmpty()) return
            rawAudio.addAll(fresh.filter { !it.isVideo })
            if (!audioOnly) {
                rawVideo.addAll(fresh.filter { it.isVideo })
            }

            val (clientAudio, clientVideo) = pairAndFilterCandidates(
                rawAudio = rawAudio.toList(),
                rawVideo = if (audioOnly) emptyList() else rawVideo.toList(),
                excludedUrls = excludedUrls
            )
            // Verify representative candidates from this client (and cross-client pairs)
            val verifiedAudioUrls = verifiedAudio.mapTo(HashSet()) { it.streamUrl }
            val prioritizedAudio = clientAudio
                .filter { it.streamUrl !in verifiedAudioUrls }
                .sortedWith(
                    compareBy<DownloadFormatOption> {
                        when (it.ext.lowercase(java.util.Locale.US)) {
                            "m4a" -> 0
                            "webm" -> 1
                            "ogg", "opus" -> 2
                            else -> 3
                        }
                    }.thenByDescending { it.bitrateKbps }
                )
                .let { list ->
                    val distinctContainers = list.groupBy { it.ext.lowercase(java.util.Locale.US) }
                        .values
                        .flatMap { group -> group.take(4) }
                    distinctContainers.sortedByDescending { it.bitrateKbps }.take(12)
                }
            val newVideo = if (audioOnly) {
                emptyList()
            } else {
                clientVideo.filter { opt ->
                    verifiedVideo.none { it.streamUrl == opt.streamUrl && it.companionAudioUrl == opt.companionAudioUrl }
                }
            }
            val verifiedFromBatch = verifyDownloadCandidatesParallel(
                audioCandidates = prioritizedAudio,
                videoCandidates = if (audioOnly) emptyList() else prioritizeCandidatesForProbe(newVideo, targetHeightPx, preferredContainer),
                alreadyVerifiedAudio = verifiedAudio,
                alreadyVerifiedVideo = verifiedVideo
            )
            if (verifiedFromBatch.first.isNotEmpty()) {
                verifiedAudio.addAll(verifiedFromBatch.first)
                if (clientName in profilesByName) {
                    videoClientCooldownUntilMs.remove(clientName)
                }
            }
            if (verifiedFromBatch.second.isNotEmpty()) {
                verifiedVideo.addAll(verifiedFromBatch.second)
                if (clientName in profilesByName) {
                    videoClientCooldownUntilMs.remove(clientName)
                    if (isSignedIn) preferredAuthVideoClient = clientName else preferredGuestVideoClient = clientName
                }
            }
        }

        // Try healthy clients in order until we have VERIFIED accessible audio (+ video when requested)
        for (name in orderedNames) {
            val profile = profilesByName[name] ?: continue
            val res = runCatching {
                val sts = if (profile.needsSignatureTimestamp) {
                    cachedSts ?: cipherSolver.getSignatureTimestamp(videoId, cookieHeader)?.also { cachedSts = it }
                } else {
                    null
                }
                val vd = if (profile.sendVisitorData) ensureVisitorData(videoId) else cachedVisitorData
                val root = requestPlayerJson(
                    videoId = videoId,
                    profile = profile,
                    visitorData = vd,
                    signatureTimestamp = sts,
                    poToken = null
                )
                extractDownloadFormatsFromPlayerResponse(
                    videoId = videoId,
                    root = root,
                    clientTag = profile.clientName,
                    cookieHeader = cookieHeader,
                    fallbackDurationMs = trackDurationMs,
                    excludedUrls = excludedUrls,
                    requestUserAgent = profile.userAgent,
                    requestOriginUrl = profile.originUrl
                )
            }
            res.onSuccess { list ->
                ingestCandidates(list, profile.clientName)
            }.onFailure { err ->
                lastError = err
                logger.log("InnerTube", "Format list failed on ${profile.clientName} for $videoId: ${err.message}")
            }

            if (audioOnly) {
                val wantExt = preferredContainer?.trim()?.trimStart('.')?.lowercase(java.util.Locale.US)
                val hasMatchingAudio = if (!wantExt.isNullOrBlank()) {
                    verifiedAudio.any { it.ext.equals(wantExt, ignoreCase = true) || it.container.equals(wantExt, ignoreCase = true) }
                } else {
                    verifiedAudio.isNotEmpty()
                }
                if (hasMatchingAudio) break
                continue
            }

            val wantMp4 = preferredContainer.isNullOrBlank() ||
                preferredContainer.equals("MP4", ignoreCase = true) ||
                preferredContainer.equals("mp4", ignoreCase = true)
            val hasTargetVideo = if (targetHeightPx > 0) {
                verifiedVideo.any { opt ->
                    opt.heightPx == targetHeightPx && (!wantMp4 || isAvcOrProgressiveMp4(opt))
                }
            } else {
                val mp4Videos = verifiedVideo.filter { isAvcOrProgressiveMp4(it) }
                val distinctMp4Heights = mp4Videos.map { it.heightPx }.distinct().size
                val hasWebmVideo = verifiedVideo.any { it.ext.equals("webm", ignoreCase = true) }
                mp4Videos.any { it.heightPx >= 1440 } && distinctMp4Heights >= 6 ||
                    (mp4Videos.any { it.heightPx >= 1080 } && distinctMp4Heights >= 5 && hasWebmVideo)
            }
            if (verifiedAudio.isNotEmpty() && hasTargetVideo) {
                break
            }
        }

        // Watch HTML fallback if InnerTube clients lacked verified audio or target/HD MP4 video
        val wantMp4Fallback = preferredContainer.isNullOrBlank() ||
            preferredContainer.equals("MP4", ignoreCase = true) ||
            preferredContainer.equals("mp4", ignoreCase = true)
        val needsMoreVideo = if (audioOnly) {
            false
        } else if (targetHeightPx > 0) {
            verifiedVideo.none { opt -> opt.heightPx == targetHeightPx && (!wantMp4Fallback || isAvcOrProgressiveMp4(opt)) }
        } else {
            verifiedVideo.filter { isAvcOrProgressiveMp4(it) }.maxOfOrNull { it.heightPx }.let { (it ?: 0) < 720 }
        }
        if (verifiedAudio.isEmpty() || needsMoreVideo) {
            val watchFormats = withTimeoutOrNull(7_000L) {
                fetchWatchHtmlDownloadFormats(
                    videoId = videoId,
                    includeAuth = isSignedIn,
                    cookieHeader = cookieHeader,
                    fallbackDurationMs = trackDurationMs,
                    excludedClients = excludedClients,
                    excludedUrls = excludedUrls
                )
            }.orEmpty()
            if (watchFormats.isNotEmpty()) {
                ingestCandidates(watchFormats, "WATCH-HTML")
            }
        }

        // Fallback to Piped/Invidious if still missing verified audio or high-res/target MP4 video
        val stillNeedsMoreVideo = if (audioOnly) {
            false
        } else if (targetHeightPx > 0) {
            verifiedVideo.none { opt -> opt.heightPx == targetHeightPx && (!wantMp4Fallback || isAvcOrProgressiveMp4(opt)) }
        } else {
            verifiedVideo.filter { isAvcOrProgressiveMp4(it) }.maxOfOrNull { it.heightPx }.let { (it ?: 0) < 720 }
        }
        if (verifiedAudio.isEmpty() || stillNeedsMoreVideo) {
            val fallbackFormats = withTimeoutOrNull(6_500L) {
                fetchPublicDownloadFormats(videoId, trackDurationMs)
            }.orEmpty()
            if (fallbackFormats.isNotEmpty()) {
                ingestCandidates(fallbackFormats, "PUBLIC")
            }
        }

        // Final cross-client pairing pass: if we have verified audio + raw video-only streams that
        // weren't paired within their own client, try pairing them now with verified audio.
        if (!audioOnly && verifiedAudio.isNotEmpty() && rawVideo.isNotEmpty()) {
            val alreadyKeys = verifiedVideo.mapTo(HashSet()) { "${it.heightPx}_${it.ext}_${it.streamUrl}" }
            val extraPaired = buildCrossClientVideoPairs(verifiedAudio, rawVideo, excludedUrls)
                .filter { "${it.heightPx}_${it.ext}_${it.streamUrl}" !in alreadyKeys }
            if (extraPaired.isNotEmpty()) {
                val extraVerified = verifyDownloadCandidatesParallel(
                    audioCandidates = emptyList(),
                    videoCandidates = prioritizeCandidatesForProbe(extraPaired, targetHeightPx, preferredContainer),
                    alreadyVerifiedAudio = verifiedAudio,
                    alreadyVerifiedVideo = verifiedVideo
                )
                verifiedVideo.addAll(extraVerified.second)
            }
        }

        val combined = dedupeAndSortDownloadFormats(verifiedAudio + verifiedVideo)
        if (combined.isNotEmpty()) {
            Result.success(combined)
        } else {
            Result.failure(IllegalStateException(formatFriendlyStreamError(lastError, preferVideo = !audioOnly)))
        }
    }

    suspend fun fetchDownloadAudioRetryCandidates(
        videoId: String,
        preferredContainer: String? = null,
        preferredBitrateKbps: Int = 0,
        trackDurationMs: Long = 0L,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet()
    ): List<DownloadFormatOption> = withContext(Dispatchers.IO) {
        val formats = fetchDownloadFormats(
            videoId = videoId,
            trackDurationMs = trackDurationMs,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls,
            preferredContainer = preferredContainer,
            audioOnly = true
        ).getOrElse { return@withContext emptyList() }

        val audioOnly = formats.filter { !it.isVideo && it.streamUrl !in excludedUrls }
        if (audioOnly.isEmpty()) return@withContext emptyList()

        rankAudioRetryCandidates(
            candidates = audioOnly,
            preferredContainer = preferredContainer,
            preferredBitrateKbps = preferredBitrateKbps
        )
    }

    suspend fun fetchDownloadVideoRetryCandidates(
        videoId: String,
        targetHeightPx: Int,
        preferredContainer: String? = null,
        trackDurationMs: Long = 0L,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet()
    ): List<DownloadFormatOption> = withContext(Dispatchers.IO) {
        val formats = fetchDownloadFormats(
            videoId = videoId,
            trackDurationMs = trackDurationMs,
            excludedClients = excludedClients,
            excludedUrls = excludedUrls,
            targetHeightPx = targetHeightPx,
            preferredContainer = preferredContainer
        ).getOrElse { return@withContext emptyList() }

        val videoOnly = formats.filter { it.isVideo && it.streamUrl !in excludedUrls }
        if (videoOnly.isEmpty()) return@withContext emptyList()

        rankVideoRetryCandidates(
            candidates = videoOnly,
            targetHeightPx = targetHeightPx,
            preferredContainer = preferredContainer
        )
    }

    private suspend fun resolveAudioStreamInternal(
        videoId: String,
        trackTitle: String?,
        trackArtist: String?,
        trackDurationMs: Long,
        excludedClients: Set<String>,
        excludedUrls: Set<String>,
        preferVideo: Boolean = false,
        preferredHeightPx: Int = 0,
        allowAlternateVideoSearch: Boolean = true
    ): Result<ResolvedAudioStream> = withContext(Dispatchers.IO) {
        val isSignedIn = authCookieStore.authState.value.isSignedIn
        val profilesByName = buildPlayerClientProfiles(isSignedIn)
        val baseOrder = when {
            preferVideo && isSignedIn -> listOf(
                "ANDROID_VR",
                "IOS",
                "ANDROID",
                "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                "WEB_EMBEDDED_PLAYER",
                "TVHTML5",
                "WEB_REMIX",
                "MWEB",
                "WEB",
                "ANDROID_TESTSUITE"
            )
            preferVideo -> listOf(
                "ANDROID_VR",
                "IOS",
                "ANDROID",
                "ANDROID_TESTSUITE",
                "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
                "WEB_EMBEDDED_PLAYER",
                "TVHTML5",
                "MWEB",
                "WEB_REMIX",
                "WEB"
            )
            isSignedIn -> listOf("ANDROID_VR", "IOS", "ANDROID", "TVHTML5", "WEB_REMIX", "MWEB", "WEB")
            else -> listOf("ANDROID_VR", "IOS", "ANDROID", "TVHTML5_SIMPLY_EMBEDDED_PLAYER", "TVHTML5", "MWEB", "WEB_REMIX", "WEB")
        }

        val cooldownMap = if (preferVideo) videoClientCooldownUntilMs else clientCooldownUntilMs
        val nowMs = System.currentTimeMillis()
        val orderedNames = reorderClientNames(
            baseOrder = baseOrder,
            preferredClient = when {
                preferVideo && isSignedIn -> preferredAuthVideoClient
                preferVideo -> preferredGuestVideoClient
                isSignedIn -> preferredAuthClient
                else -> preferredGuestClient
            },
            cooldownUntilMs = cooldownMap,
            excludedClients = excludedClients,
            nowMs = nowMs
        )
        val clientProfiles = orderedNames.mapNotNull { profilesByName[it] }

        var lastError: Throwable? = null
        var cachedSts: Int? = null
        val cookieHeader = if (isSignedIn) authCookieStore.getCookieHeader() else null
        val crossClientVideoPool = if (preferVideo) CrossClientVideoPool() else null

        suspend fun attemptProfile(profile: PlayerClientProfile): Result<ResolvedAudioStream> {
            val sts = if (profile.needsSignatureTimestamp) {
                cachedSts ?: cipherSolver.getSignatureTimestamp(videoId, cookieHeader)?.also { cachedSts = it }
            } else {
                null
            }
            val vd = if (profile.sendVisitorData) ensureVisitorData(videoId) else cachedVisitorData
            return runCatching {
                requestPlayerStream(
                    videoId = videoId,
                    profile = profile,
                    visitorData = vd,
                    signatureTimestamp = sts,
                    poToken = null,
                    cookieHeader = cookieHeader,
                    excludedClients = excludedClients,
                    excludedUrls = excludedUrls,
                    preferVideo = preferVideo,
                    preferredHeightPx = preferredHeightPx,
                    crossClientVideoPool = crossClientVideoPool
                )
            }
        }

        fun onProfileSuccess(profile: PlayerClientProfile, resolved: ResolvedAudioStream) {
            val baseClient = resolved.clientUsed.substringBefore('-')
            cooldownMap.remove(profile.clientName)
            cooldownMap.remove(baseClient)
            if (baseClient in profilesByName) {
                when {
                    preferVideo && isSignedIn -> preferredAuthVideoClient = baseClient
                    preferVideo -> preferredGuestVideoClient = baseClient
                    isSignedIn -> preferredAuthClient = baseClient
                    else -> preferredGuestClient = baseClient
                }
            }
            logger.log("InnerTube", "Resolved $videoId via ${resolved.clientUsed} (${resolved.codec.label})")
        }

        fun onProfileFailure(profile: PlayerClientProfile, err: Throwable) {
            lastError = err
            val msg = err.message.orEmpty()
            val shouldCooldown = if (preferVideo) {
                msg.contains("HTTP 403") || msg.contains("HTTP 400")
            } else {
                isBotCheckError(msg) || msg.contains("HTTP 403") || msg.contains("HTTP 400") || msg.contains("Playability")
            }
            if (shouldCooldown) {
                cooldownMap[profile.clientName] = System.currentTimeMillis() + CLIENT_COOLDOWN_MS
            }
            logger.log("InnerTube", "${profile.clientName} failed for $videoId: $msg")
        }

        suspend fun resolveDirectStream(): ResolvedAudioStream? {
            val healthyTop2 = clientProfiles.take(2).filter {
                (cooldownMap[it.clientName] ?: 0L) <= nowMs
            }
            val remainingProfiles = if (healthyTop2.size >= 2) {
                val firstProfile = clientProfiles[0]
                val secondProfile = clientProfiles[1]
                val hedgedWinner = coroutineScope {
                    val winner = CompletableDeferred<ResolvedAudioStream?>()
                    val firstFailed = CompletableDeferred<Unit>()
                    val job1 = launch {
                        val res = attemptProfile(firstProfile)
                        val resolved = res.getOrNull()
                        if (resolved != null) {
                            if (winner.complete(resolved)) {
                                onProfileSuccess(firstProfile, resolved)
                            }
                        } else {
                            res.exceptionOrNull()?.let { onProfileFailure(firstProfile, it) }
                            firstFailed.complete(Unit)
                        }
                    }
                    val job2 = launch {
                        withTimeoutOrNull(HEDGED_REQUEST_DELAY_MS) { firstFailed.await() }
                        if (!winner.isCompleted) {
                            val res = attemptProfile(secondProfile)
                            val resolved = res.getOrNull()
                            if (resolved != null) {
                                if (winner.complete(resolved)) {
                                    onProfileSuccess(secondProfile, resolved)
                                }
                            } else {
                                res.exceptionOrNull()?.let { onProfileFailure(secondProfile, it) }
                            }
                        }
                    }
                    val completionGuard = launch {
                        job1.join()
                        job2.join()
                        winner.complete(null)
                    }
                    val hit = winner.await()
                    completionGuard.cancel()
                    job1.cancel()
                    job2.cancel()
                    hit
                }
                if (hedgedWinner != null) {
                    return hedgedWinner
                }
                clientProfiles.drop(2)
            } else {
                clientProfiles
            }

            if (remainingProfiles.isNotEmpty()) {
                val waveWinner = coroutineScope {
                    val winner = CompletableDeferred<ResolvedAudioStream?>()
                    val gate = Semaphore(2)
                    val jobs = remainingProfiles.mapIndexed { idx, profile ->
                        launch {
                            if (idx > 0) delay(idx * REMAINING_PROFILE_STAGGER_MS)
                            if (winner.isCompleted) return@launch
                            gate.withPermit {
                                if (winner.isCompleted) return@withPermit
                                val res = attemptProfile(profile)
                                val resolved = res.getOrNull()
                                if (resolved != null) {
                                    if (winner.complete(resolved)) {
                                        onProfileSuccess(profile, resolved)
                                    }
                                } else {
                                    res.exceptionOrNull()?.let { onProfileFailure(profile, it) }
                                }
                            }
                        }
                    }
                    val guard = launch {
                        jobs.forEach { it.join() }
                        winner.complete(null)
                    }
                    val hit = winner.await()
                    guard.cancel()
                    jobs.forEach { it.cancel() }
                    hit
                }
                if (waveWinner != null) {
                    return waveWinner
                }
            }

            // Cross-client adaptive video+audio pairing: if Client A returned video-only and Client B returned
            // audio-only, pair them so playback succeeds instead of discarding both.
            if (preferVideo && crossClientVideoPool != null &&
                crossClientVideoPool.videoCandidates.isNotEmpty() &&
                crossClientVideoPool.audioCandidates.isNotEmpty()
            ) {
                val crossPaired = tryPairCrossClientVideoStream(
                    pool = crossClientVideoPool,
                    preferredHeightPx = preferredHeightPx,
                    excludedUrls = excludedUrls
                )
                if (crossPaired != null) {
                    logger.log("InnerTube", "Resolved video $videoId via cross-client ${crossPaired.clientUsed} (${crossPaired.qualityLabel})")
                    return crossPaired
                }
            }

            // Log and refresh stale player JS config once per cooldown window if Rhino cipher deciphering errored
            cipherSolver.lastRuntimeError?.let { runtimeErr ->
                logger.log("CipherSolver", "Runtime issue on $videoId: $runtimeErr")
                val now = System.currentTimeMillis()
                if (now - lastCipherInvalidateAtMs > CIPHER_INVALIDATE_COOLDOWN_MS) {
                    lastCipherInvalidateAtMs = now
                    cipherSolver.invalidatePlayerConfig(clearDiskCache = true)
                }
            }

            // Pure-HTTP Watch HTML fallback (avoids headless WebView / Chromium renderer processes)
            val watchPageResult = runCatching {
                resolveViaWatchHtmlFallback(
                    videoId = videoId,
                    includeAuth = isSignedIn,
                    cookieHeader = cookieHeader,
                    excludedClients = excludedClients,
                    excludedUrls = excludedUrls,
                    preferVideo = preferVideo,
                    preferredHeightPx = preferredHeightPx
                )
            }.getOrNull()
            if (watchPageResult != null) {
                logger.log("InnerTube", "Resolved $videoId via Watch-HTML (${if (preferVideo) "video" else watchPageResult.codec.label})")
                return watchPageResult
            }

            // Parallel Piped/Invidious (+ Open-Catalog audio-only fallback when not requesting video)
            val fallbackStream = coroutineScope {
                val publicDeferred = async {
                    runCatching {
                        resolveViaPublicFallbacks(
                            videoId = videoId,
                            timeoutMs = if (preferVideo) 6_500L else 2_500L,
                            excludedClients = excludedClients,
                            excludedUrls = excludedUrls,
                            preferVideo = preferVideo,
                            preferredHeightPx = preferredHeightPx
                        )
                    }.getOrNull()
                }
                if (preferVideo) {
                    publicDeferred.await()
                } else {
                    val openDeferred = async {
                        runCatching {
                            openAudioFallbackResolver.resolve(
                                videoId = videoId,
                                trackTitle = trackTitle,
                                trackArtist = trackArtist,
                                trackDurationMs = trackDurationMs,
                                excludedUrls = excludedUrls
                            )
                        }.getOrNull()
                    }
                    publicDeferred.await()?.also {
                        openDeferred.cancel()
                    } ?: openDeferred.await()
                }
            }
            if (fallbackStream != null) {
                return fallbackStream
            }
            return null
        }

        val primary = resolveDirectStream()
        if (primary != null) {
            // YouTube Music "Art Tracks" return valid 1:1 square videos that are actually a static
            // album cover. When switching to Video Mode, look for the real widescreen official video.
            if (preferVideo && allowAlternateVideoSearch && !trackTitle.isNullOrBlank() &&
                YouTubeVideoSearchHelper.isLikelySquareArtTrackVideo(primary.widthPx, primary.heightPx)
            ) {
                logger.log(
                    "InnerTube",
                    "Detected square Art Track video (${primary.widthPx}x${primary.heightPx}) for $videoId; searching for widescreen music video"
                )
                val alternates = findAlternateVideoCandidates(
                    title = trackTitle,
                    artist = trackArtist.orEmpty(),
                    originalVideoId = videoId,
                    durationMs = trackDurationMs,
                    maxResults = 4
                )
                for (alt in alternates) {
                    val altId = alt.videoId ?: continue
                    val altRes = resolveAudioStreamInternal(
                        videoId = altId,
                        trackTitle = null,
                        trackArtist = null,
                        trackDurationMs = trackDurationMs,
                        excludedClients = emptySet(),
                        excludedUrls = excludedUrls,
                        preferVideo = true,
                        preferredHeightPx = preferredHeightPx,
                        allowAlternateVideoSearch = false
                    ).getOrNull() ?: continue
                    if (!YouTubeVideoSearchHelper.isLikelySquareArtTrackVideo(altRes.widthPx, altRes.heightPx)) {
                        val tagged = altRes.copy(resolvedVideoId = altId)
                        logger.log(
                            "InnerTube",
                            "Switched Art Track $videoId -> official video $altId (${tagged.widthPx}x${tagged.heightPx}) via ${tagged.clientUsed}"
                        )
                        return@withContext Result.success(tagged)
                    }
                }
            }
            return@withContext Result.success(primary)
        }

        // Alternate Music Video search fallback: if the original videoId (often an audio-only Topic track
        // or age/embed-restricted clip) failed on all extractors, search YouTube for a matching playable video.
        if (preferVideo && allowAlternateVideoSearch && !trackTitle.isNullOrBlank()) {
            val alternates = findAlternateVideoCandidates(
                title = trackTitle,
                artist = trackArtist.orEmpty(),
                originalVideoId = videoId,
                durationMs = trackDurationMs,
                maxResults = 3
            )
            for (alt in alternates) {
                val altId = alt.videoId ?: continue
                logger.log("InnerTube", "Trying alternate music video $altId ('${alt.title}') for failed $videoId")
                val altRes = resolveAudioStreamInternal(
                    videoId = altId,
                    trackTitle = null,
                    trackArtist = null,
                    trackDurationMs = trackDurationMs,
                    excludedClients = emptySet(),
                    excludedUrls = excludedUrls,
                    preferVideo = true,
                    preferredHeightPx = preferredHeightPx,
                    allowAlternateVideoSearch = false
                ).getOrNull()
                if (altRes != null) {
                    val tagged = altRes.copy(resolvedVideoId = altId)
                    logger.log("InnerTube", "Resolved alternate music video $altId for $videoId via ${tagged.clientUsed}")
                    return@withContext Result.success(tagged)
                }
            }
        }

        val cleanMessage = formatFriendlyStreamError(lastError, preferVideo = preferVideo)
        val finalErr = IllegalStateException(cleanMessage)
        logger.log("InnerTube", "${if (preferVideo) "Video" else "Stream"} resolution failed for $videoId: ${lastError?.message ?: finalErr.message}")
        Result.failure(finalErr)
    }

    private fun requestPlayerJson(
        videoId: String,
        profile: PlayerClientProfile,
        visitorData: String?,
        signatureTimestamp: Int?,
        poToken: String?
    ): JsonObject {
        val payload = buildJsonObject {
            putJsonObject("context") {
                putJsonObject("client") {
                    put("clientName", profile.clientName)
                    put("clientVersion", profile.clientVersion)
                    profile.deviceMake?.let { put("deviceMake", it) }
                    profile.deviceModel?.let { put("deviceModel", it) }
                    profile.osName?.let { put("osName", it) }
                    profile.osVersion?.let { put("osVersion", it) }
                    profile.androidSdkVersion?.let { put("androidSdkVersion", it) }
                    if (profile.sendVisitorData && !visitorData.isNullOrBlank()) {
                        put("visitorData", visitorData)
                    }
                    put("hl", "en")
                    put("gl", "US")
                }
                profile.thirdPartyEmbedUrl?.let { embedUrl ->
                    putJsonObject("thirdParty") {
                        put("embedUrl", embedUrl)
                    }
                }
            }
            if (!poToken.isNullOrBlank()) {
                putJsonObject("serviceIntegrityDimensions") {
                    put("poToken", poToken)
                }
            }
            if (profile.needsSignatureTimestamp && signatureTimestamp != null) {
                putJsonObject("playbackContext") {
                    putJsonObject("contentPlaybackContext") {
                        put("signatureTimestamp", signatureTimestamp)
                        put("html5Preference", "HTML5_PREF_WANTS")
                    }
                }
            }
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyCheckOk", true)
        }.toString()

        return executeInnerTubePost(
            url = "${profile.endpointBase}/youtubei/v1/player?prettyPrint=false",
            jsonBody = payload,
            includeAuth = profile.useAuth,
            userAgent = profile.userAgent,
            clientNameHeader = profile.clientId,
            clientVersionHeader = profile.clientVersion,
            originUrl = profile.originUrl,
            visitorData = if (profile.sendVisitorData) visitorData else null
        )
    }

    private suspend fun requestPlayerStream(
        videoId: String,
        profile: PlayerClientProfile,
        visitorData: String?,
        signatureTimestamp: Int?,
        poToken: String?,
        cookieHeader: String? = null,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet(),
        preferVideo: Boolean = false,
        preferredHeightPx: Int = 0,
        crossClientVideoPool: CrossClientVideoPool? = null
    ): ResolvedAudioStream {
        val root = requestPlayerJson(
            videoId = videoId,
            profile = profile,
            visitorData = visitorData,
            signatureTimestamp = signatureTimestamp,
            poToken = poToken
        )

        return if (preferVideo) {
            extractVideoStreamFromPlayerResponse(
                videoId = videoId,
                root = root,
                clientTag = profile.clientName,
                userAgent = profile.userAgent,
                originUrl = profile.originUrl,
                poToken = poToken,
                cookieHeader = cookieHeader,
                excludedClients = excludedClients,
                excludedUrls = excludedUrls,
                preferredHeightPx = preferredHeightPx,
                crossClientVideoPool = crossClientVideoPool
            )
        } else {
            extractStreamFromPlayerResponse(
                videoId = videoId,
                root = root,
                clientTag = profile.clientName,
                userAgent = profile.userAgent,
                originUrl = profile.originUrl,
                poToken = poToken,
                cookieHeader = cookieHeader,
                excludedClients = excludedClients,
                excludedUrls = excludedUrls
            )
        }
    }

    private suspend fun extractDownloadFormatsFromPlayerResponse(
        videoId: String,
        root: JsonObject,
        clientTag: String,
        cookieHeader: String?,
        fallbackDurationMs: Long,
        excludedUrls: Set<String> = emptySet(),
        requestUserAgent: String? = null,
        requestOriginUrl: String? = null
    ): List<DownloadFormatOption> {
        val playability = root["playabilityStatus"] as? JsonObject
        val status = playability?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != null && status != "OK" && status != "LIVE_STREAM_OFFLINE") {
            val reason = playability["reason"]?.jsonPrimitive?.contentOrNull ?: status
            error("Playability $status: $reason")
        }

        val streamingData = root["streamingData"] as? JsonObject ?: error("Missing streamingData")
        val adaptive = (streamingData["adaptiveFormats"] as? JsonArray)?.toList().orEmpty()
        val progressive = (streamingData["formats"] as? JsonArray)?.toList().orEmpty()
        val results = mutableListOf<DownloadFormatOption>()

        fun registerHeaders(url: String) {
            val ua = requestUserAgent?.takeIf { it.isNotBlank() } ?: userAgentForStreamUrl(url)
            val origin = if (requestUserAgent != null) requestOriginUrl else originForStreamUrl(url)
            StreamRequestHeadersRegistry.register(url, ua, origin)
        }

        suspend fun resolveUrl(fmt: JsonObject): String? {
            val rawUrl = fmt["url"]?.jsonPrimitive?.contentOrNull
            val rawCipher = fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull
                ?: fmt["cipher"]?.jsonPrimitive?.contentOrNull
            if (rawUrl.isNullOrBlank() && rawCipher.isNullOrBlank()) return null
            val deciphered = cipherSolver.decipherFormatUrl(
                rawUrl = rawUrl,
                rawCipher = rawCipher,
                sampleVideoId = videoId,
                cookieHeader = cookieHeader,
                allowSlowBootstrap = true
            ) ?: return null
            return deciphered.takeIf { it.startsWith("https://") && !isHlsStreamUrl(it) && it !in excludedUrls }
                ?.also { registerHeaders(it) }
        }

        fun estimateBytes(fmt: JsonObject, bitrateBps: Long): Long {
            val cl = fmt["contentLength"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: fmt["contentLength"]?.jsonPrimitive?.longOrNull
            if (cl != null && cl > 0L) return cl
            val durMs = fmt["approxDurationMs"]?.jsonPrimitive?.contentOrNull?.toLongOrNull()
                ?: fallbackDurationMs
            return if (durMs > 0L && bitrateBps > 0L) {
                (bitrateBps * durMs) / 8_000L
            } else {
                -1L
            }
        }

        fun resolveVideoDimensions(fmt: JsonObject, qualityLabel: String): Pair<Int, Int> {
            val rawW = fmt["width"]?.jsonPrimitive?.intOrNull ?: 0
            val rawH = fmt["height"]?.jsonPrimitive?.intOrNull ?: 0
            val labelH = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
                .find(qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val canonicalH = when {
                rawW > 0 && rawH > 0 ->
                    com.example.data.repository.DownloadManager.canonicalVideoTierHeight(rawW, rawH)
                labelH > 0 -> labelH
                rawH > 0 -> rawH
                else -> 0
            }
            return rawW to canonicalH
        }

        // 1. Audio-only adaptive & progressive formats
        for (raw in (adaptive + progressive).mapNotNull { it as? JsonObject }) {
            val fullMime = raw["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val baseMime = fullMime.substringBefore(';').trim().lowercase(java.util.Locale.US)
            if (!baseMime.startsWith("audio/")) continue
            val url = resolveUrl(raw) ?: continue
            val itag = raw["itag"]?.jsonPrimitive?.intOrNull ?: 0
            val avgBr = raw["averageBitrate"]?.jsonPrimitive?.longOrNull ?: 0L
            val maxBr = raw["bitrate"]?.jsonPrimitive?.longOrNull ?: 0L
            val effectiveBrBps = if (avgBr > 0L) avgBr else maxBr
            val bitrateKbps = (effectiveBrBps / 1000L).toInt().coerceAtLeast(32)
            val isOpus = fullMime.contains("opus", ignoreCase = true) || itag in setOf(249, 250, 251)
            val isWebm = baseMime.contains("webm")
            val isOgg = baseMime.contains("ogg")
            val (ext, container, codec, mimeOut, codecLabel) = when {
                isWebm -> AudioFormatSpec(
                    ext = if (isOpus) "opus" else "webm",
                    container = if (isOpus) "OPUS" else "WEBM",
                    codec = if (isOpus) AudioCodec.OPUS else AudioCodec.WEBM,
                    mimeType = if (isOpus) "audio/ogg" else "audio/webm",
                    codecLabel = if (isOpus) "Opus" else "WebM"
                )
                isOgg -> AudioFormatSpec(
                    ext = if (isOpus) "opus" else "ogg",
                    container = if (isOpus) "OPUS" else "OGG",
                    codec = AudioCodec.OPUS,
                    mimeType = "audio/ogg",
                    codecLabel = if (isOpus) "Opus" else "Vorbis"
                )
                baseMime.contains("flac") -> AudioFormatSpec("flac", "FLAC", AudioCodec.FLAC, "audio/flac", "FLAC")
                baseMime.contains("mp3") || baseMime.contains("mpeg") -> AudioFormatSpec("mp3", "MP3", AudioCodec.MP3, "audio/mpeg", "MP3")
                else -> AudioFormatSpec("m4a", "M4A", AudioCodec.M4A, "audio/mp4", "AAC")
            }
            val sizeBytes = estimateBytes(raw, effectiveBrBps)
            val label = "${bitrateKbps}K"
            results.add(
                DownloadFormatOption(
                    id = "audio_${container.lowercase(java.util.Locale.US)}_${bitrateKbps}_${itag}",
                    isVideo = false,
                    label = label,
                    container = container,
                    bitrateKbps = bitrateKbps,
                    heightPx = 0,
                    mimeType = mimeOut,
                    ext = ext,
                    estimatedSizeBytes = sizeBytes,
                    streamUrl = url,
                    codec = codec,
                    clientUsed = clientTag,
                    codecLabel = codecLabel
                )
            )
        }

        // 2. Muxed progressive video+audio formats (guaranteeing audio is included)
        for (raw in progressive.mapNotNull { it as? JsonObject }) {
            val fullMime = raw["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val baseMime = fullMime.substringBefore(';').trim().lowercase(java.util.Locale.US)
            val itag = raw["itag"]?.jsonPrimitive?.intOrNull
            if (!isMuxedVideoFormat(itag, fullMime)) continue
            val url = resolveUrl(raw) ?: continue
            val qualityLabel = raw["qualityLabel"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val (width, height) = resolveVideoDimensions(raw, qualityLabel)
            val avgBr = raw["averageBitrate"]?.jsonPrimitive?.longOrNull ?: 0L
            val maxBr = raw["bitrate"]?.jsonPrimitive?.longOrNull ?: 0L
            val effectiveBrBps = if (avgBr > 0L) avgBr else maxBr
            val bitrateKbps = (effectiveBrBps / 1000L).toInt().coerceAtLeast(128)
            val isWebm = baseMime.contains("webm")
            val ext = if (isWebm) "webm" else "mp4"
            val container = if (isWebm) "WebM" else "MP4"
            val mimeOut = if (isWebm) "video/webm" else "video/mp4"
            val sizeBytes = estimateBytes(raw, effectiveBrBps)
            val label = DownloadFormatOption.videoQualityLabel(height, qualityLabel)
            val codecLabel = when {
                fullMime.contains("avc", ignoreCase = true) -> "H.264"
                fullMime.contains("vp9", ignoreCase = true) || fullMime.contains("vp09", ignoreCase = true) -> "VP9"
                fullMime.contains("vp8", ignoreCase = true) -> "VP8"
                isWebm -> "VP9"
                else -> "H.264"
            }
            results.add(
                DownloadFormatOption(
                    id = "video_${ext}_${height.takeIf { it > 0 } ?: bitrateKbps}_${itag ?: 0}",
                    isVideo = true,
                    label = label,
                    container = container,
                    bitrateKbps = bitrateKbps,
                    heightPx = height,
                    mimeType = mimeOut,
                    ext = ext,
                    estimatedSizeBytes = sizeBytes,
                    streamUrl = url,
                    codec = if (isWebm) AudioCodec.WEBM else AudioCodec.M4A,
                    clientUsed = clientTag,
                    widthPx = width,
                    codecLabel = codecLabel
                )
            )
        }

        // 3. Adaptive high-resolution video-only formats (144p through 2K/4K)
        // paired with a resolution-appropriate container-compatible companion audio stream for native MediaMuxer muxing.
        val audioCandidates = results.filter { !it.isVideo && it.streamUrl.startsWith("https://") }

        for (raw in adaptive.mapNotNull { it as? JsonObject }) {
            val fullMime = raw["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val baseMime = fullMime.substringBefore(';').trim().lowercase(java.util.Locale.US)
            if (!baseMime.startsWith("video/")) continue
            val qualityLabel = raw["qualityLabel"]?.jsonPrimitive?.contentOrNull.orEmpty()
            val (width, height) = resolveVideoDimensions(raw, qualityLabel)
            if (height < 144) continue
            val itag = raw["itag"]?.jsonPrimitive?.intOrNull ?: 0
            val lowerMime = fullMime.lowercase(java.util.Locale.US)
            val isAvc = lowerMime.contains("avc1") || lowerMime.contains("avc")
            val isHevc = lowerMime.contains("hev1") || lowerMime.contains("hvc1") || lowerMime.contains("hevc")
            val isVp9 = lowerMime.contains("vp9") || lowerMime.contains("vp09") || lowerMime.contains("vp8")
            val isAv1 = lowerMime.contains("av01")
            val isWebm = baseMime.contains("webm")
            // Skip AV1 streams and VP9-in-MP4 streams because Android MediaMuxer cannot reliably mux them into MP4.
            if (isAv1 && !isAvc && !isHevc && !isVp9) continue
            if (!isWebm && !isAvc && !isHevc) continue
            if (isWebm && !isVp9) continue

            val ext = if (isWebm) "webm" else "mp4"
            val companionAudio = selectCompanionAudioForHeight(audioCandidates, ext, height)
            val url = resolveUrl(raw) ?: continue
            val avgBr = raw["averageBitrate"]?.jsonPrimitive?.longOrNull ?: 0L
            val maxBr = raw["bitrate"]?.jsonPrimitive?.longOrNull ?: 0L
            val effectiveBrBps = if (avgBr > 0L) avgBr else maxBr
            val videoBitrateKbps = (effectiveBrBps / 1000L).toInt().coerceAtLeast(180)
            val videoBytes = estimateBytes(raw, effectiveBrBps)
            val compAudioBytes = companionAudio?.estimatedSizeBytes ?: -1L
            val combinedBytes = if (companionAudio != null && videoBytes > 0L && compAudioBytes > 0L) {
                videoBytes + compAudioBytes
            } else {
                videoBytes
            }
            val container = if (isWebm) "WebM" else "MP4"
            val mimeOut = if (isWebm) "video/webm" else "video/mp4"
            val codecTag = when {
                isAvc -> "avc"
                isHevc -> "hevc"
                isVp9 -> "vp9"
                else -> "vid"
            }
            val codecLabel = when {
                isAvc -> "H.264"
                isHevc -> "HEVC"
                lowerMime.contains("vp8") -> "VP8"
                isVp9 -> "VP9"
                else -> ""
            }
            val label = DownloadFormatOption.videoQualityLabel(height, qualityLabel)
            results.add(
                DownloadFormatOption(
                    id = "video_adapt_${ext}_${codecTag}_${height}_$itag",
                    isVideo = true,
                    label = label,
                    container = container,
                    bitrateKbps = videoBitrateKbps + (companionAudio?.bitrateKbps ?: 0),
                    heightPx = height,
                    mimeType = mimeOut,
                    ext = ext,
                    estimatedSizeBytes = combinedBytes,
                    streamUrl = url,
                    codec = if (isWebm) AudioCodec.WEBM else AudioCodec.M4A,
                    clientUsed = clientTag,
                    companionAudioUrl = companionAudio?.streamUrl.orEmpty(),
                    companionAudioMimeType = companionAudio?.mimeType.orEmpty(),
                    companionAudioBitrateKbps = companionAudio?.bitrateKbps ?: 0,
                    isAdaptiveVideo = true,
                    widthPx = width,
                    codecLabel = codecLabel,
                    videoOnlyBytes = videoBytes,
                    companionAudioBytes = compAudioBytes
                )
            )
        }

        return results
    }

    private data class AudioFormatSpec(
        val ext: String,
        val container: String,
        val codec: AudioCodec,
        val mimeType: String,
        val codecLabel: String
    )

    private suspend fun fetchWatchHtmlDownloadFormats(
        videoId: String,
        includeAuth: Boolean,
        cookieHeader: String?,
        fallbackDurationMs: Long,
        excludedClients: Set<String>,
        excludedUrls: Set<String>
    ): List<DownloadFormatOption> {
        val watchTargets = listOf(
            Triple("https://www.youtube.com/embed/$videoId?hl=en", USER_AGENT_WEB, YT_BASE),
            Triple("https://www.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1", USER_AGENT_WEB, YT_BASE),
            Triple("https://m.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1", USER_AGENT_MWEB, "https://m.youtube.com")
        )
        val out = mutableListOf<DownloadFormatOption>()
        for ((url, ua, originUrl) in watchTargets) {
            val clientTag = when {
                url.contains("/embed/") -> "EMBED-HTML"
                url.contains("m.youtube.com") -> "MWEB-HTML"
                else -> "WEB-HTML"
            }
            if (isClientExcluded(clientTag, excludedClients)) continue
            val batch = runCatching {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", ua)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .get()
                if (includeAuth && !cookieHeader.isNullOrBlank()) {
                    reqBuilder.header("Cookie", cookieHeader)
                }
                val html = http.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList()
                    resp.body?.string().orEmpty()
                }
                val prJson = extractInitialPlayerResponseJson(html) ?: return@runCatching emptyList()
                val root = json.parseToJsonElement(prJson).jsonObject
                extractDownloadFormatsFromPlayerResponse(
                    videoId = videoId,
                    root = root,
                    clientTag = clientTag,
                    cookieHeader = cookieHeader,
                    fallbackDurationMs = fallbackDurationMs,
                    excludedUrls = excludedUrls,
                    requestUserAgent = ua,
                    requestOriginUrl = originUrl
                )
            }.getOrDefault(emptyList())
            if (batch.isNotEmpty()) {
                out.addAll(batch)
                if (batch.any { it.isVideo && it.heightPx >= 720 } && batch.any { !it.isVideo }) {
                    break
                }
            }
        }
        return out
    }

    private fun pairAndFilterCandidates(
        rawAudio: List<DownloadFormatOption>,
        rawVideo: List<DownloadFormatOption>,
        excludedUrls: Set<String>
    ): Pair<List<DownloadFormatOption>, List<DownloadFormatOption>> {
        val audio = rawAudio.filter { it.streamUrl !in excludedUrls }
        val video = rawVideo.filter { opt ->
            opt.streamUrl !in excludedUrls &&
                (!opt.isAdaptiveVideo || (opt.companionAudioUrl.isNotBlank() && opt.companionAudioUrl !in excludedUrls))
        }
        return audio to video
    }

    private fun buildCrossClientVideoPairs(
        verifiedAudio: List<DownloadFormatOption>,
        rawVideo: List<DownloadFormatOption>,
        excludedUrls: Set<String>
    ): List<DownloadFormatOption> {
        return rawVideo.mapNotNull { opt ->
            if (opt.streamUrl in excludedUrls) return@mapNotNull null
            if (!opt.isAdaptiveVideo) return@mapNotNull opt
            val isWebm = opt.ext.equals("webm", ignoreCase = true) || opt.container.equals("WebM", ignoreCase = true)
            val comp = selectCompanionAudioForHeight(verifiedAudio, if (isWebm) "webm" else "m4a", opt.heightPx)
            if (comp == null || comp.streamUrl in excludedUrls) return@mapNotNull null
            if (opt.companionAudioUrl == comp.streamUrl) return@mapNotNull null
            val totalBitrate = if (opt.companionAudioBitrateKbps == 0) {
                opt.bitrateKbps + comp.bitrateKbps
            } else {
                (opt.bitrateKbps - opt.companionAudioBitrateKbps + comp.bitrateKbps).coerceAtLeast(comp.bitrateKbps)
            }
            val totalSize = when {
                opt.videoOnlyBytes > 0L && comp.estimatedSizeBytes > 0L -> opt.videoOnlyBytes + comp.estimatedSizeBytes
                opt.companionAudioUrl.isBlank() && opt.estimatedSizeBytes > 0L && comp.estimatedSizeBytes > 0L ->
                    opt.estimatedSizeBytes + comp.estimatedSizeBytes
                opt.estimatedSizeBytes > 0L && opt.companionAudioBytes > 0L && comp.estimatedSizeBytes > 0L ->
                    (opt.estimatedSizeBytes - opt.companionAudioBytes).coerceAtLeast(0L) + comp.estimatedSizeBytes
                else -> opt.estimatedSizeBytes
            }
            opt.copy(
                bitrateKbps = totalBitrate,
                estimatedSizeBytes = totalSize,
                companionAudioUrl = comp.streamUrl,
                companionAudioMimeType = comp.mimeType,
                companionAudioBitrateKbps = comp.bitrateKbps,
                companionAudioBytes = comp.estimatedSizeBytes
            )
        }
    }

    private fun prioritizeCandidatesForProbe(
        candidates: List<DownloadFormatOption>,
        targetHeightPx: Int,
        preferredContainer: String?
    ): List<DownloadFormatOption> {
        if (candidates.isEmpty()) return emptyList()
        val wantExt = preferredContainer?.trim()?.trimStart('.')?.lowercase(java.util.Locale.US)
        // Group by resolution tier and take up to 3 diverse candidates per tier (progressive + MP4 + WebM)
        val grouped = candidates.groupBy { opt -> opt.heightPx.takeIf { it > 0 }?.let { "h_$it" } ?: opt.label }
        val selected = mutableListOf<DownloadFormatOption>()
        val orderedGroups = grouped.entries.sortedBy { (key, list) ->
            val h = list.firstOrNull()?.heightPx ?: 0
            when {
                targetHeightPx > 0 && h == targetHeightPx -> -10_000
                targetHeightPx > 0 -> kotlin.math.abs(h - targetHeightPx)
                else -> -h
            }
        }
        for ((_, group) in orderedGroups) {
            val ranked = group.sortedWith(
                compareBy<DownloadFormatOption> { opt ->
                    when {
                        !wantExt.isNullOrBlank() && (opt.ext.equals(wantExt, ignoreCase = true) || opt.container.equals(wantExt, ignoreCase = true)) && isAvcOrProgressiveMp4(opt) -> 0
                        !wantExt.isNullOrBlank() && (opt.ext.equals(wantExt, ignoreCase = true) || opt.container.equals(wantExt, ignoreCase = true)) -> 1
                        isAvcOrProgressiveMp4(opt) -> 2
                        isMp4VideoOption(opt) -> 3
                        else -> 4
                    }
                }
                    .thenBy { if (!it.isAdaptiveVideo) 0 else 1 }
                    .thenByDescending { it.bitrateKbps }
            )
            // Keep top distinct client/container/adaptive candidates per resolution so MP4/H.264 is always probed even if WebM appears first
            val distinctClient = ranked.distinctBy { "${it.clientUsed}_${it.ext}_${isAvcOrProgressiveMp4(it)}_${it.isAdaptiveVideo}" }
            selected.addAll(distinctClient.take(5))
        }
        return selected.take(72)
    }

    private data class StreamProbeResult(
        val accessible: Boolean,
        val contentLengthBytes: Long = -1L,
        val contentType: String? = null,
        val magicBytes: ByteArray = ByteArray(0)
    )

    private fun refineAudioOptionWithProbe(
        opt: DownloadFormatOption,
        probe: StreamProbeResult
    ): DownloadFormatOption {
        val exactBytes = probe.contentLengthBytes.takeIf { it > 0L } ?: opt.estimatedSizeBytes
        val b = probe.magicBytes
        val serverMime = probe.contentType?.substringBefore(';')?.trim()?.lowercase(java.util.Locale.US).orEmpty()
        val magicSpec: AudioFormatSpec? = when {
            b.size >= 4 && b[0] == 0x66.toByte() && b[1] == 0x4C.toByte() && b[2] == 0x61.toByte() && b[3] == 0x43.toByte() ->
                AudioFormatSpec("flac", "FLAC", AudioCodec.FLAC, "audio/flac", "FLAC")
            b.size >= 4 && b[0] == 0x4F.toByte() && b[1] == 0x67.toByte() && b[2] == 0x67.toByte() && b[3] == 0x53.toByte() ->
                AudioFormatSpec("opus", "OPUS", AudioCodec.OPUS, "audio/ogg", "Opus")
            b.size >= 3 && b[0] == 0x49.toByte() && b[1] == 0x44.toByte() && b[2] == 0x33.toByte() ->
                AudioFormatSpec("mp3", "MP3", AudioCodec.MP3, "audio/mpeg", "MP3")
            b.size >= 2 && (b[0].toInt() and 0xFF) == 0xFF && (b[1].toInt() and 0xE0) == 0xE0 ->
                AudioFormatSpec("mp3", "MP3", AudioCodec.MP3, "audio/mpeg", "MP3")
            b.size >= 12 && b[0] == 0x52.toByte() && b[1] == 0x49.toByte() && b[2] == 0x46.toByte() && b[3] == 0x46.toByte() &&
                b[8] == 0x57.toByte() && b[9] == 0x41.toByte() && b[10] == 0x56.toByte() && b[11] == 0x45.toByte() ->
                AudioFormatSpec("wav", "WAV", AudioCodec.WAV, "audio/wav", "WAV")
            b.size >= 8 && b[4] == 0x66.toByte() && b[5] == 0x74.toByte() && b[6] == 0x79.toByte() && b[7] == 0x70.toByte() ->
                AudioFormatSpec("m4a", "M4A", AudioCodec.M4A, "audio/mp4", "AAC")
            b.size >= 4 && b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte() ->
                AudioFormatSpec(
                    ext = if (opt.codec == AudioCodec.OPUS) "opus" else "webm",
                    container = if (opt.codec == AudioCodec.OPUS) "OPUS" else "WEBM",
                    codec = if (opt.codec == AudioCodec.OPUS) AudioCodec.OPUS else AudioCodec.WEBM,
                    mimeType = if (opt.codec == AudioCodec.OPUS) "audio/ogg" else "audio/webm",
                    codecLabel = if (opt.codec == AudioCodec.OPUS) "Opus" else "WebM"
                )
            else -> null
        }
        val mimeSpec: AudioFormatSpec? = if (magicSpec == null && serverMime.isNotBlank() &&
            serverMime != "application/octet-stream" && serverMime != "binary/octet-stream"
        ) {
            when {
                serverMime.contains("flac") -> AudioFormatSpec("flac", "FLAC", AudioCodec.FLAC, "audio/flac", "FLAC")
                serverMime.contains("webm") -> AudioFormatSpec(
                    ext = if (opt.codec == AudioCodec.OPUS) "opus" else "webm",
                    container = if (opt.codec == AudioCodec.OPUS) "OPUS" else "WEBM",
                    codec = if (opt.codec == AudioCodec.OPUS) AudioCodec.OPUS else AudioCodec.WEBM,
                    mimeType = if (opt.codec == AudioCodec.OPUS) "audio/ogg" else "audio/webm",
                    codecLabel = if (opt.codec == AudioCodec.OPUS) "Opus" else "WebM"
                )
                serverMime.contains("ogg") || serverMime.contains("opus") -> AudioFormatSpec("opus", "OPUS", AudioCodec.OPUS, "audio/ogg", "Opus")
                serverMime.contains("mpeg") || serverMime.contains("mp3") -> AudioFormatSpec("mp3", "MP3", AudioCodec.MP3, "audio/mpeg", "MP3")
                serverMime.contains("mp4") || serverMime.contains("m4a") || serverMime.contains("aac") -> AudioFormatSpec("m4a", "M4A", AudioCodec.M4A, "audio/mp4", "AAC")
                serverMime.contains("wav") -> AudioFormatSpec("wav", "WAV", AudioCodec.WAV, "audio/wav", "WAV")
                else -> null
            }
        } else null
        val chosenSpec = magicSpec ?: mimeSpec
        return if (chosenSpec != null) {
            opt.copy(
                ext = chosenSpec.ext,
                container = chosenSpec.container,
                codec = chosenSpec.codec,
                mimeType = chosenSpec.mimeType,
                codecLabel = chosenSpec.codecLabel,
                estimatedSizeBytes = exactBytes
            )
        } else {
            opt.copy(estimatedSizeBytes = exactBytes)
        }
    }

    private fun refineVideoOptionWithProbe(
        opt: DownloadFormatOption,
        videoProbe: StreamProbeResult,
        audioProbe: StreamProbeResult?
    ): DownloadFormatOption {
        val videoBytes = videoProbe.contentLengthBytes.takeIf { it > 0L } ?: opt.videoOnlyBytes
        val audioBytes = audioProbe?.contentLengthBytes?.takeIf { it > 0L } ?: opt.companionAudioBytes
        val exactBytes = when {
            opt.isAdaptiveVideo && videoBytes > 0L && audioBytes > 0L -> videoBytes + audioBytes
            !opt.isAdaptiveVideo && videoProbe.contentLengthBytes > 0L -> videoProbe.contentLengthBytes
            opt.isAdaptiveVideo && videoBytes > 0L && opt.estimatedSizeBytes <= 0L -> videoBytes
            else -> opt.estimatedSizeBytes
        }
        val nextVideoOnlyBytes = if (opt.isAdaptiveVideo && videoBytes > 0L) videoBytes else opt.videoOnlyBytes
        val nextAudioBytes = if (opt.isAdaptiveVideo && audioBytes > 0L) audioBytes else opt.companionAudioBytes
        val b = videoProbe.magicBytes
        val detectedExtMime: Pair<String, String>? = when {
            b.size >= 8 && b[4] == 0x66.toByte() && b[5] == 0x74.toByte() && b[6] == 0x79.toByte() && b[7] == 0x70.toByte() ->
                "mp4" to "video/mp4"
            b.size >= 4 && b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte() ->
                "webm" to "video/webm"
            else -> null
        }
        return if (detectedExtMime != null && !opt.isAdaptiveVideo) {
            opt.copy(
                ext = detectedExtMime.first,
                container = if (detectedExtMime.first == "webm") "WebM" else "MP4",
                mimeType = detectedExtMime.second,
                estimatedSizeBytes = exactBytes
            )
        } else {
            opt.copy(
                estimatedSizeBytes = exactBytes,
                videoOnlyBytes = nextVideoOnlyBytes,
                companionAudioBytes = nextAudioBytes
            )
        }
    }

    private suspend fun verifyDownloadCandidatesParallel(
        audioCandidates: List<DownloadFormatOption>,
        videoCandidates: List<DownloadFormatOption>,
        alreadyVerifiedAudio: List<DownloadFormatOption>,
        alreadyVerifiedVideo: List<DownloadFormatOption>
    ): Pair<List<DownloadFormatOption>, List<DownloadFormatOption>> = coroutineScope {
        val gate = Semaphore(6)
        val urlProbeCache = ConcurrentHashMap<String, StreamProbeResult>()

        suspend fun probeOnce(url: String): StreamProbeResult {
            urlProbeCache[url]?.let { return it }
            return gate.withPermit {
                urlProbeCache[url]?.let { return@withPermit it }
                val res = probeStreamForDownload(url)
                urlProbeCache[url] = res
                res
            }
        }

        val audioJobs = audioCandidates
            .distinctBy { it.streamUrl }
            .map { opt ->
                async(Dispatchers.IO) {
                    val res = probeOnce(opt.streamUrl)
                    if (res.accessible) refineAudioOptionWithProbe(opt, res) else null
                }
            }
        val audioOk = audioJobs.mapNotNull { it.await() }
        val knownGoodAudioUrls = (alreadyVerifiedAudio + audioOk).mapTo(HashSet()) { it.streamUrl }

        // Track AVC/progressive MP4 and WebM coverage separately so both containers can be accurately verified per resolution
        val alreadyCoveredAvcMp4Heights = alreadyVerifiedVideo
            .filter { it.heightPx > 0 && isAvcOrProgressiveMp4(it) }
            .mapTo(HashSet()) { it.heightPx }
        val alreadyCoveredWebmHeights = alreadyVerifiedVideo
            .filter { it.heightPx > 0 && it.ext.equals("webm", ignoreCase = true) }
            .mapTo(HashSet()) { it.heightPx }

        val videoByHeight = videoCandidates.groupBy { it.heightPx }
        val videoJobs = videoByHeight.entries.map { (height, group) ->
            async(Dispatchers.IO) {
                val hasUnverifiedMp4 = group.any { isMp4VideoOption(it) && (height <= 0 || height !in alreadyCoveredAvcMp4Heights) }
                val hasUnverifiedWebm = group.any { it.ext.equals("webm", ignoreCase = true) && (height <= 0 || height !in alreadyCoveredWebmHeights) }
                if (height > 0 && !hasUnverifiedMp4 && !hasUnverifiedWebm && group.all { it.isAdaptiveVideo }) {
                    return@async emptyList()
                }
                val hits = mutableListOf<DownloadFormatOption>()
                var foundAvcMp4 = height > 0 && height in alreadyCoveredAvcMp4Heights
                var foundWebm = height > 0 && height in alreadyCoveredWebmHeights
                for (opt in group) {
                    if (foundAvcMp4 && foundWebm) break
                    val isOptWebm = opt.ext.equals("webm", ignoreCase = true)
                    val isOptAvcMp4 = isAvcOrProgressiveMp4(opt)
                    if (isOptAvcMp4 && foundAvcMp4 && opt.isAdaptiveVideo) continue
                    if (isOptWebm && foundWebm && opt.isAdaptiveVideo) continue
                    val compProbe: StreamProbeResult? = if (opt.isAdaptiveVideo && opt.companionAudioUrl.isNotBlank()) {
                        urlProbeCache[opt.companionAudioUrl]?.takeIf { it.accessible }
                            ?: if (opt.companionAudioUrl in knownGoodAudioUrls) {
                                urlProbeCache[opt.companionAudioUrl]
                            } else {
                                probeOnce(opt.companionAudioUrl).takeIf { it.accessible }
                            }
                    } else null
                    val audioReady = !opt.isAdaptiveVideo || (
                        opt.companionAudioUrl.isNotBlank() &&
                            (opt.companionAudioUrl in knownGoodAudioUrls || compProbe != null)
                        )
                    if (!audioReady) continue
                    val videoProbe = probeOnce(opt.streamUrl)
                    if (videoProbe.accessible) {
                        hits.add(refineVideoOptionWithProbe(opt, videoProbe, compProbe))
                        if (isOptAvcMp4) foundAvcMp4 = true
                        if (isOptWebm) foundWebm = true
                    }
                }
                hits
            }
        }
        val videoOk = videoJobs.flatMap { it.await() }
        audioOk to videoOk
    }

    internal fun verifyStreamAccessibleForDownload(url: String): Boolean {
        return probeStreamForDownload(url).accessible
    }

    private fun probeStreamForDownload(url: String): StreamProbeResult {
        val registered = StreamRequestHeadersRegistry.lookup(url)
        val ua = registered?.userAgent ?: userAgentForStreamUrl(url)
        val origin = if (registered != null) registered.originUrl else originForStreamUrl(url)
        val attempts = buildList {
            if (registered?.preferQueryRange == true) {
                add(origin to true)
                if (origin != null) add(null to true)
                add(origin to false)
                if (origin != null) add(null to false)
            } else {
                add(origin to false)
                if (isGoogleVideoPlaybackUrl(url)) {
                    if (origin != null) add(null to false)
                    add(origin to true)
                    if (origin != null) add(null to true)
                }
            }
        }
        for ((attemptOrigin, useQueryRange) in attempts) {
            val res = probeUrlWithRange(url, ua, attemptOrigin, useQueryRange = useQueryRange)
            if (res.accessible) {
                // Persist the exact working header/range mode so downloads avoid a 403 on the first request
                StreamRequestHeadersRegistry.register(url, ua, attemptOrigin, preferQueryRange = useQueryRange)
                return res
            }
        }
        return StreamProbeResult(accessible = false)
    }

    private fun probeUrlWithRange(
        url: String,
        userAgent: String,
        originUrl: String?,
        useQueryRange: Boolean
    ): StreamProbeResult {
        return runCatching {
            val targetUrl = if (useQueryRange) {
                YouTubeCipherSolver.replaceQueryParam(url, "range", "0-1023")
            } else {
                url
            }
            val reqBuilder = Request.Builder()
                .url(targetUrl)
                .header("User-Agent", userAgent)
                .header("Accept", "*/*")
                .header("Accept-Encoding", "identity")
                .get()
            if (!originUrl.isNullOrBlank()) {
                reqBuilder.header("Origin", originUrl)
                reqBuilder.header("Referer", "$originUrl/")
            }
            if (!useQueryRange) {
                reqBuilder.header("Range", "bytes=0-1023")
            }
            probeHttp.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code !in 200..299) return@use StreamProbeResult(accessible = false)
                val contentType = resp.header("Content-Type")
                val lowerMime = contentType.orEmpty().lowercase(java.util.Locale.US)
                if (lowerMime.startsWith("text/html") ||
                    lowerMime.startsWith("application/json") ||
                    lowerMime.startsWith("text/plain") ||
                    lowerMime.contains("mpegurl") ||
                    lowerMime.contains("dash+xml")
                ) {
                    return@use StreamProbeResult(accessible = false)
                }
                val body = resp.body ?: return@use StreamProbeResult(accessible = false)
                val stream = body.byteStream()
                val header = ByteArray(64)
                var totalRead = 0
                while (totalRead < header.size) {
                    val r = stream.read(header, totalRead, header.size - totalRead)
                    if (r <= 0) break
                    totalRead += r
                }
                if (totalRead <= 0) return@use StreamProbeResult(accessible = false)
                val magic = header.copyOf(totalRead)
                val asciiPrefix = magic.toString(Charsets.UTF_8).trimStart().lowercase(java.util.Locale.US)
                if (asciiPrefix.startsWith("<!doctype") ||
                    asciiPrefix.startsWith("<html") ||
                    asciiPrefix.startsWith("<head") ||
                    asciiPrefix.startsWith("#extm3u") ||
                    asciiPrefix.startsWith("<mpd")
                ) {
                    return@use StreamProbeResult(accessible = false)
                }
                val contentRange = resp.header("Content-Range")
                val rangeTotal = com.example.data.repository.DownloadManager.parseDocumentSizeFromContentRange(contentRange)
                val isPartial = resp.code == 206 || contentRange != null || useQueryRange
                val bodyLen = body.contentLength()
                val clenFromUrl = com.example.data.repository.DownloadManager.parseClenFromUrl(url)
                val totalBytes = when {
                    rangeTotal > 0L -> rangeTotal
                    useQueryRange && clenFromUrl > 0L -> clenFromUrl
                    !isPartial && bodyLen > 0L -> bodyLen
                    clenFromUrl > 0L -> clenFromUrl
                    else -> -1L
                }
                StreamProbeResult(
                    accessible = true,
                    contentLengthBytes = totalBytes,
                    contentType = contentType,
                    magicBytes = magic
                )
            }
        }.getOrDefault(StreamProbeResult(accessible = false))
    }

    private suspend fun fetchPublicDownloadFormats(
        videoId: String,
        trackDurationMs: Long
    ): List<DownloadFormatOption> = coroutineScope {
        val winner = CompletableDeferred<List<DownloadFormatOption>>()
        val jobs = buildList {
            PIPED_INSTANCES.forEach { base ->
                add(launch(Dispatchers.IO) {
                    val list = fetchPipedDownloadFormats(base, videoId, trackDurationMs)
                    if (list.isNotEmpty()) winner.complete(list)
                })
            }
            INVIDIOUS_INSTANCES.forEach { base ->
                add(launch(Dispatchers.IO) {
                    val list = fetchInvidiousDownloadFormats(base, videoId, trackDurationMs)
                    if (list.isNotEmpty()) winner.complete(list)
                })
            }
        }
        val guard = launch {
            jobs.forEach { it.join() }
            winner.complete(emptyList())
        }
        val hit = winner.await()
        guard.cancel()
        jobs.forEach { it.cancel() }
        hit
    }

    private fun fetchPipedDownloadFormats(
        base: String,
        videoId: String,
        trackDurationMs: Long
    ): List<DownloadFormatOption> {
        val req = Request.Builder()
            .url("$base/streams/$videoId")
            .header("User-Agent", USER_AGENT_WEB)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val obj = JSONObject(resp.body?.string().orEmpty())
                val durMs = (obj.optLong("duration", 0L) * 1000L).takeIf { it > 0L } ?: trackDurationMs
                val out = mutableListOf<DownloadFormatOption>()

                val audioStreams = obj.optJSONArray("audioStreams") ?: JSONArray()
                for (i in 0 until audioStreams.length()) {
                    val s = audioStreams.optJSONObject(i) ?: continue
                    val url = s.optString("url")
                    if (!url.startsWith("https://") || isHlsStreamUrl(url)) continue
                    val br = s.optLong("bitrate", 0L)
                    val brKbps = (br / 1000L).toInt().coerceAtLeast(32)
                    val mime = s.optString("mimeType", "audio/mp4").substringBefore(';').trim().lowercase(java.util.Locale.US)
                    val isOpus = s.optString("codec").contains("opus", ignoreCase = true) || mime.contains("opus", ignoreCase = true)
                    val isWebm = mime.contains("webm", ignoreCase = true)
                    val isOgg = mime.contains("ogg", ignoreCase = true)
                    val (ext, container, codec, mimeOut, codecLabel) = when {
                        isWebm -> AudioFormatSpec(
                            ext = if (isOpus) "opus" else "webm",
                            container = if (isOpus) "OPUS" else "WEBM",
                            codec = if (isOpus) AudioCodec.OPUS else AudioCodec.WEBM,
                            mimeType = if (isOpus) "audio/ogg" else "audio/webm",
                            codecLabel = if (isOpus) "Opus" else "WebM"
                        )
                        isOgg -> AudioFormatSpec(if (isOpus) "opus" else "ogg", if (isOpus) "OPUS" else "OGG", AudioCodec.OPUS, "audio/ogg", if (isOpus) "Opus" else "Vorbis")
                        mime.contains("mp3") || mime.contains("mpeg") -> AudioFormatSpec("mp3", "MP3", AudioCodec.MP3, "audio/mpeg", "MP3")
                        else -> AudioFormatSpec("m4a", "M4A", AudioCodec.M4A, "audio/mp4", "AAC")
                    }
                    StreamRequestHeadersRegistry.register(url, USER_AGENT_WEB, null)
                    val size = s.optLong("contentLength", -1L).takeIf { it > 0L }
                        ?: if (durMs > 0L && br > 0L) (br * durMs) / 8_000L else -1L
                    out.add(
                        DownloadFormatOption(
                            id = "audio_piped_${container.lowercase(java.util.Locale.US)}_$brKbps",
                            isVideo = false,
                            label = "${brKbps}K",
                            container = container,
                            bitrateKbps = brKbps,
                            mimeType = mimeOut,
                            ext = ext,
                            estimatedSizeBytes = size,
                            streamUrl = url,
                            codec = codec,
                            clientUsed = "Piped",
                            codecLabel = codecLabel
                        )
                    )
                }

                val pipedAudioCandidates = out.filter { !it.isVideo }

                val videoStreams = obj.optJSONArray("videoStreams") ?: JSONArray()
                for (i in 0 until videoStreams.length()) {
                    val s = videoStreams.optJSONObject(i) ?: continue
                    val videoOnly = s.optBoolean("videoOnly", true)
                    val url = s.optString("url")
                    if (!url.startsWith("https://") || isHlsStreamUrl(url)) continue
                    val fullMime = s.optString("mimeType", "video/mp4")
                    val mime = fullMime.substringBefore(';').trim()
                    val isWebm = mime.contains("webm", ignoreCase = true)
                    val codecStr = s.optString("codec", "").lowercase(java.util.Locale.US)
                    val isAvc = codecStr.contains("avc") || fullMime.contains("avc", ignoreCase = true)
                    val isHevc = codecStr.contains("hev") || codecStr.contains("hvc") || fullMime.contains("hevc", ignoreCase = true)
                    val isVp9 = codecStr.contains("vp9") || codecStr.contains("vp09") || codecStr.contains("vp8") || fullMime.contains("vp9", ignoreCase = true)
                    val isAv1 = codecStr.contains("av01") || fullMime.contains("av01", ignoreCase = true)
                    if (isAv1) continue
                    val rawW = s.optInt("width", 0)
                    val rawH = s.optInt("height", 0)
                    val qualityLabel = s.optString("quality")
                    val labelH = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE)
                        .find(qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val height = when {
                        rawW > 0 && rawH > 0 -> com.example.data.repository.DownloadManager.canonicalVideoTierHeight(rawW, rawH)
                        labelH > 0 -> labelH
                        else -> rawH
                    }
                    val br = s.optLong("bitrate", 0L)
                    val brKbps = (br / 1000L).toInt().coerceAtLeast(128)
                    val size = s.optLong("contentLength", -1L).takeIf { it > 0L }
                        ?: if (durMs > 0L && br > 0L) (br * durMs) / 8_000L else -1L
                    val ext = if (isWebm) "webm" else "mp4"
                    val codecTag = when {
                        isAvc -> "avc"
                        isHevc -> "hevc"
                        isVp9 -> "vp9"
                        else -> "vid"
                    }
                    val codecLabel = when {
                        isAvc -> "H.264"
                        isHevc -> "HEVC"
                        isVp9 -> "VP9"
                        isWebm -> "VP9"
                        else -> "H.264"
                    }
                    StreamRequestHeadersRegistry.register(url, USER_AGENT_WEB, null)

                    if (videoOnly) {
                        if (!isWebm && !isAvc && !isHevc) continue
                        if (isWebm && !isVp9) continue
                        val comp = selectCompanionAudioForHeight(pipedAudioCandidates, ext, height)
                        if (comp == null || height < 144) continue
                        val combinedSize = if (size > 0L && comp.estimatedSizeBytes > 0L) size + comp.estimatedSizeBytes else size
                        out.add(
                            DownloadFormatOption(
                                id = "video_piped_adapt_${ext}_${codecTag}_$height",
                                isVideo = true,
                                label = DownloadFormatOption.videoQualityLabel(height, qualityLabel),
                                container = if (isWebm) "WebM" else "MP4",
                                bitrateKbps = brKbps + comp.bitrateKbps,
                                heightPx = height,
                                mimeType = if (isWebm) "video/webm" else "video/mp4",
                                ext = ext,
                                estimatedSizeBytes = combinedSize,
                                streamUrl = url,
                                codec = if (isWebm) AudioCodec.WEBM else AudioCodec.M4A,
                                clientUsed = "Piped",
                                companionAudioUrl = comp.streamUrl,
                                companionAudioMimeType = comp.mimeType,
                                companionAudioBitrateKbps = comp.bitrateKbps,
                                isAdaptiveVideo = true,
                                widthPx = rawW,
                                codecLabel = codecLabel,
                                videoOnlyBytes = size,
                                companionAudioBytes = comp.estimatedSizeBytes
                            )
                        )
                    } else {
                        out.add(
                            DownloadFormatOption(
                                id = "video_piped_${ext}_$height",
                                isVideo = true,
                                label = DownloadFormatOption.videoQualityLabel(height, qualityLabel),
                                container = if (isWebm) "WebM" else "MP4",
                                bitrateKbps = brKbps,
                                heightPx = height,
                                mimeType = if (isWebm) "video/webm" else "video/mp4",
                                ext = ext,
                                estimatedSizeBytes = size,
                                streamUrl = url,
                                codec = if (isWebm) AudioCodec.WEBM else AudioCodec.M4A,
                                clientUsed = "Piped",
                                widthPx = rawW,
                                codecLabel = codecLabel
                            )
                        )
                    }
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun fetchInvidiousDownloadFormats(
        base: String,
        videoId: String,
        trackDurationMs: Long
    ): List<DownloadFormatOption> {
        val req = Request.Builder()
            .url("$base/api/v1/videos/$videoId")
            .header("User-Agent", USER_AGENT_WEB)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val obj = JSONObject(resp.body?.string().orEmpty())
                val durMs = (obj.optLong("lengthSeconds", 0L) * 1000L).takeIf { it > 0L } ?: trackDurationMs
                val out = mutableListOf<DownloadFormatOption>()

                val adaptive = obj.optJSONArray("adaptiveFormats") ?: JSONArray()
                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val fullType = f.optString("type")
                    val baseType = fullType.substringBefore(';').trim()
                    if (!baseType.startsWith("audio/", ignoreCase = true)) continue
                    val url = f.optString("url")
                    if (!url.startsWith("https://") || isHlsStreamUrl(url)) continue
                    val br = f.optString("bitrate").toLongOrNull() ?: 0L
                    val brKbps = (br / 1000L).toInt().coerceAtLeast(32)
                    val isOpus = fullType.contains("opus", ignoreCase = true)
                    val isWebm = baseType.contains("webm", ignoreCase = true)
                    val isOgg = baseType.contains("ogg", ignoreCase = true)
                    val (ext, container, codec, mimeOut, codecLabel) = when {
                        isWebm -> AudioFormatSpec(
                            ext = if (isOpus) "opus" else "webm",
                            container = if (isOpus) "OPUS" else "WEBM",
                            codec = if (isOpus) AudioCodec.OPUS else AudioCodec.WEBM,
                            mimeType = if (isOpus) "audio/ogg" else "audio/webm",
                            codecLabel = if (isOpus) "Opus" else "WebM"
                        )
                        isOgg -> AudioFormatSpec(if (isOpus) "opus" else "ogg", if (isOpus) "OPUS" else "OGG", AudioCodec.OPUS, "audio/ogg", if (isOpus) "Opus" else "Vorbis")
                        else -> AudioFormatSpec("m4a", "M4A", AudioCodec.M4A, "audio/mp4", "AAC")
                    }
                    StreamRequestHeadersRegistry.register(url, USER_AGENT_WEB, null)
                    val size = f.optString("clen").toLongOrNull()?.takeIf { it > 0L }
                        ?: if (durMs > 0L && br > 0L) (br * durMs) / 8_000L else -1L
                    out.add(
                        DownloadFormatOption(
                            id = "audio_inv_${container.lowercase(java.util.Locale.US)}_$brKbps",
                            isVideo = false,
                            label = "${brKbps}K",
                            container = container,
                            bitrateKbps = brKbps,
                            mimeType = mimeOut,
                            ext = ext,
                            estimatedSizeBytes = size,
                            streamUrl = url,
                            codec = codec,
                            clientUsed = "Invidious",
                            codecLabel = codecLabel
                        )
                    )
                }

                val formatStreams = obj.optJSONArray("formatStreams") ?: JSONArray()
                for (i in 0 until formatStreams.length()) {
                    val f = formatStreams.optJSONObject(i) ?: continue
                    val fullType = f.optString("type")
                    val baseType = fullType.substringBefore(';').trim()
                    if (!baseType.startsWith("video/", ignoreCase = true)) continue
                    val url = f.optString("url")
                    if (!url.startsWith("https://") || isHlsStreamUrl(url)) continue
                    val qualityLabel = f.optString("qualityLabel")
                    val sizeParts = f.optString("size").split('x')
                    val rawW = sizeParts.getOrNull(0)?.toIntOrNull() ?: 0
                    val rawH = sizeParts.getOrNull(1)?.toIntOrNull() ?: 0
                    val labelH = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE).find(qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val height = when {
                        rawW > 0 && rawH > 0 -> com.example.data.repository.DownloadManager.canonicalVideoTierHeight(rawW, rawH)
                        labelH > 0 -> labelH
                        else -> rawH
                    }
                    val isWebm = baseType.contains("webm", ignoreCase = true)
                    val ext = if (isWebm) "webm" else "mp4"
                    val size = f.optString("clen").toLongOrNull()?.takeIf { it > 0L } ?: -1L
                    StreamRequestHeadersRegistry.register(url, USER_AGENT_WEB, null)
                    out.add(
                        DownloadFormatOption(
                            id = "video_inv_${ext}_$height",
                            isVideo = true,
                            label = DownloadFormatOption.videoQualityLabel(height, qualityLabel),
                            container = if (isWebm) "WebM" else "MP4",
                            bitrateKbps = if (height >= 720) 1_500 else 600,
                            heightPx = height,
                            mimeType = if (isWebm) "video/webm" else "video/mp4",
                            ext = ext,
                            estimatedSizeBytes = size,
                            streamUrl = url,
                            codec = if (isWebm) AudioCodec.WEBM else AudioCodec.M4A,
                            clientUsed = "Invidious",
                            widthPx = rawW,
                            codecLabel = if (isWebm) "VP9" else "H.264"
                        )
                    )
                }
                val invAudioCandidates = out.filter { !it.isVideo }

                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val fullType = f.optString("type")
                    val baseType = fullType.substringBefore(';').trim()
                    if (!baseType.startsWith("video/", ignoreCase = true)) continue
                    if (fullType.contains("av01", ignoreCase = true)) continue
                    val url = f.optString("url")
                    if (!url.startsWith("https://") || isHlsStreamUrl(url)) continue
                    val isAvc = fullType.contains("avc", ignoreCase = true)
                    val isHevc = fullType.contains("hev", ignoreCase = true) || fullType.contains("hvc", ignoreCase = true) || fullType.contains("hevc", ignoreCase = true)
                    val isVp9 = fullType.contains("vp9", ignoreCase = true) || fullType.contains("vp09", ignoreCase = true) || fullType.contains("vp8", ignoreCase = true)
                    val isWebm = baseType.contains("webm", ignoreCase = true)
                    if (!isWebm && !isAvc && !isHevc) continue
                    if (isWebm && !isVp9) continue
                    val qualityLabel = f.optString("qualityLabel")
                    val sizeParts = f.optString("size").split('x')
                    val rawW = sizeParts.getOrNull(0)?.toIntOrNull() ?: 0
                    val rawH = sizeParts.getOrNull(1)?.toIntOrNull() ?: 0
                    val labelH = Regex("""(\d{3,4})p""", RegexOption.IGNORE_CASE).find(qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
                    val height = when {
                        rawW > 0 && rawH > 0 -> com.example.data.repository.DownloadManager.canonicalVideoTierHeight(rawW, rawH)
                        labelH > 0 -> labelH
                        else -> rawH
                    }
                    if (height < 144) continue
                    val ext = if (isWebm) "webm" else "mp4"
                    val comp = selectCompanionAudioForHeight(invAudioCandidates, ext, height)
                    if (comp == null) continue
                    StreamRequestHeadersRegistry.register(url, USER_AGENT_WEB, null)
                    val codecTag = when {
                        isAvc -> "avc"
                        isHevc -> "hevc"
                        isVp9 -> "vp9"
                        else -> "vid"
                    }
                    val codecLabel = when {
                        isAvc -> "H.264"
                        isHevc -> "HEVC"
                        isVp9 -> "VP9"
                        else -> ""
                    }
                    val br = f.optString("bitrate").toLongOrNull() ?: 0L
                    val brKbps = (br / 1000L).toInt().coerceAtLeast(180)
                    val size = f.optString("clen").toLongOrNull()?.takeIf { it > 0L }
                        ?: if (durMs > 0L && br > 0L) (br * durMs) / 8_000L else -1L
                    val combinedSize = if (size > 0L && comp.estimatedSizeBytes > 0L) size + comp.estimatedSizeBytes else size
                    out.add(
                        DownloadFormatOption(
                            id = "video_inv_adapt_${ext}_${codecTag}_$height",
                            isVideo = true,
                            label = DownloadFormatOption.videoQualityLabel(height, qualityLabel),
                            container = if (isWebm) "WebM" else "MP4",
                            bitrateKbps = brKbps + comp.bitrateKbps,
                            heightPx = height,
                            mimeType = if (isWebm) "video/webm" else "video/mp4",
                            ext = ext,
                            estimatedSizeBytes = combinedSize,
                            streamUrl = url,
                            codec = if (isWebm) AudioCodec.WEBM else AudioCodec.M4A,
                            clientUsed = "Invidious",
                            companionAudioUrl = comp.streamUrl,
                            companionAudioMimeType = comp.mimeType,
                            companionAudioBitrateKbps = comp.bitrateKbps,
                            isAdaptiveVideo = true,
                            widthPx = rawW,
                            codecLabel = codecLabel,
                            videoOnlyBytes = size,
                            companionAudioBytes = comp.estimatedSizeBytes
                        )
                    )
                }
                out
            }
        }.getOrDefault(emptyList())
    }

    private fun dedupeAndSortDownloadFormats(raw: List<DownloadFormatOption>): List<DownloadFormatOption> =
        Companion.dedupeAndSortDownloadFormats(raw)

    private suspend fun tryPairCrossClientVideoStream(
        pool: CrossClientVideoPool,
        preferredHeightPx: Int,
        excludedUrls: Set<String>
    ): ResolvedAudioStream? {
        fun rankHeight(height: Int): Int = if (preferredHeightPx > 0) {
            if (height <= 0) 100_000 else kotlin.math.abs(height - preferredHeightPx)
        } else {
            if (height > 0) height else Int.MAX_VALUE
        }

        val sortedAudio = pool.audioCandidates.sortedByDescending { cand ->
            val mime = cand.json["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
            val br = cand.json["bitrate"]?.jsonPrimitive?.intOrNull ?: 0
            val aacBonus = if (mime.startsWith("audio/mp4") || mime.contains("mp4a")) 500_000 else 0
            aacBonus + br
        }
        val sortedVideo = pool.videoCandidates.sortedWith(
            compareBy<PooledFormatCandidate> {
                YouTubeVideoSearchHelper.videoCodecCompatibilityRank(
                    it.json["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                ) >= 5
            }
                .thenBy { rankHeight(it.json["height"]?.jsonPrimitive?.intOrNull ?: 0) }
                .thenBy {
                    YouTubeVideoSearchHelper.videoCodecCompatibilityRank(
                        it.json["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    )
                }
                .thenBy { it.json["bitrate"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE }
        )

        var verifiedAudio: PooledFormatCandidate? = null
        var verifiedAudioUrl: String? = null
        var verifiedAudioExpiry = Long.MAX_VALUE
        for (a in sortedAudio.take(6)) {
            val rawUrl = a.json["url"]?.jsonPrimitive?.contentOrNull
            val rawCipher = a.json["signatureCipher"]?.jsonPrimitive?.contentOrNull
                ?: a.json["cipher"]?.jsonPrimitive?.contentOrNull
            var aUrl = cipherSolver.decipherFormatUrl(
                rawUrl = rawUrl,
                rawCipher = rawCipher,
                sampleVideoId = a.videoId,
                cookieHeader = a.cookieHeader,
                allowSlowBootstrap = true
            ) ?: continue
            if (!aUrl.startsWith("https://")) continue
            if (!a.poToken.isNullOrBlank() && !aUrl.contains("pot=")) {
                aUrl = YouTubeCipherSolver.replaceQueryParam(aUrl, "pot", a.poToken)
            }
            StreamRequestHeadersRegistry.register(aUrl, a.userAgent, a.originUrl)
            val ok = (streamOpeningSeeder?.invoke(a.videoId, aUrl) == true) || verifyStreamAccessibleForDownload(aUrl)
            if (ok) {
                verifiedAudio = a
                verifiedAudioUrl = aUrl
                verifiedAudioExpiry = computeStreamExpiresAtMs(aUrl, 45 * 60_000L)
                break
            }
        }
        val goodAudio = verifiedAudio ?: return null
        val goodAudioUrl = verifiedAudioUrl ?: return null

        for (v in sortedVideo.take(8)) {
            val rawUrl = v.json["url"]?.jsonPrimitive?.contentOrNull
            val rawCipher = v.json["signatureCipher"]?.jsonPrimitive?.contentOrNull
                ?: v.json["cipher"]?.jsonPrimitive?.contentOrNull
            var vUrl = cipherSolver.decipherFormatUrl(
                rawUrl = rawUrl,
                rawCipher = rawCipher,
                sampleVideoId = v.videoId,
                cookieHeader = v.cookieHeader,
                allowSlowBootstrap = true
            ) ?: continue
            if (!vUrl.startsWith("https://") || vUrl in excludedUrls) continue
            if (!v.poToken.isNullOrBlank() && !vUrl.contains("pot=")) {
                vUrl = YouTubeCipherSolver.replaceQueryParam(vUrl, "pot", v.poToken)
            }
            StreamRequestHeadersRegistry.register(vUrl, v.userAgent, v.originUrl)
            val ok = (streamOpeningSeeder?.invoke(v.videoId, vUrl) == true) || verifyStreamAccessibleForDownload(vUrl)
            if (ok) {
                val mime = v.json["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val baseMime = mime.substringBefore(';').trim().ifBlank { "video/mp4" }
                val height = v.json["height"]?.jsonPrimitive?.intOrNull ?: 0
                val width = v.json["width"]?.jsonPrimitive?.intOrNull ?: 0
                val qualityLabel = DownloadFormatOption.videoQualityLabel(
                    height,
                    v.json["qualityLabel"]?.jsonPrimitive?.contentOrNull.orEmpty()
                )
                val bitrateKbps = ((v.json["bitrate"]?.jsonPrimitive?.intOrNull ?: 800_000) / 1000).coerceAtLeast(128)
                val codec = AudioCodec.fromExtensionOrMime(baseMime).takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.M4A
                return ResolvedAudioStream(
                    url = vUrl,
                    codec = codec,
                    bitrateKbps = bitrateKbps,
                    expiresAtMs = minOf(computeStreamExpiresAtMs(vUrl, 45 * 60_000L), verifiedAudioExpiry),
                    clientUsed = "${v.clientTag}+${goodAudio.clientTag}-VADP",
                    isVideo = true,
                    mimeType = baseMime,
                    companionAudioUrl = goodAudioUrl,
                    heightPx = height,
                    widthPx = width,
                    qualityLabel = qualityLabel
                )
            }
        }
        return null
    }

    private suspend fun extractVideoStreamFromPlayerResponse(
        videoId: String,
        root: JsonObject,
        clientTag: String,
        userAgent: String,
        originUrl: String?,
        poToken: String? = null,
        cookieHeader: String? = null,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet(),
        preferredHeightPx: Int = 0,
        crossClientVideoPool: CrossClientVideoPool? = null
    ): ResolvedAudioStream {
        val playability = root["playabilityStatus"] as? JsonObject
        val status = playability?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != null && status != "OK" && status != "LIVE_STREAM_OFFLINE") {
            val reason = playability["reason"]?.jsonPrimitive?.contentOrNull ?: status
            error("Playability $status: $reason")
        }

        val streamingData = root["streamingData"] as? JsonObject ?: error("Missing streamingData")
        val progressive = (streamingData["formats"] as? JsonArray)?.toList().orEmpty()
        val adaptive = (streamingData["adaptiveFormats"] as? JsonArray)?.toList().orEmpty()

        fun verifyOrSeed(url: String): Boolean {
            StreamRequestHeadersRegistry.register(url, userAgent, originUrl)
            val seeded = streamOpeningSeeder?.invoke(videoId, url)
            if (seeded == true) return true
            return verifyStreamAccessibleForDownload(url)
        }

        fun rankHeight(height: Int): Int {
            return if (preferredHeightPx > 0) {
                if (height <= 0) 100_000 else kotlin.math.abs(height - preferredHeightPx)
            } else {
                // Default to lowest available non-AV1 resolution for near-instant startup
                if (height > 0) height else Int.MAX_VALUE
            }
        }

        fun codecRank(mime: String): Int =
            YouTubeVideoSearchHelper.videoCodecCompatibilityRank(mime)

        val mp4Tag = "$clientTag-VMP4"
        val muxedVideoCandidates = if (!isClientExcluded(mp4Tag, excludedClients)) {
            progressive
                .mapNotNull { it as? JsonObject }
                .filter { fmt ->
                    val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val itag = fmt["itag"]?.jsonPrimitive?.intOrNull
                    val hasUrl = !fmt["url"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                    val hasCipher = !fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() ||
                        !fmt["cipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                    (hasUrl || hasCipher) && isMuxedVideoFormat(itag, mime)
                }
                .sortedWith(
                    compareBy<JsonObject> { codecRank(it["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()) >= 5 }
                        .thenBy { rankHeight(it["height"]?.jsonPrimitive?.intOrNull ?: 0) }
                        .thenBy { codecRank(it["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()) }
                        .thenBy { it["bitrate"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE }
                )
        } else {
            emptyList()
        }

        val adpTag = "$clientTag-VADP"
        val adaptiveObjs = adaptive.mapNotNull { it as? JsonObject }
        val adaptiveVideoCandidates = if (adaptiveObjs.isNotEmpty() && !isClientExcluded(adpTag, excludedClients)) {
            adaptiveObjs
                .filter { fmt ->
                    val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                    val height = fmt["height"]?.jsonPrimitive?.intOrNull ?: 0
                    val hasUrl = !fmt["url"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                    val hasCipher = !fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() ||
                        !fmt["cipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                    // Allow all resolutions from 144p up to 4K+ (no 1080p cap)
                    (hasUrl || hasCipher) && mime.startsWith("video/") && height >= 144
                }
                .sortedWith(
                    compareBy<JsonObject> { codecRank(it["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()) >= 5 }
                        .thenBy { rankHeight(it["height"]?.jsonPrimitive?.intOrNull ?: 0) }
                        .thenBy { codecRank(it["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()) }
                        .thenBy { it["bitrate"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE }
                )
        } else {
            emptyList()
        }

        val adaptiveAudioCandidates = adaptiveObjs
            .filter { fmt ->
                val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                val hasUrl = !fmt["url"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                val hasCipher = !fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() ||
                    !fmt["cipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                (hasUrl || hasCipher) && mime.startsWith("audio/")
            }
            .sortedByDescending { fmt ->
                val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase()
                val br = fmt["bitrate"]?.jsonPrimitive?.intOrNull ?: 0
                val aacBonus = if (mime.startsWith("audio/mp4") || mime.contains("mp4a")) 500_000 else 0
                aacBonus + br
            }

        // Contribute adaptive candidates to the cross-client pool so we can still pair audio+video
        // across different clients if no single client yields both working tracks.
        if (crossClientVideoPool != null) {
            for (v in adaptiveVideoCandidates.take(4)) {
                crossClientVideoPool.videoCandidates.add(
                    PooledFormatCandidate(v, videoId, clientTag, userAgent, originUrl, poToken, cookieHeader)
                )
            }
            for (a in adaptiveAudioCandidates.take(2)) {
                crossClientVideoPool.audioCandidates.add(
                    PooledFormatCandidate(a, videoId, clientTag, userAgent, originUrl, poToken, cookieHeader)
                )
            }
        }

        suspend fun tryMuxedCandidates(): ResolvedAudioStream? {
            for (fmt in muxedVideoCandidates.take(6)) {
                val rawUrl = fmt["url"]?.jsonPrimitive?.contentOrNull
                val rawCipher = fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull
                    ?: fmt["cipher"]?.jsonPrimitive?.contentOrNull
                var resolvedUrl = cipherSolver.decipherFormatUrl(
                    rawUrl = rawUrl,
                    rawCipher = rawCipher,
                    sampleVideoId = videoId,
                    cookieHeader = cookieHeader,
                    allowSlowBootstrap = true
                ) ?: continue
                if (!resolvedUrl.startsWith("https://") || resolvedUrl in excludedUrls) continue
                if (!poToken.isNullOrBlank() && !resolvedUrl.contains("pot=")) {
                    resolvedUrl = YouTubeCipherSolver.replaceQueryParam(resolvedUrl, "pot", poToken)
                }
                if (verifyOrSeed(resolvedUrl)) {
                    val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val baseMime = mime.substringBefore(';').trim().ifBlank { "video/mp4" }
                    val height = fmt["height"]?.jsonPrimitive?.intOrNull ?: 0
                    val width = fmt["width"]?.jsonPrimitive?.intOrNull ?: 0
                    val qualityLabel = DownloadFormatOption.videoQualityLabel(
                        height,
                        fmt["qualityLabel"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    )
                    val bitrateKbps = ((fmt["bitrate"]?.jsonPrimitive?.intOrNull ?: 500_000) / 1000).coerceAtLeast(128)
                    val codec = AudioCodec.fromExtensionOrMime(baseMime).takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.M4A
                    return ResolvedAudioStream(
                        url = resolvedUrl,
                        codec = codec,
                        bitrateKbps = bitrateKbps,
                        expiresAtMs = computeStreamExpiresAtMs(resolvedUrl, 45 * 60_000L),
                        clientUsed = mp4Tag,
                        isVideo = true,
                        mimeType = baseMime,
                        heightPx = height,
                        widthPx = width,
                        qualityLabel = qualityLabel
                    )
                }
            }
            return null
        }

        suspend fun tryAdaptiveCandidates(): ResolvedAudioStream? {
            if (adaptiveVideoCandidates.isEmpty() || adaptiveAudioCandidates.isEmpty()) return null
            var verifiedAudioUrl: String? = null
            var verifiedAudioExpiry = Long.MAX_VALUE
            for (aFmt in adaptiveAudioCandidates.take(3)) {
                val rawUrl = aFmt["url"]?.jsonPrimitive?.contentOrNull
                val rawCipher = aFmt["signatureCipher"]?.jsonPrimitive?.contentOrNull
                    ?: aFmt["cipher"]?.jsonPrimitive?.contentOrNull
                var aUrl = cipherSolver.decipherFormatUrl(
                    rawUrl = rawUrl,
                    rawCipher = rawCipher,
                    sampleVideoId = videoId,
                    cookieHeader = cookieHeader,
                    allowSlowBootstrap = true
                ) ?: continue
                if (!aUrl.startsWith("https://")) continue
                if (!poToken.isNullOrBlank() && !aUrl.contains("pot=")) {
                    aUrl = YouTubeCipherSolver.replaceQueryParam(aUrl, "pot", poToken)
                }
                if (verifyOrSeed(aUrl)) {
                    verifiedAudioUrl = aUrl
                    verifiedAudioExpiry = computeStreamExpiresAtMs(aUrl, 45 * 60_000L)
                    break
                }
            }
            if (verifiedAudioUrl == null) return null

            for (vFmt in adaptiveVideoCandidates.take(6)) {
                val rawUrl = vFmt["url"]?.jsonPrimitive?.contentOrNull
                val rawCipher = vFmt["signatureCipher"]?.jsonPrimitive?.contentOrNull
                    ?: vFmt["cipher"]?.jsonPrimitive?.contentOrNull
                var vUrl = cipherSolver.decipherFormatUrl(
                    rawUrl = rawUrl,
                    rawCipher = rawCipher,
                    sampleVideoId = videoId,
                    cookieHeader = cookieHeader,
                    allowSlowBootstrap = true
                ) ?: continue
                if (!vUrl.startsWith("https://") || vUrl in excludedUrls) continue
                if (!poToken.isNullOrBlank() && !vUrl.contains("pot=")) {
                    vUrl = YouTubeCipherSolver.replaceQueryParam(vUrl, "pot", poToken)
                }
                if (verifyOrSeed(vUrl)) {
                    val mime = vFmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val baseMime = mime.substringBefore(';').trim().ifBlank { "video/mp4" }
                    val height = vFmt["height"]?.jsonPrimitive?.intOrNull ?: 0
                    val width = vFmt["width"]?.jsonPrimitive?.intOrNull ?: 0
                    val qualityLabel = DownloadFormatOption.videoQualityLabel(
                        height,
                        vFmt["qualityLabel"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    )
                    val bitrateKbps = ((vFmt["bitrate"]?.jsonPrimitive?.intOrNull ?: 800_000) / 1000).coerceAtLeast(128)
                    val codec = AudioCodec.fromExtensionOrMime(baseMime).takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.M4A
                    return ResolvedAudioStream(
                        url = vUrl,
                        codec = codec,
                        bitrateKbps = bitrateKbps,
                        expiresAtMs = minOf(computeStreamExpiresAtMs(vUrl, 45 * 60_000L), verifiedAudioExpiry),
                        clientUsed = adpTag,
                        isVideo = true,
                        mimeType = baseMime,
                        companionAudioUrl = verifiedAudioUrl,
                        heightPx = height,
                        widthPx = width,
                        qualityLabel = qualityLabel
                    )
                }
            }
            return null
        }

        val bestMuxedHeight = muxedVideoCandidates.firstOrNull()?.get("height")?.jsonPrimitive?.intOrNull ?: 0
        val bestAdaptiveHeight = adaptiveVideoCandidates.firstOrNull()?.get("height")?.jsonPrimitive?.intOrNull ?: 0
        // For default startup (preferredHeightPx <= 0), prefer progressive MP4 (single stream, instant
        // playback, guaranteed lip-sync & universal hardware decode). Honor adaptive first when the user
        // picks an explicit resolution tier or no muxed stream is available.
        val preferAdaptiveFirst = adaptiveVideoCandidates.isNotEmpty() && (
            muxedVideoCandidates.isEmpty() ||
                (preferredHeightPx > 0 && rankHeight(bestAdaptiveHeight) < rankHeight(bestMuxedHeight))
            )

        if (preferAdaptiveFirst) {
            tryAdaptiveCandidates()?.let { return it }
            tryMuxedCandidates()?.let { return it }
        } else {
            tryMuxedCandidates()?.let { return it }
            tryAdaptiveCandidates()?.let { return it }
        }

        // Fallback to HLS manifest verified to contain a video variant (RESOLUTION=)
        val hlsTag = "$clientTag-VHLS"
        val hls = streamingData["hlsManifestUrl"]?.jsonPrimitive?.contentOrNull
        if (!hls.isNullOrBlank() && hls.startsWith("https://") && !isClientExcluded(hlsTag, excludedClients)) {
            val finalHls = cipherSolver.transformNParamInUrl(
                url = hls,
                sampleVideoId = videoId,
                cookieHeader = cookieHeader,
                allowSlowBootstrap = true
            )
            StreamRequestHeadersRegistry.register(finalHls, userAgent, originUrl)
            if (finalHls !in excludedUrls &&
                verifyHlsHasVideoVariant(finalHls, userAgent, originUrl) &&
                verifyOrSeed(finalHls)
            ) {
                return ResolvedAudioStream(
                    url = finalHls,
                    codec = AudioCodec.HLS,
                    bitrateKbps = 1_200,
                    expiresAtMs = computeStreamExpiresAtMs(finalHls, 30 * 60_000L),
                    clientUsed = hlsTag,
                    isVideo = true,
                    mimeType = "application/x-mpegURL",
                    heightPx = 0,
                    qualityLabel = "AUTO"
                )
            }
        }

        error("No accessible video formats returned by $clientTag")
    }

    private suspend fun extractStreamFromPlayerResponse(
        videoId: String,
        root: JsonObject,
        clientTag: String,
        userAgent: String,
        originUrl: String?,
        poToken: String? = null,
        cookieHeader: String? = null,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet()
    ): ResolvedAudioStream {
        val playability = root["playabilityStatus"] as? JsonObject
        val status = playability?.get("status")?.jsonPrimitive?.contentOrNull
        if (status != null && status != "OK" && status != "LIVE_STREAM_OFFLINE") {
            val reason = playability["reason"]?.jsonPrimitive?.contentOrNull ?: status
            error("Playability $status: $reason")
        }

        val streamingData = root["streamingData"] as? JsonObject ?: error("Missing streamingData")
        val adaptive = (streamingData["adaptiveFormats"] as? JsonArray)?.toList().orEmpty()
        val progressive = (streamingData["formats"] as? JsonArray)?.toList().orEmpty()
        val isNativeDirectClient = clientTag == "ANDROID_VR" || clientTag == "IOS" || clientTag == "ANDROID"

        fun verifyOrSeed(url: String): Boolean {
            StreamRequestHeadersRegistry.register(url, userAgent, originUrl)
            return streamOpeningSeeder?.invoke(videoId, url)
                ?: verifyStreamAccessible(url, userAgent, originUrl)
        }

        // 1. Prefer audio-only adaptive streams with url or signatureCipher
        val rawAudioCandidates = (adaptive + progressive)
            .mapNotNull { it as? JsonObject }
            .filter { fmt ->
                val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val hasUrl = !fmt["url"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                val hasCipher = !fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() ||
                    !fmt["cipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                (hasUrl || hasCipher) && mime.startsWith("audio/")
            }
        val audioCandidates = selectAudioStreamCandidates(
            candidates = rawAudioCandidates,
            maxAudioBitrateKbps = maxAudioBitrateKbpsProvider?.invoke()
        )

        for (fmt in audioCandidates.take(6)) {
            val rawUrl = fmt["url"]?.jsonPrimitive?.contentOrNull
            val rawCipher = fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull
                ?: fmt["cipher"]?.jsonPrimitive?.contentOrNull
            var resolvedUrl = cipherSolver.decipherFormatUrl(
                rawUrl = rawUrl,
                rawCipher = rawCipher,
                sampleVideoId = videoId,
                cookieHeader = cookieHeader,
                allowSlowBootstrap = !isNativeDirectClient || !rawCipher.isNullOrBlank()
            ) ?: continue
            if (!resolvedUrl.startsWith("https://") || resolvedUrl in excludedUrls) continue
            if (!poToken.isNullOrBlank() && !resolvedUrl.contains("pot=")) {
                resolvedUrl = YouTubeCipherSolver.replaceQueryParam(resolvedUrl, "pot", poToken)
            }
            if (verifyOrSeed(resolvedUrl)) {
                val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val bitrateKbps = ((fmt["bitrate"]?.jsonPrimitive?.intOrNull ?: 128_000) / 1000).coerceAtLeast(64)
                val codec = AudioCodec.fromExtensionOrMime(mime)
                return ResolvedAudioStream(
                    url = resolvedUrl,
                    codec = if (codec == AudioCodec.UNKNOWN) AudioCodec.M4A else codec,
                    bitrateKbps = bitrateKbps,
                    expiresAtMs = computeStreamExpiresAtMs(resolvedUrl, 45 * 60_000L),
                    clientUsed = clientTag
                )
            }
        }

        // 2. Try HLS manifest when audio adaptiveFormats are SABR-only or ciphered
        val hlsTag = "$clientTag-HLS"
        val hls = streamingData["hlsManifestUrl"]?.jsonPrimitive?.contentOrNull
        if (!hls.isNullOrBlank() && hls.startsWith("https://") && !isClientExcluded(hlsTag, excludedClients)) {
            val finalHls = cipherSolver.transformNParamInUrl(
                url = hls,
                sampleVideoId = videoId,
                cookieHeader = cookieHeader,
                allowSlowBootstrap = !isNativeDirectClient
            )
            if (finalHls !in excludedUrls && verifyOrSeed(finalHls)) {
                return ResolvedAudioStream(
                    url = finalHls,
                    codec = AudioCodec.HLS,
                    bitrateKbps = 192,
                    expiresAtMs = computeStreamExpiresAtMs(finalHls, 30 * 60_000L),
                    clientUsed = hlsTag
                )
            }
        }

        // 3. Fallback to muxed progressive formats containing AAC/Opus audio (e.g. itag=18 when adaptiveFormats uses SABR)
        val mp4Tag = "$clientTag-MP4"
        if (!isClientExcluded(mp4Tag, excludedClients)) {
            val muxedAudioCandidates = progressive
                .mapNotNull { it as? JsonObject }
                .filter { fmt ->
                    val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val hasAudioTrack = mime.contains("mp4a", ignoreCase = true) ||
                        mime.contains("opus", ignoreCase = true) ||
                        mime.contains("aac", ignoreCase = true)
                    val hasUrl = !fmt["url"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                    val hasCipher = !fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank() ||
                        !fmt["cipher"]?.jsonPrimitive?.contentOrNull.isNullOrBlank()
                    (hasUrl || hasCipher) && hasAudioTrack
                }
                .sortedBy { fmt -> fmt["bitrate"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE }

            for (fmt in muxedAudioCandidates.take(2)) {
                val rawUrl = fmt["url"]?.jsonPrimitive?.contentOrNull
                val rawCipher = fmt["signatureCipher"]?.jsonPrimitive?.contentOrNull
                    ?: fmt["cipher"]?.jsonPrimitive?.contentOrNull
                var resolvedUrl = cipherSolver.decipherFormatUrl(
                    rawUrl = rawUrl,
                    rawCipher = rawCipher,
                    sampleVideoId = videoId,
                    cookieHeader = cookieHeader,
                    allowSlowBootstrap = !isNativeDirectClient || !rawCipher.isNullOrBlank()
                ) ?: continue
                if (!resolvedUrl.startsWith("https://") || resolvedUrl in excludedUrls) continue
                if (!poToken.isNullOrBlank() && !resolvedUrl.contains("pot=")) {
                    resolvedUrl = YouTubeCipherSolver.replaceQueryParam(resolvedUrl, "pot", poToken)
                }
                if (verifyOrSeed(resolvedUrl)) {
                    val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    val codec = AudioCodec.fromExtensionOrMime(mime).takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.M4A
                    return ResolvedAudioStream(
                        url = resolvedUrl,
                        codec = codec,
                        bitrateKbps = ((fmt["bitrate"]?.jsonPrimitive?.intOrNull ?: 128_000) / 1000).coerceIn(64, 192),
                        expiresAtMs = computeStreamExpiresAtMs(resolvedUrl, 45 * 60_000L),
                        clientUsed = mp4Tag
                    )
                }
            }
        }

        error("No accessible audio formats returned by $clientTag")
    }

    private fun ensureVisitorData(sampleVideoId: String): String? {
        cachedVisitorData?.takeIf { it.isNotBlank() }?.let { return it }

        val fromVisitorEndpoint = runCatching {
            val payload = buildJsonObject {
                putJsonObject("context") {
                    putJsonObject("client") {
                        put("clientName", "WEB_REMIX")
                        put("clientVersion", WEB_REMIX_VERSION)
                        put("hl", "en")
                        put("gl", "US")
                    }
                }
            }.toString()
            val root = executeInnerTubePost(
                url = "$YT_BASE/youtubei/v1/visitor_id?prettyPrint=false",
                jsonBody = payload,
                includeAuth = false
            )
            (root["responseContext"] as? JsonObject)
                ?.get("visitorData")?.jsonPrimitive?.contentOrNull
        }.getOrNull()

        if (!fromVisitorEndpoint.isNullOrBlank()) {
            cachedVisitorData = fromVisitorEndpoint
            return fromVisitorEndpoint
        }

        val fromEmbed = runCatching {
            val req = Request.Builder()
                .url("https://www.youtube.com/embed/$sampleVideoId?hl=en")
                .header("User-Agent", USER_AGENT_WEB)
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val html = resp.body?.string().orEmpty()
                Regex(""""VISITOR_DATA"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1)
                    ?: Regex(""""visitorData"\s*:\s*"([^"]+)"""").find(html)?.groupValues?.get(1)
            }
        }.getOrNull()

        if (!fromEmbed.isNullOrBlank()) {
            cachedVisitorData = fromEmbed
        }
        return cachedVisitorData
    }

    private suspend fun resolveViaWatchHtmlFallback(
        videoId: String,
        includeAuth: Boolean,
        cookieHeader: String? = null,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet(),
        preferVideo: Boolean = false,
        preferredHeightPx: Int = 0
    ): ResolvedAudioStream? {
        val watchTargets = buildList {
            if (preferVideo) {
                add(Triple("https://www.youtube.com/embed/$videoId?hl=en", USER_AGENT_WEB, YT_BASE))
            }
            add(Triple("https://www.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1", USER_AGENT_WEB, YT_BASE))
            add(Triple("https://m.youtube.com/watch?v=$videoId&bpctr=9999999999&has_verified=1", USER_AGENT_MWEB, "https://m.youtube.com"))
        }
        for ((url, ua, origin) in watchTargets) {
            val clientTag = when {
                url.contains("/embed/") -> "EMBED-HTML"
                origin.contains("m.youtube") -> "MWEB-HTML"
                else -> "WEB-HTML"
            }
            if (isClientExcluded(clientTag, excludedClients)) continue
            val result = runCatching {
                val reqBuilder = Request.Builder()
                    .url(url)
                    .header("User-Agent", ua)
                    .header("Accept-Language", "en-US,en;q=0.9")
                    .get()
                if (includeAuth && !cookieHeader.isNullOrBlank()) {
                    reqBuilder.header("Cookie", cookieHeader)
                }
                val html = http.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    resp.body?.string().orEmpty()
                }
                val prJson = extractInitialPlayerResponseJson(html) ?: return@runCatching null
                val root = json.parseToJsonElement(prJson).jsonObject
                if (preferVideo) {
                    extractVideoStreamFromPlayerResponse(
                        videoId = videoId,
                        root = root,
                        clientTag = clientTag,
                        userAgent = ua,
                        originUrl = origin,
                        cookieHeader = cookieHeader,
                        excludedClients = excludedClients,
                        excludedUrls = excludedUrls,
                        preferredHeightPx = preferredHeightPx
                    )
                } else {
                    extractStreamFromPlayerResponse(
                        videoId = videoId,
                        root = root,
                        clientTag = clientTag,
                        userAgent = ua,
                        originUrl = origin,
                        cookieHeader = cookieHeader,
                        excludedClients = excludedClients,
                        excludedUrls = excludedUrls
                    )
                }
            }.getOrNull()
            if (result != null) return result
        }
        return null
    }

    internal fun verifyHlsHasVideoVariant(
        url: String,
        userAgent: String,
        originUrl: String? = null
    ): Boolean {
        return runCatching {
            val effectiveUa = userAgentForStreamUrl(url).ifBlank { userAgent }
            val effectiveOrigin = originForStreamUrl(url) ?: originUrl
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", effectiveUa)
                .get()
            if (!effectiveOrigin.isNullOrBlank()) {
                reqBuilder.header("Origin", effectiveOrigin)
                reqBuilder.header("Referer", "$effectiveOrigin/")
            }
            probeHttp.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code !in 200..299) return@use false
                val manifestText = resp.body?.string().orEmpty()
                hlsManifestHasVideoVariant(manifestText)
            }
        }.getOrDefault(false)
    }

    internal fun verifyStreamAccessible(
        url: String,
        userAgent: String,
        originUrl: String? = null,
        hlsDepth: Int = 0
    ): Boolean {
        return runCatching {
            val effectiveUa = userAgentForStreamUrl(url).ifBlank { userAgent }
            val effectiveOrigin = originForStreamUrl(url) ?: originUrl
            val isHls = isHlsStreamUrl(url)

            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", effectiveUa)
                .get()
            if (!effectiveOrigin.isNullOrBlank()) {
                reqBuilder.header("Origin", effectiveOrigin)
                reqBuilder.header("Referer", "$effectiveOrigin/")
            }
            if (!isHls) {
                reqBuilder.header("Range", "bytes=0-1023")
            }

            probeHttp.newCall(reqBuilder.build()).execute().use { resp ->
                if (resp.code !in 200..299) return@use false
                val contentType = resp.header("Content-Type").orEmpty().lowercase()
                if (contentType.startsWith("text/html")) return@use false

                if (!isHls) {
                    val firstByte = resp.body?.byteStream()?.read() ?: -1
                    return@use firstByte != -1
                }

                // For HLS manifests, verify the playlist is valid #EXTM3U AND its child variant/segment returns 200..299!
                val manifestText = resp.body?.string().orEmpty()
                if (!manifestText.trimStart().startsWith("#EXTM3U")) return@use false
                val childTarget = extractFirstHlsTargetUrl(url, manifestText) ?: return@use false
                if (hlsDepth < 2 && childTarget.isPlaylist) {
                    return@use verifyStreamAccessible(
                        url = childTarget.url,
                        userAgent = userAgentForStreamUrl(childTarget.url),
                        originUrl = originForStreamUrl(childTarget.url) ?: effectiveOrigin,
                        hlsDepth = hlsDepth + 1
                    )
                }

                val segReq = Request.Builder()
                    .url(childTarget.url)
                    .header("User-Agent", userAgentForStreamUrl(childTarget.url))
                    .header("Range", "bytes=0-1023")
                    .get()
                (originForStreamUrl(childTarget.url) ?: effectiveOrigin)?.let { segOrigin ->
                    segReq.header("Origin", segOrigin)
                    segReq.header("Referer", "$segOrigin/")
                }
                probeHttp.newCall(segReq.build()).execute().use { segResp ->
                    if (segResp.code !in 200..299) return@use false
                    val segType = segResp.header("Content-Type").orEmpty().lowercase()
                    if (segType.startsWith("text/html")) return@use false
                    (segResp.body?.byteStream()?.read() ?: -1) != -1
                }
            }
        }.getOrDefault(false)
    }

    private suspend fun resolveViaPublicFallbacks(
        videoId: String,
        timeoutMs: Long = 4_000L,
        excludedClients: Set<String> = emptySet(),
        excludedUrls: Set<String> = emptySet(),
        preferVideo: Boolean = false,
        preferredHeightPx: Int = 0
    ): ResolvedAudioStream = coroutineScope {
        val winner = CompletableDeferred<ResolvedAudioStream?>()
        val jobs = buildList {
            if (!isClientExcluded("Piped", excludedClients)) {
                pipedHealthTracker.filterHealthy(PIPED_INSTANCES).forEach { base ->
                    add(launch(Dispatchers.IO) {
                        val hit = if (preferVideo) {
                            fetchPipedVideoStream(base, videoId, excludedUrls, preferredHeightPx)
                        } else {
                            fetchPipedStream(base, videoId, excludedUrls)
                        }
                        if (hit != null) {
                            pipedHealthTracker.markSuccess(base)
                            winner.complete(hit)
                        } else {
                            pipedHealthTracker.markFailure(base)
                        }
                    })
                }
            }
            if (!isClientExcluded("Invidious", excludedClients)) {
                invidiousHealthTracker.filterHealthy(INVIDIOUS_INSTANCES).forEach { base ->
                    add(launch(Dispatchers.IO) {
                        val hit = if (preferVideo) {
                            fetchInvidiousVideoStream(base, videoId, excludedUrls, preferredHeightPx)
                        } else {
                            fetchInvidiousStream(base, videoId, excludedUrls)
                        }
                        if (hit != null) {
                            invidiousHealthTracker.markSuccess(base)
                            winner.complete(hit)
                        } else {
                            invidiousHealthTracker.markFailure(base)
                        }
                    })
                }
            }
        }
        val resolved = if (jobs.isEmpty()) null else withTimeoutOrNull(timeoutMs) {
            val checker = launch {
                jobs.forEach { it.join() }
                winner.complete(null)
            }
            val hit = winner.await()
            checker.cancel()
            hit
        }
        jobs.forEach { it.cancel() }
        resolved ?: error("Public fallbacks could not resolve $videoId")
    }

    private fun fetchPipedVideoStream(
        base: String,
        videoId: String,
        excludedUrls: Set<String> = emptySet(),
        preferredHeightPx: Int = 0
    ): ResolvedAudioStream? {
        val req = Request.Builder()
            .url("$base/streams/$videoId")
            .header("User-Agent", USER_AGENT_WEB)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val videoStreams = obj.optJSONArray("videoStreams") ?: JSONArray()
                var bestUrl: String? = null
                var bestRank = Int.MAX_VALUE
                var bestBr = 0
                var bestHeight = 0
                var bestWidth = 0
                var bestMime = "video/mp4"
                var bestOnlyUrl: String? = null
                var bestOnlyRank = Int.MAX_VALUE
                var bestOnlyBr = 0
                var bestOnlyHeight = 0
                var bestOnlyWidth = 0
                var bestOnlyMime = "video/mp4"

                fun heightDistance(h: Int): Int = when {
                    preferredHeightPx > 0 && h > 0 -> kotlin.math.abs(h - preferredHeightPx)
                    preferredHeightPx > 0 -> 100_000
                    h > 0 -> h
                    else -> 50_000
                }

                for (i in 0 until videoStreams.length()) {
                    val s = videoStreams.optJSONObject(i) ?: continue
                    val url = s.optString("url")
                    if (!url.startsWith("https://") || url in excludedUrls) continue
                    val fullMime = s.optString("mimeType", "video/mp4")
                    val mime = fullMime.substringBefore(';').trim()
                    val codecStr = s.optString("codec", "")
                    if (YouTubeVideoSearchHelper.isAv1Codec(fullMime, codecStr)) continue
                    val height = s.optInt("height", 0)
                    val width = s.optInt("width", 0)
                    val br = s.optInt("bitrate", 0)
                    val codecPenalty = YouTubeVideoSearchHelper.videoCodecCompatibilityRank(fullMime, codecStr) * 10
                    val rank = heightDistance(height) * 100 + codecPenalty
                    if (!s.optBoolean("videoOnly", true)) {
                        if (rank < bestRank || (rank == bestRank && br in 1 until bestBr)) {
                            bestRank = rank
                            bestUrl = url
                            bestBr = br
                            bestHeight = height
                            bestWidth = width
                            bestMime = mime.ifBlank { "video/mp4" }
                        }
                    } else if (rank < bestOnlyRank || (rank == bestOnlyRank && br in 1 until bestOnlyBr)) {
                        bestOnlyRank = rank
                        bestOnlyUrl = url
                        bestOnlyBr = br
                        bestOnlyHeight = height
                        bestOnlyWidth = width
                        bestOnlyMime = mime.ifBlank { "video/mp4" }
                    }
                }

                val preferOnly = bestOnlyUrl != null && (bestUrl == null || (preferredHeightPx > 0 && heightDistance(bestOnlyHeight) < heightDistance(bestHeight)))

                fun verifyFallbackUrl(url: String): Boolean {
                    StreamRequestHeadersRegistry.register(url, USER_AGENT_WEB, null)
                    return (streamOpeningSeeder?.invoke(videoId, url) == true) || verifyStreamAccessibleForDownload(url)
                }

                fun tryBestMuxed(): ResolvedAudioStream? {
                    val url = bestUrl ?: return null
                    if (!verifyFallbackUrl(url)) return null
                    return ResolvedAudioStream(
                        url = url,
                        codec = if (isHlsStreamUrl(url)) AudioCodec.HLS else AudioCodec.M4A,
                        bitrateKbps = if (bestBr > 0) (bestBr / 1000).coerceAtLeast(128) else 1_000,
                        expiresAtMs = computeStreamExpiresAtMs(url, 45 * 60_000L),
                        clientUsed = "Piped-V",
                        isVideo = true,
                        mimeType = bestMime,
                        heightPx = bestHeight,
                        widthPx = bestWidth,
                        qualityLabel = DownloadFormatOption.videoQualityLabel(bestHeight)
                    )
                }

                fun tryBestAdaptive(): ResolvedAudioStream? {
                    val url = bestOnlyUrl ?: return null
                    val audioStreams = obj.optJSONArray("audioStreams") ?: JSONArray()
                    var companionUrl: String? = null
                    var bestAudioBr = -1
                    for (i in 0 until audioStreams.length()) {
                        val a = audioStreams.optJSONObject(i) ?: continue
                        val aUrl = a.optString("url")
                        val br = a.optInt("bitrate", 0)
                        val mime = a.optString("mimeType").lowercase()
                        val bonus = if (mime.contains("mp4")) 200_000 else 0
                        if (aUrl.startsWith("https://") && !isHlsStreamUrl(aUrl) && br + bonus > bestAudioBr) {
                            bestAudioBr = br + bonus
                            companionUrl = aUrl
                        }
                    }
                    if (companionUrl == null) return null
                    val audioOk = verifyFallbackUrl(companionUrl)
                    val videoOk = audioOk && verifyFallbackUrl(url)
                    if (!videoOk) return null
                    return ResolvedAudioStream(
                        url = url,
                        codec = AudioCodec.fromExtensionOrMime(bestOnlyMime).takeIf { c -> c != AudioCodec.UNKNOWN } ?: AudioCodec.M4A,
                        bitrateKbps = if (bestOnlyBr > 0) (bestOnlyBr / 1000).coerceAtLeast(128) else 1_000,
                        expiresAtMs = computeStreamExpiresAtMs(url, 45 * 60_000L),
                        clientUsed = "Piped-VADP",
                        isVideo = true,
                        mimeType = bestOnlyMime,
                        companionAudioUrl = companionUrl,
                        heightPx = bestOnlyHeight,
                        widthPx = bestOnlyWidth,
                        qualityLabel = DownloadFormatOption.videoQualityLabel(bestOnlyHeight)
                    )
                }

                if (preferOnly) {
                    tryBestAdaptive()?.let { return@use it }
                    tryBestMuxed()?.let { return@use it }
                } else {
                    tryBestMuxed()?.let { return@use it }
                    tryBestAdaptive()?.let { return@use it }
                }

                val hlsUrl = obj.optString("hls").takeIf {
                    it.startsWith("https://") &&
                        it !in excludedUrls &&
                        verifyHlsHasVideoVariant(it, USER_AGENT_WEB)
                }
                if (hlsUrl != null) {
                    val ok = verifyFallbackUrl(hlsUrl)
                    if (ok) {
                        return@use ResolvedAudioStream(
                            url = hlsUrl,
                            codec = AudioCodec.HLS,
                            bitrateKbps = 1_000,
                            expiresAtMs = computeStreamExpiresAtMs(hlsUrl, 45 * 60_000L),
                            clientUsed = "Piped-VHLS",
                            isVideo = true,
                            mimeType = "application/x-mpegURL",
                            heightPx = 0,
                            qualityLabel = "AUTO"
                        )
                    }
                }
                null
            }
        }.getOrNull()
    }

    private fun fetchInvidiousVideoStream(
        base: String,
        videoId: String,
        excludedUrls: Set<String> = emptySet(),
        preferredHeightPx: Int = 0
    ): ResolvedAudioStream? {
        val req = Request.Builder()
            .url("$base/api/v1/videos/$videoId")
            .header("User-Agent", USER_AGENT_WEB)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JSONObject(resp.body?.string().orEmpty())

                fun heightDistance(h: Int): Int = when {
                    preferredHeightPx > 0 && h > 0 -> kotlin.math.abs(h - preferredHeightPx)
                    preferredHeightPx > 0 -> 100_000
                    h > 0 -> h
                    else -> 50_000
                }

                val formatStreams = obj.optJSONArray("formatStreams") ?: JSONArray()
                var bestUrl: String? = null
                var bestRank = Int.MAX_VALUE
                var bestHeight = 0
                var bestWidth = 0
                var bestType = "video/mp4"
                for (i in 0 until formatStreams.length()) {
                    val f = formatStreams.optJSONObject(i) ?: continue
                    val type = f.optString("type").substringBefore(';').trim()
                    val url = f.optString("url")
                    if (!type.startsWith("video/") || !url.startsWith("https://") || url in excludedUrls) continue
                    val qualityLabel = f.optString("qualityLabel")
                    val sizeParts = f.optString("size").split('x')
                    val rawW = sizeParts.getOrNull(0)?.toIntOrNull() ?: 0
                    val rawH = sizeParts.getOrNull(1)?.toIntOrNull() ?: 0
                    val height = Regex("""(\d{3,4})p""").find(qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: rawH
                    val mp4Penalty = if (type.contains("mp4", ignoreCase = true)) 0 else 25
                    val rank = heightDistance(height) * 100 + mp4Penalty
                    if (rank < bestRank) {
                        bestRank = rank
                        bestUrl = url
                        bestHeight = height
                        bestWidth = rawW
                        bestType = type
                    }
                }

                val adaptive = obj.optJSONArray("adaptiveFormats") ?: JSONArray()
                var adpVideoUrl: String? = null
                var adpVideoType = "video/mp4"
                var adpVideoHeight = 0
                var adpVideoWidth = 0
                var adpVideoRank = Int.MAX_VALUE
                var adpAudioUrl: String? = null
                var adpAudioScore = Int.MIN_VALUE
                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val fullType = f.optString("type")
                    val type = fullType.substringBefore(';').trim()
                    val url = f.optString("url")
                    if (!url.startsWith("https://") || isHlsStreamUrl(url)) continue
                    if (type.startsWith("video/") && url !in excludedUrls) {
                        if (YouTubeVideoSearchHelper.isAv1Codec(fullType)) continue
                        val qualityLabel = f.optString("qualityLabel")
                        val sizeParts = f.optString("size").split('x')
                        val rawW = sizeParts.getOrNull(0)?.toIntOrNull() ?: 0
                        val rawH = sizeParts.getOrNull(1)?.toIntOrNull() ?: 0
                        val height = Regex("""(\d{3,4})p""").find(qualityLabel)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: rawH
                        val codecPenalty = YouTubeVideoSearchHelper.videoCodecCompatibilityRank(fullType) * 10
                        val rank = heightDistance(height) * 100 + codecPenalty
                        if (rank < adpVideoRank) {
                            adpVideoRank = rank
                            adpVideoUrl = url
                            adpVideoHeight = height
                            adpVideoWidth = rawW
                            adpVideoType = type
                        }
                    } else if (type.startsWith("audio/")) {
                        val br = f.optString("bitrate").toIntOrNull() ?: 0
                        val aacBonus = if (type.contains("mp4", ignoreCase = true)) 200_000 else 0
                        if (aacBonus + br > adpAudioScore) {
                            adpAudioScore = aacBonus + br
                            adpAudioUrl = url
                        }
                    }
                }

                fun verifyInvUrl(url: String): Boolean {
                    StreamRequestHeadersRegistry.register(url, USER_AGENT_WEB, null)
                    return (streamOpeningSeeder?.invoke(videoId, url) == true) || verifyStreamAccessibleForDownload(url)
                }

                fun tryBestMuxed(): ResolvedAudioStream? {
                    val url = bestUrl ?: return null
                    if (!verifyInvUrl(url)) return null
                    return ResolvedAudioStream(
                        url = url,
                        codec = AudioCodec.fromExtensionOrMime(bestType).takeIf { c -> c != AudioCodec.UNKNOWN } ?: AudioCodec.M4A,
                        bitrateKbps = 1_000,
                        expiresAtMs = computeStreamExpiresAtMs(url, 45 * 60_000L),
                        clientUsed = "Invidious-V",
                        isVideo = true,
                        mimeType = bestType,
                        heightPx = bestHeight,
                        widthPx = bestWidth,
                        qualityLabel = DownloadFormatOption.videoQualityLabel(bestHeight)
                    )
                }

                fun tryBestAdaptive(): ResolvedAudioStream? {
                    val vUrl = adpVideoUrl ?: return null
                    val aUrl = adpAudioUrl ?: return null
                    val audioOk = verifyInvUrl(aUrl)
                    val videoOk = audioOk && verifyInvUrl(vUrl)
                    if (!videoOk) return null
                    return ResolvedAudioStream(
                        url = vUrl,
                        codec = AudioCodec.fromExtensionOrMime(adpVideoType).takeIf { c -> c != AudioCodec.UNKNOWN } ?: AudioCodec.M4A,
                        bitrateKbps = 1_000,
                        expiresAtMs = computeStreamExpiresAtMs(vUrl, 45 * 60_000L),
                        clientUsed = "Invidious-VADP",
                        isVideo = true,
                        mimeType = adpVideoType,
                        companionAudioUrl = aUrl,
                        heightPx = adpVideoHeight,
                        widthPx = adpVideoWidth,
                        qualityLabel = DownloadFormatOption.videoQualityLabel(adpVideoHeight)
                    )
                }

                val preferOnly = adpVideoUrl != null && adpAudioUrl != null &&
                    (bestUrl == null || (preferredHeightPx > 0 && heightDistance(adpVideoHeight) < heightDistance(bestHeight)))
                if (preferOnly) {
                    tryBestAdaptive()?.let { return@use it }
                    tryBestMuxed()?.let { return@use it }
                } else {
                    tryBestMuxed()?.let { return@use it }
                    tryBestAdaptive()?.let { return@use it }
                }
                null
            }
        }.getOrNull()
    }

    private fun fetchPipedStream(
        base: String,
        videoId: String,
        excludedUrls: Set<String> = emptySet()
    ): ResolvedAudioStream? {
        val req = Request.Builder()
            .url("$base/streams/$videoId")
            .header("User-Agent", USER_AGENT_WEB)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val audioStreams = obj.optJSONArray("audioStreams") ?: JSONArray()
                var bestUrl: String? = null
                var bestBr = 0
                var bestMime = ""
                for (i in 0 until audioStreams.length()) {
                    val s = audioStreams.optJSONObject(i) ?: continue
                    val url = s.optString("url")
                    val br = s.optInt("bitrate", 0)
                    if (url.startsWith("https://") && url !in excludedUrls && br >= bestBr) {
                        bestUrl = url
                        bestBr = br
                        bestMime = s.optString("mimeType", "audio/mp4")
                    }
                }
                val finalUrl = bestUrl ?: obj.optString("hls").takeIf { it.startsWith("https://") && it !in excludedUrls }
                finalUrl?.takeIf {
                    streamOpeningSeeder?.invoke(videoId, it) ?: verifyStreamAccessible(it, USER_AGENT_WEB)
                }?.let {
                    val resolvedCodec = if (isHlsStreamUrl(it)) {
                        AudioCodec.HLS
                    } else {
                        AudioCodec.fromExtensionOrMime(bestMime).takeIf { c -> c != AudioCodec.UNKNOWN } ?: AudioCodec.M4A
                    }
                    ResolvedAudioStream(
                        url = it,
                        codec = resolvedCodec,
                        bitrateKbps = (bestBr / 1000).coerceAtLeast(128),
                        expiresAtMs = computeStreamExpiresAtMs(it, 45 * 60_000L),
                        clientUsed = "Piped"
                    )
                }
            }
        }.getOrNull()
    }

    private fun fetchInvidiousStream(
        base: String,
        videoId: String,
        excludedUrls: Set<String> = emptySet()
    ): ResolvedAudioStream? {
        val req = Request.Builder()
            .url("$base/api/v1/videos/$videoId")
            .header("User-Agent", USER_AGENT_WEB)
            .header("Accept", "application/json")
            .build()
        return runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = JSONObject(resp.body?.string().orEmpty())
                val adaptive = obj.optJSONArray("adaptiveFormats") ?: JSONArray()
                var bestUrl: String? = null
                var bestBr = 0
                var bestType = ""
                for (i in 0 until adaptive.length()) {
                    val f = adaptive.optJSONObject(i) ?: continue
                    val type = f.optString("type")
                    val url = f.optString("url")
                    val br = f.optString("bitrate").toIntOrNull() ?: 0
                    if (type.startsWith("audio/") && url.startsWith("https://") && url !in excludedUrls && br >= bestBr) {
                        bestUrl = url
                        bestBr = br
                        bestType = type
                    }
                }
                bestUrl?.takeIf {
                    streamOpeningSeeder?.invoke(videoId, it) ?: verifyStreamAccessible(it, USER_AGENT_WEB)
                }?.let {
                    ResolvedAudioStream(
                        url = it,
                        codec = AudioCodec.fromExtensionOrMime(bestType).takeIf { c -> c != AudioCodec.UNKNOWN } ?: AudioCodec.M4A,
                        bitrateKbps = (bestBr / 1000).coerceAtLeast(128),
                        expiresAtMs = computeStreamExpiresAtMs(it, 45 * 60_000L),
                        clientUsed = "Invidious"
                    )
                }
            }
        }.getOrNull()
    }

    private fun executeInnerTubePost(
        url: String,
        jsonBody: String,
        includeAuth: Boolean,
        userAgent: String = USER_AGENT_WEB,
        clientNameHeader: String = "67",
        clientVersionHeader: String = WEB_REMIX_VERSION,
        originUrl: String? = YTM_BASE,
        visitorData: String? = cachedVisitorData
    ): JsonObject {
        val builder = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
            .header("User-Agent", userAgent)
            .header("Content-Type", "application/json")
            .header("X-YouTube-Client-Name", clientNameHeader)
            .header("X-YouTube-Client-Version", clientVersionHeader)

        if (!visitorData.isNullOrBlank()) {
            builder.header("X-Goog-Visitor-Id", visitorData)
        }

        if (!originUrl.isNullOrBlank()) {
            builder.header("Origin", originUrl)
            builder.header("Referer", "$originUrl/")
        }

        if (includeAuth) {
            val cookieHeader = authCookieStore.getCookieHeader()
            val authOrigin = originUrl ?: YTM_BASE
            if (!cookieHeader.isNullOrBlank()) {
                builder.header("Cookie", cookieHeader)
                builder.header("X-Goog-AuthUser", "0")
                builder.header("X-Origin", authOrigin)
                AuthCookieStore.computeAuthorizationHeader(cookieHeader, authOrigin)?.let { authHeader ->
                    builder.header("Authorization", authHeader)
                }
            }
        }

        http.newCall(builder.build()).execute().use { resp ->
            val raw = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                if (resp.code == 401 || resp.code == 403 || resp.code == 400) {
                    logger.log("InnerTube", "HTTP ${resp.code} on ${url.substringBefore('?')} (client=$clientNameHeader)")
                }
                error("InnerTube HTTP ${resp.code}")
            }
            val parsed = json.parseToJsonElement(raw).jsonObject
            extractAndCacheVisitorData(parsed)
            return parsed
        }
    }

    private fun extractAndCacheVisitorData(root: JsonObject) {
        val vd = (root["responseContext"] as? JsonObject)
            ?.get("visitorData")?.jsonPrimitive?.contentOrNull
        if (!vd.isNullOrBlank()) {
            cachedVisitorData = vd
        }
    }

    private fun buildWebRemixBody(
        browseId: String? = null,
        params: String? = null,
        continuation: String? = null
    ): String {
        return buildJsonObject {
            putJsonObject("context") {
                putWebRemixClientContext()
            }
            if (!browseId.isNullOrBlank()) put("browseId", browseId)
            if (!params.isNullOrBlank()) put("params", params)
            if (!continuation.isNullOrBlank()) put("continuation", continuation)
        }.toString()
    }

    private fun kotlinx.serialization.json.JsonObjectBuilder.putWebRemixClientContext() {
        putJsonObject("client") {
            put("clientName", "WEB_REMIX")
            put("clientVersion", WEB_REMIX_VERSION)
            cachedVisitorData?.takeIf { it.isNotBlank() }?.let { put("visitorData", it) }
            put("hl", "en")
            put("gl", "US")
        }
    }

    private data class PlayerClientProfile(
        val clientName: String,
        val clientId: String,
        val clientVersion: String,
        val deviceMake: String?,
        val deviceModel: String?,
        val osName: String?,
        val osVersion: String?,
        val androidSdkVersion: Int?,
        val userAgent: String,
        val endpointBase: String,
        val originUrl: String?,
        val useAuth: Boolean,
        val needsSignatureTimestamp: Boolean,
        val sendVisitorData: Boolean,
        val thirdPartyEmbedUrl: String? = null
    )

    companion object {
        private const val YT_BASE = "https://www.youtube.com"
        private const val YTM_BASE = "https://music.youtube.com"
        private const val WEB_REMIX_VERSION = "1.20260311.01.00"
        private const val WEB_VERSION = "2.20260311.01.00"
        private const val WEB_EMBEDDED_VERSION = "1.20260311.01.00"
        private const val MWEB_VERSION = "2.20260311.01.00"
        private const val IOS_VERSION = "20.10.4"
        private const val ANDROID_VR_VERSION = "1.71.26"
        private const val ANDROID_VERSION = "20.10.38"
        private const val ANDROID_TESTSUITE_VERSION = "1.9"
        private const val TVHTML5_VERSION = "7.20260311.12.00"
        private const val TVHTML5_SIMPLY_EMBEDDED_VERSION = "2.0"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private const val USER_AGENT_WEB =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"
        const val USER_AGENT_MWEB =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Mobile Safari/537.36"
        private const val USER_AGENT_TV =
            "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
        private const val USER_AGENT_IOS =
            "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        private const val USER_AGENT_ANDROID_VR =
            "com.google.android.apps.youtube.vr.oculus/1.71.26 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        private const val USER_AGENT_ANDROID =
            "com.google.android.youtube/20.10.38 (Linux; U; Android 14) gzip"
        private const val USER_AGENT_ANDROID_TESTSUITE =
            "com.google.android.youtube/1.9 (Linux; U; Android 11) gzip"
        private const val USER_AGENT_ANDROID_MUSIC =
            "com.google.android.apps.youtube.music/7.16.53 (Linux; U; Android 14) gzip"

        private val PIPED_INSTANCES = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi-libre.kavin.rocks",
            "https://pipedapi.leptons.xyz",
            "https://api.piped.private.coffee",
            "https://pipedapi.ducks.party"
        )

        private val INVIDIOUS_INSTANCES = listOf(
            "https://yt.chocolatemoo53.com",
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://invidious.tiekoetter.com",
            "https://yewtu.be"
        )

        fun extractInitialPlayerResponseJson(html: String): String? {
            val match = Regex("""(?:var\s+|window\[['"])?ytInitialPlayerResponse(?:['"]\])?\s*=\s*\{""").find(html)
                ?: return null
            val openIndex = html.indexOf('{', match.range.first)
            if (openIndex < 0) return null
            var depth = 0
            var inString = false
            var escaped = false
            var i = openIndex
            while (i < html.length) {
                val c = html[i]
                if (escaped) {
                    escaped = false
                    i++
                    continue
                }
                if (c == '\\' && inString) {
                    escaped = true
                    i++
                    continue
                }
                when {
                    c == '"' -> inString = !inString
                    !inString && c == '{' -> depth++
                    !inString && c == '}' -> {
                        depth--
                        if (depth == 0) return html.substring(openIndex, i + 1)
                    }
                }
                i++
            }
            return null
        }

        fun isBotCheckError(message: String?): Boolean {
            if (message.isNullOrBlank()) return false
            return message.contains("not a bot", ignoreCase = true) ||
                message.contains("LOGIN_REQUIRED", ignoreCase = true) ||
                message.contains("Sign in to confirm", ignoreCase = true)
        }

        internal fun formatFriendlyStreamError(err: Throwable?, preferVideo: Boolean): String {
            val msg = err?.message
            return when {
                isBotCheckError(msg) ->
                    if (preferVideo) {
                        "YouTube requested sign-in to stream video on this network. Open Settings to sign in with Google."
                    } else {
                        "Unable to load audio stream for this track right now."
                    }
                msg.isNullOrBlank() ->
                    if (preferVideo) "Unable to load music video stream right now."
                    else "No playable audio stream available"
                else -> msg
            }
        }

        private const val YTM_SEARCH_VIDEOS_PARAMS = "EgWKAQIQAWoKEAMQBBAJEAoQBQ=="
        private const val CLIENT_COOLDOWN_MS = 45_000L
        private const val CIPHER_INVALIDATE_COOLDOWN_MS = 2 * 60_000L
        private const val HEDGED_REQUEST_DELAY_MS = 120L
        private const val REMAINING_PROFILE_STAGGER_MS = 180L
        private val EXPIRE_PARAM_REGEX = Regex("""(?:[?&]expire=|/expire/)(\d{9,12})""")

        internal fun computeStreamExpiresAtMs(
            url: String,
            defaultTtlMs: Long,
            nowMs: Long = System.currentTimeMillis()
        ): Long {
            val defaultExpiry = nowMs + defaultTtlMs
            val expireSec = EXPIRE_PARAM_REGEX.find(url)?.groupValues?.getOrNull(1)?.toLongOrNull()
                ?: return defaultExpiry
            val rawExpiryMs = expireSec * 1000L
            val urlExpiryWithMargin = rawExpiryMs - 120_000L
            return if (urlExpiryWithMargin <= nowMs) {
                minOf(defaultExpiry, rawExpiryMs)
            } else {
                minOf(defaultExpiry, urlExpiryWithMargin)
            }
        }

        internal fun reorderClientNames(
            baseOrder: List<String>,
            preferredClient: String?,
            cooldownUntilMs: Map<String, Long>,
            excludedClients: Set<String>,
            nowMs: Long = System.currentTimeMillis()
        ): List<String> {
            val allowed = baseOrder.filter { !isClientExcluded(it, excludedClients) }
            val (healthy, cooled) = allowed.partition { (cooldownUntilMs[it] ?: 0L) <= nowMs }
            val promotedHealthy = if (preferredClient != null && preferredClient in healthy) {
                listOf(preferredClient) + healthy.filterNot { it == preferredClient }
            } else {
                healthy
            }
            val sortedCooled = cooled.sortedBy { cooldownUntilMs[it] ?: Long.MAX_VALUE }
            return promotedHealthy + sortedCooled
        }

        internal data class HlsTarget(val url: String, val isPlaylist: Boolean)

        internal fun isClientExcluded(clientTag: String, excludedClients: Set<String>): Boolean {
            if (clientTag in excludedClients) return true
            val baseClient = clientTag.substringBefore('-')
            return baseClient != clientTag && baseClient in excludedClients
        }

        internal fun extractFirstHlsTargetUrl(playlistUrl: String, manifestText: String): HlsTarget? {
            val baseHttpUrl = playlistUrl.toHttpUrlOrNull() ?: return null
            var nextIsVariantPlaylist = false
            for (rawLine in manifestText.lineSequence()) {
                val line = rawLine.trim()
                if (line.isEmpty()) continue
                if (line.startsWith("#")) {
                    if (line.startsWith("#EXT-X-STREAM-INF")) {
                        nextIsVariantPlaylist = true
                    } else if (line.startsWith("#EXT-X-MAP:")) {
                        val mapUri = Regex("""URI="([^"]+)"""").find(line)?.groupValues?.getOrNull(1)
                        val resolvedMap = mapUri?.let { baseHttpUrl.resolve(it)?.toString() }
                        if (!resolvedMap.isNullOrBlank()) {
                            return HlsTarget(url = resolvedMap, isPlaylist = false)
                        }
                    }
                    continue
                }
                val resolvedUrl = baseHttpUrl.resolve(line)?.toString() ?: continue
                val isVariant = nextIsVariantPlaylist || resolvedUrl.contains(".m3u8", ignoreCase = true)
                return HlsTarget(url = resolvedUrl, isPlaylist = isVariant)
            }
            return null
        }

        fun extractClientTagFromStreamUrl(url: String): String? {
            return when {
                matchesClientTag(url, "TVHTML5_SIMPLY_EMBEDDED_PLAYER") -> "TVHTML5_SIMPLY_EMBEDDED_PLAYER"
                matchesClientTag(url, "WEB_EMBEDDED_PLAYER") -> "WEB_EMBEDDED_PLAYER"
                matchesClientTag(url, "ANDROID_TESTSUITE") -> "ANDROID_TESTSUITE"
                matchesClientTag(url, "ANDROID_VR") -> "ANDROID_VR"
                matchesClientTag(url, "IOS") && isHlsStreamUrl(url) -> "IOS-HLS"
                matchesClientTag(url, "IOS") -> "IOS"
                matchesClientTag(url, "ANDROID_MUSIC") -> "ANDROID_MUSIC"
                matchesClientTag(url, "ANDROID") -> "ANDROID"
                matchesClientTag(url, "WEB_REMIX") -> "WEB_REMIX"
                matchesClientTag(url, "MWEB") -> "MWEB"
                matchesClientTag(url, "WEB") -> "WEB"
                matchesClientTag(url, "TVHTML5") -> "TVHTML5"
                url.contains("manifest.googlevideo.com", ignoreCase = true) -> "IOS-HLS"
                else -> null
            }
        }

        fun isHlsStreamUrl(url: String): Boolean {
            return url.contains(".m3u8", ignoreCase = true) ||
                url.contains("/hls_", ignoreCase = true) ||
                url.contains("manifest.googlevideo.com", ignoreCase = true) ||
                url.contains("media-streaming.soundcloud", ignoreCase = true)
        }

        private fun isYouTubeHlsUrl(url: String): Boolean {
            return isHlsStreamUrl(url) &&
                (url.contains("googlevideo.com", ignoreCase = true) || url.contains("youtube.com", ignoreCase = true))
        }

        fun isWatchPageUrl(url: String): Boolean {
            val lower = url.lowercase()
            return lower.contains("youtube.com/watch") ||
                lower.contains("youtu.be/")
        }

        private val MUXED_VIDEO_ITAGS = setOf(18, 22, 37, 38, 43, 44, 45, 46, 59, 78)

        internal fun isMuxedVideoFormat(itag: Int?, mimeType: String): Boolean {
            val lower = mimeType.lowercase()
            if (!lower.startsWith("video/")) return false
            if (itag != null && itag in MUXED_VIDEO_ITAGS) return true
            return lower.contains("mp4a") || lower.contains("aac") || lower.contains("opus") || lower.contains("vorbis")
        }

        internal fun hlsManifestHasVideoVariant(manifestText: String): Boolean {
            if (!manifestText.trimStart().startsWith("#EXTM3U")) return false
            return manifestText.lineSequence().any { raw ->
                val line = raw.trim()
                line.startsWith("#EXT-X-STREAM-INF") && line.contains("RESOLUTION=", ignoreCase = true)
            }
        }

        private fun matchesClientTag(url: String, clientTag: String): Boolean {
            if (url.contains("/c/$clientTag/") || url.endsWith("/c/$clientTag")) return true
            val encodedRegex = Regex("""(?:^|[?&])c(?:=|%3D)${Regex.escape(clientTag)}(?:$|[&#])""")
            return encodedRegex.containsMatchIn(url)
        }

        fun isGoogleVideoPlaybackUrl(url: String): Boolean {
            val lower = url.lowercase(java.util.Locale.US)
            return (lower.startsWith("https://") || lower.startsWith("http://")) &&
                lower.contains("googlevideo.com") &&
                lower.contains("/videoplayback") &&
                !isHlsStreamUrl(url)
        }

        fun userAgentForStreamUrl(url: String): String {
            return when {
                url.contains("soundcloud", ignoreCase = true) ||
                    url.contains("sndcdn", ignoreCase = true) ||
                    url.contains("saavncdn", ignoreCase = true) ||
                    url.contains("audius", ignoreCase = true) -> USER_AGENT_WEB
                matchesClientTag(url, "TVHTML5_SIMPLY_EMBEDDED_PLAYER") ||
                    matchesClientTag(url, "TVHTML5") -> USER_AGENT_TV
                matchesClientTag(url, "WEB_EMBEDDED_PLAYER") -> USER_AGENT_WEB
                matchesClientTag(url, "ANDROID_TESTSUITE") -> USER_AGENT_ANDROID_TESTSUITE
                matchesClientTag(url, "ANDROID_VR") -> USER_AGENT_ANDROID_VR
                matchesClientTag(url, "IOS") -> USER_AGENT_IOS
                matchesClientTag(url, "ANDROID_MUSIC") -> USER_AGENT_ANDROID_MUSIC
                matchesClientTag(url, "ANDROID") -> USER_AGENT_ANDROID
                matchesClientTag(url, "MWEB") -> USER_AGENT_MWEB
                isYouTubeHlsUrl(url) -> USER_AGENT_IOS
                else -> USER_AGENT_WEB
            }
        }

        internal fun selectAudioStreamCandidates(
            candidates: List<JsonObject>,
            maxAudioBitrateKbps: Int?
        ): List<JsonObject> {
            if (candidates.isEmpty()) return emptyList()
            val scored: (JsonObject) -> Int = { fmt ->
                val br = fmt["bitrate"]?.jsonPrimitive?.intOrNull ?: 0
                val mime = fmt["mimeType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val opusBonus = if (mime.contains("opus", ignoreCase = true)) 15_000 else 0
                br + opusBonus
            }
            if (maxAudioBitrateKbps == null || maxAudioBitrateKbps <= 0) {
                return candidates.sortedByDescending(scored)
            }
            val maxBps = maxAudioBitrateKbps * 1000
            val withinCap = candidates.filter { fmt ->
                val br = fmt["averageBitrate"]?.jsonPrimitive?.intOrNull
                    ?.takeIf { it > 0 }
                    ?: fmt["bitrate"]?.jsonPrimitive?.intOrNull
                    ?: 0
                br in 1..maxBps
            }
            val overCap = candidates.filterNot { it in withinCap }
            return if (withinCap.isNotEmpty()) {
                withinCap.sortedByDescending(scored) + overCap.sortedBy { it["bitrate"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE }
            } else {
                candidates.sortedBy { it["bitrate"]?.jsonPrimitive?.intOrNull ?: Int.MAX_VALUE }
            }
        }

        internal fun selectCompanionAudioForHeight(
            audioCandidates: List<DownloadFormatOption>,
            targetExt: String,
            heightPx: Int
        ): DownloadFormatOption? {
            val matching = if (targetExt.equals("webm", ignoreCase = true)) {
                audioCandidates.filter {
                    !it.isVideo && (
                        it.ext.equals("webm", ignoreCase = true) ||
                            it.ext.equals("opus", ignoreCase = true) ||
                            it.codec == AudioCodec.OPUS ||
                            it.mimeType.equals("audio/webm", ignoreCase = true)
                        )
                }
            } else {
                audioCandidates.filter {
                    !it.isVideo && it.ext.equals("m4a", ignoreCase = true)
                }
            }
            if (matching.isEmpty()) return null
            return when {
                heightPx in 1..240 -> matching.minByOrNull { it.bitrateKbps }
                heightPx in 241..480 -> {
                    val midTier = matching.filter { it.bitrateKbps <= 96 }
                    if (midTier.isNotEmpty()) {
                        midTier.minByOrNull { kotlin.math.abs(it.bitrateKbps - 72) }
                    } else {
                        matching.minByOrNull { it.bitrateKbps }
                    }
                }
                else -> matching.maxByOrNull { it.bitrateKbps }
            }
        }

        internal fun isMp4VideoOption(opt: DownloadFormatOption): Boolean {
            return opt.container.equals("MP4", ignoreCase = true) ||
                opt.ext.equals("mp4", ignoreCase = true) ||
                opt.mimeType.contains("mp4", ignoreCase = true)
        }

        internal fun isAvcOrProgressiveMp4(opt: DownloadFormatOption): Boolean {
            if (!isMp4VideoOption(opt)) return false
            if (!opt.isAdaptiveVideo) return true
            return opt.id.contains("_avc_", ignoreCase = true)
        }

        internal fun videoDownloadFormatScore(opt: DownloadFormatOption): Int {
            val mp4Bonus = if (isMp4VideoOption(opt)) 50_000_000 else 0
            val avcBonus = if (isAvcOrProgressiveMp4(opt)) 20_000_000 else 0
            val progressiveBonus = if (!opt.isAdaptiveVideo) 10_000_000 else 0
            val sizeBonus = if (opt.estimatedSizeBytes > 0L) 1_000_000 else 0
            return mp4Bonus + avcBonus + progressiveBonus + sizeBonus + opt.bitrateKbps
        }

        internal fun dedupeAndSortDownloadFormats(raw: List<DownloadFormatOption>): List<DownloadFormatOption> {
            val audioDeduped = raw.filter { !it.isVideo }
                .groupBy { opt ->
                    val tier = ((opt.bitrateKbps + 8) / 16) * 16
                    "${opt.container.uppercase(java.util.Locale.US)}_$tier"
                }
                .values
                .map { group ->
                    group.maxByOrNull { (if (it.estimatedSizeBytes > 0L) 1_000_000 else 0) + it.bitrateKbps }!!
                }
                .sortedWith(
                    compareBy<DownloadFormatOption> {
                        when {
                            it.ext.equals("m4a", ignoreCase = true) -> 0
                            it.ext.equals("webm", ignoreCase = true) -> 1
                            it.ext.equals("opus", ignoreCase = true) || it.ext.equals("ogg", ignoreCase = true) -> 2
                            it.ext.equals("flac", ignoreCase = true) -> -1
                            else -> 3
                        }
                    }.thenByDescending { it.bitrateKbps }
                )
                .take(10)

            val videoDeduped = raw.filter { opt ->
                opt.isVideo && (!opt.isAdaptiveVideo || opt.companionAudioUrl.isNotBlank())
            }
                .groupBy { opt ->
                    val containerKey = opt.container.uppercase(java.util.Locale.US).ifBlank { opt.ext.uppercase(java.util.Locale.US) }
                    opt.heightPx.takeIf { it > 0 }?.let { h -> "h_${h}_$containerKey" } ?: "${opt.label}_$containerKey"
                }
                .values
                .map { group ->
                    // Prefer H.264/progressive within MP4 and highest-scoring valid stream within each container+height pair
                    group.maxByOrNull { opt -> videoDownloadFormatScore(opt) }!!
                }
                .sortedWith(
                    compareByDescending<DownloadFormatOption> { it.heightPx }
                        .thenBy { if (isMp4VideoOption(it)) 0 else 1 }
                )
                .take(24)

            return audioDeduped + videoDeduped
        }

        internal fun rankAudioRetryCandidates(
            candidates: List<DownloadFormatOption>,
            preferredContainer: String? = null,
            preferredBitrateKbps: Int = 0
        ): List<DownloadFormatOption> {
            val wantExt = preferredContainer?.trim()?.trimStart('.')?.lowercase(java.util.Locale.US)
            return candidates.sortedWith(
                compareBy<DownloadFormatOption> { opt ->
                    when {
                        !wantExt.isNullOrBlank() && (opt.ext.equals(wantExt, ignoreCase = true) || opt.container.equals(wantExt, ignoreCase = true)) -> 0
                        opt.ext.equals("m4a", ignoreCase = true) -> 1
                        opt.ext.equals("webm", ignoreCase = true) -> 2
                        opt.ext.equals("opus", ignoreCase = true) || opt.ext.equals("ogg", ignoreCase = true) -> 3
                        else -> 4
                    }
                }.thenBy { opt ->
                    if (preferredBitrateKbps > 0) kotlin.math.abs(opt.bitrateKbps - preferredBitrateKbps) else -opt.bitrateKbps
                }.thenByDescending { it.estimatedSizeBytes > 0L }
            )
        }

        internal fun rankVideoRetryCandidates(
            candidates: List<DownloadFormatOption>,
            targetHeightPx: Int,
            preferredContainer: String? = null
        ): List<DownloadFormatOption> {
            val wantExt = preferredContainer?.trim()?.trimStart('.')?.lowercase(java.util.Locale.US)
            val wantMp4 = wantExt.isNullOrBlank() || wantExt == "mp4"
            return candidates.sortedWith(
                compareBy<DownloadFormatOption> { opt ->
                    when {
                        targetHeightPx > 0 && opt.heightPx == targetHeightPx && (!wantMp4 || isAvcOrProgressiveMp4(opt)) -> 0
                        targetHeightPx > 0 && opt.heightPx == targetHeightPx && (!wantMp4 || isMp4VideoOption(opt)) -> 1
                        targetHeightPx > 0 && opt.heightPx == targetHeightPx -> 2
                        targetHeightPx > 0 && opt.heightPx in (targetHeightPx - 120)..targetHeightPx && isMp4VideoOption(opt) -> 3
                        targetHeightPx > 0 && opt.heightPx in (targetHeightPx - 120)..targetHeightPx -> 4
                        targetHeightPx > 0 && isMp4VideoOption(opt) -> 5
                        targetHeightPx > 0 -> 6
                        else -> 0
                    }
                }.thenBy { opt ->
                    if (targetHeightPx > 0) kotlin.math.abs(opt.heightPx - targetHeightPx) else -opt.heightPx
                }.thenBy { opt ->
                    when {
                        !wantExt.isNullOrBlank() && (opt.ext.equals(wantExt, ignoreCase = true) || opt.container.equals(wantExt, ignoreCase = true)) && isAvcOrProgressiveMp4(opt) -> 0
                        !wantExt.isNullOrBlank() && (opt.ext.equals(wantExt, ignoreCase = true) || opt.container.equals(wantExt, ignoreCase = true)) -> 1
                        isAvcOrProgressiveMp4(opt) -> 2
                        isMp4VideoOption(opt) -> 3
                        else -> 4
                    }
                }.thenBy { opt -> if (!opt.isAdaptiveVideo) 0 else 1 }
            )
        }

        fun originForStreamUrl(url: String): String? {
            return when {
                matchesClientTag(url, "WEB_REMIX") -> YTM_BASE
                matchesClientTag(url, "TVHTML5_SIMPLY_EMBEDDED_PLAYER") ||
                    matchesClientTag(url, "WEB_EMBEDDED_PLAYER") ||
                    matchesClientTag(url, "TVHTML5") ||
                    matchesClientTag(url, "MWEB") ||
                    matchesClientTag(url, "WEB") -> YT_BASE
                else -> null
            }
        }
    }
}
