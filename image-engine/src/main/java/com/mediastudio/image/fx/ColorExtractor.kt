package com.mediastudio.image.fx

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** One colour of a palette taken from a picture. [share] is how much of the picture it stands for (0..1). */
data class PaletteColor(val argb: Int, val share: Float) {
    val hex: String get() = ColorExtractor.hex(argb)
    val rgb: String get() = "rgb(${Px.r(argb)}, ${Px.g(argb)}, ${Px.b(argb)})"

    /** Black or white, whichever reads better on this colour. */
    val onColor: Int get() = if (Px.luma(argb) > 150) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
}

/** Finds the main colours of a picture (median cut) so that they can be reused as a palette. */
object ColorExtractor {
    private class Entry(val r: Int, val g: Int, val b: Int, val n: Int)

    private class Box(val items: List<Entry>) {
        val total = items.sumOf { it.n }
        private val rangeR = items.maxOf { it.r } - items.minOf { it.r }
        private val rangeG = items.maxOf { it.g } - items.minOf { it.g }
        private val rangeB = items.maxOf { it.b } - items.minOf { it.b }
        val longest = max(rangeR, max(rangeG, rangeB))

        /** Cuts across the widest colour channel so that both halves hold about the same number of pixels. */
        fun split(): Pair<Box, Box> {
            val sorted = when (longest) {
                rangeR -> items.sortedBy { it.r }
                rangeG -> items.sortedBy { it.g }
                else -> items.sortedBy { it.b }
            }
            var run = 0
            var cut = 1
            for ((i, e) in sorted.withIndex()) {
                run += e.n
                cut = i + 1
                if (run >= total / 2) break
            }
            cut = cut.coerceIn(1, sorted.size - 1)
            return Box(sorted.subList(0, cut)) to Box(sorted.subList(cut, sorted.size))
        }

        fun colour(seen: Int): PaletteColor {
            var r = 0L; var g = 0L; var b = 0L
            for (e in items) { r += e.r.toLong() * e.n; g += e.g.toLong() * e.n; b += e.b.toLong() * e.n }
            val n = max(1L, total.toLong())
            return PaletteColor(Px.pack(255, (r / n).toInt(), (g / n).toInt(), (b / n).toInt()), total / seen.toFloat())
        }
    }

    /**
     * Up to [count] colours of the picture, the most common first. Nearly identical colours are merged, so a
     * plain picture may give fewer. Transparent pixels are ignored.
     */
    fun extract(pixels: IntArray, width: Int, height: Int, count: Int = 6): List<PaletteColor> {
        val wanted = count.coerceIn(1, 16)
        val total = width.toLong() * height
        if (total <= 0 || pixels.isEmpty()) return emptyList()
        val stride = max(1, (total / 40_000).toInt())
        // A histogram with 5 bits per channel keeps the work small.
        val histogram = HashMap<Int, Int>()
        var seen = 0
        var i = 0
        while (i < min(pixels.size.toLong(), total).toInt()) {
            val c = pixels[i]
            if (Px.a(c) > 24) {
                val key = ((Px.r(c) shr 3) shl 10) or ((Px.g(c) shr 3) shl 5) or (Px.b(c) shr 3)
                histogram[key] = (histogram[key] ?: 0) + 1
                seen++
            }
            i += stride
        }
        if (seen == 0) return emptyList()
        val entries = histogram.map { (k, n) ->
            Entry(((k shr 10) and 31) * 8 + 4, ((k shr 5) and 31) * 8 + 4, (k and 31) * 8 + 4, n)
        }
        val boxes = ArrayList<Box>()
        boxes.add(Box(entries))
        while (boxes.size < wanted * 2) {
            val box = boxes.filter { it.items.size > 1 && it.longest >= 8 }.maxByOrNull { it.total.toLong() * (it.longest + 1) } ?: break
            boxes.remove(box)
            val (a, b) = box.split()
            boxes.add(a)
            boxes.add(b)
        }
        val ranked = boxes.map { it.colour(seen) }.sortedByDescending { it.share }
        // Merge colours which are too close to tell apart, then keep the most common.
        val kept = ArrayList<PaletteColor>()
        for (c in ranked) {
            val twin = kept.indexOfFirst { distance(it.argb, c.argb) < 24 }
            if (twin >= 0) kept[twin] = PaletteColor(kept[twin].argb, kept[twin].share + c.share) else kept.add(c)
        }
        return kept.sortedByDescending { it.share }.take(wanted)
    }

    private fun distance(a: Int, b: Int) =
        (abs(Px.r(a) - Px.r(b)) + abs(Px.g(a) - Px.g(b)) + abs(Px.b(a) - Px.b(b))) / 2

    /** The colour as "#RRGGBB". */
    fun hex(argb: Int) = "#%02X%02X%02X".format(Px.r(argb), Px.g(argb), Px.b(argb))

    /** Reads "#RGB", "#RRGGBB" or "RRGGBB"; null when it is not a colour. */
    fun parse(text: String): Int? {
        var t = text.trim().removePrefix("#")
        if (t.length == 3) t = t.map { "$it$it" }.joinToString("")
        if (t.length != 6) return null
        val v = t.toIntOrNull(16) ?: return null
        return 0xFF000000.toInt() or v
    }
}
