package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

/** A finished way from one song into the next. It takes over from the old song at [fromA] and hands on to the new one at [toB]. */
class RenderedMix(
    val plan: MixPlan,
    val left: FloatArray,
    val right: FloatArray,
    val rate: Int,
    /** The old song's sample this starts with. It starts with the song's own sample; what changes, changes from there on. */
    val fromA: Int,
    /** The new song's sample that comes right after the last one here. */
    val toB: Int,
    /** Where both are first heard, where the new song takes over (title, cover), and where the old one is gone. */
    val meets: Int,
    val turns: Int,
    val leaves: Int,
    /** Each song on its own, for the checks. */
    val layerA: Pcm,
    val layerB: Pcm,
    /** The most the limiter had to hold back, in dB. */
    val held: Double,
    /** When each shared beat is heard, in samples. */
    val grid: IntArray,
) {
    /** Climbs only: the idea behind it, what the ear said, and where the silence before the landing begins. */
    var recipe: Recipe? = null; internal var verdict: Ear.Verdict? = null; var hush: Int = 0
    internal var onlyA: Bus? = null; internal var onlyB: Bus? = null; internal var stage: Stage? = null; internal var won = 0
    internal fun release() { onlyA = null; onlyB = null; stage = null }
}

/** A song's instruments on their own, as far as they are known. Whatever is missing between them and the song counts as the other instruments. */
class Parts(val drums: Pcm, val bass: Pcm, val voice: Pcm)

object MixRenderer {
    /** [a] and [b] must hold the samples the plan needs; see [needs]. With [pa] and [pb] every instrument changes hands on its own. */
    fun render(plan: MixPlan, a: Pcm, b: Pcm, pa: Parts? = null, pb: Parts? = null, taste: MixTaste = MixTaste.SMOOTH, memory: Memory = Memory(), tries: Int = 12, seed: Int = plan.a.samples xor plan.b.samples, /** How many ideas are played at once. Each one more needs about 130 MB. */ hands: Int = (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 4)): RenderedMix = when (plan.style) {
        MixStyle.CLIMB -> if (pa == null || pb == null) Moves.drop(plan, a, b) else if (taste == MixTaste.WILD) (listOf(plan) + plan.others.filter { it.b === plan.b && it.entry == plan.entry }.take(3)).let { all -> val each = max(3, (tries + all.size - 1) / all.size); all.map { p -> Director.best(Stage(p, a, b, pa, pb), taste, memory, each, seed, hands) }.maxBy { it.verdict!!.score + 0.4 * (it.plan.score - plan.score) } }
            else Director.compose(listOf(plan) + plan.others, a, b, pa, pb, taste, memory, tries, seed, hands) ?: render(plan.instead ?: MixPlanner.plans(plan.a, plan.b).last(), a, b, pa, pb)
        MixStyle.BLEND, MixStyle.LOOP -> if (pa != null && pb != null) PartMixer.blend(plan, a, b, pa, pb) else blend(plan, a, b)
        MixStyle.MASHUP -> if (pa != null && pb != null) Moves.mashup(plan, a, b, pa, pb) else blend(plan, a, b)
        MixStyle.TAKEOVER -> if (pa != null && pb != null) Moves.takeover(plan, a, b, pa, pb) else blend(plan, a, b)
        MixStyle.BRIDGE -> if (pa != null && pb != null) Bridge.render(plan, a, b, pa, pb) else Moves.drop(plan, a, b)
        MixStyle.DROP -> Moves.drop(plan, a, b)
        MixStyle.BRAKE -> Moves.brake(plan, a, b)
        MixStyle.ECHO -> echo(plan, a, b)
        MixStyle.FADE -> fade(plan, a, b)
    }

    /** The parts of both songs a plan touches, in seconds: the old one's, then the new one's. */
    fun needs(plan: MixPlan): Pair<Span, Span> = when (plan.style) {
        MixStyle.FADE -> Span(plan.fadeFromA - 1, plan.a.duration) to Span(0.0, plan.fadeFromB + plan.fadeSeconds + 1)
        MixStyle.CLIMB -> plan.climb!!.let { c -> Span(plan.a.barTime(max(0, min(c.from - 1, if (c.loop > 0) c.from + c.own - c.loop else c.from))) - 1.5, plan.a.barTime(if (c.loop > 0) c.from + c.own else c.from + plan.bars) + 1.5) to Span(max(0.0, plan.b.barTime(c.land - max(c.lead, 1)) - 1.5), max(plan.b.barTime(c.land + 5), plan.b.barTime(c.land) + 8) + 1) }
        MixStyle.ECHO, MixStyle.DROP, MixStyle.BRAKE, MixStyle.BRIDGE -> Span(plan.a.barTime(plan.exit) - 8, plan.a.barTime(plan.exit) + 1) to Span(0.0, plan.b.barTime(plan.entry) + 20)
        else -> Span(plan.a.beatTime(plan.a.beatOfBar(plan.exit - plan.bars) - plan.easeIn) - 1, plan.a.barTime(plan.exit) + 1) to
            Span(0.0, plan.b.beatTime(plan.b.beatOfBar(plan.entry + plan.bars) + max(plan.easeOut, 8)) + 1)
    }

    /** When every beat of the mix is heard, in samples from its start, and which beats of the songs those are. */
    internal class Grid(p: MixPlan, rate: Int, before: Int = 0) {
        val meter = p.a.meter; val shared = p.bars * meter; val out = max(p.easeOut, meter * 2); val lead = max(p.easeIn, before)
        val total = lead + shared + out; val at = IntArray(total + 1)
        private val a0 = p.a.beatOfBar(p.exit - p.bars) - lead; private val b0 = p.b.beatOfBar(p.entry)
        val marksA = IntArray(lead + shared + 1) { Math.round(p.a.beatTime(a0 + it) * rate).toInt() }
        val marksB = IntArray(shared + out + 1) { Math.round(p.b.beatTime(b0 + it) * rate).toInt() }

        init {
            fun la(k: Int) = p.a.beatTime(a0 + k + 1) - p.a.beatTime(a0 + k)
            fun lb(k: Int) = p.b.beatTime(b0 + k + 1) - p.b.beatTime(b0 + k)
            var t = 0.0; val even = p.a.beatLength(p.exit - p.bars, p.exit) * p.stretchA
            for (k in 0 until total) {
                t += when {
                    k < lead -> { val j = k - (lead - p.easeIn); if (j < 0) la(k) else la(k) * p.stretchA.pow((j + 1.0) / (p.easeIn + 1)) }
                    k < lead + shared -> if (p.stretchA == 1.0) la(k) else even
                    else -> { val j = k - lead - shared; val d = lb(shared + j); if (j < p.easeOut) d * p.stretchB.pow(1 - (j + 1.0) / (p.easeOut + 1)) else d }
                } * rate
                at[k + 1] = Math.round(t).toInt()
            }
        }

        val n = at.last(); val meets = at[lead]; val leaves = at[lead + shared]; val beat = (leaves - meets) / shared
        fun bar(k: Int) = at[lead + k * meter]
        val forA = at.copyOf(lead + shared + 1); val forB = at.copyOfRange(lead, total + 1); val heard = at.copyOfRange(lead, lead + shared + 1)

        /** Where a moment of a song (in its samples) is heard in the mix. */
        fun place(marks: IntArray, to: IntArray, s: Int): Int {
            var k = marks.indexOfLast { it <= s }.coerceIn(0, marks.size - 2); if (s < marks[0]) k = 0
            return to[k] + ((s - marks[k]).toDouble() * (to[k + 1] - to[k]) / (marks[k + 1] - marks[k])).toInt()
        }
    }

    private fun blend(p: MixPlan, a: Pcm, b: Pcm): RenderedMix {
        val rate = a.rate; val g = Grid(p, rate); val meter = g.meter; val shared = g.shared; val grid = g.at; val n = g.n; val meets = g.meets; val leaves = g.leaves; val beat = g.beat
        val loop = p.style == MixStyle.LOOP
        val turn = if (loop) leaves else grid[p.easeIn + p.swapBeat]

        val al = FloatArray(n); val ar = FloatArray(n); val bl = FloatArray(n); val br = FloatArray(n)
        val marksA = g.marksA
        Stretch.play(a, marksA[0], Stretch.jumps(a, marksA, g.forA), al, ar, 0, leaves)
        val toB = Stretch.play(b, g.marksB[0], Stretch.jumps(b, g.marksB, g.forB), bl, br, meets, n)
        if (loop) roll(al, ar, grid, p.easeIn + shared - 2 * meter, meter)

        // The old song: thins out from below, hands its bass over in one breath, then goes.
        val hp = Highpass(rate); val sweepFrom = if (loop) grid[p.easeIn + shared - 2 * meter] else meets
        for (i in meets until n) {
            if (i >= leaves) { al[i] = 0f; ar[i] = 0f; continue }
            val x = al[i]; val y = ar[i]; var g: Double; val cut: Double
            if (loop) {
                val u = ((i - sweepFrom).toDouble() / (leaves - sweepFrom)).coerceIn(0.0, 1.0)
                cut = 20.0 * 18.0.pow(u.pow(1.3)); g = 1.0 - 0.12 * u
            } else {
                val u = if (i < turn) (i - meets).toDouble() / (turn - meets) else 1 + (i - turn).toDouble() / (leaves - turn)
                val hand = ((i - (turn - beat / 2)).toDouble() / (beat / 2)).coerceIn(0.0, 1.0)
                cut = if (u < 1) 20.0 * 4.5.pow(u) * (1 + 1.9 * hand) else 261.0 * 10.0.pow(u - 1)
                g = if (u < 1) 1 - 0.11 * u else 0.89 * cos(PI / 2 * (u - 1)).pow(1.25)
            }
            if ((i - meets) % 32 == 0) hp.set(cut)
            val into = ((i - sweepFrom).toDouble() / beat).coerceIn(0.0, 1.0)
            if (leaves - i < 220) g *= (leaves - i) / 220.0
            if (i < sweepFrom) { hp.feed(x, y); continue }
            hp.feed(x, y)
            al[i] = ((x * (1 - into) + hp.l * into) * g).toFloat(); ar[i] = ((y * (1 - into) + hp.r * into) * g).toFloat()
        }
        // The new one: without its bass until it is its turn.
        val hb = Highpass(rate); hb.set(190.0); hb.fixed = true
        val ramp = (rate * 0.05).toInt()
        for (i in meets until n) {
            val x = bl[i]; val y = br[i]
            if (i > turn + ramp) break
            val u = ((i - meets).toDouble() / (turn - meets)).coerceIn(0.0, 1.0)
            val g = if (loop) 0.72 * sin(PI / 2 * u).pow(1.1) else sin(PI / 2 * u).pow(1.15)
            val full = ((i - (turn - ramp)).toDouble() / ramp).coerceIn(0.0, 1.0); hb.feed(x, y)
            val gg = g + (1 - g) * full
            bl[i] = ((hb.l * (1 - full) + x * full) * gg).toFloat(); br[i] = ((hb.r * (1 - full) + y * full) * gg).toFloat()
        }
        // A last word of the old song hangs in the air for a moment.
        val el = FloatArray(n); val er = FloatArray(n)
        ring(a, marksA[marksA.size - 2], marksA.last(), leaves, if (beat > rate * 0.55) beat / 2 else beat * 3 / 4, if (loop) 0.34 else 0.20, el, er)
        return finish(p, al, ar, bl, br, el, er, marksA[0], toB, meets, if (loop) leaves else turn, leaves, rate, g.heard)
    }

    /** The DJ's loop: two beats, two beats again, then one, one, a half, a half, and four quarters. */
    internal fun roll(l: FloatArray, r: FloatArray, grid: IntArray, at: Int, meter: Int) {
        if (meter != 4) return
        val start = grid[at]; val end = grid[at + 8]; val beat = (end - start) / 8.0
        val sl = l.copyOfRange(start, min(end, l.size)); val sr = r.copyOfRange(start, min(end, r.size)); val fade = 200
        var pos = 2.0
        for (len in doubleArrayOf(2.0, 1.0, 1.0, .5, .5, .25, .25, .25, .25)) {
            val w = start + (pos * beat).toInt(); val m = (len * beat).toInt() + 1
            for (i in -fade until m) {
                val o = w + i; if (o >= end) break
                val q = if (i < 0) 0f else 1f
                if (i < 0) { val g = -i / fade.toFloat(); l[o] *= g; r[o] *= g } else {
                    val g = min(1f, i / 60f) * q; l[o] = sl[i] * g; r[o] = sr[i] * g
                }
            }
            pos += len
        }
    }

    /** Repeats of the song between [from] and [to], each quieter and duller than the one before, heard from [at] on. */
    internal fun ring(s: Pcm, from: Int, to: Int, at: Int, delay: Int, gain: Double, l: FloatArray, r: FloatArray) {
        val m = min(to - from, delay); val start = to - m; var g = gain; var top = 5200.0
        for (rep in 0 until 5) {
            val hp = Highpass(s.rate); hp.set(320.0); val lp = Lowpass(s.rate, top); val w = at + rep * delay
            for (i in 0 until m + 2000) {
                val o = w + i; if (o < 0 || o >= l.size) { if (o >= l.size) break else continue }
                val e = when { i < 400 -> i / 400.0; i >= m -> 0.0; i > m - 1200 -> (m - i) / 1200.0; else -> 1.0 }
                hp.feed((s.l(start + i) * e).toFloat(), (s.r(start + i) * e).toFloat()); lp.feed(hp.l, hp.r)
                // A little to one side, then to the other.
                val side = if (rep % 2 == 0) 0.75 else 1.0
                l[o] += (lp.l * g * side).toFloat(); r[o] += (lp.r * g * (1.75 - side)).toFloat()
            }
            g *= 0.56; top *= 0.72
        }
    }

    private fun echo(p: MixPlan, a: Pcm, b: Pcm): RenderedMix {
        val rate = a.rate; val meter = p.a.meter; val eb = p.a.beatOfBar(p.exit)
        val x = Math.round(p.a.barTime(p.exit) * rate).toInt(); val start = Math.round(p.a.beatTime(eb - 2 * meter) * rate).toInt()
        val bar = Math.round(p.a.beatTime(eb - meter) * rate).toInt() - start; val leaves = x - start; val beat = (leaves - bar) / meter
        val entry = Math.round(p.b.barTime(p.entry) * rate).toInt(); val lead = min(entry - (p.b.start * rate).toInt(), min(beat * 2, leaves)).coerceAtLeast(0)
        val n = leaves + (rate * 4.5).toInt(); val al = FloatArray(n); val ar = FloatArray(n); val bl = FloatArray(n); val br = FloatArray(n)
        for (i in 0 until leaves) { al[i] = a.l(start + i); ar[i] = a.r(start + i) }
        val hp = Highpass(rate); val cut = 260
        for (i in bar until leaves) {
            val u = (i - bar).toDouble() / (leaves - bar); if ((i - bar) % 32 == 0) hp.set(20.0 * 18.0.pow(u * u)); hp.feed(al[i], ar[i])
            val into = (u * meter).coerceAtMost(1.0); var g = 1 - 0.18 * u; if (leaves - i < cut) g *= (leaves - i) / cut.toDouble()
            al[i] = ((al[i] * (1 - into) + hp.l * into) * g).toFloat(); ar[i] = ((ar[i] * (1 - into) + hp.r * into) * g).toFloat()
        }
        for (i in leaves - lead until n) {
            val g = if (i < leaves) ((i - (leaves - lead)).toDouble() / max(1, lead)).pow(0.7) else 1.0; val s = entry + (i - leaves)
            bl[i] = (b.l(s) * g).toFloat(); br[i] = (b.r(s) * g).toFloat()
        }
        val el = FloatArray(n); val er = FloatArray(n)
        ring(a, x - beat, x, leaves, if (beat > rate * 0.55) beat / 2 else beat * 3 / 4, 0.50, el, er)
        return finish(p, al, ar, bl, br, el, er, start, entry + n - leaves, leaves - lead, leaves, leaves, rate, intArrayOf(leaves))
    }

    private fun fade(p: MixPlan, a: Pcm, b: Pcm): RenderedMix {
        val rate = a.rate; val m = (p.fadeSeconds * rate).toInt(); val start = (p.fadeFromA * rate).toInt(); val from = (p.fadeFromB * rate).toInt(); val n = m + rate / 2
        val al = FloatArray(n); val ar = FloatArray(n); val bl = FloatArray(n); val br = FloatArray(n)
        for (i in 0 until n) {
            val u = (i.toDouble() / m).coerceAtMost(1.0); val ga = cos(PI / 2 * u); val gb = sin(PI / 2 * min(1.0, u * 1.25))
            al[i] = (a.l(start + i) * ga).toFloat(); ar[i] = (a.r(start + i) * ga).toFloat(); bl[i] = (b.l(from + i) * gb).toFloat(); br[i] = (b.r(from + i) * gb).toFloat()
        }
        return finish(p, al, ar, bl, br, FloatArray(n), FloatArray(n), start, from + n, 0, m / 2, m, rate, IntArray(0))
    }

    /** A mix that is already put together. */
    internal fun whole(p: MixPlan, l: FloatArray, r: FloatArray, fromA: Int, toB: Int, meets: Int, turns: Int, rate: Int, grid: IntArray): RenderedMix { val held = limit(l, r, rate); val none = Pcm(FloatArray(0), FloatArray(0), rate); return RenderedMix(p, l, r, rate, fromA, toB, meets, turns, turns, none, none, held, grid) }

    internal fun finish(
        p: MixPlan, al: FloatArray, ar: FloatArray, bl: FloatArray, br: FloatArray, el: FloatArray, er: FloatArray, fromA: Int, toB: Int,
        meets: Int, turns: Int, leaves: Int, rate: Int, grid: IntArray,
    ): RenderedMix {
        val n = al.size; val l = FloatArray(n); val r = FloatArray(n)
        for (i in 0 until n) { l[i] = al[i] + bl[i] + el[i]; r[i] = ar[i] + br[i] + er[i] }
        for (i in 0 until n) { al[i] += el[i]; ar[i] += er[i] }
        val held = limit(l, r, rate)
        return RenderedMix(p, l, r, rate, fromA, toB, meets, turns, leaves, Pcm(al, ar, rate), Pcm(bl, br, rate), held, grid)
    }

    internal fun hold(l: FloatArray, r: FloatArray, rate: Int) = limit(l, r, rate)

    /** Keeps two loud songs from clipping. Looks 4 ms ahead; a single song on its own passes untouched. */
    private fun limit(l: FloatArray, r: FloatArray, rate: Int): Double {
        val top = 1.0; val ahead = rate / 250; val n = l.size; val need = FloatArray(n + ahead + 1) { 1f }; var any = false
        for (i in 0 until n) { val m = max(abs(l[i]), abs(r[i])); if (m > top) { need[i] = (top / m).toFloat(); any = true } }
        if (!any) return 0.0
        var g = 1.0; var low = 1.0; val back = 1 - exp(-1.0 / (rate * 0.09)); val gains = DoubleArray(n)
        // The lowest gain needed within the next 4 ms, then smoothed over the same 4 ms: it gets there just in time.
        val dq = ArrayDeque<Int>(); var j = 0
        for (i in 0 until n) {
            while (j <= i + ahead && j < need.size) { while (dq.isNotEmpty() && need[dq.last()] >= need[j]) dq.removeLast(); dq.addLast(j); j++ }
            while (dq.first() < i) dq.removeFirst()
            val want = need[dq.first()].toDouble(); g = if (want < g) want else g + (want - g) * back; gains[i] = g; low = min(low, g)
        }
        var sum = 0.0; for (k in 0 until ahead) sum += gains[0]
        for (i in 0 until n) { sum += gains[i] - (if (i >= ahead) gains[i - ahead] else gains[0]); val q = min(sum / ahead, 1.0); l[i] = (l[i] * q).toFloat().coerceIn(-1f, 1f); r[i] = (r[i] * q).toFloat().coerceIn(-1f, 1f) }
        return -8.6858896 * ln(low)
    }
}

/** 24 dB an octave, and its edge can move while it plays. */
internal class Highpass(private val rate: Int, peak: Double = 1.3065630) {
    var l = 0f; var r = 0f; var fixed = false
    private val K = doubleArrayOf(1 / 0.5411961, 1 / peak)
    private val s = DoubleArray(8); private var g = 0.0
    private val a1 = DoubleArray(2); private val a2 = DoubleArray(2); private val a3 = DoubleArray(2)
    fun set(hz: Double) { if (fixed) return; g = tan(PI * hz.coerceIn(10.0, rate * 0.45) / rate); for (q in 0..1) { a1[q] = 1 / (1 + g * (g + K[q])); a2[q] = g * a1[q]; a3[q] = g * a2[q] } }
    fun feed(x: Float, y: Float) { l = side(x, 0); r = side(y, 4) }
    private fun side(x: Float, o: Int): Float {
        var v = x.toDouble()
        for (q in 0..1) { val i = o + q * 2; val v3 = v - s[i + 1]; val v1 = a1[q] * s[i] + a2[q] * v3; val v2 = s[i + 1] + a2[q] * s[i] + a3[q] * v3; s[i] = 2 * v1 - s[i]; s[i + 1] = 2 * v2 - s[i + 1]; v = v - K[q] * v1 - v2 }
        return v.toFloat()
    }
}

internal class Lowpass(rate: Int, hz: Double) {
    var l = 0f; var r = 0f
    private val s = DoubleArray(4); private val g = tan(PI * hz / rate); private val a1 = 1 / (1 + g * (g + 1.4142)); private val a2 = g * a1; private val a3 = g * a2
    fun feed(x: Float, y: Float) { l = side(x, 0); r = side(y, 2) }
    private fun side(x: Float, i: Int): Float { val v3 = x - s[i + 1]; val v1 = a1 * s[i] + a2 * v3; val v2 = s[i + 1] + a2 * s[i] + a3 * v3; s[i] = 2 * v1 - s[i]; s[i + 1] = 2 * v2 - s[i + 1]; return v2.toFloat() }
}
