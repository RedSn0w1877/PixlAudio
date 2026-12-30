package com.theveloper.pixelplay.data.stream

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundReadsTest {

    @Test
    fun `a background read steps aside for the listener's song`() = runTest {
        val reads = BackgroundReads { currentTime }
        val first = reads.listenerWaits()
        val second = reads.listenerWaits()
        val read = async { reads.mayStart() }
        first.close()
        first.close()
        advanceTimeBy(5_000L)
        runCurrent()
        assertFalse(read.isCompleted)
        second.close()
        assertTrue(read.await())
        assertEquals(5_000L, currentTime)
    }

    @Test
    fun `but not for ever`() = runTest {
        val reads = BackgroundReads { currentTime }
        reads.listenerWaits()
        assertTrue(reads.mayStart())
        assertEquals(BackgroundReads.LONGEST_WAIT_MS, currentTime)
    }

    @Test
    fun `once songs can't be had it stays away, longer each time, until one can`() = runTest {
        val reads = BackgroundReads { currentTime }
        val pauses = List(6) {
            reads.onLookup(found = false)
            val from = currentTime
            while (!reads.mayStart()) advanceTimeBy(1_000L)
            currentTime - from
        }
        assertEquals(listOf(30_000L, 60_000L, 120_000L, 240_000L, 300_000L, 300_000L), pauses)

        reads.onLookup(found = false)
        assertFalse(reads.mayStart())
        reads.onLookup(found = true)
        assertTrue(reads.mayStart())
    }

    @Test
    fun `one the listener asked for only waits its turn`() = runTest {
        val reads = BackgroundReads { currentTime }
        reads.onLookup(found = false)
        val playing = reads.listenerWaits()
        val read = async { reads.mayStart(asked = true) }
        advanceTimeBy(2_000L)
        runCurrent()
        assertFalse(read.isCompleted)
        playing.close()
        assertTrue(read.await())
        assertFalse(reads.mayStart())
    }

    @Test
    fun `a read that waited is turned away when the listener's song can't be had`() = runTest {
        val reads = BackgroundReads { currentTime }
        val waiting = reads.listenerWaits()
        val read = async { reads.mayStart() }
        advanceTimeBy(2_000L)
        reads.onLookup(found = false)
        waiting.close()
        assertFalse(read.await())
    }
}
