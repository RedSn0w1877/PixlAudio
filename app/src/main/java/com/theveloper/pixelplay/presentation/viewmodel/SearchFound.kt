package com.theveloper.pixelplay.presentation.viewmodel

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.brain.BrainText
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.CatalogTrack
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.YouTubeMusicTrack
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/**
 * The newest answer of the search. What belongs to the library comes as one piece, for [query] and [filter];
 * [online] follows when the network has answered. Closest names first.
 *
 * @param query the words the library was asked for; empty while there is no answer.
 * @param best what was most likely meant. It is in its own list too.
 */
@Immutable
data class SearchFound(
    val query: String = "",
    val filter: SearchFilterType = SearchFilterType.ALL,
    val best: SearchResultItem? = null,
    val songs: ImmutableList<Song> = persistentListOf(),
    val artists: ImmutableList<Artist> = persistentListOf(),
    val albums: ImmutableList<Album> = persistentListOf(),
    val playlists: ImmutableList<Playlist> = persistentListOf(),
    val online: SearchOnline = SearchOnline(),
) {
    val hasNothingOwned: Boolean get() = songs.isEmpty() && artists.isEmpty() && albums.isEmpty() && playlists.isEmpty()

    /** Online there are only songs, so they have no place among artists, albums or playlists. */
    val wantsOnline: Boolean get() = filter == SearchFilterType.ALL || filter == SearchFilterType.SONGS
}

/**
 * Songs that are not in the library.
 *
 * @param query the words that were asked for last.
 * @param isOld these songs still belong to the words before; the first new answer takes all of them away.
 * @param top the first song found, for when the library has nothing. It stays the same while more arrives.
 * @param failed the network could not be reached.
 */
@Immutable
data class SearchOnline(
    val query: String = "",
    val isSearching: Boolean = false,
    val isOld: Boolean = false,
    val failed: Boolean = false,
    val catalog: ImmutableList<CatalogTrack> = persistentListOf(),
    val web: ImmutableList<YouTubeMusicTrack> = persistentListOf(),
    val top: OnlineSong? = null,
) {
    val isEmpty: Boolean get() = catalog.isEmpty() && web.isEmpty()

    /** [words] are asked for now. The songs stay until there are others, unless they have nothing to do with the new words. */
    fun expecting(words: String): SearchOnline = when {
        words.length < LEAST_WORDS -> SearchOnline(query = words)
        words == query && !failed -> this
        words.startsWith(query, ignoreCase = true) && query.isNotEmpty() || query.startsWith(words, ignoreCase = true) ->
            copy(query = words, isSearching = true, isOld = true, failed = false)
        else -> SearchOnline(query = words, isSearching = true)
    }

    fun withCatalog(tracks: ImmutableList<CatalogTrack>): SearchOnline = fresh().run {
        copy(catalog = tracks, top = top ?: tracks.firstOrNull()?.let(OnlineSong::Catalog))
    }

    fun withWeb(tracks: ImmutableList<YouTubeMusicTrack>): SearchOnline = fresh().run {
        copy(web = tracks, top = top ?: tracks.firstOrNull()?.let(OnlineSong::Web))
    }

    /** It is in the library now. */
    fun without(id: String): SearchOnline = copy(
        catalog = catalog.filterNot { it.spotifyId == id }.toImmutableList(),
        web = web.filterNot { it.videoId == id }.toImmutableList(),
        top = top?.takeIf { it.id != id },
    )

    private fun fresh() = if (isOld) SearchOnline(query, isSearching) else this

    companion object {
        /** One letter finds anything: not worth asking the network. */
        const val LEAST_WORDS = 2
    }
}

/** A song that has to be fetched before it plays. */
@Immutable
sealed interface OnlineSong {
    /** The id it goes by where it comes from. */
    val id: String
    val title: String
    val artist: String
    val coverUri: String?

    data class Catalog(val track: CatalogTrack) : OnlineSong {
        override val id get() = track.spotifyId
        override val title get() = track.title
        override val artist get() = track.artist
        override val coverUri get() = track.albumArtUrl
    }

    data class Web(val track: YouTubeMusicTrack) : OnlineSong {
        override val id get() = track.videoId
        override val title get() = track.title
        override val artist get() = track.artist
        override val coverUri get() = track.thumbnailUrl
    }
}

/**
 * Puts what the library found in order. The database sorts by name, so "luther" would stand far below every
 * song that only has Luther among its artists.
 */
internal object SearchOrder {
    fun answer(query: String, filter: SearchFilterType, items: List<SearchResultItem>): SearchFound {
        val words = BrainText.fold(query)
        val songs = items.filterIsInstance<SearchResultItem.SongItem>().closestFirst(words)
        // Of two with the same name the one with more songs is meant.
        val artists = items.filterIsInstance<SearchResultItem.ArtistItem>().sortedByDescending { it.artist.songCount }.closestFirst(words)
        val albums = items.filterIsInstance<SearchResultItem.AlbumItem>().closestFirst(words)
        val playlists = items.filterIsInstance<SearchResultItem.PlaylistItem>().closestFirst(words)
        return SearchFound(
            query = query,
            filter = filter,
            best = best(words, artists.firstOrNull(), songs.firstOrNull(), albums.firstOrNull(), playlists.firstOrNull()),
            songs = songs.map { it.song }.toImmutableList(),
            artists = artists.map { it.artist }.toImmutableList(),
            albums = albums.map { it.album }.toImmutableList(),
            playlists = playlists.map { it.playlist }.toImmutableList(),
        )
    }

    /** Equals keep the order they came in. */
    private fun <T : SearchResultItem> List<T>.closestFirst(words: String): List<T> =
        map { it to closeness(it.name, words) }.sortedByDescending { it.second }.map { it.first }

    /**
     * The closest name wins. Equals: the artist first, whose page leads to all the others. Where no name
     * fits the words, they were found in something else (the artist of a song), and the song is meant.
     */
    private fun best(
        words: String,
        artist: SearchResultItem.ArtistItem?,
        song: SearchResultItem.SongItem?,
        album: SearchResultItem.AlbumItem?,
        playlist: SearchResultItem.PlaylistItem?,
    ): SearchResultItem? {
        val found = listOfNotNull(artist, song, album, playlist)
        val closest = found.maxByOrNull { closeness(it.name, words) } ?: return null
        return if (closeness(closest.name, words) == NOT_IN_NAME) song ?: closest else closest
    }

    private val SearchResultItem.name: String
        get() = when (this) {
            is SearchResultItem.SongItem -> song.title
            is SearchResultItem.ArtistItem -> artist.name
            is SearchResultItem.AlbumItem -> album.title
            is SearchResultItem.PlaylistItem -> playlist.name
        }

    private const val NOT_IN_NAME = 0

    /** @param words folded, as [name] will be: without accents, capitals and signs. */
    fun closeness(name: String, words: String): Int {
        if (words.isEmpty()) return NOT_IN_NAME
        val folded = BrainText.fold(name)
        return when {
            folded == words -> 3
            folded.startsWith(words) -> 2
            " $words" in folded -> 1
            else -> NOT_IN_NAME
        }
    }
}
