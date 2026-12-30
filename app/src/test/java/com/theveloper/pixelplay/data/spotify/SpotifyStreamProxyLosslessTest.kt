package com.theveloper.pixelplay.data.spotify

import com.theveloper.pixelplay.data.brain.source.OutsideTrack
import com.theveloper.pixelplay.data.brain.source.EphemeralTrackLookup
import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.database.SpotifyMatchState
import com.theveloper.pixelplay.data.database.SpotifySongEntity
import com.theveloper.pixelplay.data.lossless.LosslessResolutionOutcome
import com.theveloper.pixelplay.data.lossless.LosslessStreamResolver
import com.theveloper.pixelplay.data.lossless.LosslessTrackMetadata
import com.theveloper.pixelplay.data.lossless.ResolvedLosslessAudio
import com.theveloper.pixelplay.data.lossless.SegmentedStreams
import com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_DOWNLOAD
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_HEADER
import com.theveloper.pixelplay.data.youtube.ChainedYouTubeStreamResolver
import com.theveloper.pixelplay.data.youtube.ResolvedStream
import com.theveloper.pixelplay.data.youtube.piped.PipedStreamResolver
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.util.Collections
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The proxy with a lossless source whose answers are scripted: segments, refusals, the quality setting, offline copies. */
class SpotifyStreamProxyLosslessTest {
    private val id = "0DiWol3AO6WpXZgp0goxAV"
    private val quality = MutableStateFlow(AudioQuality.PRO)
    private val upstream = Collections.synchronizedList(mutableListOf<String>())
    @Volatile private var nameless = false
    private val silent = Collections.synchronizedSet(mutableSetOf<String>())

    /** How often an address fails before it works, and with what: an HTTP status, or 0 for a connection that breaks off. */
    private val stumbles = Collections.synchronizedMap(mutableMapOf<String, MutableList<Int>>())
    private val refused = Collections.synchronizedSet(mutableSetOf<String>())

    /** What the lossless source says, per lookup. */
    private var answer: (LosslessTrackMetadata) -> ResolvedLosslessAudio? = { null }
    /** A lookup made earlier has found the song. */
    @Volatile private var answerAtHand = false
    /** The source could not say. */
    @Volatile private var cannotSay = false
    private val lookups = Collections.synchronizedList(mutableListOf<LosslessTrackMetadata>())

    private val resolver = object : LosslessStreamResolver {
        override val id = "scripted"
        override suspend fun resolve(track: LosslessTrackMetadata): LosslessResolutionOutcome {
            lookups += track
            if (cannotSay) return LosslessResolutionOutcome.Failed("resting")
            return answer(track)?.let { LosslessResolutionOutcome.Resolved(it) } ?: LosslessResolutionOutcome.NotFound
        }
        override fun isVerifiedStreamUrl(url: String) = "audio.tidal.com" in url || url.startsWith(ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME)
        override fun hasAnswerFor(trackId: String) = answerAtHand
    }

    /** FLAC, with [hz] in its STREAMINFO. */
    private fun flac(hz: Int, size: Int = 4_096): ByteArray {
        val head = ByteArray(42)
        "fLaC".toByteArray().copyInto(head)
        head[4] = 0x80.toByte(); head[7] = 34
        head[8] = 0x10; head[10] = 0x10
        head[18] = (hz shr 12).toByte()
        head[19] = (hz shr 4).toByte()
        head[20] = (((hz and 0xF) shl 4) or (1 shl 1) or 0).toByte()
        head[21] = 0xF0.toByte()
        return head + ByteArray(size - head.size) { 7 }
    }

    private val files = HashMap<String, ByteArray>()

    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val request = chain.request()
        if (request.url.host == "127.0.0.1") return@Interceptor chain.proceed(request)
        val url = request.url.toString()
        upstream += url
        if (url in silent) throw java.net.SocketTimeoutException("timeout")
        if (nameless) throw java.net.UnknownHostException("a.audio.tidal.com")
        val bytes = files[request.url.encodedPath]
        val respond = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
        stumbles[request.url.encodedPath]?.removeFirstOrNull()?.let { status ->
            if (status == 0) throw java.net.SocketException("Connection reset")
            return@Interceptor respond.code(status).body("".toResponseBody("text/plain".toMediaType())).build()
        }
        if (url in refused || bytes == null) {
            return@Interceptor respond.code(403).body("".toResponseBody("text/plain".toMediaType())).build()
        }
        val type = if (request.url.host.endsWith("googlevideo.com")) "audio/webm" else "audio/flac"
        val range = request.header("Range")?.removePrefix("bytes=")
        if (range == null) return@Interceptor respond.code(200).body(bytes.toResponseBody(type.toMediaType())).build()
        val from = range.substringBefore('-').toInt()
        val to = minOf(range.substringAfter('-').toIntOrNull() ?: Int.MAX_VALUE, bytes.size - 1)
        respond.code(206).header("Content-Range", "bytes $from-$to/${bytes.size}")
            .body(bytes.copyOfRange(from, to + 1).toResponseBody(type.toMediaType())).build()
    }).build()

    private val dao = mockk<SpotifyDao>(relaxed = true) {
        coEvery { getSongBySpotifyId(id) } returns SpotifySongEntity(
            id = "p_$id", spotifyId = id, playlistId = "p", title = "One More Time", artist = "Daft Punk", album = "Discovery",
            albumId = null, durationMs = 320_000L, albumArtUrl = null, isrc = null, dateAdded = 1L,
            matchedVideoId = "dQw4w9WgXcQ", matchState = SpotifyMatchState.MATCHED,
        )
        coEvery { getMatchedVideoId(id) } returns "dQw4w9WgXcQ"
    }

    private val ephemeral = mockk<EphemeralTrackLookup>(relaxed = true) {
        coEvery { videoIdFor(any()) } returns null
        coEvery { trackFor(any()) } returns null
    }

    private val proxy = SpotifyStreamProxy(
        okHttpClient = http,
        spotifyDao = dao,
        trackMatcher = mockk(relaxed = true),
        streamResolver = mockk<ChainedYouTubeStreamResolver>(relaxed = true) {
            coEvery { resolveStream("dQw4w9WgXcQ", validate = false, excludedStrategies = any()) } returns
                ResolvedStream(url = "https://rr1---sn.googlevideo.com/videoplayback?itag=251", userAgent = "UA", strategyName = "YT")
        },
        newPipeStreamResolver = mockk(relaxed = true),
        pipedStreamResolver = mockk<PipedStreamResolver>(relaxed = true) { every { trustedHosts } returns emptySet() },
        userPreferencesRepository = mockk<UserPreferencesRepository>(relaxed = true) { every { audioQualityFlow } returns quality },
        ephemeralTracks = ephemeral,
        songIsrcResolver = SongIsrcResolver(dao),
        losslessStreamResolver = resolver,
        losslessStreamCache = mockk<LosslessStreamCache>(relaxed = true),
    )

    @AfterEach
    fun stop() {
        proxy.stop()
        http.connectionPool.evictAll()
        http.dispatcher.executorService.shutdownNow()
    }

    private fun segmented(signature: String, ageMs: Long = 0L) = ResolvedLosslessAudio(
        streamUrl = "${ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME}77",
        mimeType = ResolvedLosslessAudio.MIME_DASH_MPD,
        providerId = "tidal", providerTrackId = "77", sampleRateHz = 48_000,
        dashManifestXml = "<MPD><!-- $signature --></MPD>",
        dashSegmentUrls = List(3) { "https://a.audio.tidal.com/$it.mp4?s=$signature" },
        resolvedAtMs = System.currentTimeMillis() - ageMs,
    )

    private fun single(name: String, hz: Int, ageMs: Long = 0L) = ResolvedLosslessAudio(
        streamUrl = "https://a.audio.tidal.com/$name.flac", providerId = "tidal", providerTrackId = name, sampleRateHz = hz,
        resolvedAtMs = System.currentTimeMillis() - ageMs,
    )

    private fun get(url: String, download: Boolean = false): Pair<Int, ByteArray> {
        val request = Request.Builder().url(url).apply { if (download) header(PROXY_PURPOSE_HEADER, PROXY_PURPOSE_DOWNLOAD) }.build()
        return http.newCall(request).execute().use { it.code to it.body.bytes() }
    }

    @Test
    fun `a song in segments is read through its manifest, which is never given a key`() = runBlocking {
        answer = { segmented("a") }
        assertTrue(proxy.mayComeInSegments(id))
        val prepared = proxy.prepareStreamForPlayback(id)!!
        assertNull(prepared.cacheKey)
        val manifest = Request.Builder().url(prepared.dashManifestUrl!!).build()
        http.newCall(manifest).execute().use { response ->
            assertEquals("no-store", response.header("Cache-Control"))
            assertNull(response.header(LosslessStreamCache.HEADER_LOSSLESS_VERIFIED))
            assertTrue("<!-- a -->" in response.body.string())
        }
        val key = proxy.segmentCacheKey(segmented("a").dashSegmentUrls[1])
        assertTrue(LosslessStreamCache.isDashCacheKey(key))
        assertNull(proxy.segmentCacheKey("https://a.audio.tidal.com/1.mp4?s=other"))
    }

    @Test
    fun `lapsed signatures are renewed, refused fresh ones move the song to YouTube`() = runBlocking {
        val oldAge = SegmentedStreams.MAX_AGE_MS - 200L
        var signature = "a"
        answer = { segmented(signature, if (signature == "a") oldAge else 0L) }
        assertNotNull(proxy.prepareStreamForPlayback(id)!!.dashManifestUrl)
        Thread.sleep(250L)

        // An hour later in the same session: asked again before it plays, without any refusal.
        signature = "b"
        val manifest = proxy.prepareStreamForPlayback(id)!!.dashManifestUrl!!
        assertTrue("<!-- b -->" in String(get(manifest).second))

        assertTrue(proxy.onSegmentRefused(segmented("b").dashSegmentUrls[2]))
        assertFalse(proxy.mayComeInSegments(id))
        val next = proxy.prepareStreamForPlayback(id)!!
        assertNull(next.dashManifestUrl)
        assertFalse(next.isLossless)
        // Nobody's segment: not ours to recover.
        assertFalse(proxy.onSegmentRefused("https://elsewhere.example/1.mp4"))
    }

    @Test
    fun `segments refused because they lapsed are no mark against the source`() = runBlocking {
        val signed = segmented("a", SegmentedStreams.MAX_AGE_MS - 200L)
        answer = { signed }
        proxy.prepareStreamForPlayback(id)
        Thread.sleep(250L)
        assertTrue(proxy.onSegmentRefused(signed.dashSegmentUrls[0]))
        answer = { segmented("b") }
        assertNotNull(proxy.prepareStreamForPlayback(id)!!.dashManifestUrl)
    }

    @Test
    fun `the offline copy of Atmos in segments is a plain file, and says nothing about what plays`() = runBlocking {
        val copy = flac(44_100)
        files["/cd.flac"] = copy
        answer = { if (it.singleFileOnly) single("cd", 44_100) else segmented("a").copy(audioCodecMimeType = ResolvedLosslessAudio.MIME_EAC3_JOC) }
        val prepared = proxy.prepareStreamForPlayback(id)!!
        val (code, bytes) = get(prepared.proxyUrl, download = true)
        assertEquals(200, code)
        assertArrayEquals(copy, bytes)
        assertEquals(48_000, proxy.activeStreamFactsFor(id)?.sampleRateHz)
        assertNotNull(proxy.prepareStreamForPlayback(id)!!.dashManifestUrl)
    }

    @Test
    fun `without a plain file the segments are still better than nothing`() = runBlocking {
        for (i in 0..2) files["/$i.mp4"] = ByteArray(10) { i.toByte() }
        answer = { if (it.singleFileOnly) null else segmented("a").copy(audioCodecMimeType = ResolvedLosslessAudio.MIME_EAC3_JOC) }
        val prepared = proxy.prepareStreamForPlayback(id)!!
        assertEquals(30, get(prepared.proxyUrl, download = true).second.size)
    }

    /** The better source was a moment too late when the song started. */
    @Test
    fun `a song that plays from YouTube is saved from the better source, and plays on undisturbed`() = runBlocking {
        files["/videoplayback"] = ByteArray(2_000) { 1 }
        for (i in 0..2) files["/$i.mp4"] = ByteArray(10) { i.toByte() }
        cannotSay = true
        val url = proxy.prepareStreamForPlayback(id, newStart = true)!!.proxyUrl
        assertArrayEquals(files["/videoplayback"], get(url).second)

        cannotSay = false
        answerAtHand = true
        answer = { segmented("a") }
        assertArrayEquals(ByteArray(30) { (it / 10).toByte() }, get(url, download = true).second)
        // The player comes back for the rest of the file it has the beginning of.
        val rest = http.newCall(Request.Builder().url(url).header("Range", "bytes=1000-").build()).execute().use { it.code to it.body.bytes() }
        assertEquals(206, rest.first)
        assertArrayEquals(ByteArray(1_000) { 1 }, rest.second)
    }

    @Test
    fun `a segment that breaks off is asked for again, not the whole song`() = runBlocking {
        for (i in 0..2) files["/$i.mp4"] = ByteArray(10) { i.toByte() }
        stumbles["/1.mp4"] = mutableListOf(0, 503)
        answer = { segmented("a") }
        val prepared = proxy.prepareStreamForPlayback(id)!!
        upstream.clear()
        assertArrayEquals(ByteArray(30) { (it / 10).toByte() }, get(prepared.proxyUrl, download = true).second)
        assertEquals(listOf("0", "1", "1", "1", "2"), upstream.filter { "tidal" in it }.map { it.substringAfterLast('/').substringBefore('.') })
    }

    @Test
    fun `a segment that is refused, or fails again and again, ends the copy instead of leaving a hole in it`() = runBlocking {
        for (i in 0..2) files["/$i.mp4"] = ByteArray(10) { i.toByte() }
        answer = { segmented("a") }
        val prepared = proxy.prepareStreamForPlayback(id)!!
        for ((failures, asked) in listOf(mutableListOf(403) to 1, mutableListOf(0, 0, 0) to 3)) {
            stumbles["/1.mp4"] = failures
            upstream.clear()
            assertThrows(java.io.IOException::class.java) { get(prepared.proxyUrl, download = true) }
            assertEquals(asked, upstream.count { "/1.mp4" in it })
            assertEquals(0, upstream.count { "/2.mp4" in it })
        }
    }

    @Test
    fun `FLAC in segments is saved as it is, without another lookup`() = runBlocking {
        for (i in 0..2) files["/$i.mp4"] = ByteArray(10) { i.toByte() }
        answer = { segmented("a") }
        val prepared = proxy.prepareStreamForPlayback(id)!!
        val before = lookups.size
        val (code, bytes) = get(prepared.proxyUrl, download = true)
        assertEquals(200, code)
        assertArrayEquals(ByteArray(30) { (it / 10).toByte() }, bytes)
        assertEquals(before, lookups.size)
    }

    @Test
    fun `a lower quality setting asks for the smaller edition of a song heard in a larger one`() = runBlocking {
        files["/big.flac"] = flac(96_000)
        files["/small.flac"] = flac(44_100)
        answer = { if (it.maxSampleRateHz == null) single("big", 96_000) else single("small", 44_100) }
        quality.value = AudioQuality.STUDIO_PRO
        val first = proxy.prepareStreamForPlayback(id)!!
        assertArrayEquals(files["/big.flac"], get(first.proxyUrl).second)
        assertTrue(first.sourceTag!!.contains("big"))

        quality.value = AudioQuality.PRO
        val second = proxy.prepareStreamForPlayback(id)!!
        assertTrue(second.isLossless)
        assertArrayEquals(files["/small.flac"], get(second.proxyUrl).second)
        assertTrue(first.sourceTag != second.sourceTag)
    }

    @Test
    fun `a higher quality setting asks for the larger edition, once`() = runBlocking {
        files["/big.flac"] = flac(96_000)
        files["/small.flac"] = flac(44_100)
        answer = { if (it.maxSampleRateHz == null) single("big", 96_000) else single("small", 44_100) }
        quality.value = AudioQuality.PRO
        assertArrayEquals(files["/small.flac"], get(proxy.prepareStreamForPlayback(id)!!.proxyUrl).second)

        quality.value = AudioQuality.STUDIO_PRO
        assertArrayEquals(files["/big.flac"], get(proxy.prepareStreamForPlayback(id)!!.proxyUrl).second)
        val asked = lookups.size
        proxy.prepareStreamForPlayback(id)
        assertEquals(asked, lookups.size)
    }

    @Test
    fun `also when the change is only noticed at the file's first bytes`() = runBlocking {
        files["/big.flac"] = flac(96_000)
        files["/small.flac"] = flac(44_100)
        answer = { if (it.maxSampleRateHz == null) single("big", 96_000) else single("small", 44_100) }
        quality.value = AudioQuality.STUDIO_PRO
        val url = proxy.prepareStreamForPlayback(id)!!.proxyUrl
        quality.value = AudioQuality.PRO
        assertArrayEquals(files["/small.flac"], get(url).second)
    }

    @Test
    fun `a source with nothing small enough is not asked over and over`() = runBlocking {
        files["/big.flac"] = flac(96_000)
        files["/videoplayback"] = ByteArray(2_000) { 1 }
        // Says nothing about its rate: only the first bytes tell.
        answer = { single("big", 96_000).copy(sampleRateHz = null) }
        val url = proxy.prepareStreamForPlayback(id)!!.proxyUrl
        assertArrayEquals(files["/videoplayback"], get(url).second)
        val asked = lookups.size
        assertFalse(proxy.mayComeInSegments("bad id"))
        proxy.clearRemoteLosslessCache()
        proxy.prepareStreamForPlayback(id)
        assertEquals(asked + 1, lookups.size) // forgotten with everything else
    }

    @Test
    fun `a plain file whose host is silent is replaced before the player notices`() = runBlocking {
        files["/cd.flac"] = flac(44_100)
        files["/videoplayback"] = ByteArray(2_000) { 1 }
        silent += "https://a.audio.tidal.com/cd.flac"
        answer = { single("cd", 44_100) }
        val url = proxy.prepareStreamForPlayback(id)!!.proxyUrl
        val (code, bytes) = get(url)
        assertEquals(200, code)
        assertArrayEquals(files["/videoplayback"], bytes)
        assertEquals(1, upstream.count { "tidal" in it })
        assertFalse(proxy.prepareStreamForPlayback(id)!!.isLossless)
    }

    @Test
    fun `a dropout in the middle of a file leaves its address alone`() = runBlocking {
        files["/cd.flac"] = flac(44_100)
        answer = { single("cd", 44_100) }
        val url = proxy.prepareStreamForPlayback(id)!!.proxyUrl
        fun from(byte: Int) = http.newCall(Request.Builder().url(url).header("Range", "bytes=$byte-").build()).execute().use { it.code to it.body.bytes().size }
        nameless = true
        assertEquals(502, from(1_000).first)
        nameless = false
        assertEquals(206 to 3_096, from(1_000))

        // Nor is silence the host's while the phone has no network at all.
        silent += "https://a.audio.tidal.com/cd.flac"
        proxy.hasNetwork = { false }
        assertEquals(502, from(0).first)
        silent.clear()
        assertEquals(206 to 4_096, from(0))
        assertTrue(upstream.none { "googlevideo" in it })
    }

    @Test
    fun `a song whose cached address lapsed can still be given up`() = runBlocking {
        answer = { segmented("a") }
        proxy.prepareStreamForPlayback(id)
        val forget = com.theveloper.pixelplay.data.stream.CloudStreamProxy::class.java.getDeclaredMethod("invalidateCachedUrl", Any::class.java)
        forget.isAccessible = true
        forget.invoke(proxy, id)
        assertTrue(proxy.giveUpOnLossless(id, 0L))
        assertFalse(proxy.prepareStreamForPlayback(id)!!.isLossless)
    }

    @Test
    fun `segments are never served into the middle of the file a song came from before`() = runBlocking {
        answer = { segmented("a") }
        assertTrue(proxy.ensureReady())
        val request = Request.Builder().url(proxy.getProxyUrl(id)).header("Range", "bytes=1000-").build()
        http.newCall(request).execute().use { assertEquals(409, it.code) }
        assertTrue(upstream.isEmpty())
    }

    @Test
    fun `only a lossless source that had its time is given up`() = runBlocking {
        assertFalse(proxy.giveUpOnLossless(id, 0L))
        answer = { segmented("a") }
        proxy.prepareStreamForPlayback(id)
        assertFalse(proxy.giveUpOnLossless(id, 60_000L))
        assertTrue(proxy.giveUpOnLossless(id, 0L))
        assertFalse(proxy.prepareStreamForPlayback(id)!!.isLossless)
        assertFalse(proxy.giveUpOnLossless(id, 0L))
    }

    @Test
    fun `an old address that is refused is renewed at the same source first`() = runBlocking {
        files["/old.flac"] = flac(44_100)
        files["/new.flac"] = flac(44_100, 5_000)
        refused += "https://a.audio.tidal.com/old.flac"
        answer = { single("old", 44_100, ageMs = SegmentedStreams.MAX_AGE_MS + 1_000L) }
        assertTrue(proxy.ensureReady())
        proxy.prepareForRelay(id)
        answer = { single("new", 44_100) }
        assertArrayEquals(files["/new.flac"], get(proxy.getProxyUrl(id)).second)
        assertTrue(upstream.none { "googlevideo" in it })
    }

    @Test
    fun `an answer that came too late is there at the next start, not in the middle of the song`() = runBlocking {
        answer = {
            Thread.sleep(2_600L)
            answerAtHand = true
            single("cd", 44_100)
        }
        assertFalse(proxy.prepareStreamForPlayback(id, newStart = true)!!.isLossless)
        assertFalse(answerAtHand)
        // The song plays from YouTube, and the lookup goes on behind it.
        val until = System.nanoTime() + 5_000_000_000L
        while (!answerAtHand && System.nanoTime() < until) Thread.sleep(20L)
        assertTrue(answerAtHand)

        answer = { single("cd", 44_100) }
        assertFalse(proxy.prepareStreamForPlayback(id)!!.isLossless)
        assertTrue(proxy.prepareStreamForPlayback(id, newStart = true)!!.isLossless)
    }

    @Test
    fun `a source that could not say is asked again after a while, one that said no is not`() = runBlocking {
        cannotSay = true
        assertFalse(proxy.prepareStreamForPlayback(id, newStart = true)!!.isLossless)
        cannotSay = false
        answer = { single("cd", 44_100) }
        assertFalse(proxy.prepareStreamForPlayback(id, newStart = true)!!.isLossless)

        val field = SpotifyStreamProxy::class.java.getDeclaredField("stoodInSinceMs").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST")
        val since = field.get(proxy) as MutableMap<String, Long>
        since[id] = System.currentTimeMillis() - 121_000L
        assertTrue(proxy.prepareStreamForPlayback(id, newStart = true)!!.isLossless)
        assertTrue(since.isEmpty())

        proxy.clearRemoteLosslessCache()
        answer = { null }
        assertFalse(proxy.prepareStreamForPlayback(id, newStart = true)!!.isLossless)
        assertTrue(since.isEmpty())
    }

    @Test
    fun `a source that was refused is no longer what the song waits for`() = runBlocking {
        files["/videoplayback"] = ByteArray(3_000) { 5 }
        refused += single("cd", 44_100).streamUrl
        answer = { single("cd", 44_100) }
        val prepared = proxy.prepareStreamForPlayback(id)!!
        assertTrue(prepared.isLossless)
        assertArrayEquals(files["/videoplayback"], get(prepared.proxyUrl).second)

        val forget = com.theveloper.pixelplay.data.stream.CloudStreamProxy::class.java.getDeclaredMethod("invalidateCachedUrl", Any::class.java)
        forget.isAccessible = true
        forget.invoke(proxy, id)
        assertFalse(proxy.giveUpOnLossless(id, 0L))
    }

    @Test
    fun `a better file that failed once is asked for again at a later start`() = runBlocking {
        files["/videoplayback"] = ByteArray(3_000) { 5 }
        refused += single("cd", 44_100).streamUrl
        answer = { single("cd", 44_100) }
        assertArrayEquals(files["/videoplayback"], get(proxy.prepareStreamForPlayback(id, newStart = true)!!.proxyUrl).second)
        assertFalse(proxy.prepareStreamForPlayback(id, newStart = true)!!.isLossless)

        // More than two minutes later.
        refused.clear()
        fun <T> field(name: String): T {
            @Suppress("UNCHECKED_CAST")
            return SpotifyStreamProxy::class.java.getDeclaredField(name).apply { isAccessible = true }.get(proxy) as T
        }
        field<MutableMap<String, *>>("failuresById").clear()
        field<MutableMap<String, Long>>("stoodInSinceMs").let { it[id] = it.getValue(id) - 121_000L }
        assertTrue(proxy.prepareStreamForPlayback(id, newStart = true)!!.isLossless)
    }

    @Test
    fun `refused segments are no longer what the song waits for`() = runBlocking {
        answer = { segmented("fresh") }
        assertNotNull(proxy.prepareStreamForPlayback(id)!!.dashManifestUrl)
        assertTrue(proxy.onSegmentRefused(segmented("fresh").dashSegmentUrls[1]))
        assertFalse(proxy.giveUpOnLossless(id, 0L))
    }

    @Test
    fun `a song nobody has says so`() = runBlocking {
        val nowhere = "7ouMYWpwJ422jRcDASZB7P"
        coEvery { dao.getSongBySpotifyId(nowhere) } returns null
        coEvery { dao.getMatchedVideoId(nowhere) } returns null
        assertFalse(proxy.prepareStreamForPlayback(nowhere)!!.hasSource)
        assertTrue(proxy.prepareStreamForPlayback(id)!!.hasSource)
    }

    @Test
    fun `a song without a library row is looked up by the names its own table knows`() = runBlocking {
        val picked = "7ouMYWpwJ422jRcDASZB7P"
        coEvery { dao.getSongBySpotifyId(picked) } returns null
        coEvery { dao.getMatchedVideoId(picked) } returns null
        answer = { single("cd", 44_100) }
        assertFalse(proxy.prepareStreamForPlayback(picked)!!.isLossless)
        assertTrue(lookups.isEmpty())

        proxy.clearRemoteLosslessCache()
        coEvery { ephemeral.trackFor(picked) } returns OutsideTrack("Kill Shot", "Magdalena Bay", null, 189_000L)
        assertTrue(proxy.prepareStreamForPlayback(picked)!!.isLossless)
        assertEquals(listOf("Kill Shot", "Magdalena Bay", 189_000L), lookups.last().let { listOf(it.title, it.artist, it.durationMs) })
    }
}
