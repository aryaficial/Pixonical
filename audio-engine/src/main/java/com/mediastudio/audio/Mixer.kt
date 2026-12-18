package com.mediastudio.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min

/** Random access to stereo 16 bit sound at the mixing rate. */
interface PcmSource : Closeable {
    val frames: Long

    /** Fills [out] (interleaved stereo) from [start]. @return frames read. */
    fun read(start: Long, out: ShortArray, count: Int): Int

    /** Whether the range can be read now; false only while the sound is still being decoded. */
    fun ready(start: Long, count: Int): Boolean = true
    override fun close() = Unit
}

/** A raw stereo PCM file with a small read-ahead buffer. */
class FilePcmSource(file: File) : PcmSource {
    private val access = RandomAccessFile(file, "r")
    override val frames: Long = access.length() / 4
    private val bytes = ByteArray(BLOCK * 4)
    private val block = ShortArray(BLOCK * 2)
    private var blockStart = -1L
    private var blockFrames = 0

    override fun read(start: Long, out: ShortArray, count: Int): Int {
        var done = 0
        while (done < count) {
            val at = start + done
            if (at < 0 || at >= frames) break
            if (blockStart < 0 || at < blockStart || at >= blockStart + blockFrames) load(at)
            if (blockFrames == 0) break
            val offset = (at - blockStart).toInt()
            val n = min(count - done, blockFrames - offset)
            System.arraycopy(block, offset * 2, out, done * 2, n * 2)
            done += n
        }
        return done
    }

    private fun load(at: Long) {
        blockStart = at
        access.seek(at * 4)
        val wanted = min(BLOCK.toLong(), frames - at).toInt() * 4
        var got = 0
        while (got < wanted) {
            val n = access.read(bytes, got, wanted - got)
            if (n < 0) break
            got += n
        }
        blockFrames = got / 4
        ByteBuffer.wrap(bytes, 0, blockFrames * 4).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            .get(block, 0, blockFrames * 2)
    }

    override fun close() = access.close()

    private companion object {
        const val BLOCK = 8192
    }
}

/** Sound held in memory, for tests and short material. */
class ArrayPcmSource(private val data: ShortArray) : PcmSource {
    override val frames = data.size / 2L
    override fun read(start: Long, out: ShortArray, count: Int): Int {
        if (start < 0 || start >= frames) return 0
        val n = min(count.toLong(), frames - start).toInt()
        System.arraycopy(data, start.toInt() * 2, out, 0, n * 2)
        return n
    }
}

/** One stretch of a source placed on the output timeline. All positions are in frames. */
data class MixSegment(
    val source: PcmSource,
    val start: Long,
    val length: Long,
    val sourceStart: Double,
    /** Source frames consumed per output frame. */
    val speed: Double = 1.0,
    val gain: Float = 1f,
    val fadeIn: Long = 0,
    val fadeOut: Long = 0,
)

/**
 * Adds overlapping segments together. The editor preview and the exported file use the same
 * mixer. Rendering is stateless, so any position can be requested.
 */
class Mixer(private val segments: List<MixSegment>) {
    val length: Long = segments.maxOfOrNull { it.start + it.length } ?: 0L
    private var raw = ShortArray(0)

    /** Whether [render] would hear everything in the range; false while a file is still being read. */
    fun ready(from: Long, count: Int): Boolean = segments.all { s ->
        val first = max(from, s.start)
        val last = min(from + count, s.start + s.length)
        if (s.gain <= 0f || first >= last) true
        else {
            val sourceFirst = floor(s.sourceStart + (first - s.start) * s.speed).toLong()
            s.source.ready(sourceFirst, ((last - first) * s.speed).toInt() + 3)
        }
    }

    /** Renders [count] stereo frames starting at [from] into [out]. */
    fun render(from: Long, out: ShortArray, count: Int) {
        val sum = FloatArray(count * 2)
        for (s in segments) {
            if (s.gain <= 0f) continue
            val first = max(from, s.start)
            val last = min(from + count, s.start + s.length)
            if (first >= last) continue
            add(s, first, (last - first).toInt(), sum, (first - from).toInt())
        }
        for (i in 0 until count * 2) out[i] = limit(sum[i])
    }

    private fun add(s: MixSegment, first: Long, n: Int, sum: FloatArray, at: Int) {
        val local = first - s.start
        val position = s.sourceStart + local * s.speed
        val sourceFirst = floor(position).toLong()
        val needed = (n * s.speed).toInt() + 3
        if (raw.size < needed * 2) raw = ShortArray(needed * 2)
        val got = s.source.read(sourceFirst, raw, needed)
        if (got <= 0) return
        val exact = s.speed == 1.0 && position == sourceFirst.toDouble()
        for (i in 0 until n) {
            var gain = s.gain
            val frame = local + i
            if (frame < s.fadeIn) gain *= frame.toFloat() / s.fadeIn
            val remaining = s.length - 1 - frame
            if (remaining < s.fadeOut) gain *= remaining.toFloat() / s.fadeOut
            if (exact) {
                if (i >= got) break
                sum[(at + i) * 2] += raw[i * 2] * gain
                sum[(at + i) * 2 + 1] += raw[i * 2 + 1] * gain
            } else {
                val p = position - sourceFirst + i * s.speed
                val k = p.toInt()
                if (k >= got) break
                val t = (p - k).toFloat()
                val next = min(k + 1, got - 1)
                for (c in 0..1) {
                    val a = raw[k * 2 + c]
                    val b = raw[next * 2 + c]
                    sum[(at + i) * 2 + c] += (a + (b - a) * t) * gain
                }
            }
        }
    }

    /** Leaves normal levels untouched and rounds off peaks that would clip. */
    private fun limit(v: Float): Short {
        val magnitude = abs(v)
        if (magnitude <= KNEE) return v.toInt().toShort()
        val over = (magnitude - KNEE) / (CEILING - KNEE)
        val soft = KNEE + (CEILING - KNEE) * (over / (1f + over))
        return (if (v < 0) -soft else soft).toInt().toShort()
    }

    companion object {
        const val RATE = 48_000
        private const val KNEE = 29_000f
        private const val CEILING = 32_767f

        fun frames(timeUs: Long): Long = timeUs * RATE / 1_000_000
        fun timeUs(frames: Long): Long = frames * 1_000_000 / RATE
    }
}

/** A piece of a file that should be heard at a position on a timeline. */
data class SoundNeed(
    val uri: String,
    val startUs: Long,
    val inUs: Long,
    val outUs: Long,
    val speed: Float = 1f,
    val keepPitch: Boolean = true,
    val gain: Float = 1f,
    val fadeInUs: Long = 0,
    val fadeOutUs: Long = 0,
) {
    val durationUs: Long get() = ((outUs - inUs) / speed.toDouble()).toLong()
}
