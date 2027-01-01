package com.theveloper.pixelplay.presentation.components.newlook.soft

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.SingStageHost
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.SingStageState
import com.theveloper.pixelplay.presentation.components.newlook.lyrics.behindStage
import com.theveloper.pixelplay.presentation.components.newlook.rememberCoverPage
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.viewmodel.SingPhase
import com.theveloper.pixelplay.presentation.viewmodel.SingUi
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Sing while it gets a song ready. The pictures land in `app/build/outputs/roborazzi/new-sing/`, to be looked at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class SingStageTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()
    private val sing = MutableStateFlow(SingUi())
    private val holds = mutableListOf<Boolean>()
    private lateinit var stage: SingStageState

    @Before
    fun paintCovers() = covers.install()

    private val working = SingUi(rendering = true, progress = 0.43f, phase = SingPhase.CLOUD)
    private val ready = working.copy(progress = 1f, ready = true)

    @Test
    fun `from the tap to the button`() {
        show()
        stage.isAskedFor = true
        sing.value = working
        compose.waitForIdle()
        step(130); capture("1-coming")
        step(900); capture("2-works")
        step(1_500); capture("3-works")
        sing.value = ready
        for ((i, ms) in listOf(160L, 200L, 200L, 200L, 250L, 300L, 500L, 2_200L).withIndex()) {
            step(ms)
            capture("4-ready-${i + 1}")
        }
        compose.onNodeWithContentDescription("Ready to sing").assertExists()
        compose.onNodeWithText("Sing").performClick()
        step(900)
        assertFalse(stage.isSeen)
        assertEquals(listOf(false, true, false), holds)
    }

    @Test
    fun `it only comes when it was asked for, and never for a song that is ready at once`() {
        show()
        sing.value = working
        step(600)
        assertFalse(stage.isSeen)
        sing.value = SingUi()
        step(100)
        stage.isAskedFor = true
        sing.value = SingUi(active = true)
        step(600)
        assertFalse(stage.isSeen)
    }

    @Test
    fun `a tap beside it leads back to the lyrics, and a failure too`() {
        show()
        stage.isAskedFor = true
        sing.value = working
        compose.waitForIdle()
        step(900)
        assertTrue(stage.isOpen)
        compose.onNodeWithText("Taking the voice out").assertExists()
        compose.onNodeWithTag("page").performClick()
        step(700)
        assertFalse(stage.isSeen)

        stage.isAskedFor = true
        sing.value = SingUi()
        step(50)
        stage.isAskedFor = true
        sing.value = working
        compose.waitForIdle()
        step(900)
        assertTrue(stage.isOpen)
        sing.value = SingUi()
        step(700)
        assertFalse(stage.isSeen)
    }

    private fun show() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            PixelPlayTheme(darkTheme = true) {
                val schemes = covers.schemes(queueSong("l-g5")).vivid!!
                val page = rememberCoverPage("https://covers.test/l-g5", peek = { schemes }, make = { schemes })
                val scope = rememberCoroutineScope()
                stage = remember { SingStageState(scope) }
                Box(Modifier.fillMaxSize().testTag("page")) {
                    Box(Modifier.fillMaxSize().then(remember { Modifier.behindStage(stage) })) {
                        PageGroundFill(page.ground, Modifier.matchParentSize())
                        Column(Modifier.padding(24.dp, 200.dp)) {
                            listOf("Lanterns over water", "We let them go one by one", "Hold on until the morning").forEach {
                                BasicText(it, Modifier.padding(bottom = 30.dp), PageText.name(), color = page.colors.title)
                            }
                        }
                    }
                    SingStageHost(stage, sing, "1", isFront = true, colors = page.colors, onHold = { holds += it })
                }
                LaunchedEffect(Unit) { }
            }
        }
        step(1_000)
    }

    private fun step(ms: Long) {
        compose.waitForIdle()
        var left = ms
        while (left > 0) {
            compose.mainClock.advanceTimeBy(minOf(left, 50))
            left -= 50
        }
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("page").captureRoboImage("build/outputs/roborazzi/new-sing/$name.png")
    }
}
