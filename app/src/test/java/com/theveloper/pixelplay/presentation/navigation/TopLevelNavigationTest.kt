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
            NavHost(nav, startDestination = start) { for (page in listOf(HOME, LIBRARY, SEARCH, "album")) composable(page) { } }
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

    private companion object {
        val HOME = Screen.Home.route
        val LIBRARY = Screen.Library.route
        val SEARCH = Screen.Search.route
    }
}
