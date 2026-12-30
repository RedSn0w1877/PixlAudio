package com.theveloper.pixelplay.data.lossless

import java.net.URLDecoder
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** What is sent to Tidal's account service, field by field. */
class TidalAccountRequestsTest {

    private lateinit var request: Request
    private lateinit var fields: Map<String, String>

    private val api = KtorTidalAccountApi(
        KtorOnDeviceLosslessResolver.createKtorClient(
            OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
                request = chain.request()
                fields = Buffer().also { request.body?.writeTo(it) }.readUtf8().split('&').filter { '=' in it }
                    .associate { it.substringBefore('=') to URLDecoder.decode(it.substringAfter('='), "UTF-8") }
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("test")
                    .body("""{"access_token":"a","refresh_token":"r","countryCode":"no"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }).build()
        )
    )

    @Test
    fun `the code is swapped with the verifier and without any secret`() = runBlocking {
        val login = TidalWebLogin()
        val answer = api.swapCode(login, "code-1") as TidalSwapAnswer.Approved
        assertEquals("a" to "r", answer.accessToken to answer.refreshToken)
        assertEquals("https://auth.tidal.com/v1/oauth2/token", request.url.toString())
        assertEquals(
            mapOf(
                "client_id" to TidalWebLogin.CLIENT_ID,
                "code" to "code-1",
                "grant_type" to "authorization_code",
                "redirect_uri" to "https://tidal.com/android/login/auth",
                "scope" to "r_usr w_usr w_sub",
                "code_verifier" to login.verifier,
                "client_unique_key" to login.uniqueKey,
            ),
            fields,
        )
        assertNull(request.header("Authorization"))
    }

    @Test
    fun `a renewal needs the login alone`() = runBlocking {
        assertTrue(api.refresh(TidalCredentials("a", "r", TidalWebLogin.CLIENT_ID)) is TidalRefreshAnswer.Renewed)
        assertEquals(
            mapOf("client_id" to TidalWebLogin.CLIENT_ID, "grant_type" to "refresh_token", "refresh_token" to "r", "scope" to "r_usr w_usr w_sub"),
            fields,
        )
        assertNull(request.header("Authorization"))
    }

    @Test
    fun `the country is asked for with the login and nothing else`() = runBlocking {
        assertEquals("NO", api.countryCode("a"))
        assertEquals("Bearer a", request.header("Authorization"))
        assertNull(request.header("x-tidal-token"))
    }
}
