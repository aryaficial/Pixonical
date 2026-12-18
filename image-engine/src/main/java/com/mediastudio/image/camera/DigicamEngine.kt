package com.mediastudio.image.camera

import com.mediastudio.image.studio.Parallel
import com.mediastudio.image.studio.Spatial
import java.util.Calendar
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Applies a [DigicamLook] to ARGB pixels. The input is never changed. The same code makes the live
 * preview and the saved photo; only the picture size differs.
 */
object DigicamEngine {
    private const val REFERENCE = 1600f

    /**
     * @param strength 0 returns the picture unchanged, 1 the full look.
     * @param date text of the date stamp, or null for none.
     * @param seed varies the noise between frames or photos.
     * @param compress re-encodes pixels as a JPEG of the given quality, at the sensor's size.
     */
    fun apply(
        source: IntArray, width: Int, height: Int, look: DigicamLook,
        strength: Float = 1f, date: String? = null, seed: Int = 1,
        stampColour: Stamp? = null, stampCorner: Int = 0,
        compress: ((pixels: IntArray, width: Int, height: Int, quality: Int) -> Unit)? = null,
    ): IntArray {
        require(source.size >= width * height) { "Picture is smaller than its size says" }
        val amount = strength.coerceIn(0f, 1f)
        val out = if (amount <= 0f) source.copyOf(width * height) else {
            // A weaker look also compresses less.
            val quality = (100 - (100 - look.jpeg) * amount).roundToInt()
            val styled = render(source, width, height, look, seed) { p, w, h ->
                if (compress != null && quality < 100) compress(p, w, h, quality)
            }
            if (amount < 1f) blend(source, styled, amount)
            styled
        }
        if (date != null) {
            val colour = stampColour ?: if (look.stamp == Stamp.NONE) Stamp.ORANGE else look.stamp
            DateStamp.draw(out, width, height, date, colour, stampCorner)
        }
        return out
    }

    private fun render(
        source: IntArray, width: Int, height: Int, raw: DigicamLook, seed: Int,
        encode: (IntArray, Int, Int) -> Unit,
    ): IntArray {
        val look = raw.tamed()
        // A small sensor: work at its resolution, then enlarge.
        val long = max(width, height)
        val reduce = look.resolution in 1 until long
        val w = if (reduce) max(2, (width.toLong() * look.resolution / long).toInt()) else width
        val h = if (reduce) max(2, (height.toLong() * look.resolution / long).toInt()) else height
        var p = if (reduce) shrink(source, width, height, w, h) else source.copyOf(width * height)
        val scale = max(w, h) / REFERENCE
        // Noise and halos belong to the sensor's pixels, so a reduced picture keeps them visible.
        val detail = if (reduce) max(scale, look.resolution / REFERENCE) else scale

        if (look.soften > 0f) {
            val soft = p.copyOf()
            Spatial.blur(soft, w, h, max(1, (2.2f * scale).roundToInt()))
            // Below one pixel the blur fades in rather than switching on.
            blend(p, soft, look.soften * min(1f, 2.2f * scale))
            p = soft
        }
        optics(p, w, h, look)?.let { p = it }
        colour(p, w, h, look)
        if (look.bloom > 0f) bloom(p, w, h, look.bloom)
        if (look.sharpen > 0f) sharpen(p, w, h, look.sharpen, look.halo * detail)
        if (look.noise > 0f || look.chroma > 0f || look.texture > 0f) noise(p, w, h, look, detail, seed)
        if (look.levels in 2..255) quantise(p, look.levels)
        encode(p, w, h)
        return if (reduce) enlarge(p, w, h, width, height, look.blocky) else p
    }

    /** [styled] becomes the mix of [original] and itself. */
    private fun blend(original: IntArray, styled: IntArray, amount: Float) {
        val k = (amount * 256).roundToInt()
        val j = 256 - k
        for (i in styled.indices) {
            val a = original[i]
            val b = styled[i]
            val r = (((a shr 16) and 255) * j + ((b shr 16) and 255) * k) shr 8
            val g = (((a shr 8) and 255) * j + ((b shr 8) and 255) * k) shr 8
            val bl = ((a and 255) * j + (b and 255) * k) shr 8
            styled[i] = (a and -0x1000000) or (r shl 16) or (g shl 8) or bl
        }
    }

    /** Area average, so that nothing aliases. */
    private fun shrink(src: IntArray, sw: Int, sh: Int, w: Int, h: Int): IntArray {
        val out = IntArray(w * h)
        val x0 = IntArray(w + 1) { (it.toLong() * sw / w).toInt() }
        Parallel.rows(h) { from, to ->
            for (y in from until to) {
                val top = (y.toLong() * sh / h).toInt()
                val bottom = max(top + 1, ((y + 1).toLong() * sh / h).toInt())
                for (x in 0 until w) {
                    val right = max(x0[x] + 1, x0[x + 1])
                    var r = 0
                    var g = 0
                    var b = 0
                    for (sy in top until bottom) {
                        var i = sy * sw + x0[x]
                        for (sx in x0[x] until right) {
                            val c = src[i++]
                            r += (c shr 16) and 255
                            g += (c shr 8) and 255
                            b += c and 255
                        }
                    }
                    val n = (bottom - top) * (right - x0[x])
                    out[y * w + x] = (src[top * sw + x0[x]] and -0x1000000) or
                        ((r / n) shl 16) or ((g / n) shl 8) or (b / n)
                }
            }
        }
        return out
    }

    private fun enlarge(src: IntArray, sw: Int, sh: Int, w: Int, h: Int, blocky: Boolean): IntArray {
        val out = IntArray(w * h)
        if (blocky) {
            val xs = IntArray(w) { min(sw - 1, (it.toLong() * sw / w).toInt()) }
            Parallel.rows(h) { from, to ->
                for (y in from until to) {
                    val row = min(sh - 1, (y.toLong() * sh / h).toInt()) * sw
                    for (x in 0 until w) out[y * w + x] = src[row + xs[x]]
                }
            }
            return out
        }
        // Fixed point bilinear.
        val xa = IntArray(w)
        val xf = IntArray(w)
        for (x in 0 until w) {
            val f = ((x + 0.5f) * sw / w - 0.5f).coerceIn(0f, sw - 1f)
            xa[x] = f.toInt()
            xf[x] = ((f - xa[x]) * 256).toInt()
        }
        Parallel.rows(h) { from, to ->
            for (y in from until to) {
                val f = ((y + 0.5f) * sh / h - 0.5f).coerceIn(0f, sh - 1f)
                val ya = f.toInt()
                val yf = ((f - ya) * 256).toInt()
                val r0 = ya * sw
                val r1 = min(sh - 1, ya + 1) * sw
                for (x in 0 until w) {
                    val a = xa[x]
                    val b = min(sw - 1, a + 1)
                    val fx = xf[x]
                    out[y * w + x] = mix(mix(src[r0 + a], src[r0 + b], fx), mix(src[r1 + a], src[r1 + b], fx), yf)
                }
            }
        }
        return out
    }

    private fun mix(a: Int, b: Int, f: Int): Int {
        val j = 256 - f
        val rb = (((a and 0xFF00FF) * j + (b and 0xFF00FF) * f) ushr 8) and 0xFF00FF
        val g = (((a and 0x00FF00) * j + (b and 0x00FF00) * f) ushr 8) and 0x00FF00
        return (a and -0x1000000) or rb or g
    }

    /** Colour fringes, vignette and flash: everything that depends on the distance from the centre. */
    private fun optics(p: IntArray, w: Int, h: Int, look: DigicamLook): IntArray? {
        if (look.aberration <= 0f && look.vignette <= 0f && look.flash <= 0f) return null
        // Brightness by squared distance, 0 in the centre and 1 in the corners.
        val gain = IntArray(1025) { i ->
            val r2 = i / 1024f
            var k = 1f - look.vignette * 0.7f * r2 * sqrt(r2)
            if (look.flash > 0f) k *= 1f + look.flash * (0.55f * 0.7f * exp(-r2 * 3.2f) - 0.6f * r2 * 0.82f)
            (max(0f, k) * 256).roundToInt()
        }
        val out = IntArray(w * h)
        val cx = (w - 1) / 2f
        val cy = (h - 1) / 2f
        val norm = 1024f / max(1f, cx * cx + cy * cy)
        val shift = look.aberration * 0.006f
        Parallel.rows(h) { from, to ->
            for (y in from until to) {
                val dy = y - cy
                for (x in 0 until w) {
                    val dx = x - cx
                    val d2 = dx * dx + dy * dy
                    val c = p[y * w + x]
                    var r = (c shr 16) and 255
                    val g = (c shr 8) and 255
                    var b = c and 255
                    if (shift > 0f) {
                        // Red is magnified a little more than green, blue a little less.
                        val s = shift * d2 * norm / 1024f
                        r = channel(p, w, h, x - dx * s, y - dy * s, 16)
                        b = channel(p, w, h, x + dx * s, y + dy * s, 0)
                    }
                    val k = gain[min(1024, (d2 * norm).toInt())]
                    out[y * w + x] = (c and -0x1000000) or (min(255, (r * k) shr 8) shl 16) or
                        (min(255, (g * k) shr 8) shl 8) or min(255, (b * k) shr 8)
                }
            }
        }
        return out
    }

    private fun channel(p: IntArray, w: Int, h: Int, x: Float, y: Float, shift: Int): Int {
        val fx = x.coerceIn(0f, w - 1f)
        val fy = y.coerceIn(0f, h - 1f)
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(w - 1, x0 + 1)
        val y1 = min(h - 1, y0 + 1)
        val ax = ((fx - x0) * 256).toInt()
        val ay = ((fy - y0) * 256).toInt()
        fun at(xx: Int, yy: Int) = (p[yy * w + xx] shr shift) and 255
        val top = at(x0, y0) * (256 - ax) + at(x1, y0) * ax
        val bottom = at(x0, y1) * (256 - ax) + at(x1, y1) * ax
        return (top * (256 - ay) + bottom * ay) shr 16
    }

    /** Level, contrast and white balance tables; returns red, green and blue. */
    internal fun toneTables(look: DigicamLook): Array<IntArray> {
        val gains = floatArrayOf(
            1f + 0.2f * look.warmth + 0.07f * look.tint,
            1f - 0.13f * look.tint,
            1f - 0.2f * look.warmth + 0.07f * look.tint,
        )
        val exposure = 2f.pow(look.exposure)
        val black = look.black / 255f
        val span = max(0.2f, (look.white - look.black) / 255f)
        return Array(3) { c ->
            IntArray(256) { i ->
                var v = (i / 255f * gains[c] * exposure - black) / span
                v = v.coerceIn(0f, 1f)
                v = if (look.contrast >= 0f) v + look.contrast * 1.4f * (v * v * (3 - 2 * v) - v)
                else 0.5f + (v - 0.5f) * (1f + look.contrast)
                (v.coerceIn(0f, 1f) * 255).roundToInt()
            }
        }
    }

    /** Lift and split toning, applied after saturation so that monochrome looks can be toned. */
    internal fun finishTables(look: DigicamLook): Array<IntArray> {
        val shadows = intArrayOf(look.shadows.r, look.shadows.g, look.shadows.b)
        val highlights = intArrayOf(look.highlights.r, look.highlights.g, look.highlights.b)
        return Array(3) { c ->
            IntArray(256) { i ->
                val v = i / 255f
                val lifted = look.lift + v * (255 - look.lift)
                (lifted + shadows[c] * (1 - v) * (1 - v) + highlights[c] * v * v).roundToInt().coerceIn(0, 255)
            }
        }
    }

    private fun colour(p: IntArray, w: Int, h: Int, look: DigicamLook) {
        val (tr, tg, tb) = toneTables(look)
        val (fr, fg, fb) = finishTables(look)
        val base = ((1f + look.saturation) * 256).roundToInt().coerceAtLeast(0)
        val sky = (look.sky * 256).roundToInt()
        val foliage = (look.foliage * 256).roundToInt()
        val red = (look.redPop * 256).roundToInt()
        Parallel.rows(h) { from, to ->
            for (i in from * w until to * w) {
                val c = p[i]
                var r = tr[(c shr 16) and 255]
                var g = tg[(c shr 8) and 255]
                var b = tb[c and 255]
                var sat = base
                if (sky != 0) {
                    val blue = min(96, b - max(r, g))
                    if (blue > 0) {
                        sat += (sky * blue) / 192
                        r -= (sky * blue) shr 11
                    }
                }
                if (foliage != 0) {
                    val green = min(96, g - max(r, b))
                    if (green > 0) {
                        r += (foliage * green) shr 9
                        b -= (foliage * green) shr 10
                    }
                }
                if (red != 0) {
                    val warm = min(96, r - max(g, b))
                    if (warm > 0) sat += (red * warm) / 256
                }
                val l = (r * 77 + g * 150 + b * 29) shr 8
                r = l + (((r - l) * sat) shr 8)
                g = l + (((g - l) * sat) shr 8)
                b = l + (((b - l) * sat) shr 8)
                p[i] = (c and -0x1000000) or (fr[r.coerceIn(0, 255)] shl 16) or
                    (fg[g.coerceIn(0, 255)] shl 8) or fb[b.coerceIn(0, 255)]
            }
        }
    }

    /** Light spilling from bright areas, computed on a quarter size copy. */
    private fun bloom(p: IntArray, w: Int, h: Int, amount: Float) {
        val sw = max(2, w / 4)
        val sh = max(2, h / 4)
        val glow = shrink(p, w, h, sw, sh)
        for (i in glow.indices) {
            val c = glow[i]
            val r = (c shr 16) and 255
            val g = (c shr 8) and 255
            val b = c and 255
            val l = (r * 77 + g * 150 + b * 29) shr 8
            val k = max(0, l - 150) * 256 / 105
            glow[i] = -0x1000000 or (((r * k) shr 8) shl 16) or (((g * k) shr 8) shl 8) or ((b * k) shr 8)
        }
        Spatial.blur(glow, sw, sh, max(1, max(sw, sh) / 60))
        val spread = enlarge(glow, sw, sh, w, h, false)
        val k = (amount * 220).roundToInt()
        Parallel.rows(h) { from, to ->
            for (i in from * w until to * w) {
                val c = p[i]
                val s = spread[i]
                // Screen blending never overshoots.
                fun screen(shift: Int): Int {
                    val a = (c shr shift) and 255
                    val add = (((s shr shift) and 255) * k) shr 8
                    return a + (((255 - a) * add) / 255)
                }
                p[i] = (c and -0x1000000) or (screen(16) shl 16) or (screen(8) shl 8) or screen(0)
            }
        }
    }

    /** Unsharp masking on brightness, which leaves the halos of an eager in-camera processor. */
    private fun sharpen(p: IntArray, w: Int, h: Int, amount: Float, radius: Float) {
        val soft = p.copyOf()
        Spatial.blur(soft, w, h, max(1, radius.roundToInt()))
        val k = (amount * min(1f, max(0.35f, radius)) * 200).roundToInt()
        Parallel.rows(h) { from, to ->
            for (i in from * w until to * w) {
                val c = p[i]
                val s = soft[i]
                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val b = c and 255
                val d = (((r - ((s shr 16) and 255)) * 77 + (g - ((s shr 8) and 255)) * 150 +
                    (b - (s and 255)) * 29) * k) shr 16
                if (d != 0) {
                    p[i] = (c and -0x1000000) or ((r + d).coerceIn(0, 255) shl 16) or
                        ((g + d).coerceIn(0, 255) shl 8) or (b + d).coerceIn(0, 255)
                }
            }
        }
    }

    private fun hash(x: Int, y: Int, seed: Int): Int {
        var v = x * 374761393 + y * 668265263 + seed * 1442695041
        v = (v xor (v ushr 13)) * 1274126177
        return v xor (v ushr 16)
    }

    private fun noise(p: IntArray, w: Int, h: Int, look: DigicamLook, detail: Float, seed: Int) {
        val size = look.grain * detail
        // Grain finer than a pixel averages out in a small picture.
        val fade = if (size < 1f) sqrt(max(0.1f, size)) else 1f
        val cell = max(1f, size)
        val colourCell = cell * 2.2f
        val luma = IntArray(256) { l ->
            val dark = 1f - l / 255f
            val weight = (1f - look.shadowNoise) + look.shadowNoise * (0.25f + 1.5f * dark * dark)
            (look.noise * 42f * fade * weight).roundToInt()
        }
        val chroma = IntArray(256) { l ->
            val dark = 1f - l / 255f
            (look.chroma * 34f * fade * (0.35f + 1.1f * dark * dark)).roundToInt()
        }
        val texture = look.texture
        val clump = max(2, (cell * 2.8f).toInt())
        val dustCell = max(7, (cell * 5f).toInt())
        val body = IntArray(256) { l ->
            val lt = l / 255f
            (texture * 40f * fade * (0.35f + 6.4f * lt * (1f - lt))).roundToInt()
        }
        val xs = IntArray(w) { (it / cell).toInt() }
        val cs = IntArray(w) { (it / colourCell).toInt() }
        Parallel.rows(h) { from, to ->
            for (y in from until to) {
                val gy = (y / cell).toInt()
                val cy = (y / colourCell).toInt()
                for (x in 0 until w) {
                    val i = y * w + x
                    val c = p[i]
                    var r = (c shr 16) and 255
                    var g = (c shr 8) and 255
                    var b = c and 255
                    val l = (r * 77 + g * 150 + b * 29) shr 8
                    val n = hash(xs[x], gy, seed)
                    // The sum of two bytes gives a gentler spread than one.
                    var d = (((n and 255) + ((n shr 8) and 255) - 255) * luma[l]) shr 8
                    if (texture > 0f) {
                        // Clumpy grain, strongest in the midtones, and a sparse speck of dust now and then.
                        val k = hash(x / clump, y / clump, seed + 47)
                        d += ((((k and 255) - 128) * body[l]) shr 8) + (((n and 255) + ((n shr 8) and 255) - 255) * body[l] shr 10)
                        val dust = hash(x / dustCell, y / dustCell, seed + 61)
                        if ((dust and 0xFFFF) > 65400 && abs(x % dustCell - dustCell / 2) < size && abs(y % dustCell - dustCell / 2) < size) {
                            d += if (((dust shr 16) and 1) == 0) 70 else -90
                        }
                    }
                    r += d
                    g += d
                    b += d
                    val ca = chroma[l]
                    if (ca != 0) {
                        val m = hash(cs[x], cy, seed + 17)
                        val u = (((m and 255) - 128) * ca) shr 7
                        val v = ((((m shr 8) and 255) - 128) * ca) shr 7
                        r += u
                        g -= (u + v) shr 1
                        b += v
                    }
                    p[i] = (c and -0x1000000) or (r.coerceIn(0, 255) shl 16) or
                        (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
                }
            }
        }
    }

    private fun quantise(p: IntArray, levels: Int) {
        val table = IntArray(256) { (((it * (levels - 1) + 127) / 255) * 255) / (levels - 1) }
        for (i in p.indices) {
            val c = p[i]
            p[i] = (c and -0x1000000) or (table[(c shr 16) and 255] shl 16) or
                (table[(c shr 8) and 255] shl 8) or table[c and 255]
        }
    }
}

/** The orange seven segment date of a compact camera, drawn straight into the pixels. */
object DateStamp {
    /** For example '26 11 30. */
    fun text(millis: Long, format: StampFormat = StampFormat.YEAR_FIRST): String {
        val c = Calendar.getInstance().apply { timeInMillis = millis }
        fun two(v: Int) = v.toString().padStart(2, '0')
        val y = two(c.get(Calendar.YEAR) % 100)
        val m = two(c.get(Calendar.MONTH) + 1)
        val d = two(c.get(Calendar.DAY_OF_MONTH))
        val hh = two(c.get(Calendar.HOUR_OF_DAY))
        val mm = two(c.get(Calendar.MINUTE))
        return when (format) {
            StampFormat.YEAR_FIRST -> "'$y $m $d"
            StampFormat.DAY_FIRST -> "$d $m '$y"
            StampFormat.MONTH_FIRST -> "$m $d '$y"
            StampFormat.ISO -> "${c.get(Calendar.YEAR)}-$m-$d"
            StampFormat.DOTTED -> "$d.$m.${c.get(Calendar.YEAR)}"
            StampFormat.SLASH -> "$m/$d/${c.get(Calendar.YEAR)}"
            StampFormat.TIME -> "$hh:$mm"
            StampFormat.YEAR_TIME -> "'$y $m $d $hh:$mm"
            StampFormat.ISO_TIME -> "${c.get(Calendar.YEAR)}-$m-$d $hh:$mm"
        }
    }

    // Segments a to g as x0, y0, x1, y1 in a cell 0.5 wide and 1 high.
    private val SEGMENTS = arrayOf(
        floatArrayOf(0.08f, 0f, 0.42f, 0f), floatArrayOf(0.5f, 0.07f, 0.5f, 0.43f),
        floatArrayOf(0.5f, 0.57f, 0.5f, 0.93f), floatArrayOf(0.08f, 1f, 0.42f, 1f),
        floatArrayOf(0f, 0.57f, 0f, 0.93f), floatArrayOf(0f, 0.07f, 0f, 0.43f),
        floatArrayOf(0.08f, 0.5f, 0.42f, 0.5f),
    )
    private val DIGITS = intArrayOf(0x3F, 0x06, 0x5B, 0x4F, 0x66, 0x6D, 0x7D, 0x07, 0x7F, 0x6F)

    private fun advance(c: Char) = when (c) {
        ' ' -> 0.42f
        ':' -> 0.34f
        '\'' -> 0.28f
        else -> 0.78f
    }

    /** [corner]: 0 bottom right, 1 bottom left, 2 top right, 3 top left, 4 bottom middle, 5 top middle. */
    fun draw(p: IntArray, w: Int, h: Int, text: String, stamp: Stamp, corner: Int = 0) {
        val colour = when (stamp) {
            Stamp.NONE -> return
            Stamp.ORANGE -> 0xFF9A1F
            Stamp.YELLOW -> 0xFFE14A
            Stamp.RED -> 0xFF4B2E
            Stamp.WHITE -> 0xF4F4EE
            Stamp.GREEN -> 0x5BFF7A
            Stamp.CYAN -> 0x4FE3FF
            Stamp.PINK -> 0xFF6FC8
        }
        if (text.any { it == '-' || it == '.' || it == '/' }) {
            drawPixel(p, w, h, text, colour, corner)
            return
        }
        val size = max(7f, min(w, h) * 0.036f)
        val total = text.sumOf { advance(it).toDouble() }.toFloat() * size
        var x = when (corner) {
            1, 3 -> size * 0.9f
            4, 5 -> (w - total) / 2f
            else -> w - total - size * 0.9f
        }
        val y = if (corner == 2 || corner == 3 || corner == 5) size * 0.9f else h - size * 1.9f
        if (x < 0 || y < 0) return
        for (c in text) {
            if (c.isDigit()) {
                val bits = DIGITS[c - '0']
                for (s in 0 until 7) if (bits and (1 shl s) != 0) segment(p, w, h, x, y, size, SEGMENTS[s], colour)
            } else if (c == '\'') {
                segment(p, w, h, x, y, size, floatArrayOf(0.1f, 0f, 0.05f, 0.26f), colour)
            } else if (c == ':') {
                segment(p, w, h, x, y, size, floatArrayOf(0.14f, 0.3f, 0.14f, 0.33f), colour)
                segment(p, w, h, x, y, size, floatArrayOf(0.14f, 0.68f, 0.14f, 0.71f), colour)
            }
            x += advance(c) * size
        }
    }

    // A 5 by 7 pixel face for the plain styles; each row is five bits.
    private val PIXEL_FACE = mapOf(
        '0' to intArrayOf(14, 17, 19, 21, 25, 17, 14), '1' to intArrayOf(4, 12, 4, 4, 4, 4, 14),
        '2' to intArrayOf(14, 17, 1, 2, 4, 8, 31), '3' to intArrayOf(31, 2, 4, 2, 1, 17, 14),
        '4' to intArrayOf(2, 6, 10, 18, 31, 2, 2), '5' to intArrayOf(31, 16, 30, 1, 1, 17, 14),
        '6' to intArrayOf(6, 8, 16, 30, 17, 17, 14), '7' to intArrayOf(31, 1, 2, 4, 8, 8, 8),
        '8' to intArrayOf(14, 17, 17, 14, 17, 17, 14), '9' to intArrayOf(14, 17, 17, 15, 1, 2, 12),
        '-' to intArrayOf(0, 0, 0, 31, 0, 0, 0), '.' to intArrayOf(0, 0, 0, 0, 0, 12, 12),
        '/' to intArrayOf(1, 1, 2, 4, 8, 16, 16), ':' to intArrayOf(0, 12, 12, 0, 12, 12, 0),
        ' ' to intArrayOf(0, 0, 0, 0, 0, 0, 0),
    )

    /** Chunky pixel text with a soft dark edge, readable on any picture. */
    private fun drawPixel(p: IntArray, w: Int, h: Int, text: String, colour: Int, corner: Int) {
        val cell = max(1f, min(w, h) * 0.0065f)
        val glyphW = 6 * cell
        val total = text.length * glyphW
        val margin = cell * 8
        val x0 = when (corner) {
            1, 3 -> margin
            4, 5 -> (w - total) / 2f
            else -> w - total - margin
        }
        val y0 = if (corner == 2 || corner == 3 || corner == 5) margin else h - 7 * cell - margin
        if (x0 < 0 || y0 < 0) return
        fun plot(px: Float, py: Float, rgb: Int, alpha: Float) {
            val xs = px.toInt()
            val ys = py.toInt()
            val side = max(1, cell.roundToInt())
            for (yy in ys until min(h, ys + side)) for (xx in xs until min(w, xs + side)) {
                if (xx < 0 || yy < 0) continue
                val i = yy * w + xx
                val c = p[i]
                fun over(shift: Int): Int {
                    val under = (c shr shift) and 255
                    return (under + (((rgb shr shift) and 255) - under) * alpha).roundToInt()
                }
                p[i] = (c and -0x1000000) or (over(16) shl 16) or (over(8) shl 8) or over(0)
            }
        }
        text.forEachIndexed { index, ch ->
            val rows = PIXEL_FACE[ch] ?: return@forEachIndexed
            val gx = x0 + index * glyphW
            for (pass in 0..1) for (r in 0 until 7) for (col in 0 until 5) {
                if (rows[r] and (1 shl (4 - col)) == 0) continue
                if (pass == 0) plot(gx + col * cell + cell * 0.7f, y0 + r * cell + cell * 0.7f, 0x000000, 0.55f)
                else plot(gx + col * cell, y0 + r * cell, colour, 1f)
            }
        }
    }

    private fun segment(p: IntArray, w: Int, h: Int, ox: Float, oy: Float, size: Float, s: FloatArray, colour: Int) {
        // The digits lean to the right.
        val ax = ox + (s[0] + (1 - s[1]) * 0.1f) * size
        val ay = oy + s[1] * size
        val bx = ox + (s[2] + (1 - s[3]) * 0.1f) * size
        val by = oy + s[3] * size
        val half = size * 0.065f
        val glow = size * 0.17f
        val lengthSquared = max(1e-6f, (bx - ax) * (bx - ax) + (by - ay) * (by - ay))
        for (y in max(0, (min(ay, by) - glow).toInt())..min(h - 1, (max(ay, by) + glow).toInt() + 1)) {
            for (x in max(0, (min(ax, bx) - glow).toInt())..min(w - 1, (max(ax, bx) + glow).toInt() + 1)) {
                val t = (((x - ax) * (bx - ax) + (y - ay) * (by - ay)) / lengthSquared).coerceIn(0f, 1f)
                val dx = x - ax - t * (bx - ax)
                val dy = y - ay - t * (by - ay)
                val d = sqrt(dx * dx + dy * dy)
                val core = (half + 0.5f - d).coerceIn(0f, 1f)
                val halo = if (d < glow) 0.35f * (1f - abs(d) / glow) else 0f
                val a = max(core * 0.96f, halo)
                if (a <= 0f) continue
                val i = y * w + x
                val c = p[i]
                fun over(shift: Int): Int {
                    val under = (c shr shift) and 255
                    return (under + (((colour shr shift) and 255) - under) * a).roundToInt()
                }
                p[i] = (c and -0x1000000) or (over(16) shl 16) or (over(8) shl 8) or over(0)
            }
        }
    }
}
