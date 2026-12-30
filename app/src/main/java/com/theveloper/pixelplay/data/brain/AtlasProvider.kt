package com.theveloper.pixelplay.data.brain

import android.content.Context
import com.theveloper.pixelplay.brain.GenreAtlas
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Where the genre atlas comes from: the bundled asset in the app, a plain object in tests. */
interface AtlasProvider {
    /** The parsed atlas, or null when it cannot be read. Parsing runs off the main thread; never called at app start. */
    suspend fun atlas(): GenreAtlas?

    /** The atlas if it is already in memory; never loads. */
    fun loadedOrNull(): GenreAtlas?
}

/**
 * Loads `genre-atlas-v1.json.gz` from the app's assets (docs/brain-spec.md, 3.5) the first time something needs a genre: about 175 KB
 * of gzip, 500 KB of JSON, parsed once on `Dispatchers.Default` into the id table and the two name maps. Nothing in the app asks for
 * it at start: the refresh worker, the Developer screen and (from the next milestone) Home do.
 *
 * The Android build unpacks every `.gz` asset and drops that ending, so an installed app finds it as `genre-atlas-v1.json`.
 */
@Singleton
class GenreAtlasStore @Inject constructor(
    @ApplicationContext private val context: Context,
) : AtlasProvider {
    private val lock = Mutex()

    @Volatile
    private var cached: GenreAtlas? = null

    /** When the last read failed (elapsed realtime): a bad asset is not parsed again by every caller of one Home plan. */
    @Volatile
    private var failedAtMs = NEVER

    override fun loadedOrNull(): GenreAtlas? = cached

    override suspend fun atlas(): GenreAtlas? {
        cached?.let { return it }
        if (recentlyFailed()) return null
        return lock.withLock {
            cached ?: if (recentlyFailed()) null else load().also {
                cached = it
                if (it == null) failedAtMs = android.os.SystemClock.elapsedRealtime()
            }
        }
    }

    private fun recentlyFailed(): Boolean {
        val at = failedAtMs
        return at != NEVER && android.os.SystemClock.elapsedRealtime() - at < RETRY_AFTER_MS
    }

    private suspend fun load(): GenreAtlas? = withContext(Dispatchers.Default) {
        try {
            val startedNanos = System.nanoTime()
            GenreAtlas.parse(readJson(context.assets::open)).also {
                // How long the first genre lookup costs on this phone (never at app start; docs/performance-report.md).
                com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics.recordTiming("brain_atlas_load", (System.nanoTime() - startedNanos) / 1_000_000)
            }
        } catch (e: kotlin.coroutines.cancellation.CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "brain: the genre atlas could not be loaded")
            null
        }
    }

    companion object {
        /** The atlas in `app/src/main/assets`. */
        const val ASSET = "genre-atlas-v1.json.gz"

        /** What it can be called inside an app: unpacked by the build, or left as it is. */
        internal val PACKAGED_NAMES = listOf(ASSET.removeSuffix(".gz"), ASSET)

        /** The atlas's JSON from the first of [PACKAGED_NAMES] that [open] has. Its first two bytes say whether it is packed, not its name. */
        internal fun readJson(open: (String) -> InputStream): String {
            for (name in PACKAGED_NAMES) {
                val asset = try {
                    open(name)
                } catch (e: FileNotFoundException) {
                    continue
                }
                return asset.buffered().use { input ->
                    input.mark(2)
                    val packed = input.read() == 0x1F && input.read() == 0x8B
                    input.reset()
                    String((if (packed) GZIPInputStream(input) else input).readBytes(), Charsets.UTF_8)
                }
            }
            throw FileNotFoundException(ASSET)
        }

        private const val NEVER = Long.MIN_VALUE
        private const val RETRY_AFTER_MS = 10L * 60 * 1000
    }
}
