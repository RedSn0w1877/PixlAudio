package com.theveloper.pixelplay.data.social

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.network.spotify.SpotifyPlaylistMeta
import com.theveloper.pixelplay.data.social.web.SpotifyFriendFeed
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.SpotifyResult
import androidx.media3.common.MediaItem
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

/** The status playlists: reading friends' and taking one's own "playing" back. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendsStatusTest {

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    // ─── Reading friends' ────────────────────────────────────────────────────────────────

    private val answers = HashMap<String, SpotifyResult<SpotifyPlaylistMeta>>()
    private val asked = ArrayList<String>()

    private fun repository(vararg ids: String): FriendsRepository {
        val spotify = mockk<SpotifyRepository> {
            coEvery { fetchPlaylistMeta(any()) } answers { firstArg<String>().let { asked += it; answers.getValue(it) } }
        }
        val store = mockk<FriendsStore>(relaxed = true) { every { friends } returns MutableStateFlow(ids.map { PixlFriend(it) }) }
        return FriendsRepository(mockk<SpotifyFriendFeed>(relaxed = true), mockk(relaxed = true), mockk(relaxed = true), store, spotify)
    }

    private val fine: SpotifyResult<SpotifyPlaylistMeta> = SpotifyResult.Ok(mockk(relaxed = true))

    @Test
    fun `one playlist with a server error doesn't cost the friends behind it`() = runTest {
        answers["a"] = SpotifyResult.ServerError(500, null)
        answers["b"] = fine
        answers["c"] = SpotifyResult.ServerError(410, null)
        answers["d"] = fine
        repository("a", "b", "c", "d").refreshStatuses()
        assertThat(asked).containsExactly("a", "b", "c", "d").inOrder()
    }

    @Test
    fun `Spotify being down, or no connection, ends the round`() = runTest {
        for (id in listOf("a", "b", "c", "d")) answers[id] = SpotifyResult.ServerError(503, null)
        repository("a", "b", "c", "d").refreshStatuses()
        assertThat(asked).containsExactly("a", "b").inOrder()
        asked.clear()
        answers["a"] = SpotifyResult.NetworkError(IOException())
        repository("a", "b").refreshStatuses()
        assertThat(asked).containsExactly("a")
    }

    // ─── One's own ───────────────────────────────────────────────────────────────────────

    private val written = ArrayList<ListeningStatus>()
    private var writes: () -> Boolean = { true }
    private val signedIn = MutableStateFlow(true)

    private fun TestScope.publisher(): StatusPublisher {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val spotify = mockk<SpotifyRepository> {
            coEvery { updatePlaylistDescription("mine", any()) } answers {
                if (writes()) { written += StatusCodec.decode(secondArg())!!; SpotifyResult.Ok(mockk()) } else SpotifyResult.NetworkError(IOException())
            }
        }
        coEvery { spotify.findOwnPlaylists(any()) } returns SpotifyResult.Ok(emptyList())
        val auth = mockk<SpotifyAuthManager> {
            every { isLoggedIn } returns signedIn
            every { missingScopes(any()) } returns emptySet()
        }
        val settings = mockk<ListeningShareSettings>(relaxed = true) {
            every { statusPlaylistId } returns MutableStateFlow("mine")
            every { lastStatus() } returns null
        }
        return StatusPublisher(spotify, auth, settings, mockk { coEvery { minutesThisWeek(any()) } returns 42 })
    }

    private fun song(id: String) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(androidx.media3.common.MediaMetadata.Builder().setTitle("Song $id").setArtist("Artist").build()).build()

    private fun TestScope.playing(): StatusPublisher = publisher().also {
        it.setAllowed(true)
        it.onPlayback(song("a"), true)
        advanceTimeBy(StatusPublisher.SONG_SETTLE_MS + 1_000L)
        assertThat(written.last().isPlaying).isTrue()
    }

    @Test
    fun `switching sharing off or going private takes the song back at once`() = runTest {
        val publisher = playing()
        publisher.onPlayback(song("b"), true) // not told yet
        publisher.setAllowed(false)
        advanceTimeBy(500L)
        val last = written.last()
        assertThat(last.isPlaying).isFalse()
        assertThat(last.title).isEqualTo("Song a")
        val count = written.size
        publisher.onPlayback(song("c"), true)
        advanceTimeBy(20 * 60_000L)
        assertThat(written).hasSize(count)
        // Sharing again says what is true by then.
        publisher.setAllowed(true)
        advanceTimeBy(2_000L)
        assertThat(written.last().title).isEqualTo("Song c")
        assertThat(written.last().isPlaying).isTrue()
        publisher.onPlaybackEnded() // no refresher left behind
    }

    @Test
    fun `the service ending doesn't wait out the pause`() = runTest {
        val publisher = playing()
        publisher.onPlayback(song("a"), false)
        publisher.onPlaybackEnded()
        advanceTimeBy(500L)
        assertThat(written.last().isPlaying).isFalse()
        val count = written.size
        publisher.onPlaybackEnded()
        advanceTimeBy(500L)
        assertThat(written).hasSize(count)
    }

    @Test
    fun `it is tried a few times, unless sharing is on again`() = runTest {
        val publisher = playing()
        var failures = 2
        writes = { failures-- <= 0 }
        publisher.setAllowed(false)
        advanceTimeBy(5 * 60_000L)
        assertThat(written.last().isPlaying).isFalse()
    }

    @Test
    fun `signed out, nothing can be written`() = runTest {
        val publisher = playing()
        val count = written.size
        signedIn.value = false
        publisher.setAllowed(false)
        publisher.onSignedOut()
        runCurrent()
        advanceTimeBy(60_000L)
        assertThat(written).hasSize(count)
    }

    @Test
    fun `only a status that says playing needs taking back`() {
        val playing = StatusCodec.encode(ListeningStatus("2026W50", 7, "Song", "Artist", null, 1_000L, true))
        val stopped = StatusCodec.decode(StatusPublisher.stoppedVersionOf(playing, 5_000_000L))!!
        assertThat(stopped).isEqualTo(ListeningStatus("2026W50", 7, "Song", "Artist", null, 5_000L, false))
        assertThat(StatusPublisher.stoppedVersionOf(StatusCodec.encode(stopped), 6_000_000L)).isNull()
        assertThat(StatusPublisher.stoppedVersionOf(null, 0L)).isNull()
        assertThat(StatusPublisher.stoppedVersionOf("My playlist", 0L)).isNull()
    }
}
