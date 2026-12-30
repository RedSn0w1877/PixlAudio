package com.theveloper.pixelplay.presentation.screens

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.data.cache.LosslessStreamCacheCap
import com.theveloper.pixelplay.data.lossless.TidalConnection
import com.theveloper.pixelplay.data.lossless.TidalLinkFailure
import com.theveloper.pixelplay.data.lossless.TidalLinkState
import com.theveloper.pixelplay.data.network.spotify.SpotifyTrack
import com.theveloper.pixelplay.presentation.components.redesign.RedesignShots
import com.theveloper.pixelplay.presentation.spotify.browse.BrowseLevel
import com.theveloper.pixelplay.presentation.spotify.browse.SpotifyBrowseScreen
import com.theveloper.pixelplay.presentation.spotify.browse.SpotifyBrowseUiState
import com.theveloper.pixelplay.presentation.spotify.browse.SpotifyBrowseViewModel
import com.theveloper.pixelplay.presentation.spotify.dashboard.SpotifyDashboardScreen
import com.theveloper.pixelplay.presentation.spotify.dashboard.SpotifyDashboardUiState
import com.theveloper.pixelplay.presentation.spotify.dashboard.SpotifyDashboardViewModel
import com.theveloper.pixelplay.presentation.viewmodel.AccountsUiState
import com.theveloper.pixelplay.presentation.viewmodel.AccountsViewModel
import com.theveloper.pixelplay.presentation.viewmodel.ExternalAccountUiModel
import com.theveloper.pixelplay.presentation.viewmodel.ExternalServiceAccount
import com.theveloper.pixelplay.presentation.viewmodel.RemoteLosslessCatalogUiState
import com.theveloper.pixelplay.presentation.viewmodel.RemoteLosslessCatalogViewModel
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme
import com.theveloper.pixelplay.ui.theme.generateAccentColorSchemePair
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The real screens over stand-in view models: every button does what it did before the redesign, and nothing by accident. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2400dp-xhdpi")
class AccountScreensWiringTest {

    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun covers() = RedesignShots.installCovers(context)

    @Composable
    private fun Themed(content: @Composable () -> Unit) =
        PixelPlayTheme(darkTheme = true, accentSchemePair = generateAccentColorSchemePair(0xFF7E78C8.toInt()), content = content)

    private fun click(text: String) {
        compose.onNodeWithText(text).performClick()
        compose.waitForIdle()
    }

    // ─── Spotify page ────────────────────────────────────────────────────────────────────────

    private val signedIn = SpotifyDashboardUiState(
        isLoggedIn = true, accountName = "Maya Lindqvist", totalSongs = 1_204, matchedCount = 1_143, pendingMatchCount = 61,
    )

    private fun dashboard(state: MutableStateFlow<SpotifyDashboardUiState>, signedInNow: Boolean) =
        mockk<SpotifyDashboardViewModel>(relaxed = true) {
            every { uiState } returns state
            every { hasClientId() } returns true
            every { isSignedInNow() } returns signedInNow
        }

    @Test
    fun spotifyPageButtons() {
        val model = dashboard(MutableStateFlow(signedIn), signedInNow = true)
        val went = mutableListOf<String>()
        compose.setContent {
            Themed {
                SpotifyDashboardScreen(
                    onBackClick = { went += "back" }, onBrowseClick = { went += "browse" }, onFriendsClick = { went += "friends" },
                    viewModel = model,
                )
            }
        }
        click("Sync")
        click("Find audio")
        click("Browse")
        click("Friends")
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("browse", "friends", "back"), went)
        verify(exactly = 1) { model.syncNow() }
        verify(exactly = 1) { model.matchNow() }

        click("Disconnect Spotify")
        verify(exactly = 0) { model.logout() }
        click("Disconnect")
        verify(exactly = 1) { model.logout() }
    }

    @Test
    fun aSignedInListenerIsNeverAskedToConnectWhileTheLibraryLoads() {
        val state = MutableStateFlow(SpotifyDashboardUiState())
        compose.setContent { Themed { SpotifyDashboardScreen(onBackClick = {}, viewModel = dashboard(state, signedInNow = true)) } }
        compose.mainClock.advanceTimeBy(3_000)
        compose.waitForIdle()
        compose.onNodeWithText("Connect Spotify").assertDoesNotExist()
        state.value = signedIn
        compose.waitForIdle()
        compose.onNodeWithText("Maya Lindqvist").assertExists()
    }

    @Test
    fun aSignedOutListenerCanSignIn() {
        val model = dashboard(MutableStateFlow(SpotifyDashboardUiState()), signedInNow = false)
        compose.setContent { Themed { SpotifyDashboardScreen(onBackClick = {}, viewModel = model) } }
        compose.mainClock.advanceTimeBy(1_000)
        compose.waitForIdle()
        click("Sign in with Spotify")
        verify(exactly = 1) { model.signIn() }
    }

    // ─── Browse Spotify ──────────────────────────────────────────────────────────────────────

    private fun browse(state: MutableStateFlow<SpotifyBrowseUiState>) = mockk<SpotifyBrowseViewModel>(relaxed = true) {
        every { uiState } returns state
        every { isLoggedIn } returns MutableStateFlow(true)
        every { clearMessage() } answers { state.update { it.copy(message = null) } }
    }

    @Test
    fun nothingFoundIsStillSaidAfterComingBack() {
        val state = MutableStateFlow(
            SpotifyBrowseUiState(query = "marlwo", level = BrowseLevel.Results, message = "Nothing found for \"marlwo\".")
        )
        val model = browse(state)
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { SpotifyBrowseScreen(onBackClick = {}, viewModel = model) } }
        compose.waitForIdle()
        compose.onNodeWithText("Nothing found for “marlwo”").assertExists()

        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithText("Nothing found for “marlwo”").assertExists()
        compose.onAllNodesWithContentDescription("Loading songs").assertCountEquals(0)
    }

    @Test
    fun anAddedSongKeepsItsCheckAfterComingBack() {
        val song = SpotifyTrack(id = "a", name = "Slow Tide")
        val model = browse(MutableStateFlow(SpotifyBrowseUiState(tracks = listOf(song))))
        val restoration = StateRestorationTester(compose)
        restoration.setContent { Themed { SpotifyBrowseScreen(onBackClick = {}, viewModel = model) } }
        compose.onNodeWithContentDescription("Add Slow Tide to library").performClick()
        verify(exactly = 1) { model.addToLibrary(listOf(song), any()) }

        restoration.emulateSavedInstanceStateRestore()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("Slow Tide added to library").assertExists()
    }

    // ─── Accounts ────────────────────────────────────────────────────────────────────────────

    @Test
    fun accountsOpensTheSpotifyPageAndLogsOutOnlyWhenConfirmed() {
        val account = ExternalAccountUiModel(ExternalServiceAccount.SPOTIFY, "Spotify", "Mira Halvorsen", "1,204 songs · 18 playlists", false)
        val model = mockk<AccountsViewModel>(relaxed = true) {
            every { uiState } returns MutableStateFlow(AccountsUiState(connectedAccounts = listOf(account)))
        }
        var opened = 0
        compose.setContent { Themed { AccountsScreen(onBackClick = {}, onManageSpotify = { opened++ }, viewModel = model) } }
        click("Spotify is connected")
        assertEquals(1, opened)
        click("Log out of Spotify")
        verify(exactly = 0) { model.logout(any()) }
        click("Log out")
        verify(exactly = 1) { model.logout(ExternalServiceAccount.SPOTIFY) }
    }

    // ─── Tidal ───────────────────────────────────────────────────────────────────────────────

    private fun tidal(state: MutableStateFlow<RemoteLosslessCatalogUiState>) = mockk<RemoteLosslessCatalogViewModel>(relaxed = true) {
        every { uiState } returns state
        every { events } returns MutableSharedFlow()
    }

    private var signIns = 0

    @Composable
    private fun TidalPage(model: RemoteLosslessCatalogViewModel) = Themed {
        Column(Modifier.padding(horizontal = 16.dp)) { RemoteLosslessCatalogSettingsSection(onSignIn = { signIns++ }, viewModel = model) }
    }

    @Test
    fun connectOpensTidalsPage() {
        compose.setContent { TidalPage(tidal(MutableStateFlow(RemoteLosslessCatalogUiState(loaded = true)))) }
        compose.waitForIdle()
        click("Connect Tidal")
        assertEquals(1, signIns)
    }

    /** One that Tidal won't renew: the listener doesn't have to wait for its end to get one that stays. */
    @Test
    fun aSignInThatEndsCanBeMadeAnewAtOnce() {
        val state = MutableStateFlow(
            RemoteLosslessCatalogUiState(loaded = true, tidalConnection = TidalConnection.CONNECTED, tidalEndsAtMs = System.currentTimeMillis())
        )
        compose.setContent { TidalPage(tidal(state)) }
        compose.waitForIdle()
        click("Sign in again")
        assertEquals(1, signIns)
        // It didn't work out, and that is said although the old one still lasts.
        state.update { it.copy(tidalLink = TidalLinkState.Failed(TidalLinkFailure.NOT_FINISHED)) }
        compose.waitForIdle()
        compose.onNodeWithText("The sign-in didn't go through").assertExists()
        click("Try again")
        assertEquals(2, signIns)
    }

    @Test
    fun tidalButtonsWhenConnected() {
        val model = tidal(
            MutableStateFlow(
                RemoteLosslessCatalogUiState(loaded = true, tidalConnection = TidalConnection.CONNECTED, streamCacheUsedBytes = 312_000_000L)
            )
        )
        compose.setContent { TidalPage(model) }
        compose.waitForIdle()
        click("Disconnect")
        verify(exactly = 0) { model.disconnectTidal() }
        click("Cancel")
        click("Disconnect")
        compose.onNode(hasText("Disconnect") and hasAnyAncestor(isDialog())).performClick()
        compose.waitForIdle()
        verify(exactly = 1) { model.disconnectTidal() }
        click("5")
        verify(exactly = 1) { model.onStreamCacheCapSelected(LosslessStreamCacheCap.GB_5) }
        click("Free up 312 MB")
        verify(exactly = 1) { model.clearStreamCache() }
    }
}
