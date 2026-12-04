package com.theveloper.pixelplay.data.canvas

import java.util.Base64
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull

/** A bearer token for the catalog, and which kind it is (they go to different hosts). */
data class CatalogToken(val value: String, val kind: Kind) {
    enum class Kind {
        /** A developer token from local.properties / BuildConfig (official host). */
        CONFIGURED,

        /** The anonymous token the public web player ships in its script bundle. */
        WEB,
    }
}

/** Where the scraped web token survives process restarts (a few hundred bytes). */
interface CanvasTokenStore {
    class Stored(val token: String, val expiresAtSec: Long)

    fun load(): Stored?
    fun save(stored: Stored?)
}

/**
 * Hands out a catalog token: the configured developer token when there is one (until the catalog
 * rejects it), otherwise the anonymous token of the public web player, the way open-source tools
 * get it: fetch the player page, find its `index` script bundle, take the JWT whose payload says
 * `iss = AMPWebPlay` and whose `exp` is still ahead. It is cached (memory + [store]) until
 * [REFRESH_MARGIN_SEC] before `exp`, and dropped at once when the catalog answers 401/403.
 *
 * Only public pages are fetched, with no cookies and nothing about the listener.
 */
class CatalogTokenProvider(
    private val http: CanvasHttp,
    private val store: CanvasTokenStore,
    private val configuredToken: String,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000L },
) {
    private val mutex = Mutex()

    @Volatile
    private var configuredRejected = false

    @Volatile
    private var cached: CanvasTokenStore.Stored? = null

    @Volatile
    private var loadedFromStore = false

    /**
     * Why the last web-token fetch gave nothing ("page HTTP 403", "no web token in bundle", an
     * exception class...), for Developer mode; null after a fetch that worked.
     */
    @Volatile
    var lastFailure: String? = null
        private set

    /** Whether a configured developer token is still in use. */
    val hasConfiguredToken: Boolean get() = configuredToken.isNotBlank() && !configuredRejected

    /** The token to use now; [preferWeb] skips the configured one. Null when none can be had. */
    suspend fun token(preferWeb: Boolean = false): CatalogToken? {
        if (!preferWeb && hasConfiguredToken) return CatalogToken(configuredToken, CatalogToken.Kind.CONFIGURED)
        return mutex.withLock {
            if (!loadedFromStore) {
                loadedFromStore = true
                if (cached == null) cached = runCatching { store.load() }.getOrNull()
            }
            val current = cached
            if (current != null && current.expiresAtSec - REFRESH_MARGIN_SEC > nowSec()) {
                return@withLock CatalogToken(current.token, CatalogToken.Kind.WEB)
            }
            val fresh = scrape() ?: return@withLock null
            cached = fresh
            runCatching { store.save(fresh) }
            CatalogToken(fresh.token, CatalogToken.Kind.WEB)
        }
    }

    /** The catalog refused [token]: never hand it out again. */
    suspend fun invalidate(token: CatalogToken) {
        when (token.kind) {
            CatalogToken.Kind.CONFIGURED -> configuredRejected = true
            CatalogToken.Kind.WEB -> mutex.withLock {
                if (cached?.token == token.value) {
                    cached = null
                    runCatching { store.save(null) }
                }
            }
        }
    }

    /** Never throws (other than cancellation): a failure is null plus [lastFailure]. */
    private suspend fun scrape(): CanvasTokenStore.Stored? {
        val result = try {
            scrapeOrReason()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (t: Throwable) {
            t.javaClass.simpleName
        }
        return when (result) {
            is CanvasTokenStore.Stored -> result.also { lastFailure = null }
            else -> {
                lastFailure = result as String
                null
            }
        }
    }

    /** The token, or a short reason (a String) saying which step failed. */
    private suspend fun scrapeOrReason(): Any {
        val page = http.get(WEB_PLAYER_PAGE, BROWSER_HEADERS)
        if (page.code !in 200..299) return "page HTTP ${page.code}"
        val bundlePath = findBundlePath(page.body) ?: return "no script bundle in page"
        val bundle = http.get(WEB_PLAYER_ORIGIN + bundlePath, BROWSER_HEADERS)
        if (bundle.code !in 200..299) return "bundle HTTP ${bundle.code}"
        return pickWebToken(bundle.body, nowSec()) ?: "no web token in bundle"
    }

    companion object {
        const val WEB_PLAYER_ORIGIN = "https://music.apple.com"
        const val WEB_PLAYER_PAGE = "$WEB_PLAYER_ORIGIN/us/browse"

        /** Refresh this long before the token's `exp` (seconds). */
        const val REFRESH_MARGIN_SEC = 300L

        private const val WEB_ISSUER = "AMPWebPlay"

        private val BROWSER_HEADERS = mapOf("Accept" to "text/html,application/javascript,*/*")
        private val BUNDLE_PATH = Regex("""/assets/index[^"'\s<>]*?\.js""")
        private val JWT = Regex("""eyJ[A-Za-z0-9_-]+\.eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+""")
        private val json = Json { ignoreUnknownKeys = true }

        /** The web player's main script bundle path in its HTML, e.g. `/assets/index~abc.js`. */
        fun findBundlePath(html: String): String? = BUNDLE_PATH.find(html)?.value

        /** The web token in [script] that is still valid at [nowSec], the latest-expiring one if several. */
        fun pickWebToken(script: String, nowSec: Long): CanvasTokenStore.Stored? =
            JWT.findAll(script)
                .mapNotNull { match ->
                    val claims = decodeClaims(match.value) ?: return@mapNotNull null
                    if (claims.first != WEB_ISSUER) return@mapNotNull null
                    val exp = claims.second
                    if (exp - REFRESH_MARGIN_SEC <= nowSec) null else CanvasTokenStore.Stored(match.value, exp)
                }
                .maxByOrNull { it.expiresAtSec }

        /** (iss, exp) of a JWT, or null when its payload can't be read. */
        internal fun decodeClaims(jwt: String): Pair<String, Long>? = runCatching {
            val payload = jwt.split('.')[1]
            val text = String(Base64.getUrlDecoder().decode(payload), Charsets.UTF_8)
            val obj = json.parseToJsonElement(text).jsonObject
            val iss = obj["iss"]?.jsonPrimitive?.content ?: return null
            val exp = obj["exp"]?.jsonPrimitive?.longOrNull ?: return null
            iss to exp
        }.getOrNull()
    }
}
