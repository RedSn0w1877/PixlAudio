package com.theveloper.pixelplay.data.social.web

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import timber.log.Timber

/** Tokens observed from Spotify's own web player while authenticated with the user's `sp_dc`. */
data class WebPlayerAuthTokens(
    val accessToken: String,
    val expiresAtMs: Long,
    val clientId: String?,
    val clientToken: String?,
    val isAnonymous: Boolean,
)

sealed interface WebViewTokenResult {
    data class Ok(val tokens: WebPlayerAuthTokens) : WebViewTokenResult
    data object Expired : WebViewTokenResult
    data class Failed(val detail: String) : WebViewTokenResult
}

/**
 * Fallback token acquisition for [SpotifyBuddyListClient] when direct TOTP requests are refused
 * (e.g. Spotify rotated or re-obfuscated the web-player secret).
 *
 * Loads `https://open.spotify.com/` briefly in a hidden, non-audible WebView using the user's own
 * `sp_dc` session cookie, observes Spotify's own web-player `/api/token` (and `clienttoken`)
 * response, and destroys the WebView immediately. Never plays media and denies all permissions.
 */
@Singleton
class WebPlayerTokenBridge @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    @SuppressLint("SetJavaScriptEnabled", "RequiresFeature")
    suspend fun fetchTokens(spDc: String): WebViewTokenResult = withContext(Dispatchers.Main) {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) ||
            !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
        ) {
            return@withContext WebViewTokenResult.Failed("WebView hooks unsupported")
        }

        val tokenSignal = CompletableDeferred<WebPlayerAuthTokens>()
        val clientTokenSignal = CompletableDeferred<String>()
        var capturedClientToken: String? = null
        var view: WebView? = null

        try {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            cm.setCookie(OPEN_SPOTIFY_URL, "sp_dc=$spDc; Domain=.spotify.com; Path=/; Secure")
            cm.setCookie(SPOTIFY_ROOT_URL, "sp_dc=$spDc; Domain=.spotify.com; Path=/; Secure")
            cm.flush()

            val webView = WebView(context.applicationContext)
            view = webView
            webView.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = true
                cacheMode = WebSettings.LOAD_DEFAULT
                // Desktop Chrome UA so open.spotify.com serves the real web player rather than
                // the mobile "Open in Spotify app" landing page.
                userAgentString = DESKTOP_USER_AGENT
            }
            cm.setAcceptThirdPartyCookies(webView, true)

            WebViewCompat.addDocumentStartJavaScript(webView, HOOK_SCRIPT, setOf(OPEN_SPOTIFY_ORIGIN))
            WebViewCompat.addWebMessageListener(webView, BRIDGE_NAME, setOf(OPEN_SPOTIFY_ORIGIN)) { _, message, _, isMainFrame, _ ->
                if (!isMainFrame) return@addWebMessageListener
                val json = runCatching { JSONObject(message.data ?: return@addWebMessageListener) }.getOrNull()
                    ?: return@addWebMessageListener
                when (json.optString("type")) {
                    "token" -> {
                        val access = json.optString("accessToken").takeIf { it.isNotBlank() } ?: return@addWebMessageListener
                        val expires = json.optLong("expiresAtMs", 0L).takeIf { it > 0L }
                            ?: (System.currentTimeMillis() + 30 * 60_000L)
                        val clientId = json.optString("clientId").takeIf { it.isNotBlank() }
                        val anon = json.optBoolean("isAnonymous", false)
                        tokenSignal.complete(
                            WebPlayerAuthTokens(
                                accessToken = access,
                                expiresAtMs = expires,
                                clientId = clientId,
                                clientToken = capturedClientToken,
                                isAnonymous = anon,
                            )
                        )
                    }
                    "clientToken" -> {
                        val ct = json.optString("token").takeIf { it.isNotBlank() } ?: return@addWebMessageListener
                        capturedClientToken = ct
                        clientTokenSignal.complete(ct)
                    }
                }
            }

            webView.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    val host = request.url?.host?.lowercase().orEmpty()
                    // Keep navigation inside Spotify origins; block external/intent redirects.
                    return !(host == "spotify.com" || host.endsWith(".spotify.com"))
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    tokenSignal.completeExceptionally(IllegalStateException("WebView renderer gone"))
                    return true
                }
            }
            webView.webChromeClient = object : WebChromeClient() {
                override fun onPermissionRequest(request: PermissionRequest) {
                    request.deny()
                }
            }

            webView.layout(0, 0, 1280, 720)
            webView.onResume()
            webView.resumeTimers()
            webView.loadUrl(OPEN_SPOTIFY_URL)

            val tokens = withTimeoutOrNull(TOKEN_TIMEOUT_MS) { tokenSignal.await() }
                ?: return@withContext WebViewTokenResult.Failed("web player token timed out")
            if (tokens.isAnonymous) return@withContext WebViewTokenResult.Expired

            // Give Spotify's client-token request a brief moment to land if it hasn't already.
            val finalClientToken = capturedClientToken
                ?: withTimeoutOrNull(CLIENT_TOKEN_GRACE_MS) { clientTokenSignal.await() }
                ?: run {
                    delay(100)
                    capturedClientToken
                }

            WebViewTokenResult.Ok(tokens.copy(clientToken = finalClientToken))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "WebView token bridge failed")
            WebViewTokenResult.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            view?.let { v ->
                runCatching { v.stopLoading() }
                runCatching { v.loadUrl("about:blank") }
                runCatching { v.destroy() }
            }
        }
    }

    private companion object {
        const val TAG = "FriendFeedWebToken"
        const val BRIDGE_NAME = "PixlToken"
        const val OPEN_SPOTIFY_ORIGIN = "https://open.spotify.com"
        const val OPEN_SPOTIFY_URL = "https://open.spotify.com/"
        const val SPOTIFY_ROOT_URL = "https://spotify.com/"
        const val DESKTOP_USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/142.0.0.0 Safari/537.36"
        const val TOKEN_TIMEOUT_MS = 18_000L
        const val CLIENT_TOKEN_GRACE_MS = 2_000L

        /**
         * Injected at document start on open.spotify.com: observes Spotify's own `/api/token`,
         * `clienttoken`, and SSR `<script id="session">` payloads without modifying requests.
         */
        val HOOK_SCRIPT = """
            (function () {
              'use strict';
              if (window.__pxTokenHook) return;
              window.__pxTokenHook = true;
              function emit(obj) {
                try { window.$BRIDGE_NAME.postMessage(JSON.stringify(obj)); } catch (e) {}
              }
              function inspectTokenJson(text) {
                try {
                  var d = JSON.parse(text);
                  if (d && typeof d.accessToken === 'string' && d.accessToken.length > 0) {
                    emit({
                      type: 'token',
                      accessToken: d.accessToken,
                      expiresAtMs: Number(d.accessTokenExpirationTimestampMs || 0),
                      clientId: d.clientId || '',
                      isAnonymous: !!d.isAnonymous
                    });
                  }
                } catch (e) {}
              }
              function inspectClientTokenJson(text) {
                try {
                  var d = JSON.parse(text);
                  var tok = d && d.granted_token && d.granted_token.token;
                  if (typeof tok === 'string' && tok.length > 0) {
                    emit({ type: 'clientToken', token: tok });
                  }
                } catch (e) {}
              }
              function handleUrl(url, text) {
                if (!url || !text) return;
                if (url.indexOf('/api/token') >= 0 || url.indexOf('/get_access_token') >= 0) {
                  inspectTokenJson(text);
                } else if (url.indexOf('clienttoken.spotify.com') >= 0) {
                  inspectClientTokenJson(text);
                }
              }
              if (window.fetch) {
                var origFetch = window.fetch;
                window.fetch = function (input, init) {
                  var url = (typeof input === 'string') ? input : (input && (input.url || input.href) ? (input.url || input.href) : String(input || ''));
                  return origFetch.apply(this, arguments).then(function (resp) {
                    var rUrl = (resp && resp.url) || url;
                    if (rUrl && (rUrl.indexOf('/api/token') >= 0 || rUrl.indexOf('/get_access_token') >= 0 || rUrl.indexOf('clienttoken.spotify.com') >= 0)) {
                      try { resp.clone().text().then(function (t) { handleUrl(rUrl, t); }).catch(function () {}); } catch (e) {}
                    }
                    return resp;
                  });
                };
              }
              if (window.XMLHttpRequest) {
                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function (method, url) {
                  this.__pxUrl = typeof url === 'string' ? url : String(url || '');
                  return origOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function () {
                  var xhr = this;
                  xhr.addEventListener('load', function () {
                    try {
                      if (typeof xhr.responseText === 'string') handleUrl(xhr.__pxUrl, xhr.responseText);
                    } catch (e) {}
                  });
                  return origSend.apply(this, arguments);
                };
              }
              function checkSessionScript() {
                try {
                  var el = document.getElementById('session');
                  if (el && el.textContent) inspectTokenJson(el.textContent);
                } catch (e) {}
              }
              document.addEventListener('DOMContentLoaded', checkSessionScript);
              window.addEventListener('load', checkSessionScript);
            })();
        """.trimIndent()
    }
}
