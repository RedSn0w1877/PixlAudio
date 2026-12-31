package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.presentation.components.newlook.InPlaceOfList
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.screens.LocalConnectSpotify

/** A tab without anything in it. Where Spotify would fill it, it offers to connect: signed out, that is the way in. */
@Composable
internal fun LibraryNothing(tab: LibraryTabId, storageFilter: StorageFilter, colors: PageColors, padding: LibraryPadding) {
    val (title, text) = wordsFor(tab, storageFilter)
    val connect = LocalConnectSpotify.current?.takeIf { tab == LibraryTabId.SONGS || tab == LibraryTabId.ALBUMS || tab == LibraryTabId.ARTISTS }
    InPlaceOfList(
        icon = tab.symbol,
        title = stringResource(title),
        text = stringResource(text),
        colors = colors,
        bottom = padding.bottom,
        action = if (connect == null) null else stringResource(R.string.library_connect_spotify),
        onAction = { connect?.invoke() },
    )
}

/** Title and text. */
private fun wordsFor(tab: LibraryTabId, storageFilter: StorageFilter): Pair<Int, Int> = when (tab) {
    LibraryTabId.SONGS -> when (storageFilter) {
        StorageFilter.ALL -> R.string.library_empty_songs_all_title to R.string.library_empty_songs_all_subtitle
        StorageFilter.OFFLINE -> R.string.library_empty_songs_offline_title to R.string.library_empty_songs_offline_subtitle
        StorageFilter.ONLINE -> R.string.library_empty_songs_online_title to R.string.library_empty_songs_online_subtitle
    }

    LibraryTabId.ALBUMS -> when (storageFilter) {
        StorageFilter.ALL -> R.string.library_empty_albums_all_title to R.string.library_empty_albums_all_subtitle
        StorageFilter.OFFLINE -> R.string.library_empty_albums_offline_title to R.string.library_empty_albums_offline_subtitle
        StorageFilter.ONLINE -> R.string.library_empty_albums_online_title to R.string.library_empty_albums_online_subtitle
    }

    LibraryTabId.ARTISTS -> when (storageFilter) {
        StorageFilter.ALL -> R.string.library_empty_artists_all_title to R.string.library_empty_artists_all_subtitle
        StorageFilter.OFFLINE -> R.string.library_empty_artists_offline_title to R.string.library_empty_artists_offline_subtitle
        StorageFilter.ONLINE -> R.string.library_empty_artists_online_title to R.string.library_empty_artists_online_subtitle
    }

    LibraryTabId.LIKED -> when (storageFilter) {
        StorageFilter.ALL -> R.string.library_empty_liked_all_title to R.string.library_empty_liked_all_subtitle
        StorageFilter.OFFLINE -> R.string.library_empty_liked_offline_title to R.string.library_empty_liked_offline_subtitle
        StorageFilter.ONLINE -> R.string.library_empty_liked_online_title to R.string.library_empty_liked_online_subtitle
    }

    LibraryTabId.FOLDERS -> R.string.library_empty_folders_title to R.string.library_empty_folders_subtitle

    LibraryTabId.PLAYLISTS -> R.string.library_empty_playlists_title to R.string.library_empty_playlists_subtitle
}
