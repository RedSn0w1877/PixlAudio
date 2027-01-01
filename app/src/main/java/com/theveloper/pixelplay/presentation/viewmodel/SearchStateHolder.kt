package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import com.theveloper.pixelplay.data.blocking.BlockedArtistsRepository
import com.theveloper.pixelplay.data.database.SpotifyDao
import com.theveloper.pixelplay.data.database.SpotifyMatchState
import com.theveloper.pixelplay.data.model.CatalogTrack
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchHistoryItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.YouTubeMusicTrack
import com.theveloper.pixelplay.data.model.toEntity
import com.theveloper.pixelplay.data.model.toSearchHistoryItem
import com.theveloper.pixelplay.data.network.spotify.SpotifyTrack
import com.theveloper.pixelplay.data.network.spotify.largestImageUrl
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryKind
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryRepository
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryRules
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.data.worker.SpotifyMatchWorker
import com.theveloper.pixelplay.data.youtube.InnerTubeClient
import com.theveloper.pixelplay.data.youtube.TrackMatcher
import com.theveloper.pixelplay.data.youtube.YouTubeSearchResult
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/**
 * Manages search state and operations.
 * Extracted from PlayerViewModel to improve modularity.
 *
 * Responsibilities:
 * - Search query execution: the library at once, the network as soon as the typing pauses
 * - Search filter management
 * - Search history (50 rows, loaded once and after a write; never per keystroke)
 *
 * Every answer knows what it was asked for and is dropped when something else has been asked since, so an
 * old one never takes the place of a newer one.
 */
@Singleton
class SearchStateHolder @Inject constructor(
    private val musicRepository: MusicRepository,
    private val searchHistoryRepository: SearchHistoryRepository,
    private val spotifyRepository: SpotifyRepository,
    private val spotifyDao: SpotifyDao,
    private val trackMatcher: TrackMatcher,
    private val innerTubeClient: InnerTubeClient,
    private val blockedArtists: BlockedArtistsRepository,
    @param:ApplicationContext private val context: Context,
) {
    private companion object {
        // Suficiente para no lanzar una consulta por tecla, pero corto: ahora que las
        // consultas de álbum y artista van limitadas, esperar 300 ms era la mayor parte
        // del retardo que se notaba al escribir.
        const val SEARCH_DEBOUNCE_MS = 160L

        /**
         * Más largo que el de la biblioteca a propósito: cada disparo es una petición de
         * red, y no hace falta lanzar una por cada tecla mientras se sigue escribiendo.
         */
        const val ONLINE_DEBOUNCE_MS = 420L
        const val ONLINE_RESULT_LIMIT = 20

        /** The catalogue stands over the other songs. They wait this long for it, or it would push them down. */
        const val CATALOG_HEAD_START_MS = 1_500L
    }

    /** @param atOnce nobody is typing: there is nothing to wait for. */
    private class SearchRequest(val query: String, val filter: SearchFilterType, val id: Long, val atOnce: Boolean)

    /** Replaced in tests, which have a clock of their own. */
    internal var background: CoroutineDispatcher = Dispatchers.IO

    private val _found = MutableStateFlow(SearchFound())
    val found = _found.asStateFlow()

    private val _selectedSearchFilter = MutableStateFlow(SearchFilterType.ALL)
    val selectedSearchFilter = _selectedSearchFilter.asStateFlow()

    private val _fetching = MutableStateFlow<ImmutableSet<String>>(persistentSetOf())

    /** Online songs that were tapped and are on their way, by [OnlineSong.id]. */
    val fetching = _fetching.asStateFlow()

    private val _fieldWanted = MutableStateFlow(false)

    /** The search button was tapped while its page is open: the field is to take the keyboard. */
    val fieldWanted = _fieldWanted.asStateFlow()

    private val _searchHistory = MutableStateFlow<ImmutableList<SearchHistoryItem>>(persistentListOf())
    val searchHistory = _searchHistory.asStateFlow()

    /**
     * Las pistas tal y como las devolvió cada sitio, por id. La UI sólo maneja sus propios
     * modelos; para importar hace falta el DTO original, así que se guarda aquí en vez de
     * arrastrarlo por toda la capa de presentación. Se sustituyen enteras con cada respuesta.
     */
    @Volatile private var catalogTracks: Map<String, SpotifyTrack> = emptyMap()
    @Volatile private var webResults: Map<String, YouTubeSearchResult> = emptyMap()

    private val libraryRequests = newestOnly<SearchRequest>()
    private val onlineRequests = newestOnly<String>()
    private val latestRequestId = AtomicLong(0L)

    private var scope: CoroutineScope? = null
    private var libraryJob: Job? = null
    private var onlineJob: Job? = null

    private fun <T> newestOnly() = MutableSharedFlow<T>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /**
     * Initialize with ViewModel scope.
     */
    fun initialize(scope: CoroutineScope) {
        this.scope = scope
        answerFromLibrary()
        answerFromNetwork()
    }

    // ---- Asking

    fun performSearch(query: String) = ask(query.trim(), atOnce = false)

    fun updateSearchFilter(filterType: SearchFilterType) {
        if (_selectedSearchFilter.value == filterType) return
        _selectedSearchFilter.value = filterType
        // What is typed stays typed: the words of the newest request, answered or not.
        if (asked.isNotEmpty()) ask(asked, atOnce = true)
    }

    private var asked = ""

    private fun ask(words: String, atOnce: Boolean) {
        asked = words
        val before = _found.value.online
        if (words.isEmpty()) {
            _found.value = SearchFound(filter = _selectedSearchFilter.value)
        } else {
            _found.update { it.copy(online = it.online.expecting(words)) }
        }
        libraryRequests.tryEmit(SearchRequest(words, _selectedSearchFilter.value, latestRequestId.incrementAndGet(), atOnce))
        // Another filter, or the same words once more: the network has nothing new to say.
        if (_found.value.online !== before) onlineRequests.tryEmit(words)
    }

    /** The network could not be reached: once more, for the same words. */
    fun searchOnlineAgain() {
        val words = asked
        if (words.length < SearchOnline.LEAST_WORDS) return
        _found.update { it.copy(online = it.online.expecting(words)) }
        onlineRequests.tryEmit(words)
    }

    // ---- Answering

    @OptIn(FlowPreview::class)
    private fun answerFromLibrary() {
        libraryJob?.cancel()
        libraryJob = scope?.launch {
            libraryRequests
                .debounce { if (it.atOnce || it.query.isEmpty()) 0L else SEARCH_DEBOUNCE_MS }
                .collectLatest { request ->
                    if (request.query.isEmpty()) return@collectLatest
                    try {
                        // It answers again when the library changes.
                        musicRepository.searchAll(request.query, request.filter)
                            .map { items -> SearchOrder.answer(request.query, request.filter, items) }
                            .flowOn(background)
                            .collect { show(request, it) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Timber.e(e, "Error performing search for query: ${request.query}")
                        show(request, SearchFound(request.query, request.filter))
                    }
                }
        }
    }

    private fun show(request: SearchRequest, answer: SearchFound) {
        if (request.id != latestRequestId.get()) return
        _found.update { answer.copy(online = it.online) }
    }

    /**
     * Lo que la biblioteca no tiene, en dos peticiones paralelas: el catálogo de Spotify y
     * YouTube Music directamente. Van aparte de la biblioteca porque tardan bastante más:
     * mezclarlas obligaría a esperar a la red para enseñar lo que ya está en el dispositivo.
     */
    @OptIn(FlowPreview::class)
    private fun answerFromNetwork() {
        onlineJob?.cancel()
        onlineJob = scope?.launch {
            onlineRequests
                .debounce { if (it.isEmpty()) 0L else ONLINE_DEBOUNCE_MS }
                .collectLatest { words ->
                    if (words.length < SearchOnline.LEAST_WORDS) return@collectLatest
                    coroutineScope {
                        val catalog = async { orNull("Catalogue") { catalogFor(words) } }
                        val web = async { orNull("YouTube Music") { webFor(words) } }
                        launch {
                            val tracks = web.await() ?: return@launch
                            withTimeoutOrNull(CATALOG_HEAD_START_MS) { catalog.join() }
                            showOnline(words) {
                                webResults = tracks.associateBy { it.videoId }
                                it.withWeb(tracks.map { track -> track.toYouTubeMusicTrack() }.toImmutableList())
                            }
                        }
                        catalog.await()?.let { tracks ->
                            showOnline(words) {
                                catalogTracks = tracks.associateBy { it.id!! }
                                it.withCatalog(tracks.map { track -> track.toCatalogTrack() }.toImmutableList())
                            }
                        }
                        // Nobody answered: then the songs of the words before are of no use either. The
                        // catalogue is silent about its troubles, and about being signed out.
                        val reached = web.await() != null || !catalog.await().isNullOrEmpty()
                        if (!reached) showOnline(words) { SearchOnline(words, isSearching = true, failed = true) }
                    }
                    showOnline(words) { it.copy(isSearching = false) }
                }
        }
    }

    private inline fun showOnline(words: String, change: (SearchOnline) -> SearchOnline) {
        _found.update { if (it.online.query == words) it.copy(online = change(it.online)) else it }
    }

    private suspend fun <T> orNull(what: String, search: suspend () -> List<T>): List<T>? = try {
        withContext(background) { search() }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "$what search failed")
        null
    }

    /**
     * Sólo pistas: esta sección lista canciones, y pedir un único tipo permite además traer más de ellas
     * dentro del tope que Spotify impone al total de la respuesta. Se filtran las ya importadas: enseñar
     * ahí algo que el usuario ya tiene sólo genera duplicados al tocarlo.
     */
    private suspend fun catalogFor(words: String): List<SpotifyTrack> {
        val tracks = spotifyRepository.searchCatalog(query = words, types = "track", limit = ONLINE_RESULT_LIMIT).tracks
        val owned = spotifyRepository.knownSpotifyIds()
        return tracks.asSequence()
            .filter { !it.id.isNullOrBlank() && it.id !in owned }
            .filterNot { track -> blockedArtists.current.isBlockedAnyName(track.artists.orEmpty().map { it.name }) }
            .distinctBy { it.id }
            .take(ONLINE_RESULT_LIMIT)
            .toList()
    }

    /** Una petición HTTP normal, sin PoToken ni WebView, ver [InnerTubeClient.searchMusic]. */
    private suspend fun webFor(words: String): List<YouTubeSearchResult> =
        innerTubeClient.searchMusic(words, limit = ONLINE_RESULT_LIMIT)
            .filterNot { blockedArtists.current.isBlockedItem(null, it.artist) }
            .distinctBy { it.videoId }

    // ---- Online songs

    /** Marks a tapped song as on its way while [work] runs; afterwards it is no longer "not in the library". */
    private suspend fun <T> fetch(id: String, work: suspend () -> T): T {
        _fetching.update { (it + id).toImmutableSet() }
        try {
            return work()
        } finally {
            _fetching.update { (it - id).toImmutableSet() }
            _found.update { it.copy(online = it.online.without(id)) }
        }
    }

    /**
     * Trae una pista encontrada en YouTube Music a la biblioteca y la reproduce — no hace
     * falta emparejador aquí (a diferencia de [playCatalogTrack]): el `videoId` ya se sabe
     * desde la propia búsqueda.
     *
     * @return el [Song] ya reproducible, o null si no se pudo importar.
     */
    suspend fun playYouTubeMusicTrack(videoId: String): Song? {
        val result = webResults[videoId] ?: return null
        return fetch(videoId) {
            withContext(background) {
                runCatching {
                    spotifyRepository.importYouTubeMusicTracks(listOf(result))
                    val syntheticId = spotifyRepository.youTubeMusicSyntheticId(videoId)
                    val unifiedId = SpotifyRepository.unifiedSongId(syntheticId)
                    musicRepository.getSong(unifiedId.toString()).first()
                }.onFailure {
                    Timber.w(it, "No se pudo reproducir de inmediato la pista de YouTube Music $videoId")
                }.getOrNull()
            }
        }
    }

    /**
     * Trae la pista a la biblioteca, la marca como favorita y arranca la búsqueda de su
     * audio — "que te guste" es lo único que hace falta para traerla: no hay un paso de
     * "añadir" aparte, y quitarla es tan simple como quitarle el "me gusta" (ver
     * [PlayerViewModel.toggleFavoriteSpecificSong], que borra de la biblioteca en vez de
     * sólo desmarcar cuando la pista sólo está aquí por haberla traído desde el catálogo).
     *
     * Sonar no es inmediato: Spotify sólo entrega metadatos, así que hasta que el
     * emparejador no encuentra el vídeo correspondiente no hay nada que reproducir.
     *
     * [onDone] recibe si se pudo lanzar la importación.
     */
    fun likeCatalogTrack(spotifyId: String, onDone: (Boolean) -> Unit = {}) {
        val track = catalogTracks[spotifyId]
        if (track == null) {
            onDone(false)
            return
        }
        scope?.launch {
            val ok = fetch(spotifyId) {
                runCatching {
                    withContext(background) {
                        spotifyRepository.importTracks(listOf(track))
                        val unifiedId = SpotifyRepository.unifiedSongId(spotifyId)
                        musicRepository.setFavoriteStatus(unifiedId.toString(), true)
                    }
                }.isSuccess
            }
            if (ok) SpotifyMatchWorker.enqueue(context, retryFailed = false)
            onDone(ok)
        }
    }

    /**
     * Igual que [likeCatalogTrack] pero para "tócala y suena ya": importa la pista y la
     * empareja aquí mismo en vez de dejarlo para el lote de [SpotifyMatchWorker], porque el
     * usuario está esperando a que suene, no a que le llegue una notificación luego.
     *
     * @return el [Song] ya reproducible, o null si no se encontró vídeo emparejable.
     */
    suspend fun playCatalogTrack(spotifyId: String): Song? {
        val track = catalogTracks[spotifyId] ?: return null
        return fetch(spotifyId) {
            withContext(background) {
                runCatching {
                    spotifyRepository.importTracks(listOf(track))
                    val unifiedId = SpotifyRepository.unifiedSongId(spotifyId)
                    musicRepository.setFavoriteStatus(unifiedId.toString(), true)

                    val entity = spotifyDao.getSongBySpotifyId(spotifyId)
                    // Fan-out with a cap: the sequential findMatch could leave the tap doing nothing for seconds.
                    val match = entity?.let { withTimeoutOrNull(20_000L) { trackMatcher.findMatchFanOut(it) } }
                    spotifyDao.updateMatch(
                        spotifyId = spotifyId,
                        videoId = match?.videoId,
                        score = match?.score,
                        state = if (match != null) SpotifyMatchState.MATCHED else SpotifyMatchState.UNMATCHED
                    )

                    if (match == null) null else musicRepository.getSong(unifiedId.toString()).first()
                }.onFailure {
                    Timber.w(it, "No se pudo reproducir de inmediato la pista de catálogo $spotifyId")
                }.getOrNull()
            }
        }
    }

    private fun YouTubeSearchResult.toYouTubeMusicTrack(): YouTubeMusicTrack = YouTubeMusicTrack(
        videoId = videoId,
        title = title,
        artist = artist.ifBlank { "Unknown Artist" },
        album = album,
        thumbnailUrl = thumbnailUrl,
        durationMs = (durationSeconds?.toLong() ?: 0L) * 1000L
    )

    private fun SpotifyTrack.toCatalogTrack(): CatalogTrack = CatalogTrack(
        spotifyId = id.orEmpty(),
        title = name?.ifBlank { null } ?: "Unknown title",
        artist = artists.orEmpty().mapNotNull { it.name?.ifBlank { null } }
            .joinToString(", ").ifBlank { "Unknown Artist" },
        album = album?.name?.ifBlank { null } ?: "Unknown Album",
        albumArtUrl = album?.images.largestImageUrl(),
        durationMs = durationMs ?: 0L
    )

    // ---- The field

    fun askForField() {
        _fieldWanted.value = true
    }

    /** The field has the keyboard now, or its page is gone. */
    fun fieldGiven() {
        _fieldWanted.value = false
    }

    // ---- What was searched before

    /** Reads the whole history (50 rows at most) once; called at start-up and after every write, not while typing. */
    fun loadSearchHistory(limit: Int = SearchHistoryRules.CAP) {
        scope?.launch { reloadSearchHistory(limit) }
    }

    /** Counts every change of the history: a slower look at an older one must not bring it back. */
    private var historyTurn = 0

    private suspend fun reloadSearchHistory(limit: Int = SearchHistoryRules.CAP) {
        val turn = ++historyTurn
        try {
            val rows = searchHistoryRepository.recent()
            val items = withArtists(rows.take(limit).map { it.toSearchHistoryItem() }).toImmutableList()
            if (turn == historyTurn) _searchHistory.value = items
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Error loading search history")
        }
    }

    /** Songs and albums say whose they are. */
    private suspend fun withArtists(items: List<SearchHistoryItem>): List<SearchHistoryItem> {
        val targets = items.filter { it.targetId != null }.groupBy { it.openKind }
        val artists = try {
            withContext(background) {
                val songs = targets[SearchHistoryKind.SONG].orEmpty().mapNotNull { it.targetId }.distinct()
                val albums = targets[SearchHistoryKind.ALBUM].orEmpty().mapNotNull { it.targetId?.toLongOrNull() }.distinct()
                buildMap<String?, String> {
                    if (songs.isNotEmpty()) for (song in musicRepository.getSongsByIds(songs).first()) put("${SearchHistoryKind.SONG.wire}:${song.id}", song.displayArtist)
                    for (id in albums) musicRepository.getAlbumById(id).first()?.let { put("${SearchHistoryKind.ALBUM.wire}:$id", it.artist) }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "The recent searches go without artists")
            emptyMap<String?, String>()
        }
        return items.map { item -> artists[item.targetKey]?.takeIf { it.isNotBlank() }?.let { item.copy(artist = it) } ?: item }
    }

    /** The IME search key or a voice result: remember the query (nothing is written in a private session). */
    fun onSearchQuerySubmitted(query: String) {
        recordSearch(query, null, null, null, null)
    }

    /** A result was opened or played: remember the query together with what it opened. */
    fun onSearchResultOpened(
        query: String,
        kind: SearchHistoryKind?,
        targetId: String?,
        targetTitle: String?,
        imageUrl: String?,
    ) {
        recordSearch(query, kind, targetId, targetTitle, imageUrl)
    }

    private fun recordSearch(
        query: String,
        kind: SearchHistoryKind?,
        targetId: String?,
        targetTitle: String?,
        imageUrl: String?,
    ) {
        scope?.launch {
            try {
                if (searchHistoryRepository.record(query, kind, targetId, targetTitle, imageUrl)) reloadSearchHistory()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error adding search history item")
            }
        }
    }

    /** What the last remove or Clear all took out, kept for exactly one Undo. */
    private var lastRemoved: List<SearchHistoryItem> = emptyList()

    /** Removes the row with this [key] (what the X on a row does). */
    fun deleteSearchHistoryItem(key: String) {
        scope?.launch {
            try {
                val item = _searchHistory.value.firstOrNull { it.key == key } ?: return@launch
                // The list shows one row per thing opened, so the X takes every row that points at the same target.
                val group = item.targetKey?.let { target -> _searchHistory.value.filter { it.targetKey == target } } ?: listOf(item)
                val ids = group.mapNotNull { it.id }
                if (ids.isEmpty()) return@launch
                lastRemoved = group
                val gone = group.mapTo(HashSet()) { it.key }
                historyTurn++
                _searchHistory.value = _searchHistory.value.filterNot { it.key in gone }.toImmutableList()
                searchHistoryRepository.remove(ids)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error deleting search history item")
                reloadSearchHistory()
            }
        }
    }

    /** Clear all: no confirmation, the screen offers Undo instead. */
    fun clearSearchHistory() {
        scope?.launch {
            try {
                lastRemoved = _searchHistory.value
                historyTurn++
                _searchHistory.value = persistentListOf()
                searchHistoryRepository.clear()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error clearing search history")
                reloadSearchHistory()
            }
        }
    }

    /** Puts back what the last remove or Clear all took out. */
    fun undoSearchHistoryRemoval() {
        scope?.launch {
            try {
                val rows = lastRemoved
                lastRemoved = emptyList()
                if (rows.isNotEmpty()) searchHistoryRepository.putBack(rows.map { it.toEntity() })
                reloadSearchHistory()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Error restoring search history")
            }
        }
    }

    fun onCleared() {
        libraryJob?.cancel()
        onlineJob?.cancel()
        scope = null
    }
}
