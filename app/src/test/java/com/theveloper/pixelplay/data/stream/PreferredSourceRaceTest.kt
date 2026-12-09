package com.theveloper.pixelplay.data.stream

import java.io.IOException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class PreferredSourceRaceTest {

    @Test
    fun `a quick preferred answer never starts the fallback`() = runTest {
        var fallbackStarted = false
        val outcome = PreferredSourceRace.run(
            fallbackHeadStartMs = 300,
            preferred = { delay(200); "flac" },
            fallback = { fallbackStarted = true; "youtube" }
        )
        assertEquals("flac", outcome.value)
        assertTrue(outcome.fromPreferred)
        assertFalse(fallbackStarted)
        assertEquals(200, currentTime)
    }

    @Test
    fun `a late preferred answer still wins and the fallback is cancelled`() = runTest {
        var fallbackFinished = false
        val outcome = PreferredSourceRace.run(
            fallbackHeadStartMs = 300,
            preferred = { delay(1_500); "flac" },
            fallback = { delay(400); fallbackFinished = true; "youtube" }
        )
        // The fallback answered at 700 ms, but the setting prefers the FLAC file.
        assertEquals("flac", outcome.value)
        assertTrue(outcome.fromPreferred)
        assertTrue(fallbackFinished)
        assertEquals(1_500, currentTime)
    }

    @Test
    fun `the fallback is cancelled while still running when the preferred answer comes`() = runTest {
        var fallbackFinished = false
        val outcome = PreferredSourceRace.run(
            fallbackHeadStartMs = 100,
            preferred = { delay(500); "flac" },
            fallback = { delay(5_000); fallbackFinished = true; "youtube" }
        )
        assertEquals("flac", outcome.value)
        assertFalse(fallbackFinished)
        assertEquals(500, currentTime)
    }

    @Test
    fun `a preferred miss uses the fallback that ran alongside`() = runTest {
        val outcome = PreferredSourceRace.run(
            fallbackHeadStartMs = 300,
            preferred = { delay(1_800); null },
            fallback = { delay(500); "youtube" }
        )
        assertEquals("youtube", outcome.value)
        assertFalse(outcome.fromPreferred)
        // Before: 1 800 + 500 back to back.
        assertEquals(1_800, currentTime)
    }

    @Test
    fun `a quick preferred miss starts the fallback at once`() = runTest {
        val outcome = PreferredSourceRace.run(
            fallbackHeadStartMs = 300,
            preferred = { delay(100); null },
            fallback = { delay(500); "youtube" }
        )
        assertEquals("youtube", outcome.value)
        assertEquals(600, currentTime)
    }

    @Test
    fun `a failing preferred lookup counts as a miss`() = runTest {
        val outcome = PreferredSourceRace.run<String>(
            fallbackHeadStartMs = 0,
            preferred = { throw IOException("down") },
            fallback = { "youtube" }
        )
        assertEquals("youtube", outcome.value)
    }

    @Test
    fun `a failing fallback never cancels a preferred lookup that succeeds`() = runTest {
        val outcome = PreferredSourceRace.run<String>(
            fallbackHeadStartMs = 0,
            preferred = { delay(1_000); "flac" },
            fallback = { throw IOException("youtube down") }
        )
        assertEquals("flac", outcome.value)
    }

    @Test
    fun `the fallback's failure surfaces when its answer is needed`() = runTest {
        val result = runCatching {
            PreferredSourceRace.run<String>(
                fallbackHeadStartMs = 0,
                preferred = { null },
                fallback = { throw IOException("youtube down") }
            )
        }
        assertTrue(result.exceptionOrNull() is IOException)
    }

    @Test
    fun `nobody has the song`() = runTest {
        val outcome = PreferredSourceRace.run<String>(
            fallbackHeadStartMs = 0,
            preferred = { null },
            fallback = { null }
        )
        assertNull(outcome.value)
        assertFalse(outcome.fromPreferred)
    }
}
