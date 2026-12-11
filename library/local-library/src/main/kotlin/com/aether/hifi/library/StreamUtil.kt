package com.aether.hifi.library

import java.io.InputStream

/** Format values read straight from a file header. Nothing here is estimated. */
internal data class PcmStreamInfo(
    val sampleRateHz: Int,
    val channels: Int,
    val bitDepth: Int?,
    val totalFrames: Long?,
    val isFloat: Boolean = false,
) {
    val durationMs: Long? get() = totalFrames?.takeIf { it > 0 && sampleRateHz > 0 }?.let { it * 1000 / sampleRateHz }
}

internal fun InputStream.readFullyOrNull(n: Int): ByteArray? {
    val buf = ByteArray(n)
    var off = 0
    while (off < n) {
        val r = read(buf, off, n - off)
        if (r < 0) return null
        off += r
    }
    return buf
}

internal fun InputStream.skipFully(n: Long): Boolean {
    var left = n
    while (left > 0) {
        val skipped = skip(left)
        if (skipped > 0) left -= skipped
        else {
            if (read() < 0) return false
            left--
        }
    }
    return true
}

internal fun ByteArray.u8(i: Int): Int = this[i].toInt() and 0xFF
internal fun ByteArray.le16(i: Int): Int = u8(i) or (u8(i + 1) shl 8)
internal fun ByteArray.le32(i: Int): Long =
    u8(i).toLong() or (u8(i + 1).toLong() shl 8) or (u8(i + 2).toLong() shl 16) or (u8(i + 3).toLong() shl 24)
internal fun ByteArray.be16(i: Int): Int = (u8(i) shl 8) or u8(i + 1)
internal fun ByteArray.be32(i: Int): Long =
    (u8(i).toLong() shl 24) or (u8(i + 1).toLong() shl 16) or (u8(i + 2).toLong() shl 8) or u8(i + 3).toLong()
internal fun ByteArray.ascii(i: Int, len: Int): String = String(this, i, len, Charsets.ISO_8859_1)
