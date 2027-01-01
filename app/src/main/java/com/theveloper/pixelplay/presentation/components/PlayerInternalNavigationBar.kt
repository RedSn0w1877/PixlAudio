package com.theveloper.pixelplay.presentation.components

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// Shared measurements of the menu bar and the mini player (components/newlook/MenuBar.kt, MiniPlayer.kt).
// Everything that keeps clear of them goes through these helpers, so it stays in step with the bars.
// Together with a phone's gesture bar they take 168 dp, as in the approved pictures.

internal val NavPillHeight = 64.dp
internal val NavPillCompactHeight = 52.dp

/** Between the track with the tabs and the round search button. */
internal val NavPillGap = 10.dp

/** How far both bars stand from the sides of the screen. */
internal val NavPillSideMargin = 16.dp

/** Air between the last thing on a page and the bars over it. */
private val AirOverBars = 12.dp

private val MainScreenBottomGradientExtraHeight = MiniPlayerHeight + MiniPlayerBottomSpacer + 8.dp
// Some OEM freeform/floating-window modes can report a bottom inset close to the whole window height.
internal val MaxNavigationBarBottomInset = 96.dp

internal fun sanitizeNavigationBarBottomInset(systemNavBarInset: Dp): Dp {
    if (!systemNavBarInset.value.isFinite()) return 0.dp
    return systemNavBarInset.coerceIn(0.dp, MaxNavigationBarBottomInset)
}

internal fun calculatePlayerSheetCollapsedTargetY(
    containerHeightPx: Float,
    collapsedContentHeightPx: Float,
    bottomMarginPx: Float,
    bottomSpacerPx: Float
): Float {
    val safeContainerHeightPx = containerHeightPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeCollapsedContentHeightPx = collapsedContentHeightPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeBottomMarginPx = bottomMarginPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val safeBottomSpacerPx = bottomSpacerPx.takeIf { it.isFinite() }?.coerceAtLeast(0f) ?: 0f
    val maxTargetY = (safeContainerHeightPx - safeCollapsedContentHeightPx).coerceAtLeast(0f)

    return (safeContainerHeightPx - safeCollapsedContentHeightPx - safeBottomMarginPx - safeBottomSpacerPx)
        .coerceIn(0f, maxTargetY)
}

internal fun resolveNavPillHeight(compactMode: Boolean): Dp =
    if (compactMode) NavPillCompactHeight else NavPillHeight

/**
 * From the menu bar down to the system's own bar. That of a phone with gestures is 24 high and empty but
 * for its thin line, so the menu bar stands right over it, 26 from the edge. Three buttons need room for
 * the finger, and without any bar the edge of the screen itself has to keep its distance.
 */
internal fun navPillBottomGap(systemNavBarInset: Dp): Dp = when {
    systemNavBarInset <= 0.dp -> NavPillSideMargin
    systemNavBarInset < 40.dp -> 2.dp
    else -> 8.dp
}

internal fun resolveMainScreenBottomGradientHeight(compactMode: Boolean): Dp =
    resolveNavPillHeight(compactMode) + 2.dp + MainScreenBottomGradientExtraHeight

/** What the menu bar takes from the lower edge of the screen, the system's bar included. */
internal fun resolveNavBarOccupiedHeight(
    systemNavBarInset: Dp,
    compactMode: Boolean
): Dp = resolveNavPillHeight(compactMode) + navPillBottomGap(systemNavBarInset) + systemNavBarInset

/** What a page without the menu bar leaves free at its end, so its last row can stand over the mini player. */
@Composable
internal fun roomUnderMiniPlayer(): Dp =
    systemBarInset() + MiniPlayerBottomSpacer + MiniPlayerHeight + AirOverBars

/** The same for a page with both bars. */
@Composable
internal fun roomUnderBothBars(compactMode: Boolean = false): Dp =
    resolveNavBarOccupiedHeight(systemBarInset(), compactMode) + MiniPlayerBottomSpacer + MiniPlayerHeight + AirOverBars

@Composable
private fun systemBarInset(): Dp =
    sanitizeNavigationBarBottomInset(WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding())
