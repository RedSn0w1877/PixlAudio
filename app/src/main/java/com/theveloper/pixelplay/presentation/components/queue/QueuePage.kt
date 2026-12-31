package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.PlayBlockedSongDialog
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageEdges
import com.theveloper.pixelplay.presentation.components.newlook.PageGround
import com.theveloper.pixelplay.presentation.components.newlook.PageGroundFill
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageScrollBar
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.viewmodel.QueueWhy
import kotlin.math.abs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import sh.calvin.reorderable.rememberReorderableLazyListState

/** What the app itself put into the queue, and what it has to say about the songs. */
@Immutable
internal data class QueuePicks(
    /** The ids of its suggestions. */
    val ids: Set<String> = emptySet(),
    /** The reason of each, by song id. */
    val why: Map<String, QueueWhy> = emptyMap(),
    /** Notes about the next few songs, by place in the queue. */
    val notes: Map<Int, String> = emptyMap(),
    /** They are the host's of Endless Listening. */
    val hostNotes: Boolean = false,
)

/** The list ends this far above the system bar, fading out. */
private val BottomFade = 66.dp

/** Between the head and the first row. A scrolled row fades out in here. */
private val TopFade = 18.dp

/** Under this height the head takes one line instead of two. */
private val LowWindow = 480.dp

/** How long the player may take to move a song before the list goes back to what the player says. */
private const val MOVE_WAIT_MS = 1_500L

/** Further than this the list jumps instead of rolling there. */
private const val FAR_ROWS = 20

/**
 * The queue: what plays now as the one filled card, and the songs after it, to drag, swipe away and tap.
 * The ground stays where it is while the list scrolls, and the list fades out at both ends.
 *
 * Nothing in here follows the clock. With a song change only the rows that change are composed.
 *
 * @param playing where the playing song stands in the player's queue, -1 for nowhere.
 * @param showPlayed whether the songs before it are shown too.
 * @param moving whether there is sound and the page is seen: the bars on the card move.
 * @param insets the system bars.
 * @param autoplayLine "Autoplay" with its switch and three choices. It stands over the first suggestion
 *   (then with a button for other ones), or at the end while there is none.
 * @param sheetOffset how far the sheet is pulled down, in px.
 * @param onTop lies over everything, above the system bar.
 */
@Composable
internal fun QueuePage(
    order: QueueOrder,
    playing: Int,
    showPlayed: Boolean,
    head: QueueHead,
    moving: Boolean,
    picks: QueuePicks,
    selection: QueueSelection,
    colors: PageColors,
    ground: PageGround,
    actions: QueueActions,
    listState: LazyListState,
    insets: PaddingValues,
    pull: QueueSheetPull,
    sheetOffset: () -> Float,
    modifier: Modifier = Modifier,
    onAskHost: (() -> Unit)? = null,
    autoplayLine: @Composable (withSuggestions: Boolean) -> Unit = {},
    onTop: @Composable BoxScope.() -> Unit = {},
) {
    val from = if (showPlayed || playing < 0) 0 else playing
    val scope = rememberCoroutineScope()
    val direction = LocalLayoutDirection.current
    val low = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } < LowWindow
    val start = insets.calculateStartPadding(direction)
    val end = insets.calculateEndPadding(direction)
    var listTop by remember { mutableIntStateOf(0) }
    val goToPlaying = { scope.launch { listState.goTo(playing - from) }; Unit }

    // Takes every touch, or one beside the rows would reach the player behind the queue.
    Box(modifier.fillMaxSize().semantics { isTraversalGroup = true }.pointerInput(Unit) { }) {
        PageGroundFill(ground, Modifier.fillMaxSize())
        Column(Modifier.fillMaxSize()) {
            QueueHeader(
                head = head,
                selection = selection,
                colors = colors,
                actions = actions,
                low = low,
                onGoToPlaying = goToPlaying,
                onChooseAll = { selection.chooseAll(order.rows, from) },
                onAskHost = onAskHost,
                modifier = Modifier
                    .onSizeChanged { listTop = it.height }
                    .pullsQueue(pull)
                    .padding(start = start, top = insets.calculateTopPadding(), end = end),
            )
            // The head says that it is empty.
            if (!head.isEmpty) {
                QueueList(
                    order = order,
                    playing = playing,
                    from = from,
                    moving = moving,
                    picks = picks,
                    selection = selection,
                    colors = colors,
                    actions = actions,
                    listState = listState,
                    contentPadding = PaddingValues(
                        start = PageSide + start,
                        top = TopFade,
                        end = PageSide + end,
                        bottom = BottomFade + insets.calculateBottomPadding() + 8.dp,
                    ),
                    pull = pull,
                    sheetOffset = sheetOffset,
                    autoplayLine = autoplayLine,
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                )
            }
        }
        PageEdges(ground, { listTop }, TopFade, BottomFade + insets.calculateBottomPadding(), Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().padding(start = start, end = end, bottom = insets.calculateBottomPadding()), content = onTop)
    }
}

@Composable
private fun QueueList(
    order: QueueOrder,
    playing: Int,
    from: Int,
    moving: Boolean,
    picks: QueuePicks,
    selection: QueueSelection,
    colors: PageColors,
    actions: QueueActions,
    listState: LazyListState,
    contentPadding: PaddingValues,
    pull: QueueSheetPull,
    sheetOffset: () -> Float,
    autoplayLine: @Composable (withSuggestions: Boolean) -> Unit,
    modifier: Modifier,
) {
    val reorder = rememberReorderableLazyListState(
        lazyListState = listState,
        // The list scrolls on when a row is carried near its ends, the lower one being under the fade.
        scrollThresholdPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding()),
    ) { carried, over ->
        val moving = carried.key as? Long
        val crossed = over.key as? Long
        if (moving != null && crossed != null) order.move(moving, crossed, from + carried.index, from + over.index)
    }
    LaunchedEffect(order, reorder) {
        snapshotFlow { reorder.isAnyItemDragging }.distinctUntilChanged().collect { carrying ->
            if (!carrying) order.release()?.let { actions.onMove(it.from, it.to) }
        }
    }
    LaunchedEffect(order, order.isWaiting) {
        if (order.isWaiting) {
            delay(MOVE_WAIT_MS)
            order.giveUp()
        }
    }
    var asked by remember { mutableStateOf<Pair<Song, Long>?>(null) }
    val playingNow by rememberUpdatedState(playing)
    val tools = remember(order, selection, reorder, colors, actions) {
        QueueRowTools(order, selection, reorder, colors, actions, { song, key -> asked = song to key }, { playingNow })
    }
    val listPull = rememberQueueListPull(
        pull = pull,
        isAtTop = { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0 },
        isBlocked = { reorder.isAnyItemDragging },
        sheetOffset = sheetOffset,
    )
    // Suggestions ahead: then the line stands over the first of them.
    val hasPicks by remember(order, picks, playing) {
        derivedStateOf { picks.ids.isNotEmpty() && order.rows.let { rows -> (playing + 1 until rows.size).any { rows.song(it).id in picks.ids } } }
    }
    Box(modifier) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().nestedScroll(listPull),
            verticalArrangement = Arrangement.spacedBy(SongRowGap),
            contentPadding = contentPadding,
        ) {
            // Read in here and not around the list: a crossed row only makes the list ask again.
            val rows = order.rows
            fun isPick(index: Int) = index > playing && index < rows.size && rows.song(index).id in picks.ids
            items(
                count = (rows.size - from).coerceAtLeast(0),
                key = { rows.key(from + it) },
                contentType = { if (from + it == playing) QueuePlace.PLAYING else QueuePlace.UPCOMING },
            ) { i ->
                val index = from + i
                val song = rows.song(index)
                val plays = index == playing
                QueueRow(
                    rowKey = rows.key(index),
                    song = song,
                    place = if (plays) QueuePlace.PLAYING else if (index < playing) QueuePlace.PLAYED else QueuePlace.UPCOMING,
                    // Only what the row itself shows is handed to it, or all of them would be composed again.
                    moving = plays && moving,
                    note = if (index >= playing) picks.notes[index] else null,
                    hostNote = picks.hostNotes,
                    why = picks.why[song.id],
                    below = plays && i > 0,
                    tools = tools,
                    over = if (isPick(index) && !isPick(index - 1)) ({ autoplayLine(true) }) else null,
                )
            }
            if (!hasPicks) item(key = "autoplay", contentType = "autoplay") { autoplayLine(false) }
        }
        PageScrollBar(
            listState = listState,
            colors = colors,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(top = TopFade, bottom = contentPadding.calculateBottomPadding()),
        )
    }
    asked?.let { (song, key) ->
        PageTheme(colors) {
            PlayBlockedSongDialog(
                song = song,
                onPlayAnyway = {
                    asked = null
                    actions.onPlayBlocked(song, tools.indexOf(key))
                },
                onDismiss = { asked = null },
            )
        }
    }
}

/** Rolls to a row, or jumps when it is far. */
internal suspend fun LazyListState.goTo(index: Int) {
    if (index < 0) return
    if (abs(index - firstVisibleItemIndex) > FAR_ROWS) scrollToItem(index) else animateScrollToItem(index)
}
