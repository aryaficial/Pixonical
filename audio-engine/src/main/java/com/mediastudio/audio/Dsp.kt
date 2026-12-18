package com.mediastudio.audio

import java.util.PriorityQueue
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** In-place radix-2 FFT with precomputed tables. */
class Fft(val size: Int) {
    private val cosTable = FloatArray(size / 2) { cos(2 * PI * it / size).toFloat() }
    private val sinTable = FloatArray(size / 2) { sin(2 * PI * it / size).toFloat() }
    private val reversed: IntArray

    init {
        require(size >= 2 && size and (size - 1) == 0) { "Size must be a power of two" }
        val bits = Integer.numberOfTrailingZeros(size)
        reversed = IntArray(size) { Integer.reverse(it) ushr (32 - bits) }
    }

    fun transform(re: FloatArray, im: FloatArray, inverse: Boolean) {
        for (i in 0 until size) {
            val j = reversed[i]
            if (j > i) {
                var t = re[i]; re[i] = re[j]; re[j] = t
                t = im[i]; im[i] = im[j]; im[j] = t
            }
        }
        var half = 1
        while (half < size) {
            val step = size / (half * 2)
            var start = 0
            while (start < size) {
                var k = 0
                for (i in start until start + half) {
                    val j = i + half
                    val wr = cosTable[k]
                    val wi = if (inverse) sinTable[k] else -sinTable[k]
                    val tr = re[j] * wr - im[j] * wi
                    val ti = re[j] * wi + im[j] * wr
                    re[j] = re[i] - tr
                    im[j] = im[i] - ti
                    re[i] += tr
                    im[i] += ti
                    k += step
                }
                start += half * 2
            }
            half *= 2
        }
        if (inverse) {
            val scale = 1f / size
            for (i in 0 until size) {
                re[i] *= scale
                im[i] *= scale
            }
        }
    }
}

/** Second-order Butterworth high-pass or low-pass filter (RBJ cookbook). */
class Biquad private constructor(
    private val b0: Double, private val b1: Double, private val b2: Double,
    private val a1: Double, private val a2: Double,
) {
    private var z1 = 0.0
    private var z2 = 0.0

    fun process(data: FloatArray, count: Int) {
        for (i in 0 until count) {
            val x = data[i].toDouble()
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            data[i] = y.toFloat()
        }
    }

    companion object {
        fun highPass(cutoff: Double, rate: Int) = build(cutoff, rate, true)
        fun lowPass(cutoff: Double, rate: Int) = build(cutoff, rate, false)

        private fun build(cutoff: Double, rate: Int, high: Boolean): Biquad {
            val w = 2 * PI * cutoff.coerceIn(10.0, rate * 0.45) / rate
            val c = cos(w)
            val alpha = sin(w) / (2 * sqrt(0.5))
            val a0 = 1 + alpha
            val edge = if (high) (1 + c) / 2 else (1 - c) / 2
            val middle = if (high) -(1 + c) else 1 - c
            return Biquad(edge / a0, middle / a0, edge / a0, -2 * c / a0, (1 - alpha) / a0)
        }
    }
}

/** Soft gate: attenuates passages below the threshold with a fast attack and slow release. */
class NoiseGate(thresholdDb: Float, rate: Int, private val floor: Float = 0.1f) {
    private val threshold = 10f.pow(thresholdDb / 20f)
    private val attack = exp(-1.0 / (0.003 * rate)).toFloat()
    private val release = exp(-1.0 / (0.12 * rate)).toFloat()
    private var envelope = 0f
    private var gain = 1f

    fun process(data: FloatArray, count: Int) {
        for (i in 0 until count) {
            val level = abs(data[i])
            envelope = if (level > envelope) level else envelope * release + level * (1 - release)
            val wanted = if (envelope >= threshold) 1f else {
                val r = envelope / threshold
                floor + (1 - floor) * r * r
            }
            val k = if (wanted > gain) attack else release
            gain = gain * k + wanted * (1 - k)
            data[i] *= gain
        }
    }
}

/** Square-root Hann window, used for both analysis and synthesis. */
private fun rootHann(size: Int) = FloatArray(size) { sqrt(0.5 - 0.5 * cos(2 * PI * it / size)).toFloat() }

/**
 * Collects the noise spectrum. Feed power spectra frame by frame; either every frame of a
 * user-selected noise-only region, or the whole signal with [keepQuietest] set so that only
 * the quietest frames are used.
 */
class NoiseProfiler(private val frameSize: Int, private val keepQuietest: Int?) {
    private val fft = Fft(frameSize)
    private val window = rootHann(frameSize)
    private val re = FloatArray(frameSize)
    private val im = FloatArray(frameSize)
    private val bins = frameSize / 2 + 1

    private class Frame(val energy: Double, val power: FloatArray)

    private val quiet = PriorityQueue<Frame>(11) { a, b -> b.energy.compareTo(a.energy) }
    private val sum = DoubleArray(bins)
    private var count = 0

    /** [channels] holds one array of [frameSize] samples per channel. */
    fun add(channels: List<FloatArray>) {
        val power = FloatArray(bins)
        for (data in channels) {
            for (i in 0 until frameSize) {
                re[i] = data[i] * window[i]
                im[i] = 0f
            }
            fft.transform(re, im, false)
            for (k in 0 until bins) power[k] += (re[k] * re[k] + im[k] * im[k]) / channels.size
        }
        var energy = 0.0
        for (v in power) energy += v
        // Digital silence says nothing about the recording's noise.
        if (energy < 1e-7) return
        if (keepQuietest == null) {
            for (k in 0 until bins) sum[k] += power[k].toDouble()
            count++
        } else {
            quiet.add(Frame(energy, power))
            if (quiet.size > keepQuietest) quiet.poll()
        }
    }

    /** Mean noise power per bin, or all zeros if nothing usable was supplied. */
    fun profile(): FloatArray {
        if (keepQuietest == null) {
            return FloatArray(bins) { if (count == 0) 0f else (sum[it] / count).toFloat() }
        }
        if (quiet.isEmpty()) return FloatArray(bins)
        val total = DoubleArray(bins)
        quiet.forEach { f -> for (k in 0 until bins) total[k] += f.power[k].toDouble() }
        // The quietest frames underestimate average noise, so compensate.
        return FloatArray(bins) { (total[it] / quiet.size * 1.5).toFloat() }
    }
}

/**
 * Streaming STFT noise reducer for one channel. Output has exactly the same length and alignment
 * as the input.
 *
 * With [adaptive] set, [noise] is only the starting estimate: the noise spectrum is then tracked
 * bin by bin while the audio plays (speech-presence weighted averaging, with a sliding minimum
 * that catches sudden rises in level). Without it the profile stays fixed, which is right when
 * the user has pointed at a noise-only region. Suppression is a decision-directed Wiener gain
 * pushed down to a floor wherever no signal is likely to be present.
 */
class SpectralDenoiser(
    private val frameSize: Int,
    noise: FloatArray,
    strength: Float,
    rate: Int = 44100,
    private val adaptive: Boolean = false,
    /** Lowers the gains of frame n (its number and the gain of every bin) once they are worked out; see [VoiceTrack]. */
    private val shape: ((Int, FloatArray) -> Unit)? = null,
) {
    private var frameNo = 0
    private val hop = frameSize / 4
    private val fft = Fft(frameSize)
    private val window = rootHann(frameSize)
    private val bins = frameSize / 2 + 1
    private val amount = strength.coerceIn(0f, 1f)
    private val gainFloor = 10f.pow(-amount * 36f / 20f)
    private val overSubtraction = 1f + amount * 1.5f

    private val input = FloatArray(frameSize)
    private var filled = frameSize - hop // leading zeros give full overlap at the start
    private val overlap = FloatArray(frameSize)
    private var toDrop = frameSize - hop
    private val previousClean = FloatArray(bins)
    private val gains = FloatArray(bins)
    private val re = FloatArray(frameSize)
    private val im = FloatArray(frameSize)
    private var received = 0L
    private var emitted = 0L

    private val estimate = noise.copyOf()
    private val power = FloatArray(bins)
    private val smoothed = FloatArray(bins)
    private val presence = FloatArray(bins)
    // Minimum of the smoothed spectrum over about three seconds, kept as a ring of sub-windows.
    private val subLength = maxOf(1, (rate * 3L / MINIMA / hop).toInt())
    private val minima = Array(MINIMA) { FloatArray(bins) { Float.MAX_VALUE } }
    private val current = FloatArray(bins) { Float.MAX_VALUE }
    private var inSub = 0
    private var slot = 0
    private var full = 0
    private var started = false
    private val opening = FloatArray(bins)

    init {
        require(noise.size == bins) { "Noise profile does not match the frame size" }
    }

    /**
     * Lets the noise estimate settle on the opening seconds before any output is produced, so a
     * recording that starts unusually quietly is still cleaned from its first second.
     */
    fun prime(data: FloatArray, count: Int) {
        if (!adaptive || amount == 0f) return
        var start = 0
        while (start + frameSize <= count) {
            for (i in 0 until frameSize) {
                re[i] = data[start + i] * window[i]
                im[i] = 0f
            }
            fft.transform(re, im, false)
            for (k in 0 until bins) power[k] = re[k] * re[k] + im[k] * im[k]
            track()
            start += hop
        }
        // What the noise settled at becomes the least it can be until a full window has played.
        if (full == MINIMA) {
            for (k in 0 until bins) {
                var low = Float.MAX_VALUE
                for (m in minima) if (m[k] < low) low = m[k]
                opening[k] = low * MINIMUM_BIAS
            }
        }
        started = false
        inSub = 0
        slot = 0
        full = 0
        current.fill(Float.MAX_VALUE)
    }

    fun process(data: FloatArray, count: Int): FloatArray {
        received += count
        return feed(data, count)
    }

    /** Flushes the remaining samples after the last [process] call. */
    fun finish(): FloatArray {
        val parts = ArrayList<FloatArray>()
        val zeros = FloatArray(hop)
        var guard = 0
        while (emitted < received && guard++ < 16) parts.add(feed(zeros, hop))
        val out = FloatArray(parts.sumOf { it.size })
        var p = 0
        parts.forEach { it.copyInto(out, p); p += it.size }
        return out
    }

    private fun feed(data: FloatArray, count: Int): FloatArray {
        var out = FloatArray(count + frameSize)
        var size = 0
        var i = 0
        while (i < count) {
            val n = minOf(count - i, frameSize - filled)
            data.copyInto(input, filled, i, i + n)
            filled += n
            i += n
            if (filled == frameSize) {
                frame()
                for (k in 0 until hop) {
                    if (toDrop > 0) {
                        toDrop--
                    } else if (emitted < received) {
                        if (size == out.size) out = out.copyOf(size * 2)
                        out[size++] = overlap[k]
                        emitted++
                    }
                }
                overlap.copyInto(overlap, 0, hop, frameSize)
                overlap.fill(0f, frameSize - hop, frameSize)
                input.copyInto(input, 0, hop, frameSize)
                filled = frameSize - hop
            }
        }
        return out.copyOf(size)
    }

    /** Updates the running noise estimate from the current [power] spectrum. */
    private fun track() {
        var energy = 0f
        for (v in power) energy += v
        // Padding and digital silence say nothing about the recording's noise.
        if (energy < 1e-7f) return
        for (k in 0 until bins) {
            smoothed[k] = if (started) 0.85f * smoothed[k] + 0.15f * power[k] else power[k]
            if (smoothed[k] < current[k]) current[k] = smoothed[k]
            if (estimate[k] <= 0f) estimate[k] = power[k]
            if (full < MINIMA && estimate[k] < opening[k]) estimate[k] = opening[k]
            val ratio = power[k] / maxOf(estimate[k], 1e-12f)
            val p = 1f / (1f + (1f + PRIOR_SNR) * exp(-ratio * PRIOR_SNR / (1f + PRIOR_SNR)))
            estimate[k] = 0.85f * estimate[k] + 0.15f * (p * estimate[k] + (1f - p) * power[k])
        }
        started = true
        if (++inSub == subLength) {
            current.copyInto(minima[slot])
            slot = (slot + 1) % MINIMA
            if (full < MINIMA) full++
            current.fill(Float.MAX_VALUE)
            inSub = 0
            // Only a complete window can tell steady noise apart from a long sound.
            if (full == MINIMA) {
                for (k in 0 until bins) {
                    var low = Float.MAX_VALUE
                    for (m in minima) if (m[k] < low) low = m[k]
                    if (low * MINIMUM_BIAS > estimate[k]) estimate[k] = low * MINIMUM_BIAS
                }
            }
        }
    }

    private fun frame() {
        for (i in 0 until frameSize) {
            re[i] = input[i] * window[i]
            im[i] = 0f
        }
        fft.transform(re, im, false)
        for (k in 0 until bins) power[k] = re[k] * re[k] + im[k] * im[k]
        if (adaptive && amount > 0f) track()

        // Presence is judged over neighbouring bins so that random noise peaks do not count.
        for (k in 0 until bins) {
            var sum = 0f
            var n = 0
            for (j in maxOf(0, k - 2)..minOf(bins - 1, k + 2)) {
                sum += power[j] / maxOf(estimate[j], 1e-12f)
                n++
            }
            presence[k] = ((sum / n - 1.3f) / 2.2f).coerceIn(0f, 1f)
        }
        for (k in 0 until bins) {
            val n = estimate[k] * overSubtraction
            gains[k] = if (n <= 1e-12f || amount == 0f) 1f else {
                val posterior = power[k] / n
                val prior = 0.96f * previousClean[k] / n + 0.04f * maxOf(posterior - 1f, 0f)
                val wiener = maxOf(prior / (1f + prior), gainFloor)
                val keep = maxOf(presence[k], wiener)
                gainFloor + (wiener - gainFloor) * keep
            }
            previousClean[k] = power[k] * gains[k] * gains[k]
        }
        shape?.invoke(frameNo, gains)
        frameNo++
        var last = gains[0]
        for (k in 0 until bins) {
            val next = gains[minOf(k + 1, bins - 1)]
            val here = gains[k]
            val g = 0.25f * last + 0.5f * here + 0.25f * next
            last = here
            re[k] *= g
            im[k] *= g
            if (k in 1 until frameSize / 2) {
                re[frameSize - k] = re[k]
                im[frameSize - k] = -im[k]
            }
        }
        fft.transform(re, im, true)
        // Four overlapping Hann-weighted frames sum to 2.
        for (i in 0 until frameSize) overlap[i] += re[i] * window[i] * 0.5f
    }

    companion object {
        private const val MINIMA = 8
        private const val MINIMUM_BIAS = 1.6f
        private const val PRIOR_SNR = 31.6f // 15 dB

        /** About 46 ms of audio, rounded to a power of two. */
        fun frameSizeFor(rate: Int): Int = when {
            rate <= 12000 -> 512
            rate <= 24000 -> 1024
            rate <= 50000 -> 2048
            else -> 4096
        }
    }
}

object Waveform {
    /** Peak amplitude (0..1) for each of [buckets] equal slices of the audio. */
    fun peaks(reader: RawPcmReader, channels: Int, buckets: Int): FloatArray {
        val result = FloatArray(buckets)
        if (reader.totalFrames == 0L || buckets == 0) return result
        reader.seek(0)
        val buffer = ShortArray(8192 * channels)
        var frame = 0L
        while (true) {
            val n = reader.read(buffer)
            if (n == 0) break
            var i = 0
            while (i < n) {
                val bucket = (frame * buckets / reader.totalFrames).toInt().coerceAtMost(buckets - 1)
                for (c in 0 until channels) {
                    val v = abs(buffer[i + c].toInt()) / 32768f
                    if (v > result[bucket]) result[bucket] = v
                }
                i += channels
                frame++
            }
        }
        return result
    }
}
