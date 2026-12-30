package com.theveloper.pixelplay.data.social.web

import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

/** Growing waits between tries, with a little randomness so phones don't all come back at once. Pure. */
class Backoff(
    private val baseMs: Long,
    private val maxMs: Long,
    /** ±this share of the wait. */
    private val jitter: Double = 0.2,
    private val random: () -> Double = Math::random,
) {
    /** The wait after [failures] failures in a row (1 = the first). */
    fun delayMs(failures: Int): Long {
        val doublings = (failures - 1).coerceIn(0, 20)
        val plain = (baseMs.toDouble() * (1L shl doublings)).coerceAtMost(maxMs.toDouble())
        val spread = 1.0 + jitter * (2.0 * random().coerceIn(0.0, 1.0) - 1.0)
        return (plain * spread).toLong().coerceIn(1L, maxMs)
    }
}

/** Spaces out tries of something that is asked for again and again until it is known. Pure. */
class SpacedTries(private val backoff: Backoff, private val now: () -> Long = System::currentTimeMillis) {
    private var failures = 0
    private var nextAtMs = Long.MIN_VALUE

    val isDue: Boolean get() = now() >= nextAtMs

    fun failed() {
        failures++
        nextAtMs = now() + backoff.delayMs(failures)
    }

    fun reset() {
        failures = 0
        nextAtMs = Long.MIN_VALUE
    }
}

/** HTTP dates and `Retry-After`. Pure. */
object HttpTimes {
    /** How long a `Retry-After` header (seconds, or an HTTP date) asks to wait; null when absent or unreadable. */
    fun retryAfterMs(header: String?, nowMs: Long): Long? {
        val text = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        text.toLongOrNull()?.let { return (it.coerceIn(0L, MAX_SECONDS)) * 1000L }
        return dateMs(text)?.let { (it - nowMs).coerceIn(0L, MAX_SECONDS * 1000L) }
    }

    fun dateMs(header: String?): Long? = header?.let {
        runCatching { ZonedDateTime.parse(it.trim(), DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
    }

    /** Never sit out more than an hour on one header. */
    private const val MAX_SECONDS = 3_600L
}
