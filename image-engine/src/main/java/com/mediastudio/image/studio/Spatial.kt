package com.mediastudio.image.studio

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Neighbourhood operations on ARGB pixels. */
object Spatial {
    /** Folds a coordinate back into 0..size-1. */
    fun reflect(v: Float, size: Int): Float {
        val last = size - 1f
        if (last <= 0f) return 0f
        var m = abs(v) % (2 * last)
        if (m > last) m = 2 * last - m
        return m
    }

    /** Bilinear sample at a position inside the picture, weighting colour by alpha. */
    fun sample(p: IntArray, w: Int, h: Int, x: Float, y: Float): Int {
        val x0 = x.toInt().coerceIn(0, w - 1)
        val y0 = y.toInt().coerceIn(0, h - 1)
        val x1 = min(w - 1, x0 + 1)
        val y1 = min(h - 1, y0 + 1)
        val fx = (x - x0).coerceIn(0f, 1f)
        val fy = (y - y0).coerceIn(0f, 1f)
        var a = 0f; var r = 0f; var g = 0f; var b = 0f
        fun add(c: Int, weight: Float) {
            val wa = (c ushr 24) * weight
            a += wa
            r += ((c shr 16) and 255) * wa
            g += ((c shr 8) and 255) * wa
            b += (c and 255) * wa
        }
        add(p[y0 * w + x0], (1 - fx) * (1 - fy))
        add(p[y0 * w + x1], fx * (1 - fy))
        add(p[y1 * w + x0], (1 - fx) * fy)
        add(p[y1 * w + x1], fx * fy)
        if (a < 0.5f) return 0
        return ((a + 0.5f).toInt().coerceAtMost(255) shl 24) or ((r / a + 0.5f).toInt() shl 16) or
            ((g / a + 0.5f).toInt() shl 8) or (b / a + 0.5f).toInt()
    }

    /** Three box blur passes, close to a Gaussian, in constant time per pixel. */
    fun blur(p: IntArray, w: Int, h: Int, radius: Int) {
        if (radius < 1) return
        val r = max(1, (radius * 0.6f).roundToInt())
        val scratch = IntArray(p.size)
        repeat(3) {
            pass(p, scratch, w, h, min(r, w - 1), horizontal = true)
            pass(scratch, p, h, w, min(r, h - 1), horizontal = false)
        }
    }

    /** Blurs along lines of [length] pixels; [lines] lines. */
    private fun pass(from: IntArray, to: IntArray, length: Int, lines: Int, r: Int, horizontal: Boolean) {
        val step = if (horizontal) 1 else lines
        val stride = if (horizontal) length else 1
        Parallel.rows(lines) { first, end ->
            val n = r * 2 + 1
            for (line in first until end) {
                val start = line * stride
                var a = 0; var cr = 0; var cg = 0; var cb = 0
                fun at(i: Int) = from[start + i.coerceIn(0, length - 1) * step]
                for (k in -r..r) {
                    val c = at(k)
                    val alpha = c ushr 24
                    a += alpha
                    cr += ((c shr 16) and 255) * alpha / 255
                    cg += ((c shr 8) and 255) * alpha / 255
                    cb += (c and 255) * alpha / 255
                }
                for (i in 0 until length) {
                    // Sums hold premultiplied colour so transparent pixels do not darken edges.
                    val alpha = a / n
                    to[start + i * step] = if (alpha == 0) 0 else
                        (alpha shl 24) or (min(255, (cr * 255 + a / 2) / a) shl 16) or
                        (min(255, (cg * 255 + a / 2) / a) shl 8) or min(255, (cb * 255 + a / 2) / a)
                    val add = at(i + r + 1)
                    val drop = at(i - r)
                    val aa = add ushr 24
                    val da = drop ushr 24
                    a += aa - da
                    cr += ((add shr 16) and 255) * aa / 255 - ((drop shr 16) and 255) * da / 255
                    cg += ((add shr 8) and 255) * aa / 255 - ((drop shr 8) and 255) * da / 255
                    cb += (add and 255) * aa / 255 - (drop and 255) * da / 255
                }
            }
        }
    }

    /** Sharpening, vignette and film grain, all scaled to the picture size. */
    fun detail(p: IntArray, w: Int, h: Int, sharpness: Float, vignette: Float, grain: Float) {
        val unit = max(w, h) / 1000f
        if (sharpness > 0f) {
            val soft = p.copyOf()
            blur(soft, w, h, max(1, (2 * unit).roundToInt()))
            val k = (sharpness * 1.6f * 256).toInt()
            Parallel.rows(h) { from, to ->
                for (i in from * w until to * w) {
                    val c = p[i]
                    val s = soft[i]
                    fun boost(shift: Int): Int {
                        val v = (c shr shift) and 255
                        return (v + (((v - ((s shr shift) and 255)) * k) shr 8)).coerceIn(0, 255)
                    }
                    p[i] = (c and -0x1000000) or (boost(16) shl 16) or (boost(8) shl 8) or boost(0)
                }
            }
        }
        if (vignette <= 0f && grain <= 0f) return
        val cell = max(1f, 1.4f * unit)
        Parallel.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                val i = y * w + x
                val c = p[i]
                var k = 1f
                if (vignette > 0f) {
                    val nx = (x + 0.5f - w / 2f) / (w / 2f)
                    val ny = (y + 0.5f - h / 2f) / (h / 2f)
                    val t = ((sqrt(nx * nx + ny * ny) - 0.5f) / 0.85f).coerceIn(0f, 1f)
                    k = 1f - vignette * 0.85f * t * t * (3 - 2 * t)
                }
                val n = if (grain > 0f) (noise((x / cell).toInt(), (y / cell).toInt()) - 0.5f) * 70f * grain else 0f
                fun tone(shift: Int) = (((c shr shift) and 255) * k + n).toInt().coerceIn(0, 255)
                p[i] = (c and -0x1000000) or (tone(16) shl 16) or (tone(8) shl 8) or tone(0)
            }
        }
    }
}
