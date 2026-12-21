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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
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
import com.example.data.local.AuthCookieStore

private const val GOOGLE_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"

private fun isAllowedAuthHost(host: String?): Boolean {
    if (host.isNullOrBlank()) return false
    val lower = host.lowercase()
    return lower == "accounts.google.com" ||
        lower == "accounts.youtube.com" ||
        lower == "music.youtube.com" ||
        lower == "www.youtube.com" ||
        lower == "youtube.com" ||
        lower == "myaccount.google.com" ||
        lower == "consent.google.com" ||
        lower == "consent.youtube.com" ||
        lower == "gds.google.com" ||
        lower == "ogs.google.com" ||
        lower.endsWith(".google.com") ||
        lower.endsWith(".gstatic.com")
}

private fun captureMergedYouTubeCookies(): String? {
    val cm = CookieManager.getInstance()
    cm.flush()
    val combined = listOfNotNull(
        cm.getCookie("https://music.youtube.com"),
        cm.getCookie("https://www.youtube.com"),
        cm.getCookie("https://m.youtube.com"),
        cm.getCookie("https://youtube.com")
    ).joinToString("; ")
    return AuthCookieStore.normalizeCookies(combined).takeIf { it.isNotBlank() }
}

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun GoogleSignInWebViewDialog(
    onSessionCaptured: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var isPageLoading by remember { mutableStateOf(true) }
    var statusText by remember { mutableStateOf("Sign in with Google to personalize Online Music") }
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
                    title = { Text("Sign in with Google") },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Filled.Close, contentDescription = "Close sign in")
                        }
                    },
                    actions = {
                        TextButton(
                            onClick = {
                                val cookies = captureMergedYouTubeCookies()
                                if (AuthCookieStore.hasValidYouTubeSessionCookies(cookies)) {
                                    capturedOnce = true
                                    onSessionCaptured(cookies!!)
                                } else {
                                    statusText = "Complete Google sign-in first until Online Music loads."
                                }
                            }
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
                .testTag("google_signin_dialog")
        ) { innerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                AndroidView(
                    factory = { ctx ->
                        CookieManager.getInstance().apply {
                            setAcceptCookie(true)
                        }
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
                                    if (uri.scheme != "https" || !isAllowedAuthHost(uri.host)) {
                                        return true // Block non-HTTPS or off-domain redirects
                                    }
                                    return false
                                }

                                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
                                    isPageLoading = true
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    isPageLoading = false
                                    if (capturedOnce) return
                                    val parsed = url?.let { runCatching { Uri.parse(it) }.getOrNull() }
                                    val host = parsed?.host?.lowercase().orEmpty()
                                    val cookies = captureMergedYouTubeCookies()
                                    if ((host.contains("music.youtube.com") || host.contains("youtube.com")) &&
                                        AuthCookieStore.hasValidYouTubeSessionCookies(cookies)
                                    ) {
                                        capturedOnce = true
                                        CookieManager.getInstance().flush()
                                        clearFormData()
                                        clearHistory()
                                        onSessionCaptured(cookies!!)
                                    }
                                }

                                override fun onRenderProcessGone(
                                    view: WebView?,
                                    detail: RenderProcessGoneDetail?
                                ): Boolean {
                                    isPageLoading = false
                                    statusText = "Browser renderer stopped. Close and reopen Sign in to retry."
                                    runCatching { view?.destroy() }
                                    return true
                                }
                            }
                            loadUrl(GOOGLE_LOGIN_URL)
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
