package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.example.data.model.AddonServer
import com.example.data.model.AudioCodec
import com.example.data.model.DacProfile
import com.example.data.model.DownloadStatus
import com.example.data.model.DownloadTask
import com.example.data.model.LibraryFolder
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrackCrossRef
import com.example.data.model.SourceType
import com.example.data.model.TasteMemory
import com.example.data.model.Track

class ArtSongTypeConverters {
    @TypeConverter
    fun fromSourceType(value: SourceType): String = value.name

    @TypeConverter
    fun toSourceType(value: String): SourceType =
        runCatching { SourceType.valueOf(value) }.getOrDefault(SourceType.LOCAL)

    @TypeConverter
    fun fromAudioCodec(value: AudioCodec): String = value.name

    @TypeConverter
    fun toAudioCodec(value: String): AudioCodec =
        runCatching { AudioCodec.valueOf(value) }.getOrDefault(AudioCodec.UNKNOWN)

    @TypeConverter
    fun fromDownloadStatus(value: DownloadStatus): String = value.name

    @TypeConverter
    fun toDownloadStatus(value: String): DownloadStatus =
        runCatching { DownloadStatus.valueOf(value) }.getOrDefault(DownloadStatus.QUEUED)
}

@Database(
    entities = [
        Track::class,
        Playlist::class,
        PlaylistTrackCrossRef::class,
        LibraryFolder::class,
        DacProfile::class,
        DownloadTask::class,
        AddonServer::class,
        TasteMemory::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(ArtSongTypeConverters::class)
abstract class ArtSongDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun folderDao(): FolderDao
    abstract fun dacProfileDao(): DacProfileDao
    abstract fun downloadDao(): DownloadDao
    abstract fun addonServerDao(): AddonServerDao
    abstract fun tasteMemoryDao(): TasteMemoryDao

    companion object {
        @Volatile
        private var INSTANCE: ArtSongDatabase? = null

        fun getInstance(context: Context): ArtSongDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    ArtSongDatabase::class.java,
                    "artsong_library.db"
                ).fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
