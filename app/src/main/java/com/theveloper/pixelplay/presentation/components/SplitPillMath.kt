package com.theveloper.pixelplay.presentation.components

/** Pure geometry for the menu bar (no Android, no Compose: unit-tested). */
internal object SplitPillMath {

    /** The user's nav corner radius, capped at a full pill for [pillHeight]. */
    fun pillCornerRadius(requested: Float, pillHeight: Float): Float =
        requested.coerceIn(0f, (pillHeight / 2f).coerceAtLeast(0f))
}
