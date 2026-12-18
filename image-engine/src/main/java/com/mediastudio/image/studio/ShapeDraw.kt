package com.mediastudio.image.studio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** What a drag draws: the finger's own path, or a shape between where it began and where it is. */
enum class DrawShape(val label: String) {
    FREE("Free"), LINE("Line"), ARROW("Arrow"), RECTANGLE("Box"), ELLIPSE("Oval"),
    TRIANGLE("Triangle"), DIAMOND("Diamond"), STAR("Star"), HEART("Heart"),
}

/** The outlines of the shapes, as x, y pairs for a stroke; closed shapes end where they began. */
object ShapeDraw {
    /** The shape that fills the box from ([x0], [y0]) to ([x1], [y1]); [free] shapes are not made here. */
    fun outline(shape: DrawShape, x0: Float, y0: Float, x1: Float, y1: Float): List<Float> {
        val left = min(x0, x1)
        val right = max(x0, x1)
        val top = min(y0, y1)
        val bottom = max(y0, y1)
        val cx = (left + right) / 2f
        val cy = (top + bottom) / 2f
        val rx = (right - left) / 2f
        val ry = (bottom - top) / 2f
        val out = ArrayList<Float>()
        fun p(x: Float, y: Float) { out.add(x); out.add(y) }
        when (shape) {
            DrawShape.FREE -> { p(x0, y0); p(x1, y1) }
            DrawShape.LINE -> { p(x0, y0); p(x1, y1) }
            DrawShape.ARROW -> {
                p(x0, y0); p(x1, y1)
                val length = hypot(x1 - x0, y1 - y0)
                val head = max(8f, min(length * 0.28f, length * 0.5f))
                val back = atan2(y0 - y1, x0 - x1)
                for (side in floatArrayOf(-1f, 1f)) {
                    val a = back + side * 0.5f
                    p(x1 + cos(a) * head, y1 + sin(a) * head)
                    p(x1, y1)
                }
            }
            DrawShape.RECTANGLE -> { p(left, top); p(right, top); p(right, bottom); p(left, bottom); p(left, top) }
            DrawShape.ELLIPSE -> {
                val steps = 64
                for (i in 0..steps) {
                    val a = 2.0 * PI * i / steps
                    p(cx + rx * cos(a).toFloat(), cy + ry * sin(a).toFloat())
                }
            }
            DrawShape.TRIANGLE -> { p(cx, top); p(right, bottom); p(left, bottom); p(cx, top) }
            DrawShape.DIAMOND -> { p(cx, top); p(right, cy); p(cx, bottom); p(left, cy); p(cx, top) }
            DrawShape.STAR -> {
                for (i in 0..10) {
                    val a = -PI / 2 + PI * i / 5
                    val r = if (i % 2 == 0) 1f else 0.42f
                    p(cx + rx * r * cos(a).toFloat(), cy + ry * r * sin(a).toFloat())
                }
            }
            DrawShape.HEART -> {
                val steps = 72
                for (i in 0..steps) {
                    val t = 2.0 * PI * i / steps
                    val hx = 16.0 * sin(t).let { it * it * it }
                    val hy = 13.0 * cos(t) - 5.0 * cos(2 * t) - 2.0 * cos(3 * t) - cos(4 * t)
                    // The curve spans x -16..16 and y -17..12 (up is positive).
                    p(cx + rx * (hx / 16.0).toFloat(), top + (bottom - top) * ((12.0 - hy) / 29.0).toFloat())
                }
            }
        }
        return out
    }

    /** A drag too small to be a shape is nothing. */
    fun big(x0: Float, y0: Float, x1: Float, y1: Float, least: Float): Boolean =
        abs(x1 - x0) >= least || abs(y1 - y0) >= least
}
