package com.aether.hifi.feature.dac

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Slider
import com.aether.hifi.core.common.DirectQueueInfo
import com.aether.hifi.core.common.DirectVolumeState
import com.aether.hifi.core.common.TrackStatus
import com.aether.hifi.core.common.formatDuration
import com.aether.hifi.core.common.formatVolumeDb
import com.aether.hifi.core.common.START_CEILING_BELOW_MAX_DB
import com.aether.hifi.core.common.DEFAULT_START_BELOW_MAX_DB
import com.aether.hifi.core.common.VolumeSafety
import com.aether.hifi.core.common.snap
import com.aether.hifi.core.common.volumeSafety
import com.aether.hifi.core.common.warning
import com.aether.hifi.core.designsystem.StarSlider
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aether.hifi.core.common.FeatureStatus
import com.aether.hifi.core.common.BitPerfectVerdict
import com.aether.hifi.core.common.CheckResult
import com.aether.hifi.core.common.SystemUsbRoute
import com.aether.hifi.core.common.VerdictLevel
import com.aether.hifi.core.common.ToneInfo
import com.aether.hifi.core.common.UsbAudioDescriptor
import com.aether.hifi.core.common.UsbAudioDevice
import com.aether.hifi.core.common.UsbAudioRepository
import com.aether.hifi.core.common.UsbAudioState
import com.aether.hifi.core.common.FileCheckInfo
import com.aether.hifi.core.common.FileCheckResult
import com.aether.hifi.core.common.feedbackStatus
import com.aether.hifi.core.common.formatLabel
import com.aether.hifi.core.common.formatRateRanges
import com.aether.hifi.core.common.formatSampleRate
import com.aether.hifi.core.designsystem.AetherButton
import com.aether.hifi.core.designsystem.AetherDialog
import com.aether.hifi.core.designsystem.AetherColors
import com.aether.hifi.core.designsystem.AetherPanel
import com.aether.hifi.core.designsystem.AetherScreen
import com.aether.hifi.core.designsystem.AetherText
import com.aether.hifi.core.designsystem.BulletList
import com.aether.hifi.core.designsystem.DataRow
import com.aether.hifi.core.designsystem.StatusChip
import com.aether.hifi.core.designsystem.TagChip

/** Everything the screen can ask the player to do, so the composables below take one parameter instead of ten. */
class DacActions(
    val requestPermission: (String) -> Unit,
    val probe: (String) -> Unit,
    val startTone: (String, Double) -> Unit,
    val startQueue: (String, List<String>) -> Unit,
    val verifyFlac: (String) -> Unit,
    val pause: (Boolean) -> Unit,
    val seek: (Long) -> Unit,
    val skip: (Boolean) -> Unit,
    val setVolume: (Int) -> Unit,
    val setMute: (Boolean) -> Unit,
    val stop: () -> Unit,
)

@Composable
fun DacRoute(usb: UsbAudioRepository, nativeAvailable: Boolean, nativeDetail: String, modifier: Modifier = Modifier) {
    val vm: DacViewModel = viewModel(factory = DacViewModel.factory(usb))
    val state by vm.state.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { vm.refresh() }
    val actions = remember(vm) {
        DacActions(
            requestPermission = vm::requestPermission, probe = vm::probe, startTone = vm::startTone, startQueue = vm::startQueue,
            verifyFlac = vm::verifyFlac, pause = vm::pause, seek = vm::seek, skip = vm::skip, setVolume = vm::setVolume,
            setMute = vm::setMute, stop = vm::stopTone,
        )
    }
    DacScreen(state = state, nativeAvailable = nativeAvailable, nativeDetail = nativeDetail, actions = actions, modifier = modifier)
}

@Composable
fun DacScreen(
    state: UsbAudioState,
    nativeAvailable: Boolean,
    nativeDetail: String,
    actions: DacActions,
    modifier: Modifier = Modifier,
) {
    AetherScreen(
        title = "DAC Center",
        subtitle = "What your USB DAC says about itself",
        modifier = modifier,
        actions = { StatusChip(FeatureStatus.PartiallyImplemented) },
    ) {
        if (!state.usbHostSupported) {
            AetherPanel(title = "USB host not supported") {
                Text(
                    "This phone does not report USB host support, so it cannot talk to an external DAC.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AetherColors.Silver,
                )
            }
        } else if (state.devices.isEmpty()) {
            AetherPanel(title = "No USB audio device found") {
                BulletList(
                    listOf(
                        "Plug in the DAC or a USB-C audio cable. Adapters that only pass analog audio do not show up here.",
                        "If it is plugged in and still missing, the DAC may not follow the USB Audio Class standard.",
                    ),
                )
            }
        }
        state.devices.forEach {
            DeviceCard(
                device = it,
                probe = state.probes[it.deviceName],
                tone = state.tone?.takeIf { t -> t.deviceName == it.deviceName },
                queue = state.queue?.takeIf { q -> q.deviceName == it.deviceName },
                busy = state.tone?.running == true || state.queue?.running == true,
                actions = actions,
            )
        }
        if (state.usbHostSupported) SystemRoutesPanel(state.systemRoutes)
        FileCheckPanel(state.fileCheck, actions.verifyFlac)
        AetherPanel(
            title = "Native engine",
            caption = "Build check for the code that will talk to the DAC directly",
            trailing = {
                TagChip(
                    text = if (nativeAvailable) "Loaded" else "Not loaded",
                    color = if (nativeAvailable) AetherColors.Cyan else AetherColors.Danger,
                    filled = nativeAvailable,
                )
            },
        ) {
            DataRow("Reported by the library", nativeDetail)
            Text(
                "Only proves the native toolchain works. It does not touch USB or audio yet.",
                style = MaterialTheme.typography.bodySmall,
                color = AetherColors.Titanium,
            )
        }
        AetherPanel(
            title = "Direct USB output",
            caption = "Sends audio straight to the DAC, skipping Android's mixer",
            trailing = { StatusChip(FeatureStatus.Experimental) },
        ) {
            BulletList(
                listOf(
                    "So far only a 440 Hz test tone (see the DAC card). Music playback still goes through Android's normal USB audio path.",
                    "Bit-perfect is only claimed once it can be checked, never assumed.",
                ),
            )
        }
    }
}

@Composable
private fun DeviceCard(
    device: UsbAudioDevice,
    probe: String?,
    tone: ToneInfo?,
    queue: DirectQueueInfo?,
    busy: Boolean,
    actions: DacActions,
) {
    AetherPanel(
        title = device.product ?: "USB audio device",
        caption = "ID %04X:%04X".format(device.vendorId, device.productId),
        trailing = {
            TagChip(
                text = if (device.hasPermission) "Access granted" else "Access needed",
                color = if (device.hasPermission) AetherColors.Cyan else AetherColors.Champagne,
                filled = device.hasPermission,
            )
        },
    ) {
        DataRow("Manufacturer", device.manufacturer)
        // The chipset is not part of the USB Audio descriptors, so it is never shown as a value.
        DataRow("DAC chipset", null)
        val descriptor = device.descriptor
        when {
            !device.hasPermission -> {
                Text(
                    "AETHER can only read the device's format list after you allow USB access. Nothing is sent to the device.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AetherColors.Silver,
                )
                AetherButton("Allow USB access", onClick = { actions.requestPermission(device.deviceName) })
            }
            descriptor == null -> DataRow("Format list", device.descriptorError ?: "Not available")
            else -> {
                DescriptorRows(descriptor)
                val safety = descriptor.volumeSafety(descriptor.bestPlaybackStream)
                if (descriptor.playbackStreams.isNotEmpty()) {
                    safety.warning()?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Danger) }
                    ProbeSection(probe, onRun = { actions.probe(device.deviceName) })
                    ToneSection(
                        safety = safety,
                        tone = tone?.takeIf { it.kind == "tone" },
                        otherToneRunning = busy && tone?.running != true,
                        onStart = { level -> actions.startTone(device.deviceName, level) },
                        onStop = actions.stop,
                    )
                    QueueSection(device.deviceName, queue, safety = safety, blocked = busy && queue?.running != true, actions = actions)
                }
            }
        }
        if (device.notes.isNotEmpty()) {
            Text("Rate query trace", style = MaterialTheme.typography.labelMedium, color = AetherColors.Titanium)
            device.notes.forEach { Text(it, style = AetherText.DataSmall, color = AetherColors.Titanium) }
        }
    }
}

@Composable
private fun DescriptorRows(d: UsbAudioDescriptor) {
    DataRow(
        "USB Audio Class",
        when (d.uacVersion) {
            1 -> "UAC 1.0"
            2 -> "UAC 2.0"
            else -> null
        },
    )
    val playback = d.playbackStreams
    if (playback.isEmpty()) {
        DataRow("Playback formats", "None reported")
        return
    }
    DataRow("Highest sample rate", d.maxPlaybackRateHz?.let(::formatSampleRate))
    DataRow("Highest bit depth", d.maxPlaybackBitResolution?.let { "$it-bit" })
    DataRow("Clocking", playback.map { it.syncType.label }.distinct().joinToString(", "))
    d.bestPlaybackStream?.let { best ->
        Text("Clocking and feedback", style = MaterialTheme.typography.labelMedium, color = AetherColors.Titanium)
        Text("${best.syncType.label}. ${best.feedbackStatus()}", style = MaterialTheme.typography.bodySmall, color = AetherColors.Silver)
        best.endpoints.forEach { Text(it.describe(), style = AetherText.DataSmall, color = AetherColors.Titanium) }
    }
    val formats = playback
        .map { (it.formatLabel() ?: "Format not reported") to (formatRateRanges(it.rates) ?: "Rates not reported") }
        .distinct()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Formats the device accepts", style = MaterialTheme.typography.labelMedium, color = AetherColors.Titanium)
        formats.forEach { (label, rates) -> DataRow(label, rates) }
    }
    Text(
        "Read from the device's own descriptors. These are what it advertises, not what is playing now.",
        style = MaterialTheme.typography.bodySmall,
        color = AetherColors.Titanium,
    )
}

@Composable
private fun SystemRoutesPanel(routes: List<SystemUsbRoute>) {
    AetherPanel(
        title = "What Android exposes",
        caption = "The USB outputs Android's audio system offers to apps",
    ) {
        if (routes.isEmpty()) {
            Text(
                "Android is not listing a USB output right now.",
                style = MaterialTheme.typography.bodyMedium,
                color = AetherColors.Silver,
            )
        }
        routes.forEach { route ->
            DataRow(route.typeLabel, route.productName)
            DataRow(
                "Sample rates",
                if (route.sampleRatesHz.isEmpty()) "Not restricted by Android" else route.sampleRatesHz.joinToString(", ") { formatSampleRate(it) },
            )
            DataRow("Channels", route.channelCounts.takeIf { it.isNotEmpty() }?.joinToString(", "))
            DataRow("Encodings", route.encodings.takeIf { it.isNotEmpty() }?.joinToString(", "))
        }
    }
}

@Composable
private fun ProbeSection(result: String?, onRun: () -> Unit) {
    Text(
        "Exclusive access test: AETHER takes this DAC from Android for about a second, selects its best playback format, then gives it back. No sound is sent. Music playing to this DAC pauses briefly.",
        style = MaterialTheme.typography.bodySmall,
        color = AetherColors.Silver,
    )
    AetherButton("Test exclusive access", onClick = onRun, primary = false)
    if (result != null) {
        result.lines().forEach { Text(it, style = AetherText.DataSmall, color = AetherColors.Platinum) }
    }
}

@Composable
private fun ToneSection(safety: VolumeSafety, tone: ToneInfo?, otherToneRunning: Boolean, onStart: (Double) -> Unit, onStop: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    val running = tone?.running == true
    Text("Direct output test", style = MaterialTheme.typography.labelMedium, color = AetherColors.Titanium)
    Text(
        "Sends a quiet 440 Hz tone straight to the DAC for 10 seconds, skipping Android's mixer. It tests the USB connection; it is not a player yet.",
        style = MaterialTheme.typography.bodySmall,
        color = AetherColors.Silver,
    )
    when {
        running -> AetherButton("Stop tone", onClick = onStop)
        otherToneRunning -> Text("Another DAC is playing a test tone.", style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium)
        else -> AetherButton("Play test tone", onClick = { confirm = true }, primary = false)
    }
    tone?.lines?.forEach { Text(it, style = AetherText.DataSmall, color = AetherColors.Platinum) }
    if (confirm) {
        AetherDialog(onDismiss = { confirm = false }, title = "Before you play") {
            Text(
                "Take the earphones out of your ears, or lower the volume on the DAC, before starting. Pause any music first so nothing else is using the DAC. While the test runs the phone's volume keys do not apply.",
                style = MaterialTheme.typography.bodyMedium,
                color = AetherColors.Silver,
            )
            SafetyParagraph(safety)
            AetherButton("Play quiet (-50 dBFS)", onClick = { confirm = false; onStart(-50.0) }, modifier = Modifier.fillMaxWidth())
            AetherButton("Play louder (-36 dBFS)", onClick = { confirm = false; onStart(-36.0) }, modifier = Modifier.fillMaxWidth(), primary = false)
            AetherButton("Cancel", onClick = { confirm = false }, modifier = Modifier.fillMaxWidth(), primary = false)
        }
    }
}

@Composable
private fun QueueSection(deviceName: String, queue: DirectQueueInfo?, safety: VolumeSafety, blocked: Boolean, actions: DacActions) {
    var confirm by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) actions.startQueue(deviceName, uris.map { it.toString() })
    }
    val running = queue?.running == true
    Text("Direct FLAC playback", style = MaterialTheme.typography.labelMedium, color = AetherColors.Titanium)
    Text(
        "Plays FLAC files straight to the DAC with no volume, EQ or resampling, gapless where the files allow it, and checks that what was sent is what each file contains. A file the DAC cannot carry unchanged is skipped with the reason shown.",
        style = MaterialTheme.typography.bodySmall,
        color = AetherColors.Silver,
    )
    when {
        running && queue != null -> {
            queue.volumeWarning?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Danger) }
            TransportControls(queue, actions)
        }
        blocked -> Text("Another direct session is running.", style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium)
        else -> AetherButton("Play FLAC files directly", onClick = { confirm = true }, primary = false)
    }
    if (queue != null) {
        queue.volume?.let { if (running) VolumeControls(it, queue.startLimitRaw, actions) }
        QueueView(queue, running)
    }
    if (confirm) {
        AetherDialog(onDismiss = { confirm = false }, title = "Before you play") {
            Text(
                "Files play at their full recorded level: there is no software volume in this path. Take the earphones out of your ears first, and pause any other music so nothing else is using the DAC.",
                style = MaterialTheme.typography.bodyMedium,
                color = AetherColors.Silver,
            )
            SafetyParagraph(safety)
            AetherButton(
                if (safety == VolumeSafety.Settable) "Choose FLAC files" else "I understand: choose FLAC files anyway",
                onClick = { confirm = false; picker.launch(arrayOf("audio/flac", "audio/x-flac", "audio/*", "application/octet-stream")) },
                modifier = Modifier.fillMaxWidth(),
            )
            AetherButton("Cancel", onClick = { confirm = false }, modifier = Modifier.fillMaxWidth(), primary = false)
        }
    }
}

@Composable
private fun TransportControls(q: DirectQueueInfo, actions: DacActions) {
    var dragging by remember { mutableStateOf<Float?>(null) }
    val fraction = if (q.durationMs > 0) (q.positionMs.toFloat() / q.durationMs).coerceIn(0f, 1f) else 0f
    StarSlider(
        fraction = dragging ?: fraction,
        enabled = q.durationMs > 0,
        onFractionChange = { dragging = it },
        onFractionChangeFinished = { f ->
            dragging = null
            actions.seek((f * q.durationMs).toLong())
        },
        animating = !q.paused,
    )
    val shownMs = ((dragging ?: fraction) * q.durationMs).toLong()
    Text("${formatDuration(shownMs)} / ${formatDuration(q.durationMs)}", style = AetherText.DataSmall, color = AetherColors.Platinum)
    Text("Seeking lands on the start of a short block, so it is accurate to about 0.1 s.", style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AetherButton("Previous", onClick = { actions.skip(false) }, modifier = Modifier.weight(1f), primary = false)
        AetherButton(if (q.paused) "Resume" else "Pause", onClick = { actions.pause(!q.paused) }, modifier = Modifier.weight(1f))
        AetherButton("Next", onClick = { actions.skip(true) }, modifier = Modifier.weight(1f), primary = false)
    }
    AetherButton("Stop playback", onClick = actions.stop, modifier = Modifier.fillMaxWidth(), primary = false)
}

@Composable
private fun VolumeControls(v: DirectVolumeState, startLimitRaw: Int?, actions: DacActions) {
    Text("The DAC's own volume", style = MaterialTheme.typography.labelMedium, color = AetherColors.Titanium)
    val range = v.range
    if (range == null || range.max <= range.min) {
        Text(
            if (range == null) "Not available: the DAC would not report a volume range." else "Fixed at ${formatVolumeDb(range.max)}.",
            style = MaterialTheme.typography.bodySmall,
            color = AetherColors.Silver,
        )
    } else if (!v.writable) {
        Text("Read only. The DAC is at ${v.currentRaw?.let(::formatVolumeDb) ?: "an unknown level"}.", style = MaterialTheme.typography.bodySmall, color = AetherColors.Silver)
    } else {
        var level by remember(v.currentRaw) { mutableStateOf((v.currentRaw ?: range.max).toFloat()) }
        Slider(
            value = level,
            onValueChange = { level = it },
            onValueChangeFinished = { actions.setVolume(level.toInt()) },
            valueRange = range.min.toFloat()..range.max.toFloat(),
        )
        Text(formatVolumeDb(range.snap(level.toInt())), style = AetherText.DataSmall, color = AetherColors.Platinum)
        if (startLimitRaw != null && level.toInt() > startLimitRaw) {
            Text(
                "Above the start limit (${formatVolumeDb(startLimitRaw)}). This is saved for this DAC, but a new session always starts at or below the limit.",
                style = MaterialTheme.typography.bodySmall,
                color = AetherColors.Champagne,
            )
        }
    }
    if (v.hasMute) {
        AetherButton(if (v.muted == true) "Unmute the DAC" else "Mute the DAC", onClick = { actions.setMute(v.muted != true) }, primary = false)
    }
    Text(
        "Only you change this while playing. It is the DAC's level after the USB data, so the bit-perfect check is about the data sent, not the loudness.",
        style = MaterialTheme.typography.bodySmall,
        color = AetherColors.Titanium,
    )
}

@Composable
private fun QueueView(q: DirectQueueInfo, running: Boolean) {
    var detail by remember { mutableStateOf<Int?>(null) }
    q.tracks.forEachIndexed { i, t ->
        val state = when {
            running && i == q.currentIndex -> if (q.paused) "Paused" else "Playing"
            else -> when (t.status) {
                TrackStatus.Waiting -> "Waiting"
                TrackStatus.Playing -> "Playing"
                TrackStatus.Played -> "Played"
                TrackStatus.Skipped -> "Left early"
                TrackStatus.Refused -> "Not played unchanged"
                TrackStatus.Failed -> "Could not start"
            }
        }
        Column(modifier = Modifier.fillMaxWidth().clickable { detail = if (detail == i) null else i }) {
            Text("${i + 1}. ${t.name}", style = MaterialTheme.typography.labelMedium, color = AetherColors.Platinum)
            Text(
                state + (t.note?.let { " - $it" } ?: "") + (t.verdict?.let { " | ${it.headline}" } ?: ""),
                style = MaterialTheme.typography.bodySmall,
                color = AetherColors.Silver,
            )
            if (detail == i) t.verdict?.let { VerdictView(it) }
        }
    }
    if (q.tracks.any { it.verdict != null }) {
        Text("Tap a track for its full check.", style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium)
    }
    q.lines.forEach { Text(it, style = AetherText.DataSmall, color = AetherColors.Titanium) }
}

@Composable
private fun VerdictView(verdict: BitPerfectVerdict) {
    val color = when (verdict.level) {
        VerdictLevel.Verified -> AetherColors.Cyan
        VerdictLevel.Partial, VerdictLevel.Interrupted -> AetherColors.Champagne
        VerdictLevel.Failed -> AetherColors.Danger
    }
    Text(verdict.headline, style = MaterialTheme.typography.titleSmall, color = color)
    verdict.checks.forEach { check ->
        val tag = when (check.result) {
            CheckResult.Pass -> "Pass"
            CheckResult.Fail -> "FAIL"
            CheckResult.NotChecked -> "Not checked"
            CheckResult.ByDesign -> "By design"
        }
        Text("[$tag] ${check.title}", style = MaterialTheme.typography.labelMedium, color = AetherColors.Platinum)
        Text(check.detail, style = MaterialTheme.typography.bodySmall, color = AetherColors.Silver)
    }
    Text(
        "Verified means up to the USB port. What the DAC does afterwards, such as its own volume or filters, is outside this check.",
        style = MaterialTheme.typography.bodySmall,
        color = AetherColors.Titanium,
    )
}

@Composable
private fun FileCheckPanel(info: FileCheckInfo?, onPick: (String) -> Unit) {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPick(uri.toString())
    }
    val result = info?.result
    AetherPanel(
        title = "Check a FLAC file (no sound)",
        caption = "Needs no DAC. Plays nothing.",
        trailing = if (result == null) null else {
            {
                TagChip(
                    text = when (result) {
                        FileCheckResult.Match -> "MD5 matches"
                        FileCheckResult.Mismatch -> "MD5 differs"
                        FileCheckResult.NoMd5 -> "No MD5 stored"
                        FileCheckResult.Incomplete -> "Incomplete"
                        FileCheckResult.Unreadable -> "Not checked"
                    },
                    color = when (result) {
                        FileCheckResult.Match -> AetherColors.Cyan
                        FileCheckResult.Mismatch, FileCheckResult.Incomplete -> AetherColors.Danger
                        else -> AetherColors.Champagne
                    },
                    filled = result == FileCheckResult.Match,
                )
            }
        },
    ) {
        Text(
            "Decodes the whole file at full speed and compares the result with the MD5 stored inside the file. A file checked here can later reach \"Verified\" in direct playback even if you stop it early.",
            style = MaterialTheme.typography.bodySmall,
            color = AetherColors.Silver,
        )
        if (info?.running == true) {
            Text("Working...", style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium)
        } else {
            AetherButton(
                "Choose a FLAC file to check",
                onClick = { picker.launch(arrayOf("audio/flac", "audio/x-flac", "audio/*", "application/octet-stream")) },
                primary = false,
            )
        }
        info?.lines?.forEach { Text(it, style = AetherText.DataSmall, color = AetherColors.Platinum) }
    }
}

/** What the dialog says about the DAC's volume, in plain and, where it matters, strong words. */
@Composable
private fun SafetyParagraph(safety: VolumeSafety) {
    val warning = safety.warning()
    if (warning == null) {
        Text(
            "Before any sound, AETHER sets the DAC's own volume to a safe starting level and reads it back: the level saved for this DAC, " +
                "but never above $START_CEILING_BELOW_MAX_DB dB below its maximum, or $DEFAULT_START_BELOW_MAX_DB dB below the maximum when nothing is saved. " +
                "If the DAC does not confirm that level, nothing is played. You raise the volume yourself with the slider.",
            style = MaterialTheme.typography.bodyMedium,
            color = AetherColors.Silver,
        )
    } else {
        Text(warning, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Danger)
        Text(
            "Turn the DAC down by its own means, or leave the earphones out of your ears until you know the level.",
            style = MaterialTheme.typography.bodyMedium,
            color = AetherColors.Danger,
        )
    }
}
