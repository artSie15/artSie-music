package com.example.data.local

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class GoogleAuthState(
    val isSignedIn: Boolean = false,
    val accountLabel: String? = null,
    val signedInAtMs: Long = 0L
)

/**
 * Hardware-backed Android Keystore (AES-256-GCM) store for YouTube Music session cookies.
 * Never persists passwords, and never exposes raw cookie strings in logs or diagnostics.
 */
class AuthCookieStore(context: Context) {
    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _authState = MutableStateFlow(readInitialState())
    val authState: StateFlow<GoogleAuthState> = _authState.asStateFlow()

    private fun readInitialState(): GoogleAuthState {
        val signedIn = !getCookieHeader().isNullOrBlank()
        val label = prefs.getString(KEY_ACCOUNT_LABEL, null)
        val ts = prefs.getLong(KEY_SIGNED_IN_AT, 0L)
        return GoogleAuthState(
            isSignedIn = signedIn,
            accountLabel = if (signedIn) label else null,
            signedInAtMs = if (signedIn) ts else 0L
        )
    }

    @Synchronized
    fun saveCookies(rawCookies: String, accountLabel: String? = null) {
        val normalized = normalizeCookies(rawCookies)
        if (normalized.isBlank()) return

        val encrypted = encryptString(normalized)
        prefs.edit()
            .putString(KEY_ENC_COOKIES, encrypted)
            .putString(KEY_ACCOUNT_LABEL, accountLabel?.trim()?.ifBlank { null } ?: "Google Account")
            .putLong(KEY_SIGNED_IN_AT, System.currentTimeMillis())
            .apply()

        _authState.value = GoogleAuthState(
            isSignedIn = true,
            accountLabel = prefs.getString(KEY_ACCOUNT_LABEL, "Google Account"),
            signedInAtMs = prefs.getLong(KEY_SIGNED_IN_AT, 0L)
        )
    }

    @Synchronized
    fun updateAccountLabel(label: String) {
        if (!_authState.value.isSignedIn || label.isBlank()) return
        val clean = label.trim().take(64)
        prefs.edit().putString(KEY_ACCOUNT_LABEL, clean).apply()
        _authState.value = _authState.value.copy(accountLabel = clean)
    }

    @Synchronized
    fun getCookieHeader(): String? {
        val blob = prefs.getString(KEY_ENC_COOKIES, null) ?: return null
        return runCatching { decryptString(blob) }.getOrNull()?.takeIf { it.isNotBlank() }
    }

    fun getSapisid(): String? {
        val cookieHeader = getCookieHeader() ?: return null
        return extractCookieValue(cookieHeader, "__Secure-3PAPISID")
            ?: extractCookieValue(cookieHeader, "__Secure-1PAPISID")
            ?: extractCookieValue(cookieHeader, "SAPISID")
    }

    fun computeAuthorizationHeader(
        origin: String = "https://music.youtube.com",
        timestampSec: Long = System.currentTimeMillis() / 1000L
    ): String? {
        val cookieHeader = getCookieHeader() ?: return null
        return computeAuthorizationHeader(cookieHeader, origin, timestampSec)
    }

    @Synchronized
    fun clearSession() {
        prefs.edit()
            .remove(KEY_ENC_COOKIES)
            .remove(KEY_ACCOUNT_LABEL)
            .remove(KEY_SIGNED_IN_AT)
            .apply()
        _authState.value = GoogleAuthState(isSignedIn = false)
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
        private const val KEY_ALIAS = "artsong_ytm_session_aes_gcm"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        private const val PREFS_NAME = "artsong_secure_ytm_auth"
        private const val KEY_ENC_COOKIES = "enc_cookies_v1"
        private const val KEY_ACCOUNT_LABEL = "account_label"
        private const val KEY_SIGNED_IN_AT = "signed_in_at"

        fun normalizeCookies(raw: String): String {
            return raw.split(";")
                .map { it.trim() }
                .filter { it.contains("=") }
                .distinctBy { it.substringBefore("=").trim() }
                .joinToString("; ")
        }

        fun extractCookieValue(cookieHeader: String, name: String): String? {
            return cookieHeader.split(";")
                .map { it.trim() }
                .firstOrNull { it.startsWith("$name=") }
                ?.substringAfter('=')
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }

        fun hasValidYouTubeSessionCookies(cookieHeader: String?): Boolean {
            if (cookieHeader.isNullOrBlank()) return false
            val hasSapisid = extractCookieValue(cookieHeader, "SAPISID") != null ||
                extractCookieValue(cookieHeader, "__Secure-1PAPISID") != null ||
                extractCookieValue(cookieHeader, "__Secure-3PAPISID") != null
            val hasSid = extractCookieValue(cookieHeader, "SID") != null ||
                extractCookieValue(cookieHeader, "__Secure-1PSID") != null ||
                extractCookieValue(cookieHeader, "__Secure-3PSID") != null
            return hasSapisid && hasSid
        }

        fun computeSapisidHash(
            sapisid: String,
            origin: String = "https://music.youtube.com",
            timestampSec: Long = System.currentTimeMillis() / 1000L,
            scheme: String = "SAPISIDHASH"
        ): String {
            val payload = "$timestampSec $sapisid $origin"
            val digest = MessageDigest.getInstance("SHA-1")
                .digest(payload.toByteArray(StandardCharsets.UTF_8))
            val hex = digest.joinToString("") { "%02x".format(it) }
            return "$scheme ${timestampSec}_$hex"
        }

        fun computeAuthorizationHeader(
            cookieHeader: String,
            origin: String = "https://music.youtube.com",
            timestampSec: Long = System.currentTimeMillis() / 1000L
        ): String? {
            val sapisid = extractCookieValue(cookieHeader, "SAPISID")
                ?: extractCookieValue(cookieHeader, "__Secure-3PAPISID")
            val oneP = extractCookieValue(cookieHeader, "__Secure-1PAPISID")
            val threeP = extractCookieValue(cookieHeader, "__Secure-3PAPISID")

            val tokens = buildList {
                if (!sapisid.isNullOrBlank()) {
                    add(computeSapisidHash(sapisid, origin, timestampSec, "SAPISIDHASH"))
                }
                if (!oneP.isNullOrBlank()) {
                    add(computeSapisidHash(oneP, origin, timestampSec, "SAPISID1PHASH"))
                }
                if (!threeP.isNullOrBlank()) {
                    add(computeSapisidHash(threeP, origin, timestampSec, "SAPISID3PHASH"))
                }
            }
            return tokens.takeIf { it.isNotEmpty() }?.joinToString(" ")
        }
    }
}
