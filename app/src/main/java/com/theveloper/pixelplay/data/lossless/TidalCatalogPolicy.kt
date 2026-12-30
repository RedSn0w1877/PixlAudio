package com.theveloper.pixelplay.data.lossless

import com.google.gson.JsonElement
import com.google.gson.JsonParser

/** What one catalogue answer means for the song being looked up, and for Tidal as a whole. */
enum class TidalVerdict {
    OK,

    /** About this song only (not in this country, not in this quality, unknown): try the next option. */
    SONG_UNAVAILABLE,
    TOKEN_REJECTED,
    RATE_LIMITED,
    SERVER_TROUBLE,

    /** Refused before reaching Tidal's own service (its edge answers with a web page, not JSON). */
    BLOCKED;

    companion object {
        /** Tidal answers playback refusals with HTTP 401 too; these sub-codes tell them from a bad login. */
        private val PLAYBACK_SUB_STATUS = 4_000..4_999

        fun of(status: Int, body: String): TidalVerdict = when {
            status in 200..299 -> if (body.isBlank()) SERVER_TROUBLE else OK
            status == 401 -> if (subStatus(body) in PLAYBACK_SUB_STATUS) SONG_UNAVAILABLE else TOKEN_REJECTED
            status == 403 -> if (isJsonObject(body)) SONG_UNAVAILABLE else BLOCKED
            status == 429 -> RATE_LIMITED
            status in 400..499 -> SONG_UNAVAILABLE
            else -> SERVER_TROUBLE
        }

        private fun subStatus(body: String): Int = parse(body)
            ?.takeIf(JsonElement::isJsonObject)?.asJsonObject
            ?.let { it.get("subStatus") ?: it.get("sub_status") }
            ?.takeIf(JsonElement::isJsonPrimitive)?.asString?.trim()?.toIntOrNull() ?: 0

        private fun isJsonObject(body: String): Boolean = parse(body)?.isJsonObject == true

        private fun parse(body: String): JsonElement? = runCatching { JsonParser.parseString(body) }.getOrNull()
    }
}

/**
 * How long to leave Tidal alone after trouble: short after one dropped connection, longer when it
 * keeps happening, so a network that never lets Tidal through doesn't cost every song a wait.
 * [networkKey] tells one network from another: what went wrong on the last one says nothing about this one.
 */
class TidalPause(
    private val now: () -> Long,
    private val networkKey: () -> Any? = { null },
    private val firstMs: Long = FIRST_MS,
    private val longestMs: Long = LONGEST_MS,
) {
    /** Tidal asked for it (busy, blocked). */
    private var holdUntilMs = 0L
    private var troubleUntilMs = 0L
    private var troubles = 0
    private var troubledNetwork: Any? = null

    /** Answers Tidal has given so far, whatever they said. */
    @get:Synchronized
    var answers = 0
        private set

    @Synchronized
    fun isActive(): Boolean {
        val nowMs = now()
        if (nowMs < holdUntilMs) return true
        if (nowMs >= troubleUntilMs) return false
        if (networkKey() == troubledNetwork) return true
        troubles = 0
        troubleUntilMs = 0L
        return false
    }

    @Synchronized
    fun afterTrouble() {
        val network = networkKey()
        if (network != troubledNetwork) troubles = 0
        troubledNetwork = network
        troubles = (troubles + 1).coerceAtMost(MAX_TROUBLES)
        troubleUntilMs = maxOf(troubleUntilMs, now() + (firstMs shl (troubles - 1)).coerceAtMost(longestMs))
    }

    @Synchronized
    fun hold(durationMs: Long) {
        holdUntilMs = maxOf(holdUntilMs, now() + durationMs)
    }

    @Synchronized
    fun afterSuccess() {
        answers++
        troubles = 0
    }

    @Synchronized
    fun reset() {
        troubles = 0
        holdUntilMs = 0L
        troubleUntilMs = 0L
    }

    private companion object {
        const val FIRST_MS = 15_000L
        const val LONGEST_MS = 10 * 60_000L
        const val MAX_TROUBLES = 7
    }
}
