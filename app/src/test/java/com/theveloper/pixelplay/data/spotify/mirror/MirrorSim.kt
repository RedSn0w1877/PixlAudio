package com.theveloper.pixelplay.data.spotify.mirror

/**
 * PixlAudio, the silent player and Spotify's servers in virtual time, around a real [MirrorEngine]:
 * effects are carried out the way [SpotifyMirror] and the page do, answers arrive a little later as
 * events, and [run] lets time pass, waking the engine exactly when it asked to be.
 */
internal class MirrorSim(random: () -> Double = { 0.5 }) {
    val engine = MirrorEngine(random)
    var now = 0L
        private set

    // ─── The world's behaviour ─────────────────────────────────────────────────────────────────
    var pageComesUp = true
    var pageLoadMs = 2_000L
    var deviceForPage: (Int) -> String = { "device-$it" }
    var startOutcome: () -> StartOutcome? = { StartOutcome.Accepted }
    /** False: the Web API says yes but the player never starts. */
    var playerObeys = true
    var pageAnswers = true
    var framesConfirmSilence = true
    /** False: the connection behind the player is dead. Its audio stands still; the SDK's position, worked out from the time, does not. */
    var audioMoves = true
    var elsewhere = false
    var elsewhereAnswers = true
    var uris: (String) -> String? = { "uri:$it" }
    var lookupsWork = true
    var spotifyDurationMs = 200_000L
    /** What Spotify plays instead of the URI it was asked for, and whether it says so. */
    var relinkTo: String? = null
    var relinkIsReported = true
    var authAnswer = AuthRefresh.OK

    // ─── The silent player ─────────────────────────────────────────────────────────────────────
    var remoteUri: String? = null
    var remoteLinked: String? = null
    var remotePlaying = false
    private var remotePos = 0L
    private var remoteAt = 0L
    /** Where the player's audio really is. */
    var remotePosition = 0L
        private set
    /** Where the SDK says it is. */
    private val sdkPosition: Long get() = if (remotePlaying) remotePos + (now - remoteAt) else remotePos
    /** Time the silent player spent playing, per URI. */
    val heard = HashMap<String, Long>()

    // ─── PixlAudio's player ────────────────────────────────────────────────────────────────────
    private var localSong: String? = null
    private var localPlaying = false
    private var localPos = 0L
    private var localAt = 0L
    var localDurationMs = 200_000L
    var speed = 1f
    val localPosition: Long get() = if (localPlaying) localPos + ((now - localAt) * speed).toLong() else localPos

    val log = ArrayList<Pair<Long, MirrorEffect>>()
    val states = ArrayList<MirrorState>()
    private val pending = ArrayList<Pair<Long, () -> Unit>>()

    inline fun <reified T : MirrorEffect> count(since: Long = 0L): Int = log.count { it.first >= since && it.second is T }
    val starts: List<MirrorEffect.Start> get() = log.map { it.second }.filterIsInstance<MirrorEffect.Start>()

    fun after(ms: Long, action: () -> Unit) { pending += (now + ms) to action }

    fun send(event: MirrorEvent) {
        val effects = engine.handle(event, now)
        if (states.lastOrNull() != engine.state) states += engine.state
        effects.forEach { log += now to it; carryOut(it) }
    }

    fun run(ms: Long) {
        val end = now + ms
        var guard = 0
        while (true) {
            check(++guard < 100_000) { "the engine spins at $now (${engine.state}, ${engine.note})" }
            val action = pending.minByOrNull { it.first }?.takeIf { it.first <= end }
            val wake = engine.nextWakeAtMs?.takeIf { it <= end }
            if (action != null && (wake == null || action.first <= wake)) {
                advance(action.first)
                pending.remove(action)
                action.second()
            } else if (wake != null) {
                check(wake > now || engine.nextWakeAtMs == wake) { "woke in the past" }
                advance(maxOf(wake, now))
                send(MirrorEvent.Tick)
                check((engine.nextWakeAtMs ?: Long.MAX_VALUE) > now) { "asked to be woken right away at $now (${engine.note})" }
            } else {
                advance(end)
                return
            }
        }
    }

    private fun advance(to: Long) {
        val uri = remoteUri
        if (remotePlaying && uri != null) {
            heard[uri] = (heard[uri] ?: 0L) + (to - now)
            if (audioMoves) remotePosition += (to - now).coerceAtLeast(0L)
        }
        now = maxOf(now, to)
    }

    // ─── Local actions ─────────────────────────────────────────────────────────────────────────

    fun on() = send(MirrorEvent.Gate(wanted = true, allowed = true, missingPermission = false, grant = 1))

    fun local(song: String? = localSong, playing: Boolean = localPlaying, at: Long = localPosition) {
        localSong = song
        localPlaying = playing
        localPos = at
        localAt = now
        send(MirrorEvent.Local(song, playing, at, localDurationMs, speed))
    }

    fun play(song: String, at: Long = 0L) = local(song, true, at)
    fun pause() = local(playing = false)
    fun resume() = local(playing = true)
    fun seek(to: Long) = local(at = to)

    // ─── The silent player and Spotify ─────────────────────────────────────────────────────────

    fun remoteSet(uri: String?, playing: Boolean, pos: Long, linked: String? = null) {
        remotePos = pos
        remotePosition = pos
        remoteAt = now
        remoteUri = uri
        remoteLinked = linked
        remotePlaying = playing
    }

    fun report(page: Int = engine.currentPage) {
        val uri = remoteUri
        if (uri == null) send(MirrorEvent.RemoteGone(page))
        else send(MirrorEvent.Remote(page, uri, remoteLinked, !remotePlaying, sdkPosition, spotifyDurationMs, title = "Title of $uri"))
    }

    /** Someone starts real Spotify playback on another device. */
    fun takeOver() {
        elsewhere = true
        remoteSet(null, false, 0L)
        report()
    }

    private fun carryOut(effect: MirrorEffect) {
        when (effect) {
            is MirrorEffect.StartPage -> after(pageLoadMs) {
                if (pageComesUp) send(MirrorEvent.PageReady(effect.page, deviceForPage(effect.page)))
            }
            is MirrorEffect.StopPage -> remoteSet(null, false, 0L)
            is MirrorEffect.Resolve -> after(300) {
                send(if (lookupsWork) MirrorEvent.Resolved(effect.songId, uris(effect.songId)) else MirrorEvent.ResolveFailed(effect.songId))
            }
            is MirrorEffect.Start -> after(600) {
                val position = engine.startPosition(effect.attempt, now)
                if (position != null) {
                    if (elsewhere) {
                        send(MirrorEvent.Started(effect.attempt, StartOutcome.BusyElsewhere))
                    } else startOutcome()?.let { outcome ->
                        if (outcome == StartOutcome.Accepted && playerObeys) {
                            val page = engine.currentPage
                            after(400) {
                                if (engine.currentPage == page) {
                                    val copy = relinkTo
                                    remoteSet(copy ?: effect.uri, true, position, if (copy != null && relinkIsReported) effect.uri else null)
                                    confirmSilence()
                                    report(page)
                                }
                            }
                        }
                        send(MirrorEvent.Started(effect.attempt, outcome))
                    }
                }
            }
            is MirrorEffect.Pause -> if (remotePlaying) { remoteSet(remoteUri, false, remotePosition, remoteLinked); after(50) { report() } }
            is MirrorEffect.Resume -> after(200) {
                if (remoteUri != null) { remoteSet(remoteUri, true, effect.positionMs, remoteLinked); confirmSilence() }
                report(effect.page)
            }
            is MirrorEffect.Seek -> if (remoteUri != null) { remoteSet(remoteUri, remotePlaying, effect.positionMs, remoteLinked); after(100) { report(effect.page) } }
            is MirrorEffect.Beat -> if (pageAnswers) after(50) {
                confirmSilence()
                if (effect.poll) report(effect.page)
            }
            is MirrorEffect.CheckElsewhere -> after(300) {
                send(MirrorEvent.Elsewhere(effect.check, when {
                    !elsewhereAnswers -> ElsewhereAnswer.UNKNOWN
                    elsewhere -> ElsewhereAnswer.PLAYING
                    else -> ElsewhereAnswer.NOTHING
                }))
            }
            is MirrorEffect.RefreshAuth -> after(300) { send(MirrorEvent.AuthRefreshed(effect.page, authAnswer)) }
        }
    }

    private fun confirmSilence() {
        if (framesConfirmSilence) send(MirrorEvent.Silence(engine.currentPage, if (remotePlaying) 1 else 0, 0, remotePosition))
    }
}
