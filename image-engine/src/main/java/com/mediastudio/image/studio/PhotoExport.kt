package com.mediastudio.image.studio

import android.graphics.Bitmap
import com.mediastudio.core.DeviceProfile
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.TargetSizeSearch
import kotlinx.coroutines.ensureActive
import java.io.File
import java.io.OutputStream
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class PhotoExportSettings(
    val format: ImageFormat = ImageFormat.JPEG,
    val quality: Int = 94,
    /** Longest side in pixels, or null for the canvas size. */
    val longEdge: Int? = null,
    val targetBytes: Long? = null,
) {
    fun scale(document: PhotoDocument, maxPixels: Int): Float {
        val wanted = longEdge?.let { it.toFloat() / max(document.width, document.height) } ?: 1f
        val limit = sqrt(maxPixels.toDouble() / (document.width.toDouble() * document.height)).toFloat()
        return min(wanted, limit)
    }
}

private class ByteCounter : OutputStream() {
    var count = 0L
    override fun write(b: Int) {
        count++
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        count += len
    }
}

/**
 * Saves a document as a new picture. The file is encoded from pixels alone, so it carries no
 * camera, location or other metadata from the photos used.
 */
class PhotoExporter(private val renderer: PhotoRenderer, private val device: DeviceProfile) {
    suspend fun export(job: JobContext, document: PhotoDocument, settings: PhotoExportSettings, name: String): Unit =
        with(job) {
            progress.stage("Rendering picture")
            val maxPixels = device.maxImagePixels()
            val scale = settings.scale(document, maxPixels)
            val asked = settings.longEdge?.let { it.toFloat() / max(document.width, document.height) } ?: 1f
            if (scale < asked - 0.001f) note("The size was reduced to fit this device's memory.")
            renderer.release()
            val picture = renderer.render(document, scale, maxPixels)
            try {
                coroutineContext.ensureActive()
                val format = settings.format
                progress.stage("Saving ${format.label}")
                if (!format.alpha && document.backdrop.color == null) note("Empty areas are white in ${format.label}.")
                val file: File = newOutput("$name.${format.extension}")
                val target = settings.targetBytes
                if (target == null) {
                    file.outputStream().buffered().use { ImageCodec.encode(picture, format, settings.quality, it) }
                    note("${picture.width} × ${picture.height} · ${Format.bytes(file.length())}")
                } else {
                    var scaled = picture
                    fun at(s: Float): Bitmap {
                        val w = max(1, (picture.width * s).roundToInt())
                        val h = max(1, (picture.height * s).roundToInt())
                        if (scaled.width != w || scaled.height != h) {
                            if (scaled !== picture) scaled.recycle()
                            scaled = if (s >= 1f) picture else Bitmap.createScaledBitmap(picture, w, h, true)
                        }
                        return scaled
                    }
                    val active = coroutineContext
                    val best = TargetSizeSearch.search(target, format.lossy) { q, s ->
                        active.ensureActive()
                        ByteCounter().also { ImageCodec.encode(at(s), format, q, it) }.count
                    }
                    val chosen = at(best.scale)
                    file.outputStream().buffered().use { ImageCodec.encode(chosen, format, best.quality, it) }
                    note("${chosen.width} × ${chosen.height} · ${Format.bytes(file.length())}")
                    if (!best.met) note("The target size could not be reached. This is the closest result.")
                    if (chosen !== picture) chosen.recycle()
                }
            } finally {
                picture.recycle()
                renderer.release()
            }
        }
}
