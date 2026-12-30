package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class WebRetryTest {

    @Test
    fun `waits double up to the longest one`() {
        val backoff = Backoff(baseMs = 5_000L, maxMs = 60_000L, random = { 0.5 })
        assertThat((1..6).map(backoff::delayMs)).containsExactly(5_000L, 10_000L, 20_000L, 40_000L, 60_000L, 60_000L).inOrder()
        assertThat(backoff.delayMs(0)).isEqualTo(5_000L)
        assertThat(backoff.delayMs(Int.MAX_VALUE)).isEqualTo(60_000L)
    }

    @Test
    fun `jitter stays within a fifth, and never above the longest wait`() {
        assertThat(Backoff(10_000L, 60_000L, random = { 0.0 }).delayMs(1)).isEqualTo(8_000L)
        assertThat(Backoff(10_000L, 60_000L, random = { 1.0 }).delayMs(1)).isEqualTo(12_000L)
        assertThat(Backoff(10_000L, 60_000L, random = { 1.0 }).delayMs(9)).isEqualTo(60_000L)
    }

    @Test
    fun `Retry-After is seconds or a date`() {
        assertThat(HttpTimes.retryAfterMs("12", NOW_MS)).isEqualTo(12_000L)
        assertThat(HttpTimes.retryAfterMs("Wed, 23 Dec 2026 02:16:22 GMT", 1_797_992_152_000L)).isEqualTo(30_000L)
        assertThat(HttpTimes.retryAfterMs("Wed, 23 Dec 2026 02:16:22 GMT", 1_797_999_999_000L)).isEqualTo(0L)
        assertThat(HttpTimes.retryAfterMs("99999999", NOW_MS)).isEqualTo(3_600_000L)
        assertThat(HttpTimes.retryAfterMs("-5", NOW_MS)).isEqualTo(0L)
        assertThat(HttpTimes.retryAfterMs("later", NOW_MS)).isNull()
        assertThat(HttpTimes.retryAfterMs(null, NOW_MS)).isNull()
    }

    @Test
    fun `the web player's version is read from its page`() {
        assertThat(WebPlayer.clientVersion(FakeSpotify.page("1.3.16.1942.g3918cbfbd49a"))).isEqualTo("1.3.16.1942.g3918cbfbd49a")
        assertThat(WebPlayer.clientVersion("<html></html>")).isNull()
        assertThat(WebPlayer.clientVersion("""<script id="appServerConfig">%%%</script>""")).isNull()
        assertThat(WebPlayer.clientVersion(FakeSpotify.page("not a version"))).isNull()
    }

    @Test
    fun `the session cookie is found among others, a refused one is skipped`() {
        assertThat(WebPlayer.cookieValue("sp_t=1; sp_dc=new; sp_key=k", "sp_dc")).isEqualTo("new")
        assertThat(WebPlayer.cookieValue("sp_dc=; sp_dc=old; sp_dc=new", "sp_dc", setOf("old"))).isEqualTo("new")
        assertThat(WebPlayer.cookieValue("sp_dc=old", "sp_dc", setOf("old"))).isNull()
        assertThat(WebPlayer.cookieValue("xsp_dc=1", "sp_dc")).isNull()
        assertThat(WebPlayer.cookieValue(null, "sp_dc")).isNull()
    }

    @Test
    fun `tries are spaced out until something changes`() {
        var clock = 0L
        val tries = SpacedTries(Backoff(baseMs = 15_000L, maxMs = 600_000L, random = { 0.5 })) { clock }
        var made = 0
        // An hour on screen, looked at every 15 s.
        repeat(240) { if (tries.isDue) { made++; tries.failed() }; clock += 15_000L }
        assertThat(made).isIn(8..12)
        tries.reset()
        assertThat(tries.isDue).isTrue()
    }
}
