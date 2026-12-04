package com.theveloper.pixelplay.data.canvas

import com.theveloper.pixelplay.data.model.Song
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class CanvasIsrcFinderTest {

    private val reply = CanvasFixtures.text("search_songs_blinding_lights.json")
    private val bundle = CanvasFixtures.text("web_player_bundle.js")
    private val page = CanvasFixtures.text("web_player_page.html")

    private val song = Song.emptySong().copy(
        id = "s1", title = "Blinding Lights", artist = "The Weeknd", duration = 200_046L, spotifyId = "0VjIjW4GlUZAMYd2vXMi3b",
    )

    private fun http(status: Int = 200) = FakeCanvasHttp { url, _, _ ->
        when (url) {
            CatalogTokenProvider.WEB_PLAYER_PAGE -> CanvasHttp.Response(200, page)
            CatalogTokenProvider.WEB_PLAYER_ORIGIN + "/assets/index~BNq2E3hH4J.js" -> CanvasHttp.Response(200, bundle)
            else -> CanvasHttp.Response(status, reply)
        }
    }

    private fun finder(http: FakeCanvasHttp, library: String? = null, stored: MutableList<Pair<String, String>> = ArrayList()) =
        CanvasIsrcFinder(
            fromLibrary = { library },
            search = CatalogIsrcSearch(http, CatalogTokenProvider(http, MemoryTokenStore(), "", nowSec = { CanvasFixtures.NOW_SEC })),
            remember = { s, isrc -> stored += s.id to isrc },
        )

    @Test
    fun `the library's isrc wins and nothing is searched`() = runTest {
        val http = http()
        val answer = finder(http, library = "GBAAA0000001").find(song, mayUseNetwork = true)
        assertEquals(CanvasIsrcFinder.Answer.Found("GBAAA0000001", CanvasIsrcFinder.Origin.LIBRARY), answer)
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun `no isrc in the library - a strict search finds it, stores it, and remembers it`() = runTest {
        val http = http()
        val stored = ArrayList<Pair<String, String>>()
        val f = finder(http, stored = stored)
        val first = f.find(song, mayUseNetwork = true)
        assertEquals(CanvasIsrcFinder.Answer.Found("USUG11904206", CanvasIsrcFinder.Origin.SEARCH), first)
        assertEquals(listOf("s1" to "USUG11904206"), stored)
        val searches = http.catalogRequests().size
        assertEquals(first, f.find(song, mayUseNetwork = false))
        assertEquals(searches, http.catalogRequests().size)
    }

    @Test
    fun `without network permission it waits instead of searching`() = runTest {
        val http = http()
        val answer = finder(http).find(song, mayUseNetwork = false)
        assertTrue(answer is CanvasIsrcFinder.Answer.Missing && answer.waitingForNetwork)
        assertTrue(http.requests.isEmpty())
    }

    @Test
    fun `a miss is remembered, a failure is not`() = runTest {
        val http = http()
        val f = finder(http)
        val other = song.copy(id = "s2", artist = "Nobody")
        val miss = f.find(other, mayUseNetwork = true)
        assertTrue(miss is CanvasIsrcFinder.Answer.Missing && !miss.waitingForNetwork)
        val count = http.catalogRequests().size
        f.find(other, mayUseNetwork = true)
        assertEquals(count, http.catalogRequests().size)

        val down = finder(http(503))
        assertEquals(CanvasIsrcFinder.Answer.Failed("search: HTTP 503"), down.find(song, mayUseNetwork = true))
    }
}
