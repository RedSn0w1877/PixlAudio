package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.preferences.NavBarStyle
import com.theveloper.pixelplay.presentation.components.MiniPlayerBottomSpacer
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.NavPillSideMargin
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerPageCovers
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import com.theveloper.pixelplay.presentation.components.resolveNavBarOccupiedHeight
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.ui.theme.LocalHighContrastText
import com.theveloper.pixelplay.ui.theme.PixelPlayTheme

/** The menu bar and the mini player with plain values in place of what MainActivity and the player's sheet give them. */
internal class BarsStage {
    var song by mutableStateOf<Song?>(queueSong("s2", "Borderline", "Tame Impala"))
    var playing by mutableStateOf(true)
    var connecting by mutableStateOf(false)
    var preparing by mutableStateOf(false)
    var device by mutableStateOf<String?>(null)
    var runs = false
    val share = mutableFloatStateOf(0.39f)

    var route by mutableStateOf<String?>(Screen.Library.route)
    var style = NavBarStyle.DEFAULT
    var compact = false
    var corner = 32
    var inset = 24.dp
    var query by mutableStateOf("")

    /** What was asked for, in words. */
    val done = mutableListOf<String>()

    /** Both bars where the app puts them. The gestures and the shape on its way to the player are the sheet's. */
    @Composable
    fun BoxScope.Bars(page: PageColors) {
        // As in the app: the page says what it wears, and the bars take that.
        val pages = remember { BarPages() }
        remember(page) { pages.wears("page", page) { true } }
        val colors = rememberBarColors(pages, { "page" }, { true })
        MenuBar(
            navItems = MenuItems,
            currentRoute = route,
            navBarStyle = style,
            compactMode = compact,
            cornerRadius = corner.dp,
            useSmoothCorners = true,
            systemNavBarInset = inset,
            colors = colors,
            searchQuery = { query },
            onSearchQueryChange = { query = it },
            onSearchSubmit = { done += "search $it" },
            onOpen = {
                done += "open $it"
                route = it
                true
            },
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        song?.let { song ->
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = NavPillSideMargin)
                    .padding(bottom = resolveNavBarOccupiedHeight(inset, compact) + MiniPlayerBottomSpacer)
                    .clip(RoundedCornerShape(34.dp))
                    .drawBehind { drawRect(colors.box()) }
            ) {
                MiniPlayer(
                    song = song,
                    isPlaying = playing,
                    isCastConnecting = connecting,
                    isPreparingPlayback = preparing,
                    onPlayPause = {
                        done += "play or pause"
                        playing = !playing
                    },
                    onNext = { done += "next" },
                    colors = colors,
                    progress = { share.floatValue },
                    canScroll = runs,
                    remoteDeviceName = device,
                )
            }
        }
    }
}

/**
 * A page of songs with both bars over it, in the colours of [cover], or in the app's own without one.
 *
 * @param rows how many songs lie on it: they fade out under the mini player.
 */
@Composable
internal fun BarsPage(stage: BarsStage, dark: Boolean, cover: String?, covers: PlayerPageCovers, highContrastText: Boolean = false, rows: Int = 14) {
    PixelPlayTheme(darkTheme = dark) {
        CompositionLocalProvider(LocalHighContrastText provides highContrastText) {
            val schemes = { uri: String -> covers.schemes(queueSong(uri.substringAfterLast('/'))).vivid }
            val page = rememberCoverPage(cover, peek = schemes, make = { schemes(it) })
            Box(Modifier.fillMaxSize().testTag("bars")) {
                PageGroundFill(page.ground, Modifier.matchParentSize())
                Column(Modifier.wrapContentHeight(Alignment.Top, unbounded = true).padding(start = 16.dp, end = 16.dp, top = 58.dp)) {
                    repeat(rows) { PageSongRow("Song number ${it + 1}", "Another artist", "https://covers.test/n${it + 1}", page.colors, onClick = {}) }
                }
                val bars = resolveNavBarOccupiedHeight(stage.inset, stage.compact) + MiniPlayerBottomSpacer + MiniPlayerHeight
                PageEdgesOverBars(page.ground, { 0 }, top = 0.dp, bars = bars, modifier = Modifier.matchParentSize())
                with(stage) { Bars(page.colors) }
                SystemBars(page.colors.target.onSurface)
            }
        }
    }
}

/** The clock and the line of the system's gestures, where the approved pictures have them. */
@Composable
internal fun BoxScope.SystemBars(ink: Color, clock: Color = ink) {
    Text("9:41", color = clock, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.offset(32.dp, 17.dp))
    Box(Modifier.align(Alignment.BottomCenter).offset(y = (-8).dp).size(138.dp, 5.dp).background(ink, RoundedCornerShape(3.dp)))
}
