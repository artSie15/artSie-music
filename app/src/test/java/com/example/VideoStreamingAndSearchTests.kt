package com.example

import com.example.data.model.ArtistRef
import com.example.data.model.HomeShelfItem
import com.example.data.model.ShelfItemType
import com.example.data.remote.FallbackInstanceHealthTracker
import com.example.data.remote.StreamRequestHeadersRegistry
import com.example.data.remote.YouTubeCipherSolver
import com.example.data.remote.YouTubeVideoSearchHelper
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

class VideoStreamingAndSearchTests {

    @Test
    fun streamRequestHeadersRegistryTracksExactHeadersAndClears() {
        StreamRequestHeadersRegistry.clear()
        val urlA = "https://rr1---sn-test.googlevideo.com/videoplayback?expire=1&id=a"
        val urlB = "https://rr2---sn-test.googlevideo.com/videoplayback?expire=1&id=b"

        StreamRequestHeadersRegistry.register(urlA, "UA-AndroidVR/1.0", "https://www.youtube.com")
        StreamRequestHeadersRegistry.register(urlB, "UA-Web/1.0", null)
        StreamRequestHeadersRegistry.register("file:///local/video.mp4", "UA-Ignored", "https://example.com")

        val lookedUpA = StreamRequestHeadersRegistry.lookup(urlA)
        assertNotNull(lookedUpA)
        assertEquals("UA-AndroidVR/1.0", lookedUpA?.userAgent)
        assertEquals("https://www.youtube.com", lookedUpA?.originUrl)

        val lookedUpB = StreamRequestHeadersRegistry.lookup(urlB)
        assertNotNull(lookedUpB)
        assertEquals("UA-Web/1.0", lookedUpB?.userAgent)
        assertNull(lookedUpB?.originUrl)

        assertNull(StreamRequestHeadersRegistry.lookup("file:///local/video.mp4"))
        assertNull(StreamRequestHeadersRegistry.lookup("https://unknown.example/stream"))

        StreamRequestHeadersRegistry.clear()
        assertNull(StreamRequestHeadersRegistry.lookup(urlA))
    }

    @Test
    fun fallbackInstanceHealthTrackerManagesCooldownAndRecovery() {
        val tracker = FallbackInstanceHealthTracker(failureCooldownMs = 60_000L)
        val hosts = listOf("https://a.example", "https://b.example", "https://c.example")
        val t0 = 1_000_000L

        assertEquals(hosts, tracker.filterHealthy(hosts, t0))

        tracker.markFailure("https://a.example", nowMs = t0)
        assertTrue(tracker.isInCooldown("https://a.example", nowMs = t0 + 10_000L))
        assertEquals(
            listOf("https://b.example", "https://c.example"),
            tracker.filterHealthy(hosts, nowMs = t0 + 10_000L)
        )

        // When all hosts are in cooldown, returns them ordered by soonest expiry
        tracker.markFailure("https://c.example", nowMs = t0 + 5_000L)
        tracker.markFailure("https://b.example", nowMs = t0 + 15_000L)
        assertEquals(
            listOf("https://a.example", "https://c.example", "https://b.example"),
            tracker.filterHealthy(hosts, nowMs = t0 + 20_000L)
        )

        // markSuccess immediately restores a host
        tracker.markSuccess("https://b.example")
        assertFalse(tracker.isInCooldown("https://b.example", nowMs = t0 + 20_000L))
        assertEquals(listOf("https://b.example"), tracker.filterHealthy(hosts, nowMs = t0 + 20_000L))

        // After cooldown expires, all hosts are healthy again
        assertEquals(hosts, tracker.filterHealthy(hosts, nowMs = t0 + 90_000L))
    }

    @Test
    fun videoCodecDetectionAndCompatibilityRankingPrioritizeAvcOverAv1() {
        assertTrue(YouTubeVideoSearchHelper.isAv1Codec("video/mp4; codecs=\"av01.0.05M.08\""))
        assertTrue(YouTubeVideoSearchHelper.isAv1Codec("video/mp4", "av01.0.08M.08"))
        assertTrue(YouTubeVideoSearchHelper.isAv1Codec("video/av1"))
        assertFalse(YouTubeVideoSearchHelper.isAv1Codec("video/mp4; codecs=\"avc1.64001F\""))
        assertFalse(YouTubeVideoSearchHelper.isAv1Codec("video/webm; codecs=\"vp9\""))

        val avcRank = YouTubeVideoSearchHelper.videoCodecCompatibilityRank("video/mp4; codecs=\"avc1.64001F\"")
        val mp4Rank = YouTubeVideoSearchHelper.videoCodecCompatibilityRank("video/mp4")
        val vp9Rank = YouTubeVideoSearchHelper.videoCodecCompatibilityRank("video/webm; codecs=\"vp09.00.40.08\"")
        val webmRank = YouTubeVideoSearchHelper.videoCodecCompatibilityRank("video/webm")
        val otherRank = YouTubeVideoSearchHelper.videoCodecCompatibilityRank("video/x-matroska")
        val av1Rank = YouTubeVideoSearchHelper.videoCodecCompatibilityRank("video/mp4; codecs=\"av01.0.08M.08\"")

        assertEquals(0, avcRank)
        assertEquals(1, mp4Rank)
        assertEquals(2, vp9Rank)
        assertEquals(3, webmRank)
        assertEquals(4, otherRank)
        assertEquals(5, av1Rank)
    }

    @Test
    fun cleanCoreTitleAndAlternateQueryStripNoiseTags() {
        assertEquals(
            "Blinding Lights",
            YouTubeVideoSearchHelper.cleanCoreTitle("Blinding Lights (Official Audio)")
        )
        assertEquals(
            "Starboy",
            YouTubeVideoSearchHelper.cleanCoreTitle("Starboy [4K Remastered]")
        )
        assertEquals(
            "Blinding Lights The Weeknd official music video",
            YouTubeVideoSearchHelper.buildAlternateVideoSearchQuery(
                "Blinding Lights (Explicit)",
                "The Weeknd, Daft Punk"
            )
        )
    }

    @Test
    fun parseYouTubeSearchVideosParsesRenderersAndDeduplicates() {
        val raw = """
            {
              "contents": {
                "twoColumnSearchResultsRenderer": {
                  "primaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "itemSectionRenderer": {
                            "contents": [
                              {
                                "videoRenderer": {
                                  "videoId": "vid1",
                                  "title": { "runs": [ { "text": "Midnight City (Official Video)" } ] },
                                  "ownerText": { "runs": [ { "text": "M83 - Topic" } ] },
                                  "lengthText": { "simpleText": "4:04" },
                                  "thumbnail": {
                                    "thumbnails": [
                                      { "url": "//i.ytimg.com/vi/vid1/default.jpg", "width": 120 },
                                      { "url": "//i.ytimg.com/vi/vid1/hqdefault.jpg", "width": 480 }
                                    ]
                                  }
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "vid1",
                                  "title": { "simpleText": "Duplicate Entry" }
                                }
                              },
                              {
                                "videoRenderer": {
                                  "videoId": "vid2",
                                  "title": { "simpleText": "Full Live Session" },
                                  "longBylineText": { "simpleText": "Indie Band" },
                                  "lengthText": { "simpleText": "1:02:03" },
                                  "thumbnail": {
                                    "thumbnails": [
                                      { "url": "https://i.ytimg.com/vi/vid2/hq720.jpg", "width": 1280 }
                                    ]
                                  }
                                }
                              }
                            ]
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val root = Json.parseToJsonElement(raw).jsonObject
        val items = YouTubeVideoSearchHelper.parseYouTubeSearchVideos(root)

        assertEquals(2, items.size)
        val first = items[0]
        assertEquals("vid1", first.videoId)
        assertEquals("Midnight City (Official Video)", first.title)
        assertEquals("M83", first.primaryArtistName)
        assertEquals("4:04", first.durationText)
        assertEquals(244_000L, first.durationMs)
        assertEquals("https://i.ytimg.com/vi/vid1/hqdefault.jpg", first.thumbnailUrl)
        assertEquals(ShelfItemType.SONG, first.itemType)

        val second = items[1]
        assertEquals("vid2", second.videoId)
        assertEquals(3_723_000L, second.durationMs)
        assertEquals("Indie Band", second.primaryArtistName)
    }

    @Test
    fun rankAlternateVideoCandidatesPrefersOfficialMvAndFiltersBadMatches() {
        fun item(id: String, title: String, artist: String, durationMs: Long) = HomeShelfItem(
            id = "video_$id",
            itemType = ShelfItemType.SONG,
            title = title,
            subtitle = artist,
            videoId = id,
            artists = listOf(ArtistRef(name = artist, browseId = null)),
            durationMs = durationMs
        )

        val candidates = listOf(
            item("orig", "Midnight City", "M83", 244_000L),
            item("cover", "Midnight City (Acoustic Cover)", "Random Singer", 240_000L),
            item("karaoke", "Midnight City Karaoke", "M83", 244_000L),
            item("short", "Midnight City #shorts", "M83", 18_000L),
            item("lyrics", "Midnight City (Lyrics)", "M83", 245_000L),
            item("mv", "Midnight City (Official Music Video)", "M83", 246_000L),
            item("wrong", "Completely Different Song", "Someone Else", 244_000L)
        )

        val ranked = YouTubeVideoSearchHelper.rankAlternateVideoCandidates(
            targetTitle = "Midnight City (Official Audio)",
            targetArtist = "M83",
            targetDurationMs = 244_000L,
            originalVideoId = "orig",
            candidates = candidates,
            maxResults = 4
        )

        assertFalse(ranked.any { it.videoId == "orig" })
        assertFalse(ranked.any { it.videoId == "short" })
        assertFalse(ranked.any { it.videoId == "wrong" })
        assertFalse(ranked.any { it.videoId == "cover" })
        assertFalse(ranked.any { it.videoId == "karaoke" })
        assertTrue(ranked.size >= 2)
        assertEquals("mv", ranked[0].videoId)
        assertEquals("lyrics", ranked[1].videoId)
    }

    @Test
    fun cipherSolverInvalidatePlayerConfigClearsDiskCacheSafely() {
        val noCacheSolver = YouTubeCipherSolver(OkHttpClient(), cacheDir = null)
        noCacheSolver.invalidatePlayerConfig(clearDiskCache = true)
        assertFalse(noCacheSolver.isRuntimeReady())
        assertNull(noCacheSolver.lastRuntimeError)

        val tempDir = Files.createTempDirectory("cipher_cache_test").toFile()
        try {
            val metaFile = File(tempDir, "yt_player_config_v1.meta").apply { writeText("meta") }
            val jsFile = File(tempDir, "yt_player_base_v1.js").apply { writeText("var x = 1;") }
            assertTrue(metaFile.exists())
            assertTrue(jsFile.exists())

            val solver = YouTubeCipherSolver(OkHttpClient(), cacheDir = tempDir)
            solver.invalidatePlayerConfig(clearDiskCache = true)

            assertFalse(metaFile.exists())
            assertFalse(jsFile.exists())
            assertFalse(solver.isRuntimeReady())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun downloadedVideoContainerFlagsWorkForLocalAndYtmPrefixedFiles() {
        val privateMp4 = com.example.data.model.Track(
            id = "ytm_abc123",
            title = "Song Video",
            artist = "Artist",
            uri = "file:///data/user/0/com.example/files/offline_videos/abc123.mp4",
            fileName = "abc123.mp4",
            sourceType = com.example.data.model.SourceType.LOCAL,
            codec = com.example.data.model.AudioCodec.M4A
        )
        assertTrue(privateMp4.hasDirectVideoContainer)
        assertTrue(privateMp4.canPlayVideoMode)

        val mediaStoreMp4 = com.example.data.model.Track(
            id = "msv_42",
            title = "Public Video",
            artist = "Artist",
            uri = "content://media/external/video/media/42",
            fileName = "Public Video.mp4",
            sourceType = com.example.data.model.SourceType.LOCAL,
            codec = com.example.data.model.AudioCodec.M4A
        )
        assertTrue(mediaStoreMp4.hasDirectVideoContainer)
        assertTrue(mediaStoreMp4.canPlayVideoMode)

        val safMp4 = com.example.data.model.Track(
            id = "dlv_abc123",
            title = "SAF Video",
            artist = "Artist",
            uri = "content://com.android.externalstorage.documents/document/primary%3AMovies%2Fvideo_99",
            fileName = "SAF Video.mp4",
            sourceType = com.example.data.model.SourceType.LOCAL,
            codec = com.example.data.model.AudioCodec.M4A
        )
        assertTrue(safMp4.hasDirectVideoContainer)
        assertTrue(safMp4.canPlayVideoMode)

        val onlineAudioOnly = com.example.data.model.Track(
            id = "ytm_xyz",
            title = "Online Song",
            artist = "Artist",
            uri = "ytm://play/xyz",
            fileName = "Online Song.opus",
            sourceType = com.example.data.model.SourceType.STREAMING,
            codec = com.example.data.model.AudioCodec.OPUS
        )
        assertFalse(onlineAudioOnly.hasDirectVideoContainer)
        assertTrue(onlineAudioOnly.canPlayVideoMode)
    }
}
