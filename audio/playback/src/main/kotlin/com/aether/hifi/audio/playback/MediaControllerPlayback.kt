package com.aether.hifi.audio.playback

import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.aether.hifi.core.common.ArtworkProvider
import com.aether.hifi.core.common.PlaybackController
import com.aether.hifi.core.common.PlaybackState
import com.aether.hifi.core.common.QueueEntry
import com.aether.hifi.core.common.RepeatMode
import com.aether.hifi.core.common.Track
import com.aether.hifi.core.common.queueWindow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executor

/**
 * UI-side handle on the playback service. Must be created, and its commands called, on the main thread.
 * Commands issued before the service connects are kept and run once it does.
 */
class MediaControllerPlayback(
    private val context: Context,
    private val artwork: ArtworkProvider,
    private val onTrackStarted: (Track) -> Unit = {},
) : PlaybackController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val knownTracks = HashMap<Long, Track>()

    private val core = MutableStateFlow(PlaybackState())
    private val _position = MutableStateFlow(0L)

    override val state: StateFlow<PlaybackState> =
        combine(core, PlaybackTelemetry.output, PlaybackTelemetry.underruns, PlaybackTelemetry.issue) { s, out, under, issue ->
            s.copy(output = out, underruns = under, issue = issue)
        }.stateIn(scope, SharingStarted.Eagerly, PlaybackState())

    override val position: StateFlow<Long> = _position.asStateFlow()

    private var controller: MediaController? = null
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var pollJob: Job? = null
    private var playJob: Job? = null

    // Shuffle is done by physically reordering the queue (current track first, the rest in random order,
    // each once), so the queue list always shows the real play order. ExoPlayer's own shuffle is kept off.
    private var shuffleOn = false

    private val _sleepEndsAt = MutableStateFlow<Long?>(null)
    override val sleepTimerEndsAtMs: StateFlow<Long?> = _sleepEndsAt.asStateFlow()
    private var sleepJob: Job? = null
    private val baseOrder = ArrayList<String>() // media ids in their original order while shuffled

    private fun connect() {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            {
                try {
                    val c = future.get()
                    controller = c
                    c.addListener(playerListener)
                    pending.forEach { it(c) }
                    pending.clear()
                    refresh()
                } catch (e: Exception) {
                    core.update { it.copy(error = "Could not connect to the playback service.") }
                }
            },
            Executor { mainHandler.post(it) },
        )
    }

    private val playerListener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = refresh()

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val track = mediaItem?.mediaId?.toLongOrNull()?.let { knownTracks[it] } ?: return
            onTrackStarted(track)
        }

        override fun onPlayerError(error: PlaybackException) {
            core.update { it.copy(error = "Playback error: ${error.errorCodeName}") }
        }
    }

    private fun refresh() {
        val c = controller ?: return
        val current = c.currentMediaItem
        val currentTrack = current?.mediaId?.toLongOrNull()?.let { knownTracks[it] }
        val reported = c.duration
        val duration = if (reported != C.TIME_UNSET && reported > 0) reported else currentTrack?.durationMs ?: 0L
        val queue = (0 until c.mediaItemCount).map { i ->
            val m = c.getMediaItemAt(i)
            QueueEntry(m.mediaId.toLongOrNull() ?: -1L, m.mediaMetadata.title?.toString().orEmpty(), m.mediaMetadata.artist?.toString())
        }
        val playing = c.isPlaying
        core.update {
            it.copy(
                connected = true,
                currentTrack = currentTrack,
                isPlaying = playing,
                isBuffering = c.playbackState == Player.STATE_BUFFERING,
                durationMs = duration,
                queue = queue,
                currentIndex = if (c.mediaItemCount > 0) c.currentMediaItemIndex else -1,
                shuffle = shuffleOn,
                repeat = when (c.repeatMode) {
                    Player.REPEAT_MODE_ALL -> RepeatMode.All
                    Player.REPEAT_MODE_ONE -> RepeatMode.One
                    else -> RepeatMode.Off
                },
                error = if (playing) null else it.error,
            )
        }
        _position.value = c.currentPosition.coerceAtLeast(0L)
        if (playing) startPolling() else stopPolling()
    }

    private fun startPolling() {
        if (pollJob?.isActive == true) return
        pollJob = scope.launch {
            while (isActive) {
                delay(250)
                controller?.let { _position.value = it.currentPosition.coerceAtLeast(0L) }
            }
        }
    }

    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private fun whenConnected(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else pending += block
    }

    private fun buildItem(track: Track, artworkBytes: ByteArray?): MediaItem {
        val meta = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setAlbumArtist(track.albumArtist)
        if (artworkBytes != null) meta.setArtworkData(artworkBytes, MediaMetadata.PICTURE_TYPE_FRONT_COVER)
        return MediaItem.Builder()
            .setMediaId(track.id.toString())
            .setUri(track.uri)
            .setMediaMetadata(meta.build())
            .build()
    }

    override fun playTracks(tracks: List<Track>, startIndex: Int, shuffle: Boolean?) {
        if (tracks.isEmpty() || startIndex !in tracks.indices) return
        val mode = shuffle ?: shuffleOn
        val window = queueWindow(tracks.size, startIndex)
        val slice = tracks.subList(window.from, window.toExclusive)
        slice.forEach { knownTracks[it.id] = it }

        // Play order: as listed, or the chosen track first followed by every other track once, shuffled.
        val startTrack = slice[window.startInWindow]
        val ordered = if (mode) {
            listOf(startTrack) + slice.filterIndexed { i, _ -> i != window.startInWindow }.shuffled()
        } else {
            slice
        }
        val startOrdered = if (mode) 0 else window.startInWindow

        PlaybackTelemetry.setIssue(null)
        playJob?.cancel() // two quick taps must not let the older queue overwrite the newer one
        playJob = scope.launch {
            // Artwork bytes only for the current and next two tracks; they feed the notification and lock screen.
            val items = withContext(Dispatchers.Default) {
                ordered.mapIndexed { i, t ->
                    val withArt = i in startOrdered..(startOrdered + 2)
                    buildItem(t, if (withArt) artwork.jpegBytes(t) else null)
                }
            }
            whenConnected { c ->
                c.shuffleModeEnabled = false
                baseOrder.clear()
                if (mode) baseOrder += slice.map { it.id.toString() }
                shuffleOn = mode
                c.setMediaItems(items, startOrdered, 0L)
                c.prepare()
                c.play()
                core.update { it.copy(shuffle = mode) }
            }
        }
    }

    override fun addToQueue(track: Track) {
        knownTracks[track.id] = track
        whenConnected { c ->
            if (shuffleOn) baseOrder += track.id.toString()
            c.addMediaItem(buildItem(track, null))
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
        }
    }

    override fun removeFromQueue(index: Int) = whenConnected { c ->
        if (index in 0 until c.mediaItemCount) {
            if (shuffleOn) baseOrder.remove(c.getMediaItemAt(index).mediaId)
            c.removeMediaItem(index)
        }
    }

    override fun skipToQueueItem(index: Int) = whenConnected { c ->
        if (index in 0 until c.mediaItemCount) {
            c.seekToDefaultPosition(index)
            startOrResume(c)
        }
    }

    override fun togglePlayPause() = whenConnected { c ->
        if (c.isPlaying) c.pause() else startOrResume(c)
    }

    override fun seekTo(positionMs: Long) = whenConnected { c ->
        c.seekTo(positionMs.coerceAtLeast(0L))
        _position.value = positionMs.coerceAtLeast(0L)
    }

    override fun skipNext() = whenConnected { c ->
        if (c.hasNextMediaItem()) {
            c.seekToNextMediaItem()
            recoverIfStopped(c)
        }
    }

    override fun skipPrevious() = whenConnected { c ->
        c.seekToPrevious()
        recoverIfStopped(c)
    }

    /** After an error or the end of the queue the player is idle or ended and ignores play until prepared. */
    private fun recoverIfStopped(c: MediaController) {
        if (c.mediaItemCount == 0) return
        when (c.playbackState) {
            Player.STATE_IDLE -> { c.prepare(); c.play() }
            Player.STATE_ENDED -> { c.seekToDefaultPosition(); c.play() }
        }
    }

    private fun startOrResume(c: MediaController) {
        if (c.mediaItemCount == 0) return
        when (c.playbackState) {
            Player.STATE_IDLE -> c.prepare()
            Player.STATE_ENDED -> c.seekToDefaultPosition()
        }
        c.play()
    }

    override fun setShuffle(enabled: Boolean) = whenConnected { c -> applyShuffle(c, enabled) }

    private fun applyShuffle(c: MediaController, enabled: Boolean) {
        if (enabled == shuffleOn) return
        val count = c.mediaItemCount
        if (count > 1) {
            val current = c.currentMediaItemIndex
            val items = (0 until count).map { c.getMediaItemAt(it) }
            if (enabled) {
                baseOrder.clear()
                baseOrder += items.map { it.mediaId }
                val others = items.filterIndexed { i, _ -> i != current }.shuffled()
                c.removeMediaItems(current + 1, count)
                c.removeMediaItems(0, current)
                c.addMediaItems(others)
            } else {
                // Rebuild the original order around the track that is playing now.
                val pool = items.groupBy { it.mediaId }.mapValues { ArrayDeque(it.value) }
                val ordered = ArrayList<MediaItem>()
                for (id in baseOrder) pool[id]?.removeFirstOrNull()?.let { ordered += it }
                pool.values.forEach { leftovers -> ordered += leftovers } // items added while shuffled
                val currentId = items[current].mediaId
                val position = ordered.indexOfFirst { it.mediaId == currentId }.coerceAtLeast(0)
                val head = ordered.subList(0, position).toList()
                val tail = ordered.subList(minOf(position + 1, ordered.size), ordered.size).toList()
                c.removeMediaItems(current + 1, count)
                c.removeMediaItems(0, current)
                if (head.isNotEmpty()) c.addMediaItems(0, head)
                if (tail.isNotEmpty()) c.addMediaItems(tail)
                baseOrder.clear()
            }
        }
        shuffleOn = enabled
        core.update { it.copy(shuffle = enabled) }
    }

    override fun setRepeat(mode: RepeatMode) = whenConnected { c ->
        c.repeatMode = when (mode) {
            RepeatMode.Off -> Player.REPEAT_MODE_OFF
            RepeatMode.All -> Player.REPEAT_MODE_ALL
            RepeatMode.One -> Player.REPEAT_MODE_ONE
        }
    }

    override fun startSleepTimer(minutes: Int) = startSleep(minutes * 60_000L)

    override fun startSleepTimerAtTrackEnd() {
        val remaining = core.value.durationMs - _position.value
        startSleep(remaining.coerceAtLeast(1_000L))
    }

    override fun cancelSleepTimer() {
        sleepJob?.cancel()
        sleepJob = null
        _sleepEndsAt.value = null
    }

    private fun startSleep(durationMs: Long) {
        sleepJob?.cancel()
        _sleepEndsAt.value = System.currentTimeMillis() + durationMs
        sleepJob = scope.launch {
            try {
                val fadeMs = minOf(SLEEP_FADE_MS, durationMs)
                delay(durationMs - fadeMs)
                val c = controller
                if (c != null) {
                    val steps = 12
                    for (i in 1..steps) {
                        c.volume = 1f - i / steps.toFloat()
                        delay(fadeMs / steps)
                    }
                    c.pause()
                }
                _sleepEndsAt.value = null
            } finally {
                controller?.volume = 1f // also runs when the timer is cancelled in the middle of the fade
            }
        }
    }

    private companion object {
        const val SLEEP_FADE_MS = 6_000L
    }

    // Last on purpose: connect() must run after every property above is initialised.
    init {
        connect()
    }
}
