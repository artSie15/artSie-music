package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.SslErrorHandler
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.json.JSONObject

private const val SPOTIFY_LOGIN_URL =
    "https://accounts.spotify.com/en/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
private const val DISCORD_LOGIN_URL =
    "https://discord.com/login?redirect_to=%2Fchannels%2F%40me"
private const val SPOTIFY_DARK_HEX = "#121212"
private const val DISCORD_DARK_HEX = "#313338"
private val SpotifyDarkBg = Color(0xFF121212)
private val SpotifyGreen = Color(0xFF1ED760)
private val DiscordHeaderBg = Color(0xFF1E1F22)
private val DiscordDarkBg = Color(0xFF313338)
private val DiscordBlurple = Color(0xFF5865F2)
private val WebViewWvRegex = Regex(""";\s*wv\b""")

data class SpotifyWebSession(
    val spDc: String,
    val accessToken: String? = null,
    val expiresAtMs: Long = 0L
)

private fun isAllowedSpotifyAuthHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val lower = host.lowercase()
    return lower == "spotify.com" ||
        lower.endsWith(".spotify.com") ||
        lower.endsWith(".scdn.co") ||
        lower.endsWith(".spotifycdn.com") ||
        lower == "google.com" ||
        lower.endsWith(".google.com") ||
        lower.endsWith(".gstatic.com") ||
        lower.endsWith(".googleusercontent.com") ||
        lower == "facebook.com" ||
        lower.endsWith(".facebook.com") ||
        lower.endsWith(".fbcdn.net") ||
        lower == "apple.com" ||
        lower.endsWith(".apple.com") ||
        lower == "recaptcha.net" ||
        lower.endsWith(".recaptcha.net") ||
        lower == "hcaptcha.com" ||
        lower.endsWith(".hcaptcha.com") ||
        lower == "challenges.cloudflare.com"
}

private fun isAllowedDiscordAuthHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val lower = host.lowercase()
    return lower == "discord.com" ||
        lower.endsWith(".discord.com") ||
        lower == "discord.gg" ||
        lower.endsWith(".discord.gg") ||
        lower == "discordapp.com" ||
        lower.endsWith(".discordapp.com") ||
        lower == "discordapp.net" ||
        lower.endsWith(".discordapp.net") ||
        lower == "hcaptcha.com" ||
        lower.endsWith(".hcaptcha.com") ||
        lower == "cloudflare.com" ||
        lower.endsWith(".cloudflare.com") ||
        lower == "recaptcha.net" ||
        lower.endsWith(".recaptcha.net") ||
        lower == "google.com" ||
        lower.endsWith(".google.com") ||
        lower.endsWith(".gstatic.com")
}

private fun extractSpotifySpDcCookie(): String? {
    val cm = CookieManager.getInstance()
    cm.flush()
    val cookies = listOfNotNull(
        cm.getCookie("https://open.spotify.com"),
        cm.getCookie("https://accounts.spotify.com"),
        cm.getCookie("https://spotify.com"),
        cm.getCookie("https://www.spotify.com")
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
    return runCatching {
        if (value.startsWith("\"") && value.endsWith("\"")) {
            JSONObject("{\"v\":$value}").optString("v")
        } else {
            value
        }
    }.getOrNull()?.trim()?.removeSurrounding("\"")?.takeIf { it.isNotBlank() }
}

private fun buildCleanBrowserUserAgent(defaultUa: String): String {
    return defaultUa
        .replace(WebViewWvRegex, "")
        .replace("Version/4.0 ", "")
        .trim()
}

private fun parseSpotifyAccessTokenPayload(rawJsonResult: String?): Pair<String, Long>? {
    val jsonStr = decodeJsStringResult(rawJsonResult) ?: return null
    return runCatching {
        val obj = JSONObject(jsonStr)
        if (obj.optBoolean("isAnonymous", true)) return null
        val token = obj.optString("accessToken").trim()
        if (token.isEmpty()) return null
        val exp = obj.optLong("accessTokenExpirationTimestampMs", 0L).coerceAtLeast(0L)
        token to exp
    }.getOrNull()
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpotifySignInWebViewDialog(
    onSessionCaptured: (SpotifyWebSession) -> Unit,
    onDismiss: () -> Unit
) {
    var loadProgress by remember { mutableIntStateOf(0) }
    var isPageLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var capturedOnce by remember { mutableStateOf(false) }
    var isExtracting by remember { mutableStateOf(false) }
    var activeWebView by remember { mutableStateOf<WebView?>(null) }

    fun finishWithSession(view: WebView?, spDc: String, tokenPair: Pair<String, Long>?) {
        if (capturedOnce) return
        capturedOnce = true
        isExtracting = false
        CookieManager.getInstance().flush()
        runCatching {
            view?.clearFormData()
            view?.clearHistory()
        }
        onSessionCaptured(
            SpotifyWebSession(
                spDc = spDc,
                accessToken = tokenPair?.first,
                expiresAtMs = tokenPair?.second ?: 0L
            )
        )
    }

    fun tryCaptureSession(
        view: WebView?,
        url: String?,
        forceManual: Boolean,
        allowFallbackFinish: Boolean = true
    ) {
        if (capturedOnce || isExtracting) return
        val spDc = extractSpotifySpDcCookie()
        if (spDc.isNullOrBlank()) {
            if (forceManual) {
                statusText = "Sign in to Spotify first, then tap Verify."
            }
            return
        }
        val host = url?.let { runCatching { Uri.parse(it).host?.lowercase() }.getOrNull() }.orEmpty()
        val path = url?.let { runCatching { Uri.parse(it).path?.lowercase() }.getOrNull() }.orEmpty()
        val onSignedInPage = host.contains("open.spotify.com") ||
            (host.contains("accounts.spotify.com") && path.contains("/status"))
        if (!forceManual && !onSignedInPage) return

        if (view == null) {
            if (allowFallbackFinish || forceManual) finishWithSession(null, spDc, null)
            return
        }
        isExtracting = true
        val script = """
            (function() {
                try {
                    var el = document.getElementById('session');
                    if (el && el.textContent && el.textContent.trim().length > 10) {
                        return el.textContent;
                    }
                    var scripts = document.querySelectorAll('script[type="application/json"]');
                    for (var i = 0; i < scripts.length; i++) {
                        var t = scripts[i].textContent || '';
                        if (t.indexOf('accessToken') !== -1 && t.indexOf('isAnonymous') !== -1) {
                            return t;
                        }
                    }
                    return null;
                } catch (e) {
                    return null;
                }
            })();
        """.trimIndent()
        view.evaluateJavascript(script) { raw ->
            val tokenPair = parseSpotifyAccessTokenPayload(raw)
            if (tokenPair != null || forceManual || (allowFallbackFinish && host.contains("open.spotify.com"))) {
                finishWithSession(view, spDc, tokenPair)
            } else if (allowFallbackFinish && host.contains("accounts.spotify.com") && path.contains("/status")) {
                isExtracting = false
                statusText = "Finishing Spotify sign-in…"
                view.loadUrl("https://open.spotify.com/")
            } else {
                isExtracting = false
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            runCatching {
                activeWebView?.stopLoading()
                activeWebView?.destroy()
            }
            activeWebView = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(SpotifyDarkBg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .testTag("spotify_signin_dialog")
        ) {
            // Clean minimal header matching Spotify dark sign-in
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color.Black)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("spotify_webview_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close Spotify sign in",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Sign in with Spotify",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )
                IconButton(
                    onClick = {
                        errorMessage = null
                        statusText = null
                        isPageLoading = true
                        activeWebView?.reload() ?: Unit
                    },
                    modifier = Modifier.testTag("spotify_webview_reload_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Reload page",
                        tint = Color.White.copy(alpha = 0.85f)
                    )
                }
                TextButton(
                    onClick = {
                        tryCaptureSession(activeWebView, activeWebView?.url, forceManual = true)
                    },
                    modifier = Modifier.testTag("spotify_webview_verify_button")
                ) {
                    Text(
                        text = "Verify",
                        color = SpotifyGreen,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (isPageLoading && loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                    color = SpotifyGreen,
                    trackColor = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (!statusText.isNullOrBlank()) {
                Text(
                    text = statusText.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1F1F1F))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(SpotifyDarkBg)
            ) {
                AndroidView(
                    factory = { ctx ->
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        WebView(ctx).apply {
                            activeWebView = this
                            setBackgroundColor(android.graphics.Color.parseColor(SPOTIFY_DARK_HEX))
                            cm.setAcceptThirdPartyCookies(this, true)
                            isFocusable = true
                            isFocusableInTouchMode = true
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                @Suppress("DEPRECATION")
                                databaseEnabled = true
                                javaScriptCanOpenWindowsAutomatically = true
                                allowFileAccess = false
                                allowContentAccess = false
                                setSupportMultipleWindows(false)
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                userAgentString = buildCleanBrowserUserAgent(userAgentString)
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                    if (newProgress >= 75) {
                                        isPageLoading = false
                                    }
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val uri = request?.url ?: return true
                                    val scheme = uri.scheme?.lowercase().orEmpty()
                                    if (scheme != "https") {
                                        // Ignore app deep links like spotify:// or intent:// without blanking WebView
                                        return true
                                    }
                                    if (!isAllowedSpotifyAuthHost(uri.host)) {
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: Bitmap?
                                ) {
                                    isPageLoading = true
                                    errorMessage = null
                                }

                                override fun onPageCommitVisible(view: WebView?, url: String?) {
                                    isPageLoading = false
                                    tryCaptureSession(view, url, forceManual = false, allowFallbackFinish = false)
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean
                                ) {
                                    tryCaptureSession(view, url, forceManual = false, allowFallbackFinish = false)
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isPageLoading = false
                                    tryCaptureSession(view, url, forceManual = false, allowFallbackFinish = true)
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        isPageLoading = false
                                        errorMessage = "Couldn't load Spotify sign-in (${error?.description ?: "network error"})."
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?
                                ) {
                                    if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
                                        isPageLoading = false
                                        statusText = "Spotify returned HTTP ${errorResponse?.statusCode}. Tap Retry or use sp_dc token."
                                    }
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: SslErrorHandler?,
                                    error: SslError?
                                ) {
                                    handler?.cancel()
                                    isPageLoading = false
                                    errorMessage = "Secure connection to Spotify failed. Check your network and date/time settings."
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    isPageLoading = false
                                    errorMessage = "Browser renderer stopped. Close and reopen Sign in with Spotify."
                                    runCatching { view?.destroy() }
                                    activeWebView = null
                                    return true
                                }
                            }
                            loadUrl(SPOTIFY_LOGIN_URL)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                errorMessage?.let { msg ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(SpotifyDarkBg.copy(alpha = 0.96f))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = {
                                errorMessage = null
                                statusText = null
                                isPageLoading = true
                                activeWebView?.loadUrl(SPOTIFY_LOGIN_URL)
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = SpotifyGreen,
                                contentColor = Color.Black
                            ),
                            modifier = Modifier.testTag("spotify_webview_retry_button")
                        ) {
                            Text("Retry", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun DiscordSignInWebViewDialog(
    onTokenCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var loadProgress by remember { mutableIntStateOf(0) }
    var isPageLoading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var statusText by remember { mutableStateOf("Signing in opens Discord's login page. Nothing is typed into artSie.") }
    var capturedOnce by remember { mutableStateOf(false) }
    var isCheckingToken by remember { mutableStateOf(false) }
    var activeWebView by remember { mutableStateOf<WebView?>(null) }

    fun finishWithToken(view: WebView?, token: String) {
        if (capturedOnce) return
        capturedOnce = true
        isCheckingToken = false
        CookieManager.getInstance().flush()
        runCatching {
            view?.clearFormData()
            view?.clearHistory()
        }
        onTokenCaptured(token)
    }

    fun tryExtractToken(view: WebView?, showHintOnMiss: Boolean = false) {
        if (capturedOnce || isCheckingToken || view == null) return
        isCheckingToken = true
        // Use separate try/catch blocks because Discord deletes window.localStorage on top-level window.
        val script = """
            (function() {
                function pickFromStorage(s) {
                    if (!s) return null;
                    try {
                        var t = s.getItem('token');
                        if (t && t.length > 20) return t;
                    } catch (e) {}
                    try {
                        var raw = s.getItem('tokens');
                        if (raw) {
                            var map = JSON.parse(raw);
                            var keys = Object.keys(map || {});
                            for (var i = 0; i < keys.length; i++) {
                                var v = map[keys[i]];
                                if (typeof v === 'string' && v.length > 20) return v;
                            }
                        }
                    } catch (e) {}
                    return null;
                }
                var iframe = null;
                try {
                    iframe = document.createElement('iframe');
                    iframe.style.display = 'none';
                    document.body.appendChild(iframe);
                    var it = pickFromStorage(iframe.contentWindow && iframe.contentWindow.localStorage);
                    if (it) return it;
                } catch (e) {} finally {
                    try { if (iframe && iframe.parentNode) iframe.parentNode.removeChild(iframe); } catch (e) {}
                }
                try {
                    var wt = pickFromStorage(window.localStorage);
                    if (wt) return wt;
                } catch (e) {}
                return null;
            })();
        """.trimIndent()
        view.evaluateJavascript(script) { raw ->
            isCheckingToken = false
            if (capturedOnce) return@evaluateJavascript
            val token = decodeJsStringResult(raw)?.takeIf { it.length >= 20 }
            if (!token.isNullOrBlank()) {
                finishWithToken(view, token)
            } else if (showHintOnMiss) {
                statusText = "Finish signing into Discord until your account loads, then tap Verify."
            }
        }
    }

    // Periodically check for SPA login completion without requiring manual Verify.
    androidx.compose.runtime.LaunchedEffect(capturedOnce, activeWebView) {
        while (!capturedOnce) {
            kotlinx.coroutines.delay(1500L)
            val wv = activeWebView ?: continue
            val currentUrl = wv.url.orEmpty()
            val path = runCatching { Uri.parse(currentUrl).path.orEmpty().lowercase() }.getOrDefault("")
            if (path.startsWith("/channels") || path.startsWith("/app")) {
                tryExtractToken(wv, showHintOnMiss = false)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            CookieManager.getInstance().flush()
            runCatching {
                activeWebView?.stopLoading()
                activeWebView?.destroy()
            }
            activeWebView = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(DiscordDarkBg)
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .testTag("discord_signin_dialog")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(DiscordHeaderBg)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("discord_webview_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = "Close Discord sign in",
                        tint = Color.White
                    )
                }
                Text(
                    text = "Sign in with Discord",
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )
                IconButton(
                    onClick = {
                        errorMessage = null
                        statusText = "Signing in opens Discord's login page. Nothing is typed into artSie."
                        isPageLoading = true
                        activeWebView?.reload() ?: Unit
                    },
                    modifier = Modifier.testTag("discord_webview_reload_button")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Reload page",
                        tint = Color.White.copy(alpha = 0.85f)
                    )
                }
                TextButton(
                    onClick = { tryExtractToken(activeWebView, showHintOnMiss = true) },
                    modifier = Modifier.testTag("discord_webview_verify_button")
                ) {
                    Text(
                        text = "Verify",
                        color = DiscordBlurple,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (isPageLoading && loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                    color = DiscordBlurple,
                    trackColor = Color.White.copy(alpha = 0.12f),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.78f),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Color(0xFF2B2D31))
                    .padding(horizontal = 16.dp, vertical = 8.dp)
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(DiscordDarkBg)
            ) {
                AndroidView(
                    factory = { ctx ->
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        WebView(ctx).apply {
                            activeWebView = this
                            setBackgroundColor(android.graphics.Color.parseColor(DISCORD_DARK_HEX))
                            cm.setAcceptThirdPartyCookies(this, true)
                            isFocusable = true
                            isFocusableInTouchMode = true
                            settings.apply {
                                javaScriptEnabled = true
                                domStorageEnabled = true
                                @Suppress("DEPRECATION")
                                databaseEnabled = true
                                javaScriptCanOpenWindowsAutomatically = true
                                allowFileAccess = false
                                allowContentAccess = false
                                setSupportMultipleWindows(false)
                                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                useWideViewPort = true
                                loadWithOverviewMode = true
                                loadsImagesAutomatically = true
                                cacheMode = WebSettings.LOAD_DEFAULT
                                userAgentString = buildCleanBrowserUserAgent(userAgentString)
                            }
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    loadProgress = newProgress
                                    if (newProgress >= 75) {
                                        isPageLoading = false
                                    }
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val uri = request?.url ?: return true
                                    val scheme = uri.scheme?.lowercase().orEmpty()
                                    if (scheme != "https") {
                                        // Ignore discord:// or intent:// handoff links so login stays inside WebView.
                                        return true
                                    }
                                    if (!isAllowedDiscordAuthHost(uri.host)) {
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageStarted(
                                    view: WebView?,
                                    url: String?,
                                    favicon: Bitmap?
                                ) {
                                    isPageLoading = true
                                    errorMessage = null
                                }

                                override fun onPageCommitVisible(view: WebView?, url: String?) {
                                    isPageLoading = false
                                    val path = url?.let { runCatching { Uri.parse(it).path?.lowercase() }.getOrNull() }.orEmpty()
                                    if (path.startsWith("/channels") || path.startsWith("/app")) {
                                        tryExtractToken(view, showHintOnMiss = false)
                                    }
                                }

                                override fun doUpdateVisitedHistory(
                                    view: WebView?,
                                    url: String?,
                                    isReload: Boolean
                                ) {
                                    val path = url?.let { runCatching { Uri.parse(it).path?.lowercase() }.getOrNull() }.orEmpty()
                                    if (path.startsWith("/channels") || path.startsWith("/app")) {
                                        tryExtractToken(view, showHintOnMiss = false)
                                    }
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isPageLoading = false
                                    if (capturedOnce) return
                                    val path = url?.let { runCatching { Uri.parse(it).path?.lowercase() }.getOrNull() }.orEmpty()
                                    if (path.startsWith("/channels") || path.startsWith("/app")) {
                                        tryExtractToken(view, showHintOnMiss = false)
                                    }
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    if (request?.isForMainFrame == true) {
                                        isPageLoading = false
                                        errorMessage = "Couldn't load Discord login (${error?.description ?: "network error"})."
                                    }
                                }

                                override fun onReceivedHttpError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    errorResponse: WebResourceResponse?
                                ) {
                                    if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
                                        isPageLoading = false
                                        statusText = "Discord returned HTTP ${errorResponse?.statusCode}. Tap Reload or use 'Enter a token instead'."
                                    }
                                }

                                override fun onReceivedSslError(
                                    view: WebView?,
                                    handler: SslErrorHandler?,
                                    error: SslError?
                                ) {
                                    handler?.cancel()
                                    isPageLoading = false
                                    errorMessage = "Secure connection to Discord failed. Check your network and date/time settings."
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    isPageLoading = false
                                    errorMessage = "Browser renderer stopped. Close and reopen to retry."
                                    runCatching { view?.destroy() }
                                    activeWebView = null
                                    return true
                                }
                            }
                            loadUrl(DISCORD_LOGIN_URL)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                errorMessage?.let { msg ->
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(DiscordDarkBg.copy(alpha = 0.96f))
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.White,
                            textAlign = TextAlign.Center
                        )
                        Button(
                            onClick = {
                                errorMessage = null
                                isPageLoading = true
                                activeWebView?.loadUrl(DISCORD_LOGIN_URL)
                            },
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = DiscordBlurple,
                                contentColor = Color.White
                            ),
                            modifier = Modifier.testTag("discord_webview_retry_button")
                        ) {
                            Text("Retry", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}
