package com.mediastudio.image.fx

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** How the picture is cut into cells. */
enum class PixelStyle(val label: String) {
    BLOCKS("Blocks"), MOSAIC("Mosaic"), DOTS("Dots"), BRICKS("Bricks");

    companion object {
        fun of(index: Int) = entries[index.coerceIn(0, entries.lastIndex)]
    }
}

/** How colours are reduced and spread across the cells. */
enum class DitherKind(val label: String) {
    NONE("None"), BAYER("Ordered"), FLOYD("Floyd"), ATKINSON("Atkinson"), NOISE("Noise");

    companion object {
        fun of(index: Int) = entries[index.coerceIn(0, entries.lastIndex)]
    }
}

/** Limited colour sets. [FULL] keeps every colour. */
enum class PixelPalette(val label: String, val colors: IntArray) {
    FULL("Full colour", intArrayOf()),
    GAMEBOY("Handheld", intArrayOf(0xFF0F380F.toInt(), 0xFF306230.toInt(), 0xFF8BAC0F.toInt(), 0xFF9BBC0F.toInt())),
    CGA("CGA", intArrayOf(0xFF000000.toInt(), 0xFF55FFFF.toInt(), 0xFFFF55FF.toInt(), 0xFFFFFFFF.toInt())),
    SEPIA("Sepia", intArrayOf(0xFF2B1B10.toInt(), 0xFF6B4A2F.toInt(), 0xFFB68B5B.toInt(), 0xFFF1DDB4.toInt())),
    INK("1-bit", intArrayOf(0xFF1E1B3A.toInt(), 0xFFF2F0E4.toInt())),
    MONO("Grey", intArrayOf(0xFF000000.toInt(), 0xFF555555.toInt(), 0xFFAAAAAA.toInt(), 0xFFFFFFFF.toInt())),
    SUNSET("Sunset", intArrayOf(0xFF2B1055.toInt(), 0xFF7597DE.toInt(), 0xFFD66A8C.toInt(), 0xFFFFC38A.toInt(), 0xFFFFF1D6.toInt()));

    companion object {
        fun of(index: Int) = entries[index.coerceIn(0, entries.lastIndex)]
    }
}

data class PixelParams(
    val style: PixelStyle = PixelStyle.BLOCKS,
    /** Cell size in pixels. */
    val cell: Int = 12,
    /** Space between cells, 0..1 of the cell. */
    val gap: Float = 0f,
    val palette: PixelPalette = PixelPalette.FULL,
    /** Colours per channel when the palette is [PixelPalette.FULL]; 0 keeps them all. */
    val levels: Int = 0,
    val dither: DitherKind = DitherKind.NONE,
    /** How hard the dithering pushes, 0..1. */
    val spread: Float = 0.7f,
    val seed: Int = 1,
)

/** Pixelation, mosaic tiles, dot and brick cells, colour reduction and dithering. */
object PixelArt {
    private val BAYER4 = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    fun apply(p: IntArray, w: Int, h: Int, params: PixelParams) {
        val cell = params.cell.coerceAtLeast(1)
        if (w < 2 || h < 2) return
        val cols = (w + cell - 1) / cell
        val rows = (h + cell - 1) / cell
        val grid = average(p, w, h, cell, cols, rows)
        reduce(grid, cols, rows, params)
        paint(p, w, h, cell, cols, rows, grid, params)
    }

    /** One average colour for every cell. */
    private fun average(p: IntArray, w: Int, h: Int, cell: Int, cols: Int, rows: Int): IntArray {
        val grid = IntArray(cols * rows)
        Px.rows(rows) { from, to ->
            for (j in from until to) for (i in 0 until cols) {
                val x0 = i * cell
                val y0 = j * cell
                val x1 = min(w, x0 + cell)
                val y1 = min(h, y0 + cell)
                var a = 0L; var r = 0L; var g = 0L; var b = 0L
                for (y in y0 until y1) for (x in x0 until x1) {
                    val c = p[y * w + x]
                    val alpha = Px.a(c)
                    a += alpha; r += Px.r(c) * alpha; g += Px.g(c) * alpha; b += Px.b(c) * alpha
                }
                val n = (x1 - x0) * (y1 - y0)
                grid[j * cols + i] = if (a == 0L) 0 else Px.pack((a / n).toInt(), (r / a).toInt(), (g / a).toInt(), (b / a).toInt())
            }
        }
        return grid
    }

    private fun nearest(colors: IntArray, r: Float, g: Float, b: Float): Int {
        var best = colors[0]
        var bestDistance = Float.MAX_VALUE
        for (c in colors) {
            val dr = Px.r(c) - r; val dg = Px.g(c) - g; val db = Px.b(c) - b
            val d = dr * dr * 0.3f + dg * dg * 0.59f + db * db * 0.11f
            if (d < bestDistance) { bestDistance = d; best = c }
        }
        return best
    }

    /** Palette and levels with the chosen dithering, on the small grid of cells. */
    private fun reduce(grid: IntArray, cols: Int, rows: Int, params: PixelParams) {
        val colors = params.palette.colors
        val limited = colors.isNotEmpty()
        val levels = params.levels
        if (!limited && levels < 2) return
        val spread = params.spread.coerceIn(0f, 1f)
        val steps = if (limited) 0 else levels.coerceIn(2, 16)

        fun quantise(r: Float, g: Float, b: Float, a: Int): Int {
            if (limited) {
                val c = nearest(colors, r, g, b)
                return Px.pack(a, Px.r(c), Px.g(c), Px.b(c))
            }
            val k = steps - 1f
            fun q(v: Float) = ((v.coerceIn(0f, 255f) / 255f * k).roundToInt() / k * 255f).roundToInt()
            return Px.pack(a, q(r), q(g), q(b))
        }

        // How far apart the palette steps are, so that dithering noise matches them.
        val step = if (limited) 255f / max(1, colors.size - 1) else 255f / (steps - 1f)
        when (params.dither) {
            DitherKind.NONE -> for (i in grid.indices) {
                val c = grid[i]
                grid[i] = quantise(Px.r(c).toFloat(), Px.g(c).toFloat(), Px.b(c).toFloat(), Px.a(c))
            }
            DitherKind.BAYER, DitherKind.NOISE -> for (j in 0 until rows) for (i in 0 until cols) {
                val c = grid[j * cols + i]
                val t = if (params.dither == DitherKind.BAYER) (BAYER4[(j and 3) * 4 + (i and 3)] + 0.5f) / 16f - 0.5f
                else Px.hash(i, j, params.seed) - 0.5f
                val push = t * step * spread * 1.2f
                grid[j * cols + i] = quantise(Px.r(c) + push, Px.g(c) + push, Px.b(c) + push, Px.a(c))
            }
            DitherKind.FLOYD, DitherKind.ATKINSON -> {
                val er = FloatArray(cols * rows); val eg = FloatArray(cols * rows); val eb = FloatArray(cols * rows)
                val atkinson = params.dither == DitherKind.ATKINSON
                for (j in 0 until rows) for (i in 0 until cols) {
                    val idx = j * cols + i
                    val c = grid[idx]
                    val r = Px.r(c) + er[idx]; val g = Px.g(c) + eg[idx]; val b = Px.b(c) + eb[idx]
                    val out = quantise(r, g, b, Px.a(c))
                    grid[idx] = out
                    val dr = (r - Px.r(out)) * spread; val dg = (g - Px.g(out)) * spread; val db = (b - Px.b(out)) * spread
                    fun give(x: Int, y: Int, share: Float) {
                        if (x < 0 || x >= cols || y >= rows) return
                        val k = y * cols + x
                        er[k] += dr * share; eg[k] += dg * share; eb[k] += db * share
                    }
                    if (atkinson) {
                        val s = 1f / 8f
                        give(i + 1, j, s); give(i + 2, j, s)
                        give(i - 1, j + 1, s); give(i, j + 1, s); give(i + 1, j + 1, s); give(i, j + 2, s)
                    } else {
                        give(i + 1, j, 7f / 16f); give(i - 1, j + 1, 3f / 16f)
                        give(i, j + 1, 5f / 16f); give(i + 1, j + 1, 1f / 16f)
                    }
                }
            }
        }
    }

    private fun paint(p: IntArray, w: Int, h: Int, cell: Int, cols: Int, rows: Int, grid: IntArray, params: PixelParams) {
        val gap = (params.gap.coerceIn(0f, 0.9f) * cell)
        val mosaic = params.style
        val half = cell / 2f
        Px.rows(h) { from, to ->
            for (y in from until to) {
                val j = y / cell
                val ly = y - j * cell
                for (x in 0 until w) {
                    var i = x / cell
                    var lx = x - i * cell
                    var jj = j
                    if (mosaic == PixelStyle.BRICKS) {
                        // Alternate rows slide half a brick.
                        val shifted = x + if (j % 2 == 1) cell / 2 else 0
                        i = (shifted / cell).coerceAtMost(cols)
                        lx = shifted - i * cell
                        jj = j
                    }
                    val sample = grid[jj * cols + min(cols - 1, i)]
                    var out = sample
                    when (mosaic) {
                        PixelStyle.BLOCKS -> if (gap > 0f && (lx < gap / 2 || ly < gap / 2)) out = darker(sample, 0.55f)
                        PixelStyle.MOSAIC, PixelStyle.BRICKS -> {
                            val edge = max(1f, gap)
                            val near = min(min(lx, cell - 1 - lx), min(ly, cell - 1 - ly))
                            out = when {
                                near < edge * 0.5f -> darker(sample, 0.45f)
                                // A slight bevel: the top left of every tile is lighter, the bottom right darker.
                                lx + ly < cell * 0.5f && near < cell * 0.18f -> lighter(sample, 0.12f)
                                lx + ly > cell * 1.5f && near < cell * 0.18f -> darker(sample, 0.88f)
                                else -> sample
                            }
                        }
                        PixelStyle.DOTS -> {
                            val dx = lx + 0.5f - half
                            val dy = ly + 0.5f - half
                            val l = Px.luma(sample) / 255f
                            val radius = half * (0.55f + 0.45f * l) * (1f - params.gap.coerceIn(0f, 0.9f) * 0.5f)
                            out = if (sqrt(dx * dx + dy * dy) <= radius) sample else darker(sample, 0.12f)
                        }
                    }
                    p[y * w + x] = out
                }
            }
        }
    }

    private fun darker(c: Int, k: Float) = Px.pack(Px.a(c), (Px.r(c) * k).toInt(), (Px.g(c) * k).toInt(), (Px.b(c) * k).toInt())
    private fun lighter(c: Int, k: Float) = Px.pack(
        Px.a(c), Px.r(c) + ((255 - Px.r(c)) * k).toInt(), Px.g(c) + ((255 - Px.g(c)) * k).toInt(), Px.b(c) + ((255 - Px.b(c)) * k).toInt(),
    )
}
