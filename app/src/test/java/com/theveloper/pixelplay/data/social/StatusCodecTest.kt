package com.theveloper.pixelplay.data.social

import com.google.common.truth.Truth.assertThat
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.jupiter.api.Test

class StatusCodecTest {

    private val status = ListeningStatus(
        weekKey = "2026W50",
        weekMinutes = 734,
        title = "Midnight City",
        artist = "M83",
        trackId = "1eyzqe2QqGZUmfcPZtrIyt",
        updatedAtSec = 1_765_300_000L,
        isPlaying = true
    )

    @Test
    fun `round trip`() {
        val text = StatusCodec.encode(status)
        assertThat(text).startsWith("🎧 Midnight City — M83 · 734 min this week ⟦pxa1")
        assertThat(StatusCodec.decode(text)).isEqualTo(status)
    }

    @Test
    fun `not playing reads as last played`() {
        val paused = status.copy(isPlaying = false)
        val text = StatusCodec.encode(paused)
        assertThat(text).startsWith("Last played: Midnight City")
        assertThat(StatusCodec.decode(text)).isEqualTo(paused)
    }

    @Test
    fun `nothing played yet still carries minutes`() {
        val empty = status.copy(title = null, artist = null, trackId = null, weekMinutes = 0, isPlaying = false)
        val decoded = StatusCodec.decode(StatusCodec.encode(empty))!!
        assertThat(decoded.weekMinutes).isEqualTo(0)
        assertThat(decoded.title).isNull()
    }

    @Test
    fun `never longer than Spotify's 300 characters`() {
        val long = status.copy(title = "A".repeat(500), artist = "B".repeat(200))
        val text = StatusCodec.encode(long)
        assertThat(text.length).isAtMost(StatusCodec.MAX_LENGTH)
        val decoded = StatusCodec.decode(text)!!
        assertThat(decoded.weekMinutes).isEqualTo(734)
        assertThat(decoded.trackId).isEqualTo(status.trackId)
    }

    @Test
    fun `reserved separators in titles are cleaned`() {
        val odd = status.copy(title = "Part 1 — Part 2 · live ⟦x⟧", artist = "A · B")
        val decoded = StatusCodec.decode(StatusCodec.encode(odd))!!
        assertThat(decoded.title).isEqualTo("Part 1 - Part 2 - live x")
        assertThat(decoded.artist).isEqualTo("A - B")
    }

    @Test
    fun `reads the HTML-escaped form Spotify returns`() {
        val text = StatusCodec.encode(status.copy(title = "Don't \"Stop\" & Go"))
        val escaped = text.replace("&", "&amp;").replace("\"", "&quot;").replace("'", "&#x27;")
        assertThat(StatusCodec.decode(escaped)!!.title).isEqualTo("Don't \"Stop\" & Go")
    }

    @Test
    fun `garbage is not a status`() {
        assertThat(StatusCodec.decode(null)).isNull()
        assertThat(StatusCodec.decode("my favourite songs")).isNull()
        assertThat(StatusCodec.decode("⟦pxa1 w=nope m=1⟧")).isNull()
        assertThat(StatusCodec.decode("⟦pxa1 w=2026W50 m=-3⟧")).isNull()
        assertThat(StatusCodec.decode("⟦pxa1 w=2026W50 m=12")).isNull()
    }

    @Test
    fun `status playlists are recognised`() {
        assertThat(StatusCodec.isStatusPlaylist(StatusCodec.STATUS_PLAYLIST_NAME, null)).isTrue()
        assertThat(StatusCodec.isStatusPlaylist("renamed", StatusCodec.encode(status))).isTrue()
        assertThat(StatusCodec.isStatusPlaylist("Road trip", "songs for the car")).isFalse()
    }

    @Test
    fun `iso weeks start on Monday`() {
        val zone = ZoneId.of("America/New_York")
        fun ms(y: Int, mo: Int, d: Int, h: Int = 12) = LocalDateTime.of(y, mo, d, h, 0).atZone(zone).toInstant().toEpochMilli()
        // Sunday 2026-12-13 and Monday 2026-12-14 are in different weeks.
        assertThat(WeekKey.of(ms(2026, 12, 13), zone)).isEqualTo("2026W50")
        assertThat(WeekKey.of(ms(2026, 12, 14), zone)).isEqualTo("2026W51")
        assertThat(WeekKey.startOf(ms(2026, 12, 13, 23), zone)).isEqualTo(ms(2026, 12, 7, 0))
        // Week 1 of 2027 starts on Monday 2027-01-04; Friday 2027-01-01 still belongs to 2026's last week.
        assertThat(WeekKey.of(ms(2027, 1, 1), zone)).isEqualTo("2026W53")
    }

    @Test
    fun `week start survives a DST change`() {
        val zone = ZoneId.of("America/New_York")
        // DST ended Sunday 2026-11-01; Monday 2026-10-26 00:00 is the start of that week.
        val sunday = LocalDateTime.of(2026, 11, 1, 18, 0).atZone(zone).toInstant().toEpochMilli()
        val monday = LocalDateTime.of(2026, 10, 26, 0, 0).atZone(zone).toInstant().toEpochMilli()
        assertThat(WeekKey.startOf(sunday, zone)).isEqualTo(monday)
    }
}
