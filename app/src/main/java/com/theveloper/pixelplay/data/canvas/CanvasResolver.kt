package com.theveloper.pixelplay.data.canvas

import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred

/** One cached answer for one ISRC (a hit with its video, or a miss), as the store keeps it. */
data class CachedCanvas(
    val isrc: String,
    val sourceId: String,
    val found: Boolean,
    val videoUrl: String? = null,
    val shape: CanvasShape? = null,
    val previewFrameUrl: String? = null,
    val backgroundHex: String? = null,
    val resolvedAtMs: Long,
    val expiresAtMs: Long,
    /** The variant playlist whose segments are all in the video cache, if one is. */
    val cachedVariantUrl: String? = null,
) {
    fun toLookup(): CanvasLookup {
        val url = videoUrl
        val s = shape
        return if (found && url != null && s != null) {
            CanvasLookup.Found(AnimatedCover(sourceId, url, s, previewFrameUrl, backgroundHex))
        } else {
            CanvasLookup.NotFound(CanvasLookup.Reason.NO_MOTION_ART)
        }
    }
}

/** Persistent cache of resolutions (Room in the app, a map in tests). */
interface CanvasCacheStore {
    suspend fun get(isrc: String): CachedCanvas?
    suspend fun put(entry: CachedCanvas)
    suspend fun delete(isrc: String)
    suspend fun deleteExpired(nowMs: Long)

    /** Notes that every segment of [variantUrl] is in the video cache (prefetched or played through). */
    suspend fun markVideoCached(isrc: String, variantUrl: String?)
}

/**
 * How long answers live. Hits 30 days (the video URLs have stayed stable for at least that long in
 * open-source use); misses 7 days, since labels add motion art to new releases after launch.
 * Failures are never stored; [CanvasResolver] only holds them back in memory for a few minutes.
 */
object CanvasCachePolicy {
    const val DAY_MS = 24L * 60L * 60L * 1000L
    const val HIT_TTL_MS = 30L * DAY_MS
    const val MISS_TTL_MS = 7L * DAY_MS

    /** A failed lookup is not retried for this long (memory only). */
    const val FAILURE_BACKOFF_MS = 2L * 60L * 1000L

    /** An entry stamped this far in the future means the clock moved back: treat it as stale. */
    const val MAX_CLOCK_SKEW_MS = DAY_MS

    fun expiresAt(found: Boolean, nowMs: Long): Long = nowMs + if (found) HIT_TTL_MS else MISS_TTL_MS

    fun isFresh(entry: CachedCanvas, nowMs: Long): Boolean =
        nowMs < entry.expiresAtMs && entry.resolvedAtMs <= nowMs + MAX_CLOCK_SKEW_MS
}

/**
 * The resolver chain: the cache first, then each [CanvasSource] in order. The first source that
 * finds a cover wins and is cached for [CanvasCachePolicy.HIT_TTL_MS]; when every source answers
 * "nothing" the miss is cached for [CanvasCachePolicy.MISS_TTL_MS]; when a source fails and none
 * found anything, nothing is cached and the ISRC rests for [CanvasCachePolicy.FAILURE_BACKOFF_MS].
 * Concurrent calls for one ISRC share one lookup.
 */
class CanvasResolver(
    private val sources: List<CanvasSource>,
    private val cache: CanvasCacheStore,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<CanvasResolution>>()
    private val failedAt = ConcurrentHashMap<String, Long>()

    /** The message of each resting ISRC's last failure, so the rest still says what went wrong. */
    private val failedWhy = ConcurrentHashMap<String, String>()

    /** The cached answer for [isrc] if it is still fresh, without touching the network. */
    suspend fun cached(isrc: String): CanvasResolution? {
        val entry = runCatching { cache.get(isrc) }.getOrNull() ?: return null
        if (!CanvasCachePolicy.isFresh(entry, nowMs())) return null
        return CanvasResolution(isrc, entry.toLookup(), cacheHit = true, cachedVariantUrl = entry.cachedVariantUrl)
    }

    /** Resolves [isrc] (already normalized, upper case). Never throws except for cancellation. */
    suspend fun resolve(isrc: String): CanvasResolution {
        if (!CatalogCanvasSource.isValidIsrc(isrc)) {
            return CanvasResolution(isrc, CanvasLookup.NotFound(CanvasLookup.Reason.NO_MATCH), cacheHit = false)
        }
        cached(isrc)?.let { return it }
        failedAt[isrc]?.let { at ->
            if (nowMs() - at < CanvasCachePolicy.FAILURE_BACKOFF_MS) {
                val why = failedWhy[isrc] ?: "a failure"
                return CanvasResolution(isrc, CanvasLookup.Failed("$why (resting $RETRY_LABEL)"), cacheHit = false)
            }
        }
        val mine = CompletableDeferred<CanvasResolution>()
        val existing = inFlight.putIfAbsent(isrc, mine)
        if (existing != null) return existing.await()
        try {
            val result = lookupAndStore(isrc)
            mine.complete(result)
            return result
        } catch (e: Throwable) {
            mine.completeExceptionally(e)
            throw e
        } finally {
            inFlight.remove(isrc, mine)
        }
    }

    /** Deletes expired answers (run once per process). */
    suspend fun pruneExpired() {
        runCatching { cache.deleteExpired(nowMs()) }
    }

    /** Remembers (or with null, forgets) that [variantUrl]'s segments are cached for [isrc]. */
    suspend fun markVideoCached(isrc: String, variantUrl: String?) {
        runCatching { cache.markVideoCached(isrc, variantUrl) }
    }

    /** Drops what is known about [isrc] (e.g. its video stopped playing), so the next call asks again. */
    suspend fun forget(isrc: String) {
        failedAt.remove(isrc)
        runCatching { cache.delete(isrc) }
    }

    private suspend fun lookupAndStore(isrc: String): CanvasResolution {
        var failure: CanvasLookup.Failed? = null
        var notFound: CanvasLookup.NotFound? = null
        var lastSourceId = sources.firstOrNull()?.id ?: "none"
        for (source in sources) {
            val result = try {
                source.lookup(isrc)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                CanvasLookup.Failed(t.javaClass.simpleName)
            }
            when (result) {
                is CanvasLookup.Found -> {
                    store(isrc, source.id, result)
                    failedAt.remove(isrc)
                    return CanvasResolution(isrc, result, cacheHit = false)
                }
                is CanvasLookup.NotFound -> {
                    // NO_MOTION_ART says more than NO_MATCH: keep the most telling one.
                    if (notFound == null || result.reason == CanvasLookup.Reason.NO_MOTION_ART) notFound = result
                    lastSourceId = source.id
                }
                is CanvasLookup.Failed -> if (failure == null) failure = result
            }
        }
        failure?.let {
            failedAt[isrc] = nowMs()
            failedWhy[isrc] = it.message
            return CanvasResolution(isrc, it, cacheHit = false)
        }
        val miss = notFound ?: CanvasLookup.NotFound(CanvasLookup.Reason.NO_MATCH)
        store(isrc, lastSourceId, miss)
        failedAt.remove(isrc)
        return CanvasResolution(isrc, miss, cacheHit = false)
    }

    private companion object {
        const val RETRY_LABEL = "2 min"
    }

    private suspend fun store(isrc: String, sourceId: String, lookup: CanvasLookup) {
        val now = nowMs()
        val cover = (lookup as? CanvasLookup.Found)?.cover
        val entry = CachedCanvas(
            isrc = isrc,
            sourceId = sourceId,
            found = cover != null,
            videoUrl = cover?.videoUrl,
            shape = cover?.shape,
            previewFrameUrl = cover?.previewFrameUrl,
            backgroundHex = cover?.backgroundHex,
            resolvedAtMs = now,
            expiresAtMs = CanvasCachePolicy.expiresAt(cover != null, now),
        )
        runCatching { cache.put(entry) }
    }
}
