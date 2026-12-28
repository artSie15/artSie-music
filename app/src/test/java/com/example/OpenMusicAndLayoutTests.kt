package com.example

import com.example.data.local.mergeRecentPlayedTrack
import com.example.data.model.AudioCodec
import com.example.data.model.HomeMusicSource
import com.example.data.model.HomeShelfItem
import com.example.data.model.JellyfinCredentials
import com.example.data.model.MusicSourcesState
import com.example.data.model.NowPlayingSkin
import com.example.data.model.OpenMusicProvider
import com.example.data.model.ServerUrlValidator
import com.example.data.model.ShelfItemType
import com.example.data.model.SourceType
import com.example.data.model.SubsonicCredentials
import com.example.data.model.Track
import com.example.data.model.UserPreferences
import com.example.data.model.VinylFinish
import com.example.data.model.archiveHttpToLogicalUri
import com.example.data.model.toHomeShelfItem
import com.example.data.remote.ArchiveAudioFile
import com.example.data.remote.InternetArchiveClient
import com.example.data.remote.JamendoClient
import com.example.data.remote.JellyfinClient
import com.example.data.remote.OpenMusicFeedHelper
import com.example.data.remote.SubsonicClient
import com.example.data.repository.DownloadTemplateEngine
import com.example.playback.StreamCacheProvider
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.MessageDigest
import java.util.Base64

class OpenMusicAndLayoutTests {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun serverUrlValidator_normalizesRejectsUnsafeAndChecksOrigin() {
        assertEquals("https://music.example.com", ServerUrlValidator.normalizeBaseUrl("music.example.com/").getOrNull())
        assertEquals("https://music.example.com", ServerUrlValidator.normalizeBaseUrl("https://Music.Example.com:443///").getOrNull())
        assertEquals("http://192.168.1.50:4533/nav", ServerUrlValidator.normalizeBaseUrl("http://192.168.1.50:4533/nav/").getOrNull())

        assertTrue(ServerUrlValidator.normalizeBaseUrl("").isFailure)
        assertTrue(ServerUrlValidator.normalizeBaseUrl("file:///etc/passwd").isFailure)
        assertTrue(ServerUrlValidator.normalizeBaseUrl("javascript:alert(1)").isFailure)
        assertTrue(ServerUrlValidator.normalizeBaseUrl("https://user:pass@music.example.com").isFailure)
        assertTrue(ServerUrlValidator.normalizeBaseUrl("http://169.254.169.254/latest").isFailure)
        assertTrue(ServerUrlValidator.normalizeBaseUrl("http://metadata.google.internal").isFailure)
        assertTrue(ServerUrlValidator.normalizeBaseUrl("https://music.example.com/a/../b").isFailure)

        assertTrue(ServerUrlValidator.isCleartextPublicUrl("http://music.example.com"))
        assertFalse(ServerUrlValidator.isCleartextPublicUrl("https://music.example.com"))
        assertFalse(ServerUrlValidator.isCleartextPublicUrl("http://localhost:4533"))
        assertFalse(ServerUrlValidator.isCleartextPublicUrl("http://127.0.0.1:8096"))
        assertFalse(ServerUrlValidator.isCleartextPublicUrl("http://192.168.1.20:4533"))
        assertFalse(ServerUrlValidator.isCleartextPublicUrl("http://10.0.0.5:8096"))
        assertFalse(ServerUrlValidator.isCleartextPublicUrl("http://nas.local:4533"))

        assertTrue(ServerUrlValidator.sameOrigin("https://music.example.com/app", "https://music.example.com:443/Audio/1/stream"))
        assertTrue(ServerUrlValidator.sameOrigin("http://192.168.1.2:8096", "http://192.168.1.2:8096/Items/1"))
        assertFalse(ServerUrlValidator.sameOrigin("https://music.example.com", "http://music.example.com/Audio/1"))
        assertFalse(ServerUrlValidator.sameOrigin("https://music.example.com", "https://music.example.com:8443/Audio/1"))
        assertFalse(ServerUrlValidator.sameOrigin("https://music.example.com", "https://evil.example.com/Audio/1"))

        assertEquals(
            "https://music.example.com/rest/stream.view?<redacted>",
            ServerUrlValidator.redactForLog("https://music.example.com/rest/stream.view?u=a&t=secret&s=salt")
        )
        assertEquals("https://example.com/a", ServerUrlValidator.redactForLog("https://example.com/a"))

        assertFalse(ServerUrlValidator.isConfiguredClientId(null))
        assertFalse(ServerUrlValidator.isConfiguredClientId(""))
        assertFalse(ServerUrlValidator.isConfiguredClientId("JAMENDO_CLIENT_ID_DEFAULT_VALUE"))
        assertFalse(ServerUrlValidator.isConfiguredClientId("YOUR_CLIENT_ID"))
        assertFalse(ServerUrlValidator.isConfiguredClientId("placeholder"))
        assertTrue(ServerUrlValidator.isConfiguredClientId("a1b2c3d4"))
    }

    @Test
    fun internetArchiveClient_parsesDocsMetadataSelectionAndUris() {
        val searchJson = """
            {
              "response": {
                "docs": [
                  { "identifier": "netlabel_001", "title": "Night Drift", "creator": "Solis", "year": "2024" },
                  { "identifier": "../bad", "title": "Skip", "creator": "X" },
                  { "identifier": "netlabel_001", "title": "Dup", "creator": "Solis" }
                ]
              }
            }
        """.trimIndent()
        val docs = InternetArchiveClient.parseSearchDocs(searchJson)
        assertEquals(1, docs.size)
        assertEquals("netlabel_001", docs[0].identifier)
        assertEquals("Solis", docs[0].creator)
        assertEquals(2024, docs[0].year)

        val metaJson = """
            {
              "d1": "ia800100.us.archive.org",
              "d2": "evil.example.com",
              "dir": "/12/items/netlabel_001",
              "metadata": { "title": "Night Drift", "creator": "Solis", "year": "2024" },
              "files": [
                { "name": "01_drift.mp3", "format": "VBR MP3", "title": "Drift", "length": "03:45", "track": "1/4", "bitrate": "192", "size": "5400000" },
                { "name": "01_drift_64kb.mp3", "format": "64Kbps MP3", "length": "225" },
                { "name": "01_drift.flac", "format": "Flac", "title": "Drift", "length": "225.5", "track": "1", "size": "24000000" },
                { "name": "02_beep.mp3", "format": "VBR MP3", "length": "4.2" },
                { "name": "03_secret.mp3", "format": "VBR MP3", "length": "180", "private": "true" },
                { "name": "../escape.mp3", "format": "VBR MP3", "length": "200" }
              ]
            }
        """.trimIndent()
        val meta = InternetArchiveClient.parseItemMetadata("netlabel_001", metaJson)
        assertNotNull(meta)
        assertEquals("ia800100.us.archive.org", meta!!.primaryServer)
        assertNull(meta.backupServer)
        assertEquals(2, meta.audioFiles.size)

        val chosen = InternetArchiveClient.selectRepresentativeTracks(meta.audioFiles, maxCount = 5)
        assertEquals(1, chosen.size)
        assertEquals("01_drift.mp3", chosen[0].name)
        assertEquals(AudioCodec.MP3, chosen[0].codec)

        val dlSmallFlac = InternetArchiveClient.findMatchingLosslessOrBest("01_drift.mp3", meta.audioFiles)
        assertEquals("01_drift.flac", dlSmallFlac?.name)

        val hugeFlac = ArchiveAudioFile(
            name = "01_drift.flac",
            format = "Flac",
            title = "Drift",
            artist = "Solis",
            album = "Night Drift",
            trackNumber = 1,
            durationMs = 225_000L,
            bitrateKbps = 3000,
            codec = AudioCodec.FLAC,
            sizeBytes = 120L * 1024L * 1024L
        )
        val mp3File = meta.audioFiles.first { it.codec == AudioCodec.MP3 }
        val dlHugeSkipped = InternetArchiveClient.findMatchingLosslessOrBest("01_drift.mp3", listOf(mp3File, hugeFlac))
        assertEquals("01_drift.mp3", dlHugeSkipped?.name)

        assertTrue(InternetArchiveClient.isSafeArchiveFileName("disc1/01 track.mp3"))
        assertFalse(InternetArchiveClient.isSafeArchiveFileName("../secret.mp3"))
        assertFalse(InternetArchiveClient.isSafeArchiveFileName("/abs/song.mp3"))
        assertFalse(InternetArchiveClient.isSafeArchiveFileName("a\\b.mp3"))

        assertEquals(225_000L, InternetArchiveClient.parseDurationMs("3:45"))
        assertEquals(3_661_000L, InternetArchiveClient.parseDurationMs("1:01:01"))
        assertEquals(123_500L, InternetArchiveClient.parseDurationMs("123.5"))
        assertEquals(0L, InternetArchiveClient.parseDurationMs(null))

        val enc = Base64.getUrlEncoder().withoutPadding().encodeToString("01 drift.mp3".toByteArray())
        assertEquals("netlabel_001" to enc, InternetArchiveClient.parseLogicalUri("ia://track/netlabel_001/$enc"))
        assertEquals("netlabel_001" to null, InternetArchiveClient.parseLogicalUri("ia://item/netlabel_001"))
        assertNull(InternetArchiveClient.parseLogicalUri("ia://track/../bad/$enc"))
        assertEquals(
            "https://archive.org/details/netlabel_001",
            InternetArchiveClient.detailsShareUrl("ia://track/netlabel_001/$enc")
        )
        assertEquals(
            "ia://track/netlabel_001/$enc",
            archiveHttpToLogicalUri("https://archive.org/download/netlabel_001/01%20drift.mp3")
        )
        assertEquals(
            "ia://track/netlabel_001/$enc",
            archiveHttpToLogicalUri("https://ia800100.us.archive.org/12/items/netlabel_001/01%20drift.mp3")
        )
        assertNull(archiveHttpToLogicalUri("https://evil.example.com/download/netlabel_001/01.mp3"))
    }

    @Test
    fun jamendoClient_parsesTracksUpgradesHttpsAndRespectsDownloadFlag() {
        val raw = """
            {
              "headers": { "status": "success", "code": 0 },
              "results": [
                {
                  "id": "12345",
                  "name": "Sunbeam",
                  "artist_name": "Kira",
                  "album_name": "Morning",
                  "duration": 190,
                  "releasedate": "2025-02-14",
                  "audio": "http://prod-1.storage.jamendo.com/?trackid=12345&format=mp32",
                  "audiodownload": "http://prod-1.storage.jamendo.com/download/track/12345/mp32/",
                  "audiodownload_allowed": true,
                  "album_image": "http://usercontent.jamendo.com/img/12345.jpg"
                },
                {
                  "id": "67890",
                  "name": "Stream Only",
                  "artist_name": "Vex",
                  "duration": 150,
                  "audio": "https://prod-1.storage.jamendo.com/?trackid=67890",
                  "audiodownload": "https://prod-1.storage.jamendo.com/download/track/67890",
                  "audiodownload_allowed": false
                }
              ]
            }
        """.trimIndent()
        assertNull(JamendoClient.parseHeaderError(raw))
        val bundles = JamendoClient.parseTracksResponse(raw)
        assertEquals(2, bundles.size)

        val first = bundles[0]
        assertEquals("jam_12345", first.track.id)
        assertEquals("jam://track/12345", first.track.uri)
        assertEquals(190_000L, first.track.durationMs)
        assertEquals("JAM", first.track.onlineSourceBadge)
        assertTrue(first.resolved.streamUrl.startsWith("https://"))
        assertTrue(first.resolved.downloadAllowed)
        assertNotNull(first.resolved.downloadUrl)
        assertTrue(first.resolved.downloadUrl!!.startsWith("https://"))
        assertTrue(first.track.artworkUri!!.startsWith("https://"))

        val second = bundles[1]
        assertFalse(second.resolved.downloadAllowed)
        assertNull(second.resolved.downloadUrl)
        assertNotNull(second.resolved.downloadBlockedReason)

        val errMsg = JamendoClient.parseHeaderError("""{"headers":{"status":"failed","code":2,"error_message":"Invalid client_id"}}""")
        assertEquals("Invalid client_id", errMsg)
    }

    @Test
    fun subsonicClient_usesSaltedMd5TokenAndParsesResponses() {
        val salt = "sAlt1234"
        val password = "my-password"
        val expectedMd5 = MessageDigest.getInstance("MD5")
            .digest((password + salt).toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedMd5, SubsonicClient.computeToken(password, salt))

        val creds = SubsonicCredentials("https://nav.example.com", "alice", password, enabled = true, serverLabel = "Navidrome")
        val url = SubsonicClient.buildEndpointUrl(creds, "stream.view", mapOf("id" to "s42"), saltOverride = salt)
        assertTrue(url.startsWith("https://nav.example.com/rest/stream.view?"))
        assertTrue(url.contains("u=alice"))
        assertTrue(url.contains("t=$expectedMd5"))
        assertTrue(url.contains("s=$salt"))
        assertTrue(url.contains("v=1.16.1"))
        assertTrue(url.contains("c=artSong"))
        assertTrue(url.contains("f=json"))
        assertTrue(url.contains("id=s42"))
        assertFalse(url.contains("p="))
        assertFalse(url.contains(password))

        assertTrue(SubsonicClient.parseSubsonicRoot("""{"subsonic-response":{"status":"ok","type":"navidrome"}}""").isSuccess)
        val fail = SubsonicClient.parseSubsonicRoot("""{"subsonic-response":{"status":"failed","error":{"code":40,"message":"Wrong username or password"}}}""")
        assertTrue(fail.isFailure)
        assertEquals("Wrong username or password", fail.exceptionOrNull()?.message)

        val songsJson = json.parseToJsonElement(
            """[{"id":"s42","title":"Glass Lake","artist":"Mora","album":"Still","duration":240,"suffix":"flac","bitRate":980,"samplingRate":48000,"bitDepth":24,"track":2,"year":2023,"coverArt":"al-9"}]"""
        ) as JsonArray
        val songs = SubsonicClient.parseSongs(songsJson, creds)
        assertEquals(1, songs.size)
        assertEquals("sub_s42", songs[0].id)
        assertEquals("sub://track/s42", songs[0].uri)
        assertEquals(AudioCodec.FLAC, songs[0].codec)
        assertEquals(48000, songs[0].sampleRateHz)
        assertEquals(24, songs[0].bitDepth)
        assertEquals(240_000L, songs[0].durationMs)
        assertEquals("SUB", songs[0].onlineSourceBadge)
        assertEquals("Navidrome", songs[0].folderPath)
    }

    @Test
    fun jellyfinClient_parsesAuthAndAudioItems() {
        val auth = JellyfinClient.parseAuthResponse("""{"AccessToken":"tok_abc","User":{"Id":"u_99","Name":"Bob"}}""")
        assertNotNull(auth)
        assertEquals("tok_abc", auth!!.accessToken)
        assertEquals("u_99", auth.userId)
        assertNull(JellyfinClient.parseAuthResponse("""{"User":{"Id":"u_99"}}"""))

        val creds = JellyfinCredentials("https://jf.example.com", "bob", "u_99", "tok_abc", "dev-1", enabled = true, serverLabel = "Home JF")
        val itemsJson = """
            {
              "Items": [
                {
                  "Id": "item_7",
                  "Name": "Cedar Rain",
                  "Artists": ["Linden", "Moss"],
                  "Album": "Canopy",
                  "AlbumArtist": "Linden",
                  "RunTimeTicks": 1850000000,
                  "IndexNumber": 3,
                  "ProductionYear": 2022,
                  "ImageTags": { "Primary": "tag1" },
                  "MediaSources": [
                    {
                      "Container": "flac",
                      "MediaStreams": [
                        { "Type": "Audio", "Codec": "flac", "BitRate": 1411000, "SampleRate": 96000, "BitDepth": 24 }
                      ]
                    }
                  ]
                }
              ]
            }
        """.trimIndent()
        val tracks = JellyfinClient.parseItemsResponse(itemsJson, creds)
        assertEquals(1, tracks.size)
        val t = tracks[0]
        assertEquals("jf_item_7", t.id)
        assertEquals("jf://track/item_7", t.uri)
        assertEquals("Linden, Moss", t.artist)
        assertEquals(185_000L, t.durationMs)
        assertEquals(AudioCodec.FLAC, t.codec)
        assertEquals(96000, t.sampleRateHz)
        assertEquals(24, t.bitDepth)
        assertEquals(1411, t.bitrateKbps)
        assertEquals("JF", t.onlineSourceBadge)
        assertEquals("https://jf.example.com/Items/item_7/Images/Primary?fillWidth=600&fillHeight=600&quality=90", t.artworkUri)
    }

    @Test
    fun trackAndHomeShelfItem_roundTripAllProvidersAndKeepPrivateShareUrlsNull() {
        val enc = Base64.getUrlEncoder().withoutPadding().encodeToString("01.mp3".toByteArray())
        val ia = Track(id = "ia_alb_01", title = "One", artist = "Arc", uri = "ia://track/alb/$enc", sourceType = SourceType.STREAMING, codec = AudioCodec.MP3)
        val jam = Track(id = "jam_55", title = "Two", artist = "J", uri = "jam://track/55", sourceType = SourceType.STREAMING, codec = AudioCodec.MP3)
        val sub = Track(id = "sub_88", title = "Three", artist = "S", uri = "sub://track/88", sourceType = SourceType.STREAMING, codec = AudioCodec.FLAC, sampleRateHz = 96000, bitDepth = 24)
        val jf = Track(id = "jf_99", title = "Four", artist = "F", uri = "jf://track/99", sourceType = SourceType.STREAMING, codec = AudioCodec.FLAC)
        val local = Track(id = "loc_1", title = "Local", artist = "L", uri = "content://media/1", sourceType = SourceType.LOCAL)

        assertEquals(OpenMusicProvider.INTERNET_ARCHIVE, ia.openMusicProvider)
        assertEquals("IA", ia.onlineSourceBadge)
        assertEquals("JAM", jam.onlineSourceBadge)
        assertEquals("SUB", sub.onlineSourceBadge)
        assertEquals("JF", jf.onlineSourceBadge)
        assertNull(local.onlineSourceBadge)
        assertFalse(local.isOpenMusicTrack)
        assertFalse(local.isUnresolvedRemoteUri)

        val iaItem = ia.toHomeShelfItem()
        assertTrue(iaItem.isOpenMusic)
        assertEquals("IA", iaItem.sourceBadge)
        assertEquals("https://archive.org/details/alb", iaItem.shareUrl)
        assertEquals("ia://track/alb/$enc", iaItem.toTrack().uri)

        val jamItem = jam.toHomeShelfItem()
        assertEquals("https://www.jamendo.com/track/55", jamItem.shareUrl)
        assertEquals("jam://track/55", jamItem.toTrack().uri)

        val subItem = sub.toHomeShelfItem()
        assertNull(subItem.shareUrl)
        val subBack = subItem.toTrack()
        assertEquals("sub_88", subBack.id)
        assertEquals("sub://track/88", subBack.uri)
        assertEquals(AudioCodec.FLAC, subBack.codec)
        assertEquals(96000, subBack.sampleRateHz)
        assertEquals(24, subBack.bitDepth)
        assertNull(subBack.videoStreamUrl)

        val jfItem = jf.toHomeShelfItem()
        assertNull(jfItem.shareUrl)
        assertEquals("jf://track/99", jfItem.toTrack().uri)

        val ytItem = HomeShelfItem(id = "abc", itemType = ShelfItemType.SONG, title = "Skyline", videoId = "abc", durationMs = 180_000L)
        assertFalse(ytItem.isOpenMusic)
        assertEquals("Y", ytItem.sourceBadge)
        assertEquals("ytm://play/abc", ytItem.toTrack().uri)

        val resolvedIa = ia.copy(uri = "https://archive.org/download/alb/01.mp3")
        assertEquals("ia://track/alb/$enc", resolvedIa.canonicalStableUri)
        val resolvedSub = sub.copy(uri = "https://nav.example.com/rest/stream.view?u=a&t=tok&s=salt&id=88")
        assertEquals("sub://track/88", resolvedSub.canonicalStableUri)
    }

    @Test
    fun mergeRecentPlayedTrack_normalizesUrisScrubsTokensAndDropsLegacy() {
        val legacy = Track(id = "mono_12", title = "Old", artist = "X", uri = "mono://track/12", sourceType = SourceType.STREAMING)
        val resolvedSub = Track(
            id = "sub_77",
            title = "Echoes",
            artist = "Kite",
            uri = "https://nav.example.com/rest/stream.view?u=a&t=secret&s=salt&id=77",
            artworkUri = "https://nav.example.com/rest/getCoverArt.view?u=a&t=secret&s=salt&id=c1",
            sourceType = SourceType.LOCAL
        )
        val merged = mergeRecentPlayedTrack(listOf(legacy), resolvedSub, playedAtMs = 5000L)
        assertEquals(1, merged.size)
        assertEquals("sub://track/77", merged[0].uri)
        assertNull(merged[0].artworkUri)
        assertEquals(SourceType.STREAMING, merged[0].sourceType)
        assertEquals(1, merged[0].playCount)
    }

    @Test
    fun streamCacheProvider_computeCacheKeyPreservesOpenPrefixes() {
        assertEquals(
            "ytm_dQw4w9WgXcQ_itag251",
            StreamCacheProvider.computeCacheKey("dQw4w9WgXcQ", "https://rr1.googlevideo.com/videoplayback?itag=251&expire=1")
        )
        for (prefix in listOf("ia_alb_1", "jam_42", "sub_9", "jf_7")) {
            val k1 = StreamCacheProvider.computeCacheKey(prefix, "https://cdn.example.com/audio/track.mp3?t=aaa&s=1")
            val k2 = StreamCacheProvider.computeCacheKey(prefix, "https://cdn.example.com/audio/track.mp3?t=bbb&s=2")
            assertEquals(k1, k2)
            assertTrue(k1!!.startsWith("${prefix}_h"))
            assertFalse(k1.startsWith("ytm_"))
        }
    }

    @Test
    fun openMusicFeedHelper_mergesDiversifiesBuildsTopicsAndScrubs() {
        val y1 = Track(id = "ytm_1", title = "Y1", artist = "A", uri = "ytm://play/1")
        val y2 = Track(id = "ytm_2", title = "Y2", artist = "A", uri = "ytm://play/2")
        val o1 = Track(id = "ia_1", title = "O1", artist = "B", uri = "ia://item/1")
        val merged = OpenMusicFeedHelper.mergeOnlineTracks(listOf(y1, y2), listOf(o1, o1))
        assertEquals(listOf("ytm_1", "ia_1", "ytm_2"), merged.map { it.id })

        val (defaultTopics, defaultSub) = OpenMusicFeedHelper.buildMixTopics(emptyList(), rotationSeed = 0)
        assertEquals(3, defaultTopics.size)
        assertTrue(defaultSub.contains("PICKS"))

        val seeds = listOf(
            Track(id = "ytm_1", title = "T1", artist = "Other", uri = "ytm://play/1"),
            Track(id = "jam_2", title = "T2", artist = "Solis feat. Rhea", uri = "jam://track/2")
        )
        val (seededTopics, seededSub) = OpenMusicFeedHelper.buildMixTopics(seeds, rotationSeed = 0)
        assertEquals("Solis", seededTopics.first())
        assertTrue(seededSub.contains("SOLIS"))

        fun mk(id: String, title: String, artist: String) =
            Track(id = id, title = title, artist = artist, uri = "jam://track/$id")
        val diversified = OpenMusicFeedHelper.diversifyTracks(
            lists = listOf(
                listOf(mk("jam_1", "A1", "Alpha"), mk("jam_2", "A2", "Alpha")),
                listOf(mk("jam_3", "B1", "Beta"), mk("jam_1", "A1", "Alpha"), mk("jam_4", "G1", "Gamma"))
            ),
            excludeIds = setOf("jam_3"),
            maxPerArtist = 1,
            limit = 3
        )
        assertEquals(listOf("jam_1", "jam_4", "jam_2"), diversified.map { it.id })

        assertNull(OpenMusicFeedHelper.scrubTokenizedUrl("https://nav.example.com/art?u=a&t=abc"))
        assertNull(OpenMusicFeedHelper.scrubTokenizedUrl("https://jf.example.com/art?api_key=xyz"))
        assertNull(OpenMusicFeedHelper.scrubTokenizedUrl("https://api.jamendo.com/x?client_id=123"))
        assertEquals("https://archive.org/services/img/abc", OpenMusicFeedHelper.scrubTokenizedUrl("https://archive.org/services/img/abc"))
    }

    @Test
    fun downloadTemplateEngine_sanitizesTraversalAndResolvesMime() {
        val track = Track(id = "ia_1", title = "../evil", artist = "..", album = ".", uri = "ia://item/1", codec = AudioCodec.MP3)
        val (folder, file) = DownloadTemplateEngine.renderPath("{artist}/{album}", "{title}", track, playlistName = "../pl", perPlaylistFolder = true)
        assertFalse(folder.split('/').any { it == ".." || it == "." })
        assertFalse(file.contains(".."))
        assertTrue(file.endsWith(".mp3"))

        assertEquals("flac" to "audio/flac", DownloadTemplateEngine.resolveExtensionAndMime(AudioCodec.FLAC, "audio/flac", "https://cdn/x", "s.flac"))
        assertEquals("m4a" to "audio/mp4", DownloadTemplateEngine.resolveExtensionAndMime(AudioCodec.FLAC, "audio/mp4", "https://cdn/x", "s.flac"))
        assertTrue(DownloadTemplateEngine.isUnsupportedDownloadContentType("text/html; charset=utf-8", "https://cdn/x"))
        assertTrue(DownloadTemplateEngine.isUnsupportedDownloadContentType(null, "https://cdn/master.m3u8"))
        assertFalse(DownloadTemplateEngine.isUnsupportedDownloadContentType("audio/mpeg", "https://cdn/s.mp3"))
    }

    @Test
    fun preferencesAndModels_spinCoverArtSourcesAndLabelsRemainCompatible() {
        val defaults = UserPreferences()
        assertTrue(defaults.spinCoverArt)
        assertFalse(json.decodeFromString<UserPreferences>(json.encodeToString(defaults.copy(spinCoverArt = false))).spinCoverArt)
        assertTrue(json.decodeFromString<UserPreferences>("""{"themeMode":"MIDNIGHT"}""").spinCoverArt)

        assertEquals("Default", NowPlayingSkin.DEFAULT.label)
        assertEquals(listOf("Both", "Y Music", "Open"), HomeMusicSource.entries.map { it.label })
        assertEquals(
            listOf(
                VinylFinish.SHIMMER,
                VinylFinish.METALLIC,
                VinylFinish.GLITTER,
                VinylFinish.PICTURE_DISC,
                VinylFinish.PINWHEEL,
                VinylFinish.TRI_COLOR
            ),
            VinylFinish.featuredEntries
        )

        val sourcesDefault = MusicSourcesState()
        assertFalse(sourcesDefault.internetArchiveEnabled)
        assertEquals(emptyList<OpenMusicProvider>(), sourcesDefault.activeProviders)
        assertEquals(0, sourcesDefault.activeCount)
        assertFalse(sourcesDefault.hasAnyActive)

        val sourcesIaEnabled = sourcesDefault.copy(internetArchiveEnabled = true)
        assertEquals(listOf(OpenMusicProvider.INTERNET_ARCHIVE), sourcesIaEnabled.activeProviders)
        assertEquals(1, sourcesIaEnabled.activeCount)
        assertTrue(sourcesIaEnabled.hasAnyActive)

        assertEquals(
            "Music/artSie",
            com.example.data.repository.DownloadManager.buildPublicRelativePath("Music", "")
        )
        assertEquals(
            "Movies/artSie/Artist/Album",
            com.example.data.repository.DownloadManager.buildPublicRelativePath("Movies", "/Artist/Album/")
        )
    }

    @Test
    fun dolbyAtmosConfigAndSpatialMathWorkCorrectly() {
        val offPrefs = UserPreferences(dolbyAtmosEnabled = false, useSystemEqualizer = false)
        assertFalse(offPrefs.hasActiveStudioDsp)
        assertTrue(com.example.playback.StudioDspConfig.fromPreferences(offPrefs).isNeutral)

        val onPrefs = UserPreferences(dolbyAtmosEnabled = true, useSystemEqualizer = false)
        assertTrue(onPrefs.hasActiveStudioDsp)
        val onCfg = com.example.playback.StudioDspConfig.fromPreferences(onPrefs)
        assertFalse(onCfg.isNeutral)
        assertTrue(onCfg.dolbyAtmosEnabled)
        assertTrue(
            com.example.playback.StudioDspConfig.fromPreferences(offPrefs).fingerprint() !=
                onCfg.fingerprint()
        )

        // Dolby Atmos must still run even when System Equalizer mode is active
        val sysEqAtmosPrefs = UserPreferences(dolbyAtmosEnabled = true, useSystemEqualizer = true)
        assertTrue(sysEqAtmosPrefs.hasActiveStudioDsp)
        assertFalse(com.example.playback.StudioDspConfig.fromPreferences(sysEqAtmosPrefs).isNeutral)

        // Persists cleanly through JSON serialization
        val roundTripped = json.decodeFromString<UserPreferences>(json.encodeToString(onPrefs))
        assertTrue(roundTripped.dolbyAtmosEnabled)

        // Delay line sizing scales with sample rate
        val d44 = com.example.playback.AtmosSpatialMath.delayLengthSamples(44100, 11.5, 32, 4096)
        val d96 = com.example.playback.AtmosSpatialMath.delayLengthSamples(96000, 11.5, 32, 4096)
        assertTrue(d96 > d44 && d44 in 400..600)

        // Pure mono input stays balanced L == R (no unintended drift)
        val (monoL, monoR) = com.example.playback.AtmosSpatialMath.mixStereoAtmosFrame(
            lowL = 0.4, lowR = 0.4, warmedLowMid = 0.4,
            hiL = 0.2, hiR = 0.2, airedHiSide = 0.0,
            dampedRefFromL = 0.1, dampedRefFromR = 0.1
        )
        assertEquals(monoL, monoR, 1e-9)

        // Stereo difference gets widened cleanly with soft-knee limiting (no clipping above 1.0)
        val (stL, stR) = com.example.playback.AtmosSpatialMath.mixStereoAtmosFrame(
            lowL = 0.1, lowR = 0.1, warmedLowMid = 0.1,
            hiL = 0.7, hiR = -0.3, airedHiSide = 0.78,
            dampedRefFromL = 0.2, dampedRefFromR = -0.1
        )
        assertTrue(stL > stR)
        assertTrue(kotlin.math.abs(stL) <= 1.0 && kotlin.math.abs(stR) <= 1.0)
        // Louder bass/warmth tuning produces stronger mono output than unity passthrough
        assertTrue(monoL > 0.6)
        assertTrue(com.example.playback.AtmosSpatialMath.WARMTH_GAIN_DB >= 5.0)
        assertTrue(com.example.playback.AtmosSpatialMath.HEADROOM_TRIM > 1.0)
    }

    @Test
    fun opusAndWebmFormatsStayVisibleAndSelectable() {
        val track = Track(
            id = "ytm_test",
            title = "Opus Track",
            artist = "Artist",
            uri = "ytm://play/test",
            sourceType = SourceType.STREAMING,
            codec = AudioCodec.OPUS
        )
        val webmOpt = com.example.data.model.DownloadFormatOption(
            id = "audio_webm_160_251",
            isVideo = false,
            label = "160K",
            container = "WEBM",
            bitrateKbps = 160,
            mimeType = "audio/webm",
            ext = "webm",
            codec = AudioCodec.OPUS,
            codecLabel = "Opus"
        )
        val sheet = com.example.data.model.DownloadOptionsSheetState(
            track = track,
            customFileName = "Opus Track",
            formats = listOf(webmOpt),
            selectedFormatId = webmOpt.id
        )
        assertEquals(1, sheet.audioFormats.size)
        assertEquals(webmOpt.id, sheet.selectedFormat?.id)
    }

    @Test
    fun streamQualityBitrateCapAndDownloadTemplatesWork() {
        val opus160 = kotlinx.serialization.json.buildJsonObject {
            put("mimeType", kotlinx.serialization.json.JsonPrimitive("audio/webm; codecs=\"opus\""))
            put("bitrate", kotlinx.serialization.json.JsonPrimitive(160_000))
            put("averageBitrate", kotlinx.serialization.json.JsonPrimitive(150_000))
            put("url", kotlinx.serialization.json.JsonPrimitive("https://example.com/160"))
        }
        val aac128 = kotlinx.serialization.json.buildJsonObject {
            put("mimeType", kotlinx.serialization.json.JsonPrimitive("audio/mp4; codecs=\"mp4a.40.2\""))
            put("bitrate", kotlinx.serialization.json.JsonPrimitive(128_000))
            put("averageBitrate", kotlinx.serialization.json.JsonPrimitive(128_000))
            put("url", kotlinx.serialization.json.JsonPrimitive("https://example.com/128"))
        }
        val opus64 = kotlinx.serialization.json.buildJsonObject {
            put("mimeType", kotlinx.serialization.json.JsonPrimitive("audio/webm; codecs=\"opus\""))
            put("bitrate", kotlinx.serialization.json.JsonPrimitive(64_000))
            put("averageBitrate", kotlinx.serialization.json.JsonPrimitive(64_000))
            put("url", kotlinx.serialization.json.JsonPrimitive("https://example.com/64"))
        }
        val candidates = listOf(opus64, aac128, opus160)
        // Lossless (null cap) picks highest Opus
        assertEquals(
            "https://example.com/160",
            com.example.data.remote.InnerTubeClient.selectAudioStreamCandidates(candidates, null)
                .first()["url"]?.let { (it as kotlinx.serialization.json.JsonPrimitive).content }
        )
        // Standard (140 kbps cap) picks 128 kbps instead of 150 kbps
        assertEquals(
            "https://example.com/128",
            com.example.data.remote.InnerTubeClient.selectAudioStreamCandidates(
                candidates,
                com.example.data.model.DownloadQuality.STANDARD.maxAudioBitrateKbps
            ).first()["url"]?.let { (it as kotlinx.serialization.json.JsonPrimitive).content }
        )

        val prefs = UserPreferences(
            downloadPathTemplate = "{artist}/{album}/{title}",
            downloadPlaylistTemplate = "Mix/{playlist}/{tracknumber} - {title}"
        )
        val track = Track(
            id = "t1",
            title = "Skyline",
            artist = "Nova",
            albumArtist = "Nova",
            album = "Horizon",
            trackNumber = 3,
            uri = "https://example.com/t1.opus",
            codec = AudioCodec.OPUS
        )
        val (singleDir, singleFile) = com.example.data.repository.DownloadTemplateEngine.renderPathForPrefs(
            prefs = prefs, track = track, playlistName = null, extensionOverride = "opus"
        )
        assertEquals("Nova/Horizon", singleDir)
        assertEquals("Skyline.opus", singleFile)

        val (plDir, plFile) = com.example.data.repository.DownloadTemplateEngine.renderPathForPrefs(
            prefs = prefs, track = track, playlistName = "Chill", extensionOverride = "webm"
        )
        assertEquals("Mix/Chill", plDir)
        assertEquals("03 - Skyline.webm", plFile)
    }
}
