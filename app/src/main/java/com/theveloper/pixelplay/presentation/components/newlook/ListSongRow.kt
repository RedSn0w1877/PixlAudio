package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.cache.SongCacheStateCache
import com.theveloper.pixelplay.data.database.SongCacheState
import com.theveloper.pixelplay.data.database.SpotifyMatchState
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.spotify.SpotifyMatchStateCache
import com.theveloper.pixelplay.presentation.components.BlockedBadge
import com.theveloper.pixelplay.presentation.components.PlayBlockedSongDialog
import com.theveloper.pixelplay.presentation.components.PlaybackRowState
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import com.theveloper.pixelplay.presentation.components.rememberIsCurrentSong
import com.theveloper.pixelplay.presentation.components.rememberIsSongPlaying
import com.theveloper.pixelplay.presentation.utils.LocalBlockedArtistsUi
import com.theveloper.pixelplay.presentation.utils.LocalPlayerGestureHost
import com.theveloper.pixelplay.presentation.utils.LocalPlayerGestures
import com.theveloper.pixelplay.presentation.utils.PlayerGestureHost
import com.theveloper.pixelplay.presentation.utils.horizontalIntentSwipe
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/**
 * What the rows of a list of songs do. One object for the whole list, so its rows are skipped; the
 * callbacks may change behind it.
 */
@Stable
internal class SongListTools(
    onPlay: (Song) -> Unit,
    onChoose: (Song) -> Unit,
    onMore: (Song) -> Unit,
) {
    var onPlay by mutableStateOf(onPlay)

    /** A long press, and every tap while songs are being chosen. */
    var onChoose by mutableStateOf(onChoose)
    var onMore by mutableStateOf(onMore)

    /** A song of a blocked artist that was tapped: the list asks first ([AskBlocked]). */
    var asked by mutableStateOf<Song?>(null)
}

@Composable
internal fun rememberSongListTools(onPlay: (Song) -> Unit, onChoose: (Song) -> Unit, onMore: (Song) -> Unit): SongListTools {
    val tools = remember { SongListTools(onPlay, onChoose, onMore) }
    // Only read when a finger lifts, so the rows do not care that they are new.
    tools.onPlay = onPlay
    tools.onChoose = onChoose
    tools.onMore = onMore
    return tools
}

/**
 * A song in one of the app's lists, with all that such a row can do: play, choose (long press), its menu
 * behind the three dots, "play next" and "add to queue" by a swipe where the settings say so. It shows
 * whether the song plays, is on the phone, cannot be played, or is by a blocked artist.
 *
 * @param playback what plays, collected once for the list.
 * @param chosen null while nobody is choosing songs. [number] is the place in the order then.
 * @param track on the page of its album: its number stands in place of the cover, and its length at the end.
 * @param under lines below the artist, for what the list has to say about the song.
 * @param more a button of the list, left of the three dots.
 * @param instead in place of the three dots: a handle to drag, a button that takes the song out.
 * @param second in place of the artist, where that is the same for the whole list.
 */
@Composable
internal fun ListSongRow(
    song: Song,
    playback: State<PlaybackRowState>,
    chosen: Boolean?,
    number: Int?,
    colors: PageColors,
    tools: SongListTools,
    modifier: Modifier = Modifier,
    track: AlbumTrack? = null,
    lift: () -> Float = NotLifted,
    under: (@Composable () -> Unit)? = null,
    more: (@Composable (ink: ColorProducer) -> Unit)? = null,
    instead: (@Composable (ink: ColorProducer) -> Unit)? = null,
    second: String? = null,
    title: String = song.title,
) {
    val current by rememberIsCurrentSong(playback, song.id)
    val sounds by rememberIsSongPlaying(playback, song.id)
    val blocked = isBlocked(song)
    val mark = rememberSongMark(song.spotifyId)
    val nowPlaying = stringResource(R.string.queue_now_playing)
    val moreName = stringResource(R.string.common_more_options_for, song.title)
    val playing = if (current && chosen == null) sounds else null

    val swipe = remember { mutableFloatStateOf(0f) }
    val host = LocalPlayerGestureHost.current
    val swipes = LocalPlayerGestures.current.rowSwipeQueue && host != null && chosen == null && instead == null

    PageRow(
        title = title,
        second = second ?: if (track == null) song.displayArtist else track.artist.orEmpty(),
        colors = colors,
        onClick = {
            when {
                chosen != null -> tools.onChoose(song)
                blocked -> tools.asked = song
                else -> tools.onPlay(song)
            }
        },
        onLongClick = { tools.onChoose(song) },
        onLongClickLabel = stringResource(R.string.library_action_select),
        lift = lift,
        chosen = chosen,
        playing = playing,
        dimmed = blocked,
        endPadding = if (track == null) 0.dp else 2.dp,
        under = if (!blocked && under == null) null else {
            {
                under?.invoke()
                if (blocked) PageTheme(colors) { BlockedBadge(Modifier.padding(top = 2.dp)) }
            }
        },
        end = if (chosen != null) null else {
            { ink ->
                if (mark != null) {
                    Icon(
                        painter = painterResource(mark.icon),
                        tint = ink,
                        contentDescription = stringResource(mark.words),
                        modifier = Modifier.padding(start = 4.dp).size(18.dp),
                    )
                }
                if (track != null) {
                    BasicText(
                        text = track.length,
                        style = PageText.RowLength,
                        color = ink,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 4.dp, end = 4.dp).widthIn(min = 36.dp),
                    )
                }
                if (instead != null) {
                    instead(ink)
                } else {
                    more?.invoke(ink)
                    RowButton(R.drawable.symbol_more_horiz_24, moreName, ink) { tools.onMore(song) }
                }
            }
        },
        modifier = modifier
            .then(if (swipes) Modifier.queueSwipe(song, host, swipe) else Modifier)
            .then(if (current) Modifier.semantics { stateDescription = nowPlaying } else Modifier),
        shape = if (track == null) RowShape else TrackShape,
        minHeight = if (track == null) SongRowHeight else TrackHeight,
        leadGap = if (track == null) 16.dp else 12.dp,
        bars = track == null,
    ) { ink ->
        if (track == null) SongCover(song.albumArtUriString, RowCoverSize, RowCoverShape, chosen, colors, number)
        else TrackNumber(track.number, playing, chosen, number, ink, colors)
    }
}

/** Whether it is by an artist the listener does not want to hear. */
@Composable
internal fun isBlocked(song: Song): Boolean {
    val artists = LocalBlockedArtistsUi.current
    return remember(song.id, song.artist, song.artistId, artists?.index) { artists?.index?.isBlocked(song) == true }
}

/** A song on the page of its album. */
@Immutable
internal data class AlbumTrack(
    val number: Int,
    val length: String,
    /** Who is on it beside the album's own artist, if anybody. */
    val artist: String?,
)

private val TrackShape = RoundedCornerShape(28.dp)
private val TrackHeight = 56.dp
private val NumberSide = 36.dp

/** The number of a track, which turns into the moving bars while it plays, and into a tick when it is chosen. */
@Composable
private fun TrackNumber(track: Int, playing: Boolean?, chosen: Boolean?, number: Int?, ink: ColorProducer, colors: PageColors) {
    Box(Modifier.size(NumberSide), contentAlignment = Alignment.Center) {
        // The bars are 20 wide and stand at the left of their 28.
        if (playing != null) PlayingBars(playing, colors.onAccent, Modifier.padding(start = 8.dp))
        else BasicText(track.toString(), style = PageText.RowNumber, color = ink, maxLines = 1, softWrap = false)
        if (chosen != null) ChosenMark(chosen, number, CircleShape, colors)
    }
}

/** An icon at the end of a row, 48 wide and high. */
@Composable
internal fun RowButton(@DrawableRes icon: Int, name: String, ink: ColorProducer, onClick: () -> Unit) {
    val motion = rememberIconMotion()
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(interactionSource = null, indication = remember(ink) { ripple(color = ink) }, role = Role.Button) {
                motion.play()
                onClick()
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(movingIcon(icon, motion), tint = ink, contentDescription = name)
    }
}

/** "Play anyway?" for the song that was tapped. Once per list. */
@Composable
internal fun AskBlocked(tools: SongListTools, colors: PageColors) {
    val song = tools.asked ?: return
    val blockedArtists = LocalBlockedArtistsUi.current
    PageTheme(colors) {
        PlayBlockedSongDialog(
            song = song,
            onPlayAnyway = {
                tools.asked = null
                blockedArtists?.allowOnce?.invoke(song.id)
                tools.onPlay(song)
            },
            onDismiss = { tools.asked = null },
        )
    }
}

/** Right plays the song next, left puts it at the end of the queue (Settings, Playback, Gestures). */
@Composable
private fun Modifier.queueSwipe(song: Song, host: PlayerGestureHost, offset: MutableFloatState): Modifier {
    val haptics = LocalHapticFeedback.current
    val playsNext = stringResource(R.string.library_toast_playing_next)
    val atTheEnd = stringResource(R.string.library_toast_added_to_queue)
    val alreadyThere = stringResource(R.string.row_swipe_already_in_queue)
    val nextLabel = stringResource(R.string.row_action_play_next)
    val endLabel = stringResource(R.string.row_action_add_to_queue)
    val put by rememberUpdatedState { next: Boolean ->
        val added = host.queueSongIfAbsent(song, next)
        host.showToast(if (!added) alreadyThere else if (next) playsNext else atTheEnd)
    }
    return this
        .graphicsLayer { translationX = offset.floatValue }
        .horizontalIntentSwipe(
            threshold = 72.dp,
            onDrag = { offset.floatValue = (it / 3f).coerceIn(-96f, 96f) },
            onCancel = { offset.floatValue = 0f },
            onCommit = { direction ->
                offset.floatValue = 0f
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                put(direction > 0)
            },
        )
        .semantics {
            customActions = listOf(
                CustomAccessibilityAction(nextLabel) { put(true); true },
                CustomAccessibilityAction(endLabel) { put(false); true },
            )
        }
}

/**
 * Whether a song can be had. A copy the cache made by itself has no mark (it may be gone tomorrow), and
 * neither has a song that is still waiting to be matched: right after an import that is all of them.
 */
internal enum class SongMark(@DrawableRes val icon: Int, @StringRes val words: Int) {
    NOWHERE(R.drawable.symbol_cloud_off_24, R.string.song_unavailable_unmatched),
    DOWNLOADED(R.drawable.symbol_download_done_24, R.string.song_offline_downloaded),
    DOWNLOADING(R.drawable.symbol_downloading_24, R.string.song_offline_downloading),
    FAILED(R.drawable.symbol_error_24, R.string.song_offline_failed);

    companion object {
        fun of(matchState: Int?, cacheState: Int?): SongMark? = when {
            // Nothing to play means nothing to download either.
            matchState == SpotifyMatchState.UNMATCHED -> NOWHERE
            cacheState == SongCacheState.DOWNLOADED -> DOWNLOADED
            cacheState == SongCacheState.DOWNLOADING -> DOWNLOADING
            cacheState == SongCacheState.FAILED -> FAILED
            else -> null
        }
    }
}

/** The mark of one song. A change to another song composes nothing here. */
@Composable
private fun rememberSongMark(spotifyId: String?): SongMark? {
    if (spotifyId == null) return null
    val marks = remember(spotifyId) {
        combine(SpotifyMatchStateCache.states, SongCacheStateCache.states) { match, cache -> SongMark.of(match[spotifyId], cache[spotifyId]) }.distinctUntilChanged()
    }
    val first = remember(spotifyId) { SongMark.of(SpotifyMatchStateCache.states.value[spotifyId], SongCacheStateCache.states.value[spotifyId]) }
    return marks.collectAsState(first).value
}
