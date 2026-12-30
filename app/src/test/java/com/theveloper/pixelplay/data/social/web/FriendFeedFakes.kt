package com.theveloper.pixelplay.data.social.web

import java.io.IOException
import kotlinx.coroutines.channels.SendChannel
import kotlinx.coroutines.delay

const val NOW_MS = 1_797_992_000_000L

/** Spotify, scripted: the last matching rule answers; every request is noted. */
class FakeSpotify(private val latencyMs: Long = 50L) : WebTransport {
    val requests = ArrayList<WebRequest>()
    private val rules = ArrayList<Pair<String, (WebRequest) -> WebResponse>>()

    fun on(urlPart: String, answer: (WebRequest) -> WebResponse) { rules.add(0, urlPart to answer) }
    fun on(urlPart: String, code: Int, body: String = "", vararg headers: Pair<String, String>) =
        on(urlPart) { WebResponse(code, body, headers.toList()) }
    fun offline(urlPart: String) = on(urlPart) { throw IOException("offline") }

    fun count(urlPart: String) = requests.count { urlPart in it.url }

    override suspend fun execute(request: WebRequest): WebResponse {
        requests += request
        delay(latencyMs)
        return (rules.firstOrNull { it.first in request.url } ?: error("unexpected ${request.url}")).second(request)
    }

    /** Everything working, with a token that is new on every request. */
    fun healthy(nowMs: () -> Long = { NOW_MS }): FakeSpotify = apply {
        var issued = 0
        on("/api/server-time") { WebResponse(200, """{"serverTime":${nowMs() / 1000}}""") }
        on("open.spotify.com/", 200, page("1.3.17.5.gabc"))
        on("/api/server-time") { WebResponse(200, """{"serverTime":${nowMs() / 1000}}""") }
        on("/api/token") { WebResponse(200, tokenJson("token-${++issued}", nowMs() + 3_600_000L)) }
        on("clienttoken", 200, """{"response_type":"RESPONSE_GRANTED_TOKEN_RESPONSE","granted_token":{"token":"ct","refresh_after_seconds":1209600}}""")
        on("/feed", 200, """{"entities":[]}""")
        on("/profile/") { r ->
            val name = r.url.substringAfter("/profile/").substringBefore('?')
            WebResponse(200, """{"uri":"spotify:user:$name","name":"${name.replaceFirstChar(Char::uppercase)} Name","image_url":"https://i.scdn.co/image/$name"}""")
        }
        on("/metadata/4/track/", 200, TRACK_JSON)
    }

    companion object {
        fun tokenJson(token: String, expiresAtMs: Long, anonymous: Boolean = false) =
            """{"clientId":"cid","accessToken":"$token","accessTokenExpirationTimestampMs":$expiresAtMs,"isAnonymous":$anonymous}"""

        fun page(version: String, script: String = "https://open.spotifycdn.com/cdn/build/web-player/web-player.1.js"): String {
            val config = java.util.Base64.getEncoder().encodeToString("""{"appName":"web_player_prototype","clientVersion":"$version"}""".toByteArray())
            return """<html><script id="appServerConfig" type="text/plain">$config</script><script src="$script"></script></html>"""
        }

        /** Shape of metadata/4/track as answered on 22 December 2026 (shortened). */
        const val TRACK_JSON = """{"gid": "8d745cb8532a41179f6f2353d89fc2fb","name": "Prelude No. 11","album": {"gid": "cd","name": "Preludes",
            "cover_group": {"image": [
              {"file_id": "ab67616d00001e024f61e186facbb486f79e9fd9","size": "DEFAULT","width": 300,"height": 300},
              {"file_id": "ab67616d000048514f61e186facbb486f79e9fd9","size": "SMALL","width": 64,"height": 64},
              {"file_id": "ab67616d0000b2734f61e186facbb486f79e9fd9","size": "LARGE","width": 640,"height": 640}]}},
            "artist": [{"gid": "b9","name": "Eduard Abramyan"},{"gid": "53","name": "Sona Shaboyan"}],"duration": 248293}"""

        const val TRACK_ID = "4iV5W9uYEdYUVa79Axb7Rh"

        fun feedJson(vararg people: Triple<String, Boolean, Long>) = people.joinToString(",", """{"entities":[""", "]}") { (name, playing, atMs) ->
            """{"followEntity":{"uri":"spotify:user:$name","activity":{"entityUri":"spotify:track:$TRACK_ID"""" +
                (if (playing) ""","isPlaying":true""" else "") + ""","timestamp":"${java.time.Instant.ofEpochMilli(atMs)}"}}}"""
        }
    }
}

class FakeSession(var cookie: String? = "cookie-1", var expired: Boolean = false) : FeedSession {
    var candidates = listOf(WebPlayerSecret.BUNDLED)
    var discovered: WebPlayerSecret? = null
    var version: Pair<String, Long>? = null
    var readable = true
    override fun spDc() = cookie.takeIf { readable }
    override fun isReadable() = readable
    override fun rotateSpDc(old: String, new: String) { if (cookie == old) cookie = new }
    override fun markExpired(spDc: String) { if (cookie == spDc) expired = true }
    override fun markWorking(spDc: String) { if (cookie == spDc) expired = false }
    override fun secrets() = listOfNotNull(discovered) + candidates
    override fun saveDiscovered(secret: WebPlayerSecret) { discovered = secret }
    override fun webDeviceId() = "device"
    override fun clientVersion() = version
    override fun saveClientVersion(version: String, atMs: Long) { this.version = version to atMs }
    override fun isExpired() = expired
    fun signIn(value: String) { cookie = value; expired = false }
}

class FakeText(var text: String? = null) : TextStore {
    override fun read() = text
    override fun write(text: String) { this.text = text }
    override fun clear() { text = null }
}

class FakeSockets : WebSocketTransport {
    class Socket(val url: String, val events: SendChannel<SocketEvent>) : SocketHandle {
        val sent = ArrayList<String>()
        var closed = false
        override fun send(text: String): Boolean { sent += text; return !closed }
        override fun close() { closed = true }
        fun text(json: String) { events.trySend(SocketEvent.Text(json)) }
        fun hello(id: String = "conn") = text("""{"type":"message","uri":"hm://pusher/v1/connections/$id","headers":{"Spotify-Connection-Id":"$id"}}""")
    }

    val opened = ArrayList<Socket>()
    override fun connect(url: String, events: SendChannel<SocketEvent>): SocketHandle = Socket(url, events).also { opened += it }
}
