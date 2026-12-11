package com.aether.hifi.core.common

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

enum class AudioQuality(val label: String) {
    HiRes("Hi-Res"),
    Lossless("Lossless"),
    Standard("Standard"),
}

/** Where a track's technical format values came from. Shown to the user in the track detail. */
enum class FormatSource(val label: String) {
    FileHeader("File header"),
    AndroidExtractor("Android media extractor"),
    Unknown("Not available"),
}

/**
 * Hi-Res means lossless AND (more than 16-bit OR above 48 kHz). Lossy files are always Standard,
 * whatever their bitrate. Unknown values never promote a file to Hi-Res.
 */
fun classifyQuality(lossless: Boolean, sampleRateHz: Int?, bitDepth: Int?): AudioQuality = when {
    !lossless -> AudioQuality.Standard
    (bitDepth ?: 0) > 16 || (sampleRateHz ?: 0) > 48_000 -> AudioQuality.HiRes
    else -> AudioQuality.Lossless
}

data class Track(
    val id: Long,
    val uri: String,
    val treeUri: String,
    val fileName: String,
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
    val sizeBytes: Long,
    val formatSource: FormatSource,
    val quality: AudioQuality,
    /** The file's own modified date. Used for "Newest files"; it is not the date AETHER first saw the file. */
    val lastModifiedMs: Long = 0,
)

data class LibraryFolder(val treeUri: String, val displayName: String)

sealed interface ScanState {
    data object Idle : ScanState
    data class Scanning(val filesChecked: Int) : ScanState
    data class Done(
        val added: Int,
        val updated: Int,
        val removed: Int,
        val unreadable: Int,
        val finishedAtMs: Long,
    ) : ScanState
    data class Failed(val message: String) : ScanState
}

interface LibraryRepository {
    val tracks: Flow<List<Track>>
    val scanState: StateFlow<ScanState>
    val folders: StateFlow<List<LibraryFolder>>

    /** Keeps read access to the folder across restarts, then scans it. */
    suspend fun addFolder(treeUri: String)
    suspend fun rescanAll()
    suspend fun removeFolder(treeUri: String)
}
