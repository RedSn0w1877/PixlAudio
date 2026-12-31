package com.theveloper.pixelplay.presentation.screens.songs

import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.cache.ListDownloader
import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.data.model.ArtistRef
import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The places over a list of songs, and what the pages work out about their songs. */
class SongsPartsTest {

    // ---- The head

    /** With the menu bar, the mini player and a system bar of 24. */
    private fun sizes(width: Float, height: Float, cutouts: Float = 0f, top: Float = if (width > height) 24f else 46f, bars: Float = 182f) =
        SongsHeadMath.sizes(HeadShape.of(width.dp, height.dp), width, height, width - 2 * SongsHeadMath.SIDE - cutouts, top, bars)

    /** Where the buttons begin and end, and where the first song begins. */
    private fun SongsHeadMath.Sizes.places(): Triple<Float, Float, Float> {
        val line = cover + SongsHeadMath.NAME_UNDER_COVER + SongsHeadMath.TO_LINE + SongsHeadMath.LINE
        val end = if (besides) line else line + toButtons + 64f
        return Triple(end - 64f, end, end + below + 2f)
    }

    @Test
    fun `the places of the approved picture`() {
        val sizes = sizes(390f, 844f)
        assertEquals(430f, sizes.cover)
        assertEquals(342f, sizes.name)
        assertEquals(342f, sizes.buttons)
        assertEquals(0f, sizes.pastBack)
        assertFalse(sizes.besides)
        assertEquals(Triple(494f, 558f, 578f), sizes.places())
        // Two lines, and more than that with large text.
        assertTrue(sizes.nameRoom > 3 * 96f)
    }

    /** Half a phone's screen, small phones, phones on their side: Play is there, and a song to see. */
    @Test
    fun `nothing important is behind the mini player`() {
        for ((width, height) in listOf(360f to 640f, 360f to 740f, 390f to 844f, 844f to 390f, 915f to 412f, 800f to 1280f, 1280f to 800f)) {
            val (from, to, song) = sizes(width, height, cutouts = if (width > height) 40f else 0f).places()
            val free = height - 182f
            assertTrue(from >= (if (width > height) 24f else 46f) + 56f, "$width x $height: the buttons begin at $from")
            assertTrue(to <= free, "$width x $height: the buttons end at $to of $free")
            // The words of a song stand in the middle of its 56.
            assertTrue(song + 38f <= free, "$width x $height: the first song begins at $song of $free")
        }
        val half = sizes(411f, 450f, top = 24f)
        assertTrue(half.places().second <= 450f - 182f, "${half.places()}")
        // The name stands under the buttons at the top.
        assertTrue(half.nameRoom in 48f..56f, "${half.nameRoom}")
    }

    @Test
    fun `on its side the buttons stand beside the name, and the name beside the arrow back`() {
        for ((width, height) in listOf(844f to 390f, 640f to 360f)) {
            val sizes = sizes(width, height, cutouts = 40f)
            assertTrue(sizes.besides)
            assertTrue(sizes.pastBack > 0f)
            assertTrue(sizes.cover < height * 0.55f)
            assertTrue(sizes.name >= 150f, "$width: ${sizes.name}")
            assertTrue(sizes.buttons >= 240f)
            assertTrue(sizes.pastBack + sizes.name + sizes.buttons < width - 48f - 40f)
            // Two lines of it, up to the clock.
            assertTrue(sizes.nameRoom >= 96f)
        }
    }

    @Test
    fun `a name is never pulled over a whole tablet`() {
        assertTrue(sizes(800f, 1280f).name <= 420f)
        assertTrue(sizes(1280f, 800f).name <= 420f)
    }

    @Test
    fun `a window that is not there yet has no sizes, but no wrong ones either`() {
        val sizes = SongsHeadMath.sizes(HeadShape.CLOSE, 0f, 0f, -48f, 46f, 182f)
        assertEquals(0f, sizes.cover)
        assertEquals(0f, sizes.name)
        assertEquals(0f, sizes.buttons)
    }

    /** The rule of the player: even a pure white or black cover leaves the name 4.5 to 1. */
    @Test
    fun `little enough of the cover is behind the name`() {
        for ((width, height) in listOf(390f to 844f, 412f to 915f, 360f to 640f, 320f to 568f, 844f to 390f, 800f to 1280f, 411f to 450f)) for (lines in 1..2) for (dark in listOf(true, false)) {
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
    fun `who else is on a song is named`() {
        fun named(artist: String, album: String = "SZA") = discsOf(listOf(song("a", artist = artist)), album).single().tracks.single().second.artist
        assertEquals(null, named("SZA"))
        assertEquals(null, named("sza"))
        assertEquals("Travis Scott", named("SZA, Travis Scott"))
        assertEquals("Travis Scott", named("Travis Scott, SZA"))
        assertEquals("Travis Scott", named("SZA feat. Travis Scott"))
        assertEquals("Ty Dolla ${'$'}ign, Travis Scott", named("Ty Dolla ${'$'}ign, SZA, Travis Scott"))
        assertEquals("Phoebe Bridgers", named("Phoebe Bridgers"))
        assertEquals(null, named(""))
    }

    @Test
    fun `whole names are compared`() {
        fun named(artist: String, album: String) = ArtistsBeside(album).of(song("a", artist = artist))
        assertEquals("Future Islands", named("Future Islands", "Future"))
        assertEquals("Future", named("Future, Future Islands", "Future Islands"))
        // One name, whatever is in it.
        assertEquals(null, named("Tyler, The Creator", "Tyler, The Creator"))
        assertEquals("Kali Uchis", named("Tyler, The Creator, Kali Uchis", "Tyler, The Creator"))
        assertEquals(null, named("AC/DC", "AC/DC"))
        // Two that made the album together.
        assertEquals(null, named("Future, Metro Boomin", "Future & Metro Boomin"))
        assertEquals("The Weeknd", named("Future, Metro Boomin, The Weeknd", "Future & Metro Boomin"))
        assertEquals(null, named("Future", "Future & Metro Boomin"))
        // An album that names nobody hides nobody.
        assertEquals("SZA, Travis Scott", named("SZA, Travis Scott", ""))
        assertEquals("SZA", named("SZA", "Various Artists"))
    }

    @Test
    fun `all artists of a song count, not only the first one`() {
        val both = song("a").copy(artists = listOf(ArtistRef(2, "Travis Scott"), ArtistRef(1, "SZA", isPrimary = true)))
        assertEquals("Travis Scott", ArtistsBeside("SZA").of(both))
        assertEquals("SZA", ArtistsBeside("Travis Scott").of(both))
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
