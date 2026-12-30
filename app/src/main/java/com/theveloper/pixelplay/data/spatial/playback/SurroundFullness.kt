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
import kotlin.math.tanh

/**
 * Surround's Apple AirPods Pro–inspired HRTF spatializer layer, run by [SpatialStageKernel] on the Surround preset's
 * wet signal (after the table's measured ±30° front HRIR + sparse room, and before the wet/dry crossfade). The table
 * asset itself is untouched so the worker golden test still matches bit-for-bit (`limitOutput = false`).
 *
 * Architecture (zero added latency, no allocations after construction):
 * 1. **Adaptive primary–ambient coherence analysis**: tracks smoothed mid vs. side energy (`COHERENCE_MS`) so dry
 *    center-panned vocals stay focused in front while wide stereo elements expand cleanly into the surround dome.
 * 2. **Virtual Front-Center (`0°` azimuth) HRTF vocal speaker**: band-passed `mid` ([ANCHOR_HP_HZ]..[ANCHOR_LP_HZ])
 *    shaped with a frontal concha vocal-presence lift (+[VOCAL_PRESENCE_DB] dB at [VOCAL_PRESENCE_HZ] Hz) and a
 *    subtle frontal pinna externalization notch ([FRONT_PINNA_NOTCH_DB] dB at [FRONT_PINNA_NOTCH_HZ] Hz), placing
 *    vocals noticeably louder, clearer, and projected in front of the listener rather than inside the head.
 * 3. **Dual Virtual Surround HRTF speakers (`Ls` at `-105°`, `Rs` at `+105°`)**: Gerzon/Trifield-derived left and
 *    right surround feeds (`±SIDE_GAIN * side + midBleed * mid`), decorrelated by independent 3-stage Schroeder
 *    all-pass chains and pre-delayed into the Haas envelopment window ([SURROUND_PRE_DELAY_LEFT_MS] /
 *    [SURROUND_PRE_DELAY_RIGHT_MS]), then binaurally rendered with a Brown–Duda structural HRTF:
 *    - Ipsilateral ear gets a lateral/rear pinna & vocal-pocket dip ([SURROUND_PINNA_DB] dB at [SURROUND_PINNA_HZ] Hz)
 *      so the wrap-around stage never masks the front vocals.
 *    - Contralateral ear receives the Woodworth–Schouten physical ITD ([SURROUND_ITD_MS] ms) and a Brown–Duda
 *      head-shadow diffraction shelf ([HEAD_SHADOW_DB] dB above [HEAD_SHADOW_HZ] Hz) at [SURROUND_CONTRA_GAIN].
 * 4. **Binaural early wall reflections**: warm wall-damped ([EARLY_HP_HZ]..[EARLY_LP_HZ]) lateral reflections with
 *    cross-ear ITD ([EARLY_ITD_MS] ms) for natural out-of-head room externalization without cavernous echo.
 * 5. **Low end**: tight RBJ low shelf (+[SHELF_DB] dB under [SHELF_HZ] Hz) keeping bass deep without muddying vocals.
 * 6. **Loud, non-mushy output with true-peak anti-clipping**: removes the slow 80 ms stereo-linked pumping limiter.
 *    Uses [MAKEUP_DB] make-up, a memoryless $C^2$-smooth `tanh` soft saturator (100% linear up to [SOFT_KNEE],
 *    rounding peak tips cleanly toward [CEILING] with zero mix ducking), plus an independent per-ear ultrafast
 *    ([ISP_RELEASE_MS] ms) inter-sample true-peak micro-guard that stays inactive (`1.0`) on normal music while
 *    strictly preventing DAC inter-sample clipping (`truePeak < 1.0`) even on full-scale square waves.
 *
 * Not thread-safe; no allocation after construction (the rings are sized for 48 kHz with room to spare).
 */
internal class SurroundFullness {

    private var rate = 0

    // Front-center vocal speaker (0° HRTF): bandpass + vocal presence + frontal pinna cue.
    private val ahp = Biquad()
    private val alp = Biquad()
    private val vocalPresence = Biquad()
    private val frontPinna = Biquad()

    // Surround virtual speaker feeds (±105° HRTF): side & mid band-limiting, lateral/rear pinna, Brown–Duda head shadow.
    private val shp = Biquad()
    private val slp = Biquad()
    private val fhpMid = Biquad()
    private val flpMid = Biquad()
    private val surrPinnaL = Biquad()
    private val surrPinnaR = Biquad()
    private val headShadowL = Biquad()
    private val headShadowR = Biquad()

    // Warm wall-damped binaural early reflections (left and right sources).
    private val ehpL = Biquad()
    private val elpL = Biquad()
    private val ehpR = Biquad()
    private val elpR = Biquad()

    // Tight low-end shelf.
    private val shelfL = Biquad()
    private val shelfR = Biquad()

    // All-pass decorrelator rings (w[n] = x[n] + g w[n - D]; y[n] = -g w[n] + w[n - D]).
    private val apRings = Array(6) { FloatArray(RING) }
    private val apDelay = IntArray(6)

    // Delay rings: Ls/Rs after all-passes (for pre-delay + Woodworth–Schouten ITD), and early reflection sources.
    private val fieldL = FloatArray(RING)
    private val fieldR = FloatArray(RING)
    private val earlyL = FloatArray(RING)
    private val earlyR = FloatArray(RING)
    private var fieldDelayL = 0
    private var fieldDelayR = 0
    private var surroundItdSamples = 0
    private var earlyWallL = 0
    private var earlyWallR = 0
    private var earlyCrossL = 0
    private var earlyCrossR = 0
    private var earlyBackL = 0
    private var earlyBackR = 0

    private var pos = 0

    // Adaptive coherence tracker (smoothed band-limited mid vs. side energy).
    private var coherenceCoef = 0.0
    private var eMid = 0.0
    private var eSide = 0.0

    // Per-channel ultrafast inter-sample true-peak micro-guard (inactive = 1f on normal music).
    private var ispGainL = 1f
    private var ispGainR = 1f
    private var ispReleaseCoef = 0f
    private var prevL1 = 0f
    private var prevL2 = 0f
    private var prevR1 = 0f
    private var prevR2 = 0f

    /** The true-peak micro-guard's gain right now (1: inactive/transparent), for tests. */
    val limiterGain: Float get() = minOf(ispGainL, ispGainR)

    /** Coefficients and delays for [sampleRate]; nothing to do when it did not change. Keeps the state. */
    fun configure(sampleRate: Int) {
        if (sampleRate == rate || sampleRate <= 0) return
        rate = sampleRate

        // Front-center vocal speaker (0° HRTF).
        ahp.highPass(ANCHOR_HP_HZ, sampleRate)
        alp.lowPass(ANCHOR_LP_HZ, sampleRate)
        vocalPresence.peaking(VOCAL_PRESENCE_HZ, VOCAL_PRESENCE_DB, VOCAL_PRESENCE_Q, sampleRate)
        frontPinna.peaking(FRONT_PINNA_NOTCH_HZ, FRONT_PINNA_NOTCH_DB, FRONT_PINNA_NOTCH_Q, sampleRate)

        // Virtual surround speakers (±105° Brown–Duda HRTF).
        shp.highPass(FIELD_HP_HZ, sampleRate)
        slp.lowPass(FIELD_LP_HZ, sampleRate)
        fhpMid.highPass(FIELD_HP_HZ, sampleRate)
        flpMid.lowPass(FIELD_LP_HZ, sampleRate)
        surrPinnaL.peaking(SURROUND_PINNA_HZ, SURROUND_PINNA_DB, SURROUND_PINNA_Q, sampleRate)
        surrPinnaR.peaking(SURROUND_PINNA_HZ, SURROUND_PINNA_DB, SURROUND_PINNA_Q, sampleRate)
        headShadowL.highShelf(HEAD_SHADOW_HZ, HEAD_SHADOW_DB, HEAD_SHADOW_SLOPE, sampleRate)
        headShadowR.highShelf(HEAD_SHADOW_HZ, HEAD_SHADOW_DB, HEAD_SHADOW_SLOPE, sampleRate)

        // Warm binaural early wall reflections.
        ehpL.highPass(EARLY_HP_HZ, sampleRate)
        elpL.lowPass(EARLY_LP_HZ, sampleRate)
        ehpR.highPass(EARLY_HP_HZ, sampleRate)
        elpR.lowPass(EARLY_LP_HZ, sampleRate)

        // Tight low shelf.
        shelfL.lowShelf(SHELF_HZ, SHELF_DB, sampleRate)
        shelfR.lowShelf(SHELF_HZ, SHELF_DB, sampleRate)

        for (i in 0 until 3) {
            apDelay[i] = samples(ALLPASS_LEFT_MS[i], sampleRate)
            apDelay[i + 3] = samples(ALLPASS_RIGHT_MS[i], sampleRate)
        }
        fieldDelayL = samples(SURROUND_PRE_DELAY_LEFT_MS, sampleRate)
        fieldDelayR = samples(SURROUND_PRE_DELAY_RIGHT_MS, sampleRate)
        surroundItdSamples = samples(SURROUND_ITD_MS, sampleRate)

        val earlyItd = samples(EARLY_ITD_MS, sampleRate)
        earlyWallL = samples(EARLY_WALL_LEFT_MS, sampleRate)
        earlyWallR = samples(EARLY_WALL_RIGHT_MS, sampleRate)
        earlyCrossL = earlyWallR + earlyItd
        earlyCrossR = earlyWallL + earlyItd
        earlyBackL = samples(EARLY_BACK_LEFT_MS, sampleRate)
        earlyBackR = samples(EARLY_BACK_RIGHT_MS, sampleRate)

        coherenceCoef = 1.0 - exp(-1.0 / (COHERENCE_MS * sampleRate / 1000.0))
        ispReleaseCoef = (1.0 - exp(-1.0 / (ISP_RELEASE_MS * sampleRate / 1000.0))).toFloat()
    }

    /** Back to silence: empty rings, filters, and coherence/guard states. */
    fun reset() {
        ahp.clear(); alp.clear(); vocalPresence.clear(); frontPinna.clear()
        shp.clear(); slp.clear(); fhpMid.clear(); flpMid.clear()
        surrPinnaL.clear(); surrPinnaR.clear(); headShadowL.clear(); headShadowR.clear()
        ehpL.clear(); elpL.clear(); ehpR.clear(); elpR.clear()
        shelfL.clear(); shelfR.clear()
        for (ring in apRings) Arrays.fill(ring, 0f)
        Arrays.fill(fieldL, 0f)
        Arrays.fill(fieldR, 0f)
        Arrays.fill(earlyL, 0f)
        Arrays.fill(earlyR, 0f)
        pos = 0
        eMid = 0.0
        eSide = 0.0
        ispGainL = 1f
        ispGainR = 1f
        prevL1 = 0f; prevL2 = 0f; prevR1 = 0f; prevR2 = 0f
    }

    /**
     * Processes [n] frames in place: [wetL]/[wetR] are the table's ±30° front HRIR output and become Surround's
     * HRTF-spatialized output; [dryL]/[dryR] are the dry input lined up with them (read only).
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
        val earlyL = earlyL
        val earlyR = earlyR
        val fdl = fieldDelayL
        val fdr = fieldDelayR
        val itd = surroundItdSamples
        val ewl = earlyWallL; val ewr = earlyWallR
        val ecl = earlyCrossL; val ecr = earlyCrossR
        val ebl = earlyBackL; val ebr = earlyBackR
        val makeup = MAKEUP
        val cohCoef = coherenceCoef
        var midEnergy = eMid
        var sideEnergy = eSide
        val knee = SOFT_KNEE
        val ceiling = CEILING
        val headroom = ceiling - knee
        val invHeadroom = 1f / headroom
        val ispRelease = ispReleaseCoef
        var gl = ispGainL
        var gr = ispGainR
        var pl1 = prevL1; var pl2 = prevL2; var pr1 = prevR1; var pr2 = prevR2
        var p = pos
        for (j in 0 until n) {
            val xl = dryL[j].toDouble()
            val xr = dryR[j].toDouble()
            val mid = 0.5 * (xl + xr)
            val side = 0.5 * (xl - xr)

            // 1. Band-limited primary (mid) & ambient (side) extraction + adaptive coherence.
            val midVocal = alp.run(ahp.run(mid))
            val sideBand = slp.run(shp.run(side))
            val midField = flpMid.run(fhpMid.run(mid))
            midEnergy += cohCoef * (midField * midField - midEnergy)
            sideEnergy += cohCoef * (sideBand * sideBand - sideEnergy)
            val coherence = midEnergy / (midEnergy + sideEnergy + COHERENCE_EPS)

            // 2. Virtual Front-Center (0° azimuth) HRTF vocal speaker: louder, forward, externalized.
            val centerScale = CENTER_BASE + CENTER_COHERENCE_SPAN * coherence
            val vocalShaped = frontPinna.run(vocalPresence.run(midVocal))
            val anchor = (ANCHOR_GAIN * centerScale * vocalShaped).toFloat()

            // 3. Dual Virtual Surround HRTF speakers (Ls at -105°, Rs at +105°).
            val midBleed = SURROUND_MID_BASE + SURROUND_MID_AMBIENT_SPAN * (1.0 - coherence)
            val lsRaw = (SURROUND_SIDE_GAIN * sideBand + midBleed * midField).toFloat()
            val rsRaw = (-SURROUND_SIDE_GAIN * sideBand + midBleed * midField).toFloat()

            var a = allpass(r0, p, d0, mask, g, lsRaw)
            a = allpass(r1, p, d1, mask, g, a)
            a = allpass(r2, p, d2, mask, g, a)

            var b = allpass(r3, p, d3, mask, g, rsRaw)
            b = allpass(r4, p, d4, mask, g, b)
            b = allpass(r5, p, d5, mask, g, b)

            fieldL[p] = a
            fieldR[p] = b

            val lsIpsi = surrPinnaL.run(fieldL[(p - fdl) and mask].toDouble()).toFloat()
            val rsIpsi = surrPinnaR.run(fieldR[(p - fdr) and mask].toDouble()).toFloat()
            val lsContra = headShadowL.run(fieldL[(p - fdl - itd) and mask].toDouble()).toFloat()
            val rsContra = headShadowR.run(fieldR[(p - fdr - itd) and mask].toDouble()).toFloat()

            val surrL = SURROUND_IPSI_GAIN * lsIpsi + SURROUND_CONTRA_GAIN * rsContra
            val surrR = SURROUND_IPSI_GAIN * rsIpsi + SURROUND_CONTRA_GAIN * lsContra

            // 4. Warm binaural early wall reflections (lateral wall + cross-ear ITD + back corner).
            earlyL[p] = elpL.run(ehpL.run(xl)).toFloat()
            earlyR[p] = elpR.run(ehpR.run(xr)).toFloat()
            val reflL = EARLY_WALL_GAIN * earlyL[(p - ewl) and mask] +
                EARLY_CROSS_GAIN * earlyR[(p - ecl) and mask] +
                EARLY_BACK_GAIN * earlyR[(p - ebl) and mask]
            val reflR = EARLY_WALL_GAIN * earlyR[(p - ewr) and mask] +
                EARLY_CROSS_GAIN * earlyL[(p - ecr) and mask] +
                EARLY_BACK_GAIN * earlyL[(p - ebr) and mask]

            // 5. Sum virtual stage + tight low-end shelf + make-up loudness.
            var l = wetL[j] + anchor + surrL + reflL
            var r = wetR[j] + anchor + surrR + reflR
            l = makeup * shelfL.run(l.toDouble()).toFloat()
            r = makeup * shelfR.run(r.toDouble()).toFloat()

            // 6a. Memoryless C²-smooth soft saturator (100% linear below SOFT_KNEE, zero mix pumping).
            val al = abs(l)
            if (al > knee) {
                val s = knee + headroom * tanh(((al - knee) * invHeadroom).toDouble()).toFloat()
                l = if (l < 0f) -s else s
            }
            val ar = abs(r)
            if (ar > knee) {
                val s = knee + headroom * tanh(((ar - knee) * invHeadroom).toDouble()).toFloat()
                r = if (r < 0f) -s else s
            }

            // 6b. Per-channel ultrafast inter-sample true-peak micro-guard (inactive = 1f on normal music;
            // catches steep high-frequency Gibbs overshoots before they exceed 1.0 in DAC reconstruction).
            val midL = (-pl2 + 6f * pl1 + 3f * l) * 0.125f
            val leadL = l + ISP_LEAD_FACTOR * (l - pl1)
            val peakL = maxOf(abs(l), maxOf(ISP_MID_MARGIN * abs(midL), abs(leadL)))
            val needL = if (peakL > ceiling) ceiling / peakL else 1f
            gl = if (needL < gl) needL else gl + (needL - gl) * ispRelease
            pl2 = pl1; pl1 = l

            val midR = (-pr2 + 6f * pr1 + 3f * r) * 0.125f
            val leadR = r + ISP_LEAD_FACTOR * (r - pr1)
            val peakR = maxOf(abs(r), maxOf(ISP_MID_MARGIN * abs(midR), abs(leadR)))
            val needR = if (peakR > ceiling) ceiling / peakR else 1f
            gr = if (needR < gr) needR else gr + (needR - gr) * ispRelease
            pr2 = pr1; pr1 = r

            wetL[j] = l * gl
            wetR[j] = r * gr
            p = (p + 1) and mask
        }
        pos = p
        eMid = midEnergy
        eSide = sideEnergy
        ispGainL = gl
        ispGainR = gr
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

        /** RBJ peaking EQ. */
        fun peaking(hz: Double, db: Double, q: Double, rate: Int) {
            val a = 10.0.pow(db / 40.0)
            val w0 = 2.0 * PI * hz / rate
            val alpha = sin(w0) / (2.0 * q)
            val c = cos(w0)
            val a0 = 1.0 + alpha / a
            b0 = (1.0 + alpha * a) / a0
            b1 = -2.0 * c / a0
            b2 = (1.0 - alpha * a) / a0
            a1 = -2.0 * c / a0
            a2 = (1.0 - alpha / a) / a0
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

        /** RBJ high shelf with configurable shelf slope [slope] (used for Brown–Duda head-shadow diffraction). */
        fun highShelf(hz: Double, db: Double, slope: Double, rate: Int) {
            val a = 10.0.pow(db / 40.0)
            val w0 = 2.0 * PI * hz / rate
            val c = cos(w0)
            val alpha = sin(w0) / 2.0 * sqrt((a + 1.0 / a) * (1.0 / slope - 1.0) + 2.0)
            val s = 2.0 * sqrt(a) * alpha
            val a0 = (a + 1.0) - (a - 1.0) * c + s
            b0 = a * ((a + 1.0) + (a - 1.0) * c + s) / a0
            b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * c) / a0
            b2 = a * ((a + 1.0) + (a - 1.0) * c - s) / a0
            a1 = 2.0 * ((a - 1.0) - (a + 1.0) * c) / a0
            a2 = ((a + 1.0) - (a - 1.0) * c - s) / a0
        }

        private companion object {
            val Q = 1.0 / sqrt(2.0)
        }
    }

    companion object {
        /** Ring size (power of two): 42.6 ms at 48 kHz, well above the longest delay (~13.5 ms). */
        private const val RING = 2048

        // Adaptive primary–ambient coherence tracker.
        const val COHERENCE_MS = 25.0
        private const val COHERENCE_EPS = 1e-12

        // Virtual Front-Center (0° azimuth) HRTF vocal speaker (focused on vocal presence/clarity band so
        // lower-mids stay spacious and wide while lead vocals sit forward and clear).
        const val ANCHOR_GAIN = 0.22
        const val CENTER_BASE = 0.85
        const val CENTER_COHERENCE_SPAN = 0.15
        const val ANCHOR_HP_HZ = 650.0
        const val ANCHOR_LP_HZ = 6500.0
        const val VOCAL_PRESENCE_HZ = 2800.0
        const val VOCAL_PRESENCE_DB = 3.2
        const val VOCAL_PRESENCE_Q = 0.9
        const val FRONT_PINNA_NOTCH_HZ = 7600.0
        const val FRONT_PINNA_NOTCH_DB = -2.5
        const val FRONT_PINNA_NOTCH_Q = 2.6

        // Dual Virtual Surround HRTF speakers (Ls -105°, Rs +105°).
        const val FIELD_HP_HZ = 220.0
        const val FIELD_LP_HZ = 7500.0
        const val SURROUND_SIDE_GAIN = 0.96
        const val SURROUND_MID_BASE = 0.54
        const val SURROUND_MID_AMBIENT_SPAN = 0.06
        const val ALLPASS_G = 0.5f
        val ALLPASS_LEFT_MS = doubleArrayOf(4.4, 7.0, 11.6)
        val ALLPASS_RIGHT_MS = doubleArrayOf(5.5, 8.35, 12.75)
        const val SURROUND_PRE_DELAY_LEFT_MS = 10.0
        const val SURROUND_PRE_DELAY_RIGHT_MS = 12.5
        /** Woodworth–Schouten ITD for ±105° surround azimuth on a standard 8.75 cm head radius (~0.58 ms). */
        const val SURROUND_ITD_MS = 0.58
        const val SURROUND_IPSI_GAIN = 0.90f
        const val SURROUND_CONTRA_GAIN = 0.22f
        /** Lateral/rear pinna timbre + vocal-pocket dip so surround envelopment stays behind the front vocals. */
        const val SURROUND_PINNA_HZ = 3200.0
        const val SURROUND_PINNA_DB = -2.2
        const val SURROUND_PINNA_Q = 0.9
        /** Brown–Duda contralateral head-shadow diffraction shelf. */
        const val HEAD_SHADOW_HZ = 1300.0
        const val HEAD_SHADOW_DB = -8.5
        const val HEAD_SHADOW_SLOPE = 0.7

        // Warm binaural early wall reflections for natural room externalization.
        const val EARLY_HP_HZ = 250.0
        const val EARLY_LP_HZ = 4200.0
        const val EARLY_WALL_LEFT_MS = 6.8
        const val EARLY_WALL_RIGHT_MS = 7.9
        const val EARLY_ITD_MS = 0.45
        const val EARLY_BACK_LEFT_MS = 11.8
        const val EARLY_BACK_RIGHT_MS = 12.9
        const val EARLY_WALL_GAIN = 0.15f
        const val EARLY_CROSS_GAIN = 0.06f
        const val EARLY_BACK_GAIN = 0.09f

        // Tight low-end shelf.
        const val SHELF_HZ = 85.0
        const val SHELF_DB = 1.8

        // Loudness make-up matching stereo parity across mono, correlated, and wide programmes.
        const val MAKEUP_DB = 1.85f
        val MAKEUP: Float = 10f.pow(MAKEUP_DB / 20f)

        // Zero-pumping output stage: C² soft saturator + ultrafast inter-sample true-peak micro-guard.
        /** -2.27 dBFS: 100% untouched linear pass-through below this threshold. */
        const val SOFT_KNEE = 0.77f
        /** -1.11 dBFS: punchy ceiling leaving ~13.6% inter-sample headroom so sharp transients never exceed 1.0 true peak. */
        const val CEILING = 0.88f
        const val ISP_LEAD_FACTOR = 0.30f
        const val ISP_MID_MARGIN = 1.04f
        const val ISP_RELEASE_MS = 5.0

        fun samples(ms: Double, rate: Int): Int = (ms * rate / 1000.0).roundToInt()
    }
}
