package com.theveloper.pixelplay.data.youtube.piped

import java.net.SocketTimeoutException
import java.util.Collections
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Test

class PipedStreamResolverTest {
    private val hosts = Collections.synchronizedList(mutableListOf<String>())
    private var nowMs = 10_000_000L
    private val resolver = PipedStreamResolver(
        OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val host = chain.request().url.host
            hosts += host
            if (host == REGISTRY) throw SocketTimeoutException("connect timed out")
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(500).message("test")
                .body("".toResponseBody()).build()
        }).build()
    ).also {
        it.clock = { nowMs }
        it.onTheSide = { ask -> ask() }
    }

    @Test
    fun `a dead registry costs its wait once, not with every song`() = runBlocking {
        assertNull(resolver.resolve("dQw4w9WgXcQ"))
        assertEquals(listOf(REGISTRY) + PipedStreamResolver.INSTANCES, hosts.toList())

        // Everything failed: the next songs don't ask at all.
        hosts.clear()
        nowMs += PipedStreamResolver.COOLDOWN_MS - 1
        assertNull(resolver.resolve("dQw4w9WgXcR"))
        assertEquals(emptyList<String>(), hosts.toList())

        // Then the servers are asked again, but not the registry.
        nowMs += 1
        assertNull(resolver.resolve("dQw4w9WgXcR"))
        assertEquals(PipedStreamResolver.INSTANCES, hosts.toList())

        hosts.clear()
        nowMs += PipedStreamResolver.REGISTRY_RETRY_MS
        assertNull(resolver.resolve("dQw4w9WgXcR"))
        assertEquals(listOf(REGISTRY) + PipedStreamResolver.INSTANCES, hosts.toList())
    }

    @Test
    fun `nobody's song waits for the registry`() = runBlocking {
        var question: (() -> Unit)? = null
        resolver.onTheSide = { question = it }
        assertNull(resolver.resolve("dQw4w9WgXcQ"))
        assertEquals(PipedStreamResolver.INSTANCES, hosts.toList())
        // Asked once, however many songs come by meanwhile.
        val first = question
        nowMs += PipedStreamResolver.COOLDOWN_MS
        assertNull(resolver.resolve("dQw4w9WgXcR"))
        assertSame(first, question)
        hosts.clear()
        first!!()
        assertEquals(listOf(REGISTRY), hosts.toList())
    }

    private companion object {
        const val REGISTRY = "piped-instances.kavin.rocks"
    }
}
