package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.HapticFeedbackConstantsCompat
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.BlockedBadge
import com.theveloper.pixelplay.presentation.components.HostNoteCard
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageSongRow
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.PlayingSongCard
import com.theveloper.pixelplay.presentation.components.newlook.SwipeToRemove
import com.theveloper.pixelplay.presentation.components.whyLineText
import com.theveloper.pixelplay.presentation.utils.LocalAppHapticsConfig
import com.theveloper.pixelplay.presentation.utils.LocalBlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.performAppCompatHapticFeedback
import com.theveloper.pixelplay.presentation.viewmodel.QueueSpot
import com.theveloper.pixelplay.presentation.viewmodel.QueueWhy
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.ReorderableLazyListState

/** Played already, playing, or still to come. Only what is to come can be moved and swiped away. */
internal enum class QueuePlace { PLAYED, PLAYING, UPCOMING }

/** What every row needs and what stays the same for all of them. */
@Stable
internal class QueueRowTools(
    val order: QueueOrder,
    val selection: QueueSelection,
    val reorder: ReorderableLazyListState,
    val glide: QueueGlide,
    val colors: PageColors,
    val actions: QueueActions,
    val onAskBlocked: (Song, Long) -> Unit,
) {
    /** Where the row stands by now. A row is not told: it would be composed again for every song that ends. */
    fun indexOf(key: Long): Int = order.rows.indexOf(key)

    /** One place up or down. False at the end of the queue and right behind the playing song: there is nowhere to go. */
    fun step(key: Long, by: Int): Boolean {
        val from = indexOf(key)
        val to = from + by
        if (from < 0 || to !in order.playing + 1 until order.rows.size) return false
        actions.onMove(from, to)
        return true
    }
}

/**
 * One item of the queue: the song, and over it the line or note that begins with it. They are one item
 * because the list's indices have to stay those of the songs.
 *
 * All parameters are plain values or stay the same object, so a row whose song did not change is
 * skipped: when the song changes, when a row is carried past it, on every tick of the clock.
 *
 * @param moving the bars of the playing song move.
 * @param note the line about the next few songs that starts here. [hostNote]: it is the host's.
 * @param why the reason under a suggestion.
 * @param below played songs stand above this one.
 * @param over the Autoplay line, over the first suggestion only.
 */
@Composable
internal fun LazyItemScope.QueueRow(
    rowKey: Long,
    song: Song,
    place: QueuePlace,
    moving: Boolean,
    note: String?,
    hostNote: Boolean,
    why: QueueWhy?,
    below: Boolean,
    tools: QueueRowTools,
    over: (@Composable () -> Unit)? = null,
) {
    val colors = tools.colors
    val chosen by remember(tools, rowKey) {
        derivedStateOf { if (tools.selection.isActive) rowKey in tools.selection else null }
    }
    ReorderableItem(
        state = tools.reorder,
        key = rowKey,
        modifier = Modifier.glides(tools.glide, rowKey),
        enabled = place == QueuePlace.UPCOMING && chosen == null,
        animateItemModifier = Modifier.animateItem(
            fadeInSpec = FadeIn,
            fadeOutSpec = FadeOut,
            placementSpec = remember(tools.glide, rowKey) { QueuePlacement(tools.glide, rowKey) },
        ),
    ) { carried ->
        Column {
            over?.invoke()
            if (note != null) QueueNote(note, hostNote, colors)
            if (place == QueuePlace.PLAYING) {
                PlayingSongCard(
                    title = song.title,
                    artist = song.displayArtist,
                    coverUri = song.albumArtUriString,
                    moving = moving,
                    colors = colors,
                    state = stringResource(R.string.queue_now_playing),
                    onClick = {
                        if (chosen != null) tools.selection.toggle(rowKey) else tools.actions.onPlayingTap(song, tools.indexOf(rowKey))
                    },
                    onClickLabel = stringResource(if (moving) R.string.common_pause else R.string.common_play),
                    onLongClick = { if (chosen == null) tools.actions.onOptions(song) },
                    onLongClickLabel = stringResource(R.string.queue_more_options_for_song, song.title),
                    chosen = chosen,
                    // Between the played songs and the ones to come it stands a little apart.
                    modifier = Modifier.padding(top = if (below) 8.dp else 0.dp, bottom = 8.dp),
                )
            } else {
                val lift = animateFloatAsState(if (carried) 1f else 0f, Lift, label = "lift")
                SwipeToRemove(
                    itemKey = rowKey,
                    enabled = place == QueuePlace.UPCOMING && chosen == null,
                    onRemove = { tools.actions.onRemove(song, QueueSpot(tools.indexOf(rowKey), song.id)) },
                    colors = colors,
                ) {
                    QueueSong(rowKey, song, place, why, chosen, { lift.value }, tools) {
                        val view = LocalView.current
                        val haptics = LocalAppHapticsConfig.current
                        Box(
                            Modifier
                                .size(48.dp)
                                .draggableHandle(
                                    onDragStarted = {
                                        performAppCompatHapticFeedback(view, haptics, HapticFeedbackConstantsCompat.GESTURE_START)
                                    },
                                    onDragStopped = {
                                        performAppCompatHapticFeedback(view, haptics, HapticFeedbackConstantsCompat.GESTURE_END)
                                    },
                                )
                                // A tap that was meant to drag must not play the song.
                                .pointerInput(Unit) { detectTapGestures { } },
                            contentAlignment = Alignment.Center,
                        ) {
                            // Silent for TalkBack: the row itself offers "Move up" and "Move down".
                            Icon(painterResource(R.drawable.symbol_drag_handle_24), tint = colors.quiet, contentDescription = null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSong(
    rowKey: Long,
    song: Song,
    place: QueuePlace,
    why: QueueWhy?,
    chosen: Boolean?,
    lift: () -> Float,
    tools: QueueRowTools,
    handle: @Composable () -> Unit,
) {
    val actions = tools.actions
    val colors = tools.colors
    // A song of a blocked artist is dimmed and asks before it plays.
    val blockedArtists = LocalBlockedArtistsUi.current
    val blocked = remember(song.id, song.artist, song.artistId, blockedArtists?.index) { blockedArtists?.index?.isBlocked(song) == true }
    val reason = if (why != null) whyLineText(why.key, why.arg) else null
    val movable = place == QueuePlace.UPCOMING && chosen == null
    PageSongRow(
        title = song.title,
        artist = song.displayArtist,
        coverUri = song.albumArtUriString,
        colors = colors,
        onClick = {
            when {
                chosen != null -> tools.selection.toggle(rowKey)
                blocked -> tools.onAskBlocked(song, rowKey)
                else -> actions.onPlay(song, tools.indexOf(rowKey))
            }
        },
        onLongClick = { if (chosen == null) actions.onOptions(song) },
        onLongClickLabel = stringResource(R.string.queue_more_options_for_song, song.title),
        lift = lift,
        chosen = chosen,
        dimmed = blocked,
        under = if (reason == null && !blocked) null else {
            {
                if (why != null && reason != null) Reason(reason, colors, if (chosen == null) ({ actions.onWhy(song, why) }) else null)
                if (blocked) PageTheme(colors) { BlockedBadge(Modifier.padding(top = 2.dp)) }
            }
        },
        end = if (movable) ({ handle() }) else null,
        modifier = if (movable) Modifier.rowActions(rowKey, song, tools) else Modifier,
    )
}

/** What the finger does by dragging and swiping, for whoever cannot. */
@Composable
private fun Modifier.rowActions(rowKey: Long, song: Song, tools: QueueRowTools): Modifier {
    val up = stringResource(R.string.queue_cd_move_up)
    val down = stringResource(R.string.queue_cd_move_down)
    val remove = stringResource(R.string.queue_action_remove_selected)
    return semantics {
        customActions = listOf(
            CustomAccessibilityAction(up) { tools.step(rowKey, -1) },
            CustomAccessibilityAction(down) { tools.step(rowKey, +1) },
            CustomAccessibilityAction(remove) {
                tools.actions.onRemove(song, QueueSpot(tools.indexOf(rowKey), song.id))
                true
            },
        )
    }
}

/** The line over a group of songs: "Three from your V-pop side, then something new". The host's is a card. */
@Composable
private fun QueueNote(text: String, host: Boolean, colors: PageColors) {
    if (host) {
        PageTheme(colors) { HostNoteCard(text, Modifier.padding(horizontal = 4.dp, vertical = 4.dp)) }
    } else {
        BasicText(
            text = text,
            style = PageText.RowSmall,
            color = colors.quiet,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        )
    }
}

/** Why the app picked this song. A tap opens the sheet that explains it. */
@Composable
private fun Reason(text: String, colors: PageColors, onClick: (() -> Unit)?) {
    val label = stringResource(R.string.brain_why_cd)
    BasicText(
        text = text,
        style = PageText.RowSmall,
        color = colors.accentText,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier
            .then(if (onClick != null) Modifier.clickable(interactionSource = null, indication = null, onClickLabel = label, onClick = onClick) else Modifier)
            .padding(top = 1.dp, bottom = 3.dp),
    )
}

private val FadeIn = tween<Float>(durationMillis = 140)
private val FadeOut = tween<Float>(durationMillis = 120)
private val Lift = spring<Float>(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow)
