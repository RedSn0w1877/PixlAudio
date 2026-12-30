package com.theveloper.pixelplay.data.lossless

import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull
import java.net.URLEncoder
import java.util.Base64

/**
 * The client a Tidal sign-in was made with. [clientSecret] is only ever one the listener typed into
 * Settings themselves: the app ships none.
 */
class TidalClientIdentity(clientId: String, clientSecret: String = "") {
    val clientId: String = clientId.trim()
    val clientSecret: String = clientSecret.trim()

    override fun toString(): String = "TidalClientIdentity(hasSecret=${clientSecret.isNotEmpty()})"
}

/** Answer to the code a sign-in ended with. */
sealed interface TidalSwapAnswer {
    class Approved(
        val accessToken: String,
        val refreshToken: String,
        val countryCode: String?,
    ) : TidalSwapAnswer

    /** The code is used up or was never one. */
    data class Refused(val detail: String) : TidalSwapAnswer
    data class ClientRejected(val detail: String) : TidalSwapAnswer
    data class Unavailable(val detail: String) : TidalSwapAnswer
}

/** Answer to a sign-in renewal. Only [Refused] means the login itself is over. */
sealed interface TidalRefreshAnswer {
    class Renewed(val accessToken: String, val refreshToken: String?) : TidalRefreshAnswer
    data class Refused(val detail: String) : TidalRefreshAnswer
    data class Unavailable(val detail: String) : TidalRefreshAnswer
}

fun interface TidalTokenRefresher {
    suspend fun refresh(credentials: TidalCredentials): TidalRefreshAnswer
}

/** The account side of Tidal: signing in, renewing and the account's country. */
interface TidalAccountApi : TidalTokenRefresher {
    /** Swaps the [code] a sign-in on Tidal's page ended with for the login itself. It works once. */
    suspend fun swapCode(login: TidalWebLogin, code: String): TidalSwapAnswer
    suspend fun countryCode(accessToken: String): String?
}

private const val COUNTRY_TIMEOUT_MS = 5_000L

/** The account to keep for an [approved] sign-in, with the country it belongs to. */
internal suspend fun TidalAccountApi.accountOf(approved: TidalSwapAnswer.Approved): TidalCredentials {
    val country = withTimeoutOrNull(COUNTRY_TIMEOUT_MS) { countryCode(approved.accessToken) }
        ?: approved.countryCode
        ?: TidalAccountAnswers.countryFromAccessToken(approved.accessToken)
        ?: TidalCredentials.DEFAULT_COUNTRY_CODE
    return TidalCredentials(
        accessToken = approved.accessToken,
        refreshToken = approved.refreshToken,
        clientId = TidalWebLogin.CLIENT_ID,
        countryCode = country,
    )
}

/** Pure readers of the account endpoints' answers (status + body), so every branch is unit tested. */
object TidalAccountAnswers {

    private val CLIENT_ERRORS = setOf("invalid_client", "unauthorized_client")

    fun swap(status: Int, body: String): TidalSwapAnswer {
        val json = parse(body)
        if (status in 200..299) {
            val access = json?.text("access_token")
            if (json == null || access == null) {
                return TidalSwapAnswer.Unavailable("sign-in answer was unreadable (HTTP $status)")
            }
            return TidalSwapAnswer.Approved(
                accessToken = access,
                refreshToken = json.text("refresh_token").orEmpty(),
                countryCode = country(json.child("user")?.text("countryCode")),
            )
        }
        val error = json?.text("error")
        val detail = describe(status, json)
        return when {
            error in CLIENT_ERRORS -> TidalSwapAnswer.ClientRejected(detail)
            // Only Tidal's own no. A hotel Wi-Fi page, a 5xx or a rate limit says nothing about the code.
            error != null && status in 400..499 && status != 429 -> TidalSwapAnswer.Refused(detail)
            else -> TidalSwapAnswer.Unavailable(detail)
        }
    }

    fun refresh(status: Int, body: String): TidalRefreshAnswer {
        val json = parse(body)
        if (status in 200..299) {
            val access = json?.text("access_token")
            if (json == null || access == null) {
                return TidalRefreshAnswer.Unavailable("renewal answer was unreadable (HTTP $status)")
            }
            return TidalRefreshAnswer.Renewed(access, json.text("refresh_token"))
        }
        val error = json?.text("error")
        val detail = describe(status, json)
        // Anything else (a hotel Wi-Fi page, a 5xx, a rate limit) says nothing about the login.
        val refused = (status == 400 || status == 401) && (error == "invalid_grant" || error in CLIENT_ERRORS)
        return if (refused) TidalRefreshAnswer.Refused(detail) else TidalRefreshAnswer.Unavailable(detail)
    }

    fun sessionCountry(status: Int, body: String): String? =
        if (status in 200..299) country(parse(body)?.text("countryCode")) else null

    /** The `cc` claim of an access token: the account's country when nothing else says it. */
    fun countryFromAccessToken(token: String): String? {
        val payload = token.trim().split('.').takeIf { it.size == 3 }?.get(1) ?: return null
        val text = runCatching { String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8) }.getOrNull()
        return country(parse(text.orEmpty())?.text("cc"))
    }

    private fun country(raw: String?): String? =
        raw?.trim()?.uppercase()?.takeIf { it.length == 2 && it.all { c -> c in 'A'..'Z' } }

    /** A refusal of the catalogue in a few words, for the log. */
    internal fun said(status: Int, body: String): String {
        val json = parse(body)
        return describe(status, json) + json?.text("userMessage")?.let { ": " + withoutNames(it) }.orEmpty()
    }

    private fun describe(status: Int, json: JsonObject?): String = buildString {
        append("HTTP ").append(status)
        json?.text("error")?.let { append(' ').append(it.take(60)) }
        (json?.number("sub_status") ?: json?.number("subStatus"))?.let { append(" (").append(it).append(')') }
        json?.text("error_description")?.let { append(": ").append(withoutNames(it)) }
    }

    /** Tidal's sentence can name an id or an account: words with a digit or an @ stay out of the log. */
    private fun withoutNames(sentence: String): String = sentence.take(120).replace(Regex("\\S*[\\d@]\\S*"), "…")

    private fun parse(body: String): JsonObject? =
        runCatching { JsonParser.parseString(body) }.getOrNull()?.takeIf(JsonElement::isJsonObject)?.asJsonObject

    private fun JsonObject.child(name: String): JsonObject? =
        get(name)?.takeIf(JsonElement::isJsonObject)?.asJsonObject

    private fun JsonObject.text(name: String): String? =
        get(name)?.takeIf(JsonElement::isJsonPrimitive)?.asString?.trim()?.takeIf { it.isNotEmpty() }

    private fun JsonObject.number(name: String): Long? = text(name)?.toDoubleOrNull()?.toLong()
}

/** [TidalAccountApi] over Ktor. Network trouble becomes `Unavailable`; only cancellation is thrown. */
class KtorTidalAccountApi(
    private val httpClient: HttpClient,
    private val tokenUrl: String = TidalCatalogAdapter.DEFAULT_AUTH_TOKEN_URL,
    private val sessionsUrl: String = "${TidalCatalogAdapter.DEFAULT_API_BASE_URL}/sessions",
) : TidalAccountApi {

    private class HttpAnswer(val status: Int, val body: String)

    override suspend fun swapCode(login: TidalWebLogin, code: String): TidalSwapAnswer {
        val answer = post(
            url = tokenUrl,
            client = TidalClientIdentity(TidalWebLogin.CLIENT_ID),
            fields = listOf(
                "code" to code,
                "grant_type" to "authorization_code",
                "redirect_uri" to TidalWebLogin.REDIRECT,
                "scope" to SCOPE,
                "code_verifier" to login.verifier,
                "client_unique_key" to login.uniqueKey,
            ),
        ) ?: return TidalSwapAnswer.Unavailable(NO_ANSWER)
        return TidalAccountAnswers.swap(answer.status, answer.body)
    }

    override suspend fun refresh(credentials: TidalCredentials): TidalRefreshAnswer {
        val answer = post(
            url = tokenUrl,
            client = TidalClientIdentity(credentials.clientId, credentials.clientSecret),
            fields = listOf(
                "grant_type" to "refresh_token",
                "refresh_token" to credentials.trimmedRefreshToken,
                "scope" to SCOPE,
            ),
        ) ?: return TidalRefreshAnswer.Unavailable(NO_ANSWER)
        return TidalAccountAnswers.refresh(answer.status, answer.body)
    }

    override suspend fun countryCode(accessToken: String): String? {
        val answer = guarded {
            val response = httpClient.get(sessionsUrl) {
                header("Authorization", "Bearer $accessToken")
                header("Accept", "application/json")
                header("User-Agent", ResolvedLosslessAudio.DEFAULT_USER_AGENT)
            }
            HttpAnswer(response.status.value, response.bodyAsText())
        } ?: return null
        return TidalAccountAnswers.sessionCountry(answer.status, answer.body)
    }

    private suspend fun post(
        url: String,
        client: TidalClientIdentity,
        fields: List<Pair<String, String>>,
    ): HttpAnswer? = guarded {
        val form = buildList {
            add("client_id" to client.clientId)
            if (client.clientSecret.isNotEmpty()) add("client_secret" to client.clientSecret)
            addAll(fields)
        }.joinToString("&") { (name, value) -> "$name=${URLEncoder.encode(value, "UTF-8")}" }
        val response = httpClient.post(url) {
            header("Accept", "application/json")
            header("User-Agent", ResolvedLosslessAudio.DEFAULT_USER_AGENT)
            if (client.clientSecret.isNotEmpty()) {
                val pair = "${client.clientId}:${client.clientSecret}".toByteArray(Charsets.UTF_8)
                header("Authorization", "Basic ${Base64.getEncoder().encodeToString(pair)}")
            }
            contentType(ContentType.Application.FormUrlEncoded)
            setBody(form)
        }
        HttpAnswer(response.status.value, response.bodyAsText())
    }

    private suspend fun guarded(call: suspend () -> HttpAnswer): HttpAnswer? = try {
        call()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        currentCoroutineContext().ensureActive()
        null
    }

    companion object {
        private const val SCOPE = "r_usr w_usr w_sub"
        private const val NO_ANSWER = "no answer from the network"
    }
}
