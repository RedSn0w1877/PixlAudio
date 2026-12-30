package com.theveloper.pixelplay.data.spotify.mirror

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import kotlin.math.abs
import org.junit.jupiter.api.Test

/** [MirrorEngine] in virtual time ([MirrorSim]): one test per thing that can happen to the silent player. */
class MirrorEngineTest {

    private fun MirrorSim.assertInStep() {
        assertThat(engine.state).isEqualTo(MirrorState.PLAYING)
        assertThat(remotePlaying).isTrue()
        assertWithMessage("silent player at $remotePosition, PixlAudio at $localPosition")
            .that(abs(remotePosition - localPosition)).isAtMost(MirrorEngine.DRIFT_MS)
    }

    private fun sharing(song: String = "a", configure: MirrorSim.() -> Unit = {}): MirrorSim = MirrorSim().apply {
        configure()
        on()
        play(song)
        run(10_000)
        assertInStep()
    }

    // ─── The ordinary evening ──────────────────────────────────────────────────────────────────

    @Test
    fun `off does nothing at all`() {
        val s = MirrorSim()
        s.play("a")
        s.run(60_000)
        assertThat(s.engine.state).isEqualTo(MirrorState.OFF)
        assertThat(s.log).isEmpty()
        assertThat(s.engine.nextWakeAtMs).isNull()
    }

    @Test
    fun `plays the song at PixlAudio's position and goes through the states`() {
        val s = sharing()
        assertThat(s.states).containsExactly(MirrorState.READY, MirrorState.STARTING, MirrorState.PLAYING).inOrder()
        assertThat(s.starts).hasSize(1)
        assertThat(s.engine.isSharing).isTrue()
        s.run(150_000)
        s.assertInStep()
        assertThat(s.starts).hasSize(1)
        assertThat(s.count<MirrorEffect.Seek>()).isEqualTo(0)
    }

    @Test
    fun `no page before there is something to play on it`() {
        val s = MirrorSim()
        s.uris = { null }
        s.on()
        s.run(5_000)
        s.play("a")
        s.run(120_000)
        assertThat(s.count<MirrorEffect.StartPage>()).isEqualTo(0)
        assertThat(s.count<MirrorEffect.Resolve>()).isEqualTo(1)
        assertThat(s.engine.state).isEqualTo(MirrorState.READY)
    }

    @Test
    fun `rapid skips start only the song that stays`() {
        val s = sharing()
        for (song in listOf("b", "c", "d", "e")) { s.play(song); s.run(700) }
        s.play("f")
        s.run(8_000)
        assertThat(s.starts.map { it.uri }).containsExactly("uri:a", "uri:f").inOrder()
        assertThat(s.log.map { it.second }).doesNotContain(MirrorEffect.Resolve("b"))
        assertThat(s.remoteUri).isEqualTo("uri:f")
        s.assertInStep()
    }

    @Test
    fun `a gapless change moves on without the shared line flickering`() {
        val s = sharing()
        s.run(100_000)
        s.play("b")
        repeat(80) { s.run(100); assertThat(s.engine.isSharing).isTrue() }
        s.assertInStep()
        assertThat(s.remoteUri).isEqualTo("uri:b")
    }

    @Test
    fun `a crossfade that is called off goes back to the first song`() {
        val s = sharing()
        val at = s.localPosition
        s.play("b") // the incoming player is published
        s.run(1_500)
        s.play("a", at + 1_500) // and taken back
        s.run(10_000)
        assertThat(s.starts.map { it.uri }).containsExactly("uri:a", "uri:a")
        s.assertInStep()
    }

    @Test
    fun `repeat-one starts the song anew each time round`() {
        val s = sharing()
        s.run(200_000 - s.localPosition)
        s.play("a", 0)
        s.run(10_000)
        assertThat(s.starts).hasSize(2)
        s.assertInStep()
    }

    @Test
    fun `seeks are followed, a scrub is one or two jumps`() {
        val s = sharing()
        s.seek(120_000)
        s.run(500)
        assertThat(s.count<MirrorEffect.Seek>()).isEqualTo(1)
        for (i in 1..10) { s.seek(100_000L - i * 5_000); s.run(80) }
        s.run(3_000)
        assertThat(s.count<MirrorEffect.Seek>()).isAtMost(3)
        s.assertInStep()
    }

    @Test
    fun `a seek while the song is still starting is caught up with`() {
        val s = MirrorSim()
        s.on(); s.play("a")
        s.run(4_900) // asked, not playing yet
        s.seek(90_000)
        s.run(5_000)
        s.assertInStep()
    }

    @Test
    fun `a short stall is not passed on`() {
        val s = sharing()
        s.pause(); s.run(400); s.resume(); s.run(5_000)
        assertThat(s.count<MirrorEffect.Pause>()).isEqualTo(0)
        s.assertInStep()
    }

    @Test
    fun `pause and resume keep the same play`() {
        val s = sharing()
        s.pause(); s.run(1_000)
        assertThat(s.engine.state).isEqualTo(MirrorState.PAUSED)
        assertThat(s.remotePlaying).isFalse()
        s.run(MirrorEngine.IDLE_LINGER_MS - 5_000); s.resume(); s.run(3_000)
        s.assertInStep()
        assertThat(s.starts).hasSize(1)
        assertThat(s.count<MirrorEffect.Resume>()).isEqualTo(1)
    }

    @Test
    fun `a long pause lets the page go and coming back starts afresh`() {
        val s = sharing()
        s.pause()
        s.run(MirrorEngine.IDLE_LINGER_MS + 5_000)
        assertThat(s.count<MirrorEffect.StopPage>()).isEqualTo(1)
        assertThat(s.engine.currentPage).isEqualTo(0)
        assertThat(s.engine.nextWakeAtMs).isNull() // nothing to do, no timer
        s.run(3_600_000)
        s.resume(); s.run(8_000)
        s.assertInStep()
        assertThat(s.starts).hasSize(2)
    }

    @Test
    fun `resuming a player Spotify already forgot starts the song again`() {
        val s = sharing()
        s.pause(); s.run(2_000)
        s.remoteSet(null, false, 0)
        s.resume(); s.run(5_000)
        s.assertInStep()
        assertThat(s.starts).hasSize(2)
    }

    @Test
    fun `a faster speed does not cause constant jumps`() {
        val s = MirrorSim()
        s.speed = 1.5f
        s.on(); s.play("a"); s.run(90_000)
        assertThat(s.engine.state).isEqualTo(MirrorState.PLAYING)
        assertThat(s.count<MirrorEffect.Seek>()).isAtMost(3)
    }

    @Test
    fun `not allowed any more stops at once and soon drops the page`() {
        val s = sharing()
        s.send(MirrorEvent.Gate(wanted = true, allowed = false, missingPermission = false, grant = 1))
        assertThat(s.remotePlaying).isFalse()
        assertThat(s.engine.state).isEqualTo(MirrorState.READY)
        s.run(MirrorEngine.NOT_ALLOWED_LINGER_MS + 1_000)
        assertThat(s.engine.currentPage).isEqualTo(0)
        s.on(); s.run(8_000)
        s.assertInStep()
    }

    // ─── Songs that differ on Spotify ──────────────────────────────────────────────────────────

    @Test
    fun `a song without a match stops the last one and the next match goes on`() {
        val s = sharing()
        s.uris = { if (it == "local") null else "uri:$it" }
        s.play("local"); s.run(20_000)
        assertThat(s.remotePlaying).isFalse()
        assertThat(s.engine.state).isEqualTo(MirrorState.READY)
        s.play("b"); s.run(5_000)
        s.assertInStep()
        assertThat(s.count<MirrorEffect.StartPage>()).isEqualTo(1)
    }

    @Test
    fun `a failed lookup is tried again`() {
        val s = MirrorSim()
        s.on(); s.play("a"); s.run(900)
        s.send(MirrorEvent.ResolveFailed("a"))
        s.run(20_000)
        s.assertInStep()
    }

    @Test
    fun `a relinked track is ours, whether or not Spotify says so`() {
        for (reported in listOf(true, false)) {
            val s = sharing { relinkTo = "uri:copy"; relinkIsReported = reported }
            s.remoteLinked = null // later reports leave it out
            s.run(120_000)
            s.assertInStep()
            assertThat(s.starts).hasSize(1)
            assertThat(s.count<MirrorEffect.Pause>()).isEqualTo(0)
        }
    }

    @Test
    fun `a shorter version on Spotify ends quietly and the next song goes on`() {
        val s = sharing { spotifyDurationMs = 60_000 }
        s.run(100_000)
        assertThat(s.remotePlaying).isFalse()
        assertThat(s.starts).hasSize(1)
        assertThat(s.count<MirrorEffect.Resume>()).isEqualTo(0)
        s.spotifyDurationMs = 200_000
        s.play("b"); s.run(6_000)
        s.assertInStep()
    }

    @Test
    fun `seeking back before the end of a shorter version plays it again`() {
        val s = sharing { spotifyDurationMs = 60_000 }
        s.run(80_000)
        s.seek(10_000); s.run(5_000)
        s.assertInStep()
    }

    @Test
    fun `Spotify's own autoplay after the song is stopped`() {
        val s = sharing { spotifyDurationMs = 60_000 }
        s.run(57_000 - s.localPosition)
        s.remoteSet("uri:radio", true, 0); s.report()
        s.run(20_000)
        assertThat(s.remotePlaying).isFalse()
        assertThat(s.starts).hasSize(1)
    }

    @Test
    fun `a song Spotify refuses is given up, the next one is not`() {
        val s = sharing()
        s.startOutcome = { StartOutcome.Failed(songAtFault = true) }
        s.play("b"); s.run(120_000)
        assertThat(s.starts.filter { it.uri == "uri:b" }).hasSize(MirrorEngine.MAX_SONG_FAILURES)
        s.startOutcome = { StartOutcome.Accepted }
        s.play("c"); s.run(8_000)
        s.assertInStep()
    }

    // ─── Someone else at the controls ──────────────────────────────────────────────────────────

    @Test
    fun `a pause from another Spotify client is undone quietly`() {
        val s = sharing()
        s.remoteSet(s.remoteUri, false, s.remotePosition); s.report()
        assertThat(s.engine.state).isEqualTo(MirrorState.RECOVERING)
        s.run(3_000)
        s.assertInStep()
        assertThat(s.starts).hasSize(1) // resumed, not started again
    }

    @Test
    fun `after too many pauses the mirror accepts it until the next song`() {
        val s = sharing()
        repeat(MirrorEngine.MAX_INTERRUPTIONS + 1) {
            s.remoteSet(s.remoteUri, false, s.remotePosition); s.report(); s.run(4_000)
        }
        assertThat(s.remotePlaying).isFalse()
        assertThat(s.engine.state).isEqualTo(MirrorState.YIELDED)
        s.run(60_000)
        assertThat(s.remotePlaying).isFalse()
        s.play("b"); s.run(6_000)
        s.assertInStep()
    }

    @Test
    fun `another song picked in Spotify is the listener's, at once and until the next song`() {
        val s = sharing()
        s.run(20_000)
        val t = s.now
        s.remoteSet("uri:other", true, 0); s.report()
        assertThat(s.remotePlaying).isFalse()
        // Without its player on the phone, Spotify plays where the listener is.
        assertThat(s.engine.currentPage).isEqualTo(0)
        assertThat(s.engine.holdsSpotify).isFalse()
        assertThat(s.engine.title).isNull()
        assertThat(s.engine.state).isEqualTo(MirrorState.YIELDED)
        s.run(100_000)
        assertThat(s.count<MirrorEffect.Start>(since = t)).isEqualTo(0)
        s.play("b"); s.run(10_000)
        s.assertInStep()
    }

    @Test
    fun `play pressed in Spotify while PixlAudio is paused gives Spotify back`() {
        for (uri in listOf("uri:a", "uri:other")) {
            val s = sharing()
            s.pause(); s.run(5_000)
            s.remoteSet(uri, true, 0); s.report()
            assertThat(s.remotePlaying).isFalse()
            assertThat(s.engine.currentPage).isEqualTo(0)
            assertThat(s.engine.title).isNull()
            val t = s.now
            s.run(3_600_000)
            assertThat(s.count<MirrorEffect.StartPage>(since = t)).isEqualTo(0)
            // Play in PixlAudio, and sharing is back.
            s.resume(); s.run(10_000)
            s.assertInStep()
        }
    }

    @Test
    fun `a report that crossed our own pause is not the listener`() {
        val s = sharing()
        s.pause(); s.run(900)
        val page = s.engine.currentPage
        s.send(MirrorEvent.Remote(page, "uri:a", null, paused = false, positionMs = 10_000))
        assertThat(s.engine.currentPage).isEqualTo(page)
        // But that has an end, also when it is reported again and again.
        repeat(4) { s.run(800); s.send(MirrorEvent.Remote(page, "uri:a", null, paused = false, positionMs = 10_000)) }
        assertThat(s.engine.currentPage).isEqualTo(0)
    }

    @Test
    fun `a start that arrives long after it was given up costs neither page nor song`() {
        val s = sharing()
        s.startOutcome = { StartOutcome.RateLimited(30_000) }
        s.play("b"); s.run(10_000)
        val page = s.engine.currentPage
        s.remoteSet("uri:b", true, 0); s.report()
        assertThat(s.remotePlaying).isFalse()
        assertThat(s.engine.currentPage).isEqualTo(page)
        s.startOutcome = { StartOutcome.Accepted }
        s.run(60_000)
        s.assertInStep()
        assertThat(s.count<MirrorEffect.StartPage>()).isEqualTo(1)
    }

    @Test
    fun `a page that outstayed its time while the phone slept goes before anything else`() {
        val s = sharing()
        s.pause(); s.run(5_000)
        val page = s.engine.currentPage
        // The timer that should have dropped it never ran; hours later the listener opens Spotify.
        val later = s.now + 7_200_000
        val effects = s.engine.handle(MirrorEvent.Remote(page, "uri:other", null, paused = false, positionMs = 0), later)
        assertThat(effects).contains(MirrorEffect.StopPage(page))
        assertThat(s.engine.currentPage).isEqualTo(0)
    }

    @Test
    fun `the shared title is always one of ours`() {
        val s = sharing()
        assertThat(s.engine.title).isEqualTo("Title of uri:a")
        s.play("b"); s.run(500)
        // Late, and about the song before.
        s.send(MirrorEvent.Remote(s.engine.currentPage, "uri:x", null, paused = true, positionMs = 0, title = "Someone else's"))
        assertThat(s.engine.title).isNotEqualTo("Someone else's")
        s.run(10_000)
        assertThat(s.engine.title).isEqualTo("Title of uri:b")
        s.pause(); s.run(1_000)
        assertThat(s.engine.title).isEqualTo("Title of uri:b")
    }

    @Test
    fun `a remote seek is corrected`() {
        val s = sharing()
        s.run(20_000)
        s.remoteSet(s.remoteUri, true, 150_000); s.report()
        s.run(2_000)
        s.assertInStep()
    }

    @Test
    fun `real Spotify playback elsewhere is never taken back until it stops`() {
        val s = sharing()
        s.takeOver()
        assertThat(s.engine.state).isEqualTo(MirrorState.YIELDED)
        assertThat(s.engine.holdsSpotify).isFalse()
        val t = s.now
        s.run(100_000); s.play("b"); s.run(150_000); s.play("c"); s.run(60_000)
        assertThat(s.count<MirrorEffect.Start>(since = t)).isEqualTo(0)
        assertThat(s.count<MirrorEffect.Resume>(since = t)).isEqualTo(0)
        assertThat(s.count<MirrorEffect.CheckElsewhere>(since = t)).isAtMost(14) // about one a minute
        s.elsewhere = false
        s.run(90_000)
        s.assertInStep()
    }

    @Test
    fun `a gap between two songs elsewhere is not the end of it`() {
        val s = sharing()
        s.takeOver(); s.run(5_000)
        val t = s.now
        // Quiet for exactly one check.
        s.elsewhere = false
        while (s.count<MirrorEffect.CheckElsewhere>(since = t) == 0) s.run(500)
        s.run(500); s.elsewhere = true
        s.run(120_000)
        assertThat(s.count<MirrorEffect.Start>(since = t)).isEqualTo(0)
    }

    @Test
    fun `Spotify busy before the first song means standing aside`() {
        val s = MirrorSim()
        s.elsewhere = true
        s.on(); s.play("a"); s.run(20_000)
        assertThat(s.engine.state).isEqualTo(MirrorState.YIELDED)
        assertThat(s.remotePlaying).isFalse()
        s.elsewhere = false
        s.run(80_000)
        s.assertInStep()
    }

    @Test
    fun `losing the song with nothing playing elsewhere is recovered`() {
        val s = sharing()
        s.remoteSet(null, false, 0); s.report()
        s.run(8_000)
        s.assertInStep()
        assertThat(s.starts).hasSize(2)
    }

    @Test
    fun `no answer about elsewhere keeps hands off`() {
        val s = sharing()
        s.elsewhereAnswers = false
        val t = s.now
        s.takeOver(); s.run(120_000)
        assertThat(s.count<MirrorEffect.Start>(since = t)).isEqualTo(0)
    }

    @Test
    fun `PixlAudio paused while standing aside asks Spotify nothing`() {
        val s = sharing()
        s.takeOver(); s.run(30_000); s.pause(); s.run(1_000)
        val t = s.now
        s.run(600_000)
        assertThat(s.count<MirrorEffect.CheckElsewhere>(since = t)).isEqualTo(0)
        assertThat(s.engine.nextWakeAtMs).isNull()
    }

    // ─── Things that break ─────────────────────────────────────────────────────────────────────

    @Test
    fun `a page that never comes up is retried ever more slowly, for ever`() {
        val s = MirrorSim()
        s.localDurationMs = 0
        s.pageComesUp = false
        s.on(); s.play("a")
        s.run(3_600_000)
        assertThat(s.engine.state).isAnyOf(MirrorState.RECOVERING, MirrorState.STARTING)
        assertThat(s.count<MirrorEffect.StartPage>()).isIn(8..25)
        s.pageComesUp = true
        s.spotifyDurationMs = 100_000_000
        s.run(400_000)
        s.assertInStep()
    }

    @Test
    fun `a killed renderer is replaced`() {
        val s = sharing()
        val old = s.engine.currentPage
        s.remoteSet(null, false, 0)
        s.send(MirrorEvent.PageFailed(old, PageFailure.BROKEN))
        assertThat(s.engine.state).isEqualTo(MirrorState.RECOVERING)
        s.run(10_000)
        assertThat(s.engine.currentPage).isGreaterThan(old)
        s.assertInStep()
    }

    @Test
    fun `late messages from an old page, start or song change nothing`() {
        val s = sharing()
        val old = s.engine.currentPage
        s.send(MirrorEvent.PageFailed(old, PageFailure.BROKEN)); s.run(10_000)
        s.assertInStep()
        val effects = s.log.size
        s.send(MirrorEvent.PageReady(old, "stale"))
        s.send(MirrorEvent.PageNotReady(old))
        s.send(MirrorEvent.PageFailed(old, PageFailure.ACCOUNT))
        s.send(MirrorEvent.RemoteGone(old))
        s.send(MirrorEvent.Remote(old, "uri:x", null, false, 0))
        s.send(MirrorEvent.Started(1, StartOutcome.PlayerLost))
        s.send(MirrorEvent.Elsewhere(99, ElsewhereAnswer.PLAYING))
        s.send(MirrorEvent.AuthRefreshed(old, AuthRefresh.SIGNED_OUT))
        s.send(MirrorEvent.Resolved("long gone", "uri:gone"))
        assertThat(s.log).hasSize(effects)
        s.assertInStep()
    }

    @Test
    fun `a start that lands after the song was paused is stopped`() {
        val s = MirrorSim()
        s.on(); s.play("a"); s.run(4_500)
        val attempt = s.starts.single().attempt
        s.pause(); s.run(5_000)
        val t = s.now
        s.send(MirrorEvent.Started(attempt, StartOutcome.Accepted))
        assertThat(s.count<MirrorEffect.Pause>(since = t)).isEqualTo(1)
    }

    @Test
    fun `offline for a moment keeps the play going`() {
        val s = sharing()
        val page = s.engine.currentPage
        s.send(MirrorEvent.PageNotReady(page)); s.send(MirrorEvent.NetworkChanged)
        s.run(8_000)
        s.send(MirrorEvent.PageReady(page, "device-$page"))
        s.run(20_000)
        s.assertInStep()
        assertThat(s.starts).hasSize(1)
        assertThat(s.count<MirrorEffect.StartPage>()).isEqualTo(1)
    }

    @Test
    fun `offline for long replaces the page`() {
        val s = sharing()
        s.send(MirrorEvent.PageNotReady(s.engine.currentPage))
        s.run(40_000)
        s.assertInStep()
        assertThat(s.count<MirrorEffect.StartPage>()).isEqualTo(2)
    }

    @Test
    fun `a new network cuts the wait short`() {
        val s = MirrorSim()
        s.localDurationMs = 0; s.spotifyDurationMs = 100_000_000
        s.pageComesUp = false
        s.on(); s.play("a"); s.run(1_200_000)
        while (s.engine.currentPage != 0) s.run(1_000)
        s.pageComesUp = true
        s.send(MirrorEvent.NetworkChanged)
        s.run(8_000)
        s.assertInStep()
    }

    @Test
    fun `a sign-in refresh in the middle of a song carries on`() {
        val s = sharing()
        s.send(MirrorEvent.PageFailed(s.engine.currentPage, PageFailure.AUTH))
        s.run(10_000)
        s.assertInStep()
        assertThat(s.count<MirrorEffect.RefreshAuth>()).isEqualTo(1)
    }

    /** Without a network the player calls everything a failed sign-in. */
    @Test
    fun `outages in a row never ask the listener to sign in again`() {
        val s = sharing { authAnswer = AuthRefresh.UNREACHABLE; localDurationMs = 0; spotifyDurationMs = 100_000_000 }
        repeat(6) {
            s.send(MirrorEvent.PageFailed(s.engine.currentPage, PageFailure.AUTH))
            while (s.engine.currentPage == 0 || !s.engine.isSharing || !s.remotePlaying) s.run(1_000)
            s.run(10_000)
        }
        s.assertInStep()
        assertThat(s.states).doesNotContain(MirrorState.NEEDS_RECONNECT)
    }

    @Test
    fun `a sign-in that is over asks to reconnect, and reconnecting carries on`() {
        val s = sharing { authAnswer = AuthRefresh.SIGNED_OUT }
        s.send(MirrorEvent.PageFailed(s.engine.currentPage, PageFailure.AUTH))
        s.run(5_000)
        assertThat(s.engine.state).isEqualTo(MirrorState.NEEDS_RECONNECT)
        assertThat(s.engine.currentPage).isEqualTo(0)
        s.send(MirrorEvent.Gate(wanted = true, allowed = true, missingPermission = false, grant = 2))
        s.run(8_000)
        s.assertInStep()
    }

    @Test
    fun `a missing permission shows as reconnect and starts nothing`() {
        val s = MirrorSim()
        s.send(MirrorEvent.Gate(wanted = true, allowed = true, missingPermission = true, grant = 1))
        s.play("a"); s.run(30_000)
        assertThat(s.engine.state).isEqualTo(MirrorState.NEEDS_RECONNECT)
        assertThat(s.log).isEmpty()
    }

    @Test
    fun `404 brings a new page`() {
        val s = MirrorSim()
        var first = true
        s.startOutcome = { if (first) { first = false; StartOutcome.PlayerLost } else StartOutcome.Accepted }
        s.on(); s.play("a"); s.run(15_000)
        assertThat(s.count<MirrorEffect.StartPage>()).isEqualTo(2)
        s.assertInStep()
    }

    @Test
    fun `429 waits as long as Spotify asked`() {
        val s = MirrorSim()
        var first = true
        s.startOutcome = { if (first) { first = false; StartOutcome.RateLimited(30_000) } else StartOutcome.Accepted }
        s.on(); s.play("a"); s.run(20_000)
        assertThat(s.engine.state).isEqualTo(MirrorState.RECOVERING)
        s.play("b"); s.run(10_000) // skipping does not get around it
        assertThat(s.starts).hasSize(1)
        s.run(15_000)
        s.assertInStep()
    }

    @Test
    fun `5xx backs off and never gives the song up`() {
        val s = MirrorSim()
        s.localDurationMs = 0; s.spotifyDurationMs = 100_000_000
        s.startOutcome = { StartOutcome.Failed(songAtFault = false) }
        s.on(); s.play("a"); s.run(600_000)
        assertThat(s.starts.size).isIn(6..14)
        s.startOutcome = { StartOutcome.Accepted }
        s.run(150_000)
        s.assertInStep()
    }

    @Test
    fun `a start nobody answers is tried again`() {
        val s = MirrorSim()
        var first = true
        s.startOutcome = { if (first) { first = false; null } else StartOutcome.Accepted }
        s.on(); s.play("a"); s.run(60_000)
        s.assertInStep()
    }

    @Test
    fun `accepted but never playing gets a new page`() {
        val s = MirrorSim()
        s.playerObeys = false
        s.on(); s.play("a"); s.run(25_000)
        assertThat(s.count<MirrorEffect.StopPage>()).isEqualTo(1)
        s.playerObeys = true
        s.run(40_000)
        s.assertInStep()
    }

    @Test
    fun `Spotify started elsewhere before ours was confirmed wins`() {
        val s = MirrorSim()
        s.playerObeys = false
        s.on(); s.play("a"); s.run(6_000)
        s.takeOver(); s.run(60_000)
        assertThat(s.engine.state).isEqualTo(MirrorState.YIELDED)
        assertThat(s.starts).hasSize(1)
        assertThat(s.count<MirrorEffect.StartPage>()).isEqualTo(1)
    }

    @Test
    fun `a page that stops answering or gets stuck is replaced`() {
        val silent = sharing()
        silent.pageAnswers = false
        silent.run(20_000)
        silent.pageAnswers = true
        silent.run(20_000)
        silent.assertInStep()
        assertThat(silent.count<MirrorEffect.StartPage>()).isEqualTo(2)

        val stuck = sharing()
        // The SDK goes on saying "playing", at just the right position.
        stuck.audioMoves = false
        while (stuck.count<MirrorEffect.StopPage>() == 0 && stuck.now < 60_000L) stuck.run(500)
        assertThat(stuck.count<MirrorEffect.StopPage>()).isEqualTo(1)
        stuck.audioMoves = true
        stuck.run(20_000)
        stuck.assertInStep()
    }

    @Test
    fun `what a short stall cost is made good`() {
        val s = sharing()
        s.audioMoves = false
        s.run(18_000)
        assertThat(abs(s.remotePosition - s.localPosition)).isGreaterThan(10_000L)
        s.audioMoves = true
        s.run(15_000)
        assertThat(s.count<MirrorEffect.StopPage>()).isEqualTo(0)
        assertThat(s.count<MirrorEffect.Seek>()).isEqualTo(1)
        s.assertInStep()
        s.run(60_000)
        assertThat(s.count<MirrorEffect.Seek>()).isEqualTo(1)
    }

    @Test
    fun `a song's failed lookup does not hold up the next one`() {
        val s = MirrorSim()
        s.localDurationMs = 0
        s.lookupsWork = false
        s.on(); s.play("local"); s.run(600_000)
        assertThat(s.count<MirrorEffect.Resolve>()).isIn(6..12)
        s.lookupsWork = true
        s.play("b"); s.run(8_000)
        s.assertInStep()
        assertThat(s.remoteUri).isEqualTo("uri:b")
    }

    @Test
    fun `not Premium is unavailable for now, not for good`() {
        val s = sharing()
        s.send(MirrorEvent.PageFailed(s.engine.currentPage, PageFailure.ACCOUNT))
        assertThat(s.engine.state).isEqualTo(MirrorState.UNAVAILABLE)
        s.localDurationMs = 0; s.spotifyDurationMs = 100_000_000
        s.local(); s.run(MirrorEngine.VERDICT_MS + 10_000)
        s.assertInStep()
    }

    @Test
    fun `the service going away stops everything and coming back works`() {
        val s = sharing()
        s.send(MirrorEvent.Shutdown)
        assertThat(s.remotePlaying).isFalse()
        assertThat(s.engine.currentPage).isEqualTo(0)
        assertThat(s.engine.nextWakeAtMs).isNull()
        s.play("a", 30_000); s.run(10_000)
        s.assertInStep()
    }

    @Test
    fun `the self-test gets the account to itself`() {
        val s = sharing()
        s.send(MirrorEvent.Suspend(true))
        assertThat(s.engine.currentPage).isEqualTo(0)
        val t = s.now
        s.run(30_000)
        assertThat(s.count<MirrorEffect.StartPage>(since = t)).isEqualTo(0)
        s.send(MirrorEvent.Suspend(false)); s.run(10_000)
        s.assertInStep()
    }

    // ─── Silence ───────────────────────────────────────────────────────────────────────────────

    @Test
    fun `a loud element switches the mirror off for good`() {
        val s = sharing()
        s.send(MirrorEvent.Silence(s.engine.currentPage, playing = 1, loud = 1))
        assertThat(s.remotePlaying).isFalse()
        assertThat(s.engine.currentPage).isEqualTo(0)
        assertThat(s.engine.switchedOffForGood).isTrue()
        val effects = s.log.size
        s.play("b"); s.run(3_600_000)
        s.send(MirrorEvent.Gate(wanted = false, allowed = true, missingPermission = false, grant = 1))
        s.on(); s.play("c"); s.run(60_000)
        assertThat(s.log).hasSize(effects)
        assertThat(s.engine.state).isEqualTo(MirrorState.UNAVAILABLE)
    }

    @Test
    fun `a page without the guard switches the mirror off for good`() {
        val s = sharing()
        s.send(MirrorEvent.GuardMissing)
        assertThat(s.engine.state).isEqualTo(MirrorState.UNAVAILABLE)
        assertThat(s.engine.currentPage).isEqualTo(0)
    }

    @Test
    fun `silence that is not confirmed ends the page quickly but not the feature`() {
        val s = MirrorSim()
        s.framesConfirmSilence = false
        s.on(); s.play("a"); s.run(5_500)
        assertThat(s.engine.state).isEqualTo(MirrorState.PLAYING)
        s.run(SilenceWatch.CONFIRM_WINDOW_MS + MirrorEngine.BEAT_MS)
        assertThat(s.count<MirrorEffect.StopPage>()).isEqualTo(1)
        s.framesConfirmSilence = true
        s.run(20_000)
        s.assertInStep()
        assertThat(s.engine.switchedOffForGood).isFalse()
    }

    @Test
    fun `offline playback must stay provably silent too`() {
        val s = sharing()
        s.framesConfirmSilence = false
        s.send(MirrorEvent.PageNotReady(s.engine.currentPage))
        s.run(SilenceWatch.CONFIRM_WINDOW_MS + MirrorEngine.BEAT_MS)
        assertThat(s.count<MirrorEffect.StopPage>()).isEqualTo(1)
    }

    // ─── Everything at once ────────────────────────────────────────────────────────────────────

    @Test
    fun `a random evening always ends in step`() {
        for (seed in 1..300) {
            val random = java.util.Random(seed.toLong())
            val s = MirrorSim { random.nextDouble() }
            s.localDurationMs = 0
            s.spotifyDurationMs = 100_000_000
            s.on(); s.play("s0")
            repeat(60) { step ->
                when (random.nextInt(14)) {
                    0, 1 -> s.play("s${random.nextInt(8)}")
                    2 -> s.pause()
                    3, 4 -> s.resume()
                    5 -> s.seek(random.nextInt(300_000).toLong())
                    6 -> s.send(MirrorEvent.PageFailed(s.engine.currentPage, PageFailure.BROKEN))
                    7 -> s.send(MirrorEvent.PageNotReady(s.engine.currentPage))
                    8 -> if (s.engine.currentPage != 0 && !s.elsewhere) s.takeOver()
                    9 -> s.elsewhere = false
                    10 -> if (s.remoteUri != null) { s.remoteSet(s.remoteUri, random.nextBoolean(), s.remotePosition); s.report() }
                    11 -> s.startOutcome = { if (random.nextInt(3) == 0) StartOutcome.Failed(false) else StartOutcome.Accepted }
                    12 -> s.send(MirrorEvent.NetworkChanged)
                    13 -> s.pageComesUp = random.nextInt(4) != 0
                }
                s.run(random.nextInt(20_000).toLong())
                check(step >= 0)
            }
            s.elsewhere = false; s.pageComesUp = true; s.startOutcome = { StartOutcome.Accepted }
            s.play("last"); s.run(420_000)
            assertWithMessage("seed $seed: ${s.engine.note}").that(s.engine.state).isEqualTo(MirrorState.PLAYING)
            s.assertInStep()
            assertThat(s.remoteUri).isEqualTo("uri:last")
        }
    }
}
