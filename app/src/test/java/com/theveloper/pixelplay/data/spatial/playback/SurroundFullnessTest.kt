package com.theveloper.pixelplay.data.spatial.playback

import com.theveloper.pixelplay.data.spatial.SpatialFixtures
import com.theveloper.pixelplay.data.spatial.SpatialProfile
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Surround's Apple AirPods Pro–inspired HRTF layer ([SurroundFullness]) through the whole stage, fully wet:
 * as loud as stereo (K-weighted, within 1 dB), balanced between the ears, forward/clear center vocals, wider
 * than the table alone, never clipping on full-scale input (sample peak <= [SurroundFullness.CEILING] and 4x
 * true peak < 1.0) without slow gain-pumping, a mono sum that keeps its level, and unchanged stage latency.
 */
class SurroundFullnessTest {

    private val tables = SpatialPreviewTables.parse(SpatialFixtures.previewTable())

    private class Stereo(val l: FloatArray, val r: FloatArray)

    private fun surround(input: Stereo, rate: Int, fuller: Boolean = true): Stereo {
        val preset = tables.preset(SpatialProfile.SURROUND, rate)!!
        val kernel = SpatialStageKernel(enhanceSurround = fuller)
        kernel.ensureCapacity(tables)
        kernel.setRampFrames(rate * SpatialStageProcessor.RAMP_MS / 1000)
        kernel.setTarget(preset, wet = true)
        kernel.reset()
        val frames = input.l.size
        val outL = FloatArray(frames)
        val outR = FloatArray(frames)
        val block = kernel.maxBlock
        val bl = FloatArray(block); val br = FloatArray(block); val ol = FloatArray(block); val orr = FloatArray(block)
        var done = 0
        while (done < frames) {
            val n = minOf(block, frames - done)
            System.arraycopy(input.l, done, bl, 0, n)
            System.arraycopy(input.r, done, br, 0, n)
            kernel.process(bl, br, ol, orr, n)
            System.arraycopy(ol, 0, outL, done, n)
            System.arraycopy(orr, 0, outR, done, n)
            done += n
        }
        assertTrue(kernel.isFullyWet)
        return Stereo(outL, outR)
    }

    // ─── Signals ────────────────────────────────────────────────────────────────────────────

    /** Pink noise (Paul Kellet's filter on white Gaussian noise), RMS 1. */
    private fun pink(frames: Int, seed: Long): DoubleArray {
        val random = Random(seed)
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        val out = DoubleArray(frames) {
            val w = random.nextGaussian()
            b0 = 0.99886 * b0 + w * 0.0555179; b1 = 0.99332 * b1 + w * 0.0750759
            b2 = 0.96900 * b2 + w * 0.1538520; b3 = 0.86650 * b3 + w * 0.3104856
            b4 = 0.55000 * b4 + w * 0.5329522; b5 = -0.7616 * b5 - w * 0.0168980
            val y = b0 + b1 + b2 + b3 + b4 + b5 + b6 + w * 0.5362
            b6 = w * 0.115926
            y
        }
        val rms = sqrt(out.sumOf { it * it } / frames)
        for (i in out.indices) out[i] /= rms
        return out
    }

    /** Three kinds of programme: partly correlated (a band with a centre), uncorrelated, and mono. */
    private fun programmes(frames: Int): Map<String, Stereo> {
        val a = pink(frames, 1)
        val b = pink(frames, 2)
        val c = pink(frames, 3)
        return mapOf(
            "correlated" to Stereo(
                FloatArray(frames) { (0.1 * (a[it] + 0.6 * b[it])).toFloat() },
                FloatArray(frames) { (0.1 * (a[it] + 0.6 * c[it])).toFloat() },
            ),
            "uncorrelated" to Stereo(
                FloatArray(frames) { (0.1 * b[it]).toFloat() },
                FloatArray(frames) { (0.1 * c[it]).toFloat() },
            ),
            "mono" to Stereo(
                FloatArray(frames) { (0.1 * a[it]).toFloat() },
                FloatArray(frames) { (0.1 * a[it]).toFloat() },
            ),
        )
    }

    // ─── Measures ───────────────────────────────────────────────────────────────────────────

    /** BS.1770 K-weighting for any rate (the shelf and the high-pass, as the RBJ forms the standard's filters come from). */
    private class KWeighting(rate: Int) {
        private val s: DoubleArray
        private val h: DoubleArray

        init {
            val gainDb = 3.999843853973347
            val q = 0.7071752369554196
            val fc = 1681.974450955533
            val a = 10.0.pow(gainDb / 40)
            var w0 = 2 * PI * fc / rate
            var alpha = sin(w0) / (2 * q)
            var c = cos(w0)
            val sa = 2 * sqrt(a) * alpha
            var a0 = (a + 1) - (a - 1) * c + sa
            s = doubleArrayOf(
                a * ((a + 1) + (a - 1) * c + sa) / a0,
                -2 * a * ((a - 1) + (a + 1) * c) / a0,
                a * ((a + 1) + (a - 1) * c - sa) / a0,
                2 * ((a - 1) - (a + 1) * c) / a0,
                ((a + 1) - (a - 1) * c - sa) / a0,
            )
            w0 = 2 * PI * 38.13547087602444 / rate
            alpha = sin(w0) / (2 * 0.5003270373238773)
            c = cos(w0)
            a0 = 1 + alpha
            h = doubleArrayOf((1 + c) / 2 / a0, -(1 + c) / a0, (1 + c) / 2 / a0, -2 * c / a0, (1 - alpha) / a0)
        }

        fun apply(x: DoubleArray): DoubleArray = biquad(biquad(x, s), h)

        private fun biquad(x: DoubleArray, k: DoubleArray): DoubleArray {
            var x1 = 0.0; var x2 = 0.0; var y1 = 0.0; var y2 = 0.0
            return DoubleArray(x.size) { i ->
                val y = k[0] * x[i] + k[1] * x1 + k[2] * x2 - k[3] * y1 - k[4] * y2
                x2 = x1; x1 = x[i]; y2 = y1; y1 = y
                y
            }
        }
    }

    /** K-weighted loudness of a stereo pair in dB (relative: both channels' mean squares summed), from [skip] on. */
    private fun loudness(signal: Stereo, rate: Int, skip: Int): Double {
        val k = KWeighting(rate)
        val l = k.apply(DoubleArray(signal.l.size) { signal.l[it].toDouble() })
        val r = k.apply(DoubleArray(signal.r.size) { signal.r[it].toDouble() })
        return 10 * log10(meanSquare(l, skip) + meanSquare(r, skip))
    }

    /** K-weighted loudness of the mono sum `(L + R) / 2`, from [skip] on. */
    private fun monoLoudness(signal: Stereo, rate: Int, skip: Int): Double {
        val m = KWeighting(rate).apply(DoubleArray(signal.l.size) { (signal.l[it] + signal.r[it]) * 0.5 })
        return 10 * log10(meanSquare(m, skip))
    }

    private fun meanSquare(x: DoubleArray, skip: Int): Double {
        var sum = 0.0
        for (i in skip until x.size) sum += x[i] * x[i]
        return sum / (x.size - skip)
    }

    private fun meanSquare(x: FloatArray, skip: Int): Double {
        var sum = 0.0
        for (i in skip until x.size) sum += x[i].toDouble() * x[i]
        return sum / (x.size - skip)
    }

    /** The largest value between samples, by 4x windowed-sinc interpolation (32 taps a side, Hann window). */
    private fun truePeak(x: FloatArray, skip: Int): Double {
        val half = 32
        var peak = 0.0
        for (i in skip until x.size - half) {
            peak = maxOf(peak, abs(x[i].toDouble()))
            for (phase in 1..3) {
                val frac = phase / 4.0
                var sum = 0.0
                for (k in -half + 1..half) {
                    val t = k - frac
                    val sinc = sin(PI * t) / (PI * t)
                    val window = 0.5 + 0.5 * cos(PI * t / half)
                    sum += x[i + k] * sinc * window
                }
                peak = maxOf(peak, abs(sum))
            }
        }
        return peak
    }

    // ─── Tests ──────────────────────────────────────────────────────────────────────────────

    @Test
    fun `surround is as loud as stereo within 1 dB at both rates`() {
        for (rate in SpatialPreviewTables.RATES) {
            val frames = rate * 4
            for ((name, input) in programmes(frames)) {
                val out = surround(input, rate)
                val diff = loudness(out, rate, rate / 2) - loudness(input, rate, rate / 2)
                println("surround loudness, $name at $rate Hz: %+.2f dB".format(diff))
                assertTrue(abs(diff) <= 1.0, "$name at $rate Hz: $diff dB from stereo")
            }
        }
    }

    @Test
    fun `energy stays balanced between the ears`() {
        val rate = 48_000
        for ((name, input) in programmes(rate * 4)) {
            val out = surround(input, rate)
            val balance = 10 * log10(meanSquare(out.l, rate / 2) / meanSquare(out.r, rate / 2))
            assertTrue(abs(balance) <= 0.5, "$name: left vs right $balance dB")
        }
    }

    @Test
    fun `the mono sum keeps its level`() {
        for (rate in SpatialPreviewTables.RATES) {
            for ((name, input) in programmes(rate * 4)) {
                val out = surround(input, rate)
                val diff = monoLoudness(out, rate, rate / 2) - monoLoudness(input, rate, rate / 2)
                assertTrue(abs(diff) <= 1.5, "$name at $rate Hz: mono sum moved $diff dB")
            }
        }
    }

    @Test
    fun `surround is wider than the table alone`() {
        val rate = 48_000
        val input = programmes(rate * 4).getValue("correlated")
        fun correlation(s: Stereo): Double {
            var lr = 0.0; var ll = 0.0; var rr = 0.0
            for (i in rate / 2 until s.l.size) {
                lr += s.l[i].toDouble() * s.r[i]; ll += s.l[i].toDouble() * s.l[i]; rr += s.r[i].toDouble() * s.r[i]
            }
            return lr / sqrt(ll * rr)
        }
        val plain = correlation(surround(input, rate, fuller = false))
        val fuller = correlation(surround(input, rate))
        assertTrue(fuller < plain, "interaural correlation $fuller, table alone $plain")
    }

    @Test
    fun `full-scale input never clips`() {
        for (rate in SpatialPreviewTables.RATES) {
            val frames = rate * 2
            val sine = FloatArray(frames) { sin(2 * PI * 1000.0 * it / rate).toFloat() }
            val square = FloatArray(frames) { sign(sin(2 * PI * 997.0 * it / rate)).toFloat() }
            val a = pink(frames, 11)
            val b = pink(frames, 12)
            val c = pink(frames, 13)
            val crushedL = FloatArray(frames) { (0.45 * (a[it] + 0.5 * b[it])).coerceIn(-1.0, 1.0).toFloat() }
            val crushedR = FloatArray(frames) { (0.45 * (a[it] + 0.5 * c[it])).coerceIn(-1.0, 1.0).toFloat() }
            val cases = mapOf(
                "sine" to Stereo(sine, sine.copyOf()),
                "square" to Stereo(square, square.copyOf()),
                "square, one side" to Stereo(square.copyOf(), FloatArray(frames)),
                "clipped noise" to Stereo(crushedL, crushedR),
            )
            for ((name, input) in cases) {
                val out = surround(input, rate)
                var samplePeak = 0f
                for (i in out.l.indices) samplePeak = maxOf(samplePeak, abs(out.l[i]), abs(out.r[i]))
                assertTrue(samplePeak <= SurroundFullness.CEILING + 1e-4f, "$name at $rate Hz: sample peak $samplePeak")
                val truePeak = maxOf(truePeak(out.l, rate / 4), truePeak(out.r, rate / 4))
                assertTrue(truePeak < 1.0, "$name at $rate Hz: true peak $truePeak")
            }
        }
    }

    @Test
    fun `the stage's latency is unchanged`() {
        for (rate in SpatialPreviewTables.RATES) {
            val input = programmes(rate).getValue("correlated")
            val lowDelay = tables.preset(SpatialProfile.SURROUND, rate)!!.lowDelay
            val plain = lagOf(input, surround(input, rate, fuller = false))
            val fuller = lagOf(input, surround(input, rate))
            assertEquals(plain, fuller, "at $rate Hz")
            assertTrue(abs(fuller - lowDelay) <= 8, "at $rate Hz: lag $fuller, lowDelay $lowDelay")
        }
    }

    /** The lag (0..300 frames) at which the output's mono sum best matches the input's. */
    private fun lagOf(input: Stereo, output: Stereo): Int {
        val n = input.l.size - 400
        var best = 0
        var bestValue = Double.NEGATIVE_INFINITY
        for (lag in 0 until 300) {
            var sum = 0.0
            for (i in 0 until n) sum += (input.l[i] + input.r[i]).toDouble() * (output.l[i + lag] + output.r[i + lag])
            if (sum > bestValue) {
                bestValue = sum
                best = lag
            }
        }
        return best
    }

    @Test
    fun `silence stays silent and a reset forgets the room`() {
        val rate = 48_000
        val fuller = SurroundFullness()
        fuller.configure(rate)
        val n = 512
        val l = FloatArray(n) { 0.5f }
        val r = FloatArray(n) { -0.5f }
        fuller.process(l, r, FloatArray(n) { 0.5f }, FloatArray(n) { -0.5f }, n)
        fuller.reset()
        val zl = FloatArray(n)
        val zr = FloatArray(n)
        fuller.process(zl, zr, FloatArray(n), FloatArray(n), n)
        assertTrue(zl.all { it == 0f } && zr.all { it == 0f }, "silence in, silence out after a reset")
        assertEquals(1f, fuller.limiterGain)
    }

    @Test
    fun `center vocals are louder and more forward than the table alone`() {
        val rate = 48_000
        val frames = rate * 2
        // Multi-tone vocal-presence band (1.2–4.0 kHz) avoids single-frequency comb-filter lottery while
        // measuring true perceptual center-vocal projection over the plain table.
        val freqs = doubleArrayOf(1200.0, 1700.0, 2200.0, 2800.0, 3400.0, 4000.0)
        val scale = 0.2 / freqs.size
        val vocal = FloatArray(frames) { i ->
            var sum = 0.0
            for (f in freqs) sum += sin(2 * PI * f * i / rate)
            (scale * sum).toFloat()
        }
        val input = Stereo(vocal, vocal.copyOf())
        val plain = surround(input, rate, fuller = false)
        val fuller = surround(input, rate, fuller = true)
        val plainDb = monoLoudness(plain, rate, rate / 2)
        val fullerDb = monoLoudness(fuller, rate, rate / 2)
        assertTrue(fullerDb - plainDb >= 3.5, "vocal presence lift ${fullerDb - plainDb} dB over plain table")
    }

    @Test
    fun `loud playback stays punchy without slow pumping after a transient`() {
        val rate = 48_000
        val fuller = SurroundFullness()
        fuller.configure(rate)
        val zeros = FloatArray(rate / 10)
        // 100 ms of loud 1 kHz stereo audio below soft knee: true-peak guard must stay completely open.
        val steadyFrames = rate / 10
        val steadyL = FloatArray(steadyFrames) { (0.62 * sin(2 * PI * 1000.0 * it / rate)).toFloat() }
        val steadyR = steadyL.copyOf()
        fuller.process(steadyL, steadyR, zeros, zeros, steadyFrames)
        assertTrue(fuller.limiterGain >= 0.999f, "guard should stay inactive on clean loud audio: ${fuller.limiterGain}")

        // 5 ms full-scale square burst on the left ear only, followed by 25 ms of steady audio.
        val burstFrames = rate / 200
        val burstL = FloatArray(burstFrames) { sign(sin(2 * PI * 997.0 * it / rate)).toFloat() }
        val burstR = FloatArray(burstFrames) { (0.62 * sin(2 * PI * 1000.0 * it / rate)).toFloat() }
        fuller.process(burstL, burstR, FloatArray(burstFrames), FloatArray(burstFrames), burstFrames)

        // 25 ms later (5x ISP_RELEASE_MS), the micro-guard has recovered — no 80 ms mushy mix ducking.
        val tailFrames = rate / 40
        val tailL = FloatArray(tailFrames) { (0.62 * sin(2 * PI * 1000.0 * it / rate)).toFloat() }
        val tailR = tailL.copyOf()
        fuller.process(tailL, tailR, FloatArray(tailFrames), FloatArray(tailFrames), tailFrames)
        assertTrue(fuller.limiterGain >= 0.98f, "guard should recover rapidly after transient: ${fuller.limiterGain}")
    }

    @Test
    fun `left-panned content stays anchored to the left side of the virtual stage`() {
        val rate = 48_000
        val frames = rate * 2
        val p = pink(frames, 7)
        val input = Stereo(FloatArray(frames) { (0.15 * p[it]).toFloat() }, FloatArray(frames))
        val out = surround(input, rate)
        val leftPower = meanSquare(out.l, rate / 2)
        val rightPower = meanSquare(out.r, rate / 2)
        assertTrue(leftPower > rightPower * 2.0, "left power $leftPower should clearly exceed right power $rightPower")
    }
}
