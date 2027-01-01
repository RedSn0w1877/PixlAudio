package com.theveloper.pixelplay.data.brain

import com.theveloper.pixelplay.data.artist.OnlineTrack
import com.theveloper.pixelplay.data.brain.store.PlayableEntity
import com.theveloper.pixelplay.data.database.MusicDao
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.youtube.RadioArtistRef
import com.theveloper.pixelplay.data.youtube.RadioRow
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Keeping a song from outside the library: it has to stay the very song that plays. */
class EngineTrackSaverTest {
    private val playable = mockk<PlayableStore>()
    private val music = mockk<MusicDao> { coEvery { getSongByIdOnce(any()) } returns null }
    private val spotify = mockk<SpotifyRepository>(relaxed = true)
    private val saver = EngineTrackSaver(playable, music, spotify) { mockk(relaxed = true) }

    private fun row(track: EngineTrack, videoId: String = track.videoId): PlayableEntity =
        track.toPlayable(1L).copy(videoId = videoId).also { coEvery { playable.bySongId(track.songId.toString()) } returns it }

    @Test
    fun `a song of the catalogue keeps its id, with or without a video`() = runTest {
        val track = EngineTrack.ofCatalog(OnlineTrack("7", "Anchor", "Mira Vale"))
        for (videoId in listOf("", "ccccccccccc")) {
            val row = row(track, videoId)
            assertEquals(1, saver.saveAll(listOf(track.songId.toString())))
            coVerify(exactly = 1) { spotify.importOutsideTracks(listOf(row)) }
        }
        coVerify(exactly = 0) { spotify.importYouTubeMusicTracks(any()) }
    }

    @Test
    fun `a song that came from a video is imported as before`() = runTest {
        val track = EngineTrack.from(RadioRow("aaaaaaaaaaa", "Title", listOf(RadioArtistRef("Artist"))), rid = 1L)
        row(track)
        assertEquals(1, saver.saveAll(listOf(track.songId.toString())))
        coVerify(exactly = 1) { spotify.importYouTubeMusicTracks(match { it.single().videoId == "aaaaaaaaaaa" }) }
        coVerify(exactly = 0) { spotify.importOutsideTracks(any()) }
    }
}
