package com.example.data.remote

import com.example.data.model.AudioCodec
import com.example.data.model.OpenMusicProvider
import com.example.data.model.ResolvedAudioStream
import com.example.data.model.ServerUrlValidator
import com.example.data.model.SourceTestResult
import com.example.data.model.SourceType
import com.example.data.model.SubsonicCredentials
import com.example.data.model.Track
import com.example.data.remote.OpenMusicHttpUtil.intVal
import com.example.data.remote.OpenMusicHttpUtil.str
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

/**
 * Official Subsonic / OpenSubsonic API v1.16.1 client for user-owned servers
 * (Navidrome, Gonic, Airsonic-Advanced, Ampache, LMS).
 * Uses salted MD5 token auth (`u`, `t`, `s`) and never sends cleartext passwords.
 */
class SubsonicClient(
    sharedHttpClient: OkHttpClient,
    private val credentialsProvider: () -> SubsonicCredentials?
) {
    private val http: OkHttpClient = sharedHttpClient.newBuilder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    suspend fun testConnection(
        rawBaseUrl: String,
        username: String,
        password: String
    ): SourceTestResult = withContext(Dispatchers.IO) {
        val baseUrl = ServerUrlValidator.normalizeBaseUrl(rawBaseUrl).getOrElse {
            return@withContext SourceTestResult(OpenMusicProvider.SUBSONIC, false, it.message ?: "Invalid URL.")
        }
        val cleanUser = username.trim()
        if (cleanUser.isBlank() || password.isEmpty()) {
            return@withContext SourceTestResult(OpenMusicProvider.SUBSONIC, false, "Enter both username and password.")
        }
        val creds = SubsonicCredentials(baseUrl, cleanUser, password, enabled = true)
        val url = buildEndpointUrl(creds, "ping.view")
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
                    return@use SourceTestResult(OpenMusicProvider.SUBSONIC, false, "Server returned HTTP ${resp.code}.")
                }
                val root = parseSubsonicRoot(body).getOrElse { err ->
                    return@use SourceTestResult(OpenMusicProvider.SUBSONIC, false, err.message ?: "Authentication failed.")
                }
                val serverType = root.str("type") ?: "Subsonic"
                val version = root.str("serverVersion", "version").orEmpty()
                val label = "$serverType $version".trim()
                SourceTestResult(OpenMusicProvider.SUBSONIC, true, "Connected to $label.", serverLabel = label)
            }
        }.getOrElse { err ->
            SourceTestResult(OpenMusicProvider.SUBSONIC, false, err.message?.take(120) ?: "Connection failed.")
        }
    }

    suspend fun searchTracks(query: String, limit: Int = 20): Result<List<Track>> = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()?.takeIf { it.enabled }
            ?: return@withContext Result.failure(IOException("Navidrome / Subsonic is not connected."))
        val root = executeEndpoint(
            creds,
            "search3.view",
            mapOf(
                "query" to query.trim(),
                "songCount" to limit.coerceIn(1, 40).toString(),
                "artistCount" to "0",
                "albumCount" to "0"
            )
        ).getOrElse { return@withContext Result.failure(it) }
        val resultObj = root["searchResult3"] as? JsonObject
        val songs = resultObj?.get("song") as? JsonArray ?: JsonArray(emptyList())
        Result.success(parseSongs(songs, creds))
    }

    suspend fun getRandomTracks(limit: Int = 16): Result<List<Track>> = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()?.takeIf { it.enabled }
            ?: return@withContext Result.failure(IOException("Navidrome / Subsonic is not connected."))
        val root = executeEndpoint(
            creds,
            "getRandomSongs.view",
            mapOf("size" to limit.coerceIn(1, 30).toString())
        ).getOrElse { return@withContext Result.failure(it) }
        val songs = (root["randomSongs"] as? JsonObject)?.get("song") as? JsonArray ?: JsonArray(emptyList())
        Result.success(parseSongs(songs, creds))
    }

    suspend fun getNewestTracks(limit: Int = 16): Result<List<Track>> = withContext(Dispatchers.IO) {
        val creds = credentialsProvider()?.takeIf { it.enabled }
            ?: return@withContext Result.failure(IOException("Navidrome / Subsonic is not connected."))
        val root = executeEndpoint(
            creds,
            "getAlbumList2.view",
            mapOf("type" to "newest", "size" to "5")
        ).getOrElse { return@withContext Result.failure(it) }
        val albums = (root["albumList2"] as? JsonObject)?.get("album") as? JsonArray ?: return@withContext Result.success(emptyList())
        val albumIds = albums.mapNotNull { (it as? JsonObject)?.str("id") }.take(5)
        val collected = coroutineScope {
            albumIds.map { albumId ->
                async {
                    val albumRoot = executeEndpoint(creds, "getAlbum.view", mapOf("id" to albumId)).getOrNull()
                    val songs = (albumRoot?.get("album") as? JsonObject)?.get("song") as? JsonArray
                    if (songs != null) parseSongs(songs, creds).take(4) else emptyList()
                }
            }.awaitAll().flatten()
        }
        Result.success(collected.distinctBy { it.id }.take(limit))
    }

    fun resolveStream(track: Track, transcodeFallback: Boolean = false): Result<ResolvedAudioStream> {
        val creds = credentialsProvider()
            ?: return Result.failure(IOException("Reconnect your Navidrome / Subsonic server in Sources."))
        val songId = extractSongId(track)
            ?: return Result.failure(IOException("Invalid Subsonic track ID."))
        val streamParams = LinkedHashMap<String, String>()
        streamParams["id"] = songId
        if (transcodeFallback) {
            streamParams["format"] = "mp3"
            streamParams["maxBitRate"] = "320"
        }
        val primaryUrl = buildEndpointUrl(creds, "stream.view", streamParams)
        val fallbackUrl = buildEndpointUrl(
            creds,
            "stream.view",
            mapOf("id" to songId, "format" to "mp3", "maxBitRate" to "256")
        )
        val downloadUrl = buildEndpointUrl(creds, "download.view", mapOf("id" to songId))
        val effectiveCodec = if (transcodeFallback) AudioCodec.MP3 else track.codec
        return Result.success(
            ResolvedAudioStream(
                streamUrl = primaryUrl,
                fallbackStreamUrls = if (transcodeFallback) emptyList() else listOf(fallbackUrl),
                downloadUrl = downloadUrl,
                downloadAllowed = true,
                codec = effectiveCodec,
                sampleRateHz = track.sampleRateHz.takeIf { it > 0 } ?: 44100,
                bitDepth = track.bitDepth.takeIf { it > 0 } ?: 16,
                bitrateKbps = if (transcodeFallback) 320 else track.bitrateKbps.takeIf { it > 0 } ?: 320,
                durationMs = track.durationMs,
                fileName = track.fileName.takeIf { it.isNotBlank() }
            )
        )
    }

    private fun executeEndpoint(
        creds: SubsonicCredentials,
        endpoint: String,
        params: Map<String, String> = emptyMap()
    ): Result<JsonObject> {
        val url = buildEndpointUrl(creds, endpoint, params)
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", OpenMusicHttpUtil.USER_AGENT)
            .header("Accept", "application/json")
            .get()
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                val body = OpenMusicHttpUtil.readBoundedString(resp.body?.byteStream())
                if (!resp.isSuccessful) {
                    throw IOException("Subsonic server returned HTTP ${resp.code}.")
                }
                parseSubsonicRoot(body).getOrThrow()
            }
        }
    }

    companion object {
        private const val API_VERSION = "1.16.1"
        private const val CLIENT_NAME = "artSong"
        private const val SALT_CHARS = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        private val secureRandom = SecureRandom()

        fun generateSalt(length: Int = 12): String {
            val sb = StringBuilder(length)
            repeat(length) {
                sb.append(SALT_CHARS[secureRandom.nextInt(SALT_CHARS.length)])
            }
            return sb.toString()
        }

        fun computeToken(password: String, salt: String): String =
            OpenMusicHttpUtil.md5Hex(password + salt)

        internal fun buildEndpointUrl(
            creds: SubsonicCredentials,
            endpoint: String,
            params: Map<String, String> = emptyMap(),
            saltOverride: String? = null
        ): String {
            val salt = saltOverride ?: generateSalt()
            val token = computeToken(creds.password, salt)
            val base = creds.baseUrl.trimEnd('/')
            return buildString {
                append(base).append("/rest/").append(endpoint)
                append("?u=").append(OpenMusicHttpUtil.encodeQuery(creds.username))
                append("&t=").append(token)
                append("&s=").append(OpenMusicHttpUtil.encodeQuery(salt))
                append("&v=").append(API_VERSION)
                append("&c=").append(CLIENT_NAME)
                append("&f=json")
                for ((k, v) in params) {
                    append('&').append(k).append('=').append(OpenMusicHttpUtil.encodeQuery(v))
                }
            }
        }

        internal fun extractSongId(track: Track): String? = when {
            track.uri.startsWith("sub://track/") -> track.uri.removePrefix("sub://track/")
            track.id.startsWith("sub_") -> track.id.removePrefix("sub_")
            else -> null
        }?.trim()?.takeIf { it.isNotBlank() }

        internal fun parseSubsonicRoot(rawJson: String): Result<JsonObject> {
            val root = runCatching { OpenMusicHttpUtil.json.parseToJsonElement(rawJson) }.getOrNull() as? JsonObject
                ?: return Result.failure(IOException("Server returned an invalid Subsonic JSON response."))
            val inner = root["subsonic-response"] as? JsonObject
                ?: return Result.failure(IOException("Missing subsonic-response object. Verify the server URL."))
            val status = inner.str("status")
            if (!status.equals("ok", ignoreCase = true)) {
                val err = (inner["error"] as? JsonObject)?.str("message") ?: "Subsonic error"
                return Result.failure(IOException(err))
            }
            return Result.success(inner)
        }

        internal fun parseSongs(songs: JsonArray, creds: SubsonicCredentials): List<Track> {
            val out = ArrayList<Track>(songs.size)
            for (el in songs) {
                val s = el as? JsonObject ?: continue
                val id = s.str("id") ?: continue
                val title = s.str("title") ?: continue
                val artist = s.str("artist", "displayArtist") ?: "Unknown Artist"
                val albumArtist = s.str("albumArtist", "displayAlbumArtist") ?: artist
                val album = s.str("album") ?: "Single"
                val durationSec = s.intVal("duration") ?: 0
                val suffix = s.str("suffix").orEmpty()
                val contentType = s.str("contentType").orEmpty()
                val codec = AudioCodec.fromExtensionOrMime(contentType.ifBlank { suffix })
                    .takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.fromExtensionOrMime(suffix)
                    .takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.MP3
                val bitrate = s.intVal("bitRate") ?: OpenMusicHttpUtil.defaultBitrateKbps(codec)
                val sampleRate = s.intVal("samplingRate") ?: 44100
                val bitDepth = s.intVal("bitDepth") ?: if (codec.isLossless) 16 else 16
                val trackNum = s.intVal("track") ?: 1
                val year = s.intVal("year")?.takeIf { it in 1900..2100 } ?: 2024
                val genre = s.str("genre") ?: "Personal Library"
                val coverId = s.str("coverArt")
                val artwork = coverId?.let {
                    buildEndpointUrl(creds, "getCoverArt.view", mapOf("id" to it, "size" to "600"))
                }
                val ext = suffix.ifBlank { OpenMusicHttpUtil.extensionForCodec(codec) }
                out.add(
                    Track(
                        id = "sub_$id",
                        title = title,
                        artist = artist,
                        albumArtist = albumArtist,
                        album = album,
                        trackNumber = trackNum.coerceAtLeast(1),
                        durationMs = durationSec.coerceAtLeast(0) * 1000L,
                        uri = "sub://track/$id",
                        artworkUri = artwork,
                        folderPath = creds.serverLabel.ifBlank { OpenMusicProvider.SUBSONIC.displayName },
                        fileName = "${title.take(40)}.$ext",
                        sourceType = SourceType.STREAMING,
                        codec = codec,
                        sampleRateHz = sampleRate,
                        bitDepth = bitDepth,
                        bitrateKbps = bitrate,
                        genre = genre,
                        year = year
                    )
                )
            }
            return out.distinctBy { it.id }
        }
    }
}
