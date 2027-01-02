package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** Where a climb begins in the old song and where it lands in the new one. Bars belong to the plan's maps. */
class ClimbPlan(
    /** The old song's bar where the climb begins. */
    val from: Int,
    /** 0: the old song simply goes on. Otherwise the [loop] bars before [from] go round, without the voice. */
    val loop: Int,
    /** The new song's big moment. */
    val land: Int,
    /** How many of its own bars lead up to it. 0: what comes after the landing is heard beforehand, without the voice. */
    val lead: Int,
    val moment: Moment,
    /** The notes of both songs go together. */
    val friends: Boolean,
)

/** One song on the mix's beat, taken apart. */
internal class Lanes(val drums: Bus, val bass: Bus, val rest: Bus, val voice: Bus)

/** Both songs laid out on one beat, before anything is done to them. Made once; every idea is then tried on it. */
internal class Stage(val p: MixPlan, a: Pcm, b: Pcm, pa: Parts, pb: Parts) {
    val rate = a.rate; private val c = p.climb!!; val meter = p.a.meter; val beats = p.bars * meter
    private val after = 4 * meter; private val sa = old(a, pa); private val sb = new(b, pb)
    /** Every beat of the climb and 16 beats after it, in samples of the mix. */
    val at = IntArray(beats + after + 1); val land: Int; val n: Int; val a4: Lanes; val b4: Lanes
    /** The new song as it is, from the landing on. */
    val real: Bus; val fromA: Int; val toB: Int; val kit: Kit; val note: Int
    /** When somebody sings, in beats of the climb. */
    val linesA: List<Span>; val linesB: List<Span>
    /** The first beat of the climb for which the new song has something. */
    val first: Int = sb.first

    private class Side(val whole: Pcm, val parts: Parts, val marks: IntArray, val first: Int, val lines: List<Span>)

    init {
        var t = 0.0; val calm = p.b.beatLength(c.land, c.land + 4) * rate
        for (k in 0 until beats + after) {
            val lb = if (k >= sb.first) (sb.marks[k - sb.first + 1] - sb.marks[k - sb.first]).toDouble() else calm
            t += if (k >= beats) lb else { val u = (((k + 0.5) / beats - 0.08) / 0.87).coerceIn(0.0, 1.0); val s = u * u * (3 - 2 * u); exp(ln((sa.marks[k + 1] - sa.marks[k]).toDouble()) * (1 - s) + ln(lb) * s) }
            at[k + 1] = Math.round(t).toInt()
        }
        land = at[beats]; n = min(at[beats + after], land + (rate * 7)); fromA = sa.marks[0]; val startB = sb.marks[beats - sb.first]; toB = startB + (n - land)
        a4 = lay(sa, at.copyOf(beats + 1), 0, land); b4 = lay(sb, at.copyOfRange(sb.first, at.size), at[sb.first], n)
        real = Bus(n); for (i in land until n) { real.l[i] = b.l(startB + i - land); real.r[i] = b.r(startB + i - land) }
        kit = Kit.of(pb.drums, IntArray(17) { Math.round(p.b.beatTime(p.b.beatOfBar(c.land) + it) * rate).toInt() }); note = Moments.note(p.b, c.land, c.land + 8)
        linesA = sa.lines.map { Span(inBeats(sa, it.from), inBeats(sa, it.to)) }.filter { it.to > 0 && it.from < beats }; linesB = sb.lines.map { Span(inBeats(sb, it.from) + sb.first, inBeats(sb, it.to) + sb.first) }.filter { it.to > sb.first && it.from < beats + 4 }
    }

    private fun inBeats(s: Side, seconds: Double): Double { val x = seconds * rate; val m = s.marks; var k = m.indexOfLast { it <= x }.coerceIn(0, m.size - 2); if (x < m[0]) k = 0; return k + (x - m[k]) / (m[k + 1] - m[k]) }

    fun scene(from: Double, to: Double, seed: Int): Scene { val s = Scene(at, rate, 0, land, note, kit, seed); return s.narrow(s.at(from), s.at(to)) }
    fun sample(beat: Double): Int = Scene(at, rate, 0, land).at(beat)

    private fun old(a: Pcm, pa: Parts): Side {
        val b0 = p.a.beatOfBar(c.from); fun mark(k: Int) = Math.round(p.a.beatTime(k) * rate).toInt()
        if (c.loop == 0) return Side(a, pa, IntArray(beats + 1) { mark(b0 + it) }, 0, p.a.voice)
        val w = c.loop * meter; val m0 = mark(b0 - w); val m1 = mark(b0); val long = m1 - m0
        val marks = IntArray(beats + 1) { m1 + (it / w) * long + mark(b0 - w + it % w) - m0 }
        val end = marks.last() + rate; val size = end - (m1 - rate); val at = m1 - rate; val x = rate / 90
        fun round(s: Pcm, v: Pcm?): Pcm { fun side(f: (Int) -> Float, g: ((Int) -> Float)?) = FloatArray(size) { i -> val q = at + i; fun o(k: Int) = f(k) - (g?.invoke(k) ?: 0f)
            if (q < m1) f(q) else { val k = (q - m1) % long; val tail = if (g != null && q < m1 + rate / 4) g(q) * (1 - (q - m1) / (rate / 4f)) else 0f; (if (k < x) { val u = k / x.toFloat(); o(m0 + k) * u + o(m1 + k) * (1 - u) } else o(m0 + k)) + tail } }
            return Pcm(side(s::l, v?.let { it::l }), side(s::r, v?.let { it::r }), rate, at) }
        fun gone(s: Pcm): Pcm { fun side(f: (Int) -> Float) = FloatArray(size) { i -> val q = at + i; if (q < m1) f(q) else if (q < m1 + rate / 4) f(q) * (1 - (q - m1) / (rate / 4f)) else 0f }
            return Pcm(side(s::l), side(s::r), rate, at) }
        return Side(round(a, pa.voice), Parts(round(pa.drums, null), round(pa.bass, null), gone(pa.voice)), marks, 0, p.a.voice.filter { it.from * rate < m1 }.map { Span(it.from, min(it.to, m1.toDouble() / rate)) })
    }

    private fun new(b: Pcm, pb: Parts): Side {
        val b0 = p.b.beatOfBar(c.land); fun mark(k: Int) = Math.round(p.b.beatTime(k) * rate).toInt()
        if (c.lead > 0) { val w = c.lead * meter; return Side(b, pb, IntArray(w + after + 1) { mark(b0 - w + it) }, beats - w, p.b.voice) }
        // Its own beginning goes round before it begins.
        val w = min(p.bars, 4) * meter; val m0 = mark(b0); val m1 = mark(b0 + w); val long = m1 - m0; val marks = IntArray(beats + after + 1) { k -> val q = k - beats; if (q >= 0) mark(b0 + q) else { val j = q.mod(w); m0 + Math.floorDiv(q, w) * long + mark(b0 + j) - m0 } }
        val at = marks[0] - rate; val size = marks.last() + rate - at; val x = rate / 90
        fun round(s: Pcm, v: Pcm?): Pcm { fun side(f: (Int) -> Float, g: ((Int) -> Float)?) = FloatArray(size) { i -> val q = at + i; fun o(k: Int) = f(k) - (g?.invoke(k) ?: 0f)
            if (q >= m0) f(q) else { val k = (q - m0).mod(long); if (k < x) { val u = k / x.toFloat(); o(m0 + k) * u + o(m1 + k) * (1 - u) } else o(m0 + k) } }
            return Pcm(side(s::l, v?.let { it::l }), side(s::r, v?.let { it::r }), rate, at) }
        fun only(s: Pcm): Pcm { fun side(f: (Int) -> Float) = FloatArray(size) { i -> val q = at + i; if (q >= m0) f(q) else 0f }
            return Pcm(side(s::l), side(s::r), rate, at) }
        return Side(round(b, pb.voice), Parts(round(pb.drums, null), round(pb.bass, null), only(pb.voice)), marks, 0, p.b.voice.filter { it.from * rate >= m0 - rate / 10 })
    }

    private fun lay(s: Side, to: IntArray, from: Int, until: Int): Lanes {
        val jumps = Stretch.jumps(s.whole, s.marks, to); fun play(x: Pcm) = Bus(n).also { Stretch.play(x, s.marks[0], jumps, it.l, it.r, from, until) }
        val whole = play(s.whole); val drums = play(s.parts.drums); val bass = play(s.parts.bass); val voice = play(s.parts.voice)
        for (i in from until until) { whole.l[i] -= drums.l[i] + bass.l[i] + voice.l[i]; whole.r[i] -= drums.r[i] + bass.r[i] + voice.r[i] }
        // Far from its own speed a drum would smear: every hit is placed on the new beat instead.
        val bend = (0 until to.size - 1).maxOf { abs(ln((to[it + 1] - to[it]).toDouble() / (s.marks[it + 1] - s.marks[it]))) }
        if (bend > 0.06) { val d = Bus(n); val own = if (s.first == 0 && from == 0) min(meter, to.size - 1) else 0; for (i in from until to[own]) { d.l[i] = drums.l[i]; d.r[i] = drums.r[i] }; for (k in own until s.marks.size - 1) for (q in 0..3) {
            val a = s.marks[k] + (s.marks[k + 1] - s.marks[k]) * q / 4; val z = s.marks[k] + (s.marks[k + 1] - s.marks[k]) * (q + 1) / 4; val o = to[k] + (to[k + 1] - to[k]) * q / 4; val e = to[k] + (to[k + 1] - to[k]) * (q + 1) / 4; val m = min(e - o, z - a + rate / 50); val fade = min(rate / 200, m / 3)
            for (i in 0 until m) { val w = o + i; if (w >= until || w < 0) break; val g = min(1f, (i + 8) / 32f) * min(1f, (m - i) / fade.toFloat()); d.l[w] += s.parts.drums.l(a + i) * g; d.r[w] += s.parts.drums.r(a + i) * g }
        }; return Lanes(d, bass, whole, voice) }
        return Lanes(drums, bass, whole, voice)
    }
}

/** An effect from one beat of the climb to another. */
class Slot(val effect: Effect, val from: Double, val to: Double, val level: Double = 0.0)

/** What one instrument does: how loud it is (beat to dB, straight lines between, two points on one beat are a step), and what is done to it. */
class Lane(val loud: List<Pair<Double, Double>>, val slots: List<Slot> = emptyList()) {
    /** Nothing to play. An effect may still look ahead at what comes after the landing. */
    val silent: Boolean get() = loud.all { it.second <= -50 } && slots.isEmpty()
    fun dB(x: Double): Double { if (x < loud[0].first) return loud[0].second; for (k in loud.size - 2 downTo 0) if (x >= loud[k].first) { val (a, u) = loud[k]; val (b, v) = loud[k + 1]; if (x >= b) return if (k == loud.size - 2) v else loud[k + 1].second; return u + (v - u) * (x - a) / (b - a) }; return loud[0].second }
}

/** One idea for a climb. */
class Recipe(
    val shape: String, val drumsA: Lane, val bassA: Lane, val restA: Lane, val voiceA: Lane, val drumsB: Lane, val restB: Lane, val voiceB: Lane,
    /** Things that belong to neither song: wind, rolls, the hit. */
    val extras: List<Slot>,
    /** Beats of silence before the landing. */
    val breath: Double,
    /** How far it sinks before it climbs, in dB. */
    val dip: Double,
    /** When the first moment of the new song is chopped up and called out beforehand: beat and length of every piece, in beats. */
    val calls: List<Triple<Double, Double, Double>> = emptyList(), val callSlots: List<Slot> = emptyList(), val seed: Int = 1,
) {
    val effects: List<Effect> get() = (listOf(drumsA, bassA, restA, voiceA, drumsB, restB, voiceB).filter { !it.silent }.flatMap { it.slots } + callSlots + extras).map { it.effect }
}

/** Plays a [Recipe] on a [Stage]. */
internal object Climb {
    fun render(s: Stage, r: Recipe): RenderedMix {
        val n = s.n; val land = s.land; val rate = s.rate; val hush = s.sample(s.beats - r.breath); val before = Bus(n); val tails = Bus(n); var k = 0

        fun loud(src: Bus, lane: Lane, until: Int): Bus {
            val o = Bus(n); var g = gain(lane.dB(0.0)); var i = 0; val clock = s.scene(0.0, s.beats.toDouble(), 1)
            while (i < until) { val m = min(64, until - i); val want = gain(lane.dB(clock.beat(i + m))); val d = (want - g) / m; for (q in 0 until m) { g += d; o.l[i + q] = src.l[i + q] * g; o.r[i + q] = src.r[i + q] * g }; g = want; i += m }
            return o
        }
        fun cut(b: Bus, at: Int) { val w = rate / 250; for (i in max(0, at - w) until min(b.size, land)) { val q = ((at - i).toFloat() / w).coerceIn(0f, 1f); b.l[i] *= q; b.r[i] *= q } }

        // The old song: what it does, then it stops, then its tail.
        fun old(src: Bus, lane: Lane): Bus? {
            if (lane.silent) return null; val o = loud(src, lane, land)
            for (q in lane.slots) if (q.effect.job != Job.LEAVE) Fx.play(q.effect, o, s.scene(q.from, q.to, r.seed + k++)); cut(o, hush)
            val stay = o.copy(); for (q in lane.slots) if (q.effect.job == Job.LEAVE) { val sc = s.scene(q.from, q.to, r.seed + k++); Fx.play(q.effect, o, sc) }
            // What was added after the silence began, or after the landing, is a tail.
            for (i in hush until n) { tails.l[i] += o.l[i] - stay.l[i]; tails.r[i] += o.r[i] - stay.r[i]; o.l[i] = stay.l[i]; o.r[i] = stay.r[i] }; return o
        }
        val layerA = Bus(n); for ((src, lane) in listOf(s.a4.drums to r.drumsA, s.a4.bass to r.bassA, s.a4.rest to r.restA, s.a4.voice to r.voiceA)) old(src, lane)?.let { layerA.add(it, 1f, 0, land) }

        // The new song on its way up. After the landing its lanes are still whole, so that an effect can look ahead.
        fun new(src: Bus, lane: Lane, quiet: Boolean): Bus? {
            if (lane.silent) return null; val o = loud(src, lane, land); val soft = rate / 20; for (i in 0 until min(soft, land)) { val g = i / soft.toFloat(); o.l[i] *= g; o.r[i] *= g }; for (i in land until n) { o.l[i] = src.l[i]; o.r[i] = src.r[i] }
            for (q in lane.slots) Fx.play(q.effect, o, s.scene(q.from, q.to, r.seed + k++)); if (quiet) cut(o, hush); return o
        }
        val layerB = Bus(n); new(s.b4.drums, r.drumsB, true)?.let { layerB.add(it, 1f, 0, land) }; new(s.b4.rest, r.restB, true)?.let { layerB.add(it, 1f, 0, land) }; val sing = new(s.b4.voice, r.voiceB, false); sing?.let { layerB.add(it, 1f, 0, land) }
        if (r.calls.isNotEmpty()) { val c = Bus(n); val hook = Bus(n); hook.add(s.b4.rest, 0.8f, land, n); hook.add(s.b4.voice, 1f, land, n); hook.add(s.b4.drums, 0.35f, land, n)
            for ((x, len, dB) in r.calls) { val a = s.sample(x); val m = min(s.sample(x + len) - a, n - land); val g = gain(dB); for (i in 0 until m) { val w = a + i; if (w >= land) break; val q = g * min(1f, i / 60f) * min(1f, (m - i) / 500f); c.l[w] += hook.l[land + i] * q; c.r[w] += hook.r[land + i] * q } }
            for (q in r.callSlots) Fx.play(q.effect, c, s.scene(q.from, q.to, r.seed + k++)); cut(c, hush); layerB.add(c, 1f, 0, land) }
        before.add(layerA); before.add(layerB)

        // Neither song's: built from the new song's own first hit, its key and its drums.
        val calm = Bus(n)
        for (q in r.extras) {
            val look = q.effect.machine == Machine.SUCK || q.effect.machine == Machine.SWELL || q.effect.machine == Machine.GHOST; val x = Bus(n); if (look) x.add(s.real, 1f, land, n)
            Fx.play(q.effect, x, s.scene(q.from, q.to, r.seed + k++)); val g = gain(q.level)
            if (look) tails.add(x, g, 0, land) else { calm.add(x, g, 0, hush); tails.add(x, g, land, n) }
        }
        before.add(calm); ride(s, before, layerA, layerB, hush, r)
        for (i in 0 until land) { tails.l[i] *= 1f; before.l[i] += tails.l[i]; before.r[i] += tails.r[i] }

        // The landing: nothing but the new song, as it is, and what still rings.
        val ring = Bus(n); val end = n - 1; for (i in land until n) { val q = (0.75 * (0.5 + 0.5 * cos(PI * ((i - (n - rate * 2.0)) / (rate * 2.0)).coerceIn(0.0, 1.0)))).toFloat() * (if (i == end) 0f else 1f); ring.l[i] = tails.l[i] * q; ring.r[i] = tails.r[i] * q }
        val b = Bus(n); b.add(s.real, 1f, land, n); val al = Bus(n); al.add(before, 1f, 0, land); al.add(ring, 1f, land, n)
        // What the song has right before its "one" belongs to it: the hit keeps its edge.
        val w = rate / 200; for (i in 1..w) { val g = 1 - i / w.toFloat(); val o = land - i; if (o < 0) break; al.l[o] *= 1 - g; al.r[o] *= 1 - g; b.l[o] = (s.b4.drums.l[o] + s.b4.bass.l[o] + s.b4.rest.l[o] + s.b4.voice.l[o]) * g; b.r[o] = (s.b4.drums.r[o] + s.b4.bass.r[o] + s.b4.rest.r[o] + s.b4.voice.r[o]) * g }
        val meets = (0 until land step 64).firstOrNull { abs(layerB.l[it]) + abs(layerB.r[it]) > 0.02f } ?: land
        return MixRenderer.finish(s.p, al.l, al.r, b.l, b.r, FloatArray(n), FloatArray(n), s.fromA, s.toB, meets, land, land, rate, s.at.copyOf(s.beats + 1)).also { it.recipe = r; it.hush = hush; it.onlyA = layerA; it.onlyB = layerB; it.stage = s }
    }

    private fun gain(dB: Double) = if (dB <= -50) 0f else 10.0.pow(dB / 20).toFloat()

    /** How loud it feels, beat by beat: the lowest notes count less. */
    fun loudness(s: Stage, b: Bus, until: Int): DoubleArray {
        val f = Filter(s.rate); f.set(140.0, 0.7); val out = DoubleArray(s.beats); for (k in 0 until s.beats) { val z = min(s.at[k + 1], until); val a = s.at[k]; var e = 1e-9; for (i in a until z) { f.feed(b.l[i], b.r[i]); val x = f.highL + 0.45f * f.lowL; val y = f.highR + 0.45f * f.lowR; e += x * x + y * y }; out[k] = if (z - a < (s.at[k + 1] - a) / 3) -99.0 else 10 * log10(e / (z - a) + 1e-9) }
        return out
    }

    fun loudnessOf(b: Bus, from: Int, to: Int, rate: Int): Double { val f = Filter(rate); f.set(140.0, 0.7); var e = 1e-9; for (i in from until to) { f.feed(b.l[i], b.r[i]); val x = f.highL + 0.45f * f.lowL; val y = f.highR + 0.45f * f.lowR; e += x * x + y * y }; return 10 * log10(e / max(1, to - from) + 1e-9) }

    /** The hand on the big fader: whatever comes and goes, all of it together goes up, steadily, and the landing is the top. */
    private fun ride(s: Stage, mix: Bus, a: Bus, b: Bus, hush: Int, r: Recipe) {
        val has = loudness(s, mix, hush); val start = has.take(4).filter { it > -90 }.average(); val bar = s.at[s.beats + s.meter] ; val top = loudnessOf(s.real, s.land, min(bar, s.n), s.rate) - 2.0; val low = min(start, top + 1) - r.dip - 1.5
        val want = DoubleArray(s.beats) { k -> val u = (k + 0.5) / s.beats; if (u < 0.2) start + (low - start) * (0.5 - 0.5 * cos(PI * u / 0.2)) else low + (top - low) * ((u - 0.2) / 0.8) }
        val fix = DoubleArray(s.beats) { k -> if (has[k] < -60) 0.0 else ((want[k] - has[k]) * 0.85).coerceIn(-12.0, 9.0) }; fix[0] = 0.0; if (s.beats > 1) fix[1] *= 0.5
        for (k in 1 until s.beats) if (has[k] < -60) fix[k] = fix[k - 1]
        val even = DoubleArray(s.beats) { k -> var v = 0.0; var w = 0.0; for (q in -1..1) if (k + q in 0 until s.beats) { val g = if (q == 0) 2.0 else 1.0; v += fix[k + q] * g; w += g }; if (k == 0) 0.0 else v / w }
        for (k in 0 until s.beats) { val p0 = s.at[k]; val p1 = s.at[k + 1]; val g0 = if (k == 0) 0.0 else even[k]; val g1 = if (k + 1 < s.beats) even[k + 1] else even[k]; val h0 = 10.0.pow(g0 / 20).toFloat(); val h1 = 10.0.pow(g1 / 20).toFloat(); for (x in listOf(mix, a, b)) for (i in p0 until p1) { val g = h0 + (h1 - h0) * (i - p0) / (p1 - p0); x.l[i] *= g; x.r[i] *= g } }
    }
}
