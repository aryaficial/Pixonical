package com.mediastudio.image.collage

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Outlines of picture cells. */
object CellShapes {
    private const val SIDE = 0.07f
    private const val CAPTION = 0.2f

    /** The part of a cell that shows the picture; a polaroid keeps a white margin around it. */
    fun photoRect(shape: CellShape, r: RectF): RectF {
        if (shape != CellShape.POLAROID) return RectF(r)
        val side = r.width() * SIDE
        return RectF(r.left + side, r.top + side, r.right - side, r.bottom - r.width() * CAPTION)
    }

    /** The outline of the whole cell. [radius] rounds the corners of plain and polaroid cells. */
    fun path(shape: CellShape, r: RectF, radius: Float): Path {
        val p = Path()
        val cx = r.centerX()
        val cy = r.centerY()
        val side = min(r.width(), r.height())
        when (shape) {
            CellShape.RECT -> p.addRoundRect(r, radius, radius, Path.Direction.CW)
            CellShape.POLAROID -> p.addRoundRect(r, min(radius, r.width() * 0.04f), min(radius, r.width() * 0.04f), Path.Direction.CW)
            CellShape.CIRCLE -> p.addCircle(cx, cy, side / 2, Path.Direction.CW)
            CellShape.DIAMOND -> {
                p.moveTo(cx, r.top); p.lineTo(r.right, cy); p.lineTo(cx, r.bottom); p.lineTo(r.left, cy); p.close()
            }
            CellShape.HEXAGON -> {
                val rad = side / 2
                for (i in 0 until 6) {
                    val a = (PI / 3 * i - PI / 2).toFloat()
                    val x = cx + rad * cos(a)
                    val y = cy + rad * sin(a)
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            CellShape.STAR -> {
                val outer = side / 2
                val inner = outer * 0.45f
                for (i in 0 until 10) {
                    val a = (PI / 5 * i - PI / 2).toFloat()
                    val rad = if (i % 2 == 0) outer else inner
                    val x = cx + rad * cos(a)
                    val y = cy + rad * sin(a)
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close()
            }
            CellShape.ARCH -> {
                val w = r.width()
                p.moveTo(r.left, r.bottom)
                p.lineTo(r.left, r.top + w / 2)
                p.arcTo(RectF(r.left, r.top, r.right, r.top + w), 180f, 180f, false)
                p.lineTo(r.right, r.bottom)
                p.close()
            }
            CellShape.HEART -> {
                val x0 = cx - side / 2
                val y0 = cy - side / 2
                fun px(u: Float) = x0 + u * side
                fun py(v: Float) = y0 + v * side
                p.moveTo(px(0.5f), py(0.95f))
                p.cubicTo(px(0.1f), py(0.65f), px(0f), py(0.42f), px(0f), py(0.28f))
                p.cubicTo(px(0f), py(0.1f), px(0.14f), py(0f), px(0.27f), py(0f))
                p.cubicTo(px(0.38f), py(0f), px(0.46f), py(0.06f), px(0.5f), py(0.16f))
                p.cubicTo(px(0.54f), py(0.06f), px(0.62f), py(0f), px(0.73f), py(0f))
                p.cubicTo(px(0.86f), py(0f), px(1f), py(0.1f), px(1f), py(0.28f))
                p.cubicTo(px(1f), py(0.42f), px(0.9f), py(0.65f), px(0.5f), py(0.95f))
                p.close()
            }
        }
        return p
    }
}

/** Draws a collage into a bitmap. The screen preview uses the same drawing, so what is seen is what is saved. */
object CollageRenderer {
    private const val EMPTY = 0xFFE4E4E7.toInt()

    /**
     * Draws the background and every cell on [canvas]. [bitmap] gives the picture of a cell (or null while it is
     * empty); [release] is called when a picture has been drawn.
     */
    fun paint(
        canvas: Canvas,
        width: Int,
        height: Int,
        style: CollageStyle,
        cells: List<CellRect>,
        views: List<CellView>,
        bitmap: (index: Int, cell: CellRect, view: CellView) -> Bitmap?,
        release: (Bitmap) -> Unit = {},
        tilted: Boolean = false,
    ) {
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        val bottom = style.background.bottom
        if (bottom != null) {
            fill.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), style.background.top, bottom, Shader.TileMode.CLAMP)
        } else fill.color = style.background.top
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), fill)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        val side = min(width, height).toFloat()
        cells.forEachIndexed { i, cell ->
            val rect = RectF(cell.left, cell.top, cell.right, cell.bottom)
            val radius = CollageGeometry.radius(style, cell)
            val outer = CellShapes.path(cell.shape, rect, radius)
            val save = canvas.save()
            if (cell.rotation != 0f) canvas.rotate(cell.rotation, rect.centerX(), rect.centerY())
            val raised = style.shadow && (cell.shape == CellShape.POLAROID || cell.rotation != 0f || tilted)
            if (raised) {
                // A soft shadow made of a few widening, fading copies of the outline.
                for (k in 3 downTo 1) {
                    shadowPaint.color = (0x16 shl 24)
                    val grow = side * 0.004f * k
                    canvas.save()
                    canvas.translate(0f, side * 0.006f * k)
                    val m = android.graphics.Matrix()
                    m.setScale(1f + grow / rect.width() * 2, 1f + grow / rect.height() * 2, rect.centerX(), rect.centerY())
                    val grown = Path(outer)
                    grown.transform(m)
                    canvas.drawPath(grown, shadowPaint)
                    canvas.restore()
                }
            }
            if (cell.shape == CellShape.POLAROID) {
                shadowPaint.color = 0xFFFDFCF8.toInt()
                canvas.drawPath(outer, shadowPaint)
            }
            val photo = CellShapes.photoRect(cell.shape, rect)
            val clip = if (cell.shape == CellShape.POLAROID) Path().apply { addRect(photo, Path.Direction.CW) } else outer
            canvas.save()
            canvas.clipPath(clip)
            val view = views.getOrElse(i) { CellView() }
            val picture = bitmap(i, cell, view)
            if (picture == null) {
                canvas.drawColor(EMPTY)
            } else {
                val c = CollageGeometry.crop(picture.width, picture.height, photo.width(), photo.height(), view)
                val src = android.graphics.Rect(c[0].toInt(), c[1].toInt(), c[2].toInt().coerceAtLeast(c[0].toInt() + 1), c[3].toInt().coerceAtLeast(c[1].toInt() + 1))
                canvas.drawBitmap(picture, src, photo, paint)
                release(picture)
            }
            canvas.restore()
            canvas.restoreToCount(save)
        }
    }

    /**
     * Renders a collage. [items] switches to freestyle: the pictures are placed by [FreeLayout] instead of by the
     * template. [load] is told how large the cell is.
     */
    fun render(
        template: Template,
        style: CollageStyle,
        views: List<CellView>,
        width: Int,
        height: Int,
        load: (index: Int, cell: CellRect, view: CellView) -> Bitmap?,
        release: (Bitmap) -> Unit = {},
        items: List<FreeItem>? = null,
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val cells = if (items != null) {
            items.map { FreeLayout.frame(it, width, height).let { c -> if (style.shape != null) c.copy(shape = style.shape) else c } }
        } else CollageGeometry.cells(template, style, width, height)
        paint(Canvas(out), width, height, style, cells, views, load, release, tilted = items != null)
        return out
    }
}
