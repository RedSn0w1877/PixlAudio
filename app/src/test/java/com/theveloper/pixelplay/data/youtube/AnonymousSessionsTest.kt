package com.theveloper.pixelplay.data.youtube

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class AnonymousSessionsTest {
    private var nowMs = 1_000_000L
    private var asked = 0
    private var answer: () -> String? = { "id-$asked" }
    private val sessions = AnonymousSessions(fetch = { asked++; answer() }, now = { nowMs })

    @Test
    fun `one identity serves every song until it is turned down`() {
        val first = sessions.current()!!
        assertEquals("id-1", first.visitorData)
        repeat(20) { assertEquals(first.number, sessions.current()!!.number) }
        assertEquals(1, asked)

        assertTrue(sessions.replace(first.number))
        val second = sessions.current()!!
        assertEquals("id-2", second.visitorData)
        assertFalse(sessions.isCurrent(first.number))
        assertTrue(sessions.isCurrent(second.number))
    }

    @Test
    fun `ten songs that report the same identity replace it once`() {
        val first = sessions.current()!!.number
        val threads = List(10) { Thread { assertTrue(sessions.replace(first)) }.apply { start() } }
        threads.forEach { it.join() }
        assertEquals(2, asked)
    }

    @Test
    fun `turned down again and again it is not about the identity`() {
        repeat(AnonymousSessions.MAX_IN_WINDOW) { assertTrue(sessions.replace(sessions.current()!!.number)) }
        val last = sessions.current()!!
        assertFalse(sessions.replace(last.number))
        assertEquals(last.number, sessions.current()!!.number)
        assertEquals(1 + AnonymousSessions.MAX_IN_WINDOW, asked)

        // Later it may be worth another try.
        nowMs += AnonymousSessions.WINDOW_MS + 1
        assertTrue(sessions.replace(last.number))
    }

    @Test
    fun `without an answer the old identity stays, and YouTube is left alone for a while`() {
        val first = sessions.current()!!
        answer = { throw java.io.IOException("offline") }
        assertFalse(sessions.replace(first.number))
        assertEquals(first.number, sessions.current()!!.number)
        assertEquals(2, asked)

        answer = { "id-late" }
        assertFalse(sessions.replace(first.number))
        assertEquals(2, asked)
        nowMs += AnonymousSessions.RETRY_AFTER_MS
        assertTrue(sessions.replace(first.number))
        assertEquals("id-late", sessions.current()!!.visitorData)
    }

    @Test
    fun `offline nothing is remembered, the network may be back any moment`() {
        answer = { throw java.net.UnknownHostException("www.youtube.com") }
        assertNull(sessions.current())
        answer = { "id" }
        assertEquals("id", sessions.current()!!.visitorData)
        assertEquals(2, asked)
    }

    @Test
    fun `a first request that fails is not repeated by every caller`() {
        answer = { null }
        repeat(5) { assertNull(sessions.current()) }
        assertEquals(1, asked)
        assertFalse(sessions.replace(1))

        nowMs += AnonymousSessions.RETRY_AFTER_MS
        answer = { "id" }
        assertEquals("id", sessions.current()!!.visitorData)
    }
}
