package com.theveloper.pixelplay.presentation.lyrics.render

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.model.Lyrics
import com.theveloper.pixelplay.data.model.SyncedLine
import com.theveloper.pixelplay.data.model.SyncedWord
import com.theveloper.pixelplay.presentation.lyrics.KaraokeLyricsView
import com.theveloper.pixelplay.presentation.lyrics.LongSource
import com.theveloper.pixelplay.presentation.lyrics.LyricsClock
import com.theveloper.pixelplay.presentation.lyrics.LyricsEngine
import com.theveloper.pixelplay.presentation.lyrics.model.PreparedLyricsBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * What one frame of singing costs: texts drawn, how many of them with the soft edge, how many with a glow.
 *
 * With one edge per syllable and a glow around every letter (until 2026-12-31) the first song took 13.0 texts,
 * 1.8 soft edges and 1.2 glows a frame, the second 17.2, 0.9 and 0.
 *
 * Memory is not checked here: what a frame allocates in this test is Compose's and Robolectric's, and depends on the
 * tests that ran before. That the light itself allocates nothing is checked in `LineLightTest`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w480dp-h1000dp-xhdpi")
class LyricsDrawCostTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private class CountingCanvas(bitmap: Bitmap) : Canvas(bitmap) {
        var texts = 0
        var edges = 0
        var glows = 0

        private fun count(paint: Paint) {
            texts++
            if (paint.shader != null) edges++
            if (paint.shadowLayerRadius > 0f) glows++
        }

        override fun drawText(text: String, x: Float, y: Float, paint: Paint) = count(paint)
        override fun drawText(text: String, start: Int, end: Int, x: Float, y: Float, paint: Paint) = count(paint)
        override fun drawText(text: CharSequence, start: Int, end: Int, x: Float, y: Float, paint: Paint) = count(paint)
        override fun drawText(text: CharArray, index: Int, count: Int, x: Float, y: Float, paint: Paint) = count(paint)
        override fun drawTextRun(
            text: CharArray, index: Int, count: Int, contextIndex: Int, contextCount: Int, x: Float, y: Float, isRtl: Boolean, paint: Paint,
        ) = count(paint)

        override fun drawTextRun(
            text: CharSequence, start: Int, end: Int, contextStart: Int, contextEnd: Int, x: Float, y: Float, isRtl: Boolean, paint: Paint,
        ) = count(paint)

        fun clear() {
            texts = 0
            edges = 0
            glows = 0
        }
    }

    @Test
    fun evenLight_andOneGlowForTheWholeHeldWord() {
        val cost = measure("flow", LyricsLightSongs.flow, 700, 4_900)
        assertTrue("$cost", cost.texts <= 13.6f && cost.edges <= 2f && cost.maxEdges <= 4)
        assertTrue("$cost", cost.glows <= 0.6f && cost.maxGlows == 1)
    }

    @Test
    fun thePump_drawsNoExtraText() {
        val cost = measure("pump", LyricsLightSongs.pump, 700, 5_300)
        assertTrue("$cost", cost.texts <= 17.3f && cost.edges <= 1.2f && cost.maxEdges <= 2)
        assertTrue("$cost", cost.glows <= 1.6f && cost.maxGlows <= 3)
    }

    @Test
    fun aSignInsideAHeldWord_isDrawnOnce() {
        // The hyphen belongs to no timed piece.
        val line = SyncedLine(
            time = 700, line = "so-long",
            words = listOf(SyncedWord(700, "so", startsNewWord = true, endTime = 1_200), SyncedWord(1_200, "long", startsNewWord = false, endTime = 2_400)),
            endTime = 2_400,
        )
        val cost = measure("sign", Lyrics(synced = listOf(line)), 700, 2_300)
        // Seven letters and the glow under each of the two syllables.
        assertEquals("$cost", 9, cost.maxTexts)
    }

    /** Averages over all frames, and the most in one frame. */
    private data class Cost(
        val frames: Int, val texts: Float, val maxTexts: Int, val edges: Float, val maxEdges: Int, val glows: Float, val maxGlows: Int,
    )

    private fun measure(name: String, lyrics: Lyrics, fromMs: Long, toMs: Long): Cost {
        var position = fromMs - 200
        val prepared = PreparedLyricsBuilder.build(lyrics)!!
        val clock = LyricsClock(positionProvider = LongSource { position })
        val engine = LyricsEngine(clock)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            Box(Modifier.requiredSize(411.dp, 480.dp)) {
                KaraokeLyricsView(
                    prepared = prepared, clock = clock, engine = engine, isPlaying = true, onSeekLine = {}, songKey = name,
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        repeat(2) { compose.mainClock.advanceTimeBy(1_000) }
        val canvas = CountingCanvas(Bitmap.createBitmap(960, 960, Bitmap.Config.ARGB_8888))
        var frames = 0
        var texts = 0
        var maxTexts = 0
        var edges = 0
        var maxEdges = 0
        var glows = 0
        var maxGlows = 0
        val view = compose.activity.window.decorView
        while (position < toMs) {
            position += 16
            compose.mainClock.advanceTimeByFrame()
            canvas.clear()
            compose.runOnUiThread { view.draw(canvas) }
            frames++
            texts += canvas.texts
            maxTexts = maxOf(maxTexts, canvas.texts)
            edges += canvas.edges
            glows += canvas.glows
            maxEdges = maxOf(maxEdges, canvas.edges)
            maxGlows = maxOf(maxGlows, canvas.glows)
        }
        return Cost(
            frames, texts / frames.toFloat(), maxTexts, edges / frames.toFloat(), maxEdges, glows / frames.toFloat(), maxGlows,
        )
    }
}
