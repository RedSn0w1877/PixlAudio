package com.theveloper.pixelplay.presentation.screens

import android.app.Application
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.presentation.components.redesign.RedesignShots
import com.theveloper.pixelplay.presentation.viewmodel.AccountsUiState
import com.theveloper.pixelplay.presentation.viewmodel.ExternalAccountUiModel
import com.theveloper.pixelplay.presentation.viewmodel.ExternalServiceAccount
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Accounts in each of its states; the pictures land in `app/build/outputs/roborazzi/redesign/accounts-*.png`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h900dp-xxhdpi")
class AccountsRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    private val loggedOut = mutableListOf<ExternalServiceAccount>()

    @Before
    fun covers() = RedesignShots.installCovers(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun connectedDark() = shoot("accounts-connected-dark", connected())

    @Test
    fun connectedLight() = shoot("accounts-connected-light", connected(), dark = false)

    @Test
    fun longNameDark() = shoot(
        "accounts-long-name-dark",
        connected(name = "Konstantinopolitanische Blaskapelle Oberammergau und Freunde e.V.", synced = "12,873 songs · 146 playlists"),
    )

    /** Spotify gave neither a name nor an address: the view model's stand-in. */
    @Test
    fun namelessDark() = shoot("accounts-nameless-dark", connected(name = "Linked account", synced = "0 songs · 0 playlists"))

    @Test
    fun loggingOutDark() = shoot("accounts-logging-out-dark", connected(loggingOut = true))

    @Test
    fun loadingDark() = shoot("accounts-loading-dark", AccountsUiState())

    @Test
    fun connectDark() = shoot("accounts-connect-dark", NotConnected)

    @Test
    fun connectLight() = shoot("accounts-connect-light", NotConnected, dark = false)

    @Test
    @Config(qualifiers = "w411dp-h1300dp-xxhdpi")
    fun connectedSmallPhoneBigTextDark() =
        shoot("accounts-connected-w320-font150-dark", connected(), width = 320.dp, fontScale = 1.5f)

    @Test
    @Config(qualifiers = "w411dp-h1300dp-xxhdpi")
    fun connectSmallPhoneBigTextDark() =
        shoot("accounts-connect-w320-font150-dark", NotConnected, width = 320.dp, fontScale = 1.5f)

    /** Log out asks first, and only the answer logs out. The dialog is its own window, so it is captured on its own. */
    @Test
    fun logOutAsksFirst() {
        shoot("accounts-before-log-out-dark", connected())
        compose.onNodeWithText("Log out of Spotify").performClick()
        compose.waitForIdle()
        assertEquals(emptyList<ExternalServiceAccount>(), loggedOut)
        compose.onNode(isDialog()).captureRoboImage("build/outputs/roborazzi/redesign/accounts-log-out-dialog-dark.png")
        compose.onNodeWithText("Log out").performClick()
        compose.waitForIdle()
        assertEquals(listOf(ExternalServiceAccount.SPOTIFY), loggedOut)
    }

    private fun shoot(name: String, state: AccountsUiState, dark: Boolean = true, width: Dp = 411.dp, fontScale: Float = 1f) =
        RedesignShots.shoot(compose, name, dark, width, fontScale) { Accounts(state) }

    @Composable
    private fun Accounts(state: AccountsUiState) = AccountsContent(
        uiState = state,
        onBackClick = {},
        onOpenService = {},
        onConnect = {},
        onLogout = { loggedOut += it },
    )

    /** What the view model builds for a signed-in account. */
    private fun connected(
        name: String = "Mira Halvorsen",
        synced: String = "1,204 songs · 18 playlists",
        loggingOut: Boolean = false,
    ) = AccountsUiState(
        connectedAccounts = listOf(
            ExternalAccountUiModel(
                service = ExternalServiceAccount.SPOTIFY,
                title = "Spotify",
                accountLabel = name,
                syncedContentLabel = synced,
                isLoggingOut = loggingOut,
            )
        )
    )

    private companion object {
        val NotConnected = AccountsUiState(disconnectedServices = listOf(ExternalServiceAccount.SPOTIFY))
    }
}
