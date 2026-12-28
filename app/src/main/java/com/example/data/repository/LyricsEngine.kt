package com.example.data.repository

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.data.local.TrackDao
import com.example.data.model.LyricLine
import com.example.data.model.LyricWord
import com.example.data.model.LyricsDocument
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class OfflineAudioBeatProfile(
    val bpm: Int,
    val firstBeatMs: Long,
    val beatIntervalMs: Long = (60_000L / bpm.coerceIn(50, 180)),
    val confidence: Float = 0.5f
)

/**
 * Pure-Kotlin offline embedded lyrics extractor supporting:
 * - MP3 ID3v2 (v2.2 / v2.3 / v2.4) SYLT (synchronized) & USLT (unsynchronized)
 * - FLAC Vorbis Comment metadata block (SYNCEDLYRICS / LYRICS / UNSYNCEDLYRICS)
 * - MP4 / M4A iTunes atom (moov -> udta -> meta -> ilst -> ©lyr)
 */
object EmbeddedLyricsExtractor {
    private const val MAX_SCAN_BYTES = 2 * 1024 * 1024

    fun extract(inputStream: InputStream, hint: String = ""): String? {
        return runCatching {
            val buffered = if (inputStream.markSupported()) inputStream else BufferedInputStream(inputStream, 64 * 1024)
            buffered.mark(64)
            val probe = ByteArray(16)
            val probeRead = readUpTo(buffered, probe, 16)
            if (probeRead < 4) return null
            buffered.reset()

            val headerMagic = String(probe, 0, minOf(4, probeRead), Charsets.ISO_8859_1)
            val lowerHint = hint.lowercase(Locale.US)
            when {
                headerMagic.startsWith("ID3") || lowerHint.endsWith("mp3") -> extractFromId3v2(buffered)
                headerMagic == "fLaC" || lowerHint.endsWith("flac") -> extractFromFlac(buffered)
                probeRead >= 8 && String(probe, 4, 4, Charsets.ISO_8859_1) == "ftyp" ||
                    lowerHint.endsWith("m4a") || lowerHint.endsWith("mp4") || lowerHint.endsWith("aac") ->
                    extractFromMp4(buffered)
                else -> null
            }
        }.getOrNull()
    }

    private fun extractFromId3v2(stream: InputStream): String? {
        val header = readExact(stream, 10) ?: return null
        if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
            return null
        }
        val majorVersion = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = decodeSynchsafeInt(header, 6).coerceAtMost(MAX_SCAN_BYTES)
        if (tagSize <= 0) return null

        val tagBytes = readExact(stream, tagSize) ?: return null
        var offset = 0

        // Skip extended header if present (ID3v2.3 / v2.4)
        if ((flags and 0x40) != 0 && offset + 4 <= tagBytes.size) {
            val extSize = if (majorVersion >= 4) {
                decodeSynchsafeInt(tagBytes, offset)
            } else {
                4 + readInt32BE(tagBytes, offset)
            }
            offset += extSize.coerceAtLeast(0)
        }

        var usltFallback: String? = null
        val frameHeaderSize = if (majorVersion == 2) 6 else 10

        while (offset + frameHeaderSize <= tagBytes.size) {
            if (tagBytes[offset].toInt() == 0) break // padding reached

            val frameId: String
            val frameSize: Int
            if (majorVersion == 2) {
                frameId = String(tagBytes, offset, 3, Charsets.ISO_8859_1)
                frameSize = ((tagBytes[offset + 3].toInt() and 0xFF) shl 16) or
                    ((tagBytes[offset + 4].toInt() and 0xFF) shl 8) or
                    (tagBytes[offset + 5].toInt() and 0xFF)
                offset += 6
            } else {
                frameId = String(tagBytes, offset, 4, Charsets.ISO_8859_1)
                frameSize = if (majorVersion >= 4) {
                    decodeSynchsafeInt(tagBytes, offset + 4)
                } else {
                    readInt32BE(tagBytes, offset + 4)
                }
                offset += 10
            }

            if (frameSize <= 0 || offset + frameSize > tagBytes.size) break
            val payload = tagBytes.copyOfRange(offset, offset + frameSize)
            offset += frameSize

            if (frameId == "SYLT" || frameId == "SLT") {
                val parsed = parseId3SyltFrame(payload)
                if (!parsed.isNullOrBlank()) return parsed
            } else if ((frameId == "USLT" || frameId == "ULT") && usltFallback == null) {
                val parsed = parseId3UsltFrame(payload)
                if (!parsed.isNullOrBlank()) usltFallback = parsed
            }
        }
        return usltFallback
    }

    private fun parseId3UsltFrame(payload: ByteArray): String? {
        if (payload.size < 5) return null
        val encoding = payload[0].toInt() and 0xFF
        val charset = id3Charset(encoding)
        val afterDesc = skipNullTerminated(payload, start = 4, encoding = encoding)
        if (afterDesc >= payload.size) return null
        val raw = String(payload, afterDesc, payload.size - afterDesc, charset)
            .replace("\u0000", "")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .trim()
        return raw.takeIf { it.isNotBlank() }
    }

    private fun parseId3SyltFrame(payload: ByteArray): String? {
        if (payload.size < 7) return null
        val encoding = payload[0].toInt() and 0xFF
        val charset = id3Charset(encoding)
        val timestampFormat = payload[4].toInt() and 0xFF
        if (timestampFormat != 2) return null // require millisecond timestamps
        var pos = skipNullTerminated(payload, start = 6, encoding = encoding)
        val lrcLines = mutableListOf<String>()
        val isTwoByte = encoding == 1 || encoding == 2

        while (pos < payload.size - 4) {
            val termEnd = findTerminatorIndex(payload, pos, isTwoByte)
            val textBytesEnd = if (termEnd < 0) payload.size else termEnd
            val chunk = String(payload, pos, (textBytesEnd - pos).coerceAtLeast(0), charset)
                .replace("\u0000", "")
                .replace('\r', ' ')
                .replace('\n', ' ')
                .trim()
            val afterNull = if (termEnd < 0) payload.size else termEnd + if (isTwoByte) 2 else 1
            if (afterNull + 4 > payload.size) break
            val ms = readInt32BE(payload, afterNull).toLong() and 0xFFFFFFFFL
            pos = afterNull + 4
            if (chunk.isNotBlank()) {
                lrcLines.add("${LyricsEngine.formatLrcTimestamp(ms)}$chunk")
            }
        }
        return lrcLines.joinToString("\n").takeIf { it.isNotBlank() }
    }

    private fun extractFromFlac(stream: InputStream): String? {
        val sig = readExact(stream, 4) ?: return null
        if (String(sig, Charsets.ISO_8859_1) != "fLaC") return null

        var syncedCandidate: String? = null
        var lyricsCandidate: String? = null

        var bytesRead = 4
        while (bytesRead < MAX_SCAN_BYTES) {
            val blockHdr = readExact(stream, 4) ?: break
            bytesRead += 4
            val isLast = (blockHdr[0].toInt() and 0x80) != 0
            val blockType = blockHdr[0].toInt() and 0x7F
            val length = ((blockHdr[1].toInt() and 0xFF) shl 16) or
                ((blockHdr[2].toInt() and 0xFF) shl 8) or
                (blockHdr[3].toInt() and 0xFF)

            if (length < 0 || bytesRead + length > MAX_SCAN_BYTES) break

            if (blockType == 4) { // VORBIS_COMMENT
                val data = readExact(stream, length) ?: break
                val (synced, plain) = parseVorbisCommentLyrics(data)
                if (!synced.isNullOrBlank()) syncedCandidate = synced
                if (!plain.isNullOrBlank()) lyricsCandidate = plain
                if (syncedCandidate != null) return syncedCandidate
            } else {
                skipFully(stream, length.toLong())
            }
            bytesRead += length
            if (isLast) break
        }
        return syncedCandidate ?: lyricsCandidate
    }

    private fun parseVorbisCommentLyrics(data: ByteArray): Pair<String?, String?> {
        if (data.size < 8) return null to null
        val buf = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = buf.int
        if (vendorLen < 0 || vendorLen > buf.remaining()) return null to null
        buf.position(buf.position() + vendorLen)
        if (buf.remaining() < 4) return null to null
        val count = buf.int.coerceIn(0, 512)

        var synced: String? = null
        var plain: String? = null

        repeat(count) {
            if (buf.remaining() < 4) return@repeat
            val len = buf.int
            if (len < 0 || len > buf.remaining()) return@repeat
            val bytes = ByteArray(len)
            buf.get(bytes)
            val entry = String(bytes, Charsets.UTF_8)
            val eqIdx = entry.indexOf('=')
            if (eqIdx <= 0) return@repeat
            val key = entry.substring(0, eqIdx).trim().uppercase(Locale.US)
            val value = entry.substring(eqIdx + 1).replace("\r\n", "\n").replace('\r', '\n').trim()
            if (value.isBlank()) return@repeat
            when (key) {
                "SYNCEDLYRICS", "SYNC_LYRICS", "LRC" -> synced = value
                "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS" -> {
                    if (plain == null) plain = value
                }
            }
        }
        return synced to plain
    }

    private fun extractFromMp4(stream: InputStream): String? {
        val raw = readUpToByteLimit(stream, MAX_SCAN_BYTES)
        if (raw.size < 16) return null
        return findMp4LyricsInRange(raw, 0, raw.size)
    }

    private fun findMp4LyricsInRange(data: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (pos + 8 <= end) {
            val size32 = readInt32BE(data, pos).toLong() and 0xFFFFFFFFL
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            var headerSize = 8
            val boxSize: Long = when (size32) {
                0L -> (end - pos).toLong()
                1L -> {
                    if (pos + 16 > end) return null
                    headerSize = 16
                    readInt64BE(data, pos + 8)
                }
                else -> size32
            }
            if (boxSize < headerSize || pos + boxSize > end) break
            val contentStart = pos + headerSize
            val contentEnd = (pos + boxSize).toInt()

            when (type) {
                "moov", "udta", "ilst" -> {
                    val found = findMp4LyricsInRange(data, contentStart, contentEnd)
                    if (found != null) return found
                }
                "meta" -> {
                    val childStart = (contentStart + 4).coerceAtMost(contentEnd)
                    val found = findMp4LyricsInRange(data, childStart, contentEnd)
                    if (found != null) return found
                }
                "\u00A9lyr" -> {
                    val extracted = parseMp4DataAtom(data, contentStart, contentEnd)
                    if (!extracted.isNullOrBlank()) return extracted
                }
            }
            pos = contentEnd
        }
        return null
    }

    private fun parseMp4DataAtom(data: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (pos + 8 <= end) {
            val size = readInt32BE(data, pos)
            val type = String(data, pos + 4, 4, Charsets.ISO_8859_1)
            if (size < 8 || pos + size > end) break
            if (type == "data" && size > 16) {
                val textBytesStart = pos + 16
                val textBytesEnd = pos + size
                val text = String(data, textBytesStart, textBytesEnd - textBytesStart, Charsets.UTF_8)
                    .replace("\r\n", "\n")
                    .replace('\r', '\n')
                    .trim()
                if (text.isNotBlank()) return text
            }
            pos += size
        }
        return null
    }

    private fun id3Charset(encoding: Int): Charset = when (encoding) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.ISO_8859_1
    }

    private fun skipNullTerminated(bytes: ByteArray, start: Int, encoding: Int): Int {
        val isTwoByte = encoding == 1 || encoding == 2
        val idx = findTerminatorIndex(bytes, start, isTwoByte)
        return if (idx < 0) bytes.size else idx + if (isTwoByte) 2 else 1
    }

    private fun findTerminatorIndex(bytes: ByteArray, start: Int, isTwoByte: Boolean): Int {
        var i = start
        if (isTwoByte) {
            while (i + 1 < bytes.size) {
                if (bytes[i].toInt() == 0 && bytes[i + 1].toInt() == 0) return i
                i += 2
            }
        } else {
            while (i < bytes.size) {
                if (bytes[i].toInt() == 0) return i
                i++
            }
        }
        return -1
    }

    private fun decodeSynchsafeInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0x7F) shl 21) or
            ((b[off + 1].toInt() and 0x7F) shl 14) or
            ((b[off + 2].toInt() and 0x7F) shl 7) or
            (b[off + 3].toInt() and 0x7F)

    private fun readInt32BE(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xFF) shl 24) or
            ((b[off + 1].toInt() and 0xFF) shl 16) or
            ((b[off + 2].toInt() and 0xFF) shl 8) or
            (b[off + 3].toInt() and 0xFF)

    private fun readInt64BE(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (b[off + i].toLong() and 0xFFL)
        }
        return v
    }

    private fun readExact(stream: InputStream, count: Int): ByteArray? {
        val buf = ByteArray(count)
        val got = readUpTo(stream, buf, count)
        return if (got == count) buf else null
    }

    private fun readUpTo(stream: InputStream, buf: ByteArray, count: Int): Int {
        var total = 0
        while (total < count) {
            val n = stream.read(buf, total, count - total)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun readUpToByteLimit(stream: InputStream, limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        var remaining = limit
        while (remaining > 0) {
            val n = stream.read(chunk, 0, minOf(chunk.size, remaining))
            if (n <= 0) break
            out.write(chunk, 0, n)
            remaining -= n
        }
        return out.toByteArray()
    }

    private fun skipFully(stream: InputStream, bytes: Long) {
        var rem = bytes
        val scratch = ByteArray(4096)
        while (rem > 0) {
            val skipped = stream.skip(rem)
            if (skipped > 0) {
                rem -= skipped
            } else {
                val n = stream.read(scratch, 0, minOf(scratch.size.toLong(), rem).toInt())
                if (n <= 0) break
                rem -= n
            }
        }
    }
}

class LyricsEngine(
    private val context: Context,
    private val trackDao: TrackDao,
    private val logger: DiagnosticLogger
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    private fun ensureCacheDir(): File =
        File(context.filesDir, "lyrics_cache").apply {
            if (!exists()) mkdirs()
        }

    private val offsetPrefs by lazy {
        context.getSharedPreferences(OFFSET_PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun getSavedOffsetMs(track: Track): Long {
        return if (offsetPrefs.contains(track.id)) {
            offsetPrefs.getLong(track.id, 0L)
        } else {
            track.lyricsOffsetMs
        }
    }

    fun isOnlineLyricsSuppressed(trackId: String): Boolean {
        return runCatching {
            File(ensureCacheDir(), "${safeFileKey(trackId)}.no_online").exists()
        }.getOrDefault(false)
    }

    suspend fun loadLyricsForTrack(track: Track, autoRomanize: Boolean): LyricsDocument =
        withContext(Dispatchers.IO) {
            val audioBeatProfile = detectOrLoadBeatProfile(track)
            val fallbackBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(emptyList(), track)
            val beatOffsetMs = audioBeatProfile?.firstBeatMs ?: 0L
            val persistedOffsetMs = getSavedOffsetMs(track)
            val onlineSuppressed = isOnlineLyricsSuppressed(track.id)

            // 1. User-saved main offline / custom / imported .lrc lyrics
            val cachedLrc = findCustomCachedLrc(track)
            if (cachedLrc != null) {
                val lines = parseFlexibleLyrics(cachedLrc, track.durationMs, autoRomanize, audioBeatProfile)
                if (lines.isNotEmpty()) {
                    return@withContext LyricsDocument(
                        trackId = track.id,
                        provider = "Main Lyrics (.LRC)",
                        isSynced = true,
                        offsetMs = persistedOffsetMs,
                        estimatedBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(lines, track),
                        beatOffsetMs = beatOffsetMs,
                        hasRealLyrics = true,
                        isOnlineSource = false,
                        onlineLyricsRemoved = onlineSuppressed,
                        lines = lines
                    )
                }
            }

            // 2. Local sidecar .lrc / .txt (supports file://, MediaStore folderPath/fileName, & SAF DocumentFile)
            val sidecar = findLocalSidecarLyrics(track)
            if (sidecar != null) {
                val hasTimestamps = LRC_LINE_CHECK.containsMatchIn(sidecar.text)
                val normalized = if (hasTimestamps) {
                    sidecar.text
                } else {
                    convertPlainTextToTimedLrc(sidecar.text, track.durationMs, audioBeatProfile)
                }
                val lines = parseLrc(normalized, autoRomanize, track.durationMs, audioBeatProfile)
                if (lines.isNotEmpty()) {
                    return@withContext LyricsDocument(
                        trackId = track.id,
                        provider = if (hasTimestamps) {
                            "Local .LRC Sidecar"
                        } else if (audioBeatProfile != null) {
                            "Local .TXT (Audio Beat Synced)"
                        } else {
                            "Local .TXT (Rhythm Timed)"
                        },
                        isSynced = hasTimestamps,
                        offsetMs = persistedOffsetMs,
                        estimatedBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(lines, track),
                        beatOffsetMs = beatOffsetMs,
                        hasRealLyrics = true,
                        isOnlineSource = false,
                        onlineLyricsRemoved = onlineSuppressed,
                        lines = lines
                    )
                }
            }

            // 3. Embedded audio tags offline (FLAC VorbisComment, MP3 ID3v2 USLT/SYLT, M4A ©lyr)
            val embeddedRaw = findEmbeddedAudioLyrics(track)
            if (embeddedRaw != null) {
                val hasTimestamps = LRC_LINE_CHECK.containsMatchIn(embeddedRaw)
                val normalized = if (hasTimestamps) {
                    embeddedRaw
                } else {
                    convertPlainTextToTimedLrc(embeddedRaw, track.durationMs, audioBeatProfile)
                }
                val lines = parseLrc(normalized, autoRomanize, track.durationMs, audioBeatProfile)
                if (lines.isNotEmpty()) {
                    return@withContext LyricsDocument(
                        trackId = track.id,
                        provider = if (hasTimestamps) {
                            "Embedded Synced Lyrics"
                        } else if (audioBeatProfile != null) {
                            "Embedded Lyrics (Audio Beat Synced)"
                        } else {
                            "Embedded Lyrics (Rhythm Timed)"
                        },
                        isSynced = hasTimestamps,
                        offsetMs = persistedOffsetMs,
                        estimatedBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(lines, track),
                        beatOffsetMs = beatOffsetMs,
                        hasRealLyrics = true,
                        isOnlineSource = false,
                        onlineLyricsRemoved = onlineSuppressed,
                        lines = lines
                    )
                }
            }

            // 4 & 5. Online LRCLIB cached or fetched (skipped if user removed online lyrics for this track)
            if (!onlineSuppressed) {
                val remoteCached = findCachedRemoteLrc(track)
                if (remoteCached != null) {
                    val hasTimestamps = LRC_LINE_CHECK.containsMatchIn(remoteCached)
                    val normalized = if (hasTimestamps) {
                        remoteCached
                    } else {
                        convertPlainTextToTimedLrc(remoteCached, track.durationMs, audioBeatProfile)
                    }
                    val lines = parseLrc(normalized, autoRomanize, track.durationMs, audioBeatProfile)
                    if (lines.isNotEmpty()) {
                        return@withContext LyricsDocument(
                            trackId = track.id,
                            provider = if (hasTimestamps) "LRCLIB Cached Synced" else "LRCLIB Offline Beat-Timed",
                            isSynced = hasTimestamps,
                            offsetMs = persistedOffsetMs,
                            estimatedBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(lines, track),
                            beatOffsetMs = beatOffsetMs,
                            hasRealLyrics = true,
                            isOnlineSource = true,
                            onlineLyricsRemoved = false,
                            lines = lines
                        )
                    }
                }

                val remote = fetchFromLrcLib(track, audioBeatProfile)
                if (remote != null) {
                    val lines = parseLrc(remote.first, autoRomanize, track.durationMs, audioBeatProfile)
                    if (lines.isNotEmpty()) {
                        saveCachedRemoteLrc(track, remote.first)
                        return@withContext LyricsDocument(
                            trackId = track.id,
                            provider = if (remote.second) {
                                "LRCLIB Synced"
                            } else if (audioBeatProfile != null) {
                                "LRCLIB Beat-Synced"
                            } else {
                                "LRCLIB Rhythm-Timed"
                            },
                            isSynced = remote.second,
                            offsetMs = persistedOffsetMs,
                            estimatedBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(lines, track),
                            beatOffsetMs = beatOffsetMs,
                            hasRealLyrics = true,
                            isOnlineSource = true,
                            onlineLyricsRemoved = false,
                            lines = lines
                        )
                    }
                }
            }

            // 6. Calibration demo tracks vs Offline Rhythm Mode anchored to detected audio BPM
            if (track.id.startsWith("ref_")) {
                val fallbackLrc = buildReferenceLyrics(track)
                val lines = parseLrc(fallbackLrc, autoRomanize, track.durationMs, audioBeatProfile)
                LyricsDocument(
                    trackId = track.id,
                    provider = "artSie Embedded LRC",
                    isSynced = true,
                    offsetMs = persistedOffsetMs,
                    estimatedBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(lines, track),
                    beatOffsetMs = beatOffsetMs,
                    hasRealLyrics = true,
                    isOnlineSource = false,
                    onlineLyricsRemoved = onlineSuppressed,
                    lines = lines
                )
            } else {
                LyricsDocument(
                    trackId = track.id,
                    provider = when {
                        onlineSuppressed -> "Online Lyrics Removed"
                        audioBeatProfile != null -> "Audio Beat Rhythm • ${audioBeatProfile.bpm} BPM"
                        else -> "Offline Rhythm Mode"
                    },
                    isSynced = false,
                    offsetMs = persistedOffsetMs,
                    estimatedBpm = fallbackBpm,
                    beatOffsetMs = beatOffsetMs,
                    hasRealLyrics = false,
                    isOnlineSource = false,
                    onlineLyricsRemoved = onlineSuppressed,
                    lines = emptyList()
                )
            }
        }

    suspend fun removeOnlineLyrics(
        track: Track,
        autoRomanize: Boolean
    ): LyricsDocument = withContext(Dispatchers.IO) {
        val dir = ensureCacheDir()
        val remoteFile = File(dir, "${safeFileKey(track.id)}.remote.lrc")
        val markerFile = File(dir, "${safeFileKey(track.id)}.no_online")
        runCatching { if (remoteFile.exists()) remoteFile.delete() }
            .onFailure { logger.log("Lyrics", "Failed removing cached online lyrics: ${it.message}") }
        runCatching { markerFile.writeText("removed", Charsets.UTF_8) }
            .onFailure { logger.log("Lyrics", "Failed writing no_online marker: ${it.message}") }
        logger.log("Lyrics", "Removed online lyrics for '${track.title}' (ready for custom/imported .LRC)")
        loadLyricsForTrack(track, autoRomanize)
    }

    suspend fun restoreOnlineLyrics(
        track: Track,
        autoRomanize: Boolean
    ): LyricsDocument = withContext(Dispatchers.IO) {
        val markerFile = File(ensureCacheDir(), "${safeFileKey(track.id)}.no_online")
        runCatching { if (markerFile.exists()) markerFile.delete() }
        logger.log("Lyrics", "Restored online lyrics lookup for '${track.title}'")
        loadLyricsForTrack(track, autoRomanize)
    }

    suspend fun saveCustomLyrics(
        track: Track,
        rawText: String,
        autoRomanize: Boolean
    ): LyricsDocument = withContext(Dispatchers.IO) {
        val cleaned = normalizeRawLyricsText(rawText)
        val dir = ensureCacheDir()
        val targetFile = File(dir, "${safeFileKey(track.id)}.lrc")
        if (cleaned.isBlank()) {
            runCatching { if (targetFile.exists()) targetFile.delete() }
            return@withContext loadLyricsForTrack(track, autoRomanize)
        }
        val audioBeatProfile = detectOrLoadBeatProfile(track)
        val parsedDirect = if (LRC_LINE_CHECK.containsMatchIn(cleaned)) {
            parseLrc(cleaned, autoRomanize, track.durationMs, audioBeatProfile)
        } else {
            emptyList()
        }
        val lrcContent = if (parsedDirect.isNotEmpty()) {
            cleaned
        } else {
            val plainFallback = stripLrcTagsForPlainFallback(cleaned)
            if (plainFallback.isNotBlank()) {
                convertPlainTextToTimedLrc(plainFallback, track.durationMs, audioBeatProfile)
            } else {
                ""
            }
        }
        if (lrcContent.isBlank()) {
            runCatching { if (targetFile.exists()) targetFile.delete() }
            logger.log("Lyrics", "No readable lyric lines found when saving for '${track.title}'")
            return@withContext LyricsDocument(
                trackId = track.id,
                provider = "Main Lyrics (.LRC)",
                isSynced = false,
                offsetMs = getSavedOffsetMs(track),
                estimatedBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(emptyList(), track),
                beatOffsetMs = audioBeatProfile?.firstBeatMs ?: 0L,
                hasRealLyrics = false,
                isOnlineSource = false,
                onlineLyricsRemoved = isOnlineLyricsSuppressed(track.id),
                lines = emptyList()
            )
        }
        val tmpFile = File(dir, "${safeFileKey(track.id)}.lrc.tmp")
        try {
            tmpFile.writeText(lrcContent, Charsets.UTF_8)
            if (!tmpFile.renameTo(targetFile)) {
                targetFile.writeText(lrcContent, Charsets.UTF_8)
                runCatching { tmpFile.delete() }
            }
        } catch (e: Exception) {
            runCatching { tmpFile.delete() }
            logger.log("Lyrics", "Failed saving main .LRC for '${track.title}': ${e.message}")
            throw e
        }
        val persistedOffsetMs = getSavedOffsetMs(track)
        val lines = if (parsedDirect.isNotEmpty()) {
            parsedDirect
        } else {
            parseLrc(lrcContent, autoRomanize, track.durationMs, audioBeatProfile)
        }
        logger.log("Lyrics", "Saved main .LRC lyrics for '${track.title}' (${lines.size} lines, offset=${persistedOffsetMs}ms)")
        LyricsDocument(
            trackId = track.id,
            provider = "Main Lyrics (.LRC)",
            isSynced = true,
            offsetMs = persistedOffsetMs,
            estimatedBpm = audioBeatProfile?.bpm ?: estimateRhythmBpm(lines, track),
            beatOffsetMs = audioBeatProfile?.firstBeatMs ?: 0L,
            hasRealLyrics = lines.isNotEmpty(),
            isOnlineSource = false,
            onlineLyricsRemoved = isOnlineLyricsSuppressed(track.id),
            lines = lines
        )
    }

    suspend fun loadRawEditableLyrics(track: Track): String = withContext(Dispatchers.IO) {
        val beatProfile = detectOrLoadBeatProfile(track)
        findCustomCachedLrc(track)?.let { return@withContext it }
        findLocalSidecarLyrics(track)?.let { side ->
            return@withContext if (LRC_LINE_CHECK.containsMatchIn(side.text)) side.text
            else convertPlainTextToTimedLrc(side.text, track.durationMs, beatProfile)
        }
        findEmbeddedAudioLyrics(track)?.let { emb ->
            return@withContext if (LRC_LINE_CHECK.containsMatchIn(emb)) emb
            else convertPlainTextToTimedLrc(emb, track.durationMs, beatProfile)
        }
        if (isOnlineLyricsSuppressed(track.id)) return@withContext ""
        val doc = loadLyricsForTrack(track, autoRomanize = false)
        if (doc.hasRealLyrics && doc.lines.isNotEmpty()) exportLinesToLrc(doc.lines) else ""
    }

    fun normalizeToLrcForExport(rawText: String, trackDurationMs: Long): String {
        val cleaned = normalizeRawLyricsText(rawText)
        if (cleaned.isBlank()) return ""
        return if (LRC_LINE_CHECK.containsMatchIn(cleaned)) cleaned
        else convertPlainTextToTimedLrc(cleaned, trackDurationMs)
    }

    private fun safeFileKey(trackId: String): String =
        trackId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)

    private fun findCustomCachedLrc(track: Track): String? {
        return runCatching {
            val f = File(ensureCacheDir(), "${safeFileKey(track.id)}.lrc")
            if (f.exists() && f.isFile) decodeLyricsBytes(f.readBytes()).takeIf { it.isNotBlank() } else null
        }.getOrNull()
    }

    private fun findCachedRemoteLrc(track: Track): String? {
        return runCatching {
            val f = File(ensureCacheDir(), "${safeFileKey(track.id)}.remote.lrc")
            if (f.exists() && f.isFile) decodeLyricsBytes(f.readBytes()).takeIf { it.isNotBlank() } else null
        }.getOrNull()
    }

    private fun saveCachedRemoteLrc(track: Track, lrcText: String) {
        runCatching {
            val f = File(ensureCacheDir(), "${safeFileKey(track.id)}.remote.lrc")
            f.writeText(lrcText, Charsets.UTF_8)
        }
    }

    private fun detectOrLoadBeatProfile(track: Track): OfflineAudioBeatProfile? {
        if (track.uri.isBlank() || track.uri.startsWith("http") || track.isUnresolvedRemoteUri) {
            return null
        }
        if (track.sourceType == SourceType.STREAMING) return null

        val cacheFile = File(ensureCacheDir(), "${safeFileKey(track.id)}.beat.txt")
        if (cacheFile.exists() && cacheFile.isFile) {
            val cached = runCatching {
                val parts = cacheFile.readText().trim().split(",")
                if (parts.size >= 3) {
                    val bpm = parts[0].toInt().coerceIn(55, 180)
                    val firstBeatMs = parts[1].toLong().coerceAtLeast(0L)
                    val conf = parts[2].toFloat().coerceIn(0f, 1f)
                    OfflineAudioBeatProfile(bpm = bpm, firstBeatMs = firstBeatMs, confidence = conf)
                } else null
            }.getOrNull()
            if (cached != null) return cached
        }

        val analyzed = analyzeLocalAudioBeatProfile(track) ?: return null
        runCatching {
            cacheFile.writeText("${analyzed.bpm},${analyzed.firstBeatMs},${analyzed.confidence}")
        }
        logger.log(
            "LyricsBeat",
            "Analyzed local beat grid for '${track.title}': ${analyzed.bpm} BPM (offset ${analyzed.firstBeatMs}ms, conf=${"%.2f".format(Locale.US, analyzed.confidence)})"
        )
        return analyzed
    }

    /**
     * Lightweight, zero-permission acoustic onset/tempo analyzer for local device audio.
     * Decodes a short ~14s slice near 18% into the track using MediaExtractor + MediaCodec,
     * computes 20ms frame RMS onset flux, and runs tempo-weighted lag autocorrelation.
     */
    private fun analyzeLocalAudioBeatProfile(track: Track): OfflineAudioBeatProfile? {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        return runCatching {
            val uri = Uri.parse(track.uri)
            val ext = MediaExtractor()
            extractor = ext
            when (uri.scheme) {
                "file" -> ext.setDataSource(uri.path ?: return@runCatching null)
                "content" -> ext.setDataSource(context, uri, null)
                else -> return@runCatching null
            }

            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val fmt = ext.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    audioFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || audioFormat == null) return@runCatching null
            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return@runCatching null
            ext.selectTrack(audioTrackIdx)

            val durationUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) {
                audioFormat.getLong(MediaFormat.KEY_DURATION)
            } else {
                track.durationMs.coerceAtLeast(30_000L) * 1000L
            }
            val startUs = when {
                durationUs > 40_000_000L -> (durationUs * 0.18).toLong()
                durationUs > 16_000_000L -> 4_000_000L
                else -> 0L
            }
            if (startUs > 0L) {
                ext.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            }
            val actualStartMs = (ext.sampleTime.takeIf { it >= 0L } ?: startUs) / 1000L

            val sampleRate = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 192_000)
            } else 44_100
            var channels = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
            } else 2

            val dec = MediaCodec.createDecoderByType(mime)
            codec = dec
            dec.configure(audioFormat, null, null, 0)
            dec.start()

            val hopMs = 20L
            val maxFrames = 700 // 14 seconds of audio energy at 20ms per frame
            val samplesPerHop = ((sampleRate * hopMs) / 1000L).toInt().coerceAtLeast(160)
            val energies = FloatArray(maxFrames)
            var frameCount = 0

            var sumSq = 0.0
            var hopSampleCounter = 0

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val startWallMs = System.currentTimeMillis()
            val maxWallBudgetMs = 1_800L

            while (!outputDone && frameCount < maxFrames && (System.currentTimeMillis() - startWallMs) < maxWallBudgetMs) {
                if (!inputDone) {
                    val inIdx = dec.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val inBuf = dec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val readSize = ext.readSampleData(inBuf, 0)
                            if (readSize < 0) {
                                dec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                dec.queueInputBuffer(inIdx, 0, readSize, ext.sampleTime, 0)
                                ext.advance()
                            }
                        }
                    }
                }

                val outIdx = dec.dequeueOutputBuffer(bufferInfo, 5_000)
                when {
                    outIdx >= 0 -> {
                        val outBuf = dec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val shortBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val step = channels.coerceAtLeast(1)
                            while (shortBuf.remaining() >= step && frameCount < maxFrames) {
                                var mono = 0f
                                for (c in 0 until step) {
                                    mono += shortBuf.get() / 32768f
                                }
                                mono /= step
                                sumSq += (mono * mono)
                                hopSampleCounter++
                                if (hopSampleCounter >= samplesPerHop) {
                                    energies[frameCount++] = sqrt(sumSq / hopSampleCounter).toFloat()
                                    sumSq = 0.0
                                    hopSampleCounter = 0
                                }
                            }
                        }
                        dec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = dec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                    }
                }
            }

            if (frameCount < 80) return@runCatching null
            val fallbackBpm = estimateRhythmBpm(emptyList(), track)
            estimateTrackBeatGridFromEnergy(
                frameEnergy = energies.copyOf(frameCount),
                frameHopMs = hopMs,
                windowStartMs = actualStartMs,
                fallbackBpm = fallbackBpm
            )
        }.getOrNull().also {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
        }
    }

    private data class SidecarResult(val text: String)

    private fun findLocalSidecarLyrics(track: Track): SidecarResult? {
        return runCatching {
            val uri = Uri.parse(track.uri)
            // 1) file:// URI sibling
            if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                val audioFile = File(uri.path!!)
                findSiblingFileText(audioFile.parentFile, audioFile.nameWithoutExtension)?.let {
                    return@runCatching SidecarResult(it)
                }
            }

            // 2) MediaStore / local folderPath + fileName sibling
            if (track.folderPath.isNotBlank() && track.fileName.isNotBlank()) {
                val baseName = track.fileName.substringBeforeLast('.')
                val folder = File(track.folderPath)
                if (folder.exists() && folder.isDirectory) {
                    findSiblingFileText(folder, baseName)?.let {
                        return@runCatching SidecarResult(it)
                    }
                }
            }

            // 3) SAF document URI sibling lookup via parent DocumentFile if available
            if (uri.scheme == "content" && uri.toString().contains("document")) {
                val doc = DocumentFile.fromSingleUri(context, uri)
                val baseName = (doc?.name ?: track.fileName).substringBeforeLast('.')
                val parent = doc?.parentFile
                if (parent != null && baseName.isNotBlank()) {
                    val sibling = parent.findFile("$baseName.lrc")
                        ?: parent.findFile("$baseName.LRC")
                        ?: parent.findFile("$baseName.txt")
                    if (sibling != null && sibling.exists()) {
                        context.contentResolver.openInputStream(sibling.uri)?.use { stream ->
                            val txt = decodeLyricsBytes(stream.readBytes())
                            if (txt.isNotBlank()) return@runCatching SidecarResult(txt)
                        }
                    }
                }
            }
            null
        }.getOrNull()
    }

    private fun findSiblingFileText(parent: File?, baseName: String): String? {
        if (parent == null || baseName.isBlank()) return null
        val candidates = listOf("$baseName.lrc", "$baseName.LRC", "$baseName.txt", "$baseName.TXT")
        for (name in candidates) {
            val file = File(parent, name)
            if (file.exists() && file.isFile && file.canRead()) {
                val text = runCatching { decodeLyricsBytes(file.readBytes()) }.getOrNull()
                if (!text.isNullOrBlank()) return text
            }
        }
        return null
    }

    private fun findEmbeddedAudioLyrics(track: Track): String? {
        if (track.uri.isBlank() || track.uri.startsWith("http") || track.isUnresolvedRemoteUri) {
            return null
        }
        return runCatching {
            val uri = Uri.parse(track.uri)
            val hint = track.fileName.ifBlank { track.codec.label }
            when (uri.scheme) {
                "file" -> uri.path?.let { path ->
                    val file = File(path)
                    if (file.exists() && file.canRead()) {
                        file.inputStream().use { EmbeddedLyricsExtractor.extract(it, hint) }
                    } else null
                }
                "content" -> context.contentResolver.openInputStream(uri)?.use { stream ->
                    EmbeddedLyricsExtractor.extract(stream, hint)
                }
                else -> null
            }
        }.getOrNull()
    }

    private fun fetchFromLrcLib(
        track: Track,
        beatProfile: OfflineAudioBeatProfile? = null
    ): Pair<String, Boolean>? {
        val (cleanArtist, cleanTitle) = extractArtistTitleForLookup(track)
        if (cleanTitle.isBlank()) return null

        // Strategy 1: Exact /api/get when artist & title are known (best duration alignment)
        if (cleanArtist.isNotBlank()) {
            val exact = runCatching {
                val params = mutableListOf(
                    "track_name=${URLEncoder.encode(cleanTitle, "UTF-8")}",
                    "artist_name=${URLEncoder.encode(cleanArtist, "UTF-8")}"
                )
                val album = track.album.trim()
                if (album.isNotBlank() && !album.equals("Unknown Album", ignoreCase = true)) {
                    params.add("album_name=${URLEncoder.encode(album, "UTF-8")}")
                }
                if (track.durationMs >= 15_000L) {
                    params.add("duration=${(track.durationMs / 1000L)}")
                }
                val req = Request.Builder()
                    .url("https://lrclib.net/api/get?${params.joinToString("&")}")
                    .header("User-Agent", "artSong/1.0 (https://github.com/artsong)")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val obj = Json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                    val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (synced.isNotBlank()) return@use (synced to true)
                    val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull.orEmpty()
                    if (plain.isNotBlank()) {
                        convertPlainTextToTimedLrc(plain, track.durationMs, beatProfile) to false
                    } else null
                }
            }.getOrNull()
            if (exact != null) return exact
        }

        // Strategy 2: Scored /api/search using cleaned artist+title or title alone
        val queries = buildList {
            if (cleanArtist.isNotBlank()) add("$cleanTitle $cleanArtist")
            add(cleanTitle)
        }.distinct()

        for (queryText in queries) {
            val matched = runCatching {
                val q = URLEncoder.encode(queryText, "UTF-8")
                val req = Request.Builder()
                    .url("https://lrclib.net/api/search?q=$q")
                    .header("User-Agent", "artSong/1.0 (https://github.com/artsong)")
                    .build()
                http.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    val rawJson = resp.body?.string().orEmpty()
                    pickBestLrcLibCandidateFromJson(rawJson, cleanTitle, cleanArtist, track.durationMs, beatProfile)
                }
            }.getOrNull()
            if (matched != null) return matched
        }
        return null
    }

    fun parseFlexibleLyrics(
        raw: String,
        trackDurationMs: Long,
        autoRomanize: Boolean,
        beatProfile: OfflineAudioBeatProfile? = null
    ): List<LyricLine> {
        val cleaned = normalizeRawLyricsText(raw)
        if (cleaned.isBlank()) return emptyList()
        if (LRC_LINE_CHECK.containsMatchIn(cleaned)) {
            val parsed = parseLrc(cleaned, autoRomanize, trackDurationMs, beatProfile)
            if (parsed.isNotEmpty()) return parsed
        }
        val plainFallback = stripLrcTagsForPlainFallback(cleaned)
        if (plainFallback.isBlank()) return emptyList()
        val normalized = convertPlainTextToTimedLrc(plainFallback, trackDurationMs, beatProfile)
        return parseLrc(normalized, autoRomanize, trackDurationMs, beatProfile)
    }

    fun parseLrc(
        raw: String,
        autoRomanize: Boolean,
        trackDurationMs: Long = 0L,
        beatProfile: OfflineAudioBeatProfile? = null
    ): List<LyricLine> = parseLrcStatic(raw, autoRomanize, trackDurationMs, beatProfile).let { lines ->
        if (!autoRomanize) lines else lines.map { line -> line.copy(romanizedText = romanizeIfNonLatin(line.text)) }
    }

    /**
     * Distributes words within [startMs .. startMs + lineWindowMs] using syllable stress weight,
     * light function-word pickup weights, punctuation breath pauses, and optional beat-grid locking
     * for musical karaoke cadence on local/offline tracks.
     */
    fun buildRhythmWords(
        body: String,
        startMs: Long,
        lineWindowMs: Long,
        beatIntervalMs: Long = 0L,
        firstBeatMs: Long = 0L
    ): List<LyricWord> = buildRhythmWordsStatic(body, startMs, lineWindowMs, beatIntervalMs, firstBeatMs)

    /**
     * Converts plain unsynced lyrics (embedded USLT / VorbisComment / ©lyr / .txt)
     * into musically paced [mm:ss.xx] LRC lines anchored to track duration, syllable density,
     * punctuation breath rests, stanza breaks, and the detected local audio beat grid.
     */
    fun convertPlainTextToTimedLrc(
        plainText: String,
        trackDurationMs: Long,
        beatProfile: OfflineAudioBeatProfile? = null
    ): String = convertPlainTextToTimedLrcStatic(plainText, trackDurationMs, beatProfile)

    fun exportLinesToLrc(lines: List<LyricLine>): String {
        return lines.sortedBy { it.timestampMs }.joinToString("\n") { line ->
            "${formatLrcTimestamp(line.timestampMs)}${line.text}"
        }
    }

    fun estimateRhythmBpm(lines: List<LyricLine>, track: Track): Int {
        if (lines.size >= 3) {
            val spanSec = ((lines.last().timestampMs - lines.first().timestampMs) / 1000f).coerceAtLeast(8f)
            val totalSyllables = lines.sumOf { estimateLineSyllables(it.text) }.coerceAtLeast(lines.size * 4)
            val syllablesPerSec = totalSyllables / spanSec
            // Vocal cadence typically correlates to ~half-beat or eighth-note subdivisions
            val mapped = (72f + syllablesPerSec * 14.5f).roundToInt()
            return mapped.coerceIn(68, 148)
        }
        val genre = track.genre.lowercase(Locale.US)
        return when {
            genre.contains("ballad") || genre.contains("ambient") || genre.contains("jazz") -> 84
            genre.contains("rock") || genre.contains("indie") -> 114
            genre.contains("edm") || genre.contains("dance") || genre.contains("pop") -> 122
            genre.contains("hip") || genre.contains("rap") -> 94
            else -> 104
        }
    }

    private fun estimateWordRhythmWeight(word: String, isLineFinal: Boolean = false): Float {
        val clean = word.lowercase(Locale.US).trim(',', '.', '!', '?', ';', ':', '—', '-', '"', '\'')
        val syllables = estimateLineSyllables(clean).coerceAtLeast(1).toFloat()
        val pickupFactor = if (clean in UNSTRESSED_PICKUP_WORDS) 0.68f else 1f
        val pauseBonus = when {
            word.endsWith('.') || word.endsWith('!') || word.endsWith('?') || word.endsWith('…') -> 1.15f
            word.endsWith(',') || word.endsWith(';') || word.endsWith(':') || word.endsWith('—') -> 0.65f
            isLineFinal -> 0.35f
            else -> 0f
        }
        return (syllables * pickupFactor) + pauseBonus
    }

    private fun estimateLineSyllables(text: String): Int {
        var count = 0
        var inVowelCluster = false
        for (ch in text) {
            val code = ch.code
            val isNonLatinSyllable =
                code in 0xAC00..0xD7A3 ||
                    code in 0x3041..0x30FF ||
                    code in 0x4E00..0x9FFF
            if (isNonLatinSyllable) {
                count++
                inVowelCluster = false
            } else {
                val lower = ch.lowercaseChar()
                val isVowel = lower == 'a' || lower == 'e' || lower == 'i' || lower == 'o' || lower == 'u' || lower == 'y'
                if (isVowel && !inVowelCluster) {
                    count++
                    inVowelCluster = true
                } else if (!isVowel) {
                    inVowelCluster = false
                }
            }
        }
        return count.coerceAtLeast(1)
    }

    private fun estimateSpokenLineDurationMs(body: String): Long {
        val stripped = body.replace(Regex("<[^>]+>"), "")
        val syllables = estimateLineSyllables(stripped)
        return (1100L + syllables * 240L).coerceIn(1800L, 4600L)
    }

    private fun parseMillisFraction(fracStr: String): Long = when (fracStr.length) {
        1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
        2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
        3 -> fracStr.toLongOrNull() ?: 0L
        else -> 0L
    }

    /**
     * Multi-script offline romanization for Japanese (Kana), Korean (Hangul), Cyrillic,
     * Arabic, Hindi (Devanagari), Thai, and Greek.
     */
    fun romanizeIfNonLatin(text: String): String? {
        val hasNonAscii = text.any { it.code > 0x024F }
        if (!hasNonAscii) return null

        val sb = StringBuilder()
        var i = 0
        while (i < text.length) {
            val ch = text[i]
            val code = ch.code
            when {
                // Korean Hangul Syllables (AC00..D7A3)
                code in 0xAC00..0xD7A3 -> sb.append(romanizeHangulSyllable(code))
                // Japanese Hiragana (3040..309F) & Katakana (30A0..30FF)
                code in 0x3041..0x3096 -> sb.append(romanizeKana(ch))
                code in 0x30A1..0x30F6 -> sb.append(romanizeKana((code - 0x60).toChar()))
                // Cyrillic (0400..04FF)
                code in 0x0400..0x04FF -> sb.append(romanizeCyrillic(ch))
                // Devanagari / Hindi (0900..097F)
                code in 0x0900..0x097F -> sb.append(romanizeDevanagari(ch))
                // Arabic (0600..06FF)
                code in 0x0600..0x06FF -> sb.append(romanizeArabic(ch))
                // Thai (0E00..0E7F)
                code in 0x0E00..0x0E7F -> sb.append(romanizeThai(ch))
                // Common CJK characters (4E00..9FFF)
                code in 0x4E00..0x9FFF -> sb.append(romanizeCommonKanjiOrHanzi(ch))
                else -> sb.append(ch)
            }
            i++
        }
        val result = sb.toString().replace(Regex("\\s+"), " ").trim()
        return result.takeIf { it.isNotBlank() && it != text }
    }

    private fun romanizeHangulSyllable(code: Int): String {
        val initials = arrayOf("g","kk","n","d","tt","r","m","b","pp","s","ss","","j","jj","ch","k","t","p","h")
        val medials = arrayOf("a","ae","ya","yae","eo","e","yeo","ye","o","wa","wae","oe","yo","u","wo","we","wi","yu","eu","ui","i")
        val finals = arrayOf("","k","k","ks","n","nj","nh","t","l","lk","lm","lb","ls","lt","lp","lh","m","p","ps","t","t","ng","t","t","k","t","p","t")
        val offset = code - 0xAC00
        val i = offset / (21 * 28)
        val m = (offset % (21 * 28)) / 28
        val f = offset % 28
        return "${initials[i]}${medials[m]}${finals[f]}"
    }

    private fun romanizeKana(ch: Char): String = when (ch) {
        'あ' -> "a"; 'い' -> "i"; 'う' -> "u"; 'え' -> "e"; 'お' -> "o"
        'か' -> "ka"; 'き' -> "ki"; 'く' -> "ku"; 'け' -> "ke"; 'こ' -> "ko"
        'さ' -> "sa"; 'し' -> "shi"; 'す' -> "su"; 'せ' -> "se"; 'そ' -> "so"
        'た' -> "ta"; 'ち' -> "chi"; 'つ' -> "tsu"; 'て' -> "te"; 'と' -> "to"
        'な' -> "na"; 'に' -> "ni"; 'ぬ' -> "nu"; 'ね' -> "ne"; 'の' -> "no"
        'は' -> "ha"; 'ひ' -> "hi"; 'ふ' -> "fu"; 'へ' -> "he"; 'ほ' -> "ho"
        'ま' -> "ma"; 'み' -> "mi"; 'む' -> "mu"; 'め' -> "me"; 'も' -> "mo"
        'や' -> "ya"; 'ゆ' -> "yu"; 'よ' -> "yo"
        'ら' -> "ra"; 'り' -> "ri"; 'る' -> "ru"; 'れ' -> "re"; 'ろ' -> "ro"
        'わ' -> "wa"; 'を' -> "wo"; 'ん' -> "n"
        'が' -> "ga"; 'ぎ' -> "gi"; 'ぐ' -> "gu"; 'げ' -> "ge"; 'ご' -> "go"
        'ざ' -> "za"; 'じ' -> "ji"; 'ず' -> "zu"; 'ぜ' -> "ze"; 'ぞ' -> "zo"
        'だ' -> "da"; 'で' -> "de"; 'ど' -> "do"
        'ば' -> "ba"; 'び' -> "bi"; 'ぶ' -> "bu"; 'べ' -> "be"; 'ぼ' -> "bo"
        'ぱ' -> "pa"; 'ぴ' -> "pi"; 'ぷ' -> "pu"; 'ぺ' -> "pe"; 'ぽ' -> "po"
        'ー' -> "-"
        else -> ""
    }

    private fun romanizeCyrillic(ch: Char): String = when (ch.lowercaseChar()) {
        'а' -> "a"; 'б' -> "b"; 'в' -> "v"; 'г' -> "g"; 'д' -> "d"; 'е' -> "e"; 'ё' -> "yo"
        'ж' -> "zh"; 'з' -> "z"; 'и' -> "i"; 'й' -> "y"; 'к' -> "k"; 'л' -> "l"; 'м' -> "m"
        'н' -> "n"; 'о' -> "o"; 'п' -> "p"; 'р' -> "r"; 'с' -> "s"; 'т' -> "t"; 'у' -> "u"
        'ф' -> "f"; 'х' -> "kh"; 'ц' -> "ts"; 'ч' -> "ch"; 'ш' -> "sh"; 'щ' -> "shch"
        'ъ' -> ""; 'ы' -> "y"; 'ь' -> "'"; 'э' -> "e"; 'ю' -> "yu"; 'я' -> "ya"
        else -> ch.toString()
    }

    private fun romanizeDevanagari(ch: Char): String = when (ch) {
        'अ' -> "a"; 'आ' -> "aa"; 'इ' -> "i"; 'ई' -> "ee"; 'उ' -> "u"; 'ऊ' -> "oo"
        'ए' -> "e"; 'ऐ' -> "ai"; 'ओ' -> "o"; 'औ' -> "au"
        'क' -> "ka"; 'ख' -> "kha"; 'ग' -> "ga"; 'घ' -> "gha"; 'च' -> "cha"; 'ज' -> "ja"
        'ट' -> "ta"; 'ड' -> "da"; 'त' -> "ta"; 'द' -> "da"; 'न' -> "na"; 'प' -> "pa"
        'फ' -> "pha"; 'ब' -> "ba"; 'भ' -> "bha"; 'म' -> "ma"; 'य' -> "ya"; 'र' -> "ra"
        'ल' -> "la"; 'व' -> "va"; 'श' -> "sha"; 'स' -> "sa"; 'ह' -> "ha"
        'ा' -> "a"; 'ि' -> "i"; 'ी' -> "ee"; 'ु' -> "u"; 'ू' -> "oo"; 'े' -> "e"; 'ो' -> "o"
        'ं' -> "n"; '्' -> ""
        else -> ""
    }

    private fun romanizeArabic(ch: Char): String = when (ch) {
        'ا', 'أ', 'إ' -> "a"; 'ب' -> "b"; 'ت' -> "t"; 'ث' -> "th"; 'ج' -> "j"; 'ح' -> "h"
        'خ' -> "kh"; 'د' -> "d"; 'ذ' -> "dh"; 'ر' -> "r"; 'ز' -> "z"; 'س' -> "s"
        'ش' -> "sh"; 'ص' -> "s"; 'ض' -> "d"; 'ط' -> "t"; 'ظ' -> "z"; 'ع' -> "a"
        'غ' -> "gh"; 'ف' -> "f"; 'ق' -> "q"; 'ك' -> "k"; 'ل' -> "l"; 'م' -> "m"
        'ن' -> "n"; 'ه' -> "h"; 'و' -> "w"; 'ي', 'ى' -> "y"; 'ة' -> "a"
        else -> ""
    }

    private fun romanizeThai(ch: Char): String = when (ch) {
        'ก' -> "k"; 'ข', 'ค' -> "kh"; 'ง' -> "ng"; 'จ' -> "ch"; 'ช', 'ซ' -> "ch"
        'ด', 'ต' -> "d"; 'ท', 'ธ' -> "th"; 'น', 'ณ' -> "n"; 'บ' -> "b"; 'ป' -> "p"
        'พ', 'ภ' -> "ph"; 'ม' -> "m"; 'ย' -> "y"; 'ร' -> "r"; 'ล' -> "l"; 'ว' -> "w"
        'ส', 'ศ', 'ษ' -> "s"; 'ห' -> "h"; 'อ' -> "o"; 'า' -> "a"; 'ิ' -> "i"; 'ี' -> "ee"
        'ุ' -> "u"; 'ู' -> "oo"; 'เ' -> "e"; 'โ' -> "o"
        else -> ""
    }

    private fun romanizeCommonKanjiOrHanzi(ch: Char): String = when (ch) {
        '夜' -> "yo"; '明' -> "ake"; '響' -> "hibiki"; '音' -> "oto"; '楽' -> "raku"
        '愛' -> "ai"; '心' -> "kokoro"; '光' -> "hikari"; '夢' -> "yume"; '星' -> "hoshi"
        '空' -> "sora"; '海' -> "umi"; '風' -> "kaze"; '花' -> "hana"; '月' -> "tsuki"
        else -> ""
    }

    suspend fun saveOffset(trackId: String, offsetMs: Long) {
        offsetPrefs.edit().putLong(trackId, offsetMs).apply()
        runCatching { trackDao.setLyricsOffset(trackId, offsetMs) }
        logger.log("Lyrics", "Saved lyrics offset ${offsetMs}ms for track $trackId")
    }

    private fun buildReferenceLyrics(track: Track): String {
        return when (track.id) {
            "ref_dawn_resonance", "ref_crystal_overtone" -> """
                [00:00.20]夜明けの響き (Dawn Resonance)
                [00:04.00]静かな光が心を包む
                [00:08.50]사랑의 노래가 바람에 실려 (Song on the wind)
                [00:13.00]Чистый звук в тишине (Pure sound in silence)
                [00:17.50]24-bit reference harmonics — bit-perfect path
            """.trimIndent()
            else -> """
                [00:00.50]<00:00.50>Warm <00:01.20>analog <00:02.10>harmonics <00:03.00>fill the room
                [00:04.20]<00:04.20>${track.title} <00:05.40>— <00:06.00>${track.artist}
                [00:08.00]<00:08.00>Direct <00:08.90>PCM <00:09.80>path <00:10.70>verified
                [00:12.50]<00:12.50>Zero <00:13.30>resampling <00:14.20>engaged <00:15.20>for studio clarity
                [00:17.50]<00:17.50>Tap <00:18.20>any <00:19.00>line <00:20.00>to seek or share a lyric card
            """.trimIndent()
        }
    }

    companion object {
        private const val OFFSET_PREFS_NAME = "artsong_lyrics_offsets"
        private val LRC_LINE_CHECK = Regex("\\[\\s*\\d{1,3}:\\d{2}(?:[.:]\\d{1,6})?\\s*]")
        private val LRC_META_TAG_LINE = Regex("^\\[(?:ti|ar|al|au|by|offset|re|ve|length|la|id|hash|sign|total|lr):[^]]*]\\s*$", RegexOption.IGNORE_CASE)
        private val AUDIO_EXT_REGEX = Regex("\\.(mp3|flac|wav|m4a|aac|ogg|opus|webm|aiff|aif)$", RegexOption.IGNORE_CASE)
        private val LEADING_TRACK_NUM_REGEX = Regex("^(?:track\\s*)?\\d{1,3}\\s*[.\\-_)]\\s*", RegexOption.IGNORE_CASE)
        private val NOISE_TAG_REGEX = Regex(
            "(?:\\(|\\[)[^)\\]]*(?:official|audio|video|lyric|lyrics|visualizer|hd|hq|remaster|flac|mp3|320kbps|24bit|24-bit|hi-res|hires|explicit|clean)[^)\\]]*(?:\\)|\\])",
            RegexOption.IGNORE_CASE
        )

        fun normalizeRawLyricsText(raw: String): String {
            if (raw.isEmpty()) return ""
            return raw
                .removePrefix("\uFEFF")
                .replace("\uFEFF", "")
                .replace("\u0000", "")
                .replace("\r\n", "\n")
                .replace('\r', '\n')
                .trim()
        }

        fun decodeLyricsBytes(bytes: ByteArray): String {
            if (bytes.isEmpty()) return ""
            val decoded = when {
                bytes.size >= 3 &&
                    (bytes[0].toInt() and 0xFF) == 0xEF &&
                    (bytes[1].toInt() and 0xFF) == 0xBB &&
                    (bytes[2].toInt() and 0xFF) == 0xBF ->
                    String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
                bytes.size >= 2 &&
                    (bytes[0].toInt() and 0xFF) == 0xFF &&
                    (bytes[1].toInt() and 0xFF) == 0xFE ->
                    String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
                bytes.size >= 2 &&
                    (bytes[0].toInt() and 0xFF) == 0xFE &&
                    (bytes[1].toInt() and 0xFF) == 0xFF ->
                    String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
                else -> {
                    val utf8 = String(bytes, Charsets.UTF_8)
                    if (utf8.contains('\uFFFD')) {
                        String(bytes, Charset.forName("ISO-8859-1"))
                    } else {
                        utf8
                    }
                }
            }
            return normalizeRawLyricsText(decoded)
        }

        fun readLyricsFromUri(context: Context, uri: Uri): String {
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw java.io.IOException("Could not open selected lyrics file")
            return stream.use { input ->
                decodeLyricsBytes(input.readBytes())
            }
        }

        fun stripLrcTagsForPlainFallback(raw: String): String {
            return normalizeRawLyricsText(raw)
                .lineSequence()
                .map { it.trim() }
                .filter { it.isNotBlank() && !LRC_META_TAG_LINE.matches(it) }
                .map { it.replace(LRC_LINE_CHECK, "").trim() }
                .filter { it.isNotBlank() }
                .joinToString("\n")
        }

        fun isOnlineLyricsProvider(provider: String?): Boolean {
            if (provider.isNullOrBlank()) return false
            return provider.startsWith("LRCLIB", ignoreCase = true)
        }

        /**
         * Computes the offset such that `currentPositionMs + offsetMs == lineTimestampMs`.
         */
        fun computeAutoSyncOffsetMs(currentPositionMs: Long, lineTimestampMs: Long): Long =
            lineTimestampMs - currentPositionMs

        fun formatLyricsOffset(offsetMs: Long): String = when {
            offsetMs > 0L -> "+${offsetMs}ms"
            offsetMs < 0L -> "${offsetMs}ms"
            else -> "0ms"
        }
        private val UNSTRESSED_PICKUP_WORDS = setOf(
            "a", "an", "the", "in", "on", "at", "to", "of", "for", "and", "or",
            "but", "is", "am", "are", "was", "were", "it", "my", "you", "i", "we", "me", "so"
        )

        fun formatLrcTimestamp(ms: Long): String {
            val safe = ms.coerceAtLeast(0L)
            val mins = safe / 60_000L
            val secs = (safe % 60_000L) / 1000L
            val hundredths = (safe % 1000L) / 10L
            return String.format(Locale.US, "[%02d:%02d.%02d]", mins, secs, hundredths)
        }

        fun cleanTitleForLookup(rawTitle: String, fileName: String = ""): String {
            val base = rawTitle.ifBlank { fileName.substringBeforeLast('.') }
                .replace('_', ' ')
                .let { AUDIO_EXT_REGEX.replace(it, "") }
                .let { LEADING_TRACK_NUM_REGEX.replace(it, "") }
                .let { NOISE_TAG_REGEX.replace(it, " ") }
                .replace(Regex("\\s+"), " ")
                .trim(' ', '-', '_', '|')
            return base.ifBlank { rawTitle.trim() }
        }

        fun extractArtistTitleForLookup(track: Track): Pair<String, String> {
            val cleanedArtist = track.artist.trim()
                .takeIf { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) && !it.equals("<unknown>", ignoreCase = true) }
                ?: ""
            val cleanedTitle = cleanTitleForLookup(track.title, track.fileName)
            if (cleanedArtist.isBlank() && cleanedTitle.contains(" - ")) {
                val left = cleanedTitle.substringBefore(" - ").trim()
                val right = cleanedTitle.substringAfter(" - ").trim()
                if (left.isNotBlank() && right.isNotBlank()) {
                    return left to cleanTitleForLookup(right)
                }
            }
            return cleanedArtist to cleanedTitle
        }

        /**
         * Estimates tempo (BPM) and downbeat phase from an array of frame RMS energy samples
         * via half-wave onset flux + Gaussian-weighted autocorrelation around 85..140 BPM.
         */
        fun estimateTrackBeatGridFromEnergy(
            frameEnergy: FloatArray,
            frameHopMs: Long = 20L,
            windowStartMs: Long = 0L,
            fallbackBpm: Int = 104
        ): OfflineAudioBeatProfile {
            if (frameEnergy.size < 24 || frameHopMs <= 0L) {
                return OfflineAudioBeatProfile(bpm = fallbackBpm.coerceIn(60, 170), firstBeatMs = 0L, confidence = 0.1f)
            }
            val onset = FloatArray(frameEnergy.size)
            for (i in 1 until frameEnergy.size) {
                onset[i] = max(0f, frameEnergy[i] - frameEnergy[i - 1])
            }
            val minLag = (60_000.0 / (168.0 * frameHopMs)).roundToInt().coerceAtLeast(8)
            val maxLag = (60_000.0 / (64.0 * frameHopMs)).roundToInt().coerceAtMost(frameEnergy.size / 3)
            if (maxLag <= minLag) {
                return OfflineAudioBeatProfile(bpm = fallbackBpm.coerceIn(60, 170), firstBeatMs = 0L, confidence = 0.1f)
            }

            var bestLag = minLag
            var bestWeightedScore = -1.0
            var totalScore = 0.0
            var lagCount = 0

            for (lag in minLag..maxLag) {
                var corr = 0.0
                val limit = onset.size - lag
                for (i in 0 until limit) {
                    corr += (onset[i] * onset[i + lag])
                }
                val normCorr = if (limit > 0) corr / limit else 0.0
                val candidateBpm = 60_000.0 / (lag * frameHopMs)
                // Gentle log-Gaussian prior centered near 112 BPM to suppress half/double-time errors
                val octaveDist = ln(candidateBpm / 112.0) / ln(2.0)
                val prior = exp(-0.5 * (octaveDist / 0.55) * (octaveDist / 0.55))
                val weighted = normCorr * (0.7 + 0.3 * prior)
                totalScore += weighted
                lagCount++
                if (weighted > bestWeightedScore) {
                    bestWeightedScore = weighted
                    bestLag = lag
                }
            }

            val detectedBpm = (60_000.0 / (bestLag * frameHopMs)).roundToInt().coerceIn(60, 172)
            val beatIntervalMs = (60_000L / detectedBpm).coerceAtLeast(320L)

            // Phase alignment: pick first beat phase (0 until bestLag) maximizing onset hits on beat grid
            var bestPhase = 0
            var bestPhaseEnergy = -1.0
            for (phase in 0 until bestLag) {
                var hit = 0.0
                var idx = phase
                while (idx < onset.size) {
                    val prev = if (idx > 0) onset[idx - 1] * 0.45 else 0.0
                    val next = if (idx + 1 < onset.size) onset[idx + 1] * 0.45 else 0.0
                    hit += onset[idx] + prev + next
                    idx += bestLag
                }
                if (hit > bestPhaseEnergy) {
                    bestPhaseEnergy = hit
                    bestPhase = phase
                }
            }

            val phaseMsInWindow = bestPhase * frameHopMs
            val firstBeatAbsMs = (windowStartMs + phaseMsInWindow) % beatIntervalMs
            val avgScore = if (lagCount > 0) totalScore / lagCount else 0.0
            val confidence = if (avgScore > 1e-9) {
                ((bestWeightedScore / avgScore - 1.0) / 3.0).toFloat().coerceIn(0.15f, 0.98f)
            } else 0.15f

            return OfflineAudioBeatProfile(
                bpm = detectedBpm,
                firstBeatMs = firstBeatAbsMs,
                beatIntervalMs = beatIntervalMs,
                confidence = confidence
            )
        }

        fun quantizeTimestampToBeat(
            rawMs: Long,
            beatIntervalMs: Long,
            firstBeatMs: Long = 0L,
            subdivision: Int = 2,
            pullStrength: Float = 0.8f
        ): Long {
            if (beatIntervalMs <= 0L) return rawMs.coerceAtLeast(0L)
            val stepMs = (beatIntervalMs / subdivision.coerceIn(1, 8)).coerceAtLeast(90L)
            val anchor = firstBeatMs % stepMs
            val shifted = (rawMs - anchor).coerceAtLeast(0L)
            val gridIndex = ((shifted + stepMs / 2L) / stepMs)
            val snapped = anchor + gridIndex * stepMs
            val blended = rawMs + ((snapped - rawMs) * pullStrength.coerceIn(0f, 1f)).roundToInt()
            return blended.coerceAtLeast(0L)
        }

        fun pickBestLrcLibCandidateFromJson(
            jsonText: String,
            targetTitle: String,
            targetArtist: String,
            targetDurationMs: Long,
            beatProfile: OfflineAudioBeatProfile? = null
        ): Pair<String, Boolean>? {
            val arr = runCatching { Json.parseToJsonElement(jsonText).jsonArray }.getOrNull() ?: return null
            if (arr.isEmpty()) return null
            val normTitle = targetTitle.lowercase(Locale.US)
            val normArtist = targetArtist.lowercase(Locale.US)
            var bestSynced: Pair<Int, String>? = null
            var bestPlain: Pair<Int, String>? = null

            for (elem in arr) {
                val obj = runCatching { elem.jsonObject }.getOrNull() ?: continue
                val synced = obj["syncedLyrics"]?.jsonPrimitive?.contentOrNull.orEmpty()
                val plain = obj["plainLyrics"]?.jsonPrimitive?.contentOrNull.orEmpty()
                if (synced.isBlank() && plain.isBlank()) continue

                val candTitle = obj["trackName"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase(Locale.US)
                val candArtist = obj["artistName"]?.jsonPrimitive?.contentOrNull.orEmpty().lowercase(Locale.US)
                val candDurationSec = obj["duration"]?.jsonPrimitive?.doubleOrNull ?: -1.0

                var score = 0
                if (normTitle.isNotBlank() && candTitle.isNotBlank()) {
                    score += when {
                        candTitle == normTitle -> 60
                        candTitle.contains(normTitle) || normTitle.contains(candTitle) -> 35
                        else -> 0
                    }
                }
                if (normArtist.isNotBlank() && candArtist.isNotBlank()) {
                    score += when {
                        candArtist == normArtist -> 45
                        candArtist.contains(normArtist) || normArtist.contains(candArtist) -> 28
                        else -> -10
                    }
                }
                if (targetDurationMs >= 15_000L && candDurationSec > 5.0) {
                    val diffMs = abs((candDurationSec * 1000.0).toLong() - targetDurationMs)
                    score += when {
                        diffMs <= 3_000L -> 30
                        diffMs <= 8_000L -> 16
                        diffMs <= 18_000L -> 4
                        else -> -25
                    }
                }
                if (synced.isNotBlank() && (bestSynced == null || score > bestSynced.first)) {
                    bestSynced = score to synced
                } else if (plain.isNotBlank() && (bestPlain == null || score > bestPlain.first)) {
                    bestPlain = score to plain
                }
            }
            bestSynced?.let { return it.second to true }
            bestPlain?.let { return convertPlainTextToTimedLrcStatic(it.second, targetDurationMs, beatProfile) to false }
            return null
        }

        private fun estimateLineSyllablesStatic(text: String): Int {
            var count = 0
            var inVowelCluster = false
            for (ch in text) {
                val code = ch.code
                val isNonLatinSyllable =
                    code in 0xAC00..0xD7A3 ||
                        code in 0x3041..0x30FF ||
                        code in 0x4E00..0x9FFF
                if (isNonLatinSyllable) {
                    count++
                    inVowelCluster = false
                } else {
                    val lower = ch.lowercaseChar()
                    val isVowel = lower == 'a' || lower == 'e' || lower == 'i' || lower == 'o' || lower == 'u' || lower == 'y'
                    if (isVowel && !inVowelCluster) {
                        count++
                        inVowelCluster = true
                    } else if (!isVowel) {
                        inVowelCluster = false
                    }
                }
            }
            return count.coerceAtLeast(1)
        }

        fun convertPlainTextToTimedLrcStatic(
            plainText: String,
            trackDurationMs: Long,
            beatProfile: OfflineAudioBeatProfile? = null
        ): String {
            data class StanzaLine(val text: String, val afterBlankLine: Boolean)
            val stanzaLines = mutableListOf<StanzaLine>()
            var sawBlank = false
            plainText.replace("\r\n", "\n").replace('\r', '\n').lineSequence().forEach { raw ->
                val trimmed = raw.trim()
                if (trimmed.isBlank()) {
                    if (stanzaLines.isNotEmpty()) sawBlank = true
                } else {
                    stanzaLines.add(StanzaLine(trimmed, sawBlank))
                    sawBlank = false
                }
            }
            if (stanzaLines.isEmpty()) return ""

            val beatMs = beatProfile?.beatIntervalMs ?: 575L
            val firstBeatMs = beatProfile?.firstBeatMs ?: 0L
            val safeDurationMs = trackDurationMs.takeIf { it >= 12_000L }
                ?: (stanzaLines.size * max(2600L, beatMs * 5L)).coerceAtLeast(24_000L)
            val rawIntroMs = (safeDurationMs * 0.06f).toLong().coerceIn(500L, 12_000L)
            val introMs = if (beatProfile != null) {
                quantizeTimestampToBeat(rawIntroMs, beatMs, firstBeatMs, subdivision = 1, pullStrength = 0.85f)
                    .coerceIn(300L, (safeDurationMs * 0.14f).toLong())
            } else {
                rawIntroMs
            }
            val outroMs = (safeDurationMs * 0.07f).toLong().coerceIn(800L, 14_000L)
            val usableSpanMs = (safeDurationMs - introMs - outroMs).coerceAtLeast(stanzaLines.size * 1200L)

            val lineWeights = stanzaLines.mapIndexed { idx, sl ->
                val syllables = estimateLineSyllablesStatic(sl.text).coerceAtLeast(3).toFloat()
                val breathBonus = when {
                    sl.text.endsWith('.') || sl.text.endsWith('!') || sl.text.endsWith('?') -> 1.8f
                    sl.text.endsWith(',') || sl.text.endsWith(';') -> 0.9f
                    else -> 0f
                }
                val stanzaGap = if (idx > 0 && sl.afterBlankLine) 7.5f else 0f
                syllables + breathBonus + stanzaGap
            }
            val totalWeight = lineWeights.sum().coerceAtLeast(1f)

            var cursorMs = introMs.toFloat()
            var lastTimestampMs = -1L
            return stanzaLines.mapIndexed { idx, sl ->
                if (idx > 0) {
                    val gapShare = if (sl.afterBlankLine) 7.5f else 0f
                    val prevLineWeight = lineWeights[idx - 1]
                    cursorMs += ((prevLineWeight - gapShare) / totalWeight) * usableSpanMs
                    if (gapShare > 0f) {
                        cursorMs += (gapShare / totalWeight) * usableSpanMs
                    }
                }
                val rawTs = cursorMs.roundToInt().toLong().coerceAtMost(safeDurationMs - 900L)
                val quantized = if (beatProfile != null) {
                    quantizeTimestampToBeat(
                        rawMs = rawTs,
                        beatIntervalMs = beatMs,
                        firstBeatMs = firstBeatMs,
                        subdivision = 2,
                        pullStrength = 0.82f
                    )
                } else {
                    rawTs
                }
                val ts = quantized
                    .coerceAtLeast(if (lastTimestampMs < 0L) 0L else lastTimestampMs + 650L)
                    .coerceAtMost(safeDurationMs - 500L)
                lastTimestampMs = ts
                "${formatLrcTimestamp(ts)}${sl.text}"
            }.joinToString("\n")
        }

        fun buildRhythmWordsStatic(
            body: String,
            startMs: Long,
            lineWindowMs: Long,
            beatIntervalMs: Long = 0L,
            firstBeatMs: Long = 0L
        ): List<LyricWord> {
            val tokens = body.split(Regex("\\s+")).filter { it.isNotBlank() }
            if (tokens.isEmpty()) return emptyList()

            val safeWindowMs = lineWindowMs.coerceAtLeast(tokens.size * 60L)
            val minWordMs = (safeWindowMs / (tokens.size * 2L)).coerceIn(55L, 120L)
            val activeSpanMs = (safeWindowMs * 0.94f).toLong().coerceIn(tokens.size * minWordMs, safeWindowMs)
            val endBoundMs = startMs + activeSpanMs

            val weights = tokens.mapIndexed { idx, token ->
                val clean = token.lowercase(Locale.US).trim(',', '.', '!', '?', ';', ':', '—', '-', '"', '\'')
                val syllables = estimateLineSyllablesStatic(clean).coerceAtLeast(1).toFloat()
                val pickupFactor = if (clean in UNSTRESSED_PICKUP_WORDS) 0.68f else 1f
                val pauseBonus = when {
                    token.endsWith('.') || token.endsWith('!') || token.endsWith('?') || token.endsWith('…') -> 1.0f
                    token.endsWith(',') || token.endsWith(';') || token.endsWith(':') || token.endsWith('—') -> 0.55f
                    idx == tokens.lastIndex -> 0.25f
                    else -> 0f
                }
                (syllables * pickupFactor) + pauseBonus
            }
            val totalWeight = weights.sum().coerceAtLeast(1f)

            val rawStarts = LongArray(tokens.size)
            var cursor = startMs.toFloat()
            for (i in tokens.indices) {
                rawStarts[i] = cursor.roundToInt().toLong()
                cursor += (weights[i] / totalWeight) * activeSpanMs.toFloat()
            }

            val wordStarts = LongArray(tokens.size)
            for (idx in tokens.indices) {
                val remainingWords = (tokens.size - idx - 1).coerceAtLeast(0)
                val maxStartForIdx = (endBoundMs - remainingWords * minWordMs - minWordMs).coerceAtLeast(startMs)
                if (idx == 0) {
                    wordStarts[idx] = startMs
                } else {
                    val prevStart = wordStarts[idx - 1]
                    val candidate = if (beatIntervalMs in 250L..1200L) {
                        quantizeTimestampToBeat(
                            rawMs = rawStarts[idx],
                            beatIntervalMs = beatIntervalMs,
                            firstBeatMs = firstBeatMs,
                            subdivision = 4,
                            pullStrength = 0.52f
                        )
                    } else {
                        rawStarts[idx]
                    }
                    wordStarts[idx] = candidate.coerceIn(prevStart + minWordMs, maxStartForIdx.coerceAtLeast(prevStart + minWordMs))
                }
            }

            return tokens.mapIndexed { idx, token ->
                val wStart = wordStarts[idx]
                val wEnd = if (idx == tokens.lastIndex) {
                    endBoundMs.coerceAtLeast(wStart + minWordMs)
                } else {
                    wordStarts[idx + 1].coerceAtLeast(wStart + minWordMs)
                }
                val displayToken = if (idx < tokens.lastIndex) "$token " else token
                LyricWord(text = displayToken, startMs = wStart, endMs = wEnd)
            }
        }

        fun parseLrcStatic(
            raw: String,
            autoRomanize: Boolean,
            trackDurationMs: Long = 0L,
            beatProfile: OfflineAudioBeatProfile? = null
        ): List<LyricLine> {
            val cleanedRaw = normalizeRawLyricsText(raw)
            val lineRegex = Regex("^((?:\\[\\s*\\d{1,3}:\\d{2}(?:[.:]\\d{1,6})?\\s*]\\s*)+)(.*)$")
            val tagRegex = Regex("\\[\\s*(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,6}))?\\s*]")
            val wordRegex = Regex("<(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,6}))?>([^<]+)")

            fun parseMsFrac(fracStr: String): Long = when {
                fracStr.isEmpty() -> 0L
                fracStr.length == 1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
                fracStr.length == 2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
                else -> fracStr.take(3).toLongOrNull() ?: 0L
            }

            data class RawEntry(val startMs: Long, val body: String)
            val rawEntries = mutableListOf<RawEntry>()

            cleanedRaw.lineSequence().forEach { rawLine ->
                val trimmed = rawLine.trim().removePrefix("\uFEFF")
                val match = lineRegex.find(trimmed) ?: return@forEach
                val tagsBlock = match.groupValues[1]
                val body = match.groupValues[2].trim()
                if (body.isBlank()) return@forEach

                tagRegex.findAll(tagsBlock).forEach { tagMatch ->
                    val min = tagMatch.groupValues[1].toLongOrNull() ?: 0L
                    val sec = tagMatch.groupValues[2].toLongOrNull() ?: 0L
                    val msPart = parseMsFrac(tagMatch.groupValues[3])
                    val startMs = min * 60_000L + sec * 1000L + msPart
                    rawEntries.add(RawEntry(startMs, body))
                }
            }

            val sortedEntries = rawEntries.sortedBy { it.startMs }
            val parsed = ArrayList<LyricLine>(sortedEntries.size)

            sortedEntries.forEachIndexed { idx, entry ->
                val startMs = entry.startMs
                val body = entry.body
                val nextLineMs = sortedEntries.getOrNull(idx + 1)?.startMs
                val remainingToEnd = if (trackDurationMs > startMs + 600L) trackDurationMs - startMs else null
                val lineWindowMs = when {
                    nextLineMs != null && nextLineMs > startMs -> (nextLineMs - startMs - 40L).coerceIn(220L, 6800L)
                    remainingToEnd != null -> remainingToEnd.coerceIn(1000L, 5200L)
                    else -> (1000L + estimateLineSyllablesStatic(body.replace(Regex("<[^>]+>"), "")) * 230L).coerceIn(1500L, 4400L)
                }
                val lineEndCapMs = if (nextLineMs != null && nextLineMs > startMs) nextLineMs else (startMs + lineWindowMs)

                val wordMatches = wordRegex.findAll(body).toList()
                val cleanText: String
                val words: List<LyricWord>

                if (wordMatches.isNotEmpty()) {
                    cleanText = wordMatches.joinToString("") { it.groupValues[4] }.trim()
                    words = wordMatches.mapIndexed { wIdx, wm ->
                        val wMin = wm.groupValues[1].toLongOrNull() ?: 0L
                        val wSec = wm.groupValues[2].toLongOrNull() ?: 0L
                        val wMs = parseMsFrac(wm.groupValues[3])
                        val wStart = wMin * 60_000L + wSec * 1000L + wMs
                        val nextStart = if (wIdx + 1 < wordMatches.size) {
                            val nm = wordMatches[wIdx + 1]
                            val nMin = nm.groupValues[1].toLongOrNull() ?: 0L
                            val nSec = nm.groupValues[2].toLongOrNull() ?: 0L
                            val nMs = parseMsFrac(nm.groupValues[3])
                            nMin * 60_000L + nSec * 1000L + nMs
                        } else {
                            minOf(wStart + 760L, lineEndCapMs)
                        }
                        val safeEnd = nextStart.coerceAtMost(lineEndCapMs).coerceAtLeast(wStart + 60L)
                        LyricWord(wm.groupValues[4], wStart, safeEnd)
                    }
                } else {
                    cleanText = body
                    words = buildRhythmWordsStatic(
                        body = body,
                        startMs = startMs,
                        lineWindowMs = lineWindowMs,
                        beatIntervalMs = beatProfile?.beatIntervalMs ?: 0L,
                        firstBeatMs = beatProfile?.firstBeatMs ?: 0L
                    )
                }

                parsed.add(
                    LyricLine(
                        timestampMs = startMs,
                        text = cleanText,
                        romanizedText = if (autoRomanize) null else null,
                        words = words
                    )
                )
            }
            return parsed
        }
    }
}
