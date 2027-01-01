package com.theveloper.pixelplay.presentation.components.newlook.window

import android.app.Application
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A button that becomes a page, a menu or a sheet, and back: what a finger, the back gesture and TalkBack do to it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-mdpi")
class ButtonWindowTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var page: ButtonWindow
    private lateinit var card: ButtonWindow
    private lateinit var sheet: ButtonWindow
    private var hasButton by mutableStateOf(true)
    private var hasPage by mutableStateOf(true)
    private var pageLaidOut = 0
    private val done = mutableListOf<String>()
    private val yellow = Color(0xFFCCC468)

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    @Composable
    private fun Opener(window: ButtonWindow, name: String, x: Int, y: Int) {
        val ink = remember { ColorProducer { Color.Black } }
        Box(Modifier.offset(x.dp, y.dp)) {
            PressButton(
                rememberButtonPress(), window::open, { yellow }, ink, { CircleShape },
                Modifier.size(122.dp, 48.dp), name = name, opens = window,
            ) {
                androidx.compose.material3.Icon(movingIcon(R.drawable.player_lyrics_24), null)
            }
        }
    }

    private fun show() {
        compose.setContent {
            page = rememberButtonWindow(WindowKind.PAGE)
            card = rememberButtonWindow(WindowKind.CARD)
            sheet = rememberButtonWindow(WindowKind.SHEET)
            val over = remember(page) { WindowsOver(page) }
            PixelPlayTheme(darkTheme = false) {
                WindowLayerHost(Modifier.testTag("app")) {
                    Box(Modifier.fillMaxSize().then(remember(over) { over.behind { false } }).background(Color.White)) {
                        if (hasButton) Opener(page, "Lyrics", 24, 756)
                        Opener(card, "More", 244, 54)
                        Opener(sheet, "Sound", 200, 756)
                    }
                    if (page.isMade && hasPage) WindowFrame(page, page::close) {
                        Box(
                            Modifier.fillMaxSize().background(Color.Blue).layout { measurable, constraints ->
                                pageLaidOut++
                                val it = measurable.measure(constraints)
                                layout(it.width, it.height) { it.place(0, 0) }
                            }
                        ) { Text("Words", Modifier.offset(24.dp, 200.dp)) }
                    }
                    ButtonCard(card, "Menu") {
                        CardRow(R.drawable.symbol_share_24, "Share", {
                            card.close()
                            done += "share"
                        })
                        CardRow(R.drawable.symbol_edit_24, "Edit", { done += "edit" })
                    }
                    ButtonSheet(sheet, "Sound sheet", Color.Green) { Box(Modifier.fillMaxWidth().height(300.dp)) { Text("Off") } }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun button(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())

    /** The clock stands still from here on. */
    private fun frames(count: Int = 1) {
        compose.mainClock.autoAdvance = false
        repeat(count) { compose.mainClock.advanceTimeByFrame() }
    }

    private fun arrive() {
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun colorAt(x: Int, y: Int): Color = Color(compose.onNodeWithTag("app").captureToImage().asAndroidBitmap().getPixel(x, y))

    private fun assertColor(expected: Color, x: Int, y: Int) {
        val found = colorAt(x, y)
        assertTrue("$found at $x, $y", abs(found.red - expected.red) + abs(found.green - expected.green) + abs(found.blue - expected.blue) < 0.06f)
    }

    // ---- A page

    @Test
    fun `a tap turns the button into its page`() {
        show()
        frames()
        button("Lyrics").performTouchInput { click() }
        frames(2)
        // On its way it is still small, in the colour of the button.
        assertTrue(page.isAway)
        assertFalse(page.isReady)
        assertColor(yellow, 40, 780)
        assertColor(Color.White, 380, 300)
        arrive()
        assertTrue(page.fills)
        compose.onNodeWithText("Words").assertIsDisplayed()
        assertColor(Color.Blue, 1, 1)
        assertColor(Color.Blue, 389, 843)
    }

    @Test
    fun `while it moves nothing is composed and the page is not laid out again`() {
        show()
        frames()
        button("Lyrics").performTouchInput { click() }
        frames(3)
        val laidOut = pageLaidOut
        val composed = composedBy { frames(20) }
        assertEquals(emptyList<String>(), composed)
        assertEquals(laidOut, pageLaidOut)
        assertTrue(page.motion.high in 0.9f..1.1f)
    }

    @Test
    fun `at rest there are no frames`() {
        show()
        button("Lyrics").performTouchInput { click() }
        arrive()
        // waitForIdle came back: nobody asks for frames any more. And nothing is left of a closed one.
        compose.runOnIdle { page.close() }
        arrive()
        assertFalse(page.isMade)
        compose.onNodeWithText("Words").assertDoesNotExist()
    }

    /** As under a keyboard, or under the editor of the lyrics. */
    @Test
    fun `a page that is not there yet is waited for without frames, and then grows out of its button`() {
        hasPage = false
        show()
        button("Lyrics").performTouchInput { click() }
        // Comes back only because nobody asks for frames.
        compose.waitForIdle()
        assertTrue(page.isOpen)
        assertFalse(page.isSeen)
        frames()
        compose.runOnUiThread { hasPage = true }
        var waited = 0
        while (page.motion.wide == 0f) {
            assertTrue("$waited frames", ++waited < 6)
            frames()
            compose.waitForIdle()
        }
        assertTrue(page.isAway)
        assertTrue("${page.motion.wide}", page.motion.wide < 0.3f)
        arrive()
        assertTrue(page.fills)
        // And closed while it waits, it is simply gone.
        compose.runOnIdle { page.close() }
        arrive()
        hasPage = false
        button("Lyrics").performTouchInput { click() }
        compose.runOnIdle { page.close() }
        arrive()
        assertFalse(page.isMade)
    }

    @Test
    fun `the finger on the button makes the page, and only a tap opens it`() {
        show()
        button("Lyrics").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertTrue(page.isMade)
        assertFalse(page.isSeen)
        assertColor(Color.White, 200, 400)
        button("Lyrics").performTouchInput { moveBy(Offset(0f, -300f)) }
        button("Lyrics").performTouchInput { up() }
        compose.waitForIdle()
        assertFalse(page.isMade)
        assertFalse(page.isOpen)
    }

    @Test
    fun `a finger that only starts from the button makes nothing`() {
        show()
        frames()
        button("Lyrics").performTouchInput {
            down(center)
            repeat(4) { moveBy(Offset(0f, -40f)) }
        }
        frames(6)
        button("Lyrics").performTouchInput { up() }
        assertFalse(page.isMade)
        arrive()
    }

    @Test
    fun `a finger that rests on the button lets the page go again`() {
        show()
        button("Lyrics").performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        assertFalse(page.isMade)
        button("Lyrics").performTouchInput { up() }
        compose.waitForIdle()
        assertTrue(page.isOpen)
        assertTrue(page.fills)
    }

    @Test
    fun `a tap on it while it grows turns it round, and one more opens it`() {
        show()
        frames()
        button("Lyrics").performTouchInput { click() }
        frames(6)
        val grown = page.motion.wide
        compose.onNodeWithTag("app").performTouchInput { click(Offset(60f, 780f)) }
        assertFalse(page.isOpen)
        // A touch takes a frame.
        assertEquals(grown, page.motion.wide, 0.12f)
        frames(3)
        compose.onNodeWithTag("app").performTouchInput { click(Offset(60f, 780f)) }
        assertTrue(page.isOpen)
        arrive()
        assertTrue(page.fills)
        assertEquals(emptyList<String>(), done)
    }

    @Test
    fun `back while it grows turns it round`() {
        show()
        frames()
        button("Lyrics").performTouchInput { click() }
        frames(6)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        frames(2)
        assertFalse(page.isOpen)
        arrive()
        assertFalse(page.isMade)
        assertFalse(compose.activity.isFinishing)
    }

    private fun back(progress: Float, edge: Int = BackEventCompat.EDGE_LEFT) = compose.runOnUiThread {
        with(compose.activity.onBackPressedDispatcher) {
            dispatchOnBackStarted(BackEventCompat(0f, 400f, 0f, edge))
            dispatchOnBackProgressed(BackEventCompat(100f, 400f, progress, edge))
        }
    }

    @Test
    fun `the page follows the back gesture and falls into its button`() {
        show()
        button("Lyrics").performTouchInput { click() }
        arrive()
        back(1f)
        compose.waitForIdle()
        assertEquals(1f, page.motion.back, 0.001f)
        // 5 % at each side, 14 to the right; around it the app, smaller and fainter.
        assertColor(Color.Blue, 40, 400)
        assertTrue(colorAt(25, 400) != Color.Blue)
        assertFalse(page.fills)
        frames()
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        frames(12)
        assertTrue(page.motion.wide in 0.1f..0.9f)
        arrive()
        assertFalse(page.isMade)
    }

    @Test
    fun `a back gesture that is given up leaves it open`() {
        show()
        button("Lyrics").performTouchInput { click() }
        arrive()
        back(0.5f, BackEventCompat.EDGE_RIGHT)
        compose.waitForIdle()
        assertEquals(-1f, page.motion.side, 0f)
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.dispatchOnBackCancelled() }
        arrive()
        assertTrue(page.fills)
    }

    @Test
    fun `without its button it fades`() {
        hasButton = false
        show()
        compose.runOnIdle { page.open() }
        frames(8)
        assertEquals(1f, page.motion.wide, 0f)
        assertTrue(page.motion.alpha in 0.05f..0.95f)
        arrive()
        assertTrue(page.fills)
        // The button is there again: it takes the page back.
        hasButton = true
        compose.waitForIdle()
        compose.runOnIdle { page.close() }
        frames(12)
        assertTrue(page.motion.wide < 0.9f)
        assertEquals(1f, page.motion.alpha, 0f)
        arrive()
    }

    @Test
    fun `a button that goes away while the page falls lets it fade`() {
        show()
        button("Lyrics").performTouchInput { click() }
        arrive()
        frames()
        compose.runOnUiThread { page.close() }
        frames(8)
        hasButton = false
        frames(4)
        assertTrue(page.motion.alpha < 1f)
        arrive()
        assertFalse(page.isMade)
    }

    @Test
    fun `without animations it fades too`() {
        Settings.Global.putFloat(compose.activity.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f)
        show()
        frames()
        button("Lyrics").performTouchInput { click() }
        frames(4)
        assertEquals(1f, page.motion.wide, 0f)
        assertTrue(page.motion.alpha < 1f)
        arrive()
        back(1f)
        compose.waitForIdle()
        assertEquals(0f, page.motion.back, 0f)
    }

    // ---- A menu

    @Test
    fun `a menu does one thing and is gone, and a tap beside it does nothing else`() {
        show()
        button("More").performTouchInput { click() }
        arrive()
        compose.onNodeWithText("Share").performClick()
        arrive()
        assertEquals(listOf("share"), done)
        assertFalse(card.isMade)
        button("More").performTouchInput { click() }
        arrive()
        // On the lyrics button, which must not hear of it.
        compose.onNodeWithTag("app").performTouchInput { click(Offset(60f, 780f)) }
        arrive()
        assertFalse(card.isMade)
        assertFalse(page.isMade)
        assertEquals(1, done.size)
    }

    @Test
    fun `a menu lies over its button and is as wide as drawn`() {
        show()
        button("More").performTouchInput { click() }
        arrive()
        val at = card.page
        assertEquals(306f, at.width, 0.5f)
        assertEquals(366f, at.right, 0.5f)
        assertEquals(54f, at.top, 0.5f)
        assertEquals(2 * 48f + 24f, at.height, 1f)
    }

    /** The ripple of the tap lies over the button's fill and outlives the tap: here it is a red that stays. */
    @Test
    fun `nothing of the button is left beside the rounder corner of its menu`() {
        compose.setContent {
            card = rememberButtonWindow(WindowKind.CARD)
            PixelPlayTheme(darkTheme = false) {
                WindowLayerHost(Modifier.testTag("app")) {
                    Box(Modifier.fillMaxSize().background(Color.White)) {
                        Box(
                            Modifier
                                .offset(244.dp, 54.dp)
                                .size(122.dp, 48.dp)
                                .emptyWhileAway(card)
                                .drawWithContent {
                                    drawContent()
                                    drawRect(Color.Red)
                                }
                                .opensWindow(card, { yellow }, { RectangleShape })
                        )
                    }
                    ButtonCard(card, "Menu") { CardRow(R.drawable.symbol_share_24, "Share", {}) }
                }
            }
        }
        compose.waitForIdle()
        assertColor(Color.Red, 364, 56)
        compose.runOnUiThread { card.open() }
        arrive()
        assertTrue(card.isAway)
        // The shadow of the menu is there, and that is grey.
        val beside = colorAt(364, 56)
        assertTrue("$beside beside the menu", beside.red - beside.green < 0.02f)
        compose.runOnUiThread { card.close() }
        arrive()
        assertColor(Color.Red, 364, 56)
    }

    @Test
    fun `behind a menu on its way back the app can be touched again at once`() {
        show()
        button("More").performTouchInput { click() }
        arrive()
        frames()
        compose.runOnUiThread { card.close() }
        frames(3)
        button("Lyrics").performTouchInput { click() }
        frames(2)
        assertTrue(page.isOpen)
        arrive()
    }

    // ---- A sheet

    @Test
    fun `a sheet is pulled down with the finger, or comes back`() {
        show()
        button("Sound").performTouchInput { click() }
        arrive()
        compose.onNodeWithText("Off").assertIsDisplayed()
        val top = sheet.page.top
        compose.onNodeWithTag("app").performTouchInput {
            down(Offset(195f, top + 12f))
            repeat(10) {
                advanceEventTime(30)
                moveBy(Offset(0f, 5f))
            }
            advanceEventTime(300)
            moveBy(Offset(0f, 0.5f))
            up()
        }
        arrive()
        assertTrue(sheet.isOpen)
        assertEquals(0f, sheet.motion.pulled, 0f)
        compose.onNodeWithTag("app").performTouchInput {
            down(Offset(195f, top + 12f))
            repeat(12) { moveBy(Offset(0f, 20f)) }
            up()
        }
        arrive()
        assertFalse(sheet.isMade)
    }

    // ---- TalkBack

    @Test
    fun `TalkBack goes into the page and back to the button`() {
        val manager = compose.activity.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        shadowOf(manager).setEnabled(true)
        shadowOf(manager).setTouchExplorationEnabled(true)
        show()
        button("Lyrics").performClick()
        arrive()
        assertTrue(focused().toString(), "Words" in focused())
        compose.runOnIdle { page.close() }
        arrive()
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertTrue(focused().toString(), "Lyrics" in focused())
    }

    /** What the node with TalkBack's focus says. */
    private fun focused(): List<String> = compose.runOnUiThread {
        val view = compose.activity.window.decorView.findComposeView()!!
        val provider = view.accessibilityNodeProvider
        assertNotNull(provider)
        val found = provider.findFocus(android.view.accessibility.AccessibilityNodeInfo.FOCUS_ACCESSIBILITY)
        listOfNotNull(found?.text?.toString(), found?.contentDescription?.toString())
    }

    private fun android.view.View.findComposeView(): android.view.View? {
        if (this is androidx.compose.ui.node.RootForTest) return this
        if (this !is android.view.ViewGroup) return null
        return (0 until childCount).firstNotNullOfOrNull { getChildAt(it).findComposeView() }
    }

    /** The names of the app's functions that were composed while [run] ran. */
    @OptIn(InternalComposeTracingApi::class)
    private fun composedBy(run: () -> Unit): List<String> {
        val names = mutableListOf<String>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                names += info
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        try {
            run()
        } finally {
            Composer.setTracer(null)
        }
        return names
    }
}
