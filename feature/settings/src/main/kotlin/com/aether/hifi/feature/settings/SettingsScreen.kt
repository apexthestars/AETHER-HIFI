package com.aether.hifi.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.aether.hifi.core.common.AppEvent
import com.aether.hifi.core.common.AppInfo
import com.aether.hifi.core.common.AudioRouteType
import com.aether.hifi.core.common.EventLog
import com.aether.hifi.core.common.FeatureStatus
import com.aether.hifi.core.common.SampleRateMode
import com.aether.hifi.core.common.SettingsRepository
import com.aether.hifi.core.designsystem.AetherButton
import com.aether.hifi.core.designsystem.AetherColors
import com.aether.hifi.core.designsystem.AetherDialog
import com.aether.hifi.core.designsystem.AetherIcons
import com.aether.hifi.core.designsystem.AetherPanel
import com.aether.hifi.core.designsystem.AetherScreen
import com.aether.hifi.core.designsystem.AetherText
import com.aether.hifi.core.designsystem.DataRow
import com.aether.hifi.core.designsystem.IconAction
import com.aether.hifi.core.designsystem.StatusChip
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun SettingsRoute(
    settings: SettingsRepository,
    events: EventLog,
    appInfo: AppInfo,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.factory(settings, events))
    val state by vm.state.collectAsStateWithLifecycle()
    SettingsScreen(
        state = state,
        appInfo = appInfo,
        onBack = onBack,
        onMoveUp = vm::moveUp,
        onMoveDown = vm::moveDown,
        onSampleRateMode = vm::setSampleRateMode,
        onReplayOnboarding = vm::replayOnboarding,
        onClearEvents = vm::clearEvents,
        modifier = modifier,
    )
}

@Composable
fun SettingsScreen(
    state: SettingsUiState,
    appInfo: AppInfo,
    onBack: () -> Unit,
    onMoveUp: (AudioRouteType) -> Unit,
    onMoveDown: (AudioRouteType) -> Unit,
    onSampleRateMode: (SampleRateMode) -> Unit,
    onReplayOnboarding: () -> Unit,
    onClearEvents: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showLicenses by remember { mutableStateOf(false) }
    if (showLicenses) {
        AetherDialog(onDismiss = { showLicenses = false }, title = "Open source licenses") {
            Text(APACHE_NOTE, style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium)
            openSourceItems.forEach { item ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.name, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Platinum)
                    Text(item.license, style = MaterialTheme.typography.bodySmall, color = AetherColors.Silver)
                    Text(item.url, style = AetherText.DataSmall, color = AetherColors.Titanium)
                }
            }
            AetherButton("Close", { showLicenses = false }, Modifier.fillMaxWidth(), primary = false)
        }
    }
    AetherScreen(title = "Settings", onBack = onBack, modifier = modifier) {
        val s = state.settings
        AetherPanel(
            title = "Output preferences",
            caption = "Saved on this device. They take effect when the audio engine ships in Phase 4.",
            trailing = { StatusChip(FeatureStatus.PartiallyImplemented) },
        ) {
            if (s == null) {
                Text("Loading", style = MaterialTheme.typography.bodyMedium, color = AetherColors.Titanium)
            } else {
                Text("Route priority", style = MaterialTheme.typography.labelLarge, color = AetherColors.Silver)
                s.routingPriority.order.forEachIndexed { index, type ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${index + 1}", style = AetherText.Data, color = AetherColors.Champagne, modifier = Modifier.width(24.dp))
                        Text(type.label, style = MaterialTheme.typography.bodyLarge, color = AetherColors.Platinum, modifier = Modifier.weight(1f))
                        IconAction(AetherIcons.Up, "Move ${type.label} up", { onMoveUp(type) }, enabled = index > 0)
                        IconAction(AetherIcons.Down, "Move ${type.label} down", { onMoveDown(type) }, enabled = index < s.routingPriority.order.lastIndex)
                    }
                }
                Text(
                    "Sample rate mode",
                    style = MaterialTheme.typography.labelLarge,
                    color = AetherColors.Silver,
                    modifier = Modifier.padding(top = 8.dp),
                )
                Column(Modifier.selectableGroup()) {
                    SampleRateMode.entries.forEach { mode ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .selectable(selected = mode == s.sampleRateMode, role = Role.RadioButton, onClick = { onSampleRateMode(mode) })
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(
                                selected = mode == s.sampleRateMode,
                                onClick = null,
                                colors = RadioButtonDefaults.colors(
                                    selectedColor = AetherColors.Champagne,
                                    unselectedColor = AetherColors.Titanium,
                                ),
                            )
                            Column {
                                Text(mode.label, style = MaterialTheme.typography.bodyLarge, color = AetherColors.Platinum)
                                Text(mode.description, style = MaterialTheme.typography.bodySmall, color = AetherColors.Titanium)
                            }
                        }
                    }
                }
            }
        }

        AetherPanel(title = "Introduction") {
            Text(
                "Walk through how AETHER reports what it knows about your audio path.",
                style = MaterialTheme.typography.bodyMedium,
                color = AetherColors.Silver,
            )
            AetherButton("Replay introduction", onReplayOnboarding, Modifier.fillMaxWidth(), primary = false)
        }

        AetherPanel(title = "Recent app events", caption = "Stored on this device only.") {
            if (state.events.isEmpty()) {
                Text("No events recorded.", style = MaterialTheme.typography.bodyMedium, color = AetherColors.Titanium)
            } else {
                state.events.forEach { EventRow(it) }
                AetherButton("Clear log", onClearEvents, Modifier.fillMaxWidth(), primary = false)
            }
        }

        AetherPanel(title = "Privacy") {
            Text(
                "This build collects no analytics and requests no network access. Nothing leaves your device.",
                style = MaterialTheme.typography.bodyMedium,
                color = AetherColors.Silver,
            )
        }

        AetherPanel(title = "About") {
            DataRow("Version", appInfo.versionName)
            DataRow("Build type", appInfo.buildType)
            AetherButton("Open source licenses", { showLicenses = true }, Modifier.fillMaxWidth(), primary = false)
        }
    }
}

private val timeFormat: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault())

@Composable
private fun EventRow(event: AppEvent) {
    val time = remember(event.timestampMs) { timeFormat.format(Instant.ofEpochMilli(event.timestampMs)) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(time, style = AetherText.DataSmall, color = AetherColors.Titanium, modifier = Modifier.width(64.dp).padding(top = 2.dp))
        Column(Modifier.weight(1f)) {
            Text(event.category, style = MaterialTheme.typography.labelSmall, color = AetherColors.Champagne)
            Text(event.message, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Silver)
        }
    }
}
