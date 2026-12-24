package com.example.ui.screens

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.os.Message
import android.view.View
import android.view.ViewGroup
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
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import kotlinx.coroutines.delay
import org.json.JSONObject

private const val SPOTIFY_LOGIN_URL =
    "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
private const val DISCORD_LOGIN_URL = "https://discord.com/login"
private const val SPOTIFY_DARK_HEX = "#121212"
private const val DISCORD_DARK_HEX = "#313338"
private const val LOAD_WATCHDOG_TIMEOUT_MS = 12_000L

private val SpotifyDarkBg = Color(0xFF121212)
private val SpotifyGreen = Color(0xFF1ED760)
private val DiscordHeaderBg = Color(0xFF1E1F22)
private val DiscordDarkBg = Color(0xFF313338)
private val DiscordBlurple = Color(0xFF5865F2)
private val WebViewWvRegex = Regex(""";\s*wv\b""")
private val MultiSpaceRegex = Regex("""\s{2,}""")

data class SpotifyWebSession(
    val spDc: String,
    val accessToken: String? = null,
    val expiresAtMs: Long = 0L
)

private fun hostMatches(lowerHost: String, domain: String): Boolean {
    return lowerHost == domain || lowerHost.endsWith(".$domain")
}

private fun isAllowedSpotifyAuthHost(host: String?): Boolean {
    val lower = host?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
    return hostMatches(lower, "spotify.com") ||
        hostMatches(lower, "scdn.co") ||
        hostMatches(lower, "spotifycdn.com") ||
        hostMatches(lower, "spotify.link") ||
        hostMatches(lower, "spotify.app.link") ||
        hostMatches(lower, "google.com") ||
        hostMatches(lower, "gstatic.com") ||
        hostMatches(lower, "googleusercontent.com") ||
        hostMatches(lower, "youtube.com") ||
        hostMatches(lower, "facebook.com") ||
        hostMatches(lower, "fbcdn.net") ||
        hostMatches(lower, "apple.com") ||
        hostMatches(lower, "recaptcha.net") ||
        hostMatches(lower, "hcaptcha.com") ||
        hostMatches(lower, "cloudflare.com") ||
        hostMatches(lower, "cookielaw.org") ||
        hostMatches(lower, "onetrust.com")
}

private fun isAllowedDiscordAuthHost(host: String?): Boolean {
    val lower = host?.lowercase()?.takeIf { it.isNotBlank() } ?: return false
    return hostMatches(lower, "discord.com") ||
        hostMatches(lower, "discord.gg") ||
        hostMatches(lower, "discordapp.com") ||
        hostMatches(lower, "discordapp.net") ||
        hostMatches(lower, "discordstatus.com") ||
        hostMatches(lower, "hcaptcha.com") ||
        hostMatches(lower, "cloudflare.com") ||
        hostMatches(lower, "recaptcha.net") ||
        hostMatches(lower, "google.com") ||
        hostMatches(lower, "gstatic.com") ||
        hostMatches(lower, "googleusercontent.com") ||
        hostMatches(lower, "youtube.com") ||
        hostMatches(lower, "apple.com")
}

private fun extractSpotifySpDcCookie(): String? {
    return runCatching {
        val cm = CookieManager.getInstance()
        cm.flush()
        val cookies = listOfNotNull(
            cm.getCookie("https://open.spotify.com"),
            cm.getCookie("https://accounts.spotify.com"),
            cm.getCookie("https://spotify.com"),
            cm.getCookie("https://www.spotify.com")
        ).joinToString("; ")
        cookies.split(";")
            .map { it.trim() }
            .firstOrNull { it.startsWith("sp_dc=") }
            ?.substringAfter('=')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
    }.getOrNull()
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
        .replace(MultiSpaceRegex, " ")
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

private fun openUrlInExternalBrowser(context: Context, url: String): Boolean {
    return runCatching {
        val uri = Uri.parse(url)
        if (uri.scheme?.lowercase() != "https") return false
        val intent = Intent(Intent.ACTION_VIEW, uri).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)
}

@Composable
private fun AuthWebViewDialogFrame(
    providerName: String,
    title: String,
    loginUrl: String,
    headerColor: Color,
    backgroundColor: Color,
    backgroundHex: String,
    accentColor: Color,
    accentContentColor: Color,
    dialogTestTag: String,
    testTagPrefix: String,
    isAllowedHost: (String?) -> Boolean,
    initialStatusText: String? = null,
    statusText: String?,
    onStatusTextChange: (String?) -> Unit,
    onWebViewReady: (WebView?) -> Unit,
    onUrlEvent: (view: WebView?, url: String?, allowFallbackFinish: Boolean) -> Unit,
    onVerifyClick: (WebView?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var loadProgress by remember { mutableIntStateOf(0) }
    var isPageLoading by remember { mutableStateOf(true) }
    var hasCommittedFrame by remember { mutableStateOf(false) }
    var loadAttemptKey by remember { mutableIntStateOf(0) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var activeWebView by remember { mutableStateOf<WebView?>(null) }
    var webViewCreateFailed by remember { mutableStateOf(false) }

    val noBrowserMsg = stringResource(R.string.auth_no_browser_error)
    val webViewUnavailableMsg = stringResource(R.string.auth_webview_unavailable)
    val loadingTimeoutHint = stringResource(R.string.auth_loading_hint)
    val rendererStoppedMsg = stringResource(R.string.auth_renderer_stopped)
    val sslErrorMsg = stringResource(R.string.auth_ssl_error, providerName)

    fun launchBrowser() {
        val current = activeWebView?.url?.takeIf { it.startsWith("https://") } ?: loginUrl
        if (!openUrlInExternalBrowser(context, current)) {
            onStatusTextChange(noBrowserMsg)
        }
    }

    fun reloadLogin() {
        errorMessage = null
        onStatusTextChange(initialStatusText)
        hasCommittedFrame = false
        loadProgress = 0
        isPageLoading = true
        loadAttemptKey++
        val wv = activeWebView
        if (wv != null) {
            val current = wv.url
            if (!current.isNullOrBlank() && current.startsWith("https://")) {
                wv.reload()
            } else {
                wv.loadUrl(loginUrl)
            }
        } else {
            webViewCreateFailed = false
            loadAttemptKey++
        }
    }

    LaunchedEffect(loadAttemptKey, isPageLoading, hasCommittedFrame, errorMessage) {
        if (isPageLoading && !hasCommittedFrame && errorMessage == null) {
            delay(LOAD_WATCHDOG_TIMEOUT_MS)
            if (isPageLoading && !hasCommittedFrame && errorMessage == null) {
                onStatusTextChange(loadingTimeoutHint)
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { CookieManager.getInstance().flush() }
            runCatching {
                activeWebView?.stopLoading()
                activeWebView?.onPause()
                activeWebView?.destroy()
            }
            activeWebView = null
            onWebViewReady(null)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        BackHandler {
            val wv = activeWebView
            if (wv != null && wv.canGoBack()) {
                wv.goBack()
            } else {
                onDismiss()
            }
        }

        Surface(
            color = backgroundColor,
            modifier = Modifier
                .fillMaxSize()
                .testTag(dialogTestTag)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(backgroundColor)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(headerColor)
                        .padding(horizontal = 4.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("${testTagPrefix}_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringResource(R.string.auth_cd_close, providerName),
                            tint = Color.White
                        )
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 4.dp)
                    )
                    IconButton(
                        onClick = { launchBrowser() },
                        modifier = Modifier.testTag("${testTagPrefix}_open_browser_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = stringResource(R.string.auth_cd_open_browser),
                            tint = Color.White.copy(alpha = 0.88f)
                        )
                    }
                    IconButton(
                        onClick = { reloadLogin() },
                        modifier = Modifier.testTag("${testTagPrefix}_reload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = stringResource(R.string.auth_cd_reload),
                            tint = Color.White.copy(alpha = 0.88f)
                        )
                    }
                    TextButton(
                        onClick = { onVerifyClick(activeWebView) },
                        modifier = Modifier.testTag("${testTagPrefix}_verify_button")
                    ) {
                        Text(
                            text = stringResource(R.string.auth_verify_action),
                            color = accentColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (isPageLoading && loadProgress in 1..99 && errorMessage == null) {
                    LinearProgressIndicator(
                        progress = { (loadProgress / 100f).coerceIn(0.05f, 1f) },
                        color = accentColor,
                        trackColor = Color.White.copy(alpha = 0.14f),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (!statusText.isNullOrBlank()) {
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.84f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.Black.copy(alpha = 0.32f))
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .background(backgroundColor)
                ) {
                    if (!webViewCreateFailed) {
                        AndroidView(
                            factory = { ctx ->
                                runCatching {
                                    createConfiguredAuthWebView(
                                        ctx = ctx,
                                        providerName = providerName,
                                        loginUrl = loginUrl,
                                        backgroundHex = backgroundHex,
                                        isAllowedHost = isAllowedHost,
                                        rendererStoppedMsg = rendererStoppedMsg,
                                        sslErrorMsg = sslErrorMsg,
                                        onProgress = { progress ->
                                            loadProgress = progress
                                            if (progress >= 80) {
                                                isPageLoading = false
                                            }
                                        },
                                        onPageStarted = {
                                            isPageLoading = true
                                            errorMessage = null
                                        },
                                        onPageCommitVisible = { view, url ->
                                            hasCommittedFrame = true
                                            isPageLoading = false
                                            onUrlEvent(view, url, false)
                                        },
                                        onVisitedHistory = { view, url ->
                                            onUrlEvent(view, url, false)
                                        },
                                        onPageFinished = { view, url ->
                                            hasCommittedFrame = true
                                            isPageLoading = false
                                            onUrlEvent(view, url, true)
                                        },
                                        onBlockedHost = { host ->
                                            onStatusTextChange(
                                                context.getString(R.string.auth_redirect_blocked, host)
                                            )
                                        },
                                        onMainFrameError = { desc ->
                                            isPageLoading = false
                                            errorMessage = context.getString(
                                                R.string.auth_load_error,
                                                providerName,
                                                desc
                                            )
                                        },
                                        onHttpError = { code ->
                                            onStatusTextChange(
                                                context.getString(R.string.auth_http_error, providerName, code)
                                            )
                                        },
                                        onSslFailure = { msg ->
                                            isPageLoading = false
                                            errorMessage = msg
                                        },
                                        onRendererGone = { msg ->
                                            isPageLoading = false
                                            errorMessage = msg
                                            activeWebView = null
                                            onWebViewReady(null)
                                        }
                                    ).also { created ->
                                        activeWebView = created
                                        onWebViewReady(created)
                                    }
                                }.getOrElse {
                                    webViewCreateFailed = true
                                    isPageLoading = false
                                    errorMessage = webViewUnavailableMsg
                                    View(ctx).apply {
                                        layoutParams = ViewGroup.LayoutParams(
                                            ViewGroup.LayoutParams.MATCH_PARENT,
                                            ViewGroup.LayoutParams.MATCH_PARENT
                                        )
                                        setBackgroundColor(android.graphics.Color.parseColor(backgroundHex))
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    if (isPageLoading && !hasCommittedFrame && errorMessage == null) {
                        CircularProgressIndicator(
                            color = accentColor,
                            strokeWidth = 3.dp,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(38.dp)
                        )
                    }

                    errorMessage?.let { msg ->
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(backgroundColor.copy(alpha = 0.97f))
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
                                    onStatusTextChange(initialStatusText)
                                    hasCommittedFrame = false
                                    loadProgress = 0
                                    isPageLoading = true
                                    activeWebView?.loadUrl(loginUrl) ?: run {
                                        webViewCreateFailed = false
                                    }
                                },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = accentColor,
                                    contentColor = accentContentColor
                                ),
                                modifier = Modifier.testTag("${testTagPrefix}_retry_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.auth_retry_action),
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            OutlinedButton(
                                onClick = { launchBrowser() },
                                shape = CircleShape,
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.4f)),
                                modifier = Modifier.testTag("${testTagPrefix}_open_browser_error_button")
                            ) {
                                Text(
                                    text = stringResource(R.string.auth_open_in_browser),
                                    color = Color.White,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createConfiguredAuthWebView(
    ctx: Context,
    providerName: String,
    loginUrl: String,
    backgroundHex: String,
    isAllowedHost: (String?) -> Boolean,
    rendererStoppedMsg: String,
    sslErrorMsg: String,
    onProgress: (Int) -> Unit,
    onPageStarted: () -> Unit,
    onPageCommitVisible: (WebView?, String?) -> Unit,
    onVisitedHistory: (WebView?, String?) -> Unit,
    onPageFinished: (WebView?, String?) -> Unit,
    onBlockedHost: (String) -> Unit,
    onMainFrameError: (String) -> Unit,
    onHttpError: (Int) -> Unit,
    onSslFailure: (String) -> Unit,
    onRendererGone: (String) -> Unit
): WebView {
    val cm = runCatching { CookieManager.getInstance() }.getOrNull()
    runCatching { cm?.setAcceptCookie(true) }
    return WebView(ctx).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        setBackgroundColor(android.graphics.Color.parseColor(backgroundHex))
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        runCatching { cm?.setAcceptThirdPartyCookies(this, true) }
        isFocusable = true
        isFocusableInTouchMode = true
        settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            @Suppress("DEPRECATION")
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            allowFileAccess = false
            allowContentAccess = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            loadsImagesAutomatically = true
            cacheMode = WebSettings.LOAD_DEFAULT
            userAgentString = buildCleanBrowserUserAgent(userAgentString)
        }
        webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                onProgress(newProgress)
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val parent = view ?: return false
                val hitUrl = parent.hitTestResult?.extra
                if (!hitUrl.isNullOrBlank() && hitUrl.startsWith("https://")) {
                    val host = runCatching { Uri.parse(hitUrl).host }.getOrNull()
                    if (isAllowedHost(host)) {
                        parent.loadUrl(hitUrl)
                    } else if (!host.isNullOrBlank()) {
                        onBlockedHost(host)
                    }
                    return false
                }
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val popupHelper = WebView(parent.context).apply {
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(
                            popupView: WebView?,
                            request: WebResourceRequest?
                        ): Boolean {
                            val uri = request?.url
                            val url = uri?.toString()
                            if (uri != null && uri.scheme?.lowercase() == "https" && !url.isNullOrBlank()) {
                                if (isAllowedHost(uri.host)) {
                                    parent.loadUrl(url)
                                } else {
                                    uri.host?.takeIf { it.isNotBlank() }?.let(onBlockedHost)
                                }
                            }
                            runCatching { popupView?.destroy() }
                            return true
                        }

                        override fun onPageStarted(
                            popupView: WebView?,
                            url: String?,
                            favicon: Bitmap?
                        ) {
                            if (!url.isNullOrBlank() && url.startsWith("https://")) {
                                val host = runCatching { Uri.parse(url).host }.getOrNull()
                                if (isAllowedHost(host)) {
                                    parent.loadUrl(url)
                                } else if (!host.isNullOrBlank()) {
                                    onBlockedHost(host)
                                }
                            }
                            runCatching { popupView?.destroy() }
                        }
                    }
                }
                transport.webView = popupHelper
                resultMsg.sendToTarget()
                return true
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
                    // Ignore app deep links (spotify://, discord://, intent://) so login stays in WebView.
                    return true
                }
                val host = uri.host
                if (!isAllowedHost(host)) {
                    host?.takeIf { it.isNotBlank() }?.let(onBlockedHost)
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                onPageStarted()
            }

            override fun onPageCommitVisible(view: WebView?, url: String?) {
                onPageCommitVisible(view, url)
            }

            override fun doUpdateVisitedHistory(view: WebView?, url: String?, isReload: Boolean) {
                onVisitedHistory(view, url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                onPageFinished(view, url)
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame == true) {
                    val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                        ?: "$providerName network error"
                    onMainFrameError(desc)
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                val code = errorResponse?.statusCode ?: 0
                if (request?.isForMainFrame == true && code >= 400) {
                    onHttpError(code)
                }
            }

            override fun onReceivedSslError(
                view: WebView?,
                handler: SslErrorHandler?,
                error: SslError?
            ) {
                handler?.cancel()
                onSslFailure(sslErrorMsg)
            }

            override fun onRenderProcessGone(
                view: WebView?,
                detail: RenderProcessGoneDetail?
            ): Boolean {
                runCatching { view?.destroy() }
                onRendererGone(rendererStoppedMsg)
                return true
            }
        }
        onResume()
        resumeTimers()
        loadUrl(loginUrl)
    }
}

@Composable
fun SpotifySignInWebViewDialog(
    onSessionCaptured: (SpotifyWebSession) -> Unit,
    onDismiss: () -> Unit
) {
    var statusText by remember { mutableStateOf<String?>(null) }
    var capturedOnce by remember { mutableStateOf(false) }
    var isExtracting by remember { mutableStateOf(false) }

    val verifyHint = stringResource(R.string.auth_spotify_verify_hint)
    val finishingHint = stringResource(R.string.auth_spotify_finishing_hint)

    fun finishWithSession(view: WebView?, spDc: String, tokenPair: Pair<String, Long>?) {
        if (capturedOnce) return
        capturedOnce = true
        isExtracting = false
        runCatching { CookieManager.getInstance().flush() }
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
                statusText = verifyHint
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
                statusText = finishingHint
                view.loadUrl("https://open.spotify.com/")
            } else {
                isExtracting = false
            }
        }
    }

    AuthWebViewDialogFrame(
        providerName = "Spotify",
        title = stringResource(R.string.auth_spotify_title),
        loginUrl = SPOTIFY_LOGIN_URL,
        headerColor = Color.Black,
        backgroundColor = SpotifyDarkBg,
        backgroundHex = SPOTIFY_DARK_HEX,
        accentColor = SpotifyGreen,
        accentContentColor = Color.Black,
        dialogTestTag = "spotify_signin_dialog",
        testTagPrefix = "spotify_webview",
        isAllowedHost = ::isAllowedSpotifyAuthHost,
        statusText = statusText,
        onStatusTextChange = { statusText = it },
        onWebViewReady = {},
        onUrlEvent = { view, url, allowFallbackFinish ->
            tryCaptureSession(view, url, forceManual = false, allowFallbackFinish = allowFallbackFinish)
        },
        onVerifyClick = { view ->
            tryCaptureSession(view, view?.url, forceManual = true)
        },
        onDismiss = onDismiss
    )
}

@Composable
fun DiscordSignInWebViewDialog(
    onTokenCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val defaultStatus = stringResource(R.string.auth_discord_default_status)
    val verifyHint = stringResource(R.string.auth_discord_verify_hint)

    var statusText by remember(defaultStatus) { mutableStateOf<String?>(defaultStatus) }
    var capturedOnce by remember { mutableStateOf(false) }
    var isCheckingToken by remember { mutableStateOf(false) }
    var trackedWebView by remember { mutableStateOf<WebView?>(null) }

    fun finishWithToken(view: WebView?, token: String) {
        if (capturedOnce) return
        capturedOnce = true
        isCheckingToken = false
        runCatching { CookieManager.getInstance().flush() }
        runCatching {
            view?.clearFormData()
            view?.clearHistory()
        }
        onTokenCaptured(token)
    }

    fun tryExtractToken(view: WebView?, showHintOnMiss: Boolean = false) {
        if (capturedOnce || isCheckingToken || view == null) return
        isCheckingToken = true
        // Separate try/catch blocks because Discord removes window.localStorage on the top-level window.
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
                statusText = verifyHint
            }
        }
    }

    // Periodically detect SPA login completion without requiring manual Verify.
    LaunchedEffect(capturedOnce, trackedWebView) {
        while (!capturedOnce) {
            delay(1500L)
            val wv = trackedWebView ?: continue
            val currentUrl = wv.url.orEmpty()
            val path = runCatching { Uri.parse(currentUrl).path.orEmpty().lowercase() }.getOrDefault("")
            if (path.startsWith("/channels") || path.startsWith("/app")) {
                tryExtractToken(wv, showHintOnMiss = false)
            }
        }
    }

    AuthWebViewDialogFrame(
        providerName = "Discord",
        title = stringResource(R.string.auth_discord_title),
        loginUrl = DISCORD_LOGIN_URL,
        headerColor = DiscordHeaderBg,
        backgroundColor = DiscordDarkBg,
        backgroundHex = DISCORD_DARK_HEX,
        accentColor = DiscordBlurple,
        accentContentColor = Color.White,
        dialogTestTag = "discord_signin_dialog",
        testTagPrefix = "discord_webview",
        isAllowedHost = ::isAllowedDiscordAuthHost,
        initialStatusText = defaultStatus,
        statusText = statusText,
        onStatusTextChange = { statusText = it },
        onWebViewReady = { trackedWebView = it },
        onUrlEvent = { view, url, _ ->
            if (!capturedOnce) {
                val path = url?.let { runCatching { Uri.parse(it).path?.lowercase() }.getOrNull() }.orEmpty()
                if (path.startsWith("/channels") || path.startsWith("/app")) {
                    tryExtractToken(view, showHintOnMiss = false)
                }
            }
        },
        onVerifyClick = { view ->
            tryExtractToken(view, showHintOnMiss = true)
        },
        onDismiss = onDismiss
    )
}
