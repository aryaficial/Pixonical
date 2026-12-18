package com.mediastudio.image

import android.content.Context
import android.graphics.Bitmap
import com.mediastudio.core.DeviceProfile
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import kotlinx.coroutines.ensureActive
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.ByteArrayOutputStream
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

object OpenCv {
    private var loaded = false

    @Synchronized
    fun ensure() {
        if (!loaded) loaded = OpenCVLoader.initLocal()
        if (!loaded) throw MediaException("The image processing library could not be loaded on this device.")
    }
}

enum class Resampling(val label: String) { AUTO("Auto"), SMOOTH("Smooth"), HARD("Hard edges") }

private class CountingStream : OutputStream() {
    var count = 0L
    override fun write(b: Int) { count++ }
    override fun write(b: ByteArray, off: Int, len: Int) { count += len }
}

object ImageScaler {
    /** High-quality resize: area averaging when shrinking, Lanczos when enlarging. */
    fun resize(source: Bitmap, target: Dimensions, mode: Resampling = Resampling.AUTO): Bitmap {
        if (source.width == target.width && source.height == target.height) return source
        OpenCv.ensure()
        val input = Mat()
        val output = Mat()
        try {
            Utils.bitmapToMat(source, input)
            val shrinking = target.width <= source.width && target.height <= source.height
            val enlarging = target.width >= source.width && target.height >= source.height
            val method = when {
                mode == Resampling.HARD -> Imgproc.INTER_NEAREST
                shrinking -> Imgproc.INTER_AREA
                mode == Resampling.AUTO && enlarging && looksLikePixelArt(source) &&
                    target.width % source.width == 0 && target.height % source.height == 0 -> Imgproc.INTER_NEAREST
                enlarging -> Imgproc.INTER_LANCZOS4
                else -> Imgproc.INTER_CUBIC
            }
            Imgproc.resize(input, output, Size(target.width.toDouble(), target.height.toDouble()), 0.0, 0.0, method)
            val result = Bitmap.createBitmap(target.width, target.height, Bitmap.Config.ARGB_8888)
            Utils.matToBitmap(output, result)
            result.setHasAlpha(source.hasAlpha())
            return result
        } finally {
            input.release()
            output.release()
        }
    }

    private fun looksLikePixelArt(bitmap: Bitmap): Boolean {
        val colors = HashSet<Int>()
        val stepX = (bitmap.width / 64).coerceAtLeast(1)
        val stepY = (bitmap.height / 64).coerceAtLeast(1)
        for (y in 0 until bitmap.height step stepY) {
            for (x in 0 until bitmap.width step stepX) {
                colors.add(bitmap.getPixel(x, y))
                if (colors.size > 48) return false
            }
        }
        return bitmap.width <= 512 && bitmap.height <= 512
    }
}

data class CompressRequest(val format: ImageFormat, val quality: Int, val targetBytes: Long?)

data class ResizeRequest(
    val target: Dimensions,
    val format: ImageFormat,
    val quality: Int,
    val resampling: Resampling,
    val dpi: Int?,
)

class ImageTools(private val context: Context, private val device: DeviceProfile) {
    /** Exact encoded size for a bitmap with the given settings, without writing a file. */
    fun encodedSize(bitmap: Bitmap, format: ImageFormat, quality: Int): Long {
        val counter = CountingStream()
        ImageCodec.encode(bitmap, format, quality, counter)
        return counter.count
    }

    suspend fun compress(job: JobContext, source: SourceFile, request: CompressRequest): Unit = with(job) {
        progress.stage("Decoding")
        val decoded = ImageCodec.decode(context, source.uri, device.maxImagePixels())
        val bitmap = decoded.bitmap
        try {
            if (decoded.downsampled) {
                note("Reduced to ${bitmap.width} × ${bitmap.height} to fit this device's memory.")
            }
            if (bitmap.hasAlpha() && !request.format.alpha) note("Transparency was filled with white.")
            val name = "${Format.baseName(source.name)}-compressed.${request.format.extension}"
            val file = newOutput(name)
            val target = request.targetBytes
            if (target == null) {
                progress.stage("Encoding")
                file.outputStream().buffered().use { ImageCodec.encode(bitmap, request.format, request.quality, it) }
            } else {
                progress.stage("Searching for target size")
                val active = coroutineContext
                var scaled = bitmap
                var scaledFor = 1f
                fun at(scale: Float): Bitmap {
                    if (scale != scaledFor) {
                        if (scaled !== bitmap) scaled.recycle()
                        scaled = ImageScaler.resize(bitmap, scaledSize(bitmap, scale))
                        scaledFor = scale
                    }
                    return scaled
                }
                try {
                    val best = TargetSizeSearch.search(target, request.format.lossy) { q, s ->
                        active.ensureActive()
                        encodedSize(at(s), request.format, q)
                    }
                    val chosen = at(best.scale)
                    file.outputStream().buffered().use { ImageCodec.encode(chosen, request.format, best.quality, it) }
                    if (best.scale < 1f) {
                        note("Dimensions reduced to ${chosen.width} × ${chosen.height} to approach the target.")
                    }
                    if (request.format.lossy) note("Quality used: ${best.quality}.")
                    if (!best.met) note("The target could not be reached. This is the closest result.")
                } finally {
                    if (scaled !== bitmap) scaled.recycle()
                }
            }
            if (source.size > 0) {
                val change = ((1 - file.length().toDouble() / source.size) * 100).roundToInt()
                note(
                    "${Format.bytes(source.size)} → ${Format.bytes(file.length())} " +
                        if (change >= 0) "($change% smaller)" else "(${-change}% larger: try lower quality or another format)"
                )
            }
        } finally {
            bitmap.recycle()
        }
    }

    suspend fun resize(job: JobContext, source: SourceFile, request: ResizeRequest): Unit = with(job) {
        ResizeMath.problem(request.target, device.maxImagePixels())?.let { throw MediaException(it) }
        progress.stage("Decoding")
        val decoded = ImageCodec.decode(context, source.uri, device.maxImagePixels())
        var result: Bitmap? = null
        try {
            if (decoded.downsampled && (request.target.width > decoded.bitmap.width)) {
                note("The source was decoded at reduced size to fit memory.")
            }
            coroutineContext.ensureActive()
            progress.stage("Resampling")
            val resized = ImageScaler.resize(decoded.bitmap, request.target, request.resampling)
            result = resized
            coroutineContext.ensureActive()
            progress.stage("Encoding")
            val name = "${Format.baseName(source.name)}-${request.target.width}x${request.target.height}" +
                ".${request.format.extension}"
            val buffer = ByteArrayOutputStream()
            ImageCodec.encode(resized, request.format, request.quality, buffer)
            var bytes = buffer.toByteArray()
            request.dpi?.let { dpi ->
                when (request.format) {
                    ImageFormat.JPEG -> bytes = DensityMetadata.jpeg(bytes, dpi)
                    ImageFormat.PNG -> bytes = DensityMetadata.png(bytes, dpi)
                    else -> note("DPI metadata is not supported for WebP and was not written.")
                }
            }
            newOutput(name).writeBytes(bytes)
            if (decoded.bitmap.hasAlpha() && !request.format.alpha) note("Transparency was filled with white.")
        } finally {
            result?.let { if (it !== decoded.bitmap) it.recycle() }
            decoded.bitmap.recycle()
        }
    }

    private fun scaledSize(bitmap: Bitmap, scale: Float) = Dimensions(
        (bitmap.width * scale).roundToInt().coerceAtLeast(1),
        (bitmap.height * scale).roundToInt().coerceAtLeast(1),
    )
}
