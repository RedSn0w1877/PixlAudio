package com.theveloper.pixelplay.data.stream

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap

/** Shares a signed URL between speculative preparation and the actual playback request. */
internal class StreamUrlCache<K : Any>(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val signedExpiryMs: (String) -> Long? = { null }
) {
    private data class Entry(val url: String, val expiresAtMs: Long)
    private class ResolutionLock(val mutex: Mutex = Mutex(), var users: Int = 0)

    private val entries = ConcurrentHashMap<K, Entry>()
    private val failedAtMs = ConcurrentHashMap<K, Long>()
    private val locks = mutableMapOf<K, ResolutionLock>()

    /**
     * [refreshWithinMs]: an entry that expires within this long counts as missing and is resolved
     * again (the next-song warm-up passes 2 minutes, so a song isn't started on a URL about to lapse
     * and pay a fresh resolve at the transition). The player's own request passes 0.
     *
     * [failureMemoryMs]: for this long after nothing was found, the answer is "nothing" again. Starting one song asks
     * several times in a row, and each of them would go through every source once more.
     */
    suspend fun getOrResolve(
        id: K,
        maxAgeMs: Long,
        refreshWithinMs: Long = 0L,
        failureMemoryMs: Long = 0L,
        resolve: suspend () -> String?
    ): String? {
        cached(id, refreshWithinMs)?.let { return it }
        // Locks live only while a caller uses/waits for them. Unrelated tracks never
        // wait behind a speculative request just because their hash codes collide.
        val lock = synchronized(locks) { locks.getOrPut(id) { ResolutionLock() }.also { it.users++ } }
        try {
            return lock.mutex.withLock {
                cached(id, refreshWithinMs)?.let { return@withLock it }
                if (failedAtMs[id]?.let { clockMs() - it in 0L until failureMemoryMs } == true) return@withLock null
                val url = resolve()?.takeIf { it.isNotBlank() }
                if (url == null) {
                    if (failureMemoryMs > 0L) {
                        if (failedAtMs.size >= 128) failedAtMs.clear()
                        failedAtMs[id] = clockMs()
                    }
                    return@withLock null
                }
                failedAtMs.remove(id)
                val now = clockMs()
                val expiresAt = minOf(now + maxAgeMs, signedExpiryMs(url) ?: Long.MAX_VALUE)
                if (expiresAt > now) {
                    if (entries.size >= 128) entries.entries.removeIf { it.value.expiresAtMs <= now }
                    if (entries.size >= 256) entries.keys.firstOrNull()?.let(entries::remove)
                    entries[id] = Entry(url, expiresAt)
                }
                url
            }
        } finally {
            synchronized(locks) {
                lock.users--
                if (lock.users == 0) locks.remove(id)
            }
        }
    }

    /** The cached URL without resolving (diagnostics: was this start a cache hit?). */
    fun peek(id: K): String? = cached(id)

    fun invalidate(id: K) {
        entries.remove(id)
        failedAtMs.remove(id)
    }

    fun clear() {
        entries.clear()
        failedAtMs.clear()
    }

    private fun cached(id: K, refreshWithinMs: Long = 0L): String? =
        entries[id]?.takeIf { it.expiresAtMs - refreshWithinMs > clockMs() }?.url
}
