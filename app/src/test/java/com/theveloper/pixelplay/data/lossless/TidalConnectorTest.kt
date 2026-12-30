package com.theveloper.pixelplay.data.lossless

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** From the end of Tidal's sign-in page to the saved account. */
@OptIn(ExperimentalCoroutinesApi::class)
class TidalConnectorTest {

    private val approved = TidalSwapAnswer.Approved("access-1", "refresh-1", countryCode = "NO")
    private val login = TidalWebLogin()
    private val code = TidalWebLogin.End.Code("code-1")

    private class Store : OnDeviceLosslessCredentialsSource {
        var saved = TidalCredentials.EMPTY
        var takes = true
        override fun currentTidalCredentials() = saved
        override suspend fun saveTidalSignIn(credentials: TidalCredentials): Boolean {
            if (takes) saved = credentials
            return takes
        }
        override suspend fun clearTidalSignIn() {
            saved = TidalCredentials.EMPTY
        }
    }

    private class Api(private vararg val answers: TidalSwapAnswer) : TidalAccountApi {
        val codes = mutableListOf<String>()
        override suspend fun swapCode(login: TidalWebLogin, code: String): TidalSwapAnswer {
            codes += code
            return answers[(codes.size - 1).coerceAtMost(answers.lastIndex)]
        }
        override suspend fun countryCode(accessToken: String): String? = "GB"
        override suspend fun refresh(credentials: TidalCredentials): TidalRefreshAnswer = TidalRefreshAnswer.Unavailable("offline")
    }

    private val store = Store()
    private var accountChanges = 0
    private var pagesForgotten = 0

    private fun TestScope.connector(api: TidalAccountApi) = TidalConnector(
        source = store,
        keeper = TidalTokenKeeper(store, backgroundScope, { currentTime }, log = {}),
        api = api,
        onAccountChanged = { accountChanges++ },
        scope = backgroundScope,
        log = {},
        forgetPage = { pagesForgotten++ },
    )

    private fun TestScope.settle() {
        advanceTimeBy(30_000L)
        runCurrent()
    }

    @Test
    fun `what the page ends with becomes a sign-in that can be renewed`() = runTest {
        val api = Api(approved)
        val connector = connector(api)
        connector.finish(login, code)
        assertEquals(TidalLinkState.Finishing, connector.state.value)
        settle()
        assertEquals(TidalLinkState.Connected, connector.state.value)
        assertEquals(TidalCredentials("access-1", "refresh-1", TidalWebLogin.CLIENT_ID, "GB"), store.saved)
        assertTrue(store.saved.canRefresh)
        assertEquals(listOf("code-1"), api.codes)
        assertEquals(1, accountChanges)
    }

    @Test
    fun `silence is asked again, a no is not`() = runTest {
        val late = Api(TidalSwapAnswer.Unavailable("offline"), TidalSwapAnswer.Unavailable("offline"), approved)
        val connector = connector(late)
        connector.finish(login, code)
        settle()
        assertEquals(TidalLinkState.Connected, connector.state.value)
        assertEquals(3, late.codes.size)

        for ((answer, reason, times) in listOf(
            Triple(TidalSwapAnswer.Unavailable("offline"), TidalLinkFailure.UNREACHABLE, 3),
            Triple(TidalSwapAnswer.Refused("HTTP 400"), TidalLinkFailure.NOT_FINISHED, 1),
            Triple(TidalSwapAnswer.ClientRejected("HTTP 401"), TidalLinkFailure.NOT_ACCEPTED, 1),
        )) {
            val api = Api(answer)
            val other = connector(api)
            other.finish(login, code)
            settle()
            assertEquals(TidalLinkState.Failed(reason), other.state.value)
            assertEquals(times, api.codes.size)
        }
    }

    @Test
    fun `declined, unreachable or not to be kept, it says so`() = runTest {
        val api = Api(approved)
        val connector = connector(api)
        connector.finish(login, TidalWebLogin.End.Declined("access_denied"))
        settle()
        assertEquals(TidalLinkState.Failed(TidalLinkFailure.DENIED), connector.state.value)
        assertTrue(api.codes.isEmpty())

        connector.pageUnreachable()
        assertEquals(TidalLinkState.Failed(TidalLinkFailure.UNREACHABLE), connector.state.value)

        store.takes = false
        connector.finish(login, code)
        settle()
        assertEquals(TidalLinkState.Failed(TidalLinkFailure.NOT_SAVED), connector.state.value)
        assertEquals(0, accountChanges)
    }

    @Test
    fun `disconnected, the page forgets the account as well`() = runTest {
        val connector = connector(Api(approved))
        connector.finish(login, code)
        settle()
        connector.disconnect()
        assertEquals(TidalCredentials.EMPTY, store.saved)
        assertEquals(TidalLinkState.Idle, connector.state.value)
        assertEquals(1, pagesForgotten)
    }
}
