package com.theveloper.pixelplay.presentation.screens.coverflow

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.random.Random

class CoverFlowPickTest {

    private val now = 1_800_000_000_000L
    private val day = 86_400_000L

    private fun stats(
        index: Int,
        heard: Double = 0.0,
        aff: Double = 0.0,
        lastDaysAgo: Int = -1,
        liked: Int = 0,
        artistAff: Double = -1.0,
        songs: Int = 10,
    ) = CoverFlowPick.Stats(index, heard, aff, if (lastDaysAgo < 0) 0L else now - lastDaysAgo * day, liked, artistAff, songs)

    @Test
    fun `nothing heard means the brain has no opinion`() {
        assertNull(CoverFlowPick.choose(listOf(stats(0), stats(1)), nu = 0.25, nowMs = now, random = Random(1)))
    }

    @Test
    fun `nu zero always takes the familiar lane, nu one the discovery lane`() {
        val list = listOf(stats(0, heard = 5.0, aff = 0.9, lastDaysAgo = 30), stats(1), stats(2))
        repeat(50) { seed ->
            val familiar = CoverFlowPick.choose(list, nu = 0.0, nowMs = now, random = Random(seed))!!
            assertEquals(CoverFlowPick.Lane.FAMILIAR, familiar.lane)
            assertEquals(0, familiar.index)
            val discovery = CoverFlowPick.choose(list, nu = 1.0, nowMs = now, random = Random(seed))!!
            assertEquals(CoverFlowPick.Lane.DISCOVERY, discovery.lane)
            assertTrue(discovery.index in 1..2)
        }
    }

    @Test
    fun `an empty discovery lane falls through to the familiar one`() {
        val list = listOf(stats(0, heard = 2.0, aff = 0.5), stats(1, heard = 3.0, aff = 0.7))
        val c = CoverFlowPick.choose(list, nu = 1.0, nowMs = now, random = Random(3))!!
        assertEquals(CoverFlowPick.Lane.FAMILIAR, c.lane)
    }

    @Test
    fun `never lands where it already is`() {
        val list = listOf(stats(0, heard = 5.0, aff = 0.9), stats(1, heard = 5.0, aff = 0.1))
        repeat(50) { seed ->
            val c = CoverFlowPick.choose(list, nu = 0.0, nowMs = now, random = Random(seed), avoid = 0)!!
            assertEquals(1, c.index)
        }
        repeat(50) { seed ->
            val c = CoverFlowPick.chooseRandom(intArrayOf(3, 3, 3), Random(seed), avoid = 1)!!
            assertNotEquals(1, c.index)
        }
    }

    @Test
    fun `the familiar lane favours loved albums that have not come up lately`() {
        val loved = stats(0, heard = 5.0, aff = 0.9, lastDaysAgo = 60)
        val recent = stats(1, heard = 5.0, aff = 0.9, lastDaysAgo = 0)
        val meh = stats(2, heard = 5.0, aff = 0.3, lastDaysAgo = 60)
        assertTrue(CoverFlowPick.familiarScore(loved, now) > CoverFlowPick.familiarScore(recent, now))
        assertTrue(CoverFlowPick.familiarScore(loved, now) > CoverFlowPick.familiarScore(meh, now))
        val counts = IntArray(3)
        val random = Random(7)
        repeat(2000) { counts[CoverFlowPick.choose(listOf(loved, recent, meh), 0.0, now, random)!!.index]++ }
        assertTrue(counts[0] > counts[1])
        assertTrue(counts[1] > counts[2])
    }

    @Test
    fun `reasons follow the lane and the evidence`() {
        val away = CoverFlowPick.choose(listOf(stats(0, heard = 5.0, aff = 0.9, lastDaysAgo = 60)), 0.0, now, Random(1))!!
        assertEquals(CoverFlowPick.Reason.FAVOURITE_AWAY, away.reason)
        val fresh = CoverFlowPick.choose(listOf(stats(0, heard = 5.0, aff = 0.9, lastDaysAgo = 1)), 0.0, now, Random(1))!!
        assertEquals(CoverFlowPick.Reason.FAVOURITE, fresh.reason)
        val fromArtist = CoverFlowPick.choose(
            listOf(stats(0, heard = 5.0, aff = 0.9), stats(1, artistAff = 0.8)), 1.0, now, Random(1),
        )!!
        assertEquals(CoverFlowPick.Reason.NEW_FROM_ARTIST, fromArtist.reason)
        val brandNew = CoverFlowPick.choose(listOf(stats(0, heard = 5.0, aff = 0.9), stats(1)), 1.0, now, Random(1))!!
        assertEquals(CoverFlowPick.Reason.NEW, brandNew.reason)
    }

    @Test
    fun `the fallback is weighted by song count, not uniform`() {
        val counts = IntArray(2)
        val random = Random(11)
        repeat(4000) { counts[CoverFlowPick.chooseRandom(intArrayOf(1, 16), random)!!.index]++ }
        // sqrt(16) = 4 x sqrt(1): about 80 / 20.
        assertTrue(counts[1] > counts[0] * 3)
        assertNull(CoverFlowPick.chooseRandom(IntArray(0), Random(1)))
        assertEquals(0, CoverFlowPick.chooseRandom(intArrayOf(5), Random(1))!!.index)
    }

    @Test
    fun `weighted draw skips zero weights`() {
        repeat(100) { seed -> assertEquals(2, CoverFlowPick.weighted(doubleArrayOf(0.0, 0.0, 1.0), Random(seed))) }
        assertEquals(-1, CoverFlowPick.weighted(doubleArrayOf(0.0, 0.0), Random(1)))
    }
}
