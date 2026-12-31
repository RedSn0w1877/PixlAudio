package com.theveloper.pixelplay.presentation.components.scoped

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.util.lerp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The open player fills the screen to the last pixel, whatever the width in dp comes to. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class SheetCardLayoutTest {

    @get:Rule
    val compose = createComposeRule()

    /** 160 to 640 dpi and the steps in between that "screen zoom" uses. */
    private val densities = listOf(1f, 1.5f, 2f, 2.25f, 2.55f, 2.625f, 2.75f, 2.8125f, 3f, 3.375f, 3.5f, 3.75f, 4f)

    @Test
    fun `card and gaps make the whole width in every step of the way, for every width`() {
        for (density in densities) for (width in 320..3200) for (step in 0..10) {
            val gap = lerp(12f * density, 0f, step / 10f)
            val card = SheetCardLayout.cardWidth(width, gap, gap)
            assertEquals("$width px at $density", width, SheetCardLayout.pageWidth(card, gap, gap))
            if (step == 10) assertEquals("open: no gap left, $width px at $density", width, card)
        }
    }

    @Test
    fun `a height that went through dp and back keeps its last pixel`() {
        for (density in densities) for (height in 480..3600) {
            // What the sheet does: the window's height as Dp, and px again.
            val again = with(Density(density)) { height.toDp().toPx() }
            assertEquals("$height px at $density", height, SheetCardLayout.cardHeight(again))
        }
    }

    private var available by mutableStateOf(IntSize(1080, 2404))
    private var expansion by mutableFloatStateOf(1f)
    private var direction by mutableStateOf(LayoutDirection.Ltr)
    private var card = IntSize.Zero to Offset.Zero
    private var page = IntSize.Zero to Offset.Zero

    /** The two modifiers as the sheet chains them, on a screen of exactly [available] pixels. */
    private fun show() = compose.setContent {
        CompositionLocalProvider(LocalLayoutDirection provides direction) {
            Box(
                Modifier.layout { measurable, constraints ->
                    val placeable = measurable.measure(Constraints.fixed(available.width, available.height))
                    // The test's own window is smaller at times; a bigger child would be centred on it.
                    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
                }
            ) {
                val gap = { lerp(12f * 2.625f, 0f, expansion) }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .playerCard({ lerp(168f, available.height.toFloat(), expansion) }, gap, gap)
                        .onGloballyPositioned { card = it.size to it.positionInRoot() }
                        .playerCardPage(available.height, { expansion }, gap, gap)
                ) {
                    Box(Modifier.fillMaxSize().onGloballyPositioned { page = it.size to it.positionInRoot() })
                }
            }
        }
    }

    /** The phone it was seen on: 1080 px are 411.43 dp there, and 411 dp are 1079 px. */
    @Test
    @Config(qualifiers = "w411dp-h916dp-420dpi")
    fun `1080 pixels at 420 dpi`() {
        show()
        for (width in listOf(1080, 1079, 1081, 1440, 1344, 720, 2404, 1)) {
            available = IntSize(width, 2404)
            compose.waitForIdle()
            assertEquals("$width px", IntSize(width, 2404) to Offset.Zero, page)
            assertEquals("$width px", IntSize(width, 2404) to Offset.Zero, card)
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h916dp-420dpi")
    fun `the page stands still at its full width while the card grows, from both sides`() {
        show()
        for (way in LayoutDirection.entries) for (step in 1..20) {
            direction = way
            expansion = step / 20f
            compose.waitForIdle()
            assertEquals("$way $expansion", IntSize(1080, 2404) to Offset.Zero, page)
        }
        // Only the mini player is left: as wide as its pill.
        expansion = 0f
        compose.waitForIdle()
        assertEquals(1080 - 2 * 31, page.first.width)
        assertEquals(31f, page.second.x)
    }
}
