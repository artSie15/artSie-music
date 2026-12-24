package com.example.data.remote

import com.example.data.model.Track
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lightweight ListenBrainz v1 REST client for token validation,
 * playing_now notifications, and single listen scrobbling.
 * Never logs user tokens or Authorization headers.
 */
class ListenBrainzClient(
    private val httpClient: OkHttpClient,
    private val logger: DiagnosticLogger
) {
    suspend fun validateToken(token: String): Result<String> = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("Token cannot be empty"))
        }
        runCatching {
            val request = Request.Builder()
                .url("$BASE_URL/1/validate-token")
                .header("Authorization", "Token $cleanToken")
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    error("ListenBrainz rejected token (HTTP ${response.code})")
                }
                val json = JSONObject(body)
                val valid = json.optBoolean("valid", false)
                if (!valid) {
                    error(json.optString("message").ifBlank { "Invalid ListenBrainz token" })
                }
                val username = json.optString("user_name").trim().ifBlank { "ListenBrainz User" }
                logger.log("ListenBrainz", "Validated token for user")
                username
            }
        }
    }

    suspend fun submitNowPlaying(token: String, track: Track): Boolean = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return@withContext false
        val metadata = buildTrackMetadata(track)
        val payload = JSONObject()
            .put("listen_type", "playing_now")
            .put(
                "payload",
                JSONArray().put(
                    JSONObject().put("track_metadata", metadata)
                )
            )
        postSubmitListens(cleanToken, payload, "playing_now")
    }

    suspend fun submitListen(
        token: String,
        track: Track,
        listenedAtSec: Long = System.currentTimeMillis() / 1000L
    ): Boolean = withContext(Dispatchers.IO) {
        val cleanToken = token.trim()
        if (cleanToken.isEmpty()) return@withContext false
        val metadata = buildTrackMetadata(track)
        val payload = JSONObject()
            .put("listen_type", "single")
            .put(
                "payload",
                JSONArray().put(
                    JSONObject()
                        .put("listened_at", listenedAtSec)
                        .put("track_metadata", metadata)
                )
            )
        postSubmitListens(cleanToken, payload, "single")
    }

    private fun buildTrackMetadata(track: Track): JSONObject {
        val additionalInfo = JSONObject()
            .put("media_player", "artSie")
        if (track.durationMs > 0L) {
            additionalInfo.put("duration_ms", track.durationMs)
        }
        return JSONObject()
            .put("artist_name", track.artist.ifBlank { "Unknown Artist" })
            .put("track_name", track.title.ifBlank { "Unknown Track" })
            .apply {
                if (track.album.isNotBlank() && !track.album.equals("Single", ignoreCase = true)) {
                    put("release_name", track.album)
                }
            }
            .put("additional_info", additionalInfo)
    }

    private fun postSubmitListens(token: String, payload: JSONObject, kind: String): Boolean {
        return runCatching {
            val body = payload.toString().toRequestBody(JSON_MEDIA_TYPE)
            val request = Request.Builder()
                .url("$BASE_URL/1/submit-listens")
                .header("Authorization", "Token $token")
                .post(body)
                .build()
            httpClient.newCall(request).execute().use { response ->
                val ok = response.isSuccessful
                if (!ok) {
                    logger.log("ListenBrainz", "Submit $kind failed (HTTP ${response.code})")
                }
                ok
            }
        }.onFailure { err ->
            logger.log("ListenBrainz", "Submit $kind error: ${err.javaClass.simpleName}")
        }.getOrDefault(false)
    }

    companion object {
        private const val BASE_URL = "https://api.listenbrainz.org"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
