package com.theveloper.pixelplay.automix

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** A song on the workbench: what is known about it, and its sound where it was taken apart. All sound at 44.1 kHz and as loud as in the song. */
class Ingredient(val map: SongMap, val pieces: List<Loose>) {
    /** One piece: the music itself and three of its instruments. */
    class Loose(val whole: Pcm, val drums: Pcm, val bass: Pcm, val voice: Pcm)
}

/** A finished way from one song into the next, ready to be played instead of the end of the one and the beginning of the other. */
class Served(
    /** What is heard. It begins with [runIn] seconds of the old song as it is, and ends with the new song as it is, so that whoever plays it can slip in and out unnoticed. */
    val left: FloatArray, val right: FloatArray, val rate: Int,
    val runIn: Double,
    /** The old song's second that is heard at the very beginning. */
    val fromA: Double,
    /** When the new song takes over, in seconds from the beginning: title and cover change here. */
    val turns: Double,
    /** The new song's second that is heard at [turns]. */
    val atB: Double,
    /** From here on nothing but the new song is heard. */
    val clear: Double,
    val style: String, val shape: String, val key: Double,
    /** What happens when (seconds from the beginning), in words. {a} and {b} are the songs. */
    val story: List<Pair<Double, String>>,
    val effects: List<Int>, val machines: List<String>,
) { val seconds: Double get() = left.size.toDouble() / rate }

/** From two songs to one finished mix. */
object Cook {
    /** Every song is made this loud before two of them meet. */
    private const val EVEN = -14.0
    /** So many seconds of the old song come first. */
    private const val RUN_IN = 6.0

    private fun gain(m: SongMap) = 10.0.pow((EVEN - m.lufs).coerceAtMost(3.0) / 20).toFloat()

    /** Null when there is no good way, or when it would need sound that isn't there. [earliest]: the old song was mixed in itself until this second. */
    fun mix(a: Ingredient, b: Ingredient, taste: MixTaste, memory: Memory = Memory(), lately: List<MixStyle> = emptyList(), earliest: Double = 0.0, tries: Int = 5, hands: Int = 1, step: (Float) -> Unit = {}): Served? {
        val plans = MixPlanner.plans(a.map, b.map, parts = true, lately = lately, taste = taste, earliest = earliest); val ga = gain(a.map); val gb = gain(b.map)
        // The player shows the old song until the new one can run along. So the old one must not be over before: a mix may go on with its last bars in
        // circles, but not for longer than the new song has bars of its own before the landing.
        fun lasts(p: MixPlan): Boolean { val c = p.climb ?: return true; val until = p.bars * p.a.meter * (p.a.beatLength(c.from, c.from + 2) + p.b.beatLength(c.land, c.land + 2)) / 2; return p.a.duration - p.a.barTime(c.from) > until * 1.05 - p.b.barTime(c.land) + 2.5 }
        for (plan in plans) {
            if (!lasts(plan)) { val next = plan.others.firstOrNull { lasts(it) } ?: continue; next.others = plan.others - next; next.instead = plan.instead; return dish(next, a, b, ga, gb, taste, memory, tries, hands, ::lasts, step) ?: continue }
            return dish(plan, a, b, ga, gb, taste, memory, tries, hands, ::lasts, step) ?: continue
        }
        return null
    }

    private fun dish(plan: MixPlan, a: Ingredient, b: Ingredient, ga: Float, gb: Float, taste: MixTaste, memory: Memory, tries: Int, hands: Int, lasts: (MixPlan) -> Boolean, step: (Float) -> Unit): Served? {
        run {
            plan.others = plan.others.filter { lasts(it) && piece(a, MixRenderer.needs(it).first) != null && piece(b, MixRenderer.needs(it).second) != null }
            val (na, nb) = MixRenderer.needs(plan); val pa = piece(a, na) ?: return null; val pb = piece(b, nb) ?: return null; if (plan.style == MixStyle.CLIMB) plan.instead = plan.instead?.takeIf { q -> val (x, y) = MixRenderer.needs(q); pa.holds(x) && pb.holds(y) }
            step(0.1f); val m = MixRenderer.render(plan, Turned(pa.whole, ga), Turned(pb.whole, gb), Parts(Turned(pa.drums, ga), Turned(pa.bass, ga), Turned(pa.voice, ga)), Parts(Turned(pb.drums, gb), Turned(pb.bass, gb), Turned(pb.voice, gb)), taste, memory, tries, hands = hands); step(0.9f)
            return serve(m, pa, pb, ga, gb).takeIf { a.map.duration - it.fromA > it.turns - it.atB + 0.9 }
        }
    }

    private fun Ingredient.Loose.holds(s: Span): Boolean { val r = whole.rate; return s.from * r >= whole.at - r * 2 && s.to * r <= whole.at + whole.size + r * 2 }
    private fun piece(x: Ingredient, s: Span): Ingredient.Loose? { val end = Span(max(0.0, s.from), min(x.map.duration, s.to)); return x.pieces.firstOrNull { it.holds(end) } }

    private fun serve(m: RenderedMix, pa: Ingredient.Loose, pb: Ingredient.Loose, ga: Float, gb: Float): Served {
        // Both songs were made equally loud. They play as loud as they are, so the way back is part of the mix.
        val rate = m.rate; val run = min((RUN_IN * rate).toInt(), max(0, m.fromA - pa.whole.at)); val n = m.left.size; val size = run + n; val l = FloatArray(size); val r = FloatArray(size); val turn = max(1, m.turns)
        for (i in 0 until run) { l[i] = pa.whole.l(m.fromA - run + i); r[i] = pa.whole.r(m.fromA - run + i) }
        var g = 0f; for (i in 0 until n) { if (i % 64 == 0) { val u = (i.toDouble() / turn).coerceIn(0.0, 1.0); g = ((1 / ga.toDouble()).pow(1 - u) * (1 / gb.toDouble()).pow(u)).toFloat() }; l[run + i] = m.left[i] * g; r[run + i] = m.right[i] * g }
        MixRenderer.hold(l, r, rate); val q = m.recipe; val to = m.toB - (n - m.turns)
        fun at(beat: Double): Double { val k = beat.toInt().coerceIn(0, max(0, m.grid.size - 2)); return if (m.grid.size < 2) 0.0 else (run + m.grid[k] + (beat - k) * (m.grid[k + 1] - m.grid[k])) / rate }
        return Served(l, r, rate, run.toDouble() / rate, (m.fromA - run).toDouble() / rate, (run + m.turns).toDouble() / rate, to.toDouble() / rate, min(size - rate, run + max(m.turns, m.leaves) + rate * 5 / 2).toDouble() / rate, m.plan.style.name, q?.shape ?: m.plan.style.name, q?.key ?: 0.0, q?.story.orEmpty().map { (k, t) -> at(k) to t }, q?.effects.orEmpty().map { it.id }, q?.effects.orEmpty().map { it.machine.name })
    }

    /** The same sound, louder or quieter. */
    private class Turned(private val x: Pcm, private val g: Float) : Pcm(NOTHING, NOTHING, x.rate, x.at) { override val size get() = x.size; override fun l(i: Int) = x.l(i) * g; override fun r(i: Int) = x.r(i) * g }
    private val NOTHING = FloatArray(0)
}

/** The same sound at another sampling rate. */
object SampleRate { fun change(x: FloatArray, from: Int, to: Int): FloatArray = Signal.resample(x, from, to) }
