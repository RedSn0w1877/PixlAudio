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
    fun `the winner does not wait for a loser that is stuck in a blocking call`() = kotlinx.coroutines.runBlocking {
        val stuck = java.util.concurrent.CountDownLatch(1)
        val startedAt = System.nanoTime()
        val outcome = PreferredSourceRace.run(
            fallbackHeadStartMs = 0,
            preferred = { delay(200); "flac" },
            fallback = { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { stuck.await(10, java.util.concurrent.TimeUnit.SECONDS); "youtube" } }
        )
        val tookMs = (System.nanoTime() - startedAt) / 1_000_000
        stuck.countDown()
        assertEquals("flac", outcome.value)
        assertTrue(tookMs < 5_000, "took $tookMs ms")
    }

    @Test
    fun `whoever gives up on the race ends both lookups`() = runTest {
        var ended = 0
        val result = kotlinx.coroutines.withTimeoutOrNull(1_000) {
            PreferredSourceRace.run<String>(
                fallbackHeadStartMs = 0,
                preferred = { try { delay(60_000); null } finally { ended++ } },
                fallback = { try { delay(60_000); null } finally { ended++ } }
            )
        }
        testScheduler.runCurrent()
        assertNull(result)
        assertEquals(2, ended)
        assertEquals(1_000, currentTime)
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

    @Test
    fun `a tapped song waits only a moment once the fallback has its answer`() = runTest {
        var cancelled = false
        val outcome = PreferredSourceRace.run(
            fallbackHeadStartMs = 800,
            patienceMs = 1_000,
            preferred = { try { delay(6_000); "flac" } finally { cancelled = true } },
            fallback = { delay(400); "youtube" }
        )
        assertEquals("youtube", outcome.value)
        assertFalse(outcome.fromPreferred)
        assertEquals(800 + 400 + 1_000, currentTime)
        // Not waited for, but told at once.
        testScheduler.runCurrent()
        assertTrue(cancelled)
    }

    @Test
    fun `within that moment the preferred answer still wins`() = runTest {
        val outcome = PreferredSourceRace.run(
            fallbackHeadStartMs = 800,
            patienceMs = 1_000,
            preferred = { delay(2_000); "flac" },
            fallback = { delay(400); "youtube" }
        )
        assertEquals("flac", outcome.value)
        assertEquals("youtube", outcome.spareFallback)
        assertEquals(2_000, currentTime)
    }

    @Test
    fun `a fallback without an answer starts no clock`() = runTest {
        for (nothing in listOf<suspend () -> String?>({ null }, { throw IOException("down") })) {
            val outcome = PreferredSourceRace.run(
                fallbackHeadStartMs = 0,
                patienceMs = 1_000,
                preferred = { delay(5_000); "flac" },
                fallback = nothing
            )
            assertEquals("flac", outcome.value)
        }
    }

    @Test
    fun `only a preferred lookup that is overtaken is reported`() = runTest {
        var overtaken = 0
        suspend fun race(preferredMs: Long, patienceMs: Long?) = PreferredSourceRace.run(
            fallbackHeadStartMs = 100, patienceMs = patienceMs, onOvertaken = { overtaken++ },
            preferred = { delay(preferredMs); "flac" }, fallback = { delay(100); "youtube" }
        ).value
        assertEquals("flac", race(preferredMs = 50, patienceMs = 1_000))
        assertEquals("flac", race(preferredMs = 1_150, patienceMs = 1_000))
        // Nobody waits for this song yet: the better source gets all the time it needs.
        assertEquals("flac", race(preferredMs = 9_000, patienceMs = null))
        assertEquals(0, overtaken)
        assertEquals("youtube", race(preferredMs = 1_300, patienceMs = 1_000))
        assertEquals(1, overtaken)
    }
}
