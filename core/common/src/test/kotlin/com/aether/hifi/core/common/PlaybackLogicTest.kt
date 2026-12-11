package com.aether.hifi.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class PlaybackLogicTest {

    private fun track(rate: Int? = 96_000, depth: Int? = 24, lossless: Boolean = true) = Track(
        id = 1, uri = "u", treeUri = "t", fileName = "f", title = "t", artist = null, album = null,
        albumArtist = null, genre = null, year = null, trackNumber = null, durationMs = null,
        codec = "FLAC", isLossless = lossless, sampleRateHz = rate, bitDepth = depth, channels = 2,
        bitrateKbps = null, sizeBytes = 0, formatSource = FormatSource.FileHeader,
        quality = classifyQuality(lossless, rate, depth),
    )

    private fun out(rate: Int = 96_000, depth: Int? = 24, float: Boolean = false) =
        OutputFormat(rate, 2, "PCM", depth, float, offload = false, decoderName = null)

    // ---- bit-perfect assessment ----
    @Test fun unknownWithoutSourceOrOutput() {
        assertEquals(BitPerfectStatus.Unknown, assessBitPerfect(null, out()).status)
        assertEquals(BitPerfectStatus.Unknown, assessBitPerfect(track(), null).status)
    }

    @Test fun neverVerifiedOnSharedMixerEvenWhenFormatsMatch() {
        val a = assessBitPerfect(track(), out())
        assertEquals(BitPerfectStatus.NotVerified, a.status)
        assertTrue(a.reason.contains("shared mixer"))
    }

    @Test fun rateMismatchIsResampling() {
        val a = assessBitPerfect(track(rate = 44_100, depth = 16), out(rate = 48_000, depth = 16))
        assertEquals(BitPerfectStatus.ResamplingDetected, a.status)
        assertTrue(a.reason.contains("44.1 kHz") && a.reason.contains("48 kHz"))
    }

    @Test fun deeperSourceReducedByDecoderIsFormatChange() {
        val a = assessBitPerfect(track(rate = 44_100, depth = 24), out(rate = 44_100, depth = 16))
        assertEquals(BitPerfectStatus.OutputFormatChanged, a.status)
    }

    @Test fun dspTakesPriorityOverFormatChecks() =
        assertEquals(BitPerfectStatus.DspActive, assessBitPerfect(track(), out(), dspActive = true).status)

    @Test fun floatOutputStaysNotVerifiedWithNote() {
        val a = assessBitPerfect(track(rate = 44_100, depth = 24), out(rate = 44_100, depth = 32, float = true))
        assertEquals(BitPerfectStatus.NotVerified, a.status)
        assertTrue(a.reason.contains("float"))
    }

    @Test fun lossySourceIsNoted() {
        val a = assessBitPerfect(track(rate = 44_100, depth = null, lossless = false), out(rate = 44_100, depth = 16))
        assertEquals(BitPerfectStatus.NotVerified, a.status)
        assertTrue(a.reason.contains("lossy"))
    }

    // ---- queue window ----
    @Test fun windowInMiddle() = assertEquals(QueueWindow(450, 751, 50), queueWindow(1000, 500))
    @Test fun windowAtStart() = assertEquals(QueueWindow(0, 251, 0), queueWindow(1000, 0))
    @Test fun windowAtEnd() = assertEquals(QueueWindow(949, 1000, 50), queueWindow(1000, 999))
    @Test fun windowShortList() = assertEquals(QueueWindow(0, 10, 3), queueWindow(10, 3))
    @Test fun windowRejectsBadIndex() {
        assertThrows(IllegalArgumentException::class.java) { queueWindow(0, 0) }
        assertThrows(IllegalArgumentException::class.java) { queueWindow(5, 5) }
    }

    // ---- backdrop tint ----
    private fun lightness(argb: Int): Float {
        val (_, _, l) = BackdropTint.rgbToHsl(argb and 0xFFFFFF)
        return l
    }

    @Test fun brightCoverIsDarkenedIntoRange() {
        val tint = BackdropTint.fromSwatch(0xFFE040)         // bright yellow
        assertTrue(lightness(tint) <= BackdropTint.MAX_LIGHTNESS + 0.01f)
        assertTrue(lightness(tint) >= BackdropTint.MIN_LIGHTNESS - 0.01f)
    }

    @Test fun nearBlackCoverIsLiftedIntoRange() {
        val tint = BackdropTint.fromSwatch(0x050505)
        assertTrue(lightness(tint) >= BackdropTint.MIN_LIGHTNESS - 0.01f)
    }

    @Test fun greyCoverStaysNeutral() {
        val tint = BackdropTint.fromSwatch(0x808080)
        val r = (tint shr 16) and 0xFF; val g = (tint shr 8) and 0xFF; val b = tint and 0xFF
        assertTrue(abs(r - g) <= 1 && abs(g - b) <= 1)
    }

    @Test fun hueIsPreserved() {
        val (h0, _, _) = BackdropTint.rgbToHsl(0x2060C0)     // blue
        val (h1, _, _) = BackdropTint.rgbToHsl(BackdropTint.fromSwatch(0x2060C0) and 0xFFFFFF)
        assertTrue(abs(h0 - h1) < 4f)
    }

    @Test fun resultIsOpaque() =
        assertEquals(0xFF, (BackdropTint.fromSwatch(0x336699) shr 24) and 0xFF)
}
