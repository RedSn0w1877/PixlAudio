package com.theveloper.pixelplay.presentation.screens.library

import com.theveloper.pixelplay.data.model.SortOption
import com.theveloper.pixelplay.presentation.components.queue.queueSong
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Which way the folders slide, and in which order the songs of one stand. */
class LibraryFoldersTest {

    @Test
    fun `into a folder`() {
        assertTrue(goesDeeper("/storage/emulated/0/Music", "/storage/emulated/0/Music/Rock"))
        assertTrue(goesDeeper(null, "/storage/emulated/0/Music"))
    }

    @Test
    fun `out of it again`() {
        assertFalse(goesDeeper("/storage/emulated/0/Music/Rock", "/storage/emulated/0/Music"))
        assertFalse(goesDeeper("/storage/emulated/0/Music", null))
        assertFalse(goesDeeper("/Music/Rock/", "/Music/"))
    }

    @Test
    fun `to one that has nothing to do with it`() {
        assertTrue(goesDeeper("/Music/Rock", "/Music/Jazz"))
        // Only the same beginning, not the folder around it.
        assertTrue(goesDeeper("/Music/Rock", "/Music/Roc"))
    }

    @Test
    fun `its songs follow the name, forwards and backwards`() {
        val songs = listOf(queueSong("1", "beta", "B"), queueSong("2", "Alpha", "Z"), queueSong("3", "alpha", "A"))
        assertEquals(listOf("3", "2", "1"), songs.inFolderOrder(SortOption.FolderNameAZ).map { it.id })
        assertEquals(listOf("1", "3", "2"), songs.inFolderOrder(SortOption.FolderNameZA).map { it.id })
        assertEquals(listOf("3", "2", "1"), songs.inFolderOrder(SortOption.FolderSongCountDesc).map { it.id })
    }
}
