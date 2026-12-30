package com.theveloper.pixelplay.presentation.spotify.dashboard

import android.app.Application
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.theveloper.pixelplay.data.database.SpotifyPlaylistEntity
import com.theveloper.pixelplay.data.service.PlaybackErrorInfo
import com.theveloper.pixelplay.data.spotify.SkipReason
import com.theveloper.pixelplay.data.spotify.SkippedPlaylist
import com.theveloper.pixelplay.data.youtube.PlaybackDiagnosticsReport
import com.theveloper.pixelplay.presentation.components.redesign.RedesignShots
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Spotify page in every state, drawn on the JVM (see [RedesignShots]); the PNGs are looked at, not compared. The sharing
 * diagnostics card is missing from the developer shots: it brings its own ViewModel.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h1900dp-xxhdpi")
class SpotifyDashboardRenderShotsTest {

    @get:Rule
    val compose = createComposeRule()

    @Before
    fun covers() = RedesignShots.installCovers(ApplicationProvider.getApplicationContext<Application>())

    @Test
    fun usualDark() = shoot("usual-dark", usual)

    @Test
    fun usualLight() = shoot("usual-light", usual, dark = false)

    @Test
    @Config(qualifiers = "w411dp-h2600dp-xhdpi")
    fun usualNarrowLargeText() = shoot(
        "usual-narrow-large-text-dark",
        usual.copy(accountName = "Maximiliane Featherstonehaugh", accountEmail = "maximiliane.featherstonehaugh@example.com"),
        width = 320.dp,
        fontScale = 1.5f,
    )

    @Test
    fun allReady() = shoot("all-ready-dark", usual.copy(matchedCount = 1204, pendingMatchCount = 0, unmatchedCount = 0, skippedPlaylists = emptyList()))

    @Test
    fun importing() = shoot(
        "importing-dark",
        usual.copy(isSyncing = true, syncStatus = "Songs for a very long train ride home \u00B7 7/18 playlists \u00B7 512 songs \u00B7 2 skipped", syncPercent = 38),
    )

    @Test
    fun matching() = shoot("matching-dark", usual.copy(matchStatus = "Matching 120/800 songs", matchPercent = 15))

    @Test
    fun loginStopped() = shoot("login-stopped-dark", usual.copy(reconnectRequired = true))

    @Test
    fun loginStoppedLight() = shoot("login-stopped-light", usual.copy(reconnectRequired = true), dark = false)

    @Test
    fun historyPermission() = shoot("history-permission-dark", usual.copy(historyReconnectNeeded = true))

    @Test
    @Config(qualifiers = "w411dp-h2200dp-xxhdpi")
    fun skippedOpen() = shoot("skipped-open-dark", usual, skippedOpen = true)

    @Test
    @Config(qualifiers = "w411dp-h1000dp-xxhdpi")
    fun nothingImported() = shoot("nothing-imported-dark", SpotifyDashboardUiState(isLoggedIn = true, accountName = "Maya Lindqvist"))

    @Test
    @Config(qualifiers = "w411dp-h900dp-xxhdpi")
    fun signedOut() = shoot("signed-out-dark", SpotifyDashboardUiState())

    @Test
    @Config(qualifiers = "w411dp-h900dp-xxhdpi")
    fun signedOutLight() = shoot("signed-out-light", SpotifyDashboardUiState(), dark = false)

    @Test
    @Config(qualifiers = "w411dp-h900dp-xxhdpi")
    fun signedOutNoClientId() = shoot("signed-out-no-client-id-dark", SpotifyDashboardUiState(), clientIdMissing = true)

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xxhdpi")
    fun signedOutNarrowLargeText() = shoot("signed-out-narrow-large-text-dark", SpotifyDashboardUiState(), width = 320.dp, fontScale = 1.5f)

    @Test
    @Config(qualifiers = "w411dp-h900dp-xxhdpi")
    fun loading() = shoot("loading-dark", SpotifyDashboardUiState(), loading = true)

    @Test
    @Config(qualifiers = "w411dp-h3000dp-xhdpi")
    fun developerResults() = shoot(
        "developer-results-dark",
        usual.copy(
            playlists = playlists.take(2),
            skippedPlaylists = emptyList(),
            isYouTubeSignedIn = true,
            diagnosticsReport = failedReport,
            deepProbeReport = probe,
            lastPlaybackError = PlaybackErrorInfo(
                trackTitle = "Paper Lanterns",
                errorCodeName = "ERROR_CODE_IO_BAD_HTTP_STATUS",
                causeChain = "ExoPlaybackException: Source error\nInvalidResponseCodeException: Response code: 403",
                failingUri = "http://127.0.0.1:41873/spotify/4uLU6hMCjMI75M1A2tKUQC",
            ),
        ),
        developerMode = true,
    )

    @Test
    fun developerRunning() = shoot(
        "developer-running-dark",
        usual.copy(playlists = playlists.take(2), skippedPlaylists = emptyList(), isDiagnosing = true, isDeepProbing = true),
        developerMode = true,
    )

    /** The import goes with the login: nothing may happen on the first tap. */
    @Test
    @Config(qualifiers = "w411dp-h2000dp-xxhdpi")
    fun disconnectAsksFirst() {
        var disconnected = 0
        RedesignShots.shoot(compose, "spotify-before-disconnect-dark", dark = true) {
            SpotifyDashboardContent(
                uiState = usual,
                actions = SpotifyDashboardActions(onDisconnect = { disconnected++ }),
                clientIdMissing = false,
                developerMode = false,
            )
        }
        compose.onNodeWithText("Disconnect Spotify").performClick()
        compose.waitForIdle()
        assertEquals(0, disconnected)
        compose.onNodeWithText("Cancel").performClick()
        compose.waitForIdle()
        assertEquals(0, disconnected)
        compose.onNodeWithText("Disconnect Spotify").performClick()
        compose.onNodeWithText("Disconnect").performClick()
        compose.waitForIdle()
        assertEquals(1, disconnected)
    }

    private fun shoot(
        name: String,
        state: SpotifyDashboardUiState,
        dark: Boolean = true,
        width: Dp = 411.dp,
        fontScale: Float = 1f,
        clientIdMissing: Boolean = false,
        developerMode: Boolean = false,
        loading: Boolean = false,
        skippedOpen: Boolean = false,
    ) = RedesignShots.shoot(compose, "spotify-$name", dark, width, fontScale) {
        SpotifyDashboardContent(
            uiState = state,
            actions = SpotifyDashboardActions(),
            clientIdMissing = clientIdMissing,
            developerMode = developerMode,
            loading = loading,
            skippedOpenAtFirst = skippedOpen,
        )
    }

    private val playlists = listOf(
        playlist(SpotifyPlaylistEntity.LIKED_SONGS_ID, "Liked Songs", 612, cover = false),
        playlist("p1", "Sunday kitchen", 84),
        playlist("p2", "Songs for a very long train ride home through the mountains in late November, part two", 143),
        playlist("p3", "Gym", 1),
        playlist("p4", "Old demos", 27, cover = false),
        playlist("p5", "Maya + Jonas", 337),
    )

    private val usual = SpotifyDashboardUiState(
        isLoggedIn = true,
        accountName = "Maya Lindqvist",
        accountEmail = "maya.lindqvist@example.com",
        playlists = playlists,
        totalSongs = 1204,
        matchedCount = 1143,
        pendingMatchCount = 48,
        unmatchedCount = 13,
        skippedPlaylists = listOf(
            skipped("s1", "Discover Weekly", SkipReason.NOT_OWNED),
            skipped("s2", "Jonas: everything I have ever liked since the summer of 2014 and still play", SkipReason.NOT_OWNED),
            skipped("s3", "Office radio", SkipReason.NOT_OWNED),
            skipped("s4", "Road trip 2019", SkipReason.NOT_FOUND),
            skipped("s5", "Party queue", SkipReason.FAILED),
        ),
    )

    private val failedReport = PlaybackDiagnosticsReport(
        steps = listOf(
            PlaybackDiagnosticsReport.Step("Imported tracks", true, "Testing with \"Paper Lanterns\" by Ida Holm."),
            PlaybackDiagnosticsReport.Step("YouTube Music search", true, "8 candidates, top one: \"Paper Lanterns\"."),
            PlaybackDiagnosticsReport.Step("Track matching", true, "Matched \"Paper Lanterns\" (score 0.94)."),
            PlaybackDiagnosticsReport.Step("Audio stream", false, "VISIONOS: HTTP 403. IOS: no playable format."),
        ),
        succeeded = false,
        streamStarts = listOf("Paper Lanterns: 1240 (search 310, stream 640, first sound 290)", "Low Tide: 820 (stream 560, first sound 260)"),
    )

    private val probe = List(24) { "client=VISIONOS range=${it * 65536}-${(it + 1) * 65536 - 1} -> HTTP 206 65536 bytes in ${80 + it * 3} ms" }
        .joinToString("\n")

    private fun playlist(id: String, name: String, songs: Int, cover: Boolean = true) =
        SpotifyPlaylistEntity(id = id, name = name, coverUrl = if (cover) "https://i.scdn.co/image/$id" else null, songCount = songs, lastSyncTime = 0L)

    private fun skipped(id: String, name: String, reason: SkipReason) = SkippedPlaylist(id = id, name = name, reason = reason)
}
