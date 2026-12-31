package com.theveloper.pixelplay.presentation.components.player.newlook

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test

class PlayerTurnTest {

    private val turn = PlayerTurn<String> { it }
    private val queue = listOf("a", "b", "c", "d")

    /** Moves and says whether that was a change of song. */
    private fun moved(queue: List<String>, index: Int?, song: String, hint: Int = 0): Boolean {
        val before = turn.key
        turn.moveTo(queue, index, song, hint)
        return turn.key != before
    }

    @Test
    fun `the first song has no direction`() {
        turn.moveTo(queue, 1, "b")
        assertEquals(0, turn.direction)
    }

    @Test
    fun `next goes on, previous goes back, and asking again changes nothing`() {
        moved(queue, 1, "b")
        assertEquals(true, moved(queue, 2, "c"))
        assertEquals(1, turn.direction)
        assertEquals(false, moved(queue, 2, "c"))
        assertEquals(true, moved(queue, 1, "b"))
        assertEquals(-1, turn.direction)
    }

    @Test
    fun `repeat all from the last song to the first is one step on, and back again`() {
        moved(queue, 3, "d")
        moved(queue, 0, "a")
        assertEquals(1, turn.direction)
        moved(queue, 3, "d")
        assertEquals(-1, turn.direction)
    }

    @Test
    fun `with two songs on repeat the button decides`() {
        val two = listOf("a", "b")
        moved(two, 1, "b")
        moved(two, 0, "a", hint = 1)
        assertEquals(1, turn.direction)
        moved(two, 1, "b", hint = -1)
        assertEquals(-1, turn.direction)
    }

    @Test
    fun `shuffling, reordering or removing around the song is no change of song`() {
        moved(queue, 1, "b")
        val key = turn.key
        assertEquals(false, moved(listOf("b", "d", "a", "c"), 0, "b"))
        assertEquals(false, moved(listOf("d", "b"), 1, "b"))
        assertEquals(false, moved(listOf("d"), null, "b"))
        assertEquals(key, turn.key)
    }

    @Test
    fun `a new song in a new queue rolls from where the old one stands there`() {
        moved(queue, 1, "b")
        moved(listOf("d", "b", "a", "c"), 0, "d")
        assertEquals(-1, turn.direction)
        // The old song is not in the next queue at all: it goes on.
        moved(listOf("x", "y"), 0, "x")
        assertEquals(1, turn.direction)
    }

    @Test
    fun `the same song twice in a row is a change of song`() {
        val twice = listOf("a", "a", "b")
        moved(twice, 0, "a")
        assertEquals(true, moved(twice, 1, "a"))
        assertEquals(1, turn.direction)
    }

    @Test
    fun `a skip that failed rolls back the way it came`() {
        moved(queue, 1, "b")
        moved(queue, 2, "c", hint = 1)
        val predicted = turn.key
        // The player never got there: the old song is shown again, with no button pressed.
        assertEquals(true, moved(queue, 1, "b"))
        assertEquals(-1, turn.direction)
        assertNotEquals(predicted, turn.key)
    }

    @Test
    fun `a tap far down the queue is one step`() {
        moved(queue, 0, "a")
        moved(queue, 2, "c")
        assertEquals(1, turn.direction)
    }
}
