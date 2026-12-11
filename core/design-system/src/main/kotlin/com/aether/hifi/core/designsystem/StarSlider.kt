package com.aether.hifi.core.designsystem

import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

// ---------------------------------------------------------------------------------------------
// Parameter yang mudah disetel
// ---------------------------------------------------------------------------------------------

// Bintang utama (thumb)
private val ThumbCoreRadius = 1.75.dp          // inti terang, diameter ~3,5 dp
private val SpikeLengthVertical = 13.dp        // duri atas/bawah
private val SpikeLengthHorizontal = 11.dp      // duri kiri/kanan
private const val DIAGONAL_SPIKE_RATIO = 0.55f // duri diagonal = 55% duri utama
private const val DIAGONAL_SPIKE_ALPHA = 0.55f // duri diagonal lebih redup
private val SpikeWidth = 0.9.dp                // duri utama (pangkal), meruncing ke ujung
private val DiagonalSpikeWidth = 0.6.dp
private val GlowRadius = 7.dp                  // glow lembut di sekitar inti
private const val GLOW_ALPHA = 0.32f
private const val PRESSED_SCALE = 1.3f         // thumb membesar saat ditekan/digeser
private const val PRESSED_SPIKE_STRETCH = 1.2f // duri memanjang tambahan saat ditekan
private const val PRESS_ANIM_MS = 180

// Segitiga (ekor komet) di belakang thumb
private const val TAIL_LENGTH_DP = 76f         // panjang segitiga
private const val TAIL_HALF_WIDTH_DP = 11f     // lebar maksimum ke atas/bawah dari garis (di dekat thumb)
private const val DUST_COUNT = 40              // debu halus
private const val SPARKLE_COUNT = 6            // sparkle 4 sudut
private const val TRAIL_SEED = 7               // ganti untuk susunan lain (tetap deterministik)

// Kelap-kelip
private const val TWINKLE_SPEED = 1f           // 1 = normal; 0,5 = dua kali lebih lambat
private const val TWINKLE_MIN_PERIOD_S = 0.8f
private const val TWINKLE_MAX_PERIOD_S = 2.5f
private const val TWINKLE_MIN_ALPHA = 0.3f
private const val TWINKLE_MIN_SCALE = 0.85f    // skala hanya mengecil, jadi partikel tetap di dalam segitiga

// Garis progres
private val PlayedLineWidth = 1.75.dp
private val UnplayedLineWidth = 1.5.dp
private val PlayedFadeLength = 20.dp           // ujung kiri garis emas memudar sepanjang ini

// Jarak tepi area sentuh (dipakai juga untuk memetakan posisi jari ke posisi lagu)
private val TrackInset = 14.dp

// Warna (turunan Champagne, inti hampir putih)
private val CoreColor = Color(0xFFFFFAEE)
private val SpikeColor = Color(0xFFF0DCA8)
private val GlowColor = Color(0xFFE6C98A)
private val ParticleColor = Color(0xFFEBD3A0)
private val PlayedLineColor = Color(0xFFD9BE84)

// Ukuran partikel (dp)
private const val DUST_MIN_RADIUS = 0.4f
private const val DUST_MAX_RADIUS = 0.8f
private const val SPARKLE_MIN_RADIUS = 1.0f    // ukuran total 2 dp
private const val SPARKLE_MAX_RADIUS = 2.0f    // ukuran total 4 dp
private const val PARTICLE_GAP = 0.6f          // jarak minimum antar tepi partikel

private const val SPIKE_SEGMENTS = 7

// ---------------------------------------------------------------------------------------------
// Matematika murni (diuji di StarSliderMathTest)
// ---------------------------------------------------------------------------------------------

/** Maps a touch x position to 0..1 along the track, which is inset at both ends. */
internal fun fractionAt(x: Float, width: Float, inset: Float): Float {
    val span = width - 2 * inset
    return if (span <= 0f) 0f else ((x - inset) / span).coerceIn(0f, 1f)
}

/** How much of the full trail fits between the start of the track and the thumb, 0..1. */
internal fun trailScale(thumbX: Float, trackStart: Float, fullLength: Float): Float =
    if (fullLength <= 0f) 0f else ((thumbX - trackStart) / fullLength).coerceIn(0f, 1f)

/** Deterministic 0..1 value from an index, so the layout never changes between frames. */
internal fun hash01(i: Int, salt: Int, seed: Int): Float {
    var x = i * -1640531535 + salt * -2048144777 + seed * 374761393
    x = x xor (x ushr 16)
    x *= 0x7feb352d
    x = x xor (x ushr 15)
    x *= -2073254261
    x = x xor (x ushr 16)
    return (x ushr 8) / 16777216f
}

/**
 * Particle layout of the comet tail, in dp, relative to the thumb. Index 0 until [dustCount] is dust,
 * the rest are four-point sparkles.
 *
 * u: 0 at the thumb, 1 at the apex of the triangle. v: -1..1 across the local width of the triangle.
 * A particle at (u, v) sits at x = -u * length, y = v * halfWidth * (1 - u). Every particle, including
 * its radius, is inside the triangle, and particles keep a small gap between them.
 */
internal class StarTrail(val dustCount: Int, val sparkleCount: Int, val length: Float, val halfWidth: Float) {
    val count = dustCount + sparkleCount
    val u = FloatArray(count)
    val v = FloatArray(count)
    val radius = FloatArray(count)
    val alpha = FloatArray(count)
    val omega = FloatArray(count)
    val phase = FloatArray(count)

    fun isSparkle(i: Int) = i >= dustCount
    fun x(i: Int) = -u[i] * length
    fun y(i: Int) = v[i] * halfWidth * (1f - u[i])
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

internal fun buildStarTrail(
    dustCount: Int,
    sparkleCount: Int,
    length: Float,
    halfWidth: Float,
    seed: Int,
    tries: Int = 12,
): StarTrail {
    val t = StarTrail(dustCount, sparkleCount, length, halfWidth)
    // The slanted edge is a little closer than the vertical distance; this factor keeps the margin honest.
    val edge = sqrt(length * length + halfWidth * halfWidth) / length

    fun vMax(u: Float, r: Float): Float {
        val hw = halfWidth * (1f - u)
        return if (hw <= r * edge) 0f else (hw - r * edge) / hw
    }

    val placed = IntArray(t.count)
    var placedCount = 0

    fun clearance(i: Int): Float {
        var d = Float.MAX_VALUE
        for (k in 0 until placedCount) {
            val j = placed[k]
            d = min(d, hypot(t.x(i) - t.x(j), t.y(i) - t.y(j)) - t.radius[i] - t.radius[j] - PARTICLE_GAP)
        }
        return d
    }

    // Sparkles first (they are the biggest), then dust around them.
    val order = IntArray(t.count) { k -> if (k < sparkleCount) dustCount + k else k - sparkleCount }
    for (i in order) {
        var bestU = 0f
        var bestV = 0f
        var bestR = 0f
        var bestD = -Float.MAX_VALUE
        for (a in 0 until tries) {
            val u: Float
            val r: Float
            val v: Float
            if (t.isSparkle(i)) {
                val j = i - dustCount
                val s = (j + 0.2f + 0.6f * hash01(j, 1, seed)) / sparkleCount
                u = 0.10f + 0.60f * s.pow(1.25f)
                r = lerp(SPARKLE_MAX_RADIUS, SPARKLE_MIN_RADIUS, (u - 0.10f) / 0.60f)
                val sign = if ((j + a) % 2 == 0) 1f else -1f
                v = sign * (0.25f + 0.65f * hash01(j, 10 + a, seed)) * vMax(u, r)
            } else {
                val s = (i + 0.15f + 0.7f * hash01(i, 2, seed)) / dustCount
                val uMax = 1f - DUST_MAX_RADIUS * edge / halfWidth - 0.005f
                u = 0.06f + (uMax - 0.06f) * s.pow(1.7f) // denser near the thumb
                r = (lerp(DUST_MAX_RADIUS, DUST_MIN_RADIUS, u) * (0.9f + 0.2f * hash01(i, 3, seed)))
                    .coerceIn(DUST_MIN_RADIUS, DUST_MAX_RADIUS)
                v = (2f * hash01(i, 20 + a, seed) - 1f) * vMax(u, r)
            }
            t.u[i] = u; t.v[i] = v; t.radius[i] = r
            val d = clearance(i)
            if (d > bestD) { bestD = d; bestU = u; bestV = v; bestR = r }
            if (d >= 0f) break
        }
        t.u[i] = bestU; t.v[i] = bestV; t.radius[i] = bestR
        placed[placedCount++] = i

        // Bigger and brighter near the thumb, smaller and fainter towards the apex.
        t.alpha[i] = if (t.isSparkle(i)) lerp(1f, 0.55f, (bestU - 0.10f) / 0.60f) else lerp(0.95f, 0.3f, bestU)
        val period = lerp(TWINKLE_MIN_PERIOD_S, TWINKLE_MAX_PERIOD_S, hash01(i, 4, seed))
        t.omega[i] = (2.0 * PI / period).toFloat()
        t.phase[i] = (2.0 * PI * hash01(i, 5, seed)).toFloat()
    }
    return t
}

/** Unit four-point sparkle (radius 1 px) around the origin; drawn scaled. */
private fun unitSparklePath(): Path = Path().apply {
    val w = 0.16f
    moveTo(0f, -1f)
    quadraticTo(w, -w, 1f, 0f)
    quadraticTo(w, w, 0f, 1f)
    quadraticTo(-w, w, -1f, 0f)
    quadraticTo(-w, -w, 0f, -1f)
    close()
}

// ---------------------------------------------------------------------------------------------
// Komponen
// ---------------------------------------------------------------------------------------------

/**
 * Straight, thin progress track with a small eight-ray star as the playhead and a comet-shaped
 * triangle of twinkling dust and sparkles behind it. Tap or drag to seek.
 *
 * [animating] controls the twinkle only (pass false while paused). Seeking works either way.
 */
@Composable
fun StarSlider(
    fraction: Float,
    enabled: Boolean,
    onFractionChange: (Float) -> Unit,
    onFractionChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier,
    description: String = "Playback position",
    animating: Boolean = true,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val reduceMotion = remember {
        Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }

    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (reduceMotion) snap<Float>() else tween<Float>(PRESS_ANIM_MS),
        label = "starPress",
    )
    val shown = fraction.coerceIn(0f, 1f)

    // Built once: positions are fixed and deterministic.
    val trail = remember { buildStarTrail(DUST_COUNT, SPARKLE_COUNT, TAIL_LENGTH_DP, TAIL_HALF_WIDTH_DP, TRAIL_SEED) }
    val sparkle = remember { unitSparklePath() }
    val glowBrush = remember(density) {
        Brush.radialGradient(
            colors = listOf(
                GlowColor.copy(alpha = GLOW_ALPHA),
                GlowColor.copy(alpha = GLOW_ALPHA * 0.35f),
                Color.Transparent,
            ),
            center = Offset.Zero,
            radius = with(density) { GlowRadius.toPx() },
        )
    }

    // One shared clock for every particle. It only runs while playing and while the screen is shown
    // (the frame clock pauses when the app is in the background); when stopped, particles hold still.
    val twinkleTime = remember { mutableDoubleStateOf(0.0) }
    val twinkle = animating && enabled && !reduceMotion
    LaunchedEffect(twinkle) {
        if (!twinkle) return@LaunchedEffect
        var last = withFrameNanos { it }
        while (true) {
            withFrameNanos { now ->
                twinkleTime.doubleValue = (twinkleTime.doubleValue + (now - last) / 1e9 * TWINKLE_SPEED) % 3600.0
                last = now
            }
        }
    }

    Canvas(
        modifier
            .fillMaxWidth()
            .height(56.dp)
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(shown, 0f..1f)
                if (enabled) {
                    setProgress { value ->
                        onFractionChange(value)
                        onFractionChangeFinished(value)
                        true
                    }
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        pressed = true
                        tryAwaitRelease()
                        pressed = false
                    },
                ) { offset ->
                    val f = fractionAt(offset.x, size.width.toFloat(), TrackInset.toPx())
                    onFractionChange(f)
                    onFractionChangeFinished(f)
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                var last = 0f
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        pressed = true
                        last = fractionAt(offset.x, size.width.toFloat(), TrackInset.toPx())
                        onFractionChange(last)
                    },
                    onDragEnd = {
                        pressed = false
                        onFractionChangeFinished(last)
                    },
                    onDragCancel = { pressed = false },
                    onHorizontalDrag = { change, _ ->
                        last = fractionAt(change.position.x, size.width.toFloat(), TrackInset.toPx())
                        onFractionChange(last)
                    },
                )
            },
    ) {
        val x0 = TrackInset.toPx()
        val x1 = size.width - x0
        val cy = size.height / 2
        val tx = x0 + (x1 - x0) * shown

        drawTrack(x0, x1, tx, cy)
        if (enabled) drawTrail(trail, sparkle, tx, x0, cy, twinkleTime.doubleValue.toFloat())
        drawThumb(tx, cy, press, glowBrush)
    }
}

private fun DrawScope.drawTrack(x0: Float, x1: Float, tx: Float, cy: Float) {
    // Unplayed: dim hairline, unchanged from before.
    drawLine(AetherColors.Hairline, Offset(tx, cy), Offset(x1, cy), UnplayedLineWidth.toPx(), StrokeCap.Round)

    // Played: bright thin gold, fading in over the first few dp at the left end.
    val w = PlayedLineWidth.toPx()
    val fadeEnd = min(x0 + PlayedFadeLength.toPx(), tx)
    val steps = 6
    val stepLen = (fadeEnd - x0) / steps
    if (stepLen > 0f) {
        for (s in 0 until steps) {
            val a = (s + 1f) / (steps + 1f)
            val sx = x0 + stepLen * s
            drawLine(PlayedLineColor.copy(alpha = a), Offset(sx, cy), Offset(sx + stepLen, cy), w, StrokeCap.Butt)
        }
    }
    if (tx > fadeEnd) drawLine(PlayedLineColor, Offset(fadeEnd, cy), Offset(tx, cy), w, StrokeCap.Butt)
}

private fun DrawScope.drawTrail(trail: StarTrail, sparkle: Path, tx: Float, x0: Float, cy: Float, time: Float) {
    val dp = 1.dp.toPx()
    val k = trailScale(tx, x0, TAIL_LENGTH_DP * dp)
    if (k <= 0f) return
    // The whole triangle scales around the thumb when progress is shorter than the tail,
    // so particles (and their radius) stay inside it.
    val unit = dp * k
    for (i in 0 until trail.count) {
        val wave = 0.5f + 0.5f * sin(trail.omega[i] * time + trail.phase[i])
        val a = trail.alpha[i] * (TWINKLE_MIN_ALPHA + (1f - TWINKLE_MIN_ALPHA) * wave)
        val s = TWINKLE_MIN_SCALE + (1f - TWINKLE_MIN_SCALE) * wave
        val px = tx + trail.x(i) * unit
        val py = cy + trail.y(i) * unit
        val r = trail.radius[i] * unit * s
        if (trail.isSparkle(i)) {
            translate(px, py) {
                scale(r, Offset.Zero) { drawPath(sparkle, ParticleColor, alpha = a) }
            }
        } else {
            drawCircle(ParticleColor.copy(alpha = a), r, Offset(px, py))
        }
    }
}

private fun DrawScope.drawThumb(tx: Float, cy: Float, press: Float, glowBrush: Brush) {
    val grow = 1f + (PRESSED_SCALE - 1f) * press
    val stretch = 1f + (PRESSED_SPIKE_STRETCH - 1f) * press
    val vLen = SpikeLengthVertical.toPx() * grow * stretch
    val hLen = SpikeLengthHorizontal.toPx() * grow * stretch
    val dLen = (vLen + hLen) * 0.5f * DIAGONAL_SPIKE_RATIO
    val mainW = SpikeWidth.toPx() * grow
    val diagW = DiagonalSpikeWidth.toPx() * grow
    val diag = 0.70710677f

    translate(tx, cy) {
        // Soft round glow around the core only.
        scale(grow, Offset.Zero) { drawCircle(glowBrush, GlowRadius.toPx(), Offset.Zero) }

        spike(0f, -1f, vLen, mainW, 1f)
        spike(0f, 1f, vLen, mainW, 1f)
        spike(-1f, 0f, hLen, mainW, 1f)
        spike(1f, 0f, hLen, mainW, 1f)
        spike(diag, diag, dLen, diagW, DIAGONAL_SPIKE_ALPHA)
        spike(-diag, diag, dLen, diagW, DIAGONAL_SPIKE_ALPHA)
        spike(diag, -diag, dLen, diagW, DIAGONAL_SPIKE_ALPHA)
        spike(-diag, -diag, dLen, diagW, DIAGONAL_SPIKE_ALPHA)

        drawCircle(CoreColor, ThumbCoreRadius.toPx() * grow, Offset.Zero)
    }
}

/** One hairline ray from the origin, tapering and fading to transparent at its tip. */
private fun DrawScope.spike(dx: Float, dy: Float, length: Float, width: Float, alpha: Float) {
    for (s in 0 until SPIKE_SEGMENTS) {
        val t0 = s.toFloat() / SPIKE_SEGMENTS
        val t1 = (s + 1f) / SPIKE_SEGMENTS
        val mid = (t0 + t1) * 0.5f
        val a = alpha * (1f - mid).pow(1.4f)
        drawLine(
            color = SpikeColor.copy(alpha = a),
            start = Offset(dx * length * t0, dy * length * t0),
            end = Offset(dx * length * t1, dy * length * t1),
            strokeWidth = width * (1f - 0.65f * mid),
            cap = StrokeCap.Butt,
        )
    }
}
