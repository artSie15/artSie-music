package com.example.data.repository

import com.example.data.local.AddonServerDao
import com.example.data.local.PlaylistDao
import com.example.data.local.TrackDao
import com.example.data.model.AddonServer
import com.example.data.model.AudioCodec
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrackCrossRef
import com.example.data.model.SourceType
import com.example.data.model.Track
import com.example.data.remote.OpenMusicRepository
import com.example.playback.DiagnosticLogger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class StreamingSearchBundle(
    val tracks: List<Track> = emptyList(),
    val sourceNote: String = ""
)

class StreamingAndImportClient(
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val addonServerDao: AddonServerDao,
    private val ytmRepo: YouTubeMusicRepository,
    private val logger: DiagnosticLogger,
    private val openMusicRepository: OpenMusicRepository? = null
) {
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .build()

    suspend fun searchStreaming(
        query: String,
        enabledAddons: List<AddonServer>,
        includeOnline: Boolean = true,
        includeAddons: Boolean = true
    ): StreamingSearchBundle =
        withContext(Dispatchers.IO) {
            val cleanQuery = query.trim()
            if (cleanQuery.isEmpty()) return@withContext StreamingSearchBundle()

            val results = mutableListOf<Track>()
            val notes = mutableListOf<String>()

            // 1. Real YouTube Music InnerTube search (songs + videos fallback/supplement)
            if (includeOnline) {
                val ytmHits = ytmRepo.searchSongs(cleanQuery)
                val qLower = cleanQuery.lowercase()
                val wantsVideo = qLower.contains("video") || qLower.contains("mv") || qLower.contains("m/v") ||
                    qLower.contains("live") || qLower.contains("official")
                val videoHits = if (ytmHits.isEmpty() || ytmHits.size < 5 || wantsVideo) {
                    ytmRepo.searchVideos(cleanQuery)
                } else {
                    emptyList()
                }
                val combinedOnline = (if (wantsVideo && videoHits.isNotEmpty()) videoHits + ytmHits else ytmHits + videoHits)
                    .distinctBy { it.id }
                if (combinedOnline.isNotEmpty()) {
                    results.addAll(combinedOnline)
                    notes.add("Online Music (${combinedOnline.size})")
                }
            }

            // 2. Query optional configured Add-on servers (structured title/artist matching)
            val activeAddons = enabledAddons.filter { it.isEnabled }
            if (includeAddons) {
                for (server in activeAddons) {
                    val addonHits = queryAddonServer(server, cleanQuery)
                    if (addonHits.isNotEmpty()) {
                        results.addAll(addonHits)
                        notes.add("${server.name} (${addonHits.size})")
                    }
                }
            }

            val defaultNote = when {
                includeAddons && !includeOnline && activeAddons.isEmpty() -> "No enabled add-on servers configured"
                includeAddons && !includeOnline -> "No add-on matches"
                else -> "No online matches"
            }

            logger.log("Streaming", "Search '$cleanQuery' returned ${results.size} items (${notes.joinToString()})")
            StreamingSearchBundle(
                tracks = results.distinctBy { it.id },
                sourceNote = notes.ifEmpty { listOf(defaultNote) }.joinToString(" • ")
            )
        }

    suspend fun resolvePlayableStream(track: Track): Track {
        if (track.isOpenMusicTrack) {
            return openMusicRepository?.resolveTrackForPlaybackResult(track)?.getOrDefault(track) ?: track
        }
        return ytmRepo.resolveTrackForPlayback(track)
    }

    private fun queryAddonServer(server: AddonServer, query: String): List<Track> {
        val encoded = URLEncoder.encode(query, "UTF-8")
        val base = server.baseUrl.trimEnd('/')
        val req = Request.Builder()
            .url("$base/search?q=$encoded&title=$encoded")
            .header("Accept", "application/json")
            .build()
        return runCatching {
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val arr = JSONArray(resp.body?.string().orEmpty())
                val list = mutableListOf<Track>()
                for (i in 0 until minOf(arr.length(), 15)) {
                    val o = arr.optJSONObject(i) ?: continue
                    val streamUrl = o.optString("streamUrl").ifBlank { o.optString("url") }
                    if (streamUrl.isBlank()) continue
                    list.add(
                        Track(
                            id = "addon_${server.id}_${o.optString("id", "$i")}",
                            title = o.optString("title", query),
                            artist = o.optString("artist", server.name),
                            albumArtist = o.optString("albumArtist", o.optString("artist", server.name)),
                            album = o.optString("album", server.name),
                            durationMs = o.optLong("durationMs", 200_000L),
                            uri = streamUrl,
                            artworkUri = o.optString("artworkUrl").takeIf { it.isNotBlank() },
                            folderPath = server.name,
                            fileName = o.optString("title", "track") + ".flac",
                            sourceType = SourceType.ADDON,
                            codec = AudioCodec.fromExtensionOrMime(o.optString("codec", "flac")),
                            sampleRateHz = o.optInt("sampleRateHz", 96000),
                            bitDepth = o.optInt("bitDepth", 24),
                            bitrateKbps = o.optInt("bitrateKbps", 2100)
                        )
                    )
                }
                list
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Imports playlists / track links from Apple Music, Spotify, or YouTube Music URLs.
     */
    suspend fun importPlaylistFromUrl(url: String): Playlist = withContext(Dispatchers.IO) {
        val cleanUrl = url.trim()
        val platform = when {
            cleanUrl.contains("music.apple.com", ignoreCase = true) -> "Apple Music"
            cleanUrl.contains("spotify.com", ignoreCase = true) -> "Spotify"
            cleanUrl.contains("youtube.com", ignoreCase = true) || cleanUrl.contains("youtu.be", ignoreCase = true) -> "YouTube Music"
            else -> "External Link"
        }

        var playlistTitle = "$platform Import"
        val extractedPairs = mutableListOf<Pair<String, String>>()

        runCatching {
            val req = Request.Builder()
                .url(cleanUrl)
                .header("User-Agent", "Mozilla/5.0")
                .build()
            http.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val html = resp.body?.string().orEmpty()
                    val ogTitle = Regex("<meta[^>]+property=[\"']og:title[\"'][^>]+content=[\"']([^\"']+)[\"']").find(html)?.groupValues?.get(1)
                    val htmlTitle = Regex("<title>([^<]+)</title>").find(html)?.groupValues?.get(1)
                    playlistTitle = (ogTitle ?: htmlTitle ?: playlistTitle)
                        .replace(" - Apple Music", "")
                        .replace(" | Spotify", "")
                        .replace(" - YouTube Music", "")
                        .trim()
                        .take(48)

                    val songRegex = Regex("\"name\"\\s*:\\s*\"([^\"]{2,60})\"[^\\}]{0,120}\"byArtist\"\\s*:\\s*\\{[^\\}]*\"name\"\\s*:\\s*\"([^\"]{2,50})\"")
                    songRegex.findAll(html).take(20).forEach { m ->
                        extractedPairs.add(m.groupValues[1] to m.groupValues[2])
                    }
                }
            }
        }

        val localCatalog = trackDao.getAllTracksSnapshot()
        val matchedTracks = mutableListOf<Track>()

        if (extractedPairs.isNotEmpty()) {
            for ((title, artist) in extractedPairs) {
                val localMatch = localCatalog.firstOrNull {
                    it.title.contains(title, ignoreCase = true) || it.artist.contains(artist, ignoreCase = true)
                }
                if (localMatch != null) {
                    matchedTracks.add(localMatch)
                } else {
                    val hit = ytmRepo.searchSongs("$title $artist").firstOrNull()
                    if (hit != null) {
                        trackDao.upsertTrack(hit)
                        matchedTracks.add(hit)
                    }
                }
            }
        }

        if (matchedTracks.isEmpty()) {
            val searchHit = ytmRepo.searchSongs(playlistTitle).take(8)
            if (searchHit.isNotEmpty()) {
                trackDao.upsertTracks(searchHit)
                matchedTracks.addAll(searchHit)
            }
        }

        val plId = "pl_import_${System.currentTimeMillis()}"
        val playlist = Playlist(
            id = plId,
            name = playlistTitle,
            description = "Imported from $platform (${matchedTracks.size} tracks)",
            sourceUrl = cleanUrl,
            sourcePlatform = platform,
            syncEnabled = true
        )
        playlistDao.upsertPlaylist(playlist)
        playlistDao.upsertCrossRefs(
            matchedTracks.mapIndexed { idx, t ->
                PlaylistTrackCrossRef(playlistId = plId, trackId = t.id, sortOrder = idx)
            }
        )
        logger.log("Import", "Imported '$playlistTitle' from $platform with ${matchedTracks.size} tracks")
        playlist
    }
}
