package com.aether.hifi.core.designsystem

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.aether.hifi.core.common.AudioQuality
import com.aether.hifi.core.common.FeatureStatus
import com.aether.hifi.core.common.Provenance

@Composable
private fun Chip(text: String, color: Color, filled: Boolean, modifier: Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = color,
        maxLines = 1,
        modifier = modifier
            .background(if (filled) color.copy(alpha = 0.12f) else Color.Transparent, CircleShape)
            .border(1.dp, color.copy(alpha = 0.55f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}

@Composable
fun StatusChip(status: FeatureStatus, modifier: Modifier = Modifier) {
    val (color, filled) = when (status) {
        FeatureStatus.Implemented -> AetherColors.Cyan to true
        FeatureStatus.PartiallyImplemented -> AetherColors.Champagne to true
        FeatureStatus.Experimental -> AetherColors.Silver to false
        FeatureStatus.NotSupported -> AetherColors.Titanium to false
        FeatureStatus.PendingApiAccess -> AetherColors.Champagne to false
        FeatureStatus.Planned -> AetherColors.Titanium to false
    }
    Chip(status.label, color, filled, modifier)
}

@Composable
fun ProvenanceBadge(provenance: Provenance, modifier: Modifier = Modifier) {
    val (color, filled) = when (provenance) {
        Provenance.Verified -> AetherColors.Cyan to true
        Provenance.Reported -> AetherColors.Silver to false
        Provenance.NotAvailable -> AetherColors.Titanium to false
    }
    Chip(provenance.label, color, filled, modifier)
}

@Composable
fun QualityChip(quality: AudioQuality, modifier: Modifier = Modifier) {
    val (color, filled) = when (quality) {
        AudioQuality.HiRes -> AetherColors.Champagne to true
        AudioQuality.Lossless -> AetherColors.Silver to false
        AudioQuality.Standard -> AetherColors.Titanium to false
    }
    Chip(quality.label, color, filled, modifier)
}

/** Free-form tag for statuses that have their own colour logic (for example the bit-perfect result). */
@Composable
fun TagChip(text: String, color: Color, filled: Boolean, modifier: Modifier = Modifier) {
    Chip(text, color, filled, modifier)
}
