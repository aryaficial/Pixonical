package com.mediastudio.image

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class Dimensions(val width: Int, val height: Int) {
    val pixels: Long get() = width.toLong() * height
    override fun toString() = "$width × $height"
}

object ResizeMath {
    const val MAX_SIDE = 16000

    val PRESETS = listOf(
        Dimensions(3840, 2160), Dimensions(2560, 1440), Dimensions(1920, 1080), Dimensions(1280, 720),
        Dimensions(1080, 1080), Dimensions(1080, 1920), Dimensions(800, 600), Dimensions(640, 480),
    )

    fun fromWidth(source: Dimensions, width: Int) =
        Dimensions(width, max(1, (width.toDouble() * source.height / source.width).roundToInt()))

    fun fromHeight(source: Dimensions, height: Int) =
        Dimensions(max(1, (height.toDouble() * source.width / source.height).roundToInt()), height)

    fun percent(source: Dimensions, percent: Double) = Dimensions(
        max(1, (source.width * percent / 100).roundToInt()),
        max(1, (source.height * percent / 100).roundToInt()),
    )

    /** Largest size with the source aspect ratio that fits inside [box]. */
    fun fit(source: Dimensions, box: Dimensions): Dimensions {
        val scale = min(box.width.toDouble() / source.width, box.height.toDouble() / source.height)
        return Dimensions(
            max(1, (source.width * scale).roundToInt()),
            max(1, (source.height * scale).roundToInt()),
        )
    }

    /** @return a message describing why the size is unusable, or null when it is valid. */
    fun problem(target: Dimensions, maxPixels: Int): String? = when {
        target.width < 1 || target.height < 1 -> "Width and height must be at least 1 pixel."
        target.width > MAX_SIDE || target.height > MAX_SIDE -> "Each side must be $MAX_SIDE pixels or less."
        target.pixels > maxPixels ->
            "$target is too large for this device (limit ${maxPixels / 1_000_000} MP)."
        else -> null
    }
}
