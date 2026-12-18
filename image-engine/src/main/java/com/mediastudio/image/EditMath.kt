package com.mediastudio.image

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A rectangle in fractions (0..1) of an image. */
data class Region(val left: Float, val top: Float, val right: Float, val bottom: Float, val oval: Boolean = false) {
    val width get() = right - left
    val height get() = bottom - top

    /** Pixel bounds [x, y, w, h], always at least one pixel and inside the image. */
    fun pixels(imageWidth: Int, imageHeight: Int): IntArray {
        val x = (left * imageWidth).roundToInt().coerceIn(0, imageWidth - 1)
        val y = (top * imageHeight).roundToInt().coerceIn(0, imageHeight - 1)
        val w = ((right * imageWidth).roundToInt() - x).coerceIn(1, imageWidth - x)
        val h = ((bottom * imageHeight).roundToInt() - y).coerceIn(1, imageHeight - y)
        return intArrayOf(x, y, w, h)
    }

    companion object {
        val FULL = Region(0f, 0f, 1f, 1f)
    }
}

enum class CropAspect(val label: String, val ratio: Float?) {
    FREE("Free", null), ORIGINAL("Original", null), SQUARE("1:1", 1f), FOUR_THREE("4:3", 4f / 3),
    THREE_FOUR("3:4", 3f / 4), SIXTEEN_NINE("16:9", 16f / 9), NINE_SIXTEEN("9:16", 9f / 16),
    THREE_TWO("3:2", 3f / 2), TWO_THREE("2:3", 2f / 3), FOUR_FIVE("4:5", 4f / 5);

    /** Width over height in pixels, or null when unconstrained. */
    fun resolve(imageWidth: Int, imageHeight: Int): Float? =
        if (this == ORIGINAL) imageWidth.toFloat() / imageHeight else ratio
}

object CropMath {
    private const val MIN = 0.02f

    /** The largest centred region with the given pixel aspect ratio. */
    fun centred(ratio: Float?, imageWidth: Int, imageHeight: Int): Region {
        if (ratio == null) return Region(0.05f, 0.05f, 0.95f, 0.95f)
        val relative = ratio * imageHeight / imageWidth // width/height measured in fractions
        val w = min(1f, relative)
        val h = min(1f, 1f / relative)
        return Region((1 - w) / 2, (1 - h) / 2, (1 + w) / 2, (1 + h) / 2)
    }

    /** Moves the whole region, keeping it inside the image. */
    fun move(r: Region, dx: Float, dy: Float): Region {
        val x = dx.coerceIn(-r.left, 1 - r.right)
        val y = dy.coerceIn(-r.top, 1 - r.bottom)
        return r.copy(left = r.left + x, top = r.top + y, right = r.right + x, bottom = r.bottom + y)
    }

    /**
     * Drags one corner to ([x], [y]); the opposite corner stays put. With [relative] set, width
     * divided by height (both in fractions) is held at that value.
     */
    fun drag(r: Region, left: Boolean, top: Boolean, x: Float, y: Float, relative: Float?): Region {
        val anchorX = if (left) r.right else r.left
        val anchorY = if (top) r.bottom else r.top
        val roomX = if (left) anchorX else 1 - anchorX
        val roomY = if (top) anchorY else 1 - anchorY
        var w = (if (left) anchorX - x else x - anchorX).coerceIn(min(MIN, roomX), roomX)
        var h = (if (top) anchorY - y else y - anchorY).coerceIn(min(MIN, roomY), roomY)
        if (relative != null) {
            if (w / h > relative) h = w / relative else w = h * relative
            val scale = min(1f, min(roomX / w, roomY / h))
            w *= scale
            h *= scale
        }
        val newLeft = if (left) anchorX - w else anchorX
        val newTop = if (top) anchorY - h else anchorY
        return r.copy(left = newLeft, top = newTop, right = newLeft + w, bottom = newTop + h)
    }

    /**
     * Size of the largest upright rectangle with the original aspect ratio that fits inside the
     * image after rotating it by [degrees], so straightening leaves no empty corners.
     */
    fun straightenedSize(width: Int, height: Int, degrees: Float): Dimensions {
        val a = Math.toRadians(abs(degrees).toDouble())
        val c = cos(a)
        val s = sin(a)
        val scale = min(width / (width * c + height * s), height / (width * s + height * c))
        return Dimensions((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
    }
}
