package com.theveloper.pixelplay.presentation.components.newlook

import android.app.Application
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.presentation.components.player.newlook.PageScheme
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.ui.theme.CoverColorMath
import com.theveloper.pixelplay.ui.theme.DarkColorScheme
import com.theveloper.pixelplay.ui.theme.LightColorScheme
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import com.theveloper.pixelplay.ui.theme.generateColorSchemeFromSeed
import com.theveloper.pixelplay.ui.theme.withPlainAccent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The bars wear what the page in front of them wears. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class BarColorsTest {

    @get:Rule
    val compose = createComposeRule()

    private val pages = BarPages()
    private val plain = DarkColorScheme
    private fun page(box: Color) = PageScheme(DarkColorScheme.copy(secondaryContainer = box))
    private fun colors(scheme: PageScheme) = PageColors(scheme, dark = true)

    @Test
    fun `a page that has not come yet changes nothing`() {
        assertNull(pages.over(null, plain))
        assertNull(pages.over("home", plain))
        // It is there and has said nothing: it wears the app's own colours.
        pages.came("home")
        assertSame(plain, pages.over("home", plain))
    }

    @Test
    fun `a page with a cover is waited for`() {
        val red = page(Color.Red)
        var ready by mutableStateOf(false)
        // The page speaks first, the frame around it after that.
        pages.wears("album", colors(red)) { ready }
        pages.came("album")
        assertNull(pages.over("album", plain))
        ready = true
        assertSame(red.target, pages.over("album", plain))
    }

    @Test
    fun `a page that goes is forgotten, whoever leaves first`() {
        pages.wears("a", colors(page(Color.Red))) { true }
        pages.came("a")
        pages.went("a")
        pages.tookOff("a")
        assertNull(pages.over("a", plain))
        // The page took its colours off, but it is still there.
        pages.came("b")
        pages.wears("b", colors(page(Color.Red))) { true }
        pages.tookOff("b")
        assertSame(plain, pages.over("b", plain))
    }

    @Test
    fun `the bars fade from page to page, and never through the app's own colours`() {
        var front by mutableStateOf<String?>("red")
        val seen = mutableListOf<Color>()
        lateinit var bars: PageColors
        pages.wears("red", colors(page(Color.Red))) { true }
        compose.mainClock.autoAdvance = false
        compose.setContent { PixelPlayTheme(darkTheme = true) { bars = rememberBarColors(pages, { front }, { true }) } }
        repeat(80) { compose.mainClock.advanceTimeByFrame() }
        assertEquals("The first page's colours are simply there", Color.Red, bars.box())
        // Longer than a page takes to slide in: from now on they fade.
        Thread.sleep(500)

        front = "blue"
        frames(3)
        assertEquals("Nobody knows yet what the next page wears", Color.Red, bars.box())
        pages.wears("blue", colors(page(Color.Blue))) { true }
        repeat(90) {
            frames(1)
            seen += bars.box()
        }
        assertEquals(Color.Blue, bars.box())
        assertTrue("It takes some frames", seen.count { it != Color.Red && it != Color.Blue } > 10)
        for (color in seen) assertTrue("$color", color.green < 0.45f)
        assertNotEquals(seen[5], seen[15])
    }

    @Test
    fun `behind the open player they simply change`() {
        var front by mutableStateOf<String?>("red")
        lateinit var bars: PageColors
        pages.wears("red", colors(page(Color.Red))) { true }
        pages.wears("blue", colors(page(Color.Blue))) { true }
        compose.mainClock.autoAdvance = false
        compose.setContent { PixelPlayTheme(darkTheme = true) { bars = rememberBarColors(pages, { front }, { false }) } }
        frames(3)
        Thread.sleep(500)
        front = "blue"
        frames(2)
        assertEquals(Color.Blue, bars.box())
    }

    /** The whole way, as in the app: from a page with a cover to one without, and back. */
    @Test
    fun `the pages of the app's own navigation`() {
        val schemes = ColorSchemePair(light = LightColorScheme, dark = DarkColorScheme.copy(secondaryContainer = Color.Red))
        lateinit var nav: NavHostController
        lateinit var bars: PageColors
        var plain = Color.Unspecified
        compose.setContent {
            PixelPlayTheme(darkTheme = true) {
                plain = MaterialTheme.colorScheme.secondaryContainer
                nav = rememberNavController()
                val front = nav.currentBackStackEntryAsState()
                bars = rememberBarColors(pages, { front.value?.id }, { true })
                CompositionLocalProvider(LocalBarPages provides pages) {
                    NavHost(nav, startDestination = "library") {
                        composable("library") {
                            rememberCoverPage("a cover", peek = { schemes }, make = { schemes })
                            PageUnderBars()
                        }
                        composable("home") { PageUnderBars() }
                    }
                }
            }
        }
        compose.waitForIdle()
        assertEquals(Color.Red, bars.box())
        compose.runOnUiThread { nav.navigate("home") }
        compose.waitForIdle()
        assertEquals("The app's own", plain, bars.box())
        compose.runOnUiThread { nav.popBackStack() }
        compose.waitForIdle()
        assertEquals(Color.Red, bars.box())
    }

    private fun frames(count: Int) {
        Snapshot.sendApplyNotifications()
        repeat(count) { compose.mainClock.advanceTimeByFrame() }
    }

    /** The bars also lie over pages that have no colours of their own yet, in every accent the app has. */
    @Test
    fun `everything on the bars reads in the app's own colours`() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val seeds = listOf(0xFF3366AA, 0xFFB3261E, 0xFF386A20, 0xFFFFC107, 0xFF00BCD4, 0xFF7D5260, 0xFF888888).map { Color(it) }
        val schemes = buildList<Triple<String, ColorScheme, Boolean>> {
            add(Triple("fixed dark", DarkColorScheme, true))
            add(Triple("fixed light", LightColorScheme, false))
            // Of the phone. Where nothing has set it, that is a scheme with much contrast.
            add(Triple("the phone's dark", dynamicDarkColorScheme(context), true))
            add(Triple("the phone's light", dynamicLightColorScheme(context), false))
            for (seed in seeds) generateColorSchemeFromSeed(seed).let {
                add(Triple("$seed dark", it.dark, true))
                add(Triple("$seed light", it.light, false))
            }
        }
        for ((name, own, dark) in schemes) {
            val colors = PageColors(PageScheme(own.withPlainAccent().withReadableBoxes().forBars()), dark)
            assertEquals("$name: one cannot see through it", 1f, colors.box().alpha, 0f)
            fun check(what: String, ink: Color, on: Color) {
                val contrast = CoverColorMath.contrast(ink.compositeOver(on).toArgb(), on.toArgb())
                assertTrue("$what, $name: $contrast", contrast >= 4.5)
            }
            check("Title", colors.title(), colors.box())
            check("Artist", colors.quiet(), colors.box())
            check("Tab", colors.onBox(), colors.box())
            check("The open tab", colors.onAccent(), colors.accent())
        }
    }

    @Test
    fun `the tabs of the menu bar`() {
        // The track of the approved picture: 284 wide, pills of 138.
        val places = MenuPlaces(track = 284f, inset = 6f, overlap = 4f, count = 2)
        assertEquals(138f, places.width, 0f)
        assertEquals(6f, places.start(0f), 0f)
        assertEquals(144f, places.end(0f), 0f)
        assertEquals(140f, places.start(1f), 0f)
        assertEquals(278f, places.end(1f), 0f)
        // Landing, the pill looks out by less than its inset.
        assertTrue(places.end(1.4f) < 284f - 2f)
        assertTrue(places.start(-0.4f) > 2f)
        assertEquals(100f, MenuPlaces(112f, 6f, 4f, 1).width, 0f)
    }
}
