package com.theveloper.pixelplay.presentation.components.player.newlook

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.preferences.PlayerAmbientStyle
import com.theveloper.pixelplay.presentation.components.scoped.SheetSchemes
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The ground of the player on its side, looked at pixel by pixel while songs are skipped. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w844dp-h390dp-land-mdpi")
class PlayerSideGroundTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() = covers.install()

    /** The finding: blue cover, red cover, and 12 steps of 255 and more in a single frame at the second tap. */
    @Test
    fun `two quick skips turn the ground over without a jump`() {
        var index by mutableIntStateOf(KILL_BILL)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val song = Songs[index]
            val change = { PlayerGroundMath.Change.ROLL }
            val scheme = rememberPageScheme(song.id, { SheetSchemes.of(covers.schemes(song), false, false).player }, change)
            val look = remember { GroundLook(colorful = true, darkTheme = false, surface = { scheme.now().surface }) }
            Box(Modifier.size(80.dp, 40.dp).testTag("ground")) {
                PlayerSideGround(song.albumArtUriString, look, scheme, change, PlayerAmbientStyle.OFF) { }
            }
        }
        compose.mainClock.advanceTimeBy(500)
        val start = color()
        for ((name, third) in listOf("on to a third" to FEELS_LIKE, "back to the first" to KILL_BILL)) for (gap in listOf(3, 8, 14)) {
            index = KILL_BILL
            compose.mainClock.advanceTimeBy(2_000)
            var last = color()
            var most = 0f
            fun run(frames: Int) = repeat(frames) {
                compose.mainClock.advanceTimeByFrame()
                val now = color()
                most = maxOf(most, distance(last, now))
                last = now
            }
            index = BORDERLINE
            run(gap)
            index = third
            run(1)
            // The frame of the second tap itself, and then the rest of the way.
            assertTrue("$name after $gap frames: $most in one frame", most <= 14f)
            run(60)
            assertTrue("$name after $gap frames: $most in one frame", most <= 14f)
            if (third == KILL_BILL) assertTrue("$last instead of $start", distance(start, last) <= 2f)
        }
    }

    private fun color(): Color = compose.onNodeWithTag("ground").captureToImage().toPixelMap()[60, 30]

    /** The channel that differs most, in steps of 255. */
    private fun distance(a: Color, b: Color): Float = 255f * maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))
}
