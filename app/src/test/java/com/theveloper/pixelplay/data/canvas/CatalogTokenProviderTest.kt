package com.theveloper.pixelplay.data.canvas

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
}
