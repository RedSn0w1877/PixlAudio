package com.theveloper.pixelplay.presentation.viewmodel

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.brain.BrainText
import com.theveloper.pixelplay.data.artist.ArtistMatch
import com.theveloper.pixelplay.data.artist.CatalogSongs
import com.theveloper.pixelplay.data.artist.OnlineArtist
import com.theveloper.pixelplay.data.artist.OnlineArtistRef
import com.theveloper.pixelplay.data.artist.OnlineRelease
import com.theveloper.pixelplay.data.artist.OnlineTrack
import com.theveloper.pixelplay.data.artist.OwnedSongs
import com.theveloper.pixelplay.data.artist.ReleaseKind
import com.theveloper.pixelplay.data.model.Song
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

/** A song on an artist's page, and where it is from: "So Good · 2017". Who else is on it is left to the player. */
@Immutable
data class ArtistSong(val song: Song, val line: String) {
    val title: String = ArtistPageModel.short(song.title)
}

/** An album on an artist's page: of the catalogue ([onlineId]), of the library ([libraryId]), or of both. */
@Immutable
data class ArtistRelease(
    val title: String,
    val year: Int,
    val cover: String?,
    val kind: ReleaseKind,
    val onlineId: String? = null,
    val libraryId: Long? = null,
    /** `2026-11-19`, when it is known to the day. */
    val date: String = "",
) {
    val key: String get() = onlineId ?: "mine $libraryId $title"
}

/** What stands on an artist's page below the buttons. It is made once, so nothing on the page changes its place. */
@Immutable
data class ArtistParts(
    /** "Pop · Stockholm". Empty: then the songs and albums of the library are counted. */
    val line: String = "",
    val latest: ArtistRelease? = null,
    val top: ImmutableList<ArtistSong> = persistentListOf(),
    val albums: ImmutableList<ArtistRelease> = persistentListOf(),
    /** EPs and singles, shown with all the albums. */
    val smaller: ImmutableList<ArtistRelease> = persistentListOf(),
    val about: String = "",
    val similar: ImmutableList<OnlineArtistRef> = persistentListOf(),
)

internal object ArtistPageModel {
    const val TOP_SONGS = 5

    /** The page of an artist the catalogue knows. What the library has of it plays from there, and nothing of the library is missing. */
    fun online(artist: OnlineArtist, songs: List<Song>, sections: List<ArtistAlbumSection>): ArtistParts {
        val mine = OwnedSongs(songs)
        val sectionsByTitle = sections.associateBy { titleKey(it.title) }
        fun release(it: OnlineRelease) = ArtistRelease(short(it.title), it.year, it.cover, it.kind, it.id, sectionsByTitle[titleKey(it.title)]?.albumId, it.date)
        val albums = artist.albums.map(::release)
        val smaller = artist.singles.map(::release)
        val known = (albums + smaller + listOfNotNull(artist.latest?.let(::release))).mapTo(HashSet()) { titleKey(it.title) }
        val onlyMine = sections.filter { it.title.isRealAlbum() && titleKey(it.title) !in known }.map(::ofLibrary)
        val (single, whole) = onlyMine.partition { it.kind != ReleaseKind.ALBUM }
        return ArtistParts(
            line = listOf(shortGenre(artist.genre), artist.from).filter { it.isNotBlank() }.joinToString(" · "),
            latest = artist.latest?.let(::release),
            // Two versions of a song may both be the one the listener has: it stands there once.
            top = artist.topSongs.map { songRow(it, mine) }.distinctBy { it.song.id }.take(TOP_SONGS).ifEmpty { library(songs, sections, emptyList()).top }.toImmutableList(),
            albums = (albums + whole).sortedByDescending { it.year }.toImmutableList(),
            smaller = (smaller + single).sortedByDescending { it.year }.toImmutableList(),
            about = artist.about,
            similar = artist.similar.toImmutableList(),
        )
    }

    /** The page without the catalogue: no connection, or nobody there is surely this artist. */
    fun library(songs: List<Song>, sections: List<ArtistAlbumSection>, mostPlayed: List<Song>): ArtistParts = ArtistParts(
        top = (mostPlayed + songs).distinctBy { it.id }.take(TOP_SONGS).map { ArtistSong(it, lineOf(it.album, it.year)) }.toImmutableList(),
        albums = sections.filter { it.title.isRealAlbum() }.map(::ofLibrary).toImmutableList(),
    )

    /**
     * The library's page is on the screen already when the catalogue answers: it gets what moves nothing on it. Albums
     * come after those that are there. The newest release would push the songs down, and waits for the next visit.
     */
    fun late(there: ArtistParts, artist: OnlineArtist): ArtistParts {
        val whole = online(artist, emptyList(), emptyList())
        val known = (there.albums + there.smaller).mapTo(HashSet()) { titleKey(it.title) }
        fun List<ArtistRelease>.others() = filter { titleKey(it.title) !in known }
        return there.copy(
            line = whole.line,
            albums = (there.albums + whole.albums.others()).toImmutableList(),
            smaller = (there.smaller + whole.smaller.others()).toImmutableList(),
            about = whole.about,
            similar = whole.similar,
        )
    }

    /** An album of the catalogue, in its own order. What the listener has of it, from whichever album, plays from the library. */
    fun album(tracks: List<OnlineTrack>, songs: List<Song>): List<Song> = OwnedSongs(songs).each(tracks).mapIndexed { i, own ->
        val track = tracks[i]
        val song = own ?: CatalogSongs.songOf(track)
        song.copy(trackNumber = track.number, discNumber = track.disc, albumArtUriString = song.albumArtUriString ?: track.cover)
    }.distinctBy { it.id }

    fun songRow(track: OnlineTrack, mine: OwnedSongs): ArtistSong = ArtistSong(mine.of(track) ?: CatalogSongs.songOf(track), lineOf(track.album, track.year))

    fun lineOf(album: String, year: Int): String =
        listOfNotNull(short(album).takeIf { it.isRealAlbum() }, year.takeIf { it > 0 }?.toString()).joinToString(" · ")

    private val Credits = Regex("""\s*[(\[](feat\.?|ft\.?|featuring|with|from)\s[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)

    /** A title without its "(feat. ..)" and "(from ..)". */
    fun short(title: String): String = title.replace(Credits, "").trim().ifEmpty { title }

    private fun ofLibrary(section: ArtistAlbumSection) = ArtistRelease(
        title = section.title,
        year = section.year ?: 0,
        cover = section.albumArtUriString?.takeIf { it.isNotBlank() },
        // The library does not say what it is. One song of the same name is a single.
        kind = if (section.songs.size == 1 && titleKey(section.songs[0].title) == titleKey(section.title)) ReleaseKind.SINGLE else ReleaseKind.ALBUM,
        libraryId = section.albumId,
    )

    private fun String.isRealAlbum() = isNotBlank() && !equals("Unknown Album", ignoreCase = true)

    private fun titleKey(title: String) = ArtistMatch.songKey(title)

    /** The catalogue's own word for it is two. */
    private fun shortGenre(genre: String) = genre.replace("Hip-Hop/Rap", "Hip-hop").replace("R&B/Soul", "R&B").substringBefore('/')
}

/** How the list of every song is ordered. */
enum class ArtistSongOrder { POPULAR, PLAYED, NEWEST, OLDEST, TITLE, ALBUM }

/** A line of that list: a song, or the album the next ones are from. */
@Immutable
sealed interface ArtistListRow {
    @Immutable
    data class OfSong(
        val row: ArtistSong,
        /** Its number, where it stands below its album. */
        val track: Int? = null,
    ) : ArtistListRow

    @Immutable
    data class OfAlbum(val title: String, val year: Int, val cover: String?, val libraryId: Long?, val songs: List<Song>) : ArtistListRow
}

/** Puts the list together. Pure, and never on the main thread. */
internal object ArtistSongList {
    /** Everything: the catalogue's songs in its order, and after them what only the library has. */
    fun all(tracks: List<OnlineTrack>, songs: List<Song>): List<ArtistSong> {
        val mine = OwnedSongs(songs)
        val rows = tracks.map { ArtistPageModel.songRow(it, mine) }.distinctBy { it.song.id }
        val there = rows.mapTo(HashSet()) { it.song.id }
        return rows + songs.filter { it.id !in there }.distinctBy { it.id }.map { ArtistSong(it, ArtistPageModel.lineOf(it.album, it.year)) }
    }

    /**
     * @param plays how often each song was played, by its id.
     * @param library the ids of the listener's own songs; null to show all.
     */
    fun rows(all: List<ArtistSong>, order: ArtistSongOrder, words: String, plays: Map<String, Int>, library: Set<String>?): List<ArtistListRow> {
        val wanted = BrainText.fold(words)
        val shown = all.filter { row ->
            (library == null || row.song.id in library) &&
                (wanted.isEmpty() || wanted in BrainText.fold(row.song.title) || wanted in BrainText.fold(row.line) ||
                    wanted in BrainText.fold(row.song.displayArtist))
        }
        fun List<ArtistSong>.plain() = map { ArtistListRow.OfSong(it) }
        return when (order) {
            ArtistSongOrder.POPULAR -> shown.plain()
            ArtistSongOrder.PLAYED -> shown.sortedByDescending { plays[it.song.id] ?: 0 }.plain()
            ArtistSongOrder.NEWEST -> shown.sortedByDescending { it.song.year }.plain()
            ArtistSongOrder.OLDEST -> shown.sortedBy { if (it.song.year > 0) it.song.year else Int.MAX_VALUE }.plain()
            ArtistSongOrder.TITLE -> shown.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.song.title }).plain()
            ArtistSongOrder.ALBUM -> shown.groupBy { ArtistMatch.songKey(it.song.album) }.values
                .sortedWith(compareByDescending<List<ArtistSong>> { album -> album.maxOf { it.song.year } }.thenBy { it[0].song.album.lowercase() })
                .flatMap { album ->
                    val songs = album.sortedWith(compareBy({ it.song.discNumber ?: 1 }, { if (it.song.trackNumber > 0) it.song.trackNumber else Int.MAX_VALUE }, { it.song.title.lowercase() }))
                    val first = songs[0].song
                    val owned = songs.firstOrNull { library(it.song) }?.song
                    listOf(ArtistListRow.OfAlbum(first.album, album.maxOf { it.song.year }, songs.firstNotNullOfOrNull { it.song.albumArtUriString }, owned?.albumId, songs.map { it.song })) +
                        songs.mapIndexed { i, row -> ArtistListRow.OfSong(row, row.song.trackNumber.takeIf { it > 0 } ?: (i + 1)) }
                }
        }
    }

    /** One of the library: those of the catalogue have an album id as well, but no page for it. */
    private fun library(song: Song) = song.dateAdded > 0L
}
