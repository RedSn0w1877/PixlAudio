package com.theveloper.pixelplay.presentation.social

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.theveloper.pixelplay.data.social.FriendsRepository
import com.theveloper.pixelplay.data.social.web.SpotifyWebSession
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.atomic.AtomicBoolean

@EntryPoint
@InstallIn(SingletonComponent::class)
private interface SpotifyWebLoginEntryPoint {
    fun webSession(): SpotifyWebSession
    fun friends(): FriendsRepository
}

/**
 * "See your friends' Spotify activity": Spotify's own sign-in page in a WebView. Once the web
 * player is signed in, its session cookie is kept (encrypted) and the screen closes itself.
 */
@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyWebLoginScreen(onDone: () -> Unit, onBackClick: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val entry = remember { EntryPointAccessors.fromApplication(context, SpotifyWebLoginEntryPoint::class.java) }
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    val finished = remember { AtomicBoolean(false) }
    // When re-signing in after an expired cookie, remember the old value so we never immediately
    // re-capture the expired cookie before the user finishes signing in.
    val staleSpDc = remember { if (entry.webSession().expired.value) entry.webSession().spDc() else null }

    fun readSpDcCookies(): String? {
        val cm = CookieManager.getInstance()
        val open = cm.getCookie(OPEN_SPOTIFY)
        if (open?.contains("sp_dc=") == true) return open
        val accounts = cm.getCookie(ACCOUNTS_SPOTIFY)
        if (accounts?.contains("sp_dc=") == true) return accounts
        return open ?: accounts
    }

    fun extractSpDcValue(cookieHeader: String?): String? =
        cookieHeader?.split(';')
            ?.map { it.trim() }
            ?.firstOrNull { it.startsWith("sp_dc=") }
            ?.removePrefix("sp_dc=")
            ?.takeIf { it.isNotBlank() }

    fun tryCapture() {
        if (finished.get()) return
        val cookies = readSpDcCookies() ?: return
        val value = extractSpDcValue(cookies) ?: return
        if (staleSpDc != null && value == staleSpDc) return
        if (entry.webSession().captureFromCookies(cookies) && finished.compareAndSet(false, true)) {
            CookieManager.getInstance().flush()
            entry.friends().onFeedConnected()
            onDone()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Spotify friends") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        AndroidView(
            modifier = Modifier.fillMaxSize().padding(padding),
            factory = { ctx ->
                WebView(ctx).apply {
                    // AndroidView's default is WRAP_CONTENT, which gives the page a 0 px tall viewport: Spotify's
                    // sign-in page lays out inside `position: absolute; inset: 0` and so drew nothing at all.
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    // Spotify's sign-in page draws nothing for an embedded browser ("; wv"): present as
                    // Chrome for Android, as the silent player does.
                    settings.userAgentString = settings.userAgentString
                        .replace("; wv", "")
                        .replace(Regex(" Version/\\d+(\\.\\d+)*"), "")
                    val cm = CookieManager.getInstance()
                    cm.setAcceptCookie(true)
                    cm.setAcceptThirdPartyCookies(this, true)
                    if (staleSpDc != null) {
                        // Drop the expired Secure session cookie so Spotify actually shows the sign-in form.
                        cm.setCookie("https://spotify.com/", "sp_dc=; Max-Age=0; Path=/; Domain=.spotify.com; Secure")
                        cm.setCookie("$OPEN_SPOTIFY/", "sp_dc=; Max-Age=0; Path=/; Secure")
                        cm.setCookie("$ACCOUNTS_SPOTIFY/", "sp_dc=; Max-Age=0; Path=/; Secure")
                        cm.flush()
                    }
                    webViewClient = object : WebViewClient() {
                        private fun isPostLoginUrl(url: String?): Boolean =
                            url != null && (url.startsWith(OPEN_SPOTIFY) ||
                                (url.startsWith(ACCOUNTS_SPOTIFY) && url.contains("/status")))

                        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                            canGoBack = view.canGoBack()
                            if (isPostLoginUrl(url)) tryCapture()
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            canGoBack = view.canGoBack()
                            // Also check on any Spotify page once signed in: some mobile redirects land
                            // on accounts.spotify.com/en/status without forwarding to open.spotify.com.
                            if (url != null && (isPostLoginUrl(url) || url.startsWith(ACCOUNTS_SPOTIFY))) {
                                tryCapture()
                            }
                        }
                    }
                    webView = this
                    // Already signed in on the web (and not expired): nothing to type.
                    val existingSpDc = extractSpDcValue(readSpDcCookies())
                    if (staleSpDc == null && existingSpDc != null) {
                        loadUrl(OPEN_SPOTIFY)
                    } else {
                        loadUrl(LOGIN_URL)
                    }
                }
            },
            onRelease = { view ->
                webView = null
                canGoBack = false
                runCatching { view.stopLoading() }
                runCatching { view.destroy() }
            }
        )
    }

    BackHandler(enabled = canGoBack) {
        webView?.goBack()
    }
}

private const val OPEN_SPOTIFY = "https://open.spotify.com"
private const val ACCOUNTS_SPOTIFY = "https://accounts.spotify.com"
private const val LOGIN_URL = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
