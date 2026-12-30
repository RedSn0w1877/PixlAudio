package com.theveloper.pixelplay.presentation.screens

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.data.cache.LosslessStreamCacheCap
import com.theveloper.pixelplay.data.lossless.TidalConnection
import com.theveloper.pixelplay.data.lossless.TidalLinkFailure
import com.theveloper.pixelplay.data.lossless.TidalLinkState
import com.theveloper.pixelplay.presentation.components.redesign.RedesignShots
import com.theveloper.pixelplay.presentation.viewmodel.RemoteLosslessCatalogUiState
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Settings, Playback, Tidal in every state, drawn on the JVM ([RedesignShots]). The group is laid out as its settings page
 * does it: a column with the 16 dp gutter. Pictures: `app/build/outputs/roborazzi/redesign/tidal-*.png`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h2200dp-xxhdpi")
class TidalSettingsRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun covers() {
        RedesignShots.installCovers(ApplicationProvider.getApplicationContext<Context>())
    }

    // ─── The usual states ────────────────────────────────────────────────────────────────

    @Test
    fun notConnectedDark() = shoot("tidal-not-connected-dark", NotConnected)

    @Test
    fun notConnectedLight() = shoot("tidal-not-connected-light", NotConnected, dark = false)

    @Test
    fun connectedDark() = shoot("tidal-connected-dark", Connected)

    @Test
    fun connectedLight() = shoot("tidal-connected-light", Connected, dark = false)

    @Test
    fun notConnectedNarrow() = shoot("tidal-not-connected-narrow-dark", NotConnected, width = 320.dp, fontScale = 1.5f)

    @Test
    fun connectedUntilDark() = shoot("tidal-connected-until-dark", Connected.copy(tidalEndsAtMs = System.currentTimeMillis()))

    @Test
    fun connectedUntilNarrow() = shoot(
        "tidal-connected-until-narrow-dark", Connected.copy(tidalEndsAtMs = 1_798_100_000_000L), width = 320.dp, fontScale = 1.5f,
    )

    @Test
    fun connectedNarrow() = shoot("tidal-connected-narrow-dark", Connected, width = 320.dp, fontScale = 1.5f)

    // ─── Signing in ──────────────────────────────────────────────────────────────────────

    @Test
    fun finishingDark() = shoot("tidal-finishing-dark", NotConnected.copy(tidalLink = TidalLinkState.Finishing))

    // ─── Trouble ─────────────────────────────────────────────────────────────────────────

    @Test
    fun needsSignInDark() = shoot("tidal-needs-sign-in-dark", NeedsSignIn)

    @Test
    fun needsSignInLight() = shoot("tidal-needs-sign-in-light", NeedsSignIn, dark = false)

    @Test
    fun needsSignInNarrow() = shoot("tidal-needs-sign-in-narrow-dark", NeedsSignIn, width = 320.dp, fontScale = 1.5f)

    @Test
    fun failedUnreachableDark() = shoot(
        "tidal-failed-unreachable-dark",
        NotConnected.copy(tidalLink = TidalLinkState.Failed(TidalLinkFailure.UNREACHABLE)),
    )

    @Test
    fun failedNotAcceptedWhileSignedInDark() = shoot(
        "tidal-failed-not-accepted-dark",
        NeedsSignIn.copy(tidalLink = TidalLinkState.Failed(TidalLinkFailure.NOT_ACCEPTED)),
    )

    @Test
    fun storageUnavailableDark() = shoot(
        "tidal-storage-unavailable-dark",
        NotConnected.copy(
            tidalLink = TidalLinkState.Failed(TidalLinkFailure.NOT_SAVED),
            secureStorageUnavailable = true,
        ),
    )

    @Test
    fun disconnectingDark() = shoot("tidal-disconnecting-dark", Connected.copy(isDisconnectingTidal = true))

    @Test
    fun checkingDark() = shoot("tidal-checking-dark", RemoteLosslessCatalogUiState())

    // ─── Advanced ────────────────────────────────────────────────────────────────────────

    @Test
    fun advancedDark() = shoot("tidal-advanced-dark", Typed, advanced = true)

    @Test
    fun advancedLight() = shoot("tidal-advanced-light", Typed, advanced = true, dark = false)

    @Test
    fun advancedProblemsNarrow() = shoot(
        "tidal-advanced-problems-narrow-dark",
        Typed.copy(
            tidalClientIdDraft = "",
            onDeviceProblems = listOf(
                "Add the app ID too, so the renewal key can be used.",
                "The other source address must start with https:// (or http:// on your home network).",
            ),
        ),
        advanced = true,
        width = 320.dp,
        fontScale = 1.5f,
    )

    @Test
    fun ownServerDark() = shoot("tidal-server-dark", OwnServer)

    @Test
    fun ownServerKeyMissingDark() = shoot(
        "tidal-server-key-missing-dark",
        OwnServer.copy(
            isConfigured = false,
            tokenDraft = "",
            tokenMissing = true,
            problems = listOf("Add the invite key."),
        ),
    )

    // ─── Storage ─────────────────────────────────────────────────────────────────────────

    @Test
    fun storageEmptyDark() = shootStorage("tidal-storage-empty-dark", usedBytes = 0L, cap = LosslessStreamCacheCap.GB_1)

    @Test
    fun storageClearingDark() =
        shootStorage("tidal-storage-clearing-dark", usedBytes = 9_640_000_000L, cap = LosslessStreamCacheCap.GB_10, clearing = true)

    /** As Settings, Library shows it: the last tile of the group called Offline storage. */
    @Test
    fun storageOnItsOwnLight() =
        shootStorage("tidal-storage-light", usedBytes = 4_870_000_000L, cap = LosslessStreamCacheCap.GB_5, dark = false)

    @Test
    fun storageNarrow() = shootStorage(
        "tidal-storage-narrow-dark",
        usedBytes = 9_640_000_000L,
        cap = LosslessStreamCacheCap.GB_10,
        width = 320.dp,
        fontScale = 1.5f,
    )

    // ─── Drawing ─────────────────────────────────────────────────────────────────────────

    private fun shoot(
        name: String,
        state: RemoteLosslessCatalogUiState,
        dark: Boolean = true,
        advanced: Boolean = false,
        width: Dp = 411.dp,
        fontScale: Float = 1f,
    ) {
        RedesignShots.shoot(compose, name, dark, width, fontScale) {
            SettingsPage {
                TidalSettingsContent(
                    state = state,
                    actions = TidalSettingsActions(),
                    advancedExpanded = advanced,
                    onToggleAdvanced = {},
                )
            }
        }
    }

    private fun shootStorage(
        name: String,
        usedBytes: Long,
        cap: LosslessStreamCacheCap,
        clearing: Boolean = false,
        dark: Boolean = true,
        width: Dp = 411.dp,
        fontScale: Float = 1f,
    ) {
        RedesignShots.shoot(compose, name, dark, width, fontScale) {
            SettingsPage {
                SettingsSubsection(title = "Offline storage") {
                    StreamStorageTile(usedBytes = usedBytes, cap = cap, isClearing = clearing, onCapSelected = {}, onClear = {})
                }
            }
        }
    }

    @Composable
    private fun SettingsPage(content: @Composable () -> Unit) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) { content() }
    }

    private companion object {
        val NotConnected = RemoteLosslessCatalogUiState(
            loaded = true,
            streamCacheCap = LosslessStreamCacheCap.GB_3,
            streamCacheUsedBytes = 312_000_000L,
        )

        val Connected = NotConnected.copy(
            tidalConnection = TidalConnection.CONNECTED,
            streamCacheUsedBytes = 1_740_000_000L,
        )

        val NeedsSignIn = Connected.copy(tidalConnection = TidalConnection.NEEDS_SIGN_IN)

        /** Every field filled in and not saved yet, one of them far longer than its box. */
        val Typed = NotConnected.copy(
            tidalAccessTokenDraft = "example-access-key",
            tidalRefreshTokenDraft = "example-renewal-key",
            tidalClientIdDraft = "example-app-id",
            tidalCountryCodeDraft = "GB",
            customHiFiEndpointDraft = "https://music.a-really-long-home-server-name.example.com/library/upstairs",
            hasUnsavedOnDeviceChanges = true,
        )

        val OwnServer = NotConnected.copy(
            useRemoteBroker = true,
            endpointDraft = "https://music.a-really-long-home-server-name.example.com/library/upstairs",
            tokenDraft = "example-invite-key",
            isConfigured = true,
            hasStoredValues = true,
        )
    }
}
