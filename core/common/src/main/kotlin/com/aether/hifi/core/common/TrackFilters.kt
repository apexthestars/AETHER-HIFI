package com.aether.hifi.core.common

/** Filters on top of the quality filter. A null field means "any". */
data class TrackFilter(
    val codec: String? = null,
    val sampleRateHz: Int? = null,
    val bitDepth: Int? = null,
) {
    val activeCount: Int get() = listOfNotNull(codec, sampleRateHz, bitDepth).size

    fun matches(track: Track): Boolean =
        (codec == null || track.codec == codec) &&
            (sampleRateHz == null || track.sampleRateHz == sampleRateHz) &&
            (bitDepth == null || track.bitDepth == bitDepth)
}

/** Only values that really occur in the library are offered. */
data class FilterOptions(
    val codecs: List<String> = emptyList(),
    val sampleRates: List<Int> = emptyList(),
    val bitDepths: List<Int> = emptyList(),
)

fun filterOptions(tracks: List<Track>): FilterOptions = FilterOptions(
    codecs = tracks.mapNotNull { it.codec }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER),
    sampleRates = tracks.mapNotNull { it.sampleRateHz }.distinct().sorted(),
    bitDepths = tracks.mapNotNull { it.bitDepth }.distinct().sorted(),
)

/** The newest files by their modified date. */
fun newestFiles(tracks: List<Track>, limit: Int = 50): List<Track> =
    tracks.sortedWith(compareByDescending<Track> { it.lastModifiedMs }.thenByDescending { it.id }).take(limit)

fun hiResTracks(tracks: List<Track>): List<Track> = tracks.filter { it.quality == AudioQuality.HiRes }

/** Tracks whose header says [minBits] or more. Unknown bit depth never counts. */
fun deepBitTracks(tracks: List<Track>, minBits: Int = 24): List<Track> =
    tracks.filter { (it.bitDepth ?: 0) >= minBits }
