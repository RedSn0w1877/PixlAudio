package com.theveloper.pixelplay.presentation.components.player.newlook

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.platform.LocalGraphicsContext
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Counts the blurred layers the real title, artist and times take during a roll. Every one is a
 * blur the graphics chip has to do in every frame.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class RollLayersTest {

    @get:Rule
    val compose = createComposeRule()

    private class Counting(private val real: GraphicsContext) : GraphicsContext by real {
        var alive = 0
        override fun createGraphicsLayer(): GraphicsLayer = real.createGraphicsLayer().also { alive++ }
        override fun releaseGraphicsLayer(layer: GraphicsLayer) = real.releaseGraphicsLayer(layer).also { alive-- }
    }

    private val oneLine = listOf("Borderline", "Kill Bill", "EARFQUAKE", "Espresso", "Nights")
    private val twoLines = listOf(
        "Feels Like We Only Go Backwards", "Everything I Wanted Was Right There", "The Less I Know The Better Tonight",
        "Somebody That I Used To Know Before", "Do I Wanna Know Where You Were Going",
    )

    /** The most layers alive in any frame, for [skips] taps 100 ms apart. */
    private fun most(titles: List<String>, skips: Int): Int {
        var song by mutableIntStateOf(0)
        var counter: Counting? by mutableStateOf(null)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val real = LocalGraphicsContext.current
            val counting = remember(real) { Counting(real).also { counter = it } }
            val state = rememberRollState(RollSong("$song", titles[song], "Artist number $song", "3:0$song"), awake = true) { 1 }
            val ink = ColorProducer { Color.Black }
            CompositionLocalProvider(LocalGraphicsContext provides counting) {
                Column(Modifier.width(390.dp).padding(24.dp)) {
                    RollTitle(state, ink)
                    RollText(state, { it.artist }, ink)
                    Row {
                        RollElapsed(state, { 59 }, ink)
                        RollLength(state, ink)
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        assertEquals("at rest there is none", 0, counter!!.alive)
        var most = 0
        fun run(frames: Int) = repeat(frames) {
            compose.mainClock.advanceTimeByFrame()
            draw()
            most = maxOf(most, counter!!.alive)
        }
        repeat(skips) {
            song++
            run(6)
        }
        run(90)
        assertEquals("gone when it stands still", 0, counter!!.alive)
        return most
    }

    /** Robolectric draws only when somebody looks. */
    private fun draw() {
        compose.onRoot().captureToImage()
    }

    @Test
    fun `one line, one skip`() = few(most(oneLine, 1))

    @Test
    fun `two lines, one skip`() = few(most(twoLines, 1))

    @Test
    fun `one line, three quick skips`() = few(most(oneLine, 3))

    /** The finding: about 26 here. */
    @Test
    fun `two lines, three quick skips`() = few(most(twoLines, 3))

    /** One per blur step for the title, one each for the artist and the two times. */
    private fun few(layers: Int) = assertTrue("$layers layers", layers in 3..RollDrum.blurStepCount - 1 + 3)
}
