package com.example.data.model

import java.net.InetAddress
import java.net.URI
import java.util.Locale

enum class OpenMusicProvider(
    val id: String,
    val badge: String,
    val displayName: String,
    val shortName: String,
    val uriPrefix: String
) {
    INTERNET_ARCHIVE("ia", "IA", "Internet Archive", "Archive", "ia://"),
    JAMENDO("jam", "JAM", "Jamendo", "Jamendo", "jam://"),
    SUBSONIC("sub", "SUB", "Navidrome / Subsonic", "Subsonic", "sub://"),
    JELLYFIN("jf", "JF", "Jellyfin", "Jellyfin", "jf://");

    val idPrefix: String get() = "${id}_"

    companion object {
        fun fromId(raw: String?): OpenMusicProvider? {
            val clean = raw?.trim()?.lowercase(Locale.US) ?: return null
            return entries.firstOrNull { it.id == clean }
        }

        fun fromTrackIdOrUri(id: String, uri: String): OpenMusicProvider? {
            val lowerUri = uri.lowercase(Locale.US)
            entries.firstOrNull { lowerUri.startsWith(it.uriPrefix) }?.let { return it }
            val lowerId = id.lowercase(Locale.US)
            return entries.firstOrNull { lowerId.startsWith(it.idPrefix) }
        }
    }
}

/**
 * Safe, non-secret snapshot of configured music sources for UI rendering.
 * Never exposes passwords, access tokens, or API keys.
 */
data class MusicSourcesState(
    val internetArchiveEnabled: Boolean = false,
    val jamendoConfigured: Boolean = false,
    val jamendoEnabled: Boolean = false,
    val subsonicConfigured: Boolean = false,
    val subsonicEnabled: Boolean = false,
    val subsonicServerUrl: String = "",
    val subsonicUsername: String = "",
    val subsonicServerLabel: String = "",
    val jellyfinConfigured: Boolean = false,
    val jellyfinEnabled: Boolean = false,
    val jellyfinServerUrl: String = "",
    val jellyfinUsername: String = "",
    val jellyfinServerLabel: String = ""
) {
    val activeProviders: List<OpenMusicProvider>
        get() = buildList {
            if (internetArchiveEnabled) add(OpenMusicProvider.INTERNET_ARCHIVE)
            if (jamendoConfigured && jamendoEnabled) add(OpenMusicProvider.JAMENDO)
            if (subsonicConfigured && subsonicEnabled) add(OpenMusicProvider.SUBSONIC)
            if (jellyfinConfigured && jellyfinEnabled) add(OpenMusicProvider.JELLYFIN)
        }

    val activeCount: Int get() = activeProviders.size
    val hasAnyActive: Boolean get() = activeCount > 0
}

data class SubsonicCredentials(
    val baseUrl: String,
    val username: String,
    val password: String,
    val enabled: Boolean,
    val serverLabel: String = ""
)

data class JellyfinCredentials(
    val baseUrl: String,
    val username: String,
    val userId: String,
    val accessToken: String,
    val deviceId: String,
    val enabled: Boolean,
    val serverLabel: String = ""
)

data class SourceTestResult(
    val provider: OpenMusicProvider,
    val ok: Boolean,
    val message: String,
    val serverLabel: String? = null
)

data class ResolvedAudioStream(
    val streamUrl: String,
    val fallbackStreamUrls: List<String> = emptyList(),
    val downloadUrl: String? = streamUrl,
    val downloadAllowed: Boolean = true,
    val downloadBlockedReason: String? = null,
    val codec: AudioCodec = AudioCodec.MP3,
    val sampleRateHz: Int = 44100,
    val bitDepth: Int = 16,
    val bitrateKbps: Int = 192,
    val durationMs: Long = 0L,
    val fileName: String? = null
)

data class OpenMusicFeedResult(
    val feed: HomeFeedData,
    val fromCache: Boolean = false,
    val staleWarning: String? = null
)

/**
 * Validates and normalizes user-supplied self-hosted server URLs and external stream URLs.
 */
object ServerUrlValidator {
    fun normalizeBaseUrl(raw: String): Result<String> {
        val trimmed = raw.trim()
        if (trimmed.isBlank()) {
            return Result.failure(IllegalArgumentException("Enter a server URL (e.g. https://music.example.com)."))
        }
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 || it.code == 0x7F }) {
            return Result.failure(IllegalArgumentException("Server URL cannot contain spaces or control characters."))
        }
        val withScheme = if ("://" in trimmed) trimmed else "https://$trimmed"
        val uri = runCatching { URI(withScheme) }.getOrElse {
            return Result.failure(IllegalArgumentException("Enter a valid http:// or https:// server URL."))
        }
        val scheme = uri.scheme?.lowercase(Locale.US)
        if (scheme != "https" && scheme != "http") {
            return Result.failure(IllegalArgumentException("Only http:// and https:// server URLs are supported."))
        }
        if (!uri.rawUserInfo.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Enter username and password in the fields below, not in the URL."))
        }
        val host = uri.host?.trim()?.lowercase(Locale.US)
        if (host.isNullOrBlank()) {
            return Result.failure(IllegalArgumentException("Server URL must include a valid hostname or IP address."))
        }
        if (host == "0.0.0.0" || host == "169.254.169.254" || host == "[::]" || host == "metadata.google.internal") {
            return Result.failure(IllegalArgumentException("That server address is not allowed."))
        }
        val port = uri.port
        if (port != -1 && port !in 1..65535) {
            return Result.failure(IllegalArgumentException("Server port must be between 1 and 65535."))
        }
        val cleanPath = uri.rawPath.orEmpty().trimEnd('/')
        if (cleanPath.contains("..")) {
            return Result.failure(IllegalArgumentException("Server URL path cannot contain '..'."))
        }
        val formattedHost = if (host.contains(':') && !host.startsWith("[")) "[$host]" else host
        val isDefaultPort = (scheme == "https" && port == 443) || (scheme == "http" && port == 80) || port == -1
        val portPart = if (isDefaultPort) "" else ":$port"
        return Result.success("$scheme://$formattedHost$portPart$cleanPath")
    }

    fun isSafeHttpUrl(raw: String?): Boolean {
        val trimmed = raw?.trim() ?: return false
        if (trimmed.isEmpty() || trimmed.any { it.code < 0x20 || it.code == 0x7F }) return false
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "https" && scheme != "http") return false
        return !uri.host.isNullOrBlank()
    }

    fun isCleartextPublicUrl(raw: String): Boolean {
        val normalized = normalizeBaseUrl(raw).getOrNull() ?: return false
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return false
        if (!uri.scheme.equals("http", ignoreCase = true)) return false
        val host = uri.host?.trim()?.removePrefix("[")?.removeSuffix("]")?.lowercase(Locale.US) ?: return false
        return !isLikelyLocalHost(host)
    }

    fun isLikelyLocalHost(host: String): Boolean {
        val lower = host.trim().lowercase(Locale.US)
        if (lower == "localhost" || lower.endsWith(".local") || lower.endsWith(".lan") || lower.endsWith(".home") || lower.endsWith(".internal") || lower.endsWith(".ts.net")) {
            return true
        }
        if (lower == "::1" || lower == "127.0.0.1") return true
        // Numeric IPv4/IPv6 check without triggering DNS lookup
        val isNumericLiteral = lower.all { it.isDigit() || it == '.' } || lower.contains(':')
        if (!isNumericLiteral) return false
        val addr = runCatching { InetAddress.getByName(lower) }.getOrNull() ?: return false
        return addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress
    }

    /**
     * Returns canonical `scheme://host:effectivePort` for strict credential-origin matching.
     */
    fun originKey(rawUrl: String): String? {
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase(Locale.US) ?: return null
        if (scheme != "http" && scheme != "https") return null
        val host = uri.host?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotBlank() } ?: return null
        val port = when {
            uri.port in 1..65535 -> uri.port
            scheme == "https" -> 443
            else -> 80
        }
        return "$scheme://$host:$port"
    }

    fun sameOrigin(baseUrl: String, targetUrl: String): Boolean {
        val a = originKey(baseUrl) ?: return false
        val b = originKey(targetUrl) ?: return false
        return a == b
    }

    fun redactForLog(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        val qIdx = trimmed.indexOf('?')
        val hIdx = trimmed.indexOf('#')
        val cut = listOf(qIdx, hIdx).filter { it >= 0 }.minOrNull() ?: return trimmed.take(180)
        return trimmed.substring(0, cut).take(180) + "?<redacted>"
    }

    fun isConfiguredClientId(raw: String?): Boolean {
        val v = raw?.trim().orEmpty()
        if (v.length < 4) return false
        val upper = v.uppercase(Locale.US)
        return !upper.contains("DEFAULT_VALUE") &&
            !upper.contains("YOUR_") &&
            !upper.contains("PLACEHOLDER") &&
            upper != "JAMENDO_CLIENT_ID" &&
            upper != "NULL"
    }
}

private val ARCHIVE_DOWNLOAD_PATH_REGEX = Regex("""^/download/([^/]+)/(.+)$""")
private val ARCHIVE_ITEMS_PATH_REGEX = Regex("""^/\d+/items/([^/]+)/(.+)$""")

internal fun archiveHttpToLogicalUri(rawUrl: String): String? {
    val uri = runCatching { URI(rawUrl.trim()) }.getOrNull() ?: return null
    val host = uri.host?.lowercase(Locale.US) ?: return null
    if (host != "archive.org" && !host.endsWith(".archive.org")) return null
    val rawPath = uri.rawPath ?: return null
    val match = ARCHIVE_DOWNLOAD_PATH_REGEX.matchEntire(rawPath)
        ?: ARCHIVE_ITEMS_PATH_REGEX.matchEntire(rawPath)
        ?: return null
    val identifier = runCatching { java.net.URLDecoder.decode(match.groupValues[1], "UTF-8") }.getOrNull()
        ?.trim()?.takeIf { it.isNotBlank() && !it.contains("..") } ?: return null
    val decodedFile = runCatching {
        java.net.URLDecoder.decode(match.groupValues[2].replace("+", "%2B"), "UTF-8")
    }.getOrNull()?.takeIf { it.isNotBlank() && !it.contains("..") } ?: return null
    val bytes = decodedFile.toByteArray(Charsets.UTF_8)
    val table = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
    val out = StringBuilder(((bytes.size + 2) / 3) * 4)
    var i = 0
    while (i < bytes.size) {
        val b0 = bytes[i].toInt() and 0xFF
        val hasB1 = i + 1 < bytes.size
        val hasB2 = i + 2 < bytes.size
        val b1 = if (hasB1) bytes[i + 1].toInt() and 0xFF else 0
        val b2 = if (hasB2) bytes[i + 2].toInt() and 0xFF else 0
        out.append(table[b0 ushr 2])
        out.append(table[((b0 and 0x03) shl 4) or (b1 ushr 4)])
        if (hasB1) out.append(table[((b1 and 0x0F) shl 2) or (b2 ushr 6)])
        if (hasB2) out.append(table[b2 and 0x3F])
        i += 3
    }
    return "ia://track/$identifier/$out"
}
