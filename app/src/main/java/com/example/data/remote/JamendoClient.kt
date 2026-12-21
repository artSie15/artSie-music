package com.example.data.remote

import com.example.data.model.AudioCodec
import com.example.data.model.OpenMusicProvider
import com.example.data.model.ResolvedAudioStream
import com.example.data.model.ServerUrlValidator
import com.example.data.model.SourceTestResult
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.data.remote.OpenMusicHttpUtil.boolVal
import com.example.data.remote.OpenMusicHttpUtil.intVal
import com.example.data.remote.OpenMusicHttpUtil.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class JamendoTrackBundle(
    val track: Track,
    val resolved: ResolvedAudioStream
)

/**
 * Official Jamendo API v3.0 client for Creative Commons music streaming and
 * artist-permitted downloads (`audiodownload_allowed == true`).
 */
class JamendoClient(
    sharedHttpClient: OkHttpClient,
    private val clientIdProvider: () -> String?
) {
    private val http: OkHttpClient = sharedHttpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val cachedStreams = ConcurrentHashMap<String, Pair<Long, ResolvedAudioStream>>()

    suspend fun testConnection(): SourceTestResult = withContext(Dispatchers.IO) {
        val clientId = clientIdProvider()?.takeIf { ServerUrlValidator.isConfiguredClientId(it) }
            ?: return@withContext SourceTestResult(
                OpenMusicProvider.JAMENDO,
                false,
                "Add JAMENDO_CLIENT_ID in the AI Studio Secrets panel first."
            )
        val url = "$TRACKS_URL?client_id=${OpenMusicHttpUtil.encodeQuery(clientId)}&format=json&limit=1"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                val body = OpenMusicHttpUtil.readBoundedString(resp.body?.byteStream(), OpenMusicHttpUtil.MAX_ERROR_BYTES)
                if (!resp.isSuccessful) {
                    return@use SourceTestResult(OpenMusicProvider.JAMENDO, false, "Jamendo returned HTTP ${resp.code}.")
                }
                val err = parseHeaderError(body)
                if (err != null) {
                    SourceTestResult(OpenMusicProvider.JAMENDO, false, "Jamendo: $err")
                } else {
                    SourceTestResult(OpenMusicProvider.JAMENDO, true, "Connected to Jamendo API v3.0.")
                }
            }
        }.getOrElse { err ->
            SourceTestResult(OpenMusicProvider.JAMENDO, false, err.message?.take(100) ?: "Could not reach Jamendo.")
        }
    }

    suspend fun searchTracks(query: String, limit: Int = 18): Result<List<JamendoTrackBundle>> =
        fetchTracks(
            params = mapOf(
                "search" to query.trim(),
                "limit" to limit.coerceIn(1, 30).toString(),
                "order" to "relevance",
                "audioformat" to "mp32",
                "audiodlformat" to "mp32",
                "imagesize" to "600"
            )
        )

    suspend fun getTrendingTracks(limit: Int = 16): Result<List<JamendoTrackBundle>> =
        fetchTracks(
            params = mapOf(
                "limit" to limit.coerceIn(1, 30).toString(),
                "order" to "popularity_week",
                "audioformat" to "mp32",
                "audiodlformat" to "mp32",
                "imagesize" to "600"
            )
        )

    suspend fun getMixTracks(seedTags: List<String>, limit: Int = 16): Result<List<JamendoTrackBundle>> {
        val tag = seedTags.firstOrNull { it.isNotBlank() }?.trim()
        val params = LinkedHashMap<String, String>()
        params["limit"] = limit.coerceIn(1, 30).toString()
        params["audioformat"] = "mp32"
        params["audiodlformat"] = "mp32"
        params["imagesize"] = "600"
        if (!tag.isNullOrBlank()) {
            params["fuzzytags"] = tag.lowercase(Locale.US).replace(' ', '+')
            params["order"] = "popularity_month"
        } else {
            params["order"] = "buzzrate"
        }
        return fetchTracks(params)
    }

    suspend fun resolveStream(track: Track, forceRefresh: Boolean = false): Result<ResolvedAudioStream> =
        withContext(Dispatchers.IO) {
            val jamId = extractTrackId(track)
                ?: return@withContext Result.failure(IOException("Invalid Jamendo track ID."))
            val now = System.currentTimeMillis()
            if (!forceRefresh) {
                val hit = cachedStreams[jamId]
                if (hit != null && now - hit.first < CACHE_TTL_MS) {
                    return@withContext Result.success(hit.second)
                }
            }
            val bundles = fetchTracks(
                params = mapOf(
                    "id" to jamId,
                    "audioformat" to if (forceRefresh) "mp31" else "mp32",
                    "audiodlformat" to "mp32",
                    "imagesize" to "600"
                )
            ).getOrElse { return@withContext Result.failure(it) }
            val match = bundles.firstOrNull()?.resolved
                ?: return@withContext Result.failure(IOException("Track is no longer available on Jamendo."))
            Result.success(match)
        }

    fun peekCached(track: Track): ResolvedAudioStream? {
        val jamId = extractTrackId(track) ?: return null
        val hit = cachedStreams[jamId] ?: return null
        return if (System.currentTimeMillis() - hit.first < CACHE_TTL_MS) hit.second else null
    }

    private suspend fun fetchTracks(params: Map<String, String>): Result<List<JamendoTrackBundle>> =
        withContext(Dispatchers.IO) {
            val clientId = clientIdProvider()?.takeIf { ServerUrlValidator.isConfiguredClientId(it) }
                ?: return@withContext Result.failure(IOException("Jamendo requires JAMENDO_CLIENT_ID in AI Studio Secrets."))
            val url = buildString {
                append(TRACKS_URL)
                append("?client_id=").append(OpenMusicHttpUtil.encodeQuery(clientId))
                append("&format=json")
                for ((k, v) in params) {
                    if (v.isBlank()) continue
                    append('&').append(k).append('=').append(OpenMusicHttpUtil.encodeQuery(v))
                }
            }
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    val body = OpenMusicHttpUtil.readBoundedString(resp.body?.byteStream())
                    if (!resp.isSuccessful) {
                        throw IOException("Jamendo returned HTTP ${resp.code}.")
                    }
                    parseHeaderError(body)?.let { throw IOException("Jamendo: $it") }
                    val parsed = parseTracksResponse(body)
                    val now = System.currentTimeMillis()
                    if (cachedStreams.size > 300) cachedStreams.clear()
                    parsed.forEach { bundle ->
                        val jamId = bundle.track.id.removePrefix("jam_")
                        cachedStreams[jamId] = now to bundle.resolved
                    }
                    parsed
                }
            }
        }

    companion object {
        const val HOST = "api.jamendo.com"
        private const val TRACKS_URL = "https://api.jamendo.com/v3.0/tracks/"
        private const val CACHE_TTL_MS = 30L * 60L * 1000L

        fun shareUrl(jamId: String): String =
            "https://www.jamendo.com/track/${OpenMusicHttpUtil.encodePathSegment(jamId.removePrefix("jam_"))}"

        internal fun extractTrackId(track: Track): String? = when {
            track.uri.startsWith("jam://track/") -> track.uri.removePrefix("jam://track/")
            track.id.startsWith("jam_") -> track.id.removePrefix("jam_")
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() }

        internal fun parseHeaderError(rawJson: String): String? {
            val root = runCatching { OpenMusicHttpUtil.json.parseToJsonElement(rawJson) }.getOrNull() as? JsonObject
                ?: return null
            val headers = root["headers"] as? JsonObject ?: return null
            val status = headers.str("status")
            if (status.equals("failed", ignoreCase = true) || (headers.intVal("code") ?: 0) != 0) {
                return headers.str("error_message") ?: "API request failed"
            }
            return null
        }

        internal fun parseTracksResponse(rawJson: String): List<JamendoTrackBundle> {
            val root = runCatching { OpenMusicHttpUtil.json.parseToJsonElement(rawJson) }.getOrNull() as? JsonObject
                ?: return emptyList()
            val results = root["results"] as? JsonArray ?: return emptyList()
            val out = ArrayList<JamendoTrackBundle>(results.size)
            for (el in results) {
                val obj = el as? JsonObject ?: continue
                val id = obj.str("id") ?: continue
                val title = obj.str("name") ?: continue
                val artist = obj.str("artist_name") ?: "Jamendo Artist"
                val album = obj.str("album_name") ?: "Single"
                val rawAudio = obj.str("audio")?.let(::upgradeJamendoHttps)
                    ?.takeIf { ServerUrlValidator.isSafeHttpUrl(it) } ?: continue
                val dlAllowed = obj.boolVal("audiodownload_allowed") ?: false
                val rawDl = if (dlAllowed) {
                    obj.str("audiodownload")?.let(::upgradeJamendoHttps)
                        ?.takeIf { ServerUrlValidator.isSafeHttpUrl(it) }
                } else {
                    null
                }
                val durationSec = obj.intVal("duration") ?: 0
                val artwork = obj.str("album_image", "image")?.let(::upgradeJamendoHttps)
                    ?.takeIf { ServerUrlValidator.isSafeHttpUrl(it) }
                val year = obj.str("releasedate")?.take(4)?.toIntOrNull()?.takeIf { it in 1900..2100 } ?: 2024
                val position = obj.intVal("position") ?: 1

                val track = Track(
                    id = "jam_$id",
                    title = title,
                    artist = artist,
                    albumArtist = artist,
                    album = album,
                    trackNumber = position.coerceAtLeast(1),
                    durationMs = durationSec.coerceAtLeast(0) * 1000L,
                    uri = "jam://track/$id",
                    artworkUri = artwork,
                    folderPath = OpenMusicProvider.JAMENDO.displayName,
                    fileName = "${title.take(40)}.mp3",
                    sourceType = SourceType.STREAMING,
                    codec = AudioCodec.MP3,
                    sampleRateHz = 44100,
                    bitDepth = 16,
                    bitrateKbps = 192,
                    genre = "Creative Commons",
                    year = year
                )
                val resolved = ResolvedAudioStream(
                    streamUrl = rawAudio,
                    downloadUrl = rawDl,
                    downloadAllowed = dlAllowed && rawDl != null,
                    downloadBlockedReason = if (!dlAllowed || rawDl == null) {
                        "This Jamendo artist has disabled downloads for '${title}'."
                    } else null,
                    codec = AudioCodec.MP3,
                    sampleRateHz = 44100,
                    bitDepth = 16,
                    bitrateKbps = 192,
                    durationMs = track.durationMs,
                    fileName = "${title.take(40)}.mp3"
                )
                out.add(JamendoTrackBundle(track, resolved))
            }
            return out.distinctBy { it.track.id }
        }

        private fun upgradeJamendoHttps(url: String): String =
            if (url.startsWith("http://", ignoreCase = true) && url.contains("jamendo.com", ignoreCase = true)) {
                "https://" + url.substring(7)
            } else url
    }
}
