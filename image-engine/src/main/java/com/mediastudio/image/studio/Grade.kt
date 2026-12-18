package com.mediastudio.image.studio

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Manual adjustments. Every value is 0 when the picture is unchanged. */
data class Grade(
    val exposure: Float = 0f,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val highlights: Float = 0f,
    val shadows: Float = 0f,
    val saturation: Float = 0f,
    val vibrance: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val hue: Float = 0f,
    val fade: Float = 0f,
    val sharpness: Float = 0f,
    val vignette: Float = 0f,
    val grain: Float = 0f,
) {
    /** True when no colour mapping is needed. */
    val keepsColor get() = copy(sharpness = 0f, vignette = 0f, grain = 0f) == Grade()
    val isNeutral get() = this == Grade()
}

/** One adjustment as shown in an editor. */
class GradeControl(
    val label: String,
    val min: Float,
    val read: (Grade) -> Float,
    val write: (Grade, Float) -> Grade,
)

val GRADE_CONTROLS = listOf(
    GradeControl("Brightness", -1f, { it.brightness }) { g, v -> g.copy(brightness = v) },
    GradeControl("Contrast", -1f, { it.contrast }) { g, v -> g.copy(contrast = v) },
    GradeControl("Exposure", -1f, { it.exposure }) { g, v -> g.copy(exposure = v) },
    GradeControl("Saturation", -1f, { it.saturation }) { g, v -> g.copy(saturation = v) },
    GradeControl("Highlights", -1f, { it.highlights }) { g, v -> g.copy(highlights = v) },
    GradeControl("Shadows", -1f, { it.shadows }) { g, v -> g.copy(shadows = v) },
    GradeControl("Sharpness", 0f, { it.sharpness }) { g, v -> g.copy(sharpness = v) },
    GradeControl("Warmth", -1f, { it.warmth }) { g, v -> g.copy(warmth = v) },
    GradeControl("Tint", -1f, { it.tint }) { g, v -> g.copy(tint = v) },
    GradeControl("Vibrance", -1f, { it.vibrance }) { g, v -> g.copy(vibrance = v) },
    GradeControl("Hue", -1f, { it.hue }) { g, v -> g.copy(hue = v) },
    GradeControl("Fade", 0f, { it.fade }) { g, v -> g.copy(fade = v) },
    GradeControl("Vignette", 0f, { it.vignette }) { g, v -> g.copy(vignette = v) },
    GradeControl("Grain", 0f, { it.grain }) { g, v -> g.copy(grain = v) },
)

/** A named look: adjustments plus colour toning. */
class FilterLook(
    val id: String,
    val label: String,
    val group: String,
    val grade: Grade = Grade(),
    val mono: Boolean = false,
    /** RGB added to dark and light areas. */
    val shadowTone: Int = 0x808080,
    val lightTone: Int = 0x808080,
    /** Replaces colour with a gradient between two colours, by brightness. */
    val duo: Pair<Int, Int>? = null,
    val invert: Boolean = false,
)

object Filters {
    val all = listOf(
        FilterLook("none", "Original", "Basic"),
        FilterLook("vivid", "Vivid", "Basic", Grade(contrast = 0.18f, saturation = 0.28f, vibrance = 0.2f)),
        FilterLook("bright", "Bright", "Basic", Grade(exposure = 0.18f, shadows = 0.35f, saturation = 0.08f)),
        FilterLook("crisp", "Crisp", "Basic", Grade(contrast = 0.22f, highlights = -0.2f, sharpness = 0.35f)),
        FilterLook("soft", "Soft", "Basic", Grade(contrast = -0.2f, fade = 0.2f, brightness = 0.06f)),
        FilterLook("hdr", "Punch", "Basic", Grade(shadows = 0.55f, highlights = -0.45f, contrast = 0.12f, vibrance = 0.35f, sharpness = 0.3f)),
        FilterLook("golden", "Golden", "Warm", Grade(warmth = 0.45f, saturation = 0.1f, highlights = -0.1f), lightTone = 0x95866A),
        FilterLook("peach", "Peach", "Warm", Grade(warmth = 0.2f, fade = 0.18f, brightness = 0.07f), shadowTone = 0x8A7C88, lightTone = 0x97817A),
        FilterLook("sunset", "Sunset", "Warm", Grade(warmth = 0.35f, contrast = 0.12f), shadowTone = 0x82708E, lightTone = 0x9E8062),
        FilterLook("honey", "Honey", "Warm", Grade(warmth = 0.28f, tint = -0.05f, fade = 0.12f, saturation = -0.1f)),
        FilterLook("arctic", "Arctic", "Cool", Grade(warmth = -0.4f, brightness = 0.04f, saturation = -0.08f)),
        FilterLook("ocean", "Ocean", "Cool", Grade(contrast = 0.1f), shadowTone = 0x68869A, lightTone = 0x80898C),
        FilterLook("teal_orange", "Cinema", "Cool", Grade(contrast = 0.2f, saturation = 0.05f), shadowTone = 0x648A94, lightTone = 0x99826A),
        FilterLook("midnight", "Midnight", "Cool", Grade(exposure = -0.2f, warmth = -0.25f, contrast = 0.15f), shadowTone = 0x76769A),
        FilterLook("film", "Film 400", "Film", Grade(fade = 0.22f, contrast = 0.08f, grain = 0.28f, warmth = 0.08f), shadowTone = 0x788680),
        FilterLook("instant", "Instant", "Film", Grade(fade = 0.35f, saturation = -0.15f, vignette = 0.25f), shadowTone = 0x76808E, lightTone = 0x8E8872),
        FilterLook("vintage", "Vintage", "Film", Grade(fade = 0.28f, saturation = -0.3f, warmth = 0.25f, vignette = 0.35f, grain = 0.2f)),
        FilterLook("disposable", "Disposable", "Film", Grade(exposure = 0.1f, contrast = 0.2f, grain = 0.4f, vignette = 0.3f), shadowTone = 0x708C78),
        FilterLook("sepia", "Sepia", "Film", Grade(fade = 0.1f), duo = 0x2A1A0E to 0xF4E3C1),
        FilterLook("mono", "Mono", "B&W", mono = true),
        FilterLook("noir", "Noir", "B&W", Grade(contrast = 0.45f, vignette = 0.4f), mono = true),
        FilterLook("silver", "Silver", "B&W", Grade(contrast = 0.1f, brightness = 0.07f, fade = 0.15f), mono = true),
        FilterLook("grainy", "Grit", "B&W", Grade(contrast = 0.25f, grain = 0.6f, sharpness = 0.3f), mono = true),
        FilterLook("y2k_pink", "Bubblegum", "Y2K", Grade(brightness = 0.08f, saturation = 0.12f), shadowTone = 0x9A6C9C, lightTone = 0x98808E),
        FilterLook("y2k_blue", "Cyber", "Y2K", Grade(contrast = 0.18f, saturation = 0.15f), shadowTone = 0x66649E, lightTone = 0x78929A),
        FilterLook("lavender", "Lilac", "Y2K", Grade(fade = 0.25f), shadowTone = 0x8A74A0, lightTone = 0x8A8494),
        FilterLook("acid", "Acid", "Y2K", Grade(hue = 0.22f, saturation = 0.35f, contrast = 0.15f)),
        FilterLook("digicam", "Digicam", "Y2K", Grade(exposure = 0.22f, contrast = 0.12f, sharpness = 0.5f, grain = 0.15f, warmth = -0.1f)),
        FilterLook("duo_violet", "Violet duo", "Duotone", duo = 0x1B0B45 to 0xFF8AD8),
        FilterLook("duo_sea", "Aqua duo", "Duotone", duo = 0x081C4A to 0x7CFFE0),
        FilterLook("duo_fire", "Ember duo", "Duotone", duo = 0x36053A to 0xFFD25A),
        FilterLook("duo_lime", "Lime duo", "Duotone", duo = 0x10122E to 0xCCFF4D),
        FilterLook("negative", "Negative", "Duotone", invert = true),
    )

    fun of(id: String) = all.firstOrNull { it.id == id } ?: all[0]
}

/** The complete colour treatment of one picture or clip. */
data class Look(val grade: Grade = Grade(), val filterId: String = "none", val amount: Float = 1f) {
    val filter get() = Filters.of(filterId)
    val isNeutral get() = grade.isNeutral && (filterId == "none" || amount <= 0f)

    private val strength get() = if (filterId == "none") 0f else amount.coerceIn(0f, 1f)
    val sharpness get() = (grade.sharpness + filter.grade.sharpness * strength).coerceIn(0f, 1f)
    val vignette get() = (grade.vignette + filter.grade.vignette * strength).coerceIn(0f, 1f)
    val grain get() = (grade.grain + filter.grade.grain * strength).coerceIn(0f, 1f)
    val keepsColor get() = grade.keepsColor && (strength == 0f ||
        filter.let { it.grade.keepsColor && !it.mono && it.duo == null && !it.invert && it.shadowTone == 0x808080 && it.lightTone == 0x808080 })
}

private fun luma(r: Float, g: Float, b: Float) = 0.2126f * r + 0.7152f * g + 0.0722f * b

/** The colour mapping of a [Look], evaluated one colour at a time. */
object ColorMath {
    private fun clamp(v: Float) = if (v < 0f) 0f else if (v > 1f) 1f else v

    /** Applies the point adjustments of [g] to the colour in [c] (r, g, b in 0..1). */
    fun grade(c: FloatArray, g: Grade) {
        var r = c[0]
        var gr = c[1]
        var b = c[2]
        if (g.exposure != 0f) {
            val k = 2f.pow(g.exposure * 1.5f)
            r *= k; gr *= k; b *= k
        }
        if (g.warmth != 0f) {
            r *= 1f + 0.22f * g.warmth
            b *= 1f - 0.22f * g.warmth
        }
        if (g.tint != 0f) gr *= 1f - 0.18f * g.tint
        r = clamp(r); gr = clamp(gr); b = clamp(b)
        if (g.brightness != 0f) {
            // A gamma curve brightens midtones without clipping either end.
            val gamma = 2f.pow(-g.brightness)
            r = r.pow(gamma); gr = gr.pow(gamma); b = b.pow(gamma)
        }
        if (g.shadows != 0f || g.highlights != 0f) {
            val l = luma(r, gr, b)
            val dark = (1f - l) * (1f - l)
            val light = l * l
            // Both terms vanish at black, so near black colours change smoothly.
            val strength = if (g.shadows > 0f) 1.44f else 0.75f
            val lift = g.shadows * strength * dark * l + g.highlights * 0.45f * light * (1.15f - l)
            val target = clamp(l + lift)
            val k = if (l > 1e-4f) target / l else 1f
            r = clamp(r * k); gr = clamp(gr * k); b = clamp(b * k)
        }
        if (g.contrast != 0f) {
            fun curve(v: Float): Float = if (g.contrast > 0f) {
                // S curve: steeper in the middle while black and white stay fixed.
                val s = v * v * (3f - 2f * v)
                v + (s - v) * g.contrast * 1.3f
            } else 0.5f + (v - 0.5f) * (1f + g.contrast * 0.7f)
            r = clamp(curve(r)); gr = clamp(curve(gr)); b = clamp(curve(b))
        }
        if (g.hue != 0f) {
            // Rotation about the grey axis.
            val a = g.hue * Math.PI.toFloat()
            val cos = kotlin.math.cos(a)
            val sin = kotlin.math.sin(a)
            val t = (1f - cos) / 3f
            val s = sin * 0.57735f
            val nr = r * (cos + t) + gr * (t - s) + b * (t + s)
            val ng = r * (t + s) + gr * (cos + t) + b * (t - s)
            val nb = r * (t - s) + gr * (t + s) + b * (cos + t)
            r = clamp(nr); gr = clamp(ng); b = clamp(nb)
        }
        if (g.saturation != 0f || g.vibrance != 0f) {
            val l = luma(r, gr, b)
            val spread = max(r, max(gr, b)) - min(r, min(gr, b))
            val k = (1f + g.saturation) * (1f + g.vibrance * (1f - spread))
            r = clamp(l + (r - l) * k); gr = clamp(l + (gr - l) * k); b = clamp(l + (b - l) * k)
        }
        if (g.fade > 0f) {
            val lift = 0.16f * g.fade
            val range = 1f - lift - 0.06f * g.fade
            r = lift + r * range; gr = lift + gr * range; b = lift + b * range
        }
        c[0] = r; c[1] = gr; c[2] = b
    }

    private fun filter(c: FloatArray, f: FilterLook) {
        if (f.invert) for (i in 0..2) c[i] = 1f - c[i]
        if (f.mono) {
            val l = 0.3f * c[0] + 0.59f * c[1] + 0.11f * c[2]
            c[0] = l; c[1] = l; c[2] = l
        }
        grade(c, f.grade)
        val duo = f.duo
        if (duo != null) {
            val l = luma(c[0], c[1], c[2])
            for (i in 0..2) {
                val shift = 16 - i * 8
                val lo = ((duo.first shr shift) and 255) / 255f
                val hi = ((duo.second shr shift) and 255) / 255f
                c[i] = lo + (hi - lo) * l
            }
        }
        if (f.shadowTone != 0x808080 || f.lightTone != 0x808080) {
            val l = luma(c[0], c[1], c[2])
            for (i in 0..2) {
                val shift = 16 - i * 8
                val dark = (((f.shadowTone shr shift) and 255) - 128) / 255f
                val light = (((f.lightTone shr shift) and 255) - 128) / 255f
                c[i] = clamp(c[i] + dark * (1f - l) * (1f - l) + light * l * (1.6f - l * 0.6f) * 0.8f)
            }
        }
    }

    /** Maps one colour through the whole look. */
    fun apply(c: FloatArray, look: Look) {
        grade(c, look.grade)
        val amount = if (look.filterId == "none") 0f else look.amount.coerceIn(0f, 1f)
        if (amount > 0f) {
            val r = c[0]
            val g = c[1]
            val b = c[2]
            filter(c, look.filter)
            c[0] = r + (c[0] - r) * amount
            c[1] = g + (c[1] - g) * amount
            c[2] = b + (c[2] - b) * amount
        }
    }
}

/**
 * A [Look]'s colour mapping sampled on a grid. Photos apply it on the processor and videos on the
 * graphics chip, so both give the same colours.
 */
class ColorLut private constructor(val data: IntArray) {
    /** Replaces each pixel's colour, keeping its alpha. */
    fun apply(pixels: IntArray, from: Int = 0, to: Int = pixels.size) {
        val d = data
        for (i in from until to) {
            val p = pixels[i]
            val r = ((p shr 16) and 255) * (SIZE - 1)
            val g = ((p shr 8) and 255) * (SIZE - 1)
            val b = (p and 255) * (SIZE - 1)
            // Fixed point position inside the grid cell, 0..255.
            val ri = r / 255; val gi = g / 255; val bi = b / 255
            val rf = r % 255; val gf = g % 255; val bf = b % 255
            val base = bi * SIZE * SIZE + gi * SIZE + ri
            val dr = if (ri < SIZE - 1) 1 else 0
            val dg = if (gi < SIZE - 1) SIZE else 0
            val db = if (bi < SIZE - 1) SIZE * SIZE else 0
            // Tetrahedral interpolation: four grid points, no banding on the grey axis.
            val c0 = d[base]
            val c1: Int
            val c2: Int
            val w0: Int
            val w1: Int
            val w2: Int
            val w3: Int
            if (rf >= gf) {
                if (gf >= bf) { c1 = d[base + dr]; c2 = d[base + dr + dg]; w0 = 255 - rf; w1 = rf - gf; w2 = gf - bf; w3 = bf }
                else if (rf >= bf) { c1 = d[base + dr]; c2 = d[base + dr + db]; w0 = 255 - rf; w1 = rf - bf; w2 = bf - gf; w3 = gf }
                else { c1 = d[base + db]; c2 = d[base + dr + db]; w0 = 255 - bf; w1 = bf - rf; w2 = rf - gf; w3 = gf }
            } else {
                if (rf >= bf) { c1 = d[base + dg]; c2 = d[base + dr + dg]; w0 = 255 - gf; w1 = gf - rf; w2 = rf - bf; w3 = bf }
                else if (gf >= bf) { c1 = d[base + dg]; c2 = d[base + dg + db]; w0 = 255 - gf; w1 = gf - bf; w2 = bf - rf; w3 = rf }
                else { c1 = d[base + db]; c2 = d[base + dg + db]; w0 = 255 - bf; w1 = bf - gf; w2 = gf - rf; w3 = rf }
            }
            val c3 = d[base + dr + dg + db]
            val outR = (((c0 shr 16) and 255) * w0 + ((c1 shr 16) and 255) * w1 + ((c2 shr 16) and 255) * w2 + ((c3 shr 16) and 255) * w3 + 127) / 255
            val outG = (((c0 shr 8) and 255) * w0 + ((c1 shr 8) and 255) * w1 + ((c2 shr 8) and 255) * w2 + ((c3 shr 8) and 255) * w3 + 127) / 255
            val outB = ((c0 and 255) * w0 + (c1 and 255) * w1 + (c2 and 255) * w2 + (c3 and 255) * w3 + 127) / 255
            pixels[i] = (p and -0x1000000) or (outR shl 16) or (outG shl 8) or outB
        }
    }

    companion object {
        const val SIZE = 33

        fun build(look: Look): ColorLut {
            val data = IntArray(SIZE * SIZE * SIZE)
            val c = FloatArray(3)
            var i = 0
            for (b in 0 until SIZE) for (g in 0 until SIZE) for (r in 0 until SIZE) {
                c[0] = r / (SIZE - 1f)
                c[1] = g / (SIZE - 1f)
                c[2] = b / (SIZE - 1f)
                ColorMath.apply(c, look)
                data[i++] = -0x1000000 or
                    ((c[0] * 255).roundToInt().coerceIn(0, 255) shl 16) or
                    ((c[1] * 255).roundToInt().coerceIn(0, 255) shl 8) or
                    (c[2] * 255).roundToInt().coerceIn(0, 255)
            }
            return ColorLut(data)
        }
    }
}
