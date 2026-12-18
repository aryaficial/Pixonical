package com.mediastudio.image.fx

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** A set of characters to draw a picture with. The order does not matter: they are ranked by how much ink they use. */
class AsciiSet(val id: Int, val name: String, val chars: String)

/** Turns pictures into text art, using any characters the person likes. */
object AsciiArt {
    const val CUSTOM = 6

    val sets = listOf(
        AsciiSet(0, "Classic", " .:-=+*#%@"),
        AsciiSet(1, "Blocks", " ░▒▓█"),
        AsciiSet(2, "Letters", "ABCDEFGHIJKLMNOPQRSTUVWXYZ"),
        AsciiSet(3, "Numbers", "0123456789"),
        AsciiSet(4, "Symbols", "·:;+=*#%&@$"),
        AsciiSet(5, "Binary", "01"),
        AsciiSet(CUSTOM, "Custom", ""),
    )

    /** Characters of a set; [custom] is used for the custom set and replaces an empty one with the classic ramp. */
    fun chars(setId: Int, custom: String): String {
        val text = if (setId == CUSTOM) custom.filter { !it.isISOControl() } else sets.getOrNull(setId)?.chars.orEmpty()
        return text.ifEmpty { sets[0].chars }
    }

    /** Draws [pixels] as characters, in place. [cell] is the height of one character in pixels. */
    fun apply(
        pixels: IntArray, w: Int, h: Int, cell: Int, chars: String,
        colour: Boolean = true, invert: Boolean = false, paper: Boolean = false, contrast: Float = 0.6f,
    ) {
        if (w < 4 || h < 4) return
        val cellH = max(4, cell)
        val cellW = max(2, (cellH * 0.55f).roundToInt())
        val cols = (w + cellW - 1) / cellW
        val rows = (h + cellH - 1) / cellH
        val ramp = ramp(chars, cellW, cellH)

        // Average colour and brightness of every cell.
        val average = IntArray(cols * rows)
        val light = FloatArray(cols * rows)
        for (j in 0 until rows) for (i in 0 until cols) {
            val x0 = i * cellW; val y0 = j * cellH
            val x1 = min(w, x0 + cellW); val y1 = min(h, y0 + cellH)
            var r = 0L; var g = 0L; var b = 0L; var n = 0
            for (y in y0 until y1) for (x in x0 until x1) {
                val c = pixels[y * w + x]
                r += Px.r(c); g += Px.g(c); b += Px.b(c); n++
            }
            n = max(1, n)
            val c = Px.pack(255, (r / n).toInt(), (g / n).toInt(), (b / n).toInt())
            average[j * cols + i] = c
            light[j * cols + i] = Px.luma(c) / 255f
        }
        // Stretch the brightness so that flat pictures still use the whole range of characters.
        val sorted = light.sortedArray()
        val lo = sorted[(sorted.size * 0.02f).toInt().coerceIn(0, sorted.size - 1)]
        val hi = sorted[(sorted.size * 0.98f).toInt().coerceIn(0, sorted.size - 1)]
        val span = max(0.05f, hi - lo)
        val stretch = contrast.coerceIn(0f, 1f)

        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val background = if (paper) 0xFFF4EFE4.toInt() else 0xFF0B0D10.toInt()
        canvas.drawColor(background)
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = cellW / 0.6f
        }
        val metrics = ink.fontMetrics
        val baseline = (cellH - (metrics.descent - metrics.ascent)) / 2f - metrics.ascent
        val text = CharArray(1)
        for (j in 0 until rows) for (i in 0 until cols) {
            val index = j * cols + i
            var l = (light[index] - lo) / span
            l = light[index] + (l.coerceIn(0f, 1f) - light[index]) * stretch
            // Dark ink on paper means more ink for darker cells.
            val dense = if (paper != invert) 1f - l else l
            val glyph = ramp[(dense.coerceIn(0f, 1f) * (ramp.size - 1)).roundToInt()]
            if (glyph == ' ') continue
            ink.color = if (colour) brighten(average[index], paper) else if (paper) 0xFF1B1B1B.toInt() else 0xFFE8F1E4.toInt()
            text[0] = glyph
            canvas.drawText(text, 0, 1, (i * cellW).toFloat(), j * cellH + baseline, ink)
        }
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        bitmap.recycle()
    }

    /** The picture as lines of text, [columns] characters wide. */
    fun toText(pixels: IntArray, w: Int, h: Int, columns: Int, chars: String, invert: Boolean = false): String {
        val cols = columns.coerceIn(8, 400)
        // Characters are about twice as tall as wide.
        val rows = max(1, (h.toFloat() / w * cols * 0.5f).roundToInt())
        val ramp = ramp(chars, 6, 10)
        val out = StringBuilder()
        for (j in 0 until rows) {
            for (i in 0 until cols) {
                val x0 = i * w / cols; val x1 = max(x0 + 1, (i + 1) * w / cols)
                val y0 = j * h / rows; val y1 = max(y0 + 1, (j + 1) * h / rows)
                var sum = 0L; var n = 0
                for (y in y0 until min(h, y1)) for (x in x0 until min(w, x1)) { sum += Px.luma(pixels[y * w + x]); n++ }
                val l = if (n == 0) 0f else sum / (n * 255f)
                val dense = if (invert) 1f - l else l
                out.append(ramp[(dense * (ramp.size - 1)).roundToInt().coerceIn(0, ramp.size - 1)])
            }
            out.append('\n')
        }
        return out.toString()
    }

    private fun brighten(c: Int, paper: Boolean): Int {
        // Light text on a dark page is lifted a little so that it stays readable; the reverse on paper.
        val k = if (paper) 0.8f else 1.25f
        return Px.pack(255, (Px.r(c) * k).toInt(), (Px.g(c) * k).toInt(), (Px.b(c) * k).toInt())
    }

    /** The characters, from the least to the most ink. */
    private fun ramp(chars: String, cellW: Int, cellH: Int): CharArray {
        val unique = chars.toList().distinct()
        if (unique.size <= 1) return (unique.ifEmpty { listOf(' ') } + listOf('#')).toCharArray()
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            textSize = cellW / 0.6f
        }
        val bitmap = Bitmap.createBitmap(max(2, cellW), max(2, cellH), Bitmap.Config.ALPHA_8)
        val canvas = Canvas(bitmap)
        val buffer = IntArray(bitmap.width * bitmap.height)
        val metrics = paint.fontMetrics
        val baseline = (cellH - (metrics.descent - metrics.ascent)) / 2f - metrics.ascent
        val inked = unique.map { ch ->
            bitmap.eraseColor(0)
            paint.color = -1
            canvas.drawText(charArrayOf(ch), 0, 1, 0f, baseline, paint)
            bitmap.getPixels(buffer, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            var total = 0L
            for (v in buffer) total += v ushr 24
            ch to total
        }
        bitmap.recycle()
        return inked.sortedBy { it.second }.map { it.first }.toCharArray()
    }
}
