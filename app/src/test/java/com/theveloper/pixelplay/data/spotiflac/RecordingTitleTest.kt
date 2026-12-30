package com.theveloper.pixelplay.data.spotiflac

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Matches made by name only must be the very recording, never one whose title looks alike. */
class RecordingTitleTest {

    private fun candidate(id: String, title: String, artist: String = "Taylor Swift", durationMs: Long = 231_000L, isrc: String? = null) =
        SpotiFLACCandidate(
            provider = SpotiFLACProvider.TIDAL_HIFI,
            trackId = id,
            title = title,
            artist = artist,
            durationMs = durationMs,
            isrc = isrc,
        )

    private fun query(title: String, artist: String = "Taylor Swift", durationMs: Long = 231_000L, isrc: String? = null) =
        SpotiFLACTrackQuery(spotifyId = "x", title = title, artist = artist, durationMs = durationMs, isrc = isrc)

    @Test
    fun `harmless additions are the same recording`() {
        for ((a, b) in listOf(
            "Bohemian Rhapsody - Remastered 2011" to "Bohemian Rhapsody",
            "Bohemian Rhapsody (2011 Remaster)" to "Bohemian Rhapsody",
            "Get Lucky (feat. Pharrell Williams)" to "Get Lucky",
            "Get Lucky feat. Pharrell Williams" to "Get Lucky [ft. Pharrell Williams]",
            "luther (with sza)" to "Luther",
            "Let It Go - From \"Frozen\"/Soundtrack" to "Let It Go",
            "Hurt (Album Version)" to "Hurt",
            "Don't Stop 'Til You Get Enough" to "Dont Stop Til You Get Enough",
            "Rock & Roll" to "Rock and Roll",
            "Song - Live at Wembley" to "Song (Live at Wembley)",
            "Another Brick in the Wall, Pt. 2" to "Another Brick In The Wall, Part 2",
            "Café" to "Cafe",
        )) assertTrue(RecordingTitle.sameRecording(a, b), "$a / $b")
    }

    @Test
    fun `other recordings are told apart`() {
        for ((a, b) in listOf(
            "Style" to "Style (Taylor's Version)",
            "Stay" to "Stay With Me",
            "One More Time" to "One More Time - Radio Edit",
            "Song" to "Song (Live)",
            "Song" to "Song (From the Live Album)",
            "Song" to "Song (Remix)",
            "Song" to "Song (Mono Mix)",
            "Song" to "Song (Reprise)",
            "Another Brick in the Wall, Pt. 1" to "Another Brick In The Wall, Pt. 2",
            "Song" to "Song (Cover)",
            "Alive" to "Live",
            "" to "",
        )) assertFalse(RecordingTitle.sameRecording(a, b), "$a / $b")
    }

    @Test
    fun `a title in brackets only still has an identity`() {
        assertTrue(RecordingTitle.sameRecording("(Interlude)", "Interlude"))
        assertFalse(RecordingTitle.sameRecording("(Interlude)", "(Outro)"))
    }

    @Test
    fun `a look-alike never stands in for a song that is missing`() {
        assertNull(SpotiFLACMatcher.scoreCandidate(candidate("1", "Style (Taylor's Version)"), query("Style")))
        assertNull(SpotiFLACMatcher.scoreCandidate(candidate("1", "Stay With Me", "Sam Smith"), query("Stay", "Sam Smith")))
        assertNull(SpotiFLACMatcher.scoreCandidate(candidate("1", "Style", "Taylor Swift Tribute Band"), query("Style")))
        assertNotNull(SpotiFLACMatcher.scoreCandidate(candidate("1", "Style"), query("Style")))
        assertNotNull(SpotiFLACMatcher.scoreCandidate(candidate("1", "Get Lucky", "Daft Punk"), query("Get Lucky", "Daft Punk, Pharrell Williams")))
    }

    @Test
    fun `two different ISRCs need the same length`() {
        val asked = query("Style", isrc = "USCJY1431349")
        assertNotNull(SpotiFLACMatcher.scoreCandidate(candidate("1", "Style", durationMs = 233_000L, isrc = "USCJY1431350"), asked))
        assertNull(SpotiFLACMatcher.scoreCandidate(candidate("1", "Style", durationMs = 236_000L, isrc = "USCJY1431350"), asked))
    }

    @Test
    fun `an Atmos edition found by name must be as long as the song`() {
        val near = candidate("near", "Style", durationMs = 233_500L)
        val far = candidate("far", "Style", durationMs = 237_000L)
        assertEquals("near", SpotiFLACMatcher.selectSameRecording(listOf(far, near), query("Style"))?.trackId)
        assertNull(SpotiFLACMatcher.selectSameRecording(listOf(far), query("Style")))
        assertNull(SpotiFLACMatcher.selectSameRecording(listOf(far), query("Style", durationMs = 0L), fallbackDurationMs = 231_000L))
        // The same ISRC is proof enough.
        val exact = candidate("exact", "Style", durationMs = 237_000L, isrc = "USCJY1431349")
        assertEquals("exact", SpotiFLACMatcher.selectSameRecording(listOf(exact), query("Style", isrc = "USCJY1431349"))?.trackId)
    }
}
