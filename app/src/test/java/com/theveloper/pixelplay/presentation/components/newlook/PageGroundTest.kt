package com.theveloper.pixelplay.presentation.components.newlook

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.player.newlook.GroundLook
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.player.newlook.Songs
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The fading ends of a list, pixel by pixel: they are the ground itself, also while the song changes. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
class PageGroundTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()
    private var song by mutableIntStateOf(0)
    private var edges by mutableStateOf(true)
    private var list by mutableStateOf(false)

    @Before
    fun paintCovers() = covers.install()

    private fun show(colorful: Boolean, dark: Boolean) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            val look = remember { GroundLook(colorful, dark, surface = { Color(0xFF204060) }) }
            val ground = rememberPageGround(Songs[song].albumArtUriString, look) { PlayerGroundMath.Change.ROLL }
            Box(Modifier.size(100.dp, 400.dp).testTag("page")) {
                PageGroundFill(ground, Modifier.fillMaxSize())
                if (list) Box(Modifier.fillMaxSize().padding(top = 100.dp).background(Color.White))
                if (edges) PageEdges(ground, { 100 }, top = 20.dp, bottom = 90.dp, modifier = Modifier.fillMaxSize())
            }
        }
        compose.mainClock.advanceTimeBy(1_500)
    }

    /** Changes something and draws exactly one frame with it. */
    private fun set(change: () -> Unit) {
        change()
        Snapshot.sendApplyNotifications()
        compose.mainClock.advanceTimeByFrame()
    }

    private fun column(): List<Color> = compose.onNodeWithTag("page").captureToImage().toPixelMap().let { map -> List(400) { map[50, it] } }

    private fun distance(a: Color, b: Color): Float = 255f * maxOf(abs(a.red - b.red), abs(a.green - b.green), abs(a.blue - b.blue))

    private fun assertSame(what: String, expected: List<Color>, found: List<Color>) {
        val worst = expected.indices.maxBy { distance(expected[it], found[it]) }
        assertTrue("$what: ${expected[worst]} is ${found[worst]} at $worst", distance(expected[worst], found[worst]) <= 2.5f)
    }

    /** With nothing on the page the strips cannot be seen. */
    @Test fun `over the bare ground nothing shows, dark`() = nothingShows(colorful = true, dark = true)
    @Test fun `over the bare ground nothing shows, light`() = nothingShows(colorful = true, dark = false)
    @Test fun `over a plain surface nothing shows`() = nothingShows(colorful = false, dark = true)

    private fun nothingShows(colorful: Boolean, dark: Boolean) {
        show(colorful, dark)
        fun compare(moment: String) {
            set { edges = false }
            val bare = column()
            set { edges = true }
            val after = column()
            set { edges = false }
            val later = column()
            // The ground itself goes on in these frames: the one with the strips has to lie in the middle.
            val between = bare.indices.map { i ->
                Color((bare[i].red + later[i].red) / 2, (bare[i].green + later[i].green) / 2, (bare[i].blue + later[i].blue) / 2)
            }
            assertSame(moment, between, after)
        }
        compare("At rest")
        set { song = 1 }
        repeat(6) {
            compose.mainClock.advanceTimeBy(80)
            compare("After ${(it + 1) * 80} ms")
        }
        compose.mainClock.advanceTimeBy(2_000)
        compare("At rest again")
    }

    @Test
    fun `a list fades out into the ground at both ends`() {
        show(colorful = true, dark = true)
        val ground = column()
        set { list = true }
        val page = column()
        assertSame("Over the list", ground.take(100), page.take(100))
        assertTrue("Gone at the very top: ${page[100]}", distance(ground[100], page[100]) < 12f)
        assertTrue("Gone at the very bottom: ${page[399]}", distance(ground[399], page[399]) < 4f)
        val faded = (121..308).filter { distance(page[it], Color.White) > 1f }
        assertTrue("All there in between, but not at $faded: ${faded.take(3).map { page[it] }}", faded.isEmpty())
        // Steadily less towards the ends.
        assertTrue((101..119).all { page[it].green <= page[it + 1].green + 0.01f })
        assertTrue((311..398).all { page[it].green >= page[it + 1].green - 0.01f })
    }
}
