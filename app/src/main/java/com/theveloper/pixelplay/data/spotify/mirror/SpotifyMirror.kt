package com.theveloper.pixelplay.data.spotify.mirror

import android.content.Context
import android.os.Looper
import android.os.PowerManager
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
import com.theveloper.pixelplay.data.spotify.connect.SpotifyPlaybackSnapshot
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
    /** This phone can't do it (WebView too old, not Premium, silence not provable). */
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
 * Every decision is [MirrorEngine]'s. This class only connects it to the world: everything that
 * happens goes through [post], one event at a time on the main thread; the effects that come back
 * are carried out here (WebView, Web API through [SpotifyConnectClient], song lookup through
 * [SpotifyConnectController]'s cache); and one timer wakes the engine when it asked to be.
 * It never shows an error to the listener.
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
    private val engine = MirrorEngine()

    // The event queue: an effect may cause the next event, which then waits its turn.
    private val queue = ArrayDeque<MirrorEvent>()
    private var draining = false
    private var wakeJob: Job? = null

    private var web: SpotifyMirrorWebPlayer? = null
    private var startJob: Job? = null
    private var currentItem: MediaItem? = null
    private var grant = 0
    private var grantKey: Pair<Boolean, Set<String>?>? = null

    /**
     * Ids this phone's silent player has had, newest last. Spotify can go on listing a player for a
     * while after its page is gone: that is not the listener using Spotify. The last one outlives the process.
     */
    private val ownDeviceIds = ArrayDeque<String>()
    private val prefs by lazy { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    /** The player's timers and connection need the CPU, which offloaded audio lets sleep with the screen off. */
    private val wakeLock: PowerManager.WakeLock? by lazy {
        context.getSystemService(PowerManager::class.java)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "PixlAudio:SpotifySharing")
            ?.apply { setReferenceCounted(false) }
    }

    private val _status = MutableStateFlow(MirrorStatus.OFF)
    val status: StateFlow<MirrorStatus> = _status.asStateFlow()

    private val _sharedTitle = MutableStateFlow<String?>(null)
    /** Spotify's title of the song the silent player holds, playing or paused; null when Spotify is the listener's. */
    val sharedTitle: StateFlow<String?> = _sharedTitle.asStateFlow()

    /**
     * Developer experiment: register the player hidden from Spotify Connect. Spotify's servers decide
     * whether that can still be started and counts as a play, so it is never on by itself: only
     * [runSelfTest] with `hidden = true` switches it on, only when it passed, only until the app restarts.
     */
    var hiddenFromConnect = false
        private set

    private var testing = false

    private fun now(): Long = SystemClock.elapsedRealtime()

    /** Live diagnostic summary for Developer Mode only (never shown in normal UI). */
    fun diagnosticSummary(): String = buildString {
        append("state=").append(engine.state.name)
        append(" · page=").append(engine.currentPage)
        if (engine.switchedOffForGood) append(" · off for good")
        if (hiddenFromConnect) append(" · hidden experiment")
        append(" · ").append(engine.note)
    }

    // ─── Inputs (main thread) ────────────────────────────────────────────────────────────

    /**
     * [wanted]: the switch is on and this phone passed the self-test. [allowed]: nothing blocks
     * sharing right now (signed in, Wi-Fi or mobile data allowed, no Connect/Cast, not private).
     */
    fun setGate(wanted: Boolean, allowed: Boolean, grantedScopes: Set<String>?) {
        val key = authManager.isLoggedIn.value to grantedScopes
        if (key != grantKey) {
            grantKey = key
            grant++
        }
        val missing = authManager.isLoggedIn.value &&
            authManager.missingScopes(SpotifyAuthManager.MIRROR_SCOPES)?.isNotEmpty() == true
        post(MirrorEvent.Gate(wanted, allowed, missing, grant))
    }

    /** The local player, on every play/pause, song change, seek and speed change. */
    fun onPlayback(item: MediaItem?, isPlaying: Boolean, positionMs: Long, durationMs: Long, speed: Float) {
        currentItem = item
        post(MirrorEvent.Local(item?.mediaId?.takeIf { it.isNotBlank() }, isPlaying, positionMs, durationMs, speed))
    }

    fun onNetworkChanged() = post(MirrorEvent.NetworkChanged)

    /** Service unload: nothing may keep playing once the service is gone. */
    fun shutdown() {
        currentItem = null
        post(MirrorEvent.Shutdown)
    }

    // ─── The event queue ─────────────────────────────────────────────────────────────────

    private fun post(event: MirrorEvent) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            scope.launch { post(event) }
            return
        }
        queue.addLast(event)
        if (draining) return
        draining = true
        try {
            while (true) {
                val next = queue.removeFirstOrNull() ?: break
                val before = engine.state
                val effects = engine.handle(next, now())
                if (engine.state != before) Timber.tag(TAG).d("%s -> %s (%s)", before, engine.state, engine.note)
                effects.forEach { effect ->
                    runCatching { carryOut(effect) }.onFailure { Timber.tag(TAG).w(it, "effect failed") }
                }
            }
        } finally {
            draining = false
        }
        settle()
    }

    private fun settle() {
        wakeJob?.cancel()
        wakeJob = engine.nextWakeAtMs?.let { at ->
            scope.launch {
                delay((at - now()).coerceAtLeast(MIN_WAKE_MS))
                wakeJob = null // Not cancelled by its own event.
                post(MirrorEvent.Tick)
            }
        }
        runCatching {
            // Runs out by itself between beats when the engine rests or waits long: nothing to leak.
            if (engine.needsAwake) wakeLock?.acquire(WAKE_LOCK_MS) else wakeLock?.takeIf { it.isHeld }?.release()
        }
        _status.value = when (engine.state) {
            MirrorState.OFF -> MirrorStatus.OFF
            MirrorState.NEEDS_RECONNECT -> MirrorStatus.NEEDS_RECONNECT
            MirrorState.UNAVAILABLE -> MirrorStatus.UNAVAILABLE
            else -> if (engine.isSharing) MirrorStatus.SHARING else MirrorStatus.IDLE
        }
        // Only ever a song of ours: with another one on the player, Spotify's card is the listener's.
        val title = if (engine.holdsSpotify) engine.title ?: currentItem?.mediaMetadata?.title?.toString() else null
        if (title != null && _sharedTitle.value == null) SpotifyDuplicatePlayerService.wakeUp(context)
        _sharedTitle.value = title
    }

    private fun carryOut(effect: MirrorEffect) {
        when (effect) {
            is MirrorEffect.StartPage -> startPage(effect.page)
            is MirrorEffect.StopPage -> {
                startJob?.cancel()
                startJob = null
                web?.retire()
                web = null
            }
            is MirrorEffect.Resolve -> resolve(effect.songId)
            is MirrorEffect.Start -> start(effect)
            is MirrorEffect.Pause -> {
                startJob?.cancel()
                startJob = null
                js("pause()")
            }
            is MirrorEffect.Resume -> js("resume(${effect.positionMs.coerceAtLeast(0L)})")
            is MirrorEffect.Seek -> js("seek(${effect.positionMs.coerceAtLeast(0L)})")
            is MirrorEffect.Beat -> js("beat(${effect.poll})")
            is MirrorEffect.CheckElsewhere -> scope.launch {
                post(MirrorEvent.Elsewhere(effect.check, elsewhere(client.playbackState())))
            }
            is MirrorEffect.RefreshAuth -> scope.launch {
                val refreshed = withContext(Dispatchers.IO) { authManager.forceRefresh().isSuccess }
                val result = when {
                    refreshed -> AuthRefresh.OK
                    authManager.isLoggedIn.value -> AuthRefresh.UNREACHABLE
                    else -> AuthRefresh.SIGNED_OUT
                }
                post(MirrorEvent.AuthRefreshed(effect.page, result))
            }
        }
    }

    private fun js(call: String) {
        web?.eval("window.px && window.px.$call")
    }

    // ─── The page ────────────────────────────────────────────────────────────────────────

    private fun startPage(page: Int) {
        web?.retire()
        web = null
        if (!SpotifyMirrorWebPlayer.isSupported()) {
            Timber.tag(TAG).w("WebView lacks document-start scripts or message listeners: mirror unavailable")
            post(MirrorEvent.PageFailed(page, PageFailure.UNSUPPORTED))
            return
        }
        lateinit var player: SpotifyMirrorWebPlayer
        player = SpotifyMirrorWebPlayer(context) { json, main -> onPageMessage(page, player, json, main) }
        web = player
        runCatching { player.start(silenceScript(hiddenFromConnect)) }.onFailure {
            Timber.tag(TAG).w(it, "mirror WebView failed to start")
            post(MirrorEvent.PageFailed(page, PageFailure.BROKEN, "WebView failed to start"))
        }
    }

    private fun silenceScript(hidden: Boolean): String {
        val guard = context.assets.open(SpotifyMirrorWebPlayer.SILENCE_ASSET).bufferedReader().use { it.readText() }
        return if (hidden) "window.__pxHideDevice = true;\n$guard" else guard
    }

    private fun onPageMessage(page: Int, player: SpotifyMirrorWebPlayer, json: JSONObject, isMainFrame: Boolean) {
        val type = json.optString("type")
        if (type == "silence") {
            val loud = json.optInt("loud")
            if (loud > 0) Timber.tag(TAG).e("loud element reported (%s)", json.optString("origin"))
            post(MirrorEvent.Silence(page, json.optInt("playing"), loud, json.clock()))
            return
        }
        // Everything else drives the player: only our own page may send it.
        if (!isMainFrame) return
        when (type) {
            "token" -> answerToken(player, json.optInt("id"))
            "ready" -> json.text("deviceId")?.let { id ->
                rememberOwnDevice(id)
                post(MirrorEvent.PageReady(page, id))
            }
            "notReady" -> post(MirrorEvent.PageNotReady(page))
            "state" -> {
                val paused = json.optBoolean("paused", true)
                post(
                    MirrorEvent.Remote(
                        page = page,
                        uri = json.text("uri"),
                        linkedUri = json.text("linkedUri"),
                        paused = paused,
                        positionMs = json.optLong("position"),
                        durationMs = json.optLong("duration"),
                        title = json.text("title"),
                    )
                )
            }
            "gone" -> post(MirrorEvent.RemoteGone(page))
            "error" -> {
                val kind = json.optString("kind")
                Timber.tag(TAG).w("SDK %s: %s", kind, json.optString("message"))
                when (kind) {
                    "guard" -> post(MirrorEvent.GuardMissing)
                    "authentication_error" -> post(MirrorEvent.PageFailed(page, PageFailure.AUTH))
                    "account_error" -> post(MirrorEvent.PageFailed(page, PageFailure.ACCOUNT))
                    "renderer_gone", "connect", "load", "initialization_error" ->
                        post(MirrorEvent.PageFailed(page, PageFailure.BROKEN, kind))
                    // playback_error, autoplay_failed: the engine notices when the song doesn't play.
                }
            }
        }
    }

    /** org.json reads a JSON null as the text "null". */
    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

    /** Where the frame's playing elements are ([MediaClock]); null when it didn't say. */
    private fun JSONObject.clock(): Long? = if (has("clock") && !isNull("clock")) optLong("clock") else null

    private fun answerToken(player: SpotifyMirrorWebPlayer, id: Int) {
        scope.launch {
            // An empty answer beats none: after asking three times the SDK reports authentication_error.
            val token = withContext(Dispatchers.IO) { authManager.ensureValidToken() }.orEmpty()
            player.eval("window.__pxToken($id, ${JSONObject.quote(token)})")
        }
    }

    private fun rememberOwnDevice(id: String) {
        if (ownDeviceIds.isEmpty()) prefs.getString(KEY_LAST_DEVICE, null)?.let(ownDeviceIds::addLast)
        ownDeviceIds.remove(id)
        ownDeviceIds.addLast(id)
        while (ownDeviceIds.size > MAX_OWN_DEVICES) ownDeviceIds.removeFirst()
        prefs.edit().putString(KEY_LAST_DEVICE, id).apply()
        connectController.setHiddenDeviceIds(ownDeviceIds.toSet())
    }

    // ─── Spotify ─────────────────────────────────────────────────────────────────────────

    private fun isBusyElsewhere(snap: SpotifyPlaybackSnapshot?): Boolean =
        snap != null && snap.isPlaying && snap.device?.deviceId !in ownDeviceIds

    private fun elsewhere(state: ConnectResult<SpotifyPlaybackSnapshot?>): ElsewhereAnswer = when (state) {
        is ConnectResult.Err -> ElsewhereAnswer.UNKNOWN
        is ConnectResult.Ok -> if (isBusyElsewhere(state.value)) ElsewhereAnswer.PLAYING else ElsewhereAnswer.NOTHING
    }

    private fun outcomeOf(error: SpotifyConnectError): StartOutcome = when (error) {
        SpotifyConnectError.MissingScope -> StartOutcome.NeedsReconnect
        SpotifyConnectError.NotSignedIn ->
            if (authManager.isLoggedIn.value) StartOutcome.Failed(songAtFault = false) else StartOutcome.NeedsReconnect
        SpotifyConnectError.PremiumRequired -> StartOutcome.NotPremium
        SpotifyConnectError.NoActiveDevice, SpotifyConnectError.DeviceRestricted -> StartOutcome.PlayerLost
        is SpotifyConnectError.RateLimited -> StartOutcome.RateLimited(error.retryAfterMs)
        is SpotifyConnectError.Failed -> StartOutcome.Failed(songAtFault = true)
        is SpotifyConnectError.Unavailable, is SpotifyConnectError.Network, SpotifyConnectError.VolumeNotSupported ->
            StartOutcome.Failed(songAtFault = false)
    }

    private fun resolve(songId: String) {
        val item = currentItem?.takeIf { it.mediaId == songId }
        if (item == null) {
            post(MirrorEvent.ResolveFailed(songId))
            return
        }
        scope.launch {
            post(
                when (val slot = connectController.resolveForMirror(item)) {
                    is SpotifyConnectSlot.Uri -> MirrorEvent.Resolved(songId, slot.uri)
                    SpotifyConnectSlot.Skipped -> MirrorEvent.Resolved(songId, null)
                    SpotifyConnectSlot.Pending -> MirrorEvent.ResolveFailed(songId)
                }
            )
        }
    }

    private fun start(effect: MirrorEffect.Start) {
        startJob?.cancel()
        startJob = scope.launch {
            // Never take Spotify away from a device the listener is using right now.
            val snap = when (val state = client.playbackState()) {
                is ConnectResult.Err -> { post(MirrorEvent.Started(effect.attempt, outcomeOf(state.error))); return@launch }
                is ConnectResult.Ok -> state.value
            }
            if (isBusyElsewhere(snap)) {
                post(MirrorEvent.Started(effect.attempt, StartOutcome.BusyElsewhere))
                return@launch
            }
            val position = engine.startPosition(effect.attempt, now()) ?: return@launch
            js("prepare()")
            // Wakes an inactive player with transfer(play = false), and retries once on 404 NO_ACTIVE_DEVICE.
            val result = client.start(
                effect.deviceId,
                isActive = snap?.device?.deviceId == effect.deviceId,
                uris = listOf(effect.uri),
                positionMs = position
            )
            startJob = null // Done: what follows must not cancel this coroutine.
            post(
                MirrorEvent.Started(
                    effect.attempt,
                    when (result) {
                        is ConnectResult.Ok -> StartOutcome.Accepted
                        is ConnectResult.Err -> outcomeOf(result.error)
                    }
                )
            )
        }
    }

    // ─── "Test Spotify sharing" (diagnostics; also run once when the switch is first turned on) ──

    /**
     * Plays a few seconds of a song on a silent player of its own and checks every stage. Passing marks
     * this phone as verified, which is what lets the switch stay on. The song plays for under 30 s,
     * which Spotify does not count as a stream. [hidden]: see [hiddenFromConnect].
     */
    suspend fun runSelfTest(hidden: Boolean = false): MirrorTestReport = withContext(Dispatchers.Main.immediate) {
        if (testing) return@withContext MirrorTestReport(listOf(MirrorTestStage("Already running", false)))
        testing = true
        val stages = ArrayList<MirrorTestStage>()
        // The mirror lets go of its own page and stays away until the test is over.
        post(MirrorEvent.Suspend(true))
        val test = TestPlayer()
        try {
            test.run(stages, hidden)
            test.finished = true
        } finally {
            withContext(NonCancellable) { test.stop() }
            testing = false
            val passed = test.finished && MirrorTestReport(stages).passed
            when {
                // The experiment proves nothing about the ordinary player: it leaves that verdict alone.
                hidden -> hiddenFromConnect = passed
                passed -> settings.setMirrorVerified(true)
                // Only a sound takes the verdict back. Being offline, or Spotify playing elsewhere,
                // says nothing about a phone that passed before.
                test.loud -> settings.setMirrorVerified(false)
            }
            post(MirrorEvent.Suspend(false))
        }
        MirrorTestReport(stages)
    }

    /** The experiment ends; the next page registers as usual. */
    fun stopHiddenExperiment() {
        if (!hiddenFromConnect) return
        hiddenFromConnect = false
        post(MirrorEvent.Suspend(true))
        post(MirrorEvent.Suspend(false))
    }

    /** The self-test's page. Shares nothing with the engine but the verdict that a sound was heard. */
    private inner class TestPlayer {
        private val ready = CompletableDeferred<String>()
        private val proof = SilentPlayProof()
        private var player: SpotifyMirrorWebPlayer? = null
        private var deviceId: String? = null
        private var drmOk: Boolean? = null
        private var paused: Boolean? = null
        private var positionMs = 0L
        private var lastError: String? = null
        var loud = false
            private set
        /** False when the test was cut short. */
        var finished = false

        private fun js(call: String) {
            player?.eval("window.px && window.px.$call")
        }

        private fun onMessage(player: SpotifyMirrorWebPlayer, json: JSONObject, isMainFrame: Boolean) {
            val type = json.optString("type")
            if (type == "silence") {
                proof.onReport(json.optInt("playing"), json.optInt("loud"), json.clock(), now())
                if (proof.loud && !loud) {
                    loud = true
                    post(MirrorEvent.Silence(page = 0, playing = 1, loud = 1))
                }
                return
            }
            if (!isMainFrame) return
            when (type) {
                "token" -> answerToken(player, json.optInt("id"))
                "drm" -> drmOk = json.optBoolean("ok")
                "ready" -> json.text("deviceId")?.let { id ->
                    rememberOwnDevice(id)
                    deviceId = id
                    ready.complete(id)
                }
                "state" -> {
                    paused = json.optBoolean("paused", true)
                    positionMs = json.optLong("position")
                }
                "error" -> {
                    lastError = "${json.optString("kind")}: ${json.optString("message")}".trimEnd(' ', ':')
                    if (json.optString("kind") == "guard") {
                        loud = true
                        post(MirrorEvent.GuardMissing)
                    }
                }
            }
        }

        suspend fun run(stages: MutableList<MirrorTestStage>, hidden: Boolean) {
            fun stage(name: String, ok: Boolean, detail: String = ""): Boolean {
                stages += MirrorTestStage(name, ok, detail)
                return ok
            }
            if (!stage("WebView features", SpotifyMirrorWebPlayer.isSupported(), "document-start scripts + message listener")) return
            if (!stage("Signed in to Spotify", authManager.isLoggedIn.value)) return
            val missing = authManager.missingScopes(SpotifyAuthManager.MIRROR_SCOPES).orEmpty()
            if (!stage("Permissions", missing.isEmpty(), if (missing.isEmpty()) "" else "missing: ${missing.joinToString()}")) return
            if (engine.switchedOffForGood) { stage("Player page", false, "switched off after silence check"); return }

            lateinit var page: SpotifyMirrorWebPlayer
            page = SpotifyMirrorWebPlayer(context) { json, main -> onMessage(page, json, main) }
            player = page
            val started = runCatching { page.start(silenceScript(hidden)) }
            if (!stage("Player page", started.isSuccess, started.exceptionOrNull()?.message.orEmpty())) return
            val device = withTimeoutOrNull(READY_TIMEOUT_MS) { ready.await() }
            stage("Widevine", drmOk == true, if (drmOk == null) "no answer" else "")
            if (device == null) {
                stage("Spotify player ready", false, listOfNotNull("no player after ${READY_TIMEOUT_MS / 1000}s", lastError).joinToString(" · "))
                return
            }
            stage("Spotify player ready", true, device.take(8) + "…")

            val snap = (client.playbackState() as? ConnectResult.Ok)?.value
            val busy = isBusyElsewhere(snap)
            if (!stage("Spotify free on other devices", !busy, if (busy) "Spotify is playing on another device; stop it and test again" else "")) return
            if (hidden) {
                val listed = (client.devices() as? ConnectResult.Ok)?.value?.any { it.deviceId == device }
                // Information, not a verdict: what counts is whether it can still be started.
                stage("Hidden from Spotify's device list", true, when (listed) { null -> "no answer"; true -> "still listed"; false -> "not listed" })
            }

            val uri = testUri()
            if (!stage("Test song", uri != null, uri ?: "nothing in the Spotify library") || uri == null) return
            js("prepare()")
            val played = client.start(device, isActive = snap?.device?.deviceId == device, uris = listOf(uri), positionMs = 5_000L)
            if (!stage("Play accepted", played is ConnectResult.Ok, (played as? ConnectResult.Err)?.error?.toString().orEmpty())) return

            // The proof is the audio element itself: a frame must report one that plays, silent, and its clock
            // must move on. The SDK's position proves nothing (it moves with the time of day), and Spotify's
            // servers are asked for the note, and for the hidden experiment.
            val startAt = now()
            var firstServerPos: Long? = null
            var serverAdvanced = false
            var serverNote = "Spotify saw nothing"
            var round = 0
            // The hidden experiment is only worth something if Spotify itself sees the play.
            fun advanced() = proof.advanced && (serverAdvanced || !hidden)
            while (now() - startAt < PLAY_CHECK_MS && !loud) {
                delay(500)
                round++
                js("beat(true)")
                if (round % 4 == 0) {
                    val server = (client.playbackState() as? ConnectResult.Ok)?.value
                    val ours = server?.device?.deviceId == device
                    serverNote = when {
                        server == null -> "Spotify saw nothing playing"
                        !ours -> "Spotify is on ${server.device?.name ?: "another device"}"
                        !server.isPlaying -> "Spotify sees PixlAudio paused at ${(server.progressMs ?: 0) / 1000}s"
                        else -> "Spotify sees PixlAudio at ${(server.progressMs ?: 0) / 1000}s"
                    }
                    if (server != null && ours && server.isPlaying) {
                        val pos = server.progressMs ?: 0L
                        val first = firstServerPos ?: pos.also { firstServerPos = it }
                        if (pos - first >= 2_000) serverAdvanced = true
                    }
                }
                if (advanced() && proof.confirmedSilent) break
            }
            val playerNote = paused?.let { "player ${if (it) "paused" else "playing"} at ${positionMs / 1000}s" } ?: "player sent no state"
            stage(
                "Playing silently", advanced() && !loud,
                when {
                    loud -> "a sound was not provably muted: switched off"
                    !advanced() -> listOfNotNull("only ${proof.playedMs} ms really played", playerNote, serverNote, lastError).joinToString(" · ")
                    hidden -> serverNote
                    else -> ""
                }
            )
            stage("Silence confirmed", !loud && proof.confirmedSilent, if (proof.confirmedSilent) "" else "no playing element was ever reported")
        }

        suspend fun stop() {
            js("pause()")
            // Also tell Spotify, in case the page no longer listens.
            if (paused != null) deviceId?.let { client.pause(it) }
            player?.retire()
            player = null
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
        const val PREFS_NAME = "spotify_mirror"
        const val KEY_LAST_DEVICE = "last_device"
        const val MAX_OWN_DEVICES = 8
        const val MIN_WAKE_MS = 20L
        const val WAKE_LOCK_MS = 60_000L
        const val READY_TIMEOUT_MS = 25_000L
        const val PLAY_CHECK_MS = 15_000L
    }
}
