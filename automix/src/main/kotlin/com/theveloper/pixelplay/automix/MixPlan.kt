package com.theveloper.pixelplay.automix

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min

enum class MixStyle {
    /** Both songs on one beat: the old one thins out, the bass changes hands in the middle. */
    BLEND,
    /** Like [BLEND], and the old song's last bars repeat in shorter and shorter pieces. */
    LOOP,
    /** The old song leaves in an echo, the new one starts on its "one". For songs whose speeds don't fit. */
    ECHO,
    /** A soft fade, for music without a steady beat. */
    FADE,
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
}

object MixPlanner {
    /** Nothing of the old song may be cut before this much of it was heard: it counts as played then. */
    const val PLAYED = 0.85
    const val MOST_CUT_S = 45.0
    const val MOST_SKIPPED_S = 16.0
    /** Up to this tempo gap only the new song adapts; up to [MEET] both do. */
    const val FOLLOW = 0.03
    const val MEET = 0.085
    /** Below this a beat-matched plan isn't worth it. */
    const val GOOD = 0.9

    /** The ways to try, best first. Always at least one: a fade works for every pair. */
    fun plans(a: SongMap, b: SongMap, loopAllowed: Boolean = true, parts: Boolean = false): List<MixPlan> {
        val out = ArrayList<MixPlan>()
        if (steady(a) && steady(b) && a.meter == b.meter) {
            out += blends(a, b, loopAllowed, parts)
            val ratio = ln(lastBeat(a) / firstBeat(b))
            if (ratio > 0.45) out += blends(a.doubled(), b, loopAllowed, parts)
            if (ratio < -0.45) out += blends(a, b.doubled(), loopAllowed, parts)
        }
        val best = out.filter { it.score >= GOOD }.sortedByDescending { it.score }.distinctBy { it.exit * 1000 + it.entry }.take(3)
        return best + listOfNotNull(echo(a, b)) + fade(a, b)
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

    private fun entries(b: SongMap): IntRange {
        val first = b.bars.indices.firstOrNull { b.barTime(it + 1) > b.start + 0.1 } ?: 0
        val sung = b.voice.firstOrNull()?.from ?: b.end
        val last = b.bars.indices.lastOrNull { it - first <= 8 && b.barTime(it) - b.start <= MOST_SKIPPED_S && b.barTime(it) <= sung + 0.15 } ?: first
        return first..max(first, last)
    }

    private fun blends(a: SongMap, b: SongMap, loopAllowed: Boolean, parts: Boolean): List<MixPlan> {
        val out = ArrayList<MixPlan>()
        for (n in intArrayOf(16, 8, 4)) for (exit in exits(a)) {
            if (!a.evenBars(exit - n, exit) || exit - n < 1 || !sound(a, exit - n, exit)) continue
            for (entry in entries(b)) {
                if (entry + n + 4 > b.bars.size || !b.evenBars(entry, entry + n) || !sound(b, entry, entry + n)) continue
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
        var fit = 0.0; var w = 1e-9
        for (k in 0 until n) {
            val p = a.bars[min(exit - n + k, a.bars.size - 1)]; val q = b.bars[entry + k]
            val g = min(tone(p) - a.full, tone(q) - b.full); val weight = exp((g + 6) / 9).coerceAtMost(1.0)
            var dot = 0.0; for (c in 0 until 12) dot += p.chroma[c] * q.chroma[c]
            fit += weight * dot; w += weight
        }
        fit /= w; val heard = (w / n).coerceAtMost(1.0)
        why["notes"] = heard * ((fit - 0.72) * 5.0).coerceIn(-2.0, 0.9)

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

    private fun tone(b: Bar) = 4.3429448 * ln(power(b.bass) + power(b.other) + 1e-9)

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
