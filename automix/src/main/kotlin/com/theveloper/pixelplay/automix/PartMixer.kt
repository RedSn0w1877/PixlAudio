package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin

/**
 * The best way to mix two songs: every instrument changes hands on its own. One drummer at a time, one bass at a time, the last
 * line is sung to its end before the next voice begins, and the harmonies melt into each other over the whole length.
 */
internal object PartMixer {
    /** Gain over time: points joined by smooth curves. */
    private class Hand(start: Double) {
        private val at = ArrayList<Int>().apply { add(Int.MIN_VALUE / 2) }; private val g = ArrayList<Double>().apply { add(start) }; private var k = 0
        fun to(from: Int, until: Int, gain: Double): Hand { at += max(from, at.last() + 1); g += g.last(); at += max(until, at.last() + 1); g += gain; return this }
        fun of(i: Int): Double {
            while (k + 1 < at.size && at[k + 1] <= i) k++
            if (k + 1 >= at.size || g[k] == g[k + 1]) return g[k]
            val u = (i - at[k]).toDouble() / (at[k + 1] - at[k]); return g[k] + (g[k + 1] - g[k]) * (0.5 - 0.5 * cos(PI * u))
        }
    }

    fun blend(p: MixPlan, a: Pcm, b: Pcm, pa: Parts, pb: Parts): RenderedMix {
        val rate = a.rate; val g = MixRenderer.Grid(p, rate); val n = g.n; val meets = g.meets; val leaves = g.leaves; val bars = p.bars; val beat = g.beat
        val loop = p.style == MixStyle.LOOP; val first = p.exit - bars

        fun level(s: SongMap, f: (Bar) -> Double) = s.bars.map(f).sorted().let { it[it.size * 17 / 20] }
        fun plays(s: SongMap, from: Int, f: (Bar) -> Double): BooleanArray { val full = level(s, f); return BooleanArray(bars + 2) { k -> s.bars.getOrNull(from + k)?.let { f(it) > max(full - 13, -44.0) } ?: false } }

        // When does the new song take an instrument over? At the swap, or as soon as it has it, or earlier if the old song has stopped.
        fun handover(f: (Bar) -> Double): Int {
            if (loop) return bars
            val x = plays(p.a, first, f); val y = plays(p.b, p.entry, f); val s = (p.swapBeat / g.meter).coerceIn(1, bars)
            val k = (min(s, bars / 2)..bars).firstOrNull { y[it] && (it + 1 > bars || y[it + 1]) } ?: bars
            val silent = (0..bars).firstOrNull { j -> (j until bars).none { x[it] } } ?: bars
            return min(k, silent)
        }
        val kd = handover { it.drums }; var kb = handover { it.bass }; if (kb - kd == 1 || kd - kb == 1) kb = max(kb, kd).coerceAtMost(bars)
        val quick = rate / 100

        // Voices: whoever sings finishes the line, then it is the other one's turn.
        fun lines(s: SongMap, marks: IntArray, to: IntArray) = s.voice.map { g.place(marks, to, (it.from * rate).toInt()) to g.place(marks, to, (it.to * rate).toInt()) }.filter { it.second > 0 && it.first < n }
        val sungA = lines(p.a, g.marksA, g.forA).filter { it.first < leaves }; val sungB = lines(p.b, g.marksB, g.forB).filter { it.second > meets }
        val begins = sungB.firstOrNull()?.first ?: Int.MAX_VALUE
        var quiet = leaves; var thrown = false
        if (sungA.any { it.second > begins - rate / 5 }) {
            val last = sungA.lastOrNull { it.first < begins - rate * 3 / 10 }
            quiet = when {
                last == null -> meets
                last.second <= begins + rate * 7 / 10 -> last.second + rate / 25
                else -> { thrown = true; begins - rate / 20 }
            }.coerceIn(meets, leaves)
        }
        val voiceA = Hand(1.0).to(quiet, min(quiet + if (thrown) rate / 6 else rate / 12, leaves), 0.0)
        val drumsA = Hand(1.0).to(g.bar(kd) - quick, g.bar(kd), 0.0); val drumsB = Hand(0.0).to(g.bar(kd) - quick, g.bar(kd) - quick / 4, 1.0)
        val bassA = Hand(1.0).to(g.bar(kb) - quick * 3, g.bar(kb), 0.0); val bassB = Hand(0.0).to(g.bar(kb) - quick * 2, g.bar(kb), 1.0)

        val al = FloatArray(n); val ar = FloatArray(n); val bl = FloatArray(n); val br = FloatArray(n); val x = FloatArray(n); val y = FloatArray(n)
        val ja = Stretch.jumps(a, g.marksA, g.forA); val jb = Stretch.jumps(b, g.marksB, g.forB)
        // The old song: everything, and then each part's share is taken out of it. Where nothing is taken out it stays the song itself.
        Stretch.play(a, g.marksA[0], ja, al, ar, 0, leaves)
        fun take(part: Pcm, start: Int, jumps: List<Stretch.Jump>, at: Int, until: Int, l: FloatArray, r: FloatArray, rest: (Int) -> Double, hand: Hand) {
            x.fill(0f); y.fill(0f); Stretch.play(part, start, jumps, x, y, at, until)
            for (i in at until until) { val d = (hand.of(i) - rest(i)).toFloat(); if (d != 0f) { l[i] += x[i] * d; r[i] += y[i] * d } }
        }
        val fadeFrom = if (loop) g.bar(bars - 2) else g.bar(bars / 4)
        val restA = { i: Int -> if (i < fadeFrom) 1.0 else { val u = (i - fadeFrom).toDouble() / (leaves - fadeFrom); if (loop) 1 - 0.1 * u else cos(PI / 2 * u.coerceIn(0.0, 1.0)).pow(1.1) } }
        val settled = if (loop) leaves else g.bar(max(1, bars / 2))
        val restB = { i: Int -> if (i >= settled) 1.0 else sin(PI / 2 * ((i - meets).toDouble() / (settled - meets)).coerceIn(0.0, 1.0)).pow(1.1) * (if (loop) 0.8 else 1.0) }
        for (i in fadeFrom until leaves) { val q = restA(i).toFloat(); al[i] *= q; ar[i] *= q }
        take(pa.drums, g.marksA[0], ja, 0, leaves, al, ar, restA, drumsA)
        take(pa.bass, g.marksA[0], ja, 0, leaves, al, ar, restA, bassA)
        take(pa.voice, g.marksA[0], ja, 0, leaves, al, ar, restA, voiceA)

        val toB = Stretch.play(b, g.marksB[0], jb, bl, br, meets, n)
        for (i in meets until settled) { val q = restB(i).toFloat(); bl[i] *= q; br[i] *= q }
        take(pb.drums, g.marksB[0], jb, meets, n, bl, br, restB, drumsB)
        take(pb.bass, g.marksB[0], jb, meets, n, bl, br, restB, bassB)
        take(pb.voice, g.marksB[0], jb, meets, n, bl, br, restB, Hand(1.0))

        // The old harmonies thin out from below, so that the new ones have the room.
        val hp = Highpass(rate); val from = if (loop) fadeFrom else g.bar(min(kb, bars - 1))
        if (loop) MixRenderer.roll(al, ar, g.at, g.lead + g.shared - 2 * g.meter, g.meter)
        for (i in from until leaves) {
            val u = (i - from).toDouble() / (leaves - from); if ((i - from) % 32 == 0) hp.set(if (loop) 20 * 16.0.pow(u.pow(1.5)) else if (kb >= bars) 20 * 6.0.pow(u) else 30 * 22.0.pow(u))
            hp.feed(al[i], ar[i]); val into = ((i - from).toDouble() / beat).coerceIn(0.0, 1.0); val end = ((leaves - i) / 300.0).coerceAtMost(1.0)
            al[i] = ((al[i] * (1 - into) + hp.l * into) * end).toFloat(); ar[i] = ((ar[i] * (1 - into) + hp.r * into) * end).toFloat()
        }
        val el = FloatArray(n); val er = FloatArray(n); val step = if (beat > rate * 0.55) beat / 2 else beat * 3 / 4
        if (loop) MixRenderer.ring(a, g.marksA[g.marksA.size - 2], g.marksA.last(), leaves, step, 0.34, el, er)
        if (thrown) { // The word that had to go rings on behind the new voice.
            val s = g.marksA.let { m -> var k = g.forA.indexOfLast { it <= quiet }.coerceIn(0, m.size - 2); m[k] + ((quiet - g.forA[k]).toDouble() * (m[k + 1] - m[k]) / (g.forA[k + 1] - g.forA[k])).toInt() }
            MixRenderer.ring(pa.voice, s - beat, s, quiet + rate / 12, step, 0.32, el, er)
        }
        return MixRenderer.finish(p, al, ar, bl, br, el, er, g.marksA[0], toB, meets, if (loop) leaves else g.bar(min(kd, kb)).coerceAtLeast(g.bar(bars / 2)), leaves, rate, g.heard)
    }
}
