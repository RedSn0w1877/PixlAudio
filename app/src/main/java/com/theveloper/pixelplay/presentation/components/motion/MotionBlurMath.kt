package com.theveloper.pixelplay.presentation.components.motion

import kotlin.math.abs
import kotlin.math.ceil

/*
 * Motion blur (owner item 3), the pure part: a directional blur proportional to speed, zero at
 * rest, quantised into a few radius buckets so the render effect is swapped only when the bucket
 * changes (never per frame). No Android here; the Compose side is MotionBlur.kt.
 */
object MotionBlurMath {
    /** Radius buckets above zero; bucket k blurs k * [RADIUS_STEP_DP]. */
    const val BUCKETS = 4
    const val RADIUS_STEP_DP = 2f

    /** Default thresholds (pager, cover art): no blur below MIN, the top bucket from FULL. */
    const val MIN_SPEED_DP_PER_S = 900f
    const val FULL_SPEED_DP_PER_S = 5000f

    /** The player sheet moves faster and is bigger: it starts later and stops at bucket 3. */
    const val SHEET_MIN_SPEED_DP_PER_S = 1800f
    const val SHEET_FULL_SPEED_DP_PER_S = 7000f
    const val SHEET_MAX_BUCKET = 3

    /** The pill: from a brisk tap-travel up, at most 6 dp. */
    const val PILL_MIN_SPEED_DP_PER_S = 1100f
    const val PILL_FULL_SPEED_DP_PER_S = 3600f
    const val PILL_MAX_BUCKET = 3

    /** Velocity smoothing per frame (exponential moving average weight of the new sample). */
    const val SMOOTHING = 0.45f

    /** Frames without movement before the blur drops to zero and the sampler sleeps. */
    const val STILL_FRAMES = 2

    /** Movement under this (px) in a frame counts as still. */
    const val STILL_PX = 0.5f

    /**
     * Bucket (0 = no blur) for [speedDpPerS]. Linear from [minSpeed] (bucket 1 just above it) to
     * [fullSpeed] (bucket [maxBucket]).
     */
    fun bucketFor(
        speedDpPerS: Float,
        minSpeed: Float = MIN_SPEED_DP_PER_S,
        fullSpeed: Float = FULL_SPEED_DP_PER_S,
        maxBucket: Int = BUCKETS,
    ): Int {
        val s = abs(speedDpPerS)
        if (s <= minSpeed || maxBucket <= 0) return 0
        val t = ((s - minSpeed) / (fullSpeed - minSpeed)).coerceIn(0f, 1f)
        return ceil(t * maxBucket).toInt().coerceIn(1, maxBucket)
    }

    /** Blur radius of [bucket] in dp. */
    fun radiusDp(bucket: Int): Float = bucket.coerceIn(0, BUCKETS) * RADIUS_STEP_DP

    /** One smoothing step of the velocity estimate. */
    fun smooth(previous: Float, sample: Float): Float = previous + (sample - previous) * SMOOTHING
}

/**
 * Frame check for the motion work (pill, blur samplers): a frame interval longer than 1.5 refresh
 * periods is a dropped frame. Fed into PerformanceMetrics so the exported report shows whether
 * these animations hold 120 Hz on the user's phone.
 */
object FrameCheck {
    /** True when [intervalNanos] missed at least one vsync at [refreshHz]. */
    fun isLongFrame(intervalNanos: Long, refreshHz: Float): Boolean {
        if (intervalNanos <= 0L || refreshHz <= 0f) return false
        val period = 1_000_000_000.0 / refreshHz
        return intervalNanos > period * 1.5
    }
}
