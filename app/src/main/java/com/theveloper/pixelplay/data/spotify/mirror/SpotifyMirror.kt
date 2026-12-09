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
    private val silence = SilenceWatch()
    private var web: SpotifyMirrorWebPlayer? = null

    private val _status = MutableStateFlow(MirrorStatus.OFF)
    val status: StateFlow<MirrorStatus> = _status.asStateFlow()

    /** The SDK device, once ready. Hidden from PixlAudio's own Spotify Connect list. */
    private var deviceId: String? = null
    private var currentItem: MediaItem? = null
    private var allowed = false
    private var wanted = false
    private var testing = false
    private var tickJob: Job? = null
    private var idleDestroyJob: Job? = null
    private var reconnectNeeded = false
    private var lastScopes: Set<String>? = null
    /** The last gate: wanted, allowed and nothing to fix. */
    private var effectiveAllowed = false

    // Self-test plumbing.
    private var readyWaiter: CompletableDeferred<String>? = null
    private var drmOk: Boolean? = null
    private var lastRemote: Triple<String?, Boolean, Long>? = null

    private fun now(): Long = SystemClock.elapsedRealtime()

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
        }
        this.wanted = wanted
        this.allowed = allowed
        if (!wanted) {
            effectiveAllowed = false
            run(controller.setAllowed(false, now()))
            // A self-test owns the page while it runs; it drops it itself when done.
            if (!testing) scheduleDestroy(immediately = true)
            publishStatus()
            return
        }
        val effective = allowed && !reconnectNeeded && !missingScopes() && !controller.failedClosed
        effectiveAllowed = effective
        if (effective) {
            idleDestroyJob?.cancel()
            ensureStarted()
        } else if (!testing) {
            scheduleDestroy(immediately = false)
        }
        run(controller.setAllowed(effective, now()))
        publishStatus()
    }

    /** The local player, on every play/pause, track change and seek. */
    fun onPlayback(item: MediaItem?, isPlaying: Boolean, positionMs: Long) {
        currentItem = item
        if (testing) return
        // The page was dropped with the previous service instance: bring it back for this play.
        if (isPlaying && effectiveAllowed && web?.isAlive != true) {
            idleDestroyJob?.cancel()
            ensureStarted()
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
            return false
        }
        val script = runCatching {
            context.assets.open(SpotifyMirrorWebPlayer.SILENCE_ASSET).bufferedReader().use { it.readText() }
        }.getOrNull() ?: return false
        val player = SpotifyMirrorWebPlayer(context) { json, main -> onPageMessage(json, main) }
        runCatching { player.start(script) }.onFailure {
            Timber.tag(TAG).w(it, "mirror WebView failed to start")
            return false
        }
        web = player
        startTicking()
        return true
    }

    private fun scheduleDestroy(immediately: Boolean) {
        idleDestroyJob?.cancel()
        if (web == null) return
        idleDestroyJob = scope.launch {
            if (!immediately) delay(IDLE_DESTROY_MS)
            destroyWeb()
        }
    }

    private fun destroyWeb() {
        tickJob?.cancel()
        tickJob = null
        web?.destroy()
        web = null
        if (deviceId != null) {
            deviceId = null
            connectController.setHiddenDeviceIds(emptySet())
            controller.onDeviceGone(now())
        }
        silence.onRemoteStopped()
        publishStatus()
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
                if (silence.check(now())) {
                    failClosed("no silent element confirmed while playing")
                    continue
                }
                if (!testing) run(controller.tick(now()))
            }
        }
    }

    // ─── Page messages ───────────────────────────────────────────────────────────────────

    private fun onPageMessage(json: JSONObject, isMainFrame: Boolean) {
        val type = json.optString("type")
        if (type == "silence") {
            if (silence.onReport(json.optInt("playing"), json.optInt("loud"), now())) {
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
                    val token = withContext(Dispatchers.IO) { authManager.ensureValidToken() } ?: return@launch
                    web?.eval("window.__pxToken($id, ${JSONObject.quote(token)})")
                }
            }
            "drm" -> drmOk = json.optBoolean("ok")
            "ready" -> {
                val id = json.optString("deviceId").takeIf { it.isNotBlank() } ?: return
                deviceId = id
                connectController.setHiddenDeviceIds(setOf(id))
                readyWaiter?.complete(id)
                if (!testing) run(controller.onDeviceReady(id, now()))
                publishStatus()
            }
            "notReady" -> {
                deviceId = null
                connectController.setHiddenDeviceIds(emptySet())
                silence.onRemoteStopped()
                run(controller.onDeviceGone(now()))
                publishStatus()
            }
            "state" -> {
                val uri = json.optString("uri").takeIf { it.isNotBlank() }
                val paused = json.optBoolean("paused", true)
                val position = json.optLong("position")
                lastRemote = Triple(uri, paused, position)
                if (paused) silence.onRemoteStopped() else silence.onRemotePlaying(now())
                if (testing) return
                run(controller.onRemoteState(uri, paused, position, now()))
                publishStatus()
            }
            "gone" -> {
                silence.onRemoteStopped()
                if (!testing) run(controller.onRemoteGone(now()))
                publishStatus()
            }
            "error" -> {
                val kind = json.optString("kind")
                Timber.tag(TAG).w("SDK %s: %s", kind, json.optString("message"))
                when (kind) {
                    "guard" -> failClosed("silence guard missing in the page")
                    "authentication_error" -> markReconnect()
                    "account_error", "initialization_error" -> { /* not Premium / unsupported: the self-test reports it */ }
                }
            }
        }
    }

    private fun failClosed(reason: String) {
        if (controller.failedClosed) return
        Timber.tag(TAG).e("Mirror switched off: %s", reason)
        run(controller.onSilenceViolation())
        web?.eval("window.px && window.px.pause()")
        // Belt and braces: also tell Spotify, then drop the page altogether.
        deviceId?.let { id -> scope.launch { client.pause(id) } }
        scheduleDestroy(immediately = true)
        publishStatus()
    }

    private fun markReconnect() {
        reconnectNeeded = true
        effectiveAllowed = false
        run(controller.setAllowed(false, now()))
        publishStatus()
    }

    // ─── Commands ────────────────────────────────────────────────────────────────────────

    private fun run(commands: List<MirrorCommand>) {
        for (command in commands) {
            when (command) {
                is MirrorCommand.Pause -> web?.eval("window.px && window.px.pause()")
                is MirrorCommand.Resume -> web?.eval("window.px && window.px.resume()")
                is MirrorCommand.Seek -> web?.eval("window.px && window.px.seek(${command.positionMs.coerceAtLeast(0L)})")
                is MirrorCommand.Resolve -> resolve(command.songId)
                is MirrorCommand.Play -> play(command)
            }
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
                SpotifyConnectSlot.Skipped -> run(controller.onResolved(songId, null, now()))
                SpotifyConnectSlot.Pending -> run(controller.onResolveFailed(songId, now()))
            }
        }
    }

    private fun play(command: MirrorCommand.Play) {
        val device = deviceId ?: return
        scope.launch {
            // Never take Spotify away from a device the listener is using right now.
            val state = client.playbackState()
            val busy = (state as? ConnectResult.Ok)?.value?.let { it.isPlaying && it.device?.deviceId != device } == true
            if (busy) {
                run(controller.onPlayFailed(command.songId, busyElsewhere = true, nowMs = now()))
                return@launch
            }
            web?.eval("window.px && (window.px.activate(), window.px.silence())")
            when (val result = client.play(device, listOf(command.uri), command.positionMs)) {
                is ConnectResult.Ok -> publishStatus()
                is ConnectResult.Err -> {
                    when (result.error) {
                        SpotifyConnectError.MissingScope, SpotifyConnectError.NotSignedIn -> markReconnect()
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
            drmOk = null
            val waiter = CompletableDeferred<String>()
            readyWaiter = waiter
            deviceId?.let { waiter.complete(it) }
            if (!stage("Player page", ensureStarted())) return@withContext MirrorTestReport(stages)
            val device = withTimeoutOrNull(READY_TIMEOUT_MS) { waiter.await() }
            stage("Widevine", drmOk == true, if (drmOk == null) "no answer" else "")
            if (!stage("Spotify player ready", device != null, if (device == null) "no device after ${READY_TIMEOUT_MS / 1000}s" else device.take(8) + "…")) {
                return@withContext MirrorTestReport(stages)
            }
            device!!

            val state = client.playbackState()
            val busy = (state as? ConnectResult.Ok)?.value?.let { it.isPlaying && it.device?.deviceId != device } == true
            if (!stage("Spotify free on other devices", !busy, if (busy) "Spotify is playing on another device; stop it and test again" else "")) {
                return@withContext MirrorTestReport(stages)
            }

            val uri = testUri()
            if (!stage("Test song", uri != null, uri ?: "nothing in the Spotify library")) return@withContext MirrorTestReport(stages)
            lastRemote = null
            web?.eval("window.px && (window.px.activate(), window.px.silence())")
            val played = client.play(device, listOf(uri!!), 30_000L)
            if (!stage("Play accepted", played is ConnectResult.Ok, (played as? ConnectResult.Err)?.error?.toString().orEmpty())) {
                return@withContext MirrorTestReport(stages)
            }

            // Position must advance while every frame stays silent.
            val startAt = now()
            var firstPos: Long? = null
            var advanced = false
            while (now() - startAt < PLAY_CHECK_MS && !controller.failedClosed) {
                delay(500)
                val r = lastRemote ?: continue
                if (r.second) continue
                if (firstPos == null) firstPos = r.third
                web?.eval("window.px && window.px.silence()")
                if (r.third - (firstPos ?: r.third) >= 2_000) { advanced = true; break }
            }
            stage("Playing silently", advanced && !controller.failedClosed,
                when {
                    controller.failedClosed -> "a sound was not provably muted: switched off"
                    !advanced -> "position did not advance"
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
            // Switch off (the test ran from diagnostics, or before the switch flips on): no idle page.
            if (!wanted) scheduleDestroy(immediately = true)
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
        const val PLAY_CHECK_MS = 12_000L
    }
}
