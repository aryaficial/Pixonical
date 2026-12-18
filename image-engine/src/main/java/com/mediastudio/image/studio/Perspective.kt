package com.mediastudio.image.studio

import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Four corners as fractions of the picture: top left, top right, bottom right, bottom left. */
data class Quad(
    val p: List<Float> = listOf(0f, 0f, 1f, 0f, 1f, 1f, 0f, 1f),
    /** Width over height of the result, or 0 to take it from the lengths of the edges. */
    val ratio: Float = 0f,
) {
    init {
        require(p.size == 8)
    }

    val isFull get() = this == Quad()

    companion object {
        /** Largest inward shift of an edge, as a share of the picture. */
        const val REACH = 0.3f

        /**
         * The source area for two slider positions in -1..1. [vertical] narrows the top (positive) or
         * the bottom (negative) edge of the area, which widens that edge in the result; [horizontal]
         * does the same for the left and right edges.
         */
        fun keystone(vertical: Float, horizontal: Float): Quad {
            val v = vertical.coerceIn(-1f, 1f) * REACH
            val h = horizontal.coerceIn(-1f, 1f) * REACH
            val top = maxOf(v, 0f)
            val bottom = maxOf(-v, 0f)
            val left = maxOf(h, 0f)
            val right = maxOf(-h, 0f)
            return Quad(listOf(
                top, left, 1f - top, right, 1f - bottom, 1f - right, bottom, 1f - left,
            ))
        }
    }

    fun with(corner: Int, x: Float, y: Float) = Quad(p.toMutableList().also {
        it[corner * 2] = x.coerceIn(0f, 1f)
        it[corner * 2 + 1] = y.coerceIn(0f, 1f)
    })

    /** Convex, clockwise and not degenerate. */
    val isValid: Boolean
        get() = (0..3).all { i ->
            val a = i * 2
            val b = (i + 1) % 4 * 2
            val c = (i + 2) % 4 * 2
            (p[b] - p[a]) * (p[c + 1] - p[b + 1]) - (p[b + 1] - p[a + 1]) * (p[c] - p[b]) > 0.002f
        }
}

/** The projective map from the unit square onto a quadrilateral. */
class Homography private constructor(private val m: DoubleArray) {
    fun x(u: Double, v: Double) = (m[0] * u + m[1] * v + m[2]) / (m[6] * u + m[7] * v + 1)
    fun y(u: Double, v: Double) = (m[3] * u + m[4] * v + m[5]) / (m[6] * u + m[7] * v + 1)

    /** The point of the unit square that this map sends to ([x], [y]). */
    fun inverse(x: Double, y: Double): Pair<Double, Double> {
        // Solves (m0 - x m6) u + (m1 - x m7) v = x - m2 and (m3 - y m6) u + (m4 - y m7) v = y - m5.
        val a = m[0] - x * m[6]; val b = m[1] - x * m[7]; val e = x - m[2]
        val c = m[3] - y * m[6]; val d = m[4] - y * m[7]; val f = y - m[5]
        val det = a * d - b * c
        if (det == 0.0) return 0.0 to 0.0
        return (e * d - b * f) / det to (a * f - e * c) / det
    }

    companion object {
        /** [q] holds x, y pairs for the images of (0,0), (1,0), (1,1) and (0,1). */
        fun fromUnitSquare(q: DoubleArray): Homography {
            val dx1 = q[2] - q[4]
            val dx2 = q[6] - q[4]
            val sx = q[0] - q[2] + q[4] - q[6]
            val dy1 = q[3] - q[5]
            val dy2 = q[7] - q[5]
            val sy = q[1] - q[3] + q[5] - q[7]
            val denominator = dx1 * dy2 - dx2 * dy1
            val g = if (denominator == 0.0) 0.0 else (sx * dy2 - dx2 * sy) / denominator
            val h = if (denominator == 0.0) 0.0 else (dx1 * sy - sx * dy1) / denominator
            return Homography(
                doubleArrayOf(
                    q[2] - q[0] + g * q[2], q[6] - q[0] + h * q[6], q[0],
                    q[3] - q[1] + g * q[3], q[7] - q[1] + h * q[7], q[1], g, h,
                )
            )
        }
    }
}

object Perspective {
    /** Size of the straightened picture: the average length of opposite edges. */
    fun outputSize(quad: Quad, width: Int, height: Int): Pair<Int, Int> {
        val q = quad.p
        fun edge(a: Int, b: Int) = hypot((q[a * 2] - q[b * 2]) * width, (q[a * 2 + 1] - q[b * 2 + 1]) * height)
        var w = (edge(0, 1) + edge(3, 2)) / 2
        var h = (edge(0, 3) + edge(1, 2)) / 2
        if (quad.ratio > 0f) {
            // Keep the amount of detail, but give the result the shape that was previewed.
            val area = w * h
            w = sqrt(area * quad.ratio)
            h = w / quad.ratio
        }
        return w.roundToInt().coerceIn(8, width * 2) to h.roundToInt().coerceIn(8, height * 2)
    }

    /** Maps the area inside [quad] onto a rectangle of [outWidth] x [outHeight]. */
    fun warp(source: IntArray, width: Int, height: Int, quad: Quad, outWidth: Int, outHeight: Int): IntArray {
        val corners = DoubleArray(8) { quad.p[it].toDouble() * if (it % 2 == 0) width else height }
        val map = Homography.fromUnitSquare(corners)
        val out = IntArray(outWidth * outHeight)
        Parallel.rows(outHeight) { from, to ->
            for (y in from until to) for (x in 0 until outWidth) {
                val u = (x + 0.5) / outWidth
                val v = (y + 0.5) / outHeight
                out[y * outWidth + x] = Spatial.sample(
                    source, width, height, (map.x(u, v) - 0.5).toFloat(), (map.y(u, v) - 0.5).toFloat(),
                )
            }
        }
        return out
    }
}

/** Turns a picture whose corners were dragged into the area of the original that makes the same result. */
object PerspectiveFit {
    /** An axis-aligned rectangle: left, top, right, bottom. */
    class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
        val width get() = right - left
        val height get() = bottom - top
    }

    private fun span(d: List<Float>, y: Float): Pair<Float, Float>? {
        var lo = Float.MAX_VALUE
        var hi = -Float.MAX_VALUE
        for (i in 0..3) {
            val x0 = d[i * 2]; val y0 = d[i * 2 + 1]
            val x1 = d[(i + 1) % 4 * 2]; val y1 = d[(i + 1) % 4 * 2 + 1]
            if ((y0 <= y && y <= y1) || (y1 <= y && y <= y0)) {
                val x = if (y1 == y0) {
                    lo = min(lo, min(x0, x1)); hi = max(hi, max(x0, x1)); continue
                } else x0 + (x1 - x0) * (y - y0) / (y1 - y0)
                lo = min(lo, x); hi = max(hi, x)
            }
        }
        return if (lo > hi) null else lo to hi
    }

    /** The largest upright rectangle inside the convex quadrilateral [display]. */
    fun inscribed(display: Quad): Box {
        val d = display.p
        val top = min(min(d[1], d[3]), min(d[5], d[7]))
        val bottom = max(max(d[1], d[3]), max(d[5], d[7]))
        val steps = 48
        var best = Box(0f, 0f, 0f, 0f)
        var area = -1f
        for (i in 0..steps) for (j in i + 1..steps) {
            val y0 = top + (bottom - top) * i / steps
            val y1 = top + (bottom - top) * j / steps
            val a = span(d, y0) ?: continue
            val b = span(d, y1) ?: continue
            // The left edge of a convex shape bends one way only, so its furthest point is at an end.
            val l = max(a.first, b.first)
            val r = min(a.second, b.second)
            if (r > l && (r - l) * (y1 - y0) > area) {
                area = (r - l) * (y1 - y0)
                best = Box(l, y0, r, y1)
            }
        }
        return best
    }

    /**
     * [display] holds where the four corners of the picture were dragged to (fractions of the
     * picture). The result is the largest upright rectangle of that distorted picture, expressed as
     * the area of the original picture it shows.
     */
    fun sourceQuad(display: Quad, width: Int, height: Int): Quad {
        if (display.isFull) return Quad()
        val box = inscribed(display)
        if (box.width <= 0.01f || box.height <= 0.01f) return Quad()
        val h = Homography.fromUnitSquare(DoubleArray(8) { display.p[it].toDouble() })
        val corners = listOf(box.left to box.top, box.right to box.top, box.right to box.bottom, box.left to box.bottom)
        val source = ArrayList<Float>(8)
        for ((x, y) in corners) {
            val (u, v) = h.inverse(x.toDouble(), y.toDouble())
            source.add(u.toFloat().coerceIn(0f, 1f))
            source.add(v.toFloat().coerceIn(0f, 1f))
        }
        return Quad(source, (box.width * width) / (box.height * height))
    }
}
