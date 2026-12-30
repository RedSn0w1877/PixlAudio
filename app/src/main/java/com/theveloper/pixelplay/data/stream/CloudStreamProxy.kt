package com.theveloper.pixelplay.data.stream

import android.net.Uri
import android.os.SystemClock
import com.theveloper.pixelplay.data.diagnostics.StreamStartTimings
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.server.application.call
import io.ktor.server.cio.CIO
import io.ktor.server.cio.CIOApplicationEngine
import io.ktor.server.engine.EmbeddedServer
import io.ktor.server.engine.embeddedServer
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondBytesWriter
import io.ktor.server.routing.get
import io.ktor.server.routing.routing
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.theveloper.pixelplay.data.youtube.awaitYouTubeResponse
import java.io.ByteArrayInputStream
import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.Request
import timber.log.Timber
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * Request header that marks a proxy request that is not the player (the offline/auto-cache
 * download), so the stream-start timings can tell them apart. Never sent upstream.
 */
internal const val PROXY_PURPOSE_HEADER = "X-PixelPlay-Purpose"
internal const val PROXY_PURPOSE_DOWNLOAD = "download"

/** A download as well, but one the listener asked for. */
internal const val PROXY_PURPOSE_ASKED = "asked-download"

/**
 * The host of a Listen Party reads the song for its guests. Like a download, but it has to be the very file the host hears:
 * another edition of the song has other silence at its start, and the phones would not play together.
 */
internal const val PROXY_PURPOSE_PARTY = "party"

/** Marks a lookup for a song that is only coming up: nobody is waiting for it, so it may take its time. */
internal object WarmUpLookup : AbstractCoroutineContextElement(WarmUpKey)

internal object WarmUpKey : CoroutineContext.Key<WarmUpLookup>

/**
 * Abstract base class for local HTTP proxy servers that stream cloud music audio.
 *
 * Subclasses define the route, ID type, validation, allowed hosts, and URL resolution.
 * The base class handles the full Ktor CIO server lifecycle, URL caching, and OkHttp
 * proxying with security checks via [CloudStreamSecurity].
 *
 * @param K The song identifier type (e.g. [String] for QQ Music songMid, [Long] for Netease songId)
 */
abstract class CloudStreamProxy<K : Any>(
    private val okHttpClient: OkHttpClient
) {
    // ─── Subclass Configuration ────────────────────────────────────────

    protected abstract val allowedHostSuffixes: Set<String>
    protected abstract val cacheExpirationMs: Long
    protected abstract val proxyTag: String

    /** Route path registered with Ktor, e.g. "/qqmusic/{songMid}" */
    protected abstract val routePath: String
    /** The parameter name inside the route path, e.g. "songMid" */
    protected abstract val routeParamName: String
    /** URI scheme this proxy handles, e.g. "qqmusic" or "netease" */
    protected abstract val uriScheme: String
    /** URL path prefix for proxy URLs, e.g. "/qqmusic" or "/netease" */
    protected abstract val routePrefix: String

    /** Parse the raw route parameter string into the typed ID, or null if invalid */
    protected abstract fun parseRouteParam(value: String): K?
    /** Validate whether the given ID is acceptable */
    protected abstract fun validateId(id: K): Boolean
    /** Convert the ID to a string for use in URLs */
    protected abstract fun formatIdForUrl(id: K): String
    /** Resolve the actual streaming URL for the given song ID */
    protected abstract suspend fun resolveStreamUrl(id: K): String?

    // ─── Server State ──────────────────────────────────────────────────

    private var server: EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration>? = null
    private val serverPort = MutableStateFlow(0)
    private val actualPort: Int get() = serverPort.value
    private val proxyScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var startJob: Job? = null

    private val urlCache = StreamUrlCache<K>(signedExpiryMs = { url ->
        StreamItag.expireFromUrl(url)?.let { it * 1000L - 60_000L }
    })
    private val urlPrefetcher = StreamUrlPrefetcher<K>(
        scope = proxyScope,
        resolve = { id ->
            urlCache.getOrResolve(id, minOf(cacheExpirationMs, SPECULATIVE_URL_TTL_MS), SPECULATIVE_REFRESH_WITHIN_MS) {
                withContext(WarmUpLookup) { withTimeoutOrNull(25_000L) { resolveStreamUrl(id) } }
            }
            Unit
        },
        onFailure = { Timber.d(it, "$proxyTag next-track preparation failed") }
    )

    private companion object {
        // Bounded requests avoid CDN throttling without throwing away healthy signed
        // URLs every 600 KB. Refresh only on expiry or a real upstream rejection.
        const val UPSTREAM_CHUNK_SIZE = 512_000L
        const val MAX_UPSTREAM_ATTEMPTS = 4

        // The bounds for what a subclass may ask for (upstreamChunkSize / upstreamParallelism), and the
        // download pieces, are in UpstreamPiecePolicy: a parallel stream holds at most
        // MAX_PARALLELISM × its piece size in memory.

        /** What [acceptStreamHead] sees: enough for any audio container's signature and FLAC's STREAMINFO. */
        const val STREAM_HEAD_BYTES = 64L

        // A warmed-up URL for an upcoming song lives 10 minutes (was 2): with 2 a 4-minute
        // song resolved its successor about twice. The signed `expire` (minus a minute) still
        // caps it, and a 403 after a Wi-Fi/cellular switch refreshes it in one round trip.
        const val SPECULATIVE_URL_TTL_MS = 10 * 60_000L

        // Every source has had its turn by then, or the network doesn't carry anything.
        const val LOOKUP_TIMEOUT_MS = 15_000L

        // Starting one song asks up to four times within a moment (how to read it, where, twice in the request).
        const val FAILED_LOOKUP_MS = 1_500L

        // The warm-up re-checks the next songs every 60 s: a URL with less than two minutes left is
        // resolved again then, so the transition never lands on one that lapsed in between.
        const val SPECULATIVE_REFRESH_WITHIN_MS = 2 * 60_000L
    }

    // ─── Public API ────────────────────────────────────────────────────

    fun isReady(): Boolean = actualPort > 0

    /**
     * The `itag` of the stream URL cached for [id] right now (the upstream URL's own query parameter), or null when no
     * URL is cached or it names none. Never resolves and never touches the network. A Spatial audio job names the stream
     * its audio came from (`library.source.itag`, cloud-audio-spec §6.2 step 3): the stream this phone plays.
     */
    fun cachedStreamItag(id: K): Int? = urlCache.peek(id)?.let(StreamItag::fromUrl)

    /**
     * For the Cast relay: resolves [id]'s stream now (matching first when needed, as a play would) and
     * returns the content type it will be served as, or null when nothing resolves. Starts no server;
     * the URL lands in the same cache the player and the relay's own request use.
     */
    suspend fun prepareForRelay(id: K): String? {
        if (!validateId(id)) return null
        val url = try {
            getOrFetchStreamUrl(id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.d(e, "$proxyTag relay preparation failed")
            null
        }
        if (url.isNullOrBlank() || !isSafeUpstreamUrl(url)) return null
        return contentTypeFor(id, url)
    }

    /** The content type of the stream URL cached for [id] right now; null when none is cached. No network. */
    fun cachedContentType(id: K): String? {
        if (!validateId(id)) return null
        val url = urlCache.peek(id) ?: return null
        return contentTypeFor(id, url)
    }

    private fun contentTypeFor(id: K, url: String): String {
        val resolved = resolveResponseContentType(id, url, null).withoutParameters()
        if (resolved != ContentType.Audio.Any) return resolved.toString()
        return StreamContentTypes.ofUrl(url)
    }

    @Synchronized
    fun startIfNeeded() {
        if (isReady() || startJob?.isActive == true) return
        start()
    }

    suspend fun awaitReady(timeoutMs: Long = 10_000L): Boolean {
        if (isReady()) return true
        return withTimeoutOrNull(timeoutMs) { serverPort.first { it > 0 }; true } ?: false
    }

    suspend fun ensureReady(timeoutMs: Long = 10_000L): Boolean {
        startIfNeeded()
        return awaitReady(timeoutMs)
    }

    /**
     * Resolve only the next queued track's URL while playback is already underway.
     * This never requests audio or starts the HTTP server. Pass null to cancel when
     * paused/stopped; signed URLs and the normal foreground request share one cache.
     */
    fun prefetchStreamUrl(id: K?) {
        urlPrefetcher.prefetch(id?.takeIf(::validateId))
    }

    /**
     * Streaming speed R3: resolve the upcoming songs' URLs (matching first when needed) one
     * after another, the next song first. The same list again is a no-op while it runs; a
     * different list replaces it; an empty list cancels. No audio, no server start.
     */
    fun prefetchStreamUrls(ids: List<K>) {
        urlPrefetcher.prefetch(ids.filter(::validateId))
    }

    fun getProxyUrl(id: K): String {
        if (actualPort == 0) return ""
        if (!validateId(id)) return ""
        return "http://127.0.0.1:$actualPort$routePrefix/${formatIdForUrl(id)}"
    }

    /**
     * Parse a cloud URI (e.g. "qqmusic://xxxx" or "netease://12345") and return
     * the local proxy URL. Returns null if the URI doesn't match this proxy's scheme.
     */
    fun resolveUri(uriString: String): String? {
        val uri = Uri.parse(uriString)
        if (uri.scheme != uriScheme) return null
        val rawId = extractIdFromUri(uri) ?: return null
        val id = parseRouteParam(rawId) ?: return null
        if (!validateId(id)) return null
        return getProxyUrl(id)
    }

    @Synchronized
    fun start() {
        if (isReady() || startJob?.isActive == true) return
        startJob?.cancel()
        startJob = proxyScope.launch {
            try {
                // Same monitor as start()/stop(): a stop() that lands while this job is binding
                // would otherwise find `server` still null, leave the new server running with
                // the port published, and a start() right after it would bind a second one
                // (the first never stopped). Under the lock the job either completes before
                // stop() sees it, or is cancelled before it binds anything.
                synchronized(this@CloudStreamProxy) {
                    ensureActive()
                    if (server != null) return@synchronized
                    val freePort = ServerSocket(0).use { it.localPort }
                    val createdServer = createServer(freePort)
                    createdServer.start(wait = false)
                    server = createdServer
                    serverPort.value = freePort
                    Timber.d("$proxyTag started on port $actualPort")
                }
            } catch (_: CancellationException) {
                Timber.d("$proxyTag start cancelled")
            } catch (e: Exception) {
                Timber.e(e, "Failed to start $proxyTag")
            }
        }
    }

    @Synchronized
    fun stop() {
        urlPrefetcher.prefetch(null)
        startJob?.cancel()
        startJob = null
        proxyScope.coroutineContext.cancelChildren()
        val stopping = server
        server = null
        serverPort.value = 0
        urlCache.clear()
        if (stopping != null) {
            // Ktor's stop() is a runBlocking call that waits out the grace period while a
            // response is still open (a paused player leaves its writer suspended on a full
            // channel). release() runs from MusicService.onDestroy on the main thread, so
            // it must not wait here.
            Thread({
                runCatching { stopping.stop(1000, 2000) }
                    .onFailure { Timber.w(it, "$proxyTag server stop failed") }
            }, "$proxyTag-stop").apply { isDaemon = true }.start()
        }
        Timber.d("$proxyTag stopped")
    }

    // ─── Overridable Hooks ─────────────────────────────────────────────

    /** Extract the raw ID string from a parsed URI. Override for custom URI layouts. */
    protected open fun extractIdFromUri(uri: Uri): String? = uri.host

    /**
     * Extra headers to send when fetching the upstream audio.
     *
     * Some CDNs tie a stream URL to the client that requested it and answer 403 to anyone
     * else, so the subclass has to be able to reproduce the original request's identity.
     *
     * Takes [url] as well as [id] on purpose: with only [id], a subclass would have to look
     * the matching headers up in some id-keyed side table it fills in during resolution — and
     * under concurrent requests for the same [id] (a reconnect racing the connection it's
     * replacing, for instance), a second resolve can overwrite that entry before the first
     * request reads it, pairing request A's URL with request B's headers. Since [url] is
     * unique per resolve, keying the lookup by url instead of id removes that race entirely.
     */
    protected open fun upstreamHeaders(id: K, url: String): Map<String, String> = emptyMap()

    /**
     * Resolves the HTTP `Content-Type` served by the local proxy for [url].
     * Subclasses may override this when an upstream host serves raw audio bytes as
     * `application/octet-stream` (for example, direct `.flac` streamers).
     */
    protected open fun resolveResponseContentType(
        id: K,
        url: String,
        upstreamContentType: String?
    ): ContentType {
        return upstreamContentType?.substringBefore(';')
            ?.let { runCatching { ContentType.parse(it) }.getOrNull() }
            ?: ContentType.Audio.Any
    }

    /**
     * Bytes per upstream range request for [url]. 512,000 suits googlevideo; a host that is slow to
     * answer each request (high time to first byte) wants bigger pieces.
     */
    protected open fun upstreamChunkSize(id: K, url: String): Long = UPSTREAM_CHUNK_SIZE

    /**
     * How many upstream range requests may be in flight at once for [url]. 1 keeps the one-at-a-time
     * loop (googlevideo). Above 1, once the first piece is on its way the next ones are downloaded
     * in parallel into memory (at most this many pieces) and written out strictly in order: for hosts
     * that cap each connection below what lossless audio needs.
     */
    protected open fun upstreamParallelism(id: K, url: String): Int = 1

    /** The whole length of [url]'s file, once an upstream answer has told it (a range's total, or a full body). */
    protected open fun onUpstreamTotal(id: K, url: String, totalBytes: Long) = Unit

    /** Whether [acceptStreamHead] wants to see the first bytes of [url] before they are served. */
    protected open fun wantsStreamHead(id: K, url: String): Boolean = false

    /**
     * Called with the first [STREAM_HEAD_BYTES] of [url] (or fewer, for a shorter file) when a request
     * starts at byte 0 and [wantsStreamHead] said so. False turns the file down: nothing of it is
     * served, the cached URL is dropped and [id] is resolved again once (the subclass is expected to
     * remember why, so the new answer differs).
     */
    protected open suspend fun acceptStreamHead(id: K, url: String, head: ByteArray): Boolean = true

    // ─── Internal ──────────────────────────────────────────────────────

    /** Up to [STREAM_HEAD_BYTES] of [response]'s body without consuming them; null if unreadable. */
    private fun peekHead(response: okhttp3.Response): ByteArray? = try {
        val peek = response.body.source().peek()
        if (peek.request(STREAM_HEAD_BYTES)) peek.readByteArray(STREAM_HEAD_BYTES) else peek.readByteArray()
    } catch (e: IOException) {
        null
    }

    /** The rest of the file a reader is in the middle of can't be had any more; the song itself can, from the start. */
    private class OtherFileException : IOException("The song now comes from another file")

    /**
     * The YouTube file each song was last read from the start of. Whoever comes back for the rest of it needs the same
     * one, and the song may have been looked up again in the meantime.
     */
    private val beganWith: MutableMap<K, SameFile> = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<K, SameFile>(32, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<K, SameFile>?) = size > 64
        }
    )

    /** Whether a whole copy of [lengthBytes] is the very file the player has the beginning of, so that it can go on in there. */
    fun isReadingFileOf(id: K, lengthBytes: Long): Boolean = beganWith[id]?.lengthBytes == lengthBytes

    /** Whether the player has the beginning of a YouTube file of [id]'s. */
    protected fun isReadingYouTube(id: K): Boolean = beganWith[id] != null

    /** [id] starts from another source now. That start may never be seen here: what the phone keeps of a song is read first. */
    fun forgetBeginning(id: K) {
        beganWith.remove(id)
    }

    /** A failed parallel piece; [retryable] is false when another try can't help (gone, forbidden). */
    private class UpstreamPieceException(message: String, val retryable: Boolean) : IOException(message)

    /** Olvida la URL cacheada de [id] para forzar que se vuelva a resolver. */
    protected fun invalidateCachedUrl(id: K) {
        urlCache.invalidate(id)
    }

    /** Returns the currently cached upstream URL for [id] without touching the network. */
    protected fun peekCachedUrl(id: K): String? = urlCache.peek(id)

    /** Clears all cached upstream URLs (e.g. when lossless resolver settings change). */
    protected fun clearUrlCache() {
        urlCache.clear()
    }

    /** Subclasses may allow verified URLs from user-configured private catalogs in addition to [allowedHostSuffixes]. */
    protected open fun isSafeUpstreamUrl(url: String): Boolean = safeUrl(url)

    /** Optional extra response headers added on the local loopback HTTP response (never sent upstream). */
    protected open fun extraResponseHeaders(id: K, url: String, contentType: ContentType): Map<String, String> =
        emptyMap()

    /** Optional custom routes registered by subclasses on the local Ktor server (e.g. DASH MPD manifests). */
    protected open fun registerExtraRoutes(routing: io.ktor.server.routing.Routing) = Unit

    /** Called once headers are accepted for a live player request (never for download requests or prefetch). */
    protected open fun onPlayerStreamStarted(id: K, url: String) = Unit

    /** Optional hook allowing a subclass to serve a custom local stream (e.g. segmented DASH fMP4 FLAC). */
    protected open suspend fun tryHandleCustomStream(
        call: io.ktor.server.application.ApplicationCall,
        id: K,
        isDownload: Boolean,
    ): Boolean = false

    /** The address the offline copy of [id] is made from: the player's own, unless a subclass has a better one for keeping. */
    protected open suspend fun downloadUrl(id: K): String? = getOrFetchStreamUrl(id)

    /** The client that fetches [url]. */
    protected open fun upstreamClient(id: K, url: String): OkHttpClient = okHttpClient

    /**
     * [url]'s host gave no answer at all (or none of the file). True when the subclass has let go of it and
     * the song is worth resolving again: from another source, then.
     */
    protected open fun onUpstreamUnreachable(id: K, url: String): Boolean = false

    /** Called before refreshing so a source can advance past a rejected resolver. */
    protected open fun onUpstreamFailure(id: K, url: String, status: Int) = Unit

    /**
     * Whether a refused URL is first resolved again from the same source (true: a signed URL may just
     * have lapsed, or the phone's IP changed) before [onUpstreamFailure] lets the subclass move on.
     */
    protected open fun refreshSameSourceFirst(id: K, url: String): Boolean = true

    /**
     * [url]'s host turned it down (HTTP 403). True when the subclass did something about it, so that the same source is
     * worth asking again: for the same file, even in the middle of it.
     */
    protected open suspend fun onUpstreamRefused(id: K, url: String): Boolean = false

    protected suspend fun getOrFetchStreamUrl(id: K): String? = getOrFetchStreamUrl(id, cacheExpirationMs)

    private val backgroundReads = BackgroundReads()

    /** For a reader nobody waits for: whether asking for a song makes sense now. Lets the player go first. */
    suspend fun mayReadInBackground(): Boolean = backgroundReads.mayStart()

    /** The player waits for what [block] looks up, so reads nobody waits for stand back meanwhile. */
    protected suspend fun <T> forTheListener(block: suspend () -> T): T = backgroundReads.listenerWaits().use { block() }

    private suspend fun getOrFetchStreamUrl(id: K, maxAgeMs: Long): String? {
        // Where only one certain file will do, a no says nothing about the song.
        val aboutTheSong = currentCoroutineContext()[SameFile] == null
        return urlCache.getOrResolve(id, maxAgeMs, failureMemoryMs = if (aboutTheSong) FAILED_LOOKUP_MS else 0L) {
            val found = try {
                withTimeoutOrNull(LOOKUP_TIMEOUT_MS) { resolveStreamUrl(id) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // A lookup that breaks (YouTube's search can't be reached) has found nothing either, and says so as soon.
                Timber.tag(proxyTag).w(e, "lookup failed")
                null
            }
            if (aboutTheSong) backgroundReads.onLookup(found = !found.isNullOrBlank())
            found
        }
    }

    private fun safeUrl(url: String) = CloudStreamSecurity.isSafeRemoteStreamUrl(
        url, allowedHostSuffixes, allowHttpForAllowedHosts = true
    )

    private fun totalLength(response: okhttp3.Response, url: String): Long? =
        response.header("Content-Range")?.substringAfter('/', "")?.toLongOrNull()
            ?: StreamItag.contentLengthFromUrl(url)
            ?: response.body.contentLength().takeIf { response.code == 200 && it >= 0 }

    private fun createServer(port: Int): EmbeddedServer<CIOApplicationEngine, CIOApplicationEngine.Configuration> =
        embeddedServer(CIO, port = port, host = "127.0.0.1") {
            routing {
                registerExtraRoutes(this)
                get(routePath) {
                    val id = call.parameters[routeParamName]?.let(::parseRouteParam)
                    if (id == null || !validateId(id)) {
                        call.respond(HttpStatusCode.BadRequest, "Invalid ID")
                        return@get
                    }
                    val purpose = call.request.headers[PROXY_PURPOSE_HEADER]
                    // Guests are waiting for it, as somebody is for a download they asked for.
                    val isAsked = purpose == PROXY_PURPOSE_ASKED || purpose == PROXY_PURPOSE_PARTY
                    val isDownload = isAsked || purpose == PROXY_PURPOSE_DOWNLOAD
                    if (isDownload && !backgroundReads.mayStart(isAsked)) {
                        call.respond(HttpStatusCode.ServiceUnavailable, "Songs can't be had right now; try again later")
                        return@get
                    }
                    val waiting = if (isDownload) null else backgroundReads.listenerWaits()
                    if (waiting.use { tryHandleCustomStream(call, id, isDownload) }) {
                        return@get
                    }
                    val range = CloudStreamSecurity.validateRangeHeader(call.request.headers["Range"])
                    if (!range.isValid) {
                        call.respond(HttpStatusCode(416, "Range Not Satisfiable"), "Invalid range header")
                        return@get
                    }
                    var headersSent = false
                    var initialResponse: okhttp3.Response? = null
                    val stillWaiting = if (isDownload) null else backgroundReads.listenerWaits()
                    // R12: only the player's first request for the song being started records
                    // step marks; downloads, preloads and probes are just counted.
                    val idText = formatIdForUrl(id)
                    val tracked = StreamStartTimings.proxyRequest(idText, isDownload)
                    try {
                        val urlWasCached = tracked && urlCache.peek(id) != null
                        val urlStartedAtMs = SystemClock.elapsedRealtime()
                        suspend fun currentUrl(): String? = if (isDownload) downloadUrl(id) else getOrFetchStreamUrl(id)
                        suspend fun urlOf(file: SameFile): String? = withContext(file) { currentUrl() }
                        // The player comes back for the rest of a file (a lost connection, a jump). The song may have
                        // another address by now, but these bytes belong to the file it has the beginning of, and nobody
                        // else is asked for them.
                        val reading = beganWith[id]?.takeIf {
                            !isDownload && !range.isSuffixRange && (range.startInclusive ?: 0L) > 0L
                        }
                        if (reading != null && urlCache.peek(id)?.let(reading::isAt) == false) invalidateCachedUrl(id)
                        val activeUrl = reading?.let { urlOf(it) } ?: currentUrl()
                        if (reading != null && !activeUrl.isNullOrBlank() && !reading.isAt(activeUrl)) throw OtherFileException()
                        if (tracked) {
                            StreamStartTimings.proxyUrlReady(idText, SystemClock.elapsedRealtime() - urlStartedAtMs, urlWasCached)
                        }
                        if (activeUrl.isNullOrBlank()) {
                            if (tracked) StreamStartTimings.proxyFailed(idText, "no stream URL")
                            call.respond(HttpStatusCode.ServiceUnavailable, "Audio is not available yet; try again")
                            return@get
                        }
                        if (!isSafeUpstreamUrl(activeUrl)) {
                            call.respond(HttpStatusCode.BadGateway, "Rejected upstream stream URL")
                            return@get
                        }
                        var url: String = activeUrl
                        var expectedTotal: Long? = null
                        var deliveredAnyBytes = false
                        var chunkSize = UpstreamPiecePolicy.pieceBytes(upstreamChunkSize(id, url), isDownload)

                        suspend fun fetch(start: Long, end: Long): okhttp3.Response {
                            repeat(MAX_UPSTREAM_ATTEMPTS) { attempt ->
                                val request = Request.Builder().url(url)
                                    .header("Range", "bytes=$start-$end")
                                    .header("Accept-Encoding", "identity")
                                    .apply { upstreamHeaders(id, url).forEach { (name, value) -> header(name, value) } }
                                    .build()
                                val response = try {
                                    upstreamClient(id, url).newCall(request).awaitYouTubeResponse()
                                } catch (e: IOException) {
                                    currentCoroutineContext().ensureActive()
                                    // In the middle of a file a failure is mostly the phone's network dropping out: the
                                    // player asks again and the same file goes on. Only silence is the host's.
                                    if (deliveredAnyBytes || (start > 0L && e !is SocketTimeoutException)) throw e
                                    // Only the start of a file can come from another source than planned.
                                    if (!onUpstreamUnreachable(id, url) || start > 0L) throw e
                                    if (tracked) StreamStartTimings.proxyRetry(idText)
                                    url = currentUrl()?.takeIf(::isSafeUpstreamUrl) ?: throw e
                                    return@repeat
                                }
                                val retryable = response.code in setOf(401, 403, 404, 410, 429, 500, 502, 503, 504)
                                if (!retryable || attempt == MAX_UPSTREAM_ATTEMPTS - 1) return response
                                val status = response.code
                                response.close()
                                if (tracked) StreamStartTimings.proxyRetry(idText)
                                val lifted = status == 403 && onUpstreamRefused(id, url)
                                // A new client can use another codec. Never splice its bytes
                                // into an existing file; only switch strategies before delivery.
                                // Refresh once with the same client first: the user's IP
                                // may have changed after switching Wi-Fi/mobile data.
                                if (!deliveredAnyBytes && (attempt > 0 || !(lifted || refreshSameSourceFirst(id, url)))) {
                                    onUpstreamFailure(id, url, status)
                                }
                                invalidateCachedUrl(id)
                                if (status == 429 || status >= 500) delay(250L * (attempt + 1))
                                // In the middle of a file only the same file can go on, which the second look may well bring.
                                val file = if (start > 0L) SameFile.at(url) else null
                                val refreshed = file?.let { urlOf(it)?.takeIf(it::isAt) } ?: currentUrl()
                                // Nothing at all to be had this moment: that may pass, and the player asks again while it still has audio.
                                if (refreshed.isNullOrBlank()) throw IOException("Could not refresh audio after HTTP $status")
                                if (file?.isAt(refreshed) == false) throw OtherFileException()
                                if (!isSafeUpstreamUrl(refreshed)) throw IOException("Rejected refreshed audio URL")
                                url = refreshed
                            }
                            throw IOException("Audio retry budget exhausted")
                        }

                        fun verifyChunk(response: okhttp3.Response, start: Long) {
                            if (response.code != 200 && response.code != 206) {
                                throw IOException("Audio upstream returned HTTP ${response.code}")
                            }
                            if (response.code == 200 && start > 0) {
                                throw IOException("Audio upstream ignored the requested seek range")
                            }
                            if (response.code == 206) {
                                val returnedStart = response.header("Content-Range")
                                    ?.substringAfter("bytes ")?.substringBefore('-')?.toLongOrNull()
                                if (returnedStart != start) throw IOException("Audio upstream returned an incorrect byte range")
                            }
                            val actualTotal = totalLength(response, url)
                            if (deliveredAnyBytes && expectedTotal != null && actualTotal != null && actualTotal != expectedTotal) {
                                throw IOException("Audio resource changed during a stream")
                            }
                            if (!CloudStreamSecurity.isSupportedAudioContentType(response.header("Content-Type"))) {
                                throw IOException("Unsupported audio content type")
                            }
                        }

                        var start = range.startInclusive ?: 0L
                        // Suffix ranges need the resource length before a bounded request.
                        if (range.isSuffixRange) {
                            fetch(0, 0).use { probe ->
                                verifyChunk(probe, 0)
                                val total = totalLength(probe, url) ?: throw IOException("Audio length unavailable for suffix range")
                                start = (total - (range.endInclusive ?: 0L)).coerceAtLeast(0L)
                                expectedTotal = total
                            }
                        }
                        val requestedEnd = if (range.isSuffixRange) null else range.endInclusive
                        var firstEnd = minOf(start + chunkSize - 1, requestedEnd ?: Long.MAX_VALUE)
                        val upstreamStartedAtMs = SystemClock.elapsedRealtime()
                        var first = fetch(start, firstEnd)
                        if (tracked) {
                            StreamStartTimings.proxyUpstreamAnswered(idText, SystemClock.elapsedRealtime() - upstreamStartedAtMs)
                        }
                        initialResponse = first
                        if (first.code == 416) {
                            first.header("Content-Range")?.let { call.response.header("Content-Range", it) }
                            call.respond(HttpStatusCode(416, "Range Not Satisfiable"))
                            return@get
                        }
                        verifyChunk(first, start)
                        // A subclass may read the file's first bytes before any of it goes out (SpotiFLAC:
                        // is this file within what the quality setting takes?). Turned down, the URL is
                        // resolved again, once, and that answer is served whatever it is.
                        if (start == 0L && first.code == 206 && wantsStreamHead(id, url)) {
                            val probed = first
                            val head = withContext(Dispatchers.IO) { peekHead(probed) }
                            // No first bytes at all: a host that says yes and then nothing.
                            val accepted = if (head == null) !onUpstreamUnreachable(id, url) else acceptStreamHead(id, url, head)
                            if (!accepted) {
                                probed.close()
                                invalidateCachedUrl(id)
                                val refreshed = currentUrl()
                                if (refreshed.isNullOrBlank() || !isSafeUpstreamUrl(refreshed)) {
                                    if (tracked) StreamStartTimings.proxyFailed(idText, "no stream URL after the file was turned down")
                                    call.respond(HttpStatusCode.ServiceUnavailable, "Audio is not available yet; try again")
                                    return@get
                                }
                                url = refreshed
                                chunkSize = UpstreamPiecePolicy.pieceBytes(upstreamChunkSize(id, url), isDownload)
                                firstEnd = minOf(start + chunkSize - 1, requestedEnd ?: Long.MAX_VALUE)
                                first = fetch(start, firstEnd)
                                initialResponse = first
                                if (first.code == 416) {
                                    first.header("Content-Range")?.let { call.response.header("Content-Range", it) }
                                    call.respond(HttpStatusCode(416, "Range Not Satisfiable"))
                                    return@get
                                }
                                verifyChunk(first, start)
                            }
                        }
                        val total = totalLength(first, url) ?: expectedTotal
                        expectedTotal = total
                        if (start == 0L && !isDownload) {
                            val file = SameFile.at(url)
                            if (file != null) beganWith[id] = SameFile(file.itag, total ?: file.lengthBytes) else beganWith.remove(id)
                        }
                        if (total != null) onUpstreamTotal(id, url, total)
                        if (total != null && !CloudStreamSecurity.isAcceptableContentLength(total.toString())) {
                            call.respond(HttpStatusCode(413, "Payload Too Large"))
                            return@get
                        }
                        if (total != null && start >= total) {
                            call.response.header("Content-Range", "bytes */$total")
                            call.respond(HttpStatusCode(416, "Range Not Satisfiable"))
                            return@get
                        }
                        val end = if (total != null) minOf(requestedEnd ?: Long.MAX_VALUE, total - 1) else requestedEnd
                        val responseLength = end?.let { it - start + 1 }
                        val hasRange = range.normalizedHeader != null
                        call.response.status(if (hasRange && total != null) HttpStatusCode.PartialContent else HttpStatusCode.OK)
                        if (hasRange && total != null) {
                            call.response.header("Content-Range", "bytes $start-$end/$total")
                        }
                        call.response.header("Accept-Ranges", "bytes")
                        val contentType = resolveResponseContentType(id, url, first.header("Content-Type"))
                        extraResponseHeaders(id, url, contentType).forEach { (name, value) ->
                            call.response.header(name, value)
                        }

                        // The first fetch may have moved to another source (a refresh before any byte went
                        // out), so the piece policy is read again for the URL actually being served.
                        chunkSize = UpstreamPiecePolicy.pieceBytes(upstreamChunkSize(id, url), isDownload)
                        val parallelism = UpstreamPiecePolicy.parallelism(upstreamParallelism(id, url), isDownload)
                        val firstRangeEnd = first.header("Content-Range")
                            ?.substringAfter('-', "")?.substringBefore('/')?.trim()?.toLongOrNull()
                        val parallelEnd = end?.takeIf {
                            parallelism > 1 && total != null && first.code == 206 &&
                                firstRangeEnd == firstEnd && firstEnd < it
                        }
                        val onBodyBytes: (Int) -> Unit = { count ->
                            if (tracked && !deliveredAnyBytes) StreamStartTimings.proxyFirstBodyByte(idText)
                            // Preloads: what preparing an upcoming song costs.
                            if (!tracked && !isDownload) StreamStartTimings.proxyBytesServed(idText, count)
                            deliveredAnyBytes = true
                        }

                        val piecesFrom = AtomicReference(url)
                        val renewing = Mutex()

                        // The source turned [refused] down in the middle of the file. True when there is another address of
                        // the same file, for every piece still to come.
                        suspend fun renewPieces(refused: String): Boolean = renewing.withLock {
                            if (piecesFrom.get() != refused) return@withLock true
                            val file = SameFile.at(refused) ?: return@withLock false
                            if (!onUpstreamRefused(id, refused)) return@withLock false
                            invalidateCachedUrl(id)
                            val renewed = urlOf(file)?.takeIf { file.isAt(it) && isSafeUpstreamUrl(it) } ?: return@withLock false
                            piecesFrom.set(renewed)
                            true
                        }

                        // One later piece of a parallel stream, read whole into memory. Retried on 429/5xx
                        // and dropped connections; never moved to another source mid-song (its bytes
                        // can't be spliced in): the player's next request resolves afresh instead.
                        suspend fun fetchPiece(pieceStart: Long, pieceEnd: Long): ByteArray {
                            val expectedLength = pieceEnd - pieceStart + 1
                            var lastFailure: IOException? = null
                            for (attempt in 0 until MAX_UPSTREAM_ATTEMPTS) {
                                if (attempt > 0) {
                                    if (tracked) StreamStartTimings.proxyRetry(idText)
                                    delay(250L * attempt)
                                }
                                val pieceUrl = piecesFrom.get()
                                try {
                                    val request = Request.Builder().url(pieceUrl)
                                        .header("Range", "bytes=$pieceStart-$pieceEnd")
                                        .header("Accept-Encoding", "identity")
                                        .apply { upstreamHeaders(id, pieceUrl).forEach { (name, value) -> header(name, value) } }
                                        .build()
                                    return upstreamClient(id, pieceUrl).newCall(request).awaitYouTubeResponse().use { piece ->
                                        when (piece.code) {
                                            206 -> {
                                                val contentRange = piece.header("Content-Range")
                                                val returnedStart = contentRange?.substringAfter("bytes ")?.substringBefore('-')?.toLongOrNull()
                                                val returnedTotal = contentRange?.substringAfter('/', "")?.toLongOrNull()
                                                if (returnedStart != pieceStart) {
                                                    throw UpstreamPieceException("Audio upstream returned an incorrect byte range", retryable = false)
                                                }
                                                if (returnedTotal != null && returnedTotal != total) {
                                                    throw UpstreamPieceException("Audio resource changed during a stream", retryable = false)
                                                }
                                                if (!CloudStreamSecurity.isSupportedAudioContentType(piece.header("Content-Type"))) {
                                                    throw UpstreamPieceException("Unsupported audio content type", retryable = false)
                                                }
                                                val bytes = runInterruptible { piece.body.bytes() }
                                                if (bytes.size.toLong() != expectedLength) {
                                                    throw IOException("Audio upstream sent ${bytes.size} of $expectedLength bytes")
                                                }
                                                bytes
                                            }
                                            429, 500, 502, 503, 504 ->
                                                throw UpstreamPieceException("Audio upstream returned HTTP ${piece.code}", retryable = true)
                                            403 -> {
                                                val renewed = renewPieces(pieceUrl)
                                                if (!renewed) invalidateCachedUrl(id)
                                                throw UpstreamPieceException("Audio upstream returned HTTP 403", retryable = renewed)
                                            }
                                            else -> {
                                                if (piece.code in setOf(401, 404, 410)) invalidateCachedUrl(id)
                                                throw UpstreamPieceException("Audio upstream returned HTTP ${piece.code}", retryable = false)
                                            }
                                        }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: IOException) {
                                    currentCoroutineContext().ensureActive()
                                    if (e is UpstreamPieceException && !e.retryable) throw e
                                    lastFailure = e
                                }
                            }
                            throw lastFailure ?: IOException("Audio piece $pieceStart-$pieceEnd failed")
                        }

                        headersSent = true
                        stillWaiting?.close()
                        if (!isDownload) {
                            onPlayerStreamStarted(id, url)
                        }
                        call.respondBytesWriter(contentType = contentType, contentLength = responseLength) {
                            val channel = this
                            withContext(Dispatchers.IO) {
                                if (parallelEnd != null) {
                                    val firstLength = firstEnd - start + 1
                                    ParallelPieces.stream(
                                        from = firstEnd + 1,
                                        to = parallelEnd,
                                        pieceSize = chunkSize,
                                        parallelism = parallelism,
                                        fetch = { pieceStart, pieceEnd -> fetchPiece(pieceStart, pieceEnd) },
                                        // The first piece streams as it arrives: the player's first bytes
                                        // don't wait for the others.
                                        beforeFirstPiece = {
                                            val firstWritten = first.use { upstream ->
                                                upstream.body.byteStream().use { input ->
                                                    ProxyBodyWriter.copyUpstream(input, channel, firstLength, onBodyBytes)
                                                }
                                            }
                                            if (firstWritten != firstLength) {
                                                throw IOException("Audio stream ended before its advertised length")
                                            }
                                        },
                                        write = { bytes ->
                                            ProxyBodyWriter.copyUpstream(
                                                ByteArrayInputStream(bytes), channel, bytes.size.toLong(), onBodyBytes
                                            )
                                        }
                                    )
                                    return@withContext
                                }
                                var position = start
                                var response = first
                                var requestedLength = firstEnd - start + 1
                                while (true) {
                                    val responseWasFull = response.code == 200
                                    val chunkLimit = if (responseWasFull) end?.let { it - position + 1 }
                                        else minOf(requestedLength, end?.let { it - position + 1 } ?: Long.MAX_VALUE)
                                    var written = 0L
                                    response.use { upstream ->
                                        verifyChunk(upstream, position)
                                        upstream.body.byteStream().use { input ->
                                            // Flushes every piece (see ProxyBodyWriter): the
                                            // player gets its first bytes now, not after 1 MiB.
                                            written = ProxyBodyWriter.copyUpstream(input, channel, chunkLimit, onBodyBytes)
                                        }
                                    }
                                    position += written
                                    if (end != null && position > end) break
                                    if (written == 0L || responseWasFull || (total == null && written < requestedLength)) {
                                        if (end != null && position <= end) throw IOException("Audio stream ended before its advertised length")
                                        break
                                    }
                                    val nextEnd = minOf(position + chunkSize - 1, end ?: Long.MAX_VALUE)
                                    requestedLength = nextEnd - position + 1
                                    response = fetch(position, nextEnd)
                                }
                            }
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.w(e, "$proxyTag stream failed")
                        if (tracked) StreamStartTimings.proxyFailed(idText, e.message ?: e.javaClass.simpleName)
                        if (headersSent) throw e // An incomplete body must fail, never appear to be a finished song.
                        // "Conflict" makes the player prepare the song again, from where it is.
                        if (e is OtherFileException) call.respond(HttpStatusCode.Conflict, e.message.orEmpty())
                        else call.respond(HttpStatusCode.BadGateway, "Unable to load audio; please retry")
                    } finally {
                        stillWaiting?.close()
                        initialResponse?.close()
                    }
                }
            }
        }
}

/** Reads the `itag` (and `clen`) query parameters of a stream URL without `android.net.Uri` (pure, so it is unit-tested). */
object StreamItag {
    /** The URL's `itag` as a non-negative integer, or null when there is none or it is not a number. */
    fun fromUrl(url: String): Int? = parameter(url, "itag")?.toIntOrNull()?.takeIf { it >= 0 }

    /** The URL's `clen` (the stream's length in bytes, googlevideo's own) when it is a positive number, else null. */
    fun contentLengthFromUrl(url: String): Long? = parameter(url, "clen")?.toLongOrNull()?.takeIf { it > 0 }

    /** The URL's `expire` epoch seconds when it is a positive number, else null. */
    fun expireFromUrl(url: String): Long? = parameter(url, "expire")?.toLongOrNull()?.takeIf { it > 0 }

    /** The first value of the query parameter [name] (an empty string when it has none), or null when it is absent. */
    private fun parameter(url: String, name: String): String? {
        val query = url.substringAfter('?', "").substringBefore('#')
        if (query.isEmpty()) return null
        for (pair in query.split('&')) {
            if (pair.substringBefore('=') != name) continue
            return pair.substringAfter('=', "")
        }
        return null
    }
}
