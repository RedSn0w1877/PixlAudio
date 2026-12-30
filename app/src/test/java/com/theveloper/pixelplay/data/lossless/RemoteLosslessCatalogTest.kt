package com.theveloper.pixelplay.data.lossless

import android.content.Context
import androidx.work.WorkManager
import com.theveloper.pixelplay.data.cache.AudioCacheManager
import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import com.theveloper.pixelplay.data.cloudstudio.CloudConfig
import com.theveloper.pixelplay.data.cloudstudio.FlacEncoder
import com.theveloper.pixelplay.data.cloudstudio.RemoteLosslessCatalogConfig
import com.theveloper.pixelplay.data.database.SongCacheDao
import com.theveloper.pixelplay.data.database.SongCacheEntity
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.database.SpotifyIsrcRow
import com.theveloper.pixelplay.data.database.SpotifyMatchState
import com.theveloper.pixelplay.data.database.SpotifySongEntity
import com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.spotiflac.AudioFileFacts
import com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy
import com.theveloper.pixelplay.data.youtube.ChainedYouTubeStreamResolver
import com.theveloper.pixelplay.data.youtube.ResolvedStream
import com.theveloper.pixelplay.data.youtube.newpipe.NewPipeStreamResolver
import com.theveloper.pixelplay.data.youtube.piped.PipedStreamResolver
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.statement.bodyAsText
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.ServerSocket
import java.nio.file.Path
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class RemoteLosslessCatalogTest {
    @TempDir lateinit var directory: Path

    private fun fakeHttp(
        requests: MutableList<Request>,
        answer: (Request) -> Pair<Int, String>,
    ): OkHttpClient = OkHttpClient.Builder()
        .addInterceptor(Interceptor { chain ->
            val req = chain.request()
            requests.add(req)
            val (code, body) = answer(req)
            Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("test")
                .body(body.toResponseBody("application/json".toMediaType()))
                .build()
        })
        .build()

    private fun configSourceOf(
        config: RemoteLosslessCatalogConfig,
        mode: LosslessResolutionMode = LosslessResolutionMode.ON_DEVICE,
    ): RemoteLosslessCatalogConfigSource {
        val current = AtomicReference(config)
        val currentMode = AtomicReference(mode)
        return object : RemoteLosslessCatalogConfigSource {
            override fun currentConfig(): RemoteLosslessCatalogConfig = current.get()
            override suspend fun loadConfig(): RemoteLosslessCatalogConfig = current.get()
            override fun currentMode(): LosslessResolutionMode = currentMode.get()
        }
    }

    @Test
    fun `CloudConfig normalizes broker endpoints and rejects insecure or malformed URLs`() {
        assertEquals("https://lossless.example.com", CloudConfig.normalizedBrokerEndpoint("lossless.example.com/"))
        assertEquals("https://lossless.example.com/api", CloudConfig.normalizedBrokerEndpoint("https://lossless.example.com/api/"))
        assertEquals("https://lossless.example.com", CloudConfig.normalizedBrokerEndpoint("https://lossless.example.com:443/"))
        assertEquals("http://192.168.1.50:8080", CloudConfig.normalizedBrokerEndpoint("http://192.168.1.50:8080/"))
        assertEquals("http://100.64.12.3:9000", CloudConfig.normalizedBrokerEndpoint("http://100.64.12.3:9000"))

        assertNull(CloudConfig.normalizedBrokerEndpoint(""))
        assertNull(CloudConfig.normalizedBrokerEndpoint("http://public.example.com"))
        assertNull(CloudConfig.normalizedBrokerEndpoint("https://lossless.example.com?token=1"))
        assertNull(CloudConfig.normalizedBrokerEndpoint("https://user:pass@lossless.example.com"))
        assertNull(CloudConfig.normalizedBrokerEndpoint("ftp://lossless.example.com"))

        val config = RemoteLosslessCatalogConfig("https://lossless.example.com", "secret-invite-token")
        assertTrue(config.isConfigured)
        assertTrue(CloudConfig.brokerProblems(config).isEmpty())
        assertFalse(config.toString().contains("secret-invite-token"), "toString must never print the token")

        assertTrue(CloudConfig.brokerProblems(RemoteLosslessCatalogConfig("https://lossless.example.com", "")).isNotEmpty())
        assertTrue(CloudConfig.brokerProblems(RemoteLosslessCatalogConfig("", "tok")).isNotEmpty())
        assertTrue(CloudConfig.brokerProblems(RemoteLosslessCatalogConfig.EMPTY).isEmpty())
    }

    @Test
    fun `200 OK resolves streamUrl with Bearer header and separates same-origin vs presigned headers`() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        val config = RemoteLosslessCatalogConfig("https://broker.example.com/", "invite-xyz")
        val client = RemoteLosslessCatalogClient(
            configSource = configSourceOf(config),
            sharedOkHttpClient = fakeHttp(requests) { req ->
                assertEquals("GET", req.method)
                assertEquals("https://broker.example.com/v1/resolve/USUG11904206", req.url.toString())
                assertEquals("Bearer invite-xyz", req.header("Authorization"))
                200 to """{"streamUrl":"https://cdn.r2.example.com/tracks/USUG11904206.flac?X-Amz-Signature=abc","bitDepth":24,"sampleRate":192000}"""
            },
            now = { 10_000L },
        )

        val result = client.resolveByIsrc("US-UG1-19-04206")
        assertTrue(result is RemoteLosslessResolveResult.Ready)
        val stream = (result as RemoteLosslessResolveResult.Ready).stream
        assertEquals("USUG11904206", stream.isrc)
        assertEquals("https://cdn.r2.example.com/tracks/USUG11904206.flac?X-Amz-Signature=abc", stream.streamUrl)
        assertEquals(24, stream.bitDepth)
        assertEquals(192_000, stream.sampleRateHz)
        // Third-party presigned URL must NOT receive the Bearer invite token.
        assertNull(stream.headers["Authorization"])
        assertTrue(client.isVerifiedStreamUrl(stream.streamUrl))

        // Cached hit performs no second request.
        assertEquals(result, client.resolveByIsrc("USUG11904206"))
        assertEquals(1, requests.size)

        // Same-origin non-presigned URLs DO carry the Bearer token.
        val sameOriginHeaders = RemoteLosslessCatalogClient.streamHeadersFor(
            "https://broker.example.com/v1/stream/USUG11904206.flac",
            config,
        )
        assertEquals("Bearer invite-xyz", sameOriginHeaders["Authorization"])
    }

    @Test
    fun `202 Accepted returns Pending immediately without retrying so playback falls back`() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        var clock = 1_000L
        val client = RemoteLosslessCatalogClient(
            configSource = configSourceOf(RemoteLosslessCatalogConfig("https://broker.example.com", "invite-xyz")),
            sharedOkHttpClient = fakeHttp(requests) { _ ->
                202 to """{"status":"queued"}"""
            },
            now = { clock },
        )

        val first = client.resolveByIsrc("GBDUW0000053")
        assertEquals(RemoteLosslessResolveResult.Pending, first)
        assertEquals(1, requests.size)

        // Within pending cooldown: instant fallback without hitting network again.
        assertEquals(RemoteLosslessResolveResult.Pending, client.resolveByIsrc("GBDUW0000053"))
        assertEquals(1, requests.size)

        // Once the short pending window passes, a later play can ask the broker again.
        clock += 31_000L
        assertEquals(RemoteLosslessResolveResult.Pending, client.resolveByIsrc("GBDUW0000053"))
        assertEquals(2, requests.size)
    }

    @Test
    fun `errors and SSRF streamUrl targets fail fast for immediate fallback`() = runBlocking {
        val config = RemoteLosslessCatalogConfig("https://broker.example.com", "invite-xyz")

        // 500 server error -> Error immediately + short cooldown
        val serverErrRequests = Collections.synchronizedList(mutableListOf<Request>())
        val errClient = RemoteLosslessCatalogClient(
            configSource = configSourceOf(config),
            sharedOkHttpClient = fakeHttp(serverErrRequests) { 503 to "unavailable" },
            now = { 1_000L },
        )
        assertTrue(errClient.resolveByIsrc("GBDUW0000053") is RemoteLosslessResolveResult.Error)
        assertEquals(1, serverErrRequests.size)

        // Public broker returning loopback/LAN streamUrl must be rejected (SSRF protection)
        assertFalse(RemoteLosslessCatalogClient.isSafeStreamUrl("http://127.0.0.1:8080/a.flac", "https://broker.example.com"))
        assertFalse(RemoteLosslessCatalogClient.isSafeStreamUrl("http://192.168.1.5/a.flac", "https://broker.example.com"))
        assertTrue(RemoteLosslessCatalogClient.isSafeStreamUrl("https://cdn.example.net/a.flac", "https://broker.example.com"))
        // Self-hosted LAN broker may stream from its own host
        assertTrue(RemoteLosslessCatalogClient.isSafeStreamUrl("http://192.168.1.5:8080/v1/stream/a.flac", "http://192.168.1.5:8080"))
    }

    @Test
    fun `AudioCacheManager caches raw 24-bit 192 kHz FLAC without transcoding and upgrades temp non-FLAC`() = runBlocking {
        // Generate a real 24-bit/192kHz FLAC payload via FlacEncoder.
        val sourceFlac = directory.resolve("master.flac").toFile()
        FlacEncoder(sourceFlac, sampleRate = 192_000, channels = 2, bitsPerSample = 24).use { enc ->
            enc.write(intArrayOf(123_456, -654_321, 8_388_607, -8_388_608, 1, -1, 42, -42), 4)
            enc.finish()
        }
        val flacBytes = sourceFlac.readBytes()

        val capturedAuth = AtomicReference<String?>()
        val server = ServerSocket(0)
        Thread {
            while (!server.isClosed) {
                try {
                    server.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        while (true) {
                            val line = reader.readLine()
                            if (line.isNullOrEmpty()) break
                            if (line.startsWith("Authorization:", ignoreCase = true)) {
                                capturedAuth.set(line.substringAfter(':').trim())
                            }
                        }
                        val out = socket.getOutputStream()
                        // Serve as application/octet-stream to prove raw .flac caching doesn't depend on MIME header.
                        out.write(
                            ("HTTP/1.1 200 OK\r\nContent-Type: application/octet-stream\r\n" +
                                "Content-Length: ${flacBytes.size}\r\n\r\n").toByteArray()
                        )
                        out.write(flacBytes)
                        out.flush()
                    }
                } catch (_: Exception) {
                }
            }
        }.apply { isDaemon = true; start() }

        val context = mockk<Context>(relaxed = true)
        val filesDir = directory.resolve("files").toFile().apply { mkdirs() }
        val cacheDir = directory.resolve("cache").toFile().apply { mkdirs() }
        every { context.filesDir } returns filesDir
        every { context.cacheDir } returns cacheDir
        val rows = ConcurrentHashMap<String, SongCacheEntity>()
        val dao = mockk<SongCacheDao>(relaxed = true)
        coEvery { dao.getAllEntries() } returns emptyList()
        every { dao.getAllCacheStatesFlow() } returns emptyFlow()
        coEvery { dao.get(any()) } answers { rows[firstArg()] }
        coEvery { dao.upsert(any()) } answers {
            val entity = firstArg<SongCacheEntity>()
            rows[entity.songId] = entity
        }
        coEvery { dao.delete(any()) } answers {
            rows.remove(firstArg<String>())
        }
        val manager = AudioCacheManager(context, dao, mockk<WorkManager>(relaxed = true))
        val client = OkHttpClient.Builder().readTimeout(10, TimeUnit.SECONDS).build()

        try {
            // Seed an older temporary non-FLAC cache entry to prove upgrade replaces it cleanly.
            val oldTemp = File(cacheDir, "track123.webm").apply { writeBytes(ByteArray(128) { 9 }) }
            rows["track123"] = SongCacheEntity("track123", oldTemp.absolutePath, oldTemp.length(), false, true, 1L, 1L)

            val cached = manager.cacheRawFlac(
                cacheKey = "track123",
                streamUrl = "http://127.0.0.1:${server.localPort}/v1/stream/track123.flac",
                headers = mapOf("Authorization" to "Bearer invite-xyz"),
                httpClient = client,
            )
            assertNotNull(cached)
            assertEquals("track123.flac", cached!!.name)
            assertEquals("Bearer invite-xyz", capturedAuth.get())
            assertArrayEquals(flacBytes, cached.readBytes())
            assertFalse(oldTemp.exists(), "Old temporary lossy file should be cleaned up after FLAC upgrade")
            val facts = AudioFileFacts.parse(cached.readBytes())
            assertEquals(AudioFileFacts.Format.FLAC, facts.format)
            assertEquals(24, facts.bitDepth)
            assertEquals(192_000, facts.sampleRateHz)
        } finally {
            server.close()
            client.connectionPool.evictAll()
            client.dispatcher.executorService.shutdownNow()
        }
    }

    @Test
    fun `SpotifyStreamProxy streams 24-bit 192 kHz FLAC and triggers raw cache on 200 OK, falls back instantly on 202`() = runBlocking {
        val track200Id = "0DiWol3AO6WpXZgp0goxAV"
        val track202Id = "0VjIjW4GlUZAMYd2vXMi3b"
        val flacFile = directory.resolve("proxy_master.flac").toFile()
        FlacEncoder(flacFile, sampleRate = 192_000, channels = 2, bitsPerSample = 24).use { enc ->
            enc.write(intArrayOf(1_000_000, -1_000_000, 2_000_000, -2_000_000, 3_000_000, -3_000_000, 4_000_000, -4_000_000), 4)
            enc.finish()
        }
        val flacBytes = flacFile.readBytes()

        // Local broker + stream server (local/private host so http:// is allowed by CloudConfig).
        val brokerServer = ServerSocket(0)
        Thread {
            while (!brokerServer.isClosed) {
                try {
                    brokerServer.accept().use { socket ->
                        val reader = socket.getInputStream().bufferedReader()
                        val requestLine = reader.readLine() ?: return@use
                        var rangeHeader: String? = null
                        while (true) {
                            val line = reader.readLine()
                            if (line.isNullOrEmpty()) break
                            if (line.startsWith("Range:", ignoreCase = true)) {
                                rangeHeader = line.substringAfter(':').trim()
                            }
                        }
                        val path = requestLine.split(' ').getOrNull(1).orEmpty()
                        val out = socket.getOutputStream()
                        when (path) {
                            "/v1/resolve/GBDUW0000053" -> {
                                val body = """{"streamUrl":"http://127.0.0.1:${brokerServer.localPort}/v1/stream/GBDUW0000053.flac","bitDepth":24,"sampleRate":192000}"""
                                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                            }
                            "/v1/resolve/USUG11904206" -> {
                                val body = """{"status":"queued"}"""
                                out.write("HTTP/1.1 202 Accepted\r\nContent-Type: application/json\r\nContent-Length: ${body.length}\r\n\r\n$body".toByteArray())
                            }
                            "/v1/stream/GBDUW0000053.flac" -> {
                                val from = rangeHeader?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
                                val to = rangeHeader?.substringAfter('-', "")?.toIntOrNull()?.coerceAtMost(flacBytes.size - 1) ?: (flacBytes.size - 1)
                                val slice = flacBytes.copyOfRange(from, to + 1)
                                out.write(
                                    ("HTTP/1.1 206 Partial Content\r\nContent-Type: application/octet-stream\r\n" +
                                        "Content-Range: bytes $from-$to/${flacBytes.size}\r\n" +
                                        "Content-Length: ${slice.size}\r\n\r\n").toByteArray()
                                )
                                out.write(slice)
                            }
                            else -> out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray())
                        }
                        out.flush()
                    }
                } catch (_: Exception) {
                }
            }
        }.apply { isDaemon = true; start() }

        val brokerConfig = RemoteLosslessCatalogConfig(
            brokerEndpointUrl = "http://127.0.0.1:${brokerServer.localPort}",
            bearerInviteToken = "invite-tok",
        )
        val http = OkHttpClient.Builder().readTimeout(10, TimeUnit.SECONDS).build()
        val spotifyDao = mockk<SpotifyDao>(relaxed = true) {
            coEvery { getSongBySpotifyId(track200Id) } returns SpotifySongEntity(
                id = "p_$track200Id", spotifyId = track200Id, playlistId = "p",
                title = "One More Time", artist = "Daft Punk", album = "Discovery",
                albumId = null, durationMs = 320_000L, albumArtUrl = null,
                isrc = "GBDUW0000053", dateAdded = 1L, matchedVideoId = "dQw4w9WgXcQ",
                matchState = SpotifyMatchState.MATCHED,
            )
            coEvery { getSongBySpotifyId(track202Id) } returns SpotifySongEntity(
                id = "p_$track202Id", spotifyId = track202Id, playlistId = "p",
                title = "Blinding Lights", artist = "The Weeknd", album = "After Hours",
                albumId = null, durationMs = 200_000L, albumArtUrl = null,
                isrc = "USUG11904206", dateAdded = 1L, matchedVideoId = "dQw4w9WgXcQ",
                matchState = SpotifyMatchState.MATCHED,
            )
            coEvery { getIsrcs(listOf(track200Id)) } returns listOf(SpotifyIsrcRow(track200Id, "GBDUW0000053"))
            coEvery { getIsrcs(listOf(track202Id)) } returns listOf(SpotifyIsrcRow(track202Id, "USUG11904206"))
            coEvery { getMatchedVideoId(track202Id) } returns "dQw4w9WgXcQ"
        }
        val streamResolver = mockk<ChainedYouTubeStreamResolver>(relaxed = true) {
            coEvery { resolveStream("dQw4w9WgXcQ", validate = false, excludedStrategies = any()) } returns
                ResolvedStream(
                    url = "https://rr1---sn.googlevideo.com/videoplayback?itag=251",
                    userAgent = "Mozilla/5.0",
                    strategyName = "TestYT",
                )
        }
        val prefs = mockk<UserPreferencesRepository>(relaxed = true) {
            every { audioQualityFlow } returns flowOf(AudioQuality.PRO) // Even on PRO (48kHz cap), private 192kHz broker FLAC must play!
        }
        val streamCache = mockk<LosslessStreamCache>(relaxed = true)
        val remoteConfigSource = configSourceOf(brokerConfig, mode = LosslessResolutionMode.REMOTE_BROKER)
        val remoteClient = RemoteLosslessCatalogClient(remoteConfigSource, http, System::currentTimeMillis)
        val resolver = ConfigurableLosslessStreamResolver(
            configSource = remoteConfigSource,
            onDeviceResolver = mockk(relaxed = true),
            remoteBrokerResolver = RemoteBrokerLosslessResolver(remoteClient),
        )
        val proxy = SpotifyStreamProxy(
            okHttpClient = http,
            spotifyDao = spotifyDao,
            trackMatcher = mockk(relaxed = true),
            streamResolver = streamResolver,
            newPipeStreamResolver = mockk<NewPipeStreamResolver>(relaxed = true),
            pipedStreamResolver = mockk<PipedStreamResolver>(relaxed = true) { every { trustedHosts } returns emptySet() },
            userPreferencesRepository = prefs,
            ephemeralTracks = mockk(relaxed = true) { coEvery { videoIdFor(any()) } returns null },
            songIsrcResolver = SongIsrcResolver(spotifyDao),
            losslessStreamResolver = resolver,
            losslessStreamCache = streamCache,
        )

        try {
            assertTrue(proxy.ensureReady(10_000L))

            // 1. 200 OK: prepareStreamForPlayback identifies lossless + LRU cache key and streams raw 24-bit/192kHz FLAC.
            val prepared = proxy.prepareStreamForPlayback(track200Id)
            assertNotNull(prepared)
            assertTrue(prepared!!.isLossless)
            assertEquals(LosslessStreamCache.losslessKeyFor(track200Id), prepared.cacheKey)

            val req200 = Request.Builder().url(prepared.proxyUrl).build()
            http.newCall(req200).execute().use { resp ->
                assertEquals(200, resp.code)
                assertEquals("audio/flac", resp.header("Content-Type")?.substringBefore(';'))
                assertArrayEquals(flacBytes, resp.body.bytes())
            }
            val facts = proxy.activeStreamFactsFor(track200Id)
            assertNotNull(facts)
            assertEquals(24, facts!!.bitDepth)
            assertEquals(192_000, facts.sampleRateHz)

            // 2. 202 Accepted: prepareForRelay resolves instantly to the normal YouTube fallback instead of stalling.
            val startedMs = System.currentTimeMillis()
            val fallbackType = proxy.prepareForRelay(track202Id)
            val elapsedMs = System.currentTimeMillis() - startedMs
            assertNotNull(fallbackType)
            assertTrue(elapsedMs < 3_000L, "202 Accepted must fall back immediately (took ${elapsedMs}ms)")
        } finally {
            proxy.stop()
            brokerServer.close()
            http.connectionPool.evictAll()
            http.dispatcher.executorService.shutdownNow()
        }
    }

    @Test
    fun `KtorOnDeviceLosslessResolver resolves directly via Ktor and supports pluggable adapters without external broker`() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        val fakeOkHttp = fakeHttp(requests) { req ->
            when {
                req.url.encodedPath == "/search/tracks" && req.url.queryParameter("q") == "isrc:GBDUW0000053" ->
                    200 to """{"tracks":[{"id":"998877","trackId":"998877","title":"One More Time","artistNames":["Daft Punk"],"duration":320000,"isrc":"GBDUW0000053","playable":true}]}"""
                req.url.encodedPath == "/custom/lookup" ->
                    200 to """{"url":"https://flac.custom-catalog.test/audio/custom-hi-res.flac"}"""
                else -> 404 to "{}"
            }
        }
        val ktorClient = KtorOnDeviceLosslessResolver.createKtorClient(fakeOkHttp)
        val onDeviceResolver = KtorOnDeviceLosslessResolver(
            httpClient = ktorClient,
            initialAdapters = listOf(MonochromeCatalogAdapter()),
            metadataEnricher = null,
            now = { 10_000L },
        )

        // Default mode is ON_DEVICE: remote broker must NEVER be called even when credentials exist.
        val brokerCalls = AtomicInteger(0)
        val remoteBroker = object : LosslessStreamResolver {
            override val id: String = "remote_broker"
            override suspend fun resolve(track: LosslessTrackMetadata): LosslessResolutionOutcome {
                brokerCalls.incrementAndGet()
                return LosslessResolutionOutcome.Failed("must_not_be_called_in_on_device_mode")
            }
        }
        val router = ConfigurableLosslessStreamResolver(
            configSource = configSourceOf(
                config = RemoteLosslessCatalogConfig("https://broker.example.com", "secret-token"),
                mode = LosslessResolutionMode.ON_DEVICE,
            ),
            onDeviceResolver = onDeviceResolver,
            remoteBrokerResolver = remoteBroker,
        )

        val track = LosslessTrackMetadata(
            trackId = "0DiWol3AO6WpXZgp0goxAV",
            isrc = "GBDUW0000053",
            title = "One More Time",
            artist = "Daft Punk",
            durationMs = 320_000L,
        )
        val outcome = router.resolve(track)
        assertTrue(outcome is LosslessResolutionOutcome.Resolved)
        val audio = (outcome as LosslessResolutionOutcome.Resolved).audio
        assertEquals("https://tracks.monochrome.st/track/998877", audio.streamUrl)
        assertEquals("monochrome", audio.providerId)
        assertEquals(LosslessStreamCache.losslessKeyFor("0DiWol3AO6WpXZgp0goxAV"), audio.cacheKey)
        assertEquals(0, brokerCalls.get(), "External broker must never be called in default On-Device mode")
        assertTrue(router.isVerifiedStreamUrl(audio.streamUrl))

        // Plug in a custom adapter via registerAdapter(prioritize = true) and verify it resolves via Ktor.
        val customAdapter = object : LosslessCatalogAdapter {
            override val adapterId: String = "custom_catalog"
            override val allowedHostSuffixes: Set<String> = setOf("custom-catalog.test")

            override suspend fun resolve(
                track: LosslessTrackMetadata,
                httpClient: HttpClient,
            ): ResolvedLosslessAudio? {
                val body = httpClient.get("https://api.custom-catalog.test/custom/lookup").bodyAsText()
                val url = Regex("\"url\":\"([^\"]+)\"").find(body)?.groupValues?.get(1) ?: return null
                return ResolvedLosslessAudio(
                    streamUrl = url,
                    providerId = adapterId,
                    isrc = track.isrc,
                    bitDepth = 24,
                    sampleRateHz = 192_000,
                )
            }
        }
        onDeviceResolver.registerAdapter(customAdapter, prioritize = true)
        onDeviceResolver.clearCaches()

        val customOutcome = router.resolve(track)
        assertTrue(customOutcome is LosslessResolutionOutcome.Resolved)
        val customAudio = (customOutcome as LosslessResolutionOutcome.Resolved).audio
        assertEquals("https://flac.custom-catalog.test/audio/custom-hi-res.flac", customAudio.streamUrl)
        assertEquals("custom_catalog", customAudio.providerId)
        assertEquals(24, customAudio.bitDepth)
        assertEquals(192_000, customAudio.sampleRateHz)
        assertEquals(0, brokerCalls.get())

        ktorClient.close()
    }

    @Test
    fun `TidalCatalogAdapter resolves HI_RES_LOSSLESS DASH MPD, falls back to LOSSLESS BTS, and refreshes expired token on 401`() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        val storedCreds = AtomicReference(
            TidalCredentials(
                accessToken = "expired-access-token",
                refreshToken = "refresh-tok-1",
                clientId = "tidal-client-123",
                countryCode = "US",
            )
        )
        val credsSource = object : OnDeviceLosslessCredentialsSource {
            override fun currentTidalCredentials(): TidalCredentials = storedCreds.get()
            override suspend fun loadTidalCredentials(): TidalCredentials = storedCreds.get()
            override suspend fun replaceTidalTokens(
                usedRefreshToken: String,
                newAccessToken: String,
                newRefreshToken: String?,
            ): TidalTokenSave {
                val prev = storedCreds.get()
                storedCreds.set(
                    prev.copy(
                        accessToken = newAccessToken,
                        refreshToken = newRefreshToken ?: prev.refreshToken,
                    )
                )
                return TidalTokenSave.SAVED
            }
        }

        val dashMpdXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period>
                <AdaptationSet mimeType="audio/mp4" codecs="flac">
                  <Representation id="hires" audioSamplingRate="192000">
                    <SegmentTemplate initialization="https://sp-pr-fa.audio.tidal.com/track/1001/init.mp4" media="https://sp-pr-fa.audio.tidal.com/track/1001/${'$'}Number${'$'}.m4s" startNumber="1">
                      <SegmentTimeline>
                        <S d="176400" r="2"/>
                      </SegmentTimeline>
                    </SegmentTemplate>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val dashMpdB64 = java.util.Base64.getEncoder().encodeToString(dashMpdXml.toByteArray(Charsets.UTF_8))

        val btsJson = """{"mimeType":"audio/flac","codecs":"flac","encryptionType":"NONE","urls":["https://ab-pr-ak.audio.tidal.com/track/2002/lossless.flac?token=abc"]}"""
        val btsB64 = java.util.Base64.getEncoder().encodeToString(btsJson.toByteArray(Charsets.UTF_8))

        val fakeOkHttp = fakeHttp(requests) { req ->
            val path = req.url.encodedPath
            when {
                // OAuth token refresh endpoint
                path == "/v1/oauth2/token" -> {
                    val buf = okio.Buffer()
                    req.body?.writeTo(buf)
                    val form = buf.readUtf8()
                    assertTrue(form.contains("grant_type=refresh_token"))
                    assertTrue(form.contains("refresh_token=refresh-tok-1"))
                    assertTrue(form.contains("client_id=tidal-client-123"))
                    200 to """{"access_token":"fresh-access-token","refresh_token":"refresh-tok-2","token_type":"Bearer"}"""
                }
                // Reject expired token with 401 so automatic refresh kicks in
                req.header("Authorization") != "Bearer fresh-access-token" ->
                    401 to """{"status":401,"userMessage":"Expired token"}"""
                // Track 1: ISRC search -> HI_RES_LOSSLESS DASH MPD (24-bit / 192 kHz)
                path == "/v1/search/tracks" && req.url.queryParameter("query") == "GBDUW0000053" ->
                    200 to """{"items":[{"id":1001,"title":"One More Time","artist":{"name":"Daft Punk"},"duration":320,"isrc":"GBDUW0000053","allowStreaming":true,"streamReady":true}]}"""
                path == "/v1/tracks/1001/playbackinfopostpaywall" && req.url.queryParameter("audioquality") == "HI_RES_LOSSLESS" ->
                    200 to """{"trackId":1001,"assetPresentation":"FULL","audioQuality":"HI_RES_LOSSLESS","bitDepth":24,"sampleRate":192000,"manifestMimeType":"application/dash+xml","manifest":"$dashMpdB64"}"""
                // Track 2: ISRC misses -> fallback Artist + Title search -> HI_RES returns 404 -> falls back to LOSSLESS BTS direct FLAC
                path == "/v1/search/tracks" && req.url.queryParameter("query") == "The Weeknd Blinding Lights" ->
                    200 to """{"items":[{"id":2002,"title":"Blinding Lights","artist":{"name":"The Weeknd"},"duration":200,"isrc":"USUG11904206","allowStreaming":true,"streamReady":true}]}"""
                path == "/v1/tracks/2002/playbackinfopostpaywall" && req.url.queryParameter("audioquality") == "HI_RES_LOSSLESS" ->
                    404 to """{"status":404}"""
                path == "/v1/tracks/2002/playbackinfopostpaywall" && req.url.queryParameter("audioquality") == "LOSSLESS" ->
                    200 to """{"trackId":2002,"assetPresentation":"FULL","audioQuality":"LOSSLESS","bitDepth":16,"sampleRate":44100,"manifestMimeType":"application/vnd.tidal.bts","manifest":"$btsB64"}"""
                else -> 404 to "{}"
            }
        }

        val ktorClient = KtorOnDeviceLosslessResolver.createKtorClient(fakeOkHttp)
        val tidalAdapter = TidalCatalogAdapter(
            credentialsSource = credsSource,
            apiBaseUrl = "https://api.tidal.com/v1",
            authTokenUrl = "https://auth.tidal.com/v1/oauth2/token",
            now = { 10_000L },
        )
        val resolver = KtorOnDeviceLosslessResolver(
            httpClient = ktorClient,
            initialAdapters = listOf(tidalAdapter),
            metadataEnricher = null,
            now = { 10_000L },
        )

        try {
            // 1. Triggers 401 -> refreshes token against auth.tidal.com -> persists fresh token -> resolves 24-bit/192kHz DASH MPD.
            val outcome1 = resolver.resolve(
                LosslessTrackMetadata(
                    trackId = "trackDash1",
                    isrc = "GBDUW0000053",
                    title = "One More Time",
                    artist = "Daft Punk",
                    durationMs = 320_000L,
                )
            )
            assertTrue(outcome1 is LosslessResolutionOutcome.Resolved)
            val audio1 = (outcome1 as LosslessResolutionOutcome.Resolved).audio
            assertEquals("tidal", audio1.providerId)
            assertTrue(audio1.isDashManifest)
            assertEquals(ResolvedLosslessAudio.MIME_DASH_MPD, audio1.mimeType)
            assertEquals(24, audio1.bitDepth)
            assertEquals(192_000, audio1.sampleRateHz)
            // Only its segments are kept, never the manifest: it gets no key that could name either.
            assertNull(audio1.cacheKey)
            assertEquals("1001", audio1.providerTrackId)
            assertEquals(
                listOf(
                    "https://sp-pr-fa.audio.tidal.com/track/1001/init.mp4",
                    "https://sp-pr-fa.audio.tidal.com/track/1001/1.m4s",
                    "https://sp-pr-fa.audio.tidal.com/track/1001/2.m4s",
                    "https://sp-pr-fa.audio.tidal.com/track/1001/3.m4s",
                ),
                audio1.dashSegmentUrls,
            )
            assertEquals("fresh-access-token", storedCreds.get().accessToken)
            assertEquals("refresh-tok-2", storedCreds.get().refreshToken)

            // 2. Fallback to Artist+Title search + HI_RES 404 -> LOSSLESS direct FLAC URL (uses already-refreshed token).
            val outcome2 = resolver.resolve(
                LosslessTrackMetadata(
                    trackId = "trackBts2",
                    isrc = null,
                    title = "Blinding Lights",
                    artist = "The Weeknd",
                    durationMs = 200_000L,
                )
            )
            assertTrue(outcome2 is LosslessResolutionOutcome.Resolved)
            val audio2 = (outcome2 as LosslessResolutionOutcome.Resolved).audio
            assertFalse(audio2.isDashManifest)
            assertEquals("https://ab-pr-ak.audio.tidal.com/track/2002/lossless.flac?token=abc", audio2.streamUrl)
            assertEquals(16, audio2.bitDepth)
            assertEquals(44_100, audio2.sampleRateHz)
            assertEquals(LosslessStreamCache.losslessKeyFor("trackBts2"), audio2.cacheKey)

            // 3. Credentials validation & secret hygiene
            assertFalse(storedCreds.get().toString().contains("fresh-access-token"))
            assertTrue(TidalCredentials.validationProblems(TidalCredentials(refreshToken = "rt", clientId = "")).isNotEmpty())
            assertTrue(TidalCredentials.validationProblems(TidalCredentials(countryCode = "USA")).isNotEmpty())
            assertTrue(TidalCredentials.validationProblems(storedCreds.get()).isEmpty())
        } finally {
            ktorClient.close()
        }
    }

    @Test
    fun `HiFiOpenApiCatalogAdapter resolves dynamically from Custom HiFi Endpoint URL`() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        val fakeOkHttp = fakeHttp(requests) { req ->
            when {
                req.url.encodedPath == "/search/" && req.url.queryParameter("i") == "USUG11904206" ->
                    200 to """{"data":{"items":[{"id":777,"title":"Blinding Lights","artist":{"name":"The Weeknd"},"duration":200,"isrc":"USUG11904206","allowStreaming":true,"streamReady":true}]}}"""
                req.url.encodedPath == "/track/" && req.url.queryParameter("id") == "777" && req.url.queryParameter("quality") == "HI_RES_LOSSLESS" ->
                    200 to """{"data":{"trackId":777,"audioQuality":"HI_RES_LOSSLESS","bitDepth":24,"sampleRate":96000,"OriginalTrackUrl":"https://cdn.hifi.example.com/audio/777.flac"}}"""
                else -> 404 to "{}"
            }
        }
        val customEndpoint = AtomicReference<String?>(null)
        val ktorClient = KtorOnDeviceLosslessResolver.createKtorClient(fakeOkHttp)
        val adapter = HiFiOpenApiCatalogAdapter(
            baseUrls = emptyList(),
            customEndpointProvider = { customEndpoint.get() },
            now = { 10_000L },
        )
        val resolver = KtorOnDeviceLosslessResolver(
            httpClient = ktorClient,
            initialAdapters = listOf(adapter),
            metadataEnricher = null,
            now = { 10_000L },
        )

        try {
            val track = LosslessTrackMetadata(
                trackId = "customHiFiTrack",
                isrc = "USUG11904206",
                title = "Blinding Lights",
                artist = "The Weeknd",
                durationMs = 200_000L,
            )
            // Unset custom endpoint -> NotFound with zero HTTP calls.
            assertEquals(LosslessResolutionOutcome.NotFound, resolver.resolve(track))
            assertEquals(0, requests.size)

            // Setting Custom HiFi Endpoint dynamically resolves 24-bit/96 kHz FLAC immediately.
            customEndpoint.set("https://hifi.example.com")
            resolver.clearCaches()
            val resolved = resolver.resolve(track)
            assertTrue(resolved is LosslessResolutionOutcome.Resolved)
            val audio = (resolved as LosslessResolutionOutcome.Resolved).audio
            assertEquals("https://cdn.hifi.example.com/audio/777.flac", audio.streamUrl)
            assertEquals(24, audio.bitDepth)
            assertEquals(96_000, audio.sampleRateHz)
        } finally {
            ktorClient.close()
        }
    }

    @Test
    fun `TidalCatalogAdapter prioritizes DOLBY_ATMOS over HI_RES_LOSSLESS and proactively refreshes expiring JWT before API calls`() = runBlocking {
        // Construct a synthetic JWT whose `exp` is only 30 seconds in the future (inside 120s refresh margin).
        fun jwtWithExp(expSec: Long): String {
            val enc = java.util.Base64.getUrlEncoder().withoutPadding()
            val header = enc.encodeToString("""{"alg":"ES256"}""".toByteArray(Charsets.UTF_8))
            val payload = enc.encodeToString("""{"type":"o2_access","exp":$expSec,"cc":"US"}""".toByteArray(Charsets.UTF_8))
            return "$header.$payload.sig"
        }

        val nowMs = 1_700_000_000_000L
        val soonExpiringJwt = jwtWithExp(expSec = (nowMs / 1_000L) + 30L)
        val freshJwt = jwtWithExp(expSec = (nowMs / 1_000L) + 3_600L)

        assertEquals(nowMs + 30_000L, TidalCatalogAdapter.extractJwtExpiryEpochMs(soonExpiringJwt))

        val requests = Collections.synchronizedList(mutableListOf<Request>())
        val storedCreds = AtomicReference(
            TidalCredentials(
                accessToken = soonExpiringJwt,
                refreshToken = "refresh-initial-token",
                clientId = "6BDSRdpK9hqEBTgU",
                countryCode = "US",
            )
        )
        val persistedRotations = Collections.synchronizedList(mutableListOf<Pair<String, String?>>())
        val credsSource = object : OnDeviceLosslessCredentialsSource {
            override fun currentTidalCredentials(): TidalCredentials = storedCreds.get()
            override suspend fun loadTidalCredentials(): TidalCredentials = storedCreds.get()
            override suspend fun replaceTidalTokens(
                usedRefreshToken: String,
                newAccessToken: String,
                newRefreshToken: String?,
            ): TidalTokenSave {
                persistedRotations.add(newAccessToken to newRefreshToken)
                val prev = storedCreds.get()
                storedCreds.set(
                    prev.copy(
                        accessToken = newAccessToken,
                        refreshToken = newRefreshToken ?: prev.refreshToken,
                    )
                )
                return TidalTokenSave.SAVED
            }
        }

        val atmosMpdXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" type="static">
              <Period>
                <AdaptationSet mimeType="audio/mp4" codecs="ec-3">
                  <Representation id="atmos" audioSamplingRate="48000">
                    <SegmentTemplate initialization="https://sp-pr-fa.audio.tidal.com/atmos/3001/init.mp4" media="https://sp-pr-fa.audio.tidal.com/atmos/3001/${'$'}Number${'$'}.m4s" startNumber="1">
                      <SegmentTimeline><S d="153600" r="1"/></SegmentTimeline>
                    </SegmentTemplate>
                  </Representation>
                </AdaptationSet>
              </Period>
            </MPD>
        """.trimIndent()
        val atmosMpdB64 = java.util.Base64.getEncoder().encodeToString(atmosMpdXml.toByteArray(Charsets.UTF_8))

        val atmosAc4BtsJson = """{"mimeType":"audio/mp4","codecs":"ac-4.02.01.00","encryptionType":"NONE","urls":["https://ab-pr-ak.audio.tidal.com/atmos/4001/track.mp4?token=xyz"]}"""
        val atmosAc4B64 = java.util.Base64.getEncoder().encodeToString(atmosAc4BtsJson.toByteArray(Charsets.UTF_8))

        val fakeOkHttp = fakeHttp(requests) { req ->
            val path = req.url.encodedPath
            when {
                path == "/v1/oauth2/token" -> {
                    val buf = okio.Buffer()
                    req.body?.writeTo(buf)
                    val form = buf.readUtf8()
                    assertTrue(form.contains("grant_type=refresh_token"))
                    assertTrue(form.contains("client_id=6BDSRdpK9hqEBTgU"))
                    assertTrue(form.contains("refresh_token=refresh-initial-token"))
                    200 to """{"access_token":"$freshJwt","refresh_token":"refresh-rotated-v2","token_type":"Bearer"}"""
                }
                // Ensure the soon-expiring JWT was NEVER sent to api.tidal.com (proactive refresh happened first!).
                req.header("Authorization") != "Bearer $freshJwt" ->
                    401 to """{"status":401,"userMessage":"Should have refreshed proactively"}"""
                // Dual-edition search: #3001 is DOLBY_ATMOS, #3002 is STEREO HI_RES_LOSSLESS
                path == "/v1/search/tracks" && req.url.queryParameter("query") == "USUG11904206" ->
                    200 to """{"items":[
                        {"id":3002,"title":"Blinding Lights","artist":{"name":"The Weeknd"},"duration":200,"isrc":"USUG11904206","allowStreaming":true,"streamReady":true,"audioQuality":"HI_RES_LOSSLESS","audioModes":["STEREO"]},
                        {"id":3001,"title":"Blinding Lights","artist":{"name":"The Weeknd"},"duration":200,"isrc":"USUG11904206","allowStreaming":true,"streamReady":true,"audioQuality":"HI_RES_LOSSLESS","audioModes":["DOLBY_ATMOS"],"mediaMetadata":{"tags":["DOLBY_ATMOS"]}}
                    ]}"""
                path == "/v1/tracks/3001/playbackinfopostpaywall" && req.url.queryParameter("audioquality") == "DOLBY_ATMOS" -> {
                    assertEquals("true", req.url.queryParameter("immersiveaudio"))
                    200 to """{"trackId":3001,"assetPresentation":"FULL","audioMode":"DOLBY_ATMOS","audioQuality":"DOLBY_ATMOS","sampleRate":48000,"manifestMimeType":"application/dash+xml","manifest":"$atmosMpdB64"}"""
                }
                // AC-4 direct BTS Atmos track
                path == "/v1/search/tracks" && req.url.queryParameter("query") == "GBDUW0000053" ->
                    200 to """{"items":[{"id":4001,"title":"One More Time","artist":{"name":"Daft Punk"},"duration":320,"isrc":"GBDUW0000053","allowStreaming":true,"streamReady":true,"audioModes":["DOLBY_ATMOS","STEREO"]}]}"""
                path == "/v1/tracks/4001/playbackinfopostpaywall" && req.url.queryParameter("audioquality") == "DOLBY_ATMOS" ->
                    200 to """{"trackId":4001,"assetPresentation":"FULL","audioMode":"DOLBY_ATMOS","audioQuality":"DOLBY_ATMOS","sampleRate":48000,"manifestMimeType":"application/vnd.tidal.bts","manifest":"$atmosAc4B64"}"""
                else -> 404 to "{}"
            }
        }

        val ktorClient = KtorOnDeviceLosslessResolver.createKtorClient(fakeOkHttp)
        val adapter = TidalCatalogAdapter(
            credentialsSource = credsSource,
            apiBaseUrl = "https://api.tidal.com/v1",
            authTokenUrl = "https://auth.tidal.com/v1/oauth2/token",
            now = { nowMs },
        )
        val resolver = KtorOnDeviceLosslessResolver(
            httpClient = ktorClient,
            initialAdapters = listOf(adapter),
            metadataEnricher = null,
            now = { nowMs },
        )

        try {
            // 1. First call proactively refreshes BEFORE hitting /v1/search/tracks and persists rotated refresh_token!
            val outcomeAtmosDash = resolver.resolve(
                LosslessTrackMetadata(
                    trackId = "atmosDashTrack",
                    isrc = "USUG11904206",
                    title = "Blinding Lights",
                    artist = "The Weeknd",
                    durationMs = 200_000L,
                )
            )
            assertEquals("/v1/oauth2/token", requests.first().url.encodedPath, "Proactive refresh must happen BEFORE API call")
            assertEquals(listOf(freshJwt to "refresh-rotated-v2"), persistedRotations)
            assertEquals("refresh-rotated-v2", storedCreds.get().refreshToken)

            assertTrue(outcomeAtmosDash is LosslessResolutionOutcome.Resolved)
            val audioDash = (outcomeAtmosDash as LosslessResolutionOutcome.Resolved).audio
            assertTrue(audioDash.isDolbyAtmos)
            assertTrue(audioDash.isDashManifest)
            assertEquals(ResolvedLosslessAudio.MIME_DASH_MPD, audioDash.mimeType)
            assertEquals(ResolvedLosslessAudio.MIME_EAC3_JOC, audioDash.effectiveAudioMimeType)
            assertEquals("ec-3", audioDash.codecs)
            assertEquals(3, audioDash.dashSegmentUrls.size)

            // 2. AC-4 BTS Atmos track resolves with MIME_AC4 while preserving audio/mp4 container MIME!
            val outcomeAtmosAc4 = resolver.resolve(
                LosslessTrackMetadata(
                    trackId = "atmosAc4Track",
                    isrc = "GBDUW0000053",
                    title = "One More Time",
                    artist = "Daft Punk",
                    durationMs = 320_000L,
                )
            )
            assertTrue(outcomeAtmosAc4 is LosslessResolutionOutcome.Resolved)
            val audioAc4 = (outcomeAtmosAc4 as LosslessResolutionOutcome.Resolved).audio
            assertTrue(audioAc4.isDolbyAtmos)
            assertFalse(audioAc4.isDashManifest)
            assertEquals(ResolvedLosslessAudio.MIME_MP4_AUDIO, audioAc4.mimeType)
            assertEquals(ResolvedLosslessAudio.MIME_AC4, audioAc4.effectiveAudioMimeType)
            assertEquals("ac-4.02.01.00", audioAc4.codecs)
        } finally {
            ktorClient.close()
        }
    }

    @Test
    fun `YouTube URLs are never misclassified as verified lossless and Monochrome enters cooldown on 401 refusal`() = runBlocking {
        val requests = Collections.synchronizedList(mutableListOf<Request>())
        val fakeOkHttp = fakeHttp(requests) { req ->
            when {
                req.url.host == "tracks.monochrome.st" && req.url.encodedPath == "/search/tracks" ->
                    200 to """{"tracks":[{"id":"555666","trackId":"555666","title":"One More Time","artistNames":["Daft Punk"],"duration":320000,"isrc":"GBDUW0000053","playable":true}]}"""
                req.url.encodedPath == "/v1/oauth2/token" ->
                    401 to """{"status":401,"error":"invalid_client","error_description":"Missing client_secret"}"""
                else -> 404 to "{}"
            }
        }
        val emptyCreds = object : OnDeviceLosslessCredentialsSource {
            override fun currentTidalCredentials(): TidalCredentials = TidalCredentials(
                accessToken = "",
                refreshToken = "rt-needs-secret",
                clientId = "zU4XHVVkc2tDPo4t",
                clientSecret = "secret-xyz",
                countryCode = "US",
            )
            override suspend fun loadTidalCredentials(): TidalCredentials = currentTidalCredentials()
        }
        var clock = 10_000L
        val ktorClient = KtorOnDeviceLosslessResolver.createKtorClient(fakeOkHttp)
        val tidalAdapter = TidalCatalogAdapter(credentialsSource = emptyCreds, now = { clock })
        val monochromeAdapter = MonochromeCatalogAdapter(now = { clock })
        val resolver = KtorOnDeviceLosslessResolver(
            httpClient = ktorClient,
            initialAdapters = listOf(tidalAdapter, monochromeAdapter),
            metadataEnricher = null,
            now = { clock },
        )

        try {
            val ytUrl = "https://rr1---sn-ab5l6nzy.googlevideo.com/videoplayback?itag=251&clen=3000000"
            assertFalse(tidalAdapter.isSafeAudioUrl(ytUrl), "TidalAdapter must NEVER accept googlevideo.com")
            assertFalse(tidalAdapter.isSafeAudioUrl("https://tracks.monochrome.st/track/555666"), "TidalAdapter must not match monochrome.st")
            assertTrue(tidalAdapter.isSafeAudioUrl("https://sp-pr-fa.audio.tidal.com/tracks/1.flac"))
            assertFalse(resolver.isVerifiedStreamUrl(ytUrl), "YouTube URL must NEVER be classified as verified lossless")

            // 1. First resolve: Tidal refresh fails 401 -> enters auth cooldown (only 1 token request!), Monochrome resolves.
            val track1 = LosslessTrackMetadata(
                trackId = "trackMono1",
                isrc = "GBDUW0000053",
                title = "One More Time",
                artist = "Daft Punk",
                durationMs = 320_000L,
            )
            val outcome1 = resolver.resolve(track1)
            assertTrue(outcome1 is LosslessResolutionOutcome.Resolved)
            val monoUrl = (outcome1 as LosslessResolutionOutcome.Resolved).audio.streamUrl
            assertEquals("https://tracks.monochrome.st/track/555666", monoUrl)
            // Verify Basic auth + client_secret were sent on the refresh attempt.
            val refreshReq = requests.first { it.url.encodedPath == "/v1/oauth2/token" }
            assertNotNull(refreshReq.header("Authorization")?.takeIf { it.startsWith("Basic ") })
            val bodyBuf = okio.Buffer()
            refreshReq.body?.writeTo(bodyBuf)
            assertTrue(bodyBuf.readUtf8().contains("client_secret=secret-xyz"))

            // 2. Upstream returns 401 on Monochrome stream -> markStreamRefused MUST cool down Monochrome!
            resolver.markStreamRefused(monoUrl, 401)
            resolver.invalidate(trackId = "trackMono1", isrc = "GBDUW0000053")

            val requestsBeforeSecond = requests.size
            val track2 = LosslessTrackMetadata(
                trackId = "trackMono2",
                isrc = "GBDUW0000053",
                title = "One More Time",
                artist = "Daft Punk",
                durationMs = 320_000L,
            )
            val outcome2 = resolver.resolve(track2)
            assertEquals(LosslessResolutionOutcome.NotFound, outcome2, "Both Tidal (401 auth cooldown) and Monochrome (401 audio cooldown) must be skipped immediately")
            assertEquals(requestsBeforeSecond, requests.size, "Cooled-down adapters must make ZERO network calls")
        } finally {
            ktorClient.close()
        }
    }
}
