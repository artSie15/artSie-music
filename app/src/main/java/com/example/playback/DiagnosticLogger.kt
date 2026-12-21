package com.example.playback

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DiagnosticLogger(private val context: Context) {
    private val _logs = MutableStateFlow<List<String>>(emptyList())
    val logs: StateFlow<List<String>> = _logs.asStateFlow()

    private val formatter = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun log(tag: String, message: String) {
        val entry = "[${formatter.format(Date())}] [$tag] $message"
        _logs.value = (_logs.value + entry).takeLast(300)
    }

    fun exportToLocalFile(): File {
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "diagnostics")
        if (!dir.exists()) dir.mkdirs()
        val file = File(dir, "artsong_diagnostics_${System.currentTimeMillis()}.log")
        val header = buildString {
            appendLine("=== artSie Local Diagnostic Log ===")
            appendLine("Exported: ${Date()}")
            appendLine("Privacy: Local-only export, zero cloud telemetry")
            appendLine("====================================")
        }
        file.writeText(header + _logs.value.joinToString("\n"))
        log("Diagnostics", "Exported local log to ${file.absolutePath}")
        return file
    }

    fun writeToSafUri(uri: Uri): Boolean {
        return runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                val content = buildString {
                    appendLine("=== artSie Local Diagnostic Log ===")
                    appendLine("Exported: ${Date()}")
                    appendLine("Privacy: Local-only export, zero cloud telemetry")
                    appendLine("====================================")
                    appendLine(_logs.value.joinToString("\n"))
                }
                out.write(content.toByteArray())
            }
            true
        }.getOrDefault(false)
    }
}
