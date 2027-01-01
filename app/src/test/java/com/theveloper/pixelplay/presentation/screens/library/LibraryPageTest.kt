package com.theveloper.pixelplay.presentation.screens.library

import android.app.Application
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.TouchInjectionScope
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import org.junit.After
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

/** What a finger can do on the library page, and that a long library composes only what changed. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class LibraryPageTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() = covers.install()

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    // ---- The slider

    @Test
    fun `a tap on a tab brings its list`() {
        val stage = show(LibraryPageStage())
        tab("Playlists").performClick()
        compose.waitForIdle()
        assertEquals(3, stage.pager.currentPage)
        tab("Playlists").assertIsSelected()
        compose.onNodeWithText("Liked Songs").assertIsDisplayed()
        tab("Songs").performClick()
        compose.waitForIdle()
        assertEquals(0, stage.pager.currentPage)
    }

    @Test
    fun `the pages follow the finger on the slider`() {
        val stage = show(LibraryPageStage())
        slider {
            down(Offset(75.dp.toPx(), centerY))
            moveBy(Offset(viewConfiguration.touchSlop, 0f))
        }
        for (step in 1..18) {
            slider { moveBy(Offset(8.dp.toPx(), 0f)) }
            compose.waitForIdle()
            assertEquals("step $step", step * 8f / 48f, stage.slide.position, 0.02f)
        }
        slider { up() }
        compose.waitForIdle()
        assertEquals(3f, stage.slide.position, 0f)
    }

    @Test
    fun `it stays where the finger holds it`() {
        val stage = show(LibraryPageStage())
        compose.mainClock.autoAdvance = false
        slider {
            down(Offset(75.dp.toPx(), centerY))
            moveBy(Offset(viewConfiguration.touchSlop, 0f))
            repeat(8) { moveBy(Offset(3.dp.toPx(), 0f)) }
        }
        repeat(6) { compose.mainClock.advanceTimeBy(100) }
        assertEquals(0.5f, stage.slide.position, 0.02f)
        slider { up() }
    }

    @Test
    fun `let go between two tabs, it goes to the nearer one`() {
        val stage = show(LibraryPageStage(startTab = 2))
        fun dragBy(dp: Float) {
            slider {
                down(Offset((16 + 4 + 48 * stage.pager.currentPage + 55).dp.toPx(), centerY))
                moveBy(Offset(viewConfiguration.touchSlop * if (dp < 0) -1 else 1, 0f))
                repeat(10) { moveBy(Offset(dp.dp.toPx() / 10f, 0f), 40) }
                // Held for a moment: this is no fling.
                repeat(4) { moveBy(Offset.Zero, 60) }
                up()
            }
            compose.waitForIdle()
        }
        dragBy(20f)
        assertEquals(2, stage.pager.currentPage)
        dragBy(-30f)
        assertEquals(1, stage.pager.currentPage)
        // Further than there are tabs.
        dragBy(500f)
        assertEquals(5, stage.pager.currentPage)
        dragBy(-900f)
        assertEquals(0, stage.pager.currentPage)
    }

    @Test
    fun `a swipe on the lists takes the pill along`() {
        val stage = show(LibraryPageStage())
        compose.onNodeWithTag("library").performTouchInput { swipeLeft(startX = 340.dp.toPx(), endX = 40.dp.toPx()) }
        compose.waitForIdle()
        assertEquals(1, stage.pager.currentPage)
        assertEquals(1f, stage.slide.goal, 0f)
        tab("Albums").assertIsSelected()
        // Also when a tap came before it, whose way the pill would else still remember.
        tab("Liked").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("library").performTouchInput { swipeRight(startX = 40.dp.toPx(), endX = 340.dp.toPx()) }
        compose.waitForIdle()
        assertEquals(3, stage.pager.currentPage)
        assertEquals(3f, stage.slide.goal, 0f)
    }

    @Test
    fun `a second tap on the way is the one that counts`() {
        val stage = show(LibraryPageStage())
        compose.mainClock.autoAdvance = false
        tab("Liked").performClick()
        compose.mainClock.advanceTimeBy(120)
        slider { click(Offset(40.dp.toPx(), centerY)) }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        assertEquals(0f, stage.slide.position, 0f)
        assertEquals(0f, stage.slide.goal, 0f)
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xhdpi")
    fun `mirrored, the finger pulls the other way`() {
        val stage = show(LibraryPageStage())
        tab("Albums").performClick()
        compose.waitForIdle()
        assertEquals(1, stage.pager.currentPage)
        slider {
            down(Offset((390 - 16 - 4 - 48 - 55).dp.toPx(), centerY))
            moveBy(Offset(-viewConfiguration.touchSlop, 0f))
            repeat(12) { moveBy(Offset(-4.dp.toPx(), 0f), 40) }
            repeat(4) { moveBy(Offset.Zero, 60) }
            up()
        }
        compose.waitForIdle()
        assertEquals(2, stage.pager.currentPage)
    }

    @Test
    fun `the pill goes along when the tabs get another order`() {
        val stage = show(LibraryPageStage())
        tab("Albums").performClick()
        compose.waitForIdle()
        assertEquals(1f, stage.slide.goal, 0f)
        stage.tabs = listOf(LibraryTabId.SONGS, LibraryTabId.ARTISTS, LibraryTabId.PLAYLISTS, LibraryTabId.ALBUMS, LibraryTabId.LIKED, LibraryTabId.FOLDERS)
        compose.waitForIdle()
        tab("Albums").assertIsSelected()
        assertEquals(3, stage.pager.currentPage)
        assertEquals(3f, stage.slide.goal, 0f)
        // Also after a finger has let go of the slider.
        slider {
            down(Offset((16 + 4 + 48 * 3 + 55).dp.toPx(), centerY))
            moveBy(Offset(viewConfiguration.touchSlop, 0f))
            repeat(10) { moveBy(Offset(4.8f.dp.toPx(), 0f), 40) }
            repeat(4) { moveBy(Offset.Zero, 60) }
            up()
        }
        compose.waitForIdle()
        tab("Liked").assertIsSelected()
        stage.tabs = AllTabs.reversed()
        compose.waitForIdle()
        tab("Liked").assertIsSelected()
        assertEquals(1, stage.pager.currentPage)
        assertEquals(1f, stage.slide.goal, 0f)
        // The tab that is shown is hidden: another one takes its place, and the pill is on it.
        stage.tabs = AllTabs - LibraryTabId.LIKED
        compose.waitForIdle()
        assertEquals(stage.pager.currentPage.toFloat(), stage.slide.goal, 0f)
        assertEquals(stage.slide.position, stage.slide.goal, 0f)
    }

    @Test
    fun `without animations the page is simply there`() {
        val stage = show(LibraryPageStage().apply { reduceMotion = true })
        compose.mainClock.autoAdvance = false
        tab("Artists").performClick()
        compose.mainClock.advanceTimeBy(48)
        assertEquals(2f, stage.slide.position, 0f)
    }

    @Test
    fun `the tabs are the user's, and big enough`() {
        val mine = listOf(LibraryTabId.PLAYLISTS, LibraryTabId.SONGS, LibraryTabId.LIKED)
        val stage = show(LibraryPageStage(mine))
        for (name in listOf("Playlists", "Songs", "Liked")) tab(name).assertIsDisplayed().assertHeightIsAtLeast(44.dp).assertWidthIsAtLeast(48.dp)
        compose.onNode(hasContentDescription("Albums") and hasClickAction()).assertDoesNotExist()
        tab("Liked").performClick()
        compose.waitForIdle()
        assertEquals(2, stage.pager.currentPage)
        tab("Songs").performTouchInput { longClick() }
        assertEquals(listOf("arrange"), stage.done)
    }

    @Test
    fun `one tab alone is no reason to fail`() {
        val stage = show(LibraryPageStage(listOf(LibraryTabId.SONGS)))
        tab("Songs").performClick()
        slider {
            down(center)
            repeat(10) { moveBy(Offset(9.dp.toPx(), 0f)) }
            up()
        }
        compose.waitForIdle()
        assertEquals(0, stage.pager.currentPage)
        compose.onNodeWithText("Espresso").assertIsDisplayed()
    }

    @Test
    fun `the compact way goes round in a circle and opens the sheet`() {
        val stage = show(LibraryPageStage().apply { compact = true })
        compose.onNodeWithContentDescription("Library tabs").assertIsBigEnough().performClick()
        assertEquals(listOf("tabs"), stage.done)
        compose.onNodeWithTag("library").performTouchInput { swipeRight(startX = 40.dp.toPx(), endX = 340.dp.toPx()) }
        compose.waitForIdle()
        assertEquals("Folders", compose.onNodeWithContentDescription("Library tabs").state())
    }

    // ---- The head and the line

    @Test
    fun `the buttons at the top`() = everyButtonWorks()

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-xhdpi")
    fun `the buttons at the top, on a small phone on its side`() = everyButtonWorks()

    @Test
    @Config(qualifiers = "w320dp-h640dp-xhdpi", fontScale = 1.5f)
    fun `the buttons at the top, on a narrow phone with large text`() = everyButtonWorks()

    /** Half of a phone's screen is as low as a phone on its side, but not as wide. */
    @Test
    @Config(qualifiers = "w411dp-h450dp-xhdpi")
    fun `on half of a screen the tabs keep their size`() {
        everyButtonWorks()
        for (name in listOf("Albums", "Artists", "Playlists", "Liked", "Folders")) tab(name).assertIsDisplayed().assertWidthIsAtLeast(44.dp)
        tab("Songs").assertWidthIsAtLeast(100.dp)
        row("BIRDS OF A FEATHER").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "de-w360dp-h400dp-xhdpi")
    fun `on half of a small screen, in German`() {
        show(LibraryPageStage(AllTabs - LibraryTabId.FOLDERS))
        for (name in listOf("Alben", "Playlists")) tab(name).assertIsDisplayed().assertWidthIsAtLeast(44.dp)
    }

    private fun everyButtonWorks() {
        val stage = show(LibraryPageStage())
        for ((name, asked) in listOf("Settings" to "settings", "Play" to "play SONGS", "Shuffle Play" to "shuffle SONGS")) {
            compose.onNodeWithContentDescription(name).assertIsDisplayed().assertIsBigEnough().performClick()
            assertEquals(asked, stage.done.last())
        }
        for ((item, asked) in listOf("New playlist" to "new playlist", "Import playlist" to "import", "Reorder tabs" to "arrange")) {
            compose.onNodeWithContentDescription("Add").assertIsBigEnough().performClick()
            compose.onNodeWithText(item).performClick()
            compose.waitForIdle()
            assertEquals(asked, stage.done.last())
        }
        compose.onNodeWithText("Recently added").performClick()
        assertEquals("options", stage.done.last())
    }

    @Test
    fun `the line says how long the list is, and leaves with an empty one`() {
        val stage = show(LibraryPageStage().apply { counts = emptyMap() })
        compose.onNodeWithText("28 songs").assertIsDisplayed()
        stage.songs = ApprovedSongs.take(1)
        compose.waitForIdle()
        compose.onNodeWithText("1 song").assertIsDisplayed()
        stage.songs = emptyList()
        compose.waitForIdle()
        compose.onNodeWithText("Recently added").assertDoesNotExist()
        compose.onNodeWithContentDescription("Play").assertDoesNotExist()
        compose.onNodeWithText("No songs yet").assertIsDisplayed()
        compose.onNodeWithText("Connect Spotify").performClick()
        assertEquals(listOf("connect"), stage.done)
    }

    @Test
    fun `tiles or a list, for each tab by itself`() {
        val stage = show(LibraryPageStage(startTab = 1))
        view("Grid").assertIsSelected()
        view("List").performClick()
        compose.onNodeWithText("SZA · 12 songs").assertIsDisplayed()
        tab("Artists").performClick()
        compose.waitForIdle()
        view("Grid").assertIsSelected()
        view("List").performClick()
        tab("Playlists").performClick()
        compose.waitForIdle()
        view("List").performClick()
        compose.onNodeWithText("Sunday").performClick()
        view("Grid").performClick()
        compose.onNodeWithText("Sunday").performClick()
        assertEquals(listOf("ALBUMS list", "ARTISTS list", "PLAYLISTS list", "open Sunday", "PLAYLISTS tiles", "open Sunday"), stage.done)
    }

    @Test
    fun `Cover Flow is neither of them`() {
        val stage = show(LibraryPageStage(startTab = 1).apply { albumsAsList = null })
        assertEquals(false, view("Grid").fetchSemanticsNode().config[SemanticsProperties.Selected])
        view("Grid").performClick()
        assertEquals(listOf("ALBUMS tiles"), stage.done)
        compose.onNodeWithText("SOS").assertIsDisplayed()
    }

    // ---- The lists

    @Test
    fun `a song plays, has its menu, and is chosen by holding it`() {
        val stage = show(LibraryPageStage())
        row("Espresso").performClick()
        compose.onNodeWithContentDescription("More options for Espresso").assertIsBigEnough().performClick()
        assertEquals(listOf("play l-f1", "menu l-f1"), stage.done)
        row("Espresso").performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("1 selected").assertIsDisplayed()
        // From now on a tap chooses.
        row("DtMF").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        assertEquals(listOf("l-f1", "l-f4"), stage.chosenSongs)
        assertEquals(true, row("DtMF").fetchSemanticsNode().config[SemanticsProperties.Selected])
        for ((name, asked) in listOf("Select All" to "all", "More options" to "more", "Cancel" to "stop")) {
            compose.onNodeWithContentDescription(name).assertIsBigEnough().performClick()
            assertEquals(asked, stage.done.last())
        }
        compose.waitForIdle()
        compose.onNodeWithText("Library").assertIsDisplayed()
    }

    @Test
    fun `the playing song says so`() {
        show(LibraryPageStage().apply { playing = PlaybackRowState("l-n2", false) })
        assertEquals("Now playing", row("Delilah").state())
        assertEquals(null, row("Espresso").state())
    }

    /** With sound the bars never stand still, and a test would wait for them for ever. */
    @Test
    fun `the bars move only while their page is seen`() {
        val stage = show(LibraryPageStage(startTab = 1).apply { playing = PlaybackRowState("l-n2", true) })
        // The songs wait beside the albums, with their bars at rest: else this line would not be reached.
        compose.waitForIdle()
        compose.mainClock.autoAdvance = false
        tab("Songs").performClick()
        compose.mainClock.advanceTimeBy(1_500)
        fun picture(): List<Int> = row("Delilah").captureToImage().toPixelMap().let { map ->
            // Where the bars are, left of the three dots.
            (map.width - 100.dp.px() until map.width - 60.dp.px()).flatMap { x -> (0 until map.height).map { y -> map[x, y].toArgb() } }
        }
        fun moves(): Boolean {
            val before = picture()
            compose.mainClock.advanceTimeBy(500)
            return before != picture()
        }
        assertTrue("Seen, they move", moves())
        // The open player covers the page.
        stage.seen = false
        compose.mainClock.advanceTimeBy(100)
        assertFalse("Covered, they do not", moves())
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
    }

    private fun androidx.compose.ui.unit.Dp.px() = with(compose.density) { roundToPx() }

    @Test
    fun `albums and artists open, and albums are chosen in their order`() {
        val stage = show(LibraryPageStage(startTab = 1))
        compose.onNodeWithText("SOS").performClick()
        compose.onNodeWithText("Blonde").performTouchInput { longClick() }
        compose.onNodeWithText("SOS").performClick()
        compose.waitForIdle()
        assertEquals(listOf(3L, 1L), stage.chosenAlbums)
        compose.onNodeWithText("2 selected").assertIsDisplayed()
        stage.actions.onStopChoosing()
        tab("Artists").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Dua Lipa").performClick()
        assertEquals(listOf("open SOS", "stop", "open Dua Lipa"), stage.done)
    }

    @Test
    fun `the liked songs among the playlists lead to their tab`() {
        val stage = show(LibraryPageStage(startTab = 3))
        compose.onNodeWithText("Liked Songs").performClick()
        compose.waitForIdle()
        assertEquals(LibraryTabId.LIKED, stage.tabs[stage.pager.currentPage])
        tab("Liked").assertIsSelected()
    }

    @Test
    fun `a playlist that comes back has its picture at once`() {
        show(LibraryPageStage(startTab = 3))
        assertEquals(cover("l-m1"), PlaylistFaces.of("p1")?.uri)
        assertEquals("One without songs has none to read", null, PlaylistFaces.of("p6"))
    }

    @Test
    fun `while its songs are read a playlist shows what it showed last`() {
        PlaylistFaces.put("p1", PlaylistFace(cover("l-f3")))
        // The database never answers.
        val stage = show(LibraryPageStage(startTab = 3).apply { songsOf = { flow { awaitCancellation() } } })
        compose.onNodeWithText("Sunday").performClick()
        assertEquals(cover("l-f3"), stage.openedPicture)
        stage.playlistsAsList = true
        compose.waitForIdle()
        stage.openedPicture = null
        compose.onNodeWithText("Sunday").performClick()
        assertEquals(cover("l-f3"), stage.openedPicture)
    }

    @Test
    fun `the first liked song brings their tile into sight`() {
        val stage = show(LibraryPageStage(startTab = 3).apply { liked = emptyList() })
        compose.onNodeWithText("Liked Songs").assertDoesNotExist()
        stage.liked = ApprovedSongs.take(1)
        compose.waitForIdle()
        compose.onNodeWithText("Liked Songs").assertIsDisplayed()
        stage.liked = emptyList()
        stage.playlistsAsList = true
        compose.waitForIdle()
        stage.liked = ApprovedSongs.take(1)
        compose.waitForIdle()
        compose.onNodeWithText("Liked Songs").assertIsDisplayed()
    }

    @Test
    fun `playlists are put in order by their handles, and without a finger`() {
        val stage = show(LibraryPageStage(startTab = 3).apply { playlistsAsList = true })
        // Sunday by its handle, two rows down.
        compose.onNodeWithTag("library").performTouchInput {
            down(Offset(346.dp.toPx(), (254 + 66 + 32).dp.toPx()))
            repeat(26) { moveBy(Offset(0f, 5.dp.toPx())) }
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf("order p2 p3 p1 p4 p5 p6 p7 p8"), stage.done)
        val up = compose.onNode(hasText("Quiet Ones") and hasClickAction()).fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Move up" }
        compose.runOnIdle { up.action() }
        compose.waitForIdle()
        assertEquals("order p2 p3 p4 p1 p5 p6 p7 p8", stage.done.last())
        // The first one has nowhere to go.
        val first = compose.onNode(hasText("Summer 26") and hasClickAction()).fetchSemanticsNode().config[SemanticsActions.CustomActions].first { it.label == "Move up" }
        compose.runOnIdle { assertEquals(false, first.action()) }
        assertEquals(2, stage.done.size)
    }

    @Test
    fun `another order begins at the top`() {
        val stage = show(LibraryPageStage().apply { songs = many })
        list().performScrollToIndex(900)
        compose.onNodeWithText("Song number 900").assertIsDisplayed()
        stage.order = SortOption.SongTitleAZ
        stage.songs = many.reversed()
        compose.waitForIdle()
        compose.onNodeWithText("Song number 1999").assertIsDisplayed()
    }

    @Test
    fun `it goes to the row that is looked for`() {
        val stage = show(LibraryPageStage().apply { songs = many })
        compose.runOnIdle { stage.wanted.tryEmit(1500) }
        compose.waitForIdle()
        compose.onNodeWithText("Song number 1500").assertIsDisplayed()
    }

    @Test
    fun `folders open and close`() {
        val stage = show(LibraryPageStage(startTab = 5))
        compose.onNodeWithText("Music").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Jazz").assertIsDisplayed()
        compose.onNodeWithText("7 songs").assertIsDisplayed()
        row("Espresso").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Download").assertIsDisplayed()
        assertEquals(listOf("play l-f1"), stage.done)
    }

    @Test
    fun `what cannot be read says so and tries again`() {
        val stage = show(LibraryPageStage().apply { fails = true; counts = emptyMap() })
        compose.onNodeWithText("Error loading songs").assertIsDisplayed()
        compose.onNodeWithContentDescription("Play").assertIsNotEnabled()
        stage.fails = false
        // The albums next door have the same trouble.
        compose.onAllNodes(hasText("Retry")).onFirst().performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Espresso").assertIsDisplayed()
    }

    // ---- Long libraries

    @Test
    fun `a long library is read page by page`() {
        val stage = show(LibraryPageStage().apply { songs = many })
        assertTrue("${stage.read}", stage.read.getValue("SONGS") <= 200)
        // Neighbours are read ahead, the tabs behind them are not.
        assertEquals(setOf("SONGS", "ALBUMS"), stage.read.keys)
        list().performScrollToIndex(1000)
        compose.waitForIdle()
        assertTrue("${stage.read}", stage.read.getValue("SONGS") <= 700)
    }

    @Test
    fun `with another song only its row and the one before are composed`() {
        val stage = show(LibraryPageStage().apply { songs = many; playing = PlaybackRowState("m2", false) })
        val runs = count {
            stage.playing = PlaybackRowState("m4", false)
            compose.waitForIdle()
        }
        assertTrue("$runs", runs.of("ListSongRow") in 1..2)
        assertTrue("$runs", runs.of("PageRow") <= 2)
        val none = count {
            stage.playing = PlaybackRowState("m1999", false)
            compose.waitForIdle()
        }
        assertTrue("$none", none.of("ListSongRow") <= 1)
    }

    @Test
    fun `a finger on the slider composes no rows`() {
        val stage = show(LibraryPageStage().apply { songs = many })
        slider {
            down(Offset(75.dp.toPx(), centerY))
            moveBy(Offset(viewConfiguration.touchSlop, 0f))
        }
        compose.waitForIdle()
        val runs = count {
            repeat(10) {
                slider { moveBy(Offset(2.dp.toPx(), 0f)) }
                compose.waitForIdle()
            }
        }
        assertTrue(stage.slide.position in 0.3f..0.49f)
        assertEquals("$runs", 0, runs.of("ListSongRow"))
        assertEquals("$runs", 0, runs.of("PageRow"))
        assertEquals("$runs", 0, runs.of("TabSlider"))
        assertEquals("$runs", 0, runs.of("LibraryHeader"))
        slider { up() }
    }

    @Test
    fun `other colours compose no rows`() {
        val stage = show(LibraryPageStage().apply { songs = many })
        val runs = count {
            stage.newestCover = cover("l-g1")
            compose.waitForIdle()
        }
        assertTrue("$runs", runs.of("ListSongRow") + runs.of("PageRow") + runs.of("PageSongRow") == 0)
    }

    @Test
    fun `choosing one more composes that row`() {
        val stage = show(LibraryPageStage().apply { songs = many; chosenSongs = listOf("m1") })
        val runs = count {
            stage.chosenSongs = listOf("m1", "m3")
            compose.waitForIdle()
        }
        assertTrue("$runs", runs.of("PageRow") <= 2)
    }

    private val many = List(2_000) { queueSong("m$it", "Song number $it", "Artist $it") }

    /** How often each of the app's composables ran in [action], by name. */
    @OptIn(InternalComposeTracingApi::class)
    private fun count(action: () -> Unit): Map<String, Int> {
        val runs = mutableMapOf<String, Int>()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (info.startsWith("com.theveloper")) runs.merge(info.substringBefore(" (").substringAfterLast('.'), 1, Int::plus)
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        action()
        Composer.setTracer(null)
        return runs
    }

    private fun Map<String, Int>.of(name: String) = this[name] ?: 0

    private fun tab(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction() and isSelectable())
    private fun view(name: String) = compose.onNode(hasContentDescription(name) and isSelectable())
    private fun row(title: String) = compose.onNode(hasText(title) and hasClickAction())
    private fun list() = compose.onAllNodes(hasScrollToIndexAction() and !isPager).onFirst()
    private val isPager = SemanticsMatcher("is the pager") { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null }

    private fun SemanticsNodeInteraction.state() = fetchSemanticsNode().config.getOrNull(SemanticsProperties.StateDescription)
    private fun SemanticsNodeInteraction.assertIsBigEnough() = assertHeightIsAtLeast(48.dp).assertWidthIsAtLeast(48.dp)

    /** A touch on the row of the slider, whose middle is 148 below the top of the page. */
    private fun slider(touch: SliderTouch.() -> Unit) = compose.onNodeWithTag("library").performTouchInput { SliderTouch(this).touch() }

    private class SliderTouch(private val scope: TouchInjectionScope) : TouchInjectionScope by scope {
        override val centerY: Float get() = 148.dp.toPx()
        override val center: Offset get() = Offset(scope.centerX, centerY)
    }

    private fun show(stage: LibraryPageStage): LibraryPageStage {
        // Without the stand-ins for mini player and menu bar.
        stage.bars = 150.dp
        compose.setContent { stage.Page(true, covers) }
        compose.waitForIdle()
        return stage
    }
}
