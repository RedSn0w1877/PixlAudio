package com.theveloper.pixelplay.automix

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.math.tanh

/** What an effect is for. */
enum class Job {
    /** Builds tension until something happens. */
    LIFT,
    /** Gives an instrument another character for a while. */
    COLOUR,
    /** How something goes: it ends, and its tail stays behind. */
    LEAVE,
    /** How something comes: strange at first, itself at the end. */
    ARRIVE,
    /** Something new around the moment itself. */
    HIT,
}

/** The machines. Every effect of the [Rack] is one of them with its own settings. */
enum class Machine { SWEEP, PHASE, FLANGE, TUNE, TALK, GATE, PUMP, PAN, CRUSH, DRIVE, RING, WOW, WIDE, ROLL, WASH, REPEAT, ECHO, ROOM, STOP, SPIN, FREEZE, BACK, SWELL, GHOST, WIND, SYNTH, SNARES, BOOM, CRASH, FALL, SUCK, STAB, CLOUD }

/** One effect. [wild] is 0 for calm and 1 for a stunt. */
class Effect(val id: Int, val machine: Machine, val job: Job, val name: String, val wild: Double, vararg val p: Double) { override fun toString() = name }

/**
 * Plays an [Effect] on a [Bus]. Before the scene begins nothing changes. A LIFT or COLOUR leaves the sound changed at the end of its
 * scene; an ARRIVE ends in the untouched sound; a LEAVE takes what ends at the scene's end and adds its tail after it; a HIT only adds.
 */
internal object Fx {
    private const val BLOCK = 32
    /** Drum patterns in sixteenths of a bar: how loud each step stays. */
    val GATES = listOf("x.x.x.x.x.x.x.x.", "xx.xxx.xxx.xxx.x", "x..x..x.x..x..x.", "xxx.xxx.xxx.xxx.", "x.xxx.xxx.xxx.xx", "xxxx..xxxxxx..xx", "x.x.xx.xx.x.xx.x", "x...x...x...x...", "xx..xx..xx..xx..", "x.xx.xx.x.xx.xx.", "..xx..xx..xx..xx", "xxxxxx..xx..x.x.")
    /** How a loop gets shorter, in beats. The first piece is the music itself. */
    val ROLLS = listOf(
        doubleArrayOf(4.0, 4.0, 2.0, 2.0, 1.0, 1.0, .5, .5, .25, .25, .25, .25), doubleArrayOf(2.0, 2.0, 1.0, 1.0, .5, .5, .25, .25, .25, .25), doubleArrayOf(1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0, 1.0),
        doubleArrayOf(.5, .5, .5, .5, .5, .5, .5, .5, .5, .5, .5, .5, .25, .25, .25, .25), doubleArrayOf(1.0, 1.0, .5, .5, .25, .25, .25, .25), doubleArrayOf(.75, .75, .5, .75, .75, .5, .75, .75, .5, .75, .75, .5),
        doubleArrayOf(2.0, 2.0, 2.0, 2.0), doubleArrayOf(1.0, 1.0, 1.0, 1.0, .5, .5, .5, .5, .25, .25, .25, .25, .125, .125, .125, .125, .125, .125, .125, .125),
        doubleArrayOf(2 / 3.0, 2 / 3.0, 2 / 3.0, 2 / 3.0, 2 / 3.0, 2 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0, 1 / 3.0),
        doubleArrayOf(1.5, 1.5, 1.0, 1.5, 1.5, 1.0), doubleArrayOf(4.0, 4.0, 4.0, 4.0), doubleArrayOf(.25, .25, .25, .25, .25, .25, .25, .25, .25, .25, .25, .25, .25, .25, .25, .25),
    )
    private val VOWELS = arrayOf(doubleArrayOf(800.0, 1150.0, 2900.0), doubleArrayOf(420.0, 1800.0, 2600.0), doubleArrayOf(300.0, 2300.0, 3000.0), doubleArrayOf(450.0, 800.0, 2830.0), doubleArrayOf(325.0, 700.0, 2700.0))
    private val WORDS = listOf(intArrayOf(4, 0), intArrayOf(3, 2), intArrayOf(0, 1, 2), intArrayOf(4, 3, 0, 1), intArrayOf(2, 4), intArrayOf(0, 3, 4))
    /** How far the pieces of a cloud are moved, in semitones. */
    val CLOUDS = listOf(doubleArrayOf(0.0), doubleArrayOf(0.0, 12.0), doubleArrayOf(12.0, 7.0, 0.0), doubleArrayOf(0.0, -12.0), doubleArrayOf(12.0, 24.0))
    /** Where a drum roll gets twice as fast, and how fast it starts (beats between two hits). */
    val DRUMROLLS = listOf(doubleArrayOf(1.0, .5, .75, .9), doubleArrayOf(.5, .5, .8, 2.0), doubleArrayOf(1.0, .5, .8, 2.0), doubleArrayOf(2.0, .25, .5, .75), doubleArrayOf(.5, .6, 2.0, 2.0), doubleArrayOf(1.0, .25, .5, .75))

    /** The sound between [Scene.from] and [Scene.to] goes through [feed]; [set] is told every 32 samples how far it is (0 to 1) and on which beat of the scene. */
    private inline fun through(b: Bus, s: Scene, home: Boolean, set: (Double, Double) -> Unit, feed: (Float, Float) -> Unit, left: () -> Float, right: () -> Float) {
        val a = max(0, s.from); val z = min(b.size, s.to); val n = (s.to - s.from).toDouble(); val x0 = s.beat(s.from); val ramp = s.rate * 0.012
        for (i in a until z) {
            val u = (i - s.from) / n; if ((i - s.from) % BLOCK == 0 || i == a) set(u, s.beat(i) - x0)
            val x = b.l[i]; val y = b.r[i]; feed(x, y); var w = min(1.0, (i - s.from) / ramp); if (home) w = min(w, (s.to - i) / (ramp * 4)); val g = w.toFloat()
            b.l[i] = x + (left() - x) * g; b.r[i] = y + (right() - y) * g
        }
    }

    private fun glide(a: Double, b: Double, u: Double, curve: Double) = a * (b / a).pow(u.coerceIn(0.0, 1.0).pow(curve))
    private fun line(a: Double, b: Double, u: Double) = a + (b - a) * u
    private fun soft(u: Double) = 0.5 - 0.5 * cos(PI * u.coerceIn(0.0, 1.0))
    private fun root(s: Scene, octave: Int) = 440.0 * 2.0.pow((s.note - 9) / 12.0 + octave - 4)

    /** Each machine is a function of its own: one giant function would never be made fast by the runtime, on a phone or a PC. */
    fun play(e: Effect, b: Bus, s: Scene) {
        if (s.to - s.from < s.rate / 50) return; val p = e.p
        when (e.machine) {
            Machine.SWEEP -> sweepFx(e, b, s)
            Machine.PHASE -> phaseFx(e, b, s)
            Machine.FLANGE -> flangeFx(e, b, s)
            Machine.TUNE -> tuneFx(e, b, s)
            Machine.TALK -> talkFx(e, b, s)
            Machine.GATE -> gateFx(e, b, s)
            Machine.PUMP -> pumpFx(e, b, s)
            Machine.PAN -> panFx(e, b, s)
            Machine.CRUSH -> crushFx(e, b, s)
            Machine.DRIVE -> driveFx(e, b, s)
            Machine.RING -> ringFx(e, b, s)
            Machine.WOW -> wowFx(e, b, s)
            Machine.WIDE -> wideFx(e, b, s)
            // pattern, semitones per piece, from the end (1: the pattern ends where the scene ends)
            Machine.ROLL -> roll(b, s, ROLLS[p[0].toInt()], p[1], p[2])
            Machine.WASH -> washFx(e, b, s)
            Machine.REPEAT -> repeatFx(e, b, s)
            // beats, how much stays each time, tone (0 bright 1 dark 2 thin 3 dub), from side to side, semitones per repeat, how many beats are thrown
            Machine.ECHO -> echo(b, s, p)
            Machine.ROOM -> roomFx(e, b, s)
            Machine.STOP -> stopFx(e, b, s)
            Machine.SPIN -> spinFx(e, b, s)
            Machine.FREEZE -> freezeFx(e, b, s)
            Machine.BACK -> backFx(e, b, s)
            Machine.SWELL -> swellFx(e, b, s)
            Machine.GHOST -> ghostFx(e, b, s)
            Machine.WIND -> windFx(e, b, s)
            Machine.SYNTH -> synthFx(e, b, s)
            Machine.SNARES -> snaresFx(e, b, s)
            Machine.BOOM -> boomFx(e, b, s)
            Machine.CRASH -> crashFx(e, b, s)
            Machine.FALL -> fallFx(e, b, s)
            Machine.SUCK -> suckFx(e, b, s)
            Machine.STAB -> stabFx(e, b, s)
            Machine.CLOUD -> cloudFx(e, b, s)
        }
    }

    /** kind (0 lows go, 1 highs go, 2 only the middle, 3 a hole), from Hz, to Hz, curve, edge, wobble in beats, wobble in octaves */
    private fun sweepFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val f = Filter(rate); val g = Filter(rate); val kind = p[0].toInt(); var ol = 0f; var or = 0f
        through(b, s, home, { u, x -> val hz = glide(p[1], p[2], u, p[3]) * (if (p[5] > 0) 2.0.pow(p[6] * sin(2 * PI * x / p[5])) else 1.0); f.set(hz, if (kind == 2) p[4] * 0.8 else 0.55); g.set(if (kind == 2) hz * 1.5 else hz, p[4]) }, { x, y ->
            f.feed(x, y)
            when (kind) { 0 -> { g.feed(f.highL, f.highR); ol = g.highL; or = g.highR }; 1 -> { g.feed(f.lowL, f.lowR); ol = g.lowL; or = g.lowR }
                2 -> { ol = f.bandL * 1.5f; or = f.bandR * 1.5f }; else -> { g.feed(x, y); ol = x - g.bandL * 1.6f; or = y - g.bandR * 1.6f } }
        }, { ol }, { or })
    }

    /** steps, beats per turn, feedback, low Hz, high Hz, gets faster */
    private fun phaseFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val n = p[0].toInt(); val z = FloatArray(n * 2); var c = 0f; var fl = 0f; var fr = 0f; var turn = 0.0; var was = 0.0; var ol = 0f; var or = 0f
        through(b, s, home, { u, x -> turn += (x - was) / p[1] * (1 + p[5] * 3 * u * u); was = x; val hz = glide(p[3], p[4], 0.5 - 0.5 * cos(2 * PI * turn), 1.0); val t = tan(PI * hz / rate); c = ((t - 1) / (t + 1)).toFloat() }, { x, y ->
            var q = x + fl * p[2].toFloat(); for (k in 0 until n) { val o = c * q + z[k]; z[k] = q - c * o; q = o }; fl = tanh(q); ol = (x + q) * 0.72f
            q = y + fr * p[2].toFloat(); for (k in n until n * 2) { val o = c * q + z[k]; z[k] = q - c * o; q = o }; fr = tanh(q); or = (y + q) * 0.72f
        }, { ol }, { or })
    }

    /** shortest ms, longest ms, beats per turn (0: one way), feedback, up (1) or down (0) */
    private fun flangeFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val t = Tape(0.06, rate); var d = 10.0; var step = 0.0; var fl = 0f; var fr = 0f; var ol = 0f; var or = 0f
        through(b, s, home, { u, x -> val w = if (p[2] > 0) 0.5 - 0.5 * cos(2 * PI * x / p[2]) else if (p[4] > 0) 1 - u else u; val want = glide(p[0], p[1], w, 1.0) * rate / 1000; if (step == 0.0) d = want; step = (want - d) / BLOCK }, { x, y ->
            d += step; t.write(x + fl, y + fr); t.read(d); fl = tanh(t.outL * p[3].toFloat()); fr = tanh(t.outR * p[3].toFloat()); ol = (x + t.outL) * 0.68f; or = (y + t.outR) * 0.68f
        }, { ol }, { or })
    }

    /** semitones at the start, at the end, feedback, how much of it, stepwise */
    private fun tuneFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val t = Tape(0.06, rate); var d = 100.0; var ol = 0f; var or = 0f; var fl = 0f; var fr = 0f; var m = 0f
        through(b, s, home, { u, _ -> var n = line(p[0], p[1], u); if (p[4] > 0) n = floor(n / p[4]) * p[4]; d = rate / (root(s, 3) * semis(n)); m = (p[3] * soft(u * 2)).toFloat() }, { x, y ->
            t.write(x * 0.5f + fl, y * 0.5f + fr); t.read(d); fl = tanh(t.outL * p[2].toFloat()); fr = tanh(t.outR * p[2].toFloat()); ol = x * (1 - m) + t.outL * m * 1.3f; or = y * (1 - m) + t.outR * m * 1.3f
        }, { ol }, { or })
    }

    /** word, beats per vowel, sharpness, how much */
    private fun talkFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val word = WORDS[p[0].toInt()]; val f = Array(3) { Filter(rate) }; val m = p[3].toFloat(); var ol = 0f; var or = 0f
        through(b, s, home, { _, x -> val k = floor(x / p[1]).toInt(); val w = soft(((x / p[1] - k) - 0.45) / 0.55); val v = VOWELS[word[k.mod(word.size)]]; val q = VOWELS[word[(k + 1).mod(word.size)]]; for (j in 0..2) f[j].set(glide(v[j], q[j], w, 1.0), p[2] * (1 + j * 0.4)) }, { x, y ->
            ol = 0f; or = 0f; for (j in 0..2) { f[j].feed(x, y); val g = if (j == 0) 0.9f else if (j == 1) 0.7f else 0.35f; ol += f[j].bandL * g; or += f[j].bandR * g }; ol = x * (1 - m) + ol * m * 1.4f; or = y * (1 - m) + or * m * 1.4f
        }, { ol }, { or })
    }

    /** pattern, depth, gets faster (times), softness */
    private fun gateFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val g = GATES[p[0].toInt()]; var now = 1f; val k = (1 - exp(-1.0 / (rate * (0.0015 + 0.012 * p[3])))).toFloat(); var want = 1f
        through(b, s, home, { u, x -> val fast = if (p[2] > 1) (if (u > 0.75) p[2] else if (u > 0.5) max(1.0, p[2] / 2) else 1.0) else 1.0; val on = g[(floor(x * 4 * fast).toInt()).mod(16)] == 'x'
            val d = if (e.job == Job.ARRIVE) p[1] * (1 - u) else p[1] * min(1.0, u * 4 + 0.35); want = if (on) 1f else (1 - d).toFloat() }, { _, _ -> now += (want - now) * k }, { 0f }, { 0f }, b, s, { now })
    }

    /** beats per pump, depth, curve, gets faster */
    private fun pumpFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val home = e.job == Job.ARRIVE
        var g = 1f; var step = 0f; var first = true
        through(b, s, home, { u, x -> val per = if (p[3] > 1 && u > 0.5) p[0] / p[3] else p[0]; val ph = ((x + BLOCK.toDouble() / s.length(s.from)) / per).mod(1.0); val d = if (home) p[1] * (1 - u) else p[1] * min(1.0, u * 3 + 0.3); val want = (1 - d * (1 - ph).pow(p[2])).toFloat(); if (first) { g = want; first = false }; step = (want - g) / BLOCK }, { _, _ -> g += step }, { 0f }, { 0f }, b, s, { g })
    }

    /** beats per turn, width, gets faster */
    private fun panFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val home = e.job == Job.ARRIVE
        var a = 1f; var c = 1f; var sa = 0f; var sc = 0f; var ol = 0f; var or = 0f; var turn = 0.0; var was = 0.0
        through(b, s, home, { u, x -> turn += (x - was) / p[0] * (1 + p[2] * 3 * u * u); was = x; val w = p[1] * min(1.0, u * 6) * (if (home) 1 - u else 1.0) * sin(2 * PI * turn); sa = ((sqrt(1 - w) - a) / BLOCK).toFloat(); sc = ((sqrt(1 + w) - c) / BLOCK).toFloat() }, { x, y -> a += sa; c += sc; ol = x * a + y * (1 - a) * 0.3f; or = y * c + x * (1 - c) * 0.3f }, { ol }, { or })
    }

    /** bits from, to, samples held from, to */
    private fun crushFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val home = e.job == Job.ARRIVE
        var q = 1f; var hold = 1.0; var c = 0.0; var hl = 0f; var hr = 0f
        through(b, s, home, { u, _ -> q = 2.0.pow(line(p[0], p[1], u) - 1).toFloat(); hold = glide(p[2], p[3], u, 1.0) }, { x, y -> c += 1.0; if (c >= hold) { c -= hold; hl = round(x * q) / q; hr = round(y * q) / q } }, { hl }, { hr })
    }

    /** how hard at the start, at the end, how dark */
    private fun driveFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val f = Filter(rate); f.set(p[2], 0.6); var g = 1f; var o = 1f
        through(b, s, home, { u, _ -> g = glide(p[0], p[1], u, 1.0).toFloat(); o = (1.0 / tanh(0.28 * g.toDouble()) * 0.28).toFloat() }, { x, y -> f.feed(tanh(x * g) * o, tanh(y * g) * o) }, { f.lowL }, { f.lowR })
    }

    /** semitones over the key at the start, at the end, how much */
    private fun ringFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        var ph = 0.0; var d = 0.0; var m = 0f; var ol = 0f; var or = 0f
        through(b, s, home, { u, _ -> d = 2 * PI * root(s, 3) * semis(line(p[0], p[1], u)) / rate; m = (p[2] * (if (home) 1 - u else soft(u * 2))).toFloat() }, { x, y -> ph += d; if (ph > 2 * PI) ph -= 2 * PI; val w = sin(ph).toFloat() * 1.4f; ol = x * (1 - m) + x * w * m; or = y * (1 - m) + y * w * m }, { ol }, { or })
    }

    /** depth in ms, turns a second, unsteadiness, a second voice beside it */
    private fun wowFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val t = Tape(0.08, rate); var d = 1.0; var step = 0.0; var ol = 0f; var or = 0f; val m = p[3].toFloat(); var d2 = 1.0; var step2 = 0.0
        through(b, s, home, { u, _ -> val sec = u * (s.to - s.from) / rate; val k = soft(u * 3) * (if (home) soft((1 - u) * 1.5) else 1.0) * p[0] * rate / 1000; val w = 0.5 - 0.5 * cos(2 * PI * p[1] * sec) + p[2] * (0.5 - 0.5 * cos(2 * PI * p[1] * 0.37 * sec)) + p[2] * 0.3 * sin(2 * PI * p[1] * 5.3 * sec) + p[2] * 0.3
            step = (1 + k * w - d) / BLOCK; step2 = (1 + k * (0.5 + 0.5 * cos(2 * PI * p[1] * 1.1 * sec)) - d2) / BLOCK }, { x, y -> d += step; d2 += step2; t.write(x, y); t.read(d); ol = t.outL; or = t.outR; if (m > 0) { t.read(d2); ol = ol * (1 - m * .4f) + t.outR * m * .7f; or = or * (1 - m * .4f) + t.outL * m * .7f } }, { ol }, { or })
    }

    /** width at the start, at the end (0 is mono, 1 as it was, 2 very wide) */
    private fun wideFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val t = Tape(0.03, rate); var g = 1f; var k = 0f; var ol = 0f; var or = 0f
        through(b, s, home, { u, _ -> val w = line(p[0], p[1], u); g = w.toFloat(); k = max(0.0, w - 1).toFloat() * 0.5f }, { x, y -> t.write(x, y); t.read(0.013 * rate); val m = (x + y) * 0.5f; val d = (x - y) * 0.5f * g + (t.outL + t.outR) * 0.5f * k; ol = m + d; or = m - d }, { ol }, { or })
    }

    /** size, tone Hz, how much at the end, an octave above */
    private fun washFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val room = Room(rate, p[0], p[1] * 0.8); val f = Filter(rate); f.set(p[1], 0.6); val up = Octave(rate); var w = 0f; var d = 1f; var ol = 0f; var or = 0f; val sh = p[3].toFloat()
        through(b, s, home, { u, _ -> val k = p[2] * (if (home) 1 - u else soft(u)); w = (k * 1.1).toFloat(); d = (1 - 0.75 * k).toFloat() }, { x, y -> f.feed(x, y); val m = (f.lowL + f.lowR); val o = if (sh > 0) up.feed(m) * sh else 0f; room.feed(f.lowL + o * 0.5f, f.lowR + o * 0.5f); ol = x * d + room.outL * w; or = y * d + room.outR * w }, { ol }, { or })
    }

    /** beats, feedback at the start, at the end, tone Hz, how much, from side to side */
    private fun repeatFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE
        val t = Tape(3.0, rate); val f = Filter(rate); f.set(p[3], 0.6); val c = Filter(rate); c.set(180.0, 0.7); var d = 0.0; var fb = 0f; var w = 0f; var ol = 0f; var or = 0f; val ping = p[5] > 0
        through(b, s, home, { u, _ -> val want = min(2.9 * rate, p[0] * s.length(s.from + (u * (s.to - s.from)).toInt())); d = if (d == 0.0) want else d + (want - d) * 0.02; fb = line(p[1], p[2], u).toFloat(); w = (p[4] * (if (home) 1 - u else soft(u * 1.6))).toFloat() }, { x, y ->
            t.read(d); f.feed(t.outL, t.outR); c.feed(f.lowL, f.lowR); val a = tanh(c.highL); val q = tanh(c.highR); if (ping) t.write(x + y * 0.3f + q * fb, a * fb) else t.write(x + a * fb, y + q * fb); ol = x + a * w; or = y + q * w
        }, { ol }, { or })
    }

    /** size, tone Hz, an octave above, beats thrown, pumping */
    private fun roomFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val room = Room(rate, p[0], p[1] * 0.8); val f = Filter(rate); f.set(p[1], 0.6); val c = Filter(rate); c.set(220.0, 0.7); val up = Octave(rate); val send = (p[3] * s.length(s.to - 1)).toInt(); val a = max(0, s.to - send); val end = b.size; val sh = p[2].toFloat(); val beat = s.length(s.to - 1)
        for (i in a until end) { val w = if (i < s.to) sin(PI / 2 * (i - a) / send).toFloat() else 0f; f.feed(b.l[i] * w, b.r[i] * w); c.feed(f.lowL, f.lowR); val m = c.highL + c.highR; val o = if (sh > 0) up.feed(m) * sh * 0.5f else 0f; room.feed(c.highL + o, c.highR + o)
            val q = (if (i < s.to) w * 0.5f else 1f) * (if (p[4] > 0 && i >= s.to) (1 - p[4] * (1 - ((i - s.to).toDouble() / beat).mod(1.0)).pow(1.6)).toFloat() else 1f); b.l[i] += room.outL * q; b.r[i] += room.outR * q }
    }

    /** beats until it stands still, curve, sinks into the dark */
    private fun stopFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val n = min((p[0] * s.length(s.to - 1)).toInt(), s.to - s.from); val a = s.to - n; val sl = b.l.copyOfRange(a, s.to); val sr = b.r.copyOfRange(a, s.to); val f = Filter(rate); val k = p[1]
        for (i in 0 until n) { val u = i.toDouble() / n; if (i % BLOCK == 0) f.set(if (p[2] > 0) 16000 * (1 - u * 0.96) else 16000.0, 0.6); val q = n * (u - u.pow(1 + k) / (1 + k)); val j = q.toInt().coerceIn(0, n - 2); val w = (q - j).toFloat(); val g = min(1.0, (1 - u) / 0.12).toFloat(); f.feed(sl[j] * (1 - w) + sl[j + 1] * w, sr[j] * (1 - w) + sr[j + 1] * w); val m = min(1f, i / 300f); b.l[a + i] = (f.lowL * m + sl[i] * (1 - m)) * g; b.r[a + i] = (f.lowR * m + sr[i] * (1 - m)) * g }
    }

    /** beats, how fast the hand pulls it back, curve */
    private fun spinFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val n = min((p[0] * s.length(s.to - 1)).toInt(), s.to - s.from); val a = s.to - n; val from = max(0, a - (n * p[1]).toInt() - 8); val sl = b.l.copyOfRange(from, a + 2); val sr = b.r.copyOfRange(from, a + 2); val f = Filter(rate); var q = (sl.size - 3).toDouble(); val old = b.l.copyOfRange(a, s.to); val olr = b.r.copyOfRange(a, s.to)
        for (i in 0 until n) { val u = i.toDouble() / n; val v = p[1] * (if (u < 0.15) u / 0.15 * 1.6 else 1.6 * ((1 - u) / 0.85).pow(p[2])); q = max(1.0, q - v); if (i % BLOCK == 0) f.set(3500 + 9000 * min(1.0, v / 2), 0.7); val j = q.toInt(); val w = (q - j).toFloat(); f.feed(sl[j] * (1 - w) + sl[j + 1] * w, sr[j] * (1 - w) + sr[j + 1] * w); val g = min(1.0, (1 - u) / 0.1).toFloat(); val m = min(1f, i / 300f); b.l[a + i] = (f.lowL * m + old[i] * (1 - m)) * g; b.r[a + i] = (f.lowR * m + olr[i] * (1 - m)) * g }
    }

    /** length of the frozen piece in beats, beats until it is gone, tone moves up (1) or down (-1) */
    private fun freezeFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val g = max(rate / 40, (p[0] * s.length(s.to - 1)).toInt()); val a = s.to - g - g / 2; if (a < 0) return; val sl = b.l.copyOfRange(a, s.to); val sr = b.r.copyOfRange(a, s.to); val n = (p[1] * s.length(s.to - 1)).toInt(); val f = Filter(rate); val x = g / 2
        for (i in 0 until min(n, b.size - s.to)) { val u = i.toDouble() / n; if (i % BLOCK == 0) f.set(if (p[2] > 0) 300 * 20.0.pow(u) else if (p[2] < 0) 1600 * 0.08.pow(u) else 6000.0, 0.8); val k = i % g; val w = min(1f, k / x.toFloat()); val j = x + k; val o = if (k < x) sl[min(sl.size - 1, k + g)] * (1 - w) else 0f; val o2 = if (k < x) sr[min(sr.size - 1, k + g)] * (1 - w) else 0f
            val y = if (i < g && k < x) 1f else w; f.feed(sl[min(j, sl.size - 1)] * y + (if (i < g) 0f else o), sr[min(j, sr.size - 1)] * y + (if (i < g) 0f else o2)); val q = ((1 - u).pow(1.4) * min(1.0, i / 200.0)).toFloat(); val hi = p[2] > 0; b.l[s.to + i] += (if (hi) f.highL else f.lowL) * q; b.r[s.to + i] += (if (hi) f.highR else f.lowR) * q }
    }

    /** beats that run backwards, again and again (pieces) */
    private fun backFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p
        val n = min((p[0] * s.length(s.to - 1)).toInt(), s.to - s.from); val m = max(1, p[1].toInt()); val one = n / m
        for (k in 0 until m) { val a = s.to - n + k * one; val sl = b.l.copyOfRange(a, a + one); val sr = b.r.copyOfRange(a, a + one); for (i in 0 until one) { val g = min(1f, min(i, one - 1 - i) / 180f); b.l[a + i] = sl[one - 1 - i] * g; b.r[a + i] = sr[one - 1 - i] * g } }
    }

    /** beats, size, tone Hz: what comes is heard backwards in a room before it is there */
    private fun swellFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val beat = s.length(s.to - 1); val n = (p[0] * beat).toInt(); val m = min(beat, b.size - s.to); if (m < 64) return; val room = Room(rate, p[1]); val f = Filter(rate); f.set(p[2], 0.6); val a = max(0, s.to - n)
        val k = s.to - a; val wl = FloatArray(k); val wr = FloatArray(k); var most = 1e-4f
        for (i in 0 until k + m / 2) { val j = m - 1 - i; val w = if (j in 0 until m) min(1f, min(i, j) / 400f) else 0f; val x = if (j in 0 until m) b.l[s.to + j] * w else 0f; val y = if (j in 0 until m) b.r[s.to + j] * w else 0f; f.feed(x, y); room.feed(f.lowL, f.lowR); val o = i - m / 2; if (o in 0 until k) { wl[k - 1 - o] = room.outL; wr[k - 1 - o] = room.outR } }
        for (i in 0 until k) { val u = i.toDouble() / k; val g = u.pow(1.6).toFloat(); wl[i] *= g; wr[i] *= g; most = max(most, max(abs(wl[i]), abs(wr[i]))) }; val g = min(3f, 0.42f / most); for (i in 0 until k) { val q = g * min(1f, (k - i) / 200f); b.l[a + i] += wl[i] * q; b.r[a + i] += wr[i] * q }
    }

    /** beats apart, how many, how much stays, tone Hz: its echo comes first */
    private fun ghostFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val beat = s.length(s.to - 1); val d = (p[0] * beat).toInt(); val m = min(min(d, b.size - s.to), beat); val sl = b.l.copyOfRange(s.to, s.to + m); val sr = b.r.copyOfRange(s.to, s.to + m)
        for (k in 1..p[1].toInt()) { val g = p[2].pow(k).toFloat(); val f = Filter(rate); f.set(p[3] * 0.85.pow(k), 0.6); val at = s.to - k * d; for (i in 0 until m) { val o = at + i; if (o < max(s.from, 0) || o >= s.to) continue; val w = min(1f, min(i, m - i) / 300f); f.feed(sl[i] * w, sr[i] * w); val side = if (k % 2 == 0) 0.6f else 1f; b.l[o] += f.lowL * g * side; b.r[o] += f.lowR * g * (1.6f - side) } }
    }

    /** beats long, low edge Hz at the start, at the end, sharpness, curve, pulses a beat */
    private fun windFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val n = min((p[0] * s.length(s.to - 1)).toInt(), s.to - max(0, s.from)); val a = s.to - n; val d = Noise.Wind(s.seed); val f = Filter(rate); val g = Filter(rate); val x0 = s.beat(a)
        for (i in 0 until n) { val u = i.toDouble() / n; if (i % BLOCK == 0) { val hz = glide(p[1], p[2], u, 1.0); f.set(hz, p[3]); g.set(min(16000.0, hz * 5), 0.7) }; f.feed(d.next(), d.next()); g.feed(f.highL, f.highR); var q = 0.10 * u.pow(p[4]) * min(1.0, (n - i) / 200.0); if (p[5] > 0) q *= 0.35 + 0.65 * (1 - ((s.beat(a + i) - x0) * p[5] * (if (u > 0.5) 2 else 1)).mod(1.0)); b.l[a + i] += g.lowL * q.toFloat(); b.r[a + i] += g.lowR * q.toFloat() }
    }

    /** beats long, wave (0 soft 1 saw 2 endless), semitones from, to, step, pulses a beat */
    private fun synthFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val n = min((p[0] * s.length(s.to - 1)).toInt(), s.to - max(0, s.from)); val a = s.to - n; val ph = DoubleArray(6) { it * 0.17 }; val f = Filter(rate); val x0 = s.beat(a); val wave = p[1].toInt(); var hz = 0.0; var v = 0.0; var pulse = 1.0
        for (i in 0 until n) { val u = i.toDouble() / n; if (i % BLOCK == 0) { var k = line(p[2], p[3], u); if (p[4] > 0) k = floor(k / p[4] + 1e-6) * p[4]; hz = root(s, 3) * semis(k); f.set(glide(300.0, if (wave == 0) 2600.0 else 6500.0, u, 1.0), 1.1); v = 0.055 * u.pow(1.3) * min(1.0, (n - i) / 400.0); pulse = if (p[5] > 0) 0.3 + 0.7 * (1 - ((s.beat(a + i) - x0) * p[5] * (if (u > 0.5) 2 else 1)).mod(1.0)) else 1.0 }
            var x = 0.0; var y = 0.0
            for (k in 0 until 6) { val det = 1 + (k - 2.5) * 0.0032; val h = when (wave) { 2 -> hz * 2.0.pow(k / 2 - 1.0); else -> hz * (if (k >= 4) 1.5 else 1.0) * (if (k % 2 == 0) 1.0 else 2.0) }; ph[k] += h * det / rate; ph[k] -= floor(ph[k]); val o = if (wave == 1) 2 * ph[k] - 1 else sin(2 * PI * ph[k]); val g = if (wave == 2) sin(PI * ((k / 2 + u) / 3)) else 1.0; if (k % 2 == 0) { x += o * g; y += o * g * 0.5 } else { y += o * g; x += o * g * 0.5 } }
            f.feed(x.toFloat(), y.toFloat()); val g = (v * pulse).toFloat(); b.l[a + i] += f.lowL * g; b.r[a + i] += f.lowR * g }
    }

    /** roll, semitones it climbs, which hit (0 snare 1 kick 2 hat), swing of loudness */
    private fun snaresFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val k = s.kit; val h = when (p[2].toInt()) { 1 -> k?.kick; 2 -> k?.hat; else -> k?.snare } ?: Noise.clap(rate, p[2].toInt()); val d = DRUMROLLS[p[0].toInt()]; val n = s.beat(s.to) - s.beat(s.from); var x = 0.0; val x0 = s.beat(s.from); var c = 0
        while (x < n - 1e-6) { val u = x / n; val gap = d[0] * (if (u >= d[3]) 0.125 else if (u >= d[2]) 0.25 else if (u >= d[1]) 0.5 else 1.0); val v = semis(p[1] * u); val g = ((0.22 + 0.5 * u.pow(1.2)) * (if (c % 2 == 1) 1 - 0.35 * p[3] else 1.0)).toFloat(); val at = s.at(x0 + x); val m = min((h.l.size / v).toInt() - 2, (gap * s.length(at) * 1.6).toInt())
            for (i in 0 until m) { val o = at + i; if (o >= s.to || o >= b.size) break; if (o < 0) continue; val q = i * v; val j = q.toInt(); val w = (q - j).toFloat(); val z = g * min(1f, (m - i) / 300f); b.l[o] += (h.l[j] * (1 - w) + h.l[j + 1] * w) * z; b.r[o] += (h.r[j] * (1 - w) + h.r[j + 1] * w) * z }; x += gap; c++ }
    }

    /** Hz at the start, at the end, seconds, grit */
    private fun boomFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        var ph = 0.0; val n = (p[2] * rate).toInt(); val low = root(s, 1).let { if (it < 41) it * 2 else it }
        for (i in 0 until min(n, b.size - s.to)) { val u = i.toDouble() / n; val hz = low * (1 + (p[0] - 1) * exp(-u * 14)) * (p[1] + (1 - p[1]) * (1 - u)); ph += hz / rate; val x = tanh(sin(2 * PI * ph) * p[3]) / tanh(p[3]); val g = (0.34 * min(1.0, i / 120.0) * (1 - u).pow(1.8)); b.l[s.to + i] += (x * g).toFloat(); b.r[s.to + i] += (x * g).toFloat() }
    }

    /** seconds, low edge Hz, sharp or soft */
    private fun crashFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val n = (p[0] * rate).toInt(); val d = Noise.Wind(s.seed + 7); val f = Filter(rate); val g = Filter(rate); g.set(11000.0, 0.6)
        for (i in 0 until min(n, b.size - s.to)) { val u = i.toDouble() / n; if (i % BLOCK == 0) f.set(p[1] * (1 + 0.5 * u), 0.8); f.feed(d.next(), d.next()); g.feed(f.highL, f.highR); val q = (0.15 * exp(-u * p[2]) * min(1.0, i / 60.0) * min(1.0, (1 - u) * 8)).toFloat(); b.l[s.to + i] += g.lowL * q; b.r[s.to + i] += g.lowR * q }
    }

    /** seconds, from Hz, to Hz, tonal */
    private fun fallFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val n = (p[0] * rate).toInt(); val d = Noise.Wind(s.seed + 3); val f = Filter(rate); var ph = 0.0
        for (i in 0 until min(n, b.size - s.to)) { val u = i.toDouble() / n; val hz = glide(p[1], p[2], u, 0.8); if (i % BLOCK == 0) f.set(hz, 2.4); f.feed(d.next(), d.next()); ph += hz * 0.5 / rate; val t = (sin(2 * PI * ph) * p[3]).toFloat(); val q = (0.13 * (1 - u).pow(1.5) * min(1.0, i / 300.0)).toFloat(); b.l[s.to + i] += (f.bandL + t) * q; b.r[s.to + i] += (f.bandR + t) * q }
    }

    /** beats, low edge Hz, curve: what hits at the end of the scene, backwards */
    private fun suckFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val n = min((p[0] * s.length(s.to - 1)).toInt(), min(s.to, b.size - s.to)); val f = Filter(rate); f.set(p[1], 0.7); val x = FloatArray(n); val y = FloatArray(n); var most = 1e-4f
        for (i in 0 until n) { f.feed(b.l[s.to + i], b.r[s.to + i]); val g = (1 - i.toDouble() / n).pow(p[2]).toFloat(); x[i] = f.highL * g; y[i] = f.highR * g; most = max(most, max(abs(x[i]), abs(y[i]))) }
        val g = min(2.5f, 0.38f / most); for (i in 0 until n) { val q = g * min(1f, i / 60f); b.l[s.to - 1 - i] += x[i] * q; b.r[s.to - 1 - i] += y[i] * q }
    }

    /** wave, seconds, tone Hz: one chord of the new song's key */
    private fun stabFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate
        val n = (p[1] * rate).toInt(); val f = Filter(rate); val ph = DoubleArray(8) { it * 0.13 }; val ks = doubleArrayOf(0.0, 7.0, 12.0, 19.0)
        for (i in 0 until min(n, b.size - s.to)) { val u = i.toDouble() / n; if (i % BLOCK == 0) f.set(p[2] * (1 - u * 0.85) + 120, 0.9); var x = 0.0; var y = 0.0; for (k in 0 until 8) { ph[k] += root(s, 3) * semis(ks[k / 2]) * (1 + (k % 2 - 0.5) * 0.006) / rate; ph[k] -= floor(ph[k]); val o = if (p[0] > 0) 2 * ph[k] - 1 else sin(2 * PI * ph[k]); if (k % 2 == 0) x += o else y += o }
            f.feed((x + y * .3).toFloat(), (y + x * .3).toFloat()); val q = (0.05 * (1 - u).pow(2.2) * min(1.0, i / 100.0)).toFloat(); b.l[s.to + i] += f.lowL * q; b.r[s.to + i] += f.lowR * q }
    }

    /** pitches, how many at once, length in ms, how much at the most: a cloud of small soft pieces of the sound itself */
    private fun cloudFx(e: Effect, b: Bus, s: Scene) {
        val p = e.p; val rate = s.rate; val home = e.job == Job.ARRIVE; val set = CLOUDS[p[0].toInt()]; val t = Tape(2.0, rate); val dice = Dice(s.seed + e.id); val room = Room(rate, 0.9); val most = p[1].toInt(); val long = (p[2] * rate / 1000).toInt()
        val age = IntArray(most) { -it * long / most }; val back = DoubleArray(most); val speed = DoubleArray(most); val pl = FloatArray(most); val pr = FloatArray(most); var w = 0f; var d = 1f; var ol = 0f; var or = 0f; val even = 1.5f / sqrt(most.toFloat())
        fun born(k: Int) { speed[k] = semis(set[dice.of(set.size)]); back[k] = long * max(0.0, speed[k] - 1) + 40 + dice.next() * 0.5 * rate; val pan = dice.next().toFloat(); pl[k] = sqrt(1 - pan) * 1.3f; pr[k] = sqrt(pan) * 1.3f }
        for (k in 0 until most) born(k)
        through(b, s, home, { u, _ -> val k = p[3] * (if (home) 1 - u else soft(u)); w = k.toFloat(); d = (1 - 0.6 * k).toFloat() }, { x, y ->
            t.write(x, y); var cl = 0f; var cr = 0f
            for (k in 0 until most) { if (age[k] >= long) { age[k] = 0; born(k) }; if (age[k] >= 0) { t.read(back[k] - age[k] * (speed[k] - 1)); val u = age[k].toFloat() / long; val g = 4 * u * (1 - u); cl += t.outL * g * g * pl[k]; cr += t.outR * g * g * pr[k] }; age[k]++ }
            room.feed(cl * even, cr * even); ol = x * d + (cl * even * 0.5f + room.outL * 0.8f) * w; or = y * d + (cr * even * 0.5f + room.outR * 0.8f) * w
        }, { ol }, { or })
    }

    /** For effects that only change the loudness. */
    private inline fun through(b: Bus, s: Scene, home: Boolean, set: (Double, Double) -> Unit, feed: (Float, Float) -> Unit, unusedL: () -> Float, unusedR: () -> Float, same: Bus, scene: Scene, gain: () -> Float) {
        val a = max(0, s.from); val z = min(b.size, s.to); val n = (s.to - s.from).toDouble(); val x0 = s.beat(s.from); val ramp = s.rate * 0.012; check(same === b && scene === s)
        for (i in a until z) { val u = (i - s.from) / n; if ((i - s.from) % BLOCK == 0 || i == a) set(u, s.beat(i) - x0); feed(0f, 0f); var w = min(1.0, (i - s.from) / ramp); if (home) w = min(w, (s.to - i) / (ramp * 4)); val g = (1 + (gain() - 1) * w).toFloat(); b.l[i] *= g; b.r[i] *= g }
    }

    private fun roll(b: Bus, s: Scene, lengths: DoubleArray, climb: Double, atEnd: Double) {
        val long = lengths.sum(); val have = s.beat(s.to) - s.beat(s.from); val x0 = s.beat(s.from) + if (atEnd > 0) max(0.0, have - long) else 0.0; val start = s.at(x0).coerceAtLeast(0); val end = min(s.to, b.size); if (end - start < 64) return
        val sl = b.l.copyOfRange(start, end); val sr = b.r.copyOfRange(start, end); var pos = lengths[0]; val soft = s.rate / 300; var k = 1; var c = 1
        while (pos < have - 1e-6) {
            val len = lengths[k % lengths.size]; val w = s.at(x0 + pos); if (w >= end) break; val e = min(end, s.at(x0 + pos + len)); val v = semis(climb * c)
            for (i in 1..soft) if (w - i >= start) { val g = (i - 1) / soft.toFloat(); b.l[w - i] *= g; b.r[w - i] *= g }
            for (i in 0 until e - w) { val q = i * v; val j = min(q.toInt(), sl.size - 2); val f = (q - j).toFloat().coerceIn(0f, 1f); val g = min(1f, i / 50f); b.l[w + i] = (sl[j] * (1 - f) + sl[j + 1] * f) * g; b.r[w + i] = (sr[j] * (1 - f) + sr[j + 1] * f) * g }
            pos += len; k++; c++
        }
    }

    private fun echo(b: Bus, s: Scene, p: DoubleArray) {
        val beat = s.length(s.to - 1); val d = (p[0] * beat).toInt(); val m = min(min((p[5] * beat).toInt(), d), s.to); if (m < 64) return; val a = s.to - m; val sl = b.l.copyOfRange(a, s.to); val sr = b.r.copyOfRange(a, s.to); val tone = p[2].toInt(); val ping = p[3] > 0
        // A short piece may happen to be a quiet one: it is thrown as loud as the music was.
        fun power(x: Int, y: Int): Double { var v = 1e-9; for (i in max(0, x) until y) v += b.l[i] * b.l[i] + b.r[i] * b.r[i]; return v / (y - max(0, x)) }
        var g = 0.8 * sqrt(power(s.to - 2 * beat, s.to) / power(a, s.to)).coerceIn(1.0, 5.0) * (if (tone == 2) 1.9 else 1.0)
        for (k in 0 until 16) {
            g *= p[1]; if (g < 0.02) break; val at = s.to + k * d; if (at >= b.size) break; val f = Filter(s.rate); val c = Filter(s.rate); val v = semis(p[4] * (k + 1))
            f.set(when (tone) { 0 -> 9000 * 0.9.pow(k); 1 -> 3200 * 0.78.pow(k); 2 -> 7000 * 0.95.pow(k); else -> 1500 * 0.86.pow(k) }, 0.65); c.set(when (tone) { 2 -> 700 * 1.12.pow(k); 3 -> 160.0; else -> 260.0 }, 0.7)
            val side = if (!ping) 1f else if (k % 2 == 0) 1.45f else 0.35f; val n = (m / v).toInt()
            for (i in 0 until n) { val o = at + i; if (o >= b.size) break; val q = i * v; val j = min(q.toInt(), m - 2); val w = (q - j).toFloat().coerceIn(0f, 1f); val e = min(1f, min(i / 200f, (n - i) / 900f)); var x = (sl[j] * (1 - w) + sl[j + 1] * w) * e; var y = (sr[j] * (1 - w) + sr[j + 1] * w) * e; if (ping) { val z = (x + y) / 2; x = z; y = z }
                f.feed(x, y); c.feed(f.lowL, f.lowR); var ol = c.highL * g.toFloat(); var or = c.highR * g.toFloat(); if (tone == 3) { ol = tanh(ol * 2.2f) * .6f; or = tanh(or * 2.2f) * .6f }; b.l[o] += ol * side; b.r[o] += or * (if (ping) 1.8f - side else 1f) }
        }
    }
}

/** The same sound an octave higher, in small overlapping pieces. */
internal class Octave(rate: Int) {
    private val n = rate / 18; private val t = FloatArray(n * 4); private var w = 0; private var ph = 0
    fun feed(x: Float): Float {
        t[w] = x; ph = (ph + 1) % n; var o = 0f
        for (k in 0..1) { val q = (ph + k * n / 2) % n; val back = n - q; val g = (0.5 - 0.5 * cos(2 * PI * q / n)).toFloat(); o += t[(w - back * 1 + t.size * 2) % t.size] * g }
        w = (w + 1) % t.size; return o
    }
}
