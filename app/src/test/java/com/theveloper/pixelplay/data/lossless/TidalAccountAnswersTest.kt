package com.theveloper.pixelplay.data.lossless

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Base64

class TidalAccountAnswersTest {

    @Test
    fun `reads every answer to the code a sign-in ended with`() {
        val approved = TidalAccountAnswers.swap(
            200,
            """{"access_token":"a","refresh_token":"r","user":{"countryCode":"no"}}""",
        ) as TidalSwapAnswer.Approved
        assertEquals("a", approved.accessToken)
        assertEquals("r", approved.refreshToken)
        assertEquals("NO", approved.countryCode)

        assertEquals(
            TidalSwapAnswer.Refused("HTTP 400 invalid_grant (1005): Token has invalid payload"),
            TidalAccountAnswers.swap(400, """{"error":"invalid_grant","error_description":"Token has invalid payload","sub_status":1005}"""),
        )
        assertEquals(
            TidalSwapAnswer.ClientRejected("HTTP 401 invalid_client (1005): Client id … not found"),
            TidalAccountAnswers.swap(401, """{"error":"invalid_client","sub_status":1005,"error_description":"Client id 1 not found"}"""),
        )
        // Says nothing about the code: worth another try.
        for ((status, body) in listOf(200 to "<html>sign in to the hotel</html>", 403 to "<HTML>", 429 to """{"error":"slow_down"}""", 502 to "bad gateway")) {
            assertTrue(TidalAccountAnswers.swap(status, body) is TidalSwapAnswer.Unavailable, "$status $body")
        }
    }

    @Test
    fun `only Tidal's own refusal ends a login`() {
        assertTrue(TidalAccountAnswers.refresh(400, """{"error":"invalid_grant"}""") is TidalRefreshAnswer.Refused)
        assertTrue(TidalAccountAnswers.refresh(401, """{"error":"invalid_client"}""") is TidalRefreshAnswer.Refused)
        listOf(401 to "<html>", 403 to "<html>", 400 to "{}", 429 to "", 500 to """{"error":"invalid_grant"}""", 200 to "<html>")
            .forEach { (status, body) ->
                assertTrue(TidalAccountAnswers.refresh(status, body) is TidalRefreshAnswer.Unavailable, "$status $body")
            }
        val renewed = TidalAccountAnswers.refresh(200, """{"access_token":"a"}""") as TidalRefreshAnswer.Renewed
        assertEquals("a", renewed.accessToken)
        assertNull(renewed.refreshToken)
    }

    @Test
    fun `reads the country from the session or the login itself`() {
        assertEquals("GB", TidalAccountAnswers.sessionCountry(200, """{"countryCode":"GB"}"""))
        assertNull(TidalAccountAnswers.sessionCountry(403, """{"countryCode":"GB"}"""))
        val payload = Base64.getUrlEncoder().withoutPadding().encodeToString("""{"cc":"JP"}""".toByteArray())
        assertEquals("JP", TidalAccountAnswers.countryFromAccessToken("h.$payload.s"))
        assertNull(TidalAccountAnswers.countryFromAccessToken("opaque"))
    }

    @Test
    fun `tells a song refusal from a login refusal from trouble`() {
        assertEquals(TidalVerdict.OK, TidalVerdict.of(200, "{}"))
        assertEquals(TidalVerdict.SONG_UNAVAILABLE, TidalVerdict.of(401, """{"status":401,"subStatus":4005}"""))
        assertEquals(TidalVerdict.TOKEN_REJECTED, TidalVerdict.of(401, """{"status":401,"subStatus":11003}"""))
        assertEquals(TidalVerdict.TOKEN_REJECTED, TidalVerdict.of(401, ""))
        assertEquals(TidalVerdict.SONG_UNAVAILABLE, TidalVerdict.of(403, """{"status":403}"""))
        assertEquals(TidalVerdict.BLOCKED, TidalVerdict.of(403, "<HTML>Request blocked.</HTML>"))
        assertEquals(TidalVerdict.SONG_UNAVAILABLE, TidalVerdict.of(404, ""))
        assertEquals(TidalVerdict.RATE_LIMITED, TidalVerdict.of(429, ""))
        assertEquals(TidalVerdict.SERVER_TROUBLE, TidalVerdict.of(503, ""))
    }

    @Test
    fun `what the catalogue says is told without naming anybody`() {
        assertEquals(
            "HTTP 401 (4005): Asset … is not ready for playback",
            TidalAccountAnswers.said(401, """{"status":401,"subStatus":4005,"userMessage":"Asset 77646170 is not ready for playback"}"""),
        )
        assertEquals("HTTP 403", TidalAccountAnswers.said(403, "<HTML>"))
    }

    @Test
    fun `pauses grow with repeated trouble and end with an answer`() {
        var clock = 0L
        val pause = TidalPause({ clock })
        assertFalse(pause.isActive())
        pause.afterTrouble()
        clock = 14_999L
        assertTrue(pause.isActive())
        clock = 15_000L
        assertFalse(pause.isActive())
        pause.afterTrouble()
        clock = 44_999L
        assertTrue(pause.isActive())
        clock = 45_000L
        pause.afterSuccess()
        pause.afterTrouble()
        clock = 60_000L
        assertFalse(pause.isActive())
        pause.hold(60_000L)
        pause.reset()
        assertFalse(pause.isActive())
    }
}
