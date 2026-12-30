package com.theveloper.pixelplay.data.spotify.mirror

import android.app.Notification
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import androidx.core.app.NotificationManagerCompat
import androidx.core.os.BundleCompat
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * "Hide Spotify's duplicate player": while the silent player shares a song, the Spotify app on this
 * phone shows a media card for it next to PixlAudio's. This takes that one card away, and only that
 * one ([DuplicatePlayerPolicy]).
 *
 * Opt-in through Android's notification-access screen; granting it there is the switch. It looks at
 * no notification but `com.spotify.music`'s media card, stores nothing, and asks the system to
 * unbind it whenever the mirror doesn't hold Spotify's playback.
 *
 * How, as AOSP has it: a listener can't cancel an ongoing notification (FLAG_ONGOING_EVENT), but it
 * can snooze one. A snoozed notification leaves the shade and the lock screen's media controls; updates
 * to it stay hidden too (NotificationManagerService.checkDisqualifyingFeatures). In the opened quick
 * settings Android may keep a resting card to resume Spotify from, as for any app that stopped playing.
 * It comes back when the snooze runs out. So the snooze is a short lease ([LEASE_MS]), renewed while
 * the card is still an echo: if PixlAudio dies, the card returns by itself.
 */
@AndroidEntryPoint
class SpotifyDuplicatePlayerService : NotificationListenerService() {

    @Inject
    lateinit var mirror: SpotifyMirror

    private class Hidden(val key: String, val session: MediaController, val callback: MediaController.Callback, var leasedAtMs: Long)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val policy = DuplicatePlayerPolicy()
    private var hidden: Hidden? = null
    private var following: Job? = null
    private var watching: Job? = null

    override fun onListenerConnected() {
        following?.cancel()
        following = scope.launch {
            var held = false
            mirror.sharedTitle.collectLatest { title ->
                policy.onMirror(title)
                if (title != null) {
                    held = true
                    hideIfShowing()
                } else {
                    restore()
                    // Give the mirror a moment (a new song, a new page) before letting go of the system.
                    delay(if (held) UNBIND_DELAY_MS else 0L)
                    runCatching { requestUnbind() }
                }
            }
        }
    }

    override fun onListenerDisconnected() {
        // Nothing can be asked of the system any more: the lease runs out by itself.
        following?.cancel()
        following = null
        forget()
    }

    override fun onDestroy() {
        restore()
        scope.cancel()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName != SPOTIFY_PACKAGE) return
        consider(sbn)
    }

    /** The card may have been there before this service: look it up by key, so only Spotify's is ever read. */
    private fun hideIfShowing() {
        if (hidden != null) return
        val keys = runCatching { currentRanking?.orderedKeys }.getOrNull().orEmpty()
            .filter { "|$SPOTIFY_PACKAGE|" in it }
        if (keys.isEmpty()) return
        runCatching { getActiveNotifications(keys.toTypedArray()) }.getOrNull().orEmpty().forEach { sbn ->
            if (sbn != null && sbn.packageName == SPOTIFY_PACKAGE) consider(sbn)
        }
    }

    private fun consider(sbn: StatusBarNotification) {
        val token = BundleCompat.getParcelable(sbn.notification.extras, Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java) ?: return
        val session = runCatching { MediaController(this, token) }.getOrNull() ?: return
        // Showing although it was hidden: the lease ran out, or Spotify posts another card.
        if (hidden != null) forget()
        val callback = object : MediaController.Callback() {
            override fun onMetadataChanged(metadata: MediaMetadata?) = recheck()
            override fun onPlaybackStateChanged(state: PlaybackState?) = recheck()
            override fun onSessionDestroyed() = restore()
        }
        if (!policy.mayHide(titleOf(session))) return
        if (!lease(sbn.key, LEASE_MS)) return
        session.registerCallback(callback)
        hidden = Hidden(sbn.key, session, callback, SystemClock.elapsedRealtime())
        watching?.cancel()
        watching = scope.launch {
            while (isActive) {
                delay(WATCH_MS)
                recheck()
            }
        }
    }

    private fun recheck() {
        val card = hidden ?: return
        val now = SystemClock.elapsedRealtime()
        if (policy.mustRestore(titleOf(card.session), now)) {
            restore()
        } else if (now - card.leasedAtMs >= RENEW_MS && lease(card.key, LEASE_MS)) {
            card.leasedAtMs = now
        }
    }

    /** Snoozing a snoozed notification for a moment brings it back: there is no public "unsnooze". */
    private fun restore() {
        val key = hidden?.key
        forget()
        if (key != null) lease(key, 1L)
    }

    private fun forget() {
        watching?.cancel()
        watching = null
        hidden?.let { runCatching { it.session.unregisterCallback(it.callback) } }
        hidden = null
        policy.onRestored()
    }

    private fun lease(key: String, ms: Long): Boolean = runCatching { snoozeNotification(key, ms) }
        .onFailure { Timber.tag(TAG).w(it, "could not change Spotify's card") }
        .isSuccess

    private fun titleOf(session: MediaController): String? =
        session.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: session.metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)

    companion object {
        private const val TAG = "SpotifyMirror"
        const val SPOTIFY_PACKAGE = "com.spotify.music"
        private const val LEASE_MS = 300_000L
        private const val RENEW_MS = 240_000L
        private const val WATCH_MS = 15_000L
        private const val UNBIND_DELAY_MS = 30_000L

        private fun component(context: Context) = ComponentName(context, SpotifyDuplicatePlayerService::class.java)

        /** The listener switched it on, on Android's notification-access screen. */
        fun isOn(context: Context): Boolean =
            context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context)

        /** Android's screen for exactly this switch (on or off). */
        fun openSettings(context: Context) {
            val detail = Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, component(context).flattenToString())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(detail)
            } catch (_: ActivityNotFoundException) {
                runCatching {
                    context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
        }

        /** The mirror started: wake the service up, if the listener allows it. */
        internal fun wakeUp(context: Context) {
            if (isOn(context)) runCatching { NotificationListenerService.requestRebind(component(context)) }
        }
    }
}
