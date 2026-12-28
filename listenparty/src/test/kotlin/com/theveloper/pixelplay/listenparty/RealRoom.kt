package com.theveloper.pixelplay.listenparty

import kotlin.math.abs

/**
 * A party as two real phones have it, on one simulated Wi-Fi (the first real one stuttered where [SimulatedPlayer] was fine):
 * pings that wait for a sleeping radio in one direction only, crystals that differ, a host whose own position readings wander
 * after a start, and guests' players with the habits of the real ones.
 */
class RealRoom(seed: Long, private val player: Guest, private val controller: SyncController, private val network: Network = Network()) {
    /** Delays of one trip, µs. */
    class Network(val baseUs: Long = 2_000, val sleepUs: Long = 120_000, val spikeUs: Long = 400_000, val spikePercent: Long = 6)

    /** A guest's player. Times are the guest's own clock. */
    interface Guest {
        /** Where the sound that is heard now is in the song, null for silence. */
        fun heard(nowUs: Long): Long?
        fun snapshot(nowUs: Long): PlayerSnapshot
        fun carryOut(command: PlayerCommand, nowUs: Long)

        /** Audible interruptions so far that were not a stop: clicks and dropouts of a change of speed. */
        val glitches: Int
        val starts: Int
        val audible: Boolean
    }

    private val dice = Dice(seed)
    private val hostPpm = dice.around(30)
    private val guestPpm = dice.around(30)
    private var worldUs = 0L
    private val clock = ClockSync()
    private val anchor = AnchorTracker()
    private var line: PartyTimeline? = null
    private val inbox = ArrayList<Pair<Long, () -> Unit>>()
    private var nextPingUs = 0L
    private var pingsLeft = PartyRules.FIRST_PINGS
    private var pingsLeftNow = pingsLeft

    private var hostPos = 0L
    private var hostStartedUs = 0L
    private var hostBias = 0L
    var hostPlaying = false
        private set

    private fun hostUs() = 9_000_000_000L + worldUs + worldUs * hostPpm / 1_000_000
    private fun guestUs() = 50_000_000L + worldUs + worldUs * guestPpm / 1_000_000
    val nowUs: Long get() = worldUs

    /** Every 10 ms: null when silent (or muted), else how far this phone is from the host. */
    val heard = ArrayList<Pair<Long, Long?>>()
    val statuses = ArrayList<Pair<Long, GuestStatus>>()

    private fun hostPosition() = if (hostPlaying) hostPos + (worldUs - hostStartedUs) else hostPos

    fun hostPlays(fromUs: Long) {
        hostPos = fromUs
        hostStartedUs = worldUs
        hostBias = dice.around(90_000)
        hostPlaying = true
    }

    fun hostPauses() {
        hostPos = hostPosition()
        hostPlaying = false
    }

    private fun hostReads(): Long {
        val since = worldUs - hostStartedUs
        val bias = if (since < SETTLING_US) hostBias * (SETTLING_US - since) / SETTLING_US else 0
        return maxOf(hostPosition() + (if (hostPlaying) bias + dice.around(5_000) else 0), 0)
    }

    private fun trip(toHost: Boolean): Long {
        // The host's radio sleeps between beacons: what is sent to it waits at the router. What it sends goes at once.
        val asleep = toHost && dice.next(100) < 55
        val spike = if (dice.next(100) < network.spikePercent) dice.next(network.spikeUs) else 0
        return network.baseUs + dice.next(2_500) + (if (asleep) dice.next(network.sleepUs) else 0) + spike
    }

    private fun post(delayUs: Long, block: () -> Unit) = inbox.add(worldUs + delayUs to block)

    fun run(seconds: Int) {
        val until = worldUs + seconds * 1_000_000L
        while (worldUs < until) {
            val due = inbox.filter { it.first <= worldUs }.sortedBy { it.first }
            inbox.removeAll(due)
            due.forEach { it.second() }
            if (worldUs >= nextPingUs) {
                if (pingsLeftNow == 0) pingsLeftNow = PartyRules.PINGS_PER_BURST
                pingsLeftNow--
                nextPingUs = worldUs + if (pingsLeftNow == 0) PartyRules.PING_EVERY_US else PartyRules.PING_GAP_US
                val t0 = guestUs()
                post(trip(true)) {
                    val t1 = hostUs()
                    post(trip(false)) { clock.add(t0, t1, t1, guestUs()) }
                }
            }
            if (worldUs % 100_000 == 0L) {
                anchor.sample("a", hostPlaying, hostReads(), hostUs(), 1_000_000)?.let { said -> post(trip(false)) { if (said.seq > (line?.seq ?: 0)) line = said } }
                val now = guestUs()
                for (command in controller.tick(now, clock.offsetUs(), line, 600_000, 0, player.snapshot(now))) player.carryOut(command, now)
                statuses.add(worldUs to controller.status)
            }
            val at = player.heard(guestUs())
            heard.add(worldUs to if (at == null || !player.audible) null else at - hostPosition())
            worldUs += 10_000
        }
    }

    class Report(val soundPercent: Long, val syncedPercent: Long, val gaps: Int, val typicalUs: Long, val worstUs: Long, val glitches: Int, val starts: Int) {
        override fun toString() = "sound $soundPercent %, in sync $syncedPercent %, gaps $gaps, glitches $glitches, starts $starts, off by $typicalUs us (95 %), $worstUs us at worst"
    }

    /** What the listener got since [sinceUs]. */
    fun report(sinceUs: Long, glitchesBefore: Int = 0, startsBefore: Int = 0): Report {
        val part = heard.filter { it.first >= sinceUs }
        val off = part.mapNotNull { it.second }.map { abs(it) }.sorted()
        val said = statuses.filter { it.first >= sinceUs }
        return Report(
            soundPercent = off.size * 100L / part.size,
            syncedPercent = said.count { it.second == GuestStatus.IN_SYNC } * 100L / said.size,
            gaps = part.zipWithNext().count { (a, b) -> a.second != null && b.second == null },
            typicalUs = off.getOrElse(off.size * 95 / 100) { Long.MAX_VALUE },
            worstUs = off.lastOrNull() ?: Long.MAX_VALUE,
            glitches = player.glitches - glitchesBefore,
            starts = player.starts - startsBefore,
        )
    }

    companion object {
        const val SETTLING_US = 1_600_000L
    }
}

/**
 * A media player that has to be stopped, moved and started to change its place: ExoPlayer on Android ([slowSeeks] false) and
 * AVPlayer on a song that comes over the network ([slowSeeks] true).
 *
 * After a start its position reports are off by up to a tenth of a second and take a second and a half to come right. A seek
 * that empties its buffer takes seconds ([seekUs], when it is known). On AVPlayer every change of speed is a short dropout.
 */
class StopAndGoPlayer(seed: Long, private val slowSeeks: Boolean, private val seekUs: LongRange? = null) : RealRoom.Guest {
    private val dice = Dice(seed)
    private var key: String? = null
    private var readyAt = 0L
    private var from = 0L
    private var pos = 0L
    private var rate = 1_000_000L
    private var bias = 0L
    private var startedAt = 0L
    private var dropUntil = 0L
    override var glitches = 0
        private set
    override var starts = 0
        private set
    override var audible = true
        private set

    private fun truePos(now: Long) = if (now < from) pos else pos + (now - from) * rate / 1_000_000

    override fun heard(nowUs: Long): Long? = if (nowUs < from || nowUs < dropUntil) null else truePos(nowUs)

    override fun snapshot(nowUs: Long): PlayerSnapshot {
        val since = nowUs - startedAt
        val off = if (since < RealRoom.SETTLING_US) bias * (RealRoom.SETTLING_US - since) / RealRoom.SETTLING_US else 0
        val odd = if (dice.next(100) < 3) dice.around(40_000) else dice.around(5_000)
        return PlayerSnapshot(key, null, key != null && nowUs >= readyAt, nowUs >= from, maxOf(truePos(nowUs) + (if (nowUs >= from) off + odd else 0), 0), false)
    }

    override fun carryOut(command: PlayerCommand, nowUs: Long) {
        when (command) {
            is PlayerCommand.Load -> {
                key = command.key
                pos = command.posUs
                from = Long.MAX_VALUE
                readyAt = nowUs + 1_500_000
            }
            is PlayerCommand.Start -> {
                starts++
                // The seek throws away what was fetched; asking again before it is done begins it anew.
                val takes = if (seekUs != null) seekUs.first + dice.next(seekUs.last - seekUs.first)
                else if (slowSeeks) 900_000 + dice.next(2_600_000) else 300_000
                val late = if (slowSeeks) dice.around(3_000) else 40_000 + dice.next(120_000)
                pos = command.line.posAt(nowUs + takes)
                from = nowUs + takes + late
                startedAt = from
                rate = command.line.ratePpm
                bias = dice.around(if (slowSeeks) 30_000 else 110_000)
            }
            is PlayerCommand.Pause -> {
                pos = command.posUs
                from = Long.MAX_VALUE
            }
            is PlayerCommand.Rate -> {
                if (nowUs >= from) {
                    pos = truePos(nowUs)
                    from = nowUs
                }
                rate = command.ratePpm
                glitches++
                if (slowSeeks) dropUntil = nowUs + 120_000
            }
            is PlayerCommand.Audible -> audible = command.on
        }
    }
}

/**
 * The iPhone's own player for a party (PartyMixer): the song is in memory, so a new place or speed costs the sound nothing.
 * What it still depends on is the song arriving: [firstDataUs] until there is enough of it.
 */
class SeamlessPlayer(seed: Long, private val firstDataUs: Long = 1_800_000) : RealRoom.Guest {
    private val dice = Dice(seed)
    private var key: String? = null
    private var readyAt = Long.MAX_VALUE
    private var from = Long.MAX_VALUE
    private var pos = 0L
    private var rate = 1_000_000L
    private var dryUntil = 0L
    override val glitches = 0
    override var starts = 0
        private set
    override var audible = true
        private set

    private fun truePos(now: Long) = if (now < from) pos else pos + (now - from) * rate / 1_000_000

    /** The Wi-Fi is gone for longer than what was fetched ahead. */
    fun runDry(nowUs: Long, forUs: Long) {
        dryUntil = nowUs + forUs
    }

    override fun heard(nowUs: Long): Long? = if (nowUs < from || nowUs < dryUntil) null else truePos(nowUs)

    // The speaker's own delay is known to a millisecond or two.
    override fun snapshot(nowUs: Long) =
        PlayerSnapshot(key, null, key != null && nowUs >= readyAt && nowUs >= dryUntil, nowUs >= from && nowUs >= dryUntil, maxOf(truePos(nowUs) + dice.around(300), 0), false)

    override fun carryOut(command: PlayerCommand, nowUs: Long) {
        when (command) {
            is PlayerCommand.Load -> {
                key = command.key
                pos = command.posUs
                from = Long.MAX_VALUE
                readyAt = nowUs + firstDataUs
            }
            is PlayerCommand.Start -> {
                starts++
                // The next buffer that is asked for: a fiftieth of a second.
                from = nowUs + 20_000
                pos = command.line.posAt(from)
                rate = command.line.ratePpm
            }
            is PlayerCommand.Pause -> {
                pos = command.posUs
                from = Long.MAX_VALUE
            }
            is PlayerCommand.Rate -> {
                pos = truePos(nowUs)
                if (nowUs >= from) from = nowUs
                rate = command.ratePpm
            }
            is PlayerCommand.Audible -> audible = command.on
        }
    }
}
