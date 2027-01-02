package com.theveloper.pixelplay.automix

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** What was used in the last few changes, so that the next one surprises again. */
class Memory(val shapes: List<String> = emptyList(), val effects: List<Int> = emptyList(), val machines: List<Machine> = emptyList()) {
    fun plus(r: Recipe) = Memory((listOf(r.shape) + shapes).take(4), (r.effects.map { it.id } + effects).take(60), (r.effects.map { it.machine } + machines).take(16))
}

/**
 * Decides how a climb sounds. It knows both songs bar by bar, thinks of several different ideas (who leaves when, who comes when, which
 * of the [Rack]'s effects on which instrument), plays all of them to the [Ear] and keeps the one that climbs best and lands best.
 */
internal object Director {
    /** What the decision is based on. */
    class Facts(s: Stage) {
        val beats = s.beats; val c = s.p.climb!!; val a = s.p.a; val b = s.p.b
        /** 0 is a ballad, 1 is a rave. */
        val hype: Double = run {
            val tempo = 60 / b.beatLength(c.land, c.land + 4); val quick = (((if (tempo < 85) tempo * 2 else tempo) - 85) / 70).coerceIn(0.0, 1.0)
            val drums = ((mean(b, c.land, c.land + 4) { it.drums } + 24) / 14).coerceIn(0.0, 1.0); val bass = ((mean(b, c.land, c.land + 4) { it.bass } + 26) / 14).coerceIn(0.0, 1.0); val old = ((mean(a, c.from - 4, c.from) { it.drums } + 24) / 14).coerceIn(0.0, 1.0)
            0.3 * quick + 0.3 * drums + 0.2 * bass + 0.2 * old
        }
        /** The beat after which the old song has sung its last line, and the one where the new song may sing. */
        val linesB = s.linesB
        val sings = s.linesB.any { it.from > beats - 0.6 && it.from < beats + 2.5 }
        val lastWord: Double; val cutsWord: Boolean; val firstWord: Double?
        val drumsA = (0 until beats / s.meter).count { mean(a, c.from + it, c.from + it + 1) { x -> x.drums } > -30 || c.loop > 0 } * s.meter > beats / 2
        /** From which beat on the new song has drums of its own before the landing. */
        val drumsB: Double = (s.first / s.meter until beats / s.meter).firstOrNull { k -> if (c.lead == 0) true else (k until beats / s.meter).all { j -> b.bars[c.land - beats / s.meter + j].drums > mean(b, c.land, c.land + 4) { it.drums } - 14 } }?.let { it * s.meter.toDouble() } ?: beats.toDouble()

        init {
            val limit = beats * 0.56; val done = s.linesA.filter { it.to <= limit + 1.5 && it.from < limit - 2 }; val over = s.linesA.firstOrNull { it.from < limit - 2 && it.to > limit + 1.5 }
            lastWord = if (over != null) round(limit / 2) * 2 else (done.lastOrNull()?.to ?: 0.0); cutsWord = over != null
            // A line of the new song is only sung if it is heard from its start and the old voice has gone.
            firstWord = s.linesB.firstOrNull { it.from > lastWord + 0.3 && it.from < beats - 1.0 }?.from
        }

        private fun mean(m: SongMap, from: Int, to: Int, f: (Bar) -> Double): Double { val x = from.coerceIn(0, m.bars.size - 1); val y = to.coerceIn(x + 1, m.bars.size); var v = 0.0; for (i in x until y) v += f(m.bars[i]); return v / (y - x) }
    }

    val SHAPES = listOf("Staircase", "Surface", "Valley", "Call", "Spiral", "Handover")

    /** For tuning: told about every idea and what the ear said. */
    var said: ((Recipe, Ear.Verdict) -> Unit)? = null

    /** The best of [tries] ideas, and what the ear said about it. */
    fun best(s: Stage, taste: MixTaste, memory: Memory, tries: Int, seed: Int, hands: Int): RenderedMix {
        val f = Facts(s); val dice = Dice(seed); val order = SHAPES.filter { fits(it, f) }.sortedBy { memory.shapes.count { m -> m == it } * 2.0 + (memory.shapes.indexOf(it).let { i -> if (i == 0) 3.0 else 0.0 }) + dice.next() }
        return contest(tries, hands) { k -> val shape = order[k % min(order.size, 4)]; val r = idea(shape, f, taste, memory, Dice(seed * 31 + k * 977), seed + k); val m = Climb.render(s, r); val v = Ear.hear(s, m, f); m to Ear.Verdict(v.score - 0.25 * memory.shapes.take(2).count { it == r.shape }, v.why, v.curve) }
    }

    /**
     * The flowing tastes: nothing is chosen from a list. The [Composer] finds a few ways to bring these two songs together, each is played
     * with different hands, and what sounded best is changed a little again and again, as long as it gets better. Null when these two
     * songs don't belong on top of each other at all.
     */
    fun compose(plans: List<MixPlan>, a: Pcm, b: Pcm, pa: Parts, pb: Parts, taste: MixTaste, memory: Memory, tries: Int, seed: Int, hands: Int): RenderedMix? {
        val paths = Composer.paths(plans, { m, first, count -> val old = plans.any { it.a === m }; Heard(m, if (old) a else b, if (old) pa else pb, first, count) }, memory, seed, max(1, min(4, tries / 2))); if (paths[0].cost > Composer.STRANGERS) return null; val top = paths[0].cost; val dice = Dice(seed * 7 + 3)
        // Songs are laid out once for every meeting place, speed and key.
        val stages = ArrayList<Pair<Path, Stage>>(); var best: RenderedMix? = null; var hand = Composer.Touch.any(dice); var path = paths[0]; val first = max(1, tries * 2 / 3); var left = tries
        fun stage(q: Path): Stage = stages.firstOrNull { (x, _) -> x.p === q.p && x.ride.key == q.ride.key && x.ride.pace === q.ride.pace }?.second ?: run { if (stages.size >= (if (hands > 1) 2 else 1)) stages.removeAt(0); Stage(q.p, a, b, pa, pb, q.ride) }.also { stages += q to it }
        fun round(q: Path, tried: List<Composer.Touch>) { if (tried.isEmpty()) return; val s = stage(q); val m = contest(tried.size, hands) { k -> val r = Composer.play(q, tried[k], taste, seed + k); val m = Blend.render(s, r); val v = Blend.hear(s, m); m to Ear.Verdict(v.score - 0.45 * (q.cost - top), v.why, v.curve) }
            left -= tried.size; if (best == null || m.verdict!!.score > best!!.verdict!!.score + 1e-9) { best = m; path = q; hand = tried[m.won] } }
        for ((i, q) in paths.withIndex()) round(q, List((first + paths.size - 1 - i) / paths.size) { Composer.Touch.any(dice) })
        while (left > 0) { val from = hand; round(path, List(min(left, 4)) { from.other(dice) }) }
        return best!!
    }

    /** Every idea stands on its own, so several are played at once. Which one wins does not depend on who finishes first. */
    private fun contest(tries: Int, hands: Int, one: (Int) -> Pair<RenderedMix, Ear.Verdict>): RenderedMix {
        val next = java.util.concurrent.atomic.AtomicInteger(); val lock = Any(); var top: RenderedMix? = null; var broke: Throwable? = null
        val work = Runnable { while (true) { val k = next.getAndIncrement(); if (k >= tries) break
            try { val (m, v) = one(k); m.onlyA = null; m.onlyB = null; m.verdict = v; m.won = k; synchronized(lock) { said?.invoke(m.recipe!!, v); val b = top; if (b == null || v.score > b.verdict!!.score || (v.score == b.verdict!!.score && k < b.won)) top = m } } catch (e: Throwable) { synchronized(lock) { broke = broke ?: e }; break } } }
        val others = List(hands.coerceAtMost(tries) - 1) { Thread(work, "automix-$it").apply { isDaemon = true; start() } }; work.run(); for (t in others) t.join()
        broke?.let { throw it }; return top!!.also { it.release() }
    }

    private fun fits(shape: String, f: Facts): Boolean = when (shape) {
        "Handover" -> f.drumsB <= f.beats * 0.3 && f.beats >= 16
        "Spiral" -> f.drumsA
        else -> true
    }

    /** How daring, from 0 to 1. */
    private fun daring(f: Facts, t: MixTaste) = (0.08 + 0.55 * f.hype + when (t) { MixTaste.SMOOTH -> -0.25; MixTaste.CLUB -> 0.0; MixTaste.WILD -> 0.3 }).coerceIn(0.05, 0.95)

    fun idea(shape: String, f: Facts, taste: MixTaste, memory: Memory, d: Dice, seed: Int): Recipe {
        val n = f.beats.toDouble(); val bar = f.a.meter.toDouble(); val dare = daring(f, taste); val dry = !f.c.friends; val used = HashSet<Machine>(); val OFF = -60.0
        /** A place in the climb (0 to 1), on the nearest bar, or half bar in a short one. */
        fun q(x: Double): Double { val g = if (n < 24) bar / 2 else bar; return (round(x * n / g) * g).coerceIn(0.0, n) }
        /** One effect for this job. First which machine, then which of its settings; what was heard lately is less likely. */
        fun pick(job: Job, vararg of: Pair<Machine, Double>, want: Double = dare, only: (Effect) -> Boolean = { true }): Effect {
            val has = of.filter { (m, _) -> Rack.all.any { it.machine == m && it.job == job && only(it) } }
            val (m, _) = d.pick(has) { (m, w) -> w * exp(-0.5 * memory.machines.count { it == m }) * (if (m in used) 0.25 else 1.0) }; used += m
            return d.pick(Rack.all.filter { it.machine == m && it.job == job && only(it) }) { exp(-((it.wild - want) / 0.24).let { x -> x * x }) * (if (it.id in memory.effects) 0.08 else 1.0) + 1e-4 }
        }
        val breath = when { dare > 0.75 -> d.pick(listOf(.5, 1.0, 2.0)) { if (it == 1.0) 2.0 else 1.0 }; dare > 0.45 -> d.pick(listOf(.25, .5, 1.0)) { if (it == .5) 2.0 else 1.0 }; else -> d.pick(listOf(.25, .5)) { 1.0 } }
        val end = n - breath

        var voiceLeads = false
        // ---- goodbyes
        fun goodbye(at: Double, big: Boolean): Slot { val e = pick(Job.LEAVE, Machine.ECHO to 3.0, Machine.ROOM to (if (big) 2.5 else 1.2), Machine.FREEZE to 0.6, want = if (big) dare else dare * 0.7); return Slot(e, max(0.0, at - 4), at) }
        fun lastWords(): Lane = if (f.lastWord < 0.6) Lane(listOf(0.0 to OFF, 1.0 to OFF)) else { val e = f.lastWord + 0.08; val t = pick(Job.LEAVE, Machine.ECHO to 3.0, Machine.ROOM to 1.0, want = 0.35) { it.machine != Machine.ECHO || it.p[0] >= 0.5 }; Lane(listOf(0.0 to 0.0, e to 0.0, e to OFF, n to OFF), listOf(Slot(t, max(0.0, e - 1.5), e))) }
        fun newVoice(): Lane { val w = f.firstWord ?: return if (!f.sings) Lane(listOf(0.0 to OFF, n to OFF)) else { // Its first word is heard before it is sung: backwards out of a hall, or as an echo that runs ahead.
            voiceLeads = true; val e = pick(Job.ARRIVE, Machine.SWELL to 2.0, Machine.GHOST to 1.0, want = 0.35); Lane(listOf(0.0 to OFF, n to OFF), listOf(Slot(e, max(0.0, n - 8), n))) }; val a = max(0.0, w - 0.3); val e = pick(Job.ARRIVE, Machine.WASH to 2.0, Machine.SWEEP to 2.0, want = 0.2) { it.machine != Machine.SWEEP || it.p[0] != 0.0 || it.p[1] < 1000 }; return Lane(listOf(0.0 to OFF, a to OFF, a to -7.0, n to 0.0), if (n - a > 6) listOf(Slot(e, a, n - 0.5)) else emptyList()) }

        // ---- what neither song has
        val extras = ArrayList<Slot>()
        fun around(from: Double, rolls: Boolean) {
            val sung = f.firstWord != null && f.firstWord < n * 0.8
            val long = listOf(8.0, 16.0, 32.0).filter { it <= n - from + 1 }.maxOrNull() ?: 8.0
            extras += if (d.next() < 0.62) Slot(pick(Job.LIFT, Machine.WIND to 1.0) { it.p[0] <= long }, max(0.0, end - long), end, if (sung) -4.0 else -1.0) else Slot(pick(Job.LIFT, Machine.SYNTH to 1.0) { it.p[0] <= long && (dare > 0.4 || it.p[1] != 1.0) }, max(0.0, end - long), end, if (sung) -6.0 else -3.0)
            if (rolls && dare > 0.25) { val a = max(q(0.5), n - 16); extras += Slot(pick(Job.LIFT, Machine.SNARES to 1.0) { it.p[2] != 1.0 }, a, end, -5.0 + dare * 4 - (if (sung) 2.5 else 0.0)) }
            extras += Slot(pick(Job.HIT, Machine.SUCK to 1.0) { it.p[0] <= 4 }, max(0.0, n - 4), n, if (voiceLeads) -5.0 else -1.5)
            // A soft chord of the new song's key that grows underneath: nothing falls apart where the drums leave holes.
            val hold = Rack.all.first { it.machine == Machine.SYNTH && it.p[1] == 0.0 && it.p[4] == 0.0 && it.p[3] == 0.0 && it.p[2] == -7.0 }; extras += Slot(Effect(hold.id, hold.machine, hold.job, "Chord that holds", 0.1, n * 0.85, 0.0, 0.0, 0.0, 0.0, 0.0), 0.0, end, -2.0)
            if (f.hype > 0.3) extras += Slot(pick(Job.HIT, Machine.BOOM to 1.0), n - 1, n, -7.0 + 5 * dare)
            extras += Slot(pick(Job.HIT, Machine.CRASH to 1.6, Machine.FALL to 1.0, Machine.STAB to (if (f.hype < .5) 1.0 else 0.4)), n - 1, n, -6.0 + 4 * dare)
        }

        fun build(from: Double, gentle: Boolean): List<Slot> { // the old drums towards the end
            val l = ArrayList<Slot>(); val two = max(from, end - 8 - 1e-9); l += Slot(pick(Job.LIFT, Machine.SWEEP to 3.0, Machine.DRIVE to 0.8, Machine.WASH to 0.6, Machine.CRUSH to 0.5) { it.machine != Machine.SWEEP || (it.p[0] == 0.0 && it.p[2] >= 700) }, from, end)
            if (!gentle) { val e = pick(Job.LIFT, Machine.ROLL to 3.0, Machine.GATE to 1.2); l.add(0, Slot(e, if (e.machine == Machine.ROLL) max(from, end - Fx.ROLLS[e.p[0].toInt()].sum()) else two, end)) }; return l
        }
        fun rising(from: Double): Slot = Slot(pick(Job.ARRIVE, Machine.SWEEP to 4.0, Machine.WASH to 1.6, Machine.GATE to 0.9 * dare + 0.2, Machine.PUMP to 0.8, Machine.PAN to 0.4, Machine.CRUSH to 0.5 * dare, Machine.DRIVE to 0.4 * dare, Machine.RING to 0.15 * dare), from, n)
        fun body(from: Double): Slot = Slot(pick(Job.ARRIVE, Machine.SWEEP to 1.0) { it.p[0] == 0.0 }, from, n)
        fun odd(from: Double, to: Double): Slot = Slot(pick(Job.COLOUR, Machine.PHASE to 2.0, Machine.FLANGE to 1.2, Machine.GATE to 1.2, Machine.WOW to 1.5, Machine.PAN to 1.0, Machine.PUMP to 1.0, Machine.TALK to 0.5 * dare, Machine.CRUSH to 0.3 * dare, Machine.DRIVE to 0.6), from, to)
        fun lifting(from: Double, to: Double): Slot = Slot(pick(Job.LIFT, Machine.SWEEP to 3.0, Machine.WASH to 1.6, Machine.FLANGE to 1.0, Machine.REPEAT to 1.0, Machine.TUNE to 0.5 * dare, Machine.WIDE to 0.5, Machine.PUMP to 0.8, Machine.PAN to 0.6, Machine.RING to 0.3 * dare) { it.machine != Machine.SWEEP || it.p[0] != 1.0 || !dry }, from, to)
        fun from(x: Double, a: Double, z: Double = -1.0) = listOf(0.0 to OFF, x to OFF, x to (if (dry) a + 4 else a), n to z)
        fun until(x: Double, z: Double = 0.0) = if (x <= 0) listOf(0.0 to OFF, n to OFF) else listOf(0.0 to 0.0, x to z, x to OFF, n to OFF)
        val none = Lane(listOf(0.0 to OFF, n to OFF)); val voiceA = lastWords(); val voiceB = newVoice(); val startB = max(q(0.25), 0.0)

        return when (shape) {
            // One more instrument on every step.
            "Staircase" -> {
                val restOut = if (dry) q(0.375) else q(0.625); val restIn = if (dry) restOut else q(0.25); val drumsIn = max(q(0.5), f.drumsB); around(n * 0.5, true); val odd = d.next() < 0.5
                Recipe(shape, Lane(until(end), build(q(0.5), false)), Lane(until(q(0.25))), Lane(until(restOut, -3.0), listOfNotNull(if (odd) odd(0.0, restOut) else null, lifting(0.0, restOut), goodbye(restOut, false))), voiceA,
                    if (drumsIn < n) Lane(from(drumsIn, -12.0, -4.0), listOf(body(drumsIn))) else none, Lane(from(restIn, -15.0), listOf(rising(restIn))), voiceB, extras, breath, 6.0 + 2 * dare, seed = seed)
            }
            // The whole new song is there from the beginning, far below, and comes up.
            "Surface" -> {
                val e = pick(Job.ARRIVE, Machine.SWEEP to 1.0) { it.p[0] == 1.0 }; val restOut = if (dry) q(0.25) else q(0.5); val restIn = if (dry) restOut else 0.0; around(n * 0.5, dare > 0.5)
                Recipe(shape, Lane(until(if (dare > 0.5) end else q(0.875)), build(q(0.5), dare < 0.5)), Lane(until(q(0.375))), Lane(until(restOut, -4.0), listOf(lifting(0.0, restOut), goodbye(restOut, true))), voiceA,
                    if (f.drumsB < n) Lane(from(max(q(0.125), f.drumsB), -8.0, -3.0), listOf(Slot(e, max(q(0.125), f.drumsB), n), body(max(q(0.125), f.drumsB)))) else none, Lane(from(restIn, -11.0), listOfNotNull(Slot(e, restIn, n), if (d.next() < 0.4) odd(restIn, q(0.75)) else null)), voiceB, extras, breath, 6.0 + dare, seed = seed)
            }
            // Everything falls away at once, and it builds again from nothing.
            "Valley" -> {
                val restOut = if (dry) q(0.25) else q(0.5); val restIn = if (dry) restOut else q(0.125); val drumsIn = max(q(0.625), f.drumsB); around(n * 0.5, true); val beatIn = q(0.25)
                extras += Slot(d.pick(Rack.all.filter { it.machine == Machine.SNARES && it.p[2] == 1.0 }) { if (it.p[0] == 4.0 || it.p[0] == 3.0) 1.0 else 2.0 }, beatIn, end, -4.0)
                val stop = if (dare > 0.55 && d.next() < 0.4) Slot(pick(Job.LEAVE, Machine.STOP to 1.0, Machine.SPIN to 0.5, Machine.BACK to 0.5), 0.0, bar) else null; val out = if (stop != null) bar else 0.5
                Recipe(shape, Lane(until(out), listOfNotNull(stop, goodbye(out, true))), Lane(until(out)), Lane(listOf(0.0 to 0.0, restOut to -5.0, restOut to OFF, n to OFF), listOf(Slot(pick(Job.LIFT, Machine.WASH to 2.0, Machine.REPEAT to 1.0, Machine.SWEEP to 1.0), 0.0, restOut), goodbye(restOut, true))), voiceA,
                    if (drumsIn < n) Lane(from(drumsIn, -14.0, -3.0), listOf(body(drumsIn))) else none, Lane(from(restIn, -13.0), listOf(rising(restIn))), voiceB, extras, breath, 9.0 + 2 * dare, seed = seed)
            }
            // The best moment of the new song is called out before it comes, more and more often.
            "Call" -> {
                val restOut = q(0.5); val calls = ArrayList<Triple<Double, Double, Double>>(); var x = q(0.25); val piece = if (dare > 0.6) 0.5 else 1.0
                while (x < end - 0.2) { val u = x / n; val gap = if (u < 0.5) bar else if (u < 0.75) 2.0 else if (u < 0.875) 1.0 else if (dare > 0.5) 0.5 else 1.0; calls += Triple(x, min(piece, gap * 0.9), -10 + 9 * u); x += gap }
                around(n * 0.5, dare > 0.4); val cs = listOf(Slot(if (d.next() < 0.5) pick(Job.LIFT, Machine.SWEEP to 1.0) { it.p[0] == 2.0 || (it.p[0] == 0.0 && it.p[2] <= 900) } else pick(Job.LIFT, Machine.REPEAT to 1.0, Machine.WASH to 1.0), q(0.25), n))
                Recipe(shape, Lane(until(end), build(q(0.5), false)), Lane(until(q(0.5))), Lane(until(restOut, -4.0), listOf(lifting(q(0.125), restOut), goodbye(restOut, false))), voiceA,
                    none, Lane(from(q(0.625), -16.0, -5.0), listOf(rising(q(0.625)))), if (voiceLeads) voiceB else none, extras, breath, 6.0 + 2 * dare, calls, cs, seed)
            }
            // The old song's last bars wind themselves up, tighter and higher.
            "Spiral" -> {
                val up = pick(Job.LIFT, Machine.ROLL to 1.0) { it.p[1] > 0 && Fx.ROLLS[it.p[0].toInt()].sum() >= 8 }; val a = max(q(0.375), end - Fx.ROLLS[up.p[0].toInt()].sum()); val restIn = q(0.5); around(n * 0.5, true)
                val same = Rack.all.first { it.machine == Machine.ROLL && it.p[0] == up.p[0] && it.p[1] == 0.0 }; val high = Slot(pick(Job.LIFT, Machine.SWEEP to 1.0) { it.p[0] == 0.0 && it.p[2] in 300.0..1700.0 }, a, end)
                Recipe(shape, Lane(until(end), listOf(Slot(same, a, end), high, goodbye(end, false))), Lane(until(q(0.5))), Lane(until(end, -3.0), listOfNotNull(if (d.next() < 0.5) odd(0.0, a) else null, Slot(up, a, end), high)), voiceA,
                    if (f.drumsB <= restIn) Lane(from(restIn, -14.0, -5.0), listOf(body(restIn))) else none, if (dry) none else Lane(from(restIn, -16.0, -3.0), listOf(rising(restIn))), if (dry && !voiceLeads) none else voiceB, extras, breath, 5.0 + 2 * dare, seed = seed)
            }
            // The new beat takes over early, under the old song. Then that beat is the one that builds.
            else -> {
                val swap = max(startB, f.drumsB); val restOut = if (dry) q(0.5) else q(0.625); val restIn = if (dry) restOut else q(0.5); around(n * 0.6, true)
                Recipe(shape, Lane(until(swap), listOf(Slot(pick(Job.LIFT, Machine.ROLL to 1.0, Machine.GATE to 0.4) { it.machine != Machine.ROLL || Fx.ROLLS[it.p[0].toInt()].sum() <= 8 }, max(0.0, swap - 4), swap), goodbye(swap, false))), Lane(until(swap)), Lane(until(restOut, -2.0), listOf(odd(swap, restOut), lifting(q(0.375), restOut), goodbye(restOut, true))), voiceA,
                    Lane(listOf(0.0 to OFF, swap to OFF, swap to -1.5, n to -1.5), build(q(0.625), false)), Lane(from(restIn, -13.0), listOf(rising(restIn))), voiceB, extras, breath, 5.0 + dare, seed = seed)
            }
        }
    }
}

/** Listens to a finished climb the way a listener would: does it go up, does nothing get in the way, and is the landing worth it? */
internal object Ear {
    class Verdict(val score: Double, val why: Map<String, Double>, val curve: List<Int> = emptyList())

    fun hear(s: Stage, m: RenderedMix, f: Director.Facts): Verdict {
        val n = s.beats; val hush = m.hush; val mix = Bus(m.left, m.right); val low = DoubleArray(n + 4); val mid = DoubleArray(n + 4); val high = DoubleArray(n + 4); val busy = DoubleArray(n + 4); val lp = Filter(s.rate); lp.set(130.0, .7); val hp = Filter(s.rate); hp.set(2800.0, .7); val w = s.rate / 100
        for (k in 0 until n + 4) {
            val a = s.at[k]; val z = if (k < n) max(a + w, min(s.at[k + 1], hush)) else s.at[k + 1]; var el = 1e-9; var em = 1e-9; var eh = 1e-9; var block = 1e-9; var was = -60.0; var c = 0; if (k < n && a >= hush) { low[k] = -90.0; mid[k] = -90.0; high[k] = -90.0; continue }
            for (i in a until min(z, mix.size)) { lp.feed(mix.l[i], mix.r[i]); hp.feed(mix.l[i], mix.r[i]); val x = lp.lowL; val y = hp.highL; val q = mix.l[i] - x - y; el += x * x; em += q * q; eh += y * y; block += y * y; if (++c == w) { val v = 10 * log10(block / w + 1e-7); busy[k] += max(0.0, v - was - 2); was = v; block = 1e-9; c = 0 } }
            val t = (z - a).toDouble(); low[k] = 10 * log10(el / t); mid[k] = 10 * log10(em / t); high[k] = 10 * log10(eh / t)
        }
        val why = LinkedHashMap<String, Double>(); val last = (0 until n).last { mid[it] > -80 }; val first = (n * 0.2).toInt(); val loud = Climb.loudness(s, mix, hush)
        // Up, and not in steps back.
        why["climbs"] = 0.9 * order(loud, first, last) + 0.7 * order(high, first, last) + 0.4 * order(busy, first, last)
        var hole = 0.0; var run = loud[first]; for (k in first..last) { hole = max(hole, run - loud[k] - 3.0); run = max(run, loud[k]) }; why["holes"] = -0.10 * hole; why["height"] = 0.08 * (loud[last] - (first until first + 4).minOf { loud[it] }).coerceIn(0.0, 9.0)
        // The landing: the bass is back, and it is louder than what came before.
        val bar = (n until n + 4); val lowNow = bar.sumOf { low[it] } / 4; val lowThen = (last - 3..last).sumOf { low[it] } / 4; why["bass is back"] = 0.10 * (lowNow - lowThen).coerceIn(-4.0, 11.0)
        val top = Climb.loudnessOf(mix, s.land, min(s.at[n + 4], m.left.size), s.rate); why["lands"] = 0.5 - 0.20 * abs((top - loud[last]).coerceIn(-9.0, 12.0) - 2.5); why["too much"] = -0.12 * ((first..last).maxOf { loud[it] } - top - 0.5).coerceAtLeast(0.0)
        // Two songs at once must not fight or stand in each other's way.
        val la = Climb.loudness(s, m.onlyA!!, hush); val lb = Climb.loudness(s, m.onlyB!!, hush); var fight = 0.0; var both = 0.0
        if (!f.c.friends) { val ra = m.recipe!!.restA; val rb = m.recipe!!.restB; for (k in 0 until n) if (min(ra.dB(k + .5), rb.dB(k + .5)) > -18) fight += 1.0 }; why["wrong notes"] = -0.10 * fight
        for (k in 0..last) if (abs(la[k] - lb[k]) < 4) both += 1.0; why["together"] = 0.5 * min(1.0, both / (n * 0.25)); val heard = (0..last).count { lb[it] > loud[it] - 9 } / n.toDouble(); why["new song heard"] = 1.4 * min(0.5, heard)
        // Sharp and thin gets tiring.
        val sharp = (first..last).maxOf { high[it] - mid[it] }; val own = bar.sumOf { high[it] - mid[it] } / 4; why["shrill"] = -0.07 * (sharp - own - 7).coerceAtLeast(0.0); why["squeezed"] = -0.12 * (m.held - 2.0).coerceAtLeast(0.0)
        return Verdict(why.values.sum(), why, loud.map { it.toInt() })
    }

    /** 1 when every later value is higher, 0 when there is no direction, below when it falls. */
    fun order(x: DoubleArray, from: Int, to: Int): Double { var up = 0; var all = 0; for (i in from..to) for (j in i + 1..to) { if (x[i] < -80 || x[j] < -80) continue; val d = x[j] - x[i]; if (d > 0.3) up++ else if (d < -0.3) up--; all++ }; return up / max(1.0, all.toDouble()) }
}
