package com.theveloper.pixelplay.automix

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class MixStyle {
    /** Instrument by instrument it goes up until the new song's big moment, and lands exactly there. */
    CLIMB,
    /** The old song's beat stops on the "one" and the new one's starts, while the old voice sings on over it. */
    MASHUP,
    /** The new voice jumps onto the old beat; some bars later its own beat drops. */
    TAKEOVER,
    /** The old song repeats in shorter and shorter pieces and rises; a breath of silence; the new song hits. */
    DROP,
    /** The speeds don't fit: the old drums go on alone and change their speed until the new song can begin. Adds bars, cuts nothing. */
    BRIDGE,
    /** The old record is stopped by hand, and the new song hits. */
    BRAKE,
    /** Both songs on one beat: the old one thins out, the bass changes hands in the middle. */
    BLEND,
    /** Like [BLEND], and the old song's last bars repeat in shorter and shorter pieces. */
    LOOP,
    /** The old song leaves in an echo, the new one starts on its "one". For songs whose speeds don't fit. */
    ECHO,
    /** A soft fade, for music without a steady beat. */
    FADE,
}

/** How much of a DJ the listener wants. */
enum class MixTaste {
    /** Everything flows, sometimes it floats. The usual one. */
    SMOOTH,
    /** Flows too, with a move now and then. */
    CLUB,
    /** A DJ with both hands full: rolls, stops, drops. */
    WILD,
}

/**
 * One way from song [a] into song [b].
 *
 * The old song is gone at bar [exit]; the new one is heard from bar [entry] on. They share [bars] bars, and the bass changes
 * hands [swapBeat] beats into them. [a] and [b] are the maps the bar numbers belong to (one may be counted twice as fast).
 */
class MixPlan(
    val style: MixStyle,
    val a: SongMap,
    val b: SongMap,
    val exit: Int,
    val entry: Int,
    val bars: Int,
    val swapBeat: Int,
    /** How long the old song's beats are stretched during the shared bars (1 = not at all), and the new one's. */
    val stretchA: Double,
    val stretchB: Double,
    /** Beats over which the old song eases into the shared speed, and the new one back to its own. */
    val easeIn: Int,
    val easeOut: Int,
    val score: Double,
    /** What the score is made of, for the log and for tuning. */
    val why: Map<String, Double>,
) {
    /** Fades only: how long both are heard, in seconds, and where the new song starts. */
    var fadeSeconds: Double = 0.0
    var fadeFromA: Double = 0.0
    var fadeFromB: Double = 0.0
    /** The notes would fight: only the drums of the other song play along. */
    var dry: Boolean = false
    /** Climbs only. */
    var climb: ClimbPlan? = null
    /** The same landing from other places in the old song. Which one is the smoothest can only be heard. */
    var others: List<MixPlan> = emptyList()
    /** What to do when it turns out that these two songs cannot be brought together well. */
    var instead: MixPlan? = null
}

object MixPlanner {
    /** Nothing of the old song may be cut before this much of it was heard: it counts as played then. */
    const val PLAYED = 0.85
    const val MOST_CUT_S = 45.0
    const val MOST_SKIPPED_S = 16.0
    /** Up to this tempo gap only the new song adapts; up to [MEET] both do. */
    const val FOLLOW = 0.03
    const val MEET = 0.085
    /** Below this the notes of two songs fight each other. */
    const val FITS = 0.45
    /** Below this a beat-matched plan isn't worth it. */
    const val GOOD = 0.9

    /** The ways to try, best first. Always at least one: a fade works for every pair. */
    fun plans(a: SongMap, b: SongMap, loopAllowed: Boolean = true, parts: Boolean = false, lately: List<MixStyle> = emptyList(), skip: Double = MOST_SKIPPED_S, taste: MixTaste = MixTaste.SMOOTH, /** The old song was mixed in itself not long ago: it is not left before this moment (seconds). */ earliest: Double = 0.0): List<MixPlan> {
        val smooth = taste == MixTaste.SMOOTH; val loops = loopAllowed && !smooth; val out = ArrayList<MixPlan>()
        if (steady(a) && steady(b) && a.meter == b.meter) {
            out += blends(a, b, loops, parts)
            if (parts) out += moves(a, b, skip)
            val ratio = ln(lastBeat(a) / firstBeat(b))
            if (parts && ratio > 0.45) out += moves(a.doubled(), b, skip)
            if (parts && ratio < -0.45) out += moves(a, b.doubled(), skip)
            if (ratio > 0.45) out += blends(a.doubled(), b, loops, parts)
            if (ratio < -0.45) out += blends(a, b.doubled(), loops, parts)
            if (parts) out += bridges(if (ratio > 0.35) a.doubled() else a, if (ratio < -0.35) b.doubled() else b)
        }
        val up = if (parts && steady(a) && steady(b) && a.meter == b.meter) climbs(a, b, taste, earliest) else emptyList()
        val best = out.filter { it.score >= GOOD }.sortedByDescending { it.score }.distinctBy { it.exit * 1000 + it.entry }.take(3)
        val hits = drops(a, b).filter { it.score >= GOOD }
        // A move you can hear beats a blend, unless the blend is much the better fit.
        // The move of the last few changes is worth less: a trick is only good the first time.
        // Climbs are made of many different things, so they wear out more slowly.
        // The smooth taste knows no tricks at all: it climbs, it blends, or it leaves in an echo.
        val turn = (up + best + hits).filter { !smooth || it.style == MixStyle.CLIMB || it.style == MixStyle.BLEND }.sortedByDescending { it.score + liked(it.style, taste) - (if (it.style == MixStyle.CLIMB) 0.15 else 1.1) * lately.take(3).count { s -> s == it.style } }
        val rest = listOfNotNull(echo(a, b)) + fade(a, b); for (p in turn) if (p.style == MixStyle.CLIMB) p.instead = rest[0]
        return turn + rest
    }

    /** Smooth: the songs melt. Club: a move at every change. Wild: whatever gets a reaction. */
    private fun liked(s: MixStyle, t: MixTaste): Double = when (t) {
        MixTaste.SMOOTH -> when (s) { MixStyle.BLEND -> 1.0; MixStyle.CLIMB -> 4.0; MixStyle.TAKEOVER, MixStyle.BRIDGE -> -0.5; MixStyle.MASHUP -> -1.0; else -> -5.0 }
        MixTaste.CLUB -> when (s) { MixStyle.CLIMB -> 4.0; MixStyle.BRAKE -> -1.0; else -> 0.0 }
        MixTaste.WILD -> when (s) { MixStyle.CLIMB -> 3.6; MixStyle.DROP, MixStyle.MASHUP -> 0.8; MixStyle.BRAKE -> 0.6; MixStyle.BLEND -> -2.0; else -> 0.0 }
    }

    /**
     * Climbs: where could the old song begin to hand over, and which big moment of the new one is worth landing on? The way there is
     * 10 to 27 seconds long and is made of what the songs play there anyway, so hardly anything is skipped.
     */
    private fun climbs(a0: SongMap, b0: SongMap, taste: MixTaste, earliest: Double): List<MixPlan> {
        val out = ArrayList<MixPlan>(); val words = when (taste) { MixTaste.SMOOTH -> 0.14; MixTaste.CLUB -> 0.11; MixTaste.WILD -> 0.05 }
        val calm = taste != MixTaste.WILD; val moments = Moments.of(b0).take(12); if (moments.isEmpty()) return out; val clipA = "clip" in a0.flags; val clipB = "clip" in b0.flags
        for (m in moments) {
            val gap0 = ln(lastBeat(a0) / b0.beatLength(m.bar, m.bar + 4)); val a = if (gap0 > 0.36) a0.doubled() else a0; val b = if (gap0 < -0.36) b0.doubled() else b0; val land = if (b === b0) m.bar else m.bar * 2
            if (!sound(b, land, min(land + 4, b.bars.size)) || !b.known(land, land + 5)) continue; val own = generateSequence(land - 1) { it - 1 }.takeWhile { it >= 0 && b.evenBars(it, it + 1) && b.bars[it].err <= 30 && b.bars[it].known }.count()
            val late = b.barTime(land) - b.start
            // Only a piece of a song: there has to be enough of it left to enjoy.
            if (clipB && b.end - b.barTime(land) < 13) continue
            for (n in intArrayOf(4, 8, 16)) {
                if (land + n.coerceAtMost(4) + 4 > b.bars.size) continue
                val lead = when { own >= n -> n; own >= n * 5 / 8 -> own; else -> 0 }; val skipped = b.barTime(land - lead); val why0 = LinkedHashMap<String, Double>()
                why0["moment"] = 1.0 * m.size; why0["own way up"] = if (lead == n) 0.5 else if (lead > 0) 0.3 else 0.0
                if (!clipB) { why0["skipped words"] = -words * b.sung(0.0, skipped - 0.1) ; why0["skipped"] = -0.03 * (skipped - b.start).coerceAtLeast(0.0); why0["far in"] = -0.03 * (late - 45).coerceAtLeast(0.0); if (b.sung(0.0, skipped - 0.1) > 20 || late > 0.4 * (b.end - b.start)) continue }
                for (loop in intArrayOf(0, 4, 8)) for (own in (if (loop == 0) intArrayOf(0) else intArrayOf(0, 2, 4, 6, 8))) for (from in (if (clipA) 4..a.bars.size else exits(a).let { (it.first - (if (loop == 0) n else own)).coerceAtLeast(4)..it.last })) {
                    if (own > n * 5 / 8) continue; val gone = if (loop > 0) from + own else from + n; if (gone > a.bars.size || from - 4 < 0 || a.barTime(from) < earliest || a.barTime(gone) > a.end + 0.15) continue; if (!clipA && a.barTime(gone) - a.start < PLAYED * (a.end - a.start)) continue
                    val bedFrom = if (loop > 0) gone - loop else from; val bedTo = gone; if (bedFrom < 0 || !a.evenBars(min(from, bedFrom), bedTo) || !sound(a, bedFrom, bedTo) || !a.known(min(from, bedFrom) - 1, bedTo)) continue
                    val seconds = n * a.meter * (a.beatLength(bedFrom, bedTo) + b.beatLength(land, land + 4)) / 2; if (seconds < (if (calm) 13.0 else 9.5) || seconds > (if (calm) 34 else 28)) continue
                    val gap = ln(a.beatLength(bedFrom, bedTo) / b.beatLength(land, land + 4)); if (abs(gap) > 0.37) continue
                    val why = LinkedHashMap(why0); val t0 = a.barTime(from); val t1 = a.barTime(gone); val drums = beats(a, bedFrom, bedTo); why["beat to build on"] = 0.9 * drums - 0.5
                    // Until here the old voice may sing; after it there is no room left for it, or it isn't in the round.
                    val quiet = if (loop > 0) min(t1, t0 + seconds * 0.56) else t0 + (t1 - t0) * 0.56
                    if (!clipA) { why["unsung"] = -0.55 * min(12.0, a.sung(quiet, a.end)); why["left out"] = -0.018 * (a.end - t1).coerceAtLeast(0.0) } else { why["near the end"] = -0.02 * (a.end - t1); why["sung over"] = -0.06 * (if (loop > 0) 0.0 else a.sung(quiet, t1)) }
                    why["part starts"] = 0.5 * (if (from < a.bars.size) min(1.3, a.bars[from].fresh) else 0.9); why["still loud"] = -0.07 * (a.full - mean(a, bedFrom, bedTo) { it.lufs } - 3).coerceAtLeast(0.0); if (loop > 0) why["round"] = (if (loop >= 8) -0.15 else -0.3) + 0.06 * own + (if (clipA) 0.15 * min(own, 4) else 0.0)
                    val bars = (min(from, bedFrom) until bedTo).map { a.bars[it].lufs }; why["pauses"] = -0.10 * (bars.average() - bars.min() - 3).coerceIn(0.0, 10.0)
                    val fit = if (lead > 0) fit(a, bedFrom, b, land - lead, min(lead, n)) else fit(a, bedFrom, b, land, 4); why["notes"] = 0.5 * fit.coerceIn(-0.4, 1.0); why["speed"] = -4.0 * (abs(gap) - 0.08).coerceAtLeast(0.0) - 3.0 * (-gap - 0.04).coerceAtLeast(0.0) /* building up while slowing down feels tired */; why["length"] = -0.05 * abs(seconds - (if (calm) 23 else 17))
                    why["cut word"] = if (loop > 0 && a.voice.any { it.from < quiet - 0.2 && it.to > quiet + 0.35 }) (if (own >= 2) -0.4 else -1.0) else 0.0
                    out += MixPlan(MixStyle.CLIMB, a, b, gone, land, n, n * a.meter, 1.0, 1.0, 0, 0, why.values.sum(), why).also { it.climb = ClimbPlan(from, loop, land, lead, m, fit >= FITS, own); it.dry = fit < FITS }
                }
            }
        }
        val byLanding = out.groupBy { it.b.barTime(it.entry) }.values.map { l -> l.sortedByDescending { it.score }.distinctBy { p -> p.climb!!.let { it.from * 1000 + p.bars * 10 + min(it.loop, 1) } } }.sortedByDescending { it[0].score }; val top = byLanding.map { it[0] }.take(3)
        // Which place is the best one to meet can only be said by someone who hears both songs there, so several are handed on.
        for ((i, p) in top.withIndex()) p.others = (byLanding[i].drop(1).filter { it.score > p.score - 1.6 }.take(7) + (if (i == 0) byLanding.drop(1).flatMap { it.take(2) }.filter { it.score > p.score - 0.9 }.take(4) else emptyList()))
        return top
    }

    private fun beats(s: SongMap, from: Int, to: Int): Double {
        val full = s.bars.filter { it.known }.map { it.drums }.sorted().let { if (it.isEmpty()) return 0.0 else it[it.size * 17 / 20] }
        return (from until to).count { k -> s.bars.getOrNull(k)?.let { it.drums > max(full - 11, -36.0) } ?: false }.toDouble() / max(1, to - from)
    }

    /** How well the notes of these bars go together: 1 for the same chords, about 0 for strangers, below that they fight. */
    private fun fit(a: SongMap, from: Int, b: SongMap, entry: Int, n: Int): Double {
        val p = DoubleArray(12); val q = DoubleArray(12)
        for (k in 0 until n) for (c in 0 until 12) { p[c] += a.bars[min(from + k, a.bars.size - 1)].chroma[c] / n; q[c] += b.bars[min(entry + k, b.bars.size - 1)].chroma[c] / n }
        val mp = p.average(); val mq = q.average(); var pq = 0.0; var pp = 1e-9; var qq = 1e-9
        for (c in 0 until 12) { pq += (p[c] - mp) * (q[c] - mq); pp += (p[c] - mp) * (p[c] - mp); qq += (q[c] - mq) * (q[c] - mq) }
        return pq / sqrt(pp * qq)
    }

    /** Mashups and takeovers: both need the songs on one beat and the parts of both. */
    private fun moves(a: SongMap, b: SongMap, skip: Double): List<MixPlan> {
        val out = ArrayList<MixPlan>()
        for (n in intArrayOf(8, 4)) for (exit in exits(a)) {
            if (exit - n < 5 || !a.evenBars(exit - n, exit) || !sound(a, exit - n, exit) || !a.known(exit - n - 1, exit)) continue
            val la = a.beatLength(exit - n, exit); val ta = a.barTime(exit - n); val te = a.barTime(exit); val sungA = a.sung(ta, te) / (te - ta)
            for (entry in entries(b, skip)) {
                if (entry + n + 4 > b.bars.size || !b.evenBars(entry, entry + n) || !sound(b, entry, entry + n) || !b.known(entry, entry + n + 4)) continue
                val gap = ln(la / b.beatLength(entry, entry + n)); if (abs(gap) > MEET) continue
                val tb = b.barTime(entry); val td = b.barTime(entry + n); val sungB = b.sung(tb, td) / (td - tb); val why = LinkedHashMap<String, Double>()
                why["unsung"] = -0.55 * min(12.0, a.sung(te, a.end)); why["skipped words"] = if (skip > MOST_SKIPPED_S) 0.0 else -2.0 * b.sung(0.0, tb - 0.1)
                why["left out"] = -0.018 * (a.end - te).coerceAtLeast(0.0) - (if (skip > MOST_SKIPPED_S) 0.0 else 0.035) * (tb - b.start).coerceAtLeast(0.0)
                val fit = fit(a, exit - n, b, entry, n); val clash = fit < FITS; why["notes"] = if (clash) -0.4 else fit; why["speed"] = -7.0 * (abs(gap) - 0.02).coerceAtLeast(0.0)
                why["part starts"] = 0.8 * min(1.3, a.bars[exit - n].fresh); why["lands"] = 0.8 * min(1.3, b.bars[entry + n].fresh)
                val style: MixStyle
                if (sungA > 0.4 && sungB < 0.12 && beats(b, entry, entry + n) > 0.6) {
                    style = MixStyle.MASHUP; why["move"] = 2.6 + sungA + if (n == 8) 0.4 else 0.0
                } else if (sungB > 0.3 && sungA < 0.15 && beats(a, exit - n, exit) > 0.7) {
                    style = MixStyle.TAKEOVER; why["move"] = 2.2 + sungB + if (beats(b, entry, entry + n) < 0.3) 0.6 else 0.0
                    why["drops"] = (if (beats(b, entry + n, entry + n + 2) > 0.5) 0.8 else 0.0) + 0.6 * beats(a, exit - 2, exit)
                } else continue
                out += meeting(style, a, b, exit, entry, n, n, gap, why).also { it.dry = clash }
            }
        }
        return out
    }

    /** For speeds that don't fit. The old song may play to its very end, the new one from its very beginning. */
    private fun bridges(a: SongMap, b: SongMap): List<MixPlan> {
        val out = ArrayList<MixPlan>(); val entry = entries(b).first; if (entry + 5 > b.bars.size || !b.evenBars(entry, entry + 4)) return out
        for (exit in exits(a)) {
            if (exit < 4 || !a.evenBars(exit - 2, exit) || !sound(a, exit - 2, exit) || beats(a, exit - 1, exit) < 1.0) continue
            val gap = ln(a.beatLength(exit - 2, exit) / b.beatLength(entry, entry + 4)); val te = a.barTime(exit); val size = abs(gap); if (size > 0.36) continue
            val why = LinkedHashMap<String, Double>(); why["part ends"] = if (exit >= a.bars.size) 0.9 else 0.9 * min(1.3, a.bars[exit].fresh); why["unsung"] = -0.55 * min(12.0, a.sung(te, a.end))
            why["left out"] = -0.03 * (a.end - te).coerceAtLeast(0.0); why["still loud"] = -0.3 * (a.full - a.bars[exit - 1].lufs - 3).coerceAtLeast(0.0); why["move"] = if (size > MEET) 2.6 else 1.2
            out += MixPlan(MixStyle.BRIDGE, a, b, exit, entry, if (size > 0.27) 8 else 4, 0, 1.0, 1.0, 0, 0, why.values.sum(), why)
        }
        return out.sortedByDescending { it.score }.take(1)
    }

    /** Drops and brakes: nothing is shared, so any two speeds will do. The old song leaves while it is loud, the new one comes in with its beat. */
    private fun drops(a: SongMap, b: SongMap): List<MixPlan> {
        if (!steady(a) || !b.hasBeat) return emptyList()
        val out = ArrayList<MixPlan>()
        for (exit in exits(a)) {
            if (exit < 8 || !a.evenBars(exit - 4, exit) || beats(a, exit - 4, exit) < 0.7) continue
            val te = a.barTime(exit)
            for (entry in entries(b)) {
                val why = LinkedHashMap<String, Double>(); val hit = beats(b, entry, entry + 2)
                why["part ends"] = if (exit >= a.bars.size) 0.9 else 0.9 * min(1.3, a.bars[exit].fresh); why["unsung"] = -0.55 * min(12.0, a.sung(te, a.end))
                why["left out"] = -0.018 * (a.end - te).coerceAtLeast(0.0) - 0.035 * (b.barTime(entry) - b.start).coerceAtLeast(0.0)
                why["skipped words"] = -2.0 * b.sung(0.0, b.barTime(entry) - 0.1); why["hits"] = 1.6 * hit - 0.5
                why["still loud"] = -0.12 * (a.full - a.bars[exit - 1].lufs - 4).coerceAtLeast(0.0); why["enters"] = if (entry == 0) 0.4 else 0.4 * min(1.3, b.bars[entry].fresh)
                val gap = ln(a.beatLength(exit - 4, exit) / b.beatLength(entry, entry + 4))
                if (sound(a, exit - 4, exit)) {
                    val near = abs(gap) <= MEET
                    val w = LinkedHashMap(why); w["move"] = if (near) 1.6 else 1.3
                    out += MixPlan(MixStyle.DROP, a, b, exit, entry, 0, 0, if (near) exp(-gap) else 1.0, 1.0, if (near) 12 else 0, 0, w.values.sum(), w)
                }
                val w = LinkedHashMap(why); w["move"] = if (abs(gap) > MEET) 0.9 else 0.2
                out += MixPlan(MixStyle.BRAKE, a, b, exit, entry, 0, 0, 1.0, 1.0, 0, 0, w.values.sum(), w)
            }
        }
        // The best of each kind.
        return out.groupBy { it.style }.map { (_, l) -> l.maxBy { it.score } }
    }

    private fun meeting(style: MixStyle, a: SongMap, b: SongMap, exit: Int, entry: Int, n: Int, swap: Int, gap: Double, why: Map<String, Double>): MixPlan {
        val meet = if (abs(gap) <= FOLLOW) 0.0 else -gap / 2; val stretchA = exp(meet); val stretchB = exp(gap + meet)
        fun ease(x: Double) = if (abs(x) < 0.002) 0 else a.meter * (abs(x) / 0.005).toInt().coerceIn(2, 16)
        return MixPlan(style, a, b, exit, entry, n, swap * a.meter, stretchA, stretchB, ease(meet).coerceAtMost(a.beatOfBar(exit - n)),
            ease(gap + meet).coerceAtMost(b.beats.size - b.beatOfBar(entry + n) - 2), why.values.sum(), why)
    }

    private fun steady(s: SongMap) = s.hasBeat && s.flags.none { it == "spoken" || it == "beatless" || it == "unsteady" }

    private fun lastBeat(s: SongMap) = s.beatLength(max(0, s.bars.size - 12), s.bars.size)
    private fun firstBeat(s: SongMap) = s.beatLength(0, min(12, s.bars.size))

    /** Bars where the old song may be gone, the end of its last bar included. */
    private fun exits(a: SongMap): IntRange {
        val heard = a.end - a.start
        val first = (0..a.bars.size).first { a.barTime(it) >= a.end - MOST_CUT_S && (a.barTime(it) - a.start) >= PLAYED * heard }
        val last = (a.bars.size downTo first).firstOrNull { a.barTime(it) <= a.end + 0.6 * a.meter * 0.5 } ?: first
        return first..last
    }

    private fun entries(b: SongMap, skip: Double = MOST_SKIPPED_S): IntRange {
        val first = b.bars.indices.firstOrNull { b.barTime(it + 1) > b.start + 0.1 } ?: 0
        val sung = b.voice.firstOrNull()?.from ?: b.end
        val last = b.bars.indices.lastOrNull { (it - first <= 8 || skip > MOST_SKIPPED_S) && b.barTime(it) - b.start <= skip && (skip > MOST_SKIPPED_S || b.barTime(it) <= sung + 0.15) } ?: first
        return first..max(first, last)
    }

    private fun blends(a: SongMap, b: SongMap, loopAllowed: Boolean, parts: Boolean): List<MixPlan> {
        val out = ArrayList<MixPlan>()
        for (n in intArrayOf(16, 8, 4)) for (exit in exits(a)) {
            if (!a.evenBars(exit - n, exit) || exit - n < 1 || !sound(a, exit - n, exit) || (parts && !a.known(exit - n - 4, exit))) continue
            for (entry in entries(b)) {
                if (entry + n + 4 > b.bars.size || !b.evenBars(entry, entry + n) || !sound(b, entry, entry + n) || (parts && !b.known(entry, entry + n + 4))) continue
                blend(a, b, exit, entry, n, loopAllowed, parts)?.let { out += it }
            }
        }
        return out
    }

    /** The beat can be trusted in these bars. */
    private fun sound(s: SongMap, from: Int, to: Int): Boolean {
        val r = s.bars.subList(from, min(to, s.bars.size))
        return r.isNotEmpty() && r.count { it.err <= 22.0 } >= r.size * 0.8 && r.sumOf { it.sure } / r.size >= 0.4
    }

    private fun mean(s: SongMap, from: Int, to: Int, f: (Bar) -> Double): Double {
        val x = from.coerceIn(0, s.bars.size - 1); val y = to.coerceIn(x + 1, s.bars.size); var v = 0.0
        for (i in x until y) v += f(s.bars[i]); return v / (y - x)
    }

    private fun power(dB: Double) = exp(dB * 0.2302585)

    private fun blend(a: SongMap, b: SongMap, exit: Int, entry: Int, n: Int, loopAllowed: Boolean, parts: Boolean): MixPlan? {
        val la = a.beatLength(exit - n, exit); val lb = b.beatLength(entry, entry + n); val gap = ln(la / lb)
        if (abs(gap) > MEET) return null
        val ta = a.barTime(exit - n); val te = a.barTime(exit); val tb = b.barTime(entry); val td = b.barTime(entry + n); val len = te - ta
        val why = LinkedHashMap<String, Double>()

        // A new part of the music begins where the mix begins, and above all where it ends.
        fun fresh(s: SongMap, i: Int, atEnd: Double) = if (i >= s.bars.size) atEnd else min(1.3, s.bars[i].fresh)
        why["part ends"] = 1.1 * fresh(a, exit, 0.9)
        why["part starts"] = 0.5 * fresh(a, exit - n, 0.0)
        why["lands"] = 1.5 * fresh(b, entry + n, 0.0)
        why["enters"] = if (entry == 0 || b.barTime(entry) - b.start < 2.5) 0.45 else 0.3 * fresh(b, entry, 0.0)

        // Voices. Two at once is the worst thing a mix can do; half a word is the second worst.
        var both = 0.0
        for (x in a.voice) for (y in b.voice) {
            val f = max((x.from - ta) / len, (y.from - tb) / (td - tb)); val t = min((x.to - ta) / len, (y.to - tb) / (td - tb))
            if (t > 0 && f < 1) both += (min(t, 1.0) - max(f, 0.0)).coerceAtLeast(0.0) * len
        }
        why["two voices"] = (if (parts) -0.5 else -2.2) * both
        why["unsung"] = -0.55 * min(12.0, a.sung(te, a.end))
        val late = a.sung(te - len / 3, te) / (len / 3)
        why["sung into the fade"] = -1.3 * late
        val early = b.sung(tb, tb + len / 2) / (len / 2)
        why["sung too quietly"] = (if (parts) -0.3 else -1.6) * early
        why["cut word"] = if (a.voice.any { it.from < te - 0.12 && it.to > te + 0.12 }) -1.0 else 0.0
        why["skipped words"] = -2.0 * b.sung(0.0, tb - 0.1)

        // How much music is left out.
        why["left out"] = -0.018 * (a.end - te).coerceAtLeast(0.0) - 0.035 * (tb - b.start).coerceAtLeast(0.0)

        // Energy: no hole in the middle, no wall at the end.
        val before = mean(a, exit - n - 4, exit - n) { it.lufs }; val after = mean(b, entry + n, entry + n + 4) { it.lufs }
        why["jump"] = -0.09 * (abs(after - before) - 5.0).coerceAtLeast(0.0)
        var hole = 0.0
        for (k in 0 until n) {
            val u = (k + 0.5) / n; val ga = if (u < 0.5) 0.0 else -14.0 * (u - 0.5) * 2; val gb = if (u < 0.5) -14.0 * (0.5 - u) * 2 else 0.0
            val p = power(a.bars[min(exit - n + k, a.bars.size - 1)].lufs + ga) + power(b.bars[entry + k].lufs + gb)
            val line = before + (after - before) * u
            hole = max(hole, line - 4.3429448 * ln(p))
        }
        why["hole"] = -0.22 * (hole - 4.0).coerceAtLeast(0.0)

        // Do the notes fit?
        why["notes"] = (fit(a, exit - n, b, entry, n) - 0.35).coerceIn(-1.5, 0.6) * 1.5

        why["length"] = when (n) { 16 -> if (len <= 24) 0.55 else -0.4; 8 -> 0.75; else -> 0.15 }
        why["speed"] = -7.0 * (abs(gap) - 0.01).coerceAtLeast(0.0)

        // The bass changes hands in the middle, or earlier where the old song has lost its own.
        val meter = a.meter; var swap = n / 2
        for (k in n / 4..(n * 3) / 4) {
            val av = a.bars[min(exit - n + k, a.bars.size - 1)]; val bv = b.bars[entry + k]; val bp = b.bars[max(entry, entry + k - 1)]
            if (bv.bass - bp.bass > 9 && bv.bass > -26) { swap = k; break }
            if (k < n / 2 && av.bass < -34 && bv.bass > -28) { swap = k; break }
        }
        // A new song that starts without a bass leaves the floor to the old one almost to the end.
        if ((entry + swap until entry + n).all { b.bars[it].bass < -32 } && a.bars[min(exit, a.bars.size) - 2].bass > -30) swap = n - max(1, n / 8)

        // Who bends: below 3 % only the new song does, above that they meet half way.
        val meet = if (abs(gap) <= FOLLOW) 0.0 else -gap / 2
        val stretchA = exp(meet); val stretchB = exp(gap + meet)
        fun ease(x: Double) = if (abs(x) < 0.002) 0 else meter * (abs(x) / 0.005).toInt().coerceIn(2, 16)
        val roll = loopAllowed && n <= 8 && late < 0.05 && a.bars[min(exit, a.bars.size) - 1].let { it.drums > -24 && it.lufs > a.full - 4 } &&
            a.bars[min(exit, a.bars.size) - 2].let { it.drums > -24 } && mean(b, entry + n, entry + n + 2) { it.drums } > -24 && fresh(b, entry + n, 0.0) > 0.7
        return MixPlan(
            if (roll) MixStyle.LOOP else MixStyle.BLEND, a, b, exit, entry, n, swap * meter, stretchA, stretchB,
            ease(meet).coerceAtMost(a.beatOfBar(exit - n)), ease(gap + meet).coerceAtMost(b.beats.size - b.beatOfBar(entry + n) - 2), why.values.sum(), why,
        )
    }

    /** Leaves at the end of a part, in an echo; the new song starts right there. */
    private fun echo(a: SongMap, b: SongMap): MixPlan? {
        if (!steady(a) || !b.hasBeat) return null
        val entry = entries(b).first
        val best = exits(a).filter { it >= 2 && a.evenBars(it - 2, it) }.map { x ->
            val t = a.barTime(x); val why = LinkedHashMap<String, Double>()
            why["part ends"] = if (x >= a.bars.size) 0.9 else 1.1 * min(1.3, a.bars[x].fresh)
            why["unsung"] = -0.6 * min(12.0, a.sung(t, a.end)); why["left out"] = -0.018 * (a.end - t).coerceAtLeast(0.0)
            why["cut word"] = if (a.voice.any { it.from < t - 0.12 && it.to > t + 0.12 }) -1.2 else 0.0
            why["already quiet"] = -0.12 * (a.full - a.bars[min(x, a.bars.size) - 1].lufs - 4).coerceAtLeast(0.0)
            x to why
        }.maxByOrNull { it.second.values.sum() } ?: return null
        return MixPlan(MixStyle.ECHO, a, b, best.first, entry, 0, 0, 1.0, 1.0, 0, 0, best.second.values.sum() - 0.5, best.second)
    }

    /** Ends where the old song ends: the silence is trimmed and both are heard for a few seconds. */
    private fun fade(a: SongMap, b: SongMap): MixPlan {
        val calm = 6.0; val last = a.voice.lastOrNull()?.to ?: 0.0
        val seconds = min(calm, max(2.0, a.end - last)).coerceAtMost((a.end - a.start) / 4).coerceAtMost((b.end - b.start) / 4)
        return MixPlan(MixStyle.FADE, a, b, 0, 0, 0, 0, 1.0, 1.0, 0, 0, 0.0, mapOf("fade" to 0.0)).apply {
            fadeSeconds = seconds; fadeFromA = a.end - seconds; fadeFromB = max(0.0, b.start - 0.02)
        }
    }
}
