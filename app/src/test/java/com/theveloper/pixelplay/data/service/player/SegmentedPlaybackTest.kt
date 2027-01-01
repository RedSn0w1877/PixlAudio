package com.theveloper.pixelplay.data.service.player

import android.app.Application
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.data.cache.AudioCacheManager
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
import com.theveloper.pixelplay.data.spatial.playback.SpatialStage
import com.theveloper.pixelplay.data.spatial.playback.SpatialStartResolver
import com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy
import com.theveloper.pixelplay.data.youtube.ChainedYouTubeStreamResolver
import com.theveloper.pixelplay.data.youtube.ResolvedStream
import com.theveloper.pixelplay.data.youtube.piped.PipedStreamResolver
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.UnknownHostException
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodec
import org.robolectric.shadows.ShadowMediaCodecList
import org.robolectric.shadows.ShadowNetworkCapabilities

/**
 * The real engine, proxy and player with a lossless source that sends songs in segments: from its host when it answers,
 * and from YouTube, without a word, when the host refuses or is silent. Only the two hosts are scripted.
 */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SegmentedPlaybackTest {
    private enum class Host { WORKS, REFUSES, REFUSES_THE_END, SILENT, STOPS_AFTER_HEADERS, DROPS_OUT }

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val songs = listOf("0DiWol3AO6WpXZgp0goxAV", "1DiWol3AO6WpXZgp0goxAV")
    // Written by the servers' threads while the test reads them.
    private val asked = CopyOnWriteArrayList<String>()
    private val lookups = CopyOnWriteArrayList<String>()
    private val errors = CopyOnWriteArrayList<PlaybackException>()

    @Volatile private var host = Host.WORKS
    @Volatile private var hostRests = false

    /** How long ago the source answered. It has its time before it is given up, by the wall's clock. */
    @Volatile private var answeredAgoMs = 0L
    @Volatile private var youTubeHasIt = true
    @Volatile private var youTubeBringsNothing = false

    /** Tidal has the song as one FLAC file. */
    @Volatile private var asOneFile = false

    /** Songs Tidal doesn't have for the moment. */
    private val missing = Collections.synchronizedSet(mutableSetOf<String>())

    /** The whole song on this phone, from an earlier time. */
    @Volatile private var kept: AudioCacheManager.PlayableCacheFile? = null
    private val dropouts = AtomicInteger()

    /** Takes connections and says nothing, or only that it will. */
    private val silent = ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))
    private val sockets = Collections.synchronizedList(mutableListOf<Socket>())

    private fun fixture(name: String) = checkNotNull(javaClass.classLoader!!.getResourceAsStream("dash/$name")) { name }.use { it.readBytes() }

    private val http = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val request = chain.request()
        val url = request.url
        if (url.host == "127.0.0.1") return@Interceptor chain.proceed(request)
        asked += url.host + url.encodedPath
        fun answer(code: Int, bytes: ByteArray, type: String): Response {
            val builder = Response.Builder().request(request).protocol(Protocol.HTTP_1_1).message("test")
            val range = request.header("Range")?.removePrefix("bytes=")
            if (code != 200 || range == null) return builder.code(code).body(bytes.toResponseBody(type.toMediaType())).build()
            val from = range.substringBefore('-').toInt()
            val to = minOf(range.substringAfter('-').toIntOrNull() ?: Int.MAX_VALUE, bytes.size - 1)
            return builder.code(206).header("Content-Range", "bytes $from-$to/${bytes.size}")
                .body(bytes.copyOfRange(from, to + 1).toResponseBody(type.toMediaType())).build()
        }
        if (url.host.endsWith("googlevideo.com")) {
            if (youTubeBringsNothing) throw java.net.SocketException("nothing gets through")
            return@Interceptor answer(200, fixture("other.flac"), "audio/webm")
        }
        when (host) {
            Host.WORKS -> url.pathSegments.last().let { answer(200, fixture(it), if (it.endsWith(".flac")) "audio/flac" else "audio/mp4") }
            Host.DROPS_OUT -> {
                if (url.pathSegments.last() == "2.mp4" && dropouts.incrementAndGet() <= 3) throw UnknownHostException(url.host)
                answer(200, fixture(url.pathSegments.last()), "audio/mp4")
            }
            Host.REFUSES -> answer(403, ByteArray(0), "text/plain")
            Host.REFUSES_THE_END ->
                if (url.pathSegments.last() == "3.mp4") answer(403, ByteArray(0), "text/plain") else answer(200, fixture(url.pathSegments.last()), "audio/mp4")
            Host.SILENT, Host.STOPS_AFTER_HEADERS ->
                chain.proceed(request.newBuilder().url("http://127.0.0.1:${silent.localPort}/x".toHttpUrl()).build())
        }
    }).build()

    private val resolver = object : LosslessStreamResolver {
        override val id = "scripted"
        override suspend fun resolve(track: LosslessTrackMetadata): LosslessResolutionOutcome {
            lookups += track.trackId
            if (hostRests || track.trackId in missing) return LosslessResolutionOutcome.NotFound
            val base = "https://a.audio.tidal.com/${track.trackId}"
            if (asOneFile) return LosslessResolutionOutcome.Resolved(
                ResolvedLosslessAudio(
                    streamUrl = "$base/other.flac", providerId = "tidal", providerTrackId = track.trackId, sampleRateHz = 44_100,
                    resolvedAtMs = System.currentTimeMillis(),
                )
            )
            return LosslessResolutionOutcome.Resolved(
                ResolvedLosslessAudio(
                    streamUrl = "${ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME}${track.trackId}",
                    mimeType = ResolvedLosslessAudio.MIME_DASH_MPD,
                    providerId = "tidal", providerTrackId = track.trackId, sampleRateHz = 44_100,
                    dashManifestXml = manifest(base),
                    dashSegmentUrls = listOf("$base/init.mp4?s=1&t=2") + (1..3).map { "$base/$it.mp4?s=1&t=2" },
                    resolvedAtMs = System.currentTimeMillis() - answeredAgoMs,
                )
            )
        }
        override fun isVerifiedStreamUrl(url: String) = "audio.tidal.com" in url || url.startsWith(ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME)
        override fun markStreamUnreachable(url: String) { hostRests = true }
        override fun isStreamHostResting(url: String) = hostRests
    }

    /** As Tidal writes them: no channel count, signed addresses with an ampersand. */
    private fun manifest(base: String) = """<?xml version='1.0' encoding='UTF-8'?>
        <MPD xmlns="urn:mpeg:dash:schema:mpd:2011" profiles="urn:mpeg:dash:profile:isoff-main:2011" type="static"
             minBufferTime="PT3.993S" mediaPresentationDuration="PT12S"><Period id="0">
        <AdaptationSet id="0" contentType="audio" mimeType="audio/mp4" segmentAlignment="true">
        <Representation id="0" codecs="flac" bandwidth="1000000" audioSamplingRate="44100">
        <SegmentTemplate timescale="44100" initialization="$base/init.mp4?s=1&amp;t=2" media="$base/${'$'}Number${'$'}.mp4?s=1&amp;t=2" startNumber="1">
        <SegmentTimeline><S d="179712" r="1"/><S d="173664"/></SegmentTimeline></SegmentTemplate>
        </Representation></AdaptationSet></Period></MPD>"""

    private val dao = mockk<SpotifyDao>(relaxed = true) {
        (songs + WARM_UP).forEach { song ->
            coEvery { getSongBySpotifyId(song) } returns SpotifySongEntity(
                id = "p_$song", spotifyId = song, playlistId = "p", title = "Song", artist = "Artist", album = "Album",
                albumId = null, durationMs = 12_000L, albumArtUrl = null, isrc = null, dateAdded = 1L,
                matchedVideoId = "dQw4w9WgXcQ", matchState = SpotifyMatchState.MATCHED,
            )
            coEvery { getMatchedVideoId(song) } returns "dQw4w9WgXcQ"
        }
    }

    private val cache = LosslessStreamCache(context)
    private val proxy = SpotifyStreamProxy(
        okHttpClient = http,
        spotifyDao = dao,
        trackMatcher = mockk(relaxed = true),
        streamResolver = mockk<ChainedYouTubeStreamResolver>(relaxed = true) {
            coEvery { resolveStream("dQw4w9WgXcQ", validate = false, excludedStrategies = any()) } coAnswers {
                // Never the first to answer, however busy the machine: this is not about who is quicker.
                if (youTubeHasIt && thirdArg<Set<String>>().isEmpty() && !hostRests) kotlinx.coroutines.delay(5_000L)
                ResolvedStream(url = "https://rr1---sn.googlevideo.com/videoplayback?itag=251", userAgent = "UA", strategyName = "YT")
                    .takeIf { youTubeHasIt }
            }
        },
        newPipeStreamResolver = mockk(relaxed = true) { coEvery { resolve(any()) } returns null },
        pipedStreamResolver = mockk<PipedStreamResolver>(relaxed = true) {
            every { trustedHosts } returns emptySet()
            coEvery { resolve(any()) } returns null
        },
        userPreferencesRepository = mockk<UserPreferencesRepository>(relaxed = true) {
            every { audioQualityFlow } returns MutableStateFlow(AudioQuality.STUDIO_PRO)
        },
        ephemeralTracks = mockk(relaxed = true) { coEvery { videoIdFor(any()) } returns null },
        songIsrcResolver = SongIsrcResolver(dao),
        losslessStreamResolver = resolver,
        losslessStreamCache = cache,
    )
    private val engine = DualPlayerEngine(
        context = context,
        spotifyStreamProxy = proxy,
        audioCacheManager = mockk<AudioCacheManager>(relaxed = true) { coEvery { getPlayableFileEntry(any()) } answers { kept } },
        losslessStreamCache = cache,
        musicHaptics = mockk(relaxed = true),
        spatialStage = SpatialStage(context),
        spatialStartResolver = { mockk<SpatialStartResolver> { coEvery { renderAtStart(any()) } returns null } },
    )

    @Before
    fun setUp() {
        // The network is there; the app's UI, which could tell, was never opened.
        network(NetworkCapabilities.NET_CAPABILITY_INTERNET, NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        val format = MediaFormat().apply { setString(MediaFormat.KEY_MIME, "audio/flac") }
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder().setName("c2.android.flac.decoder").setCapabilities(
                MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder().setMediaFormat(format).setIsEncoder(false)
                    .setProfileLevels(arrayOf<MediaCodecInfo.CodecProfileLevel>()).build()
            ).build()
        )
        ShadowMediaCodec.addDecoder(
            "c2.android.flac.decoder",
            // Every packet of the fixtures holds 4608 stereo samples; as float they are silence of that length.
            ShadowMediaCodec.CodecConfig(100_000, 100_000) { _, output -> output.put(ByteArray(4_608 * 2 * 4)) },
        )
        // The first lookup of all loads half the app's classes, and the player's clock doesn't wait for that.
        kotlinx.coroutines.runBlocking { proxy.prepareStreamForPlayback(WARM_UP) }
        lookups.clear()
        thread(isDaemon = true) {
            while (!silent.isClosed) {
                val socket = runCatching { silent.accept() }.getOrNull() ?: break
                sockets += socket
                if (host == Host.STOPS_AFTER_HEADERS) {
                    runCatching {
                        socket.getOutputStream().apply {
                            write("HTTP/1.1 200 OK\r\nContent-Type: audio/mp4\r\nContent-Length: 50000\r\n\r\n".toByteArray())
                            flush()
                        }
                    }
                }
            }
        }
    }

    @After
    fun tearDown() {
        engine.release()
        silent.close()
        sockets.toList().forEach { runCatching { it.close() } }
        cache.release()
        shadowOf(Looper.getMainLooper()).idle()
        http.dispatcher.executorService.shutdownNow()
        ShadowMediaCodec.clearCodecs()
        ShadowMediaCodecList.reset()
    }

    private fun network(vararg capabilities: Int) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = ShadowNetworkCapabilities.newInstance()
        capabilities.forEach { shadowOf(network).addCapability(it) }
        shadowOf(connectivity).setNetworkCapabilities(connectivity.activeNetwork, network)
    }

    private fun copyFromEarlier() = AudioCacheManager.PlayableCacheFile(
        java.io.File(context.cacheDir, "kept.webm").apply { writeBytes(fixture("other.flac")) }, isPermanent = false,
    )

    private val player get() = engine.masterPlayer

    private fun play(song: String) {
        engine.initialize()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { errors += error }
        })
        player.setMediaItem(MediaItem.Builder().setMediaId(song).setUri("spotify://$song").build())
        player.prepare()
        player.play()
    }

    /** The player's clock runs with the test: up to four times as fast as the wall's. */
    private fun until(what: String, wallSeconds: Int = 30, condition: () -> Boolean) {
        val deadline = System.nanoTime() + wallSeconds * 1_000_000_000L
        while (!condition()) {
            assertTrue("$what (state ${player.playbackState}, asked $asked, errors ${errors.map { it.stackTraceToString() }})", System.nanoTime() < deadline)
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(5)
        }
    }

    private val fromYouTube get() = asked.any { "googlevideo" in it }

    /** Media3 alone starts the song again from 3 s on, while the page rolls back a song up to 10. */
    @Test
    fun `previous goes back a song for as long as the player's page says it does`() {
        engine.initialize()
        assertEquals(PlayerTransport.RESTART_THRESHOLD_MS, player.maxSeekToPreviousPosition)
    }

    @Test
    fun `a song in segments plays from its host, to be seeked at once`() {
        play(songs[0])
        until("ready") { player.playbackState == Player.STATE_READY }
        assertTrue(player.isCurrentMediaItemSeekable)
        // The segments' own total.
        assertEquals(12_088L, player.duration)
        assertTrue(asked.toString(), asked.any { it.endsWith("/init.mp4") } && asked.any { it.endsWith("/1.mp4") })
        assertTrue(asked.toString(), !fromYouTube)
        // Outside, the song is what was queued.
        assertEquals("spotify://${songs[0]}", player.currentMediaItem?.localConfiguration?.uri.toString())
        until("moving") { player.currentPosition > 500L }
        assertTrue(errors.isEmpty())
    }

    @Test
    fun `a silent host is left for YouTube without an error, and the next song doesn't wait for it`() {
        host = Host.SILENT
        answeredAgoMs = 10_000L
        play(songs[0])
        until("playing from YouTube") { fromYouTube && player.playbackState == Player.STATE_READY }
        assertTrue(errors.toString(), errors.isEmpty())
        until("moving") { player.currentPosition > 500L }

        val before = asked.count { "tidal" in it }
        player.setMediaItem(MediaItem.Builder().setMediaId(songs[1]).setUri("spotify://${songs[1]}").build())
        player.prepare()
        until("the next song") { player.currentMediaItem?.mediaId == songs[1] && player.playbackState == Player.STATE_READY }
        assertEquals(before, asked.count { "tidal" in it })
    }

    @Test
    fun `a host that says yes and then nothing is left as well`() {
        host = Host.STOPS_AFTER_HEADERS
        answeredAgoMs = 10_000L
        play(songs[0])
        until("playing from YouTube") { fromYouTube && player.playbackState == Player.STATE_READY }
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `a refusal reaches the player as an error the same song recovers from`() {
        host = Host.REFUSES
        play(songs[0])
        until("an error") { errors.isNotEmpty() }
        assertTrue(engine.canRecoverSource(errors.first()))
        player.prepare()
        until("playing from YouTube") { fromYouTube && player.playbackState == Player.STATE_READY }
        assertNull(player.playerError)
    }

    /** With the next song's first seconds loaded ahead, the player asks for a repeated song twice before it knows how to read it. */
    @Test
    fun `a song that repeats, on its own or as the whole queue, starts like any other`() {
        engine.initialize()
        engine.setNextItemPreload(true)
        for (mode in listOf(Player.REPEAT_MODE_ONE, Player.REPEAT_MODE_ALL)) {
            player.repeatMode = mode
            player.setMediaItem(MediaItem.Builder().setMediaId(songs[0]).setUri("spotify://${songs[0]}").build())
            player.prepare()
            player.play()
            until("playing with repeat mode $mode") { player.isPlaying && player.currentPosition > 500L }
            player.stop()
        }
        // Repeat one, and on to the next song by hand.
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.setMediaItems(songs.map { MediaItem.Builder().setMediaId(it).setUri("spotify://$it").build() })
        player.prepare()
        until("the first") { player.isPlaying && player.currentPosition > 500L }
        player.seekToNextMediaItem()
        until("the second") { player.currentMediaItem?.mediaId == songs[1] && player.isPlaying && player.currentPosition > 500L }
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `a song that breaks off goes on at the same spot from elsewhere`() {
        host = Host.REFUSES_THE_END
        play(songs[0])
        until("an error") { errors.isNotEmpty() }
        val brokeOffAt = player.currentPosition
        assertTrue("$brokeOffAt", brokeOffAt > 4_000L)
        assertTrue(engine.canRecoverSource(errors.first()))
        player.prepare()
        until("going on") { fromYouTube && player.isPlaying }
        assertTrue("${player.currentPosition} after $brokeOffAt", player.currentPosition >= brokeOffAt)
    }

    @Test
    fun `a song put back in the middle starts there`() {
        engine.initialize()
        player.setMediaItem(MediaItem.Builder().setMediaId(songs[0]).setUri("spotify://${songs[0]}").build(), 6_000L)
        player.prepare()
        // Moved again before anybody knows how to read it.
        player.seekTo(7_000L)
        // Paused, the position doesn't run with the test's clock, which gets ahead of the player on a busy machine.
        until("ready") { player.playbackState == Player.STATE_READY }
        assertEquals(7_000L, player.currentPosition)
        player.play()
        until("playing") { player.isPlaying && player.currentPosition > 7_200L }
        assertTrue(asked.toString(), !fromYouTube)
    }

    @Test
    fun `a saved song that came in segments knows its length and can be seeked`() {
        val pieces = java.io.File(context.cacheDir, "song.part").apply {
            writeBytes(listOf("init.mp4", "1.mp4", "2.mp4", "3.mp4").map(::fixture).reduce(ByteArray::plus))
        }
        val file = java.io.File(context.cacheDir, "song.flac")
        assertTrue(com.theveloper.pixelplay.data.cache.FlacInMp4.extract(pieces, file))
        kept = AudioCacheManager.PlayableCacheFile(file, isPermanent = true)
        play(songs[0])
        until("ready") { player.playbackState == Player.STATE_READY }
        assertEquals(12_000L, player.duration)
        assertTrue(player.isCurrentMediaItemSeekable)
        player.seekTo(9_000L)
        until("moving on") { player.currentPosition > 9_500L && player.isPlaying }
        until("the end") { player.playbackState == Player.STATE_ENDED }
        assertTrue(asked.toString(), asked.isEmpty())
        assertTrue(errors.toString(), errors.isEmpty())
    }

    /** "Download" moves the app's own copy to the downloads, also while it plays. */
    @Test
    fun `a copy that moves while it plays is found again when the song goes back to its start`() {
        val own = java.io.File(context.cacheDir, "own.flac").apply { writeBytes(fixture("other.flac")) }
        val downloaded = java.io.File(context.filesDir, "downloaded.flac")
        kept = AudioCacheManager.PlayableCacheFile(own, isPermanent = false)
        play(songs[0])
        until("playing") { player.currentPosition > 1_000L && player.isPlaying }
        own.copyTo(downloaded)
        assertTrue(own.delete())
        kept = AudioCacheManager.PlayableCacheFile(downloaded, isPermanent = true)
        player.seekTo(0L)
        until("an answer") { errors.isNotEmpty() || (player.isPlaying && player.currentPosition in 300L..3_000L) }
        if (errors.isNotEmpty()) {
            assertTrue(engine.canRecoverSource(errors.single()))
            player.prepare()
            until("playing again") { player.isPlaying && player.currentPosition > 500L }
        }
        assertTrue(asked.toString(), asked.isEmpty())
    }

    /** The current song of a restored queue, and the one a crossfade leads to. */
    @Test
    fun `an item prepared ahead never names a copy, which may be gone before it is over`() {
        val item = MediaItem.Builder().setMediaId(songs[0]).setUri("spotify://${songs[0]}").build()
        for (permanent in listOf(true, false)) {
            kept = AudioCacheManager.PlayableCacheFile(
                java.io.File(context.cacheDir, "kept.webm").apply { writeBytes(fixture("other.flac")) }, isPermanent = permanent,
            )
            hostRests = true
            youTubeHasIt = false
            assertEquals(item, kotlinx.coroutines.runBlocking { engine.resolveMediaItem(item) })
        }
        play(songs[0])
        until("playing") { player.currentPosition > 500L && player.isPlaying }
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `the copy on this phone plays when nobody else has the song`() {
        kept = copyFromEarlier()
        hostRests = true
        youTubeHasIt = false
        play(songs[0])
        until("playing") { player.currentPosition > 500L && player.isPlaying }
        player.seekTo(3_000L)
        until("moving on") { player.currentPosition > 3_500L && player.isPlaying }
        assertTrue(asked.toString(), asked.isEmpty())
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `the copy also plays when the song's address brings nothing`() {
        kept = copyFromEarlier()
        hostRests = true
        youTubeBringsNothing = true
        play(songs[0])
        until("playing") { player.currentPosition > 500L && player.isPlaying }
        assertTrue(asked.toString(), fromYouTube)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `on a Wi-Fi that leads nowhere the copy plays without asking anybody`() {
        network(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        kept = copyFromEarlier()
        play(songs[0])
        until("playing") { player.currentPosition > 500L && player.isPlaying }
        assertTrue(lookups.toString(), lookups.isEmpty() && asked.isEmpty())
    }

    @Test
    fun `a song nobody had while it was loaded ahead gets a fresh try when its turn comes`() {
        missing += songs[1]
        youTubeHasIt = false
        engine.initialize()
        engine.setNextItemPreload(true)
        val worthATry = CopyOnWriteArrayList<Boolean>()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                errors += error
                worthATry += engine.canRecoverSource(error)
            }
        })
        player.setMediaItems(songs.map { MediaItem.Builder().setMediaId(it).setUri("spotify://$it").build() })
        player.prepare()
        player.play()
        until("the lookup ahead") { songs[1] in lookups }
        // Paused meanwhile: the last word on it comes long before its turn, however busy the machine.
        player.pause()
        repeat(100) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(20))
            Thread.sleep(15)
        }
        assertEquals(0, player.currentMediaItemIndex)
        assertTrue(errors.toString(), errors.isEmpty())
        // It can be had again, long before its turn.
        missing.clear()
        player.play()
        until("its turn and the old no") { player.currentMediaItemIndex == 1 && errors.isNotEmpty() }
        assertEquals(listOf(true), worthATry)
        player.prepare()
        until("playing") { player.isPlaying && player.currentPosition > 500L }
        assertEquals(1, player.currentMediaItemIndex)
    }

    /** How a song is read stays decided while it is in the queue, and a restored queue even carries this app's own address. */
    @Test
    fun `a song read as one file earlier comes in segments once its host has it`() {
        engine.initialize()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { errors += error }
        })
        val address = kotlinx.coroutines.runBlocking { assertTrue(proxy.ensureReady()); proxy.getProxyUrl(songs[0]) }
        for (queued in listOf("spotify://${songs[0]}", address)) {
            hostRests = true
            proxy.clearRemoteLosslessCache()
            asked.clear()
            errors.clear()
            player.setMediaItems(
                listOf(songs[0] to queued, songs[1] to "spotify://${songs[1]}")
                    .map { (id, uri) -> MediaItem.Builder().setMediaId(id).setUri(uri).build() }
            )
            player.prepare()
            player.play()
            until("playing from YouTube") { fromYouTube && player.isPlaying && player.currentPosition > 500L }
            player.seekToNextMediaItem()
            until("the next song") { player.currentMediaItemIndex == 1 && player.isPlaying }
            // Signed in to Tidal meanwhile.
            hostRests = false
            proxy.clearRemoteLosslessCache()
            player.seekToPreviousMediaItem()
            until("an error for $queued") { errors.isNotEmpty() }
            assertTrue(engine.canRecoverSource(errors.first()))
            player.prepare()
            until("in segments") { player.currentMediaItemIndex == 0 && player.isPlaying }
            assertTrue(player.isCurrentMediaItemSeekable)
            assertEquals(12_088L, player.duration)
            player.stop()
        }
    }

    @Test
    fun `a restored song that is whole on this phone needs nobody any more`() {
        asOneFile = true
        engine.initialize()
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { errors += error }
        })
        val address = kotlinx.coroutines.runBlocking { assertTrue(proxy.ensureReady()); proxy.getProxyUrl(songs[0]) }
        player.setMediaItem(MediaItem.Builder().setMediaId(songs[0]).setUri(address).build())
        player.prepare()
        player.play()
        until("all of it on the phone") { player.isPlaying && cache.isFullyCached(LosslessStreamCache.losslessKeyFor(songs[0])) }
        player.stop()
        // Much later: its address has lapsed, and nobody can be asked for another one.
        hostRests = true
        youTubeHasIt = false
        proxy.clearRemoteLosslessCache()
        asked.clear()
        lookups.clear()
        player.seekTo(0L)
        player.prepare()
        until("playing") { player.isPlaying && player.currentPosition > 500L }
        player.seekTo(2_000L)
        until("moving on") { player.isPlaying && player.currentPosition > 2_500L }
        assertTrue("$lookups $asked", lookups.isEmpty() && asked.isEmpty())
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `a network that drops out for a moment is no fault of the host`() {
        host = Host.DROPS_OUT
        play(songs[0])
        until("past the gap") { player.currentPosition > 5_000L && player.isPlaying }
        assertTrue(asked.toString(), dropouts.get() > 3 && !fromYouTube)
        assertTrue(!hostRests)
        assertTrue(errors.toString(), errors.isEmpty())
    }

    @Test
    fun `only silence ends the retries early, and only while there is a network`() {
        fun failed(cause: java.io.IOException, host: String = "a.audio.tidal.com") = HttpDataSource.HttpDataSourceException(
            cause, DataSpec(android.net.Uri.parse("https://$host/1.mp4")), PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            HttpDataSource.HttpDataSourceException.TYPE_OPEN,
        )
        val silence = failed(java.net.SocketTimeoutException())
        assertTrue(!StreamLoadErrorPolicy.isFinal(silence, 1) { true })
        assertTrue(StreamLoadErrorPolicy.isFinal(silence, 2) { true })
        assertTrue(!StreamLoadErrorPolicy.isFinal(silence, 9) { false })
        assertTrue(!StreamLoadErrorPolicy.isFinal(failed(UnknownHostException()), 9) { true })
        // The app's own proxy may be looking the song up.
        assertTrue(!StreamLoadErrorPolicy.isFinal(failed(java.net.SocketTimeoutException(), "127.0.0.1"), 9) { true })
        assertTrue(StreamLoadErrorPolicy.isFinal(StreamNotFoundException("none"), 1) { true })
    }

    @Test
    fun `what the app's own proxy says at the start of a song is the last word`() {
        fun answered(code: Int, position: Long, host: String = "127.0.0.1") = HttpDataSource.InvalidResponseCodeException(
            code, null, null, emptyMap(),
            DataSpec.Builder().setUri("http://$host:4711/spotify/1").setPosition(position).build(), ByteArray(0),
        )
        assertTrue(StreamLoadErrorPolicy.isFinal(answered(503, 0L), 1) { true })
        // In the middle there is music loaded ahead: time to ask again. And "bad gateway" is only the network.
        assertTrue(!StreamLoadErrorPolicy.isFinal(answered(503, 900_000L), 5) { true })
        assertTrue(!StreamLoadErrorPolicy.isFinal(answered(502, 0L), 3) { true })
        assertTrue(!StreamLoadErrorPolicy.isFinal(answered(503, 0L, "a.audio.tidal.com"), 1) { true })
        assertTrue(StreamLoadErrorPolicy.isFinal(answered(409, 900_000L), 1) { true })
        // A segment's host that says no to an address says the same again.
        assertTrue(StreamLoadErrorPolicy.isFinal(answered(403, 0L, "a.audio.tidal.com"), 1) { true })
        assertTrue(!StreamLoadErrorPolicy.isFinal(answered(403, 0L), 1) { true })
    }

    @Test
    fun `paused, nobody waits and nothing is given up`() {
        host = Host.SILENT
        play(songs[0])
        player.pause()
        val end = System.nanoTime() + 2_000_000_000L
        while (System.nanoTime() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(java.time.Duration.ofMillis(50))
            Thread.sleep(5)
        }
        assertTrue(asked.toString(), !fromYouTube)
    }

    private companion object {
        const val WARM_UP = "2DiWol3AO6WpXZgp0goxAV"
    }
}
