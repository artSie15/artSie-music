package com.example.data.model

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
enum class SourceType {
    LOCAL,
    STREAMING,
    ADDON,
    RADIO
}

@Serializable
enum class AudioCodec(val label: String, val isLossless: Boolean) {
    FLAC("FLAC", true),
    ALAC("ALAC", true),
    WAV("WAV", true),
    AIFF("AIFF", true),
    OPUS("Opus", false),
    MP3("MP3", false),
    M4A("AAC/M4A", false),
    WEBM("WebM", false),
    HLS("HLS", false),
    UNKNOWN("Audio", false);

    companion object {
        fun fromExtensionOrMime(extOrMime: String): AudioCodec {
            val lower = extOrMime.lowercase()
            return when {
                lower.contains("flac") -> FLAC
                lower.contains("alac") -> ALAC
                lower.contains("wav") || lower.contains("wave") -> WAV
                lower.contains("aiff") || lower.contains("aif") -> AIFF
                lower.contains("opus") -> OPUS
                lower.contains("mp3") || lower.contains("mpeg") -> MP3
                lower.contains("m4a") || lower.contains("aac") || lower.contains("mp4") -> M4A
                lower.contains("webm") -> WEBM
                lower.contains("m3u8") || lower.contains("hls") -> HLS
                else -> UNKNOWN
            }
        }
    }
}

@Entity(tableName = "tracks")
@Serializable
data class Track(
    @PrimaryKey val id: String,
    val title: String,
    val artist: String,
    val albumArtist: String = artist,
    val album: String = "Single",
    val trackNumber: Int = 1,
    val durationMs: Long = 0L,
    val uri: String,
    val artworkUri: String? = null,
    val folderPath: String = "",
    val fileName: String = "",
    val sourceType: SourceType = SourceType.LOCAL,
    val codec: AudioCodec = AudioCodec.FLAC,
    val sampleRateHz: Int = 44100,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 1411,
    val channels: Int = 2,
    val isLiked: Boolean = false,
    val likeOrder: Int = 0,
    val isHidden: Boolean = false,
    val playCount: Int = 0,
    val skipCount: Int = 0,
    val lastPlayedAt: Long = 0L,
    val addedAt: Long = System.currentTimeMillis(),
    val lyricsOffsetMs: Long = 0L,
    val videoStreamUrl: String? = null,
    val upgradeFlacUri: String? = null,
    val genre: String = "Audiophile",
    val year: Int = 2025
) {
    val isLossless: Boolean
        get() = codec.isLossless

    val isHiRes: Boolean
        get() = bitDepth >= 24 || sampleRateHz >= 88200

    val openMusicProvider: OpenMusicProvider?
        get() = OpenMusicProvider.fromTrackIdOrUri(id, uri)

    val isOpenMusicTrack: Boolean
        get() = openMusicProvider != null

    val openMusicCacheId: String?
        get() = if (isOpenMusicTrack) id.trim().takeIf { it.isNotBlank() } else null

    val onlineSourceDisplayName: String?
        get() = openMusicProvider?.displayName ?: if (isYouTubeMusicTrack) "Y Music" else null

    val isYouTubeMusicTrack: Boolean
        get() = !isOpenMusicTrack && (
            id.startsWith("ytm_") ||
                uri.startsWith("ytm://") ||
                uri.contains("/streams/") ||
                folderPath.equals("Online Music", ignoreCase = true) ||
                folderPath.equals("Y Music", ignoreCase = true) ||
                folderPath.equals("YouTube Music", ignoreCase = true)
            )

    /**
     * True when this track's own [uri] points directly to a video container (e.g. local/offline
     * MP4/MKV/MOV/3GP/video-WebM or a MediaStore video URI) that can render frames directly in
     * PlayerView without needing a separate remote video stream resolution.
     */
    val hasDirectVideoContainer: Boolean
        get() {
            val cleanUri = uri.substringBefore('?').substringBefore('#').lowercase()
            val cleanQuery = uri.substringAfter('?', "").lowercase()
            if (cleanUri.startsWith("content://media/") && cleanUri.contains("/video/")) return true
            if (cleanQuery.contains("mime=video%2f") || cleanQuery.contains("mime=video/")) return true
            if (VIDEO_ONLY_ITAG_REGEX.containsMatchIn(uri)) return true
            if (isYouTubeMusicTrack && (cleanUri.startsWith("http://") || cleanUri.startsWith("https://"))) {
                // Online YouTube streams are audio-only unless itag/mime explicitly marks muxed video
                return false
            }
            val fileExt = fileName.substringAfterLast('.', "").lowercase()
            val uriExt = cleanUri.substringAfterLast('/', "").substringAfterLast('.', "")
            val isLocalScheme = cleanUri.startsWith("file://") ||
                cleanUri.startsWith("content://") ||
                cleanUri.startsWith("/")
            val isVerifiedWebmVideo = (uriExt == "webm" || fileExt == "webm") &&
                videoStreamUrl?.trim()?.equals(uri.trim(), ignoreCase = true) == true
            return if (isLocalScheme) {
                uriExt in LOCAL_VIDEO_EXTENSIONS ||
                    (fileExt in LOCAL_VIDEO_EXTENSIONS && codec != AudioCodec.OPUS) ||
                    isVerifiedWebmVideo
            } else {
                uriExt in STREAM_VIDEO_EXTENSIONS
            }
        }

    /**
     * True when [videoStreamUrl] holds a direct playable video URL (not an HTML watch page).
     */
    val hasDirectPlayableVideoUrl: Boolean
        get() {
            val v = videoStreamUrl?.trim().orEmpty()
            if (v.isBlank()) return false
            val lower = v.lowercase()
            if (lower.contains("youtube.com/watch") || lower.contains("youtu.be/")) return false
            return lower.startsWith("https://") ||
                lower.startsWith("http://") ||
                lower.startsWith("file://") ||
                lower.startsWith("content://")
        }

    /**
     * True when this track points to a local/offline video container file on device storage.
     */
    val isLocalVideoFile: Boolean
        get() {
            val cleanUri = uri.substringBefore('?').substringBefore('#').lowercase()
            val isLocalUri = cleanUri.startsWith("file://") ||
                cleanUri.startsWith("content://") ||
                cleanUri.startsWith("/")
            return isLocalUri && !isUnresolvedRemoteUri && hasDirectVideoContainer
        }

    /**
     * True when the Now Playing audio/video switch should be offered for this track:
     * local/offline video containers, online YouTube Music tracks, or tracks with a direct playable video URL.
     */
    val canPlayVideoMode: Boolean
        get() = isLocalVideoFile || isYouTubeMusicTrack || hasDirectPlayableVideoUrl

    /**
     * Token-free, stable logical URI safe to store in recent plays, Room, and download records.
     */
    val canonicalStableUri: String
        get() = when {
            isUnresolvedRemoteUri -> uri
            openMusicProvider == OpenMusicProvider.JAMENDO -> {
                val clean = id.removePrefix("jam_").trim()
                if (clean.isNotBlank()) "jam://track/$clean" else uri
            }
            openMusicProvider == OpenMusicProvider.SUBSONIC -> {
                val clean = id.removePrefix("sub_").trim()
                if (clean.isNotBlank()) "sub://track/$clean" else uri
            }
            openMusicProvider == OpenMusicProvider.JELLYFIN -> {
                val clean = id.removePrefix("jf_").trim()
                if (clean.isNotBlank()) "jf://track/$clean" else uri
            }
            openMusicProvider == OpenMusicProvider.INTERNET_ARCHIVE -> {
                archiveHttpToLogicalUri(uri) ?: run {
                    val item = id.removePrefix("ia_").substringBeforeLast('_').trim()
                    if (item.isNotBlank()) "ia://item/$item" else uri
                }
            }
            isYouTubeMusicTrack && id.startsWith("ytm_") -> {
                val vid = id.removePrefix("ytm_").trim()
                if (vid.isNotBlank()) "ytm://play/$vid" else uri
            }
            else -> uri
        }

    val isUnresolvedRemoteUri: Boolean
        get() = uri.startsWith("ytm://") ||
            uri.startsWith("ia://") ||
            uri.startsWith("jam://") ||
            uri.startsWith("sub://") ||
            uri.startsWith("jf://")

    val isResolvableOnlineTrack: Boolean
        get() = isOpenMusicTrack || isYouTubeMusicTrack

    val onlineSourceBadge: String?
        get() = openMusicProvider?.badge ?: if (isYouTubeMusicTrack) "Y" else null

    val formatBadge: String
        get() = buildString {
            append(codec.label)
            if (bitDepth > 0 && sampleRateHz > 0) {
                val khz = if (sampleRateHz % 1000 == 0) {
                    "${sampleRateHz / 1000}"
                } else {
                    String.format(java.util.Locale.US, "%.1f", sampleRateHz / 1000f)
                }
                append(" ${bitDepth}b/${khz}kHz")
            }
        }

    companion object {
        private val LOCAL_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mkv", "mov", "3gp")
        private val STREAM_VIDEO_EXTENSIONS = setOf("mp4", "m4v", "mkv", "mov", "3gp")
        private val VIDEO_ONLY_ITAG_REGEX = Regex("""(?:[?&]itag=|/itag/)(?:18|22|37|38|43|44|45|46|59|78)(?:[&/]|$)""")
    }
}
