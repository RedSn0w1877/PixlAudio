package com.theveloper.pixelplay.presentation.screens.home

import android.app.Application
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.screens.library.cover
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Pictures of Home on the 390 x 844 screen of the approved ones (`pictures/home-round-1-dark-and-light.jpg`,
 * colours from `pictures/colour-turned-up-1-player-home-artists.jpg`), with the same words.
 *
 * The PNGs land in `app/build/outputs/roborazzi/new-home/`; they are looked at, not compared. The covers are
 * painted. To see real ones, put `l-g5.jpg` and the others into `app/build/shot-covers/`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xxhdpi")
class HomePageRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    private val covers = PlayerPageCovers()
    private lateinit var stage: HomeStage

    @Before
    fun setUp() {
        covers.install()
        stage = HomeStage(covers)
    }

    // ---- The approved three, and how the page goes on

    @Test fun `the page, dark`() = page("dark", true)
    @Test fun `the page, light`() = page("light", false)

    private fun page(name: String, dark: Boolean) {
        show(dark)
        capture("top-$name")
        stage.clockOverPicture = false
        scrollBy(480)
        capture("scrolled-$name")
        scrollBy(390)
        capture("friends-$name")
        scrollBy(560)
        capture("more-$name")
        scrollBy(2000)
        capture("end-$name")
    }

    @Test fun `everything opened, dark`() = opened("dark", true)
    @Test fun `everything opened, light`() = opened("light", false)

    private fun opened(name: String, dark: Boolean) {
        show(dark)
        stage.clockOverPicture = false
        scrollBy(480)
        tap("See all: Made for you")
        scrollBy(120)
        capture("all-mixes-$name")
        scrollBy(800)
        tap("See all: New for you")
        scrollBy(430)
        compose.onNode(hasText("Because you listened to SZA")).performSemanticsAction(SemanticsActions.OnClick)
        settle()
        scrollBy(300)
        capture("open-shelf-$name")
    }

    @Test
    fun `the menu of a friend, dark`() {
        show(true)
        stage.clockOverPicture = false
        scrollBy(870)
        compose.onNode(hasContentDescription("Mia is listening to", substring = true)).performTouchInput { longClick() }
        settle()
        capture("friend-menu-dark")
    }

    // ---- Without something

    @Test fun `while it is read, dark`() = state("reading-dark", true) { Reading }
    @Test fun `while it is read, light`() = state("reading-light", false) { Reading }
    @Test fun `first start, dark`() = state("empty-dark", true) { EmptyHome }
    @Test fun `first start, light`() = state("empty-light", false) { EmptyHome }
    @Test fun `nothing to sign in to, light`() = state("empty-no-sign-in-light", false) { EmptyHome.copy(mix = EmptyHome.mix.copy(canConnect = false)) }

    private val Reading = HomeContent(greeting = "Good evening", initial = null, mix = HomeMix("Your Mix"))

    @Test
    fun `offline, dark`() = state("offline-dark", true) {
        ApprovedHome.copy(
            mixes = ApprovedHome.mixes.map { it.copy(coverUri = null) }.toImmutableList(),
            friends = ApprovedHome.friends.copy(rows = persistentListOf(), feed = FriendFeedState.UNREACHABLE),
        )
    }

    @Test
    fun `a thin library, being mixed, light`() = state("artists-light", false) {
        ApprovedHome.copy(greeting = "Good mornin', sunshine on repeat.", wantsArtists = true, mix = ApprovedHome.mix.copy(mixing = true), more = ApprovedHome.more.copy(known = 3, toKnow = 8))
    }

    @Test
    fun `a thin library, dark`() = state("artists-dark", true) { ApprovedHome.copy(greeting = "Rise and grind… the bass.", wantsArtists = true) }

    /** White on white needs the veil over the picture. */
    @Test fun `a bright picture, light`() = state("bright-light", false) { bright() }
    @Test fun `a bright picture, dark`() = state("bright-dark", true) { bright() }

    private fun bright() = ApprovedHome.copy(mix = ApprovedHome.mix.copy(coverUri = cover("s6")))

    @Test
    fun `friends without a sign-in, light`() {
        stage.content = ApprovedHome.copy(friends = HomeFriendsContent(areThere = true, feed = FriendFeedState.EXPIRED))
        show(false)
        stage.clockOverPicture = false
        scrollBy(870)
        capture("friends-expired-light")
    }

    @Test fun `high contrast text, dark`() = contrast("high-contrast-dark", true)
    @Test fun `high contrast text, light`() = contrast("high-contrast-light", false)

    private fun contrast(name: String, dark: Boolean) {
        stage.highContrastText = true
        state(name, dark) { ApprovedHome }
    }

    private fun state(name: String, dark: Boolean, content: () -> HomeContent) {
        stage.content = content()
        stage.clockOverPicture = stage.content.mix.hasPicture
        show(dark)
        capture(name)
        stage.clockOverPicture = false
        scrollBy(700)
        capture("$name-scrolled")
    }

    // ---- Other windows

    @Test @Config(qualifiers = "w844dp-h390dp-land-xxhdpi")
    fun `on its side, dark`() = window("landscape-dark", true, PaddingValues(top = 24.dp, bottom = 24.dp, start = 40.dp))

    @Test @Config(qualifiers = "w411dp-h450dp-xxhdpi")
    fun `half of a screen, light`() = window("half-light", false, PaddingValues(top = 24.dp, bottom = 24.dp))

    @Test @Config(qualifiers = "w800dp-h1280dp-xhdpi")
    fun `tablet, light`() = window("tablet-light", false, PaddingValues(top = 24.dp, bottom = 24.dp))

    @Test @Config(qualifiers = "de-w360dp-h640dp-xxhdpi")
    fun `small and German, dark`() = window("small-german-dark", true, PaddingValues(top = 24.dp, bottom = 24.dp))

    @Test @Config(fontScale = 1.6f)
    fun `large text, light`() = window("large-text-light", false, stage.insets)

    @Test @Config(qualifiers = "ar-ldrtl-w390dp-h844dp-xxhdpi")
    fun `right to left, dark`() = window("rtl-dark", true, stage.insets)

    private fun window(name: String, dark: Boolean, insets: PaddingValues) {
        stage.insets = insets
        show(dark)
        capture(name)
        stage.clockOverPicture = false
        scrollBy(500)
        capture("$name-scrolled")
        scrollBy(500)
        capture("$name-further")
    }

    // ----

    private fun show(dark: Boolean) {
        // The bars of a playing song and the loading shapes never stand still.
        compose.mainClock.autoAdvance = false
        compose.setContent { stage.Page(dark) }
        settle()
    }

    private fun tap(name: String) {
        compose.onNode(hasContentDescription(name)).performSemanticsAction(SemanticsActions.OnClick)
        settle()
    }

    private fun scrollBy(dp: Int) {
        val px = with(compose.density) { dp.dp.toPx() }
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, px) }
        settle()
    }

    /** The names are set on another thread: that takes real time, not the clock's. */
    private fun settle() = repeat(12) {
        compose.mainClock.advanceTimeBy(100)
        Thread.sleep(20)
    }

    private fun capture(name: String) {
        compose.onNodeWithTag("home").captureRoboImage("build/outputs/roborazzi/new-home/$name.png")
    }
}
