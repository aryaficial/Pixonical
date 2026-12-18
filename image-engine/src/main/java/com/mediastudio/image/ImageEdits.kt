package com.mediastudio.image

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import com.mediastudio.core.DeviceProfile
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.coroutines.coroutineContext

data class Orientation(
    /** Clockwise quarter turns, 0..3. */
    val turns: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    /** Fine straightening angle in degrees. */
    val angle: Float = 0f,
)

/** Output format and quality; a null format keeps the source's format where possible. */
data class SaveOptions(val format: ImageFormat?, val quality: Int = 92) {
    fun resolve(mime: String): ImageFormat = format ?: when {
        mime.endsWith("png") || mime.endsWith("gif") || mime.endsWith("bmp") -> ImageFormat.PNG
        mime.endsWith("webp") -> ImageFormat.WEBP
        else -> ImageFormat.JPEG
    }
}

/**
 * Pixel operations. Every function returns a new bitmap or the input itself when nothing changes,
 * and works identically on a preview-sized copy and on the full picture.
 */
object ImageOps {
    fun orient(source: Bitmap, o: Orientation): Bitmap {
        var result = source
        if (o.turns % 4 != 0 || o.flipHorizontal || o.flipVertical) {
            val m = Matrix()
            m.postRotate((o.turns % 4) * 90f)
            m.postScale(if (o.flipHorizontal) -1f else 1f, if (o.flipVertical) -1f else 1f)
            result = Bitmap.createBitmap(result, 0, 0, result.width, result.height, m, true)
        }
        if (o.angle != 0f) {
            val size = CropMath.straightenedSize(result.width, result.height, o.angle)
            val straight = Bitmap.createBitmap(size.width, size.height, Bitmap.Config.ARGB_8888)
            val m = Matrix()
            m.postTranslate(-result.width / 2f, -result.height / 2f)
            m.postRotate(o.angle)
            m.postTranslate(size.width / 2f, size.height / 2f)
            Canvas(straight).drawBitmap(result, m, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            straight.setHasAlpha(result.hasAlpha())
            if (result !== source) result.recycle()
            result = straight
        }
        return result
    }
}

class ImageEditor(private val context: Context, private val device: DeviceProfile) {
    /**
     * Decodes the picture, runs [edit] and saves the result. [edit] must return either its input
     * or a new bitmap.
     */
    suspend fun apply(
        job: JobContext, source: SourceFile, save: SaveOptions, suffix: String,
        edit: suspend (Bitmap) -> Bitmap,
    ): Unit = with(job) {
        progress.stage("Opening picture")
        val decoded = ImageCodec.decode(context, source.uri, device.maxImagePixels())
        val input = decoded.bitmap
        var output: Bitmap? = null
        try {
            if (decoded.downsampled) note("Reduced to ${input.width} × ${input.height} to fit this device's memory.")
            coroutineContext.ensureActive()
            progress.stage("Processing")
            val result = edit(input)
            output = result
            coroutineContext.ensureActive()
            val format = save.resolve(decoded.info.mime)
            progress.stage("Saving ${format.label}")
            if (result.hasAlpha() && !format.alpha) note("Transparency was filled with white.")
            val name = "${Format.baseName(source.name)}$suffix.${format.extension}"
            val file = newOutput(name)
            file.outputStream().buffered().use { ImageCodec.encode(result, format, save.quality, it) }
            note("${result.width} × ${result.height} · ${Format.bytes(file.length())}")
        } finally {
            output?.let { if (it !== input) it.recycle() }
            input.recycle()
        }
    }

    /** Removes metadata, losslessly for JPEG, PNG and WebP. */
    suspend fun removeMetadata(job: JobContext, source: SourceFile): Unit = withContext(Dispatchers.IO) {
        job.progress.stage("Reading file")
        if (source.size > 150L * 1024 * 1024) throw MediaException("This image is too large to process.")
        val data = ByteArrayOutputStream().also { out ->
            SourceFiles.open(context, source.uri).use { it.copyTo(out) }
        }.toByteArray()
        if (MetadataStripper.supports(data)) {
            job.progress.stage("Removing metadata")
            val result = try {
                MetadataStripper.strip(data)
            } catch (e: MetadataStripper.Malformed) {
                throw MediaException("Metadata could not be removed: ${e.message}.", e)
            }
            val extension = source.name.substringAfterLast('.', "jpg").lowercase()
            job.newOutput("${Format.baseName(source.name)}-nometa.$extension").writeBytes(result.bytes)
            job.note(
                if (result.removed.isEmpty()) "No removable metadata was found."
                else "Removed: ${result.removed.joinToString()}."
            )
            job.note("Picture data is unchanged.")
        } else {
            // Other formats are re-encoded, which leaves every piece of metadata behind.
            apply(job, source, SaveOptions(ImageFormat.JPEG, 95), "-nometa") { it }
            job.note("This format was converted to JPEG to remove its metadata.")
        }
    }
}
