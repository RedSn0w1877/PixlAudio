package com.theveloper.pixelplay.data.listenparty

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.IBinder
import android.os.PowerManager
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaStyleNotificationHelper
import com.theveloper.pixelplay.MainActivity
import com.theveloper.pixelplay.MainActivityIntentContract
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.service.CoilBitmapLoader
import com.theveloper.pixelplay.listenparty.JoinRequest
import com.theveloper.pixelplay.listenparty.PartyRules
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import timber.log.Timber

/**
 * Keeps this phone in a party while the app is not in front: the notification with the way out, the Wi-Fi and CPU awake (a paused
 * party still has to answer), and on a guest the party's song on the lock screen. It holds no state of its own: it starts with a
 * party, follows [ListenPartyController] and goes when the party is over.
 */
@OptIn(UnstableApi::class)
@AndroidEntryPoint
class ListenPartyService : Service() {
    @Inject lateinit var party: ListenPartyController

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val notifications by lazy { getSystemService(NotificationManager::class.java) }
    private var session: MediaSession? = null
    private var sessionPlayer: PartySessionPlayer? = null
    private var wifi: WifiManager.WifiLock? = null
    private var cpu: PowerManager.WakeLock? = null
    private var askedAbout: JoinRequest? = null
    private var following = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val conn = intent?.getIntExtra(EXTRA_CONN, 0) ?: 0
        when (intent?.action) {
            ACTION_END -> party.end()
            ACTION_LEAVE -> party.leave()
            ACTION_LET_IN -> party.letIn(conn)
            ACTION_NOT_NOW -> party.notNow(conn)
        }
        // Android wants the notification for every start, even one that comes too late.
        val state = party.ui.value
        if (!goForeground(notificationFor(state)) || state.mode == PartyMode.IDLE) {
            finish()
            return START_NOT_STICKY
        }
        if (!following) {
            following = true
            stayAwake()
            scope.launch { party.ui.collect(::follow) }
            scope.launch {
                combine(party.ui, party.position, ::Pair).distinctUntilChanged().collect { (ui, position) -> sessionPlayer?.show(ui, position) }
            }
        }
        return START_NOT_STICKY
    }

    private var shown: Any? = null

    private fun follow(state: ListenPartyUiState) {
        if (state.mode == PartyMode.IDLE) return finish()
        if (state.mode == PartyMode.GUEST && session == null) openSession()
        // Only what the notification says; the drift and the list of parties are not its business.
        val said = listOf(state.mode, state.members.size, state.song, state.hostName, state.stage, state.held)
        if (said != shown) {
            shown = said
            notifications.notify(NOTIFICATION_ID, notificationFor(state))
        }
        ask(state.requests.firstOrNull())
    }

    /** Someone at the door while the host is looking at something else. */
    private fun ask(request: JoinRequest?) {
        if (request == askedAbout) return
        askedAbout = request
        if (request == null) return notifications.cancel(REQUEST_ID)
        createChannels()
        val asking = NotificationCompat.Builder(this, REQUEST_CHANNEL)
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentTitle(getString(R.string.listenparty_wants_to_join, request.name))
            .setContentText(getString(R.string.listenparty_title))
            .setContentIntent(openScreen())
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_SOCIAL)
            .setTimeoutAfter(PartyRules.ASK_FOR_US / 1_000)
            .setAutoCancel(true)
            .addAction(0, getString(R.string.listenparty_let_in), command(ACTION_LET_IN, request.conn))
            .addAction(0, getString(R.string.listenparty_not_now), command(ACTION_NOT_NOW, request.conn))
            .build()
        notifications.notify(REQUEST_ID, asking)
    }

    private fun notificationFor(state: ListenPartyUiState): Notification {
        createChannels()
        val builder = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.monochrome_player)
            .setContentIntent(openScreen())
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        when (state.mode) {
            PartyMode.GUEST -> {
                builder.setContentTitle(state.song?.title ?: getString(R.string.listenparty_title))
                    .setContentText(
                        if (state.hostName.isEmpty()) getString(R.string.listenparty_in_party) else getString(R.string.listenparty_host, state.hostName),
                    )
                    .addAction(0, getString(R.string.listenparty_leave), command(ACTION_LEAVE))
                session?.let { builder.setStyle(MediaStyleNotificationHelper.MediaStyle(it)) }
            }
            else -> builder.setContentTitle(getString(R.string.listenparty_hosting))
                .setContentText(resources.getString(R.string.listenparty_phones, maxOf(1, state.members.size), PartyRules.MAX_DEVICES))
                .addAction(0, getString(R.string.listenparty_end), command(ACTION_END))
        }
        return builder.build()
    }

    private fun openSession() {
        val player = PartySessionPlayer(party::setHeld)
        player.show(party.ui.value, party.position.value)
        sessionPlayer = player
        // The app's own session has the default id.
        session = MediaSession.Builder(this, player).setId("listen_party").setSessionActivity(openScreen())
            .setBitmapLoader(CoilBitmapLoader(this, scope)).build()
    }

    private fun goForeground(notification: Notification): Boolean = try {
        startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        true
    } catch (e: IllegalStateException) {
        Timber.w(e, "listen party: not allowed in the background")
        false
    }

    private fun stayAwake() {
        try {
            wifi = applicationContext.getSystemService(WifiManager::class.java)
                .createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "PixlAudio:listen-party")
                .apply { setReferenceCounted(false); acquire() }
            cpu = getSystemService(PowerManager::class.java)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PixlAudio:listen-party")
                .apply { setReferenceCounted(false); acquire(AWAKE_AT_MOST_MS) }
        } catch (e: RuntimeException) {
            Timber.w(e, "listen party: no locks")
        }
    }

    private fun finish() {
        notifications.cancel(REQUEST_ID)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        session?.release()
        sessionPlayer?.release()
        runCatching { wifi?.release() }
        runCatching { cpu?.takeIf { it.isHeld }?.release() }
        super.onDestroy()
    }

    private fun createChannels() {
        notifications.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.listenparty_title), NotificationManager.IMPORTANCE_LOW).apply { setShowBadge(false) },
        )
        notifications.createNotificationChannel(
            NotificationChannel(REQUEST_CHANNEL, getString(R.string.listenparty_requests_channel), NotificationManager.IMPORTANCE_HIGH),
        )
    }

    private fun openScreen(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java)
            .setAction(MainActivityIntentContract.ACTION_OPEN_LISTEN_PARTY)
            .setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(this, NOTIFICATION_ID, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private fun command(action: String, conn: Int = 0): PendingIntent {
        val intent = Intent(this, ListenPartyService::class.java).setAction(action).putExtra(EXTRA_CONN, conn)
        return PendingIntent.getService(this, action.hashCode() + conn, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }

    private companion object {
        const val NOTIFICATION_ID = 4310
        const val REQUEST_ID = 4311
        const val CHANNEL = "listen_party"
        const val REQUEST_CHANNEL = "listen_party_requests"
        const val ACTION_END = "com.theveloper.pixelplay.listenparty.END"
        const val ACTION_LEAVE = "com.theveloper.pixelplay.listenparty.LEAVE"
        const val ACTION_LET_IN = "com.theveloper.pixelplay.listenparty.LET_IN"
        const val ACTION_NOT_NOW = "com.theveloper.pixelplay.listenparty.NOT_NOW"
        const val EXTRA_CONN = "conn"

        /** Longer than any party; a phone forgotten in one still gets its battery back. */
        const val AWAKE_AT_MOST_MS = 12L * 60 * 60 * 1_000
    }
}
