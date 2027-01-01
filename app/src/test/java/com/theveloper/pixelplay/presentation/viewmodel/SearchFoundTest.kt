package com.theveloper.pixelplay.presentation.viewmodel

import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.CatalogTrack
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.SearchFilterType
import com.theveloper.pixelplay.data.model.SearchResultItem
import com.theveloper.pixelplay.data.model.YouTubeMusicTrack
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** What was most likely meant, and which songs belong to which words. */
class SearchFoundTest {

    private fun song(title: String, artist: String = "Somebody") = SearchResultItem.SongItem(queueSong(title, title, artist))
    private fun artist(name: String, songs: Int = 1) = SearchResultItem.ArtistItem(Artist(name.hashCode().toLong(), name, songs))
    private fun album(title: String) = SearchResultItem.AlbumItem(Album(title.hashCode().toLong(), title, "Somebody", 2020, 0L, null, 3))
    // With a time of their own: two made one after the other are the same only within a millisecond.
    private fun playlist(name: String) = SearchResultItem.PlaylistItem(Playlist(name, name, emptyList(), createdAt = 1L, lastModified = 1L))

    private fun best(words: String, vararg items: SearchResultItem) = SearchOrder.answer(words, SearchFilterType.ALL, items.toList()).best

    @Test
    fun `the closest name is the best match`() {
        val kendrick = artist("Kendrick Lamar", 12)
        assertEquals("the artist's name begins with it", kendrick, best("kend", song("Like That", "Kendrick Lamar"), album("DAMN."), kendrick))
        val luther = song("luther", "Kendrick Lamar & SZA")
        assertEquals("the whole title beats the beginning of a name", luther, best("Luther", artist("Luther Vandross", 40), song("Alright"), luther))
        assertEquals("a word in the middle", album("good kid, m.A.A.d city"), best("city", song("Alright"), album("good kid, m.A.A.d city")))
        assertEquals("of equals the artist", artist("Drake"), best("drake", song("Drake"), album("Drake"), artist("Drake")))
        assertEquals(playlist("Gym"), best("gym", song("Something", "Gym Class Heroes"), playlist("Gym")))
    }

    @Test
    fun `accents, capitals and signs do not count`() {
        assertEquals(artist("Beyoncé"), best("BEYONCE", song("Halo", "Beyoncé"), artist("Beyoncé")))
        assertEquals(song("Mr. Brightside"), best("mr brightside", song("Mr. Brightside")))
    }

    @Test
    fun `without a name that fits the song is meant`() {
        val song = song("HUMBLE.", "Kendrick Lamar")
        assertEquals(song, best("kendrick humble", artist("Somebody Else", 50), song))
        assertEquals("signs alone fold to nothing", song, best("!!", artist("!!!", 50), song))
        assertNull(best("nothing"))
        val name = artist("Somebody Else")
        assertEquals(name, best("xyz", name))
    }

    @Test
    fun `closest first, equals as they came`() {
        val found = SearchOrder.answer(
            "love", SearchFilterType.ALL,
            listOf(song("Crazy in Love"), song("Alright", "Courtney Love"), song("Love Story"), song("LOVE."), song("Lovely"), artist("Love Inc", 2), artist("Lover", 9)),
        )
        assertEquals(listOf("LOVE.", "Love Story", "Lovely", "Crazy in Love", "Alright"), found.songs.map { it.title })
        assertEquals("the one with more songs", listOf("Lover", "Love Inc"), found.artists.map { it.name })
    }

    // ---- Online

    private fun track(id: String) = CatalogTrack(id, "Title $id", "Artist", "Album", null, 0L)
    private fun video(id: String) = YouTubeMusicTrack(id, "Title $id", "Artist", null, null, 0L)

    @Test
    fun `songs stay while the words go on, and go with other words`() {
        val kend = SearchOnline().expecting("kend").withCatalog(persistentListOf(track("a"))).withWeb(persistentListOf(video("b"))).copy(isSearching = false)
        val longer = kend.expecting("kendrick")
        assertTrue(longer.isSearching && longer.isOld)
        assertEquals(kend.catalog, longer.catalog)
        val answered = longer.withWeb(persistentListOf(video("c")))
        assertTrue("nothing of the old words stays beside a new answer", answered.catalog.isEmpty() && !answered.isOld)
        assertEquals("c", answered.top?.id)
        assertTrue("other words have nothing to do with these", kend.expecting("abba").isEmpty)
        assertTrue("one letter is not asked for", kend.expecting("k").run { isEmpty && !isSearching })
        assertSame("the same words are answered already", kend, kend.expecting("kend"))
        assertTrue("unless nobody could be reached", kend.copy(failed = true).expecting("kend").isSearching)
    }

    @Test
    fun `the first song online stays the first`() {
        val web = SearchOnline("kend").withWeb(persistentListOf(video("b")))
        assertEquals("b", web.withCatalog(persistentListOf(track("a"))).top?.id)
        val gone = web.without("b")
        assertTrue(gone.isEmpty)
        assertNull(gone.top)
    }
}
