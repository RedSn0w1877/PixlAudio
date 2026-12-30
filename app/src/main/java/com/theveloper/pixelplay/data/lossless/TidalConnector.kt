package com.theveloper.pixelplay.data.lossless

import android.webkit.CookieManager
import timber.log.Timber
import com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy
import com.theveloper.pixelplay.di.YouTubeOkHttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import javax.inject.Inject
import javax.inject.Singleton

/** Why a sign-in ended without an account. Settings has one calm sentence for each. */
enum class TidalLinkFailure { UNREACHABLE, DENIED, NOT_ACCEPTED, NOT_FINISHED, NOT_SAVED }

/** What "Connect Tidal" is doing right now. The listener's part of it happens on Tidal's own page. */
sealed interface TidalLinkState {
    data object Idle : TidalLinkState
    data object Finishing : TidalLinkState
    data object Connected : TidalLinkState
    data class Failed(val reason: TidalLinkFailure) : TidalLinkState
}

/**
 * "Connect Tidal" for the whole app. It outlives the settings screen on purpose: the listener signs in on another one
 * and may leave both before the sign-in is saved.
 */
@Singleton
class TidalConnector internal constructor(
    private val source: OnDeviceLosslessCredentialsSource,
    private val keeper: TidalTokenKeeper,
    private val api: TidalAccountApi,
    private val onAccountChanged: () -> Unit,
    private val scope: CoroutineScope,
    // WARN, so that the phone's own log shows it in a release build as well.
    private val log: (String) -> Unit = { Timber.tag("Tidal").w(it) },
    /** Makes Tidal's page in the app forget who signed in there. */
    private val forgetPage: () -> Unit = {},
) {

    @Inject
    constructor(
        @YouTubeOkHttpClient sharedOkHttpClient: OkHttpClient,
        settings: RemoteLosslessCatalogSettings,
        keeper: TidalTokenKeeper,
        losslessStreamResolver: dagger.Lazy<LosslessStreamResolver>,
        spotifyStreamProxy: dagger.Lazy<SpotifyStreamProxy>,
    ) : this(
        source = settings,
        keeper = keeper,
        api = KtorTidalAccountApi(KtorOnDeviceLosslessResolver.createKtorClient(sharedOkHttpClient)),
        // Pauses, "not found" answers and already chosen addresses all go, so the next song asks Tidal.
        onAccountChanged = {
            losslessStreamResolver.get().clearCaches()
            spotifyStreamProxy.get().clearRemoteLosslessCache()
        },
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        forgetPage = ::forgetTidalCookies,
    )

    private val _state = MutableStateFlow<TidalLinkState>(TidalLinkState.Idle)
    val state: StateFlow<TidalLinkState> = _state.asStateFlow()

    private val gate = Any()
    private var job: Job? = null
    private var attempt = 0

    /** Tidal's page has [end]ed [login]. What comes now takes a moment, and the listener is back in Settings by then. */
    fun finish(login: TidalWebLogin, end: TidalWebLogin.End) {
        synchronized(gate) {
            job?.cancel()
            val mine = ++attempt
            _state.value = TidalLinkState.Finishing
            job = scope.launch { publish(mine, take(login, end)) }
        }
    }

    private suspend fun take(login: TidalWebLogin, end: TidalWebLogin.End): TidalLinkState {
        fun fail(reason: TidalLinkFailure, detail: String): TidalLinkState {
            log("sign-in ended: $reason, $detail")
            return TidalLinkState.Failed(reason)
        }

        val code = when (end) {
            is TidalWebLogin.End.Code -> end.value
            is TidalWebLogin.End.Declined -> return fail(TidalLinkFailure.DENIED, "declined on the Tidal page")
        }
        var answer = api.swapCode(login, code)
        // Tidal takes a code only once: nothing but silence is worth another try.
        for (waitMs in SWAP_WAITS_MS) {
            if (answer !is TidalSwapAnswer.Unavailable) break
            delay(waitMs)
            answer = api.swapCode(login, code)
        }
        return when (val last = answer) {
            // The code is used up by now: a cancel that lands here must not throw the account away.
            is TidalSwapAnswer.Approved -> if (withContext(NonCancellable) { saveAccount(api.accountOf(last)) }) {
                log("sign-in finished")
                TidalLinkState.Connected
            } else {
                fail(TidalLinkFailure.NOT_SAVED, "secure storage did not take the account")
            }
            is TidalSwapAnswer.Refused -> fail(TidalLinkFailure.NOT_FINISHED, last.detail)
            is TidalSwapAnswer.ClientRejected -> fail(TidalLinkFailure.NOT_ACCEPTED, last.detail)
            is TidalSwapAnswer.Unavailable -> fail(TidalLinkFailure.UNREACHABLE, last.detail)
        }
    }

    /** Tidal's page can't be opened: the tile in Settings says so. */
    fun pageUnreachable() {
        synchronized(gate) {
            attempt++
            job?.cancel()
            _state.value = TidalLinkState.Failed(TidalLinkFailure.UNREACHABLE)
        }
    }

    /** Signs out of Tidal on this phone. */
    suspend fun disconnect() {
        val running = synchronized(gate) {
            attempt++
            _state.value = TidalLinkState.Idle
            job
        }
        running?.cancelAndJoin()
        source.clearTidalSignIn()
        withContext(Dispatchers.IO) { forgetPage() }
        onAccountChanged()
        log("signed out by the listener")
    }

    /** Looks at the saved login so Settings shows its real state, without waiting for a song to need it. */
    fun checkSession() {
        scope.launch { keeper.access(api) }
    }

    private suspend fun saveAccount(account: TidalCredentials): Boolean {
        val saved = source.saveTidalSignIn(account)
        if (saved) {
            onAccountChanged()
            // Also tries the first renewal, without anybody waiting for it.
            checkSession()
        }
        return saved
    }

    /** A cancelled attempt can still finish a step; only the newest one is shown. */
    private fun publish(from: Int, step: TidalLinkState) {
        synchronized(gate) {
            if (from == attempt) _state.value = step
        }
    }

    private companion object {
        val SWAP_WAITS_MS = listOf(1_000L, 3_000L)
    }
}

/** Without this the next sign-in would go through by itself, with the account that was just disconnected. */
private fun forgetTidalCookies() {
    runCatching {
        val cookies = CookieManager.getInstance()
        for (page in listOf("https://login.tidal.com/", "https://auth.tidal.com/", "https://tidal.com/")) {
            for (name in cookies.getCookie(page).orEmpty().split(';').map { it.substringBefore('=').trim() }.filter(String::isNotEmpty)) {
                cookies.setCookie(page, "$name=; Max-Age=0; Path=/; Secure")
                cookies.setCookie(page, "$name=; Max-Age=0; Path=/; Domain=.tidal.com; Secure")
            }
        }
        cookies.flush()
    }
}
