package io.github.aedev.flow.ui.screens.settings.account

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.aedev.flow.R
import io.github.aedev.flow.data.account.GoogleAccountStore
import kotlinx.coroutines.launch
import org.json.JSONObject

private const val YOUTUBE_LOGIN_URL =
    "https://accounts.google.com/ServiceLogin?service=youtube&uilel=3&passive=true&continue=https%3A%2F%2Fwww.youtube.com%2F&hl=en"

private const val EXTRACT_YTCFG_JS = """
(function() {
  try {
    var cfg = window.ytcfg;
    if (cfg && typeof cfg.get === 'function') {
      return JSON.stringify({
        dataSyncId: cfg.get('DATASYNC_ID') || null,
        visitorData: cfg.get('VISITOR_DATA') || null,
        authUser: String(cfg.get('SESSION_INDEX') !== undefined ? cfg.get('SESSION_INDEX') : '0')
      });
    }
  } catch (e) {}
  return JSON.stringify({dataSyncId: null, visitorData: null, authUser: '0'});
})();
"""

@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun GoogleLoginWebViewDialog(
    onCaptured: (cookie: String, dataSyncId: String?, visitorData: String?, authUser: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val missingCookiesMsg = stringResource(R.string.google_account_login_missing_cookies)

    var progress by remember { mutableIntStateOf(0) }
    var captured by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun tryCapture(
        view: WebView?,
        showMissingError: Boolean,
    ) {
        if (captured) return
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()
        val cookie = mergedYouTubeCookies(cookieManager)
        if (!GoogleAccountStore.hasAuthCookies(cookie)) {
            if (showMissingError) {
                scope.launch { snackbarHostState.showSnackbar(missingCookiesMsg) }
            }
            return
        }
        val finishCapture: (String?, String?, String) -> Unit = { syncId, visitor, authUser ->
            if (!captured) {
                captured = true
                onCaptured(cookie, syncId, visitor, authUser)
            }
        }
        if (view != null) {
            view.evaluateJavascript(EXTRACT_YTCFG_JS) { raw ->
                val parsed = parseYtCfg(raw)
                finishCapture(parsed.first, parsed.second, parsed.third)
            }
        } else {
            finishCapture(null, null, "0")
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.google_account_login_title)) },
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = stringResource(android.R.string.cancel))
                        }
                    },
                    actions = {
                        TextButton(onClick = { tryCapture(webViewRef, showMissingError = true) }) {
                            Text(stringResource(R.string.google_account_done))
                        }
                    },
                )
            },
            snackbarHost = { SnackbarHost(snackbarHostState) },
        ) { padding ->
            Column(modifier = Modifier.fillMaxSize().padding(padding)) {
                Text(
                    text = stringResource(R.string.google_account_login_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                )
                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams =
                                    ViewGroup.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                    )
                                val cm = CookieManager.getInstance()
                                cm.setAcceptCookie(true)
                                cm.setAcceptThirdPartyCookies(this, true)
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    // Strip the WebView marker so Google's sign-in page doesn't reject it.
                                    userAgentString =
                                        userAgentString
                                            ?.replace("; wv", "")
                                            ?.replace(Regex("Version/\\d+\\.\\d+\\s*"), "")
                                            ?.trim()
                                }
                                webChromeClient =
                                    object : WebChromeClient() {
                                        override fun onProgressChanged(
                                            view: WebView?,
                                            newProgress: Int,
                                        ) {
                                            progress = newProgress
                                        }
                                    }
                                webViewClient =
                                    object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(
                                            view: WebView?,
                                            request: WebResourceRequest?,
                                        ): Boolean = false

                                        override fun onPageStarted(
                                            view: WebView?,
                                            url: String?,
                                            favicon: Bitmap?,
                                        ) {
                                            super.onPageStarted(view, url, favicon)
                                            if (isYouTubeLandingUrl(url)) {
                                                tryCapture(view, showMissingError = false)
                                            }
                                        }

                                        override fun onPageFinished(
                                            view: WebView?,
                                            url: String?,
                                        ) {
                                            super.onPageFinished(view, url)
                                            if (isYouTubeLandingUrl(url)) {
                                                view?.postDelayed({ tryCapture(view, showMissingError = false) }, 700L)
                                            }
                                        }
                                    }
                                webViewRef = this
                                loadUrl(YOUTUBE_LOGIN_URL)
                            }
                        },
                    )
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.apply {
                stopLoading()
                destroy()
            }
            webViewRef = null
        }
    }
}

private fun mergedYouTubeCookies(cookieManager: CookieManager): String {
    val map = linkedMapOf<String, String>()
    listOf("https://www.youtube.com", "https://m.youtube.com").forEach { url ->
        cookieManager
            .getCookie(url)
            .orEmpty()
            .split(";")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .forEach { part ->
                val idx = part.indexOf('=')
                if (idx > 0) {
                    val key = part.substring(0, idx).trim()
                    val value = part.substring(idx + 1).trim()
                    if (key.isNotEmpty() && value.isNotEmpty()) map[key] = value
                }
            }
    }
    return map.entries.joinToString("; ") { "${it.key}=${it.value}" }
}

private fun isYouTubeLandingUrl(url: String?): Boolean {
    if (url.isNullOrBlank()) return false
    val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
    val host = uri.host?.lowercase().orEmpty()
    return host == "www.youtube.com" || host == "m.youtube.com" || host == "youtube.com"
}

private fun parseYtCfg(raw: String?): Triple<String?, String?, String> {
    if (raw.isNullOrBlank() || raw == "null") return Triple(null, null, "0")
    return runCatching {
        // evaluateJavascript returns a JSON-quoted string
        val inner =
            if (raw.startsWith("\"") && raw.endsWith("\"")) {
                JSONObject("{\"v\":$raw}").getString("v")
            } else {
                raw
            }
        val json = JSONObject(inner)
        val syncId = json.optString("dataSyncId").takeIf { it.isNotBlank() && it != "null" }
        val visitor = json.optString("visitorData").takeIf { it.isNotBlank() && it != "null" }
        val authUser = json.optString("authUser").takeIf { it.isNotBlank() && it != "null" } ?: "0"
        Triple(syncId, visitor, authUser)
    }.getOrDefault(Triple(null, null, "0"))
}
