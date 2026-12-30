package com.theveloper.pixelplay.data.cache

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.DatabaseProvider
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.ContentMetadataMutations
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.File
import java.util.Locale
import java.util.TreeSet
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Storage cap presets for the bounded Media3 LRU lossless stream cache.
 * Uses SI gigabytes (1 GB = 1,000,000,000 bytes) to match Android's `Formatter.formatShortFileSize`.
 */
enum class LosslessStreamCacheCap(val gigabytes: Int) {
    GB_1(1),
    GB_2(2),
    GB_3(3),
    GB_5(5),
    GB_10(10);

    val bytes: Long get() = gigabytes * BYTES_PER_GB
    val label: String get() = "$gigabytes GB"

    companion object {
        const val BYTES_PER_GB = 1_000_000_000L
        val DEFAULT: LosslessStreamCacheCap = GB_3

        fun fromGigabytes(gb: Int?): LosslessStreamCacheCap =
            entries.firstOrNull { it.gigabytes == gb } ?: DEFAULT
    }
}

/**
 * [CacheEvictor] wrapping Media3's [LeastRecentlyUsedCacheEvictor] so the user can change the
 * storage cap in Settings (1/2/3/5/10 GB) at runtime without releasing an open [SimpleCache].
 */
@OptIn(UnstableApi::class)
internal class ResizableLruCacheEvictor(
    initialMaxBytes: Long,
    private val onBytesChanged: (Long) -> Unit = {},
) : CacheEvictor {

    private val lock = Any()

    @Volatile
    private var maxBytes: Long = initialMaxBytes.coerceAtLeast(0L)

    private var delegate = LeastRecentlyUsedCacheEvictor(maxBytes)
    private val spansByLru = TreeSet<CacheSpan>(LRU_COMPARATOR)
    private var trackedBytes: Long = 0L

    fun currentMaxBytes(): Long = maxBytes

    fun currentTrackedBytes(): Long = synchronized(lock) { trackedBytes }

    override fun requiresCacheSpanTouches(): Boolean = true

    override fun onCacheInitialized() {
        synchronized(lock) {
            delegate.onCacheInitialized()
            onBytesChanged(trackedBytes)
        }
    }

    override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
        synchronized(lock) {
            delegate.onStartFile(cache, key, position, length)
            if (length != C.LENGTH_UNSET.toLong()) {
                val target = (maxBytes - length).coerceAtLeast(0L)
                evictToLimitLocked(cache, target)
            }
        }
    }

    override fun onSpanAdded(cache: Cache, span: CacheSpan) {
        synchronized(lock) {
            if (spansByLru.add(span)) {
                trackedBytes += span.length
            }
            delegate.onSpanAdded(cache, span)
            evictToLimitLocked(cache, maxBytes)
            onBytesChanged(trackedBytes)
        }
    }

    override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
        synchronized(lock) {
            if (spansByLru.remove(span)) {
                trackedBytes = (trackedBytes - span.length).coerceAtLeast(0L)
            }
            delegate.onSpanRemoved(cache, span)
            onBytesChanged(trackedBytes)
        }
    }

    override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
        synchronized(lock) {
            if (spansByLru.remove(oldSpan)) {
                trackedBytes = (trackedBytes - oldSpan.length).coerceAtLeast(0L)
            }
            if (spansByLru.add(newSpan)) {
                trackedBytes += newSpan.length
            }
            delegate.onSpanTouched(cache, oldSpan, newSpan)
            evictToLimitLocked(cache, maxBytes)
            onBytesChanged(trackedBytes)
        }
    }

    /**
     * Updates the LRU storage cap immediately. When lowered below current usage, oldest spans are
     * evicted right away and the wrapped [LeastRecentlyUsedCacheEvictor] is recreated at the new cap.
     *
     * Lock ordering: `cache.removeSpan(...)` is always called OUTSIDE [lock] so we never invert
     * `SimpleCache`'s intrinsic monitor vs [lock] when a playback thread is concurrently writing.
     */
    fun updateMaxBytes(cache: Cache?, newMaxBytes: Long) {
        val clamped = newMaxBytes.coerceAtLeast(0L)
        maxBytes = clamped
        if (cache != null) {
            var attempts = 0
            val maxAttempts = synchronized(lock) { spansByLru.size + 16 }
            while (attempts < maxAttempts) {
                attempts++
                val oldest = synchronized(lock) {
                    if (trackedBytes <= clamped || spansByLru.isEmpty()) null else spansByLru.first()
                } ?: break
                val sizeBefore = synchronized(lock) { spansByLru.size }
                try {
                    cache.removeSpan(oldest)
                } catch (e: Exception) {
                    Timber.tag(TAG).d(e, "Skipping locked cache span during LRU cap resize: %s", oldest.key)
                    break
                }
                val stillPresent = synchronized(lock) {
                    spansByLru.size >= sizeBefore && oldest in spansByLru
                }
                if (stillPresent) break
            }
        }
        synchronized(lock) {
            val refreshed = LeastRecentlyUsedCacheEvictor(clamped)
            if (cache != null && trackedBytes <= clamped) {
                val snapshot = spansByLru.toList()
                for (span in snapshot) {
                    refreshed.onSpanAdded(cache, span)
                }
            }
            delegate = refreshed
            onBytesChanged(trackedBytes)
        }
    }

    private fun evictToLimitLocked(cache: Cache, limitBytes: Long) {
        val target = limitBytes.coerceAtLeast(0L)
        var attempts = 0
        val maxAttempts = spansByLru.size + 8
        while (trackedBytes > target && spansByLru.isNotEmpty() && attempts < maxAttempts) {
            attempts++
            val oldest = spansByLru.first()
            val beforeSize = spansByLru.size
            try {
                cache.removeSpan(oldest)
            } catch (e: Exception) {
                Timber.tag(TAG).d(e, "Skipping locked cache span during LRU eviction: %s", oldest.key)
                break
            }
            // If the span was locked by an active reader and not removed, avoid spinning forever.
            if (spansByLru.size >= beforeSize && oldest in spansByLru) {
                break
            }
        }
    }

    private companion object {
        const val TAG = "LosslessStreamCache"
        val LRU_COMPARATOR = Comparator<CacheSpan> { lhs, rhs ->
            val delta = lhs.lastTouchTimestamp - rhs.lastTouchTimestamp
            when {
                delta < 0L -> -1
                delta > 0L -> 1
                else -> lhs.compareTo(rhs)
            }
        }
    }
}

/**
 * The song's address now leads to another file than the one its first bytes came from (another source took over, or a
 * signed address lapsed). Appending its bytes would be noise, so the load ends here and the song is prepared again.
 */
@OptIn(UnstableApi::class)
class SourceChangedException(message: String) :
    // Not worth a retry by the loader: the answer would be the same file again.
    DataSourceException(message, androidx.media3.common.PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)

/**
 * Dedicated, size-bounded Media3 [SimpleCache] + [LeastRecentlyUsedCacheEvictor] for streamed
 * lossless FLAC tracks.
 *
 * Isolation guarantee:
 * - Lives strictly under `cacheDir/lossless_stream_cache` (separate directory and SQLite index).
 * - Tracks explicitly saved via PixlAudio's Offline Download / Pin flow ([AudioCacheManager.downloadsDir]
 *   under `filesDir/downloads`) never enter this cache and can never be evicted or cleared by it.
 */
@OptIn(UnstableApi::class)
@Singleton
class LosslessStreamCache internal constructor(
    private val cacheDirectory: File,
    private val databaseProviderFactory: () -> DatabaseProvider,
    initialCapBytes: Long,
    initialCapPreset: LosslessStreamCacheCap,
    private val persistCapGb: (Int) -> Unit,
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) : this(
        cacheDirectory = File(context.applicationContext.cacheDir, CACHE_DIR_NAME),
        databaseProviderFactory = { StandaloneDatabaseProvider(context.applicationContext) },
        initialCapBytes = readStoredCap(context.applicationContext).bytes,
        initialCapPreset = readStoredCap(context.applicationContext),
        persistCapGb = { gb ->
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putInt(KEY_CAP_GB, gb)
                .apply()
        },
    )

    private val cacheLock = Any()

    @Volatile
    private var simpleCache: SimpleCache? = null

    private val _cacheSizeBytes = MutableStateFlow(0L)
    val cacheSizeBytes: StateFlow<Long> = _cacheSizeBytes.asStateFlow()

    private val _cacheCap = MutableStateFlow(initialCapPreset)
    val cacheCap: StateFlow<LosslessStreamCacheCap> = _cacheCap.asStateFlow()

    private val evictor = ResizableLruCacheEvictor(
        initialMaxBytes = initialCapBytes,
        onBytesChanged = { bytes -> _cacheSizeBytes.value = bytes.coerceAtLeast(0L) },
    )

    internal fun getOrCreateCache(): SimpleCache {
        simpleCache?.let { return it }
        return synchronized(cacheLock) {
            simpleCache ?: run {
                cacheDirectory.mkdirs()
                SimpleCache(
                    cacheDirectory,
                    evictor,
                    databaseProviderFactory(),
                ).also { created ->
                    purgeNonLosslessCachedEntries(created)
                    simpleCache = created
                    _cacheSizeBytes.value = created.cacheSpace.coerceAtLeast(0L)
                }
            }
        }
    }

    /** Creates a Media3 [CacheDataSource.Factory] backed by this bounded LRU [SimpleCache]. */
    fun createCacheDataSourceFactory(upstreamFactory: DataSource.Factory): CacheDataSource.Factory =
        CacheDataSource.Factory()
            .setCache(getOrCreateCache())
            .setUpstreamDataSourceFactory(upstreamFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)

    /**
     * Wraps [defaultDataSourceFactory] so ONLY verified lossless (`audio/flac` or verified DASH/fMP4
     * FLAC) and native Dolby Atmos (`audio/eac3-joc`, `audio/ac4`, or verified Atmos fMP4) audio
     * responses read/write through the bounded LRU [SimpleCache]. A DASH manifest never does: its
     * signed addresses lapse.
     *
     * If a request tagged with a [KEY_PREFIX] key falls back upstream to a lossy stream (e.g.
     * YouTube `audio/webm` or `audio/mp4` AAC), [LosslessRoutingDataSource] detects the response
     * headers immediately after opening the upstream socket and streams directly without writing
     * a single byte into `lossless_stream_cache` (and without issuing a second HTTP request).
     *
     * Whatever serves them, the bytes of one song are always one file's: a later request answered by a
     * file of another length ends in a [SourceChangedException] instead of being spliced in.
     *
     * Local files (`file://`, `content://`), permanent offline downloads (`filesDir/downloads`),
     * and non-lossless streams pass directly through [defaultDataSourceFactory] untouched.
     */
    fun createRoutingDataSourceFactory(
        defaultDataSourceFactory: DataSource.Factory,
        httpUpstreamFactory: DataSource.Factory,
    ): DataSource.Factory {
        return DataSource.Factory {
            LosslessRoutingDataSource(
                defaultDataSource = defaultDataSourceFactory.createDataSource(),
                httpUpstreamFactory = httpUpstreamFactory,
                cacheProvider = { getOrCreateCache() },
                onEvictInvalidKey = { key -> removeKey(key) },
            )
        }
    }

    /** Returns true when the full content for [cacheKey] is present in the LRU stream cache. */
    fun isFullyCached(cacheKey: String): Boolean {
        if (cacheKey.isBlank()) return false
        val cache = try {
            getOrCreateCache()
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Could not inspect lossless stream cache")
            return false
        }
        val contentLength = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey))
        if (contentLength <= 0L) return false
        return cache.isCached(cacheKey, 0L, contentLength)
    }

    /**
     * Says that [cacheKey] is about to be filled from the file [sourceTag] names. What a different file left there goes
     * first, unless it is whole: then it plays from the phone and nothing is added to it.
     */
    fun claim(cacheKey: String, sourceTag: String) {
        if (isFullyCached(cacheKey)) return
        val cache = runCatching { getOrCreateCache() }.getOrNull() ?: return
        if (cache.getContentMetadata(cacheKey).get(METADATA_SOURCE, null as String?) == sourceTag) return
        if (cache.getCachedSpans(cacheKey).isNotEmpty()) removeKey(cacheKey)
        runCatching { cache.applyContentMetadataMutations(cacheKey, ContentMetadataMutations().set(METADATA_SOURCE, sourceTag)) }
            .onFailure { Timber.tag(TAG).d(it, "Could not note the source of %s", cacheKey) }
    }

    /** Returns total cached bytes currently stored for [cacheKey]. */
    fun cachedBytesFor(cacheKey: String): Long {
        if (cacheKey.isBlank()) return 0L
        val cache = runCatching { getOrCreateCache() }.getOrNull() ?: return 0L
        return cache.getCachedSpans(cacheKey).sumOf { it.length }
    }

    /** Removes a single key from the stream cache (e.g. if an upstream fallback served non-FLAC). */
    fun removeKey(cacheKey: String) {
        if (cacheKey.isBlank()) return
        val cache = simpleCache ?: return
        runCatching {
            cache.removeResource(cacheKey)
            _cacheSizeBytes.value = cache.cacheSpace.coerceAtLeast(0L)
        }.onFailure { Timber.tag(TAG).d(it, "Could not remove stream cache key %s", cacheKey) }
    }

    /** Measures and publishes current on-disk cache usage off the main thread. */
    suspend fun refreshUsage(): Long = withContext(Dispatchers.IO) {
        val bytes = runCatching { getOrCreateCache().cacheSpace.coerceAtLeast(0L) }.getOrDefault(0L)
        _cacheSizeBytes.value = bytes
        bytes
    }

    /** Updates the LRU storage cap (1/2/3/5/10 GB) and evicts excess oldest entries immediately. */
    suspend fun setCap(cap: LosslessStreamCacheCap) = withContext(Dispatchers.IO) {
        persistCapGb(cap.gigabytes)
        _cacheCap.value = cap
        setCapBytesInternal(cap.bytes)
    }

    /** Test-friendly entry point to enforce arbitrary byte caps and verify LRU eviction directly. */
    internal fun setCapBytesInternal(capBytes: Long) {
        val cache = runCatching { getOrCreateCache() }.getOrNull()
        evictor.updateMaxBytes(cache, capBytes)
        if (cache != null) {
            _cacheSizeBytes.value = cache.cacheSpace.coerceAtLeast(0L)
        }
    }

    /**
     * Clears all streamed lossless entries in the LRU cache without touching permanent offline
     * downloads in [AudioCacheManager.downloadsDir]. Returns bytes freed.
     */
    suspend fun clearCache(): Long = withContext(Dispatchers.IO) {
        val cache = runCatching { getOrCreateCache() }.getOrNull() ?: return@withContext 0L
        val before = cache.cacheSpace.coerceAtLeast(0L)
        val keys = cache.keys.toList()
        for (key in keys) {
            runCatching { cache.removeResource(key) }
                .onFailure { Timber.tag(TAG).w(it, "Failed to remove cached stream key %s", key) }
        }
        val after = cache.cacheSpace.coerceAtLeast(0L)
        _cacheSizeBytes.value = after
        (before - after).coerceAtLeast(0L)
    }

    /** Releases the underlying [SimpleCache] instance (primarily for tests/teardown). */
    fun release() {
        synchronized(cacheLock) {
            runCatching { simpleCache?.release() }
            simpleCache = null
        }
    }

    /**
     * Removes any previously leaked non-audio or non-lossless spans (WebM/EBML fallback streams written
     * before response Content-Type verification was enforced, DASH manifests kept before they were barred).
     */
    private fun purgeNonLosslessCachedEntries(cache: SimpleCache) {
        val keys = runCatching { cache.keys.toList() }.getOrElse { return }
        for (key in keys) {
            val firstSpan = runCatching {
                cache.getCachedSpans(key).firstOrNull { it.position == 0L && it.isCached }
            }.getOrNull() ?: continue
            val file = firstSpan.file ?: continue
            if (!file.isFile || file.length() < 4L) continue
            val head = ByteArray(16)
            val read = runCatching { file.inputStream().use { it.read(head) } }.getOrDefault(0)
            if (read >= 4 && !hasValidLosslessMagic(head, read)) {
                Timber.tag(TAG).i("Purging non-lossless cached entry %s from lossless_stream_cache", key)
                runCatching { cache.removeResource(key) }
            }
        }
    }

    /**
     * One-shot upstream wrapper that hands an already-opened [DataSource] to Media3 [CacheDataSource]
     * so inspecting HTTP response headers before deciding to cache never incurs a second request.
     */
    private class PreOpenedDataSource(
        private val delegate: DataSource,
        private val initialUri: Uri,
        private val initialPosition: Long,
        private val initialLength: Long,
    ) : DataSource {
        private var reusedInitialOpen = false

        override fun addTransferListener(transferListener: TransferListener) {
            delegate.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            if (!reusedInitialOpen &&
                dataSpec.uri == initialUri &&
                dataSpec.position == initialPosition
            ) {
                reusedInitialOpen = true
                return initialLength
            }
            reusedInitialOpen = true
            runCatching { delegate.close() }
            return delegate.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            delegate.read(buffer, offset, length)

        override fun getUri(): Uri? = delegate.uri

        override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders

        override fun close() {
            delegate.close()
        }
    }

    private class LosslessRoutingDataSource(
        private val defaultDataSource: DataSource,
        private val httpUpstreamFactory: DataSource.Factory,
        private val cacheProvider: () -> SimpleCache,
        private val onEvictInvalidKey: (String) -> Unit,
    ) : DataSource {

        private var activeDataSource: DataSource? = null
        private val transferListeners = mutableListOf<TransferListener>()

        /** The length of the file this source is reading, from its first answer. One source serves one song (or segment) at a time. */
        private var fileLength: Long? = null

        private fun attachListeners(ds: DataSource) {
            transferListeners.forEach { ds.addTransferListener(it) }
        }

        override fun addTransferListener(transferListener: TransferListener) {
            transferListeners.add(transferListener)
            defaultDataSource.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val cacheKey = dataSpec.key
            val scheme = dataSpec.uri.scheme?.lowercase(Locale.ROOT)
            val isHttp = scheme == "http" || scheme == "https"
            if (!isLosslessCacheKey(cacheKey) || !isHttp || cacheKey == null) {
                activeDataSource = defaultDataSource
                val opened = defaultDataSource.open(dataSpec)
                if (isHttp) requireSameFile(dataSpec, defaultDataSource, opened)
                return opened
            }

            val cache = runCatching { cacheProvider() }.getOrNull()
            if (cache == null) {
                activeDataSource = defaultDataSource
                return defaultDataSource.open(dataSpec)
            }

            // Cache hit at the requested offset: read straight from SimpleCache without hitting network.
            val cachedAtPosition = cache.getCachedLength(cacheKey, dataSpec.position, 1L) > 0L
            val keptLength = ContentMetadata.getContentLength(cache.getContentMetadata(cacheKey)).takeIf { it > 0L }
            if (cachedAtPosition) {
                // Kept bytes of another file than the one this source began with: its position means nothing there.
                if (dataSpec.position > 0L && keptLength != null && fileLength != null && fileLength != keptLength) {
                    throw SourceChangedException("The song now comes from another file")
                }
                fileLength = keptLength ?: fileLength.takeIf { dataSpec.position > 0L }
                // The rest comes from the network, but only if that still is the same file.
                val restOfFile = DataSource.Factory {
                    RestOfFileDataSource(httpUpstreamFactory.createDataSource()) { spec, source, opened ->
                        val belongs = isVerifiedLosslessResponse(source.responseHeaders, cacheKey, source.uri ?: spec.uri) &&
                            isSameFile(spec, source, opened)
                        if (!belongs) onEvictInvalidKey(cacheKey)
                        belongs
                    }
                }
                val cachedSource = CacheDataSource.Factory()
                    .setCache(cache)
                    .setUpstreamDataSourceFactory(restOfFile)
                    .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                    .createDataSource()
                attachListeners(cachedSource)
                activeDataSource = cachedSource
                return cachedSource.open(dataSpec)
            }

            // Cache miss: open upstream ONCE and verify the response is genuinely lossless audio
            // before letting CacheDataSource write anything into SimpleCache.
            val upstream = httpUpstreamFactory.createDataSource()
            attachListeners(upstream)
            val openedLength = upstream.open(dataSpec)
            if (dataSpec.position > 0L && fileLength == null) fileLength = keptLength
            if (!isSameFile(dataSpec, upstream, openedLength)) {
                onEvictInvalidKey(cacheKey)
                upstream.close()
                throw SourceChangedException("The song now comes from another file")
            }
            // A fresh start with a new file: what is left of the old one must not end up behind it.
            if (keptLength != null && dataSpec.position == 0L && fileLength != null && fileLength != keptLength) {
                onEvictInvalidKey(cacheKey)
            }
            val headers = upstream.responseHeaders
            val isLossless = isVerifiedLosslessResponse(
                responseHeaders = headers,
                cacheKey = cacheKey,
                uri = upstream.uri ?: dataSpec.uri,
            )

            if (!isLossless) {
                // Fallback stream (e.g. YouTube WebM/Opus or M4A/AAC): serve straight from the
                // already-opened upstream socket and NEVER write into lossless_stream_cache.
                onEvictInvalidKey(cacheKey)
                activeDataSource = upstream
                return openedLength
            }

            val preOpened = PreOpenedDataSource(
                delegate = upstream,
                initialUri = dataSpec.uri,
                initialPosition = dataSpec.position,
                initialLength = openedLength,
            )
            val cacheSource = CacheDataSource.Factory()
                .setCache(cache)
                .setUpstreamDataSourceFactory(DataSource.Factory { preOpened })
                .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
                .createDataSource()
            activeDataSource = cacheSource
            return try {
                cacheSource.open(dataSpec)
            } catch (error: Throwable) {
                runCatching { upstream.close() }
                activeDataSource = null
                throw error
            }
        }

        private fun requireSameFile(dataSpec: DataSpec, source: DataSource, opened: Long) {
            if (isSameFile(dataSpec, source, opened)) return
            source.close()
            activeDataSource = null
            throw SourceChangedException("The song now comes from another file")
        }

        /** False only when both lengths are known and differ. A start from byte 0 may be any file. */
        private fun isSameFile(dataSpec: DataSpec, source: DataSource, opened: Long): Boolean {
            val total = totalLengthOf(source.responseHeaders, dataSpec, opened)
            if (dataSpec.position == 0L) {
                fileLength = total
                return true
            }
            val known = fileLength
            if (known == null) fileLength = total
            return known == null || total == null || known == total
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            activeDataSource?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): Uri? = activeDataSource?.uri

        override fun getResponseHeaders(): Map<String, List<String>> =
            activeDataSource?.responseHeaders ?: emptyMap()

        override fun close() {
            val current = activeDataSource
            activeDataSource = null
            current?.close()
        }
    }

    /** The network behind a partly kept song. [belongs] looks at every answer before a byte of it is used. */
    private class RestOfFileDataSource(
        private val delegate: DataSource,
        private val belongs: (DataSpec, DataSource, Long) -> Boolean,
    ) : DataSource by delegate {
        override fun open(dataSpec: DataSpec): Long {
            val opened = delegate.open(dataSpec)
            if (belongs(dataSpec, delegate, opened)) return opened
            delegate.close()
            throw SourceChangedException("The song now comes from another file")
        }

        override fun getResponseHeaders(): Map<String, List<String>> = delegate.responseHeaders
    }

    companion object {
        private const val TAG = "LosslessStreamCache"
        private const val METADATA_SOURCE = ContentMetadata.KEY_CUSTOM_PREFIX + "pixlaudio_source"
        const val CACHE_DIR_NAME = "lossless_stream_cache"
        const val PREFS_NAME = "lossless_stream_cache_prefs"
        private const val KEY_CAP_GB = "lossless_stream_cache_cap_gb"

        /** Local loopback header emitted by [CloudStreamProxy] to signal verified lossless audio vs lossy fallback. */
        const val HEADER_LOSSLESS_VERIFIED = "X-PixlAudio-Lossless"

        /** Prefix for all `DataSpec.key` values routed into the bounded lossless LRU cache. */
        const val KEY_PREFIX = "lossless:"
        const val DASH_KEY_PREFIX = "lossless:dash:"

        fun losslessKeyFor(trackId: String): String = "$KEY_PREFIX${trackId.trim()}"

        /** One segment of a song that comes in many. Never the key of a whole song, nor of a manifest (those are not kept). */
        fun segmentKeyFor(trackId: String, segment: String): String = "$DASH_KEY_PREFIX${trackId.trim()}:$segment"

        fun isLosslessCacheKey(key: String?): Boolean =
            key != null && key.startsWith(KEY_PREFIX) && key.length > KEY_PREFIX.length

        fun isDashCacheKey(key: String?): Boolean =
            key != null && key.startsWith(DASH_KEY_PREFIX) && key.length > DASH_KEY_PREFIX.length

        /** Placeholder HTTPS URI used when serving a 100%-cached track straight from [SimpleCache]. */
        fun cachedUriFor(trackId: String): Uri =
            Uri.parse("https://lossless-cache.local/${trackId.trim()}.flac")

        /**
         * Verifies that an HTTP response actually carries lossless (`audio/flac` / DASH fMP4 FLAC)
         * or native Dolby Atmos (`audio/eac3-joc`, `audio/ac4`) audio before writing into
         * `lossless_stream_cache`. Explicitly rejects WebM/Opus, Ogg, MP3, AAC, and unverified
         * `audio/mp4` fallback streams.
         */
        internal fun isVerifiedLosslessResponse(
            responseHeaders: Map<String, List<String>>,
            cacheKey: String?,
            uri: Uri?,
        ): Boolean {
            val verifiedFlag = headerValue(responseHeaders, HEADER_LOSSLESS_VERIFIED)?.trim()
            if (verifiedFlag == "0" || verifiedFlag.equals("false", ignoreCase = true)) {
                return false
            }

            val contentType = headerValue(responseHeaders, "Content-Type")
                ?.substringBefore(';')
                ?.trim()
                ?.lowercase(Locale.ROOT)

            // Explicitly reject known lossy container MIME types regardless of cache key.
            if (contentType != null && (
                    contentType.contains("webm") ||
                    contentType.contains("ogg") ||
                    contentType.contains("opus") ||
                    contentType == "audio/mpeg" ||
                    contentType == "audio/aac" ||
                    contentType.startsWith("text/") ||
                    contentType.contains("xml") ||
                    contentType.contains("json")
                )
            ) {
                return false
            }

            if (contentType == "audio/flac" ||
                contentType == "audio/x-flac" ||
                contentType == "application/x-flac" ||
                contentType == "audio/eac3-joc" ||
                contentType == "audio/eac3" ||
                contentType == "audio/ac4"
            ) {
                return true
            }

            // DASH/fMP4 FLAC or Atmos segments (`audio/mp4` / `application/octet-stream` / `video/mp4`)
            // are accepted ONLY when explicitly tagged by the local proxy (`X-PixlAudio-Lossless: 1`)
            // or routed under a verified `lossless:dash:` key.
            val isMp4OrBinary = contentType == "audio/mp4" ||
                contentType == "video/mp4" ||
                contentType == "application/octet-stream" ||
                contentType == "binary/octet-stream" ||
                contentType == null
            if (verifiedFlag == "1" && isMp4OrBinary) return true
            if (isDashCacheKey(cacheKey) && isMp4OrBinary) return true

            val path = uri?.path?.lowercase(Locale.ROOT).orEmpty()
            if (contentType == null && (
                    path.endsWith(".flac") ||
                    path.endsWith(".ec3") ||
                    path.endsWith(".ac4")
                )
            ) {
                return true
            }
            return false
        }

        /**
         * Checks the leading bytes of a cached span for FLAC (`fLaC`), E-AC-3/Atmos (`0x0B 0x77`),
         * AC-4 (`0xAC 0x40`/`0xAC 0x41`), or ISO BMFF fMP4 (`ftyp`/`styp`/`moof`).
         */
        internal fun hasValidLosslessMagic(head: ByteArray, length: Int = head.size): Boolean {
            if (length < 4) return false
            // Raw FLAC: `fLaC`
            if (head[0] == 0x66.toByte() && head[1] == 0x4C.toByte() &&
                head[2] == 0x61.toByte() && head[3] == 0x43.toByte()
            ) {
                return true
            }
            // Reject WebM / Matroska EBML header (`1A 45 DF A3`) explicitly.
            if (head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() &&
                head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte()
            ) {
                return false
            }
            // Raw Dolby Digital Plus / Atmos E-AC-3 sync word (`0B 77`)
            if (head[0] == 0x0B.toByte() && head[1] == 0x77.toByte()) {
                return true
            }
            // Raw Dolby AC-4 sync word (`AC 40` / `AC 41`)
            if (head[0] == 0xAC.toByte() && (head[1] == 0x40.toByte() || head[1] == 0x41.toByte())) {
                return true
            }
            // ISO BMFF fMP4 FLAC / Atmos init & segment boxes: bytes 4..7 == `ftyp`, `styp`, or `moof`
            if (length >= 8) {
                val boxType = String(head, 4, 4, Charsets.US_ASCII)
                if (boxType == "ftyp" || boxType == "styp" || boxType == "moof") return true
            }
            return false
        }

        /** The whole file's length, from `Content-Range` or, for an unranged answer, from the answer's own length. */
        internal fun totalLengthOf(responseHeaders: Map<String, List<String>>, dataSpec: DataSpec, opened: Long): Long? =
            headerValue(responseHeaders, "Content-Range")?.substringAfter('/', "")?.trim()?.toLongOrNull()?.takeIf { it > 0L }
                ?: opened.takeIf { dataSpec.position == 0L && dataSpec.length == C.LENGTH_UNSET.toLong() && it > 0L }

        private fun headerValue(headers: Map<String, List<String>>, name: String): String? =
            headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }
                ?.value
                ?.firstOrNull()

        private fun readStoredCap(context: Context): LosslessStreamCacheCap {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val storedGb = prefs.getInt(KEY_CAP_GB, LosslessStreamCacheCap.DEFAULT.gigabytes)
            return LosslessStreamCacheCap.fromGigabytes(storedGb)
        }
    }
}
