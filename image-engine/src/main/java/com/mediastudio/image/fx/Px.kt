package com.mediastudio.image.fx

import kotlin.math.max
import kotlin.math.min

/** Small pixel helpers shared by the effect engines. Pixels are ARGB ints. */
internal object Px {
    fun r(p: Int) = (p shr 16) and 255
    fun g(p: Int) = (p shr 8) and 255
    fun b(p: Int) = p and 255
    fun a(p: Int) = p ushr 24
    fun pack(a: Int, r: Int, g: Int, b: Int) =
        (a shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

    fun luma(p: Int) = (r(p) * 54 + g(p) * 183 + b(p) * 19) shr 8

    /** A stable pseudo random value in 0..1. */
    fun hash(x: Int, y: Int, seed: Int = 0): Float {
        var h = x * 374761393 + y * 668265263 + seed * 1442695041.toInt()
        h = (h xor (h ushr 13)) * 1274126177
        return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
    }

    /** Bilinear sample at a position; the position is clamped to the picture. */
    fun sample(p: IntArray, w: Int, h: Int, x: Float, y: Float): Int {
        val fx = x.coerceIn(0f, w - 1f)
        val fy = y.coerceIn(0f, h - 1f)
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(w - 1, x0 + 1)
        val y1 = min(h - 1, y0 + 1)
        val tx = ((fx - x0) * 256).toInt()
        val ty = ((fy - y0) * 256).toInt()
        val c00 = p[y0 * w + x0]; val c10 = p[y0 * w + x1]
        val c01 = p[y1 * w + x0]; val c11 = p[y1 * w + x1]
        fun ch(shift: Int): Int {
            val top = ((c00 shr shift) and 255) * (256 - tx) + ((c10 shr shift) and 255) * tx
            val bottom = ((c01 shr shift) and 255) * (256 - tx) + ((c11 shr shift) and 255) * tx
            return (top * (256 - ty) + bottom * ty) shr 16
        }
        return pack(ch(24), ch(16), ch(8), ch(0))
    }

    fun mix(a: Int, b: Int, t: Float): Int {
        val k = (t.coerceIn(0f, 1f) * 256).toInt()
        fun m(x: Int, y: Int) = x + (((y - x) * k) shr 8)
        return pack(m(a(a), a(b)), m(r(a), r(b)), m(g(a), g(b)), m(b(a), b(b)))
    }

    /** Runs [body] for row ranges, in parallel for large pictures. */
    inline fun rows(h: Int, crossinline body: (Int, Int) -> Unit) {
        com.mediastudio.image.studio.Parallel.rows(h) { from, to -> body(from, to) }
    }

    fun clampInt(v: Int, lo: Int, hi: Int) = max(lo, min(hi, v))
}
