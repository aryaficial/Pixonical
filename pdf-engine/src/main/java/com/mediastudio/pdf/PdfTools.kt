package com.mediastudio.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import com.mediastudio.core.DeviceProfile
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PdfOptions(
    val size: PageSize = PageSize.A4,
    val orientation: Orientation = Orientation.AUTO,
    val marginMm: Float = 10f,
    val fit: FitMode = FitMode.FIT,
    /** Longest image side kept; 0 keeps full resolution. */
    val maxSide: Int = 0,
)

class ImagesToPdf(private val context: Context, private val device: DeviceProfile) {
    suspend fun create(job: JobContext, images: List<SourceFile>, options: PdfOptions) {
        if (images.isEmpty()) throw MediaException("Add at least one image.")
        val name = "${Format.baseName(images.first().name)}.pdf"
        val file = job.newOutput(name)
        val passedThrough = write(job, images, options, file)
        if (passedThrough > 0) job.note("$passedThrough JPEG page(s) embedded without re-encoding.")
        job.note("${images.size} page(s), ${Format.bytes(file.length())}.")
    }

    /**
     * Writes one page per picture into [file] and returns how many JPEG pictures were embedded
     * without re-encoding.
     */
    suspend fun write(job: JobContext, images: List<SourceFile>, options: PdfOptions, file: File): Int =
        withContext(Dispatchers.IO) {
            if (images.isEmpty()) throw MediaException("Add at least one image.")
            var passedThrough = 0
            PdfWriter(file.outputStream().buffered(1 shl 18)).use { writer ->
                images.forEachIndexed { index, source ->
                    ensureActive()
                    job.progress.stage("Page ${index + 1} of ${images.size}")
                    job.progress.update(index.toFloat() / images.size)
                    try {
                        if (addOriginalJpeg(writer, source, options)) passedThrough++
                        else addDecoded(writer, source, options, File(job.tempDir, "page.bin"))
                    } catch (e: MediaException) {
                        throw MediaException("${source.name}: ${e.message}", e)
                    }
                }
                writer.finish()
            }
            passedThrough
        }

    /** Copies suitable JPEG bytes straight into the PDF: instant and with no quality loss. */
    private fun addOriginalJpeg(writer: PdfWriter, source: SourceFile, options: PdfOptions): Boolean {
        val header = SourceFiles.open(context, source.uri).use { JpegHeaders.read(it) } ?: return false
        if (options.maxSide > 0 && max(header.width, header.height) > options.maxSide) return false
        // Count the real length: some storage providers report an inaccurate size.
        var length = 0L
        SourceFiles.open(context, source.uri).use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                length += n
            }
        }
        val orientation = SourceFiles.open(context, source.uri).use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        }.let { if (it in 1..8) it else 1 }
        val swap = orientation >= 5
        val placement = PageLayout.place(
            if (swap) header.height else header.width, if (swap) header.width else header.height,
            options.size, options.orientation, options.marginMm, options.fit,
        )
        writer.addJpegPage(
            placement.page, header.width, header.height, header.components, length,
            PageLayout.matrix(placement.image, orientation), placement.clip,
        ) { out -> SourceFiles.open(context, source.uri).use { it.copyTo(out, 1 shl 16) } }
        return true
    }

    private fun addDecoded(writer: PdfWriter, source: SourceFile, options: PdfOptions, scratch: File) {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        SourceFiles.open(context, source.uri).use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0) throw MediaException("Unsupported or corrupted image.")
        val maxPixels = device.maxImagePixels()
        var sample = 1
        while (bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > maxPixels) sample *= 2
        val decode = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        var bitmap = SourceFiles.open(context, source.uri).use { BitmapFactory.decodeStream(it, null, decode) }
            ?: throw MediaException("The image could not be decoded.")
        try {
            val longest = max(bitmap.width, bitmap.height)
            if (options.maxSide in 1 until longest) {
                val scale = options.maxSide.toFloat() / longest
                val scaled = Bitmap.createScaledBitmap(
                    bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1),
                    (bitmap.height * scale).roundToInt().coerceAtLeast(1), true,
                )
                if (scaled !== bitmap) bitmap.recycle()
                bitmap = scaled
            }
            val mime = bounds.outMimeType.orEmpty()
            val orientation = if (mime.contains("hei")) 1 else try {
                SourceFiles.open(context, source.uri).use {
                    ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
                }.let { if (it in 1..8) it else 1 }
            } catch (_: java.io.IOException) {
                1
            }
            val swap = orientation >= 5
            val placement = PageLayout.place(
                if (swap) bitmap.height else bitmap.width, if (swap) bitmap.width else bitmap.height,
                options.size, options.orientation, options.marginMm, options.fit,
            )
            val matrix = PageLayout.matrix(placement.image, orientation)
            if (mime == "image/jpeg") {
                // A JPEG that had to be re-sampled stays a JPEG to keep the file small.
                val encoded = File(scratch.parentFile, "page.jpg")
                encoded.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
                writer.addJpegPage(
                    placement.page, bitmap.width, bitmap.height, 3, encoded.length(), matrix, placement.clip,
                ) { out -> encoded.inputStream().use { it.copyTo(out) } }
                encoded.delete()
            } else {
                val image = bitmap
                writer.addRgbPage(placement.page, image.width, image.height, matrix, placement.clip, scratch) { out ->
                    val pixels = IntArray(image.width)
                    val row = ByteArray(image.width * 3)
                    for (y in 0 until image.height) {
                        image.getPixels(pixels, 0, image.width, 0, y, image.width, 1)
                        for (x in pixels.indices) {
                            val c = pixels[x]
                            val a = c ushr 24
                            // Transparent areas are composited onto white paper.
                            row[x * 3] = ((((c shr 16) and 255) * a + 255 * (255 - a)) / 255).toByte()
                            row[x * 3 + 1] = ((((c shr 8) and 255) * a + 255 * (255 - a)) / 255).toByte()
                            row[x * 3 + 2] = (((c and 255) * a + 255 * (255 - a)) / 255).toByte()
                        }
                        out.write(row)
                    }
                }
            }
        } finally {
            bitmap.recycle()
        }
    }
}

enum class PageFormat(val label: String, val extension: String) {
    PNG("PNG", "png"), JPEG("JPEG", "jpg"), WEBP("WebP", "webp")
}

/**
 * Renders pages one at a time. PdfRenderer allows a single open page, so access is serialised.
 * The document is copied to a private file first because some providers are not seekable.
 */
class PdfDocumentReader private constructor(
    private val file: File,
    private val descriptor: ParcelFileDescriptor,
    private val renderer: PdfRenderer,
) {
    private var closed = false
    val pageCount: Int = renderer.pageCount

    /** Renders at [scale] pixels per point, never exceeding [maxPixels]. */
    suspend fun render(index: Int, scale: Float, maxPixels: Int): Pair<Bitmap, Boolean> = lock.withLock {
        withContext(Dispatchers.Default) {
            if (closed) throw MediaException("The document was closed.")
            renderer.openPage(index).use { page ->
                var s = scale
                var limited = false
                val pixels = page.width * s.toDouble() * page.height * s
                if (pixels > maxPixels) {
                    s *= sqrt(maxPixels / pixels).toFloat()
                    limited = true
                }
                val w = max(1, (page.width * s).roundToInt())
                val h = max(1, (page.height * s).roundToInt())
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                val matrix = Matrix().apply { setScale(w.toFloat() / page.width, h.toFloat() / page.height) }
                page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                bitmap to limited
            }
        }
    }

    suspend fun thumbnail(index: Int, side: Int): Bitmap {
        val (w, h) = lock.withLock {
            if (closed) throw MediaException("The document was closed.")
            renderer.openPage(index).use { it.width to it.height }
        }
        return render(index, side.toFloat() / max(1, max(w, h)), side * side).first
    }

    suspend fun close() = lock.withLock {
        if (!closed) {
            closed = true
            renderer.close()
            descriptor.close()
            file.delete()
        }
    }

    companion object {
        /** The platform PDF library is not safe for concurrent use, so all readers share one lock. */
        private val lock = Mutex()

        suspend fun open(context: Context, uri: Uri, tempDir: File): PdfDocumentReader =
            withContext(Dispatchers.IO) {
                val file = File(tempDir, "source.pdf")
                SourceFiles.copyTo(context, uri, file)
                val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                try {
                    PdfDocumentReader(file, descriptor, PdfRenderer(descriptor))
                } catch (e: SecurityException) {
                    descriptor.close()
                    throw MediaException("This PDF is password protected and cannot be opened.", e)
                } catch (e: Exception) {
                    descriptor.close()
                    throw MediaException("This PDF is corrupted or not supported.", e)
                }
            }
    }
}

class PdfToImages(private val context: Context, private val device: DeviceProfile) {
    suspend fun export(
        job: JobContext, source: SourceFile, pages: List<Int>, dpi: Int, format: PageFormat, quality: Int,
    ) {
        if (pages.isEmpty()) throw MediaException("Select at least one page.")
        job.progress.stage("Opening document")
        val reader = PdfDocumentReader.open(context, source.uri, job.tempDir)
        try {
            val digits = reader.pageCount.toString().length
            var limitedPages = 0
            val maxPixels = min(device.maxImagePixels(), 36_000_000)
            pages.forEachIndexed { i, page ->
                coroutineContext.ensureActive()
                job.progress.stage("Rendering page ${page + 1} (${i + 1} of ${pages.size})")
                job.progress.update(i.toFloat() / pages.size)
                val (bitmap, limited) = reader.render(page, dpi / 72f, maxPixels)
                if (limited) limitedPages++
                try {
                    val number = (page + 1).toString().padStart(digits, '0')
                    val out = job.newOutput("${Format.baseName(source.name)}-p$number.${format.extension}")
                    withContext(Dispatchers.IO) {
                        @Suppress("DEPRECATION")
                        val compress = when (format) {
                            PageFormat.PNG -> Bitmap.CompressFormat.PNG
                            PageFormat.JPEG -> Bitmap.CompressFormat.JPEG
                            PageFormat.WEBP -> if (Build.VERSION.SDK_INT >= 30) {
                                Bitmap.CompressFormat.WEBP_LOSSY
                            } else Bitmap.CompressFormat.WEBP
                        }
                        out.outputStream().buffered().use {
                            if (!bitmap.compress(compress, quality, it)) {
                                throw MediaException("A page could not be encoded.")
                            }
                        }
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            if (limitedPages > 0) job.note("$limitedPages very large page(s) were rendered below $dpi DPI to fit memory.")
        } finally {
            reader.close()
        }
    }
}
