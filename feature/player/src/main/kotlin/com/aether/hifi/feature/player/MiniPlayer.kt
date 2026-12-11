package com.aether.hifi.feature.player

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aether.hifi.core.common.ArtworkProvider
import com.aether.hifi.core.common.PlaybackController
import com.aether.hifi.core.designsystem.AetherColors
import com.aether.hifi.core.designsystem.AetherIcons
import com.aether.hifi.core.designsystem.IconAction
import com.aether.hifi.core.designsystem.TrackCover

/** Compact bar shown above the navigation bar while something is loaded in the queue. */
@Composable
fun MiniPlayer(playback: PlaybackController, artwork: ArtworkProvider, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val state by playback.state.collectAsStateWithLifecycle()
    val track = state.currentTrack ?: return

    Column(modifier.fillMaxWidth().background(AetherColors.GraphiteRaised)) {
        MiniProgress(playback, state.durationMs)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(onClickLabel = "Open player", onClick = onOpen)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TrackCover(track, artwork, 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = AetherColors.Platinum,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.artist ?: "Unknown artist",
                    style = MaterialTheme.typography.bodySmall,
                    color = AetherColors.Titanium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconAction(
                icon = if (state.isPlaying) AetherIcons.Pause else AetherIcons.Player,
                contentDescription = if (state.isPlaying) "Pause" else "Play",
                onClick = playback::togglePlayPause,
            )
            IconAction(AetherIcons.Next, "Next track", playback::skipNext)
        }
    }
}

@Composable
private fun MiniProgress(playback: PlaybackController, durationMs: Long) {
    val position by playback.position.collectAsStateWithLifecycle()
    val fraction = if (durationMs > 0) (position.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    Canvas(Modifier.fillMaxWidth().height(2.dp)) {
        drawRect(AetherColors.Hairline, Offset.Zero, size)
        drawRect(AetherColors.Champagne, Offset.Zero, Size(size.width * fraction, size.height))
    }
}
