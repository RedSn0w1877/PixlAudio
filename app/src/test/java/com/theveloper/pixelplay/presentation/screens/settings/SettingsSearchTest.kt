package com.theveloper.pixelplay.presentation.screens.settings

import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.presentation.model.SettingsCategory
import java.io.File
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SettingsSearchTest {
    private val names = R.string::class.java.fields.associate { it.getInt(null) to it.name }
    private val app = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
    private val words: Map<String, String> = app.resolve("res/values").listFiles()!!.filter { it.name.startsWith("strings") }.flatMap { file ->
        Regex("<string name=\"([^\"]+)\"[^>]*>(.*?)</string>", RegexOption.DOT_MATCHES_ALL).findAll(file.readText()).map { it.groupValues[1] to it.groupValues[2] }
    }.toMap()
    private val text: (Int) -> String = { words.getValue(names.getValue(it)) }
    private fun find(what: String) = SettingsSearch.find(what, SettingsCategory.entries.filter { it !in DeveloperRows }, SettingsEntries.filter { !it.developerOnly }, text)

    @Test fun `every page stands in exactly one place`() {
        val placed = SettingsGroup.entries.flatMap { it.rows } + DeveloperRows + SettingsCategory.BACKUP_RESTORE
        assertEquals(SettingsCategory.entries.toSet(), placed.toSet())
        assertEquals(placed.size, placed.toSet().size, "one of them stands there twice")
    }

    @Test fun `what the search knows is really on its page`() {
        val screens = app.resolve("java/com/theveloper/pixelplay/presentation/screens")
        val whole = screens.resolve("SettingsCategoryScreen.kt").readText()
        val own = mapOf(
            SettingsCategory.SING to "SettingsSingSection.kt", SettingsCategory.ENDLESS to "EndlessSettings.kt",
            SettingsCategory.SONG_TAP to "SettingsSongTap.kt", SettingsCategory.BEHAVIOR to "SettingsGestures.kt",
        )
        for (entry in SettingsEntries) {
            val name = names.getValue(entry.nameRes)
            val start = whole.indexOf("SettingsCategory.${entry.page.name} -> {")
            val end = Regex("\n {12}SettingsCategory\\.[A-Z_]+ -> \\{").find(whole, start + 10)?.range?.first ?: whole.length
            val page = whole.substring(start, end) + own[entry.page]?.let { screens.resolve(it).readText() }.orEmpty() +
                // Two pages have rows that are shared or in a file of their own.
                (if (entry.page == SettingsCategory.LYRICS) screens.resolve("SettingsComponents.kt").readText() else "") +
                (if (entry.page == SettingsCategory.LIBRARY) screens.listFiles()!!.filter { it.isFile && "SettingsBlockedArtistsSection(" in it.readText() }.joinToString("") { it.readText() } else "")
            assertTrue("R.string.$name)" in page || "R.string.$name," in page, "$name is not on ${entry.page}")
        }
    }

    @Test fun `names come before what only has the words in its line, and pages before settings`() {
        assertEquals("Between songs", find("betw").first().name)
        assertEquals("Between songs", find("crossfade").first().name)
        assertEquals("Between songs", find("automix").first().name)
        assertEquals(SettingsCategory.PLAYBACK, find("battery").first().page)
        val lyrics = find("lyrics")
        assertTrue(lyrics.first().isPage)
        assertEquals(SettingsCategory.LYRICS, lyrics.first().page)
    }

    @Test fun `every word has to be there, at the beginning of a word, in any spelling`() {
        assertEquals(listOf("Audio quality"), find("QUAL aud").map { it.name })
        assertTrue(find("ossfade").isEmpty())
        assertTrue(find("   ").isEmpty())
        assertTrue(find("crossfade zebra").isEmpty())
        assertEquals("lautstarke", SettingsSearch.plain("Lautstärke"))
    }

    @Test fun `nobody is led to a page for developers`() {
        val all = SettingsEntries.filter { it.developerOnly }.map { text(it.nameRes) }
        assertTrue(all.isNotEmpty())
        for (name in all) assertTrue(find(name).none { it.name == name }, name)
        assertTrue(find("developer").none { it.page in DeveloperRows })
    }
}
