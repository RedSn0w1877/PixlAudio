package com.theveloper.pixelplay.data.canvas

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The resolver chain and the cache's time-to-live rules. */
class CanvasResolverTest {

    /** A source stamps its own id on what it finds: this is what source "a" returns. */
    private val cover = AnimatedCover("a", "https://mvod.itunes.apple.com/a.m3u8", CanvasShape.TALL)

    private class ScriptedSource(override val id: String, var answer: CanvasLookup) : CanvasSource {
        var calls = 0
        override suspend fun lookup(isrc: String): CanvasLookup {
            calls++
            return answer
        }
    }

    private var now = 1_000_000_000_000L
    private val store = MemoryCacheStore()

    private fun resolver(vararg sources: CanvasSource) = CanvasResolver(sources.toList(), store, nowMs = { now })

    @Test
    fun `a hit is cached for 30 days, then asked again`() = runTest {
        val source = ScriptedSource("a", CanvasLookup.Found(cover))
        val r = resolver(source)

        val first = r.resolve(ISRC)
        assertFalse(first.cacheHit)
        assertEquals(cover, first.cover)
        assertEquals(now + CanvasCachePolicy.HIT_TTL_MS, store.rows[ISRC]!!.expiresAtMs)

        now += CanvasCachePolicy.HIT_TTL_MS - 1
        val second = r.resolve(ISRC)
        assertTrue(second.cacheHit)
        assertEquals(cover, second.cover)
        assertEquals(1, source.calls)

        now += 1
        assertFalse(r.resolve(ISRC).cacheHit)
        assertEquals(2, source.calls)
    }

    @Test
    fun `a miss is cached for 7 days`() = runTest {
        val source = ScriptedSource("a", CanvasLookup.NotFound(CanvasLookup.Reason.NO_MOTION_ART))
        val r = resolver(source)
        r.resolve(ISRC)
        assertEquals(now + CanvasCachePolicy.MISS_TTL_MS, store.rows[ISRC]!!.expiresAtMs)
        assertFalse(store.rows[ISRC]!!.found)

        now += CanvasCachePolicy.MISS_TTL_MS - 1
        assertTrue(r.resolve(ISRC).cacheHit)
        now += 1
        r.resolve(ISRC)
        assertEquals(2, source.calls)
    }

    @Test
    fun `a failure is never cached and rests for a few minutes`() = runTest {
        val source = ScriptedSource("a", CanvasLookup.Failed("HTTP 503"))
        val r = resolver(source)
        assertTrue(r.resolve(ISRC).lookup is CanvasLookup.Failed)
        assertTrue(store.rows.isEmpty())

        val resting = r.resolve(ISRC).lookup as CanvasLookup.Failed
        assertEquals(1, source.calls) // resting
        // The rest still says what went wrong (Developer mode shows it).
        assertTrue(resting.message.startsWith("HTTP 503"), resting.message)

        now += CanvasCachePolicy.FAILURE_BACKOFF_MS
        source.answer = CanvasLookup.Found(cover)
        assertEquals(cover, r.resolve(ISRC).cover)
        assertEquals(2, source.calls)
    }

    @Test
    fun `the chain stops at the first source that finds a cover`() = runTest {
        val a = ScriptedSource("a", CanvasLookup.NotFound(CanvasLookup.Reason.NO_MATCH))
        val b = ScriptedSource("b", CanvasLookup.Found(cover.copy(sourceId = "b")))
        val c = ScriptedSource("c", CanvasLookup.Found(cover.copy(sourceId = "c")))
        val result = resolver(a, b, c).resolve(ISRC)
        assertEquals("b", result.cover!!.sourceId)
        assertEquals(0, c.calls)
        assertEquals("b", store.rows[ISRC]!!.sourceId)
    }

    @Test
    fun `a found cover wins over another source's failure, and a failure blocks caching a miss`() = runTest {
        val failing = ScriptedSource("a", CanvasLookup.Failed("x"))
        val finding = ScriptedSource("b", CanvasLookup.Found(cover))
        assertNotNull(resolver(failing, finding).resolve(ISRC).cover)

        store.rows.clear()
        val none = ScriptedSource("c", CanvasLookup.NotFound(CanvasLookup.Reason.NO_MATCH))
        val result = resolver(ScriptedSource("a", CanvasLookup.Failed("x")), none).resolve("GBAAA0000002")
        assertTrue(result.lookup is CanvasLookup.Failed)
        assertTrue(store.rows.isEmpty())
    }

    @Test
    fun `an invalid isrc is never looked up`() = runTest {
        val source = ScriptedSource("a", CanvasLookup.Found(cover))
        val result = resolver(source).resolve("not-an-isrc")
        assertNull(result.cover)
        assertEquals(0, source.calls)
    }

    @Test
    fun `forget drops the cached answer, markVideoCached is remembered`() = runTest {
        val source = ScriptedSource("a", CanvasLookup.Found(cover))
        val r = resolver(source)
        r.resolve(ISRC)
        r.markVideoCached(ISRC, "https://mvod.itunes.apple.com/v.m3u8")
        assertEquals("https://mvod.itunes.apple.com/v.m3u8", r.cached(ISRC)!!.cachedVariantUrl)

        r.forget(ISRC)
        assertNull(r.cached(ISRC))
    }

    @Test
    fun `an entry stamped in the future (clock moved back) is stale`() {
        val entry = CachedCanvas(
            isrc = ISRC, sourceId = "a", found = true, resolvedAtMs = now + 2 * CanvasCachePolicy.DAY_MS,
            expiresAtMs = now + 30 * CanvasCachePolicy.DAY_MS,
        )
        assertFalse(CanvasCachePolicy.isFresh(entry, now))
        assertTrue(CanvasCachePolicy.isFresh(entry.copy(resolvedAtMs = now), now))
    }

    @Test
    fun `pruning deletes expired rows only`() = runTest {
        val r = resolver(ScriptedSource("a", CanvasLookup.NotFound(CanvasLookup.Reason.NO_MATCH)))
        r.resolve(ISRC)
        now += CanvasCachePolicy.MISS_TTL_MS
        r.pruneExpired()
        assertTrue(store.rows.isEmpty())
    }

    private companion object {
        const val ISRC = "USUG12601729"
    }
}
