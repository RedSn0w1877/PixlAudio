package com.theveloper.pixelplay.data.spatial.playback

import java.util.Arrays
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Surround's "fuller" layer (owner, 2026-12-09: "lock in and make surround sound so much fuller and wonderful"), run by
 * [SpatialStageKernel] on the Surround preset's wet signal, after the table's maths and before the mix with the dry
 * signal. The table itself (the worker's file) is untouched, so the golden test still proves the app and the worker
 * agree; this layer is the app's own and is off in the reference mode ([SpatialStageKernel] `limitOutput = false`).
 *
 * Per frame, on the wet output `w` and the dry input `x` delayed by the preset's `lowDelay` (so both line up):
 * 1. **Centre anchor**: `mid(x)` band-passed (high-pass [ANCHOR_HP_HZ], low-pass [ANCHOR_LP_HZ]) times [ANCHOR_GAIN]
 *    into both ears, in phase: the voice stays solid in the middle while the room opens around it.
 * 2. **Envelopment field**: `side(x) + FIELD_MID * mid(x)`, band-limited ([FIELD_HP_HZ] .. [FIELD_LP_HZ]: no bass
 *    smear, no hiss), through two different chains of three Schroeder all-passes (gain [ALLPASS_G]; delays
 *    [ALLPASS_LEFT_MS] / [ALLPASS_RIGHT_MS]) and a pre-delay ([FIELD_DELAY_LEFT_MS] / [FIELD_DELAY_RIGHT_MS], later
 *    than the direct sound, so it is heard beside and behind, never in front), added `+field` to the left and
 *    `-field` to the right times [FIELD_GAIN]. The two copies are decorrelated: wide and diffuse, and the mono sum
 *    gets diffuse energy rather than a cancellation.
 * 3. **Early reflections**: the same band of `mid(x)` at [EARLY_LEFT] / [EARLY_RIGHT] (delay in ms, gain), the near
 *    walls the table's sparse room (which starts around 11 ms) does not have.
 * 4. **Low end**: an RBJ low shelf, +[SHELF_DB] dB under [SHELF_HZ] Hz, on both ears.
 * 5. **Level**: [MAKEUP_DB] of make-up, so Surround is as loud as stereo (the table's `gain` keeps 4 dB of headroom;
 *    the layers above add about 2 dB, measured K-weighted on pink noise), then a stereo-linked peak limiter with no
 *    look-ahead: ceiling [CEILING] (-1 dBFS), the peak being the larger of the sample and a cubic estimate of the
 *    inter-sample point before it (times [INTERSAMPLE_MARGIN]); instant attack, [RELEASE_MS] release. No added
 *    latency: every layer is causal and the direct path is not delayed.
 *
 * Not thread-safe; no allocation after construction (the rings are sized for 48 kHz with room to spare).
 */
internal class SurroundFullness {

    private var rate = 0

    // Biquads, a0 = 1: anchor high-pass and low-pass (mono), field high-pass and low-pass (on the field source and on
    // the early reflections' source), low shelf (left and right).
    private val ahp = Biquad()
    private val alp = Biquad()
    private val fhp = Biquad()
    private val flp = Biquad()
    private val ehp = Biquad()
    private val elp = Biquad()
    private val shelfL = Biquad()
    private val shelfR = Biquad()

    // All-pass rings (w[n] = x[n] + g w[n - D]; y[n] = -g w[n] + w[n - D]).
    private val apRings = Array(6) { FloatArray(RING) }
    private val apDelay = IntArray(6)

    // Delay rings: the left and right field after their all-passes, and the early reflections' source.
    private val fieldL = FloatArray(RING)
    private val fieldR = FloatArray(RING)
    private val early = FloatArray(RING)
    private var fieldDelayL = 0
    private var fieldDelayR = 0
    private val earlyDelayL = IntArray(EARLY_LEFT.size)
    private val earlyDelayR = IntArray(EARLY_RIGHT.size)
    private val earlyGainL = FloatArray(EARLY_LEFT.size) { EARLY_LEFT[it].second }
    private val earlyGainR = FloatArray(EARLY_RIGHT.size) { EARLY_RIGHT[it].second }

    private var pos = 0

    // Limiter.
    private var gain = 1f
    private var releaseCoef = 0f
    private var prevL1 = 0f
    private var prevL2 = 0f
    private var prevR1 = 0f
    private var prevR2 = 0f

    /** The limiter's gain right now (1: not limiting), for tests. */
    val limiterGain: Float get() = gain

    /** Coefficients and delays for [sampleRate]; nothing to do when it did not change. Keeps the state. */
    fun configure(sampleRate: Int) {
        if (sampleRate == rate || sampleRate <= 0) return
        rate = sampleRate
        ahp.highPass(ANCHOR_HP_HZ, sampleRate)
        alp.lowPass(ANCHOR_LP_HZ, sampleRate)
        fhp.highPass(FIELD_HP_HZ, sampleRate)
        flp.lowPass(FIELD_LP_HZ, sampleRate)
        ehp.highPass(FIELD_HP_HZ, sampleRate)
        elp.lowPass(FIELD_LP_HZ, sampleRate)
        shelfL.lowShelf(SHELF_HZ, SHELF_DB, sampleRate)
        shelfR.lowShelf(SHELF_HZ, SHELF_DB, sampleRate)
        for (i in 0 until 3) {
            apDelay[i] = samples(ALLPASS_LEFT_MS[i], sampleRate)
            apDelay[i + 3] = samples(ALLPASS_RIGHT_MS[i], sampleRate)
        }
        fieldDelayL = samples(FIELD_DELAY_LEFT_MS, sampleRate)
        fieldDelayR = samples(FIELD_DELAY_RIGHT_MS, sampleRate)
        for (i in EARLY_LEFT.indices) earlyDelayL[i] = samples(EARLY_LEFT[i].first, sampleRate)
        for (i in EARLY_RIGHT.indices) earlyDelayR[i] = samples(EARLY_RIGHT[i].first, sampleRate)
        releaseCoef = (1.0 - exp(-1.0 / (RELEASE_MS * sampleRate / 1000.0))).toFloat()
    }

    /** Back to silence: empty rings and filters, the limiter open. */
    fun reset() {
        ahp.clear(); alp.clear(); fhp.clear(); flp.clear(); ehp.clear(); elp.clear(); shelfL.clear(); shelfR.clear()
        for (ring in apRings) Arrays.fill(ring, 0f)
        Arrays.fill(fieldL, 0f)
        Arrays.fill(fieldR, 0f)
        Arrays.fill(early, 0f)
        pos = 0
        gain = 1f
        prevL1 = 0f; prevL2 = 0f; prevR1 = 0f; prevR2 = 0f
    }

    /**
     * Processes [n] frames in place: [wetL]/[wetR] are the table's output and become Surround's, limited; [dryL]/[dryR]
     * are the dry input lined up with them (read only).
     */
    fun process(wetL: FloatArray, wetR: FloatArray, dryL: FloatArray, dryR: FloatArray, n: Int) {
        if (rate == 0) return
        val mask = RING - 1
        val rings = apRings
        val r0 = rings[0]; val r1 = rings[1]; val r2 = rings[2]
        val r3 = rings[3]; val r4 = rings[4]; val r5 = rings[5]
        val d0 = apDelay[0]; val d1 = apDelay[1]; val d2 = apDelay[2]
        val d3 = apDelay[3]; val d4 = apDelay[4]; val d5 = apDelay[5]
        val g = ALLPASS_G
        val fieldL = fieldL
        val fieldR = fieldR
        val early = early
        val fdl = fieldDelayL
        val fdr = fieldDelayR
        val edl = earlyDelayL
        val edr = earlyDelayR
        val egl = earlyGainL
        val egr = earlyGainR
        val makeup = MAKEUP
        val ceiling = CEILING
        val margin = INTERSAMPLE_MARGIN
        val release = releaseCoef
        var lg = gain
        var pl1 = prevL1; var pl2 = prevL2; var pr1 = prevR1; var pr2 = prevR2
        var p = pos
        for (j in 0 until n) {
            val xl = dryL[j].toDouble()
            val xr = dryR[j].toDouble()
            val mid = 0.5 * (xl + xr)
            val side = 0.5 * (xl - xr)

            val anchor = (ANCHOR_GAIN * alp.run(ahp.run(mid))).toFloat()

            val src = flp.run(fhp.run(side + FIELD_MID * mid)).toFloat()
            // Left chain.
            var a = allpass(r0, p, d0, mask, g, src)
            a = allpass(r1, p, d1, mask, g, a)
            a = allpass(r2, p, d2, mask, g, a)
            // Right chain.
            var b = allpass(r3, p, d3, mask, g, src)
            b = allpass(r4, p, d4, mask, g, b)
            b = allpass(r5, p, d5, mask, g, b)
            fieldL[p] = a
            fieldR[p] = b
            early[p] = elp.run(ehp.run(mid)).toFloat()

            var l = wetL[j] + anchor + FIELD_GAIN * fieldL[(p - fdl) and mask]
            var r = wetR[j] + anchor - FIELD_GAIN * fieldR[(p - fdr) and mask]
            for (k in edl.indices) l += egl[k] * early[(p - edl[k]) and mask]
            for (k in edr.indices) r += egr[k] * early[(p - edr[k]) and mask]

            l = makeup * shelfL.run(l.toDouble()).toFloat()
            r = makeup * shelfR.run(r.toDouble()).toFloat()

            // The limiter: the sample, and a cubic estimate of the inter-sample point between the previous one and it
            // (the next sample extrapolated linearly: (-x[n-2] + 10 x[n-1] + 7 x[n]) / 16).
            val ml = (-pl2 + 10f * pl1 + 7f * l) * 0.0625f
            val mr = (-pr2 + 10f * pr1 + 7f * r) * 0.0625f
            val peak = maxOf(maxOf(abs(l), abs(r)), margin * maxOf(abs(ml), abs(mr)))
            val need = if (peak > ceiling) ceiling / peak else 1f
            lg = if (need < lg) need else lg + (need - lg) * release
            pl2 = pl1; pl1 = l; pr2 = pr1; pr1 = r
            wetL[j] = l * lg
            wetR[j] = r * lg
            p = (p + 1) and mask
        }
        pos = p
        gain = lg
        prevL1 = pl1; prevL2 = pl2; prevR1 = pr1; prevR2 = pr2
    }

    /** One Schroeder all-pass step on [ring] at [p]: returns the output for input [x]. */
    @Suppress("NOTHING_TO_INLINE")
    private inline fun allpass(ring: FloatArray, p: Int, delay: Int, mask: Int, g: Float, x: Float): Float {
        val delayed = ring[(p - delay) and mask]
        val w = x + g * delayed
        ring[p] = w
        return delayed - g * w
    }

    /** A biquad in double, a0 = 1 (direct form I). */
    private class Biquad {
        var b0 = 1.0; var b1 = 0.0; var b2 = 0.0; var a1 = 0.0; var a2 = 0.0
        private var x1 = 0.0; private var x2 = 0.0; private var y1 = 0.0; private var y2 = 0.0

        fun run(x: Double): Double {
            val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
            x2 = x1; x1 = x; y2 = y1; y1 = y
            return y
        }

        fun clear() {
            x1 = 0.0; x2 = 0.0; y1 = 0.0; y2 = 0.0
        }

        fun lowPass(hz: Double, rate: Int) {
            val w0 = 2.0 * PI * hz / rate
            val alpha = sin(w0) / (2.0 * Q)
            val c = cos(w0)
            val a0 = 1.0 + alpha
            b0 = (1.0 - c) / 2.0 / a0; b1 = (1.0 - c) / a0; b2 = b0
            a1 = -2.0 * c / a0; a2 = (1.0 - alpha) / a0
        }

        fun highPass(hz: Double, rate: Int) {
            val w0 = 2.0 * PI * hz / rate
            val alpha = sin(w0) / (2.0 * Q)
            val c = cos(w0)
            val a0 = 1.0 + alpha
            b0 = (1.0 + c) / 2.0 / a0; b1 = -(1.0 + c) / a0; b2 = b0
            a1 = -2.0 * c / a0; a2 = (1.0 - alpha) / a0
        }

        /** RBJ low shelf, shelf slope 1. */
        fun lowShelf(hz: Double, db: Double, rate: Int) {
            val a = 10.0.pow(db / 40.0)
            val w0 = 2.0 * PI * hz / rate
            val c = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt(2.0)
            val s = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1) + (a - 1) * c + s
            b0 = a * ((a + 1) - (a - 1) * c + s) / a0
            b1 = 2 * a * ((a - 1) - (a + 1) * c) / a0
            b2 = a * ((a + 1) - (a - 1) * c - s) / a0
            a1 = -2 * ((a - 1) + (a + 1) * c) / a0
            a2 = ((a + 1) + (a - 1) * c - s) / a0
        }

        private companion object {
            val Q = 1.0 / sqrt(2.0)
        }
    }

    companion object {
        /** Ring size (power of two): 42 ms at 48 kHz, more than the longest delay (12.75 ms). */
        private const val RING = 2048

        const val ANCHOR_GAIN = 0.20
        const val ANCHOR_HP_HZ = 160.0
        const val ANCHOR_LP_HZ = 6000.0

        const val FIELD_GAIN = 0.80f
        const val FIELD_MID = 0.40
        const val FIELD_HP_HZ = 280.0
        const val FIELD_LP_HZ = 6500.0
        const val ALLPASS_G = 0.5f
        val ALLPASS_LEFT_MS = doubleArrayOf(4.4, 7.0, 11.6)
        val ALLPASS_RIGHT_MS = doubleArrayOf(5.5, 8.35, 12.75)
        const val FIELD_DELAY_LEFT_MS = 10.0
        const val FIELD_DELAY_RIGHT_MS = 12.5

        /** (delay ms, gain) of the early reflections into each ear. */
        val EARLY_LEFT = listOf(6.5 to 0.10f, 9.1 to 0.07f)
        val EARLY_RIGHT = listOf(8.1 to 0.10f, 9.6 to 0.07f)

        const val SHELF_HZ = 95.0
        const val SHELF_DB = 2.5

        const val MAKEUP_DB = 2.0f
        val MAKEUP: Float = 10f.pow(MAKEUP_DB / 20f)

        /** -1 dBFS, the same threshold as the stage's soft limiter (which then never engages). */
        const val CEILING = 0.8912509f
        const val INTERSAMPLE_MARGIN = 1.06f
        const val RELEASE_MS = 80.0

        fun samples(ms: Double, rate: Int): Int = (ms * rate / 1000.0).roundToInt()
    }
}
