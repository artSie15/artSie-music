package com.example.data.remote

import com.example.data.model.ArtistRef
import com.example.data.model.HomeShelfItem
import com.example.data.model.ShelfItemType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class ClientStreamHeaders(
    val userAgent: String,
    val originUrl: String?,
    val preferQueryRange: Boolean = false
)

/**
 * Tracks the exact client profile headers (`User-Agent` and `Origin`/`Referer`) that produced
 * a resolved stream URL so ExoPlayer playback and range probes always match the originating client,
 * even when YouTube omits the `c=` parameter from the signed playback URL.
 */
object StreamRequestHeadersRegistry {
    private const val MAX_ENTRIES = 600
    private val byUrl = ConcurrentHashMap<String, ClientStreamHeaders>()

    fun register(
        url: String?,
        userAgent: String,
        originUrl: String?,
        preferQueryRange: Boolean = false
    ) {
        if (url.isNullOrBlank() || !url.startsWith("http")) return
        if (byUrl.size > MAX_ENTRIES) {
            val iter = byUrl.keys.iterator()
            var removed = 0
            while (iter.hasNext() && removed < MAX_ENTRIES / 3) {
                iter.next()
                iter.remove()
                removed++
            }
        }
        byUrl[url] = ClientStreamHeaders(
            userAgent = userAgent,
            originUrl = originUrl?.takeIf { it.isNotBlank() },
            preferQueryRange = preferQueryRange
        )
    }

    fun lookup(url: String?): ClientStreamHeaders? {
        if (url.isNullOrBlank()) return null
        return byUrl[url]
    }

    fun clear() {
        byUrl.clear()
    }
}

/**
 * Tracks temporary cooldowns for failing public fallback instances (Piped / Invidious)
 * so chronically dead or rate-limited hosts stop burning timeout budget on every song.
 */
class FallbackInstanceHealthTracker(
    private val failureCooldownMs: Long = 5 * 60_000L
) {
    private val cooldownUntilMs = ConcurrentHashMap<String, Long>()

    fun filterHealthy(instances: List<String>, nowMs: Long = System.currentTimeMillis()): List<String> {
        val (healthy, cooled) = instances.partition { (cooldownUntilMs[it] ?: 0L) <= nowMs }
        return if (healthy.isNotEmpty()) healthy else cooled.sortedBy { cooldownUntilMs[it] ?: Long.MAX_VALUE }
    }

    fun markSuccess(base: String) {
        cooldownUntilMs.remove(base)
    }

    fun markFailure(base: String, nowMs: Long = System.currentTimeMillis()) {
        cooldownUntilMs[base] = nowMs + failureCooldownMs
    }

    fun isInCooldown(base: String, nowMs: Long = System.currentTimeMillis()): Boolean {
        return (cooldownUntilMs[base] ?: 0L) > nowMs
    }

    fun clear() {
        cooldownUntilMs.clear()
    }
}

/**
 * Codec ranking and YouTube video search / alternate music-video matching helpers.
 */
object YouTubeVideoSearchHelper {
    private val NON_ALNUM_REGEX = Regex("""[^\p{L}\p{N}\s]+""")
    private val MULTISPACE_REGEX = Regex("""\s+""")
    private val DURATION_REGEX = Regex("""^\d{1,2}(?::\d{2}){1,2}$""")

    private val NEGATIVE_VARIANT_KEYWORDS = listOf(
        "cover",
        "karaoke",
        "instrumental",
        "reaction",
        "tutorial",
        "piano",
        "guitar",
        "acoustic",
        "8d",
        "slowed",
        "reverb",
        "nightcore",
        "sped up",
        "remix",
        "mashup",
        "parody",
        "chipmunk",
        "bass boosted",
        "teaser",
        "trailer",
        "shorts",
        "live",
        "concert",
        "fancam",
        "lyric",
        "lyrics",
        "loop",
        "1 hour",
        "10 hours"
    )

    private val POSITIVE_MV_KEYWORDS = listOf(
        "official music video",
        "official video",
        "official mv",
        "music video",
        "m/v",
        "mv"
    )

    private val STOP_WORDS = setOf(
        "the", "a", "an", "and", "or", "of", "in", "on", "to", "for", "with", "by", "from",
        "official", "video", "audio", "music", "mv", "hd", "4k", "remastered", "feat", "ft"
    )

    fun isAv1Codec(mimeType: String, codecsParam: String = ""): Boolean {
        val combined = "$mimeType $codecsParam".lowercase(Locale.US)
        return combined.contains("av01") ||
            combined.contains("video/av1") ||
            combined.contains("codecs=\"av1") ||
            combined.contains("codecs=av1")
    }

    fun isLikelySquareArtTrackVideo(widthPx: Int, heightPx: Int): Boolean {
        if (widthPx <= 0 || heightPx <= 0) return false
        val ratio = widthPx.toFloat() / heightPx.toFloat()
        return ratio in 0.90f..1.12f
    }

    /**
     * Ranks video codec compatibility for Android ExoPlayer hardware decoders:
     * 0: H.264/AVC in MP4 (universal hardware decode)
     * 1: MP4 (unspecified non-AV1)
     * 2: VP9 in WebM
     * 3: WebM (unspecified non-AV1)
     * 4: Other non-AV1 video
     * 5: AV1 (av01/av1) — strictly last fallback due to missing decoders on many devices/emulators
     */
    fun videoCodecCompatibilityRank(mimeType: String, codecsParam: String = ""): Int {
        val lower = mimeType.lowercase(Locale.US)
        val combined = "$lower ${codecsParam.lowercase(Locale.US)}"
        if (isAv1Codec(mimeType, codecsParam)) return 5
        return when {
            lower.startsWith("video/mp4") && (combined.contains("avc1") || combined.contains("h264")) -> 0
            lower.startsWith("video/mp4") -> 1
            lower.startsWith("video/webm") && (combined.contains("vp9") || combined.contains("vp09")) -> 2
            lower.startsWith("video/webm") -> 3
            else -> 4
        }
    }

    fun buildAlternateVideoSearchQuery(title: String, artist: String): String {
        val cleanTitle = cleanCoreTitle(title)
        val cleanArtist = artist.substringBefore(",").substringBefore("&").substringBefore(" feat").trim()
        return listOf(cleanTitle, cleanArtist, "official music video")
            .filter { it.isNotBlank() }
            .joinToString(" ")
    }

    fun cleanCoreTitle(raw: String): String {
        return raw
            .replace(Regex("""\s*[\(\[]\s*(?:official|audio|video|music video|lyric[s]?|hd|4k|hq|remaster(?:ed)?|explicit|clean|visualizer|mv|m/v)[^\)\]]*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .trim()
            .ifBlank { raw.trim() }
    }

    fun normalizeTokens(text: String): Set<String> {
        val normalized = text.lowercase(Locale.US)
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTISPACE_REGEX, " ")
            .trim()
        if (normalized.isEmpty()) return emptySet()
        return normalized.split(' ')
            .filter { it.length >= 2 && it !in STOP_WORDS }
            .toSet()
    }

    fun rankAlternateVideoCandidates(
        targetTitle: String,
        targetArtist: String,
        targetDurationMs: Long,
        originalVideoId: String?,
        candidates: List<HomeShelfItem>,
        maxResults: Int = 4
    ): List<HomeShelfItem> {
        if (candidates.isEmpty() || targetTitle.isBlank()) return emptyList()
        val coreTitle = cleanCoreTitle(targetTitle)
        val titleTokens = normalizeTokens(coreTitle).ifEmpty { normalizeTokens(targetTitle) }
        val artistTokens = normalizeTokens(targetArtist)
        val targetLower = "$targetTitle $targetArtist".lowercase(Locale.US)

        data class Scored(val item: HomeShelfItem, val score: Int)
        val scored = mutableListOf<Scored>()
        val seenIds = HashSet<String>()

        for (candidate in candidates) {
            val vid = candidate.videoId?.trim().orEmpty()
            if (vid.isBlank() || vid == originalVideoId || !seenIds.add(vid)) continue

            val candTitle = candidate.title
            val candArtist = candidate.primaryArtistName
            val candCombined = "$candTitle $candArtist ${candidate.subtitle}".lowercase(Locale.US)
            val candTitleLower = candTitle.lowercase(Locale.US)

            // Reject extreme duration outliers when target duration is known
            if (targetDurationMs > 30_000L && candidate.durationMs > 0L) {
                if (candidate.durationMs < 40_000L || candidate.durationMs > maxOf(targetDurationMs * 3L, 15 * 60_000L)) {
                    continue
                }
            }

            val candTitleTokens = normalizeTokens(cleanCoreTitle(candTitle)).ifEmpty { normalizeTokens(candTitle) }
            val candAllTokens = candTitleTokens + normalizeTokens(candArtist) + normalizeTokens(candidate.subtitle)

            val titleOverlap = if (titleTokens.isEmpty()) 0 else titleTokens.count { it in candAllTokens }
            val titleRatio = if (titleTokens.isEmpty()) 0f else titleOverlap.toFloat() / titleTokens.size.toFloat()
            val artistOverlap = if (artistTokens.isEmpty()) 0 else artistTokens.count { it in candAllTokens }
            val artistRatio = if (artistTokens.isEmpty()) 0f else artistOverlap.toFloat() / artistTokens.size.toFloat()

            // Must match a substantial portion of the song title
            val titlePasses = (titleTokens.isNotEmpty() && (titleRatio >= 0.6f || (titleTokens.size == 1 && titleOverlap == 1))) ||
                candTitleLower.contains(coreTitle.lowercase(Locale.US))
            if (!titlePasses) continue

            // When artist is known, require at least partial artist match unless title is multi-word exact match
            val artistPasses = artistTokens.isEmpty() ||
                artistRatio >= 0.4f ||
                (titleRatio >= 0.99f && titleTokens.size >= 3)
            if (!artistPasses) continue

            var score = 0
            score += (titleRatio * 100f).toInt()
            score += (artistRatio * 70f).toInt()
            if (candTitleLower.contains(coreTitle.lowercase(Locale.US))) {
                score += 35
            }

            // Boost official music videos
            val hasPositiveMv = POSITIVE_MV_KEYWORDS.any { kw -> candTitleLower.contains(kw) || candCombined.contains("official") }
            if (candTitleLower.contains("official music video")) score += 45
            else if (candTitleLower.contains("official video") || candTitleLower.contains("official mv")) score += 35
            else if (candTitleLower.contains("music video") || candTitleLower.contains("m/v")) score += 20
            else if (hasPositiveMv) score += 12

            // Hard-reject or penalize unwanted variants unless the target track itself requested them
            var hardRejected = false
            for (kw in NEGATIVE_VARIANT_KEYWORDS) {
                val targetHas = targetLower.contains(kw)
                val candHas = candTitleLower.contains(kw) ||
                    (kw == "shorts" && candCombined.contains("#shorts"))
                if (candHas && !targetHas) {
                    when (kw) {
                        "cover", "karaoke", "reaction", "tutorial", "parody", "chipmunk", "shorts", "teaser", "trailer", "1 hour", "10 hours" -> {
                            hardRejected = true
                            break
                        }
                        "lyric", "lyrics" -> score -= 15 // Lyrics videos are acceptable fallbacks if no MV plays!
                        else -> score -= 55
                    }
                }
            }
            if (hardRejected) continue

            // Duration proximity bonus / penalty
            if (targetDurationMs > 30_000L && candidate.durationMs > 0L) {
                val diffSec = kotlin.math.abs(candidate.durationMs - targetDurationMs) / 1000L
                score += when {
                    diffSec <= 10L -> 30
                    diffSec <= 35L -> 18
                    diffSec <= 75L -> 5
                    diffSec <= 120L -> -15
                    else -> -45
                }
            }

            if (score >= 45) {
                scored.add(Scored(candidate, score))
            }
        }

        return scored
            .sortedByDescending { it.score }
            .map { it.item }
            .take(maxResults)
    }

    /**
     * Parses YouTube main `/youtubei/v1/search` responses (`videoRenderer` entries) into [HomeShelfItem]s.
     */
    fun parseYouTubeSearchVideos(root: JsonObject, maxItems: Int = 20): List<HomeShelfItem> {
        val out = mutableListOf<HomeShelfItem>()
        val seenIds = HashSet<String>()

        fun collect(node: JsonElement?) {
            if (out.size >= maxItems || node == null) return
            when (node) {
                is JsonObject -> {
                    val vr = node["videoRenderer"] as? JsonObject
                    if (vr != null) {
                        parseVideoRenderer(vr)?.let { item ->
                            val vid = item.videoId
                            if (!vid.isNullOrBlank() && seenIds.add(vid)) {
                                out.add(item)
                            }
                        }
                        return
                    }
                    for ((_, value) in node) {
                        collect(value)
                        if (out.size >= maxItems) return
                    }
                }
                is JsonArray -> {
                    for (el in node) {
                        collect(el)
                        if (out.size >= maxItems) return
                    }
                }
                else -> Unit
            }
        }

        collect(root)
        return out
    }

    /**
     * Parses playlists (`playlistRenderer` and `lockupViewModel`) from YouTube main `/youtubei/v1/search`.
     */
    fun parseYouTubeSearchPlaylists(root: JsonObject, maxItems: Int = 12): List<HomeShelfItem> {
        val out = mutableListOf<HomeShelfItem>()
        val seenIds = HashSet<String>()

        fun addPlaylist(playlistId: String, title: String, subtitle: String, thumb: String?) {
            val cleanId = playlistId.trim()
            if (cleanId.isBlank() || title.isBlank() || out.size >= maxItems) return
            val browseId = if (cleanId.startsWith("VL")) cleanId else "VL$cleanId"
            if (!seenIds.add(browseId)) return
            out.add(
                HomeShelfItem(
                    id = "playlist_$browseId",
                    itemType = ShelfItemType.PLAYLIST,
                    title = title,
                    subtitle = subtitle.ifBlank { "Playlist" },
                    browseId = browseId,
                    thumbnailUrl = thumb
                )
            )
        }

        fun collect(node: JsonElement?) {
            if (out.size >= maxItems || node == null) return
            when (node) {
                is JsonObject -> {
                    val pr = node["playlistRenderer"] as? JsonObject
                    if (pr != null) {
                        val pid = pr["playlistId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val title = readTextField(pr["title"])
                        val owner = readTextField(pr["shortBylineText"])
                            .ifBlank { readTextField(pr["longBylineText"]) }
                        val videoCount = pr["videoCount"]?.jsonPrimitive?.contentOrNull
                            ?.takeIf { it.isNotBlank() }?.let { "$it tracks" }
                            ?: readTextField(pr["videoCountText"])
                        val subtitle = listOfNotNull(
                            owner.takeIf { it.isNotBlank() },
                            videoCount.takeIf { it.isNotBlank() }
                        ).joinToString(" • ")
                        val thumb = extractBestThumbnail(pr["thumbnails"]?.let { it as? JsonArray }?.firstOrNull() as? JsonObject)
                            ?: extractBestThumbnail(pr["thumbnail"] as? JsonObject)
                        addPlaylist(pid, title, subtitle, thumb)
                        return
                    }
                    val lockup = node["lockupViewModel"] as? JsonObject
                    if (lockup != null) {
                        val contentType = lockup["contentType"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        val contentId = lockup["contentId"]?.jsonPrimitive?.contentOrNull.orEmpty()
                        if (contentType.contains("PLAYLIST", ignoreCase = true) ||
                            contentId.startsWith("PL") ||
                            contentId.startsWith("RDCLAK") ||
                            contentId.startsWith("OLAK")
                        ) {
                            val meta = (lockup["metadata"] as? JsonObject)
                                ?.get("lockupMetadataViewModel") as? JsonObject
                            val title = ((meta?.get("title") as? JsonObject)
                                ?.get("content")?.jsonPrimitive?.contentOrNull).orEmpty()
                            val thumbSources = (lockup["contentImage"] as? JsonObject)
                                ?.get("collectionThumbnailViewModel")?.let { it as? JsonObject }
                                ?.get("primaryThumbnail")?.let { it as? JsonObject }
                                ?.get("thumbnailViewModel")?.let { it as? JsonObject }
                                ?.get("image")?.let { it as? JsonObject }
                                ?.get("sources") as? JsonArray
                            val thumb = thumbSources?.mapNotNull { it as? JsonObject }
                                ?.maxByOrNull { it["width"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0 }
                                ?.get("url")?.jsonPrimitive?.contentOrNull
                                ?.let { raw -> if (raw.startsWith("//")) "https:$raw" else raw }
                            val subtitleParts = mutableListOf<String>()
                            val rows = ((meta?.get("metadata") as? JsonObject)
                                ?.get("contentMetadataViewModel") as? JsonObject)
                                ?.get("metadataRows") as? JsonArray
                            rows?.forEach { row ->
                                val parts = (row as? JsonObject)?.get("metadataParts") as? JsonArray
                                parts?.forEach { part ->
                                    val txt = ((part as? JsonObject)?.get("text") as? JsonObject)
                                        ?.get("content")?.jsonPrimitive?.contentOrNull?.trim()
                                    if (!txt.isNullOrBlank() &&
                                        !txt.equals("View full playlist", ignoreCase = true) &&
                                        !txt.equals("Playlist", ignoreCase = true)
                                    ) {
                                        subtitleParts.add(txt)
                                    }
                                }
                            }
                            addPlaylist(contentId, title, subtitleParts.take(2).joinToString(" • "), thumb)
                        }
                        return
                    }
                    for ((_, value) in node) {
                        collect(value)
                        if (out.size >= maxItems) return
                    }
                }
                is JsonArray -> {
                    for (el in node) {
                        collect(el)
                        if (out.size >= maxItems) return
                    }
                }
                else -> Unit
            }
        }

        collect(root)
        return out
    }

    private fun parseVideoRenderer(vr: JsonObject): HomeShelfItem? {
        val videoId = vr["videoId"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }
            ?: return null
        val title = readTextField(vr["title"]).ifBlank { return null }
        val rawChannelName = readTextField(vr["ownerText"])
            .ifBlank { readTextField(vr["longBylineText"]) }
            .ifBlank { readTextField(vr["shortBylineText"]) }
            .trim()
        val isTopicChannel = rawChannelName.endsWith("- Topic", ignoreCase = true)
        val channelName = rawChannelName
            .replace(Regex("""\s*-\s*Topic$""", RegexOption.IGNORE_CASE), "")
            .trim()
        val durationText = readTextField(vr["lengthText"]).takeIf { DURATION_REGEX.matches(it) }
        val durationMs = parseDurationMs(durationText)
        val bestThumbObj = extractBestThumbnailObj(vr["thumbnail"] as? JsonObject)
        val thumb = bestThumbObj
            ?.get("url")?.jsonPrimitive?.contentOrNull
            ?.let { raw -> if (raw.startsWith("//")) "https:$raw" else raw }
        val thumbW = bestThumbObj?.get("width")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        val thumbH = bestThumbObj?.get("height")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0
        val isSquareThumb = isLikelySquareArtTrackVideo(thumbW, thumbH)
        val hasVideo = !isTopicChannel && !isSquareThumb

        val artists = if (channelName.isNotBlank()) {
            listOf(ArtistRef(name = channelName, browseId = null))
        } else {
            emptyList()
        }
        val subtitle = buildList {
            if (channelName.isNotBlank()) add(channelName)
            if (!durationText.isNullOrBlank()) add(durationText)
        }.joinToString(" • ")

        return HomeShelfItem(
            id = "video_$videoId",
            itemType = ShelfItemType.SONG,
            title = title,
            subtitle = subtitle,
            videoId = videoId,
            artists = artists,
            thumbnailUrl = thumb,
            durationText = durationText,
            durationMs = durationMs,
            hasVideo = hasVideo
        )
    }

    private fun readTextField(el: JsonElement?): String {
        val obj = el as? JsonObject ?: return ""
        obj["simpleText"]?.jsonPrimitive?.contentOrNull?.trim()?.takeIf { it.isNotBlank() }?.let { return it }
        val runs = obj["runs"] as? JsonArray ?: return ""
        return buildString {
            for (r in runs) {
                val text = (r as? JsonObject)?.get("text")?.jsonPrimitive?.contentOrNull.orEmpty()
                append(text)
            }
        }.trim()
    }

    private fun extractBestThumbnailObj(thumbObj: JsonObject?): JsonObject? {
        val arr = thumbObj?.get("thumbnails") as? JsonArray ?: return null
        return arr.mapNotNull { it as? JsonObject }
            .maxByOrNull { it["width"]?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0 }
    }

    private fun extractBestThumbnail(thumbObj: JsonObject?): String? {
        return extractBestThumbnailObj(thumbObj)
            ?.get("url")?.jsonPrimitive?.contentOrNull
            ?.let { raw -> if (raw.startsWith("//")) "https:$raw" else raw }
    }

    private fun parseDurationMs(durationText: String?): Long {
        if (durationText.isNullOrBlank()) return 0L
        val parts = durationText.trim().split(':').mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60L + parts[1]) * 1000L
            3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
            else -> 0L
        }
    }
}
