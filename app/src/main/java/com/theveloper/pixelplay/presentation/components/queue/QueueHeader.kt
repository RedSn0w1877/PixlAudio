package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.AskHostChip
import com.theveloper.pixelplay.presentation.components.newlook.ConnectedPlace
import com.theveloper.pixelplay.presentation.components.newlook.HeadShape
import com.theveloper.pixelplay.presentation.components.newlook.IconToggleGroup
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageButtonGroup
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageMenu
import com.theveloper.pixelplay.presentation.components.newlook.PageMenuItem
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.player.newlook.repeatIcon
import com.theveloper.pixelplay.presentation.components.player.newlook.repeatState
import com.theveloper.pixelplay.presentation.components.player.newlook.switchState

/** What the head of the queue says. */
@Immutable
internal data class QueueHead(
    /** What the queue was started from ("Your Mix"), blank when it has no name. */
    val source: String,
    /** Songs still to come. */
    val upcoming: Int,
    val isEmpty: Boolean,
    val shuffle: Boolean,
    /** While the queue is being shuffled: a second tap would mix two orders. */
    val shuffleLocked: Boolean,
    val repeatMode: Int,
    val timer: Boolean,
    /** Whether the playing song is in the list, so that the menu can go to it. */
    val hasPlaying: Boolean,
)

/**
 * The part of the queue that does not scroll: close, save and more, the name with what is playing from,
 * and shuffle, repeat and the sleep timer as icons.
 *
 * While songs are chosen the same places hold what can be done with them.
 *
 * @param canRemove whether what is chosen can be taken out: the playing song cannot.
 * @param onAskHost only while Endless Listening is the queue's station.
 */
@Composable
internal fun QueueHeader(
    head: QueueHead,
    selection: QueueSelection,
    colors: PageColors,
    actions: QueueActions,
    shape: HeadShape,
    modifier: Modifier = Modifier,
    onGoToPlaying: () -> Unit,
    onChooseAll: () -> Unit,
    canRemove: () -> Boolean,
    onAskHost: (() -> Unit)? = null,
) {
    val choosing = selection.isActive
    val close = @Composable {
        PageButton(
            icon = if (choosing) R.drawable.symbol_close_24 else R.drawable.player_arrow_down_24,
            name = stringResource(if (choosing) R.string.common_cancel else R.string.common_close),
            onClick = { if (selection.isActive) selection.stop() else actions.onClose() },
            colors = colors,
            iconSize = if (choosing) 24.dp else 28.dp,
        )
    }
    val buttons = @Composable {
        if (choosing) ChosenButtons(selection, colors, actions, onChooseAll, canRemove)
        else QueueButtons(head, selection, colors, actions, onGoToPlaying)
    }
    val modes = @Composable { if (!choosing) QueueModes(head, colors, actions) }
    Column(modifier.fillMaxWidth().padding(top = PageTopGap)) {
        if (shape == HeadShape.LINE) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = PageSide).heightIn(min = NameRowHeight),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                close()
                QueueName(head, selection, colors, onGoToPlaying, Modifier.weight(1f))
                modes()
                buttons()
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = PageSide), Arrangement.SpaceBetween) {
                close()
                buttons()
            }
            Spacer(Modifier.height(if (shape == HeadShape.CLOSE) 6.dp else 16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = PageSide).heightIn(min = NameRowHeight),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QueueName(head, selection, colors, onGoToPlaying, Modifier.weight(1f))
                // A hair lower than the middle, as drawn.
                Box(Modifier.padding(top = 2.dp)) { modes() }
            }
        }
        if (onAskHost != null && !choosing) PageTheme(colors) {
            AskHostChip(onClick = onAskHost, modifier = Modifier.padding(start = 24.dp, top = 8.dp))
        }
    }
}

/** Name 36 and line 20 with 2 between them. */
private val NameRowHeight = 58.dp

/** "Up next" over "Your Mix · 24 songs". A tap on the name goes to the playing song. */
@Composable
private fun QueueName(head: QueueHead, selection: QueueSelection, colors: PageColors, onClick: () -> Unit, modifier: Modifier) {
    val choosing = selection.isActive
    Column(modifier) {
        BasicText(
            text = if (choosing) {
                pluralStringResource(R.plurals.queue_save_as_playlist_n_songs_selected, selection.count, selection.count)
            } else {
                stringResource(R.string.queue_up_next)
            },
            style = PageText.name(),
            color = colors.title,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // The name is longer in other languages, and the switches beside it keep their size.
            autoSize = TextAutoSize.StepBased(minFontSize = 18.sp, maxFontSize = 32.sp, stepSize = 1.sp),
            modifier = Modifier
                .clickable(interactionSource = null, indication = null, enabled = !choosing && head.hasPlaying, onClick = onClick)
                .semantics { heading() }
                // One line of 36, whatever size the letters end up with. They may reach out of it.
                .height(with(LocalDensity.current) { 36.sp.toDp() })
                .wrapContentHeight(unbounded = true),
        )
        Spacer(Modifier.height(2.dp))
        when {
            choosing -> QuietLine(stringResource(R.string.queue_choose_hint), colors)
            head.isEmpty -> QuietLine(stringResource(R.string.queue_tracks_empty), colors)
            else -> {
                val songs = pluralStringResource(R.plurals.queue_song_count, head.upcoming, head.upcoming)
                if (head.source.isBlank()) QuietLine(songs, colors) else Row {
                    // A long name is cut, the number never.
                    QuietLine(head.source, colors, Modifier.weight(1f, fill = false))
                    QuietLine(" · $songs", colors)
                }
            }
        }
    }
}

@Composable
private fun QuietLine(text: String, colors: PageColors, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = PageText.Subtitle, color = colors.quiet, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Shuffle, repeat, sleep timer: icons only, a pill when on. */
@Composable
private fun QueueModes(head: QueueHead, colors: PageColors, actions: QueueActions) {
    IconToggleGroup(colors) {
        Toggle(
            place = ConnectedPlace.FIRST,
            on = head.shuffle,
            icon = R.drawable.symbol_shuffle_24,
            name = stringResource(R.string.common_shuffle),
            state = stringResource(switchState(head.shuffle)),
            onClick = { if (!head.shuffleLocked) actions.onShuffle() },
        )
        Toggle(
            place = ConnectedPlace.MIDDLE,
            on = head.repeatMode != Player.REPEAT_MODE_OFF,
            icon = repeatIcon(head.repeatMode),
            name = stringResource(R.string.common_repeat),
            state = stringResource(repeatState(head.repeatMode)),
            onClick = actions.onRepeat,
        )
        Toggle(
            place = ConnectedPlace.LAST,
            on = head.timer,
            icon = R.drawable.symbol_bedtime_24,
            iconOn = R.drawable.symbol_bedtime_filled_24,
            name = stringResource(R.string.queue_cd_sleep_timer_action),
            state = stringResource(switchState(head.timer)),
            onClick = actions.onTimer,
        )
    }
}

/** Save as playlist, and the menu with the rest. */
@Composable
private fun QueueButtons(
    head: QueueHead,
    selection: QueueSelection,
    colors: PageColors,
    actions: QueueActions,
    onGoToPlaying: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    PageButtonGroup {
        PageButton(
            icon = R.drawable.symbol_playlist_add_24,
            name = stringResource(R.string.queue_action_save_as_playlist),
            onClick = actions.onSave,
            colors = colors,
            place = ConnectedPlace.FIRST,
            iconSize = 26.dp,
        )
        Box {
            PageButton(
                icon = R.drawable.symbol_more_horiz_24,
                name = stringResource(R.string.queue_cd_more_action),
                onClick = { menu = true },
                colors = colors,
                place = ConnectedPlace.LAST,
            )
            PageMenu(menu, { menu = false }, colors) {
                if (head.hasPlaying) {
                    PageMenuItem(R.drawable.symbol_my_location_24, stringResource(R.string.queue_action_locate_current_song), {
                        menu = false
                        onGoToPlaying()
                    })
                }
                if (!head.isEmpty) {
                    PageMenuItem(R.drawable.symbol_checklist_24, stringResource(R.string.queue_action_select_songs), {
                        menu = false
                        selection.start()
                    })
                }
                PageMenuItem(R.drawable.symbol_playlist_add_24, stringResource(R.string.queue_action_save_as_playlist), {
                    menu = false
                    actions.onSave()
                })
                PageMenuItem(R.drawable.symbol_clear_all_24, stringResource(R.string.queue_action_clear_queue), {
                    menu = false
                    actions.onClear()
                })
            }
        }
    }
}

/** For the chosen songs: all of them, out of the queue, and everything the app can do with several songs. */
@Composable
private fun ChosenButtons(selection: QueueSelection, colors: PageColors, actions: QueueActions, onChooseAll: () -> Unit, canRemove: () -> Boolean) {
    PageButtonGroup {
        PageButton(
            icon = R.drawable.symbol_select_all_24,
            name = stringResource(R.string.common_select_all),
            onClick = onChooseAll,
            colors = colors,
            place = ConnectedPlace.FIRST,
        )
        PageButton(
            icon = R.drawable.symbol_delete_filled_24,
            name = stringResource(R.string.queue_action_remove_selected),
            onClick = actions.onRemoveChosen,
            colors = colors,
            place = ConnectedPlace.MIDDLE,
            enabled = canRemove(),
        )
        PageButton(
            icon = R.drawable.symbol_more_horiz_24,
            name = stringResource(R.string.queue_cd_more_action),
            onClick = actions.onMoreForChosen,
            colors = colors,
            place = ConnectedPlace.LAST,
            enabled = selection.count > 0,
        )
    }
}
