package com.example.data.local

import android.content.Context
import com.example.data.model.Track
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

@Serializable
private data class ExcludedTracksSnapshot(
    val excludedIds: Set<String> = emptySet(),
    val excludedUris: Set<String> = emptySet(),
    val excludedPaths: Set<String> = emptySet()
)

/**
 * Persists user-removed local tracks so automatic MediaStore/library scans never re-import them
 * unless the user explicitly runs a manual Scan or Import.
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
    private var loaded = false

    private fun ensureLoadedLocked() {
        if (loaded) return
        loaded = true
        if (!storeFile.exists()) return
        runCatching {
            val snap = json.decodeFromString<ExcludedTracksSnapshot>(storeFile.readText())
            excludedIds.addAll(snap.excludedIds)
            excludedUris.addAll(snap.excludedUris)
            excludedPaths.addAll(snap.excludedPaths)
        }
    }

    private fun persistLocked() {
        runCatching {
            val snap = ExcludedTracksSnapshot(
                excludedIds = excludedIds.toSet(),
                excludedUris = excludedUris.toSet(),
                excludedPaths = excludedPaths.toSet()
            )
            val tmp = File(storeFile.parentFile, "${storeFile.name}.tmp")
            tmp.writeText(json.encodeToString(snap))
            if (!tmp.renameTo(storeFile)) {
                storeFile.writeText(json.encodeToString(snap))
                tmp.delete()
            }
        }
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

    fun isExcluded(trackId: String, uri: String, folderPath: String, fileName: String): Boolean {
        synchronized(lock) {
            ensureLoadedLocked()
            if (trackId.isNotBlank() && trackId in excludedIds) return true
            if (uri.isNotBlank() && uri in excludedUris) return true
            val pathKey = normalizePathKey(folderPath, fileName)
            if (pathKey != null && pathKey in excludedPaths) return true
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
            if (excludedIds.isEmpty() && excludedUris.isEmpty() && excludedPaths.isEmpty()) return
            excludedIds.clear()
            excludedUris.clear()
            excludedPaths.clear()
            persistLocked()
        }
    }

    companion object {
        fun normalizePathKey(folderPath: String, fileName: String): String? {
            val cleanFile = fileName.trim().lowercase(Locale.US)
            if (cleanFile.isBlank()) return null
            val cleanFolder = folderPath.trim().replace('\\', '/').trimEnd('/').lowercase(Locale.US)
            return if (cleanFolder.isNotBlank()) "$cleanFolder/$cleanFile" else cleanFile
        }
    }
}
