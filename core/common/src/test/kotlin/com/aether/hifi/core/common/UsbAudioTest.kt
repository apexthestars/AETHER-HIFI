package com.aether.hifi.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UsbAudioTest {
    private fun b(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }
    private fun cat(vararg parts: ByteArray) = parts.reduce { a, c -> a + c }
    private fun u24(hz: Int) = intArrayOf(hz and 0xFF, (hz shr 8) and 0xFF, (hz shr 16) and 0xFF)

    private val config = b(9, 2, 0, 0, 2, 1, 0, 0x80, 50)
    private fun iface(n: Int, alt: Int, eps: Int, sub: Int, proto: Int = 0) = b(9, 4, n, alt, eps, 1, sub, proto, 0)

    /** A UAC 1.0 DAC: stereo, 16-bit and 24-bit alternate settings, 44.1 / 48 / 96 kHz, adaptive endpoint. */
    private fun uac1Dac(): ByteArray {
        val header = b(9, 0x24, 0x01, 0x00, 0x01, 0x28, 0x00, 1, 1)
        fun asGeneral(link: Int) = b(7, 0x24, 0x01, link, 1, 0x01, 0x00)
        fun format(bits: Int, slot: Int, vararg rates: Int): ByteArray {
            val head = intArrayOf(8 + 3 * rates.size, 0x24, 0x02, 1, 2, slot, bits, rates.size)
            return b(*head, *rates.flatMap { u24(it).toList() }.toIntArray())
        }
        val ep = b(9, 5, 0x01, 0x09, 0x84, 0x01, 1, 0, 0) // OUT 0x01, isochronous adaptive, 388 bytes
        return cat(
            config, iface(0, 0, 0, 1), header,
            iface(1, 0, 0, 2),
            iface(1, 1, 1, 2), asGeneral(1), format(16, 2, 44_100, 48_000), ep,
            iface(1, 2, 1, 2), asGeneral(1), format(24, 3, 44_100, 48_000, 96_000), ep,
        )
    }

    @Test fun uac1StreamsAreParsedFromTheDescriptor() {
        val d = UsbAudioDescriptorParser.parse(uac1Dac())
        assertEquals(1, d.uacVersion)
        assertEquals(0, d.audioControlInterface)
        assertEquals(2, d.streams.size)
        val s24 = d.streams[1]
        assertTrue(s24.isPlayback)
        assertEquals(24, s24.bitResolution)
        assertEquals(3, s24.subslotBytes)
        assertEquals(2, s24.channels)
        assertEquals(true, s24.isPcm)
        assertEquals(UsbSyncType.Adaptive, s24.syncType)
        assertEquals(0x0184 and 0x7FF, s24.maxPacketBytes)
        assertEquals(96_000, d.maxPlaybackRateHz)
        assertEquals(24, d.maxPlaybackBitResolution)
        assertNull(s24.clockSourceId)
        assertEquals("44.1, 48, 96 kHz", formatRateRanges(s24.rates))
    }

    @Test fun uac1ContinuousRangeIsReportedAsRange() {
        val header = b(9, 0x24, 0x01, 0x00, 0x01, 0x28, 0x00, 1, 1)
        val format = b(14, 0x24, 0x02, 1, 2, 3, 24, 0, *u24(8_000), *u24(96_000))
        val raw = cat(
            config, iface(0, 0, 0, 1), header,
            iface(1, 1, 1, 2), b(7, 0x24, 0x01, 1, 1, 1, 0), format, b(9, 5, 0x01, 0x05, 0x84, 0x01, 1, 0, 0),
        )
        val s = UsbAudioDescriptorParser.parse(raw).streams.single()
        assertEquals(listOf(UsbRateRange(8_000, 96_000)), s.rates)
        assertEquals("8 to 96 kHz", formatRateRanges(s.rates))
    }

    /** UAC 2.0: rates are NOT in the descriptor; the parser must hand back the clock to query. */
    @Test fun uac2StreamPointsToItsClockSource() {
        val header = b(9, 0x24, 0x01, 0x00, 0x02, 0x08, 0x00, 0x00, 0)
        val inTerm = b(17, 0x24, 0x02, 7, 0x01, 0x01, 0, 9, 2, 0, 0, 0, 0, 0, 0, 0, 0) // terminal 7, clock 9
        val clock = b(8, 0x24, 0x0A, 9, 0x01, 0x07, 0, 0)
        val asGeneral = b(16, 0x24, 0x01, 7, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0)
        val format = b(6, 0x24, 0x02, 1, 4, 32)
        val ep = b(7, 5, 0x01, 0x05, 0x00, 0x02, 1)
        val fb = b(7, 5, 0x81, 0x11, 0x04, 0x00, 4) // feedback IN endpoint
        val raw = cat(
            config, iface(0, 0, 0, 1, 0x20), header, inTerm, clock,
            iface(1, 0, 0, 2, 0x20), iface(1, 1, 2, 2, 0x20), asGeneral, format, ep, fb,
        )
        val d = UsbAudioDescriptorParser.parse(raw)
        assertEquals(2, d.uacVersion)
        val s = d.streams.single()
        assertEquals(32, s.bitResolution)
        assertEquals(4, s.subslotBytes)
        assertEquals(2, s.channels)
        assertEquals(true, s.isPcm)
        assertEquals(9, s.clockSourceId)
        assertEquals(UsbSyncType.Asynchronous, s.syncType)
        assertTrue(s.hasFeedbackEndpoint)
        assertEquals(0x81, s.feedbackEndpoint)
        assertEquals(4, s.feedbackMaxPacketBytes)
        assertEquals(3, s.feedbackExponent) // bInterval 4 = every 2^3 microframes
        assertTrue(s.rates.isEmpty())
        assertNull(d.maxPlaybackRateHz)
    }

    @Test fun uac2RateRangeAnswerIsParsed() {
        fun le32(v: Int) = intArrayOf(v and 0xFF, (v shr 8) and 0xFF, (v shr 16) and 0xFF, (v shr 24) and 0xFF)
        val answer = b(3, 0, *le32(44_100), *le32(44_100), *le32(0), *le32(48_000), *le32(48_000), *le32(0), *le32(88_200), *le32(192_000), *le32(0))
        val r = UsbAudioDescriptorParser.parseUac2RateRanges(answer)
        assertEquals(listOf(UsbRateRange(44_100, 44_100), UsbRateRange(48_000, 48_000), UsbRateRange(88_200, 192_000)), r)
        assertEquals("44.1, 48 kHz; 88.2 to 192 kHz", formatRateRanges(r))
    }

    @Test fun truncatedOrGarbageInputNeverThrows() {
        val full = uac1Dac()
        for (cut in 0..full.size) UsbAudioDescriptorParser.parse(full.copyOf(cut))
        assertTrue(UsbAudioDescriptorParser.parse(ByteArray(0)).streams.isEmpty())
        assertTrue(UsbAudioDescriptorParser.parse(b(0, 0, 0, 0)).streams.isEmpty())
        assertTrue(UsbAudioDescriptorParser.parseUac2RateRanges(b(5)).isEmpty())
        assertTrue(UsbAudioDescriptorParser.parseUac2RateRanges(b(9, 0, 1, 2, 3)).isEmpty())
    }

    @Test fun captureEndpointIsNotPlayback() {
        val header = b(9, 0x24, 0x01, 0x00, 0x01, 0x28, 0x00, 1, 1)
        val raw = cat(
            config, iface(0, 0, 0, 1), header,
            iface(1, 1, 1, 2), b(7, 0x24, 0x01, 1, 1, 1, 0), b(11, 0x24, 0x02, 1, 1, 2, 16, 1, *u24(48_000)),
            b(9, 5, 0x81, 0x05, 0x64, 0x00, 1, 0, 0),
        )
        val d = UsbAudioDescriptorParser.parse(raw)
        assertEquals(1, d.streams.size)
        assertFalse(d.streams[0].isPlayback)
        assertTrue(d.playbackStreams.isEmpty())
    }

    @Test fun bestPlaybackStreamPrefersDepthThenRate() {
        val d = UsbAudioDescriptorParser.parse(uac1Dac())
        val best = d.bestPlaybackStream
        assertEquals(24, best?.bitResolution)
        assertEquals(2, best?.alternateSetting)
        assertNull(UsbAudioDescriptor(null, null, emptyList()).bestPlaybackStream)
    }

    @Test fun toneFormatPrefers48kThen44k() {
        val d = UsbAudioDescriptorParser.parse(uac1Dac())
        val f = selectToneFormat(d)
        assertEquals(48_000, f?.rateHz)
        assertEquals(16, f?.stream?.bitResolution)
        assertEquals(true, f?.rateListed)
        assertEquals(1, f?.stream?.intervalExponent)
    }

    @Test fun toneFormatNeedsA16BitStereoStream() {
        val only24 = UsbAudioDescriptor(1, 0, UsbAudioDescriptorParser.parse(uac1Dac()).streams.filter { it.bitResolution == 24 })
        assertNull(selectToneFormat(only24))
    }

    @Test fun toneFormatFallsBackToUnlistedRateWhenRatesUnreadable() {
        val s = UsbAudioDescriptorParser.parse(uac1Dac()).streams[0].copy(rates = emptyList())
        val f = selectToneFormat(UsbAudioDescriptor(2, 0, listOf(s)))
        assertEquals(48_000, f?.rateHz)
        assertEquals(false, f?.rateListed)
    }

    @Test fun toneFormatSkipsRatesTheDacDoesNotList() {
        val s = UsbAudioDescriptorParser.parse(uac1Dac()).streams[0].copy(rates = listOf(UsbRateRange(44_100, 44_100), UsbRateRange(96_000, 96_000)))
        val f = selectToneFormat(UsbAudioDescriptor(1, 0, listOf(s)))
        assertEquals(44_100, f?.rateHz)
    }

    /** UAC 1.0 asynchronous DAC: the feedback endpoint is named by the data endpoint's bSynchAddress. */
    @Test fun uac1AsyncStreamFindsItsSyncEndpoint() {
        val header = b(9, 0x24, 0x01, 0x00, 0x01, 0x28, 0x00, 1, 1)
        val format = b(14, 0x24, 0x02, 1, 2, 3, 24, 2, *u24(44_100), *u24(96_000))
        val dataEp = b(9, 5, 0x01, 0x05, 0x40, 0x02, 1, 0, 0x81)  // OUT, isochronous async, bSynchAddress 0x81
        val syncEp = b(9, 5, 0x81, 0x01, 0x03, 0x00, 1, 2, 0)      // IN, 3 bytes, bRefresh 2
        val raw = cat(config, iface(0, 0, 0, 1), header, iface(1, 1, 2, 2), b(7, 0x24, 0x01, 1, 1, 1, 0), format, dataEp, syncEp)
        val s = UsbAudioDescriptorParser.parse(raw).streams.single()
        assertEquals(UsbSyncType.Asynchronous, s.syncType)
        assertEquals(0x01, s.endpointAddress)
        assertEquals(0x81, s.feedbackEndpoint)
        assertEquals(3, s.feedbackMaxPacketBytes)
        assertEquals(2, s.feedbackExponent)
    }

    @Test fun adaptiveStreamIgnoresAnyFeedbackEndpoint() {
        val header = b(9, 0x24, 0x01, 0x00, 0x01, 0x28, 0x00, 1, 1)
        val format = b(11, 0x24, 0x02, 1, 2, 3, 24, 1, *u24(48_000))
        val dataEp = b(9, 5, 0x01, 0x09, 0x40, 0x02, 1, 0, 0x81)  // adaptive
        val syncEp = b(9, 5, 0x81, 0x01, 0x03, 0x00, 1, 2, 0)
        val raw = cat(config, iface(0, 0, 0, 1), header, iface(1, 1, 2, 2), b(7, 0x24, 0x01, 1, 1, 1, 0), format, dataEp, syncEp)
        assertNull(UsbAudioDescriptorParser.parse(raw).streams.single().feedbackEndpoint)
    }

    @Test fun playbackFormatIsTheTightestFitAndNeverConverts() {
        val d = UsbAudioDescriptorParser.parse(uac1Dac())
        fun ok(rate: Int, bits: Int, ch: Int = 2) = selectPlaybackFormat(d, rate, bits, ch) as? FormatDecision.Ok
        assertEquals(16, ok(44_100, 16)?.stream?.bitResolution)
        assertEquals(24, ok(96_000, 24)?.stream?.bitResolution)
        // A 16-bit file at 96 kHz fits the 24-bit setting with zero padding: lossless.
        assertEquals(24, ok(96_000, 16)?.stream?.bitResolution)
        fun refused(rate: Int, bits: Int, ch: Int = 2) = (selectPlaybackFormat(d, rate, bits, ch) as? FormatDecision.Refused)?.reason
        assertTrue(refused(192_000, 24)!!.contains("192 kHz"))
        assertTrue(refused(44_100, 32)!!.contains("at most 24-bit"))
        assertTrue(refused(44_100, 16, ch = 1)!!.contains("channel"))
    }

    @Test fun playbackFormatTriesUnlistedRateOnlyWhenTheListIsUnreadable() {
        val s = UsbAudioDescriptorParser.parse(uac1Dac()).streams[1].copy(rates = emptyList())
        val r = selectPlaybackFormat(UsbAudioDescriptor(2, 0, listOf(s)), 192_000, 24, 2) as FormatDecision.Ok
        assertEquals(false, r.rateListed)
    }

    private val goodStats = mapOf(
        "md5" to "match", "chunks_compared" to "100", "chunks_matched" to "100", "chunk_frames" to "4096",
        "underrun_frames" to "0", "packet_errors" to "0", "submit_failures" to "0", "device_gone" to "0",
    )
    private val ctx = DirectPlaybackContext(fileBits = 24, slotBits = 24, slotBytes = 3, rateHz = 96_000, dacConfirmedRate = true, feedbackUsed = false)

    @Test fun verdictIsVerifiedOnlyWhenEverythingIsProven() {
        val v = evaluateBitPerfect(goodStats, ctx)
        assertEquals(VerdictLevel.Verified, v.level)
        assertTrue(v.checks.none { it.result == CheckResult.Fail })
    }

    @Test fun verdictFailsOnAnyMismatchOrGap() {
        assertEquals(VerdictLevel.Failed, evaluateBitPerfect(goodStats + ("md5" to "mismatch"), ctx).level)
        assertEquals(VerdictLevel.Failed, evaluateBitPerfect(goodStats + ("chunks_matched" to "99") + ("first_mismatch" to "42"), ctx).level)
        assertEquals(VerdictLevel.Failed, evaluateBitPerfect(goodStats + ("underrun_frames" to "128"), ctx).level)
        assertEquals(VerdictLevel.Failed, evaluateBitPerfect(goodStats + ("packet_errors" to "1"), ctx).level)
        assertEquals(VerdictLevel.Failed, evaluateBitPerfect(goodStats, ctx.copy(dacConfirmedRate = false)).level)
        val firstDiff = evaluateBitPerfect(goodStats + ("chunks_matched" to "99") + ("first_mismatch" to "42"), ctx)
        assertTrue(firstDiff.checks.any { it.detail.contains("block 42") })
    }

    @Test fun verdictIsPartialWhenStoppedEarlyOrUnprovable() {
        assertEquals(VerdictLevel.Partial, evaluateBitPerfect(goodStats + ("md5" to "pending"), ctx).level)
        assertEquals(VerdictLevel.Partial, evaluateBitPerfect(goodStats + ("md5" to "not_stored"), ctx).level)
        assertEquals(VerdictLevel.Partial, evaluateBitPerfect(goodStats + ("chunks_compared" to "0") + ("chunks_matched" to "0"), ctx).level)
        // An unconfirmed DAC rate is reported but does not by itself fail a verified stream.
        val unconfirmed = evaluateBitPerfect(goodStats, ctx.copy(dacConfirmedRate = null))
        assertEquals(VerdictLevel.Verified, unconfirmed.level)
        assertTrue(unconfirmed.checks.any { it.title == "DAC clock" && it.result == CheckResult.NotChecked })
    }

    private fun uac1Async(withSync: Boolean): ByteArray {
        val header = b(9, 0x24, 0x01, 0x00, 0x01, 0x28, 0x00, 1, 1)
        val format = b(14, 0x24, 0x02, 1, 2, 3, 24, 2, *u24(44_100), *u24(96_000))
        val dataEp = b(9, 5, 0x01, 0x05, 0x40, 0x02, 1, 0, if (withSync) 0x81 else 0)
        val syncEp = b(9, 5, 0x81, 0x01, 0x03, 0x00, 1, 2, 0)
        return cat(config, iface(0, 0, 0, 1), header, iface(1, 1, if (withSync) 2 else 1, 2), b(7, 0x24, 0x01, 1, 1, 1, 0), format, dataEp, if (withSync) syncEp else ByteArray(0))
    }

    @Test fun endpointsAreListedWithTheirFields() {
        val s = UsbAudioDescriptorParser.parse(uac1Async(withSync = true)).streams.single()
        assertEquals(2, s.endpoints.size)
        val data = s.endpoints[0]
        assertEquals(0x01, data.address)
        assertEquals(576, data.maxPacketBytes)
        assertEquals(0x81, data.synchAddress)
        assertTrue(data.describe().contains("OUT") && data.describe().contains("async") && data.describe().contains("bSynchAddress 0x81"))
        assertTrue(s.endpoints[1].isIn)
        assertEquals(2, s.endpoints[1].refresh)
    }

    @Test fun feedbackStatusSaysWhatWasFound() {
        val found = UsbAudioDescriptorParser.parse(uac1Async(withSync = true)).streams.single()
        assertTrue(found.feedbackStatus().startsWith("Found: endpoint 0x81"))
        // An asynchronous DAC with no feedback endpoint is reported as such, not hidden.
        val missing = UsbAudioDescriptorParser.parse(uac1Async(withSync = false)).streams.single()
        assertEquals(UsbSyncType.Asynchronous, missing.syncType)
        assertNull(missing.feedbackEndpoint)
        assertTrue(missing.feedbackStatus().startsWith("Not found"))
        assertTrue(missing.feedbackStatus().contains("drift"))
        val adaptive = UsbAudioDescriptorParser.parse(uac1Dac()).streams[0]
        assertTrue(adaptive.feedbackStatus().startsWith("Not needed"))
    }

    @Test fun errnoNamesAreReadable() {
        assertEquals("EPROTO (71)", usbErrnoName(-71))
        assertEquals("ENODEV (19)", usbErrnoName(19))
        assertEquals("ESHUTDOWN (108)", usbErrnoName(-108))
        assertEquals("error 999", usbErrnoName(999))
        assertEquals("EPROTO (71) ×12, EOVERFLOW (75) ×3", describeStatusHistogram("-71x12,-75x3"))
        assertNull(describeStatusHistogram("none"))
        assertNull(describeStatusHistogram(null))
    }

    @Test fun interruptionTellsRealRemovalFromOtherCauses() {
        fun why(kind: String, code: Int, source: String = "reap") =
            describeInterruption(mapOf("disconnect" to kind, "disconnect_code" to "$code", "disconnect_source" to source, "disconnect_ms" to "149200"))
        assertNull(describeInterruption(mapOf("disconnect" to "none")))
        assertNull(describeInterruption(emptyMap()))
        val removed = why("kernel_removed", 19)!!
        assertTrue(removed.contains("ENODEV (19)") && removed.contains("real disconnect") && removed.contains("149.2 s"))
        val shutdown = why("shutdown_attached", 108, "urb_status")!!
        assertTrue(shutdown.contains("ESHUTDOWN (108)") && shutdown.contains("still lists the DAC as attached") && !shutdown.contains("real disconnect"))
        assertTrue(why("descriptor_closed", 9, "poll_nval")!!.contains("app-side"))
        assertTrue(why("other", 71, "submit")!!.contains("EPROTO (71)"))
    }

    @Test fun anInterruptionIsLabelledInterruptedAndNamesTheFailedCheck() {
        val gone = mapOf("disconnect" to "kernel_removed", "disconnect_code" to "19", "disconnect_source" to "reap", "disconnect_ms" to "149200", "device_gone" to "1")
        val end = SessionEnd.Interrupted(describeInterruption(gone)!!)
        val v = evaluateBitPerfect(goodStats + gone, ctx, end)
        assertEquals(VerdictLevel.Interrupted, v.level)
        assertEquals("Interrupted", v.headline)
        // The bytes that were sent before the interruption still count as matching.
        assertEquals(CheckResult.Pass, v.checks.first { it.title == "Bytes sent match the decode" }.result)
        val transfer = v.checks.first { it.title == "No gaps or transfer errors" }
        assertEquals(CheckResult.Fail, transfer.result)
        assertTrue(transfer.detail.contains("ENODEV (19)"))
        // The log line carries the same headline and the failed check.
        assertTrue(v.logLine().startsWith("Interrupted | failed: No gaps or transfer errors"))
        // An interruption together with a real mismatch is a failure, not just an interruption.
        assertEquals(VerdictLevel.Failed, evaluateBitPerfect(goodStats + gone + ("chunks_matched" to "90"), ctx, end).level)
    }

    @Test fun logLineMatchesTheCardHeadline() {
        val verified = evaluateBitPerfect(goodStats, ctx)
        assertTrue(verified.logLine().startsWith(verified.headline))
        val partial = evaluateBitPerfect(goodStats + ("md5" to "pending"), ctx)
        assertTrue(partial.logLine().startsWith("Bit-perfect so far, not fully verified"))
        assertTrue(partial.logLine().contains("not checked: Decode matches the file"))
        assertTrue(evaluateBitPerfect(goodStats + ("underrun_frames" to "9"), ctx).logLine().contains("failed: No gaps or transfer errors"))
    }

    @Test fun anEarlierFullCheckLetsAStoppedPlaybackReachVerified() {
        val stopped = goodStats + ("md5" to "pending") + ("ref_md5" to "match") + ("ref_chunks_compared" to "120") + ("ref_chunks_matched" to "120")
        val v = evaluateBitPerfect(stopped, ctx)
        assertEquals(VerdictLevel.Verified, v.level)
        assertTrue(v.checks.first { it.title == "Decode matches the file" }.detail.contains("earlier full check"))
        // The same without an earlier check stays partial.
        assertEquals(VerdictLevel.Partial, evaluateBitPerfect(goodStats + ("md5" to "pending") + ("ref_md5" to "none"), ctx).level)
        // A decode that differs from the checked one is a failure and names the block.
        val differs = goodStats + ("md5" to "pending") + ("ref_md5" to "match") + ("ref_chunks_compared" to "120") + ("ref_chunks_matched" to "119") + ("ref_first_mismatch" to "7")
        val bad = evaluateBitPerfect(differs, ctx)
        assertEquals(VerdictLevel.Failed, bad.level)
        assertTrue(bad.checks.first { it.title == "Decode matches the file" }.detail.contains("block 7"))
    }

    private fun uac1WithVolume(controls: IntArray): ByteArray {
        val header = b(9, 0x24, 0x01, 0x00, 0x01, 0x28, 0x00, 1, 1)
        val inTerm = b(12, 0x24, 0x02, 1, 0x01, 0x01, 0, 2, 3, 0, 0, 0)
        val fu = b(10, 0x24, 0x06, 2, 1, 1, *controls, 0)
        val format = b(11, 0x24, 0x02, 1, 2, 3, 24, 1, *u24(96_000))
        return cat(config, iface(0, 0, 0, 1), header, inTerm, fu, iface(1, 1, 1, 2), b(7, 0x24, 0x01, 1, 1, 1, 0), format, b(9, 5, 0x01, 0x09, 0x40, 0x02, 1, 0, 0))
    }

    @Test fun featureUnitGivesTheDacsVolumeAndMute() {
        val d = UsbAudioDescriptorParser.parse(uac1WithVolume(intArrayOf(0x03, 0x00, 0x00)))
        assertEquals(1, d.featureUnits.size)
        val v = d.volumeControlFor(d.streams.single())!!
        assertEquals(2, v.unitId)
        assertEquals(listOf(0), v.volumeChannels)
        assertEquals(listOf(0), v.muteChannels)
        assertTrue(v.volumeWritable)
        // Without a master control, the left and right channels are used one by one.
        val perChannel = UsbAudioDescriptorParser.parse(uac1WithVolume(intArrayOf(0x00, 0x02, 0x02)))
        val pv = perChannel.volumeControlFor(perChannel.streams.single())!!
        assertEquals(listOf(1, 2), pv.volumeChannels)
        assertTrue(pv.muteChannels.isEmpty())
        // A Feature Unit without volume or mute is not offered, and a DAC without one has none.
        val none = UsbAudioDescriptorParser.parse(uac1WithVolume(intArrayOf(0x00, 0x00, 0x00)))
        assertNull(none.volumeControlFor(none.streams.single()))
        val plain = UsbAudioDescriptorParser.parse(uac1Dac())
        assertNull(plain.volumeControlFor(plain.streams[0]))
    }

    @Test fun uac2FeatureUnitTellsReadOnlyFromWritable() {
        fun build(word: Int): ByteArray {
            val header = b(9, 0x24, 0x01, 0x00, 0x02, 0x08, 0x00, 0x00, 0)
            val inTerm = b(17, 0x24, 0x02, 7, 0x01, 0x01, 0, 9, 2, 0, 0, 0, 0, 0, 0, 0, 0)
            val clock = b(8, 0x24, 0x0A, 9, 0x01, 0x07, 0, 0)
            val fu = b(18, 0x24, 0x06, 3, 7, word and 0xFF, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
            val asGeneral = b(16, 0x24, 0x01, 7, 0, 1, 1, 0, 0, 0, 2, 3, 0, 0, 0, 0)
            val format = b(6, 0x24, 0x02, 1, 4, 32)
            return cat(config, iface(0, 0, 0, 1, 0x20), header, inTerm, clock, fu, iface(1, 1, 2, 2, 0x20), asGeneral, format, b(7, 5, 0x01, 0x05, 0x00, 0x02, 1))
        }
        val rw = UsbAudioDescriptorParser.parse(build(0x0F))
        val v = rw.volumeControlFor(rw.streams.single())!!
        assertEquals(2, v.uacVersion)
        assertTrue(v.volumeWritable)
        assertEquals(listOf(0), v.muteChannels)
        val ro = UsbAudioDescriptorParser.parse(build(0x05))
        assertEquals(false, ro.volumeControlFor(ro.streams.single())!!.volumeWritable)
    }

    @Test fun volumeRangesAndFormatting() {
        // 1 sub-range: -32 dB to 0 dB in 1 dB steps.
        val range = parseUac2VolumeRange(b(1, 0, 0x00, 0xE0, 0x00, 0x00, 0x00, 0x01))!!
        assertEquals(-8192, range.min); assertEquals(0, range.max); assertEquals(256, range.step)
        assertEquals(-5120, range.snap(-5000))
        assertEquals(0, range.snap(900)); assertEquals(-8192, range.snap(-20000))
        assertNull(parseUac2VolumeRange(b(0, 0, 0, 0, 0, 0, 0, 0)))
        assertNull(parseUac2VolumeRange(b(1, 0, 1)))
        assertEquals("-32.0 dB", formatVolumeDb(-8192))
        assertEquals("-inf dB", formatVolumeDb(-32768))
        assertEquals(-8192, decodeSigned16(0x00.toByte(), 0xE0.toByte()))
        assertEquals(listOf(0x00.toByte(), 0xE0.toByte()), encodeSigned16(-8192).toList())
    }

    @Test fun transitionsAreGaplessOnlyWhenTheOpenSettingFits() {
        val d = UsbAudioDescriptorParser.parse(uac1Dac())   // 16-bit 44.1/48 kHz and 24-bit 44.1/48/96 kHz
        fun plan(rate: Int, bits: Int) = planTransition(96_000, 2, 24, TrackHeader(rate, 2, bits, 1_000_000), d)
        assertTrue(plan(96_000, 24) is Transition.Gapless)
        assertTrue(plan(96_000, 16) is Transition.Gapless)           // a shallower file fits the 24-bit slot
        val reconf = plan(44_100, 16)
        assertTrue(reconf is Transition.Reconfigure)
        assertTrue((reconf as Transition.Reconfigure).why.contains("short gap"))
        assertTrue(plan(192_000, 24) is Transition.Refused)
        assertTrue(planTransition(96_000, 2, 24, TrackHeader(96_000, 1, 16, 10), d) is Transition.Refused)
    }

    @Test fun verifiedHeadlineAdmitsAnUnconfirmedClock() {
        assertEquals("Bit-perfect to the USB port (verified)", evaluateBitPerfect(goodStats, ctx).headline)
        val unconfirmed = evaluateBitPerfect(goodStats, ctx.copy(dacConfirmedRate = null))
        assertEquals("Bit-perfect to the USB port (verified; DAC clock not confirmed)", unconfirmed.headline)
        assertEquals(VerdictLevel.Verified, unconfirmed.level)
    }

    @Test fun fadesAreDeclaredAndASeekedFileNeedsAnEarlierCheck() {
        val faded = evaluateBitPerfect(goodStats + ("ramp_frames" to "9600"), ctx)   // 100 ms at 96 kHz
        val fade = faded.checks.first { it.title.startsWith("Fades") }
        assertEquals(CheckResult.ByDesign, fade.result)
        assertTrue(fade.detail.contains("100 ms"))
        assertTrue(evaluateBitPerfect(goodStats, ctx).checks.none { it.title.startsWith("Fades") })
        val seeked = evaluateBitPerfect(goodStats + ("md5" to "skipped"), ctx)
        assertEquals(VerdictLevel.Partial, seeked.level)
        assertTrue(seeked.checks.first { it.title == "Decode matches the file" }.detail.contains("seek"))
        // With an earlier full check the same seeked playback is verified.
        val withRef = goodStats + ("md5" to "skipped") + ("ref_md5" to "match") + ("ref_chunks_compared" to "50") + ("ref_chunks_matched" to "50")
        assertEquals(VerdictLevel.Verified, evaluateBitPerfect(withRef, ctx).level)
    }

    private val hundredDb = UsbVolumeRange(min = -25_600, max = 0, step = 256)  // -100 dB to 0 dB in 1 dB steps

    @Test fun aSessionNeverStartsAtTheMaximum() {
        // Nothing saved: well below the maximum.
        val fresh = planStartVolume(hundredDb, saved = null)
        assertEquals(-11_520, fresh.raw)                       // -45 dB
        assertTrue(fresh.reason.contains("starts low"))
        assertTrue(fresh.raw < hundredDb.max)
        // Whatever was saved, the start never exceeds the ceiling (-30 dB here) and is never the maximum.
        for (saved in listOf(0, -1, -3_000, -7_679, -7_680, -7_681, -20_000, -25_600, -32_768)) {
            val p = planStartVolume(hundredDb, saved)
            assertTrue("saved $saved gave ${p.raw}", p.raw <= -7_680)
            assertTrue(p.raw >= hundredDb.min)
        }
    }

    @Test fun aSavedLevelBelowTheCeilingIsRestoredAndOneAboveIsNot() {
        val low = planStartVolume(hundredDb, saved = -20_000)
        assertEquals(-19_968, low.raw)                          // snapped to the DAC's 1 dB steps
        assertTrue(low.reason.contains("restored"))
        val loud = planStartVolume(hundredDb, saved = -3_000)
        assertEquals(-7_680, loud.raw)
        assertTrue(loud.reason.contains("above the start limit") && loud.reason.contains("slider"))
        // A session that is only being re-opened for the next file keeps its own level.
        val kept = planStartVolume(hundredDb, saved = -20_000, keep = -3_000)
        assertEquals(-3_072, kept.raw)
        assertTrue(kept.reason.contains("continuing"))
    }

    @Test fun aShallowRangeIsFlaggedBecauseEvenItsLowestStepMayBeLoud() {
        val shallow = UsbVolumeRange(min = -2_560, max = 0, step = 256)  // only 10 dB of range
        val p = planStartVolume(shallow, saved = null)
        assertEquals(-2_560, p.raw)                             // as low as the DAC goes
        assertTrue(p.rangeTooShallow)
        assertEquals(false, planStartVolume(hundredDb, null).rangeTooShallow)
    }

    @Test fun aLevelIsOnlyConfirmedWhenEveryChannelReadsBack() {
        assertTrue(volumeConfirmed(listOf(-7_680, -7_680), -7_680, 256))
        assertTrue(volumeConfirmed(listOf(-7_500), -7_680, 256))            // within one step
        assertEquals(false, volumeConfirmed(listOf(-7_680, null), -7_680, 256))   // a channel that cannot be read
        assertEquals(false, volumeConfirmed(listOf(-3_000), -7_680, 256))   // the DAC did not take it
        assertEquals(false, volumeConfirmed(emptyList(), -7_680, 256))      // nothing read at all
    }

    @Test fun eachDacHasItsOwnKey() {
        assertEquals("31b2:0111", dacVolumeKey(0x31B2, 0x0111, null))
        assertEquals("31b2:0111", dacVolumeKey(0x31B2, 0x0111, "  "))
        assertEquals("31b2:0111:ABC123", dacVolumeKey(0x31B2, 0x0111, " ABC123 "))
        assertEquals(false, dacVolumeKey(0x31B2, 0x0111, "A") == dacVolumeKey(0x31B2, 0x0111, "B"))  // two identical dongles
        assertEquals(false, dacVolumeKey(0x31B2, 0x0111, null) == dacVolumeKey(0x31B2, 0x0311, null))
    }

    @Test fun aDacWithoutAUsableVolumeGetsAStrongWarning() {
        val settable = UsbAudioDescriptorParser.parse(uac1WithVolume(intArrayOf(0x03, 0x00, 0x00)))
        assertEquals(VolumeSafety.Settable, settable.volumeSafety(settable.streams.single()))
        assertNull(VolumeSafety.Settable.warning())
        val muteOnly = UsbAudioDescriptorParser.parse(uac1WithVolume(intArrayOf(0x01, 0x00, 0x00)))
        assertEquals(VolumeSafety.ReadOnly, muteOnly.volumeSafety(muteOnly.streams.single()))
        val none = UsbAudioDescriptorParser.parse(uac1Dac())
        assertEquals(VolumeSafety.None, none.volumeSafety(none.streams[0]))
        assertEquals(VolumeSafety.None, none.volumeSafety(null))
        assertTrue(VolumeSafety.None.warning()!!.contains("WARNING") && VolumeSafety.None.warning()!!.contains("full volume"))
        assertTrue(VolumeSafety.ReadOnly.warning()!!.contains("read-only"))
    }

    @Test fun streamLabelOmitsMissingValues() {
        val s = UsbAudioDescriptorParser.parse(uac1Dac()).streams[0]
        assertEquals("16-bit, 2-byte slots, Stereo", s.formatLabel())
        assertNull(formatRateRanges(emptyList()))
    }
}
