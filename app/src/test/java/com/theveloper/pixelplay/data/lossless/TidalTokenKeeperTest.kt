package com.theveloper.pixelplay.data.lossless

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class TidalTokenKeeperTest {

    private val minuteMs = 60_000L

    /** The wall clock when a test starts; `0L` below means "ran out at that moment". */
    private val startMs = 1_700_000_000_000L

    private fun token(name: String, expiresInMs: Long): String {
        val payload = """{"sub":"$name","exp":${(startMs + expiresInMs) / 1_000L}}""".toByteArray()
        return "h.${Base64.getUrlEncoder().withoutPadding().encodeToString(payload)}.s"
    }

    private class Store(var credentials: TidalCredentials) : OnDeviceLosslessCredentialsSource {
        var signInNeeded = false
        override fun currentTidalCredentials(): TidalCredentials = credentials
        override fun isTidalSignInNeeded(): Boolean = signInNeeded
        var renewable: Boolean? = true
        override fun isTidalRenewable(): Boolean? = renewable
        override suspend fun markTidalNotRenewable(refusedRefreshToken: String) {
            if (credentials.refreshToken == refusedRefreshToken) renewable = false
        }
        override suspend fun markTidalSignInNeeded(refusedRefreshToken: String) {
            if (credentials.refreshToken == refusedRefreshToken) signInNeeded = true
        }
        override suspend fun replaceTidalTokens(
            usedRefreshToken: String,
            newAccessToken: String,
            newRefreshToken: String?,
        ): TidalTokenSave {
            if (credentials.refreshToken != usedRefreshToken) return TidalTokenSave.SUPERSEDED
            credentials = credentials.copy(
                accessToken = newAccessToken,
                refreshToken = newRefreshToken ?: credentials.refreshToken,
            )
            renewable = true
            return TidalTokenSave.SAVED
        }
    }

    private class Refresher(private val answer: suspend (Int) -> TidalRefreshAnswer) : TidalTokenRefresher {
        var calls = 0
        override suspend fun refresh(credentials: TidalCredentials): TidalRefreshAnswer = answer(++calls)
    }

    private fun TestScope.keeper(store: Store) = TidalTokenKeeper(store, backgroundScope, { startMs + currentTime })

    private fun login(expiresInMs: Long) = TidalCredentials(token("old", expiresInMs), "refresh-1", "client-1")

    private fun accessOf(access: TidalAccess): String = (access as TidalAccess.Ready).credentials.accessToken

    @Test
    fun `a fresh login is used as it is, and no login is signed out`() = runTest {
        val refresher = Refresher { error("must not renew") }
        val store = Store(login(180 * minuteMs))
        assertEquals(store.credentials.accessToken, accessOf(keeper(store).access(refresher)))
        assertEquals(TidalAccess.SignedOut, keeper(Store(TidalCredentials.EMPTY)).access(refresher))
        assertEquals(0, refresher.calls)
    }

    @Test
    fun `a login with some minutes left renews behind the song`() = runTest {
        val store = Store(login(20 * minuteMs))
        val old = store.credentials.accessToken
        val fresh = token("new", 500 * minuteMs)
        val refresher = Refresher { TidalRefreshAnswer.Renewed(fresh, "refresh-2") }
        val keeper = keeper(store)
        assertEquals(old, accessOf(keeper.access(refresher)))
        runCurrent()
        assertEquals(fresh, store.credentials.accessToken)
        assertEquals("refresh-2", store.credentials.refreshToken)
        assertEquals(fresh, accessOf(keeper.access(refresher)))
        assertEquals(1, refresher.calls)
    }

    @Test
    fun `everyone who asks at once shares one renewal`() = runTest {
        val store = Store(login(0L))
        val fresh = token("new", 500 * minuteMs)
        val gate = CompletableDeferred<Unit>()
        val refresher = Refresher {
            gate.await()
            TidalRefreshAnswer.Renewed(fresh, "refresh-2")
        }
        val keeper = keeper(store)
        val old = store.credentials.accessToken
        val asks = List(8) { async { if (it % 2 == 0) keeper.access(refresher) else keeper.renewAfterRejection(old, refresher) } }
        runCurrent()
        gate.complete(Unit)
        assertTrue(asks.awaitAll().all { accessOf(it) == fresh })
        assertEquals(fresh, accessOf(keeper.renewAfterRejection(old, refresher)))
        assertEquals(1, refresher.calls)
    }

    @Test
    fun `a skipped song does not cancel the renewal it started`() = runTest {
        val store = Store(login(0L))
        val gate = CompletableDeferred<Unit>()
        val refresher = Refresher {
            gate.await()
            TidalRefreshAnswer.Renewed(token("new", 500 * minuteMs), "refresh-2")
        }
        val keeper = keeper(store)
        val song = launch { keeper.access(refresher) }
        runCurrent()
        song.cancel()
        gate.complete(Unit)
        runCurrent()
        assertEquals("refresh-2", store.credentials.refreshToken)
    }

    @Test
    fun `a refusal needs a sign-in and is not asked again`() = runTest {
        val store = Store(login(0L))
        val refresher = Refresher { TidalRefreshAnswer.Refused("HTTP 401 invalid_client (1005)") }
        val keeper = keeper(store)
        assertEquals(TidalAccess.SignedOut, keeper.access(refresher))
        assertTrue(store.signInNeeded)
        assertEquals(TidalAccess.SignedOut, keeper.access(refresher))
        assertEquals(1, refresher.calls)
    }

    @Test
    fun `a login refused early still plays until it runs out`() = runTest {
        val store = Store(login(minuteMs))
        val refresher = Refresher { TidalRefreshAnswer.Refused("HTTP 400 invalid_grant") }
        val keeper = keeper(store)
        assertEquals(store.credentials.accessToken, accessOf(keeper.access(refresher)))
        assertTrue(store.signInNeeded)
        advanceTimeBy(2 * minuteMs)
        assertEquals(TidalAccess.SignedOut, keeper.access(refresher))
        assertEquals(1, refresher.calls)
    }

    @Test
    fun `trouble on the way retries with pauses and never signs out`() = runTest {
        val store = Store(login(0L))
        val fresh = token("new", 500 * minuteMs)
        val refresher = Refresher { call ->
            if (call <= 2) TidalRefreshAnswer.Unavailable("HTTP 503") else TidalRefreshAnswer.Renewed(fresh, null)
        }
        val keeper = keeper(store)
        assertEquals(TidalAccess.Unavailable, keeper.access(refresher))
        assertEquals(2, refresher.calls)
        // Within the pause nothing is sent.
        assertEquals(TidalAccess.Unavailable, keeper.access(refresher))
        assertEquals(2, refresher.calls)
        assertEquals(false, store.signInNeeded)

        advanceTimeBy(16_000L)
        assertEquals(fresh, accessOf(keeper.access(refresher)))
        assertEquals("refresh-1", store.credentials.refreshToken)
    }

    @Test
    fun `a renewal that lost to a disconnect gives nothing back`() = runTest {
        val store = Store(login(0L))
        val refresher = Refresher {
            store.credentials = TidalCredentials.EMPTY
            TidalRefreshAnswer.Renewed("late", "late")
        }
        assertEquals(TidalAccess.SignedOut, keeper(store).access(refresher))
        assertEquals(TidalCredentials.EMPTY, store.credentials)
    }

    @Test
    fun `a wrong phone clock does not renew on every request`() = runTest {
        val store = Store(login(0L))
        val refresher = Refresher { TidalRefreshAnswer.Renewed(token("already-over", 0L), "refresh-$it") }
        val keeper = keeper(store)
        repeat(5) { assertTrue(keeper.access(refresher) is TidalAccess.Ready) }
        assertEquals(1, refresher.calls)
    }

    @Test
    fun `an access key without a renewal key needs a sign-in once it is turned down`() = runTest {
        val store = Store(TidalCredentials(accessToken = "opaque"))
        val refresher = Refresher { error("nothing to renew with") }
        val keeper = keeper(store)
        assertEquals("opaque", accessOf(keeper.access(refresher)))
        assertEquals(TidalAccess.SignedOut, keeper.renewAfterRejection("opaque", refresher))
        assertTrue(store.signInNeeded)
    }

    @Test
    fun `whether a new login can be renewed is tried at once, behind the first song`() = runTest {
        val store = Store(login(180 * minuteMs)).apply { renewable = null }
        val old = store.credentials.accessToken
        val fresh = token("new", 500 * minuteMs)
        val refresher = Refresher { TidalRefreshAnswer.Renewed(fresh, "refresh-2") }
        val keeper = keeper(store)
        assertEquals(old, accessOf(keeper.access(refresher)))
        runCurrent()
        assertEquals(true, store.renewable)
        assertEquals(fresh, accessOf(keeper.access(refresher)))
        runCurrent()
        assertEquals(1, refresher.calls)
    }

    /** Tidal finds songs for it and plays none, so "connected" would only be half the truth. */
    @Test
    fun `a login made with a code asks for a new sign-in at once`() = runTest {
        val store = Store(login(180 * minuteMs).copy(clientId = "zU4XHVVkc2tDPo4t"))
        val refresher = Refresher { error("not asked") }
        assertEquals(TidalAccess.SignedOut, keeper(store).access(refresher))
        assertTrue(store.signInNeeded)
        // One with a secret of the listener's own is theirs to judge.
        val own = Store(login(180 * minuteMs).copy(clientId = "zU4XHVVkc2tDPo4t", clientSecret = "mine"))
        assertTrue(keeper(own).access(refresher) is TidalAccess.Ready)
    }

    @Test
    fun `a login Tidal won't renew plays until its key runs out`() = runTest {
        val store = Store(login(180 * minuteMs)).apply { renewable = null }
        val old = store.credentials.accessToken
        val refresher = Refresher { TidalRefreshAnswer.Refused("HTTP 401 invalid_client") }
        val keeper = keeper(store)
        repeat(3) {
            assertEquals(old, accessOf(keeper.access(refresher)))
            runCurrent()
        }
        assertEquals(1, refresher.calls)
        assertEquals(false, store.renewable)
        assertTrue(!store.signInNeeded)

        // Shortly before the end nobody is told to sign in: the songs still come from Tidal.
        advanceTimeBy(160 * minuteMs)
        assertEquals(old, accessOf(keeper.access(refresher)))
        runCurrent()
        assertTrue(!store.signInNeeded)
        assertEquals(1, refresher.calls)
        // Asked once more when it has run out.
        advanceTimeBy(21 * minuteMs)
        assertEquals(TidalAccess.SignedOut, keeper.access(refresher))
        assertTrue(store.signInNeeded)
        assertEquals(2, refresher.calls)
    }

    @Test
    fun `a trial that gets no answer is made again later`() = runTest {
        val store = Store(login(180 * minuteMs)).apply { renewable = null }
        val refresher = Refresher { if (it <= 2) TidalRefreshAnswer.Unavailable("offline") else TidalRefreshAnswer.Renewed(token("new", 500 * minuteMs), null) }
        val keeper = keeper(store)
        assertEquals(store.credentials.accessToken, accessOf(keeper.access(refresher)))
        advanceTimeBy(1_000L)
        assertEquals(2, refresher.calls)
        assertEquals(null, store.renewable)
        keeper.access(refresher)
        runCurrent()
        assertEquals(2, refresher.calls)
        advanceTimeBy(20_000L)
        keeper.access(refresher)
        runCurrent()
        assertEquals(true, store.renewable)
    }
}
