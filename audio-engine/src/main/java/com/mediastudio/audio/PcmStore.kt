package com.mediastudio.audio

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * The loudest value in each 10 ms of a sound, collected while it is decoded, so that a waveform can
 * be drawn from the first moment and again later without decoding. Safe to read while another thread
 * adds to it.
 */
class PeakTrack(private val slice: Int = Mixer.RATE / 100) {
    private var values = FloatArray(1024)
    private var count = 0
    private var inSlice = 0
    private var peak = 0

    /** Adds interleaved stereo sound. */
    @Synchronized
    fun add(samples: ShortArray, length: Int) {
        var i = 0
        while (i < length) {
            // The rest of the current slice, or of the data.
            val frames = min(slice - inSlice, (length - i) / 2)
            if (frames == 0) break
            var loudest = peak
            val end = i + frames * 2
            while (i < end) {
                val v = abs(samples[i].toInt())
                if (v > loudest) loudest = v
                i++
            }
            peak = loudest
            inSlice += frames
            if (inSlice == slice) push()
        }
    }

    /** Keeps the last, shorter slice. */
    @Synchronized
    fun finish() {
        if (inSlice > 0) push()
    }

    private fun push() {
        if (count == values.size) values = values.copyOf(count * 2)
        values[count++] = peak / 32768f
        peak = 0
        inSlice = 0
    }

    @get:Synchronized
    val size: Int get() = count

    /**
     * Peaks (0..1) for [buckets] equal slices of a sound [durationUs] long. Parts not yet decoded
     * are zero. A duration of zero or less means the length collected so far.
     */
    @Synchronized
    fun outline(durationUs: Long, buckets: Int): FloatArray {
        val out = FloatArray(max(0, buckets))
        if (count == 0 || out.isEmpty()) return out
        val total = if (durationUs > 0) durationUs * Mixer.RATE.toDouble() / 1_000_000 / slice else count.toDouble()
        for (b in out.indices) {
            val from = (b * total / out.size).toInt()
            if (from >= count) break
            val to = min(count, max(from + 1, Math.ceil((b + 1) * total / out.size - 1e-9).toInt()))
            var loudest = 0f
            for (i in from until to) if (values[i] > loudest) loudest = values[i]
            out[b] = loudest
        }
        return out
    }

    @Synchronized
    fun write(out: DataOutputStream) {
        out.writeInt(slice)
        out.writeInt(count)
        for (i in 0 until count) out.writeShort((values[i] * 32768f).toInt().coerceIn(0, 32768))
    }

    companion object {
        /** Reads what [write] stored, or null if the data is not a peak track. */
        fun read(input: DataInputStream): PeakTrack? {
            val slice = input.readInt()
            val count = input.readInt()
            if (slice <= 0 || count < 0 || count > MAX_SLICES) return null
            val track = PeakTrack(slice)
            track.values = FloatArray(max(1, count))
            for (i in 0 until count) track.values[i] = input.readUnsignedShort() / 32768f
            track.count = count
            return track
        }

        /** Ten hours of sound. */
        private const val MAX_SLICES = 3_600_000
    }
}

/**
 * Waveforms kept between sessions. An entry holds loudness numbers only; its file name is a hash,
 * so nothing about the sound's name or place is stored.
 */
class PeakCache(private val directory: File, private val limit: Int = 200) {
    private fun file(key: String): File {
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        return File(directory, hash.joinToString("") { "%02x".format(it) } + ".peaks")
    }

    fun load(key: String): PeakTrack? {
        val file = file(key)
        if (!file.isFile) return null
        return try {
            DataInputStream(file.inputStream().buffered()).use { input ->
                if (input.readInt() == MAGIC) PeakTrack.read(input) else null
            }.also { if (it != null) file.setLastModified(System.currentTimeMillis()) }
        } catch (_: IOException) {
            null
        }
    }

    fun save(key: String, track: PeakTrack) {
        try {
            directory.mkdirs()
            val file = file(key)
            val partial = File(directory, file.name + ".part")
            DataOutputStream(partial.outputStream().buffered()).use {
                it.writeInt(MAGIC)
                track.write(it)
            }
            if (!partial.renameTo(file)) partial.delete()
            trim()
        } catch (_: IOException) {
            // A waveform that cannot be kept is simply measured again.
        }
    }

    private fun trim() {
        val files = directory.listFiles() ?: return
        if (files.size <= limit) return
        files.sortedBy { it.lastModified() }.take(files.size - limit).forEach { it.delete() }
    }

    private companion object {
        const val MAGIC = 0x50584B31
    }
}

/** A raw stereo file that is still being written: how much of it can be read so far. */
class GrowingPcm(val file: File) {
    @Volatile
    var frames = 0L
        private set

    /** No more is coming, whether the decoding succeeded or not. */
    @Volatile
    var ended = false
        private set

    /** Why the decoding stopped early, if it failed. */
    @Volatile
    var failure: Throwable? = null
        private set

    fun publish(total: Long) {
        frames = total
    }

    fun end(error: Throwable? = null) {
        if (error != null) failure = error
        ended = true
    }
}

/**
 * Writes decoded sound for [GrowingPcm]: collects the waveform and makes the data readable every
 * quarter of a second of sound.
 */
class GrowingWriter(private val state: GrowingPcm, private val peaks: PeakTrack) : PcmSink {
    private val out = RawPcmWriter(state.file)
    private var waiting = 0

    override fun write(samples: ShortArray, count: Int) {
        out.write(samples, count)
        peaks.add(samples, count)
        waiting += count / 2
        if (waiting >= STEP) publish()
    }

    private fun publish() {
        out.finish()
        waiting = 0
        state.publish(out.samplesWritten / 2)
    }

    override fun finish() {
        publish()
        peaks.finish()
    }

    override fun close() = out.close()

    private companion object {
        const val STEP = Mixer.RATE / 4
    }
}

/**
 * Reads a sound while it is still being decoded. [ready] says whether a range can be read now; what
 * has not arrived yet reads as the end of the sound.
 */
class GrowingPcmSource(private val state: GrowingPcm, private val onClose: () -> Unit = {}) : PcmSource {
    private val access = RandomAccessFile(state.file, "r")
    private var bytes = ByteArray(0)
    private var closed = false

    override val frames: Long get() = state.frames

    val failure: Throwable? get() = state.failure

    override fun ready(start: Long, count: Int): Boolean = state.ended || start + count <= state.frames

    @Synchronized
    override fun read(start: Long, out: ShortArray, count: Int): Int {
        if (closed || start < 0) return 0
        val n = min(count.toLong(), state.frames - start).toInt()
        if (n <= 0) return 0
        if (bytes.size < n * 4) bytes = ByteArray(n * 4)
        access.seek(start * 4)
        var got = 0
        while (got < n * 4) {
            val read = access.read(bytes, got, n * 4 - got)
            if (read < 0) break
            got += read
        }
        val whole = got / 4
        ByteBuffer.wrap(bytes, 0, whole * 4).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out, 0, whole * 2)
        return whole
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        access.close()
        onClose()
    }
}
