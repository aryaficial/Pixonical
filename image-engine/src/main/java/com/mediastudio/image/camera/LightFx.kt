package com.mediastudio.image.camera

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Light effects. None of them is a drawn-on picture: each one is made from the real light in the frame, so it is
 * shaped by what is bright, moves with the camera, and is quiet in a dim room.
 *
 *  - GLOW: the bright parts bleed into what is round them, with the warm red edge of film halation.
 *  - STREAK: bright points stretch into long horizontal streaks, as through an anamorphic lens.
 *  - RAYS: shafts of light fan out from the brightest light and are cut by whatever stands in front of it.
 *  - LEAK: a warm film light leak that comes in from the edge nearest the brightest light.
 */
enum class LightKind(val label: String) {
    OFF("Off"), GLOW("Glow"), STREAK("Streak"), RAYS("Rays"), LEAK("Leak"),
}

/** One light found in a picture: its place (0 to 1 from the top left), strength (0 to 1) and colour. */
data class LightSource(
    val x: Float, val y: Float, val level: Float,
    val r: Float = 1f, val g: Float = 0.9f, val b: Float = 0.75f,
) {
    fun toward(o: LightSource, k: Float) = LightSource(
        x + (o.x - x) * k, y + (o.y - y) * k, level + (o.level - level) * k,
        r + (o.r - r) * k, g + (o.g - g) * k, b + (o.b - b) * k,
    )
}

/** The lights of a scene, the brightest first, and how bright the scene is as a whole. */
data class LightScene(
    val sources: List<LightSource> = emptyList(),
    /** The brightest part of the scene (0 to 1); decides where the glow starts. */
    val peak: Float = 0.8f,
) {
    /**
     * A step towards [other]; [k] of 1 jumps all the way. Lights are matched by closeness, so one that moves is
     * followed rather than faded out here and in at its new place; new lights fade in, lost lights fade out.
     */
    fun toward(other: LightScene, k: Float): LightScene {
        val free = sources.toMutableList()
        val out = ArrayList<LightSource>()
        for (n in other.sources) {
            val near = free.minByOrNull { dist(it, n) }?.takeIf { dist(it, n) < 0.3f }
            if (near != null) {
                free.remove(near)
                out.add(near.toward(n, k))
            } else out.add(n.copy(level = n.level * k))
        }
        for (old in free) {
            val faded = old.copy(level = old.level * (1f - k))
            if (faded.level > 0.03f) out.add(faded)
        }
        out.sortByDescending { it.level }
        return LightScene(out.take(LightFx.MAX), peak + (other.peak - peak) * k)
    }

    private fun dist(a: LightSource, b: LightSource): Float {
        val dx = a.x - b.x
        val dy = a.y - b.y
        return sqrt(dx * dx + dy * dy)
    }
}

object LightFx {
    const val MAX = 3
    private const val LAYER = 176

    /** Looks for the lights of a [width] by [height] picture; [sample] gives the colour (0xRRGGBB) at a pixel. */
    fun analyse(width: Int, height: Int, sample: (Int, Int) -> Int): LightScene {
        if (width < 2 || height < 2) return LightScene()
        val gx = 24
        val gy = (gx * height / width.toFloat()).roundToInt().coerceIn(12, 32)
        val lum = FloatArray(gx * gy)
        val cr = FloatArray(gx * gy)
        val cg = FloatArray(gx * gy)
        val cb = FloatArray(gx * gy)
        var peak = 0f
        for (j in 0 until gy) for (i in 0 until gx) {
            var r = 0f
            var g = 0f
            var b = 0f
            // Five points in each cell are enough to see a lamp without reading the whole picture.
            for (p in 0 until 5) {
                val fx = if (p == 4) 0.5f else if (p and 1 == 0) 0.25f else 0.75f
                val fy = if (p == 4) 0.5f else if (p < 2) 0.25f else 0.75f
                val c = sample(
                    ((i + fx) * width / gx).toInt().coerceIn(0, width - 1),
                    ((j + fy) * height / gy).toInt().coerceIn(0, height - 1),
                )
                r += ((c shr 16) and 255) / 255f
                g += ((c shr 8) and 255) / 255f
                b += (c and 255) / 255f
            }
            val k = j * gx + i
            cr[k] = r / 5f
            cg[k] = g / 5f
            cb[k] = b / 5f
            lum[k] = 0.299f * cr[k] + 0.587f * cg[k] + 0.114f * cb[k]
            peak = max(peak, lum[k])
        }
        val taken = ArrayList<LightSource>()
        val order = lum.indices.sortedByDescending { lum[it] }
        val aspect = width / height.toFloat()
        for (k in order) {
            if (taken.size >= MAX) break
            val l = lum[k]
            if (l < 0.5f || l < peak * 0.78f && taken.isNotEmpty()) break
            val ci = k % gx
            val cj = k / gx
            val x = (ci + 0.5f) / gx
            val y = (cj + 0.5f) / gy
            if (taken.any { val dx = (it.x - x) * aspect; val dy = it.y - y; dx * dx + dy * dy < 0.045f }) continue
            // The middle of the bright patch around the cell, not just the cell.
            var sx = 0f
            var sy = 0f
            var sw = 0f
            var r = 0f
            var g = 0f
            var b = 0f
            for (dj in -1..1) for (di in -1..1) {
                val i = ci + di
                val j = cj + dj
                if (i !in 0 until gx || j !in 0 until gy) continue
                val w = max(0f, lum[j * gx + i] - l * 0.6f)
                sx += (i + 0.5f) / gx * w
                sy += (j + 0.5f) / gy * w
                sw += w
                r += cr[j * gx + i] * w
                g += cg[j * gx + i] * w
                b += cb[j * gx + i] * w
            }
            if (sw < 1e-4f) continue
            r /= sw
            g /= sw
            b /= sw
            // Lights are brighter and whiter than the picture shows; push the colour up and lift it towards white.
            val top = max(r, max(g, max(b, 1e-3f)))
            val tint = { v: Float -> (0.35f + 0.65f * v / top).coerceIn(0f, 1f) }
            taken.add(LightSource(sx / sw, sy / sw, smooth(0.45f, 0.95f, l), tint(r), tint(g), tint(b)))
        }
        return LightScene(taken, peak)
    }

    /** The same for a picture of ARGB pixels. */
    fun analyse(pixels: IntArray, width: Int, height: Int): LightScene =
        analyse(width, height) { x, y -> pixels[y * width + x] }

    private fun smooth(a: Float, b: Float, x: Float): Float {
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    /** Where the glow starts: lower in dim scenes so that something still glows, higher in bright ones. */
    fun knee(scene: LightScene): Float = (scene.peak * 0.8f).coerceIn(0.42f, 0.8f)

    /** Size of the small layer the effect is made on. */
    fun layerSize(width: Int, height: Int): Pair<Int, Int> {
        val long = max(width, height)
        val s = min(1f, LAYER / long.toFloat())
        return max(8, (width * s).roundToInt()) to max(8, (height * s).roundToInt())
    }

    /** Uniforms for the shader steps in [GpuLook]. */
    fun uniforms(kind: LightKind, scene: LightScene, amount: Float, phase: Float, width: Int, height: Int): Map<String, FloatArray> {
        val m = HashMap<String, FloatArray>()
        m["uKind"] = floatArrayOf(kind.ordinal.toFloat())
        m["uAmount"] = floatArrayOf(amount)
        m["uPhase"] = floatArrayOf(phase)
        m["uAspect"] = floatArrayOf(width / height.toFloat())
        m["uKnee"] = floatArrayOf(knee(scene))
        m["uPeak"] = floatArrayOf(max(scene.peak, 0.35f))
        // Rays and leaks need somewhere to come from; in a scene without a light they come from a high corner.
        val sources = if (scene.sources.isEmpty() && (kind == LightKind.RAYS || kind == LightKind.LEAK))
            listOf(LightSource(0.86f, 0.1f, 0.65f, 1f, 0.82f, 0.6f)) else scene.sources
        for (i in 0 until MAX) {
            val s = sources.getOrNull(i)
            m["uS$i"] = if (s == null) floatArrayOf(0.5f, 0.5f, 0f, 0f) else floatArrayOf(s.x, s.y, s.level, 0f)
            m["uC$i"] = if (s == null) floatArrayOf(1f, 1f, 1f, 0f) else floatArrayOf(s.r, s.g, s.b, 0f)
        }
        return m
    }

    /**
     * Draws the effect onto [pixels] (opaque ARGB). It is made on a small layer and enlarged, so that a photo
     * of any size costs about the same; this is the version for phones without a usable graphics processor, and
     * [GpuLook] does the same on the graphics processor.
     */
    fun apply(pixels: IntArray, width: Int, height: Int, kind: LightKind, scene: LightScene, amount: Float, phase: Float) {
        if (kind == LightKind.OFF || amount <= 0f || width < 2 || height < 2) return
        val (lw, lh) = layerSize(width, height)
        val layer = layer(pixels, width, height, lw, lh, kind, scene, phase)
        val rowX = IntArray(width)
        val fx = FloatArray(width)
        for (x in 0 until width) {
            val u = ((x + 0.5f) / width * lw - 0.5f).coerceIn(0f, lw - 1f)
            rowX[x] = min(lw - 2, u.toInt()).coerceAtLeast(0)
            fx[x] = u - rowX[x]
        }
        for (y in 0 until height) {
            val v = ((y + 0.5f) / height * lh - 0.5f).coerceIn(0f, lh - 1f)
            val y0 = min(lh - 2, v.toInt()).coerceAtLeast(0)
            val fy = v - y0
            for (x in 0 until width) {
                val a = (y0 * lw + rowX[x]) * 3
                val b = a + 3
                val c = a + lw * 3
                val d = c + 3
                val p = pixels[y * width + x]
                var out = 0xFF shl 24
                for (ch in 0 until 3) {
                    val top = layer[a + ch] + (layer[b + ch] - layer[a + ch]) * fx[x]
                    val bottom = layer[c + ch] + (layer[d + ch] - layer[c + ch]) * fx[x]
                    val l = ((top + (bottom - top) * fy) * amount).coerceIn(0f, 1f)
                    val base = ((p shr (16 - 8 * ch)) and 255) / 255f
                    out = out or ((((1f - (1f - base) * (1f - l)) * 255f + 0.5f).toInt().coerceIn(0, 255)) shl (16 - 8 * ch))
                }
                pixels[y * width + x] = out
            }
        }
    }

    /** The effect as RGB floats on a [lw] by [lh] grid. */
    internal fun layer(
        pixels: IntArray, width: Int, height: Int, lw: Int, lh: Int, kind: LightKind, scene: LightScene, phase: Float,
    ): FloatArray {
        val aspect = width / height.toFloat()
        fun twice(src: FloatArray, step: Float) = blur(blur(src, lw, lh, step, true), lw, lh, step, false)
        val out: FloatArray
        when (kind) {
            LightKind.GLOW -> {
                val m = twice(twice(brightParts(pixels, width, height, lw, lh, knee(scene)), 1f), 2.5f)
                out = FloatArray(m.size) { m[it] * GLOW_TINT[it % 3] }
            }
            LightKind.STREAK -> {
                var m = brightParts(pixels, width, height, lw, lh, knee(scene))
                for (step in STREAK_STEPS) m = blur(m, lw, lh, step, true)
                out = FloatArray(m.size) { m[it] * STREAK_TINT[it % 3] }
            }
            LightKind.RAYS -> {
                val m = brightParts(pixels, width, height, lw, lh, knee(scene))
                out = FloatArray(lw * lh * 3)
                for (j in 0 until lh) for (i in 0 until lw) {
                    var r = 0f; var g = 0f; var b = 0f
                    for (n in 0 until min(2, scene.sources.size)) {
                        val f = rays(m, lw, lh, (i + 0.5f) / lw, (j + 0.5f) / lh, scene.sources[n], aspect)
                        r += f[0]; g += f[1]; b += f[2]
                    }
                    out[(j * lw + i) * 3] = r; out[(j * lw + i) * 3 + 1] = g; out[(j * lw + i) * 3 + 2] = b
                }
            }
            LightKind.LEAK -> {
                out = FloatArray(lw * lh * 3)
                val s = scene.sources.firstOrNull()
                if (s != null) for (j in 0 until lh) for (i in 0 until lw) {
                    val f = leak((i + 0.5f) / lw, (j + 0.5f) / lh, s, aspect, phase)
                    out[(j * lw + i) * 3] = f[0]; out[(j * lw + i) * 3 + 1] = f[1]; out[(j * lw + i) * 3 + 2] = f[2]
                }
            }
            else -> out = FloatArray(lw * lh * 3)
        }
        return out
    }

    private val GLOW_TINT = floatArrayOf(1.35f, 0.95f, 0.7f)
    private val STREAK_TINT = floatArrayOf(0.7f, 0.85f, 1.3f)
    private val STREAK_STEPS = floatArrayOf(2f, 5f, 10f)

    /** What is brighter than [knee], averaged down to the layer. */
    private fun brightParts(p: IntArray, w: Int, h: Int, lw: Int, lh: Int, knee: Float): FloatArray =
        reduce(p, w, h, lw, lh, knee)

    /** How bright each part is, averaged down to the layer. */
    private fun lumaLayer(p: IntArray, w: Int, h: Int, lw: Int, lh: Int): FloatArray = reduce(p, w, h, lw, lh, -1f)

    /** Averages blocks of the picture; with a [knee] only what is brighter than it counts, otherwise it is the brightness. */
    private fun reduce(p: IntArray, w: Int, h: Int, lw: Int, lh: Int, knee: Float): FloatArray {
        val out = FloatArray(lw * lh * 3)
        for (j in 0 until lh) {
            val y0 = j * h / lh
            val y1 = max(y0 + 1, (j + 1) * h / lh)
            for (i in 0 until lw) {
                val x0 = i * w / lw
                val x1 = max(x0 + 1, (i + 1) * w / lw)
                var r = 0f; var g = 0f; var b = 0f
                var n = 0
                val sy = max(1, (y1 - y0) / 4)
                val sx = max(1, (x1 - x0) / 4)
                var y = y0
                while (y < y1) {
                    var x = x0
                    while (x < x1) {
                        val c = p[y * w + x]
                        val cr = ((c shr 16) and 255) / 255f
                        val cg = ((c shr 8) and 255) / 255f
                        val cb = (c and 255) / 255f
                        val l = 0.299f * cr + 0.587f * cg + 0.114f * cb
                        if (knee < 0f) { r += l; g += l; b += l } else {
                            val k = smooth(knee - 0.12f, knee + 0.12f, l)
                            r += cr * k; g += cg * k; b += cb * k
                        }
                        n++
                        x += sx
                    }
                    y += sy
                }
                val at = (j * lw + i) * 3
                out[at] = r / n; out[at + 1] = g / n; out[at + 2] = b / n
            }
        }
        return out
    }

    private val WEIGHTS = floatArrayOf(0.227027f, 0.1945946f, 0.1216216f, 0.054054f, 0.016216f)

    /** One pass of a nine point gaussian, [step] texels apart; clamped at the edges like the texture. */
    private fun blur(src: FloatArray, w: Int, h: Int, step: Float, horizontal: Boolean): FloatArray {
        val out = FloatArray(src.size)
        for (j in 0 until h) for (i in 0 until w) {
            for (ch in 0 until 3) {
                var sum = src[(j * w + i) * 3 + ch] * WEIGHTS[0]
                for (t in 1..4) {
                    val off = t * step
                    for (sign in intArrayOf(-1, 1)) {
                        val fx = if (horizontal) i + sign * off else i.toFloat()
                        val fy = if (horizontal) j.toFloat() else j + sign * off
                        sum += texel(src, w, h, fx, fy, ch) * WEIGHTS[t]
                    }
                }
                out[(j * w + i) * 3 + ch] = sum
            }
        }
        return out
    }

    private fun texel(src: FloatArray, w: Int, h: Int, x: Float, y: Float, ch: Int): Float {
        val fx = x.coerceIn(0f, w - 1f)
        val fy = y.coerceIn(0f, h - 1f)
        val x0 = fx.toInt()
        val y0 = fy.toInt()
        val x1 = min(w - 1, x0 + 1)
        val y1 = min(h - 1, y0 + 1)
        val ax = fx - x0
        val ay = fy - y0
        val top = src[(y0 * w + x0) * 3 + ch] * (1 - ax) + src[(y0 * w + x1) * 3 + ch] * ax
        val bottom = src[(y1 * w + x0) * 3 + ch] * (1 - ax) + src[(y1 * w + x1) * 3 + ch] * ax
        return top * (1 - ay) + bottom * ay
    }

    /** A film light leak: warm, streaky light coming in from the edge of the picture nearest the light. */
    private fun leak(u: Float, v: Float, s: LightSource, aspect: Float, phase: Float): FloatArray {
        val toLeft = s.x
        val toRight = 1f - s.x
        val toTop = s.y
        val toBottom = 1f - s.y
        val side = min(min(toLeft, toRight), min(toTop, toBottom))
        val vertical = side == toLeft || side == toRight
        val ex = if (side == toLeft) 0f else if (side == toRight) 1f else s.x
        val ey = if (side == toTop) 0f else if (side == toBottom) 1f else s.y
        val dx = (u - ex) * aspect
        val dy = v - ey
        val d = sqrt(dx * dx + dy * dy)
        val along = if (vertical) v else u
        val streak = 0.7f + 0.3f * sin(along * 15f + 6.2831853f * phase)
        val body = exp(-d * d * 7f) * streak * s.level
        val orange = floatArrayOf(1.0f, 0.5f, 0.12f)
        val red = floatArrayOf(1.0f, 0.12f, 0.2f)
        val mixAmount = (d * 2.2f).coerceIn(0f, 1f)
        return FloatArray(3) { (orange[it] + (red[it] - orange[it]) * mixAmount) * body * 0.9f }
    }

    /** One light's shafts: what is bright is smeared towards the light, so the shafts have the shapes of what blocks it. */
    private fun rays(mask: FloatArray, lw: Int, lh: Int, u: Float, v: Float, s: LightSource, aspect: Float): FloatArray {
        val o = FloatArray(3)
        if (s.level <= 0f) return o
        val dirX = s.x - u
        val dirY = s.y - v
        val dist = sqrt(dirX * dirX * aspect * aspect + dirY * dirY)
        var weight = 1f
        for (n in 0 until 24) {
            val t = n / 24f * 0.97f
            val px = (u + dirX * t) * lw - 0.5f
            val py = (v + dirY * t) * lh - 0.5f
            for (c in 0 until 3) o[c] += texel(mask, lw, lh, px, py, c) * weight
            weight *= 0.955f
        }
        val fall = exp(-dist * 1.2f)
        val core = 0.25f * exp(-dist * dist * 60f)
        val col = floatArrayOf(s.r, s.g, s.b)
        for (c in 0 until 3) o[c] = (o[c] * 0.07f * (0.5f + 0.5f * col[c]) * fall + core * col[c]) * s.level
        return o
    }
}
