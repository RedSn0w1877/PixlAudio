package com.theveloper.pixelplay.eval

import com.theveloper.pixelplay.brain.Affinity
import com.theveloper.pixelplay.brain.Arm
import com.theveloper.pixelplay.brain.BrainHash
import com.theveloper.pixelplay.brain.EndReason
import com.theveloper.pixelplay.brain.Eval
import com.theveloper.pixelplay.brain.EventFlags
import com.theveloper.pixelplay.brain.Family
import com.theveloper.pixelplay.brain.GradeTracker
import com.theveloper.pixelplay.brain.LearnReplay
import com.theveloper.pixelplay.brain.LibraryFacts
import com.theveloper.pixelplay.brain.Origin
import com.theveloper.pixelplay.brain.PlayEvent
import com.theveloper.pixelplay.brain.Ranker
import com.theveloper.pixelplay.brain.Replay
import com.theveloper.pixelplay.brain.Reward
import com.theveloper.pixelplay.brain.Route
import com.theveloper.pixelplay.brain.Session
import com.theveloper.pixelplay.brain.SessionState
import com.theveloper.pixelplay.brain.StartReason
import com.theveloper.pixelplay.brain.Surface
import com.theveloper.pixelplay.eval.Metrics.f
import java.io.File

/**
 * `eval owner --export=<path to play-events.jsonl>`: the brain on ONE real listener's play log, the phone's own export (schema 1).
 *
 * The export is private: this tool reads it from the path given on the command line, writes only aggregates, and writes them under
 * `cache/` (git-ignored) as `cache/RESULTS-owner.md`. No row, id or key of the export is ever printed.
 *
 * Labels are the app's own: [Reward.grade] through [GradeTracker], exactly as the phone grades. "Finished" in the listening tables is a
 * completion (`r >= 0.8`); the scorer is measured on [LearnReplay.isGradedLabel] plays (`r = 1` against `r <= 0.1`, counted, audible).
 * The replay is [LearnReplay.run]'s loop step for step (served vectors included), checked bit for bit against it.
 */
object Owner {
    private const val RESAMPLES = 2000

    class Row(val e: PlayEvent, val g: Reward.Graded, val group: Long) {
        /** It counts for the brain: trust above 0 and audible. */
        val counted: Boolean get() = g.c > 0.0 && !e.has(EventFlags.NEVER_AUDIBLE)
        val finished: Boolean get() = g.isCompletion
        val early: Boolean get() = g.isSkip && e.playedMs < 30_000
        val late: Boolean get() = g.isSkip && e.playedMs >= 30_000
        val frac: Double get() = if (e.durationMs > 0) e.playedMs.toDouble() / e.durationMs else Double.NaN
    }

    fun load(path: String): List<PlayEvent> =
        File(path).readLines().filter { it.isNotBlank() }.map { PlayEvent.decode(it) }.sortedBy { it.eventId }

    /** Session groups for resampling: the live session id; migrated rows split at 30 minutes of silence (they carry no session). */
    private fun groups(events: List<PlayEvent>): LongArray {
        val out = LongArray(events.size)
        var g = -1L
        var lastEnd = Long.MIN_VALUE
        for ((i, e) in events.withIndex()) {
            if (e.origin == Origin.LIVE && e.sessionId != 0L) {
                out[i] = e.sessionId
            } else {
                if (lastEnd == Long.MIN_VALUE || e.startedAtMs - lastEnd > Session.GAP_MS) g--
                out[i] = g
                lastEnd = e.endedAtMs
            }
        }
        return out
    }

    fun grade(events: List<PlayEvent>, trust: Reward.Trust = Reward.Trust.DEFAULT): List<Row> {
        val affinity = Affinity.State()
        val tracker = GradeTracker(affinity.completions, trust)
        val gs = groups(events)
        return events.mapIndexed { i, e ->
            val g = tracker.grade(e)
            Affinity.applyEvent(affinity, e, g, e.startedAtMs)
            Row(e, g, gs[i])
        }
    }

    fun pickClass(e: PlayEvent): String = when {
        e.origin != Origin.LIVE -> "migrated history"
        e.arm != Arm.NONE -> "brain pick (served, arm set)"
        Reward.isEngineSurface(e.surface) -> "engine surface, no arm"
        e.surface == Surface.UNKNOWN -> "own pick, surface untagged"
        else -> "own pick (album/playlist/liked/...)"
    }

    private fun isOwn(e: PlayEvent) = e.origin == Origin.LIVE && e.arm == Arm.NONE && !Reward.isEngineSurface(e.surface)
    private fun isBrain(e: PlayEvent) = e.origin == Origin.LIVE && e.arm != Arm.NONE

    private fun startName(c: Int) = StartReason.nameOf(c)
    private fun routeName(c: Int) = when (c) {
        Route.SPEAKER -> "speaker"; Route.WIRED -> "wired"; Route.BLUETOOTH -> "bluetooth"; Route.CAR -> "car"
        Route.CAST -> "cast"; Route.CONNECT -> "connect"; else -> "unknown"
    }

    // ── small statistics ──────────────────────────────────────────────

    /** Wilson 95% interval of k / n. */
    fun wilson(k: Int, n: Int): String {
        if (n == 0) return "-"
        val z = 1.96
        val p = k.toDouble() / n
        val d = 1 + z * z / n
        val c = (p + z * z / (2 * n)) / d
        val h = z * Math.sqrt(p * (1 - p) / n + z * z / (4.0 * n * n)) / d
        return "${f(p, 2)} [${f(c - h, 2)}, ${f(c + h, 2)}]"
    }

    /** A statistic over items grouped by session, with its 95% percentile interval over resampled sessions. */
    fun <T> sessionBoot(items: List<T>, groupOf: (T) -> Long, stat: (List<T>) -> Double, seed: Long = 11L): Metrics.Ci {
        val byGroup = items.groupBy(groupOf).values.toList()
        val value = stat(items)
        if (byGroup.size < 2) return Metrics.Ci(value, Double.NaN, Double.NaN)
        val rng = BrainHash.Rng(BrainHash.splitmix64(seed))
        val out = ArrayList<Double>(RESAMPLES)
        repeat(RESAMPLES) {
            val pick = ArrayList<T>(items.size)
            repeat(byGroup.size) { pick.addAll(byGroup[(rng.uniform() * byGroup.size).toInt().coerceIn(0, byGroup.size - 1)]) }
            val v = stat(pick)
            if (!v.isNaN()) out.add(v)
        }
        out.sort()
        if (out.isEmpty()) return Metrics.Ci(value, Double.NaN, Double.NaN)
        return Metrics.Ci(value, out[(0.025 * out.size).toInt()], out[(0.975 * out.size).toInt().coerceAtMost(out.size - 1)])
    }

    private fun median(v: List<Double>): Double = Metrics.median(v.filter { !it.isNaN() }.toDoubleArray())

    // ── 1. listening shape ───────────────────────────────────────────

    private fun rateTable(title: String, rows: List<Row>, key: (Row) -> String): String = buildString {
        appendLine("**$title** (counted plays only)")
        appendLine()
        appendLine("| group | plays | sessions | finished (r >= 0.8), 95% CI | skipped | early skip < 30 s | late skip >= 30 s | neither | median share heard |")
        appendLine("|---|---|---|---|---|---|---|---|---|")
        for ((k, rs) in rows.groupBy(key).entries.sortedByDescending { it.value.size }) {
            val n = rs.size
            val fin = rs.count { it.finished }
            val sk = rs.count { it.g.isSkip }
            val early = rs.count { it.early }
            val late = rs.count { it.late }
            appendLine(
                "| $k | $n | ${rs.map { it.group }.distinct().size} | ${wilson(fin, n)} | ${f(sk.toDouble() / n, 2)} | ${f(early.toDouble() / n, 2)} | " +
                    "${f(late.toDouble() / n, 2)} | ${f((n - fin - sk).toDouble() / n, 2)} | ${f(median(rs.map { it.frac }), 2)} |",
            )
        }
        appendLine()
    }

    private fun shape(rows: List<Row>): String = buildString {
        val live = rows.filter { it.e.origin == Origin.LIVE }
        val counted = rows.filter { it.counted }
        val days = (rows.last().e.startedAtMs - rows.first().e.startedAtMs) / 86_400_000.0
        appendLine("## 1. Listening shape")
        appendLine()
        appendLine(
            "${rows.size} events over ${f(days, 1)} days: ${live.size} live, ${rows.size - live.size} migrated history (the legacy stats, " +
                "no start/end reason). ${rows.map { it.e.rid }.distinct().size} distinct tracks, ${rows.map { it.e.primaryAid }.distinct().size} distinct artists.",
        )
        val sess = live.groupBy { it.e.sessionId }.values
        val plays = sess.map { it.size.toDouble() }
        val mins = sess.map { s -> (s.maxOf { it.e.endedAtMs } - s.minOf { it.e.startedAtMs }) / 60_000.0 }
        appendLine(
            "Live sessions: ${sess.size}; plays per session median ${f(median(plays), 1)} (max ${plays.maxOrNull()?.toInt()}); " +
                "session length median ${f(median(mins), 1)} min.",
        )
        val notCounted = rows.filter { !it.counted }
        appendLine()
        appendLine(
            "**Not counted** (trust 0 or never audible): ${notCounted.size} of ${rows.size} (${f(notCounted.size.toDouble() / rows.size, 2)}). " +
                "By end reason: " + notCounted.groupBy { EndReason.nameOf(it.e.endReason) }.entries.sortedByDescending { it.value.size }
                .joinToString(", ") { "${it.key} ${it.value.size}" } + ". " +
                "Live plays that ended in `error`: ${live.count { it.e.endReason == EndReason.ERROR }} of ${live.size} " +
                "(${f(live.count { it.e.endReason == EndReason.ERROR }.toDouble() / live.size, 2)}); flagged never audible: " +
                "${rows.count { it.e.has(EventFlags.NEVER_AUDIBLE) }}.",
        )
        appendLine()
        val fracs = live.filter { it.counted && it.e.durationMs > 0 }.map { it.frac }
        val hist = IntArray(11)
        for (x in fracs) hist[minOf(10, (x * 10).toInt())]++
        appendLine("Share of the track heard, counted live plays (deciles, last bin = 100%): ${hist.joinToString(" / ")}.")
        appendLine()
        appendLine(rateTable("By origin", counted) { Origin.nameOf(it.e.origin) })
        appendLine(rateTable("By pick class", counted) { pickClass(it.e) })
        appendLine(rateTable("By start reason (live)", counted.filter { it.e.origin == Origin.LIVE }) { startName(it.e.startReason) })
        appendLine(rateTable("By surface (live)", counted.filter { it.e.origin == Origin.LIVE }) { Surface.nameOf(it.e.surface) })
        appendLine(rateTable("By arm (live)", counted.filter { it.e.origin == Origin.LIVE }) { Arm.nameOf(it.e.arm) })
        appendLine(rateTable("By route (live)", counted.filter { it.e.origin == Origin.LIVE }) { routeName(it.e.route) })
        appendLine(rateTable("By position in session (live)", counted.filter { it.e.origin == Origin.LIVE }) {
            when { it.e.posInSession == 0 -> "first"; it.e.posInSession < 5 -> "2-5"; it.e.posInSession < 15 -> "6-15"; else -> "16+" }
        })
        val skips = counted.filter { it.g.isSkip }
        val b = IntArray(4)
        for (s in skips) b[if (s.e.playedMs < 2_000) 0 else if (s.e.playedMs < 10_000) 1 else if (s.e.playedMs < 30_000) 2 else 3]++
        appendLine("Skips by time heard (counted): under 2 s ${b[0]}, 2-10 s ${b[1]}, 10-30 s ${b[2]}, 30 s to half ${b[3]} (of ${skips.size}).")
        appendLine()
    }

    // ── 3. brain picks vs the listener's own ───────────────────────

    private fun picks(rows: List<Row>): String = buildString {
        appendLine("## 3. Brain picks against the listener's own picks")
        appendLine()
        val live = rows.filter { it.counted && it.e.origin == Origin.LIVE }
        fun cmp(title: String, a: (Row) -> Boolean, bSel: (Row) -> Boolean, metric: (Row) -> Boolean = { it.finished }) {
            val pool = live.filter { a(it) || bSel(it) }
            val na = pool.count(a)
            val nb = pool.count(bSel)
            val ci = sessionBoot(pool, { it.group }, { s ->
                val x = s.filter(a)
                val y = s.filter(bSel)
                if (x.isEmpty() || y.isEmpty()) Double.NaN else x.count(metric).toDouble() / x.size - y.count(metric).toDouble() / y.size
            })
            appendLine("| $title | $na | ${wilson(pool.filter(a).count(metric), na)} | $nb | ${wilson(pool.filter(bSel).count(metric), nb)} | $ci |")
        }
        appendLine("| comparison (A vs B) | A plays | A rate | B plays | B rate | A - B, 95% CI over sessions |")
        appendLine("|---|---|---|---|---|---|")
        val brain = { r: Row -> isBrain(r.e) }
        val own = { r: Row -> isOwn(r.e) }
        val ownTagged = { r: Row -> isOwn(r.e) && r.e.surface != Surface.UNKNOWN }
        cmp("finish: brain picks vs own picks", brain, own)
        cmp("finish: brain picks vs own picks (surface tagged)", brain, ownTagged)
        val auto = { r: Row -> r.e.startReason == StartReason.AUTO_ADVANCE || r.e.startReason == StartReason.AUTOPLAY }
        cmp("finish, auto-started only: brain vs own", { brain(it) && auto(it) }, { own(it) && auto(it) })
        val tap = { r: Row -> r.e.startReason == StartReason.TAP }
        cmp("finish, tapped only: brain vs own", { brain(it) && tap(it) }, { own(it) && tap(it) })
        cmp("finish: arm RADIO vs FAV/DEEP/ARTIST", { it.e.arm == Arm.RADIO }, { brain(it) && it.e.arm != Arm.RADIO })
        cmp("early skip: brain picks vs own picks", brain, own) { it.early }
        appendLine()
        appendLine("Arm bandit priors (5.10, mean `r` of the Beta prior) against the observed mean `r` of counted live plays from that arm:")
        appendLine()
        appendLine("| arm | prior mean | plays | observed mean r | observed finish share |")
        appendLine("|---|---|---|---|---|")
        val prior = mapOf(Arm.FAV to 0.7, Arm.DEEP to 0.5, Arm.BACK to 0.6, Arm.RADIO to 0.4, Arm.SIM to 0.3, Arm.ARTIST to 0.5, Arm.NEW to 0.5, Arm.EDGE to 0.2, Arm.ASK to 0.4)
        for ((arm, rs) in live.filter { it.e.arm != Arm.NONE }.groupBy { it.e.arm }.entries.sortedBy { it.key }) {
            val ci = sessionBoot(rs, { it.group }, { s -> s.sumOf { it.g.r } / s.size })
            appendLine("| ${Arm.nameOf(arm)} | ${prior[arm]} | ${rs.size} | $ci | ${wilson(rs.count { it.finished }, rs.size)} |")
        }
        appendLine()
    }

    // ── 2. the finish scorer ─────────────────────────────────────────

    class Pred(
        val e: PlayEvent, val group: Long, val fin: Boolean,
        val prior: Double, val learned: Double, val artist: Double, val trackDone: Double, val p0: Double, val served: Boolean,
    )

    class ReplayOut(val preds: List<Pred>, val matches: Boolean, val run: LearnReplay.Result?)

    /** [LearnReplay.run]'s loop, step for step, recording what each prediction was about and two baselines beside it. */
    fun replay(events: List<PlayEvent>, trust: Reward.Trust = Reward.Trust.DEFAULT): ReplayOut {
        val nowMs = events.last().startedAtMs + 3_600_000L
        val gs = groups(events)
        val affinity = Affinity.State()
        Replay.applyFacts(affinity, LibraryFacts.EMPTY)
        val tracker = GradeTracker(affinity.completions, trust)
        var session = SessionState()
        var model: com.theveloper.pixelplay.brain.RankerModel? = null
        val x = DoubleArray(Ranker.D)
        val out = ArrayList<Pred>()
        for ((i, e) in events.withIndex()) {
            val t = if (e.startedAtMs > nowMs) nowMs else e.startedAtMs
            val day = LearnReplay.dayOf(e, t)
            if (Session.isExpired(session, t)) session = SessionState()
            Session.begin(session, t, e.startReason)
            val g = tracker.grade(e)
            val m = model ?: Ranker.newModel(day).also { model = it }
            val p0 = Affinity.p0(affinity, t)
            val served = LearnReplay.vectorOf(e, false, affinity, session, t, p0, x)
            val bias = Ranker.biasOf(p0)
            Ranker.forget(m, day)
            if (LearnReplay.isGradedLabel(e, g)) {
                out.add(
                    Pred(
                        e, gs[i], g.r >= 1.0, Ranker.predictPrior(x, p0), Ranker.predict(m, x, bias),
                        Eval.ARTIST_RATE.score(e, affinity, t), (affinity.completions[e.rid] ?: 0).toDouble(), p0, served,
                    ),
                )
            }
            when (e.origin) {
                Origin.IMPORT_SPOTIFY -> x[LearnReplay.ORIGIN_BASE] = 1.0
                Origin.IMPORT_YTM -> x[LearnReplay.ORIGIN_BASE + 1] = 1.0
                Origin.MIGRATED_HISTORY -> x[LearnReplay.ORIGIN_BASE + 2] = 1.0
            }
            Ranker.applyEvent(m, x, g.r, g.c, bias, day, e.eventId)
            val novel = !Affinity.isHeard(affinity, Family.TRACK, e.rid)
            Affinity.applyEvent(affinity, e, g, t)
            Session.apply(session, e, g, novel)
        }
        if (trust !== Reward.Trust.DEFAULT) return ReplayOut(out, true, null)
        val engine = LearnReplay.run(events.iterator(), LibraryFacts.EMPTY, nowMs, emptySet(), events.last().tzOffsetMin.let { if (it == PlayEvent.TZ_UNKNOWN) 0 else it })
        val p = engine.predictions
        var same = p.size == out.size
        if (same) for (k in out.indices) if (p.prior[k] != out[k].prior || p.learned[k] != out[k].learned || p.finished[k] != out[k].fin) same = false
        return ReplayOut(out, same, engine)
    }

    private fun ll(ps: List<Pred>, sel: (Pred) -> Double): Double =
        if (ps.isEmpty()) Double.NaN else ps.sumOf { Metrics.ll(sel(it), it.fin) } / ps.size

    private fun auc(ps: List<Pred>, sel: (Pred) -> Double): Double {
        if (ps.none { it.fin } || ps.all { it.fin }) return Double.NaN
        return Metrics.auc(DoubleArray(ps.size) { sel(ps[it]) }, BooleanArray(ps.size) { ps[it].fin })
    }

    private fun scorerTable(title: String, ps: List<Pred>): String = buildString {
        val fin = ps.count { it.fin }
        appendLine("**$title**: ${ps.size} graded plays (${fin} finished, ${ps.size - fin} skipped) in ${ps.map { it.group }.distinct().size} sessions")
        appendLine()
        if (ps.size < 10) { appendLine("Too few plays."); appendLine(); return@buildString }
        appendLine("| scorer | log-loss, 95% CI over sessions | AUC, 95% CI over sessions |")
        appendLine("|---|---|---|")
        val scorers = listOf<Pair<String, (Pred) -> Double>>(
            "prior M0 (what ships today)" to { p: Pred -> p.prior },
            "learned (replay)" to { p: Pred -> p.learned },
            "artist-rate baseline" to { p: Pred -> p.artist },
            "base rate p0 alone" to { p: Pred -> p.p0 },
            "past completions of the track" to { p: Pred -> p.trackDone / (1.0 + p.trackDone) },
        )
        for ((name, sel) in scorers) {
            val l = sessionBoot(ps, { it.group }, { s -> ll(s, sel) })
            val a = sessionBoot(ps, { it.group }, { s -> auc(s, sel) })
            appendLine("| $name | $l | $a |")
        }
        val dl = sessionBoot(ps, { it.group }, { s -> ll(s) { it.prior } - ll(s) { it.learned } })
        val da = sessionBoot(ps, { it.group }, { s -> auc(s) { it.learned } - auc(s) { it.prior } })
        val dpa = sessionBoot(ps, { it.group }, { s -> auc(s) { it.prior } - auc(s) { it.artist } })
        appendLine()
        appendLine("Learned vs prior: log-loss gain $dl (positive = learned better); AUC learned minus prior $da. Prior minus artist-rate AUC: $dpa.")
        appendLine(
            "Calibration: observed finish share ${f(fin.toDouble() / ps.size, 3)}, mean prior p ${f(ps.sumOf { it.prior } / ps.size, 3)}, " +
                "mean learned p ${f(ps.sumOf { it.learned } / ps.size, 3)}.",
        )
        appendLine()
    }

    private fun scorer(events: List<PlayEvent>): String = buildString {
        appendLine("## 2. The finish scorer on real labels")
        appendLine()
        val r = replay(events)
        val ps = r.preds
        appendLine(
            "Replay = `LearnReplay.run` step for step (served vectors used for the ${ps.count { it.served }} graded plays that carry one; " +
                "favourites unknown to the export, so feature 8 is 0 elsewhere). Bit-equal to `LearnReplay.run`: ${r.matches}. " +
                "Prequential: every play is predicted before it is learned from.",
        )
        appendLine()
        appendLine(scorerTable("All graded plays, prequential", ps))
        appendLine(scorerTable("Live plays only", ps.filter { it.e.origin == Origin.LIVE }))
        val cut = ps.size - (ps.size * Replayer.HOLD_OUT).toInt()
        appendLine(scorerTable("Last 30% of graded plays", ps.subList(cut, ps.size)))
        appendLine(scorerTable("Own picks (live)", ps.filter { isOwn(it.e) }))
        appendLine(scorerTable("Brain picks (served vector)", ps.filter { isBrain(it.e) }))
        val t6 = LearnReplay.test6(r.run!!.predictions)
        appendLine(
            "**Test 6** (`LearnReplay.test6`): ${t6.plays} graded plays (needs ${LearnReplay.TEST6_MIN_PLAYS}): enough ${t6.enoughPlays}, " +
                "log-loss prior ${f(t6.logLossPrior)} vs learned ${f(t6.logLossLearned)}, improvement ${f(100 * t6.improvement, 1)}% " +
                "[gain interval ${f(t6.gainLow)}, ${f(t6.gainHigh)}], passes ${t6.passes}.",
        )
        appendLine()
        appendLine("**Trust and skip-strength variants** (learned model, all graded plays; labels are the same under every variant, only weights change):")
        appendLine()
        appendLine("| variant | learned log-loss | learned AUC | gain over shipped, 95% CI over sessions |")
        appendLine("|---|---|---|---|")
        val variants = listOf(
            "shipped" to Reward.Trust.DEFAULT,
            "2026-11-25 ListenBrainz candidate (own skip 1.5, passive12 0.5, h half 0.4)" to Reward.Trust(ownSkipped = 1.5, passive12 = 0.5, hUnderHalf = 0.4),
            "own skip 1.0 (= engine skip)" to Reward.Trust(ownSkipped = 1.0),
            "engine skip 0.6 (= own skip)" to Reward.Trust(engineSkipped = 0.6),
            "engine kept 1.0 (= own kept)" to Reward.Trust(engineKept = 1.0),
            "no streak / quick-skip discount" to Reward.Trust(streakFactor = 1.0, quickSkipFactor = 1.0),
            "flat h (1.0 / 1.0 / 1.0)" to Reward.Trust(hUnder30 = 1.0, hUnderHalf = 1.0),
        )
        val base = ps
        for ((name, t) in variants) {
            val v = if (t === Reward.Trust.DEFAULT) ps else replay(events, t).preds
            val paired = v.indices.map { Triple(base[it], v[it], base[it].group) }
            val gain = sessionBoot(paired, { it.third }, { s -> s.sumOf { Metrics.ll(it.first.learned, it.first.fin) - Metrics.ll(it.second.learned, it.second.fin) } / s.size })
            appendLine("| $name | ${f(ll(v) { it.learned })} | ${f(auc(v) { it.learned })} | ${if (t === Reward.Trust.DEFAULT) "-" else gain.toString()} |")
        }
        appendLine()
    }

    // ── 4. the shipped constants against this data ─────────────────

    private fun constants(rows: List<Row>): String = buildString {
        appendLine("## 4. Shipped constants against this data")
        appendLine()
        val live = rows.filter { it.e.origin == Origin.LIVE }
        val counted = live.filter { it.counted }
        // Later completion of a skipped track: is a skip "not now" or "not for me"?
        val laterDone = HashMap<Int, Boolean>()
        val idx = rows.withIndex().associate { it.value to it.index }
        for ((i, r) in rows.withIndex()) {
            if (!r.g.isSkip || !r.counted) continue
            laterDone[i] = (i + 1 until rows.size).any { rows[it].e.rid == r.e.rid && rows[it].finished }
        }
        appendLine("**Skips later finished** (the same track completed later in the export; the 4.3 trust split says an own skip is more often 'not now'):")
        appendLine()
        appendLine("| skip of | skips | later finished |")
        appendLine("|---|---|---|")
        fun line(name: String, sel: (Row) -> Boolean) {
            val s = rows.filter { it.g.isSkip && it.counted && sel(it) }
            appendLine("| $name | ${s.size} | ${wilson(s.count { laterDone[idx.getValue(it)] == true }, s.size)} |")
        }
        line("own pick (live)") { isOwn(it.e) }
        line("engine pick (live, engine surface)") { it.e.origin == Origin.LIVE && Reward.isEngineSurface(it.e.surface) }
        line("heard under 10 s (h 1.0)") { it.e.playedMs < 10_000 }
        line("heard 10-30 s (h 0.6)") { it.e.playedMs in 10_000 until 30_000 }
        line("heard 30 s to half (h 0.2)") { it.e.playedMs >= 30_000 }
        appendLine()
        // Session contagion: after a skip of each strength, is the next counted play in the same session skipped?
        appendLine("**What follows a skip in the same session** (next counted live play), by the skip's strength `h`:")
        appendLine()
        appendLine("| previous play | pairs | next skipped | next finished |")
        appendLine("|---|---|---|---|")
        val bySess = counted.groupBy { it.e.sessionId }.values
        val pairs = HashMap<String, MutableList<Row>>()
        for (s in bySess) for (k in 1 until s.size) {
            val prev = s[k - 1]
            val key = if (prev.finished) "a completion" else if (!prev.g.isSkip) "neither" else if (prev.g.h >= 1.0) "skip h 1.0 (< 10 s)" else if (prev.g.h >= 0.6) "skip h 0.6 (10-30 s)" else "skip h 0.2 (30 s - half)"
            pairs.getOrPut(key) { ArrayList() }.add(s[k])
        }
        for ((k, v) in pairs.entries.sortedBy { it.key }) appendLine("| $k | ${v.size} | ${wilson(v.count { it.g.isSkip }, v.size)} | ${wilson(v.count { it.finished }, v.size)} |")
        appendLine()
        val maxPassive = live.maxOfOrNull { it.e.passiveRun } ?: 0
        appendLine(
            "**passiveRun**: max ${maxPassive}; completions with passiveRun >= 6: ${live.count { it.finished && it.e.passiveRun >= 6 }}, >= 12: " +
                "${live.count { it.finished && it.e.passiveRun >= 12 }}. Finish share at passiveRun 0: " +
                "${wilson(counted.count { it.e.passiveRun == 0 && it.finished }, counted.count { it.e.passiveRun == 0 })}, at >= 1: " +
                "${wilson(counted.count { it.e.passiveRun >= 1 && it.finished }, counted.count { it.e.passiveRun >= 1 })}.",
        )
        val noDiscount = grade(rows.map { it.e }, Reward.Trust(streakFactor = 1.0, quickSkipFactor = 1.0))
        val streak = rows.indices.count { rows[it].g.isSkip && rows[it].counted && rows[it].g.c < noDiscount[it].g.c }
        appendLine(
            "**Streak / quick-skip discounts** (c x 0.3 for a streak of 3+ skips within 60 s, or a sub-2 s skip right after one): " +
                "they fired on ${streak} of ${rows.count { it.g.isSkip && it.counted }} counted skips.",
        )
        appendLine(
            "**Prev**: plays ended by `prev` ${live.count { it.e.endReason == EndReason.PREV }} (c x 0.3); started by `prev` " +
                "${live.count { it.e.startReason == StartReason.PREV }}, their finish share ${wilson(counted.count { it.e.startReason == StartReason.PREV && it.finished }, counted.count { it.e.startReason == StartReason.PREV })}.",
        )
        val mid = counted.count { !it.finished && !it.g.isSkip && it.e.durationMs > 0 && it.frac >= 0.5 }
        appendLine(
            "**Completion rule** (r = 1 at 80% heard): counted live plays ended between half and 80% without being a skip: $mid; " +
                "ended at 80-99% by next/pickedOther (graded finished): ${counted.count { it.finished && it.e.endReason != EndReason.TRACK_DONE }}.",
        )
        appendLine()
    }

    fun report(events: List<PlayEvent>): String = buildString {
        val rows = grade(events)
        appendLine("# The brain on the owner's export (local only, never committed)")
        appendLine()
        appendLine("One listener, ${events.size} events. Small n: every interval below is wide, and one listener says nothing about anyone else.")
        appendLine("Intervals: Wilson for single shares; otherwise 95% percentile intervals over $RESAMPLES resampled sessions.")
        appendLine()
        append(shape(rows))
        append(scorer(events))
        append(picks(rows))
        append(constants(rows))
        append(gaps(rows))
    }

    // ── 5. what this export cannot measure ──────────────────────────

    private fun gaps(rows: List<Row>): String = buildString {
        val served = rows.filter { isBrain(it.e) }
        appendLine("## 5. What the export lacks")
        appendLine()
        appendLine(
            "Recorder fields on the ${served.size} brain picks: pServedQ > 0 on ${served.count { it.e.pServedQ > 0 }}, servedX on " +
                "${served.count { it.e.servedX != null }}, modelVersion > 0 on ${served.count { it.e.modelVersion > 0 }}, retrQ >= 0 on " +
                "${rows.count { it.e.retrQ >= 0 }} rows, radioRank > 0 on ${rows.count { it.e.radioRank > 0 }} rows, otherAids on " +
                "${rows.count { it.e.otherAids.isNotEmpty() }} rows.",
        )
        appendLine()
        appendLine(
            "Not measurable from play-events.jsonl alone: tag / genre / decade features and next-genre hit (track DNA lives in brain.db), " +
                "favourites (feature 8 is 0 in the replay except where a served vector carries it), playlist membership, islands, graph and " +
                "context weights, and anything about choice (what was shown and not played: no impressions). Proposed additive export files, " +
                "same hashed ids: `track-facts.jsonl` {rid, primaryAid, durationMs, source (n/s/y), liked, inLibrary, playlistCount, " +
                "tags: [[atlasId, w]] top 5, decade}; `impressions.jsonl` {surface, surfaceId, recId, slot, rid, arm, shownAtMs, pServedQ, " +
                "played}; and `pServedQ` actually written on served picks (BrainEventRecorder leaves it 0).",
        )
        appendLine()
    }

    fun run(path: String, root: File) {
        val events = load(path)
        require(events.isNotEmpty()) { "no events in the export" }
        val text = report(events)
        val out = File(File(root, "cache"), "RESULTS-owner.md")
        out.parentFile.mkdirs()
        out.writeText(text)
        println(text)
        System.err.println("wrote ${out.path}")
    }
}
