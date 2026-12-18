package com.mediastudio.image.studio

import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import com.mediastudio.core.ColorGradient
import com.mediastudio.core.GradientType

/** Turns a [ColorGradient] into a shader that fills a rectangle, so every renderer paints gradients the same way. */
object GradientShaders {
    fun create(g: ColorGradient, left: Float, top: Float, right: Float, bottom: Float): Shader {
        val w = right - left
        val h = bottom - top
        val cx = (left + right) / 2
        val cy = (top + bottom) / 2
        val s = g.resolved()
        return when (g.type) {
            GradientType.LINEAR, GradientType.MIRRORED -> {
                val a = g.axis(w, h)
                val tile = if (g.type == GradientType.MIRRORED) Shader.TileMode.MIRROR else Shader.TileMode.CLAMP
                LinearGradient(cx + a.x0, cy + a.y0, cx + a.x1, cy + a.y1, s.colors, s.positions, tile)
            }
            GradientType.RADIAL -> RadialGradient(cx, cy, g.radius(w, h), s.colors, s.positions, Shader.TileMode.CLAMP)
            GradientType.ANGULAR -> SweepGradient(cx, cy, s.colors, s.positions).also {
                it.setLocalMatrix(Matrix().apply { setRotate(g.angle, cx, cy) })
            }
        }
    }

    fun create(g: ColorGradient, rect: RectF) = create(g, rect.left, rect.top, rect.right, rect.bottom)

    /** Paints [rect] with the gradient. */
    fun fill(canvas: Canvas, g: ColorGradient, rect: RectF) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = create(g, rect)
        canvas.drawRect(rect, paint)
    }
}
