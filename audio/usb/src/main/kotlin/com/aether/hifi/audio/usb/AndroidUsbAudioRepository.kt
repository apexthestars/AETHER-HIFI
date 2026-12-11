package com.aether.hifi.audio.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.aether.hifi.core.common.EventLog
import com.aether.hifi.core.common.SystemUsbRoute
import com.aether.hifi.core.common.UsbAudioDescriptor
import com.aether.hifi.core.common.UsbAudioStream
import com.aether.hifi.core.common.UsbAudioDescriptorParser
import com.aether.hifi.core.common.UsbAudioDevice
import com.aether.hifi.core.common.UsbAudioRepository
import com.aether.hifi.core.common.UsbAudioState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import com.aether.hifi.core.common.UsbRateRange
import com.aether.hifi.core.common.ToneInfo
import com.aether.hifi.core.common.formatLabel
import com.aether.hifi.core.common.formatSampleRate
import com.aether.hifi.core.common.selectToneFormat
import com.aether.hifi.audio.usbdirect.DirectStream
import android.net.Uri
import com.aether.hifi.core.common.BitPerfectVerdict
import com.aether.hifi.core.common.DirectPlaybackContext
import com.aether.hifi.core.common.FormatDecision
import com.aether.hifi.core.common.evaluateBitPerfect
import com.aether.hifi.core.common.formatChannels
import com.aether.hifi.core.common.formatDuration
import com.aether.hifi.core.common.FileCheckInfo
import com.aether.hifi.core.common.FileCheckResult
import com.aether.hifi.core.common.SessionEnd
import android.provider.OpenableColumns
import com.aether.hifi.core.common.DirectQueueInfo
import com.aether.hifi.core.common.DirectTrack
import com.aether.hifi.core.common.DirectVolumeState
import com.aether.hifi.core.common.TrackHeader
import com.aether.hifi.core.common.TrackStatus
import com.aether.hifi.core.common.Transition
import com.aether.hifi.core.common.UsbVolumeControl
import com.aether.hifi.core.common.UsbVolumeRange
import com.aether.hifi.core.common.decodeSigned16
import com.aether.hifi.core.common.encodeSigned16
import com.aether.hifi.core.common.formatVolumeDb
import com.aether.hifi.core.common.parseUac2VolumeRange
import com.aether.hifi.core.common.planTransition
import com.aether.hifi.core.common.VolumeSafety
import com.aether.hifi.core.common.dacVolumeKey
import com.aether.hifi.core.common.planStartVolume
import com.aether.hifi.core.common.snap
import com.aether.hifi.core.common.volumeConfirmed
import com.aether.hifi.core.common.volumeSafety
import com.aether.hifi.core.common.warning
import com.aether.hifi.core.common.START_CEILING_BELOW_MAX_DB
import com.aether.hifi.core.common.volumeControlFor
import com.aether.hifi.core.common.describeInterruption
import com.aether.hifi.core.common.feedbackStatus
import com.aether.hifi.core.common.usbErrnoName
import com.aether.hifi.core.common.selectPlaybackFormat
import kotlinx.coroutines.delay

/**
 * Lists USB audio devices, asks for permission and READS their descriptors. It never claims an
 * interface and never sends audio: Android's own USB audio driver keeps owning the device, so
 * playback behaves exactly as before. Direct USB output is a later phase.
 */
class AndroidUsbAudioRepository(
    context: Context,
    private val events: EventLog,
) : UsbAudioRepository {
    private val appContext = context.applicationContext
    private val usb = appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(
        UsbAudioState(usbHostSupported = appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)),
    )
    override val state: StateFlow<UsbAudioState> = _state

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> { log("USB device attached"); refresh() }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    log("USB device detached")
                    rateCache.clear()
                    if (session != null) scope.launch { stopSession("The DAC was unplugged.", SessionEnd.Interrupted("Android reported the DAC as detached.")) }
                    refresh()
                }
                ACTION_PERMISSION -> {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    log(if (granted) "USB permission granted" else "USB permission denied")
                    refresh()
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(ACTION_PERMISSION)
        }
        ContextCompat.registerReceiver(appContext, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        audio?.registerAudioDeviceCallback(
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()
            },
            Handler(Looper.getMainLooper()),
        )
        refresh()
    }

    private val scanLock = Mutex()
    private val rateCache = mutableMapOf<String, Pair<List<UsbRateRange>, List<String>>>()

    override fun refresh() {
        scope.launch {
            scanLock.withLock {
                if (session != null) {
                    // A tone owns the DAC. Do not open it again; only refresh what Android lists.
                    _state.update { it.copy(systemRoutes = readSystemRoutes()) }
                    return@withLock
                }
                val manager = usb
                val devices = if (manager == null) emptyList() else {
                    manager.deviceList.values
                        .filter { it.hasAudioInterface() }
                        .sortedBy { it.deviceName }
                        .map { readDevice(manager, it) }
                }
                _state.update { it.copy(devices = devices, systemRoutes = readSystemRoutes()) }
            }
        }
    }

    override fun probeExclusiveAccess(deviceName: String) {
        scope.launch {
            val manager = usb ?: return@launch
            val device = manager.deviceList[deviceName] ?: return@launch
            val result = scanLock.withLock { probe(manager, device) }
            log("Exclusive access test: ${result.replace('\n', ' ')}")
            _state.update { it.copy(probes = it.probes + (deviceName to result)) }
            refresh()
        }
    }

    private fun probe(manager: UsbManager, device: UsbDevice): String {
        if (!manager.hasPermission(device)) return "No USB permission."
        val connection = runCatching { manager.openDevice(device) }.getOrNull() ?: return "Android would not open the device."
        val lines = mutableListOf<String>()
        try {
            val raw = connection.rawDescriptors ?: return "The device returned no descriptors."
            val stream = UsbAudioDescriptorParser.parse(raw).bestPlaybackStream ?: return "No playback stream to test."
            val active = findInterface(device, stream.interfaceNumber, stream.alternateSetting)
            val idle = findInterface(device, stream.interfaceNumber, 0)
            if (active == null) return "Android does not list interface ${stream.interfaceNumber} alt ${stream.alternateSetting}."
            val claimed = connection.claimInterface(active, true)
            lines += "Claim interface ${stream.interfaceNumber} (detach Android driver): ${if (claimed) "ok" else "FAILED"}"
            if (claimed) {
                val set = connection.setInterface(active)
                lines += "Select ${stream.formatLabel() ?: "format"} (alt ${stream.alternateSetting}): ${if (set) "ok" else "FAILED"}"
                if (idle != null) connection.setInterface(idle)
                val released = connection.releaseInterface(active)
                lines += "Release and hand back to Android: ${if (released) "ok" else "FAILED"}"
            }
        } catch (e: Exception) {
            lines += "Stopped by ${e.javaClass.simpleName}"
        } finally {
            connection.close()
        }
        return lines.joinToString("\n")
    }

    override fun requestPermission(deviceName: String) {
        val manager = usb ?: return
        val device = manager.deviceList[deviceName] ?: return
        val intent = Intent(ACTION_PERMISSION).setPackage(appContext.packageName)
        val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
        manager.requestPermission(device, PendingIntent.getBroadcast(appContext, 0, intent, flags))
    }

    private fun UsbDevice.hasAudioInterface(): Boolean =
        (0 until interfaceCount).any { getInterface(it).interfaceClass == UsbConstants.USB_CLASS_AUDIO }

    // ---- Direct sessions: test tone and FLAC (Phase 3b-2 / 3b-3) -------------------------------

    private class Session(
        val deviceName: String,
        val kind: String,
        val connection: UsbDeviceConnection,
        val handle: Long,
        val claims: Claims,
        val lines: List<String>,
        val queue: QueueRuntime? = null,
    )

    /** Everything a running FLAC queue needs between ticks. Touched only while holding [toneLock]. */
    private class QueueRuntime(
        val uris: List<String>,
        val tracks: MutableList<DirectTrack>,
        val descriptor: UsbAudioDescriptor,
        val stream: UsbAudioStream,
        val rateHz: Int,
        val channels: Int,
        val slotBits: Int,
        val subslot: Int,
        val dacReportedHz: Int?,
        val volumeControl: UsbVolumeControl?,
        val controlInterface: Int?,
        val volumeKey: String,
        /** Set when AETHER cannot limit this DAC's level, or its range is too shallow to be safe. */
        val volumeWarning: String?,
        /** The loudest level a new session may start at; above it only the slider goes. */
        val startLimitRaw: Int?,
    ) {
        /** Queue index of each track of the native stream, in the order the stream will play them. */
        val sequence = mutableListOf<Int>()
        val contexts = HashMap<Int, DirectPlaybackContext>()
        val durations = HashMap<Int, Long>()
        var current = 0
        var paused = false
        var pendingReconfigure: Int? = null
        var positionMs = 0L
        var volume: DirectVolumeState? = null
        /** A problem with the last change the listener made (not confirmed by the DAC). */
        var volumeAlert: String? = null
    }

    private sealed interface TickAction {
        object None : TickAction
        class Stop(val reason: String, val end: SessionEnd) : TickAction
        class Reconfigure(val index: Int) : TickAction
    }

    private class OpenedTrack(val flacHandle: Long, val header: DirectStream.FlacHeader)

    private class Claims {
        var active: UsbInterface? = null
        var idle: UsbInterface? = null
        var control: UsbInterface? = null
    }

    /** A file that was fully decoded and checked, kept in memory until the app closes. */
    private class VerifiedFile(
        val md5Matched: Boolean,
        val rateHz: Int,
        val channels: Int,
        val bits: Int,
        val totalFrames: Long,
        val chunks: LongArray,
    )

    private class Prepared(val device: UsbDevice, val connection: UsbDeviceConnection, val descriptor: UsbAudioDescriptor)

    @Volatile private var session: Session? = null
    @Volatile private var lastHandbackNanos = 0L
    // The level each DAC was last set to on purpose, so a new session can start there (and never louder than the start limit).
    private val volumePrefs = appContext.getSharedPreferences("aether_dac_volume", Context.MODE_PRIVATE)
    private val verified = java.util.concurrent.ConcurrentHashMap<String, VerifiedFile>()
    @Volatile private var fileCheckBusy = false
    private val toneLock = Mutex()

    override fun startTestTone(deviceName: String, levelDb: Double) {
        scope.launch { toneLock.withLock { scanLock.withLock { startToneLocked(deviceName, levelDb.coerceIn(-80.0, -20.0)) } } }
    }

    override fun startFlacPlayback(deviceName: String, uri: String) = startFlacQueue(deviceName, listOf(uri), 0)

    override fun startFlacQueue(deviceName: String, uris: List<String>, startIndex: Int) {
        if (uris.isEmpty()) return
        scope.launch { toneLock.withLock { scanLock.withLock { startQueueLocked(deviceName, uris, startIndex.coerceIn(0, uris.lastIndex)) } } }
    }

    override fun pauseDirect(paused: Boolean) {
        scope.launch {
            toneLock.withLock {
                val s = session ?: return@withLock
                val q = s.queue ?: return@withLock
                DirectStream.pause(s.handle, paused)
                q.paused = paused
                publishQueue(s)
            }
        }
    }

    override fun seekDirect(positionMs: Long) {
        scope.launch {
            toneLock.withLock {
                val s = session ?: return@withLock
                val q = s.queue ?: return@withLock
                DirectStream.seek(s.handle, positionMs.coerceAtLeast(0) * q.rateHz / 1000)
            }
        }
    }

    override fun skipDirect(forward: Boolean) {
        scope.launch { toneLock.withLock { skipLocked(forward) } }
    }

    override fun setDacVolume(raw: Int) {
        scope.launch {
            toneLock.withLock {
                val s = session ?: return@withLock
                val q = s.queue ?: return@withLock
                val control = q.volumeControl ?: return@withLock
                val range = q.volume?.range ?: return@withLock
                if (q.volume?.writable != true) return@withLock
                val ac = q.controlInterface ?: return@withLock
                val target = range.snap(raw)
                writeVolume(s.connection, control, ac, target)
                Thread.sleep(40)
                val read = readChannelLevels(s.connection, control, ac)
                val confirmed = volumeConfirmed(read, target, range.step)
                if (confirmed) {
                    saveVolume(q.volumeKey, target) // remembered for this DAC, so the next session starts here (within the limit)
                    q.volumeAlert = null
                } else {
                    q.volumeAlert = "The DAC did not confirm the level you set (wanted ${formatVolumeDb(target)}, it reports ${read.joinToString(", ") { it?.let(::formatVolumeDb) ?: "no answer" }})."
                }
                log("Volume set by the listener for ${q.volumeKey}: ${formatVolumeDb(target)} (${if (confirmed) "confirmed and saved" else "NOT confirmed, not saved"})")
                q.volume = readVolumeState(s.connection, control, ac)
                publishQueue(s)
            }
        }
    }

    override fun setDacMute(muted: Boolean) {
        scope.launch {
            toneLock.withLock {
                val s = session ?: return@withLock
                val q = s.queue ?: return@withLock
                val control = q.volumeControl ?: return@withLock
                writeMute(s.connection, control, q.controlInterface ?: return@withLock, muted)
                q.volume = readVolumeState(s.connection, control, q.controlInterface)
                publishQueue(s)
            }
        }
    }

    override fun verifyFlac(uri: String) {
        if (fileCheckBusy) return
        fileCheckBusy = true
        scope.launch {
            try {
                fun show(lines: List<String>, running: Boolean, result: FileCheckResult? = null) =
                    _state.update { it.copy(fileCheck = FileCheckInfo(uri, running, lines, result)) }
                show(listOf("Reading and decoding the whole file. No sound is played."), running = true)
                val pfd = runCatching { appContext.contentResolver.openFileDescriptor(Uri.parse(uri), "r") }.getOrNull()
                if (pfd == null) { show(listOf("The file could not be opened."), false, FileCheckResult.Unreadable); return@launch }
                when (val r = DirectStream.verifyFlac(pfd.detachFd())) {
                    is DirectStream.VerifyResult.Failed -> show(listOf(r.reason), false, FileCheckResult.Unreadable)
                    is DirectStream.VerifyResult.Done -> {
                        val v = r.verification
                        val seconds = v.elapsedMs / 1000.0
                        val lines = mutableListOf(
                            "File: ${v.bits}-bit, ${formatSampleRate(v.rateHz)}, ${formatChannels(v.channels)}, ${formatDuration(v.totalFrames * 1000 / v.rateHz.coerceAtLeast(1))}.",
                            "Decoded ${v.decodedFrames} of ${v.totalFrames} frames in %.1f s.".format(java.util.Locale.US, seconds),
                        )
                        val result = when (v.md5) {
                            DirectStream.Md5.Match -> {
                                lines += "The decoded audio matches the MD5 stored inside the file. The file is intact and decodes exactly."
                                lines += "A direct playback of this file can now reach \"Verified\" even if you stop it early (kept until the app is closed)."
                                verified[uri] = VerifiedFile(true, v.rateHz, v.channels, v.bits, v.totalFrames, v.chunks)
                                FileCheckResult.Match
                            }
                            DirectStream.Md5.Mismatch -> { lines += "The decoded audio does NOT match the MD5 stored in the file: it is damaged or cannot be decoded exactly."; FileCheckResult.Mismatch }
                            DirectStream.Md5.NotStored -> { lines += "This file stores no MD5, so it cannot be proven. Re-encoding with a current encoder adds one."; FileCheckResult.NoMd5 }
                            DirectStream.Md5.Short -> { lines += "Only part of the file could be decoded (the header promises ${v.totalFrames} frames): it is truncated or damaged."; FileCheckResult.Incomplete }
                            DirectStream.Md5.Failed -> { lines += "The check could not be completed."; FileCheckResult.Unreadable }
                        }
                        show(lines, false, result)
                        log("FLAC file check: ${lines.joinToString(" ")}")
                    }
                }
            } finally {
                fileCheckBusy = false
            }
        }
    }

    override fun stopTestTone() = stopDirect()

    override fun stopDirect() {
        scope.launch { stopSession("Stopped.", SessionEnd.StoppedByUser) }
    }

    private fun setTone(deviceName: String, running: Boolean, lines: List<String>, kind: String = "tone", verdict: BitPerfectVerdict? = null) {
        _state.update { it.copy(tone = ToneInfo(deviceName, running, lines, kind, verdict)) }
    }

    /** Opens the device and reads its descriptors. Reports a failure through [fail] and returns null. */
    private fun prepare(deviceName: String, fail: (String) -> Unit): Prepared? {
        val manager = usb ?: return fail("The USB service is not available.").let { null }
        val device = manager.deviceList[deviceName] ?: return fail("The DAC is no longer connected.").let { null }
        if (!manager.hasPermission(device)) return fail("USB permission is missing.").let { null }
        val connection = runCatching { manager.openDevice(device) }.getOrNull()
            ?: return fail("Android would not open the device.").let { null }
        val raw = connection.rawDescriptors
        if (raw == null) {
            connection.close()
            fail("The device returned no descriptors.")
            return null
        }
        val descriptor = try {
            withUac2Rates(connection, device, UsbAudioDescriptorParser.parse(raw), mutableListOf())
        } catch (e: Exception) {
            connection.close()
            fail("Reading the DAC failed: ${e.javaClass.simpleName}.")
            return null
        }
        return Prepared(device, connection, descriptor)
    }

    /**
     * Takes the DAC from Android, selects the stream's setting and sets and checks the sample rate.
     * Returns the rate the DAC reports (null when it reports nothing), or a failure message.
     */
    private fun takeDevice(p: Prepared, stream: UsbAudioStream, rateHz: Int, claims: Claims, lines: MutableList<String>, claimControl: Boolean = false): Result<Int?> {
        val connection = p.connection
        val activeIf = findInterface(p.device, stream.interfaceNumber, stream.alternateSetting)
            ?: return Result.failure(IllegalStateException("Android does not list interface ${stream.interfaceNumber} alt ${stream.alternateSetting}."))
        claims.idle = findInterface(p.device, stream.interfaceNumber, 0)
        waitAfterHandback(lines)
        if (!connection.claimInterface(activeIf, true)) return Result.failure(IllegalStateException("Could not take the DAC from Android (claim failed)."))
        claims.active = activeIf
        if (!selectSetting(connection, activeIf, lines)) return Result.failure(IllegalStateException("Selecting the playback setting failed, also after retries and a USB reset. Unplug and replug the DAC."))
        lines += "Playback setting selected (interface ${stream.interfaceNumber}, alt ${stream.alternateSetting})."

        // Sample rate. UAC 2.0 sets it on the clock source, UAC 1.0 on the streaming endpoint.
        val reported: Int?
        if (p.descriptor.uacVersion == 2) {
            val acNumber = p.descriptor.audioControlInterface
            val clock = stream.clockSourceId
            val acIf = if (acNumber != null) findInterface(p.device, acNumber, 0) else null
            if (acNumber == null || clock == null || acIf == null) return Result.failure(IllegalStateException("Cannot set the clock: its control interface or clock source is unknown."))
            if (!connection.claimInterface(acIf, true)) return Result.failure(IllegalStateException("Could not claim the control interface to set the clock."))
            claims.control = acIf
            val index = (clock shl 8) or acNumber
            val set = connection.controlTransfer(REQUEST_SET_CLASS_INTERFACE, REQUEST_CUR, CS_SAM_FREQ, index, le32(rateHz), 4, CONTROL_TIMEOUT_MS)
            val back = ByteArray(4)
            val got = connection.controlTransfer(REQUEST_TYPE_IN_CLASS_INTERFACE, REQUEST_CUR, CS_SAM_FREQ, index, back, 4, CONTROL_TIMEOUT_MS)
            reported = if (got >= 4) readLe32(back) else null
            lines += "Clock set: ${if (set < 0) "failed ($set)" else "ok"}; DAC reports ${reported?.let { formatSampleRate(it) } ?: "nothing"}."
        } else {
            if (claimControl) {
                // Volume and mute are requests to the audio control interface, which must be claimed for that.
                val acNumber = p.descriptor.audioControlInterface
                val acIf = if (acNumber != null) findInterface(p.device, acNumber, 0) else null
                if (acIf != null && connection.claimInterface(acIf, true)) claims.control = acIf
                else lines += "Could not claim the control interface, so the DAC's own volume is not available."
            }
            val set = connection.controlTransfer(REQUEST_SET_CLASS_ENDPOINT, REQUEST_CUR, CS_SAM_FREQ, stream.endpointAddress, le24(rateHz), 3, CONTROL_TIMEOUT_MS)
            val back = ByteArray(3)
            val got = connection.controlTransfer(REQUEST_GET_CLASS_ENDPOINT, REQUEST_CUR, CS_SAM_FREQ, stream.endpointAddress, back, 3, CONTROL_TIMEOUT_MS)
            reported = if (got >= 3) readLe24(back) else null
            lines += "Rate set: ${if (set < 0) "failed ($set)" else "ok"}; DAC reports ${reported?.let { formatSampleRate(it) } ?: "nothing"}."
        }
        if (reported != null && reported != rateHz) return Result.failure(IllegalStateException("The DAC did not accept ${formatSampleRate(rateHz)}."))
        return Result.success(reported)
    }

    /**
     * After a session the DAC is handed back to Android, which takes a moment to bind its own driver again.
     * Starting another session straight away can find the DAC half-way through that, so wait for it to settle.
     */
    private fun waitAfterHandback(lines: MutableList<String>) {
        val last = lastHandbackNanos
        if (last == 0L) return
        val sinceMs = (System.nanoTime() - last) / 1_000_000
        if (sinceMs in 0 until HANDBACK_SETTLE_MS) {
            val wait = HANDBACK_SETTLE_MS - sinceMs
            Thread.sleep(wait)
            lines += "Waited $wait ms for Android to settle after the previous session."
        }
    }

    /**
     * Selects the streaming setting, and if the DAC refuses, tries again in steps: a short pause, a pause then a
     * fresh claim, and last a USB reset (what unplugging does, which cured this on the first failure seen).
     * Every step is written into [lines] so the card shows what was needed.
     */
    private fun selectSetting(connection: UsbDeviceConnection, activeIf: UsbInterface, lines: MutableList<String>): Boolean {
        if (connection.setInterface(activeIf)) return true
        lines += "Selecting the playback setting failed; trying again."
        for (waitMs in longArrayOf(200, 500)) {
            Thread.sleep(waitMs)
            if (connection.setInterface(activeIf)) { lines += "Selected after waiting $waitMs ms."; return true }
        }
        lines += "Still refused: giving the interface back and claiming it again."
        connection.releaseInterface(activeIf)
        Thread.sleep(600)
        if (connection.claimInterface(activeIf, true) && connection.setInterface(activeIf)) { lines += "Selected after claiming again."; return true }
        lines += "Still refused: resetting the DAC's USB port, like unplugging it."
        val err = DirectStream.resetDevice(connection.fileDescriptor)
        if (err != 0) { lines += "USB reset refused: ${usbErrnoName(err)}."; return false }
        Thread.sleep(RESET_SETTLE_MS)
        val ok = connection.claimInterface(activeIf, true) && connection.setInterface(activeIf)
        lines += if (ok) "Selected after the USB reset." else "The USB reset did not help."
        return ok
    }

    private fun usbConfig(p: Prepared, stream: UsbAudioStream, rateHz: Int, channels: Int, subslot: Int): DirectStream.Usb {
        val fb = stream.feedbackEndpoint
        return DirectStream.Usb(
            fileDescriptor = p.connection.fileDescriptor,
            endpointAddress = stream.endpointAddress,
            maxPacketBytes = stream.maxPacketBytes,
            intervalExponent = stream.intervalExponent,
            uacVersion = p.descriptor.uacVersion ?: 1,
            rateHz = rateHz,
            channels = channels,
            subslotBytes = subslot,
            feedbackEndpoint = fb ?: 0,
            feedbackMaxPacketBytes = if (fb != null) stream.feedbackMaxPacketBytes.coerceAtLeast(3) else 0,
            feedbackExponent = stream.feedbackExponent,
        )
    }

    /** What the descriptor offers for this setting: clocking, feedback and every endpoint, so nothing is hidden. */
    private fun streamLines(stream: UsbAudioStream): List<String> = buildList {
        add("Clocking: ${stream.syncType.label}.")
        add("Feedback: ${stream.feedbackStatus()}")
        stream.endpoints.forEach { add("Endpoint ${it.describe()}") }
    }

    private fun startToneLocked(deviceName: String, levelDb: Double) {
        if (session != null) return
        val lines = mutableListOf<String>()
        fun fail(message: String) {
            lines += message
            setTone(deviceName, false, lines.toList())
            log("Direct tone failed: $message")
        }
        val p = prepare(deviceName, ::fail) ?: return
        val claims = Claims()
        var handedOver = false
        try {
            val format = selectToneFormat(p.descriptor) ?: return fail("This DAC lists no 16-bit stereo playback format, which the tone test needs.")
            val stream = format.stream
            lines += "Format: 16-bit stereo, ${formatSampleRate(format.rateHz)}" + if (format.rateListed) "" else " (the DAC's rate list could not be read, so this rate is a try)"
            lines += streamLines(stream)
            val taken = takeDevice(p, stream, format.rateHz, claims, lines, claimControl = p.descriptor.volumeControlFor(stream) != null)
            if (taken.isFailure) return fail(taken.exceptionOrNull()?.message ?: "Could not take the DAC.")
            val volumeStart = secureStartVolume(p, stream, claims, deviceKey(p.device), null, lines)
            if (volumeStart is StartVolume.Refused) return fail(volumeStart.reason)
            when (val started = DirectStream.startTone(usbConfig(p, stream, format.rateHz, 2, 2), bits = 16, levelDb = levelDb)) {
                is DirectStream.StartResult.Failed -> return fail("Native sender: ${started.reason}")
                is DirectStream.StartResult.Started -> {
                    lines += "Sending a 440 Hz tone at ${levelDb.toInt()} dBFS straight to the DAC. It stops by itself after 10 seconds."
                    val created = Session(deviceName, "tone", p.connection, started.handle, claims, lines.toList())
                    session = created
                    handedOver = true
                    setTone(deviceName, true, created.lines)
                    log("Direct tone started: ${lines.joinToString(" ")}")
                    scope.launch {
                        repeat(10) {
                            delay(1_000)
                            if (session !== created) return@launch
                            val stats = DirectStream.stats(created.handle)
                            if (stats["device_gone"] == "1") { stopSession("Interrupted.", interruptionOf(stats)); return@launch }
                            setTone(deviceName, true, created.lines + "Live: ${summarize(stats)}")
                        }
                        if (session === created) stopSession("Finished (10 s).", SessionEnd.StoppedByUser)
                    }
                }
            }
        } catch (e: Exception) {
            fail("Stopped by ${e.javaClass.simpleName}.")
        } finally {
            if (!handedOver) giveBack(p.connection, claims)
        }
    }

    // ---- FLAC queue: gapless playback, skip, seek, pause, DAC volume (Phase 3b-4) ---------------

    private fun trackName(uri: String): String {
        val fromProvider = runCatching {
            appContext.contentResolver.query(Uri.parse(uri), arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull()
        return fromProvider ?: Uri.decode(uri).substringAfterLast('/').ifBlank { "FLAC file" }
    }

    private fun openTrack(uri: String): Result<OpenedTrack> {
        val pfd = runCatching { appContext.contentResolver.openFileDescriptor(Uri.parse(uri), "r") }.getOrNull()
            ?: return Result.failure(IllegalStateException("The file could not be opened."))
        return when (val o = DirectStream.openFlac(pfd.detachFd())) {  // the native side owns the descriptor now
            is DirectStream.OpenResult.Failed -> Result.failure(IllegalStateException(o.reason))
            is DirectStream.OpenResult.Opened -> Result.success(OpenedTrack(o.handle, o.header))
        }
    }

    private fun referenceFor(uri: String, h: DirectStream.FlacHeader): DirectStream.Reference? =
        verified[uri]
            ?.takeIf { it.md5Matched && it.rateHz == h.rateHz && it.channels == h.channels && it.bits == h.bits && it.totalFrames == h.totalFrames }
            ?.let { DirectStream.Reference(it.chunks) }

    private fun contextFor(q: QueueRuntime, h: DirectStream.FlacHeader) = DirectPlaybackContext(
        fileBits = h.bits, slotBits = q.slotBits, slotBytes = q.subslot, rateHz = h.rateHz,
        dacConfirmedRate = q.dacReportedHz?.let { it == h.rateHz }, feedbackUsed = q.stream.feedbackEndpoint != null,
    )

    private fun trackHeader(h: DirectStream.FlacHeader) = TrackHeader(h.rateHz, h.channels, h.bits, h.totalFrames)

    private fun publishQueue(s: Session) {
        val q = s.queue ?: return
        _state.update {
            it.copy(
                queue = DirectQueueInfo(
                    deviceName = s.deviceName, tracks = q.tracks.toList(), currentIndex = q.current, paused = q.paused,
                    positionMs = q.positionMs, durationMs = q.durations[q.current] ?: 0L, running = session === s,
                    lines = s.lines, volume = q.volume,
                    volumeWarning = listOfNotNull(q.volumeWarning, q.volumeAlert).joinToString(" ").ifBlank { null },
                    startLimitRaw = q.startLimitRaw,
                ),
            )
        }
    }

    private fun startQueueLocked(deviceName: String, uris: List<String>, startIndex: Int, carry: List<DirectTrack>? = null, keepVolume: Int? = null) {
        if (session != null) return
        val lines = mutableListOf<String>()
        val tracks = (carry ?: uris.map { DirectTrack(it, trackName(it)) }).toMutableList()
        fun fail(message: String) {
            lines += message
            _state.update { it.copy(queue = DirectQueueInfo(deviceName, tracks.toList(), -1, false, 0, 0, false, lines.toList())) }
            log("Direct FLAC failed: $message")
        }
        val p = prepare(deviceName, ::fail) ?: return
        val claims = Claims()
        var handedOver = false
        var pendingFlac = 0L // an opened file that has not been handed to the stream yet
        try {
            // The first file the DAC can carry unchanged. Files it cannot carry are marked with the reason and skipped.
            var index = startIndex
            var opened: OpenedTrack? = null
            var choice: FormatDecision.Ok? = null
            while (index < tracks.size) {
                val r = openTrack(tracks[index].uri)
                val o = r.getOrNull()
                if (o == null) {
                    tracks[index] = tracks[index].copy(status = TrackStatus.Refused, note = r.exceptionOrNull()?.message)
                    index++
                    continue
                }
                when (val d = selectPlaybackFormat(p.descriptor, o.header.rateHz, o.header.bits, o.header.channels)) {
                    is FormatDecision.Refused -> {
                        DirectStream.closeFlac(o.flacHandle)
                        tracks[index] = tracks[index].copy(status = TrackStatus.Refused, note = d.reason)
                        index++
                    }
                    is FormatDecision.Ok -> { opened = o; choice = d; break }
                }
            }
            if (opened == null || choice == null) return fail("No file in the queue can be played unchanged by this DAC. Each file shows why.")
            pendingFlac = opened.flacHandle
            val h = opened.header
            val stream = choice.stream
            val slotBits = stream.bitResolution ?: h.bits
            val subslot = stream.subslotBytes ?: ((h.bits + 7) / 8)
            lines += "DAC setting: $slotBits-bit in $subslot-byte slots, ${stream.syncType.label.lowercase()}." + if (choice.rateListed) "" else " (The DAC's rate list could not be read, so this rate is a try.)"
            lines += streamLines(stream)
            val volumeControl = p.descriptor.volumeControlFor(stream)
            val taken = takeDevice(p, stream, h.rateHz, claims, lines, claimControl = volumeControl != null)
            if (taken.isFailure) return fail(taken.exceptionOrNull()?.message ?: "Could not take the DAC.")
            val reported = taken.getOrNull()
            val volumeKey = deviceKey(p.device)
            val volumeStart = secureStartVolume(p, stream, claims, volumeKey, keepVolume, lines)
            if (volumeStart is StartVolume.Refused) return fail(volumeStart.reason)
            val okVolume = volumeStart as StartVolume.Ok
            val reference = referenceFor(tracks[index].uri, h)
            if (reference != null) lines += "This file was fully checked earlier and its MD5 matched; every block decoded now is compared with that check."
            val flacHandle = pendingFlac
            pendingFlac = 0L // from here the native stream owns the file, whatever happens
            when (val started = DirectStream.startFlac(usbConfig(p, stream, h.rateHz, h.channels, subslot), flacHandle, reference)) {
                is DirectStream.StartResult.Failed -> return fail("Native sender: ${started.reason}")
                is DirectStream.StartResult.Started -> {
                    val q = QueueRuntime(
                        uris = uris, tracks = tracks, descriptor = p.descriptor, stream = stream, rateHz = h.rateHz, channels = h.channels,
                        slotBits = slotBits, subslot = subslot, dacReportedHz = reported, volumeControl = volumeControl,
                        controlInterface = p.descriptor.audioControlInterface, volumeKey = volumeKey,
                        volumeWarning = okVolume.warning, startLimitRaw = okVolume.startLimitRaw,
                    )
                    q.current = index
                    q.sequence += index
                    q.contexts[index] = contextFor(q, h)
                    q.durations[index] = h.totalFrames * 1000 / h.rateHz.coerceAtLeast(1)
                    tracks[index] = tracks[index].copy(status = TrackStatus.Playing, note = null)
                    q.volume = volumeControl?.let { readVolumeState(p.connection, it, q.controlInterface) }
                    q.volume?.range?.let { r ->
                        lines += "Hardware volume range: ${formatVolumeDb(r.min)} to ${formatVolumeDb(r.max)}, now ${q.volume!!.currentRaw?.let(::formatVolumeDb) ?: "unknown"}. A new session starts at most ${START_CEILING_BELOW_MAX_DB} dB below the maximum; only the slider goes higher."
                    }
                    lines += "Playing straight to the DAC, unchanged. The phone's volume keys do not apply."
                    val created = Session(deviceName, "flac", p.connection, started.handle, claims, lines.toList(), q)
                    session = created
                    handedOver = true
                    publishQueue(created)
                    log("Direct FLAC started: ${lines.joinToString(" ")}")
                    scope.launch { watchQueue(created) }
                }
            }
        } catch (e: Exception) {
            fail("Stopped by ${e.javaClass.simpleName}.")
        } finally {
            if (pendingFlac != 0L) DirectStream.closeFlac(pendingFlac)
            if (!handedOver) giveBack(p.connection, claims)
        }
    }

    /** Once per tick: judge tracks that ended, preload the next one, and notice the end or a vanished DAC. */
    private suspend fun watchQueue(created: Session) {
        val q = created.queue ?: return
        while (session === created) {
            delay(300)
            var action: TickAction = TickAction.None
            toneLock.withLock {
                if (session !== created) return
                action = tick(created, q)
            }
            when (val a = action) {
                is TickAction.None -> Unit
                is TickAction.Stop -> { stopSession(a.reason, a.end); return }
                is TickAction.Reconfigure -> { reconfigure(created, a.index); return }
            }
        }
    }

    private fun tick(created: Session, q: QueueRuntime): TickAction {
        val stats = DirectStream.stats(created.handle)
        q.positionMs = stats["position_ms"]?.toLongOrNull() ?: 0L
        while (true) {
            val fin = DirectStream.popFinished(created.handle) ?: break
            judge(q, fin, if (fin["user_stop"] == "1") SessionEnd.StoppedByUser else SessionEnd.Finished)
        }
        val ti = stats["track_index"]?.toIntOrNull() ?: 0
        q.sequence.getOrNull(ti)?.let { idx ->
            q.current = idx
            if (q.tracks[idx].status == TrackStatus.Waiting) q.tracks[idx] = q.tracks[idx].copy(status = TrackStatus.Playing, note = null)
        }
        if (stats["device_gone"] == "1") return TickAction.Stop("Interrupted.", interruptionOf(stats))
        if (stats["end_reached"] == "1") {
            val next = q.pendingReconfigure
            return if (next != null) TickAction.Reconfigure(next) else TickAction.Stop("Finished.", SessionEnd.Finished)
        }
        if (q.sequence.size <= ti + 1 && q.pendingReconfigure == null) preloadNext(created, q)
        publishQueue(created)
        return TickAction.None
    }

    /** Judges one finished track from its own final statistics and records the verdict on its row. */
    private fun judge(q: QueueRuntime, stats: Map<String, String>, end: SessionEnd) {
        val ti = stats["track_index"]?.toIntOrNull() ?: return
        val qi = q.sequence.getOrNull(ti) ?: return
        val ctx = q.contexts[qi] ?: return
        val verdict = evaluateBitPerfect(stats, ctx, end)
        val position = stats["position_ms"]?.toLongOrNull() ?: 0L
        q.tracks[qi] = q.tracks[qi].copy(
            status = if (end is SessionEnd.StoppedByUser) TrackStatus.Skipped else TrackStatus.Played,
            note = if (end is SessionEnd.StoppedByUser) "Left at ${formatDuration(position)}" else null,
            verdict = verdict,
        )
        log("Track \"${q.tracks[qi].name}\": ${verdict.logLine()}")
    }

    /** Opens the next playable file and queues it behind the current one, gapless when the DAC setting still fits. */
    private fun preloadNext(created: Session, q: QueueRuntime) {
        var j = q.current + 1
        while (j < q.tracks.size) {
            val r = openTrack(q.tracks[j].uri)
            val o = r.getOrNull()
            if (o == null) {
                q.tracks[j] = q.tracks[j].copy(status = TrackStatus.Refused, note = r.exceptionOrNull()?.message)
                j++
                continue
            }
            when (val plan = planTransition(q.rateHz, q.channels, q.slotBits, trackHeader(o.header), q.descriptor)) {
                is Transition.Gapless -> {
                    when (val r2 = DirectStream.queueNext(created.handle, o.flacHandle, referenceFor(q.tracks[j].uri, o.header), startRamp = false)) {
                        is DirectStream.StartResult.Started -> {
                            q.sequence += j
                            q.contexts[j] = contextFor(q, o.header)
                            q.durations[j] = o.header.totalFrames * 1000 / o.header.rateHz.coerceAtLeast(1)
                        }
                        is DirectStream.StartResult.Failed -> q.tracks[j] = q.tracks[j].copy(status = TrackStatus.Failed, note = r2.reason)
                    }
                    if (q.sequence.lastOrNull() == j) return
                    j++
                }
                is Transition.Reconfigure -> {
                    DirectStream.closeFlac(o.flacHandle)
                    q.pendingReconfigure = j
                    q.tracks[j] = q.tracks[j].copy(note = plan.why)
                    return
                }
                is Transition.Refused -> {
                    DirectStream.closeFlac(o.flacHandle)
                    q.tracks[j] = q.tracks[j].copy(status = TrackStatus.Refused, note = plan.reason)
                    j++
                }
            }
        }
    }

    /** Next or previous track. Previous restarts the track when more than 3 s in. */
    private fun skipLocked(forward: Boolean) {
        val s = session ?: return
        val q = s.queue ?: return
        val ti = DirectStream.stats(s.handle)["track_index"]?.toIntOrNull() ?: 0
        if (!forward && q.positionMs > 3_000) { DirectStream.seek(s.handle, 0); return }
        var target = if (forward) q.current + 1 else q.current - 1
        while (target in q.tracks.indices) {
            if (q.tracks[target].status == TrackStatus.Refused) { target += if (forward) 1 else -1; continue }
            val r = openTrack(q.tracks[target].uri)
            val o = r.getOrNull()
            if (o == null) {
                q.tracks[target] = q.tracks[target].copy(status = TrackStatus.Refused, note = r.exceptionOrNull()?.message)
                target += if (forward) 1 else -1
                continue
            }
            // Anything queued behind the current track is replaced by the chosen one.
            while (q.sequence.size > ti + 1) q.sequence.removeAt(q.sequence.lastIndex)
            q.pendingReconfigure = null
            when (val plan = planTransition(q.rateHz, q.channels, q.slotBits, trackHeader(o.header), q.descriptor)) {
                is Transition.Gapless -> {
                    when (val r2 = DirectStream.queueNext(s.handle, o.flacHandle, referenceFor(q.tracks[target].uri, o.header), startRamp = true)) {
                        is DirectStream.StartResult.Started -> {
                            q.sequence += target
                            q.contexts[target] = contextFor(q, o.header)
                            q.durations[target] = o.header.totalFrames * 1000 / o.header.rateHz.coerceAtLeast(1)
                            q.paused = false
                            DirectStream.pause(s.handle, false)
                            DirectStream.fadeOut(s.handle) // the current track fades; the queued one takes over
                            publishQueue(s)
                            return
                        }
                        is DirectStream.StartResult.Failed -> {
                            q.tracks[target] = q.tracks[target].copy(status = TrackStatus.Failed, note = r2.reason)
                            target += if (forward) 1 else -1
                        }
                    }
                }
                is Transition.Reconfigure -> {
                    DirectStream.closeFlac(o.flacHandle)
                    DirectStream.clearNext(s.handle)
                    q.pendingReconfigure = target
                    q.tracks[target] = q.tracks[target].copy(note = plan.why)
                    q.paused = false
                    DirectStream.pause(s.handle, false)
                    DirectStream.fadeOut(s.handle) // the stream ends; the next tick sets the DAC up again for this file
                    return
                }
                is Transition.Refused -> {
                    DirectStream.closeFlac(o.flacHandle)
                    q.tracks[target] = q.tracks[target].copy(status = TrackStatus.Refused, note = plan.reason)
                    target += if (forward) 1 else -1
                }
            }
        }
        // Nothing playable in that direction: skipping forward past the last track ends playback.
        if (forward) { scope.launch { stopSession("Reached the end of the queue.", SessionEnd.StoppedByUser) } }
    }

    /** The next file needs another DAC setting: end this stream, hand the DAC back, and start again for that file. */
    private suspend fun reconfigure(created: Session, index: Int) {
        val q = created.queue ?: return
        toneLock.withLock {
            if (session !== created) return
            val keepLevel = q.volume?.currentRaw // the same listening session: do not drop the level the listener chose
            val stats = DirectStream.stop(created.handle)
            session = null
            giveBack(created.connection, created.claims)
            judge(q, stats, if (stats["user_stop"] == "1") SessionEnd.StoppedByUser else SessionEnd.Finished)
            log("Reconfiguring the DAC for \"${q.tracks[index].name}\".")
            scanLock.withLock { startQueueLocked(created.deviceName, q.uris, index, q.tracks, keepVolume = keepLevel) }
        }
    }

    // ---- The DAC's own volume ---------------------------------------------------------------------

    private fun control(connection: UsbDeviceConnection, type: Int, request: Int, value: Int, index: Int, data: ByteArray): Int =
        connection.controlTransfer(type, request, value, index, data, data.size, CONTROL_TIMEOUT_MS)

    private fun deviceKey(device: UsbDevice): String {
        val serial = runCatching { device.serialNumber }.getOrNull() // readable only with USB permission, which a session has
        return dacVolumeKey(device.vendorId, device.productId, serial)
    }

    private fun savedVolume(key: String): Int? = if (volumePrefs.contains(key)) volumePrefs.getInt(key, 0) else null

    private fun saveVolume(key: String, raw: Int) {
        volumePrefs.edit().putInt(key, raw).apply()
    }

    /** The current level of every channel the volume control writes to; null where a channel would not answer. */
    private fun readChannelLevels(connection: UsbDeviceConnection, c: UsbVolumeControl, acInterface: Int): List<Int?> {
        val index = (c.unitId shl 8) or acInterface
        val request = if (c.uacVersion == 1) UAC1_GET_CUR else REQUEST_CUR
        return c.volumeChannels.map { ch ->
            val b = ByteArray(2)
            if (control(connection, REQUEST_TYPE_IN_CLASS_INTERFACE, request, (CS_VOLUME shl 8) or ch, index, b) >= 2) decodeSigned16(b[0], b[1]) else null
        }
    }

    private sealed interface StartVolume {
        class Ok(val warning: String?, val startLimitRaw: Int?) : StartVolume
        class Refused(val reason: String) : StartVolume
    }

    /**
     * Sets the DAC's level BEFORE the first audio packet and reads it back. The level is the one saved for this DAC but never
     * above the start limit; with nothing saved it is low, never the maximum. If the DAC has a volume control and the level
     * cannot be set and confirmed, audio is not started. A DAC with no usable volume control starts anyway (the listener has
     * been warned, in the dialog and here) because nothing can be done about it from here.
     */
    private fun secureStartVolume(p: Prepared, stream: UsbAudioStream, claims: Claims, key: String, keep: Int?, lines: MutableList<String>): StartVolume {
        val control = p.descriptor.volumeControlFor(stream)
        val safety = p.descriptor.volumeSafety(stream)
        safety.warning()?.let {
            lines += it
            log("Volume safety for $key: $it")
        }
        if (control == null || safety != VolumeSafety.Settable) return StartVolume.Ok(safety.warning(), null)
        val ac = p.descriptor.audioControlInterface
        if (ac == null || claims.control == null) {
            return StartVolume.Refused("The DAC has a volume control but AETHER could not claim it, so no safe level can be set. Audio was not started.")
        }
        val range = readVolumeState(p.connection, control, ac)?.range
            ?: return StartVolume.Refused("The DAC would not report its volume range, so no safe start level can be chosen. Audio was not started.")
        val plan = planStartVolume(range, savedVolume(key), keep)
        var read: List<Int?> = emptyList()
        var confirmed = false
        for (attempt in 1..3) {
            writeVolume(p.connection, control, ac, plan.raw)
            Thread.sleep(60)
            read = readChannelLevels(p.connection, control, ac)
            if (volumeConfirmed(read, plan.raw, range.step)) { confirmed = true; break }
        }
        val limit = range.snap(range.max - START_CEILING_BELOW_MAX_DB * 256)
        if (!confirmed) {
            val reported = read.joinToString(", ") { it?.let(::formatVolumeDb) ?: "no answer" }
            log("Volume NOT confirmed for $key: wanted ${formatVolumeDb(plan.raw)}, DAC reported $reported. Audio not started.")
            return StartVolume.Refused("The DAC did not confirm the safe start level (wanted ${formatVolumeDb(plan.raw)}, it reported $reported). Audio was not started.")
        }
        lines += "Volume at start: ${formatVolumeDb(plan.raw)}, confirmed by reading it back from the DAC (${plan.reason})."
        log("Volume set at session start for $key: ${formatVolumeDb(plan.raw)} (${plan.reason}); confirmed by read-back")
        val shallow = if (plan.rangeTooShallow) "WARNING: this DAC's volume range is only ${(range.max - range.min) / 256} dB, so even its lowest level may be loud." else null
        shallow?.let { lines += it }
        return StartVolume.Ok(shallow, limit)
    }

    private fun readVolumeState(connection: UsbDeviceConnection, c: UsbVolumeControl, acInterface: Int?): DirectVolumeState? {
        if (acInterface == null) return null
        val index = (c.unitId shl 8) or acInterface
        var range: UsbVolumeRange? = null
        var current: Int? = null
        c.volumeChannels.firstOrNull()?.let { ch ->
            val value = (CS_VOLUME shl 8) or ch
            if (c.uacVersion == 1) {
                fun get(request: Int): Int? {
                    val b = ByteArray(2)
                    return if (control(connection, REQUEST_TYPE_IN_CLASS_INTERFACE, request, value, index, b) >= 2) decodeSigned16(b[0], b[1]) else null
                }
                val mn = get(UAC1_GET_MIN)
                val mx = get(UAC1_GET_MAX)
                val rs = get(UAC1_GET_RES)
                current = get(UAC1_GET_CUR)
                if (mn != null && mx != null && mx >= mn) range = UsbVolumeRange(mn, mx, if (rs == null || rs <= 0) 1 else rs)
            } else {
                val b = ByteArray(2 + 6 * 8)
                val n = control(connection, REQUEST_TYPE_IN_CLASS_INTERFACE, REQUEST_RANGE, value, index, b)
                if (n >= 8) range = parseUac2VolumeRange(b, n)
                val cur = ByteArray(2)
                if (control(connection, REQUEST_TYPE_IN_CLASS_INTERFACE, REQUEST_CUR, value, index, cur) >= 2) current = decodeSigned16(cur[0], cur[1])
            }
        }
        var muted: Boolean? = null
        c.muteChannels.firstOrNull()?.let { ch ->
            val b = ByteArray(1)
            val request = if (c.uacVersion == 1) UAC1_GET_CUR else REQUEST_CUR
            if (control(connection, REQUEST_TYPE_IN_CLASS_INTERFACE, request, (CS_MUTE shl 8) or ch, index, b) >= 1) muted = b[0].toInt() != 0
        }
        return DirectVolumeState(range, current, muted, c.muteChannels.isNotEmpty(), c.volumeWritable)
    }

    private fun writeVolume(connection: UsbDeviceConnection, c: UsbVolumeControl, acInterface: Int, raw: Int) {
        val index = (c.unitId shl 8) or acInterface
        for (ch in c.volumeChannels) control(connection, REQUEST_SET_CLASS_INTERFACE, REQUEST_CUR, (CS_VOLUME shl 8) or ch, index, encodeSigned16(raw))
    }

    private fun writeMute(connection: UsbDeviceConnection, c: UsbVolumeControl, acInterface: Int, muted: Boolean) {
        val index = (c.unitId shl 8) or acInterface
        for (ch in c.muteChannels) control(connection, REQUEST_SET_CLASS_INTERFACE, REQUEST_CUR, (CS_MUTE shl 8) or ch, index, byteArrayOf(if (muted) 1 else 0))
    }

    /** Builds the interruption for a stream that ended on its own, with the kernel's own words about why. */
    private fun interruptionOf(stats: Map<String, String>): SessionEnd.Interrupted =
        SessionEnd.Interrupted(describeInterruption(stats) ?: "The stream ended and the DAC stopped responding.")

    private suspend fun stopSession(reason: String, end: SessionEnd) {
        toneLock.withLock {
            val current = session ?: return
            when (end) {
                is SessionEnd.Finished -> delay(150) // let the last queued audio reach the DAC
                is SessionEnd.Interrupted -> Unit     // nothing is left to play to
                is SessionEnd.StoppedByUser -> {
                    DirectStream.fadeOut(current.handle)
                    delay(200) // let the fade-out reach the DAC before the stream is cut
                }
            }
            val stats = DirectStream.stop(current.handle)
            session = null
            giveBack(current.connection, current.claims)
            val q = current.queue
            if (q != null) {
                judge(q, stats, end)
                val last = q.sequence.getOrNull(stats["track_index"]?.toIntOrNull() ?: 0)
                val verdict = last?.let { q.tracks[it].verdict }
                val closing = buildList {
                    addAll(current.lines)
                    add(reason)
                    (end as? SessionEnd.Interrupted)?.let { add(it.text) }
                    verdict?.let { add("Last track: ${it.headline}") }
                    add("Final: ${summarize(stats)}")
                    add("The DAC was handed back to Android.")
                }
                _state.update {
                    it.copy(
                        queue = DirectQueueInfo(current.deviceName, q.tracks.toList(), q.current, false, q.positionMs, q.durations[q.current] ?: 0L, false, closing, null),
                    )
                }
                log("Direct FLAC ended ($reason): ${summarize(stats)}${verdict?.let { " | ${it.logLine()}" } ?: (end as? SessionEnd.Interrupted)?.let { " | Interrupted: ${it.text}" } ?: ""}")
            } else {
                val closing = buildList {
                    addAll(current.lines)
                    add(reason)
                    (end as? SessionEnd.Interrupted)?.let { add(it.text) }
                    add("Final: ${summarize(stats)}")
                    add("The DAC was handed back to Android.")
                }
                setTone(current.deviceName, false, closing, current.kind, null)
                log("Direct ${current.kind} ended ($reason): ${summarize(stats)}")
            }
        }
        refresh()
    }

    /** The counters worth reading, in one line. */
    private fun summarize(stats: Map<String, String>): String = buildList {
        add("transfers ${stats["transfers"] ?: "?"}")
        add("packet errors ${stats["packet_errors"] ?: "?"}")
        add("late refills ${stats["late_refills"] ?: "?"}")
        stats["underrun_frames"]?.let { add("underruns $it") }
        add("${stats["speed"] ?: "?"} speed")
        if (stats["feedback"] == "on") {
            add(
                "feedback: ${stats["feedback_reports"] ?: "0"} reports (${stats["feedback_accepted"] ?: "0"} used, " +
                    "${stats["feedback_rejected"] ?: "0"} rejected, ${stats["feedback_empty"] ?: "0"} empty, ${stats["feedback_errors"] ?: "0"} errors), " +
                    "last ${stats["feedback_last"] ?: "none"}, DAC clock ${stats["feedback_hz"] ?: "?"} Hz",
            )
        }
    }.joinToString(", ")

    /** Back to the zero-bandwidth setting, then release. Android reattaches its own driver on release. */
    private fun giveBack(connection: UsbDeviceConnection, claims: Claims) {
        runCatching {
            val active = claims.active
            if (active != null) {
                claims.idle?.let { connection.setInterface(it) }
                connection.releaseInterface(active)
            }
            claims.control?.let { connection.releaseInterface(it) }
        }
        runCatching { connection.close() }
        lastHandbackNanos = System.nanoTime()
    }

    private fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
    private fun le24(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte())
    private fun readLe32(b: ByteArray) = (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or ((b[2].toInt() and 0xFF) shl 16) or ((b[3].toInt() and 0xFF) shl 24)
    private fun readLe24(b: ByteArray) = (b[0].toInt() and 0xFF) or ((b[1].toInt() and 0xFF) shl 8) or ((b[2].toInt() and 0xFF) shl 16)

    private fun readDevice(manager: UsbManager, device: UsbDevice): UsbAudioDevice {
        val manufacturer = runCatching { device.manufacturerName }.getOrNull()
        val product = runCatching { device.productName }.getOrNull()
        val granted = manager.hasPermission(device)
        var descriptor: UsbAudioDescriptor? = null
        var error: String? = null
        val notes = mutableListOf<String>()
        if (granted) {
            val connection = runCatching { manager.openDevice(device) }.getOrNull()
            if (connection == null) {
                error = "Android would not open the device."
            } else {
                try {
                    val raw = connection.rawDescriptors
                    if (raw == null || raw.isEmpty()) {
                        error = "The device returned no descriptors."
                    } else {
                        descriptor = withUac2Rates(connection, device, UsbAudioDescriptorParser.parse(raw), notes)
                    }
                } catch (e: Exception) {
                    error = "Reading descriptors failed: ${e.javaClass.simpleName}"
                } finally {
                    connection.close()
                }
            }
        }
        return UsbAudioDevice(device.deviceName, device.vendorId, device.productId, manufacturer, product, granted, descriptor, error, notes)
    }

    /**
     * UAC 2.0 keeps sample rates behind the clock source, so they must be asked for. Android's USB audio
     * driver owns the control interface, and usbfs refuses class requests to an interface another driver
     * holds. So the control interface is claimed for the duration of the request and handed back after;
     * the answer is cached per device so playback is not interrupted again on every refresh.
     */
    private fun withUac2Rates(connection: UsbDeviceConnection, device: UsbDevice, d: UsbAudioDescriptor, notes: MutableList<String>): UsbAudioDescriptor {
        if (d.uacVersion != 2) return d
        val control = d.audioControlInterface
        if (control == null) {
            notes += "UAC 2.0 device without an audio control interface in its descriptors."
            return d
        }
        val controlIf = findInterface(device, control, 0)
        var claimed = false
        val streams = d.streams.map { s ->
            val clock = s.clockSourceId
            if (clock == null) {
                notes += "Stream on interface ${s.interfaceNumber}: its terminal does not name a clock source."
                return@map s
            }
            val key = "${device.vendorId}:${device.productId}:$clock"
            val cached = rateCache[key]
            if (cached != null) {
                notes += cached.second.map { "$it (cached until the DAC is unplugged)" }
                return@map s.copy(rates = cached.first)
            }
            if (!claimed && controlIf != null) claimed = connection.claimInterface(controlIf, true)
            val own = mutableListOf("Rate query: clock source $clock on control interface $control, interface claimed: $claimed.")
            val rates = queryRates(connection, clock, control, own)
            rateCache[key] = rates to own
            notes += own
            s.copy(rates = rates)
        }
        if (claimed && controlIf != null) connection.releaseInterface(controlIf)
        return d.copy(streams = streams)
    }

    private fun queryRates(connection: UsbDeviceConnection, clockId: Int, controlInterface: Int, notes: MutableList<String>): List<UsbRateRange> {
        val value = 0x01 shl 8 // CS_SAM_FREQ_CONTROL, channel 0
        val index = (clockId shl 8) or controlInterface
        // One read with room for 32 sub-ranges. Some devices answer badly to a 2-byte probe.
        val buffer = ByteArray(UsbAudioDescriptorParser.uac2RangeResponseLength(32))
        var read = connection.controlTransfer(REQUEST_TYPE_IN_CLASS_INTERFACE, REQUEST_RANGE, value, index, buffer, buffer.size, CONTROL_TIMEOUT_MS)
        notes += "GET RANGE (full buffer): ${if (read < 0) "failed ($read)" else "$read bytes"}."
        if (read < 2) {
            val head = ByteArray(2)
            val got = connection.controlTransfer(REQUEST_TYPE_IN_CLASS_INTERFACE, REQUEST_RANGE, value, index, head, head.size, CONTROL_TIMEOUT_MS)
            notes += "GET RANGE (2-byte header): ${if (got < 0) "failed ($got)" else "$got bytes"}."
            if (got < 2) return emptyList()
            val count = (head[0].toInt() and 0xFF) or ((head[1].toInt() and 0xFF) shl 8)
            if (count == 0) return emptyList()
            val full = ByteArray(UsbAudioDescriptorParser.uac2RangeResponseLength(count))
            read = connection.controlTransfer(REQUEST_TYPE_IN_CLASS_INTERFACE, REQUEST_RANGE, value, index, full, full.size, CONTROL_TIMEOUT_MS)
            notes += "GET RANGE (${count} ranges): ${if (read < 0) "failed ($read)" else "$read bytes"}."
            if (read < 2) return emptyList()
            full.copyInto(buffer, 0, 0, minOf(full.size, buffer.size))
        }
        return UsbAudioDescriptorParser.parseUac2RateRanges(buffer, read).also { notes += "Parsed ${it.size} rate entries." }
    }

    private fun findInterface(device: UsbDevice, id: Int, alternate: Int): UsbInterface? =
        (0 until device.interfaceCount).map { device.getInterface(it) }.firstOrNull { it.id == id && it.alternateSetting == alternate }

    private fun readSystemRoutes(): List<SystemUsbRoute> {
        val manager = audio ?: return emptyList()
        return manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            .filter { it.type == AudioDeviceInfo.TYPE_USB_DEVICE || it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
            .map {
                SystemUsbRoute(
                    productName = it.productName?.toString()?.takeIf { n -> n.isNotBlank() },
                    typeLabel = if (it.type == AudioDeviceInfo.TYPE_USB_HEADSET) "USB headset" else "USB device",
                    sampleRatesHz = it.sampleRates.sorted(),
                    channelCounts = it.channelCounts.sorted(),
                    encodings = it.encodings.map(::encodingLabel).distinct(),
                )
            }
    }

    private fun encodingLabel(encoding: Int): String = when (encoding) {
        AudioFormat.ENCODING_PCM_8BIT -> "PCM 8-bit"
        AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
        AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit packed"
        AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
        AudioFormat.ENCODING_PCM_FLOAT -> "PCM float"
        else -> "Other ($encoding)"
    }

    private fun log(message: String) {
        scope.launch { events.record("usb", message) }
    }

    private companion object {
        const val ACTION_PERMISSION = "com.aether.hifi.USB_PERMISSION"
        const val REQUEST_TYPE_IN_CLASS_INTERFACE = 0xA1
        const val REQUEST_RANGE = 0x02
        const val REQUEST_CUR = 0x01
        const val CS_MUTE = 0x01
        const val CS_VOLUME = 0x02
        const val UAC1_GET_CUR = 0x81
        const val UAC1_GET_MIN = 0x82
        const val UAC1_GET_MAX = 0x83
        const val UAC1_GET_RES = 0x84
        const val CS_SAM_FREQ = 0x0100
        const val REQUEST_SET_CLASS_INTERFACE = 0x21
        const val REQUEST_SET_CLASS_ENDPOINT = 0x22
        const val REQUEST_GET_CLASS_ENDPOINT = 0xA2
        const val CONTROL_TIMEOUT_MS = 1_000
        const val HANDBACK_SETTLE_MS = 1_500L
        const val RESET_SETTLE_MS = 1_500L
    }
}
