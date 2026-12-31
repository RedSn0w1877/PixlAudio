package com.theveloper.pixelplay.presentation.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.diagnostics.DiagnosticsLog
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.text.SongSearchIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.withContext

/**
 * State of the "find in this page" search on a list of songs (playlist, album, liked songs).
 * The search text lives here; [results] is computed off the main thread and is null while the
 * search is not filtering.
 */
@Stable
class FindInListState internal constructor() {
    var visible by mutableStateOf(false)
        private set
    var query by mutableStateOf("")
    internal var results by mutableStateOf<List<Song>?>(null)

    /** True while a non-blank query is filtering the page. */
    val isFiltering: Boolean get() = visible && query.isNotBlank()

    fun show() {
        if (!visible) {
            visible = true
            DiagnosticsLog.event("FindInList", "opened")
        }
    }

    fun hide() {
        if (visible) DiagnosticsLog.event("FindInList", "closed")
        visible = false
        query = ""
        results = null
    }

    /** The list to show: the filtered songs while searching, otherwise [all]. */
    fun displayed(all: List<Song>): List<Song> = if (isFiltering) results ?: all else all
}

/**
 * Builds the search index once per list (on a background thread) and re-filters 80 ms after the
 * last keystroke, also off the main thread.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@Composable
fun rememberFindInList(songs: List<Song>): FindInListState {
    val state = remember { FindInListState() }
    val index by produceState<SongSearchIndex?>(initialValue = null, songs) {
        value = withContext(Dispatchers.Default) { SongSearchIndex(songs) }
    }
    LaunchedEffect(state, index) {
        val current = index ?: return@LaunchedEffect
        snapshotFlow { state.query }
            .distinctUntilChanged()
            .debounce { if (it.isBlank()) 0L else SEARCH_DEBOUNCE_MS }
            .mapLatest { q ->
                if (q.isBlank()) null
                else withContext(Dispatchers.Default) { current.filter(q) }
            }
            .collect { state.results = it }
    }
    return state
}

private const val SEARCH_DEBOUNCE_MS = 80L

/** Pulling the list down while it is already at the top opens the search. Takes nothing of the scrolling. */
@Composable
fun rememberFindPullConnection(state: FindInListState, listState: LazyListState): NestedScrollConnection {
    val thresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    return remember(state, listState, thresholdPx) {
        object : NestedScrollConnection {
            private var pulled = 0f

            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (available.y < 0f) pulled = 0f
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y > 0f && !listState.canScrollBackward) {
                    pulled += available.y
                    if (pulled > thresholdPx && !state.visible) {
                        pulled = 0f
                        state.show()
                    }
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                pulled = 0f
                return Velocity.Zero
            }
        }
    }
}
