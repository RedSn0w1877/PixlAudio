package com.theveloper.pixelplay.data.canvas

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The "Animated covers: Always / Wi-Fi only / Off" setting and the system states that stop playback. */
class CanvasGateTest {

    private val wifi = CanvasGate.Conditions(unmetered = true, online = true)
    private val cellular = CanvasGate.Conditions(unmetered = false, online = true)
    private val offline = CanvasGate.Conditions(unmetered = false, online = false)

    @Test
    fun `default is wifi only and unknown values fall back to it`() {
        assertEquals(AnimatedCoversMode.WIFI_ONLY, AnimatedCoversMode.DEFAULT)
        assertEquals(AnimatedCoversMode.WIFI_ONLY, AnimatedCoversMode.fromStorageKey(null))
        assertEquals(AnimatedCoversMode.WIFI_ONLY, AnimatedCoversMode.fromStorageKey("nonsense"))
        AnimatedCoversMode.entries.forEach { assertEquals(it, AnimatedCoversMode.fromStorageKey(it.storageKey)) }
    }

    @Test
    fun `off does nothing at all`() {
        val mode = AnimatedCoversMode.OFF
        assertFalse(CanvasGate.mayLookUp(mode, wifi))
        assertFalse(CanvasGate.mayPlay(mode, wifi, videoCached = true))
        assertFalse(CanvasGate.mayPrefetchVideo(mode, wifi, videoCached = false))
        assertFalse(CanvasGate.mayPrefetchLookup(mode, wifi))
    }

    @Test
    fun `wifi only - network only when unmetered, cached videos play anywhere`() {
        val mode = AnimatedCoversMode.WIFI_ONLY
        assertTrue(CanvasGate.mayLookUp(mode, wifi))
        assertFalse(CanvasGate.mayLookUp(mode, cellular))
        assertTrue(CanvasGate.mayPlay(mode, wifi, videoCached = false))
        assertFalse(CanvasGate.mayPlay(mode, cellular, videoCached = false))
        assertTrue(CanvasGate.mayPlay(mode, cellular, videoCached = true))
        assertTrue(CanvasGate.mayPlay(mode, offline, videoCached = true))
    }

    @Test
    fun `always - streams on cellular but prefetches the next video only on wifi`() {
        val mode = AnimatedCoversMode.ALWAYS
        assertTrue(CanvasGate.mayLookUp(mode, cellular))
        assertTrue(CanvasGate.mayPlay(mode, cellular, videoCached = false))
        assertFalse(CanvasGate.mayPrefetchVideo(mode, cellular, videoCached = false))
        assertTrue(CanvasGate.mayPrefetchVideo(mode, wifi, videoCached = false))
        assertFalse(CanvasGate.mayPrefetchVideo(mode, wifi, videoCached = true))
        assertFalse(CanvasGate.mayLookUp(mode, offline))
    }

    @Test
    fun `data saver on cellular stops streaming and prefetch lookups even with always`() {
        val saver = cellular.copy(dataSaver = true)
        assertFalse(CanvasGate.mayPlay(AnimatedCoversMode.ALWAYS, saver, videoCached = false))
        assertFalse(CanvasGate.mayPrefetchLookup(AnimatedCoversMode.ALWAYS, saver))
        assertTrue(CanvasGate.mayPlay(AnimatedCoversMode.ALWAYS, saver, videoCached = true))
    }

    @Test
    fun `battery saver and remove animations stop playback`() {
        for (mode in listOf(AnimatedCoversMode.ALWAYS, AnimatedCoversMode.WIFI_ONLY)) {
            assertFalse(CanvasGate.mayPlay(mode, wifi.copy(batterySaver = true), videoCached = true))
            assertFalse(CanvasGate.mayPlay(mode, wifi.copy(reduceMotion = true), videoCached = true))
        }
        assertFalse(CanvasGate.mayPrefetchVideo(AnimatedCoversMode.ALWAYS, wifi.copy(batterySaver = true), videoCached = false))
    }
}
