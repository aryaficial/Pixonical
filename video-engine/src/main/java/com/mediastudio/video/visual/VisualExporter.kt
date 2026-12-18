package com.mediastudio.video.visual

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaFormat
import android.net.Uri
import com.mediastudio.audio.AacSink
import com.mediastudio.audio.FilePcmSource
import com.mediastudio.audio.MixLibrary
import com.mediastudio.audio.Mixer
import com.mediastudio.audio.SoundNeed
import com.mediastudio.audio.openTrack
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.video.EncodeSpec
import com.mediastudio.video.Encoders
import com.mediastudio.video.Gl
import com.mediastudio.video.GlProgram
import com.mediastudio.video.Shaders
import com.mediastudio.video.SoundTrack
import com.mediastudio.video.VideoMath
import com.mediastudio.video.VideoQuality
import com.mediastudio.video.VideoSize
import com.mediastudio.video.VideoTools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max

data class VisualExportSettings(
    /** Pixels along the shorter side. */
    val shortSide: Int = 1080,
    val fps: Int = 30,
    val quality: VideoQuality = VideoQuality.HIGH,
    val hevc: Boolean = false,
)

/** Turns a sound file into an MP4 with an animated visual. */
class VisualExporter(
    private val context: Context,
    private val videoTools: VideoTools,
    private val library: MixLibrary,
) {
    suspend fun export(
        job: JobContext, audio: String, config: VisualConfig, settings: VisualExportSettings, name: String,
    ): Unit = withContext(Dispatchers.IO) {
        job.progress.stage("Reading sound")
        val raw = library.raw(audio) { job.progress.update(it) }
            ?: throw MediaException("This file has no sound.")
        val samples = raw.length() / 4
        if (samples == 0L) throw MediaException("This sound file is empty.")
        val durationUs = Mixer.timeUs(samples)

        // The visual needs the sound measured, and the video needs it as AAC. AAC originals are
        // copied as they are; anything else is encoded while the measuring runs.
        val copy = canCopy(Uri.parse(audio))
        job.progress.stage(if (copy) "Measuring sound" else "Preparing sound")
        val (analysis, sound) = coroutineScope {
            val measured = AtomicBoolean()
            val encoding = if (copy) null else async(Dispatchers.Default) {
                val encoded = File(job.tempDir, "visual.m4a")
                val whole = SoundNeed(audio, 0, 0, durationUs, 1f, false, 1f, 0, 0)
                library.mix(listOf(whole)).use { mix ->
                    AacSink(encoded, Mixer.RATE, 2).use { sink ->
                        library.write(mix, durationUs, sink) { if (measured.get()) job.progress.update(it) }
                    }
                }
                Uri.fromFile(encoded)
            }
            val measuring = currentCoroutineContext()
            val result = FilePcmSource(raw).use { source ->
                SoundAnalysis.of(source, settings.fps, config.smoothing) {
                    measuring.ensureActive()
                    job.progress.update(it)
                }
            }
            measured.set(true)
            result to (encoding?.await() ?: Uri.parse(audio))
        }

        val coroutine = currentCoroutineContext()
        val mime = videoTools.mimeFor(settings.hevc)
        val (w, h) = config.size(settings.shortSide)
        val size = Encoders.supportedSize(mime, VideoSize(w, h))
        if (size.width != w || size.height != h) {
            job.note("The size was changed to ${size.width} × ${size.height} to suit this device's encoder.")
        }
        val bitrate = max(500_000, VideoMath.bitrate(size, settings.fps.toDouble(), settings.quality, settings.hevc))
        val file = job.newOutput("$name.mp4")

        // Frames are drawn on several processors while the encoder takes them in order.
        val cores = Runtime.getRuntime().availableProcessors()
        val frameBytes = size.width.toLong() * size.height * 4
        val room = (Runtime.getRuntime().maxMemory() / 4 / frameBytes).toInt()
        val drawers = (cores - 1).coerceIn(1, 3)
        val renderers = List(drawers) { VisualRenderer(context) }
        val bitmaps = ArrayList<Bitmap>()
        try {
            val artwork = config.image?.let { renderers[0].artwork(it) }
            repeat(room.coerceIn(2, drawers + 2)) {
                bitmaps.add(Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888))
            }
            val hardware = videoTools.withEncoderFallback(job, file) { software ->
                videoTools.writing(
                    file, EncodeSpec(size, bitrate, settings.fps, mime), SoundTrack(sound), software,
                ) { writer ->
                    val program = GlProgram(Shaders.IMAGE_VERTEX, Shaders.IMAGE_FRAGMENT)
                    var texture = 0
                    job.progress.stage("Rendering video")
                    OrderedFrames(renderers, bitmaps).run(
                        analysis.frames,
                        draw = { renderer, bitmap, i ->
                            val timeUs = i * 1_000_000L / settings.fps
                            renderer.draw(
                                Canvas(bitmap), size.width, size.height, config, artwork, analysis.frame(i),
                                timeUs / 1_000_000f, timeUs.toFloat() / durationUs,
                            )
                        },
                        use = { i, bitmap ->
                            coroutine.ensureActive()
                            if (texture == 0) texture = Gl.upload(bitmap) else Gl.replace(texture, bitmap)
                            writer.frame(i * 1_000_000L / settings.fps) {
                                program.use()
                                program.bind(0, "uImage", texture)
                                program.draw()
                            }
                            job.progress.update(i.toFloat() / analysis.frames)
                        },
                    )
                    job.progress.stage("Finalising")
                    writer.finish(durationUs)
                    program.release()
                    writer.hardware
                }
            }
            if (!hardware) job.note("Software encoding was used; this is slower.")
        } finally {
            renderers.forEach { it.close() }
            bitmaps.forEach { it.recycle() }
        }
        if (copy) job.note("The original sound was copied without re-encoding.")
        job.note("${size.width} × ${size.height} · ${settings.fps} fps · ${Format.bytes(file.length())}")
    }

    /** Whether the sound track can go into the MP4 exactly as it is. */
    private fun canCopy(uri: Uri): Boolean {
        val (extractor, format) = openTrack(context, uri, "audio/") ?: return false
        return try {
            // Tracks that begin before zero are encoded again so that nothing is lost.
            format.getString(MediaFormat.KEY_MIME) == MediaFormat.MIMETYPE_AUDIO_AAC && extractor.sampleTime >= 0
        } finally {
            extractor.release()
        }
    }
}
