package com.theveloper.pixelplay.presentation.screens.home

import android.app.Application
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.viewmodel.HomeShelfUi
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every touch on Home asks for what it is meant for, nothing jumps, and only what changed is composed. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class HomePageTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()

    @Before
    fun paintCovers() = covers.install()

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    // ---- The mix

    @Test
    fun `the top of the page`() {
        val stage = show()
        button("Listen Party").assertIsBigEnough().performClick()
        button("Account and settings").assertIsBigEnough().performClick()
        compose.onNodeWithText("Good evening").assertIsDisplayed()
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        button("Shuffle").performClick()
        button("Remix this mix").performClick()
        assertEquals(listOf(HomeAsk.Party, HomeAsk.Settings, HomeAsk.PlayMix, HomeAsk.ShuffleMix, HomeAsk.NewMix), stage.asked)
    }

    @Test
    fun `picture, name and line lead to the mix, and are one thing for TalkBack`() {
        val stage = show()
        val mix = compose.onNode(hasContentDescription("Your Mix, SZA, Tame Impala, Frank Ocean and more") and isHeading() and hasClickAction())
        mix.assertIsDisplayed().performClick()
        // Also in the middle of the picture, and on the name.
        for (y in listOf(200, 325)) compose.onNodeWithTag("home").performTouchInput { click(androidx.compose.ui.geometry.Offset(centerX, y.dp.toPx())) }
        assertEquals(List(3) { HomeAsk.OpenMix }, stage.asked)
        compose.onAllNodes(hasText("Your Mix")).fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test
    fun `without music it offers a sign-in in the same places`() {
        val stage = show(EmptyHome)
        compose.onNodeWithText("Connect Spotify and your mix will appear here.").assertIsDisplayed()
        compose.onNode(hasText("Connect Spotify") and hasClickAction()).performClick()
        button("Refresh").performClick()
        assertEquals(listOf(HomeAsk.Connect, HomeAsk.LookAgain), stage.asked)
        // Nothing was played: no empty part about it. Friends and the party are there for everyone.
        heading("Jump back in").assertDoesNotExist()
        heading("Friends").assertExists()
        compose.onNode(hasText("Start a Listen Party") and hasClickAction()).performClick()
        assertEquals(HomeAsk.Party, stage.asked.last())
    }

    @Test
    fun `nothing jumps when the music arrives`() {
        val stage = show(HomeContent("Good evening", null, HomeMix("Your Mix")))
        // Most of it is read at once, and then nothing flashes.
        heading("Jump back in").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(300)
        compose.onNode(hasText("Play") and hasClickAction()).assertIsNotEnabled()
        fun places() = listOf(bounds(hasText("Your Mix") or hasContentDescription("Your Mix", substring = true)).bottom, bounds(heading2("Jump back in")).top)
        val before = places()
        val play = bounds(hasText("Play") and hasClickAction())
        stage.content = EmptyHome.copy(places = null)
        compose.waitForIdle()
        assertEquals(before[1], bounds(heading2("Jump back in")).top, 0.5f)
        val connect = bounds(hasText("Connect Spotify") and hasClickAction())
        assertEquals(play.top, connect.top, 0.5f)
        assertEquals(play.left, connect.left, 0.5f)
        assertEquals(play.height, connect.height, 0.5f)
        stage.content = ApprovedHome
        compose.waitForIdle()
        assertEquals(play, bounds(hasText("Play") and hasClickAction()))
        assertEquals(before[1], bounds(heading2("Jump back in")).top, 0.5f)
        // The first tile stands where its empty place was.
        compose.onNodeWithText("SOS").assertIsDisplayed()
    }

    // ---- The parts

    @Test
    fun `jump back in`() {
        val stage = show()
        button("See all: Jump back in").assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp).performClick()
        compose.onNodeWithText("Blonde").performClick()
        assertEquals(listOf(HomeAsk.AllPlays, HomeAsk.OpenPlace("l-g3")), stage.asked)
        stage.content = ApprovedHome.copy(hasPlays = false)
        compose.waitForIdle()
        button("See all: Jump back in").assertDoesNotExist()
    }

    @Test
    fun `made for you shows four, and all of them when asked`() {
        val stage = show()
        to(hasText("Night Drive"))
        mixTile("Night Drive").performClick()
        assertEquals(HomeAsk.OpenTile(ApprovedHome.mixes[2]), stage.asked.single())
        mixTile("On Repeat").assertDoesNotExist()
        to(hasContentDescription("See all: Made for you"))
        button("See all: Made for you").performClick()
        to(hasText("On Repeat"))
        mixTile("On Repeat").performClick()
        assertEquals(HomeAsk.OpenTile(ApprovedHome.mixes[5]), stage.asked.last())
        to(hasContentDescription("Show less: Made for you"))
        button("Show less: Made for you").performClick()
        compose.waitForIdle()
        mixTile("On Repeat").assertDoesNotExist()
        // No more than what is shown: no arrow.
        stage.content = ApprovedHome.copy(mixes = ApprovedHome.mixes.take(4).toImmutableList())
        compose.waitForIdle()
        button("See all: Made for you").assertDoesNotExist()
    }

    @Test
    fun `friends`() {
        val stage = show()
        to(hasText("Start a Listen Party"))
        button("See all: Friends").performClick()
        val mia = ApprovedHome.friends.rows[0]
        val friend = compose.onNode(hasContentDescription("Mia is listening to Espresso · Somebody"))
        friend.performClick()
        compose.onNode(hasContentDescription("Noah listened to DtMF · Somebody, 2", substring = true)).assertExists()
        assertEquals(listOf(HomeAsk.AllFriends, HomeAsk.PlayFriend(mia)), stage.asked)
        friend.performTouchInput { longClick() }
        compose.waitForIdle()
        compose.onNodeWithText("Open in Spotify").performClick()
        compose.waitForIdle()
        assertEquals(HomeAsk.FriendInSpotify(mia), stage.asked.last())
        compose.onNodeWithText("Start a Listen Party").performClick()
        assertEquals(HomeAsk.Party, stage.asked.last())
        sideways("Ava listened to").performScrollToNode(hasContentDescription("Invite, race your week"))
        button("Invite, race your week").performClick()
        assertEquals(HomeAsk.Invite, stage.asked.last())
    }

    @Test
    fun `new for you, and what else is new`() {
        val stage = show()
        to(hasText("Anxiety"))
        compose.onAllNodes(hasText("Anxiety") and hasClickAction()).onFirst().performClick()
        assertEquals(HomeAsk.PlaySong(ApprovedHome.fresh!!, FreshSongs[0]), stage.asked.last())
        button("See all: New for you").performClick()
        to(hasText("First Listen"))
        mixTile("First Listen").performClick()
        assertEquals("first", (stage.asked.last() as HomeAsk.OpenTile).tile.key)
    }

    @Test
    fun `a shelf counts as seen after a second on the screen, and not before`() {
        val stage = show()
        fun seen() = stage.asked.filterIsInstance<HomeAsk.Saw>().map { it.shelf }
        // It may be composed ahead, but nobody has seen it.
        assertEquals(emptyList<String>(), seen())
        to(hasText("Anxiety"))
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        assertEquals(listOf("new_from_loved"), seen().distinct())
    }

    // ---- The quiet list

    @Test
    fun `everything else is in the quiet list`() {
        val stage = show()
        for ((title, asked) in listOf(
            "Active jobs" to HomeAsk.Jobs,
            "Blinding Lights" to HomeAsk.Pick,
            "Endless Listening" to HomeAsk.Endless,
            "This week's race" to HomeAsk.AllFriends,
            "Can't find the vibe? Ask Taizo" to HomeAsk.Assistant,
            "Listening stats" to HomeAsk.Stats,
            "Spatial" to HomeAsk.Spatial,
            "Shuffle all" to HomeAsk.ShuffleAll,
            "Make your mixes smarter" to HomeAsk.ImportHistory,
            "What's new" to HomeAsk.WhatsNew,
            "About the beta" to HomeAsk.AboutBeta,
        )) {
            to(hasText(title) and hasClickAction())
            compose.onNode(hasText(title) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
            assertEquals(title, asked, stage.asked.last())
        }
        button("Not now").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(HomeAsk.NoHistory, stage.asked.last())
        to(hasText("Endless Listening"))
        compose.onNode(hasText("Endless Listening")).performTouchInput { longClick() }
        assertEquals(HomeAsk.EndlessExplained, stage.asked.last())
        compose.onNodeWithText("Place 2 of 3 · 4 h 12 min").assertExists()
        to(hasText("Listening stats"))
        compose.onNodeWithText("212 plays this week and counting.").assertExists()
        compose.onNodeWithText("7 h 32 min · Avg per day: 1 h 04 min").assertExists()
        compose.onNodeWithText("Top track: Kill Bill, SZA • 14 plays").assertExists()
    }

    @Test
    fun `shelves, stations and new songs open under their row`() {
        val stage = show()
        val shelf = ApprovedHome.more.shelves[0]
        to(hasText(shelf.title))
        button("Play, ${shelf.title}").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(HomeAsk.PlaySong(shelf, shelf.songs[0]), stage.asked.last())
        open(shelf.title)
        compose.onAllNodes(hasText("Fans of SZA play this")).onFirst().assertExists()
        // Once more, and it is closed.
        open(shelf.title)
        compose.onNodeWithText("Fans of SZA play this").assertDoesNotExist()
        open("Stations for you")
        to(hasText("Neo Soul"))
        compose.onNode(hasText("Neo Soul") and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        assertEquals("Neo Soul", (stage.asked.last() as HomeAsk.Station).card.name)
        open("Just added")
        to(hasText("Anxiety") and hasClickAction() and !hasText("Just added"))
    }

    @Test
    fun `what the app is doing, and what it can look for anew`() {
        val stage = show(ApprovedHome.copy(more = HomeMore(known = 3, toKnow = 8, looksAgain = false)))
        to(hasText("Getting to know your music · 3 of 8"))
        to(hasText("Look for new picks"))
        compose.onNodeWithText("Look for new picks").performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(HomeAsk.NewPicks, stage.asked.last())
        for (gone in listOf("Active jobs", "Make your mixes smarter", "Just added")) compose.onNode(hasText(gone)).assertDoesNotExist()
    }

    @Test
    fun `a thin library is asked for three artists, above everything else`() {
        val stage = show(ApprovedHome.copy(wantsArtists = true))
        compose.onNode(hasText("Pick three artists you love") and hasClickAction()).assertIsDisplayed().performClick()
        assertEquals(HomeAsk.PickArtists, stage.asked.last())
        assertTrue(bounds(hasText("Pick three artists you love")).bottom < bounds(heading2("Jump back in")).top)
    }

    // ---- What is composed

    @Test
    fun `opening Home composes each part once, and the end of the page not at all`() {
        val stage = HomeStage(covers).apply { bars = 150.dp }
        val runs = count {
            compose.setContent { stage.Page(true) }
            compose.waitForIdle()
        }
        println("Home opened: $runs")
        assertEquals("$runs", 1, runs.of("HomePage"))
        for (part in listOf("HomeHead", "Places")) assertTrue("$part in $runs", runs.of(part) in 1..2)
        assertTrue("$runs", runs.of("SmallTile") <= 6)
        assertEquals("$runs", 0, runs.of("Plain"))
        assertEquals("$runs", 0, runs.of("Covered"))
    }

    @Test
    fun `scrolling composes only what comes into sight`() {
        show()
        // To the end and back: everything was there once.
        to(hasText("About the beta"))
        to(hasContentDescription("Listen Party"))
        compose.waitForIdle()
        val runs = count { repeat(8) { scrollBy(6f) } }
        assertEquals("$runs", 0, runs.of("HomePage") + runs.of("HomeHead") + runs.of("SmallTile") + runs.of("PartHead") + runs.of("BigButton"))
    }

    @Test
    fun `another song, a job or a friend composes no other part`() {
        val stage = show()
        fun of(change: HomeContent.() -> HomeContent) = count {
            stage.content = stage.content.change()
            compose.waitForIdle()
        }
        val quiet = listOf("HomeHead", "Places", "SmallTile", "MixRow", "PictureTile", "PageButton", "PlayButtons")
        val song = of { copy(playing = "l-n1") }
        val job = of { copy(more = more.copy(jobs = 1)) }
        val friend = of { copy(friends = friends.copy(rows = friends.rows.map { it.copy(title = "Another one") }.toImmutableList())) }
        for (runs in listOf(song, job, friend)) for (name in quiet) assertEquals("$name in $runs", 0, runs.of(name))
        val mixing = of { copy(mix = mix.copy(mixing = true)) }
        for (name in quiet.drop(1).take(4)) assertEquals("$name in $mixing", 0, mixing.of(name))
    }

    @Test
    fun `other colours compose no tiles`() {
        val stage = show()
        val runs = count {
            stage.content = ApprovedHome.copy(mix = ApprovedHome.mix.copy(coverUri = cover("l-g1")))
            compose.waitForIdle()
        }
        assertEquals("$runs", 0, runs.of("SmallTile") + runs.of("PictureTile") + runs.of("PartHead") + runs.of("SongCard"))
    }

    // ----

    private fun show(content: HomeContent = ApprovedHome): HomeStage {
        // The colours of the mixes are there already. Made in the background they came, on a slow machine, in the middle
        // of a count.
        for (mix in content.mixes) mix.coverUri?.let { covers.schemes(queueSong(it.substringAfterLast('/'))) }
        // Without the stand-ins for mini player and menu bar.
        val stage = HomeStage(covers).apply {
            bars = 150.dp
            this.content = content
        }
        compose.setContent { stage.Page(true) }
        settle()
        return stage
    }

    /** Pictures arrive from other threads, on a slow machine even after the page is idle. Counting starts when nothing has moved for a while. */
    private fun settle() {
        compose.waitForIdle()
        var calm = 0
        val latest = System.currentTimeMillis() + 5_000
        while (calm < 5 && System.currentTimeMillis() < latest) {
            val runs = count {
                Thread.sleep(20)
                compose.waitForIdle()
            }
            calm = if (runs.isEmpty()) calm + 1 else 0
        }
    }

    private fun open(title: String) {
        to(hasText(title) and hasClickAction())
        compose.onNode(hasText(title) and hasClickAction()).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private val isSideways = SemanticsMatcher("goes sideways") { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null }
    private fun page() = compose.onNode(hasScrollToIndexAction() and !isSideways)
    private fun sideways(with: String) = compose.onNode(isSideways and androidx.compose.ui.test.hasAnyChild(hasContentDescription(with, substring = true)))
    private fun to(what: SemanticsMatcher) {
        page().performScrollToNode(androidx.compose.ui.test.hasAnyDescendant(what) or what)
        compose.waitForIdle()
    }

    private fun scrollBy(dp: Float) {
        val px = with(compose.density) { dp.dp.toPx() }
        page().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        compose.waitForIdle()
    }

    private fun button(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())
    private fun heading2(name: String) = hasText(name) and isHeading()
    private fun heading(name: String) = compose.onNode(heading2(name))
    private fun mixTile(name: String) = compose.onNode(hasClickAction() and hasText(name))
    private fun bounds(what: SemanticsMatcher): Rect = compose.onNode(what).fetchSemanticsNode().boundsInRoot
    private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertIsBigEnough() = assertTouchHeightIsEqualTo(48.dp).assertTouchWidthIsEqualTo(48.dp)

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
}
