package com.theveloper.pixelplay.presentation.viewmodel

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.artist.ArtistMatch
import com.theveloper.pixelplay.data.artist.ArtistPages
import com.theveloper.pixelplay.data.artist.CatalogSongs
import com.theveloper.pixelplay.data.artist.KnownSong
import com.theveloper.pixelplay.data.artist.Lettering
import com.theveloper.pixelplay.data.artist.LibraryArtists
import com.theveloper.pixelplay.data.artist.LovedArtists
import com.theveloper.pixelplay.data.artist.OnlineArtist
import com.theveloper.pixelplay.data.artist.OnlinePicture
import com.theveloper.pixelplay.data.artist.OnlineTrack
import com.theveloper.pixelplay.data.artist.OwnedSongs
import com.theveloper.pixelplay.data.artist.Who
import com.theveloper.pixelplay.data.cache.SongCacheStateCache
import com.theveloper.pixelplay.data.database.EngagementDao
import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.repository.ArtistImageRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.spotify.SpotifyRepository
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber

/** The name of an artist as a picture, as far as is known. */
@Immutable
sealed interface NameLook {
    /** Nobody has looked yet. Its place stays empty for a moment, then the name is written. */
    data object Unknown : NameLook

    /** There is no lettering: the name, in stretched letters. */
    data object Written : NameLook

    @Immutable
    data class Drawn(val lettering: Lettering) : NameLook
}

/** The full state of the artist page. */
data class ArtistDetailUiState(
    val name: String = "",
    /** The library's entry. Null for an artist it has nothing of. */
    val artist: Artist? = null,
    /** The library's songs, by album. */
    val songs: List<Song> = emptyList(),
    val albumSections: List<ArtistAlbumSection> = emptyList(),
    /** The listener's own picture, else the one the app found. */
    val effectiveImageUrl: String? = null,
    /** Null while it is being found out what there is. */
    val parts: ArtistParts? = null,
    /** Neither the disk nor the library alone can tell: the catalogue is being asked, and the page keeps places. */
    val isAsking: Boolean = false,
    /** The library has somebody else of this name, and nothing of this artist. */
    val isAnother: Boolean = false,
    val look: NameLook = NameLook.Unknown,
    /** In the online catalogue. */
    val onlineId: String? = null,
    val isLoading: Boolean = true,
    val error: String? = null,
)

@Immutable
data class ArtistAlbumSection(
    val albumId: Long,
    val title: String,
    val year: Int?,
    val albumArtUriString: String?,
    val songs: List<Song>
)

/**
 * The page of any artist. The library's part is there at once; the online catalogue adds its own when it is surely
 * the same artist ([ArtistPages]). A page that was open before comes from the disk, whole and at once.
 */
@HiltViewModel
class ArtistDetailViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val artistImageRepository: ArtistImageRepository,
    private val engagementDao: EngagementDao,
    private val pages: ArtistPages,
    private val catalogSongs: CatalogSongs,
    private val library: LibraryArtists,
    private val loved: LovedArtists,
    val themeStateHolder: ThemeStateHolder,
    savedStateHandle: SavedStateHandle
) : ViewModel() {

    private val givenName: String = savedStateHandle.get<String>("name").orEmpty()
    private val givenOnline: String? = savedStateHandle.get<String>("online")
    private val givenSong: String? = savedStateHandle.get<String>("song")?.takeIf { it.isNotBlank() }

    /** What was tapped has shown them already: their photo stays until there is a better one. */
    private val hint: PageHint? = PageHints.ofArtist(if (givenOnline != null) PageHints.online(givenOnline) else savedStateHandle.get<String>("artistId").orEmpty())

    private val _uiState = MutableStateFlow(ArtistDetailUiState(name = givenName.ifBlank { hint?.name.orEmpty() }, effectiveImageUrl = hint?.coverUri?.takeIf { it.isNotBlank() }))
    val uiState: StateFlow<ArtistDetailUiState> = _uiState.asStateFlow()

    val isLoved: StateFlow<Boolean> = combine(_uiState.map { LovedArtists.keyOf(it.name) }.distinctUntilChanged(), loved.keys) { key, keys -> key in keys }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private var pictureJob: Job? = null
    private var onlineJob: Job? = null

    /** What the page is being, or was, found out for. Any write to the library tells of the artist again. */
    private var onlineFor: String? = null

    /** The most popular ones, for "Play". */
    private var popular: List<Song> = emptyList()

    init {
        val id = savedStateHandle.get<String>("artistId")
        val artistId = id?.toLongOrNull()
        when {
            artistId != null -> load(artistId)
            id != null -> fail(context.getString(R.string.artist_detail_invalid_id))
            else -> fail(context.getString(R.string.artist_detail_id_not_found))
        }
    }

    private fun fail(words: String) = _uiState.update { it.copy(error = words, isLoading = false) }

    private fun load(id: Long) = viewModelScope.launch {
        try {
            val known = musicRepository.getArtistById(id).first()?.id
                ?: givenName.takeIf { it.isNotBlank() }?.let { musicRepository.getArtistIdByName(it) }
            if (known == null && givenName.isBlank()) return@launch fail(context.getString(R.string.artist_detail_not_found))
            val artists: Flow<Artist?> = if (known == null) flowOf(null) else musicRepository.getArtistById(known)
            val songs: Flow<List<Song>> = if (known == null) flowOf(emptyList()) else musicRepository.getSongsForArtist(known)
            combine(artists, songs) { artist, songsNow -> artist to songsNow }
                .distinctUntilChanged { old, new -> isSameArtistScreenInput(old.first, old.second, new.first, new.second) }
                .catch { e -> fail(context.getString(R.string.artist_error_loading_artist, e.localizedMessage ?: "")) }
                .collect { (artist, songsNow) -> show(artist, songsNow, wasKnown = known != null) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            fail(context.getString(R.string.artist_error_loading_artist, e.localizedMessage ?: ""))
        }
    }

    private suspend fun show(artist: Artist?, songs: List<Song>, wasKnown: Boolean) {
        if (artist == null && wasKnown && givenName.isBlank()) return fail(context.getString(R.string.artist_detail_not_found))
        // Sorting the whole catalogue of an artist is CPU work: off Main.
        val sections = withContext(Dispatchers.Default) { buildAlbumSections(songs) }
        val name = artist?.name ?: givenName
        val before = _uiState.value
        // It is about somebody the library has nothing of.
        if (before.isAnother) return
        val isSame = before.name == name && !before.isLoading
        _uiState.value = before.copy(
            name = name,
            artist = artist,
            songs = sections.flatMap { it.songs },
            albumSections = sections,
            effectiveImageUrl = when {
                !artist?.customImageUri.isNullOrBlank() && artist?.customImageUri != before.artist?.customImageUri -> artist?.customImageUri
                // The library knows its own artist better than what was seen before. Of another one it has the name at most.
                before.isLoading && givenOnline == null -> artist?.effectiveImageUrl?.takeIf { it.isNotBlank() } ?: before.effectiveImageUrl
                else -> before.effectiveImageUrl ?: artist?.effectiveImageUrl
            },
            isLoading = false,
            error = null,
        )
        if (isSame && onlineFor == name) refreshOwned() else {
            onlineFor = name
            onlineJob?.cancel()
            onlineJob = viewModelScope.launch { findOut(name) }
        }
    }

    // ---- What the catalogue adds

    private suspend fun findOut(name: String) {
        val mine = _uiState.value.songs
        // Whoever sings a song the library does not have may be somebody else than its artist of that name.
        val song = givenSong?.takeIf { title -> withContext(Dispatchers.Default) { ArtistMatch.songKey(title).let { key -> mine.none { ArtistMatch.songKey(it.title) == key } } } }
        val isNamed = givenOnline != null || song != null
        // The library's artist of this name, and the one the listener has opened. Null: nobody has found that out yet.
        val own = if (mine.isEmpty() && isNamed) Who(null) else pages.who(name) ?: Who(null).takeIf { mine.isEmpty() }
        val opened = if (givenOnline != null) Who(givenOnline) else if (song != null) pages.who(name, song) else Who(null)
        val isKnown = own != null && opened != null
        if (isKnown && mine.isNotEmpty() && opened.id != null && opened.id != own.id) leaveLibrary()
        val id = if (isKnown) opened.id ?: own.id else null
        val kept = id?.let { pages.kept(it) }
        val look = kept?.let { pages.keptLettering(it.id)?.let(NameLook::Drawn) ?: if (pages.knowsLettering(it.id)) NameLook.Written else null }
        val waiting = viewModelScope.launch {
            delay(NAME_WAITS_MS)
            _uiState.update { if (it.look == NameLook.Unknown) it.copy(look = NameLook.Written) else it }
        }
        if (kept != null) {
            put(kept, look)
            // For the next visit: what is shown stays as it is.
            val fresh = pages.page(kept.id) ?: kept
            drawName(fresh, fresh.lettering)
            waiting.cancel()
            return
        }
        if (isKnown && id == null) {
            // The catalogue has nobody who is surely this artist.
            waiting.cancel()
            return stayAlone()
        }
        // The library alone, if the catalogue takes its time or cannot be asked. What comes later moves nothing.
        _uiState.update { it.copy(isAsking = true) }
        val answer = CompletableDeferred<OnlineArtist?>()
        val asking = viewModelScope.launch { answer.complete(ask(name, song)) }
        try {
            // With nothing of the library to show meanwhile the places wait as long as the listener does.
            val inTime = if (mine.isEmpty()) answer.await() else withTimeoutOrNull(PATIENCE_MS) { answer.await() }
            if (inTime == null && mine.isNotEmpty()) {
                // Mostly the song they came by is by the library's own artist after all, whose page may be on the disk.
                val theirs = own?.id?.let { pages.kept(it) }
                if (theirs != null) put(theirs, null) else putLibrary()
            }
            val online = inTime ?: answer.await() ?: return stayAlone()
            if (inTime != null || _uiState.value.songs.isEmpty()) put(online, null) else addLate(online)
            drawName(online, online.lettering)
        } finally {
            asking.cancel()
            waiting.cancel()
        }
    }

    /** The page of the library and nothing else. */
    private suspend fun stayAlone() {
        if (_uiState.value.parts == null) putLibrary()
        _uiState.update { it.copy(look = if (it.look is NameLook.Drawn) it.look else NameLook.Written) }
        findPicture()
    }

    /** The library's artist only has the same name: nothing of theirs belongs here. */
    private fun leaveLibrary() = _uiState.update {
        it.copy(
            artist = null, songs = emptyList(), albumSections = emptyList(), parts = null,
            effectiveImageUrl = if (givenOnline != null) hint?.coverUri else null, isAnother = true,
        )
    }

    /** @param song of whoever was opened, when the library does not have it. */
    private suspend fun ask(name: String, song: String?): OnlineArtist? = try {
        val mine = _uiState.value.songs
        // Songs of the library say who its artist is. Another one is told by the song the listener came from.
        val (own, opened) = coroutineScope {
            val own = async { if (mine.isEmpty() && (givenOnline != null || song != null)) null else pages.idOf(name) { library.telling(mine) } }
            val opened = async { givenOnline ?: song?.let { title -> pages.idOf(name, title) { listOf(KnownSong(title)) } } }
            own.await() to opened.await()
        }
        // Without an answer about the library's own it stays what its name says.
        if (mine.isNotEmpty() && opened != null && opened != own && pages.who(name) != null) leaveLibrary()
        (opened ?: own)?.let { pages.page(it) }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.w(e, "the page of an artist could not be asked for")
        null
    }

    private suspend fun put(online: OnlineArtist, look: NameLook?) {
        val state = _uiState.value
        val parts = withContext(Dispatchers.Default) { ArtistPageModel.online(online, state.songs, state.albumSections) }
        remember(online.topSongs)
        showPicture(online)
        _uiState.update { it.copy(parts = parts, onlineId = online.id, look = look ?: it.look) }
    }

    /** The songs are on the screen already, and stay where they are. */
    private suspend fun addLate(online: OnlineArtist) {
        remember(online.topSongs)
        showPicture(online)
        val there = _uiState.value.parts ?: return
        val parts = withContext(Dispatchers.Default) { ArtistPageModel.late(there, online) }
        // A heart or a song that went away meanwhile changed the first songs, and nothing else.
        _uiState.update { it.copy(parts = parts.copy(top = it.parts?.top ?: parts.top), onlineId = online.id) }
    }

    private suspend fun putLibrary() {
        val state = _uiState.value
        val played = loadMostPlayed(state.songs)
        _uiState.update { it.copy(parts = ArtistPageModel.library(it.songs, it.albumSections, played)) }
    }

    /** The library has changed (a heart, a song that was saved): the same rows, with the songs as they are now. */
    private fun refreshOwned() = _uiState.update { state ->
        val parts = state.parts ?: return@update state
        val now = state.songs.associateBy { it.id }
        state.copy(parts = parts.copy(top = parts.top.map { row -> now[row.song.id]?.let { row.copy(song = it) } ?: row }.toPersistent()))
    }

    private suspend fun remember(tracks: List<OnlineTrack>) {
        withContext(Dispatchers.IO) { catalogSongs.register(tracks) }
        val mine = OwnedSongs(_uiState.value.songs)
        popular = tracks.map { ArtistPageModel.songRow(it, mine).song }
    }

    private suspend fun drawName(artist: OnlineArtist, theirs: OnlinePicture?) {
        val lettering = try {
            pages.lettering(artist.id, theirs)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.w(e, "a lettering could not be had")
            null
        }
        _uiState.update { it.copy(look = lettering?.let(NameLook::Drawn) ?: if (it.look is NameLook.Drawn) it.look else NameLook.Written) }
    }

    // ---- The picture

    /** The picture of an artist who was found by a song is surely theirs; one that was found by the name may not be. */
    private suspend fun showPicture(online: OnlineArtist) {
        val state = _uiState.value
        val picture = online.picture ?: return findPicture()
        if (!state.artist?.customImageUri.isNullOrBlank() || state.effectiveImageUrl == picture) return
        pictureJob?.cancel()
        suspend fun change() {
            // Its colours first: then picture and page change in one moment, from what is on the disk.
            withTimeoutOrNull(PICTURE_MS) { themeStateHolder.pageSchemes(picture) }
            _uiState.update { if (it.artist?.customImageUri.isNullOrBlank()) it.copy(effectiveImageUrl = picture) else it }
            state.artist?.let { artistImageRepository.setSureArtistImage(it.id, it.name, picture) }
        }
        // With nothing to show so far it may as well come when it is there.
        if (state.effectiveImageUrl == null) _uiState.update { it.copy(effectiveImageUrl = picture) }
        pictureJob = viewModelScope.launch { runCatching { change() }.onFailure { if (it is CancellationException) throw it } }
    }

    private fun findPicture() {
        val state = _uiState.value
        if (!state.effectiveImageUrl.isNullOrBlank()) return
        pictureJob?.cancel()
        pictureJob = viewModelScope.launch {
            val url = try {
                artistImageRepository.getEffectiveArtistImageUrl(artistId = state.artist?.id ?: SpotifyRepository.unifiedArtistId(state.name), artistName = state.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.w(e, "no picture of an artist")
                null
            }
            if (!url.isNullOrBlank()) _uiState.update { it.copy(effectiveImageUrl = url) }
        }
    }

    /**
     * Called from the UI when the user selects a custom image from the system photo picker.
     * Copies the image to internal storage, persists the path to DB, and triggers palette regeneration.
     */
    fun setCustomImage(sourceUri: Uri) {
        val artistId = _uiState.value.artist?.id ?: return
        // A background resolve of the previous image must not land after (and over) this one.
        pictureJob?.cancel()
        viewModelScope.launch {
            try {
                val internalPath = artistImageRepository.setCustomArtistImage(context, artistId, sourceUri)
                if (!internalPath.isNullOrBlank()) {
                    val oldEffectiveUrl = _uiState.value.effectiveImageUrl

                    // Regenerate palette from the new image url — invalidate old and warm-up new
                    if (!oldEffectiveUrl.isNullOrBlank() && oldEffectiveUrl != internalPath) {
                        themeStateHolder.forceRegenerateColorScheme(oldEffectiveUrl)
                    }
                    themeStateHolder.forceRegenerateColorScheme(internalPath)
                    _uiState.update { state ->
                        // Cache-busting: add timestamp to internalPath to force Coil to reload
                        val effectiveUrlWithBust = "$internalPath?t=${System.currentTimeMillis()}"
                        state.copy(
                            effectiveImageUrl = effectiveUrlWithBust,
                            artist = state.artist?.copy(customImageUri = internalPath)
                        )
                    }
                }
            } catch (e: Exception) {
                Log.e("ArtistDebug", "Failed to set custom image: ${e.message}")
            }
        }
    }

    /**
     * Back to the picture the app found.
     */
    fun clearCustomImage() {
        val artist = _uiState.value.artist ?: return
        pictureJob?.cancel()
        viewModelScope.launch {
            try {
                val oldEffectiveUrl = _uiState.value.effectiveImageUrl
                artistImageRepository.clearCustomArtistImage(context, artist.id)

                val deezerUrl = artistImageRepository.getArtistImageUrl(artist.name, artist.id)
                val newEffectiveUrl = deezerUrl.takeIf { !it.isNullOrBlank() }

                // Invalidate old custom image palette
                if (!oldEffectiveUrl.isNullOrBlank()) {
                    themeStateHolder.forceRegenerateColorScheme(oldEffectiveUrl)
                }

                _uiState.update { state ->
                    state.copy(
                        effectiveImageUrl = newEffectiveUrl,
                        artist = state.artist?.copy(customImageUri = null, imageUrl = deezerUrl)
                    )
                }

            } catch (e: Exception) {
                Log.e("ArtistDebug", "Failed to clear custom image: ${e.message}")
            }
        }
    }

    // ---- What the buttons do

    fun setLoved(isLoved: Boolean) = loved.set(_uiState.value.name, isLoved)

    /**
     * For "Play": what most people know first, then all the library has, album by album. Without a connection the
     * songs that are on the phone come first: the player gives up after a few that it cannot start.
     */
    fun songsToPlay(isOnline: Boolean): List<Song> {
        val songs = (popular + _uiState.value.songs).distinctBy { it.id }
        return if (isOnline) songs else songs.partition { it.isOnPhone() }.let { (here, away) -> here + away }
    }

    /** For "Shuffle": those, and every song that was listed before. Without a connection only what is on the phone, if anything is. */
    suspend fun songsToShuffle(isOnline: Boolean): List<Song> {
        if (!isOnline) return songsToPlay(isOnline = false).startableOffline()
        val state = _uiState.value
        val listed = state.onlineId?.let { pages.keptSongs(it) }.orEmpty().take(MOST_SHUFFLED)
        if (listed.isEmpty()) return songsToPlay(isOnline = true)
        withContext(Dispatchers.IO) { catalogSongs.register(listed) }
        return withContext(Dispatchers.Default) {
            val mine = OwnedSongs(state.songs)
            (songsToPlay(isOnline = true) + listed.map { ArtistPageModel.songRow(it, mine).song }).distinctBy { it.id }
        }
    }

    /** The newest release, to play it from the page. Empty when it cannot be had. */
    suspend fun songsOf(release: ArtistRelease): List<Song> {
        val state = _uiState.value
        val album = release.onlineId?.let { pages.album(it) }
        if (album == null) return state.albumSections.firstOrNull { it.albumId == release.libraryId }?.songs.orEmpty()
        withContext(Dispatchers.IO) { catalogSongs.register(album.tracks) }
        return withContext(Dispatchers.Default) { ArtistPageModel.album(album.tracks, state.songs) }
    }

    fun removeSong(songId: String) {
        _uiState.update { state ->
            val sections = state.albumSections.map { section -> section.copy(songs = section.songs.filterNot { it.id == songId }) }.filter { it.songs.isNotEmpty() }
            state.copy(
                albumSections = sections,
                songs = state.songs.filterNot { it.id == songId },
                parts = state.parts?.copy(top = state.parts.top.filterNot { it.song.id == songId }.toPersistent()),
            )
        }
    }

    /** What the listener has heard most, if anything. Asked in pieces: SQLite takes only so many ids at once. */
    private suspend fun loadMostPlayed(songs: List<Song>): List<Song> = runCatching {
        val byId = songs.associateBy { it.id }
        songs.map { it.id }.chunked(SQLITE_VARIABLE_CHUNK)
            .flatMap { chunk -> engagementDao.getTopPlayedAmong(chunk, ArtistPageModel.TOP_SONGS) }
            .sortedByDescending { it.playCount }
            .take(ArtistPageModel.TOP_SONGS)
            .mapNotNull { byId[it.songId] }
    }.getOrElse { if (it is CancellationException) throw it else emptyList() }

    private companion object {
        /** Longer the library's own songs do not wait for the internet. */
        const val PATIENCE_MS = 1_000L

        /** And a page without a name for no longer than this. */
        const val NAME_WAITS_MS = 900L
        const val PICTURE_MS = 8_000L
        const val MOST_SHUFFLED = 500

        /** Por debajo del límite histórico de 999 parámetros por consulta de SQLite. */
        const val SQLITE_VARIABLE_CHUNK = 900
    }
}

/** A file of the phone, or a whole copy of the song: one that was downloaded, or one that is left from listening. */
internal fun Song.isOnPhone(): Boolean =
    spotifyId.isNullOrBlank() || SongCacheStateCache.states.value[spotifyId].let { it == SongCacheState.DOWNLOADED || it == SongCacheState.CACHED }

/** What a shuffled queue may begin with when there is no connection. All of it when nothing is on the phone: then the player says what is wrong. */
internal fun List<Song>.startableOffline(): List<Song> = filter { it.isOnPhone() }.ifEmpty { this }

private fun List<ArtistSong>.toPersistent() = kotlinx.collections.immutable.persistentListOf<ArtistSong>().addAll(this)

/**
 * True when a new `(artist, songs)` pair would build exactly the same screen as the previous one, so the
 * reload can be skipped. The artist's stored image URL is ignored while no custom image is set: the
 * screen shows the URL it resolves itself, and the first visit writes that column right away.
 */
internal fun isSameArtistScreenInput(
    oldArtist: Artist?, oldSongs: List<Song>,
    newArtist: Artist?, newSongs: List<Song>
): Boolean {
    if (oldArtist == null || newArtist == null) return oldArtist == null && newArtist == null && oldSongs == newSongs
    fun Artist.shown() = if (customImageUri.isNullOrBlank()) copy(imageUrl = null) else this
    return oldArtist.shown() == newArtist.shown() && oldSongs == newSongs
}

private val songDisplayComparator = compareBy<Song> { it.discNumber ?: 1 }
    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
    .thenBy { it.title.lowercase() }

internal fun buildAlbumSections(songs: List<Song>): List<ArtistAlbumSection> {
    if (songs.isEmpty()) return emptyList()

    val sections = songs
        .groupBy { it.albumId to it.album }
        .map { (key, albumSongs) ->
            val sortedSongs = albumSongs.sortedWith(songDisplayComparator)
            val albumYear = albumSongs.mapNotNull { song -> song.year.takeIf { it > 0 } }.maxOrNull()
            val albumArtUri = albumSongs.firstNotNullOfOrNull { it.albumArtUriString }
            ArtistAlbumSection(
                albumId = key.first,
                title = (key.second.takeIf { it.isNotBlank() } ?: "Unknown Album"),
                year = albumYear,
                albumArtUriString = albumArtUri,
                songs = sortedSongs
            )
        }

    val (withYear, withoutYear) = sections.partition { it.year != null }
    val withYearSorted = withYear.sortedWith(
        compareByDescending<ArtistAlbumSection> { it.year ?: Int.MIN_VALUE }
            .thenBy { it.title.lowercase() }
    )
    val withoutYearSorted = withoutYear.sortedBy { it.title.lowercase() }

    return withYearSorted + withoutYearSorted
}
