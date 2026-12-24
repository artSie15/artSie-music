package com.example.data.remote

import com.example.data.local.DiscordArtworkSource
import com.example.data.local.DiscordStatusType
import com.example.data.local.IntegrationsStore
import com.example.data.local.IntegrationsUiState
import com.example.data.model.Track
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Discord profile verification and Rich Presence Gateway client.
 * Never logs Discord tokens or Authorization headers.
 * Stops cleanly on pause, disconnect, disable, or auth rejection (4004).
 */
class DiscordPresenceClient(
    private val httpClient: OkHttpClient,
    private val logger: DiagnosticLogger
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var isIdentified = false
    @Volatile
    private var activeTokenHash: Int = 0
    @Volatile
    private var lastSequence: Int? = null
    @Volatile
    private var pendingPresenceJson: String? = null
    private var heartbeatJob: Job? = null
    private val artworkCache = LinkedHashMap<String, String>()

    suspend fun verifyToken(token: String): Result<String> = withContext(Dispatchers.IO) {
        val clean = token.trim().removeSurrounding("\"")
        if (clean.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Token cannot be empty"))
        }
        runCatching {
            val request = Request.Builder()
                .url("https://discord.com/api/v10/users/@me")
                .header("Authorization", clean)
                .header("Accept", "application/json")
                .header("User-Agent", DISCORD_USER_AGENT)
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("Discord rejected token (HTTP ${response.code})")
                }
                val json = JSONObject(body)
                val globalName = json.optString("global_name").trim()
                val username = json.optString("username").trim()
                val display = globalName.ifBlank { username }.ifBlank { "Discord Account" }
                logger.log("Discord", "Verified Discord account")
                display
            }
        }
    }

    fun updatePresence(
        token: String?,
        state: IntegrationsUiState,
        track: Track?,
        isPlaying: Boolean,
        positionMs: Long,
        audioQualityLabel: String?,
        outputDeviceLabel: String?
    ) {
        val cleanToken = token?.trim()?.removeSurrounding("\"").orEmpty()
        if (cleanToken.isEmpty() || !state.isDiscordConnected || !state.discordPresenceEnabled) {
            clearAndDisconnect()
            return
        }

        if (track == null || !isPlaying) {
            sendEmptyPresenceIfConnected(state.discordCustomStatus)
            return
        }

        scope.launch {
            val artworkUrl = resolveArtworkUrlIfNeeded(track, state.discordArtworkSource)
            val activity = buildActivityObject(
                track = track,
                state = state,
                positionMs = positionMs,
                audioQualityLabel = audioQualityLabel,
                outputDeviceLabel = outputDeviceLabel,
                artworkUrl = artworkUrl
            )
            val presencePayload = JSONObject()
                .put("op", 3)
                .put(
                    "d",
                    JSONObject()
                        .put("since", JSONObject.NULL)
                        .put("activities", JSONArray().put(activity))
                        .put("status", if (state.discordCustomCardEnabled) state.discordCustomStatus.apiValue else "online")
                        .put("afk", false)
                )
                .toString()

            pendingPresenceJson = presencePayload
            ensureGatewayConnected(cleanToken)
            if (isIdentified) {
                webSocket?.send(presencePayload)
            }
        }
    }

    private fun buildActivityObject(
        track: Track,
        state: IntegrationsUiState,
        positionMs: Long,
        audioQualityLabel: String?,
        outputDeviceLabel: String?,
        artworkUrl: String?
    ): JSONObject {
        val title = track.title.ifBlank { "Unknown Track" }
        val artist = track.artist.ifBlank { "Unknown Artist" }
        val album = track.album.takeIf { it.isNotBlank() && !it.equals("Single", ignoreCase = true) }

        val customHeader = if (state.discordCustomCardEnabled && state.discordCustomWording.isNotBlank()) {
            state.discordCustomWording
                .replace("{title}", title)
                .replace("{artist}", artist)
                .replace("{album}", album ?: "Single")
                .take(128)
        } else {
            null
        }

        val activityName = customHeader ?: if (state.discordLeadWithSong) title else "artSie"
        val detailsLine = if (state.discordLeadWithSong) title else artist
        val stateParts = buildList {
            if (state.discordLeadWithSong) {
                add(artist)
            } else {
                add(title)
            }
            if (state.discordShowAudioQuality && !audioQualityLabel.isNullOrBlank()) {
                add(audioQualityLabel)
            }
            if (state.discordShowOutputDevice && !outputDeviceLabel.isNullOrBlank()) {
                add(outputDeviceLabel)
            }
        }
        val stateLine = stateParts.joinToString(" • ").take(128)

        val nowMs = System.currentTimeMillis()
        val startMs = (nowMs - positionMs.coerceAtLeast(0L)).coerceAtLeast(0L)
        val timestamps = JSONObject().put("start", startMs)
        if (track.durationMs > 0L) {
            timestamps.put("end", startMs + track.durationMs)
        }

        val activity = JSONObject()
            .put("name", activityName.take(128))
            .put("type", 2) // Listening
            .put("details", detailsLine.take(128))
            .put("state", stateLine)
            .put("timestamps", timestamps)

        val assets = JSONObject()
        if (!artworkUrl.isNullOrBlank() && artworkUrl.startsWith("https://")) {
            assets.put("large_image", artworkUrl)
        }
        val largeText = buildList {
            if (!album.isNullOrBlank()) add(album)
            if (state.discordShowAudioQuality && !audioQualityLabel.isNullOrBlank()) add(audioQualityLabel)
        }.joinToString(" • ")
        if (largeText.isNotBlank()) {
            assets.put("large_text", largeText.take(128))
        }
        if (assets.length() > 0) {
            activity.put("assets", assets)
        }

        if (state.discordCustomCardEnabled) {
            val buttons = JSONArray()
            val urls = JSONArray()
            val b1Label = state.discordButton1Label.trim().take(32)
            val b1Url = IntegrationsStore.sanitizeHttpUrl(state.discordButton1Url)
            if (b1Label.isNotEmpty() && b1Url.isNotEmpty()) {
                buttons.put(b1Label)
                urls.put(b1Url)
            }
            val b2Label = state.discordButton2Label.trim().take(32)
            val b2Url = IntegrationsStore.sanitizeHttpUrl(state.discordButton2Url)
            if (b2Label.isNotEmpty() && b2Url.isNotEmpty()) {
                buttons.put(b2Label)
                urls.put(b2Url)
            }
            if (buttons.length() > 0) {
                activity.put("buttons", buttons)
                activity.put("metadata", JSONObject().put("button_urls", urls))
            }
        }

        return activity
    }

    private fun resolveArtworkUrlIfNeeded(track: Track, source: DiscordArtworkSource): String? {
        val current = track.artworkUri?.trim()
        if (!current.isNullOrBlank() && current.startsWith("https://")) {
            return current
        }
        val cacheKey = "${source.name}:${track.title}:${track.artist}".lowercase()
        synchronized(artworkCache) {
            artworkCache[cacheKey]?.let { return it }
        }
        val query = "${track.artist} ${track.title}".trim()
        if (query.isBlank()) return null
        val encoded = runCatching { URLEncoder.encode(query, StandardCharsets.UTF_8.name()) }.getOrNull() ?: return null

        val found = when (source) {
            DiscordArtworkSource.ITUNES -> fetchItunesArt(encoded)
            DiscordArtworkSource.DEEZER -> fetchDeezerArt(encoded)
            DiscordArtworkSource.MUSICBRAINZ -> fetchMusicBrainzArt(track)
            DiscordArtworkSource.AUTO -> fetchItunesArt(encoded) ?: fetchDeezerArt(encoded) ?: fetchMusicBrainzArt(track)
        }
        if (!found.isNullOrBlank() && found.startsWith("https://")) {
            synchronized(artworkCache) {
                if (artworkCache.size > 100) {
                    val firstKey = artworkCache.entries.firstOrNull()?.key
                    if (firstKey != null) artworkCache.remove(firstKey)
                }
                artworkCache[cacheKey] = found
            }
            return found
        }
        return null
    }

    private fun fetchItunesArt(encodedQuery: String): String? = runCatching {
        val req = Request.Builder()
            .url("https://itunes.apple.com/search?media=music&limit=1&term=$encodedQuery")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("results")
            val art = arr?.optJSONObject(0)?.optString("artworkUrl100").orEmpty()
            art.takeIf { it.startsWith("https://") }?.replace("100x100bb", "512x512bb")
        }
    }.getOrNull()

    private fun fetchDeezerArt(encodedQuery: String): String? = runCatching {
        val req = Request.Builder()
            .url("https://api.deezer.com/search?limit=1&q=$encodedQuery")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val data = JSONObject(resp.body?.string().orEmpty()).optJSONArray("data")
            val cover = data?.optJSONObject(0)?.optJSONObject("album")?.optString("cover_big").orEmpty()
            cover.takeIf { it.startsWith("https://") }
        }
    }.getOrNull()

    private fun fetchMusicBrainzArt(track: Track): String? = runCatching {
        val q = URLEncoder.encode("recording:\"${track.title}\" AND artist:\"${track.artist}\"", StandardCharsets.UTF_8.name())
        val req = Request.Builder()
            .url("https://musicbrainz.org/ws/2/recording/?fmt=json&limit=1&query=$q")
            .header("User-Agent", "artSie/1.0 (https://artsie.app)")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@use null
            val recordings = JSONObject(resp.body?.string().orEmpty()).optJSONArray("recordings")
            val releaseId = recordings?.optJSONObject(0)
                ?.optJSONArray("releases")
                ?.optJSONObject(0)
                ?.optString("id")
                ?.takeIf { it.isNotBlank() }
                ?: return@use null
            "https://coverartarchive.org/release/$releaseId/front-500"
        }
    }.getOrNull()

    private fun sendEmptyPresenceIfConnected(status: DiscordStatusType) {
        if (!isIdentified || webSocket == null) return
        val payload = JSONObject()
            .put("op", 3)
            .put(
                "d",
                JSONObject()
                    .put("since", JSONObject.NULL)
                    .put("activities", JSONArray())
                    .put("status", status.apiValue)
                    .put("afk", false)
            )
            .toString()
        webSocket?.send(payload)
    }

    @Synchronized
    private fun ensureGatewayConnected(token: String) {
        val tokenHash = token.hashCode()
        if (webSocket != null && activeTokenHash == tokenHash) return
        disconnectInternal()
        activeTokenHash = tokenHash
        val request = Request.Builder()
            .url(GATEWAY_URL)
            .build()
        webSocket = httpClient.newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(ws: WebSocket, text: String) {
                runCatching {
                    val json = JSONObject(text)
                    val op = json.optInt("op", -1)
                    if (!json.isNull("s")) {
                        lastSequence = json.optInt("s")
                    }
                    when (op) {
                        10 -> { // Hello
                            val intervalMs = json.optJSONObject("d")?.optLong("heartbeat_interval", 41250L) ?: 41250L
                            startHeartbeat(ws, intervalMs.coerceAtLeast(10_000L))
                            sendIdentify(ws, token)
                        }
                        0 -> {
                            val event = json.optString("t")
                            if (event == "READY") {
                                isIdentified = true
                                pendingPresenceJson?.let { ws.send(it) }
                                logger.log("Discord", "Rich Presence gateway connected")
                            }
                        }
                        7 -> { // Reconnect
                            ws.close(1000, "Reconnect requested")
                        }
                    }
                }
            }

            override fun onClosing(ws: WebSocket, code: Int, reason: String) {
                ws.close(1000, null)
            }

            override fun onClosed(ws: WebSocket, code: Int, reason: String) {
                if (webSocket === ws) {
                    heartbeatJob?.cancel()
                    webSocket = null
                    isIdentified = false
                    if (code == 4004) {
                        logger.log("Discord", "Gateway authentication failed (4004)")
                    }
                }
            }

            override fun onFailure(ws: WebSocket, t: Throwable, response: Response?) {
                if (webSocket === ws) {
                    heartbeatJob?.cancel()
                    webSocket = null
                    isIdentified = false
                    logger.log("Discord", "Gateway disconnected: ${t.javaClass.simpleName}")
                }
            }
        })
    }

    private fun startHeartbeat(ws: WebSocket, intervalMs: Long) {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                delay(intervalMs)
                val hb = JSONObject()
                    .put("op", 1)
                    .put("d", lastSequence ?: JSONObject.NULL)
                    .toString()
                if (!ws.send(hb)) break
            }
        }
    }

    private fun sendIdentify(ws: WebSocket, token: String) {
        val properties = JSONObject()
            .put("os", "android")
            .put("browser", "artSie")
            .put("device", "artSie")
        val identify = JSONObject()
            .put("op", 2)
            .put(
                "d",
                JSONObject()
                    .put("token", token)
                    .put("intents", 0)
                    .put("properties", properties)
            )
            .toString()
        ws.send(identify)
    }

    @Synchronized
    fun clearAndDisconnect() {
        pendingPresenceJson = null
        sendEmptyPresenceIfConnected(DiscordStatusType.ONLINE)
        disconnectInternal()
    }

    @Synchronized
    private fun disconnectInternal() {
        heartbeatJob?.cancel()
        heartbeatJob = null
        isIdentified = false
        activeTokenHash = 0
        lastSequence = null
        runCatching { webSocket?.close(1000, "Disconnected") }
        webSocket = null
    }

    companion object {
        private const val GATEWAY_URL = "wss://gateway.discord.gg/?v=10&encoding=json"
        private const val DISCORD_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
    }
}
