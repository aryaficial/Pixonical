package com.mediastudio.video.visual

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.draw.AndroidPainter
import com.mediastudio.image.draw.Typefaces
import com.mediastudio.image.studio.Spatial
import java.io.Closeable
import kotlin.math.max
import kotlin.math.roundToInt

/** The chosen picture, decoded once for both the preview and the export. */
class VisualArtwork(val uri: String, val bitmap: Bitmap)

/**
 * Draws visualiser frames on an Android canvas. One instance serves one thread at a time; call
 * [close] to free the prepared background.
 */
class VisualRenderer(context: Context) : Closeable {
    private val appContext = context.applicationContext
    private val typefaces = Typefaces(appContext)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var backdrop: Bitmap? = null
    private var backdropKey = ""

    suspend fun artwork(uri: String): VisualArtwork =
        VisualArtwork(uri, ImageCodec.decode(appContext, Uri.parse(uri), 2_000_000).bitmap)

    /** The picture cropped to the frame, softened and darkened. */
    private fun prepare(artwork: VisualArtwork, config: VisualConfig, width: Int, height: Int): Bitmap {
        val key = "${artwork.uri}|${config.imageBlur}|${config.imageDim}|$width|$height"
        backdrop?.let { if (key == backdropKey) return it }
        backdrop?.recycle()
        // Blurring a small copy is much faster and looks the same once enlarged.
        val shrink = 1f + config.imageBlur * 5f
        val w = max(2, (width / shrink).roundToInt())
        val h = max(2, (height / shrink).roundToInt())
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val source = artwork.bitmap
        val scale = max(w.toFloat() / source.width, h.toFloat() / source.height)
        val cropW = (w / scale).roundToInt().coerceIn(1, source.width)
        val cropH = (h / scale).roundToInt().coerceIn(1, source.height)
        val left = (source.width - cropW) / 2
        val top = (source.height - cropH) / 2
        val canvas = Canvas(small)
        canvas.drawColor(Color.BLACK)
        canvas.drawBitmap(source, Rect(left, top, left + cropW, top + cropH), Rect(0, 0, w, h), paint)
        val radius = (config.imageBlur * max(w, h) * 0.02f).roundToInt()
        if (radius > 0) {
            val pixels = IntArray(w * h)
            small.getPixels(pixels, 0, w, 0, 0, w, h)
            Spatial.blur(pixels, w, h, radius)
            small.setPixels(pixels, 0, w, 0, 0, w, h)
        }
        val dim = (config.imageDim.coerceIn(0f, 1f) * 255).roundToInt()
        canvas.drawColor(Color.argb(dim, 0, 0, 0))
        backdrop = small
        backdropKey = key
        return small
    }

    fun draw(
        canvas: Canvas, width: Int, height: Int, config: VisualConfig, artwork: VisualArtwork?,
        sound: SoundFrame, time: Float, progress: Float,
    ) {
        val art = artwork?.takeIf { it.uri == config.image }
        if (art != null) {
            val ready = prepare(art, config, width, height)
            canvas.drawBitmap(ready, null, Rect(0, 0, width, height), paint)
        }
        val painter = AndroidPainter(canvas, { typefaces.get(it) }, art?.bitmap)
        // Without its picture a configuration falls back to the colour background.
        val shown = if (art == null) config.copy(image = null) else config
        Visuals.draw(painter, shown, sound, time, progress, width.toFloat(), height.toFloat(), art == null)
    }

    override fun close() {
        backdrop?.recycle()
        backdrop = null
        backdropKey = ""
    }
}
