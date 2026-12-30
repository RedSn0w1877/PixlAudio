package com.theveloper.pixelplay.data.lossless

import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SegmentedStreamsTest {
    private var clock = 1_000_000_000L
    private val streams = SegmentedStreams(now = { clock })

    private fun audio(signature: String, track: String = "77", rate: Int = 96_000) = ResolvedLosslessAudio(
        streamUrl = "${ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME}$track",
        mimeType = ResolvedLosslessAudio.MIME_DASH_MPD,
        providerId = "tidal",
        providerTrackId = track,
        sampleRateHz = rate,
        dashManifestXml = "<MPD/>",
        dashSegmentUrls = List(3) { "https://a.audio.tidal.com/$track/$it.mp4?sig=$signature" },
    )

    @Test
    fun `an old answer is not handed out, but its segments still know their song`() {
        val first = audio("a")
        streams.put("song", first)
        assertEquals(first, streams.fresh("song"))
        clock += SegmentedStreams.MAX_AGE_MS
        assertNull(streams.fresh("song"))
        assertEquals("song", streams.ownerOf(first.dashSegmentUrls[1]))
    }

    @Test
    fun `an answer is as old as the provider's, not as the moment it was stored`() {
        streams.put("song", audio("a").copy(resolvedAtMs = clock - SegmentedStreams.MAX_AGE_MS + 1_000L))
        assertNotNull(streams.fresh("song"))
        clock += 1_000L
        assertNull(streams.fresh("song"))
    }

    @Test
    fun `a segment is kept under one key whatever its signature, and never under a song's`() {
        streams.put("song", audio("a"))
        val old = audio("a").dashSegmentUrls.map { streams.cacheKeyOf(it)!! }
        streams.put("song", audio("b"))
        assertEquals(old, audio("b").dashSegmentUrls.map { streams.cacheKeyOf(it) })
        assertEquals(3, old.toSet().size)
        assertTrue(old.none { it == LosslessStreamCache.losslessKeyFor("song") })
        assertNull(streams.ownerOf(audio("a").dashSegmentUrls[0]))
        // Another edition of the song is another file.
        streams.put("song", audio("c", rate = 48_000))
        assertNotEquals(old[0], streams.cacheKeyOf(audio("c").dashSegmentUrls[0]))
    }

    @Test
    fun `many songs push out the oldest, not the one in use`() {
        streams.put("first", audio("a", track = "first"))
        for (i in 1..200) {
            streams.put("s$i", audio("a", track = "t$i"))
            assertNotNull(streams.fresh("first"))
        }
        assertNull(streams.fresh("s1"))
        assertNull(streams.ownerOf(audio("a", track = "t1").dashSegmentUrls[0]))
        streams.clear()
        assertNull(streams.fresh("first"))
    }
}
