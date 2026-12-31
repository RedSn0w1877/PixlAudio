package com.theveloper.pixelplay.presentation.components

import kotlin.math.roundToInt

/**
 * Pure geometry for the split-pill navigation bar (no Android, no Compose: unit-tested).
 *
 * The bar is two pills side by side. On Home / Library the left one is big (the tabs) and the
 * right one small (Search); on Search they flip: the left one shrinks to a round Home button and
 * the right one grows into the search field. One morph value drives that: 0 = tabs state,
 * 1 = search state. Everything here is called from layout or draw with primitives only, so the
 * morph and the tab selection animate without allocating.
 */
internal object SplitPillMath {

    /** How far a spring may squeeze a pill below its small size before it is held. */
    private const val MIN_SMALL_FRACTION = 0.8f

    /** Width of the big pill: everything the small pill and the gap leave. */
    fun bigPillWidth(totalPx: Int, gapPx: Int, smallPx: Int): Int =
        (totalPx - gapPx - smallPx).coerceAtLeast(smallPx)

    /**
     * Width of the LEFT pill at [progress] (0 = big, 1 = small). The right pill takes the rest.
     * Spring overshoot is allowed (it is what makes the flip feel alive) but neither pill is ever
     * squeezed below [MIN_SMALL_FRACTION] of its small size.
     */
    fun leftPillWidth(totalPx: Int, gapPx: Int, smallPx: Int, progress: Float): Int {
        val big = bigPillWidth(totalPx, gapPx, smallPx)
        val raw = big + (smallPx - big) * progress
        val min = smallPx * MIN_SMALL_FRACTION
        val max = (totalPx - gapPx - min).coerceAtLeast(min)
        return raw.coerceIn(min, max).roundToInt()
    }

    /** Width of the RIGHT pill for a given left pill width. */
    fun rightPillWidth(totalPx: Int, gapPx: Int, leftPx: Int): Int =
        (totalPx - gapPx - leftPx).coerceAtLeast(0)

    /** Alpha of the content that leaves as the morph goes 0 → 1 (gone by [end]). */
    fun fadeOut(progress: Float, end: Float = 0.45f): Float =
        (1f - progress / end).coerceIn(0f, 1f)

    /** Alpha of the content that arrives as the morph goes 0 → 1 (starts at [start]). */
    fun fadeIn(progress: Float, start: Float = 0.35f): Float =
        ((progress - start) / (1f - start)).coerceIn(0f, 1f)

    /**
     * How far the bar must rise so the search pill sits [gapPx] above the keyboard.
     * [restingBottomPx] is the pill's distance from the window bottom without a keyboard.
     */
    fun imeLift(imeBottomPx: Float, restingBottomPx: Float, gapPx: Float): Float {
        if (imeBottomPx <= 0f) return 0f
        return (imeBottomPx + gapPx - restingBottomPx).coerceAtLeast(0f)
    }

    /** The user's nav corner radius, capped at a full pill for [pillHeight]. */
    fun pillCornerRadius(requested: Float, pillHeight: Float): Float =
        requested.coerceIn(0f, (pillHeight / 2f).coerceAtLeast(0f))
}
