package com.theveloper.pixelplay.presentation.listenparty

import android.app.Application
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.github.takahirom.roborazzi.captureRoboImage
import com.theveloper.pixelplay.data.listenparty.ListenPartyUiState
import com.theveloper.pixelplay.data.listenparty.NearbyParty
import com.theveloper.pixelplay.data.listenparty.PartyMode
import com.theveloper.pixelplay.data.listenparty.PartyNotice
import com.theveloper.pixelplay.data.listenparty.PartySongUi
import com.theveloper.pixelplay.listenparty.GuestStage
import com.theveloper.pixelplay.listenparty.GuestStatus
import com.theveloper.pixelplay.listenparty.JoinRequest
import com.theveloper.pixelplay.listenparty.PartyHost
import com.theveloper.pixelplay.listenparty.PartyMember
import com.theveloper.pixelplay.listenparty.SyncDetails
import java.net.InetSocketAddress
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Listen Party screen in each of its states, drawn on the JVM (PNGs in `app/build/outputs/roborazzi/listenparty/`), and its buttons. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
class ListenPartyScreenTest {

    @get:Rule
    val compose = createComposeRule()

    private val said = ArrayList<String>()
    private val actions = ListenPartyActions(
        start = { said += "start" },
        end = { said += "end" },
        letIn = { said += "let in $it" },
        notNow = { said += "not now $it" },
        remove = { said += "remove ${it.name}" },
        join = { said += "join ${it.name}" },
        leave = { said += "leave" },
        hold = { said += "hold $it" },
        nudge = { said += "nudge $it" },
        clearNotice = { said += "clear" },
        syncDetails = {
            SyncDetails(
                nowUs = 9_000_000, app = "Android 1.0", status = GuestStatus.IN_SYNC, driftUs = 3_100, startCompensationUs = 70_000, starts = 1,
                gaps = 0, clockBoundUs = 2_000, bestRttUs = 3_000, lastRttUs = 40_000, player = "audio/flac 44100 Hz", fetchedPercent = 40,
                aheadMs = 50_000, latencyUs = null, nudgeMs = 0, notes = emptyList(),
            )
        },
    )

    private val song = PartySongUi("k", "Midnight City", "M83", "Hurry Up, We're Dreaming", null, 243_000)
    private val host = PartyMember(PartyHost.HOST_ID, "Pixel 10 Pro", "android", GuestStatus.IN_SYNC)
    private val sam = PartyMember("a", "Sam's iPhone", "ios", GuestStatus.IN_SYNC)

    private fun show(name: String, state: ListenPartyUiState) {
        // The waiting shapes spin for ever.
        compose.mainClock.autoAdvance = false
        compose.setContent { MaterialTheme { Surface { ListenPartyContent(state, actions) } } }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/listenparty/$name.png")
    }

    /** Scrolls to a button and presses it. The clock stands still here, and a scroll takes its time. */
    private fun reach(text: String) {
        compose.onNodeWithText(text).performScrollTo()
        settle()
        compose.onNodeWithText(text).performClick()
        settle()
    }

    /** What an action changed reaches the composition only when the main thread has had its turn, and is drawn with the next frame. */
    private fun settle() = repeat(4) {
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(300)
    }

    @Test
    fun `nothing open`() {
        show(
            "idle",
            ListenPartyUiState(
                nearby = persistentListOf(NearbyParty("1", "Kitchen", InetSocketAddress.createUnresolved("k", 1))),
                notice = PartyNotice(PartyNotice.Kind.DENIED, "Alex"),
            ),
        )
        compose.onNodeWithText("Alex said not now.").assertIsDisplayed()
        compose.onNodeWithText("Start a party").performClick()
        compose.onNodeWithContentDescription("Join Kitchen").performScrollTo().performClick()
        assertEquals(listOf("start", "join Kitchen"), said)
    }

    @Test
    fun hosting() {
        show(
            "hosting",
            ListenPartyUiState(
                mode = PartyMode.HOSTING, song = song, members = persistentListOf(host, sam),
                requests = persistentListOf(JoinRequest(7, "Living room", "android")), invite = "pixlaudio://party?h=192.168.1.20&p=40000&c=abc",
            ),
        )
        compose.onNodeWithText("Midnight City").assertIsDisplayed()
        compose.onNodeWithText("2 of 4 phones").assertIsDisplayed()
        compose.onNodeWithText("Living room wants to join").assertIsDisplayed()
        compose.onNodeWithText("Let in").performClick()
        compose.onNodeWithText("Not now").performClick()
        compose.onNodeWithContentDescription("Remove Sam's iPhone").performClick()
        compose.onNodeWithText("End party").performScrollTo().performClick()
        assertEquals(listOf("let in 7", "not now 7", "remove Sam's iPhone", "end"), said)
    }

    @Test
    fun `hosting without Wi-Fi`() {
        show("hosting-no-wifi", ListenPartyUiState(mode = PartyMode.HOSTING, members = persistentListOf(host)))
        compose.onNodeWithText("Play something and everyone hears it").assertIsDisplayed()
        compose.onNodeWithText("Connect this phone to Wi-Fi and others can join.").assertIsDisplayed()
    }

    @Test
    fun guest() {
        show(
            "guest",
            ListenPartyUiState(
                mode = PartyMode.GUEST, stage = GuestStage.IN, hostName = "Pixel 10 Pro", song = song, members = persistentListOf(host, sam),
                status = GuestStatus.IN_SYNC, playing = true, nudgeMs = 35,
            ),
        )
        compose.onNodeWithText("Pixel 10 Pro's party").assertIsDisplayed()
        compose.onNodeWithText("35 ms earlier").assertIsDisplayed()
        compose.onNodeWithContentDescription("Pause on this phone").performClick()
        compose.onNodeWithContentDescription("This phone's timing").performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(-122f) }
        reach("Sync details")
        compose.onNodeWithText("Now: synced, off by 3 ms").assertExists()
        compose.onRoot().captureRoboImage("build/outputs/roborazzi/listenparty/guest-details.png")
        reach("Copy details")
        compose.onNodeWithText("Copied").assertExists()
        reach("Leave party")
        // Steps of five.
        assertEquals(listOf("hold true", "nudge -120", "leave"), said)
    }

    @Test
    fun `waiting at the door`() {
        show("waiting", ListenPartyUiState(mode = PartyMode.GUEST, stage = GuestStage.WAITING, hostName = "Pixel 10 Pro"))
        compose.onNodeWithText("Waiting for Pixel 10 Pro to let you in").assertIsDisplayed()
        compose.onNodeWithText("Leave party").performClick()
        assertEquals(listOf("leave"), said)
    }
}
