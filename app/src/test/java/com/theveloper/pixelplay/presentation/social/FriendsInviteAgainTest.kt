package com.theveloper.pixelplay.presentation.social

import android.content.Context
import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.social.FriendsRepository
import com.theveloper.pixelplay.data.social.ListeningShareSettings
import com.theveloper.pixelplay.data.social.StatusPublisher
import com.theveloper.pixelplay.data.social.web.FriendFeed
import com.theveloper.pixelplay.data.spotify.SpotifyAuthManager
import com.theveloper.pixelplay.data.spotify.mirror.MirrorStatus
import com.theveloper.pixelplay.data.spotify.mirror.SpotifyMirror
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/** A changed invite link is said until the new one has been sent. */
@OptIn(ExperimentalCoroutinesApi::class)
class FriendsInviteAgainTest {
    private val again = MutableStateFlow(true)
    private val settings = mockk<ListeningShareSettings>(relaxed = true) {
        every { mirrorEnabled } returns MutableStateFlow(false)
        every { mirrorOnMobileData } returns MutableStateFlow(false)
        every { shareStatus } returns MutableStateFlow(true)
        every { inviteAgain } returns again
        every { setInviteAgain(any()) } answers { again.value = firstArg() }
    }
    private val publisher = mockk<StatusPublisher>(relaxed = true) { every { myMinutes } returns MutableStateFlow(12) }

    @BeforeEach
    fun setUp() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    private fun model() = FriendsViewModel(
        context = mockk(relaxed = true),
        friends = mockk<FriendsRepository>(relaxed = true) {
            every { feed } returns MutableStateFlow(FriendFeed())
            every { pixlFriends } returns MutableStateFlow(emptyList())
        },
        publisher = publisher,
        settings = settings,
        mirror = mockk<SpotifyMirror>(relaxed = true) { every { status } returns MutableStateFlow(MirrorStatus.OFF) },
        auth = mockk<SpotifyAuthManager>(relaxed = true) {
            every { isLoggedIn } returns MutableStateFlow(true)
            every { grantedScopes } returns MutableStateFlow(null)
        },
        spotifyRepository = mockk(relaxed = true),
        musicRepository = mockk(relaxed = true),
    )

    @Test
    fun `it is said, and stays when Spotify has no link to send`() = runTest {
        val model = model()
        assertThat(model.uiState.first { it.shareStatus }.inviteAgain).isTrue()
        coEvery { publisher.ensureCreated() } returns null
        model.invite(mockk<Context>(relaxed = true), again = true)
        assertThat(again.value).isTrue()
        verify(exactly = 0) { settings.setInviteAgain(any()) }
    }
}
