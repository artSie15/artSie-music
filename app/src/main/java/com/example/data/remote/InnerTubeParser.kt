package com.example.data.remote

import com.example.data.model.ArtistRef
import com.example.data.model.BrowseCollectionDetail
import com.example.data.model.HomeFeedData
import com.example.data.model.HomeShelf
import com.example.data.model.HomeShelfItem
import com.example.data.model.ShelfItemType
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Resilient pure-Kotlin parser for YouTube Music InnerTube JSON payloads.
 * Every shelf and item is parsed defensively so a malformed node never crashes the feed.
 */
object InnerTubeParser {

    private val durationRegex = Regex("""^\d{1,2}(:\d{2}){1,2}$""")

    fun parseHomeFeedResponse(root: JsonObject, isSignedInFeed: Boolean): HomeFeedData {
        val sectionList = root.obj("contents")
            ?.obj("singleColumnBrowseResultsRenderer")
            ?.arr("tabs")
            ?.firstOrNullObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?: root.obj("continuationContents")?.obj("sectionListContinuation")
            ?: return HomeFeedData(isSignedInFeed = isSignedInFeed, fetchedAtMs = System.currentTimeMillis())

        val rawSections = sectionList.arr("contents") ?: JsonArray(emptyList())
        val shelves = parseSectionsToShelves(rawSections, markFirstAsHero = true)
        val continuation = extractContinuationToken(sectionList)

        return HomeFeedData(
            shelves = shelves,
            continuationToken = continuation,
            fetchedAtMs = System.currentTimeMillis(),
            isSignedInFeed = isSignedInFeed
        )
    }

    fun parseHomeContinuationResponse(root: JsonObject, isSignedInFeed: Boolean): HomeFeedData {
        val sectionList = root.obj("continuationContents")?.obj("sectionListContinuation")
            ?: return HomeFeedData(isSignedInFeed = isSignedInFeed, fetchedAtMs = System.currentTimeMillis())

        val rawSections = sectionList.arr("contents") ?: JsonArray(emptyList())
        val shelves = parseSectionsToShelves(rawSections, markFirstAsHero = false)
        val continuation = extractContinuationToken(sectionList)

        return HomeFeedData(
            shelves = shelves,
            continuationToken = continuation,
            fetchedAtMs = System.currentTimeMillis(),
            isSignedInFeed = isSignedInFeed
        )
    }

    fun parseBrowseDetailResponse(browseId: String, root: JsonObject): BrowseCollectionDetail {
        // 1. Header metadata (supports both legacy top-level header and modern twoColumn header)
        val headerObj = root.obj("header")?.let { h ->
            h.obj("musicDetailHeaderRenderer")
                ?: h.obj("musicImmersiveHeaderRenderer")
                ?: h.obj("musicVisualHeaderRenderer")
                ?: h.obj("musicResponsiveHeaderRenderer")
                ?: h.obj("musicHeaderRenderer")
        }

        val twoCol = root.obj("contents")?.obj("twoColumnBrowseResultsRenderer")
        val twoColHeader = twoCol?.arr("tabs")
            ?.firstOrNullObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents")
            ?.firstOrNullObj()
            ?.let { first ->
                first.obj("musicResponsiveHeaderRenderer")
                    ?: first.obj("musicEditablePlaylistDetailHeaderRenderer")
                        ?.obj("header")
                        ?.obj("musicResponsiveHeaderRenderer")
            }

        val activeHeader = twoColHeader ?: headerObj
        val title = activeHeader?.obj("title")?.runsText()?.ifBlank { null }
            ?: root.obj("microformat")?.obj("microformatDataRenderer")?.str("title")
            ?: "Collection"
        val subtitle = activeHeader?.obj("subtitle")?.runsText()
            ?.ifBlank { activeHeader.obj("secondSubtitle")?.runsText().orEmpty() }
            .orEmpty()
        val description = activeHeader?.obj("description")
            ?.let { it.obj("musicDescriptionShelfRenderer")?.obj("description")?.runsText() ?: it.runsText() }
            .orEmpty()
        val headerThumb = activeHeader?.let { extractThumbnailUrl(it) }
            ?: root.obj("microformat")?.obj("microformatDataRenderer")?.obj("thumbnail")?.arr("thumbnails")?.bestThumbUrl()

        // 2. Section list (twoColumn secondaryContents or singleColumn tabs[0])
        val sectionList = twoCol?.obj("secondaryContents")?.obj("sectionListRenderer")
            ?: root.obj("contents")?.obj("singleColumnBrowseResultsRenderer")
                ?.arr("tabs")?.firstOrNullObj()?.obj("tabRenderer")?.obj("content")?.obj("sectionListRenderer")
            ?: root.obj("continuationContents")?.obj("sectionListContinuation")
            ?: root.obj("continuationContents")?.obj("musicPlaylistShelfContinuation")
            ?: root.obj("continuationContents")?.obj("musicShelfContinuation")

        val collectedTracks = mutableListOf<HomeShelfItem>()
        val subShelves = mutableListOf<HomeShelf>()
        var continuation: String? = null

        if (sectionList != null) {
            continuation = extractContinuationToken(sectionList)
            val directItems = sectionList.arr("contents")
            if (directItems != null) {
                for (entry in directItems) {
                    val obj = entry as? JsonObject ?: continue
                    val playlistShelf = obj.obj("musicPlaylistShelfRenderer")
                    val musicShelf = obj.obj("musicShelfRenderer")
                    when {
                        playlistShelf != null -> {
                            continuation = continuation ?: extractContinuationToken(playlistShelf)
                            playlistShelf.arr("contents")?.forEach { row ->
                                parseResponsiveListItem((row as? JsonObject)?.obj("musicResponsiveListItemRenderer"), title)
                                    ?.let { collectedTracks.add(it) }
                            }
                        }
                        musicShelf != null -> {
                            continuation = continuation ?: extractContinuationToken(musicShelf)
                            val shelfTitle = musicShelf.obj("title")?.runsText().orEmpty()
                            val parsedRows = musicShelf.arr("contents")?.mapNotNull { row ->
                                parseResponsiveListItem((row as? JsonObject)?.obj("musicResponsiveListItemRenderer"), title)
                            }.orEmpty()
                            if (shelfTitle.isBlank() || parsedRows.all { it.itemType == ShelfItemType.SONG }) {
                                if (collectedTracks.isEmpty() || shelfTitle.isBlank() || shelfTitle.equals("Songs", ignoreCase = true) || shelfTitle.equals("Top songs", ignoreCase = true)) {
                                    collectedTracks.addAll(parsedRows)
                                } else {
                                    subShelves.add(HomeShelf(id = "sub_${shelfTitle.hashCode()}", title = shelfTitle, items = parsedRows))
                                }
                            } else {
                                subShelves.add(HomeShelf(id = "sub_${shelfTitle.hashCode()}", title = shelfTitle, items = parsedRows))
                            }
                        }
                        else -> {
                            // Could be carousel/grid on artist or explore pages
                            val sectionShelves = parseSectionsToShelves(JsonArray(listOf(obj)), markFirstAsHero = false)
                            sectionShelves.forEach { s ->
                                if (s.items.isNotEmpty()) {
                                    if (collectedTracks.isEmpty() && s.items.all { it.itemType == ShelfItemType.SONG }) {
                                        collectedTracks.addAll(s.items)
                                    } else {
                                        subShelves.add(s)
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Continuation of playlist/musicShelf directly
                sectionList.arr("contents")?.forEach { row ->
                    parseResponsiveListItem((row as? JsonObject)?.obj("musicResponsiveListItemRenderer"), title)
                        ?.let { collectedTracks.add(it) }
                }
            }
        }

        // Fallback if album detail uses header title as album name on tracks
        val enrichedTracks = collectedTracks.map { item ->
            if (item.itemType == ShelfItemType.SONG && item.albumName.isNullOrBlank()) {
                item.copy(
                    albumName = title,
                    albumBrowseId = item.albumBrowseId ?: browseId,
                    thumbnailUrl = item.thumbnailUrl ?: headerThumb
                )
            } else item
        }

        return BrowseCollectionDetail(
            browseId = browseId,
            title = title,
            subtitle = subtitle,
            description = description,
            thumbnailUrl = headerThumb,
            itemType = inferTypeFromBrowseId(browseId, null),
            tracks = enrichedTracks,
            subShelves = subShelves,
            continuationToken = continuation
        )
    }

    fun parseSearchSongsResponse(root: JsonObject): List<HomeShelfItem> {
        val tabs = root.obj("contents")?.obj("tabbedSearchResultsRenderer")?.arr("tabs") ?: return emptyList()
        val sectionContents = tabs.firstOrNullObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents") ?: return emptyList()

        val songs = mutableListOf<HomeShelfItem>()
        for (section in sectionContents) {
            val musicShelf = (section as? JsonObject)?.obj("musicShelfRenderer") ?: continue
            musicShelf.arr("contents")?.forEach { row ->
                val item = parseResponsiveListItem((row as? JsonObject)?.obj("musicResponsiveListItemRenderer"), null)
                if (item != null && !item.videoId.isNullOrBlank()) {
                    songs.add(item)
                }
            }
        }
        return songs
    }

    /**
     * Parses playlists (featured, community, or card shelf) from a YouTube Music `/youtubei/v1/search` payload.
     */
    fun parseSearchPlaylistsResponse(root: JsonObject, maxItems: Int = 16): List<HomeShelfItem> {
        val tabs = root.obj("contents")?.obj("tabbedSearchResultsRenderer")?.arr("tabs") ?: return emptyList()
        val sectionContents = tabs.firstOrNullObj()
            ?.obj("tabRenderer")
            ?.obj("content")
            ?.obj("sectionListRenderer")
            ?.arr("contents") ?: return emptyList()

        val playlists = mutableListOf<HomeShelfItem>()
        val seenIds = HashSet<String>()

        fun addIfPlaylist(item: HomeShelfItem?) {
            if (item == null || playlists.size >= maxItems) return
            val rawBrowseId = item.browseId?.trim().orEmpty()
            if (rawBrowseId.isBlank()) return
            val isPlaylistBrowse = rawBrowseId.startsWith("VL") ||
                rawBrowseId.startsWith("PL") ||
                rawBrowseId.startsWith("RDCLAK") ||
                rawBrowseId.startsWith("OLAK") ||
                item.itemType == ShelfItemType.PLAYLIST
            if (!isPlaylistBrowse) return
            val canonicalBrowseId = if (rawBrowseId.startsWith("PL") || rawBrowseId.startsWith("RDCLAK")) {
                "VL$rawBrowseId"
            } else {
                rawBrowseId
            }
            if (seenIds.add(canonicalBrowseId)) {
                playlists.add(
                    item.copy(
                        id = "playlist_$canonicalBrowseId",
                        itemType = ShelfItemType.PLAYLIST,
                        browseId = canonicalBrowseId,
                        videoId = null
                    )
                )
            }
        }

        for (section in sectionContents) {
            if (playlists.size >= maxItems) break
            val secObj = section as? JsonObject ?: continue

            secObj.obj("musicCardShelfRenderer")?.let { card ->
                val title = card.obj("title")?.runsText().orEmpty()
                val subtitle = card.obj("subtitle")?.runsText().orEmpty()
                val browseEp = card.obj("title")?.firstRunEndpoint()?.obj("browseEndpoint")
                    ?: card.obj("onTap")?.obj("browseEndpoint")
                val bId = browseEp?.str("browseId")
                    ?: card.obj("onTap")?.obj("watchPlaylistEndpoint")?.str("playlistId")?.let { "VL$it" }
                val pageType = browseEp?.obj("browseEndpointContextSupportedConfigs")
                    ?.obj("browseEndpointContextMusicConfig")
                    ?.str("pageType")
                if (!bId.isNullOrBlank() && title.isNotBlank()) {
                    val itemType = inferTypeFromBrowseId(bId, pageType)
                    if (itemType == ShelfItemType.PLAYLIST || bId.startsWith("VL") || bId.startsWith("PL") || bId.startsWith("RDCLAK")) {
                        val thumb = card.obj("thumbnail")?.let { extractThumbnailUrl(it) }
                        addIfPlaylist(
                            HomeShelfItem(
                                id = "playlist_$bId",
                                itemType = ShelfItemType.PLAYLIST,
                                title = title,
                                subtitle = subtitle,
                                browseId = bId,
                                params = browseEp?.str("params"),
                                thumbnailUrl = thumb
                            )
                        )
                    }
                }
                // Check nested contents inside card shelf
                card.arr("contents")?.forEach { row ->
                    val rObj = row as? JsonObject ?: return@forEach
                    addIfPlaylist(parseResponsiveListItem(rObj.obj("musicResponsiveListItemRenderer"), null))
                }
            }

            secObj.obj("musicShelfRenderer")?.let { musicShelf ->
                val shelfTitle = musicShelf.obj("title")?.runsText().orEmpty()
                val isPlaylistShelf = shelfTitle.contains("playlist", ignoreCase = true)
                musicShelf.arr("contents")?.forEach { row ->
                    val renderer = (row as? JsonObject)?.obj("musicResponsiveListItemRenderer") ?: return@forEach
                    val parsed = parseResponsiveListItem(renderer, null)
                    if (parsed != null) {
                        val bId = parsed.browseId.orEmpty()
                        if (isPlaylistShelf || parsed.itemType == ShelfItemType.PLAYLIST ||
                            bId.startsWith("VL") || bId.startsWith("RDCLAK") || bId.startsWith("PL")
                        ) {
                            addIfPlaylist(parsed)
                        }
                    }
                }
            }

            secObj.obj("musicCarouselShelfRenderer")?.let { carousel ->
                carousel.arr("contents")?.forEach { el ->
                    val cObj = el as? JsonObject ?: return@forEach
                    val twoRow = parseTwoRowItem(cObj.obj("musicTwoRowItemRenderer"))
                    if (twoRow != null && twoRow.itemType == ShelfItemType.PLAYLIST) {
                        addIfPlaylist(twoRow)
                    } else {
                        val listItem = parseResponsiveListItem(cObj.obj("musicResponsiveListItemRenderer"), null)
                        if (listItem != null && listItem.itemType == ShelfItemType.PLAYLIST) {
                            addIfPlaylist(listItem)
                        }
                    }
                }
            }
        }
        return playlists
    }

    private fun parseSectionsToShelves(rawSections: JsonArray, markFirstAsHero: Boolean): List<HomeShelf> {
        val shelves = mutableListOf<HomeShelf>()
        var sectionIndex = 0
        for (element in rawSections) {
            val sectionObj = element as? JsonObject ?: continue
            runCatching {
                when {
                    sectionObj.containsKey("musicCarouselShelfRenderer") -> {
                        val renderer = sectionObj.obj("musicCarouselShelfRenderer") ?: return@runCatching
                        parseCarouselShelf(renderer, index = sectionIndex++, isHero = markFirstAsHero && shelves.isEmpty())
                            ?.let { if (it.items.isNotEmpty()) shelves.add(it) }
                    }
                    sectionObj.containsKey("musicShelfRenderer") -> {
                        val renderer = sectionObj.obj("musicShelfRenderer") ?: return@runCatching
                        parseMusicShelf(renderer, index = sectionIndex++)
                            ?.let { if (it.items.isNotEmpty()) shelves.add(it) }
                    }
                    sectionObj.containsKey("gridRenderer") || sectionObj.containsKey("musicGridRenderer") -> {
                        val renderer = sectionObj.obj("gridRenderer") ?: sectionObj.obj("musicGridRenderer") ?: return@runCatching
                        parseGridShelf(renderer, index = sectionIndex++)
                            ?.let { if (it.items.isNotEmpty()) shelves.add(it) }
                    }
                    sectionObj.containsKey("itemSectionRenderer") -> {
                        val nested = sectionObj.obj("itemSectionRenderer")?.arr("contents") ?: return@runCatching
                        shelves.addAll(parseSectionsToShelves(nested, markFirstAsHero = false))
                    }
                }
            }
        }
        return shelves
    }

    private fun parseCarouselShelf(renderer: JsonObject, index: Int, isHero: Boolean): HomeShelf? {
        val header = renderer.obj("header")?.obj("musicCarouselShelfBasicHeaderRenderer")
        val title = header?.obj("title")?.runsText()?.ifBlank { null } ?: "Recommended"
        val subtitle = header?.obj("strapline")?.runsText()?.ifBlank { null }
        val moreEndpoint = header?.obj("moreContentButton")
            ?.obj("buttonRenderer")
            ?.obj("navigationEndpoint")
            ?.obj("browseEndpoint")
            ?: header?.obj("title")?.firstRunEndpoint()?.obj("browseEndpoint")
        val browseId = moreEndpoint?.str("browseId")
        val params = moreEndpoint?.str("params")

        val items = renderer.arr("contents")?.mapIndexedNotNull { idx, elem ->
            runCatching {
                val obj = elem as? JsonObject ?: return@runCatching null
                when {
                    obj.containsKey("musicTwoRowItemRenderer") ->
                        parseTwoRowItem(obj.obj("musicTwoRowItemRenderer"))
                    obj.containsKey("musicResponsiveListItemRenderer") ->
                        parseResponsiveListItem(obj.obj("musicResponsiveListItemRenderer"), null)
                    else -> null
                }
            }.getOrNull()
        }.orEmpty()

        return HomeShelf(
            id = "shelf_${index}_${title.hashCode()}",
            title = title,
            subtitle = subtitle,
            browseId = browseId,
            params = params,
            isHeroStyle = isHero && items.firstOrNull()?.itemType != ShelfItemType.SONG,
            items = items
        )
    }

    private fun parseMusicShelf(renderer: JsonObject, index: Int): HomeShelf? {
        val title = renderer.obj("title")?.runsText()?.ifBlank { null } ?: "Quick Picks"
        val bottomEndpoint = renderer.obj("bottomEndpoint")?.obj("browseEndpoint")
            ?: renderer.obj("title")?.firstRunEndpoint()?.obj("browseEndpoint")
        val items = renderer.arr("contents")?.mapNotNull { elem ->
            runCatching {
                val obj = elem as? JsonObject ?: return@runCatching null
                parseResponsiveListItem(obj.obj("musicResponsiveListItemRenderer"), null)
            }.getOrNull()
        }.orEmpty()

        return HomeShelf(
            id = "shelf_${index}_${title.hashCode()}",
            title = title,
            browseId = bottomEndpoint?.str("browseId"),
            params = bottomEndpoint?.str("params"),
            isHeroStyle = false,
            items = items
        )
    }

    private fun parseGridShelf(renderer: JsonObject, index: Int): HomeShelf? {
        val title = renderer.obj("header")?.obj("gridHeaderRenderer")?.obj("title")?.runsText()?.ifBlank { null } ?: "Explore"
        val items = renderer.arr("items")?.mapNotNull { elem ->
            runCatching {
                val obj = elem as? JsonObject ?: return@runCatching null
                parseTwoRowItem(obj.obj("musicTwoRowItemRenderer"))
            }.getOrNull()
        }.orEmpty()

        return HomeShelf(
            id = "grid_${index}_${title.hashCode()}",
            title = title,
            items = items
        )
    }

    private fun parseTwoRowItem(renderer: JsonObject?): HomeShelfItem? {
        if (renderer == null) return null
        val title = renderer.obj("title")?.runsText()?.ifBlank { null } ?: return null
        val subtitleRuns = renderer.obj("subtitle")?.arr("runs")
        val subtitle = subtitleRuns?.runsText().orEmpty()
        val thumb = renderer.obj("thumbnailRenderer")?.let { extractThumbnailUrl(it) }
            ?: extractThumbnailUrl(renderer)

        val nav = renderer.obj("navigationEndpoint")
        val overlayWatchId = renderer.obj("overlay")
            ?.obj("musicItemThumbnailOverlayRenderer")
            ?.obj("content")
            ?.obj("musicPlayButtonRenderer")
            ?.obj("playNavigationEndpoint")
            ?.obj("watchEndpoint")
            ?.str("videoId")

        val directVideoId = nav?.obj("watchEndpoint")?.str("videoId") ?: overlayWatchId
        val browseEp = nav?.obj("browseEndpoint")
        val browseId = browseEp?.str("browseId")
        val params = browseEp?.str("params")
        val pageType = browseEp?.obj("browseEndpointContextSupportedConfigs")
            ?.obj("browseEndpointContextMusicConfig")
            ?.str("pageType")

        val itemType = if (!directVideoId.isNullOrBlank() && browseId.isNullOrBlank()) {
            ShelfItemType.SONG
        } else {
            inferTypeFromBrowseId(browseId, pageType)
        }

        val artists = extractArtistsFromRuns(subtitleRuns)
        val durationText = extractDurationText(subtitleRuns)
        val (menuAlbumId, menuAlbumName, menuArtists) = extractMenuLinks(renderer.obj("menu"))
        val finalArtists = if (artists.isNotEmpty()) artists else menuArtists
        val musicVideoType = extractMusicVideoType(
            nav?.obj("watchEndpoint"),
            renderer.obj("overlay")
                ?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")
                ?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")
                ?.obj("watchEndpoint")
        )
        val hasVideo = if (itemType == ShelfItemType.SONG) {
            inferHasVideo(musicVideoType, renderer.obj("thumbnailRenderer") ?: renderer)
        } else {
            null
        }

        val id = directVideoId ?: browseId ?: "${title.hashCode()}_${subtitle.hashCode()}"
        return HomeShelfItem(
            id = "${itemType.name.lowercase()}_$id",
            itemType = itemType,
            title = title,
            subtitle = subtitle,
            videoId = directVideoId,
            browseId = browseId,
            params = params,
            artists = finalArtists,
            albumName = menuAlbumName,
            albumBrowseId = menuAlbumId,
            thumbnailUrl = thumb,
            durationText = durationText,
            durationMs = parseDurationMs(durationText),
            isExplicit = hasExplicitBadge(renderer),
            hasVideo = hasVideo
        )
    }

    private fun parseResponsiveListItem(renderer: JsonObject?, fallbackAlbum: String?): HomeShelfItem? {
        if (renderer == null) return null
        val flexColumns = renderer.arr("flexColumns") ?: return null
        val col0Runs = flexColumns.getOrNull(0)?.asObj()?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.arr("runs")
        val title = col0Runs?.runsText()?.ifBlank { null } ?: return null

        val col1Runs = flexColumns.getOrNull(1)?.asObj()?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.arr("runs")
        val col2Runs = flexColumns.getOrNull(2)?.asObj()?.obj("musicResponsiveListItemFlexColumnRenderer")?.obj("text")?.arr("runs")
        val fixedRuns = renderer.arr("fixedColumns")?.firstOrNullObj()
            ?.obj("musicResponsiveListItemFixedColumnRenderer")?.obj("text")?.arr("runs")

        val allSecondaryRuns = JsonArray((col1Runs?.toList().orEmpty()) + (col2Runs?.toList().orEmpty()))
        val subtitle = col1Runs?.runsText().orEmpty()

        val videoId = renderer.obj("playlistItemData")?.str("videoId")
            ?: renderer.obj("overlay")?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")?.obj("watchEndpoint")?.str("videoId")
            ?: col0Runs.firstRunEndpoint()?.obj("watchEndpoint")?.str("videoId")
            ?: renderer.obj("navigationEndpoint")?.obj("watchEndpoint")?.str("videoId")

        val browseEp = renderer.obj("navigationEndpoint")?.obj("browseEndpoint")
            ?: col0Runs.firstRunEndpoint()?.obj("browseEndpoint")
        val browseId = browseEp?.str("browseId")
        val pageType = browseEp?.obj("browseEndpointContextSupportedConfigs")
            ?.obj("browseEndpointContextMusicConfig")
            ?.str("pageType")

        val itemType = if (!videoId.isNullOrBlank()) {
            ShelfItemType.SONG
        } else {
            inferTypeFromBrowseId(browseId, pageType)
        }

        val thumb = renderer.obj("thumbnail")?.let { extractThumbnailUrl(it) }
        val artists = extractArtistsFromRuns(allSecondaryRuns)
        val (albumBrowse, albumTitle) = extractAlbumFromRuns(allSecondaryRuns)
        val (menuAlbumId, menuAlbumName, menuArtists) = extractMenuLinks(renderer.obj("menu"))

        val durationText = extractDurationText(fixedRuns)
            ?: extractDurationText(col2Runs)
            ?: extractDurationText(col1Runs)

        val finalArtists = if (artists.isNotEmpty()) artists else menuArtists
        val finalAlbumName = albumTitle ?: menuAlbumName ?: fallbackAlbum
        val finalAlbumId = albumBrowse ?: menuAlbumId
        val stableId = videoId ?: browseId ?: "${title.hashCode()}_${subtitle.hashCode()}"
        val musicVideoType = extractMusicVideoType(
            renderer.obj("overlay")?.obj("musicItemThumbnailOverlayRenderer")
                ?.obj("content")?.obj("musicPlayButtonRenderer")
                ?.obj("playNavigationEndpoint")?.obj("watchEndpoint"),
            col0Runs.firstRunEndpoint()?.obj("watchEndpoint"),
            renderer.obj("navigationEndpoint")?.obj("watchEndpoint")
        )
        val hasVideo = if (itemType == ShelfItemType.SONG) {
            inferHasVideo(musicVideoType, renderer.obj("thumbnail"))
        } else {
            null
        }

        return HomeShelfItem(
            id = "${itemType.name.lowercase()}_$stableId",
            itemType = itemType,
            title = title,
            subtitle = subtitle.ifBlank { finalArtists.joinToString(", ") { it.name } },
            videoId = videoId,
            browseId = browseId,
            params = browseEp?.str("params"),
            artists = finalArtists,
            albumName = finalAlbumName,
            albumBrowseId = finalAlbumId,
            thumbnailUrl = thumb,
            durationText = durationText,
            durationMs = parseDurationMs(durationText),
            isExplicit = hasExplicitBadge(renderer),
            hasVideo = hasVideo
        )
    }

    private fun extractArtistsFromRuns(runs: JsonArray?): List<ArtistRef> {
        if (runs == null) return emptyList()
        val found = mutableListOf<ArtistRef>()
        for (el in runs) {
            val obj = el as? JsonObject ?: continue
            val text = obj.str("text")?.trim().orEmpty()
            if (text.isBlank() || text == "•" || text == "," || text == "&" || durationRegex.matches(text)) continue
            val browseEp = obj.obj("navigationEndpoint")?.obj("browseEndpoint")
            val bId = browseEp?.str("browseId")
            val pageType = browseEp?.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")
                ?.str("pageType")
            if (pageType == "MUSIC_PAGE_TYPE_ARTIST" || (bId != null && bId.startsWith("UC"))) {
                found.add(ArtistRef(name = text, browseId = bId))
            }
        }
        if (found.isEmpty()) {
            // Fallback: first non-bullet run that isn't a duration or album/song keyword
            val firstSegment = runs.runsText()
                .split("•")
                .map { it.trim() }
                .firstOrNull { seg ->
                    seg.isNotBlank() &&
                        !durationRegex.matches(seg) &&
                        !seg.equals("Song", ignoreCase = true) &&
                        !seg.equals("Album", ignoreCase = true) &&
                        !seg.equals("Playlist", ignoreCase = true) &&
                        !seg.equals("Single", ignoreCase = true) &&
                        !seg.equals("EP", ignoreCase = true)
                }
            if (!firstSegment.isNullOrBlank()) {
                found.add(ArtistRef(name = firstSegment, browseId = null))
            }
        }
        return found.distinctBy { it.name }
    }

    private fun extractAlbumFromRuns(runs: JsonArray?): Pair<String?, String?> {
        if (runs == null) return null to null
        for (el in runs) {
            val obj = el as? JsonObject ?: continue
            val text = obj.str("text")?.trim().orEmpty()
            val browseEp = obj.obj("navigationEndpoint")?.obj("browseEndpoint") ?: continue
            val bId = browseEp.str("browseId")
            val pageType = browseEp.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")
                ?.str("pageType")
            if (pageType == "MUSIC_PAGE_TYPE_ALBUM" || (bId != null && (bId.startsWith("MPRE") || bId.startsWith("OLAK")))) {
                return bId to text
            }
        }
        return null to null
    }

    private data class MenuLinks(
        val albumBrowseId: String? = null,
        val albumName: String? = null,
        val artists: List<ArtistRef> = emptyList()
    )

    private fun extractMenuLinks(menuObj: JsonObject?): MenuLinks {
        val items = menuObj?.obj("menuRenderer")?.arr("items") ?: return MenuLinks()
        var albumId: String? = null
        val artists = mutableListOf<ArtistRef>()
        for (el in items) {
            val navItem = (el as? JsonObject)?.obj("menuNavigationItemRenderer") ?: continue
            val browseEp = navItem.obj("navigationEndpoint")?.obj("browseEndpoint") ?: continue
            val bId = browseEp.str("browseId") ?: continue
            val pageType = browseEp.obj("browseEndpointContextSupportedConfigs")
                ?.obj("browseEndpointContextMusicConfig")
                ?.str("pageType")
            val iconType = navItem.obj("icon")?.str("iconType").orEmpty()
            when {
                pageType == "MUSIC_PAGE_TYPE_ALBUM" || iconType == "ALBUM" -> if (albumId == null) albumId = bId
                pageType == "MUSIC_PAGE_TYPE_ARTIST" || iconType == "ARTIST" -> {
                    val label = navItem.obj("text")?.runsText().orEmpty()
                        .removePrefix("Go to artist").trim()
                    if (label.isNotBlank()) artists.add(ArtistRef(label, bId))
                }
            }
        }
        return MenuLinks(albumBrowseId = albumId, albumName = null, artists = artists)
    }

    private fun extractDurationText(runs: JsonArray?): String? {
        if (runs == null) return null
        for (el in runs) {
            val text = (el as? JsonObject)?.str("text")?.trim() ?: continue
            if (durationRegex.matches(text)) return text
        }
        return null
    }

    fun parseDurationMs(durationText: String?): Long {
        if (durationText.isNullOrBlank()) return 0L
        val parts = durationText.trim().split(":").mapNotNull { it.toLongOrNull() }
        return when (parts.size) {
            2 -> (parts[0] * 60 + parts[1]) * 1000L
            3 -> (parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000L
            else -> 0L
        }
    }

    private fun inferTypeFromBrowseId(browseId: String?, pageType: String?): ShelfItemType {
        return when {
            pageType == "MUSIC_PAGE_TYPE_ARTIST" || pageType == "MUSIC_PAGE_TYPE_USER_CHANNEL" -> ShelfItemType.ARTIST
            pageType == "MUSIC_PAGE_TYPE_ALBUM" -> ShelfItemType.ALBUM
            pageType == "MUSIC_PAGE_TYPE_PLAYLIST" -> ShelfItemType.PLAYLIST
            browseId?.startsWith("UC") == true -> ShelfItemType.ARTIST
            browseId?.startsWith("MPRE") == true || browseId?.startsWith("OLAK") == true -> ShelfItemType.ALBUM
            else -> ShelfItemType.PLAYLIST
        }
    }

    private fun extractContinuationToken(container: JsonObject): String? {
        val arr = container.arr("continuations") ?: return null
        for (el in arr) {
            val obj = el as? JsonObject ?: continue
            val token = obj.obj("nextContinuationData")?.str("continuation")
                ?: obj.obj("reloadContinuationData")?.str("continuation")
            if (!token.isNullOrBlank()) return token
        }
        return null
    }

    private fun extractThumbnailUrl(container: JsonObject): String? {
        return extractBestThumbnailObj(container)
            ?.str("url")
            ?.let { raw ->
                if (raw.startsWith("//")) "https:$raw" else raw
            }
    }

    private fun extractBestThumbnailObj(container: JsonObject?): JsonObject? {
        if (container == null) return null
        val direct = container.obj("musicThumbnailRenderer")?.obj("thumbnail")?.arr("thumbnails")?.bestThumbObj()
        if (direct != null) return direct
        val cropped = container.obj("croppedSquareThumbnailRenderer")?.obj("thumbnail")?.arr("thumbnails")?.bestThumbObj()
        if (cropped != null) return cropped
        return container.obj("thumbnail")?.obj("musicThumbnailRenderer")?.obj("thumbnail")?.arr("thumbnails")?.bestThumbObj()
            ?: container.obj("thumbnail")?.arr("thumbnails")?.bestThumbObj()
    }

    private fun extractMusicVideoType(vararg watchEndpoints: JsonObject?): String? {
        for (ep in watchEndpoints) {
            val type = ep?.obj("watchEndpointMusicSupportedConfigs")
                ?.obj("watchEndpointMusicConfig")
                ?.str("musicVideoType")
                ?.trim()
            if (!type.isNullOrBlank()) return type
        }
        return null
    }

    private fun inferHasVideo(musicVideoType: String?, thumbnailContainer: JsonObject?): Boolean? {
        when (musicVideoType) {
            "MUSIC_VIDEO_TYPE_OMV",
            "MUSIC_VIDEO_TYPE_UGC",
            "MUSIC_VIDEO_TYPE_LIVE",
            "MUSIC_VIDEO_TYPE_PODCAST_EPISODE" -> return true
            "MUSIC_VIDEO_TYPE_ATV" -> return false
        }
        val thumb = extractBestThumbnailObj(thumbnailContainer) ?: return null
        val w = thumb.int("width") ?: 0
        val h = thumb.int("height") ?: 0
        if (w <= 0 || h <= 0) return null
        return when {
            YouTubeVideoSearchHelper.isLikelySquareArtTrackVideo(w, h) -> false
            w.toFloat() / h.toFloat() >= 1.25f -> true
            else -> null
        }
    }

    private fun hasExplicitBadge(renderer: JsonObject): Boolean {
        val badges = renderer.arr("subtitleBadges") ?: renderer.arr("badges") ?: return false
        return badges.any { el ->
            (el as? JsonObject)?.obj("musicInlineBadgeRenderer")?.obj("icon")?.str("iconType") == "MUSIC_EXPLICIT_BADGE"
        }
    }

    private fun JsonArray.bestThumbObj(): JsonObject? {
        return mapNotNull { it as? JsonObject }
            .maxByOrNull { it.int("width") ?: 0 }
    }

    private fun JsonArray.bestThumbUrl(): String? {
        return mapNotNull { it as? JsonObject }
            .maxByOrNull { it.int("width") ?: 0 }
            ?.str("url")
            ?.let { raw ->
                if (raw.startsWith("//")) "https:$raw" else raw
            }
    }

    private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
    private fun JsonObject.arr(key: String): JsonArray? = this[key] as? JsonArray
    private fun JsonObject.str(key: String): String? = this[key]?.jsonPrimitive?.contentOrNull
    private fun JsonObject.int(key: String): Int? = this[key]?.jsonPrimitive?.intOrNull
    private fun JsonElement.asObj(): JsonObject? = this as? JsonObject
    private fun JsonArray.firstOrNullObj(): JsonObject? = firstOrNull() as? JsonObject

    private fun JsonObject.runsText(): String = arr("runs")?.runsText() ?: str("simpleText").orEmpty()
    private fun JsonArray.runsText(): String = mapNotNull { (it as? JsonObject)?.str("text") }.joinToString("")
    private fun JsonObject.firstRunEndpoint(): JsonObject? = arr("runs")?.firstOrNullObj()?.obj("navigationEndpoint")
    private fun JsonArray.firstRunEndpoint(): JsonObject? = firstOrNullObj()?.obj("navigationEndpoint")
}
