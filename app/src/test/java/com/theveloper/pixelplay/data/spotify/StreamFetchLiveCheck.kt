package com.theveloper.pixelplay.data.spotify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.data.brain.source.EphemeralTrackLookup
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.database.SpotifySongEntity
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACClient
import com.theveloper.pixelplay.data.spotiflac.toSpotiFLACQuery
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_DOWNLOAD
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_HEADER
import com.theveloper.pixelplay.data.youtube.ChainedYouTubeStreamResolver
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.InnerTubeContexts
import com.theveloper.pixelplay.data.youtube.SignatureCipherSolver
import com.theveloper.pixelplay.data.youtube.StreamRemoteFlags
import com.theveloper.pixelplay.data.youtube.StreamUrlValidator
import com.theveloper.pixelplay.data.youtube.TrackMatcher
import com.theveloper.pixelplay.data.youtube.YouTubeHttpClientFactory
import com.theveloper.pixelplay.data.youtube.auth.YouTubeAuthManager
import com.theveloper.pixelplay.data.youtube.newpipe.NewPipeDownloader
import com.theveloper.pixelplay.data.youtube.newpipe.NewPipeStreamResolver
import com.theveloper.pixelplay.data.youtube.piped.PipedStreamResolver
import com.theveloper.pixelplay.data.youtube.potoken.PixelPlayPoTokenProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Tap → first audio and song downloads, measured live from a PC against the real services, through
 * the real [SpotifyStreamProxy] (its Ktor server, URL cache, FLAC-first order, matcher, InnerTube
 * clients, SpotiFLAC client) with only the database, the settings and the fallback resolvers faked.
 * Anonymous: no cookie, no account, only public song titles leave the machine (Deezer for the ISRC,
 * YouTube Music, Monochrome). Off by default; run with
 * `PIXL_LIVE_FETCH=1 ./gradlew :app:testDebugUnitTest --tests "*StreamFetchLiveCheck"`.
 * Results go to stdout and to `build/stream-fetch-live.txt` (handoff/2026-12-09-fetch-speed.md).
 *
 * "first byte" / "64 KiB" are what ExoPlayer would see from the proxy: the first body byte, and the
 * first 64 KiB (a few seconds of audio, so about when playback can begin).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StreamFetchLiveCheck {

    private data class Track(val title: String, val artist: String)

    private val tracks = listOf(
        Track("Blinding Lights", "The Weeknd"),
        Track("Espresso", "Sabrina Carpenter"),
        Track("BIRDS OF A FEATHER", "Billie Eilish"),
        Track("Anti-Hero", "Taylor Swift"),
        Track("Levitating", "Dua Lipa"),
        Track("Shape of You", "Ed Sheeran"),
        Track("Bohemian Rhapsody", "Queen"),
        Track("Uptown Funk", "Mark Ronson"),
        Track("HUMBLE.", "Kendrick Lamar"),
        Track("Rolling in the Deep", "Adele"),
    )

    private val samples = linkedMapOf<String, MutableList<Long>>()
    private val log = StringBuilder()

    private fun note(line: String) {
        println(line)
        log.appendLine(line)
    }

    private fun record(metric: String, ms: Long?) {
        if (ms != null) samples.getOrPut(metric) { mutableListOf() } += ms
    }

    private inline fun <T> timed(block: () -> T): Pair<T, Long> {
        val start = System.nanoTime()
        val value = block()
        return value to (System.nanoTime() - start) / 1_000_000L
    }

    private val local = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()

    /** First body byte and first 64 KiB of a proxy GET, as ExoPlayer would read it (no Range header). */
    private fun tap(url: String): Pair<Long?, Long?> {
        val start = System.nanoTime()
        return try {
            local.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.code !in 200..299) return null to null
                val source = response.body.source()
                val buffer = ByteArray(16 * 1024)
                var read = 0
                var first: Long? = null
                val stream = source.inputStream()
                while (read < 64 * 1024) {
                    val n = stream.read(buffer)
                    if (n < 0) break
                    if (first == null) first = (System.nanoTime() - start) / 1_000_000L
                    read += n
                }
                first to if (read >= 64 * 1024) (System.nanoTime() - start) / 1_000_000L else null
            }
        } catch (e: Exception) {
            println("tap failed: $e")
            null to null
        }
    }

    /** A whole-song download through the proxy, as the offline download worker does it. */
    private fun download(url: String): Pair<Long, Long>? {
        val start = System.nanoTime()
        return try {
            local.newCall(Request.Builder().url(url).header(PROXY_PURPOSE_HEADER, PROXY_PURPOSE_DOWNLOAD).build())
                .execute().use { response ->
                    if (response.code != 200) return null
                    var total = 0L
                    val buffer = ByteArray(64 * 1024)
                    response.body.byteStream().use { input ->
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            total += n
                        }
                    }
                    total to (System.nanoTime() - start) / 1_000_000L
                }
        } catch (e: Exception) {
            println("download failed: $e")
            null
        }
    }

    private var lastStatus = 0

    /** Upstream time to first byte of a byte range (the CDN alone, no proxy); [lastStatus] keeps the HTTP code. */
    private fun ttfb(client: OkHttpClient, url: String, headers: Map<String, String>, range: String): Long? = try {
        val builder = Request.Builder().url(url).header("Range", range)
        headers.forEach { (k, v) -> builder.header(k, v) }
        val start = System.nanoTime()
        client.newCall(builder.build()).execute().use { response ->
            lastStatus = response.code
            if (response.code !in 200..299) null else {
                response.body.source().require(1)
                (System.nanoTime() - start) / 1_000_000L
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun songFor(index: Int, track: Track, http: OkHttpClient): SpotifySongEntity? {
        // Deezer only for the ISRC and duration Spotify would have given us (not timed).
        val q = URLEncoder.encode("artist:\"${track.artist}\" track:\"${track.title}\"", "UTF-8")
        val search = http.newCall(Request.Builder().url("https://api.deezer.com/search?q=$q&limit=1").build())
            .execute().use { JSONObject(it.body.string()) }
        val hit = search.optJSONArray("data")?.optJSONObject(0) ?: return null
        val detail = http.newCall(Request.Builder().url("https://api.deezer.com/track/${hit.getLong("id")}").build())
            .execute().use { JSONObject(it.body.string()) }
        val spotifyId = ("Live" + index.toString().padStart(2, '0') + "x".repeat(22)).take(22)
        return SpotifySongEntity(
            id = "live_$spotifyId",
            spotifyId = spotifyId,
            playlistId = "live",
            title = track.title,
            artist = track.artist,
            album = hit.optJSONObject("album")?.optString("title").orEmpty(),
            albumId = null,
            durationMs = hit.optLong("duration") * 1000L,
            albumArtUrl = null,
            isrc = detail.optString("isrc").ifBlank { null },
            dateAdded = 0L
        )
    }

    @Test
    fun `tap to first audio and downloads, ten songs`() {
        assumeTrue(System.getenv("PIXL_LIVE_FETCH") == "1")
        runBlocking(Dispatchers.IO) { run() }
    }

    private suspend fun run() {
        val http = YouTubeHttpClientFactory.create()
        val context = ApplicationProvider.getApplicationContext<Application>()
        val auth = mockk<YouTubeAuthManager>(relaxed = true) {
            every { cookie } returns null
            every { isSignedIn } returns MutableStateFlow(false)
            every { currentVisitorData() } returns ""
        }
        val poTokens = PixelPlayPoTokenProvider(context, http, NewPipeDownloader(http))
        val innerTube = InnerTubeClient(http, auth, poTokens)
        val matcher = TrackMatcher(innerTube)
        // VISIONOS answers with direct URLs; base.js (a WebView) isn't available on a PC.
        val cipher = mockk<SignatureCipherSolver> { coEvery { applyNTransform(any()) } answers { firstArg() } }
        val remoteFlags = mockk<StreamRemoteFlags> { every { current() } returns null }
        fun prefs(quality: AudioQuality) = mockk<UserPreferencesRepository> {
            every { audioQualityFlow } returns flowOf(quality)
        }
        fun chained(client: InnerTubeClient, quality: AudioQuality) = ChainedYouTubeStreamResolver(
            client, cipher, mockk<StreamUrlValidator>(relaxed = true), auth, prefs(quality), remoteFlags
        )

        val songs = ConcurrentHashMap<String, SpotifySongEntity>()
        val matched = ConcurrentHashMap<String, String>()
        val dao = mockk<SpotifyDao>(relaxed = true) {
            coEvery { getSongBySpotifyId(any()) } answers { songs[firstArg()] }
            coEvery { getMatchedVideoId(any()) } answers { matched[firstArg()] }
            coEvery { updateAutomaticMatch(any(), any(), any(), any(), any()) } answers {
                val v = secondArg<String?>()
                if (v != null) matched.putIfAbsent(firstArg(), v)
            }
            coEvery { updateMatch(any(), any(), any(), any()) } answers {
                val v = secondArg<String?>()
                if (v != null) matched[firstArg()] = v
            }
        }
        val ephemeral = mockk<EphemeralTrackLookup> { coEvery { videoIdFor(any()) } returns null }
        val newPipe = mockk<NewPipeStreamResolver>(relaxed = true) { coEvery { resolve(any()) } returns null }
        val piped = mockk<PipedStreamResolver>(relaxed = true) {
            every { trustedHosts } returns emptySet()
            coEvery { resolve(any()) } returns null
        }
        val isrcResolver = com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver(dao)
        val onDeviceResolver = com.theveloper.pixelplay.data.lossless.KtorOnDeviceLosslessResolver(http)
        val losslessStreamCache = mockk<com.theveloper.pixelplay.data.cache.LosslessStreamCache>(relaxed = true)
        fun proxy(quality: AudioQuality) = SpotifyStreamProxy(
            http, dao, matcher, chained(innerTube, quality), newPipe, piped, prefs(quality), ephemeral,
            isrcResolver, onDeviceResolver, losslessStreamCache
        ).also { check(runBlocking { it.ensureReady(10_000L) }) }

        note("# Stream fetch live check, ${java.time.LocalDate.now()}")
        val (visitor, visitorMs) = timed { poTokens.anonymousVisitorData() }
        note("visitorData (once per process, on the first tap's path): ${visitorMs} ms, ${if (visitor != null) "ok" else "FAILED"}")
        record("visitor_data (first tap only)", visitorMs)

        val entities = tracks.mapIndexedNotNull { i, t -> songFor(i, t, http) }
        entities.forEach { songs[it.spotifyId] = it }
        note("${entities.size} songs, ${entities.count { it.isrc != null }} with an ISRC")

        val pro = proxy(AudioQuality.PRO)
        val high = proxy(AudioQuality.HIGH)
        try {
            for (song in entities) {
                val id = song.spotifyId
                // 1. A tap on a song nobody matched yet, on the default tier (Pro: FLAC first).
                val (coldFirst, cold64) = tap(pro.getProxyUrl(id))
                val coldSource = pro.cachedContentType(id)
                record("tap_pro_unmatched first_byte", coldFirst)
                record("tap_pro_unmatched 64k", cold64)
                if (coldSource == "audio/flac") record("tap_pro flac_served 64k", cold64)
                else record("tap_pro youtube_served 64k", cold64)

                // 2. The steps, one by one.
                val (match, matchMs) = timed { matcher.findMatchFanOut(song) }
                record("step match (fan-out)", matchMs)
                val videoId = match?.videoId ?: matched[id]
                val yt = chained(innerTube, AudioQuality.HIGH)
                val (resolved, resolveMs) = timed { videoId?.let { yt.resolveStream(it, validate = false) } }
                if (resolved != null) record("step resolve (InnerTube player, warm conn)", resolveMs)
                val ytTtfb = resolved?.let {
                    ttfb(http, it.url, InnerTubeContexts.streamHeaders(it.userAgent), "bytes=0-65535")
                }
                record("step googlevideo ttfb", ytTtfb)
                val coldClient = InnerTubeClient(YouTubeHttpClientFactory.create(), auth, poTokens)
                val (coldResolved, coldResolveMs) = timed {
                    videoId?.let { chained(coldClient, AudioQuality.HIGH).resolveStream(it, validate = false) }
                }
                if (coldResolved != null) record("step resolve (cold conn: DNS+TLS)", coldResolveMs)
                val (flac, flacMs) = timed { SpotiFLACClient(http).resolve(song.toSpotiFLACQuery()) }
                record(if (flac != null) "step flac lookup (found)" else "step flac lookup (miss)", flacMs)
                val flacTtfb = flac?.let { ttfb(http, it.url, mapOf("User-Agent" to it.userAgent), "bytes=0-63") }
                val flacStatus = if (flac != null) lastStatus else null
                record("step monochrome ttfb", flacTtfb)

                // 3. A tap on the now-matched song on a capped tier (YouTube only), new URL cache.
                val (ytFirst, yt64) = tap(high.getProxyUrl(id))
                record("tap_high_matched first_byte", ytFirst)
                record("tap_high_matched 64k", yt64)

                note(
                    "${song.title} / ${song.artist}: pro tap ${coldFirst}/${cold64} ms (${coldSource}), " +
                        "match ${matchMs}, resolve ${resolveMs} (${resolved?.strategyName}), cold-conn resolve ${coldResolveMs}, " +
                        "googlevideo ttfb ${ytTtfb}, flac ${if (flac != null) "found" else "miss"} ${flacMs}, monochrome ttfb ${flacTtfb} (HTTP ${flacStatus}), " +
                        "high tap ${ytFirst}/${yt64}"
                )
            }

            // 4. Downloads, as the offline worker fetches them (whole file through the proxy).
            for (song in entities.take(5)) {
                val result = download(high.getProxyUrl(song.spotifyId)) ?: continue
                record("download youtube (ms)", result.second)
                record("download youtube (KB/s)", result.first / maxOf(1L, result.second))
                note("download youtube ${song.title}: ${result.first / 1024} KiB in ${result.second} ms")
            }
            for (song in entities.take(3)) {
                if (pro.cachedContentType(song.spotifyId) != "audio/flac") continue
                val result = download(pro.getProxyUrl(song.spotifyId)) ?: continue
                record("download flac (ms)", result.second)
                record("download flac (KB/s)", result.first / maxOf(1L, result.second))
                note("download flac ${song.title}: ${result.first / 1024} KiB in ${result.second} ms")
            }
        } finally {
            pro.stop()
            high.stop()
        }

        note("")
        note(String.format("%-46s %5s %8s %8s %8s", "metric", "n", "median", "p90", "max"))
        for ((metric, values) in samples) {
            val sorted = values.sorted()
            fun pct(p: Double) = sorted[((sorted.size - 1) * p).toInt().coerceIn(0, sorted.size - 1)]
            note(String.format("%-46s %5d %8d %8d %8d", metric, sorted.size, pct(0.5), pct(0.9), sorted.last()))
        }
        File("build").mkdirs()
        File("build/stream-fetch-live.txt").writeText(log.toString())
    }
}
