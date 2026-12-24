package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

enum class DiscordArtworkSource(val label: String) {
    AUTO("Auto"),
    ITUNES("iTunes"),
    DEEZER("Deezer"),
    MUSICBRAINZ("MusicBrainz");

    companion object {
        fun fromStored(name: String?): DiscordArtworkSource {
            return entries.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: AUTO
        }
    }
}

enum class DiscordStatusType(val apiValue: String, val label: String) {
    ONLINE("online", "Online"),
    IDLE("idle", "Idle"),
    DND("dnd", "Do Not Disturb"),
    INVISIBLE("invisible", "Invisible");

    companion object {
        fun fromStored(value: String?): DiscordStatusType {
            return entries.firstOrNull { it.apiValue.equals(value, ignoreCase = true) || it.name.equals(value, ignoreCase = true) } ?: ONLINE
        }
    }
}

/**
 * Public UI state for Account & Integrations.
 * Intentionally never contains raw tokens, cookies, or auth headers.
 */
data class IntegrationsUiState(
    val isSpotifyConnected: Boolean = false,
    val spotifyDisplayName: String? = null,
    val disableSpotifyCanvas: Boolean = false,
    val prioritizeSpotifyCanvas: Boolean = false,
    val spotifyPlaylistsCount: Int = 0,
    val isDiscordConnected: Boolean = false,
    val discordDisplayName: String? = null,
    val discordWarningDismissed: Boolean = false,
    val discordPresenceEnabled: Boolean = false,
    val discordLeadWithSong: Boolean = false,
    val discordShowAudioQuality: Boolean = true,
    val discordShowOutputDevice: Boolean = true,
    val discordArtworkSource: DiscordArtworkSource = DiscordArtworkSource.AUTO,
    val discordCustomCardEnabled: Boolean = false,
    val discordCustomStatus: DiscordStatusType = DiscordStatusType.ONLINE,
    val discordCustomWording: String = "Listening to {title}",
    val discordButton1Label: String = "",
    val discordButton1Url: String = "",
    val discordButton2Label: String = "",
    val discordButton2Url: String = "",
    val isListenBrainzConnected: Boolean = false,
    val listenBrainzUsername: String? = null,
    val listenBrainzEnabled: Boolean = false
)

/**
 * Hardware-backed Android Keystore (AES-256-GCM) store for Spotify, Discord,
 * and ListenBrainz credentials plus non-secret integration preferences.
 * Never logs or exposes raw secrets in StateFlow or UI state.
 */
class IntegrationsStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<IntegrationsUiState> = _state.asStateFlow()

    private fun readState(): IntegrationsUiState {
        val hasSpotify = !getSpotifySpDc().isNullOrBlank()
        val hasDiscord = !getDiscordToken().isNullOrBlank()
        val hasListenBrainz = !getListenBrainzToken().isNullOrBlank()
        return IntegrationsUiState(
            isSpotifyConnected = hasSpotify,
            spotifyDisplayName = if (hasSpotify) prefs.getString(KEY_SPOTIFY_NAME, null) else null,
            disableSpotifyCanvas = prefs.getBoolean(KEY_SPOTIFY_DISABLE_CANVAS, false),
            prioritizeSpotifyCanvas = prefs.getBoolean(KEY_SPOTIFY_PRIORITIZE_CANVAS, false),
            spotifyPlaylistsCount = if (hasSpotify) prefs.getInt(KEY_SPOTIFY_PLAYLIST_COUNT, 0) else 0,
            isDiscordConnected = hasDiscord,
            discordDisplayName = if (hasDiscord) prefs.getString(KEY_DISCORD_NAME, null) else null,
            discordWarningDismissed = prefs.getBoolean(KEY_DISCORD_WARNING_DISMISSED, false),
            discordPresenceEnabled = hasDiscord && prefs.getBoolean(KEY_DISCORD_PRESENCE_ENABLED, true),
            discordLeadWithSong = prefs.getBoolean(KEY_DISCORD_LEAD_WITH_SONG, false),
            discordShowAudioQuality = prefs.getBoolean(KEY_DISCORD_SHOW_AUDIO_QUALITY, true),
            discordShowOutputDevice = prefs.getBoolean(KEY_DISCORD_SHOW_OUTPUT_DEVICE, true),
            discordArtworkSource = DiscordArtworkSource.fromStored(prefs.getString(KEY_DISCORD_ARTWORK_SOURCE, null)),
            discordCustomCardEnabled = prefs.getBoolean(KEY_DISCORD_CUSTOM_CARD_ENABLED, false),
            discordCustomStatus = DiscordStatusType.fromStored(prefs.getString(KEY_DISCORD_CUSTOM_STATUS, null)),
            discordCustomWording = prefs.getString(KEY_DISCORD_CUSTOM_WORDING, DEFAULT_CUSTOM_WORDING) ?: DEFAULT_CUSTOM_WORDING,
            discordButton1Label = prefs.getString(KEY_DISCORD_BTN1_LABEL, "") ?: "",
            discordButton1Url = prefs.getString(KEY_DISCORD_BTN1_URL, "") ?: "",
            discordButton2Label = prefs.getString(KEY_DISCORD_BTN2_LABEL, "") ?: "",
            discordButton2Url = prefs.getString(KEY_DISCORD_BTN2_URL, "") ?: "",
            isListenBrainzConnected = hasListenBrainz,
            listenBrainzUsername = if (hasListenBrainz) prefs.getString(KEY_LB_USERNAME, null) else null,
            listenBrainzEnabled = hasListenBrainz && prefs.getBoolean(KEY_LB_ENABLED, true)
        )
    }

    private fun refreshState() {
        _state.value = readState()
    }

    // ---- Spotify ----

    @Synchronized
    fun saveSpotifySpDc(
        rawSpDc: String,
        displayName: String? = null,
        accessToken: String? = null,
        accessTokenExpiresAtMs: Long = 0L
    ) {
        val clean = sanitizeSingleToken(rawSpDc)
        if (clean.isBlank()) return
        val editor = prefs.edit()
            .putString(KEY_ENC_SPOTIFY_SP_DC, encryptString(clean))
        if (!displayName.isNullOrBlank()) {
            editor.putString(KEY_SPOTIFY_NAME, displayName.trim().take(64))
        }
        val cleanAccess = accessToken?.let { sanitizeSingleToken(it) }.orEmpty()
        if (cleanAccess.isNotBlank()) {
            editor.putString(KEY_ENC_SPOTIFY_ACCESS_TOKEN, encryptString(cleanAccess))
            editor.putLong(KEY_SPOTIFY_ACCESS_TOKEN_EXP_MS, accessTokenExpiresAtMs.coerceAtLeast(0L))
        }
        editor.apply()
        refreshState()
    }

    @Synchronized
    fun updateSpotifyAccessToken(accessToken: String, expiresAtMs: Long) {
        if (!state.value.isSpotifyConnected) return
        val cleanAccess = sanitizeSingleToken(accessToken)
        if (cleanAccess.isBlank()) return
        prefs.edit()
            .putString(KEY_ENC_SPOTIFY_ACCESS_TOKEN, encryptString(cleanAccess))
            .putLong(KEY_SPOTIFY_ACCESS_TOKEN_EXP_MS, expiresAtMs.coerceAtLeast(0L))
            .apply()
    }

    @Synchronized
    fun getValidSpotifyAccessToken(): String? {
        val expMs = prefs.getLong(KEY_SPOTIFY_ACCESS_TOKEN_EXP_MS, 0L)
        if (expMs > 0L && System.currentTimeMillis() >= expMs - 60_000L) {
            return null
        }
        val blob = prefs.getString(KEY_ENC_SPOTIFY_ACCESS_TOKEN, null) ?: return null
        return runCatching { decryptString(blob) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    fun updateSpotifyProfile(displayName: String?, playlistsCount: Int? = null) {
        if (!state.value.isSpotifyConnected) return
        val editor = prefs.edit()
        if (!displayName.isNullOrBlank()) {
            editor.putString(KEY_SPOTIFY_NAME, displayName.trim().take(64))
        }
        if (playlistsCount != null) {
            editor.putInt(KEY_SPOTIFY_PLAYLIST_COUNT, playlistsCount.coerceAtLeast(0))
        }
        editor.apply()
        refreshState()
    }

    @Synchronized
    fun getSpotifySpDc(): String? {
        val blob = prefs.getString(KEY_ENC_SPOTIFY_SP_DC, null) ?: return null
        return runCatching { decryptString(blob) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    fun clearSpotify() {
        prefs.edit()
            .remove(KEY_ENC_SPOTIFY_SP_DC)
            .remove(KEY_ENC_SPOTIFY_ACCESS_TOKEN)
            .remove(KEY_SPOTIFY_ACCESS_TOKEN_EXP_MS)
            .remove(KEY_SPOTIFY_NAME)
            .remove(KEY_SPOTIFY_PLAYLIST_COUNT)
            .apply()
        refreshState()
    }

    @Synchronized
    fun setDisableSpotifyCanvas(disabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPOTIFY_DISABLE_CANVAS, disabled).apply()
        if (disabled) {
            prefs.edit().putBoolean(KEY_SPOTIFY_PRIORITIZE_CANVAS, false).apply()
        }
        refreshState()
    }

    @Synchronized
    fun setPrioritizeSpotifyCanvas(prioritize: Boolean) {
        prefs.edit().putBoolean(KEY_SPOTIFY_PRIORITIZE_CANVAS, prioritize).apply()
        if (prioritize) {
            prefs.edit().putBoolean(KEY_SPOTIFY_DISABLE_CANVAS, false).apply()
        }
        refreshState()
    }

    // ---- Discord ----

    @Synchronized
    fun saveDiscordToken(rawToken: String, displayName: String? = null) {
        val clean = sanitizeSingleToken(rawToken).removeSurrounding("\"")
        if (clean.isBlank()) return
        val editor = prefs.edit()
            .putString(KEY_ENC_DISCORD_TOKEN, encryptString(clean))
            .putBoolean(KEY_DISCORD_PRESENCE_ENABLED, true)
        if (!displayName.isNullOrBlank()) {
            editor.putString(KEY_DISCORD_NAME, displayName.trim().take(64))
        }
        editor.apply()
        refreshState()
    }

    @Synchronized
    fun updateDiscordDisplayName(displayName: String) {
        if (!state.value.isDiscordConnected || displayName.isBlank()) return
        prefs.edit().putString(KEY_DISCORD_NAME, displayName.trim().take(64)).apply()
        refreshState()
    }

    @Synchronized
    fun getDiscordToken(): String? {
        val blob = prefs.getString(KEY_ENC_DISCORD_TOKEN, null) ?: return null
        return runCatching { decryptString(blob) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    fun clearDiscord() {
        prefs.edit()
            .remove(KEY_ENC_DISCORD_TOKEN)
            .remove(KEY_DISCORD_NAME)
            .putBoolean(KEY_DISCORD_PRESENCE_ENABLED, false)
            .apply()
        refreshState()
    }

    @Synchronized
    fun dismissDiscordWarning() {
        prefs.edit().putBoolean(KEY_DISCORD_WARNING_DISMISSED, true).apply()
        refreshState()
    }

    @Synchronized
    fun updateDiscordPrefs(
        presenceEnabled: Boolean? = null,
        leadWithSong: Boolean? = null,
        showAudioQuality: Boolean? = null,
        showOutputDevice: Boolean? = null,
        artworkSource: DiscordArtworkSource? = null,
        customCardEnabled: Boolean? = null,
        customStatus: DiscordStatusType? = null,
        customWording: String? = null,
        button1Label: String? = null,
        button1Url: String? = null,
        button2Label: String? = null,
        button2Url: String? = null
    ) {
        val editor = prefs.edit()
        presenceEnabled?.let { editor.putBoolean(KEY_DISCORD_PRESENCE_ENABLED, it) }
        leadWithSong?.let { editor.putBoolean(KEY_DISCORD_LEAD_WITH_SONG, it) }
        showAudioQuality?.let { editor.putBoolean(KEY_DISCORD_SHOW_AUDIO_QUALITY, it) }
        showOutputDevice?.let { editor.putBoolean(KEY_DISCORD_SHOW_OUTPUT_DEVICE, it) }
        artworkSource?.let { editor.putString(KEY_DISCORD_ARTWORK_SOURCE, it.name) }
        customCardEnabled?.let { editor.putBoolean(KEY_DISCORD_CUSTOM_CARD_ENABLED, it) }
        customStatus?.let { editor.putString(KEY_DISCORD_CUSTOM_STATUS, it.apiValue) }
        customWording?.let { editor.putString(KEY_DISCORD_CUSTOM_WORDING, it.trim().take(100)) }
        button1Label?.let { editor.putString(KEY_DISCORD_BTN1_LABEL, it.trim().take(32)) }
        button1Url?.let { editor.putString(KEY_DISCORD_BTN1_URL, sanitizeHttpUrl(it)) }
        button2Label?.let { editor.putString(KEY_DISCORD_BTN2_LABEL, it.trim().take(32)) }
        button2Url?.let { editor.putString(KEY_DISCORD_BTN2_URL, sanitizeHttpUrl(it)) }
        editor.apply()
        refreshState()
    }

    // ---- ListenBrainz ----

    @Synchronized
    fun saveListenBrainzToken(rawToken: String, username: String? = null) {
        val clean = sanitizeSingleToken(rawToken)
        if (clean.isBlank()) return
        val editor = prefs.edit()
            .putString(KEY_ENC_LB_TOKEN, encryptString(clean))
            .putBoolean(KEY_LB_ENABLED, true)
        if (!username.isNullOrBlank()) {
            editor.putString(KEY_LB_USERNAME, username.trim().take(64))
        }
        editor.apply()
        refreshState()
    }

    @Synchronized
    fun getListenBrainzToken(): String? {
        val blob = prefs.getString(KEY_ENC_LB_TOKEN, null) ?: return null
        return runCatching { decryptString(blob) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    @Synchronized
    fun setListenBrainzEnabled(enabled: Boolean) {
        if (!state.value.isListenBrainzConnected && enabled) return
        prefs.edit().putBoolean(KEY_LB_ENABLED, enabled).apply()
        refreshState()
    }

    @Synchronized
    fun clearListenBrainz() {
        prefs.edit()
            .remove(KEY_ENC_LB_TOKEN)
            .remove(KEY_LB_USERNAME)
            .putBoolean(KEY_LB_ENABLED, false)
            .apply()
        refreshState()
    }

    // ---- Keystore AES-256-GCM helpers ----

    private fun getOrCreateAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun encryptString(plaintext: String): String {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val combined = ByteArray(1 + iv.size + ciphertext.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(ciphertext, 0, combined, 1 + iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun decryptString(encoded: String): String {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size < 14) return ""
        val ivLen = combined[0].toInt() and 0xFF
        if (ivLen <= 0 || combined.size <= 1 + ivLen) return ""
        val iv = combined.copyOfRange(1, 1 + ivLen)
        val ciphertext = combined.copyOfRange(1 + ivLen, combined.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
        val plain = cipher.doFinal(ciphertext)
        return String(plain, StandardCharsets.UTF_8)
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "artsong_integrations_aes_gcm"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        const val PREFS_NAME = "artsong_secure_integrations"

        private const val KEY_ENC_SPOTIFY_SP_DC = "enc_spotify_sp_dc_v1"
        private const val KEY_ENC_SPOTIFY_ACCESS_TOKEN = "enc_spotify_access_token_v1"
        private const val KEY_SPOTIFY_ACCESS_TOKEN_EXP_MS = "spotify_access_token_exp_ms"
        private const val KEY_SPOTIFY_NAME = "spotify_display_name"
        private const val KEY_SPOTIFY_DISABLE_CANVAS = "spotify_disable_canvas"
        private const val KEY_SPOTIFY_PRIORITIZE_CANVAS = "spotify_prioritize_canvas"
        private const val KEY_SPOTIFY_PLAYLIST_COUNT = "spotify_playlist_count"

        private const val KEY_ENC_DISCORD_TOKEN = "enc_discord_token_v1"
        private const val KEY_DISCORD_NAME = "discord_display_name"
        private const val KEY_DISCORD_WARNING_DISMISSED = "discord_warning_dismissed"
        private const val KEY_DISCORD_PRESENCE_ENABLED = "discord_presence_enabled"
        private const val KEY_DISCORD_LEAD_WITH_SONG = "discord_lead_with_song"
        private const val KEY_DISCORD_SHOW_AUDIO_QUALITY = "discord_show_audio_quality"
        private const val KEY_DISCORD_SHOW_OUTPUT_DEVICE = "discord_show_output_device"
        private const val KEY_DISCORD_ARTWORK_SOURCE = "discord_artwork_source"
        private const val KEY_DISCORD_CUSTOM_CARD_ENABLED = "discord_custom_card_enabled"
        private const val KEY_DISCORD_CUSTOM_STATUS = "discord_custom_status"
        private const val KEY_DISCORD_CUSTOM_WORDING = "discord_custom_wording"
        private const val KEY_DISCORD_BTN1_LABEL = "discord_btn1_label"
        private const val KEY_DISCORD_BTN1_URL = "discord_btn1_url"
        private const val KEY_DISCORD_BTN2_LABEL = "discord_btn2_label"
        private const val KEY_DISCORD_BTN2_URL = "discord_btn2_url"

        private const val KEY_ENC_LB_TOKEN = "enc_listenbrainz_token_v1"
        private const val KEY_LB_USERNAME = "listenbrainz_username"
        private const val KEY_LB_ENABLED = "listenbrainz_enabled"

        const val DEFAULT_CUSTOM_WORDING = "Listening to {title}"

        fun sanitizeSingleToken(raw: String): String {
            return raw.replace("\r", "")
                .replace("\n", "")
                .trim()
                .take(4096)
        }

        /**
         * Validates optional user-provided Discord button URLs.
         * Allows only explicit http:// or https:// URLs with a non-empty host.
         */
        fun sanitizeHttpUrl(raw: String): String {
            val trimmed = raw.trim().take(512)
            if (trimmed.isEmpty()) return ""
            return runCatching {
                val uri = URI(trimmed)
                val scheme = uri.scheme?.lowercase()
                if ((scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()) {
                    trimmed
                } else {
                    ""
                }
            }.getOrDefault("")
        }

        fun isValidOptionalHttpUrl(raw: String): Boolean {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return true
            return sanitizeHttpUrl(trimmed).isNotEmpty()
        }
    }
}
