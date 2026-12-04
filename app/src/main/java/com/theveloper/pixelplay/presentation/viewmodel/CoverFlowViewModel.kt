package com.theveloper.pixelplay.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.brain.Affinity
import com.theveloper.pixelplay.brain.Family
import com.theveloper.pixelplay.data.brain.BrainEngine
import com.theveloper.pixelplay.data.brain.BrainEngineChoice
import com.theveloper.pixelplay.data.brain.LibraryRids
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.presentation.screens.coverflow.CoverFlowMath
import com.theveloper.pixelplay.presentation.screens.coverflow.CoverFlowPick
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.random.Random
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** What Cover Flow shows: the toggle chips. */
enum class CoverFlowKind { ALBUMS, PLAYLISTS, ARTISTS }

/** One cover. [id] is the album / artist id as text, or the playlist id. */
@Immutable
data class CoverFlowItem(
    val key: String,
    val kind: CoverFlowKind,
    val id: String,
    val title: String,
    val subtitle: String,
    val artUri: String?,
    val songCount: Int,
    val letter: String,
)

@Immutable
data class CoverFlowUiState(
    val kind: CoverFlowKind = CoverFlowKind.ALBUMS,
    val items: ImmutableList<CoverFlowItem> = persistentListOf(),
    val loading: Boolean = true,
)

/** The back of the flipped cover. */
@Immutable
data class CoverFlowBack(
    val key: String,
    val loading: Boolean = true,
    val songs: ImmutableList<Song> = persistentListOf(),
)

/**
 * Cover Flow's data: the albums, playlists or artists as covers (sorted A to Z so the scrubber's letters mean
 * something), the track list behind a flipped cover, and where the shuffle lands (the brain's two lanes, see
 * [CoverFlowPick]). Playback itself goes through PlayerViewModel from the screen.
 */
@HiltViewModel
class CoverFlowViewModel @Inject constructor(
    private val musicRepository: MusicRepository,
    private val playlists: PlaylistPreferencesRepository,
    private val userPreferences: UserPreferencesRepository,
    private val brain: BrainEngine,
    private val libraryRids: LibraryRids,
) : ViewModel() {

    private val _state = MutableStateFlow(CoverFlowUiState())
    val state: StateFlow<CoverFlowUiState> = _state.asStateFlow()

    private val _back = MutableStateFlow<CoverFlowBack?>(null)
    val back: StateFlow<CoverFlowBack?> = _back.asStateFlow()

    private var loadJob: Job? = null
    private var backJob: Job? = null

    /** Brain stats of the items on screen, computed in the background once per list. */
    private var statsFor: List<CoverFlowItem>? = null
    private var statsJob: Job? = null
    @Volatile private var stats: List<CoverFlowPick.Stats>? = null
    @Volatile private var nu: Double = 0.25

    init {
        select(CoverFlowKind.ALBUMS)
    }

    fun select(kind: CoverFlowKind) {
        if (kind == _state.value.kind && loadJob != null) return
        _state.value = CoverFlowUiState(kind = kind, items = persistentListOf(), loading = true)
        _back.value = null
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            itemsFlow(kind).collectLatest { items ->
                _state.value = CoverFlowUiState(kind = kind, items = items, loading = false)
                prepareStats(items)
            }
        }
    }

    private fun itemsFlow(kind: CoverFlowKind) = when (kind) {
        CoverFlowKind.ALBUMS -> musicRepository.getAlbums().let { flow ->
            kotlinx.coroutines.flow.flow {
                flow.collect { albums ->
                    emit(withContext(Dispatchers.Default) {
                        albums.sortedBy { CoverFlowMath.sortKey(it.title) }.map { a ->
                            CoverFlowItem(
                                key = "al:${a.id}", kind = kind, id = a.id.toString(), title = a.title,
                                subtitle = a.albumArtist?.takeIf { it.isNotBlank() } ?: a.artist,
                                artUri = a.albumArtUriString, songCount = a.songCount, letter = CoverFlowMath.indexLetter(a.title),
                            )
                        }.toImmutableList()
                    })
                }
            }
        }
        CoverFlowKind.ARTISTS -> musicRepository.getArtists().let { flow ->
            kotlinx.coroutines.flow.flow {
                flow.collect { artists ->
                    emit(withContext(Dispatchers.Default) {
                        artists.sortedBy { CoverFlowMath.sortKey(it.name) }.map { a ->
                            CoverFlowItem(
                                key = "ar:${a.id}", kind = kind, id = a.id.toString(), title = a.name,
                                subtitle = "", artUri = a.customImageUri ?: a.imageUrl, songCount = a.songCount,
                                letter = CoverFlowMath.indexLetter(a.name),
                            )
                        }.toImmutableList()
                    })
                }
            }
        }
        CoverFlowKind.PLAYLISTS -> playlists.userPlaylistsFlow.let { flow ->
            kotlinx.coroutines.flow.flow {
                flow.collect { lists ->
                    val sorted = lists.sortedBy { CoverFlowMath.sortKey(it.name) }
                    // A playlist without a cover of its own shows its first song's art.
                    val firstArt = HashMap<String, String?>()
                    withContext(Dispatchers.IO) {
                        for (p in sorted) {
                            if (p.coverImageUri != null || p.songIds.isEmpty()) continue
                            firstArt[p.id] = runCatching {
                                musicRepository.getSongsByIds(p.songIds.take(4)).first().firstNotNullOfOrNull { it.albumArtUriString }
                            }.getOrNull()
                        }
                    }
                    emit(sorted.map { p ->
                        CoverFlowItem(
                            key = "pl:${p.id}", kind = kind, id = p.id, title = p.name, subtitle = "",
                            artUri = p.coverImageUri ?: firstArt[p.id], songCount = p.songIds.size,
                            letter = CoverFlowMath.indexLetter(p.name),
                        )
                    }.toImmutableList())
                }
            }
        }
    }

    /** Loads the track list for the flipped [item]. */
    fun openBack(item: CoverFlowItem) {
        if (_back.value?.key == item.key) return
        _back.value = CoverFlowBack(key = item.key)
        backJob?.cancel()
        backJob = viewModelScope.launch {
            val songs = songsOf(item)
            if (_back.value?.key == item.key) _back.value = CoverFlowBack(item.key, loading = false, songs = songs.toImmutableList())
        }
    }

    fun closeBack() {
        backJob?.cancel()
        _back.value = null
    }

    /** The item's songs in their natural order (album track order, playlist order). */
    suspend fun songsOf(item: CoverFlowItem): List<Song> = withContext(Dispatchers.IO) {
        runCatching {
            when (item.kind) {
                CoverFlowKind.ALBUMS -> musicRepository.getSongsForAlbum(item.id.toLong()).first().sortedWith(
                    compareBy<Song> { it.discNumber ?: 1 }
                        .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                        .thenBy { it.title.lowercase() }
                )
                CoverFlowKind.ARTISTS -> musicRepository.getSongsForArtist(item.id.toLong()).first()
                CoverFlowKind.PLAYLISTS -> {
                    val ids = playlists.userPlaylistsFlow.first().firstOrNull { it.id == item.id }?.songIds.orEmpty()
                    val byId = musicRepository.getSongsByIds(ids).first().associateBy { it.id }
                    ids.mapNotNull { byId[it] }
                }
            }
        }.onFailure { Timber.w(it, "Cover Flow: songs of %s", item.key) }.getOrDefault(emptyList())
    }

    // ── Shuffle: where it lands ──

    private fun prepareStats(items: List<CoverFlowItem>) {
        if (statsFor === items) return
        statsFor = items
        stats = null
        statsJob?.cancel()
        statsJob = viewModelScope.launch(Dispatchers.Default) {
            stats = runCatching { brainStats(items) }
                .onFailure { Timber.w(it, "Cover Flow: brain stats") }
                .getOrNull()
        }
    }

    /**
     * The brain's view of every item: its tracks' play weights, affinities and last plays, and its artists'
     * affinity. Null when the brain is switched off or has too little to go on (then the shuffle is weighted random).
     */
    private suspend fun brainStats(items: List<CoverFlowItem>): List<CoverFlowPick.Stats>? {
        if (items.isEmpty()) return null
        val engine = runCatching { userPreferences.brainEngineFlow.first() }.getOrDefault(BrainEngineChoice.BRAIN)
        if (BrainEngineChoice.clamp(engine) != BrainEngineChoice.BRAIN) return null
        val now = System.currentTimeMillis()
        val tracks = libraryRids.all(now)
        val kind = items.first().kind
        val indexOf = HashMap<String, Int>(items.size * 2)
        items.forEachIndexed { i, item -> indexOf[item.id] = i }
        // Song id -> item indexes (a playlist can hold a song another one holds too).
        val playlistIndexes: Map<String, IntArray>? = if (kind == CoverFlowKind.PLAYLISTS) {
            val lists = playlists.userPlaylistsFlow.first()
            val map = HashMap<String, ArrayList<Int>>()
            for (p in lists) {
                val i = indexOf[p.id] ?: continue
                for (songId in p.songIds) map.getOrPut(songId) { ArrayList(1) }.add(i)
            }
            map.mapValues { it.value.toIntArray() }
        } else null
        return brain.withState { loaded ->
            val affinity = loaded.affinity
            if (!BrainEngineChoice.hasState(affinity)) return@withState null
            nu = loaded.sessionNu(now)
            val p0 = Affinity.p0(affinity, now)
            val n = items.size
            val heard = DoubleArray(n)
            val affSum = DoubleArray(n)
            val last = LongArray(n)
            val liked = IntArray(n)
            val artistAff = DoubleArray(n) { -1.0 }
            fun add(i: Int, weight: Double, aff: Double, lastMs: Long, isLiked: Boolean, aid: Long) {
                if (weight > 0.0) {
                    heard[i] += weight
                    affSum[i] += aff * weight
                    if (lastMs > last[i]) last[i] = lastMs
                }
                if (isLiked) liked[i]++
                if (aid != 0L && Affinity.isHeard(affinity, Family.ARTIST, aid)) {
                    val a = Affinity.aff(affinity, Family.ARTIST, aid, now, p0)
                    if (a > artistAff[i]) artistAff[i] = a
                }
            }
            for (t in tracks) {
                val weight = Affinity.weight(affinity, Family.TRACK, t.rid, now)
                val aff = if (weight > 0.0) Affinity.aff(affinity, Family.TRACK, t.rid, now, p0) else 0.0
                val lastMs = if (weight > 0.0) Affinity.lastMs(affinity, Family.TRACK, t.rid) else 0L
                when (kind) {
                    CoverFlowKind.ALBUMS -> indexOf[t.song.albumId.toString()]?.let { add(it, weight, aff, lastMs, t.liked, t.aid) }
                    CoverFlowKind.ARTISTS -> indexOf[t.song.artistId.toString()]?.let { add(it, weight, aff, lastMs, t.liked, t.aid) }
                    CoverFlowKind.PLAYLISTS -> playlistIndexes?.get(t.song.id)?.forEach { add(it, weight, aff, lastMs, t.liked, t.aid) }
                }
            }
            List(n) { i ->
                CoverFlowPick.Stats(
                    index = i,
                    heard = heard[i],
                    aff = if (heard[i] > 0.0) affSum[i] / heard[i] else 0.0,
                    lastMs = last[i],
                    liked = liked[i],
                    artistAff = artistAff[i],
                    songCount = items[i].songCount,
                )
            }
        }
    }

    /**
     * Where the shuffle lands among [items], never on [current] when there is another: the brain's lane pick when
     * it has something to go on (waiting up to [STATS_WAIT_MS] for its stats), else weighted random.
     */
    suspend fun pickShuffle(items: List<CoverFlowItem>, current: Int): CoverFlowPick.Choice? = withContext(Dispatchers.Default) {
        val random = Random(System.nanoTime())
        if (statsFor === items) {
            if (stats == null) withTimeoutOrNull(STATS_WAIT_MS) { statsJob?.join() }
            val ready = stats
            if (ready != null && ready.size == items.size) {
                CoverFlowPick.choose(ready, nu, System.currentTimeMillis(), random, avoid = current)?.let { return@withContext it }
            }
        }
        CoverFlowPick.chooseRandom(IntArray(items.size) { items[it].songCount }, random, avoid = current)
    }

    private companion object {
        const val STATS_WAIT_MS = 1_200L
    }
}
