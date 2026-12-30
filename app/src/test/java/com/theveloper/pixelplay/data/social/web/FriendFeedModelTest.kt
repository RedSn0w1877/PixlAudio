package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class FriendFeedModelTest {
    private fun activity(user: String, playing: Boolean = false, atMs: Long? = NOW_MS - 60_000L, track: String = FakeSpotify.TRACK_ID) =
        FriendActivity(user, "spotify:track:$track", null, playing, atMs)

    private val connected = FriendFeedReducer.answered(FriendFeedModel(FriendFeedState.LOADING), ParsedFeed(listOf(activity("al"))), NOW_MS, 0L)

    @Test
    fun `restoring tells a new, an ended and a running sign-in apart`() {
        assertThat(FriendFeedReducer.restored(connected, connected = false, expired = false)).isEqualTo(FriendFeedModel())
        assertThat(FriendFeedReducer.restored(null, connected = true, expired = false).state).isEqualTo(FriendFeedState.LOADING)
        assertThat(FriendFeedReducer.restored(connected, connected = true, expired = false).state).isEqualTo(FriendFeedState.CONNECTED)
        val ended = FriendFeedReducer.restored(connected, connected = true, expired = true)
        assertThat(ended.state).isEqualTo(FriendFeedState.EXPIRED)
        assertThat(ended.activities).hasSize(1)
    }

    @Test
    fun `failures without friends show at once, with friends after the second`() {
        assertThat(FriendFeedReducer.failed(FriendFeedModel(FriendFeedState.LOADING)).state).isEqualTo(FriendFeedState.UNREACHABLE)
        val once = FriendFeedReducer.failed(connected)
        assertThat(once.state).isEqualTo(FriendFeedState.CONNECTED)
        assertThat(FriendFeedReducer.failed(once).state).isEqualTo(FriendFeedState.UNREACHABLE)
    }

    @Test
    fun `a push replaces that friend only, and an older one nothing`() {
        val two = FriendFeedReducer.answered(connected, ParsedFeed(listOf(activity("al"), activity("bo"))), NOW_MS, 0L)
        val pushed = FriendFeedReducer.pushed(two, activity("al", playing = true, atMs = NOW_MS), NOW_MS, 0L)
        assertThat(pushed.activities.associate { it.activity.username to it.activity.isPlaying }).containsExactly("al", true, "bo", false)
        assertThat(FriendFeedReducer.pushed(pushed, activity("al", atMs = NOW_MS - 5_000L), NOW_MS, 0L)).isEqualTo(pushed)
        assertThat(FriendFeedReducer.pushed(FriendFeedModel(), activity("al"), NOW_MS, 0L)).isEqualTo(FriendFeedModel())
    }

    @Test
    fun `a push is not undone by a poll that is a step behind`() {
        val pushed = FriendFeedReducer.pushed(connected, activity("al", playing = true, atMs = NOW_MS), NOW_MS, 0L)
        val polled = FriendFeedReducer.answered(pushed, ParsedFeed(listOf(activity("al", atMs = NOW_MS - 60_000L))), NOW_MS + 5_000L, 0L)
        assertThat(polled.activities.single().activity.isPlaying).isTrue()
        val later = FriendFeedReducer.answered(pushed, ParsedFeed(listOf(activity("al", atMs = NOW_MS - 60_000L))), NOW_MS + 180_000L, 0L)
        assertThat(later.activities.single().activity.isPlaying).isFalse()
    }

    @Test
    fun `Spotify's times are read on this phone's clock`() {
        fun atMs(offset: Long, stamped: Long) = FriendFeedReducer
            .answered(connected, ParsedFeed(listOf(activity("al", atMs = stamped))), NOW_MS, offset).activities.single().activity.timestampMs
        assertThat(atMs(offset = 600_000L, stamped = NOW_MS + 540_000L)).isEqualTo(NOW_MS - 60_000L)
        assertThat(atMs(offset = 5_000L, stamped = NOW_MS - 60_000L)).isEqualTo(NOW_MS - 60_000L)
        assertThat(atMs(offset = 0L, stamped = NOW_MS + 4_000L)).isEqualTo(NOW_MS)
    }

    @Test
    fun `the saved feed comes back as it was`() {
        val model = FriendFeedReducer.answered(
            connected, ParsedFeed(listOf(activity("al", playing = true), FriendActivity("bo", null, null, false, null))), NOW_MS, 0L
        )
        assertThat(FriendFeedCodec.decode(FriendFeedCodec.encode(model))).isEqualTo(model)
        for (broken in listOf(null, "", "[]", "{", """{"version":99,"updated":5}""", """{"version":1}""")) assertThat(FriendFeedCodec.decode(broken)).isNull()
    }

    @Test
    fun `the pace follows what is going on`() {
        val backoff = Backoff(5_000L, 300_000L, random = { 0.5 })
        fun next(model: FriendFeedModel, push: Boolean = false, retry: Long? = null) = FriendFeedCadence.nextDelayMs(model, push, retry, backoff)
        val live = FriendFeedReducer.pushed(connected, activity("al", playing = true, atMs = NOW_MS), NOW_MS, 0L)
        assertThat(next(FriendFeedModel())).isNull()
        assertThat(next(FriendFeedReducer.expired(connected))).isNull()
        assertThat(next(live)).isEqualTo(FriendFeedCadence.LIVE_MS)
        assertThat(next(live, push = true)).isEqualTo(FriendFeedCadence.PUSHED_MS)
        assertThat(next(connected)).isEqualTo(FriendFeedCadence.QUIET_MS)
        assertThat(next(FriendFeedReducer.failed(connected))).isEqualTo(5_000L)
        assertThat(next(FriendFeedReducer.failed(connected), retry = 45_000L)).isEqualTo(45_000L)
    }

    @Test
    fun `generated usernames aren't shown as names`() {
        assertThat(FriendFeedAssembler.standInName("anna.b")).isEqualTo("anna.b")
        assertThat(FriendFeedAssembler.standInName("31xk4q9v2m7hj5c8zt6wr3yb1n")).isEqualTo(FriendFeedAssembler.UNKNOWN_NAME)
        assertThat(FriendFeedAssembler.standInName("1185903410")).isEqualTo(FriendFeedAssembler.UNKNOWN_NAME)
    }
}
