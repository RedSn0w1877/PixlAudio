package com.theveloper.pixelplay.data.canvas

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Source A against replies recorded from the live catalog on 2026-12-03. */
class CatalogCanvasSourceTest {

    private val page = CanvasFixtures.text("web_player_page.html")
    private val bundle = CanvasFixtures.text("web_player_bundle.js")
    private val webToken = CatalogTokenProvider.pickWebToken(bundle, CanvasFixtures.NOW_SEC)!!.token

    private fun scrape(url: String): CanvasHttp.Response? = when {
        url == CatalogTokenProvider.WEB_PLAYER_PAGE -> CanvasHttp.Response(200, page)
        url == CatalogTokenProvider.WEB_PLAYER_ORIGIN + "/assets/index~BNq2E3hH4J.js" -> CanvasHttp.Response(200, bundle)
        else -> null
    }

    private fun source(
        http: FakeCanvasHttp,
        store: MemoryTokenStore = MemoryTokenStore(),
        configured: String = "",
    ) = CatalogCanvasSource(
        http,
        CatalogTokenProvider(http, store, configured, nowSec = { CanvasFixtures.NOW_SEC }),
    )

    private fun catalogReplying(fixture: String) = FakeCanvasHttp { url, _, _ ->
        scrape(url) ?: CanvasHttp.Response(200, CanvasFixtures.text(fixture))
    }

    @Test
    fun `found - picks the artist's own album and its tall video`() = runTest {
        val http = catalogReplying("songs_isrc_found.json")
        val result = source(http).lookup("USUG12601729")

        val cover = (result as CanvasLookup.Found).cover
        assertEquals(CanvasShape.TALL, cover.shape)
        assertEquals(CanvasFixtures.FOUND_TALL_VIDEO, cover.videoUrl)
        assertEquals("4d5c64", cover.backgroundHex)
        assertEquals(CatalogCanvasSource.ID, cover.sourceId)
        assertTrue(cover.previewFrameUrl!!.startsWith("https://is1-ssl.mzstatic.com/"))
        // One catalog request, to the web host, with the token and the Origin it needs.
        val (url, headers) = http.catalogRequests().single()
        assertTrue(url.startsWith("https://amp-api.music.apple.com/v1/catalog/us/songs?filter%5Bisrc%5D=USUG12601729"))
        assertTrue(url.contains("extend%5Balbums%5D=editorialVideo"))
        assertEquals("Bearer $webToken", headers["Authorization"])
        assertEquals("https://music.apple.com", headers["Origin"])
    }

    @Test
    fun `no motion art - the song exists but no album has a video`() = runTest {
        val result = source(catalogReplying("songs_isrc_no_motion.json")).lookup("USRC12601916")
        assertEquals(CanvasLookup.NotFound(CanvasLookup.Reason.NO_MOTION_ART), result)
    }

    @Test
    fun `isrc miss - the catalog has no song with that isrc`() = runTest {
        val result = source(catalogReplying("songs_isrc_miss.json")).lookup("ZZZZZ9999999")
        assertEquals(CanvasLookup.NotFound(CanvasLookup.Reason.NO_MATCH), result)
    }

    @Test
    fun `token refresh - a refused stored token is dropped, a fresh one scraped, the lookup retried`() = runTest {
        val revoked = "eyJ0eXAiOiJKV1QifQ.eyJpc3MiOiJBTVBXZWJQbGF5In0.revoked"
        val store = MemoryTokenStore(CanvasTokenStore.Stored(revoked, CanvasFixtures.WEB_TOKEN_EXP))
        val http = FakeCanvasHttp { url, headers, _ ->
            scrape(url) ?: if (headers["Authorization"] == "Bearer $revoked") {
                CanvasHttp.Response(401, "")
            } else {
                CanvasHttp.Response(200, CanvasFixtures.text("songs_isrc_found.json"))
            }
        }
        val result = source(http, store).lookup("USUG12601729")

        assertTrue(result is CanvasLookup.Found)
        val calls = http.catalogRequests()
        assertEquals(2, calls.size)
        assertEquals("Bearer $revoked", calls[0].second["Authorization"])
        assertEquals("Bearer $webToken", calls[1].second["Authorization"])
        assertEquals(2, http.scrapeRequests().size) // page + bundle, once
        assertEquals(webToken, store.stored!!.token)
        assertEquals(CanvasFixtures.WEB_TOKEN_EXP, store.stored!!.expiresAtSec)
    }

    @Test
    fun `token refresh - an expired stored token is replaced before any lookup`() = runTest {
        val store = MemoryTokenStore(CanvasTokenStore.Stored("old", CanvasFixtures.NOW_SEC - 10))
        val http = catalogReplying("songs_isrc_found.json")
        source(http, store).lookup("USUG12601729")

        assertEquals("Bearer $webToken", http.catalogRequests().single().second["Authorization"])
    }

    @Test
    fun `a stored token that is still valid is reused without scraping`() = runTest {
        val store = MemoryTokenStore(CanvasTokenStore.Stored(webToken, CanvasFixtures.WEB_TOKEN_EXP))
        val http = catalogReplying("songs_isrc_miss.json")
        source(http, store).lookup("ZZZZZ9999999")
        assertTrue(http.scrapeRequests().isEmpty())
    }

    @Test
    fun `refused twice - fails without caching anything`() = runTest {
        val http = FakeCanvasHttp { url, _, _ -> scrape(url) ?: CanvasHttp.Response(401, "") }
        val result = source(http).lookup("USUG12601729")
        assertTrue(result is CanvasLookup.Failed)
    }

    @Test
    fun `server error - fails`() = runTest {
        val http = FakeCanvasHttp { url, _, _ -> scrape(url) ?: CanvasHttp.Response(503, "") }
        assertTrue(source(http).lookup("USUG12601729") is CanvasLookup.Failed)
    }

    @Test
    fun `configured token - official host first, then the web host when it shows no motion art`() = runTest {
        val http = FakeCanvasHttp { url, _, _ ->
            scrape(url) ?: if (url.startsWith("https://api.music.apple.com")) {
                CanvasHttp.Response(200, CanvasFixtures.text("songs_isrc_no_motion.json"))
            } else {
                CanvasHttp.Response(200, CanvasFixtures.text("songs_isrc_found.json"))
            }
        }
        val result = source(http, configured = "dev.token.value").lookup("USUG12601729")

        assertTrue(result is CanvasLookup.Found)
        val calls = http.catalogRequests()
        assertEquals("Bearer dev.token.value", calls[0].second["Authorization"])
        assertNull(calls[0].second["Origin"])
        assertTrue(calls[1].first.startsWith("https://amp-api.music.apple.com"))
    }

    @Test
    fun `configured token refused - falls back to the web token for good`() = runTest {
        val http = FakeCanvasHttp { url, headers, _ ->
            scrape(url) ?: if (headers["Authorization"] == "Bearer dev.token.value") {
                CanvasHttp.Response(401, "")
            } else {
                CanvasHttp.Response(200, CanvasFixtures.text("songs_isrc_found.json"))
            }
        }
        val tokens = CatalogTokenProvider(http, MemoryTokenStore(), "dev.token.value", nowSec = { CanvasFixtures.NOW_SEC })
        val source = CatalogCanvasSource(http, tokens)
        assertTrue(source.lookup("USUG12601729") is CanvasLookup.Found)
        assertFalse(tokens.hasConfiguredToken)
        assertNotEquals(CatalogToken.Kind.CONFIGURED, tokens.token()!!.kind)
    }

    @Test
    fun `only apple media hosts over https are accepted`() {
        assertTrue(CatalogCanvasSource.isAllowedMediaUrl(CanvasFixtures.FOUND_TALL_VIDEO))
        assertTrue(CatalogCanvasSource.isAllowedMediaUrl("https://is1-ssl.mzstatic.com/image/x.jpg"))
        assertFalse(CatalogCanvasSource.isAllowedMediaUrl("http://mvod.itunes.apple.com/a.m3u8"))
        assertFalse(CatalogCanvasSource.isAllowedMediaUrl("https://apple.com.evil.example/a.m3u8"))
        assertFalse(CatalogCanvasSource.isAllowedMediaUrl("https://evil.example/apple.com/a.m3u8"))
    }

    @Test
    fun `square is used when an album has no tall video`() {
        val body = """
            {"data":[{"id":"1","type":"songs","relationships":{"albums":{"data":[{"id":"2","type":"albums",
            "attributes":{"isCompilation":false,"editorialVideo":{"motionSquareVideo1x1":{
            "video":"https://mvod.itunes.apple.com/sq.m3u8","previewFrame":{"url":"https://is1-ssl.mzstatic.com/{w}x{h}bb.jpg","bgColor":"112233"}}}}}]}}}]}
        """.trimIndent()
        val cover = (CatalogCanvasSource.parseSongsResponse(body) as CanvasLookup.Found).cover
        assertEquals(CanvasShape.SQUARE, cover.shape)
        assertEquals("https://mvod.itunes.apple.com/sq.m3u8", cover.videoUrl)
    }
}
