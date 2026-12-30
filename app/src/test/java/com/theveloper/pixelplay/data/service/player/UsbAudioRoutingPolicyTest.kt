package com.theveloper.pixelplay.data.service.player

import android.media.AudioDeviceInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class UsbAudioRoutingPolicyTest {

    @Test
    fun `prefers connected TYPE_USB_DEVICE output sink over speaker, bluetooth, and USB headset`() {
        val candidates = listOf(
            UsbAudioDeviceCandidate(id = 1, type = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, isSink = true),
            UsbAudioDeviceCandidate(id = 2, type = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, isSink = true),
            UsbAudioDeviceCandidate(id = 3, type = AudioDeviceInfo.TYPE_USB_DEVICE, isSink = false), // input, ignore
            UsbAudioDeviceCandidate(id = 4, type = AudioDeviceInfo.TYPE_USB_HEADSET, isSink = true),
            UsbAudioDeviceCandidate(
                id = 5,
                type = AudioDeviceInfo.TYPE_USB_DEVICE,
                isSink = true,
                productName = "FiiO KA17",
                maxSampleRateHz = 192_000,
                supportsHighResPcm = true,
            ),
        )

        assertEquals(4, UsbAudioRoutingPolicy.selectPreferredUsbDacIndex(candidates))
    }

    @Test
    fun `among multiple USB DACs prefers high-res PCM support and highest sample rate`() {
        val candidates = listOf(
            UsbAudioDeviceCandidate(
                id = 10,
                type = AudioDeviceInfo.TYPE_USB_DEVICE,
                isSink = true,
                maxSampleRateHz = 48_000,
                supportsHighResPcm = false,
            ),
            UsbAudioDeviceCandidate(
                id = 11,
                type = AudioDeviceInfo.TYPE_USB_DEVICE,
                isSink = true,
                maxSampleRateHz = 96_000,
                supportsHighResPcm = true,
            ),
            UsbAudioDeviceCandidate(
                id = 12,
                type = AudioDeviceInfo.TYPE_USB_DEVICE,
                isSink = true,
                maxSampleRateHz = 192_000,
                supportsHighResPcm = true,
            ),
        )

        assertEquals(2, UsbAudioRoutingPolicy.selectPreferredUsbDacIndex(candidates))
    }

    @Test
    fun `returns null when no USB DAC output is connected`() {
        val candidates = listOf(
            UsbAudioDeviceCandidate(id = 1, type = AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, isSink = true),
            UsbAudioDeviceCandidate(id = 2, type = AudioDeviceInfo.TYPE_WIRED_HEADPHONES, isSink = true),
        )

        assertNull(UsbAudioRoutingPolicy.selectPreferredUsbDacIndex(candidates))
    }
}
