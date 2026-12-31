package com.theveloper.pixelplay.presentation.components.player.newlook

import com.theveloper.pixelplay.ui.theme.FlexAxis
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.ceil
import kotlin.math.floor

class WideTitleMathTest {

    /** Counts its calls and measures like the bundled font: bent between its three drawn widths, in whole pixels. */
    private class FakeFont(private val axisWorks: Boolean = true) : LineRuler {
        var calls = 0

        override fun width(text: String, sizeSp: Float, axis: Float, weight: Float): Float {
            calls++
            assertEquals("only whole axis units have a font", floor(axis), axis, 0f)
            assertEquals("only weights in steps of 5 have a font", 0f, weight % FlexAxis.WGHT_STEP, 0f)
            var em = 0f
            for (c in text) {
                em += when {
                    c == ' ' -> 0.25f
                    c in "iIl1.,'!" -> 0.29f
                    c in "mwMW" -> 0.86f
                    c.isUpperCase() || c.isDigit() -> 0.66f
                    c.code > 0x3000 -> 1f
                    else -> 0.55f
                }
            }
            val wide = when {
                !axisWorks -> 1f
                axis <= 100f -> 0.6f + 0.4f * (axis - 25f) / 75f
                else -> 1f + 0.45f * (axis - 100f) / 51f
            }
            val px = em * sizeSp * wide * (0.87f + 0.13f * weight / WideTitleMath.WEIGHT) * PX_PER_DP
            return ceil(px) / PX_PER_DP
        }
    }

    private fun drawnWidth(line: WideLine, font: LineRuler) =
        font.width(line.text, line.sizeSp, line.axis, line.weight) * line.stretch

    private fun assertFills(line: WideLine, font: LineRuler) {
        assertEquals("'${line.text}' fills the width", WIDTH, drawnWidth(line, font), 1f)
        assertFalse(line.overflows)
    }

    @Test
    fun shortMiddleAndLongNamesFillTheWidth() {
        for (title in listOf("Kill Bill", "MY EYES", "Runaway", "Borderline", "EARFQUAKE", "Not Like Us", "luther (with sza)")) {
            val font = FakeFont()
            val lines = WideTitleMath.fit(title, WIDTH, font)
            assertEquals(title, 1, lines.size)
            assertEquals("one height for all songs", WideTitleMath.SIZE_SP, lines[0].sizeSp, 0f)
            assertFills(lines[0], font)
        }
        val font = FakeFont()
        val lines = WideTitleMath.fit("Feels Like We Only Go Backwards", WIDTH, font)
        assertEquals(listOf("Feels Like We", "Only Go Backwards"), lines.map { it.text })
        for (line in lines) {
            assertEquals(WideTitleMath.SIZE_SP, line.sizeSp, 0f)
            assertFills(line, font)
        }
    }

    @Test
    fun theWidestCutThatFitsIsUsed() {
        val font = FakeFont()
        val line = WideTitleMath.fit("Borderline", WIDTH, font).single()
        assertTrue("between the ends of the axis: ${line.axis}", line.axis > FlexAxis.WDTH_MIN && line.axis < FlexAxis.WDTH_MAX)
        assertTrue(font.width(line.text, 48f, line.axis, line.weight) <= WIDTH)
        assertTrue(font.width(line.text, 48f, line.axis + 1f, line.weight) > WIDTH)
        assertEquals("only the last bit is scaled", 1f, line.stretch, 0.02f)
        assertEquals(WideTitleMath.WEIGHT, line.weight, 0f)
    }

    @Test
    fun aStretchedNameGetsLighter() {
        val short = WideTitleMath.fit("Kill Bill", WIDTH, FakeFont()).single()
        assertEquals(FlexAxis.WDTH_MAX, short.axis, 0f)
        assertTrue(short.stretch > 1.2f)
        assertEquals(WideTitleMath.weightFor(short.stretch), short.weight, FlexAxis.WGHT_STEP)

        assertEquals(830f, WideTitleMath.weightFor(1f), 0f)
        assertEquals(830f, WideTitleMath.weightFor(0.5f), 0f)
        assertEquals(660f, WideTitleMath.weightFor(1.587f), 0f)
    }

    /** "dial back the wideness just a tiny bit before I start laughing": 505. */
    @Test
    fun aVeryShortNameEndsBeforeTheEdge() {
        for (title in listOf("505", "Ivy", "DNA.", "Run", "X", "U", "I", "N95")) {
            val font = FakeFont()
            val line = WideTitleMath.fit(title, WIDTH, font).single()
            assertTrue(title, line.short)
            assertEquals(title, WideTitleMath.MAX_STRETCH, line.stretch, 0f)
            assertEquals("the same formula, with what it is really stretched by", WideTitleMath.weightFor(WideTitleMath.MAX_STRETCH), line.weight, 0f)
            assertEquals("the widest cut", FlexAxis.WDTH_MAX, line.axis, 0f)
            assertEquals("the same height", WideTitleMath.SIZE_SP, line.sizeSp, 0f)
            assertTrue("$title: ${drawnWidth(line, font)}", drawnWidth(line, font) < WIDTH)
        }
        assertEquals("never lighter than that", 655f, WideTitleMath.weightFor(9f), 0f)
    }

    @Test
    fun theLimitIsNoJump() {
        // Just wide enough and just not: the two look the same.
        val name = "Kill Bill"
        val fits = WideTitleMath.fit(name, WIDTH, FakeFont()).single()
        assertFalse(fits.short)
        var width = WIDTH
        var last = fits
        while (!last.short) {
            width += 1f
            val next = WideTitleMath.fit(name, width, FakeFont()).single()
            assertEquals("$width", drawnWidth(last, FakeFont()), drawnWidth(next, FakeFont()), 1.5f)
            assertEquals("$width", last.weight, next.weight, FlexAxis.WGHT_STEP)
            last = next
        }
        assertEquals(WideTitleMath.MAX_STRETCH, last.stretch, 0f)
    }

    @Test
    fun aTitleNeedsFewMeasurements() {
        // Every one of them may build a font.
        for (title in listOf("Kill Bill", "Borderline", "EARFQUAKE", "luther (with sza)")) {
            val font = FakeFont()
            WideTitleMath.fit(title, WIDTH, font)
            assertTrue("$title: ${font.calls}", font.calls <= 8)
        }
    }

    @Test
    fun splitsAtTheMostEvenWordGap() {
        assertEquals(listOf("Feels Like We", "Only Go Backwards"), WideTitleMath.split("Feels Like We Only Go Backwards"))
        assertEquals("on a tie the first gap", listOf("a", "b c"), WideTitleMath.split("a b c"))
        assertEquals(listOf("Somebody", "I"), WideTitleMath.split("Somebody I"))
        assertNull(WideTitleMath.split("Supercalifragilisticexpialidocious"))
        val japanese = WideTitleMath.split("夜に駆ける青い春の歌")!!
        assertEquals(5, japanese[0].length)
        assertEquals("夜に駆ける青い春の歌", japanese.joinToString(""))
    }

    @Test
    fun tooLongForTwoLinesGetsSmallerThenFades() {
        val font = FakeFont()
        val word = WideTitleMath.fit("Supercalifragilisticexpialidocious", WIDTH, font).single()
        assertTrue("${word.sizeSp}", word.sizeSp < WideTitleMath.SIZE_SP && word.sizeSp >= WideTitleMath.MIN_SIZE_SP)
        assertFills(word, font)

        val endless = WideTitleMath.fit("a".repeat(80), WIDTH, font).single()
        assertEquals(WideTitleMath.MIN_SIZE_SP, endless.sizeSp, 0f)
        assertEquals("never squeezed", 1f, endless.stretch, 0f)
        assertTrue(endless.overflows)

        val feat = WideTitleMath.fit("Somebody That I Used To Know (feat. Kimbra) [Remastered 2011 Version, Deluxe]", WIDTH, font)
        assertEquals("never more than two lines", 2, feat.size)
        for (line in feat) assertTrue(line.sizeSp >= WideTitleMath.MIN_SIZE_SP)
    }

    @Test
    fun aFontWithoutTheWidthAxisStillFills() {
        // Japanese comes from the system font, where every cut is equally wide.
        val font = FakeFont(axisWorks = false)
        assertFills(WideTitleMath.fit("夜に駆ける", WIDTH, font).single(), font)
        val lines = WideTitleMath.fit("夜に駆ける青い春の歌", WIDTH, font)
        assertEquals(2, lines.size)
        for (line in lines) assertFills(line, font)
    }

    @Test
    fun spacesAreTidiedAndNothingBreaksOnEmptyTitles() {
        assertEquals("Kill Bill", WideTitleMath.fit("  Kill \n\u00A0 Bill ", WIDTH, FakeFont()).single().text)
        assertEquals("", WideTitleMath.fit("   ", WIDTH, FakeFont()).single().text)
        assertEquals(1f, WideTitleMath.fit("Kill Bill", 0f, FakeFont()).single().stretch, 0f)
        assertEquals("a sign without width", 1f, WideTitleMath.fit("x", WIDTH) { _, _, _, _ -> 0f }.single().stretch, 0f)
    }

    private companion object {
        const val WIDTH = 342f
        const val PX_PER_DP = 3f
    }
}
