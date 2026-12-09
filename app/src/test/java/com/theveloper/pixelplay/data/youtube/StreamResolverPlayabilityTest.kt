package com.theveloper.pixelplay.data.youtube

import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class StreamResolverPlayabilityTest {

    private val profile = InnerTubeContexts.VISIONOS

    // --- isVideoUnavailable ---

    @Test fun `two clients reporting the video dead is unavailable`() {
        assertTrue(isVideoUnavailable(listOf("UNPLAYABLE", "ERROR")))
        assertTrue(isVideoUnavailable(listOf("UNPLAYABLE", "UNPLAYABLE", "LOGIN_REQUIRED")))
    }

    @Test fun `one refusing client proves nothing`() {
        assertFalse(isVideoUnavailable(listOf("UNPLAYABLE")))
        assertFalse(isVideoUnavailable(emptyList()))
    }

    @Test fun `a client that said OK means the video exists`() {
        assertFalse(isVideoUnavailable(listOf("OK", "UNPLAYABLE", "UNPLAYABLE")))
    }

    @Test fun `bot checks and age gates are not about the video`() {
        assertFalse(isVideoUnavailable(listOf("LOGIN_REQUIRED", "LOGIN_REQUIRED", "AGE_VERIFICATION_REQUIRED")))
    }

    // --- the bot check (handoff/2026-12-09-playback-reliability.md) ---

    @Test fun `LOGIN_REQUIRED with no client calling the video dead is the bot check`() {
        assertTrue(isBotWall(listOf("LOGIN_REQUIRED", "LOGIN_REQUIRED")))
        // A base.js client that said OK but gave no playable URL doesn't clear the others' refusal.
        assertTrue(isBotWall(listOf("LOGIN_REQUIRED", "OK")))
        // What a refused visitorData got live: WEB_REMIX's "page needs to be reloaded" is an UNPLAYABLE too.
        assertTrue(isBotWall(listOf("LOGIN_REQUIRED", "OK", "LOGIN_REQUIRED", "UNPLAYABLE")))
        // Two clients calling the video dead: it is the video.
        assertFalse(isBotWall(listOf("LOGIN_REQUIRED", "UNPLAYABLE", "ERROR")))
        assertFalse(isBotWall(listOf("OK", "OK")))
        // Nobody answered (offline): not the bot check, a new identity can't help.
        assertFalse(isBotWall(emptyList()))
    }

    @Test fun `a refused identity is replaced once and the chain runs again`() = runTest {
        com.theveloper.pixelplay.data.diagnostics.PlaybackRecoveryLog.reset()
        var refreshed = false
        var refreshes = 0
        val client = mockk<InnerTubeClient>(relaxed = true)
        val format = YouTubeAudioFormat(251, "audio/webm; codecs=\"opus\"", 160_000, "https://rr.googlevideo.com/b", null, null, null)
        coEvery { client.fetchPlayer(any(), any()) } answers {
            if (refreshed) YouTubePlayerResponse("OK", null, listOf(format))
            else YouTubePlayerResponse("LOGIN_REQUIRED", "Sign in to confirm you're not a bot", emptyList())
        }
        every { client.refreshAnonymousIdentity() } answers { refreshes++; refreshed = true; true }
        val resolver = chained(client)

        val stream = resolver.resolveStream("vid", validate = false)

        assertEquals("https://rr.googlevideo.com/b", stream?.url)
        assertEquals(1, refreshes)
        assertEquals(
            1 to 1,
            com.theveloper.pixelplay.data.diagnostics.PlaybackRecoveryLog.count(
                com.theveloper.pixelplay.data.diagnostics.PlaybackRecoveryLog.Path.IDENTITY_REFRESH
            )
        )
        com.theveloper.pixelplay.data.diagnostics.PlaybackRecoveryLog.reset()
    }

    @Test fun `a video that is really gone does not cost a new identity`() = runTest {
        val client = mockk<InnerTubeClient>(relaxed = true)
        coEvery { client.fetchPlayer(any(), any()) } returns YouTubePlayerResponse("UNPLAYABLE", "Video unavailable", emptyList())
        val resolver = chained(client)

        assertNull(resolver.resolveStream("vid", validate = false))
        assertTrue(resolver.lastResolveVideoUnavailable)
        io.mockk.verify(exactly = 0) { client.refreshAnonymousIdentity() }
    }

    @Test fun `when the identity was refreshed moments ago the failure stands`() = runTest {
        val client = mockk<InnerTubeClient>(relaxed = true)
        coEvery { client.fetchPlayer(any(), any()) } returns YouTubePlayerResponse("LOGIN_REQUIRED", null, emptyList())
        every { client.refreshAnonymousIdentity() } returns false
        val resolver = chained(client)

        assertNull(resolver.resolveStream("vid", validate = false))
        assertTrue(resolver.lastResolveBotWall)
        io.mockk.verify(exactly = 1) { client.refreshAnonymousIdentity() }
    }

    private fun chained(client: InnerTubeClient): ChainedYouTubeStreamResolver {
        val solver = mockk<SignatureCipherSolver>(relaxed = true)
        coEvery { solver.applyNTransform(any()) } coAnswers { firstArg() }
        val auth = mockk<com.theveloper.pixelplay.data.youtube.auth.YouTubeAuthManager>(relaxed = true) {
            every { isSignedIn } returns kotlinx.coroutines.flow.MutableStateFlow(false)
            every { cookie } returns null
        }
        val prefs = mockk<com.theveloper.pixelplay.data.preferences.UserPreferencesRepository> {
            every { audioQualityFlow } returns kotlinx.coroutines.flow.flowOf(com.theveloper.pixelplay.data.preferences.AudioQuality.HIGH)
        }
        val flags = mockk<StreamRemoteFlags> { every { current() } returns null }
        return ChainedYouTubeStreamResolver(client, solver, mockk(relaxed = true), auth, prefs, flags)
    }

    // --- the per-client status the chain reads ---

    @Test fun `a refused client records its playability status`() = runTest {
        val client = mockk<InnerTubeClient>()
        coEvery { client.fetchPlayer("vid", profile) } returns
            YouTubePlayerResponse("UNPLAYABLE", "Video unavailable", emptyList())
        val resolver = PreSignedStreamResolver(client, mockk(), profile)

        assertNull(resolver.resolve("vid"))
        assertEquals("UNPLAYABLE", resolver.lastPlayabilityStatus)
    }

    @Test fun `no response leaves no status and a later answer does not inherit it`() = runTest {
        val client = mockk<InnerTubeClient>()
        every { client.lastFailureReason } returns "offline"
        coEvery { client.fetchPlayer("first", profile) } returns
            YouTubePlayerResponse("UNPLAYABLE", null, emptyList())
        coEvery { client.fetchPlayer("second", profile) } returns null
        val resolver = PreSignedStreamResolver(client, mockk(), profile)

        resolver.resolve("first")
        assertEquals("UNPLAYABLE", resolver.lastPlayabilityStatus)
        resolver.resolve("second")
        assertNull(resolver.lastPlayabilityStatus)
    }

    @Test fun `a playable answer records OK`() = runTest {
        val client = mockk<InnerTubeClient>()
        val format = YouTubeAudioFormat(140, "audio/mp4", 128_000, "https://rr.googlevideo.com/a", null, null, null)
        coEvery { client.fetchPlayer("vid", profile) } returns YouTubePlayerResponse("OK", null, listOf(format))
        val solver = mockk<SignatureCipherSolver>()
        coEvery { solver.applyNTransform(any()) } coAnswers { firstArg() }
        val resolver = PreSignedStreamResolver(client, solver, profile)

        assertEquals("https://rr.googlevideo.com/a", resolver.resolve("vid"))
        assertEquals("OK", resolver.lastPlayabilityStatus)
    }

    // --- player script cache ---

    @Test fun `a working player is kept for hours`() {
        assertTrue(isPlayerScriptFresh(loadedAtMs = 0L, nowMs = 5 * 60 * 60_000L, hasFunctions = true))
        assertFalse(isPlayerScriptFresh(loadedAtMs = 0L, nowMs = 7 * 60 * 60_000L, hasFunctions = true))
    }

    @Test fun `a player without functions is retried within minutes`() {
        assertTrue(isPlayerScriptFresh(loadedAtMs = 0L, nowMs = 60_000L, hasFunctions = false))
        assertFalse(isPlayerScriptFresh(loadedAtMs = 0L, nowMs = 6 * 60_000L, hasFunctions = false))
    }

    @Test fun `a clock that went backwards refreshes instead of trusting the cache`() {
        assertFalse(isPlayerScriptFresh(loadedAtMs = 10_000L, nowMs = 5_000L, hasFunctions = true))
    }
}
