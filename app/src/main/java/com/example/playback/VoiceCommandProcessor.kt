package com.example.playback

import java.util.Locale

enum class VoicePlayTarget {
    TITLE,
    ARTIST,
    ALBUM,
    PLAYLIST
}

sealed interface VoiceCommandAction {
    data class PlayQuery(val query: String) : VoiceCommandAction
    data class PlayTyped(val targetType: VoicePlayTarget, val query: String) : VoiceCommandAction
    data object PlayCurrentOrResume : VoiceCommandAction
    data class PlayNextQuery(val query: String) : VoiceCommandAction
    data class SearchQuery(val query: String, val sourceKey: String? = null) : VoiceCommandAction
    data object Pause : VoiceCommandAction
    data object NextTrack : VoiceCommandAction
    data object PreviousTrack : VoiceCommandAction
    data object RestartTrack : VoiceCommandAction
    data class SetVolumePercent(val percent: Int) : VoiceCommandAction
    data class AdjustVolumeDelta(val deltaPercent: Int) : VoiceCommandAction
    data object Mute : VoiceCommandAction
    data object Unmute : VoiceCommandAction
    data class ToggleShuffle(val enable: Boolean?) : VoiceCommandAction
    data class SetRepeatMode(val mode: RepeatModeState?) : VoiceCommandAction
    data object LikeCurrent : VoiceCommandAction
    data class SetSleepTimer(val minutes: Int?) : VoiceCommandAction
    data class OpenTab(val tabKey: String) : VoiceCommandAction
    data class OpenNowPlaying(val open: Boolean) : VoiceCommandAction
    data class Unknown(val rawText: String, val hint: String) : VoiceCommandAction
}

object VoiceCommandProcessor {

    fun parse(rawInput: String): VoiceCommandAction {
        val raw = rawInput.trim()
        if (raw.isEmpty()) {
            return VoiceCommandAction.Unknown(
                "",
                "Tap the microphone and say a command like Play music or Volume 60%."
            )
        }

        val normalized = raw
            .lowercase(Locale.US)
            .replace('-', ' ')
            .replace(Regex("""[?!.,]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()

        // 1. Mute / Unmute
        if (normalized in setOf("mute", "mute audio", "mute volume", "silence")) {
            return VoiceCommandAction.Mute
        }
        if (normalized in setOf("unmute", "unmute audio", "unmute volume")) {
            return VoiceCommandAction.Unmute
        }

        // 2. Volume commands
        if (normalized.contains("volume") ||
            normalized.contains("louder") ||
            normalized.contains("quieter") ||
            normalized.contains("softer") ||
            normalized.startsWith("turn up") ||
            normalized.startsWith("turn down")
        ) {
            if (normalized.contains("max") || normalized.contains("full")) {
                return VoiceCommandAction.SetVolumePercent(100)
            }
            if (normalized.contains("half")) {
                return VoiceCommandAction.SetVolumePercent(50)
            }
            extractNumberValue(normalized)?.let { pct ->
                return VoiceCommandAction.SetVolumePercent(pct.coerceIn(0, 100))
            }
            if (normalized.contains("up") ||
                normalized.contains("louder") ||
                normalized.contains("increase") ||
                normalized.contains("raise") ||
                normalized.contains("higher")
            ) {
                return VoiceCommandAction.AdjustVolumeDelta(15)
            }
            if (normalized.contains("down") ||
                normalized.contains("quieter") ||
                normalized.contains("softer") ||
                normalized.contains("decrease") ||
                normalized.contains("lower")
            ) {
                return VoiceCommandAction.AdjustVolumeDelta(-15)
            }
            return VoiceCommandAction.Unknown(
                raw,
                "Try Volume up, Volume down, or Set volume to 60%."
            )
        }

        // 3. Sleep timer
        if (normalized.contains("sleep timer") || normalized.contains("timer")) {
            if (normalized.contains("cancel") || normalized.contains("off") || normalized.contains("stop")) {
                return VoiceCommandAction.SetSleepTimer(null)
            }
            val mins = extractNumberValue(normalized)?.coerceIn(1, 240)
            if (mins != null) {
                return VoiceCommandAction.SetSleepTimer(mins)
            }
        }

        // 4. Transport & playback controls
        if (normalized in setOf("pause", "pause music", "pause song", "pause track", "stop", "stop music", "stop playing")) {
            return VoiceCommandAction.Pause
        }
        if (normalized in setOf("resume", "resume music", "unpause", "continue", "play", "play music", "play this song", "start playing")) {
            return VoiceCommandAction.PlayCurrentOrResume
        }
        if (normalized in setOf("next", "next song", "next track", "skip", "skip song", "skip track", "play next song")) {
            return VoiceCommandAction.NextTrack
        }
        if (normalized in setOf("previous", "previous song", "previous track", "prev", "last song", "go back", "back")) {
            return VoiceCommandAction.PreviousTrack
        }
        if (normalized in setOf("restart", "restart song", "replay", "play from start", "play again")) {
            return VoiceCommandAction.RestartTrack
        }

        // 5. Shuffle / Repeat / Like
        if (normalized.contains("shuffle")) {
            return when {
                normalized.contains("off") || normalized.contains("disable") -> VoiceCommandAction.ToggleShuffle(false)
                normalized.contains("on") || normalized.contains("enable") || normalized.contains("all") -> VoiceCommandAction.ToggleShuffle(true)
                else -> VoiceCommandAction.ToggleShuffle(null)
            }
        }
        if (normalized.contains("repeat") || normalized.contains("loop")) {
            return when {
                normalized.contains("one") || normalized.contains("this") || normalized.contains("single") ->
                    VoiceCommandAction.SetRepeatMode(RepeatModeState.ONE)
                normalized.contains("all") || normalized.contains("queue") ->
                    VoiceCommandAction.SetRepeatMode(RepeatModeState.ALL)
                normalized.contains("off") || normalized.contains("stop") || normalized.contains("disable") ->
                    VoiceCommandAction.SetRepeatMode(RepeatModeState.OFF)
                else -> VoiceCommandAction.SetRepeatMode(null)
            }
        }
        if (normalized in setOf("like", "like song", "like this song", "favorite", "favorite this song", "love this song")) {
            return VoiceCommandAction.LikeCurrent
        }

        // 6. Navigation commands
        when (normalized) {
            "open home", "go home", "go to home", "home" -> return VoiceCommandAction.OpenTab("HOME")
            "open library", "go to library", "library" -> return VoiceCommandAction.OpenTab("LIBRARY")
            "open search", "go to search", "search" -> return VoiceCommandAction.OpenTab("SEARCH")
            "open party", "go to party", "party" -> return VoiceCommandAction.OpenTab("PARTY")
            "open settings", "go to settings", "settings" -> return VoiceCommandAction.OpenTab("SETTINGS")
            "open now playing", "show now playing", "now playing", "open player", "show player", "expand player" ->
                return VoiceCommandAction.OpenNowPlaying(true)
            "close now playing", "hide now playing", "minimize now playing", "close player", "hide player", "minimize player" ->
                return VoiceCommandAction.OpenNowPlaying(false)
        }

        // 7. Play Next / Queue song
        val queueMatch = Regex("""^(?:play next|queue|add to queue)\s+(.+)$""").find(normalized)
        if (queueMatch != null) {
            val query = cleanSongQuery(queueMatch.groupValues[1])
            if (query.isNotBlank()) return VoiceCommandAction.PlayNextQuery(query)
        }

        // 8. Search (optional library / add-on scope)
        val scopedPrefix = Regex(
            """^(?:search|find)\s+(?:in\s+)?(?:(?:my\s+)?(library)|(add\s?ons?))\s+(?:for\s+)?(.+)$"""
        ).find(normalized)
        if (scopedPrefix != null) {
            val sourceKey = if (scopedPrefix.groupValues[1].isNotEmpty()) "LIBRARY" else "ADDON"
            val query = cleanSongQuery(scopedPrefix.groupValues[3])
            if (query.isNotBlank()) return VoiceCommandAction.SearchQuery(query, sourceKey)
        }
        val scopedSuffix = Regex(
            """^(?:search for|search|find)\s+(.+?)\s+(?:in|from)\s+(?:(?:my\s+)?(library)|(add\s?ons?))$"""
        ).find(normalized)
        if (scopedSuffix != null) {
            val sourceKey = if (scopedSuffix.groupValues[2].isNotEmpty()) "LIBRARY" else "ADDON"
            val query = cleanSongQuery(scopedSuffix.groupValues[1])
            if (query.isNotBlank()) return VoiceCommandAction.SearchQuery(query, sourceKey)
        }
        val searchMatch = Regex("""^(?:search online for|search for|search|find)\s+(.+)$""").find(normalized)
        if (searchMatch != null) {
            val query = cleanSongQuery(searchMatch.groupValues[1])
            if (query.isNotBlank()) return VoiceCommandAction.SearchQuery(query)
        }

        // 9. Play explicit title / artist / album / playlist
        val typedPlayMatch = Regex(
            """^(?:play|put on|listen to)\s+(?:the\s+|my\s+)?(title|song|track|artist|songs?\s+by|tracks?\s+by|music\s+by|album|playlist)(?:\s+(.+))?$"""
        ).find(normalized)
        if (typedPlayMatch != null) {
            val keyword = typedPlayMatch.groupValues[1]
            val targetType = when {
                keyword == "artist" || keyword.endsWith("by") -> VoicePlayTarget.ARTIST
                keyword == "album" -> VoicePlayTarget.ALBUM
                keyword == "playlist" -> VoicePlayTarget.PLAYLIST
                else -> VoicePlayTarget.TITLE
            }
            val query = typedPlayMatch.groupValues[2]
                .replace(Regex("""\s+(?:please|now)$"""), "")
                .trim()
            if (query.isNotBlank() && query !in setOf("this", "music", "something")) {
                return VoiceCommandAction.PlayTyped(targetType, query)
            }
        }

        // 10. Play <song / artist / album / playlist>
        val playMatch = Regex("""^(?:play|put on|listen to)\s+(.+)$""").find(normalized)
        if (playMatch != null) {
            val candidate = cleanSongQuery(playMatch.groupValues[1])
            return if (candidate.isBlank() || candidate in setOf("this", "this song", "music", "something")) {
                VoiceCommandAction.PlayCurrentOrResume
            } else {
                VoiceCommandAction.PlayQuery(candidate)
            }
        }

        return VoiceCommandAction.Unknown(
            raw,
            "Try Play <title/artist/album/playlist>, Volume 60%, Next song, or Pause."
        )
    }

    private fun cleanSongQuery(segment: String): String {
        return segment
            .replace(Regex("""^(?:the song|this song|song|the title|title|the track|track|music by|the artist|artist|the album|my album|album|the playlist|my playlist|playlist)\s+"""), "")
            .replace(Regex("""\s+(?:please|now)$"""), "")
            .trim()
    }

    private fun extractNumberValue(text: String): Int? {
        Regex("""(\d{1,3})""").find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
            return it
        }
        val words = mapOf(
            "zero" to 0, "one" to 1, "two" to 2, "three" to 3, "five" to 5,
            "ten" to 10, "fifteen" to 15, "twenty" to 20, "twenty five" to 25,
            "thirty" to 30, "forty" to 40, "forty five" to 45, "fifty" to 50,
            "sixty" to 60, "seventy" to 70, "seventy five" to 75, "eighty" to 80,
            "ninety" to 90, "hundred" to 100
        )
        words.entries.sortedByDescending { it.key.length }.forEach { (word, value) ->
            if (Regex("""\b$word\b""").containsMatchIn(text)) {
                return value
            }
        }
        return null
    }
}
