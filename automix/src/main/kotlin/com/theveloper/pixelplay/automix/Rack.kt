package com.theveloper.pixelplay.automix

/**
 * Every effect AutoMix can reach for. Each is a [Machine] with settings that make a difference you can hear: another speed, depth,
 * direction or colour. The [Director] chooses from these and combines them; an editor can show them by name.
 */
object Rack {
    val all: List<Effect>

    init {
        val out = ArrayList<Effect>()
        fun add(m: Machine, job: Job, name: String, wild: Double, vararg p: Double) { out += Effect(out.size, m, job, name, wild.coerceIn(0.0, 1.0), *p) }
        val curves = listOf("early" to 0.55, "even" to 1.0, "late" to 2.2); val edges = listOf("smooth" to 0.9, "singing" to 3.2)

        // ---- tension
        for ((top, w) in listOf(350.0 to .1, 800.0 to .3, 1600.0 to .5, 3200.0 to .75)) for ((c, k) in curves) for ((n, q) in edges) add(Machine.SWEEP, Job.LIFT, "High sweep to ${hz(top)}, $c, $n", w + (if (q > 2) .15 else .0), 0.0, 24.0, top, k, q, 0.0, 0.0)
        for ((low, w) in listOf(1200.0 to .1, 500.0 to .25, 220.0 to .4)) for ((c, k) in curves) for ((n, q) in edges) add(Machine.SWEEP, Job.LIFT, "Under water to ${hz(low)}, $c, $n", w + (if (q > 2) .15 else .0), 1.0, 15000.0, low, k, q, 0.0, 0.0)
        for ((beats, n) in listOf(1.0 to "quick", 2.0 to "swaying", 8.0 to "slow")) for (deep in listOf(.5, 1.2)) add(Machine.SWEEP, Job.LIFT, "Waves, $n, ${if (deep > 1) "deep" else "light"}", .3 + deep * .2, 1.0, 9000.0, 900.0, 1.0, 1.8, beats, deep)
        for ((n, q) in listOf("narrow" to 3.0, "wide" to 1.0)) for ((c, k) in curves) add(Machine.SWEEP, Job.LIFT, "Telephone climbs, $n, $c", .45, 2.0, 380.0, 2400.0, k, q, 0.0, 0.0)
        for (beats in listOf(2.0, 4.0, 8.0)) add(Machine.SWEEP, Job.LIFT, "Hole that wanders, ${b(beats)}", .35, 3.0, 300.0, 6000.0, 1.0, 1.4, beats, .8)
        for ((lo, hi) in listOf(.3 to 6.0, .6 to 14.0)) for (fb in listOf(.35, .75)) for (up in listOf(1.0, 0.0)) add(Machine.FLANGE, Job.LIFT, "Jet ${if (up > 0) "takes off" else "lands"}, ${if (hi > 10) "big" else "small"}${if (fb > .5) ", metal" else ""}", .35 + fb * .4, lo, hi, 0.0, fb, up)
        for ((from, to) in listOf(0.0 to 12.0, 0.0 to 7.0, -5.0 to 12.0, 0.0 to 24.0)) for (step in listOf(0.0, 1.0)) add(Machine.TUNE, Job.LIFT, "Strings tighten by ${(to - from).toInt()}${if (step > 0) ", step by step" else ""}", .6, from, to, .88, .6, step)
        for (i in Fx.ROLLS.indices) for ((n, v) in listOf("" to 0.0, ", climbing" to if (Fx.ROLLS[i].size > 13) .5 else 1.0)) add(Machine.ROLL, Job.LIFT, "Loop ${ROLL_NAMES[i]}$n", (if (v > 0) .6 else .4) + (if (i == 7 || i == 8) .2 else .0), i.toDouble(), v, 1.0)
        for (i in listOf(0, 2, 7, 8)) for (d in listOf(.6, 1.0)) for (f in listOf(2.0, 4.0)) add(Machine.GATE, Job.LIFT, "Gate ${GATE_NAMES[i]}, ${if (d > .9) "hard" else "soft"}, ${f.toInt()} times as fast", .35 + d * .25 + f * .04, i.toDouble(), d, f, if (d > .9) .1 else .5)
        for (k in listOf(1.0, .5)) for (d in listOf(.5, .9)) for (f in listOf(1.0, 2.0)) add(Machine.PUMP, Job.LIFT, "Breathing ${b(k)}, ${if (d > .7) "deep" else "light"}${if (f > 1) ", hurries" else ""}", .2 + d * .3 + (if (f > 1) .15 else .0), k, d, 1.6, f)
        for (r in listOf(2.0, 1.0)) for (w in listOf(.5, .95)) add(Machine.PAN, Job.LIFT, "Round the head, ${b(r)}, ${if (w > .7) "wide" else "near"}, faster", .3 + w * .3, r, w, 1.0)
        for ((to, n) in listOf(6.0 to "a little", 4.0 to "a lot")) for (h in listOf(6.0, 14.0)) add(Machine.CRUSH, Job.LIFT, "Old console, $n${if (h > 10) ", coarse" else ""}", .5 + (if (h > 10) .2 else .0), 13.0, to, 1.0, h)
        for ((g, n) in listOf(3.0 to "warm", 9.0 to "hot", 26.0 to "burning")) for (dark in listOf(5000.0, 13000.0)) add(Machine.DRIVE, Job.LIFT, "Tape gets $n${if (dark < 9000) ", dark" else ""}", .2 + g / 45, 1.0, g, dark)
        for ((from, to) in listOf(0.0 to 12.0, 7.0 to 31.0)) for (m in listOf(.35, .7)) add(Machine.RING, Job.LIFT, "Bell rises${if (to > 20) " high" else ""}, ${if (m > .5) "strong" else "faint"}", .55 + m * .3, from, to, m)
        for ((size, n) in listOf(.72 to "room", .86 to "hall", .95 to "cathedral")) for (t in listOf(2500.0, 9000.0)) for (sh in listOf(0.0, .7)) add(Machine.WASH, Job.LIFT, "Into the $n, ${if (t > 5000) "bright" else "dark"}${if (sh > 0) ", with angels" else ""}", .15 + (size - .7) + (if (sh > 0) .1 else .0), size, t, .85, sh)
        for ((d, n) in listOf(.5 to "eighths", .75 to "dotted", 1.0 to "beats", 1 / 3.0 to "triplets")) for (ping in listOf(0.0, 1.0)) add(Machine.REPEAT, Job.LIFT, "Echoes pile up, $n${if (ping > 0) ", side to side" else ""}", .35, d, .25, .86, 5000.0, .75, ping)
        for ((from, to) in listOf(1.0 to 2.0, 1.0 to 0.0, 0.0 to 1.9)) add(Machine.WIDE, Job.LIFT, if (to > from) "Opens wide${if (from == 0.0) " from the middle" else ""}" else "Closes to the middle", .15, from, to)
        for ((l, n) in listOf(8.0 to "two bars", 16.0 to "four bars", 32.0 to "eight bars")) for ((c, lo, hi) in listOf(Triple("dark", 180.0, 2200.0), Triple("bright", 500.0, 7000.0), Triple("high", 1800.0, 11000.0))) for (pu in listOf(0.0, 1.0, 2.0)) add(Machine.WIND, Job.LIFT, "Wind, $n, $c${if (pu > 0) ", ${if (pu > 1) "fast" else "slow"} pulse" else ""}", .2 + l / 200 + pu * .12, l, lo, hi, 1.6, 2.0, pu)
        for ((w, wn) in listOf(0.0 to "soft", 1.0 to "saw", 2.0 to "endless")) for (l in listOf(8.0, 16.0)) for ((t, tn) in listOf(12.0 to "an octave", 7.0 to "a fifth")) for (st in listOf(0.0, 1.0)) add(Machine.SYNTH, Job.LIFT, "Siren in key, $wn, ${b(l)}, $tn${if (st > 0) ", steps" else ""}", .3 + w * .15 + (if (st > 0) .1 else .0), l, w, if (w == 2.0) 0.0 else -t, if (w == 2.0) t else 0.0, st, if (st > 0) 2.0 else 0.0)
        for (i in Fx.DRUMROLLS.indices) for ((h, hn) in listOf(0.0 to "snare", 1.0 to "kick", 2.0 to "hat")) for (up in listOf(0.0, 5.0)) { if (h == 1.0 && up > 0) continue; add(Machine.SNARES, Job.LIFT, "Its own $hn, ${ROLLNAMES[i]}${if (up > 0) ", climbing" else ""}", .35 + (if (up > 0) .15 else .0) + i % 3 * .08, i.toDouble(), up, h, if (i % 2 == 0) .0 else .6) }

        for (i in Fx.CLOUDS.indices) for ((ms, n) in listOf(120.0 to "fine", 420.0 to "slow")) for (k in listOf(5.0, 9.0)) add(Machine.CLOUD, Job.LIFT, "Dissolves into a cloud, ${CLOUD_NAMES[i]}, $n${if (k > 6) ", thick" else ""}", .1 + i * .04 + (if (ms < 200) .1 else .0), i.toDouble(), k, ms, .9)

        // ---- character
        for (st in listOf(4.0, 8.0)) for ((per, n) in listOf(2.0 to "quick", 8.0 to "slow", 16.0 to "very slow")) for (fb in listOf(.2, .65)) add(Machine.PHASE, Job.COLOUR, "Swirl, $n${if (st > 5) ", deep" else ""}${if (fb > .5) ", sharp" else ""}", .15 + fb * .3 + (if (per < 4) .15 else .0), st, per, fb, 220.0, 4200.0, 0.0)
        for ((per, n) in listOf(4.0 to "one bar", 16.0 to "four bars")) for (fb in listOf(.3, .7)) add(Machine.FLANGE, Job.COLOUR, "Jet flies round, $n${if (fb > .5) ", metal" else ""}", .2 + fb * .3, .4, 7.0, per, fb, 1.0)
        for (w in 0..5) for (r in listOf(.5, 1.0)) add(Machine.TALK, Job.COLOUR, "Talks \"${WORD_NAMES[w]}\"${if (r < 1) ", fast" else ""}", .6 + (if (r < 1) .1 else .0), w.toDouble(), r, 5.0, .85)
        for (i in Fx.GATES.indices) for (d in listOf(.5, 1.0)) add(Machine.GATE, Job.COLOUR, "Chopped ${GATE_NAMES[i]}, ${if (d > .9) "hard" else "soft"}", .25 + d * .35, i.toDouble(), d, 1.0, if (d > .9) .1 else .6)
        for (r in listOf(4.0, 8.0)) for (w in listOf(.4, .85)) add(Machine.PAN, Job.COLOUR, "Wanders, ${b(r)}, ${if (w > .6) "wide" else "near"}", .1 + w * .2, r, w, 0.0)
        for ((d, h, n) in listOf(Triple(2.5, .55, "warped record"), Triple(.9, 4.5, "trembling"), Triple(5.0, .3, "drunk"), Triple(1.6, 1.1, "old tape"))) for (two in listOf(0.0, 1.0)) add(Machine.WOW, Job.COLOUR, "${n.replaceFirstChar { it.uppercase() }}${if (two > 0) ", many voices" else ""}", .2 + d * .06, d, h, .5, two)
        for (k in listOf(1.0, 2.0)) for (d in listOf(.35, .8)) add(Machine.PUMP, Job.COLOUR, "Ducks ${b(k)}, ${if (d > .5) "deep" else "light"}", .1 + d * .3, k, d, 1.4, 1.0)
        for (bits in listOf(5.0, 8.0)) for (h in listOf(3.0, 9.0)) add(Machine.CRUSH, Job.COLOUR, "Console, ${bits.toInt()} bit${if (h > 5) ", coarse" else ""}", .45 + (if (bits < 6) .15 else .0), bits, bits, h, h)
        for (g in listOf(3.0, 10.0)) add(Machine.DRIVE, Job.COLOUR, if (g > 5) "Loud speaker" else "Warm tape", .1 + g * .04, g, g, 7000.0)

        // ---- goodbye
        for ((d, n) in listOf(.25 to "sixteenths", 1 / 3.0 to "triplets", .5 to "eighths", .75 to "dotted", 1.0 to "beats", 1.5 to "long dotted", 2.0 to "halves")) for ((fb, f) in listOf(.58 to "short", .8 to "long")) for ((t, tn) in listOf(0.0 to "bright", 1.0 to "sinking", 2.0 to "thin", 3.0 to "dub"))
            add(Machine.ECHO, Job.LEAVE, "Echo in $n, $tn, $f", .15 + (if (t == 3.0) .2 else .0) + (if (d < .4) .1 else .0), d, fb, t, 0.0, if (t == 1.0) -1.0 else 0.0, d.coerceAtMost(1.0))
        for ((d, n) in listOf(.5 to "eighths", .75 to "dotted", 1.0 to "beats", 1 / 3.0 to "triplets")) for (t in listOf(0.0, 1.0)) add(Machine.ECHO, Job.LEAVE, "Ping-pong in $n${if (t > 0) ", sinking" else ""}", .3, d, .74, t, 1.0, 0.0, d)
        for (d in listOf(.25, .5, .75)) for ((st, n) in listOf(-1.0 to "falls", 1.0 to "rises", -3.0 to "falls deep")) add(Machine.ECHO, Job.LEAVE, "Echo $n, ${b(d)}", .5, d, .8, if (st > 0) 0.0 else 3.0, 0.0, st, d)
        for ((size, n) in listOf(.74 to "room", .87 to "hall", .945 to "cathedral", .985 to "sky")) for ((t, tn) in listOf(2200.0 to "dark", 9000.0 to "bright")) for (sh in listOf(0.0, .8)) add(Machine.ROOM, Job.LEAVE, "Rings out in the $n, $tn${if (sh > 0) ", with angels" else ""}", .05 + (size - .7) * .6 + (if (sh > 0) .15 else .0), size, t, sh, 1.0, 0.0)
        for (size in listOf(.9, .97)) for (send in listOf(1.0, 4.0)) add(Machine.ROOM, Job.LEAVE, "Hall that pumps${if (size > .95) ", endless" else ""}${if (send > 2) ", full" else ""}", .35, size, 6000.0, 0.0, send, .9)
        for (n in listOf(.5, 1.0, 2.0, 4.0)) for ((c, cn) in listOf(1.2 to "gently", 3.0 to "at once")) add(Machine.STOP, Job.LEAVE, "Record stops in ${b(n)}, $cn", .5 + (if (c > 2) .1 else .0), n, c, if (c > 2) 0.0 else 1.0)
        for (n in listOf(.5, 1.0, 2.0)) for (v in listOf(1.6, 3.0)) add(Machine.SPIN, Job.LEAVE, "Spun back ${b(n)}${if (v > 2) ", hard" else ""}", .75 + (if (v > 2) .1 else .0), n, v, 1.3)
        for (g in listOf(.125, .5, 1.0)) for ((m, n) in listOf(1.0 to "thins out", -1.0 to "sinks", 0.0 to "stays")) add(Machine.FREEZE, Job.LEAVE, "Frozen ${b(g)}, $n", .45, g, 6.0, m)
        for (n in listOf(1.0, 2.0, 4.0)) for (k in listOf(1.0, 2.0)) add(Machine.BACK, Job.LEAVE, "Backwards ${b(n)}${if (k > 1) ", in pieces" else ""}", .6, n, k * (if (n > 2) 2 else 1))

        // ---- hello
        for ((low, w) in listOf(160.0 to .25, 380.0 to .2, 900.0 to .1)) for ((c, k) in curves) for ((n, q) in edges) add(Machine.SWEEP, Job.ARRIVE, "Comes up from ${hz(low)}, $c, $n", w + (if (q > 2) .2 else .0), 1.0, low, 17000.0, k, q, 0.0, 0.0)
        for ((top, w) in listOf(500.0 to .1, 1500.0 to .25, 4000.0 to .4)) for ((c, k) in curves) add(Machine.SWEEP, Job.ARRIVE, "Grows a body from ${hz(top)}, $c", w, 0.0, top, 30.0, k, .9, 0.0, 0.0)
        for ((c, k) in curves) for (q in listOf(1.0, 2.6)) if (k != 1.0 || q < 2) add(Machine.SWEEP, Job.ARRIVE, "Small radio comes near, $c${if (q > 2) ", tiny" else ""}", .35, 2.0, 1500.0, 700.0, k, q, 0.0, 0.0)
        for (r in listOf(2.0, 4.0)) add(Machine.SWEEP, Job.ARRIVE, "Surfaces in waves, ${b(r)}", .4, 1.0, 300.0, 15000.0, 1.0, 1.8, r, .9)
        for ((size, n) in listOf(.8 to "room", .9 to "hall", .96 to "cathedral")) for (t in listOf(3000.0, 9000.0)) add(Machine.WASH, Job.ARRIVE, "Walks out of the $n${if (t < 5000) ", dark" else ""}", .1 + (size - .8), size, t, .95, 0.0)
        for (i in listOf(0, 1, 2, 4, 7, 8)) add(Machine.GATE, Job.ARRIVE, "Flickers on ${GATE_NAMES[i]}", .45, i.toDouble(), 1.0, 1.0, .25)
        for (k in listOf(1.0, .5)) add(Machine.PUMP, Job.ARRIVE, "Breathes in ${b(k)}", .25, k, .95, 1.5, 1.0)
        for ((l, n) in listOf(1.0 to "one beat", 2.0 to "two beats", 4.0 to "one bar")) for ((size, sn) in listOf(.86 to "", .95 to ", huge")) for (t in listOf(1100.0, 12000.0)) add(Machine.SWELL, Job.ARRIVE, "Backwards breath, $n$sn${if (t < 6000) ", dark" else ""}", .2 + l * .05, l, size, t)
        for ((d, n) in listOf(.5 to "eighths", .25 to "sixteenths", 1.0 to "beats", .75 to "dotted")) for (k in listOf(3.0, 6.0)) add(Machine.GHOST, Job.ARRIVE, "Echo comes first, $n${if (k > 4) ", from far" else ""}", .35, d, k, .66, 6000.0)
        for (r in listOf(1.0, 2.0)) add(Machine.PAN, Job.ARRIVE, "Circles in, ${b(r)}", .35, r, .9, 0.0)
        for (m in listOf(.5, .9)) add(Machine.RING, Job.ARRIVE, "Out of a bell${if (m > .7) ", strong" else ""}", .5, 12.0, 0.0, m)
        for (to in listOf(4.0, 6.0)) add(Machine.CRUSH, Job.ARRIVE, "Loads like a console game${if (to < 5) ", coarse" else ""}", .5, to, 15.0, 12.0, 1.0)
        for (g in listOf(6.0, 18.0)) add(Machine.DRIVE, Job.ARRIVE, "Cools down${if (g > 9) " from burning" else ""}", .3 + g * .015, g, 1.0, 14000.0)

        for (i in Fx.CLOUDS.indices) for ((ms, n) in listOf(140.0 to "fine", 450.0 to "slow")) add(Machine.CLOUD, Job.ARRIVE, "Gathers out of a cloud, ${CLOUD_NAMES[i]}, $n", .1 + i * .04, i.toDouble(), 7.0, ms, 1.0)

        // ---- the moment itself
        for ((f, n) in listOf(3.0 to "falls far", 1.6 to "falls")) for (sec in listOf(.7, 1.6)) for (g in listOf(1.1, 2.6)) add(Machine.BOOM, Job.HIT, "Deep hit, $n${if (sec > 1) ", long" else ""}${if (g > 2) ", rough" else ""}", .25 + (f - 1.6) * .1 + (if (g > 2) .15 else .0), f, .8, sec, g)
        for (sec in listOf(1.2, 2.8)) for (lo in listOf(1200.0, 4500.0)) for (sh in listOf(3.0, 6.0)) add(Machine.CRASH, Job.HIT, "Splash${if (sec > 2) ", long" else ""}${if (lo > 3000) ", fine" else ", big"}${if (sh > 4) ", short" else ""}", .2 + (if (lo < 3000) .15 else .0), sec, lo, sh)
        for (sec in listOf(1.5, 3.0)) for ((a, z) in listOf(7000.0 to 250.0, 2500.0 to 90.0)) for (t in listOf(0.0, .3)) add(Machine.FALL, Job.HIT, "Falls away${if (a > 5000) " from high" else ""}${if (sec > 2) ", slowly" else ""}${if (t > 0) ", whistling" else ""}", .3 + t, sec, a, z, t)
        for (n in listOf(1.0, 2.0, 4.0, 8.0)) for (lo in listOf(250.0, 2500.0)) for (c in listOf(.7, 1.8)) add(Machine.SUCK, Job.HIT, "Its first hit backwards, ${b(n)}${if (lo > 1000) ", thin" else ""}${if (c > 1) ", steep" else ""}", .2 + n * .03, n, lo, c)
        for (w in listOf(0.0, 1.0)) for (sec in listOf(1.2, 3.0)) for (t in listOf(320.0, 6000.0)) add(Machine.STAB, Job.HIT, "Chord in key, ${if (w > 0) "brass" else "glass"}${if (sec > 2) ", long" else ""}${if (t > 3000) ", bright" else ""}", .25 + w * .15, w, sec, t)
        all = out
    }

    private fun hz(x: Double) = if (x >= 1000) "${if (x % 1000 == 0.0) (x / 1000).toInt().toString() else (x / 1000).toString()} kHz" else "${x.toInt()} Hz"
    private fun b(x: Double) = when (x) { .0625 -> "a 64th"; .125 -> "a 32nd"; .25 -> "a sixteenth"; .5 -> "half a beat"; .75 -> "dotted"; 1.0 -> "one beat"; 4.0 -> "one bar"; 8.0 -> "two bars"; 16.0 -> "four bars"; else -> "${x.toInt()} beats" }
}

private val ROLL_NAMES = listOf("halves for four bars", "halves for two bars", "on every beat", "in eighths", "halves for one bar", "in three against two", "every two beats", "halves down to a buzz", "in triplets", "stumbles", "every bar", "in sixteenths")
private val GATE_NAMES = listOf("in eighths", "in gallop", "in tresillo", "in threes", "in off-beat", "in long and short", "in syncopes", "on the beat", "in pairs", "in clave", "behind the beat", "broken")
private val ROLLNAMES = listOf("gets tighter", "builds to a buzz", "from beats to a buzz", "half time, then fast", "steady eighths", "double time")
private val CLOUD_NAMES = listOf("as it is", "with its octave", "like a choir", "deep", "like glass")
private val WORD_NAMES = listOf("wow", "oi", "aye-ee", "you-o-a-e", "yeoo", "a-oh")
