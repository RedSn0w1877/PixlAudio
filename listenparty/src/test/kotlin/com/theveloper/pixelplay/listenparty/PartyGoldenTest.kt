package com.theveloper.pixelplay.listenparty

import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The checked-in vectors are what the Kotlin gives now. After a wanted change: `./gradlew :listenparty:generateGolden`, then copy the folder to iOS. */
class PartyGoldenTest {
    @Test
    fun `the golden vectors are up to date`() {
        val folder = File("src/test/resources/listenparty-golden")
        for ((name, text) in GoldenGenerator.files()) {
            val lines = File(folder, name).readText().split('\n')
            val fresh = text.split('\n')
            for (i in fresh.indices) assertEquals(fresh[i], lines.getOrNull(i), "$name line ${i + 1}")
            assertEquals(fresh.size, lines.size, name)
            assertTrue(fresh.none { it.endsWith("\tunknown") || it.endsWith("\tunreadable") }, name)
        }
    }
}
