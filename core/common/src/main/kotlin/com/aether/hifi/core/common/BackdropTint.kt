package com.aether.hifi.core.common

import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Turns a colour taken from album artwork into a dark, restrained tint for the Now Playing background.
 * Hue follows the cover; lightness is held low so text stays readable and the interface keeps its dark character.
 */
object BackdropTint {
    const val MIN_LIGHTNESS = 0.14f
    const val MAX_LIGHTNESS = 0.24f
    private const val MIN_SATURATION = 0.12f
    private const val MAX_SATURATION = 0.50f
    private const val NEUTRAL_BELOW = 0.06f

    /** @param rgb colour as 0xRRGGBB (any alpha bits are ignored). Returns opaque ARGB. */
    fun fromSwatch(rgb: Int): Int {
        val (h, s, l) = rgbToHsl(rgb)
        val s2 = if (s < NEUTRAL_BELOW) s else s.coerceIn(MIN_SATURATION, MAX_SATURATION) // greys stay grey
        val l2 = l.coerceIn(MIN_LIGHTNESS, MAX_LIGHTNESS)
        return hslToRgb(h, s2, l2) or (0xFF shl 24)
    }

    internal fun rgbToHsl(rgb: Int): Triple<Float, Float, Float> {
        val r = ((rgb shr 16) and 0xFF) / 255f
        val g = ((rgb shr 8) and 0xFF) / 255f
        val b = (rgb and 0xFF) / 255f
        val max = maxOf(r, g, b)
        val min = minOf(r, g, b)
        val d = max - min
        val l = (max + min) / 2f
        if (d == 0f) return Triple(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val hue = when (max) {
            r -> ((g - b) / d).mod(6f)
            g -> (b - r) / d + 2f
            else -> (r - g) / d + 4f
        } * 60f
        return Triple(hue, s, l)
    }

    internal fun hslToRgb(h: Float, s: Float, l: Float): Int {
        val c = (1f - abs(2f * l - 1f)) * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = l - c / 2f
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        fun ch(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
        return (ch(r1) shl 16) or (ch(g1) shl 8) or ch(b1)
    }
}
