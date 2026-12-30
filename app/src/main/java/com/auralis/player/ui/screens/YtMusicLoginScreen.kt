package com.auralis.player.ui.screens

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.auralis.player.data.online.YtMusicAuthEngine
import com.auralis.player.ui.theme.LocalAuralisTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private const val YTM_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&continue=https%3A%2F%2Fmusic.youtube.com%2F"

private val ALLOWED_AUTH_SUFFIXES = listOf(
    "google.com",
    "youtube.com",
    "googleapis.com",
    "gstatic.com",
    "googleusercontent.com",
    "ggpht.com",
    "google.co.in",
    "google.co.uk"
)

private fun isAllowedAuthHost(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return false
    if (!uri.scheme.equals("https", ignoreCase = true)) return false
    val host = uri.host?.lowercase() ?: return false
    return ALLOWED_AUTH_SUFFIXES.any { host == it || host.endsWith(".$it") }
}

private fun mergeYtCookies(cm: CookieManager): String {
    val ytMap = YtMusicAuthEngine.parseCookies(cm.getCookie("https://www.youtube.com").orEmpty())
    val musicMap = YtMusicAuthEngine.parseCookies(cm.getCookie("https://music.youtube.com").orEmpty())
    val merged = LinkedHashMap<String, String>(ytMap.size + musicMap.size)
    merged.putAll(ytMap)
    merged.putAll(musicMap)
    return merged.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

/**
 * Hardened on-device YouTube Music WebView sign-in.
 * Cookies are stored locally inside app-private DataStore (excluded from cloud backup).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YtMusicLoginScreen(
    onConnected: (cookie: String, name: String, handle: String, photoUrl: String) -> Unit,
    onClose: () -> Unit
) {
    val tokens = LocalAuralisTokens.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var isVerifying by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("Sign in with Google, then tap Finish once YouTube Music loads.") }
    var statusIsError by remember { mutableStateOf(false) }
    var hasSessionCookie by remember { mutableStateOf(false) }
    var latestCookie by remember { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) {
        webViewRef?.goBack()
    }

    DisposableEffect(lifecycleOwner, webViewRef) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> webViewRef?.onPause()
                Lifecycle.Event.ON_RESUME -> webViewRef?.onResume()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.removeAllViews()
                wv.destroy()
            }
            webViewRef = null
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(tokens.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Close sign-in", tint = tokens.textPrimary)
            }
            Column(Modifier.weight(1f).padding(horizontal = 4.dp)) {
                Text(
                    "Connect YouTube Music",
                    style = MaterialTheme.typography.titleMedium,
                    color = tokens.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusIsError) tokens.error else tokens.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = {
                statusIsError = false
                webViewRef?.reload()
            }) {
                Icon(Icons.Rounded.Refresh, "Reload page", tint = tokens.textSecondary)
            }
            Button(
                enabled = hasSessionCookie && !isVerifying,
                onClick = {
                    scope.launch {
                        isVerifying = true
                        statusIsError = false
                        statusText = "Verifying your account…"
                        try {
                            val cm = CookieManager.getInstance()
                            cm.flush()
                            val refreshed = mergeYtCookies(cm).ifBlank { latestCookie }
                            val info = YtMusicAuthEngine.fetchAccountInfo(refreshed)
                            if (info == null) {
                                statusIsError = true
                                statusText = "Could not verify session. Open music.youtube.com and retry Finish."
                                isVerifying = false
                                return@launch
                            }
                            onConnected(refreshed, info.first, info.second, info.third)
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            statusIsError = true
                            statusText = "Verification failed. Check your connection and tap Finish again."
                            isVerifying = false
                        }
                    }
                }
            ) {
                if (isVerifying) {
                    CircularProgressIndicator(
                        Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = LocalContentColor.current
                    )
                } else {
                    Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(4.dp))
                Text("Finish")
            }
        }

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth(),
                gapSize = 0.dp,
                drawStopIndicator = {}
            )
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            javaScriptCanOpenWindowsAutomatically = false
                            setSupportMultipleWindows(false)
                            safeBrowsingEnabled = true
                            userAgentString =
                                "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
                        }
                        val cm = CookieManager.getInstance()
                        cm.setAcceptCookie(true)
                        cm.setAcceptThirdPartyCookies(this, true)

                        webChromeClient = object : WebChromeClient() {
                            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                progress = newProgress
                            }
                        }

                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                                val target = request?.url?.toString()
                                return !isAllowedAuthHost(target)
                            }

                            override fun onPageFinished(view: WebView?, url: String?) {
                                canGoBack = view?.canGoBack() == true
                                val merged = mergeYtCookies(cm)
                                val parsed = YtMusicAuthEngine.parseCookies(merged)
                                val hasAuth = parsed.containsKey("SAPISID") || parsed.containsKey("__Secure-3PAPISID")
                                val onMusic = url?.contains("music.youtube.com", ignoreCase = true) == true
                                if (hasAuth && onMusic) {
                                    cm.flush()
                                    latestCookie = merged
                                    hasSessionCookie = true
                                    statusIsError = false
                                    statusText = "Signed in! Tap Finish to sync your Home."
                                }
                            }

                            override fun onReceivedError(
                                view: WebView?,
                                request: WebResourceRequest?,
                                error: WebResourceError?
                            ) {
                                if (request?.isForMainFrame == true) {
                                    statusIsError = true
                                    statusText = "Connection error — tap Refresh to try again."
                                }
                            }

                            override fun onRenderProcessGone(
                                view: WebView?,
                                detail: RenderProcessGoneDetail?
                            ): Boolean {
                                statusIsError = true
                                statusText = "Web renderer stopped. Close and reopen sign-in."
                                webViewRef = null
                                return true
                            }
                        }
                        webViewRef = this
                        loadUrl(YTM_LOGIN_URL)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
