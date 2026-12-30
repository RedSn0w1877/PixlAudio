package com.theveloper.pixelplay.data.service

import android.os.SystemClock
import com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * Process-wide flag describing whether a music playback session is currently active.
 *
 * Owned by [MusicService]: set to true in `onIsPlayingChanged(true)`, cleared on
 * stop/destroy. Read by background workers (AI, sync) to defer non-urgent work
 * while the user is listening, prioritising thermal stability and battery over
 * background completion latency.
 *
 * Intentionally a singleton object with no Hilt wiring — it is read from
 * `CoroutineWorker.doWork()` where injected fields are awkward to coordinate
 * with a cross-cutting playback signal, and the read needs to be cheap.
 */
object PlaybackActivityTracker {
    private val active = AtomicBoolean(false)

    /** True while a [MusicService] playback session is producing audio. */
    val isPlaybackActive: Boolean
        get() = active.get()

    private val wanted = MutableStateFlow(false)

    /**
     * True from the press on play until a pause, a stop or the end: also while a song still loads, when
     * [isPlaybackActive] is false. Work that holds a lot of memory asks this one.
     */
    val isPlaybackWanted: Boolean
        get() = active.get() || wanted.value

    /** For the tests. */
    internal var uptimeMs: () -> Long = SystemClock::uptimeMillis

    @Volatile
    private var wantedUntilMs: Long? = null

    /**
     * Whether a song should have been playing within the last ten minutes. For that long after a pause Media3 keeps the
     * service in the foreground, and a Pixel 10 Pro with Android 17 held the hidden app to 550 MB in that state. Most pauses
     * are over by then, too.
     */
    val wasPlaybackWantedLately: Boolean
        get() = wantedUntilMs?.let { uptimeMs() - it in 0L until LATELY_MS } == true

    /** Called by MusicService on every change of play/pause and of the player's state. */
    fun setPlaybackWanted(wanted: Boolean) {
        if (this.wanted.value && !wanted) wantedUntilMs = uptimeMs()
        this.wanted.value = wanted
    }

    private const val LATELY_MS = 10 * 60_000L

    /** Returns as soon as play is pressed (at once when it already is). */
    suspend fun awaitPlaybackWanted() {
        wanted.first { it }
    }

    /** Called by MusicService when playback transitions to/from playing. */
    fun setPlaybackActive(active: Boolean) {
        val before = this.active.getAndSet(active)
        // Diagnostics log: playback started/stopped (only on a real change).
        if (before != active) {
            DiagnosticsLog.event("Playback", if (active) "audio started" else "audio stopped")
        }
    }
}
