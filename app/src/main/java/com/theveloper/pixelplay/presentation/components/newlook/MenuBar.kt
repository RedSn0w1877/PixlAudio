package com.theveloper.pixelplay.presentation.components.newlook

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.theveloper.pixelplay.BottomNavItem
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.preferences.NavBarStyle
import com.theveloper.pixelplay.presentation.components.NavPillGap
import com.theveloper.pixelplay.presentation.components.NavPillSideMargin
import com.theveloper.pixelplay.presentation.components.SplitPillMath
import com.theveloper.pixelplay.presentation.components.navPillBottomGap
import com.theveloper.pixelplay.presentation.components.newlook.icons.movingIcon
import com.theveloper.pixelplay.presentation.components.newlook.icons.rememberIconMotion
import com.theveloper.pixelplay.presentation.components.resolveNavBarOccupiedHeight
import com.theveloper.pixelplay.presentation.components.resolveNavPillHeight
import com.theveloper.pixelplay.presentation.navigation.Screen
import com.theveloper.pixelplay.ui.theme.rememberReduceMotion
import kotlin.math.roundToInt
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

private val NavPillImeGap = 8.dp

/** How far the band of the full-width style looks out over the bar, into the gap under the mini player. */
internal val MenuBandOverhang = 6.dp
private const val SEARCH_DOUBLE_TAP_WINDOW_MS = 350L

/** The pages of the menu bar. */
internal val MenuItems: ImmutableList<BottomNavItem> = persistentListOf(
    BottomNavItem("Home", R.string.nav_bar_home, R.drawable.symbol_home_24, R.drawable.symbol_home_filled_24, Screen.Home),
    BottomNavItem("Search", R.string.nav_bar_search, R.drawable.symbol_search_24, R.drawable.symbol_search_24, Screen.Search),
    BottomNavItem("Library", R.string.nav_bar_library, R.drawable.symbol_library_music_24, R.drawable.symbol_library_music_filled_24, Screen.Library),
)

/**
 * The two target widths of the split layout, written by its measure pass right before it
 * measures the pills, so the pill contents can be laid out at their *final* width and simply be
 * clipped while the pill around them morphs. Plain fields, not state: they only change with the
 * window width, and the pills are always re-measured right after they are written.
 */
private class SplitPillMetrics {
    var bigPx: Int = 0
    var smallPx: Int = 0
}

private class SearchTapTracker {
    var lastTapAt: Long = 0L
}

/**
 * Measures the content at a fixed width read from [widthPx] and places it inside whatever width
 * the parent gives (start-aligned at [bias] 0, centred at 0.5). The content's constraints don't
 * change while the pill morphs, so it is never re-measured per frame; the pill clips it.
 */
private fun Modifier.laidOutAtWidth(widthPx: () -> Int, bias: Float): Modifier =
    layout { measurable, constraints ->
        val w = widthPx().coerceAtLeast(0)
        val h = constraints.maxHeight
        val placeable = measurable.measure(Constraints.fixed(w, h))
        val outerW = constraints.maxWidth
        layout(outerW, h) {
            placeable.placeRelative(((outerW - w) * bias).roundToInt(), 0)
        }
    }

/** A filled shape. Both are read in the layer and while drawing, so neither a flip nor a fade composes. */
private fun Modifier.menuPill(shape: () -> Shape, color: () -> Color): Modifier =
    graphicsLayer {
        this.shape = shape()
        clip = true
    }.drawBehind { drawRect(color()) }

/**
 * The pills' resting shape and the one used while they flip. During the Home/Library <-> Search
 * morph both pills change width every frame, and a smooth-corner shape builds a new cubic Path per
 * size; a plain rounded rect is a cheap outline and at 64 dp the difference is invisible
 * mid-motion. The smooth shape comes back once the morph settles.
 */
private class SplitPillShapes(val resting: Shape, val moving: Shape) {
    fun at(morph: Float): Shape = if (morph <= 0.001f || morph >= 0.999f) resting else moving
}

private fun navPillMovingShape(radius: Dp, pillHeight: Dp): Shape =
    RoundedCornerShape(SplitPillMath.pillCornerRadius(radius.value, pillHeight.value).dp)

private fun navPillShape(radius: Dp, pillHeight: Dp, smooth: Boolean): Shape {
    val r = SplitPillMath.pillCornerRadius(radius.value, pillHeight.value).dp
    val isFullPill = r.value >= pillHeight.value / 2f - 0.5f
    return if (!smooth || isFullPill) {
        RoundedCornerShape(r)
    } else {
        AbsoluteSmoothCornerShape(
            cornerRadiusTL = r, smoothnessAsPercentTL = 60,
            cornerRadiusTR = r, smoothnessAsPercentTR = 60,
            cornerRadiusBL = r, smoothnessAsPercentBL = 60,
            cornerRadiusBR = r, smoothnessAsPercentBR = 60
        )
    }
}

private fun navBandShape(radius: Dp, smooth: Boolean): Shape =
    if (smooth) {
        AbsoluteSmoothCornerShape(
            cornerRadiusTL = radius, smoothnessAsPercentTL = 60,
            cornerRadiusTR = radius, smoothnessAsPercentTR = 60,
            cornerRadiusBL = 0.dp, smoothnessAsPercentBL = 60,
            cornerRadiusBR = 0.dp, smoothnessAsPercentBR = 60
        )
    } else {
        RoundedCornerShape(topStart = radius, topEnd = radius)
    }

/**
 * The menu bar: one track with Home and Library, a filled pill under the one that is open, and a round
 * search button beside it. On the Search page the two flip in one spring: the track shrinks into a round
 * Home button and the search button grows into the field, bound to the query the page reads.
 *
 * All colours are the page's ([PageColors]). Every value that moves (the flip, the pill, the keyboard)
 * is read in layout or draw only; the bar is composed again when the page changes, never per frame.
 *
 * NavBarStyle.FULL_WIDTH keeps its meaning: track and button stand on a band across the whole screen that
 * runs under the system's own bar, and the user's corner radius rounds the band. Otherwise it rounds the
 * track and the button, up to a full pill.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MenuBar(
    navItems: ImmutableList<BottomNavItem>,
    currentRoute: String?,
    navBarStyle: String,
    compactMode: Boolean,
    cornerRadius: Dp,
    useSmoothCorners: Boolean,
    systemNavBarInset: Dp,
    colors: PageColors,
    searchQuery: () -> String,
    onSearchQueryChange: (String) -> Unit,
    onSearchSubmit: (String) -> Unit,
    /** Goes to a page by its route. False when the app cannot do that right now. */
    onOpen: (String) -> Boolean,
    /** Tells the Search screen whether the field has focus (the focused, empty field shows the recent searches). */
    onSearchFocusChange: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val isSearch = currentRoute == Screen.Search.route
    val navigationEnabled = currentRoute != null

    val tabItems = remember(navItems) {
        navItems.filter { it.screen.route != Screen.Search.route }.toImmutableList()
    }
    val names = tabItems.map { stringResource(it.labelResId) }
    val tabs = remember(tabItems, names) {
        tabItems.mapIndexed { i, item -> SliderTab(names[i], item.iconResId, item.selectedIconResId?.takeIf { it != 0 } ?: item.iconResId) }
    }
    val homeRoute = remember(navItems) {
        navItems.firstOrNull { it.screen.route == Screen.Home.route }?.screen?.route ?: Screen.Home.route
    }

    // Which tab the capsule sits on. Off the tab routes (Search) it keeps the last one, so coming
    // back does not slide it across.
    var lastTabIndex by rememberSaveable { mutableIntStateOf(0) }
    val routeTabIndex = tabItems.indexOfFirst { it.screen.route == currentRoute }
    val selectedTab = if (routeTabIndex >= 0) routeTabIndex else lastTabIndex
    LaunchedEffect(routeTabIndex) { if (routeTabIndex >= 0) lastTabIndex = routeTabIndex }

    val reduceMotion = rememberReduceMotion()
    val motionScheme = remember { MotionScheme.expressive() }
    val morph = remember { Animatable(if (isSearch) 1f else 0f) }
    LaunchedEffect(isSearch) {
        morph.animateTo(if (isSearch) 1f else 0f, motionScheme.defaultSpatialSpec())
    }

    // Composition gates: each flips once per route change, the per-frame values stay in layout.
    val isSearchState = rememberUpdatedState(isSearch)
    val showSearchState by remember {
        derivedStateOf { isSearchState.value || morph.value > 0.001f }
    }
    val showTabsState by remember {
        derivedStateOf { !isSearchState.value || morph.value < 0.999f }
    }

    val haptics = LocalHapticFeedback.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var fieldFocused by remember { mutableStateOf(false) }
    var pendingFieldFocus by remember { mutableStateOf(false) }
    val searchTaps = remember { SearchTapTracker() }

    // Leaving Search (Home pill, back gesture, anything) takes the keyboard with it.
    LaunchedEffect(isSearch) {
        if (!isSearch) {
            pendingFieldFocus = false
            if (fieldFocused) {
                focusManager.clearFocus(force = true)
                keyboard?.hide()
            }
            // The field may leave composition before it reports losing focus.
            fieldFocused = false
            onSearchFocusChange(false)
        }
    }

    val onTabClick: (Int) -> Unit = { index ->
        val route = tabItems.getOrNull(index)?.screen?.route
        if (navigationEnabled && route != null && route != currentRoute) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            onOpen(route)
        }
    }
    val onSearchPillClick: () -> Unit = click@{
        if (!navigationEnabled) {
            searchTaps.lastTapAt = 0L
            return@click
        }
        val now = SystemClock.elapsedRealtime()
        val isDoubleTap = now - searchTaps.lastTapAt <= SEARCH_DOUBLE_TAP_WINDOW_MS
        searchTaps.lastTapAt = now
        if (!isSearch) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            if (!onOpen(Screen.Search.route)) {
                searchTaps.lastTapAt = 0L
                return@click
            }
        }
        // Double tap: straight into typing, as the old search icon did.
        if (isDoubleTap) {
            searchTaps.lastTapAt = 0L
            pendingFieldFocus = true
        }
    }
    val onHomePillClick: () -> Unit = {
        if (navigationEnabled) {
            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            if (fieldFocused) {
                focusManager.clearFocus(force = true)
                keyboard?.hide()
            }
            onOpen(homeRoute)
        }
    }

    val density = LocalDensity.current
    val pillHeight = resolveNavPillHeight(compactMode)
    val bottomMargin = navPillBottomGap(systemNavBarInset)
    val isFullWidth = navBarStyle == NavBarStyle.FULL_WIDTH
    val pillShapes = remember(cornerRadius, pillHeight, useSmoothCorners, isFullWidth) {
        val radius = if (isFullWidth) pillHeight else cornerRadius
        val resting = navPillShape(radius, pillHeight, useSmoothCorners)
        SplitPillShapes(
            resting = resting,
            moving = if (resting is RoundedCornerShape) resting else navPillMovingShape(radius, pillHeight)
        )
    }
    val pillShape: () -> Shape = remember(pillShapes) { { pillShapes.at(morph.value) } }
    val bandShape = remember(cornerRadius, useSmoothCorners) { navBandShape(cornerRadius, useSmoothCorners) }
    val gapPx = with(density) { NavPillGap.roundToPx() }
    val restingBottomPx = with(density) { (systemNavBarInset + bottomMargin).toPx() }
    val imeGapPx = with(density) { NavPillImeGap.toPx() }
    val imeInsets = WindowInsets.ime
    val metrics = remember { SplitPillMetrics() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(resolveNavBarOccupiedHeight(systemNavBarInset, compactMode))
            .graphicsLayer {
                // The search field lives in the bar, so on Search the bar rides up with the
                // keyboard. Insets and morph are snapshot state read here, in draw only.
                val p = morph.value.coerceIn(0f, 1f)
                translationY = if (p > 0f) {
                    -SplitPillMath.imeLift(imeInsets.getBottom(this).toFloat(), restingBottomPx, imeGapPx) * p
                } else {
                    0f
                }
            }
    ) {
        if (isFullWidth) {
            // A little higher than the bar, or the track would touch its edge.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .wrapContentHeight(Alignment.Bottom, unbounded = true)
                    .fillMaxWidth()
                    .height(resolveNavBarOccupiedHeight(systemNavBarInset, compactMode) + MenuBandOverhang)
                    .menuPill({ bandShape }) { colors.scheme().surfaceContainer }
            )
        }

        Layout(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    start = NavPillSideMargin,
                    end = NavPillSideMargin,
                    bottom = systemNavBarInset + bottomMargin
                )
                .fillMaxWidth()
                .height(pillHeight),
            content = {
                // Left pill: the tabs, or the round Home button on Search.
                Box(Modifier.menuPill(pillShape) { colors.box() }) {
                    if (showTabsState) {
                        MenuTabs(
                            tabs = tabs,
                            selected = selectedTab,
                            colors = colors,
                            names = !compactMode,
                            enabled = navigationEnabled && !isSearch,
                            // Behind the search field there is nothing to see of the pill's way.
                            jumps = { reduceMotion || morph.value > 0.5f },
                            onTap = onTabClick,
                            modifier = Modifier
                                .laidOutAtWidth({ metrics.bigPx }, bias = 0f)
                                .graphicsLayer { alpha = SplitPillMath.fadeOut(morph.value) }
                        )
                    }
                    if (showSearchState) {
                        PillIconButton(
                            iconRes = R.drawable.symbol_home_24,
                            contentDescription = stringResource(R.string.nav_bar_home),
                            ink = colors.onBox,
                            iconSize = if (compactMode) 24.dp else 26.dp,
                            enabled = isSearch,
                            onClick = onHomePillClick,
                            modifier = Modifier
                                .laidOutAtWidth({ metrics.smallPx }, bias = 0.5f)
                                .graphicsLayer { alpha = SplitPillMath.fadeIn(morph.value) }
                        )
                    }
                }
                // Right pill: the Search button, or the search field itself on Search.
                Box(Modifier.menuPill(pillShape) { colors.box() }) {
                    if (showTabsState) {
                        PillIconButton(
                            iconRes = R.drawable.symbol_search_24,
                            contentDescription = stringResource(R.string.nav_bar_search),
                            ink = colors.onBox,
                            iconSize = if (compactMode) 24.dp else 26.dp,
                            enabled = !isSearch,
                            onClick = onSearchPillClick,
                            modifier = Modifier
                                .laidOutAtWidth({ metrics.smallPx }, bias = 0.5f)
                                .graphicsLayer { alpha = SplitPillMath.fadeOut(morph.value) }
                        )
                    }
                    if (showSearchState) {
                        MenuSearchField(
                            query = searchQuery,
                            onQueryChange = onSearchQueryChange,
                            onSubmit = onSearchSubmit,
                            enabled = isSearch,
                            compactMode = compactMode,
                            colors = colors,
                            pendingFocus = pendingFieldFocus,
                            onPendingFocusConsumed = { pendingFieldFocus = false },
                            onFocusChanged = {
                                fieldFocused = it
                                onSearchFocusChange(it)
                            },
                            modifier = Modifier
                                .laidOutAtWidth({ metrics.bigPx }, bias = 0f)
                                .graphicsLayer { alpha = SplitPillMath.fadeIn(morph.value) }
                        )
                    }
                }
            }
        ) { measurables, constraints ->
            val totalPx = constraints.maxWidth
            val heightPx = constraints.maxHeight
            val smallPx = heightPx
            metrics.smallPx = smallPx
            metrics.bigPx = SplitPillMath.bigPillWidth(totalPx, gapPx, smallPx)
            // The morph is read here, in measure: the flip re-lays out the two pills and nothing
            // else (their contents keep fixed constraints through laidOutAtWidth).
            val leftPx = SplitPillMath.leftPillWidth(totalPx, gapPx, smallPx, morph.value)
            val rightPx = SplitPillMath.rightPillWidth(totalPx, gapPx, leftPx)
            val left = measurables[0].measure(Constraints.fixed(leftPx, heightPx))
            val right = measurables[1].measure(Constraints.fixed(rightPx, heightPx))
            layout(totalPx, heightPx) {
                left.placeRelative(0, 0)
                right.placeRelative(leftPx + gapPx, 0)
            }
        }
    }
}

@Composable
private fun PillIconButton(
    iconRes: Int,
    contentDescription: String,
    ink: ColorProducer,
    iconSize: Dp,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = rememberIconMotion()
    Box(
        modifier = modifier
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = null,
                indication = remember(ink) { ripple(color = ink) },
                onClick = {
                    motion.play()
                    onClick()
                }
            )
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = movingIcon(iconRes, motion),
            contentDescription = null,
            tint = ink,
            modifier = Modifier.size(iconSize)
        )
    }
}
