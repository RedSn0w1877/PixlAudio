package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.lazy.LazyListPrefetchStrategy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/** A row that goes sideways gets three of its cards ready before it is scrolled into sight. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun rememberSidewaysState(): LazyListState {
    val ahead = remember { LazyListPrefetchStrategy(nestedPrefetchItemCount = 3) }
    return rememberLazyListState(prefetchStrategy = ahead)
}
