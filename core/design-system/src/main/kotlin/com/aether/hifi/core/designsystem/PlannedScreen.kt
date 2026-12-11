package com.aether.hifi.core.designsystem

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.aether.hifi.core.common.FeatureStatus

/**
 * Honest stand-in for a feature that is not built yet. It shows no fake data: only the status,
 * the phase it belongs to, how it will work, and the limits already known.
 */
@Composable
fun PlannedScreen(
    title: String,
    status: FeatureStatus,
    phase: String,
    summary: String,
    howItWorks: List<String>,
    limits: List<String>,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    AetherScreen(title = title, modifier = modifier, onBack = onBack) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatusChip(status)
            Text(phase, style = AetherText.Data, color = AetherColors.Titanium)
        }
        Text(summary, style = MaterialTheme.typography.bodyLarge, color = AetherColors.Silver)
        AetherPanel("How it will work") { BulletList(howItWorks) }
        AetherPanel("Known limits") { BulletList(limits) }
    }
}
