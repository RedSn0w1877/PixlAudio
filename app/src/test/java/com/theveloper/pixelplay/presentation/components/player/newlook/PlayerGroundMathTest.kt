package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.presentation.components.player.PlayerFullBleed
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Change
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Cover
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.CoverTrack
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.coverScheme
import com.theveloper.pixelplay.ui.theme.generateColorSchemeFromSeed
import com.theveloper.pixelplay.ui.theme.generateMonochromeColorSchemeFromSeed
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlayerGroundMathTest {

    // ---- Contrast

    /** A player in dp: how high it is and where the title and the artist line begin. */
    private class Place(val name: String, val width: Float, val height: Float, val title: Float, val artist: Float)

    private val places = listOf(
        Place("approved picture, one line", 390f, 844f, 474f, 530f),
        Place("approved picture, two lines", 390f, 844f, 426f, 530f),
        Place("two smallest lines", 390f, 844f, 470f, 530f),
        Place("one smallest line", 390f, 844f, 496f, 530f),
        Place("tall phone, two lines", 411f, 914f, 472f, 576f),
        Place("small phone, one line", 360f, 640f, 246f, 302f),
        Place("small phone, two lines", 360f, 640f, 198f, 302f),
        Place("smallest phone, large text", 320f, 568f, 60f, 200f),
        Place("tablet, two lines", 800f, 1280f, 838f, 942f),
        Place("unfolded, two lines", 673f, 841f, 399f, 503f),
    )

    /** How high the cover is there: the approved 390 x 470 on tall phones, else a square; or a 3:4 video. */
    private fun coverHeights(place: Place) = listOf(
        place.width / PlayerFullBleed.stillAspect(place.width.toInt(), place.height.toInt()),
        place.width * 4f / 3f,
    )

    private val covers = listOf(
        "white" to Color.White,
        "black" to Color.Black,
        "red" to Color(0xFFFF0000),
        "green" to Color(0xFF00FF00),
        "blue" to Color(0xFF0000FF),
        "yellow" to Color(0xFFFFFF00),
        "cyan" to Color(0xFF00FFFF),
        "magenta" to Color(0xFFFF00FF),
        "mid grey" to Color(0xFF808080),
    )

    private class Ink(val name: String, val dark: Boolean, val ground: Color, val title: Color, val artist: Color)

    /** Every ground a cover can get, at its lightest and darkest, and the plain surface of high contrast. */
    private val inks: List<Ink> = buildList {
        val mains = (0 until 360 step 15).map { CoverColorMath.MainColor(Math.toRadians(it.toDouble()), 0.12) } +
            CoverColorMath.MainColor(0.0, 0.0)
        for (dark in listOf(true, false)) for (main in mains) {
            val roles = CoverColorMath.roles(main, dark)
            val range = if (dark) CoverColorMath.DARK_GROUND else CoverColorMath.LIGHT_GROUND
            for (spot in 0 until 360 step 30) for (lightness in listOf(range.start, range.endInclusive)) {
                val chroma = if (main.chroma == 0.0) 0.0 else if (dark) 0.11 else 0.098
                val ground = CoverColorMath.color(lightness, chroma, Math.toRadians(spot.toDouble()))
                add(Ink("hue ${main.hue} on $spot at $lightness", dark, Color(ground), Color(roles.text), Color(roles.quietText)))
            }
        }
        fun plain(name: String, pair: ColorSchemePair) {
            for (dark in listOf(true, false)) (if (dark) pair.dark else pair.light).let {
                add(Ink("$name, plain", dark, it.surface, PlayerInk.title(it), PlayerInk.quiet(it)))
            }
        }
        for (style in AlbumArtPaletteStyle.entries) for (hue in 0 until 360 step 30) {
            plain("$style $hue", generateColorSchemeFromSeed(Color.hsv(hue.toFloat(), 0.9f, 0.8f), style))
        }
        plain("monochrome", generateMonochromeColorSchemeFromSeed(Color.Gray))
    }

    private fun contrast(a: Color, b: Color): Double {
        val x = a.luminance().toDouble()
        val y = b.luminance().toDouble()
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /** Blended as the screen does it, in sRGB values, and rounded to 8 bits. */
    private fun over(cover: Color, ground: Color, coverShare: Float): Color {
        fun mix(from: Float, to: Float) = Math.round((from + (to - from) * (1f - coverShare)) * 255f) / 255f
        return Color(mix(cover.red, ground.red), mix(cover.green, ground.green), mix(cover.blue, ground.blue))
    }

    @Test
    fun `title and artist keep 4,5 to 1 on white, black and very colourful covers`() {
        val failures = mutableListOf<String>()
        for (dark in listOf(true, false)) for (place in places) for (coverHeight in coverHeights(place)) {
            val melt = PlayerGroundMath.melt(coverHeight, place.title, place.artist, 1f, dark)
            val atTitle = melt.cover(place.title)
            val atArtist = melt.cover(place.artist)
            for (ink in inks) if (ink.dark == dark) for ((coverName, cover) in covers) {
                val title = contrast(ink.title, over(cover, ink.ground, atTitle))
                val artist = contrast(ink.artist, over(cover, ink.ground, atArtist))
                val where = "${place.name}, $coverName, ${ink.name}, dark=$dark"
                if (title < 4.5) failures += "title $title $where"
                if (artist < 4.5) failures += "artist $artist $where"
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} too weak, first: ${failures.take(12)}")
    }

    @Test
    fun `there is only less of the cover downwards, so what holds at the top of a line holds below it`() {
        for (dark in listOf(true, false)) for (place in places) for (coverHeight in coverHeights(place)) {
            val melt = PlayerGroundMath.melt(coverHeight, place.title, place.artist, 1f, dark)
            assertTrue(melt.start < melt.end, "$melt")
            assertTrue(melt.end <= coverHeight, "never below the cover: $melt")
            var before = 1f
            for (y in 0..place.height.toInt()) melt.cover(y.toFloat()).let {
                assertTrue(it <= before, "${place.name} at $y")
                before = it
            }
            assertEquals(0f, before)
        }
    }

    // ---- The approved picture

    @Test
    fun `the melt of the approved picture`() {
        for (dark in listOf(true, false)) {
            // BUILD-MOTION.md, 2: the stops of the drawing, in % of the cover's height.
            val melt = PlayerGroundMath.melt(470f, 474f, 530f, 1f, dark)
            assertEquals(0f, melt.lift)
            val drawn = listOf(58 to 1f, 64 to 0.965f, 70 to 0.87f, 76 to 0.71f, 82 to 0.5f, 88 to 0.28f, 93 to 0.11f, 97 to 0.03f, 100 to 0f)
            for ((percent, share) in drawn) assertEquals(share, melt.cover(percent / 100f * 470f), 1e-3f, "$percent %")
            // What a gradient is made of is the same curve.
            assertEquals(drawn.size, melt.stops)
            for (i in 0 until melt.stops) assertEquals(melt.cover(melt.stopAt(i)), melt.shareAt(i), 1e-3f)
            // Two lines stand on so little of it by now that nothing has to move.
            assertEquals(melt, PlayerGroundMath.melt(470f, 426f, 530f, 1f, dark))
        }
    }

    @Test
    fun `it begins and ends softly, without a line across the page`() {
        val melt = PlayerGroundMath.melt(1000f, 0f, 0f, 1f, dark = true)
        fun slope(from: Int, to: Int) = (melt.cover(from.toFloat()) - melt.cover(to.toFloat())) / (to - from)
        val steepest = (580 until 1000 step 10).maxOf { slope(it, it + 10) }
        assertTrue(slope(580, 600) < steepest / 4f, "begins with ${slope(580, 600)} of $steepest")
        assertTrue(slope(980, 1000) < steepest / 3f, "ends with ${slope(980, 1000)} of $steepest")
        // And no kink in between: from one stop to the next the slope changes by less than half of the steepest.
        for (i in 1 until melt.stops - 1) {
            val before = slope(melt.stopAt(i - 1).toInt(), melt.stopAt(i).toInt())
            val after = slope(melt.stopAt(i).toInt(), melt.stopAt(i + 1).toInt())
            assertTrue(kotlin.math.abs(after - before) < steepest / 2f, "at ${melt.stopAt(i)}: $before, $after")
        }
    }

    @Test
    fun `an unknown artist line stands below one full-size title line`() {
        for (dark in listOf(true, false)) assertEquals(
            PlayerGroundMath.melt(360f, 246f, 302f, 1f, dark),
            PlayerGroundMath.melt(360f, 246f, 0f, 1f, dark),
        )
    }

    @Test
    fun `an unknown title moves nothing`() {
        assertEquals(470f, PlayerGroundMath.melt(470f, 0f, 0f, 3f, dark = true).end)
    }

    // ---- The status bar

    @Test
    fun `the white clock keeps 4,5 to 1 on every cover, and dark covers keep the approved scrim`() {
        assertEquals(PlayerGroundMath.STATUS_SCRIM_ALPHA, PlayerGroundMath.statusScrimAlpha(0f))
        assertEquals(PlayerGroundMath.STATUS_SCRIM_ALPHA, PlayerGroundMath.statusScrimAlpha(0.7f))
        for (i in 0..100) {
            val grey = i / 100f
            val top = PlayerGroundMath.statusScrimAlpha(grey)
            assertTrue(top in 0.4f..0.65f, "$grey needs $top")
            val part = PlayerGroundMath.CLOCK_BOTTOM_DP / PlayerGroundMath.STATUS_SCRIM_DP
            val left = grey * (1f - top * PlayerGroundMath.statusScrimAt(part))
            val seen = contrast(Color.White, Color(left, left, left))
            assertTrue(seen >= 4.45, "white on $grey: $seen")
        }
    }

    @Test
    fun `white words on a cover keep 4,5 to 1, and on most covers need no shade`() {
        for (i in 0..100) for (top in listOf(0f, 0.5f, i / 100f, 1f)) {
            val grey = i / 100f
            fun shade(down: Float) = PlayerGroundMath.wordsShade(down, grey, top, bottom = 92f)
            assertTrue(shade(92f) in 0f..0.54f, "$grey: ${shade(92f)}")
            if (grey < 0.46f) assertEquals(0f, shade(92f), "$grey")
            assertEquals(0f, shade(92f + PlayerGroundMath.SHADE_UNDER_DP), "$grey")
            for (down in listOf(64f, 78f, 92f)) {
                val scrim = PlayerGroundMath.statusScrimAlpha(top) * PlayerGroundMath.statusScrimAt(down / PlayerGroundMath.STATUS_SCRIM_DP)
                val left = grey * (1f - scrim) * (1f - shade(down))
                val seen = contrast(Color.White, Color(left, left, left))
                assertTrue(seen >= 4.45, "white at $down on $grey: $seen")
            }
        }
    }

    @Test
    fun `scrim and shade are one even shade, and a strong one goes all the way across`() {
        // On a white cover: from where the scrim gets too weak down to the end of the words nothing changes.
        fun left(down: Float) = (1f - PlayerGroundMath.statusScrimAlpha(1f) * PlayerGroundMath.statusScrimAt(down / PlayerGroundMath.STATUS_SCRIM_DP)) * (1f - PlayerGroundMath.wordsShade(down, 1f, 1f, 92f))
        for (down in 40..92) assertEquals(left(92f), left(down.toFloat()), 0.001f)
        for (down in 0..200) assertTrue(left(down + 1f) >= left(down.toFloat()) - 0.001f, "darker again at $down")
        assertEquals(0f, PlayerGroundMath.shadeBeside(0.28f))
        assertEquals(1f, PlayerGroundMath.shadeBeside(PlayerGroundMath.wordsShade(92f, 1f, 1f, 92f)))
    }

    /** The placeholder of a song without a cover is nearly white in light, and the clock stays white. */
    @Test
    fun `the white clock keeps 4,5 to 1 without a cover, in every accent`() {
        val part = PlayerGroundMath.CLOCK_BOTTOM_DP / PlayerGroundMath.STATUS_SCRIM_DP
        for (hue in 0 until 360 step 15) for (style in AlbumArtPaletteStyle.entries) {
            val pair = generateColorSchemeFromSeed(Color.hsv(hue.toFloat(), 0.8f, 0.8f), style)
            for (scheme in listOf(pair.light, pair.dark)) {
                val placeholder = scheme.surfaceContainerHigh
                val scrim = PlayerGroundMath.statusScrimAlpha(placeholder.grey()) * PlayerGroundMath.statusScrimAt(part)
                val seen = contrast(Color.White, over(Color.Black, placeholder, scrim))
                assertTrue(seen >= 4.4, "$hue $style: $seen on $placeholder")
            }
        }
    }

    // ---- The player on its side

    @Test
    fun `a background gets as much surface as the text needs, and no more`() {
        // Dark theme: nothing for what is dark already, most for white.
        val text = 0.82f
        assertEquals(0f, PlayerGroundMath.calmingShare(floatArrayOf(0.1f, 0.3f), 0.2f, text))
        val some = PlayerGroundMath.calmingShare(floatArrayOf(0.5f), 0.2f, text)
        val most = PlayerGroundMath.calmingShare(floatArrayOf(0.5f, 1f), 0.2f, text)
        assertTrue(some > 0f && most > some && most < 1f, "$some $most")
        val left = 1f + (0.2f - 1f) * most
        val seen = contrast(Color(text, text, text), Color(left, left, left))
        assertTrue(seen in 4.5..4.8, "$seen")
    }

    @Test
    fun `the text beside the cover stays readable on every background style, and the style stays visible`() {
        val palettes = (0 until 360 step 30).map { hue ->
            CoverColorMath.palette(IntArray(96 * 96) { Color.hsv(hue.toFloat(), 0.9f, 0.8f).toArgb() }, 96)
        } + CoverColorMath.palette(IntArray(96 * 96) { -1 }, 96)
        val base = generateColorSchemeFromSeed(Color.Blue)
        for (dark in listOf(true, false)) for (palette in palettes) {
            val look = GroundLook(colorful = true, darkTheme = dark, surface = { Color.Unspecified })
            val scheme = coverScheme(if (dark) base.dark else base.light, palette, AlbumArtPaletteStyle.TONAL_SPOT, dark)
            fun share(style: PlayerAmbientStyle) = sideCalmingShare(style, look, scheme, palette.darkest, palette.brightest)
            assertEquals(0f, share(PlayerAmbientStyle.OFF))
            assertEquals(0f, share(PlayerAmbientStyle.FLOWING_GRADIENT))
            assertTrue(share(PlayerAmbientStyle.LOW_POLY_MESH) <= 0.5f, "mesh ${share(PlayerAmbientStyle.LOW_POLY_MESH)}")
            assertTrue(share(PlayerAmbientStyle.AUDIO_WAVEFORM) <= 0.35f, "waveform ${share(PlayerAmbientStyle.AUDIO_WAVEFORM)}")
            // In light a dark cover may hide completely beside the text: the ground shows its colours there.
            assertTrue(share(PlayerAmbientStyle.BLENDED_COVER) <= if (dark) 0.9f else 1f, "cover ${share(PlayerAmbientStyle.BLENDED_COVER)}")
        }
    }

    // ---- The song change of the cover

    @Test
    fun `half way both covers are blurred most, at their places they are sharp and still`() {
        assertEquals(1f, PlayerGroundMath.coverBlur(0.5f), 1e-6f)
        for (away in listOf(-1f, 0f, 1f)) assertEquals(0f, PlayerGroundMath.coverBlur(away), 1e-6f)
        assertEquals(1f, PlayerGroundMath.coverScale(0f))
        assertEquals(1.09f, PlayerGroundMath.coverScale(-1f), 1e-6f)
        assertEquals(0f, PlayerGroundMath.coverTravel(0f), 0f)
        // Next: the old one leaves to the left, the new one comes from the right.
        assertEquals(-1f, PlayerGroundMath.coverTravel(1f))
        assertEquals(1f, PlayerGroundMath.coverTravel(-1f))
    }

    @Test
    fun `one of the two covers is always solid`() {
        for (i in 0..100) {
            val position = i / 100f
            assertEquals(1f, max(PlayerGroundMath.coverAlpha(position), PlayerGroundMath.coverAlpha(position - 1f)))
        }
    }

    private fun cover(id: String) = Cover(id, "art://$id", id)

    private fun CoverTrack.run(seconds: Float) = repeat((seconds * 60f).toInt()) { advance(1f / 60f) }

    @Test
    fun `next - the old cover lies under the new one and is dropped at the end`() {
        val track = CoverTrack(cover("a"))
        assertFalse(track.advance(1f / 60f))
        track.show(cover("b"), 1, Change.ROLL)
        assertEquals("b", track.current.cover.songId)
        assertEquals(listOf("a"), track.passing.map { it.cover.songId })
        assertTrue(track.current.step > track.passing.single().step)
        // The very first frame still shows the old one alone.
        assertEquals(0f, PlayerGroundMath.coverAlpha(track.position - track.current.step))
        assertTrue(track.advance(1f / 60f))
        track.run(1.2f)
        assertTrue(track.passing.isEmpty())
        assertEquals(track.current.step.toFloat(), track.position)
        assertFalse(track.advance(1f / 60f))
    }

    @Test
    fun `previous moves the other way`() {
        val track = CoverTrack(cover("b"))
        track.show(cover("a"), -1, Change.ROLL)
        assertTrue(track.current.step < track.passing.single().step)
        track.run(0.1f)
        assertTrue(track.position < 0f)
    }

    @Test
    fun `quick taps add up and never go back`() {
        val track = CoverTrack(cover("a"))
        var last = 0f
        for (id in listOf("b", "c", "d")) {
            track.show(cover(id), 1, Change.ROLL)
            repeat(6) {
                track.advance(1f / 60f)
                assertTrue(track.position >= last)
                last = track.position
            }
        }
        assertEquals(3, track.current.step)
        track.run(1.5f)
        assertEquals(3f, track.position)
    }

    @Test
    fun `hammering next keeps few covers and never leaves the ground bare`() {
        val track = CoverTrack(cover("0"))
        for (i in 1..30) {
            track.show(cover("$i"), 1, Change.ROLL)
            track.advance(1f / 60f)
            assertTrue(track.passing.size <= 3, "${track.passing}")
            assertVisibleIsCovered(track)
        }
        while (track.advance(1f / 60f)) assertVisibleIsCovered(track)
        assertEquals("30", track.current.cover.songId)
    }

    @Test
    fun `turning round in the middle comes back without a jump`() {
        val track = CoverTrack(cover("a"))
        track.show(cover("b"), 1, Change.ROLL)
        track.run(0.15f)
        val before = track.position
        track.show(cover("a"), -1, Change.ROLL)
        assertEquals(before, track.position)
        assertEquals(listOf("b"), track.passing.map { it.cover.songId })
        while (track.advance(1f / 60f)) assertVisibleIsCovered(track)
        assertEquals("a", track.current.cover.songId)
        assertEquals(track.current.step.toFloat(), track.position)
    }

    private fun assertVisibleIsCovered(track: CoverTrack) {
        val solid = (track.passing + track.current).any { PlayerGroundMath.coverAlpha(track.position - it.step) == 1f }
        assertTrue(solid, "position ${track.position}, current ${track.current}, passing ${track.passing}")
    }

    @Test
    fun `closed - the cover is swapped at once, also in the middle of a change`() {
        val track = CoverTrack(cover("a"))
        track.show(cover("b"), 1, Change.ROLL)
        track.run(0.1f)
        track.show(cover("c"), 1, Change.CUT)
        assertTrue(track.passing.isEmpty())
        assertEquals("c", track.current.cover.songId)
        assertEquals(track.current.step.toFloat(), track.position)
        assertFalse(track.advance(1f / 60f))
    }

    @Test
    fun `remove animations - a plain fade of 200 ms, always the new one on top`() {
        val track = CoverTrack(cover("b"))
        track.show(cover("a"), -1, Change.FADE)
        assertTrue(track.plain)
        assertTrue(track.current.step > track.passing.single().step)
        repeat(9) { assertTrue(track.advance(0.02f)) }
        assertFalse(track.advance(0.021f))
        assertFalse(track.plain)
        assertTrue(track.passing.isEmpty())
    }

    @Test
    fun `remove animations - a second tap during the fade goes on from what is on screen`() {
        val track = CoverTrack(cover("a"))
        track.show(cover("b"), 1, Change.FADE)
        repeat(5) { track.advance(0.02f) }
        val half = track.position
        assertEquals(0.5f, half, 1e-4f)
        track.show(cover("c"), 1, Change.FADE)
        assertEquals(half, track.position)
        assertEquals(listOf("a", "b"), track.passing.map { it.cover.songId })
        repeat(9) {
            assertTrue(track.advance(0.02f))
            assertVisibleIsCovered(track)
        }
        assertFalse(track.advance(0.021f))
        assertEquals("c", track.current.cover.songId)
    }

    @Test
    fun `a better picture of the same song is no change of song`() {
        val track = CoverTrack(Cover("a", null, "a"))
        val run = track.run
        track.show(cover("a"), 1, Change.ROLL)
        assertEquals("art://a", track.current.cover.uri)
        assertEquals(run, track.run)
        assertTrue(track.passing.isEmpty())
    }

    @Test
    fun `a moving cover stays with the song that leaves until the new one stands still`() {
        val track = CoverTrack(cover("a"))
        assertEquals("a", track.videoStop.cover.songId)
        track.show(cover("b"), 1, Change.ROLL, videoShows = true)
        assertEquals("a", track.videoStop.cover.songId)
        track.run(0.2f)
        // A second tap while it is still on the way out.
        track.show(cover("c"), 1, Change.ROLL, videoShows = true)
        assertTrue(track.videoStop.cover.songId == "a" || track.videoStop == track.current)
        track.run(1.5f)
        assertEquals("c", track.videoStop.cover.songId)
    }

    @Test
    fun `a skip that fails brings the moving cover back where it was`() {
        val track = CoverTrack(cover("a"))
        track.show(cover("b"), 1, Change.ROLL, videoShows = true)
        track.run(0.3f)
        track.show(cover("a"), -1, Change.ROLL, videoShows = true)
        assertEquals(track.current, track.videoStop)
        assertEquals("a", track.current.cover.songId)
    }

    @Test
    fun `without a moving cover on screen the next one can load at once`() {
        val track = CoverTrack(cover("a"))
        track.show(cover("b"), 1, Change.ROLL)
        assertEquals("b", track.videoStop.cover.songId)
        track.show(cover("c"), 1, Change.CUT, videoShows = true)
        assertEquals("c", track.videoStop.cover.songId)
    }

    @Test
    fun `the melt of a cover that leaves stays where its text stood`() {
        val track = CoverTrack(cover("a"))
        val text = PlayerGroundMath.TextPlace(title = 426, artist = 530)
        track.show(cover("b"), 1, Change.ROLL, text)
        assertEquals(text, track.passing.single().text)
        assertEquals(null, track.current.text)
    }

    @Test
    fun `the spring follows the exact curve at any frame rate`() {
        val speed = sqrt(120f)
        for (fps in listOf(30f, 60f, 120f)) {
            val spring = PlayerGroundMath.Spring(stiffness = 120f, damping = 1f)
            repeat((fps * 0.2f).toInt()) { spring.advance(1f, 1f / fps) }
            val exact = 1f - exp(-speed * 0.2f) * (1f + speed * 0.2f)
            assertTrue(abs(spring.value - exact) < 0.01f, "$fps fps: ${spring.value} instead of $exact")
        }
    }
}
