package com.theveloper.pixelplay.data.spotify.mirror

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import timber.log.Timber

/**
 * The hidden WebView that hosts Spotify's Web Playback SDK for [SpotifyMirror]. Main thread only.
 *
 * - The page is served from the app's assets through [WebViewAssetLoader]
 *   (`https://appassets.androidplatform.net/...`): a secure origin, which EME/Widevine requires.
 * - `silence.js` is injected at document start into every frame (the SDK plays inside its own
 *   cross-origin iframe), before any page script runs. Without that feature the mirror refuses
 *   to start: [isSupported].
 * - Messages come back through a web message listener (not `addJavascriptInterface`), from
 *   which [onMessage] gets the JSON and whether it came from the main frame.
 * - The view is never attached to a window and never shown.
 */
class SpotifyMirrorWebPlayer(
    private val context: Context,
    private val onMessage: (json: JSONObject, isMainFrame: Boolean) -> Unit
) {
    private var webView: WebView? = null

    val isAlive: Boolean get() = webView != null

    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    fun start(silenceScript: String) {
        if (webView != null) return
        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(context))
            .build()
        val view = WebView(context.applicationContext)
        view.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT
            // Chrome for Android, which Spotify's web player supports, rather than WebView's "; wv" variant.
            userAgentString = userAgentString.replace("; wv", "").replace(Regex(" Version/\\d+(\\.\\d+)*"), "")
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        WebViewCompat.addDocumentStartJavaScript(view, silenceScript, setOf("*"))
        WebViewCompat.addWebMessageListener(view, BRIDGE_NAME, setOf("*")) { _, message, _, isMainFrame, _ ->
            val data = message.data ?: return@addWebMessageListener
            val json = runCatching { JSONObject(data) }.getOrNull() ?: return@addWebMessageListener
            onMessage(json, isMainFrame)
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                assetLoader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = true

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Timber.tag(TAG).w("mirror WebView render process gone (didCrash=%s)", detail.didCrash())
                onMessage(
                    JSONObject().put("type", "error").put("kind", "renderer_gone")
                        .put("message", if (detail.didCrash()) "renderer crashed" else "renderer killed"),
                    true
                )
                return true
            }
        }
        view.webChromeClient = object : WebChromeClient() {
            override fun onPermissionRequest(request: PermissionRequest) {
                // Widevine for Spotify's player and nothing else (no camera, no microphone, no other origin).
                val wanted = request.resources.filter { it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID }
                if (wanted.isNotEmpty() && isSpotifyOrSelf(request.origin)) {
                    request.grant(wanted.toTypedArray())
                } else {
                    request.deny()
                }
            }

            override fun onConsoleMessage(message: android.webkit.ConsoleMessage): Boolean {
                Timber.tag(TAG).d("console: %s", message.message())
                return true
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // Keep the renderer at foreground priority while MusicService plays, so Android does not
            // aggressively freeze its WebSocket or kill the renderer under background pressure.
            runCatching { view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false) }
        }
        // A few pixels so Chromium lays it out; it is never attached or shown.
        view.layout(0, 0, 1, 1)
        view.onResume()
        view.resumeTimers()
        view.loadUrl(PAGE_URL)
        webView = view
    }

    fun eval(script: String) {
        webView?.evaluateJavascript(script, null)
    }

    fun destroy() {
        val view = webView ?: return
        webView = null
        runCatching { view.evaluateJavascript("window.px && window.px.disconnect()", null) }
        runCatching { view.stopLoading() }
        runCatching { view.loadUrl("about:blank") }
        runCatching { view.destroy() }
    }

    companion object {
        private const val TAG = "SpotifyMirror"
        const val BRIDGE_NAME = "PixlMirror"
        /** The name the SDK device registers with (assets/spotify_mirror/index.html). */
        const val DEVICE_NAME = "PixlAudio"
        const val PAGE_URL = "https://appassets.androidplatform.net/assets/spotify_mirror/index.html"
        const val SILENCE_ASSET = "spotify_mirror/silence.js"

        /** Both features are needed to guarantee silence and to talk to the page safely. */
        fun isSupported(): Boolean =
            WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) &&
                WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

        internal fun isSpotifyOrSelf(origin: Uri?): Boolean {
            val host = origin?.host?.lowercase() ?: return false
            if (origin.scheme != "https") return false
            return host == "appassets.androidplatform.net" ||
                host == "scdn.co" || host.endsWith(".scdn.co") ||
                host == "spotify.com" || host.endsWith(".spotify.com")
        }
    }
}
