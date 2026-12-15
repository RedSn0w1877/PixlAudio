package com.theveloper.pixelplay.data.social

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.social.web.SpotifyBuddy
import org.junit.jupiter.api.Test

class FriendsMergeTest {
    private val now = 1_765_300_000_000L
    private val min = 60_000L
    private val week = "2026W50"

    private fun buddy(user: String, track: String, agoMs: Long) = SpotifyBuddy(
        userId = user, name = user.replaceFirstChar { it.uppercase() }, imageUrl = "img-$user",
        trackId = null, trackName = track, artistName = "Artist", albumName = null, artUrl = "art",
        contextName = null, timestampMs = now - agoMs
    )

    private fun status(title: String?, agoMs: Long, minutes: Int, playing: Boolean = true, wk: String = week) =
        ListeningStatus(wk, minutes, title, "Artist", null, (now - agoMs) / 1000, playing)

    @Test
    fun `a friend in both feeds is one row with minutes`() {
        val rows = FriendsMerge.merge(
            buddies = listOf(buddy("alice", "From Spotify", 20 * min)),
            pixl = listOf(PixlFriend("pl1", userId = "alice", name = "Alice", status = status("From PixlAudio", 1 * min, 300))),
            nowMs = now, weekKey = week, myUserId = "me"
        )
        assertThat(rows).hasSize(1)
        val row = rows[0]
        assertThat(row.onPixlAudio).isTrue()
        assertThat(row.title).isEqualTo("From PixlAudio") // newer
        assertThat(row.isLive).isTrue()
        assertThat(row.weekMinutes).isEqualTo(300)
    }

    @Test
    fun `the newer Spotify play wins`() {
        val rows = FriendsMerge.merge(
            listOf(buddy("alice", "From Spotify", 1 * min)),
            listOf(PixlFriend("pl1", userId = "alice", status = status("Old", 60 * min, 10, playing = false))),
            now, week, null
        )
        assertThat(rows[0].title).isEqualTo("From Spotify")
        assertThat(rows[0].isLive).isTrue()
    }

    @Test
    fun `Spotify-only friends have no minutes, last week's status reads as zero`() {
        val rows = FriendsMerge.merge(
            listOf(buddy("bob", "Song", 3 * 60 * min)),
            listOf(PixlFriend("pl2", userId = "carol", name = "Carol", status = status("Song", 2 * 24 * 60 * min, 900, playing = false, wk = "2026W49"))),
            now, week, null
        )
        val bob = rows.first { it.key == "bob" }
        val carol = rows.first { it.key == "carol" }
        assertThat(bob.weekMinutes).isNull()
        assertThat(bob.isLive).isFalse()
        assertThat(carol.weekMinutes).isEqualTo(0)
    }

    @Test
    fun `my own entries are left out and live friends come first`() {
        val rows = FriendsMerge.merge(
            listOf(buddy("me", "Mine", 0), buddy("old", "x", 90 * min), buddy("live", "y", 1 * min)),
            listOf(PixlFriend("plMe", userId = "me")),
            now, week, myUserId = "me"
        )
        assertThat(rows.map { it.key }).containsExactly("live", "old").inOrder()
    }

    @Test
    fun `leaderboard ranks minutes and includes me`() {
        val rows = FriendsMerge.merge(
            emptyList(),
            listOf(
                PixlFriend("a", userId = "a", name = "Ann", status = status(null, 1 * min, 120)),
                PixlFriend("b", userId = "b", name = "Ben", status = status(null, 1 * min, 480)),
            ),
            now, week, null
        )
        val board = FriendsMerge.leaderboard(rows, LeaderboardEntry("me", "You", null, 300, isMe = true))
        assertThat(board.map { it.name }).containsExactly("Ben", "You", "Ann").inOrder()
    }

    @Test
    fun `minor forward clock skew still counts as live`() {
        val rows = FriendsMerge.merge(
            buddies = listOf(buddy("alice", "Just started", -15_000L)),
            pixl = emptyList(),
            nowMs = now, weekKey = week, myUserId = null
        )
        assertThat(rows).hasSize(1)
        assertThat(rows[0].isLive).isTrue()
    }

    @Test
    fun `invite links parse`() {
        assertThat(FriendsStore.parsePlaylistId("https://open.spotify.com/playlist/37i9dQZF1DXcBWIGoYBM5M?si=abc"))
            .isEqualTo("37i9dQZF1DXcBWIGoYBM5M")
        assertThat(FriendsStore.parsePlaylistId("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M")).isEqualTo("37i9dQZF1DXcBWIGoYBM5M")
        assertThat(FriendsStore.parsePlaylistId("37i9dQZF1DXcBWIGoYBM5M")).isEqualTo("37i9dQZF1DXcBWIGoYBM5M")
        assertThat(FriendsStore.parsePlaylistId("hello")).isNull()
    }
}
