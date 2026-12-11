package com.aether.hifi.core.designsystem

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.aether.hifi.core.common.ArtworkProvider
import com.aether.hifi.core.common.Track

/** Square cover for lists. Without artwork it shows the brand motif, never a made-up image. */
@Composable
fun CoverFrame(image: ImageBitmap?, size: Dp, modifier: Modifier = Modifier) {
    CoverFrameFill(image, modifier.size(size))
}

/** Same frame, sized by the caller's modifier (for example a grid card with aspectRatio(1f)). */
@Composable
fun CoverFrameFill(image: ImageBitmap?, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(AetherColors.Graphite)
            .border(1.dp, AetherColors.Hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val y = this.size.height / 2
                drawLine(AetherColors.Hairline, Offset(this.size.width * 0.25f, y), Offset(this.size.width * 0.75f, y), 1.dp.toPx())
                drawCircle(AetherColors.Champagne, 2.dp.toPx(), Offset(this.size.width * 0.75f, y))
            }
        }
    }
}

@Composable
fun TrackCover(track: Track?, artwork: ArtworkProvider, size: Dp, modifier: Modifier = Modifier) {
    val image by produceState<ImageBitmap?>(initialValue = null, track?.id) {
        value = if (track == null) null else artwork.thumbnail(track)?.asImageBitmap()
    }
    CoverFrame(image, size, modifier)
}

/** Larger cover for grid cards. */
@Composable
fun TrackCoverFill(track: Track?, artwork: ArtworkProvider, modifier: Modifier = Modifier, sizePx: Int = 384) {
    val image by produceState<ImageBitmap?>(initialValue = null, track?.id, sizePx) {
        value = if (track == null) null else artwork.thumbnail(track, sizePx)?.asImageBitmap()
    }
    CoverFrameFill(image, modifier)
}

/** A playlist's own cover if the user picked one, otherwise the cover of its first track. */
@Composable
fun PlaylistCoverFill(
    playlistId: Long,
    fallback: Track?,
    artwork: ArtworkProvider,
    modifier: Modifier = Modifier,
    sizePx: Int = 384,
) {
    val version by artwork.coverVersion.collectAsState()
    val image by produceState<ImageBitmap?>(initialValue = null, playlistId, fallback?.id, version, sizePx) {
        value = artwork.playlistCover(playlistId, fallback, sizePx)?.asImageBitmap()
    }
    CoverFrameFill(image, modifier)
}
