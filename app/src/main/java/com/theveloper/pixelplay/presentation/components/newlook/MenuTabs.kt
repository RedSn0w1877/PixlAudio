package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import com.theveloper.pixelplay.presentation.components.player.newlook.everyFrame
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import kotlin.math.max
import kotlin.math.roundToInt

private val PillInset = 6.dp

/** The two spots reach this far into one another: the pill is wider than its share of the track. */
private val Overlap = 4.dp
private val IconSize = 24.dp
private val IconGap = 8.dp
private val LeastSide = 10.dp
private val SmallestName = 11.dp

/** From here on a menu that curls up shows nothing but the sign of the open page. */
private const val GoneAt = 0.35f

/**
 * Where the tabs of the menu bar stand: all equally wide, with icon and name. In px from the start of
 * the track, its right edge when mirrored.
 */
internal class MenuPlaces(track: Float, private val inset: Float, overlap: Float, val count: Int) {
    /** One tab, and the pill at rest. */
    val width: Float = max(0f, (track - 2f * inset + (count - 1) * overlap) / count.coerceAtLeast(1))
    private val step = width - overlap

    /** 1.5 is half way between the second and the third. The pill may look past the ends by a hair when it lands. */
    fun start(position: Float): Float = inset + step * position.coerceIn(-SWING, max(0, count - 1) + SWING)
    fun end(position: Float): Float = start(position) + width

    private companion object {
        const val SWING = 0.02f
    }
}

/**
 * The pages of the menu bar: a filled pill lies under the one that is open and glides to the next, its
 * front end ahead, as in the slider of the library. Everything is drawn in one place that reads the
 * pill's place while drawing, so its way composes nothing, and no frame is asked for while it rests.
 *
 * @param shown how much of the pill is there, 0 to 1, read while drawing. None of it while a page is open
 *   that has no tab; [isShown] says where that is going.
 * @param fold curls all of it up: only the sign of the open page is left, in the middle of a ball.
 * @param names false in the compact bar: only the icons are shown. TalkBack says the names all the same.
 */
@Composable
internal fun MenuTabs(
    tabs: List<SliderTab>,
    selected: Int,
    shown: () -> Float,
    isShown: Boolean,
    colors: PageColors,
    names: Boolean,
    enabled: Boolean,
    onTap: (Int) -> Unit,
    modifier: Modifier = Modifier,
    fold: BarFold? = null,
) {
    val pill = remember { SliderPill(selected.toFloat()) }
    // The two ends, for drawing. Written by the frame loop only.
    val pillStart = remember { mutableFloatStateOf(pill.start) }
    val pillEnd = remember { mutableFloatStateOf(pill.end) }
    val reduceMotion by rememberUpdatedState(rememberReduceMotion())
    val currentShown by rememberUpdatedState(shown)
    LaunchedEffect(pill, selected) {
        val goal = selected.toFloat()
        // Nobody saw where it was: it comes up where it is wanted.
        val jumps = reduceMotion || currentShown() < 0.5f
        everyFrame { seconds ->
            val moves = if (jumps) { pill.jump(goal); false } else pill.step(goal, seconds, held = false)
            pillStart.floatValue = pill.start
            pillEnd.floatValue = pill.end
            moves
        }
    }

    val style = PageText.tab()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    // The plain icon on the track and the filled one inside the pill move as one.
    val motions = tabs.map { rememberIconMotion() }
    val icons = tabs.mapIndexed { i, tab -> movingIcon(tab.icon, motions[i]) }
    val iconsOn = tabs.mapIndexed { i, tab -> movingIcon(tab.iconOn, motions[i]) }
    val shownTab by rememberUpdatedState(selected)
    Box(modifier.selectableGroup()) {
        Spacer(
            Modifier.matchParentSize().drawWithCache {
                if (size.isEmpty() || tabs.isEmpty()) return@drawWithCache onDrawBehind { }
                val places = MenuPlaces(size.width, PillInset.toPx(), Overlap.toPx(), tabs.size)
                val room = places.width - (IconSize + IconGap + LeastSide * 2).toPx()
                val words = if (names) fitting(tabs.map { it.name }, room.toInt(), SmallestName.toPx(), this, measurer, style) else null
                val inset = PillInset.toPx()
                val round = CornerRadius(size.height / 2f - inset)
                val shape = Path()
                val mirrored = layoutDirection == LayoutDirection.Rtl
                val off = TintCache()
                val on = TintCache()
                onDrawBehind {
                    val curl = fold?.menu ?: 0f
                    val stays = shownTab
                    drawTabs(places, words, icons, colors.onBox(), off, mirrored, curl, stays)
                    val there = shown().coerceIn(0f, 1f)
                    if (there <= 0f) return@onDrawBehind
                    val start = BarFold.mix(places.start(pillStart.floatValue), inset, curl)
                    val end = max(BarFold.mix(places.end(pillEnd.floatValue), size.height - inset, curl), start + 2f * round.x)
                    val left = if (mirrored) size.width - end else start
                    val body = Rect(left, inset, left + end - start, size.height - inset)
                    drawRoundRect(colors.accent(), body.topLeft, body.size, round, alpha = there)
                    shape.rewind()
                    shape.addRoundRect(RoundRect(body, round))
                    clipPath(shape) { drawTabs(places, words, iconsOn, colors.onAccent().let { it.copy(alpha = it.alpha * there) }, on, mirrored, curl, stays) }
                }
            }
        )
        if (fold != null && fold.isFolded) {
            Ball(fold, colors)
        } else {
            MenuTouches(tabs, if (isShown) selected else -1, colors, enabled, onTap = { i ->
                motions[i].play()
                onTap(i)
            })
        }
    }
}

/** Curled up, the whole menu is one thing to tap: it opens again. */
@Composable
private fun BoxScope.Ball(fold: BarFold, colors: PageColors) {
    val name = stringResource(R.string.nav_bar_open_menu)
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier
            .align(Alignment.CenterStart)
            .fillMaxHeight()
            .aspectRatio(1f, matchHeightConstraintsFirst = true)
            .clickable(
                interactionSource = null,
                indication = remember(colors) { ripple(color = colors.onBox) },
                role = Role.Button,
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                fold.open()
            }
            .semantics { contentDescription = name }
    )
}

/**
 * If one name does not fit its spot, all of them get smaller letters, or they would not look like equals.
 * Dots only come where even the [smallest] letters are too wide.
 */
private fun fitting(
    names: List<String>,
    room: Int,
    smallest: Float,
    density: Density,
    measurer: TextMeasurer,
    style: TextStyle,
): List<TextLayoutResult> = with(density) {
    val natural = names.map { measurer.measure(it, style, maxLines = 1, softWrap = false) }
    val widest = natural.maxOf { it.size.width }
    if (widest <= room) return natural
    val size = max(style.fontSize.toPx() * room / widest * 0.98f, smallest)
    val smaller = style.copy(fontSize = size.toSp())
    names.map { measurer.measure(it, smaller, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = max(0, room))) }
}

/**
 * All icons and names in one colour. It runs twice: for the track, and once more inside the pill.
 *
 * With [curl] the sign of the tab that [stays] glides into the middle of the ball, and the rest is gone
 * before the edge gets there.
 */
private fun DrawScope.drawTabs(
    places: MenuPlaces,
    names: List<TextLayoutResult>?,
    icons: List<Painter>,
    color: Color,
    tint: TintCache,
    mirrored: Boolean,
    curl: Float,
    stays: Int,
) {
    val icon = Size(IconSize.toPx(), IconSize.toPx())
    val gap = IconGap.toPx()
    val filter = tint.of(color)
    val rest = (1f - curl / GoneAt).coerceIn(0f, 1f)
    for (i in icons.indices) {
        if (rest <= 0f && i != stays) continue
        val name = names?.get(i)
        val content = icon.width + if (name == null) 0f else gap + name.size.width
        val open = places.start(i.toFloat()) + (places.width - content) / 2f
        val start = if (curl == 0f) open else BarFold.mix(open, (size.height - icon.width) / 2f, curl)
        translate(if (mirrored) size.width - start - icon.width else start, (size.height - icon.height) / 2f) {
            with(icons[i]) { draw(icon, alpha = if (i == stays) 1f else rest, colorFilter = filter) }
        }
        if (name == null || rest <= 0f) continue
        val nameStart = start + icon.width + gap
        drawText(name, if (rest < 1f) color.copy(alpha = color.alpha * rest) else color, Offset(if (mirrored) size.width - nameStart - name.size.width else nameStart, (size.height - name.size.height) / 2f))
    }
}

/** What is there to touch and to read out, over the drawn tabs. */
@Composable
private fun MenuTouches(tabs: List<SliderTab>, selected: Int, colors: PageColors, enabled: Boolean, onTap: (Int) -> Unit) {
    val currentTap by rememberUpdatedState(onTap)
    Layout(
        content = {
            tabs.forEachIndexed { i, tab ->
                // No ripple: the pill that comes is the answer. Only a keyboard needs a sign.
                val focus = remember { MutableInteractionSource() }
                val focused = focus.collectIsFocusedAsState()
                Box(
                    Modifier
                        .clickable(
                            interactionSource = focus,
                            indication = null,
                            enabled = enabled,
                            role = Role.Tab,
                            onClick = { currentTap(i) },
                        )
                        .semantics {
                            contentDescription = tab.name
                            this.selected = i == selected
                        }
                        .padding(vertical = PillInset)
                        .drawBehind {
                            if (focused.value) drawRoundRect(colors.title(), cornerRadius = CornerRadius(size.height / 2f), style = Stroke(2.dp.toPx()))
                        }
                )
            }
        },
    ) { measurables, constraints ->
        val places = MenuPlaces(constraints.maxWidth.toFloat(), PillInset.toPx(), 0f, measurables.size)
        val placeables = measurables.map { it.measure(Constraints.fixed(places.width.roundToInt(), constraints.maxHeight)) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, it -> it.placeRelative(places.start(i.toFloat()).roundToInt(), 0) }
        }
    }
}
