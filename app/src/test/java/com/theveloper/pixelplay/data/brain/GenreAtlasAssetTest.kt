package com.theveloper.pixelplay.data.brain

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.GZIPInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The atlas as an installed app finds it. The other tests read the source tree, which is why nobody saw that no phone could. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class GenreAtlasAssetTest {
    private val source = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }

    @Test
    fun `the atlas loads from the app's own package`() {
        val atlas = runBlocking { GenreAtlasStore(ApplicationProvider.getApplicationContext()).atlas() }
        assertEquals(KnowledgeFixtures.atlas.size, atlas?.size)
    }

    @Test
    fun `either name, packed or not`() {
        val packed = File(source, GenreAtlasStore.ASSET).readBytes()
        val plain = GZIPInputStream(packed.inputStream()).readBytes()
        for (name in GenreAtlasStore.PACKAGED_NAMES) for (bytes in listOf(packed, plain)) {
            val json = GenreAtlasStore.readJson { if (it == name) bytes.inputStream() else throw FileNotFoundException(it) }
            assertEquals(String(plain, Charsets.UTF_8), json)
        }
        assertThrows(FileNotFoundException::class.java) { GenreAtlasStore.readJson { throw FileNotFoundException(it) } }
    }

    @Test
    fun `no other asset ends in gz`() {
        val packed = source.walkTopDown().filter { it.extension.equals("gz", ignoreCase = true) }.map { it.name }.toList()
        assertEquals(listOf(GenreAtlasStore.ASSET), packed)
    }
}
