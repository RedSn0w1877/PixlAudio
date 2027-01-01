package com.theveloper.pixelplay.presentation.screens.search

import com.theveloper.pixelplay.data.model.Genre
import kotlinx.collections.immutable.persistentListOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPartsTest {

    private val rock = SearchCategory("rock", "Rock")
    private val metal = SearchCategory("metal", "Metal")
    private val jazz = SearchCategory("jazz", "Jazz")

    private fun covers(inBrain: Map<String, List<String>>, byTag: Map<String, List<String>> = emptyMap(), genres: List<Genre> = emptyList()) =
        BrowseCovers.tiles(persistentListOf(rock, metal, jazz), genres, startStations = true, inBrain = inBrain, byTag = byTag)

    @Test
    fun `every tile gets a cover of its own as long as there are enough`() {
        val tiles = covers(mapOf("Rock" to listOf("a", "b"), "Metal" to listOf("a", "c")))
        assertEquals(mapOf("rock" to "a", "metal" to "c"), tiles.covers.toMap())
        assertEquals("one is better than none", mapOf("rock" to "a", "metal" to "a"), covers(mapOf("Rock" to listOf("a"), "Metal" to listOf("a"))).covers.toMap())
    }

    @Test
    fun `what the app knows goes before the tags`() {
        val tiles = covers(mapOf("Rock" to listOf("a")), byTag = mapOf("rock" to listOf("t"), "jazz" to listOf("j")), genres = listOf(Genre("ROCK", "Rock "), Genre("x", "Unknown")))
        assertEquals(mapOf("rock" to "a", "jazz" to "j"), tiles.covers.toMap())
        assertEquals(mapOf("ROCK" to "t"), tiles.genreCovers.toMap())
        assertTrue(tiles.startStations)
    }

    /** White on the brightest photo there is, wherever the name and the line under it can stand. */
    @Test
    fun `the words on the card can be read on any photo`() {
        fun contrast(ink: Float, x: Float, y: Float): Float {
            val left = BestCardVeil.left(x, y)
            fun linear(v: Float) = if (v <= 0.04045f) v / 12.92f else Math.pow((v + 0.055) / 1.055, 2.4).toFloat()
            return (linear(ink + (1f - ink) * left) + 0.05f) / (linear(left) + 0.05f)
        }
        // The card is 358 x 190. The name ends 92 before its end; the last of two lines begins at 110, the first at 75.
        for (x in 22..266 step 4) {
            for (y in 110..172 step 4) assertTrue("name at $x, $y", contrast(1f, x / 358f, y / 190f) >= 4.5f)
            for (y in 75..110 step 4) assertTrue("large letters at $x, $y", contrast(1f, x / 358f, y / 190f) >= 3f)
        }
        for (x in 22..266 step 4) for (y in 152..172 step 4) assertTrue("line at $x, $y", contrast(0.8f, x / 358f, y / 190f) >= 4.5f)
        // And the face is still there.
        assertTrue(BestCardVeil.left(0.7f, 0.2f) > 0.45f)
    }
}
