package com.mediastudio.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class StagesTest {
    private fun tone(frames: Int, rate: Int, hz: Double, amplitude: Float = 0.5f, channels: Int = 1) =
        FloatArray(frames * channels) { (amplitude * sin(2 * PI * hz * (it / channels) / rate)).toFloat() }

    /** Feeds [input] in uneven chunks, flushes, and returns everything produced. */
    private fun run(stage: PcmStage, input: FloatArray, channels: Int = 1): FloatArray {
        val out = ArrayList<Float>()
        val collect = FrameConsumer { data, frames -> for (i in 0 until frames * channels) out.add(data[i]) }
        var at = 0
        var chunk = 1
        val total = input.size / channels
        while (at < total) {
            val n = minOf(chunk, total - at)
            stage.process(input.copyOfRange(at * channels, (at + n) * channels), n, collect)
            at += n
            chunk = (chunk * 3 + 7) % 3000 + 1
        }
        stage.flush(collect)
        return out.toFloatArray()
    }

    private fun crossings(data: FloatArray) = (1 until data.size).count { data[it - 1] < 0 && data[it] >= 0 }

    @Test
    fun resamplerKeepsDurationAndPitch() {
        val out = run(ResampleStage(44100.0, 48000.0, 1), tone(44100, 44100, 440.0))
        assertEquals(48000, out.size)
        assertEquals(440.0, crossings(out).toDouble(), 2.0)
        for (i in 1000 until 47000) {
            assertEquals(0.5 * sin(2 * PI * 440 * i / 48000), out[i].toDouble(), 0.01)
        }
    }

    @Test
    fun timeStretchChangesLengthButNotPitch() {
        for (speed in listOf(0.5, 1.5, 2.0, 4.0)) {
            val out = run(TimeStretchStage(16000, 1, speed), tone(64000, 16000, 300.0))
            assertEquals(64000 / speed, out.size.toDouble(), 2.0)
            val seconds = out.size / 16000.0
            assertEquals("speed $speed", 300.0, crossings(out) / seconds, 8.0)
        }
    }

    @Test
    fun limiterNeverExceedsCeilingAndKeepsEveryFrame() {
        val input = tone(20000, 8000, 200.0, 0.4f, 2)
        for (i in 8000 until 9000) input[i] *= 6f
        val out = run(LimiterStage(8000, 2), input, 2)
        assertEquals(input.size, out.size)
        assertTrue(out.all { abs(it) <= 0.9801f })
        // Quiet audio before the loud part passes through unchanged.
        for (i in 0 until 4000) assertEquals(input[i], out[i], 1e-4f)
    }

    @Test
    fun normaliseReachesTarget() {
        assertEquals(0.891f, 0.25f * Loudness.normalizeGain(0.25f, -1f), 0.001f)
        assertEquals(1f, Loudness.normalizeGain(0f, -1f), 0f)
    }

    @Test
    fun channelMixing() {
        val out = FloatArray(2)
        ChannelMix.convert(shortArrayOf(16384, -16384), 1, 2, 1, out)
        assertEquals(0f, out[0], 1e-6f)
        ChannelMix.convert(shortArrayOf(16384), 1, 1, 2, out)
        assertEquals(0.5f, out[1], 1e-6f)
    }
}
