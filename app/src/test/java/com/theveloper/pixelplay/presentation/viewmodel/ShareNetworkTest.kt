package com.theveloper.pixelplay.presentation.viewmodel

import android.net.NetworkCapabilities
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShareNetworkTest {
    @Test
    fun `offline nothing is shared, whatever the mobile data switch says`() {
        for (mobileOk in listOf(true, false)) {
            assertThat(ShareNetwork.NONE.allowsSharing(mobileOk)).isFalse()
            assertThat(ShareNetwork.MOBILE_UNCHECKED.allowsSharing(mobileOk)).isFalse()
            assertThat(ShareNetwork.UNMETERED.allowsSharing(mobileOk)).isTrue()
            assertThat(ShareNetwork.METERED.allowsSharing(mobileOk)).isEqualTo(mobileOk)
        }
    }

    @Test
    fun `a moment between two networks doesn't count, a real gap does`() = runTest {
        val seen = mutableListOf<Pair<Long, ShareNetwork>>()
        flow {
            emit(ShareNetwork.UNMETERED)
            delay(60_000)
            // The screen goes off, and an app's VPN with it.
            emit(ShareNetwork.NONE); delay(180); emit(ShareNetwork.UNMETERED)
            delay(20_000)
            // Out of the house. Mobile data counts at once, before Android has looked where it leads.
            emit(ShareNetwork.NONE); delay(3_000); emit(ShareNetwork.MOBILE_UNCHECKED); delay(700); emit(ShareNetwork.METERED)
            delay(20_000)
            // A tunnel.
            emit(ShareNetwork.NONE); delay(30_000); emit(ShareNetwork.UNMETERED)
        }.withoutGaps().collect { seen += currentTime to it }
        assertThat(seen).containsExactly(
            0L to ShareNetwork.UNMETERED,
            83_180L to ShareNetwork.METERED,
            103_880L + NETWORK_GAP_MS to ShareNetwork.NONE,
            133_880L to ShareNetwork.UNMETERED,
        ).inOrder()
    }

    @Test
    fun `mobile data that leads nowhere is no network`() = runTest {
        val seen = flowOf(ShareNetwork.MOBILE_UNCHECKED).withoutGaps().toList()
        assertThat(seen).containsExactly(ShareNetwork.METERED, ShareNetwork.NONE).inOrder()
        assertThat(currentTime).isEqualTo(NETWORK_GAP_MS)
    }

    @Test
    fun `what a network is worth`() {
        val internet = NetworkCapabilities.NET_CAPABILITY_INTERNET
        val works = NetworkCapabilities.NET_CAPABILITY_VALIDATED
        val free = NetworkCapabilities.NET_CAPABILITY_NOT_METERED
        val freeForNow = NetworkCapabilities.NET_CAPABILITY_TEMPORARILY_NOT_METERED
        fun network(vararg can: Int, mobile: Boolean = false) = shareNetworkOf(
            mockk {
                every { hasCapability(any()) } answers { firstArg<Int>() in can }
                every { hasTransport(any()) } answers { mobile && firstArg<Int>() == NetworkCapabilities.TRANSPORT_CELLULAR }
            }
        )
        assertThat(shareNetworkOf(null)).isEqualTo(ShareNetwork.NONE)
        assertThat(network(works)).isEqualTo(ShareNetwork.NONE)
        assertThat(network(internet, works, free)).isEqualTo(ShareNetwork.UNMETERED)
        assertThat(network(internet, works, freeForNow, mobile = true)).isEqualTo(ShareNetwork.UNMETERED)
        assertThat(network(internet, works)).isEqualTo(ShareNetwork.METERED)
        // A hotel's Wi-Fi, a VPN over Wi-Fi that is coming up, mobile data that costs nothing: a gap like any other.
        assertThat(network(internet, free)).isEqualTo(ShareNetwork.NONE)
        assertThat(network(internet)).isEqualTo(ShareNetwork.NONE)
        assertThat(network(internet, freeForNow, mobile = true)).isEqualTo(ShareNetwork.NONE)
        assertThat(network(internet, mobile = true)).isEqualTo(ShareNetwork.MOBILE_UNCHECKED)
    }
}
