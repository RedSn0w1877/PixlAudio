package com.theveloper.pixelplay.data.social

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.network.spotify.SpotifyPlaylist
import com.theveloper.pixelplay.data.network.spotify.SpotifyPlaylistMeta
import com.theveloper.pixelplay.data.network.spotify.SpotifyPlaylistOwner
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.spotify.SpotifyResult
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test

/** Friends hold the link of one playlist. When Spotify has nothing behind it, they must not lose sight of the listener. */
@OptIn(ExperimentalCoroutinesApi::class)
class StatusPlaylistRecoveryTest {

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    /** Status playlists in the listener's library by id, with what was last written. */
    private val library = linkedMapOf("old" to "")
    private val deleted = HashSet<String>()
    private var restorable = true
    /** What Spotify does with a deleted one: back in the library, but nobody else can open it. */
    private var comesBackPrivate = false
    private val privateOnes = HashSet<String>()
    /** The sign-in is new enough to change those. */
    private var mayChangePrivate = true
    private var refused = 0
    /** The connection breaks right after a playlist was taken back. */
    private var breaksAfterRestore = false
    private var broken = false
    private var wrongAnswers = 0
    private var ownerOfOld = "me"
    private val link = MutableStateFlow<String?>("old")
    private var others = emptyList<String>()
    private var lost = emptyList<String>()
    private var checkedAt = 0L
    private val toldToInvite = MutableStateFlow(false)
    private val gone = SpotifyResult.NotFound("Resource not found")

    private val spotify = mockk<SpotifyRepository> {
        coEvery { myUserId() } returns "me"
        coEvery { updatePlaylistDescription(any(), any(), any()) } answers {
            val id = firstArg<String>()
            when {
                broken -> { broken = false; SpotifyResult.NetworkError(java.io.IOException()) }
                wrongAnswers > 0 -> { wrongAnswers--; gone }
                id !in library -> gone
                id in privateOnes && !mayChangePrivate -> SpotifyResult.Forbidden("Insufficient client scope")
                else -> { library[id] = secondArg(); if (thirdArg()) privateOnes -= id; SpotifyResult.Ok(mockk()) }
            }
        }
        coEvery { fetchPlaylistMeta(any()) } answers {
            val id = firstArg<String>()
            val owner = if (id == "old") ownerOfOld else "me"
            if (id in library || owner != "me") SpotifyResult.Ok(SpotifyPlaylistMeta(owner = SpotifyPlaylistOwner(owner))) else gone
        }
        coEvery { restorePlaylist(any()) } answers {
            firstArg<String>().let {
                if (restorable && deleted.remove(it)) {
                    library[it] = ""
                    if (comesBackPrivate) privateOnes += it
                    broken = breaksAfterRestore
                }
            }
            SpotifyResult.Ok(mockk())
        }
        coEvery { findOwnPlaylists(any()) } answers { SpotifyResult.Ok(library.keys.toList()) }
        coEvery { createStatusPlaylist(any(), any()) } answers {
            library["new"] = secondArg()
            SpotifyResult.Ok(SpotifyPlaylist(id = "new", name = firstArg()))
        }
    }

    private val settings = mockk<ListeningShareSettings>(relaxed = true) {
        every { statusPlaylistId } returns link
        every { setStatusPlaylistId(any()) } answers { link.value = firstArg() }
        every { otherStatusPlaylists } answers { others }
        every { otherStatusPlaylists = any() } answers { others = firstArg<List<String>>().distinct().takeLast(5) }
        every { lostStatusPlaylists } answers { lost }
        every { lostStatusPlaylists = any() } answers { lost = firstArg<List<String>>().distinct().takeLast(5) }
        every { othersCheckedAtMs } answers { checkedAt }
        every { othersCheckedAtMs = any() } answers { checkedAt = firstArg() }
        every { statusPlaylistRefusals } answers { refused }
        every { statusPlaylistRefusals = any() } answers { refused = firstArg() }
        every { setInviteAgain(any()) } answers { toldToInvite.value = firstArg() }
        every { lastStatus() } returns null
    }

    private fun song(id: String) = MediaItem.Builder().setMediaId(id)
        .setMediaMetadata(MediaMetadata.Builder().setTitle("Song $id").setArtist("Artist").build()).build()

    private fun titleIn(id: String): String? = library[id]?.let(StatusCodec::decode)?.title

    private fun TestScope.playing(): StatusPublisher {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        val auth = mockk<SpotifyAuthManager> {
            every { isLoggedIn } returns MutableStateFlow(true)
            every { missingScopes(any()) } returns emptySet()
        }
        return StatusPublisher(spotify, auth, settings, mockk { coEvery { minutesThisWeek(any()) } returns 42 }).also {
            it.setAllowed(true)
            it.onPlayback(song("a"), true)
            advanceTimeBy(StatusPublisher.SONG_SETTLE_MS + 1_000L)
        }
    }

    @Test
    fun `one deleted in Spotify is taken back, under the link friends have`() = runTest {
        library.remove("old")
        deleted += "old"
        val publisher = playing()
        assertThat(link.value).isEqualTo("old")
        assertThat(titleIn("old")).isEqualTo("Song a")
        assertThat(toldToInvite.value).isFalse()
        publisher.onPlaybackEnded()
    }

    @Test
    fun `taken back as a private one, it is made public again`() = runTest {
        library.remove("old")
        deleted += "old"
        comesBackPrivate = true
        val publisher = playing()
        assertThat(link.value).isEqualTo("old")
        assertThat(titleIn("old")).isEqualTo("Song a")
        assertThat(privateOnes).isEmpty()
        assertThat(refused).isEqualTo(0)
        publisher.onPlaybackEnded()
    }

    @Test
    fun `taken back, but not to be changed by this sign-in, another one takes over at once`() = runTest {
        library.remove("old")
        deleted += "old"
        comesBackPrivate = true
        mayChangePrivate = false
        val publisher = playing()
        assertThat(link.value).isEqualTo("new")
        assertThat(titleIn("new")).isEqualTo("Song a")
        assertThat(lost).containsExactly("old")
        assertThat(others).isEmpty()
        assertThat(toldToInvite.value).isTrue()

        // Signed in again since, with the right to: friends who hold the old link see the listener again.
        publisher.onSignedOut()
        mayChangePrivate = true
        publisher.onPlayback(song("b"), true)
        advanceTimeBy(StatusPublisher.SONG_SETTLE_MS + 1_000L)
        assertThat(titleIn("old")).isEqualTo("Song b")
        assertThat(privateOnes).isEmpty()
        assertThat(lost).isEmpty()
        assertThat(toldToInvite.value).isFalse()
        publisher.onPlaybackEnded()
    }

    @Test
    fun `a restart doesn't forget that it was gone`() = runTest {
        library.remove("old")
        restorable = false
        playing().onPlaybackEnded()
        assertThat(refused).isGreaterThan(0)
        assertThat(link.value).isEqualTo("old")

        // The app was closed meanwhile, and Spotify has brought it back as a private one.
        library["old"] = ""
        privateOnes += "old"
        val changeable = playing()
        assertThat(link.value).isEqualTo("old")
        assertThat(privateOnes).isEmpty()
        changeable.onPlaybackEnded()

        refused = 1
        privateOnes += "old"
        mayChangePrivate = false
        val locked = playing()
        assertThat(link.value).isEqualTo("new")
        assertThat(lost).containsExactly("old")
        assertThat(toldToInvite.value).isTrue()
        locked.onPlaybackEnded()
    }

    @Test
    fun `the connection breaking right after it was taken back doesn't leave it private`() = runTest {
        library.remove("old")
        deleted += "old"
        comesBackPrivate = true
        breaksAfterRestore = true
        val publisher = playing()
        assertThat(titleIn("old")).isNull()
        assertThat(refused).isEqualTo(1)
        advanceTimeBy(30_000L)
        assertThat(titleIn("old")).isEqualTo("Song a")
        assertThat(privateOnes).isEmpty()
        assertThat(refused).isEqualTo(0)
        publisher.onPlaybackEnded()
    }

    @Test
    fun `after a restart the wait begins anew`() = runTest {
        library.remove("old")
        restorable = false
        // Songs skipped one after another, then the app was closed.
        refused = 7
        val publisher = playing()
        advanceTimeBy(2 * 60_000L)
        assertThat(link.value).isEqualTo("old")
        advanceTimeBy(13 * 60_000L)
        assertThat(link.value).isEqualTo("new")
        publisher.onPlaybackEnded()
    }

    @Test
    fun `an earlier one restored by hand opens to friends as soon as a sign-in may do that`() = runTest {
        library["earlier"] = ""
        privateOnes += "earlier"
        mayChangePrivate = false
        val publisher = playing()
        assertThat(titleIn("old")).isEqualTo("Song a")
        assertThat(others).isEmpty()

        publisher.onSignedOut()
        mayChangePrivate = true
        publisher.onPlayback(song("b"), true)
        advanceTimeBy(StatusPublisher.SONG_SETTLE_MS + 1_000L)
        assertThat(titleIn("earlier")).isEqualTo("Song b")
        assertThat(privateOnes).isEmpty()
        assertThat(others).containsExactly("earlier")
        publisher.onPlaybackEnded()
    }

    @Test
    fun `reinstalled, a private one from the library is opened to friends`() = runTest {
        link.value = null
        privateOnes += "old"
        val publisher = playing()
        assertThat(link.value).isEqualTo("old")
        assertThat(titleIn("old")).isEqualTo("Song a")
        assertThat(privateOnes).isEmpty()
        assertThat(refused).isEqualTo(0)
        publisher.onPlaybackEnded()
    }

    @Test
    fun `however many private ones there are, one that friends can read is found or made`() = runTest {
        link.value = null
        mayChangePrivate = false
        privateOnes += "old"
        repeat(7) { library["p$it"] = ""; privateOnes += "p$it" }
        val publisher = playing()
        assertThat(link.value).isEqualTo("new")
        assertThat(titleIn("new")).isEqualTo("Song a")
        publisher.onPlaybackEnded()
    }

    @Test
    fun `a lost one that is back stays, though the connection breaks right after`() = runTest {
        library["new"] = ""
        link.value = "new"
        lost = listOf("old")
        coEvery { spotify.updatePlaylistDescription("old", any(), any()) } returnsMany listOf<SpotifyResult<okhttp3.ResponseBody>>(
            SpotifyResult.Ok(mockk()), SpotifyResult.NetworkError(java.io.IOException()),
        )
        val publisher = playing()
        assertThat(lost).isEmpty()
        assertThat(others).containsExactly("old")
        publisher.onPlaybackEnded()
    }

    @Test
    fun `one the listener made private is left that way`() = runTest {
        privateOnes += "old"
        val publisher = playing()
        assertThat(titleIn("old")).isEqualTo("Song a")
        assertThat(privateOnes).containsExactly("old")
        publisher.onPlaybackEnded()
    }

    @Test
    fun `two wrong rounds from Spotify don't cost friends their link`() = runTest {
        wrongAnswers = 4
        val publisher = playing()
        advanceTimeBy(3 * 60_000L)
        assertThat(link.value).isEqualTo("old")
        assertThat(library.keys).containsExactly("old")
        assertThat(titleIn("old")).isEqualTo("Song a")
        publisher.onPlaybackEnded()
    }

    @Test
    fun `gone for good, another one takes over, and the old one is used again when it is back`() = runTest {
        library.remove("old")
        restorable = false
        val publisher = playing()
        advanceTimeBy(15 * 60_000L)
        assertThat(link.value).isEqualTo("new")
        assertThat(lost).containsExactly("old")
        assertThat(toldToInvite.value).isTrue()

        // The listener restored it on Spotify's account page.
        library["old"] = ""
        checkedAt = 0L
        publisher.onPlayback(song("b"), true)
        advanceTimeBy(StatusPublisher.SONG_SETTLE_MS + 1_000L)
        assertThat(titleIn("new")).isEqualTo("Song b")
        assertThat(titleIn("old")).isEqualTo("Song b")
        assertThat(lost).isEmpty()
        assertThat(toldToInvite.value).isFalse()
        publisher.onPlaybackEnded()
    }

    @Test
    fun `every status playlist in the library says the same`() = runTest {
        library["earlier"] = ""
        val publisher = playing()
        assertThat(titleIn("earlier")).isEqualTo("Song a")
        publisher.onPlaybackEnded()
        advanceTimeBy(500L)
        for (id in listOf("old", "earlier")) assertThat(StatusCodec.decode(library.getValue(id))!!.isPlaying).isFalse()
    }

    @Test
    fun `refused altogether, the link stays`() = runTest {
        // What Spotify answers to everything when the account isn't on the app's list, or the app's owner has no Premium.
        val refused = SpotifyResult.Forbidden("the user may not be registered")
        coEvery { spotify.updatePlaylistDescription(any(), any(), any()) } returns refused
        coEvery { spotify.fetchPlaylistMeta(any()) } returns refused
        coEvery { spotify.findOwnPlaylists(any()) } returns refused
        coEvery { spotify.createStatusPlaylist(any(), any()) } returns refused
        val publisher = playing()
        advanceTimeBy(60 * 60_000L)
        assertThat(link.value).isEqualTo("old")
        assertThat(lost).isEmpty()
        assertThat(toldToInvite.value).isFalse()
        coVerify(exactly = 0) { spotify.restorePlaylist(any()) }
        publisher.onPlaybackEnded()
    }

    @Test
    fun `a handful of refusals within a minute don't cost friends their link`() = runTest {
        library.remove("old")
        restorable = false
        val publisher = playing()
        // Songs skipped one after another, each heard long enough to be told.
        repeat(8) {
            publisher.onPlayback(song("s$it"), true)
            advanceTimeBy(StatusPublisher.SONG_SETTLE_MS + 1_000L)
        }
        assertThat(link.value).isEqualTo("old")
        assertThat(lost).isEmpty()
        publisher.onPlaybackEnded()
    }

    @Test
    fun `restored by hand but not writable, the old link stays lost and is still said`() = runTest {
        library.remove("old")
        restorable = false
        val publisher = playing()
        advanceTimeBy(15 * 60_000L)
        assertThat(link.value).isEqualTo("new")
        // In the library again, but not on the profile: Spotify refuses every change.
        library["old"] = ""
        coEvery { spotify.updatePlaylistDescription("old", any(), any()) } returns SpotifyResult.Forbidden("Insufficient client scope")
        checkedAt = 0L
        publisher.onPlayback(song("b"), true)
        advanceTimeBy(StatusPublisher.SONG_SETTLE_MS + 1_000L)
        assertThat(titleIn("new")).isEqualTo("Song b")
        assertThat(lost).containsExactly("old")
        assertThat(toldToInvite.value).isTrue()
        publisher.onPlaybackEnded()
    }

    @Test
    fun `a link with nothing behind it is not handed out`() = runTest {
        library.remove("old")
        restorable = false
        val publisher = playing()
        assertThat(publisher.ensureCreated()).isNull()
        assertThat(link.value).isEqualTo("old")
        publisher.onPlaybackEnded()
    }

    @Test
    fun `another account's playlist is left alone`() = runTest {
        library.remove("old")
        ownerOfOld = "somebody else"
        val publisher = playing()
        assertThat(link.value).isEqualTo("new")
        assertThat(lost).isEmpty()
        assertThat(toldToInvite.value).isFalse()
        coVerify(exactly = 0) { spotify.restorePlaylist(any()) }
        publisher.onPlaybackEnded()
    }
}
