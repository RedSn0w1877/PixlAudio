package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.presentation.components.LocalMiniArtDrag
import com.theveloper.pixelplay.presentation.components.MiniPlayerHeight
import com.theveloper.pixelplay.presentation.components.miniArtLean
import com.theveloper.pixelplay.presentation.components.motion.rememberMotionBlur
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.soft.rememberJolt
import com.theveloper.pixelplay.presentation.components.player.newlook.MinButtonSize
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayGlyph
import com.theveloper.pixelplay.presentation.components.player.newlook.PressButton
import com.theveloper.pixelplay.presentation.components.player.newlook.PressSpring
import com.theveloper.pixelplay.presentation.components.player.newlook.PushRowMath
import com.theveloper.pixelplay.presentation.components.player.newlook.playIcon
import com.theveloper.pixelplay.presentation.components.player.newlook.rememberButtonPress
import com.theveloper.pixelplay.ui.theme.QuantizedCornerShapeCache
import kotlin.math.roundToInt

private val Side = 10.dp
private val CoverSize = 48.dp

/** Rounder would be a circle, and a circle means a person. Only in the small bar there is nothing but circles. */
private const val COVER_CORNER = 16f
private val PlaySize = DpSize(56.dp, MinButtonSize)
private val IconSize = 26.dp

/** In the small bar: play is a circle, this far from its edge, as is the cover. */
private val SmallPlay = MinButtonSize
private val SmallSide = 8.dp

/** From here on a bar that gets smaller has no button for the next song. */
private const val NEXT_GONE_AT = 0.45f

/** The corners of play in dp: a pill while paused, less round while it plays, least under the finger. */
private const val PAUSED_CORNER = 24f
private const val PLAYING_CORNER = 16f
private const val PRESSED_CORNER = 8f

internal val ProgressLineHeight = 3.dp

/** The cover is cut by the layer around it. */
private val Square = RoundedCornerShape(0.dp)

/** Furthest the cover leans during a swipe. */
private val LeanMax = 28.dp

/** Two lines of letters this much larger still fit into the bar. */
private const val LARGEST_TEXT = 1.5f

/**
 * What stands in the mini player: the cover, title and artist, play or pause, next, and how far the song
 * is as a line along the lower edge. The pill under it, its shape and its gestures belong to the player's
 * sheet, which grows out of it. The player's page has the button for the song before, and so has TalkBack
 * right here.
 *
 * All colours are the page's and are read while drawing. [progress] too is only read by the layer of its
 * line: a new value moves that layer, and nothing is composed, measured or drawn again.
 *
 * @param isPlaying what the button shows: a song that still loads counts as playing.
 * @param canScroll whether a title that is too long may pass by.
 * @param remoteDeviceName the device that plays in place of this phone.
 * @param fold beside the menu that curled up there is less room: the cover and play become round, and the button for
 *   the next song waits until there is room again. Swiping the mini player still does the same, and so does TalkBack.
 * @param lineAlpha how much of the line is seen: it belongs to the edge, which leaves as the player opens.
 */
@Composable
internal fun MiniPlayer(
    song: Song,
    isPlaying: Boolean,
    isCastConnecting: Boolean,
    isPreparingPlayback: Boolean,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    colors: PageColors,
    progress: () -> Float,
    modifier: Modifier = Modifier,
    canScroll: Boolean = true,
    remoteDeviceName: String? = null,
    lineAlpha: () -> Float = { 1f },
    fold: BarFold? = null,
) {
    val scope = rememberCoroutineScope()
    val glyph = remember(scope) { PlayGlyph(isPlaying, scope) }
    LaunchedEffect(glyph, isPlaying) { glyph.follow(isPlaying) }
    // Only the hand-over to a cast device locks the buttons. A song that still loads can be paused.
    val enabled = !isCastConnecting
    Box(modifier.fillMaxWidth().miniHeight(fold)) {
        MiniParts(fold, Modifier.fillMaxSize()) {
            MiniCover(song, isCastConnecting, isPreparingPlayback, colors, fold)
            MiniWords(
                title = when {
                    isCastConnecting -> stringResource(R.string.player_connecting)
                    isPreparingPlayback -> stringResource(R.string.mini_player_preparing)
                    else -> song.title
                },
                second = when {
                    isPreparingPlayback -> stringResource(R.string.mini_player_loading)
                    remoteDeviceName != null -> stringResource(R.string.player_cd_output_playing_on, remoteDeviceName)
                    else -> song.displayArtist
                },
                elsewhere = remoteDeviceName != null && !isPreparingPlayback,
                runs = canScroll,
                colors = colors,
                modifier = Modifier,
            )
            MiniPlayButton(glyph, enabled, onPlayPause, colors, fold)
            PressButton(
                press = rememberButtonPress(),
                onClick = {
                    glyph.onSkip()
                    onNext()
                },
                container = { Color.Transparent },
                contentColor = colors.title,
                shape = { CircleShape },
                name = stringResource(R.string.common_next_track),
                enabled = enabled,
                modifier = Modifier.graphicsLayer {
                    val share = fold.share()
                    alpha = (1f - share / NEXT_GONE_AT).coerceIn(0f, 1f)
                    scaleX = 1f - 0.4f * share.coerceIn(0f, 1f)
                    scaleY = scaleX
                },
            ) {
                Icon(movingIcon(R.drawable.player_skip_next_24), tint = colors.title, contentDescription = null, modifier = Modifier.size(IconSize))
            }
        }
        ProgressLine(progress, colors, Modifier.align(Alignment.BottomStart), lineAlpha)
    }
}

private fun BarFold?.share(): Float = this?.player ?: 0f

private fun Modifier.miniHeight(fold: BarFold?): Modifier = if (fold == null) height(MiniPlayerHeight) else layout { measurable, constraints ->
    val high = fold.playerHeight(this).roundToInt()
    val placeable = measurable.measure(constraints.copy(minHeight = high, maxHeight = high))
    layout(placeable.width, high) { placeable.placeRelative(0, 0) }
}

/** Cover, words, play, next: in the open bar, in the small place beside the curled menu, and on the way. */
@Composable
private fun MiniParts(fold: BarFold?, modifier: Modifier, content: @Composable () -> Unit) {
    Layout(content, modifier) { (coverPart, wordsPart, playPart, nextPart), constraints ->
        val share = fold.share()
        fun of(open: Dp, small: Dp) = if (share == 0f) open.roundToPx() else BarFold.mix(open.toPx(), small.toPx(), share).roundToInt()
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val coverSide = minOf(CoverSize.roundToPx(), height - of(Side * 2, SmallSide * 2)).coerceAtLeast(0)
        val side = (height - coverSide) / 2
        val cover = coverPart.measure(Constraints.fixed(coverSide, coverSide))
        val play = playPart.measure(Constraints.fixed(of(PlaySize.width, SmallPlay).coerceAtLeast(0), SmallPlay.roundToPx()))
        val next = nextPart.measure(Constraints.fixed(MinButtonSize.roundToPx(), MinButtonSize.roundToPx()))
        val nextAt = width - Side.roundToPx() - next.width
        val playAt = width - play.width - of(Side + MinButtonSize + 4.dp, SmallSide)
        val wordsAt = side + coverSide + of(12.dp, 8.dp)
        val words = wordsPart.measure(Constraints.fixed((playAt - of(8.dp, 6.dp) - wordsAt).coerceAtLeast(0), height))
        layout(width, height) {
            cover.placeRelative(side, side)
            words.placeRelative(wordsAt, 0)
            play.placeRelative(playAt, (height - play.height) / 2)
            // Not there, it cannot be touched or read out either.
            if (share < NEXT_GONE_AT) next.placeRelative(nextAt, (height - next.height) / 2)
        }
    }
}

/** A filled line along a lower edge. Never mirrored, like the player's own, also in Arabic. */
@Composable
internal fun ProgressLine(share: () -> Float, colors: PageColors, modifier: Modifier = Modifier, seen: () -> Float = { 1f }) {
    Spacer(
        modifier
            .fillMaxWidth()
            .height(ProgressLineHeight)
            .graphicsLayer {
                transformOrigin = TransformOrigin(0f, 0.5f)
                scaleX = share().coerceIn(0f, 1f)
                alpha = seen().coerceIn(0f, 1f)
            }
            .drawBehind { drawRect(colors.accent()) }
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MiniCover(song: Song, connects: Boolean, prepares: Boolean, colors: PageColors, fold: BarFold?) {
    val corners = remember { QuantizedCornerShapeCache() }
    // It leans with the finger that swipes to another song, blurred when fast, and springs back.
    val drag = LocalMiniArtDrag.current
    val blur = rememberMotionBlur(horizontal = true, positionPx = { drag?.floatValue ?: 0f }, enabled = drag != null)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.graphicsLayer {
            translationX = miniArtLean(drag?.floatValue ?: 0f, LeanMax.toPx())
            renderEffect = blur.effect()
        }.graphicsLayer {
            // In a layer of its own, or it would cut the blur off too.
            shape = corners.get(BarFold.mix(COVER_CORNER, size.height / density / 2f, fold.share().coerceIn(0f, 1f)).dp)
            clip = true
        },
    ) {
        key(song.id) { SongCover(song.albumArtUriString?.takeIf { it.isNotBlank() }, CoverSize, Square, chosen = null, colors) }
        if (connects || prepares) {
            // On a shade, or it could not be seen on a white cover.
            Spacer(Modifier.size(CoverSize).background(Color.Black.copy(alpha = 0.45f)))
            if (connects) CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
            else CircularWavyProgressIndicator(Modifier.size(24.dp), color = Color.White, trackColor = Color.Transparent)
        }
    }
}

@Composable
private fun MiniWords(title: String, second: String, elsewhere: Boolean, runs: Boolean, colors: PageColors, modifier: Modifier) {
    val density = LocalDensity.current
    val held = remember(density) { if (density.fontScale <= LARGEST_TEXT) density else Density(density.density, LARGEST_TEXT) }
    CompositionLocalProvider(LocalDensity provides held) {
        // A hair above the middle: the line runs along the lower edge.
        Column(modifier.fillMaxHeight().padding(bottom = 2.dp), Arrangement.Center) {
            PassingText(title, PageText.RowTitle, colors.title, runs)
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (elsewhere) {
                    Icon(rememberVectorPainter(Icons.Rounded.Speaker), tint = colors.quiet, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                }
                PassingText(second, PageText.CoverSecond, colors.quiet, runs)
            }
        }
    }
}

@Composable
private fun MiniPlayButton(glyph: PlayGlyph, enabled: Boolean, onPlayPause: () -> Unit, colors: PageColors, fold: BarFold?) {
    val press = rememberButtonPress()
    val corners = remember { QuantizedCornerShapeCache() }
    val open = animateFloatAsState(if (glyph.isPlaying) 1f else 0f, PressSpring, label = "mini play corner")
    PressButton(
        press = press,
        onClick = {
            glyph.onPlayTap()
            onPlayPause()
        },
        container = { colors.accent() },
        contentColor = colors.onAccent,
        shape = {
            val rest = PushRowMath.mix(PAUSED_CORNER, BarFold.mix(PLAYING_CORNER, PAUSED_CORNER, fold.share().coerceIn(0f, 1f)), open.value)
            corners.get(PushRowMath.mix(rest, PRESSED_CORNER, press.amount).coerceAtLeast(0f).dp)
        },
        jolt = rememberJolt(),
        // The name is what a tap does, so it carries the state too.
        name = stringResource(if (glyph.isPlaying) R.string.common_pause else R.string.common_play),
        enabled = enabled,
    ) {
        Icon(movingIcon(playIcon(glyph.isPlaying)), tint = colors.onAccent, contentDescription = null, modifier = Modifier.size(IconSize))
    }
}
