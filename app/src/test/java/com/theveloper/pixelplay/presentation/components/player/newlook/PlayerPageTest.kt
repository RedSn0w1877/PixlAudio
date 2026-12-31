package com.theveloper.pixelplay.presentation.components.player.newlook

import android.app.Application
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every button of the new player is there, big enough, has a name, and does what it says. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class PlayerPageTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()
    private val done = mutableListOf<String>()
    private var soughtMs = 0L

    @Before
    fun paintCovers() = covers.install()

    @Test
    fun `every button works, upright`() = everyButtonWorks(show(BORDERLINE))

    @Test
    @Config(qualifiers = "w844dp-h390dp-land-xhdpi")
    fun `every button works, on its side`() = everyButtonWorks(show(BORDERLINE) { landscape = true })

    /** The lowest phone still in use, with a title of two lines: nothing may be pushed off the screen. */
    @Test
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    fun `every button works, on a small phone on its side`() = everyButtonWorks(show(FEELS_LIKE) { landscape = true })

    @Test
    fun `the touch area of heart and artist reaches out of their row`() {
        show(BORDERLINE)
        // 48 high in a row of 26: the first and the last pixels are above and below it. The heart is round.
        named("Favorite").performTouchInput { click(Offset(centerX, 2f)) }
        artist().performTouchInput { click(Offset(4f, 2f)) }
        artist().performTouchInput { longClick(Offset(4f, bottom - 3f)) }
        compose.mainClock.advanceTimeBy(700)
        assertEquals(listOf("like", "artist", "artist long"), done)
    }

    @Test
    fun `the parts come in where their placeholders were`() {
        val stage = show(FEELS_LIKE) { waiting = true }
        val waiting = stage.places.titleTop to stage.places.artistTop
        stage.waiting = false
        compose.mainClock.advanceTimeBy(300)
        assertEquals(waiting, stage.places.titleTop to stage.places.artistTop)
        // One line less moves the title down by one line, and only the title.
        stage.index = BORDERLINE
        compose.mainClock.advanceTimeBy(1_500)
        assertEquals(waiting.second, stage.places.artistTop)
        assertTrue(stage.places.titleTop > waiting.first)
    }

    /** Eight icons on their way at once, and not one frame composes anything. */
    @OptIn(InternalComposeTracingApi::class)
    @Test
    fun `the icons move while nothing is composed`() {
        show(BORDERLINE) { playing = false }
        for (name in listOf("Favorite", "Previous track", "Play", "Next track", "Sound", "Playing on this phone", "Open Queue")) {
            named(name).performTouchInput { click(center) }
        }
        compose.onNode(hasText("Lyrics") and hasClickAction()).performTouchInput { click(center) }
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        val before = picture()
        val composed = mutableListOf<String>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (info.startsWith("com.theveloper")) composed += info.substringBefore(" (")
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        try {
            repeat(12) { compose.mainClock.advanceTimeByFrame() }
        } finally {
            Composer.setTracer(null)
        }
        assertEquals(emptyList<String>(), composed)
        assertTrue("they move", picture() != before)
    }

    /** The row with the tools of the player, as numbers. */
    private fun picture(): List<Int> {
        val pixels = compose.onRoot().captureToImage().toPixelMap()
        return (0 until pixels.width step 2).flatMap { x -> (pixels.height * 11 / 12 - 40 until pixels.height * 11 / 12 + 40 step 2).map { y -> pixels[x, y].toArgb() } }
    }

    private fun everyButtonWorks(stage: PlayerPageStage) {
        val buttons = listOf(
            "Collapse player" to "close",
            "More options" to "more",
            "Favorite" to "like",
            "Previous track" to "previous",
            "Pause" to "play",
            "Next track" to "next",
            "Sound" to "sound",
            "Playing on this phone" to "output",
            "Open Queue" to "queue",
        )
        for ((name, action) in buttons) check(named(name), action)
        check(compose.onNode(hasText("Lyrics") and hasClickAction()), "lyrics")
        check(artist(), "artist")

        val bar = named("Playback position")
        bar.assertIsDisplayed().assertHeightIsAtLeast(48.dp)
        bar.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(100)
        assertEquals("seek", done.last())
        val half = Songs[stage.index].duration / 2
        assertTrue("$soughtMs of $half", kotlin.math.abs(soughtMs - half) < half / 50)
    }

    private fun check(button: SemanticsNodeInteraction, action: String) {
        button.assertIsDisplayed().assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)
        assertEquals(action, Role.Button, button.fetchSemanticsNode().config[SemanticsProperties.Role])
        button.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(700)
        assertEquals(action, done.last())
    }

    private fun named(name: String) = compose.onNodeWithContentDescription(name)

    private fun artist() = compose.onNode(hasClickAction() and hasText("Tame Impala"))

    private fun show(index: Int, set: PlayerPageStage.() -> Unit = {}): PlayerPageStage {
        fun does(what: String): () -> Unit = { done += what }
        val stage = PlayerPageStage(index).apply(set)
        stage.actions = PlayerPageActions(
            onClose = does("close"),
            onMore = does("more"),
            onArtist = does("artist"),
            onArtistLongPress = does("artist long"),
            onLike = does("like"),
            onSeek = { soughtMs = it; done += "seek" },
            onPrevious = does("previous"),
            onPlayPause = does("play"),
            onNext = does("next"),
            onLyrics = does("lyrics"),
        )
        stage.onTool = { done += it }
        compose.mainClock.autoAdvance = false
        compose.setContent { stage.Page(dark = true, covers::schemes) }
        compose.mainClock.advanceTimeBy(1_000)
        return stage
    }
}
