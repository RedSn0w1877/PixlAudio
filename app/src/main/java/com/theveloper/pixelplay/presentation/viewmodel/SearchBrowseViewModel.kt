package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.data.model.Genre
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.presentation.screens.search.BrowseCovers
import com.theveloper.pixelplay.presentation.screens.search.BrowseTiles
import com.theveloper.pixelplay.presentation.screens.search.DefaultSearchCategories
import com.theveloper.pixelplay.ui.theme.CoverColorsCache
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** What the Search page shows before anything is typed: the cover it wears and the tiles to browse. */
@HiltViewModel
class SearchBrowseViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val music: MusicRepository,
    private val library: LibraryStateHolder,
    private val brain: BrainSessionStateHolder,
    /** The lettering of the artist on the large card. */
    val artists: com.theveloper.pixelplay.data.artist.LibraryArtists,
) : ViewModel() {

    /** Home wears today's mix and the Library its newest album; Search wears the song that was liked last. */
    val cover: StateFlow<String?> = combine(library.likedCover, library.newestAlbumCover) { liked, newest -> liked ?: newest }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val _tiles = MutableStateFlow<BrowseTiles?>(null)

    /** Null for the moment until they are known. */
    val tiles: StateFlow<BrowseTiles?> = _tiles.asStateFlow()

    init {
        viewModelScope.launch {
            library.genres.collectLatest { genres ->
                coroutineScope {
                    val began = System.nanoTime()
                    val read = async(Dispatchers.Default) { read(genres).also { colour(it, leftMs = COLOURS_MS - (System.nanoTime() - began) / 1_000_000L) } }
                    // With the signs of their genres for now, if the covers take long.
                    if (_tiles.value == null && withTimeoutOrNull(PATIENCE_MS) { read.join() } == null) _tiles.value = BrowseTiles()
                    _tiles.value = read.await()
                }
            }
        }
    }

    /** A genre the atlas lacks has no tile. All of them are there when the atlas cannot be asked. */
    private suspend fun read(genres: List<Genre>): BrowseTiles {
        val names = DefaultSearchCategories.map { it.name }
        val known = orNull { if (brain.brainEngineOn()) brain.genreStations.knownNames(names) else null }
        return BrowseCovers.tiles(
            categories = if (known == null) DefaultSearchCategories else DefaultSearchCategories.filter { it.name in known }.toImmutableList(),
            genres = genres,
            startStations = known != null,
            inBrain = if (known == null) emptyMap() else orNull { brain.genreStations.coversFor(names, System.currentTimeMillis()) }.orEmpty(),
            byTag = orNull { music.getGenreCovers() }.orEmpty(),
        )
    }

    /** The colours of the tiles that are seen first, so that these do not change in front of the listener. The others make their own. */
    private suspend fun colour(tiles: BrowseTiles, leftMs: Long) {
        if (leftMs <= 0) return
        withTimeoutOrNull(leftMs) {
            coroutineScope { tiles.categories.mapNotNull { tiles.covers[it.id] }.take(FIRST_TILES).forEach { launch { CoverColorsCache.main(context, it) } } }
        }
    }

    private suspend fun <T> orNull(read: suspend () -> T?): T? = try {
        read()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "The browse tiles go without something")
        null
    }

    private companion object {
        const val PATIENCE_MS = 500L

        /** Done before that is over. */
        const val COLOURS_MS = 450L
        const val FIRST_TILES = 10
    }
}
