package com.theveloper.pixelplay.presentation.social

import android.annotation.SuppressLint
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.theveloper.pixelplay.data.social.FriendsRepository
import com.theveloper.pixelplay.data.social.web.SpotifyWebSession
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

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
    var webView: WebView? = null
    var finished = false

    fun tryCapture() {
        if (finished) return
        val cookies = CookieManager.getInstance().getCookie(OPEN_SPOTIFY)
        if (entry.webSession().captureFromCookies(cookies)) {
            finished = true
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
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    CookieManager.getInstance().setAcceptCookie(true)
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    webViewClient = object : WebViewClient() {
                        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                            if (url.startsWith(OPEN_SPOTIFY)) tryCapture()
                        }

                        override fun onPageFinished(view: WebView, url: String?) {
                            if (url?.startsWith(OPEN_SPOTIFY) == true) tryCapture()
                        }
                    }
                    webView = this
                    // Already signed in on the web: nothing to type.
                    if (CookieManager.getInstance().getCookie(OPEN_SPOTIFY)?.contains("sp_dc=") == true) {
                        loadUrl(OPEN_SPOTIFY)
                    } else {
                        loadUrl(LOGIN_URL)
                    }
                }
            }
        )
    }

    BackHandler(enabled = webView?.canGoBack() == true) {
        webView?.goBack()
    }
}

private const val OPEN_SPOTIFY = "https://open.spotify.com"
private const val LOGIN_URL = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
