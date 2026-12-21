package com.example.data.remote

import com.example.data.model.HomeFeedData
import com.example.data.model.Track
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.Locale

/**
 * Pure query-building, interleaving, round-robin artist diversification, and
 * token-safe disk-cache helpers for the unified Open & Personal audio shelves.
 */
object OpenMusicFeedHelper {
    const val SONG_MIX_SHELF_ID = "open_song_mix"
    const val NEW_TRENDING_SHELF_ID = "open_new_trending"
    const val HOME_CACHE_TTL_MS = 30L * 60L * 1000L
    const val DEFAULT_SHELF_LIMIT = 20

    const val CACHE_FILE_NAME = "open_music_home_cache.json"
    const val LEGACY_CACHE_FILE_NAME = "monochrome_home_cache.json"

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val GENERIC_ARTISTS = setOf(
        "open",
        "open audio",
        "internet archive",
        "jamendo",
        "jamendo artist",
        "navidrome",
        "subsonic",
        "jellyfin",
        "online music",
        "youtube music",
        "unknown",
        "unknown artist",
        "various artists",
        "single",
        ""
    )

    private val DEFAULT_TOPICS = listOf(
        "ambient",
        "jazz",
        "lofi",
        "electronic",
        "indie",
        "acoustic",
        "synthwave",
        "classical"
    )

    private val ARTIST_SPLIT_REGEX = Regex("""(?i)\s*(?:,|&|feat\.|ft\.|featuring| x )\s*""")
    private val NORMALIZE_REGEX = Regex("""[^a-z0-9]+""")

    /**
     * Interleaves Y Music and Open/Personal tracks 1-by-1 and deduplicates by [Track.id].
     */
    fun mergeOnlineTracks(ytm: List<Track>, open: List<Track>): List<Track> {
        if (ytm.isEmpty()) return open.distinctBy { it.id }
        if (open.isEmpty()) return ytm.distinctBy { it.id }
        val result = ArrayList<Track>(ytm.size + open.size)
        val seen = HashSet<String>(ytm.size + open.size)
        val maxLen = maxOf(ytm.size, open.size)
        for (i in 0 until maxLen) {
            if (i < ytm.size) {
                val t = ytm[i]
                if (seen.add(t.id)) result.add(t)
            }
            if (i < open.size) {
                val t = open[i]
                if (seen.add(t.id)) result.add(t)
            }
        }
        return result
    }

    fun buildMixTopics(
        seedTracks: List<Track>,
        rotationSeed: Int = ((System.currentTimeMillis() / (15L * 60L * 1000L)).toInt())
    ): Pair<List<String>, String> {
        val prioritized = seedTracks.sortedByDescending { if (it.isOpenMusicTrack) 1 else 0 }
        val seenLower = HashSet<String>()
        val topArtists = ArrayList<String>(4)
        for (track in prioritized) {
            val parts = track.artist.split(ARTIST_SPLIT_REGEX)
            for (part in parts) {
                val cleaned = part.trim()
                val key = cleaned.lowercase(Locale.US)
                if (cleaned.length < 2 || key in GENERIC_ARTISTS) continue
                if (seenLower.add(key)) {
                    topArtists.add(cleaned)
                    if (topArtists.size >= 3) break
                }
            }
            if (topArtists.size >= 3) break
        }

        val startIdx = Math.floorMod(rotationSeed, DEFAULT_TOPICS.size)
        val fallbackTopics = listOf(
            DEFAULT_TOPICS[startIdx],
            DEFAULT_TOPICS[(startIdx + 2) % DEFAULT_TOPICS.size],
            DEFAULT_TOPICS[(startIdx + 5) % DEFAULT_TOPICS.size]
        )

        if (topArtists.isEmpty()) {
            val label = fallbackTopics.take(2).joinToString(" & ").uppercase(Locale.US)
            return fallbackTopics to "OPEN AUDIO • $label PICKS"
        }

        val topics = when (topArtists.size) {
            1 -> listOf(topArtists[0], fallbackTopics[0], fallbackTopics[1])
            2 -> listOf(topArtists[0], topArtists[1], fallbackTopics[0])
            else -> topArtists.take(3)
        }
        val subtitle = "BASED ON ${topArtists.take(2).joinToString(", ").uppercase(Locale.US)}"
        return topics to subtitle
    }

    fun diversifyTracks(
        lists: List<List<Track>>,
        excludeIds: Set<String> = emptySet(),
        maxPerArtist: Int = 2,
        limit: Int = DEFAULT_SHELF_LIMIT
    ): List<Track> {
        if (lists.isEmpty() || limit <= 0) return emptyList()
        val cap = maxPerArtist.coerceAtLeast(1)
        val result = ArrayList<Track>(limit)
        val seenIds = HashSet<String>()
        val seenSignatures = HashSet<String>()
        val artistCounts = HashMap<String, Int>()
        val overflow = ArrayList<Track>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0

        for (i in 0 until maxLen) {
            for (list in lists) {
                if (i >= list.size) continue
                val track = list[i]
                if (track.id in excludeIds || track.id in seenIds) continue
                val sig = trackSignature(track)
                if (sig in seenSignatures) continue
                val artistKey = primaryArtistKey(track)
                val count = artistCounts[artistKey] ?: 0
                if (count < cap) {
                    seenIds.add(track.id)
                    seenSignatures.add(sig)
                    artistCounts[artistKey] = count + 1
                    result.add(track)
                    if (result.size >= limit) return result
                } else {
                    overflow.add(track)
                }
            }
        }

        for (track in overflow) {
            if (result.size >= limit) break
            if (track.id in seenIds) continue
            val sig = trackSignature(track)
            if (sig in seenSignatures) continue
            seenIds.add(track.id)
            seenSignatures.add(sig)
            result.add(track)
        }
        return result
    }

    fun scrubTokenizedUrl(url: String?): String? {
        val clean = url?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val lower = clean.lowercase(Locale.US)
        if (lower.contains("&t=") || lower.contains("?t=") || lower.contains("api_key=") || lower.contains("client_id=")) {
            return null
        }
        return clean
    }

    fun readCachedFeed(cacheDir: File?): HomeFeedData? {
        val dir = cacheDir ?: return null
        val file = File(dir, CACHE_FILE_NAME)
        if (!file.exists() || !file.isFile) return null
        return runCatching {
            json.decodeFromString<HomeFeedData>(file.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    fun writeCachedFeed(cacheDir: File?, feed: HomeFeedData) {
        val dir = cacheDir ?: return
        runCatching {
            if (!dir.exists()) dir.mkdirs()
            val sanitized = feed.copy(
                shelves = feed.shelves.map { shelf ->
                    shelf.copy(
                        items = shelf.items.map { item ->
                            item.copy(
                                thumbnailUrl = scrubTokenizedUrl(item.thumbnailUrl),
                                trackUri = item.trackUri?.let { uri ->
                                    if (uri.startsWith("http://", true) || uri.startsWith("https://", true)) null else uri
                                }
                            )
                        }
                    )
                }
            )
            val file = File(dir, CACHE_FILE_NAME)
            file.writeText(json.encodeToString(sanitized), Charsets.UTF_8)
        }
    }

    fun clearCachedFeed(cacheDir: File?) {
        val dir = cacheDir ?: return
        runCatching { File(dir, CACHE_FILE_NAME).delete() }
        cleanupLegacyCache(dir)
    }

    fun cleanupLegacyCache(cacheDir: File?) {
        val dir = cacheDir ?: return
        runCatching {
            val legacy = File(dir, LEGACY_CACHE_FILE_NAME)
            if (legacy.exists()) legacy.delete()
        }
    }

    private fun primaryArtistKey(track: Track): String {
        val primary = track.artist.split(ARTIST_SPLIT_REGEX).firstOrNull().orEmpty()
        return NORMALIZE_REGEX.replace(primary.lowercase(Locale.US), " ").trim()
    }

    private fun trackSignature(track: Track): String {
        val t = NORMALIZE_REGEX.replace(track.title.lowercase(Locale.US), " ").trim()
        val a = primaryArtistKey(track)
        return "$t|$a"
    }
}
