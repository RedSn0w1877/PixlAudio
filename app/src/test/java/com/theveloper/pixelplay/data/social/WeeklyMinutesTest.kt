package com.theveloper.pixelplay.data.social

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.social.WeeklyMinutes.LocalPlay
import com.theveloper.pixelplay.data.social.WeeklyMinutes.SpotifyPlay
import org.junit.jupiter.api.Test

class WeeklyMinutesTest {
    private val min = 60_000L
    private val week = 1_000_000_000L
    private val now = week + 3 * 24 * 60 * min

    @Test
    fun `local and Spotify-app plays add up`() {
        val local = listOf(LocalPlay(week + 10 * min, week + 14 * min, 4 * min))
        val spotify = listOf(SpotifyPlay(playedAtMs = week + 120 * min, durationMs = 3 * min))
        assertThat(WeeklyMinutes.totalMs(local, spotify, week, now)).isEqualTo(7 * min)
    }

    @Test
    fun `a mirrored play is counted once`() {
        // PixlAudio played 10:00-14:00; the silent Spotify player logged the same song ending 14:05.
        val local = listOf(LocalPlay(week + 10 * min, week + 14 * min, 4 * min))
        val spotify = listOf(SpotifyPlay(playedAtMs = week + 15 * min, durationMs = 4 * min))
        assertThat(WeeklyMinutes.totalMs(local, spotify, week, now)).isEqualTo(4 * min)
    }

    @Test
    fun `listened time, not wall time, counts for PixlAudio plays`() {
        // Paused halfway through: 10 minutes on the clock, 3 heard.
        val local = listOf(LocalPlay(week, week + 10 * min, 3 * min))
        assertThat(WeeklyMinutes.totalMs(local, emptyList(), week, now)).isEqualTo(3 * min)
    }

    @Test
    fun `plays before Monday do not count`() {
        val local = listOf(LocalPlay(week - 20 * min, week - 10 * min, 10 * min))
        val spotify = listOf(SpotifyPlay(week - 1 * min, 3 * min))
        assertThat(WeeklyMinutes.totalMs(local, spotify, week, now)).isEqualTo(0)
    }

    @Test
    fun `a play across Monday midnight counts its part in this week`() {
        val spotify = listOf(SpotifyPlay(week + 1 * min, 4 * min))
        assertThat(WeeklyMinutes.totalMs(emptyList(), spotify, week, now)).isEqualTo(1 * min)
    }

    @Test
    fun `songs skipped through on Spotify count the time they took, not their length`() {
        // Five 4-minute songs ending a minute apart.
        val spotify = (1..5).map { SpotifyPlay(week + 60 * min + it * min, 4 * min) }
        assertThat(WeeklyMinutes.totalMs(emptyList(), spotify.shuffled(), week, now)).isEqualTo(8 * min)
    }

    @Test
    fun `carrying on in the Spotify app right after PixlAudio counts`() {
        val local = listOf(LocalPlay(week + 10 * min, week + 14 * min, 4 * min))
        val spotify = listOf(SpotifyPlay(playedAtMs = week + 19 * min, durationMs = 6 * min))
        // 6 minutes back from 19 would be 13, but until 14 PixlAudio was playing.
        assertThat(WeeklyMinutes.totalMs(local, spotify, week, now)).isEqualTo(9 * min)
    }

    @Test
    fun `a long mirrored song skipped early adds nothing`() {
        val local = listOf(LocalPlay(week + 60 * min, week + 61 * min, 1 * min))
        val spotify = listOf(SpotifyPlay(playedAtMs = week + 61 * min, durationMs = 20 * min))
        assertThat(WeeklyMinutes.totalMs(local, spotify, week, now)).isEqualTo(1 * min)
    }

    @Test
    fun `the play log survives, also one a release build had scrambled`() {
        val log = SpotifyPlayLog("me", listOf(SpotifyPlayLog.Play("t1", now, 200_000L)))
        assertThat(SpotifyPlayLog.decode(log.encode())).isEqualTo(log)
        assertThat(SpotifyPlayLog.decode("[{\"a\":\"t1\",\"b\":$now,\"c\":200000},{\"a\":\"x\"}]")).isEqualTo(log.copy(owner = null))
        for (broken in listOf(null, "", "7", "{}")) assertThat(SpotifyPlayLog.decode(broken)).isEqualTo(SpotifyPlayLog())
    }

    @Test
    fun `minutes round down`() {
        assertThat(WeeklyMinutes.minutes(119_999)).isEqualTo(1)
    }
}
