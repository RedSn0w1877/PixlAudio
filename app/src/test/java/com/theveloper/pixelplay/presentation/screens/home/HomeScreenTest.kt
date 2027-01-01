package com.theveloper.pixelplay.presentation.screens.home

import android.app.Application
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composer
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.CompositionTracer
import androidx.compose.runtime.InternalComposeTracingApi
import androidx.compose.runtime.State
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.navigation.NavController
import androidx.navigation.NavOptionsBuilder
import com.theveloper.pixelplay.data.brain.MixKinds
import com.theveloper.pixelplay.data.history.ListeningHistoryStatus
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.AlbumArtPaletteStyle
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import com.theveloper.pixelplay.data.stats.PlaybackStatsRepository
import com.theveloper.pixelplay.data.stats.StatsTimeRange
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.PageHint
import com.theveloper.pixelplay.presentation.components.newlook.PageHints
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.presentation.screens.HomeScreen
import com.theveloper.pixelplay.presentation.screens.LocalConnectSpotify
import com.theveloper.pixelplay.presentation.screens.library.cover
import com.theveloper.pixelplay.presentation.screens.songs.SongsPageFrame
import com.theveloper.pixelplay.presentation.social.FriendsUiState
import com.theveloper.pixelplay.presentation.social.FriendsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.HomeDiscoveryState
import com.theveloper.pixelplay.presentation.viewmodel.HomeDiscoveryViewModel
import com.theveloper.pixelplay.presentation.viewmodel.HomePlanUi
import com.theveloper.pixelplay.presentation.viewmodel.HomeShelfUi
import com.theveloper.pixelplay.presentation.viewmodel.ListeningHistoryViewModel
import com.theveloper.pixelplay.presentation.viewmodel.MixCardUi
import com.theveloper.pixelplay.presentation.viewmodel.PlayerViewModel
import com.theveloper.pixelplay.presentation.viewmodel.StablePlayerState
import com.theveloper.pixelplay.presentation.viewmodel.StatsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.TileUi
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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

/** Home over pretended ViewModels: what they know gets to its place, and every touch to what it is meant for. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w390dp-h844dp-xhdpi")
class HomeScreenTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val covers = PlayerPageCovers()
    private val player = mockk<PlayerViewModel>(relaxed = true)
    private val discovery = mockk<HomeDiscoveryViewModel>(relaxed = true)
    private val friends = mockk<FriendsViewModel>(relaxed = true)
    private val stats = mockk<StatsViewModel>(relaxed = true)
    private val history = mockk<ListeningHistoryViewModel>(relaxed = true)
    private val nav = mockk<NavController>(relaxed = true)

    private val own = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    private val daily = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    private val added = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    private val plan = MutableStateFlow(HomePlanUi(resolved = true))
    private val found = MutableStateFlow(HomeDiscoveryState())
    private val people = MutableStateFlow(FriendsUiState())
    private val stable = MutableStateFlow(StablePlayerState())
    private val status = MutableStateFlow(ListeningHistoryStatus())
    private val week = MutableStateFlow<PlaybackStatsRepository.PlaybackStatsSummary?>(null)
    private val played = MutableStateFlow(emptyList<PlaybackStatsRepository.PlaybackHistoryEntry>())
    private val isHistoryRead = MutableStateFlow(true)
    private var connected = 0

    private val mixSongs = listOf(
        queueSong("l-g5", "Blinding Lights", "The Weeknd"), queueSong("l-g1", "Kill Bill", "SZA"), queueSong("l-g7", "Snooze", "SZA"),
        queueSong("l-g2", "Borderline", "Tame Impala"), queueSong("l-g3", "Nights", "Frank Ocean"),
    ).toImmutableList()

    private fun card(id: String, title: String, kind: Int = MixKinds.DAILY) = MixCardUi(id, kind, 0, title, "From $title", 30, persistentListOf(cover("l-m1")))

    @Before
    fun setUp() {
        covers.install()
        every { nav.currentBackStackEntry!!.lifecycle.currentState } returns Lifecycle.State.RESUMED
        every { player.yourMixSongs } returns own
        every { player.dailyMixSongs } returns daily
        every { player.homeMixPreviewSongs } returns added
        every { player.isRegeneratingYourMix } returns MutableStateFlow(false)
        every { player.activeJobs } returns MutableStateFlow(emptyList())
        every { player.stablePlayerState } returns stable
        every { player.playbackHistory } returns played
        every { player.isPlaybackHistoryRead } returns isHistoryRead
        every { player.observeSongs(any()) } answers { flowOf(firstArg<List<String>>().map { queueSong(it) }) }
        every { player.themeStateHolder.peekPlayerSchemes(any()) } answers { firstArg<String?>()?.let { covers.schemes(queueSong(it.substringAfterLast('/'))).vivid } }
        coEvery { player.themeStateHolder.pageSchemes(any()) } answers { covers.schemes(queueSong(firstArg<String>().substringAfterLast('/'))).vivid }
        every { player.themeStateHolder.paletteStyle } returns AlbumArtPaletteStyle.TONAL_SPOT
        coEvery { player.brainSession.endless.isIntroSeen() } returns true
        every { discovery.planState } returns plan
        every { discovery.state } returns found
        every { discovery.pendingHistoryImport } returns flowOf(false)
        every { discovery.playPlanShelf(any(), any(), any()) } answers { thirdArg<(List<Song>, Song) -> Unit>()(firstArg<com.theveloper.pixelplay.data.recommendation.HomeMusicSection>().songs, secondArg()) }
        every { discovery.play(any(), any(), any()) } answers { thirdArg<(List<Song>, Song) -> Unit>()(firstArg<com.theveloper.pixelplay.data.recommendation.HomeMusicSection>().songs, secondArg()) }
        every { friends.uiState } returns people
        every { friends.messages } returns MutableStateFlow(null)
        every { friends.initial } returns MutableStateFlow("H")
        every { stats.homeOverview } returns week
        every { history.status } returns status
    }

    @OptIn(InternalComposeTracingApi::class)
    @After
    fun stopCounting() = Composer.setTracer(null)

    private fun show() {
        val frame = SongsPageFrame(PaddingValues(top = 46.dp, bottom = 24.dp), menuBar = 90.dp, bars = 150.dp, playback = object : State<PlaybackRowState> { override val value get() = PlaybackRowState() })
        compose.setContent {
            PixelPlayTheme(darkTheme = true) {
                CompositionLocalProvider(LocalConnectSpotify provides { connected++ }) {
                    WindowLayerHost { HomeScreen(nav, player, discovery, friends, stats, history, frame) }
                }
            }
        }
        compose.waitForIdle()
    }

    private fun went(route: String) = verify { nav.navigate(route, any<NavOptionsBuilder.() -> Unit>()) }

    // ---- The mix

    @Test
    fun `the mix is played in its order, shuffled, and mixed anew`() {
        own.value = mixSongs
        stable.value = StablePlayerState(isShuffleEnabled = true)
        show()
        button("Your Mix, The Weeknd, SZA, Tame Impala and more").performClick()
        went(Screen.YourMixScreen.route)
        assertEquals(PageHint("Your Mix", cover("l-g5")), PageHints.ofMix("your"))
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        verify(exactly = 1) { player.expectMixPlay("Your Mix", isYourMix = true) }
        verify(exactly = 1) { player.showAndPlaySong(mixSongs[0], mixSongs, "Your Mix", any(), any(), any(), any()) }
        verify(exactly = 1) { player.toggleShuffle(any()) }
        button("Shuffle").performClick()
        verify(exactly = 1) { player.playSongsShuffled(mixSongs, "Your Mix", any(), true) }
        button("Remix this mix").performClick()
        verify(exactly = 1) { player.regenerateYourMix() }
    }

    @Test
    fun `before there is a mix, songs of the library stand in for it`() {
        added.value = mixSongs
        show()
        compose.onNode(hasText("Play") and hasClickAction()).performClick()
        verify(exactly = 1) { player.showAndPlaySongFromLibrary(mixSongs[0], queueName = "Your Mix") }
        button("Shuffle").performClick()
        verify(exactly = 1) { player.shuffleAllSongs("Your Mix") }
    }

    @Test
    fun `only after a moment without any music a sign-in is offered`() {
        compose.mainClock.autoAdvance = false
        show()
        compose.onNodeWithText("Connect Spotify").assertDoesNotExist()
        compose.mainClock.advanceTimeBy(1_500)
        compose.onNode(hasText("Connect Spotify") and hasClickAction()).performClick()
        assertEquals(1, connected)
        button("Refresh").performClick()
        verify(exactly = 1) { discovery.refreshLibrary() }
        verify(exactly = 1) { player.forceUpdateDailyMix() }
        // It waits once more, and the music arrives.
        compose.mainClock.advanceTimeBy(100)
        compose.onNodeWithText("Connect Spotify").assertDoesNotExist()
        own.value = mixSongs
        compose.mainClock.advanceTimeBy(300)
        button("Your Mix, The Weeknd, SZA, Tame Impala and more").assertExists()
    }

    @Test
    fun `the saved plan knows the mix before its songs are read`() {
        plan.value = HomePlanUi(owned = true, resolved = true, allMixes = persistentListOf(card("your", "Your Mix", MixKinds.YOUR)))
        show()
        button("Your Mix").assertExists()
        compose.mainClock.advanceTimeBy(1_500)
        button("Your Mix, From Your Mix").performClick()
        went(Screen.YourMixScreen.route)
        compose.onNodeWithText("Connect Spotify").assertDoesNotExist()
    }

    // ---- The plan

    @Test
    fun `tiles hand their name and cover to the page they open`() {
        own.value = mixSongs
        plan.value = HomePlanUi(
            owned = true, resolved = true,
            shelves = persistentListOf(HomeShelfUi.Mixes("made_for_you", "", "", persistentListOf(card("your", "Your Mix", MixKinds.YOUR), card("endless", "Endless", MixKinds.ENDLESS), card("repeat", "On Repeat", MixKinds.ON_REPEAT)))),
            tiles = persistentListOf(
                TileUi("m:daily", "Daily Mix", cover("l-m2"), 0, "daily", persistentListOf()),
                TileUi("a:1", "SOS", cover("l-g1"), 0, "", persistentListOf("l-g1")),
            ),
        )
        show()
        compose.onNode(hasText("Daily Mix") and hasClickAction()).performClick()
        went(Screen.DailyMixScreen.route)
        assertEquals(PageHint("Daily Mix", cover("l-m2")), PageHints.ofMix("daily"))
        compose.onNodeWithText("SOS").performClick()
        verify(exactly = 1) { discovery.playTile(match { it.key == "a:1" }, any()) }
        to("On Repeat")
        compose.onNode(hasText("On Repeat") and hasClickAction()).performClick()
        went(Screen.MixDetail.createRoute("repeat"))
        verify { discovery.onShelfActivated("made_for_you") }
        assertEquals(PageHint("On Repeat", cover("l-m1")), PageHints.ofMix("repeat"))
        verify { player.themeStateHolder.preparePageColors(cover("l-m1")) }
        // The endless station is no mix: it has its own row.
        compose.onNode(hasText("Endless") and hasClickAction()).assertDoesNotExist()
    }

    @Test
    fun `the first shelf is new for you, the others are in the quiet list`() {
        val first = shelf("new_from_loved", "New from artists you love", "", FreshSongs)
        val second = shelf("rediscover", "Rediscover", "Songs you loved", FreshSongs.reversed())
        own.value = mixSongs
        plan.value = HomePlanUi(owned = true, resolved = true, shelves = persistentListOf(HomeShelfUi.Tracks(first), HomeShelfUi.Tracks(second)))
        show()
        to("Anxiety")
        compose.onAllNodes(hasText("Anxiety") and hasClickAction()).onFirst().performClick()
        verify(exactly = 1) { player.showAndPlaySong(FreshSongs[0], first.songs, first.title, any(), any(), any(), any()) }
        compose.mainClock.advanceTimeBy(1_500)
        compose.waitForIdle()
        verify(exactly = 1) { discovery.onShelfSeen("new_from_loved") }
        verify(exactly = 0) { discovery.onShelfSeen("rediscover") }
        to("Rediscover")
        button("Play, Rediscover").performSemanticsAction(SemanticsActions.OnClick)
        verify(exactly = 1) { player.showAndPlaySong(second.songs[0], second.songs, second.title, any(), any(), any(), any()) }
    }

    @Test
    fun `until the plan has been looked for, nothing is shown that it may replace`() {
        own.value = mixSongs
        daily.value = FreshSongs.toImmutableList()
        played.value = listOf(PlaybackStatsRepository.PlaybackHistoryEntry("l-g6", 2_000L))
        plan.value = HomePlanUi()
        show()
        compose.onNodeWithText("Song l-g6").assertDoesNotExist()
        compose.onNodeWithText("Daily Mix").assertDoesNotExist()
        plan.value = HomePlanUi(resolved = true)
        compose.waitForIdle()
        compose.onNodeWithText("Song l-g6").assertIsDisplayed()
        compose.onNodeWithText("Daily Mix").assertExists()
    }

    /** The plan is there first; the history is read from a file and its songs from the database after that. */
    @Test
    fun `what was played last keeps its places until it is read`() {
        own.value = mixSongs
        daily.value = FreshSongs.toImmutableList()
        isHistoryRead.value = false
        val songs = MutableSharedFlow<List<Song>>(replay = 1)
        every { player.observeSongs(match { it.isNotEmpty() }) } returns songs
        plan.value = HomePlanUi()
        show()
        plan.value = HomePlanUi(resolved = true)
        compose.waitForIdle()
        fun place() = compose.onNode(hasText("Made for you")).fetchSemanticsNode().boundsInRoot.top
        val before = place()
        val seen = mutableListOf(before)
        val ids = List(6) { "l-g${it + 1}" }
        played.value = ids.mapIndexed { i, id -> PlaybackStatsRepository.PlaybackHistoryEntry(id, 9_000L - i) }
        isHistoryRead.value = true
        compose.waitForIdle()
        seen += place()
        songs.tryEmit(ids.map { queueSong(it) })
        compose.waitForIdle()
        seen += place()
        assertEquals(List(3) { before }, seen)
        compose.onNodeWithText("Song l-g6").assertIsDisplayed()
    }

    @Test
    fun `without anything played there is no part about it`() {
        own.value = mixSongs
        show()
        compose.onNodeWithText("Jump back in").assertDoesNotExist()
    }

    @Test
    fun `without a plan the songs played last and the daily mix are there`() {
        own.value = mixSongs
        daily.value = FreshSongs.toImmutableList()
        played.value = listOf(PlaybackStatsRepository.PlaybackHistoryEntry("l-g6", 2_000L), PlaybackStatsRepository.PlaybackHistoryEntry("l-g4", 1_000L))
        found.value = HomeDiscoveryState(mixes = persistentListOf(shelf("energy", "High Energy", "", FreshSongs)))
        show()
        button("See all: Jump back in").performClick()
        went(Screen.RecentlyPlayed.route)
        compose.onNodeWithText("Song l-g4").performClick()
        verify(exactly = 1) { player.playSongs(match { it.size == 2 }, match { it.id == "l-g4" }, "Recently Played", any()) }
        to("High Energy")
        compose.onNode(hasText("Daily Mix") and hasClickAction()).performClick()
        went(Screen.DailyMixScreen.route)
        compose.onNodeWithText("High Energy").performClick()
        verify(exactly = 1) { player.showAndPlaySong(FreshSongs[0], any(), "High Energy", any(), any(), any(), any()) }
        to("Look for new picks")
        compose.onNodeWithText("Look for new picks").performSemanticsAction(SemanticsActions.OnClick)
        verify(exactly = 1) { discovery.refresh(force = true) }
    }

    // ---- Everything else

    @Test
    fun `friends are there with a sign-in, and say where they stand`() {
        own.value = mixSongs
        show()
        to("Start a Listen Party")
        compose.onNodeWithText("Start a Listen Party").performClick()
        went(Screen.ListenParty.route)
        compose.onNodeWithText("This week's race").assertDoesNotExist()
        people.value = FriendsUiState(loaded = true, feed = FriendFeedState.NOT_CONNECTED, signedIn = true, leaderboard = ApprovedHome.friends.race)
        compose.waitForIdle()
        button("See friends, what they play").performClick()
        went(Screen.SpotifyWebLogin.route)
        button("Invite, race your week").performClick()
        verify(exactly = 1) { friends.invite(any()) }
        button("See all: Friends").performClick()
        went(Screen.SpotifyFriends.route)
        to("This week's race")
        compose.onNodeWithText("Place 2 of 3 · 4 h 12 min").assertExists()
    }

    @Test
    fun `the week, the history and the links`() {
        own.value = mixSongs
        status.value = ListeningHistoryStatus(homeCardDismissed = false)
        week.value = mockk(relaxed = true) {
            every { range } returns StatsTimeRange.WEEK
            every { totalPlayCount } returns 212
            every { totalDurationMs } returns (7 * 60 + 32) * 60_000L
            every { averageDailyDurationMs } returns 64 * 60_000L
            every { topSongs } returns listOf(PlaybackStatsRepository.SongPlaybackSummary("l-g1", "Kill Bill", "SZA", null, 1L, 4))
        }
        show()
        to("Listening stats")
        compose.onNode(hasText("212 plays this week", substring = true)).assertExists()
        compose.onNodeWithText("7 h 32 min · Avg per day: 1 h 04 min").assertExists()
        compose.onNode(hasText("Something like Kill Bill", substring = true)).assertExists()
        for ((title, route) in listOf("Listening stats" to Screen.Stats.route, "Spatial" to Screen.CloudProcessing.route, "Make your mixes smarter" to Screen.ListeningHistory.route)) {
            to(title)
            compose.onNodeWithText(title).performSemanticsAction(SemanticsActions.OnClick)
            went(route)
        }
        button("Not now").performSemanticsAction(SemanticsActions.OnClick)
        verify(exactly = 1) { history.dismissHomeCard() }
        to("Shuffle all")
        compose.onNodeWithText("Shuffle all").performSemanticsAction(SemanticsActions.OnClick)
        verify(exactly = 1) { player.shuffleAllSongs("Shuffle All") }
        to("Endless Listening")
        compose.onNodeWithText("Endless Listening").performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        verify(exactly = 1) { player.openEndlessInPlayer() }
    }

    @Test
    fun `a message is said once`() {
        own.value = mixSongs
        found.value = HomeDiscoveryState(message = "Couldn't refresh right now.")
        compose.mainClock.autoAdvance = false
        show()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Couldn't refresh right now.").assertIsDisplayed()
        compose.mainClock.advanceTimeBy(6_000)
        verify(exactly = 1) { discovery.clearMessage() }
    }

    // ---- What is composed

    private val runs = mutableListOf<String>()

    /** Which of the app's composables ran in [action], by name. */
    @OptIn(InternalComposeTracingApi::class)
    private fun count(action: () -> Unit) {
        runs.clear()
        Composer.setTracer(object : CompositionTracer {
            override fun traceEventStart(key: Int, dirty1: Int, dirty2: Int, info: String) {
                if (info.startsWith("com.theveloper")) runs += info.substringBefore(" (").substringAfterLast('.')
            }

            override fun traceEventEnd() = Unit
            override fun isTraceInProgress() = true
        })
        action()
        compose.waitForIdle()
        Composer.setTracer(null)
    }

    private fun ran(name: String) = runs.count { it == name }

    @Test
    fun `opening Home composes its parts once`() {
        own.value = mixSongs
        plan.value = HomePlanUi(
            owned = true, resolved = true,
            shelves = persistentListOf(HomeShelfUi.Mixes("made_for_you", "", "", persistentListOf(card("a", "First Listen"), card("b", "On Repeat"), card("c", "Rediscover"), card("d", "Just Dropped")))),
            tiles = List(6) { TileUi("a:$it", "Album $it", cover("l-a$it"), 0, "", persistentListOf()) }.toImmutableList(),
        )
        count { show() }
        println("Home opened with its ViewModels: ${runs.groupingBy { it }.eachCount().filterKeys { it.startsWith("Home") || it.endsWith("Tile") || it == "Places" || it == "MixRow" }}")
        assertEquals("$runs", 6, ran("SmallTile"))
        assertTrue("$runs", ran("HomeScreen") <= 3 && ran("HomeHead") <= 2 && ran("Places") == 1 && ran("PictureTile") <= 4)
    }

    /** Lyrics, length and the state of the player change all the time. */
    @Test
    fun `whatever the player does besides changing the song composes nothing`() {
        own.value = mixSongs
        stable.value = StablePlayerState(currentSong = mixSongs[1], isPlaying = true)
        show()
        count {
            stable.value = stable.value.copy(isPlaying = false)
            compose.waitForIdle()
            stable.value = stable.value.copy(currentSong = mixSongs[1].copy(isFavorite = true), totalDuration = 1_234L, isShuffleEnabled = true)
        }
        assertEquals(emptyList<String>(), runs)
        // The counter counts: another song is another word in the assistant's example, and no tile.
        count { stable.value = stable.value.copy(currentSong = mixSongs[2]) }
        assertEquals("$runs", 1, ran("HomeScreen"))
        assertEquals("$runs", 0, ran("HomeHead") + ran("PictureTile") + ran("SmallTile"))
    }

    private fun button(name: String) = compose.onNode(hasContentDescription(name) and hasClickAction())
    private val isSideways = SemanticsMatcher("goes sideways") { it.config.getOrNull(SemanticsProperties.HorizontalScrollAxisRange) != null }
    private fun to(text: String) {
        compose.onNode(hasScrollToIndexAction() and !isSideways).performScrollToNode(hasText(text) or hasAnyDescendant(hasText(text)))
        compose.waitForIdle()
    }
}
