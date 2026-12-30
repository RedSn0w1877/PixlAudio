package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.media3.common.C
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch

/** What the phone's connection means for the silent player, which streams the song a second time. */
internal enum class ShareNetwork {
    /** Offline, or connected to something that leads nowhere: nothing could be shared, so nothing is started. */
    NONE,
    /** Mobile data that just became the network, before Android knows whether it leads anywhere. */
    MOBILE_UNCHECKED,
    METERED, UNMETERED;

    fun allowsSharing(alsoOnMobileData: Boolean): Boolean = this == UNMETERED || (this == METERED && alsoOnMobileData)
}

internal fun shareNetworkOf(caps: NetworkCapabilities?): ShareNetwork {
    if (caps == null || !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return ShareNetwork.NONE
    val isFree = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED)
    return when {
        // Connected is not enough: a hotel's sign-in page or a dead router lead nowhere.
        !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ->
            if (!isFree && caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) ShareNetwork.MOBILE_UNCHECKED else ShareNetwork.NONE
        isFree -> ShareNetwork.UNMETERED
        else -> ShareNetwork.METERED
    }
}

/** As long as a change of networks takes, a slow one included. */
internal const val NETWORK_GAP_MS = 5_000L

/**
 * Without the moments between two networks: a VPN that comes and goes with the screen, Wi-Fi handing over to mobile data.
 * The silent player plays on from what it has loaded and connects again by itself. Paused for that moment, it would stay
 * paused for Spotify: what it is told while it has no connection never gets there.
 */
@OptIn(ExperimentalCoroutinesApi::class)
internal fun Flow<ShareNetwork>.withoutGaps(): Flow<ShareNetwork> = transformLatest { network ->
    // Mobile data counts at once: the listener may not want to spend it on this.
    if (network == ShareNetwork.MOBILE_UNCHECKED) emit(ShareNetwork.METERED)
    if (network == ShareNetwork.MOBILE_UNCHECKED || network == ShareNetwork.NONE) {
        delay(NETWORK_GAP_MS)
        emit(ShareNetwork.NONE)
    } else {
        emit(network)
    }
}.distinctUntilChanged()

/**
 * Sharing what the listener plays: fans the local player out to the silent Spotify player
 * ([SpotifyMirror]) and the PixlAudio friends status ([StatusPublisher]), and decides when each
 * may run. MusicService calls [onPlayer] on every play/pause, track change and seek.
 *
 * The silent player runs only when: the switch is on AND this phone passed the self-test, Spotify
 * is signed in, no Spotify Connect session or Cast runs (those already play on Spotify, or would
 * clash), no private session, and Wi-Fi (or mobile data allowed). How it plays, recovers and stands
 * aside is [SpotifyMirror]'s business. The status needs only: sharing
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
            val network = combine(networkFlow().withoutGaps(), settings.mirrorOnMobileData) { net, mobileOk -> net.allowsSharing(mobileOk) }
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

    /** The local player changed: play, pause, song, seek or speed (main thread). */
    fun onPlayer(player: Player) {
        val item = player.currentMediaItem
        val playing = player.isPlaying
        val position = player.currentPosition.coerceAtLeast(0L)
        mirror.onPlayback(
            item = item,
            isPlaying = playing,
            positionMs = position,
            durationMs = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L,
            speed = player.playbackParameters.speed,
        )
        publisher.onPlayback(item, playing)
    }

    /** The service is going away: nothing may keep playing, nor say that it does. */
    fun shutdown() {
        mirror.shutdown()
        publisher.onPlaybackEnded()
    }

    private fun networkFlow() = callbackFlow {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        if (cm == null) {
            trySend(ShareNetwork.NONE)
            awaitClose { }
            return@callbackFlow
        }
        fun current(): ShareNetwork = shareNetworkOf(cm.getNetworkCapabilities(cm.activeNetwork))
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) { trySend(shareNetworkOf(caps)) }
            override fun onLost(network: Network) { trySend(current()) }
            override fun onAvailable(network: Network) {
                trySend(current())
                // Wi-Fi to mobile and back: whatever waited for the old network tries again soon.
                mirror.onNetworkChanged()
            }
        }
        cm.registerDefaultNetworkCallback(callback)
        trySend(current())
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }.distinctUntilChanged()
}
