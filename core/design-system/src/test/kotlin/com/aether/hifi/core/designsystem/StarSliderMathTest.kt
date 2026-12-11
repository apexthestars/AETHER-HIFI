package com.aether.hifi.core.designsystem

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

class StarSliderMathTest {
    private fun trail() = buildStarTrail(dustCount = 40, sparkleCount = 6, length = 76f, halfWidth = 11f, seed = 7)

    @Test fun fractionMapsTrackAndClamps() {
        assertEquals(0f, fractionAt(0f, 1000f, 20f), 0.0001f)
        assertEquals(0f, fractionAt(20f, 1000f, 20f), 0.0001f)
        assertEquals(0.5f, fractionAt(500f, 1000f, 20f), 0.0001f)
        assertEquals(1f, fractionAt(980f, 1000f, 20f), 0.0001f)
        assertEquals(1f, fractionAt(5000f, 1000f, 20f), 0.0001f)
    }

    @Test fun fractionOfTinyTrackIsZeroNotNaN() =
        assertEquals(0f, fractionAt(10f, 30f, 20f), 0f)

    @Test fun trailShrinksWithShortProgressAndVanishesAtTheStart() {
        assertEquals(0f, trailScale(thumbX = 20f, trackStart = 20f, fullLength = 76f), 0f)
        assertEquals(0.5f, trailScale(thumbX = 58f, trackStart = 20f, fullLength = 76f), 0.0001f)
        assertEquals(1f, trailScale(thumbX = 900f, trackStart = 20f, fullLength = 76f), 0f)
    }

    @Test fun layoutIsDeterministicAndHasTheRightCounts() {
        val a = trail()
        val b = trail()
        assertEquals(46, a.count)
        assertEquals(6, (0 until a.count).count { a.isSparkle(it) })
        assertArrayEquals(a.u, b.u, 0f)
        assertArrayEquals(a.v, b.v, 0f)
        assertArrayEquals(a.radius, b.radius, 0f)
    }

    @Test fun everyParticleIsFullyInsideTheTriangle() {
        val t = trail()
        val edge = sqrt(76f * 76f + 11f * 11f) / 76f
        for (i in 0 until t.count) {
            val hw = 11f * (1f - t.u[i])
            assertTrue("particle $i past the edge", (hw - abs(t.y(i))) / edge >= t.radius[i] - 1e-4f)
            assertTrue("particle $i in front of the thumb", -t.x(i) >= t.radius[i])
        }
    }

    @Test fun particlesDoNotOverlap() {
        val t = trail()
        for (i in 0 until t.count) for (j in i + 1 until t.count) {
            val d = hypot(t.x(i) - t.x(j), t.y(i) - t.y(j))
            assertTrue("particles $i and $j overlap", d >= t.radius[i] + t.radius[j])
        }
    }

    @Test fun denserBiggerAndBrighterNearTheThumb() {
        val t = trail()
        val dust = (0 until t.dustCount)
        val front = dust.filter { t.u[it] < 0.5f }
        val back = dust.filter { t.u[it] >= 0.5f }
        assertTrue(front.size > back.size)
        assertTrue(front.map { t.radius[it] }.average() > back.map { t.radius[it] }.average())
        assertTrue(front.map { t.alpha[it] }.average() > back.map { t.alpha[it] }.average())
        assertTrue((0 until t.count).all { t.radius[it] > 0f && t.alpha[it] > 0f && t.alpha[it] <= 1f })
    }
}
