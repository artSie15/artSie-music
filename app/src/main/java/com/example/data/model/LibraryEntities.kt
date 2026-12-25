package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Entity(tableName = "playlists")
@Serializable
data class Playlist(
    @PrimaryKey val id: String,
    val name: String,
    val description: String = "",
    val sourceUrl: String? = null,
    val sourcePlatform: String? = null,
    val artworkUri: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val syncEnabled: Boolean = false
)

@Entity(tableName = "playlist_tracks", primaryKeys = ["playlistId", "trackId"])
@Serializable
data class PlaylistTrackCrossRef(
    val playlistId: String,
    val trackId: String,
    val sortOrder: Int = 0,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "library_folders")
@Serializable
data class LibraryFolder(
    @PrimaryKey val uri: String,
    val displayName: String,
    val storageType: String = "Internal", // Internal, SD Card, USB Drive, SAF
    val isAvailable: Boolean = true,
    val trackCount: Int = 0,
    val lastScannedAt: Long = 0L
)

@Entity(tableName = "dac_profiles")
@Serializable
data class DacProfile(
    @PrimaryKey val deviceId: String,
    val deviceName: String,
    val isUsbDirect: Boolean = false,
    val maxSampleRateHz: Int = 384000,
    val maxBitDepth: Int = 32,
    val savedVolumePercent: Int = 65,
    val safeVolumeCapPercent: Int = 100,
    val leadInSilenceMs: Int = 150,
    val hardwareVolumeSupported: Boolean = true
)

@Serializable
enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    STOPPED,
    COMPLETED,
    FAILED,
    PAUSED_UNMOUNTED
}

@Entity(tableName = "download_tasks")
@Serializable
data class DownloadTask(
    @PrimaryKey val id: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val albumArtist: String,
    val album: String,
    val sourceUri: String,
    val destinationPath: String,
    val isPrivatePackage: Boolean = false,
    val progressPercent: Int = 0,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "addon_servers")
@Serializable
data class AddonServer(
    @PrimaryKey val id: String,
    val name: String,
    val baseUrl: String,
    val protocol: String = "artSong JSON / Subsonic",
    val isEnabled: Boolean = true,
    val lastSyncedAt: Long = 0L
)

@Entity(tableName = "taste_memories")
@Serializable
data class TasteMemory(
    @PrimaryKey val profileName: String,
    val preferredGenresCsv: String = "",
    val preferredArtistsCsv: String = "",
    val favoriteTrackIdsCsv: String = "",
    val queueAffinityScoreJson: String = "{}",
    val updatedAt: Long = System.currentTimeMillis()
)
