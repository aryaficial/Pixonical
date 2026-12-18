package com.mediastudio.image.draw

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A resolution independent outline. Painters replay [ops] with their own path type. */
class VPath {
    class Op(val kind: Int, val v: FloatArray)

    val ops = ArrayList<Op>()

    /** When set, overlapping parts of the outline cut holes instead of adding up. */
    var evenOdd = false

    fun moveTo(x: Float, y: Float) = add(MOVE, floatArrayOf(x, y))
    fun lineTo(x: Float, y: Float) = add(LINE, floatArrayOf(x, y))
    fun quadTo(cx: Float, cy: Float, x: Float, y: Float) = add(QUAD, floatArrayOf(cx, cy, x, y))
    fun cubicTo(ax: Float, ay: Float, bx: Float, by: Float, x: Float, y: Float) =
        add(CUBIC, floatArrayOf(ax, ay, bx, by, x, y))

    fun close() = add(CLOSE, floatArrayOf())

    private fun add(kind: Int, v: FloatArray): VPath {
        ops.add(Op(kind, v))
        return this
    }

    fun oval(cx: Float, cy: Float, rx: Float, ry: Float): VPath {
        val kx = rx * KAPPA
        val ky = ry * KAPPA
        moveTo(cx + rx, cy)
        cubicTo(cx + rx, cy + ky, cx + kx, cy + ry, cx, cy + ry)
        cubicTo(cx - kx, cy + ry, cx - rx, cy + ky, cx - rx, cy)
        cubicTo(cx - rx, cy - ky, cx - kx, cy - ry, cx, cy - ry)
        cubicTo(cx + kx, cy - ry, cx + rx, cy - ky, cx + rx, cy)
        return close()
    }

    fun circle(cx: Float, cy: Float, r: Float) = oval(cx, cy, r, r)

    fun rect(x: Float, y: Float, w: Float, h: Float): VPath {
        moveTo(x, y)
        lineTo(x + w, y)
        lineTo(x + w, y + h)
        lineTo(x, y + h)
        return close()
    }

    fun roundRect(x: Float, y: Float, w: Float, h: Float, radius: Float): VPath {
        val r = minOf(radius, w / 2, h / 2).coerceAtLeast(0f)
        val k = r * (1 - KAPPA)
        moveTo(x + r, y)
        lineTo(x + w - r, y)
        cubicTo(x + w - k, y, x + w, y + k, x + w, y + r)
        lineTo(x + w, y + h - r)
        cubicTo(x + w, y + h - k, x + w - k, y + h, x + w - r, y + h)
        lineTo(x + r, y + h)
        cubicTo(x + k, y + h, x, y + h - k, x, y + h - r)
        lineTo(x, y + r)
        cubicTo(x, y + k, x + k, y, x + r, y)
        return close()
    }

    /** Points given as x, y pairs. */
    fun polygon(vararg p: Float): VPath {
        moveTo(p[0], p[1])
        for (i in 2 until p.size step 2) lineTo(p[i], p[i + 1])
        return close()
    }

    fun star(cx: Float, cy: Float, outer: Float, inner: Float, points: Int, turn: Float = 0f): VPath {
        for (i in 0 until points * 2) {
            val r = if (i % 2 == 0) outer else inner
            val a = (turn - 90) * PI.toFloat() / 180 + i * PI.toFloat() / points
            val x = cx + r * cos(a)
            val y = cy + r * sin(a)
            if (i == 0) moveTo(x, y) else lineTo(x, y)
        }
        return close()
    }

    /** A four pointed sparkle with concave sides. */
    fun sparkle(cx: Float, cy: Float, r: Float, pinch: Float = 0.18f): VPath {
        val k = r * pinch
        moveTo(cx, cy - r)
        quadTo(cx + k, cy - k, cx + r, cy)
        quadTo(cx + k, cy + k, cx, cy + r)
        quadTo(cx - k, cy + k, cx - r, cy)
        quadTo(cx - k, cy - k, cx, cy - r)
        return close()
    }

    /** A heart centred on (cx, cy), about 2s wide. */
    fun heart(cx: Float, cy: Float, s: Float): VPath {
        moveTo(cx, cy + s * 0.85f)
        cubicTo(cx - s * 0.35f, cy + s * 0.55f, cx - s, cy + s * 0.15f, cx - s, cy - s * 0.3f)
        cubicTo(cx - s, cy - s * 0.95f, cx - s * 0.2f, cy - s, cx, cy - s * 0.45f)
        cubicTo(cx + s * 0.2f, cy - s, cx + s, cy - s * 0.95f, cx + s, cy - s * 0.3f)
        cubicTo(cx + s, cy + s * 0.15f, cx + s * 0.35f, cy + s * 0.55f, cx, cy + s * 0.85f)
        return close()
    }

    companion object {
        const val MOVE = 0
        const val LINE = 1
        const val QUAD = 2
        const val CUBIC = 3
        const val CLOSE = 4
        private const val KAPPA = 0.5523f
    }
}

/** What a shape is filled with. Colours are ARGB. */
sealed class Ink {
    data class Solid(val color: Int) : Ink()

    /** A gradient along the line from (x0, y0) to (x1, y1), colours evenly spaced. */
    class Linear(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val colors: IntArray) : Ink()

    class Radial(val cx: Float, val cy: Float, val radius: Float, val colors: IntArray) : Ink()
}

enum class TextAlignment { LEFT, CENTER, RIGHT }

/**
 * The small drawing interface shared by stickers and audio visualisers, so the same art renders
 * identically in previews and exports.
 */
interface Painter {
    fun fill(path: VPath, ink: Ink)
    fun stroke(path: VPath, ink: Ink, width: Float)

    /** Draws one line of text. [y] is the baseline. [font] is a bundled font id. */
    fun text(
        text: String, x: Float, y: Float, size: Float, ink: Ink, font: String,
        align: TextAlignment = TextAlignment.CENTER, outline: Ink? = null, outlineWidth: Float = 0f,
    )

    /** Draws the picture given to this painter, cropped to cover the rectangle. */
    fun picture(x: Float, y: Float, width: Float, height: Float)

    fun save()
    fun restore()
    fun translate(x: Float, y: Float)
    fun rotate(degrees: Float)
    fun scale(x: Float, y: Float)
    fun clip(path: VPath)
}

fun Painter.fill(color: Long, build: VPath.() -> Unit) = fill(VPath().apply(build), Ink.Solid(color.toInt()))

fun Painter.line(color: Long, width: Float, build: VPath.() -> Unit) =
    stroke(VPath().apply(build), Ink.Solid(color.toInt()), width)

fun gradient(x0: Float, y0: Float, x1: Float, y1: Float, vararg colors: Long) =
    Ink.Linear(x0, y0, x1, y1, IntArray(colors.size) { colors[it].toInt() })

fun glow(cx: Float, cy: Float, radius: Float, vararg colors: Long) =
    Ink.Radial(cx, cy, radius, IntArray(colors.size) { colors[it].toInt() })

inline fun Painter.group(block: Painter.() -> Unit) {
    save()
    block()
    restore()
}
