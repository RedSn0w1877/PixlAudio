package com.theveloper.pixelplay.presentation.components.player.newlook

/**
 * Where a skip will lead in the queue, so the page can roll on the tap instead of waiting for the
 * player. It must decide exactly as the player does: a wrong guess shows a song that never plays.
 */
internal object SkipPrediction {

    /** The place of the next song, or null when next leads nowhere. */
    fun next(index: Int?, count: Int, repeatAll: Boolean): Int? = when {
        index == null || index !in 0 until count || count <= 1 -> null
        index < count - 1 -> index + 1
        repeatAll -> 0
        else -> null
    }

    /**
     * The place of the previous song, or null when "previous" starts the current song again: past
     * [restartAfterMs], or because nothing comes before it.
     */
    fun previous(index: Int?, count: Int, repeatAll: Boolean, positionMs: Long, restartAfterMs: Long): Int? = when {
        positionMs > restartAfterMs -> null
        index == null || index !in 0 until count || count <= 1 -> null
        index > 0 -> index - 1
        repeatAll -> count - 1
        else -> null
    }
}
