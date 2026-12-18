package com.mediastudio.video.visual

import com.mediastudio.audio.Fft
import com.mediastudio.audio.Mixer
import com.mediastudio.audio.PcmSource
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/** What the sound is doing at one video frame. All levels are 0..1, the wave is -1..1. */
class SoundFrame(
    val bands: FloatArray,
    val wave: FloatArray,
    val level: Float,
    val bass: Float,
    /** Loudness added up from the start. Motion driven by it speeds up with the music. */
    val drive: Float,
)

/** The measurements of a whole file, one entry per video frame. */
class SoundAnalysis(
    val fps: Int,
    val frames: Int,
    private val bands: FloatArray,
    private val waves: FloatArray,
    private val levels: FloatArray,
    private val basses: FloatArray,
    private val drives: FloatArray,
) {
    fun frame(index: Int): SoundFrame {
        val i = index.coerceIn(0, max(0, frames - 1))
        return SoundFrame(
            bands.copyOfRange(i * BANDS, (i + 1) * BANDS),
            waves.copyOfRange(i * WAVE, (i + 1) * WAVE),
            levels[i], basses[i], drives[i],
        )
    }

    fun at(timeUs: Long) = frame((timeUs * fps / 1_000_000).toInt())

    companion object {
        const val BANDS = 64
        const val WAVE = 160
        private const val SIZE = 2048

        /** Video frames measured in one piece of work. */
        private const val BLOCK = 64

        /**
         * Measures [source], which must be at the mixing rate. [smoothing] of 0 follows the sound
         * immediately; 1 falls very slowly. The spectra are worked out on [threads] processors;
         * the result does not depend on how many. [check] is called on the calling thread and may
         * throw to stop the work.
         */
        fun of(
            source: PcmSource, fps: Int, smoothing: Float = 0.5f,
            threads: Int = Runtime.getRuntime().availableProcessors().coerceIn(1, 6),
            check: (Float) -> Unit = {},
        ): SoundAnalysis {
            val rate = Mixer.RATE
            val frames = max(1, ((source.frames * fps + rate - 1) / rate).toInt())
            val bands = FloatArray(frames * BANDS)
            val waves = FloatArray(frames * WAVE)
            val levels = FloatArray(frames)
            val basses = FloatArray(frames)
            val drives = FloatArray(frames)
            val window = FloatArray(SIZE) { (0.5 - 0.5 * cos(2 * PI * it / SIZE)).toFloat() }
            // Band edges spaced like musical pitch, from 40 Hz to 16 kHz.
            val edges = IntArray(BANDS + 1)
            for (b in 0..BANDS) {
                val hz = 40.0 * (16000.0 / 40.0).pow(b.toDouble() / BANDS)
                edges[b] = max(if (b == 0) 1 else edges[b - 1] + 1, (hz * SIZE / rate).toInt())
            }

            // First pass: everything that depends on one moment only, in any order.
            val blocks = (frames + BLOCK - 1) / BLOCK
            val next = AtomicInteger()
            val finished = AtomicInteger()
            val stop = AtomicBoolean()
            val failure = AtomicReference<Throwable?>()
            fun work(report: Boolean) {
                val fft = Fft(SIZE)
                val re = FloatArray(SIZE)
                val im = FloatArray(SIZE)
                val samples = ShortArray(SIZE * 2)
                val part = ShortArray(SIZE * 2)
                while (!stop.get()) {
                    if (report) check(finished.get().toFloat() / blocks)
                    val block = next.getAndIncrement()
                    if (block >= blocks) break
                    for (f in block * BLOCK until min(frames, (block + 1) * BLOCK)) {
                        val centre = f.toLong() * rate / fps + rate / fps / 2
                        val start = centre - SIZE / 2
                        samples.fill(0)
                        val offset = if (start < 0) (-start).toInt() else 0
                        if (offset < SIZE) {
                            // A source reads one range at a time.
                            val got = synchronized(source) { source.read(start + offset, part, SIZE - offset) }
                            System.arraycopy(part, 0, samples, offset * 2, got * 2)
                        }
                        var energy = 0f
                        for (i in 0 until SIZE) {
                            val mono = (samples[i * 2] + samples[i * 2 + 1]) / 65536f
                            energy += mono * mono
                            re[i] = mono * window[i]
                            im[i] = 0f
                        }
                        fft.transform(re, im, false)
                        for (b in 0 until BANDS) {
                            var peak = 0f
                            for (k in edges[b] until min(SIZE / 2, edges[b + 1])) {
                                peak = max(peak, re[k] * re[k] + im[k] * im[k])
                            }
                            // Decibels, lifting the quieter high frequencies.
                            val db = 10f * log10(peak / (SIZE * SIZE / 16f) + 1e-12f) + b * 0.28f
                            bands[f * BANDS + b] = ((db + 56f) / 52f).coerceIn(0f, 1f)
                        }
                        // The wave starts at a rising zero crossing so that it holds still on steady tones.
                        val span = 960
                        var trigger = SIZE / 2 - span / 2
                        for (i in trigger - 300 until trigger + 300) {
                            if (samples[(i - 1) * 2] <= 0 && samples[i * 2] > 0) {
                                trigger = i
                                break
                            }
                        }
                        for (p in 0 until WAVE) {
                            val i = (trigger + p * span / WAVE).coerceIn(0, SIZE - 1)
                            waves[f * WAVE + p] = (samples[i * 2] + samples[i * 2 + 1]) / 65536f
                        }
                        levels[f] = ((20f * log10(sqrt(energy / SIZE) + 1e-6f) + 42f) / 36f).coerceIn(0f, 1f)
                    }
                    finished.incrementAndGet()
                }
            }
            val helpers = List(max(0, min(threads, blocks) - 1)) {
                Thread({
                    try {
                        work(false)
                    } catch (e: Throwable) {
                        failure.compareAndSet(null, e)
                        stop.set(true)
                    }
                }, "sound-analysis").apply { start() }
            }
            var complete = false
            try {
                work(true)
                complete = true
            } finally {
                if (!complete) stop.set(true)
                helpers.forEach { it.join() }
            }
            failure.get()?.let { throw it }

            // Second pass, in order: levels fall gradually from one frame to the next.
            val fall = (0.25f + smoothing.coerceIn(0f, 1f) * 0.7f).pow(30f / fps)
            var drive = 0f
            for (f in 0 until frames) {
                if (f > 0) {
                    for (b in 0 until BANDS) {
                        val i = f * BANDS + b
                        bands[i] = max(bands[i], bands[i - BANDS] * fall)
                    }
                    levels[f] = max(levels[f], levels[f - 1] * fall)
                }
                var low = 0f
                for (b in 0 until 12) low += bands[f * BANDS + b]
                basses[f] = (low / 12f)
                drive += levels[f] / fps
                drives[f] = drive
            }
            // Quiet recordings are brought up so that the picture still moves.
            val loudest = bands.fold(0f) { a, v -> max(a, v) }
            if (loudest in 0.05f..0.8f) {
                val k = 0.8f / loudest
                for (i in bands.indices) bands[i] = min(1f, bands[i] * k)
            }
            val peak = waves.fold(0f) { a, v -> max(a, kotlin.math.abs(v)) }
            if (peak > 0.01f) {
                val k = min(4f, 0.9f / peak)
                for (i in waves.indices) waves[i] *= k
            }
            return SoundAnalysis(fps, frames, bands, waves, levels, basses, drives)
        }

        /** Used before a file has been measured, and for style thumbnails. */
        fun example(time: Float): SoundFrame {
            val bands = FloatArray(BANDS) {
                val x = it / BANDS.toFloat()
                (0.75f - x * 0.45f + 0.22f * kotlin.math.sin(x * 19f + time * 2f) *
                    kotlin.math.sin(x * 7f + 1f)).coerceIn(0.05f, 1f)
            }
            val wave = FloatArray(WAVE) {
                val x = it / WAVE.toFloat()
                0.55f * kotlin.math.sin(x * 31f + time * 3f) * kotlin.math.sin(x * PI.toFloat()) +
                    0.2f * kotlin.math.sin(x * 83f)
            }
            return SoundFrame(bands, wave, 0.65f, 0.7f, time * 0.6f + ln(2f))
        }
    }
}
