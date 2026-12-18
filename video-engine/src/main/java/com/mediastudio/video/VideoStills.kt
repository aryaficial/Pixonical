package com.mediastudio.video

import android.graphics.Bitmap
import android.opengl.GLES20
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.ImageFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

data class GifRequest(
    val startSeconds: Float,
    val endSeconds: Float,
    /** Largest width of the picture. */
    val width: Int,
    val fps: Int,
    val dither: Dither,
    val loop: Boolean,
    val labels: List<GifLabel> = emptyList(),
)

/** Makes a GIF from several pictures, each shown for [secondsPerPhoto]. */
data class PhotoGifRequest(
    val width: Int,
    val secondsPerPhoto: Float,
    val dither: Dither,
    val loop: Boolean,
    val labels: List<GifLabel> = emptyList(),
)

data class GifVideoRequest(
    /** How many times the animation plays. */
    val plays: Int,
    /** Shown behind transparent areas. */
    val background: Int,
    val hevc: Boolean,
)

private const val GIF_FRAME_LIMIT = 900

/** Turns part of a video into an animated GIF. */
suspend fun VideoTools.makeGif(job: JobContext, source: SourceFile, request: GifRequest): Unit =
    withContext(Dispatchers.Default) {
        job.progress.stage("Analysing video")
        val info = probe(source.uri)
        val start = (request.startSeconds * 1_000_000L).toLong().coerceAtLeast(0)
        val end = min((request.endSeconds * 1_000_000L).toLong(), info.durationUs)
        if (end - start < 100_000) throw MediaException("Select at least a tenth of a second.")
        val fps = request.fps.coerceIn(1, 30)
        val count = ceil((end - start) / 1_000_000.0 * fps).toInt()
        if (count > GIF_FRAME_LIMIT) {
            throw MediaException(
                "That would be $count frames. Choose at most ${GIF_FRAME_LIMIT / fps} seconds at $fps fps."
            )
        }
        val width = request.width.coerceIn(32, min(1280, info.display.width.coerceAtLeast(32)))
        val height = (width.toDouble() * info.display.height / info.display.width).roundToInt().coerceAtLeast(2)
        val file = job.newOutput("${Format.baseName(source.name)}.gif")
        val coroutine = currentCoroutineContext()
        val overlay = GifOverlay(width, height, request.labels)
        val egl = EglEnv(null)
        try {
            file.outputStream().buffered(1 shl 16).use { stream ->
                val gif = GifWriter(stream, width, height, request.loop, request.dither)
                reading(source.uri, start, end) { reader, surface ->
                    val drawer = FrameDrawer()
                    val output = PixelOutput(
                        VideoSize(width, height), supersample = info.display.width >= width * 2,
                    ) { time, pixels -> overlay.apply(pixels); gif.add(pixels, time) }
                    job.progress.stage("Creating GIF")
                    Pipeline.run(
                        reader, output, SlotTiming.atRate(fps.toDouble()), coroutine, job.progress, start, end - start,
                    ) { drawer.draw(surface, rotation = info.rotation) }
                }
                gif.finish(end - start)
            }
        } finally {
            egl.release()
        }
        job.note("$width × $height · up to $fps fps · ${Format.bytes(file.length())}")
    }

/** Turns pictures into an animated GIF; every picture is fitted inside the first one's frame. */
suspend fun VideoTools.makePhotoGif(job: JobContext, sources: List<SourceFile>, request: PhotoGifRequest): Unit =
    withContext(Dispatchers.Default) {
        if (sources.size < 2) throw MediaException("Choose at least two pictures.")
        if (sources.size > 200) throw MediaException("Choose at most 200 pictures.")
        job.progress.stage("Preparing")
        val first = ImageCodec.info(context, sources.first().uri)
        val width = request.width.coerceIn(32, 1280).let { min(it, first.width.coerceAtLeast(32)) }
        val height = (width.toDouble() * first.height / first.width).roundToInt().coerceAtLeast(2)
        val each = (request.secondsPerPhoto.coerceIn(0.1f, 10f) * 1_000_000L).toLong()
        val file = job.newOutput("${Format.baseName(sources.first().name)}-animation.gif")
        val overlay = GifOverlay(width, height, request.labels)
        val pixels = IntArray(width * height)
        file.outputStream().buffered(1 shl 16).use { stream ->
            val gif = GifWriter(stream, width, height, request.loop, request.dither)
            sources.forEachIndexed { i, source ->
                currentCoroutineContext().ensureActive()
                job.progress.stage("Frame ${i + 1} of ${sources.size}")
                job.progress.update(i.toFloat() / sources.size)
                val decoded = ImageCodec.decode(context, source.uri, width * height * 4)
                val frame = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(frame)
                canvas.drawColor(android.graphics.Color.BLACK)
                val scale = min(width.toFloat() / decoded.bitmap.width, height.toFloat() / decoded.bitmap.height)
                val w = decoded.bitmap.width * scale
                val h = decoded.bitmap.height * scale
                val target = android.graphics.RectF((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
                canvas.drawBitmap(
                    decoded.bitmap, null, target, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
                )
                decoded.bitmap.recycle()
                frame.getPixels(pixels, 0, width, 0, 0, width, height)
                frame.recycle()
                overlay.apply(pixels)
                gif.add(pixels, i * each)
            }
            gif.finish(sources.size * each)
        }
        job.note("$width × $height · ${sources.size} pictures · ${Format.bytes(file.length())}")
    }

/** Converts an animated GIF to MP4, keeping each frame's timing. */
suspend fun VideoTools.gifToVideo(job: JobContext, source: SourceFile, request: GifVideoRequest): Unit =
    withContext(Dispatchers.Default) {
        job.progress.stage("Reading GIF")
        if (source.size > 100L * 1024 * 1024) throw MediaException("This GIF is too large to convert.")
        val data = ByteArrayOutputStream().also { out ->
            SourceFiles.open(context, source.uri).use { it.copyTo(out) }
        }.toByteArray()
        val coroutine = currentCoroutineContext()
        var onePlayMs = 0L
        var frames = 0
        val size = try {
            GifDecoder.decode(data) { _, delay ->
                coroutine.ensureActive()
                onePlayMs += delay
                frames++
                true
            }
            GifDecoder.size(data)
        } catch (e: GifDecoder.Malformed) {
            throw MediaException("${e.message}.", e)
        }
        val (gifWidth, gifHeight) = size
        // Small animations are enlarged by a whole factor so encoders accept them and stay sharp.
        val factor = if (min(gifWidth, gifHeight) >= 320) 1.0
        else min(ceil(320.0 / min(gifWidth, gifHeight)), 1920.0 / maxOf(gifWidth, gifHeight)).coerceAtLeast(1.0)
        val mime = mimeFor(request.hevc)
        val wanted = VideoSize(VideoMath.even(gifWidth * factor), VideoMath.even(gifHeight * factor))
        val output = Encoders.supportedSize(mime, wanted)
        val still = frames == 1
        val plays = if (still) 1 else request.plays.coerceIn(1, 50)
        val totalUs = if (still) 3_000_000L else onePlayMs * 1000 * plays
        if (totalUs > 3_600_000_000L) throw MediaException("The result would be longer than an hour.")
        val fps = if (still) 1 else (frames * 1000.0 / onePlayMs).roundToInt().coerceIn(1, 60)
        val bitrate = VideoMath.bitrate(output, maxOf(fps, 10).toDouble(), VideoQuality.HIGH, request.hevc)
        val scale = VideoMath.quadScale(VideoSize(gifWidth, gifHeight), output, ScaleMode.FIT)
        val width = (output.width * scale.first).roundToInt()
        val height = (output.height * scale.second).roundToInt()
        val file = job.newOutput("${Format.baseName(source.name)}.mp4")

        withEncoderFallback(job, file) { software ->
            writing(file, EncodeSpec(output, bitrate, fps, mime), null, software) { writer ->
                val program = GlProgram(Shaders.IMAGE_VERTEX, Shaders.IMAGE_FRAGMENT)
                val bitmap = Bitmap.createBitmap(gifWidth, gifHeight, Bitmap.Config.ARGB_8888)
                val texture = Gl.upload(bitmap)
                val pixels = IntArray(gifWidth * gifHeight)
                var time = 0L
                var lastLength = 0L
                fun draw() {
                    GLES20.glViewport(0, 0, output.width, output.height)
                    GLES20.glClearColor(0f, 0f, 0f, 1f)
                    GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
                    GLES20.glViewport((output.width - width) / 2, (output.height - height) / 2, width, height)
                    program.use()
                    program.bind(0, "uImage", texture)
                    program.draw()
                }
                job.progress.stage("Encoding video")
                repeat(plays) {
                    GifDecoder.decode(data) { canvas, delay ->
                        coroutine.ensureActive()
                        for (i in pixels.indices) {
                            pixels[i] = if (canvas[i] ushr 24 == 0) request.background else canvas[i]
                        }
                        bitmap.setPixels(pixels, 0, gifWidth, 0, 0, gifWidth, gifHeight)
                        Gl.update(texture, bitmap)
                        lastLength = if (still) totalUs else delay * 1000L
                        writer.frame(time, ::draw)
                        time += lastLength
                        job.progress.update((time.toFloat() / totalUs).coerceAtMost(0.99f))
                        true
                    }
                }
                // A repeat of the last picture gives it its full display time.
                writer.frame(time - lastLength / 2, ::draw)
                job.progress.stage("Finalising")
                writer.finish(totalUs)
                bitmap.recycle()
            }
        }
        job.note("$frames frame(s), played $plays time(s) · ${output.width} × ${output.height}")
    }

/** Saves still pictures from a video at its full resolution. */
suspend fun VideoTools.extractFrames(
    job: JobContext, source: SourceFile, selection: FrameSelection, format: ImageFormat, quality: Int,
): Unit = withContext(Dispatchers.Default) {
    job.progress.stage("Analysing video")
    val info = probe(source.uri)
    val times = FrameTimes.of(selection, info.durationUs)
    if (times.size > FrameTimes.LIMIT) {
        throw MediaException("That is more than ${FrameTimes.LIMIT} pictures. Use a longer interval.")
    }
    val longest = maxOf(info.display.width, info.display.height)
    val scale = min(1.0, 4096.0 / longest)
    val size = VideoSize(
        (info.display.width * scale).roundToInt(), (info.display.height * scale).roundToInt())
    val base = Format.baseName(source.name)
    val coroutine = currentCoroutineContext()
    var saved = 0
    val egl = EglEnv(null)
    try {
        reading(source.uri) { reader, surface ->
            val drawer = FrameDrawer()
            val output = PixelOutput(size, supersample = false) { time, pixels ->
                coroutine.ensureActive()
                val bitmap = Bitmap.createBitmap(pixels, size.width, size.height, Bitmap.Config.ARGB_8888)
                bitmap.setHasAlpha(false)
                val stamp = Format.duration(time / 1000).replace(':', '-')
                saved++
                val number = saved.toString().padStart(3, '0')
                job.newOutput("$base-$number-$stamp.${format.extension}").outputStream().buffered().use {
                    ImageCodec.encode(bitmap, format, quality, it)
                }
                bitmap.recycle()
            }
            val draw = { drawer.draw(surface, rotation = info.rotation) }
            job.progress.stage("Saving pictures")
            val sparse = times.size < 2 || info.durationUs / times.size > 2_000_000
            if (!sparse) {
                Pipeline.run(
                    reader, output, SlotTiming { times.getOrNull(it) }, coroutine, job.progress, draw = draw,
                )
            } else {
                // Jumping to each time is far faster than decoding the whole video.
                times.forEachIndexed { index, time ->
                    reader.seek((time - 20_000).coerceAtLeast(0))
                    if (reader.next(coroutine) != null) {
                        reader.take()
                        output.frame(time, draw)
                    } else {
                        // Past the final frame: step back and keep the last one available.
                        reader.seek((time - 1_000_000).coerceAtLeast(0))
                        var found = false
                        while (reader.next(coroutine) != null) {
                            reader.take()
                            found = true
                        }
                        if (found) output.frame(time, draw)
                    }
                    job.progress.update((index + 1f) / times.size)
                }
            }
        }
    } finally {
        egl.release()
    }
    if (saved == 0) throw MediaException("No pictures could be read from this video.")
    job.note("$saved picture(s) at ${size.width} × ${size.height}.")
}
