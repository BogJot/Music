package dev.bogjot.music.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Bitmap
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import dev.bogjot.music.R
import dev.bogjot.music.sources.ytm.YtmSession
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import org.json.JSONTokener

private const val LOGIN_URL = "https://accounts.google.com/ServiceLogin?continue=https%3A%2F%2Fmusic.youtube.com"
private const val MUSIC_URL = "https://music.youtube.com"

/** Данные страницы YouTube Music, нужные для запросов от вашего имени. */
private const val CONFIG_JS = """(function(){
  var c = (window.yt && window.yt.config_) || {};
  return JSON.stringify({
    v: c.VISITOR_DATA || null,
    d: c.DATASYNC_ID || null,
    u: String(c.SESSION_INDEX || 0),
    cv: c.INNERTUBE_CLIENT_VERSION || null
  });
})()"""

/**
 * Вход в Google в окне внутри приложения. Как только открылась music.youtube.com уже
 * с входом, забираем cookie сайта и закрываем окно.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(onSignedIn: (YtmSession) -> Unit, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    var webView by remember { mutableStateOf<WebView?>(null) }
    var loading by remember { mutableStateOf(true) }
    var finishing by remember { mutableStateOf(false) }
    var probe by remember { mutableStateOf<Job?>(null) }

    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else onClose()
    }

    suspend fun readConfig(view: WebView): JSONObject? {
        val result = CompletableDeferred<String?>()
        view.evaluateJavascript(CONFIG_JS) { result.complete(it) }
        val raw = withTimeoutOrNull(2_000) { result.await() } ?: return null
        // evaluateJavascript отдаёт строку в кавычках JSON — разворачиваем её.
        val text = runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull() ?: return null
        return runCatching { JSONObject(text) }.getOrNull()
    }

    fun JSONObject.str(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    fun tryFinish(view: WebView) {
        if (probe?.isActive == true || finishing) return
        probe = scope.launch {
            var last: YtmSession? = null
            repeat(20) {
                val cookie = CookieManager.getInstance().getCookie(MUSIC_URL).orEmpty()
                val config = readConfig(view)
                val session = YtmSession(
                    cookie = cookie,
                    visitorData = config?.str("v"),
                    dataSyncId = config?.str("d")?.substringBefore("||")?.takeIf { it.isNotBlank() },
                    authUser = config?.str("u")?.filter(Char::isDigit)?.ifBlank { "0" } ?: "0",
                    clientVersion = config?.str("cv"),
                )
                if (session.sapisid != null && session.visitorData != null) {
                    finishing = true
                    CookieManager.getInstance().flush()
                    onSignedIn(session)
                    return@launch
                }
                if (session.sapisid != null) last = session
                delay(500)
            }
            // Вход есть, но страница не отдала служебные данные — пробуем и так.
            last?.let {
                finishing = true
                CookieManager.getInstance().flush()
                onSignedIn(it)
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) { AppIcon(R.drawable.ic_close, "Закрыть") }
            Column(Modifier.weight(1f)) {
                Text("Вход через Google", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Нужен, чтобы прочитать вашу «Понравившуюся музыку»",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
            }
        }
        Box(Modifier.fillMaxSize()) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        CookieManager.getInstance().setAcceptCookie(true)
                        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                val scheme = request.url.scheme
                                if (scheme == "http" || scheme == "https") return false
                                // Ссылки на другие приложения (intent://…) открываем снаружи, если получится.
                                runCatching {
                                    val intent = Intent.parseUri(request.url.toString(), Intent.URI_INTENT_SCHEME).apply {
                                        addCategory(Intent.CATEGORY_BROWSABLE)
                                        component = null
                                        selector = null
                                    }
                                    view.context.startActivity(intent)
                                }
                                return true
                            }

                            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                                loading = true
                            }

                            override fun onPageFinished(view: WebView, url: String?) {
                                loading = false
                                val host = url?.let { android.net.Uri.parse(it).host }
                                if (host == "music.youtube.com") tryFinish(view)
                            }
                        }
                        webView = this
                        loadUrl(LOGIN_URL)
                    }
                },
                onRelease = { it.destroy() },
            )
            if (loading || finishing) {
                CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
            }
        }
    }
}
