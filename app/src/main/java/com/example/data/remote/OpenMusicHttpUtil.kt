package com.example.data.remote

import com.example.data.model.AudioCodec
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

internal object OpenMusicHttpUtil {
    const val USER_AGENT = "artSong/1.0 (Android; Music Player)"
    const val MAX_JSON_BYTES = 1024 * 1024
    const val MAX_ERROR_BYTES = 16 * 1024

    val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    fun readBoundedString(stream: InputStream?, maxBytes: Int = MAX_JSON_BYTES): String {
        if (stream == null) return ""
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, 0, minOf(buf.size, maxBytes - total))
            if (read <= 0) break
            out.write(buf, 0, read)
            total += read
        }
        return out.toString(StandardCharsets.UTF_8.name())
    }

    fun encodeQuery(value: String): String = URLEncoder.encode(value, StandardCharsets.UTF_8.name())

    fun encodePathSegment(segment: String): String =
        URLEncoder.encode(segment, StandardCharsets.UTF_8.name()).replace("+", "%20")

    fun md5Hex(input: String): String {
        val digest = MessageDigest.getInstance("MD5")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            val v = b.toInt() and 0xFF
            if (v < 0x10) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString()
    }

    fun shortSha256Hex(input: String, length: Int = 10): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(length)
        for (b in digest) {
            if (sb.length >= length) break
            val v = b.toInt() and 0xFF
            if (v < 0x10) sb.append('0')
            sb.append(Integer.toHexString(v))
        }
        return sb.toString().take(length)
    }

    fun encodeBase64Url(input: String): String {
        val bytes = input.toByteArray(StandardCharsets.UTF_8)
        val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val out = StringBuilder(((bytes.size + 2) / 3) * 4)
        var i = 0
        while (i < bytes.size) {
            val b0 = bytes[i].toInt() and 0xFF
            val hasB1 = i + 1 < bytes.size
            val hasB2 = i + 2 < bytes.size
            val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
            val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
            out.append(table[b0 ushr 2])
            out.append(table[((b0 and 0x03) shl 4) or (b1 ushr 4)])
            if (hasB1) out.append(table[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
            if (hasB2) out.append(table[b2 and 0x3F])
            i += 3
        }
        return out.toString()
    }

    fun decodeBase64Url(encoded: String): String? {
        val clean = encoded.trim().filterNot { it.isWhitespace() }
        if (clean.isEmpty()) return null
        val out = ByteArrayOutputStream((clean.length * 3) / 4)
        var buffer = 0
        var bits = 0
        for (ch in clean) {
            if (ch == '=') break
            val v = when (ch) {
                in 'A'..'Z' -> ch - 'A'
                in 'a'..'z' -> ch - 'a' + 26
                in '0'..'9' -> ch - '0' + 52
                '-', '+' -> 62
                '_', '/' -> 63
                else -> return null
            }
            buffer = (buffer shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out.write((buffer ushr bits) and 0xFF)
            }
        }
        return runCatching { out.toString(StandardCharsets.UTF_8.name()) }.getOrNull()
    }

    fun extensionForCodec(codec: AudioCodec): String = when (codec) {
        AudioCodec.FLAC -> "flac"
        AudioCodec.MP3 -> "mp3"
        AudioCodec.OPUS -> "ogg"
        AudioCodec.ALAC -> "m4a"
        AudioCodec.WAV -> "wav"
        AudioCodec.AIFF -> "aiff"
        AudioCodec.WEBM -> "webm"
        AudioCodec.M4A -> "m4a"
        else -> "mp3"
    }

    fun defaultBitrateKbps(codec: AudioCodec): Int = when (codec) {
        AudioCodec.FLAC, AudioCodec.ALAC -> 1000
        AudioCodec.WAV, AudioCodec.AIFF -> 1411
        AudioCodec.M4A -> 256
        AudioCodec.MP3 -> 192
        AudioCodec.OPUS -> 160
        else -> 192
    }

    fun JsonObject.str(vararg keys: String): String? {
        for (key in keys) {
            val el: JsonElement = this[key] ?: continue
            if (el is JsonNull) continue
            when (el) {
                is JsonPrimitive -> {
                    val v = el.contentOrNull?.trim()
                    if (!v.isNullOrBlank() && !v.equals("null", ignoreCase = true)) return v
                }
                is JsonArray -> {
                    val joined = el.mapNotNull { item ->
                        (item as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
                    }.joinToString(", ")
                    if (joined.isNotBlank()) return joined
                }
                else -> Unit
            }
        }
        return null
    }

    fun JsonObject.intVal(vararg keys: String): Int? {
        for (key in keys) {
            val p = this[key] as? JsonPrimitive ?: continue
            p.intOrNull?.let { return it }
            p.contentOrNull?.trim()?.toDoubleOrNull()?.let { return it.toInt() }
        }
        return null
    }

    fun JsonObject.longVal(vararg keys: String): Long? {
        for (key in keys) {
            val p = this[key] as? JsonPrimitive ?: continue
            p.longOrNull?.let { return it }
            p.contentOrNull?.trim()?.toDoubleOrNull()?.let { return it.toLong() }
        }
        return null
    }

    fun JsonObject.doubleVal(vararg keys: String): Double? {
        for (key in keys) {
            val p = this[key] as? JsonPrimitive ?: continue
            p.doubleOrNull?.let { return it }
            p.contentOrNull?.trim()?.toDoubleOrNull()?.let { return it }
        }
        return null
    }

    fun JsonObject.boolVal(vararg keys: String): Boolean? {
        for (key in keys) {
            val p = this[key] as? JsonPrimitive ?: continue
            p.booleanOrNull?.let { return it }
            when (p.contentOrNull?.trim()?.lowercase(Locale.US)) {
                "true", "1", "yes" -> return true
                "false", "0", "no" -> return false
            }
        }
        return null
    }
}
