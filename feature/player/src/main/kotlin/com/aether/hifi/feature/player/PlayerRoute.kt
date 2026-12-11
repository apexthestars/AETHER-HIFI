package com.aether.hifi.feature.player

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.aether.hifi.core.common.Artwork
import com.aether.hifi.core.common.ArtworkProvider
import com.aether.hifi.core.common.BackdropTint
import com.aether.hifi.core.common.BitPerfectStatus
import com.aether.hifi.core.common.DeviceCapabilities
import com.aether.hifi.core.common.OutputFormat
import com.aether.hifi.core.common.PlaybackController
import com.aether.hifi.core.common.PlaybackState
import com.aether.hifi.core.common.Playlist
import com.aether.hifi.core.common.RepeatMode
import com.aether.hifi.core.common.Track
import com.aether.hifi.core.common.UserLibraryRepository
import com.aether.hifi.core.common.UserSnapshot
import com.aether.hifi.core.common.assessBitPerfect
import com.aether.hifi.core.common.formatChannels
import com.aether.hifi.core.common.formatDuration
import com.aether.hifi.core.common.formatSampleRate
import com.aether.hifi.core.common.formatSummary
import com.aether.hifi.core.common.trackPathLabel
import com.aether.hifi.core.designsystem.AetherButton
import com.aether.hifi.core.designsystem.AetherColors
import com.aether.hifi.core.designsystem.AetherDialog
import com.aether.hifi.core.designsystem.AetherIcons
import com.aether.hifi.core.designsystem.AetherPanel
import com.aether.hifi.core.designsystem.AetherScreen
import com.aether.hifi.core.designsystem.AetherText
import com.aether.hifi.core.designsystem.AetherTextField
import com.aether.hifi.core.designsystem.DataRow
import com.aether.hifi.core.designsystem.IconAction
import com.aether.hifi.core.designsystem.QualityChip
import com.aether.hifi.core.designsystem.StarSlider
import com.aether.hifi.core.designsystem.TagChip
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val NOT_AVAILABLE = "Not available"

@Composable
fun PlayerRoute(
    playback: PlaybackController,
    artwork: ArtworkProvider,
    capabilities: DeviceCapabilities,
    user: UserLibraryRepository,
    onBack: () -> Unit,
    onOpenLibrary: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by playback.state.collectAsStateWithLifecycle()
    val track = state.currentTrack
    if (track == null) {
        AetherScreen(title = "Player", onBack = onBack, modifier = modifier) {
            AetherPanel(title = "Nothing playing") {
                Text(
                    "Pick a track in your library to start playback.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AetherColors.Silver,
                )
                AetherButton("Open Library", onOpenLibrary, Modifier.fillMaxWidth())
            }
        }
        return
    }
    val snapshot by remember(user) { user.snapshot }.collectAsStateWithLifecycle(initialValue = UserSnapshot())
    val scope = rememberCoroutineScope()
    val isFavorite = track.uri in snapshot.favorites
    NowPlaying(
        state = state,
        track = track,
        playback = playback,
        artwork = artwork,
        capabilities = capabilities,
        isFavorite = isFavorite,
        onToggleFavorite = { scope.launch { user.setFavorite(track.uri, !isFavorite) } },
        playlists = snapshot.playlists,
        onAddToPlaylist = { id -> scope.launch { user.addToPlaylist(id, track.uri) } },
        onCreatePlaylist = { name ->
            scope.launch {
                val id = user.createPlaylist(name)
                user.addToPlaylist(id, track.uri)
            }
        },
        onBack = onBack,
        modifier = modifier,
    )
}

@Composable
private fun NowPlaying(
    state: PlaybackState,
    track: Track,
    playback: PlaybackController,
    artwork: ArtworkProvider,
    capabilities: DeviceCapabilities,
    isFavorite: Boolean,
    onToggleFavorite: () -> Unit,
    playlists: List<Playlist>,
    onAddToPlaylist: (Long) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier,
) {
    var showDetails by rememberSaveable { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var showPlaylistPicker by remember { mutableStateOf(false) }
    var showSleepTimer by remember { mutableStateOf(false) }

    // Back first closes the audio details, then leaves the player.
    BackHandler(enabled = showDetails) { showDetails = false }

    val art by produceState<Artwork?>(initialValue = null, track.id) {
        value = null
        value = artwork.load(track)
    }
    val target = remember(art) {
        art?.accentRgb?.let { Color(BackdropTint.fromSwatch(it)) } ?: AetherColors.Graphite
    }
    val tint by animateColorAsState(target, tween(700), label = "backdrop")

    Box(
        modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(colorStops = arrayOf(0f to tint, 0.7f to AetherColors.Obsidian, 1f to AetherColors.Obsidian))),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
                IconAction(AetherIcons.Down, "Close player", onBack)
                Spacer(Modifier.weight(1f))
                IconAction(AetherIcons.Timer, "Sleep timer", { showSleepTimer = true })
                IconAction(AetherIcons.Queue, "Queue, ${state.queue.size} tracks", { showQueue = true })
            }

            ArtworkBox(art, small = showDetails)

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    track.title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = AetherColors.Platinum,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    listOfNotNull(track.artist, track.album).joinToString(" - ").ifEmpty { "Unknown artist" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = AetherColors.Silver,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                FormatButton(track, expanded = showDetails, onClick = { showDetails = !showDetails }, modifier = Modifier.weight(1f))
                IconAction(
                    icon = if (isFavorite) AetherIcons.HeartFilled else AetherIcons.Heart,
                    contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
                    onClick = onToggleFavorite,
                    tint = if (isFavorite) AetherColors.Champagne else AetherColors.Silver,
                )
                IconAction(AetherIcons.PlaylistAdd, "Add to playlist", { showPlaylistPicker = true })
            }

            ProgressBar(playback, state.durationMs, state.isPlaying)
            Controls(state, playback)

            val modes = listOfNotNull(
                if (state.shuffle) "Shuffle on" else null,
                when (state.repeat) {
                    RepeatMode.All -> "Repeat all"
                    RepeatMode.One -> "Repeat one"
                    RepeatMode.Off -> null
                },
            ).joinToString(", ")
            if (modes.isNotEmpty()) {
                Text(
                    modes,
                    style = AetherText.DataSmall,
                    color = AetherColors.Champagne,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val notice = state.issue ?: state.error
            if (notice != null) {
                Text(notice, style = MaterialTheme.typography.bodySmall, color = AetherColors.Danger)
            }

            if (showDetails) {
                AudioOutputCard(track, state.output)
                AudiophilePanels(state, track, capabilities)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showQueue) QueueDialog(state, playback) { showQueue = false }
    if (showSleepTimer) SleepTimerDialog(playback) { showSleepTimer = false }
    if (showPlaylistPicker) {
        PlaylistPickerDialog(
            track = track,
            playlists = playlists,
            onPick = { id -> onAddToPlaylist(id); showPlaylistPicker = false },
            onCreate = { name -> onCreatePlaylist(name); showPlaylistPicker = false },
            onDismiss = { showPlaylistPicker = false },
        )
    }
}

@Composable
private fun ArtworkBox(art: Artwork?, small: Boolean) {
    val shape = MaterialTheme.shapes.large
    val image = remember(art) { art?.bitmap?.asImageBitmap() }
    Box(
        Modifier
            .fillMaxWidth(if (small) 0.4f else 1f)
            .aspectRatio(1f)
            .clip(shape)
            .background(AetherColors.Graphite)
            .border(1.dp, AetherColors.Hairline, shape),
        contentAlignment = Alignment.Center,
    ) {
        if (image != null) {
            Image(image, contentDescription = "Album artwork", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        } else {
            Text("No artwork", style = MaterialTheme.typography.labelMedium, color = AetherColors.Titanium)
        }
    }
}

/** The quality and format line. Tapping it opens or closes the audio details. */
@Composable
private fun FormatButton(track: Track, expanded: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .border(1.dp, AetherColors.Hairline, shape)
            .clickable(onClickLabel = if (expanded) "Hide audio details" else "Show audio details", onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        QualityChip(track.quality)
        Text(
            track.formatSummary(),
            style = AetherText.DataSmall,
            color = AetherColors.Silver,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Icon(
            imageVector = if (expanded) AetherIcons.Up else AetherIcons.Down,
            contentDescription = null,
            tint = AetherColors.Silver,
            modifier = Modifier.size(20.dp),
        )
    }
}

@Composable
private fun ProgressBar(playback: PlaybackController, durationMs: Long, isPlaying: Boolean) {
    val position by playback.position.collectAsStateWithLifecycle()
    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    val fraction = if (durationMs > 0) (position.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
    val shownMs = if (dragging) (dragFraction * durationMs).toLong() else position

    Column {
        StarSlider(
            fraction = if (dragging) dragFraction else fraction,
            enabled = durationMs > 0,
            onFractionChange = { dragging = true; dragFraction = it },
            onFractionChangeFinished = {
                playback.seekTo((it * durationMs).toLong())
                dragging = false
            },
            animating = isPlaying,
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp)) {
            Text(formatDuration(shownMs), style = AetherText.DataSmall, color = AetherColors.Titanium)
            Spacer(Modifier.weight(1f))
            Text(formatDuration(durationMs), style = AetherText.DataSmall, color = AetherColors.Titanium)
        }
    }
}

@Composable
private fun Controls(state: PlaybackState, playback: PlaybackController) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconAction(
            AetherIcons.Shuffle,
            if (state.shuffle) "Shuffle on" else "Shuffle off",
            { playback.setShuffle(!state.shuffle) },
            tint = if (state.shuffle) AetherColors.Champagne else AetherColors.Silver,
        )
        IconAction(AetherIcons.Previous, "Previous track", playback::skipPrevious)
        IconButton(
            onClick = playback::togglePlayPause,
            modifier = Modifier.size(72.dp).background(AetherColors.Champagne, CircleShape),
        ) {
            Icon(
                imageVector = if (state.isPlaying) AetherIcons.Pause else AetherIcons.Player,
                contentDescription = if (state.isPlaying) "Pause" else "Play",
                tint = AetherColors.Obsidian,
                modifier = Modifier.size(32.dp),
            )
        }
        IconAction(AetherIcons.Next, "Next track", playback::skipNext)
        val nextRepeat = when (state.repeat) {
            RepeatMode.Off -> RepeatMode.All
            RepeatMode.All -> RepeatMode.One
            RepeatMode.One -> RepeatMode.Off
        }
        Box(contentAlignment = Alignment.Center) {
            IconAction(
                AetherIcons.Repeat,
                "Repeat: ${state.repeat.name}",
                { playback.setRepeat(nextRepeat) },
                tint = if (state.repeat == RepeatMode.Off) AetherColors.Silver else AetherColors.Champagne,
            )
            if (state.repeat == RepeatMode.One) {
                Text("1", style = AetherText.DataSmall, color = AetherColors.Champagne)
            }
        }
    }
}

private fun BitPerfectStatus.tone(): Pair<Color, Boolean> = when (this) {
    BitPerfectStatus.Verified -> AetherColors.Cyan to true
    BitPerfectStatus.NotVerified -> AetherColors.Silver to false
    BitPerfectStatus.DspActive -> AetherColors.Champagne to true
    BitPerfectStatus.ResamplingDetected, BitPerfectStatus.OutputFormatChanged -> AetherColors.Danger to false
    BitPerfectStatus.UnsupportedOutput, BitPerfectStatus.Unknown -> AetherColors.Titanium to false
}

/** The signal path in order: file, engine, DSP, output. Values come from the player, not from guesses. */
@Composable
private fun AudioOutputCard(track: Track, output: OutputFormat?) {
    AetherPanel(
        title = "Audio output",
        caption = "From the file to Android's output. The last stage is what AETHER asked Android for, not a measurement at the DAC.",
    ) {
        SignalStage(
            title = "Audio source",
            lines = listOf(
                "Path: ${trackPathLabel(track.uri) ?: track.fileName}",
                "Format: ${track.formatSummary()}",
            ),
            last = false,
        )
        SignalStage(
            title = "AETHER engine",
            lines = listOf(
                "Engine: Media3 ExoPlayer",
                "Decoder: ${output?.decoderName ?: NOT_AVAILABLE}",
                "Input: ${track.sampleRateHz?.let(::formatSampleRate) ?: NOT_AVAILABLE}",
                "Output: ${output?.let { formatSampleRate(it.sampleRateHz) } ?: NOT_AVAILABLE}",
            ),
            last = false,
        )
        SignalStage(
            title = "EQ and DSP",
            lines = listOf("State: Not implemented yet"),
            last = false,
        )
        SignalStage(
            title = "Signal output",
            lines = listOf(
                "Output: Android AudioTrack, shared mixer",
                "Sampling rate: ${output?.let { formatSampleRate(it.sampleRateHz) } ?: NOT_AVAILABLE}",
                "Bits: ${output?.bitDepth?.let { "$it" } ?: NOT_AVAILABLE}",
                "Channels: ${output?.channelCount?.let(::formatChannels) ?: NOT_AVAILABLE}",
                "Format: ${output?.encodingLabel ?: NOT_AVAILABLE}",
            ),
            last = true,
        )
    }
}

@Composable
private fun SignalStage(title: String, lines: List<String>, last: Boolean) {
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Canvas(Modifier.width(14.dp).fillMaxHeight()) {
            val x = size.width / 2
            val dotY = 10.dp.toPx()
            if (!last) {
                // Runs on into the gap below so the path reads as one connected line.
                drawLine(AetherColors.Hairline, Offset(x, dotY), Offset(x, size.height + 12.dp.toPx()), 1.5.dp.toPx())
            }
            drawCircle(AetherColors.Champagne, 4.5.dp.toPx(), Offset(x, dotY))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge, color = AetherColors.Platinum)
            lines.forEach { line ->
                Text(line, style = AetherText.DataSmall, color = AetherColors.Silver)
            }
        }
    }
}

@Composable
private fun AudiophilePanels(state: PlaybackState, track: Track, capabilities: DeviceCapabilities) {
    val output = state.output
    val assessment = remember(track, output) { assessBitPerfect(track, output) }

    AetherPanel(
        title = "Source",
        caption = "Read from the file. Format values come from: ${track.formatSource.label}.",
    ) {
        DataRow("Codec", track.codec)
        DataRow("Class", track.quality.label)
        DataRow("Sample rate", track.sampleRateHz?.let(::formatSampleRate))
        DataRow("Bit depth", track.bitDepth?.let { "$it-bit" })
        DataRow("Channels", track.channels?.let(::formatChannels))
        DataRow("Average bitrate", track.bitrateKbps?.let { "$it kbps" })
    }

    AetherPanel(
        title = "Decoder and output",
        caption = "Reported by Android for the stream AETHER opened. This is what the player asked for, not a measurement at the DAC.",
    ) {
        DataRow("Playback engine", "Media3 ExoPlayer, AudioTrack")
        DataRow("Decoder", output?.decoderName)
        DataRow("Output sample rate", output?.sampleRateHz?.let(::formatSampleRate))
        DataRow("Output format", output?.encodingLabel)
        DataRow("Output channels", output?.channelCount?.let(::formatChannels))
        DataRow("Offload", output?.let { if (it.offload) "On" else "Off" })
        DataRow("System mixer rate", capabilities.outputSampleRateHz?.let { "$it Hz" })
        DataRow("Buffer underruns", state.underruns.toString())
    }

    val (color, filled) = assessment.status.tone()
    AetherPanel(
        title = "Bit-perfect check",
        trailing = { TagChip(assessment.status.label, color, filled) },
    ) {
        Text(assessment.reason, style = MaterialTheme.typography.bodyMedium, color = AetherColors.Silver)
    }
}

@Composable
private fun QueueDialog(state: PlaybackState, playback: PlaybackController, onDismiss: () -> Unit) {
    val shape = MaterialTheme.shapes.large
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(AetherColors.Graphite)
                .border(1.dp, AetherColors.Hairline, shape)
                .padding(start = 20.dp, top = 12.dp, end = 8.dp, bottom = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Queue, ${state.queue.size} tracks",
                    style = MaterialTheme.typography.titleLarge,
                    color = AetherColors.Platinum,
                    modifier = Modifier.weight(1f),
                )
                IconAction(AetherIcons.Close, "Close queue", onDismiss)
            }
            LazyColumn(Modifier.heightIn(max = 460.dp)) {
                itemsIndexed(state.queue) { index, entry ->
                    val current = index == state.currentIndex
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .clickable(onClickLabel = "Play ${entry.title}") { playback.skipToQueueItem(index); onDismiss() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "${index + 1}",
                            style = AetherText.DataSmall,
                            color = if (current) AetherColors.Champagne else AetherColors.Titanium,
                            modifier = Modifier.width(32.dp),
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (current) AetherColors.Champagne else AetherColors.Platinum,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                entry.artist ?: "Unknown artist",
                                style = MaterialTheme.typography.bodySmall,
                                color = AetherColors.Titanium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconAction(AetherIcons.Close, "Remove ${entry.title} from queue", { playback.removeFromQueue(index) })
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaylistPickerDialog(
    track: Track,
    playlists: List<Playlist>,
    onPick: (Long) -> Unit,
    onCreate: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    AetherDialog(onDismiss = onDismiss, title = "Add to playlist") {
        if (playlists.isEmpty()) {
            Text("No playlists yet. Create the first one below.", style = MaterialTheme.typography.bodyMedium, color = AetherColors.Silver)
        }
        playlists.forEach { playlist ->
            val already = playlist.entries.any { it.trackUri == track.uri }
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(enabled = !already, onClickLabel = "Add to ${playlist.name}") { onPick(playlist.id) },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    playlist.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (already) AetherColors.Titanium else AetherColors.Platinum,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (already) "Added" else "${playlist.entries.size}",
                    style = AetherText.DataSmall,
                    color = AetherColors.Titanium,
                )
            }
        }
        var name by remember { mutableStateOf("") }
        AetherTextField(name, { name = it }, "New playlist name")
        AetherButton("Create and add", { if (name.isNotBlank()) onCreate(name) }, Modifier.fillMaxWidth())
        AetherButton("Close", onDismiss, Modifier.fillMaxWidth(), primary = false)
    }
}

@Composable
private fun SleepTimerDialog(playback: PlaybackController, onDismiss: () -> Unit) {
    val endsAt by playback.sleepTimerEndsAtMs.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(endsAt) {
        while (endsAt != null) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    AetherDialog(onDismiss = onDismiss, title = "Sleep timer") {
        val end = endsAt
        if (end != null) {
            Text(
                "The music fades out and pauses in ${formatDuration((end - now).coerceAtLeast(0))}.",
                style = MaterialTheme.typography.bodyMedium,
                color = AetherColors.Silver,
            )
            AetherButton("Cancel timer", { playback.cancelSleepTimer(); onDismiss() }, Modifier.fillMaxWidth())
        } else {
            Text(
                "Playback fades out over a few seconds, then pauses.",
                style = MaterialTheme.typography.bodyMedium,
                color = AetherColors.Silver,
            )
        }
        listOf(15, 30, 45, 60).forEach { minutes ->
            AetherButton("$minutes minutes", { playback.startSleepTimer(minutes); onDismiss() }, Modifier.fillMaxWidth(), primary = false)
        }
        AetherButton("End of this track", { playback.startSleepTimerAtTrackEnd(); onDismiss() }, Modifier.fillMaxWidth(), primary = false)
        AetherButton("Close", onDismiss, Modifier.fillMaxWidth(), primary = false)
    }
}
