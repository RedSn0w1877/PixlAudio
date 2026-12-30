package com.theveloper.pixelplay.data.social.web

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.Instant
import java.time.OffsetDateTime
import java.util.Base64
import java.util.zip.GZIPInputStream

/** What one friend plays (or last played), exactly as Spotify's listening-activity service says it. */
data class FriendActivity(
    val username: String,
    /** Usually `spotify:track:…`; an episode or a local file has no track id. */
    val entityUri: String?,
    val contextUri: String?,
    val isPlaying: Boolean,
    /** When Spotify stamped it (epoch ms, Spotify's clock); null when it didn't say. */
    val timestampMs: Long?,
) {
    val trackId: String? get() = SpotifyIds.trackId(entityUri)
}

/** One answer of `listening-activity/v1/feed`. */
data class ParsedFeed(
    val activities: List<FriendActivity>,
    /** People Spotify listed without anything they play: they don't share it. */
    val withoutActivity: Int = 0,
    /** Entries in a shape this doesn't know. */
    val unreadable: Int = 0,
)

/** One answer of `listening-activity/v1/subscribe`. */
data class ParsedSubscription(val activities: List<FriendActivity>, val expiresAtMs: Long?)

/**
 * Reads Spotify's listening-activity JSON. It is protobuf written as JSON, so a field at its
 * default is simply missing: no `isPlaying` means not playing, and `{}` is a valid, empty feed.
 * An answer that isn't that service's at all (an error page, a new shape) reads as null, so it is
 * never mistaken for "nobody is listening". Pure.
 */
object ListeningActivityParser {

    fun parseFeed(json: String): ParsedFeed? {
        val root = objectOf(json) ?: return null
        val listed = root.get("entities")
        if (listed != null && !listed.isJsonNull && !listed.isJsonArray) return null
        if (listed == null && root.size() > 0) return null
        val entries = (listed as? JsonArray) ?: JsonArray()
        val byUser = LinkedHashMap<String, FriendActivity>()
        val silent = HashSet<String>()
        var unreadable = 0
        for (element in entries) {
            val entry = element as? JsonObject
            val people = listOfNotNull(entry?.child("userEntity", "user_entity"), entry?.child("followEntity", "follow_entity"))
            // Somebody can be listed both ways: take the side that says what they play.
            val person = people.firstOrNull { it.child("activity") != null } ?: people.firstOrNull()
            val username = SpotifyIds.username(person?.text("uri"))
            if (person == null || username == null) {
                unreadable++
                continue
            }
            val activity = person.child("activity")?.let { activityOf(username, it) }
            if (activity == null) silent += username else keepNewest(byUser, activity)
        }
        if (entries.size() > 0 && unreadable == entries.size()) return null
        return ParsedFeed(byUser.values.toList(), silent.count { it !in byUser }, unreadable)
    }

    /** A push from `hm://listening-activity/`: `{username, activity: {uri, isPlaying, timestamp, contextUri}}`. */
    fun parsePush(json: String): FriendActivity? = objectOf(json)?.let(::namedActivity)

    fun parseSubscription(json: String): ParsedSubscription? {
        val root = objectOf(json) ?: return null
        val activities = (root.get("activities") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::namedActivity) }
        return ParsedSubscription(activities, timeMs(root.first("subscriptionExpirationTimestamp", "subscription_expiration_timestamp")))
    }

    private fun namedActivity(entry: JsonObject): FriendActivity? {
        val username = entry.text("username")?.takeIf { it.isNotBlank() } ?: return null
        return entry.child("activity")?.let { activityOf(username, it) }
    }

    private fun activityOf(username: String, activity: JsonObject): FriendActivity? {
        val uri = activity.text("entityUri", "entity_uri", "uri")?.takeIf { it.isNotBlank() } ?: return null
        return FriendActivity(
            username = username,
            entityUri = uri,
            contextUri = activity.text("contextUri", "context_uri")?.takeIf { it.isNotBlank() },
            isPlaying = truthy(activity.first("isPlaying", "is_playing")),
            timestampMs = timeMs(activity.get("timestamp")),
        )
    }

    private fun keepNewest(byUser: MutableMap<String, FriendActivity>, activity: FriendActivity) {
        val known = byUser[activity.username]
        if (known == null || (activity.timestampMs ?: 0L) > (known.timestampMs ?: 0L)) byUser[activity.username] = activity
    }

    /** ISO text, `{seconds, nanos}` (seconds may be text), or epoch seconds/milliseconds. */
    internal fun timeMs(value: JsonElement?): Long? {
        when (value) {
            is JsonPrimitive -> {
                val text = value.asString.trim()
                text.toBigDecimalOrNull()?.toLong()?.let { number -> return epochMs(number) }
                return runCatching { Instant.parse(text).toEpochMilli() }.getOrNull()
                    ?: runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }.getOrNull()
            }
            is JsonObject -> {
                val seconds = value.text("seconds")?.toLongOrNull() ?: return null
                val nanos = value.text("nanos")?.toLongOrNull() ?: 0L
                return (seconds * 1000L + nanos / 1_000_000L).takeIf { it > 0L }
            }
            else -> return null
        }
    }

    private fun epochMs(number: Long): Long? = when {
        number <= 0L -> null
        number < SECONDS_LIMIT -> number * 1000L
        else -> number
    }

    private fun truthy(value: JsonElement?): Boolean = when {
        value !is JsonPrimitive -> false
        value.isBoolean -> value.asBoolean
        else -> value.asString.equals("true", ignoreCase = true) || value.asString == "1"
    }

    /** Below this an epoch number is in seconds (it would be the year 1973 in milliseconds). */
    private const val SECONDS_LIMIT = 100_000_000_000L
}

/** A frame from Spotify's push socket, reduced to what the friend feed uses. */
sealed interface DealerFrame {
    /** The socket's id: subscriptions are made for it. */
    data class Connected(val connectionId: String) : DealerFrame
    data class Activity(val activity: FriendActivity) : DealerFrame
    /** A pong, or a topic nobody here asked for. */
    data object Other : DealerFrame
}

/** Reads the push socket's JSON frames. Pure. */
object DealerFrames {
    const val PING = """{"type":"ping"}"""
    private const val TOPIC = "hm://listening-activity/"
    private const val MAX_PAYLOAD_BYTES = 256 * 1024

    fun parse(text: String): DealerFrame {
        val frame = objectOf(text) ?: return DealerFrame.Other
        val headers = frame.child("headers")
        headers?.entrySet()?.firstOrNull { it.key.equals("Spotify-Connection-Id", ignoreCase = true) }
            ?.value?.let { it as? JsonPrimitive }?.asString?.takeIf { it.isNotBlank() }
            ?.let { return DealerFrame.Connected(it) }
        if (frame.text("uri")?.startsWith(TOPIC) != true) return DealerFrame.Other
        val gzipped = headers?.entrySet()?.any {
            it.key.equals("Transfer-Encoding", ignoreCase = true) && (it.value as? JsonPrimitive)?.asString.equals("gzip", ignoreCase = true)
        } == true
        val payload = (frame.get("payloads") as? JsonArray)?.firstOrNull() ?: return DealerFrame.Other
        val json = runCatching { payloadText(payload, gzipped) }.getOrNull() ?: return DealerFrame.Other
        return ListeningActivityParser.parsePush(json)?.let(DealerFrame::Activity) ?: DealerFrame.Other
    }

    /** Payloads come as base64 (optionally gzipped), or as the JSON itself. */
    private fun payloadText(payload: JsonElement, gzipped: Boolean): String? = when (payload) {
        is JsonObject -> payload.toString()
        is JsonPrimitive -> {
            val text = payload.asString
            if (text.trimStart().startsWith("{")) {
                text
            } else {
                val bytes = Base64.getDecoder().decode(text)
                val plain = if (gzipped) gunzip(bytes) else bytes
                String(plain, Charsets.UTF_8)
            }
        }
        else -> null
    }

    private fun gunzip(bytes: ByteArray): ByteArray = GZIPInputStream(ByteArrayInputStream(bytes)).use { input ->
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (out.size() < MAX_PAYLOAD_BYTES) {
            val read = input.read(buffer)
            if (read < 0) break
            out.write(buffer, 0, read)
        }
        out.toByteArray()
    }
}

// ─── Small JSON helpers of this package ─────────────────────────────────────────────────────

internal fun objectOf(json: String): JsonObject? =
    runCatching { JsonParser.parseString(json) as? JsonObject }.getOrNull()

internal fun JsonObject.first(vararg names: String): JsonElement? = names.firstNotNullOfOrNull { get(it) }

internal fun JsonObject.child(vararg names: String): JsonObject? = first(*names) as? JsonObject

/** The text (or number, as text) under the first of [names] that is there. */
internal fun JsonObject.text(vararg names: String): String? = (first(*names) as? JsonPrimitive)?.asString

internal fun JsonObject.number(name: String): Long? = text(name)?.toBigDecimalOrNull()?.toLong()

internal fun JsonArray?.orEmpty(): JsonArray = this ?: JsonArray()

/** Builds a JSON object from text, numbers, booleans and other JSON; null values are left out. */
internal fun jsonOf(vararg fields: Pair<String, Any?>): JsonObject = JsonObject().apply {
    for ((name, value) in fields) when (value) {
        null -> Unit
        is JsonElement -> add(name, value)
        is Boolean -> addProperty(name, value)
        is Number -> addProperty(name, value)
        else -> addProperty(name, value.toString())
    }
}
