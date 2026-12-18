package com.mediastudio.video.timeline

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.opengl.GLES20
import com.mediastudio.audio.AacSink
import com.mediastudio.audio.AudioOutput
import com.mediastudio.audio.MixLibrary
import com.mediastudio.audio.mixExtension
import com.mediastudio.audio.mixSink
import com.mediastudio.audio.Mixer
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.studio.PhotoRenderer
import com.mediastudio.video.Dither
import com.mediastudio.video.EglEnv
import com.mediastudio.video.EncodeSpec
import com.mediastudio.video.Encoders
import com.mediastudio.video.FrameBuffer
import com.mediastudio.video.Gl
import com.mediastudio.video.GifWriter
import com.mediastudio.video.SoundTrack
import com.mediastudio.video.VideoMath
import com.mediastudio.video.VideoQuality
import com.mediastudio.video.VideoSize
import com.mediastudio.video.VideoTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

data class VideoExportSettings(
    /** Pixels along the shorter side. */
    val shortSide: Int = 1080,
    val fps: Int = 30,
    val quality: VideoQuality = VideoQuality.HIGH,
    val hevc: Boolean = false,
    /** Overrides [quality] when set. */
    val targetBytes: Long? = null,
)

/** Reads composed frames back as ARGB pixels. */
private class ReadBack(val width: Int, val height: Int) {
    val buffer = FrameBuffer(width, height)
    private val bytes = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.nativeOrder())
    private val raw = ByteArray(width * height * 4)

    fun pixels(): IntArray {
        buffer.bind()
        bytes.clear()
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes)
        bytes.position(0)
        bytes.get(raw)
        val out = IntArray(width * height)
        for (y in 0 until height) {
            // OpenGL rows start at the bottom.
            var at = (height - 1 - y) * width * 4
            for (x in 0 until width) {
                out[y * width + x] = -0x1000000 or ((raw[at].toInt() and 255) shl 16) or
                    ((raw[at + 1].toInt() and 255) shl 8) or (raw[at + 2].toInt() and 255)
                at += 4
            }
        }
        return out
    }
}

class TimelineExporter(
    private val context: Context,
    private val videoTools: VideoTools,
    private val renderer: PhotoRenderer,
    private val library: MixLibrary,
) {
    private fun check(project: VideoProject) {
        if (project.clips.isEmpty()) throw MediaException("Add a clip to the timeline first.")
    }

    /** The project's whole sound as AAC, or null when it is silent. */
    private suspend fun soundtrack(job: JobContext, project: VideoProject, file: File): Boolean {
        val needs = project.sounds()
        if (needs.isEmpty()) return false
        job.progress.stage("Preparing sound")
        library.mix(needs) { job.progress.update(it) }.use { mix ->
            if (mix.mixer.length == 0L) return false
            job.progress.stage("Mixing sound")
            AacSink(file, Mixer.RATE, 2).use { sink ->
                library.write(mix, project.durationUs, sink) { job.progress.update(it) }
            }
        }
        return true
    }

    suspend fun video(job: JobContext, project: VideoProject, settings: VideoExportSettings, name: String): Unit =
        withContext(Dispatchers.IO) {
            check(project)
            val mime = videoTools.mimeFor(settings.hevc)
            val (w, h) = project.size(settings.shortSide)
            val size = Encoders.supportedSize(mime, VideoSize(w, h))
            if (size.width != w || size.height != h) {
                job.note("The size was changed to ${size.width} × ${size.height} to suit this device's encoder.")
            }
            val seconds = project.durationUs / 1_000_000.0
            val mixed = File(job.tempDir, "mix.m4a")
            val hasSound = soundtrack(job, project, mixed)
            val bitrate = settings.targetBytes?.let {
                VideoMath.bitrateForTarget(it, seconds, if (hasSound) 128_000 else 0)
                    ?: throw MediaException("The target size is too small for a video of this length.")
            } ?: VideoMath.bitrate(size, settings.fps.toDouble(), settings.quality, settings.hevc)
            val frames = max(1, ceil(seconds * settings.fps - 0.001).toInt())
            val file = job.newOutput("$name.mp4")
            val sound = if (hasSound) SoundTrack(Uri.fromFile(mixed)) else null
            val coroutine = currentCoroutineContext()
            val hardware = videoTools.withEncoderFallback(job, file) { software ->
                videoTools.writing(file, EncodeSpec(size, bitrate, settings.fps, mime), sound, software) { writer ->
                    // Everything below stays on this thread, which owns the graphics context.
                    Compositor(context, renderer).use { compositor ->
                        job.progress.stage("Rendering video")
                        for (i in 0 until frames) {
                            coroutine.ensureActive()
                            val time = i * 1_000_000L / settings.fps
                            writer.frame(time) {
                                compositor.draw(project, time, size.width, size.height) {
                                    Gl.screen(size.width, size.height)
                                }
                            }
                            job.progress.update(i.toFloat() / frames)
                        }
                        job.progress.stage("Finalising")
                        writer.finish(project.durationUs)
                    }
                    writer.hardware
                }
            }
            if (!hardware) job.note("Software encoding was used; this is slower.")
            job.note(
                "${size.width} × ${size.height} · ${settings.fps} fps · ${Format.bytes(file.length())}"
            )
        }

    suspend fun gif(
        job: JobContext, project: VideoProject, width: Int, fps: Int, dither: Dither, loop: Boolean, name: String,
    ): Unit = withContext(Dispatchers.IO) {
        check(project)
        val count = max(1, ceil(project.durationUs / 1_000_000.0 * fps - 0.001).toInt())
        if (count > GIF_FRAME_LIMIT) {
            throw MediaException(
                "That would be $count frames. Shorten the video to ${GIF_FRAME_LIMIT / fps} seconds or lower the frame rate."
            )
        }
        val w = width.coerceIn(32, 1280)
        val h = max(2, (w / project.ratio).roundToInt())
        val file = job.newOutput("$name.gif")
        val coroutine = currentCoroutineContext()
        val egl = EglEnv(null)
        try {
            Compositor(context, renderer).use { compositor ->
                val target = ReadBack(w, h)
                file.outputStream().buffered(1 shl 16).use { stream ->
                    val gif = GifWriter(stream, w, h, loop, dither)
                    job.progress.stage("Creating GIF")
                    for (i in 0 until count) {
                        coroutine.ensureActive()
                        val time = i * 1_000_000L / fps
                        compositor.draw(project, time, w, h) { target.buffer.bind() }
                        gif.add(target.pixels(), time)
                        job.progress.update(i.toFloat() / count)
                    }
                    gif.finish(project.durationUs)
                }
            }
        } finally {
            egl.release()
        }
        job.note("$w × $h · up to $fps fps · ${Format.bytes(file.length())}")
    }

    /** The project's sound on its own. */
    suspend fun audio(job: JobContext, project: VideoProject, format: AudioOutput, name: String): Unit =
        withContext(Dispatchers.IO) {
            check(project)
            val needs = project.sounds()
            if (needs.isEmpty()) throw MediaException("This project has no sound.")
            job.progress.stage("Preparing sound")
            library.mix(needs) { job.progress.update(it) }.use { mix ->
                if (mix.mixer.length == 0L) throw MediaException("This project has no sound.")
                job.progress.stage("Saving sound")
                val file = job.newOutput("$name.${format.mixExtension}")
                mixSink(file, format).use { sink ->
                    library.write(mix, project.durationUs, sink) { job.progress.update(it) }
                }
            }
        }

    /** One frame as a picture. */
    suspend fun still(job: JobContext, project: VideoProject, timeUs: Long, shortSide: Int, name: String): Unit =
        withContext(Dispatchers.IO) {
            check(project)
            val (w, h) = project.size(shortSide)
            job.progress.stage("Rendering frame")
            val egl = EglEnv(null)
            val pixels = try {
                Compositor(context, renderer).use { compositor ->
                    val target = ReadBack(w, h)
                    compositor.draw(project, timeUs, w, h) { target.buffer.bind() }
                    target.pixels()
                }
            } finally {
                egl.release()
            }
            val bitmap = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
            val file = job.newOutput("$name-${Format.duration(timeUs / 1000).replace(':', '-')}.png")
            file.outputStream().buffered().use { ImageCodec.encode(bitmap, ImageFormat.PNG, 100, it) }
            bitmap.recycle()
            job.note("$w × $h")
        }

    private companion object {
        const val GIF_FRAME_LIMIT = 900
    }
}
