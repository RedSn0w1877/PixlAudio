package com.theveloper.pixelplay.presentation.social

import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.data.social.web.FriendFeedState
import org.junit.jupiter.api.Test

class FriendsUiStateTest {
    @Test
    fun `either Spotify sign-in is enough for friends to show`() {
        assertThat(FriendsUiState(signedIn = false, feed = FriendFeedState.NOT_CONNECTED).hasFriends).isFalse()
        assertThat(FriendsUiState(signedIn = true, feed = FriendFeedState.NOT_CONNECTED).hasFriends).isTrue()
        for (feed in FriendFeedState.entries - FriendFeedState.NOT_CONNECTED) {
            assertThat(FriendsUiState(signedIn = false, feed = feed).hasFriends).isTrue()
        }
    }
}
