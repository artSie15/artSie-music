package com.example.data.remote

import com.example.data.local.MusicSourceConfigStore
import com.example.data.model.AudioCodec
import com.example.data.model.JellyfinCredentials
import com.example.data.model.OpenMusicProvider
import com.example.data.model.ResolvedAudioStream
import com.example.data.model.ServerUrlValidator
import com.example.data.model.SourceTestResult
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.data.remote.OpenMusicHttpUtil.intVal
import com.example.data.remote.OpenMusicHttpUtil.longVal
import com.example.data.remote.OpenMusicHttpUtil.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

data class JellyfinAuthOutcome(
    val userId: String,
    val accessToken: String,
    val serverLabel: String
)

/**
 * Official Jellyfin REST API client. Authenticates via `/Users/AuthenticateByName`,
 * stores only the encrypted access token (never the password), and passes tokens
 * exclusively through the `Authorization: MediaBrowser` header on the exact server origin.
 */
class JellyfinClient(
    sharedHttpClient: OkHttpClient,
    private val credentialsProvider: () -> JellyfinCredentials?,
    private val deviceIdProvider: () -> String
) {
    private val http: OkHttpClient = sharedHttpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun authenticate(
        rawBaseUrl: String,
        username: String,
        password: String
    ): Result<JellyfinAuthOutcome> = withContext(Dispatchers.IO) {
        val baseUrl = ServerUrlValidator.normalizeBaseUrl(rawBaseUrl).getOrElse {
            return@withContext Result.failure(it)
        }
        val cleanUser = username.trim()
        if (cleanUser.isBlank()) {
            return@withContext Result.failure(IllegalArgumentException("Enter your Jellyfin username."))
        }
        val deviceId = deviceIdProvider()
        val payload = buildJsonObject {
            put("Username", cleanUser)
            put("Pw", password)
        }
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/Users/AuthenticateByName")
            .header("Authorization", MusicSourceConfigStore.formatJellyfinAuthHeader(deviceId, token = null))
            .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
            .header("Accept", "application/json")
            .post(OpenMusicHttpUtil.json.encodeToString(payload).toRequestBody(JSON_MEDIA_TYPE))
            .build()

        runCatching {
            http.newCall(req).execute().use { resp ->
                val body = OpenMusicHttpUtil.readBoundedString(resp.body?.byteStream(), OpenMusicHttpUtil.MAX_JSON_BYTES)
                if (resp.code == 401 || resp.code == 403) {
                    throw IOException("Invalid Jellyfin username or password.")
                }
                if (!resp.isSuccessful) {
                    throw IOException("Jellyfin sign-in failed (HTTP ${resp.code}).")
                }
                val parsed = parseAuthResponse(body)
                    ?: throw IOException("Unexpected sign-in response from Jellyfin.")
                val serverName = fetchPublicServerName(baseUrl) ?: "Jellyfin"
                parsed.copy(serverLabel = serverName)
            }
        }
    }

    suspend fun testConnection(): SourceTestResult = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()
            ?: return@withContext SourceTestResult(OpenMusicProvider.JELLYFIN, false, "Jellyfin is not connected.")
        val url = "${creds.baseUrl.trimEnd('/')}/Users/${OpenMusicHttpUtil.encodePathSegment(creds.userId)}"
        val req = Request.Builder()
            .url(url)
            .header("Authorization", MusicSourceConfigStore.formatJellyfinAuthHeader(creds.deviceId, creds.accessToken))
            .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        runCatching {
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    SourceTestResult(OpenMusicProvider.JELLYFIN, true, "Connected to ${creds.serverLabel.ifBlank { "Jellyfin" }}.")
                } else if (resp.code == 401) {
                    SourceTestResult(OpenMusicProvider.JELLYFIN, false, "Jellyfin session expired. Sign in again.")
                } else {
                    SourceTestResult(OpenMusicProvider.JELLYFIN, false, "Jellyfin returned HTTP ${resp.code}.")
                }
            }
        }.getOrElse { err ->
            SourceTestResult(OpenMusicProvider.JELLYFIN, false, err.message?.take(120) ?: "Connection failed.")
        }
    }

    suspend fun searchTracks(query: String, limit: Int = 20): Result<List<Track>> =
        queryAudioItems(
            mapOf(
                "searchTerm" to query.trim(),
                "Limit" to limit.coerceIn(1, 40).toString()
            )
        )

    suspend fun getRandomTracks(limit: Int = 16): Result<List<Track>> =
        queryAudioItems(
            mapOf(
                "SortBy" to "Random",
                "Limit" to limit.coerceIn(1, 30).toString()
            )
        )

    suspend fun getNewestTracks(limit: Int = 16): Result<List<Track>> =
        queryAudioItems(
            mapOf(
                "SortBy" to "DateCreated",
                "SortOrder" to "Descending",
                "Limit" to limit.coerceIn(1, 30).toString()
            )
        )

    fun resolveStream(track: Track, transcodeFallback: Boolean = false): Result<ResolvedAudioStream> {
        val creds = credentialsProvider()
            ?: return Result.failure(IOException("Reconnect your Jellyfin server in Sources."))
        val itemId = extractItemId(track)
            ?: return Result.failure(IOException("Invalid Jellyfin track ID."))
        val base = creds.baseUrl.trimEnd('/')
        val encodedId = OpenMusicHttpUtil.encodePathSegment(itemId)
        val directUrl = "$base/Audio/$encodedId/stream?static=true"
        val transcodedUrl = "$base/Audio/$encodedId/stream.mp3?audioCodec=mp3&audioBitRate=320000"
        val downloadUrl = "$base/Items/$encodedId/Download"
        // Authorization header is injected strictly on matching origin by
        // MusicSourceConfigStore.authHeadersForUrl inside StreamCacheProvider, DownloadManager, and Coil.
        return Result.success(
            ResolvedAudioStream(
                streamUrl = if (transcodeFallback) transcodedUrl else directUrl,
                fallbackStreamUrls = if (transcodeFallback) emptyList() else listOf(transcodedUrl),
                downloadUrl = downloadUrl,
                downloadAllowed = true,
                codec = if (transcodeFallback) AudioCodec.MP3 else track.codec,
                sampleRateHz = track.sampleRateHz.takeIf { it > 0 } ?: 44100,
                bitDepth = track.bitDepth.takeIf { it > 0 } ?: 16,
                bitrateKbps = if (transcodeFallback) 320 else track.bitrateKbps.takeIf { it > 0 } ?: 320,
                durationMs = track.durationMs,
                fileName = track.fileName.takeIf { it.isNotBlank() }
            )
        )
    }

    private suspend fun queryAudioItems(extraParams: Map<String, String>): Result<List<Track>> =
        withContext(Dispatchers.IO) {
            val creds = credentialsProvider()?.takeIf { it.enabled }
                ?: return@withContext Result.failure(IOException("Jellyfin is not connected."))
            val base = creds.baseUrl.trimEnd('/')
            val url = buildString {
                append(base).append("/Users/").append(OpenMusicHttpUtil.encodePathSegment(creds.userId)).append("/Items")
                append("?IncludeItemTypes=Audio&Recursive=true")
                append("&Fields=MediaSources,AlbumArtist,DateCreated,Genres")
                for ((k, v) in extraParams) {
                    if (v.isBlank()) continue
                    append('&').append(k).append('=').append(OpenMusicHttpUtil.encodeQuery(v))
                }
            }
            val req = Request.Builder()
                .url(url)
                .header("Authorization", MusicSourceConfigStore.formatJellyfinAuthHeader(creds.deviceId, creds.accessToken))
                .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
                .header("Accept", "application/json")
                .get()
                .build()
            runCatching {
                http.newCall(req).execute().use { resp ->
                    val body = OpenMusicHttpUtil.readBoundedString(resp.body?.byteStream())
                    if (resp.code == 401) throw IOException("Jellyfin session expired. Sign in again in Sources.")
                    if (!resp.isSuccessful) throw IOException("Jellyfin returned HTTP ${resp.code}.")
                    parseItemsResponse(body, creds)
                }
            }
        }

    private fun fetchPublicServerName(baseUrl: String): String? {
        val req = Request.Builder()
            .url("${baseUrl.trimEnd('/')}/System/Info/Public")
            .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = OpenMusicHttpUtil.readBoundedString(resp.body?.byteStream(), OpenMusicHttpUtil.MAX_ERROR_BYTES)
                val obj = OpenMusicHttpUtil.json.parseToJsonElement(body) as? JsonObject
                obj?.str("ServerName")
            }
        }.getOrNull()
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        internal fun extractItemId(track: Track): String? = when {
            track.uri.startsWith("jf://track/") -> track.uri.removePrefix("jf://track/")
            track.id.startsWith("jf_") -> track.id.removePrefix("jf_")
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() }

        internal fun parseAuthResponse(rawJson: String): JellyfinAuthOutcome? {
            val root = runCatching { OpenMusicHttpUtil.json.parseToJsonElement(rawJson) }.getOrNull() as? JsonObject
                ?: return null
            val token = root.str("AccessToken") ?: return null
            val userId = (root["User"] as? JsonObject)?.str("Id") ?: return null
            return JellyfinAuthOutcome(userId = userId, accessToken = token, serverLabel = "Jellyfin")
        }

        internal fun parseItemsResponse(rawJson: String, creds: JellyfinCredentials): List<Track> {
            val root = runCatching { OpenMusicHttpUtil.json.parseToJsonElement(rawJson) }.getOrNull() as? JsonObject
                ?: return emptyList()
            val items = root["Items"] as? JsonArray ?: return emptyList()
            val base = creds.baseUrl.trimEnd('/')
            val out = ArrayList<Track>(items.size)
            for (el in items) {
                val item = el as? JsonObject ?: continue
                val id = item.str("Id") ?: continue
                val title = item.str("Name") ?: continue
                val artistsArr = item["Artists"] as? JsonArray
                val artist = artistsArr?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content?.trim()?.takeIf { s -> s.isNotBlank() } }
                    ?.joinToString(", ")
                    ?.takeIf { it.isNotBlank() }
                    ?: item.str("AlbumArtist")
                    ?: "Unknown Artist"
                val albumArtist = item.str("AlbumArtist") ?: artist
                val album = item.str("Album") ?: "Single"
                val ticks = item.longVal("RunTimeTicks") ?: 0L
                val durationMs = (ticks / 10_000L).coerceAtLeast(0L)
                val trackNum = item.intVal("IndexNumber") ?: 1
                val year = item.intVal("ProductionYear")?.takeIf { it in 1900..2100 } ?: 2024
                val genre = item.str("Genres")?.substringBefore(',')?.trim()?.ifBlank { null } ?: "Personal Library"

                val mediaSource = (item["MediaSources"] as? JsonArray)?.firstOrNull() as? JsonObject
                val container = mediaSource?.str("Container").orEmpty()
                val audioStream = (mediaSource?.get("MediaStreams") as? JsonArray)
                    ?.mapNotNull { it as? JsonObject }
                    ?.firstOrNull { it.str("Type").equals("Audio", ignoreCase = true) }
                val codecHint = audioStream?.str("Codec") ?: container
                val codec = AudioCodec.fromExtensionOrMime(codecHint).takeIf { it != AudioCodec.UNKNOWN }
                    ?: AudioCodec.fromExtensionOrMime(container).takeIf { it != AudioCodec.UNKNOWN }
                    ?: AudioCodec.MP3
                val bitrateBps = audioStream?.intVal("BitRate") ?: mediaSource?.intVal("Bitrate") ?: 0
                val bitrateKbps = if (bitrateBps > 0) (bitrateBps / 1000).coerceAtLeast(32) else OpenMusicHttpUtil.defaultBitrateKbps(codec)
                val sampleRate = audioStream?.intVal("SampleRate") ?: 44100
                val bitDepth = audioStream?.intVal("BitDepth") ?: 16

                val imageTags = item["ImageTags"] as? JsonObject
                val artItemId = when {
                    imageTags?.str("Primary") != null -> id
                    else -> item.str("AlbumId")
                }
                val artwork = artItemId?.let {
                    "$base/Items/${OpenMusicHttpUtil.encodePathSegment(it)}/Images/Primary?fillWidth=600&fillHeight=600&quality=90"
                }
                val ext = container.ifBlank { OpenMusicHttpUtil.extensionForCodec(codec) }

                out.add(
                    Track(
                        id = "jf_$id",
                        title = title,
                        artist = artist,
                        albumArtist = albumArtist,
                        album = album,
                        trackNumber = trackNum.coerceAtLeast(1),
                        durationMs = durationMs,
                        uri = "jf://track/$id",
                        artworkUri = artwork,
                        folderPath = creds.serverLabel.ifBlank { OpenMusicProvider.JELLYFIN.displayName },
                        fileName = "${title.take(40)}.$ext",
                        sourceType = SourceType.STREAMING,
                        codec = codec,
                        sampleRateHz = sampleRate,
                        bitDepth = bitDepth,
                        bitrateKbps = bitrateKbps,
                        genre = genre,
                        year = year
                    )
                )
            }
            return out.distinctBy { it.id }
        }
    }
}
