package com.theveloper.pixelplay.data.canvas

import kotlinx.coroutines.CancellationException

/**
 * One question to the online catalogue, with the token [CatalogTokenProvider] hands out. A refused token is
 * replaced once. Nothing about the listener is sent, not even their country or language.
 */
class CatalogClient(private val http: CanvasHttp, private val tokens: CatalogTokenProvider) {
    sealed interface Answer {
        class Ok(val body: String) : Answer

        /** The catalogue answered: there is no such thing. */
        data object Nothing : Answer

        /** It could not be asked, or did not answer. Worth another try later. */
        class Failed(val message: String) : Answer
    }

    /** @param path behind the host, from `/v1/catalog/` on. */
    suspend fun ask(path: String): Answer {
        require(path.startsWith(ROOT)) { "not a question to the catalogue" }
        val first = tokens.token() ?: return noToken()
        val answer = askWith(first, path)
        if (answer !== Refused) return answer
        tokens.invalidate(first)
        val fresh = tokens.token(preferWeb = true) ?: return noToken()
        val again = askWith(fresh, path)
        if (again !== Refused) return again
        tokens.invalidate(fresh)
        return Refused
    }

    private fun noToken() = Answer.Failed(CatalogCanvasSource.TOKEN_PREFIX + (tokens.lastFailure ?: "none"))

    private suspend fun askWith(token: CatalogToken, path: String): Answer {
        val isWeb = token.kind == CatalogToken.Kind.WEB
        val headers = buildMap {
            put("Authorization", "Bearer ${token.value}")
            put("Accept", "application/json")
            if (isWeb) put("Origin", CatalogTokenProvider.WEB_PLAYER_ORIGIN)
        }
        val response = try {
            http.get((if (isWeb) CatalogCanvasSource.WEB_HOST else CatalogCanvasSource.OFFICIAL_HOST) + path, headers)
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            return Answer.Failed(t.javaClass.simpleName)
        }
        return when (response.code) {
            in 200..299 -> Answer.Ok(response.body)
            401, 403 -> Refused
            404 -> Answer.Nothing
            else -> Answer.Failed("HTTP ${response.code}")
        }
    }

    companion object {
        const val ROOT = "/v1/catalog/"
        private val Refused = Answer.Failed(CatalogCanvasSource.TOKEN_PREFIX + "refused")
    }
}
