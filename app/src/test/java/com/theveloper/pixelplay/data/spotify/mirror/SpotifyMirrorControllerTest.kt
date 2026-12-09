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
}
