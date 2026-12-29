package com.example.data.model

import java.util.Locale

data class VideoQualityOption(
    val id: String,
    val heightPx: Int,
    val label: String,
    val container: String,
    val ext: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val streamUrl: String,
    val companionAudioUrl: String? = null,
    val isAdaptive: Boolean = false,
    val isHls: Boolean = false,
    val clientUsed: String = "",
    val codec: AudioCodec = AudioCodec.M4A,
    val expiresAtMs: Long = 0L
) {
    val shortPillLabel: String
        get() = when {
            isHls && heightPx <= 0 -> "AUTO"
            heightPx >= 2160 -> "4K"
            heightPx >= 1440 -> "2K"
            heightPx > 0 -> "${heightPx}P"
            label.isNotBlank() -> label.uppercase(Locale.US).removeSuffix(" HD").trim().ifBlank { "VIDEO" }
            else -> "VIDEO"
        }

    companion object {
        const val AUTO_OPTION_ID = "auto"

        fun autoOption(): VideoQualityOption = VideoQualityOption(
            id = AUTO_OPTION_ID,
            heightPx = 0,
            label = "Auto",
            container = "AUTO",
            ext = "",
            mimeType = "",
            bitrateKbps = 0,
            streamUrl = "",
            isAdaptive = true,
            isHls = true
        )

        fun fromDownloadFormat(
            option: DownloadFormatOption,
            expiresAtMs: Long
        ): VideoQualityOption {
            val isHls = option.streamUrl.contains(".m3u8", ignoreCase = true) ||
                option.codec == AudioCodec.HLS ||
                option.mimeType.contains("mpegurl", ignoreCase = true)
            val resolvedLabel = if (isHls && option.heightPx <= 0) {
                "AUTO"
            } else {
                DownloadFormatOption.videoQualityLabel(option.heightPx, option.label)
            }
            return VideoQualityOption(
                id = option.id,
                heightPx = option.heightPx,
                label = resolvedLabel,
                container = option.container.ifBlank { if (isHls) "HLS" else "MP4" },
                ext = option.ext.ifBlank { if (isHls) "m3u8" else "mp4" },
                mimeType = option.mimeType.ifBlank { if (isHls) "application/x-mpegURL" else "video/mp4" },
                bitrateKbps = option.bitrateKbps,
                streamUrl = option.streamUrl,
                companionAudioUrl = option.companionAudioUrl.takeIf { it.isNotBlank() },
                isAdaptive = option.isAdaptiveVideo,
                isHls = isHls,
                clientUsed = option.clientUsed,
                codec = option.codec,
                expiresAtMs = expiresAtMs
            )
        }

        private fun candidateQualityRank(opt: VideoQualityOption): Int {
            val progressiveBonus = if (!opt.isAdaptive && !opt.isHls) 10_000_000 else 0
            val containerBonus = when {
                opt.container.equals("MP4", ignoreCase = true) -> 5_000_000
                opt.container.equals("WEBM", ignoreCase = true) -> 2_000_000
                opt.isHls -> 500_000
                else -> 1_000_000
            }
            val bitrateBonus = opt.bitrateKbps.coerceIn(0, 100_000)
            return progressiveBonus + containerBonus - bitrateBonus
        }

        fun sortLowestFirst(options: List<VideoQualityOption>): List<VideoQualityOption> {
            return options.sortedWith(
                compareBy<VideoQualityOption> { opt ->
                    if (opt.heightPx > 0) opt.heightPx else Int.MAX_VALUE
                }.thenBy { opt ->
                    if (!opt.isAdaptive && !opt.isHls) 0 else if (opt.isAdaptive) 1 else 2
                }.thenBy { opt ->
                    when {
                        opt.container.equals("MP4", ignoreCase = true) -> 0
                        opt.container.equals("WEBM", ignoreCase = true) -> 1
                        else -> 2
                    }
                }.thenBy { opt -> opt.bitrateKbps }
            )
        }

        /**
         * Keeps every distinct resolution tier (144p, 240p, 360p, 480p, 720p, 1080p, 1440p/2K, 2160p/4K),
         * picking the most reliable playback candidate per tier, sorted lowest resolution first.
         */
        fun dedupeByResolutionLowestFirst(options: List<VideoQualityOption>): List<VideoQualityOption> {
            if (options.isEmpty()) return emptyList()
            val deduped = options
                .filter { it.streamUrl.isNotBlank() }
                .groupBy { opt ->
                    when {
                        opt.heightPx > 0 -> "h_${opt.heightPx}"
                        opt.isHls -> "hls_auto"
                        else -> "lbl_${opt.label}"
                    }
                }
                .values
                .map { group -> group.maxByOrNull { candidateQualityRank(it) }!! }
            return sortLowestFirst(deduped)
        }

        fun pickDefaultLowestQuality(options: List<VideoQualityOption>): VideoQualityOption? {
            return dedupeByResolutionLowestFirst(options).firstOrNull()
        }

        fun findClosestOrLowest(
            options: List<VideoQualityOption>,
            targetHeightPx: Int
        ): VideoQualityOption? {
            val sorted = dedupeByResolutionLowestFirst(options)
            if (sorted.isEmpty()) return null
            if (targetHeightPx <= 0) return sorted.first()
            sorted.firstOrNull { it.heightPx == targetHeightPx }?.let { return it }
            // Prefer closest lower resolution, then closest higher resolution
            val lower = sorted.lastOrNull { it.heightPx in 1 until targetHeightPx }
            return lower ?: sorted.minByOrNull { opt ->
                if (opt.heightPx > 0) kotlin.math.abs(opt.heightPx - targetHeightPx) else Int.MAX_VALUE
            } ?: sorted.first()
        }
    }
}
