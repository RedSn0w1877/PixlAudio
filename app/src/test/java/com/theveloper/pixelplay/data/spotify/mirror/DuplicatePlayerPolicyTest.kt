package com.theveloper.pixelplay.data.spotify.mirror

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class DuplicatePlayerPolicyTest {
    private fun sharing(vararg titles: String) = DuplicatePlayerPolicy().apply { titles.forEach(::onMirror) }

    @Test
    fun `hides only the echo of the shared song`() {
        val p = sharing("Song A")
        assertThat(p.mayHide("Song A")).isTrue()
        assertThat(p.mayHide(" song a ")).isTrue()
        assertThat(p.mayHide("Something else")).isFalse()
        assertThat(p.mayHide(null)).isFalse()
    }

    @Test
    fun `hides nothing while the mirror shares nothing`() {
        assertThat(DuplicatePlayerPolicy().mayHide("Song A")).isFalse()
    }

    /** One account plays in one place: Spotify started anywhere takes the playback from the silent player. */
    @Test
    fun `the listener starting Spotify brings the card back at once, the same song's too`() {
        val p = sharing("Song A")
        p.onMirror(null)
        assertThat(p.mayHide("Song A")).isFalse()
        assertThat(p.mustRestore("Song A", 0)).isTrue()
    }

    @Test
    fun `a card that lags one song behind stays hidden`() {
        val p = sharing("Song A", "Song B")
        assertThat(p.mustRestore("Song A", 0)).isFalse()
        assertThat(p.mustRestore("Song A", 60_000)).isFalse()
    }

    @Test
    fun `another song comes back after a moment, unless it was only a glitch`() {
        val p = sharing("Song A")
        assertThat(p.mustRestore("Other", 0)).isFalse()
        assertThat(p.mustRestore("Song A", 5_000)).isFalse()
        assertThat(p.mustRestore("Other", 9_000)).isFalse()
        assertThat(p.mustRestore("Other", 9_000 + DuplicatePlayerPolicy.MISMATCH_GRACE_MS)).isTrue()
    }
}
