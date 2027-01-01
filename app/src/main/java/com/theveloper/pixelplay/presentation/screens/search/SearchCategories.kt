package com.theveloper.pixelplay.presentation.screens.search

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.data.model.Genre
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableMap

/**
 * Una categoría del explorador.
 *
 * Es deliberadamente una lista fija y no algo derivado de la biblioteca: las etiquetas de
 * género de los ficheros locales están medio vacías, y las pistas importadas de Spotify
 * llegan directamente sin género, así que "explorar por género" acababa mostrando cuatro
 * cajones sueltos. Estas llevan al catálogo en vivo, donde sí hay algo que descubrir.
 *
 * @param query lo que se busca en el catálogo al tocarla. Se separa del nombre porque el
 *   término que mejor busca no siempre es el que mejor se lee en una tarjeta.
 */
@Immutable
data class SearchCategory(
    val id: String,
    val name: String,
    val query: String = name
)

val DefaultSearchCategories: ImmutableList<SearchCategory> = persistentListOf(
    SearchCategory("lofi", "Lo-fi", "lofi beats"),
    SearchCategory("pop", "Pop"),
    SearchCategory("hiphop", "Hip-Hop"),
    SearchCategory("rock", "Rock"),
    SearchCategory("rnb", "R&B"),
    SearchCategory("electronic", "Electronic"),
    SearchCategory("indie", "Indie"),
    SearchCategory("jazz", "Jazz"),
    SearchCategory("metal", "Metal"),
    SearchCategory("classical", "Classical"),
    SearchCategory("kpop", "K-Pop"),
    SearchCategory("latin", "Latin"),
    SearchCategory("soul", "Soul"),
    SearchCategory("country", "Country"),
    SearchCategory("punk", "Punk"),
    SearchCategory("ambient", "Ambient")
)

/**
 * What the tiles under "Browse" show.
 *
 * @param startStations a tile plays a station of the listener's own songs, where there are any.
 * @param covers the picture of a category, by its id. They are covers of the listener's own songs; without
 *   one the tile has the sign of its genre.
 * @param genreCovers the same for the genres of the library.
 */
@Immutable
data class BrowseTiles(
    val categories: ImmutableList<SearchCategory> = DefaultSearchCategories,
    val startStations: Boolean = false,
    val covers: ImmutableMap<String, String> = persistentMapOf(),
    val genreCovers: ImmutableMap<String, String> = persistentMapOf(),
)

internal object BrowseCovers {
    /**
     * One cover for each tile.
     *
     * @param inBrain covers by the category's name, from what the app knows about the songs.
     * @param byTag covers by a genre's name in small letters, from the tags of the songs.
     */
    fun tiles(
        categories: ImmutableList<SearchCategory>,
        genres: List<Genre>,
        startStations: Boolean,
        inBrain: Map<String, List<String>>,
        byTag: Map<String, List<String>>,
    ) = BrowseTiles(
        categories = categories,
        startStations = startStations,
        covers = spread(categories.associate { it.id to inBrain[it.name].orEmpty() + byTag[it.name.lowercase()].orEmpty() }),
        genreCovers = spread(genres.associate { it.id to byTag[it.name.trim().lowercase()].orEmpty() }),
    )

    /** Each gets its first cover that no other one has. Only when none is left do two of them share one. */
    private fun spread(wishes: Map<String, List<String>>): ImmutableMap<String, String> {
        val taken = HashSet<String>()
        return wishes.mapNotNull { (id, covers) ->
            val cover = covers.firstOrNull { it !in taken } ?: covers.firstOrNull() ?: return@mapNotNull null
            taken += cover
            id to cover
        }.toMap().toImmutableMap()
    }
}
