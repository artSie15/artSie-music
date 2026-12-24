package com.example.data.remote

import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

data class SpotifyPlaylistSummary(
    val id: String,
    val name: String,
    val trackCount: Int,
    val artworkUrl: String? = null,
    val ownerName: String? = null
)

data class SpotifyTrackEntry(
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long
)

/**
 * Spotify web-player integration using the user's encrypted `sp_dc` cookie.
 * Loads user profile and playlists over HTTPS; playback uses YouTube Music.
 * Never logs `sp_dc` or derived access tokens.
 */
class SpotifyIntegrationClient(
    private val httpClient: OkHttpClient,
    private val logger: DiagnosticLogger
) {
    private fun exchangeSpDcForAccessToken(spDc: String): Result<String> {
        val clean = spDc.trim()
        if (clean.isEmpty()) {
            return Result.failure(IllegalArgumentException("Spotify sp_dc cookie is empty"))
        }
        return runCatching {
            val request = Request.Builder()
                .url("https://open.spotify.com/get_access_token?reason=transport&productType=web_player")
                .header("Cookie", "sp_dc=$clean")
                .header("Accept", "application/json")
                .header("User-Agent", WEB_USER_AGENT)
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("Spotify rejected sp_dc session (HTTP ${response.code})")
                }
                val json = JSONObject(body)
                if (json.optBoolean("isAnonymous", true)) {
                    error("Spotify session is signed out or expired")
                }
                val token = json.optString("accessToken").trim()
                if (token.isEmpty()) {
                    error("Spotify did not return an access token")
                }
                token
            }
        }
    }

    suspend fun verifyAndFetchProfile(spDc: String): Result<String> = withContext(Dispatchers.IO) {
        val token = exchangeSpDcForAccessToken(spDc).getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val request = Request.Builder()
                .url("https://api.spotify.com/v1/me")
                .header("Authorization", "Bearer $token")
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("Could not load Spotify profile (HTTP ${response.code})")
                }
                val json = JSONObject(body)
                val name = json.optString("display_name")
                    .ifBlank { json.optString("id") }
                    .trim()
                    .ifBlank { "Spotify Account" }
                logger.log("Spotify", "Verified Spotify account profile")
                name
            }
        }
    }

    suspend fun fetchUserPlaylists(spDc: String): Result<List<SpotifyPlaylistSummary>> = withContext(Dispatchers.IO) {
        val token = exchangeSpDcForAccessToken(spDc).getOrElse { return@withContext Result.failure(it) }
        runCatching {
            val results = mutableListOf<SpotifyPlaylistSummary>()
            var nextUrl: String? = "https://api.spotify.com/v1/me/playlists?limit=50"
            var pages = 0
            while (!nextUrl.isNullOrBlank() && pages < 4) {
                pages++
                val safeUrl = nextUrl.takeIf { it.startsWith("https://api.spotify.com/") } ?: break
                val request = Request.Builder()
                    .url(safeUrl)
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        error("Failed to fetch Spotify playlists (HTTP ${response.code})")
                    }
                    val json = JSONObject(body)
                    val items = json.optJSONArray("items")
                    if (items != null) {
                        for (i in 0 until items.length()) {
                            val obj = items.optJSONObject(i) ?: continue
                            val id = obj.optString("id").trim()
                            val name = obj.optString("name").trim()
                            if (id.isEmpty() || name.isEmpty()) continue
                            val tracksObj = obj.optJSONObject("tracks")
                            val total = tracksObj?.optInt("total", 0) ?: 0
                            val images = obj.optJSONArray("images")
                            val artUrl = images?.optJSONObject(0)?.optString("url")
                                ?.takeIf { it.startsWith("https://") }
                            val owner = obj.optJSONObject("owner")?.optString("display_name")?.takeIf { it.isNotBlank() }
                            results.add(
                                SpotifyPlaylistSummary(
                                    id = id,
                                    name = name,
                                    trackCount = total,
                                    artworkUrl = artUrl,
                                    ownerName = owner
                                )
                            )
                        }
                    }
                    nextUrl = if (json.isNull("next")) null else json.optString("next").takeIf { it.isNotBlank() }
                }
            }
            logger.log("Spotify", "Loaded ${results.size} playlists")
            results
        }
    }

    suspend fun fetchPlaylistTracks(spDc: String, playlistId: String, maxTracks: Int = 60): Result<List<SpotifyTrackEntry>> =
        withContext(Dispatchers.IO) {
            val cleanId = playlistId.trim()
            if (cleanId.isEmpty() || !SAFE_ID_REGEX.matches(cleanId)) {
                return@withContext Result.failure(IllegalArgumentException("Invalid Spotify playlist ID"))
            }
            val token = exchangeSpDcForAccessToken(spDc).getOrElse { return@withContext Result.failure(it) }
            runCatching {
                val encodedId = URLEncoder.encode(cleanId, StandardCharsets.UTF_8.name())
                val request = Request.Builder()
                    .url("https://api.spotify.com/v1/playlists/$encodedId/tracks?limit=${maxTracks.coerceIn(1, 100)}")
                    .header("Authorization", "Bearer $token")
                    .header("Accept", "application/json")
                    .get()
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        error("Failed to fetch playlist tracks (HTTP ${response.code})")
                    }
                    val json = JSONObject(body)
                    val items = json.optJSONArray("items") ?: return@use emptyList()
                    val out = mutableListOf<SpotifyTrackEntry>()
                    for (i in 0 until items.length()) {
                        val trackObj = items.optJSONObject(i)?.optJSONObject("track") ?: continue
                        val title = trackObj.optString("name").trim()
                        if (title.isEmpty()) continue
                        val artistsArr = trackObj.optJSONArray("artists")
                        val artistNames = buildList {
                            if (artistsArr != null) {
                                for (a in 0 until artistsArr.length()) {
                                    val n = artistsArr.optJSONObject(a)?.optString("name")?.trim()
                                    if (!n.isNullOrEmpty()) add(n)
                                }
                            }
                        }
                        val artist = artistNames.joinToString(", ").ifBlank { "Unknown Artist" }
                        val album = trackObj.optJSONObject("album")?.optString("name").orEmpty().ifBlank { "Single" }
                        val durationMs = trackObj.optLong("duration_ms", 0L).coerceAtLeast(0L)
                        out.add(SpotifyTrackEntry(title = title, artist = artist, album = album, durationMs = durationMs))
                    }
                    out
                }
            }
        }

    companion object {
        private val SAFE_ID_REGEX = Regex("^[A-Za-z0-9_-]{1,64}$")
        private const val WEB_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
