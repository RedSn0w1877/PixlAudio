package com.theveloper.pixelplay.data.canvas

import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The ISRC search for songs the library has no ISRC for, against a reply recorded live on 2026-12-04. */
class CatalogIsrcSearchTest {

    private val page = CanvasFixtures.text("web_player_page.html")
    private val bundle = CanvasFixtures.text("web_player_bundle.js")
    private val reply = CanvasFixtures.text("search_songs_blinding_lights.json")
    private val candidates = CatalogIsrcSearch.parseCandidates(reply)!!

    private fun scrape(url: String): CanvasHttp.Response? = when {
        url == CatalogTokenProvider.WEB_PLAYER_PAGE -> CanvasHttp.Response(200, page)
        url == CatalogTokenProvider.WEB_PLAYER_ORIGIN + "/assets/index~BNq2E3hH4J.js" -> CanvasHttp.Response(200, bundle)
        else -> null
    }

    private fun search(http: CanvasHttp) =
        CatalogIsrcSearch(http, CatalogTokenProvider(http, MemoryTokenStore(), "", nowSec = { CanvasFixtures.NOW_SEC }))

    @Test
    fun `parses every song with an isrc`() {
        assertEquals(10, candidates.size)
        assertEquals(CatalogIsrcSearch.Candidate("Blinding Lights", "The Weeknd", 201570L, "USUG11904206"), candidates.first())
    }

    @Test
    fun `finds the studio recording, never the live, remix or instrumental take`() {
        val hit = CatalogIsrcSearch.bestMatch("Blinding Lights", "The Weeknd", 200_040L, candidates)
        assertEquals("USUG11904206", hit!!.isrc)
        assertEquals("USUG12301675", CatalogIsrcSearch.bestMatch("Blinding Lights (Live)", "The Weeknd", 253_000L, candidates)!!.isrc)
        // A tag that changes the recording stays part of the title, dashed or bracketed alike.
        assertEquals("USUG12003586", CatalogIsrcSearch.bestMatch("Blinding Lights - Instrumental", "The Weeknd", 0L, candidates)?.isrc)
        assertEquals("USUG12003586", CatalogIsrcSearch.bestMatch("Blinding Lights (Instrumental)", "The Weeknd", 0L, candidates)?.isrc)
    }

    @Test
    fun `a different artist or length does not match`() {
        assertNull(CatalogIsrcSearch.bestMatch("Blinding Lights", "Someone Else", 200_000L, candidates))
        assertNull(CatalogIsrcSearch.bestMatch("Blinding Lights", "The Weeknd", 230_000L, candidates))
        assertNull(CatalogIsrcSearch.bestMatch("Blinding", "The Weeknd", 200_000L, candidates))
        assertNull(CatalogIsrcSearch.bestMatch("Blinding Lights", "Unknown Artist", 200_000L, candidates))
    }

    @Test
    fun `featured credits, remaster tags, accents and the second artist don't stop a match`() {
        val c = listOf(CatalogIsrcSearch.Candidate("Lose Control (feat. Bea)", "Beyoncé & Jay-Z", 180_000L, "USAAA2600001"))
        assertEquals("USAAA2600001", CatalogIsrcSearch.bestMatch("Lose Control - 2011 Remaster", "Beyonce, Someone", 181_000L, c)?.isrc)
        assertEquals("USAAA2600001", CatalogIsrcSearch.bestMatch("Lose Control feat. Bea", "Jay-Z", 179_000L, c)?.isrc)
        // "with" inside a title is part of it, not a credit.
        assertFalse(CatalogIsrcSearch.normalizedTitle("Dancing with Myself") == CatalogIsrcSearch.normalizedTitle("Dancing with a Stranger"))
        assertEquals("dancing with myself", CatalogIsrcSearch.normalizedTitle("Dancing with Myself (with Someone)"))
    }

    @Test
    fun `artist names match whole, never inside a word`() {
        assertTrue(CatalogIsrcSearch.artistMatches("the weeknd", "The Weeknd & ROSALÍA"))
        assertFalse(CatalogIsrcSearch.artistMatches("weeknd", "The Weeknds"))
        assertTrue(CatalogIsrcSearch.artistMatches("simon", "Simon & Garfunkel"))
    }

    @Test
    fun `search url carries only the term`() {
        val url = CatalogIsrcSearch.searchUrl(CatalogToken.Kind.WEB, "us", "The Weeknd Blinding Lights")
        assertEquals("https://amp-api.music.apple.com/v1/catalog/us/search?term=The%20Weeknd%20Blinding%20Lights&types=songs&limit=10", url)
        assertEquals("The Weeknd Blinding Lights", CatalogIsrcSearch.searchTerm("Blinding Lights (feat. X)", "The Weeknd, X"))
        assertNull(CatalogIsrcSearch.searchTerm("Song", "Unknown Artist"))
    }

    @Test
    fun `end to end over the fake http, with the token and origin`() = runTest {
        val http = FakeCanvasHttp { url, _, _ -> scrape(url) ?: CanvasHttp.Response(200, reply) }
        val result = search(http).find("Blinding Lights", "The Weeknd", 200_046L)
        assertEquals(CatalogIsrcSearch.Result.Found("USUG11904206"), result)
        val (url, headers) = http.catalogRequests().single()
        assertTrue(url.contains("/v1/catalog/us/search?term=The%20Weeknd%20Blinding%20Lights"))
        assertEquals("https://music.apple.com", headers["Origin"])
    }

    @Test
    fun `no strict match says how many it saw, a server error is a failure`() = runTest {
        val miss = search(FakeCanvasHttp { url, _, _ -> scrape(url) ?: CanvasHttp.Response(200, reply) })
            .find("Blinding Lights", "Nobody", 200_046L)
        assertEquals(CatalogIsrcSearch.Result.NoMatch(10), miss)
        val down = search(FakeCanvasHttp { url, _, _ -> scrape(url) ?: CanvasHttp.Response(503, "") })
            .find("Blinding Lights", "The Weeknd", 200_046L)
        assertEquals(CatalogIsrcSearch.Result.Failed("search: HTTP 503"), down)
    }

    @Test
    fun `a token that can't be had names the failing step`() = runTest {
        val http = FakeCanvasHttp { url, _, _ ->
            if (url == CatalogTokenProvider.WEB_PLAYER_PAGE) CanvasHttp.Response(403, "") else CanvasHttp.Response(200, reply)
        }
        val result = search(http).find("Blinding Lights", "The Weeknd", 200_046L)
        assertEquals(CatalogIsrcSearch.Result.Failed("token: page HTTP 403"), result)
        assertTrue(http.catalogRequests().isEmpty())
    }
}
