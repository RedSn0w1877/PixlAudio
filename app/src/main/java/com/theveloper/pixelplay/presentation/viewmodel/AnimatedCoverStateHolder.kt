package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.data.canvas.AnimatedCoversMode
import com.theveloper.pixelplay.data.canvas.CanvasGate
import com.theveloper.pixelplay.data.canvas.CanvasLookup
import com.theveloper.pixelplay.data.canvas.CanvasResolution
import com.theveloper.pixelplay.data.canvas.CanvasResolver
import com.theveloper.pixelplay.data.canvas.CanvasShape
import com.theveloper.pixelplay.data.canvas.CanvasVideoCache
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.network.lyrics.BiniLyricsSource
import com.theveloper.pixelplay.data.network.lyrics.SongIsrcResolver
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.stream.StreamNetworkConditions
import com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy
import com.theveloper.pixelplay.di.AppScope
import com.theveloper.pixelplay.presentation.components.player.PlayerCoverLayout
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/**
 * Animated covers for the full player (data/canvas): finds the playing song's motion cover, picks
 * the video rendition the cover card needs, prefetches the next song's cover while this one plays,
 * and reports what happened for Developer mode. Process-scoped, so it keeps working while the
 * player is collapsed and survives the ViewModel; the UI only reads [playable] and plays it.
 *
 * Nothing here blocks the still cover: until a [Playable] for the current song exists (and after
 * any error) the card simply shows the still.
 */
@Singleton
class AnimatedCoverStateHolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: CanvasResolver,
    private val isrcResolver: SongIsrcResolver,
    val videoCache: CanvasVideoCache,
    private val preferences: UserPreferencesRepository,
    private val network: StreamNetworkConditions,
    @AppScope private val appScope: CoroutineScope,
) {
    /** A cover the card may play for [songId]. */
    @Immutable
    data class Playable(
        val songId: String,
        val isrc: String,
        val variantUrl: String,
        val shape: CanvasShape,
        /** Every segment is already on disk: plays on any network, even with Wi-Fi only. */
        val videoCached: Boolean,
        /** The setting and the network allow streaming it when it isn't cached. */
        val networkAllowed: Boolean,
    ) {
        val mayStream: Boolean get() = videoCached || networkAllowed
    }

    enum class Status { IDLE, OFF, NO_ISRC, LOOKING, WAITING_FOR_WIFI, FOUND, PLAYING, NONE, ERROR }

    /** What the Developer mode row shows for the current song. */
    @Immutable
    data class Diagnostics(
        val songId: String? = null,
        val status: Status = Status.IDLE,
        val sourceId: String? = null,
        val cacheHit: Boolean = false,
        val shape: CanvasShape? = null,
        val variant: String? = null,
        val videoCached: Boolean = false,
        val detail: String? = null,
    )

    private val _playable = MutableStateFlow<Playable?>(null)
    val playable: StateFlow<Playable?> = _playable.asStateFlow()

    private val _diagnostics = MutableStateFlow(Diagnostics())
    val diagnostics: StateFlow<Diagnostics> = _diagnostics.asStateFlow()

    val mode: StateFlow<AnimatedCoversMode> = preferences.animatedCoversModeFlow
        .stateIn(appScope, SharingStarted.Eagerly, AnimatedCoversMode.DEFAULT)

    @Volatile
    private var initialized = false

    /** Starts following the playing song. Called once by PlayerViewModel; later calls are ignored. */
    fun initialize(currentSong: Flow<Song?>, queue: StateFlow<List<Song>>) {
        if (initialized) return
        initialized = true
        appScope.launch(Dispatchers.IO) { resolver.pruneExpired() }
        appScope.launch(Dispatchers.Default) {
            combine(currentSong.distinctUntilChangedBy { it?.id }, mode) { song, mode -> song to mode }
                .collectLatest { (song, mode) -> follow(song, mode, queue) }
        }
    }

    fun setMode(mode: AnimatedCoversMode) {
        appScope.launch { preferences.setAnimatedCoversMode(mode) }
    }

    /** The cover player showed its first frame for [songId]. */
    fun onFirstFrame(songId: String) {
        _diagnostics.update(songId) { it.copy(status = Status.PLAYING) }
    }

    /** The cover video for [songId] played through once: all its segments are now cached. */
    fun onLooped(songId: String) {
        val p = _playable.value?.takeIf { it.songId == songId && !it.videoCached } ?: return
        _playable.value = p.copy(videoCached = true)
        _diagnostics.update(songId) { it.copy(videoCached = true) }
        appScope.launch(Dispatchers.IO) { resolver.markVideoCached(p.isrc, p.variantUrl) }
    }

    /** The cover video for [songId] failed. [sourceGone]: the server no longer has it (re-ask next time). */
    fun onPlaybackError(songId: String, sourceGone: Boolean) {
        val p = _playable.value?.takeIf { it.songId == songId } ?: return
        _playable.value = null
        _diagnostics.update(songId) { it.copy(status = Status.ERROR, detail = "playback") }
        appScope.launch(Dispatchers.IO) {
            if (sourceGone) resolver.forget(p.isrc) else resolver.markVideoCached(p.isrc, null)
        }
    }

    private suspend fun follow(song: Song?, mode: AnimatedCoversMode, queue: StateFlow<List<Song>>) {
        _playable.value = null
        if (song == null) {
            _diagnostics.value = Diagnostics()
            return
        }
        val songId = song.id
        if (mode == AnimatedCoversMode.OFF) {
            _diagnostics.value = Diagnostics(songId, Status.OFF)
            return
        }
        try {
            showCurrent(song, mode)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Timber.tag(TAG).d(t, "Animated cover failed")
            _diagnostics.value = Diagnostics(songId, Status.ERROR, detail = t.javaClass.simpleName)
        }
        // The next song's prefetch failing says nothing about this song's cover: keep its status.
        try {
            prefetchNext(song, mode, queue.value)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            Timber.tag(TAG).d(t, "Animated cover prefetch failed")
        }
    }

    private suspend fun showCurrent(song: Song, mode: AnimatedCoversMode) {
        val songId = song.id
        val isrc = isrcOf(song)
        if (isrc == null) {
            _diagnostics.value = Diagnostics(songId, Status.NO_ISRC)
            return
        }
        val conditions = conditions()
        val resolution = resolver.cached(isrc) ?: run {
            if (!CanvasGate.mayLookUp(mode, conditions)) {
                _diagnostics.value = Diagnostics(songId, Status.WAITING_FOR_WIFI)
                return
            }
            _diagnostics.value = Diagnostics(songId, Status.LOOKING)
            resolver.resolve(isrc)
        }
        val cover = resolution.cover
        if (cover == null) {
            _diagnostics.value = describeMiss(songId, resolution)
            return
        }
        // Network rules only: battery saver / remove animations are checked live by the card.
        val networkAllowed = CanvasGate.mayPlay(mode, conditions.copy(batterySaver = false), videoCached = false)
        // A variant already on disk plays without touching the network (Wi-Fi only included).
        val cachedVariant = resolution.cachedVariantUrl
        val variantUrl: String
        val variantLabel: String
        if (cachedVariant != null) {
            variantUrl = cachedVariant
            variantLabel = "cached"
        } else {
            if (!networkAllowed) {
                _diagnostics.value = Diagnostics(
                    songId, Status.WAITING_FOR_WIFI, cover.sourceId, resolution.cacheHit, cover.shape,
                )
                return
            }
            val variant = videoCache.variantFor(cover, targetShortSidePx())
            if (variant == null) {
                _diagnostics.value = Diagnostics(
                    songId, Status.ERROR, cover.sourceId, resolution.cacheHit, cover.shape, detail = "no rendition",
                )
                return
            }
            variantUrl = variant.url
            variantLabel = "${variant.width}x${variant.height}"
        }
        _playable.value = Playable(
            songId = songId,
            isrc = isrc,
            variantUrl = variantUrl,
            shape = cover.shape,
            videoCached = cachedVariant != null,
            networkAllowed = networkAllowed,
        )
        _diagnostics.value = Diagnostics(
            songId = songId,
            status = Status.FOUND,
            sourceId = cover.sourceId,
            cacheHit = resolution.cacheHit,
            shape = cover.shape,
            variant = variantLabel,
            videoCached = cachedVariant != null,
        )
    }

    /** Looks the next song up and, on an unmetered network, downloads its video, while this one plays. */
    private suspend fun prefetchNext(current: Song, mode: AnimatedCoversMode, queue: List<Song>) {
        val index = queue.indexOfFirst { it.id == current.id }
        val next = queue.getOrNull(index + 1)?.takeIf { index >= 0 } ?: return
        val isrc = isrcOf(next) ?: return
        val conditions = conditions()
        val resolution: CanvasResolution = resolver.cached(isrc)
            ?: if (CanvasGate.mayPrefetchLookup(mode, conditions)) resolver.resolve(isrc) else return
        val cover = resolution.cover ?: return
        val cached = resolution.cachedVariantUrl != null
        if (!CanvasGate.mayPrefetchVideo(mode, conditions, cached)) return
        val variant = videoCache.variantFor(cover, targetShortSidePx()) ?: return
        if (videoCache.prefetch(variant.url)) resolver.markVideoCached(isrc, variant.url)
    }

    private fun describeMiss(songId: String, resolution: CanvasResolution): Diagnostics {
        val lookup = resolution.lookup
        return when (lookup) {
            is CanvasLookup.Failed -> Diagnostics(songId, Status.ERROR, cacheHit = resolution.cacheHit, detail = lookup.message)
            is CanvasLookup.NotFound -> Diagnostics(
                songId, Status.NONE, cacheHit = resolution.cacheHit,
                detail = if (lookup.reason == CanvasLookup.Reason.NO_MATCH) "song not in catalog" else "no motion art",
            )
            is CanvasLookup.Found -> Diagnostics(songId, Status.FOUND, cacheHit = resolution.cacheHit)
        }
    }

    private suspend fun isrcOf(song: Song): String? =
        BiniLyricsSource.normalizeIsrc(isrcResolver.isrcFor(song))

    private suspend fun conditions(): CanvasGate.Conditions = withContext(Dispatchers.IO) {
        val c = network.current()
        CanvasGate.Conditions(
            unmetered = !c.metered,
            online = c.network != StreamPrefetchPolicy.Network.OFFLINE,
            dataSaver = c.dataSaver,
            // Battery saver also holds back the next song's video download (CanvasGate.mayPrefetchVideo).
            batterySaver = (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true,
        )
    }

    /** The cover card's width in pixels on this screen (the variant must be at least this sharp). */
    private fun targetShortSidePx(): Int {
        val metrics = context.resources.displayMetrics
        val gutter = PlayerCoverLayout.SIDE_GUTTER_DP * metrics.density
        return (minOf(metrics.widthPixels, metrics.heightPixels) - 2f * gutter).toInt().coerceAtLeast(1)
    }

    private inline fun MutableStateFlow<Diagnostics>.update(songId: String, change: (Diagnostics) -> Diagnostics) {
        val current = value
        if (current.songId == songId) value = change(current)
    }

    private companion object {
        const val TAG = "AnimatedCover"
    }
}
