package com.aether.hifi.library

import java.io.InputStream

/** Reads the mandatory STREAMINFO block of a FLAC file: sample rate, channels, bit depth, total samples. */
internal object FlacStreamInfoParser {
    fun parse(input: InputStream): PcmStreamInfo? {
        var magic = input.readFullyOrNull(4) ?: return null
        if (magic.ascii(0, 3) == "ID3") {
            // ID3v2 header is 10 bytes: "ID3", version(2), flags(1), syncsafe size(4). We read 4 already.
            val rest = input.readFullyOrNull(6) ?: return null
            val flags = rest.u8(1)
            val size = (rest.u8(2) shl 21) or (rest.u8(3) shl 14) or (rest.u8(4) shl 7) or rest.u8(5)
            val footer = if (flags and 0x10 != 0) 10 else 0
            if (!input.skipFully((size + footer).toLong())) return null
            magic = input.readFullyOrNull(4) ?: return null
        }
        if (magic.ascii(0, 4) != "fLaC") return null

        val blockHeader = input.readFullyOrNull(4) ?: return null
        val blockType = blockHeader.u8(0) and 0x7F
        val blockLength = (blockHeader.u8(1) shl 16) or (blockHeader.u8(2) shl 8) or blockHeader.u8(3)
        if (blockType != 0 || blockLength < 34) return null

        val d = input.readFullyOrNull(34) ?: return null
        val sampleRate = (d.u8(10) shl 12) or (d.u8(11) shl 4) or (d.u8(12) shr 4)
        val channels = ((d.u8(12) shr 1) and 0x07) + 1
        val bitDepth = (((d.u8(12) and 0x01) shl 4) or (d.u8(13) shr 4)) + 1
        val totalSamples = ((d.u8(13) and 0x0F).toLong() shl 32) or
            (d.u8(14).toLong() shl 24) or (d.u8(15).toLong() shl 16) or
            (d.u8(16).toLong() shl 8) or d.u8(17).toLong()

        if (sampleRate <= 0) return null
        return PcmStreamInfo(sampleRate, channels, bitDepth, totalSamples.takeIf { it > 0 })
    }
}
