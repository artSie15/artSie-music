package com.example.data.model

import kotlinx.serialization.Serializable

@Serializable
enum class ShelfItemType {
    SONG,
    ALBUM,
    PLAYLIST,
    ARTIST
}

@Serializable
data class ArtistRef(
    val name: String,
    val browseId: String? = null
)

@Serializable
data class HomeShelfItem(
    val id: String,
    val itemType: ShelfItemType,
    val title: String,
    val subtitle: String = "",
    val videoId: String? = null,
    val browseId: String? = null,
    val params: String? = null,
    val artists: List<ArtistRef> = emptyList(),
    val albumName: String? = null,
    val albumBrowseId: String? = null,
    val thumbnailUrl: String? = null,
    val durationText: String? = null,
    val durationMs: Long = 0L,
    val isExplicit: Boolean = false,
    val sourceProvider: String? = null,
    val trackUri: String? = null,
    val shareUrl: String? = null,
    val codec: AudioCodec? = null,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int = 0,
    val releaseYear: Int = 0,
    val hasVideo: Boolean? = null
) {
    val openProvider: OpenMusicProvider?
        get() = OpenMusicProvider.fromId(sourceProvider)
            ?: trackUri?.let { OpenMusicProvider.fromTrackIdOrUri(id, it) }

    val isOpenMusic: Boolean
        get() = openProvider != null

    val primaryArtistName: String
        get() = artists.joinToString(", ") { it.name }.ifBlank {
            subtitle.substringBefore("•").trim().ifBlank { openProvider?.displayName ?: "Online Music" }
        }

    val primaryArtistBrowseId: String?
        get() = artists.firstOrNull { !it.browseId.isNullOrBlank() }?.browseId

    val trackId: String
        get() {
            val provider = openProvider
            return if (provider != null) {
                if (id.startsWith(provider.idPrefix)) id
                else "${provider.idPrefix}${(videoId ?: id).removePrefix(provider.idPrefix)}"
            } else {
                val vid = videoId ?: id
                if (vid.startsWith("ytm_")) vid else "ytm_$vid"
            }
        }

    val sourceBadge: String
        get() = openProvider?.badge ?: "Y"

    fun toTrack(
        resolvedStreamUri: String? = null,
        codec: AudioCodec? = null,
        bitrateKbps: Int? = null
    ): Track {
        val provider = openProvider
        if (provider != null) {
            val canonicalId = trackId
            val rawRef = (videoId ?: id).removePrefix(provider.idPrefix)
            val logicalUri = trackUri?.takeIf { it.isNotBlank() } ?: when (provider) {
                OpenMusicProvider.INTERNET_ARCHIVE -> "ia://item/${rawRef.substringBeforeLast('_')}"
                OpenMusicProvider.JAMENDO -> "jam://track/$rawRef"
                OpenMusicProvider.SUBSONIC -> "sub://track/$rawRef"
                OpenMusicProvider.JELLYFIN -> "jf://track/$rawRef"
            }
            val effectiveCodec = codec ?: this.codec ?: AudioCodec.MP3
            val ext = when (effectiveCodec) {
                AudioCodec.FLAC -> "flac"
                AudioCodec.MP3 -> "mp3"
                AudioCodec.OPUS -> "ogg"
                AudioCodec.WAV -> "wav"
                AudioCodec.AIFF -> "aiff"
                AudioCodec.WEBM -> "webm"
                else -> "m4a"
            }
            return Track(
                id = canonicalId,
                title = title,
                artist = primaryArtistName,
                albumArtist = primaryArtistName.substringBefore(",").trim().ifBlank { primaryArtistName },
                album = albumName?.ifBlank { null } ?: "Single",
                durationMs = durationMs.coerceAtLeast(0L),
                uri = resolvedStreamUri ?: logicalUri,
                artworkUri = thumbnailUrl,
                folderPath = provider.displayName,
                fileName = "${title.take(40).ifBlank { rawRef }}.$ext",
                sourceType = SourceType.STREAMING,
                codec = effectiveCodec,
                sampleRateHz = sampleRateHz.takeIf { it > 0 } ?: 44100,
                bitDepth = bitDepth.takeIf { it > 0 } ?: 16,
                bitrateKbps = bitrateKbps ?: this.bitrateKbps.takeIf { it > 0 } ?: if (effectiveCodec.isLossless) 1000 else 192,
                videoStreamUrl = null,
                genre = provider.displayName,
                year = releaseYear.takeIf { it in 1900..2100 } ?: 2025
            )
        }
        val vid = videoId ?: id
        val effectiveCodec = codec ?: this.codec ?: AudioCodec.OPUS
        val effectiveBitrate = bitrateKbps ?: this.bitrateKbps.takeIf { it > 0 } ?: 160
        return Track(
            id = if (vid.startsWith("ytm_")) vid else "ytm_$vid",
            title = title,
            artist = primaryArtistName,
            albumArtist = primaryArtistName,
            album = albumName?.ifBlank { null } ?: "Online Music",
            durationMs = if (durationMs > 0L) durationMs else 210_000L,
            uri = resolvedStreamUri ?: "ytm://play/${vid.removePrefix("ytm_")}",
            artworkUri = thumbnailUrl,
            folderPath = "Online Music",
            fileName = "${title.take(40)}.${if (effectiveCodec == AudioCodec.M4A) "m4a" else "opus"}",
            sourceType = SourceType.STREAMING,
            codec = effectiveCodec,
            sampleRateHz = 48000,
            bitDepth = 16,
            bitrateKbps = effectiveBitrate,
            videoStreamUrl = "https://music.youtube.com/watch?v=${vid.removePrefix("ytm_")}",
            genre = "Online Music"
        )
    }
}

fun Track.toHomeShelfItem(): HomeShelfItem {
    val provider = openMusicProvider
    val stableUri = canonicalStableUri
    val cleanVid = if (provider != null) {
        id.removePrefix(provider.idPrefix)
    } else {
        id.removePrefix("ytm_")
    }
    val artistRefs = artist.split(",")
        .mapNotNull { part -> part.trim().takeIf { it.isNotEmpty() }?.let { ArtistRef(it) } }
    val durationLabel = if (durationMs > 0L) {
        val totalSec = durationMs / 1000L
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        "$mins:${secs.toString().padStart(2, '0')}"
    } else {
        null
    }
    val resolvedShareUrl = when (provider) {
        OpenMusicProvider.INTERNET_ARCHIVE -> {
            val itemId = when {
                stableUri.startsWith("ia://track/") -> stableUri.removePrefix("ia://track/").substringBefore('/')
                stableUri.startsWith("ia://item/") -> stableUri.removePrefix("ia://item/")
                else -> cleanVid.substringBeforeLast('_')
            }.trim()
            itemId.takeIf { it.isNotBlank() }?.let {
                "https://archive.org/details/${java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")}"
            }
        }
        OpenMusicProvider.JAMENDO -> {
            val jamId = cleanVid.trim()
            jamId.takeIf { it.isNotBlank() }?.let {
                "https://www.jamendo.com/track/${java.net.URLEncoder.encode(it, "UTF-8").replace("+", "%20")}"
            }
        }
        // Never leak private self-hosted server URLs when sharing
        OpenMusicProvider.SUBSONIC, OpenMusicProvider.JELLYFIN -> null
        null -> "https://music.youtube.com/watch?v=$cleanVid"
    }
    return HomeShelfItem(
        id = id,
        itemType = ShelfItemType.SONG,
        title = title,
        subtitle = artist,
        videoId = cleanVid,
        artists = artistRefs,
        albumName = album.takeIf { it.isNotBlank() },
        thumbnailUrl = artworkUri,
        durationText = durationLabel,
        durationMs = durationMs,
        sourceProvider = provider?.id,
        trackUri = stableUri.takeIf { provider != null },
        shareUrl = resolvedShareUrl,
        codec = codec,
        sampleRateHz = sampleRateHz,
        bitDepth = bitDepth,
        bitrateKbps = bitrateKbps,
        releaseYear = year
    )
}

@Serializable
data class HomeShelf(
    val id: String,
    val title: String,
    val subtitle: String? = null,
    val browseId: String? = null,
    val params: String? = null,
    val isHeroStyle: Boolean = false,
    val items: List<HomeShelfItem> = emptyList()
)

@Serializable
data class HomeFeedData(
    val shelves: List<HomeShelf> = emptyList(),
    val continuationToken: String? = null,
    val fetchedAtMs: Long = 0L,
    val isSignedInFeed: Boolean = false
)

@Serializable
data class BrowseCollectionDetail(
    val browseId: String,
    val title: String,
    val subtitle: String = "",
    val description: String = "",
    val thumbnailUrl: String? = null,
    val itemType: ShelfItemType = ShelfItemType.PLAYLIST,
    val tracks: List<HomeShelfItem> = emptyList(),
    val subShelves: List<HomeShelf> = emptyList(),
    val continuationToken: String? = null
)

sealed interface HomeFeedUiState {
    data object Loading : HomeFeedUiState
    data class Loaded(
        val shelves: List<HomeShelf>,
        val continuationToken: String?,
        val isRefreshing: Boolean = false,
        val isLoadingMore: Boolean = false,
        val isFromCache: Boolean = false,
        val lastUpdatedMs: Long = 0L,
        val isSignedInFeed: Boolean = false,
        val errorBanner: String? = null
    ) : HomeFeedUiState

    data class Error(
        val message: String
    ) : HomeFeedUiState
}

sealed interface BrowseDetailUiState {
    data object Hidden : BrowseDetailUiState
    data class Loading(val title: String) : BrowseDetailUiState
    data class Loaded(
        val detail: BrowseCollectionDetail,
        val isLoadingMore: Boolean = false
    ) : BrowseDetailUiState
    data class Error(val title: String, val message: String, val browseId: String, val params: String?) : BrowseDetailUiState
}

@Serializable
data class OnlineMoodOption(
    val id: String,
    val label: String,
    val query: String
) {
    companion object {
        val DEFAULT_MOODS: List<OnlineMoodOption> = listOf(
            OnlineMoodOption("chill", "Chill", "chill vibes playlist"),
            OnlineMoodOption("focus", "Focus", "focus study music playlist"),
            OnlineMoodOption("workout", "Workout", "workout gym energy playlist"),
            OnlineMoodOption("happy", "Happy", "happy feel good hits playlist"),
            OnlineMoodOption("sad", "Sad", "sad acoustic heartbreak playlist"),
            OnlineMoodOption("party", "Party", "party dance hits playlist"),
            OnlineMoodOption("sleep", "Sleep", "sleep relaxing ambient playlist"),
            OnlineMoodOption("romance", "Romance", "romantic love songs playlist"),
            OnlineMoodOption("commute", "Commute", "road trip driving music playlist"),
            OnlineMoodOption("indie", "Indie", "indie alternative chill playlist")
        )
    }
}

sealed interface MoodPlaylistsUiState {
    data object Idle : MoodPlaylistsUiState
    data class Loading(val moodId: String) : MoodPlaylistsUiState
    data class Loaded(
        val moodId: String,
        val playlists: List<HomeShelfItem>
    ) : MoodPlaylistsUiState
    data class Error(val moodId: String, val message: String) : MoodPlaylistsUiState
}

