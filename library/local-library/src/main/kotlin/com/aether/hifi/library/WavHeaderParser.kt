package com.aether.hifi.library

import java.io.InputStream

/** Reads a RIFF/WAVE header. Only integer PCM and IEEE float are accepted as lossless. */
internal object WavHeaderParser {
    private const val MAX_CHUNKS = 64
    private const val TAG_PCM = 1
    private const val TAG_FLOAT = 3
    private const val TAG_EXTENSIBLE = 0xFFFE

    private class Fmt(val sampleRate: Int, val channels: Int, val blockAlign: Int, val bitDepth: Int, val isFloat: Boolean)

    fun parse(input: InputStream): PcmStreamInfo? {
        val riff = input.readFullyOrNull(12) ?: return null
        if (riff.ascii(0, 4) != "RIFF" || riff.ascii(8, 4) != "WAVE") return null

        var fmt: Fmt? = null
        repeat(MAX_CHUNKS) {
            val h = input.readFullyOrNull(8) ?: return null
            val id = h.ascii(0, 4)
            val size = h.le32(4)
            when (id) {
                "fmt " -> {
                    if (size < 16 || size > 1024) return null
                    val d = input.readFullyOrNull(size.toInt()) ?: return null
                    if (size % 2 == 1L && !input.skipFully(1)) return null
                    fmt = parseFmt(d) ?: return null
                }
                "data" -> {
                    val f = fmt ?: return null
                    val frames = if (size in 1 until 0xFFFFFFFFL && f.blockAlign > 0) size / f.blockAlign else null
                    return PcmStreamInfo(f.sampleRate, f.channels, f.bitDepth, frames, f.isFloat)
                }
                else -> if (!input.skipFully(size + (size and 1L))) return null
            }
        }
        return null
    }

    private fun parseFmt(d: ByteArray): Fmt? {
        val tag = d.le16(0)
        val channels = d.le16(2)
        val sampleRate = d.le32(4).toInt()
        val blockAlign = d.le16(12)
        val container = d.le16(14)
        var effectiveTag = tag
        var depth = container
        if (tag == TAG_EXTENSIBLE && d.size >= 26) {
            val valid = d.le16(18)
            if (valid in 1..container) depth = valid
            effectiveTag = d.le16(24)
        }
        if (effectiveTag != TAG_PCM && effectiveTag != TAG_FLOAT) return null
        if (sampleRate <= 0 || channels <= 0 || depth <= 0) return null
        return Fmt(sampleRate, channels, blockAlign, depth, effectiveTag == TAG_FLOAT)
    }
}
