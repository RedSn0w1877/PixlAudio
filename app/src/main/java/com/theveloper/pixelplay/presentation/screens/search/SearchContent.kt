package com.theveloper.pixelplay.presentation.screens.search

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.Genre
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchHistoryItem
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.newlook.Choice
import com.theveloper.pixelplay.presentation.viewmodel.OnlineSong
import com.theveloper.pixelplay.presentation.viewmodel.SearchFound
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentSetOf

/** What the page below the field is. */
internal enum class SearchShows {
    /** The last few searches and the tiles to browse. */
    BROWSE,

    /** All searches that are remembered: the empty field waits for words. */
    RECENT,

    /** What was found. */
    RESULTS,
}

/**
 * All the Search page shows, without a word of what is typed: that only concerns the field.
 *
 * @param recents one for everything that was opened or searched, the newest first.
 * @param isPrivate nothing is remembered in a private session, and nothing shown.
 * @param tiles null for the moment until they are known.
 * @param genres of the songs in the library.
 * @param fetching online songs that were tapped and are on their way, by [OnlineSong.id].
 */
@Immutable
internal data class SearchContent(
    val shows: SearchShows = SearchShows.BROWSE,
    val recents: ImmutableList<SearchHistoryItem> = persistentListOf(),
    val isPrivate: Boolean = false,
    val tiles: BrowseTiles? = null,
    val genres: ImmutableList<Genre> = persistentListOf(),
    val genresAsList: Boolean = false,
    val found: SearchFound = SearchFound(),
    val fetching: ImmutableSet<String> = persistentSetOf(),
)

/** What is chosen with long presses. Only one kind at a time has buttons at the top, in this order. */
@Immutable
internal class SearchChoice(
    val songs: Choice<String> = none(),
    val playlists: Choice<String> = none(),
    val albums: Choice<Long> = none(),
    val genres: Choice<String> = none(),
) {
    /** How many, null while nobody is choosing. */
    val count: Int? = listOf(songs, playlists, albums, genres).firstOrNull { it.isActive }?.ids?.size

    companion object {
        private fun <T> none() = Choice<T>(false, emptySet()) { null }
    }
}

/** Everything that can be asked for on the Search page, except what is typed. */
internal sealed interface SearchAsk {
    // ---- Before anything is typed
    data class OpenRecent(val item: SearchHistoryItem) : SearchAsk

    /** Its words into the field, without searching yet. */
    data class FillIn(val item: SearchHistoryItem) : SearchAsk
    data class RemoveRecent(val item: SearchHistoryItem) : SearchAsk
    data object ClearRecents : SearchAsk
    data class Browse(val category: SearchCategory) : SearchAsk
    data class OpenGenre(val genre: Genre) : SearchAsk
    data class ChooseGenre(val genre: Genre) : SearchAsk
    data class GenresAsList(val list: Boolean) : SearchAsk

    // ---- Results

    /** A remembered search that begins with what is typed. */
    data class SearchAgain(val item: SearchHistoryItem) : SearchAsk
    data class OpenArtist(val artist: Artist) : SearchAsk
    data class PlayArtist(val artist: Artist) : SearchAsk
    data class OpenAlbum(val album: Album) : SearchAsk
    data class PlayAlbum(val album: Album) : SearchAsk
    data class ChooseAlbum(val album: Album) : SearchAsk
    data class OpenPlaylist(val playlist: Playlist, val picture: String?) : SearchAsk
    data class PlayPlaylist(val playlist: Playlist) : SearchAsk
    data class ChoosePlaylist(val playlist: Playlist) : SearchAsk

    /** Into the library and played. */
    data class PlayOnline(val song: OnlineSong) : SearchAsk

    /** Into the library and liked, without playing it. */
    data class LikeOnline(val song: OnlineSong.Catalog) : SearchAsk
    data object TryAgain : SearchAsk

    // ---- While things are chosen
    data object ChooseAll : SearchAsk
    data object MoreForChosen : SearchAsk
    data object StopChoosing : SearchAsk
}

/** The filters as tabs of the slider, in their order. */
internal enum class SearchTab(val filter: SearchFilterType, val words: Int, val icon: Int, val iconOn: Int = icon) {
    ALL(SearchFilterType.ALL, R.string.common_all, R.drawable.symbol_apps_24),
    SONGS(SearchFilterType.SONGS, R.string.library_tab_songs, R.drawable.symbol_music_note_24),
    ARTISTS(SearchFilterType.ARTISTS, R.string.library_tab_artists, R.drawable.symbol_artist_24, R.drawable.symbol_artist_filled_24),
    ALBUMS(SearchFilterType.ALBUMS, R.string.library_tab_albums, R.drawable.symbol_album_24, R.drawable.symbol_album_filled_24),
    PLAYLISTS(SearchFilterType.PLAYLISTS, R.string.library_tab_playlists, R.drawable.player_queue_music_24);

    companion object {
        fun of(filter: SearchFilterType): SearchTab = entries.first { it.filter == filter }
    }
}

/** What stands on the large card: the closest match of the library, or the first song online if the library has nothing. */
@Immutable
internal sealed interface SearchCard {
    data class Mine(val item: SearchResultItem) : SearchCard
    data class Online(val song: OnlineSong) : SearchCard

    /** The picture on the card, whose colours the page wears. */
    val picture: String?
        get() = when (this) {
            is Online -> song.coverUri
            is Mine -> when (item) {
                is SearchResultItem.ArtistItem -> item.artist.effectiveImageUrl
                is SearchResultItem.SongItem -> item.song.albumArtUriString
                is SearchResultItem.AlbumItem -> item.album.albumArtUriString
                is SearchResultItem.PlaylistItem -> item.playlist.coverImageUri
            }
        }?.takeIf { it.isNotBlank() }

    companion object {
        fun of(found: SearchFound): SearchCard? = found.best?.let(::Mine) ?: found.online.top?.takeIf { found.hasNothingOwned && found.wantsOnline }?.let(::Online)
    }
}

/** What a list has besides the thing on the card. */
internal fun List<Song>.without(card: SearchCard?): List<Song> {
    val id = ((card as? SearchCard.Mine)?.item as? SearchResultItem.SongItem)?.song?.id ?: return this
    return filterNot { it.id == id }
}

@JvmName("artistsWithout")
internal fun List<Artist>.without(card: SearchCard?): List<Artist> {
    val id = ((card as? SearchCard.Mine)?.item as? SearchResultItem.ArtistItem)?.artist?.id ?: return this
    return filterNot { it.id == id }
}

@JvmName("albumsWithout")
internal fun List<Album>.without(card: SearchCard?): List<Album> {
    val id = ((card as? SearchCard.Mine)?.item as? SearchResultItem.AlbumItem)?.album?.id ?: return this
    return filterNot { it.id == id }
}

@JvmName("playlistsWithout")
internal fun List<Playlist>.without(card: SearchCard?): List<Playlist> {
    val id = ((card as? SearchCard.Mine)?.item as? SearchResultItem.PlaylistItem)?.playlist?.id ?: return this
    return filterNot { it.id == id }
}
