package com.mediastudio.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.net.Uri
import android.opengl.GLES20
import com.mediastudio.core.MediaException
import com.mediastudio.core.Progress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Writes [file] as a copy of [source] in which every frame has been through [develop]: an upright picture
 * and the number of the frame in, the finished picture out ([develop] may return a new bitmap; the one it
 * was given is reused). The original sound is copied untouched when the container allows it.
 * The long side is limited to [maxSide], which keeps the work fast.
 */
suspend fun VideoTools.applyLook(
    source: Uri, file: File, maxSide: Int, progress: Progress, develop: (Bitmap, Int) -> Bitmap,
): Unit = withContext(Dispatchers.Default) {
    val info = probe(source)
    val scale = min(1.0, maxSide.toDouble() / max(info.display.width, info.display.height))
    val wanted = VideoSize(
        (info.display.width * scale).roundToInt().coerceAtLeast(2), (info.display.height * scale).roundToInt().coerceAtLeast(2),
    )
    val mime = mimeFor(false)
    val size = Encoders.supportedSize(mime, wanted)
    val fps = min(info.fps, 30.0)
    val bitrate = VideoMath.bitrate(size, fps, VideoQuality.HIGH, false)
    val sound = info.audio?.takeIf { AudioPassthrough.fitsMp4(it.mime) }?.let { SoundTrack(source) }
    val coroutine = currentCoroutineContext()
    var software = false
    progress.stage("Applying the camera")
    while (true) {
        try {
            writing(file, EncodeSpec(size, bitrate, fps.roundToInt(), mime, 0), sound, software) { writer ->
                reading(source) { reader, surface ->
                    val drawer = FrameDrawer()
                    val output = LookOutput(writer, size, develop)
                    try {
                        Pipeline.run(
                            reader, output, DirectTiming(maxFps = 30), coroutine, progress, 0, reader.durationUs,
                        ) { drawer.draw(surface, rotation = info.rotation) }
                    } finally {
                        output.release()
                    }
                    writer.finish(reader.durationUs)
                }
            }
            return@withContext
        } catch (e: IllegalStateException) {
            // A hardware encoder that fails part way is retried once with the software encoder.
            coroutine.ensureActive()
            if (software) throw MediaException("This video could not be processed on this device.", e)
            file.delete()
            software = true
        }
    }
}

/** Reads each decoded frame back, lets [develop] change it, and draws the result into the encoder. */
private class LookOutput(
    private val writer: VideoWriter,
    private val size: VideoSize,
    private val develop: (Bitmap, Int) -> Bitmap,
) : FrameOutput {
    private val buffer = FrameBuffer(size.width, size.height)
    private val bytes = ByteBuffer.allocateDirect(size.width * size.height * 4).order(ByteOrder.nativeOrder())
    private val raw = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    private val upright = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
    private val flip = Matrix().apply { setScale(1f, -1f, 0f, size.height / 2f) }
    private val program = GlProgram(Shaders.IMAGE_VERTEX, Shaders.IMAGE_FRAGMENT)
    private var texture = 0
    private var count = 0

    override fun frame(timeUs: Long, draw: () -> Unit) {
        buffer.bind()
        draw()
        bytes.clear()
        GLES20.glReadPixels(0, 0, size.width, size.height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, bytes)
        bytes.rewind()
        raw.copyPixelsFromBuffer(bytes)
        // OpenGL rows start at the bottom.
        Canvas(upright).drawBitmap(raw, flip, null)
        val done = develop(upright, count++)
        if (texture == 0) texture = Gl.upload(done) else Gl.update(texture, done)
        if (done !== upright) done.recycle()
        writer.frame(timeUs) {
            program.use()
            program.bind(0, "uImage", texture)
            program.draw()
        }
    }

    override fun idle() = writer.idle()

    fun release() {
        if (texture != 0) GLES20.glDeleteTextures(1, intArrayOf(texture), 0)
        buffer.delete()
        GLES20.glDeleteTextures(1, intArrayOf(buffer.texture), 0)
        program.release()
        raw.recycle()
        upright.recycle()
    }
}
