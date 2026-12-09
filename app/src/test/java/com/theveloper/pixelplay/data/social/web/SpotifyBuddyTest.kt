package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class SpotifyBuddyTest {

    /** The shape the desktop app's feed returns (spotify-buddylist README), with an odd entry or two. */
    private val fixture = """
        {"friends":[
          {"timestamp":1765300000000,
           "user":{"uri":"spotify:user:alice.k","name":"Alice","imageUrl":"https://i.scdn.co/image/a"},
           "track":{"uri":"spotify:track:1eyzqe2QqGZUmfcPZtrIyt","name":"Midnight City","imageUrl":"https://i.scdn.co/image/t",
                    "album":{"uri":"spotify:album:x","name":"Hurry Up, We're Dreaming"},
                    "artist":{"uri":"spotify:artist:y","name":"M83"},
                    "context":{"uri":"spotify:playlist:z","name":"Night drive","index":0}}},
          {"timestamp":1765290000000,
           "user":{"uri":"spotify:user:bob","name":""},
           "track":{"uri":"spotify:local:::song:200","name":"A local file","artist":{"name":"Someone"}}},
          {"timestamp":1,"user":{"uri":"spotify:artist:nope","name":"Not a user"},"track":{"name":"x"}},
          {"timestamp":2,"user":{"uri":"spotify:user:carol"}}
        ]}
    """.trimIndent()

    @Test
    fun `parses friends and skips broken entries`() {
        val friends = SpotifyBuddy.parse(fixture)
        assertThat(friends.map { it.userId }).containsExactly("alice.k", "bob").inOrder()

        val alice = friends[0]
        assertThat(alice.name).isEqualTo("Alice")
        assertThat(alice.trackId).isEqualTo("1eyzqe2QqGZUmfcPZtrIyt")
        assertThat(alice.trackName).isEqualTo("Midnight City")
        assertThat(alice.artistName).isEqualTo("M83")
        assertThat(alice.contextName).isEqualTo("Night drive")
        assertThat(alice.timestampMs).isEqualTo(1_765_300_000_000L)

        val bob = friends[1]
        assertThat(bob.name).isEqualTo("bob") // no display name: the user id
        assertThat(bob.trackId).isNull() // a local file has no Spotify track
    }

    @Test
    fun `garbage is an empty feed`() {
        assertThat(SpotifyBuddy.parse("not json")).isEmpty()
        assertThat(SpotifyBuddy.parse("{}")).isEmpty()
    }
}
