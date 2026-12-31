package com.theveloper.pixelplay.presentation.components.queue

import com.theveloper.pixelplay.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Every row keeps its key whatever happens around it, and a dragged song never jumps back. */
class QueueOrderTest {

    private val order = QueueOrder()
    private fun queue(ids: String) = ids.map { queueSong(it.toString()) }
    private fun follow(ids: String) = order.follow(queue(ids))
    private val shown get() = (0 until order.rows.size).joinToString("") { order.rows.song(it).id }
    private val keys get() = List(order.rows.size) { order.rows.key(it) }

    /** What the player does with a [QueueOrder.Move]. */
    private fun String.moved(move: QueueOrder.Move) = toMutableList().apply { add(move.to, removeAt(move.from)) }.joinToString("")

    /** Carries the row at [from] to [to], one row after the other, as a finger does. */
    private fun carry(from: Int, to: Int) {
        val way = if (to > from) from until to else from downTo to + 1
        val step = if (to > from) 1 else -1
        for (at in way) order.move(order.rows.key(at), order.rows.key(at + step), at, at + step)
    }

    @Test
    fun `rows keep their keys when songs come and go`() {
        follow("abcde")
        val first = keys
        assertEquals(5, first.toSet().size)
        follow("abde")
        assertEquals(first - first[2], keys)
        follow("abxde")
        assertEquals(listOf(first[0], first[1], first[3], first[4]), keys.filterIndexed { i, _ -> i != 2 })
        assertFalse(keys[2] in first, "A new song has a key of its own")
        follow("edxba")
        assertEquals(listOf(first[4], first[3]), keys.take(2))
        assertEquals(listOf(first[1], first[0]), keys.takeLast(2))
    }

    @Test
    fun `the same songs with other details keep every key`() {
        follow("abc")
        val before = keys
        order.follow(queue("abc").map { it.copy(title = "new") })
        assertEquals(before, keys)
        assertEquals("new", order.rows.song(1).title)
    }

    @Test
    fun `a song that is in the queue twice has two keys`() {
        follow("abab")
        assertEquals(4, keys.toSet().size)
        val before = keys
        follow("bab")
        assertEquals(before.drop(1), keys)
    }

    @Test
    fun `a dragged song stays where it was dropped`() {
        follow("abcdef")
        val before = keys
        carry(1, 4)
        assertEquals("acdebf", shown)
        val move = order.release()!!
        assertEquals(1 to 4, move.from to move.to)
        assertTrue(order.isWaiting)
        assertEquals("acdebf", shown)
        // The player tells of something else first (a cover arrived): nothing jumps.
        follow("abcdef")
        assertEquals("acdebf", shown)
        val onScreen = keys
        follow("abcdef".moved(move))
        assertFalse(order.isWaiting)
        assertEquals("acdebf", shown)
        assertEquals(onScreen, keys)
        assertEquals(before[1], keys[4])
    }

    @Test
    fun `up works like down`() {
        follow("abcdef")
        carry(4, 1)
        assertEquals("aebcdf", shown)
        val move = order.release()!!
        assertEquals("aebcdf", "abcdef".moved(move))
    }

    @Test
    fun `carried away and back again asks for nothing`() {
        follow("abcd")
        carry(1, 3)
        carry(3, 1)
        assertNull(order.release())
        assertEquals("abcd", shown)
        assertFalse(order.isWaiting)
        assertNull(order.release(), "Nothing was picked up")
    }

    @Test
    fun `one of two copies is carried past the other`() {
        follow("axbx")
        val (_, first, _, second) = keys
        carry(1, 3)
        assertEquals("abxx", shown)
        val move = order.release()!!
        assertEquals("abxx", "axbx".moved(move))
        follow("abxx")
        assertEquals(listOf(second, first), keys.takeLast(2))
    }

    @Test
    fun `the queue changes while a song is carried`() {
        follow("abcdef")
        carry(1, 3)
        assertEquals("acdbef", shown)
        // "a" is gone and the app has added two: the list under the finger stands still.
        follow("bcdefgh")
        assertEquals("acdbef", shown)
        val move = order.release()!!
        // Still behind d.
        assertEquals("cdbefgh", "bcdefgh".moved(move))
        assertEquals("cdbefgh", shown)
    }

    @Test
    fun `the carried song itself is gone`() {
        follow("abcd")
        carry(1, 2)
        follow("acd")
        assertNull(order.release())
        assertEquals("acd", shown)
    }

    @Test
    fun `a move the player never makes is taken back`() {
        follow("abcd")
        carry(1, 3)
        order.release()
        order.giveUp()
        assertEquals("abcd", shown)
        assertFalse(order.isWaiting)
        order.giveUp()
        assertEquals("abcd", shown)
    }

    @Test
    fun `picked up again before the player has answered`() {
        follow("abcd")
        carry(1, 2)
        val first = order.release()!!
        carry(2, 3)
        val second = order.release()!!
        assertEquals("acdb", shown)
        assertEquals("acdb", "abcd".moved(first).moved(second))
        follow("acbd")
        assertEquals("acdb", shown)
        follow("acdb")
        assertEquals("acdb", shown)
        assertFalse(order.isWaiting)
    }

    @Test
    fun `an old hint does no harm`() {
        follow("abcd")
        order.move(keys[0], keys[2], movingHint = 3, overHint = 99)
        assertEquals("bcad", shown)
        order.move(1234L, keys[2])
        assertEquals("bcad", shown)
    }

    @Test
    fun `nothing new when the same queue is told again`() {
        val songs = queue("abc")
        order.follow(songs)
        val rows = order.rows
        order.follow(songs)
        assertSame(rows, order.rows)
    }

    @Test
    fun `choosing goes by row`() {
        follow("abab")
        val selection = QueueSelection()
        selection.start()
        selection.toggle(keys[2])
        assertEquals(listOf(2), selection.rowsIn(order.rows))
        follow("bab")
        assertEquals(listOf(1), selection.rowsIn(order.rows))
        selection.chooseAll(order.rows, from = 1)
        assertEquals("ab", selection.songsIn(order.rows).joinToString("") { it.id })
        selection.stop()
        assertEquals(0, selection.count)
    }
}

internal fun queueSong(id: String, title: String = "Song $id", artist: String = "Artist $id") = Song(
    id = id, title = title, artist = artist, artistId = 1L, album = "", albumId = 1L, path = "",
    contentUriString = "", albumArtUriString = "https://covers.test/$id", duration = 180_000L,
    mimeType = null, bitrate = null, sampleRate = null,
)
