package com.example.data.repository

import android.content.Context
import android.net.Uri
import com.example.data.local.AddonServerDao
import com.example.data.local.PlaylistDao
import com.example.data.local.TrackDao
import com.example.data.local.UserPreferencesRepository
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrackCrossRef
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.Normalizer

@Serializable
data class ArtSongLocalBackup(
    val version: Int = 1,
    val exportedAt: Long = System.currentTimeMillis(),
    val preferences: UserPreferences,
    val playlists: List<Playlist>,
    val playlistRefs: List<PlaylistTrackCrossRef>,
    val likedTrackIds: List<String>,
    val hiddenTrackIds: List<String>
)

object SearchNormalizer {
    private val diacriticsRegex = Regex("\\p{InCombiningDiacriticalMarks}+")

    fun normalize(input: String): String {
        val nfd = Normalizer.normalize(input, Normalizer.Form.NFD)
        return diacriticsRegex.replace(nfd, "").lowercase()
    }

    fun matchesTrack(track: Track, query: String): Boolean {
        if (query.isBlank()) return true
        val q = normalize(query.trim())
        return normalize(track.title).contains(q) ||
            normalize(track.artist).contains(q) ||
            normalize(track.albumArtist).contains(q) ||
            normalize(track.album).contains(q) ||
            normalize(track.fileName).contains(q) ||
            normalize(track.folderPath).contains(q)
    }
}

class LocalBackupRepository(
    private val context: Context,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val prefsRepo: UserPreferencesRepository,
    private val logger: DiagnosticLogger
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    suspend fun exportBackupToUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val tracks = trackDao.getAllTracksSnapshot()
            val backup = ArtSongLocalBackup(
                preferences = prefsRepo.preferencesFlow.first(),
                playlists = playlistDao.getAllPlaylistsSnapshot(),
                playlistRefs = playlistDao.getAllRefsSnapshot(),
                likedTrackIds = tracks.filter { it.isLiked }.map { it.id },
                hiddenTrackIds = tracks.filter { it.isHidden }.map { it.id }
            )
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(json.encodeToString(backup).toByteArray())
            }
            logger.log("Backup", "Exported local artSong backup (${backup.playlists.size} playlists)")
            true
        }.getOrDefault(false)
    }

    suspend fun restoreBackupFromUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                ?: return@withContext false
            val backup = json.decodeFromString<ArtSongLocalBackup>(raw)
            prefsRepo.replace(backup.preferences)
            backup.playlists.forEach { playlistDao.upsertPlaylist(it) }
            playlistDao.upsertCrossRefs(backup.playlistRefs)
            backup.likedTrackIds.forEachIndexed { idx, id -> trackDao.setLiked(id, true, idx) }
            backup.hiddenTrackIds.forEach { id -> trackDao.setHidden(id, true) }
            logger.log("Backup", "Restored local artSong backup (${backup.playlists.size} playlists)")
            true
        }.getOrDefault(false)
    }
}
