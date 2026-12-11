package com.aether.hifi.core.common

import android.graphics.Bitmap
import kotlinx.coroutines.flow.StateFlow

enum class RepeatMode { Off, All, One }

data class QueueEntry(val trackId: Long, val title: String, val artist: String?)

/**
 * What the audio pipeline reports about the stream AETHER opened.
 * It is the AudioTrack configuration requested by the player, not a measurement of what reaches the DAC.
 */
data class OutputFormat(
    val sampleRateHz: Int,
    val channelCount: Int,
    val encodingLabel: String,
    val bitDepth: Int?,
    val isFloat: Boolean,
    val offload: Boolean,
    val decoderName: String?,
)

/** Position is exposed separately (see [PlaybackController.position]) so screens do not recompose 4 times a second. */
data class PlaybackState(
    val connected: Boolean = false,
    val currentTrack: Track? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val durationMs: Long = 0,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.Off,
    val output: OutputFormat? = null,
    val underruns: Int = 0,
    val error: String? = null,
    /** Something AETHER handled on its own, for example a track that could not be opened and was skipped. */
    val issue: String? = null,
)

interface PlaybackController {
    val state: StateFlow<PlaybackState>
    val position: StateFlow<Long>

    /** Replaces the queue with a window of [tracks] around [startIndex] and starts playing. [shuffle] true or false sets shuffle mode; null keeps the current mode. */
    fun playTracks(tracks: List<Track>, startIndex: Int, shuffle: Boolean? = null)
    fun addToQueue(track: Track)
    fun removeFromQueue(index: Int)
    fun skipToQueueItem(index: Int)
    fun togglePlayPause()
    fun seekTo(positionMs: Long)
    fun skipNext()
    fun skipPrevious()
    fun setShuffle(enabled: Boolean)
    fun setRepeat(mode: RepeatMode)

    /** Wall-clock time (System.currentTimeMillis) when the sleep timer will pause playback, or null. */
    val sleepTimerEndsAtMs: StateFlow<Long?>

    /** Fades the volume out over the last seconds, then pauses. */
    fun startSleepTimer(minutes: Int)
    fun startSleepTimerAtTrackEnd()
    fun cancelSleepTimer()
}

data class Artwork(val bitmap: Bitmap, val accentRgb: Int?)

interface ArtworkProvider {
    suspend fun load(track: Track, maxSizePx: Int = 720): Artwork?
    suspend fun jpegBytes(track: Track, maxSizePx: Int = 512): ByteArray?

    /** Small cover for lists. Tracks of one album share a single cached image. */
    suspend fun thumbnail(track: Track, sizePx: Int = 192): Bitmap?

    /** Bumps whenever a playlist cover is set or removed, so screens can reload it. */
    val coverVersion: StateFlow<Int>

    /** The playlist's own cover when one was chosen, otherwise the cover of [fallback]. */
    suspend fun playlistCover(playlistId: Long, fallback: Track?, sizePx: Int = 384): Bitmap?
    fun hasPlaylistCover(playlistId: Long): Boolean

    /** Copies the picked image into app storage, scaled down. The original image is not touched. */
    suspend fun setPlaylistCover(playlistId: Long, imageUri: String): Boolean
    fun removePlaylistCover(playlistId: Long)
}

/** Lets services created by the system reach app-wide objects without depending on the app module. */
interface AppServices {
    val eventLog: EventLog
}

data class QueueWindow(val from: Int, val toExclusive: Int, val startInWindow: Int)

/**
 * The player queue is limited to a window around the tapped track. Very long lists would not fit
 * in one inter-process transfer to the playback service.
 */
fun queueWindow(total: Int, startIndex: Int, before: Int = 50, after: Int = 250): QueueWindow {
    require(total > 0 && startIndex in 0 until total) { "startIndex $startIndex outside 0 until $total" }
    val from = (startIndex - before).coerceAtLeast(0)
    val to = (startIndex + after + 1).coerceAtMost(total)
    return QueueWindow(from, to, startIndex - from)
}
