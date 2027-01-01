package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.size.Size
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.SmartImage
import com.theveloper.pixelplay.presentation.components.subcomps.PlayingEqIcon
import kotlin.math.max

/** Height of a row with two lines, and of the gap to the next one: 66 from row to row. */
internal val SongRowHeight = 64.dp
internal val SongRowGap = 2.dp

internal val RowShape = RoundedCornerShape(22.dp)
internal val RowCoverSize = 52.dp
internal val RowCoverShape = RoundedCornerShape(14.dp)
internal val NotLifted: () -> Float = { 0f }

/**
 * One line of a list: a picture ([lead]), a title and a second line, and at the [end] whatever the list
 * needs there (a handle to drag, three dots, a length). It stands on the ground without a box of its own;
 * only the song that plays has one, in the page's main colour.
 *
 * It takes plain values and one [PageColors], so a list only composes the rows that really changed.
 * Keep [onClick] and the other lambdas the same objects between compositions.
 *
 * @param lift 1 while the row is carried by a finger: it gets a box and a shadow and grows a little.
 *   Read while drawing.
 * @param chosen null while nobody is choosing; else whether this one is.
 * @param playing null unless this is the song that plays; else whether there is sound, for the bars.
 * @param dimmed for a song that would not play just like that (a blocked artist).
 * @param under a third line below the second.
 * @param second may be empty: then the title stands alone.
 * @param titleLines and [secondLines] how many lines they may take. In a list of songs it is one.
 * @param leadGap from the picture to the words.
 * @param bars whether the row draws the moving bars itself, before its [end]. Else [lead] does.
 */
@Composable
internal fun PageRow(
    title: String,
    second: String,
    colors: PageColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    lift: () -> Float = NotLifted,
    chosen: Boolean? = null,
    playing: Boolean? = null,
    dimmed: Boolean = false,
    endPadding: Dp = 4.dp,
    under: (@Composable () -> Unit)? = null,
    end: (@Composable (ink: ColorProducer) -> Unit)? = null,
    shape: Shape = RowShape,
    minHeight: Dp = SongRowHeight,
    leadGap: Dp = 16.dp,
    bars: Boolean = true,
    titleLines: Int = 1,
    secondLines: Int = 1,
    lead: @Composable (ink: ColorProducer) -> Unit,
) {
    val boxed = animateFloatAsState(if (chosen == true) 1f else 0f, spring(stiffness = 700f), label = "chosen")
    val filled = rememberSwitchShare(playing != null)
    val ink = remember(colors, filled) { ColorProducer { lerp(colors.title(), colors.onAccent(), filled()) } }
    // Without a second line nothing on the fill has to stand back.
    val quietOnFill = if (second.isEmpty()) colors.onAccent else colors.onAccentQuiet
    val quiet = remember(colors, filled, quietOnFill) { ColorProducer { lerp(colors.quiet(), quietOnFill(), filled()) } }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val up = lift()
                scaleX = 1f + 0.03f * up
                scaleY = scaleX
                shadowElevation = 10.dp.toPx() * up
                this.shape = shape
                clip = true
                alpha = if (dimmed) 0.5f else 1f
            }
            .drawBehind {
                // Opaque early on the way up, or the shadow would shine through.
                val fill = max((lift() * 4f).coerceIn(0f, 1f), boxed.value)
                if (fill > 0f) drawRect(colors.box(), alpha = fill)
                val main = filled()
                if (main > 0f) drawRect(colors.accent(), alpha = main)
            }
            .combinedClickable(
                interactionSource = null,
                indication = remember(ink) { ripple(color = ink) },
                role = Role.Button,
                onLongClickLabel = onLongClickLabel,
                onLongClick = onLongClick,
                onClick = onClick,
            )
            .then(if (chosen != null) Modifier.semantics { selected = chosen } else Modifier)
            .heightIn(min = minHeight)
            .padding(start = 8.dp, end = endPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        lead(quiet)
        Column(
            modifier = Modifier.weight(1f).padding(start = leadGap, end = 4.dp, top = 6.dp, bottom = 6.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            BasicText(
                text = title,
                style = PageText.RowTitle,
                color = ink,
                maxLines = titleLines,
                overflow = TextOverflow.Ellipsis,
                // A long title of the playing song passes by a few times, then it rests.
                modifier = if (playing != null) Modifier.basicMarquee() else Modifier,
            )
            if (second.isNotEmpty()) BasicText(second, style = PageText.RowSecond, color = quiet, maxLines = secondLines, overflow = TextOverflow.Ellipsis)
            under?.invoke()
        }
        if (playing != null && bars) PlayingBars(playing, ink, Modifier.padding(horizontal = 4.dp))
        end?.invoke(quiet)
    }
}

/** One song in a list, see [PageRow]. Its cover shows whether it is chosen. */
@Composable
internal fun PageSongRow(
    title: String,
    artist: String,
    coverUri: String?,
    colors: PageColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    onLongClickLabel: String? = null,
    lift: () -> Float = NotLifted,
    chosen: Boolean? = null,
    chosenNumber: Int? = null,
    playing: Boolean? = null,
    dimmed: Boolean = false,
    endPadding: Dp = 4.dp,
    under: (@Composable () -> Unit)? = null,
    end: (@Composable (ink: ColorProducer) -> Unit)? = null,
) = PageRow(
    title = title,
    second = artist,
    colors = colors,
    onClick = onClick,
    modifier = modifier,
    onLongClick = onLongClick,
    onLongClickLabel = onLongClickLabel,
    lift = lift,
    chosen = chosen,
    playing = playing,
    dimmed = dimmed,
    endPadding = endPadding,
    under = under,
    end = end,
) {
    SongCover(coverUri, RowCoverSize, RowCoverShape, chosen, colors, chosenNumber)
}

/** Three bars that move while there is sound, and while the page they are on is seen. At rest they are short. */
@Composable
internal fun PlayingBars(moving: Boolean, ink: ColorProducer, modifier: Modifier = Modifier) {
    // Three bars of 4, 4 apart: 20 wide. The icon draws them from its left edge and keeps 8 free.
    PlayingEqIcon(
        ink = ink,
        // A layer of their own: only the bars are drawn again for every frame, not the row they are in.
        modifier = modifier.size(width = 28.dp, height = 24.dp).graphicsLayer { },
        isPlaying = moving,
        minHeightFraction = 0.4f,
        maxHeightFraction = 0.95f,
        gapFraction = 1f,
        // A row has its menu right beside them.
        restsAsBars = true,
    )
}

/**
 * 0 to 1 for something that is switched on now and then in a long list, to be read while drawing. A row
 * that never changes starts nothing for it.
 */
@Composable
internal fun rememberSwitchShare(on: Boolean): () -> Float {
    val goal = if (on) 1f else 0f
    val share = remember { mutableFloatStateOf(goal) }
    if (Snapshot.withoutReadObservation { share.floatValue } != goal) {
        LaunchedEffect(goal) { animate(share.floatValue, goal, animationSpec = spring(stiffness = 700f)) { value, _ -> share.floatValue = value } }
    }
    return remember(share) { { share.floatValue } }
}

/**
 * The cover of a row or card. While songs are being chosen it turns into the tick of its song, or into
 * its [number] where the order counts.
 */
@Composable
internal fun SongCover(uri: String?, side: Dp, shape: RoundedCornerShape, chosen: Boolean?, colors: PageColors, number: Int? = null) {
    val sidePx = with(LocalDensity.current) { side.roundToPx() }
    Box(Modifier.size(side)) {
        SmartImage(
            model = uri,
            // The title beside it says it all.
            contentDescription = null,
            shape = shape,
            modifier = Modifier.fillMaxSize(),
            targetSize = remember(sidePx) { Size(sidePx, sidePx) },
            placeHolderBackgroundColor = if (uri == null) colors.target.surfaceContainerHighest else Color.Transparent,
        )
        if (chosen != null) ChosenMark(chosen, number, shape, colors)
    }
}

/** Lies over the picture of something that can be chosen: the tick, or its place in the order. */
@Composable
internal fun BoxScope.ChosenMark(chosen: Boolean, number: Int?, shape: Shape, colors: PageColors) {
    val on = animateFloatAsState(if (chosen) 1f else 0f, spring(stiffness = 700f), label = "tick")
    Box(
        modifier = Modifier
            .matchParentSize()
            .graphicsLayer {
                alpha = on.value
                this.shape = shape
                clip = true
            }
            .drawBehind { drawRect(colors.accent()) },
        contentAlignment = Alignment.Center,
    ) {
        if (number != null) {
            BasicText(number.toString(), style = PageText.PlayingTitle, color = colors.onAccent)
        } else {
            Icon(painterResource(R.drawable.symbol_check_24), tint = colors.onAccent, contentDescription = null, modifier = Modifier.size(28.dp))
        }
    }
}
