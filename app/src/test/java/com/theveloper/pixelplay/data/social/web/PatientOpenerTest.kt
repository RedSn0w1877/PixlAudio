package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PatientOpenerTest {
    private var clock = 0L
    private var tries = 0
    private var works = false
    private var paused = 0L
    private val opener = PatientOpener(
        open = { tries++; if (works) "store" else throw IllegalStateException("keystore") },
        pause = { paused += it },
        now = { clock },
    )

    @Test
    fun `a stumble is over at the second try, with a breath in between`() {
        val second = PatientOpener(open = { if (++tries == 1) error("keystore") else "store" }, pause = { paused += it }, now = { clock })
        assertThat(second.get()).isEqualTo("store")
        assertThat(paused).isGreaterThan(0L)
        second.get()
        assertThat(tries).isEqualTo(2)
    }

    @Test
    fun `a failure is not the last word, and nobody hammers`() {
        repeat(20) { assertThat(opener.get()).isNull() }
        assertThat(tries).isEqualTo(PatientOpener.TRIES)
        assertThat(opener.gaveUp).isFalse()
        works = true
        clock += PatientOpener.FIRST_WAIT_MS
        assertThat(opener.get()).isEqualTo("store")
        assertThat(opener.gaveUp).isFalse()
    }

    @Test
    fun `after enough rounds it is taken for broken`() {
        repeat(PatientOpener.ROUNDS) { opener.get(); clock += 10 * 60_000L }
        assertThat(opener.gaveUp).isTrue()
        val before = tries
        opener.get()
        assertThat(tries).isEqualTo(before)
    }
}
