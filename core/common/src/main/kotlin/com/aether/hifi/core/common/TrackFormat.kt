package com.aether.hifi.core.common

import java.util.Locale

fun formatSampleRate(hz: Int): String =
    if (hz % 1000 == 0) "${hz / 1000} kHz" else String.format(Locale.US, "%.1f kHz", hz / 1000.0)

fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val h = totalSeconds / 3600
    val m = (totalSeconds % 3600) / 60
    val s = totalSeconds % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
    else String.format(Locale.US, "%d:%02d", m, s)
}

fun formatSize(bytes: Long): String = String.format(Locale.US, "%.1f MB", bytes / 1_048_576.0)

fun formatChannels(count: Int): String = when (count) {
    1 -> "Mono"
    2 -> "Stereo"
    else -> "$count channels"
}

/** One-line technical summary, e.g. "FLAC 96 kHz / 24-bit" or "MP3 320 kbps". Missing values are omitted, never guessed. */
fun Track.formatSummary(): String {
    val detail = if (isLossless) {
        listOfNotNull(sampleRateHz?.let(::formatSampleRate), bitDepth?.let { "$it-bit" }).joinToString(" / ")
    } else {
        bitrateKbps?.let { "$it kbps" } ?: sampleRateHz?.let(::formatSampleRate) ?: ""
    }
    return listOfNotNull(codec, detail.ifEmpty { null }).joinToString(" ").ifEmpty { "Format not available" }
}

/** "1 track", "2 tracks". */
fun countLabel(count: Int, singular: String, plural: String = singular + "s"): String =
    "$count ${if (count == 1) singular else plural}"

/**
 * Human-readable location taken from a document URI, for example "Internal storage/Music/Song.flac".
 * Returns null when the URI has no document part.
 */
fun trackPathLabel(uri: String): String? {
    val marker = "/document/"
    val at = uri.indexOf(marker)
    if (at < 0) return null
    val docId = try {
        java.net.URLDecoder.decode(uri.substring(at + marker.length), "UTF-8")
    } catch (e: Exception) {
        return null
    }
    val volume = docId.substringBefore(':', "")
    val path = docId.substringAfter(':', docId)
    val label = when {
        volume.isEmpty() -> return path
        volume == "primary" -> "Internal storage"
        else -> "Storage $volume"
    }
    return "$label/$path"
}
