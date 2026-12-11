package com.aether.hifi.library

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.aether.hifi.core.common.AudioQuality
import com.aether.hifi.core.common.FormatSource
import com.aether.hifi.core.common.classifyQuality
import java.io.BufferedInputStream

internal data class ProbeResult(
    val title: String,
    val artist: String?,
    val album: String?,
    val albumArtist: String?,
    val genre: String?,
    val year: Int?,
    val trackNumber: Int?,
    val durationMs: Long?,
    val codec: String?,
    val isLossless: Boolean,
    val sampleRateHz: Int?,
    val bitDepth: Int?,
    val channels: Int?,
    val bitrateKbps: Int?,
    val formatSource: FormatSource,
    val quality: AudioQuality,
)

/**
 * Reads technical format from the file itself.
 * FLAC, WAV and AIFF are parsed from their own headers (sample rate and bit depth are exact).
 * Other formats use Android's MediaExtractor; bit depth is then left empty rather than guessed.
 */
internal class AudioFileProbe(private val context: Context) {

    private data class Tags(
        val title: String?, val artist: String?, val album: String?, val albumArtist: String?,
        val genre: String?, val year: Int?, val trackNumber: Int?, val durationMs: Long?, val bitrateKbps: Int?,
    )

    private data class ExtractorInfo(val mime: String?, val sampleRate: Int?, val channels: Int?, val bitrateKbps: Int?)

    fun probe(file: ScannedFile): ProbeResult? {
        val kind = AudioKind.fromFileName(file.name) ?: return null
        val header = readHeader(kind, file.uri)
        val tags = readTags(file.uri)
        val extractor = if (header == null || kind == AudioKind.Mp4Audio) readExtractor(file.uri) else null
        if (header == null && tags == null && extractor == null) return null

        val codec: String
        val lossless: Boolean
        when (kind) {
            AudioKind.Flac -> { codec = "FLAC"; lossless = true }
            AudioKind.Wav -> { codec = if (header?.isFloat == true) "WAV float" else "WAV PCM"; lossless = header != null }
            AudioKind.Aiff -> { codec = "AIFF PCM"; lossless = header != null }
            AudioKind.Mp3 -> { codec = "MP3"; lossless = false }
            AudioKind.AacAdts -> { codec = "AAC"; lossless = false }
            AudioKind.Opus -> { codec = "Opus"; lossless = false }
            AudioKind.Ogg -> {
                codec = when (extractor?.mime) { "audio/opus" -> "Opus"; "audio/vorbis" -> "Vorbis"; else -> "Ogg" }
                lossless = false
            }
            AudioKind.Mp4Audio -> when (extractor?.mime) {
                "audio/alac" -> { codec = "ALAC"; lossless = true }
                "audio/mp4a-latm" -> { codec = "AAC"; lossless = false }
                else -> { codec = "MP4 audio"; lossless = false }
            }
        }

        val sampleRate = header?.sampleRateHz ?: extractor?.sampleRate
        val bitDepth = header?.bitDepth // only ever from a header; never guessed
        val channels = header?.channels ?: extractor?.channels
        val bitrate = tags?.bitrateKbps ?: extractor?.bitrateKbps
        val duration = tags?.durationMs ?: header?.durationMs
        val source = when {
            header != null -> FormatSource.FileHeader
            extractor != null -> FormatSource.AndroidExtractor
            else -> FormatSource.Unknown
        }

        return ProbeResult(
            title = tags?.title?.takeIf { it.isNotBlank() } ?: file.name.substringBeforeLast('.'),
            artist = tags?.artist, album = tags?.album, albumArtist = tags?.albumArtist,
            genre = tags?.genre, year = tags?.year, trackNumber = tags?.trackNumber,
            durationMs = duration, codec = codec, isLossless = lossless,
            sampleRateHz = sampleRate, bitDepth = bitDepth, channels = channels, bitrateKbps = bitrate,
            formatSource = source, quality = classifyQuality(lossless, sampleRate, bitDepth),
        )
    }

    private fun readHeader(kind: AudioKind, uri: Uri): PcmStreamInfo? = try {
        context.contentResolver.openInputStream(uri)?.use { raw ->
            val input = BufferedInputStream(raw, 8192)
            when (kind) {
                AudioKind.Flac -> FlacStreamInfoParser.parse(input)
                AudioKind.Wav -> WavHeaderParser.parse(input)
                AudioKind.Aiff -> AiffHeaderParser.parse(input)
                else -> null
            }
        }
    } catch (e: Exception) {
        null
    }

    private fun readTags(uri: Uri): Tags? = try {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            fun text(key: Int) = r.extractMetadata(key)?.trim()?.takeIf { it.isNotEmpty() }
            Tags(
                title = text(MediaMetadataRetriever.METADATA_KEY_TITLE),
                artist = text(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                album = text(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                albumArtist = text(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST),
                genre = text(MediaMetadataRetriever.METADATA_KEY_GENRE),
                year = text(MediaMetadataRetriever.METADATA_KEY_YEAR)?.take(4)?.toIntOrNull()?.takeIf { it > 0 },
                trackNumber = text(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    ?.substringBefore('/')?.trim()?.toIntOrNull()?.takeIf { it > 0 },
                durationMs = text(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 },
                bitrateKbps = text(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toLongOrNull()
                    ?.let { (it / 1000).toInt() }?.takeIf { it > 0 },
            )
        } finally {
            r.release()
        }
    } catch (e: Exception) {
        null
    }

    private fun readExtractor(uri: Uri): ExtractorInfo? = try {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(context, uri, null)
            var info: ExtractorInfo? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    info = ExtractorInfo(
                        mime = mime,
                        sampleRate = if (f.containsKey(MediaFormat.KEY_SAMPLE_RATE)) f.getInteger(MediaFormat.KEY_SAMPLE_RATE) else null,
                        channels = if (f.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) f.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else null,
                        bitrateKbps = if (f.containsKey(MediaFormat.KEY_BIT_RATE)) f.getInteger(MediaFormat.KEY_BIT_RATE) / 1000 else null,
                    )
                    break
                }
            }
            info
        } finally {
            ex.release()
        }
    } catch (e: Exception) {
        null
    }
}
