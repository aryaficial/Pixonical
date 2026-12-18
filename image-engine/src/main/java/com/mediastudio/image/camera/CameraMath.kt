package com.mediastudio.image.camera

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Labels are width to height with the phone held upright; [flat] shapes are always wider than tall. */
enum class CameraShape(val label: String, val long: Int, val short: Int, val flat: Boolean = false) {
    CLASSIC("3:4", 4, 3),
    SQUARE("1:1", 1, 1),
    WIDE("9:16", 16, 9),
    FILM("2:3", 3, 2),
    CINEMA("16:9", 16, 9, flat = true),
}

data class Box(val x: Int, val y: Int, val width: Int, val height: Int)

class Frame(val pixels: IntArray, val width: Int, val height: Int)

data class OutputSize(val id: String, val label: String, val maxPixels: Int)

object CameraMath {
    /** The largest centred part of a picture with this shape; it keeps the picture's orientation. */
    fun crop(width: Int, height: Int, shape: CameraShape): Box {
        val landscape = shape.flat || width >= height
        val rw = if (landscape) shape.long else shape.short
        val rh = if (landscape) shape.short else shape.long
        var w = width
        var h = (width.toLong() * rh / rw).toInt()
        if (h > height) {
            h = height
            w = (height.toLong() * rw / rh).toInt()
        }
        w = max(1, w)
        h = max(1, h)
        return Box((width - w) / 2, (height - h) / 2, w, h)
    }

    /**
     * Turns a sensor frame upright, optionally mirrors it, crops it to [shape] and limits its long
     * side to [maxLong], all in one pass. [stride] is the row length of [source] in pixels.
     */
    fun orient(
        source: IntArray, stride: Int, width: Int, height: Int, degrees: Int, mirror: Boolean,
        shape: CameraShape, maxLong: Int, reuse: IntArray? = null,
    ): Frame {
        val turn = ((degrees % 360) + 360) % 360
        val sideways = turn == 90 || turn == 270
        val uw = if (sideways) height else width
        val uh = if (sideways) width else height
        val box = crop(uw, uh, shape)
        val long = max(box.width, box.height)
        val scale = if (long > maxLong) maxLong.toFloat() / long else 1f
        val w = max(1, (box.width * scale).roundToInt())
        val h = max(1, (box.height * scale).roundToInt())
        val out = if (reuse != null && reuse.size == w * h) reuse else IntArray(w * h)
        val ux = IntArray(w) { x ->
            val u = box.x + min(box.width - 1, ((x + 0.5f) * box.width / w).toInt())
            if (mirror) uw - 1 - u else u
        }
        for (y in 0 until h) {
            val v = box.y + min(box.height - 1, ((y + 0.5f) * box.height / h).toInt())
            var o = y * w
            // Each rotation walks the source in a straight line.
            when (turn) {
                90 -> for (x in 0 until w) out[o++] = source[(height - 1 - ux[x]) * stride + v]
                180 -> {
                    val row = (height - 1 - v) * stride
                    for (x in 0 until w) out[o++] = source[row + width - 1 - ux[x]]
                }
                270 -> for (x in 0 until w) out[o++] = source[ux[x] * stride + width - 1 - v]
                else -> {
                    val row = v * stride
                    for (x in 0 until w) out[o++] = source[row + ux[x]]
                }
            }
        }
        return Frame(out, w, h)
    }

    /** Android's little endian RGBA bytes read as integers have red and blue the other way round. */
    fun swapRedBlue(pixels: IntArray) {
        for (i in pixels.indices) {
            val c = pixels[i]
            pixels[i] = (c and 0xFF00FF00.toInt()) or ((c and 0xFF) shl 16) or ((c ushr 16) and 0xFF)
        }
    }

    /** Zoom buttons worth showing for a camera that zooms between [min] and [max]. */
    fun zoomSteps(min: Float, max: Float): List<Float> {
        if (max < min * 1.2f) return emptyList()
        val steps = ArrayList<Float>()
        if (min < 0.95f) steps.add(min)
        for (z in floatArrayOf(1f, 2f, 4f, 8f)) if (z >= min && z <= max + 0.01f) steps.add(z)
        return if (steps.size < 2) listOf(min, max) else steps
    }

    /** The largest picture that can be developed in this much memory. */
    fun memoryPixels(maxHeapBytes: Long): Int =
        (maxHeapBytes / 40).coerceIn(2_000_000L, 24_000_000L).toInt()

    /** Output sizes for pictures of up to [sensorPixels], largest first. */
    fun outputSizes(sensorPixels: Int): List<OutputSize> {
        fun mp(pixels: Int): String {
            val m = pixels / 1_000_000f
            return if (m >= 10) "${m.roundToInt()} MP" else "${(m * 10).roundToInt() / 10f} MP"
        }
        val sizes = mutableListOf(OutputSize("full", "Full (${mp(sensorPixels)})", sensorPixels))
        for ((id, pixels) in listOf("5mp" to 5_000_000, "3mp" to 3_100_000, "1mp" to 1_300_000, "vga" to 307_200)) {
            if (pixels < sensorPixels * 0.9f) sizes.add(OutputSize(id, if (id == "vga") "VGA" else mp(pixels), pixels))
        }
        return sizes
    }

    /** Dimensions with at most [maxPixels], keeping the shape. */
    fun limit(width: Int, height: Int, maxPixels: Int): Pair<Int, Int> {
        val pixels = width.toLong() * height
        if (pixels <= maxPixels) return width to height
        val s = sqrt(maxPixels.toDouble() / pixels)
        return max(1, (width * s).toInt()) to max(1, (height * s).toInt())
    }
}
