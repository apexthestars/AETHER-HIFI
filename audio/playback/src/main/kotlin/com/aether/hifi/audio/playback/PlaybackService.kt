package com.aether.hifi.audio.playback

import android.content.Intent
import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.aether.hifi.core.common.AppServices
import com.aether.hifi.core.common.OutputFormat
import com.aether.hifi.core.common.formatDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Owns the ExoPlayer and the MediaSession. The notification, lock-screen and Bluetooth controls
 * all come from the session. The Player interface is the seam where a native engine can replace ExoPlayer later.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var lastDecoder: String? = null
    private var consecutiveErrors = 0
    private var awaitingSeek = false
    private var seekStartedAt = 0L
    private var seekTargetMs = 0L

    private fun log(category: String, message: String) {
        val events = (application as? AppServices)?.eventLog ?: return
        scope.launch { events.record(category, message) }
    }

    override fun onCreate() {
        super.onCreate()
        // Local files load fast, so start playing after half a second of audio instead of the 2.5 s
        // (5 s after a stall) that ExoPlayer waits for by default. This shortens the wait after a seek.
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                /* minBufferMs = */ 15_000,
                /* maxBufferMs = */ 40_000,
                /* bufferForPlaybackMs = */ 500,
                /* bufferForPlaybackAfterRebufferMs = */ 1_000,
            )
            .setPrioritizeTimeOverSizeThresholds(true)
            .build()
        val player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // pauses when headphones are unplugged
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()

        player.addAnalyticsListener(telemetry)
        player.addListener(playerListener)
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run {
            player.release()
            release()
        }
        session = null
        PlaybackTelemetry.reset()
        scope.cancel()
        super.onDestroy()
    }

    private val playerListener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val title = mediaItem?.mediaMetadata?.title ?: return
            log("playback", "Now playing: $title (${transitionName(reason)})")
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            log("playback", "${if (playWhenReady) "Play" else "Pause"} (${playWhenReadyReasonName(reason)})")
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            log(
                "playback",
                when (playbackSuppressionReason) {
                    Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS -> "Playback held: another app has audio focus"
                    Player.PLAYBACK_SUPPRESSION_REASON_UNSUITABLE_AUDIO_OUTPUT -> "Playback held: no suitable audio output"
                    else -> "Playback no longer held"
                },
            )
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int,
        ) {
            if (reason != Player.DISCONTINUITY_REASON_SEEK) return
            seekStartedAt = SystemClock.elapsedRealtime()
            seekTargetMs = newPosition.positionMs
            if (session?.player?.playbackState == Player.STATE_READY) {
                log("seek", "Seek to ${formatDuration(seekTargetMs)}: instant (data was already buffered)")
            } else {
                awaitingSeek = true
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> if (awaitingSeek && session?.player?.playWhenReady != true) finishSeekLog("ready while paused")
                Player.STATE_ENDED -> log("playback", "Reached the end of the queue")
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (!isPlaying) return
            consecutiveErrors = 0
            if (awaitingSeek) finishSeekLog("sound resumed")
        }

        override fun onPlayerError(error: PlaybackException) {
            val player = session?.player ?: return
            val title = player.currentMediaItem?.mediaMetadata?.title?.toString() ?: "this track"
            awaitingSeek = false
            consecutiveErrors++
            val canSkip = consecutiveErrors <= MAX_CONSECUTIVE_SKIPS && player.hasNextMediaItem()
            val message = "Could not play \"$title\" (${error.errorCodeName})"
            PlaybackTelemetry.setIssue(if (canSkip) "$message. Skipped to the next track." else message)
            log("error", message + if (canSkip) ", skipping to the next track" else ", stopped")
            if (canSkip) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }

        private fun finishSeekLog(what: String) {
            awaitingSeek = false
            val elapsed = SystemClock.elapsedRealtime() - seekStartedAt
            log("seek", "Seek to ${formatDuration(seekTargetMs)}: $what after $elapsed ms")
        }
    }

    private fun transitionName(reason: Int): String = when (reason) {
        Player.MEDIA_ITEM_TRANSITION_REASON_AUTO -> "next in queue"
        Player.MEDIA_ITEM_TRANSITION_REASON_SEEK -> "skipped"
        Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT -> "repeat"
        Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED -> "queue changed"
        else -> "code $reason"
    }

    private fun playWhenReadyReasonName(reason: Int): String = when (reason) {
        Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST -> "you or the app"
        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS -> "audio focus lost to another app"
        Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY -> "headphones or output disconnected"
        Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE -> "notification, headset or Bluetooth control"
        Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM -> "end of item"
        else -> "code $reason"
    }

    private companion object {
        const val MAX_CONSECUTIVE_SKIPS = 5
    }

    private val telemetry = object : AnalyticsListener {
        override fun onAudioDecoderInitialized(
            eventTime: AnalyticsListener.EventTime,
            decoderName: String,
            initializedTimestampMs: Long,
            initializationDurationMs: Long,
        ) {
            lastDecoder = decoderName
        }

        override fun onAudioTrackInitialized(
            eventTime: AnalyticsListener.EventTime,
            audioTrackConfig: AudioSink.AudioTrackConfig,
        ) {
            val (label, depth, isFloat) = describeEncoding(audioTrackConfig.encoding)
            val channels = Integer.bitCount(audioTrackConfig.channelConfig)
            val format = OutputFormat(
                sampleRateHz = audioTrackConfig.sampleRate,
                channelCount = channels,
                encodingLabel = label,
                bitDepth = depth,
                isFloat = isFloat,
                offload = audioTrackConfig.offload,
                decoderName = lastDecoder,
            )
            PlaybackTelemetry.setOutput(format)
            log("audio", "Output opened: ${format.sampleRateHz} Hz, $label, $channels ch, decoder ${lastDecoder ?: "unknown"}")
        }

        override fun onAudioUnderrun(
            eventTime: AnalyticsListener.EventTime,
            bufferSize: Int,
            bufferSizeMs: Long,
            elapsedSinceLastFeedMs: Long,
        ) {
            PlaybackTelemetry.addUnderrun()
            log("audio", "Buffer underrun (${elapsedSinceLastFeedMs} ms since last feed)")
        }
    }

    private fun describeEncoding(encoding: Int): Triple<String, Int?, Boolean> = when (encoding) {
        C.ENCODING_PCM_8BIT -> Triple("PCM 8-bit", 8, false)
        C.ENCODING_PCM_16BIT, C.ENCODING_PCM_16BIT_BIG_ENDIAN -> Triple("PCM 16-bit", 16, false)
        C.ENCODING_PCM_24BIT, C.ENCODING_PCM_24BIT_BIG_ENDIAN -> Triple("PCM 24-bit", 24, false)
        C.ENCODING_PCM_32BIT, C.ENCODING_PCM_32BIT_BIG_ENDIAN -> Triple("PCM 32-bit", 32, false)
        C.ENCODING_PCM_FLOAT -> Triple("PCM 32-bit float", 32, true)
        else -> Triple("Encoded stream (code $encoding)", null, false)
    }
}
