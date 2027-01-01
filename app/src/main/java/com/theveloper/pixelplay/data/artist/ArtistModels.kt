package com.theveloper.pixelplay.data.artist

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable

/** A song as the online catalogue lists it. It says nothing about where its audio comes from. */
@Immutable
@Serializable
data class OnlineTrack(
    val id: String,
    val title: String,
    /** Who is on it, the way it is credited. */
    val artist: String,
    /** The same one by one, the main one first, when the catalogue said so. */
    val artists: List<String> = emptyList(),
    val album: String = "",
    /** `2025-09-26`, or only its year. Empty when unknown. */
    val date: String = "",
    val durationMs: Long = 0L,
    val isrc: String? = null,
    val cover: String? = null,
    val number: Int = 0,
    val disc: Int = 1,
) {
    val year: Int get() = date.take(4).toIntOrNull() ?: 0
}

enum class ReleaseKind { ALBUM, EP, SINGLE }

@Immutable
@Serializable
data class OnlineRelease(
    val id: String,
    /** Without the catalogue's own "- Single" or "- EP". */
    val title: String,
    val artist: String,
    val date: String = "",
    val cover: String? = null,
    val tracks: Int = 0,
    val kind: ReleaseKind = ReleaseKind.ALBUM,
) {
    val year: Int get() = date.take(4).toIntOrNull() ?: 0
}

@Immutable
@Serializable
data class OnlineArtistRef(val id: String, val name: String, val picture: String? = null)

/** A picture somewhere in the catalogue. */
@Immutable
@Serializable
data class OnlinePicture(val url: String, val width: Int, val height: Int)

/** An artist's page in the online catalogue, without what has no place in this app. */
@Immutable
@Serializable
data class OnlineArtist(
    val id: String,
    val name: String,
    val picture: String? = null,
    val genre: String = "",
    /** The town they are from. */
    val from: String = "",
    val about: String = "",
    /** Their own lettering. */
    val lettering: OnlinePicture? = null,
    val latest: OnlineRelease? = null,
    val topSongs: List<OnlineTrack> = emptyList(),
    val albums: List<OnlineRelease> = emptyList(),
    val singles: List<OnlineRelease> = emptyList(),
    val similar: List<OnlineArtistRef> = emptyList(),
)

/** What the app knows about an artist before anybody is asked: enough to tell two of the same name apart. */
class KnownArtist(val name: String, val songs: List<KnownSong>)

class KnownSong(val title: String, val album: String = "", val isrc: String? = null, val durationMs: Long = 0L)
