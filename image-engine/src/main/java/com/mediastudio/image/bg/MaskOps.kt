package com.mediastudio.image.bg

object MaskOps {
    private const val FG: Byte = 1
    private const val BG: Byte = 0

    /**
     * Removes small isolated foreground islands and fills enclosed holes in a 0/1 mask.
     *
     * An island is removed when it is smaller than [minIsland] pixels, or smaller than
     * [relativeIsland] of the largest region. A hole is filled when it is smaller than [maxHole],
     * or when [holeDistance] (each pixel's colour distance from the background) shows that it does
     * not look like background. Large holes showing the background (a mug handle, the gap under an
     * arm) are left open. Regions the user has marked ([protect] holds 1 for keep, 2 for remove)
     * are never changed.
     */
    fun cleanup(
        mask: ByteArray,
        width: Int,
        height: Int,
        minIsland: Int,
        maxHole: Int,
        protect: ByteArray? = null,
        relativeIsland: Float = 0f,
        holeDistance: FloatArray? = null,
        holeDistanceLimit: Float = 9f,
    ) {
        require(mask.size == width * height)
        if (minIsland <= 0 && maxHole <= 0) return
        val seen = BooleanArray(mask.size)
        val queue = IntArray(mask.size)
        var largest = 0
        val islands = ArrayList<IntArray>()
        for (start in mask.indices) {
            if (seen[start]) continue
            val value = mask[start]
            var head = 0
            var tail = 0
            queue[tail++] = start
            seen[start] = true
            var touchesBorder = false
            var painted = false
            while (head < tail) {
                val p = queue[head++]
                val x = p % width
                val y = p / width
                if (x == 0 || y == 0 || x == width - 1 || y == height - 1) touchesBorder = true
                if (protect != null && protect[p].toInt() == (if (value == FG) 1 else 2)) painted = true
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        // Foreground uses 8-connectivity, background 4-connectivity.
                        if (value == BG && dx != 0 && dy != 0) continue
                        val nx = x + dx
                        val ny = y + dy
                        if (nx < 0 || ny < 0 || nx >= width || ny >= height) continue
                        val n = ny * width + nx
                        if (!seen[n] && mask[n] == value) {
                            seen[n] = true
                            queue[tail++] = n
                        }
                    }
                }
            }
            if (value == FG) {
                if (tail > largest) largest = tail
                if (!painted) islands.add(queue.copyOf(tail))
            } else if (!painted && !touchesBorder) {
                var fill = tail < maxHole
                if (!fill && holeDistance != null) {
                    val values = FloatArray(tail) { holeDistance[queue[it]] }
                    values.sort()
                    fill = values[tail / 2] > holeDistanceLimit
                }
                if (fill) for (i in 0 until tail) mask[queue[i]] = FG
            }
        }
        val threshold = maxOf(minIsland, (largest * relativeIsland).toInt())
        for (region in islands) {
            if (region.size < largest && region.size < threshold) region.forEach { mask[it] = BG }
        }
    }

    fun foregroundRatio(mask: ByteArray): Float =
        if (mask.isEmpty()) 0f else mask.count { it == FG }.toFloat() / mask.size

    /** Bilinear sample of a float image at fractional pixel coordinates. */
    fun sample(data: FloatArray, width: Int, height: Int, x: Float, y: Float): Float {
        val cx = x.coerceIn(0f, width - 1f)
        val cy = y.coerceIn(0f, height - 1f)
        val x0 = cx.toInt()
        val y0 = cy.toInt()
        val x1 = minOf(x0 + 1, width - 1)
        val y1 = minOf(y0 + 1, height - 1)
        val fx = cx - x0
        val fy = cy - y0
        val top = data[y0 * width + x0] * (1 - fx) + data[y0 * width + x1] * fx
        val bottom = data[y1 * width + x0] * (1 - fx) + data[y1 * width + x1] * fx
        return top * (1 - fy) + bottom * fy
    }

    /**
     * Estimates the true foreground colour of a partly transparent pixel by removing the
     * background's contribution: C = a*F + (1-a)*B.
     */
    fun decontaminate(channel: Int, background: Float, alpha: Float, strength: Float): Int {
        if (alpha <= 0.02f || alpha >= 0.98f || strength <= 0f) return channel
        val a = maxOf(alpha, 0.3f)
        val foreground = ((channel - (1 - a) * background) / a).coerceIn(0f, 255f)
        return (channel + (foreground - channel) * strength + 0.5f).toInt().coerceIn(0, 255)
    }
}
