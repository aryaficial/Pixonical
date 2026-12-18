package com.mediastudio.image.studio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class Effect(val label: String, val group: String, val defaultAmount: Float = 0.5f) {
    BLUR("Blur", "Soften", 0.3f), MOTION("Motion blur", "Soften", 0.4f), GLOW("Glow", "Soften"),
    DREAM("Dreamy", "Soften"), TILT("Tilt shift", "Soften"),
    GLITCH("Glitch", "Retro"), RGB("RGB split", "Retro"), VHS("VHS", "Retro"), SCANLINES("CRT", "Retro"),
    PIXELATE("Pixelate", "Retro", 0.3f), DITHER("1-bit", "Retro", 0.4f),
    LEAK("Light leak", "Light"), PRISM("Prism", "Light"), SPARKLE("Sparkles", "Light"), DUST("Dust", "Light"),
    HALFTONE("Halftone", "Art", 0.35f), POSTERIZE("Poster", "Art"), SKETCH("Sketch", "Art", 0.7f),
    NEON("Neon edges", "Art", 0.7f), EMBOSS("Emboss", "Art", 0.7f),
    MIRROR("Mirror", "Warp", 1f), KALEIDOSCOPE("Kaleidoscope", "Warp", 0.5f), SWIRL("Swirl", "Warp"),
    BULGE("Bulge", "Warp"), WAVE("Wave", "Warp"),
}

/**
 * One effect and its settings. [mode] picks a variant and [params] holds the extra sliders (each 0..1 unless
 * noted); what they mean is described next to each effect in [Effects.apply]. Missing values use the defaults.
 */
data class EffectUse(
    val effect: Effect,
    val amount: Float = effect.defaultAmount,
    val mode: Int = 0,
    val params: List<Float> = emptyList(),
    /** Custom characters for ASCII. */
    val text: String = "",
    /** Changes the random pattern. */
    val seed: Int = 1,
) {
    fun p(index: Int, fallback: Float): Float = params.getOrElse(index) { fallback }

    /** What the extra value at [index] is when it has not been set. */
    fun defaultParam(index: Int): Float = when (effect) {
        Effect.MOTION -> floatArrayOf(0f, 0.5f, 0.5f, 0.6f)
        Effect.VHS -> floatArrayOf(0.5f, 0.5f, 0.5f, 0.4f, 0.3f, 0.4f)
        Effect.PIXELATE -> floatArrayOf(0f, 0.7f, 0f, 0f, 0f)
        Effect.DITHER -> floatArrayOf(0f, 0.7f, 4f)
        else -> floatArrayOf()
    }.getOrElse(index) { 0f }

    /** A copy with one extra value changed; the values before it keep their defaults. */
    @Suppress("UNUSED_PARAMETER")
    fun with(index: Int, value: Float, fallback: Float = 0f): EffectUse {
        val list = ArrayList<Float>(params)
        while (list.size <= index) list.add(defaultParam(list.size))
        list[index] = value
        return copy(params = list)
    }
}

/** A stable pseudo random value in 0..1 for a grid position. */
internal fun noise(x: Int, y: Int, seed: Int = 0): Float {
    var h = x * 374761393 + y * 668265263 + seed * 1442695041
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
}

private fun red(p: Int) = (p shr 16) and 255
private fun green(p: Int) = (p shr 8) and 255
private fun blue(p: Int) = p and 255
private fun argb(a: Int, r: Int, g: Int, b: Int) =
    (a shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)

private fun luminance(p: Int) = (red(p) * 54 + green(p) * 183 + blue(p) * 19) shr 8

private fun mix(a: Int, b: Int, t: Float): Int {
    if (t <= 0f) return a
    if (t >= 1f) return b
    val k = (t * 256).toInt()
    fun m(x: Int, y: Int) = x + (((y - x) * k) shr 8)
    return argb(m(a ushr 24, b ushr 24), m(red(a), red(b)), m(green(a), green(b)), m(blue(a), blue(b)))
}

/** Pixel effects. Sizes are relative to the picture, so previews match full size exports. */
object Effects {
    fun apply(pixels: IntArray, width: Int, height: Int, use: EffectUse) {
        val amount = use.amount.coerceIn(0f, 1f)
        if (amount <= 0f || width < 2 || height < 2) return
        val unit = max(width, height) / 1000f
        when (use.effect) {
            Effect.BLUR -> Spatial.blur(pixels, width, height, max(1, (amount * 28 * unit).roundToInt()))
            Effect.MOTION -> com.mediastudio.image.fx.MotionBlur.apply(
                pixels, width, height, com.mediastudio.image.fx.MotionKind.of(use.mode), amount,
                // 0 degrees along the picture, then the pivot of zoom and spin, then how much lights streak.
                use.p(0, 0f), use.p(1, 0.5f), use.p(2, 0.5f), use.p(3, 0.6f),
            )
            Effect.GLOW -> glow(pixels, width, height, amount, unit, bright = true)
            Effect.DREAM -> glow(pixels, width, height, amount, unit, bright = false)
            Effect.TILT -> tilt(pixels, width, height, amount, unit)
            Effect.GLITCH -> glitch(pixels, width, height, amount)
            Effect.RGB -> shift(pixels, width, height, (amount * 22 * unit).roundToInt().coerceAtLeast(1))
            Effect.VHS -> com.mediastudio.image.fx.VhsLook.apply(
                pixels, width, height,
                // tracking, tape noise, colour bleed, distortion, glitch, scan lines
                com.mediastudio.image.fx.VhsParams(
                    use.p(0, 0.5f), use.p(1, 0.5f), use.p(2, 0.5f), use.p(3, 0.4f), use.p(4, 0.3f), use.p(5, 0.4f),
                    master = amount, seed = use.seed,
                ),
            )
            Effect.SCANLINES -> scanlines(pixels, width, height, amount, unit)
            Effect.PIXELATE -> com.mediastudio.image.fx.PixelArt.apply(
                pixels, width, height,
                // style is the mode; gap, dither strength, palette number, colour levels (0 = all), dither kind
                com.mediastudio.image.fx.PixelParams(
                    com.mediastudio.image.fx.PixelStyle.of(use.mode), max(2, (amount * 48 * unit).roundToInt()),
                    use.p(0, 0f), com.mediastudio.image.fx.PixelPalette.of(use.p(2, 0f).roundToInt()),
                    use.p(3, 0f).roundToInt(), com.mediastudio.image.fx.DitherKind.of(use.p(4, 0f).roundToInt()),
                    use.p(1, 0.7f), use.seed,
                ),
            )
            Effect.DITHER -> com.mediastudio.image.fx.PixelArt.apply(
                pixels, width, height,
                // mode: 0 ordered, 1 Floyd, 2 Atkinson, 3 noise; the palette is the 1-bit one unless p2 chooses another
                com.mediastudio.image.fx.PixelParams(
                    com.mediastudio.image.fx.PixelStyle.BLOCKS, max(1, (amount * 8 * unit).roundToInt()), 0f,
                    com.mediastudio.image.fx.PixelPalette.of(use.p(2, 4f).roundToInt()), 0,
                    com.mediastudio.image.fx.DitherKind.of(use.mode + 1), use.p(1, 0.7f), use.seed,
                ),
            )
            Effect.LEAK -> leak(pixels, width, height, amount)
            Effect.PRISM -> prism(pixels, width, height, amount)
            Effect.SPARKLE -> sparkles(pixels, width, height, amount, unit)
            Effect.DUST -> dust(pixels, width, height, amount, unit)
            Effect.HALFTONE -> halftone(pixels, width, height, max(4f, (6 + amount * 20) * unit))
            Effect.POSTERIZE -> posterize(pixels, amount)
            Effect.SKETCH, Effect.NEON, Effect.EMBOSS -> edges(pixels, width, height, use.effect, amount, unit)
            Effect.MIRROR -> mirror(pixels, width, height, amount)
            Effect.KALEIDOSCOPE, Effect.SWIRL, Effect.BULGE, Effect.WAVE -> warp(pixels, width, height, use.effect, amount)
        }
    }

    private fun motion(p: IntArray, w: Int, h: Int, radius: Int) = Parallel.rows(h) { from, to ->
        val row = IntArray(w)
        for (y in from until to) {
            System.arraycopy(p, y * w, row, 0, w)
            var a = 0; var r = 0; var g = 0; var b = 0
            for (k in -radius..radius) {
                val c = row[k.coerceIn(0, w - 1)]
                a += c ushr 24; r += red(c); g += green(c); b += blue(c)
            }
            val n = radius * 2 + 1
            for (x in 0 until w) {
                p[y * w + x] = argb(a / n, r / n, g / n, b / n)
                val add = row[min(w - 1, x + radius + 1)]
                val drop = row[max(0, x - radius)]
                a += (add ushr 24) - (drop ushr 24)
                r += red(add) - red(drop); g += green(add) - green(drop); b += blue(add) - blue(drop)
            }
        }
    }

    private fun glow(p: IntArray, w: Int, h: Int, amount: Float, unit: Float, bright: Boolean) {
        val soft = p.copyOf()
        if (bright) Parallel.rows(h) { from, to ->
            for (i in from * w until to * w) {
                val l = luminance(soft[i])
                val k = ((l - 140) * 256 / 115).coerceIn(0, 256)
                soft[i] = argb(soft[i] ushr 24, red(soft[i]) * k shr 8, green(soft[i]) * k shr 8, blue(soft[i]) * k shr 8)
            }
        }
        Spatial.blur(soft, w, h, max(1, (22 * unit).roundToInt()))
        Parallel.rows(h) { from, to ->
            for (i in from * w until to * w) {
                val a = p[i]
                val s = soft[i]
                // Screen blend lightens without clipping.
                val r = 255 - (255 - red(a)) * (255 - red(s)) / 255
                val g = 255 - (255 - green(a)) * (255 - green(s)) / 255
                val b = 255 - (255 - blue(a)) * (255 - blue(s)) / 255
                p[i] = mix(a, argb(a ushr 24, r, g, b), if (bright) amount * 1.2f else amount * 0.75f)
            }
        }
    }

    private fun tilt(p: IntArray, w: Int, h: Int, amount: Float, unit: Float) {
        val soft = p.copyOf()
        Spatial.blur(soft, w, h, max(1, (amount * 24 * unit).roundToInt()))
        Parallel.rows(h) { from, to ->
            for (y in from until to) {
                val t = ((abs((y + 0.5f) / h - 0.55f) - 0.12f) / 0.25f).coerceIn(0f, 1f)
                for (x in 0 until w) p[y * w + x] = mix(p[y * w + x], soft[y * w + x], t)
            }
        }
    }

    private fun shift(p: IntArray, w: Int, h: Int, d: Int) = Parallel.rows(h) { from, to ->
        val row = IntArray(w)
        for (y in from until to) {
            System.arraycopy(p, y * w, row, 0, w)
            for (x in 0 until w) {
                val c = row[x]
                p[y * w + x] = argb(c ushr 24, red(row[min(w - 1, x + d)]), green(c), blue(row[max(0, x - d)]))
            }
        }
    }

    private fun glitch(p: IntArray, w: Int, h: Int, amount: Float) {
        val source = p.copyOf()
        val band = max(1, h / 48)
        Parallel.rows(h) { from, to ->
            for (y in from until to) {
                val k = y / band
                val strong = noise(k, 7) < amount * 0.45f
                val offset = if (strong) ((noise(k, 3) - 0.5f) * w * 0.22f * amount).roundToInt() else 0
                val split = ((if (strong) 0.035f else 0.006f) * w * amount).roundToInt()
                for (x in 0 until w) {
                    fun at(dx: Int) = source[y * w + Math.floorMod(x + offset + dx, w)]
                    val c = at(0)
                    p[y * w + x] = argb(c ushr 24, red(at(split)), green(c), blue(at(-split)))
                }
            }
        }
    }

    private fun vhs(p: IntArray, w: Int, h: Int, amount: Float, unit: Float) {
        shift(p, w, h, max(1, (amount * 8 * unit).roundToInt()))
        val source = p.copyOf()
        val line = max(1f, 3 * unit)
        Parallel.rows(h) { from, to ->
            for (y in from until to) {
                val row = (y / line).toInt()
                val wobble = (sin(row * 0.13f) * 3 * unit * amount + (noise(row, 11) - 0.5f) * 5 * unit * amount).roundToInt()
                val dim = if (row % 2 == 0) 1f - 0.18f * amount else 1f
                for (x in 0 until w) {
                    val c = source[y * w + (x + wobble).coerceIn(0, w - 1)]
                    val grain = ((noise((x / line).toInt(), row, 5) - 0.5f) * 50 * amount)
                    val l = luminance(c)
                    fun tone(v: Int) = ((l + (v - l) * (1f - 0.25f * amount)) * dim + grain + 14 * amount).toInt()
                    p[y * w + x] = argb(c ushr 24, tone(red(c)), tone(green(c)), tone(blue(c)))
                }
            }
        }
    }

    private fun scanlines(p: IntArray, w: Int, h: Int, amount: Float, unit: Float) {
        val cell = max(3, (5 * unit).roundToInt())
        Parallel.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                val c = p[y * w + x]
                val line = if (y % cell >= cell * 2 / 3) 1f - 0.65f * amount else 1f + 0.12f * amount
                val phase = (x * 3 / cell) % 3
                val nx = (x - w / 2f) / (w / 2f)
                val ny = (y - h / 2f) / (h / 2f)
                val edge = 1f - 0.28f * amount * (nx * nx + ny * ny)
                fun tone(v: Int, k: Int) = (v * line * edge * if (phase == k) 1f + 0.22f * amount else 1f - 0.1f * amount).toInt()
                p[y * w + x] = argb(c ushr 24, tone(red(c), 0), tone(green(c), 1), tone(blue(c), 2))
            }
        }
    }

    fun pixelate(p: IntArray, w: Int, h: Int, block: Int) {
        val rows = (h + block - 1) / block
        Parallel.rows(rows) { from, to ->
            for (j in from until to) {
                val top = j * block
                val bottom = min(h, top + block)
                var left = 0
                while (left < w) {
                    val right = min(w, left + block)
                    var a = 0L; var r = 0L; var g = 0L; var b = 0L
                    for (y in top until bottom) for (x in left until right) {
                        val c = p[y * w + x]
                        val alpha = c ushr 24
                        // Weight by alpha so invisible pixels add no colour.
                        a += alpha; r += red(c) * alpha; g += green(c) * alpha; b += blue(c) * alpha
                    }
                    val n = (bottom - top) * (right - left)
                    val value = if (a == 0L) 0 else argb((a / n).toInt(), (r / a).toInt(), (g / a).toInt(), (b / a).toInt())
                    for (y in top until bottom) for (x in left until right) p[y * w + x] = value
                    left = right
                }
            }
        }
    }

    private val BAYER = intArrayOf(0, 8, 2, 10, 12, 4, 14, 6, 3, 11, 1, 9, 15, 7, 13, 5)

    private fun dither(p: IntArray, w: Int, h: Int, amount: Float, unit: Float) {
        val cell = max(1, (amount * 8 * unit).roundToInt())
        pixelate(p, w, h, cell)
        Parallel.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                val c = p[y * w + x]
                val threshold = BAYER[((y / cell) and 3) * 4 + ((x / cell) and 3)] * 16 + 8
                val on = luminance(c) > threshold
                p[y * w + x] = if (on) (c and -0x1000000) or 0xF2F0E4 else (c and -0x1000000) or 0x1E1B3A
            }
        }
    }

    private fun addLight(c: Int, r: Float, g: Float, b: Float) = argb(
        c ushr 24,
        255 - ((255 - red(c)) * (1f - r.coerceIn(0f, 1f))).toInt(),
        255 - ((255 - green(c)) * (1f - g.coerceIn(0f, 1f))).toInt(),
        255 - ((255 - blue(c)) * (1f - b.coerceIn(0f, 1f))).toInt(),
    )

    private fun leak(p: IntArray, w: Int, h: Int, amount: Float) = Parallel.rows(h) { from, to ->
        val size = max(w, h).toFloat()
        for (y in from until to) for (x in 0 until w) {
            fun spot(cx: Float, cy: Float, radius: Float): Float {
                val dx = (x - cx * w) / size
                val dy = (y - cy * h) / size
                val t = max(0f, 1f - sqrt(dx * dx + dy * dy) / radius)
                return t * t * amount
            }
            val a = spot(0f, 0.2f, 0.75f)
            val b = spot(1f, 0.85f, 0.6f)
            p[y * w + x] = addLight(p[y * w + x], a * 1.2f + b * 0.9f, a * 0.55f + b * 0.2f, a * 0.1f + b * 0.75f)
        }
    }

    private fun prism(p: IntArray, w: Int, h: Int, amount: Float) = Parallel.rows(h) { from, to ->
        for (y in from until to) for (x in 0 until w) {
            val t = (x.toFloat() / w + y.toFloat() / h) / 2f
            val band = max(0f, 1f - abs(t - 0.5f) * 2.4f) * amount * 0.75f
            val hue = (t * 2.6f) % 1f
            fun channel(offset: Float) = (abs((hue + offset) % 1f * 6f - 3f) - 1f).coerceIn(0f, 1f) * band
            p[y * w + x] = addLight(p[y * w + x], channel(0f), channel(0.667f), channel(0.333f))
        }
    }

    private fun sparkles(p: IntArray, w: Int, h: Int, amount: Float, unit: Float) {
        // Sparkles sit on the brightest spots of a coarse grid.
        val cell = max(8, (70 * unit).roundToInt())
        val spots = ArrayList<Triple<Int, Int, Int>>()
        for (gy in 0 until h step cell) for (gx in 0 until w step cell) {
            var best = -1; var bx = 0; var by = 0
            val step = max(1, cell / 12)
            for (y in gy until min(h, gy + cell) step step) for (x in gx until min(w, gx + cell) step step) {
                val l = luminance(p[y * w + x])
                if (l > best) { best = l; bx = x; by = y }
            }
            if (best > 175) spots.add(Triple(bx, by, best))
        }
        val chosen = spots.sortedByDescending { it.third + noise(it.first, it.second) * 60 }.take((4 + amount * 22).roundToInt())
        for ((cx, cy, _) in chosen) {
            val radius = ((18 + noise(cx, cy, 2) * 45) * unit * (0.5f + amount)).coerceAtLeast(3f)
            val r = radius.toInt()
            for (y in max(0, cy - r)..min(h - 1, cy + r)) for (x in max(0, cx - r)..min(w - 1, cx + r)) {
                val dx = abs(x - cx) / radius
                val dy = abs(y - cy) / radius
                // Concave four point star with a soft core.
                val star = max(0f, 1f - (sqrt(dx) + sqrt(dy)))
                val core = max(0f, 0.35f - sqrt(dx * dx + dy * dy)) * 2f
                val k = min(1f, star * 2.2f + core)
                if (k > 0f) p[y * w + x] = addLight(p[y * w + x], k, k, k)
            }
        }
    }

    private fun dust(p: IntArray, w: Int, h: Int, amount: Float, unit: Float) {
        val count = (amount * 260).toInt()
        for (i in 0 until count) {
            val cx = (noise(i, 1) * w).toInt()
            val cy = (noise(i, 2) * h).toInt()
            val long = noise(i, 3) < 0.12f
            val rx = max(1, (noise(i, 4) * 3 * unit).roundToInt())
            val ry = if (long) max(2, (40 * unit * noise(i, 5)).roundToInt()) else rx
            val white = noise(i, 6) < 0.7f
            for (y in max(0, cy - ry)..min(h - 1, cy + ry)) for (x in max(0, cx - rx)..min(w - 1, cx + rx)) {
                val dx = (x - cx - if (long) (sin((y - cy) * 0.08f) * 3 * unit) else 0f) / rx
                val dy = (y - cy).toFloat() / ry
                if (dx * dx + dy * dy <= 1f) {
                    val c = p[y * w + x]
                    p[y * w + x] = mix(c, (c and -0x1000000) or if (white) 0xF5EFE0 else 0x141014, 0.65f)
                }
            }
        }
    }

    private fun halftone(p: IntArray, w: Int, h: Int, cell: Float) {
        val source = p.copyOf()
        val soft = source.copyOf()
        Spatial.blur(soft, w, h, max(1, (cell / 3).toInt()))
        val c = cos(0.35f); val s = sin(0.35f)
        Parallel.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                // A rotated dot grid.
                val u = x * c + y * s
                val v = -x * s + y * c
                val cu = (floor(u / cell) + 0.5f) * cell
                val cv = (floor(v / cell) + 0.5f) * cell
                val sx = (cu * c - cv * s).toInt().coerceIn(0, w - 1)
                val sy = (cu * s + cv * c).toInt().coerceIn(0, h - 1)
                val sample = soft[sy * w + sx]
                val radius = sqrt(1f - luminance(sample) / 255f) * cell * 0.72f
                val distance = sqrt((u - cu) * (u - cu) + (v - cv) * (v - cv))
                val ink = (radius - distance + 0.5f).coerceIn(0f, 1f)
                val paper = (source[y * w + x] and -0x1000000) or 0xF7F2E8
                val dot = (source[y * w + x] and -0x1000000) or argb(0, red(sample) * 3 / 5, green(sample) * 3 / 5, blue(sample) * 3 / 5)
                p[y * w + x] = mix(paper, dot, ink)
            }
        }
    }

    private fun posterize(p: IntArray, amount: Float) {
        val levels = (9 - amount * 7).roundToInt().coerceAtLeast(2)
        val table = IntArray(256) { ((it * levels / 256) * 255f / (levels - 1)).roundToInt() }
        for (i in p.indices) {
            val c = p[i]
            p[i] = argb(c ushr 24, table[red(c)], table[green(c)], table[blue(c)])
        }
    }

    private fun edges(p: IntArray, w: Int, h: Int, effect: Effect, amount: Float, unit: Float) {
        val source = p.copyOf()
        val gray = IntArray(p.size) { luminance(source[it]) }
        val d = max(1, (1.4f * unit).roundToInt())
        Parallel.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                fun g(dx: Int, dy: Int) = gray[(y + dy * d).coerceIn(0, h - 1) * w + (x + dx * d).coerceIn(0, w - 1)]
                val gx = g(1, -1) + 2 * g(1, 0) + g(1, 1) - g(-1, -1) - 2 * g(-1, 0) - g(-1, 1)
                val gy = g(-1, 1) + 2 * g(0, 1) + g(1, 1) - g(-1, -1) - 2 * g(0, -1) - g(1, -1)
                val edge = min(255, (abs(gx) + abs(gy)) / 2)
                val c = source[y * w + x]
                val a = c ushr 24
                val out = when (effect) {
                    Effect.SKETCH -> {
                        val v = (255 - edge * 2).coerceIn(0, 255) * 3 / 4 + gray[y * w + x] / 4
                        argb(a, v, v, v)
                    }
                    Effect.NEON -> argb(
                        a, red(c) * edge / 90 + red(c) / 10, green(c) * edge / 90 + green(c) / 10,
                        blue(c) * edge / 70 + blue(c) / 7,
                    )
                    else -> {
                        val v = 128 + (g(1, 1) - g(-1, -1))
                        argb(a, v, v, v)
                    }
                }
                p[y * w + x] = mix(c, out, amount)
            }
        }
    }

    private fun mirror(p: IntArray, w: Int, h: Int, amount: Float) {
        for (y in 0 until h) for (x in 0 until w / 2) {
            val other = y * w + w - 1 - x
            p[other] = mix(p[other], p[y * w + x], amount)
        }
    }

    private fun warp(p: IntArray, w: Int, h: Int, effect: Effect, amount: Float) {
        val source = p.copyOf()
        val cx = w / 2f
        val cy = h / 2f
        val radius = min(w, h) / 2f
        Parallel.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                val dx = x - cx
                val dy = y - cy
                val r = sqrt(dx * dx + dy * dy)
                var sx = x.toFloat()
                var sy = y.toFloat()
                when (effect) {
                    Effect.KALEIDOSCOPE -> {
                        val segments = 3 + (amount * 9).roundToInt()
                        val slice = PI.toFloat() * 2 / segments
                        var a = atan2(dy, dx)
                        a = ((a % slice) + slice) % slice
                        if (a > slice / 2) a = slice - a
                        sx = cx + r * cos(a)
                        sy = cy + r * sin(a)
                    }
                    Effect.SWIRL -> if (r < radius) {
                        val t = 1f - r / radius
                        val a = atan2(dy, dx) + t * t * amount * 5f
                        sx = cx + r * cos(a)
                        sy = cy + r * sin(a)
                    }
                    Effect.BULGE -> if (r < radius) {
                        val k = 1f - amount * 0.65f * (1f - r / radius) * (1f - r / radius)
                        sx = cx + dx * k
                        sy = cy + dy * k
                    }
                    else -> {
                        sx = x + sin(y / h.toFloat() * 40f) * w * 0.025f * amount
                        sy = y + sin(x / w.toFloat() * 30f) * h * 0.012f * amount
                    }
                }
                p[y * w + x] = Spatial.sample(source, w, h, Spatial.reflect(sx, w), Spatial.reflect(sy, h))
            }
        }
    }
}
