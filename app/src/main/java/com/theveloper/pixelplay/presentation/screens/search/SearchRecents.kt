package com.theveloper.pixelplay.presentation.screens.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.SearchHistoryItem
import com.theveloper.pixelplay.data.searchhistory.SearchHistoryKind
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageRow
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.RowButton
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverShape
import com.theveloper.pixelplay.presentation.components.newlook.RowCoverSize
import com.theveloper.pixelplay.presentation.components.newlook.RowPicture
import com.theveloper.pixelplay.presentation.components.newlook.TileGap

/** From the last row of one part to the name of the next, and from the name to what it holds. */
internal val PartTop = 18.dp
internal val PartBottom = 4.dp
internal val PartHeight = 28.dp

/** Tiles stand further below the name than rows, which have air of their own. */
internal val PartBottomOverTiles = 10.dp

/** How many recent searches stand over the tiles. All of them come when the field is tapped. */
internal const val FEW_RECENTS = 3

/**
 * The name of a part of the page, and a word at its end.
 *
 * @param actionName what TalkBack says for [action], which alone does not say what it is about.
 */
@Composable
internal fun PartName(
    name: String,
    colors: PageColors,
    modifier: Modifier = Modifier,
    top: Dp = PartTop,
    bottom: Dp = PartBottom,
    action: String? = null,
    actionName: String? = null,
    onAction: () -> Unit = {},
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = top, bottom = bottom).heightIn(min = PartHeight),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = name,
            style = PageText.part(),
            color = colors.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        if (action != null) BasicText(
            text = action,
            style = PageText.PartAction,
            color = colors.accentText,
            maxLines = 1,
            modifier = Modifier
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onAction)
                .then(if (actionName == null) Modifier else Modifier.semantics { contentDescription = actionName }),
        )
    }
}

/**
 * Something that was opened or searched before. A tap does it again, a long press or the cross forgets it.
 *
 * @param fills the words of a plain search can be taken into the field without searching yet.
 */
@Composable
internal fun RecentRow(item: SearchHistoryItem, fills: Boolean, colors: PageColors, ask: (SearchAsk) -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val kind = item.openKind
    val kindName = stringResource(
        when (kind) {
            SearchHistoryKind.SONG -> R.string.search_history_kind_song
            SearchHistoryKind.ALBUM -> R.string.search_history_kind_album
            SearchHistoryKind.ARTIST -> R.string.search_history_kind_artist
            SearchHistoryKind.PLAYLIST -> R.string.search_history_kind_playlist
            else -> R.string.search_history_kind_query
        }
    )
    PageRow(
        title = if (kind == null) "\u201C${item.title}\u201D" else item.title,
        second = if (item.artist == null) kindName else "$kindName · ${item.artist}",
        colors = colors,
        onClick = { ask(SearchAsk.OpenRecent(item)) },
        onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            ask(SearchAsk.RemoveRecent(item))
        },
        onLongClickLabel = stringResource(R.string.search_history_remove_action),
        endPadding = 0.dp,
        end = { ink ->
            if (fills && kind == null) {
                RowButton(R.drawable.symbol_north_west_24, stringResource(R.string.search_history_fill_cd, item.query), ink) { ask(SearchAsk.FillIn(item)) }
            }
            RowButton(R.drawable.symbol_close_24, stringResource(R.string.search_history_remove_item_cd, item.title), ink) { ask(SearchAsk.RemoveRecent(item)) }
        },
        modifier = modifier,
    ) {
        RowPicture(
            uri = if (kind == null) null else item.imageUrl?.takeIf { it.isNotBlank() },
            missing = when (kind) {
                SearchHistoryKind.SONG -> R.drawable.symbol_music_note_24
                SearchHistoryKind.ALBUM -> R.drawable.symbol_album_24
                SearchHistoryKind.ARTIST -> R.drawable.symbol_artist_24
                SearchHistoryKind.PLAYLIST -> R.drawable.player_queue_music_24
                else -> R.drawable.symbol_history_24
            },
            side = RowCoverSize,
            shape = if (kind == SearchHistoryKind.ARTIST) CircleShape else RowCoverShape,
            colors = colors,
            face = kind == SearchHistoryKind.ARTIST,
        )
    }
}

/** Remembered searches that begin with what is typed, in one line over the results: a tap finishes the words. */
@Composable
internal fun SearchedBefore(items: List<SearchHistoryItem>, sides: PaddingValues, colors: PageColors, ask: (SearchAsk) -> Unit, modifier: Modifier = Modifier) {
    LazyRow(modifier.fillMaxWidth(), contentPadding = sides, horizontalArrangement = Arrangement.spacedBy(TileGap)) {
        items(items, key = { it.key }, contentType = { "searched" }) { item ->
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .drawBehind { drawRect(colors.off()) }
                    .clickable(interactionSource = null, indication = remember(colors) { ripple(color = colors.onOff) }, role = Role.Button) { ask(SearchAsk.SearchAgain(item)) }
                    .heightIn(min = 40.dp)
                    .padding(start = 12.dp, end = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(painterResource(R.drawable.symbol_history_24), tint = colors.onOff, contentDescription = null, modifier = Modifier.size(20.dp))
                BasicText(item.query, style = PageText.SmallTitle, color = colors.onOff, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
