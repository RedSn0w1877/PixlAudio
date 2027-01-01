package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.mutableStateMapOf
import androidx.paging.compose.LazyPagingItems
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.data.model.Song

/**
 * What the head of the library has to know about the lists below it. A list is only read once its page
 * is near, page by page, so it reports here instead of being handed up.
 */
@Stable
internal class LibraryLists {
    /** How long the lists are, with the filters that are on. A tab that was not read yet is missing. */
    val counts = mutableStateMapOf<LibraryTabId, Int>()
    private val items = mutableMapOf<LibraryTabId, LazyPagingItems<*>>()

    /** The first song of a tab, if it is still in memory. */
    fun first(tab: LibraryTabId): Song? = items[tab]?.takeIf { it.itemCount > 0 }?.peek(0) as? Song

    @Composable
    fun Watch(tab: LibraryTabId, list: LazyPagingItems<*>, isReading: Boolean) {
        val shows = list.shows(isReading)
        val count = list.itemCount
        SideEffect {
            items[tab] = list
            if (shows == ListShows.ITEMS || shows == ListShows.NOTHING) counts[tab] = count
        }
    }
}
