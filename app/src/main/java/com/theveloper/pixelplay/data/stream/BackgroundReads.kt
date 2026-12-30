package com.theveloper.pixelplay.data.stream

import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Keeps reads nobody waits for (offline copies, measuring a song) out of the way of the song somebody does wait for.
 *
 * They step aside while the player waits for its song, and stay away for a while once songs can't be had: each of them
 * would go through every source again, for minutes, next to the listener's own song.
 */
internal class BackgroundReads(private val now: () -> Long = System::currentTimeMillis) {
    private val listeners = MutableStateFlow(0)
    private var failures = 0
    private var closedUntilMs = 0L

    /** The player waits for a song until the answer is closed. */
    fun listenerWaits(): Closeable {
        listeners.update { it + 1 }
        val done = AtomicBoolean()
        return Closeable { if (done.compareAndSet(false, true)) listeners.update { it - 1 } }
    }

    /**
     * Whether a background read may start. Waits its turn first, though never for long. One the listener [asked] for
     * only waits its turn: it may find out for itself whether the song can be had again.
     */
    suspend fun mayStart(asked: Boolean = false): Boolean {
        if (!asked && isClosed()) return false
        withTimeoutOrNull(LONGEST_WAIT_MS) { listeners.first { it == 0 } }
        return asked || !isClosed()
    }

    /** How a song's lookup ended, whoever asked. */
    @Synchronized
    fun onLookup(found: Boolean) {
        if (found) {
            failures = 0
            closedUntilMs = 0L
        } else {
            failures = (failures + 1).coerceAtMost(MAX_STEPS)
            closedUntilMs = now() + (FIRST_PAUSE_MS shl (failures - 1)).coerceAtMost(LONGEST_PAUSE_MS)
        }
    }

    @Synchronized
    private fun isClosed(): Boolean = now() < closedUntilMs

    companion object {
        const val LONGEST_WAIT_MS = 15_000L
        const val FIRST_PAUSE_MS = 30_000L
        const val LONGEST_PAUSE_MS = 5 * 60_000L
        private const val MAX_STEPS = 6
    }
}
