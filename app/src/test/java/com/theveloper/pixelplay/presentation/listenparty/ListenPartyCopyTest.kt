package com.theveloper.pixelplay.presentation.listenparty

import java.io.File
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Listen Party's words follow the app's copy rules (CLAUDE.md, Copy). */
class ListenPartyCopyTest {
    @Test
    fun `no forbidden word, no dash`() {
        val xml = listOf(File("src/main/res/values/strings_listenparty.xml"), File("app/src/main/res/values/strings_listenparty.xml")).first { it.isFile }.readText()
        val strings = Regex("<string name=\"([^\"]+)\">(.*?)</string>").findAll(xml).associate { it.groupValues[1] to it.groupValues[2] }
        assertTrue(strings.size > 60, "found ${strings.size}")
        val forbidden = listOf(
            "lossless", "hi-res", "hires", "dolby", "atmos", "360 reality", "claude", "anthropic", "binilyrics", "enhanced", "learn", "\u2014", "\u2013",
        )
        for ((name, text) in strings) for (word in forbidden) assertTrue(word !in text.lowercase(), "$name says \"$word\": $text")
    }
}
