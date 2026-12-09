package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.media3.common.Player
import com.theveloper.pixelplay.data.brain.PrivateSession
import com.theveloper.pixelplay.data.social.ListeningShareSettings
import com.theveloper.pixelplay.data.social.StatusPublisher
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectController
import com.theveloper.pixelplay.data.spotify.mirror.SpotifyMirror
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Sharing what the listener plays: fans the local player out to the silent Spotify player
 * ([SpotifyMirror]) and the PixlAudio friends status ([StatusPublisher]), and decides when each
 * may run. MusicService calls [onPlayer] on every play/pause, track change and seek.
 *
 * The silent player runs only when: the switch is on AND this phone passed the self-test, Spotify
 * is signed in, no Spotify Connect session or Cast runs (those already play on Spotify, or would
 * clash), no private session, and Wi-Fi (or mobile data allowed). The status needs only: sharing
 * on, signed in, not private.
 */
@Singleton
class ListeningShareStateHolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val settings: ListeningShareSettings,
    private val mirror: SpotifyMirror,
    private val publisher: StatusPublisher,
    private val auth: SpotifyAuthManager,
    private val connectController: SpotifyConnectController,
    private val castStateHolder: CastStateHolder,
    private val privateSession: PrivateSession,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var started = false

    /** Called once by MusicService.onCreate: starts following the gates. */
    fun start() {
        if (started) return
        started = true
        scope.launch {
            val mirrorWanted = combine(settings.mirrorEnabled, settings.mirrorVerified) { on, ok -> on && ok }
            val blockers = combine(
                connectController.isAttached,
                castStateHolder.isRemotePlaybackActive,
                privateSession.active,
                auth.isLoggedIn,
            ) { connect, cast, private, signedIn -> !connect && !cast && !private && signedIn }
            val network = combine(unmeteredFlow(), settings.mirrorOnMobileData) { unmetered, mobileOk -> unmetered || mobileOk }
            // The granted scopes ride along so reconnecting Spotify re-opens the gate.
            combine(mirrorWanted, blockers, network, auth.grantedScopes) { wanted, free, net, scopes -> Triple(wanted, free && net, scopes) }
                .distinctUntilChanged()
                .collect { (wanted, allowed, scopes) -> mirror.setGate(wanted, allowed, scopes) }
        }
        scope.launch {
            combine(settings.shareStatus, auth.isLoggedIn, privateSession.active) { share, signedIn, private ->
                share && signedIn && !private
            }.distinctUntilChanged().collect { allowed ->
                publisher.setAllowed(allowed)
                if (!auth.isLoggedIn.value) publisher.onSignedOut()
            }
        }
    }

    /** The local player changed (main thread). */
    fun onPlayer(player: Player) {
        val item = player.currentMediaItem
        val playing = player.isPlaying
        val position = player.currentPosition.coerceAtLeast(0L)
        mirror.onPlayback(item, playing, position)
        publisher.onPlayback(item, playing)
    }

    /** The service is going away: nothing may keep playing. */
    fun shutdown() {
        mirror.shutdown()
    }

    private fun unmeteredFlow() = callbackFlow {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            trySend(false)
            awaitClose { }
            return@callbackFlow
        }
        fun current(): Boolean {
            val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)
        }
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(current()) }
            override fun onLost(network: Network) { trySend(current()) }
            override fun onAvailable(network: Network) { trySend(current()) }
        }
        cm.registerDefaultNetworkCallback(callback)
        trySend(current())
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged()
}
