package com.mediastudio.image.studio

import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * How a picture was pushed around with the Stretch brushes. For each point of a coarse grid it
 * stores where the result takes its colour from, as a shift measured in picture widths. Because
 * the shifts are relative to the picture, the same field gives the same result at any resolution.
 */
class WarpField(val cols: Int, val rows: Int, val dx: FloatArray, val dy: FloatArray) {
    init {
        require(cols >= 2 && rows >= 2 && dx.size == cols * rows && dy.size == cols * rows)
    }

    val isIdentity get() = dx.all { it == 0f } && dy.all { it == 0f }
}

enum class WarpBrush { WARP, SWIRL_CCW, SWIRL_CW, SQUEEZE, INFLATE, RESTORE }

/**
 * Brush editing of a [WarpField], with undo and redo. Positions are in picture widths from the
 * top left corner, so a picture of aspect ratio h/w spans x 0..1 and y 0..h/w.
 */
class LiquifyEditor(val cols: Int, val rows: Int, private val aspect: Float, start: WarpField? = null) {
    private var dx = start?.dx?.copyOf() ?: FloatArray(cols * rows)
    private var dy = start?.dy?.copyOf() ?: FloatArray(cols * rows)
    private val undoStack = ArrayDeque<Pair<FloatArray, FloatArray>>()
    private val redoStack = ArrayDeque<Pair<FloatArray, FloatArray>>()

    init {
        require(start == null || (start.cols == cols && start.rows == rows))
    }

    val canUndo get() = undoStack.isNotEmpty()
    val canRedo get() = redoStack.isNotEmpty()

    /** The field as it is now; later brush strokes do not change it. */
    fun field() = WarpField(cols, rows, dx.copyOf(), dy.copyOf())

    /** Call when a finger goes down, so that the whole stroke can be undone at once. */
    fun beginStroke() {
        undoStack.addLast(dx.copyOf() to dy.copyOf())
        if (undoStack.size > MAX_STEPS) undoStack.removeFirst()
        redoStack.clear()
    }

    fun undo(): Boolean {
        val last = undoStack.removeLastOrNull() ?: return false
        redoStack.addLast(dx to dy)
        dx = last.first
        dy = last.second
        return true
    }

    fun redo(): Boolean {
        val next = redoStack.removeLastOrNull() ?: return false
        undoStack.addLast(dx to dy)
        dx = next.first
        dy = next.second
        return true
    }

    fun reset() {
        if (dx.all { it == 0f } && dy.all { it == 0f }) return
        beginStroke()
        dx.fill(0f)
        dy.fill(0f)
    }

    /**
     * Applies the brush once around ([x], [y]). [radius] is in picture widths, [strength] 0..1, and
     * ([moveX], [moveY]) is how far the finger moved since the last call (used by WARP).
     * Returns the area that changed as picture-width units, or null if nothing did.
     */
    fun brush(kind: WarpBrush, x: Float, y: Float, radius: Float, strength: Float, moveX: Float = 0f, moveY: Float = 0f): FloatArray? {
        val gx = (cols - 1).toFloat()
        val gy = (rows - 1).toFloat()
        val cellX = 1f / gx
        val cellY = aspect / gy
        val i0 = max(0, ((x - radius) / cellX).toInt())
        val i1 = min(cols - 1, ((x + radius) / cellX).toInt() + 1)
        val j0 = max(0, ((y - radius) / cellY).toInt())
        val j1 = min(rows - 1, ((y + radius) / cellY).toInt() + 1)
        var changed = false
        val s = strength.coerceIn(0f, 1f)
        for (j in j0..j1) for (i in i0..i1) {
            val px = i * cellX
            val py = j * cellY
            val vx = px - x
            val vy = py - y
            val d = sqrt(vx * vx + vy * vy)
            if (d >= radius) continue
            val t = 1f - d / radius
            val f = t * t * (3f - 2f * t)
            val k = j * cols + i
            when (kind) {
                // The colour under the finger follows it.
                WarpBrush.WARP -> {
                    dx[k] -= moveX * f * (0.4f + 0.6f * s)
                    dy[k] -= moveY * f * (0.4f + 0.6f * s)
                }
                WarpBrush.SWIRL_CW, WarpBrush.SWIRL_CCW -> {
                    // On screen (y down) a positive angle turns the content clockwise.
                    val a = (if (kind == WarpBrush.SWIRL_CW) -1f else 1f) * SWIRL_STEP * s * f
                    val c = cos(a)
                    val sn = sin(a)
                    dx[k] += vx * c - vy * sn - vx
                    dy[k] += vx * sn + vy * c - vy
                }
                WarpBrush.SQUEEZE -> {
                    dx[k] += vx * PINCH_STEP * s * f
                    dy[k] += vy * PINCH_STEP * s * f
                }
                WarpBrush.INFLATE -> {
                    dx[k] -= vx * PINCH_STEP * s * f
                    dy[k] -= vy * PINCH_STEP * s * f
                }
                WarpBrush.RESTORE -> {
                    val keep = 1f - min(1f, f * (0.15f + 0.5f * s))
                    dx[k] *= keep
                    dy[k] *= keep
                }
            }
            // A shift beyond a fraction of the picture would only tear it.
            dx[k] = dx[k].coerceIn(-MAX_SHIFT, MAX_SHIFT)
            dy[k] = dy[k].coerceIn(-MAX_SHIFT, MAX_SHIFT)
            changed = true
        }
        return if (changed) floatArrayOf(x - radius, y - radius, x + radius, y + radius) else null
    }

    companion object {
        const val MAX_STEPS = 40
        private const val SWIRL_STEP = 0.16f
        private const val PINCH_STEP = 0.07f
        private const val MAX_SHIFT = 0.6f

        /** A grid fine enough for the brushes: about one point for every 12 pixels of the shorter side. */
        fun grid(width: Int, height: Int): Pair<Int, Int> {
            val long = max(width, height)
            val step = max(8, long / 90)
            return (width / step).coerceIn(12, 120) to (height / step).coerceIn(12, 120)
        }
    }
}

object Liquify {
    /** The warped picture. */
    fun render(source: IntArray, width: Int, height: Int, field: WarpField): IntArray {
        val out = IntArray(width * height)
        renderArea(source, width, height, field, out, 0, 0, width, height)
        return out
    }

    /** Fills only the pixels from ([x0], [y0]) up to but not including ([x1], [y1]) of [out]. */
    fun renderArea(source: IntArray, width: Int, height: Int, field: WarpField, out: IntArray, x0: Int, y0: Int, x1: Int, y1: Int) {
        val ax = max(0, x0)
        val ay = max(0, y0)
        val bx = min(width, x1)
        val by = min(height, y1)
        if (bx <= ax || by <= ay) return
        val gx = (field.cols - 1).toFloat() / width
        val gy = (field.rows - 1).toFloat() / height
        Parallel.rows(by - ay) { from, to ->
            for (yy in from until to) {
                val y = ay + yy
                val fy = ((y + 0.5f) * gy).coerceIn(0f, field.rows - 1.001f)
                val j = fy.toInt()
                val ty = fy - j
                for (x in ax until bx) {
                    val fx = ((x + 0.5f) * gx).coerceIn(0f, field.cols - 1.001f)
                    val i = fx.toInt()
                    val tx = fx - i
                    val k = j * field.cols + i
                    val ox = bilinear(field.dx, k, field.cols, tx, ty)
                    val oy = bilinear(field.dy, k, field.cols, tx, ty)
                    out[y * width + x] =
                        if (ox == 0f && oy == 0f) source[y * width + x]
                        else Spatial.sample(source, width, height, x + ox * width, y + oy * width)
                }
            }
        }
    }

    private fun bilinear(a: FloatArray, k: Int, cols: Int, tx: Float, ty: Float): Float {
        val top = a[k] + (a[k + 1] - a[k]) * tx
        val bottom = a[k + cols] + (a[k + cols + 1] - a[k + cols]) * tx
        return top + (bottom - top) * ty
    }
}
