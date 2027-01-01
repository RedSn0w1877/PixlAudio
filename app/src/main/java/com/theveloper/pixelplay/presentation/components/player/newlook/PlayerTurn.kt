package com.theveloper.pixelplay.presentation.components.player.newlook

import kotlin.math.abs

/**
 * Tells a change of song from a change of the queue around it, and which way the change goes.
 *
 * The queue index alone cannot: shuffle, reordering, removing songs and Autoplay all move it while
 * the same song plays on, "repeat all" jumps from the last song to the first, and the same song can
 * be in the queue twice. Call [moveTo] with everything the player knows; it may be called as often
 * as you like, only a real change does something.
 */
internal class PlayerTurn<T>(private val idOf: (T) -> String) {

    /** Different for every song change, also when the same song comes again. */
    var key = ""
        private set

    /** Which way the last change went: 1 next, -1 previous, 0 no change yet. */
    var direction = 0
        private set

    private var queue: List<T> = emptyList()
    private var index = -1
    private var songId: String? = null
    private var changes = 0

    /**
     * @param index place of the song in [queue], or null when it is not in there.
     * @param hint the button that was pressed (1 or -1) while that is known, else 0. It decides
     *   where the places cannot: with two songs on repeat, next and previous look the same.
     */
    fun moveTo(queue: List<T>, index: Int?, songId: String, hint: Int = 0) {
        val at = index ?: -1
        val sameQueue = queue === this.queue
        val changed = songId != this.songId || (sameQueue && at >= 0 && this.index >= 0 && at != this.index)
        if (changed) {
            direction = when {
                this.songId == null -> 0
                hint != 0 -> hint
                else -> wayTo(queue, at, sameQueue)
            }
            changes++
            key = "$songId#$changes"
        }
        this.queue = queue
        this.index = at
        this.songId = songId
    }

    private fun wayTo(queue: List<T>, at: Int, sameQueue: Boolean): Int {
        // In a new queue the old song may have another place, or none.
        val from = if (sameQueue) index else placeOf(songId, queue, near = at)
        if (from < 0 || at < 0) return 1
        return rollDirection(from, at, queue.size).takeIf { it != 0 } ?: 1
    }

    private fun placeOf(id: String?, queue: List<T>, near: Int): Int {
        var best = -1
        for (i in queue.indices) {
            if (idOf(queue[i]) == id && (best < 0 || abs(i - near) < abs(best - near))) best = i
        }
        return best
    }
}
