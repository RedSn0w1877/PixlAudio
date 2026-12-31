package com.theveloper.pixelplay.presentation.viewmodel

import androidx.lifecycle.viewModelScope
import androidx.paging.cachedIn
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
class LibraryViewModel @Inject constructor(
    private val libraryStateHolder: LibraryStateHolder
) : ViewModel() {

    val songsPagingFlow = libraryStateHolder.songsPagingFlow.cachedIn(viewModelScope)

    val albumsPagingFlow = libraryStateHolder.albumsPagingFlow.cachedIn(viewModelScope)

    val artistsPagingFlow = libraryStateHolder.artistsPagingFlow.cachedIn(viewModelScope)

    val favoritesPagingFlow = libraryStateHolder.favoritesPagingFlow.cachedIn(viewModelScope)

    val isLoadingLibrary = libraryStateHolder.isLoadingLibrary

    val newestAlbumCover = libraryStateHolder.newestAlbumCover
    val artistsAsList = libraryStateHolder.artistsAsList
    val playlistsAsList = libraryStateHolder.playlistsAsList

    /** How many songs are liked, null until that is known. Like the cover, still there when the page comes back from an album. */
    val likedCount: StateFlow<Int?> = libraryStateHolder.favoriteSongCountFlow
        .map<Int, Int?> { it }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
    val likedCover = libraryStateHolder.likedCover.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun setArtistsAsList(asList: Boolean) = libraryStateHolder.setArtistsAsList(asList)
    fun setPlaylistsAsList(asList: Boolean) = libraryStateHolder.setPlaylistsAsList(asList)
}
