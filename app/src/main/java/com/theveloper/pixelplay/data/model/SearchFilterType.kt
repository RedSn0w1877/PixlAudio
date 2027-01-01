package com.theveloper.pixelplay.data.model

import androidx.compose.runtime.Immutable

/** What the search shows: everything, or only one kind. */
@Immutable
enum class SearchFilterType {
    ALL,
    SONGS,
    ALBUMS,
    ARTISTS,
    PLAYLISTS
}
