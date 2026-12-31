package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Change
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.Cover
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath.CoverTrack
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.ui.theme.generateAccentColorSchemePair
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

    /** The app greys the whole scheme of a grey cover by HSL lightness. By hand: android.graphics is a stub here. */
    private fun grey(color: Color): Color {
        val light = (maxOf(color.red, color.green, color.blue) + minOf(color.red, color.green, color.blue)) / 2f
        return Color(light, light, light)
    }

    private class Scheme(val name: String, val dark: Boolean, val surface: Color, val title: Color, val artist: Color) {
        constructor(name: String, dark: Boolean, scheme: ColorScheme) :
            this(name, dark, scheme.surface, PlayerInk.title(scheme), PlayerInk.quiet(scheme))
    }

    /** Every kind of scheme a cover can get: all styles, colours all around the circle, greys. */
    private val schemes: List<Scheme> = buildList {
        fun addPair(name: String, pair: ColorSchemePair) {
            for (dark in listOf(true, false)) add(Scheme(name, dark, if (dark) pair.dark else pair.light))
        }
        for (style in AlbumArtPaletteStyle.entries) for (hue in 0 until 360 step 15) for (strong in listOf(true, false)) {
            val seed = if (strong) Color.hsv(hue.toFloat(), 0.9f, 0.8f) else Color.hsv(hue.toFloat(), 0.45f, 0.5f)
            addPair("$style $hue $strong", generateColorSchemeFromSeed(seed, style))
        }
        addAll(map { Scheme("${it.name} greyed", it.dark, grey(it.surface), grey(it.title), grey(it.artist)) })
        addPair("monochrome", generateMonochromeColorSchemeFromSeed(Color.Gray))
        addPair("accent", generateAccentColorSchemePair(0xFF7E78C8.toInt()))
    }

    private fun contrast(a: Color, b: Color): Double {
        val x = a.luminance().toDouble()
        val y = b.luminance().toDouble()
        return (max(x, y) + 0.05) / (min(x, y) + 0.05)
    }

    /** What the screen shows: the gradient as it is drawn, straight lines between its stops. */
    private fun drawnShare(stops: List<Pair<Float, Float>>, at: Float): Float {
        val next = stops.indexOfFirst { it.first >= at }.coerceAtLeast(1)
        val (x0, a0) = stops[next - 1]
        val (x1, a1) = stops[next]
        return a0 + (a1 - a0) * ((at - x0) / (x1 - x0)).coerceIn(0f, 1f)
    }

    /** Blended as the screen does it, in sRGB values, and rounded to 8 bits. */
    private fun over(cover: Color, surface: Color, share: Float): Color {
        fun mix(from: Float, to: Float) = Math.round((from + (to - from) * share) * 255f) / 255f
        return Color(mix(cover.red, surface.red), mix(cover.green, surface.green), mix(cover.blue, surface.blue))
    }

    @Test
    fun `title and artist keep 4,5 to 1 on white, black and very colourful covers in every scheme`() {
        val failures = mutableListOf<String>()
        for (dark in listOf(true, false)) for (place in places) for (density in listOf(1f, 3f)) {
            val height = place.height * density
            val stops = PlayerGroundMath.groundStops(
                place.width * density, height, place.title * density, place.artist * density, density, dark,
            )
            val atTitle = drawnShare(stops, place.title * density / height)
            val atArtist = drawnShare(stops, place.artist * density / height)
            for (scheme in schemes) if (scheme.dark == dark) for ((coverName, cover) in covers) {
                val title = contrast(scheme.title, over(cover, scheme.surface, atTitle))
                val artist = contrast(scheme.artist, over(cover, scheme.surface, atArtist))
                val where = "${place.name}, $coverName, ${scheme.name}, dark=$dark"
                if (title < 4.5) failures += "title $title $where"
                if (artist < 4.5) failures += "artist $artist $where"
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} too weak, first: ${failures.take(12)}")
    }

    @Test
    fun `the ground only gets denser downwards, so what holds at the top of a line holds below it`() {
        for (dark in listOf(true, false)) for (place in places) {
            val stops = PlayerGroundMath.groundStops(place.width, place.height, place.title, place.artist, 1f, dark)
            assertEquals(0f, stops.first().first)
            assertEquals(1f to 1f, stops.last())
            stops.zipWithNext().forEach { (a, b) ->
                assertTrue(b.first > a.first && b.second >= a.second, "${place.name} dark=$dark: $a -> $b")
            }
        }
    }

    // ---- The approved picture

    @Test
    fun `dark - the melt of the approved picture`() {
        assertEquals(0f, PlayerGroundMath.meltShare(0.38f), 1e-4f)
        assertEquals(0.72f, PlayerGroundMath.meltShare(0.58f), 1e-4f)
        assertEquals(0.94f, PlayerGroundMath.meltShare(0.80f), 1e-4f)
        assertEquals(1f, PlayerGroundMath.meltShare(1f), 1e-4f)
        // One title line: less than five dp away from it. Nothing covers the upper part of the cover.
        val lift = PlayerGroundMath.lift(390f, 844f, 474f, 0f, 1f, dark = true)
        assertTrue(lift * 844f < 5f, "moved by ${lift * 844f} dp")
        val stops = PlayerGroundMath.groundStops(390f, 844f, 474f, 0f, 1f, dark = true)
        assertEquals(0f, drawnShare(stops, 0.37f), 1e-4f)
    }

    @Test
    fun `light - no lift with one or two lines, and the blurred copy shows at 55 percent`() {
        assertEquals(0f, PlayerGroundMath.lift(390f, 844f, 474f, 0f, 1f, dark = false))
        assertEquals(0f, PlayerGroundMath.lift(390f, 844f, 426f, 0f, 1f, dark = false))
        assertEquals(0f, PlayerGroundMath.veilShare(0.7f))
        assertEquals(0.45f, PlayerGroundMath.veilShare(1.3f), 1e-6f)
        // Below the cover: 55 % of the copy times what the melt leaves.
        val at = 0.62f
        val stops = PlayerGroundMath.groundStops(390f, 844f, 474f, 0f, 1f, dark = false)
        assertEquals(0.55f * (1f - PlayerGroundMath.meltShare(at)), 1f - drawnShare(stops, at), 0.004f)
    }

    @Test
    fun `an unknown artist line stands below one full-size title line`() {
        for (dark in listOf(true, false)) assertEquals(
            PlayerGroundMath.lift(360f, 640f, 246f, 302f, 1f, dark),
            PlayerGroundMath.lift(360f, 640f, 246f, 0f, 1f, dark),
        )
    }

    @Test
    fun `an unknown title or size asks for nothing`() {
        assertEquals(0f, PlayerGroundMath.lift(390f, 844f, 0f, 0f, 3f, dark = true))
        assertEquals(0f, PlayerGroundMath.lift(0f, 0f, 474f, 0f, 3f, dark = true))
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
    fun `a better picture of the same song is no change of song`() {
        val track = CoverTrack(Cover("a", null, "a"))
        val run = track.run
        track.show(cover("a"), 1, Change.ROLL)
        assertEquals("art://a", track.current.cover.uri)
        assertEquals(run, track.run)
        assertTrue(track.passing.isEmpty())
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
