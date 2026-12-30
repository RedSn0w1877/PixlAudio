package com.theveloper.pixelplay.data.stream

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** What a queue keeps of a song's address until the next start. */
class CloudStreamUrisTest {
    private val song = "0DiWol3AO6WpXZgp0goxAV"

    @Test
    fun `an address that is only good for today becomes the song itself`() {
        for (address in listOf(
            "http://127.0.0.1:46399/spotify/$song",
            "http://localhost:8080/spotify/$song?x=1",
            // Where AudioCacheManager keeps songs: a copy may be made into another file, moved or removed by then.
            "file:///data/user/0/com.theveloper.pixelplay/files/downloads/$song.m4a",
            "file:///data/user/0/com.theveloper.pixelplay/files/downloads/$song.flac",
            "file:///data/data/com.theveloper.pixelplay/cache/audio_cache/$song.webm",
        )) assertEquals("spotify://$song", CloudStreamUris.canonicalize(address), address)
    }

    @Test
    fun `every other address stays as it is`() {
        for (address in listOf(
            "spotify://$song",
            "content://media/external/audio/media/42",
            "file:///storage/emulated/0/Music/$song.flac",
            "file:///storage/emulated/0/downloads/$song.flac",
            "file:///data/user/0/com.theveloper.pixelplay/files/downloads/isrc_USQX91300108.flac",
            "file:///data/user/0/com.theveloper.pixelplay/files/tais/${song}_cloud_inst.flac",
            "https://example.org/spotify/$song",
        )) assertEquals(address, CloudStreamUris.canonicalize(address), address)
    }
}
