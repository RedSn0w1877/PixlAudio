package com.theveloper.pixelplay.presentation.components.motion

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MotionBlurMathTest {

    @Test
    fun `no blur at rest or below the threshold`() {
        assertEquals(0, MotionBlurMath.bucketFor(0f))
        assertEquals(0, MotionBlurMath.bucketFor(MotionBlurMath.MIN_SPEED_DP_PER_S))
        assertEquals(0, MotionBlurMath.bucketFor(-500f))
    }

    @Test
    fun `buckets climb with speed in either direction and cap`() {
        assertEquals(1, MotionBlurMath.bucketFor(MotionBlurMath.MIN_SPEED_DP_PER_S + 1f))
        val mid = MotionBlurMath.bucketFor(3000f)
        assertTrue(mid in 2..3, "mid speed = $mid")
        assertEquals(MotionBlurMath.BUCKETS, MotionBlurMath.bucketFor(MotionBlurMath.FULL_SPEED_DP_PER_S))
        assertEquals(MotionBlurMath.BUCKETS, MotionBlurMath.bucketFor(-50_000f))
    }

    @Test
    fun `sheet and pill thresholds`() {
        assertEquals(0, MotionBlurMath.bucketFor(1500f, MotionBlurMath.SHEET_MIN_SPEED_DP_PER_S, MotionBlurMath.SHEET_FULL_SPEED_DP_PER_S, MotionBlurMath.SHEET_MAX_BUCKET))
        assertEquals(MotionBlurMath.SHEET_MAX_BUCKET, MotionBlurMath.bucketFor(20_000f, MotionBlurMath.SHEET_MIN_SPEED_DP_PER_S, MotionBlurMath.SHEET_FULL_SPEED_DP_PER_S, MotionBlurMath.SHEET_MAX_BUCKET))
        assertEquals(MotionBlurMath.PILL_MAX_BUCKET, MotionBlurMath.bucketFor(9_000f, MotionBlurMath.PILL_MIN_SPEED_DP_PER_S, MotionBlurMath.PILL_FULL_SPEED_DP_PER_S, MotionBlurMath.PILL_MAX_BUCKET))
    }

    @Test
    fun `radius is two dp per bucket`() {
        assertEquals(0f, MotionBlurMath.radiusDp(0))
        assertEquals(2f, MotionBlurMath.radiusDp(1))
        assertEquals(8f, MotionBlurMath.radiusDp(4))
        assertEquals(8f, MotionBlurMath.radiusDp(9))
    }

    @Test
    fun `smoothing moves part way to the sample`() {
        val v = MotionBlurMath.smooth(0f, 1000f)
        assertEquals(1000f * MotionBlurMath.SMOOTHING, v, 1e-3f)
    }

    @Test
    fun `a frame is long past one and a half refresh periods`() {
        assertFalse(FrameCheck.isLongFrame(8_333_333L, 120f))
        assertFalse(FrameCheck.isLongFrame(12_000_000L, 120f))
        assertTrue(FrameCheck.isLongFrame(16_700_000L, 120f))
        assertFalse(FrameCheck.isLongFrame(16_700_000L, 60f))
        assertFalse(FrameCheck.isLongFrame(0L, 120f))
    }

    @Test
    fun `stagger rows start one step apart and finish eased`() {
        assertEquals(0f, StaggerMotion.progress(0f, 0), 1e-6f)
        assertEquals(1f, StaggerMotion.progress(StaggerMotion.DURATION_MS, 0), 1e-6f)
        assertEquals(0f, StaggerMotion.progress(StaggerMotion.STEP_MS * 3, 3), 1e-6f)
        val half = StaggerMotion.progress(StaggerMotion.DURATION_MS / 2f, 0)
        assertTrue(half > 0.5f, "ease-out is past half at half time: $half")
        assertEquals(1f, StaggerMotion.progress(StaggerMotion.TOTAL_MS, StaggerMotion.MAX_ITEMS - 1), 1e-6f)
    }
}
