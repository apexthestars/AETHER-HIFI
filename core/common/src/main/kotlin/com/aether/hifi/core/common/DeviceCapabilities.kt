package com.aether.hifi.core.common

import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build

/**
 * Values the Android framework reports about this device. Null means the platform did not provide it.
 * [outputSampleRateHz] and [outputFramesPerBuffer] describe Android's audio mixer, NOT a connected DAC.
 */
data class DeviceCapabilities(
    val manufacturer: String,
    val model: String,
    val androidRelease: String,
    val sdkInt: Int,
    val usbHostSupported: Boolean,
    val proAudioFeature: Boolean,
    val lowLatencyFeature: Boolean,
    val outputSampleRateHz: Int?,
    val outputFramesPerBuffer: Int?,
)

class DeviceCapabilityReader(private val context: Context) {
    fun read(): DeviceCapabilities {
        val pm = context.packageManager
        val audio = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        return DeviceCapabilities(
            manufacturer = Build.MANUFACTURER,
            model = Build.MODEL,
            androidRelease = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            usbHostSupported = pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST),
            proAudioFeature = pm.hasSystemFeature(PackageManager.FEATURE_AUDIO_PRO),
            lowLatencyFeature = pm.hasSystemFeature(PackageManager.FEATURE_AUDIO_LOW_LATENCY),
            outputSampleRateHz = audio?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull(),
            outputFramesPerBuffer = audio?.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull(),
        )
    }
}
