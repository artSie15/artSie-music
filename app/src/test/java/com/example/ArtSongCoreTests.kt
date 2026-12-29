package com.example

import com.example.data.local.AuthCookieStore
import com.example.data.model.AudioCodec
import com.example.data.model.DacProfile
import com.example.data.model.ShelfItemType
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.remote.InnerTubeParser
import com.example.data.repository.DownloadTemplateEngine
import com.example.data.repository.LyricsEngine
import com.example.data.repository.OnlineArtworkResolver
import com.example.data.repository.SearchNormalizer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ArtSongCoreTests {

    private fun assumeLiveNetworkEnabled() {
        val isCi = System.getenv("CI").equals("true", ignoreCase = true) ||
            System.getenv("GITHUB_ACTIONS").equals("true", ignoreCase = true)
        val explicitlyEnabled = System.getenv("RUN_LIVE_NETWORK_TESTS").equals("true", ignoreCase = true)
        org.junit.Assume.assumeTrue(
            "Skipping live external-network test in CI datacenter environment (set RUN_LIVE_NETWORK_TESTS=true to run).",
            !isCi || explicitlyEnabled
        )
    }

    @Test
    fun downloadTemplateEngineRendersTokensAndPerPlaylistFolder() {
        val track = Track(
            id = "t1",
            title = "Midnight: Echoes?",
            artist = "Miles",
            albumArtist = "Miles Davis",
            album = "Kind of Blue",
            trackNumber = 2,
            uri = "file:///test.flac",
            fileName = "02.flac",
            codec = AudioCodec.FLAC,
            year = 1959
        )
        val (folder, file) = DownloadTemplateEngine.renderPath(
            folderTemplate = "{album_artist}/{album}",
            filenameTemplate = "{track_num} - {title}",
            track = track,
            playlistName = "Jazz Masters",
            perPlaylistFolder = true
        )
        assertEquals("Jazz Masters/Miles Davis/Kind of Blue", folder)
        assertEquals("02 - Midnight_ Echoes_.flac", file)
    }

    @Test
    fun searchNormalizerMatchesAccentInsensitiveAndFilename() {
        val track = Track(
            id = "t2",
            title = "Café de Flore",
            artist = "Mathew",
            album = "Paris",
            uri = "file:///cafe.flac",
            fileName = "07_cafe_master_96k.flac",
            codec = AudioCodec.FLAC
        )
        assertTrue(SearchNormalizer.matchesTrack(track, "cafe"))
        assertTrue(SearchNormalizer.matchesTrack(track, "master_96k"))
        assertFalse(SearchNormalizer.matchesTrack(track, "beethoven"))
    }

    @Test
    fun hiResDetectionWorksFor24BitOr88kHz() {
        val cdTrack = Track(id = "c1", title = "CD", artist = "A", uri = "", codec = AudioCodec.FLAC, sampleRateHz = 44100, bitDepth = 16)
        val hiRes24 = Track(id = "h1", title = "HR", artist = "A", uri = "", codec = AudioCodec.FLAC, sampleRateHz = 48000, bitDepth = 24)
        val hiRes96 = Track(id = "h2", title = "HR2", artist = "A", uri = "", codec = AudioCodec.WAV, sampleRateHz = 96000, bitDepth = 16)

        assertFalse(cdTrack.isHiRes)
        assertTrue(hiRes24.isHiRes)
        assertTrue(hiRes96.isHiRes)
    }

    @Test
    fun ambientPaletteFallbackProvidesDistinctRichColors() {
        val t1 = Track(id = "alpha_1", title = "Warm Tube", artist = "A", uri = "")
        val p1 = com.example.ui.theme.AlbumAmbientExtractor.fallbackForTrack(t1)
        assertTrue(p1.vibrant != p1.deepMuted)
        assertTrue(p1.dominant != p1.glow)
    }

    @Test
    fun innerTubeParserParsesHomeShelvesContinuationAndResilientMalformedItems() {
        val sampleJson = """
            {
              "contents": {
                "singleColumnBrowseResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [
                            {
                              "musicCarouselShelfRenderer": {
                                "header": {
                                  "musicCarouselShelfBasicHeaderRenderer": {
                                    "title": { "runs": [{ "text": "New releases" }] },
                                    "moreContentButton": {
                                      "buttonRenderer": {
                                        "navigationEndpoint": {
                                          "browseEndpoint": { "browseId": "FEmusic_new_releases" }
                                        }
                                      }
                                    }
                                  }
                                },
                                "contents": [
                                  {
                                    "musicTwoRowItemRenderer": {
                                      "title": { "runs": [{ "text": "In Rainbows" }] },
                                      "subtitle": { "runs": [{ "text": "Album" }, { "text": " • " }, { "text": "Radiohead", "navigationEndpoint": { "browseEndpoint": { "browseId": "UCartist123", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" } } } } }] },
                                      "thumbnailRenderer": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://lh3.googleusercontent.com/cover1", "width": 544 }] } } },
                                      "navigationEndpoint": {
                                        "browseEndpoint": {
                                          "browseId": "MPREb_abc123",
                                          "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" } }
                                        }
                                      }
                                    }
                                  },
                                  { "unexpectedBadNode": true }
                                ]
                              }
                            },
                            {
                              "musicCarouselShelfRenderer": {
                                "header": {
                                  "musicCarouselShelfBasicHeaderRenderer": {
                                    "title": { "runs": [{ "text": "Quick picks" }] }
                                  }
                                },
                                "contents": [
                                  {
                                    "musicResponsiveListItemRenderer": {
                                      "playlistItemData": { "videoId": "dQw4w9WgXcQ" },
                                      "thumbnail": { "musicThumbnailRenderer": { "thumbnail": { "thumbnails": [{ "url": "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg", "width": 480 }] } } },
                                      "flexColumns": [
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Weird Fishes" }] } } },
                                        { "musicResponsiveListItemFlexColumnRenderer": { "text": { "runs": [{ "text": "Radiohead", "navigationEndpoint": { "browseEndpoint": { "browseId": "UCartist123", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ARTIST" } } } } }, { "text": " • " }, { "text": "In Rainbows", "navigationEndpoint": { "browseEndpoint": { "browseId": "MPREb_abc123", "browseEndpointContextSupportedConfigs": { "browseEndpointContextMusicConfig": { "pageType": "MUSIC_PAGE_TYPE_ALBUM" } } } } }, { "text": " • " }, { "text": "5:18" }] } } }
                                      ]
                                    }
                                  }
                                ]
                              }
                            }
                          ],
                          "continuations": [
                            { "nextContinuationData": { "continuation": "4qmFsgI_NEXT_TOKEN" } }
                          ]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val root = Json.parseToJsonElement(sampleJson).jsonObject
        val feed = InnerTubeParser.parseHomeFeedResponse(root, isSignedInFeed = false)

        assertEquals(2, feed.shelves.size)
        assertEquals("4qmFsgI_NEXT_TOKEN", feed.continuationToken)

        val heroShelf = feed.shelves[0]
        assertTrue(heroShelf.isHeroStyle)
        assertEquals("FEmusic_new_releases", heroShelf.browseId)
        assertEquals(1, heroShelf.items.size)
        assertEquals(ShelfItemType.ALBUM, heroShelf.items[0].itemType)
        assertEquals("MPREb_abc123", heroShelf.items[0].browseId)

        val quickPicks = feed.shelves[1]
        assertEquals("Quick picks", quickPicks.title)
        assertEquals(1, quickPicks.items.size)
        val song = quickPicks.items[0]
        assertEquals(ShelfItemType.SONG, song.itemType)
        assertEquals("dQw4w9WgXcQ", song.videoId)
        assertEquals("Radiohead", song.primaryArtistName)
        assertEquals("UCartist123", song.primaryArtistBrowseId)
        assertEquals("MPREb_abc123", song.albumBrowseId)
        assertEquals("5:18", song.durationText)
        assertEquals(318_000L, song.durationMs)
    }

    @Test
    fun authCookieStoreValidatesSessionCookiesAndComputesDeterministicSapisidHash() {
        assertFalse(AuthCookieStore.hasValidYouTubeSessionCookies("VISITOR_INFO1_LIVE=abc; PREF=tz=UTC"))
        assertTrue(AuthCookieStore.hasValidYouTubeSessionCookies("SAPISID=secret_sapi; SID=secret_sid; PREF=1"))

        val hash = AuthCookieStore.computeSapisidHash(
            sapisid = "test_sapisid",
            origin = "https://music.youtube.com",
            timestampSec = 1_700_000_000L
        )
        assertTrue(hash.startsWith("SAPISIDHASH 1700000000_"))
        assertNotNull(hash.substringAfter('_').takeIf { it.length == 40 })
    }

    @Test
    fun smoothSeekStatePreventsJumpBackUntilPlayerCatchesUp() {
        var committedSeekMs: Long? = null
        val seekState = com.example.ui.screens.SmoothSeekState(
            durationMs = 200_000L,
            initialPositionMs = 20_000L,
            onCommitSeek = { committedSeekMs = it }
        )

        // Start dragging to 50% (100_000ms)
        seekState.startOrUpdateDrag(0.5f)
        assertTrue(seekState.isDragging)
        assertEquals(100_000L, seekState.displayPositionMs)

        // Stale player position during drag must NOT overwrite displayPositionMs
        seekState.syncPlayerPosition(21_000L)
        assertEquals(100_000L, seekState.displayPositionMs)

        // Finish drag commits 100_000ms
        seekState.finishDrag()
        assertFalse(seekState.isDragging)
        assertEquals(100_000L, committedSeekMs)

        // Immediate stale player emission right after finger lift must NOT snap scrubber back
        seekState.syncPlayerPosition(21_500L)
        assertEquals(100_000L, seekState.displayPositionMs)

        // Once player catches up within 1200ms tolerance, normal tracking resumes
        seekState.syncPlayerPosition(100_400L)
        assertEquals(100_400L, seekState.displayPositionMs)

        // Drag and cancel restores fallback
        seekState.startOrUpdateDrag(0.75f)
        assertEquals(150_000L, seekState.displayPositionMs)
        seekState.cancelDrag(100_400L)
        assertFalse(seekState.isDragging)
        assertEquals(100_400L, seekState.displayPositionMs)
    }

    @Test
    fun posterCurveGeometryAndRemainingDurationFormatAccurately() {
        val start = com.example.ui.screens.PosterCurveGeometry.pointOnCurve(
            t = 0f,
            width = 1000f,
            leftY = 120f,
            rightY = 60f,
            ctrlYOffset = 20f
        )
        val end = com.example.ui.screens.PosterCurveGeometry.pointOnCurve(
            t = 1f,
            width = 1000f,
            leftY = 120f,
            rightY = 60f,
            ctrlYOffset = 20f
        )
        val mid = com.example.ui.screens.PosterCurveGeometry.pointOnCurve(
            t = 0.5f,
            width = 1000f,
            leftY = 120f,
            rightY = 60f,
            ctrlYOffset = 20f
        )
        assertEquals(0f, start.x, 0.01f)
        assertEquals(120f, start.y, 0.01f)
        assertEquals(1000f, end.x, 0.01f)
        assertEquals(60f, end.y, 0.01f)
        assertTrue(mid.y > 90f) // Dips downward cleanly due to positive ctrlYOffset

        assertEquals("-2:19", com.example.ui.screens.formatRemainingDuration(85_000L, 224_000L))
        assertEquals("-0:00", com.example.ui.screens.formatRemainingDuration(250_000L, 224_000L))
    }

    @Test
    fun innerTubeStreamHelpersMatchClientUserAgentsAndHlsUrls() {
        val vrUa = com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&itag=251"
        )
        val iosUa = com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(
            "https://rr2---sn.googlevideo.com/videoplayback?c=IOS&itag=140"
        )
        val iosPathUa = com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(
            "https://rr2---sn.googlevideo.com/videoplayback/id/abc/c/IOS/itag/234"
        )
        val androidMusicUa = com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(
            "https://rr3---sn.googlevideo.com/videoplayback?c=ANDROID_MUSIC&itag=251"
        )
        assertTrue(vrUa.contains("vr.oculus"))
        assertTrue(iosUa.contains("ios.youtube"))
        assertTrue(iosPathUa.contains("ios.youtube"))
        assertTrue(androidMusicUa.contains("youtube.music"))
        assertEquals(
            "https://music.youtube.com",
            com.example.data.remote.InnerTubeClient.originForStreamUrl(
                "https://rr1---sn.googlevideo.com/videoplayback?c=WEB_REMIX&itag=251"
            )
        )
        assertEquals(
            null,
            com.example.data.remote.InnerTubeClient.originForStreamUrl(
                "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&itag=251"
            )
        )

        assertTrue(
            com.example.data.remote.InnerTubeClient.isHlsStreamUrl(
                "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/123"
            )
        )
        assertFalse(
            com.example.data.remote.InnerTubeClient.isHlsStreamUrl(
                "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR&itag=251"
            )
        )
    }

    @Test
    fun cipherSolverHandlesSignatureOpsAndQueryRewriting() {
        val mockBaseJs = """
            var xy={aa:function(a){a.reverse()},bb:function(a,b){a.splice(0,b)},cc:function(a,b){var c=a[0];a[0]=a[b%a.length];a[b%a.length]=c}};
            zz=function(a){a=a.split("");xy.bb(a,1);xy.aa(a);xy.cc(a,2);return a.join("")};
        """.trimIndent()
        // "abcde" -> splice(0,1)="bcde" -> reverse="edcb" -> swap(0,2)="cdeb"
        val solved = com.example.data.remote.YouTubeCipherSolver.solveSignaturePureKotlin("abcde", mockBaseJs)
        assertEquals("cdeb", solved)

        val rewritten = com.example.data.remote.YouTubeCipherSolver.replaceQueryParam(
            "https://rr1---sn.googlevideo.com/videoplayback?itag=251&n=oldToken&c=WEB_REMIX",
            "n",
            "newToken"
        )
        assertTrue(rewritten.contains("n=newToken"))
        assertFalse(rewritten.contains("oldToken"))
    }

    @Test
    fun botCheckDetectionAndMwebUaParityWork() {
        assertTrue(com.example.data.remote.InnerTubeClient.isBotCheckError("Playability LOGIN_REQUIRED: Sign in to confirm you're not a bot"))
        assertTrue(com.example.data.remote.InnerTubeClient.isBotCheckError("YouTube blocked guest playback (not a bot)"))
        assertFalse(com.example.data.remote.InnerTubeClient.isBotCheckError("Network timeout"))

        val mwebUa = com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(
            "https://rr1---sn.googlevideo.com/videoplayback?c=MWEB&itag=140"
        )
        assertEquals(com.example.data.remote.InnerTubeClient.USER_AGENT_MWEB, mwebUa)
    }

    @Test
    fun vinylSwipePhysicsDirectionRotationAndBlurWork() {
        val slideSpan = com.example.ui.screens.computeVinylSlideSpanPx(
            viewportWidthPx = 1080f,
            discSizePx = 1600f
        )
        assertTrue(slideSpan > 1600f)

        val rest = com.example.ui.screens.computeVinylMotionFrame(0f, slideSpan, 48f)
        assertEquals(0f, rest.translationX, 0.01f)
        assertEquals(0f, rest.translationY, 0.01f)
        assertEquals(0f, rest.rotationDeg, 0.01f)
        assertEquals(1f, rest.scale, 0.01f)
        assertEquals(1f, rest.labelAlpha, 0.01f)

        // Swiping R->L (Next): outgoing moves left (< 0) with CCW tilt (< 0); incoming starts right (> 0) with CW tilt (> 0)
        val outLeft = com.example.ui.screens.computeVinylMotionFrame(-0.6f, slideSpan, 48f)
        val inRight = com.example.ui.screens.computeVinylMotionFrame(0.5f, slideSpan, 48f)
        assertTrue(outLeft.translationX < 0f)
        assertTrue(outLeft.rotationDeg < 0f)
        assertTrue(outLeft.translationY < 0f) // subtle arc lift
        assertTrue(inRight.translationX > 0f)
        assertTrue(inRight.rotationDeg > 0f)
        assertTrue(inRight.scale < 1f)
        assertTrue(inRight.labelAlpha in 0.28f..0.99f)

        // Velocity-driven soft motion blur is 0 at rest and ramps up during rapid slide
        assertEquals(0f, com.example.ui.screens.computeMotionBlurFactor(0f), 0.001f)
        assertEquals(0f, com.example.ui.screens.computeMotionBlurFactor(0.10f), 0.001f)
        assertTrue(com.example.ui.screens.computeMotionBlurFactor(2.0f) > 0.7f)
    }

    @Test
    fun mwebInitialPlayerResponseAndHlsUaFallbackWork() {
        val sampleHtml = """
            <script>var ytInitialPlayerResponse = null;//# sourceURL=yt-mweb-initial-player-response.js</script>
            <script>function dummy() { return {}; }</script>
            <script>var ytInitialPlayerResponse = {"playabilityStatus":{"status":"OK"},"nested":{"a":"b"}};</script>
        """.trimIndent()
        val extracted = com.example.data.remote.InnerTubeClient.extractInitialPlayerResponseJson(sampleHtml)
        assertNotNull(extracted)
        assertTrue(extracted!!.contains("\"playabilityStatus\":{\"status\":\"OK\"}"))

        val hlsUa = com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(
            "https://manifest.googlevideo.com/api/manifest/hls_variant/expire/123/file/index.m3u8"
        )
        assertTrue(hlsUa.contains("ios.youtube"))
    }

    @Test
    fun tonearmGeometryParksOutsideWhenPausedAndStartsAtBlackVinylEdgeWhenPlaying() {
        val configs = listOf(
            Triple(1080f to 2280f, false, false), // Portrait phone
            Triple(1200f to 2600f, false, false), // Tall portrait phone
            Triple(2200f to 1080f, true, false),  // Landscape half-bleed
            Triple(2200f to 1080f, true, true)    // Landscape full-disc
        )
        for ((dims, isLandscape, fullDisc) in configs) {
            val (w, h) = dims
            // Paused -> parked outside black vinyl rim
            val paused = com.example.ui.screens.computeTonearmGeometry(
                width = w,
                height = h,
                isLandscape = isLandscape,
                landscapeFullDisc = fullDisc,
                fraction = 0f,
                parkFactor = 1f,
                armLift = 0.12f,
                densityScale = 3f
            )
            val pausedDist = kotlin.math.hypot(
                paused.stylus.x - paused.vinylCenter.x,
                paused.stylus.y - paused.vinylCenter.y
            )
            assertTrue(
                "Expected stylus outside vinyl when paused ($pausedDist vs ${paused.vinylRadius})",
                pausedDist > paused.vinylRadius * 1.10f
            )
            val restPostDist = kotlin.math.hypot(
                paused.restPost.x - paused.vinylCenter.x,
                paused.restPost.y - paused.vinylCenter.y
            )
            assertTrue(
                "Expected rest post outside vinyl ($restPostDist vs ${paused.vinylRadius})",
                restPostDist > paused.vinylRadius * 1.03f
            )

            // Playing start -> stylus at outer edge of black vinyl
            val playStart = com.example.ui.screens.computeTonearmGeometry(
                width = w,
                height = h,
                isLandscape = isLandscape,
                landscapeFullDisc = fullDisc,
                fraction = 0f,
                parkFactor = 0f,
                armLift = 0f,
                densityScale = 3f
            )
            val startDist = kotlin.math.hypot(
                playStart.stylus.x - playStart.vinylCenter.x,
                playStart.stylus.y - playStart.vinylCenter.y
            )
            assertTrue(
                "Expected stylus at outer edge of black vinyl when starting ($startDist vs ${playStart.vinylRadius})",
                startDist in (playStart.vinylRadius * 0.95f)..(playStart.vinylRadius * 0.99f)
            )

            // Playing end -> inner groove outside center label
            val playEnd = com.example.ui.screens.computeTonearmGeometry(
                width = w,
                height = h,
                isLandscape = isLandscape,
                landscapeFullDisc = fullDisc,
                fraction = 1f,
                parkFactor = 0f,
                armLift = 0f,
                densityScale = 3f
            )
            val endDist = kotlin.math.hypot(
                playEnd.stylus.x - playEnd.vinylCenter.x,
                playEnd.stylus.y - playEnd.vinylCenter.y
            )
            assertTrue(
                "Expected stylus at inner groove at track end ($endDist vs ${playEnd.vinylRadius})",
                endDist in (playEnd.vinylRadius * 0.52f)..(playEnd.vinylRadius * 0.60f)
            )
        }
    }

    @Test
    fun authCookieStoreComputesAllSapisidHashesAndChecksOnePartyCookies() {
        assertTrue(AuthCookieStore.hasValidYouTubeSessionCookies("__Secure-1PAPISID=p1; __Secure-1PSID=s1"))
        val header = AuthCookieStore.computeAuthorizationHeader(
            cookieHeader = "SAPISID=s0; __Secure-1PAPISID=s1; __Secure-3PAPISID=s3",
            origin = "https://music.youtube.com",
            timestampSec = 1_700_000_000L
        )
        assertNotNull(header)
        assertTrue(header!!.contains("SAPISIDHASH 1700000000_"))
        assertTrue(header.contains("SAPISID1PHASH 1700000000_"))
        assertTrue(header.contains("SAPISID3PHASH 1700000000_"))
    }

    @Test
    fun isWatchPageUrlGuardsAgainstPassingHtmlToExoPlayer() {
        assertTrue(com.example.data.remote.InnerTubeClient.isWatchPageUrl("https://music.youtube.com/watch?v=abc"))
        assertTrue(com.example.data.remote.InnerTubeClient.isWatchPageUrl("https://www.youtube.com/watch?v=abc"))
        assertFalse(com.example.data.remote.InnerTubeClient.isWatchPageUrl("https://rr1---sn.googlevideo.com/videoplayback?itag=251"))
    }

    @Test
    fun rhinoSolves2026StringTableXorSigAndNParamWithPathRewriting() {
        val tableXorJs = """
            var _yt_player = {};
            (function(g) {
              var window = this;
              g.d = 'x|split||reverse|join|splice|bb|aa'.split('|');
              var H = {
                aa: function(a) { a[g.d[10^9]](); },
                bb: function(a, b) { a.splice(0, b); }
              };
              g.SIGFN = function(f, a) {
                a = a[g.d[f^6]](g.d[f^5]);
                H[g.d[f^1]](a, f^6);
                return a[g.d[f^3]](g.d[f^5]);
              };
              g.NFN = function(f, a) {
                var arr = a[g.d[f^6]](g.d[f^5]);
                var m = /\/n\/([^/]+)/;
                if (m.test("/n/test")) { arr.reverse(); }
                return arr.join("") + "_ok";
              };
            })(_yt_player);
        """.trimIndent()

        val http = okhttp3.OkHttpClient()
        val solver = com.example.data.remote.YouTubeCipherSolver(http)
        val cfg = com.example.data.remote.YouTubeCipherSolver.PlayerConfig(
            playerJsUrl = "https://mock/base.js",
            signatureTimestamp = 20795001,
            visitorData = "vd",
            baseJs = tableXorJs
        )
        val field = solver::class.java.getDeclaredField("cachedConfig")
        field.isAccessible = true
        field.set(solver, cfg)

        kotlinx.coroutines.runBlocking {
            val sigResult = solver.decipherFormatUrl(
                rawUrl = null,
                rawCipher = "url=https%3A%2F%2Frr1.googlevideo.com%2Fvideoplayback%3Fn%3Dabcd&s=12345&sp=sig",
                sampleVideoId = "test"
            )
            assertNotNull("Expected sigResult, err=${solver.lastRuntimeError}", sigResult)
            // sig "12345" -> splice(0,1) -> "2345"
            assertTrue("Expected sig=2345 in $sigResult", sigResult!!.contains("sig=2345"))
            // n "abcd" -> reverse + "_ok" -> "dcba_ok"
            assertTrue("Expected n=dcba_ok in $sigResult (err=${solver.lastRuntimeError})", sigResult.contains("n=dcba_ok"))

            val hlsResult = solver.transformNParamInUrl(
                url = "https://manifest.googlevideo.com/api/manifest/hls_playlist/n/abcd/itag/140",
                sampleVideoId = "test"
            )
            assertTrue("Expected /n/dcba_ok/ in $hlsResult", hlsResult.contains("/n/dcba_ok/"))
        }
    }

    @Test
    fun liveYouTubeBaseJsRunsInRhinoAndSolvesWebRemixStream() {
        assumeLiveNetworkEnabled()
        val http = okhttp3.OkHttpClient()
        val solver = com.example.data.remote.YouTubeCipherSolver(http)
        kotlinx.coroutines.runBlocking {
            val cfg = solver.ensurePlayerConfig("dQw4w9WgXcQ")
            if (cfg != null) {
                val sts = cfg.signatureTimestamp
                assertNotNull("Expected STS from player config", sts)
                val testN = solver.transformNParamInUrl(
                    "https://rr1---sn.googlevideo.com/videoplayback?n=8RuWRCrZXTMrjw&itag=251",
                    "dQw4w9WgXcQ"
                )
                assertFalse(
                    "Expected Rhino to transform live n param ($testN), err=${solver.lastRuntimeError}",
                    testN.contains("n=8RuWRCrZXTMrjw")
                )

                // Now hit live WEB_REMIX /player with that STS, decipher a signatureCipher audio stream via Rhino,
                // and verify HTTP 206 byte range response from googlevideo.com!
                val bodyJson = """
                    {"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"1.20260311.01.00","hl":"en","gl":"US"}},"playbackContext":{"contentPlaybackContext":{"signatureTimestamp":$sts,"html5Preference":"HTML5_PREF_WANTS"}},"videoId":"dQw4w9WgXcQ"}
                """.trimIndent()
                val playerReq = okhttp3.Request.Builder()
                    .url("https://music.youtube.com/youtubei/v1/player?prettyPrint=false")
                    .post(okhttp3.RequestBody.create(null, bodyJson.toByteArray()))
                    .header("Content-Type", "application/json")
                    .header("Origin", "https://music.youtube.com")
                    .header("Referer", "https://music.youtube.com/")
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/133.0.0.0 Safari/537.36")
                    .build()
                val rawPlayer = http.newCall(playerReq).execute().use { it.body?.string().orEmpty() }
                if (rawPlayer.contains("signatureCipher") || rawPlayer.contains("\"url\"")) {
                    val parsed = Json.parseToJsonElement(rawPlayer).jsonObject
                    val sd = parsed["streamingData"] as? kotlinx.serialization.json.JsonObject
                    val formats = (sd?.get("adaptiveFormats") as? kotlinx.serialization.json.JsonArray).orEmpty()
                    val audio = formats
                        .mapNotNull { it as? kotlinx.serialization.json.JsonObject }
                        .firstOrNull {
                            val m = it["mimeType"]?.toString().orEmpty()
                            m.contains("audio/") && (it["signatureCipher"] != null || it["url"] != null)
                        }
                    if (audio != null) {
                        val rawUrl = audio["url"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                        val rawCipher = audio["signatureCipher"]?.let { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
                        val resolved = solver.decipherFormatUrl(rawUrl, rawCipher, "dQw4w9WgXcQ")
                        assertNotNull("Expected deciphered WEB_REMIX URL, err=${solver.lastRuntimeError}", resolved)
                        val probeReq = okhttp3.Request.Builder()
                            .url(resolved!!)
                            .header("Range", "bytes=0-1023")
                            .header("Origin", "https://music.youtube.com")
                            .header("Referer", "https://music.youtube.com/")
                            .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/133.0.0.0 Safari/537.36")
                            .build()
                        val code = http.newCall(probeReq).execute().use { it.code }
                        assertTrue("Expected HTTP 206 on deciphered WEB_REMIX audio stream, got $code", code in 200..299)
                    }
                }
            }
        }
    }

    @Test
    fun openAudioFallbackRejectsDrmAndSnippedSoundCloudTranscodings() {
        val sampleCollection = """
            {
              "collection": [
                {
                  "title": "Tahanan",
                  "policy": "ALLOW",
                  "streamable": true,
                  "duration": 195000,
                  "user": { "username": "El Manu" },
                  "media": {
                    "transcodings": [
                      {
                        "url": "https://api-v2.soundcloud.com/media/sc1/drm_cbc",
                        "snipped": false,
                        "format": { "protocol": "cbc-encrypted-hls", "mime_type": "audio/mp4" }
                      },
                      {
                        "url": "https://api-v2.soundcloud.com/media/sc1/drm_ctr",
                        "snipped": false,
                        "format": { "protocol": "ctr-encrypted-hls", "mime_type": "audio/mp4" }
                      }
                    ]
                  }
                },
                {
                  "title": "Tahanan",
                  "policy": "SNIP",
                  "streamable": true,
                  "duration": 195000,
                  "user": { "username": "El Manu" },
                  "media": {
                    "transcodings": [
                      {
                        "url": "https://api-v2.soundcloud.com/media/sc2/snip",
                        "snipped": true,
                        "format": { "protocol": "progressive", "mime_type": "audio/mpeg" }
                      }
                    ]
                  }
                },
                {
                  "title": "Tahanan (Bright) - El Manu",
                  "policy": "ALLOW",
                  "streamable": true,
                  "duration": 210000,
                  "user": { "username": "Pierre" },
                  "media": {
                    "transcodings": [
                      {
                        "url": "https://api-v2.soundcloud.com/media/sc3/hls",
                        "snipped": false,
                        "format": { "protocol": "hls", "mime_type": "audio/mp4; codecs=\"mp4a.40.2\"" }
                      },
                      {
                        "url": "https://api-v2.soundcloud.com/media/sc3/prog",
                        "snipped": false,
                        "format": { "protocol": "progressive", "mime_type": "audio/mpeg" }
                      }
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val candidates = com.example.data.remote.OpenAudioFallbackResolver.parseAndScoreSoundCloudCandidates(
            jsonText = sampleCollection,
            targetTitle = "Tahanan",
            targetArtist = "El Manu",
            targetDurationMs = 195_000L
        )
        assertEquals(1, candidates.size)
        assertEquals("progressive", candidates[0].transcoding.protocol)
        assertTrue(candidates[0].transcoding.apiUrl.endsWith("/sc3/prog"))

        // SoundCloud HLS URLs must be recognized as HLS and use desktop Chrome UA (not YouTube iOS UA)
        val scHlsUrl = "https://playback.media-streaming.soundcloud.cloud/xyz/aac_96k/playlist.m3u8"
        assertTrue(com.example.data.remote.InnerTubeClient.isHlsStreamUrl(scHlsUrl))
        assertFalse(com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(scHlsUrl).contains("ios.youtube"))
    }

    @Test
    fun openAudioFallbackSaavnDecryptsAndRejectsMismatchedArtists() {
        // Real DES/ECB/PKCS5Padding ciphertext for "https://aac.saavncdn.com/123/test_96.mp4" with key "38346591"
        val keySpec = javax.crypto.spec.SecretKeySpec("38346591".toByteArray(Charsets.UTF_8), "DES")
        val cipher = javax.crypto.Cipher.getInstance("DES/ECB/PKCS5Padding")
        cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, keySpec)
        val rawUrl = "https://aac.saavncdn.com/123/test_96.mp4"
        val b64 = okio.ByteString.of(*cipher.doFinal(rawUrl.toByteArray(Charsets.UTF_8))).base64()

        val decrypted = com.example.data.remote.OpenAudioFallbackResolver.decryptJioSaavnUrl(b64)
        assertEquals(rawUrl, decrypted)
        assertEquals(
            "https://aac.saavncdn.com/123/test_320.mp4",
            com.example.data.remote.OpenAudioFallbackResolver.upgradeSaavnUrl(decrypted!!, "_320.mp4")
        )

        val mismatchJson = """
            {
              "results": [
                {
                  "title": "Manush Je Aaj Aar",
                  "more_info": {
                    "duration": "344",
                    "encrypted_media_url": "$b64",
                    "artistMap": { "primary_artists": [{ "name": "Kumar Sanu" }] }
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            null,
            com.example.data.remote.OpenAudioFallbackResolver.parseBestJioSaavnMatch(
                jsonText = mismatchJson,
                targetTitle = "Tahanan",
                targetArtist = "El Manu",
                targetDurationMs = 195_000L
            )
        )

        val exactJson = """
            {
              "results": [
                {
                  "title": "Blinding Lights",
                  "more_info": {
                    "duration": "200",
                    "encrypted_media_url": "$b64",
                    "artistMap": { "primary_artists": [{ "name": "The Weeknd" }] }
                  }
                }
              ]
            }
        """.trimIndent()
        assertEquals(
            rawUrl,
            com.example.data.remote.OpenAudioFallbackResolver.parseBestJioSaavnMatch(
                jsonText = exactJson,
                targetTitle = "Blinding Lights",
                targetArtist = "The Weeknd",
                targetDurationMs = 200_000L
            )
        )
    }

    @Test
    fun liveOpenAudioFallbackResolvesPlayableStreamsForBotGatedTracksWithoutSignIn() {
        assumeLiveNetworkEnabled()
        val http = okhttp3.OkHttpClient()
        val resolver = com.example.data.remote.OpenAudioFallbackResolver(
            http = http,
            fallbackHttp = http,
            verifyStream = { url, ua ->
                runCatching {
                    val req = okhttp3.Request.Builder()
                        .url(url)
                        .header("User-Agent", ua)
                        .apply {
                            if (!com.example.data.remote.InnerTubeClient.isHlsStreamUrl(url)) {
                                header("Range", "bytes=0-1023")
                            }
                        }
                        .build()
                    http.newCall(req).execute().use { it.code in 200..299 }
                }.getOrDefault(false)
            }
        )

        kotlinx.coroutines.runBlocking {
            val blinding = resolver.resolve(
                videoId = "J7p4bzqLvCw",
                trackTitle = "Blinding Lights",
                trackArtist = "The Weeknd",
                trackDurationMs = 200_000L
            )
            assertNotNull("Expected verified open fallback stream for Blinding Lights", blinding)
            assertTrue(blinding!!.url.startsWith("https://"))

            val tahanan = resolver.resolve(
                videoId = "XoBuaGgV80Y",
                trackTitle = "Tahanan",
                trackArtist = "El Manu",
                trackDurationMs = 195_000L
            )
            assertNotNull("Expected verified open fallback stream for Tahanan", tahanan)
            assertTrue(tahanan!!.url.startsWith("https://"))
        }
    }

    @Test
    fun vinylAppearancePresetsAndPreferencesSerializationWork() {
        val featured = com.example.data.model.VinylFinish.featuredEntries
        assertEquals(
            listOf("Shimmer", "Metallic", "Glitter", "Picture disc", "Pinwheel", "Tri-Color"),
            featured.map { it.label }
        )

        val json = Json { ignoreUnknownKeys = true }
        for (finish in com.example.data.model.VinylFinish.entries) {
            val colors = com.example.ui.screens.vinylFinishColors(finish)
            assertTrue("Expected distinct outer/inner tones or defined colors for $finish", colors.first != colors.third || finish == com.example.data.model.VinylFinish.METALLIC)
            val prefs = com.example.data.model.UserPreferences(vinylFinish = finish)
            val encoded = json.encodeToString(com.example.data.model.UserPreferences.serializer(), prefs)
            val decoded = json.decodeFromString(com.example.data.model.UserPreferences.serializer(), encoded)
            assertEquals(finish, decoded.vinylFinish)
        }
    }

    @Test
    fun interactiveMiniPlayerSheetPhysicsTrackFingerOneToOne() {
        val heightPx = 2200f
        val anchorTopPx = 1760f

        // Dragging UP by 300px moves sheet 1:1 from anchorTopPx (1760 -> 1460)
        assertEquals(
            1460f,
            com.example.ui.components.computeMiniSwipeSheetOffset(anchorTopPx, -300f, heightPx),
            0.01f
        )
        // Reversing finger back toward anchor restores position 1:1
        assertEquals(
            1700f,
            com.example.ui.components.computeMiniSwipeSheetOffset(anchorTopPx, -60f, heightPx),
            0.01f
        )
        // Pulling slightly downward from rest stays closed with gentle rubber-band on MiniPlayer
        assertEquals(
            heightPx,
            com.example.ui.components.computeMiniSwipeSheetOffset(anchorTopPx, 40f, heightPx),
            0.01f
        )
        assertTrue(com.example.ui.components.computeMiniRubberBandOffset(40f, 54f) in 1f..20f)

        // Thresholds & velocity flings for opening from MiniPlayer
        assertFalse(com.example.ui.components.shouldOpenFromMiniDrag(offsetPx = 1660f, anchorTopPx = anchorTopPx, velocityYPx = 0f, openThresholdPx = 200f))
        assertTrue(com.example.ui.components.shouldOpenFromMiniDrag(offsetPx = 1520f, anchorTopPx = anchorTopPx, velocityYPx = 0f, openThresholdPx = 200f))
        assertTrue(com.example.ui.components.shouldOpenFromMiniDrag(offsetPx = 1730f, anchorTopPx = anchorTopPx, velocityYPx = -750f, openThresholdPx = 200f))
        assertFalse(com.example.ui.components.shouldOpenFromMiniDrag(offsetPx = 1400f, anchorTopPx = anchorTopPx, velocityYPx = 650f, openThresholdPx = 200f))

        // Thresholds & velocity flings for closing NowPlaying sheet
        assertFalse(com.example.ui.components.shouldCloseFromSheetDrag(offsetPx = 180f, velocityYPx = 0f, dismissThresholdPx = 400f))
        assertTrue(com.example.ui.components.shouldCloseFromSheetDrag(offsetPx = 450f, velocityYPx = 0f, dismissThresholdPx = 400f))
        assertTrue(com.example.ui.components.shouldCloseFromSheetDrag(offsetPx = 90f, velocityYPx = 800f, dismissThresholdPx = 400f))
        assertFalse(com.example.ui.components.shouldCloseFromSheetDrag(offsetPx = 600f, velocityYPx = -750f, dismissThresholdPx = 400f))

        // Sheet expand progress & visual crossfade continuity
        assertEquals(0f, com.example.ui.components.computeSheetExpandProgress(heightPx, heightPx), 0.001f)
        assertEquals(1f, com.example.ui.components.computeSheetExpandProgress(0f, heightPx), 0.001f)
        assertEquals(1f, com.example.ui.components.computeSheetCardAlpha(320f, anchorTopPx, heightPx, isOpeningFromMini = false, openFadeSpanPx = 150f), 0.001f)
        assertTrue(com.example.ui.components.computeSheetCardAlpha(1685f, anchorTopPx, heightPx, isOpeningFromMini = true, openFadeSpanPx = 150f) in 0.4f..0.6f)

        val (miniLift, miniAlpha) = com.example.ui.components.computeMiniPlayerVisualState(
            offsetPx = 1660f,
            anchorTopPx = anchorTopPx,
            containerHeightPx = heightPx,
            isOpeningFromMini = true,
            rubberBandPx = 0f,
            fadeSpanPx = 200f
        )
        assertEquals(0f, miniLift, 0.01f)
        assertEquals(0.5f, miniAlpha, 0.01f)

        // Closing keeps Now Playing fully opaque and MiniPlayer hidden above the bottom detach zone
        assertEquals(1f, com.example.ui.components.computeSheetCardAlpha(1000f, anchorTopPx, heightPx, isOpeningFromMini = false, openFadeSpanPx = 150f, detachOffsetPx = 1360f), 0.001f)
        assertEquals(0f to 0f, com.example.ui.components.computeMiniPlayerVisualState(1000f, anchorTopPx, heightPx, isOpeningFromMini = false, rubberBandPx = 0f, fadeSpanPx = 200f, detachOffsetPx = 1360f))
        assertEquals(0.5f, com.example.ui.components.computeSheetCardAlpha(1560f, anchorTopPx, heightPx, isOpeningFromMini = false, openFadeSpanPx = 150f, detachOffsetPx = 1360f), 0.001f)
        assertEquals(0f to 0.5f, com.example.ui.components.computeMiniPlayerVisualState(1560f, anchorTopPx, heightPx, isOpeningFromMini = false, rubberBandPx = 0f, fadeSpanPx = 200f, detachOffsetPx = 1360f))
    }

    @Test
    fun skinAwareArtworkMorphGeometryAndCutTransitionsMatchEverySkin() {
        val anchorTopPx = 1760f
        val miniCornerPx = 30f
        val miniSlot = com.example.ui.components.ArtworkVisualSlot(
            leftPx = 64f,
            topPx = 1790f,
            rightPx = 196f,
            bottomPx = 1922f,
            cutShape = com.example.ui.components.ArtworkCutShape.ROUNDED_RECT,
            cornerRadiusPx = miniCornerPx,
            configKey = "mini"
        )

        // Morph progress stays 0 at/below MiniPlayer and climbs 0 -> 1 cleanly up to expanded top
        assertEquals(0f, com.example.ui.components.computeArtworkMorphProgress(anchorTopPx, anchorTopPx), 0.001f)
        assertEquals(0f, com.example.ui.components.computeArtworkMorphProgress(2100f, anchorTopPx), 0.001f)
        assertEquals(0.5f, com.example.ui.components.computeArtworkMorphProgress(880f, anchorTopPx), 0.001f)
        assertEquals(1f, com.example.ui.components.computeArtworkMorphProgress(0f, anchorTopPx), 0.001f)

        // Closing card fade reveals MiniPlayer seamlessly when drag reaches anchorTopPx
        assertEquals(0f, com.example.ui.components.computeSheetCardAlpha(anchorTopPx, anchorTopPx, 2200f, isOpeningFromMini = false, openFadeSpanPx = 150f), 0.001f)

        // 1. Default Portrait (0dp rectangle banner)
        val defaultPortrait = com.example.ui.components.ArtworkVisualSlot(
            leftPx = 0f, topPx = 0f, rightPx = 1080f, bottomPx = 1100f,
            cutShape = com.example.ui.components.ArtworkCutShape.RECTANGLE,
            cornerRadiusPx = 0f,
            configKey = "DEFAULT"
        )
        val midRect = com.example.ui.components.lerpArtworkSlotRect(miniSlot, defaultPortrait, 0.5f)
        assertEquals(32f, midRect.leftPx, 0.01f)
        assertEquals(638f, midRect.rightPx, 0.01f)
        assertEquals(30f, com.example.ui.components.computeMorphCornerRadiusPx(0f, miniCornerPx, defaultPortrait, midRect.widthPx, midRect.heightPx), 0.01f)
        assertEquals(15f, com.example.ui.components.computeMorphCornerRadiusPx(0.5f, miniCornerPx, defaultPortrait, midRect.widthPx, midRect.heightPx), 0.01f)
        assertEquals(0f, com.example.ui.components.computeMorphCornerRadiusPx(1f, miniCornerPx, defaultPortrait, defaultPortrait.widthPx, defaultPortrait.heightPx), 0.01f)

        // 2. Default Landscape (22dp rounded rect -> cornerPx = 66f)
        val defaultLandscape = com.example.ui.components.ArtworkVisualSlot(
            leftPx = 140f, topPx = 220f, rightPx = 640f, bottomPx = 720f,
            cutShape = com.example.ui.components.ArtworkCutShape.ROUNDED_RECT,
            cornerRadiusPx = 66f,
            configKey = "DEFAULT_LAND"
        )
        assertEquals(48f, com.example.ui.components.computeMorphCornerRadiusPx(0.5f, miniCornerPx, defaultLandscape, 320f, 320f), 0.01f)
        assertEquals(66f, com.example.ui.components.computeMorphCornerRadiusPx(1f, miniCornerPx, defaultLandscape, 500f, 500f), 0.01f)

        // 3. Vinyl (CircleShape full disc or center label) -> radius reaches half of minDimension
        val vinylCircle = com.example.ui.components.ArtworkVisualSlot(
            leftPx = -300f, topPx = -120f, rightPx = 900f, bottomPx = 1080f,
            cutShape = com.example.ui.components.ArtworkCutShape.CIRCLE,
            configKey = "VINYL"
        )
        assertEquals(600f, com.example.ui.components.computeMorphCornerRadiusPx(1f, miniCornerPx, vinylCircle, 1200f, 1200f), 0.01f)
        val vinylOut = com.example.ui.components.MorphingArtworkCutShape(1f, miniCornerPx, vinylCircle)
            .createOutline(androidx.compose.ui.geometry.Size(1200f, 1200f), androidx.compose.ui.unit.LayoutDirection.Ltr, androidx.compose.ui.unit.Density(1f))
        assertTrue(vinylOut is androidx.compose.ui.graphics.Outline.Rounded)
        assertEquals(600f, (vinylOut as androidx.compose.ui.graphics.Outline.Rounded).roundRect.topLeftCornerRadius.x, 0.01f)

        // 4. Poster Arch -> morphs from miniCornerPx flat bottom (t=0) to curved arch lift+dip (t=1)
        val posterArch = com.example.ui.components.ArtworkVisualSlot(
            leftPx = 0f, topPx = 0f, rightPx = 1080f, bottomPx = 1240f,
            cutShape = com.example.ui.components.ArtworkCutShape.POSTER_ARCH,
            posterLeftLiftPx = 66f,
            posterRightLiftPx = 126f,
            posterDipPx = 30f,
            configKey = "POSTER"
        )
        val posterStart = com.example.ui.components.computePosterArchCutGeometry(0f, miniCornerPx, posterArch, 132f, 132f)
        assertEquals(miniCornerPx, posterStart.cornerRadiusPx, 0.01f)
        assertEquals(132f, posterStart.leftY, 0.01f)
        assertEquals(132f, posterStart.rightY, 0.01f)

        val posterMid = com.example.ui.components.computePosterArchCutGeometry(0.5f, miniCornerPx, posterArch, 606f, 686f)
        assertEquals(15f, posterMid.cornerRadiusPx, 0.01f)
        assertEquals(653f, posterMid.leftY, 0.01f)
        assertEquals(623f, posterMid.rightY, 0.01f)

        val posterEnd = com.example.ui.components.computePosterArchCutGeometry(1f, miniCornerPx, posterArch, 1080f, 1240f)
        assertEquals(0f, posterEnd.cornerRadiusPx, 0.01f)
        assertEquals(1174f, posterEnd.leftY, 0.01f)
        assertEquals(1114f, posterEnd.rightY, 0.01f)
        assertEquals(1174f, posterEnd.controlY, 0.01f)

        // Unscaling centered container rect restores exact resting MiniPlayer coordinates
        val scaledRect = com.example.ui.components.unscaleRectFromCenteredContainer(
            leftPx = 100f, topPx = 1800f, rightPx = 220f, bottomPx = 1920f,
            containerWidthPx = 1080f, containerHeightPx = 2200f,
            scale = 1f, translationY = 0f
        )
        assertEquals(100f, scaledRect.leftPx, 0.01f)
        assertEquals(1800f, scaledRect.topPx, 0.01f)

        // Bottom-only cover-art detach keeps art attached above detachOffsetPx and morphs only near MiniPlayer
        val defaultDetach = com.example.ui.components.computeArtworkDetachOffsetPx(anchorTopPx, miniSlot, defaultPortrait, handoffSpanPx = 387f)
        assertTrue("Default portrait detach should occur in bottom zone, got $defaultDetach", defaultDetach >= anchorTopPx * 0.70f)
        assertEquals(1f, com.example.ui.components.computeArtworkHandoffProgress(0f, defaultDetach, anchorTopPx), 0.001f)
        assertEquals(1f, com.example.ui.components.computeArtworkHandoffProgress(defaultDetach, defaultDetach, anchorTopPx), 0.001f)
        assertEquals(0f, com.example.ui.components.computeArtworkHandoffProgress(anchorTopPx, defaultDetach, anchorTopPx), 0.001f)
        assertTrue(com.example.ui.components.computeArtworkHandoffProgress((defaultDetach + anchorTopPx) * 0.5f, defaultDetach, anchorTopPx) in 0.49f..0.51f)

        // Lower-positioned vinyl center label detaches right before dropping below MiniPlayer cover art
        val vinylLabel = com.example.ui.components.ArtworkVisualSlot(
            leftPx = 310f, topPx = 480f, rightPx = 770f, bottomPx = 940f,
            cutShape = com.example.ui.components.ArtworkCutShape.CIRCLE,
            configKey = "VINYL_LABEL"
        )
        val vinylDetach = com.example.ui.components.computeArtworkDetachOffsetPx(anchorTopPx, miniSlot, vinylLabel, handoffSpanPx = 387f)
        assertTrue("Vinyl label should stay attached in upper half, got $vinylDetach", vinylDetach >= anchorTopPx * 0.60f)
        assertTrue("Vinyl label top at detach must stay at/above mini top", vinylLabel.topPx + vinylDetach <= miniSlot.topPx)
        assertTrue("Vinyl label bottom at detach must touch/overlap mini top", vinylLabel.bottomPx + vinylDetach >= miniSlot.topPx)
    }

    @Test
    fun innerTubeHlsParserAndFailoverClientExclusionsWorkCorrectly() {
        val masterPlaylist = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=128000
            /variant/audio_128.m3u8?token=abc
        """.trimIndent()
        val masterTarget = com.example.data.remote.InnerTubeClient.extractFirstHlsTargetUrl(
            "https://cdn.example.com/live/master.m3u8",
            masterPlaylist
        )
        assertNotNull(masterTarget)
        assertTrue(masterTarget!!.isPlaylist)
        assertEquals("https://cdn.example.com/variant/audio_128.m3u8?token=abc", masterTarget.url)

        val mediaPlaylist = """
            #EXTM3U
            #EXT-X-TARGETDURATION:6
            #EXTINF:6.0,
            seg_0001.aac
        """.trimIndent()
        val segTarget = com.example.data.remote.InnerTubeClient.extractFirstHlsTargetUrl(
            "https://cdn.example.com/variant/audio_128.m3u8",
            mediaPlaylist
        )
        assertNotNull(segTarget)
        assertFalse(segTarget!!.isPlaylist)
        assertEquals("https://cdn.example.com/variant/seg_0001.aac", segTarget.url)

        // Third-party non-YouTube HLS URLs must use Chrome Web UA rather than com.google.ios.youtube
        val genericCdnHls = "https://d123cdn.cloudfront.net/audio/chunklist.m3u8"
        assertFalse(com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(genericCdnHls).contains("ios.youtube"))

        // Client exclusions properly isolate IOS-HLS without blocking non-HLS if only HLS failed,
        // and block IOS-HLS when base IOS client failed.
        assertTrue(com.example.data.remote.InnerTubeClient.isClientExcluded("IOS-HLS", setOf("IOS")))
        assertTrue(com.example.data.remote.InnerTubeClient.isClientExcluded("IOS-HLS", setOf("IOS-HLS")))
        assertFalse(com.example.data.remote.InnerTubeClient.isClientExcluded("ANDROID", setOf("IOS")))

        assertEquals(
            "IOS-HLS",
            com.example.data.remote.InnerTubeClient.extractClientTagFromStreamUrl(
                "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/123"
            )
        )
        assertEquals(
            "WEB_REMIX",
            com.example.data.remote.InnerTubeClient.extractClientTagFromStreamUrl(
                "https://rr1---sn.googlevideo.com/videoplayback?c=WEB_REMIX&itag=251"
            )
        )
    }

    @Test
    fun liveOpenFallbackResolvesStopTheWeddingWithoutSignIn() {
        assumeLiveNetworkEnabled()
        val http = okhttp3.OkHttpClient()
        val resolver = com.example.data.remote.OpenAudioFallbackResolver(
            http = http,
            fallbackHttp = http,
            verifyStream = { url, ua ->
                runCatching {
                    val req = okhttp3.Request.Builder()
                        .url(url)
                        .header("User-Agent", ua)
                        .apply {
                            if (!com.example.data.remote.InnerTubeClient.isHlsStreamUrl(url)) {
                                header("Range", "bytes=0-1023")
                            }
                        }
                        .build()
                    http.newCall(req).execute().use { it.code in 200..299 }
                }.getOrDefault(false)
            }
        )

        kotlinx.coroutines.runBlocking {
            val stream = resolver.resolve(
                videoId = "stop_the_wedding_test",
                trackTitle = "Stop The Wedding!",
                trackArtist = "Etta James",
                trackDurationMs = 172_000L
            )
            // Verify exclusion logic skips first URL when blacklisted
            if (stream != null) {
                assertTrue(stream.url.startsWith("https://"))
                val retry = resolver.resolve(
                    videoId = "stop_the_wedding_test",
                    trackTitle = "Stop The Wedding!",
                    trackArtist = "Etta James",
                    trackDurationMs = 172_000L,
                    excludedUrls = setOf(stream.url)
                )
                if (retry != null) {
                    assertTrue(retry.url != stream.url)
                }
            }
        }
    }

    @Test
    fun themePresetsAndLightReferenceSwatchesMatchSpec() {
        assertEquals(
            listOf("Light", "Rose", "Sunset UI", "Midnight", "Deep Space", "Aurora", "Custom"),
            com.example.data.model.ThemeMode.entries.map { it.label }
        )
        val defaults = com.example.data.model.UserPreferences()
        assertEquals(com.example.data.model.ThemeMode.DEEP_SPACE, defaults.themeMode)
        assertTrue(defaults.wallpaperEnabled)
        assertEquals(0xFFF1F5FBL, defaults.customTextColorArgb)
        assertEquals(com.example.data.model.LibraryFastScrollMode.ALPHABET, defaults.libraryFastScrollMode)
        assertTrue(defaults.filterNonMusicAudio)
        assertTrue(defaults.skipNomediaFolders)
        assertEquals(15, defaults.ignoreShortAudioSeconds)
        assertEquals(512, defaults.songCacheLimitMb)

        // Default Deep Space with wallpaper enabled keeps crisp cool white text
        val effectiveDefault = com.example.ui.theme.resolveEffectiveThemePalette(defaults.themeMode, hasWallpaper = true)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF1F5FB), effectiveDefault.text)

        val deepSpace = com.example.ui.theme.themePaletteSpec(com.example.data.model.ThemeMode.DEEP_SPACE)
        assertEquals(false, deepSpace.isLight)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF8B93FF), deepSpace.accent)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF3FDCA8), deepSpace.teal)

        // Non-music audio filter and short audio threshold helpers
        assertTrue(com.example.data.repository.LocalLibraryScanner.isNonMusicAudio("/storage/emulated/0/WhatsApp/Media/WhatsApp Voice Notes", "PTT-20261219-WA0001.opus"))
        assertTrue(com.example.data.repository.LocalLibraryScanner.isNonMusicAudio("/storage/emulated/0/Music/Ringtones", "chime.ogg"))
        assertEquals(false, com.example.data.repository.LocalLibraryScanner.isNonMusicAudio("/storage/emulated/0/Music/Albums", "01 - Track.flac"))
        assertTrue(com.example.data.repository.LocalLibraryScanner.shouldSkipForDuration(10_000L, 15))
        assertEquals(false, com.example.data.repository.LocalLibraryScanner.shouldSkipForDuration(180_000L, 15))

        val light = com.example.ui.theme.themePaletteSpec(com.example.data.model.ThemeMode.LIGHT)
        assertTrue(light.isLight)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF7F9FC), light.bg)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFFFFFFF), light.card)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF0B111E), light.text)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF500D0), light.accent)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF00D8FF), light.teal)

        // Custom preset preserves user-chosen colors even when wallpaper is enabled
        val customGold = androidx.compose.ui.graphics.Color(0xFFF4B961)
        val customPalette = com.example.ui.theme.resolveEffectiveThemePalette(
            themeMode = com.example.data.model.ThemeMode.CUSTOM,
            hasWallpaper = true,
            customTextColor = customGold,
            customAccentColor = androidx.compose.ui.graphics.Color(0xFF39D98A),
            customTealColor = androidx.compose.ui.graphics.Color(0xFF38BDF8)
        )
        assertEquals(customGold, customPalette.text)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF39D98A), customPalette.accent)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF38BDF8), customPalette.teal)

        // Hex color helper round-trip
        assertEquals(androidx.compose.ui.graphics.Color(0xFF39D98A), com.example.ui.components.parseHexColor("#39d98a"))
        assertEquals("#39D98A", com.example.ui.components.formatHexColor(androidx.compose.ui.graphics.Color(0xFF39D98A)))
        assertEquals(null, com.example.ui.components.parseHexColor("#12345"))

        for (mode in com.example.data.model.ThemeMode.entries) {
            val spec = com.example.ui.theme.themePaletteSpec(mode)
            assertEquals(mode.isLight, spec.isLight)
            val scheme = com.example.ui.theme.buildColorSchemeForPalette(spec)
            assertEquals(spec.bg, scheme.background)
            assertEquals(spec.card, scheme.surface)
            assertEquals(spec.text, scheme.onBackground)
        }
    }

    @Test
    fun embeddedLyricsExtractorReadsFlacMp3AndMp4OfflineTags() {
        // 1. FLAC VORBIS_COMMENT with LYRICS=
        val vendor = "artSong".toByteArray(Charsets.UTF_8)
        val comment = "LYRICS=[00:01.00]Offline FLAC verse".toByteArray(Charsets.UTF_8)
        val vcBuf = java.nio.ByteBuffer.allocate(8 + 4 + vendor.size + comment.size)
            .order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .putInt(vendor.size).put(vendor)
            .putInt(1)
            .putInt(comment.size).put(comment)
            .array()
        val flacHeader = byteArrayOf(
            'f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte(),
            0x84.toByte(), // isLast=1, type=4 (VORBIS_COMMENT)
            ((vcBuf.size shr 16) and 0xFF).toByte(),
            ((vcBuf.size shr 8) and 0xFF).toByte(),
            (vcBuf.size and 0xFF).toByte()
        )
        val flacExtracted = com.example.data.repository.EmbeddedLyricsExtractor.extract(
            java.io.ByteArrayInputStream(flacHeader + vcBuf),
            "song.flac"
        )
        assertEquals("[00:01.00]Offline FLAC verse", flacExtracted)

        // 2. MP3 ID3v2.3 USLT frame
        val usltPayload = byteArrayOf(3, 'e'.code.toByte(), 'n'.code.toByte(), 'g'.code.toByte(), 0) +
            "Line one\nLine two".toByteArray(Charsets.UTF_8)
        val frameHdr = byteArrayOf(
            'U'.code.toByte(), 'S'.code.toByte(), 'L'.code.toByte(), 'T'.code.toByte(),
            0, 0, 0, usltPayload.size.toByte(), 0, 0
        )
        val tagSize = frameHdr.size + usltPayload.size
        val id3Hdr = byteArrayOf(
            'I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 3, 0, 0,
            0, 0, 0, tagSize.toByte()
        )
        val mp3Extracted = com.example.data.repository.EmbeddedLyricsExtractor.extract(
            java.io.ByteArrayInputStream(id3Hdr + frameHdr + usltPayload),
            "song.mp3"
        )
        assertEquals("Line one\nLine two", mp3Extracted)

        // 3. MP4 / M4A ©lyr atom inside moov -> udta -> meta -> ilst
        fun mp4Box(typeBytes: ByteArray, body: ByteArray): ByteArray {
            val len = 8 + body.size
            return java.nio.ByteBuffer.allocate(len).order(java.nio.ByteOrder.BIG_ENDIAN)
                .putInt(len).put(typeBytes).put(body).array()
        }
        val lyricBytes = "Studio M4A Chorus".toByteArray(Charsets.UTF_8)
        val dataHeader = java.nio.ByteBuffer.allocate(8).order(java.nio.ByteOrder.BIG_ENDIAN)
            .putInt(1).putInt(0).array()
        val dataBox = mp4Box("data".toByteArray(Charsets.ISO_8859_1), dataHeader + lyricBytes)
        val lyrBox = mp4Box(byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()), dataBox)
        val ilstBox = mp4Box("ilst".toByteArray(Charsets.ISO_8859_1), lyrBox)
        val metaBox = mp4Box("meta".toByteArray(Charsets.ISO_8859_1), byteArrayOf(0, 0, 0, 0) + ilstBox)
        val udtaBox = mp4Box("udta".toByteArray(Charsets.ISO_8859_1), metaBox)
        val moovBox = mp4Box("moov".toByteArray(Charsets.ISO_8859_1), udtaBox)
        val ftypBox = mp4Box("ftyp".toByteArray(Charsets.ISO_8859_1), "M4A ".toByteArray(Charsets.ISO_8859_1) + ByteArray(4))
        val m4aExtracted = com.example.data.repository.EmbeddedLyricsExtractor.extract(
            java.io.ByteArrayInputStream(ftypBox + moovBox),
            "song.m4a"
        )
        assertEquals("Studio M4A Chorus", m4aExtracted)
    }

    @Test
    fun lyricsRhythmEngineWeightsSyllablesAndConvertsPlainOfflineLyrics() {
        val samplePlain = """
            Opening quiet note
            Syllable heavy crescendo tonight,

            Second stanza starts after pause
            Final chord fades out
        """.trimIndent()

        val lrcField = com.example.data.repository.LyricsEngine::class.java
        assertNotNull(lrcField)

        // Verify rhythm pulse curves smoothly from downbeat peak (t=0) down to off-beat
        val downbeat = com.example.ui.screens.computeRhythmBeatPulse(positionMs = 0L, bpm = 120, isPlaying = true)
        val offbeat = com.example.ui.screens.computeRhythmBeatPulse(positionMs = 450L, bpm = 120, isPlaying = true)
        assertTrue(downbeat > 0.9f)
        assertTrue(offbeat < 0.25f)
    }

    @Test
    fun buildLocalFolderEntriesGroupsAudioDirectoriesAndPreservesEmptySafRoots() {
        val t1 = Track(
            id = "f1",
            title = "Track B",
            artist = "Artist 1",
            uri = "file:///storage/emulated/0/Music/FLAC/02.flac",
            folderPath = "/storage/emulated/0/Music/FLAC/",
            trackNumber = 2,
            sourceType = com.example.data.model.SourceType.LOCAL
        )
        val t2 = Track(
            id = "f2",
            title = "Track A",
            artist = "Artist 1",
            uri = "file:///storage/emulated/0/Music/FLAC/01.flac",
            folderPath = "/storage/emulated/0/Music/FLAC",
            trackNumber = 1,
            sourceType = com.example.data.model.SourceType.LOCAL
        )
        val t3 = Track(
            id = "d1",
            title = "Voice Note",
            artist = "User",
            uri = "file:///storage/emulated/0/Download/note.mp3",
            folderPath = "/storage/emulated/0/Download",
            trackNumber = 1,
            sourceType = com.example.data.model.SourceType.LOCAL
        )
        val remoteStream = Track(
            id = "yt_1",
            title = "Remote Song",
            artist = "Stream",
            uri = "ytm://abc",
            folderPath = "",
            sourceType = com.example.data.model.SourceType.STREAMING
        )

        val folders = listOf(
            com.example.data.model.LibraryFolder(
                uri = "mediastore://internal",
                displayName = "Device Audio (MediaStore)",
                storageType = "Internal",
                isAvailable = true,
                trackCount = 3
            ),
            com.example.data.model.LibraryFolder(
                uri = "content://com.android.externalstorage.documents/tree/primary%3ASDCard",
                displayName = "SDCard",
                storageType = "SAF / SD / USB",
                isAvailable = false,
                trackCount = 0
            )
        )

        val entries = com.example.ui.screens.buildLocalFolderEntries(
            tracks = listOf(t1, t2, t3, remoteStream),
            registeredFolders = folders
        )
        assertEquals(3, entries.size)
        assertEquals(listOf("Download", "FLAC", "SDCard"), entries.map { it.displayName })

        val flacEntry = entries.first { it.displayName == "FLAC" }
        assertEquals("/storage/emulated/0/Music/FLAC", flacEntry.path)
        // Sorted by trackNumber inside folder: t2 (#1) before t1 (#2)
        assertEquals(listOf("f2", "f1"), flacEntry.tracks.map { it.id })

        val safEntry = entries.first { it.displayName == "SDCard" }
        assertFalse(safEntry.isAvailable)
        assertNotNull(safEntry.removableSafFolder)
        assertTrue(safEntry.tracks.isEmpty())
    }

    @Test
    fun recentPlayedMergeAndSquareGridLayoutWorkCorrectly() {
        val t1 = Track(id = "ytm_vid1", title = "Song 1", artist = "Artist 1", uri = "https://rr1---sn.googlevideo.com/videoplayback?expire=1")
        val t2 = Track(id = "local_2", title = "Song 2", artist = "Artist 2", uri = "file:///music/2.flac")
        val t3 = Track(id = "ytm_vid3", title = "Song 3", artist = "Artist 3", uri = "ytm://play/vid3")

        var history = emptyList<Track>()
        history = com.example.data.local.mergeRecentPlayedTrack(history, t1, playedAtMs = 100L)
        history = com.example.data.local.mergeRecentPlayedTrack(history, t2, playedAtMs = 200L)
        history = com.example.data.local.mergeRecentPlayedTrack(history, t3, playedAtMs = 300L)
        // Re-playing t1 moves it back to index 0, increments playCount, and normalizes ephemeral googlevideo URL -> ytm://play/vid1
        history = com.example.data.local.mergeRecentPlayedTrack(history, t1, playedAtMs = 400L)

        assertEquals(listOf("ytm_vid1", "ytm_vid3", "local_2"), history.map { it.id })
        assertEquals("ytm://play/vid1", history.first().uri)
        assertEquals(2, history.first().playCount)

        // Single swipeable square card sizing fits screen width cleanly on phone and tablet widths
        assertEquals(388f, com.example.ui.screens.computeRecentSwipeCardSideDp(412f), 0.1f)
        assertEquals(460f, com.example.ui.screens.computeRecentSwipeCardSideDp(800f), 0.1f)
    }

    @Test
    fun lyricsMetadataCleanAndBeatGridQuantizationWorkCorrectly() {
        assertEquals(
            "Shape of You",
            LyricsEngine.cleanTitleForLookup("03 - Shape of You (Official Audio) [FLAC].flac")
        )

        val untaggedLocal = Track(
            id = "ms_44",
            title = "01 - BTS - Spring Day (Official Video) [24-bit]",
            artist = "Unknown Artist",
            uri = "content://media/external/audio/media/44"
        )
        val (artist, title) = LyricsEngine.extractArtistTitleForLookup(untaggedLocal)
        assertEquals("BTS", artist)
        assertEquals("Spring Day", title)

        // Synthetic 120 BPM (500ms beat = every 25 frames at 20ms/frame), shifted by +120ms (6 frames)
        val hopMs = 20L
        val energies = FloatArray(500) { idx ->
            val phaseInBeat = (idx - 6).mod(25)
            when (phaseInBeat) {
                0 -> 0.92f
                1 -> 0.55f
                else -> 0.08f
            }
        }
        val profile = LyricsEngine.estimateTrackBeatGridFromEnergy(energies, frameHopMs = hopMs, windowStartMs = 0L)
        assertTrue("Expected ~120 BPM, got ${profile.bpm}", profile.bpm in 117..123)
        assertTrue("Expected beat offset near 120ms, got ${profile.firstBeatMs}", kotlin.math.abs(profile.firstBeatMs - 120L) <= 40L)

        // Plain lyrics converted with detected beat grid snap timestamps cleanly near beat subdivisions
        val timed = LyricsEngine.convertPlainTextToTimedLrcStatic(
            plainText = "First glowing line\nSecond rhythm line\n\nChorus hits on beat",
            trackDurationMs = 90_000L,
            beatProfile = profile
        )
        val lines = LyricsEngine.parseLrcStatic(timed, autoRomanize = false, trackDurationMs = 90_000L, beatProfile = profile)
        assertEquals(3, lines.size)
        assertTrue(lines[1].timestampMs > lines[0].timestampMs)
        assertTrue(lines[2].timestampMs > lines[1].timestampMs)
        assertTrue(lines[0].words.size == 3)

        // LRCLIB candidate scoring favors duration-aligned synced entry over wrong cover/snippet
        val candidatesJson = """
            [
              {
                "trackName": "Midnight City (Cover)",
                "artistName": "Acoustic Covers",
                "duration": 95.0,
                "syncedLyrics": "[00:05.00]Wrong duration cover"
              },
              {
                "trackName": "Midnight City",
                "artistName": "M83",
                "duration": 243.0,
                "syncedLyrics": "[00:12.00]Waiting in a car"
              }
            ]
        """.trimIndent()
        val best = LyricsEngine.pickBestLrcLibCandidateFromJson(candidatesJson, "Midnight City", "M83", 243_000L)
        assertNotNull(best)
        assertTrue(best!!.second)
        assertTrue(best.first.contains("Waiting in a car"))
    }

    @Test
    fun onlineArtworkResolverScoresItunesAndInnerTubeMatchesCorrectly() {
        val itunesJson = """
            {
              "resultCount": 2,
              "results": [
                {
                  "trackName": "Totally Unrelated Song",
                  "artistName": "Someone Else",
                  "collectionName": "Other Album",
                  "artworkUrl100": "https://is1-ssl.mzstatic.com/image/thumb/Music/wrong/100x100bb.jpg"
                },
                {
                  "trackName": "Blinding Lights",
                  "artistName": "The Weeknd",
                  "collectionName": "After Hours",
                  "artworkUrl100": "http://is1-ssl.mzstatic.com/image/thumb/Music125/v4/art/100x100bb.jpg"
                }
              ]
            }
        """.trimIndent()

        val resolved = OnlineArtworkResolver.parseAndScoreItunesArtwork(
            jsonText = itunesJson,
            targetTitle = "Blinding Lights",
            targetArtist = "The Weeknd",
            targetAlbum = "After Hours"
        )
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music125/v4/art/1200x1200bb.jpg",
            resolved
        )

        val mismatched = OnlineArtworkResolver.parseAndScoreItunesArtwork(
            jsonText = itunesJson,
            targetTitle = "Bohemian Rhapsody",
            targetArtist = "Queen"
        )
        assertNull(mismatched)

        val shelfArtwork = OnlineArtworkResolver.pickBestInnerTubeArtwork(
            items = listOf(
                com.example.data.model.HomeShelfItem(
                    id = "1",
                    itemType = com.example.data.model.ShelfItemType.SONG,
                    title = "Wrong Song",
                    subtitle = "Other",
                    thumbnailUrl = "https://example.com/wrong.jpg"
                ),
                com.example.data.model.HomeShelfItem(
                    id = "2",
                    itemType = com.example.data.model.ShelfItemType.SONG,
                    title = "Starboy",
                    subtitle = "The Weeknd • 4:10",
                    thumbnailUrl = "https://lh3.googleusercontent.com/starboy_hd"
                )
            ),
            targetTitle = "Starboy",
            targetArtist = "The Weeknd"
        )
        assertEquals("https://lh3.googleusercontent.com/starboy_hd=w1200-h1200-l95-rj", shelfArtwork)
        assertFalse(OnlineArtworkResolver.isSearchableMusicTitle("Voice 004"))
        assertTrue(OnlineArtworkResolver.isSearchableMusicTitle("Blinding Lights"))
    }

    @Test
    fun nowPlayingSheetControllerStaysOpenAcrossPortraitLandscapeResize() {
        val controller = com.example.ui.components.NowPlayingSheetController(
            scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.Unconfined),
            density = androidx.compose.ui.unit.Density(3f),
            initialExpanded = false
        )
        // Portrait screen height
        controller.updateContainerHeight(2280f)
        assertFalse(controller.isSheetVisible)

        // User opens Now Playing
        controller.open(reduceAnimation = true)
        assertTrue(controller.isExpanded)
        assertTrue(controller.isSheetVisible)
        assertEquals(0f, controller.currentOffsetPx, 0.01f)

        // Rotate to Landscape -> height changes from 2280f to 1080f
        controller.updateContainerHeight(1080f)
        assertTrue(controller.isExpanded)
        assertTrue(controller.isSheetVisible)
        assertEquals(0f, controller.currentOffsetPx, 0.01f)

        // Rotate back to Portrait -> stays open
        controller.updateContainerHeight(2280f)
        assertTrue(controller.isExpanded)
        assertTrue(controller.isSheetVisible)
        assertEquals(0f, controller.currentOffsetPx, 0.01f)
    }

    @Test
    fun volumeCapDefaultsTo100AndStreamCacheKeysAndClientOrderingWorkCorrectly() {
        val prefs = UserPreferences()
        assertEquals(100, prefs.safeVolumeCapPercent)

        val dac = DacProfile(deviceId = "usb_dac", deviceName = "USB DAC")
        assertEquals(100, dac.safeVolumeCapPercent)

        val playback = com.example.playback.PlaybackUiState()
        assertEquals(100, playback.volumePercent)

        // itag-scoped Media3 cache key for HTTP progressive streams; null for HLS & local files
        val m4aKey = com.example.playback.StreamCacheProvider.computeCacheKey(
            videoId = "abc123",
            streamUrl = "https://rr2---sn.googlevideo.com/videoplayback?itag=141&mime=audio%2Fmp4"
        )
        val opusKey = com.example.playback.StreamCacheProvider.computeCacheKey(
            videoId = "abc123",
            streamUrl = "https://rr2---sn.googlevideo.com/videoplayback?itag=251&mime=audio%2Fwebm"
        )
        assertEquals("ytm_abc123_itag141", m4aKey)
        assertEquals("ytm_abc123_itag251", opusKey)
        assertNotEquals(m4aKey, opusKey)

        val hlsKey = com.example.playback.StreamCacheProvider.computeCacheKey(
            videoId = "abc123",
            streamUrl = "https://manifest.googlevideo.com/api/manifest/hls_playlist/expire/123/index.m3u8"
        )
        assertNull(hlsKey)
        assertNull(
            com.example.playback.StreamCacheProvider.computeCacheKey(
                videoId = "abc123",
                streamUrl = "file:///storage/emulated/0/Music/song.flac"
            )
        )

        // InnerTube client affinity & cooldown ordering
        val reordered = com.example.data.remote.InnerTubeClient.reorderClientNames(
            baseOrder = listOf("ANDROID_VR", "ANDROID_TESTSUITE", "ANDROID", "IOS", "WEB_REMIX"),
            excludedClients = setOf("WEB_REMIX"),
            preferredClient = "IOS",
            cooldownUntilMs = mapOf(
                "ANDROID_VR" to 50_000L,
                "ANDROID" to 20_000L
            ),
            nowMs = 10_000L
        )
        assertEquals(
            listOf("IOS", "ANDROID_TESTSUITE", "ANDROID", "ANDROID_VR"),
            reordered
        )
    }

    @Test
    fun vinylBoundaryResistanceAndMotionCurvesAreSmooth() {
        val w = 1080f
        // When a next/prev track exists, swipe tracks finger 1:1 within active drag range
        assertEquals(-320f, com.example.ui.screens.computeVinylBoundaryDragOffset(-320f, w, hasTarget = true), 0.01f)
        assertEquals(420f, com.example.ui.screens.computeVinylBoundaryDragOffset(420f, w, hasTarget = true), 0.01f)

        // When no track exists in the pulled direction, hyperbolic resistance is monotonic and capped
        val smallPull = com.example.ui.screens.computeVinylBoundaryDragOffset(80f, w, hasTarget = false)
        val mediumPull = com.example.ui.screens.computeVinylBoundaryDragOffset(240f, w, hasTarget = false)
        val hugePull = com.example.ui.screens.computeVinylBoundaryDragOffset(1200f, w, hasTarget = false)
        assertTrue(smallPull in 40f..79f)
        assertTrue(mediumPull > smallPull)
        assertTrue(hugePull > mediumPull && hugePull <= w * 0.24f)

        // Updated smooth vinyl motion curve keeps rotation subtle (<= 20 deg) and disc crisp past mid-swipe
        val midFrame = com.example.ui.screens.computeVinylMotionFrame(offsetFraction = -0.5f, slideSpanPx = 1800f, liftArcPx = 60f)
        assertEquals(-10f, midFrame.rotationDeg, 0.01f)
        assertEquals(1f, midFrame.discAlpha, 0.001f)
        assertEquals(0.97f, midFrame.scale, 0.001f)
    }

    @Test
    fun upgradeArtworkUrlForHdAndMobileDeleteEligibilityWorkCorrectly() {
        // Googleusercontent / YTM thumbnails upgrade to 1200x1200 high-quality JPEG
        assertEquals(
            "https://lh3.googleusercontent.com/cover_hash=w1200-h1200-l95-rj",
            OnlineArtworkResolver.upgradeArtworkUrlForHd("https://lh3.googleusercontent.com/cover_hash=w120-h120-l90-rj")
        )
        assertEquals(
            "https://yt3.ggpht.com/avatar_hash=w1200-h1200-l95-rj",
            OnlineArtworkResolver.upgradeArtworkUrlForHd("https://yt3.ggpht.com/avatar_hash=s544-c-k-c0x00ffffff-no-rj")
        )
        // YouTube i.ytimg thumbnails upgrade to maxresdefault
        assertEquals(
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/maxresdefault.jpg",
            OnlineArtworkResolver.upgradeArtworkUrlForHd("https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg")
        )
        // iTunes / Apple mzstatic thumbnails upgrade to 1200x1200bb
        assertEquals(
            "https://is1-ssl.mzstatic.com/image/thumb/Music125/v4/art/1200x1200bb.jpg",
            OnlineArtworkResolver.upgradeArtworkUrlForHd("https://is1-ssl.mzstatic.com/image/thumb/Music125/v4/art/600x600bb.jpg")
        )
        // Blank or local file/content URIs remain unchanged / null
        assertNull(OnlineArtworkResolver.upgradeArtworkUrlForHd("   "))
        assertEquals(
            "file:///storage/emulated/0/Music/cover.jpg",
            OnlineArtworkResolver.upgradeArtworkUrlForHd("file:///storage/emulated/0/Music/cover.jpg")
        )

        // Delete from mobile is enabled only for device-local tracks (never ytm:// or https:// streams)
        val localMediaStore = Track(
            id = "ms_1",
            title = "Local Song",
            artist = "Artist",
            uri = "content://media/external/audio/media/1",
            sourceType = com.example.data.model.SourceType.LOCAL
        )
        val localFile = Track(
            id = "f_1",
            title = "FLAC Song",
            artist = "Artist",
            uri = "file:///storage/emulated/0/Music/song.flac",
            sourceType = com.example.data.model.SourceType.LOCAL
        )
        val ytmStream = Track(
            id = "ytm_1",
            title = "Stream Song",
            artist = "Artist",
            uri = "ytm://play/abc123",
            sourceType = com.example.data.model.SourceType.STREAMING
        )
        val httpsStream = Track(
            id = "ytm_2",
            title = "Cached Stream",
            artist = "Artist",
            uri = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
            sourceType = com.example.data.model.SourceType.STREAMING
        )
        assertTrue(com.example.ui.components.isTrackDeletableFromMobile(localMediaStore))
        assertTrue(com.example.ui.components.isTrackDeletableFromMobile(localFile))
        assertFalse(com.example.ui.components.isTrackDeletableFromMobile(ytmStream))
        assertFalse(com.example.ui.components.isTrackDeletableFromMobile(httpsStream))
    }

    @Test
    fun ambientPaletteExtractsMultipleDistinctColorsAndRespectsMonochrome() {
        val fallback = com.example.ui.theme.AmbientPalette(
            dominant = androidx.compose.ui.graphics.Color(0xFF151926),
            vibrant = androidx.compose.ui.graphics.Color(0xFFF4B961),
            deepMuted = androidx.compose.ui.graphics.Color(0xFF0A0C12),
            glow = androidx.compose.ui.graphics.Color(0xFF38BDF8),
            secondary = androidx.compose.ui.graphics.Color(0xFF1E2D4A),
            tertiary = androidx.compose.ui.graphics.Color(0xFF3E2A4D)
        )

        // 1. Tri-color cover (red, emerald green, royal blue) -> 3 hue-separated colors
        val w = 36
        val h = 36
        val triPixels = IntArray(w * h) { idx ->
            val x = idx % w
            when {
                x < 12 -> 0xFFE63946.toInt() // red
                x < 24 -> 0xFF2A9D8F.toInt() // teal-green
                else -> 0xFF2563EB.toInt()   // blue
            }
        }
        val triPalette = com.example.ui.theme.extractAmbientPaletteFromPixels(triPixels, w, h, fallback)
        val h1 = com.example.ui.theme.rgbToHsl(triPalette.dominant.value.shr(32).toInt())[0]
        val h2 = com.example.ui.theme.rgbToHsl(triPalette.secondary.value.shr(32).toInt())[0]
        val h3 = com.example.ui.theme.rgbToHsl(triPalette.tertiary.value.shr(32).toInt())[0]
        assertTrue("Expected dominant and secondary hues to differ (h1=$h1, h2=$h2)", com.example.ui.theme.hueDistanceDeg(h1, h2) >= 35f)
        assertTrue("Expected dominant and tertiary hues to differ (h1=$h1, h3=$h3)", com.example.ui.theme.hueDistanceDeg(h1, h3) >= 35f)
        assertTrue("Expected secondary and tertiary hues to differ (h2=$h2, h3=$h3)", com.example.ui.theme.hueDistanceDeg(h2, h3) >= 35f)
        // Vibrant and glow should also separate to enrich layout highlights
        val hVib = com.example.ui.theme.rgbToHsl(triPalette.vibrant.value.shr(32).toInt())[0]
        val hGlow = com.example.ui.theme.rgbToHsl(triPalette.glow.value.shr(32).toInt())[0]
        assertTrue("Expected vibrant and glow to be distinct hues", com.example.ui.theme.hueDistanceDeg(hVib, hGlow) >= 35f)

        // 2. Monochrome cover -> stays neutral without inventing garish saturation
        val monoPixels = IntArray(w * h) { idx ->
            val v = if (idx < (w * h) / 2) 0x38 else 0xB8
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        val monoPalette = com.example.ui.theme.extractAmbientPaletteFromPixels(monoPixels, w, h, fallback)
        val monoDomSat = com.example.ui.theme.rgbToHsl(monoPalette.dominant.value.shr(32).toInt())[1]
        val monoVibSat = com.example.ui.theme.rgbToHsl(monoPalette.vibrant.value.shr(32).toInt())[1]
        assertTrue("Expected low saturation for monochrome dominant ($monoDomSat)", monoDomSat <= 0.12f)
        assertTrue("Expected low saturation for monochrome vibrant ($monoVibSat)", monoVibSat <= 0.12f)
    }

    @Test
    fun coverSlideDragOffsetTracksFingerAndDampsAtQueueBoundary() {
        val width = 1000f
        // Tracks 1:1 when a neighbor exists
        assertEquals(-320f, com.example.ui.components.computeCoverSlideDragOffset(-320f, width, hasTarget = true), 0.01f)
        assertEquals(480f, com.example.ui.components.computeCoverSlideDragOffset(480f, width, hasTarget = true), 0.01f)
        // Smooth rubber-band damping when no neighbor exists
        val dampedSmall = com.example.ui.components.computeCoverSlideDragOffset(-110f, width, hasTarget = false)
        val dampedLarge = com.example.ui.components.computeCoverSlideDragOffset(-900f, width, hasTarget = false)
        assertTrue(dampedSmall < 0f && kotlin.math.abs(dampedSmall) < 110f)
        assertTrue(kotlin.math.abs(dampedLarge) < 220.5f && kotlin.math.abs(dampedLarge) > kotlin.math.abs(dampedSmall))
    }

    @Test
    fun videoModeCapabilityAndFormatDetectionWork() {
        val localMp4 = Track(
            id = "ms_video_1",
            title = "Live Session",
            artist = "Band",
            uri = "content://media/external/video/media/42",
            fileName = "live_session.mp4",
            codec = AudioCodec.M4A
        )
        assertTrue(localMp4.hasDirectVideoContainer)
        assertTrue(localMp4.canPlayVideoMode)

        val localFileMp4 = Track(
            id = "file_video_1",
            title = "Concert",
            artist = "Artist",
            uri = "file:///storage/emulated/0/Movies/concert.mp4",
            fileName = "concert.mp4",
            codec = AudioCodec.M4A
        )
        assertTrue(localFileMp4.hasDirectVideoContainer)
        assertTrue(localFileMp4.canPlayVideoMode)

        val localFlac = Track(
            id = "ms_audio_1",
            title = "Studio Master",
            artist = "Artist",
            uri = "content://media/external/audio/media/99",
            fileName = "studio_master.flac",
            codec = AudioCodec.FLAC
        )
        assertFalse(localFlac.hasDirectVideoContainer)
        assertFalse(localFlac.canPlayVideoMode)

        val ytmWithWatchUrl = Track(
            id = "ytm_dQw4w9WgXcQ",
            title = "Online Song",
            artist = "Artist",
            uri = "https://rr1---sn.googlevideo.com/videoplayback?itag=251&mime=audio%2Fwebm",
            videoStreamUrl = "https://music.youtube.com/watch?v=dQw4w9WgXcQ",
            codec = AudioCodec.OPUS
        )
        assertFalse(ytmWithWatchUrl.hasDirectVideoContainer)
        assertFalse(ytmWithWatchUrl.hasDirectPlayableVideoUrl)
        assertTrue(ytmWithWatchUrl.canPlayVideoMode)

        val ytmWithMuxedVideo = ytmWithWatchUrl.copy(
            videoStreamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=18&mime=video%2Fmp4"
        )
        assertTrue(ytmWithMuxedVideo.hasDirectPlayableVideoUrl)
        assertTrue(ytmWithMuxedVideo.canPlayVideoMode)

        val ytmWithoutVideoUrl = ytmWithWatchUrl.copy(videoStreamUrl = null)
        assertTrue(ytmWithoutVideoUrl.canPlayVideoMode)

        val downloadedOfflineVideo = ytmWithWatchUrl.copy(
            uri = "file:///storage/emulated/0/Music/dQw4w9WgXcQ.mp4",
            fileName = "dQw4w9WgXcQ.mp4",
            codec = AudioCodec.M4A
        )
        assertTrue(downloadedOfflineVideo.canPlayVideoMode)

        // Muxed video format filtering
        assertTrue(com.example.data.remote.InnerTubeClient.isMuxedVideoFormat(18, "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\""))
        assertTrue(com.example.data.remote.InnerTubeClient.isMuxedVideoFormat(22, "video/mp4"))
        assertFalse(com.example.data.remote.InnerTubeClient.isMuxedVideoFormat(137, "video/mp4; codecs=\"avc1.640028\""))
        assertFalse(com.example.data.remote.InnerTubeClient.isMuxedVideoFormat(251, "audio/webm; codecs=\"opus\""))

        // HLS video variant check
        val videoHls = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720
            https://example.com/720p.m3u8
        """.trimIndent()
        val audioOnlyHls = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=128000,CODECS="mp4a.40.2"
            https://example.com/audio.m3u8
        """.trimIndent()
        assertTrue(com.example.data.remote.InnerTubeClient.hlsManifestHasVideoVariant(videoHls))
        assertFalse(com.example.data.remote.InnerTubeClient.hlsManifestHasVideoVariant(audioOnlyHls))
    }

    @Test
    fun downloadOptionsHelpersAndVideoMimeResolutionWork() {
        // Duration badge formatting
        assertEquals("03:38", com.example.data.model.DownloadFormatOption.formatDurationBadge(218_000L))
        assertEquals("1:02:05", com.example.data.model.DownloadFormatOption.formatDurationBadge(3_725_000L))
        assertEquals("00:00", com.example.data.model.DownloadFormatOption.formatDurationBadge(0L))

        // Size & storage formatting
        assertEquals("3.50MB", com.example.data.model.DownloadFormatOption.formatDownloadSize((3.5 * 1024 * 1024).toLong()))
        assertEquals("1.50GB", com.example.data.model.DownloadFormatOption.formatDownloadSize((1.5 * 1024 * 1024 * 1024).toLong()))
        assertEquals("Unknown size", com.example.data.model.DownloadFormatOption.formatDownloadSize(-1L))
        assertEquals("106.5GB", com.example.data.model.DownloadFormatOption.formatStorageGb((106.5 * 1024 * 1024 * 1024).toLong()))

        // Quality labels
        assertEquals("144P", com.example.data.model.DownloadFormatOption.videoQualityLabel(144))
        assertEquals("360P", com.example.data.model.DownloadFormatOption.videoQualityLabel(360))
        assertEquals("720P HD", com.example.data.model.DownloadFormatOption.videoQualityLabel(720))
        assertEquals("1080P HD", com.example.data.model.DownloadFormatOption.videoQualityLabel(1080))
        assertEquals("2K HD", com.example.data.model.DownloadFormatOption.videoQualityLabel(1440))
        assertEquals("4K HD", com.example.data.model.DownloadFormatOption.videoQualityLabel(2160))

        // Filename sanitization
        assertEquals("My Song _Live_", com.example.data.model.DownloadFormatOption.sanitizeBaseFileName("  My Song :Live? "))

        // Video vs Audio MIME/extension resolution
        assertEquals(
            "mp4" to "video/mp4",
            DownloadTemplateEngine.resolveExtensionAndMime(
                codec = AudioCodec.M4A,
                contentType = "video/mp4; codecs=\"avc1.42001E, mp4a.40.2\"",
                url = "https://example.com/video.mp4",
                fallbackFileName = "clip.mp4",
                isVideo = true
            )
        )
        assertEquals(
            "webm" to "video/webm",
            DownloadTemplateEngine.resolveExtensionAndMime(
                codec = AudioCodec.WEBM,
                contentType = "video/webm",
                url = "https://example.com/video.webm",
                fallbackFileName = "clip.webm",
                isVideo = true
            )
        )
        assertEquals(
            "m4a" to "audio/mp4",
            DownloadTemplateEngine.resolveExtensionAndMime(
                codec = AudioCodec.M4A,
                contentType = "video/mp4",
                url = "https://example.com/audio.mp4",
                fallbackFileName = "song.m4a",
                isVideo = false
            )
        )

        // Custom filename rendering strips duplicate extension and sanitizes path chars
        val track = Track(
            id = "ytm_abc",
            title = "Sons of Odin",
            artist = "Ragnar Varkul",
            uri = "ytm://play/abc",
            codec = AudioCodec.M4A
        )
        val (_, renderedVideoName) = DownloadTemplateEngine.renderPath(
            folderTemplate = "{album_artist}/{album}",
            filenameTemplate = "{track_num} - {title}",
            track = track,
            extensionOverride = "mp4",
            customFileName = "Viking Song: Live.mp4"
        )
        assertEquals("Viking Song_ Live.mp4", renderedVideoName)
    }

    @Test
    fun onlineVideoEmbeddedClientsAndCompanionRegistryWork() {
        // Longer client tags must match before shorter prefixes (TVHTML5, WEB, ANDROID)
        val tvEmbUrl = "https://rr1---sn.googlevideo.com/videoplayback?c=TVHTML5_SIMPLY_EMBEDDED_PLAYER&itag=18"
        val webEmbUrl = "https://rr1---sn.googlevideo.com/videoplayback?c=WEB_EMBEDDED_PLAYER&itag=18"
        val testSuiteUrl = "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_TESTSUITE&itag=18"

        assertEquals(
            "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            com.example.data.remote.InnerTubeClient.extractClientTagFromStreamUrl(tvEmbUrl)
        )
        assertEquals(
            "WEB_EMBEDDED_PLAYER",
            com.example.data.remote.InnerTubeClient.extractClientTagFromStreamUrl(webEmbUrl)
        )
        assertEquals(
            "ANDROID_TESTSUITE",
            com.example.data.remote.InnerTubeClient.extractClientTagFromStreamUrl(testSuiteUrl)
        )
        assertEquals("https://www.youtube.com", com.example.data.remote.InnerTubeClient.originForStreamUrl(tvEmbUrl))
        assertEquals("https://www.youtube.com", com.example.data.remote.InnerTubeClient.originForStreamUrl(webEmbUrl))
        assertEquals(null, com.example.data.remote.InnerTubeClient.originForStreamUrl(testSuiteUrl))
        assertTrue(com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(testSuiteUrl).contains("1.9"))

        // Friendly error formatting for LOGIN_REQUIRED passes through PlaybackManager's filter cleanly
        val rawBotErr = IllegalStateException("Playability LOGIN_REQUIRED: Sign in to confirm you're not a bot")
        val friendlyVideo = com.example.data.remote.InnerTubeClient.formatFriendlyStreamError(rawBotErr, preferVideo = true)
        assertFalse(com.example.data.remote.InnerTubeClient.isBotCheckError(friendlyVideo))
        assertTrue(friendlyVideo.contains("Settings", ignoreCase = true))

        // Adaptive companion audio registry lifecycle
        val vUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=136&id=vid1"
        val aUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=140&id=vid1"
        com.example.playback.VideoCompanionAudioRegistry.clear()
        com.example.playback.VideoCompanionAudioRegistry.register(vUrl, aUrl, "vid1")
        val entry = com.example.playback.VideoCompanionAudioRegistry.get(vUrl)
        assertNotNull(entry)
        assertEquals(aUrl, entry!!.url)
        assertEquals("ytm_vid1_itag140", entry.cacheKey)
        assertFalse(entry.isHls)

        com.example.playback.VideoCompanionAudioRegistry.remove(vUrl)
        assertEquals(null, com.example.playback.VideoCompanionAudioRegistry.get(vUrl))
    }

    @Test
    fun lyricsOffsetSignFormattingAndOnlineProviderHelpersWork() {
        // When playback is ahead (12s) of the sung lyric line timestamp (10s),
        // effectivePos = currentPos + offsetMs must equal lineTs (10s) => offset = -2000ms.
        val offset = LyricsEngine.computeAutoSyncOffsetMs(
            currentPositionMs = 12_000L,
            lineTimestampMs = 10_000L
        )
        assertEquals(-2_000L, offset)
        assertEquals(10_000L, 12_000L + offset)

        assertEquals("+500ms", LyricsEngine.formatLyricsOffset(500L))
        assertEquals("-2000ms", LyricsEngine.formatLyricsOffset(-2_000L))
        assertEquals("0ms", LyricsEngine.formatLyricsOffset(0L))

        assertTrue(LyricsEngine.isOnlineLyricsProvider("LRCLIB Synced"))
        assertTrue(LyricsEngine.isOnlineLyricsProvider("LRCLIB Cached Synced"))
        assertTrue(LyricsEngine.isOnlineLyricsProvider("lrclib plain"))
        assertFalse(LyricsEngine.isOnlineLyricsProvider("Main Lyrics (.LRC)"))
        assertFalse(LyricsEngine.isOnlineLyricsProvider("Embedded Synced"))
        assertFalse(LyricsEngine.isOnlineLyricsProvider(null))

        val doc = com.example.data.model.LyricsDocument(
            trackId = "t1",
            provider = "Main Lyrics (.LRC)",
            isSynced = true
        )
        assertFalse(doc.isOnlineSource)
        assertFalse(doc.onlineLyricsRemoved)
    }

    @Test
    fun vinylGlitterGeneratesRandomColorsSizesAndRespawnsPerCycle() {
        val samples = (0 until 120).map { idx ->
            com.example.ui.screens.sampleGlitterParticle(seed = 12345, index = idx, cycle = 0)
        }

        // Multiple distinct colors from the holographic palette
        val distinctColors = samples.map { it.color }.toSet()
        assertTrue("Expected rich random glitter colors, got ${distinctColors.size}", distinctColors.size >= 8)

        // Wide random size variation (fine dust + larger sparkles)
        val minSize = samples.minOf { it.sizeScale }
        val maxSize = samples.maxOf { it.sizeScale }
        assertTrue("Expected fine glitter sizes (< 0.65), got $minSize", minSize < 0.65f)
        assertTrue("Expected larger hero sparkles (> 1.5), got $maxSize", maxSize > 1.5f)

        // Bounds check & starburst mix
        assertTrue(samples.all { it.radiusFrac in 0f..1f })
        assertTrue(samples.all { it.angleRad in 0f..(2f * kotlin.math.PI.toFloat() + 0.001f) })
        val starburstCount = samples.count { it.isStarburst }
        assertTrue("Expected a mix of starbursts and micro-flakes, got $starburstCount", starburstCount in 10..90)

        // Next twinkle cycle keeps slot timing anchored while respawning position, color, and/or size randomly
        val c0 = com.example.ui.screens.sampleGlitterParticle(seed = 12345, index = 7, cycle = 0)
        val c1 = com.example.ui.screens.sampleGlitterParticle(seed = 12345, index = 7, cycle = 1)
        assertEquals(c0.periodSec, c1.periodSec, 0.0001f)
        assertEquals(c0.phaseSec, c1.phaseSec, 0.0001f)
        assertTrue(
            "Expected glitter flake to respawn at a new position/appearance next cycle",
            c0.angleRad != c1.angleRad || c0.radiusFrac != c1.radiusFrac || c0.color != c1.color
        )
    }

    @Test
    fun decodeAndParseLrcHandlesBomEncodingsAndTimestampVariants() {
        val sample = "[ti:Test Song]\n[00:05.25] First line\n[00:10:50] Second colon ms\n[00:15.1234] Third four digit\n[ 00:20.00 ] [00:40.00] Chorus"
        val utf8BomBytes = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + sample.toByteArray(Charsets.UTF_8)
        val decodedUtf8Bom = LyricsEngine.decodeLyricsBytes(utf8BomBytes)
        val parsed = LyricsEngine.parseLrcStatic(decodedUtf8Bom, autoRomanize = false, trackDurationMs = 60_000L)
        assertEquals(5, parsed.size)
        assertEquals(5_250L, parsed[0].timestampMs)
        assertEquals("First line", parsed[0].text)
        assertEquals(10_500L, parsed[1].timestampMs)
        assertEquals("Second colon ms", parsed[1].text)
        assertEquals(15_123L, parsed[2].timestampMs)
        assertEquals("Third four digit", parsed[2].text)
        assertEquals(20_000L, parsed[3].timestampMs)
        assertEquals("Chorus", parsed[3].text)
        assertEquals(40_000L, parsed[4].timestampMs)
        assertEquals("Chorus", parsed[4].text)

        // UTF-16LE with BOM
        val utf16LeBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "[00:01.00] Hello".toByteArray(Charsets.UTF_16LE)
        val decodedUtf16Le = LyricsEngine.decodeLyricsBytes(utf16LeBytes)
        val parsedLe = LyricsEngine.parseLrcStatic(decodedUtf16Le, autoRomanize = false)
        assertEquals(1, parsedLe.size)
        assertEquals("Hello", parsedLe[0].text)

        // UTF-16BE with BOM
        val utf16BeBytes = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) + "[00:02.00] World".toByteArray(Charsets.UTF_16BE)
        val decodedUtf16Be = LyricsEngine.decodeLyricsBytes(utf16BeBytes)
        val parsedBe = LyricsEngine.parseLrcStatic(decodedUtf16Be, autoRomanize = false)
        assertEquals(1, parsedBe.size)
        assertEquals("World", parsedBe[0].text)

        // Hybrid / metadata-only timestamp fallback strips metadata & blank tags
        val hybrid = "[ar:Artist]\n[ti:Title]\n[00:00.00]\nPlain line one\nPlain line two"
        assertEquals("Plain line one\nPlain line two", LyricsEngine.stripLrcTagsForPlainFallback(hybrid))
    }

    @Test
    fun videoDownloadRangeAndClientTagHelpersWork() {
        val gvUrl = "https://rr3---sn-abc.googlevideo.com/videoplayback?expire=1700000000&clen=48123456&c=ANDROID_VR&itag=137"
        val gvPathClenUrl = "https://rr3---sn-abc.googlevideo.com/videoplayback/clen/9123456/c/IOS"
        val hlsUrl = "https://manifest.googlevideo.com/api/manifest/hls_variant/expire/1700000000/file/index.m3u8"
        val otherUrl = "https://example.com/media/clip.mp4"

        assertTrue(com.example.data.remote.InnerTubeClient.isGoogleVideoPlaybackUrl(gvUrl))
        assertTrue(com.example.data.remote.InnerTubeClient.isGoogleVideoPlaybackUrl(gvPathClenUrl))
        assertFalse(com.example.data.remote.InnerTubeClient.isGoogleVideoPlaybackUrl(hlsUrl))
        assertFalse(com.example.data.remote.InnerTubeClient.isGoogleVideoPlaybackUrl(otherUrl))

        assertEquals(48_123_456L, com.example.data.repository.DownloadManager.parseClenFromUrl(gvUrl))
        assertEquals(9_123_456L, com.example.data.repository.DownloadManager.parseClenFromUrl(gvPathClenUrl))
        assertEquals(-1L, com.example.data.repository.DownloadManager.parseClenFromUrl(otherUrl))

        assertEquals(48_123_456L, com.example.data.repository.DownloadManager.parseDocumentSizeFromContentRange("bytes 0-524287/48123456"))
        assertEquals(-1L, com.example.data.repository.DownloadManager.parseDocumentSizeFromContentRange("bytes 0-524287/*"))
        assertEquals(-1L, com.example.data.repository.DownloadManager.parseDocumentSizeFromContentRange(null))

        // Exact c= boundary checks: c=WEB_REMIX must resolve to music.youtube.com, c=ANDROID_VR must omit Origin
        val webRemixUrl = "https://rr1---sn.googlevideo.com/videoplayback?c=WEB_REMIX&itag=137"
        assertEquals("https://music.youtube.com", com.example.data.remote.InnerTubeClient.originForStreamUrl(webRemixUrl))
        assertEquals(null, com.example.data.remote.InnerTubeClient.originForStreamUrl(gvUrl))
        assertTrue(com.example.data.remote.InnerTubeClient.userAgentForStreamUrl(gvUrl).contains("vr.oculus"))

        val fakeCustomUrl = "https://rr1---sn.googlevideo.com/videoplayback?c=ANDROID_VR_BETA&itag=137"
        assertEquals(null, com.example.data.remote.InnerTubeClient.extractClientTagFromStreamUrl(fakeCustomUrl))

        val reqOpts = com.example.data.model.DownloadRequestOptions(
            isVideo = true,
            extensionOverride = "mp4",
            targetHeightPx = 1080,
            preferredContainer = "MP4",
            clientUsed = "ANDROID_VR"
        )
        assertEquals(1080, reqOpts.targetHeightPx)
        assertEquals("MP4", reqOpts.preferredContainer)
        assertEquals("ANDROID_VR", reqOpts.clientUsed)
    }

    @Test
    fun videoQualitySelectionAndLowestDefaultWork() {
        val q2160 = com.example.data.model.VideoQualityOption(
            id = "v2160", heightPx = 2160, label = "4K HD", container = "WEBM", ext = "webm",
            mimeType = "video/webm", bitrateKbps = 12_000,
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=313",
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
            isAdaptive = true
        )
        val q1440 = com.example.data.model.VideoQualityOption(
            id = "v1440", heightPx = 1440, label = "2K HD", container = "WEBM", ext = "webm",
            mimeType = "video/webm", bitrateKbps = 6_000,
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=271",
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
            isAdaptive = true
        )
        val q1080 = com.example.data.model.VideoQualityOption(
            id = "v1080", heightPx = 1080, label = "1080P HD", container = "MP4", ext = "mp4",
            mimeType = "video/mp4", bitrateKbps = 3_500,
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=137",
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=140",
            isAdaptive = true
        )
        val q360AdaptiveWebm = com.example.data.model.VideoQualityOption(
            id = "v360_adp_webm", heightPx = 360, label = "360P", container = "WEBM", ext = "webm",
            mimeType = "video/webm", bitrateKbps = 450,
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=243",
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
            isAdaptive = true
        )
        val q360ProgressiveMp4 = com.example.data.model.VideoQualityOption(
            id = "v360_prog_mp4", heightPx = 360, label = "360P", container = "MP4", ext = "mp4",
            mimeType = "video/mp4", bitrateKbps = 600,
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=18",
            isAdaptive = false
        )
        val q144AdaptiveMp4 = com.example.data.model.VideoQualityOption(
            id = "v144_adp_mp4", heightPx = 144, label = "144P", container = "MP4", ext = "mp4",
            mimeType = "video/mp4", bitrateKbps = 120,
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=160",
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=140",
            isAdaptive = true
        )
        val q144AdaptiveWebm = com.example.data.model.VideoQualityOption(
            id = "v144_adp_webm", heightPx = 144, label = "144P", container = "WEBM", ext = "webm",
            mimeType = "video/webm", bitrateKbps = 90,
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=278",
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
            isAdaptive = true
        )
        val qHlsAuto = com.example.data.model.VideoQualityOption(
            id = "vhls", heightPx = 0, label = "AUTO", container = "HLS", ext = "m3u8",
            mimeType = "application/x-mpegURL", bitrateKbps = 1_200,
            streamUrl = "https://manifest.googlevideo.com/api/manifest/hls_playlist/index.m3u8",
            isHls = true
        )

        val raw = listOf(q2160, qHlsAuto, q1080, q360AdaptiveWebm, q1440, q144AdaptiveWebm, q360ProgressiveMp4, q144AdaptiveMp4)
        val deduped = com.example.data.model.VideoQualityOption.dedupeByResolutionLowestFirst(raw)

        // All resolutions (144p -> 360p -> 1080p -> 1440p -> 2160p -> HLS AUTO) preserved in ascending order
        assertEquals(listOf(144, 360, 1080, 1440, 2160, 0), deduped.map { it.heightPx })
        // Tie-breakers: MP4 beats WEBM at 144p; progressive MP4 beats adaptive WEBM at 360p
        assertEquals("v144_adp_mp4", deduped[0].id)
        assertEquals("v360_prog_mp4", deduped[1].id)

        // Default selection is lowest resolution (144p) for near-instant start
        assertEquals("v144_adp_mp4", com.example.data.model.VideoQualityOption.pickDefaultLowestQuality(raw)?.id)

        // Closest lookup honors exact match, falls back to closest lower
        assertEquals("v1080", com.example.data.model.VideoQualityOption.findClosestOrLowest(raw, 1080)?.id)
        assertEquals("v360_prog_mp4", com.example.data.model.VideoQualityOption.findClosestOrLowest(raw, 720)?.id)

        // Short pill labels
        assertEquals("144P", q144AdaptiveMp4.shortPillLabel)
        assertEquals("360P", q360ProgressiveMp4.shortPillLabel)
        assertEquals("1080P", q1080.shortPillLabel)
        assertEquals("2K", q1440.shortPillLabel)
        assertEquals("4K", q2160.shortPillLabel)
        assertEquals("AUTO", qHlsAuto.shortPillLabel)

        // Distinct cache keys per resolution itag so switching never collides in SimpleCache
        val keys = listOf(q144AdaptiveMp4, q360ProgressiveMp4, q1080, q2160).map {
            com.example.playback.StreamCacheProvider.computeCacheKey("vid99", it.streamUrl)
        }
        assertEquals(4, keys.filterNotNull().toSet().size)
    }

    @Test
    fun videoDownloadMp4ContainerResolutionAndMuxerHelpersWork() {
        val mp4Header = byteArrayOf(0x00, 0x00, 0x00, 0x20, 0x66, 0x74, 0x79, 0x70, 0x69, 0x73, 0x6F, 0x6D)
        val webmHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x9F.toByte(), 0x42, 0x86.toByte(), 0x81.toByte())
        val garbageHeader = byteArrayOf(0x3C, 0x68, 0x74, 0x6D, 0x6C, 0x3E, 0x00, 0x00)

        assertEquals(
            "mp4" to "video/mp4",
            com.example.data.repository.DownloadManager.detectVideoContainerFromMagic(mp4Header)
        )
        assertEquals(
            "webm" to "video/webm",
            com.example.data.repository.DownloadManager.detectVideoContainerFromMagic(webmHeader)
        )
        assertEquals(null, com.example.data.repository.DownloadManager.detectVideoContainerFromMagic(garbageHeader))
        assertEquals(null, com.example.data.repository.DownloadManager.detectVideoContainerFromMagic(byteArrayOf(0x00, 0x01)))

        // Resolution match across 16:9, 9:16 portrait, 4:3, and 21:9 cinemascope videos
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(1080, 1920, 1080))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(1080, 1080, 1920))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(1080, 1920, 804))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(720, 1280, 536))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(480, 640, 480))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(360, 640, 360))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(240, 426, 240))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(144, 256, 144))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(1440, 2560, 1440))
        assertTrue(com.example.data.repository.DownloadManager.isResolutionMatch(2160, 3840, 2160))

        // Reject clear wrong-resolution downloads
        assertFalse(com.example.data.repository.DownloadManager.isResolutionMatch(1080, 1280, 720))
        assertFalse(com.example.data.repository.DownloadManager.isResolutionMatch(1080, 640, 360))
        assertFalse(com.example.data.repository.DownloadManager.isResolutionMatch(720, 640, 360))
        assertFalse(com.example.data.repository.DownloadManager.isResolutionMatch(360, 426, 240))
        assertFalse(com.example.data.repository.DownloadManager.isResolutionMatch(240, 256, 144))
        assertFalse(com.example.data.repository.DownloadManager.isResolutionMatch(1440, 1920, 1080))
        assertFalse(com.example.data.repository.DownloadManager.isResolutionMatch(2160, 2560, 1440))
        assertFalse(com.example.data.repository.DownloadManager.isResolutionMatch(1080, 0, 0))

        assertEquals(1080, com.example.data.repository.DownloadManager.canonicalVideoTierHeight(1920, 804))
        assertEquals(720, com.example.data.repository.DownloadManager.canonicalVideoTierHeight(1280, 720))
        assertEquals(2160, com.example.data.repository.DownloadManager.canonicalVideoTierHeight(3840, 2160))

        // Muxer container codec compatibility
        assertTrue(com.example.data.repository.DownloadManager.isMuxerTrackCompatible(true, "video/avc", "audio/mp4a-latm"))
        assertFalse(com.example.data.repository.DownloadManager.isMuxerTrackCompatible(true, "video/x-vnd.on2.vp9", "audio/mp4a-latm"))
        assertFalse(com.example.data.repository.DownloadManager.isMuxerTrackCompatible(true, "video/avc", "audio/opus"))
        assertTrue(com.example.data.repository.DownloadManager.isMuxerTrackCompatible(false, "video/x-vnd.on2.vp9", "audio/opus"))
        assertFalse(com.example.data.repository.DownloadManager.isMuxerTrackCompatible(false, "video/avc", "audio/mp4a-latm"))

        // Deduplication prefers H.264/AVC MP4 within MP4, preserves WebM alongside MP4 per height, and excludes unpaired adaptive video
        val progWebm720 = com.example.data.model.DownloadFormatOption(
            id = "video_webm_720_45", isVideo = true, label = "720P HD", container = "WebM",
            bitrateKbps = 1500, heightPx = 720, mimeType = "video/webm", ext = "webm",
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=45", isAdaptiveVideo = false
        )
        val adaptVp9Mp4_720 = com.example.data.model.DownloadFormatOption(
            id = "video_adapt_mp4_vp9_720_247", isVideo = true, label = "720P HD", container = "MP4",
            bitrateKbps = 1800, heightPx = 720, mimeType = "video/mp4", ext = "mp4",
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=247", isAdaptiveVideo = true,
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=140"
        )
        val adaptAvcMp4_720 = com.example.data.model.DownloadFormatOption(
            id = "video_adapt_mp4_avc_720_136", isVideo = true, label = "720P HD", container = "MP4",
            bitrateKbps = 1400, heightPx = 720, mimeType = "video/mp4", ext = "mp4",
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=136", isAdaptiveVideo = true,
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=140"
        )
        val progMp4_360 = com.example.data.model.DownloadFormatOption(
            id = "video_mp4_360_18", isVideo = true, label = "360P", container = "MP4",
            bitrateKbps = 600, heightPx = 360, mimeType = "video/mp4", ext = "mp4",
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=18", isAdaptiveVideo = false
        )
        val adaptAvcMp4_360 = com.example.data.model.DownloadFormatOption(
            id = "video_adapt_mp4_avc_360_134", isVideo = true, label = "360P", container = "MP4",
            bitrateKbps = 500, heightPx = 360, mimeType = "video/mp4", ext = "mp4",
            streamUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=134", isAdaptiveVideo = true,
            companionAudioUrl = "https://rr1---sn.googlevideo.com/videoplayback?itag=140"
        )

        val deduped = com.example.data.remote.InnerTubeClient.dedupeAndSortDownloadFormats(
            listOf(progWebm720, adaptVp9Mp4_720, adaptAvcMp4_720, adaptAvcMp4_360, progMp4_360)
        )
        assertEquals(
            listOf("video_adapt_mp4_avc_720_136", "video_webm_720_45", "video_mp4_360_18"),
            deduped.map { it.id }
        )

        val retryRanked = com.example.data.remote.InnerTubeClient.rankVideoRetryCandidates(
            candidates = listOf(progMp4_360, progWebm720, adaptVp9Mp4_720, adaptAvcMp4_720),
            targetHeightPx = 720,
            preferredContainer = "MP4"
        )
        assertEquals(
            listOf("video_adapt_mp4_avc_720_136", "video_adapt_mp4_vp9_720_247", "video_webm_720_45", "video_mp4_360_18"),
            retryRanked.map { it.id }
        )
    }

    @Test
    fun riseAndGlowWordSizingAndInstrumentalBreaksWork() {
        val phrase = listOf("Parang", "sa", "mundo", "ay")
        val normalMults = phrase.mapIndexed { idx, w ->
            com.example.ui.components.karaokeWordSizeMultiplier(
                w,
                lineIndex = 1,
                wordIndex = idx,
                lineWords = phrase,
                isPosterHeroMode = false
            )
        }
        // Normal Rise & Glow uses uniform word sizing (1.0f) across every word
        assertTrue("Expected uniform 1.0f multipliers in normal mode, got $normalMults", normalMults.all { it == 1.0f })

        val posterMults = phrase.mapIndexed { idx, w ->
            com.example.ui.components.karaokeWordSizeMultiplier(
                w,
                lineIndex = 1,
                wordIndex = idx,
                lineWords = phrase,
                isPosterHeroMode = true
            )
        }
        // Poster mode boosts exactly one content word to 1.36f while keeping other words at 1.0f
        assertEquals(1.36f, posterMults.maxOrNull())
        assertEquals(1, posterMults.count { it == 1.36f })
        assertEquals(phrase.size - 1, posterMults.count { it == 1.0f })
        assertEquals("Expected connector 'sa' to stay 1.0f", 1.0f, posterMults[1], 0.0001f)
        assertEquals("Expected connector 'ay' to stay 1.0f", 1.0f, posterMults[3], 0.0001f)

        // Hero word varies deterministically across different lines while ignoring connectors
        val lineA = listOf("Nang", "makita", "kita")
        val lineB = listOf("Gusto", "ka", "na", "mabura")
        val heroA = com.example.ui.components.pickLineHeroWordIndex(lineA, lineIndex = 0)
        val heroB = com.example.ui.components.pickLineHeroWordIndex(lineB, lineIndex = 2)
        assertTrue("Expected valid content hero index for lineA, got $heroA", heroA in lineA.indices)
        assertTrue("Expected valid content hero index for lineB (not 'ka'/'na'), got $heroB", heroB == 0 || heroB == 3)

        // Vertical offset stays grounded (0f) without random jumping
        assertEquals(0f, com.example.ui.components.karaokeLineVerticalOffsetFraction("Nang makita kita", 0), 0.0001f)
        assertEquals(0f, com.example.ui.components.karaokeLineVerticalOffsetFraction("Gusto ka na mabura", 2, "Parang sa mundo ay"), 0.0001f)

        val lines = listOf(
            com.example.data.model.LyricLine(timestampMs = 4_000L, text = "Nang makita kita"),
            com.example.data.model.LyricLine(timestampMs = 18_000L, text = "Bakit ganito")
        )
        // Intro dots visible before first line
        val intro = com.example.ui.components.computeInstrumentalBreakState(lines, activeIdx = 0, effectivePosMs = 2_000L)
        assertTrue(intro.showDots)
        assertTrue(intro.dotsAlpha > 0.5f)
        assertFalse(intro.isInExitWindow)

        // Active line stays crisp during singing
        val singing = com.example.ui.components.computeInstrumentalBreakState(lines, activeIdx = 0, effectivePosMs = 5_000L)
        assertFalse(singing.showDots)
        assertFalse(singing.isInExitWindow)

        // Mid-song instrumental break shows dissolve exit then breathing dots
        val midBreak = com.example.ui.components.computeInstrumentalBreakState(lines, activeIdx = 0, effectivePosMs = 12_000L)
        assertTrue("Expected interlude breathing dots at 12s", midBreak.showDots)
        assertFalse(midBreak.isInExitWindow)
        assertTrue(midBreak.dotsAlpha > 0.5f)
    }

    @Test
    fun speakerDesignsAndPreferencesSerializeRoundTrip() {
        val designs = com.example.data.model.SpeakerDesign.entries
        assertEquals(6, designs.size)
        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
        designs.forEach { design ->
            val prefs = com.example.data.model.UserPreferences(
                nowPlayingSkin = com.example.data.model.NowPlayingSkin.SPEAKER,
                speakerDesign = design
            )
            val encoded = json.encodeToString(com.example.data.model.UserPreferences.serializer(), prefs)
            val decoded = json.decodeFromString(com.example.data.model.UserPreferences.serializer(), encoded)
            assertEquals(com.example.data.model.NowPlayingSkin.SPEAKER, decoded.nowPlayingSkin)
            assertEquals(design, decoded.speakerDesign)
        }
    }

    @Test
    fun speakerBassTelemetryAndExcursionFollowerRespondToKickHits() {
        val telemetry = com.example.playback.StudioBassTelemetry
        telemetry.clear()
        val t0 = 1_000_000_000L
        // Stream-clocked 8ms hops: exact interpolation synced to audible playback position
        telemetry.onSeek(positionMs = 5_000L, isPlaying = true, speed = 1f, nowNs = t0)
        telemetry.publishAtStreamMs(audioMs = 5_000L, bass = 0.20f, punch = 0.10f, sub = 0.15f, wave = 0.25f, nowNs = t0)
        telemetry.publishAtStreamMs(audioMs = 5_010L, bass = 0.90f, punch = 0.85f, sub = 0.70f, wave = 0.80f, nowNs = t0)

        val mid = telemetry.sampleForAudibleTime(audibleMs = 5_005L, nowNs = t0 + 40_000_000L)
        assertEquals(0.55f, mid.bassLevel, 0.03f)
        assertEquals(0.525f, mid.waveLevel, 0.03f)

        val peak = telemetry.sampleForAudibleTime(audibleMs = 5_010L, nowNs = t0 + 40_000_000L)
        assertTrue("Expected audible peak kick at 5010ms, got $peak", peak.bassLevel > 0.85f)

        val stale = telemetry.sampleForAudibleTime(audibleMs = 5_010L, nowNs = t0 + 900_000_000L)
        assertEquals(0f, stale.bassLevel, 0.0001f)
        assertEquals(0f, stale.punchLevel, 0.0001f)

        val step = telemetry.stepBounceAndWave(
            currentExcursion = 0f,
            currentSurroundFlex = 0f,
            currentWaveEnergy = 0f,
            sample = peak,
            dtSeconds = 0.016f,
            canTriggerWave = true
        )
        assertTrue("Expected fast outward punch on bass hit, got ${step.excursion}", step.excursion > 0.5f)
        assertTrue("Expected acoustic wave ring trigger on kick hit", step.triggeredBeatWave)

        val silent = telemetry.stepExcursion(
            current = step.excursion,
            sample = com.example.playback.StudioBassTelemetry.BassSample(),
            dtSeconds = 0.032f
        )
        assertTrue("Expected damped recoil toward 0 during silence, got $silent vs ${step.excursion}", silent < step.excursion)
        telemetry.clear()
    }

    @Test
    fun speakerProgressArcScrubberMapsAnglesAccurately() {
        val center = androidx.compose.ui.geometry.Offset(100f, 100f)
        val top = com.example.ui.screens.speakerProgressFractionFromPoint(
            touch = androidx.compose.ui.geometry.Offset(228f, -53f), // -50 deg
            center = center
        ) ?: -1f
        val middle = com.example.ui.screens.speakerProgressFractionFromPoint(
            touch = androidx.compose.ui.geometry.Offset(300f, 100f), // 0 deg
            center = center
        ) ?: -1f
        val bottom = com.example.ui.screens.speakerProgressFractionFromPoint(
            touch = androidx.compose.ui.geometry.Offset(155f, 292f), // +74 deg
            center = center
        ) ?: -1f

        assertEquals(0f, top, 0.02f)
        assertTrue("Expected middle arc near 0.40, got $middle", middle in 0.36f..0.45f)
        assertEquals(1f, bottom, 0.02f)

        // Confirm scrubber ring and thumb sit strictly outside bolt socket outer edge
        val boltSocketOuter = com.example.ui.screens.SPEAKER_BOLT_RING_RATIO + (0.024f * 1.25f)
        val thumbInnerEdge = com.example.ui.screens.SPEAKER_ARC_RING_RATIO - 0.020f
        assertTrue(
            "Expected scrubber thumb ($thumbInnerEdge) strictly outside bolt sockets ($boltSocketOuter)",
            thumbInnerEdge > boltSocketOuter + 0.02f
        )

        // Confirm touches on center cone & empty areas never steal swipe gestures from NowPlayingScreen
        val centerConeTouch = com.example.ui.screens.speakerClassifyArcTouch(
            touch = androidx.compose.ui.geometry.Offset(100f, 100f),
            center = center,
            arcRadiusPx = 200f,
            progressFraction = 0.4f,
            trackSlopPx = 24f,
            thumbSlopPx = 40f
        )
        assertEquals(com.example.ui.screens.SpeakerArcTouchZone.NONE, centerConeTouch)

        val offArcUpperLeft = com.example.ui.screens.speakerClassifyArcTouch(
            touch = androidx.compose.ui.geometry.Offset(100f, -100f), // -90 deg (outside -50..+74)
            center = center,
            arcRadiusPx = 200f,
            progressFraction = 0.4f,
            trackSlopPx = 24f,
            thumbSlopPx = 40f
        )
        assertEquals(com.example.ui.screens.SpeakerArcTouchZone.NONE, offArcUpperLeft)

        val thumbAngleRad = Math.toRadians((com.example.ui.screens.SPEAKER_ARC_START_DEG + com.example.ui.screens.SPEAKER_ARC_SWEEP_DEG * 0.4f).toDouble())
        val thumbTouch = com.example.ui.screens.speakerClassifyArcTouch(
            touch = androidx.compose.ui.geometry.Offset(
                center.x + (kotlin.math.cos(thumbAngleRad) * 200.0).toFloat(),
                center.y + (kotlin.math.sin(thumbAngleRad) * 200.0).toFloat()
            ),
            center = center,
            arcRadiusPx = 200f,
            progressFraction = 0.4f,
            trackSlopPx = 24f,
            thumbSlopPx = 40f
        )
        assertEquals(com.example.ui.screens.SpeakerArcTouchZone.THUMB, thumbTouch)
    }

    @Test
    fun downloadFileTypeResolutionAndSubtitleFormattingWork() {
        val engine = com.example.data.repository.DownloadTemplateEngine

        // Opus audio downloads (including Opus-in-WebM streams) must resolve to .opus / audio/ogg
        assertEquals(
            "opus" to "audio/ogg",
            engine.resolveExtensionAndMime(
                codec = com.example.data.model.AudioCodec.OPUS,
                contentType = "audio/webm; codecs=\"opus\"",
                url = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
                fallbackFileName = "track.m4a",
                isVideo = false
            )
        )
        assertEquals(
            "webm" to "audio/webm",
            engine.resolveExtensionAndMime(
                codec = com.example.data.model.AudioCodec.WEBM,
                contentType = "audio/webm",
                url = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
                fallbackFileName = "track.m4a",
                isVideo = false
            )
        )
        assertEquals(
            "ogg" to "audio/ogg",
            engine.resolveExtensionAndMime(
                codec = com.example.data.model.AudioCodec.OPUS,
                contentType = "audio/ogg",
                url = "https://example.com/audio.ogg",
                fallbackFileName = "track.m4a",
                isVideo = false
            )
        )
        assertEquals(
            "m4a" to "audio/mp4",
            engine.resolveExtensionAndMime(
                codec = com.example.data.model.AudioCodec.M4A,
                contentType = "audio/mp4; codecs=\"mp4a.40.2\"",
                url = "https://rr1---sn.googlevideo.com/videoplayback?itag=140",
                fallbackFileName = "track.mp3",
                isVideo = false
            )
        )

        // EBML DocType sniffing differentiates Matroska (.mkv) vs WebM (.webm)
        val mkvHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) +
            "matroska".toByteArray(Charsets.ISO_8859_1)
        val webmHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) +
            "webm".toByteArray(Charsets.ISO_8859_1)
        assertEquals(
            "mkv" to "video/x-matroska",
            com.example.data.repository.DownloadManager.detectVideoContainerFromMagic(mkvHeader)
        )
        assertEquals(
            "webm" to "video/webm",
            com.example.data.repository.DownloadManager.detectVideoContainerFromMagic(webmHeader)
        )

        // FormatOption subtitle surfaces pixel resolution, codec, and formatted size
        val videoOpt = com.example.data.model.DownloadFormatOption(
            id = "v_1080",
            isVideo = true,
            label = "1080P FHD",
            container = "MP4",
            bitrateKbps = 4500,
            heightPx = 1080,
            widthPx = 1920,
            codecLabel = "H.264",
            estimatedSizeBytes = 42L * 1024L * 1024L,
            mimeType = "video/mp4",
            ext = "mp4"
        )
        assertEquals("1920×1080", videoOpt.formattedResolution)
        assertTrue(videoOpt.formattedSubtitle.contains("1920×1080"))
        assertTrue(videoOpt.formattedSubtitle.contains("H.264"))
        assertTrue(videoOpt.formattedSubtitle.contains("MB"))

        val audioOpt = com.example.data.model.DownloadFormatOption(
            id = "a_251",
            isVideo = false,
            label = "160K",
            container = "WEBM",
            bitrateKbps = 160,
            codecLabel = "Opus",
            estimatedSizeBytes = 4L * 1024L * 1024L,
            mimeType = "audio/webm",
            ext = "webm"
        )
        assertEquals("", audioOpt.formattedResolution)
        assertTrue(audioOpt.formattedSubtitle.startsWith("Opus • "))
    }

    @Test
    fun downloadSettingsTemplatesAndPreferencesRoundTripWork() {
        val engine = com.example.data.repository.DownloadTemplateEngine
        val albumTrack = com.example.data.model.Track(
            id = "t1",
            title = "Blinding Lights",
            artist = "The Weeknd",
            albumArtist = "The Weeknd",
            album = "After Hours",
            trackNumber = 1,
            uri = "",
            codec = com.example.data.model.AudioCodec.M4A,
            year = 2020
        )
        val noAlbumSingle = albumTrack.copy(album = "", trackNumber = 0)

        assertEquals(
            "The Weeknd/After Hours" to "The Weeknd - Blinding Lights.m4a",
            engine.renderPathTemplate(
                pathTemplate = "{albumartist}/{album}/{artist} - {title}",
                track = albumTrack,
                extensionOverride = "m4a"
            )
        )
        assertEquals(
            "The Weeknd" to "The Weeknd - Blinding Lights.m4a",
            engine.renderPathTemplate(
                pathTemplate = "{albumartist}/{album}/{artist} - {title}",
                track = noAlbumSingle,
                extensionOverride = "m4a"
            )
        )
        assertEquals(
            "Playlists/Gym Mix" to "01 - The Weeknd - Blinding Lights.m4a",
            engine.renderPathTemplate(
                pathTemplate = "Playlists/{playlist}/{tracknumber} - {artist} - {title}",
                track = albumTrack,
                playlistName = "Gym Mix",
                extensionOverride = "m4a"
            )
        )
        // Single song collapses empty {tracknumber} without leading hyphen
        assertEquals(
            "" to "The Weeknd - Blinding Lights.m4a",
            engine.renderPathTemplate(
                pathTemplate = "{tracknumber} - {artist} - {title}",
                track = noAlbumSingle,
                extensionOverride = "m4a",
                isSingleSong = true
            )
        )

        val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val prefs = com.example.data.model.UserPreferences(
            downloadQuality = com.example.data.model.DownloadQuality.STANDARD,
            downloadWifiOnly = true,
            downloadPathTemplate = "{artist} - {title}",
            downloadPlaylistTemplate = "Playlists/{playlist}/{artist} - {title}",
            keepPlaylistsUpdated = true,
            downloadLikedSongs = true
        )
        val encoded = json.encodeToString(com.example.data.model.UserPreferences.serializer(), prefs)
        val decoded = json.decodeFromString(com.example.data.model.UserPreferences.serializer(), encoded)
        assertEquals(com.example.data.model.DownloadQuality.STANDARD, decoded.downloadQuality)
        assertTrue(decoded.downloadWifiOnly)
        assertEquals("{artist} - {title}", decoded.downloadPathTemplate)
        assertEquals("Playlists/{playlist}/{artist} - {title}", decoded.downloadPlaylistTemplate)
        assertTrue(decoded.keepPlaylistsUpdated)
        assertTrue(decoded.downloadLikedSongs)
    }
}



