package com.theveloper.pixelplay.presentation.viewmodel

import com.theveloper.pixelplay.data.artist.OnlineArtist
import com.theveloper.pixelplay.data.artist.OnlineRelease
import com.theveloper.pixelplay.data.artist.OnlineTrack
import com.theveloper.pixelplay.data.artist.ReleaseKind
import com.theveloper.pixelplay.data.model.Song
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What an artist's page is made of, from the catalogue and the library together. */
class ArtistPageModelTest {
    private fun mine(id: String, title: String, album: String = "Boat House", year: Int = 2025, number: Int = 1, ms: Long = 200_000) = Song.emptySong().copy(
        id = id, title = title, artist = "Mira Vale", artistId = 5, album = album, albumId = album.hashCode().toLong(), year = year, trackNumber = number, duration = ms, dateAdded = 1,
    )

    private fun track(id: String, title: String, album: String = "Boat House", date: String = "2025-03-01", ms: Long = 200_000) =
        OnlineTrack(id = id, title = title, artist = "Mira Vale", album = album, date = date, durationMs = ms)

    private fun release(id: String, title: String, year: Int, kind: ReleaseKind = ReleaseKind.ALBUM) = OnlineRelease(id, title, "Mira Vale", "$year-05-05", kind = kind)

    private val artist = OnlineArtist(
        id = "11", name = "Mira Vale", genre = "Hip-Hop/Rap", from = "Lund",
        latest = release("a1", "Boat House", 2025),
        topSongs = listOf(track("1", "Paper Boats"), track("2", "Anchor"), track("3", "C"), track("4", "D"), track("5", "E"), track("6", "F")),
        albums = listOf(release("a1", "Boat House", 2025), release("a0", "First", 2019)),
        singles = listOf(release("s1", "Anchor", 2024, ReleaseKind.SINGLE)),
    )

    @Test
    fun `a song the listener has plays from the library, the others from the catalogue`() {
        val own = mine("77", "Paper Boats (feat. Nils Ahlin)", ms = 202_000)
        val parts = ArtistPageModel.online(artist, listOf(own), buildAlbumSections(listOf(own)))
        assertEquals(5, parts.top.size)
        assertEquals("77", parts.top[0].song.id)
        assertTrue(parts.top[1].song.contentUriString.startsWith("spotify://"))
        assertEquals("Boat House · 2025", parts.top[0].line)
        assertEquals("Hip-hop · Lund", parts.line)
    }

    @Test
    fun `a live take the listener has is not the song`() {
        val parts = ArtistPageModel.online(artist, listOf(mine("77", "Paper Boats (Live)"), mine("78", "Anchor", ms = 400_000)), emptyList())
        assertTrue(parts.top.none { it.song.id in setOf("77", "78") })
    }

    @Test
    fun `albums only the library has stand among the others, none stands twice`() {
        val songs = listOf(mine("77", "Paper Boats"), mine("78", "Rare", album = "Demo Tape", year = 2021), mine("79", "More", album = "Demo Tape", year = 2021), mine("80", "x", album = "Unknown Album"))
        val parts = ArtistPageModel.online(artist, songs, buildAlbumSections(songs))
        assertEquals(listOf("Boat House", "Demo Tape", "First"), parts.albums.map { it.title })
        assertEquals("a1" to songs[0].albumId, parts.albums[0].onlineId to parts.albums[0].libraryId)
        assertNull(parts.albums[1].onlineId)
        assertEquals(listOf("Anchor"), parts.smaller.map { it.title })
    }

    @Test
    fun `without the catalogue the page is the library's, what is heard most first`() {
        val songs = (1..8).map { mine("$it", "Song $it", album = if (it < 5) "One" else "Two", year = if (it < 5) 2020 else 2022) }
        val parts = ArtistPageModel.library(songs, buildAlbumSections(songs), mostPlayed = listOf(songs[6]))
        assertEquals(listOf("7", "1", "2", "3", "4"), parts.top.map { it.song.id })
        assertEquals(listOf("Two", "One"), parts.albums.map { it.title })
        assertEquals("", parts.about)
        assertNull(parts.latest)
    }

    // ---- The list of every song

    private val all = ArtistSongList.all(
        listOf(track("1", "Paper Boats"), track("2", "Anchor", album = "First", date = "2019-01-01"), track("3", "Élan", album = "First", date = "2019-01-01")),
        listOf(mine("77", "Anchor", album = "First", year = 2019, number = 2), mine("78", "Rare", album = "Demo Tape", year = 2021)),
    )

    private fun titles(order: ArtistSongOrder, words: String = "", plays: Map<String, Int> = emptyMap(), library: Set<String>? = null) =
        ArtistSongList.rows(all, order, words, plays, library).map { if (it is ArtistListRow.OfSong) it.row.song.title else "[${(it as ArtistListRow.OfAlbum).title}]" }

    @Test
    fun `nothing of the library is missing, and each order does what it says`() {
        assertEquals(listOf("Paper Boats", "Anchor", "Élan", "Rare"), titles(ArtistSongOrder.POPULAR))
        assertEquals(listOf("Rare", "Anchor", "Paper Boats", "Élan"), titles(ArtistSongOrder.PLAYED, plays = mapOf("78" to 9, "77" to 3)))
        assertEquals(listOf("Paper Boats", "Rare", "Anchor", "Élan"), titles(ArtistSongOrder.NEWEST))
        assertEquals(listOf("Anchor", "Élan", "Rare", "Paper Boats"), titles(ArtistSongOrder.OLDEST))
        assertEquals("Anchor", titles(ArtistSongOrder.TITLE).first())
        assertEquals(listOf("[Boat House]", "Paper Boats", "[Demo Tape]", "Rare", "[First]", "Anchor", "Élan"), titles(ArtistSongOrder.ALBUM))
    }

    @Test
    fun `it is searched without accents, in titles and albums, and can be only the listener's own`() {
        assertEquals(listOf("Élan"), titles(ArtistSongOrder.POPULAR, "elan"))
        assertEquals(listOf("Anchor", "Élan"), titles(ArtistSongOrder.POPULAR, "first"))
        assertEquals(listOf("Anchor", "Rare"), titles(ArtistSongOrder.POPULAR, library = setOf("77", "78")))
        assertEquals(emptyList<String>(), titles(ArtistSongOrder.ALBUM, "nothing like it"))
    }

    @Test
    fun `an album of the library opens, one of the catalogue only plays`() {
        val albums = ArtistSongList.rows(all, ArtistSongOrder.ALBUM, "", emptyMap(), null).filterIsInstance<ArtistListRow.OfAlbum>()
        assertEquals(listOf(null, "Demo Tape".hashCode().toLong(), "First".hashCode().toLong()), albums.map { it.libraryId })
        assertEquals(listOf(1, 1, 2), albums.map { it.songs.size })
    }
}
