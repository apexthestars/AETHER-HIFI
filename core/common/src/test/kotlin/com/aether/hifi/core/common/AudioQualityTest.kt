package com.aether.hifi.core.common

import org.junit.Assert.assertEquals
import org.junit.Test

class AudioQualityTest {
    @Test fun cdQualityIsLossless() =
        assertEquals(AudioQuality.Lossless, classifyQuality(true, 44_100, 16))

    @Test fun fortyEightSixteenIsLossless() =
        assertEquals(AudioQuality.Lossless, classifyQuality(true, 48_000, 16))

    @Test fun higherRateIsHiRes() =
        assertEquals(AudioQuality.HiRes, classifyQuality(true, 96_000, 16))

    @Test fun deeperBitDepthIsHiRes() =
        assertEquals(AudioQuality.HiRes, classifyQuality(true, 44_100, 24))

    @Test fun unknownValuesNeverPromoteToHiRes() {
        assertEquals(AudioQuality.Lossless, classifyQuality(true, null, null))
        assertEquals(AudioQuality.Lossless, classifyQuality(true, 44_100, null))
    }

    @Test fun lossyIsAlwaysStandard() {
        assertEquals(AudioQuality.Standard, classifyQuality(false, 96_000, 24))
        assertEquals(AudioQuality.Standard, classifyQuality(false, 44_100, null))
    }
}
