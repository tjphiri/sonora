package org.sonorahq.sonora.web

import android.annotation.SuppressLint
import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.sonorahq.sonora.core.MintAnswer
import org.sonorahq.sonora.core.MintAsk
import org.sonorahq.sonora.core.Sonora
import org.sonorahq.sonora.model.Core

/**
 * Keeps a hidden web view on the page where YouTube hands out the tokens some of its streams ask
 * for. The core says when one is wanted, and reads it out of the page's cookies.
 */
class Minter(private val context: Context) {
    private var page: WebView? = null

    /** Serves the core for as long as the app runs. */
    fun follow(sonora: Sonora) {
        Core.scope.launch(Dispatchers.Main) {
            while (true) {
                // A page stays open for a moment, since a skip or two ask again at once.
                val asked = when (page) {
                    null -> sonora.mintAsked().let { true }
                    else -> withTimeoutOrNull(LINGER) { sonora.mintAsked() } != null
                }
                if (!asked) {
                    close()
                    sonora.mintClosed(false, null)
                    continue
                }
                val ask = sonora.mintWanted() ?: continue
                val why = try {
                    mint(sonora, ask)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    // A phone without a working WebView is one that cannot mint.
                    Log.w("Sonora", "potoken: the page did not open", error)
                    error.toString()
                }
                if (why != null) {
                    close()
                    sonora.mintClosed(true, why)
                }
            }
        }
    }

    /** Answers why it did not work, or nothing when the token was filed. */
    private suspend fun mint(sonora: Sonora, ask: MintAsk): String? {
        val open = page
        val patience = if (open == null) FRESH else WARM
        if (open == null) page = open(sonora, ask.url) else open.evaluateJavascript(ask.call, null)
        val until = SystemClock.elapsedRealtime() + patience
        while (SystemClock.elapsedRealtime() < until) {
            delay(POLL)
            when (sonora.mintAnswer(ask.binding, CookieManager.getInstance().getCookie(SITE).orEmpty())) {
                MintAnswer.WAITING -> Unit
                MintAnswer.MINTED -> return null
                MintAnswer.NOT_READY -> page?.evaluateJavascript(ask.again, null)
                MintAnswer.FAILED -> return "the page could not mint"
            }
        }
        return "the page did not answer"
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun open(sonora: Sonora, url: String): WebView {
        check(WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) { "the WebView is too old" }
        return WebView(context).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.blockNetworkImage = true
            webViewClient = WebViewClient()
            WebViewCompat.addDocumentStartJavaScript(this, sonora.mintScript(), setOf(SITE))
            loadUrl(url)
        }
    }

    private fun close() {
        page?.destroy()
        page = null
    }

    private companion object {
        const val SITE = "https://www.youtube.com"
        const val POLL = 250L

        /** How long a fresh page and one that is open already get, as `logic::potoken` has them. */
        const val FRESH = 45_000L
        const val WARM = 10_000L
        const val LINGER = 20_000L
    }
}
