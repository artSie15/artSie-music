package com.example.data.local

import android.content.Context
import com.example.data.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

@Serializable
data class HiddenFolderRecord(
    val path: String,
    val displayName: String,
    val safUri: String? = null,
    val storageType: String = "Internal",
    val trackCount: Int = 0,
    val hiddenAt: Long = System.currentTimeMillis()
)

@Serializable
data class HiddenAlbumArtistRecord(
    val artistName: String,
    val trackCount: Int = 0,
    val hiddenAt: Long = System.currentTimeMillis()
)

@Serializable
private data class ExcludedTracksSnapshot(
    val excludedIds: Set<String> = emptySet(),
    val excludedUris: Set<String> = emptySet(),
    val excludedPaths: Set<String> = emptySet(),
    val excludedFolderPaths: Set<String> = emptySet(),
    val excludedFolderUris: Set<String> = emptySet(),
    val hiddenFolders: List<HiddenFolderRecord> = emptyList(),
    val excludedAlbumArtists: Set<String> = emptySet(),
    val hiddenAlbumArtists: List<HiddenAlbumArtistRecord> = emptyList()
)

/**
 * Persists hidden/removed local folders and tracks so scans and imports never re-add them
 * until the user explicitly removes them from the Hidden tab.
 */
class ExcludedTracksStore(context: Context) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val storeFile = File(context.filesDir, "excluded_library_tracks.json")
    private val lock = Any()

    private val excludedIds = LinkedHashSet<String>()
    private val excludedUris = LinkedHashSet<String>()
    private val excludedPaths = LinkedHashSet<String>()
    private val excludedFolderPaths = LinkedHashSet<String>()
    private val excludedFolderUris = LinkedHashSet<String>()
    private val hiddenFolders = ArrayList<HiddenFolderRecord>()
    private val excludedAlbumArtists = LinkedHashSet<String>()
    private val hiddenAlbumArtists = ArrayList<HiddenAlbumArtistRecord>()
    private var loaded = false

    private val _hiddenFoldersFlow = MutableStateFlow<List<HiddenFolderRecord>>(emptyList())
    val hiddenFoldersFlow: StateFlow<List<HiddenFolderRecord>> = _hiddenFoldersFlow.asStateFlow()

    private val _hiddenAlbumArtistsFlow = MutableStateFlow<List<HiddenAlbumArtistRecord>>(emptyList())
    val hiddenAlbumArtistsFlow: StateFlow<List<HiddenAlbumArtistRecord>> = _hiddenAlbumArtistsFlow.asStateFlow()

    init {
        synchronized(lock) {
            ensureLoadedLocked()
        }
    }

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        if (!storeFile.exists()) return
        runCatching {
            val snap = json.decodeFromString<ExcludedTracksSnapshot>(storeFile.readText())
            excludedIds.addAll(snap.excludedIds)
            excludedUris.addAll(snap.excludedUris)
            excludedPaths.addAll(snap.excludedPaths)
            excludedFolderPaths.addAll(snap.excludedFolderPaths)
            excludedFolderUris.addAll(snap.excludedFolderUris)
            hiddenFolders.clear()
            hiddenFolders.addAll(snap.hiddenFolders)
            excludedAlbumArtists.addAll(snap.excludedAlbumArtists)
            hiddenAlbumArtists.clear()
            hiddenAlbumArtists.addAll(snap.hiddenAlbumArtists)
            _hiddenFoldersFlow.value = hiddenFolders.toList()
            _hiddenAlbumArtistsFlow.value = hiddenAlbumArtists.toList()
        }
    }

    private fun persistLocked() {
        runCatching {
            val snap = ExcludedTracksSnapshot(
                excludedIds = excludedIds.toSet(),
                excludedUris = excludedUris.toSet(),
                excludedPaths = excludedPaths.toSet(),
                excludedFolderPaths = excludedFolderPaths.toSet(),
                excludedFolderUris = excludedFolderUris.toSet(),
                hiddenFolders = hiddenFolders.toList(),
                excludedAlbumArtists = excludedAlbumArtists.toSet(),
                hiddenAlbumArtists = hiddenAlbumArtists.toList()
            )
            val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
            tmp.writeText(json.encodeToString(snap))
            if (!tmp.renameTo(storeFile)) {
                storeFile.writeText(json.encodeToString(snap))
                tmp.delete()
            }
        }
        _hiddenFoldersFlow.value = hiddenFolders.toList()
        _hiddenAlbumArtistsFlow.value = hiddenAlbumArtists.toList()
    }

    fun excludeTrack(track: Track) {
        excludeTracks(listOf(track))
    }

    fun excludeTracks(tracks: Collection<Track>) {
        if (tracks.isEmpty()) return
        synchronized(lock) {
            ensureLoadedLocked()
            var changed = false
            for (track in tracks) {
                if (track.id.isNotBlank() && excludedIds.add(track.id)) changed = true
                if (track.uri.isNotBlank() && excludedUris.add(track.uri)) changed = true
                val pathKey = normalizePathKey(track.folderPath, track.fileName)
                if (pathKey != null && excludedPaths.add(pathKey)) changed = true
            }
            if (changed) persistLocked()
        }
    }

    fun excludeFolder(record: HiddenFolderRecord) {
        synchronized(lock) {
            ensureLoadedLocked()
            val normalizedPath = normalizeFolderPath(record.path)
            val cleanUri = record.safUri?.trim()?.takeIf { it.isNotBlank() }
            var changed = false
            if (normalizedPath.isNotBlank() && excludedFolderPaths.add(normalizedPath)) {
                changed = true
            }
            if (cleanUri != null && excludedFolderUris.add(cleanUri)) {
                changed = true
            }
            val existingIdx = hiddenFolders.indexOfFirst { existing ->
                (normalizedPath.isNotBlank() && normalizeFolderPath(existing.path) == normalizedPath) ||
                    (cleanUri != null && existing.safUri == cleanUri)
            }
            val updatedRecord = record.copy(path = record.path.trim().trimEnd('/'))
            if (existingIdx >= 0) {
                hiddenFolders[existingIdx] = updatedRecord
                changed = true
            } else {
                hiddenFolders.add(0, updatedRecord)
                changed = true
            }
            if (changed) persistLocked()
        }
    }

    fun unexcludeFolder(record: HiddenFolderRecord) {
        synchronized(lock) {
            ensureLoadedLocked()
            val normalizedPath = normalizeFolderPath(record.path)
            val cleanUri = record.safUri?.trim()?.takeIf { it.isNotBlank() }
            var changed = false
            if (normalizedPath.isNotBlank() && excludedFolderPaths.remove(normalizedPath)) {
                changed = true
            }
            if (cleanUri != null && excludedFolderUris.remove(cleanUri)) {
                changed = true
            }
            val removedFolders = hiddenFolders.removeAll { existing ->
                (normalizedPath.isNotBlank() && normalizeFolderPath(existing.path) == normalizedPath) ||
                    (cleanUri != null && existing.safUri == cleanUri)
            }
            if (removedFolders) changed = true
            if (changed) persistLocked()
        }
    }

    fun excludeAlbumArtist(record: HiddenAlbumArtistRecord) {
        synchronized(lock) {
            ensureLoadedLocked()
            val cleanName = record.artistName.trim()
            val key = normalizeAlbumArtistKey(cleanName)
            if (key.isBlank()) return
            var changed = false
            if (excludedAlbumArtists.add(key)) changed = true
            val existingIdx = hiddenAlbumArtists.indexOfFirst {
                normalizeAlbumArtistKey(it.artistName) == key
            }
            val updated = record.copy(artistName = cleanName)
            if (existingIdx >= 0) {
                hiddenAlbumArtists[existingIdx] = updated
                changed = true
            } else {
                hiddenAlbumArtists.add(0, updated)
                changed = true
            }
            if (changed) persistLocked()
        }
    }

    fun unexcludeAlbumArtist(record: HiddenAlbumArtistRecord) {
        synchronized(lock) {
            ensureLoadedLocked()
            val key = normalizeAlbumArtistKey(record.artistName)
            var changed = false
            if (key.isNotBlank() && excludedAlbumArtists.remove(key)) changed = true
            val removed = hiddenAlbumArtists.removeAll {
                normalizeAlbumArtistKey(it.artistName) == key
            }
            if (removed) changed = true
            if (changed) persistLocked()
        }
    }

    fun isAlbumArtistExcluded(albumArtist: String): Boolean {
        synchronized(lock) {
            ensureLoadedLocked()
            val key = normalizeAlbumArtistKey(albumArtist)
            return key.isNotBlank() && key in excludedAlbumArtists
        }
    }

    fun isFolderExcluded(folderPath: String, treeUri: String? = null): Boolean {
        synchronized(lock) {
            ensureLoadedLocked()
            val cleanUri = treeUri?.trim()?.takeIf { it.isNotBlank() }
            if (cleanUri != null && cleanUri in excludedFolderUris) return true
            val normalized = normalizeFolderPath(folderPath)
            if (normalized.isNotBlank()) {
                if (excludedFolderPaths.any { blocked ->
                        normalized == blocked || normalized.startsWith("$blocked/")
                    }
                ) {
                    return true
                }
            }
            return false
        }
    }

    fun isExcluded(trackId: String, uri: String, folderPath: String, fileName: String): Boolean {
        synchronized(lock) {
            ensureLoadedLocked()
            if (trackId.isNotBlank() && trackId in excludedIds) return true
            if (uri.isNotBlank() && uri in excludedUris) return true
            val pathKey = normalizePathKey(folderPath, fileName)
            if (pathKey != null && pathKey in excludedPaths) return true
            if (isFolderExcluded(folderPath)) return true
            return false
        }
    }

    fun unexcludeTracks(tracks: Collection<Track>) {
        if (tracks.isEmpty()) return
        synchronized(lock) {
            ensureLoadedLocked()
            var changed = false
            for (track in tracks) {
                if (excludedIds.remove(track.id)) changed = true
                if (excludedUris.remove(track.uri)) changed = true
                val pathKey = normalizePathKey(track.folderPath, track.fileName)
                if (pathKey != null && excludedPaths.remove(pathKey)) changed = true
            }
            if (changed) persistLocked()
        }
    }

    fun unexcludeByUriOrFileName(savedUri: String, fileName: String) {
        synchronized(lock) {
            ensureLoadedLocked()
            var changed = false
            if (savedUri.isNotBlank()) {
                if (excludedUris.remove(savedUri)) changed = true
                val idFromUri = savedUri.substringAfterLast('/', "").toLongOrNull()
                if (idFromUri != null) {
                    if (excludedIds.remove("ms_$idFromUri")) changed = true
                    if (excludedIds.remove("msv_$idFromUri")) changed = true
                }
            }
            val cleanName = fileName.trim().lowercase(Locale.US)
            if (cleanName.isNotBlank()) {
                val removedPaths = excludedPaths.removeAll { it.endsWith("/$cleanName") || it == cleanName }
                if (removedPaths) changed = true
            }
            if (changed) persistLocked()
        }
    }

    fun clearAll() {
        synchronized(lock) {
            ensureLoadedLocked()
            if (
                excludedIds.isEmpty() &&
                excludedUris.isEmpty() &&
                excludedPaths.isEmpty() &&
                excludedFolderPaths.isEmpty() &&
                excludedFolderUris.isEmpty() &&
                hiddenFolders.isEmpty() &&
                excludedAlbumArtists.isEmpty() &&
                hiddenAlbumArtists.isEmpty()
            ) return
            excludedIds.clear()
            excludedUris.clear()
            excludedPaths.clear()
            excludedFolderPaths.clear()
            excludedFolderUris.clear()
            hiddenFolders.clear()
            excludedAlbumArtists.clear()
            hiddenAlbumArtists.clear()
            persistLocked()
        }
    }

    companion object {
        fun normalizeFolderPath(folderPath: String): String {
            return folderPath.trim().replace('\\', '/').trimEnd('/').lowercase(Locale.US)
        }

        fun normalizeAlbumArtistKey(albumArtist: String): String {
            return albumArtist.trim().lowercase(Locale.US)
        }

        fun normalizePathKey(folderPath: String, fileName: String): String? {
            val cleanFile = fileName.trim().lowercase(Locale.US)
            if (cleanFile.isBlank()) return null
            val cleanFolder = normalizeFolderPath(folderPath)
            return if (cleanFolder.isNotBlank()) "$cleanFolder/$cleanFile" else cleanFile
        }

        fun matchesFolder(record: HiddenFolderRecord, track: Track): Boolean {
            val targetPath = normalizeFolderPath(record.path)
            val rawTrackPath = track.folderPath.trim().ifBlank {
                if (track.uri.startsWith("file://")) {
                    track.uri.removePrefix("file://").substringBeforeLast('/', "")
                } else ""
            }
            val trackPath = normalizeFolderPath(rawTrackPath)
            if (targetPath.isNotBlank() && trackPath.isNotBlank()) {
                if (trackPath == targetPath || trackPath.startsWith("$targetPath/")) {
                    return true
                }
            }
            return false
        }

        fun matchesAlbumArtist(record: HiddenAlbumArtistRecord, track: Track): Boolean {
            val target = normalizeAlbumArtistKey(record.artistName)
            if (target.isBlank()) return false
            val trackAlbumArtist = normalizeAlbumArtistKey(track.albumArtist.ifBlank { track.artist })
            return trackAlbumArtist == target
        }
    }
}
