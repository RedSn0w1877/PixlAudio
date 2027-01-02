package com.theveloper.pixelplay.data.automix

import android.app.Application
import com.theveloper.pixelplay.automix.Served
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class AutoMixShelfTest {
    @get:Rule val folder = TemporaryFolder()

    private fun served() = Served(FloatArray(4410) { .5f }, FloatArray(4410) { -.5f }, 44100, runIn = 6.0, fromA = 100.0, turns = 30.0, atB = 20.0, clear = 34.0, style = "RIDE", shape = "x", key = 0.0, story = listOf(1.5 to "the drums change"), effects = listOf(3, 5), machines = listOf("ECHO"))

    @Test fun `a finished mix comes back as it was, and is gone once it was heard`() {
        val shelf = AutoMixShelf(File(folder.root, "automix")); assertNull(shelf.ready("a", "b")); val f = shelf.put("a", "b", served()); val m = shelf.ready("a", "b"); assertNotNull(m)
        assertEquals(44L + 4410 * 4, f.length()); assertEquals(106.0, m!!.startsAt, 1e-9); assertEquals(20.0, m.inB(30.0), 1e-9); assertEquals(listOf(3, 5), m.effects); assertEquals(listOf(1.5 to "the drums change"), m.story)
        assertNull(shelf.ready("b", "a")); shelf.forget(m); assertNull(shelf.ready("a", "b"))
    }

    @Test fun `a half written file is no mix`() { val shelf = AutoMixShelf(folder.root); shelf.put("a", "b", served()); File(shelf.mixFile("a", "b").path + ".json").writeText("{\"a\":"); assertNull(shelf.ready("a", "b")) }

    @Test fun `songs with nothing to work with are not tried again`() { val shelf = AutoMixShelf(folder.root); assertFalse(shelf.isHopeless("x")); shelf.giveUp("x", "no beat"); assertTrue(shelf.isHopeless("x")); shelf.setNoGood("a", "b"); assertTrue(shelf.noGood("a", "b")); assertFalse(shelf.noGood("b", "a")) }

    @Test fun `the oldest sound goes first, what songs are like stays`() {
        val shelf = AutoMixShelf(folder.root); for ((i, n) in listOf("old", "mid", "new").withIndex()) { File(folder.root, "$n.0.part").apply { writeBytes(ByteArray(100)); setLastModified(1_700_000_000_000 + i * 1000L) }; File(folder.root, "$n.map").writeText("{}") }
        shelf.tidy(250); assertEquals(setOf("mid.0.part", "new.0.part", "old.map", "mid.map", "new.map"), folder.root.list()!!.toSet())
    }
}
