package com.theveloper.pixelplay.automix

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/**
 * The usual way to mix: everything flows. Nothing starts or stops on the spot, no rolls, no sirens, no silence before the landing. The
 * old song drifts away into a hall while the new one comes closer out of it, all of it slowly goes up, and where the new song has its
 * big moment it is simply there. Where two speeds or two keys don't go together, a floating pad made of both songs carries the change.
 */
internal object Flow {
    val SHAPES = listOf("Flow", "Float", "Surface", "Dawn", "Carry")
    private const val OFF = -60.0

    fun fits(shape: String, f: Director.Facts, hidden: Boolean): Boolean = when (shape) {
        "Float", "Dawn" -> true
        "Carry" -> !hidden && f.c.friends && f.lastWord > f.beats * 0.3
        // One groove has to go on all the way: the new drums take over from the old ones, or the old ones stay until the new beat comes.
        else -> !hidden
    }

    /** Only what is soft enough. */
    private fun soft(e: Effect): Boolean = when (e.machine) {
        Machine.SWEEP -> e.p[4] < 1.0 && e.p[5] == 0.0
        Machine.PHASE -> e.p[1] >= 8 && e.p[2] < 0.4
        Machine.WOW -> e.p[0] < 4
        Machine.PAN -> e.p[0] >= 4 && e.p[2] == 0.0
        Machine.WIDE -> e.p[1] > 1
        Machine.SWELL -> e.p[0] >= 2
        Machine.GHOST -> e.p[0] >= 0.5
        Machine.CLOUD -> true
        else -> false
    }

    fun idea(shape: String, f: Director.Facts, taste: MixTaste, memory: Memory, d: Dice, seed: Int, hidden: Boolean): Recipe {
        val n = f.beats.toDouble(); val bar = f.a.meter.toDouble(); val dry = !f.c.friends; val drums = f.drumsB < n * 0.8
        fun q(x: Double) = (round(x * n / bar) * bar).coerceIn(0.0, n)
        fun pick(job: Job, m: Machine, only: (Effect) -> Boolean = { true }): Effect = d.pick(Rack.all.filter { it.machine == m && it.job == job && soft(it) && only(it) }) { if (it.id in memory.effects) 0.1 else 1.0 }
        fun outOf(a: Double, z: Double, v: Double = 0.0) = listOf(0.0 to v, a to v, max(z, a + 2) to OFF, n + 16 to OFF)
        fun into(a: Double, z: Double, v: Double = 0.0) = listOf(0.0 to OFF, a to OFF, max(z, a + 2) to v, n + 16 to v)
        /** How much goes into the hall: nothing at [a], most at [top], nothing again at [z]. */
        fun hall(a: Double, top: Double, z: Double, v: Double) = listOf(0.0 to OFF, a to OFF, max(top, a + 1) to v, max(z, top + 2) to OFF, n + 16 to OFF)
        val none = Lane(listOf(0.0 to OFF, n + 16 to OFF)); val air = d.next(); val size = when { shape == "Float" -> 0.92 + 0.06 * air; shape == "Dawn" -> 0.94 + 0.045 * air; shape == "Surface" -> 0.90 + 0.07 * air; else -> 0.84 + 0.08 * air }; val angels = if (shape == "Float") 0.35 + 0.4 * d.next() else if (d.next() < 0.35) 0.3 else 0.0

        /** One slow movement for a melody, or none. */
        fun character(from: Double, much: Double): Slot? { if (d.next() > much) return null; val m = d.pick(listOf(Machine.PHASE to 1.0, Machine.WOW to 1.0, Machine.PAN to 0.7, Machine.CLOUD to 1.4)) { it.second * exp(-0.6 * memory.machines.count { x -> x == it.first }) }.first; return Slot(if (m == Machine.CLOUD) pick(Job.LIFT, m) else pick(Job.COLOUR, m), from, n) }
        fun thinner(from: Double): Slot = Slot(pick(Job.LIFT, Machine.SWEEP) { it.p[0] == 0.0 && it.p[2] <= 1700 && it.p[3] >= 1 }, from, n)
        fun darker(from: Double): Slot = Slot(pick(Job.LIFT, Machine.SWEEP) { it.p[0] == 1.0 && it.p[3] >= 1 }, from, n)
        fun opens(from: Double, deep: Boolean): Slot = Slot(pick(Job.ARRIVE, Machine.SWEEP) { it.p[0] == 1.0 && (if (deep) it.p[1] <= 400 else it.p[1] >= 300) && it.p[3] <= 1 }, from, n)
        fun body(from: Double): Slot = Slot(pick(Job.ARRIVE, Machine.SWEEP) { it.p[0] == 0.0 && it.p[3] <= 1 && it.p[1] <= 1600 }, from, n)

        // The last words of the old song float out into the hall. The new voice comes from far back and walks up to you.
        val last = f.lastWord; val voiceA = if (last < 1.2) Lane(listOf(0.0 to 0.0, 2.5 to OFF, n + 16 to OFF), soft = true, hall = listOf(0.0 to -12.0, 1.0 to -2.0, 3.5 to OFF, n + 16 to OFF)) else Lane(outOf(max(0.0, last - (if (f.cutsWord) 3.0 else 0.2)), last + 0.6), soft = true, hall = listOf(0.0 to OFF, max(0.0, last - 8) to OFF, last - 0.1 to -3.0, last + 0.8 to OFF, n + 16 to OFF))
        // While the beat is away nobody new sings: it would be at the wrong speed.
        val wait = if (shape == "Float" || shape == "Dawn") max(last + 0.3, q(0.5) - 0.5) else last + 0.3; val w = f.linesB.firstOrNull { it.from > wait && it.from < n - 1 }?.from; val voiceB = if (w == null) (if (f.sings) Lane(listOf(0.0 to OFF, n + 16 to OFF), listOf(Slot(pick(Job.ARRIVE, Machine.SWELL), max(0.0, n - 8), n, 0.0))) else none) else Lane(into(max(0.0, w - 0.5), min(n, w + 10), 0.0), soft = true, hall = listOf(0.0 to OFF, max(0.0, w - 0.5) to OFF, w to -4.0, n to -9.0, n + 2 to OFF, n + 16 to OFF))
        val breathIn = if (d.next() < 0.6) listOf(Slot(pick(Job.ARRIVE, Machine.SWELL), max(0.0, n - 8), n, -6.0)) else emptyList()
        val bassB = Lane(into(max(f.drumsB, n - 2 * bar), n, -1.0), listOf(Slot(Rack.all.first { it.machine == Machine.SWEEP && it.job == Job.ARRIVE && it.p[0] == 1.0 && it.p[1] == 160.0 && it.p[3] == 1.0 && it.p[4] < 1 }, max(0.0, n - 2 * bar), n)), soft = true)
        fun recipe(drumsA: Lane, bassA: Lane, restA: Lane, drumsB: Lane, restB: Lane, padA: Lane, padB: Lane, dip: Double) = Recipe(shape, drumsA, bassA, restA, voiceA, if (drums) drumsB else none, restB, voiceB, breathIn, 0.0, dip, seed = seed, bassB = if (drums) bassB else none, padA = padA, padB = padB, flow = true, hall = size, angels = angels)

        // Without new drums before the landing the old ones stay on, further and further away, and the new beat takes over at the landing.
        fun oldDrums(a: Double, z: Double, far: Double) = if (drums) Lane(outOf(a, z), listOf(thinner(max(0.0, a - 2 * bar))), true, hall(max(0.0, a - 2 * bar), (a + z) / 2, z + bar, far)) else Lane(listOf(0.0 to 0.0, q(0.4) to 0.0, n - bar to -7.0, n - 0.05 to OFF, n + 16 to OFF), listOf(thinner(q(0.3))), true, hall(q(0.3), q(0.8), n + 1, far))

        return when (shape) {
            // One long breath: groove into groove, melody into melody.
            "Flow" -> {
                val outMelody = if (dry) q(0.5) else q(0.85); val inMelody = if (dry) q(0.375) else q(0.125); val d0 = max(f.drumsB, q(0.3))
                recipe(oldDrums(q(0.35), max(q(0.75), min(n, d0 + 3 * bar)), -9.0), Lane(outOf(q(0.25), q(0.6)), soft = true), Lane(outOf(if (dry) 0.0 else q(0.3), outMelody), listOfNotNull(character(0.0, 0.6), if (d.next() < 0.5) darker(q(0.25)) else null), true, hall(0.0, outMelody - bar, outMelody + bar, -6.0)),
                    Lane(into(d0, max(q(0.85), d0 + 2 * bar), 0.0), listOf(body(d0)), true, hall(d0, d0 + bar, n, -9.0)), Lane(into(inMelody, n, 0.0), listOfNotNull(opens(inMelody, false), character(inMelody, 0.25)), true, listOf(0.0 to OFF, inMelody to OFF, inMelody + 2 * bar to -5.0, n to -9.0, n + 2 to OFF, n + 16 to OFF)),
                    if (dry) Lane(listOf(0.0 to OFF, q(0.2) to -8.0, q(0.5) to OFF, n + 16 to OFF), soft = true) else none, Lane(listOf(0.0 to OFF, inMelody to OFF, q(0.65) to -9.0, n - bar to -7.0, n to -5.0, n + 10 to OFF, n + 16 to OFF), soft = true), 2.5)
            }
            // The beat dissolves, a chord hangs in the air, and out of it comes the next song, in its own time.
            "Float" -> {
                val gone = q(0.375); val come = q(0.5); val d0 = max(f.drumsB, q(0.55))
                recipe(Lane(outOf(0.0, gone), listOf(if (d.next() < 0.5) thinner(0.0) else darker(0.0)), true, hall(0.0, gone * 0.6, gone + bar, -4.0)), Lane(outOf(0.0, q(0.25)), soft = true), Lane(outOf(0.0, gone), listOfNotNull(character(0.0, 0.7)), true, hall(0.0, gone * 0.6, gone + bar, -2.0)),
                    Lane(into(d0, n - 1, 0.0), listOf(body(d0)), true, hall(d0, d0 + bar, n, -7.0)), Lane(into(come, n, 0.0), listOfNotNull(opens(come, d.next() < 0.5), character(come, 0.4)), true, listOf(0.0 to OFF, come - 1 to OFF, come + 2 * bar to -3.0, n to -8.0, n + 2 to OFF, n + 16 to OFF)),
                    Lane(listOf(0.0 to OFF, q(0.3) to 1.5, q(if (dry) 0.5 else 0.7) to OFF, n + 16 to OFF), soft = true), Lane(listOf(0.0 to OFF, q(0.3) to OFF, q(0.55) to 1.5, n - bar to -4.0, n to -4.0, n + 10 to OFF, n + 16 to OFF), soft = true), 5.0)
            }
            // The old song fades into a huge room. In the quiet the new one gathers, a few grains first, then all of it.
            "Dawn" -> {
                val gone = q(0.45); val come = q(0.4); val d0 = max(f.drumsB, q(0.6)); val cloud = Slot(pick(Job.ARRIVE, Machine.CLOUD), come, n)
                recipe(Lane(outOf(q(0.1), gone), listOf(darker(0.0)), true, hall(0.0, gone * 0.7, gone + bar, -3.0)), Lane(outOf(0.0, q(0.3)), soft = true), Lane(outOf(q(0.1), gone), listOfNotNull(if (d.next() < 0.5) Slot(pick(Job.LIFT, Machine.CLOUD), 0.0, n) else character(0.0, 0.5)), true, hall(0.0, gone * 0.8, gone + bar, 0.0)),
                    Lane(into(d0, n - 1, 0.0), listOf(opens(d0, true)), true, hall(d0, d0 + bar, n, -6.0)), Lane(into(come, n - 2, 0.0), listOf(cloud), true, listOf(0.0 to OFF, come to OFF, come + 2 * bar to -2.0, n to -8.0, n + 2 to OFF, n + 16 to OFF)),
                    none, Lane(listOf(0.0 to OFF, q(0.3) to OFF, q(0.5) to -1.0, n - bar to -4.0, n to -4.0, n + 10 to OFF, n + 16 to OFF), soft = true), 4.5)
            }
            // The whole new song is down there from early on and slowly comes up.
            "Surface" -> {
                val from = if (dry) q(0.3) else 0.0; val d0 = max(f.drumsB, max(q(0.15), from)); val deep = opens(from, true); val outMelody = if (dry) q(0.45) else q(0.7)
                recipe(oldDrums(q(0.45), max(q(0.85), min(n, d0 + 3 * bar)), -7.0), Lane(outOf(q(0.3), q(0.6)), soft = true), Lane(outOf(if (dry) 0.0 else q(0.2), outMelody), listOfNotNull(character(0.0, 0.5)), true, hall(0.0, outMelody - bar, outMelody + bar, -4.0)),
                    Lane(into(d0, n, 0.0), listOf(Slot(deep.effect, d0, n)), true, hall(d0, d0 + 2 * bar, n + 1, -8.0)), Lane(into(from, n, 0.0), listOf(deep), true, listOf(0.0 to OFF, from to OFF, from + 2 * bar to -4.0, n to -8.0, n + 2 to OFF, n + 16 to OFF)),
                    if (dry) Lane(listOf(0.0 to OFF, q(0.2) to -7.0, q(0.45) to OFF, n + 16 to OFF), soft = true) else none, Lane(listOf(0.0 to OFF, from to OFF, q(0.6) to -8.0, n - bar to -7.0, n to -5.0, n + 10 to OFF, n + 16 to OFF), soft = true), 3.5)
            }
            // The old voice sings on, over the new song that is already playing.
            else -> {
                val d0 = max(f.drumsB, q(0.1))
                recipe(oldDrums(q(0.1), max(q(0.45), min(n, d0 + 2 * bar)), -9.0), Lane(outOf(q(0.125), q(0.4)), soft = true), Lane(outOf(0.0, q(0.5)), listOfNotNull(character(0.0, 0.5)), true, hall(0.0, q(0.35), q(0.6), -5.0)),
                    Lane(into(d0, max(q(0.5), d0 + 2 * bar), -0.5), listOf(body(d0)), true, hall(d0, d0 + bar, n, -9.0)), Lane(into(q(0.2), n, 0.0), listOf(opens(q(0.2), false)), true, listOf(0.0 to OFF, q(0.2) to OFF, q(0.45) to -6.0, n to -9.0, n + 2 to OFF, n + 16 to OFF)), none, Lane(listOf(0.0 to OFF, q(0.3) to OFF, q(0.7) to -10.0, n - bar to -7.0, n to -5.0, n + 10 to OFF, n + 16 to OFF), soft = true), 2.0)
            }
        }
    }

    /**
     * Listens for what makes a change feel smooth: it rises slowly, nothing jumps, there is no hole, nothing gets busier and busier, both
     * songs are heard together without fighting, and right before the landing it already sounds like the new song.
     */
    fun hear(s: Stage, m: RenderedMix, f: Director.Facts): Ear.Verdict {
        val n = s.beats; val rate = s.rate; val land = s.land; val mix = Bus(m.left, m.right); val why = LinkedHashMap<String, Double>(); val step = rate / 10; val cells = min(mix.size, land + 4 * (s.at[n + 1] - s.at[n])) / step
        val loud = DoubleArray(cells); val low = DoubleArray(cells); val mud = DoubleArray(cells); val high = DoubleArray(cells); val hits = BooleanArray(cells * 10); val a = Filter(rate); a.set(140.0, .7); val b = Filter(rate); b.set(420.0, .7); val c = Filter(rate); c.set(2500.0, .7); var was = -60.0; var block = 1e-8; var cnt = 0; val tiny = step / 10; var rest = 0
        for (k in 0 until cells) { var e = 1e-9; var l = 1e-9; var u = 1e-9; var h = 1e-9; for (i in k * step until (k + 1) * step) { val x = (mix.l[i] + mix.r[i]) * .5f; a.feed(mix.l[i], mix.r[i]); val y = (a.highL + a.highR) * .5f; b.feed(a.highL, a.highR); c.feed(x, x); e += y * y + .2f * (x - y) * (x - y); l += (x - y) * (x - y); val lo = (b.lowL + b.lowR) * .5f; u += lo * lo; h += c.highL * c.highL; block += c.highL * c.highL
            if (++cnt == tiny) { val v = 10 * kotlin.math.log10(block / tiny + 1e-8); val at = i / tiny; if (v - was > 7 && at - rest > 6 && v > -52 && at < hits.size) { hits[at] = true; rest = at }; was = v; block = 1e-8; cnt = 0 } }
            loud[k] = 10 * kotlin.math.log10(e / step); low[k] = 10 * kotlin.math.log10(l / step); mud[k] = 10 * kotlin.math.log10(u / step); high[k] = 10 * kotlin.math.log10(h / step) }
        fun mean(x: DoubleArray, from: Int, to: Int): Double { val p = from.coerceIn(0, cells - 1); val q = to.coerceIn(p + 1, cells); var v = 0.0; for (i in p until q) v += x[i]; return v / (q - p) }
        val one = land / step; val beat = max(3, (s.at[1] - s.at[0]) / step); val slow = DoubleArray(cells) { mean(loud, it - beat, it + beat + 1) }
        // Jumps: how much it changes within half a second, more than music does anyway.
        var jump = 0.0; for (k in 5 until cells) jump = max(jump, abs(slow[k] - slow[k - 5])); why["smooth"] = 1.4 - 0.22 * (jump - 1.0).coerceIn(0.0, 12.0)
        var hole = 0.0; for (k in beat until one + beat) hole = max(hole, mean(slow, k - 12, k + 13) - slow[k]); why["holes"] = -0.2 * (hole - 1.0).coerceAtLeast(0.0)
        val bottom = (one / 8..one * 6 / 10).minBy { slow[it] }; val rise = mean(slow, one - beat * 2, one) - slow[bottom]; why["rises"] = 0.9 * min(1.0, rise / 5.0) + 0.6 * Ear.order(DoubleArray(12) { mean(slow, bottom + (one - bottom) * it / 12, bottom + (one - bottom) * (it + 1) / 12) }, 0, 11)
        why["sinks"] = -0.1 * (mean(slow, 0, beat * 2) - slow[bottom] - 7).coerceAtLeast(0.0)
        fun busy(x: Int, y: Int) = (x * 10 until min(y * 10, hits.size)).count { hits[it] } / max(0.1, (y - x) / 10.0)
        val own = busy(one, cells); val late = busy(one * 3 / 4, one); val early = busy(0, one / 2); why["hurries"] = -0.35 * (late - max(own, early) * 1.25).coerceAtLeast(0.0)
        // The landing: the same song, only closer, with its bass.
        val before = doubleArrayOf(mean(mud, one - beat * 2, one), mean(high, one - beat * 2, one), mean(slow, one - beat * 2, one)); val after = doubleArrayOf(mean(mud, one, one + beat * 2), mean(high, one, one + beat * 2), mean(slow, one + 1, one + beat * 2)); why["lands softly"] = 0.5 - 0.07 * ((abs(before[0] - after[0]) - 2).coerceAtLeast(0.0) + (abs(before[1] - after[1]) - 2).coerceAtLeast(0.0)) - 0.12 * abs(after[2] - before[2] - 1.5)
        why["bass arrives"] = 0.05 * (mean(low, one, one + beat * 4) - mean(low, one - beat * 6, one - beat)).coerceIn(-2.0, 8.0)
        val la = Climb.loudness(s, m.onlyA!!, land); val lb = Climb.loudness(s, m.onlyB!!, land); var both = 0.0; for (k in 0 until n) if (abs(la[k] - lb[k]) < 7) both++; why["together"] = 0.8 * min(1.0, both / (n * 0.3))
        val ra = m.recipe!!.restA; val rb = m.recipe!!.restB; var fight = 0.0; if (!f.c.friends) for (k in 0 until n) fight += min(ra.amp(k + .5), rb.amp(k + .5)).coerceAtMost(0.5f).toDouble(); why["wrong notes"] = -0.25 * fight
        var thick = 0.0; for (k in 0 until one) thick = max(thick, mean(mud, k - 5, k + 6) - max(mean(mud, 0, beat * 2), mean(mud, one, cells)) - 1.5); why["thick"] = -0.15 * thick; why["squeezed"] = -0.15 * (m.held - 1.0).coerceAtLeast(0.0)
        return Ear.Verdict(why.values.sum(), why, (0 until n).map { slow[min(cells - 1, (s.at[it] + s.at[it + 1]) / 2 / step)].toInt() })
    }
}
