package com.theveloper.pixelplay.presentation.components.player

/**
 * What is left of the now-playing hero's math (new UI, stage 3). The full-bleed blurred hero was
 * replaced on 2026-12-03 (a card) and again on 2026-12-04 ([PlayerFullBleed]); only the drag rubber band is left.
 * Pure Kotlin, no Android: unit-tested.
 */
internal object PlayerHeroMath {
    /** Rubber band for a sideways drag on the cover: it follows at a third, up to a quarter width. */
    fun dragOffset(dx: Float, width: Float): Float {
        if (width <= 0f) return 0f
        val limit = width * 0.25f
        return (dx / 3f).coerceIn(-limit, limit)
    }
}
