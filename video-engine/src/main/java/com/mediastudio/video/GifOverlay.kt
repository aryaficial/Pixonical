package com.mediastudio.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface

/** Text or emoji sticker placed on a GIF; positions and size are fractions of the picture. */
data class GifLabel(
    val text: String,
    /** Centre of the label, 0..1 across the picture. */
    val x: Float,
    val y: Float,
    /** Text height as a fraction of the picture height. */
    val size: Float,
    val color: Int = Color.WHITE,
    val outline: Boolean = true,
)

/** Draws labels once and composites them over every frame. */
class GifOverlay(private val width: Int, private val height: Int, labels: List<GifLabel>) {
    private val layer: IntArray? = if (labels.isEmpty() || labels.all { it.text.isBlank() }) null else render(labels)
    val isEmpty: Boolean get() = layer == null

    private fun render(labels: List<GifLabel>): IntArray {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
        val stroke = Paint(fill).apply { style = Paint.Style.STROKE; color = Color.BLACK }
        for (label in labels) {
            if (label.text.isBlank()) continue
            val size = (label.size * height).coerceIn(8f, height.toFloat())
            fill.textSize = size
            fill.color = label.color
            stroke.textSize = size
            stroke.strokeWidth = size / 8f
            val baseline = label.y * height - (fill.ascent() + fill.descent()) / 2f
            val x = label.x * width
            if (label.outline) canvas.drawText(label.text, x, baseline, stroke)
            canvas.drawText(label.text, x, baseline, fill)
        }
        val out = IntArray(width * height)
        bitmap.getPixels(out, 0, width, 0, 0, width, height)
        bitmap.recycle()
        return out
    }

    /** Blends the labels onto [pixels] (non-premultiplied ARGB) in place. */
    fun apply(pixels: IntArray) {
        val top = layer ?: return
        GifBlend.over(pixels, top)
    }
}
