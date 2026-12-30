package com.theveloper.pixelplay.data.service.player

import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build

/** Pure descriptor of an output [AudioDeviceInfo] used to unit-test USB DAC routing selection. */
internal data class UsbAudioDeviceCandidate(
    val id: Int,
    val type: Int,
    val isSink: Boolean,
    val productName: String? = null,
    val maxSampleRateHz: Int = 0,
    val supportsHighResPcm: Boolean = false,
)

/**
 * Preferred USB DAC routing policy for bit-perfect Hi-Res playback.
 *
 * When an external USB DAC (`AudioDeviceInfo.TYPE_USB_DEVICE`) output sink is connected, ExoPlayer's
 * `DefaultAudioSink` routes directly to it; when none is connected, routing returns `null` so Android
 * keeps default output routing (speaker, Bluetooth, wired headphones, etc.).
 */
internal object UsbAudioRoutingPolicy {

    /**
     * Picks the best output `TYPE_USB_DEVICE` index from [candidates], preferring high-res PCM support
     * (float / 24-bit / 32-bit) and higher maximum sample rate when multiple USB DACs are attached.
     */
    fun selectPreferredUsbDacIndex(candidates: List<UsbAudioDeviceCandidate>): Int? {
        var bestIndex: Int? = null
        var bestHighRes = false
        var bestSampleRate = -1
        candidates.forEachIndexed { index, device ->
            if (!device.isSink || device.type != AudioDeviceInfo.TYPE_USB_DEVICE) return@forEachIndexed
            val better = when {
                bestIndex == null -> true
                device.supportsHighResPcm != bestHighRes -> device.supportsHighResPcm
                else -> device.maxSampleRateHz > bestSampleRate
            }
            if (better) {
                bestIndex = index
                bestHighRes = device.supportsHighResPcm
                bestSampleRate = device.maxSampleRateHz
            }
        }
        return bestIndex
    }

    /** Returns the preferred connected `AudioDeviceInfo.TYPE_USB_DEVICE` output sink, or `null`. */
    fun findPreferredUsbDac(audioManager: AudioManager?): AudioDeviceInfo? {
        if (audioManager == null) return null
        return runCatching {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            if (devices.isEmpty()) return@runCatching null
            val candidates = devices.map { device ->
                val encodings = runCatching { device.encodings }.getOrNull() ?: IntArray(0)
                val sampleRates = runCatching { device.sampleRates }.getOrNull() ?: IntArray(0)
                val supportsHighRes = encodings.any { encoding ->
                    encoding == AudioFormat.ENCODING_PCM_FLOAT ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            (encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED || encoding == AudioFormat.ENCODING_PCM_32BIT))
                }
                UsbAudioDeviceCandidate(
                    id = device.id,
                    type = device.type,
                    isSink = device.isSink,
                    productName = device.productName?.toString(),
                    maxSampleRateHz = sampleRates.maxOrNull() ?: 0,
                    supportsHighResPcm = supportsHighRes,
                )
            }
            selectPreferredUsbDacIndex(candidates)?.let { devices[it] }
        }.getOrNull()
    }
}
