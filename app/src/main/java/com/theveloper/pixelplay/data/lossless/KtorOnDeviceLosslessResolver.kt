package com.theveloper.pixelplay.data.lossless

import android.content.Context
import android.net.ConnectivityManager
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.theveloper.pixelplay.data.cache.LosslessStreamCache
import com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog
import com.theveloper.pixelplay.data.service.player.DolbyAtmosRoutingPolicy
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACCandidate
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACClient
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACMatcher
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACParsing
import com.theveloper.pixelplay.data.spotiflac.SpotiFLACTrackQuery
import com.theveloper.pixelplay.data.stream.CloudStreamSecurity
import com.theveloper.pixelplay.di.YouTubeOkHttpClient
import dagger.hilt.android.qualifiers.ApplicationContext
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.IOException
import java.net.URLEncoder
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Self-contained, on-device [LosslessStreamResolver] backed by Ktor [HttpClient] and an ordered list
 * of pluggable [LosslessCatalogAdapter]s. Runs completely standalone with zero external broker servers.
 */
@Singleton
class KtorOnDeviceLosslessResolver internal constructor(
    private val httpClient: HttpClient,
    initialAdapters: List<LosslessCatalogAdapter>,
    private val metadataEnricher: DeezerIsrcMetadataEnricher? = DeezerIsrcMetadataEnricher(),
    private val now: () -> Long = System::currentTimeMillis,
) : LosslessStreamResolver {

    @Inject
    constructor(
        @ApplicationContext context: Context,
        @YouTubeOkHttpClient sharedOkHttpClient: OkHttpClient,
        settings: RemoteLosslessCatalogSettings,
        tidalTokenKeeper: TidalTokenKeeper,
    ) : this(
        httpClient = createKtorClient(sharedOkHttpClient),
        initialAdapters = listOf(
            TidalCatalogAdapter(
                credentialsSource = settings,
                keeper = tidalTokenKeeper,
                canPlayAc4 = { DolbyAtmosRoutingPolicy.platformDecodersFor(DolbyAtmosRoutingPolicy.MIME_AC4).isNotEmpty() },
                networkKey = {
                    runCatching { context.getSystemService(ConnectivityManager::class.java)?.activeNetwork?.networkHandle }.getOrNull()
                },
            ),
            // tracks.monochrome.st is no longer asked. It still finds songs, but has refused all audio since 2026-12-09
            // (checked again on 2026-12-23): every find cost the listener up to 8 s and put Tidal aside for that song.
            HiFiOpenApiCatalogAdapter(customEndpointProvider = settings::currentCustomHiFiEndpoint),
        ),
        metadataEnricher = DeezerIsrcMetadataEnricher(),
        now = System::currentTimeMillis,
    )

    /** Standalone constructor for live checks/tests without Android Settings. */
    constructor(
        sharedOkHttpClient: OkHttpClient,
    ) : this(
        httpClient = createKtorClient(sharedOkHttpClient),
        initialAdapters = listOf(
            MonochromeCatalogAdapter(),
            HiFiOpenApiCatalogAdapter(),
        ),
        metadataEnricher = DeezerIsrcMetadataEnricher(),
        now = System::currentTimeMillis,
    )

    override val id: String = ID

    private data class CachedResolution(
        val audio: ResolvedLosslessAudio,
        val adapter: LosslessCatalogAdapter,
        val expiresAtMs: Long,
    )

    private val registeredAdapters = CopyOnWriteArrayList(initialAdapters)
    private val positiveCache = ConcurrentHashMap<String, CachedResolution>()
    private val negativeCache = ConcurrentHashMap<String, Long>()
    private val verifiedUrls = ConcurrentHashMap<String, Pair<LosslessCatalogAdapter, Long>>()

    /** Bumped by [clearCaches]: a lookup that began before the account changed must not store its answer. */
    private val generation = AtomicInteger()

    /** Plugs an additional [LosslessCatalogAdapter] into the on-device resolution chain. */
    fun registerAdapter(adapter: LosslessCatalogAdapter, prioritize: Boolean = false) {
        registeredAdapters.removeAll { it.adapterId == adapter.adapterId }
        if (prioritize) {
            registeredAdapters.add(0, adapter)
        } else {
            registeredAdapters.add(adapter)
        }
        negativeCache.clear()
    }

    /** Current ordered snapshot of plugged-in adapters. */
    fun adapters(): List<LosslessCatalogAdapter> = registeredAdapters.toList()

    /** Allowed audio host suffixes across all registered adapters. */
    fun allowedHostSuffixes(): Set<String> =
        registeredAdapters.flatMapTo(LinkedHashSet()) { it.allowedHostSuffixes }

    override suspend fun resolve(track: LosslessTrackMetadata): LosslessResolutionOutcome =
        withContext(Dispatchers.IO) {
            val cacheKey = lookupCacheKey(track)
            val currentMs = now()
            val startedIn = generation.get()

            positiveCache[cacheKey]?.let { hit ->
                if (currentMs < hit.expiresAtMs && !hit.adapter.audioHostResting) {
                    return@withContext LosslessResolutionOutcome.Resolved(hit.audio)
                }
                positiveCache.remove(cacheKey)
                verifiedUrls.remove(hit.audio.streamUrl)
            }
            negativeCache[cacheKey]?.let { until ->
                if (currentMs < until) return@withContext LosslessResolutionOutcome.NotFound
                negativeCache.remove(cacheKey)
            }

            val enrichedTrack = metadataEnricher?.enrichIfNeeded(track, httpClient) ?: track
            var hadTransientError = false

            for (adapter in registeredAdapters) {
                currentCoroutineContext().ensureActive()
                // One source already kept the listener waiting: the song plays from YouTube, the rest is asked next time.
                if (hadTransientError && now() - currentMs >= SPENT_LOOKUP_MS) break
                val resolved = try {
                    adapter.resolve(enrichedTrack, httpClient)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: TidalSignedOutException) {
                    // As good as a "no" until there is a new sign-in, and that one clears everything remembered here.
                    currentCoroutineContext().ensureActive()
                    null
                } catch (e: Exception) {
                    currentCoroutineContext().ensureActive()
                    hadTransientError = true
                    Timber.tag(TAG).d(e, "Adapter %s failed for %s", adapter.adapterId, track.trackId)
                    null
                }
                if (resolved != null && enrichedTrack.allows(resolved) && isResolvedAudioSafe(adapter, resolved)) {
                    val normalized = resolved.copy(
                        cacheKey = resolved.cacheKey ?: stableStreamCacheKey(enrichedTrack, resolved),
                        resolvedAtMs = now(),
                    )
                    Timber.tag(TAG).i(
                        "Resolved %s via %s (mime=%s, codec=%s, atmos=%b, %s-bit/%s Hz, dash=%b)",
                        track.trackId,
                        adapter.adapterId,
                        normalized.mimeType,
                        normalized.effectiveAudioMimeType,
                        normalized.isDolbyAtmos,
                        normalized.bitDepth?.toString() ?: "?",
                        normalized.sampleRateHz?.toString() ?: "?",
                        normalized.isDashManifest,
                    )
                    storePositive(cacheKey, normalized, adapter, remember = startedIn == generation.get())
                    return@withContext LosslessResolutionOutcome.Resolved(normalized)
                }
            }

            Timber.tag(TAG).d("No lossless adapter resolved %s (isrc=%s, transientErr=%b)", track.trackId, enrichedTrack.isrc, hadTransientError)

            // "Could not be asked" is not "doesn't have it": the caller may ask again when the song starts next.
            if (hadTransientError) return@withContext LosslessResolutionOutcome.Failed("not every source could be asked")
            if (startedIn == generation.get()) {
                if (negativeCache.size >= MAX_NEGATIVE_ENTRIES) negativeCache.clear()
                negativeCache[cacheKey] = now() + NEGATIVE_CACHE_TTL_MS
            }
            LosslessResolutionOutcome.NotFound
        }

    override fun isVerifiedStreamUrl(url: String): Boolean {
        val entry = verifiedUrls[url]
        if (entry != null) {
            val (adapter, expiresAtMs) = entry
            if (now() < expiresAtMs && (url.startsWith(ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME) || adapter.isSafeAudioUrl(url))) {
                return true
            }
            verifiedUrls.remove(url)
        }
        return false
    }

    override fun invalidate(trackId: String?, isrc: String?) {
        trackId?.trim()?.takeIf { it.isNotEmpty() }?.let(::forgetLookup)
        SpotiFLACMatcher.normalizeIsrc(isrc)?.let { forgetLookup("isrc:$it") }
    }

    /** Drops [baseKey] whatever sample rate limit it was looked up with (see [lookupCacheKey]). */
    private fun forgetLookup(baseKey: String) {
        val limited = "$baseKey$LIMIT_SEPARATOR"
        positiveCache.keys.filter { it == baseKey || it.startsWith(limited) }.forEach { key ->
            positiveCache.remove(key)?.let { forgetVerified(it.audio) }
        }
        negativeCache.keys.removeIf { it == baseKey || it.startsWith(limited) }
    }

    override fun hasAnswerFor(trackId: String): Boolean {
        val id = trackId.trim()
        return id.isNotEmpty() && positiveCache.any { (key, hit) ->
            key.substringBefore(LIMIT_SEPARATOR) == id && !key.endsWith("${LIMIT_SEPARATOR}file") &&
                now() < hit.expiresAtMs && !hit.adapter.audioHostResting
        }
    }

    override fun markStreamRefused(url: String, statusCode: Int) {
        val owner = verifiedUrls.remove(url)?.first
            ?: registeredAdapters.firstOrNull { it.isSafeAudioUrl(url) }
        owner?.onStreamRefused(url, statusCode)
        positiveCache.entries.removeIf { it.value.audio.streamUrl == url }
    }

    override fun markStreamUnreachable(url: String) {
        adapterOf(url)?.onStreamUnreachable(url)
    }

    override fun isStreamHostResting(url: String): Boolean = adapterOf(url)?.audioHostResting == true

    override fun markStreamWorks(url: String) {
        adapterOf(url)?.onStreamWorks(url)
    }

    private fun adapterOf(url: String): LosslessCatalogAdapter? =
        verifiedUrls[url]?.first ?: registeredAdapters.firstOrNull { it.isSafeAudioUrl(url) }

    override fun clearCaches() {
        generation.incrementAndGet()
        positiveCache.clear()
        negativeCache.clear()
        verifiedUrls.clear()
        registeredAdapters.forEach { it.clearState() }
        metadataEnricher?.clearState()
    }

    private fun isResolvedAudioSafe(
        adapter: LosslessCatalogAdapter,
        audio: ResolvedLosslessAudio,
    ): Boolean {
        if (audio.isDashManifest) {
            return audio.dashSegmentUrls.isNotEmpty() && audio.dashSegmentUrls.all(adapter::isSafeAudioUrl)
        }
        return adapter.isSafeAudioUrl(audio.streamUrl)
    }

    private fun forgetVerified(audio: ResolvedLosslessAudio) {
        verifiedUrls.remove(audio.streamUrl)
        audio.dashSegmentUrls.forEach { verifiedUrls.remove(it) }
    }

    private fun storePositive(
        cacheKey: String,
        audio: ResolvedLosslessAudio,
        adapter: LosslessCatalogAdapter,
        remember: Boolean,
    ) {
        val currentMs = now()
        val expiresAtMs = currentMs + POSITIVE_CACHE_TTL_MS
        if (remember) {
            if (positiveCache.size >= MAX_POSITIVE_ENTRIES) {
                positiveCache.entries.removeIf { it.value.expiresAtMs <= currentMs }
                if (positiveCache.size >= MAX_POSITIVE_ENTRIES) positiveCache.clear()
            }
            positiveCache[cacheKey] = CachedResolution(audio, adapter, expiresAtMs)
            negativeCache.remove(cacheKey)
        }
        makeRoomForVerified(1 + audio.dashSegmentUrls.size, currentMs)
        val verified = adapter to (expiresAtMs + VERIFY_GRACE_MS)
        verifiedUrls[audio.streamUrl] = verified
        audio.dashSegmentUrls.forEach { verifiedUrls[it] = verified }
    }

    /**
     * One song can bring hundreds of segment addresses. Only expired and then the oldest ones make
     * room, never all of them: the song playing now still needs its own while the next is prepared.
     */
    private fun makeRoomForVerified(needed: Int, nowMs: Long) {
        if (verifiedUrls.size + needed <= MAX_VERIFIED_URLS) return
        verifiedUrls.entries.removeIf { it.value.second <= nowMs }
        val surplus = verifiedUrls.size + needed - MAX_VERIFIED_URLS
        if (surplus <= 0) return
        verifiedUrls.entries
            .map { it.key to it.value.second }
            .sortedBy { it.second }
            .take(surplus)
            .forEach { verifiedUrls.remove(it.first) }
    }

    private fun lookupCacheKey(track: LosslessTrackMetadata): String {
        val limit = track.maxSampleRateHz?.let { "$LIMIT_SEPARATOR$it" }.orEmpty() +
            if (track.singleFileOnly) "${LIMIT_SEPARATOR}file" else ""
        val trimmedId = track.trackId.trim()
        if (trimmedId.isNotEmpty()) return trimmedId + limit
        val isrc = SpotiFLACMatcher.normalizeIsrc(track.isrc)
        if (isrc != null) return "isrc:$isrc$limit"
        return "${SpotiFLACMatcher.cleanString(track.artist)}|${SpotiFLACMatcher.cleanString(track.title)}$limit"
    }

    /** Null for a manifest: its segments are kept one by one, the manifest itself never (its addresses lapse). */
    private fun stableStreamCacheKey(
        track: LosslessTrackMetadata,
        audio: ResolvedLosslessAudio,
    ): String? {
        if (audio.isDashManifest) return null
        val id = track.trackId.trim()
        if (id.isNotEmpty()) return LosslessStreamCache.losslessKeyFor(id)
        val isrc = SpotiFLACMatcher.normalizeIsrc(audio.isrc ?: track.isrc)
        if (isrc != null) return LosslessStreamCache.losslessKeyFor("isrc_$isrc")
        return LosslessStreamCache.losslessKeyFor("${audio.providerId}_${audio.streamUrl.hashCode()}")
    }

    companion object {
        const val ID = "on_device_ktor"
        private const val TAG = "OnDeviceLossless"
        private const val CONNECT_TIMEOUT_SEC = 4L
        private const val READ_TIMEOUT_SEC = 5L
        private const val CALL_TIMEOUT_SEC = 6L
        private const val POSITIVE_CACHE_TTL_MS = SegmentedStreams.MAX_AGE_MS
        /** Trouble that took this long has used up most of what a whole lookup may cost. */
        private const val SPENT_LOOKUP_MS = 2_500L
        private const val VERIFY_GRACE_MS = 60L * 60L * 1_000L
        private const val NEGATIVE_CACHE_TTL_MS = 10L * 60L * 1_000L
        private const val MAX_POSITIVE_ENTRIES = 256
        private const val MAX_VERIFIED_URLS = 8192
        private const val LIMIT_SEPARATOR = "@"
        private const val MAX_NEGATIVE_ENTRIES = 512

        internal fun createKtorClient(sharedOkHttpClient: OkHttpClient): HttpClient {
            val tunedOkHttp = sharedOkHttpClient.newBuilder()
                .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
                .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
                .callTimeout(CALL_TIMEOUT_SEC, TimeUnit.SECONDS)
                .build()
            return HttpClient(OkHttp) {
                expectSuccess = false
                engine {
                    preconfigured = tunedOkHttp
                }
            }
        }
    }
}

/** Tidal could not say whether it has the song (offline, paused, signed out mid-way). */
open class TidalInconclusiveException(message: String) : IOException(message)

/** The sign-in is over: only a new one helps, so this starts no pause. */
class TidalSignedOutException(message: String) : TidalInconclusiveException(message)

/**
 * Tidal catalog adapter for the listener's own account, on Ktor [HttpClient].
 *
 * Flow:
 * 1. Searches Tidal tracks by ISRC first, falling back to `Artist + Title` + duration match.
 * 2. Asks for the Dolby Atmos edition when the search shows one, then `HI_RES_LOSSLESS` and
 *    `LOSSLESS` FLAC, handling both direct URL JSON (`application/vnd.tidal.bts`) and
 *    `application/dash+xml` MPD manifests for Media3. Encrypted manifests are skipped.
 * 3. [keeper] keeps the login fresh, before it runs out and on HTTP `401`.
 *
 * The whole lookup has [LOOKUP_BUDGET_MS]: past it the song plays from the next source.
 */
class TidalCatalogAdapter(
    private val credentialsSource: OnDeviceLosslessCredentialsSource,
    private val apiBaseUrl: String = DEFAULT_API_BASE_URL,
    private val authTokenUrl: String = DEFAULT_AUTH_TOKEN_URL,
    override val allowedHostSuffixes: Set<String> = DEFAULT_ALLOWED_HOST_SUFFIXES,
    private val allowLoopbackForTests: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
    private val keeper: TidalTokenKeeper = TidalTokenKeeper(
        source = credentialsSource,
        scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        now = now,
    ),
    /** AC-4 has no software decoder in the app: without one on the phone the FLAC edition plays. */
    private val canPlayAc4: () -> Boolean = { true },
    /** See [TidalPause]. */
    networkKey: () -> Any? = { null },
    // WARN, so that the phone's own log shows it in a release build as well.
    private val log: (String) -> Unit = { Timber.tag("Tidal").w(it) },
) : LosslessCatalogAdapter {

    override val adapterId: String = ADAPTER_ID

    private val pause = TidalPause(now, networkKey)

    /**
     * The audio comes from other hosts than the catalogue, and these can be out of reach alone (a VPN, a filter). Every
     * song that finds out costs the listener a wait, so it is not tried again soon.
     */
    private val audioPause = TidalPause(now, networkKey, firstMs = AUDIO_PAUSE_FIRST_MS, longestMs = AUDIO_PAUSE_LONGEST_MS)

    @Volatile
    private var authCooldownUntilMs = 0L

    @Volatile
    private var lastTold: Pair<String, Long>? = null

    /** A song that plays from elsewhere sounds the same whatever the reason. The log names it, the same one once in a while. */
    private fun tell(reason: String) {
        val nowMs = now()
        val last = lastTold
        if (last != null && last.first == reason && nowMs - last.second in 0L until TELL_AGAIN_MS) return
        lastTold = reason to nowMs
        log(reason)
    }

    private data class MatchedTidalTracks(
        val atmosCandidate: SpotiFLACCandidate?,
        val stereoCandidate: SpotiFLACCandidate?,
    ) {
        val primaryForLossless: SpotiFLACCandidate? get() = stereoCandidate ?: atmosCandidate
    }

    /** Wraps the lookup's answer, so "nothing found" and "out of time" stay apart. */
    private class Lookup(val audio: ResolvedLosslessAudio?)

    override suspend fun resolve(
        track: LosslessTrackMetadata,
        httpClient: HttpClient,
    ): ResolvedLosslessAudio? {
        if (!credentialsSource.loadTidalCredentials().isConfigured) {
            if (!credentialsSource.isTidalLoginLost()) return null
            // It can come back by itself: safe storage is tried again every half minute.
            tell("not asked: the saved sign-in can't be read")
            throw TidalInconclusiveException("Tidal's saved sign-in can't be read")
        }
        val resting = when {
            now() < authCooldownUntilMs -> "a renewed sign-in was turned down"
            pause.isActive() -> "it rests after trouble"
            audioPause.isActive() -> "its audio host gave nothing"
            else -> null
        }
        if (resting != null) {
            tell("not asked: $resting")
            throw TidalInconclusiveException("Tidal is paused: $resting")
        }
        val startedAtMs = now()
        val answersBefore = pause.answers
        val lookup = try {
            withTimeoutOrNull(LOOKUP_BUDGET_MS) { Lookup(lookUp(track, httpClient)) }
        } catch (e: CancellationException) {
            // Another source was used meanwhile. Not a word from Tidal in that time is trouble all the same.
            if (pause.answers == answersBefore && now() - startedAtMs >= SILENT_MS) {
                tell("silent for ${now() - startedAtMs} ms while another source answered")
                pause.afterTrouble()
            }
            throw e
        } catch (e: TidalSignedOutException) {
            // No request was made: a pause would only hide the reason.
            throw e
        } catch (e: TidalInconclusiveException) {
            if (!pause.isActive()) pause.afterTrouble()
            throw e
        }
        if (lookup == null) {
            tell("gave no answer within $LOOKUP_BUDGET_MS ms")
            // Slow is not silent, and the next songs are looked up moments from now.
            if (pause.answers == answersBefore) pause.afterTrouble()
            throw TidalInconclusiveException("Tidal took longer than $LOOKUP_BUDGET_MS ms")
        }
        return lookup.audio
    }

    private suspend fun lookUp(
        track: LosslessTrackMetadata,
        httpClient: HttpClient,
    ): ResolvedLosslessAudio? {
        val api = KtorTidalAccountApi(httpClient = httpClient, tokenUrl = authTokenUrl)
        val countryCode = when (val access = keeper.access(api)) {
            is TidalAccess.Ready -> access.credentials.normalizedCountryCode
            TidalAccess.SignedOut -> {
                tell("not asked: its sign-in is over")
                throw TidalSignedOutException("Tidal needs a new sign-in")
            }
            TidalAccess.Unavailable -> {
                tell("not asked: its sign-in could not be renewed yet")
                throw TidalInconclusiveException("Tidal login could not be renewed yet")
            }
        }
        val matched = findMatchingCandidates(track, countryCode, httpClient, api)
        if (matched == null) {
            tell("doesn't have the song")
            return null
        }
        Timber.tag(TAG).d(
            "Tidal matched %s -> atmosId=%s, stereoId=%s",
            track.trackId,
            matched.atmosCandidate?.trackId,
            matched.stereoCandidate?.trackId,
        )

        var trouble: TidalInconclusiveException? = null
        for (quality in if (track.singleFileOnly) SINGLE_FILE_ORDER else QUALITY_FALLBACK_ORDER) {
            currentCoroutineContext().ensureActive()
            // Only a track the search marks as Atmos has that edition; asking for others costs a round trip.
            val candidate = if (quality == QUALITY_DOLBY_ATMOS) {
                matched.atmosCandidate
            } else {
                matched.primaryForLossless
            } ?: continue
            val resolved = try {
                fetchPlaybackManifest(
                    track = track,
                    tidalTrack = candidate,
                    quality = quality,
                    countryCode = countryCode,
                    httpClient = httpClient,
                    api = api,
                )
            } catch (e: TidalInconclusiveException) {
                // A server error can be about this one quality; a pause means Tidal as a whole.
                if (pause.isActive() || now() < authCooldownUntilMs) throw e
                trouble = e
                null
            } ?: continue
            if (track.allows(resolved) && (resolved.effectiveAudioMimeType != ResolvedLosslessAudio.MIME_AC4 || canPlayAc4())) {
                tell("has the song: $quality, ${if (resolved.isDashManifest) "in segments" else "one file"}")
                return resolved
            }
        }
        trouble?.let { throw it }
        tell("found the song, but nothing of it to play")
        return null
    }

    override fun isSafeAudioUrl(url: String): Boolean {
        if (url.startsWith(ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME)) return true
        if (allowLoopbackForTests && url.startsWith("http://127.0.0.1:")) return true
        return CloudStreamSecurity.isSafeRemoteStreamUrl(url, allowedHostSuffixes)
    }

    override fun onStreamUnreachable(url: String) {
        DiagnosticsLog.event("Tidal", "the audio host gives no audio; pausing")
        // Several songs can find out about the same trouble; it counts once.
        if (!audioPause.isActive()) audioPause.afterTrouble()
    }

    override val audioHostResting: Boolean get() = audioPause.isActive()

    override fun onStreamWorks(url: String) = audioPause.afterSuccess()

    override fun clearState() {
        pause.reset()
        audioPause.reset()
        authCooldownUntilMs = 0L
        lastTold = null
        keeper.reset()
    }

    private suspend fun findMatchingCandidates(
        track: LosslessTrackMetadata,
        countryCode: String,
        httpClient: HttpClient,
        api: TidalAccountApi,
    ): MatchedTidalTracks? {
        val query = track.toLegacyQuery()
        val normalizedIsrc = SpotiFLACMatcher.normalizeIsrc(track.isrc)
        val trimmedBase = apiBaseUrl.trimEnd('/')

        // 1. Exact ISRC lookup first.
        if (normalizedIsrc != null) {
            val isrcBody = authorizedGet(
                url = "$trimmedBase/search/tracks?query=${urlEncode(normalizedIsrc)}&countryCode=${urlEncode(countryCode)}&limit=$SEARCH_LIMIT",
                httpClient = httpClient,
                api = api,
            )
            if (isrcBody != null) {
                val matched = selectAtmosAndStereoCandidates(isrcBody, query)
                if (matched != null) return matched
            }
        }

        // 2. Fallback to Artist + Title + duration match.
        val allCandidates = ArrayList<SpotiFLACCandidate>()
        val atmosIds = HashSet<String>()
        for (term in buildSearchQueries(track)) {
            currentCoroutineContext().ensureActive()
            val body = authorizedGet(
                url = "$trimmedBase/search/tracks?query=${urlEncode(term)}&countryCode=${urlEncode(countryCode)}&limit=$SEARCH_LIMIT",
                httpClient = httpClient,
                api = api,
            ) ?: continue
            allCandidates.addAll(parseSearchCandidates(body))
            atmosIds.addAll(extractAtmosTrackIds(body))
            val matched = selectFromPool(allCandidates, atmosIds, query)
            if (matched != null) return matched
        }
        return selectFromPool(allCandidates, atmosIds, query)
    }

    private fun selectAtmosAndStereoCandidates(
        jsonBody: String,
        query: SpotiFLACTrackQuery,
    ): MatchedTidalTracks? {
        val candidates = parseSearchCandidates(jsonBody)
        if (candidates.isEmpty()) return null
        val atmosIds = extractAtmosTrackIds(jsonBody)
        return selectFromPool(candidates, atmosIds, query)
    }

    private fun selectFromPool(
        candidates: List<SpotiFLACCandidate>,
        atmosIds: Set<String>,
        query: SpotiFLACTrackQuery,
    ): MatchedTidalTracks? {
        if (candidates.isEmpty()) return null
        val atmosPool = if (atmosIds.isEmpty()) emptyList() else candidates.filter { it.trackId in atmosIds }
        val stereoPool = if (atmosIds.isEmpty()) candidates else candidates.filter { it.trackId !in atmosIds }
        val bestStereo = SpotiFLACMatcher.selectBestCandidate(stereoPool, query)
            ?: SpotiFLACMatcher.selectBestCandidate(candidates, query)
        // Atmos is asked for first, so only an edition of the very same recording may count as one.
        val bestAtmos = SpotiFLACMatcher.selectSameRecording(atmosPool, query, fallbackDurationMs = bestStereo?.durationMs ?: 0L)
        if (bestAtmos == null && bestStereo == null) return null
        return MatchedTidalTracks(atmosCandidate = bestAtmos, stereoCandidate = bestStereo)
    }

    private suspend fun fetchPlaybackManifest(
        track: LosslessTrackMetadata,
        tidalTrack: SpotiFLACCandidate,
        quality: String,
        countryCode: String,
        httpClient: HttpClient,
        api: TidalAccountApi,
    ): ResolvedLosslessAudio? {
        val trimmedBase = apiBaseUrl.trimEnd('/')
        val immersiveSuffix = if (quality == QUALITY_DOLBY_ATMOS) "&immersiveaudio=true" else ""
        val url = "$trimmedBase/tracks/${urlEncode(tidalTrack.trackId)}/playbackinfopostpaywall" +
            "?audioquality=$quality&playbackmode=STREAM&assetpresentation=FULL$immersiveSuffix&countryCode=${urlEncode(countryCode)}"
        val body = authorizedGet(url, httpClient, api) ?: return null
        val parsed = parsePlaybackInfoResponse(
            jsonText = body,
            track = track,
            tidalTrack = tidalTrack,
            requestedQuality = quality,
            isSafeUrl = ::isSafeAudioUrl,
        )
        if (parsed == null) tell("$quality can't be played: ${summarizePlaybackInfo(body)}")
        return parsed
    }

    /**
     * The body of [url], or null when Tidal says no for this song. Throws [TidalInconclusiveException]
     * for trouble with the login, the network or Tidal itself.
     */
    private suspend fun authorizedGet(
        url: String,
        httpClient: HttpClient,
        api: TidalAccountApi,
    ): String? {
        val credentials = readyCredentials(keeper.access(api))
        val first = bearerGet(url, credentials, httpClient)
        if (first.verdict != TidalVerdict.TOKEN_REJECTED) return bodyOrTrouble(first, url)

        Timber.tag(TAG).w("Tidal HTTP 401 on %s, renewing the login", sanitizeUrlForLog(url))
        val renewed = readyCredentials(keeper.renewAfterRejection(credentials.trimmedAccessToken, api))
        val second = bearerGet(url, renewed, httpClient)
        if (second.verdict == TidalVerdict.TOKEN_REJECTED) {
            DiagnosticsLog.event("Tidal", "a renewed login was still turned down; pausing")
            authCooldownUntilMs = now() + AUTH_COOLDOWN_MS
            throw TidalInconclusiveException("Tidal turned down a renewed login")
        }
        return bodyOrTrouble(second, url)
    }

    private fun readyCredentials(access: TidalAccess): TidalCredentials = when (access) {
        is TidalAccess.Ready -> access.credentials
        TidalAccess.SignedOut -> throw TidalSignedOutException("Tidal needs a new sign-in")
        TidalAccess.Unavailable -> throw TidalInconclusiveException("Tidal login could not be renewed yet")
    }

    private fun bodyOrTrouble(answer: CatalogAnswer, url: String): String? = when (answer.verdict) {
        TidalVerdict.OK -> {
            pause.afterSuccess()
            answer.body
        }
        TidalVerdict.SONG_UNAVAILABLE -> {
            pause.afterSuccess()
            tell("no: ${TidalAccountAnswers.said(answer.status, answer.body)} on ${sanitizeUrlForLog(url)}")
            null
        }
        TidalVerdict.BLOCKED, TidalVerdict.RATE_LIMITED -> {
            tell("refused with HTTP ${answer.status} (${answer.verdict}); it rests for a minute")
            pause.hold(HOST_COOLDOWN_MS)
            throw TidalInconclusiveException("Tidal HTTP ${answer.status}")
        }
        TidalVerdict.SERVER_TROUBLE, TidalVerdict.TOKEN_REJECTED -> {
            tell("trouble: HTTP ${answer.status} (${answer.verdict}) on ${sanitizeUrlForLog(url)}")
            throw TidalInconclusiveException("Tidal HTTP ${answer.status}")
        }
    }

    private class CatalogAnswer(val status: Int, val body: String) {
        val verdict: TidalVerdict = TidalVerdict.of(status, body)
    }

    private suspend fun bearerGet(
        url: String,
        credentials: TidalCredentials,
        httpClient: HttpClient,
    ): CatalogAnswer = try {
        // The login says it all. Tidal's edge blocks every request that also names certain apps in "x-tidal-token".
        val response = httpClient.get(url) {
            header("Authorization", "Bearer ${credentials.trimmedAccessToken}")
            header("Accept", "application/json")
            header("User-Agent", ResolvedLosslessAudio.DEFAULT_USER_AGENT)
        }
        CatalogAnswer(response.status.value, response.bodyAsText())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        Timber.tag(TAG).w("Tidal request failed on %s: %s", sanitizeUrlForLog(url), e.javaClass.simpleName)
        pause.afterTrouble()
        throw TidalInconclusiveException("Tidal could not be reached")
    }

    private fun sanitizeUrlForLog(url: String): String {
        val parsed = url.toHttpUrlOrNull() ?: return url.take(80)
        return buildString {
            append(parsed.encodedPath)
            val quality = parsed.queryParameter("audioquality")
            if (quality != null) append("?audioquality=").append(quality)
        }
    }

    private fun summarizePlaybackInfo(jsonText: String): String {
        val root = runCatching { JsonParser.parseString(jsonText) }.getOrNull()
            ?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: return "invalid_json"
        val payload = root.get("data")?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: root
        val presentation = payload.jsonString("assetPresentation")
        val quality = payload.jsonString("audioQuality")
        val mode = payload.jsonString("audioMode")
        val mime = payload.jsonString("manifestMimeType")
        return "presentation=$presentation, quality=$quality, mode=$mode, manifestMime=$mime"
    }

    companion object {
        const val ADAPTER_ID = "tidal"
        const val DEFAULT_API_BASE_URL = "https://api.tidal.com/v1"
        const val DEFAULT_AUTH_TOKEN_URL = "https://auth.tidal.com/v1/oauth2/token"
        const val QUALITY_DOLBY_ATMOS = "DOLBY_ATMOS"
        const val QUALITY_HI_RES_LOSSLESS = "HI_RES_LOSSLESS"
        const val QUALITY_LOSSLESS = "LOSSLESS"
        private const val TAG = "TidalCatalogAdapter"
        private const val SEARCH_LIMIT = 10
        private const val HOST_COOLDOWN_MS = 60L * 1_000L
        private const val AUTH_COOLDOWN_MS = 5L * 60L * 1_000L
        private const val AUDIO_PAUSE_FIRST_MS = 5L * 60L * 1_000L
        private const val AUDIO_PAUSE_LONGEST_MS = 60L * 60L * 1_000L

        /** The longest Tidal may think. A tapped song doesn't wait for all of it once YouTube has answered. */
        internal const val LOOKUP_BUDGET_MS = 3_500L
        private const val SILENT_MS = 1_500L
        private const val TELL_AGAIN_MS = 15L * 60L * 1_000L
        internal const val TOKEN_REFRESH_MARGIN_MS = 120L * 1_000L
        private val QUALITY_FALLBACK_ORDER = listOf(
            QUALITY_DOLBY_ATMOS,
            QUALITY_HI_RES_LOSSLESS,
            QUALITY_LOSSLESS,
        )

        /** The CD edition is the one Tidal serves as one plain file. */
        private val SINGLE_FILE_ORDER = listOf(QUALITY_LOSSLESS)

        val DEFAULT_ALLOWED_HOST_SUFFIXES: Set<String> = setOf(
            "tidal.com",
            "tidalhifi.com",
            "akamaized.net",
            "cloudfront.net",
            "fastly.net",
            "llnwd.net",
        )

        /** Decodes a JWT's `exp` claim (epoch seconds) into epoch milliseconds, or `null` if not a JWT. */
        internal fun extractJwtExpiryEpochMs(token: String?): Long? {
            val trimmed = token?.trim().orEmpty()
            if (trimmed.isEmpty()) return null
            val parts = trimmed.split('.')
            if (parts.size != 3 || parts[1].isEmpty()) return null
            val payloadBytes = runCatching { Base64.getUrlDecoder().decode(parts[1]) }.getOrNull() ?: return null
            val payloadObj = runCatching { JsonParser.parseString(String(payloadBytes, Charsets.UTF_8)) }.getOrNull()
                ?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: return null
            val expSec = payloadObj.get("exp")
                ?.takeIf(JsonElement::isJsonPrimitive)
                ?.asJsonPrimitive
                ?.let { prim ->
                    runCatching { if (prim.isNumber) prim.asLong else prim.asString.trim().toLongOrNull() }.getOrNull()
                }
                ?.takeIf { it > 0L }
                ?: return null
            return expSec * 1_000L
        }

        private fun searchItems(jsonText: String): List<JsonObject> {
            val root = runCatching { JsonParser.parseString(jsonText) }.getOrNull() ?: return emptyList()
            val items = when {
                root.isJsonArray -> root.asJsonArray
                root.isJsonObject -> {
                    val obj = root.asJsonObject
                    obj.get("data")?.takeIf(JsonElement::isJsonObject)?.asJsonObject?.get("items")?.takeIf(JsonElement::isJsonArray)?.asJsonArray
                        ?: obj.get("tracks")?.takeIf(JsonElement::isJsonObject)?.asJsonObject?.get("items")?.takeIf(JsonElement::isJsonArray)?.asJsonArray
                        ?: obj.get("items")?.takeIf(JsonElement::isJsonArray)?.asJsonArray
                        ?: obj.get("data")?.takeIf(JsonElement::isJsonArray)?.asJsonArray
                }
                else -> null
            } ?: return emptyList()
            return items.mapNotNull { elem ->
                val raw = elem.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: return@mapNotNull null
                raw.get("item")?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: raw
            }
        }

        /**
         * Search results as candidates. Tidal keeps "Live", "Remix" and the like in a separate
         * `version` field; it joins the title here so the matcher can tell such recordings apart.
         */
        internal fun parseSearchCandidates(jsonText: String): List<SpotiFLACCandidate> {
            val candidates = SpotiFLACParsing.parseHiFiSearchResponse(jsonText)
            if (candidates.isEmpty()) return candidates
            val versions = searchItems(jsonText).mapNotNull { item ->
                val id = item.jsonStringOrId("id") ?: return@mapNotNull null
                val version = item.jsonString("version")?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
                id to version
            }.toMap()
            if (versions.isEmpty()) return candidates
            return candidates.map { candidate ->
                val version = versions[candidate.trackId]
                // Whole words: "Alive" does not already say "Live".
                val said = version != null &&
                    " ${SpotiFLACMatcher.cleanString(candidate.title)} ".contains(" ${SpotiFLACMatcher.cleanString(version)} ")
                if (version == null || said) {
                    candidate
                } else {
                    candidate.copy(title = "${candidate.title} ($version)")
                }
            }
        }

        /** Extracts Tidal track IDs from a search response that advertise `DOLBY_ATMOS` in `audioModes` or `mediaMetadata.tags`. */
        internal fun extractAtmosTrackIds(jsonText: String): Set<String> {
            val ids = HashSet<String>()
            for (item in searchItems(jsonText)) {
                val id = item.jsonStringOrId("id") ?: continue
                val hasAtmosMode = item.get("audioModes")
                    ?.takeIf(JsonElement::isJsonArray)?.asJsonArray
                    ?.any { it.isJsonPrimitive && it.asString.equals(QUALITY_DOLBY_ATMOS, ignoreCase = true) } == true
                val hasAtmosTag = item.get("mediaMetadata")
                    ?.takeIf(JsonElement::isJsonObject)?.asJsonObject
                    ?.get("tags")
                    ?.takeIf(JsonElement::isJsonArray)?.asJsonArray
                    ?.any { it.isJsonPrimitive && it.asString.equals(QUALITY_DOLBY_ATMOS, ignoreCase = true) } == true
                val qualityAtmos = item.jsonString("audioQuality").equals(QUALITY_DOLBY_ATMOS, ignoreCase = true)
                if (hasAtmosMode || hasAtmosTag || qualityAtmos) {
                    ids.add(id)
                }
            }
            return ids
        }

        /**
         * Pure parser for Tidal's `/tracks/{id}/playbackinfopostpaywall` JSON payload.
         * Supports native Dolby Atmos (`DOLBY_ATMOS`), `HI_RES_LOSSLESS`, and `LOSSLESS` across
         * both `application/vnd.tidal.bts` (direct URL JSON) and `application/dash+xml` (MPD).
         */
        internal fun parsePlaybackInfoResponse(
            jsonText: String,
            track: LosslessTrackMetadata,
            tidalTrack: SpotiFLACCandidate,
            requestedQuality: String,
            isSafeUrl: (String) -> Boolean,
        ): ResolvedLosslessAudio? {
            val root = runCatching { JsonParser.parseString(jsonText) }.getOrNull()
                ?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: return null
            val payload = root.get("data")?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: root

            val presentation = payload.jsonString("assetPresentation")?.uppercase(Locale.ROOT)
            if (presentation == "PREVIEW") return null

            val audioQuality = payload.jsonString("audioQuality")?.uppercase(Locale.ROOT) ?: requestedQuality
            val audioMode = payload.jsonString("audioMode")?.uppercase(Locale.ROOT)
                ?: if (audioQuality == QUALITY_DOLBY_ATMOS) QUALITY_DOLBY_ATMOS else null
            val payloadBitDepth = payload.jsonInt("bitDepth")?.takeIf { it in 8..32 }
            val defaultFlacBitDepth = payloadBitDepth ?: if (audioQuality == QUALITY_HI_RES_LOSSLESS) 24 else 16
            val sampleRate = payload.jsonInt("sampleRate")?.takeIf { it in 8_000..655_350 }
            val manifestMime = payload.jsonString("manifestMimeType").orEmpty().lowercase(Locale.ROOT)
            val manifestB64 = payload.jsonString("manifest")?.replace(Regex("\\s+"), "") ?: return null
            val decodedBytes = runCatching { Base64.getDecoder().decode(manifestB64) }.getOrNull() ?: return null
            val decodedText = String(decodedBytes, Charsets.UTF_8).trim()
            if (decodedText.isEmpty()) return null

            val resolvedIsrc = tidalTrack.isrc ?: SpotiFLACMatcher.normalizeIsrc(track.isrc)
            val durationMs = tidalTrack.durationMs.takeIf { it > 0L } ?: track.durationMs.takeIf { it > 0L }
            val trackKeyId = track.trackId.takeIf { it.isNotBlank() } ?: "tidal_${tidalTrack.trackId}"

            // 1. Direct URL JSON manifest (`application/vnd.tidal.bts`).
            if (manifestMime.contains("tidal.bts") || decodedText.startsWith("{")) {
                val manifestObj = runCatching { JsonParser.parseString(decodedText) }.getOrNull()
                    ?.takeIf(JsonElement::isJsonObject)?.asJsonObject ?: return null
                val encryption = manifestObj.jsonString("encryptionType").orEmpty()
                if (encryption.isNotEmpty() && !encryption.equals("NONE", ignoreCase = true)) {
                    return null
                }
                val directUrl = manifestObj.get("urls")
                    ?.takeIf(JsonElement::isJsonArray)?.asJsonArray
                    ?.firstOrNull()
                    ?.takeIf(JsonElement::isJsonPrimitive)
                    ?.asString
                    ?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: return null
                if (!isSafeUrl(directUrl)) return null
                val rawMime = manifestObj.jsonString("mimeType")?.takeIf { it.isNotBlank() }
                val rawCodecs = manifestObj.jsonString("codecs")?.takeIf { it.isNotBlank() }
                val atmosMime = DolbyAtmosRoutingPolicy.canonicalAtmosMimeType(rawMime, rawCodecs, audioMode)
                if (atmosMime == null && isLossyAacFormat(rawMime, rawCodecs)) return null
                if (requestedQuality.equals(QUALITY_DOLBY_ATMOS, ignoreCase = true) && atmosMime == null) {
                    return null
                }
                val containerMime = rawMime ?: atmosMime ?: ResolvedLosslessAudio.MIME_FLAC
                val codecMime = atmosMime ?: ResolvedLosslessAudio.MIME_FLAC
                return ResolvedLosslessAudio(
                    streamUrl = directUrl,
                    mimeType = containerMime,
                    providerId = ADAPTER_ID,
                    isrc = resolvedIsrc,
                    bitDepth = if (atmosMime != null) payloadBitDepth else defaultFlacBitDepth,
                    sampleRateHz = sampleRate ?: if (atmosMime != null) 48_000 else 44_100,
                    channels = if (atmosMime != null) 6 else 2,
                    durationMs = durationMs,
                    headers = mapOf("User-Agent" to ResolvedLosslessAudio.DEFAULT_USER_AGENT),
                    cacheKey = LosslessStreamCache.losslessKeyFor(trackKeyId),
                    audioCodecMimeType = codecMime,
                    codecs = rawCodecs,
                    providerTrackId = tidalTrack.trackId,
                )
            }

            // 2. DASH MPD XML manifest (`application/dash+xml`, e.g. DOLBY_ATMOS or HI_RES_LOSSLESS fMP4 FLAC).
            if (manifestMime.contains("dash+xml") || decodedText.contains("<MPD")) {
                // Protected streams are not ours to play: the song goes to the next source.
                if (CONTENT_PROTECTION_REGEX.containsMatchIn(decodedText)) return null
                val parsedMpd = parseDashMpdManifest(decodedText) ?: return null
                val atmosMime = DolbyAtmosRoutingPolicy.canonicalAtmosMimeType(
                    mimeType = parsedMpd.mimeType,
                    codecs = parsedMpd.codecs,
                    audioMode = audioMode,
                )
                if (atmosMime == null && isLossyAacFormat(parsedMpd.mimeType, parsedMpd.codecs)) return null
                if (requestedQuality.equals(QUALITY_DOLBY_ATMOS, ignoreCase = true) && atmosMime == null) {
                    return null
                }
                val codecMime = atmosMime ?: ResolvedLosslessAudio.MIME_FLAC
                val effectiveBitDepth = if (atmosMime != null) payloadBitDepth else defaultFlacBitDepth
                val effectiveChannels = if (atmosMime != null) 6 else 2

                // Single-file <BaseURL> MPD without SegmentTemplate can stream directly as a regular URL.
                if (parsedMpd.directBaseUrl != null && parsedMpd.segmentUrls.isEmpty()) {
                    if (!isSafeUrl(parsedMpd.directBaseUrl)) return null
                    return ResolvedLosslessAudio(
                        streamUrl = parsedMpd.directBaseUrl,
                        mimeType = parsedMpd.mimeType ?: atmosMime ?: ResolvedLosslessAudio.MIME_FLAC,
                        providerId = ADAPTER_ID,
                        isrc = resolvedIsrc,
                        bitDepth = effectiveBitDepth,
                        sampleRateHz = sampleRate ?: parsedMpd.audioSamplingRate ?: if (atmosMime != null) 48_000 else 44_100,
                        channels = effectiveChannels,
                        durationMs = durationMs,
                        headers = mapOf("User-Agent" to ResolvedLosslessAudio.DEFAULT_USER_AGENT),
                        cacheKey = LosslessStreamCache.losslessKeyFor(trackKeyId),
                        audioCodecMimeType = codecMime,
                        codecs = parsedMpd.codecs,
                        providerTrackId = tidalTrack.trackId,
                    )
                }

                if (parsedMpd.segmentUrls.isEmpty() || !parsedMpd.segmentUrls.all(isSafeUrl)) {
                    return null
                }
                return ResolvedLosslessAudio(
                    streamUrl = "${ResolvedLosslessAudio.SYNTHETIC_DASH_SCHEME}${tidalTrack.trackId}",
                    mimeType = ResolvedLosslessAudio.MIME_DASH_MPD,
                    providerId = ADAPTER_ID,
                    isrc = resolvedIsrc,
                    bitDepth = effectiveBitDepth,
                    sampleRateHz = sampleRate ?: parsedMpd.audioSamplingRate,
                    channels = effectiveChannels,
                    durationMs = durationMs,
                    headers = mapOf("User-Agent" to ResolvedLosslessAudio.DEFAULT_USER_AGENT),
                    dashManifestXml = decodedText,
                    dashSegmentUrls = parsedMpd.segmentUrls,
                    audioCodecMimeType = codecMime,
                    codecs = parsedMpd.codecs,
                    providerTrackId = tidalTrack.trackId,
                )
            }

            return null
        }

        private fun isLossyAacFormat(mimeType: String?, codecs: String?): Boolean {
            val mime = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT).orEmpty()
            val codec = codecs?.lowercase(Locale.ROOT).orEmpty()
            if (mime == "audio/aac" || mime == "audio/mp4a-latm" || mime == "audio/mpeg") return true
            return codec.contains("mp4a") || codec == "aac"
        }

        internal data class ParsedDashMpd(
            val mimeType: String?,
            val codecs: String?,
            val audioSamplingRate: Int?,
            val directBaseUrl: String?,
            val segmentUrls: List<String>,
        )

        private val CONTENT_PROTECTION_REGEX = Regex("<(?:\\w+:)?ContentProtection\\b", RegexOption.IGNORE_CASE)
        private val BASE_URL_REGEX = Regex("<BaseURL[^>]*>([^<]+)</BaseURL>", RegexOption.IGNORE_CASE)
        private val SEGMENT_TEMPLATE_REGEX = Regex("<SegmentTemplate\\b([^>]*)/?>", RegexOption.IGNORE_CASE)
        private val SEGMENT_S_REGEX = Regex("<S\\b([^>]*)/?>", RegexOption.IGNORE_CASE)
        private val REPRESENTATION_REGEX = Regex("<Representation\\b([^>]*)>", RegexOption.IGNORE_CASE)
        private val ADAPTATION_SET_REGEX = Regex("<AdaptationSet\\b([^>]*)>", RegexOption.IGNORE_CASE)

        /**
         * Pure XML parser for Tidal's `application/dash+xml` MPD manifests (handles `<BaseURL>`
         * as well as `<SegmentTemplate initialization=... media=... startNumber=...>` + `<SegmentTimeline>`).
         */
        internal fun parseDashMpdManifest(xml: String): ParsedDashMpd? {
            if (!xml.contains("<MPD", ignoreCase = true)) return null
            val repAttrs = REPRESENTATION_REGEX.find(xml)?.groupValues?.getOrNull(1).orEmpty()
            val adaptAttrs = ADAPTATION_SET_REGEX.find(xml)?.groupValues?.getOrNull(1).orEmpty()
            val mimeType = xmlAttr(repAttrs, "mimeType") ?: xmlAttr(adaptAttrs, "mimeType")
            val codecs = xmlAttr(repAttrs, "codecs") ?: xmlAttr(adaptAttrs, "codecs")
            val sampleRate = (xmlAttr(repAttrs, "audioSamplingRate") ?: xmlAttr(adaptAttrs, "audioSamplingRate"))
                ?.toIntOrNull()
                ?.takeIf { it in 8_000..655_350 }
            val repId = xmlAttr(repAttrs, "id").orEmpty()

            val baseUrl = BASE_URL_REGEX.find(xml)?.groupValues?.getOrNull(1)?.let(::unescapeXml)?.trim()
                ?.takeIf { it.isNotEmpty() }

            val templateMatch = SEGMENT_TEMPLATE_REGEX.find(xml)
            if (templateMatch == null) {
                return if (baseUrl != null) {
                    ParsedDashMpd(
                        mimeType = mimeType,
                        codecs = codecs,
                        audioSamplingRate = sampleRate,
                        directBaseUrl = baseUrl,
                        segmentUrls = emptyList(),
                    )
                } else {
                    null
                }
            }

            val tmplAttrs = templateMatch.groupValues[1]
            val initialization = xmlAttr(tmplAttrs, "initialization")?.let(::unescapeXml)
            val media = xmlAttr(tmplAttrs, "media")?.let(::unescapeXml)
            val startNumber = xmlAttr(tmplAttrs, "startNumber")?.toIntOrNull() ?: 1

            val segmentUrls = ArrayList<String>()
            if (!initialization.isNullOrBlank()) {
                resolveMpdUrl(baseUrl, initialization.replace("\$RepresentationID\$", repId))
                    ?.let { segmentUrls.add(it) }
            }

            if (!media.isNullOrBlank()) {
                var totalSegments = 0
                for (sMatch in SEGMENT_S_REGEX.findAll(xml)) {
                    val sAttrs = sMatch.groupValues[1]
                    val repeat = xmlAttr(sAttrs, "r")?.toIntOrNull() ?: 0
                    totalSegments += 1 + repeat.coerceAtLeast(0)
                    if (totalSegments > MAX_DASH_SEGMENTS) break
                }
                if (totalSegments == 0) totalSegments = 1
                val cappedSegments = totalSegments.coerceAtMost(MAX_DASH_SEGMENTS)
                for (i in 0 until cappedSegments) {
                    val num = startNumber + i
                    val filled = media
                        .replace("\$RepresentationID\$", repId)
                        .replace("\$Number\$", num.toString())
                    resolveMpdUrl(baseUrl, filled)?.let { segmentUrls.add(it) }
                }
            }

            if (segmentUrls.isEmpty()) return null
            return ParsedDashMpd(
                mimeType = mimeType,
                codecs = codecs,
                audioSamplingRate = sampleRate,
                directBaseUrl = baseUrl,
                segmentUrls = segmentUrls,
            )
        }

        /** Almost nine hours of music, and still fewer than [MAX_VERIFIED_URLS]. */
        private const val MAX_DASH_SEGMENTS = 8_000

        private fun xmlAttr(attrs: String, name: String): String? {
            val regex = Regex("""\b$name\s*=\s*["']([^"']*)["']""", RegexOption.IGNORE_CASE)
            return regex.find(attrs)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
        }

        private fun unescapeXml(raw: String): String = raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")

        private fun resolveMpdUrl(baseUrl: String?, candidate: String): String? {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("https://", ignoreCase = true) || trimmed.startsWith("http://", ignoreCase = true)) {
                return trimmed
            }
            val base = baseUrl?.toHttpUrlOrNull() ?: return null
            return base.resolve(trimmed)?.toString()
        }
    }
}

/**
 * Enriches sparse track metadata (missing title, artist, or duration) by ISRC on-device via Ktor.
 */
class DeezerIsrcMetadataEnricher(
    private val baseUrl: String = SpotiFLACClient.DEFAULT_DEEZER_BASE_URL,
    private val now: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    private var cooldownUntilMs = 0L

    suspend fun enrichIfNeeded(
        track: LosslessTrackMetadata,
        httpClient: HttpClient,
    ): LosslessTrackMetadata {
        val isrc = SpotiFLACMatcher.normalizeIsrc(track.isrc) ?: return track
        if (track.title.isNotBlank() && track.artist.isNotBlank() && track.durationMs > 0L) return track
        if (now() < cooldownUntilMs) return track

        val body = try {
            ktorGetText(
                httpClient = httpClient,
                url = "${baseUrl.trimEnd('/')}/2.0/track/isrc:$isrc",
                onCooldown = { cooldownUntilMs = now() + COOLDOWN_MS },
            )
        } catch (_: CatalogTroubleException) {
            null // Only extra details: the lookup goes on with what is known.
        } ?: return track
        val parsed = SpotiFLACParsing.parseDeezerTrack(body) ?: return track
        return track.copy(
            title = track.title.ifBlank { parsed.title },
            artist = track.artist.ifBlank { parsed.artist },
            album = track.album ?: parsed.album,
            durationMs = if (track.durationMs > 0L) track.durationMs else parsed.durationMs,
            isrc = isrc,
        )
    }

    fun clearState() {
        cooldownUntilMs = 0L
    }

    private companion object {
        const val COOLDOWN_MS = 60L * 1_000L
    }
}

/**
 * Built-in on-device adapter for Monochrome direct FLAC track streaming (`tracks.monochrome.st`).
 */
class MonochromeCatalogAdapter(
    private val baseUrl: String = SpotiFLACClient.DEFAULT_MONOCHROME_BASE_URL,
    override val allowedHostSuffixes: Set<String> = setOf("monochrome.st"),
    private val allowLoopbackForTests: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
) : LosslessCatalogAdapter {

    override val adapterId: String = "monochrome"

    @Volatile
    private var hostCooldownUntilMs = 0L

    @Volatile
    private var audioRefusedUntilMs = 0L

    override suspend fun resolve(
        track: LosslessTrackMetadata,
        httpClient: HttpClient,
    ): ResolvedLosslessAudio? {
        val currentMs = now()
        if (currentMs < audioRefusedUntilMs) return null
        if (currentMs < hostCooldownUntilMs) throw CatalogTroubleException("The source is resting after trouble")

        val query = track.toLegacyQuery()
        SpotiFLACMatcher.normalizeIsrc(track.isrc)?.let { isrc ->
            val exact = SpotiFLACMatcher.selectBestCandidate(search("isrc:$isrc", httpClient), query)
            if (exact != null) return toResolvedAudio(track, exact)
        }

        for (term in buildSearchQueries(track)) {
            currentCoroutineContext().ensureActive()
            val best = SpotiFLACMatcher.selectBestCandidate(search(term, httpClient), query)
            if (best != null) return toResolvedAudio(track, best)
        }
        return null
    }

    override fun isSafeAudioUrl(url: String): Boolean {
        if (allowLoopbackForTests && url.startsWith("http://127.0.0.1:")) return true
        return CloudStreamSecurity.isSafeRemoteStreamUrl(url, allowedHostSuffixes)
    }

    override fun onStreamRefused(url: String, statusCode: Int) {
        if (statusCode == 401 || statusCode == 403) {
            audioRefusedUntilMs = now() + AUDIO_REFUSED_COOLDOWN_MS
        }
    }

    override fun clearState() {
        hostCooldownUntilMs = 0L
        audioRefusedUntilMs = 0L
    }

    private suspend fun search(term: String, httpClient: HttpClient): List<SpotiFLACCandidate> {
        val encoded = urlEncode(term).takeIf { it.isNotEmpty() } ?: return emptyList()
        val url = "${baseUrl.trimEnd('/')}/search/tracks?q=$encoded&limit=$SEARCH_LIMIT"
        val body = ktorGetText(
            httpClient = httpClient,
            url = url,
            onCooldown = { hostCooldownUntilMs = now() + HOST_COOLDOWN_MS },
        ) ?: return emptyList()
        return SpotiFLACParsing.parseMonochromeSearchTracks(body)
    }

    private fun toResolvedAudio(
        track: LosslessTrackMetadata,
        candidate: SpotiFLACCandidate,
    ): ResolvedLosslessAudio? {
        val streamUrl = SpotiFLACParsing.monochromeTrackStreamUrl(baseUrl, candidate.trackId)
        if (!isSafeAudioUrl(streamUrl)) return null
        return ResolvedLosslessAudio(
            streamUrl = streamUrl,
            mimeType = ResolvedLosslessAudio.MIME_FLAC,
            providerId = adapterId,
            isrc = candidate.isrc ?: SpotiFLACMatcher.normalizeIsrc(track.isrc),
            bitDepth = 16,
            sampleRateHz = 44_100,
            durationMs = candidate.durationMs.takeIf { it > 0L },
            headers = mapOf("User-Agent" to ResolvedLosslessAudio.DEFAULT_USER_AGENT),
            cacheKey = track.trackId.takeIf { it.isNotBlank() }?.let(LosslessStreamCache::losslessKeyFor),
            providerTrackId = candidate.trackId,
        )
    }

    private companion object {
        const val SEARCH_LIMIT = 6
        const val HOST_COOLDOWN_MS = 60L * 1_000L
        const val AUDIO_REFUSED_COOLDOWN_MS = 30L * 60L * 1_000L
    }
}

/**
 * Pluggable OpenAPI / Tidal-HiFi compatible catalog adapter using Ktor [HttpClient].
 * Supports a user-configured **Custom HiFi Endpoint URL** from Settings via [customEndpointProvider]
 * in addition to any programmatic [baseUrls].
 */
class HiFiOpenApiCatalogAdapter(
    private val baseUrls: List<String> = SpotiFLACClient.DEFAULT_HIFI_BASE_URLS,
    private val customEndpointProvider: () -> String? = { null },
    override val allowedHostSuffixes: Set<String> = setOf("tidal.com"),
    private val allowLoopbackForTests: Boolean = false,
    private val now: () -> Long = System::currentTimeMillis,
) : LosslessCatalogAdapter {

    override val adapterId: String = "hifi_openapi"
    private val hostCooldownUntil = ConcurrentHashMap<String, Long>()

    override suspend fun resolve(
        track: LosslessTrackMetadata,
        httpClient: HttpClient,
    ): ResolvedLosslessAudio? {
        val endpoints = buildList {
            customEndpointProvider()?.takeIf { it.isNotBlank() }?.let(::add)
            addAll(baseUrls)
        }.distinct()
        if (endpoints.isEmpty()) return null

        var trouble: CatalogTroubleException? = null
        for (baseUrl in endpoints) {
            currentCoroutineContext().ensureActive()
            val until = hostCooldownUntil[baseUrl]
            if (until != null && now() < until) {
                trouble = CatalogTroubleException("The source is resting after trouble")
                continue
            }
            try {
                resolveAt(baseUrl, track, httpClient)?.let { return it }
            } catch (e: CatalogTroubleException) {
                trouble = e
            }
        }
        // "Couldn't ask" must not be remembered as "doesn't have it".
        trouble?.let { throw it }
        return null
    }

    private suspend fun resolveAt(baseUrl: String, track: LosslessTrackMetadata, httpClient: HttpClient): ResolvedLosslessAudio? {
        val query = track.toLegacyQuery()
        val normalizedIsrc = SpotiFLACMatcher.normalizeIsrc(track.isrc)
        val trimmedBase = baseUrl.trimEnd('/')
        val rest = { hostCooldownUntil[baseUrl] = now() + HOST_COOLDOWN_MS }
        val candidates = ArrayList<SpotiFLACCandidate>()

        if (normalizedIsrc != null) {
            ktorGetText(httpClient, url = "$trimmedBase/search/?i=$normalizedIsrc", onCooldown = rest)
                ?.let { candidates.addAll(SpotiFLACParsing.parseHiFiSearchResponse(it)) }
        }

        if (SpotiFLACMatcher.selectBestCandidate(candidates, query) == null) {
            for (term in buildSearchQueries(track)) {
                val body = ktorGetText(httpClient, url = "$trimmedBase/search/?s=${urlEncode(term)}", onCooldown = rest) ?: continue
                candidates.addAll(SpotiFLACParsing.parseHiFiSearchResponse(body))
                if (SpotiFLACMatcher.selectBestCandidate(candidates, query) != null) break
            }
        }

        val chosen = SpotiFLACMatcher.selectBestCandidate(candidates, query) ?: return null
        for (quality in listOf("HI_RES_LOSSLESS", "LOSSLESS")) {
            currentCoroutineContext().ensureActive()
            val trackBody = ktorGetText(
                httpClient = httpClient,
                url = "$trimmedBase/track/?id=${urlEncode(chosen.trackId)}&quality=$quality",
                onCooldown = rest,
            ) ?: continue

            val parsed = SpotiFLACParsing.parseHiFiStreamResponse(
                jsonText = trackBody,
                fallbackTrackId = chosen.trackId,
                isrc = chosen.isrc ?: normalizedIsrc,
            )
            if (parsed != null && isSafeForEndpoint(parsed.url, trimmedBase)) {
                val audio = ResolvedLosslessAudio(
                    streamUrl = parsed.url,
                    mimeType = parsed.mimeType,
                    providerId = adapterId,
                    isrc = parsed.isrc,
                    bitDepth = parsed.bitDepth,
                    sampleRateHz = parsed.sampleRateHz,
                    durationMs = parsed.durationMs ?: chosen.durationMs.takeIf { it > 0L },
                    headers = mapOf("User-Agent" to parsed.userAgent),
                    cacheKey = track.trackId.takeIf { it.isNotBlank() }?.let(LosslessStreamCache::losslessKeyFor),
                    providerTrackId = chosen.trackId,
                )
                if (track.allows(audio)) return audio
                continue
            }

            // Fallback: handle DASH MPD manifests returned by HI_RES_LOSSLESS OpenAPI endpoints.
            val dashResolved = TidalCatalogAdapter.parsePlaybackInfoResponse(
                jsonText = trackBody,
                track = track,
                tidalTrack = chosen,
                requestedQuality = quality,
                isSafeUrl = { url -> isSafeForEndpoint(url, trimmedBase) },
            )
            if (dashResolved != null && track.allows(dashResolved)) {
                return dashResolved.copy(providerId = adapterId)
            }
        }
        return null
    }

    private fun isSafeForEndpoint(url: String, endpoint: String): Boolean {
        if (allowLoopbackForTests && url.startsWith("http://127.0.0.1:")) return true
        if (CloudStreamSecurity.isSafeRemoteStreamUrl(url, allowedHostSuffixes)) return true
        return RemoteLosslessCatalogClient.isSafeStreamUrl(url, endpoint)
    }

    override fun isSafeAudioUrl(url: String): Boolean {
        if (allowLoopbackForTests && url.startsWith("http://127.0.0.1:")) return true
        if (CloudStreamSecurity.isSafeRemoteStreamUrl(url, allowedHostSuffixes)) return true
        val custom = customEndpointProvider()
        if (!custom.isNullOrBlank() && RemoteLosslessCatalogClient.isSafeStreamUrl(url, custom)) {
            return true
        }
        return false
    }

    override fun clearState() {
        hostCooldownUntil.clear()
    }

    private companion object {
        const val HOST_COOLDOWN_MS = 60L * 1_000L
    }
}

private fun JsonObject.jsonString(name: String): String? =
    get(name)?.takeIf(JsonElement::isJsonPrimitive)?.asString?.trim()

private fun JsonObject.jsonStringOrId(name: String): String? {
    val prim = get(name)?.takeIf(JsonElement::isJsonPrimitive)?.asJsonPrimitive ?: return null
    return when {
        prim.isString -> prim.asString.trim().takeIf { it.isNotEmpty() }
        prim.isNumber -> runCatching { prim.asBigInteger.toString() }.getOrNull()
        else -> null
    }
}

private fun JsonObject.jsonInt(name: String): Int? {
    val prim = get(name)?.takeIf(JsonElement::isJsonPrimitive)?.asJsonPrimitive ?: return null
    return runCatching { if (prim.isNumber) prim.asInt else prim.asString.trim().toIntOrNull() }.getOrNull()
}

private fun LosslessTrackMetadata.toLegacyQuery(): SpotiFLACTrackQuery =
    SpotiFLACTrackQuery(
        spotifyId = trackId,
        title = title,
        artist = artist,
        album = album,
        durationMs = durationMs,
        isrc = isrc,
    )

private fun buildSearchQueries(track: LosslessTrackMetadata): List<String> {
    val title = track.title.trim()
    if (title.isEmpty()) return emptyList()
    val mainArtist = track.artist.split(',', ';', '&', '/').firstOrNull()?.trim().orEmpty()
    val queries = ArrayList<String>(2)
    if (mainArtist.isNotEmpty()) queries.add("$mainArtist $title")
    queries.add(title)
    return queries
}

private fun urlEncode(value: String): String =
    runCatching { URLEncoder.encode(value, Charsets.UTF_8.name()) }.getOrDefault("")

/** Whether the lookup may use [audio] at all: the quality setting's limit, and one plain file where that was asked for. */
private fun LosslessTrackMetadata.allows(audio: ResolvedLosslessAudio): Boolean {
    if (singleFileOnly && audio.isDashManifest) return false
    val rate = audio.sampleRateHz
    return audio.isDolbyAtmos || maxSampleRateHz == null || rate == null || rate <= maxSampleRateHz
}

/** A source could not say whether it has the song (offline, busy, resting). */
class CatalogTroubleException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** The body of [url], or null when the source says no. Throws [CatalogTroubleException] when it could not be asked. */
private suspend fun ktorGetText(
    httpClient: HttpClient,
    url: String,
    onCooldown: () -> Unit,
): String? {
    val (code, body) = try {
        val response = httpClient.get(url) {
            header("Accept", "application/json")
            header("User-Agent", ResolvedLosslessAudio.DEFAULT_USER_AGENT)
        }
        response.status.value to response.bodyAsText()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        currentCoroutineContext().ensureActive()
        onCooldown()
        throw CatalogTroubleException("The source could not be reached", e)
    }
    if (code == 429 || code >= 500) {
        onCooldown()
        throw CatalogTroubleException("The source answered HTTP $code")
    }
    return body.takeIf { code in 200..299 && it.isNotBlank() }
}
