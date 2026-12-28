package com.theveloper.pixelplay.listenparty

/** What the guest's player is doing at the moment it is asked. */
data class PlayerSnapshot(
    /** The audio the player is on; null when it holds nothing. */
    val key: String?,
    /** The audio it goes on to by itself when [key] ends. */
    val nextKey: String?,
    /** It has enough of [key] to start at once. */
    val ready: Boolean,
    /** Sound is moving (not merely asked to). */
    val playing: Boolean,
    val posUs: Long,
    /** [key] could not be played. */
    val failed: Boolean,
)

/** On this phone's clock: at [atUs] the player should be at [posUs], moving at [ratePpm]. */
data class LocalLine(val posUs: Long, val atUs: Long, val ratePpm: Long) {
    fun posAt(localUs: Long): Long = posUs + (localUs - atUs) * ratePpm / PartyTimeline.NORMAL_PPM
}

/** What the guest's player must do now. */
sealed class PlayerCommand {
    /** Get this audio ready around [posUs], silent and paused. */
    data class Load(val key: String, val posUs: Long) : PlayerCommand()

    /** Be on [line] as soon as possible: a player that has to stop for it jumps ahead a little and starts when the line gets there. */
    data class Start(val key: String, val line: LocalLine) : PlayerCommand()

    data class Pause(val key: String, val posUs: Long) : PlayerCommand()

    /** A small change of speed that walks the last few milliseconds off without a jump. */
    data class Rate(val ratePpm: Long) : PlayerCommand()

    /** Silent while it finds its place, so nobody hears a second copy of the song running late. */
    data class Audible(val on: Boolean) : PlayerCommand()
}

/** Why the music was put in a new place; for the details a listener can send. */
enum class StartReason(val wire: String) {
    /** The first time on this song, or after a pause. */
    PLACE("place"),

    /** The host moved to another place in the song. */
    SEEK("seek"),

    /** Too far from the host to walk back. */
    DRIFT("drift"),

    /** It was told to play and nothing was heard. */
    SILENT("silent"),
}

/** Something the controller did, for the details a listener can send: what, when, and the difference it saw. */
data class SyncNote(val atUs: Long, val what: String, val driftUs: Long)

/**
 * Keeps a guest on the host's line. Called about ten times a second with a fresh [PlayerSnapshot].
 *
 * The music comes first: once it is heard it is not muted or stopped for a small difference. Up to [Tuning.jumpUs] is walked
 * off by playing a little faster or slower, one steady change of speed at a time; only more than that is a jump, and each
 * jump makes the next one wait longer. A player's own word about its position is not believed right after a start, when it is
 * often wrong, but only once two looks at it agree.
 *
 * @param seamless the player can change place and speed without a break in the sound, so small differences are worth correcting
 */
class SyncController(seamless: Boolean = false) {
    /** What a correction costs decides when one is worth it. */
    private class Tuning(
        /** After sound begins, before its position means anything. */
        val settleUs: Long,
        val jumpUs: Long,
        val trimFromUs: Long,
        val trimDoneUs: Long,
        val maxTrimPpm: Long,
        val firstWaitUs: Long,
    )

    private val tuning = if (seamless) Tuning(200_000, 60_000, 8_000, 2_000, 10_000, 1_000_000)
    else Tuning(700_000, 90_000, 15_000, 5_000, 12_000, 4_000_000)
    private val learns = !seamless

    private var loadingKey: String? = null
    private var loadedAtUs = 0L
    private var failures = 0
    private var startedAtUs = 0L
    private var started = false
    private var measuredSinceStart = false
    private var pausedSeq = -1L
    private var pausedAtUs = 0L
    private var ratePpm = 0L

    /** Since when sound is moving; null while it is not. */
    private var soundSinceUs: Long? = null
    private var silentSinceUs = 0L

    /** It ran dry (or was interrupted) in the middle: where it goes on is no fault of a correction. */
    private var ranDry = false
    private var silentTries = 0

    private var audible = true
    private var mutedAtUs = 0L

    /** The last start that was measured landed close enough: the next one may be heard from its first beat. */
    private var trusted = false

    /** No jump before this moment, and how long the one after the next has to wait. */
    private var calmUntilUs = 0L
    private var waitUs = tuning.firstWaitUs
    private var syncedSinceUs: Long? = null

    private var trimPpm = 0L
    private var lastMiddleUs: Long? = null
    private var lastLine: PartyTimeline? = null
    private var lastNudgeUs = 0L
    private val drifts = ArrayList<Long>()
    private val said = ArrayDeque<SyncNote>()

    /** What starts of this phone's player need to be ahead by; learned. */
    var startCompensationUs = 0L
        private set

    /** The last median difference, positive when this phone is ahead; null while it finds its place. */
    var driftUs: Long? = null
        private set

    var status: GuestStatus = GuestStatus.LOADING
        private set

    /** Starts so far, the first one of each song included. */
    var starts = 0
        private set

    /** How often the sound stopped by itself. */
    var gaps = 0
        private set

    /** The last [MAX_NOTES] things it did, oldest first. */
    val notes: List<SyncNote> get() = said.toList()

    /** Another party: like [reset], and what was counted and noted is of the party before. */
    fun newParty() {
        reset()
        starts = 0
        gaps = 0
        said.clear()
    }

    /** The player goes on after it was put aside. What was learned about this phone's starts is kept. */
    fun reset() {
        loadingKey = null
        failures = 0
        forget()
        pausedSeq = -1
        audible = true
        ratePpm = 0
        lastLine = null
        calmUntilUs = 0
        waitUs = tuning.firstWaitUs
        status = GuestStatus.LOADING
    }

    /**
     * @param offsetUs the host's clock minus this phone's ([ClockSync.offsetUs])
     * @param durationMs the current track's length, 0 when unknown
     * @param nudgeUs the listener's own correction: positive plays earlier
     */
    fun tick(
        nowUs: Long,
        offsetUs: Long?,
        timeline: PartyTimeline?,
        durationMs: Long,
        nudgeUs: Long,
        player: PlayerSnapshot,
    ): List<PlayerCommand> {
        val out = ArrayList<PlayerCommand>(3)
        if (offsetUs == null || timeline == null) {
            forget()
            status = GuestStatus.LOADING
            if (player.playing && player.key != null) out.add(PlayerCommand.Pause(player.key, player.posUs))
            return out
        }
        val hostUs = nowUs + offsetUs
        val expected = timeline.posAt(hostUs)
        val target = maxOf(expected + nudgeUs, 0L)
        val key = timeline.key
        val before = lastLine
        lastLine = timeline

        if (player.key != key) {
            // The song ran out here a moment before the host's word about the next one arrived: right where it should be.
            val wentOnByItself = loadingKey != null && loadingKey != player.key && player.key != null &&
                timeline.playing && durationMs > 0 && expected >= durationMs * 1_000 - EARLY_END_US &&
                expected <= durationMs * 1_000 + LATE_END_US
            if (wentOnByItself) return out
            if (player.nextKey == key && (loadingKey != key || nowUs - loadedAtUs <= SWITCH_US)) {
                if (loadingKey != key) {
                    loadingKey = key
                    loadedAtUs = nowUs
                    failures = 0
                    forget()
                } else if (started || !timeline.playing) {
                    // Told to move on to the queued song already; the player has not got there yet.
                    return out
                }
            } else {
                forget()
                status = GuestStatus.LOADING
                if (loadingKey != key) failures = 0
                if (loadingKey != key || player.nextKey == key || nowUs - loadedAtUs > RELOAD_US) out.add(load(key, target, nowUs))
                return out
            }
        } else {
            if (loadingKey != key) {
                // It went on to this one by itself: keep playing, measure afresh.
                loadingKey = key
                failures = 0
                forget()
                started = player.playing
                startedAtUs = nowUs
                measuredSinceStart = true
            }
            if (player.failed) {
                forget()
                if (failures >= MAX_FAILURES) {
                    status = GuestStatus.CANNOT_PLAY
                } else {
                    status = GuestStatus.LOADING
                    if (nowUs - loadedAtUs > RETRY_US) {
                        failures++
                        out.add(load(key, target, nowUs))
                    }
                }
                return out
            }
        }

        if (!timeline.playing) {
            forget()
            status = if (player.ready || player.nextKey == key) GuestStatus.PAUSED else GuestStatus.LOADING
            val again = player.playing && nowUs - pausedAtUs > PAUSE_AGAIN_US
            if (pausedSeq != timeline.seq || again) {
                val away = player.posUs - timeline.posUs
                if (player.playing || player.key != key || away > PAUSED_AWAY_US || away < -PAUSED_AWAY_US) {
                    out.add(PlayerCommand.Pause(key, timeline.posUs))
                }
                pausedSeq = timeline.seq
                pausedAtUs = nowUs
            }
            return out
        }
        pausedSeq = -1

        // Past the end: nothing to play until the host says what comes next.
        if (durationMs > 0 && expected >= durationMs * 1_000 && player.key == key) return out

        if (nudgeUs != lastNudgeUs) {
            // The listener is listening for the difference: no waiting.
            lastNudgeUs = nudgeUs
            calm()
        }
        if (!started) {
            val can = player.ready || player.nextKey == key
            status = if (can) GuestStatus.CATCHING_UP else GuestStatus.LOADING
            if (can) {
                calm()
                out.addAll(start(key, target, timeline.ratePpm, nowUs, StartReason.PLACE, 0L))
            }
            return out
        }
        if (before != null && before !== timeline && before.key == key && before.playing) {
            val moved = expected - before.posAt(hostUs)
            if (moved > SEEK_US || moved < -SEEK_US) {
                calm()
                status = GuestStatus.CATCHING_UP
                out.addAll(start(key, target, timeline.ratePpm, nowUs, StartReason.SEEK, moved))
                return out
            }
            if (moved > MOVED_LINE_US || moved < -MOVED_LINE_US) note(nowUs, "line", moved)
        }

        val since = soundSinceUs
        if (!player.playing) {
            if (since != null) {
                soundSinceUs = null
                silentSinceUs = nowUs
                ranDry = true
                gaps++
                forgetReadings()
                note(nowUs, "dry", 0L)
            }
            // Asked to play and silent: out of data, or something else took the sound. It may well go on by itself, and a new
            // start would make it fetch all over again: each one is given longer than the last.
            val silent = nowUs - maxOf(startedAtUs, silentSinceUs)
            if (silent > SHORT_SILENCE_US) status = if (player.ready) GuestStatus.CATCHING_UP else GuestStatus.LOADING
            if (player.ready && silent > STUCK_US shl minOf(silentTries, MAX_SILENT_TRIES)) {
                silentTries++
                out.addAll(start(key, target, timeline.ratePpm, nowUs, StartReason.SILENT, 0L))
            }
            return out
        }
        if (since == null) {
            soundSinceUs = nowUs
            forgetReadings()
            if (ranDry) calm()
            ranDry = false
            return out
        }
        if (nowUs - since < tuning.settleUs) return out

        drifts.add(player.posUs - target)
        if (drifts.size < READINGS) return out
        val drift = drifts.sorted()[READINGS / 2]
        drifts.clear()
        val last = lastMiddleUs
        lastMiddleUs = drift
        driftUs = drift
        val agrees = last != null && drift - last <= AGREE_US && drift - last >= -AGREE_US
        // Its position still wanders, as it does right after a start.
        if (!agrees && nowUs - since < BELIEVE_AFTER_US) return out
        silentTries = 0

        if (!measuredSinceStart && learns) learn(drift)
        val first = !measuredSinceStart
        measuredSinceStart = true
        val distance = if (drift < 0) -drift else drift
        if (first) trusted = distance <= tuning.jumpUs

        if (distance > tuning.jumpUs) {
            syncedSinceUs = null
            status = GuestStatus.CATCHING_UP
            if (nowUs >= calmUntilUs) {
                // Not heard yet, it may try again soon; heard, every jump makes the next one rarer.
                calmUntilUs = nowUs + if (audible) waitUs else 0L
                if (audible) waitUs = minOf(waitUs * 2, MAX_WAIT_US)
                out.addAll(start(key, target, timeline.ratePpm, nowUs, StartReason.DRIFT, drift))
                return out
            }
            if (nowUs - mutedAtUs > MUTED_AT_MOST_US) out.addAll(setAudible(true, nowUs))
        } else {
            out.addAll(setAudible(true, nowUs))
            val near = distance <= IN_SYNC_US || (status == GuestStatus.IN_SYNC && distance <= STILL_IN_SYNC_US)
            status = if (near) GuestStatus.IN_SYNC else GuestStatus.CATCHING_UP
            val synced = syncedSinceUs
            if (synced == null) syncedSinceUs = nowUs else if (nowUs - synced > FORGIVEN_AFTER_US) waitUs = tuning.firstWaitUs
        }
        trim(drift, distance)
        val wanted = timeline.ratePpm + trimPpm * timeline.ratePpm / PartyTimeline.NORMAL_PPM
        if (wanted != ratePpm) {
            ratePpm = wanted
            out.add(PlayerCommand.Rate(wanted))
            note(nowUs, "rate ${trimPpm}", drift)
        }
        return out
    }

    /** One steady change of speed until the difference is gone, not a new one with every look. */
    private fun trim(drift: Long, distance: Long) {
        val steps = (-drift / TRIM_DIVISOR / TRIM_STEP_PPM).coerceIn(-tuning.maxTrimPpm / TRIM_STEP_PPM, tuning.maxTrimPpm / TRIM_STEP_PPM)
        val fresh = if (steps == 0L) (if (drift < 0) TRIM_STEP_PPM else -TRIM_STEP_PPM) else steps * TRIM_STEP_PPM
        if (trimPpm == 0L) {
            if (distance > tuning.trimFromUs) trimPpm = fresh
            return
        }
        val passed = (drift > 0) == (trimPpm > 0)
        if (distance <= tuning.trimDoneUs) trimPpm = 0L
        else if (passed) trimPpm = if (distance > tuning.trimFromUs) fresh else 0L
        else if ((if (fresh < 0) -fresh else fresh) >= 2 * (if (trimPpm < 0) -trimPpm else trimPpm)) trimPpm = fresh
    }

    private fun load(key: String, posUs: Long, nowUs: Long): PlayerCommand {
        loadingKey = key
        loadedAtUs = nowUs
        note(nowUs, "load", 0L)
        return PlayerCommand.Load(key, posUs)
    }

    private fun start(key: String, targetUs: Long, rate: Long, nowUs: Long, why: StartReason, driftUs: Long): List<PlayerCommand> {
        val out = ArrayList<PlayerCommand>(2)
        started = true
        starts++
        startedAtUs = nowUs
        soundSinceUs = null
        ranDry = false
        measuredSinceStart = false
        ratePpm = rate
        forgetReadings()
        // Out of time by an unknown amount at first: better silent for a moment. What is heard already stays heard.
        if (why == StartReason.PLACE && !trusted) out.addAll(setAudible(false, nowUs))
        note(nowUs, why.wire, driftUs)
        out.add(PlayerCommand.Start(key, LocalLine(targetUs + startCompensationUs, nowUs, rate)))
        return out
    }

    /** The first believable reading after a start says how late (or early) this phone's player really began. */
    private fun learn(driftUs: Long) {
        startCompensationUs = (startCompensationUs - driftUs).coerceIn(-MAX_COMPENSATION_US, MAX_COMPENSATION_US)
    }

    private fun setAudible(on: Boolean, nowUs: Long): List<PlayerCommand> {
        if (audible == on) return emptyList()
        audible = on
        if (!on) mutedAtUs = nowUs
        return listOf(PlayerCommand.Audible(on))
    }

    private fun calm() {
        calmUntilUs = 0
        waitUs = tuning.firstWaitUs
    }

    private fun forgetReadings() {
        drifts.clear()
        lastMiddleUs = null
        driftUs = null
        trimPpm = 0
        syncedSinceUs = null
    }

    private fun forget() {
        started = false
        soundSinceUs = null
        silentSinceUs = 0
        silentTries = 0
        ranDry = false
        forgetReadings()
    }

    private fun note(atUs: Long, what: String, driftUs: Long) {
        if (said.size == MAX_NOTES) said.removeFirst()
        said.addLast(SyncNote(atUs, what, driftUs))
    }

    companion object {
        const val READINGS = 5
        const val AGREE_US = 12_000L
        const val BELIEVE_AFTER_US = 4_000_000L
        const val IN_SYNC_US = 30_000L
        const val STILL_IN_SYNC_US = 45_000L

        /** 4 µs of difference per ppm: whatever is left is gone in about four seconds. */
        const val TRIM_DIVISOR = 4L
        const val TRIM_STEP_PPM = 1_000L
        const val SEEK_US = 250_000L

        /** A move of the host's line that is worth a note. */
        const val MOVED_LINE_US = 3_000L
        const val SHORT_SILENCE_US = 800_000L
        const val STUCK_US = 3_000_000L
        const val MAX_SILENT_TRIES = 3
        const val MUTED_AT_MOST_US = 6_000_000L
        const val MAX_WAIT_US = 60_000_000L
        const val FORGIVEN_AFTER_US = 30_000_000L
        const val RELOAD_US = 15_000_000L
        const val SWITCH_US = 3_000_000L
        const val RETRY_US = 2_000_000L
        const val MAX_FAILURES = 3
        const val MAX_COMPENSATION_US = 400_000L
        const val PAUSED_AWAY_US = 30_000L
        const val PAUSE_AGAIN_US = 500_000L
        const val EARLY_END_US = 1_500_000L
        const val LATE_END_US = 5_000_000L
        const val MAX_NOTES = 40
    }
}
