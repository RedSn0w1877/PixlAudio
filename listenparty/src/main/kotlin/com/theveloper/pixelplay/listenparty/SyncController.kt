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

    /** Be on [line] as soon as possible: jump ahead a little and start exactly when the line gets there. */
    data class Start(val key: String, val line: LocalLine) : PlayerCommand()

    data class Pause(val key: String, val posUs: Long) : PlayerCommand()

    /** A small change of speed that walks the last few milliseconds off without a jump. */
    data class Rate(val ratePpm: Long) : PlayerCommand()

    /** Silent while it finds its place, so nobody hears a second copy of the song running late. */
    data class Audible(val on: Boolean) : PlayerCommand()
}

/**
 * Keeps a guest on the host's line. Called about ten times a second with a fresh [PlayerSnapshot].
 *
 * Far off (more than [HARD_US]) the player jumps: it starts again a moment ahead, and learns how late its own start was
 * so the next one lands closer. Near, it plays up to 1.5 % faster or slower until the difference is gone. The median of
 * five readings decides, never a single one.
 */
class SyncController {
    private var loadingKey: String? = null
    private var loadedAtUs = 0L
    private var failures = 0
    private var startedAtUs = 0L
    private var started = false
    private var measuredSinceStart = false
    private var pausedSeq = -1L
    private var pausedAtUs = 0L
    private var audible = true
    /** The last start that was measured landed close enough to be heard: the next one may be heard from its first beat. */
    private var trusted = false
    private var ratePpm = 0L
    private var trimming = false
    private val drifts = ArrayList<Long>()

    /** What starts of this phone's player need to be ahead by; learned. */
    var startCompensationUs = 0L
        private set

    /** The last median difference, positive when this phone is ahead; null while it finds its place. */
    var driftUs: Long? = null
        private set

    var status: GuestStatus = GuestStatus.LOADING
        private set

    /** Another party, or the player was rebuilt. What was learned about this phone's starts is kept. */
    fun reset() {
        loadingKey = null
        failures = 0
        started = false
        pausedSeq = -1
        audible = true
        ratePpm = 0
        trimming = false
        drifts.clear()
        driftUs = null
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
                drifts.clear()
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

        if (!started) {
            status = if (player.ready || player.nextKey == key) GuestStatus.CATCHING_UP else GuestStatus.LOADING
            if (player.ready || player.nextKey == key) out.addAll(start(key, target, timeline.ratePpm, nowUs))
            return out
        }
        val sinceStart = nowUs - startedAtUs
        if (!player.playing) {
            // Asked to start and still silent: out of data, or something else took the sound. Try again, not in a rush.
            drifts.clear()
            driftUs = null
            if (sinceStart > STUCK_US) {
                status = if (player.ready) GuestStatus.CATCHING_UP else GuestStatus.LOADING
                if (player.ready) out.addAll(start(key, target, timeline.ratePpm, nowUs))
            }
            return out
        }
        if (sinceStart < SETTLE_US) return out

        drifts.add(player.posUs - target)
        if (drifts.size < READINGS) return out
        val drift = drifts.sorted()[READINGS / 2]
        drifts.clear()
        driftUs = drift
        val distance = if (drift < 0) -drift else drift

        if (distance > HARD_US) {
            if (!measuredSinceStart) learn(drift)
            measuredSinceStart = true
            trusted = false
            status = GuestStatus.CATCHING_UP
            if (sinceStart > START_AGAIN_US) out.addAll(start(key, target, timeline.ratePpm, nowUs))
            else if (sinceStart > GIVE_UP_SILENCE_US) out.addAll(setAudible(true))
            return out
        }
        if (!measuredSinceStart) learn(drift)
        measuredSinceStart = true
        trusted = true
        status = if (distance <= IN_SYNC_US) GuestStatus.IN_SYNC else GuestStatus.CATCHING_UP
        out.addAll(setAudible(true))
        trimming = if (trimming) distance > TRIM_DONE_US else distance > TRIM_FROM_US
        val trim = if (trimming) (-drift / TRIM_DIVISOR).coerceIn(-MAX_TRIM_PPM, MAX_TRIM_PPM) else 0L
        val wanted = timeline.ratePpm + trim * timeline.ratePpm / PartyTimeline.NORMAL_PPM
        val change = wanted - ratePpm
        if (change > RATE_STEP_PPM || change < -RATE_STEP_PPM || (trim == 0L && change != 0L)) {
            ratePpm = wanted
            out.add(PlayerCommand.Rate(wanted))
        }
        return out
    }

    private fun load(key: String, posUs: Long, nowUs: Long): PlayerCommand {
        loadingKey = key
        loadedAtUs = nowUs
        return PlayerCommand.Load(key, posUs)
    }

    private fun start(key: String, targetUs: Long, rate: Long, nowUs: Long): List<PlayerCommand> {
        val out = ArrayList<PlayerCommand>(2)
        started = true
        startedAtUs = nowUs
        measuredSinceStart = false
        ratePpm = rate
        trimming = false
        drifts.clear()
        driftUs = null
        if (!trusted) out.addAll(setAudible(false))
        out.add(PlayerCommand.Start(key, LocalLine(targetUs + startCompensationUs, nowUs, rate)))
        return out
    }

    /** The first reading after a start says how late (or early) this phone's player really began. */
    private fun learn(driftUs: Long) {
        startCompensationUs = (startCompensationUs - driftUs).coerceIn(-MAX_COMPENSATION_US, MAX_COMPENSATION_US)
    }

    private fun setAudible(on: Boolean): List<PlayerCommand> {
        if (audible == on) return emptyList()
        audible = on
        return listOf(PlayerCommand.Audible(on))
    }

    private fun forget() {
        started = false
        trimming = false
        drifts.clear()
        driftUs = null
    }

    companion object {
        const val READINGS = 5
        const val HARD_US = 60_000L
        const val IN_SYNC_US = 15_000L
        const val TRIM_FROM_US = 7_000L
        const val TRIM_DONE_US = 2_000L
        /** 4 µs of difference per ppm: whatever is left is gone in about four seconds. */
        const val TRIM_DIVISOR = 4L
        const val MAX_TRIM_PPM = 15_000L
        const val RATE_STEP_PPM = 400L
        const val SETTLE_US = 700_000L
        const val START_AGAIN_US = 1_100_000L
        const val STUCK_US = 2_500_000L
        const val GIVE_UP_SILENCE_US = 6_000_000L
        const val RELOAD_US = 15_000_000L
        const val SWITCH_US = 3_000_000L
        const val RETRY_US = 2_000_000L
        const val MAX_FAILURES = 3
        const val MAX_COMPENSATION_US = 400_000L
        const val PAUSED_AWAY_US = 30_000L
        const val PAUSE_AGAIN_US = 500_000L
        const val EARLY_END_US = 1_500_000L
        const val LATE_END_US = 5_000_000L
    }
}
