package com.theveloper.pixelplay.data.spotify.mirror

import android.content.Context
import android.os.SystemClock
import androidx.media3.common.MediaItem
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.social.ListeningShareSettings
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.connect.ConnectResult
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnect
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectClient
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectController
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectError
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectSlot
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import timber.log.Timber

/** What the Friends screen and the dashboard show of the silent Spotify player. No machinery words. */
enum class MirrorStatus {
    /** The switch is off. */
    OFF,
    /** On, waiting for something to share (nothing playing, mobile data, Connect, private...). */
    IDLE,
    /** Spotify is receiving what PixlAudio plays. */
    SHARING,
    /** Needs the listener: reconnect Spotify for the new permission. */
    NEEDS_RECONNECT,
    /** This phone can't do it (self-test failed, WebView too old, silence not provable). */
    UNAVAILABLE
}

/** One stage of "Test Spotify sharing" (diagnostics only). */
data class MirrorTestStage(val name: String, val ok: Boolean, val detail: String = "")

data class MirrorTestReport(val stages: List<MirrorTestStage>) {
    val passed: Boolean get() = stages.isNotEmpty() && stages.all { it.ok }
}

/**
 * "Show what I play on Spotify". A muted Spotify Web Playback SDK player inside PixlAudio
 * ([SpotifyMirrorWebPlayer]) plays the same song as PixlAudio, so Spotify records a genuine
 * Premium play (friends' Friend Activity, Recently Played, Spotify's minutes) while the listener
 * hears PixlAudio's own audio with every effect.
 *
 * The rules are in [SpotifyMirrorController] (what to send) and [SilenceWatch] (proof of
 * silence); this class runs them: it owns the WebView, talks to the Web API through
 * [SpotifyConnectClient], resolves songs through [SpotifyConnectController]'s cache, and never
 * shows an error to the listener — transient failures back off silently, and anything that
 * can't be guaranteed silent switches the feature off for the process.
 *
 * Main-thread confined (state, WebView); network on IO.
 */
@Singleton
class SpotifyMirror @Inject constructor(
    @ApplicationContext private val context: Context,
    private val client: SpotifyConnectClient,
    private val connectController: SpotifyConnectController,
    private val authManager: SpotifyAuthManager,
    private val settings: ListeningShareSettings,
    private val spotifyDao: SpotifyDao,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val controller = SpotifyMirrorController()
    private val silence = SilenceWatch(confirmWindowMs = SILENCE_CONFIRM_MS)
    private var web: SpotifyMirrorWebPlayer? = null

    private val _status = MutableStateFlow(MirrorStatus.OFF)
    val status: StateFlow<MirrorStatus> = _status.asStateFlow()

    /** The SDK device, once ready. Hidden from PixlAudio's own Spotify Connect list. */
    private var deviceId: String? = null
    private var currentItem: MediaItem? = null
    private var localPlaying = false
    private var allowed = false
    private var wanted = false
    private var testing = false
    private var tickJob: Job? = null
    private var idleDestroyJob: Job? = null
    private var playJob: Job? = null
    private var reconnectNeeded = false
    private var lastScopes: Set<String>? = null
    /** The last gate: wanted, allowed and nothing to fix. */
    private var effectiveAllowed = false

    // Health watchdogs & recovery state.
    private var webStartedAtMs = 0L
    private var notReadySinceMs: Long? = null
    private var playConfirmed = false
    private var playDispatchedAtMs = 0L
    private var consecutiveUnconfirmedTimeouts = 0
    private var authRecoveryAttempts = 0
    private var restartBackoffUntilMs = 0L
    private var lastDiagNote = "idle"

    // Self-test plumbing.
    private var readyWaiter: CompletableDeferred<String>? = null
    private var drmOk: Boolean? = null
    private var lastRemote: Triple<String?, Boolean, Long>? = null
    /** Last error the SDK reported, shown by the self-test when playback does not start. */
    private var lastSdkError: String? = null
    private var tickCount = 0L

    private fun now(): Long = SystemClock.elapsedRealtime()

    /** Live diagnostic summary for Developer Mode only (never shown in normal UI). */
    fun diagnosticSummary(): String = buildString {
        append("status=").append(_status.value.name)
        append(" · web=").append(if (web?.isAlive == true) "up" else "down")
        append(" · device=").append(deviceId?.take(8) ?: "none")
        if (controller.failedClosed) append(" · failedClosed=true")
        if (lastDiagNote.isNotBlank()) append(" · ").append(lastDiagNote)
    }

    // ─── Inputs ──────────────────────────────────────────────────────────────────────────

    /**
     * [wanted]: the switch is on and this phone passed the self-test. [allowed]: nothing blocks
     * sharing right now (signed in, Wi-Fi or mobile data allowed, no Connect/Cast, not private).
     */
    fun setGate(wanted: Boolean, allowed: Boolean, grantedScopes: Set<String>? = lastScopes) {
        // A new grant (the listener reconnected Spotify) clears an earlier "reconnect" verdict.
        if (grantedScopes != lastScopes) {
            lastScopes = grantedScopes
            reconnectNeeded = false
            authRecoveryAttempts = 0
        }
        this.wanted = wanted
        this.allowed = allowed
        if (!wanted) {
            effectiveAllowed = false
            playJob?.cancel()
            playJob = null
            run(controller.setAllowed(false, now()))
            // A self-test owns the page while it runs; it drops it itself when done.
            if (!testing) scheduleDestroy(delayMs = 0L)
            publishStatus()
            return
        }
        val effective = allowed && !reconnectNeeded && !missingScopes() && !controller.failedClosed
        effectiveAllowed = effective
        if (effective) {
            if (localPlaying) {
                idleDestroyJob?.cancel()
                ensureStarted()
            } else if (web?.isAlive == true) {
                scheduleDestroy(delayMs = IDLE_DESTROY_MS)
            }
        } else if (!testing) {
            playJob?.cancel()
            playJob = null
            scheduleDestroy(delayMs = IDLE_DESTROY_MS)
        }
        run(controller.setAllowed(effective, now()))
        publishStatus()
    }

    /** The local player, on every play/pause, track change and seek. */
    fun onPlayback(item: MediaItem?, isPlaying: Boolean, positionMs: Long) {
        currentItem = item
        localPlaying = isPlaying && item != null
        if (testing) return
        if (localPlaying && effectiveAllowed) {
            idleDestroyJob?.cancel()
            if (web?.isAlive != true) ensureStarted()
        } else if (!localPlaying && web?.isAlive == true) {
            // Tear down the hidden WebView after a couple minutes paused so resuming hours later
            // starts with a live WebSocket and fresh token instead of a stale Connect device.
            scheduleDestroy(delayMs = IDLE_DESTROY_MS)
        }
        run(controller.onLocal(item?.mediaId?.takeIf { it.isNotBlank() }, isPlaying, positionMs, now()))
        publishStatus()
    }

    // ─── WebView lifecycle ───────────────────────────────────────────────────────────────

    private fun ensureStarted(): Boolean {
        if (controller.failedClosed) return false
        if (web?.isAlive == true) return true
        if (!SpotifyMirrorWebPlayer.isSupported()) {
            Timber.tag(TAG).w("WebView lacks document-start scripts or message listeners: mirror unavailable")
            lastDiagNote = "WebView unsupported"
            return false
        }
        val script = runCatching {
            context.assets.open(SpotifyMirrorWebPlayer.SILENCE_ASSET).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return false
        val player = SpotifyMirrorWebPlayer(context) { json, main -> onPageMessage(json, main) }
        runCatching { player.start(script) }.onFailure {
            Timber.tag(TAG).w(it, "mirror WebView failed to start")
            lastDiagNote = "WebView start failed"
            return false
        }
        web = player
        webStartedAtMs = now()
        notReadySinceMs = null
        playConfirmed = false
        playDispatchedAtMs = 0L
        lastDiagNote = "starting player"
        startTicking()
        return true
    }

    private fun scheduleDestroy(delayMs: Long) {
        idleDestroyJob?.cancel()
        if (web == null) return
        idleDestroyJob = scope.launch {
            if (delayMs > 0L) delay(delayMs)
            destroyWeb()
        }
    }

    private fun destroyWeb() {
        playJob?.cancel()
        playJob = null
        tickJob?.cancel()
        tickJob = null
        web?.destroy()
        web = null
        webStartedAtMs = 0L
        notReadySinceMs = null
        playConfirmed = false
        playDispatchedAtMs = 0L
        if (deviceId != null) {
            deviceId = null
            connectController.setHiddenDeviceIds(emptySet())
            controller.onDeviceGone(now())
        }
        silence.onRemoteStopped()
        publishStatus()
    }

    private fun restartWeb(reason: String) {
        Timber.tag(TAG).w("Restarting mirror WebView: %s", reason)
        restartBackoffUntilMs = now() + RESTART_BACKOFF_MS
        web?.eval("window.px && window.px.pause()")
        destroyWeb()
        if (effectiveAllowed && localPlaying && !testing && !controller.failedClosed) {
            ensureStarted()
        }
        lastDiagNote = reason
    }

    /** Service unload: nothing may keep playing once the service is gone. */
    fun shutdown() {
        idleDestroyJob?.cancel()
        destroyWeb()
    }

    private fun startTicking() {
        if (tickJob?.isActive == true) return
        tickJob = scope.launch {
            while (isActive) {
                delay(TICK_MS)
                val t = now()
                tickCount++
                // Actively ping subframes for silence reports: Chromium throttles setInterval in
                // background/detached cross-origin iframes (up to once a minute), which otherwise
                // starved SilenceWatch while the foreground service kept ticking.
                if ((silence.isWatching || controller.isMirroring) && tickCount % SILENCE_PING_EVERY_TICKS == 0L) {
                    web?.eval("window.px && window.px.silence()")
                }
                if (silence.check(t)) {
                    if (testing || consecutiveUnconfirmedTimeouts >= 1) {
                        failClosed("no silent element confirmed while playing")
                    } else {
                        // First unconfirmed timeout outside self-test (e.g. renderer frozen on
                        // screen-off): pause immediately and recycle the WebView. If a fresh
                        // WebView also fails to confirm silence, failClosed triggers permanently.
                        consecutiveUnconfirmedTimeouts++
                        web?.eval("window.px && window.px.pause()")
                        deviceId?.let { id -> scope.launch { client.pause(id) } }
                        silence.onRemoteStopped()
                        restartWeb("silence ping timed out; recycled player")
                    }
                    continue
                }
                if (!testing) {
                    run(controller.tick(t))
                    // Watchdog 1: WebView stuck loading or stuck in not_ready while music plays.
                    if (effectiveAllowed && localPlaying && deviceId == null && web?.isAlive == true) {
                        val stuckSince = notReadySinceMs ?: webStartedAtMs
                        if (stuckSince > 0L && t - stuckSince >= READY_WATCHDOG_MS && t >= restartBackoffUntilMs) {
                            restartWeb("no ready device after ${READY_WATCHDOG_MS / 1000}s")
                            continue
                        }
                    }
                    // Watchdog 2: Web API accepted Play, yet the SDK never reported playing
                    // (dropped dealer WebSocket or frozen renderer).
                    if (effectiveAllowed && localPlaying && controller.isMirroring && !playConfirmed &&
                        playDispatchedAtMs > 0L && t - playDispatchedAtMs >= PLAY_CONFIRM_WATCHDOG_MS &&
                        t >= restartBackoffUntilMs
                    ) {
                        restartWeb("play not confirmed by player")
                        continue
                    }
                }
                // The SDK reports nothing while a song simply plays on: ask for the position now and then.
                if (deviceId != null && (controller.isMirroring || testing) && tickCount % POLL_EVERY_TICKS == 0L) {
                    web?.eval("window.px && window.px.poll()")
                }
            }
        }
    }

    // ─── Page messages ───────────────────────────────────────────────────────────────────

    private fun onPageMessage(json: JSONObject, isMainFrame: Boolean) {
        val type = json.optString("type")
        if (type == "silence") {
            val playing = json.optInt("playing")
            val loud = json.optInt("loud")
            if (loud == 0 && playing > 0) consecutiveUnconfirmedTimeouts = 0
            if (silence.onReport(playing, loud, now())) {
                failClosed("loud element reported (${json.optString("origin")})")
            }
            return
        }
        // Everything else drives the player: only our own page may send it.
        if (!isMainFrame) return
        when (type) {
            "token" -> {
                val id = json.optInt("id")
                scope.launch {
                    val token = withContext(Dispatchers.IO) { authManager.ensureValidToken() }.orEmpty()
                    web?.eval("window.__pxToken($id, ${JSONObject.quote(token)})")
                }
            }
            "drm" -> drmOk = json.optBoolean("ok")
            "ready" -> {
                val id = json.optString("deviceId").takeIf { it.isNotBlank() } ?: return
                deviceId = id
                notReadySinceMs = null
                authRecoveryAttempts = 0
                lastDiagNote = "ready (${id.take(8)})"
                connectController.setHiddenDeviceIds(setOf(id))
                readyWaiter?.complete(id)
                if (!testing) run(controller.onDeviceReady(id, now()))
                publishStatus()
            }
            "notReady" -> {
                deviceId = null
                notReadySinceMs = now()
                playConfirmed = false
                playDispatchedAtMs = 0L
                lastDiagNote = "device not_ready"
                connectController.setHiddenDeviceIds(emptySet())
                silence.onRemoteStopped()
                run(controller.onDeviceGone(now()))
                publishStatus()
            }
            "state" -> {
                val uri = json.optString("uri").takeIf { it.isNotBlank() }
                val linkedUri = json.optString("linkedUri").takeIf { it.isNotBlank() }
                val paused = json.optBoolean("paused", true)
                val position = json.optLong("position")
                lastRemote = Triple(linkedUri ?: uri, paused, position)
                if (paused) {
                    silence.onRemoteStopped()
                } else {
                    silence.onRemotePlaying(now())
                    playConfirmed = true
                }
                if (testing) return
                run(controller.onRemoteState(uri, paused, position, now(), linkedUri))
                publishStatus()
            }
            "gone" -> {
                playConfirmed = false
                playDispatchedAtMs = 0L
                silence.onRemoteStopped()
                if (!testing) run(controller.onRemoteGone(now()))
                publishStatus()
            }
            "error" -> {
                val kind = json.optString("kind")
                val msg = json.optString("message")
                Timber.tag(TAG).w("SDK %s: %s", kind, msg)
                lastSdkError = "$kind: $msg".trimEnd(' ', ':')
                lastDiagNote = lastSdkError ?: kind
                when (kind) {
                    "guard" -> failClosed("silence guard missing in the page")
                    "renderer_gone" -> if (!testing) restartWeb("WebView renderer restarted")
                    "authentication_error" -> if (!testing) handleAuthError()
                    "connect" -> if (!testing && effectiveAllowed && localPlaying && now() >= restartBackoffUntilMs) {
                        restartWeb("SDK connect refused")
                    }
                    "account_error", "initialization_error" -> { /* not Premium / unsupported: the self-test reports it */ }
                }
            }
        }
    }

    private fun handleAuthError() {
        if (missingScopes() || authRecoveryAttempts >= MAX_AUTH_RECOVERY) {
            markReconnect()
            return
        }
        authRecoveryAttempts++
        lastDiagNote = "refreshing token (#$authRecoveryAttempts)"
        scope.launch {
            val refreshed = withContext(Dispatchers.IO) { authManager.forceRefresh().isSuccess }
            if (refreshed) {
                restartWeb("refreshed Spotify token")
            } else if (!authManager.isLoggedIn.value) {
                markReconnect()
            } else {
                // Transient refresh failure (e.g. offline): clear deviceId so Watchdog 1 restarts
                // the player once backoff expires instead of leaving an auth-errored SDK stranded.
                lastDiagNote = "token refresh failed; will retry"
                deviceId = null
                notReadySinceMs = now()
                connectController.setHiddenDeviceIds(emptySet())
                controller.onDeviceGone(now())
                publishStatus()
            }
        }
    }

    private fun failClosed(reason: String) {
        if (controller.failedClosed) return
        Timber.tag(TAG).e("Mirror switched off: %s", reason)
        lastDiagNote = "switched off: $reason"
        playJob?.cancel()
        playJob = null
        run(controller.onSilenceViolation())
        web?.eval("window.px && window.px.pause()")
        // Belt and braces: also tell Spotify, then drop the page altogether.
        deviceId?.let { id -> scope.launch { client.pause(id) } }
        scheduleDestroy(delayMs = 0L)
        publishStatus()
    }

    private fun markReconnect() {
        reconnectNeeded = true
        effectiveAllowed = false
        lastDiagNote = "reconnect required"
        playJob?.cancel()
        playJob = null
        run(controller.setAllowed(false, now()))
        publishStatus()
    }

    // ─── Commands ────────────────────────────────────────────────────────────────────────

    private fun run(commands: List<MirrorCommand>) {
        var i = 0
        while (i < commands.size) {
            val command = commands[i]
            // Coalesce Resume + Seek into one JS call that checks device liveness, resumes, then seeks.
            if (command is MirrorCommand.Resume && i + 1 < commands.size && commands[i + 1] is MirrorCommand.Seek) {
                val pos = (commands[i + 1] as MirrorCommand.Seek).positionMs.coerceAtLeast(0L)
                playConfirmed = false
                playDispatchedAtMs = now()
                web?.eval("window.px && window.px.resume($pos)")
                i += 2
                continue
            }
            when (command) {
                is MirrorCommand.Pause -> {
                    playJob?.cancel()
                    playJob = null
                    playConfirmed = false
                    playDispatchedAtMs = 0L
                    web?.eval("window.px && window.px.pause()")
                }
                is MirrorCommand.Resume -> {
                    playConfirmed = false
                    playDispatchedAtMs = now()
                    web?.eval("window.px && window.px.resume()")
                }
                is MirrorCommand.Seek -> web?.eval("window.px && window.px.seek(${command.positionMs.coerceAtLeast(0L)})")
                is MirrorCommand.Resolve -> resolve(command.songId)
                is MirrorCommand.Play -> play(command)
            }
            i++
        }
    }

    private fun resolve(songId: String) {
        val item = currentItem?.takeIf { it.mediaId == songId }
        if (item == null) {
            run(controller.onResolveFailed(songId, now()))
            return
        }
        scope.launch {
            when (val slot = connectController.resolveForMirror(item)) {
                is SpotifyConnectSlot.Uri -> run(controller.onResolved(songId, slot.uri, now()))
                SpotifyConnectSlot.Skipped -> {
                    lastDiagNote = "no Spotify match for ${item.mediaMetadata.title ?: songId}"
                    run(controller.onResolved(songId, null, now()))
                }
                SpotifyConnectSlot.Pending -> {
                    lastDiagNote = "track resolve failed; will retry"
                    run(controller.onResolveFailed(songId, now()))
                }
            }
        }
    }

    private fun play(command: MirrorCommand.Play) {
        val device = deviceId ?: return
        playJob?.cancel()
        playConfirmed = false
        playDispatchedAtMs = 0L
        playJob = scope.launch {
            if (!controller.isExpecting(command.songId) || deviceId != device) return@launch
            // Never take Spotify away from a device the listener is using right now.
            val state = client.playbackState()
            if (state is ConnectResult.Err) {
                if (state.error == SpotifyConnectError.MissingScope ||
                    (state.error == SpotifyConnectError.NotSignedIn && !authManager.isLoggedIn.value)
                ) {
                    markReconnect()
                }
                lastDiagNote = "state check failed: ${state.error}"
                run(controller.onPlayFailed(command.songId, busyElsewhere = false, nowMs = now()))
                return@launch
            }
            val snap = (state as ConnectResult.Ok).value
            val busy = snap != null && snap.isPlaying && snap.device?.deviceId != device
            if (busy) {
                lastDiagNote = "yielded: Spotify playing on ${snap?.device?.name ?: "another device"}"
                run(controller.onPlayFailed(command.songId, busyElsewhere = true, nowMs = now()))
                return@launch
            }
            if (!controller.isExpecting(command.songId) || deviceId != device) return@launch
            val isActive = snap?.device?.deviceId == device
            web?.eval("window.px && (window.px.activate(), window.px.silence())")
            // Use client.start() so an inactive Web Playback SDK device is woken with transfer(play=false)
            // and retried once on 404 NO_ACTIVE_DEVICE, using the live position after the state check.
            val pos = controller.expectedPositionMs(now())
            when (val result = client.start(device, isActive = isActive, uris = listOf(command.uri), positionMs = pos)) {
                is ConnectResult.Ok -> {
                    if (!controller.isExpecting(command.songId) || deviceId != device) {
                        // Local playback paused or changed while `start` was in flight: silence at once.
                        web?.eval("window.px && window.px.pause()")
                        return@launch
                    }
                    val t = now()
                    controller.onPlayDispatched(command.songId, t)
                    playDispatchedAtMs = t
                    lastDiagNote = "playing ${command.uri.substringAfterLast(':')}"
                    publishStatus()
                }
                is ConnectResult.Err -> {
                    lastDiagNote = "play failed: ${result.error}"
                    when (result.error) {
                        SpotifyConnectError.MissingScope -> markReconnect()
                        SpotifyConnectError.NotSignedIn -> if (!authManager.isLoggedIn.value) markReconnect()
                        SpotifyConnectError.NoActiveDevice -> {
                            // Even transfer + retry got 404: this SDK device id is dead on Spotify's side.
                            if (now() >= restartBackoffUntilMs) restartWeb("device expired (404); restarting player")
                        }
                        else -> Unit
                    }
                    run(controller.onPlayFailed(command.songId, busyElsewhere = false, nowMs = now()))
                }
            }
        }
    }

    private fun publishStatus() {
        _status.value = when {
            !wanted -> MirrorStatus.OFF
            controller.failedClosed || !SpotifyMirrorWebPlayer.isSupported() -> MirrorStatus.UNAVAILABLE
            reconnectNeeded || missingScopes() -> MirrorStatus.NEEDS_RECONNECT
            controller.isMirroring -> MirrorStatus.SHARING
            else -> MirrorStatus.IDLE
        }
    }

    private fun missingScopes(): Boolean = authManager.missingScopes(SpotifyAuthManager.MIRROR_SCOPES)?.isNotEmpty() == true

    // ─── "Test Spotify sharing" (diagnostics; also run once when the switch is first turned on) ──

    /**
     * Plays a few seconds of a song on the silent player and checks every stage. Passing marks
     * this phone as verified, which is what lets the switch stay on. The song plays for under 30 s,
     * which Spotify does not count as a stream.
     */
    suspend fun runSelfTest(): MirrorTestReport = withContext(Dispatchers.Main.immediate) {
        val stages = ArrayList<MirrorTestStage>()
        fun stage(name: String, ok: Boolean, detail: String = ""): Boolean { stages += MirrorTestStage(name, ok, detail); return ok }
        if (testing) return@withContext MirrorTestReport(listOf(MirrorTestStage("Already running", false)))
        testing = true
        val wasMirroring = controller.isMirroring
        if (wasMirroring) web?.eval("window.px && window.px.pause()")
        try {
            if (!stage("WebView features", SpotifyMirrorWebPlayer.isSupported(), "document-start scripts + message listener")) return@withContext MirrorTestReport(stages)
            if (!stage("Signed in to Spotify", authManager.isLoggedIn.value)) return@withContext MirrorTestReport(stages)
            val missing = authManager.missingScopes(SpotifyAuthManager.MIRROR_SCOPES).orEmpty()
            if (!stage("Permissions", missing.isEmpty(), if (missing.isEmpty()) "" else "missing: ${missing.joinToString()}")) return@withContext MirrorTestReport(stages)

            idleDestroyJob?.cancel()
            if (deviceId == null) drmOk = null
            val waiter = CompletableDeferred<String>()
            readyWaiter = waiter
            deviceId?.let { waiter.complete(it) }
            if (!stage("Player page", ensureStarted(), if (controller.failedClosed) "switched off after silence check" else "")) {
                return@withContext MirrorTestReport(stages)
            }
            val device = withTimeoutOrNull(READY_TIMEOUT_MS) { waiter.await() }
            stage("Widevine", drmOk == true, if (drmOk == null) "no answer" else "")
            if (!stage("Spotify player ready", device != null, if (device == null) "no device after ${READY_TIMEOUT_MS / 1000}s" else device.take(8) + "…")) {
                return@withContext MirrorTestReport(stages)
            }
            device!!

            val state = client.playbackState()
            val snap = (state as? ConnectResult.Ok)?.value
            val busy = snap != null && snap.isPlaying && snap.device?.deviceId != device
            if (!stage("Spotify free on other devices", !busy, if (busy) "Spotify is playing on another device; stop it and test again" else "")) {
                return@withContext MirrorTestReport(stages)
            }

            val uri = testUri()
            if (!stage("Test song", uri != null, uri ?: "nothing in the Spotify library")) return@withContext MirrorTestReport(stages)
            lastRemote = null
            lastSdkError = null
            web?.eval("window.px && (window.px.activate(), window.px.silence())")
            val played = client.start(device, isActive = snap?.device?.deviceId == device, uris = listOf(uri!!), positionMs = 5_000L)
            if (!stage("Play accepted", played is ConnectResult.Ok, (played as? ConnectResult.Err)?.error?.toString().orEmpty())) {
                return@withContext MirrorTestReport(stages)
            }

            // Position must advance while every frame stays silent.
            // Two witnesses: the SDK's own position (asked for, since it reports nothing while a song
            // plays on) and what Spotify's servers say the PixlAudio device is doing.
            val startAt = now()
            var firstPos: Long? = null
            var firstServerPos: Long? = null
            var serverNote = "Spotify saw nothing"
            var advanced = false
            var round = 0
            while (now() - startAt < PLAY_CHECK_MS && !controller.failedClosed) {
                delay(500)
                round++
                web?.eval("window.px && (window.px.poll(), window.px.silence())")
                val r = lastRemote
                if (r != null && !r.second) {
                    if (firstPos == null) firstPos = r.third
                    if (r.third - (firstPos ?: r.third) >= 2_000) { advanced = true; break }
                }
                if (round % 4 == 0) {
                    val snap = (client.playbackState() as? ConnectResult.Ok)?.value
                    serverNote = when {
                        snap == null -> "Spotify saw nothing playing"
                        snap.device?.deviceId != device -> "Spotify is on ${snap.device?.name ?: "another device"}"
                        !snap.isPlaying -> "Spotify sees PixlAudio paused at ${(snap.progressMs ?: 0) / 1000}s"
                        else -> "Spotify sees PixlAudio at ${(snap.progressMs ?: 0) / 1000}s"
                    }
                    if (snap != null && snap.device?.deviceId == device && snap.isPlaying) {
                        val pos = snap.progressMs ?: 0L
                        if (firstServerPos == null) firstServerPos = pos
                        else if (pos - firstServerPos!! >= 2_000) { advanced = true; break }
                    }
                }
            }
            val sdkNote = lastRemote?.let { (_, paused, pos) -> "player ${if (paused) "paused" else "playing"} at ${pos / 1000}s" }
                ?: "player sent no state"
            stage("Playing silently", advanced && !controller.failedClosed,
                when {
                    controller.failedClosed -> "a sound was not provably muted: switched off"
                    !advanced -> listOfNotNull("position did not advance", sdkNote, serverNote, lastSdkError).joinToString(" · ")
                    else -> ""
                })
            // One more silence report after playing a while.
            val silentAfter = !controller.failedClosed && !silence.check(now())
            stage("Silence confirmed", silentAfter)
            MirrorTestReport(stages)
        } finally {
            web?.eval("window.px && window.px.pause()")
            deviceId?.let { client.pause(it) }
            silence.onRemoteStopped()
            readyWaiter = null
            testing = false
            val report = MirrorTestReport(stages)
            settings.setMirrorVerified(report.passed)
            // Re-sync the controller with the warm device (while testing == true, `ready` did not
            // notify the controller, and the test track overwrote whatever was previously playing).
            val t = now()
            controller.onDeviceGone(t)
            deviceId?.let { id -> run(controller.onDeviceReady(id, t)) }
            // Switch off (the test ran from diagnostics, or before the switch flips on): keep a
            // passing page alive for a few seconds so turning the switch on right away reuses it.
            if (!wanted) scheduleDestroy(delayMs = if (report.passed) 5_000L else 0L)
            // Back to following PixlAudio.
            run(controller.tick(now()))
            publishStatus()
        }
    }

    private suspend fun testUri(): String? {
        currentItem?.let { item ->
            val slot = connectController.resolveForMirror(item)
            if (slot is SpotifyConnectSlot.Uri) return slot.uri
        }
        val any = withContext(Dispatchers.IO) { spotifyDao.getAnySong() }
        return SpotifyConnect.directUri(any?.spotifyId)
    }

    private companion object {
        const val TAG = "SpotifyMirror"
        const val TICK_MS = 1_000L
        const val IDLE_DESTROY_MS = 120_000L
        const val READY_TIMEOUT_MS = 25_000L
        const val READY_WATCHDOG_MS = 20_000L
        const val PLAY_CONFIRM_WATCHDOG_MS = 15_000L
        const val RESTART_BACKOFF_MS = 15_000L
        const val PLAY_CHECK_MS = 12_000L
        const val SILENCE_CONFIRM_MS = 10_000L
        const val SILENCE_PING_EVERY_TICKS = 2L
        const val POLL_EVERY_TICKS = 5L
        const val MAX_AUTH_RECOVERY = 2
    }
}
