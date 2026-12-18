package com.mediastudio.audio

import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class VoiceTrackTest {
    private val rate = 16000
    private val n = rate * 10

    /** A voice that speaks for a quarter of a second every half second. */
    private fun voice(): FloatArray {
        var phase = 0.0
        return FloatArray(n) {
            val t = it / rate.toDouble()
            val envelope = max(0.0, sin(2 * PI * 2.0 * t)).pow(0.7)
            val f0 = 130 + 25 * sin(2 * PI * 0.7 * t)
            phase += 2 * PI * f0 / rate
            var s = 0.0
            for (h in 1..25) {
                val f = h * f0
                s += (exp(-((f - 700) / 300.0).pow(2)) + 0.6 * exp(-((f - 1800) / 400.0).pow(2))) / h * sin(h * phase)
            }
            (0.25 * envelope * s).toFloat()
        }
    }

    private fun rms(a: FloatArray, from: Double, to: Double): Double {
        var s = 0.0
        val i0 = (from * rate).toInt()
        val i1 = (to * rate).toInt()
        for (i in i0 until i1) s += a[i] * a[i]
        return 20 * log10(sqrt(s / (i1 - i0)) + 1e-12)
    }

    private fun clean(input: FloatArray, strength: Float): FloatArray {
        val size = SpectralDenoiser.frameSizeFor(rate)
        val profiler = NoiseProfiler(size, 40)
        val tmp = FloatArray(size)
        for (f in 0 until (n - size) / (size / 2)) {
            System.arraycopy(input, f * (size / 2), tmp, 0, size)
            profiler.add(listOf(tmp))
        }
        val track = VoiceTrack(rate, strength)
        track.listen(input, n)
        val denoiser = SpectralDenoiser(size, profiler.profile(), strength, rate, true, track.shaper())
        denoiser.prime(input, rate * 6)
        val out = FloatArray(n)
        var pos = 0
        var i = 0
        while (i < n) {
            val c = minOf(4096, n - i)
            for (x in denoiser.process(input.copyOfRange(i, i + c), c)) if (pos < n) out[pos++] = x
            i += c
        }
        for (x in denoiser.finish()) if (pos < n) out[pos++] = x
        return out
    }

    @Test
    fun noiseBetweenWordsGoesAndTheVoiceStays() {
        val v = voice()
        val rnd = Random(3)
        val mix = FloatArray(n) { v[it] + (rnd.nextGaussian() * 0.03).toFloat() }
        val out = clean(mix, 0.75f)
        var gapDrop = 0.0
        var speechChange = 0.0
        for (k in 1 until 9) {
            gapDrop += rms(mix, k + 0.30, k + 0.45) - rms(out, k + 0.30, k + 0.45)
            speechChange += rms(out, k + 0.05, k + 0.20) - rms(mix, k + 0.05, k + 0.20)
        }
        assertTrue("noise between words dropped by ${gapDrop / 8} dB", gapDrop / 8 > 20)
        assertTrue("voice changed by ${speechChange / 8} dB", speechChange / 8 > -6)
    }

    @Test
    fun anotherTalkerAtADifferentPitchIsTurnedDown() {
        val v = voice()
        val rnd = Random(5)
        val other = FloatArray(n)
        var phase = 0.0
        for (i in 0 until n) {
            val t = i / rate.toDouble()
            phase += 2 * PI * (210 + 30 * sin(2 * PI * 0.3 * t)) / rate
            var s = 0.0
            for (h in 1..15) s += exp(-((h * 210 - 1200) / 700.0).pow(2)) / h * sin(h * phase)
            other[i] = (0.08 * s + rnd.nextGaussian() * 0.01).toFloat()
        }
        val mix = FloatArray(n) { v[it] + other[it] }
        val out = clean(mix, 0.75f)
        var gapDrop = 0.0
        var speechChange = 0.0
        for (k in 1 until 9) {
            gapDrop += rms(mix, k + 0.30, k + 0.45) - rms(out, k + 0.30, k + 0.45)
            speechChange += rms(out, k + 0.05, k + 0.20) - rms(mix, k + 0.05, k + 0.20)
        }
        assertTrue("other talker dropped by ${gapDrop / 8} dB", gapDrop / 8 > 8)
        assertTrue("voice changed by ${speechChange / 8} dB", speechChange / 8 > -4)
    }

    @Test
    fun noVoiceMeansNoShaping() {
        val rnd = Random(9)
        val noise = FloatArray(n) { (rnd.nextGaussian() * 0.03).toFloat() }
        val track = VoiceTrack(rate, 0.75f)
        track.listen(noise, n)
        assertTrue(track.shaper() == null)
    }
}
