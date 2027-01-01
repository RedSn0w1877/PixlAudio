package com.theveloper.pixelplay.presentation.components.queue

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.Player
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.service.player.AutoplayUiState
import com.theveloper.pixelplay.presentation.components.AutoplayDivider
import com.theveloper.pixelplay.presentation.components.newlook.PageTheme
import com.theveloper.pixelplay.presentation.components.newlook.rememberPageColors
import com.theveloper.pixelplay.presentation.components.newlook.rememberPageGround
import com.theveloper.pixelplay.presentation.components.newlook.window.WindowLayerHost
import com.theveloper.pixelplay.presentation.components.player.newlook.GroundLook
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberPageScheme
import com.theveloper.pixelplay.presentation.components.scoped.SheetSchemes
import com.theveloper.pixelplay.presentation.viewmodel.ColorSchemePair
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme

/** What QueueBottomSheet does around the page, with plain values in place of the ViewModel. */
internal class QueuePageStage(songs: List<Song>, playing: Int = 0) {
    var queue by mutableStateOf(songs)
    var playing by mutableIntStateOf(playing)
    var sounds by mutableStateOf(true)
    var showPlayed = false
    var source = "Your Mix"
    var shuffle by mutableStateOf(false)
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
    var timer by mutableStateOf(false)
    var picks by mutableStateOf(QueuePicks())
    var autoplay by mutableStateOf(AutoplayUiState())
    var removed by mutableStateOf(QueueRemoved())
    var highContrastText = false
    var askHost = false

    val order = QueueOrder()
    val selection = QueueSelection()
    val listState = LazyListState()
    val glide = QueueGlide { false }
    val sheetOffset = mutableFloatStateOf(0f)

    /** What was asked for, in words. */
    val done = mutableListOf<String>()

    /** False: the player is slow, or refuses. */
    var movesSongs = true

    /** What the player makes of the queue when shuffle is tapped. */
    var shuffled: List<Song>? = null

    private val actions = QueueActions(
        onClose = { done += "close" },
        onPlay = { song, index -> done += "play ${song.id} at $index" },
        onPlayingTap = { song, index -> done += "tap ${song.id} at $index" },
        onOptions = { done += "options ${it.id}" },
        onRemove = { song, spot ->
            done += "remove ${song.id} at ${spot.index}"
            queue = queue.toMutableList().apply { removeAt(spot.index) }
        },
        onMove = { from, to ->
            done += "move $from to $to"
            if (movesSongs) queue = queue.toMutableList().apply { add(to, removeAt(from)) }
        },
        onWhy = { song, why -> done += "why ${song.id} ${why.key}" },
        onPlayBlocked = { song, index -> done += "blocked ${song.id} at $index" },
        onShuffle = {
            done += "shuffle"
            glide.ask()
            shuffled?.let { queue = it }
        },
        onRepeat = { done += "repeat" },
        onTimer = { done += "timer" },
        onSave = { done += "save" },
        onClear = { done += "clear" },
        onRemoveChosen = {
            done += "remove " + selection.songsIn(order.rows).joinToString(" ") { it.id }
            selection.stop()
        },
        onMoreForChosen = { done += "more " + selection.songsIn(order.rows).joinToString(" ") { it.id } },
    )
    private val pull = QueueSheetPull(
        onStart = { done += "pull" },
        onDrag = { sheetOffset.floatValue += it },
        onRelease = { _, _ -> done += "let go" },
    )

    @Composable
    fun Page(dark: Boolean, schemesOf: (Song) -> ColorSchemePair) {
        val song = queue.getOrNull(playing)
        PixelPlayTheme(darkTheme = dark) {
            remember(queue, playing) {
                Snapshot.withoutReadObservation {
                    order.follow(queue, playing.coerceAtMost(queue.lastIndex))
                    glide.follow(order.rows, order.firstShown(showPlayed), listState)
                }
            }
            val change = { PlayerGroundMath.Change.ROLL }
            val scheme = rememberPageScheme(
                key = song?.albumArtUriString to dark,
                target = { SheetSchemes.of(schemesOf(song ?: Borderline), dark, highContrastText).player },
                change = change,
            )
            val colors = rememberPageColors(scheme, dark)
            val look = remember(colors) { GroundLook(!highContrastText, dark, surface = { colors.scheme().surface }) }
            val ground = rememberPageGround((song ?: Borderline).albumArtUriString, look, change)
            WindowLayerHost(Modifier.testTag("queue")) { Box(Modifier.fillMaxSize()) {
                QueuePage(
                    order = order,
                    showPlayed = showPlayed,
                    head = QueueHead(source, (queue.size - playing - 1).coerceAtLeast(0), queue.isEmpty(), shuffle, false, repeat, timer, song != null),
                    moving = sounds,
                    picks = picks,
                    selection = selection,
                    colors = colors,
                    ground = ground,
                    actions = actions,
                    listState = listState,
                    glide = glide,
                    insets = PaddingValues(top = 46.dp, bottom = 24.dp),
                    pull = pull,
                    sheetOffset = { sheetOffset.floatValue },
                    onAskHost = if (askHost) ({ done += "host" }) else null,
                    autoplayLine = { withPicks ->
                        PageTheme(colors) {
                            AutoplayDivider(
                                state = autoplay,
                                onToggle = { done += "autoplay $it" },
                                onNoveltyChange = { done += "novelty $it" },
                                onHowPicksWork = { done += "how" },
                                onRefreshPicks = if (withPicks) ({ done += "refresh" }) else null,
                            )
                        }
                    },
                    onTop = {
                        QueueUndoBar(removed, { done += "undo" }, colors, Modifier.align(Alignment.BottomCenter).padding(horizontal = 16.dp, vertical = 20.dp))
                    },
                )
                Text("9:41", color = colors.scheme().onSurface, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.offset(32.dp, 17.dp))
                Box(Modifier.align(Alignment.BottomCenter).offset(y = (-8).dp).size(138.dp, 5.dp).background(colors.scheme().onSurface, RoundedCornerShape(3.dp)))
            } }
        }
    }
}

/** The songs of the approved picture (`pictures/colour-turned-up-3-search-queue.jpg`), and some more. */
internal val Borderline = queueSong("s2", "Borderline", "Tame Impala")
internal val ApprovedQueue: List<Song> = listOf(
    Borderline,
    queueSong("q1", "Kill Bill", "SZA"),
    queueSong("q2", "Espresso", "Sabrina Carpenter"),
    queueSong("q3", "Delilah", "Fred again.. & Delilah Montagu"),
    queueSong("q4", "Nights", "Frank Ocean"),
    queueSong("q5", "DtMF", "Bad Bunny"),
    queueSong("q6", "From The Start", "Laufey"),
    queueSong("q7", "Blinding Lights", "The Weeknd"),
    queueSong("q8", "Sexy to Someone", "Clairo"),
    queueSong("q9", "BIRDS OF A FEATHER", "Billie Eilish"),
) + (10..24).map { queueSong("q$it", "Song number $it", "Another artist") }
