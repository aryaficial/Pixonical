package com.mediastudio.image.draw

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import kotlin.math.max

/** [Painter] on an Android canvas. */
class AndroidPainter(
    private val canvas: Canvas,
    private val typeface: (String) -> Typeface,
    private val artwork: Bitmap? = null,
) : Painter {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val path = Path()

    private fun load(source: VPath): Path {
        path.reset()
        path.fillType = if (source.evenOdd) Path.FillType.EVEN_ODD else Path.FillType.WINDING
        for (op in source.ops) {
            val v = op.v
            when (op.kind) {
                VPath.MOVE -> path.moveTo(v[0], v[1])
                VPath.LINE -> path.lineTo(v[0], v[1])
                VPath.QUAD -> path.quadTo(v[0], v[1], v[2], v[3])
                VPath.CUBIC -> path.cubicTo(v[0], v[1], v[2], v[3], v[4], v[5])
                else -> path.close()
            }
        }
        return path
    }

    private fun apply(ink: Ink) {
        when (ink) {
            is Ink.Solid -> {
                paint.shader = null
                paint.color = ink.color
            }
            is Ink.Linear -> {
                paint.color = -0x1000000
                paint.shader = LinearGradient(
                    ink.x0, ink.y0, ink.x1, ink.y1, ink.colors, null, Shader.TileMode.CLAMP,
                )
            }
            is Ink.Radial -> {
                paint.color = -0x1000000
                paint.shader = RadialGradient(
                    ink.cx, ink.cy, max(ink.radius, 0.1f), ink.colors, null, Shader.TileMode.CLAMP,
                )
            }
        }
    }

    override fun fill(path: VPath, ink: Ink) {
        apply(ink)
        paint.style = Paint.Style.FILL
        canvas.drawPath(load(path), paint)
    }

    override fun stroke(path: VPath, ink: Ink, width: Float) {
        apply(ink)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = width
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        canvas.drawPath(load(path), paint)
    }

    override fun text(
        text: String, x: Float, y: Float, size: Float, ink: Ink, font: String,
        align: TextAlignment, outline: Ink?, outlineWidth: Float,
    ) {
        paint.typeface = typeface(font)
        paint.textSize = size
        paint.textAlign = when (align) {
            TextAlignment.LEFT -> Paint.Align.LEFT
            TextAlignment.CENTER -> Paint.Align.CENTER
            TextAlignment.RIGHT -> Paint.Align.RIGHT
        }
        if (outline != null && outlineWidth > 0f) {
            apply(outline)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = outlineWidth
            paint.strokeJoin = Paint.Join.ROUND
            canvas.drawText(text, x, y, paint)
        }
        apply(ink)
        paint.style = Paint.Style.FILL
        canvas.drawText(text, x, y, paint)
    }

    override fun picture(x: Float, y: Float, width: Float, height: Float) {
        val source = artwork ?: return
        val scale = max(width / source.width, height / source.height)
        val w = source.width * scale
        val h = source.height * scale
        val left = x + (width - w) / 2
        val top = y + (height - h) / 2
        paint.shader = null
        paint.color = -0x1000000
        canvas.save()
        canvas.clipRect(x, y, x + width, y + height)
        canvas.drawBitmap(source, null, RectF(left, top, left + w, top + h), paint)
        canvas.restore()
    }

    override fun save() {
        canvas.save()
    }

    override fun restore() = canvas.restore()
    override fun translate(x: Float, y: Float) = canvas.translate(x, y)
    override fun rotate(degrees: Float) = canvas.rotate(degrees)
    override fun scale(x: Float, y: Float) = canvas.scale(x, y)

    override fun clip(path: VPath) {
        canvas.clipPath(load(path))
    }
}
