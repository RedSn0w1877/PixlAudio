package com.theveloper.pixelplay.presentation.screens.home

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringArrayResource
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.components.redesign.HomeWordplay
import kotlinx.coroutines.delay
import java.util.Calendar

/** The greeting of now, and a friendly line about the week, when something was played in it. */
@Immutable
internal data class HomeGreeting(val words: String, val week: String?)

/**
 * [HomeWordplay] picks the lines: by the time of day, by the day, and by what the listener plays over and
 * over. [weekPlays] and [topSongPlays] are the listener's real counts; null or 0 when they are not known.
 *
 * It looks at the clock every quarter of an hour, and only while Home is there.
 */
@Composable
internal fun rememberHomeGreeting(weekPlays: Int?, topSongPlays: Int): HomeGreeting {
    val now by produceState(HourOfDay.now()) {
        while (true) {
            delay(HourOfDay.untilNext())
            value = HourOfDay.now()
        }
    }
    val first = listOf(R.array.home_wp_morning_a, R.array.home_wp_afternoon_a, R.array.home_wp_evening_a, R.array.home_wp_late_a, R.array.home_wp_streak_a)
    val second = listOf(R.array.home_wp_morning_b, R.array.home_wp_afternoon_b, R.array.home_wp_evening_b, R.array.home_wp_late_b, R.array.home_wp_streak_b)
    val set = HomeWordplay.greetingSet(now.hour, topSongPlays).ordinal
    val a = stringArrayResource(first[set])
    val b = stringArrayResource(second[set])
    val words = remember(now, topSongPlays, a, b) {
        val at = HomeWordplay.greeting(now.epochDay, now.hour, topSongPlays) { minOf(a.size, b.size) }.index
        "${a[at]} ${b[at]}"
    }
    val plays = weekPlays?.takeIf { it > 0 }
    val line = intArrayOf(R.plurals.home_wp_plays_0, R.plurals.home_wp_plays_1, R.plurals.home_wp_plays_2)[HomeWordplay.subLine(now.epochDay, 3)]
    return HomeGreeting(words, if (plays == null) null else pluralStringResource(line, plays, plays))
}

private data class HourOfDay(val epochDay: Long, val hour: Int) {
    companion object {
        private const val HOUR_MS = 3_600_000L

        fun now(): HourOfDay {
            val calendar = Calendar.getInstance()
            val local = calendar.timeInMillis + calendar.get(Calendar.ZONE_OFFSET) + calendar.get(Calendar.DST_OFFSET)
            return HourOfDay(Math.floorDiv(local, 24 * HOUR_MS), calendar.get(Calendar.HOUR_OF_DAY))
        }

        /** To the next quarter of an hour: hours do not begin everywhere at the same time. */
        fun untilNext(): Long = HOUR_MS / 4 - System.currentTimeMillis() % (HOUR_MS / 4) + 50L
    }
}
