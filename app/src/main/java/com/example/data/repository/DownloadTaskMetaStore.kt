package com.example.data.repository

import android.content.Context
import com.example.data.model.DownloadRequestOptions
import com.example.data.model.Track
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class DownloadTaskMeta(
    val taskId: String,
    val track: Track,
    val playlistName: String? = null,
    val options: DownloadRequestOptions = DownloadRequestOptions(),
    val partialFilePath: String? = null,
    val partialStreamUrl: String? = null,
    val progressPercent: Int = 0,
    val isVideo: Boolean = false,
    val savedUri: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

class DownloadTaskMetaStore(context: Context) {
    private val file = File(context.filesDir, "download_task_meta.json")
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }
    private val lock = Any()
    private val cache = ConcurrentHashMap<String, DownloadTaskMeta>()

    init {
        loadFromDisk()
    }

    private fun loadFromDisk() {
        runCatching {
            if (!file.exists()) return
            val raw = file.readText()
            if (raw.isBlank()) return
            val list = json.decodeFromString<List<DownloadTaskMeta>>(raw)
            list.forEach { cache[it.taskId] = it }
        }
    }

    private fun saveToDisk() {
        synchronized(lock) {
            runCatching {
                val parent = file.parentFile
                if (parent != null && !parent.exists()) parent.mkdirs()
                val tmp = File(file.parentFile, "${file.name}.tmp")
                val payload = json.encodeToString(cache.values.sortedByDescending { it.createdAt }.take(200))
                tmp.writeText(payload)
                if (!tmp.renameTo(file)) {
                    file.writeText(payload)
                    tmp.delete()
                }
            }
        }
    }

    fun get(taskId: String): DownloadTaskMeta? = cache[taskId]

    fun put(meta: DownloadTaskMeta) {
        cache[meta.taskId] = meta
        saveToDisk()
    }

    fun update(taskId: String, transform: (DownloadTaskMeta) -> DownloadTaskMeta) {
        val current = cache[taskId] ?: return
        cache[taskId] = transform(current)
        saveToDisk()
    }

    fun remove(taskId: String): DownloadTaskMeta? {
        val removed = cache.remove(taskId)
        if (removed != null) saveToDisk()
        return removed
    }
}
