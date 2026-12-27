package com.example.data.model

import java.util.Locale

data class DownloadFormatOption(
    val id: String,
    val isVideo: Boolean,
    val label: String,
    val container: String,
    val bitrateKbps: Int,
    val heightPx: Int = 0,
    val mimeType: String,
    val ext: String,
    val estimatedSizeBytes: Long = -1L,
    val streamUrl: String = "",
    val codec: AudioCodec = AudioCodec.M4A,
    val clientUsed: String = "",
    val companionAudioUrl: String = "",
    val companionAudioMimeType: String = "",
    val companionAudioBitrateKbps: Int = 0,
    val isAdaptiveVideo: Boolean = false,
    val widthPx: Int = 0,
    val codecLabel: String = "",
    val videoOnlyBytes: Long = -1L,
    val companionAudioBytes: Long = -1L
) {
    val isWebmFormat: Boolean
        get() = ext.equals("webm", ignoreCase = true) ||
            ext.equals("weba", ignoreCase = true) ||
            container.equals("webm", ignoreCase = true) ||
            mimeType.contains("webm", ignoreCase = true) ||
            codec == AudioCodec.WEBM

    val formattedSize: String
        get() = formatDownloadSize(estimatedSizeBytes)

    val formattedResolution: String
        get() = if (isVideo && widthPx > 0 && heightPx > 0) "${widthPx}×${heightPx}" else ""

    val formattedSubtitle: String
        get() = buildList {
            if (formattedResolution.isNotBlank()) add(formattedResolution)
            if (codecLabel.isNotBlank()) add(codecLabel)
            add(formattedSize)
        }.joinToString(" • ")

    companion object {
        fun formatDownloadSize(bytes: Long): String {
            if (bytes <= 0L) return "Unknown size"
            val mb = bytes / (1024.0 * 1024.0)
            return if (mb >= 1024.0) {
                String.format(Locale.US, "%.2fGB", mb / 1024.0)
            } else {
                String.format(Locale.US, "%.2fMB", mb)
            }
        }

        fun formatDurationBadge(durationMs: Long): String {
            if (durationMs <= 0L) return "00:00"
            val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            return if (hours > 0L) {
                String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
            } else {
                String.format(Locale.US, "%02d:%02d", minutes, seconds)
            }
        }

        fun formatStorageGb(bytes: Long): String {
            if (bytes <= 0L) return "0.0GB"
            val gb = bytes / (1024.0 * 1024.0 * 1024.0)
            return String.format(Locale.US, "%.1fGB", gb)
        }

        fun sanitizeBaseFileName(raw: String, fallback: String = "track"): String {
            val cleaned = raw
                .replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "_")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trimStart('.')
                .trimEnd('.', ' ')
            if (cleaned.isBlank() || cleaned == "." || cleaned == "..") return fallback
            return cleaned.take(120)
        }

        fun videoQualityLabel(heightPx: Int, fallbackLabel: String = ""): String {
            return when {
                heightPx >= 2160 -> "4K HD"
                heightPx >= 1440 -> "2K HD"
                heightPx >= 1080 -> "1080P HD"
                heightPx >= 720 -> "720P HD"
                heightPx >= 480 -> "480P"
                heightPx >= 360 -> "360P"
                heightPx >= 240 -> "240P"
                heightPx >= 144 -> "144P"
                heightPx > 0 -> "${heightPx}P"
                fallbackLabel.isNotBlank() -> fallbackLabel.uppercase(Locale.US)
                else -> "VIDEO"
            }
        }

        fun defaultAudioOptionForTrack(track: Track): DownloadFormatOption {
            val ext = when (track.codec) {
                AudioCodec.FLAC -> "flac"
                AudioCodec.MP3 -> "mp3"
                AudioCodec.OPUS -> "opus"
                AudioCodec.WAV -> "wav"
                AudioCodec.AIFF -> "aiff"
                AudioCodec.WEBM -> "webm"
                else -> "m4a"
            }
            val mime = when (track.codec) {
                AudioCodec.FLAC -> "audio/flac"
                AudioCodec.MP3 -> "audio/mpeg"
                AudioCodec.OPUS -> "audio/ogg"
                AudioCodec.WAV -> "audio/wav"
                AudioCodec.AIFF -> "audio/aiff"
                AudioCodec.WEBM -> "audio/webm"
                else -> "audio/mp4"
            }
            val bitrate = track.bitrateKbps.takeIf { it > 0 } ?: 128
            val estBytes = if (track.durationMs > 0L && bitrate > 0) {
                (bitrate.toLong() * 1000L * track.durationMs) / 8000L
            } else {
                -1L
            }
            val label = if (track.codec.isLossless) {
                track.codec.label.uppercase(Locale.US)
            } else {
                "${bitrate}K"
            }
            return DownloadFormatOption(
                id = "audio_default_${ext}_${bitrate}",
                isVideo = false,
                label = label,
                container = ext.uppercase(Locale.US),
                bitrateKbps = bitrate,
                mimeType = mime,
                ext = ext,
                estimatedSizeBytes = estBytes,
                streamUrl = track.uri,
                codec = track.codec,
                clientUsed = "Default",
                codecLabel = when (track.codec) {
                    AudioCodec.M4A -> "AAC"
                    AudioCodec.OPUS -> "Opus"
                    AudioCodec.FLAC -> "FLAC"
                    AudioCodec.MP3 -> "MP3"
                    AudioCodec.WAV -> "WAV"
                    AudioCodec.AIFF -> "AIFF"
                    AudioCodec.ALAC -> "ALAC"
                    AudioCodec.WEBM -> "WebM"
                    else -> ""
                }
            )
        }
    }
}

@kotlinx.serialization.Serializable
data class DownloadRequestOptions(
    val customFileName: String? = null,
    val isVideo: Boolean = false,
    val extensionOverride: String? = null,
    val mimeTypeOverride: String? = null,
    val estimatedSizeBytes: Long = -1L,
    val companionAudioUrl: String? = null,
    val companionAudioMimeType: String? = null,
    val companionAudioBitrateKbps: Int = 0,
    val isAdaptiveVideo: Boolean = false,
    val targetHeightPx: Int = 0,
    val preferredContainer: String? = null,
    val preferredBitrateKbps: Int = 0,
    val clientUsed: String? = null
)

data class DownloadOptionsSheetState(
    val track: Track,
    val playlistName: String? = null,
    val customFileName: String,
    val isLoadingFormats: Boolean = false,
    val formats: List<DownloadFormatOption> = emptyList(),
    val selectedFormatId: String? = null,
    val errorMessage: String? = null
) {
    val audioFormats: List<DownloadFormatOption>
        get() = formats.filter { !it.isVideo && !it.isWebmFormat }

    val videoFormats: List<DownloadFormatOption>
        get() = formats.filter { it.isVideo && !it.isWebmFormat }

    val selectedFormat: DownloadFormatOption?
        get() = formats.firstOrNull { it.id == selectedFormatId && !it.isWebmFormat }
            ?: audioFormats.firstOrNull()
            ?: videoFormats.firstOrNull()
}
