package com.theveloper.pixelplay.data.spotify

import com.theveloper.pixelplay.data.network.spotify.SpotifyPlaylist
import com.theveloper.pixelplay.data.network.spotify.SpotifyPlaylistDetailsRequest
import com.theveloper.pixelplay.data.network.spotify.SpotifyPlaylistOwner
import com.theveloper.pixelplay.data.network.spotify.SpotifyPlaylistsPage
import com.theveloper.pixelplay.data.network.spotify.SpotifyUserProfile
import com.theveloper.pixelplay.data.social.StatusCodec
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import retrofit2.Response

/** Finding and bringing back the playlists friends read the listener's status from. */
class SpotifyStatusPlaylistTest {

    private fun playlist(id: String, name: String?, owner: String = "me") =
        SpotifyPlaylist(id = id, name = name, owner = SpotifyPlaylistOwner(id = owner))

    @Test
    fun `every status playlist of the listener's own is found, on all pages`() = runTest {
        val f = SpotifyFixture()
        coEvery { f.api.getProfile(any()) } returns
            Response.success(SpotifyUserProfile(id = "me", displayName = "Me", email = null, product = null))
        coEvery { f.api.getUserPlaylists(any(), any(), 0) } returns Response.success(
            SpotifyPlaylistsPage(
                items = listOf(
                    playlist("first", STATUS), playlist("mix", "Road trip"), playlist("friend", STATUS, owner = "somebody else"),
                ),
                total = 4, limit = 50, offset = 0, next = "more",
            )
        )
        coEvery { f.api.getUserPlaylists(any(), any(), 3) } returns Response.success(
            SpotifyPlaylistsPage(items = listOf(playlist("second", STATUS)), total = 4, limit = 50, offset = 3)
        )
        val found = f.repository().findOwnPlaylists { name, _ -> name == STATUS }
        assertEquals(listOf("first", "second"), (found as SpotifyResult.Ok).body)
    }

    @Test
    fun `without a word about whose library it is, nothing is claimed`() = runTest {
        val f = SpotifyFixture()
        coEvery { f.api.getProfile(any()) } returns errorResponse(503)
        val found = f.repository().findOwnPlaylists(StatusCodec::isStatusPlaylist)
        assertTrue(found !is SpotifyResult.Ok, found.toString())
        coVerify(exactly = 0) { f.api.getUserPlaylists(any(), any(), any()) }
    }

    @Test
    fun `a deleted playlist is brought back by saving it again`() = runTest {
        val f = SpotifyFixture()
        coEvery { f.api.saveToLibrary(any(), any()) } returns Response.success(mockk(relaxed = true))
        assertTrue(f.repository().restorePlaylist("abc") is SpotifyResult.Ok)
        coVerify(exactly = 1) { f.api.saveToLibrary(any(), "spotify:playlist:abc") }
    }

    @Test
    fun `who may see it is only touched when asked to`() = runTest {
        val f = SpotifyFixture()
        coEvery { f.api.changePlaylistDetails(any(), any(), any()) } returns Response.success(mockk(relaxed = true))
        f.repository().updatePlaylistDescription("abc", "text")
        f.repository().updatePlaylistDescription("abc", "text", makePublic = true)
        coVerify(exactly = 1) { f.api.changePlaylistDetails(any(), "abc", SpotifyPlaylistDetailsRequest(description = "text")) }
        coVerify(exactly = 1) {
            f.api.changePlaylistDetails(any(), "abc", SpotifyPlaylistDetailsRequest(description = "text", isPublic = true))
        }
    }

    private companion object {
        const val STATUS = "PixlAudio · Listening"
    }
}
