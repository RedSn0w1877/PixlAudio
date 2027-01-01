package com.theveloper.pixelplay.presentation.screens.artist

import androidx.compose.runtime.Immutable
import com.theveloper.pixelplay.data.artist.OnlineArtistRef
import com.theveloper.pixelplay.presentation.viewmodel.ArtistParts
import com.theveloper.pixelplay.presentation.viewmodel.ArtistRelease
import com.theveloper.pixelplay.presentation.viewmodel.NameLook

/** Everything an artist's page shows. */
@Immutable
internal data class ArtistContent(
    val name: String,
    val picture: String?,
    val look: NameLook,
    /** Under the name: "Pop · Stockholm", or what the library has. */
    val line: String,
    /** Null while it is being found out. */
    val parts: ArtistParts?,
    /** What for is known only once the library and the disk have been looked at: nothing is written below the buttons before. */
    val isAsking: Boolean,
    /** Some of their songs are the listener's. */
    val isInLibrary: Boolean,
    val isLoved: Boolean,
    val canPlay: Boolean,
    /** Nothing at all is known yet. */
    val isReading: Boolean,
    /** The release that was tapped is being fetched, to be played. */
    val fetching: String? = null,
)

/** Everything that can be asked for on it. What songs do is in the list's own tools. */
internal sealed interface ArtistAsk {
    data object Back : ArtistAsk
    data object Share : ArtistAsk
    data object Play : ArtistAsk
    data object Shuffle : ArtistAsk
    data class Love(val isLoved: Boolean) : ArtistAsk
    data object EverySong : ArtistAsk
    data class Open(val release: ArtistRelease) : ArtistAsk
    data class PlayRelease(val release: ArtistRelease) : ArtistAsk
    data class OpenArtist(val artist: OnlineArtistRef) : ArtistAsk
}
