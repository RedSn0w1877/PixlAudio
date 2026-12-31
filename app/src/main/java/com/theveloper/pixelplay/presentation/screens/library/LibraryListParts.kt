package com.theveloper.pixelplay.presentation.screens.library

import androidx.annotation.DrawableRes
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedShapes
import com.theveloper.pixelplay.presentation.components.newlook.EmptyRow
import com.theveloper.pixelplay.presentation.components.newlook.EmptyTile
import com.theveloper.pixelplay.presentation.components.newlook.EmptyTileKind
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.SongRowGap
import com.theveloper.pixelplay.presentation.components.newlook.TileGap
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import java.text.NumberFormat
import kotlinx.coroutines.flow.first

// ---- Tiles

internal val CoverColumns: GridCells = Columns(least = 2, ideal = 167.dp)
internal val RoundColumns: GridCells = Columns(least = 3, ideal = 108.dp)

/** The rows of covers and of artists stand 224 and 146 apart, as drawn. */
internal val CoverRowGap = 11.dp
internal val RoundRowGap = 14.dp
internal val RoundGap = 9.dp

/** As many columns of about [ideal] as fit, but [least] on any phone. */
private class Columns(private val least: Int, private val ideal: Dp) : GridCells {
    override fun Density.calculateCrossAxisCellSizes(availableSize: Int, spacing: Int): List<Int> {
        val count = maxOf(least, (availableSize + spacing) / (ideal.roundToPx() + spacing))
        val room = availableSize - spacing * (count - 1)
        return List(count) { room / count + if (it < room % count) 1 else 0 }
    }
}

// ---- What a paged list shows

internal enum class ListShows { LOADING, TROUBLE, NOTHING, ITEMS }

/** @param isReading the library itself is still being read. */
internal fun LazyPagingItems<*>.shows(isReading: Boolean): ListShows = when {
    itemCount > 0 -> ListShows.ITEMS
    loadState.refresh is LoadState.Error -> ListShows.TROUBLE
    // "Nothing there" is only said when it is certain, or it would flash before the first rows.
    isReading || loadState.refresh is LoadState.Loading || !loadState.append.endOfPaginationReached -> ListShows.LOADING
    else -> ListShows.NOTHING
}

/**
 * Another order begins at its top: at once, and again when its rows are there. The list would otherwise
 * stay with the row it had on top, wherever that one is now.
 */
@Composable
internal fun BeginAtTop(order: String, items: LazyPagingItems<*>?, toTop: suspend () -> Unit) {
    var known by remember { mutableStateOf(order) }
    val scroll by rememberUpdatedState(toTop)
    LaunchedEffect(order) {
        if (order == known) return@LaunchedEffect
        known = order
        scroll()
        if (items == null) return@LaunchedEffect
        snapshotFlow { items.loadState.refresh is LoadState.Loading }.first { it }
        snapshotFlow { items.loadState.refresh is LoadState.Loading }.first { !it }
        scroll()
    }
}

// ---- Around a list

/** Pull down to read the library again. */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun Refreshable(refreshing: Boolean, onRefresh: () -> Unit, colors: PageColors, content: @Composable BoxScope.() -> Unit) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = onRefresh,
        state = state,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            PageTheme(colors) {
                PullToRefreshDefaults.LoadingIndicator(state = state, isRefreshing = refreshing, modifier = Modifier.align(Alignment.TopCenter))
            }
        },
        content = content,
    )
}

/** Where the fast scroller runs: beside the rows, between the two ends that fade out. */
@Composable
internal fun BoxScope.scrollBarPlace(padding: LibraryPadding): Modifier =
    Modifier.align(Alignment.CenterEnd).padding(top = LibraryTopFade, bottom = padding.bottom)

/** Places without anything in them, until the first rows are there. */
@Composable
internal fun LoadingRows(colors: PageColors, padding: LibraryPadding, round: Boolean = false) {
    LazyColumn(Modifier.fillMaxSize(), contentPadding = padding.rows, verticalArrangement = Arrangement.spacedBy(SongRowGap), userScrollEnabled = false) {
        items(12) { EmptyRow(colors, round = round) }
    }
}

@Composable
internal fun LoadingTiles(kind: EmptyTileKind, colors: PageColors, padding: LibraryPadding) {
    val round = kind == EmptyTileKind.ROUND
    LazyVerticalGrid(
        columns = if (round) RoundColumns else CoverColumns,
        modifier = Modifier.fillMaxSize(),
        contentPadding = padding.tiles,
        horizontalArrangement = Arrangement.spacedBy(if (round) RoundGap else TileGap),
        verticalArrangement = Arrangement.spacedBy(if (round) RoundRowGap else CoverRowGap),
        userScrollEnabled = false,
    ) {
        items(if (round) 12 else 6) { EmptyTile(kind, colors) }
    }
}

/**
 * In place of a list: nothing there yet, or something went wrong. An icon on the page's second colour, a
 * line, an explanation, and what can be done about it.
 */
@Composable
internal fun InPlaceOfList(
    @DrawableRes icon: Int,
    title: String,
    text: String,
    colors: PageColors,
    padding: LibraryPadding,
    action: String? = null,
    onAction: () -> Unit = {},
) {
    Box(Modifier.fillMaxSize().padding(bottom = padding.bottom), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = LibraryTopFade).widthIn(max = 360.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(Modifier.size(72.dp).drawBehind { drawCircle(colors.box()) }, contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), tint = colors.onBox, contentDescription = null, modifier = Modifier.size(32.dp))
            }
            BasicText(title, Modifier.padding(top = 16.dp), style = PageText.PlayingTitle.copy(textAlign = TextAlign.Center), color = colors.title)
            BasicText(text, Modifier.padding(top = 4.dp), style = PageText.Subtitle.copy(textAlign = TextAlign.Center), color = colors.quiet)
            if (action != null) WordButton(action, onAction, colors, Modifier.padding(top = 20.dp))
        }
    }
}

@Composable
internal fun Trouble(@StringRes title: Int, items: LazyPagingItems<*>, colors: PageColors, padding: LibraryPadding) {
    val error = (items.loadState.refresh as? LoadState.Error)?.error
    InPlaceOfList(
        icon = R.drawable.symbol_error_24,
        title = stringResource(title),
        text = error?.localizedMessage ?: stringResource(R.string.common_error_unknown),
        colors = colors,
        padding = padding,
        action = stringResource(R.string.library_action_retry),
        onAction = { items.retry() },
    )
}

/** A word on the page's main colour. */
@Composable
internal fun WordButton(text: String, onClick: () -> Unit, colors: PageColors, modifier: Modifier = Modifier) {
    val press = rememberButtonPress()
    val shapes = remember { ConnectedShapes(ConnectedPlace.ALONE, 24f) }
    PressButton(
        press = press,
        onClick = onClick,
        container = { colors.accent() },
        contentColor = colors.onAccent,
        shape = { shapes.at(0f, press.amount) },
        modifier = modifier.heightIn(min = 48.dp),
    ) {
        BasicText(text, Modifier.padding(horizontal = 24.dp, vertical = 12.dp), style = PageText.RowTitle, color = colors.onAccent)
    }
}

/** "1,204 songs": the number as it is written here. */
@Composable
internal fun countText(@PluralsRes words: Int, count: Int): String {
    val locale = LocalConfiguration.current.locales[0]
    val number = remember(locale, count) { NumberFormat.getIntegerInstance(locale).format(count) }
    return pluralStringResource(words, count, number)
}
