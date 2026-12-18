package com.mediastudio.image.camera

import com.mediastudio.image.studio.Parallel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * What the person sets on top of a camera: colour temperature and hue (each -1 to 1, positive is
 * warmer and more magenta), skin smoothing and a soft glow on the mid tones (0 to 1).
 */
data class Adjust(
    val temperature: Float = 0f,
    val tint: Float = 0f,
    val smooth: Float = 0f,
    val glow: Float = 0f,
) {
    val neutral: Boolean get() = temperature == 0f && tint == 0f && smooth == 0f && glow == 0f

    /** Red, green and blue multipliers. */
    fun gains() = floatArrayOf(
        1f + 0.25f * temperature + 0.08f * tint,
        1f - 0.16f * tint,
        1f - 0.25f * temperature + 0.08f * tint,
    )

    /** Distance in pixels between the points averaged by smoothing. */
    fun radius(width: Int, height: Int): Float = max(1f, max(width, height) * 0.004f)

    /** The same adjustments the graphics processor makes, for when it cannot be used. */
    fun apply(pixels: IntArray, width: Int, height: Int): IntArray {
        if (neutral) return pixels
        val source = if (smooth > 0f) pixels.copyOf() else pixels
        val out = if (smooth > 0f) IntArray(pixels.size) else pixels
        val (gr, gg, gb) = gains().let { Triple(it[0], it[1], it[2]) }
        val step = radius(width, height).roundToInt()
        Parallel.rows(height) { from, to ->
            for (y in from until to) for (x in 0 until width) {
                val i = y * width + x
                val c = source[i]
                var r = ((c shr 16) and 255) / 255f
                var g = ((c shr 8) and 255) / 255f
                var b = (c and 255) / 255f
                if (smooth > 0f) {
                    val skin = skin(r, g, b)
                    if (skin > 0f) {
                        var sr = r
                        var sg = g
                        var sb = b
                        var total = 1f
                        for (ring in 1..2) for (k in 0 until 8) {
                            val sx = (x + DX[k] * step * ring).coerceIn(0, width - 1)
                            val sy = (y + DY[k] * step * ring).coerceIn(0, height - 1)
                            val n = source[sy * width + sx]
                            val nr = ((n shr 16) and 255) / 255f
                            val ng = ((n shr 8) and 255) / 255f
                            val nb = (n and 255) / 255f
                            // Points of a clearly different colour are edges and are left out.
                            val w = max(0f, 1f - (abs(nr - r) + abs(ng - g) + abs(nb - b)) * 3.5f)
                            sr += nr * w
                            sg += ng * w
                            sb += nb * w
                            total += w
                        }
                        val k = smooth * skin
                        r += (sr / total - r) * k
                        g += (sg / total - g) * k
                        b += (sb / total - b) * k
                    }
                }
                r = min(1f, r * gr)
                g = min(1f, g * gg)
                b = min(1f, b * gb)
                if (glow > 0f) {
                    r += glow * 0.6f * r * (1f - r)
                    g += glow * 0.6f * g * (1f - g)
                    b += glow * 0.6f * b * (1f - b)
                }
                out[i] = (c and -0x1000000) or ((r * 255f).roundToInt() shl 16) or
                    ((g * 255f).roundToInt() shl 8) or (b * 255f).roundToInt()
            }
        }
        return out
    }

    private fun skin(r: Float, g: Float, b: Float): Float {
        val cb = 0.5f - 0.1687f * r - 0.3313f * g + 0.5f * b
        val cr = 0.5f + 0.5f * r - 0.4187f * g - 0.0813f * b
        val inCb = ((0.09f - abs(cb - 0.40f)) / 0.03f).coerceIn(0f, 1f)
        val inCr = ((0.10f - abs(cr - 0.60f)) / 0.03f).coerceIn(0f, 1f)
        return inCb * inCr
    }

    private companion object {
        val DX = intArrayOf(1, 1, 0, -1, -1, -1, 0, 1)
        val DY = intArrayOf(0, 1, 1, 1, 0, -1, -1, -1)
    }
}
