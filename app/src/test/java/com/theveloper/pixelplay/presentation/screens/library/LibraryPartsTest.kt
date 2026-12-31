package com.theveloper.pixelplay.presentation.screens.library

import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.data.database.SpotifyMatchState
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.presentation.components.newlook.SongMark
import com.theveloper.pixelplay.presentation.viewmodel.newestCoverOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The small decisions of the library page. */
class LibraryPartsTest {

    private fun album(id: Long, title: String, added: Long, cover: String?) = Album(id, title, "", 0, added, cover, 1)

    @Test
    fun `the page wears the album that came last`() {
        assertEquals("b", newestCoverOf(listOf(album(1, "One", 10, "a"), album(2, "Two", 30, "b"), album(3, "Three", 20, "c"))))
        // One without a cover has no colours to give.
        assertEquals("c", newestCoverOf(listOf(album(1, "One", 40, null), album(2, "Two", 30, " "), album(3, "Three", 20, "c"))))
        assertNull(newestCoverOf(emptyList()))
    }

    @Test
    fun `of several that came together it is the first one on the page`() {
        val together = listOf(album(3, "beta", 5, "b"), album(2, "Alpha", 5, "a2"), album(1, "alpha", 5, "a1"))
        assertEquals("a1", newestCoverOf(together))
        assertEquals("a1", newestCoverOf(together.reversed()))
    }

    @Test
    fun `the circle of pages starts far from its ends, at the right tab`() {
        for (count in 1..6) for (tab in 0 until count) {
            val page = firstCirclePage(count, tab)
            assertEquals(tab, page.mod(count))
            assertTrue(page in 1_000_000..Int.MAX_VALUE - 1_000_000)
        }
        assertEquals(0, firstCirclePage(0, 3))
    }

    @Test
    fun `a tab is reached the short way round`() {
        val here = firstCirclePage(5, 0)
        assertEquals(here + 1, nearestCirclePage(here, 1, 5))
        assertEquals(here - 1, nearestCirclePage(here, 4, 5))
        assertEquals(here, nearestCirclePage(here, 0, 5))
        assertEquals(here + 2, nearestCirclePage(here + 4, 2, 5))
    }

    @Test
    fun `only what the listener asked for has a mark`() {
        assertEquals(SongMark.DOWNLOADED, SongMark.of(SpotifyMatchState.MATCHED, SongCacheState.DOWNLOADED))
        assertEquals(SongMark.DOWNLOADING, SongMark.of(null, SongCacheState.DOWNLOADING))
        assertEquals(SongMark.FAILED, SongMark.of(null, SongCacheState.FAILED))
        assertNull(SongMark.of(SpotifyMatchState.PENDING, SongCacheState.CACHED))
        assertNull(SongMark.of(null, null))
        // Nothing to play wins over everything about downloads.
        assertEquals(SongMark.NOWHERE, SongMark.of(SpotifyMatchState.UNMATCHED, SongCacheState.DOWNLOADED))
    }
}
