package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.BuildConfig
import com.example.data.model.JellyfinCredentials
import com.example.data.model.MusicSourcesState
import com.example.data.model.ServerUrlValidator
import com.example.data.model.SubsonicCredentials
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore (AES-256-GCM) store for self-hosted music server
 * credentials and source toggles. Excluded from Auto Backup and device transfer.
 *
 * Jamendo's optional client ID is read strictly from [BuildConfig.JAMENDO_CLIENT_ID]
 * (configured via AI Studio's Secrets panel) and is never persisted here.
 */
class MusicSourceConfigStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var cachedJellyfin: JellyfinCredentials? = null

    private val _state = MutableStateFlow(buildState())
    val state: StateFlow<MusicSourcesState> = _state.asStateFlow()

    init {
        cachedJellyfin = readJellyfinLocked()
    }

    fun getJamendoClientId(): String? {
        val value = runCatching { BuildConfig.JAMENDO_CLIENT_ID }.getOrNull()?.trim()
        return value?.takeIf { ServerUrlValidator.isConfiguredClientId(it) }
    }

    fun isJamendoConfigured(): Boolean = getJamendoClientId() != null

    @Synchronized
    fun setInternetArchiveEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_IA_ENABLED, enabled).apply()
        _state.value = buildState()
    }

    @Synchronized
    fun setJamendoEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_JAM_ENABLED, enabled).apply()
        _state.value = buildState()
    }

    @Synchronized
    fun saveSubsonic(
        baseUrl: String,
        username: String,
        password: String,
        serverLabel: String = "",
        enabled: Boolean = true
    ) {
        val cleanUrl = ServerUrlValidator.normalizeBaseUrl(baseUrl).getOrThrow()
        val cleanUser = username.trim()
        val encryptedPassword = encryptString(password)
        prefs.edit()
            .putString(KEY_SUB_URL, cleanUrl)
            .putString(KEY_SUB_USER, cleanUser)
            .putString(KEY_SUB_ENC_PASS, encryptedPassword)
            .putString(KEY_SUB_LABEL, serverLabel.trim().take(64))
            .putBoolean(KEY_SUB_ENABLED, enabled)
            .apply()
        _state.value = buildState()
    }

    @Synchronized
    fun setSubsonicEnabled(enabled: Boolean) {
        if (prefs.getString(KEY_SUB_URL, null).isNullOrBlank()) return
        prefs.edit().putBoolean(KEY_SUB_ENABLED, enabled).apply()
        _state.value = buildState()
    }

    @Synchronized
    fun clearSubsonic() {
        prefs.edit()
            .remove(KEY_SUB_URL)
            .remove(KEY_SUB_USER)
            .remove(KEY_SUB_ENC_PASS)
            .remove(KEY_SUB_LABEL)
            .putBoolean(KEY_SUB_ENABLED, false)
            .apply()
        _state.value = buildState()
    }

    @Synchronized
    fun getSubsonicCredentials(): SubsonicCredentials? {
        val url = prefs.getString(KEY_SUB_URL, null)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val user = prefs.getString(KEY_SUB_USER, null)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val encPass = prefs.getString(KEY_SUB_ENC_PASS, null) ?: return null
        val pass = runCatching { decryptString(encPass) }.getOrNull()?.takeIf { it.isNotEmpty() } ?: return null
        val enabled = prefs.getBoolean(KEY_SUB_ENABLED, true)
        val label = prefs.getString(KEY_SUB_LABEL, "").orEmpty()
        return SubsonicCredentials(
            baseUrl = url,
            username = user,
            password = pass,
            enabled = enabled,
            serverLabel = label
        )
    }

    @Synchronized
    fun getOrCreateJellyfinDeviceId(): String {
        val existing = prefs.getString(KEY_JF_DEVICE_ID, null)?.trim()?.takeIf { it.isNotBlank() }
        if (existing != null) return existing
        val created = "artsong-${UUID.randomUUID()}"
        prefs.edit().putString(KEY_JF_DEVICE_ID, created).apply()
        return created
    }

    @Synchronized
    fun saveJellyfinSession(
        baseUrl: String,
        username: String,
        userId: String,
        accessToken: String,
        deviceId: String,
        serverLabel: String = "",
        enabled: Boolean = true
    ) {
        val cleanUrl = ServerUrlValidator.normalizeBaseUrl(baseUrl).getOrThrow()
        val encryptedToken = encryptString(accessToken)
        prefs.edit()
            .putString(KEY_JF_URL, cleanUrl)
            .putString(KEY_JF_USER, username.trim())
            .putString(KEY_JF_USER_ID, userId.trim())
            .putString(KEY_JF_ENC_TOKEN, encryptedToken)
            .putString(KEY_JF_DEVICE_ID, deviceId.trim())
            .putString(KEY_JF_LABEL, serverLabel.trim().take(64))
            .putBoolean(KEY_JF_ENABLED, enabled)
            .apply()
        cachedJellyfin = JellyfinCredentials(
            baseUrl = cleanUrl,
            username = username.trim(),
            userId = userId.trim(),
            accessToken = accessToken,
            deviceId = deviceId.trim(),
            enabled = enabled,
            serverLabel = serverLabel.trim().take(64)
        )
        _state.value = buildState()
    }

    @Synchronized
    fun setJellyfinEnabled(enabled: Boolean) {
        if (prefs.getString(KEY_JF_URL, null).isNullOrBlank()) return
        prefs.edit().putBoolean(KEY_JF_ENABLED, enabled).apply()
        cachedJellyfin = cachedJellyfin?.copy(enabled = enabled)
        _state.value = buildState()
    }

    @Synchronized
    fun clearJellyfin() {
        prefs.edit()
            .remove(KEY_JF_URL)
            .remove(KEY_JF_USER)
            .remove(KEY_JF_USER_ID)
            .remove(KEY_JF_ENC_TOKEN)
            .remove(KEY_JF_LABEL)
            .putBoolean(KEY_JF_ENABLED, false)
            .apply()
        cachedJellyfin = null
        _state.value = buildState()
    }

    @Synchronized
    fun getJellyfinCredentials(): JellyfinCredentials? {
        cachedJellyfin?.let { return it }
        return readJellyfinLocked().also { cachedJellyfin = it }
    }

    private fun readJellyfinLocked(): JellyfinCredentials? {
        val url = prefs.getString(KEY_JF_URL, null)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val user = prefs.getString(KEY_JF_USER, null)?.trim().orEmpty()
        val userId = prefs.getString(KEY_JF_USER_ID, null)?.trim()?.takeIf { it.isNotBlank() } ?: return null
        val encToken = prefs.getString(KEY_JF_ENC_TOKEN, null) ?: return null
        val token = runCatching { decryptString(encToken) }.getOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val deviceId = prefs.getString(KEY_JF_DEVICE_ID, null)?.trim()?.takeIf { it.isNotBlank() } ?: "artsong-android"
        val enabled = prefs.getBoolean(KEY_JF_ENABLED, true)
        val label = prefs.getString(KEY_JF_LABEL, "").orEmpty()
        return JellyfinCredentials(
            baseUrl = url,
            username = user,
            userId = userId,
            accessToken = token,
            deviceId = deviceId,
            enabled = enabled,
            serverLabel = label
        )
    }

    /**
     * Returns Jellyfin's `Authorization: MediaBrowser ...` header ONLY when [targetUrl]
     * matches the exact scheme, host, and port of the user's configured Jellyfin server.
     * Safe to invoke from OkHttp network interceptors (never leaks tokens across redirects).
     */
    fun authHeadersForUrl(targetUrl: String): Map<String, String> {
        val jf = cachedJellyfin ?: return emptyMap()
        if (jf.accessToken.isBlank()) return emptyMap()
        if (!ServerUrlValidator.sameOrigin(jf.baseUrl, targetUrl)) return emptyMap()
        val header = formatJellyfinAuthHeader(deviceId = jf.deviceId, token = jf.accessToken)
        return mapOf("Authorization" to header)
    }

    private fun buildState(): MusicSourcesState {
        val jamConfigured = isJamendoConfigured()
        val jamEnabled = if (jamConfigured) prefs.getBoolean(KEY_JAM_ENABLED, true) else false
        val subUrl = prefs.getString(KEY_SUB_URL, "").orEmpty()
        val subUser = prefs.getString(KEY_SUB_USER, "").orEmpty()
        val subConfigured = subUrl.isNotBlank() && subUser.isNotBlank() && !prefs.getString(KEY_SUB_ENC_PASS, null).isNullOrBlank()
        val jfUrl = prefs.getString(KEY_JF_URL, "").orEmpty()
        val jfUser = prefs.getString(KEY_JF_USER, "").orEmpty()
        val jfConfigured = jfUrl.isNotBlank() && !prefs.getString(KEY_JF_USER_ID, null).isNullOrBlank() &&
            !prefs.getString(KEY_JF_ENC_TOKEN, null).isNullOrBlank()
        return MusicSourcesState(
            internetArchiveEnabled = prefs.getBoolean(KEY_IA_ENABLED, false),
            jamendoConfigured = jamConfigured,
            jamendoEnabled = jamEnabled,
            subsonicConfigured = subConfigured,
            subsonicEnabled = subConfigured && prefs.getBoolean(KEY_SUB_ENABLED, true),
            subsonicServerUrl = subUrl,
            subsonicUsername = subUser,
            subsonicServerLabel = prefs.getString(KEY_SUB_LABEL, "").orEmpty(),
            jellyfinConfigured = jfConfigured,
            jellyfinEnabled = jfConfigured && prefs.getBoolean(KEY_JF_ENABLED, true),
            jellyfinServerUrl = jfUrl,
            jellyfinUsername = jfUser,
            jellyfinServerLabel = prefs.getString(KEY_JF_LABEL, "").orEmpty()
        )
    }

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
        private const val KEY_ALIAS = "artsong_music_sources_aes_gcm"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "artsong_secure_music_sources"

        private const val KEY_IA_ENABLED = "ia_enabled"
        private const val KEY_JAM_ENABLED = "jam_enabled"
        private const val KEY_SUB_ENABLED = "sub_enabled"
        private const val KEY_SUB_URL = "sub_url"
        private const val KEY_SUB_USER = "sub_user"
        private const val KEY_SUB_ENC_PASS = "sub_enc_pass_v1"
        private const val KEY_SUB_LABEL = "sub_label"
        private const val KEY_JF_ENABLED = "jf_enabled"
        private const val KEY_JF_URL = "jf_url"
        private const val KEY_JF_USER = "jf_user"
        private const val KEY_JF_USER_ID = "jf_user_id"
        private const val KEY_JF_ENC_TOKEN = "jf_enc_token_v1"
        private const val KEY_JF_DEVICE_ID = "jf_device_id"
        private const val KEY_JF_LABEL = "jf_label"

        fun formatJellyfinAuthHeader(deviceId: String, token: String? = null): String {
            val safeDeviceId = deviceId.replace("\"", "").replace("\r", "").replace("\n", "").take(96)
            val base = "MediaBrowser Client=\"artSong\", Device=\"Android\", DeviceId=\"$safeDeviceId\", Version=\"1.0.0\""
            val cleanToken = token?.replace("\"", "")?.replace("\r", "")?.replace("\n", "")?.trim()
            return if (!cleanToken.isNullOrEmpty()) "$base, Token=\"$cleanToken\"" else base
        }
    }
}
