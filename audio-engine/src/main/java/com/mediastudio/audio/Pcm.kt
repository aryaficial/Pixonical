package com.mediastudio.audio

import java.io.Closeable
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/** Destination for interleaved 16-bit PCM. [finish] completes the file; [close] always frees resources. */
interface PcmSink : Closeable {
    fun write(samples: ShortArray, count: Int)
    fun finish()
}

class WavWriter(file: File, private val sampleRate: Int, private val channels: Int) : PcmSink {
    private val out = RandomAccessFile(file, "rw").apply { setLength(0) }
    private var dataBytes = 0L
    private var scratch = ByteBuffer.allocate(1 shl 16).order(ByteOrder.LITTLE_ENDIAN)

    init {
        out.write(header(0))
    }

    private fun header(size: Long): ByteArray =
        ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt((36 + size).toInt()).put("WAVE".toByteArray())
            .put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort())
            .putInt(sampleRate).putInt(sampleRate * channels * 2)
            .putShort((channels * 2).toShort()).putShort(16)
            .put("data".toByteArray()).putInt(size.toInt()).array()

    override fun write(samples: ShortArray, count: Int) {
        if (count * 2 > scratch.capacity()) {
            scratch = ByteBuffer.allocate(count * 2).order(ByteOrder.LITTLE_ENDIAN)
        }
        scratch.clear()
        scratch.asShortBuffer().put(samples, 0, count)
        check(dataBytes + count * 2 < 0xFFFFFF00L) { "WAV files are limited to 4 GB" }
        out.write(scratch.array(), 0, count * 2)
        dataBytes += count * 2
    }

    override fun finish() {
        out.seek(0)
        out.write(header(dataBytes))
    }

    override fun close() = out.close()
}

/** Headerless little-endian PCM used for temporary files between processing passes. */
class RawPcmWriter(file: File) : PcmSink {
    private val out = file.outputStream().buffered(1 shl 18)
    private var scratch = ByteArray(1 shl 16)

    var samplesWritten = 0L
        private set

    override fun write(samples: ShortArray, count: Int) {
        if (scratch.size < count * 2) scratch = ByteArray(count * 2)
        ByteBuffer.wrap(scratch).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().put(samples, 0, count)
        out.write(scratch, 0, count * 2)
        samplesWritten += count
    }

    override fun finish() = out.flush()
    override fun close() = out.close()
}

class RawPcmReader(file: File, private val channels: Int) : Closeable {
    private val access = RandomAccessFile(file, "r")
    private var scratch = ByteArray(0)
    val totalFrames: Long = access.length() / (2L * channels)

    fun seek(frame: Long) = access.seek(frame.coerceIn(0, totalFrames) * 2 * channels)

    /** Reads up to [buffer].size / channels frames. @return samples read, 0 at the end. */
    fun read(buffer: ShortArray): Int {
        val wanted = (buffer.size / channels) * channels * 2
        if (scratch.size < wanted) scratch = ByteArray(wanted)
        var got = 0
        while (got < wanted) {
            val n = access.read(scratch, got, wanted - got)
            if (n < 0) break
            got += n
        }
        val samples = got / (2 * channels) * channels
        ByteBuffer.wrap(scratch, 0, samples * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
            .get(buffer, 0, samples)
        return samples
    }

    override fun close() = access.close()
}

/**
 * Converts channel layout and lowers the sample rate by an integer factor (with an anti-alias
 * filter) before passing audio on. Used because device encoders accept at most stereo 48 kHz.
 */
class PcmAdapter(
    private val target: PcmSink,
    private val inputChannels: Int,
    val factor: Int,
) : PcmSink {
    val outputChannels = minOf(inputChannels, 2)
    private val taps: FloatArray = lowPassTaps(factor)
    private val history = Array(outputChannels) { FloatArray(taps.size) }
    private var position = 0
    private var phase = 0
    private var output = ShortArray(0)

    override fun write(samples: ShortArray, count: Int) {
        if (factor == 1 && inputChannels <= 2) {
            target.write(samples, count)
            return
        }
        val frames = count / inputChannels
        if (output.size < frames * outputChannels) output = ShortArray(frames * outputChannels)
        var o = 0
        val mixed = FloatArray(outputChannels)
        for (f in 0 until frames) {
            val base = f * inputChannels
            if (inputChannels <= 2) {
                for (c in 0 until outputChannels) mixed[c] = samples[base + c].toFloat()
            } else {
                // Front left/right plus attenuated centre and surrounds.
                val centre = samples[base + 2] * 0.707f
                var left = samples[base] + centre
                var right = samples[base + 1] + centre
                var c = 4
                while (c + 1 < inputChannels) {
                    left += samples[base + c] * 0.707f
                    right += samples[base + c + 1] * 0.707f
                    c += 2
                }
                mixed[0] = left * 0.5f
                mixed[1] = right * 0.5f
            }
            if (factor == 1) {
                for (c in 0 until outputChannels) output[o++] = clip(mixed[c])
                continue
            }
            for (c in 0 until outputChannels) history[c][position] = mixed[c]
            position = (position + 1) % taps.size
            if (phase == 0) {
                for (c in 0 until outputChannels) {
                    var sum = 0f
                    var index = position
                    for (t in taps) {
                        sum += t * history[c][index]
                        index++
                        if (index == taps.size) index = 0
                    }
                    output[o++] = clip(sum)
                }
            }
            phase = (phase + 1) % factor
        }
        if (o > 0) target.write(output, o)
    }

    override fun finish() = target.finish()
    override fun close() = target.close()

    companion object {
        fun clip(v: Float): Short = v.roundToInt().coerceIn(-32768, 32767).toShort()

        private fun lowPassTaps(factor: Int): FloatArray {
            if (factor <= 1) return floatArrayOf(1f)
            val n = factor * 24 + 1
            val cutoff = 0.45 / factor
            val taps = DoubleArray(n) { i ->
                val x = i - (n - 1) / 2.0
                val sinc = if (x == 0.0) 2 * cutoff else sin(2 * PI * cutoff * x) / (PI * x)
                val window = 0.42 - 0.5 * cos(2 * PI * i / (n - 1)) + 0.08 * cos(4 * PI * i / (n - 1))
                sinc * window
            }
            val sum = taps.sum()
            return FloatArray(n) { (taps[it] / sum).toFloat() }
        }

        /** Smallest integer factor that brings [rate] to 48 kHz or lower. */
        fun factorFor(rate: Int): Int = ((rate + 47999) / 48000).coerceAtLeast(1)
    }
}

object FlacHeader {
    /** Stores the total sample count in STREAMINFO so players can show the duration. */
    fun patchTotalSamples(header: ByteArray, frames: Long): Boolean {
        if (header.size < 26 || String(header, 0, 4, Charsets.US_ASCII) != "fLaC") return false
        if (header[4].toInt() and 0x7F != 0) return false
        header[21] = ((header[21].toInt() and 0xF0) or ((frames shr 32).toInt() and 0x0F)).toByte()
        for (i in 0 until 4) header[22 + i] = (frames shr (24 - 8 * i)).toByte()
        return true
    }
}
