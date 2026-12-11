package com.aether.hifi.feature.dac

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.aether.hifi.core.common.UsbAudioRepository
import com.aether.hifi.core.common.UsbAudioState
import kotlinx.coroutines.flow.StateFlow

class DacViewModel(private val usb: UsbAudioRepository) : ViewModel() {
    val state: StateFlow<UsbAudioState> = usb.state

    fun refresh() = usb.refresh()

    fun requestPermission(deviceName: String) = usb.requestPermission(deviceName)

    fun probe(deviceName: String) = usb.probeExclusiveAccess(deviceName)

    fun startTone(deviceName: String, levelDb: Double) = usb.startTestTone(deviceName, levelDb)

    fun startQueue(deviceName: String, uris: List<String>) = usb.startFlacQueue(deviceName, uris, 0)

    fun pause(paused: Boolean) = usb.pauseDirect(paused)

    fun seek(positionMs: Long) = usb.seekDirect(positionMs)

    fun skip(forward: Boolean) = usb.skipDirect(forward)

    fun setVolume(raw: Int) = usb.setDacVolume(raw)

    fun setMute(muted: Boolean) = usb.setDacMute(muted)

    fun verifyFlac(uri: String) = usb.verifyFlac(uri)

    fun stopTone() = usb.stopDirect()

    companion object {
        fun factory(usb: UsbAudioRepository) = viewModelFactory { initializer { DacViewModel(usb) } }
    }
}
