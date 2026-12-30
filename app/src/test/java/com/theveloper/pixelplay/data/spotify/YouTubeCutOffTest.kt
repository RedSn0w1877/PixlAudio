package com.theveloper.pixelplay.data.spotify

import io.mockk.clearMocks
import io.mockk.coVerify
import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.database.SpotifyMatchState
import com.theveloper.pixelplay.data.database.SpotifySongEntity
import com.theveloper.pixelplay.data.lossless.LosslessResolutionOutcome
import com.theveloper.pixelplay.data.lossless.LosslessStreamResolver
import com.theveloper.pixelplay.data.lossless.LosslessTrackMetadata
import com.theveloper.pixelplay.data.lossless.ResolvedLosslessAudio
import com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_DOWNLOAD
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_HEADER
import com.theveloper.pixelplay.data.youtube.ChainedYouTubeStreamResolver
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.InnerTubeContexts
import com.theveloper.pixelplay.data.youtube.SignatureCipherSolver
import com.theveloper.pixelplay.data.youtube.StreamRemoteFlags
import com.theveloper.pixelplay.data.youtube.YouTubeAudioFormat
import com.theveloper.pixelplay.data.youtube.YouTubePlayerResponse
import com.theveloper.pixelplay.data.youtube.auth.YouTubeAuthManager
import com.theveloper.pixelplay.data.youtube.newpipe.NewPipeStreamResolver
import com.theveloper.pixelplay.data.youtube.piped.PipedStreamResolver
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.IOException
import java.util.Collections
import kotlin.random.Random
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

/**
 * YouTube serves some anonymous identities only the first MiB of every song (HTTP 403 for anything past it). The real
 * proxy and the real choice of clients, against a YouTube that does the same.
 */
class YouTubeCutOffTest {
    private val song = "0DiWol3AO6WpXZgp0goxAV"
    private val other = "7ouMYWpwJ422jRcDASZB7P"

    /** Identities that only get the first MiB, for the client that is subject to it. */
    private var isCutOff: (session: Int) -> Boolean = { it == 1 }
    private var session = 1
    private var replaced = 0
    private var mayReplace = true

    private val upstream = Collections.synchronizedList(mutableListOf<String>())

    /** What each client offers, in the order the app would like best first. */
    private var visionOffers = listOf(251, 140)
    private var producerOffers = listOf(140)

    private fun formats(video: String, client: String, itags: List<Int>) = itags.mapNotNull { itag ->
        val bytes = files.getValue(video)[itag] ?: return@mapNotNull null
        YouTubeAudioFormat(
            itag = itag,
            mimeType = if (itag == 251) "audio/webm; codecs=\"opus\"" else "audio/mp4",
            bitrate = if (itag == 251) 142_000 else 130_000,
            url = "https://rr1---sn.googlevideo.com/videoplayback?v=$video&itag=$itag&clen=${bytes.size}&c=$client&s=$session",
            signatureCipher = null,
            contentLength = bytes.size.toLong(),
            approxDurationMs = null,
        )
    }

    private val innerTube = mockk<InnerTubeClient> {
        every { lastFailureReason } returns null
        coEvery { fetchPlayer(any(), InnerTubeContexts.VISIONOS) } answers {
            YouTubePlayerResponse("OK", null, formats(firstArg(), "VISIONOS", visionOffers), session = session)
        }
        coEvery { fetchPlayer(any(), InnerTubeContexts.IOS_PRODUCER) } answers {
            YouTubePlayerResponse("OK", null, formats(firstArg(), "IOS_PRODUCER", producerOffers), session = session)
        }
        every { isCurrentAnonymousSession(any()) } answers { firstArg<Int>() == session }
        every { replaceAnonymousSession(any()) } answers {
            when {
                firstArg<Int>() != session -> true
                !mayReplace -> false
                else -> { session++; replaced++; true }
            }
        }
    }

    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val request = chain.request()
        if (request.url.host == "127.0.0.1") return@Interceptor chain.proceed(request)
        val url = request.url
        val respond = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
        val range = request.header("Range")?.removePrefix("bytes=") ?: "0-"
        val bytes = if (url.host.endsWith("tidal.com")) flac else files.getValue(url.queryParameter("v")!!).getValue(url.queryParameter("itag")!!.toInt())
        val from = range.substringBefore('-').toInt()
        val to = minOf(range.substringAfter('-').toIntOrNull() ?: Int.MAX_VALUE, bytes.size - 1)
        upstream += "${url.queryParameter("c")}#${url.queryParameter("s")} ${url.queryParameter("itag")} $from"
        if (url.queryParameter("c") == "VISIONOS" && isCutOff(url.queryParameter("s")!!.toInt()) && to >= MIB) {
            return@Interceptor respond.code(403).body("".toResponseBody("text/plain".toMediaType())).build()
        }
        respond.code(206).header("Content-Range", "bytes $from-$to/${bytes.size}")
            .body(bytes.copyOfRange(from, to + 1).toResponseBody("audio/webm".toMediaType())).build()
    }).build()

    private fun entity(id: String, video: String) = SpotifySongEntity(
        id = "p_$id", spotifyId = id, playlistId = "p", title = "Title $video", artist = "Artist", album = "Album",
        albumId = null, durationMs = 180_000L, albumArtUrl = null, isrc = null, dateAdded = 1L,
        matchedVideoId = video, matchState = SpotifyMatchState.MATCHED,
    )

    private val dao = mockk<SpotifyDao>(relaxed = true) {
        coEvery { getSongBySpotifyId(song) } returns entity(song, VIDEO_A)
        coEvery { getMatchedVideoId(song) } returns VIDEO_A
        coEvery { getSongBySpotifyId(other) } returns entity(other, VIDEO_B)
        coEvery { getMatchedVideoId(other) } returns VIDEO_B
    }

    private var tidalHasIt = false
    private var tidalInSegments = false
    private var tidalAsked = 0
    private val lossless = object : LosslessStreamResolver {
        override val id = "scripted"
        override suspend fun resolve(track: LosslessTrackMetadata): LosslessResolutionOutcome {
            tidalAsked++
            if (!tidalHasIt) return LosslessResolutionOutcome.NotFound
            if (tidalInSegments) return LosslessResolutionOutcome.Resolved(
                ResolvedLosslessAudio(
                    streamUrl = "${ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME}1", mimeType = ResolvedLosslessAudio.MIME_DASH_MPD,
                    providerId = "tidal", providerTrackId = "1", dashManifestXml = "<MPD/>",
                    dashSegmentUrls = List(3) { "https://a.audio.tidal.com/$it.mp4" },
                    resolvedAtMs = System.currentTimeMillis(),
                )
            )
            return LosslessResolutionOutcome.Resolved(
                ResolvedLosslessAudio(
                    streamUrl = "https://a.audio.tidal.com/1.flac", providerId = "tidal", providerTrackId = "1",
                    resolvedAtMs = System.currentTimeMillis(),
                )
            )
        }
        override fun isVerifiedStreamUrl(url: String) =
            "audio.tidal.com" in url || url.startsWith(ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME)
    }

    private val preferences = mockk<UserPreferencesRepository>(relaxed = true) {
        every { audioQualityFlow } returns MutableStateFlow(AudioQuality.PRO)
    }

    private val proxy = SpotifyStreamProxy(
        okHttpClient = http,
        spotifyDao = dao,
        trackMatcher = mockk(relaxed = true),
        streamResolver = ChainedYouTubeStreamResolver(
            innerTubeClient = innerTube,
            cipherSolver = mockk<SignatureCipherSolver> { coEvery { applyNTransform(any()) } answers { firstArg() } },
            validator = mockk(relaxed = true),
            authManager = mockk<YouTubeAuthManager>(relaxed = true) { every { isSignedIn } returns MutableStateFlow(false) },
            userPreferencesRepository = preferences,
            remoteFlags = mockk<StreamRemoteFlags> { every { current() } returns null },
        ),
        newPipeStreamResolver = mockk<NewPipeStreamResolver>(relaxed = true) { coEvery { resolve(any()) } returns null },
        pipedStreamResolver = mockk<PipedStreamResolver>(relaxed = true) {
            every { trustedHosts } returns emptySet()
            coEvery { resolve(any()) } returns null
        },
        userPreferencesRepository = preferences,
        ephemeralTracks = mockk(relaxed = true) { coEvery { videoIdFor(any()) } returns null },
        songIsrcResolver = SongIsrcResolver(dao),
        losslessStreamResolver = lossless,
        losslessStreamCache = mockk<LosslessStreamCache>(relaxed = true),
    )

    @AfterEach
    fun stop() {
        proxy.stop()
        http.connectionPool.evictAll()
        http.dispatcher.executorService.shutdownNow()
    }

    private fun url(id: String = song): String {
        runBlocking { assertTrue(proxy.ensureReady()) }
        return proxy.getProxyUrl(id)
    }

    private fun get(id: String = song, from: Int? = null, download: Boolean = false): Pair<Int, ByteArray> {
        val request = Request.Builder().url(url(id)).apply {
            if (from != null) header("Range", "bytes=$from-")
            if (download) header(PROXY_PURPOSE_HEADER, PROXY_PURPOSE_DOWNLOAD)
        }.build()
        return http.newCall(request).execute().use { it.code to it.body.bytes() }
    }

    @Test
    fun `a song goes on past the point where its session is cut off`() {
        val (code, bytes) = get()
        assertEquals(200, code)
        assertArrayEquals(opus, bytes)
        assertEquals(1, replaced)
        // Up to the refusal with the first identity, from that very byte with the next one: nothing is fetched twice.
        assertEquals(
            listOf(
                "VISIONOS#1 251 0", "VISIONOS#1 251 512000", "VISIONOS#1 251 1024000",
                "VISIONOS#2 251 1024000", "VISIONOS#2 251 1536000", "VISIONOS#2 251 2048000", "VISIONOS#2 251 2560000",
            ),
            upstream.toList(),
        )
    }

    @Test
    fun `also when the next two sessions are cut off as well`() {
        isCutOff = { it <= 3 }
        val (code, bytes) = get()
        assertEquals(200, code)
        assertArrayEquals(opus, bytes)
        assertEquals(3, replaced)
    }

    @Test
    fun `the songs after it need no new session, not even those looked up before`() = runBlocking {
        assertNotNull(proxy.prepareStreamForPlayback(other))
        assertArrayEquals(opus, get(song).second)
        upstream.clear()

        // Its address was asked for with the old identity: it is asked for again before a note is played.
        assertNotNull(proxy.prepareStreamForPlayback(other))
        assertArrayEquals(otherSong, get(other).second)
        assertTrue(upstream.all { it.startsWith("VISIONOS#2") }, upstream.toString())
        assertEquals(1, replaced)
    }

    @Test
    fun `an offline copy is whole too`() {
        val (code, bytes) = get(download = true)
        assertEquals(200, code)
        assertArrayEquals(opus, bytes)
    }

    @Test
    fun `when no session gets the whole file, the song starts over from the other client`() {
        isCutOff = { true }
        mayReplace = false
        // The player's own steps. First the song breaks off,
        assertThrows(IOException::class.java) { get() }
        // then the rest of that file isn't to be had: "conflict", which makes the player prepare the song again,
        assertEquals(409, get(from = 1_024_000).first)
        // and then it has a file that is whole.
        val (code, bytes) = get()
        assertEquals(200, code)
        assertArrayEquals(aac, bytes)
        assertArrayEquals(aac.copyOfRange(1_500_000, aac.size), get(from = 1_500_000).second)
    }

    @Test
    fun `a song nobody has is looked up once, and background reads leave it alone`() = runBlocking {
        // The first request of all loads half of the server's classes, and the memory looked at here is short.
        get(other)
        clearMocks(innerTube, answers = false)
        proxy.clearRemoteLosslessCache()
        visionOffers = emptyList()
        producerOffers = emptyList()
        // What starting a song does: how to read it, where, and the request itself. Then an offline copy joins in.
        proxy.prepareStreamForPlayback(song)
        proxy.prepareStreamForPlayback(song)
        assertEquals(503, get().first)
        assertEquals(503, get(download = true).first)
        assertEquals(503, get(other, download = true).first)
        coVerify(exactly = 1) { innerTube.fetchPlayer(any(), InnerTubeContexts.VISIONOS) }

        // It is asked for again, and is there this time: everybody may read again.
        visionOffers = listOf(251, 140)
        Thread.sleep(1_600L)
        assertArrayEquals(opus, get().second)
        assertArrayEquals(otherSong, get(other, download = true).second)
    }

    @Test
    fun `a lookup that breaks says at once that the song can't be had`() = runBlocking {
        coEvery { dao.getMatchedVideoId(song) } throws IOException("search can't be reached")
        assertFalse(proxy.prepareStreamForPlayback(song, newStart = true)!!.hasSource)
        // Not "server error", which the player would try again and again.
        assertEquals(503, get().first)
    }

    @Test
    fun `the other client may have the very same file`() {
        isCutOff = { true }
        mayReplace = false
        visionOffers = listOf(140)
        assertThrows(IOException::class.java) { get() }
        // Same itag, same length: the player gets the rest and notices nothing.
        val (code, bytes) = get(from = 1_024_000)
        assertEquals(206, code)
        assertArrayEquals(aac.copyOfRange(1_024_000, aac.size), bytes)
    }

    @Test
    fun `a song that now starts from Tidal is not finished with YouTube's file`() = runBlocking {
        isCutOff = { false }
        get()
        tidalHasIt = true
        proxy.clearRemoteLosslessCache()
        assertTrue(proxy.prepareStreamForPlayback(song, newStart = true)!!.isLossless)
        // Its first part is on the phone, so the proxy is only asked for the rest.
        assertArrayEquals(flac.copyOfRange(2_000_000, flac.size), get(from = 2_000_000).second)
    }

    @Test
    fun `in the middle of YouTube's file nobody else is asked for the rest`() = runBlocking {
        isCutOff = { false }
        val whole = get().second
        tidalHasIt = true
        for (segments in listOf(false, true)) {
            tidalInSegments = segments
            proxy.clearRemoteLosslessCache()
            tidalAsked = 0
            val middle = proxy.prepareStreamForPlayback(song, goesOn = true)!!
            assertFalse(middle.isLossless)
            assertNull(middle.cacheKey)
            assertArrayEquals(whole.copyOfRange(1_500_000, whole.size), get(from = 1_500_000).second)
            assertEquals(0, tidalAsked)
        }
    }

    @Test
    fun `whoever was given Tidal's segments never gets YouTube's bytes for the rest`() {
        isCutOff = { false }
        get()
        tidalHasIt = true
        tidalInSegments = true
        proxy.clearRemoteLosslessCache()
        // A cast device reads the song without any preparation by the player.
        assertEquals(200, get().first)
        assertEquals(409, get(from = 1_000).first)
    }

    @Test
    fun `a player in the middle of a file never gets the bytes of another one`() {
        isCutOff = { false }
        assertArrayEquals(opus, get().second)
        // The song is looked up again meanwhile, and Tidal has it by now.
        tidalHasIt = true
        proxy.clearRemoteLosslessCache()
        val (code, bytes) = get(from = 2_000_000)
        assertEquals(206, code)
        assertArrayEquals(opus.copyOfRange(2_000_000, opus.size), bytes)

        // Gone for good: the song is prepared again instead of playing noise.
        visionOffers = emptyList()
        proxy.clearRemoteLosslessCache()
        assertEquals(409, get(from = 2_000_000).first)
    }

    private companion object {
        const val MIB = 1_048_576
        const val VIDEO_A = "aaaaaaaaaaA"
        const val VIDEO_B = "bbbbbbbbbbB"

        /** Per video and itag: the bytes of the file. Once for all tests, they are big. */
        val opus = Random(1).nextBytes(2_644_734)
        val aac = Random(2).nextBytes(2_501_784)
        val otherSong = Random(3).nextBytes(1_428_072)
        val files = mapOf(VIDEO_A to mapOf(251 to opus, 140 to aac), VIDEO_B to mapOf(251 to otherSong))
        val flac = "fLaC".toByteArray() + ByteArray(3_000_000) { 9 }
    }
}
