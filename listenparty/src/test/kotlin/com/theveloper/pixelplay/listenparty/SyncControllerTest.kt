package com.theveloper.pixelplay.listenparty

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.math.abs

class SyncControllerTest {
    private val offset = 7_000_000_000L
    private val second = 1_000_000L

    /** Runs the controller against a simulated player and returns what is heard, as (time, error, audible). */
    private class Room(val player: SimulatedPlayer, val controller: SyncController, val offset: Long, var nowUs: Long = 50_000_000L) {
        class Heard(val atUs: Long, val errorUs: Long, val audible: Boolean, val playing: Boolean)
        val heard = ArrayList<Heard>()
        val said = ArrayList<PlayerCommand>()
        var line: PartyTimeline? = null
        var durationMs = 200_000L
        var nudgeUs = 0L
        fun run(forUs: Long, offsetError: Long = 0) {
            val until = nowUs + forUs
            while (nowUs < until) {
                for (command in controller.tick(nowUs, offset + offsetError, line, durationMs, nudgeUs, player.snapshot(nowUs))) {
                    said.add(command)
                    player.carryOut(command, nowUs)
                }
                line?.let {
                    heard.add(Heard(nowUs, player.truePos(nowUs) - it.posAt(nowUs + offset) - nudgeUs, player.audible, player.isPlaying(nowUs)))
                }
                nowUs += 100_000
            }
        }
        fun hostStarts(key: String, posUs: Long, seq: Long) {
            line = PartyTimeline(seq, key, true, posUs, nowUs + offset, 1_000_000)
        }
        fun hostPauses(seq: Long) {
            val now = line!!
            line = now.copy(seq = seq, playing = false, posUs = now.posAt(nowUs + offset), atUs = nowUs + offset)
        }
        fun worst(sinceUs: Long): Long = heard.filter { it.atUs >= sinceUs }.maxOf { abs(it.errorUs) }
    }

    @ParameterizedTest
    @CsvSource("0,0,1", "30000,20,2", "120000,-40,3", "180000,60,4", "-15000,-60,5", "250000,100,6")
    fun `a guest who walks in mid-song ends up within a few milliseconds and stays there`(latency: Long, crystal: Long, seed: Long) {
        val room = Room(SimulatedPlayer(Dice(seed), latency, crystalPpm = crystal), SyncController(), offset)
        room.hostStarts("a", 61 * second, 1)
        val began = room.nowUs
        room.run(120 * second)
        val settled = room.worst(began + 12 * second)
        assertTrue(settled <= 12_000, "worst error after 12 s: $settled us")
        assertEquals(GuestStatus.IN_SYNC, room.controller.status)
        // Never heard badly out of time: silent until it is close.
        val loud = room.heard.filter { it.audible && it.playing }.maxOf { abs(it.errorUs) }
        assertTrue(loud <= 75_000, "worst error while audible: $loud us")
        assertTrue(room.player.starts <= 4, "restarts: ${room.player.starts}")
        assertTrue(room.heard.first { it.audible && it.playing }.atUs - began < 5 * second)
    }

    @Test
    fun `the second start is already right, and heard from its first beat`() {
        val room = Room(SimulatedPlayer(Dice(9), 140_000), SyncController(), offset)
        room.hostStarts("a", 0, 1)
        room.run(20 * second)
        val starts = room.player.starts
        room.hostStarts("b", 0, 2)
        val began = room.nowUs
        room.run(10 * second)
        assertEquals(starts + 1, room.player.starts)
        val firstSound = room.heard.first { it.atUs > began && it.playing }
        assertTrue(firstSound.audible)
        assertTrue(room.heard.filter { it.atUs > began && it.playing }.all { abs(it.errorUs) < 30_000 })
    }

    @Test
    fun `pause stops at the host's position and play takes it up again`() {
        val room = Room(SimulatedPlayer(Dice(4), 60_000), SyncController(), offset)
        room.hostStarts("a", 0, 1)
        room.run(15 * second)
        room.hostPauses(2)
        room.run(3 * second)
        assertEquals(GuestStatus.PAUSED, room.controller.status)
        assertFalse(room.player.isPlaying(room.nowUs))
        assertEquals(room.line!!.posUs, room.player.truePos(room.nowUs))
        assertEquals(1, room.said.count { it is PlayerCommand.Pause })
        room.hostStarts("a", room.line!!.posUs, 3)
        room.run(8 * second)
        assertEquals(GuestStatus.IN_SYNC, room.controller.status)
        assertTrue(room.worst(room.nowUs - 2 * second) <= 10_000)
    }

    @Test
    fun `a seek is followed by a jump`() {
        val room = Room(SimulatedPlayer(Dice(5), 90_000), SyncController(), offset)
        room.hostStarts("a", 0, 1)
        room.run(15 * second)
        room.hostStarts("a", 150 * second, 2)
        val at = room.nowUs
        room.run(10 * second)
        assertTrue(room.worst(at + 4 * second) <= 12_000)
        assertEquals(1, room.player.loads)
    }

    @Test
    fun `the next song follows without a gap when the player already has it`() {
        val room = Room(SimulatedPlayer(Dice(6), 50_000), SyncController(), offset)
        room.durationMs = 20_000
        room.hostStarts("a", 0, 1)
        room.run(10 * second)
        room.player.queued = "b"
        room.run(10 * second - 200_000)
        room.player.goOn(room.nowUs + 200_000)
        room.run(400_000)
        val said = room.said.size
        // The host's word arrives 0.2 s after the change.
        room.line = PartyTimeline(2, "b", true, 200_000, room.nowUs + offset, 1_000_000)
        room.durationMs = 200_000
        room.run(6 * second)
        assertEquals(1, room.player.loads)
        assertTrue(room.said.drop(said).none { it is PlayerCommand.Start || it is PlayerCommand.Pause }, room.said.drop(said).toString())
        assertEquals(GuestStatus.IN_SYNC, room.controller.status)
    }

    @Test
    fun `a skip to the queued song starts it without loading`() {
        val room = Room(SimulatedPlayer(Dice(7), 50_000), SyncController(), offset)
        room.hostStarts("a", 0, 1)
        room.run(10 * second)
        room.player.queued = "b"
        room.hostStarts("b", 0, 2)
        room.run(5 * second)
        assertEquals(1, room.player.loads)
        assertEquals("b", room.player.key)
        assertEquals(GuestStatus.IN_SYNC, room.controller.status)
    }

    @Test
    fun `sound that stops is started again in the right place`() {
        val room = Room(SimulatedPlayer(Dice(8), 50_000), SyncController(), offset)
        room.hostStarts("a", 0, 1)
        room.run(10 * second)
        room.player.stall(room.nowUs)
        room.run(12 * second)
        assertTrue(room.player.isPlaying(room.nowUs))
        assertTrue(room.worst(room.nowUs - 3 * second) <= 12_000)
    }

    @Test
    fun `the timing slider moves this phone against the host`() {
        val room = Room(SimulatedPlayer(Dice(3), 50_000), SyncController(), offset)
        room.hostStarts("a", 0, 1)
        room.run(12 * second)
        for (nudge in listOf(40_000L, -120_000L)) {
            room.nudgeUs = nudge
            val at = room.nowUs
            room.run(14 * second)
            // [Room.heard] counts the nudge as wanted.
            assertTrue(room.worst(at + 11 * second) <= 12_000)
        }
    }

    @Test
    fun `a song this phone cannot play is tried three more times and then left alone`() {
        val player = SimulatedPlayer(Dice(2), 0)
        player.failNext = true
        val room = Room(player, SyncController(), offset)
        room.hostStarts("a", 0, 1)
        room.run(60 * second)
        assertEquals(4, player.loads)
        assertEquals(GuestStatus.CANNOT_PLAY, room.controller.status)
        player.failNext = false
        room.hostStarts("b", 0, 2)
        room.run(8 * second)
        assertEquals(GuestStatus.IN_SYNC, room.controller.status)
    }

    @Test
    fun `without a clock or a song the player is quiet`() {
        val controller = SyncController()
        val playing = PlayerSnapshot("a", null, ready = true, playing = true, posUs = 5, failed = false)
        assertEquals(listOf(PlayerCommand.Pause("a", 5)), controller.tick(0, null, null, 0, 0, playing))
        val quiet = playing.copy(playing = false)
        assertEquals(emptyList<PlayerCommand>(), controller.tick(0, 5, null, 0, 0, quiet))
    }

    @Test
    fun `another speed on the host is followed`() {
        val room = Room(SimulatedPlayer(Dice(12), 40_000), SyncController(), offset)
        room.line = PartyTimeline(1, "a", true, 0, room.nowUs + offset, 1_250_000)
        val at = room.nowUs
        room.run(30 * second)
        assertTrue(room.worst(at + 14 * second) <= 14_000, "${room.worst(at + 14 * second)}")
    }
}
