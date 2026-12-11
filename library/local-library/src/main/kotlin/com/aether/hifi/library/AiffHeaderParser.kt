package com.aether.hifi.library

import java.io.InputStream
import kotlin.math.pow
import kotlin.math.roundToInt

/** Reads the COMM chunk of an uncompressed AIFF file. AIFC (compressed) is deliberately not handled. */
internal object AiffHeaderParser {
    private const val MAX_CHUNKS = 64

    fun parse(input: InputStream): PcmStreamInfo? {
        val head = input.readFullyOrNull(12) ?: return null
        if (head.ascii(0, 4) != "FORM" || head.ascii(8, 4) != "AIFF") return null

        repeat(MAX_CHUNKS) {
            val h = input.readFullyOrNull(8) ?: return null
            val id = h.ascii(0, 4)
            val size = h.be32(4)
            if (id == "COMM") {
                if (size < 18 || size > 1024) return null
                val d = input.readFullyOrNull(size.toInt()) ?: return null
                val channels = d.be16(0)
                val frames = d.be32(2)
                val sampleSize = d.be16(6)
                val rate = extendedToDouble(d, 8).roundToInt()
                if (channels <= 0 || rate <= 0 || sampleSize <= 0) return null
                return PcmStreamInfo(rate, channels, sampleSize, frames.takeIf { it > 0 })
            }
            if (!input.skipFully(size + (size and 1L))) return null
        }
        return null
    }

    /** Decodes an 80-bit IEEE 754 extended-precision number (big-endian). */
    fun extendedToDouble(b: ByteArray, off: Int): Double {
        val exponent = ((b.u8(off) and 0x7F) shl 8) or b.u8(off + 1)
        var mantissa = 0L
        for (i in 2..9) mantissa = (mantissa shl 8) or b.u8(off + i).toLong()
        if (exponent == 0 && mantissa == 0L) return 0.0
        val hi = (mantissa ushr 32).toDouble()
        val lo = (mantissa and 0xFFFFFFFFL).toDouble()
        return (hi * 4294967296.0 + lo) * 2.0.pow(exponent - 16383 - 63)
    }
}
