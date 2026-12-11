package com.aether.hifi.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aether.hifi.core.common.DeviceCapabilities
import com.aether.hifi.core.common.FeatureStatus
import com.aether.hifi.core.designsystem.AetherButton
import com.aether.hifi.core.designsystem.AetherColors
import com.aether.hifi.core.designsystem.AetherIcons
import com.aether.hifi.core.designsystem.AetherPanel
import com.aether.hifi.core.designsystem.AetherScreen
import com.aether.hifi.core.designsystem.AetherText
import com.aether.hifi.core.designsystem.DataRow
import com.aether.hifi.core.designsystem.IconAction
import com.aether.hifi.core.designsystem.StatusChip

private data class RoadmapItem(val name: String, val phase: String, val status: FeatureStatus)

private val roadmap = listOf(
    RoadmapItem("Foundation and design system", "Phase 1", FeatureStatus.Implemented),
    RoadmapItem("Local library and playback", "Phase 2", FeatureStatus.PartiallyImplemented),
    RoadmapItem("USB DAC detection and output", "Phase 3", FeatureStatus.Planned),
    RoadmapItem("Audio engine and bit-perfect check", "Phase 4", FeatureStatus.Planned),
    RoadmapItem("TIDAL sign-in and streaming", "Phase 5", FeatureStatus.PendingApiAccess),
    RoadmapItem("Audio Lab and Signal Trace", "Phase 6", FeatureStatus.Planned),
    RoadmapItem("DSP suite", "Phase 7", FeatureStatus.Planned),
)

@Composable
fun HomeScreen(
    capabilities: DeviceCapabilities,
    onOpenDiscover: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfile: () -> Unit,
) {
    AetherScreen(
        title = "AETHER",
        titleStyle = MaterialTheme.typography.headlineMedium.copy(letterSpacing = 6.sp),
        subtitle = "Designed for those who truly listen.",
        actions = {
            IconAction(AetherIcons.Profile, "Profile", onOpenProfile)
            IconAction(AetherIcons.Settings, "Settings", onOpenSettings)
        },
    ) {
        AetherPanel(
            title = "This device",
            caption = "Reported by Android. The audio values describe the system mixer, not a connected DAC.",
        ) {
            DataRow("Device", deviceName(capabilities))
            DataRow("Android", "${capabilities.androidRelease} (API ${capabilities.sdkInt})")
            DataRow("USB host", if (capabilities.usbHostSupported) "Supported" else "Not supported")
            DataRow("Mixer sample rate", capabilities.outputSampleRateHz?.let { "$it Hz" })
            DataRow("Frames per buffer", capabilities.outputFramesPerBuffer?.toString())
            DataRow("Low-latency audio", if (capabilities.lowLatencyFeature) "Declared" else "Not declared")
            DataRow("Pro audio", if (capabilities.proAudioFeature) "Declared" else "Not declared")
        }

        AetherPanel(title = "Roadmap") {
            roadmap.forEach { item ->
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.name, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Platinum)
                        Text(item.phase, style = AetherText.DataSmall, color = AetherColors.Titanium)
                    }
                    StatusChip(item.status)
                }
            }
        }

        AetherPanel(
            title = "TIDAL",
            caption = "Search and play the TIDAL catalog inside AETHER once access is granted.",
            trailing = { StatusChip(FeatureStatus.PendingApiAccess) },
        ) {
            AetherButton("Open Discover", onOpenDiscover, Modifier.fillMaxWidth(), primary = false)
        }
    }
}

/** Build.MANUFACTURER is often upper-case and repeated inside Build.MODEL ("INFINIX" + "Infinix X676C"). */
private fun deviceName(c: DeviceCapabilities): String {
    val maker = c.manufacturer.trim()
    val model = c.model.trim()
    return if (maker.isEmpty() || model.startsWith(maker, ignoreCase = true)) model else "$maker $model"
}
