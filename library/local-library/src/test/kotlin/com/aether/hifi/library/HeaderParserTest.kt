package com.aether.hifi.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class HeaderParserTest {

    // ---- builders ----
    private fun ByteArrayOutputStream.ascii(s: String) = write(s.toByteArray(Charsets.ISO_8859_1))
    private fun ByteArrayOutputStream.le16(v: Int) { write(v and 0xFF); write((v shr 8) and 0xFF) }
    private fun ByteArrayOutputStream.le32(v: Long) { for (i in 0..3) write(((v shr (8 * i)) and 0xFF).toInt()) }
    private fun ByteArrayOutputStream.be16(v: Int) { write((v shr 8) and 0xFF); write(v and 0xFF) }
    private fun ByteArrayOutputStream.be32(v: Long) { for (i in 3 downTo 0) write(((v shr (8 * i)) and 0xFF).toInt()) }

    private fun flac(sr: Int, ch: Int, bps: Int, total: Long, id3Bytes: Int = -1): ByteArray {
        val out = ByteArrayOutputStream()
        if (id3Bytes >= 0) {
            out.ascii("ID3"); out.write(4); out.write(0); out.write(0)
            out.write(0); out.write(0); out.write((id3Bytes shr 7) and 0x7F); out.write(id3Bytes and 0x7F)
            out.write(ByteArray(id3Bytes))
        }
        out.ascii("fLaC")
        out.write(0x80); out.write(0); out.write(0); out.write(34)
        val d = ByteArray(34)
        d[0] = 0x10; d[2] = 0x10                                   // block sizes (irrelevant)
        d[10] = ((sr shr 12) and 0xFF).toByte()
        d[11] = ((sr shr 4) and 0xFF).toByte()
        d[12] = ((((sr and 0xF) shl 4) or (((ch - 1) and 7) shl 1) or (((bps - 1) shr 4) and 1))).toByte()
        d[13] = (((((bps - 1) and 0xF) shl 4) or ((total shr 32) and 0xF).toInt())).toByte()
        d[14] = ((total shr 24) and 0xFF).toByte()
        d[15] = ((total shr 16) and 0xFF).toByte()
        d[16] = ((total shr 8) and 0xFF).toByte()
        d[17] = (total and 0xFF).toByte()
        out.write(d)
        return out.toByteArray()
    }

    private fun wavFmt(out: ByteArrayOutputStream, tag: Int, ch: Int, sr: Int, bits: Int) {
        out.ascii("fmt "); out.le32(16)
        out.le16(tag); out.le16(ch); out.le32(sr.toLong())
        out.le32((sr * ch * bits / 8).toLong()); out.le16(ch * bits / 8); out.le16(bits)
    }

    private fun wav(tag: Int, ch: Int, sr: Int, bits: Int, dataBytes: Long, extraChunkBeforeData: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        out.ascii("RIFF"); out.le32(36 + dataBytes); out.ascii("WAVE")
        wavFmt(out, tag, ch, sr, bits)
        if (extraChunkBeforeData) { out.ascii("LIST"); out.le32(5); out.write(ByteArray(5)); out.write(0) } // odd size + pad
        out.ascii("data"); out.le32(dataBytes)
        return out.toByteArray()
    }

    private fun aiff(sr: Int, ch: Int, bits: Int, frames: Long, extended: ByteArray, nameChunk: Boolean = false): ByteArray {
        val out = ByteArrayOutputStream()
        out.ascii("FORM"); out.be32(100); out.ascii("AIFF")
        if (nameChunk) { out.ascii("NAME"); out.be32(3); out.write(ByteArray(3)); out.write(0) }
        out.ascii("COMM"); out.be32(18)
        out.be16(ch); out.be32(frames); out.be16(bits); out.write(extended)
        return out.toByteArray()
    }

    private val ext44100 = byteArrayOf(0x40, 0x0E, 0xAC.toByte(), 0x44, 0, 0, 0, 0, 0, 0)
    private val ext96000 = byteArrayOf(0x40, 0x0F, 0xBB.toByte(), 0x80.toByte(), 0, 0, 0, 0, 0, 0)

    // ---- FLAC ----
    @Test fun flacHiRes() {
        val info = FlacStreamInfoParser.parse(ByteArrayInputStream(flac(96_000, 2, 24, 96_000L * 10)))
        assertNotNull(info)
        assertEquals(96_000, info!!.sampleRateHz)
        assertEquals(2, info.channels)
        assertEquals(24, info.bitDepth)
        assertEquals(10_000L, info.durationMs)
    }

    @Test fun flacCdQuality() {
        val info = FlacStreamInfoParser.parse(ByteArrayInputStream(flac(44_100, 2, 16, 44_100L * 3)))!!
        assertEquals(44_100, info.sampleRateHz)
        assertEquals(16, info.bitDepth)
    }

    @Test fun flacHighRateMonoDeepTotal() {
        // 192 kHz, 1 channel, 32-bit, total samples above 2^32 to exercise the 36-bit field
        val total = 5_000_000_000L
        val info = FlacStreamInfoParser.parse(ByteArrayInputStream(flac(192_000, 1, 32, total)))!!
        assertEquals(192_000, info.sampleRateHz)
        assertEquals(1, info.channels)
        assertEquals(32, info.bitDepth)
        assertEquals(total, info.totalFrames)
    }

    @Test fun flacBehindId3Tag() {
        val info = FlacStreamInfoParser.parse(ByteArrayInputStream(flac(48_000, 2, 24, 48_000, id3Bytes = 200)))
        assertEquals(48_000, info?.sampleRateHz)
        assertEquals(24, info?.bitDepth)
    }

    @Test fun flacRejectsGarbageAndTruncation() {
        assertNull(FlacStreamInfoParser.parse(ByteArrayInputStream(ByteArray(64))))
        assertNull(FlacStreamInfoParser.parse(ByteArrayInputStream(flac(44_100, 2, 16, 1000).copyOf(20))))
        assertNull(FlacStreamInfoParser.parse(ByteArrayInputStream(ByteArray(0))))
    }

    // ---- WAV ----
    @Test fun wavPcm16() {
        val info = WavHeaderParser.parse(ByteArrayInputStream(wav(1, 2, 44_100, 16, 44_100L * 4 * 3)))!!
        assertEquals(44_100, info.sampleRateHz)
        assertEquals(16, info.bitDepth)
        assertFalse(info.isFloat)
        assertEquals(3_000L, info.durationMs)
    }

    @Test fun wavSkipsOddSizedChunkBeforeData() {
        val info = WavHeaderParser.parse(ByteArrayInputStream(wav(1, 2, 96_000, 24, 96_000L * 6, extraChunkBeforeData = true)))!!
        assertEquals(96_000, info.sampleRateHz)
        assertEquals(24, info.bitDepth)
    }

    @Test fun wavFloat32() {
        val info = WavHeaderParser.parse(ByteArrayInputStream(wav(3, 2, 48_000, 32, 48_000L * 8)))!!
        assertTrue(info.isFloat)
        assertEquals(32, info.bitDepth)
    }

    @Test fun wavExtensible24In32() {
        val out = ByteArrayOutputStream()
        out.ascii("RIFF"); out.le32(100); out.ascii("WAVE")
        out.ascii("fmt "); out.le32(40)
        out.le16(0xFFFE); out.le16(2); out.le32(96_000); out.le32(96_000L * 8); out.le16(8); out.le16(32)
        out.le16(22); out.le16(24); out.le32(3)                    // cbSize, validBits, channelMask
        out.le16(1); out.write(ByteArray(14))                      // sub-format GUID (PCM)
        out.ascii("data"); out.le32(96_000L * 8)
        val info = WavHeaderParser.parse(ByteArrayInputStream(out.toByteArray()))!!
        assertEquals(24, info.bitDepth)
        assertFalse(info.isFloat)
    }

    @Test fun wavRejectsCompressedAndGarbage() {
        assertNull(WavHeaderParser.parse(ByteArrayInputStream(wav(2, 2, 44_100, 4, 1000)))) // ADPCM
        assertNull(WavHeaderParser.parse(ByteArrayInputStream(ByteArray(40))))
    }

    // ---- AIFF ----
    @Test fun aiff44100() {
        val info = AiffHeaderParser.parse(ByteArrayInputStream(aiff(44_100, 2, 16, 441_000, ext44100)))!!
        assertEquals(44_100, info.sampleRateHz)
        assertEquals(16, info.bitDepth)
        assertEquals(10_000L, info.durationMs)
    }

    @Test fun aiff96000With24BitAfterOddChunk() {
        val info = AiffHeaderParser.parse(ByteArrayInputStream(aiff(96_000, 2, 24, 96_000, ext96000, nameChunk = true)))!!
        assertEquals(96_000, info.sampleRateHz)
        assertEquals(24, info.bitDepth)
    }

    @Test fun aiffRejectsGarbage() {
        assertNull(AiffHeaderParser.parse(ByteArrayInputStream(ByteArray(40))))
    }
}
