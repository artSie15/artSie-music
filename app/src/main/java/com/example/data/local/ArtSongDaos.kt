package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.AddonServer
import com.example.data.model.DacProfile
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.data.model.LibraryFolder
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrackCrossRef
import com.example.data.model.SourceType
import com.example.data.model.TasteMemory
import com.example.data.model.Track
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks WHERE isHidden = 0 ORDER BY albumArtist COLLATE NOCASE ASC, album COLLATE NOCASE ASC, trackNumber ASC, title COLLATE NOCASE ASC")
    fun observeVisibleTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE isHidden = 1 ORDER BY title COLLATE NOCASE ASC")
    fun observeHiddenTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE isHidden = 0 AND isLiked = 1 ORDER BY likeOrder ASC, addedAt DESC")
    fun observeLikedTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE isHidden = 0 AND (bitDepth >= 24 OR sampleRateHz >= 88200) ORDER BY sampleRateHz DESC, title ASC")
    fun observeHiResTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE isHidden = 0 ORDER BY addedAt DESC LIMIT 40")
    fun observeRecentlyAddedTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE isHidden = 0 AND lastPlayedAt > 0 ORDER BY lastPlayedAt DESC LIMIT 24")
    fun observeRecentlyPlayedTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksSnapshot(): List<Track>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: String): Track?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<Track>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrack(track: Track)

    @Update
    suspend fun updateTrack(track: Track)

    @Query("UPDATE tracks SET isLiked = :liked, likeOrder = :likeOrder WHERE id = :trackId")
    suspend fun setLiked(trackId: String, liked: Boolean, likeOrder: Int)

    @Query("UPDATE tracks SET isHidden = :hidden WHERE id = :trackId")
    suspend fun setHidden(trackId: String, hidden: Boolean)

    @Query("UPDATE tracks SET lyricsOffsetMs = :offsetMs WHERE id = :trackId")
    suspend fun setLyricsOffset(trackId: String, offsetMs: Long)

    @Query("UPDATE tracks SET artworkUri = :artworkUri WHERE id = :trackId")
    suspend fun updateArtworkUri(trackId: String, artworkUri: String)

    @Query("UPDATE tracks SET playCount = playCount + 1, lastPlayedAt = :timestamp WHERE id = :trackId")
    suspend fun recordPlay(trackId: String, timestamp: Long = System.currentTimeMillis())

    @Query("UPDATE tracks SET skipCount = skipCount + 1 WHERE id = :trackId")
    suspend fun recordSkip(trackId: String)

    @Query("DELETE FROM tracks WHERE id = :trackId")
    suspend fun deleteTrackById(trackId: String)

    @Query("DELETE FROM tracks WHERE sourceType = :sourceType AND folderPath = :folderPath")
    suspend fun deleteBySourceAndFolder(sourceType: SourceType, folderPath: String)

    @Query("DELETE FROM tracks WHERE sourceType = :sourceType")
    suspend fun deleteBySourceType(sourceType: SourceType)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY updatedAt DESC")
    fun observePlaylists(): Flow<List<Playlist>>

    @Query("""
        SELECT t.* FROM tracks t
        INNER JOIN playlist_tracks pt ON t.id = pt.trackId
        WHERE pt.playlistId = :playlistId AND t.isHidden = 0
        ORDER BY pt.sortOrder ASC, pt.addedAt ASC
    """)
    fun observeTracksForPlaylist(playlistId: String): Flow<List<Track>>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :playlistId ORDER BY sortOrder ASC")
    suspend fun getRefsForPlaylist(playlistId: String): List<PlaylistTrackCrossRef>

    @Query("SELECT * FROM playlist_tracks ORDER BY sortOrder ASC, addedAt ASC")
    fun observeAllCrossRefs(): Flow<List<PlaylistTrackCrossRef>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPlaylist(playlist: Playlist)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCrossRefs(refs: List<PlaylistTrackCrossRef>)

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrackFromPlaylist(playlistId: String, trackId: String)

    @Query("DELETE FROM playlist_tracks WHERE trackId = :trackId")
    suspend fun removeTrackFromAllPlaylists(trackId: String)

    @Query("DELETE FROM playlists WHERE id = :playlistId")
    suspend fun deletePlaylist(playlistId: String)

    @Query("SELECT * FROM playlists")
    suspend fun getAllPlaylistsSnapshot(): List<Playlist>

    @Query("SELECT * FROM playlist_tracks")
    suspend fun getAllRefsSnapshot(): List<PlaylistTrackCrossRef>
}

@Dao
interface FolderDao {
    @Query("SELECT * FROM library_folders ORDER BY displayName ASC")
    fun observeFolders(): Flow<List<LibraryFolder>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertFolder(folder: LibraryFolder)

    @Query("DELETE FROM library_folders WHERE uri = :uri")
    suspend fun deleteFolder(uri: String)

    @Query("UPDATE library_folders SET isAvailable = :available WHERE uri = :uri")
    suspend fun setFolderAvailability(uri: String, available: Boolean)

    @Query("DELETE FROM library_folders")
    suspend fun deleteAllFolders()
}

@Dao
interface DacProfileDao {
    @Query("SELECT * FROM dac_profiles ORDER BY deviceName ASC")
    fun observeProfiles(): Flow<List<DacProfile>>

    @Query("SELECT * FROM dac_profiles WHERE deviceId = :deviceId LIMIT 1")
    suspend fun getProfile(deviceId: String): DacProfile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertProfile(profile: DacProfile)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM download_tasks ORDER BY createdAt DESC")
    fun observeDownloads(): Flow<List<DownloadTask>>

    @Query("SELECT * FROM download_tasks WHERE id = :id LIMIT 1")
    suspend fun getTaskById(id: String): DownloadTask?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTask(task: DownloadTask)

    @Query("UPDATE download_tasks SET progressPercent = :progress, status = :status, errorMessage = :error WHERE id = :id")
    suspend fun updateProgress(id: String, progress: Int, status: DownloadStatus, error: String? = null)

    @Query("DELETE FROM download_tasks WHERE id = :id")
    suspend fun deleteTask(id: String)
}

@Dao
interface AddonServerDao {
    @Query("SELECT * FROM addon_servers ORDER BY name ASC")
    fun observeServers(): Flow<List<AddonServer>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertServer(server: AddonServer)

    @Query("DELETE FROM addon_servers WHERE id = :id")
    suspend fun deleteServer(id: String)
}

@Dao
interface TasteMemoryDao {
    @Query("SELECT * FROM taste_memories WHERE profileName = :profileName LIMIT 1")
    fun observeMemory(profileName: String): Flow<TasteMemory?>

    @Query("SELECT * FROM taste_memories WHERE profileName = :profileName LIMIT 1")
    suspend fun getMemory(profileName: String): TasteMemory?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMemory(memory: TasteMemory)
}
