package com.example.data.remote

import com.example.data.model.AudioCodec
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.ByteString.Companion.decodeBase64
import java.net.URLEncoder
import java.text.Normalizer
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

/**
 * Fallback open-catalog audio resolver used when YouTube InnerTube clients return
 * bot-check / IP-gated responses. Searches SoundCloud v2 (unencrypted progressive/HLS only),
 * JioSaavn (strict artist+title match), and Audius, verifying HTTP 200..299 accessibility.
 */
class OpenAudioFallbackResolver(
    private val http: OkHttpClient,
    private val fallbackHttp: OkHttpClient,
    private val log: (tag: String, message: String) -> Unit = { _, _ -> },
    private val verifyStream: (url: String, userAgent: String) -> Boolean
) {
    @Volatile
    private var cachedSoundCloudClientId: String? = null

    @Volatile
    private var cachedAudiusHost: String? = null

    data class SoundCloudTranscoding(
        val apiUrl: String,
        val protocol: String,
        val mimeType: String,
        val snipped: Boolean
    )

    data class SoundCloudCandidate(
        val title: String,
        val uploader: String,
        val durationMs: Long,
        val score: Int,
        val transcoding: SoundCloudTranscoding
    )

    suspend fun resolve(
        videoId: String,
        trackTitle: String?,
        trackArtist: String?,
        trackDurationMs: Long = 0L,
        excludedUrls: Set<String> = emptySet()
    ): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        val (title, artist) = resolveTargetMetadata(videoId, trackTitle, trackArtist)
        if (title.isBlank()) return@withContext null

        val winner = coroutineScope {
            val saavnDeferred = async {
                runCatching { resolveViaJioSaavn(title, artist, trackDurationMs, excludedUrls) }.getOrNull()
            }
            val otherWinner = CompletableDeferred<ResolvedAudioStream?>()
            val scJob = launch {
                val hit = runCatching { resolveViaSoundCloud(title, artist, trackDurationMs, excludedUrls) }.getOrNull()
                if (hit != null) otherWinner.complete(hit)
            }
            val audiusJob = launch {
                val hit = runCatching { resolveViaAudius(title, artist, trackDurationMs, excludedUrls) }.getOrNull()
                if (hit != null) otherWinner.complete(hit)
            }
            val otherGuard = launch {
                scJob.join()
                audiusJob.join()
                otherWinner.complete(null)
            }

            val firstAny = CompletableDeferred<ResolvedAudioStream?>()
            val raceSaavn = launch {
                val hit = saavnDeferred.await()
                if (hit != null) firstAny.complete(hit)
            }
            val raceOther = launch {
                val hit = otherWinner.await()
                if (hit != null) {
                    val saavnHit = withTimeoutOrNull(200L) { saavnDeferred.await() }
                    firstAny.complete(saavnHit ?: hit)
                }
            }
            val allDoneGuard = launch {
                raceSaavn.join()
                raceOther.join()
                firstAny.complete(null)
            }

            val resolved = firstAny.await()
            allDoneGuard.cancel()
            raceSaavn.cancel()
            raceOther.cancel()
            otherGuard.cancel()
            saavnDeferred.cancel()
            scJob.cancel()
            audiusJob.cancel()
            resolved
        }
        if (winner != null) {
            log("OpenFallback", "Resolved $videoId ('$title') via ${winner.clientUsed}")
        }
        winner
    }

    private fun resolveTargetMetadata(
        videoId: String,
        rawTitle: String?,
        rawArtist: String?
    ): Pair<String, String> {
        var title = rawTitle?.trim().orEmpty()
        var artist = rawArtist?.trim().orEmpty()
        if (title.isNotBlank() && artist.isNotBlank()) {
            return stripNoiseFromTitle(title) to cleanArtistName(artist)
        }
        val oembed = fetchYouTubeOEmbed(videoId)
        if (oembed != null) {
            if (title.isBlank()) title = oembed.first
            if (artist.isBlank()) artist = oembed.second
        }
        // Handle YouTube titles formatted as "Artist - Song Title" when artist is missing
        if (title.contains(" - ") && artist.isBlank()) {
            val parts = title.split(" - ", limit = 2)
            artist = parts[0].trim()
            title = parts[1].trim()
        }
        return stripNoiseFromTitle(title) to cleanArtistName(artist)
    }

    private fun fetchYouTubeOEmbed(videoId: String): Pair<String, String>? {
        return runCatching {
            val url = "https://www.youtube.com/oembed?url=https://www.youtube.com/watch?v=$videoId&format=json"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", InnerTubeClient.USER_AGENT_MWEB)
                .get()
                .build()
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = jsonParser.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val title = obj.str("title")
                val author = obj.str("author_name")
                    .replace(" - Topic", "", ignoreCase = true)
                    .trim()
                if (title.isBlank()) null else (title to author)
            }
        }.getOrNull()
    }

    private fun resolveViaSoundCloud(
        title: String,
        artist: String,
        targetDurationMs: Long,
        excludedUrls: Set<String>
    ): ResolvedAudioStream? {
        var clientId = ensureSoundCloudClientId(forceRefresh = false) ?: return null
        val primaryQuery = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        var rawJson = searchSoundCloudRaw(primaryQuery, clientId)
        if (rawJson == null) {
            clientId = ensureSoundCloudClientId(forceRefresh = true) ?: return null
            rawJson = searchSoundCloudRaw(primaryQuery, clientId) ?: return null
        }

        val candidates = parseAndScoreSoundCloudCandidates(
            jsonText = rawJson,
            targetTitle = title,
            targetArtist = artist,
            targetDurationMs = targetDurationMs
        ).ifEmpty {
            if (artist.isNotBlank()) {
                val retryRaw = searchSoundCloudRaw(title, clientId).orEmpty()
                parseAndScoreSoundCloudCandidates(retryRaw, title, artist, targetDurationMs)
            } else {
                emptyList()
            }
        }

        for (candidate in candidates.take(4)) {
            val resolvedUrl = resolveSoundCloudTranscodingUrl(candidate.transcoding.apiUrl, clientId)
                ?: continue
            if (resolvedUrl in excludedUrls) continue
            if (!verifyStream(resolvedUrl, USER_AGENT_BROWSER)) continue

            val codec = if (candidate.transcoding.protocol == "hls" || InnerTubeClient.isHlsStreamUrl(resolvedUrl)) {
                AudioCodec.HLS
            } else {
                AudioCodec.fromExtensionOrMime(candidate.transcoding.mimeType)
                    .takeIf { it != AudioCodec.UNKNOWN } ?: AudioCodec.MP3
            }
            return ResolvedAudioStream(
                url = resolvedUrl,
                codec = codec,
                bitrateKbps = if (codec == AudioCodec.MP3) 128 else 192,
                expiresAtMs = System.currentTimeMillis() + 20 * 60_000L,
                clientUsed = "SoundCloud-${candidate.transcoding.protocol.uppercase()}"
            )
        }
        return null
    }

    private fun searchSoundCloudRaw(query: String, clientId: String): String? {
        val enc = URLEncoder.encode(query, "UTF-8")
        val url = "https://api-v2.soundcloud.com/search/tracks?q=$enc&client_id=$clientId&limit=25"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT_BROWSER)
            .header("Accept", "application/json")
            .get()
            .build()
        return runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (resp.code == 401 || resp.code == 403 || !resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull()
    }

    private fun resolveSoundCloudTranscodingUrl(apiUrl: String, clientId: String): String? {
        val sep = if (apiUrl.contains('?')) '&' else '?'
        val req = Request.Builder()
            .url("$apiUrl${sep}client_id=$clientId")
            .header("User-Agent", USER_AGENT_BROWSER)
            .header("Accept", "application/json")
            .get()
            .build()
        return runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val obj = jsonParser.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                obj.str("url").takeIf { it.startsWith("https://") }
            }
        }.getOrNull()
    }

    private fun ensureSoundCloudClientId(forceRefresh: Boolean): String? {
        if (!forceRefresh) {
            cachedSoundCloudClientId?.takeIf { it.isNotBlank() }?.let { return it }
        }
        val found = runCatching {
            val homeReq = Request.Builder()
                .url("https://soundcloud.com/")
                .header("User-Agent", USER_AGENT_BROWSER)
                .get()
                .build()
            val html = fallbackHttp.newCall(homeReq).execute().use { resp ->
                if (!resp.isSuccessful) "" else resp.body?.string().orEmpty()
            }
            if (html.isBlank()) return@runCatching null
            val scriptUrls = Regex("""https://a-v2\.sndcdn\.com/assets/[^"'\s]+\.js""")
                .findAll(html)
                .map { it.value }
                .toList()
                .asReversed()
            for (jsUrl in scriptUrls.take(8)) {
                val jsReq = Request.Builder()
                    .url(jsUrl)
                    .header("User-Agent", USER_AGENT_BROWSER)
                    .get()
                    .build()
                val js = fallbackHttp.newCall(jsReq).execute().use { r ->
                    if (!r.isSuccessful) "" else r.body?.string().orEmpty()
                }
                val match = Regex("""client_id\s*:\s*"([a-zA-Z0-9]{20,45})"""").find(js)
                if (match != null) {
                    return@runCatching match.groupValues[1]
                }
            }
            null
        }.getOrNull()
        if (!found.isNullOrBlank()) {
            cachedSoundCloudClientId = found
        }
        return cachedSoundCloudClientId
    }

    private fun resolveViaJioSaavn(
        title: String,
        artist: String,
        targetDurationMs: Long,
        excludedUrls: Set<String>
    ): ResolvedAudioStream? {
        if (artist.isBlank()) return null
        val query = URLEncoder.encode("$title $artist", "UTF-8")
        val url =
            "https://www.jiosaavn.com/api.php?__call=search.getResults&_format=json&_marker=0&api_version=4&ctx=web6dot0&q=$query&n=8"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT_BROWSER)
            .header("Accept", "application/json")
            .get()
            .build()
        val body = runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull() ?: return null

        val match = parseBestJioSaavnMatch(body, title, artist, targetDurationMs) ?: return null
        val candidates = listOf(
            upgradeSaavnUrl(match, "_320.mp4") to 320,
            upgradeSaavnUrl(match, "_160.mp4") to 160,
            match to 96
        ).distinctBy { it.first }

        for ((streamUrl, bitrate) in candidates) {
            if (streamUrl !in excludedUrls && streamUrl.startsWith("https://") && verifyStream(streamUrl, USER_AGENT_BROWSER)) {
                return ResolvedAudioStream(
                    url = streamUrl,
                    codec = AudioCodec.M4A,
                    bitrateKbps = bitrate,
                    expiresAtMs = System.currentTimeMillis() + 30 * 60_000L,
                    clientUsed = "JioSaavn-$bitrate"
                )
            }
        }
        return null
    }

    private fun resolveViaAudius(
        title: String,
        artist: String,
        targetDurationMs: Long,
        excludedUrls: Set<String>
    ): ResolvedAudioStream? {
        val host = ensureAudiusHost() ?: return null
        val query = URLEncoder.encode(listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "), "UTF-8")
        val req = Request.Builder()
            .url("$host/v1/tracks/search?query=$query&app_name=artSong")
            .header("User-Agent", USER_AGENT_BROWSER)
            .header("Accept", "application/json")
            .get()
            .build()
        val body = runCatching {
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.string()
            }
        }.getOrNull() ?: return null

        val root = runCatching { jsonParser.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        val data = root["data"] as? JsonArray ?: return null
        val scored = mutableListOf<Pair<String, Int>>()
        for (el in data) {
            val item = el as? JsonObject ?: continue
            if (item.bool("is_streamable", true).not()) continue
            val id = item.str("id").takeIf { it.isNotBlank() } ?: continue
            val durMs = item.long("duration", 0L) * 1000L
            if (durMs in 1..44_999L) continue
            val candTitle = item.str("title")
            val candArtist = (item["user"] as? JsonObject)?.str("name").orEmpty()
            val score = scoreMetadataMatch(
                targetTitle = title,
                targetArtist = artist,
                targetDurationMs = targetDurationMs,
                candidateTitle = candTitle,
                candidateArtist = candArtist,
                candidateDurationMs = durMs,
                requireStrictArtist = true
            )
            if (score >= MIN_ACCEPTABLE_SCORE) {
                scored.add(id to score)
            }
        }
        for ((trackId, _) in scored.sortedByDescending { it.second }.take(3)) {
            val streamUrl = "$host/v1/tracks/$trackId/stream?app_name=artSong"
            if (streamUrl !in excludedUrls && verifyStream(streamUrl, USER_AGENT_BROWSER)) {
                return ResolvedAudioStream(
                    url = streamUrl,
                    codec = AudioCodec.MP3,
                    bitrateKbps = 320,
                    expiresAtMs = System.currentTimeMillis() + 30 * 60_000L,
                    clientUsed = "Audius"
                )
            }
        }
        return null
    }

    private fun ensureAudiusHost(): String? {
        cachedAudiusHost?.let { return it }
        val discovered = runCatching {
            val req = Request.Builder()
                .url("https://api.audius.co")
                .header("User-Agent", USER_AGENT_BROWSER)
                .get()
                .build()
            fallbackHttp.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val root = jsonParser.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject
                val arr = root["data"] as? JsonArray
                arr?.firstOrNull()?.jsonPrimitive?.contentOrNull?.takeIf { it.startsWith("https://") }
            }
        }.getOrNull()
        cachedAudiusHost = discovered ?: "https://discoveryprovider.audius.co"
        return cachedAudiusHost
    }

    companion object {
        private val jsonParser = Json { ignoreUnknownKeys = true }

        private const val USER_AGENT_BROWSER =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/133.0.0.0 Safari/537.36"

        private const val SAAVN_DES_KEY = "38346591"
        private const val MIN_ACCEPTABLE_SCORE = 135

        private val UNWANTED_VARIANT_WORDS = listOf(
            "cover", "karaoke", "instrumental", "remake", "tribute",
            "8d", "slowed", "reverb", "sped up", "nightcore", "remix",
            "bootleg", "mashup", "techno", "hardstyle", "frenchcore",
            "phonk", "acapella", "ringtone", "lofi", "lo-fi", "piano",
            "1 hour", "1hr", "loop", "flip"
        )

        private val ARTIST_STOP_WORDS = setOf("the", "and", "feat", "ft", "official", "vevo", "topic")

        private fun JsonObject.str(key: String): String =
            this[key]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()

        private fun JsonObject.long(key: String, default: Long = 0L): Long =
            this[key]?.jsonPrimitive?.longOrNull ?: default

        private fun JsonObject.bool(key: String, default: Boolean = false): Boolean =
            this[key]?.jsonPrimitive?.booleanOrNull ?: default

        fun parseAndScoreSoundCloudCandidates(
            jsonText: String,
            targetTitle: String,
            targetArtist: String,
            targetDurationMs: Long = 0L
        ): List<SoundCloudCandidate> {
            val root = runCatching { jsonParser.parseToJsonElement(jsonText).jsonObject }.getOrNull()
                ?: return emptyList()
            val col = root["collection"] as? JsonArray ?: return emptyList()
            val scored = mutableListOf<SoundCloudCandidate>()

            for (el in col) {
                val track = el as? JsonObject ?: continue
                val policy = track.str("policy").uppercase()
                if (policy == "BLOCK" || policy == "SNIP") continue
                if (!track.bool("streamable", true)) continue
                val durationMs = track.long("duration", 0L)
                if (durationMs < 45_000L) continue

                val media = track["media"] as? JsonObject
                val transcodings = media?.get("transcodings") as? JsonArray ?: JsonArray(emptyList())
                val playable = pickBestSoundCloudTranscoding(transcodings) ?: continue

                val candTitle = track.str("title")
                val candUploader = (track["user"] as? JsonObject)?.str("username").orEmpty()
                val score = scoreMetadataMatch(
                    targetTitle = targetTitle,
                    targetArtist = targetArtist,
                    targetDurationMs = targetDurationMs,
                    candidateTitle = candTitle,
                    candidateArtist = candUploader,
                    candidateDurationMs = durationMs,
                    requireStrictArtist = false
                )
                if (score >= MIN_ACCEPTABLE_SCORE) {
                    scored.add(
                        SoundCloudCandidate(
                            title = candTitle,
                            uploader = candUploader,
                            durationMs = durationMs,
                            score = score,
                            transcoding = playable
                        )
                    )
                }
            }
            return scored.sortedByDescending { it.score }
        }

        private fun pickBestSoundCloudTranscoding(transcodings: JsonArray): SoundCloudTranscoding? {
            var best: SoundCloudTranscoding? = null
            var bestRank = -1
            for (el in transcodings) {
                val item = el as? JsonObject ?: continue
                if (item.bool("snipped", false)) continue
                val apiUrl = item.str("url")
                if (!apiUrl.startsWith("https://")) continue
                val fmt = item["format"] as? JsonObject ?: continue
                val proto = fmt.str("protocol").lowercase()
                // Reject DRM-encrypted streams (cbc-encrypted-hls, ctr-encrypted-hls)
                if (proto != "progressive" && proto != "hls") continue
                val mime = fmt.str("mime_type").lowercase()
                val rank = when {
                    proto == "progressive" && mime.contains("mpeg") -> 40
                    proto == "progressive" -> 35
                    proto == "hls" && mime.contains("mp4") -> 30
                    proto == "hls" && !mime.contains("opus") -> 25
                    else -> 20
                }
                if (rank > bestRank) {
                    bestRank = rank
                    best = SoundCloudTranscoding(
                        apiUrl = apiUrl,
                        protocol = proto,
                        mimeType = mime,
                        snipped = false
                    )
                }
            }
            return best
        }

        fun parseBestJioSaavnMatch(
            jsonText: String,
            targetTitle: String,
            targetArtist: String,
            targetDurationMs: Long = 0L
        ): String? {
            val root = runCatching { jsonParser.parseToJsonElement(jsonText).jsonObject }.getOrNull()
                ?: return null
            val results = root["results"] as? JsonArray ?: return null
            var bestDecryptedUrl: String? = null
            var bestScore = Int.MIN_VALUE

            for (el in results) {
                val item = el as? JsonObject ?: continue
                val moreInfo = item["more_info"] as? JsonObject ?: continue
                val enc = moreInfo.str("encrypted_media_url")
                if (enc.isBlank()) continue
                val durMs = (moreInfo.str("duration").toLongOrNull() ?: 0L) * 1000L
                if (durMs in 1..44_999L) continue

                val title = decodeBasicHtmlEntities(item.str("title"))
                val artistMap = moreInfo["artistMap"] as? JsonObject
                val artistsArr = artistMap?.get("primary_artists") as? JsonArray
                val primaryArtists = buildString {
                    if (artistsArr != null) {
                        for (artistEl in artistsArr) {
                            val name = (artistEl as? JsonObject)?.str("name").orEmpty()
                            if (name.isNotBlank()) {
                                if (isNotEmpty()) append(", ")
                                append(decodeBasicHtmlEntities(name))
                            }
                        }
                    }
                }
                val score = scoreMetadataMatch(
                    targetTitle = targetTitle,
                    targetArtist = targetArtist,
                    targetDurationMs = targetDurationMs,
                    candidateTitle = title,
                    candidateArtist = primaryArtists,
                    candidateDurationMs = durMs,
                    requireStrictArtist = true
                )
                if (score >= MIN_ACCEPTABLE_SCORE && score > bestScore) {
                    val decrypted = decryptJioSaavnUrl(enc)
                    if (!decrypted.isNullOrBlank()) {
                        bestScore = score
                        bestDecryptedUrl = decrypted
                    }
                }
            }
            return bestDecryptedUrl
        }

        fun decryptJioSaavnUrl(encryptedBase64: String): String? {
            return runCatching {
                val decoded = encryptedBase64.replace(Regex("\\s+"), "").decodeBase64()?.toByteArray()
                    ?: return@runCatching null
                val keySpec = SecretKeySpec(SAAVN_DES_KEY.toByteArray(Charsets.UTF_8), "DES")
                val cipher = Cipher.getInstance("DES/ECB/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, keySpec)
                String(cipher.doFinal(decoded), Charsets.UTF_8)
                    .replace("http://", "https://")
                    .trim()
            }.getOrNull()
        }

        fun upgradeSaavnUrl(url: String, targetSuffix: String): String {
            return url
                .replace(Regex("_(?:96|160|320)\\.mp4$"), targetSuffix)
        }

        fun scoreMetadataMatch(
            targetTitle: String,
            targetArtist: String,
            targetDurationMs: Long,
            candidateTitle: String,
            candidateArtist: String,
            candidateDurationMs: Long,
            requireStrictArtist: Boolean
        ): Int {
            val cleanTargetTitle = stripNoiseFromTitle(targetTitle)
            val titleTokens = tokenize(cleanTargetTitle)
            if (titleTokens.isEmpty()) return 0

            val normalizedCandTitle = normalizeForMatch(candidateTitle)
            val normalizedCandCombined = normalizeForMatch("$candidateTitle $candidateArtist")
            val candTitleTokens = normalizedCandTitle.split(" ").filter { it.isNotBlank() }.toSet()
            val candCombinedTokens = normalizedCandCombined.split(" ").filter { it.isNotBlank() }.toSet()

            val matchedTitleCount = titleTokens.count { it in candTitleTokens || it in candCombinedTokens }
            val titleRatio = matchedTitleCount.toFloat() / titleTokens.size.toFloat()
            if (titleRatio < 0.65f) return 0
            if (titleTokens.size <= 2 && matchedTitleCount < titleTokens.size) return 0

            val artistTokens = tokenize(cleanArtistName(targetArtist))
                .filter { it !in ARTIST_STOP_WORDS }
            val matchedArtistCount = artistTokens.count { it in candCombinedTokens }
            val artistMatched = artistTokens.isEmpty() || matchedArtistCount > 0
            if (requireStrictArtist && artistTokens.isNotEmpty() && matchedArtistCount == 0) {
                return 0
            }

            var score = (titleRatio * 100f).toInt()
            if (matchedTitleCount == titleTokens.size && titleTokens.all { it in candTitleTokens }) {
                score += 20
            }
            if (artistMatched && artistTokens.isNotEmpty()) {
                val artistRatio = matchedArtistCount.toFloat() / artistTokens.size.toFloat()
                score += (artistRatio * 80f).toInt()
            } else if (titleTokens.size == 1 && !artistMatched) {
                return 0
            }

            val lowerTarget = normalizeForMatch(targetTitle)
            val lowerCand = normalizeForMatch("$candidateTitle $candidateArtist")
            var hasUnwantedVariant = false
            for (word in UNWANTED_VARIANT_WORDS) {
                if (lowerCand.contains(word) && !lowerTarget.contains(word)) {
                    hasUnwantedVariant = true
                    break
                }
            }
            score += if (hasUnwantedVariant) -45 else 45

            if (targetDurationMs > 0 && candidateDurationMs > 0) {
                val diff = abs(candidateDurationMs - targetDurationMs)
                score += when {
                    diff <= 15_000L -> 40
                    diff <= 35_000L -> 25
                    diff <= 65_000L -> 10
                    candidateDurationMs > targetDurationMs * 2.1 -> -45
                    else -> -10
                }
            } else if (candidateDurationMs > 0) {
                score += when {
                    candidateDurationMs in 90_000L..420_000L -> 15
                    candidateDurationMs > 600_000L -> -35
                    else -> 0
                }
            }

            return score
        }

        private fun stripNoiseFromTitle(raw: String): String {
            return raw
                .replace(Regex("""\((?:official|lyrics?|audio|video|hd|4k|visualizer|explicit|mv)[^)]*\)""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\[(?:official|lyrics?|audio|video|hd|4k|visualizer|mv)[^\]]*\]""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""\s+(?:feat\.|ft\.)\s+.*$""", RegexOption.IGNORE_CASE), "")
                .trim()
        }

        private fun cleanArtistName(raw: String): String {
            return raw
                .replace(" - Topic", "", ignoreCase = true)
                .replace(Regex("""[,&•].*$"""), "")
                .trim()
        }

        private fun normalizeForMatch(text: String): String {
            val decomposed = Normalizer.normalize(text, Normalizer.Form.NFD)
                .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            return decomposed.lowercase()
                .replace('_', ' ')
                .replace(Regex("""[^\p{L}\p{N}\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        private fun tokenize(text: String): List<String> {
            return normalizeForMatch(text)
                .split(" ")
                .filter { it.isNotBlank() }
        }

        private fun decodeBasicHtmlEntities(s: String): String {
            return s
                .replace("&amp;", "&")
                .replace("&quot;", "\"")
                .replace("&#039;", "'")
                .replace("&apos;", "'")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
        }
    }
}
