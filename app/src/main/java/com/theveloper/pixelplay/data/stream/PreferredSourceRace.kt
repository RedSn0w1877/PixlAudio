package com.theveloper.pixelplay.data.stream

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Two ways to the same song's audio where one is preferred (Pro / Studio Pro: the FLAC source before
 * YouTube). Before, the fallback only started once the preferred lookup had given up, so a song the
 * FLAC source doesn't have paid both lookups back to back. Now the fallback starts after
 * [fallbackHeadStartMs] (or at once when the preferred one gives up sooner) and runs alongside:
 *
 * - the preferred answer wins when there is one, and the fallback is cancelled. How long it may take
 *   once the fallback has its answer is [run]'s `patienceMs`: null for a song that isn't needed yet
 *   (the quality setting decides, not the clock), a moment for one somebody just tapped;
 * - when the preferred lookup comes back empty, the fallback's answer is used, often already there.
 *
 * A failure of the preferred lookup counts as "no answer". The fallback's own failure is thrown, but
 * only when its answer is needed: it never cancels a preferred lookup still under way.
 *
 * The loser is cancelled but not waited for. Parts of the YouTube lookup block their thread and notice a
 * cancellation only when their own network call ends, up to half a minute later; the winner's answer, and the
 * caller's own time limit, must not hang on that.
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
        patienceMs: Long? = null,
        /** Told when the fallback's answer is taken while the preferred lookup is still under way. */
        onOvertaken: () -> Unit = {},
        preferred: suspend () -> T?,
        fallback: suspend () -> T?
    ): Outcome<T> {
        val racers = CoroutineScope(currentCoroutineContext().minusKey(Job) + SupervisorJob())
        try {
            return racers.race(fallbackHeadStartMs, patienceMs, onOvertaken, preferred, fallback)
        } finally {
            racers.cancel()
        }
    }

    private suspend fun <T : Any> CoroutineScope.race(
        fallbackHeadStartMs: Long,
        patienceMs: Long?,
        onOvertaken: () -> Unit,
        preferred: suspend () -> T?,
        fallback: suspend () -> T?
    ): Outcome<T> {
        val fallbackAnswered = CompletableDeferred<Unit>()
        val fallbackJob = async(start = CoroutineStart.LAZY) {
            try {
                // Only a real answer starts the clock for the preferred lookup.
                Result.success(fallback().also { if (it != null) fallbackAnswered.complete(Unit) })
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
        val preferredJob = async {
            try {
                preferred()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                null
            }
        }
        val answeredFirst = patienceMs == null || select {
            preferredJob.onJoin { true }
            fallbackAnswered.onAwait { false }
        }
        val overtaken = !answeredFirst && withTimeoutOrNull(patienceMs) { preferredJob.join() } == null
        if (overtaken) onOvertaken()
        val preferredValue = if (overtaken) null else preferredJob.await()
        preferredJob.cancel()
        starter.cancel()
        if (preferredValue != null) {
            @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
            val spare = if (fallbackJob.isCompleted && !fallbackJob.isCancelled) fallbackJob.getCompleted().getOrNull() else null
            fallbackJob.cancel()
            return Outcome(preferredValue, fromPreferred = true, spareFallback = spare)
        }
        return Outcome(fallbackJob.await().getOrThrow(), fromPreferred = false)
    }
}
