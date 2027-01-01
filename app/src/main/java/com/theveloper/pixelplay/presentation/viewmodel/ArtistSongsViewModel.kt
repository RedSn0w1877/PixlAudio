package com.theveloper.pixelplay.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.artist.ArtistPages
import com.theveloper.pixelplay.data.artist.CatalogSongs
import com.theveloper.pixelplay.data.artist.EverySong
import com.theveloper.pixelplay.data.artist.OnlineRelease
import com.theveloper.pixelplay.data.artist.OwnedSongs
import com.theveloper.pixelplay.data.database.EngagementDao
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Every song by an artist, as it is to be shown now. */
@Immutable
data class ArtistSongsUi(
    val name: String,
    val cover: String? = null,
    val rows: List<ArtistListRow> = emptyList(),
    /** The same, songs only: what plays after the one that is tapped. */
    val songs: List<Song> = emptyList(),
    /** All of them, whatever is looked for. */
    val count: Int = 0,
    val order: ArtistSongOrder = ArtistSongOrder.POPULAR,
    val onlyMine: Boolean = false,
    /** Whether there is a difference between the listener's songs and all. */
    val hasOthers: Boolean = false,
    /** More songs are still coming. */
    val isReading: Boolean = true,
)

/** Every song by an artist, with search and order. What is typed stays here and is never stored. */
@HiltViewModel
class ArtistSongsViewModel internal constructor(
    savedState: SavedStateHandle,
    private val music: MusicRepository,
    private val engagement: EngagementDao,
    private val pages: ArtistPages,
    private val catalogSongs: CatalogSongs,
    private val background: CoroutineDispatcher,
) : ViewModel() {

    @Inject
    constructor(savedState: SavedStateHandle, music: MusicRepository, engagement: EngagementDao, pages: ArtistPages, catalogSongs: CatalogSongs) :
        this(savedState, music, engagement, pages, catalogSongs, Dispatchers.Default)

    val artistId: Long = savedState.get<String>("artistId")?.toLongOrNull() ?: 0L
    private val name = savedState.get<String>("name").orEmpty()
    private val onlineId = savedState.get<String>("online")?.takeIf { it.isNotBlank() }

    private val _words = MutableStateFlow("")
    val words: StateFlow<String> = _words.asStateFlow()

    private class How(val order: ArtistSongOrder, val onlyMine: Boolean)

    private val how = MutableStateFlow(How(ArtistSongOrder.POPULAR, onlyMine = false))

    private val registered = HashSet<String>()

    private val online: Flow<EverySong> = (if (onlineId == null) flowOf(EverySong(emptyList(), isWhole = true)) else pages.everySong(onlineId))
        .map { every ->
            // Before they are shown: each of them may be put into the queue at once.
            catalogSongs.register(every.songs.filter { registered.add(it.id) })
            every
        }
        .onStart { emit(EverySong(emptyList(), isWhole = false)) }

    private class All(val rows: List<ArtistSong>, val mine: Set<String>, val isWhole: Boolean)

    private val all: Flow<All> = combine(music.getSongsForArtist(artistId).distinctUntilChanged(), online) { mine, every ->
        All(ArtistSongList.all(every.songs, mine), mine.mapTo(HashSet()) { it.id }, every.isWhole)
    }

    private val plays: Flow<Map<String, Int>> = flow {
        emit(emptyMap())
        emit(engagement.getAllEngagements().associate { it.songId to it.playCount })
    }

    private val cover: Flow<String?> = flow {
        val artist = music.getArtistById(artistId).first()
        emit(artist?.customImageUri?.takeIf { it.isNotBlank() } ?: onlineId?.let { pages.kept(it)?.picture } ?: artist?.effectiveImageUrl)
    }

    val ui: StateFlow<ArtistSongsUi> = combine(all, how, _words.map { it.trim() }.distinctUntilChanged(), plays, cover) { all, how, words, plays, cover ->
        val rows = ArtistSongList.rows(all.rows, how.order, words, plays, all.mine.takeIf { how.onlyMine })
        ArtistSongsUi(
            name = name,
            cover = cover,
            rows = rows,
            songs = rows.mapNotNull { (it as? ArtistListRow.OfSong)?.row?.song },
            count = all.rows.size,
            order = how.order,
            onlyMine = how.onlyMine,
            hasOthers = all.mine.isNotEmpty() && all.rows.size > all.mine.size,
            isReading = !all.isWhole,
        )
    }.flowOn(background).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ArtistSongsUi(name))

    fun look(words: String) {
        _words.value = words
    }

    fun order(order: ArtistSongOrder) {
        how.value = How(order, how.value.onlyMine)
    }

    fun onlyMine(onlyMine: Boolean) {
        how.value = How(how.value.order, onlyMine)
    }
}

/** An album of the online catalogue. */
@Immutable
data class OnlineAlbumUi(
    val release: OnlineRelease? = null,
    val songs: List<Song> = emptyList(),
    val isLoading: Boolean = true,
)

@HiltViewModel
class OnlineAlbumViewModel @Inject constructor(
    savedState: SavedStateHandle,
    private val music: MusicRepository,
    private val pages: ArtistPages,
    private val catalogSongs: CatalogSongs,
) : ViewModel() {
    private val albumId = savedState.get<String>("albumId").orEmpty()
    private val artistId = savedState.get<String>("artist")?.toLongOrNull()

    private val _ui = MutableStateFlow(OnlineAlbumUi())
    val ui: StateFlow<OnlineAlbumUi> = _ui.asStateFlow()

    init {
        read()
    }

    /** Also once more, when it could not be had. */
    fun read() {
        _ui.value = OnlineAlbumUi()
        viewModelScope.launch {
            val album = try {
                pages.album(albumId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            val songs = if (album == null) emptyList() else withContext(Dispatchers.IO) {
                catalogSongs.register(album.tracks)
                val mine = OwnedSongs(artistId?.let { music.getSongsForArtist(it).first() }.orEmpty())
                album.tracks.map { track ->
                    // In the order of this album, and with its cover, whichever album the listener has the song from.
                    val own = mine.of(track) ?: CatalogSongs.songOf(track)
                    own.copy(trackNumber = track.number, discNumber = track.disc, albumArtUriString = own.albumArtUriString ?: track.cover)
                }
            }
            _ui.value = OnlineAlbumUi(album?.release, songs, isLoading = false)
        }
    }
}
