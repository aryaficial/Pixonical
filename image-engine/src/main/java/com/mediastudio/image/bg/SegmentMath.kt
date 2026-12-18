package com.mediastudio.image.bg

import kotlin.math.exp
import kotlin.math.sqrt
import kotlin.random.Random

/** Small clustering model of background colours. Colours are packed as three floats per sample. */
object ColorClusters {
    private const val LIGHT_WEIGHT = 0.55f // lightness differs through shading more than colour does

    class Model(val centres: FloatArray, val share: FloatArray) {
        val size get() = share.size

        /** Weighted distance from a Lab colour to the nearest cluster centre. */
        fun distance(l: Float, a: Float, b: Float): Float {
            var best = Float.MAX_VALUE
            for (k in 0 until size) {
                val dl = (l - centres[k * 3]) * LIGHT_WEIGHT
                val da = a - centres[k * 3 + 1]
                val db = b - centres[k * 3 + 2]
                val d = dl * dl + da * da + db * db
                if (d < best) best = d
            }
            return sqrt(best)
        }

        /** A copy holding only clusters covering at least [minimum] of the samples. */
        fun significant(minimum: Float): Model {
            val keep = (0 until size).filter { share[it] > minimum }
            if (keep.isEmpty()) return this
            val c = FloatArray(keep.size * 3) { centres[keep[it / 3] * 3 + it % 3] }
            return Model(c, FloatArray(keep.size) { share[keep[it]] })
        }
    }

    /** Deterministic k-means with k-means++ seeding. Large inputs are sub-sampled. */
    fun fit(samples: FloatArray, k: Int, iterations: Int = 14, limit: Int = 4000): Model {
        val total = samples.size / 3
        require(total > 0) { "No samples" }
        val n = minOf(total, limit)
        val data = FloatArray(n * 3)
        for (i in 0 until n) {
            val s = (i.toLong() * total / n).toInt()
            samples.copyInto(data, i * 3, s * 3, s * 3 + 3)
        }
        val clusters = minOf(k, n)
        val random = Random(7)
        val centres = FloatArray(clusters * 3)
        data.copyInto(centres, 0, 0, 3)
        val nearest = FloatArray(n) { Float.MAX_VALUE }
        fun squared(i: Int, c: Int): Float {
            val dl = (data[i * 3] - centres[c * 3]) * LIGHT_WEIGHT
            val da = data[i * 3 + 1] - centres[c * 3 + 1]
            val db = data[i * 3 + 2] - centres[c * 3 + 2]
            return dl * dl + da * da + db * db
        }
        for (c in 1 until clusters) {
            var sum = 0.0
            for (i in 0 until n) {
                nearest[i] = minOf(nearest[i], squared(i, c - 1))
                sum += nearest[i]
            }
            var target = random.nextDouble() * sum
            var chosen = n - 1
            for (i in 0 until n) {
                target -= nearest[i]
                if (target <= 0) {
                    chosen = i
                    break
                }
            }
            data.copyInto(centres, c * 3, chosen * 3, chosen * 3 + 3)
        }
        val count = IntArray(clusters)
        repeat(iterations) {
            val sums = DoubleArray(clusters * 3)
            count.fill(0)
            for (i in 0 until n) {
                var best = 0
                var bestValue = Float.MAX_VALUE
                for (c in 0 until clusters) {
                    val d = squared(i, c)
                    if (d < bestValue) {
                        bestValue = d
                        best = c
                    }
                }
                count[best]++
                for (j in 0..2) sums[best * 3 + j] += data[i * 3 + j].toDouble()
            }
            for (c in 0 until clusters) {
                if (count[c] > 0) for (j in 0..2) centres[c * 3 + j] = (sums[c * 3 + j] / count[c]).toFloat()
            }
        }
        return Model(centres, FloatArray(clusters) { count[it].toFloat() / n })
    }
}

/** Seeds and fills used by the automatic pass. */
object Segmentation {
    /** Values match OpenCV's GrabCut labels. */
    const val BGD: Byte = 0
    const val FGD: Byte = 1
    const val PR_BGD: Byte = 2
    const val PR_FGD: Byte = 3

    fun isForeground(label: Byte) = label == FGD || label == PR_FGD

    /** Border strips in order top, left, right, bottom, as pixel indices. */
    fun borderStrips(width: Int, height: Int): List<IntArray> {
        val s = maxOf(2, minOf(width, height) / 32).coerceAtMost(minOf(width, height))
        fun strip(x0: Int, y0: Int, w: Int, h: Int) = IntArray(w * h) { (y0 + it / w) * width + x0 + it % w }
        return listOf(
            strip(0, 0, width, s),
            strip(0, 0, s, height),
            strip(width - s, 0, s, height),
            strip(0, height - s, width, s),
        )
    }

    /**
     * Fills a plain backdrop inwards from the picture border. Only pixels connected to the border,
     * close to the backdrop colour and free of strong edges are removed, so matching colours inside
     * the subject survive. Returns a 0/1 foreground mask.
     */
    fun plainBackdrop(
        distance: FloatArray, gradient: FloatArray, width: Int, height: Int,
        threshold: Float, gradientLimit: Float, haloLimit: Float,
    ): ByteArray {
        val n = width * height
        val background = BooleanArray(n)
        val queue = IntArray(n)
        var tail = 0
        fun visit(p: Int) {
            if (!background[p] && distance[p] < threshold && gradient[p] < gradientLimit) {
                background[p] = true
                queue[tail++] = p
            }
        }
        for (x in 0 until width) {
            visit(x)
            visit((height - 1) * width + x)
        }
        for (y in 0 until height) {
            visit(y * width)
            visit(y * width + width - 1)
        }
        var head = 0
        while (head < tail) {
            val p = queue[head++]
            val x = p % width
            if (x > 0) visit(p - 1)
            if (x < width - 1) visit(p + 1)
            if (p >= width) visit(p - width)
            if (p < n - width) visit(p + width)
        }
        // Take two more rings of mixed edge pixels so no pale halo remains.
        repeat(2) {
            val ring = ArrayList<Int>()
            for (p in 0 until n) {
                if (background[p] || distance[p] >= haloLimit) continue
                val x = p % width
                val y = p / width
                var touches = false
                for (ny in maxOf(0, y - 1)..minOf(height - 1, y + 1)) {
                    for (nx in maxOf(0, x - 1)..minOf(width - 1, x + 1)) {
                        if (background[ny * width + nx]) touches = true
                    }
                }
                if (touches) ring.add(p)
            }
            ring.forEach { background[it] = true }
        }
        return ByteArray(n) { if (background[it]) 0 else 1 }
    }

    /**
     * Initial GrabCut labels for a detailed background: colours unlike the border and positions near
     * the middle lean towards the subject. A border strip is only treated as certain background where
     * it agrees with the other sides, so a subject touching an edge is not cut off.
     *
     * [distance] is each pixel's distance from the background colour model; [sideDistance] holds,
     * for each strip of [borderStrips], its pixels' distance from the colours of the other sides.
     */
    fun detailedSeed(
        distance: FloatArray, sideDistance: List<FloatArray>, width: Int, height: Int,
    ): ByteArray {
        val centre = FloatArray(width * height) { i ->
            val x = (i % width - width * 0.5f) / (width * 0.32f)
            val y = (i / width - height * 0.55f) / (height * 0.36f)
            exp(-(x * x + y * y))
        }
        val seed = ByteArray(width * height) { i ->
            val score = (distance[i] / 30f).coerceIn(0f, 1f) * 0.6f + centre[i] * 0.55f
            if (score > 0.5f) PR_FGD else PR_BGD
        }
        borderStrips(width, height).forEachIndexed { side, strip ->
            strip.forEachIndexed { j, p ->
                val agrees = sideDistance[side][j] < 18f && centre[p] < 0.45f
                if (agrees || (side == 0 && centre[p] < 0.1f)) seed[p] = BGD
            }
        }
        for (i in seed.indices) if (centre[i] > 0.85f && distance[i] > 14f) seed[i] = FGD
        return seed
    }
}

/**
 * Exact user corrections, accumulated as a coverage weight and a target alpha per pixel. Later
 * corrections replace earlier ones.
 */
class Overrides(val width: Int, val height: Int) {
    val weight = FloatArray(width * height)
    val value = FloatArray(width * height)

    fun apply(index: Int, coverage: Float, target: Float) {
        if (coverage <= 0f) return
        val old = weight[index]
        val next = old + coverage * (1 - old)
        value[index] = (value[index] * old * (1 - coverage) + target * coverage) / next
        weight[index] = next
    }

    fun alpha(index: Int, base: Float): Float = base + (value[index] - base) * weight[index]

    /** Paints a round brush stroke with a one pixel soft edge. */
    fun paint(stroke: Stroke) {
        if (stroke.points.isEmpty()) return
        val radius = maxOf(0.75f, stroke.radius * width)
        val xs = FloatArray(stroke.points.size) { stroke.points[it].first * width - 0.5f }
        val ys = FloatArray(stroke.points.size) { stroke.points[it].second * height - 0.5f }
        val reach = radius + 1
        val x0 = (xs.min() - reach).toInt().coerceIn(0, width - 1)
        val x1 = (xs.max() + reach).toInt().coerceIn(0, width - 1)
        val y0 = (ys.min() - reach).toInt().coerceIn(0, height - 1)
        val y1 = (ys.max() + reach).toInt().coerceIn(0, height - 1)
        val boxWidth = x1 - x0 + 1
        val cover = FloatArray(boxWidth * (y1 - y0 + 1))
        for (i in 0 until maxOf(1, xs.size - 1)) {
            val j = minOf(i + 1, xs.size - 1)
            val ax = xs[i]
            val ay = ys[i]
            val dx = xs[j] - ax
            val dy = ys[j] - ay
            val length = dx * dx + dy * dy
            val sx0 = (minOf(ax, xs[j]) - reach).toInt().coerceAtLeast(x0)
            val sx1 = (maxOf(ax, xs[j]) + reach).toInt().coerceAtMost(x1)
            val sy0 = (minOf(ay, ys[j]) - reach).toInt().coerceAtLeast(y0)
            val sy1 = (maxOf(ay, ys[j]) + reach).toInt().coerceAtMost(y1)
            for (y in sy0..sy1) for (x in sx0..sx1) {
                val t = if (length > 0) (((x - ax) * dx + (y - ay) * dy) / length).coerceIn(0f, 1f) else 0f
                val px = x - ax - t * dx
                val py = y - ay - t * dy
                val c = (radius - sqrt(px * px + py * py) + 0.5f).coerceIn(0f, 1f)
                val k = (y - y0) * boxWidth + (x - x0)
                if (c > cover[k]) cover[k] = c
            }
        }
        val target = if (stroke.keep) 1f else 0f
        for (k in cover.indices) apply((y0 + k / boxWidth) * width + x0 + k % boxWidth, cover[k], target)
    }

    /**
     * Magic tap: spreads from the tapped point across connected pixels of similar colour that are
     * currently in the opposite state, then flips them. [pixels] are ARGB at this object's size.
     */
    fun tap(pixels: IntArray, base: FloatArray, x: Float, y: Float, tolerance: Float, keep: Boolean) {
        val sx = (x * width).toInt().coerceIn(0, width - 1)
        val sy = (y * height).toInt().coerceIn(0, height - 1)
        var r = 0
        var g = 0
        var b = 0
        var count = 0
        for (ny in maxOf(0, sy - 1)..minOf(height - 1, sy + 1)) {
            for (nx in maxOf(0, sx - 1)..minOf(width - 1, sx + 1)) {
                val c = pixels[ny * width + nx]
                r += (c shr 16) and 255
                g += (c shr 8) and 255
                b += c and 255
                count++
            }
        }
        r /= count
        g /= count
        b /= count
        val limit = 8f + tolerance * 90f
        val squared = limit * limit * 3
        val n = width * height
        val seen = BooleanArray(n)
        val queue = IntArray(n)
        var tail = 0
        fun visit(p: Int) {
            if (seen[p]) return
            if ((alpha(p, base[p]) >= 0.5f) == keep) return
            val c = pixels[p]
            val dr = ((c shr 16) and 255) - r
            val dg = ((c shr 8) and 255) - g
            val db = (c and 255) - b
            // Green counts most, matching perceived difference.
            if (2 * dr * dr + 4 * dg * dg + db * db > squared * 7 / 3) return
            seen[p] = true
            queue[tail++] = p
        }
        visit(sy * width + sx)
        var head = 0
        while (head < tail) {
            val p = queue[head++]
            val px = p % width
            if (px > 0) visit(p - 1)
            if (px < width - 1) visit(p + 1)
            if (p >= width) visit(p - width)
            if (p < n - width) visit(p + width)
        }
        val target = if (keep) 1f else 0f
        val rim = HashSet<Int>()
        for (i in 0 until tail) {
            val p = queue[i]
            apply(p, 1f, target)
            val px = p % width
            if (px > 0 && !seen[p - 1]) rim.add(p - 1)
            if (px < width - 1 && !seen[p + 1]) rim.add(p + 1)
            if (p >= width && !seen[p - width]) rim.add(p - width)
            if (p < n - width && !seen[p + width]) rim.add(p + width)
        }
        rim.forEach { apply(it, 0.5f, target) }
    }
}

/** Per-pixel solve of the colour guided filter: a = (cov(I) + eps)^-1 cov(I, p). */
object ColorGuide {
    /**
     * [s] is the symmetric 3x3 colour covariance as rr, rg, rb, gg, gb, bb and [c] the covariance
     * of each channel with the mask. Writes the three coefficients into [out] at [at].
     */
    fun solve(
        rr: Float, rg: Float, rb: Float, gg: Float, gb: Float, bb: Float,
        cr: Float, cg: Float, cb: Float, epsilon: Float, out: Array<FloatArray>, at: Int,
    ) {
        val a = (rr + epsilon).toDouble()
        val b = rg.toDouble()
        val c = rb.toDouble()
        val d = (gg + epsilon).toDouble()
        val e = gb.toDouble()
        val f = (bb + epsilon).toDouble()
        val ia = d * f - e * e
        val ib = c * e - b * f
        val ic = b * e - c * d
        val det = a * ia + b * ib + c * ic
        if (det <= 1e-18) {
            out[0][at] = 0f
            out[1][at] = 0f
            out[2][at] = 0f
            return
        }
        val id = a * f - c * c
        val ie = b * c - a * e
        val iff = a * d - b * b
        out[0][at] = ((ia * cr + ib * cg + ic * cb) / det).toFloat()
        out[1][at] = ((ib * cr + id * cg + ie * cb) / det).toFloat()
        out[2][at] = ((ic * cr + ie * cg + iff * cb) / det).toFloat()
    }
}
