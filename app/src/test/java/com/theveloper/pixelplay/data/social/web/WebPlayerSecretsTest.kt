package com.theveloper.pixelplay.data.social.web

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class WebPlayerSecretsTest {

    @Test
    fun `finds secrets newest first, escapes undone`() {
        val js = """var a=1;let ej=[{secret:',7/*F("rLJ2oxaKL^f+E1xvP@N',version:61},{secret:"OmE{ZA.J^\":0FG\\Uz?[@WW",version:60}],q=2;"""
        val found = WebPlayerSecrets.parse(js)
        assertThat(found.map { it.version }).containsExactly(61, 60).inOrder()
        assertThat(found[0].secret).isEqualTo(WebPlayerSecret.BUNDLED.secret)
        assertThat(found[1].secret).isEqualTo("OmE{ZA.J^\":0FG\\Uz?[@WW")
    }

    @Test
    fun `tolerates spacing and a renamed variable`() {
        val js = """const xQ = [ { secret : "abc" , version : 62 } ];"""
        assertThat(WebPlayerSecrets.parse(js)).containsExactly(WebPlayerSecret(62, "abc"))
    }

    @Test
    fun `nothing found in unrelated code`() {
        assertThat(WebPlayerSecrets.parse("function f(){return {version:3}}")).isEmpty()
    }

    @Test
    fun `script urls are absolute, web player first`() {
        val html = """<script src="/x/vendor.js"></script><script defer src="https://open.spotifycdn.com/cdn/build/web-player/web-player.abc.js"></script>"""
        assertThat(WebPlayerSecrets.scriptUrls(html)).containsExactly(
            "https://open.spotifycdn.com/cdn/build/web-player/web-player.abc.js",
            "https://open.spotify.com/x/vendor.js"
        ).inOrder()
    }
}
