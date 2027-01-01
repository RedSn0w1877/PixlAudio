package com.theveloper.pixelplay.data.service.player

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.theveloper.pixelplay.data.tais.SingClipWindow
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.io.File

/**
 * Sing's switch against fake players, counting what is heard: the song (the main player) and every instrumental player
 * still alive. Turning instrumental mode on must swap one version for the other, never play the instrumental on top of
 * the song, whatever else writes the main player's volume or holds its playback meanwhile.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class InstrumentalCrossfadeControllerTest {

    private val files = mutableListOf<File>()

    private fun tempFile(name: String): File = File.createTempFile(name, ".wav").also { files += it }

    @AfterEach
    fun cleanUp() {
        files.forEach { it.delete() }
    }

    /**
     * The engine's player, with ExoPlayer's volume events: a change reaches the session's listener at once, and a
     * write made from inside that listener reaches it after the current one. [onVolume] is null while the session
     * listens to another player (the incoming player of a next-song overlap).
     */
    private class FakeMain {
        var vol = 0.8f
        var playing = true
        var pwr = true
        var pos = 60_000L
        var onVolume: ((Float) -> Unit)? = null
        private val pending = ArrayDeque<Float>()
        private var dispatching = false

        val player: Player = mockk(relaxed = true) {
            every { volume } answers { vol }
            every { setVolume(any()) } answers { write(firstArg()) }
            every { isPlaying } answers { playing }
            every { playWhenReady } answers { pwr }
            every { playbackState } returns Player.STATE_READY
            every { currentPosition } answers { pos }
            every { currentMediaItem } answers { MediaItem.Builder().setMediaId("A").build() }
            every { playbackParameters } returns PlaybackParameters.DEFAULT
        }

        fun write(volume: Float) {
            val clamped = volume.coerceIn(0f, 1f)
            if (clamped == vol) return
            vol = clamped
            val listener = onVolume ?: return
            pending.addLast(clamped)
            if (dispatching) return
            dispatching = true
            try {
                while (pending.isNotEmpty()) listener(pending.removeFirst())
            } finally {
                dispatching = false
            }
        }
    }

    /** A second player on a local instrumental: ready at once, sought where it is told. */
    private class FakeInstrumental(private val landsOffBy: Long = 0L) {
        var vol = 1f
        var pwr = false
        var pos = 0L
        var released = false
        val player: ExoPlayer = mockk(relaxed = true) {
            every { volume } answers { vol }
            every { setVolume(any()) } answers { vol = firstArg() }
            every { playWhenReady } answers { pwr }
            every { setPlayWhenReady(any()) } answers { pwr = firstArg() }
            every { isPlaying } answers { pwr && !released }
            every { playbackState } returns Player.STATE_READY
            every { currentPosition } answers { pos }
            every { seekTo(any<Long>()) } answers { pos = firstArg<Long>() + landsOffBy }
            every { playerError } returns null
            every { playbackParameters } returns PlaybackParameters.DEFAULT
            every { release() } answers { released = true }
        }
    }

    private inner class Rig(scope: TestScope) {
        val main = FakeMain()
        val instrumentals = mutableListOf<FakeInstrumental>()
        var transitionRunning = false
        var landsOffBy = 0L
        val fullInstrumental = tempFile("song_inst")
        val controller = InstrumentalCrossfadeController(
            context = mockk<Context>(relaxed = true),
            scope = scope.backgroundScope,
            isTransitionRunning = { transitionRunning },
            newPlayer = { FakeInstrumental(landsOffBy).also { instrumentals += it }.player },
            instrumentalFileFor = { fullInstrumental },
            ioDispatcher = StandardTestDispatcher(scope.testScheduler),
            clock = { scope.testScheduler.currentTime },
        )

        init {
            // The service's player listener asks Sing first.
            main.onVolume = { volume -> controller.onMainVolumeChanged(main.player, volume) }
            controller.onSongChanged("A", main.player)
        }

        /** The gains of everything heard now: the song while it plays, and each live instrumental that plays. */
        fun heard(): List<Float> =
            listOfNotNull(main.vol.takeIf { main.playing && it > EPS }) +
                instrumentals.filter { !it.released && it.pwr && it.vol > EPS }.map { it.vol }

        fun alive(): List<FakeInstrumental> = instrumentals.filterNot { it.released }

        fun clip(): SingClipSource = SingClipSource(file = tempFile("clip"), window = SingClipWindow(50_000, 110_000))
    }

    // ── The toggle itself ───────────────────────────────────────────────────────────────────────────────────────

    @Test
    fun `on, off and on again swap one version for the other`() = runTest {
        val rig = Rig(this)

        val on = async { rig.controller.crossfadeToInstrumental(rig.main.player) }
        advanceTimeBy(350)
        runCurrent()
        val first = rig.instrumentals.single()
        assertEquals(0.8f, rig.main.vol + first.vol, 0.02f, "mid-fade the two add up to the song's level")
        assertTrue(on.await())
        assertEquals(0f, rig.main.vol)
        assertEquals(listOf(0.8f), rig.heard(), "only the instrumental is heard, at the song's level")

        assertTrue(rig.controller.crossfadeToOriginal(rig.main.player))
        assertTrue(first.released)
        assertEquals(listOf(0.8f), rig.heard(), "only the song is heard again")

        assertTrue(rig.controller.crossfadeToInstrumental(rig.main.player))
        assertEquals(1, rig.alive().size)
        assertEquals(0f, rig.main.vol)
        assertEquals(1, rig.heard().size)
    }

    @Test
    fun `two versions that cannot be brought together are never heard at once`() = runTest {
        val rig = Rig(this)
        // Every jump ends two seconds behind, whatever it aims at.
        rig.landsOffBy = -2_000L
        val on = async { rig.controller.crossfadeToInstrumental(rig.main.player) }
        while (!on.isCompleted) {
            advanceTimeBy(8)
            runCurrent()
            assertTrue(rig.heard().size <= 1, "${rig.heard()}")
        }
        assertTrue(on.await())
        assertEquals(listOf(0.8f), rig.heard())
        // And back again.
        val off = async { rig.controller.crossfadeToOriginal(rig.main.player) }
        while (!off.isCompleted) {
            advanceTimeBy(8)
            runCurrent()
            assertTrue(rig.heard().size <= 1, "${rig.heard()}")
        }
        assertTrue(off.await())
        assertEquals(0.8f, rig.main.vol)
    }

    @Test
    fun `taps that overlap still end on one version and one player`() = runTest {
        val rig = Rig(this)
        val a = async { rig.controller.crossfadeToInstrumental(rig.main.player) }
        val b = async { rig.controller.crossfadeToOriginal(rig.main.player) }
        val c = async { rig.controller.crossfadeToInstrumental(rig.main.player) }
        val d = async { rig.controller.crossfadeToInstrumental(rig.main.player) }
        listOf(a, b, c, d).forEach { it.await() }

        assertTrue(rig.alive().size <= 1)
        assertEquals(1, rig.heard().size)
        assertEquals(0f, rig.main.vol)
    }

    @Test
    fun `a level written while the instrumental plays keeps the song silent`() = runTest {
        val rig = Rig(this)
        assertTrue(rig.controller.crossfadeToInstrumental(rig.main.player))

        // ReplayGain re-applying, or the person's volume.
        rig.main.write(0.6f)

        assertEquals(0f, rig.main.vol)
        assertEquals(listOf(0.6f), rig.heard())
    }

    // ── Regressions: the instrumental on top of the song ────────────────────────────────────────────────────────

    @Test
    fun `a level written during the clip-to-full swap does not bring the vocals back`() = runTest {
        val rig = Rig(this)
        assertTrue(rig.controller.crossfadeToInstrumental(rig.main.player, CrossfadeRequest(), rig.clip()))
        assertEquals(0f, rig.main.vol)

        // The full instrumental lands: the clip's player hands over to it in 300 ms.
        val swap = async { rig.controller.crossfadeToInstrumental(rig.main.player) }
        advanceTimeBy(100)
        runCurrent()
        rig.main.write(0.9f)
        assertTrue(swap.await())

        assertEquals(0f, rig.main.vol, "the song must stay silent under the instrumental")
        assertEquals(listOf(0.9f), rig.heard())
        assertEquals(1, rig.alive().size)
    }

    @Test
    fun `Sing does not start during a next-song crossfade`() = runTest {
        val rig = Rig(this)
        rig.transitionRunning = true

        assertFalse(rig.controller.crossfadeToInstrumental(rig.main.player))

        assertTrue(rig.alive().isEmpty())
        assertEquals(listOf(0.8f), rig.heard())
    }

    @Test
    fun `a next-song crossfade starting during Sing's fade brings the vocals back alone`() = runTest {
        val rig = Rig(this)
        val on = async { rig.controller.crossfadeToInstrumental(rig.main.player) }
        advanceTimeBy(300)
        runCurrent()
        rig.transitionRunning = true

        assertFalse(on.await())
        assertEquals(0.8f, rig.main.vol)
        assertEquals(listOf(0.8f), rig.heard(), "the outgoing song alone, the instrumental silent")
    }

    @Test
    fun `a level the session did not hear is silenced when the hand-over ends`() = runTest {
        val rig = Rig(this)
        assertTrue(rig.controller.crossfadeToInstrumental(rig.main.player))

        // An overlap that ends without handing over: the engine writes the song's player back to full while the session
        // listens to the incoming player.
        rig.transitionRunning = true
        rig.main.onVolume = null
        rig.main.write(1f)
        rig.transitionRunning = false
        rig.main.onVolume = { volume -> rig.controller.onMainVolumeChanged(rig.main.player, volume) }
        rig.controller.onTransitionFinished(rig.main.player)

        assertEquals(0f, rig.main.vol)
        assertEquals(listOf(1f), rig.heard())
    }

    @Test
    fun `a level that reached the song unheard is caught by the next resync`() = runTest {
        val rig = Rig(this)
        assertTrue(rig.controller.crossfadeToInstrumental(rig.main.player))
        rig.main.onVolume = null
        rig.main.write(0.7f)

        advanceTimeBy(4_100)
        runCurrent()

        assertEquals(0f, rig.main.vol)
        assertEquals(listOf(0.7f), rig.heard())
    }

    @Test
    fun `the instrumental waits for a song that is still buffering, then starts where it is`() = runTest {
        val rig = Rig(this)
        rig.main.playing = false // play is on, the stream is still loading

        assertTrue(rig.controller.crossfadeToInstrumental(rig.main.player))
        val instrumental = rig.instrumentals.single()
        assertFalse(instrumental.pwr, "a local file must not run ahead of a stream that is loading")

        rig.main.pos = 61_500L
        rig.main.playing = true
        rig.controller.onMainIsPlayingChanged()
        assertTrue(instrumental.pwr)
        // A jump takes a moment until it is heard: it aims that much ahead.
        assertEquals(61_500L + StepKeeper.FIRST_JUMP_MS, instrumental.pos)

        // A seek outside the buffer: the stream reloads, the instrumental holds at the new place.
        rig.main.pos = 90_000L
        rig.controller.onMainSeek(90_000L)
        rig.main.playing = false
        rig.controller.onMainIsPlayingChanged()
        assertFalse(instrumental.pwr)
        rig.main.playing = true
        rig.controller.onMainIsPlayingChanged()
        assertTrue(instrumental.pwr)
        assertEquals(90_000L, instrumental.pos)
        assertEquals(listOf(0.8f), rig.heard())
    }

    @Test
    fun `a pause holds the instrumental and play starts it again`() = runTest {
        val rig = Rig(this)
        assertTrue(rig.controller.crossfadeToInstrumental(rig.main.player))
        val instrumental = rig.instrumentals.single()

        rig.main.pwr = false
        rig.main.playing = false
        rig.controller.onPlayWhenReadyChanged(false)
        rig.controller.onMainIsPlayingChanged()
        assertFalse(instrumental.pwr)

        rig.main.pwr = true
        rig.main.playing = true
        rig.controller.onPlayWhenReadyChanged(true)
        rig.controller.onMainIsPlayingChanged()
        assertTrue(instrumental.pwr)
        advanceUntilIdle()
    }

    private companion object {
        const val EPS = 0.001f
    }
}
