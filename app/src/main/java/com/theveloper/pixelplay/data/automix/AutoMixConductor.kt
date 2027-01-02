package com.theveloper.pixelplay.data.automix

import android.content.Context
import android.os.BatteryManager
import android.os.Bundle
import android.os.PowerManager
import androidx.media3.common.MediaItem
import com.theveloper.pixelplay.data.cache.AudioCacheManager
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.spotify.SpotifyStreamProxy
import com.theveloper.pixelplay.data.stream.StreamNetworkConditions
import com.theveloper.pixelplay.data.stream.StreamPrefetchPolicy
import com.theveloper.pixelplay.utils.MediaItemBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** What AutoMix is doing, for everybody who shows it. */
sealed interface AutoMixState {
    data object Idle : AutoMixState
    /** Listens to the two songs, or makes the mix. [share] from 0 to 1. */
    data class Preparing(val fromId: String, val toId: String, val share: Float) : AutoMixState
    data class Ready(val fromId: String, val toId: String, val startsAtMs: Long) : AutoMixState
    /** The mix is heard. Until [turnsAtMs] (elapsed realtime) the old song is shown. */
    data class Mixing(val fromId: String, val toId: String, val startedAtMs: Long, val turnsAtMs: Long) : AutoMixState
}

/**
 * Decides what the kitchen does and when: as soon as a song plays, both it and the next one are listened to (each song once, ever), and the way
 * from the one into the other is made. Everything happens on this phone. When something isn't ready in time, or there is no good way, the change
 * is what it would be without AutoMix.
 */
@Singleton
class AutoMixConductor @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val preferences: UserPreferencesRepository,
    private val audioCache: AudioCacheManager,
    private val proxy: dagger.Lazy<SpotifyStreamProxy>,
    private val network: StreamNetworkConditions,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate); private val kitchen = AutoMixKitchen(context, scope); private val shelf by lazy { AutoMixShelf(MixerService.shelfDir(context)) }
    /** Whether this build can do it at all. */
    val isHere: Boolean by lazy { AutoMixBrain.isHere(context) }
    /** Switched on, and possible. */
    val isOn: Flow<Boolean> = preferences.autoMixEnabledFlow.combine(MutableStateFlow(Unit)) { on, _ -> on && isHere }.distinctUntilChanged()

    private val _state = MutableStateFlow<AutoMixState>(AutoMixState.Idle); val state: StateFlow<AutoMixState> = _state
    private var job: Job? = null; private var pair: Pair<String, String>? = null; private var mix: ReadyMix? = null; private var hopeless: Pair<String, String>? = null
    // What was heard in the last changes, so that the next one surprises.
    private val shapes = ArrayDeque<String>(); private val effects = ArrayDeque<Int>(); private val machines = ArrayDeque<String>(); private val styles = ArrayDeque<String>()
    /** The song that plays came in through a mix, which ended at this second of it. */
    private var enteredAt: Pair<String, Double>? = null

    /** Main thread. Starts to prepare the way from [from] into [to], unless that is happening already. */
    fun prepare(from: MediaItem, to: MediaItem) {
        val want = from.mediaId to to.mediaId; if (pair == want && (job?.isActive == true || mix != null || hopeless == want)) return; job?.cancel(); pair = want; mix = null; if (!isHere) return
        if (!suits(from, to)) { hopeless = want; _state.value = AutoMixState.Idle; return }
        job = scope.launch {
            try { mix = make(from, to); if (mix == null) { hopeless = want; _state.value = AutoMixState.Idle } else _state.value = AutoMixState.Ready(from.mediaId, to.mediaId, (mix!!.startsAt * 1000).toLong()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Timber.tag(TAG).w(e, "No mix this time"); hopeless = want; _state.value = AutoMixState.Idle }
        }
    }

    /** The finished mix for this change, if it lies ready. */
    fun ready(from: MediaItem, to: MediaItem): ReadyMix? = mix?.takeIf { pair == from.mediaId to to.mediaId && it.file.isFile }
    /** There will be none: no use in waiting. */
    fun isHopeless(from: MediaItem, to: MediaItem): Boolean = hopeless == from.mediaId to to.mediaId

    /** Main thread. Nothing is mixed any more (switched off, the music is played somewhere else). */
    fun stop() { job?.cancel(); job = null; pair = null; mix = null; hopeless = null; _state.value = AutoMixState.Idle; kitchen.close() }

    fun onMixStarted(m: ReadyMix, from: MediaItem, to: MediaItem, nowMs: Long) { _state.value = AutoMixState.Mixing(from.mediaId, to.mediaId, nowMs, nowMs + ((m.turns - m.runIn) * 1000).toLong())
        fun <T> ArrayDeque<T>.remember(x: List<T>, most: Int) { for (v in x.reversed()) addFirst(v); while (size > most) removeLast() }
        shapes.remember(listOf(m.shape), 4); effects.remember(m.effects, 60); machines.remember(m.machines, 16); styles.remember(listOf(m.style), 4); enteredAt = to.mediaId to m.inB(m.seconds) }
    fun onMixEnded(m: ReadyMix) { _state.value = AutoMixState.Idle; if (mix === m) mix = null; scope.launch(Dispatchers.IO) { runCatching { shelf.forget(m) } } }

    private suspend fun make(from: MediaItem, to: MediaItem): ReadyMix? {
        fun say(share: Float) { _state.value = AutoMixState.Preparing(from.mediaId, to.mediaId, share) }
        // The first seconds belong to the song that starts, and to people who skip.
        delay(SETTLE_MS); while (isTired()) delay(60_000); say(0f)
        val a = source(from) ?: return null; val b = source(to) ?: return null; val earliest = enteredAt?.takeIf { it.first == from.mediaId }?.second ?: 0.0
        withContext(Dispatchers.IO) { shelf.ready(a.key, b.key) }?.let { return it }; if (withContext(Dispatchers.IO) { shelf.noGood(a.key, b.key) }) return null
        if (!listen(b) { say(.45f * it) } || !listen(a) { say(.45f + .45f * it) }) return null
        val taste = preferences.autoMixTasteFlow.first()
        val order = Bundle().apply { putString(MixerService.KEY, a.key); putString(MixerService.OTHER, b.key); putString(MixerService.TASTE, taste.name); putDouble(MixerService.EARLIEST, earliest); putStringArrayList(MixerService.SHAPES, ArrayList(shapes)); putIntegerArrayList(MixerService.EFFECTS, ArrayList(effects)); putStringArrayList(MixerService.MACHINES, ArrayList(machines)); putStringArrayList(MixerService.STYLES, ArrayList(styles)) }
        val answer = kitchen.order(MixerService.MIX, order) { say(.9f + .1f * it) }; if (answer is AutoMixKitchen.Answer.Not) { Timber.tag(TAG).i("No mix: %s", answer.why); return null }
        return withContext(Dispatchers.IO) { shelf.ready(a.key, b.key) }
    }

    private class Source(val key: String, val path: String)

    /** The song's sound as a file on this phone. A streamed song is kept as a whole first, as the listening cache does anyway. */
    private suspend fun source(item: MediaItem): Source? = withContext(Dispatchers.IO) {
        val id = spotifyIdOf(item)
        if (id != null) { val f = audioCache.getPlayableFile(id) ?: if (StreamPrefetchPolicy.allowsFullNextSongCache(network.current())) audioCache.downloadAndCache(proxy.get(), id, isPermanent = false) else null; return@withContext f?.let { Source("$id|${it.length()}", it.absolutePath) } }
        val uri = item.localConfiguration?.uri ?: return@withContext null
        when (uri.scheme) { "file", null -> uri.path?.let(::File)?.takeIf { it.isFile }?.let { Source("${it.absolutePath}|${it.length()}|${it.lastModified()}", it.absolutePath) }; "content" -> Source("$uri|${runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } }.getOrNull() ?: 0}", uri.toString()); else -> null }
    }

    private suspend fun listen(s: Source, step: (Float) -> Unit): Boolean {
        if (withContext(Dispatchers.IO) { shelf.has(s.key) }) return true; if (withContext(Dispatchers.IO) { shelf.isHopeless(s.key) }) return false
        repeat(2) { when (val x = kitchen.order(MixerService.LISTEN, Bundle().apply { putString(MixerService.KEY, s.key); putString(MixerService.SOURCE, s.path) }, step)) {
            AutoMixKitchen.Answer.Done -> return true
            is AutoMixKitchen.Answer.Not -> { Timber.tag(TAG).w("Could not listen to a song: %s", x.why); if (x.why != AutoMixKitchen.GONE) { if (x.why != MixerService.STOPPED) withContext(Dispatchers.IO) { shelf.giveUp(s.key, x.why) }; return false } } } }
        return false
    }

    /** Songs of one album that follow each other belong together as they are, and neither very short nor very long ones are mixed. */
    private fun suits(from: MediaItem, to: MediaItem): Boolean {
        val a = from.mediaMetadata; val b = to.mediaMetadata; if (from.mediaId == to.mediaId) return false
        val album = a.albumTitle?.toString()?.trim().orEmpty(); val next = (a.trackNumber ?: 0) > 0 && b.trackNumber == (a.trackNumber ?: 0) + 1; if (album.isNotEmpty() && album.equals(b.albumTitle?.toString()?.trim(), ignoreCase = true) && next) return false
        return listOf(a, b).all { m -> (m.durationMs ?: 0L).let { it == 0L || it in SHORTEST_MS..SongSound.LONGEST_MS } }
    }

    /** The phone saves power, or its battery is nearly empty: the music matters more. */
    private fun isTired(): Boolean { val p = context.getSystemService(PowerManager::class.java); val b = context.getSystemService(BatteryManager::class.java); return p.isPowerSaveMode || (!b.isCharging && b.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) in 1..14) || p.currentThermalStatus >= PowerManager.THERMAL_STATUS_SEVERE }

    private fun spotifyIdOf(item: MediaItem): String? = (item.mediaMetadata.extras?.getString(MediaItemBuilder.EXTERNAL_EXTRA_SPOTIFY_ID) ?: item.localConfiguration?.uri?.takeIf { it.scheme == "spotify" }?.toString()?.removePrefix("spotify://")?.substringBefore('?')?.trim('/'))?.takeIf { it.isNotBlank() }

    private companion object { const val TAG = "AutoMix"; const val SETTLE_MS = 6_000L; const val SHORTEST_MS = 45_000L }
}
