package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import android.os.PowerManager
import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.data.canvas.AnimatedCoversMode
import com.theveloper.pixelplay.data.canvas.CanvasGate
import com.theveloper.pixelplay.data.canvas.CanvasIsrcFinder
import com.theveloper.pixelplay.data.canvas.CanvasLookup
import com.theveloper.pixelplay.data.canvas.CanvasResolution
import com.theveloper.pixelplay.data.canvas.CanvasResolver
import com.theveloper.pixelplay.data.canvas.CanvasShape
import com.theveloper.pixelplay.data.canvas.CanvasVideoCache
import com.theveloper.pixelplay.data.canvas.CatalogCanvasSource
import com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.network.lyrics.BiniLyricsSource
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.stream.StreamNetworkConditions
import com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy
import com.theveloper.pixelplay.di.AppScope
import com.theveloper.pixelplay.presentation.components.player.PlayerFullBleed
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
 * the video rendition the full-bleed cover needs, prefetches the next song's cover while this one plays,
 * and reports what happened for Developer mode. Process-scoped, so it keeps working while the
 * player is collapsed and survives the ViewModel; the UI only reads [playable] and plays it.
 *
 * Nothing here blocks the still cover: until a [Playable] for the current song exists (and after
 * any error) the player simply shows the still.
 *
 * Every way it can end without a moving cover is named in [Diagnostics] by its [Step] and a short
 * detail, for Developer mode › "Animated cover" (and, without titles or ISRCs, the diagnostics log).
 */
@Singleton
class AnimatedCoverStateHolder @Inject constructor(
    @ApplicationContext private val context: Context,
    private val resolver: CanvasResolver,
    private val isrcFinder: CanvasIsrcFinder,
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

    /** The pipeline step a song stopped at, in order. */
    enum class Step { ISRC, TOKEN, LOOKUP, NETWORK, RENDITION, DEVICE, PLAYER }

    /** Device settings that keep a found cover still (checked live by the player). */
    enum class DeviceBlock { BATTERY_SAVER, REMOVE_ANIMATIONS }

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
        /** Where it stopped; null while it is on track (found, playing, looking). */
        val step: Step? = null,
        /** Where the ISRC came from ("library" / "search"), once known. */
        val isrcOrigin: CanvasIsrcFinder.Origin? = null,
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
        _diagnostics.update(songId) { it.copy(status = Status.PLAYING, step = null, detail = null) }
    }

    /** The cover player was asked to play [songId] but drew nothing for a while ([state]: its state). */
    fun onNoFirstFrame(songId: String, state: String) {
        _diagnostics.update(songId) {
            if (it.status == Status.PLAYING) it else it.copy(step = Step.PLAYER, detail = "no first frame yet ($state)")
        }
        log("player: no first frame ($state)")
    }

    /** A found cover for [songId] stays still because of a device setting ([block]); null when none. */
    fun onDeviceBlock(songId: String, block: DeviceBlock?) {
        _diagnostics.update(songId) {
            when {
                block != null -> it.copy(step = Step.DEVICE, detail = deviceDetail(block))
                it.step == Step.DEVICE -> it.copy(step = null, detail = null)
                else -> it
            }
        }
        if (block != null) log("device: ${deviceDetail(block)}")
    }

    /** The cover video for [songId] played through once: all its segments are now cached. */
    fun onLooped(songId: String) {
        val p = _playable.value?.takeIf { it.songId == songId && !it.videoCached } ?: return
        _playable.value = p.copy(videoCached = true)
        _diagnostics.update(songId) { it.copy(videoCached = true) }
        appScope.launch(Dispatchers.IO) { resolver.markVideoCached(p.isrc, p.variantUrl) }
    }

    /** The cover video for [songId] failed. [sourceGone]: the server no longer has it (re-ask next time). */
    fun onPlaybackError(songId: String, sourceGone: Boolean, detail: String) {
        val p = _playable.value?.takeIf { it.songId == songId } ?: return
        _playable.value = null
        _diagnostics.update(songId) { it.copy(status = Status.ERROR, step = Step.PLAYER, detail = detail) }
        log("player: $detail")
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
            stop(Diagnostics(songId, Status.ERROR, step = Step.LOOKUP, detail = "unexpected " + t.javaClass.simpleName))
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
        val conditions = conditions()
        val mayLookUp = CanvasGate.mayLookUp(mode, conditions)
        val origin: CanvasIsrcFinder.Origin
        val isrc = when (val answer = isrcFinder.find(song, mayUseNetwork = mayLookUp)) {
            is CanvasIsrcFinder.Answer.Found -> {
                origin = answer.origin
                BiniLyricsSource.normalizeIsrc(answer.isrc)
            }
            is CanvasIsrcFinder.Answer.Missing -> {
                val waiting = answer.waitingForNetwork
                stop(
                    Diagnostics(
                        songId, if (waiting) Status.WAITING_FOR_WIFI else Status.NO_ISRC,
                        step = if (waiting) Step.NETWORK else Step.ISRC,
                        detail = if (waiting) "${answer.why}: ${gateReason(mode, conditions)}" else answer.why,
                    )
                )
                return
            }
            is CanvasIsrcFinder.Answer.Failed -> {
                stop(Diagnostics(songId, Status.ERROR, step = stepOf(answer.why), detail = answer.why))
                return
            }
        }
        if (isrc == null) {
            stop(Diagnostics(songId, Status.NO_ISRC, step = Step.ISRC, detail = "malformed ISRC"))
            return
        }
        val resolution = resolver.cached(isrc) ?: run {
            if (!mayLookUp) {
                stop(
                    Diagnostics(
                        songId, Status.WAITING_FOR_WIFI, step = Step.NETWORK, isrcOrigin = origin,
                        detail = gateReason(mode, conditions),
                    )
                )
                return
            }
            _diagnostics.value = Diagnostics(songId, Status.LOOKING, isrcOrigin = origin)
            resolver.resolve(isrc)
        }
        val cover = resolution.cover
        if (cover == null) {
            stop(describeMiss(songId, resolution).copy(isrcOrigin = origin))
            return
        }
        // Network rules only: battery saver / remove animations are checked live by the player.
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
                stop(
                    Diagnostics(
                        songId, Status.WAITING_FOR_WIFI, cover.sourceId, resolution.cacheHit, cover.shape,
                        step = Step.NETWORK, isrcOrigin = origin, detail = gateReason(mode, conditions),
                    )
                )
                return
            }
            val variant = videoCache.variantFor(cover, targetShortSidePx(cover.shape))
            if (variant == null) {
                stop(
                    Diagnostics(
                        songId, Status.ERROR, cover.sourceId, resolution.cacheHit, cover.shape,
                        step = Step.RENDITION, isrcOrigin = origin, detail = "no rendition in the playlist",
                    )
                )
                return
            }
            variantUrl = variant.url
            variantLabel = "${variant.width}x${variant.height}"
        }
        // Diagnostics first: the player reacts to [playable] and may add a device-setting note.
        _diagnostics.value = Diagnostics(
            songId = songId,
            status = Status.FOUND,
            sourceId = cover.sourceId,
            cacheHit = resolution.cacheHit,
            shape = cover.shape,
            variant = variantLabel,
            videoCached = cachedVariant != null,
            isrcOrigin = origin,
        )
        _playable.value = Playable(
            songId = songId,
            isrc = isrc,
            variantUrl = variantUrl,
            shape = cover.shape,
            videoCached = cachedVariant != null,
            networkAllowed = networkAllowed,
        )
    }

    /** Shows [d] and, for a real failure, logs its step (no title, no ISRC). */
    private fun stop(d: Diagnostics) {
        _diagnostics.value = d
        val step = d.step ?: return
        if (d.status == Status.NONE) return
        log("${step.name.lowercase()}: ${d.detail.orEmpty()}")
    }

    /** Why the network rule holds a lookup or a video back right now. */
    private fun gateReason(mode: AnimatedCoversMode, c: CanvasGate.Conditions): String = when {
        !c.online -> "offline"
        mode == AnimatedCoversMode.WIFI_ONLY && !c.unmetered -> "Wi-Fi only, and this network is metered"
        c.dataSaver && !c.unmetered -> "Data Saver on a metered network"
        else -> "network rule"
    }

    private fun stepOf(message: String): Step =
        if (message.startsWith(CatalogCanvasSource.TOKEN_PREFIX)) Step.TOKEN else Step.LOOKUP

    private fun deviceDetail(block: DeviceBlock): String = when (block) {
        DeviceBlock.BATTERY_SAVER -> "battery saver is on"
        DeviceBlock.REMOVE_ANIMATIONS -> "remove animations is on"
    }

    private fun log(message: String) {
        Timber.tag(TAG).i(message)
        DiagnosticsLog.event(TAG, message)
    }

    /** Looks the next song up and, on an unmetered network, downloads its video, while this one plays. */
    private suspend fun prefetchNext(current: Song, mode: AnimatedCoversMode, queue: List<Song>) {
        val index = queue.indexOfFirst { it.id == current.id }
        val next = queue.getOrNull(index + 1)?.takeIf { index >= 0 } ?: return
        val conditions = conditions()
        val answer = isrcFinder.find(next, mayUseNetwork = CanvasGate.mayPrefetchLookup(mode, conditions))
        val isrc = (answer as? CanvasIsrcFinder.Answer.Found)?.isrc?.let(BiniLyricsSource::normalizeIsrc) ?: return
        val resolution: CanvasResolution = resolver.cached(isrc)
            ?: if (CanvasGate.mayPrefetchLookup(mode, conditions)) resolver.resolve(isrc) else return
        val cover = resolution.cover ?: return
        val cached = resolution.cachedVariantUrl != null
        if (!CanvasGate.mayPrefetchVideo(mode, conditions, cached)) return
        val variant = videoCache.variantFor(cover, targetShortSidePx(cover.shape)) ?: return
        if (videoCache.prefetch(variant.url)) resolver.markVideoCached(isrc, variant.url)
    }

    private fun describeMiss(songId: String, resolution: CanvasResolution): Diagnostics {
        val lookup = resolution.lookup
        return when (lookup) {
            is CanvasLookup.Failed -> Diagnostics(
                songId, Status.ERROR, cacheHit = resolution.cacheHit, detail = lookup.message, step = stepOf(lookup.message),
            )
            is CanvasLookup.NotFound -> Diagnostics(
                songId, Status.NONE, cacheHit = resolution.cacheHit, step = Step.LOOKUP,
                detail = if (lookup.reason == CanvasLookup.Reason.NO_MATCH) "song not in catalog" else "no motion art",
            )
            is CanvasLookup.Found -> Diagnostics(songId, Status.FOUND, cacheHit = resolution.cacheHit)
        }
    }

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

    /**
     * The shorter side, in pixels, the video is drawn at in the portrait player (full width at its
     * natural aspect, so the screen's width); the rendition must be at least this sharp, or the sharpest.
     */
    private fun targetShortSidePx(shape: CanvasShape): Int {
        val metrics = context.resources.displayMetrics
        val w = minOf(metrics.widthPixels, metrics.heightPixels)
        val h = maxOf(metrics.widthPixels, metrics.heightPixels)
        return PlayerFullBleed.videoShortSidePx(w, h, shape.aspect)
    }

    private inline fun MutableStateFlow<Diagnostics>.update(songId: String, change: (Diagnostics) -> Diagnostics) {
        val current = value
        if (current.songId == songId) value = change(current)
    }

    private companion object {
        const val TAG = "AnimatedCover"
    }
}
