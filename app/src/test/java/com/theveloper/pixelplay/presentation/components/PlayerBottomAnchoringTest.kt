package com.theveloper.pixelplay.presentation.components

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerBottomAnchoringTest {

    @Test
    fun sanitizeNavigationBarBottomInset_clampsImpossibleFloatingWindowInsets() {
        assertEquals(0.dp, sanitizeNavigationBarBottomInset(Dp.Unspecified))
        assertEquals(0.dp, sanitizeNavigationBarBottomInset((-24).dp))
        assertEquals(48.dp, sanitizeNavigationBarBottomInset(48.dp))
        assertEquals(MaxNavigationBarBottomInset, sanitizeNavigationBarBottomInset(420.dp))
    }

    @Test
    fun calculatePlayerSheetCollapsedTargetY_usesMeasuredContainerHeight() {
        val targetY = calculatePlayerSheetCollapsedTargetY(
            containerHeightPx = 2_000f,
            collapsedContentHeightPx = 160f,
            bottomMarginPx = 280f,
            bottomSpacerPx = 20f
        )

        assertEquals(1_540f, targetY, 0.001f)
    }

    @Test
    fun calculatePlayerSheetCollapsedTargetY_neverPlacesSheetOutsideTopEdge() {
        val targetY = calculatePlayerSheetCollapsedTargetY(
            containerHeightPx = 700f,
            collapsedContentHeightPx = 160f,
            bottomMarginPx = 1_200f,
            bottomSpacerPx = 20f
        )

        assertEquals(0f, targetY, 0.001f)
    }

    /** On the phone of the approved pictures (844 high, 24 of it for gestures) both bars take 168. */
    @Test
    fun bothBars_standWhereTheApprovedPicturesHaveThem() {
        val menuBar = resolveNavBarOccupiedHeight(24.dp, compactMode = false)
        assertEquals(90.dp, menuBar)
        assertEquals(26.dp, menuBar - NavPillHeight)
        assertEquals(168.dp, menuBar + MiniPlayerBottomSpacer + MiniPlayerHeight)
    }

    @Test
    fun menuBar_keepsClearOfTheSystemsBar() {
        // Three buttons, a narrow gesture bar, none at all.
        assertEquals(48.dp + 8.dp + 64.dp, resolveNavBarOccupiedHeight(48.dp, compactMode = false))
        assertEquals(16.dp + 2.dp + 64.dp, resolveNavBarOccupiedHeight(16.dp, compactMode = false))
        assertEquals(16.dp + 64.dp, resolveNavBarOccupiedHeight(0.dp, compactMode = false))
        assertEquals(24.dp + 2.dp + 52.dp, resolveNavBarOccupiedHeight(24.dp, compactMode = true))
    }
}
