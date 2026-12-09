package com.theveloper.pixelplay.data.spotify

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.data.brain.source.EphemeralTrackLookup
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.database.SpotifySongEntity
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACClient
import com.theveloper.pixelplay.data.youtube.ChainedYouTubeStreamResolver
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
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
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Playback reliability, measured live (handoff/2026-12-09-playback-reliability.md): ~30 songs played through the real
 * [SpotifyStreamProxy] as ExoPlayer reads them, counting how many fail, and why. Same set-up as [StreamFetchLiveCheck]
 * (anonymous, only public song titles leave the machine; database, settings and the Piped/NewPipe fallbacks faked).
 *
 * Three passes:
 *  1. clean: every song from a cold cache on the default tier (Pro): the whole file without a Range header (the
 *     ~47-53 s truncation of PoToken clients shows up as a short body), then a seek to the middle (64 KiB);
 *  2. stale identity: the process's cached visitorData replaced by one YouTube no longer accepts (the "every song fails
 *     until the app restarts" state), ten songs on a fresh proxy;
 *  3. lapsed URL: ten songs whose cached stream URL is made to fail (its signature broken), as a URL that expired or was
 *     bound to the previous network would.
 *
 * Off by default: `PIXL_LIVE_FETCH=1 ./gradlew :app:testDebugUnitTest --tests "*StreamReliabilityLiveCheck"`.
 * Results go to stdout and `build/stream-reliability-live.txt`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class StreamReliabilityLiveCheck {

    private data class Track(val title: String, val artist: String)

    // Famous and less famous, several languages and decades, a few long ones: what a real library holds.
    private val tracks = listOf(
        Track("Blinding Lights", "The Weeknd"),
        Track("Espresso", "Sabrina Carpenter"),
        Track("BIRDS OF A FEATHER", "Billie Eilish"),
        Track("Bohemian Rhapsody", "Queen"),
        Track("HUMBLE.", "Kendrick Lamar"),
        Track("Rolling in the Deep", "Adele"),
        Track("Dakiti", "Bad Bunny"),
        Track("Dynamite", "BTS"),
        Track("Despacito", "Luis Fonsi"),
        Track("Take On Me", "a-ha"),
        Track("Hotel California", "Eagles"),
        Track("Smells Like Teen Spirit", "Nirvana"),
        Track("Clair de Lune", "Claude Debussy"),
        Track("Strobe", "deadmau5"),
        Track("Nights", "Frank Ocean"),
        Track("Redbone", "Childish Gambino"),
        Track("Pink + White", "Frank Ocean"),
        Track("Motion Sickness", "Phoebe Bridgers"),
        Track("Kill Bill", "SZA"),
        Track("As It Was", "Harry Styles"),
        Track("Cruel Summer", "Taylor Swift"),
        Track("Ella Baila Sola", "Eslabon Armado"),
        Track("Calm Down", "Rema"),
        Track("Paint The Town Red", "Doja Cat"),
        Track("Stairway to Heaven", "Led Zeppelin"),
        Track("One More Time", "Daft Punk"),
        Track("Lose Yourself", "Eminem"),
        Track("Halo", "Beyonce"),
        Track("Sweater Weather", "The Neighbourhood"),
        Track("Seven Nation Army", "The White Stripes"),
    )

    private val log = StringBuilder()

    private fun note(line: String) {
        println(line)
        log.appendLine(line)
    }

    private val local = OkHttpClient.Builder().readTimeout(90, TimeUnit.SECONDS).build()

    /** What happened to one play, as the player would see it. "ok" or the failure class. */
    private data class Outcome(val result: String, val ms: Long, val bytes: Long = 0, val source: String? = null)

    /** The whole file, no Range header, like ExoPlayer's first open; a short body is a failure (truncated stream). */
    private fun playWhole(url: String): Outcome {
        val start = System.nanoTime()
        fun ms() = (System.nanoTime() - start) / 1_000_000L
        return try {
            local.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.code !in 200..299) return Outcome("http ${response.code}", ms())
                val advertised = response.body.contentLength()
                var total = 0L
                val buffer = ByteArray(64 * 1024)
                response.body.byteStream().use { input ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                    }
                }
                when {
                    total < 256 * 1024 -> Outcome("tiny body ($total B)", ms(), total)
                    advertised > 0 && total != advertised -> Outcome("short body ${total * 100 / advertised}%", ms(), total)
                    else -> Outcome("ok", ms(), total)
                }
            }
        } catch (e: Exception) {
            Outcome("exception ${e.javaClass.simpleName}", ms())
        }
    }

    /** The first 64 KiB from [fromByte] on (a seek, or a tap when 0). */
    private fun read64k(url: String, fromByte: Long = 0L): Outcome {
        val start = System.nanoTime()
        fun ms() = (System.nanoTime() - start) / 1_000_000L
        return try {
            val request = Request.Builder().url(url).apply { if (fromByte > 0) header("Range", "bytes=$fromByte-") }.build()
            local.newCall(request).execute().use { response ->
                if (response.code !in 200..299) return Outcome("http ${response.code}", ms())
                val input = response.body.byteStream()
                val buffer = ByteArray(16 * 1024)
                var read = 0L
                while (read < 64 * 1024) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    read += n
                }
                if (read < 64 * 1024) Outcome("short ($read B)", ms(), read) else Outcome("ok", ms(), read)
            }
        } catch (e: Exception) {
            Outcome("exception ${e.javaClass.simpleName}", ms())
        }
    }

    private fun songFor(index: Int, track: Track, http: OkHttpClient): SpotifySongEntity? = try {
        // Deezer only for the ISRC and the duration Spotify would have given us.
        val q = URLEncoder.encode("artist:\"${track.artist}\" track:\"${track.title}\"", "UTF-8")
        val search = http.newCall(Request.Builder().url("https://api.deezer.com/search?q=$q&limit=1").build())
            .execute().use { JSONObject(it.body.string()) }
        val hit = search.optJSONArray("data")?.optJSONObject(0)
        val isrc = hit?.let {
            http.newCall(Request.Builder().url("https://api.deezer.com/track/${it.getLong("id")}").build())
                .execute().use { r -> JSONObject(r.body.string()).optString("isrc").ifBlank { null } }
        }
        val spotifyId = ("Rel" + index.toString().padStart(2, '0') + "x".repeat(22)).take(22)
        SpotifySongEntity(
            id = "live_$spotifyId",
            spotifyId = spotifyId,
            playlistId = "live",
            title = track.title,
            artist = track.artist,
            album = hit?.optJSONObject("album")?.optString("title").orEmpty(),
            albumId = null,
            durationMs = (hit?.optLong("duration") ?: 0L) * 1000L,
            albumArtUrl = null,
            isrc = isrc,
            dateAdded = 0L
        )
    } catch (e: Exception) {
        null
    }

    @Test
    fun `thirty songs, played end to end, plus a stale identity and lapsed urls`() {
        assumeTrue(System.getenv("PIXL_LIVE_FETCH") == "1")
        runBlocking(Dispatchers.IO) { run() }
    }

    private fun setField(target: Any, name: String, value: Any?) {
        var type: Class<*>? = target.javaClass
        while (type != null) {
            val field = type.declaredFields.firstOrNull { it.name == name }
            if (field != null) {
                field.isAccessible = true
                field.set(target, value)
                return
            }
            type = type.superclass
        }
        error("no field $name")
    }

    private fun getField(target: Any, name: String): Any? {
        var type: Class<*>? = target.javaClass
        while (type != null) {
            val field = type.declaredFields.firstOrNull { it.name == name }
            if (field != null) {
                field.isAccessible = true
                return field.get(target)
            }
            type = type.superclass
        }
        error("no field $name")
    }

    /** Breaks the signature of the URL [proxy] holds for [id], as a lapsed or network-bound URL would fail. */
    @Suppress("UNCHECKED_CAST")
    private fun poisonCachedUrl(proxy: SpotifyStreamProxy, id: String): Boolean {
        val cache = getField(proxy, "urlCache") ?: return false
        val entries = getField(cache, "entries") as ConcurrentHashMap<Any, Any>
        val entry = entries[id] ?: return false
        val url = getField(entry, "url") as String
        // A signed parameter changed: googlevideo refuses the URL (403), as it does a lapsed one.
        val broken = url.replace(Regex("([?&]expire=)(\\d+)")) { m -> m.groupValues[1] + (m.groupValues[2].toLong() - 7_200L) }
            .replace(Regex("([?&](sig|lsig)=)([^&]{6})"), "$1AAAAAA")
        if (broken == url) return false
        setField(entry, "url", broken)
        return true
    }

    private fun summary(name: String, outcomes: List<Outcome>) {
        val failed = outcomes.filter { it.result != "ok" }
        val byReason = failed.groupingBy { it.result }.eachCount()
        val times = outcomes.filter { it.result == "ok" }.map { it.ms }.sorted()
        val median = times.getOrNull(times.size / 2)
        note("== $name: ${failed.size} of ${outcomes.size} failed (${if (outcomes.isEmpty()) 0 else failed.size * 100 / outcomes.size} %), median ok ${median} ms; $byReason")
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
        val cipher = mockk<SignatureCipherSolver> { coEvery { applyNTransform(any()) } answers { firstArg() } }
        val remoteFlags = mockk<StreamRemoteFlags> { every { current() } returns null }
        fun prefs(quality: AudioQuality) = mockk<UserPreferencesRepository> {
            every { audioQualityFlow } returns flowOf(quality)
        }
        fun chained(quality: AudioQuality) = ChainedYouTubeStreamResolver(
            innerTube, cipher, mockk<StreamUrlValidator>(relaxed = true), auth, prefs(quality), remoteFlags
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
        var lastChain: ChainedYouTubeStreamResolver? = null
        fun proxy(quality: AudioQuality) = SpotifyStreamProxy(
            http, dao, matcher, chained(quality).also { lastChain = it }, newPipe, piped, SpotiFLACClient(http), prefs(quality), ephemeral
        ).also { check(runBlocking { it.ensureReady(10_000L) }) }

        note("# Stream reliability live check, ${java.time.LocalDate.now()}")
        val entities = tracks.mapIndexedNotNull { i, t -> songFor(i, t, http) }
        entities.forEach { songs[it.spotifyId] = it }
        note("${entities.size} songs")

        // 1. Clean: whole file + a seek to the middle, default tier.
        val pro = proxy(AudioQuality.PRO)
        val whole = ArrayList<Outcome>()
        val seeks = ArrayList<Outcome>()
        try {
            for (song in entities) {
                val url = pro.getProxyUrl(song.spotifyId)
                val played = playWhole(url).copy(source = pro.cachedContentType(song.spotifyId))
                whole += played
                val seek = if (played.bytes > 0) read64k(url, played.bytes / 2) else Outcome("no file to seek in", 0)
                seeks += seek
                if (played.result != "ok") note("  matched ${matched[song.spotifyId] != null}; clients: ${lastChain?.lastAttempts?.joinToString(" | ")}")
                note("${song.title} / ${song.artist}: whole ${played.result} ${played.bytes / 1024} KiB ${played.ms} ms (${played.source}), seek ${seek.result} ${seek.ms} ms")
            }
        } finally {
            pro.stop()
        }
        summary("clean, whole song (Pro)", whole)
        summary("clean, seek to the middle", seeks)

        // 2. Stale identity: what a process whose visitorData YouTube stopped accepting sees.
        val fresh = poTokens.anonymousVisitorData()
        val stale = fresh?.let { v -> v.substring(0, v.length / 2) + "A".repeat(v.length - v.length / 2) } ?: "CgtBQUFBQUFBQUFBQSiAgICAgA%3D%3D"
        setField(poTokens, "cachedAnonymousVisitorData", stale)
        val staleProxy = proxy(AudioQuality.HIGH)
        val staleTaps = ArrayList<Outcome>()
        try {
            for (song in entities.take(10)) {
                val tap = read64k(staleProxy.getProxyUrl(song.spotifyId))
                staleTaps += tap
                note("stale identity ${song.title}: ${tap.result} ${tap.ms} ms")
                if (staleTaps.size == 1) note("  clients: ${lastChain?.lastAttempts?.joinToString(" | ")}")
            }
        } finally {
            staleProxy.stop()
        }
        summary("stale visitorData, tap (High)", staleTaps)
        setField(poTokens, "cachedAnonymousVisitorData", fresh)

        // 3. Lapsed URL: warm the cache, break the cached URL, tap again.
        val lapseProxy = proxy(AudioQuality.HIGH)
        val lapsed = ArrayList<Outcome>()
        try {
            for (song in entities.drop(10).take(10)) {
                val url = lapseProxy.getProxyUrl(song.spotifyId)
                val warm = read64k(url)
                if (warm.result != "ok" || !poisonCachedUrl(lapseProxy, song.spotifyId)) {
                    note("lapsed URL ${song.title}: skipped (warm ${warm.result})")
                    continue
                }
                val tap = read64k(url)
                lapsed += tap
                note("lapsed URL ${song.title}: ${tap.result} ${tap.ms} ms")
            }
        } finally {
            lapseProxy.stop()
        }
        summary("lapsed URL, tap (High)", lapsed)

        File("build").mkdirs()
        File("build/stream-reliability-live.txt").writeText(log.toString())
    }
}
