package com.aether.hifi.core.common

import java.util.Locale
import kotlinx.coroutines.flow.StateFlow

/**
 * USB Audio Class facts read from the DAC itself (its descriptors). Nothing here is guessed:
 * a value the device did not report stays null / empty and the UI shows "Not available".
 */
enum class UsbSyncType(val label: String) {
    None("None"),
    Asynchronous("Asynchronous"),
    Adaptive("Adaptive"),
    Synchronous("Synchronous"),
}

/** One supported sample rate, or a continuous range when [minHz] != [maxHz]. */
data class UsbRateRange(val minHz: Int, val maxHz: Int) {
    val isDiscrete: Boolean get() = minHz == maxHz

    operator fun contains(hz: Int): Boolean = hz in minHz..maxHz
}

/** One endpoint of a streaming setting, as the descriptor lists it. Shown so what the DAC really offers is visible. */
data class UsbEndpointInfo(
    val address: Int,
    val attributes: Int,
    val maxPacketBytes: Int,
    val interval: Int,
    val refresh: Int,
    val synchAddress: Int,
) {
    val isIn: Boolean get() = (address and 0x80) != 0
    val isIsochronous: Boolean get() = (attributes and 0x03) == 1

    fun describe(): String {
        val sync = when ((attributes shr 2) and 0x03) { 1 -> "async"; 2 -> "adaptive"; 3 -> "sync"; else -> "no sync" }
        val usage = when ((attributes shr 4) and 0x03) { 1 -> ", feedback"; 2 -> ", implicit feedback"; else -> "" }
        return "0x%02X %s, %s %s%s, %d bytes/packet, bInterval %d, bRefresh %d, bSynchAddress 0x%02X".format(
            address, if (isIn) "IN" else "OUT", if (isIsochronous) "isochronous" else "other type", sync, usage,
            maxPacketBytes, interval, refresh, synchAddress,
        )
    }
}

/** One streaming alternate setting of the device (one way of sending audio to it). */
data class UsbAudioStream(
    val interfaceNumber: Int,
    val alternateSetting: Int,
    val endpointAddress: Int,
    val maxPacketBytes: Int,
    val syncType: UsbSyncType,
    val hasFeedbackEndpoint: Boolean,
    val isPcm: Boolean?,
    val channels: Int?,
    val subslotBytes: Int?,
    val bitResolution: Int?,
    val rates: List<UsbRateRange>,
    val terminalLink: Int?,
    val clockSourceId: Int?,
    /** bInterval of the data endpoint: one packet every 2^(value-1) frames (full speed) or microframes (high speed). */
    val intervalExponent: Int = 1,
    /** Feedback endpoint of an asynchronous DAC (IN, tells the host the DAC's real clock rate), or null. */
    val feedbackEndpoint: Int? = null,
    val feedbackMaxPacketBytes: Int = 0,
    /** The DAC sends one feedback report every 2^value bus units (ms at full speed, 125 us at high speed). */
    val feedbackExponent: Int = 0,
    /** Every endpoint this setting lists, in descriptor order. */
    val endpoints: List<UsbEndpointInfo> = emptyList(),
) {
    /** Endpoint direction bit: 0 = host to device (playback). */
    val isPlayback: Boolean get() = (endpointAddress and 0x80) == 0

    val maxRateHz: Int? get() = rates.maxOfOrNull { it.maxHz }
}

/** A Feature Unit: where the DAC keeps its volume and mute controls. [controls] holds one bitmap per channel, master first. */
data class UsbFeatureUnit(val unitId: Int, val sourceId: Int, val controls: List<Int>)

data class UsbAudioDescriptor(
    /** 1 for UAC 1.0, 2 for UAC 2.0, null if the audio control header was not found. */
    val uacVersion: Int?,
    val audioControlInterface: Int?,
    val streams: List<UsbAudioStream>,
    val featureUnits: List<UsbFeatureUnit> = emptyList(),
) {
    val playbackStreams: List<UsbAudioStream> get() = streams.filter { it.isPlayback }
    val maxPlaybackRateHz: Int? get() = playbackStreams.mapNotNull { it.maxRateHz }.maxOrNull()
    val maxPlaybackBitResolution: Int? get() = playbackStreams.mapNotNull { it.bitResolution }.maxOrNull()

    /** The playback setting with the deepest bit depth, then the highest rate. Used to test access, not to pick a format for playback. */
    val bestPlaybackStream: UsbAudioStream?
        get() = playbackStreams.maxByOrNull { (it.bitResolution ?: 0) * 10_000_000L + (it.maxRateHz ?: 0) }
}

/** What Android's own audio framework reports for a USB output. This is what apps can actually use today. */
data class SystemUsbRoute(
    val productName: String?,
    val typeLabel: String,
    /** Empty means Android did not list specific rates (any rate may be accepted). */
    val sampleRatesHz: List<Int>,
    val channelCounts: List<Int>,
    val encodings: List<String>,
)

data class UsbAudioDevice(
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val manufacturer: String?,
    val product: String?,
    val hasPermission: Boolean,
    val descriptor: UsbAudioDescriptor?,
    /** Why the descriptor could not be read, when [hasPermission] is true but [descriptor] is null. */
    val descriptorError: String?,
    /** Plain-language trace of what was asked of the device and what came back (for the rate query). */
    val notes: List<String> = emptyList(),
)

/** The DAC's own volume and mute for the playback path of one stream. Channel 0 is the master. */
data class UsbVolumeControl(
    val unitId: Int,
    val uacVersion: Int,
    val volumeChannels: List<Int>,
    val muteChannels: List<Int>,
    /** False when the DAC says the control is read-only (UAC 2.0 only). */
    val volumeWritable: Boolean,
)

/** Finds the Feature Unit directly behind the stream's input terminal. Null when there is none, never a guess. */
fun UsbAudioDescriptor.volumeControlFor(stream: UsbAudioStream): UsbVolumeControl? {
    val link = stream.terminalLink ?: return null
    val unit = featureUnits.firstOrNull { it.sourceId == link } ?: return null
    val v2 = uacVersion == 2
    fun hasVolume(w: Int) = if (v2) ((w shr 2) and 3) != 0 else (w and 0x02) != 0
    fun hasMute(w: Int) = if (v2) (w and 3) != 0 else (w and 0x01) != 0
    fun volumeWritable(w: Int) = if (v2) ((w shr 2) and 3) == 3 else true
    val master = unit.controls.getOrNull(0)
    val volume = if (master != null && hasVolume(master)) listOf(0) else (1 until unit.controls.size).filter { hasVolume(unit.controls[it]) }
    val mute = if (master != null && hasMute(master)) listOf(0) else (1 until unit.controls.size).filter { hasMute(unit.controls[it]) }
    if (volume.isEmpty() && mute.isEmpty()) return null
    return UsbVolumeControl(unit.unitId, if (v2) 2 else 1, volume, mute, volume.all { volumeWritable(unit.controls[it]) })
}

/** Volume range in 1/256 dB, as USB Audio reports it. */
data class UsbVolumeRange(val min: Int, val max: Int, val step: Int)

const val USB_VOLUME_MINUS_INFINITY = -32768

/** "-12.5 dB", or "mute floor" for the lowest value. [raw] is in 1/256 dB. */
fun formatVolumeDb(raw: Int): String =
    if (raw <= USB_VOLUME_MINUS_INFINITY) "-inf dB" else String.format(Locale.US, "%.1f dB", raw / 256.0)

fun decodeSigned16(lo: Byte, hi: Byte): Int = ((hi.toInt() shl 8) or (lo.toInt() and 0xFF)).toShort().toInt()

fun encodeSigned16(v: Int): ByteArray = byteArrayOf(v.toByte(), (v shr 8).toByte())

/** UAC 2.0 RANGE answer for the volume control: wNumSubRanges, then (min, max, res) as 2-byte values. First sub-range wins. */
fun parseUac2VolumeRange(data: ByteArray, length: Int = data.size): UsbVolumeRange? {
    val size = minOf(length, data.size)
    if (size < 8) return null
    val count = (data[0].toInt() and 0xFF) or ((data[1].toInt() and 0xFF) shl 8)
    if (count < 1) return null
    val min = decodeSigned16(data[2], data[3])
    val max = decodeSigned16(data[4], data[5])
    val res = decodeSigned16(data[6], data[7])
    return if (max < min) null else UsbVolumeRange(min, max, if (res <= 0) 1 else res)
}

/** Snaps a requested value to the DAC's steps and keeps it inside its range. */
fun UsbVolumeRange.snap(raw: Int): Int {
    val clamped = raw.coerceIn(min, max)
    return min + ((clamped - min + step / 2) / step) * step
}

// ---- Hearing safety: where a session starts and what is remembered per DAC ---------------------------

/** A new session never starts louder than this many dB below the DAC's maximum. Going above it takes the slider. */
const val START_CEILING_BELOW_MAX_DB = 30

/** With nothing saved for a DAC, a session starts this many dB below its maximum. */
const val DEFAULT_START_BELOW_MAX_DB = 45

/** Whether AETHER can limit the level of a DAC at all. */
enum class VolumeSafety {
    /** The DAC has a writable volume: AETHER sets a safe level before any audio. */
    Settable,
    /** The DAC shows its volume but will not take changes. */
    ReadOnly,
    /** No volume control AETHER can reach. */
    None,
}

fun UsbAudioDescriptor.volumeSafety(stream: UsbAudioStream?): VolumeSafety {
    val control = stream?.let { volumeControlFor(it) } ?: return VolumeSafety.None
    return if (control.volumeChannels.isNotEmpty() && control.volumeWritable) VolumeSafety.Settable else VolumeSafety.ReadOnly
}

/** One line to show wherever a session can start, in words nobody can read as reassuring when it is not. */
fun VolumeSafety.warning(): String? = when (this) {
    VolumeSafety.Settable -> null
    VolumeSafety.ReadOnly -> "WARNING: this DAC's volume is read-only. AETHER cannot lower it, so audio plays at whatever level the DAC is at now, which may be full volume."
    VolumeSafety.None -> "WARNING: AETHER cannot reach any volume control on this DAC, so it cannot limit the level. Audio plays at the DAC's current level, which may be full volume."
}

/** Where a session starts, and why. [raw] is in 1/256 dB. */
data class StartVolumePlan(val raw: Int, val reason: String, val rangeTooShallow: Boolean)

/**
 * The level a new session starts at.
 * - [keep]: set only when a session is being re-opened for the next file; its level carries over unchanged.
 * - Otherwise the level saved for this DAC, but never above the start ceiling (max - 30 dB). A saved level above
 *   it is not restored: the session starts at the ceiling and the listener raises it on purpose.
 * - Nothing saved: [DEFAULT_START_BELOW_MAX_DB] below the DAC's maximum, never the maximum.
 * A range too small to reach these levels is flagged, because even its lowest step may then be loud.
 */
fun planStartVolume(range: UsbVolumeRange, saved: Int?, keep: Int? = null): StartVolumePlan {
    val ceiling = range.snap(range.max - START_CEILING_BELOW_MAX_DB * 256)
    val fallback = range.snap(range.max - DEFAULT_START_BELOW_MAX_DB * 256)
    val shallow = range.max - range.min < START_CEILING_BELOW_MAX_DB * 256
    return when {
        keep != null -> StartVolumePlan(range.snap(keep), "kept from the session that is continuing", shallow)
        saved == null -> StartVolumePlan(fallback, "nothing saved for this DAC, so it starts low (${DEFAULT_START_BELOW_MAX_DB} dB below its maximum)", shallow)
        saved > ceiling -> StartVolumePlan(ceiling, "the saved level ${formatVolumeDb(saved)} is above the start limit (${START_CEILING_BELOW_MAX_DB} dB below the maximum), so it starts at the limit and you raise it with the slider", shallow)
        else -> StartVolumePlan(range.snap(saved), "restored the level saved for this DAC", shallow)
    }
}

/** True when every channel that could be read is within one step of [target] and none was unreadable. */
fun volumeConfirmed(read: List<Int?>, target: Int, step: Int): Boolean =
    read.isNotEmpty() && read.all { it != null && kotlin.math.abs(it - target) <= step.coerceAtLeast(1) }

/** Key under which a DAC's level is remembered: vendor and product, plus the serial number when the DAC reports one. */
fun dacVolumeKey(vendorId: Int, productId: Int, serial: String?): String {
    val base = "%04x:%04x".format(vendorId, productId)
    val s = serial?.trim().orEmpty()
    return if (s.isEmpty()) base else "$base:$s"
}

/** Whether and how this setting gets feedback from the DAC. Plain words, for the card. */
fun UsbAudioStream.feedbackStatus(): String = when {
    syncType != UsbSyncType.Asynchronous ->
        "Not needed: this DAC is ${syncType.label.lowercase()}, so it follows the host's clock."
    feedbackEndpoint != null ->
        "Found: endpoint 0x%02X, %d-byte reports, one every 2^%d bus units.".format(feedbackEndpoint, feedbackMaxPacketBytes, feedbackExponent)
    else ->
        "Not found: the DAC says it is asynchronous but lists no feedback endpoint. AETHER then sends at the nominal rate, " +
            "and on a long track the two clocks can drift apart."
}

private val errnoNames = mapOf(
    1 to "EPERM", 2 to "ENOENT", 5 to "EIO", 9 to "EBADF", 11 to "EAGAIN", 12 to "ENOMEM", 16 to "EBUSY", 18 to "EXDEV",
    19 to "ENODEV", 22 to "EINVAL", 32 to "EPIPE", 62 to "ETIME", 71 to "EPROTO", 75 to "EOVERFLOW", 84 to "EILSEQ",
    104 to "ECONNRESET", 108 to "ESHUTDOWN", 110 to "ETIMEDOUT", 115 to "EINPROGRESS",
)

/** "ENODEV (19)". Accepts a positive errno or a negative USB status such as -71. */
fun usbErrnoName(code: Int): String {
    val c = if (code < 0) -code else code
    return errnoNames[c]?.let { "$it ($c)" } ?: "error $c"
}

/** "-71x12,-75x3" to "EPROTO ×12, EOVERFLOW ×3". "none" or blank gives null. */
fun describeStatusHistogram(text: String?): String? {
    if (text.isNullOrBlank() || text == "none") return null
    return text.split(',').joinToString(", ") { part ->
        val i = part.indexOf('x')
        if (i <= 0) part else {
            val code = part.substring(0, i).toIntOrNull()
            if (code == null) part else "${usbErrnoName(code)} ×${part.substring(i + 1)}"
        }
    }
}

/**
 * Explains why a direct stream ended on its own, from the native statistics, or null when it did not.
 * Tells a real removal (the kernel reports the device gone) from an endpoint that was shut down while the device
 * is still attached, and from a handle the app itself closed.
 */
fun describeInterruption(stats: Map<String, String>): String? {
    val kind = stats["disconnect"] ?: return null
    if (kind == "none") return null
    val code = stats["disconnect_code"]?.toIntOrNull() ?: 0
    val seconds = (stats["disconnect_ms"]?.toLongOrNull() ?: 0L) / 1000.0
    val after = "after %.1f s".format(java.util.Locale.US, seconds)
    val where = when (stats["disconnect_source"]) {
        "reap" -> "collecting finished transfers"
        "submit" -> "sending a transfer"
        "poll_hup" -> "waiting for the device"
        "poll_nval" -> "waiting for the device"
        "urb_status" -> "a transfer's own status"
        else -> "the stream"
    }
    val name = if (code != 0) usbErrnoName(code) else "a hang-up signal"
    return when (kind) {
        "kernel_removed" -> "The kernel reports the DAC as removed ($name while $where, $after). That is a real disconnect or power loss at the USB level, not a software stop."
        "shutdown_attached" -> "A transfer was shut down ($name, $after) but the kernel still lists the DAC as attached. The DAC did not leave: something reset or reconfigured it (the DAC itself, Android, or a USB reset)."
        "shutdown_unknown" -> "A transfer was shut down ($name, $after) and the kernel could not be asked whether the DAC is still attached."
        "descriptor_closed" -> "The app's USB connection was closed underneath the stream ($name while $where, $after). That is an app-side fault, not the DAC."
        else -> "The stream stopped on $name while $where, $after."
    }
}

/** The one format the test tone uses: 16-bit stereo PCM, 48 kHz if the DAC lists it (else 44.1 kHz). */
data class ToneFormat(val stream: UsbAudioStream, val rateHz: Int, val rateListed: Boolean)

/**
 * Picks the stream for the test tone. 16-bit stereo is the smallest case: it needs no bit-depth tricks,
 * so a failure points at the transport and not at sample packing. Returns null when the DAC offers none.
 */
fun selectToneFormat(descriptor: UsbAudioDescriptor): ToneFormat? {
    val candidates = descriptor.playbackStreams.filter {
        it.isPcm != false && it.bitResolution == 16 && it.subslotBytes == 2 && it.channels == 2 && it.endpointAddress >= 0
    }
    for (rate in listOf(48_000, 44_100)) {
        candidates.firstOrNull { s -> s.rates.any { rate in it } }?.let { return ToneFormat(it, rate, rateListed = true) }
    }
    // UAC 2.0 rates may be unreadable. Try 48 kHz anyway and say the rate was not confirmed beforehand.
    return candidates.firstOrNull { it.rates.isEmpty() }?.let { ToneFormat(it, 48_000, rateListed = false) }
}

/** Outcome of matching a file to what the DAC accepts. Never converts: a file is played as it is or refused. */
sealed interface FormatDecision {
    data class Ok(val stream: UsbAudioStream, val rateHz: Int, val rateListed: Boolean) : FormatDecision
    data class Refused(val reason: String) : FormatDecision
}

/**
 * Finds the playback setting that carries a file untouched: same rate, same channel count, and a sample slot at least
 * as deep as the file (extra low bits are zero, which loses nothing). Picks the tightest fit. There is no resampling
 * and no bit-depth reduction here, so when nothing fits the answer is a plain reason, not a silent conversion.
 */
fun selectPlaybackFormat(descriptor: UsbAudioDescriptor, rateHz: Int, bits: Int, channels: Int): FormatDecision {
    val playback = descriptor.playbackStreams.filter { it.isPcm != false && it.bitResolution != null && it.subslotBytes != null }
    if (playback.isEmpty()) return FormatDecision.Refused("The DAC lists no PCM playback format.")
    val sameChannels = playback.filter { it.channels == channels }
    if (sameChannels.isEmpty()) {
        val offered = playback.mapNotNull { it.channels }.distinct().sorted().joinToString(", ")
        return FormatDecision.Refused("The file has $channels channel(s); the DAC offers $offered. Channel mapping is not done in the direct path.")
    }
    val deepEnough = sameChannels.filter { (it.bitResolution ?: 0) >= bits && (it.subslotBytes ?: 0) * 8 >= bits }
    if (deepEnough.isEmpty()) {
        val most = sameChannels.maxOf { it.bitResolution ?: 0 }
        return FormatDecision.Refused("The file is $bits-bit; this DAC takes at most $most-bit. Reducing bit depth would not be bit-perfect, so nothing is played.")
    }
    val listed = deepEnough.filter { s -> s.rates.any { rateHz in it } }
    val chosen = (listed.ifEmpty { deepEnough.filter { it.rates.isEmpty() } })
        .minWithOrNull(compareBy<UsbAudioStream> { it.bitResolution ?: 0 }.thenBy { it.subslotBytes ?: 0 })
    if (chosen == null) {
        val offered = deepEnough.flatMap { it.rates }.distinct().sortedBy { it.minHz }
        return FormatDecision.Refused(
            "The DAC does not list ${formatSampleRate(rateHz)}" + (formatRateRanges(offered)?.let { " (it lists $it)" } ?: "") +
                ". Resampling would not be bit-perfect, so nothing is played.",
        )
    }
    return FormatDecision.Ok(chosen, rateHz, rateListed = chosen.rates.isNotEmpty())
}

enum class CheckResult(val label: String) {
    Pass("pass"), Fail("FAIL"), NotChecked("not checked"), ByDesign("by design"),
}

data class VerdictCheck(val title: String, val result: CheckResult, val detail: String)

enum class VerdictLevel { Verified, Partial, Interrupted, Failed }

/** The honest answer to "was this bit-perfect?", with every check shown. */
data class BitPerfectVerdict(val level: VerdictLevel, val headline: String, val checks: List<VerdictCheck>) {
    /** One line for the event log: the same headline the card shows, then which checks failed and which were not made. */
    fun logLine(): String = buildList {
        add(headline)
        checks.filter { it.result == CheckResult.Fail }.takeIf { it.isNotEmpty() }?.let { f -> add("failed: " + f.joinToString(", ") { it.title }) }
        checks.filter { it.result == CheckResult.NotChecked }.takeIf { it.isNotEmpty() }?.let { n -> add("not checked: " + n.joinToString(", ") { it.title }) }
    }.joinToString(" | ")
}

/** How a direct session ended. */
sealed interface SessionEnd {
    object Finished : SessionEnd
    object StoppedByUser : SessionEnd
    /** The stream ended by itself; [text] says why (see [describeInterruption]). */
    data class Interrupted(val text: String) : SessionEnd
}

/** Facts about the setup that the stream statistics cannot tell. */
data class DirectPlaybackContext(
    val fileBits: Int,
    val slotBits: Int,
    val slotBytes: Int,
    val rateHz: Int,
    /** True/false when the DAC reported its clock after it was set, null when it reported nothing. */
    val dacConfirmedRate: Boolean?,
    val feedbackUsed: Boolean,
)

private const val TRANSFER_CHECK = "No gaps or transfer errors"

/**
 * Turns the key=value statistics of the native stream into a verdict. Pure, so it is unit tested.
 *
 * "Decode matches the file" passes in two ways: the whole file was decoded during this session and its MD5 matched, or
 * the file had been fully checked earlier (see FileCheckInfo) and every block decoded now is identical to that checked
 * decode. The second lets a stopped playback reach "Verified" without playing to the end.
 */
fun evaluateBitPerfect(stats: Map<String, String>, ctx: DirectPlaybackContext, end: SessionEnd = SessionEnd.StoppedByUser): BitPerfectVerdict {
    fun long(key: String): Long = stats[key]?.toLongOrNull() ?: 0L
    val checks = mutableListOf<VerdictCheck>()
    val chunkFrames = long("chunk_frames").coerceAtLeast(1)
    fun secondsOf(blocks: Long) = blocks * chunkFrames / ctx.rateHz.coerceAtLeast(1)

    val md5 = stats["md5"]
    val refCompared = long("ref_chunks_compared")
    val refMatched = long("ref_chunks_matched")
    val refUsable = stats["ref_md5"] == "match"
    val refOk = refUsable && refCompared > 0 && refMatched == refCompared
    val refBad = refUsable && refCompared > 0 && refMatched < refCompared
    val decodeTitle = "Decode matches the file"
    val decodeCheck = when {
        md5 == "match" -> VerdictCheck(decodeTitle, CheckResult.Pass, "The whole file was decoded and its MD5 equals the MD5 stored inside the file.")
        md5 == "skipped" && !refOk && !refBad -> VerdictCheck(decodeTitle, CheckResult.NotChecked, "You moved within the file (seek), so its whole-file MD5 could not be completed. Check the file first with \"Check a FLAC file\" and this can pass.")
        md5 == "mismatch" -> VerdictCheck(decodeTitle, CheckResult.Fail, "The decoded audio does not match the MD5 stored in the file: the file is damaged or the decoder failed.")
        refBad -> VerdictCheck(decodeTitle, CheckResult.Fail, "This decode differs from the earlier full check of the file; the first difference is in block ${stats["ref_first_mismatch"] ?: "?"}.")
        refOk -> VerdictCheck(decodeTitle, CheckResult.Pass, "All $refCompared decoded blocks (about ${secondsOf(refCompared)} s) are identical to the earlier full check of this file, whose MD5 matched.")
        md5 == "not_stored" -> VerdictCheck(decodeTitle, CheckResult.NotChecked, "This file stores no MD5, so the decode cannot be proven.")
        else -> VerdictCheck(decodeTitle, CheckResult.NotChecked, "Playback stopped before the whole file was decoded. Use \"Check a FLAC file\" first and this check can pass without playing to the end.")
    }
    checks += decodeCheck

    val compared = long("chunks_compared")
    val matched = long("chunks_matched")
    val bytesTitle = "Bytes sent match the decode"
    checks += when {
        compared == 0L -> VerdictCheck(bytesTitle, CheckResult.NotChecked, "Too little was played to compare.")
        matched == compared -> VerdictCheck(bytesTitle, CheckResult.Pass, "$compared of $compared blocks (about ${secondsOf(compared)} s) sent to the DAC were byte-for-byte what the decoder produced.")
        else -> VerdictCheck(bytesTitle, CheckResult.Fail, "$matched of $compared blocks matched; the first difference is in block ${stats["first_mismatch"] ?: "?"}.")
    }

    val underruns = long("underrun_frames")
    val errors = long("packet_errors")
    val failures = long("submit_failures")
    val gone = stats["device_gone"] == "1"
    val interruption = (end as? SessionEnd.Interrupted)?.text
    val packetCodes = describeStatusHistogram(stats["packet_status_hist"])
    val urbCodes = describeStatusHistogram(stats["urb_status_hist"])
    checks += if (underruns == 0L && errors == 0L && failures == 0L && !gone && interruption == null) {
        VerdictCheck(TRANSFER_CHECK, CheckResult.Pass, "No silence had to be inserted and no USB packet failed.")
    } else {
        VerdictCheck(
            TRANSFER_CHECK,
            CheckResult.Fail,
            buildString {
                interruption?.let { append(it).append(' ') }
                if (underruns > 0) append("$underruns frames of silence were inserted because the decoder fell behind. ")
                if (errors > 0) append("$errors USB packets reported errors${packetCodes?.let { " ($it)" } ?: ""}. ")
                if (failures > 0) append("$failures transfers were refused (last errno ${stats["last_submit_errno"] ?: "?"}). ")
                if (urbCodes != null) append("Transfer status codes: $urbCodes. ")
                if (gone && interruption == null) append("The DAC disappeared.")
            }.trim(),
        )
    }

    val rampFrames = long("ramp_frames")
    if (rampFrames > 0) {
        checks += VerdictCheck(
            "Fades at pause, seek, skip and stop",
            CheckResult.ByDesign,
            "${rampFrames * 1000 / ctx.rateHz.coerceAtLeast(1)} ms of fade were applied so those actions do not click. The byte check compares the samples before the fade, so the fades are the only intended difference from the file.",
        )
    }
    checks += VerdictCheck("No processing", CheckResult.ByDesign, "This path has no volume, EQ, resampling, dither or channel mixing. Samples go from the decoder to the DAC unchanged.")
    checks += VerdictCheck(
        "Sample format",
        CheckResult.Pass,
        if (ctx.fileBits == ctx.slotBits) "${ctx.fileBits}-bit file in ${ctx.slotBits}-bit slots."
        else "${ctx.fileBits}-bit file in ${ctx.slotBits}-bit slots: the extra low bits are zero, which loses nothing.",
    )
    checks += when (ctx.dacConfirmedRate) {
        true -> VerdictCheck("DAC clock", CheckResult.Pass, "The DAC confirmed ${formatSampleRate(ctx.rateHz)}." + if (ctx.feedbackUsed) " Its feedback keeps the host in step with its clock." else "")
        false -> VerdictCheck("DAC clock", CheckResult.Fail, "The DAC reported a different rate than ${formatSampleRate(ctx.rateHz)}.")
        null -> VerdictCheck("DAC clock", CheckResult.NotChecked, "The DAC did not report its rate after it was set, so the rate is requested but not confirmed." + if (ctx.feedbackUsed) " Feedback is in use." else "")
    }

    val failed = checks.filter { it.result == CheckResult.Fail }
    val fullyProven = decodeCheck.result == CheckResult.Pass && compared > 0 && matched == compared
    val (level, headline) = when {
        failed.isNotEmpty() && end is SessionEnd.Interrupted && failed.all { it.title == TRANSFER_CHECK } ->
            VerdictLevel.Interrupted to "Interrupted"
        failed.isNotEmpty() -> VerdictLevel.Failed to "Not bit-perfect"
        fullyProven -> VerdictLevel.Verified to
            if (ctx.dacConfirmedRate == null) "Bit-perfect to the USB port (verified; DAC clock not confirmed)" else "Bit-perfect to the USB port (verified)"
        else -> VerdictLevel.Partial to "Bit-perfect so far, not fully verified"
    }
    return BitPerfectVerdict(level, headline, checks)
}

/** Outcome of decoding a file without sound. */
enum class FileCheckResult { Match, Mismatch, NoMd5, Incomplete, Unreadable }

/** The state of the "Check a FLAC file" panel. */
data class FileCheckInfo(val uri: String, val running: Boolean, val lines: List<String>, val result: FileCheckResult? = null)

/** What the header of a FLAC file says. */
data class TrackHeader(val rateHz: Int, val channels: Int, val bits: Int, val totalFrames: Long)

/** How to get from the playing track to the next one. */
sealed interface Transition {
    /** Same rate and channels and the file fits the open DAC setting: the next track follows with no gap at all. */
    object Gapless : Transition
    /** The DAC must be set up again (another rate or depth). Works, but there is a short gap. */
    data class Reconfigure(val why: String) : Transition
    /** The DAC cannot carry the next file unchanged. */
    data class Refused(val reason: String) : Transition
}

fun planTransition(currentRateHz: Int, currentChannels: Int, currentSlotBits: Int, next: TrackHeader, descriptor: UsbAudioDescriptor): Transition {
    if (next.rateHz == currentRateHz && next.channels == currentChannels && next.bits <= currentSlotBits) return Transition.Gapless
    return when (val d = selectPlaybackFormat(descriptor, next.rateHz, next.bits, next.channels)) {
        is FormatDecision.Ok -> Transition.Reconfigure(
            "It is ${next.bits}-bit at ${formatSampleRate(next.rateHz)} while the DAC is set to $currentSlotBits-bit slots at ${formatSampleRate(currentRateHz)}, so the DAC is set up again with a short gap.",
        )
        is FormatDecision.Refused -> Transition.Refused(d.reason)
    }
}

enum class TrackStatus { Waiting, Playing, Played, Skipped, Refused, Failed }

data class DirectTrack(
    val uri: String,
    val name: String,
    val status: TrackStatus = TrackStatus.Waiting,
    val note: String? = null,
    val verdict: BitPerfectVerdict? = null,
)

/** The direct playback queue as the DAC Center shows it. */
data class DirectQueueInfo(
    val deviceName: String,
    val tracks: List<DirectTrack>,
    val currentIndex: Int,
    val paused: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val running: Boolean,
    /** Setup lines of the current session: format, clocking, feedback, endpoints, volume. */
    val lines: List<String>,
    val volume: DirectVolumeState? = null,
    /** Set while a session runs on a DAC whose level AETHER cannot limit. Always shown, in strong words. */
    val volumeWarning: String? = null,
    /** The level the slider may not exceed without the listener's deliberate action: shown so it is clear. */
    val startLimitRaw: Int? = null,
)

/** The DAC's own volume as read from it during a session. Null fields mean "not available". */
data class DirectVolumeState(
    val range: UsbVolumeRange?,
    val currentRaw: Int?,
    val muted: Boolean?,
    val hasMute: Boolean,
    val writable: Boolean,
)

/** What a direct session is doing, as plain lines for the DAC Center card. */
data class ToneInfo(
    val deviceName: String,
    val running: Boolean,
    val lines: List<String>,
    /** "tone" or "flac". */
    val kind: String = "tone",
    /** Set when a FLAC session has ended and its statistics were judged. */
    val verdict: BitPerfectVerdict? = null,
)

data class UsbAudioState(
    val usbHostSupported: Boolean = true,
    val devices: List<UsbAudioDevice> = emptyList(),
    val systemRoutes: List<SystemUsbRoute> = emptyList(),
    /** Result text of the exclusive-access test, by device name. */
    val probes: Map<String, String> = emptyMap(),
    val tone: ToneInfo? = null,
    val fileCheck: FileCheckInfo? = null,
    val queue: DirectQueueInfo? = null,
)

interface UsbAudioRepository {
    val state: StateFlow<UsbAudioState>

    /** Re-reads the connected devices and Android's audio routes. Cheap; safe to call on screen entry. */
    fun refresh()

    /** Shows Android's USB permission dialog for the device. The result arrives through [state]. */
    fun requestPermission(deviceName: String)

    /**
     * Briefly takes the device away from Android (claims the audio interface, switches to the best
     * playback setting, then gives it back) and reports each step. No audio is sent. Playback to this
     * DAC pauses for about a second.
     */
    fun probeExclusiveAccess(deviceName: String)

    /**
     * Plays a short sine tone straight to the DAC over USB, bypassing Android's mixer. It is a test of the
     * transport, not a player. [levelDb] is dB relative to full scale (negative). Stops by itself after 10 s.
     */
    fun startTestTone(deviceName: String, levelDb: Double)

    fun stopTestTone()

    /**
     * Plays one FLAC file straight to the DAC, unchanged, and checks the result (see [evaluateBitPerfect]).
     * [uri] is a content or file URI the app can read. Refuses with a reason when the DAC cannot carry the file as it is.
     */
    fun startFlacPlayback(deviceName: String, uri: String)

    /** Stops whichever direct session is running (tone or FLAC). */
    fun stopDirect()

    /**
     * Decodes a FLAC file completely without any sound and checks it against the MD5 stored in the file. Needs no
     * DAC. A file checked this way lets a later direct playback of it reach "Verified" without playing to the end.
     */
    fun verifyFlac(uri: String)

    /** Plays [uris] in order straight to the DAC, gapless where the files allow it. Replaces any running session. */
    fun startFlacQueue(deviceName: String, uris: List<String>, startIndex: Int = 0)

    fun pauseDirect(paused: Boolean)

    /** Moves within the current track. Lands on the start of a 4096-frame block, so it is accurate to about 0.1 s. */
    fun seekDirect(positionMs: Long)

    /** Next track (forward) or previous: restarts the track when more than 3 s in. */
    fun skipDirect(forward: Boolean)

    /** Sets the DAC's own volume in 1/256 dB, snapped to its steps. Only while a session holds the DAC. */
    fun setDacVolume(raw: Int)

    fun setDacMute(muted: Boolean)
}

/** "44.1, 48, 96 kHz" or "44.1 to 192 kHz" for a continuous range. */
fun formatRateRanges(ranges: List<UsbRateRange>): String? {
    if (ranges.isEmpty()) return null
    val discrete = ranges.filter { it.isDiscrete }.map { it.minHz }.distinct().sorted()
    val continuous = ranges.filterNot { it.isDiscrete }.sortedBy { it.minHz }
    val parts = mutableListOf<String>()
    if (discrete.isNotEmpty()) parts += discrete.joinToString(", ") { khz(it) } + " kHz"
    continuous.forEach { parts += "${khz(it.minHz)} to ${khz(it.maxHz)} kHz" }
    return parts.joinToString("; ")
}

private fun khz(hz: Int): String =
    if (hz % 1000 == 0) "${hz / 1000}" else String.format(Locale.US, "%.1f", hz / 1000.0)

/** "24-bit in 3-byte slots, 2 ch" (or null when the device did not report any of it). */
fun UsbAudioStream.formatLabel(): String? {
    val parts = mutableListOf<String>()
    bitResolution?.let { parts += "$it-bit" }
    subslotBytes?.let { parts += "$it-byte slots" }
    channels?.let { parts += formatChannels(it) }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(", ")
}

/**
 * Walks the raw configuration descriptors a device returns (UsbDeviceConnection.rawDescriptors)
 * and extracts the USB Audio Class 1.0 / 2.0 playback and capture streams.
 *
 * UAC 1.0 lists sample rates inside the descriptor. UAC 2.0 does not: rates live behind the
 * device's clock source and must be asked for with a control request ([parseUac2RateRanges]).
 * For UAC 2.0 the streams therefore come back with empty [UsbAudioStream.rates] and a
 * [UsbAudioStream.clockSourceId] to query.
 */
object UsbAudioDescriptorParser {
    private const val TYPE_INTERFACE = 0x04
    private const val TYPE_ENDPOINT = 0x05
    private const val TYPE_CS_INTERFACE = 0x24
    private const val CLASS_AUDIO = 0x01
    private const val SUBCLASS_CONTROL = 0x01
    private const val SUBCLASS_STREAMING = 0x02
    private const val PROTOCOL_UAC2 = 0x20

    private class Builder(val interfaceNumber: Int, val alt: Int, val protocol: Int) {
        var endpoint = -1
        var maxPacket = 0
        var interval = 1
        var sync = UsbSyncType.None
        var feedback = false
        var syncAddress = 0
        val endpoints = mutableListOf<UsbEndpointInfo>()
        var feedbackEndpoint = -1
        var feedbackMax = 0
        var feedbackExponent = 0
        var pcm: Boolean? = null
        var channels: Int? = null
        var subslot: Int? = null
        var bits: Int? = null
        var rates: List<UsbRateRange> = emptyList()
        var terminalLink: Int? = null
    }

    fun parse(raw: ByteArray): UsbAudioDescriptor {
        var version: Int? = null
        var acInterface: Int? = null
        var ifClass = -1
        var ifSub = -1
        var ifNumber = -1
        var current: Builder? = null
        val done = mutableListOf<Builder>()
        val featureUnits = mutableListOf<UsbFeatureUnit>()
        val inputTerminalClock = mutableMapOf<Int, Int>()
        val selectorFirstSource = mutableMapOf<Int, Int>()

        fun finish() {
            current?.let { if (it.endpoint >= 0) done += it }
            current = null
        }

        var i = 0
        while (i + 2 <= raw.size) {
            val len = u8(raw, i)
            if (len < 2 || i + len > raw.size) break
            val type = u8(raw, i + 1)
            when (type) {
                TYPE_INTERFACE -> {
                    finish()
                    if (len >= 9) {
                        ifNumber = u8(raw, i + 2)
                        val alt = u8(raw, i + 3)
                        ifClass = u8(raw, i + 5)
                        ifSub = u8(raw, i + 6)
                        val proto = u8(raw, i + 7)
                        if (ifClass == CLASS_AUDIO && ifSub == SUBCLASS_STREAMING) {
                            current = Builder(ifNumber, alt, proto)
                        }
                    }
                }

                TYPE_CS_INTERFACE -> if (len >= 3 && ifClass == CLASS_AUDIO) {
                    val sub = u8(raw, i + 2)
                    if (ifSub == SUBCLASS_CONTROL) {
                        when (sub) {
                            0x01 -> if (len >= 5) { // HEADER
                                version = u8(raw, i + 4) // high byte of bcdADC
                                acInterface = ifNumber
                            }
                            0x02 -> if (version == 2 && len >= 8) { // UAC2 INPUT_TERMINAL
                                inputTerminalClock[u8(raw, i + 3)] = u8(raw, i + 7)
                            }
                            0x06 -> if (len >= 7) { // FEATURE_UNIT: volume and mute live here
                                val v2 = version == 2
                                val size = if (v2) 4 else u8(raw, i + 5)
                                val first = if (v2) i + 5 else i + 6
                                val end = if (v2) i + len - 1 else i + len - 1  // the last byte is iFeature
                                val words = mutableListOf<Int>()
                                if (size in 1..4) {
                                    var at = first
                                    while (at + size <= end) {
                                        var w = 0
                                        for (b in 0 until size) w = w or (u8(raw, at + b) shl (8 * b))
                                        words += w
                                        at += size
                                    }
                                }
                                featureUnits += UsbFeatureUnit(u8(raw, i + 3), u8(raw, i + 4), words)
                            }
                            0x0B -> if (len >= 6) { // UAC2 CLOCK_SELECTOR: remember the first input
                                selectorFirstSource[u8(raw, i + 3)] = u8(raw, i + 5)
                            }
                        }
                    } else if (ifSub == SUBCLASS_STREAMING) {
                        current?.let { parseStreamingDescriptor(it, raw, i, len, sub, version) }
                    }
                }

                TYPE_ENDPOINT -> current?.let { b ->
                    if (len >= 7) {
                        val addr = u8(raw, i + 2)
                        val attrs = u8(raw, i + 3)
                        val wMax = u16(raw, i + 4)
                        b.endpoints += UsbEndpointInfo(
                            address = addr,
                            attributes = attrs,
                            maxPacketBytes = (wMax and 0x7FF) * (1 + ((wMax shr 11) and 0x03)),
                            interval = u8(raw, i + 6),
                            refresh = if (len >= 8) u8(raw, i + 7) else 0,
                            synchAddress = if (len >= 9) u8(raw, i + 8) else 0,
                        )
                        val isIsochronous = (attrs and 0x03) == 1
                        val usage = (attrs shr 4) and 0x03
                        if (isIsochronous) {
                            if (usage == 1) {
                                // UAC 2.0 style feedback endpoint: period is 2^(bInterval-1) bus units.
                                b.feedback = true
                                if ((addr and 0x80) != 0 && b.feedbackEndpoint < 0) {
                                    b.feedbackEndpoint = addr
                                    b.feedbackMax = u16(raw, i + 4) and 0x7FF
                                    b.feedbackExponent = (u8(raw, i + 6) - 1).coerceIn(0, 15)
                                }
                            } else if (b.endpoint >= 0 && (addr and 0x80) != 0 && addr == b.syncAddress && b.feedbackEndpoint < 0) {
                                // UAC 1.0 style synchronisation endpoint named by the data endpoint's bSynchAddress.
                                // Its bRefresh is the power of two of the report period in ms.
                                b.feedback = true
                                b.feedbackEndpoint = addr
                                b.feedbackMax = u16(raw, i + 4) and 0x7FF
                                b.feedbackExponent = (if (len >= 8) u8(raw, i + 7) else 0).coerceIn(0, 9)
                            } else if (b.endpoint < 0) {
                                val w = u16(raw, i + 4)
                                b.endpoint = addr
                                b.maxPacket = (w and 0x7FF) * (1 + ((w shr 11) and 0x03))
                                b.interval = u8(raw, i + 6).coerceIn(1, 16)
                                if (len >= 9) b.syncAddress = u8(raw, i + 8)
                                b.sync = when ((attrs shr 2) and 0x03) {
                                    1 -> UsbSyncType.Asynchronous
                                    2 -> UsbSyncType.Adaptive
                                    3 -> UsbSyncType.Synchronous
                                    else -> UsbSyncType.None
                                }
                            }
                        }
                    }
                }
            }
            i += len
        }
        finish()

        fun clockFor(terminal: Int?): Int? {
            val clock = terminal?.let { inputTerminalClock[it] } ?: return null
            return selectorFirstSource[clock] ?: clock
        }

        val streams = done.map {
            UsbAudioStream(
                interfaceNumber = it.interfaceNumber,
                alternateSetting = it.alt,
                endpointAddress = it.endpoint,
                maxPacketBytes = it.maxPacket,
                syncType = it.sync,
                hasFeedbackEndpoint = it.feedback,
                isPcm = it.pcm,
                channels = it.channels,
                subslotBytes = it.subslot,
                bitResolution = it.bits,
                rates = it.rates,
                terminalLink = it.terminalLink,
                clockSourceId = if (version == 2 || it.protocol == PROTOCOL_UAC2) clockFor(it.terminalLink) else null,
                intervalExponent = it.interval,
                // Feedback only matters when the DAC runs its own clock.
                feedbackEndpoint = it.feedbackEndpoint.takeIf { fb -> fb >= 0 && it.sync == UsbSyncType.Asynchronous },
                feedbackMaxPacketBytes = it.feedbackMax,
                feedbackExponent = it.feedbackExponent,
                endpoints = it.endpoints.toList(),
            )
        }
        return UsbAudioDescriptor(version, acInterface, streams, featureUnits)
    }

    private fun parseStreamingDescriptor(b: Builder, raw: ByteArray, i: Int, len: Int, sub: Int, version: Int?) {
        val uac2 = version == 2 || b.protocol == PROTOCOL_UAC2
        when (sub) {
            0x01 -> { // AS_GENERAL
                if (len < 4) return
                b.terminalLink = u8(raw, i + 3)
                if (uac2) {
                    if (len >= 11) {
                        val formatType = u8(raw, i + 5)
                        val formats = u32(raw, i + 6)
                        b.pcm = formatType == 1 && (formats and 1L) != 0L
                        b.channels = u8(raw, i + 10)
                    }
                } else if (len >= 7) {
                    b.pcm = u16(raw, i + 5) == 1 // wFormatTag 1 = PCM
                }
            }

            0x02 -> { // FORMAT_TYPE
                if (len < 6 || u8(raw, i + 3) != 1) return // only Type I (PCM-like) is parsed
                if (uac2) {
                    b.subslot = u8(raw, i + 4)
                    b.bits = u8(raw, i + 5)
                } else if (len >= 8) {
                    b.channels = u8(raw, i + 4)
                    b.subslot = u8(raw, i + 5)
                    b.bits = u8(raw, i + 6)
                    val count = u8(raw, i + 7)
                    val out = mutableListOf<UsbRateRange>()
                    if (count == 0) {
                        if (len >= 14) out += UsbRateRange(u24(raw, i + 8), u24(raw, i + 11))
                    } else {
                        for (k in 0 until count) {
                            val at = i + 8 + 3 * k
                            if (at + 3 > i + len) break
                            val hz = u24(raw, at)
                            out += UsbRateRange(hz, hz)
                        }
                    }
                    b.rates = out
                }
            }
        }
    }

    /**
     * Parses the answer to a UAC 2.0 sample-rate RANGE request: wNumSubRanges (2 bytes) then
     * MIN, MAX, RES (4 bytes each) per sub-range. A range with MIN == MAX is one discrete rate;
     * a range with a resolution is expanded to its discrete steps when it is small, else kept as a range.
     */
    fun parseUac2RateRanges(data: ByteArray, length: Int = data.size): List<UsbRateRange> {
        val size = minOf(length, data.size)
        if (size < 2) return emptyList()
        val count = u16(data, 0)
        val out = mutableListOf<UsbRateRange>()
        for (k in 0 until count) {
            val at = 2 + 12 * k
            if (at + 12 > size) break
            val min = u32(data, at)
            val max = u32(data, at + 4)
            val res = u32(data, at + 8)
            if (min <= 0L || max < min || max > Int.MAX_VALUE) continue
            if (min == max) {
                out += UsbRateRange(min.toInt(), max.toInt())
            } else if (res > 0L && (max - min) / res <= 16L) {
                var hz = min
                while (hz <= max) {
                    out += UsbRateRange(hz.toInt(), hz.toInt())
                    hz += res
                }
            } else {
                out += UsbRateRange(min.toInt(), max.toInt())
            }
        }
        return out
    }

    /** Total length to request after reading the 2-byte header of a RANGE answer. */
    fun uac2RangeResponseLength(numSubRanges: Int): Int = 2 + 12 * numSubRanges.coerceIn(0, 64)

    private fun u8(b: ByteArray, at: Int): Int = b[at].toInt() and 0xFF
    private fun u16(b: ByteArray, at: Int): Int = u8(b, at) or (u8(b, at + 1) shl 8)
    private fun u24(b: ByteArray, at: Int): Int = u8(b, at) or (u8(b, at + 1) shl 8) or (u8(b, at + 2) shl 16)
    private fun u32(b: ByteArray, at: Int): Long =
        (u8(b, at).toLong()) or (u8(b, at + 1).toLong() shl 8) or (u8(b, at + 2).toLong() shl 16) or (u8(b, at + 3).toLong() shl 24)
}
