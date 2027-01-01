package com.theveloper.pixelplay.presentation.navigation

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The buttons of the menu bar, over a real navigation. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class TopLevelNavigationTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private lateinit var nav: NavHostController

    private fun show(start: String = HOME) {
        compose.setContent {
            nav = rememberNavController()
            NavHost(nav, startDestination = start) { for (page in listOf(HOME, LIBRARY, SEARCH, "album", "artist/{id}?name={name}")) composable(page) { } }
        }
        compose.waitForIdle()
    }

    private fun tap(tab: String) {
        compose.runOnUiThread { nav.navigateToTopLevelSafely(tab) }
        compose.waitForIdle()
    }

    private fun open(page: String) {
        compose.runOnUiThread { nav.navigate(page) }
        compose.waitForIdle()
    }

    private fun at() = nav.currentDestination?.route

    @Test
    fun `from an album its tab leads back to the page under it`() {
        show()
        for (tab in listOf(SEARCH, LIBRARY)) {
            tap(tab)
            open("album")
            tap(tab)
            assertEquals(tab, at())
            tap(HOME)
            assertEquals(HOME, at())
        }
        open("album")
        tap(HOME)
        assertEquals(HOME, at())
    }

    @Test
    fun `another tab, and back to where one was`() {
        show()
        tap(SEARCH)
        open("album")
        tap(LIBRARY)
        assertEquals(LIBRARY, at())
        tap(SEARCH)
        assertEquals("what was open there last", "album", at())
        tap(SEARCH)
        assertEquals(SEARCH, at())
        tap(HOME)
        tap(SEARCH)
        assertEquals("the album is closed", SEARCH, at())
    }

    /** The app can begin with any of the three. */
    @Test
    fun `with the library as the first page`() {
        show(LIBRARY)
        open("album")
        tap(LIBRARY)
        assertEquals(LIBRARY, at())
        tap(HOME)
        open("album")
        tap(LIBRARY)
        assertEquals(LIBRARY, at())
        tap(HOME)
        assertEquals("album", at())
        tap(HOME)
        assertEquals(HOME, at())
    }

    /** "Fans also like" on an artist's page leads to the next one, and back leads here again. */
    @Test
    fun `an artist opens over another artist, and a second tap opens nothing twice`() {
        fun go(route: String) {
            compose.runOnUiThread { nav.navigateSafely(route) }
            compose.waitForIdle()
        }
        fun artist() = nav.currentBackStackEntry?.arguments?.getString("id")
        fun back() {
            compose.runOnUiThread { nav.popBackStack() }
            compose.waitForIdle()
        }
        show()
        go("artist/1?name=One")
        val first = nav.currentBackStackEntry?.id
        go("artist/2?name=Two")
        go("artist/2?name=Two")
        assertEquals("2", artist())
        go("artist/3?name=Three")
        assertEquals("3", artist())
        back()
        assertEquals("2", artist())
        back()
        assertEquals("1", artist())
        assertEquals("the page that was there, with its place in the list", first, nav.currentBackStackEntry?.id)
        back()
        assertEquals(HOME, at())
    }

    /** The side menu: back to the page that lies under the others, and not one more of it. */
    @Test
    fun `home from an artist is the home that was there`() {
        show()
        val first = nav.currentBackStackEntry?.id
        compose.runOnUiThread { nav.navigateSafely("artist/1?name=One") }
        compose.waitForIdle()
        compose.runOnUiThread { nav.navigateSafely(HOME) { popUpTo(HOME) { inclusive = false } } }
        compose.waitForIdle()
        assertEquals(first, nav.currentBackStackEntry?.id)
        assertEquals(null, nav.previousBackStackEntry)
    }

    private companion object {
        val HOME = Screen.Home.route
        val LIBRARY = Screen.Library.route
        val SEARCH = Screen.Search.route
    }
}
