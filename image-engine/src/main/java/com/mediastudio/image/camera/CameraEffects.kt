package com.mediastudio.image.camera

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * What a camera puts over its pictures: a plain print border, an instant or film frame, or the screen of a
 * camera that is recording. All of them are drawn over the picture, so its size never changes.
 */
enum class BorderStyle(val label: String) {
    NONE("None"), PHOTO_WHITE("White print"), PHOTO_BLACK("Black print"), INSTANT("Instant"), FILM("35 mm film"),
    SLIDE("Slide"), VHS("VHS"), HANDYCAM("Handycam"), DV("DV"), DIGICAM("Digicam"), SECURITY("Security"),
    VIEWFINDER("Viewfinder"),
}

/** A picture and its size; the pixels are opaque ARGB, row by row. */
class Pixels(val data: IntArray, val width: Int, val height: Int)

/** Borders and lens distortion that a camera adds after its look. */
object CameraEffects {
    /** A copy of [source] with the border over it. [thickness] is 0 to 1. */
    fun border(source: Pixels, style: BorderStyle, thickness: Float, clock: Clock = Clock.now()): Pixels {
        if (style == BorderStyle.NONE) return source
        val out = source.data.copyOf()
        Borders.draw(Sketch(out, source.width, source.height), style, thickness, clock)
        return Pixels(out, source.width, source.height)
    }

    /**
     * What a border and a date stamp add to a picture, as a picture of their own: premultiplied ARGB, clear where
     * nothing is drawn, so that the graphics processor can lay it over every frame without drawing it again.
     */
    fun overlay(
        width: Int, height: Int, style: BorderStyle, thickness: Float, clock: Clock,
        stampText: String?, stamp: Stamp?, corner: Int,
    ): IntArray {
        val size = width * height
        val onBlack = IntArray(size) { 0xFF000000.toInt() }
        val onWhite = IntArray(size) { 0xFFFFFFFF.toInt() }
        for (canvas in arrayOf(onBlack, onWhite)) {
            if (style != BorderStyle.NONE) Borders.draw(Sketch(canvas, width, height), style, thickness, clock)
            if (stampText != null && stamp != null && stamp != Stamp.NONE) DateStamp.draw(canvas, width, height, stampText, stamp, corner)
        }
        // A pixel drawn with cover a over black is a times its colour; over white it is that plus 1 - a.
        val out = IntArray(size)
        for (i in 0 until size) {
            val b = onBlack[i]
            val w = onWhite[i]
            val covered = 255 - max(0, max(((w shr 16) and 255) - ((b shr 16) and 255), max(((w shr 8) and 255) - ((b shr 8) and 255), (w and 255) - (b and 255))))
            out[i] = if (covered <= 0) 0 else (covered shl 24) or (b and 0xFFFFFF)
        }
        return out
    }

    /** Barrel distortion: the middle swells and the edges fold away. [strength] is 0 to 1. */
    fun fisheye(source: Pixels, strength: Float): Pixels {
        val s = strength.coerceIn(0f, 1f)
        if (s == 0f) return source
        val w = source.width
        val h = source.height
        val out = IntArray(w * h)
        val cx = (w - 1) / 2f
        val cy = (h - 1) / 2f
        val radius = sqrt(cx * cx + cy * cy)
        val k = 0.9f * s
        for (y in 0 until h) for (x in 0 until w) {
            val nx = (x - cx) / radius
            val ny = (y - cy) / radius
            val r2 = nx * nx + ny * ny
            // Looking up further out as the distance grows swells the middle.
            val scale = 1f + k * r2 * 2f
            val sx = cx + nx * scale * radius * (1f - 0.12f * s)
            val sy = cy + ny * scale * radius * (1f - 0.12f * s)
            out[y * w + x] = sample(source, sx, sy)
        }
        return Pixels(out, w, h)
    }

    private fun sample(p: Pixels, x: Float, y: Float): Int {
        if (x < 0f || y < 0f || x > p.width - 1f || y > p.height - 1f) return 0xFF000000.toInt()
        val x0 = x.toInt()
        val y0 = y.toInt()
        val x1 = min(x0 + 1, p.width - 1)
        val y1 = min(y0 + 1, p.height - 1)
        val fx = x - x0
        val fy = y - y0
        fun mix(shift: Int): Int {
            val a = (p.data[y0 * p.width + x0] shr shift) and 255
            val b = (p.data[y0 * p.width + x1] shr shift) and 255
            val c = (p.data[y1 * p.width + x0] shr shift) and 255
            val d = (p.data[y1 * p.width + x1] shr shift) and 255
            val top = a + (b - a) * fx
            val bottom = c + (d - c) * fx
            return (top + (bottom - top) * fy).roundToInt().coerceIn(0, 255)
        }
        return (255 shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
    }
}
