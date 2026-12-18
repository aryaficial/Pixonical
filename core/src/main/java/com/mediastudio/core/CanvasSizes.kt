package com.mediastudio.core

import kotlin.math.roundToLong

data class CanvasPreset(val group: String, val name: String, val width: Int, val height: Int, val note: String)

enum class CanvasUnit(val label: String, val perInch: Double?) {
    PIXELS("px", null),
    INCHES("in", 1.0),
    CENTIMETRES("cm", 2.54),
    MILLIMETRES("mm", 25.4),
}

/** A size in pixels, or the reason why there is none. */
data class CanvasSize(val width: Int = 0, val height: Int = 0, val error: String? = null)

object CanvasSizes {
    const val MIN_SIDE = 16
    const val MAX_SIDE = 8192

    private fun preset(group: String, name: String, width: Int, height: Int, note: String = "$width × $height") =
        CanvasPreset(group, name, width, height, note)

    val presets: List<CanvasPreset> = listOf(
        preset("Shapes", "Square", 2048, 2048),
        preset("Shapes", "Portrait", 1536, 2048),
        preset("Shapes", "Landscape", 2048, 1536),
        preset("Social", "Square post", 1080, 1080),
        preset("Social", "Portrait post", 1080, 1350),
        preset("Social", "Story", 1080, 1920),
        preset("Social", "Wide post", 1920, 1080),
        preset("Social", "Cover banner", 1500, 500),
        preset("Wallpaper", "Tall phone", 1440, 3200),
        preset("Wallpaper", "Desktop", 2560, 1440),
        preset("Photo and print", "4 × 6 in", 1200, 1800, "300 dpi"),
        preset("Photo and print", "5 × 7 in", 1500, 2100, "300 dpi"),
        preset("Photo and print", "8 × 10 in", 2400, 3000, "300 dpi"),
        preset("Photo and print", "A4", 2480, 3508, "300 dpi"),
        preset("Photo and print", "ID 35 × 45 mm", 413, 531, "300 dpi"),
    )

    private fun number(text: String): Double? =
        text.trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() && it > 0 }

    private fun check(width: Long, height: Long, maxPixels: Long): CanvasSize = when {
        width < MIN_SIDE || height < MIN_SIDE -> CanvasSize(error = "Each side needs at least $MIN_SIDE pixels.")
        width > MAX_SIDE || height > MAX_SIDE -> CanvasSize(error = "Each side can be at most $MAX_SIDE pixels.")
        width * height > maxPixels -> CanvasSize(
            error = "This is more than this phone can edit (${maxPixels / 1_000_000} megapixels).",
        )
        else -> CanvasSize(width.toInt(), height.toInt())
    }

    /** A size typed as width and height in a unit; [dpi] matters for physical units only. */
    fun custom(width: String, height: String, unit: CanvasUnit, dpi: Int, maxPixels: Long): CanvasSize {
        val w = number(width) ?: return CanvasSize(error = "Enter a width.")
        val h = number(height) ?: return CanvasSize(error = "Enter a height.")
        val scale = if (unit.perInch == null) 1.0 else dpi / unit.perInch
        // Very large numbers are capped before rounding so that they cannot overflow.
        return check((w * scale).coerceAtMost(1e9).roundToLong(), (h * scale).coerceAtMost(1e9).roundToLong(), maxPixels)
    }

    /** A size typed as a shape such as 4 : 5 and the length of its longer side. */
    fun ratio(width: String, height: String, longSide: String, maxPixels: Long): CanvasSize {
        val w = number(width) ?: return CanvasSize(error = "Enter both parts of the ratio.")
        val h = number(height) ?: return CanvasSize(error = "Enter both parts of the ratio.")
        val long = number(longSide)?.coerceAtMost(1e9) ?: return CanvasSize(error = "Enter the longer side in pixels.")
        val cw = if (w >= h) long else long * w / h
        val ch = if (h >= w) long else long * h / w
        return check(cw.roundToLong(), ch.roundToLong(), maxPixels)
    }
}
