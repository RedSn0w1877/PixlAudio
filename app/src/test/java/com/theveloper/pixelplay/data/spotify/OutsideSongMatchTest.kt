package com.theveloper.pixelplay.data.spotify

import com.theveloper.pixelplay.data.brain.source.EphemeralTrackLookup
import com.theveloper.pixelplay.data.brain.source.OutsideTrack
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver
import com.theveloper.pixelplay.data.youtube.TrackMatch
import com.theveloper.pixelplay.data.youtube.TrackMatcher
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

/** A song of the online catalogue has no row in the library and no video: it is looked up by its names when it is to play. */
class OutsideSongMatchTest {
    private val id = SpotifyRepository.syntheticIdForVideo("catalog:7")

    private class Outside(val track: OutsideTrack?) : EphemeralTrackLookup {
        val videos = HashMap<String, String>()
        override suspend fun videoIdFor(synthId: String) = videos[synthId]
        override suspend fun trackFor(synthId: String) = track
        override suspend fun rememberVideo(synthId: String, videoId: String) {
            videos[synthId] = videoId
        }
    }

    private val dao = mockk<SpotifyDao>(relaxed = true) {
        coEvery { getMatchedVideoId(any()) } returns null
        coEvery { getSongBySpotifyId(any()) } returns null
    }
    private val matcher = mockk<TrackMatcher>()

    private fun proxy(outside: Outside) = SpotifyStreamProxy(
        okHttpClient = mockk(relaxed = true), spotifyDao = dao, trackMatcher = matcher, streamResolver = mockk(relaxed = true), newPipeStreamResolver = mockk(relaxed = true),
        pipedStreamResolver = mockk(relaxed = true), userPreferencesRepository = mockk(relaxed = true), ephemeralTracks = outside, songIsrcResolver = SongIsrcResolver(dao),
        losslessStreamResolver = mockk(relaxed = true), losslessStreamCache = mockk(relaxed = true),
    )

    @Test
    fun `it is matched once, by title, artist and length, and the library is not touched`() = runTest {
        val outside = Outside(OutsideTrack("Anchor", "Mira Vale", "Boat House", 200_000))
        coEvery { matcher.findMatchFanOut(any(), any()) } returns TrackMatch("ccccccccccc", 0.9f, "Anchor")
        val proxy = proxy(outside)
        assertEquals("ccccccccccc", proxy.matchedVideoIdNow(id))
        assertEquals("ccccccccccc", proxy.matchedVideoIdNow(id))
        coVerify(exactly = 1) { matcher.findMatchFanOut(match { it.title == "Anchor" && it.artist == "Mira Vale" && it.durationMs == 200_000L }, any()) }
        coVerify(exactly = 0) { dao.updateAutomaticMatch(any(), any(), any(), any()) }
    }

    @Test
    fun `nothing that fits is not searched for again at once`() = runTest {
        coEvery { matcher.findMatchFanOut(any(), any()) } returns null
        val proxy = proxy(Outside(OutsideTrack("Anchor", "Mira Vale", null, 200_000)))
        assertNull(proxy.matchedVideoIdNow(id))
        assertNull(proxy.matchedVideoIdNow(id))
        coVerify(exactly = 1) { matcher.findMatchFanOut(any(), any()) }
    }

    @Test
    fun `an id nobody knows stays unknown`() = runTest {
        assertNull(proxy(Outside(null)).matchedVideoIdNow(id))
        coVerify(exactly = 0) { matcher.findMatchFanOut(any(), any()) }
    }
}
