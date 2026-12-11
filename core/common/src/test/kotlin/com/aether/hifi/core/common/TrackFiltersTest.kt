package com.aether.hifi.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackFiltersTest {
    private var next = 1L

    private fun t(codec: String?, rate: Int?, depth: Int?, modified: Long = 0) = Track(
        id = next++, uri = "u", treeUri = "t", fileName = "f", title = "t", artist = null, album = null,
        albumArtist = null, genre = null, year = null, trackNumber = null, durationMs = null,
        codec = codec, isLossless = codec == "FLAC", sampleRateHz = rate, bitDepth = depth, channels = 2,
        bitrateKbps = null, sizeBytes = 0, formatSource = FormatSource.FileHeader,
        quality = classifyQuality(codec == "FLAC", rate, depth), lastModifiedMs = modified,
    )

    @Test fun emptyFilterMatchesEverythingAndCountsZero() {
        assertTrue(TrackFilter().matches(t("MP3", null, null)))
        assertEquals(0, TrackFilter().activeCount)
    }

    @Test fun filtersCombineWithAnd() {
        val f = TrackFilter(codec = "FLAC", sampleRateHz = 96_000)
        assertTrue(f.matches(t("FLAC", 96_000, 24)))
        assertFalse(f.matches(t("FLAC", 44_100, 16)))
        assertFalse(f.matches(t("WAV PCM", 96_000, 24)))
        assertEquals(2, f.activeCount)
    }

    @Test fun unknownValueNeverMatchesASpecificFilter() =
        assertFalse(TrackFilter(bitDepth = 24).matches(t("MP3", 44_100, null)))

    @Test fun optionsAreDistinctAndSorted() {
        val o = filterOptions(listOf(t("MP3", 44_100, null), t("FLAC", 96_000, 24), t("FLAC", 44_100, 16)))
        assertEquals(listOf("FLAC", "MP3"), o.codecs)
        assertEquals(listOf(44_100, 96_000), o.sampleRates)
        assertEquals(listOf(16, 24), o.bitDepths)
    }

    @Test fun newestFilesAreOrderedByFileDateAndLimited() {
        val tracks = listOf(t("FLAC", 44_100, 16, modified = 100), t("FLAC", 44_100, 16, modified = 300), t("FLAC", 44_100, 16, modified = 200))
        assertEquals(listOf(300L, 200L), newestFiles(tracks, limit = 2).map { it.lastModifiedMs })
    }

    @Test fun hiResAndDeepBitLists() {
        val tracks = listOf(t("FLAC", 44_100, 16), t("FLAC", 96_000, 24), t("FLAC", 44_100, 24), t("MP3", 44_100, null))
        assertEquals(2, hiResTracks(tracks).size)
        assertEquals(2, deepBitTracks(tracks).size)
        assertEquals(0, deepBitTracks(tracks, minBits = 32).size)
    }
}
