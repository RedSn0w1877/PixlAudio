package com.theveloper.pixelplay.presentation.components.newlook

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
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
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import racra.compose.smooth_corner_rect_library.AbsoluteSmoothCornerShape

/** How far the band of the full-width style looks out over the bar, into the gap under the mini player. */
internal val MenuBandOverhang = 6.dp

/** The pages of the menu bar. */
internal val MenuItems: ImmutableList<BottomNavItem> = persistentListOf(
    BottomNavItem("Home", R.string.nav_bar_home, R.drawable.symbol_home_24, R.drawable.symbol_home_filled_24, Screen.Home),
    BottomNavItem("Search", R.string.nav_bar_search, R.drawable.symbol_search_24, R.drawable.symbol_search_24, Screen.Search),
    BottomNavItem("Library", R.string.nav_bar_library, R.drawable.symbol_library_music_24, R.drawable.symbol_library_music_filled_24, Screen.Library),
)

/** A filled shape. Its colour is read while drawing, so a fade composes nothing. */
private fun Modifier.menuPill(shape: Shape, color: () -> Color): Modifier =
    graphicsLayer {
        this.shape = shape
        clip = true
    }.drawBehind { drawRect(color()) }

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
 * search button beside it, which is filled itself while the Search page is open.
 *
 * All colours are the page's ([PageColors]). Every value that moves is read while drawing only; the bar is
 * composed again when the page changes, never per frame.
 *
 * NavBarStyle.FULL_WIDTH keeps its meaning: track and button stand on a band across the whole screen that
 * runs under the system's own bar, and the user's corner radius rounds the band. Otherwise it rounds the
 * track and the button, up to a full pill.
 *
 * @param onOpen goes to a page by its route. False when the app cannot do that right now.
 * @param onSearchAgain the search button was tapped while its page is open: straight into typing.
 * @param fold curls the track up into a ball at its start, which a tap opens again.
 */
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
    onOpen: (String) -> Boolean,
    onSearchAgain: () -> Unit,
    modifier: Modifier = Modifier,
    fold: BarFold? = null,
) {
    val navigationEnabled = currentRoute != null

    val tabItems = remember(navItems) {
        navItems.filter { it.screen.route != Screen.Search.route }.toImmutableList()
    }
    val names = tabItems.map { stringResource(it.labelResId) }
    val tabs = remember(tabItems, names) {
        tabItems.mapIndexed { i, item -> SliderTab(names[i], item.iconResId, item.selectedIconResId?.takeIf { it != 0 } ?: item.iconResId) }
    }

    // Which page is filled. A page that lies over one of them (an album) keeps the one it was opened from.
    var lastPage by rememberSaveable { mutableIntStateOf(0) }
    val open = if (currentRoute == Screen.Search.route) ON_SEARCH else tabItems.indexOfFirst { it.screen.route == currentRoute }.takeIf { it >= 0 }
    val shown = open ?: lastPage
    LaunchedEffect(open) { if (open != null) lastPage = open }
    val isSearch = shown == ON_SEARCH
    // The pill waits on the tab it had, unseen, until it is wanted on one of them again.
    var lastTab by rememberSaveable { mutableIntStateOf(0) }
    val selectedTab = if (isSearch) lastTab else shown
    LaunchedEffect(selectedTab) { lastTab = selectedTab }

    val haptics = LocalHapticFeedback.current
    fun go(route: String) {
        if (!navigationEnabled) return
        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
        if (route != currentRoute) onOpen(route) else if (route == Screen.Search.route) onSearchAgain()
    }

    val pillHeight = resolveNavPillHeight(compactMode)
    val bottomMargin = navPillBottomGap(systemNavBarInset)
    val isFullWidth = navBarStyle == NavBarStyle.FULL_WIDTH
    val pillShape = remember(cornerRadius, pillHeight, useSmoothCorners, isFullWidth) {
        navPillShape(if (isFullWidth) pillHeight else cornerRadius, pillHeight, useSmoothCorners)
    }
    val bandShape = remember(cornerRadius, useSmoothCorners) { navBandShape(cornerRadius, useSmoothCorners) }
    val onSearch = rememberSwitchShare(isSearch)
    val onTabs = remember(onSearch) { { 1f - onSearch() } }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(resolveNavBarOccupiedHeight(systemNavBarInset, compactMode))
    ) {
        if (isFullWidth) {
            // A little higher than the bar, or the track would touch its edge.
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .wrapContentHeight(Alignment.Bottom, unbounded = true)
                    .fillMaxWidth()
                    .height(resolveNavBarOccupiedHeight(systemNavBarInset, compactMode) + MenuBandOverhang)
                    .menuPill(bandShape) { colors.scheme().surfaceContainer }
            )
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    start = NavPillSideMargin,
                    end = NavPillSideMargin,
                    bottom = systemNavBarInset + bottomMargin
                )
                .fillMaxWidth()
                .height(pillHeight),
            horizontalArrangement = Arrangement.spacedBy(NavPillGap),
        ) {
            MenuTabs(
                tabs = tabs,
                selected = selectedTab,
                shown = onTabs,
                isShown = !isSearch,
                colors = colors,
                names = !compactMode,
                enabled = navigationEnabled,
                onTap = { index ->
                    // The page that is open already is not opened again.
                    tabItems.getOrNull(index)?.screen?.route?.takeIf { it != currentRoute }?.let(::go)
                },
                fold = fold,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .graphicsLayer {
                        val curl = fold?.menu ?: 0f
                        shape = if (curl == 0f) pillShape else CutShape(pillShape, curl)
                        clip = true
                    }
                    .drawBehind { drawRect(colors.box()) },
            )
            val ink = remember(colors, onSearch) { ColorProducer { lerp(colors.onBox(), colors.onAccent(), onSearch()) } }
            PillIconButton(
                iconRes = R.drawable.symbol_search_24,
                contentDescription = stringResource(R.string.nav_bar_search),
                ink = ink,
                iconSize = if (compactMode) 24.dp else 26.dp,
                enabled = navigationEnabled,
                isOpen = isSearch,
                onClick = { go(Screen.Search.route) },
                modifier = Modifier.size(pillHeight).menuPill(pillShape) { lerp(colors.box(), colors.accent(), onSearch()) },
            )
        }
    }
}

/**
 * [whole] on its way to a ball at its start: cut shorter by [share], and as high as before. The track itself
 * keeps its size, so nothing in it is measured or laid out again while it curls up.
 */
internal data class CutShape(private val whole: Shape, private val share: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val width = BarFold.mix(size.width, size.height, share).coerceIn(0f, size.width)
        val cut = whole.createOutline(Size(width, size.height), layoutDirection, density)
        if (layoutDirection == LayoutDirection.Ltr) return cut
        val shift = Offset(size.width - width, 0f)
        return when (cut) {
            is Outline.Rectangle -> Outline.Rectangle(cut.rect.translate(shift))
            is Outline.Rounded -> Outline.Rounded(cut.roundRect.run { copy(left = left + shift.x, right = right + shift.x) })
            is Outline.Generic -> Outline.Generic(Path().apply { addPath(cut.path, shift) })
        }
    }
}

/** In place of the number of a tab: the page beside them. */
private const val ON_SEARCH = -1

@Composable
private fun PillIconButton(
    iconRes: Int,
    contentDescription: String,
    ink: ColorProducer,
    iconSize: Dp,
    enabled: Boolean,
    isOpen: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val motion = rememberIconMotion()
    Box(
        modifier = modifier
            .clickable(
                enabled = enabled,
                role = Role.Tab,
                interactionSource = null,
                indication = remember(ink) { ripple(color = ink) },
                onClick = {
                    motion.play()
                    onClick()
                }
            )
            .semantics {
                this.contentDescription = contentDescription
                selected = isOpen
            },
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
