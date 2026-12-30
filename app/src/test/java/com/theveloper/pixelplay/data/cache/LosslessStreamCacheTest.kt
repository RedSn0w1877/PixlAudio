package com.theveloper.pixelplay.data.cache

import android.app.Application
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class LosslessStreamCacheTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    /** In-memory upstream DataSource serving deterministic payloads + response headers and counting opens. */
    private class FakeHttpUpstreamFactory(
        private val payloads: Map<String, ByteArray>,
        private val headersByUrl: Map<String, Map<String, List<String>>> = emptyMap(),
    ) : DataSource.Factory {
        val openCounts = mutableMapOf<String, AtomicInteger>()

        override fun createDataSource(): DataSource = object : BaseDataSource(/* isNetwork = */ true) {
            private var currentUri: Uri? = null
            private var currentHeaders: Map<String, List<String>> = emptyMap()
            private var data: ByteArray = ByteArray(0)
            private var position = 0
            private var remaining = 0

            override fun open(dataSpec: DataSpec): Long {
                currentUri = dataSpec.uri
                val key = dataSpec.uri.toString()
                currentHeaders = headersByUrl[key].orEmpty()
                openCounts.getOrPut(key) { AtomicInteger(0) }.incrementAndGet()
                val bytes = payloads[key] ?: throw java.io.IOException("Missing test payload for $key")
                data = bytes
                position = dataSpec.position.toInt().coerceIn(0, bytes.size)
                remaining = if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
                    minOf(dataSpec.length.toInt(), bytes.size - position)
                } else {
                    bytes.size - position
                }
                transferStarted(dataSpec)
                return remaining.toLong()
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (remaining <= 0) return C.RESULT_END_OF_INPUT
                val toRead = minOf(length, remaining)
                System.arraycopy(data, position, buffer, offset, toRead)
                position += toRead
                remaining -= toRead
                bytesTransferred(toRead)
                return toRead
            }

            override fun getUri(): Uri? = currentUri

            override fun getResponseHeaders(): Map<String, List<String>> = currentHeaders

            override fun close() {
                currentUri = null
                currentHeaders = emptyMap()
                transferEnded()
            }
        }
    }

    private fun readFully(factory: DataSource.Factory, spec: DataSpec): ByteArray {
        val ds = factory.createDataSource()
        val out = java.io.ByteArrayOutputStream()
        try {
            ds.open(spec)
            val buf = ByteArray(1024)
            while (true) {
                val n = ds.read(buf, 0, buf.size)
                if (n == C.RESULT_END_OF_INPUT) break
                if (n > 0) out.write(buf, 0, n)
            }
        } finally {
            ds.close()
        }
        return out.toByteArray()
    }

    @Test
    fun storageCapPresetsDefaultTo3GbAndExposeExpectedValues() {
        assertEquals(LosslessStreamCacheCap.GB_3, LosslessStreamCacheCap.DEFAULT)
        assertEquals(3_000_000_000L, LosslessStreamCacheCap.DEFAULT.bytes)
        assertEquals(listOf(1, 2, 3, 5, 10), LosslessStreamCacheCap.entries.map { it.gigabytes })
        assertEquals(LosslessStreamCacheCap.GB_1, LosslessStreamCacheCap.fromGigabytes(1))
        assertEquals(LosslessStreamCacheCap.GB_10, LosslessStreamCacheCap.fromGigabytes(10))
        assertEquals(LosslessStreamCacheCap.DEFAULT, LosslessStreamCacheCap.fromGigabytes(999))
        assertEquals(LosslessStreamCacheCap.DEFAULT, LosslessStreamCacheCap.fromGigabytes(null))
    }

    @Test
    fun lruEvictionDynamicCapResizeAndClearProtectPermanentOfflineDownloads() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cacheDir = tempFolder.newFolder("lossless_stream_cache")
        val permanentDownloadsDir = tempFolder.newFolder("downloads")
        val permanentOfflineFile = File(permanentDownloadsDir, "pinned_track.flac").apply {
            writeBytes(ByteArray(2048) { 0x5A })
        }

        // Tiny 5 KiB cap so 3 x 2 KiB tracks deterministically trigger LRU eviction of the oldest track.
        val streamCache = LosslessStreamCache(
            cacheDirectory = cacheDir,
            databaseProviderFactory = { StandaloneDatabaseProvider(context) },
            initialCapBytes = 5 * 1024L,
            initialCapPreset = LosslessStreamCacheCap.GB_3,
            persistCapGb = {},
        )

        val payload1 = ByteArray(2048) { 1 }
        val payload2 = ByteArray(2048) { 2 }
        val payload3 = ByteArray(2048) { 3 }
        val nonLosslessPayload = ByteArray(2048) { 9 }

        val url1 = "https://catalog.test/track1.flac"
        val url2 = "https://catalog.test/track2.flac"
        val url3 = "https://catalog.test/track3.flac"
        val urlStandard = "https://catalog.test/standard.webm"

        val upstream = FakeHttpUpstreamFactory(
            mapOf(
                url1 to payload1,
                url2 to payload2,
                url3 to payload3,
                urlStandard to nonLosslessPayload,
            )
        )
        val routingFactory = streamCache.createRoutingDataSourceFactory(
            defaultDataSourceFactory = upstream,
            httpUpstreamFactory = upstream,
        )

        try {
            val key1 = LosslessStreamCache.losslessKeyFor("track1")
            val key2 = LosslessStreamCache.losslessKeyFor("track2")
            val key3 = LosslessStreamCache.losslessKeyFor("track3")

            // 1. Stream track1 and track2 -> both fit inside the 5 KiB LRU cap.
            assertArrayEquals(payload1, readFully(routingFactory, DataSpec.Builder().setUri(url1).setKey(key1).build()))
            Thread.sleep(15)
            assertArrayEquals(payload2, readFully(routingFactory, DataSpec.Builder().setUri(url2).setKey(key2).build()))
            assertTrue(streamCache.isFullyCached(key1))
            assertTrue(streamCache.isFullyCached(key2))
            assertEquals(1, upstream.openCounts[url1]?.get())

            // 2. Replaying track1 hits SimpleCache directly (zero new upstream opens) and refreshes its LRU recency!
            Thread.sleep(15)
            assertArrayEquals(payload1, readFully(routingFactory, DataSpec.Builder().setUri(url1).setKey(key1).build()))
            assertEquals("Replay must serve from Media3 SimpleCache", 1, upstream.openCounts[url1]?.get())

            // 3. Streaming track3 pushes usage over 5 KiB -> least-recently-used track2 is evicted, track1 & track3 remain.
            Thread.sleep(15)
            assertArrayEquals(payload3, readFully(routingFactory, DataSpec.Builder().setUri(url3).setKey(key3).build()))
            assertTrue("Recently touched track1 must be retained", streamCache.isFullyCached(key1))
            assertFalse("Oldest track2 must be evicted by LRU", streamCache.isFullyCached(key2))
            assertTrue("Newly streamed track3 must be cached", streamCache.isFullyCached(key3))
            assertTrue(streamCache.refreshUsage() <= 5 * 1024L)

            // 4. Non-lossless streams (null DataSpec.key) bypass the lossless LRU cache completely.
            assertArrayEquals(nonLosslessPayload, readFully(routingFactory, DataSpec.Builder().setUri(urlStandard).build()))
            assertEquals(4096L, streamCache.refreshUsage())

            // 5. Lowering the cap dynamically to 2.5 KiB immediately evicts oldest remaining track (track1).
            streamCache.setCapBytesInternal(2560L)
            assertFalse("Lowering cap must evict oldest span immediately", streamCache.isFullyCached(key1))
            assertTrue("Most recent track3 must remain within lowered cap", streamCache.isFullyCached(key3))
            assertTrue(streamCache.refreshUsage() <= 2560L)

            // 6. Clearing stream cache frees all LRU bytes while permanent offline downloads stay intact!
            val freed = streamCache.clearCache()
            assertTrue(freed >= 2048L)
            assertEquals(0L, streamCache.refreshUsage())
            assertFalse(streamCache.isFullyCached(key3))
            assertTrue("Permanent offline download must never be touched by stream cache", permanentOfflineFile.isFile)
            assertEquals(2048L, permanentOfflineFile.length())
        } finally {
            streamCache.release()
        }
    }

    @Test
    fun webmAndM4aFallbacksNeverWriteIntoLosslessStreamCacheWhileVerifiedFlacAndDashDo() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cacheDir = tempFolder.newFolder("lossless_webm_guard_cache")
        val streamCache = LosslessStreamCache(
            cacheDirectory = cacheDir,
            databaseProviderFactory = { StandaloneDatabaseProvider(context) },
            initialCapBytes = 1024 * 1024L,
            initialCapPreset = LosslessStreamCacheCap.GB_3,
            persistCapGb = {},
        )

        val webmPayload = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte()) + ByteArray(2044) { 7 }
        val m4aFallbackPayload = ByteArray(2048) { 8 }
        val flacPayload = "fLaC".toByteArray(Charsets.US_ASCII) + ByteArray(2044) { 3 }
        val eac3JocPayload = byteArrayOf(0x0B, 0x77, 0x01, 0x02) + ByteArray(2044) { 5 }
        val ac4Payload = byteArrayOf(0xAC.toByte(), 0x40, 0x01, 0x02) + ByteArray(2044) { 6 }
        val dashSegmentPayload = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte()) +
            ByteArray(2040) { 4 }

        val webmUrl = "http://127.0.0.1:43210/spotify/fallbackWebm"
        val m4aUrl = "http://127.0.0.1:43210/spotify/fallbackM4a"
        val flacUrl = "http://127.0.0.1:43210/spotify/verifiedFlac"
        val atmosEac3Url = "http://127.0.0.1:43210/spotify/verifiedAtmosEac3"
        val atmosAc4Url = "http://127.0.0.1:43210/spotify/verifiedAtmosAc4"
        val dashSegUrl = "https://sp-pr-fa.audio.tidal.com/tracks/seg1.m4s"

        val upstream = FakeHttpUpstreamFactory(
            payloads = mapOf(
                webmUrl to webmPayload,
                m4aUrl to m4aFallbackPayload,
                flacUrl to flacPayload,
                atmosEac3Url to eac3JocPayload,
                atmosAc4Url to ac4Payload,
                dashSegUrl to dashSegmentPayload,
            ),
            headersByUrl = mapOf(
                webmUrl to mapOf(
                    "Content-Type" to listOf("audio/webm"),
                    LosslessStreamCache.HEADER_LOSSLESS_VERIFIED to listOf("0"),
                ),
                m4aUrl to mapOf(
                    "Content-Type" to listOf("audio/mp4"),
                    LosslessStreamCache.HEADER_LOSSLESS_VERIFIED to listOf("0"),
                ),
                flacUrl to mapOf(
                    "Content-Type" to listOf("audio/flac"),
                    LosslessStreamCache.HEADER_LOSSLESS_VERIFIED to listOf("1"),
                ),
                atmosEac3Url to mapOf(
                    "Content-Type" to listOf("audio/eac3-joc"),
                    LosslessStreamCache.HEADER_LOSSLESS_VERIFIED to listOf("1"),
                ),
                atmosAc4Url to mapOf(
                    "Content-Type" to listOf("audio/ac4"),
                    LosslessStreamCache.HEADER_LOSSLESS_VERIFIED to listOf("1"),
                ),
                dashSegUrl to mapOf(
                    "Content-Type" to listOf("audio/mp4"),
                ),
            ),
        )
        val routingFactory = streamCache.createRoutingDataSourceFactory(
            defaultDataSourceFactory = upstream,
            httpUpstreamFactory = upstream,
        )

        try {
            // 1. Even if tagged with a `lossless:` key, a proxy fallback serving `audio/webm` must
            //    stream cleanly in ONE open and write ZERO bytes into lossless_stream_cache!
            val webmKey = LosslessStreamCache.losslessKeyFor("fallbackWebm")
            assertArrayEquals(webmPayload, readFully(routingFactory, DataSpec.Builder().setUri(webmUrl).setKey(webmKey).build()))
            assertEquals("Must not issue a second HTTP open when bypassing cache", 1, upstream.openCounts[webmUrl]?.get())
            assertFalse("WebM fallback must never be cached in lossless_stream_cache", streamCache.isFullyCached(webmKey))
            assertEquals(0L, streamCache.refreshUsage())

            // 2. YouTube `audio/mp4` (AAC) fallback with X-PixlAudio-Lossless: 0 must also be excluded.
            val m4aKey = LosslessStreamCache.losslessKeyFor("fallbackM4a")
            assertArrayEquals(m4aFallbackPayload, readFully(routingFactory, DataSpec.Builder().setUri(m4aUrl).setKey(m4aKey).build()))
            assertEquals(1, upstream.openCounts[m4aUrl]?.get())
            assertFalse("YouTube M4A fallback must never enter lossless_stream_cache", streamCache.isFullyCached(m4aKey))
            assertEquals(0L, streamCache.refreshUsage())

            // 3. Verified `audio/flac` streams in ONE open and caches straight into SimpleCache.
            val flacKey = LosslessStreamCache.losslessKeyFor("verifiedFlac")
            assertArrayEquals(flacPayload, readFully(routingFactory, DataSpec.Builder().setUri(flacUrl).setKey(flacKey).build()))
            assertEquals("PreOpenedDataSource must avoid duplicate upstream opens", 1, upstream.openCounts[flacUrl]?.get())
            assertTrue("Verified FLAC must be cached in lossless_stream_cache", streamCache.isFullyCached(flacKey))
            assertEquals(2048L, streamCache.refreshUsage())

            // Replay hits SimpleCache directly without reopening upstream.
            assertArrayEquals(flacPayload, readFully(routingFactory, DataSpec.Builder().setUri(flacUrl).setKey(flacKey).build()))
            assertEquals(1, upstream.openCounts[flacUrl]?.get())

            // 4. Verified DASH fMP4 FLAC segment (`lossless:dash:` key + `audio/mp4`) IS cached.
            val dashKey = LosslessStreamCache.segmentKeyFor("track", "tidal_seg1")
            assertArrayEquals(dashSegmentPayload, readFully(routingFactory, DataSpec.Builder().setUri(dashSegUrl).setKey(dashKey).build()))
            assertTrue("DASH fMP4 FLAC segment must be cached", streamCache.isFullyCached(dashKey))
            assertEquals(4096L, streamCache.refreshUsage())

            // 5. Verified Dolby Atmos streams (`audio/eac3-joc` and `audio/ac4`) ARE cached cleanly.
            val eac3Key = LosslessStreamCache.losslessKeyFor("verifiedAtmosEac3")
            assertArrayEquals(eac3JocPayload, readFully(routingFactory, DataSpec.Builder().setUri(atmosEac3Url).setKey(eac3Key).build()))
            assertEquals(1, upstream.openCounts[atmosEac3Url]?.get())
            assertTrue("Verified Atmos E-AC-3 JOC must be cached", streamCache.isFullyCached(eac3Key))

            val ac4Key = LosslessStreamCache.losslessKeyFor("verifiedAtmosAc4")
            assertArrayEquals(ac4Payload, readFully(routingFactory, DataSpec.Builder().setUri(atmosAc4Url).setKey(ac4Key).build()))
            assertEquals(1, upstream.openCounts[atmosAc4Url]?.get())
            assertTrue("Verified Atmos AC-4 must be cached", streamCache.isFullyCached(ac4Key))
            assertEquals(8192L, streamCache.refreshUsage())

            // 6. Magic byte detector distinguishes FLAC/Atmos/fMP4/MPD vs WebM EBML.
            assertTrue(LosslessStreamCache.hasValidLosslessMagic(flacPayload))
            assertTrue(LosslessStreamCache.hasValidLosslessMagic(eac3JocPayload))
            assertTrue(LosslessStreamCache.hasValidLosslessMagic(ac4Payload))
            assertTrue(LosslessStreamCache.hasValidLosslessMagic(dashSegmentPayload))
            // A manifest is no audio, wherever an earlier version left one.
            assertFalse(LosslessStreamCache.hasValidLosslessMagic("<?xml version=\"1.0\"?><MPD/>".toByteArray()))
            assertFalse(LosslessStreamCache.hasValidLosslessMagic(webmPayload))
        } finally {
            streamCache.release()
        }
    }

    /** A file the way the local proxy serves it: ranges with the whole length, FLAC, marked as verified. */
    private class RangedFile(var bytes: ByteArray, var lossless: Boolean = true) : DataSource.Factory {
        val requests = mutableListOf<LongRange>()

        override fun createDataSource(): DataSource = object : BaseDataSource(true) {
            private var spec: DataSpec? = null
            private var position = 0
            private var end = 0

            override fun open(dataSpec: DataSpec): Long {
                spec = dataSpec
                position = dataSpec.position.toInt()
                end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) bytes.size else minOf(bytes.size, position + dataSpec.length.toInt())
                requests += position.toLong()..end.toLong()
                transferStarted(dataSpec)
                return (end - position).toLong()
            }

            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                if (position >= end) return C.RESULT_END_OF_INPUT
                val count = minOf(length, end - position)
                System.arraycopy(bytes, position, buffer, offset, count)
                position += count
                return count
            }

            override fun getUri(): Uri? = spec?.uri

            override fun getResponseHeaders(): Map<String, List<String>> = buildMap {
                put("Content-Type", listOf(if (lossless) "audio/flac" else "audio/webm"))
                put(LosslessStreamCache.HEADER_LOSSLESS_VERIFIED, listOf(if (lossless) "1" else "0"))
                val asked = spec
                if (asked != null && (asked.position != 0L || asked.length != C.LENGTH_UNSET.toLong())) {
                    put("Content-Range", listOf("bytes ${asked.position}-${end - 1}/${bytes.size}"))
                }
            }

            override fun close() { spec = null }
        }
    }

    private fun flac(size: Int, fill: Byte) = "fLaC".toByteArray(Charsets.US_ASCII) + ByteArray(size - 4) { fill }

    private fun withCache(name: String, block: (LosslessStreamCache) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val cache = LosslessStreamCache(
            cacheDirectory = File(tempFolder.root, name),
            databaseProviderFactory = { StandaloneDatabaseProvider(context) },
            initialCapBytes = 1024 * 1024L,
            initialCapPreset = LosslessStreamCacheCap.GB_3,
            persistCapGb = {},
        )
        try { block(cache) } finally { cache.release() }
    }

    private val url = "http://127.0.0.1:43210/spotify/song"
    private val key = LosslessStreamCache.losslessKeyFor("song")

    private fun spec(position: Long = 0L, length: Long = C.LENGTH_UNSET.toLong()) =
        DataSpec.Builder().setUri(url).setKey(key).setPosition(position).setLength(length).build()

    @Test
    fun aManifestIsNeverKept() = withCache("manifest") { cache ->
        val mpd = "http://127.0.0.1:43210/spotify/song/manifest.mpd"
        val upstream = FakeHttpUpstreamFactory(
            mapOf(mpd to "<?xml version=\"1.0\"?><MPD/>".toByteArray()),
            mapOf(mpd to mapOf("Content-Type" to listOf("application/dash+xml"), LosslessStreamCache.HEADER_LOSSLESS_VERIFIED to listOf("1"))),
        )
        val routing = cache.createRoutingDataSourceFactory(upstream, upstream)
        // Even under a key of this cache.
        for (someKey in listOf(key, LosslessStreamCache.segmentKeyFor("song", "0"))) {
            repeat(2) { readFully(routing, DataSpec.Builder().setUri(mpd).setKey(someKey).build()) }
            assertEquals(0L, cache.cachedBytesFor(someKey))
        }
        assertEquals(4, upstream.openCounts[mpd]?.get())
    }

    @Test
    fun manifestsLeftByAnEarlierVersionAreRemoved() {
        val oldKey = "${LosslessStreamCache.DASH_KEY_PREFIX}song"
        withCache("old") { cache ->
            val simple = cache.getOrCreateCache()
            for ((k, bytes) in mapOf(oldKey to "<?xml version=\"1.0\"?><MPD/>".toByteArray(), key to flac(64, 1))) {
                val hole = simple.startReadWrite(k, 0L, bytes.size.toLong())
                simple.startFile(k, 0L, bytes.size.toLong()).also { it.writeBytes(bytes); simple.commitFile(it, bytes.size.toLong()) }
                simple.releaseHoleSpan(hole)
            }
            assertTrue(cache.cachedBytesFor(oldKey) > 0L)
        }
        withCache("old") { cache ->
            assertEquals(0L, cache.cachedBytesFor(oldKey))
            assertEquals(64L, cache.cachedBytesFor(key))
        }
    }

    @Test
    fun theRestOfASongNeverComesFromAnotherFile() = withCache("splice") { cache ->
        val file = RangedFile(flac(4_000, 1))
        val routing = cache.createRoutingDataSourceFactory(file, file)
        // The first part was heard, then the song was skipped.
        routing.createDataSource().apply {
            open(spec())
            var left = 1_000
            val buffer = ByteArray(250)
            while (left > 0) left -= read(buffer, 0, minOf(left, buffer.size))
            close()
        }
        assertEquals(1_000L, cache.cachedBytesFor(key))

        // Same file: carries on.
        val whole = file.bytes
        // Another source answers now, with a longer file.
        for ((other, lossless) in listOf(flac(5_000, 2) to true, flac(3_000, 3) to false)) {
            file.bytes = other
            file.lossless = lossless
            val failure = runCatching { readFully(routing, spec()) }.exceptionOrNull()
            assertTrue("$failure", failure is SourceChangedException)
            assertEquals("nothing of the mix may stay", 0L, cache.cachedBytesFor(key))
            // Prepared again, the song is wholly the new file.
            assertArrayEquals(other, readFully(routing, spec()))
            // Back to a kept first part of the old file for the second case.
            cache.removeKey(key)
            file.bytes = whole
            file.lossless = true
            readFully(routing, spec(0L, 1_000L))
            assertEquals(1_000L, cache.cachedBytesFor(key))
        }

        // Untouched: the kept part and the network make one song.
        assertArrayEquals(whole, readFully(routing, spec()))
        assertTrue(cache.isFullyCached(key))
    }

    @Test
    fun aPlaceInOneFileMeansNothingInAKeptOne() = withCache("place") { cache ->
        val file = RangedFile(ByteArray(4_000) { 1 }, lossless = false)
        val routing = cache.createRoutingDataSourceFactory(file, file)
        val source = routing.createDataSource()
        source.open(DataSpec.Builder().setUri(url).build()); source.close()
        // Meanwhile the next round of the same song has kept the better file.
        file.bytes = flac(6_000, 2)
        file.lossless = true
        readFully(routing, spec())
        assertTrue(cache.isFullyCached(key))
        assertTrue(runCatching { source.open(spec(2_000L)) }.exceptionOrNull() is SourceChangedException)
    }

    @Test
    fun aStreamThatIsNotKeptIsNotSplicedEither() = withCache("plain") { cache ->
        val file = RangedFile(ByteArray(4_000) { 1 }, lossless = false)
        val source = cache.createRoutingDataSourceFactory(file, file).createDataSource()
        val plain = DataSpec.Builder().setUri(url)
        source.open(plain.build()); source.close()
        source.open(plain.setPosition(1_000L).build()); source.close()
        file.bytes = ByteArray(6_000) { 2 }
        assertTrue(runCatching { source.open(plain.setPosition(2_000L).build()) }.exceptionOrNull() is SourceChangedException)
        // From the start it may be any file, and that one counts from then on.
        source.open(plain.setPosition(0L).build()); source.close()
        source.open(plain.setPosition(2_000L).build()); source.close()
    }

    @Test
    fun claimingAKeyForAnotherFileDropsAPartButNotAWholeSong() = withCache("claim") { cache ->
        val file = RangedFile(flac(4_000, 1))
        val routing = cache.createRoutingDataSourceFactory(file, file)
        cache.claim(key, "tidal:1")
        readFully(routing, spec(0L, 1_000L))
        cache.claim(key, "tidal:1")
        assertEquals(1_000L, cache.cachedBytesFor(key))
        cache.claim(key, "monochrome:9")
        assertEquals(0L, cache.cachedBytesFor(key))
        readFully(routing, spec())
        assertTrue(cache.isFullyCached(key))
        cache.claim(key, "tidal:1")
        assertTrue(cache.isFullyCached(key))
    }
}
