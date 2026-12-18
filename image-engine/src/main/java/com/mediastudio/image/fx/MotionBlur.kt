package com.mediastudio.image.fx

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** The kinds of motion blur. */
enum class MotionKind(val label: String) {
    DIRECTIONAL("Directional"), RADIAL("Zoom"), SPIN("Spin"), CINEMATIC("Cinematic");

    companion object {
        fun of(index: Int) = entries[index.coerceIn(0, entries.lastIndex)]
    }
}

/**
 * Motion blur for photographs and single video frames.
 *
 * [amount] is the strength (0..1). [angle] is the direction of the streaks in degrees and is only used by the
 * directional and cinematic kinds. [centreX] and [centreY] are the pivot of the zoom and spin kinds, as fractions
 * of the picture. [glow] is how strongly bright lights streak in the cinematic kind.
 */
object MotionBlur {
    fun apply(
        p: IntArray, w: Int, h: Int, kind: MotionKind, amount: Float,
        angle: Float = 0f, centreX: Float = 0.5f, centreY: Float = 0.5f, glow: Float = 0.6f,
    ) {
        val k = amount.coerceIn(0f, 1f)
        if (k <= 0f || w < 2 || h < 2) return
        when (kind) {
            MotionKind.DIRECTIONAL -> directional(p, w, h, k, angle)
            MotionKind.RADIAL -> radial(p, w, h, k, centreX, centreY)
            MotionKind.SPIN -> spin(p, w, h, k, centreX, centreY)
            MotionKind.CINEMATIC -> cinematic(p, w, h, k, angle, glow.coerceIn(0f, 1f))
        }
    }

    private fun samples(length: Float) = (length / 1.5f).toInt().coerceIn(6, 56)

    private fun directional(p: IntArray, w: Int, h: Int, k: Float, angle: Float) {
        val source = p.copyOf()
        val length = k * 0.14f * max(w, h)
        val n = samples(length)
        val rad = angle * PI.toFloat() / 180f
        val dx = cos(rad)
        val dy = sin(rad)
        Px.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                var a = 0; var r = 0; var g = 0; var b = 0
                // A little jitter along the line turns banding into smooth blur.
                val jitter = Px.hash(x, y, 3) - 0.5f
                for (i in 0 until n) {
                    val t = ((i + jitter) / (n - 1f) - 0.5f) * length
                    val c = Px.sample(source, w, h, x + dx * t, y + dy * t)
                    a += Px.a(c); r += Px.r(c); g += Px.g(c); b += Px.b(c)
                }
                p[y * w + x] = Px.pack(a / n, r / n, g / n, b / n)
            }
        }
    }

    private fun radial(p: IntArray, w: Int, h: Int, k: Float, cx: Float, cy: Float) {
        val source = p.copyOf()
        val ox = cx * (w - 1)
        val oy = cy * (h - 1)
        val reach = k * 0.22f
        val n = 28
        Px.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                var a = 0; var r = 0; var g = 0; var b = 0
                val jitter = Px.hash(x, y, 5)
                for (i in 0 until n) {
                    val s = 1f - reach * ((i + jitter) / n)
                    val c = Px.sample(source, w, h, ox + (x - ox) * s, oy + (y - oy) * s)
                    a += Px.a(c); r += Px.r(c); g += Px.g(c); b += Px.b(c)
                }
                p[y * w + x] = Px.pack(a / n, r / n, g / n, b / n)
            }
        }
    }

    private fun spin(p: IntArray, w: Int, h: Int, k: Float, cx: Float, cy: Float) {
        val source = p.copyOf()
        val ox = cx * (w - 1)
        val oy = cy * (h - 1)
        val sweep = k * 0.35f
        val n = 28
        Px.rows(h) { from, to ->
            for (y in from until to) for (x in 0 until w) {
                var a = 0; var r = 0; var g = 0; var b = 0
                val jitter = Px.hash(x, y, 9)
                val rx = x - ox
                val ry = y - oy
                for (i in 0 until n) {
                    val t = ((i + jitter) / n - 0.5f) * sweep
                    val c = cos(t)
                    val s = sin(t)
                    val px = Px.sample(source, w, h, ox + rx * c - ry * s, oy + rx * s + ry * c)
                    a += Px.a(px); r += Px.r(px); g += Px.g(px); b += Px.b(px)
                }
                p[y * w + x] = Px.pack(a / n, r / n, g / n, b / n)
            }
        }
    }

    /** A running box blur along every row; two passes make it smooth. */
    private fun boxRows(p: IntArray, w: Int, h: Int, radius: Int) {
        if (radius < 1) return
        Px.rows(h) { from, to ->
            val row = IntArray(w)
            for (y in from until to) {
                System.arraycopy(p, y * w, row, 0, w)
                var a = 0; var r = 0; var g = 0; var b = 0
                for (k in -radius..radius) {
                    val c = row[k.coerceIn(0, w - 1)]
                    a += Px.a(c); r += Px.r(c); g += Px.g(c); b += Px.b(c)
                }
                val n = radius * 2 + 1
                for (x in 0 until w) {
                    p[y * w + x] = Px.pack(a / n, r / n, g / n, b / n)
                    val add = row[min(w - 1, x + radius + 1)]
                    val drop = row[max(0, x - radius)]
                    a += Px.a(add) - Px.a(drop); r += Px.r(add) - Px.r(drop)
                    g += Px.g(add) - Px.g(drop); b += Px.b(add) - Px.b(drop)
                }
            }
        }
    }

    /**
     * Anamorphic film look: bright lights pull out into long, slightly blue streaks and the picture gets a soft
     * sideways drift. [angle] turns the streaks (0 is the classic horizontal flare).
     */
    private fun cinematic(p: IntArray, w: Int, h: Int, k: Float, angle: Float, glow: Float) {
        // Streaks are made on a picture turned so that they run along the rows.
        val turned = kotlin.math.abs(angle % 180f) in 45f..135f
        val work = if (turned) transpose(p, w, h) else p.copyOf()
        val ww = if (turned) h else w
        val hh = if (turned) w else h
        val bright = IntArray(ww * hh)
        Px.rows(hh) { from, to ->
            for (i in from * ww until to * ww) {
                val c = work[i]
                val l = Px.luma(c)
                val t = ((l - 170) * 256 / 70).coerceIn(0, 256)
                bright[i] = Px.pack(255, Px.r(c) * t shr 8, Px.g(c) * t shr 8, Px.b(c) * t shr 8)
            }
        }
        val radius = max(2, (k * 0.3f * ww).roundToInt())
        boxRows(bright, ww, hh, radius)
        boxRows(bright, ww, hh, radius)
        boxRows(work, ww, hh, max(1, (k * 0.008f * ww).roundToInt()))
        val strength = glow * 2.6f * (0.4f + k)
        Px.rows(hh) { from, to ->
            for (i in from * ww until to * ww) {
                val c = work[i]
                val s = bright[i]
                // Cool tint, screen blended so that nothing clips harshly.
                val sr = (Px.r(s) * strength * 0.85f).toInt().coerceIn(0, 255)
                val sg = (Px.g(s) * strength * 0.95f).toInt().coerceIn(0, 255)
                val sb = (Px.b(s) * strength * 1.25f).toInt().coerceIn(0, 255)
                work[i] = Px.pack(
                    Px.a(c),
                    255 - (255 - Px.r(c)) * (255 - sr) / 255,
                    255 - (255 - Px.g(c)) * (255 - sg) / 255,
                    255 - (255 - Px.b(c)) * (255 - sb) / 255,
                )
            }
        }
        val out = if (turned) transpose(work, ww, hh) else work
        System.arraycopy(out, 0, p, 0, p.size)
    }

    /** Swaps rows and columns; the result is [h] wide and [w] tall. */
    private fun transpose(p: IntArray, w: Int, h: Int): IntArray {
        val out = IntArray(p.size)
        for (y in 0 until h) for (x in 0 until w) out[x * h + y] = p[y * w + x]
        return out
    }

    @Suppress("unused")
    private fun length(x: Float, y: Float) = sqrt(x * x + y * y)
}
