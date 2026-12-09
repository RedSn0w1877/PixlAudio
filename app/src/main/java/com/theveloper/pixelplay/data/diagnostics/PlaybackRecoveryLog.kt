package com.theveloper.pixelplay.data.diagnostics

import java.util.ArrayDeque
import java.util.concurrent.atomic.AtomicIntegerArray

/**
 * What the playback chain did to save a song that failed, and whether it worked
 * (handoff/2026-12-09-playback-reliability.md). 17 % of the owner's live plays ended in a playback
 * error, and the event log can only say "error": this says which recovery ran and how often it saved
 * the song. "Test playback" shows it under the chain test ([com.theveloper.pixelplay.data.youtube.PlaybackDiagnostics]).
 *
 * A process-wide `object` like [StreamStartTimings]: the service (main thread), the proxy and the
 * resolvers (IO threads) report without plumbing. O(1) under one short lock, no IO, and never a
 * title, a track id or a URL: only the path, the outcome and a short reason (an HTTP code, a status).
 */
object PlaybackRecoveryLog {

    enum class Path(val label: String) {
        /** A song failed at its start: its cached stream URL dropped and the song prepared again, once. */
        FRESH_RETRY("fresh stream at the start"),

        /** A song lost its stream after playing a while: prepared again from where it stopped. */
        MID_SONG_RETRY("retry mid-song"),

        /** Every YouTube client answered LOGIN_REQUIRED (the bot check): a new visitorData, the chain again. */
        IDENTITY_REFRESH("new YouTube identity after the bot check"),

        /** The in-app audio server stopped answering on its port: started again. */
        PROXY_RESTART("audio server restarted"),

        /** A stream URL was refused (403/410/...) or the CDN failed: resolved again, same or next client. */
        URL_REFRESH("stream URL refreshed"),

        /** The matched video turned out unplayable: matched to the next-best video. */
        REMATCH("re-matched an unplayable video"),

        /** An item baked with a loopback address of an earlier audio server: pointed at the current one. */
        STALE_PROXY_ADDRESS("stale audio server address"),
    }

    const val MAX_LINES = 12

    private val attempts = AtomicIntegerArray(Path.entries.size)
    private val saves = AtomicIntegerArray(Path.entries.size)
    private val lines = ArrayDeque<String>(MAX_LINES)
    private val lock = Any()

    /** [path] is being tried; [detail] is a short reason (an HTTP code, a playability status). */
    fun attempt(path: Path, detail: String? = null) {
        attempts.incrementAndGet(path.ordinal)
        add("${path.label}: tried${detail?.let { " ($it)" }.orEmpty()}")
    }

    /** How [path] ended: [saved] when the song plays (or the URL resolved) after it. */
    fun outcome(path: Path, saved: Boolean, detail: String? = null) {
        if (saved) saves.incrementAndGet(path.ordinal)
        add("${path.label}: ${if (saved) "saved" else "did not help"}${detail?.let { " ($it)" }.orEmpty()}")
    }

    /** Attempts and saves per path, for the report and the tests. */
    fun count(path: Path): Pair<Int, Int> = attempts.get(path.ordinal) to saves.get(path.ordinal)

    /** "path: saved x of y" for every path that ran, then the latest events, newest first. */
    fun lines(): List<String> {
        val out = ArrayList<String>(Path.entries.size + MAX_LINES)
        for (path in Path.entries) {
            val tried = attempts.get(path.ordinal)
            if (tried == 0) continue
            out += "${path.label}: saved ${saves.get(path.ordinal)} of $tried"
        }
        synchronized(lock) { out.addAll(lines) }
        return out
    }

    /** Tests only. */
    fun reset() {
        for (i in 0 until attempts.length()) {
            attempts.set(i, 0)
            saves.set(i, 0)
        }
        synchronized(lock) { lines.clear() }
    }

    private fun add(line: String) {
        synchronized(lock) {
            if (lines.size == MAX_LINES) lines.removeLast()
            lines.addFirst(line)
        }
    }
}
