package com.theveloper.pixelplay.presentation.screens.songs

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.CoverPage
import com.theveloper.pixelplay.presentation.components.newlook.MeltingCover
import com.theveloper.pixelplay.presentation.components.newlook.PageButton
import com.theveloper.pixelplay.presentation.components.newlook.PageColors
import com.theveloper.pixelplay.presentation.components.newlook.PageSide
import com.theveloper.pixelplay.presentation.components.newlook.PageText
import com.theveloper.pixelplay.presentation.components.newlook.PageTopGap
import com.theveloper.pixelplay.presentation.components.newlook.WideName
import com.theveloper.pixelplay.presentation.components.newlook.rememberWideName
import com.theveloper.pixelplay.presentation.components.player.newlook.PlayerGroundMath
import com.theveloper.pixelplay.utils.resolvePlaylistCoverContentColor

/** What stands over a list of songs. */
@Immutable
internal data class SongsHead(
    val name: String,
    val coverUri: String?,
    /** In bold, first in the line under the name: the artist, where the list comes from. */
    val by: String? = null,
    /** The rest of that line, "2015 · 13 songs · 51 min". */
    val line: String = "",
    /** A few words about the list, under the buttons. The first ones, up to [noteLead], in bold. */
    val noteLead: String = "",
    val note: String? = null,
    /** In place of a cover. */
    val sign: SongsSign = SongsSign(),
    /** Nothing is known yet: no sign either, it would only flash. */
    val isReading: Boolean = false,
)

/** What a list without a picture shows: the colour and the icon its owner gave it, or a [plain] one. */
@Immutable
internal data class SongsSign(val color: Int? = null, val icon: ImageVector? = null, @DrawableRes val plain: Int = R.drawable.player_queue_music_24)

private val LineHeight = SongsHeadMath.LINE.dp

/** No cover needs to be read larger than this, however wide the window is. */
private const val MAX_PICTURE_PX = 1600

/**
 * The cover that melts into the page, the name in the player's stretched letters, one line about the list,
 * and what can be done with all of it. It scrolls away with the songs.
 *
 * The name stands on one line for every album; a second line grows upwards and the cover melts earlier.
 *
 * @param topPadding the status bar.
 * @param startPadding and [endPadding] what a cutout takes from the sides.
 * @param topButtons at the upper right corner. The arrow back is there anyway, unless [showTop] is false.
 */
@Composable
internal fun SongsHeader(
    head: SongsHead,
    cover: CoverPage,
    sizes: SongsHeadMath.Sizes,
    topPadding: Dp,
    startPadding: Dp,
    endPadding: Dp,
    onBack: () -> Unit,
    showTop: Boolean,
    topButtons: (@Composable () -> Unit)?,
    buttons: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = cover.colors
    val density = LocalDensity.current
    // Beside the arrow back they make room for what is being done, as the names of other pages do.
    val showName = showTop || sizes.pastBack == 0f
    val name = with(density) { rememberWideName(head.name, sizes.name.dp.roundToPx(), sizes.nameRoom.dp.roundToPx()) }
    Layout(
        modifier = modifier.fillMaxWidth(),
        content = {
            Box {
                val nameHeight = name?.height ?: 0
                val melt = remember(nameHeight, density.density, colors.dark) {
                    { size: Size ->
                        val stands = size.height + SongsHeadMath.NAME_UNDER_COVER * density.density
                        PlayerGroundMath.melt(
                            coverHeight = size.height,
                            titleTop = stands - nameHeight,
                            artistTop = stands + 8f * density.density,
                            density = density.density,
                            dark = colors.dark,
                            shape = SongsHeadMath.MELT,
                        )
                    }
                }
                MeltingCover(
                    uri = head.coverUri,
                    description = stringResource(R.string.album_cover_for, head.name),
                    // As wide as the window, which on its side is much more than the cover is high.
                    sidePx = with(density) { maxOf(sizes.cover.dp.roundToPx(), LocalWindowInfo.current.containerSize.width) }.coerceAtMost(MAX_PICTURE_PX),
                    melt = melt,
                    topLight = cover.ground.grounds.current?.topLight ?: if (colors.dark) 0.3f else 0.8f,
                    modifier = Modifier.fillMaxSize(),
                ) { if (!head.isReading) Sign(head.sign, colors) }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = PageSide + startPadding, end = PageSide + endPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (showTop) {
                    PageButton(R.drawable.symbol_arrow_back_24, stringResource(R.string.common_back), onBack, colors, iconSize = 26.dp, overCover = true)
                    Spacer(Modifier.weight(1f))
                    topButtons?.invoke()
                }
            }
            Box { if (showName) WideName(head.name, name, colors.title) }
            // It keeps its height, or the songs would jump.
            Box(Modifier.heightIn(min = LineHeight).then(if (showName) Modifier else Modifier.alpha(0f).clearAndSetSemantics { })) { NameLine(head, colors) }
            Box { buttons() }
            Box { if (head.note != null) Note(head.noteLead, head.note, colors) }
        },
    ) { parts, constraints ->
        val (coverPart, topPart, namePart, linePart, buttonsPart) = parts
        val notePart = parts[5]
        val width = constraints.maxWidth
        fun loose(max: Int) = Constraints(maxWidth = max.coerceAtLeast(0))
        val side = SongsHeadMath.SIDE.dp.roundToPx()
        val left = side + startPadding.roundToPx()
        val nameLeft = left + sizes.pastBack.dp.roundToPx()
        val right = (width - side - endPadding.roundToPx()).coerceAtLeast(left)
        val nameWidth = sizes.name.dp.roundToPx().coerceIn(0, (right - nameLeft).coerceAtLeast(0))
        val coverHeight = sizes.cover.dp.roundToPx()
        val stands = coverHeight + SongsHeadMath.NAME_UNDER_COVER.dp.roundToPx()

        val coverPlaced = coverPart.measure(Constraints.fixed(width, coverHeight))
        val top = topPart.measure(Constraints.fixedWidth(width))
        val namePlaced = namePart.measure(Constraints.fixedWidth(nameWidth))
        val line = linePart.measure(loose(nameWidth))
        val row = buttonsPart.measure(Constraints.fixedWidth(sizes.buttons.dp.roundToPx().coerceAtMost(right - left)))
        val note = notePart.measure(loose((right - left).coerceAtMost(MAX_NOTE.roundToPx())))

        val lineTop = stands + SongsHeadMath.TO_LINE.dp.roundToPx()
        val lineEnd = lineTop + line.height
        // Beside the name they end with one line of the text, however many it has: large text must not push them down.
        val rowTop = if (sizes.besides) lineTop + LineHeight.roundToPx() - row.height else lineEnd + sizes.toButtons.dp.roundToPx()
        val noteTop = maxOf(lineEnd, rowTop + row.height) + if (note.height > 0) 14.dp.roundToPx() else 0
        // The gap of the list comes on top.
        val height = noteTop + note.height + sizes.below.dp.roundToPx()
        layout(width, height) {
            coverPlaced.place(0, 0)
            top.place(0, (topPadding + PageTopGap).roundToPx())
            namePlaced.placeRelative(nameLeft, stands - namePlaced.height)
            line.placeRelative(nameLeft, lineTop)
            row.placeRelative(if (sizes.besides) right - row.width else left, rowTop)
            note.placeRelative(left, noteTop)
        }
    }
}

private val MAX_NOTE = 560.dp

@Composable
private fun NameLine(head: SongsHead, colors: PageColors) {
    val strong = colors.target.onSurface
    val text = remember(head.by, head.line, strong) {
        buildAnnotatedString {
            if (!head.by.isNullOrBlank()) withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = strong)) { append(head.by) }
            if (!head.by.isNullOrBlank() && head.line.isNotEmpty()) append(" · ")
            append(head.line)
        }
    }
    BasicText(text, style = PageText.NameLine, color = colors.quiet, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

@Composable
private fun Note(lead: String, words: String, colors: PageColors) {
    val strong = colors.target.onSurface
    val text = remember(lead, words, strong) {
        buildAnnotatedString {
            if (lead.isNotEmpty()) {
                withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = strong)) { append(lead) }
                append(' ')
            }
            append(words)
        }
    }
    BasicText(text, style = PageText.Subtitle, color = colors.quiet)
}

@Composable
private fun Sign(sign: SongsSign, colors: PageColors) {
    val fill = sign.color?.let { Color(it) }
    val ink = remember(sign.color, colors) {
        val own = sign.color?.let { resolvePlaylistCoverContentColor(it, colors.target) }
        ColorProducer { own ?: colors.onBox() }
    }
    Box(
        modifier = Modifier.fillMaxSize().drawBehind { drawRect(fill ?: colors.box()) },
        // Above the middle: the lower part is behind the name.
        contentAlignment = BiasAlignment(0f, -0.2f),
    ) {
        val painter = if (sign.icon != null) rememberVectorPainter(sign.icon) else painterResource(sign.plain)
        Icon(painter, tint = ink, contentDescription = null, modifier = Modifier.size(112.dp))
    }
}
