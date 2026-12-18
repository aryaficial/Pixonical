package com.mediastudio.video

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.os.Build
import android.os.Bundle
import com.mediastudio.audio.openTrack
import com.mediastudio.core.MediaException
import com.mediastudio.core.Progress
import java.io.Closeable
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * Decodes one video track into a GPU texture. Frame times are relative to the first frame of the
 * file. Frames are delivered as stored; callers handle rotation.
 */
class VideoReader(
    context: Context,
    uri: Uri,
    val surface: DecoderSurface,
    startUs: Long = 0,
    private val endUs: Long = Long.MAX_VALUE,
    /** Delivers the frames last to first. Every frame of the file must be a key frame. */
    private val reversed: Boolean = false,
) : Closeable {
    private val extractor: MediaExtractor
    private val decoder: MediaCodec
    private val info = MediaCodec.BufferInfo()
    private val base: Long
    private var times = LongArray(0)
    private var cursor = -1
    private var from = startUs
    private var pending = -1
    private var inputDone = false
    private var outputDone = false
    private var last = -1L

    /** Length of the track, or 0 when unknown. */
    val durationUs: Long

    init {
        val (source, format) = openTrack(context, uri, "video/")
            ?: throw MediaException("This file has no video track.")
        extractor = source
        var codec: MediaCodec? = null
        try {
            durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else 0L
            if (reversed) {
                times = keyFrameTimes(source)
                cursor = times.size - 1
                base = 0
            } else base = source.sampleTime.coerceAtLeast(0)
            // Orientation is handled by the caller, so the decoder must not rotate.
            if (Build.VERSION.SDK_INT >= 23) format.setInteger(MediaFormat.KEY_ROTATION, 0)
            if (Build.VERSION.SDK_INT >= 31 && format.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                val transfer = format.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                if (transfer == MediaFormat.COLOR_TRANSFER_HLG || transfer == MediaFormat.COLOR_TRANSFER_ST2084) {
                    format.setInteger(MediaFormat.KEY_COLOR_TRANSFER_REQUEST, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
                }
            }
            val mime = format.getString(MediaFormat.KEY_MIME)!!
            val created = try {
                MediaCodec.createDecoderByType(mime)
            } catch (e: Exception) {
                throw MediaException("This device cannot decode $mime video.", e)
            }
            codec = created
            try {
                created.configure(format, surface.surface, null, 0)
            } catch (e: Exception) {
                throw MediaException("This video's resolution or codec is not supported by the device.", e)
            }
            created.start()
            decoder = created
            if (startUs > 0) source.seekTo(base + startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
        } catch (e: Throwable) {
            codec?.release()
            source.release()
            throw e
        }
    }

    private fun keyFrameTimes(source: MediaExtractor): LongArray {
        var list = LongArray(1024)
        var n = 0
        while (source.sampleTime >= 0) {
            if (source.sampleFlags and MediaExtractor.SAMPLE_FLAG_SYNC == 0) throw NotAllKeyFrames()
            if (n == list.size) list = list.copyOf(n * 2)
            list[n++] = source.sampleTime
            if (!source.advance()) break
        }
        if (n == 0) throw MediaException("No video frames were found.")
        return list.copyOf(n).also { it.sort() }
    }

    /** Jumps so that the next frame delivered is the first one at or after [timeUs]. */
    fun seek(timeUs: Long) {
        decoder.flush()
        pending = -1
        inputDone = false
        outputDone = false
        last = -1
        from = timeUs
        extractor.seekTo(base + timeUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
    }

    /**
     * Waits for the next frame and returns its time, or null at the end. The frame must then be
     * [take]n or [drop]ped. [pump] lets the consumer make progress while waiting.
     */
    fun next(coroutine: CoroutineContext, pump: () -> Unit = {}): Long? {
        if (pending >= 0) drop()
        var lastActivity = System.currentTimeMillis()
        while (!outputDone) {
            coroutine.ensureActive()
            pump()
            if (!inputDone) feed()
            val index = decoder.dequeueOutputBuffer(info, 5_000)
            if (index >= 0) {
                lastActivity = System.currentTimeMillis()
                val end = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                val time = info.presentationTimeUs - base
                if (info.size > 0 && time >= endUs) {
                    decoder.releaseOutputBuffer(index, false)
                    outputDone = true
                    break
                }
                if (end) outputDone = true
                if (info.size > 0 && time >= from && time > last) {
                    pending = index
                    last = time
                    return time
                }
                decoder.releaseOutputBuffer(index, false)
            } else if (System.currentTimeMillis() - lastActivity > 10_000) {
                throw MediaException("The video decoder stopped responding.")
            }
        }
        return null
    }

    /** Makes the waiting frame the current content of [surface]. */
    fun take() {
        check(pending >= 0)
        decoder.releaseOutputBuffer(pending, true)
        pending = -1
        surface.await()
    }

    fun drop() {
        if (pending >= 0) decoder.releaseOutputBuffer(pending, false)
        pending = -1
    }

    private fun feed() {
        val index = decoder.dequeueInputBuffer(0)
        if (index < 0) return
        if (reversed) {
            var size = -1
            var time = 0L
            if (cursor >= 0) {
                extractor.seekTo(times[cursor], MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
                time = times[times.size - 1] - times[cursor]
                cursor--
            }
            if (size < 0) {
                decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                inputDone = true
            } else decoder.queueInputBuffer(index, 0, size, time, 0)
            return
        }
        val size = extractor.readSampleData(decoder.getInputBuffer(index)!!, 0)
        val time = extractor.sampleTime
        // A little beyond the end is needed because frames can be stored out of display order.
        if (size < 0 || (endUs != Long.MAX_VALUE && time - base > endUs + 1_000_000)) {
            decoder.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            inputDone = true
        } else {
            decoder.queueInputBuffer(index, 0, size, time, 0)
            extractor.advance()
        }
    }

    override fun close() {
        runCatching { decoder.stop() }
        decoder.release()
        extractor.release()
    }
}

/** The device encoder ignored the request to make every frame a key frame. */
class NotAllKeyFrames : IllegalStateException("Key frames were not produced")

/** Draws the current decoder frame, scaled and turned, over black. */
class FrameDrawer {
    private val program = GlProgram(Shaders.ROTATE_VERTEX, Shaders.COPY_FRAGMENT)

    fun draw(surface: DecoderSurface, scale: Pair<Float, Float> = 1f to 1f, rotation: Int = 0) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        program.use()
        program.set("uScale", scale.first, scale.second)
        program.rotation("uRotate", rotation)
        program.matrix("uTexture", surface.matrix)
        program.bind(0, "uVideo", surface.textureId, GLES11Ext.GL_TEXTURE_EXTERNAL_OES)
        program.draw()
    }
}

/** Where finished frames go. [draw] renders into the already bound target. */
interface FrameOutput {
    fun frame(timeUs: Long, draw: () -> Unit)

    /** Called while waiting for input. */
    fun idle() = Unit
}

data class EncodeSpec(
    val size: VideoSize,
    val bitrate: Int,
    val frameRate: Int,
    val mime: String,
    /** Orientation stored in the container. */
    val rotation: Int = 0,
)

/** Encoder, GPU context and MP4 file. Create it before any [DecoderSurface]. */
class VideoWriter(
    file: File,
    private val spec: EncodeSpec,
    audio: AudioPassthrough?,
    audioBaseUs: Long,
    softwareOnly: Boolean,
    /** Makes every frame independently decodable. */
    private val allKeyFrames: Boolean = false,
) : FrameOutput, Closeable {
    private val encoder = Encoders.open(
        spec.mime, spec.size, spec.bitrate, spec.frameRate, softwareOnly, if (allKeyFrames) 0 else 2)
    private val egl: EglEnv
    private val output: Mp4Output

    val hardware get() = encoder.hardware
    var count = 0
        private set

    init {
        var env: EglEnv? = null
        try {
            env = EglEnv(encoder.surface)
            output = Mp4Output(file, encoder, audio, spec.rotation, audioBaseUs)
            egl = env
        } catch (e: Throwable) {
            env?.release()
            encoder.release()
            throw e
        }
    }

    override fun frame(timeUs: Long, draw: () -> Unit) {
        output.drain(0)
        if (allKeyFrames) {
            encoder.codec.setParameters(Bundle().apply { putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0) })
        }
        Gl.screen(spec.size.width, spec.size.height)
        draw()
        output.drain(0)
        egl.submit(timeUs)
        count++
    }

    override fun idle() {
        output.drain(0)
    }

    fun finish(durationUs: Long) = output.finish(durationUs)

    override fun close() {
        output.close()
        egl.release()
        encoder.release()
    }
}

/** Reads frames back as ARGB pixels, averaging 2x2 samples when [supersample] is set. */
class PixelOutput(
    val size: VideoSize,
    private val supersample: Boolean,
    private val onFrame: (timeUs: Long, pixels: IntArray) -> Unit,
) : FrameOutput {
    private val factor = if (supersample) 2 else 1
    private val buffer = FrameBuffer(size.width * factor, size.height * factor)
    private val bytes = ByteBuffer.allocateDirect(buffer.width * buffer.height * 4).order(ByteOrder.nativeOrder())
    private val raw = ByteArray(buffer.width * buffer.height * 4)

    override fun frame(timeUs: Long, draw: () -> Unit) {
        buffer.bind()
        draw()
        bytes.clear()
        GLES20.glReadPixels(0, 0, buffer.width, buffer.height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes)
        bytes.position(0)
        bytes.get(raw)
        val pixels = IntArray(size.width * size.height)
        val stride = buffer.width * 4
        for (y in 0 until size.height) {
            // OpenGL rows start at the bottom.
            val row = (buffer.height - 1 - y * factor) * stride
            for (x in 0 until size.width) {
                var r = 0
                var g = 0
                var b = 0
                for (dy in 0 until factor) for (dx in 0 until factor) {
                    val at = row - dy * stride + (x * factor + dx) * 4
                    r += raw[at].toInt() and 255
                    g += raw[at + 1].toInt() and 255
                    b += raw[at + 2].toInt() and 255
                }
                val n = factor * factor
                pixels[y * size.width + x] = (255 shl 24) or (r / n shl 16) or (g / n shl 8) or (b / n)
            }
        }
        onFrame(timeUs, pixels)
    }
}

/** The single decode → time mapping → output loop shared by every video operation. */
object Pipeline {
    fun run(
        reader: VideoReader,
        output: FrameOutput,
        timing: FrameTiming,
        coroutine: CoroutineContext,
        progress: Progress,
        /** Source time of the first wanted frame. */
        startUs: Long = 0,
        lengthUs: Long = reader.durationUs - startUs,
        /** Added to every output time, used when joining clips. */
        offsetUs: Long = 0,
        draw: () -> Unit,
    ) {
        while (true) {
            val time = reader.next(coroutine) { output.idle() } ?: break
            val relative = (time - startUs).coerceAtLeast(0)
            val step = timing.next(relative)
            step.held.forEach { output.frame(offsetUs + it, draw) }
            if (step.latch) reader.take() else reader.drop()
            step.fresh.forEach { output.frame(offsetUs + it, draw) }
            if (lengthUs > 0) progress.update((relative.toFloat() / lengthUs).coerceAtMost(0.99f))
        }
        timing.finish(lengthUs).forEach {
            coroutine.ensureActive()
            output.frame(offsetUs + it, draw)
        }
    }
}
