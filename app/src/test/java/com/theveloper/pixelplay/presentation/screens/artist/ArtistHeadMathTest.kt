package com.theveloper.pixelplay.presentation.screens.artist

import com.theveloper.pixelplay.data.artist.Ink
import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import com.theveloper.pixelplay.presentation.screens.artist.ArtistNameMath.Fill
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Where the upper part of an artist's page stands, and what the name wears so that it can be read on any photo. */
class ArtistHeadMathTest {
    private fun sizes(width: Float, height: Float, top: Float = 46f, bars: Float = 168f) =
        ArtistHeadMath.sizes(HeadShape.of(androidx.compose.ui.unit.Dp(width), androidx.compose.ui.unit.Dp(height)), width, height, width - 48f, top, bars)

    @Test
    fun `on the phone of the approved picture all stands where it was drawn`() {
        val sizes = sizes(390f, 844f)
        assertEquals(462f, sizes.photo, 0.5f)
        assertEquals(342f, sizes.name)
        // Play begins 34 below the photo.
        assertEquals(34f, ArtistHeadMath.LINE + sizes.toButtons)
        assertEquals(330f to 75f, ArtistHeadMath.lettering(1200, 273, 342f, 300f, 1f).let { it.first to (it.second + 0.5f).toInt().toFloat() })
        assertEquals(116f, ArtistHeadMath.lettering(600, 400, 342f, 300f, 1f).second)
    }

    @Test
    fun `no window pushes a name into the buttons at the top`() {
        for (width in listOf(320f, 360f, 390f, 411f, 600f, 844f, 1280f)) for (height in listOf(360f, 450f, 640f, 740f, 844f, 1280f)) {
            val sizes = sizes(width, height, top = 24f)
            val end = sizes.photo - ArtistHeadMath.NAME_ABOVE_END - sizes.nameRoom
            assertTrue(end >= 24f - 0.01f, "$width x $height: the name begins at $end")
            assertTrue(sizes.nameRoom >= ArtistHeadMath.NAME_SP, "$width x $height: ${sizes.nameRoom} for the name")
            assertTrue(sizes.name > 0f)
        }
    }

    // ---- What it wears

    private val white = Ink(0.97f, 0f, 0f)
    private val pink = Ink(0.58f, 0.23f, 0.01f)
    private val black = Ink(0.1f, 0f, 0f)
    private val night = CoverColorMath.NameGround(0.08f, 0.16f, 0f, -0.02f)
    private val skin = CoverColorMath.NameGround(0.55f, 0.76f, 0.05f, 0.06f)
    private val snow = CoverColorMath.NameGround(0.85f, 0.95f, 0f, 0f)
    private val orange = CoverColorMath.MainColor(60 * PI / 180, 0.1)

    private fun dress(ink: Ink?, behind: CoverColorMath.NameGround?, dark: Boolean) = ArtistNameMath.dress(ink, behind, orange, dark)

    @Test
    fun `as approved`() {
        // Pale lettering on a dark photo stays as it is in light mode, and the photo stays whole for it.
        assertEquals(ArtistNameMath.Dress(Fill.OWN, late = true, most = 1f), dress(white, night, dark = false))
        assertEquals(Fill.OWN, dress(white, night, dark = true).fill)
        // Pink keeps its colour in both.
        assertEquals(Fill.OWN to false, dress(pink, skin, dark = true).let { it.fill to it.late })
        assertEquals(Fill.OWN to false, dress(pink, skin, dark = false).let { it.fill to it.late })
        // Without lettering the name is white on a dark photo, else in the colour of the text.
        assertEquals(Fill.WHITE to true, dress(null, night, dark = false).let { it.fill to it.late })
        assertEquals(Fill.TEXT to false, dress(null, snow, dark = false).let { it.fill to it.late })
    }

    @Test
    fun `pale lettering on a bright photo turns dark in light mode, black turns pale in dark mode`() {
        assertEquals(Fill.TEXT, dress(white, snow, dark = false).fill)
        assertEquals(Fill.TEXT, dress(black, night, dark = true).fill)
        assertEquals(Fill.OWN, dress(black, snow, dark = false).fill)
    }

    @Test
    fun `whatever the lettering and the photo, the two are never close`() {
        for (dark in listOf(true, false)) for (l in 0..10) for (c in 0..2) for (h in 0 until 360 step 45) for (low in 0..9) for (span in 0..3) {
            val turn = h * PI / 180
            val ink = Ink(l / 10f, (c * 0.12 * cos(turn)).toFloat(), (c * 0.12 * sin(turn)).toFloat())
            val behind = CoverColorMath.NameGround(low / 10f, (low / 10f + span / 10f).coerceAtMost(1f), 0.03f, 0.03f)
            val dress = dress(ink, behind, dark)
            val worn = when (dress.fill) {
                Fill.OWN -> ink
                Fill.TEXT -> Ink(if (dark) 0.97f else 0.21f, 0f, 0f)
                Fill.WHITE -> Ink(1f, 0f, 0f)
            }
            if (dress.late) {
                // On the photo itself: dark enough for the three quarters that are darker.
                assertTrue(ArtistNameMath.distance(worn, Ink(behind.high, behind.a, behind.b)) > 0f && behind.high < 0.72f && worn.lightness > 0.66f)
                continue
            }
            // At the upper edge of the lettering, where most of the photo is left.
            val ground = Ink(if (dark) 0.335f else 0.845f, (0.08 * cos(PI / 3)).toFloat(), (0.08 * sin(PI / 3)).toFloat())
            for (photo in listOf(behind.low, behind.high)) {
                val mixed = Ink(ground.lightness + (photo - ground.lightness) * dress.most, ground.a + (behind.a - ground.a) * dress.most, ground.b + (behind.b - ground.b) * dress.most)
                assertTrue(ArtistNameMath.distance(worn, mixed) >= ArtistNameMath.APART - 0.001f, "$ink on $low+$span, dark $dark: $dress")
            }
        }
    }

    /** "New single · Nov 19" is small, and stands on the second fill with a little of the ground shining through. */
    @Test
    fun `the main colour can be read on the card of the newest release`() {
        for (dark in listOf(true, false)) for (hue in 0 until 360 step 10) for (chroma in listOf(0.0, 0.05, 0.1, 0.2)) {
            val roles = CoverColorMath.roles(CoverColorMath.MainColor(hue * PI / 180, chroma), dark)
            fun mixed(shift: Int, ground: Int) = ((roles.container shr shift and 0xFF) * 0.82 + (ground shr shift and 0xFF) * 0.18).toInt()
            for (light in if (dark) listOf(0.215, 0.335) else listOf(0.845, 0.925)) {
                val ground = CoverColorMath.color(light, 0.06, hue * PI / 180)
                val card = (0xFF shl 24) or (mixed(16, ground) shl 16) or (mixed(8, ground) shl 8) or mixed(0, ground)
                val contrast = CoverColorMath.contrast(roles.primaryText, card)
                assertTrue(contrast >= 4.5, "hue $hue, chroma $chroma, dark $dark: $contrast")
            }
        }
    }

    @Test
    fun `while nothing is known of the photo nothing is changed for it`() {
        assertFalse(dress(white, null, dark = false).late)
        assertEquals(1f, dress(white, null, dark = true).most)
    }
}
