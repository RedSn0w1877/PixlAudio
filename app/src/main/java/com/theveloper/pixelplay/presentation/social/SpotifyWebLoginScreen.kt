package com.theveloper.pixelplay.presentation.social

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.theveloper.pixelplay.data.social.FriendsRepository
import com.theveloper.pixelplay.data.social.web.SpotifyWebSession
import com.theveloper.pixelplay.data.social.web.WebPlayer
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Turns the cookies of Spotify's sign-in page into the friend feed's sign-in. A cookie Spotify
 * already refused is never taken for a new one.
 */
@HiltViewModel
class SpotifyWebLoginViewModel @Inject constructor(
    private val session: SpotifyWebSession,
    private val friends: FriendsRepository,
) : ViewModel() {
    private val refused = HashSet<String>()

    init {
        if (session.isExpired()) {
            session.spDc()?.let(refused::add)
            session.clearWebViewCookie()
        }
    }

    /** The WebView holds a sign-in from earlier: no need to show the form. */
    fun alreadySignedIn(): Boolean = freshCookie() != null

    /** The session cookie, as soon as Spotify's page has set one that is worth trying. */
    fun freshCookie(): String? {
        val cookies = CookieManager.getInstance()
        return PAGES.firstNotNullOfOrNull { page ->
            WebPlayer.cookieValue(runCatching { cookies.getCookie(page) }.getOrNull(), "sp_dc", refused)
        }
    }

    /** False when Spotify refused [cookie]: the form has to be shown after all. */
    suspend fun connect(cookie: String): Boolean {
        CookieManager.getInstance().flush()
        // Slow or no network: the sign-in is saved, and the feed says so itself if it can't get through.
        val accepted = withTimeoutOrNull(CHECK_TIMEOUT_MS) { friends.connectFeed(cookie) } ?: true
        if (!accepted) {
            refused += cookie
            session.clearWebViewCookie()
        }
        return accepted
    }

    private companion object {
        val PAGES = listOf("https://open.spotify.com/", "https://accounts.spotify.com/")
        const val CHECK_TIMEOUT_MS = 10_000L
    }
}

/**
 * "See your friends' Spotify activity": Spotify's own sign-in page in a WebView. As soon as the
 * page has signed in, its session cookie is checked, kept (encrypted) and the screen closes itself
 * with friends already on their way.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpotifyWebLoginScreen(onDone: () -> Unit, onBackClick: () -> Unit, viewModel: SpotifyWebLoginViewModel = hiltViewModel()) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(viewModel.alreadySignedIn()) }
    /** A new one after the page's process died. */
    var generation by remember { mutableIntStateOf(0) }
    val done by rememberUpdatedState(onDone)

    // The cookie appears somewhere between two redirects, and which page comes last differs per account
    // and country. So the cookie itself is watched, not the address.
    LaunchedEffect(Unit) {
        while (true) {
            val cookie = viewModel.freshCookie()
            if (cookie == null) {
                delay(COOKIE_CHECK_MS)
                continue
            }
            connecting = true
            if (viewModel.connect(cookie)) {
                done()
                return@LaunchedEffect
            }
            connecting = false
            webView?.loadUrl(LOGIN_URL)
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
        // Above the keyboard: the page doesn't scroll by itself, and Google's "Next" ended up behind the keys.
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            key(generation) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        signInWebView(
                            context,
                            onHistory = { canGoBack = it },
                            onGone = { generation++ },
                        ).also { view ->
                            webView = view
                            view.loadUrl(LOGIN_URL)
                        }
                    },
                    onRelease = { view ->
                        if (webView === view) webView = null
                        canGoBack = false
                        runCatching { view.stopLoading() }
                        runCatching { view.destroy() }
                    }
                )
            }
            if (connecting) {
                Column(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                ) {
                    CircularProgressIndicator()
                    Text("Finding your friends…", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }

    BackHandler(enabled = canGoBack && !connecting) {
        webView?.goBack()
    }
}

/**
 * Another service's own sign-in page. [onAddress] sees every address the page goes to and answers true when it was meant for the
 * app: that one isn't opened. [onShown]: there is something to see. [onUnreachable]: there won't be, the page can't be reached.
 */
@SuppressLint("SetJavaScriptEnabled")
internal fun signInWebView(
    context: android.content.Context,
    onHistory: (Boolean) -> Unit,
    onGone: () -> Unit,
    onAddress: (String) -> Boolean = { false },
    onShown: () -> Unit = {},
    onUnreachable: () -> Unit = {},
): WebView = WebView(context).apply {
    // AndroidView's default is WRAP_CONTENT, which gives the page a 0 px tall viewport: Spotify's
    // sign-in page lays out inside `position: absolute; inset: 0` and so drew nothing at all.
    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    // Only the sign-in matters here: the page it ends on must not start any music.
    settings.mediaPlaybackRequiresUserGesture = true
    // Spotify's sign-in page draws nothing for an embedded browser ("; wv"): present as
    // Chrome for Android, as the silent player does.
    settings.userAgentString = settings.userAgentString
        .replace("; wv", "")
        .replace(Regex(" Version/\\d+(\\.\\d+)*"), "")
    val cookies = CookieManager.getInstance()
    cookies.setAcceptCookie(true)
    cookies.setAcceptThirdPartyCookies(this, true)
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (onAddress(request.url.toString())) return true
            // "Open in the app" links (intent:, spotify:) are only an error page in a WebView.
            return request.url.scheme != "https"
        }

        // The way there can also be the answer to a form, which the function above is not asked about.
        override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
            if (url != null && onAddress(url)) view.stopLoading()
        }

        override fun onPageCommitVisible(view: WebView, url: String?) = onShown()

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: android.webkit.WebResourceError) {
            if (request.isForMainFrame && error.errorCode in UNREACHABLE) onUnreachable()
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) = onHistory(view.canGoBack())

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            onGone()
            return true
        }
    }
}

private val UNREACHABLE = setOf(WebViewClient.ERROR_HOST_LOOKUP, WebViewClient.ERROR_CONNECT, WebViewClient.ERROR_TIMEOUT, WebViewClient.ERROR_IO)
private const val LOGIN_URL = "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
private const val COOKIE_CHECK_MS = 400L
