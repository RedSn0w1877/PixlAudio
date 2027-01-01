package com.theveloper.pixelplay.data.spotify

import kotlinx.coroutines.async
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CoroutineScope
import java.util.concurrent.atomic.AtomicBoolean
import android.os.SystemClock
import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.diagnostics.StreamStartTimings
import com.theveloper.pixelplay.data.database.SpotifyMatchState
import com.theveloper.pixelplay.data.database.SpotifySongEntity
import com.theveloper.pixelplay.data.lossless.ConfigurableLosslessStreamResolver
import com.theveloper.pixelplay.data.lossless.LosslessResolutionMode
import com.theveloper.pixelplay.data.lossless.LosslessResolutionOutcome
import com.theveloper.pixelplay.data.lossless.LosslessStreamResolver
import com.theveloper.pixelplay.data.lossless.LosslessTrackMetadata
import com.theveloper.pixelplay.data.lossless.ResolvedLosslessAudio
import com.theveloper.pixelplay.data.lossless.SegmentedStreams
import com.theveloper.pixelplay.data.lossless.toLosslessTrackMetadata
import com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver
import com.theveloper.pixelplay.data.preferences.AudioQuality
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.spotiflac.AudioFileFacts
import com.theveloper.pixelplay.data.youtube.TrackMatch
import com.theveloper.pixelplay.data.youtube.TrackMatcher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACClient
import com.theveloper.pixelplay.data.stream.CloudStreamProxy
import com.theveloper.pixelplay.data.stream.CloudStreamSecurity
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_HEADER
import com.theveloper.pixelplay.data.stream.PROXY_PURPOSE_PARTY
import com.theveloper.pixelplay.data.stream.PreferredSourceRace
import com.theveloper.pixelplay.data.stream.StreamItag
import com.theveloper.pixelplay.data.stream.SameFile
import com.theveloper.pixelplay.data.stream.WarmUpKey
import com.theveloper.pixelplay.data.youtube.ChainedYouTubeStreamResolver
import com.theveloper.pixelplay.data.youtube.awaitYouTubeResponse
import com.theveloper.pixelplay.data.youtube.newpipe.NewPipeStreamResolver
import com.theveloper.pixelplay.data.youtube.piped.PipedStreamResolver
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.ApplicationCall
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.response.respondText
import io.ktor.server.routing.Routing
import io.ktor.server.routing.get
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The stream [SpotifyStreamProxy] serves for a song: the YouTube video its URL was resolved for, the stream's itag, and
 * its length in bytes (the URL's `clen`; null when the URL doesn't say). A file of exactly that length fetched from the
 * proxy is that stream, byte for byte. [isSpotiFLAC]: the song's SpotiFLAC file instead of the video's audio (no itag;
 * its length is known once the proxy served it).
 */
data class StreamSource(
    val videoId: String,
    val itag: Int?,
    val contentLength: Long?,
    val isSpotiFLAC: Boolean = false
)

/**
 * The video already known for [id], without searching: the library row first (a saved or hand-matched
 * track always wins), then a track the music brain plays from outside the library, which has no
 * `spotify_songs` row at all (docs/brain-spec.md, 7.2).
 */
internal suspend fun storedVideoIdFor(
    id: String,
    spotifyDao: SpotifyDao,
    ephemeralTracks: com.theveloper.pixelplay.data.brain.source.EphemeralTrackLookup,
): String? = spotifyDao.getMatchedVideoId(id)?.takeIf { it.isNotBlank() } ?: ephemeralTracks.videoIdFor(id)

/** What [TrackMatcher] has to know about it. Never stored. */
internal fun com.theveloper.pixelplay.data.brain.source.OutsideTrack.asSong(id: String) = SpotifySongEntity(
    id = id,
    spotifyId = id,
    playlistId = "",
    title = title,
    artist = artist,
    album = album.orEmpty(),
    albumId = null,
    durationMs = durationMs,
    albumArtUrl = null,
    isrc = null,
    dateAdded = 0L,
    matchState = SpotifyMatchState.PENDING,
)

/**
 * Proxy HTTP local que sirve el audio de una pista de Spotify.
 *
 * ExoPlayer recibe siempre `spotify://<trackId>`, nunca la URL real de YouTube. Eso deja
 * el emparejamiento como un detalle interno: si una pista se vuelve a emparejar con otro
 * vídeo, solo cambia una columna de la base de datos — la cola, las playlists y los
 * favoritos siguen apuntando al mismo sitio.
 *
 * Las URLs de `googlevideo.com` caducan (van ligadas a la IP y a un plazo de unas 6 horas),
 * así que la caché es más corta que eso.
 */
@Singleton
class SpotifyStreamProxy @Inject constructor(
    @com.theveloper.pixelplay.di.YouTubeOkHttpClient private val okHttpClient: OkHttpClient,
    private val spotifyDao: SpotifyDao,
    private val trackMatcher: TrackMatcher,
    private val streamResolver: ChainedYouTubeStreamResolver,
    private val newPipeStreamResolver: NewPipeStreamResolver,
    private val pipedStreamResolver: PipedStreamResolver,
    private val userPreferencesRepository: UserPreferencesRepository,
    // A track played from outside the library has no `spotify_songs` row: the music brain's `playable`
    // table knows its video (docs/brain-spec.md, 7.2). Asked only after `spotify_songs` said nothing.
    private val ephemeralTracks: com.theveloper.pixelplay.data.brain.source.EphemeralTrackLookup,
    private val songIsrcResolver: SongIsrcResolver,
    private val losslessStreamResolver: LosslessStreamResolver,
    private val losslessStreamCache: LosslessStreamCache,
) : CloudStreamProxy<String>(okHttpClient) {

    // trustedHosts crece en caliente con las instancias que el registro oficial de Piped
    // devuelva (ver PipedStreamResolver) — de ahí el getter en vez de un valor fijo: la lista
    // fija de tres instancias murió entera de una sesión a otra, así que hace falta que esto
    // siga al día con lo que el resolver haya descubierto, no solo lo que había al arrancar.
    override val allowedHostSuffixes: Set<String>
        get() = setOf("googlevideo.com") +
            pipedStreamResolver.trustedHosts +
            SpotiFLACClient.TRUSTED_AUDIO_HOST_SUFFIXES

    // 3 horas: la mitad del plazo típico de caducidad, para no servir nunca una URL muerta.
    override val cacheExpirationMs: Long = 3 * 60 * 60 * 1000L

    override val proxyTag: String = "SpotifyStreamProxy"
    override val routePath: String = "/spotify/{trackId}"
    override val routeParamName: String = "trackId"
    override val uriScheme: String = "spotify"
    override val routePrefix: String = "/spotify"

    /**
     * Los ids de Spotify son base62 y distinguen mayúsculas, así que se recorta la cadena
     * a mano en vez de usar `uri.host` — el parseo de host puede normalizar el caso y un
     * solo carácter cambiado convierte el id en otro distinto.
     */
    override fun extractIdFromUri(uri: android.net.Uri): String? =
        uri.toString().removePrefix("spotify://").substringBefore('/').takeIf { it.isNotBlank() }

    override fun parseRouteParam(value: String): String? = value.takeIf { it.isNotBlank() }

    override fun validateId(id: String): Boolean = CloudStreamSecurity.validateSpotifyTrackId(id)

    override fun formatIdForUrl(id: String): String = id

    /**
     * `User-Agent` con el que se resolvió cada URL. googlevideo ata el enlace al cliente que
     * lo pidió, así que descargarlo con otro agente devuelve 403.
     *
     * Clave por URL, no por trackId: con la canción como clave, dos resoluciones
     * concurrentes de la MISMA pista (p. ej. una reconexión que arranca antes de que la
     * conexión anterior termine de cerrarse) podían pisarse la entrada la una a la otra,
     * emparejando la URL de una petición con el user-agent de otra — un desajuste que
     * googlevideo también responde con 403, indistinguible del resto. Cada URL es única por
     * resolución, así que usarla de clave elimina la carrera sin más.
     */
    private data class StreamIdentity(
        val userAgent: String,
        val strategy: String?,
        /** The YouTube video the URL was resolved for (null for a FLAC/Atmos catalog file). */
        val videoId: String? = null,
        val mimeType: String? = null,
        /** Custom upstream headers (e.g. same-origin Bearer auth for private Remote Lossless Catalog). */
        val headers: Map<String, String>? = null,
        val isrc: String? = null,
        /** Canonical codec MIME (e.g. `audio/eac3-joc`, `audio/ac4`, or `audio/flac`). */
        val audioCodecMimeType: String? = null,
        val codecs: String? = null,
        /** When the source gave the address: a signed one is not used for long. */
        val resolvedAtMs: Long = System.currentTimeMillis(),
        val sampleRateHz: Int? = null,
        /** The quality setting's sample rate limit when the file was looked up (null: none). */
        val limitHz: Int? = null,
        /** Which file it is ([ResolvedLosslessAudio.sourceTag]). */
        val sourceTag: String? = null,
        /** Looked up for the offline copy only; the player gets another edition. */
        val forDownload: Boolean = false,
        /** The anonymous YouTube identity the address was asked for with, if any ([AnonymousSessions.Session.number]). */
        val session: Int? = null,
    ) {
        val isDolbyAtmos: Boolean
            get() = com.theveloper.pixelplay.data.service.player.DolbyAtmosRoutingPolicy.isDolbyAtmosFormat(
                mimeType = audioCodecMimeType ?: mimeType,
                codecs = codecs,
            )
    }
    private val identityByUrl = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<String, StreamIdentity>(128, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, StreamIdentity>?) = size > 256
        }
    )
    private data class FailedStrategy(val name: String, val atMs: Long)
    private val failuresById = java.util.concurrent.ConcurrentHashMap<String, List<FailedStrategy>>()
    private val matchLocks = Array(32) { Mutex() }

    // Streaming speed R11: a song nothing on YouTube matches is not searched again for 10
    // minutes; the next-song warm-up re-checks every 60 s and would otherwise run its searches
    // four times a minute. The stored match is still read first, so a later manual or
    // background match wins at once. Timeouts and network failures are not remembered.
    private val noMatchUntilMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    // A track whose matched video turned out unplayable is re-matched once (to the next-best
    // candidate) and not again for a while, so a second failure can't loop.
    private val rematchedAtMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private companion object {
        const val NO_MATCH_MEMORY_MS = 10 * 60_000L
        const val REMATCH_MEMORY_MS = 30 * 60_000L

        const val ON_DEVICE_LOSSLESS_STRATEGY = "OnDeviceLossless"
        const val REMOTE_LOSSLESS_STRATEGY = "RemoteLosslessCatalog"

        // The optional remote lossless broker answers fast (200 OK or 202 Accepted).
        // Start the fallback race shortly after if the broker is slow so playback never stalls.
        const val REMOTE_LOSSLESS_BUDGET_MS = 4_500L
        const val REMOTE_LOSSLESS_FALLBACK_HEAD_START_MS = 500L

        // On-device Ktor lossless lookup (usually one ISRC search, ~0.6 s) gets this budget before
        // falling back to YouTube; YouTube runs beside it after YOUTUBE_HEAD_START_MS.
        const val ON_DEVICE_LOSSLESS_BUDGET_MS = 6_000L

        // Lossless hosts often cap a single connection below Hi-Res FLAC bitrates: 1 MB pieces, 3 parallel.
        const val LOSSLESS_CHUNK_BYTES = 1_048_576L
        const val LOSSLESS_PARALLEL_PIECES = 3

        const val YOUTUBE_HEAD_START_MS = 800L

        // The last resorts, and rarely any help: somebody waits in silence while they are asked.
        const val PIPED_TIMEOUT_MS = 6_000L
        const val NEWPIPE_TIMEOUT_MS = 8_000L

        const val AUDIO_HOST_CONNECT_SEC = 6L
        const val AUDIO_HOST_READ_SEC = 8L

        // Of a song that is being saved: together still shorter than whoever reads it waits for a byte.
        const val SEGMENT_TRIES = 3
        const val SEGMENT_PAUSE_MS = 500L

        // A tapped song: once YouTube has answered, the better source gets this long and no longer.
        const val PATIENCE_FOR_TAP_MS = 1_000L
        const val SPARE_URL_MS = 2 * 60_000L

        // Trouble at the better source is mostly over by then; before that only an answer it already has counts.
        const val STAND_IN_MS = 2 * 60_000L
    }

    /** Prepared stream routing info returned to [DualPlayerEngine] before opening a proxy DataSpec. */
    data class PreparedPlaybackStream(
        val proxyUrl: String,
        val isLossless: Boolean,
        val cacheKey: String?,
        val dashManifestUrl: String? = null,
        val audioCodecMimeType: String? = null,
        val codecs: String? = null,
        /** Which file [cacheKey] is filled from ([LosslessStreamCache.claim]). */
        val sourceTag: String? = null,
        /** False when no source has the song right now: the proxy could only say so as well. */
        val hasSource: Boolean = true,
    )

    /** Songs that come as a manifest and segments (e.g. Tidal Atmos / HI_RES_LOSSLESS). */
    private val segmented = SegmentedStreams()
    private val resolvedCodecById = java.util.concurrent.ConcurrentHashMap<String, Pair<String, String?>>()

    /** The audio quality setting (Pro if it can't be read). */
    private suspend fun audioQuality(): AudioQuality = try {
        userPreferencesRepository.audioQualityFlow.first()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AudioQuality.DEFAULT
    }

    /** What each track's lossless file turned out to be, for the badge. */
    private val spotiFLACFactsById = java.util.concurrent.ConcurrentHashMap<String, AudioFileFacts>()

    /**
     * Sample rates of files turned down from their first bytes although they were looked up under the
     * limit in force: the source has nothing smaller, so it isn't asked again while that limit stands.
     */
    private val turnedDownHzById = java.util.concurrent.ConcurrentHashMap<String, Int>()

    /** Tracks whose SpotiFLAC file was chosen only because YouTube had nothing: any file beats none. */
    private val spotiFLACLastResort = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    /** True when the optional Remote Lossless Broker mode is enabled and configured. */
    suspend fun isRemoteLosslessConfigured(): Boolean = when (losslessStreamResolver) {
        is ConfigurableLosslessStreamResolver -> losslessStreamResolver.isRemoteBrokerActive()
        else -> losslessStreamResolver.activeMode() == LosslessResolutionMode.REMOTE_BROKER
    }

    /** True when the active lossless resolver can upgrade temporary lossy streams (always true in On-Device mode). */
    suspend fun isLosslessResolverActive(): Boolean = when (losslessStreamResolver.activeMode()) {
        LosslessResolutionMode.ON_DEVICE -> true
        LosslessResolutionMode.REMOTE_BROKER -> isRemoteLosslessConfigured()
    }

    /** Non-blocking check for whether [spotifyId]'s currently cached upstream URL is a lossless stream. */
    fun isLosslessStreamCached(spotifyId: String): Boolean {
        if (!validateId(spotifyId)) return false
        val url = peekCachedUrl(spotifyId) ?: return false
        return isLosslessUrl(url)
    }

    /** Whether [spotifyId] could turn out to come in segments, so that the player should ask before it settles on how to read it. */
    suspend fun mayComeInSegments(spotifyId: String): Boolean =
        validateId(spotifyId) &&
            losslessStreamResolver.activeMode() == LosslessResolutionMode.ON_DEVICE &&
            (peekCachedUrl(spotifyId)?.let(::isSegmented) == true ||
                (ON_DEVICE_LOSSLESS_STRATEGY !in excludedStrategies(spotifyId) && audioQuality().flacFirst))

    /** Where a segment is kept on the phone, when [url] is a segment of a song resolved here; null for any other address. */
    fun segmentCacheKey(url: String): String? = segmented.cacheKeyOf(url)

    /**
     * The player was refused a segment ([url]), which it reads without this proxy in between. True when it is one of
     * ours: the song is worth preparing again. Signatures that had simply lapsed are renewed; a refusal of fresh ones
     * means the source won't serve this song now, so it plays from the next one.
     */
    fun onSegmentRefused(url: String): Boolean {
        val id = segmented.ownerOf(url) ?: return false
        val wereFresh = segmented.fresh(id) != null
        forgetSegmented(id)
        if (wereFresh) rememberFailure(id, ON_DEVICE_LOSSLESS_STRATEGY)
        return true
    }

    /** The host of a segment ([url]) never answered, or stopped in the middle. True when it is one of ours. */
    fun onSegmentUnreachable(url: String): Boolean {
        val id = segmented.ownerOf(url) ?: return false
        losslessStreamResolver.markStreamUnreachable(url)
        forgetSegmented(id)
        rememberFailure(id, ON_DEVICE_LOSSLESS_STRATEGY)
        return true
    }

    /**
     * The player has waited long enough for [spotifyId]'s lossless audio: it comes from the next source from now on.
     * False when it isn't being read from one, or has been for less than [minAgeMs].
     */
    fun giveUpOnLossless(spotifyId: String, minAgeMs: Long): Boolean {
        val url = playingUrl(spotifyId) ?: return false
        val identity = identityByUrl[url] ?: return false
        val strategy = identity.strategy
        if (strategy != ON_DEVICE_LOSSLESS_STRATEGY && strategy != REMOTE_LOSSLESS_STRATEGY) return false
        if (System.currentTimeMillis() - identity.resolvedAtMs in 0 until minAgeMs) return false
        dropUnreachable(spotifyId, url, strategy)
        return true
    }

    /** [spotifyId] is audible: whatever trouble its host had is over. */
    fun onSongPlays(spotifyId: String) {
        playingUrl(spotifyId)?.takeIf(::isLosslessUrl)?.let(losslessStreamResolver::markStreamWorks)
    }

    /** The lossless address each song was last started with. The cached one can lapse while the song still reads from it. */
    private val startedWith = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun playingUrl(id: String): String? = peekCachedUrl(id) ?: startedWith[id]

    /** Where a lookup goes on that the listener could not wait for. The resolver keeps its answer for the song's next start. */
    private val behindTheSong = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Songs YouTube stands in for, because the better source was too slow or could not be asked, and since when. */
    private val stoodInSinceMs = java.util.concurrent.ConcurrentHashMap<String, Long>()

    /**
     * For a new start of [id], never in the middle of it: YouTube's address goes when it only stood in and the better
     * source has its answer by now, or has had time to recover. It stays at hand, so asking again costs a moment at most.
     */
    private fun dropStandIn(id: String) {
        val since = stoodInSinceMs[id] ?: return
        val url = peekCachedUrl(id)
        if (url != null && !isLosslessUrl(url)) {
            val hadTime = System.currentTimeMillis() - since !in 0 until STAND_IN_MS
            if (!hadTime && !losslessStreamResolver.hasAnswerFor(id)) return
            if (spareYouTubeUrls.size > 64) spareYouTubeUrls.clear()
            spareYouTubeUrls[id] = SpareUrl(url, System.currentTimeMillis())
            invalidateCachedUrl(id)
        }
        stoodInSinceMs.remove(id)
    }

    private fun noteStandIn(id: String) {
        if (stoodInSinceMs.size > 256) stoodInSinceMs.clear()
        stoodInSinceMs[id] = System.currentTimeMillis()
    }

    private fun noteStart(id: String, url: String?) {
        if (startedWith.size > 512) startedWith.clear()
        if (url != null && (isSegmented(url) || isLosslessUrl(url))) startedWith[id] = url else startedWith.remove(id)
    }

    /** Whether the phone has a network right now. Without one, no host can be blamed for its silence. Set by the engine. */
    @Volatile
    var hasNetwork: () -> Boolean = { true }

    private fun dropUnreachable(id: String, url: String, strategy: String) {
        losslessStreamResolver.markStreamUnreachable(url)
        when {
            // The offline copy's own address: the player reads from another one.
            identityByUrl[url]?.forDownload == true -> losslessStreamResolver.invalidate(trackId = id)
            isSegmented(url) -> forgetSegmented(id)
            else -> {
                invalidateCachedUrl(id)
                losslessStreamResolver.invalidate(trackId = id)
            }
        }
        startedWith.remove(id)
        rememberFailure(id, strategy)
    }

    /**
     * For the hosts lossless audio comes from. They are quick or they are not there: the patience the shared client
     * has for YouTube would only keep the listener waiting for a source that can be replaced.
     */
    val audioHostClient: OkHttpClient by lazy {
        okHttpClient.newBuilder()
            .connectTimeout(AUDIO_HOST_CONNECT_SEC, java.util.concurrent.TimeUnit.SECONDS)
            .readTimeout(AUDIO_HOST_READ_SEC, java.util.concurrent.TimeUnit.SECONDS)
            .build()
    }

    override fun upstreamClient(id: String, url: String): OkHttpClient =
        if (isLosslessUrl(url)) audioHostClient else okHttpClient

    override fun onUpstreamUnreachable(id: String, url: String): Boolean {
        val strategy = identityByUrl[url]?.strategy ?: return false
        if (strategy != ON_DEVICE_LOSSLESS_STRATEGY && strategy != REMOTE_LOSSLESS_STRATEGY) return false
        if (!hasNetwork()) return false
        dropUnreachable(id, url, strategy)
        return true
    }

    /** The player could not read the manifest it was given for [spotifyId]. */
    fun onManifestRefused(spotifyId: String) = forgetSegmented(spotifyId)

    private fun forgetSegmented(id: String) {
        segmented.remove(id)
        if (peekCachedUrl(id)?.let(::isSegmented) == true) invalidateCachedUrl(id)
        // The song is read from elsewhere from here on: a later silence is not these segments' fault.
        startedWith[id]?.takeIf(::isSegmented)?.let { startedWith.remove(id, it) }
        losslessStreamResolver.invalidate(trackId = id)
    }

    private fun isSegmented(url: String): Boolean = url.startsWith(ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME)

    private fun isLapsed(identity: StreamIdentity): Boolean =
        System.currentTimeMillis() - identity.resolvedAtMs !in 0 until SegmentedStreams.MAX_AGE_MS

    /** Lets go of an answer that is too old to trust, or that the quality setting no longer wants. For the start of a song only. */
    private suspend fun dropOutdatedLossless(id: String) {
        val url = peekCachedUrl(id) ?: return
        val identity = identityByUrl[url]?.takeIf { it.strategy == ON_DEVICE_LOSSLESS_STRATEGY } ?: return
        val quality = audioQuality()
        val wanted = id in spotiFLACLastResort ||
            if (identity.isDolbyAtmos) quality.flacFirst else quality.allowsFlacFirst(identity.sampleRateHz)
        // Looked up under a limit that is gone, the song may now be had in a larger edition.
        val isLimited = identity.limitHz != null && quality.flacFirst && quality.maxFlacSampleRateHz == null
        if (!wanted || isLimited || isLapsed(identity) || losslessStreamResolver.isStreamHostResting(url)) invalidateCachedUrl(id)
    }

    /** An address asked for with an identity that YouTube turned down since only brings the song's first minute. */
    private fun dropCutOff(id: String) {
        val session = peekCachedUrl(id)?.let { identityByUrl[it]?.session } ?: return
        if (!streamResolver.isCurrentSession(session)) invalidateCachedUrl(id)
    }

    /** The address to start [id] with. A segmented one is only returned while its segments are at hand. */
    private suspend fun startUrl(id: String, newStart: Boolean = false): String? {
        dropOutdatedLossless(id)
        dropCutOff(id)
        if (newStart) dropStandIn(id)
        val url = getOrFetchStreamUrl(id) ?: return null
        if (!isSegmented(url) || segmented.fresh(id)?.streamUrl == url) return url
        forgetSegmented(id)
        return getOrFetchStreamUrl(id)
    }

    /**
     * Prepares the proxy URL for [spotifyId] and warms the upstream URL cache so ExoPlayer knows
     * whether to route reads/writes through the bounded Media3 [LosslessStreamCache].
     *
     * [newStart]: the player has read nothing of the song yet, so it may come from another source than last time.
     * [goesOn]: the player is in the middle of the song.
     */
    suspend fun prepareStreamForPlayback(
        spotifyId: String,
        newStart: Boolean = false,
        goesOn: Boolean = false,
    ): PreparedPlaybackStream? {
        if (!validateId(spotifyId)) return null
        if (!ensureReady()) return null
        val proxyUrl = getProxyUrl(spotifyId).takeIf { it.isNotBlank() } ?: return null
        // The rest of a YouTube file is found by the proxy itself, and nothing the phone keeps of another file may be read.
        if (goesOn && isReadingYouTube(spotifyId)) return PreparedPlaybackStream(proxyUrl, isLossless = false, cacheKey = null)
        val upstream = try {
            forTheListener { startUrl(spotifyId, newStart) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(proxyTag).d(e, "Failed pre-resolving stream kind for %s", spotifyId)
            null
        }
        noteStart(spotifyId, upstream)
        if (!goesOn && upstream != null && isLosslessUrl(upstream)) forgetBeginning(spotifyId)
        val dashAudio = segmented.fresh(spotifyId)?.takeIf { upstream == it.streamUrl }
        if (dashAudio != null) {
            return PreparedPlaybackStream(
                proxyUrl = proxyUrl,
                isLossless = true,
                // Neither the manifest nor the segments glued together are kept; the segments are, one by one.
                cacheKey = null,
                dashManifestUrl = "$proxyUrl/manifest.mpd",
                audioCodecMimeType = dashAudio.effectiveAudioMimeType,
                codecs = dashAudio.codecs,
            )
        }
        val lossless = upstream != null && !isSegmented(upstream) && isLosslessUrl(upstream)
        val codecInfo = if (lossless) resolvedCodecById[spotifyId] else null
        return PreparedPlaybackStream(
            proxyUrl = proxyUrl,
            isLossless = lossless,
            cacheKey = if (lossless) LosslessStreamCache.losslessKeyFor(spotifyId) else null,
            audioCodecMimeType = codecInfo?.first,
            codecs = codecInfo?.second,
            sourceTag = if (lossless) identityByUrl[upstream]?.sourceTag else null,
            hasSource = upstream != null,
        )
    }

    /** Which file [spotifyId]'s cached address leads to, when it is a lossless one that names itself. */
    fun cachedSourceTag(spotifyId: String): String? =
        peekCachedUrl(spotifyId)?.takeIf(::isLosslessUrl)?.let { identityByUrl[it]?.sourceTag }

    /**
     * Resolved canonical codec MIME + codec tag (e.g. `audio/eac3-joc` / `ec-3`, `audio/ac4` / `ac-4`,
     * or `audio/flac`) for [spotifyId], used by [DualPlayerEngine] for Dolby Atmos routing before decode.
     */
    fun activeStreamCodecFor(spotifyId: String): Pair<String, String?>? {
        val url = peekCachedUrl(spotifyId)
        if (url != null && !isLosslessUrl(url)) return null
        return resolvedCodecById[spotifyId]
    }

    /**
     * Sniffed or resolver-reported FLAC facts (sample rate, bit depth, channels) for [spotifyId],
     * used by the Now Playing badge before or alongside MediaController track metadata.
     */
    fun activeStreamFactsFor(spotifyId: String): AudioFileFacts? = spotiFLACFactsById[spotifyId]

    /** Drops cached proxy URLs and strategy failures when lossless resolver settings change. */
    fun clearRemoteLosslessCache() {
        clearUrlCache()
        failuresById.clear()
        startedWith.clear()
        spareYouTubeUrls.clear()
        stoodInSinceMs.clear()
        segmented.clear()
        resolvedCodecById.clear()
        spotiFLACFactsById.clear()
        turnedDownHzById.clear()
    }

    override fun extraResponseHeaders(
        id: String,
        url: String,
        contentType: ContentType,
    ): Map<String, String> {
        val mime = contentType.withoutParameters().toString().lowercase()
        val identity = identityByUrl[url]
        val isVerifiedLosslessOrAtmos = isLosslessUrl(url) && (
            mime == "audio/flac" ||
                mime == "audio/x-flac" ||
                mime == "audio/eac3-joc" ||
                mime == "audio/eac3" ||
                mime == "audio/ac4" ||
                (mime == "audio/mp4" && identity?.isDolbyAtmos == true)
            )
        return mapOf(
            LosslessStreamCache.HEADER_LOSSLESS_VERIFIED to if (isVerifiedLosslessOrAtmos) "1" else "0"
        )
    }

    override fun registerExtraRoutes(routing: Routing) {
        routing.get("$routePrefix/{$routeParamName}/manifest.mpd") {
            val id = call.parameters[routeParamName]?.let(::parseRouteParam)
            if (id == null || !validateId(id)) {
                call.respond(HttpStatusCode.BadRequest, "Invalid ID")
                return@get
            }
            val xml = (segmented.fresh(id) ?: startUrl(id)?.let { segmented.fresh(id) })?.dashManifestXml
            if (xml.isNullOrBlank()) {
                call.respond(HttpStatusCode.NotFound, "No DASH manifest available")
                return@get
            }
            // Its addresses are signed and lapse: kept nowhere.
            call.response.header("Cache-Control", "no-store")
            call.respondText(
                text = xml,
                contentType = ContentType.parse(ResolvedLosslessAudio.MIME_DASH_MPD),
                status = HttpStatusCode.OK,
            )
        }
    }

    override suspend fun tryHandleCustomStream(
        call: ApplicationCall,
        id: String,
        isDownload: Boolean,
    ): Boolean {
        val from = CloudStreamSecurity.validateRangeHeader(call.request.headers["Range"]).startInclusive ?: 0L
        // The rest of a YouTube file: the proxy finds it without asking anybody else.
        if (!isDownload && from > 0L && isReadingYouTube(id)) return false
        // A request in the middle of a plain file must not be moved to another answer here.
        val cachedUrl = peekCachedUrl(id)
        val activeUrl = when {
            // The offline copy begins at its first byte, whatever plays: it is made from the best there is by now. A party's
            // guests get what the host hears instead.
            isDownload && from == 0L && call.request.headers[PROXY_PURPOSE_HEADER] != PROXY_PURPOSE_PARTY -> startUrl(id, newStart = true)
            cachedUrl == null || isSegmented(cachedUrl) -> startUrl(id)
            else -> cachedUrl
        } ?: return false
        if (!isSegmented(activeUrl)) return false
        // The player is in the middle of the file this song came from before. The segments glued together are another
        // one, and their bytes there would be noise: it prepares the song again instead.
        if (!isDownload && from > 0L) {
            call.respond(HttpStatusCode.Conflict, "The song now comes from another file")
            return true
        }
        // The offline copy is one plain file when there is one (downloadUrl).
        if (isDownload && downloadUrl(id)?.let(::isSegmented) == false) return false

        val dash = segmented.fresh(id) ?: return false
        val segments = dash.dashSegmentUrls
        if (segments.isEmpty() || segments.any { !isSafeUpstreamUrl(it) }) {
            forgetSegmented(id)
            return false
        }

        // Last resort for callers opening `/spotify/{id}` directly (the player reads the manifest
        // instead): concatenates fMP4 FLAC init + media segments in order.
        // Whoever comes back for the rest has these bytes, no longer the YouTube file's.
        if (!isDownload) forgetBeginning(id)
        call.response.header(LosslessStreamCache.HEADER_LOSSLESS_VERIFIED, "1")
        call.respondBytesWriter(
            contentType = ContentType.parse(ResolvedLosslessAudio.MIME_MP4_AUDIO),
            status = HttpStatusCode.OK,
        ) {
            val channel = this
            withContext(Dispatchers.IO) {
                for (segmentUrl in segments) {
                    com.theveloper.pixelplay.data.stream.ProxyBodyWriter.copyUpstream(
                        input = wholeSegment(segmentUrl, dash.headers).inputStream(),
                        channel = channel,
                        limit = null,
                    )
                }
            }
        }
        return true
    }

    /**
     * One segment, a few seconds of music. Whoever saves the song can't be told how long it will be, and so would have to
     * start over from the first one: a connection that breaks off, or a host that stumbles, only costs this one again.
     */
    private suspend fun wholeSegment(url: String, headers: Map<String, String>): ByteArray {
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
        var tries = 0
        while (true) {
            val failure = try {
                audioHostClient.newCall(request).awaitYouTubeResponse().use { response ->
                    if (response.isSuccessful) return response.body.bytes()
                    val refused = java.io.IOException("DASH segment failed with HTTP ${response.code}")
                    // The same question would get the same answer.
                    if (response.code < 500 && response.code != 429) tries = SEGMENT_TRIES
                    refused
                }
            } catch (e: java.io.IOException) {
                e
            }
            if (++tries >= SEGMENT_TRIES) throw failure
            kotlinx.coroutines.delay(SEGMENT_PAUSE_MS * tries)
        }
    }

    override suspend fun downloadUrl(id: String): String? {
        val url = getOrFetchStreamUrl(id) ?: return null
        if (!isSegmented(url) || ON_DEVICE_LOSSLESS_STRATEGY in excludedStrategies(id)) return url
        // FLAC in segments is saved as the one file it is made of (FlacInMp4). Atmos stays in pieces, which can't be seeked.
        if (segmented.fresh(id)?.isDolbyAtmos == false) return url
        return resolveViaLosslessResolver(id, ON_DEVICE_LOSSLESS_STRATEGY, ON_DEVICE_LOSSLESS_BUDGET_MS, forDownload = true) ?: url
    }

    override fun isSafeUpstreamUrl(url: String): Boolean =
        losslessStreamResolver.isVerifiedStreamUrl(url) || super.isSafeUpstreamUrl(url)

    override fun wantsStreamHead(id: String, url: String): Boolean = isLosslessUrl(url)

    override suspend fun acceptStreamHead(id: String, url: String, head: ByteArray): Boolean {
        val identity = identityByUrl[url]
        // Not what plays: it says nothing about the badge, and the lookup already kept to the quality setting.
        if (identity?.forDownload == true) return true
        val facts = AudioFileFacts.parse(head)
        if (spotiFLACFactsById.size > 512) spotiFLACFactsById.clear()
        if (isRemoteLosslessUrl(url)) {
            if (facts.format != AudioFileFacts.Format.FLAC) {
                Timber.w("Remote lossless stream for %s was not valid FLAC (%s); falling back", id, facts.format)
                onUpstreamFailure(id, url, 404)
                return false
            }
            // Merge header facts over any resolver hint: STREAMINFO is authoritative for 24-bit/192kHz.
            val prev = spotiFLACFactsById[id]
            spotiFLACFactsById[id] = facts.copy(
                sampleRateHz = facts.sampleRateHz ?: prev?.sampleRateHz,
                bitDepth = facts.bitDepth ?: prev?.bitDepth,
                channels = facts.channels ?: prev?.channels,
            )
            return true
        }
        val prev = spotiFLACFactsById[id]
        spotiFLACFactsById[id] = facts.copy(
            sampleRateHz = facts.sampleRateHz ?: prev?.sampleRateHz,
            bitDepth = facts.bitDepth ?: prev?.bitDepth,
            channels = facts.channels ?: prev?.channels,
        )
        if (id in spotiFLACLastResort) return true
        val quality = audioQuality()
        val accepted = quality.allowsFlacFirst(facts.flacSampleRateHz)
        if (!accepted) {
            startedWith.remove(id, url)
            // Looked up when the setting allowed more: the source may well have a smaller edition, so it is asked again.
            val rate = facts.flacSampleRateHz
            if (rate != null && identity != null && identity.limitHz == quality.maxFlacSampleRateHz) {
                if (turnedDownHzById.size > 512) turnedDownHzById.clear()
                turnedDownHzById[id] = rate
            }
            Timber.d("On-device lossless file for %s is %s Hz; above the quality setting, using YouTube", id, facts.sampleRateHz)
            losslessStreamCache.removeKey(LosslessStreamCache.losslessKeyFor(id))
        }
        return accepted
    }

    private fun isRemoteLosslessUrl(url: String): Boolean =
        identityByUrl[url]?.strategy == REMOTE_LOSSLESS_STRATEGY

    private fun isOnDeviceLosslessUrl(url: String): Boolean {
        if (identityByUrl[url]?.strategy == ON_DEVICE_LOSSLESS_STRATEGY) return true
        val host = url.toHttpUrlOrNull()?.host?.lowercase() ?: return false
        return SpotiFLACClient.TRUSTED_AUDIO_HOST_SUFFIXES.any { host == it || host.endsWith(".$it") }
    }

    private fun isLosslessUrl(url: String): Boolean {
        val identity = identityByUrl[url]
        if (identity != null) {
            return identity.strategy == REMOTE_LOSSLESS_STRATEGY ||
                identity.strategy == ON_DEVICE_LOSSLESS_STRATEGY
        }
        return isOnDeviceLosslessUrl(url) || losslessStreamResolver.isVerifiedStreamUrl(url)
    }

    // Lossless catalog URLs are rejected on first refusal so the song falls back immediately.
    override fun refreshSameSourceFirst(id: String, url: String): Boolean = !isLosslessUrl(url)

    /** YouTube serves some anonymous identities only the first MiB of every song: a new one gets the rest of the file. */
    override suspend fun onUpstreamRefused(id: String, url: String): Boolean {
        val session = identityByUrl[url]?.session ?: return false
        return withContext(Dispatchers.IO) { streamResolver.replaceSession(session) }
    }

    override fun upstreamChunkSize(id: String, url: String): Long =
        if (isLosslessUrl(url)) LOSSLESS_CHUNK_BYTES else super.upstreamChunkSize(id, url)

    override fun upstreamParallelism(id: String, url: String): Int =
        if (isLosslessUrl(url)) LOSSLESS_PARALLEL_PIECES else super.upstreamParallelism(id, url)

    override fun onUpstreamFailure(id: String, url: String, status: Int) {
        if (status !in setOf(401, 403, 404, 410)) return
        val identity = identityByUrl[url]
        val strategy = identity?.strategy ?: return
        // The song leaves this address now, whatever comes next: from here on, silence is not this one's.
        startedWith.remove(id, url)
        if (strategy == ON_DEVICE_LOSSLESS_STRATEGY && isLapsed(identity)) {
            // The address was simply too old: the same source gives a new one.
            losslessStreamResolver.invalidate(trackId = id, isrc = identity.isrc)
            return
        }
        if (strategy == ON_DEVICE_LOSSLESS_STRATEGY || strategy == REMOTE_LOSSLESS_STRATEGY) {
            // Notify refusal BEFORE invalidating so KtorOnDeviceLosslessResolver still has the
            // owning adapter mapped in `verifiedUrls` and immediately puts it on cooldown.
            if (status == 401 || status == 403) {
                losslessStreamResolver.markStreamRefused(url, status)
            }
            losslessStreamResolver.invalidate(trackId = id, isrc = identity.isrc)
            losslessStreamCache.removeKey(LosslessStreamCache.losslessKeyFor(id))
        }
        rememberFailure(id, strategy)
    }

    private fun rememberFailure(id: String, strategy: String) {
        if (failuresById.size > 128) failuresById.clear()
        failuresById.compute(id) { _, previous ->
            previous.orEmpty().filter { it.name != strategy } + FailedStrategy(strategy, System.currentTimeMillis())
        }
    }

    private fun excludedStrategies(id: String): Set<String> = failuresById[id].orEmpty()
        .filter { System.currentTimeMillis() - it.atMs < 120_000L }
        .mapTo(HashSet()) { it.name }

    private fun rememberUserAgent(
        url: String,
        userAgent: String,
        strategy: String?,
        videoId: String? = null,
        session: Int? = null,
    ) {
        identityByUrl[url] = StreamIdentity(userAgent = userAgent, strategy = strategy, videoId = videoId, session = session)
    }

    /**
     * The stream this proxy serves for [spotifyId] while it is [videoId]'s: the YouTube video its URL was resolved for,
     * with that stream's itag and length. The URL cache is keyed by Spotify id and a changed match doesn't reach it (the
     * dashboard's Test playback, a catalog play), so a cached URL resolved for another video is dropped and resolved
     * again once. Null when nothing resolves, or the song now resolves to another video (its match changed again, or an
     * unplayable video was re-matched meanwhile). Resolves on demand (network), never downloads audio. Cloud Studio's
     * Spatial audio jobs use it to prove the audio they upload is the video their render is stored under.
     */
    suspend fun streamSourceFor(spotifyId: String, videoId: String): StreamSource? {
        if (!validateId(spotifyId) || !CloudStreamSecurity.validateYouTubeVideoId(videoId)) return null
        repeat(2) { attempt ->
            val url = getOrFetchStreamUrl(spotifyId) ?: return null
            val identity = identityByUrl[url]
            if (identity?.videoId == videoId) {
                return StreamSource(videoId, StreamItag.fromUrl(url), StreamItag.contentLengthFromUrl(url))
            }
            // SpotiFLAC's file (Pro / Studio Pro): the song's own recording, found by its ISRC, is the render's source
            // (Hoa, 2026-11-11: "the flac to basically be the source"). It is stored under the video all the same; a
            // phone playing other audio of the song (the video, on a capped tier) won't switch to it mid-song when the
            // lengths differ (SpatialRenditionRule.linesUp) and starts on it from the next play instead.
            if (identity?.strategy == REMOTE_LOSSLESS_STRATEGY ||
                identity?.strategy == ON_DEVICE_LOSSLESS_STRATEGY ||
                (identity == null && isLosslessUrl(url))
            ) {
                return StreamSource(videoId, itag = null, contentLength = spotiFLACTotalByUrl[url], isSpotiFLAC = true)
            }
            if (attempt == 0) invalidateCachedUrl(spotifyId)
        }
        return null
    }

    /** Each SpotiFLAC file's whole length once the proxy served it (its URL carries no `clen`). */
    private val spotiFLACTotalByUrl = java.util.concurrent.ConcurrentHashMap<String, Long>()

    override fun onUpstreamTotal(id: String, url: String, totalBytes: Long) {
        if (!isLosslessUrl(url)) return
        if (spotiFLACTotalByUrl.size > 512) spotiFLACTotalByUrl.clear()
        spotiFLACTotalByUrl[url] = totalBytes
    }

    override fun resolveResponseContentType(
        id: String,
        url: String,
        upstreamContentType: String?
    ): ContentType {
        // Lossless catalog / Monochrome hosts often send raw FLAC as application/octet-stream.
        if (isLosslessUrl(url)) {
            val normalizedUpstream = upstreamContentType?.substringBefore(';')?.trim()?.lowercase()
            val upstreamSaysNothing = normalizedUpstream == null ||
                normalizedUpstream == "application/octet-stream" ||
                normalizedUpstream == "binary/octet-stream"
            val sniffed = spotiFLACFactsById[id]?.format?.mimeType
            val known = sniffed ?: identityByUrl[url]?.mimeType
                ?: ResolvedLosslessAudio.MIME_FLAC
            if (upstreamSaysNothing || sniffed != null) {
                return runCatching { ContentType.parse(known) }.getOrNull()
                    ?: super.resolveResponseContentType(id, url, upstreamContentType)
            }
        }
        return super.resolveResponseContentType(id, url, upstreamContentType)
    }

    override fun upstreamHeaders(id: String, url: String): Map<String, String> {
        val identity = identityByUrl[url]
        if (identity?.strategy == REMOTE_LOSSLESS_STRATEGY || identity?.strategy == ON_DEVICE_LOSSLESS_STRATEGY) {
            return identity.headers ?: mapOf("User-Agent" to identity.userAgent)
        }
        if (identity == null && isLosslessUrl(url)) {
            return mapOf("User-Agent" to ResolvedLosslessAudio.DEFAULT_USER_AGENT)
        }
        if (identity == null) return emptyMap()
        // Exactamente las mismas cabeceras con las que se validó el enlace, ni una más.
        return com.theveloper.pixelplay.data.youtube.InnerTubeContexts.streamHeaders(identity.userAgent)
    }

    override suspend fun resolveStreamUrl(id: String): String? {
        val excluded = excludedStrategies(id)
        // The rest of a YouTube file that is playing: no other source has it.
        if (currentCoroutineContext()[SameFile] != null) {
            // Found without asking the better source, which gets its turn when the song starts again.
            return resolveViaYouTube(id, excluded)?.also { if (audioQuality().allowsFlacFirst(turnedDownHzById[id])) noteStandIn(id) }
        }
        val patienceMs = if (currentCoroutineContext()[WarmUpKey] != null) null else PATIENCE_FOR_TAP_MS
        if (losslessStreamResolver.activeMode() == LosslessResolutionMode.REMOTE_BROKER &&
            REMOTE_LOSSLESS_STRATEGY !in excluded &&
            isRemoteLosslessConfigured()
        ) {
            val outcome = PreferredSourceRace.run(
                fallbackHeadStartMs = REMOTE_LOSSLESS_FALLBACK_HEAD_START_MS,
                patienceMs = patienceMs,
                preferred = {
                    resolveViaLosslessResolver(
                        id = id,
                        strategy = REMOTE_LOSSLESS_STRATEGY,
                        budgetMs = REMOTE_LOSSLESS_BUDGET_MS,
                    )
                },
                fallback = { resolveViaYouTube(id, excluded) },
            )
            if (outcome.fromPreferred) {
                spotiFLACLastResort.remove(id)
                outcome.spareFallback?.let { url ->
                    if (spareYouTubeUrls.size > 64) spareYouTubeUrls.clear()
                    spareYouTubeUrls[id] = SpareUrl(url, System.currentTimeMillis())
                }
            }
            return outcome.value
        }

        // Default On-Device lossless path (standalone Ktor resolver, zero backend server required).
        val onDeviceUsable = losslessStreamResolver.activeMode() == LosslessResolutionMode.ON_DEVICE &&
            ON_DEVICE_LOSSLESS_STRATEGY !in excluded
        // The resolver keeps to the setting's sample rate limit itself. It is only skipped where that already failed.
        val flacFirst = onDeviceUsable && audioQuality().allowsFlacFirst(turnedDownHzById[id])
        if (flacFirst) {
            val overtaken = AtomicBoolean()
            val undecided = AtomicBoolean()
            val outcome = PreferredSourceRace.run(
                fallbackHeadStartMs = YOUTUBE_HEAD_START_MS,
                patienceMs = patienceMs,
                onOvertaken = { overtaken.set(true) },
                preferred = {
                    resolveViaLosslessResolver(
                        id = id,
                        strategy = ON_DEVICE_LOSSLESS_STRATEGY,
                        budgetMs = ON_DEVICE_LOSSLESS_BUDGET_MS,
                        goesOn = overtaken::get,
                        onUndecided = { undecided.set(true) },
                    )
                },
                fallback = { resolveViaYouTube(id, excluded) },
            )
            if (!outcome.fromPreferred && outcome.value != null && (overtaken.get() || undecided.get())) noteStandIn(id)
            if (outcome.fromPreferred) {
                stoodInSinceMs.remove(id)
                spotiFLACLastResort.remove(id)
                outcome.spareFallback?.let { url ->
                    if (spareYouTubeUrls.size > 64) spareYouTubeUrls.clear()
                    spareYouTubeUrls[id] = SpareUrl(url, System.currentTimeMillis())
                }
            }
            return outcome.value
        }

        val viaYouTube = resolveViaYouTube(id, excluded)
        // Only because its better file failed a moment ago: asked for again at a later start.
        if (viaYouTube != null && ON_DEVICE_LOSSLESS_STRATEGY in excluded && audioQuality().allowsFlacFirst(turnedDownHzById[id])) {
            noteStandIn(id)
        }
        if (viaYouTube != null || !onDeviceUsable) return viaYouTube
        return resolveViaLosslessResolver(
            id = id,
            strategy = ON_DEVICE_LOSSLESS_STRATEGY,
            budgetMs = ON_DEVICE_LOSSLESS_BUDGET_MS,
        )?.also {
            if (spotiFLACLastResort.size > 512) spotiFLACLastResort.clear()
            spotiFLACLastResort.add(id)
        }
    }

    /**
     * Resolves a lossless audio stream through the pluggable [LosslessStreamResolver] interface
     * (On-Device Ktor adapters by default, or Remote Broker when toggled on in Settings).
     */
    private suspend fun resolveViaLosslessResolver(
        id: String,
        strategy: String,
        budgetMs: Long,
        /** A plain file for the offline copy, without touching what is known about the stream that plays. */
        forDownload: Boolean = false,
        /** Whether the lookup goes on by itself when this call is cancelled: true once the song has started from elsewhere. */
        goesOn: () -> Boolean = { false },
        /** Told when the source could not say whether it has the song. */
        onUndecided: () -> Unit = {},
    ): String? {
        val song = spotifyDao.getSongBySpotifyId(id)
        if (song?.matchState == SpotifyMatchState.MANUAL) return null
        val isrc = songIsrcResolver.isrcForSpotifyId(id) ?: song?.isrc?.takeIf { it.isNotBlank() }
        // Endless Listening and Autoplay play songs without a library row; their own table knows the names.
        val outside = if (song == null) ephemeralTracks.trackFor(id) else null
        if (song == null && isrc == null && outside == null) return null

        // The resolver picks an edition the quality setting allows, instead of one turned down afterwards.
        val maxSampleRateHz = audioQuality().maxFlacSampleRateHz
        val metadata = (song?.toLosslessTrackMetadata(resolvedIsrc = isrc, maxSampleRateHz = maxSampleRateHz)
            ?: LosslessTrackMetadata(
                trackId = id,
                isrc = isrc,
                title = outside?.title.orEmpty(),
                artist = outside?.artist.orEmpty(),
                album = outside?.album,
                durationMs = outside?.durationMs ?: 0L,
                maxSampleRateHz = maxSampleRateHz,
            ))
            .copy(singleFileOnly = forDownload)

        val startedAtMs = SystemClock.elapsedRealtime()
        // Not a child of the caller: an answer that comes a moment too late for this start is there for the next one.
        val lookup = behindTheSong.async { withTimeoutOrNull(budgetMs) { losslessStreamResolver.resolve(metadata) } }
        val outcome = try {
            lookup.await()
        } catch (e: CancellationException) {
            if (!goesOn()) lookup.cancel()
            throw e
        } catch (e: Exception) {
            Timber.w(e, "Lossless lookup (%s) failed for %s", strategy, id)
            null
        }
        if (outcome == null || outcome is LosslessResolutionOutcome.Failed) onUndecided()
        com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics.recordTiming(
            com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics.Timings.STREAM_FLAC_LOOKUP,
            SystemClock.elapsedRealtime() - startedAtMs
        )
        val resolved = outcome as? LosslessResolutionOutcome.Resolved ?: return null
        val audio = resolved.audio
        if (forDownload && audio.isDashManifest) return null
        identityByUrl[audio.streamUrl] = StreamIdentity(
            userAgent = audio.headers["User-Agent"] ?: ResolvedLosslessAudio.DEFAULT_USER_AGENT,
            strategy = strategy,
            mimeType = audio.mimeType,
            headers = audio.headers,
            isrc = audio.isrc,
            audioCodecMimeType = audio.effectiveAudioMimeType,
            codecs = audio.codecs,
            resolvedAtMs = audio.resolvedAtMs.takeIf { it > 0L } ?: System.currentTimeMillis(),
            sampleRateHz = audio.sampleRateHz,
            limitHz = maxSampleRateHz,
            sourceTag = audio.sourceTag,
            forDownload = forDownload,
        )
        if (forDownload) return audio.streamUrl
        // A song that is playing in segments may still need its addresses when it is resolved as something else.
        if (audio.isDashManifest) segmented.put(id, audio)
        if (resolvedCodecById.size > 512) resolvedCodecById.clear()
        resolvedCodecById[id] = audio.effectiveAudioMimeType to audio.codecs
        if (audio.bitDepth != null || audio.sampleRateHz != null || audio.isDolbyAtmos) {
            if (spotiFLACFactsById.size > 512) spotiFLACFactsById.clear()
            // Preserve the actual container format for HTTP Content-Type (e.g. MP4 Atmos stays Format.MP4
            // so ExoPlayer picks Mp4Extractor, while raw E-AC-3/AC-4 keep their raw sync MIME).
            val factFormat = when {
                audio.mimeType.equals(ResolvedLosslessAudio.MIME_MP4_AUDIO, ignoreCase = true) ->
                    AudioFileFacts.Format.MP4
                audio.effectiveAudioMimeType.equals(ResolvedLosslessAudio.MIME_AC4, ignoreCase = true) ->
                    AudioFileFacts.Format.AC4
                audio.effectiveAudioMimeType.equals(ResolvedLosslessAudio.MIME_EAC3_JOC, ignoreCase = true) ->
                    AudioFileFacts.Format.EAC3_JOC
                else -> AudioFileFacts.Format.FLAC
            }
            spotiFLACFactsById[id] = AudioFileFacts(
                format = factFormat,
                sampleRateHz = audio.sampleRateHz,
                bitDepth = audio.bitDepth,
                channels = audio.channels,
            )
        }
        StreamStartTimings.urlResolved(
            id = id,
            matchMs = null,
            resolveMs = SystemClock.elapsedRealtime() - startedAtMs,
            strategy = strategy,
            nParam = false,
            nTransformMs = null,
        )
        return audio.streamUrl
    }

    /**
     * The YouTube id of [id], matched now when nobody matched it yet. For the music brain, which
     * seeds a radio from the track the listener is following: with the FLAC source first a track can
     * play without ever being matched, and the background matcher may not have reached it. One
     * search fan-out, coalesced with a match the player asked for; the caller bounds the wait.
     */
    suspend fun matchedVideoIdNow(id: String): String? {
        if (!validateId(id)) return null
        storedVideoIdFor(id, spotifyDao, ephemeralTracks)?.let { return it }
        return matchLocks[(id.hashCode() and Int.MAX_VALUE) % matchLocks.size].withLock {
            matchOnDemandLocked(id) { }
        }
    }

    /** The stored match of [id], or a match made on the spot. Called under the track's match lock. */
    private suspend fun matchOnDemandLocked(id: String, onMatchMs: (Long) -> Unit): String? {
        spotifyDao.getMatchedVideoId(id)?.let { return it }
        val song = spotifyDao.getSongBySpotifyId(id) ?: return matchOutsideLocked(id, onMatchMs)
        if (song.matchState == SpotifyMatchState.MANUAL) return null
        val match = findMatchLocked(id, song, onMatchMs) ?: return null
        spotifyDao.updateAutomaticMatch(id, match.videoId, match.score, SpotifyMatchState.MATCHED)
        return spotifyDao.getMatchedVideoId(id)
    }

    /** A song of the online catalogue, played from outside the library: known by its names, without a video so far. */
    private suspend fun matchOutsideLocked(id: String, onMatchMs: (Long) -> Unit): String? {
        // Found while this call waited for its turn.
        ephemeralTracks.videoIdFor(id)?.let { return it }
        val track = ephemeralTracks.trackFor(id) ?: return null
        val match = findMatchLocked(id, track.asSong(id), onMatchMs) ?: return null
        ephemeralTracks.rememberVideo(id, match.videoId)
        return match.videoId
    }

    private suspend fun findMatchLocked(id: String, song: SpotifySongEntity, onMatchMs: (Long) -> Unit): TrackMatch? {
        val nowMs = System.currentTimeMillis()
        if ((noMatchUntilMs[id] ?: 0L) > nowMs) return null
        val matchStartedAtMs = SystemClock.elapsedRealtime()
        var timedOut = true
        // Fan-out: same video as the background matcher, without waiting for each
        // search in turn (TrackMatcher.findMatchFanOut).
        val match = withTimeoutOrNull(25_000L) {
            trackMatcher.findMatchFanOut(song).also { timedOut = false }
        }
        onMatchMs(SystemClock.elapsedRealtime() - matchStartedAtMs)
        if (match == null) {
            if (!timedOut) {
                if (noMatchUntilMs.size > 256) noMatchUntilMs.clear()
                noMatchUntilMs[id] = nowMs + NO_MATCH_MEMORY_MS
            }
            return null
        }
        noMatchUntilMs.remove(id)
        return match
    }

    /**
     * A YouTube URL the race resolved while the FLAC file won (see [PreferredSourceRace.Outcome.spareFallback]).
     * Used once, within [SPARE_URL_MS]: by the re-resolve after the quality setting turned the FLAC file
     * down from its first bytes, or after the FLAC URL failed. Saves that re-resolve a whole InnerTube call.
     */
    private data class SpareUrl(val url: String, val atMs: Long)
    private val spareYouTubeUrls = java.util.concurrent.ConcurrentHashMap<String, SpareUrl>()

    private fun takeSpareYouTubeUrl(id: String, excluded: Set<String>): String? {
        val spare = spareYouTubeUrls.remove(id) ?: return null
        if (System.currentTimeMillis() - spare.atMs > SPARE_URL_MS) return null
        val strategy = identityByUrl[spare.url]?.strategy ?: return null
        return spare.url.takeIf { strategy !in excluded }
    }

    /** YouTube matching & InnerTube / Piped / NewPipe resolution. */
    private suspend fun resolveViaYouTube(id: String, excluded: Set<String>): String? {
        val sameFile = currentCoroutineContext()[SameFile]
        takeSpareYouTubeUrl(id, excluded)?.takeIf { sameFile == null || sameFile.isAt(it) }?.let { return it }
        // R12: how long matching (only when it happens on the spot) and resolving took.
        var matchMs: Long? = null

        // Playback and offline rendering may start before WorkManager runs. Repair the
        // missing match here, coalescing concurrent requests for the same track.
        // The library row first (a saved or hand-matched track wins), then a track from outside the
        // library, then the on-demand match, which needs a `spotify_songs` row to search for.
        val videoId = storedVideoIdFor(id, spotifyDao, ephemeralTracks)
            ?: matchLocks[(id.hashCode() and Int.MAX_VALUE) % matchLocks.size].withLock {
                matchOnDemandLocked(id) { matchMs = it }
            }
        if (videoId.isNullOrBlank()) return null
        if (!CloudStreamSecurity.validateYouTubeVideoId(videoId)) {
            Timber.w("videoId guardado no válido para $id")
            return null
        }
        // Resolver propio primero: es el único que manda la sesión de YouTube iniciada por
        // el usuario (ver YouTubeAuthManager) — eso es lo que de verdad quita el muro de
        // "confirma que no eres un robot" que YouTube le pone a cualquier cliente anónimo,
        // Piped incluido (su servidor usa la misma extracción sin sesión y se topa con el
        // mismo muro). Antes este resolver iba el último, detrás de NewPipeExtractor — pero
        // NewPipeExtractor SIEMPRE "resuelve" (da una URL), solo que esa URL viene recortada
        // a ~900 KB por ser anónima, así que el resolver autenticado nunca llegaba a probarse
        // de verdad aunque hubiera sesión iniciada.
        //
        // validate = false: que la única descarga sea la del propio proxy. Comprobar la URL
        // aquí la gastaría (googlevideo la da por usada) y la reproducción real moriría con
        // un 403 justo después.
        val resolveStartedAtMs = SystemClock.elapsedRealtime()
        fun reportResolved(url: String, strategy: String?, nTransformMs: Long?) {
            StreamStartTimings.urlResolved(
                id = id,
                matchMs = matchMs,
                resolveMs = SystemClock.elapsedRealtime() - resolveStartedAtMs,
                strategy = strategy,
                nParam = android.net.Uri.parse(url)?.getQueryParameter("n") != null,
                nTransformMs = nTransformMs
            )
        }
        val resolved = streamResolver.resolveStream(videoId, validate = false, excludedStrategies = excluded)
        // Read right away: the flag belongs to this resolve (two clients said the video itself is
        // unplayable, none said OK; the bot wall is not counted).
        val videoUnavailable = resolved == null && streamResolver.lastResolveVideoUnavailable
        if (resolved != null) {
            rememberUserAgent(resolved.url, resolved.userAgent, resolved.strategyName, videoId, resolved.session)
            reportResolved(resolved.url, resolved.strategyName, resolved.nTransformMs)
            return resolved.url
        }
        // The rest is about finding the song some other way, which would be another file.
        if (sameFile != null) return null
        Timber.d("Resolver propio no resolvió $videoId (${streamResolver.lastDetail}); probando Piped")

        val pipedResolved = if ("Piped" in excluded) null else withTimeoutOrNull(PIPED_TIMEOUT_MS) { pipedStreamResolver.resolve(videoId) }
        if (pipedResolved != null) {
            rememberUserAgent(pipedResolved.url, pipedResolved.userAgent, "Piped", videoId)
            reportResolved(pipedResolved.url, "Piped", null)
            return pipedResolved.url
        }
        Timber.d("Piped no resolvió $videoId (${pipedStreamResolver.lastDetail}); probando NewPipeExtractor")

        val newPipeResolved = if ("NewPipe" in excluded) null else withTimeoutOrNull(NEWPIPE_TIMEOUT_MS) { newPipeStreamResolver.resolve(videoId) }
        if (newPipeResolved != null) {
            rememberUserAgent(newPipeResolved.url, newPipeResolved.userAgent, "NewPipe", videoId)
            reportResolved(newPipeResolved.url, "NewPipe", null)
            return newPipeResolved.url
        }
        Timber.d("NewPipeExtractor no resolvió $videoId (${newPipeStreamResolver.lastDetail})")

        // The matched video itself won't play (region lock, age gate, removed): try the next-best
        // match once instead of skipping this song every time. A manual pick is never replaced.
        val lastRematch = rematchedAtMs[id]
        if (videoUnavailable && (lastRematch == null || System.currentTimeMillis() - lastRematch > REMATCH_MEMORY_MS)) {
            val song = spotifyDao.getSongBySpotifyId(id)
            if (song != null && song.matchState != SpotifyMatchState.MANUAL) {
                val replacement = withTimeoutOrNull(25_000L) { trackMatcher.findMatchFanOut(song, setOf(videoId)) }
                // Remembered only once the search actually ran: if the caller's timeout cancels it, we never get
                // here and the next attempt may re-match. Still set before the recursive resolve below.
                if (rematchedAtMs.size > 256) rematchedAtMs.clear()
                rematchedAtMs[id] = System.currentTimeMillis()
                if (replacement != null && replacement.videoId != videoId &&
                    CloudStreamSecurity.validateYouTubeVideoId(replacement.videoId)
                ) {
                    Timber.d("Video $videoId unplayable; re-matched $id to ${replacement.videoId}")
                    spotifyDao.updateMatch(id, replacement.videoId, replacement.score, SpotifyMatchState.MATCHED)
                    return resolveStreamUrl(id)
                }
            }
        }
        return null
    }
}
