package com.theveloper.pixelplay.presentation.screens

import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.lossless.TidalConnector
import com.theveloper.pixelplay.data.lossless.TidalWebLogin
import com.theveloper.pixelplay.presentation.social.signInWebView
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

/** One visit to Tidal's sign-in page. */
@HiltViewModel
class TidalLoginViewModel @Inject constructor(private val connector: TidalConnector) : ViewModel() {
    private val login = TidalWebLogin()
    private var over = false

    val pageUrl: String get() = login.pageUrl

    /** True when the page is done and wants to go to [url]: the sign-in goes on without it. */
    fun take(url: String): Boolean {
        val end = login.endOf(url) ?: return false
        leave { connector.finish(login, end) }
        return true
    }

    fun unreachable() = leave(connector::pageUnreachable)

    /** The page can say the same thing twice on its way out. */
    private fun leave(how: () -> Unit) {
        if (over) return
        over = true
        how()
    }
}

/**
 * "Connect Tidal": Tidal's own sign-in page. It closes itself once the listener has signed in, and the Tidal tile in Settings
 * says how it went.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TidalLoginScreen(onDone: () -> Unit, viewModel: TidalLoginViewModel = hiltViewModel()) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var canGoBack by remember { mutableStateOf(false) }
    var shown by remember { mutableStateOf(false) }
    /** A new one after the page's process died. */
    var generation by remember { mutableIntStateOf(0) }
    val done by rememberUpdatedState(onDone)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_tidal_login_title)) },
                navigationIcon = {
                    IconButton(onClick = onDone) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = stringResource(R.string.common_back))
                    }
                },
            )
        }
    ) { padding ->
        // Above the keyboard: the page doesn't scroll by itself.
        Box(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding).imePadding()) {
            key(generation) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { context ->
                        signInWebView(
                            context,
                            onHistory = { canGoBack = it },
                            onGone = { generation++ },
                            onAddress = { url -> viewModel.take(url).also { if (it) done() } },
                            onShown = { shown = true },
                            onUnreachable = { viewModel.unreachable(); done() },
                        ).also { view ->
                            webView = view
                            view.loadUrl(viewModel.pageUrl)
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
            if (!shown) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }

    BackHandler(enabled = canGoBack) { webView?.goBack() }
}
