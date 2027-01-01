package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.theveloper.pixelplay.data.model.Song

/** Choosing several songs of the queue. By row, not by song: the same song can be in it twice. */
@Stable
internal class QueueSelection {
    var isActive: Boolean by mutableStateOf(false)
        private set

    private var keys: Set<Long> by mutableStateOf(emptySet())

    val count: Int get() = keys.size

    /** Read it in a derived state of the row: it changes with every tick on any row. */
    operator fun contains(key: Long): Boolean = key in keys

    fun start() {
        isActive = true
    }

    fun toggle(key: Long) {
        keys = if (key in keys) keys - key else keys + key
    }

    /** All but the playing song: what can be done with all of them is done with what is still to come. */
    fun chooseAll(rows: QueueRows, from: Int, playing: Int) {
        keys = (from until rows.size).filter { it != playing }.mapTo(HashSet()) { rows.key(it) }
    }

    /** Whether there is something to take out of the queue: the playing song stays in it. */
    fun hasOthersThan(order: QueueOrder): Boolean = keys.size > 1 || keys.isNotEmpty() && order.playingKey !in keys

    /** Songs that left the queue meanwhile are not chosen any more. */
    fun follow(rows: QueueRows) {
        if (keys.isNotEmpty()) keys = (0 until rows.size).map(rows::key).filterTo(HashSet()) { it in keys }
    }

    fun stop() {
        isActive = false
        keys = emptySet()
    }

    /** The chosen rows, in the order of the queue. */
    fun rowsIn(rows: QueueRows): List<Int> = (0 until rows.size).filter { rows.key(it) in keys }

    fun songsIn(rows: QueueRows): List<Song> = rowsIn(rows).map(rows::song)
}
