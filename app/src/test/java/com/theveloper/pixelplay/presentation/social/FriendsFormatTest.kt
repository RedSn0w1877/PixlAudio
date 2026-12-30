package com.theveloper.pixelplay.presentation.social

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class FriendsFormatTest {
    @Test
    fun minutes() {
        assertThat(FriendsFormat.minutes(0)).isEqualTo("0 min")
        assertThat(FriendsFormat.minutes(42)).isEqualTo("42 min")
        assertThat(FriendsFormat.minutes(120)).isEqualTo("2 h")
        assertThat(FriendsFormat.minutes(734)).isEqualTo("12 h 14 min")
    }

    @Test
    fun ago() {
        val now = 10_000_000_000L
        assertThat(FriendsFormat.ago(now, now - 20_000)).isEqualTo("now")
        assertThat(FriendsFormat.ago(now, now - 12 * 60_000L)).isEqualTo("12 min ago")
        assertThat(FriendsFormat.ago(now, now - 3 * 3_600_000L)).isEqualTo("3 h ago")
        assertThat(FriendsFormat.ago(now, now - 50 * 3_600_000L)).isEqualTo("2 d ago")
        assertThat(FriendsFormat.ago(now, null)).isEmpty()
    }

    @Test
    fun `a song without details still says something`() {
        assertThat(FriendsFormat.song("Midnight City", "M83", true)).isEqualTo("Midnight City · M83")
        assertThat(FriendsFormat.song("Midnight City", "", true)).isEqualTo("Midnight City")
        assertThat(FriendsFormat.song(null, null, true)).isEqualTo("Listening on Spotify")
        assertThat(FriendsFormat.song(null, null, false)).isEqualTo("Listened on Spotify")
    }

    @Test
    fun `the age only shows once it means something`() {
        val now = 1_765_300_000_000L
        assertThat(FriendsFormat.updated(now, now - 60_000L)).isEmpty()
        assertThat(FriendsFormat.updated(now, 0L)).isEmpty()
        assertThat(FriendsFormat.updated(now, now - 12 * 60_000L)).isEqualTo("Updated 12 min ago")
    }
}
