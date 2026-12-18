package com.mediastudio.video

import java.io.OutputStream
import kotlin.math.abs

enum class Dither(val label: String) { STABLE("Stable"), SMOOTH("Smooth"), NONE("Off") }

/** Up to 255 colours chosen for one frame. */
internal class Palette(val colors: IntArray, private val exact: HashMap<Int, Int>?) {
    private val cache = if (exact == null) IntArray(1 shl 18) { -1 } else IntArray(0)

    val isExact get() = exact != null

    fun index(r: Int, g: Int, b: Int): Int {
        if (exact != null) exact[(r shl 16) or (g shl 8) or b]?.let { return it }
        if (exact != null) return nearest(r, g, b)
        val key = ((r shr 2) shl 12) or ((g shr 2) shl 6) or (b shr 2)
        var found = cache[key]
        if (found < 0) {
            found = nearest(r, g, b)
            cache[key] = found
        }
        return found
    }

    private fun nearest(r: Int, g: Int, b: Int): Int {
        var best = 0
        var bestDistance = Int.MAX_VALUE
        for (i in colors.indices) {
            val c = colors[i]
            val dr = r - ((c shr 16) and 255)
            val dg = g - ((c shr 8) and 255)
            val db = b - (c and 255)
            val d = 2 * dr * dr + 4 * dg * dg + db * db
            if (d < bestDistance) {
                bestDistance = d
                best = i
            }
        }
        return best
    }

    companion object {
        private const val LIMIT = 255

        /** Builds a palette from the pixels at the positions where [use] is true. */
        fun build(pixels: IntArray, use: BooleanArray): Palette {
            val exact = HashMap<Int, Int>()
            var fits = true
            for (i in pixels.indices) {
                if (!use[i]) continue
                val c = pixels[i] and 0xFFFFFF
                if (c !in exact) {
                    if (exact.size == LIMIT) {
                        fits = false
                        break
                    }
                    exact[c] = exact.size
                }
            }
            if (fits) {
                val colors = IntArray(maxOf(1, exact.size))
                exact.forEach { (color, i) -> colors[i] = color }
                return Palette(colors, exact)
            }
            return Palette(medianCut(pixels, use), null)
        }

        /** Median cut over a 15-bit histogram, followed by two refinement passes. */
        private fun medianCut(pixels: IntArray, use: BooleanArray): IntArray {
            val count = IntArray(32768)
            val sum = LongArray(32768 * 3)
            for (i in pixels.indices) {
                if (!use[i]) continue
                val c = pixels[i]
                val r = (c shr 16) and 255
                val g = (c shr 8) and 255
                val b = c and 255
                val k = ((r shr 3) shl 10) or ((g shr 3) shl 5) or (b shr 3)
                count[k]++
                sum[k * 3] += r.toLong()
                sum[k * 3 + 1] += g.toLong()
                sum[k * 3 + 2] += b.toLong()
            }
            val used = (0 until 32768).filter { count[it] > 0 }.toIntArray()
            fun channel(k: Int, c: Int) = (k shr (10 - 5 * c)) and 31

            class Box(val from: Int, val to: Int) {
                var axis = 0
                var score = 0L

                init {
                    var total = 0L
                    var range = 0
                    for (c in 0..2) {
                        var low = 31
                        var high = 0
                        for (i in from until to) {
                            val v = channel(used[i], c)
                            if (v < low) low = v
                            if (v > high) high = v
                        }
                        val weighted = (high - low) * intArrayOf(3, 4, 2)[c]
                        if (weighted > range) {
                            range = weighted
                            axis = c
                        }
                    }
                    for (i in from until to) total += count[used[i]]
                    score = if (to - from > 1) total * range else 0
                }
            }

            val boxes = arrayListOf(Box(0, used.size))
            while (boxes.size < LIMIT) {
                var pick = -1
                var best = 0L
                boxes.forEachIndexed { i, box ->
                    if (box.score > best) {
                        best = box.score
                        pick = i
                    }
                }
                if (pick < 0) break
                val box = boxes[pick]
                val sorted = used.copyOfRange(box.from, box.to).sortedBy { channel(it, box.axis) }
                sorted.forEachIndexed { i, v -> used[box.from + i] = v }
                var total = 0L
                for (v in sorted) total += count[v]
                var running = 0L
                var split = 0
                while (split < sorted.size - 1 && running + count[sorted[split]] <= total / 2) {
                    running += count[sorted[split]]
                    split++
                }
                val middle = box.from + split.coerceIn(1, sorted.size - 1)
                boxes[pick] = Box(box.from, middle)
                boxes.add(Box(middle, box.to))
            }

            fun mean(ks: Iterable<Int>): Int {
                var n = 0L
                val s = LongArray(3)
                for (k in ks) {
                    n += count[k]
                    for (c in 0..2) s[c] += sum[k * 3 + c]
                }
                if (n == 0L) return 0
                return ((s[0] / n).toInt() shl 16) or ((s[1] / n).toInt() shl 8) or (s[2] / n).toInt()
            }
            var colors = IntArray(boxes.size) { b -> mean((boxes[b].from until boxes[b].to).map { used[it] }) }
            repeat(2) {
                val palette = Palette(colors, null)
                val n = LongArray(colors.size)
                val s = LongArray(colors.size * 3)
                for (k in used) {
                    val total = count[k]
                    val p = palette.nearest(
                        (sum[k * 3] / total).toInt(), (sum[k * 3 + 1] / total).toInt(), (sum[k * 3 + 2] / total).toInt())
                    n[p] += total.toLong()
                    for (c in 0..2) s[p * 3 + c] += sum[k * 3 + c]
                }
                colors = IntArray(colors.size) { p ->
                    if (n[p] == 0L) colors[p]
                    else ((s[p * 3] / n[p]).toInt() shl 16) or ((s[p * 3 + 1] / n[p]).toInt() shl 8) or (s[p * 3 + 2] / n[p]).toInt()
                }
            }
            return colors
        }
    }
}

/**
 * Streaming animated GIF encoder with a palette per frame. Only the area that changed since the
 * previous frame is stored, with unchanged pixels left transparent.
 */
class GifWriter(
    private val out: OutputStream,
    private val width: Int,
    private val height: Int,
    loop: Boolean = true,
    private val dither: Dither = Dither.STABLE,
) {
    private class Pending(
        val x: Int, val y: Int, val w: Int, val h: Int, val colors: IntArray, val indices: ByteArray,
        val timeUs: Long,
    )

    private var reference: IntArray? = null
    private var pending: Pending? = null
    private var firstTime = 0L

    var frames = 0
        private set

    init {
        require(width in 1..65535 && height in 1..65535)
        out.write("GIF89a".toByteArray(Charsets.US_ASCII))
        word(width)
        word(height)
        out.write(0x70)
        out.write(0)
        out.write(0)
        if (loop) {
            out.write(byteArrayOf(0x21, -1, 11))
            out.write("NETSCAPE2.0".toByteArray(Charsets.US_ASCII))
            out.write(byteArrayOf(3, 1, 0, 0, 0))
        }
    }

    private fun word(v: Int) {
        out.write(v and 255)
        out.write((v shr 8) and 255)
    }

    /** Adds opaque ARGB pixels shown from [timeUs] until the next frame. */
    fun add(pixels: IntArray, timeUs: Long) {
        require(pixels.size == width * height)
        val previous = reference
        val changed = BooleanArray(pixels.size)
        var left = width
        var top = height
        var right = -1
        var bottom = -1
        for (i in pixels.indices) {
            if (previous != null && similar(previous[i], pixels[i])) continue
            changed[i] = true
            val x = i % width
            val y = i / width
            if (x < left) left = x
            if (x > right) right = x
            if (y < top) top = y
            if (y > bottom) bottom = y
        }
        if (right < 0) return // identical picture: the previous frame simply lasts longer
        if (previous == null) {
            reference = pixels.copyOf()
            firstTime = timeUs
        } else {
            for (i in pixels.indices) if (changed[i]) previous[i] = pixels[i]
        }
        flush(timeUs)

        val palette = Palette.build(pixels, changed)
        val transparent = palette.colors.size
        val w = right - left + 1
        val h = bottom - top + 1
        val indices = ByteArray(w * h) { transparent.toByte() }
        val mode = if (palette.isExact) Dither.NONE else dither
        var current = FloatArray((w + 2) * 3)
        var below = FloatArray((w + 2) * 3)
        for (row in 0 until h) {
            val reverse = mode == Dither.SMOOTH && row % 2 == 1
            for (step in 0 until w) {
                val column = if (reverse) w - 1 - step else step
                val i = (top + row) * width + left + column
                if (!changed[i]) continue
                val c = pixels[i]
                var r = (c shr 16) and 255
                var g = (c shr 8) and 255
                var b = c and 255
                if (mode == Dither.STABLE) {
                    val offset = (BAYER[((top + row) and 7) * 8 + ((left + column) and 7)] - 31.5f) / 64f * 20f
                    r = (r + offset).toInt().coerceIn(0, 255)
                    g = (g + offset).toInt().coerceIn(0, 255)
                    b = (b + offset).toInt().coerceIn(0, 255)
                } else if (mode == Dither.SMOOTH) {
                    val at = (column + 1) * 3
                    r = (r + current[at]).toInt().coerceIn(0, 255)
                    g = (g + current[at + 1]).toInt().coerceIn(0, 255)
                    b = (b + current[at + 2]).toInt().coerceIn(0, 255)
                }
                val index = palette.index(r, g, b)
                indices[row * w + column] = index.toByte()
                if (mode == Dither.SMOOTH) {
                    val chosen = palette.colors[index]
                    val errors = floatArrayOf(
                        (r - ((chosen shr 16) and 255)).toFloat(),
                        (g - ((chosen shr 8) and 255)).toFloat(),
                        (b - (chosen and 255)).toFloat(),
                    )
                    val forward = if (reverse) -1 else 1
                    for (k in 0..2) {
                        // Floyd-Steinberg, slightly damped to limit crawling noise.
                        val e = errors[k] * 0.85f / 16f
                        current[(column + 1 + forward) * 3 + k] += e * 7
                        below[(column + 1 - forward) * 3 + k] += e * 3
                        below[(column + 1) * 3 + k] += e * 5
                        below[(column + 1 + forward) * 3 + k] += e
                    }
                }
            }
            val swap = current
            current = below
            below = swap
            below.fill(0f)
        }
        pending = Pending(left, top, w, h, palette.colors, indices, timeUs)
    }

    private fun similar(a: Int, b: Int) =
        abs(((a shr 16) and 255) - ((b shr 16) and 255)) <= 3 &&
            abs(((a shr 8) and 255) - ((b shr 8) and 255)) <= 3 && abs((a and 255) - (b and 255)) <= 3

    /** Writes the waiting frame, whose display time ends at [untilUs]. */
    private fun flush(untilUs: Long) {
        val frame = pending ?: return
        pending = null
        // Rounding absolute times keeps the total duration exact.
        fun centiseconds(t: Long) = (t - firstTime + 5_000) / 10_000
        val delay = (centiseconds(untilUs) - centiseconds(frame.timeUs)).coerceIn(2, 65535).toInt()
        val transparent = frame.colors.size
        var bits = 1
        while ((1 shl bits) < transparent + 1) bits++
        out.write(byteArrayOf(0x21, -7, 4, 0x05))
        word(delay)
        out.write(transparent)
        out.write(0)
        out.write(0x2C)
        word(frame.x)
        word(frame.y)
        word(frame.w)
        word(frame.h)
        out.write(0x80 or (bits - 1))
        for (i in 0 until (1 shl bits)) {
            val c = if (i < frame.colors.size) frame.colors[i] else 0
            out.write((c shr 16) and 255)
            out.write((c shr 8) and 255)
            out.write(c and 255)
        }
        Lzw.encode(frame.indices, maxOf(2, bits), out)
        frames++
    }

    /** Completes the file. The last frame is shown until [endUs]. */
    fun finish(endUs: Long) {
        flush(endUs)
        out.write(0x3B)
        out.flush()
    }

    private companion object {
        val BAYER = IntArray(64) { i ->
            val x = i % 8
            val y = i / 8
            var v = 0
            var bit = 0
            var mask = 4
            while (mask > 0) {
                val a = if (x and mask != 0) 1 else 0
                val b = if (y and mask != 0) 1 else 0
                v = v or (((a xor b) shl 1 or b) shl bit)
                bit += 2
                mask = mask shr 1
            }
            v
        }
    }
}

internal object Lzw {
    fun encode(data: ByteArray, minimum: Int, out: OutputStream) {
        out.write(minimum)
        val block = ByteArray(255)
        var length = 0
        var bits = 0
        var held = 0
        fun byte(v: Int) {
            block[length++] = v.toByte()
            if (length == 255) {
                out.write(length)
                out.write(block, 0, length)
                length = 0
            }
        }
        val clear = 1 shl minimum
        var size = minimum + 1
        var next = clear + 2
        fun emit(code: Int) {
            bits = bits or (code shl held)
            held += size
            while (held >= 8) {
                byte(bits and 255)
                bits = bits ushr 8
                held -= 8
            }
        }
        val keys = IntArray(8192) { -1 }
        val values = IntArray(8192)
        emit(clear)
        var prefix = data[0].toInt() and 255
        for (i in 1 until data.size) {
            val k = data[i].toInt() and 255
            val key = (prefix shl 8) or k
            var slot = ((key * -0x61c88647) ushr 19) and 8191
            while (keys[slot] != -1 && keys[slot] != key) slot = (slot + 1) and 8191
            if (keys[slot] == key) {
                prefix = values[slot]
                continue
            }
            emit(prefix)
            if (next < 4096) {
                keys[slot] = key
                values[slot] = next
                if (next == (1 shl size) && size < 12) size++
                next++
            } else {
                emit(clear)
                keys.fill(-1)
                size = minimum + 1
                next = clear + 2
            }
            prefix = k
        }
        emit(prefix)
        if (next == (1 shl size) && size < 12) size++
        emit(clear + 1)
        if (held > 0) byte(bits and 255)
        if (length > 0) {
            out.write(length)
            out.write(block, 0, length)
        }
        out.write(0)
    }

    /** Decodes into [into], stopping at the end code or when full. */
    fun decode(data: ByteArray, length: Int, minimum: Int, into: ByteArray) {
        if (minimum !in 1..11) return
        val clear = 1 shl minimum
        val prefix = IntArray(4096)
        val suffix = ByteArray(4096)
        val stack = ByteArray(4097)
        var size = minimum + 1
        var next = clear + 2
        var previous = -1
        var first = 0
        var bits = 0
        var held = 0
        var at = 0
        var written = 0
        while (written < into.size) {
            while (held < size) {
                if (at >= length) return
                bits = bits or ((data[at++].toInt() and 255) shl held)
                held += 8
            }
            val code = bits and ((1 shl size) - 1)
            bits = bits ushr size
            held -= size
            if (code == clear) {
                size = minimum + 1
                next = clear + 2
                previous = -1
                continue
            }
            if (code == clear + 1) return
            if (previous < 0) {
                if (code >= clear) return
                into[written++] = code.toByte()
                previous = code
                first = code
                continue
            }
            if (code > next) return
            var top = 0
            var walk = code
            if (code == next) {
                stack[top++] = first.toByte()
                walk = previous
            }
            while (walk >= clear + 2) {
                stack[top++] = suffix[walk]
                walk = prefix[walk]
            }
            first = walk
            stack[top++] = walk.toByte()
            while (top > 0 && written < into.size) into[written++] = stack[--top]
            if (next < 4096) {
                prefix[next] = previous
                suffix[next] = first.toByte()
                next++
                if (next == (1 shl size) && size < 12) size++
            }
            previous = code
        }
    }
}

/** Reads animated GIFs, composing each frame the way a viewer would show it. */
object GifDecoder {
    class Malformed(message: String) : Exception(message)

    fun size(data: ByteArray): Pair<Int, Int> {
        if (data.size < 13 || String(data, 0, 3, Charsets.US_ASCII) != "GIF") throw Malformed("Not a GIF file")
        val w = (data[6].toInt() and 255) or ((data[7].toInt() and 255) shl 8)
        val h = (data[8].toInt() and 255) or ((data[9].toInt() and 255) shl 8)
        if (w !in 1..4096 || h !in 1..4096) throw Malformed("The GIF dimensions are not supported")
        return w to h
    }

    /**
     * Calls [onFrame] with the full ARGB canvas (transparent pixels are 0) and its duration. The
     * array is reused. Return false to stop. A truncated file ends after its last complete frame.
     */
    fun decode(data: ByteArray, onFrame: (canvas: IntArray, delayMs: Int) -> Boolean): Int {
        val (width, height) = size(data)
        var at = 13
        var count = 0
        fun byte(): Int = data[at++].toInt() and 255
        fun word(): Int = byte() or (byte() shl 8)
        fun table(entries: Int) = IntArray(entries) { 0xFF000000.toInt() or (byte() shl 16) or (byte() shl 8) or byte() }
        try {
            val packed = data[10].toInt() and 255
            val global = if (packed and 0x80 != 0) table(2 shl (packed and 7)) else null
            val canvas = IntArray(width * height)
            var delay = 0
            var transparent = -1
            var disposal = 0
            var blocks = ByteArray(1 shl 16)
            while (true) {
                when (byte()) {
                    0x21 -> {
                        val label = byte()
                        if (label == 0xF9 && (data[at].toInt() and 255) == 4) {
                            at++
                            val flags = byte()
                            disposal = (flags shr 2) and 7
                            delay = word()
                            val index = byte()
                            transparent = if (flags and 1 != 0) index else -1
                        }
                        while (true) {
                            val n = byte()
                            if (n == 0) break
                            at += n
                        }
                    }
                    0x2C -> {
                        val x = word()
                        val y = word()
                        val w = word()
                        val h = word()
                        val flags = byte()
                        val colors = if (flags and 0x80 != 0) table(2 shl (flags and 7))
                        else global ?: throw Malformed("The GIF has no colour table")
                        val minimum = byte()
                        var length = 0
                        while (true) {
                            val n = byte()
                            if (n == 0) break
                            if (length + n > blocks.size) blocks = blocks.copyOf(maxOf(blocks.size * 2, length + n))
                            data.copyInto(blocks, length, at, at + n)
                            at += n
                            length += n
                        }
                        if (w.toLong() * h > 16_777_216L) throw Malformed("A GIF frame is too large")
                        val indices = ByteArray(w * h)
                        // Pixels missing from damaged data stay transparent.
                        if (transparent >= 0) indices.fill(transparent.toByte())
                        Lzw.decode(blocks, length, minimum, indices)
                        val saved = if (disposal == 3) canvas.copyOf() else null
                        val rows = if (flags and 0x40 != 0) interlaced(h) else null
                        for (row in 0 until h) {
                            val target = y + (rows?.get(row) ?: row)
                            if (target >= height) continue
                            for (column in 0 until minOf(w, width - x)) {
                                val index = indices[row * w + column].toInt() and 255
                                if (index != transparent && index < colors.size) {
                                    canvas[target * width + x + column] = colors[index]
                                }
                            }
                        }
                        count++
                        // Very short delays are shown as 100 ms by common viewers.
                        if (!onFrame(canvas, if (delay <= 1) 100 else delay * 10)) return count
                        if (disposal == 2) {
                            for (row in y until minOf(height, y + h)) {
                                if (x < width) canvas.fill(0, row * width + x, row * width + minOf(width, x + w))
                            }
                        } else saved?.copyInto(canvas)
                        delay = 0
                        transparent = -1
                        disposal = 0
                    }
                    0x3B -> break
                    else -> break
                }
            }
        } catch (e: IndexOutOfBoundsException) {
            if (count == 0) throw Malformed("The GIF is truncated")
        }
        if (count == 0) throw Malformed("The GIF contains no pictures")
        return count
    }

    private fun interlaced(height: Int): IntArray {
        val order = IntArray(height)
        var i = 0
        for ((start, step) in listOf(0 to 8, 4 to 8, 2 to 4, 1 to 2)) {
            var row = start
            while (row < height) {
                order[i++] = row
                row += step
            }
        }
        return order
    }
}
