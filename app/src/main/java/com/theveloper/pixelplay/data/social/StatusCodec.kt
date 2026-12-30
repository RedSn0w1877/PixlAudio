package com.theveloper.pixelplay.data.social

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAdjusters
import java.time.DayOfWeek

/** What one PixlAudio listener shares with friends through their status playlist. */
data class ListeningStatus(
    /** ISO week the minutes belong to, e.g. `2026W50` ([WeekKey]). */
    val weekKey: String,
    val weekMinutes: Int,
    val title: String?,
    val artist: String?,
    /** Spotify track id of [title], when known. */
    val trackId: String?,
    /** When [title] was last heard (epoch seconds): the time of writing while it plays, else when it stopped. */
    val updatedAtSec: Long,
    val isPlaying: Boolean
)

/**
 * The status playlist's description: readable for anyone who opens the playlist in Spotify, and
 * a small machine block PixlAudio reads back. Spotify caps descriptions at 300 characters and
 * HTML-escapes them on the way out.
 *
 * `🎧 Song — Artist · 734 min this week ⟦pxa1 w=2026W50 m=734 s=1765300000 p=1 t=<id>⟧`
 */
object StatusCodec {
    const val STATUS_PLAYLIST_NAME = "PixlAudio · Listening"
    const val MAX_LENGTH = 300
    private const val VERSION = "pxa1"
    private const val OPEN = "⟦"
    private const val CLOSE = "⟧"
    private const val PLAYING = "🎧 "
    private const val LAST = "Last played: "
    private const val DASH = " — "
    private const val DOT = " · "
    private const val MAX_TITLE = 80
    private const val MAX_ARTIST = 50
    private val TRACK_ID = Regex("^[0-9A-Za-z]{22}$")
    private val WEEK = Regex("^\\d{4}W\\d{2}$")

    fun isStatusPlaylist(name: String?, description: String?): Boolean =
        name == STATUS_PLAYLIST_NAME || (description != null && unescape(description).contains(OPEN + VERSION))

    fun encode(status: ListeningStatus): String {
        val machine = buildString {
            append(OPEN).append(VERSION)
            append(" w=").append(status.weekKey)
            append(" m=").append(status.weekMinutes.coerceAtLeast(0))
            append(" s=").append(status.updatedAtSec.coerceAtLeast(0))
            append(" p=").append(if (status.isPlaying) 1 else 0)
            status.trackId?.takeIf { TRACK_ID.matches(it) }?.let { append(" t=").append(it) }
            append(CLOSE)
        }
        val minutes = "${status.weekMinutes.coerceAtLeast(0)} min this week"
        var title = clean(status.title).take(MAX_TITLE)
        val artist = clean(status.artist).take(MAX_ARTIST)
        fun readable(t: String): String = when {
            t.isBlank() -> minutes
            else -> (if (status.isPlaying) PLAYING else LAST) + t + (if (artist.isNotBlank()) DASH + artist else "") + DOT + minutes
        }
        var text = readable(title) + " " + machine
        while (text.length > MAX_LENGTH && title.isNotEmpty()) {
            title = title.dropLast((text.length - MAX_LENGTH).coerceAtLeast(1)).trimEnd()
            text = readable(if (title.isEmpty()) "" else "$title…") + " " + machine
        }
        return text
    }

    /** Null when the description holds no PixlAudio status (or a malformed one). */
    fun decode(rawDescription: String?): ListeningStatus? {
        val description = unescape(rawDescription ?: return null)
        val start = description.indexOf(OPEN + VERSION)
        if (start < 0) return null
        val end = description.indexOf(CLOSE, start)
        if (end < 0) return null
        val fields = description.substring(start + OPEN.length + VERSION.length, end)
            .trim().split(' ')
            .mapNotNull { part -> part.split('=', limit = 2).takeIf { it.size == 2 }?.let { it[0] to it[1] } }
            .toMap()
        val week = fields["w"]?.takeIf { WEEK.matches(it) } ?: return null
        val minutes = fields["m"]?.toIntOrNull()?.takeIf { it >= 0 } ?: return null
        val updated = fields["s"]?.toLongOrNull() ?: 0L
        val playing = fields["p"] == "1"
        val trackId = fields["t"]?.takeIf { TRACK_ID.matches(it) }

        var title: String? = null
        var artist: String? = null
        val readable = description.substring(0, start).trim()
        val body = when {
            readable.startsWith(PLAYING.trim()) -> readable.removePrefix(PLAYING.trim()).trim()
            readable.startsWith(LAST) -> readable.removePrefix(LAST)
            else -> null
        }
        if (body != null) {
            val dot = body.lastIndexOf(DOT)
            val song = if (dot >= 0) body.substring(0, dot) else body
            val dash = song.indexOf(DASH)
            if (dash >= 0) {
                title = song.substring(0, dash).trim().ifBlank { null }
                artist = song.substring(dash + DASH.length).trim().ifBlank { null }
            } else {
                title = song.trim().ifBlank { null }
            }
        }
        return ListeningStatus(week, minutes, title, artist, trackId, updated, playing)
    }

    /** The separators are reserved: a title can't contain them. */
    private fun clean(value: String?): String =
        value.orEmpty()
            .replace(OPEN, "").replace(CLOSE, "")
            .replace("—", "-").replace("·", "-")
            .replace(Regex("\\s+"), " ")
            .trim()

    /** Spotify returns descriptions HTML-escaped. */
    internal fun unescape(value: String): String =
        value.replace("&quot;", "\"")
            .replace("&#x27;", "'").replace("&#39;", "'")
            .replace("&#x2F;", "/").replace("&#47;", "/")
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&amp;", "&")
}

/** ISO weeks, Monday 00:00 local time — the same week the Stats screen uses. */
object WeekKey {
    fun of(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val date = Instant.ofEpochMilli(epochMs).atZone(zone)
        val year = date.get(IsoFields.WEEK_BASED_YEAR)
        val week = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        return "%04dW%02d".format(year, week)
    }

    /** Monday 00:00 of the week holding [epochMs]. */
    fun startOf(epochMs: Long, zone: ZoneId = ZoneId.systemDefault()): Long {
        val start: ZonedDateTime = Instant.ofEpochMilli(epochMs).atZone(zone).toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            .atStartOfDay(zone)
        return start.toInstant().toEpochMilli()
    }
}
