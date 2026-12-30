package com.theveloper.pixelplay.data.spotify.mirror

import kotlin.math.abs

/**
 * The rules of "Show what I play on Spotify": a muted Spotify player inside PixlAudio follows what
 * PixlAudio plays, so Spotify records a genuine play while the listener hears PixlAudio's own audio.
 *
 * One state machine. Everything that happens arrives as a [MirrorEvent] through [handle], one at a
 * time; the answer is the list of [MirrorEffect]s the runtime ([SpotifyMirror]) carries out, plus
 * [nextWakeAtMs], the only timer there is. Pure: no Android, no clock, no coroutines.
 *
 * In order of priority:
 *
 * 1. Never audible. A loud element or a page without the guard switches the mirror off for the rest
 *    of the process. Silence that merely can't be confirmed costs the page, which comes back later.
 *    Nothing else is ever permanent.
 * 2. Only this class starts playback: whatever else plays on the silent player is paused.
 * 3. Never fight the listener. When Spotify plays on another device the mirror stands aside at once
 *    and stays there until Spotify itself says that stopped. When the listener picks a song in Spotify,
 *    or presses play there while PixlAudio is paused, that lands on the silent player: the page goes at
 *    once, so that Spotify is theirs, until PixlAudio plays its next song.
 * 4. Not trivially interrupted. A pause or a drop with nothing else playing is undone
 *    quietly, at most [MAX_INTERRUPTIONS] times in [INTERRUPTION_WINDOW_MS]; then it is respected
 *    for the rest of the song.
 * 5. Follow PixlAudio: same song, same position, after a short settle so quick skips send nothing.
 *
 * Late answers can't do harm: pages, starts and checks are numbered, and only the current number counts.
 */
class MirrorEngine(random: () -> Double = Math::random) {

    // ─── The gate ──────────────────────────────────────────────────────────────────────────────

    private var wanted = false
    private var allowed = false
    private var missingPermission = false
    private var grant = Int.MIN_VALUE
    private var suspended = false

    /** Rule 1 was broken: nothing plays again in this process. */
    var switchedOffForGood = false
        private set
    private var unsupported = false
    private var reconnectUntilMs = 0L
    private var notPremiumUntilMs = 0L

    // ─── PixlAudio's own player ────────────────────────────────────────────────────────────────

    private var songId: String? = null
    private var localPlaying = false
    private var localPosMs = 0L
    private var localAtMs = 0L
    private var localDurMs = 0L
    private var localSpeed = 1f
    private var songSinceMs = 0L
    private var stoppedAtMs = 0L
    private var localSeek = false
    /** Starts Spotify refused for this song, or accepted without ever playing it. */
    private var songFailures = 0

    // ─── Song → Spotify URI ────────────────────────────────────────────────────────────────────

    private val resolution = object : LinkedHashMap<String, String>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean = size > MAX_RESOLUTIONS
    }
    private var resolving: String? = null
    private var resolvingSinceMs = 0L
    private var resolveRetryAtMs = 0L
    private val resolveBackoff = MirrorBackoff(5_000L, 120_000L, random)

    // ─── The page ──────────────────────────────────────────────────────────────────────────────

    /** The current page's number, 0 when there is none. */
    private var page = 0
    private var lastPage = 0
    private var deviceId: String? = null
    private var lastDeviceId: String? = null
    private var notReadySinceMs = 0L
    private var pageRetryAtMs = 0L
    private val pageBackoff = MirrorBackoff(2_000L, 300_000L, random)
    private var authTries = 0
    private var uselessSinceMs: Long? = null
    private var uselessLingerMs = 0L
    private var lastPauseAtMs = Long.MIN_VALUE / 2
    private var nextBeatAtMs = 0L
    private var beats = 0
    private val silence = SilenceWatch()

    // ─── What the silent player was asked to play ──────────────────────────────────────────────

    private enum class Phase {
        /** Start is with the Web API. */
        ASKED,
        /** The Web API said yes; the player hasn't confirmed yet. */
        ACCEPTED,
        /** resume() went to the player. */
        RESUMING,
        PLAYING,
        /** Someone paused it, or it lost its song; recovery follows. */
        INTERRUPTED,
        /** Paused with PixlAudio. */
        PAUSED,
        /** Nothing left to play of this song on Spotify (or it can't be played there). */
        DONE
    }

    private class Track(val songId: String, val uri: String, val attempt: Int, var sinceMs: Long) {
        var phase = Phase.ASKED
        /** The copy Spotify plays instead in this market, once seen. */
        var relinkedUri: String? = null
        var posMs = 0L
        var atMs = 0L
        var durMs = 0L
        var reportedAtMs = 0L
        var seekAtMs = Long.MIN_VALUE / 2
        var driftFixes = 0
        var playingSinceMs = 0L
        /** True until the first position check after a start or resume. */
        var fresh = true
        /** Spotify's active player went elsewhere before this start was confirmed. */
        var lost = false
        val isActive: Boolean get() = phase != Phase.PAUSED && phase != Phase.DONE

        fun positionAt(nowMs: Long): Long = posMs + (nowMs - atMs).coerceAtLeast(0L)
        fun nearEnd(nowMs: Long, marginMs: Long): Boolean = durMs > 0L && positionAt(nowMs) >= durMs - marginMs
    }

    private var track: Track? = null
    /** What the player's audio really does, whatever its position says. */
    private val clock = MediaClock()
    private var attempts = 0
    /** The last few URIs this class started, and the copies Spotify played for them. */
    private val ownUris = object : LinkedHashMap<String, Unit>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Unit>?): Boolean = size > 12
    }
    /** URIs of the song before: a late report about it is not somebody interfering. */
    private var previousUris: Set<String> = emptySet()
    private var lastStartAtMs = Long.MIN_VALUE / 2
    private var startRetryAtMs = 0L
    private var rateLimitedUntilMs = 0L
    private val startBackoff = MirrorBackoff(3_000L, 120_000L, random)
    private val interruptions = ArrayDeque<Long>()

    // ─── Standing aside ────────────────────────────────────────────────────────────────────────

    private enum class Yield { NO, ELSEWHERE, THIS_SONG }

    private var yielding = Yield.NO
    /** Spotify itself said it plays elsewhere (rather than the player only having lost its song). */
    private var elsewhereSeen = false
    /** The start that was accepted, never confirmed and lost its song: someone else, or a broken page? */
    private var unconfirmed: Track? = null
    private var quietChecks = 0
    private var busyChecks = 0
    private var checks = 0
    private var checkSentAtMs: Long? = null
    private var lastCheckAtMs = Long.MIN_VALUE / 2
    private var nextCheckAtMs = 0L

    // ─── Output ────────────────────────────────────────────────────────────────────────────────

    private val out = ArrayList<MirrorEffect>()

    /** True while the current song should be playing on Spotify, whether or not it is yet. */
    private var pursuing = false
    private var lastPlayingAtMs = Long.MIN_VALUE / 2
    /** PixlAudio plays a song that Spotify gets, as far as is known. */
    private var following = false

    var state = MirrorState.OFF
        private set

    /** Spotify's own title for the song it plays for us; null when it isn't known, or the player had something else. */
    var title: String? = null
        private set

    /** The last thing worth knowing, for developer mode. */
    var note = "idle"
        private set

    /** When [handle] wants a [MirrorEvent.Tick]; null when only a real event can change anything. */
    var nextWakeAtMs: Long? = null
        private set

    /** Spotify receives the song; short gaps (the next song starting) don't count as stopping. */
    var isSharing = false
        private set

    /** True while the mirror must get CPU time with the screen off. */
    val needsAwake: Boolean get() = pursuing

    /** True while Spotify's active player is ours, playing or paused. */
    val holdsSpotify: Boolean
        get() = page != 0 && when (track?.phase) {
            Phase.ACCEPTED, Phase.RESUMING, Phase.PLAYING, Phase.INTERRUPTED, Phase.PAUSED, Phase.DONE -> true
            Phase.ASKED -> isSharing
            null -> isSharing
        }

    val currentPage: Int get() = page

    /** Where the song of [attempt] should be right now, or null when that attempt is no longer wanted. */
    fun startPosition(attempt: Int, nowMs: Long): Long? =
        if (track?.attempt == attempt && track?.phase == Phase.ASKED) expectedPos(nowMs) else null

    // ─── Events ────────────────────────────────────────────────────────────────────────────────

    fun handle(event: MirrorEvent, nowMs: Long): List<MirrorEffect> {
        out.clear()
        // A timer that slept with the phone: a page that should be long gone goes before anything else is looked at.
        val since = uselessSinceMs
        if (page != 0 && since != null && nowMs - since >= uselessLingerMs) dropPage(nowMs)
        when (event) {
            is MirrorEvent.Gate -> onGate(event)
            is MirrorEvent.Local -> onLocal(event, nowMs)
            is MirrorEvent.Resolved -> {
                if (resolving == event.songId) resolving = null
                resolution[event.songId] = event.uri ?: NO_MATCH
                resolveBackoff.reset()
                resolveRetryAtMs = 0L
                if (event.uri == null) note = "no Spotify match"
            }
            is MirrorEvent.ResolveFailed -> if (resolving == event.songId) {
                resolving = null
                resolveRetryAtMs = nowMs + resolveBackoff.next()
                note = "song lookup failed; will retry"
            }
            is MirrorEvent.PageReady -> if (event.page == page && page != 0) onPageReady(event.deviceId, nowMs)
            is MirrorEvent.PageNotReady -> if (event.page == page && page != 0 && deviceId != null) {
                // Often just a network change: the song may well play on from its buffer. Same page, same
                // song; it is asked where it stands once the player is back.
                deviceId = null
                notReadySinceMs = nowMs
                note = "player offline"
            }
            is MirrorEvent.PageFailed -> if (event.page == page && page != 0) onPageFailed(event, nowMs)
            is MirrorEvent.AuthRefreshed -> if (event.page == page && page != 0) when (event.result) {
                AuthRefresh.OK -> { failPage("sign-in refreshed", nowMs); pageRetryAtMs = nowMs + QUICK_RETRY_MS }
                AuthRefresh.UNREACHABLE -> {
                    // Nobody could be asked: that says nothing about the sign-in.
                    authTries = (authTries - 1).coerceAtLeast(0)
                    failPage("sign-in refresh failed", nowMs)
                }
                AuthRefresh.SIGNED_OUT -> needReconnect(nowMs)
            }
            is MirrorEvent.Remote -> if (event.page == page && page != 0) onRemote(event, nowMs)
            is MirrorEvent.RemoteGone -> if (event.page == page && page != 0) onGone(nowMs)
            is MirrorEvent.Started -> onStarted(event, nowMs)
            is MirrorEvent.Elsewhere -> if (event.check == checks && checkSentAtMs != null) onElsewhere(event.answer, nowMs)
            // Proof of sound counts whichever page it comes from; silence only from the current one.
            is MirrorEvent.Silence -> when {
                event.loud > 0 -> switchOffForGood("a sound was not muted", nowMs)
                event.page == page -> {
                    silence.onReport(event.playing, 0, nowMs)
                    if (event.playing > 0 && event.clockMs != null) onAudioClock(event.clockMs, nowMs)
                }
            }
            MirrorEvent.GuardMissing -> switchOffForGood("silence guard missing", nowMs)
            MirrorEvent.NetworkChanged -> {
                // Whatever failed over the old network deserves a prompt try over the new one.
                val soon = nowMs + NETWORK_SETTLE_MS
                pageRetryAtMs = pageRetryAtMs.coerceAtMost(soon)
                startRetryAtMs = startRetryAtMs.coerceAtMost(soon)
                resolveRetryAtMs = resolveRetryAtMs.coerceAtMost(soon)
            }
            is MirrorEvent.Suspend -> suspended = event.on
            MirrorEvent.Shutdown -> {
                songId = null
                localPlaying = false
                dropPage(nowMs)
                track = null
                stopYielding()
            }
            MirrorEvent.Tick -> Unit
        }
        settle(nowMs)
        return out.toList()
    }

    private fun onGate(event: MirrorEvent.Gate) {
        if (event.grant != grant || (event.wanted && !wanted)) {
            // A new sign-in, or the listener switched it on again: earlier verdicts about the account lapse.
            reconnectUntilMs = 0L
            notPremiumUntilMs = 0L
            unsupported = false
            authTries = 0
        }
        grant = event.grant
        wanted = event.wanted
        allowed = event.allowed
        missingPermission = event.missingPermission
    }

    private fun onLocal(event: MirrorEvent.Local, nowMs: Long) {
        val pos = event.positionMs.coerceAtLeast(0L)
        val expected = expectedPos(nowMs)
        if (event.songId != songId) {
            songSinceMs = nowMs
            localSeek = false
            songFailures = 0
            startBackoff.reset()
            startRetryAtMs = 0L
            // One song's failed lookup says nothing about the next.
            resolveBackoff.reset()
            resolveRetryAtMs = 0L
            when (yielding) {
                Yield.THIS_SONG -> stopYielding()
                // Ask sooner than planned, but not on every skip.
                Yield.ELSEWHERE -> nextCheckAtMs =
                    nextCheckAtMs.coerceAtMost(maxOf(nowMs + START_DELAY_MS, lastCheckAtMs + CHECK_GAP_MS))
                Yield.NO -> Unit
            }
        } else if (songId != null) {
            val restarted = pos < LOOP_START_MS && localDurMs > 0L && expected >= localDurMs - LOOP_END_MS
            if (restarted) {
                // Repeat-one came round: a new play of the same song, on Spotify too.
                retireTrack()
                songFailures = 0
                if (yielding == Yield.THIS_SONG) stopYielding()
            } else if (abs(pos - expected) > SEEK_DETECT_MS) {
                localSeek = true
                val t = track
                if (t?.phase == Phase.DONE && songFailures < MAX_SONG_FAILURES && t.durMs > 0L && pos < t.durMs - LOOP_END_MS) {
                    retireTrack()
                }
            }
        }
        if (localPlaying && !event.playing) stoppedAtMs = nowMs
        songId = event.songId
        localPlaying = event.playing && event.songId != null
        localPosMs = pos
        localAtMs = nowMs
        localDurMs = event.durationMs.coerceAtLeast(0L)
        localSpeed = event.speed.takeIf { it > 0f } ?: 1f
    }

    private fun onPageReady(id: String, nowMs: Long) {
        val sameDevice = id == lastDeviceId
        deviceId = id
        lastDeviceId = id
        note = "ready"
        val t = track ?: return
        if (t.phase == Phase.DONE) return
        if (sameDevice) {
            t.reportedAtMs = nowMs
            clock.restart(nowMs)
            out += MirrorEffect.Beat(page, poll = true)
        } else {
            retireTrack()
        }
    }

    private fun onPageFailed(event: MirrorEvent.PageFailed, nowMs: Long) {
        when (event.failure) {
            PageFailure.BROKEN -> failPage(event.note.ifBlank { "player page failed" }, nowMs)
            PageFailure.UNSUPPORTED -> { unsupported = true; note = "WebView unsupported"; dropPage(nowMs) }
            PageFailure.ACCOUNT -> { notPremiumUntilMs = nowMs + VERDICT_MS; note = "not Premium"; dropPage(nowMs) }
            PageFailure.AUTH -> if (missingPermission || authTries >= MAX_AUTH_TRIES) {
                needReconnect(nowMs)
            } else {
                authTries++
                deviceId = null
                notReadySinceMs = nowMs
                note = "refreshing sign-in"
                out += MirrorEffect.RefreshAuth(page)
            }
        }
    }

    private fun onRemote(event: MirrorEvent.Remote, nowMs: Long) {
        if (event.paused) silence.onRemoteStopped() else silence.onRemotePlaying(nowMs)
        val t = track
        if (event.paused) {
            if (t != null) onRemotePaused(t, event, nowMs)
            return
        }
        // The player runs although nothing should.
        if (t == null || t.phase == Phase.PAUSED || t.phase == Phase.DONE) {
            // A pause crossed this report on its way (Spotify's own next song, too), or a start did that nobody wants any more.
            val late = nowMs - lastPauseAtMs < OWN_REPORT_MS
            val leftover = t == null && (event.uri == null || event.uri in ownUris)
            // Not pausePlayer(): being late has an end.
            if (late || leftover) out += MirrorEffect.Pause(page) else leaveToListener(nowMs)
            return
        }
        val matches = isSong(t, event)
        when {
            event.uri == null -> Unit
            // Until the Web API answered, any report is about whatever came before.
            t.phase == Phase.ASKED -> Unit
            matches -> onPlaying(t, event, nowMs)
            event.uri in previousUris -> Unit
            // Relinked, and Spotify didn't say from what.
            t.phase == Phase.ACCEPTED && event.linkedUri == null -> onPlaying(t, event, nowMs)
            t.nearEnd(nowMs, SPOTIFY_END_MS) -> finish(t, nowMs) // The song ended there; Spotify's own autoplay went on.
            else -> leaveToListener(nowMs)
        }
    }

    private fun isSong(t: Track, event: MirrorEvent.Remote): Boolean =
        event.uri != null && (event.uri == t.uri || event.linkedUri == t.uri || event.uri == t.relinkedUri)

    /** Rule 3: somebody uses Spotify, and it chose the silent player to play on. Without that player it plays where they are. */
    private fun leaveToListener(nowMs: Long) {
        pausePlayer(nowMs)
        dropPage(nowMs)
        track = null
        if (localPlaying) yieldThisSong("the listener uses Spotify; waiting for the next song") else note = "the listener uses Spotify"
    }

    private fun pausePlayer(nowMs: Long) {
        lastPauseAtMs = nowMs
        out += MirrorEffect.Pause(page)
    }

    /** The audio's own clock: whether it moves at all ([keepPlaying]), and what a stall cost, which the player doesn't tell. */
    private fun onAudioClock(clockMs: Long, nowMs: Long) {
        val movedBefore = clock.movedAtMs
        clock.onReport(clockMs, nowMs)
        val t = track ?: return
        val movesAgain = clock.movedAtMs == nowMs && clock.movedAtMs != movedBefore
        if (t.phase == Phase.PLAYING && localPlaying && !localSeek && movesAgain &&
            clock.lostMs >= DRIFT_MS && nowMs - t.seekAtMs >= SEEK_COOLDOWN_MS && t.driftFixes < MAX_DRIFT_FIXES
        ) {
            t.driftFixes++
            localSeek = true
        }
    }

    private fun onPlaying(t: Track, event: MirrorEvent.Remote, nowMs: Long) {
        if (event.uri != t.uri) {
            t.relinkedUri = event.uri
            event.uri?.let { ownUris[it] = Unit }
        }
        event.title?.let { title = it }
        if (t.phase != Phase.PLAYING) {
            if (t.phase == Phase.ACCEPTED || t.phase == Phase.RESUMING) {
                t.playingSinceMs = nowMs
            }
            clock.restart(nowMs)
            t.phase = Phase.PLAYING
            t.sinceMs = nowMs
            startBackoff.reset()
            // The proof of silence starts over with every start.
            silence.onRemoteStopped()
            silence.onRemotePlaying(nowMs)
            note = "playing"
        }
        t.posMs = event.positionMs.coerceAtLeast(0L)
        t.atMs = nowMs
        t.reportedAtMs = nowMs
        if (event.durationMs > 0L) t.durMs = event.durationMs

        val tolerance = if (localSpeed == 1f) DRIFT_MS else DRIFT_OTHER_SPEED_MS
        if (!localPlaying || localSeek) return
        if (abs(t.posMs - expectedPos(nowMs)) <= tolerance) {
            if (clock.lostMs < DRIFT_MS) t.driftFixes = 0
            t.fresh = false
        } else if ((t.fresh || nowMs - t.seekAtMs >= SEEK_COOLDOWN_MS) && t.driftFixes < MAX_DRIFT_FIXES) {
            t.driftFixes++
            t.fresh = false
            localSeek = true // Same correction as a seek of the listener's.
        }
    }

    private fun onRemotePaused(t: Track, event: MirrorEvent.Remote, nowMs: Long) {
        t.reportedAtMs = nowMs
        if (t.phase != Phase.PLAYING) return
        if (event.uri != null && event.uri in previousUris && event.uri != t.uri) return
        val ended = t.nearEnd(nowMs, SPOTIFY_END_MS) &&
            (event.positionMs <= LOOP_START_MS || event.positionMs >= t.durMs - SPOTIFY_END_MS)
        if (ended) {
            finish(t, nowMs)
        } else {
            t.phase = Phase.INTERRUPTED
            t.sinceMs = nowMs
        }
    }

    private fun onGone(nowMs: Long) {
        silence.onRemoteStopped()
        val t = track ?: return
        t.reportedAtMs = nowMs
        when (t.phase) {
            Phase.ASKED, Phase.DONE -> Unit
            Phase.ACCEPTED -> t.lost = true
            // Not the active player any more: only a new start brings the song back.
            Phase.PAUSED, Phase.RESUMING -> retireTrack()
            Phase.PLAYING, Phase.INTERRUPTED -> if (t.nearEnd(nowMs, SPOTIFY_END_MS)) {
                finish(t, nowMs)
            } else {
                // Rule 3. Hands off first; Spotify is then asked whether someone really plays elsewhere.
                retireTrack()
                yieldElsewhere(seen = false, firstCheckAtMs = nowMs + RECOVER_DELAY_MS)
            }
        }
    }

    private fun onStarted(event: MirrorEvent.Started, nowMs: Long) {
        val t = track
        if (t == null || t.attempt != event.attempt || t.phase != Phase.ASKED) {
            // An answer to an old attempt. If it did start something nobody wants now, stop it.
            if (event.outcome == StartOutcome.Accepted && page != 0 && (t == null || t.phase == Phase.PAUSED || t.phase == Phase.DONE)) {
                pausePlayer(nowMs)
            }
            return
        }
        when (val outcome = event.outcome) {
            StartOutcome.Accepted -> {
                t.phase = Phase.ACCEPTED
                t.sinceMs = nowMs
                t.reportedAtMs = nowMs
                nextBeatAtMs = nowMs + FIRST_BEAT_MS
                beats = 0
            }
            StartOutcome.BusyElsewhere -> {
                track = null
                yieldElsewhere(seen = true, firstCheckAtMs = nowMs + CHECK_MS)
            }
            StartOutcome.PlayerLost -> failPage("Spotify lost the player", nowMs)
            is StartOutcome.RateLimited -> {
                track = null
                rateLimitedUntilMs = nowMs + outcome.retryAfterMs.coerceAtLeast(1_000L) + startBackoff.next() / 4
                note = "Spotify is busy; waiting"
            }
            is StartOutcome.Failed -> {
                track = null
                startRetryAtMs = nowMs + startBackoff.next()
                note = "start failed; will retry"
                if (outcome.songAtFault) songFailed(t, nowMs)
            }
            StartOutcome.NeedsReconnect -> needReconnect(nowMs)
            StartOutcome.NotPremium -> { notPremiumUntilMs = nowMs + VERDICT_MS; note = "not Premium"; dropPage(nowMs) }
        }
    }

    private fun onElsewhere(answer: ElsewhereAnswer, nowMs: Long) {
        checkSentAtMs = null
        lastCheckAtMs = nowMs
        if (yielding != Yield.ELSEWHERE) return
        when (answer) {
            ElsewhereAnswer.PLAYING -> {
                elsewhereSeen = true
                quietChecks = 0
                busyChecks++
                nextCheckAtMs = nowMs + (CHECK_MS * busyChecks).coerceAtMost(CHECK_MAX_MS)
                note = "Spotify plays elsewhere"
            }
            ElsewhereAnswer.UNKNOWN -> nextCheckAtMs = nowMs + CHECK_MS
            ElsewhereAnswer.NOTHING -> {
                quietChecks++
                when {
                    // Nobody took over, the player only lost its song: carry on, within the limit.
                    !elsewhereSeen -> {
                        val start = unconfirmed
                        stopYielding()
                        if (start != null) {
                            failPage("start not confirmed", nowMs)
                            if (start.songId == songId) songFailed(start, nowMs)
                        } else if (!spendInterruption(nowMs)) {
                            yieldThisSong()
                        }
                    }
                    // Twice in a row, so the gap between two songs isn't taken for the end.
                    quietChecks >= 2 -> { stopYielding(); note = "Spotify is free again" }
                    else -> nextCheckAtMs = nowMs + CHECK_AGAIN_MS
                }
            }
        }
    }

    // ─── Steps ─────────────────────────────────────────────────────────────────────────────────

    private fun retireTrack() {
        track?.let { previousUris = setOfNotNull(it.uri, it.relinkedUri) }
        track = null
    }

    /** Spotify has nothing left of this song: rest until PixlAudio moves on. */
    private fun finish(t: Track, nowMs: Long) {
        pausePlayer(nowMs)
        silence.onRemoteStopped()
        t.phase = Phase.DONE
        t.sinceMs = nowMs
    }

    private fun songFailed(t: Track, nowMs: Long) {
        if (++songFailures < MAX_SONG_FAILURES) return
        note = "this song does not play on Spotify"
        t.phase = Phase.DONE
        t.sinceMs = nowMs
        track = t
    }

    /** Stops the silent player if it plays or is about to. */
    private fun halt(nowMs: Long) {
        val t = track ?: return
        when (t.phase) {
            Phase.PAUSED, Phase.DONE -> return
            // Never got going, so there is nothing to resume later.
            Phase.ASKED, Phase.ACCEPTED -> retireTrack()
            Phase.RESUMING, Phase.PLAYING, Phase.INTERRUPTED -> { t.phase = Phase.PAUSED; t.sinceMs = nowMs }
        }
        silence.onRemoteStopped()
        if (page != 0) pausePlayer(nowMs)
    }

    private fun dropPage(nowMs: Long) {
        if (page != 0) {
            if (track?.isActive == true && MirrorEffect.Pause(page) !in out) pausePlayer(nowMs)
            out += MirrorEffect.StopPage(page)
        }
        page = 0
        title = null
        deviceId = null
        uselessSinceMs = null
        silence.onRemoteStopped()
        if (track?.phase != Phase.DONE) retireTrack()
    }

    private fun failPage(reason: String, nowMs: Long) {
        note = reason
        dropPage(nowMs)
        pageRetryAtMs = nowMs + pageBackoff.next()
    }

    private fun switchOffForGood(reason: String, nowMs: Long) {
        if (switchedOffForGood) return
        switchedOffForGood = true
        note = "switched off: $reason"
        dropPage(nowMs)
    }

    private fun needReconnect(nowMs: Long) {
        reconnectUntilMs = nowMs + VERDICT_MS
        note = "reconnect required"
        dropPage(nowMs)
    }

    private fun yieldElsewhere(seen: Boolean, firstCheckAtMs: Long) {
        yielding = Yield.ELSEWHERE
        elsewhereSeen = seen
        quietChecks = 0
        busyChecks = 0
        checkSentAtMs = null
        unconfirmed = null
        nextCheckAtMs = firstCheckAtMs
        note = if (seen) "Spotify plays elsewhere" else "the player lost its song"
    }

    private fun yieldThisSong(reason: String = "interrupted too often; waiting for the next song") {
        yielding = Yield.THIS_SONG
        note = reason
    }

    private fun stopYielding() {
        yielding = Yield.NO
        checkSentAtMs = null
        unconfirmed = null
    }

    /** One quiet recovery; false when there were too many lately. */
    private fun spendInterruption(nowMs: Long): Boolean {
        while (interruptions.isNotEmpty() && nowMs - interruptions.first() > INTERRUPTION_WINDOW_MS) interruptions.removeFirst()
        if (interruptions.size >= MAX_INTERRUPTIONS) return false
        interruptions.addLast(nowMs)
        return true
    }

    private fun expectedPos(nowMs: Long): Long =
        if (localPlaying) localPosMs + ((nowMs - localAtMs).coerceAtLeast(0L) * localSpeed).toLong() else localPosMs

    // ─── Where to go from here ─────────────────────────────────────────────────────────────────

    private fun wake(atMs: Long) {
        nextWakeAtMs = minOf(nextWakeAtMs ?: Long.MAX_VALUE, atMs)
    }

    /** True once [atMs] has come; otherwise sees to it that the engine is asked again then. */
    private fun due(atMs: Long, nowMs: Long): Boolean {
        if (nowMs >= atMs) return true
        wake(atMs)
        return false
    }

    private fun settle(nowMs: Long) {
        nextWakeAtMs = null
        pursuing = false
        following = false
        pursue(nowMs)
        if (track?.phase == Phase.PLAYING) lastPlayingAtMs = nowMs
        isSharing = track?.phase == Phase.PLAYING || (following && nowMs - lastPlayingAtMs < SHARING_LINGER_MS)
        if (isSharing && track?.phase != Phase.PLAYING) wake(lastPlayingAtMs + SHARING_LINGER_MS)
        state = currentState(nowMs)
    }

    /** One step towards what should be happening. Runs after every event; every branch either acts or sets a wake-up. */
    private fun pursue(nowMs: Long) {
        val needsReconnect = missingPermission || !due(reconnectUntilMs, nowMs)
        if (!wanted || suspended || switchedOffForGood || unsupported || !due(notPremiumUntilMs, nowMs) || needsReconnect) {
            dropPage(nowMs)
            if (!wanted) { track = null; stopYielding() }
            return
        }
        val song = songId
        if (track != null && track?.songId != song) {
            halt(nowMs)
            retireTrack()
        }
        if (!allowed) { halt(nowMs); keepPageFor(NOT_ALLOWED_LINGER_MS, nowMs); return }
        if (song == null) { keepPageFor(IDLE_LINGER_MS, nowMs); return }
        if (!localPlaying) {
            // A seek or a short stall looks like a pause for a moment: don't pass that on.
            if (track?.isActive == true && !due(stoppedAtMs + PAUSE_SETTLE_MS, nowMs)) return
            halt(nowMs)
            keepPageFor(IDLE_LINGER_MS, nowMs)
            return
        }

        val uri = resolution[song]
        following = uri != NO_MATCH && yielding == Yield.NO
        if (uri == null) { resolve(song, nowMs); keepPageFor(IDLE_LINGER_MS, nowMs); return }
        if (uri == NO_MATCH || track?.phase == Phase.DONE) { keepPageFor(IDLE_LINGER_MS, nowMs); return }

        if (yielding != Yield.NO) {
            halt(nowMs)
            if (yielding == Yield.ELSEWHERE) watchElsewhere(nowMs)
            keepPageFor(IDLE_LINGER_MS, nowMs)
            return
        }

        pursuing = true
        uselessSinceMs = null
        if (page == 0) {
            if (!due(pageRetryAtMs, nowMs)) return
            page = ++lastPage
            deviceId = null
            notReadySinceMs = nowMs
            note = "starting player"
            out += MirrorEffect.StartPage(page)
            wake(nowMs + READY_TIMEOUT_MS)
            return
        }
        val device = deviceId
        if (device == null) {
            if (track?.phase == Phase.PLAYING) {
                // Offline for a moment, playing on from its buffer: still only as long as it is provably silent.
                if (silence.check(nowMs)) failPage("silence not confirmed", nowMs) else beat(nowMs)
            }
            if (page == 0) {
                wake(pageRetryAtMs)
            } else if (due(notReadySinceMs + READY_TIMEOUT_MS, nowMs)) {
                failPage("player not ready in time", nowMs)
                wake(pageRetryAtMs)
            }
            return
        }
        follow(song, uri, device, nowMs)
        if (track?.phase == Phase.DONE) {
            pursuing = false
            keepPageFor(IDLE_LINGER_MS, nowMs)
        } else if (page == 0) {
            wake(pageRetryAtMs)
        }
    }

    private fun resolve(song: String, nowMs: Long) {
        if (resolving == song && !due(resolvingSinceMs + RESOLVE_TIMEOUT_MS, nowMs)) return
        if (!due(songSinceMs + RESOLVE_DELAY_MS, nowMs)) return
        if (!due(resolveRetryAtMs, nowMs)) return
        resolving = song
        resolvingSinceMs = nowMs
        out += MirrorEffect.Resolve(song)
        wake(nowMs + RESOLVE_TIMEOUT_MS)
    }

    /** The page has nothing to do: it stays a while (the next song comes at once), then goes. */
    private fun keepPageFor(lingerMs: Long, nowMs: Long) {
        if (page == 0) return
        uselessLingerMs = lingerMs
        val since = uselessSinceMs ?: nowMs.also { uselessSinceMs = it }
        if (due(since + lingerMs, nowMs)) {
            dropPage(nowMs)
            note = "resting"
        }
    }

    private fun watchElsewhere(nowMs: Long) {
        val sent = checkSentAtMs
        if (sent != null && !due(sent + CHECK_TIMEOUT_MS, nowMs)) return
        if (!due(nextCheckAtMs, nowMs)) return
        checkSentAtMs = nowMs
        lastCheckAtMs = nowMs
        out += MirrorEffect.CheckElsewhere(++checks)
        wake(nowMs + CHECK_TIMEOUT_MS)
    }

    /** The page is up and the song should play: start it, resume it, or see that it keeps going. */
    private fun follow(song: String, uri: String, device: String, nowMs: Long) {
        val t = track
        if (t == null) { start(song, uri, device, nowMs); return }
        when (t.phase) {
            Phase.ASKED -> if (due(t.sinceMs + START_TIMEOUT_MS, nowMs)) {
                retireTrack()
                startRetryAtMs = nowMs + startBackoff.next()
                wake(startRetryAtMs)
            }
            Phase.ACCEPTED -> {
                if (!due(t.sinceMs + CONFIRM_TIMEOUT_MS, nowMs)) {
                    beat(nowMs)
                } else if (t.lost) {
                    // The listener was quicker and started Spotify somewhere else.
                    retireTrack()
                    pursuing = false
                    following = false
                    yieldElsewhere(seen = false, firstCheckAtMs = nowMs)
                    unconfirmed = t
                    watchElsewhere(nowMs)
                } else {
                    failPage("start not confirmed", nowMs)
                    songFailed(t, nowMs)
                }
            }
            Phase.RESUMING -> if (due(t.sinceMs + RESUME_TIMEOUT_MS, nowMs)) {
                retireTrack()
                start(song, uri, device, nowMs)
            }
            Phase.INTERRUPTED -> if (due(t.sinceMs + RECOVER_DELAY_MS, nowMs)) {
                // Still Spotify's active player, only paused: nothing else plays, so carry on (rule 4).
                if (spendInterruption(nowMs)) {
                    resume(t, nowMs)
                } else {
                    yieldThisSong()
                    pursuing = false
                    following = false
                    halt(nowMs)
                    keepPageFor(IDLE_LINGER_MS, nowMs)
                }
            }
            Phase.PAUSED -> resume(t, nowMs)
            Phase.PLAYING -> keepPlaying(t, nowMs)
            Phase.DONE -> Unit
        }
    }

    private fun start(song: String, uri: String, device: String, nowMs: Long) {
        if (!due(maxOf(songSinceMs + START_DELAY_MS, lastStartAtMs + START_GAP_MS), nowMs)) return
        if (!due(maxOf(startRetryAtMs, rateLimitedUntilMs), nowMs)) return
        track = Track(song, uri, ++attempts, nowMs)
        ownUris[uri] = Unit
        lastStartAtMs = nowMs
        localSeek = false
        out += MirrorEffect.Start(attempts, device, uri)
        wake(nowMs + START_TIMEOUT_MS)
    }

    private fun resume(t: Track, nowMs: Long) {
        val pos = expectedPos(nowMs)
        if (t.durMs > 0L && pos >= t.durMs - END_MS) { finish(t, nowMs); return }
        t.phase = Phase.RESUMING
        t.sinceMs = nowMs
        t.fresh = true
        t.posMs = pos
        t.atMs = nowMs
        t.seekAtMs = nowMs
        localSeek = false
        nextBeatAtMs = nowMs + BEAT_MS
        out += MirrorEffect.Resume(page, pos)
        wake(nowMs + RESUME_TIMEOUT_MS)
    }

    private fun keepPlaying(t: Track, nowMs: Long) {
        val expected = expectedPos(nowMs)
        when {
            // Rule 1: silence nobody confirms is not silence.
            silence.check(nowMs) -> { failPage("silence not confirmed", nowMs); return }
            nowMs - t.reportedAtMs >= REPORT_TIMEOUT_MS -> { failPage("player stopped answering", nowMs); return }
            nowMs - clock.movedAtMs >= STALL_TIMEOUT_MS -> { failPage("player stuck", nowMs); return }
            // Spotify's version is shorter than PixlAudio's.
            t.durMs > 0L && expected >= t.durMs - END_MS -> { finish(t, nowMs); return }
        }
        if (nowMs - t.playingSinceMs >= STABLE_MS) {
            pageBackoff.reset()
            authTries = 0
            songFailures = 0
        }
        if (localSeek && due(t.seekAtMs + SEEK_GAP_MS, nowMs)) {
            localSeek = false
            t.seekAtMs = nowMs
            t.posMs = expected
            t.atMs = nowMs
            clock.forgiveLoss()
            out += MirrorEffect.Seek(page, expected)
        }
        if (t.durMs > 0L) wake(nowMs + ((t.durMs - END_MS - expected) / localSpeed).toLong().coerceAtLeast(MIN_WAKE_MS))
        beat(nowMs)
    }

    /** Silence reports every [BEAT_MS]; the position every second time, and always until a start is confirmed. */
    private fun beat(nowMs: Long) {
        if (due(nextBeatAtMs, nowMs)) {
            out += MirrorEffect.Beat(page, poll = beats % 2 == 0 || track?.phase == Phase.ACCEPTED)
            beats++
            nextBeatAtMs = nowMs + BEAT_MS
            wake(nextBeatAtMs)
        }
    }

    private fun currentState(nowMs: Long): MirrorState = when {
        !wanted -> MirrorState.OFF
        switchedOffForGood || unsupported || nowMs < notPremiumUntilMs -> MirrorState.UNAVAILABLE
        missingPermission || nowMs < reconnectUntilMs -> MirrorState.NEEDS_RECONNECT
        !pursuing -> when {
            suspended || !allowed -> MirrorState.READY
            yielding != Yield.NO && localPlaying -> MirrorState.YIELDED
            track?.phase == Phase.PLAYING -> MirrorState.PLAYING // The moment before a pause is passed on.
            track?.phase == Phase.PAUSED -> MirrorState.PAUSED
            else -> MirrorState.READY
        }
        track?.phase == Phase.PLAYING -> MirrorState.PLAYING
        track?.phase == Phase.INTERRUPTED || nowMs < pageRetryAtMs || nowMs < startRetryAtMs || nowMs < rateLimitedUntilMs ->
            MirrorState.RECOVERING
        else -> MirrorState.STARTING
    }

    companion object {
        /** How long a song plays before Spotify hears of it: quick skips send nothing. */
        const val START_DELAY_MS = 2_500L
        const val START_GAP_MS = 4_000L
        const val RESOLVE_DELAY_MS = 800L
        const val MIN_WAKE_MS = 250L
        const val PAUSE_SETTLE_MS = 700L
        const val START_TIMEOUT_MS = 40_000L
        const val CONFIRM_TIMEOUT_MS = 15_000L
        const val RESUME_TIMEOUT_MS = 8_000L
        const val RESOLVE_TIMEOUT_MS = 45_000L
        const val READY_TIMEOUT_MS = 25_000L
        const val REPORT_TIMEOUT_MS = 35_000L
        const val STALL_TIMEOUT_MS = 30_000L
        /** Playing this long means the page is healthy: earlier failures are forgotten. */
        const val STABLE_MS = 60_000L
        const val BEAT_MS = 5_000L
        const val FIRST_BEAT_MS = 1_500L
        /**
         * The page stays this long after a pause (a warm page resumes at once), then goes. Not longer: while it is there,
         * Spotify plays on it whatever the listener starts in the Spotify app.
         */
        const val IDLE_LINGER_MS = 25_000L
        /** A report that the player runs, this soon after it was paused, is only late. */
        const val OWN_REPORT_MS = 2_500L
        const val NOT_ALLOWED_LINGER_MS = 15_000L
        /** "Shared to Spotify" survives gaps up to this long (the next song starting). */
        const val SHARING_LINGER_MS = 15_000L

        /** A local position this far from where it should be is a seek. */
        const val SEEK_DETECT_MS = 2_500L
        const val SEEK_GAP_MS = 1_000L
        const val SEEK_COOLDOWN_MS = 10_000L
        const val DRIFT_MS = 4_000L
        /** Spotify always plays at normal speed: at another one, only large gaps are worth a jump. */
        const val DRIFT_OTHER_SPEED_MS = 20_000L
        const val MAX_DRIFT_FIXES = 4

        const val END_MS = 1_500L
        const val SPOTIFY_END_MS = 5_000L
        const val LOOP_START_MS = 3_000L
        const val LOOP_END_MS = 8_000L

        const val RECOVER_DELAY_MS = 1_500L
        const val MAX_INTERRUPTIONS = 4
        const val INTERRUPTION_WINDOW_MS = 600_000L
        const val MAX_SONG_FAILURES = 3
        const val MAX_AUTH_TRIES = 2
        const val QUICK_RETRY_MS = 1_000L
        const val NETWORK_SETTLE_MS = 2_000L
        /** A verdict about the account is questioned again after this, or at once on a new sign-in. */
        const val VERDICT_MS = 1_800_000L

        const val CHECK_MS = 20_000L
        const val CHECK_MAX_MS = 60_000L
        const val CHECK_AGAIN_MS = 15_000L
        const val CHECK_GAP_MS = 10_000L
        const val CHECK_TIMEOUT_MS = 45_000L

        private const val MAX_RESOLUTIONS = 64
        private const val NO_MATCH = "\u0000none"
    }
}
