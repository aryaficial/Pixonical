package com.mediastudio.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Receives interleaved float frames. */
fun interface FrameConsumer {
    fun accept(data: FloatArray, frames: Int)
}

/** A streaming audio effect on interleaved float frames. The array passed in may be modified. */
interface PcmStage {
    fun process(data: FloatArray, frames: Int, next: FrameConsumer)
    fun flush(next: FrameConsumer) = Unit
}

/** Adapts 16-bit input through a series of stages into a 16-bit [sink]. */
class PcmChain(
    private val inChannels: Int,
    private val outChannels: Int,
    private val stages: List<PcmStage>,
    private val sink: PcmSink,
) : PcmSink {
    private var floats = FloatArray(0)
    private var shorts = ShortArray(0)
    private val ends: List<FrameConsumer>

    init {
        var next = FrameConsumer { data, frames ->
            val count = frames * outChannels
            if (shorts.size < count) shorts = ShortArray(count)
            for (i in 0 until count) shorts[i] = PcmAdapter.clip(data[i] * 32768f)
            if (count > 0) sink.write(shorts, count)
        }
        val list = ArrayList<FrameConsumer>()
        list.add(next)
        for (stage in stages.asReversed()) {
            val following = next
            next = FrameConsumer { data, frames -> stage.process(data, frames, following) }
            list.add(0, next)
        }
        ends = list
    }

    override fun write(samples: ShortArray, count: Int) {
        val frames = count / inChannels
        val size = frames * outChannels
        if (floats.size < size) floats = FloatArray(size)
        ChannelMix.convert(samples, frames, inChannels, outChannels, floats)
        ends[0].accept(floats, frames)
    }

    override fun finish() {
        stages.forEachIndexed { i, stage -> stage.flush(ends[i + 1]) }
        sink.finish()
    }

    override fun close() = sink.close()
}

object ChannelMix {
    /** Converts to floats in -1..1 while mapping the channel layout. */
    fun convert(input: ShortArray, frames: Int, from: Int, to: Int, out: FloatArray) {
        for (f in 0 until frames) {
            val base = f * from
            if (from == to) {
                for (c in 0 until to) out[f * to + c] = input[base + c] / 32768f
            } else if (to == 1) {
                // The first two channels carry the main mix.
                val n = minOf(from, 2)
                var sum = 0f
                for (c in 0 until n) sum += input[base + c] / 32768f
                out[f] = sum / n
            } else {
                for (c in 0 until to) out[f * to + c] = input[base + minOf(c, from - 1)] / 32768f
            }
        }
    }
}

object Loudness {
    fun dbToGain(db: Float): Float = 10f.pow(db / 20f)
    fun gainToDb(gain: Float): Float = if (gain <= 0f) -120f else 20f * log10(gain)

    fun peak(samples: ShortArray, count: Int): Float {
        var peak = 0
        for (i in 0 until count) peak = maxOf(peak, abs(samples[i].toInt()))
        return peak / 32768f
    }

    /** Gain that brings [peak] to [targetDb] dBFS. Silence is left unchanged. */
    fun normalizeGain(peak: Float, targetDb: Float): Float = if (peak < 1e-4f) 1f else dbToGain(targetDb) / peak
}

class GainStage(private val gain: Float, private val channels: Int) : PcmStage {
    override fun process(data: FloatArray, frames: Int, next: FrameConsumer) {
        for (i in 0 until frames * channels) data[i] *= gain
        next.accept(data, frames)
    }
}

/** Linear fades at the start and end of a clip [totalFrames] long. */
class FadeStage(
    private val channels: Int,
    private val totalFrames: Long,
    private val inFrames: Long,
    private val outFrames: Long,
) : PcmStage {
    private var position = 0L

    override fun process(data: FloatArray, frames: Int, next: FrameConsumer) {
        for (f in 0 until frames) {
            var g = 1f
            if (inFrames > 0 && position < inFrames) g = position.toFloat() / inFrames
            if (outFrames > 0) {
                val left = totalFrames - position
                if (left < outFrames) g *= (left.toFloat() / outFrames).coerceIn(0f, 1f)
            }
            if (g != 1f) for (c in 0 until channels) data[f * channels + c] *= g
            position++
        }
        next.accept(data, frames)
    }
}

/**
 * Look-ahead peak limiter: the gain reaches its target before a loud peak arrives, so output never
 * exceeds [ceiling] and is untouched when the signal stays below it.
 */
class LimiterStage(rate: Int, private val channels: Int, private val ceiling: Float = 0.98f) : PcmStage {
    private val window = (rate * 0.004f).roundToInt().coerceAtLeast(1)
    private val release = 1f / (rate * 0.08f)
    private val delay = FloatArray(window * channels)
    private val history = FloatArray(window) { 1f }
    private var historySum = window.toDouble()
    private val minValues = FloatArray(window)
    private val minTimes = LongArray(window)
    private var head = 0
    private var size = 0
    private var time = 0L
    private var held = 1f
    private var out = FloatArray(0)

    override fun process(data: FloatArray, frames: Int, next: FrameConsumer) {
        if (out.size < frames * channels) out = FloatArray(frames * channels)
        var produced = 0
        for (f in 0 until frames) {
            var peak = 0f
            for (c in 0 until channels) peak = maxOf(peak, abs(data[f * channels + c]))
            val required = if (peak > ceiling) ceiling / peak else 1f
            // Sliding minimum over the window, held in a monotonic ring queue.
            if (size > 0 && minTimes[head] <= time - window) {
                head = (head + 1) % window
                size--
            }
            while (size > 0 && minValues[(head + size - 1) % window] >= required) size--
            minValues[(head + size) % window] = required
            minTimes[(head + size) % window] = time
            size++
            held = minOf(minValues[head], held + (1 - held) * release)
            val slot = (time % window).toInt()
            historySum += held - history[slot]
            history[slot] = held
            for (c in 0 until channels) delay[slot * channels + c] = data[f * channels + c]
            if (time >= window - 1) {
                val oldest = ((time + 1) % window).toInt()
                val gain = (historySum / window).toFloat()
                for (c in 0 until channels) {
                    out[produced * channels + c] = (delay[oldest * channels + c] * gain).coerceIn(-ceiling, ceiling)
                }
                produced++
            }
            time++
        }
        if (produced > 0) next.accept(out, produced)
    }

    override fun flush(next: FrameConsumer) {
        val pending = minOf(time, (window - 1).toLong()).toInt()
        if (pending == 0) return
        // Feeding silence pushes the delayed frames out; only the real ones are forwarded.
        var remaining = pending
        val silence = FloatArray((window - 1) * channels)
        process(silence, window - 1) { data, frames ->
            val n = minOf(frames, remaining)
            if (n > 0) next.accept(data, n)
            remaining -= n
        }
    }
}

/** Growable FIFO of interleaved frames. */
internal class FrameQueue(private val channels: Int) {
    var data = FloatArray(channels * 4096)
        private set
    var frames = 0
        private set

    /** Absolute index of the first buffered frame. */
    var start = 0L
        private set

    fun add(source: FloatArray, count: Int) {
        val needed = (frames + count) * channels
        if (needed > data.size) data = data.copyOf(maxOf(needed, data.size * 2))
        source.copyInto(data, frames * channels, 0, count * channels)
        frames += count
    }

    fun dropBefore(index: Long) {
        val n = (index - start).coerceIn(0L, frames.toLong()).toInt()
        if (n <= 0) return
        data.copyInto(data, 0, n * channels, frames * channels)
        frames -= n
        start += n
    }
}

/** Band-limited sample rate conversion with a windowed-sinc kernel. */
class ResampleStage(private val inRate: Double, private val outRate: Double, private val channels: Int) : PcmStage {
    private val step = inRate / outRate
    private val cutoff = minOf(1.0, outRate / inRate) * 0.96
    private val half = (16 / cutoff).toInt() + 1
    private val phases = 256
    private val table = FloatArray(half * phases + 2) { i ->
        val x = i.toDouble() / phases
        if (x >= half) 0f else {
            val s = if (x == 0.0) 1.0 else sin(PI * x * cutoff) / (PI * x * cutoff)
            val w = 0.42 + 0.5 * cos(PI * x / half) + 0.08 * cos(2 * PI * x / half)
            (s * cutoff * w).toFloat()
        }
    }
    private val queue = FrameQueue(channels)
    private var produced = 0L
    private var consumed = 0L
    private val out = FloatArray(2048 * channels)

    override fun process(data: FloatArray, frames: Int, next: FrameConsumer) {
        queue.add(data, frames)
        consumed += frames
        run(consumed - half, next)
    }

    override fun flush(next: FrameConsumer) = run(consumed, next)

    private fun run(limit: Long, next: FrameConsumer) {
        var n = 0
        val sum = FloatArray(channels)
        while (true) {
            val position = produced * step
            if (position >= limit - 1e-9) break
            val centre = floor(position).toLong()
            val first = maxOf(centre - half + 1, queue.start)
            val last = minOf(centre + half, consumed - 1)
            sum.fill(0f)
            var weight = 0f
            for (i in first..last) {
                val d = abs(i - position) * phases
                val k = d.toInt()
                if (k >= half * phases) continue
                val w = table[k] + (table[k + 1] - table[k]) * (d - k).toFloat()
                weight += w
                val at = (i - queue.start).toInt() * channels
                for (c in 0 until channels) sum[c] += queue.data[at + c] * w
            }
            val norm = if (abs(weight) > 1e-6f) 1f / weight else 0f
            for (c in 0 until channels) out[n * channels + c] = sum[c] * norm
            n++
            produced++
            if (n == 2048) {
                next.accept(out, n)
                n = 0
            }
        }
        if (n > 0) next.accept(out, n)
        queue.dropBefore(floor(produced * step).toLong() - half)
    }
}

/**
 * Changes duration without changing pitch (WSOLA): overlapping slices are re-spaced, each shifted
 * slightly to line up with the waveform before it.
 */
class TimeStretchStage(rate: Int, private val channels: Int, private val speed: Double) : PcmStage {
    private val hop = (rate * 0.02).toInt().coerceAtLeast(32)
    private val size = hop * 2
    private val search = (rate * 0.008).toInt().coerceAtLeast(8)
    private val window = FloatArray(size) { (0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() }
    private val queue = FrameQueue(channels)
    private val tail = FloatArray(hop * channels)
    private val out = FloatArray(hop * channels)
    private var consumed = 0L
    private var index = 0L
    private var previous = -1L
    private var emitted = 0L

    override fun process(data: FloatArray, frames: Int, next: FrameConsumer) {
        queue.add(data, frames)
        consumed += frames
        while (true) {
            val nominal = (index * hop * speed).toLong()
            val needed = maxOf(nominal + search + size, previous + hop + size)
            if (needed > consumed) break
            step(nominal, next)
        }
    }

    override fun flush(next: FrameConsumer) {
        val total = (consumed / speed).toLong()
        val padding = FloatArray((size + search) * 2 * channels)
        var guard = 0
        while (emitted < total && guard++ < 1000) {
            val nominal = (index * hop * speed).toLong()
            while (maxOf(nominal + search + size, previous + hop + size) > queue.start + queue.frames) {
                queue.add(padding, (size + search) * 2)
            }
            step(nominal) { d, n ->
                val keep = minOf(n.toLong(), total - (emitted - n)).toInt()
                if (keep > 0) next.accept(d, keep)
            }
        }
    }

    private fun mono(frame: Long): Float {
        val at = (frame - queue.start).toInt() * channels
        var s = 0f
        for (c in 0 until channels) s += queue.data[at + c]
        return s
    }

    private fun similarity(a: Long, b: Long): Float {
        var cross = 0f
        var energy = 1e-9f
        var i = 0
        while (i < hop) {
            val x = mono(a + i)
            cross += x * mono(b + i)
            energy += x * x
            i += 2
        }
        return cross / sqrt(energy)
    }

    private fun step(nominal: Long, next: FrameConsumer) {
        var chosen = nominal
        if (previous >= 0) {
            val target = previous + hop
            val low = maxOf(queue.start, nominal - search)
            val high = nominal + search
            var best = -Float.MAX_VALUE
            // Coarse search followed by refinement around the best candidate.
            var p = low
            while (p <= high) {
                val s = similarity(p, target)
                if (s > best) {
                    best = s
                    chosen = p
                }
                p += 4
            }
            val centre = chosen
            for (q in maxOf(low, centre - 3)..minOf(high, centre + 3)) {
                val s = similarity(q, target)
                if (s > best) {
                    best = s
                    chosen = q
                }
            }
        }
        val at = (chosen - queue.start).toInt() * channels
        for (f in 0 until hop) {
            for (c in 0 until channels) {
                val k = f * channels + c
                val head = queue.data[at + k]
                // The very first slice has nothing to overlap with.
                out[k] = if (previous < 0) head else tail[k] + head * window[f]
                tail[k] = queue.data[at + hop * channels + k] * window[f + hop]
            }
        }
        previous = chosen
        index++
        emitted += hop
        next.accept(out, hop)
        queue.dropBefore(minOf(previous + hop, (index * hop * speed).toLong() - search))
    }
}

object PcmOrder {
    /** Reverses the order of whole frames in place, keeping channels together. */
    fun reverseFrames(data: ShortArray, frames: Int, channels: Int) {
        var a = 0
        var b = frames - 1
        while (a < b) {
            for (c in 0 until channels) {
                val t = data[a * channels + c]
                data[a * channels + c] = data[b * channels + c]
                data[b * channels + c] = t
            }
            a++
            b--
        }
    }
}
