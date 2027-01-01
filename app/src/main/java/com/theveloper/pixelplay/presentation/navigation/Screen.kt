package com.theveloper.pixelplay.presentation.navigation

import androidx.compose.runtime.Immutable


/** Optional arguments of a route, the ones that are there. */
private fun argumentsOf(vararg arguments: Pair<String, String?>): String {
    val given = arguments.filter { !it.second.isNullOrBlank() }
    if (given.isEmpty()) return ""
    return given.joinToString("&", prefix = "?") { (key, value) -> key + "=" + java.net.URLEncoder.encode(value, "UTF-8").replace("+", "%20") }
}

@Immutable
sealed class Screen(val route: String) {
    object Home : Screen("home")
    object Search : Screen("search")
    object Library : Screen("library")
    object Settings : Screen("settings")
    object Plus : Screen("plus")
    object PlusLicenseDebug : Screen("plus_license_debug")
    object Accounts : Screen("settings_accounts")
    object SettingsCategory : Screen("settings_category/{categoryId}?toTidal={toTidal}") {
        fun createRoute(categoryId: String, toTidal: Boolean = false) = "settings_category/$categoryId?toTidal=$toTidal"
    }
    object PaletteStyle : Screen("palette_style_settings")
    object Experimental : Screen("experimental_settings")
    /** Settings › Experimental › Cloud processing (Cloud Studio) and its queue. */
    object CloudProcessing : Screen("cloud_processing")
    object CloudQueue : Screen("cloud_queue")
    object NavBarCrRad : Screen("nav_bar_corner_radius")
    object PlaylistDetail : Screen("playlist_detail/{playlistId}") {
        fun createRoute(playlistId: String) = "playlist_detail/$playlistId"
    }

    object  DailyMixScreen : Screen("daily_mix")
    object YourMixScreen : Screen("your_mix")
    object RecentlyPlayed : Screen("recently_played")
    object Stats : Screen("stats")
    object GenreDetail : Screen("genre_detail/{genreId}") { // New screen
        fun createRoute(genreId: String) = "genre_detail/$genreId"
    }
    // La ruta base es "album_detail". La ruta completa con el argumento se define en AppNavigation.
    object AlbumDetail : Screen("album_detail/{albumId}") {
        // Función de ayuda para construir la ruta de navegación con el ID del álbum.
        fun createRoute(albumId: Long) = "album_detail/$albumId"
    }

    /**
     * Any artist. With a [name][createRoute] also one the library has nothing of; [online] is the id in the online
     * catalogue when it is known, and [song] one of their songs, which tells two artists of the same name apart.
     */
    object ArtistDetail : Screen("artist_detail/{artistId}?name={name}&online={online}&song={song}") {
        fun createRoute(artistId: Long, name: String? = null, online: String? = null, song: String? = null) =
            "artist_detail/$artistId" + argumentsOf("name" to name, "online" to online, "song" to song)

        /** The artist [artistId] of a song, by default its first one. */
        fun createRoute(of: com.theveloper.pixelplay.data.model.Song, artistId: Long = of.artistId): String {
            val name = of.artists.firstOrNull { it.id == artistId }?.name ?: of.primaryArtist.name
            val id = if (artistId == -1L || artistId == 0L) com.theveloper.pixelplay.data.spotify.SpotifyRepository.unifiedArtistId(name) else artistId
            return createRoute(id, name, song = of.title)
        }
    }

    /** Every song by an artist, with search and order. */
    object ArtistSongs : Screen("artist_songs/{artistId}?name={name}&online={online}") {
        fun createRoute(artistId: Long, name: String, online: String?) = "artist_songs/$artistId" + argumentsOf("name" to name, "online" to online)
    }

    /** An album of the online catalogue. */
    object OnlineAlbum : Screen("online_album/{albumId}?artist={artist}") {
        fun createRoute(albumId: String, artistId: Long) = "online_album/$albumId?artist=$artistId"
    }

    object EditTransition : Screen("edit_transition?playlistId={playlistId}") {
        fun createRoute(playlistId: String?) =
            if (playlistId != null) "edit_transition?playlistId=$playlistId" else "edit_transition"
    }

    object About : Screen("about")
    object OpenSourceLicenses : Screen("open_source_licenses")
    object Diagnostics : Screen("diagnostics")
    object EasterEgg : Screen("easter_egg")

    /** Cover Flow full screen (owner item 5): opened by turning the phone on Library > Albums ([rotated]); inline it is an Albums view mode. */
    object CoverFlow : Screen("cover_flow?rotated={rotated}") {
        fun createRoute(rotated: Boolean = false) = "cover_flow?rotated=$rotated"
    }

    object ArtistSettings : Screen("artist_settings")
    object BlockedArtists : Screen("blocked_artists")
    /** Your sound (stage 3, docs/brain-spec.md 8.6). */
    object YourSound : Screen("your_sound")
    object EndlessIntro : Screen("endless_intro")

    /** A genre page built from the atlas alone (stage 3, 8.7). */
    object GenrePage : Screen("genre_page/{atlasId}") {
        fun createRoute(atlasId: Int) = "genre_page/$atlasId"
    }

    /** Settings > Developer mode > Brain data (stage 2b). */
    object BrainData : Screen("brain_data")

    /** One made-for-you list (Daily Mix 2..K, First Listen, Just Dropped) opened from Home (docs/brain-spec.md, 8.2). */
    object MixDetail : Screen("made_for_you/{mixId}") {
        fun createRoute(mixId: String) = "made_for_you/${java.net.URLEncoder.encode(mixId, "UTF-8")}"
    }

    /** "Pick three artists you love" (docs/brain-spec.md, 8.10). */
    object ArtistPicker : Screen("artist_picker")
    object ListeningHistory : Screen("listening_history")
    object TasteChanges : Screen("taste_changes")
    object DelimiterConfig : Screen("delimiter_config")
    object WordDelimiterConfig : Screen("word_delimiter_config")
    object Equalizer : Screen("equalizer")
    object DeviceCapabilities : Screen("device_capabilities")
    /** Song Tap: send the playing song to a phone nearby, or take one (handoff/2026-11-20-song-tap.md). */
    object SongTap : Screen("song_tap")
    /** Listen Party: two to four phones in one room play one song together (docs/listen-party-spec.md). */
    object ListenParty : Screen("listen_party")
    object SongTapDiagnostics : Screen("song_tap_diagnostics")
    /** Developer mode: the camera, the plate the scanner found and the last results for the Pixl ring code. */
    object RingCodeDiagnostics : Screen("ring_code_diagnostics")
    object SpotifyDashboard : Screen("spotify_dashboard")
    object SpotifyBrowse : Screen("spotify_browse?q={query}") {
        /**
         * @param query búsqueda con la que abrir el explorador. Vacío abre el inicio
         *   ("lo más escuchado"); las categorías de la pantalla de búsqueda pasan aquí
         *   su género para que los resultados salgan del catálogo en vivo.
         */
        fun createRoute(query: String = ""): String =
            "spotify_browse?q=" + java.net.URLEncoder.encode(query, "UTF-8")
    }
    object YouTubeLogin : Screen("youtube_login")
    /** Friends: this week's minutes, what friends play now, the listener's sharing switches. */
    object SpotifyFriends : Screen("spotify_friends")
    /** Friends: Spotify's web sign-in, for the friend feed. */
    object SpotifyWebLogin : Screen("spotify_web_login")
    /** Settings, Playback, Tidal: Tidal's own sign-in page. */
    object TidalLogin : Screen("tidal_login")

}
