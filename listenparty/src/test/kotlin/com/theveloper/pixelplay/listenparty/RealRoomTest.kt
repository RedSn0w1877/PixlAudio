package com.theveloper.pixelplay.listenparty

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource

/**
 * What the first party on real phones sounded like, and may never sound like again: a guest that was "catching up" nine
 * tenths of the time, and stuttered in between.
 *
 * The rules of that day, run through this same room, did both. With a player whose seek takes 3 to 6 seconds they gave up on
 * every start after 2.5 and began another: 70 starts in three minutes and not one note. With quicker players they changed the speed 5 to 34
 * times in the same three minutes, each one a small dropout (handoff/2026-12-27-listen-party.md has the table).
 */
class RealRoomTest {
    private val second = 1_000_000L
    private val calm = RealRoom.Network()

    /** A phone far from the router, with a neighbour's download on the same channel. */
    private val bad = RealRoom.Network(baseUs = 8_000, sleepUs = 250_000, spikeUs = 900_000, spikePercent = 20)

    private fun player(kind: String, seed: Long): RealRoom.Guest = when (kind) {
        "exo" -> StopAndGoPlayer(seed, slowSeeks = false)
        "avplayer" -> StopAndGoPlayer(seed, slowSeeks = true)
        "slowest" -> StopAndGoPlayer(seed, slowSeeks = true, seekUs = 1_900_000L..6_000_000L)
        else -> SeamlessPlayer(seed)
    }

    @ParameterizedTest
    @CsvSource("exo,false", "exo,true", "avplayer,false", "avplayer,true", "slowest,false", "slowest,true", "own,false", "own,true")
    fun `the music goes on, and in time`(kind: String, onBadWifi: Boolean) {
        for (seed in 1L..12L) {
            val room = RealRoom(seed, player(kind, seed + 100), SyncController(seamless = kind == "own"), if (onBadWifi) bad else calm)
            room.hostPlays(60 * second)
            room.run(180)
            // Finding its place once may take a while with a player that needs seconds for a seek.
            val report = room.report((if (kind == "slowest") 25 else 15) * second)
            val said = "$kind, seed $seed: $report"
            assertTrue(report.soundPercent >= 99, said)
            assertTrue(report.syncedPercent >= 97, said)
            // Changes of speed in three minutes, and the silences they or a jump make.
            assertTrue(report.glitches <= 5, said)
            assertTrue(report.gaps <= 4, said)
            assertTrue(report.starts <= 5, said)
            assertTrue(report.typicalUs <= 20_000, said)
        }
    }

    @Test
    fun `the iPhone's own player starts once, and then nothing is heard but the song`() {
        for (seed in 1L..12L) {
            val room = RealRoom(seed, SeamlessPlayer(seed), SyncController(seamless = true), bad)
            room.hostPlays(0)
            room.run(180)
            val report = room.report(4 * second)
            assertEquals(1, report.starts, "seed $seed: $report")
            assertEquals(0, report.gaps, "seed $seed: $report")
            // On bad Wi-Fi the first look at the host's clock can be some hundredths off: walked back, not jumped.
            assertTrue(report.worstUs <= 50_000, "seed $seed: $report")
            val settled = room.report(15 * second)
            assertEquals(100, settled.syncedPercent, "seed $seed: $settled")
            assertTrue(settled.worstUs <= 20_000, "seed $seed: $settled")
        }
    }

    @Test
    fun `a song that stops arriving comes back in the right place`() {
        for (seed in 1L..12L) {
            val player = SeamlessPlayer(seed)
            val room = RealRoom(seed, player, SyncController(seamless = true), calm)
            room.hostPlays(0)
            room.run(20)
            // Its player goes on with what has arrived since; the place is still the right one.
            player.runDry(50_000_000L + room.nowUs, 3 * second)
            room.run(3)
            val back = room.nowUs
            room.run(30)
            val report = room.report(back + second / 2)
            assertEquals(0, report.gaps, "seed $seed: $report")
            assertTrue(report.soundPercent >= 99 && report.typicalUs <= 20_000, "seed $seed: $report")
        }
    }

    @Test
    fun `the host pauses and goes on`() {
        for (kind in listOf("exo", "own")) for (seed in 1L..8L) {
            val room = RealRoom(seed, player(kind, seed), SyncController(seamless = kind == "own"), calm)
            room.hostPlays(0)
            room.run(20)
            room.hostPauses()
            room.run(5)
            assertEquals(GuestStatus.PAUSED, room.statuses.last().second)
            room.hostPlays(40 * second)
            val again = room.nowUs
            room.run(40)
            val report = room.report(again + 10 * second)
            assertTrue(report.soundPercent >= 99 && report.gaps == 0 && report.typicalUs <= 20_000, "$kind, seed $seed: $report")
        }
    }
}
