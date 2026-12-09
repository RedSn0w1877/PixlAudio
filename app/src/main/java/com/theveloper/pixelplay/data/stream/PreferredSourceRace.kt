package com.theveloper.pixelplay.data.stream

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Two ways to the same song's audio where one is preferred (Pro / Studio Pro: the FLAC source before
 * YouTube). Before, the fallback only started once the preferred lookup had given up, so a song the
 * FLAC source doesn't have paid both lookups back to back. Now the fallback starts after
 * [fallbackHeadStartMs] (or at once when the preferred one gives up sooner) and runs alongside:
 *
 * - the preferred answer always wins when there is one, however late (the quality setting decides,
 *   not the clock), and the fallback is cancelled;
 * - when the preferred lookup comes back empty, the fallback's answer is used, often already there.
 *
 * A failure of the preferred lookup counts as "no answer". The fallback's own failure is thrown, but
 * only when its answer is needed: it never cancels a preferred lookup still under way.
 */
internal object PreferredSourceRace {

    /**
     * [spareFallback]: when the preferred answer won but the fallback had already answered, that
     * answer (free to keep: a FLAC file the quality setting turns down after reading its first bytes,
     * or a FLAC URL that fails, can then move to YouTube without asking again).
     */
    data class Outcome<T : Any>(val value: T?, val fromPreferred: Boolean, val spareFallback: T? = null)

    suspend fun <T : Any> run(
        fallbackHeadStartMs: Long,
        preferred: suspend () -> T?,
        fallback: suspend () -> T?
    ): Outcome<T> = coroutineScope {
        val fallbackJob = async(start = CoroutineStart.LAZY) {
            try {
                Result.success(fallback())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure<T?>(e)
            }
        }
        val starter = launch {
            delay(fallbackHeadStartMs)
            fallbackJob.start()
        }
        val preferredValue = try {
            preferred()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
        starter.cancel()
        if (preferredValue != null) {
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            val spare = if (fallbackJob.isCompleted && !fallbackJob.isCancelled) fallbackJob.getCompleted().getOrNull() else null
            fallbackJob.cancel()
            return@coroutineScope Outcome(preferredValue, fromPreferred = true, spareFallback = spare)
        }
        Outcome(fallbackJob.await().getOrThrow(), fromPreferred = false)
    }
}
