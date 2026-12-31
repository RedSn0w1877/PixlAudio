package com.theveloper.pixelplay.presentation.screens.songs

import com.theveloper.pixelplay.data.cache.ListDownloader
import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The places over a list of songs, and what the pages work out about their songs. */
class SongsPartsTest {

    // ---- The head

    private fun sizes(width: Float, height: Float, cutouts: Float = 0f) = SongsHeadMath.sizes(width, height, width - 2 * SongsHeadMath.SIDE - cutouts)

    @Test
    fun `the places of the approved picture`() {
        assertEquals(SongsHeadMath.Sizes(cover = 430f, name = 342f, buttons = 342f, besides = false), sizes(390f, 844f))
    }

    @Test
    fun `on its side the buttons stand beside the name`() {
        val sizes = sizes(844f, 390f, cutouts = 40f)
        assertTrue(sizes.besides)
        assertTrue(sizes.cover < 390f * 0.55f)
        assertTrue(sizes.name + sizes.buttons < 844f - 48f - 40f)
    }

    @Test
    fun `a name is never pulled over a whole tablet`() {
        assertTrue(sizes(800f, 1280f).name <= 420f)
        assertTrue(sizes(1280f, 800f).name <= 420f)
    }

    @Test
    fun `a window that is not there yet has no sizes, but no wrong ones either`() {
        val sizes = sizes(0f, 0f)
        assertEquals(0f, sizes.cover)
        assertEquals(0f, sizes.name)
        assertEquals(0f, sizes.buttons)
    }

    /** The rule of the player: even a pure white or black cover leaves the name 4.5 to 1. */
    @Test
    fun `little enough of the cover is behind the name`() {
        for ((width, height) in listOf(390f to 844f, 412f to 915f, 360f to 640f, 320f to 568f, 844f to 390f, 800f to 1280f)) for (lines in 1..2) for (dark in listOf(true, false)) {
            val cover = sizes(width, height).cover
            val stands = cover + SongsHeadMath.NAME_UNDER_COVER
            val top = stands - 48f * lines
            val melt = PlayerGroundMath.melt(cover, top, stands + 8f, 1f, dark, SongsHeadMath.MELT)
            val most = if (dark) PlayerGroundMath.DARK_MOST else PlayerGroundMath.LIGHT_MOST
            assertTrue(melt.cover(top) <= most.title + 0.001f, "$width x $height, $lines lines, dark $dark: ${melt.cover(top)}")
            assertTrue(melt.cover(stands + 8f) <= most.artist + 0.001f)
        }
    }

    @Test
    fun `it is gone when the songs reach the clock`() {
        assertEquals(0f, SongsHeadMath.gone(0f, 430f))
        assertEquals(0f, SongsHeadMath.gone(200f, 430f))
        assertEquals(1f, SongsHeadMath.gone(380f, 430f))
        assertTrue(SongsHeadMath.gone(300f, 430f) in 0.2f..0.8f)
        assertEquals(1f, SongsHeadMath.gone(0f, 0f))
    }

    // ---- The songs of an album

    private fun song(id: String, track: Int = 0, disc: Int? = null, artist: String = "SZA") =
        queueSong(id, "Song $id", artist).copy(trackNumber = track, discNumber = disc, duration = 61_900L)

    private fun numbers(vararg tracks: Int) = discsOf(tracks.mapIndexed { i, track -> song("$i", track) }, "SZA").single().tracks.map { it.second.number }

    @Test
    fun `a song has its number on the record, if that is known`() {
        assertEquals(listOf(2, 5, 9), numbers(2, 5, 9))
        assertEquals(listOf(1, 2, 3), numbers(0, 0, 0))
        assertEquals(listOf(1, 2, 3), numbers(0, 5, 9))
        assertEquals(listOf(1, 2, 3), numbers(4, 4, 9))
    }

    @Test
    fun `every disc begins anew`() {
        val discs = discsOf(listOf(song("a", 0), song("b", 0, 1), song("c", 0, 2), song("d", 0, 2)), "SZA")
        assertEquals(listOf(1, 2), discs.map { it.number })
        assertEquals(listOf(listOf(1, 2), listOf(1, 2)), discs.map { disc -> disc.tracks.map { it.second.number } })
        assertEquals("1:01", discs[0].tracks[0].second.length)
    }

    @Test
    fun `an artist is only named when it is another one`() {
        fun named(artist: String) = discsOf(listOf(song("a", artist = artist)), "SZA").single().tracks.single().second.artist
        assertEquals(null, named("SZA"))
        assertEquals(null, named("SZA, Travis Scott"))
        assertEquals("Phoebe Bridgers", named("Phoebe Bridgers"))
        assertEquals(null, named(""))
    }

    // ---- Downloads

    @Test
    fun `how much of a list is on the phone`() {
        val done = SongCacheState.DOWNLOADED
        assertEquals(OfflineState.NOTHING, OfflineState.of(emptyList(), emptyMap()))
        assertEquals(OfflineState.NOT_YET, OfflineState.of(listOf("a", "b"), mapOf("a" to done)))
        assertEquals(OfflineState.NOT_YET, OfflineState.of(listOf("a", "b"), mapOf("a" to done, "b" to SongCacheState.CACHED)))
        assertEquals(OfflineState.NOT_YET, OfflineState.of(listOf("a", "b"), mapOf("a" to done, "b" to SongCacheState.FAILED)))
        assertEquals(OfflineState.ON_THE_WAY, OfflineState.of(listOf("a", "b"), mapOf("a" to done, "b" to SongCacheState.DOWNLOADING)))
        assertEquals(OfflineState.ALL, OfflineState.of(listOf("a", "b"), mapOf("a" to done, "b" to done)))
        assertEquals(listOf("b", "c"), ListDownloader.missing(listOf("a", "b", "c"), mapOf("a" to done, "b" to SongCacheState.CACHED)))
    }

    // ---- The order of a playlist

    @Test
    fun `the app is told an order once, when the finger lets go`() {
        val order = PlaylistOrder(listOf(song("a"), song("b"), song("c")))
        val told = mutableListOf<String>()
        order.onOrder = { songs -> told += songs.joinToString("") { it.id } }
        order.release()
        assertTrue(order.move("a", 1))
        assertTrue(order.move("a", 2))
        // What the app still knows from before must not undo what the finger has done.
        order.follow(listOf(song("a"), song("b"), song("c")))
        assertEquals("bca", order.songs.joinToString("") { it.id })
        assertEquals(emptyList<String>(), told)
        order.release()
        order.release()
        assertEquals(listOf("bca"), told)
        order.follow(listOf(song("c")))
        assertEquals("c", order.songs.joinToString("") { it.id })
    }

    @Test
    fun `there is nowhere to go beyond the ends`() {
        val order = PlaylistOrder(listOf(song("a"), song("b")))
        val told = mutableListOf<String>()
        order.onOrder = { songs -> told += songs.joinToString("") { it.id } }
        assertFalse(order.step("a", -1))
        assertFalse(order.step("b", 1))
        assertFalse(order.step("nobody", 1))
        assertEquals(emptyList<String>(), told)
        assertTrue(order.step("b", -1))
        assertEquals(listOf("ba"), told)
    }
}
