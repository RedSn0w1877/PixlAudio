package com.theveloper.pixelplay.data.spotify.mirror

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class MediaClockTest {

    @Test
    fun `counts what really played and what a stall cost, not jumps`() {
        val clock = MediaClock()
        clock.restart(0L)
        clock.onReport(10_000L, 0L)
        clock.onReport(15_000L, 5_000L)
        assertThat(clock.playedMs).isEqualTo(5_000L)
        assertThat(clock.lostMs).isEqualTo(0L)
        // Reports are never quite on time.
        clock.onReport(19_600L, 10_000L)
        assertThat(clock.lostMs).isEqualTo(0L)
        // Dry for 10 s.
        clock.onReport(19_600L, 15_000L)
        clock.onReport(19_600L, 20_000L)
        assertThat(clock.movedAtMs).isEqualTo(10_000L)
        assertThat(clock.lostMs).isEqualTo(10_000L)
        // Moves again after half an interval.
        clock.onReport(22_100L, 25_000L)
        assertThat(clock.movedAtMs).isEqualTo(25_000L)
        assertThat(clock.lostMs).isEqualTo(12_500L)
        val played = clock.playedMs
        // A seek there and back.
        clock.onReport(200_000L, 30_000L)
        clock.onReport(5_000L, 35_000L)
        assertThat(clock.playedMs).isEqualTo(played)
        clock.forgiveLoss()
        assertThat(clock.lostMs).isEqualTo(0L)
        clock.onReport(90_000L, 40_000L)
        assertThat(clock.playedMs).isEqualTo(played)
    }

    @Test
    fun `the self-test passes on proof only`() {
        // The page answers, nothing ever plays: what used to pass.
        val nothing = SilentPlayProof()
        for (t in 0L..10_000L step 500L) nothing.onReport(playing = 0, loudElements = 0, clockMs = 0L, nowMs = t)
        assertThat(nothing.advanced).isFalse()
        assertThat(nothing.confirmedSilent).isFalse()

        // "Playing", but the audio never comes.
        val stuck = SilentPlayProof()
        for (t in 0L..10_000L step 500L) stuck.onReport(1, 0, 0L, t)
        assertThat(stuck.confirmedSilent).isTrue()
        assertThat(stuck.advanced).isFalse()

        // The jump to the start position alone is no progress.
        val jumped = SilentPlayProof()
        jumped.onReport(1, 0, 0L, 0L)
        jumped.onReport(1, 0, 60_000L, 500L)
        assertThat(jumped.advanced).isFalse()

        val good = SilentPlayProof()
        for (t in 0L..2_000L step 500L) good.onReport(1, 0, 5_000L + t, t)
        assertThat(good.advanced).isTrue()
        assertThat(good.confirmedSilent).isTrue()
        assertThat(good.loud).isFalse()

        val loud = SilentPlayProof()
        loud.onReport(1, 1, 0L, 0L)
        assertThat(loud.loud).isTrue()
        assertThat(loud.confirmedSilent).isFalse()
    }
}
