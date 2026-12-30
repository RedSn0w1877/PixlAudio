package com.theveloper.pixelplay.data.spotify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.data.brain.source.EphemeralTrackLookup
import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.lossless.LosslessResolutionOutcome
import com.theveloper.pixelplay.data.lossless.LosslessStreamResolver
import com.theveloper.pixelplay.data.lossless.LosslessTrackMetadata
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
import com.theveloper.pixelplay.data.youtube.YouTubeHttpClientFactory
import com.theveloper.pixelplay.data.youtube.auth.YouTubeAuthManager
import com.theveloper.pixelplay.data.youtube.newpipe.NewPipeDownloader
import com.theveloper.pixelplay.data.youtube.newpipe.NewPipeStreamResolver
import com.theveloper.pixelplay.data.youtube.pickBestAudio
import com.theveloper.pixelplay.data.youtube.piped.PipedStreamResolver
import com.theveloper.pixelplay.data.youtube.potoken.PixelPlayPoTokenProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Whole songs from the real YouTube through the real proxy, with an anonymous identity that YouTube cuts off after the
 * first MiB ([com.theveloper.pixelplay.data.youtube.AnonymousSessions]). Anonymous, public videos only. Off by default:
 * `PIXL_LIVE_FETCH=1 ./gradlew :app:testDebugUnitTest --tests "*YouTubeCutOffLiveCheck"`. Results also go to
 * `build/youtube-cutoff-live.txt`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class YouTubeCutOffLiveCheck {
    private val http = YouTubeHttpClientFactory.create()
    private val local = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()
    private val auth = mockk<YouTubeAuthManager>(relaxed = true) {
        every { cookie } returns null
        every { isSignedIn } returns MutableStateFlow(false)
        every { currentVisitorData() } returns ""
    }
    private val log = StringBuilder()

    private fun note(line: String) {
        println(line)
        log.appendLine(line)
    }

    private class Identity(val provider: PixelPlayPoTokenProvider, val innerTube: InnerTubeClient)

    private fun identity(): Identity {
        val provider = PixelPlayPoTokenProvider(ApplicationProvider.getApplicationContext<Application>(), http, NewPipeDownloader(http))
        return Identity(provider, InnerTubeClient(http, auth, provider))
    }

    /** HTTP status of a few bytes past the first MiB, or null when there is no such song. */
    private suspend fun statusPastTheCut(of: Identity, videoId: String): Int? {
        val url = of.innerTube.fetchPlayer(videoId, InnerTubeContexts.VISIONOS)?.formats?.filter { it.url != null }?.pickBestAudio()?.url ?: return null
        val request = Request.Builder().url(url).header("Range", "bytes=1100000-1100100")
            .header("User-Agent", InnerTubeContexts.VISIONOS.userAgent).build()
        return http.newCall(request).execute().use { it.code }
    }

    private fun proxy(identity: Identity): SpotifyStreamProxy {
        val dao = mockk<SpotifyDao>(relaxed = true) {
            coEvery { getSongBySpotifyId(any()) } returns null
            coEvery { getMatchedVideoId(any()) } answers { videos[firstArg()] }
        }
        val prefs = mockk<UserPreferencesRepository> { every { audioQualityFlow } returns flowOf(AudioQuality.PRO) }
        return SpotifyStreamProxy(
            okHttpClient = http,
            spotifyDao = dao,
            trackMatcher = mockk(relaxed = true),
            streamResolver = ChainedYouTubeStreamResolver(
                identity.innerTube,
                mockk<SignatureCipherSolver> { coEvery { applyNTransform(any()) } answers { firstArg() } },
                mockk(relaxed = true), auth, prefs, mockk<StreamRemoteFlags> { every { current() } returns null },
            ),
            newPipeStreamResolver = mockk<NewPipeStreamResolver>(relaxed = true) { coEvery { resolve(any()) } returns null },
            pipedStreamResolver = mockk<PipedStreamResolver>(relaxed = true) {
                every { trustedHosts } returns emptySet()
                coEvery { resolve(any()) } returns null
            },
            userPreferencesRepository = prefs,
            ephemeralTracks = mockk<EphemeralTrackLookup> {
                coEvery { videoIdFor(any()) } returns null
                coEvery { trackFor(any()) } returns null
            },
            songIsrcResolver = SongIsrcResolver(dao),
            losslessStreamResolver = object : LosslessStreamResolver {
                override val id = "none"
                override suspend fun resolve(track: LosslessTrackMetadata) = LosslessResolutionOutcome.NotFound
            },
            losslessStreamCache = mockk<LosslessStreamCache>(relaxed = true),
        )
    }

    private class Song(val bytes: Int, val sha: String, val ms: Long, val longestGapMs: Long)

    /** Reads a song to its end, as the player does (no Range), or as an offline copy. */
    private fun read(url: String, download: Boolean): Song {
        val request = Request.Builder().url(url).apply { if (download) header(PROXY_PURPOSE_HEADER, PROXY_PURPOSE_DOWNLOAD) }.build()
        val started = System.nanoTime()
        return local.newCall(request).execute().use { response ->
            assertEquals(200, response.code)
            val digest = MessageDigest.getInstance("SHA-256")
            var total = 0
            var gap = 0L
            var last = System.nanoTime()
            val buffer = ByteArray(16 * 1024)
            response.body.byteStream().use { input ->
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                    total += n
                    gap = maxOf(gap, System.nanoTime() - last)
                    last = System.nanoTime()
                }
            }
            assertEquals(response.header("Content-Length")?.toInt(), total)
            Song(total, digest.digest().joinToString("") { "%02x".format(it) }, (last - started) / 1_000_000L, gap / 1_000_000L)
        }
    }

    @Test
    fun `whole songs, also with a session that YouTube cuts off`() {
        assumeTrue(System.getenv("PIXL_LIVE_FETCH") == "1")
        runBlocking(Dispatchers.IO) { run() }
    }

    private suspend fun run() {
        val probe = videos.values.first()
        var cut: Identity? = null
        var whole: Identity? = null
        var tried = 0
        // None of the first five gets an answer: YouTube turns this address away altogether, as it does with many VPNs.
        while ((cut == null || whole == null) && tried < (if (cut == null && whole == null) 5 else 30)) {
            tried++
            val one = identity()
            when (statusPastTheCut(one, probe)) {
                403 -> cut = cut ?: one
                206 -> whole = whole ?: one
            }
        }
        note("$tried identities asked for; one that is cut off: ${if (cut != null) "yes" else "none found"}")
        assumeTrue("YouTube gives this address nothing at all; try from another network", cut != null || whole != null)
        assertNotNull(whole)
        assumeTrue("no cut-off identity turned up", cut != null)

        val good = proxy(whole!!).also { assertTrue(it.ensureReady()) }
        val bad = proxy(cut!!).also { assertTrue(it.ensureReady()) }
        try {
            for ((id, video) in videos) {
                val expected = read(good.getProxyUrl(id), download = false)
                val before = cut.provider.anonymousSession()!!.number
                val played = read(bad.getProxyUrl(id), download = false)
                val after = cut.provider.anonymousSession()!!.number
                note("$video: ${played.bytes} bytes in ${played.ms} ms, longest pause ${played.longestGapMs} ms, identity $before -> $after, same file: ${played.sha == expected.sha}")
                assertEquals(expected.bytes, played.bytes)
                assertEquals(expected.sha, played.sha)
            }
            // An offline copy that starts out with a cut-off identity of its own.
            val another = generateSequence { identity() }.take(30).firstOrNull { statusPastTheCut(it, probe) == 403 }
            if (another != null) {
                val copies = proxy(another).also { assertTrue(it.ensureReady()) }
                try {
                    val id = videos.keys.first()
                    val copy = read(copies.getProxyUrl(id), download = true)
                    note("offline copy: ${copy.bytes} bytes in ${copy.ms} ms, same file: ${copy.sha == read(good.getProxyUrl(id), false).sha}")
                    assertEquals(read(good.getProxyUrl(id), false).sha, copy.sha)
                } finally {
                    copies.stop()
                }
            } else {
                note("offline copy: no second cut-off identity turned up")
            }
        } finally {
            good.stop()
            bad.stop()
            File("build/youtube-cutoff-live.txt").apply { parentFile?.mkdirs() }.writeText(log.toString())
        }
    }

    private companion object {
        /** The songs that broke off on the phone on 23 December 2026, under made-up Spotify ids. */
        val videos = linkedMapOf(
            "0000000000000000000001" to "ZkJHEUKtvXI",
            "0000000000000000000002" to "hTDTjWCQFkc",
            "0000000000000000000003" to "XZp-OwVoLHU",
        )
    }
}
