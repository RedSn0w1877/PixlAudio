package com.theveloper.pixelplay.data.canvas

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.LeastRecentlyUsedCacheEvictor
import androidx.media3.datasource.cache.SimpleCache
import androidx.media3.exoplayer.hls.offline.HlsDownloader
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * The video side of animated covers: one size-capped LRU [SimpleCache] for the HLS segments
 * ([MAX_BYTES], its own folder, never the music cache), the data source the muted cover player
 * reads through, variant selection (one small master-playlist fetch per cover, memoised), and
 * prefetching a whole variant for the next song.
 */
@OptIn(UnstableApi::class)
class CanvasVideoCache(
    private val context: Context,
    private val http: CanvasHttp,
) {
    private val cache: SimpleCache by lazy {
        SimpleCache(
            File(context.cacheDir, DIR),
            LeastRecentlyUsedCacheEvictor(MAX_BYTES),
            StandaloneDatabaseProvider(context),
        )
    }

    private val variants = ConcurrentHashMap<String, List<HlsVariantPicker.Variant>>()

    /** Read-through cache for the cover player and the prefetcher. */
    val dataSourceFactory: CacheDataSource.Factory by lazy {
        CacheDataSource.Factory()
            .setCache(cache)
            .setUpstreamDataSourceFactory(
                DefaultHttpDataSource.Factory()
                    .setAllowCrossProtocolRedirects(false)
                    .setConnectTimeoutMs(10_000)
                    .setReadTimeoutMs(15_000)
            )
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
    }

    /** The cover's best variant playlist URL for a card [targetShortSidePx] wide, or null. */
    suspend fun variantFor(cover: AnimatedCover, targetShortSidePx: Int): HlsVariantPicker.Variant? {
        val list = variants[cover.videoUrl] ?: run {
            val response = http.get(cover.videoUrl)
            if (response.code !in 200..299) return null
            HlsVariantPicker.parse(response.body, cover.videoUrl)
                .filter { CatalogCanvasSource.isAllowedMediaUrl(it.url) }
                .also { if (it.isNotEmpty()) variants[cover.videoUrl] = it }
        }
        return HlsVariantPicker.pick(list, targetShortSidePx)
    }

    /** Downloads every segment of [variantUrl] into the cache. True when it all arrived. */
    suspend fun prefetch(variantUrl: String): Boolean = withContext(Dispatchers.IO) {
        val downloader = HlsDownloader(MediaItem.fromUri(variantUrl), dataSourceFactory)
        try {
            suspendCancellableCoroutine<Unit> { cont ->
                cont.invokeOnCancellation { downloader.cancel() }
                try {
                    downloader.download(null)
                    if (cont.isActive) cont.resumeWith(Result.success(Unit))
                } catch (t: Throwable) {
                    if (cont.isActive) cont.resumeWith(Result.failure(t))
                }
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Timber.tag(TAG).d(t, "Prefetch failed")
            false
        }
    }

    companion object {
        private const val TAG = "CanvasVideoCache"
        const val DIR = "animated_covers"

        /** Segment cache cap (LRU). A tall cover is ~3-12 MB at the size the card uses. */
        const val MAX_BYTES = 150L * 1024L * 1024L
    }
}
