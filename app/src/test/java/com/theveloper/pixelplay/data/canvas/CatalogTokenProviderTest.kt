package com.theveloper.pixelplay.data.canvas

import java.io.IOException
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class CatalogTokenProviderTest {

    private val page = CanvasFixtures.text("web_player_page.html")
    private val bundle = CanvasFixtures.text("web_player_bundle.js")

    @Test
    fun `finds the index script bundle and skips the stylesheet`() {
        assertEquals("/assets/index~BNq2E3hH4J.js", CatalogTokenProvider.findBundlePath(page))
        assertNull(CatalogTokenProvider.findBundlePath("<html><link href=\"/assets/index~x.css\"></html>"))
    }

    @Test
    fun `picks the web player token, not the other jwts, and the newest of two`() {
        val picked = CatalogTokenProvider.pickWebToken(bundle, CanvasFixtures.NOW_SEC)!!
        assertEquals(CanvasFixtures.WEB_TOKEN_EXP, picked.expiresAtSec)
        assertEquals("AMPWebPlay" to CanvasFixtures.WEB_TOKEN_EXP, CatalogTokenProvider.decodeClaims(picked.token))
    }

    @Test
    fun `no token once every web token is within the refresh margin of expiring`() {
        val late = CanvasFixtures.WEB_TOKEN_EXP - CatalogTokenProvider.REFRESH_MARGIN_SEC
        assertNull(CatalogTokenProvider.pickWebToken(bundle, late))
    }

    @Test
    fun `unreadable jwts are ignored`() {
        assertNull(CatalogTokenProvider.decodeClaims("eyJhbGciOiJub25lIn0.eyJub3QganNvbg.x"))
        assertNull(CatalogTokenProvider.pickWebToken("no tokens here", CanvasFixtures.NOW_SEC))
    }

    private fun provider(http: CanvasHttp) =
        CatalogTokenProvider(http, MemoryTokenStore(), "", nowSec = { CanvasFixtures.NOW_SEC })

    @Test
    fun `each failing step of the scrape is named for Developer mode`() = runTest {
        val bundleUrl = CatalogTokenProvider.WEB_PLAYER_ORIGIN + "/assets/index~BNq2E3hH4J.js"
        val cases = listOf<Pair<(String) -> CanvasHttp.Response, String>>(
            { _: String -> CanvasHttp.Response(403, "") } to "page HTTP 403",
            { _: String -> CanvasHttp.Response(200, "<html></html>") } to "no script bundle in page",
            { url: String -> if (url == bundleUrl) CanvasHttp.Response(404, "") else CanvasHttp.Response(200, page) } to "bundle HTTP 404",
            { url: String -> if (url == bundleUrl) CanvasHttp.Response(200, "no jwt") else CanvasHttp.Response(200, page) } to "no web token in bundle",
        )
        for ((route, why) in cases) {
            val tokens = provider(FakeCanvasHttp { url, _, _ -> route(url) })
            assertNull(tokens.token())
            assertEquals(why, tokens.lastFailure)
        }
        val offline = provider(object : CanvasHttp {
            override suspend fun get(url: String, headers: Map<String, String>): CanvasHttp.Response = throw IOException("down")
        })
        assertNull(offline.token())
        assertEquals("IOException", offline.lastFailure)
    }

    @Test
    fun `a working scrape clears the last failure`() = runTest {
        var fail = true
        val tokens = provider(FakeCanvasHttp { url, _, _ ->
            when {
                fail -> CanvasHttp.Response(503, "")
                url == CatalogTokenProvider.WEB_PLAYER_PAGE -> CanvasHttp.Response(200, page)
                else -> CanvasHttp.Response(200, bundle)
            }
        })
        assertNull(tokens.token())
        assertEquals("page HTTP 503", tokens.lastFailure)
        fail = false
        assertEquals(CatalogToken.Kind.WEB, tokens.token()!!.kind)
        assertNull(tokens.lastFailure)
    }
}
