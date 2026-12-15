package com.theveloper.pixelplay.data.spotify.mirror

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SpotifyMirrorControllerTest {

    private val uriA = "spotify:track:4uLU6hMCjMI75M1A2tKUQC"
    private val uriB = "spotify:track:7ouMYWpwJ422jRcDASZB7P"

    /** A controller that is allowed, has a device and already knows the URIs of songs a and b. */
    private fun ready(now: Long = 0L): SpotifyMirrorController {
        val c = SpotifyMirrorController()
        c.setAllowed(true, now)
        c.onDeviceReady("dev", now)
        c.onResolved("a", uriA, now)
        c.onResolved("b", uriB, now)
        return c
    }

    @Test
    fun `plays the same song only after the start delay`() {
        val c = ready()
        assertThat(c.onLocal("a", isPlaying = true, positionMs = 0, nowMs = 1_000)).isEmpty()
        assertThat(c.tick(2_000)).isEmpty()
        val out = c.tick(4_000)
        assertThat(out).containsExactly(MirrorCommand.Play("a", uriA, 3_000))
        assertThat(c.isMirroring).isTrue()
    }

    @Test
    fun `fast skipping sends nothing`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.onLocal("b", true, 0, 1_500)
        c.onLocal("a", true, 0, 3_000)
        assertThat(c.tick(4_000)).isEmpty()
    }

    @Test
    fun `asks to resolve an unknown song once`() {
        val c = SpotifyMirrorController()
        c.setAllowed(true, 0)
        c.onDeviceReady("dev", 0)
        assertThat(c.onLocal("x", true, 0, 0)).containsExactly(MirrorCommand.Resolve("x"))
        assertThat(c.tick(1_000)).isEmpty()
        c.onResolved("x", null, 2_000)
        assertThat(c.tick(10_000)).isEmpty() // no match: never mirrored
    }

    @Test
    fun `pauses and resumes with the local player`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        assertThat(c.onLocal("a", false, 5_000, 5_000)).containsExactly(MirrorCommand.Pause)
        assertThat(c.onLocal("a", true, 5_000, 20_000))
            .containsExactly(MirrorCommand.Resume, MirrorCommand.Seek(5_000)).inOrder()
    }

    @Test
    fun `a local seek is followed`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        assertThat(c.onLocal("a", true, 60_000, 4_000)).containsExactly(MirrorCommand.Seek(60_000))
    }

    @Test
    fun `drift beyond tolerance is corrected`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000) // play from 3 000
        // The remote reports 3 s while PixlAudio is at 20 s.
        val out = c.onRemoteState(uriA, paused = false, positionMs = 3_000, nowMs = 20_000)
        assertThat(out).containsExactly(MirrorCommand.Seek(20_000))
        assertThat(c.tick(21_000)).isEmpty() // cooldown
    }

    @Test
    fun `a playback the controller did not ask for is paused at once`() {
        val c = ready()
        assertThat(c.onRemoteState(uriB, paused = false, positionMs = 0, nowMs = 1_000))
            .containsExactly(MirrorCommand.Pause)
    }

    @Test
    fun `when Spotify moves away the mirror yields until the next song`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        c.onRemoteGone(20_000)
        assertThat(c.tick(30_000)).isEmpty()
        c.onLocal("b", true, 0, 40_000)
        assertThat(c.tick(44_000)).containsExactly(MirrorCommand.Play("b", uriB, 4_000))
    }

    @Test
    fun `busy on another device means stay out of that song`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        c.onPlayFailed("a", busyElsewhere = true, nowMs = 3_500)
        assertThat(c.tick(60_000)).isEmpty()
    }

    @Test
    fun `a failed play is retried after the backoff`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        c.onPlayFailed("a", busyElsewhere = false, nowMs = 3_500)
        assertThat(c.tick(10_000)).isEmpty()
        assertThat(c.tick(40_000)).containsExactly(MirrorCommand.Play("a", uriA, 40_000))
    }

    @Test
    fun `a silence violation pauses and switches the mirror off for good`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        assertThat(c.onSilenceViolation()).containsExactly(MirrorCommand.Pause)
        assertThat(c.failedClosed).isTrue()
        c.onLocal("b", true, 0, 10_000)
        assertThat(c.tick(20_000)).isEmpty()
        // And anything that still plays is paused.
        assertThat(c.onRemoteState(uriA, paused = false, positionMs = 0, nowMs = 21_000))
            .containsExactly(MirrorCommand.Pause)
    }

    @Test
    fun `not allowed (Connect, cast, private, off) stops the mirror`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        assertThat(c.setAllowed(false, 4_000)).containsExactly(MirrorCommand.Pause)
        assertThat(c.tick(10_000)).isEmpty()
    }

    @Test
    fun `paused by someone else means yield`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        c.onRemoteState(uriA, paused = true, positionMs = 8_000, nowMs = 20_000)
        assertThat(c.isMirroring).isFalse()
        assertThat(c.tick(25_000)).isEmpty()
    }

    @Test
    fun `stopping playback pauses the mirror`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        assertThat(c.onLocal(null, false, 0, 5_000)).containsExactly(MirrorCommand.Pause)
    }

    @Test
    fun `resuming when the mirror device went inactive re-sends Play instead of yielding`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000) // Play sent at 3s
        c.onLocal("a", false, 15_000, 15_000) // paused for 45s
        assertThat(c.onLocal("a", true, 15_000, 60_000))
            .containsExactly(MirrorCommand.Resume, MirrorCommand.Seek(15_000)).inOrder()
        // Resume notices getCurrentState() == null and emits gone right away.
        assertThat(c.onRemoteGone(60_100)).isEmpty() // waits startDelayMs from resume
        assertThat(c.tick(63_500)).containsExactly(MirrorCommand.Play("a", uriA, 18_500))
    }

    @Test
    fun `relinked track URI does not pause itself after the grace window`() {
        val c = ready()
        val relinked = "spotify:track:1111111111111111111111"
        c.onLocal("a", true, 0, 0)
        c.tick(3_000)
        // Initial state carries linked_from = uriA.
        assertThat(c.onRemoteState(relinked, paused = false, positionMs = 3_500, nowMs = 3_500, linkedUri = uriA)).isEmpty()
        // Later poll omits linked_from after playGraceMs has elapsed: still recognized as our track.
        assertThat(c.onRemoteState(relinked, paused = false, positionMs = 20_000, nowMs = 20_000, linkedUri = null)).isEmpty()
        assertThat(c.isMirroring).isTrue()
    }

    @Test
    fun `onPlayDispatched extends the grace window past network and transfer latency`() {
        val c = ready()
        c.onLocal("a", true, 0, 0)
        c.tick(3_000) // Play started at 3s
        c.onPlayDispatched("a", 8_000) // network + transfer finished at 8s
        // Initial paused=true while EME buffers at 16s is still inside grace (8s + 12s = 20s).
        c.onRemoteState(uriA, paused = true, positionMs = 8_000, nowMs = 16_000)
        assertThat(c.isMirroring).isTrue()
    }

    @Test
    fun `delayed report from the previous track during skip grace is not adopted as the new track`() {
        val c = ready()
        val relinkedB = "spotify:track:2222222222222222222222"
        c.onLocal("a", true, 0, 0)
        c.tick(3_000) // Play a
        c.onLocal("b", true, 0, 10_000) // Skip to b
        assertThat(c.tick(13_000)).containsExactly(MirrorCommand.Play("b", uriB, 3_000))
        // Delayed report from song a arrives during song b's grace window.
        assertThat(c.onRemoteState(uriA, paused = false, positionMs = 13_000, nowMs = 13_500)).isEmpty()
        // Then song b starts with a relinked URI (without linked_from): it should be adopted cleanly.
        assertThat(c.onRemoteState(relinkedB, paused = false, positionMs = 4_000, nowMs = 14_000)).isEmpty()
        // After grace expires, song b continues mirroring without pausing itself.
        assertThat(c.onRemoteState(relinkedB, paused = false, positionMs = 20_000, nowMs = 30_000)).isEmpty()
        assertThat(c.isMirroring).isTrue()
    }
}
