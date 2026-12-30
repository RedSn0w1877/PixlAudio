package com.theveloper.pixelplay.data.social

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = Application::class)
class ListeningShareSettingsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun `the links friends hold survive a restart`() {
        ListeningShareSettings(context).apply {
            assertTrue(otherStatusPlaylists.isEmpty() && lostStatusPlaylists.isEmpty())
            assertFalse(inviteAgain.value)
            lostStatusPlaylists += "old"
            lostStatusPlaylists += "old"
            otherStatusPlaylists = listOf("a", "b")
            setInviteAgain(true)
            assertEquals(0, statusPlaylistRefusals)
            statusPlaylistRefusals++
        }
        ListeningShareSettings(context).apply {
            assertEquals(1, statusPlaylistRefusals)
            assertEquals(listOf("old"), lostStatusPlaylists)
            assertEquals(listOf("a", "b"), otherStatusPlaylists)
            assertTrue(inviteAgain.value)
            otherStatusPlaylists -= "a"
            lostStatusPlaylists -= setOf("old")
            // Never more than a handful: every one of them is written with every song.
            otherStatusPlaylists = List(9) { "p$it" }
        }
        ListeningShareSettings(context).apply {
            assertTrue(lostStatusPlaylists.isEmpty())
            assertEquals(listOf("p4", "p5", "p6", "p7", "p8"), otherStatusPlaylists)
        }
    }
}
