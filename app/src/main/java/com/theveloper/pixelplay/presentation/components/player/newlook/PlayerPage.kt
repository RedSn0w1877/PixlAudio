package com.theveloper.pixelplay.presentation.components.player.newlook

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.window.ButtonWindow
import com.theveloper.pixelplay.presentation.components.player.PlayerFullBleed
import kotlin.math.roundToInt

/*
 * The player's page: puts the parts where the approved picture has them. It knows no ViewModel, so
 * the render shots draw exactly what the app draws.
 *
 * Portrait: the cover fills everything, the song block stands on the bottom edge. Landscape: the
 * cover on one side, the same song block on the other.
 */

/** What the buttons do. */
@Immutable
internal class PlayerPageActions(
    val onClose: () -> Unit,
    val onMore: () -> Unit,
    val onArtist: () -> Unit,
    val onArtistLongPress: () -> Unit,
    val onLike: () -> Unit,
    /** Position in ms. */
    val onSeek: (Long) -> Unit,
    val onPrevious: () -> Unit,
    val onPlayPause: () -> Unit,
    val onNext: () -> Unit,
    val onLyrics: () -> Unit,
)

/** One object for good that always does what [latest] does, so new lambdas never recompose the page. */
@Composable
internal fun rememberPlayerPageActions(latest: PlayerPageActions): PlayerPageActions {
    val now by rememberUpdatedState(latest)
    return remember {
        PlayerPageActions(
            onClose = { now.onClose() },
            onMore = { now.onMore() },
            onArtist = { now.onArtist() },
            onArtistLongPress = { now.onArtistLongPress() },
            onLike = { now.onLike() },
            onSeek = { now.onSeek(it) },
            onPrevious = { now.onPrevious() },
            onPlayPause = { now.onPlayPause() },
            onNext = { now.onNext() },
            onLyrics = { now.onLyrics() },
        )
    }
}

/** What the page shows. Everything that changes often is a lambda, read where it is needed. */
@Immutable
internal class PlayerPageSong(
    val roll: RollState,
    val progress: PlayerProgressState,
    /** Titles of the next and the previous song, prepared ahead of a roll. */
    val neighbours: List<String>,
    /** The quality of the stream, between the two times. */
    val badge: String?,
    val isFavorite: () -> Boolean,
    /** Loading counts as playing here. */
    val isPlaying: () -> Boolean,
    val isLoading: () -> Boolean,
)

/** Where the text stands, in px from the top of the page; the melt behind it follows. */
@Stable
internal class PlayerPagePlaces {
    var titleTop by mutableIntStateOf(0)
        internal set
    var artistTop by mutableIntStateOf(0)
        internal set
}

/** The parts that can wait while the player is opening. */
internal enum class PlayerPart { SONG, PROGRESS, CONTROLS }

/** Draws one part: its placeholder or the real thing. Both are given the same size. */
internal typealias PlayerGate =
    @Composable (part: PlayerPart, placeholder: @Composable () -> Unit, content: @Composable () -> Unit) -> Unit

private val AlwaysOpen: PlayerGate = { _, _, content -> content() }

/**
 * @param insets the system bars.
 * @param ground the cover and what lies under the text, over the whole page.
 * @param coverGestures takes the free part of the cover, between the top buttons and the title.
 * @param tools the group of three at the bottom right.
 * @param appear 0 to 1 while the player opens, for the buttons over the cover.
 * @param windows what the buttons become.
 */
@Composable
internal fun PlayerPagePortrait(
    song: PlayerPageSong,
    actions: PlayerPageActions,
    scheme: () -> ColorScheme,
    darkTheme: Boolean,
    reduceMotion: Boolean,
    sizes: PlayerPageSizes,
    insets: PaddingValues,
    places: PlayerPagePlaces,
    ground: @Composable () -> Unit,
    coverGestures: @Composable () -> Unit,
    tools: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    appear: () -> Float = { 1f },
    gate: PlayerGate = AlwaysOpen,
    windows: PlayerWindows? = null,
) {
    val topInset = insets.calculateTopPadding()
    val bottomPadding = PlayerPageMath.bottomPadding(insets.calculateBottomPadding().value).dp
    Layout(
        modifier = modifier.fillMaxSize(),
        content = {
            Box { ground() }
            Box { coverGestures() }
            PlayerTopButtons(
                onClose = actions.onClose,
                onMore = actions.onMore,
                scheme = scheme,
                darkTheme = darkTheme,
                modifier = Modifier.graphicsLayer { alpha = appear() },
                menu = windows?.menu,
            )
            SongBlock(
                song = song,
                actions = actions,
                scheme = scheme,
                reduceMotion = reduceMotion,
                sizes = sizes,
                gate = gate,
                tools = tools,
                lyrics = windows?.lyrics,
                modifier = Modifier.padding(horizontal = PlayerPageMath.SIDE_DP.dp),
            )
        },
    ) { (groundPart, gesturePart, topPart, blockPart), constraints ->
        val width = constraints.maxWidth
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else constraints.minHeight
        val columns = PlayerPageMath.block(width, PlayerPageMath.MAX_BLOCK_DP.dp.roundToPx())
        val blockWidth = columns.last - columns.first + 1
        val block = blockPart.measure(Constraints.fixedWidth(blockWidth))
        val blockTop = height - bottomPadding.roundToPx() - block.height
        val topButtonsTop = (topInset + PlayerPageMath.TOP_GAP_DP.dp).roundToPx()
        val topButtons = topPart.measure(Constraints.fixedWidth(width))
        val titleHeight = song.roll.titleHeight(blockWidth - 2 * PlayerPageMath.SIDE_DP.dp.roundToPx())
        places.titleTop = blockTop.coerceAtLeast(1)
        places.artistTop = (blockTop + titleHeight + sizes.artistGap.dp.roundToPx()).coerceAtLeast(1)

        val groundPlaceable = groundPart.measure(Constraints.fixed(width, height))
        val band = PlayerFullBleed.gestureBand(topButtonsTop + topButtons.height, blockTop)
        val gestures = gesturePart.measure(Constraints.fixed(width, band.last - band.first + 1))
        layout(width, height) {
            groundPlaceable.place(0, 0)
            gestures.place(0, band.first)
            topButtons.place(0, topButtonsTop)
            block.place(columns.first, blockTop)
        }
    }
}

/**
 * The player on its side, and on a wide screen that is held that way: [cover] (the carousel) with
 * the two buttons over it, and the song block beside it, both centred in their half.
 *
 * @param ground what lies under everything, see [PlayerSideGround].
 */
@Composable
internal fun PlayerPageLandscape(
    song: PlayerPageSong,
    actions: PlayerPageActions,
    scheme: () -> ColorScheme,
    darkTheme: Boolean,
    reduceMotion: Boolean,
    sizes: PlayerPageSizes,
    insets: PaddingValues,
    ground: @Composable () -> Unit,
    cover: @Composable () -> Unit,
    tools: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    appear: () -> Float = { 1f },
    gate: PlayerGate = AlwaysOpen,
    windows: PlayerWindows? = null,
) {
    val direction = LocalLayoutDirection.current
    Box(modifier.fillMaxSize()) {
        ground()
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(
                    start = maxOf(insets.calculateStartPadding(direction), PlayerPageMath.SIDE_DP.dp),
                    top = insets.calculateTopPadding(),
                    end = maxOf(insets.calculateEndPadding(direction), PlayerPageMath.SIDE_DP.dp),
                    bottom = insets.calculateBottomPadding(),
                ),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                cover()
                PlayerTopButtons(
                    onClose = actions.onClose,
                    onMore = actions.onMore,
                    scheme = scheme,
                    darkTheme = darkTheme,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = PlayerPageMath.TOP_GAP_DP.dp)
                        .graphicsLayer { alpha = appear() },
                    menu = windows?.menu,
                )
            }
            Spacer(Modifier.width(PlayerPageMath.SIDE_DP.dp))
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                SongBlock(
                    song = song,
                    actions = actions,
                    scheme = scheme,
                    reduceMotion = reduceMotion,
                    sizes = sizes,
                    gate = gate,
                    tools = tools,
                    lyrics = windows?.lyrics,
                    modifier = Modifier.widthIn(max = (PlayerPageMath.MAX_BLOCK_DP - 2 * PlayerPageMath.SIDE_DP).dp),
                )
            }
        }
    }
}

/** Title, artist and heart, progress, transport, bottom row. Its rows have fixed heights, filled or not. */
@Composable
private fun SongBlock(
    song: PlayerPageSong,
    actions: PlayerPageActions,
    scheme: () -> ColorScheme,
    reduceMotion: Boolean,
    sizes: PlayerPageSizes,
    gate: PlayerGate,
    tools: @Composable () -> Unit,
    lyrics: ButtonWindow?,
    modifier: Modifier = Modifier,
) {
    val currentScheme by rememberUpdatedState(scheme)
    val titleColor = remember { ColorProducer { PlayerInk.title(currentScheme()) } }
    val quietColor = remember { ColorProducer { PlayerInk.quiet(currentScheme()) } }
    val waiting = remember { { currentScheme().onSurface.copy(alpha = 0.12f) } }
    val roll = song.roll
    val policy = remember(roll, sizes) { blockMeasurePolicy(roll, sizes) }
    Layout(
        // A layer of its own: a rolling frame draws the block again, not the cover behind it.
        modifier = modifier.fillMaxWidth().graphicsLayer { },
        measurePolicy = policy,
        content = {
            Box {
                gate(PlayerPart.SONG, { TitlePlaceholder(roll, waiting) }) {
                    RollTitle(roll, titleColor, neighbours = song.neighbours)
                }
            }
            Box {
                gate(PlayerPart.SONG, { ArtistPlaceholder(waiting) }) {
                    ArtistLine(
                        roll = roll,
                        color = quietColor,
                        scheme = scheme,
                        scrolls = { !reduceMotion && roll.awake && song.isPlaying() },
                        isFavorite = song.isFavorite,
                        onArtist = actions.onArtist,
                        onArtistLongPress = actions.onArtistLongPress,
                        onLike = actions.onLike,
                    )
                }
            }
            Box {
                gate(PlayerPart.PROGRESS, { PlayerProgressPlaceholder(waiting) }) {
                    PlayerProgress(
                        state = song.progress,
                        scheme = scheme,
                        label = stringResource(R.string.player_cd_position),
                        onSeek = actions.onSeek,
                        times = {
                            Row(Modifier.fillMaxWidth()) {
                                RollElapsed(roll, { (song.progress.elapsedMs / 1000L).toInt() }, quietColor)
                                PlayerProgressBadge(
                                    song.badge,
                                    scheme,
                                    Modifier.weight(1f).padding(horizontal = 12.dp),
                                )
                                RollLength(roll, quietColor)
                            }
                        },
                    )
                }
            }
            Box {
                gate(PlayerPart.CONTROLS, { }) {
                    TransportRow(
                        isPlayingProvider = song.isPlaying,
                        onPrevious = actions.onPrevious,
                        onPlayPause = actions.onPlayPause,
                        onNext = actions.onNext,
                        scheme = scheme,
                        reduceMotion = reduceMotion,
                        height = sizes.transport.dp,
                        isLoadingProvider = song.isLoading,
                    )
                }
            }
            Box {
                gate(PlayerPart.CONTROLS, { }) {
                    PlayerBottomRow(
                        lyrics = { LyricsPill(onClick = actions.onLyrics, scheme = scheme, opens = lyrics) },
                        tools = tools,
                    )
                }
            }
        },
    )
}

private fun blockMeasurePolicy(roll: RollState, sizes: PlayerPageSizes) = MeasurePolicy { parts, constraints ->
    val width = constraints.maxWidth
    val heights = intArrayOf(
        roll.titleHeight(width),
        RollDefaults.ArtistStyle.lineHeight.roundToPx(),
        playerProgressHeight(),
        sizes.transport.dp.roundToPx(),
        PlayerBottomRowHeight.roundToPx(),
    )
    val gaps = intArrayOf(
        sizes.artistGap.dp.roundToPx(),
        sizes.progressGap.dp.roundToPx(),
        sizes.transportGap.dp.roundToPx(),
        sizes.bottomRowGap.dp.roundToPx(),
        0,
    )
    val placeables = Array(parts.size) { i -> parts[i].measure(Constraints.fixed(width, heights[i])) }
    layout(width, heights.sum() + gaps.sum()) {
        var y = 0
        for (i in placeables.indices) {
            placeables[i].place(0, y)
            y += heights[i] + gaps[i]
        }
    }
}

private val HeartSize = 28.dp
private val HeartGap = 12.dp

/** The heart stands a hair above the middle of the artist's line. */
private val HeartLift = 1.dp

/**
 * The artist and the heart. As high as the text; the touch areas reach 48 dp and stick out above
 * and below, where nothing else takes a touch.
 */
@Composable
private fun ArtistLine(
    roll: RollState,
    color: ColorProducer,
    scheme: () -> ColorScheme,
    /** Names that do not fit may run by. */
    scrolls: () -> Boolean,
    isFavorite: () -> Boolean,
    onArtist: () -> Unit,
    onArtistLongPress: () -> Unit,
    onLike: () -> Unit,
) {
    Layout(
        modifier = Modifier.fillMaxSize(),
        content = {
            Box(
                modifier = Modifier.combinedClickable(
                    interactionSource = null,
                    indication = null,
                    role = Role.Button,
                    onClick = onArtist,
                    onLongClick = onArtistLongPress,
                ),
                contentAlignment = Alignment.CenterStart,
            ) {
                RollText(roll, { it.artist }, color, scrolls = scrolls)
            }
            HeartButton(scheme, isFavorite, onLike)
        },
        measurePolicy = ArtistMeasurePolicy,
    )
}

private val ArtistMeasurePolicy = MeasurePolicy { (artistPart, heartPart), constraints ->
    val width = constraints.maxWidth
    val touch = MinButtonSize.roundToPx()
    val heart = heartPart.measure(Constraints.fixed(touch, touch))
    val room = (width - HeartSize.roundToPx() - HeartGap.roundToPx()).coerceAtLeast(0)
    val artist = artistPart.measure(
        Constraints(minWidth = minOf(touch, room), maxWidth = room, minHeight = touch, maxHeight = touch)
    )
    val height = constraints.maxHeight
    layout(width, height) {
        artist.placeRelative(0, (height - artist.height) / 2)
        // The heart itself ends at the edge, its touch area behind it.
        val overhang = (touch - HeartSize.roundToPx()) / 2
        heart.placeRelative(width - touch + overhang, (height - touch) / 2 - HeartLift.roundToPx())
    }
}

@Composable
private fun HeartButton(scheme: () -> ColorScheme, isFavorite: () -> Boolean, onLike: () -> Unit) {
    val on = isFavorite()
    val currentScheme by rememberUpdatedState(scheme)
    val tint = remember(on) {
        ColorProducer { if (on) PlayerInk.accent(currentScheme()) else PlayerInk.quiet(currentScheme()) }
    }
    PressButton(
        press = rememberButtonPress(),
        onClick = onLike,
        container = { Color.Transparent },
        contentColor = tint,
        shape = { CircleShape },
        name = stringResource(R.string.common_favorite),
        state = stringResource(if (on) R.string.settings_label_on else R.string.settings_label_off),
    ) {
        Icon(
            painter = movingIcon(if (on) R.drawable.player_favorite_filled_24 else R.drawable.player_favorite_24),
            tint = tint,
            contentDescription = null,
            modifier = Modifier.size(HeartSize),
        )
    }
}

/** One soft bar per line of the title, as high as its small letters. */
@Composable
private fun TitlePlaceholder(roll: RollState, color: () -> Color) {
    Spacer(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
            .drawBehind {
                val lines = roll.titleLines(size.width.roundToInt())
                val line = size.height / lines
                val bar = line * 0.56f
                for (i in 0 until lines) {
                    drawRoundRect(
                        color = color(),
                        topLeft = Offset(0f, i * line + (line - bar) / 2f),
                        size = Size(size.width, bar),
                        cornerRadius = CornerRadius(bar / 3f),
                    )
                }
            }
    )
}

@Composable
private fun ArtistPlaceholder(color: () -> Color) {
    val direction = LocalLayoutDirection.current
    Spacer(
        Modifier
            .fillMaxSize()
            .clearAndSetSemantics { }
            .drawBehind {
                val bar = Size(size.width * 0.34f, 14.dp.toPx())
                val left = if (direction == LayoutDirection.Ltr) 0f else size.width - bar.width
                drawRoundRect(
                    color = color(),
                    topLeft = Offset(left, (size.height - bar.height) / 2f),
                    size = bar,
                    cornerRadius = CornerRadius(bar.height / 2f),
                )
            }
    )
}
