package com.theveloper.pixelplay.data.lossless

import com.theveloper.pixelplay.data.spotiflac.SpotiFLACCandidate
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACProvider
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.IOException
import java.util.Base64
import java.util.Collections

/** What keeps a signed-in Tidal playing: refusals about one song, trouble, limits and protected streams. */
class TidalCatalogAdapterTest {

    private val requests: MutableList<Request> = Collections.synchronizedList(mutableListOf<Request>())
    private var clock = 10_000L

    private val login = object : OnDeviceLosslessCredentialsSource {
        override fun currentTidalCredentials() = TidalCredentials("access-1", "refresh-1", "client-1", "GB")
    }

    private val track = LosslessTrackMetadata(
        trackId = "song1",
        isrc = "GBDUW0000053",
        title = "One More Time",
        artist = "Daft Punk",
        durationMs = 320_000L,
    )

    private fun b64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun search(extra: String = "") =
        """{"items":[{"id":1,"title":"One More Time","artist":{"name":"Daft Punk"},"duration":320,"isrc":"GBDUW0000053"$extra}]}"""

    private fun flac(quality: String, rate: Int): String {
        val manifest = """{"mimeType":"audio/flac","codecs":"flac","encryptionType":"NONE","urls":["https://a.audio.tidal.com/$quality.flac"]}"""
        return """{"assetPresentation":"FULL","audioQuality":"$quality","sampleRate":$rate,
            "manifestMimeType":"application/vnd.tidal.bts","manifest":"${b64(manifest)}"}"""
    }

    private fun resolver(answer: (path: String, quality: String?) -> Pair<Int, String>): KtorOnDeviceLosslessResolver {
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val request = chain.request()
            requests += request
            val (code, body) = answer(request.url.encodedPath, request.url.queryParameter("audioquality"))
            if (code == 0) throw IOException("connection lost")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }).build()
        return KtorOnDeviceLosslessResolver(
            httpClient = KtorOnDeviceLosslessResolver.createKtorClient(http),
            initialAdapters = listOf(TidalCatalogAdapter(credentialsSource = login, now = { clock })),
            metadataEnricher = null,
            now = { clock },
        )
    }

    /** The source could not say. That is not the same as not having the song. */
    private fun assertFailed(outcome: LosslessResolutionOutcome) =
        assertTrue(outcome is LosslessResolutionOutcome.Failed, outcome.toString())

    private fun LosslessResolutionOutcome.url(): String? =
        (this as? LosslessResolutionOutcome.Resolved)?.audio?.streamUrl

    /** Tidal's edge answers "Request blocked" to whoever names certain apps in that header: no song ever came through. */
    @Test
    fun `the login is all that is sent along`() = runBlocking {
        val resolver = resolver { path, quality ->
            if (path.endsWith("/search/tracks")) 200 to search() else 200 to flac(quality!!, 44_100)
        }
        assertNotNull(resolver.resolve(track).url())
        assertTrue(requests.size >= 2 && requests.all { it.header("Authorization") == "Bearer access-1" && it.header("x-tidal-token") == null })
    }

    @Test
    fun `without a login that works, a song counts as not there until the next sign-in`() = runBlocking {
        val signedOut = object : OnDeviceLosslessCredentialsSource {
            // A key that ran out in 1970 and nothing to renew it with.
            override fun currentTidalCredentials() = TidalCredentials("e30.${b64("""{"exp":1}""")}.x", "", "client-1", "GB")
        }
        val resolver = KtorOnDeviceLosslessResolver(
            httpClient = KtorOnDeviceLosslessResolver.createKtorClient(OkHttpClient.Builder().addInterceptor(Interceptor { error("asked") }).build()),
            initialAdapters = listOf(TidalCatalogAdapter(credentialsSource = signedOut, now = { clock })),
            metadataEnricher = null,
            now = { clock },
        )
        assertEquals(LosslessResolutionOutcome.NotFound, resolver.resolve(track))
    }

    @Test
    fun `slow is not silent, so the next song is still asked for`() = runBlocking {
        var slow = true
        val resolver = resolver { path, quality ->
            if (path.endsWith("/search/tracks")) 200 to search() else {
                if (slow) Thread.sleep(TidalCatalogAdapter.LOOKUP_BUDGET_MS + 500L)
                200 to flac(quality!!, 44_100)
            }
        }
        assertFailed(resolver.resolve(track))
        slow = false
        assertNotNull(resolver.resolve(track.copy(trackId = "song2")).url())
    }

    @Test
    fun `a song Tidal will not play neither renews the login nor pauses the next song`() = runBlocking {
        var refusing = true
        val resolver = resolver { path, quality ->
            when {
                path.endsWith("/search/tracks") -> 200 to search()
                refusing -> 401 to """{"status":401,"subStatus":4005,"userMessage":"Asset is not ready for playback"}"""
                else -> 200 to flac(quality!!, 44_100)
            }
        }
        assertEquals(LosslessResolutionOutcome.NotFound, resolver.resolve(track))
        assertTrue(requests.none { it.url.encodedPath.endsWith("/token") })

        refusing = false
        assertNotNull(resolver.resolve(track.copy(trackId = "song2")).url())
    }

    @Test
    fun `trouble is not remembered as not found`() = runBlocking {
        var offline = true
        val resolver = resolver { path, quality ->
            when {
                offline -> 0 to ""
                path.endsWith("/search/tracks") -> 200 to search()
                else -> 200 to flac(quality!!, 44_100)
            }
        }
        assertFailed(resolver.resolve(track))
        val sent = requests.size
        // Paused: the next song goes straight to the other source.
        assertFailed(resolver.resolve(track.copy(trackId = "song2")))
        assertEquals(sent, requests.size)

        offline = false
        clock += 15_000L
        assertNotNull(resolver.resolve(track).url())
        assertNotNull(resolver.resolve(track.copy(trackId = "song2")).url())
    }

    @Test
    fun `a page instead of an answer pauses Tidal, and a new sign-in ends the pause`() = runBlocking {
        var blocked = true
        val resolver = resolver { path, quality ->
            when {
                blocked -> 403 to "<HTML>Request blocked.</HTML>"
                path.endsWith("/search/tracks") -> 200 to search()
                else -> 200 to flac(quality!!, 44_100)
            }
        }
        resolver.resolve(track)
        assertEquals(1, requests.size)
        blocked = false
        assertNull(resolver.resolve(track).url())
        assertEquals(1, requests.size)
        resolver.clearCaches()
        assertNotNull(resolver.resolve(track).url())
    }

    @Test
    fun `the quality setting picks the edition it allows`() = runBlocking {
        val resolver = resolver { path, quality ->
            when {
                path.endsWith("/search/tracks") -> 200 to search()
                quality == "HI_RES_LOSSLESS" -> 200 to flac("HI_RES_LOSSLESS", 96_000)
                else -> 200 to flac("LOSSLESS", 44_100)
            }
        }
        assertEquals("https://a.audio.tidal.com/HI_RES_LOSSLESS.flac", resolver.resolve(track).url())
        // Another limit is another lookup, not the remembered answer.
        assertEquals(
            "https://a.audio.tidal.com/LOSSLESS.flac",
            resolver.resolve(track.copy(maxSampleRateHz = 48_000)).url(),
        )
        resolver.invalidate(trackId = "song1")
        val sent = requests.size
        resolver.resolve(track.copy(maxSampleRateHz = 48_000))
        assertTrue(requests.size > sent)
    }

    @Test
    fun `Atmos is only asked for when the search shows it`() = runBlocking {
        val resolver = resolver { path, quality ->
            if (path.endsWith("/search/tracks")) 200 to search() else 200 to flac(quality!!, 44_100)
        }
        assertNotNull(resolver.resolve(track).url())
        assertTrue(requests.none { it.url.queryParameter("audioquality") == "DOLBY_ATMOS" })
    }

    @Test
    fun `protected streams are skipped`() {
        val candidate = SpotiFLACCandidate(
            provider = SpotiFLACProvider.TIDAL_HIFI,
            trackId = "1",
            title = "One More Time",
            artist = "Daft Punk",
            durationMs = 320_000L,
        )
        fun parse(mime: String, manifest: String) = TidalCatalogAdapter.parsePlaybackInfoResponse(
            jsonText = """{"assetPresentation":"FULL","audioQuality":"HI_RES_LOSSLESS","manifestMimeType":"$mime","manifest":"${b64(manifest)}"}""",
            track = track,
            tidalTrack = candidate,
            requestedQuality = "HI_RES_LOSSLESS",
            isSafeUrl = { true },
        )
        fun mpd(protection: String) = """<MPD><Period><AdaptationSet mimeType="audio/mp4" codecs="flac">$protection
            <Representation id="1"><BaseURL>https://a.audio.tidal.com/1.mp4</BaseURL></Representation></AdaptationSet></Period></MPD>"""

        assertNotNull(parse("application/dash+xml", mpd("")))
        assertNull(parse("application/dash+xml", mpd("""<ContentProtection schemeIdUri="urn:mpeg:dash:mp4protection:2011"/>""")))
        assertNull(
            parse(
                "application/vnd.tidal.bts",
                """{"mimeType":"audio/flac","codecs":"flac","encryptionType":"OLD_AES","urls":["https://a.audio.tidal.com/1.flac"]}""",
            )
        )
        assertNull(parse("application/vnd.tidal.bts", """{"mimeType":"audio/flac","codecs":"flac","urls":"nope"}"""))
    }

    @Test
    fun `a live take is told apart by its version field`() {
        val candidates = TidalCatalogAdapter.parseSearchCandidates(
            """{"items":[
                {"id":1,"title":"Alive","version":"Live","artist":{"name":"Daft Punk"},"duration":300},
                {"id":2,"title":"Alive (Remix)","version":"Remix","artist":{"name":"Daft Punk"},"duration":300},
                {"id":3,"title":"Alive","version":null,"artist":{"name":"Daft Punk"},"duration":300}
            ]}"""
        )
        assertEquals(listOf("Alive (Live)", "Alive (Remix)", "Alive"), candidates.map { it.title })
    }

    @Test
    fun `preparing many segmented songs keeps the current one playable`() = runBlocking {
        val segments = (1..60).associateWith { song -> List(150) { "https://a.audio.tidal.com/$song/$it.mp4" } }
        val adapter = object : LosslessCatalogAdapter {
            override val adapterId = "segments"
            override val allowedHostSuffixes = setOf("tidal.com")
            override suspend fun resolve(track: LosslessTrackMetadata, httpClient: io.ktor.client.HttpClient) =
                ResolvedLosslessAudio(
                    streamUrl = "${ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME}${track.trackId}",
                    mimeType = ResolvedLosslessAudio.MIME_DASH_MPD,
                    providerId = adapterId,
                    dashManifestXml = "<MPD/>",
                    dashSegmentUrls = segments.getValue(track.trackId.toInt()),
                )
        }
        val resolver = KtorOnDeviceLosslessResolver(
            httpClient = KtorOnDeviceLosslessResolver.createKtorClient(OkHttpClient()),
            initialAdapters = listOf(adapter),
            metadataEnricher = null,
            now = { clock++ },
        )
        for (song in 1..60) {
            resolver.resolve(LosslessTrackMetadata(trackId = "$song", title = "t", artist = "a", durationMs = 1L))
            if (song > 1) {
                assertTrue(segments.getValue(song - 1).all(resolver::isVerifiedStreamUrl), "song ${song - 1} lost its segments")
            }
        }
    }

    private fun dash(quality: String): String {
        val mpd = """<MPD><Period><AdaptationSet mimeType="audio/mp4" codecs="flac"><Representation id="1">
            <SegmentTemplate initialization="https://a.audio.tidal.com/i.mp4" media="https://a.audio.tidal.com/${'$'}Number${'$'}.mp4">
            <SegmentTimeline><S d="1" r="2"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>"""
        return """{"assetPresentation":"FULL","audioQuality":"$quality","sampleRate":44100,
            "manifestMimeType":"application/dash+xml","manifest":"${b64(mpd)}"}"""
    }

    @Test
    fun `a mix of hours is there to the end`() {
        val mpd = """<MPD><Period><AdaptationSet mimeType="audio/mp4" codecs="flac"><Representation id="1">
            <SegmentTemplate initialization="https://a.audio.tidal.com/i.mp4" media="https://a.audio.tidal.com/${'$'}Number${'$'}.mp4" startNumber="1">
            <SegmentTimeline><S d="176128" r="4265"/><S d="1024"/></SegmentTimeline></SegmentTemplate></Representation></AdaptationSet></Period></MPD>"""
        val segments = checkNotNull(TidalCatalogAdapter.parseDashMpdManifest(mpd)).segmentUrls
        assertEquals(1 + 4_267, segments.size)
        assertEquals("https://a.audio.tidal.com/4267.mp4", segments.last())
    }

    @Test
    fun `an offline copy gets the edition that is one file`() = runBlocking {
        val resolver = resolver { path, quality ->
            when {
                path.endsWith("/search/tracks") -> 200 to search()
                quality == "HI_RES_LOSSLESS" -> 200 to dash("HI_RES_LOSSLESS")
                else -> 200 to flac("LOSSLESS", 44_100)
            }
        }
        val streamed = (resolver.resolve(track) as LosslessResolutionOutcome.Resolved).audio
        assertTrue(streamed.isDashManifest)
        val copy = (resolver.resolve(track.copy(singleFileOnly = true)) as LosslessResolutionOutcome.Resolved).audio
        assertEquals("https://a.audio.tidal.com/LOSSLESS.flac", copy.streamUrl)
        // Two lookups, each remembered for itself.
        assertTrue((resolver.resolve(track) as LosslessResolutionOutcome.Resolved).audio.isDashManifest)
        assertTrue(streamed.sourceTag != copy.sourceTag)
    }

    @Test
    fun `an Atmos re-recording does not replace the original`() = runBlocking {
        val style = LosslessTrackMetadata(trackId = "style", title = "Style", artist = "Taylor Swift", durationMs = 231_000L)
        val items = """{"items":[
            {"id":1,"title":"Style (Taylor's Version)","artist":{"name":"Taylor Swift"},"duration":231,"audioModes":["DOLBY_ATMOS"]},
            {"id":2,"title":"Style","artist":{"name":"Taylor Swift"},"duration":231,"audioModes":["STEREO"]}]}"""
        val resolver = resolver { path, quality ->
            if (path.endsWith("/search/tracks")) 200 to items else 200 to flac(quality!!, 44_100)
        }
        assertNotNull(resolver.resolve(style).url())
        assertTrue(requests.none { it.url.encodedPath.contains("/tracks/1/") })
        assertTrue(requests.any { it.url.encodedPath.contains("/tracks/2/") })
    }

    @Test
    fun `a source that could not be asked is asked again`() = runBlocking {
        var code = 0
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            requests += chain.request()
            if (code == 0) throw IOException("connection lost")
            val body = if (chain.request().url.host == "tracks.monochrome.st") {
                """{"tracks":[{"trackId":"5","title":"One More Time","artistNames":["Daft Punk"],"duration":320000,"isrc":"GBDUW0000053","playable":true}]}"""
            } else "{}"
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(code).message("test")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }).build()
        fun over(adapter: LosslessCatalogAdapter) = KtorOnDeviceLosslessResolver(
            httpClient = KtorOnDeviceLosslessResolver.createKtorClient(http),
            initialAdapters = listOf(adapter),
            metadataEnricher = null,
            now = { clock },
        )
        val monochrome = over(MonochromeCatalogAdapter(now = { clock }))
        for (trouble in listOf(0, 503, 429)) {
            code = trouble
            assertFailed(monochrome.resolve(track))
            // Resting: also no "not found".
            assertFailed(monochrome.resolve(track))
            code = 200
            clock += 61_000L
            assertNotNull(monochrome.resolve(track).url(), "after $trouble")
            monochrome.clearCaches()
        }

        val own = over(HiFiOpenApiCatalogAdapter(baseUrls = listOf("https://hifi.example.com"), now = { clock }))
        code = 503
        own.resolve(track)
        val sent = requests.size
        own.resolve(track)
        assertEquals(sent, requests.size)
        code = 200
        clock += 61_000L
        own.resolve(track)
        assertTrue(requests.size > sent, "asked again once it may be back")
        // A clear "no" is remembered.
        val afterNo = requests.size
        own.resolve(track)
        assertEquals(afterNo, requests.size)
    }

    @Test
    fun `an adapter's file above the limit leaves room for the next source`() = runBlocking {
        fun source(id: String, rate: Int) = object : LosslessCatalogAdapter {
            override val adapterId = id
            override val allowedHostSuffixes = setOf("tidal.com")
            override suspend fun resolve(track: LosslessTrackMetadata, httpClient: io.ktor.client.HttpClient) =
                ResolvedLosslessAudio(streamUrl = "https://a.tidal.com/$id.flac", providerId = id, sampleRateHz = rate)
        }
        val resolver = KtorOnDeviceLosslessResolver(
            httpClient = KtorOnDeviceLosslessResolver.createKtorClient(OkHttpClient()),
            initialAdapters = listOf(source("big", 96_000), source("small", 44_100)),
            metadataEnricher = null,
            now = { clock },
        )
        assertEquals("https://a.tidal.com/small.flac", resolver.resolve(track.copy(maxSampleRateHz = 48_000)).url())
        assertEquals("https://a.tidal.com/big.flac", resolver.resolve(track).url())
    }

    @Test
    fun `a slow failure leaves the remaining sources for another time`() = runBlocking {
        var asked = 0
        fun source(id: String, action: () -> Unit) = object : LosslessCatalogAdapter {
            override val adapterId = id
            override val allowedHostSuffixes = setOf("tidal.com")
            override suspend fun resolve(track: LosslessTrackMetadata, httpClient: io.ktor.client.HttpClient): ResolvedLosslessAudio? {
                action()
                return null
            }
        }
        var tookMs = 3_500L
        val resolver = KtorOnDeviceLosslessResolver(
            httpClient = KtorOnDeviceLosslessResolver.createKtorClient(OkHttpClient()),
            initialAdapters = listOf(source("slow") { clock += tookMs; throw TidalInconclusiveException("slow") }, source("next") { asked++ }),
            metadataEnricher = null,
            now = { clock },
        )
        resolver.resolve(track)
        assertEquals(0, asked)
        tookMs = 10L
        resolver.resolve(track)
        assertEquals(1, asked)
    }

    @Test
    fun `the pause grows while Tidal never answers, and a new network ends it`() {
        var network = "school"
        val pause = TidalPause({ clock }, { network })
        val waits = List(9) {
            pause.afterTrouble()
            val from = clock
            while (pause.isActive()) clock += 1_000L
            (clock - from) / 1_000L
        }
        assertEquals(listOf(15L, 30L, 60L, 120L, 240L, 480L, 600L, 600L, 600L), waits)

        pause.afterTrouble()
        assertTrue(pause.isActive())
        network = "home"
        assertTrue(!pause.isActive())
        pause.afterTrouble()
        clock += 15_000L
        assertTrue(!pause.isActive(), "the new network starts from the shortest pause")

        // What Tidal itself asked for holds everywhere.
        pause.hold(60_000L)
        network = "cafe"
        assertTrue(pause.isActive())
    }

    @Test
    fun `an audio host out of reach rests Tidal for minutes, kept answers included, until it plays or the login changes`() = runBlocking {
        val resolver = resolver { path, quality -> 200 to if (path.endsWith("/search/tracks")) search() else flac(quality!!, 44_100) }
        val url = resolver.resolve(track).url()!!
        assertTrue(!resolver.isStreamHostResting(url))
        resolver.markStreamUnreachable(url)
        resolver.markStreamUnreachable(url) // the next song, about the same trouble
        assertTrue(resolver.isStreamHostResting(url))
        val sent = requests.size
        assertFailed(resolver.resolve(track))
        assertFailed(resolver.resolve(track.copy(trackId = "song2")))
        assertEquals(sent, requests.size)

        clock += 5 * 60_000L
        assertNotNull(resolver.resolve(track).url())
        // Once more in a row: twice as long. Not after it has played.
        resolver.markStreamUnreachable(url)
        clock += 9 * 60_000L
        assertTrue(resolver.isStreamHostResting(url))
        clock += 60_000L
        resolver.markStreamWorks(url)
        resolver.markStreamUnreachable(url)
        clock += 5 * 60_000L
        assertTrue(!resolver.isStreamHostResting(url))

        resolver.markStreamUnreachable(url)
        resolver.clearCaches()
        assertNotNull(resolver.resolve(track).url())
    }

    @Test
    fun `being overtaken by another source counts as trouble only when Tidal said nothing`() = runBlocking {
        var silent = true
        val adapter = TidalCatalogAdapter(credentialsSource = login, now = { clock })
        val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            requests += chain.request()
            if (silent) {
                clock += 2_000L
                Thread.sleep(5_000L)
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("test")
                .body("""{"items":[]}""".toResponseBody("application/json".toMediaType())).build()
        }).build()
        val client = KtorOnDeviceLosslessResolver.createKtorClient(http)
        assertNull(kotlinx.coroutines.withTimeoutOrNull(700L) { adapter.resolve(track, client) })
        val sent = requests.size
        assertTrue(runCatching { adapter.resolve(track, client) }.exceptionOrNull() is TidalInconclusiveException)
        assertEquals(sent, requests.size)
        silent = false
        clock += 15_000L
        assertNull(adapter.resolve(track, client))
        assertTrue(requests.size > sent)
    }
}
