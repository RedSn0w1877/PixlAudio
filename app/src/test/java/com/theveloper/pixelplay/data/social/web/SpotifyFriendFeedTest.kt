package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.social.web.FakeSpotify.Companion.feedJson
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/** The whole feed, from the saved sign-in to what the screen gets, against a scripted Spotify and a virtual clock. */
@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyFriendFeedTest {
    private val session = FakeSession()
    private val spotify = FakeSpotify()
    private val sockets = FakeSockets()
    private val feedFile = FakeText()
    private val detailsFile = FakeText()
    private val networkBack = MutableSharedFlow<Unit>()
    private val home = Any()
    private val friendsScreen = Any()

    private fun TestScope.clock(): () -> Long = { NOW_MS + currentTime }

    private fun TestScope.feed(push: Boolean = false): SpotifyFriendFeed {
        spotify.healthy(clock())
        return build(push)
    }

    private fun TestScope.build(push: Boolean = false): SpotifyFriendFeed {
        val still = { 0.5 }
        val tokens = WebPlayerTokenProvider(session, spotify, clock())
        val api = SpclientApi(tokens, spotify, clock())
        return SpotifyFriendFeed(
            session = session, tokens = tokens, api = api,
            directory = FriendDirectory(api, detailsFile, backgroundScope, now = clock()),
            push = if (push) FriendPushChannel(tokens, api, sockets, Backoff(5_000L, 120_000L, random = still), clock()) else null,
            store = feedFile, networkBack = networkBack, scope = backgroundScope,
            io = StandardTestDispatcher(testScheduler), backoff = Backoff(5_000L, 300_000L, random = still), now = clock(),
        )
    }

    private fun TestScope.wait(ms: Long) { advanceTimeBy(ms); runCurrent() }

    @Test
    fun `friends show with names and covers`() = runTest {
        val feed = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS), Triple("bob", false, NOW_MS - 3_600_000L))) }
        feed.setVisible(home, true)
        wait(2_000L)
        val shown = feed.feed.value
        assertThat(shown.state).isEqualTo(FriendFeedState.CONNECTED)
        assertThat(shown.buddies.map { it.name }).containsExactly("Alice Name", "Bob Name").inOrder()
        assertThat(shown.buddies[0].trackName).isEqualTo("Prelude No. 11")
        assertThat(shown.buddies[0].isPlaying).isTrue()
        assertThat(shown.buddies[0].artUrl).contains("b273")
        assertThat(spotify.count("/metadata/")).isEqualTo(1) // the same song, looked up once
    }

    @Test
    fun `a failed lookup still shows the friend, and is tried again`() = runTest {
        val feed = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        spotify.on("/metadata/", 500)
        spotify.offline("/profile/")
        feed.setVisible(home, true)
        wait(2_000L)
        val alice = feed.feed.value.buddies.single()
        assertThat(alice.name).isEqualTo("alice")
        assertThat(alice.nameKnown).isFalse()
        assertThat(alice.trackId).isNotNull()
        assertThat(alice.trackName).isNull()
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.CONNECTED)

        spotify.healthy(clock())
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        wait(95_000L)
        assertThat(feed.feed.value.buddies.single().trackName).isEqualTo("Prelude No. 11")
        assertThat(feed.feed.value.buddies.single().name).isEqualTo("Alice Name")
    }

    @Test
    fun `slow lookups don't hold up the list`() = runTest {
        val feed = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(*Array(30) { Triple("friend$it", false, NOW_MS) })) }
        feed.setVisible(home, true)
        // Clock, page, token, client token, feed: five answers of 50 ms, and none of the 31 lookups.
        wait(260L)
        assertThat(feed.feed.value.buddies).hasSize(30)
        assertThat(feed.feed.value.buddies.count { it.nameKnown }).isEqualTo(0)
    }

    @Test
    fun `each way of having no friends is its own state`() = runTest {
        session.cookie = null
        val feed = feed()
        feed.setVisible(home, true)
        wait(1_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.NOT_CONNECTED)
        assertThat(spotify.requests).isEmpty()

        session.signIn("cookie-1")
        assertThat(feed.signedIn()).isEqualTo(FriendFeedState.NOBODY)

        spotify.offline("/feed")
        feed.kick()
        wait(1_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.UNREACHABLE)

        spotify.on("/feed", 401)
        spotify.on("/api/token", 401)
        wait(60_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.EXPIRED)
    }

    @Test
    fun `an answer in an unknown shape is trouble, not an empty feed`() = runTest {
        val feed = feed()
        spotify.on("/feed", 200, """{"people":[]}""")
        feed.setVisible(home, true)
        wait(1_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.UNREACHABLE)
    }

    @Test
    fun `losing the connection keeps friends, says so, and recovers when it is back`() = runTest {
        val feed = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", false, NOW_MS))) }
        feed.setVisible(home, true)
        wait(2_000L)
        val updatedAt = feed.feed.value.updatedAtMs
        spotify.offline("/feed")
        wait(60_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.CONNECTED) // one miss isn't news
        wait(6_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.UNREACHABLE)
        assertThat(feed.feed.value.buddies).hasSize(1)
        assertThat(feed.feed.value.updatedAtMs).isEqualTo(updatedAt)

        wait(600_000L)
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", false, NOW_MS))) }
        networkBack.emit(Unit)
        wait(1_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.CONNECTED)
        assertThat(feed.feed.value.updatedAtMs).isGreaterThan(updatedAt)
    }

    @Test
    fun `a sudden empty answer is asked twice`() = runTest {
        val feed = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", false, NOW_MS))) }
        feed.setVisible(home, true)
        wait(2_000L)
        spotify.on("/feed", 200, "{}")
        wait(60_000L)
        assertThat(feed.feed.value.buddies).hasSize(1)
        wait(11_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.NOBODY)
        assertThat(feed.feed.value.buddies).isEmpty()
    }

    @Test
    fun `the last good friends are there at once after a restart`() = runTest {
        val first = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        first.setVisible(home, true)
        wait(5_000L)
        first.setVisible(home, false)

        spotify.offline("spotify")
        val second = build()
        runCurrent()
        val shown = second.feed.value
        assertThat(shown.ready).isTrue()
        assertThat(shown.state).isEqualTo(FriendFeedState.CONNECTED)
        assertThat(shown.buddies.single().name).isEqualTo("Alice Name")
        assertThat(shown.buddies.single().trackName).isEqualTo("Prelude No. 11")
        assertThat(shown.updatedAtMs).isEqualTo(first.feed.value.updatedAtMs)
    }

    @Test
    fun `asks faster while someone plays, and not at all while hidden`() = runTest {
        val feed = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        feed.setVisible(home, true)
        wait(1_000L)
        wait(5 * 60_000L)
        assertThat(spotify.count("/feed")).isIn(10..11)

        // Home to Friends: one visit.
        feed.setVisible(home, false)
        wait(500L)
        feed.setVisible(friendsScreen, true)
        val before = spotify.count("/feed")
        wait(10_000L)
        assertThat(spotify.count("/feed") - before).isAtMost(1)

        feed.setVisible(friendsScreen, false)
        wait(5_000L)
        val hidden = spotify.requests.size
        wait(60 * 60_000L)
        assertThat(spotify.requests).hasSize(hidden)
    }

    @Test
    fun `failures back off, and Retry-After is respected`() = runTest {
        val feed = feed()
        spotify.on("/feed", 500)
        feed.setVisible(home, true)
        wait(10 * 60_000L)
        assertThat(spotify.count("/feed")).isAtMost(8)

        val other = spotify.count("/feed")
        spotify.on("/feed", 429, "", "Retry-After" to "900")
        wait(5 * 60_000L + 1_000L)
        assertThat(spotify.count("/feed")).isEqualTo(other + 1)
        feed.kick()
        wait(1_000L)
        assertThat(spotify.count("/feed")).isEqualTo(other + 1)
    }

    @Test
    fun `a fresh sign-in is used at once, also before any surface shows`() = runTest {
        session.expired = true
        val feed = feed()
        runCurrent()
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.EXPIRED)
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        session.signIn("cookie-2")
        assertThat(feed.signedIn()).isEqualTo(FriendFeedState.CONNECTED)
        runCurrent()
        assertThat(feed.feed.value.buddies).hasSize(1)
    }

    @Test
    fun `an answer from before signing out is thrown away, and nothing stays on the phone`() = runTest {
        val feed = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        feed.setVisible(home, true)
        wait(5_000L)
        assertThat(feedFile.text).contains("alice")
        feed.kick()
        runCurrent()
        session.cookie = null
        feed.onSignedOut()
        wait(5_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.NOT_CONNECTED)
        assertThat(feed.feed.value.buddies).isEmpty()
        assertThat(feedFile.text).isNull()
        assertThat(detailsFile.text.orEmpty()).doesNotContain("alice")
    }

    // ─── A sign-in that ended ────────────────────────────────────────────────────────────

    /** Friends known from before, and a cookie Spotify refuses from now on. */
    private fun TestScope.endedWithFriends(): SpotifyFriendFeed {
        val feed = feed(push = true)
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", false, NOW_MS))) }
        spotify.on("/subscribe", 200, "{}")
        feed.setVisible(home, true)
        wait(2_000L)
        assertThat(feed.feed.value.buddies).hasSize(1)
        spotify.on("/api/token", 401)
        spotify.on("/feed", 401)
        feed.kick()
        wait(5_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.EXPIRED)
        return feed
    }

    @Test
    fun `an ended sign-in is not asked about on every visit, friends or not`() = runTest {
        val feed = endedWithFriends()
        assertThat(sockets.opened.all { it.closed }).isTrue()
        val tokens = spotify.count("/api/token")
        val opened = sockets.opened.size
        repeat(20) {
            feed.setVisible(home, false); wait(5_000L)
            feed.setVisible(home, true); wait(5_000L)
        }
        // 200 s of coming and going: before the first look back. Now two hours in one go.
        assertThat(spotify.count("/api/token")).isEqualTo(tokens)
        wait(2 * 60 * 60_000L)
        // Each look back sends the cookie twice.
        assertThat(spotify.count("/api/token") - tokens).isAtMost(6)
        assertThat(sockets.opened.size).isEqualTo(opened)
        assertThat(feed.feed.value.buddies).hasSize(1)
    }

    @Test
    fun `a sign-in Spotify was wrong about recovers with the screen open`() = runTest {
        val feed = endedWithFriends()
        val opened = sockets.opened.size
        spotify.healthy(clock())
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS), Triple("bob", false, NOW_MS))) }
        wait(5 * 60_000L + 2_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.CONNECTED)
        assertThat(feed.feed.value.buddies).hasSize(2)
        assertThat(session.expired).isFalse()
        wait(1_000L)
        assertThat(sockets.opened.size).isGreaterThan(opened) // live updates are back too
    }

    @Test
    fun `signing in again is used at once, even with the same cookie`() = runTest {
        val feed = endedWithFriends()
        spotify.healthy(clock())
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        session.signIn("cookie-1")
        assertThat(feed.signedIn()).isEqualTo(FriendFeedState.CONNECTED)
    }

    @Test
    fun `storage that won't open yet is no missing sign-in`() = runTest {
        val first = feed()
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        first.setVisible(home, true)
        wait(5_000L)
        first.setVisible(home, false)
        wait(5_000L)

        session.readable = false
        val second = build()
        runCurrent()
        assertThat(second.feed.value.buddies).hasSize(1)
        second.setVisible(friendsScreen, true)
        wait(20_000L)
        assertThat(second.feed.value.state).isEqualTo(FriendFeedState.UNREACHABLE)
        assertThat(second.feed.value.buddies).hasSize(1)

        session.readable = true
        wait(60_000L)
        assertThat(second.feed.value.state).isEqualTo(FriendFeedState.CONNECTED)
    }

    // ─── Pushes ──────────────────────────────────────────────────────────────────────────

    private fun pushFrame(user: String, playing: Boolean, atMs: Long) =
        """{"type":"message","uri":"hm://listening-activity/x","payloads":[{"username":"$user","activity":{"uri":"spotify:track:${FakeSpotify.TRACK_ID}","isPlaying":$playing,"timestamp":$atMs}}]}"""

    @Test
    fun `a push shows at once, and polling slows down once pushes really come`() = runTest {
        val feed = feed(push = true)
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", false, NOW_MS - 600_000L))) }
        spotify.on("/subscribe", 200, """{"activities":[{"username":"alice"}]}""")
        feed.setVisible(home, true)
        wait(2_000L)
        val socket = sockets.opened.single()
        socket.hello("abc")
        wait(200L)
        assertThat(spotify.requests.last { "/subscribe" in it.url }.jsonBody).contains("\"connectionId\":\"abc\"")
        socket.text(pushFrame("alice", true, NOW_MS + currentTime))
        wait(100L)
        assertThat(feed.feed.value.buddies.single().isPlaying).isTrue()

        feed.setVisible(home, false)
        wait(5_000L)
        assertThat(socket.closed).isTrue()
    }

    @Test
    fun `an unstable socket gives up, polling doesn't`() = runTest {
        val feed = feed(push = true)
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        feed.setVisible(home, true)
        repeat(60) {
            wait(20_000L)
            sockets.opened.lastOrNull()?.events?.trySend(SocketEvent.Closed(null))
        }
        assertThat(sockets.opened.size).isEqualTo(6)
        assertThat(spotify.count("/feed")).isAtLeast(35)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.CONNECTED)
    }

    @Test
    fun `nobody to hear about, no socket`() = runTest {
        val feed = feed(push = true)
        feed.setVisible(home, true)
        wait(120_000L)
        assertThat(feed.feed.value.state).isEqualTo(FriendFeedState.NOBODY)
        assertThat(sockets.opened).isEmpty()
    }

    @Test
    fun `the developer check walks every stage without giving anything away`() = runTest {
        spotify.healthy(clock())
        spotify.on("/feed") { WebResponse(200, feedJson(Triple("alice", true, NOW_MS))) }
        spotify.on("/subscribe", 200, "{}")
        val run = async { FriendFeedDiagnostics(session, spotify, sockets, clock()).run() }
        wait(1_500L)
        sockets.opened.single().hello()
        wait(1_000L)
        val stages = run.await()
        assertThat(stages.filterNot { it.ok }).isEmpty()
        val text = stages.joinToString { it.name + it.detail }
        assertThat(text).contains("1 friends, 1 playing now")
        for (secret in listOf("cookie-1", "token-1", "alice", "Alice", "Prelude")) assertThat(text).doesNotContain(secret)
        assertThat(sockets.opened.single().closed).isTrue()
    }
}
