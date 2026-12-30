package com.theveloper.pixelplay.data.worker

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.PowerManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.work.ListenableWorker
import androidx.work.WorkInfo
import androidx.work.workDataOf
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.service.PlaybackActivityTracker
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AutomaticStudioEnvironmentTest {
    private companion object {
        /** One clock for all tests: the tracker outlives each of them. */
        var uptimeMs = 0L
    }

    @org.junit.jupiter.api.AfterEach
    fun tearDown() {
        PlaybackActivityTracker.setPlaybackWanted(false)
        PlaybackActivityTracker.uptimeMs = android.os.SystemClock::uptimeMillis
    }

    private fun environment(
        switchesOn: Boolean = true,
        freeBytes: () -> Long = { AutomaticStudioPolicy.MIN_FREE_BYTES * 2 },
        online: () -> Boolean = { true },
    ): AutomaticStudioEnvironment {
        // Whatever another test did with the player is long ago.
        uptimeMs += 60 * 60_000L
        PlaybackActivityTracker.uptimeMs = { uptimeMs }
        PlaybackActivityTracker.setPlaybackActive(false)
        PlaybackActivityTracker.setPlaybackWanted(false)
        uptimeMs += 60 * 60_000L
        val context = mockk<Context>()
        val battery = mockk<Intent>()
        val power = mockk<PowerManager>()
        val storage = mockk<File>()
        val connectivity = mockk<ConnectivityManager>()
        val network = mockk<Network>()
        val capabilities = mockk<NetworkCapabilities>()
        every { context.registerReceiver(null, any<IntentFilter>()) } returns battery
        every { battery.getIntExtra(any(), any()) } answers {
            when (firstArg<String>()) {
                BatteryManager.EXTRA_LEVEL -> 80
                BatteryManager.EXTRA_SCALE -> 100
                BatteryManager.EXTRA_STATUS -> BatteryManager.BATTERY_STATUS_DISCHARGING
                else -> -1
            }
        }
        every { context.getSystemService(PowerManager::class.java) } returns power
        every { context.getSystemService(ConnectivityManager::class.java) } returns connectivity
        every { connectivity.activeNetwork } returns network
        every { connectivity.getNetworkCapabilities(network) } returns capabilities
        every { capabilities.hasCapability(any()) } answers { online() }
        every { power.currentThermalStatus } returns PowerManager.THERMAL_STATUS_NONE
        every { context.filesDir } returns storage
        every { storage.usableSpace } answers { freeBytes() }
        val preferences = mockk<UserPreferencesRepository>()
        every { preferences.automaticLyricsEnabledFlow } returns flowOf(switchesOn)
        every { preferences.automaticInstrumentalsEnabledFlow } returns flowOf(switchesOn)
        return AutomaticStudioEnvironment(context, preferences).apply { setEnabled(true, true) }
    }

    @Test fun `a quiet job is only worth a word once it has made something`() {
        fun job(state: WorkInfo.State, quiet: Boolean = true, gaveWay: Boolean = false) = WorkInfo(
            java.util.UUID.randomUUID(), state, if (quiet) setOf(AUTO_STUDIO_WORK_TAG) else emptySet(),
            if (gaveWay) workDataOf(OUTPUT_AUTOMATIC_DEFERRED to true) else workDataOf(),
        )
        val made = job(WorkInfo.State.SUCCEEDED)
        val own = WorkInfo.State.entries.map { job(it, quiet = false) }
        val quiet = WorkInfo.State.entries.filter { it != WorkInfo.State.SUCCEEDED }.map { job(it) }
        assertEquals(own + made, (quiet + own + job(WorkInfo.State.SUCCEEDED, gaveWay = true) + made).worthTelling())
    }

    @Test fun `a job in a new process reads the switches itself`() = runTest {
        for (on in listOf(true, false)) {
            val environment = environment(switchesOn = on).apply { setEnabled(false, false) }
            var ran = false
            environment.runQuietly(AutomaticStudioKind.INSTRUMENTAL) { ran = true; ListenableWorker.Result.success() }
            assertEquals(on, ran)
        }
    }

    @Test fun `restarted background worker can begin when device conditions allow`() = runTest {
        val environment = environment()
        var ran = false
        val result = environment.runQuietly(AutomaticStudioKind.INSTRUMENTAL) { ran = true; ListenableWorker.Result.success() }
        assertTrue(ran)
        assertFalse((result as ListenableWorker.Result.Success).outputData.getBoolean(OUTPUT_AUTOMATIC_DEFERRED, false))
    }

    @Test fun `leaving the app does not cancel quiet background work`() = runTest {
        val environment = environment().apply { setAppVisible(true) }
        var cleanedUp = false
        val work = async {
            environment.runQuietly(AutomaticStudioKind.LYRICS) {
                try { awaitCancellation() } finally { cleanedUp = true }
            }
        }
        runCurrent()
        environment.setAppVisible(false)
        advanceTimeBy(3_001)
        assertFalse(work.isCompleted)
        work.cancelAndJoin()
        assertTrue(cleanedUp)
    }

    @Test fun `offline lyric work never begins and local instrumentals remain eligible`() = runTest {
        val environment = environment { false }
        var lookupStarted = false
        val result = environment.runQuietly(AutomaticStudioKind.LYRICS) {
            lookupStarted = true
            ListenableWorker.Result.success()
        }
        assertFalse(lookupStarted)
        assertTrue((result as ListenableWorker.Result.Success).outputData.getBoolean(OUTPUT_AUTOMATIC_DEFERRED, false))
        assertNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL))
    }

    @Test fun `losing usable connectivity defers a running lookup instead of recording a catalog miss`() = runTest {
        var online = true
        val environment = environment { online }.apply { setAppVisible(true) }
        val work = async { environment.runQuietly(AutomaticStudioKind.LYRICS) { awaitCancellation() } }
        runCurrent()
        online = false
        advanceTimeBy(3_001)
        assertTrue((work.await() as ListenableWorker.Result.Success).outputData.getBoolean(OUTPUT_AUTOMATIC_DEFERRED, false))
    }

    @Test fun `a fast offline failure is deferred before the next watchdog tick`() = runTest {
        var online = true
        val environment = environment { online }.apply { setAppVisible(true) }
        val result = environment.runQuietly(AutomaticStudioKind.LYRICS) {
            online = false
            ListenableWorker.Result.failure()
        }
        assertTrue((result as ListenableWorker.Result.Success).outputData.getBoolean(OUTPUT_AUTOMATIC_DEFERRED, false))
    }

    @Test fun `turning off one feature cancels its running task without disabling the other`() = runTest {
        val environment = environment().apply { setAppVisible(true) }
        val work = async { environment.runQuietly(AutomaticStudioKind.LYRICS) { awaitCancellation() } }
        runCurrent()
        environment.setEnabled(false, true)
        advanceTimeBy(3_001)
        assertTrue((work.await() as ListenableWorker.Result.Success).outputData.getBoolean(OUTPUT_AUTOMATIC_DEFERRED, false))
        environment.setAppVisible(false)
        assertNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL))
    }

    @Test fun `automatic time budget cancels unfinished work before WorkManager limit`() = runTest {
        val environment = environment().apply { setAppVisible(true) }
        var cleanedUp = false
        val work = async {
            environment.runQuietly(AutomaticStudioKind.LYRICS) {
                try { awaitCancellation() } finally { cleanedUp = true }
            }
        }
        runCurrent()
        advanceTimeBy(AutomaticStudioPolicy.MAX_WORK_DURATION_MS + 1)
        assertTrue((work.await() as ListenableWorker.Result.Success).outputData.getBoolean(OUTPUT_AUTOMATIC_DEFERRED, false))
        assertTrue(cleanedUp)
    }

    @Test fun `an instrumental gives way when the app opens, and at once when play is pressed`() = runTest {
        for (giveWay in listOf<Pair<Long, (AutomaticStudioEnvironment) -> Unit>>(
            3_001L to { it.setAppVisible(true) },
            1L to { PlaybackActivityTracker.setPlaybackWanted(true) },
        )) {
            val environment = environment()
            val work = async { environment.runQuietly(AutomaticStudioKind.INSTRUMENTAL) { awaitCancellation() } }
            runCurrent()
            assertFalse(work.isCompleted)
            giveWay.second(environment)
            advanceTimeBy(giveWay.first)
            assertTrue(work.isCompleted)
            assertTrue((work.await() as ListenableWorker.Result.Success).outputData.getBoolean(OUTPUT_AUTOMATIC_DEFERRED, false))
        }
    }

    @Test fun `for ten minutes after a pause no instrumental starts, for Android the app still plays`() {
        val environment = environment()
        PlaybackActivityTracker.setPlaybackWanted(true)
        // A song that is still loading counts, too.
        assertFalse(PlaybackActivityTracker.isPlaybackActive)
        assertNotNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL))
        PlaybackActivityTracker.setPlaybackWanted(false)
        uptimeMs += 10 * 60_000L - 1
        assertNotNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL))
        assertNull(environment.blockedReason(AutomaticStudioKind.LYRICS))
        uptimeMs += 1
        assertNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL))
    }

    @Test fun `what a job writes itself does not end it`() {
        var free = AutomaticStudioPolicy.MIN_FREE_BYTES + 1
        val environment = environment(freeBytes = { free })
        assertNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL))
        free -= 400_000_000L
        assertNotNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL))
        assertNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL, running = true))
        free -= 200_000_000L
        assertNotNull(environment.blockedReason(AutomaticStudioKind.INSTRUMENTAL, running = true))
    }

    @Test fun `WorkManager cancellation propagates instead of becoming success`() = runTest {
        val environment = environment().apply { setAppVisible(true) }
        val work = async { environment.runQuietly(AutomaticStudioKind.LYRICS) { awaitCancellation() } }
        runCurrent()
        work.cancelAndJoin()
        assertTrue(work.isCancelled)
    }
}
