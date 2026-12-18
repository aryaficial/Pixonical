package com.mediastudio.image

import kotlin.math.sqrt

data class SizeAttempt(val quality: Int, val scale: Float, val bytes: Long, val met: Boolean)

/**
 * Bounded search for the best-looking encoding that fits a byte budget. Quality is reduced
 * first; pixels are removed only when quality alone cannot reach the target.
 */
object TargetSizeSearch {
    const val MIN_QUALITY = 20
    private const val MAX_QUALITY = 96
    private const val MAX_SCALE_STEPS = 6

    fun search(target: Long, lossy: Boolean, encode: (quality: Int, scale: Float) -> Long): SizeAttempt {
        require(target > 0) { "Target size must be positive" }
        var scale = 1f
        var smallest: SizeAttempt? = null

        fun attempt(q: Int): SizeAttempt {
            val bytes = encode(q, scale)
            val a = SizeAttempt(q, scale, bytes, bytes <= target)
            val s = smallest
            if (s == null || bytes < s.bytes) smallest = a
            return a
        }

        repeat(MAX_SCALE_STEPS) {
            val floorSize: Long
            if (lossy) {
                val top = attempt(MAX_QUALITY)
                if (top.met) return top
                val bottom = attempt(MIN_QUALITY)
                if (bottom.met) {
                    var best = bottom
                    var low = MIN_QUALITY + 1
                    var high = MAX_QUALITY - 1
                    var steps = 0
                    while (low <= high && steps++ < 7) {
                        val mid = (low + high) / 2
                        val a = attempt(mid)
                        if (a.met) {
                            best = a
                            low = mid + 1
                        } else {
                            high = mid - 1
                        }
                        if (a.met && a.bytes >= target * 0.97) break
                    }
                    return best
                }
                floorSize = bottom.bytes
            } else {
                val a = attempt(100)
                if (a.met) return a
                floorSize = a.bytes
            }
            // Encoded size grows roughly with pixel count, so scale by the square root.
            val factor = (sqrt(target.toDouble() / floorSize) * 0.95).toFloat().coerceIn(0.2f, 0.9f)
            scale = (scale * factor).coerceAtLeast(0.02f)
        }
        return smallest!!
    }
}
