package com.theveloper.pixelplay.presentation.components.player.newlook

import com.theveloper.pixelplay.data.service.player.PlayerTransport
import com.theveloper.pixelplay.data.spotify.connect.SpotifyConnectReducer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SkipPredictionTest {

    private fun previous(
        index: Int?,
        positionMs: Long,
        count: Int = 5,
        repeatAll: Boolean = false,
        limitMs: Long = PlayerTransport.RESTART_THRESHOLD_MS,
    ) = SkipPrediction.previous(index, count, repeatAll, positionMs, limitMs)

    /**
     * What the player does with "previous": PlayerTransport up to its limit, then Media3, which is
     * set to the same one (DualPlayerEngine) and starts the song again past it.
     */
    private class Player(var index: Int, var positionMs: Long) {
        fun previous() {
            if (positionMs <= PlayerTransport.RESTART_THRESHOLD_MS && index > 0) index--
            positionMs = 0L
        }
    }

    @Test
    fun `previous after five seconds goes back a song, on the page as in the player`() {
        val player = Player(index = 3, positionMs = 5_000L)
        val shown = previous(3, player.positionMs)
        player.previous()
        assertEquals(2, shown)
        assertEquals(player.index, shown)
    }

    @Test
    fun `a double press ends where the player ends`() {
        for (positionMs in listOf(0L, 2_900L, 3_100L, 5_000L, 9_999L)) {
            val player = Player(index = 3, positionMs = positionMs)
            // The page guesses the second one from its first guess; its clock may still be the old song's.
            val first = previous(3, positionMs)
            val second = previous(first, positionMs)
            player.previous()
            assertEquals(player.index, first, "first press at $positionMs")
            player.previous()
            assertEquals(player.index, second, "second press at $positionMs")
        }
    }

    @Test
    fun `later on previous starts the song again, and the page stays with it`() {
        assertEquals(2, previous(3, 10_000L))
        assertNull(previous(3, 10_001L))
        assertNull(previous(3, 90_000L))
    }

    @Test
    fun `a connect device starts the song again after three seconds`() {
        assertEquals(2, previous(3, 3_000L, limitMs = SpotifyConnectReducer.RESTART_THRESHOLD_MS))
        assertNull(previous(3, 5_000L, limitMs = SpotifyConnectReducer.RESTART_THRESHOLD_MS))
    }

    @Test
    fun `the ends of the queue`() {
        assertNull(previous(0, 0L))
        assertEquals(4, previous(0, 0L, repeatAll = true))
        assertEquals(1, SkipPrediction.next(0, 5, repeatAll = false))
        assertNull(SkipPrediction.next(4, 5, repeatAll = false))
        assertEquals(0, SkipPrediction.next(4, 5, repeatAll = true))
    }

    @Test
    fun `nothing to guess without a place or with a single song`() {
        assertNull(previous(null, 0L))
        assertNull(previous(7, 0L))
        assertNull(previous(0, 0L, count = 1, repeatAll = true))
        assertNull(SkipPrediction.next(null, 5, repeatAll = true))
        assertNull(SkipPrediction.next(0, 1, repeatAll = true))
    }
}
