package com.theveloper.pixelplay.presentation.lyrics.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.data.model.LyricsDoc
import com.theveloper.pixelplay.data.model.TimedLine
import com.theveloper.pixelplay.presentation.lyrics.EmphasisMath
import com.theveloper.pixelplay.presentation.lyrics.KaraokeAlignment
import com.theveloper.pixelplay.presentation.lyrics.KaraokeAlpha
import com.theveloper.pixelplay.presentation.lyrics.LightSpan
import com.theveloper.pixelplay.presentation.lyrics.LineLight
import com.theveloper.pixelplay.presentation.lyrics.LyricLineElement
import com.theveloper.pixelplay.presentation.lyrics.LyricRowMotion
import com.theveloper.pixelplay.presentation.lyrics.LyricsClock
import com.theveloper.pixelplay.presentation.lyrics.LyricsRenderStyle
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLine
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLyricsBuilder
import java.io.File
import kotlin.math.abs
import kotlin.math.roundToInt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Lines whose letters change shape with their neighbours are drawn as one text, clipped piece by piece. The soft edge
 * must stand where [LineLight] says all the same: here the picture of the real [LyricLineElement] is measured column by
 * column against [LineLight.brightness]. The pictures lie in `app/build/outputs/roborazzi/lyrics-light/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h1000dp-xhdpi")
class ShapedLineLightTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun arabic() = check("arabic", LyricsLightSongs.arabic(1_000), rtl = true)

    @Test
    fun hindi() = check("hindi", LyricsLightSongs.hindi(1_000), rtl = false)

    private fun check(name: String, timed: TimedLine, rtl: Boolean) {
        val line = PreparedLyricsBuilder.build(LyricsDoc(lines = listOf(timed)))!!.lines.single()
        assertTrue(LyricsRenderStyle.needsShapedPieces(line.text))
        var position = line.startMs
        val clock = LyricsClock(positionProvider = { position })
        val motion = LyricRowMotion().apply {
            hotState.value = true
            activenessState.floatValue = 1f
        }
        val pressed = mutableStateOf(false)
        lateinit var style: LyricsRenderStyle
        compose.setContent {
            val measurer = rememberTextMeasurer(cacheSize = 0)
            val density = LocalDensity.current
            style = style(measurer, density.density, with(density) { TEXT_SP.sp.toPx() })
            Box(Modifier.requiredSize(WIDTH_DP.dp, HEIGHT_DP.dp).background(Color.Black)) {
                Spacer(Modifier.fillMaxWidth().then(LyricLineElement(line, motion, clock, style, pressed, "", {})))
            }
        }
        val light = lightOf(line, style, rtl)

        var frame = 0L
        fun pictureAt(ms: Long): Picture {
            position = ms
            compose.runOnUiThread { clock.tick(frame++ * 1_000_000L) }
            compose.waitForIdle()
            return picture("$name-$ms")
        }
        // The same letters all dark and all lit: between the two every column shows its share of the light.
        val dark = pictureAt(line.startMs - LineLight.HEAD_START_MS - 50)
        val lit = pictureAt(line.endMs + 100)
        var onTheEdge = 0
        for (word in line.syllables!!) {
            val ms = (word.startMs + word.endMs) / 2
            val now = pictureAt(ms)
            light.update(ms + LineLight.HEAD_START_MS)
            for (x in dark.sum.indices step 4) {
                val ink = lit.sum[x] - dark.sum[x]
                // Where one letter runs into the next the two lie on top of each other, which is not twice the light.
                val joint = dark.brightest[x] > KaraokeAlpha.UNSUNG_ACTIVE + 0.01f
                if (ink < MIN_INK || joint) continue
                val expected = light.brightness(0, x + 0.5f)
                val drawn = (now.sum[x] - dark.sum[x]) / ink
                assertTrue("$name at $ms ms, column $x: $drawn instead of $expected", abs(drawn - expected) <= 0.04f)
                if (expected in 0.1f..0.9f) onTheEdge++
            }
        }
        assertTrue("only $onTheEdge columns on the soft edge", onTheEdge >= 12)
    }

    /** Brightness of every column: summed from top to bottom (a lifted word counts the same), and of its brightest pixel. */
    private class Picture(val sum: FloatArray, val brightest: FloatArray)

    private fun picture(name: String): Picture {
        val view = compose.activity.findViewById<View>(android.R.id.content)
        val width = (WIDTH_DP * compose.density.density).roundToInt()
        val height = (HEIGHT_DP * compose.density.density).roundToInt()
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        val file = File("build/outputs/roborazzi/lyrics-light/shaped-$name.png")
        file.parentFile!!.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        fun value(x: Int, y: Int) = (pixels[y * width + x] and 0xFF) / 255f
        return Picture(
            sum = FloatArray(width) { x -> (0 until height).sumOf { y -> value(x, y).toDouble() }.toFloat() },
            brightest = FloatArray(width) { x -> (0 until height).maxOf { y -> value(x, y) } },
        )
    }

    /** The light of [line] from its own text layout, not from the drawing code. */
    private fun lightOf(line: PreparedLine, style: LyricsRenderStyle, rtl: Boolean): LineLight {
        val width = (WIDTH_DP * style.density).roundToInt()
        val room = (width - style.startPadding(line, width) - style.endPadding(line, width)).roundToInt()
        val layout: TextLayoutResult = style.textMeasurer.measure(
            line.text, style.main.copy(textAlign = style.textAlign(line)), constraints = Constraints.fixedWidth(room),
        )
        assertEquals("one row", 1, layout.lineCount)
        assertEquals(rtl, layout.getBidiRunDirection(0) == ResolvedTextDirection.Rtl)
        val spans = line.syllables!!.map { s ->
            val boxes = (s.charStart until s.charEnd).map { layout.getBoundingBox(it) }
            val letters = LineLight.letterCount(line.text, s.charStart, s.charEnd)
            LightSpan(
                row = 0, startMs = s.startMs, endMs = s.endMs,
                left = style.startPadding(line, width) + boxes.minOf { it.left },
                right = style.startPadding(line, width) + boxes.maxOf { it.right },
                rtl = rtl, letters = letters, wordLetters = letters, endsWord = true,
            )
        }
        return LineLight.build(spans, EmphasisMath.fadeWidthPx(style.emPx * LyricsRenderStyle.LINE_HEIGHT_EM))
    }

    private fun style(measurer: TextMeasurer, density: Float, emPx: Float): LyricsRenderStyle {
        val text = TextStyle(color = Color.White, fontWeight = FontWeight.Bold, fontSize = TEXT_SP.sp)
        return LyricsRenderStyle(
            textMeasurer = measurer, main = text, background = text, translation = text, romanization = text,
            emPx = emPx, density = density, padVerticalPx = 12.5f * density,
            // The margin the edge used to be off by.
            padStartPx = 24f * density, padEndPx = 44f * density,
            extraGapPx = 0f, alignment = KaraokeAlignment.START, hasDuet = false, inactiveAlpha = 0.2f,
            highContrast = false, reducedMotion = false, showTranslation = false, showRomanization = false,
        )
    }

    private companion object {
        const val WIDTH_DP = 411
        const val HEIGHT_DP = 90
        const val TEXT_SP = 34f

        /** Columns with less ink than this (in full white pixels) say too little. */
        const val MIN_INK = 4f
    }
}
