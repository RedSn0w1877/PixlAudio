package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.GZIPOutputStream
import org.junit.jupiter.api.Test

class ListeningActivityTest {

    // ─── Ids ─────────────────────────────────────────────────────────────────────────────

    @Test
    fun `a base62 id becomes its 32-digit gid`() {
        // The pair the live metadata service confirmed.
        assertThat(SpotifyIds.gid("4iV5W9uYEdYUVa79Axb7Rh")).isEqualTo("8d745cb8532a41179f6f2353d89fc2fb")
        assertThat(SpotifyIds.gid("0000000000000000000001")).isEqualTo("0".repeat(31) + "1")
    }

    @Test
    fun `what isn't an id has no gid`() {
        assertThat(SpotifyIds.gid("")).isNull()
        assertThat(SpotifyIds.gid("4iV5W9uYEdYUVa79Axb7R")).isNull()
        assertThat(SpotifyIds.gid("4iV5W9uYEdYUVa79Axb7R-")).isNull()
        assertThat(SpotifyIds.gid("Z".repeat(22))).isNull() // larger than 128 bits
    }

    @Test
    fun `usernames are read out of their URI`() {
        assertThat(SpotifyIds.username("spotify:user:alice.k")).isEqualTo("alice.k")
        assertThat(SpotifyIds.username("spotify:user:j%C3%B6rg")).isEqualTo("jörg")
        assertThat(SpotifyIds.username("spotify:user:a+b")).isEqualTo("a+b")
        assertThat(SpotifyIds.username("spotify:user:100%")).isEqualTo("100%")
        assertThat(SpotifyIds.username("spotify:artist:x")).isNull()
        assertThat(SpotifyIds.username("spotify:user:")).isNull()
        assertThat(SpotifyIds.trackId("spotify:episode:4iV5W9uYEdYUVa79Axb7Rh")).isNull()
    }

    // ─── The feed ────────────────────────────────────────────────────────────────────────

    @Test
    fun `reads follows and chats, with both kinds of time`() {
        val feed = ListeningActivityParser.parseFeed(
            """
            {"entities":[
              {"followEntity":{"uri":"spotify:user:alice","activity":{"entityUri":"spotify:track:4iV5W9uYEdYUVa79Axb7Rh",
                 "contextUri":"spotify:playlist:37i9dQZF1DXcBWIGoYBM5M","isPlaying":true,"timestamp":"2026-12-22T21:11:00.500Z"}}},
              {"userEntity":{"uri":"spotify:user:bob","activity":{"entityUri":"spotify:track:4iV5W9uYEdYUVa79Axb7Rh",
                 "timestamp":{"seconds":"1797992000","nanos":250000000}}}}
            ]}
            """
        )!!
        val (alice, bob) = feed.activities
        assertThat(alice.username).isEqualTo("alice")
        assertThat(alice.isPlaying).isTrue()
        assertThat(alice.trackId).isEqualTo("4iV5W9uYEdYUVa79Axb7Rh")
        assertThat(alice.contextUri).isEqualTo("spotify:playlist:37i9dQZF1DXcBWIGoYBM5M")
        assertThat(alice.timestampMs).isEqualTo(java.time.Instant.parse("2026-12-22T21:11:00.500Z").toEpochMilli())
        assertThat(bob.isPlaying).isFalse() // left out: the default
        assertThat(bob.timestampMs).isEqualTo(1_797_992_000_250L)
    }

    @Test
    fun `an empty feed is an answer, garbage is not`() {
        assertThat(ListeningActivityParser.parseFeed("""{"entities":[]}""")).isEqualTo(ParsedFeed(emptyList()))
        assertThat(ListeningActivityParser.parseFeed("{}")).isEqualTo(ParsedFeed(emptyList()))
        assertThat(ListeningActivityParser.parseFeed("")).isNull()
        assertThat(ListeningActivityParser.parseFeed("<html>Sign in to Wi-Fi</html>")).isNull()
        assertThat(ListeningActivityParser.parseFeed("""{"error":{"status":400}}""")).isNull()
        assertThat(ListeningActivityParser.parseFeed("""{"entities":"soon"}""")).isNull()
        assertThat(ListeningActivityParser.parseFeed("""{"entities":[{"somethingNew":{}}]}""")).isNull()
    }

    @Test
    fun `odd entries don't cost the good ones`() {
        val feed = ListeningActivityParser.parseFeed(
            """
            {"entities":[
              {"followEntity":{"uri":"spotify:user:quiet"}},
              {"followEntity":{"uri":"spotify:user:blank","activity":{}}},
              {"followEntity":{"uri":"spotify:artist:nope","activity":{"entityUri":"spotify:track:x"}}},
              null, 7,
              {"followEntity":{"uri":"spotify:user:pod","activity":{"entityUri":"spotify:episode:512ojhOuo1ktJprKbVcKyQ","isPlaying":true}}}
            ]}
            """
        )!!
        assertThat(feed.activities.map { it.username }).containsExactly("pod")
        assertThat(feed.activities[0].trackId).isNull()
        assertThat(feed.activities[0].timestampMs).isNull()
        assertThat(feed.withoutActivity).isEqualTo(2)
        assertThat(feed.unreadable).isEqualTo(3)
    }

    @Test
    fun `someone listed twice counts once, with the newer song`() {
        val feed = ListeningActivityParser.parseFeed(
            """
            {"entities":[
              {"userEntity":{"uri":"spotify:user:al","activity":{"entityUri":"spotify:track:old","timestamp":1797992000000}}},
              {"followEntity":{"uri":"spotify:user:al","activity":{"entityUri":"spotify:track:new","timestamp":1797992600}}},
              {"userEntity":{"uri":"spotify:user:bo"},"followEntity":{"uri":"spotify:user:bo","activity":{"entityUri":"spotify:track:t"}}}
            ]}
            """
        )!!
        assertThat(feed.activities.map { it.username to it.entityUri })
            .containsExactly("al" to "spotify:track:new", "bo" to "spotify:track:t")
    }

    // ─── Pushes ──────────────────────────────────────────────────────────────────────────

    private val push = """{"username":"alice","activity":{"uri":"spotify:track:4iV5W9uYEdYUVa79Axb7Rh","isPlaying":true,"timestamp":1797992000000}}"""

    private fun frame(payload: String, headers: String = "{}") =
        """{"type":"message","uri":"hm://listening-activity/v1/user","headers":$headers,"payloads":[$payload]}"""

    private fun base64(bytes: ByteArray) = "\"" + Base64.getEncoder().encodeToString(bytes) + "\""

    @Test
    fun `pushes are read as base64, gzip or plain JSON`() {
        val zipped = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(push.toByteArray()) } }.toByteArray()
        val frames = listOf(
            frame(base64(push.toByteArray())),
            frame(base64(zipped), """{"Transfer-Encoding":"gzip"}"""),
            frame(push),
        )
        for (text in frames) {
            val activity = (DealerFrames.parse(text) as DealerFrame.Activity).activity
            assertThat(activity.username).isEqualTo("alice")
            assertThat(activity.isPlaying).isTrue()
            assertThat(activity.timestampMs).isEqualTo(1_797_992_000_000L)
        }
    }

    @Test
    fun `the connection id is found, everything else is ignored`() {
        assertThat(DealerFrames.parse("""{"type":"message","uri":"hm://pusher/v1/connections/abc","headers":{"Spotify-Connection-Id":"abc=="}}"""))
            .isEqualTo(DealerFrame.Connected("abc=="))
        for (text in listOf("""{"type":"pong"}""", "nonsense", frame("\"%%%\""), frame("null"), """{"type":"message","uri":"hm://other/","payloads":[$push]}""")) {
            assertThat(DealerFrames.parse(text)).isEqualTo(DealerFrame.Other)
        }
    }

    @Test
    fun `a subscription says who plays what and when it lapses`() {
        val parsed = ListeningActivityParser.parseSubscription(
            """{"activities":[{"username":"spotify"},{"username":"al","activity":{"entityUri":"spotify:track:t"}}],"subscriptionExpirationTimestamp":"2026-12-22T22:00:00Z"}"""
        )!!
        assertThat(parsed.activities.map { it.username }).containsExactly("al")
        assertThat(parsed.expiresAtMs).isEqualTo(java.time.Instant.parse("2026-12-22T22:00:00Z").toEpochMilli())
    }

    // ─── Names and songs ─────────────────────────────────────────────────────────────────

    @Test
    fun `track details come with every artist and the large cover`() {
        assertThat(LookupParser.track(FakeSpotify.TRACK_JSON)).isEqualTo(
            TrackDetails("Prelude No. 11", "Eduard Abramyan, Sona Shaboyan", "Preludes", "https://i.scdn.co/image/ab67616d0000b2734f61e186facbb486f79e9fd9")
        )
        assertThat(LookupParser.track("""{"name":"Bare"}""")).isEqualTo(TrackDetails("Bare", "", null, null))
        assertThat(LookupParser.track("{}")).isNull()
    }

    @Test
    fun `a profile without a picture is still a name`() {
        assertThat(LookupParser.profile("""{"name":"Anna"}""")).isEqualTo(FriendProfile("Anna", null))
        assertThat(LookupParser.profile("""{"uri":"spotify:user:x"}""")).isNull()
    }
}
