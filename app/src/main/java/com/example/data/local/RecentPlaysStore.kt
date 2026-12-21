package com.example.data.local

import android.content.Context
import com.example.data.model.SourceType
import com.example.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Pure helper to prepend [track] into recent-play history, keeping most recent first,
 * deduplicating by track ID, and normalizing ephemeral stream URLs back to stable ytm:// URIs.
 */
fun mergeRecentPlayedTrack(
    existing: List<Track>,
    track: Track,
    playedAtMs: Long = System.currentTimeMillis(),
    maxCount: Int = 24
): List<Track> {
    val stableUri = track.canonicalStableUri
    val rawArt = track.artworkUri
    val safeArt = if (rawArt != null &&
        (rawArt.contains("&t=", ignoreCase = true) ||
            rawArt.contains("?t=", ignoreCase = true) ||
            rawArt.contains("api_key=", ignoreCase = true))
    ) {
        null
    } else {
        rawArt
    }
    val previous = existing.firstOrNull { it.id == track.id }
    val recorded = normalizeOnlineLabel(track).copy(
        uri = stableUri,
        artworkUri = safeArt,
        playCount = maxOf(previous?.playCount ?: 0, track.playCount) + 1,
        lastPlayedAt = playedAtMs,
        sourceType = if (track.isResolvableOnlineTrack) SourceType.STREAMING else track.sourceType
    )
    return (listOf(recorded) + existing.filterNot { it.id == track.id || isLegacyMonochrome(it) }).take(maxCount)
}

private fun isLegacyMonochrome(track: Track): Boolean =
    track.id.startsWith("mono_") || track.uri.startsWith("mono://")

private fun normalizeOnlineLabel(track: Track): Track {
    val cleanArtist = if (track.artist == "YouTube Music") "Online Music" else track.artist
    val cleanAlbum = if (track.album == "YouTube Music") "Online Music" else track.album
    val cleanFolder = if (track.folderPath == "YouTube Music") "Online Music" else track.folderPath
    val cleanGenre = if (track.genre == "YouTube Music") "Online Music" else track.genre
    return if (cleanArtist != track.artist || cleanAlbum != track.album ||
        cleanFolder != track.folderPath || cleanGenre != track.genre
    ) {
        track.copy(artist = cleanArtist, album = cleanAlbum, folderPath = cleanFolder, genre = cleanGenre)
    } else {
        track
    }
}

/**
 * Persistent store for all recently played tracks (both local device audio and streamed YouTube Music tracks)
 * without polluting the main Room Library catalog.
 */
class RecentPlaysStore(context: Context) {
    private val file = File(context.filesDir, "recent_plays_history.json")
    private val mutex = Mutex()
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _recentTracks = MutableStateFlow<List<Track>>(loadFromDisk())
    val recentTracks: StateFlow<List<Track>> = _recentTracks.asStateFlow()

    private fun loadFromDisk(): List<Track> {
        return runCatching {
            if (!file.exists()) return emptyList()
            val raw = file.readText()
            if (raw.isBlank()) return emptyList()
            json.decodeFromString<List<Track>>(raw)
                .filterNot(::isLegacyMonochrome)
                .map(::normalizeOnlineLabel)
        }.getOrDefault(emptyList())
    }

    suspend fun recordPlay(track: Track) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val updated = mergeRecentPlayedTrack(
                existing = _recentTracks.value,
                track = track,
                playedAtMs = System.currentTimeMillis()
            )
            _recentTracks.value = updated
            runCatching {
                file.writeText(json.encodeToString(updated))
            }
        }
    }

    suspend fun updateTrackArtwork(trackId: String, artworkUri: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _recentTracks.value
            var changed = false
            val updated = current.map { t ->
                if (t.id == trackId && t.artworkUri != artworkUri) {
                    changed = true
                    t.copy(artworkUri = artworkUri)
                } else t
            }
            if (changed) {
                _recentTracks.value = updated
                runCatching { file.writeText(json.encodeToString(updated)) }
            }
        }
    }

    suspend fun updateTrackMetadata(updated: Track) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _recentTracks.value
            var changed = false
            val next = current.map { t ->
                if (t.id == updated.id) {
                    changed = true
                    t.copy(
                        title = updated.title,
                        artist = updated.artist,
                        albumArtist = updated.albumArtist,
                        album = updated.album,
                        trackNumber = updated.trackNumber,
                        genre = updated.genre,
                        year = updated.year,
                        artworkUri = updated.artworkUri ?: t.artworkUri
                    )
                } else t
            }
            if (changed) {
                _recentTracks.value = next
                runCatching { file.writeText(json.encodeToString(next)) }
            }
        }
    }

    suspend fun removeTrack(trackId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val current = _recentTracks.value
            val filtered = current.filterNot { it.id == trackId }
            if (filtered.size != current.size) {
                _recentTracks.value = filtered
                runCatching { file.writeText(json.encodeToString(filtered)) }
            }
        }
    }

    suspend fun clearHistory() = withContext(Dispatchers.IO) {
        mutex.withLock {
            _recentTracks.value = emptyList()
            runCatching { if (file.exists()) file.delete() }
        }
    }
}
