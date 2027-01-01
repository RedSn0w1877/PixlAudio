package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import com.theveloper.pixelplay.data.model.Song

/**
 * What the queue shows at one moment: every song of the player's queue, played ones included, each
 * with a key of its own. The same song can be in a queue twice, so its id cannot be the key.
 */
@Immutable
internal class QueueRows(private val songs: List<Song>, private val order: IntArray?, private val keys: LongArray) {
    val size: Int get() = keys.size

    fun song(index: Int): Song = songs[order?.get(index) ?: index]
    fun key(index: Int): Long = keys[index]

    /** Where the row with [key] stands, -1 when it is gone. [hint] is looked at first: usually it stands there. */
    fun indexOf(key: Long, hint: Int = -1): Int = if (hint in keys.indices && keys[hint] == key) hint else keys.indexOf(key)

    fun moved(from: Int, to: Int): QueueRows {
        val nextOrder = order?.copyOf() ?: IntArray(size) { it }
        val nextKeys = keys.copyOf()
        val song = nextOrder[from]
        val key = nextKeys[from]
        if (from < to) {
            nextOrder.copyInto(nextOrder, from, from + 1, to + 1)
            nextKeys.copyInto(nextKeys, from, from + 1, to + 1)
        } else {
            nextOrder.copyInto(nextOrder, to + 1, to, from)
            nextKeys.copyInto(nextKeys, to + 1, to, from)
        }
        nextOrder[to] = song
        nextKeys[to] = key
        return QueueRows(songs, nextOrder, nextKeys)
    }

    /** The rows for [next]: whatever was here already keeps its key. [freshKey] is asked for the others. */
    fun followedBy(next: List<Song>, freshKey: () -> Long): QueueRows {
        // Most changes are one song more or less, or the same songs again: only the middle is looked at closely.
        var start = 0
        while (start < size && start < next.size && song(start).id == next[start].id) start++
        var end = 0
        while (end < size - start && end < next.size - start && song(size - 1 - end).id == next[next.size - 1 - end].id) end++
        val nextKeys = LongArray(next.size)
        keys.copyInto(nextKeys, 0, 0, start)
        keys.copyInto(nextKeys, next.size - end, size - end, size)
        if (next.size > start + end) {
            val left = HashMap<String, ArrayDeque<Long>>()
            for (i in start until size - end) left.getOrPut(song(i).id) { ArrayDeque() }.addLast(keys[i])
            for (i in start until next.size - end) nextKeys[i] = left[next[i].id]?.removeFirstOrNull() ?: freshKey()
        }
        return QueueRows(next, null, nextKeys)
    }

    fun hasSameSongsAs(other: List<Song>): Boolean = size == other.size && other.indices.all { song(it).id == other[it].id }

    companion object {
        val NONE = QueueRows(emptyList(), null, LongArray(0))
    }
}

/**
 * The order of the queue on screen. It follows the player's queue ([follow]), except while a row is
 * carried by a finger ([move]) and until the player has done the same ([release]): so nothing jumps back.
 *
 * It also knows which row plays. While a row is carried that is not the player's own number: the row is
 * found by its key.
 *
 * Only plain work on arrays, so it can be tested without a screen: see QueueOrderTest. A crossing copies
 * two small arrays, which is nothing even for thousands of songs.
 */
@Stable
internal class QueueOrder {
    /** Read it where the list is built, not around it: it changes with every row a finger crosses. */
    var rows: QueueRows by mutableStateOf(QueueRows.NONE, referentialEqualityPolicy())
        private set

    /** Where the playing song stands in [rows], -1 for nowhere. Changes with the song, not with a carried row. */
    var playing: Int by mutableIntStateOf(-1)
        private set

    /** The player's queue as it was heard of last, with the same keys. [rows] is this, or this with one song moved. */
    private var known = QueueRows.NONE
    private var latest: List<Song> = emptyList()

    /** Where the playing song stands in [known], and its row. */
    private var knownPlaying = -1
    var playingKey: Long? by mutableStateOf(null)
        private set

    /** The row under the finger, from the first row it crossed on. */
    private var carried: Long? = null
    val isCarrying: Boolean get() = carried != null

    private var nextKey = 0L

    /** The finger is up, and the player has not said yet that it moved the song. */
    var isWaiting: Boolean by mutableStateOf(false)
        private set

    /** @param playing where the playing song stands in [queue], -1 for nowhere. */
    fun follow(queue: List<Song>, playing: Int = -1) {
        val at = if (playing in queue.indices) playing else -1
        if (queue === latest && at == knownPlaying) return
        if (queue !== latest) {
            latest = queue
            if (isWaiting && rows.hasSameSongsAs(queue)) {
                // Done as asked. From the rows on screen, so that two copies of one song keep their own keys.
                known = rows.followedBy(queue, ::freshKey)
                isWaiting = false
            } else {
                known = known.followedBy(queue, ::freshKey)
            }
        }
        val before = playingKey
        knownPlaying = at
        playingKey = if (at < 0) null else known.key(at)
        val key = carried
        when {
            key == null -> if (!isWaiting) show(known) else show(rows)
            // The list under the finger stands still.
            playingKey == before -> show(rows)
            // The song under the finger begins to play, or is gone: there is nothing to carry any more.
            key == playingKey || known.indexOf(key) < 0 -> {
                carried = null
                show(known)
            }
            // Another song plays. What is under the finger is still to come, so it goes behind that one.
            else -> show(known.moved(known.indexOf(key), placeOf(key)))
        }
    }

    private fun show(next: QueueRows) {
        rows = next
        playing = playingKey?.let { next.indexOf(it, knownPlaying) } ?: -1
    }

    /** The row with key [moving] has crossed the one with key [over]. The hints are where the two were seen. */
    fun move(moving: Long, over: Long, movingHint: Int = -1, overHint: Int = -1) {
        val from = rows.indexOf(moving, movingHint)
        val to = rows.indexOf(over, overHint)
        if (from < 0 || to < 0 || from == to) return
        // Only what is still to come can be moved. The finger may not know yet that the song has changed.
        if (from <= playing || to <= playing) return
        if (isWaiting) {
            // Picked up again before the player answered: it will have done the first move by then.
            known = rows
            isWaiting = false
        }
        carried = moving
        rows = rows.moved(from, to)
    }

    class Move(val from: Int, val to: Int)

    /** The finger is up. What the player has to do so that its queue is like the one on screen; null for nothing. */
    fun release(): Move? {
        val key = carried ?: return null
        carried = null
        val from = known.indexOf(key)
        val to = if (from < 0) from else placeOf(key)
        if (from == to) {
            show(known)
            return null
        }
        show(known.moved(from, to))
        isWaiting = true
        return Move(from, to)
    }

    /**
     * Where the row with [key] belongs in the player's queue. Not simply where it was dropped: the queue
     * may have changed under the finger (a pick added, a song removed elsewhere). It goes behind the song
     * it lies behind on screen, but never before the playing one: there it would count as played.
     */
    private fun placeOf(key: Long): Int {
        val from = known.indexOf(key)
        val shownAt = rows.indexOf(key)
        val before = (shownAt - 1 downTo 0).firstNotNullOfOrNull { i -> known.indexOf(rows.key(i), i).takeIf { it >= 0 } } ?: -1
        return maxOf(if (before < from) before + 1 else before, if (knownPlaying < from) knownPlaying + 1 else knownPlaying)
    }

    /** The player never did it: back to what its queue really is. */
    fun giveUp() {
        if (!isWaiting) return
        isWaiting = false
        show(known)
    }

    private fun freshKey(): Long = nextKey++
}
