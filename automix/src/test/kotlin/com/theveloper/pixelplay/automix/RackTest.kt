package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Plays every single effect. */
class RackTest {
    private val rate = 44100; private val beat = 11025; private val from = 4 * beat; private val to = 36 * beat; private val n = 46 * beat

    /** Eleven and a half bars at 240, or six slow ones: kick, snare, hats, a chord that changes every bar and something like a voice, a little different left and right. */
    private val music: Bus by lazy {
        val b = Bus(n); val w = Noise.Wind(1); val ks = listOf(intArrayOf(57, 60, 64), intArrayOf(53, 57, 60), intArrayOf(48, 52, 55), intArrayOf(55, 59, 62), intArrayOf(57, 60, 64))
        for (i in 0 until n) {
            val k = i / beat; val t = i % beat; val e = t / rate.toDouble(); var x = 0.0; if (k % 2 == 0) x += 0.5 * exp(-e * 18) * sin(2 * PI * (50 * e + 5 * (1 - exp(-e * 30)))); val z = w.next().toDouble(); if (k % 2 == 1) x += 0.22 * exp(-e * 22) * z; x += 0.05 * exp(-((i % (beat / 2)) / rate.toDouble()) * 70) * z
            var l = x; var r = x; for ((q, m) in ks[k / 4 % 5].withIndex()) { val hz = 440 * semis(m - 69.0); val s = 0.05 * (sin(2 * PI * hz * i / rate) + 0.5 * sin(4 * PI * hz * i / rate) + 0.25 * sin(6 * PI * hz * i / rate)); l += s * (1 - q * 0.3); r += s * (0.4 + q * 0.3) }
            val v = 0.07 * (1 + sin(2 * PI * 3.1 * i / rate)) * (sin(2 * PI * 330 * i / rate + 0.6 * sin(2 * PI * 5 * i / rate)) + 0.4 * sin(2 * PI * 990 * i / rate)); b.l[i] = (l + v).toFloat(); b.r[i] = (r + v).toFloat()
        }; b
    }
    private val scene by lazy { Scene(IntArray(47) { it * beat }, rate, from, to, 9, Kit.of(Pcm(music.l, music.r, rate), IntArray(17) { it * beat })) }

    private fun played(e: Effect): Bus { val b = music.copy(); if (e.job == Job.LEAVE) for (i in to until n) { b.l[i] = 0f; b.r[i] = 0f }; Fx.play(e, b, scene); return b }
    /** What is wrong with an effect, and its picture. The sounds themselves are not kept: all of them together would fill the memory. */
    private val all by lazy { Rack.all.chunked(Rack.all.size / 6 + 1).map { part -> val l = ArrayList<Triple<Effect, List<String>, FloatArray>>(); l to Thread { for (e in part) { val b = played(e); l += Triple(e, faults(e, b), picture(e, b)) } }.also { it.start() } }.flatMap { (l, t) -> t.join(); l } }

    @Test fun `more than five hundred effects, each with a name of its own`() {
        assertTrue(Rack.all.size >= 500, "${Rack.all.size}"); assertEquals(Rack.all.size, Rack.all.map { it.name }.toSet().size, Rack.all.groupBy { it.name }.filter { it.value.size > 1 }.keys.toString()); assertEquals(Machine.entries.toSet(), Rack.all.map { it.machine }.toSet())
        println("effects: ${Rack.all.size}, " + Rack.all.groupingBy { it.job }.eachCount())
    }

    private fun faults(e: Effect, b: Bus): List<String> {
        val bad = ArrayList<String>(); val a = music
        run {
            var peak = 0f; var out = false; var jump = 0f
            for (i in 0 until n) { peak = max(peak, max(abs(b.l[i]), abs(b.r[i]))); if (b.l[i].isNaN() || b.r[i].isNaN()) out = true }; if (out) bad += "${e.name}: not a number"; if (peak > 1.7f) bad += "${e.name}: peak $peak"
            for (i in 0 until from step 7) if (b.l[i] != a.l[i] && e.machine != Machine.SPIN) { bad += "${e.name}: heard before its time"; break }
            // What is left at the very end, compared to the loudest second of its tail.
            fun level(x: Int, y: Int, f: (Int) -> Float): Double { var s = 1e-12; for (i in x until y) { val v = f(i); s += v * v }; return 10 * log10(s / (y - x)) }
            if (e.job == Job.LEAVE) { if (level(n - beat, n) { b.l[it] } > level(to, to + 2 * beat) { b.l[it] } + 1 && level(n - beat, n) { b.l[it] } > -50) bad += "${e.name}: the tail grows" }
            if (e.job == Job.LIFT || e.job == Job.COLOUR || e.job == Job.ARRIVE) for (i in to until n step 7) if (b.l[i] != a.l[i]) { bad += "${e.name}: goes on after its end"; break }
            if (e.job == Job.ARRIVE) for (i in to - 3 until to) if (abs(b.l[i] - a.l[i]) > 0.03f) { bad += "${e.name}: not itself at the end, ${abs(b.l[i] - a.l[i])}"; break }
            val dry = { i: Int -> if (e.job == Job.LEAVE && i >= to) 0f else a.l[i] }; val dryR = { i: Int -> if (e.job == Job.LEAVE && i >= to) 0f else a.r[i] }; val change = (from until n - beat step beat).maxOf { k -> max(level(k, k + beat) { b.l[it] - dry(it) }, level(k, k + beat) { b.r[it] - dryR(it) }) }; if (change < level(from, to) { a.l[it] } - 26) bad += "${e.name}: nobody hears it (${change.toInt()} dB)"
            // A click is a jump much harder than anything the music does.
            for (i in to + 1 until n) jump = max(jump, abs(b.l[i] - b.l[i - 1])); if (e.job == Job.LEAVE && jump > 0.75f) bad += "${e.name}: clicks $jump"
        }
        return bad
    }

    /** What an effect changes: how loud that is in six bands on both sides, four times a beat. */
    private fun picture(e: Effect, b: Bus): FloatArray {
        val f = List(5) { Filter(rate).apply { set(doubleArrayOf(150.0, 500.0, 1500.0, 4000.0, 9000.0)[it], 0.7) } }; val w = beat / 4; val t0 = (n - from) / w; val p = DoubleArray(12 * t0); val a = music
        for (i in from until from + w * t0) { val gone = e.job == Job.LEAVE && i >= to; var l = b.l[i] - (if (gone) 0f else a.l[i]); var r = b.r[i] - (if (gone) 0f else a.r[i]); val t = (i - from) / w; for (k in 0..5) { var x = l; var y = r; if (k < 5) { f[k].feed(l, r); x = f[k].lowL; y = f[k].lowR; l = f[k].highL; r = f[k].highR }; p[(t * 6 + k) * 2] += (x * x).toDouble(); p[(t * 6 + k) * 2 + 1] += (y * y).toDouble() } }
        return FloatArray(p.size) { (10 * log10(p[it] / w + 1e-6)).toFloat() }
    }

    @Test fun `each one keeps to its place, never runs away and can be heard`() { val bad = all.flatMap { it.second }; assertEquals(Rack.all.size, all.size); assertTrue(bad.isEmpty(), "${bad.size}: " + bad.take(40).joinToString("\n")) }

    @Test fun `no two of them sound the same`() {
        val prints = all.map { it.first to it.third }; val same = ArrayList<String>()
        for (i in prints.indices) for (j in i + 1 until prints.size) { val (x, p) = prints[i]; val (y, q) = prints[j]; if (x.job != y.job) continue; var d = 0.0; var c = 1; for (k in p.indices) if (p[k] > -50 || q[k] > -50) { d += (p[k] - q[k]) * (p[k] - q[k]); c++ }; d = sqrt(d / c); if (d < 0.5) same += "${x.name} = ${y.name} (${(d * 100).toInt() / 100.0} dB)" }
        assertTrue(same.isEmpty(), "${same.size}: " + same.take(40).joinToString("\n"))
    }
}
