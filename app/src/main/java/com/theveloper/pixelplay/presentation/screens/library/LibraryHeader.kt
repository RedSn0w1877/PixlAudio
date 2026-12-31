package com.theveloper.pixelplay.presentation.screens.library

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.LibraryTabId
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageButtonGroup
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageMenu
import com.theveloper.pixelplay.presentation.components.newlook.PageMenuItem
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.PagerSlide
import com.theveloper.pixelplay.presentation.components.newlook.SliderTab
import com.theveloper.pixelplay.presentation.components.newlook.TabSlider

/** What the head of the library does. One object for good; what it calls may change behind it. */
@Stable
internal class LibraryActions(
    onNewPlaylist: () -> Unit = {},
    onImport: () -> Unit = {},
    onArrangeTabs: () -> Unit = {},
    onSettings: () -> Unit = {},
    onShuffle: (LibraryTabId) -> Unit = {},
    onPlay: (LibraryTabId) -> Unit = {},
    onListView: (LibraryTabId, Boolean) -> Unit = { _, _ -> },
    onOptions: () -> Unit = {},
    onChooseAll: () -> Unit = {},
    onMoreForChosen: () -> Unit = {},
    onStopChoosing: () -> Unit = {},
) {
    var onNewPlaylist by mutableStateOf(onNewPlaylist)
    var onImport by mutableStateOf(onImport)
    var onArrangeTabs by mutableStateOf(onArrangeTabs)
    var onSettings by mutableStateOf(onSettings)
    var onShuffle by mutableStateOf(onShuffle)
    var onPlay by mutableStateOf(onPlay)
    var onListView by mutableStateOf(onListView)

    /** Order, view and filters of the tab: the line under the slider was tapped. */
    var onOptions by mutableStateOf(onOptions)
    var onChooseAll by mutableStateOf(onChooseAll)
    var onMoreForChosen by mutableStateOf(onMoreForChosen)
    var onStopChoosing by mutableStateOf(onStopChoosing)

    fun follow(now: LibraryActions) {
        onNewPlaylist = now.onNewPlaylist
        onImport = now.onImport
        onArrangeTabs = now.onArrangeTabs
        onSettings = now.onSettings
        onShuffle = now.onShuffle
        onPlay = now.onPlay
        onListView = now.onListView
        onOptions = now.onOptions
        onChooseAll = now.onChooseAll
        onMoreForChosen = now.onMoreForChosen
        onStopChoosing = now.onStopChoosing
    }
}

/**
 * "Library" and two buttons: add, and the settings. While things are chosen the same places say how many
 * and hold what can be done with them.
 *
 * @param slider on a low window: it stands between name and buttons.
 */
@Composable
internal fun LibraryHeader(
    chosen: Int?,
    colors: PageColors,
    actions: LibraryActions,
    beside: (@Composable () -> Unit)?,
    slider: (@Composable (Modifier) -> Unit)?,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(start = LibraryTileSide, top = PageTopGap, end = PageSide),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(
            text = if (chosen == null) stringResource(R.string.library_screen_title) else stringResource(R.string.library_n_selected, chosen),
            style = PageText.name(),
            color = colors.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // The name is longer in other languages, and the buttons beside it keep their size.
            autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 32.sp, stepSize = 1.sp),
            modifier = (if (slider == null) Modifier.weight(1f) else Modifier.widthIn(max = 160.dp)).semantics { heading() },
        )
        slider?.invoke(Modifier.weight(1f))
        if (chosen == null) {
            beside?.invoke()
            LibraryButtons(colors, actions)
        } else {
            ChosenButtons(chosen, colors, actions)
        }
    }
}

@Composable
private fun LibraryButtons(colors: PageColors, actions: LibraryActions) {
    var menu by remember { mutableStateOf(false) }
    PageButtonGroup {
        Box {
            PageButton(
                icon = R.drawable.symbol_add_24,
                name = stringResource(R.string.common_add),
                onClick = { menu = true },
                colors = colors,
                place = ConnectedPlace.FIRST,
                iconSize = 26.dp,
            )
            PageMenu(menu, { menu = false }, colors) {
                PageMenuItem(R.drawable.symbol_playlist_add_24, stringResource(R.string.library_action_new_playlist), {
                    menu = false
                    actions.onNewPlaylist()
                })
                PageMenuItem(R.drawable.symbol_upload_file_24, stringResource(R.string.library_action_import_playlist), {
                    menu = false
                    actions.onImport()
                })
                PageMenuItem(R.drawable.symbol_swap_horiz_24, stringResource(R.string.library_reorder_tabs_label), {
                    menu = false
                    actions.onArrangeTabs()
                })
            }
        }
        PageButton(
            icon = R.drawable.symbol_settings_24,
            name = stringResource(R.string.library_cd_open_settings),
            onClick = { actions.onSettings() },
            colors = colors,
            place = ConnectedPlace.LAST,
        )
    }
}

@Composable
private fun ChosenButtons(chosen: Int, colors: PageColors, actions: LibraryActions) {
    PageButtonGroup {
        PageButton(
            icon = R.drawable.symbol_select_all_24,
            name = stringResource(R.string.common_select_all),
            onClick = { actions.onChooseAll() },
            colors = colors,
            place = ConnectedPlace.FIRST,
        )
        PageButton(
            icon = R.drawable.symbol_more_horiz_24,
            name = stringResource(R.string.library_selection_more_options),
            onClick = { actions.onMoreForChosen() },
            colors = colors,
            place = ConnectedPlace.MIDDLE,
            enabled = chosen > 0,
        )
        PageButton(
            icon = R.drawable.symbol_close_24,
            name = stringResource(R.string.common_cancel),
            onClick = { actions.onStopChoosing() },
            colors = colors,
            place = ConnectedPlace.LAST,
        )
    }
}

/** The tabs as a slider. Holding one of them opens the order of the tabs. */
@Composable
internal fun LibrarySlider(
    tabs: List<LibraryTabId>,
    selected: Int,
    slide: PagerSlide,
    colors: PageColors,
    reduceMotion: Boolean,
    actions: LibraryActions,
    modifier: Modifier = Modifier,
) {
    val names = tabs.map { stringResource(it.titleRes) }
    val shown = remember(tabs, names) { tabs.mapIndexed { i, tab -> SliderTab(names[i], tab.symbol, tab.symbolOn) } }
    TabSlider(
        tabs = shown,
        selected = selected,
        pages = slide,
        colors = colors,
        reduceMotion = reduceMotion,
        // Wide windows: icons further apart than this no longer read as one thing.
        modifier = modifier.widthIn(max = 560.dp),
        onLongPress = { actions.onArrangeTabs() },
        onLongPressLabel = stringResource(R.string.library_reorder_tabs_label),
    )
}

internal val LibraryTabId.symbol: Int
    get() = when (this) {
        LibraryTabId.SONGS -> R.drawable.symbol_music_note_24
        LibraryTabId.ALBUMS -> R.drawable.symbol_album_24
        LibraryTabId.ARTISTS -> R.drawable.symbol_artist_24
        LibraryTabId.PLAYLISTS -> R.drawable.player_queue_music_24
        LibraryTabId.LIKED -> R.drawable.player_favorite_24
        LibraryTabId.FOLDERS -> R.drawable.symbol_folder_24
    }

internal val LibraryTabId.symbolOn: Int
    get() = when (this) {
        LibraryTabId.ALBUMS -> R.drawable.symbol_album_filled_24
        LibraryTabId.ARTISTS -> R.drawable.symbol_artist_filled_24
        LibraryTabId.LIKED -> R.drawable.player_favorite_filled_24
        LibraryTabId.FOLDERS -> R.drawable.symbol_folder_filled_24
        else -> symbol
    }
