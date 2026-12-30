package com.theveloper.pixelplay.data.service.player

import org.junit.jupiter.api.Assertions.assertNull
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Every song is a Spotify stream now: between a tap and the first audio the player is BUFFERING,
 * and after a failed resolve it is IDLE. The transport commands must still do something visible.
 */
class PlayerTransportTest {

    private class FakePlayer(
        var state: Int,
        var playWhenReady: Boolean,
        var itemCount: Int = 3,
        var positionMs: Long = 0L,
        var seekable: Boolean = true,
        var mediaId: String = "song",
    ) {
        val player: Player = mockk(relaxed = true) {
            every { playbackState } answers { state }
            every { this@mockk.playWhenReady } answers { this@FakePlayer.playWhenReady }
            every { mediaItemCount } answers { itemCount }
            every { currentPosition } answers { positionMs }
            every { currentMediaItem } answers { MediaItem.Builder().setMediaId(mediaId).build() }
            every { isCommandAvailable(Player.COMMAND_SEEK_IN_CURRENT_MEDIA_ITEM) } answers { seekable }
        }
    }

    // ---- play / pause -------------------------------------------------------------------

    @Test
    fun `pause works while the song is still loading`() {
        val fake = FakePlayer(Player.STATE_BUFFERING, playWhenReady = true)

        val nowPlaying = PlayerTransport.togglePlayPause(fake.player)

        assertFalse(nowPlaying)
        verify(exactly = 1) { fake.player.pause() }
        verify(exactly = 0) { fake.player.play() }
    }

    @Test
    fun `pause works while playing`() {
        val fake = FakePlayer(Player.STATE_READY, playWhenReady = true)

        PlayerTransport.togglePlayPause(fake.player)

        verify(exactly = 1) { fake.player.pause() }
    }

    @Test
    fun `play after a pause just plays`() {
        val fake = FakePlayer(Player.STATE_READY, playWhenReady = false)

        val nowPlaying = PlayerTransport.togglePlayPause(fake.player)

        assertTrue(nowPlaying)
        verify(exactly = 0) { fake.player.prepare() }
        verify(exactly = 1) { fake.player.play() }
    }

    @Test
    fun `play on a player that stopped after a failed song prepares it first`() {
        val fake = FakePlayer(Player.STATE_IDLE, playWhenReady = true)

        PlayerTransport.togglePlayPause(fake.player)

        // IDLE counts as "not playing" even though playWhenReady is still set: retry, never pause.
        verifyOrder {
            fake.player.prepare()
            fake.player.play()
        }
        verify(exactly = 0) { fake.player.pause() }
    }

    @Test
    fun `play at the end of the queue restarts from the beginning of the current song`() {
        val fake = FakePlayer(Player.STATE_ENDED, playWhenReady = true)

        PlayerTransport.togglePlayPause(fake.player)

        verifyOrder {
            fake.player.seekToDefaultPosition()
            fake.player.play()
        }
    }

    @Test
    fun `an empty idle player is not prepared`() {
        val fake = FakePlayer(Player.STATE_IDLE, playWhenReady = false, itemCount = 0)

        PlayerTransport.play(fake.player)

        verify(exactly = 0) { fake.player.prepare() }
    }

    @Test
    fun `play intent covers loading and playing only`() {
        assertTrue(PlayerTransport.isPlayIntent(FakePlayer(Player.STATE_BUFFERING, true).player))
        assertTrue(PlayerTransport.isPlayIntent(FakePlayer(Player.STATE_READY, true).player))
        assertFalse(PlayerTransport.isPlayIntent(FakePlayer(Player.STATE_READY, false).player))
        assertFalse(PlayerTransport.isPlayIntent(FakePlayer(Player.STATE_IDLE, true).player))
        assertFalse(PlayerTransport.isPlayIntent(FakePlayer(Player.STATE_ENDED, true).player))
    }

    // ---- skipping -----------------------------------------------------------------------

    @Test
    fun `next on an idle player prepares it so the next song actually plays`() {
        val fake = FakePlayer(Player.STATE_IDLE, playWhenReady = true)

        PlayerTransport.skipNext(fake.player)

        verifyOrder {
            fake.player.prepare()
            fake.player.seekToNext()
        }
    }

    @Test
    fun `previous restarts the song after ten seconds and goes back before that`() {
        val late = FakePlayer(Player.STATE_READY, playWhenReady = true, positionMs = 30_000L)
        PlayerTransport.skipPrevious(late.player)
        verify(exactly = 1) { late.player.seekTo(0L) }
        verify(exactly = 0) { late.player.seekToPrevious() }

        val early = FakePlayer(Player.STATE_READY, playWhenReady = true, positionMs = 4_000L)
        PlayerTransport.skipPrevious(early.player)
        verify(exactly = 1) { early.player.seekToPrevious() }
        verify(exactly = 0) { early.player.seekTo(any<Long>()) }
    }

    // ---- seeking ------------------------------------------------------------------------

    @Test
    fun `seek on a ready song is applied at once`() {
        val fake = FakePlayer(Player.STATE_READY, playWhenReady = true, seekable = true)
        val pending = PendingSeek()

        val applied = PlayerTransport.seekInCurrent(fake.player, 42_000L, pending)

        assertTrue(applied)
        assertFalse(pending.isHeld)
        verify(exactly = 1) { fake.player.seekTo(42_000L) }
    }

    @Test
    fun `seek on a song that is still loading is held and lands when it is ready`() {
        val fake = FakePlayer(Player.STATE_BUFFERING, playWhenReady = true, seekable = false)
        val pending = PendingSeek()

        val applied = PlayerTransport.seekInCurrent(fake.player, 90_000L, pending)

        assertFalse(applied)
        assertTrue(pending.isHeld)
        verify(exactly = 0) { fake.player.seekTo(any<Long>()) }

        // Still buffering: nothing yet.
        assertFalse(pending.applyIfReady(fake.player))

        // The stream became seekable and ready.
        fake.state = Player.STATE_READY
        fake.seekable = true
        assertTrue(pending.applyIfReady(fake.player))
        assertFalse(pending.isHeld)
        verify(exactly = 1) { fake.player.seekTo(90_000L) }
    }

    @Test
    fun `a held seek is dropped when the song changed meanwhile`() {
        val fake = FakePlayer(Player.STATE_BUFFERING, playWhenReady = true, seekable = false, mediaId = "a")
        val pending = PendingSeek()
        PlayerTransport.seekInCurrent(fake.player, 10_000L, pending)

        fake.mediaId = "b"
        fake.state = Player.STATE_READY
        fake.seekable = true

        assertFalse(pending.applyIfReady(fake.player))
        assertFalse(pending.isHeld)
        verify(exactly = 0) { fake.player.seekTo(any<Long>()) }
    }

    @Test
    fun `seek on an idle player prepares it and is held until seekable`() {
        val fake = FakePlayer(Player.STATE_IDLE, playWhenReady = true, seekable = false)
        val pending = PendingSeek()

        PlayerTransport.seekInCurrent(fake.player, 5_000L, pending)

        verify(exactly = 1) { fake.player.prepare() }
        assertTrue(pending.isHeld)
    }

    @Test
    fun `a negative seek target is clamped to the start`() {
        val fake = FakePlayer(Player.STATE_READY, playWhenReady = true)

        PlayerTransport.seekInCurrent(fake.player, -500L)

        verify(exactly = 1) { fake.player.seekTo(0L) }
    }
}

class PlaybackErrorSkipPolicyTest {
    private val retry = PlaybackErrorSkipPolicy.Decision.RETRY_CURRENT
    private val skip = PlaybackErrorSkipPolicy.Decision.SKIP_TO_NEXT
    private val stop = PlaybackErrorSkipPolicy.Decision.STOP
    private val leave = PlaybackErrorSkipPolicy.Decision.LEAVE

    @Test
    fun `a song that never started is skipped`() {
        assertEquals(skip, PlaybackErrorSkipPolicy().onError(nowMs = 1_000L, hasNext = true, mediaId = "a", positionMs = 0L))
    }

    @Test
    fun `the last song of the queue stops instead of skipping`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(stop, policy.onError(nowMs = 1_000L, hasNext = false, mediaId = "a"))
        assertFalse(policy.isGeneralTrouble)
    }

    @Test
    fun `when the next song can't be had either, playback stops on the one the trouble began with`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(skip, policy.onError(1_000L, true, "a", 0L, index = 4))
        policy.onSkipped("b")
        assertEquals(stop, policy.onError(9_000L, true, "b", 0L, index = 5))
        assertTrue(policy.isGeneralTrouble)
        assertEquals(PlaybackErrorSkipPolicy.Spot("a", 4, 0L), policy.takeWayBack())
        assertNull(policy.takeWayBack())

        // Play again, and still nothing: the queue stays where it is.
        assertEquals(stop, policy.onError(20_000L, true, "a", 0L, index = 4))
        assertNull(policy.takeWayBack())
    }

    /** 23 December 2026, on the phone: every song broke off after 58 s, and the queue ran on for minutes. */
    @Test
    fun `songs that each break off after a minute stop the queue as well`() {
        val policy = PlaybackErrorSkipPolicy()
        policy.onPlaybackStarted(0L)
        assertEquals(retry, policy.onError(58_000L, true, "a", 58_000L, index = 0))
        assertEquals(skip, policy.onError(60_000L, true, "a", 58_000L, index = 0))
        policy.onSkipped("b")
        policy.onPlaybackStarted(61_000L)
        assertEquals(retry, policy.onError(119_000L, true, "b", 58_000L, index = 1))
        assertEquals(stop, policy.onError(121_000L, true, "b", 58_000L, index = 1))
        assertEquals(PlaybackErrorSkipPolicy.Spot("a", 0, 58_000L), policy.takeWayBack())
    }

    @Test
    fun `a song that plays on ends the count`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(skip, policy.onError(1_000L, true, "a"))
        policy.onSkipped("b")
        policy.onPlaybackStarted(2_000L)
        // Paused and resumed in between: it is still the same stretch without trouble.
        policy.onPlaybackStarted(80_000L)
        assertEquals(skip, policy.onError(200_000L, true, "c"))
        assertFalse(policy.isGeneralTrouble)
    }

    @Test
    fun `where the listener went meanwhile is where they stay`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(skip, policy.onError(1_000L, true, "a", 0L, index = 4))
        policy.onSkipped("b")
        assertEquals(stop, policy.onError(9_000L, true, "their own pick", 0L, index = 11))
        assertNull(policy.takeWayBack())
    }

    @Test
    fun `offline a song that was playing waits where it is`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(stop, policy.onError(1_000L, true, "a", 50_000L, index = 2, online = false))
        assertNull(policy.takeWayBack())
    }

    @Test
    fun `also when the song before it had been skipped`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(skip, policy.onError(1_000L, true, "a", 0L, index = 1, online = false))
        policy.onSkipped("b")
        policy.onPlaybackStarted(2_000L)
        assertEquals(stop, policy.onError(52_000L, true, "b", 50_000L, index = 2, online = false))
        assertNull(policy.takeWayBack())
    }

    @Test
    fun `one song tried twice says nothing about the others`() {
        val policy = PlaybackErrorSkipPolicy()
        repeat(2) { assertEquals(stop, policy.onError(1_000L + it * 20_000L, false, "a", 0L)) }
        assertFalse(policy.isGeneralTrouble)
    }

    @Test
    fun `offline the next few songs get a chance, one of them may be on the phone`() {
        val policy = PlaybackErrorSkipPolicy()
        for (song in 0 until 5) {
            assertEquals(skip, policy.onError(1_000L + song, true, "s$song", 0L, index = song, online = false))
            policy.onSkipped("s${song + 1}")
        }
        assertEquals(stop, policy.onError(2_000L, true, "s5", 0L, index = 5, online = false))
        assertEquals(PlaybackErrorSkipPolicy.Spot("s0", 0, 0L), policy.takeWayBack())
    }

    @Test
    fun `while nobody waits for sound nothing moves, and it doesn't count`() {
        val policy = PlaybackErrorSkipPolicy()
        repeat(3) { assertEquals(leave, policy.onError(1_000L * it, true, "a", 50_000L, wanted = false)) }
        assertEquals(skip, policy.onError(5_000L, true, "a", 0L))
    }

    @Test
    fun `old failures fall out of the window`() {
        val policy = PlaybackErrorSkipPolicy(maxConsecutiveSkips = 1, windowMs = 60_000L)
        assertEquals(skip, policy.onError(0L, true, "a"))
        assertEquals(skip, policy.onError(120_000L, true, "b"))
    }

    @Test
    fun `failures that each took minutes still add up`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(listOf(skip, stop, stop), List(3) { policy.onError(it * 130_000L, true, "s$it") })
    }

    @Test
    fun `a song whose sources all take minutes to fail is not prepared for ever`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(retry, policy.onError(0L, true, "a", 0L, newSource = true))
        assertEquals(skip, policy.onError(130_000L, true, "a", 0L, newSource = true))
    }

    @Test
    fun `a song whose address failed is prepared again at once, but not over and over`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(retry, policy.onError(0L, true, "a", 0L, newSource = true))
        assertEquals(skip, policy.onError(5_000L, true, "a", 0L, newSource = true))
        assertEquals(retry, policy.onError(6_000L, true, "b", 0L, newSource = true))
        // Paused for hours: the addresses lapsed once more.
        assertEquals(retry, policy.onError(7_200_000L, false, "a", 0L, newSource = true))
    }

    @Test
    fun `a song that played for a while is retried in place once, then skipped`() {
        val policy = PlaybackErrorSkipPolicy()
        assertEquals(retry, policy.onError(nowMs = 1_000L, hasNext = true, mediaId = "a", positionMs = 47_000L))
        assertEquals(skip, policy.onError(nowMs = 2_000L, hasNext = true, mediaId = "a", positionMs = 48_000L))
    }

    @Test
    fun `a long song may lose its stream more than once`() {
        val policy = PlaybackErrorSkipPolicy()
        policy.onPlaybackStarted(0L)
        assertEquals(retry, policy.onError(300_000L, true, "a", 300_000L))
        policy.onPlaybackStarted(301_000L)
        assertEquals(retry, policy.onError(600_000L, true, "a", 598_000L))
    }

    @Test
    fun `a different song gets its own in-place retry`() {
        val policy = PlaybackErrorSkipPolicy()
        policy.onError(1_000L, true, "a", 47_000L)
        assertEquals(retry, policy.onError(2_000L, true, "b", 30_000L))
    }
}

class QueueAttachGateTest {

    @Test
    fun `skips are not held when no queue is being attached`() {
        val gate = QueueAttachGate()

        assertFalse(gate.deferIfAttaching(QueueAttachGate.Skip.NEXT))
    }

    @Test
    fun `skips tapped while the queue attaches are replayed in order once it is there`() {
        val gate = QueueAttachGate()
        val token = gate.begin()

        assertTrue(gate.deferIfAttaching(QueueAttachGate.Skip.NEXT))
        assertTrue(gate.deferIfAttaching(QueueAttachGate.Skip.NEXT))
        assertTrue(gate.deferIfAttaching(QueueAttachGate.Skip.PREVIOUS))

        assertEquals(
            listOf(QueueAttachGate.Skip.NEXT, QueueAttachGate.Skip.NEXT, QueueAttachGate.Skip.PREVIOUS),
            gate.end(token)
        )
        assertFalse(gate.isAttaching)
        assertFalse(gate.deferIfAttaching(QueueAttachGate.Skip.NEXT))
    }

    @Test
    fun `a superseded attach cannot release or clear the newer one`() {
        val gate = QueueAttachGate()
        val stale = gate.begin()
        val current = gate.begin()
        gate.deferIfAttaching(QueueAttachGate.Skip.NEXT)

        assertEquals(emptyList<QueueAttachGate.Skip>(), gate.end(stale))
        gate.abandon(stale)

        assertTrue(gate.isAttaching)
        assertEquals(listOf(QueueAttachGate.Skip.NEXT), gate.end(current))
    }

    @Test
    fun `an abandoned attach forgets the held skips`() {
        val gate = QueueAttachGate()
        val token = gate.begin()
        gate.deferIfAttaching(QueueAttachGate.Skip.NEXT)

        gate.abandon(token)

        assertFalse(gate.isAttaching)
        assertEquals(emptyList<QueueAttachGate.Skip>(), gate.end(token))
    }

    @Test
    fun `only a handful of skips are held`() {
        val gate = QueueAttachGate(maxDeferred = 5)
        val token = gate.begin()

        repeat(20) { gate.deferIfAttaching(QueueAttachGate.Skip.NEXT) }

        assertEquals(5, gate.end(token).size)
    }
}
