package com.mediastudio.image.fx

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Every part of the tape look, each 0..1. */
data class VhsParams(
    /** Horizontal bands where the tape head lost the track. */
    val tracking: Float = 0.5f,
    /** Grain, dropouts and static. */
    val noise: Float = 0.5f,
    /** Colour smeared sideways, as on a worn tape. */
    val bleed: Float = 0.5f,
    /** Wobbling lines and the bent bottom edge. */
    val distortion: Float = 0.4f,
    /** Torn blocks and colour splits. */
    val glitch: Float = 0.3f,
    /** Dark lines and a soft, washed picture. */
    val scanlines: Float = 0.4f,
    /** The overall amount. */
    val master: Float = 0.7f,
    /** Changes the random pattern; use the frame number for video. */
    val seed: Int = 1,
)

/** Recreates the look of an old VHS recording. Sizes follow the picture so that previews match exports. */
object VhsLook {
    fun apply(p: IntArray, w: Int, h: Int, v: VhsParams) {
        val m = v.master.coerceIn(0f, 1f)
        if (m <= 0f || w < 8 || h < 8) return
        val unit = max(w, h) / 1000f
        val seed = v.seed

        // 1. Wobbling lines: every row slides sideways a little, the bottom edge bends the most.
        val shift = IntArray(h)
        val distortion = v.distortion.coerceIn(0f, 1f) * m
        for (y in 0 until h) {
            val t = y / (h - 1f)
            val slow = sin(t * 9f + seed * 0.7f) * 2.5f + sin(t * 31f + seed) * 1.2f
            val jitter = (Px.hash(y, 7, seed) - 0.5f) * 3f
            val head = if (t > 0.9f) ((t - 0.9f) / 0.1f).let { it * it } * 26f * (0.6f + Px.hash(y, 3, seed)) else 0f
            shift[y] = ((slow + jitter + head) * distortion * unit * 2.2f).roundToInt()
        }

        // 2. Tracking bands: a few rows lose the track, sliding far and filling with static.
        val bands = ArrayList<IntArray>()
        val count = (v.tracking.coerceIn(0f, 1f) * m * 5f + 0.4f).toInt()
        for (i in 0 until count) {
            val top = (Px.hash(i, 1, seed) * h).toInt()
            val height = max(2, ((0.008f + Px.hash(i, 2, seed) * 0.03f) * h).toInt())
            val dx = ((Px.hash(i, 3, seed) - 0.5f) * 0.18f * w * (0.4f + v.tracking * m)).toInt()
            bands.add(intArrayOf(top, min(h, top + height), dx))
        }
        if (v.tracking * m < 0.05f) bands.clear()

        val source = p.copyOf()
        val noise = v.noise.coerceIn(0f, 1f) * m
        Px.rows(h) { from, to ->
            for (y in from until to) {
                var dx = shift[y]
                var band = false
                for (b in bands) if (y >= b[0] && y < b[1]) {
                    dx += b[2]
                    band = true
                }
                val row = y * w
                for (x in 0 until w) {
                    var sx = x + dx
                    if (sx < 0) sx += w else if (sx >= w) sx -= w
                    var c = source[row + sx]
                    if (band) {
                        // Static inside a lost-track band.
                        val s = (Px.hash(x, y, seed + 4) * 255).toInt()
                        c = Px.mix(c, Px.pack(255, s, s, s), 0.35f + 0.4f * noise)
                    }
                    p[row + x] = c
                }
            }
        }

        // 3. Colour bleed: the brightness stays sharp but the colour smears to the right.
        val bleed = v.bleed.coerceIn(0f, 1f) * m
        if (bleed > 0.02f) {
            val radius = max(1, (bleed * 14 * unit).roundToInt())
            val offset = max(1, (bleed * 6 * unit).roundToInt())
            Px.rows(h) { from, to ->
                val dr = IntArray(w); val dg = IntArray(w); val db = IntArray(w)
                val lum = IntArray(w)
                for (y in from until to) {
                    for (x in 0 until w) {
                        val c = p[y * w + x]
                        val l = Px.luma(c)
                        lum[x] = l
                        dr[x] = Px.r(c) - l; dg[x] = Px.g(c) - l; db[x] = Px.b(c) - l
                    }
                    var sr = 0; var sg = 0; var sb = 0
                    for (k in -radius..radius) {
                        val i = k.coerceIn(0, w - 1)
                        sr += dr[i]; sg += dg[i]; sb += db[i]
                    }
                    val n = radius * 2 + 1
                    val chromaR = IntArray(w); val chromaG = IntArray(w); val chromaB = IntArray(w)
                    for (x in 0 until w) {
                        chromaR[x] = sr / n; chromaG[x] = sg / n; chromaB[x] = sb / n
                        val add = min(w - 1, x + radius + 1)
                        val drop = max(0, x - radius)
                        sr += dr[add] - dr[drop]; sg += dg[add] - dg[drop]; sb += db[add] - db[drop]
                    }
                    for (x in 0 until w) {
                        val i = max(0, x - offset)
                        val a = p[y * w + x] ushr 24
                        p[y * w + x] = Px.pack(a, lum[x] + chromaR[i], lum[x] + chromaG[i], lum[x] + chromaB[i])
                    }
                }
            }
        }

        // 4. Glitch blocks: strips that jump sideways with their colour split.
        val glitch = v.glitch.coerceIn(0f, 1f) * m
        if (glitch > 0.03f) {
            val copy = p.copyOf()
            val blocks = (glitch * 7).toInt() + 1
            for (i in 0 until blocks) {
                if (Px.hash(i, 11, seed) > 0.35f + glitch * 0.6f) continue
                val top = (Px.hash(i, 12, seed) * h).toInt()
                val height = max(2, ((0.01f + Px.hash(i, 13, seed) * 0.05f) * h).toInt())
                val dx = ((Px.hash(i, 14, seed) - 0.5f) * 0.3f * w * glitch).toInt()
                val split = max(1, (glitch * 10 * unit).roundToInt())
                for (y in top until min(h, top + height)) for (x in 0 until w) {
                    val sx = Math.floorMod(x + dx, w)
                    val r = copy[y * w + Math.floorMod(sx + split, w)]
                    val g = copy[y * w + sx]
                    val b = copy[y * w + Math.floorMod(sx - split, w)]
                    p[y * w + x] = Px.pack(255, Px.r(r), Px.g(g), Px.b(b))
                }
            }
        }

        // 5. Scan lines, a lifted black level, and soft washed colour.
        val scan = v.scanlines.coerceIn(0f, 1f) * m
        val lines = max(2f, 3f * unit)
        Px.rows(h) { from, to ->
            for (y in from until to) {
                val row = (y / lines).toInt()
                val dim = if (row % 2 == 0) 1f - 0.22f * scan else 1f
                for (x in 0 until w) {
                    val c = p[y * w + x]
                    val l = Px.luma(c)
                    val wash = 0.22f * m
                    // Fine grain and bright dropout dashes make up the tape noise.
                    val cell = max(1, (1.3f * unit).toInt())
                    var grain = (Px.hash(x / cell, y / cell, seed + 21) - 0.5f) * 70f * noise
                    val dash = Px.hash(x / 24, y, seed + 31)
                    if (dash < 0.0008f + 0.004f * noise * noise && Px.hash(x % 24, y, seed) < 0.8f) grain += 160f * noise
                    fun tone(v: Int) = ((l + (v - l) * (1f - wash)) * dim + grain + 10f * m).toInt()
                    p[y * w + x] = Px.pack(c ushr 24, tone(Px.r(c)), tone(Px.g(c)), tone(Px.b(c)))
                }
            }
        }
    }
}
