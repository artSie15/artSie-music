package com.example.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

private const val SPOTIFY_LOGIN_URL =
    "https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
private const val DISCORD_LOGIN_URL = "https://discord.com/login"

private fun isAllowedSpotifyAuthHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val lower = host.lowercase()
    return lower == "accounts.spotify.com" ||
        lower == "open.spotify.com" ||
        lower == "www.spotify.com" ||
        lower.endsWith(".spotify.com") ||
        lower == "accounts.google.com" ||
        lower.endsWith(".google.com") ||
        lower.endsWith(".gstatic.com") ||
        lower == "www.facebook.com" ||
        lower == "m.facebook.com" ||
        lower == "appleid.apple.com" ||
        lower == "www.recaptcha.net"
}

private fun isAllowedDiscordAuthHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val lower = host.lowercase()
    return lower == "discord.com" ||
        lower.endsWith(".discord.com") ||
        lower == "discordapp.com" ||
        lower.endsWith(".discordapp.com") ||
        lower == "hcaptcha.com" ||
        lower.endsWith(".hcaptcha.com") ||
        lower == "challenges.cloudflare.com"
}

private fun extractSpotifySpDcCookie(): String? {
    val cm = CookieManager.getInstance()
    cm.flush()
    val cookies = listOfNotNull(
        cm.getCookie("https://open.spotify.com"),
        cm.getCookie("https://accounts.spotify.com"),
        cm.getCookie("https://spotify.com")
    ).joinToString("; ")
    return cookies.split(";")
        .map { it.trim() }
        .firstOrNull { it.startsWith("sp_dc=") }
        ?.substringAfter('=')
        ?.trim()
        ?.takeIf { it.isNotBlank() }
}

private fun decodeJsStringResult(raw: String?): String? {
    val value = raw?.trim() ?: return null
    if (value == "null" || value == "undefined" || value.isBlank()) return null
    val unquoted = if (value.length >= 2 && value.first() == '"' && value.last() == '"') {
        value.substring(1, value.length - 1)
            .replace("\\\"", "\"")
            .replace("\\\\", "\\")
    } else {
        value
    }
    return unquoted.trim().removeSurrounding("\"").takeIf { it.length >= 20 }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpotifySignInWebViewDialog(
    onSpDcCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var isPageLoading by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf("Sign in with Spotify. Playback uses YouTube Music.") }
    var capturedOnce by remember { mutableStateOf(false) }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Sign in with Spotify") },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("spotify_webview_close_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Close Spotify sign in")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                val spDc = extractSpotifySpDcCookie()
                                if (!spDc.isNullOrBlank()) {
                                    capturedOnce = true
                                    onSpDcCaptured(spDc)
                                } else {
                                    statusText = "Complete Spotify sign-in until open.spotify.com loads."
                                }
                            },
                            modifier = Modifier.testTag("spotify_webview_verify_button")
                        ) {
                            Text("Verify")
                        }
                    }
                )
            },
            bottomBar = {
                Surface(tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("spotify_signin_dialog")
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AndroidView(
                    factory = { ctx ->
                        CookieManager.getInstance().setAcceptCookie(true)
                        WebView(ctx).apply {
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                setSupportMultipleWindows(false)
                                userAgentString = userAgentString.replace("; wv)", ")")
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val uri = request?.url ?: return true
                                    if (uri.scheme != "https" || !isAllowedSpotifyAuthHost(uri.host)) {
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: android.graphics.Bitmap?
                                ) {
                                    isPageLoading = true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isPageLoading = false
                                    if (capturedOnce) return
                                    val host = url?.let { runCatching { Uri.parse(it).host?.lowercase() }.getOrNull() }.orEmpty()
                                    val spDc = extractSpotifySpDcCookie()
                                    if (host.contains("open.spotify.com") && !spDc.isNullOrBlank()) {
                                        capturedOnce = true
                                        CookieManager.getInstance().flush()
                                        clearFormData()
                                        clearHistory()
                                        onSpDcCaptured(spDc)
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    isPageLoading = false
                                    statusText = "Browser renderer stopped. Close and reopen to retry."
                                    runCatching { view?.destroy() }
                                    return true
                                }
                            }
                            loadUrl(SPOTIFY_LOGIN_URL)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (isPageLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(36.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DiscordSignInWebViewDialog(
    onTokenCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var isPageLoading by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf("Signing in opens Discord's login page. Nothing is typed into artSie.") }
    var capturedOnce by remember { mutableStateOf(false) }
    var activeWebView by remember { mutableStateOf<WebView?>(null) }

    fun tryExtractToken(view: WebView?) {
        if (capturedOnce || view == null) return
        val script = """
            (function() {
                try {
                    var t = window.localStorage.getItem('token');
                    if (t && t.length > 10) return t;
                    var iframe = document.createElement('iframe');
                    document.body.appendChild(iframe);
                    var it = iframe.contentWindow.localStorage.getItem('token');
                    iframe.remove();
                    return it || null;
                } catch (e) {
                    return null;
                }
            })();
        """.trimIndent()
        view.evaluateJavascript(script) { raw ->
            if (capturedOnce) return@evaluateJavascript
            val token = decodeJsStringResult(raw)
            if (!token.isNullOrBlank()) {
                capturedOnce = true
                CookieManager.getInstance().flush()
                view.clearFormData()
                view.clearHistory()
                onTokenCaptured(token)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Sign in with Discord") },
                    navigationIcon = {
                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier.testTag("discord_webview_close_button")
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Close Discord sign in")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                tryExtractToken(activeWebView)
                                if (!capturedOnce) {
                                    statusText = "Finish signing into Discord first, then tap Verify."
                                }
                            },
                            modifier = Modifier.testTag("discord_webview_verify_button")
                        ) {
                            Text("Verify")
                        }
                    }
                )
            },
            bottomBar = {
                Surface(tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = statusText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .testTag("discord_signin_dialog")
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AndroidView(
                    factory = { ctx ->
                        CookieManager.getInstance().setAcceptCookie(true)
                        WebView(ctx).apply {
                            activeWebView = this
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                allowFileAccess = false
                                allowContentAccess = false
                                setSupportMultipleWindows(false)
                                userAgentString = userAgentString.replace("; wv)", ")")
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val uri = request?.url ?: return true
                                    if (uri.scheme != "https" || !isAllowedDiscordAuthHost(uri.host)) {
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: android.graphics.Bitmap?
                                ) {
                                    isPageLoading = true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isPageLoading = false
                                    if (capturedOnce) return
                                    val parsed = url?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                    val path = parsed?.path.orEmpty().lowercase()
                                    if (path.startsWith("/channels") || path.startsWith("/app")) {
                                        tryExtractToken(view)
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    isPageLoading = false
                                    statusText = "Browser renderer stopped. Close and reopen to retry."
                                    runCatching { view?.destroy() }
                                    return true
                                }
                            }
                            loadUrl(DISCORD_LOGIN_URL)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                if (isPageLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .size(36.dp)
                    )
                }
            }
        }
    }
}
