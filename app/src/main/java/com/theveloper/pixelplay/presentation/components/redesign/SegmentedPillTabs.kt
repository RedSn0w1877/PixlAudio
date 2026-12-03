package com.theveloper.pixelplay.presentation.components.redesign

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.data.diagnostics.PerformanceMetrics
import com.theveloper.pixelplay.presentation.components.motion.FrameCheck
import com.theveloper.pixelplay.presentation.components.motion.MotionBlurMath
import com.theveloper.pixelplay.presentation.components.motion.MotionBlurSupported
import com.theveloper.pixelplay.ui.theme.FlexPresets
import com.theveloper.pixelplay.ui.theme.FlexRampText
import com.theveloper.pixelplay.ui.theme.readReduceMotion
import com.theveloper.pixelplay.ui.theme.rememberFlexRamp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sign

/*
 * Segmented track with a springy selection pill (owner item 2): Library tabs and Search filters.
 *
 *   track   48 dp, fully round, surfaceContainerHigh; tabs side by side, 4 dp in from the ends.
 *           Each tab = its label (14/20 sp, Google Sans Flex) + 16 dp each side. When all tabs
 *           fit they share the width equally (or grow by an equal share when the longest label
 *           doesn't fit an equal slot); otherwise they keep their natural width and the track
 *           scrolls sideways, keeping the pill in view (24 dp margin).
 *   pill    primary, 40 dp (48 - 2 x 4), fully round, under the labels. It chases its target
 *           (PillMotion FOLLOW spring 900 / 0.72), stretches with speed (up to +32 % wide,
 *           -7 % tall, leaning 30 % of the stretch forward), squashes on landing (SQUASH spring
 *           700 / 0.42), blurs sideways when fast (Android 13+, up to 6 dp).
 *   labels  onSurfaceVariant -> onPrimary and wght 500 / wdth 100 -> wght 720 / wdth 112 by how
 *           much of the pill is under them (5 cached Flex instances, never a font per frame).
 *
 * Gestures: drag the pill (touch down within 8 dp of it): it follows the finger, the page content
 * follows too; release snaps (fling = next tab that way). Tap a tab: the pill travels there.
 * Haptics: SegmentTick on press, SegmentFrequentTick each time the pill crosses a tab during a
 * drag or a tap's travel, Confirm when it lands. Remove animations: no stretch, squash or blur;
 * the pill jumps and fades in over 150 ms.
 *
 * Performance: one frame loop that runs only while the pill moves (asleep otherwise); the pill is
 * drawn in draw only, labels re-measure only when their Flex step changes; no allocation per frame.
 */

/** Where the pill heads and what its gestures do. */
@Stable
interface PillTabsDriver {
    /** Fractional tab index the pill heads for; read from snapshot state every frame. */
    fun target(): Float
    fun onTap(index: Int)
    fun onDragStart()
    /** [position] = fractional tab index under the finger. */
    fun onDrag(position: Float)
    fun onDragEnd(snapIndex: Int)
}

private val TravelSpec: AnimationSpec<Float> =
    spring(dampingRatio = PillMotion.TRAVEL_DAMPING, stiffness = PillMotion.TRAVEL_STIFFNESS)

/**
 * The pill and a [PagerState] share one state: the pill follows the pager's position (so swiping
 * the pages moves it live), dragging the pill scrolls the pager under the finger, a tap or a
 * release travels the pager there with the TRAVEL spring.
 */
@Stable
class PagerPillDriver internal constructor(
    private val pagerState: PagerState,
    private val scope: CoroutineScope,
    private val count: () -> Int,
) : PillTabsDriver {
    private val dragTarget = mutableFloatStateOf(0f)
    private var dragJob: Job? = null

    override fun target(): Float {
        val n = count()
        if (n <= 1) return 0f
        return (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, (n - 1).toFloat())
    }

    override fun onTap(index: Int) {
        dragJob?.cancel()
        dragJob = null
        scope.launch { pagerState.animateScrollToPage(page = index, animationSpec = TravelSpec) }
    }

    override fun onDragStart() {
        dragJob?.cancel()
        dragTarget.floatValue = target()
        dragJob = scope.launch {
            pagerState.scroll(MutatePriority.UserInput) {
                snapshotFlow { dragTarget.floatValue }.collect { t ->
                    val info = pagerState.layoutInfo
                    val pageSize = info.pageSize + info.pageSpacing
                    if (pageSize > 0) {
                        val current = pagerState.currentPage + pagerState.currentPageOffsetFraction
                        scrollBy((t - current) * pageSize)
                    }
                }
            }
        }
    }

    override fun onDrag(position: Float) {
        dragTarget.floatValue = position
    }

    override fun onDragEnd(snapIndex: Int) {
        dragJob?.cancel()
        dragJob = null
        scope.launch { pagerState.animateScrollToPage(page = snapIndex, animationSpec = TravelSpec) }
    }
}

@Composable
fun rememberPagerPillDriver(pagerState: PagerState, count: Int): PagerPillDriver {
    val scope = rememberCoroutineScope()
    val countState = rememberUpdatedState(count)
    return remember(pagerState, scope) { PagerPillDriver(pagerState, scope) { countState.value } }
}

/**
 * The pill over a plain selection (Search filters): it follows the finger while dragged and the
 * selection changes once, on release (results don't re-filter under the finger).
 */
@Stable
class SelectionPillDriver internal constructor(initial: Int) : PillTabsDriver {
    internal val selected = mutableIntStateOf(initial)
    private var dragging by mutableStateOf(false)
    private val dragPosition = mutableFloatStateOf(initial.toFloat())
    internal var onSelect: (Int) -> Unit = {}

    override fun target(): Float = if (dragging) dragPosition.floatValue else selected.intValue.toFloat()

    override fun onTap(index: Int) {
        selected.intValue = index
        onSelect(index)
    }

    override fun onDragStart() {
        dragPosition.floatValue = selected.intValue.toFloat()
        dragging = true
    }

    override fun onDrag(position: Float) {
        dragPosition.floatValue = position
    }

    override fun onDragEnd(snapIndex: Int) {
        dragging = false
        if (snapIndex != selected.intValue) {
            selected.intValue = snapIndex
            onSelect(snapIndex)
        }
    }
}

@Composable
fun rememberSelectionPillDriver(selectedIndex: Int, onSelect: (Int) -> Unit): SelectionPillDriver {
    val driver = remember { SelectionPillDriver(selectedIndex) }
    SideEffect { driver.onSelect = onSelect }
    LaunchedEffect(selectedIndex) { driver.selected.intValue = selectedIndex }
    return driver
}

/** Tab slots laid out by the track (physical px), shared by draw, gestures and the frame loop. */
private class PillGeometry {
    var count = 0
    var lefts = FloatArray(0)
    var widths = FloatArray(0)
    var centers = FloatArray(0)
    var viewportWidth = 0
    var contentWidth = 0
    var rtl = false
    var averageWidth = 0f
    val version = mutableIntStateOf(0)

    fun ensure(n: Int) {
        if (lefts.size != n) {
            lefts = FloatArray(n)
            widths = FloatArray(n)
            centers = FloatArray(n)
        }
        count = n
    }
}

/** The pill's live state; [frame] ticks once per moving frame and is what draw / labels read. */
private class PillMotionState(start: Float) {
    val follower = SpringFollower().apply { snapTo(start) }
    val squash = SpringFollower(PillMotion.SQUASH_STIFFNESS, PillMotion.SQUASH_DAMPING)
    val frame = mutableIntStateOf(0)
    val press = Animatable(1f)
    var blurBucket by mutableIntStateOf(0)
    var alpha = 1f
    var engaged = false
    var dragging = false
    var landing = -1
    var arrived = false
    var lastTab = start.roundToInt()

    fun position(): Float {
        frame.intValue
        return follower.position
    }
}

private val PressSpring = spring<Float>(dampingRatio = 0.6f, stiffness = 1400f)
private val ReleaseSpring = spring<Float>(dampingRatio = 0.45f, stiffness = 600f)
private val LabelPressSpring = spring<Float>(dampingRatio = 0.5f, stiffness = 700f)

@Composable
fun SegmentedPillTabs(
    titles: List<String>,
    selectedIndex: Int,
    driver: PillTabsDriver,
    modifier: Modifier = Modifier,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    pillColor: Color = MaterialTheme.colorScheme.primary,
    labelColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    selectedLabelColor: Color = MaterialTheme.colorScheme.onPrimary,
    /** Space each side of a label; Search's five filters use 10 dp so they fit a phone's width. */
    slotPadding: Dp = PillMotion.SLOT_PADDING_DP.dp,
) {
    val count = titles.size
    val context = LocalContext.current
    val density = LocalDensity.current
    val view = LocalView.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val reduceMotion = remember(context) { readReduceMotion(context) }
    val currentDriver by rememberUpdatedState(driver)
    val countState = rememberUpdatedState(count)
    val selectedState = rememberUpdatedState(selectedIndex)

    val ramp = rememberFlexRamp(
        baseStyle = RedesignType.Label,
        from = FlexPresets.NavLabel,
        to = FlexPresets.NavLabelSelected,
        steps = 5,
    )
    val measurer = rememberTextMeasurer(cacheSize = 2)
    // Natural slot widths measured once per titles at the widest (selected) cut, so a label
    // changing weight under the pill never moves the slots.
    val labelWidths = remember(titles, ramp, density) {
        val style = ramp.styleAt(ramp.steps - 1)
        FloatArray(count) { measurer.measure(titles[it], style, maxLines = 1).size.width.toFloat() }
    }
    val geometry = remember { PillGeometry() }
    val motion = remember { PillMotionState(driver.target()) }
    val scroll = rememberScrollState()
    val hitArea = remember { FloatArray(2) }
    val drawArea = remember { FloatArray(2) }
    val blurEffects: Array<RenderEffect?>? = remember(density, reduceMotion) {
        if (!MotionBlurSupported || reduceMotion) null
        else Array(MotionBlurMath.PILL_MAX_BUCKET + 1) { b ->
            if (b == 0) null
            else with(density) { BlurEffect(MotionBlurMath.radiusDp(b).dp.toPx(), 0f, TileMode.Decal) }
        }
    }

    // The frame loop: asleep until the target moves away from the pill, then steps the springs
    // every frame until everything has settled.
    LaunchedEffect(motion, reduceMotion) {
        val refresh = view.display?.refreshRate ?: 60f
        val tmp = FloatArray(2)
        while (true) {
            snapshotFlow { currentDriver.target() }.first {
                abs(it - motion.follower.position) > PillMotion.SETTLE_POSITION
            }
            var lastTime = withFrameNanos { it }
            var frames = 0L
            while (true) {
                val now = withFrameNanos { it }
                val interval = now - lastTime
                lastTime = now
                frames++
                if (FrameCheck.isLongFrame(interval, refresh)) {
                    PerformanceMetrics.recordTiming(PerformanceMetrics.Timings.MOTION_LONG_FRAME, interval / 1_000_000)
                }
                val dt = interval / 1e9f
                val n = countState.value
                val target = currentDriver.target()
                val previous = motion.follower.position
                if (reduceMotion) {
                    if (abs(target - previous) > 0.5f) motion.alpha = 0f
                    motion.follower.snapTo(target)
                    motion.alpha = (motion.alpha + dt / PillMotion.REDUCED_FADE_SECONDS).coerceAtMost(1f)
                } else {
                    motion.follower.step(target, dt)
                    motion.squash.step(0f, dt)
                }
                val position = motion.follower.position
                PillMotion.interpolateSlot(position, geometry.lefts, geometry.widths, geometry.count.coerceAtMost(n), tmp)
                val speedDp = abs(motion.follower.velocity) * tmp[1] / density.density

                val tab = PillMotion.nearestTab(position, n)
                if (tab != motion.lastTab) {
                    motion.lastTab = tab
                    if (motion.engaged) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                }
                if (motion.engaged && motion.landing >= 0 && !motion.arrived &&
                    PillMotion.arrived(previous, position, motion.landing)
                ) {
                    motion.arrived = true
                    haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    if (!reduceMotion) motion.squash.velocity += PillMotion.arrivalSquashKick(speedDp)
                }
                val bucket = if (blurEffects == null) 0 else MotionBlurMath.bucketFor(
                    speedDp,
                    MotionBlurMath.PILL_MIN_SPEED_DP_PER_S,
                    MotionBlurMath.PILL_FULL_SPEED_DP_PER_S,
                    MotionBlurMath.PILL_MAX_BUCKET,
                )
                if (bucket != motion.blurBucket) motion.blurBucket = bucket

                val settled = motion.follower.isSettled(target) &&
                    motion.squash.isSettled(0f) && motion.alpha >= 1f
                if (settled) {
                    motion.follower.snapTo(target)
                    motion.squash.snapTo(0f)
                    motion.blurBucket = 0
                    if (!motion.dragging) motion.engaged = false
                }
                motion.frame.intValue++
                if (settled) break
            }
            PerformanceMetrics.increment(PerformanceMetrics.Counters.MOTION_FRAMES, frames)
        }
    }

    // Keep the pill's tab (and a bit of its neighbour) in view when the tabs overflow.
    LaunchedEffect(scroll, geometry) {
        snapshotFlow {
            geometry.version.intValue
            PillMotion.nearestTab(currentDriver.target(), geometry.count)
        }.distinctUntilChanged().collect { i ->
            if (scroll.maxValue == 0 || i !in 0 until geometry.count) return@collect
            val viewport = geometry.viewportWidth.toFloat()
            val content = geometry.contentWidth.toFloat()
            val margin = with(density) { 24.dp.toPx() }
            val l = geometry.lefts[i]
            val r = l + geometry.widths[i]
            val visibleStart = if (geometry.rtl) content - viewport - scroll.value else scroll.value.toFloat()
            val newStart = when {
                l - margin < visibleStart -> l - margin
                r + margin > visibleStart + viewport -> r + margin - viewport
                else -> return@collect
            }
            val value = if (geometry.rtl) content - viewport - newStart else newStart
            scroll.animateScrollTo(value.roundToInt().coerceIn(0, scroll.maxValue))
        }
    }

    Layout(
        modifier = modifier
            .height(PillMotion.TRACK_HEIGHT_DP.dp)
            .clip(CircleShape)
            .background(trackColor)
            .layout { measurable, constraints ->
                // The viewport the tabs share (horizontalScroll measures its content unbounded).
                if (constraints.hasBoundedWidth) geometry.viewportWidth = constraints.maxWidth
                val placeable = measurable.measure(constraints)
                layout(placeable.width, placeable.height) { placeable.place(0, 0) }
            }
            .horizontalScroll(scroll)
            .pointerInput(reduceMotion) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val n = geometry.count
                    if (n == 0) return@awaitEachGesture
                    PillMotion.interpolateSlot(motion.follower.position, geometry.lefts, geometry.widths, n, hitArea)
                    val reach = 8.dp.toPx()
                    val x = down.position.x
                    if (x < hitArea[0] - reach || x > hitArea[0] + hitArea[1] + reach) return@awaitEachGesture
                    val grab = x - (hitArea[0] + hitArea[1] / 2f)
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    if (!reduceMotion) scope.launch { motion.press.animateTo(PillMotion.PRESS_SCALE, PressSpring) }
                    val slop = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                    if (slop == null) {
                        scope.launch { motion.press.animateTo(1f, ReleaseSpring) }
                        return@awaitEachGesture
                    }
                    motion.engaged = true
                    motion.dragging = true
                    motion.landing = -1
                    currentDriver.onDragStart()
                    val tracker = VelocityTracker()
                    tracker.addPosition(slop.uptimeMillis, slop.position)
                    var dragPosition = PillMotion.indexAtX(slop.position.x - grab, geometry.centers, geometry.count)
                    currentDriver.onDrag(dragPosition)
                    val completed = horizontalDrag(slop.id) { change ->
                        change.consume()
                        tracker.addPosition(change.uptimeMillis, change.position)
                        dragPosition = PillMotion.indexAtX(change.position.x - grab, geometry.centers, geometry.count)
                        currentDriver.onDrag(dragPosition)
                    }
                    val avg = geometry.averageWidth
                    val direction = if (geometry.rtl) -1f else 1f
                    val velocityTabs = if (completed && avg > 0f) tracker.calculateVelocity().x / avg * direction else 0f
                    val snap = PillMotion.snapTarget(dragPosition, velocityTabs, geometry.count)
                    motion.dragging = false
                    motion.landing = snap
                    motion.arrived = false
                    currentDriver.onDragEnd(snap)
                    scope.launch { motion.press.animateTo(1f, ReleaseSpring) }
                }
            }
            .selectableGroup(),
        content = {
            // The pill: its own layer (for the sideways blur), drawn in draw only.
            Spacer(
                Modifier
                    .graphicsLayer {
                        renderEffect = blurEffects?.getOrNull(motion.blurBucket)
                    }
                    .drawBehind {
                        geometry.version.intValue
                        val position = motion.position()
                        val n = geometry.count
                        if (n == 0) return@drawBehind
                        PillMotion.interpolateSlot(position, geometry.lefts, geometry.widths, n, drawArea)
                        val left = drawArea[0]
                        val w = drawArea[1]
                        val inset = PillMotion.PILL_INSET_DP.dp.toPx()
                        val velocity = motion.follower.velocity
                        val stretch = if (reduceMotion) 0f else PillMotion.stretchFraction(abs(velocity) * w / this.density)
                        val squash = motion.squash.position.coerceIn(-PillMotion.SQUASH_MAX, PillMotion.SQUASH_MAX)
                        val press = motion.press.value
                        val pw = w * PillMotion.widthScale(stretch, squash) * press
                        val ph = (size.height - inset * 2f) * PillMotion.heightScale(stretch, squash) * press
                        // Lean into the direction of travel: the stretch grows mostly forward.
                        val physicalDirection = sign(velocity) * (if (geometry.rtl) -1f else 1f)
                        val cx = left + w / 2f + (pw - w * press) * 0.3f * physicalDirection
                        val cy = size.height / 2f
                        drawRoundRect(
                            color = pillColor,
                            topLeft = Offset(cx - pw / 2f, cy - ph / 2f),
                            size = Size(pw, ph),
                            cornerRadius = CornerRadius(ph / 2f, ph / 2f),
                            alpha = motion.alpha,
                        )
                    }
            )
            titles.forEachIndexed { index, title ->
                PillTabSlot(
                    title = title,
                    index = index,
                    selected = index == selectedIndex,
                    selectedState = selectedState,
                    ramp = ramp,
                    position = motion::position,
                    labelColor = labelColor,
                    selectedLabelColor = selectedLabelColor,
                    reduceMotion = reduceMotion,
                    onClick = {
                        if (abs(currentDriver.target() - index) > 0.01f) {
                            motion.engaged = true
                            motion.landing = index
                            motion.arrived = false
                        }
                        currentDriver.onTap(index)
                    },
                )
            }
        },
    ) { measurables, constraints ->
        val n = measurables.size - 1
        val inset = PillMotion.PILL_INSET_DP.dp.roundToPx()
        val padding = slotPadding.toPx()
        val height = if (constraints.hasBoundedHeight) constraints.maxHeight else PillMotion.TRACK_HEIGHT_DP.dp.roundToPx()
        geometry.ensure(n)
        var natural = 0f
        var widest = 0f
        for (i in 0 until n) {
            val w = (labelWidths.getOrElse(i) { 0f }) + padding * 2f
            geometry.widths[i] = w
            natural += w
            widest = max(widest, w)
        }
        val viewport = if (geometry.viewportWidth > 0) geometry.viewportWidth else (natural + inset * 2).roundToInt()
        val available = (viewport - inset * 2).toFloat()
        if (n > 0) {
            if (available / n >= widest) {
                for (i in 0 until n) geometry.widths[i] = available / n
            } else if (natural <= available) {
                val share = (available - natural) / n
                for (i in 0 until n) geometry.widths[i] += share
            }
        }
        var total = 0
        val intWidths = IntArray(n) { geometry.widths[it].roundToInt().also { w -> total += w } }
        val contentWidth = max(viewport, total + inset * 2)
        val pill = measurables[0].measure(Constraints.fixed(contentWidth, height))
        val slots = Array(n) { i -> measurables[i + 1].measure(Constraints.fixed(intWidths[i], height)) }
        val rtl = layoutDirection == LayoutDirection.Rtl
        var changed = geometry.contentWidth != contentWidth || geometry.rtl != rtl
        var x = inset
        for (i in 0 until n) {
            val w = intWidths[i]
            val physicalLeft = (if (rtl) contentWidth - x - w else x).toFloat()
            if (geometry.lefts[i] != physicalLeft || geometry.widths[i] != w.toFloat()) changed = true
            geometry.lefts[i] = physicalLeft
            geometry.widths[i] = w.toFloat()
            geometry.centers[i] = physicalLeft + w / 2f
            x += w
        }
        geometry.contentWidth = contentWidth
        geometry.rtl = rtl
        geometry.averageWidth = if (n > 0) total.toFloat() / n else 0f
        if (changed) geometry.version.intValue++
        layout(contentWidth, height) {
            pill.place(0, 0)
            var px = inset
            for (i in 0 until n) {
                slots[i].placeRelative(px, 0)
                px += intWidths[i]
            }
        }
    }
}

@Composable
private fun PillTabSlot(
    title: String,
    index: Int,
    selected: Boolean,
    selectedState: androidx.compose.runtime.State<Int>,
    ramp: com.theveloper.pixelplay.ui.theme.FlexRamp,
    position: () -> Float,
    labelColor: Color,
    selectedLabelColor: Color,
    reduceMotion: Boolean,
    onClick: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    // The selected tab's press is the pill's (handled by the track); others shrink their label.
    val scale = animateFloatAsState(
        targetValue = if (pressed && !selected && !reduceMotion) PillMotion.PRESS_SCALE else 1f,
        animationSpec = LabelPressSpring,
        label = "pillTabPress",
    )
    LaunchedEffect(interaction) {
        interaction.interactions.collect {
            if (it is PressInteraction.Press && selectedState.value != index) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
        }
    }
    Box(
        modifier = Modifier
            .selectable(
                selected = selected,
                interactionSource = interaction,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .graphicsLayer {
                val s = scale.value
                scaleX = s
                scaleY = s
            },
        contentAlignment = Alignment.Center,
    ) {
        FlexRampText(
            text = title,
            ramp = ramp,
            fraction = { PillMotion.coverage(position(), index) },
            color = { lerp(labelColor, selectedLabelColor, PillMotion.coverage(position(), index)) },
            maxLines = 1,
        )
    }
}
