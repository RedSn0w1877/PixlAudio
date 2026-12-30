package com.theveloper.pixelplay.data.social

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.social.web.SpotifyBuddy
import org.junit.jupiter.api.Test

class FriendsMergeTest {
    private val now = 1_765_300_000_000L
    private val min = 60_000L
    private val week = "2026W50"

    private fun buddy(user: String, track: String?, agoMs: Long, playing: Boolean = true, confirmedAgoMs: Long = 0L) = SpotifyBuddy(
        userId = user, name = user.replaceFirstChar { it.uppercase() }, imageUrl = "img-$user",
        trackId = null, trackName = track, artistName = "Artist", albumName = null, artUrl = "art",
        timestampMs = now - agoMs, isPlaying = playing, confirmedAtMs = now - confirmedAgoMs
    )

    private fun status(title: String?, agoMs: Long, minutes: Int, playing: Boolean = true, wk: String = week) =
        ListeningStatus(wk, minutes, title, "Artist", null, (now - agoMs) / 1000, playing)

    @Test
    fun `a friend in both feeds is one row with minutes`() {
        val rows = FriendsMerge.merge(
            buddies = listOf(buddy("alice", "From Spotify", 20 * min, playing = false)),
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
            listOf(buddy("bob", "Song", 3 * 60 * min, playing = false)),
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
            listOf(buddy("me", "Mine", 0), buddy("old", "x", 90 * min, playing = false), buddy("live", "y", 1 * min)),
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

    private fun mergeOne(buddy: SpotifyBuddy, status: ListeningStatus? = null) = FriendsMerge.merge(
        listOf(buddy), listOfNotNull(status?.let { PixlFriend("pl1", userId = buddy.userId, name = "Alice", status = it) }), now, week, null
    ).single()

    @Test
    fun `live is what Spotify says, not how recent the song is`() {
        assertThat(mergeOne(buddy("a", "Just stopped", 1 * min, playing = false)).isLive).isFalse()
        assertThat(mergeOne(buddy("a", "A long mix", 90 * min, playing = true)).isLive).isTrue()
        assertThat(mergeOne(buddy("a", "Left on since yesterday", 20 * 60 * min, playing = true)).isLive).isFalse()
    }

    @Test
    fun `a playing friend from an old answer isn't live any more`() {
        assertThat(mergeOne(buddy("a", "x", 1 * min, playing = true, confirmedAgoMs = 4 * min)).isLive).isTrue()
        assertThat(mergeOne(buddy("a", "x", 1 * min, playing = true, confirmedAgoMs = 6 * min)).isLive).isFalse()
    }

    @Test
    fun `what plays now beats a newer song that stopped`() {
        val row = mergeOne(buddy("a", "On Spotify", 3 * min, playing = true), status("In PixlAudio", 1 * min, 10, playing = false))
        assertThat(row.title).isEqualTo("On Spotify")
        assertThat(row.isLive).isTrue()
        val other = mergeOne(buddy("a", "On Spotify", 1 * min, playing = false), status("In PixlAudio", 4 * min, 10, playing = true))
        assertThat(other.title).isEqualTo("In PixlAudio")
        assertThat(other.isLive).isTrue()
    }

    @Test
    fun `Spotify saying since then that this very song stopped ends it`() {
        fun live(buddy: SpotifyBuddy, status: ListeningStatus) = FriendsMerge.merge(
            listOf(buddy), listOf(PixlFriend("pl1", userId = "alice", name = "Alice", status = status)), now, week, null
        ).single().isLive
        val stoppedNow = buddy("alice", "Song", 1 * min, playing = false)
        assertThat(live(stoppedNow, status("Song", 4 * min, 10))).isFalse()
        // Another song, or an older report, says nothing about this one.
        assertThat(live(stoppedNow, status("Other", 4 * min, 10))).isTrue()
        assertThat(live(buddy("alice", "Song", 6 * min, playing = false), status("Song", 4 * min, 10))).isTrue()
    }

    @Test
    fun `the same song keeps its cover`() {
        val row = mergeOne(buddy("a", "Same Song", 4 * min), status("same song", 1 * min, 10))
        assertThat(row.artUrl).isEqualTo("art")
        assertThat(row.activeAtMs).isEqualTo((now - 1 * min) / 1000 * 1000)
        assertThat(mergeOne(buddy("a", "One", 4 * min), status("Two", 1 * min, 10)).artUrl).isNull()
    }

    @Test
    fun `a friend whose song has no details yet is still a friend`() {
        val row = mergeOne(buddy("a", null, 1 * min))
        assertThat(row.title).isNull()
        assertThat(row.hasPlayed).isTrue()
        assertThat(row.isLive).isTrue()
    }

    @Test
    fun `nobody is listed twice, whatever the feeds say`() {
        val rows = FriendsMerge.merge(
            listOf(buddy("Alice", "x", 1 * min), buddy("alice", "y", 2 * min)),
            listOf(
                PixlFriend("plOld", userId = "alice", status = status("Old", 9 * 24 * 60 * min, 900, wk = "2026W48")),
                PixlFriend("plNew", userId = "alice", status = status("New", 30 * min, 42)),
                PixlFriend("plX", userId = "bob", status = status("B", 30 * min, 5)),
                PixlFriend("plY", userId = "bob", status = status("B", 40 * min, 4)),
            ),
            now, week, null
        )
        assertThat(rows.map { it.key.lowercase() }).containsExactly("alice", "bob")
        assertThat(rows.first { it.key.equals("alice", true) }.weekMinutes).isEqualTo(42)
        assertThat(rows.first { it.key.equals("alice", true) }.playlistId).isEqualTo("plNew")
    }

    @Test
    fun `a stand-in name gives way to the one PixlAudio knows`() {
        val row = mergeOne(buddy("a", "x", 0L).copy(name = "Spotify friend", nameKnown = false), status("x", 0L, 1))
        assertThat(row.name).isEqualTo("Alice")
    }

    @Test
    fun `a status never steps back to one Spotify served late`() {
        val held = status("New", 1 * min, 50)
        assertThat(FriendsRepository.newerStatus(held, status("Old", 6 * min, 48))).isEqualTo(held)
        assertThat(FriendsRepository.newerStatus(held, status("Older week", 0L, 900, wk = "2026W49"))).isEqualTo(held)
        assertThat(FriendsRepository.newerStatus(held, null)).isEqualTo(held)
        val monday = status("Next", 1 * min, 0, wk = "2026W51")
        assertThat(FriendsRepository.newerStatus(held, monday)).isEqualTo(monday)
    }

    @Test
    fun `the saved friends list survives, also one a release build had scrambled`() {
        val friends = listOf(
            PixlFriend("37i9dQZF1DXcBWIGoYBM5M", "alice", "Alice", null, status("Song", 1 * min, 7), now),
            PixlFriend("47i9dQZF1DXcBWIGoYBM5M"),
        )
        assertThat(PixlFriendsCodec.decode(PixlFriendsCodec.encode(friends))).isEqualTo(friends)
        assertThat(PixlFriendsCodec.decode("""[{"a":"37i9dQZF1DXcBWIGoYBM5M","b":"alice","c":"Alice","e":{"a":"2026W50","b":7},"f":5}]"""))
            .containsExactly(PixlFriend("37i9dQZF1DXcBWIGoYBM5M"))
        for (broken in listOf(null, "", "{}", "[1,null]")) assertThat(PixlFriendsCodec.decode(broken)).isEmpty()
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
