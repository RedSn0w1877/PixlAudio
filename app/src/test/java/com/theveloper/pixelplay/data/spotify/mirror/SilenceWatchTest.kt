package com.theveloper.pixelplay.data.spotify.mirror

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SilenceWatchTest {

    @Test
    fun `a loud element is a violation at once`() {
        val w = SilenceWatch()
        assertThat(w.onReport(playing = 1, loud = 1, nowMs = 0)).isTrue()
    }

    @Test
    fun `confirmed silent playback is fine`() {
        val w = SilenceWatch()
        w.onRemotePlaying(0)
        for (t in 0L..20_000L step 2_000L) {
            assertThat(w.onReport(playing = 1, loud = 0, nowMs = t)).isFalse()
            assertThat(w.check(t)).isFalse()
        }
    }

    @Test
    fun `playing without any confirmation fails closed`() {
        val w = SilenceWatch()
        w.onRemotePlaying(0)
        w.onReport(playing = 0, loud = 0, nowMs = 2_000) // a frame with nothing playing proves nothing
        assertThat(w.check(11_000)).isFalse()
        assertThat(w.check(12_500)).isTrue()
    }

    @Test
    fun `confirmations that stop arriving fail closed`() {
        val w = SilenceWatch()
        w.onRemotePlaying(0)
        w.onReport(playing = 1, loud = 0, nowMs = 1_000)
        assertThat(w.check(12_500)).isFalse()
        assertThat(w.check(13_500)).isTrue()
    }

    @Test
    fun `nothing to prove while the mirror is stopped`() {
        val w = SilenceWatch()
        w.onRemotePlaying(0)
        w.onRemoteStopped()
        assertThat(w.check(60_000)).isFalse()
    }
}
