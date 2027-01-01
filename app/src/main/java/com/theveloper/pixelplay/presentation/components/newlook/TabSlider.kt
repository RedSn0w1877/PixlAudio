package com.theveloper.pixelplay.presentation.components.newlook

import androidx.annotation.DrawableRes
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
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
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import com.theveloper.pixelplay.presentation.components.player.newlook.everyFrame
import com.theveloper.pixelplay.presentation.components.redesign.PillMotion
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.first

/** One tab: its name, and its icon, filled while the pill is on it. */
@Immutable
internal data class SliderTab(val name: String, @DrawableRes val icon: Int, @DrawableRes val iconOn: Int = icon)

/** What a [TabSlider] moves, and where that stands. A pager's is [rememberPagerSlide]. */
@Stable
internal interface SliderPages {
    /** Where the pages stand by now; 1.5 is half way between the second and the third. */
    val position: Float

    /** Where the pill is going. */
    val goal: Float

    /** True while a finger moves the slider or the pages: the pill keeps up instead of travelling. */
    val held: Boolean
    fun goTo(index: Int)
    fun grab()

    /** The finger has moved the slider to [position]. */
    fun drag(position: Float)
    fun letGo(index: Int)
}

internal val TabSliderHeight = 52.dp
private val PillInset = 4.dp
private val IconSize = 22.dp
private val IconGap = 6.dp

/** Beside icon and name, inside the pill. */
private val PillSide = 9.dp
private val LeastWide = 110.dp

/** In the approved six tabs every icon has 48. Longer names may take a little of that. */
private val LeastNarrow = 44.dp

/** A frame's share of a slider that stands still. */
private const val STILL = 0.001f

/**
 * The tabs of a page as one slider: a track, and a pill that glides over it. A tap sends the pill to a
 * tab, a finger anywhere on the track carries it along, and the pages move with it. Only the tab under
 * the pill shows its name, so all of them fit.
 *
 * Everything is drawn in one place that reads the positions while drawing: a moving slider composes
 * nothing. The frame loop sleeps while the pill stands still.
 *
 * @param selected the tab TalkBack calls selected.
 * @param onLongPress what holding a tab does, with its name for TalkBack.
 */
@Composable
internal fun TabSlider(
    tabs: List<SliderTab>,
    selected: Int,
    pages: SliderPages,
    colors: PageColors,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    onLongPress: (() -> Unit)? = null,
    onLongPressLabel: String? = null,
) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val currentPages by rememberUpdatedState(pages)
    val pill = remember { SliderPill(Snapshot.withoutReadObservation { pages.position }) }
    // The two ends, for drawing. Written by the frame loop only.
    val pillStart = remember { mutableFloatStateOf(pill.start) }
    val pillEnd = remember { mutableFloatStateOf(pill.end) }
    val show = remember(pill) {
        {
            pillStart.floatValue = pill.start
            pillEnd.floatValue = pill.end
        }
    }

    LaunchedEffect(pill, reduceMotion) {
        while (true) {
            snapshotFlow { currentPages.goal }.first { abs(it - pill.start) > STILL || abs(it - pill.end) > STILL }
            var tab = pill.end.roundToInt()
            everyFrame { seconds ->
                val goal = currentPages.goal
                val moves = if (reduceMotion) { pill.jump(goal); false } else pill.step(goal, seconds, currentPages.held)
                show()
                val now = goal.roundToInt()
                if (now != tab && currentPages.held) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                tab = now
                moves
            }
        }
    }

    // The tabs have another order: the one under the pill stands somewhere else, but nothing has travelled.
    OnChange(tabs) {
        withFrameNanos { }
        pill.jump(currentPages.goal)
        show()
    }

    val nameStyle = PageText.tab()
    val measurer = rememberTextMeasurer(cacheSize = 0)
    // The plain icon on the track and the filled one inside the pill move as one.
    val motions = tabs.map { key(it.icon) { rememberIconMotion() } }
    val icons = tabs.mapIndexed { i, tab -> movingIcon(tab.icon, motions[i]) }
    val iconsOn = tabs.mapIndexed { i, tab -> movingIcon(tab.iconOn, motions[i]) }
    val laidOut = remember(tabs, nameStyle, density) { SliderLayout(tabs, measurer, nameStyle) }
    val currentLayout by rememberUpdatedState(laidOut)

    Box(
        modifier
            .fillMaxWidth()
            .height(TabSliderHeight)
            .pointerInput(rtl) {
                val direction = if (rtl) -1f else 1f
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() } ?: return@awaitEachGesture
                    val places = currentLayout.places(size.width.toFloat(), this)
                    val last = (places.count - 1).toFloat()
                    val from = Snapshot.withoutReadObservation { currentPages.position }
                    fun at(x: Float) = (from + (x - slop.position.x) / places.narrow * direction).coerceIn(0f, last)
                    val tracker = VelocityTracker()
                    tracker.addPosition(slop.uptimeMillis, slop.position)
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    currentPages.grab()
                    var position = from
                    val finished = horizontalDrag(slop.id) { change ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        position = at(change.position.x)
                        currentPages.drag(position)
                    }
                    val speed = if (finished) tracker.calculateVelocity().x / places.narrow * direction else 0f
                    currentPages.letGo(PillMotion.snapTarget(position, speed, places.count))
                }
            }
            .selectableGroup(),
    ) {
        Spacer(
            Modifier.matchParentSize().drawWithCache {
                if (size.isEmpty() || tabs.isEmpty()) return@drawWithCache onDrawBehind { }
                val places = laidOut.places(size.width, this)
                val names = laidOut.names(places, this)
                val round = CornerRadius(size.height / 2f)
                val inset = PillInset.toPx()
                val pillRound = CornerRadius(size.height / 2f - inset)
                val pillPath = Path()
                val mirrored = layoutDirection == LayoutDirection.Rtl
                val off = TintCache()
                val on = TintCache()
                onDrawBehind {
                    drawRoundRect(colors.off(), cornerRadius = round)
                    val position = currentPages.position.coerceIn(0f, (tabs.size - 1).toFloat())
                    drawTabs(places, names, icons, position, colors.onOff(), off, mirrored)
                    val start = places.pillStart(pillStart.floatValue)
                    val end = max(places.pillEnd(pillEnd.floatValue), start + 2f * pillRound.x)
                    val left = if (mirrored) size.width - end else start
                    val body = Rect(left, inset, left + end - start, size.height - inset)
                    drawRoundRect(colors.accent(), body.topLeft, body.size, pillRound)
                    pillPath.rewind()
                    pillPath.addRoundRect(RoundRect(body, pillRound))
                    clipPath(pillPath) { drawTabs(places, names, iconsOn, position, colors.onAccent(), on, mirrored) }
                }
            }
        )
        TabTouches(tabs, selected, laidOut, colors, onTap = {
            motions[it].play()
            currentPages.goTo(it)
        }, onLongPress, onLongPressLabel)
    }
}

/** All icons and names in one colour. It runs twice: for the track, and once more inside the pill. */
private fun DrawScope.drawTabs(
    places: SliderPlaces,
    names: List<TextLayoutResult>,
    icons: List<Painter>,
    position: Float,
    color: Color,
    tint: TintCache,
    mirrored: Boolean,
) {
    val icon = Size(IconSize.toPx(), IconSize.toPx())
    val gap = IconGap.toPx()
    val filter = tint.of(color)
    for (i in icons.indices) {
        val open = places.openness(i, position)
        val name = names[i]
        val shown = name.size.width * open
        val width = places.width(i, position)
        val content = icon.width + gap * open + shown
        val start = places.start(i, position) + (width - content) / 2f
        val iconLeft = if (mirrored) size.width - start - icon.width else start
        translate(iconLeft, (size.height - icon.height) / 2f) {
            with(icons[i]) { draw(icon, colorFilter = filter) }
        }
        // The name only comes in over the second half of the way.
        val alpha = open * 2f - 1f
        if (alpha <= 0f) continue
        val nameStart = start + icon.width + gap * open
        val nameLeft = if (mirrored) size.width - nameStart - shown else nameStart
        clipRect(nameLeft, 0f, nameLeft + shown, size.height) {
            val textLeft = if (mirrored) nameLeft + shown - name.size.width else nameLeft
            drawText(name, color, Offset(textLeft, (size.height - name.size.height) / 2f), alpha)
        }
    }
}

/** The names measured, and with them where everything stands. Kept until the tabs or the width change. */
private class SliderLayout(
    private val tabs: List<SliderTab>,
    private val measurer: TextMeasurer,
    private val style: TextStyle,
) {
    private val natural = tabs.map { line(it.name) }
    private var forWidth = -1f
    private lateinit var kept: SliderPlaces

    private fun line(text: String, room: Int = Constraints.Infinity, letters: TextStyle = style) =
        measurer.measure(text, letters, overflow = TextOverflow.Ellipsis, maxLines = 1, constraints = Constraints(maxWidth = room))

    fun places(width: Float, density: Density): SliderPlaces = with(density) {
        if (forWidth != width) {
            val longest = natural.maxOfOrNull { it.size.width } ?: 0
            val beside = (IconSize + IconGap + PillSide * 2).toPx()
            kept = SliderPlaces.fit(
                room = width - 2f * PillInset.toPx(),
                inset = PillInset.toPx(),
                count = tabs.size,
                wish = longest + beside,
                leastWide = LeastWide.toPx(),
                leastNarrow = LeastNarrow.toPx(),
            )
            forWidth = width
        }
        kept
    }

    /** A name that does not fit its spot gets smaller letters, and if that is not enough, dots. */
    fun names(places: SliderPlaces, density: Density): List<TextLayoutResult> = with(density) {
        val room = (places.wide - (IconSize + IconGap + PillSide * 2).toPx()).toInt().coerceAtLeast(0)
        natural.mapIndexed { i, name ->
            if (name.size.width <= room) name else line(tabs[i].name, room, style.copy(fontSize = style.fontSize * max(room.toFloat() / name.size.width * 0.98f, 0.8f)))
        }
    }
}

/** One filter per colour: a frame at rest makes none. */
internal class TintCache {
    private var color = Color.Unspecified
    private var filter: ColorFilter? = null
    fun of(next: Color): ColorFilter {
        filter?.let { if (color == next) return it }
        color = next
        return ColorFilter.tint(next).also { filter = it }
    }
}

/** What is there to touch and to read out, over the drawn tabs. It is laid out anew when another tab is chosen. */
@Composable
private fun TabTouches(
    tabs: List<SliderTab>,
    selected: Int,
    laidOut: SliderLayout,
    colors: PageColors,
    onTap: (Int) -> Unit,
    onLongPress: (() -> Unit)?,
    onLongPressLabel: String?,
) {
    val haptics = LocalHapticFeedback.current
    val currentTap by rememberUpdatedState(onTap)
    val currentLongPress by rememberUpdatedState(onLongPress)
    Layout(
        content = {
            tabs.forEachIndexed { i, tab ->
                // No ripple: the pill that comes is the answer, and the tabs move under it. Only a keyboard needs a sign.
                val focus = remember { MutableInteractionSource() }
                val focused = focus.collectIsFocusedAsState()
                Box(
                    Modifier
                        .padding(vertical = PillInset)
                        .drawBehind {
                            if (focused.value) drawRoundRect(colors.title(), cornerRadius = CornerRadius(size.height / 2f), style = Stroke(2.dp.toPx()))
                        }
                        .combinedClickable(
                            interactionSource = focus,
                            indication = null,
                            role = Role.Tab,
                            onLongClickLabel = onLongPressLabel,
                            onLongClick = if (onLongPress == null) null else ({ currentLongPress?.invoke() }),
                            onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                currentTap(i)
                            },
                        )
                        .semantics {
                            contentDescription = tab.name
                            this.selected = i == selected
                        }
                )
            }
        },
    ) { measurables, constraints ->
        val places = laidOut.places(constraints.maxWidth.toFloat(), this)
        val at = selected.coerceIn(0, max(0, tabs.size - 1)).toFloat()
        val placeables = measurables.mapIndexed { i, it ->
            it.measure(Constraints.fixed(places.width(i, at).roundToInt(), constraints.maxHeight))
        }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { i, it -> it.placeRelative(places.start(i, at).roundToInt(), 0) }
        }
    }
}
