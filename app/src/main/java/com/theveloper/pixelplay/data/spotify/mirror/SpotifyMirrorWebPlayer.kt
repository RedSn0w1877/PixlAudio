package com.theveloper.pixelplay.data.spotify.mirror

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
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
 * One hidden WebView hosting Spotify's Web Playback SDK for [SpotifyMirror]: started once, retired
 * once, never reused. Main thread only.
 *
 * - The page is served from the app's assets through [WebViewAssetLoader]
 *   (`https://appassets.androidplatform.net/...`): a secure origin, which EME/Widevine requires.
 * - Silent twice over: `silence.js` is injected at document start into every frame (the SDK plays
 *   inside its own cross-origin iframe) before any page script runs, and the whole WebView is muted
 *   natively where WebView supports it. Without document-start scripts the mirror refuses to start
 *   ([isSupported]).
 * - Messages come back through a web message listener (not `addJavascriptInterface`), from
 *   which [onMessage] gets the JSON and whether it came from the main frame.
 * - Never attached to a window. That is what keeps it playing: Chromium pauses always-muted audio in
 *   a hidden page (WebMediaPlayerImpl::ShouldPausePlaybackWhenHidden), and a WebView counts as
 *   visible, screen off or not, only as long as it was never attached and never paused
 *   (BrowserViewRenderer::IsClientVisible). So: no addView, no onPause.
 * - Timers are process-wide in WebView (pauseTimers/resumeTimers). Nothing in the app pauses them;
 *   [start] resumes them in case something ever does, and nothing here pauses them, since the
 *   YouTube WebViews need them too.
 */
class SpotifyMirrorWebPlayer(
    private val context: Context,
    private val onMessage: (json: JSONObject, isMainFrame: Boolean) -> Unit
) {
    private var webView: WebView? = null
    private var rendererGone = false

    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    fun start(silenceScript: String) {
        check(webView == null) { "already started" }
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
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)) WebViewCompat.setAudioMuted(view, true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(view, true)
        WebViewCompat.addDocumentStartJavaScript(view, silenceScript, setOf("*"))
        WebViewCompat.addWebMessageListener(view, BRIDGE_NAME, setOf("*")) { _, message, _, isMainFrame, _ ->
            if (webView !== view) return@addWebMessageListener // Retired: whatever it says is about the past.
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
                rendererGone = true
                if (webView === view) onMessage(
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
        // Keep the renderer as important as the app while MusicService plays, so Android does not freeze
        // its WebSocket or kill it under background pressure.
        runCatching { view.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false) }
        // A few pixels so Chromium lays it out; it is never attached or shown.
        view.layout(0, 0, 1, 1)
        webView = view
        view.onResume()
        view.resumeTimers()
        view.loadUrl(PAGE_URL)
    }

    fun eval(script: String) {
        webView?.evaluateJavascript(script, null)
    }

    /**
     * Stops the player and says goodbye to Spotify, then destroys the WebView: scripts run
     * asynchronously, so destroying at once would leave Spotify with a player that seems to go on.
     */
    fun retire() {
        val view = webView ?: return
        webView = null
        if (rendererGone) {
            runCatching { view.destroy() }
            return
        }
        runCatching { view.evaluateJavascript("window.px && window.px.disconnect()", null) }
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { view.stopLoading() }
            runCatching { view.destroy() }
        }, GOODBYE_MS)
    }

    companion object {
        private const val TAG = "SpotifyMirror"
        private const val GOODBYE_MS = 600L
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
