package org.sonorahq.sonora.web

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import java.net.URI
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import org.sonorahq.sonora.core.WebSignIn

private const val POLL = 500L

/** Whether [header], a `Cookie` header, carries one of the names that prove a sign-in. */
internal fun proves(header: String, proof: List<String>): Boolean =
    header.split(';').any { pair ->
        val name = pair.substringBefore('=').trim()
        name in proof && pair.substringAfter('=', "").isNotBlank()
    }

/** Whether [url] is a page of [domain] itself or of a site below it. */
internal fun belongs(url: String?, domain: String): Boolean {
    val host = runCatching { URI(url.orEmpty()).host }.getOrNull() ?: return false
    return host == domain || host.endsWith(".$domain")
}

/**
 * The service's own sign-in page. Once its cookies prove a session, their header goes to
 * [through]. The page starts without cookies and leaves none behind, so nothing renews the session
 * behind the core's back.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebSignInPage(web: WebSignIn, through: (String) -> Unit, modifier: Modifier = Modifier) {
    val done by rememberUpdatedState(through)
    var clean by remember { mutableStateOf(false) }
    LaunchedEffect(web) {
        forget()
        clean = true
        while (true) {
            delay(POLL)
            val header = CookieManager.getInstance().getCookie("https://${web.landing}/").orEmpty()
            if (proves(header, web.proof)) {
                forget()
                return@LaunchedEffect done(header)
            }
        }
    }
    if (!clean) {
        Box(modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() }
        return
    }
    AndroidView(
        modifier = modifier.fillMaxSize(),
        factory = { context ->
            WebView(context).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                web.agent?.let { settings.userAgentString = it }
                CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        val style = web.style ?: return
                        if (!belongs(url, web.domain)) return
                        view.evaluateJavascript(
                            "(() => { const s = document.createElement('style'); s.textContent = ${JSONObject.quote(style)}; document.head.append(s); })()",
                            null,
                        )
                    }
                }
                loadUrl(web.url)
            }
        },
        onRelease = WebView::destroy,
    )
}

private suspend fun forget() {
    WebStorage.getInstance().deleteAllData()
    suspendCancellableCoroutine { waiting ->
        CookieManager.getInstance().removeAllCookies { waiting.resume(Unit) }
    }
}
