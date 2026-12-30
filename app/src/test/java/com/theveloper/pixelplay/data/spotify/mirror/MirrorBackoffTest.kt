package com.theveloper.pixelplay.data.spotify.mirror

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class MirrorBackoffTest {

    @Test
    fun `doubles up to the maximum and starts over after a reset`() {
        val b = MirrorBackoff(1_000, 10_000) { 0.5 }
        assertThat(List(6) { b.next() }).containsExactly(1_000L, 2_000L, 4_000L, 8_000L, 10_000L, 10_000L).inOrder()
        b.reset()
        assertThat(b.next()).isEqualTo(1_000L)
    }

    @Test
    fun `jitter stays within a fifth, also after very many failures`() {
        var r = 0.0
        val b = MirrorBackoff(1_000, 60_000) { r }
        assertThat(b.next()).isEqualTo(800L)
        r = 0.999
        repeat(100) { assertThat(b.next()).isAtMost(72_000L) }
    }
}
