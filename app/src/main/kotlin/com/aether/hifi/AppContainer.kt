package com.aether.hifi

import android.content.Context
import com.aether.hifi.audio.playback.ArtworkLoader
import com.aether.hifi.audio.playback.MediaControllerPlayback
import com.aether.hifi.audio.usb.AndroidUsbAudioRepository
import com.aether.hifi.audio.usbdirect.NativeEngineStatus
import com.aether.hifi.audio.usbdirect.NativeProbe
import com.aether.hifi.core.common.UsbAudioRepository
import com.aether.hifi.core.common.ArtworkProvider
import com.aether.hifi.core.common.DeviceCapabilityReader
import com.aether.hifi.core.common.EventLog
import com.aether.hifi.core.common.LibraryRepository
import com.aether.hifi.core.common.PlaybackController
import com.aether.hifi.core.common.SettingsRepository
import com.aether.hifi.core.common.UserLibraryRepository
import com.aether.hifi.core.database.RoomUserLibrary
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import com.aether.hifi.core.database.RoomEventLog
import com.aether.hifi.core.datastore.DataStoreSettingsRepository
import com.aether.hifi.library.RoomLibraryRepository

/**
 * Manual dependency container. Everything is exposed as an interface so Hilt (or another DI)
 * can replace this later without touching feature modules.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val eventLog: EventLog by lazy { RoomEventLog.create(appContext) }
    val settings: SettingsRepository by lazy { DataStoreSettingsRepository.create(appContext) }
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val userLibrary: UserLibraryRepository by lazy { RoomUserLibrary.create(appContext) }
    val library: LibraryRepository by lazy { RoomLibraryRepository.create(appContext) }
    val artwork: ArtworkProvider by lazy { ArtworkLoader(appContext) }

    /** Must first be touched on the main thread (MainActivity does this). */
    val playback: PlaybackController by lazy { MediaControllerPlayback(appContext, artwork) { track -> ioScope.launch { userLibrary.recordPlay(track.uri) } } }

    val usb: UsbAudioRepository by lazy { AndroidUsbAudioRepository(appContext, eventLog) }

    /** Result of the native build-chain self test. Loads the native library on first use. */
    val nativeEngine: NativeEngineStatus by lazy { NativeProbe.selfTest() }

    val deviceCapabilityReader: DeviceCapabilityReader by lazy { DeviceCapabilityReader(appContext) }
}
