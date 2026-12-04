package com.theveloper.pixelplay.presentation.screens.coverflow

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * Renders the Cover Flow transform ([coverFlowTransform], the screen's own) on the JVM with Robolectric's native
 * graphics, so the 3D can be looked at without a phone: numbered covers with a white bar on each cover's LEFT edge,
 * the carousel moving from cover 7 to cover 8 in quarter steps. PNGs go to `app/build/outputs/roborazzi/coverflow/`.
 * Nothing is compared, except the turn's sign: [edgeHeights] measures a stack cover's two edges and checks the
 * inner one recedes (the cover faces the middle, owner 2026-12-04: "the covers are facing the side").
 */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w900dp-h1000dp-xxhdpi")
class CoverFlowRenderShotsTest(private val shot: Shot) {

    class Shot(val name: String, val position: Float, val widthDp: Int, val heightDp: Int, val landscape: Boolean) {
        override fun toString() = name
    }

    @get:Rule
    val compose = createComposeRule()

    @Test
    fun render() {
        compose.setContent { Stage(shot.position, shot.widthDp.dp, shot.heightDp.dp, shot.landscape) }
        compose.waitForIdle()
        compose.onNodeWithTag("stage").captureRoboImage("build/outputs/roborazzi/coverflow/${shot.name}.png")
    }

    companion object {
        private const val START = 7f

        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun shots(): List<Array<Any>> {
            val offsets = listOf("0.00" to 0f, "0.25" to 0.25f, "0.50" to 0.5f, "0.75" to 0.75f, "1.00" to 1f)
            // The inline Albums page on a 411 dp phone, and the full-screen landscape view.
            val portrait = offsets.map { (n, o) -> Shot("portrait-$n", START + o, 411, 320, landscape = false) }
            val landscape = offsets.map { (n, o) -> Shot("landscape-$n", START + o, 891, 300, landscape = true) }
            return (portrait + landscape).map { arrayOf<Any>(it) }
        }
    }
}

/** The sign check: a cover in the right stack must have its left (inner) edge further away, so shorter. */
@RunWith(org.robolectric.RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w600dp-h600dp-xxhdpi")
class CoverFlowFacingTest {

    @get:Rule
    val compose = createComposeRule()

    private fun edgeHeights(d: Float): Pair<Int, Int> {
        compose.setContent {
            Box(Modifier.requiredSize(600.dp, 400.dp).background(Color.Black).testTag("facing"), contentAlignment = Alignment.Center) {
                val sizePx = with(LocalDensity.current) { 240.dp.toPx() }
                Box(
                    Modifier
                        // Undo the sideways offset so the turned cover sits in the middle of the picture.
                        .graphicsLayer {
                            coverFlowTransform(d, sizePx, flat = false)
                            translationX = 0f
                        }
                        .size(240.dp)
                        .background(Color.White),
                )
            }
        }
        compose.waitForIdle()
        val pixels = compose.onNodeWithTag("facing").captureToImage().toPixelMap()
        fun opaque(x: Int): Int {
            var n = 0
            for (y in 0 until pixels.height) if (pixels[x, y].red > 0.5f) n++
            return n
        }
        val columns = (0 until pixels.width).filter { opaque(it) > 0 }
        val first = columns.first()
        val last = columns.last()
        val span = last - first
        // Measure a little inside each edge (anti-aliasing at the very edge).
        return opaque(first + span / 10) to opaque(last - span / 10)
    }

    @Test
    fun `a right-hand cover faces the middle - its inner left edge recedes`() {
        val (left, right) = edgeHeights(1f)
        assertTrue("right stack: left edge $left px should be shorter than right edge $right px", left < right)
        assertTrue("perspective too weak to read as a turn: $left vs $right", abs(right - left) > right * 0.08f)
    }

    @Test
    fun `a left-hand cover faces the middle - its inner right edge recedes`() {
        val (left, right) = edgeHeights(-1f)
        assertTrue("left stack: right edge $right px should be shorter than left edge $left px", right < left)
    }
}

private val Palette = listOf(
    Color(0xFFE53935), Color(0xFF8E24AA), Color(0xFF3949AB), Color(0xFF039BE5), Color(0xFF00897B),
    Color(0xFF7CB342), Color(0xFFFDD835), Color(0xFFFB8C00), Color(0xFF6D4C41), Color(0xFF546E7A),
    Color(0xFFD81B60), Color(0xFF5E35B1), Color(0xFF1E88E5), Color(0xFF00ACC1), Color(0xFF43A047),
    Color(0xFFC0CA33),
)

/** The carousel as CoverFlowScreen lays it out: cover S from the area, its centre at 46 % of the height. */
@Composable
private fun Stage(position: Float, widthDp: Dp, heightDp: Dp, landscape: Boolean) {
    BoxWithConstraints(
        Modifier
            .requiredSize(widthDp, heightDp)
            .background(Color(0xFF141218))
            .testTag("stage"),
    ) {
        val coverDp = if (landscape) minOf(maxWidth * 0.30f, maxHeight * 0.66f) else minOf(maxWidth * 0.50f, maxHeight * 0.60f)
        val sizePx = with(LocalDensity.current) { coverDp.toPx() }
        val shiftPx = with(LocalDensity.current) { (maxHeight * 0.46f - maxHeight / 2).toPx() }
        val shape = RoundedCornerShape(coverDp * CoverFlowMath.CORNER)
        for (i in Palette.indices) {
            val d = i - position
            if (abs(d) > CoverFlowMath.WINDOW + 0.5f) continue
            Box(
                Modifier
                    .align(Alignment.Center)
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            placeable.place(0, 0, zIndex = CoverFlowMath.zIndex(d))
                        }
                    }
                    .graphicsLayer {
                        coverFlowTransform(d, sizePx, flat = false)
                        translationY = shiftPx
                    }
                    .size(coverDp)
                    .clip(shape)
                    .background(Palette[i]),
                contentAlignment = Alignment.Center,
            ) {
                Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(coverDp * 0.10f).background(Color.White))
                Text("$i", color = Color.White, fontSize = 56.sp)
            }
        }
    }
}
