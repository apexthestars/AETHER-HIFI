package com.aether.hifi.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class TrackFormatTest {
    private fun track(
        codec: String? = "FLAC",
        lossless: Boolean = true,
        rate: Int? = 96_000,
        depth: Int? = 24,
        bitrate: Int? = null,
    ) = Track(
        id = 1, uri = "u", treeUri = "t", fileName = "f", title = "t", artist = null, album = null,
        albumArtist = null, genre = null, year = null, trackNumber = null, durationMs = null,
        codec = codec, isLossless = lossless, sampleRateHz = rate, bitDepth = depth, channels = 2,
        bitrateKbps = bitrate, sizeBytes = 0, formatSource = FormatSource.FileHeader,
        quality = classifyQuality(lossless, rate, depth),
    )

    @Test fun sampleRateFormatting() {
        assertEquals("44.1 kHz", formatSampleRate(44_100))
        assertEquals("48 kHz", formatSampleRate(48_000))
        assertEquals("88.2 kHz", formatSampleRate(88_200))
        assertEquals("192 kHz", formatSampleRate(192_000))
    }

    @Test fun durationFormatting() {
        assertEquals("0:09", formatDuration(9_400))
        assertEquals("3:05", formatDuration(185_000))
        assertEquals("1:02:03", formatDuration(3_723_000))
    }

    @Test fun losslessSummaryShowsRateAndDepth() =
        assertEquals("FLAC 96 kHz / 24-bit", track().formatSummary())

    @Test fun losslessSummaryOmitsMissingDepth() =
        assertEquals("FLAC 44.1 kHz", track(rate = 44_100, depth = null).formatSummary())

    @Test fun lossySummaryPrefersBitrate() =
        assertEquals("MP3 320 kbps", track(codec = "MP3", lossless = false, rate = 44_100, depth = null, bitrate = 320).formatSummary())

    @Test fun lossySummaryFallsBackToRate() =
        assertEquals("AAC 44.1 kHz", track(codec = "AAC", lossless = false, rate = 44_100, depth = null).formatSummary())

    @Test fun emptyWhenNothingKnown() =
        assertEquals("Format not available", track(codec = null, rate = null, depth = null).formatSummary())

    @Test fun channelLabels() {
        assertEquals("Mono", formatChannels(1))
        assertEquals("Stereo", formatChannels(2))
        assertEquals("6 channels", formatChannels(6))
    }

    @Test fun countLabelPluralises() {
        assertEquals("1 track", countLabel(1, "track"))
        assertEquals("0 tracks", countLabel(0, "track"))
        assertEquals("12 tracks", countLabel(12, "track"))
        assertEquals("2 albums", countLabel(2, "album"))
    }

    @Test fun pathLabelOfInternalStorageFile() = assertEquals(
        "Internal storage/Music/01 - Maroon 5 - Animals.flac",
        trackPathLabel("content://com.android.externalstorage.documents/tree/primary%3AMusic/document/primary%3AMusic%2F01%20-%20Maroon%205%20-%20Animals.flac"),
    )

    @Test fun pathLabelOfRemovableStorageFile() = assertEquals(
        "Storage 1234-ABCD/Music/a.flac",
        trackPathLabel("content://com.android.externalstorage.documents/tree/1234-ABCD%3AMusic/document/1234-ABCD%3AMusic%2Fa.flac"),
    )

    @Test fun pathLabelIsNullWithoutDocumentPart() =
        org.junit.Assert.assertNull(trackPathLabel("content://media/external/audio/media/42"))
}
