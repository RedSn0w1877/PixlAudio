package com.theveloper.pixelplay.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SavingCountTest {
    private val count = SavingCount()
    private fun waiting(id: String) = SavingCount.Song(id, isFinished = false, isRunning = false, failed = false)
    private fun running(id: String) = SavingCount.Song(id, isFinished = false, isRunning = true, failed = false)
    private fun saved(id: String) = SavingCount.Song(id, isFinished = true, isRunning = false, failed = false)
    private fun failed(id: String) = SavingCount.Song(id, isFinished = true, isRunning = false, failed = true)

    @Test
    fun `counts up to the last song and says so`() {
        assertThat(count.after(listOf(running("a"), waiting("b"), waiting("c")))).isEqualTo(SavingCount.Now.Running(1, 3))
        assertThat(count.after(listOf(saved("a"), running("b"), waiting("c")))).isEqualTo(SavingCount.Now.Running(2, 3))
        assertThat(count.after(listOf(saved("a"), saved("b"), running("c")))).isEqualTo(SavingCount.Now.Running(3, 3))
        assertThat(count.after(listOf(saved("a"), saved("b"), saved("c")))).isEqualTo(SavingCount.Now.Done(3, 3))
        // The same old answers again are no news.
        assertThat(count.after(listOf(saved("a"), saved("b"), saved("c")))).isEqualTo(SavingCount.Now.Quiet)
    }

    @Test
    fun `songs of another day are not counted`() {
        assertThat(count.after(listOf(saved("old"), failed("older")))).isEqualTo(SavingCount.Now.Quiet)
        assertThat(count.after(listOf(saved("old"), running("new")))).isEqualTo(SavingCount.Now.Running(1, 1))
        assertThat(count.after(listOf(saved("old"), saved("new")))).isEqualTo(SavingCount.Now.Done(1, 1))
    }

    @Test
    fun `songs added meanwhile belong to it, failed ones are not called saved`() {
        count.after(listOf(running("a")))
        assertThat(count.after(listOf(saved("a"), running("b"), waiting("c")))).isEqualTo(SavingCount.Now.Running(2, 3))
        assertThat(count.after(listOf(saved("a"), failed("b"), saved("c")))).isEqualTo(SavingCount.Now.Done(2, 3))
    }

    @Test
    fun `says nothing while it waits for a network, or when nothing was saved`() {
        assertThat(count.after(listOf(waiting("a")))).isEqualTo(SavingCount.Now.Quiet)
        assertThat(count.after(listOf(running("a")))).isEqualTo(SavingCount.Now.Running(1, 1))
        assertThat(count.after(listOf(failed("a")))).isEqualTo(SavingCount.Now.Quiet)
    }

    @Test
    fun `one that was taken out of the queue does not hold it up`() {
        count.after(listOf(running("a"), waiting("b")))
        assertThat(count.after(listOf(saved("a")))).isEqualTo(SavingCount.Now.Done(2, 2))
    }
}
