package com.theveloper.pixelplay.presentation.screens.coverflow

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * Where the Cover Flow shuffle lands, the pure part. The brain's two lanes (docs/brain-spec.md 5.10): with
 * probability nu (the listener's novelty appetite, the session's starting share) the discovery lane, else the
 * familiar lane; an empty lane falls through to the other. Inside a lane the item is drawn weighted by a score,
 * never uniformly. With no brain state at all (or the legacy engine) the draw is weighted by sqrt(song count) so
 * big albums come up a bit more often than singles. Tested by CoverFlowPickTest.
 */
object CoverFlowPick {

    /** An item's decayed play weight (roughly plays) at or above this counts as heard: the familiar lane. */
    const val HEARD_MIN = 1.0

    /** "Hasn't come up lately": 1 - exp(-days since its last play / this). */
    const val STALE_DAYS = 14.0

    /** Familiar score = aff^2 x (STALE_FLOOR + (1 - STALE_FLOOR) x stale) x (1 + LIKED_BONUS x min(liked, 5)). */
    const val STALE_FLOOR = 0.35
    const val LIKED_BONUS = 0.10

    /** Discovery score = (0.5 + artist aff, or 0.5 when the artist is unheard) x (1 + NEW_LIKED_BONUS x min(liked, 3)). */
    const val NEW_LIKED_BONUS = 0.15

    /** A familiar pick reads "hasn't come up in a while" from this stale value up. */
    const val AWAY_STALE = 0.6

    /** A discovery pick names the artist when the artist's affinity is at least this. */
    const val ARTIST_LIKED_AFF = 0.6

    /** What the brain knows about one item (an album, artist or playlist), from its tracks. */
    class Stats(
        val index: Int,
        /** Sum of its tracks' decayed play weights. */
        val heard: Double,
        /** Play-weighted mean affinity of its heard tracks, 0..1 (0 when unheard). */
        val aff: Double,
        /** Newest play of any of its tracks (epoch ms), 0 when never. */
        val lastMs: Long,
        /** Liked tracks in it. */
        val liked: Int,
        /** Best affinity of its artists, 0..1; negative when none of them was ever played. */
        val artistAff: Double,
        val songCount: Int,
    )

    enum class Lane { FAMILIAR, DISCOVERY, RANDOM }

    /** The one-line note under the title after a landing. */
    enum class Reason { FAVOURITE_AWAY, FAVOURITE, NEW_FROM_ARTIST, NEW, NONE }

    class Choice(val index: Int, val lane: Lane, val reason: Reason)

    fun stale(lastMs: Long, nowMs: Long): Double {
        if (lastMs <= 0L) return 1.0
        val days = max(0L, nowMs - lastMs) / 86_400_000.0
        return 1.0 - exp(-days / STALE_DAYS)
    }

    fun familiarScore(s: Stats, nowMs: Long): Double {
        val a = s.aff.coerceIn(0.0, 1.0)
        return a * a * (STALE_FLOOR + (1.0 - STALE_FLOOR) * stale(s.lastMs, nowMs)) * (1.0 + LIKED_BONUS * min(s.liked, 5))
    }

    fun discoveryScore(s: Stats): Double {
        val artist = if (s.artistAff < 0.0) 0.5 else s.artistAff.coerceIn(0.0, 1.0)
        return (0.5 + artist) * (1.0 + NEW_LIKED_BONUS * min(s.liked, 3))
    }

    fun randomWeight(songCount: Int): Double = sqrt(max(songCount, 1).toDouble())

    /** Index into [weights] drawn proportionally; -1 when they are all zero. */
    fun weighted(weights: DoubleArray, random: Random): Int {
        var total = 0.0
        for (w in weights) if (w > 0.0) total += w
        if (total <= 0.0) return -1
        var r = random.nextDouble() * total
        var lastPositive = -1
        for (i in weights.indices) {
            val w = weights[i]
            if (w <= 0.0) continue
            lastPositive = i
            r -= w
            if (r < 0.0) return i
        }
        return lastPositive
    }

    /**
     * The brain's pick among [stats] (null when it has nothing to go on), never [avoid] (the cover already in the
     * middle) unless it is the only one.
     */
    fun choose(stats: List<Stats>, nu: Double, nowMs: Long, random: Random, avoid: Int = -1): Choice? {
        val pool = if (stats.size > 1) stats.filter { it.index != avoid } else stats
        if (pool.isEmpty()) return null
        val familiar = pool.filter { it.heard >= HEARD_MIN }
        val discovery = pool.filter { it.heard < HEARD_MIN }
        if (familiar.isEmpty()) return null // the brain has heard none of it: no lanes to choose between
        val discover = discovery.isNotEmpty() && random.nextDouble() < nu.coerceIn(0.0, 1.0)
        if (discover) {
            val i = weighted(DoubleArray(discovery.size) { discoveryScore(discovery[it]) }, random)
            if (i >= 0) {
                val s = discovery[i]
                val reason = if (s.artistAff >= ARTIST_LIKED_AFF) Reason.NEW_FROM_ARTIST else Reason.NEW
                return Choice(s.index, Lane.DISCOVERY, reason)
            }
        }
        val i = weighted(DoubleArray(familiar.size) { familiarScore(familiar[it], nowMs) }, random)
        val s = if (i >= 0) familiar[i] else familiar[weighted(DoubleArray(familiar.size) { randomWeight(familiar[it].songCount) }, random)]
        val reason = if (stale(s.lastMs, nowMs) >= AWAY_STALE) Reason.FAVOURITE_AWAY else Reason.FAVOURITE
        return Choice(s.index, Lane.FAMILIAR, reason)
    }

    /** The fallback: weighted by sqrt(song count), no reason given. */
    fun chooseRandom(songCounts: IntArray, random: Random, avoid: Int = -1): Choice? {
        if (songCounts.isEmpty()) return null
        if (songCounts.size == 1) return Choice(0, Lane.RANDOM, Reason.NONE)
        val weights = DoubleArray(songCounts.size) { if (it == avoid) 0.0 else randomWeight(songCounts[it]) }
        val i = weighted(weights, random)
        return if (i < 0) null else Choice(i, Lane.RANDOM, Reason.NONE)
    }
}
