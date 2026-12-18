package com.mediastudio.audio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

class AudioLogicTest {
    private val rate = 16000
    private val frame = 1024

    @Test
    fun fftRoundTrip() {
        val re = FloatArray(64) { sin(it * 0.3).toFloat() }
        val original = re.copyOf()
        val im = FloatArray(64)
        val fft = Fft(64)
        fft.transform(re, im, false)
        fft.transform(re, im, true)
        assertArrayEquals(original, re, 1e-5f)
    }

    private fun denoise(input: FloatArray, noise: FloatArray, strength: Float, chunk: Int): FloatArray {
        val d = SpectralDenoiser(frame, noise, strength)
        val out = ArrayList<Float>(input.size)
        var i = 0
        while (i < input.size) {
            val n = minOf(chunk, input.size - i)
            d.process(input.copyOfRange(i, i + n), n).forEach { out.add(it) }
            i += n
        }
        d.finish().forEach { out.add(it) }
        return out.toFloatArray()
    }

    @Test
    fun zeroStrengthIsTransparentAndKeepsLength() {
        val input = FloatArray(10_007) { (sin(it * 0.05) * 0.5).toFloat() }
        for (chunk in listOf(1, 333, 4096, 20_000)) {
            val out = denoise(input, FloatArray(frame / 2 + 1), 0f, chunk)
            assertEquals(input.size, out.size)
            assertArrayEquals(input, out, 1e-4f)
        }
    }

    private fun snr(clean: FloatArray, test: FloatArray, from: Int): Double {
        var signal = 0.0
        var error = 0.0
        for (i in from until clean.size) {
            signal += clean[i] * clean[i]
            error += (test[i] - clean[i]) * (test[i] - clean[i])
        }
        return 10 * log10(signal / error)
    }

    @Test
    fun reducesNoiseWithoutLosingTheSignal() {
        val random = Random(7)
        // One second of noise alone, then a tone in the same noise.
        val clean = FloatArray(rate * 4) { if (it < rate) 0f else (0.3 * sin(2 * PI * 440 * it / rate)).toFloat() }
        val noisy = FloatArray(clean.size) { clean[it] + (random.nextFloat() - 0.5f) * 0.12f }
        val profiler = NoiseProfiler(frame, null)
        var p = 0
        while (p + frame <= rate) {
            profiler.add(listOf(noisy.copyOfRange(p, p + frame)))
            p += frame / 2
        }
        val out = denoise(noisy, profiler.profile(), 0.7f, 4096)
        val before = snr(clean, noisy, rate * 2)
        val after = snr(clean, out, rate * 2)
        assertTrue("SNR $before -> $after", after > before + 8)
        val residual = sqrt((rate / 4 until rate * 3 / 4).sumOf { (out[it] * out[it]).toDouble() } / (rate / 2))
        assertTrue("residual $residual", residual < 0.012)
    }

    @Test
    fun automaticProfileFindsQuietParts() {
        val random = Random(3)
        val noisy = FloatArray(rate * 4) {
            val tone = if ((it / (rate / 2)) % 2 == 0) 0.3 * sin(2 * PI * 440 * it / rate) else 0.0
            tone.toFloat() + (random.nextFloat() - 0.5f) * 0.1f
        }
        val profiler = NoiseProfiler(frame, 10)
        var p = 0
        while (p + frame <= noisy.size) {
            profiler.add(listOf(noisy.copyOfRange(p, p + frame)))
            p += frame / 2
        }
        val profile = profiler.profile()
        val toneBin = 440 * frame / rate
        // The tone must not be mistaken for noise.
        assertTrue(profile[toneBin] < profile.average() * 4)
    }

    /** Noise that jumps in level part way through, or starts much quieter than it continues. */
    @Test
    fun adaptsWhenTheNoiseLevelChanges() {
        for (jump in listOf(1, 3)) {
            val random = Random(11)
            val noisy = FloatArray(rate * 12) {
                (random.nextFloat() - 0.5f) * if (it < rate * jump) 0.004f else 0.12f
            }
            val profiler = NoiseProfiler(frame, 8)
            var p = 0
            while (p + frame <= noisy.size) {
                profiler.add(listOf(noisy.copyOfRange(p, p + frame)))
                p += frame / 2
            }
            val d = SpectralDenoiser(frame, profiler.profile(), 0.75f, rate, true)
            d.prime(noisy, rate * 6)
            val out = d.process(noisy.copyOf(), noisy.size) + d.finish()
            assertEquals(noisy.size, out.size)
            fun power(a: FloatArray) = (rate * 8 until rate * 11).sumOf { (a[it] * a[it]).toDouble() }
            val cut = 10 * log10(power(noisy) / power(out))
            assertTrue("noise only reduced by $cut dB after a change at ${jump}s", cut > 18)
        }
    }

    private fun rms(a: FloatArray) = sqrt(a.drop(a.size / 2).sumOf { (it * it).toDouble() } / (a.size / 2))

    @Test
    fun filtersAttenuateTheRightBands() {
        fun tone(f: Int) = FloatArray(rate) { sin(2 * PI * f * it / rate).toFloat() }
        val low = tone(30).also { Biquad.highPass(200.0, rate).process(it, it.size) }
        val high = tone(2000).also { Biquad.highPass(200.0, rate).process(it, it.size) }
        assertTrue(rms(low) < 0.05)
        assertTrue(rms(high) > 0.65)
        val cut = tone(6000).also { Biquad.lowPass(1000.0, rate).process(it, it.size) }
        assertTrue(rms(cut) < 0.05)
    }

    @Test
    fun gateSilencesQuietAudioOnly() {
        val quiet = FloatArray(rate) { 0.001f * if (it % 2 == 0) 1 else -1 }
        NoiseGate(-40f, rate).process(quiet, quiet.size)
        assertTrue(abs(quiet.last()) < 0.0002f)
        val loud = FloatArray(rate) { 0.5f * if (it % 2 == 0) 1 else -1 }
        NoiseGate(-40f, rate).process(loud, loud.size)
        assertEquals(0.5f, abs(loud.last()), 0.001f)
    }

    @Test
    fun wavAndRawRoundTrip() {
        val data = ShortArray(2000) { (it - 1000).toShort() }
        val raw = File.createTempFile("pcm", ".raw")
        RawPcmWriter(raw).use { it.write(data, data.size); it.finish() }
        RawPcmReader(raw, 2).use {
            assertEquals(1000L, it.totalFrames)
            val read = ShortArray(2000)
            assertEquals(2000, it.read(read))
            assertArrayEquals(data, read)
            assertEquals(0, it.read(read))
        }
        val wav = File.createTempFile("pcm", ".wav")
        WavWriter(wav, 8000, 2).use { it.write(data, data.size); it.finish() }
        assertEquals(4044L, wav.length())
        raw.delete()
        wav.delete()
    }

    @Test
    fun adapterDecimatesAndDownmixes() {
        var received = 0
        val sink = object : PcmSink {
            override fun write(samples: ShortArray, count: Int) { received += count }
            override fun finish() = Unit
            override fun close() = Unit
        }
        PcmAdapter(sink, 6, 2).write(ShortArray(600), 600)
        assertEquals(100, received)
        assertEquals(1, PcmAdapter.factorFor(48000))
        assertEquals(2, PcmAdapter.factorFor(96000))
        assertEquals(4, PcmAdapter.factorFor(192000))
    }

    @Test
    fun patchesFlacDuration() {
        val header = ByteArray(42).also { "fLaC".toByteArray().copyInto(it); it[7] = 34; it[21] = 0xF0.toByte() }
        assertTrue(FlacHeader.patchTotalSamples(header, 0x1_0203_0405L))
        assertEquals(0xF1.toByte(), header[21])
        assertArrayEquals(byteArrayOf(2, 3, 4, 5), header.copyOfRange(22, 26))
    }
}
