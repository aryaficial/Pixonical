package com.mediastudio.image.studio

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.draw.AndroidPainter
import com.mediastudio.image.draw.Ink
import com.mediastudio.image.draw.Stickers
import com.mediastudio.image.draw.TextAlignment
import com.mediastudio.image.draw.Typefaces
import com.mediastudio.image.draw.VPath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Applies a photo layer's perspective, crop, colour and effects to a bitmap. */
object Treatments {
    fun apply(source: Bitmap, treatment: ImageTreatment): Bitmap {
        if (treatment == ImageTreatment()) return source
        var width = source.width
        var height = source.height
        var pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        if (!treatment.quad.isFull) {
            val (w, h) = Perspective.outputSize(treatment.quad, width, height)
            pixels = Perspective.warp(pixels, width, height, treatment.quad, w, h)
            width = w
            height = h
        }
        val crop = treatment.crop.pixels(width, height)
        if (crop[2] != width || crop[3] != height) {
            val part = IntArray(crop[2] * crop[3])
            for (y in 0 until crop[3]) {
                System.arraycopy(pixels, (crop[1] + y) * width + crop[0], part, y * crop[2], crop[2])
            }
            pixels = part
            width = crop[2]
            height = crop[3]
        }
        treatment.warp?.let { pixels = Liquify.render(pixels, width, height, it) }
        colour(pixels, width, height, treatment.look, treatment.effects)
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also {
            it.setPixels(pixels, 0, width, 0, 0, width, height)
        }
    }

    /** The colour mapping, detail adjustments and effects, in place. */
    fun colour(pixels: IntArray, width: Int, height: Int, look: Look, effects: List<EffectUse>) {
        if (!look.keepsColor) {
            val lut = ColorLut.build(look)
            Parallel.rows(height) { from, to -> lut.apply(pixels, from * width, to * width) }
        }
        effects.forEach { Effects.apply(pixels, width, height, it) }
        Spatial.detail(pixels, width, height, look.sharpness, look.vignette, look.grain)
    }
}

/**
 * Draws a [PhotoDocument]. The editor preview and the saved file go through the same code, so
 * they match.
 */
class PhotoRenderer(private val context: Context) {
    val typefaces = Typefaces(context)
    private val lock = Mutex()

    /** Decoded and processed pictures, least recently used first. */
    private val cache = LinkedHashMap<Any, Bitmap>(16, 0.75f, true)
    private val budget = Runtime.getRuntime().maxMemory() / 3

    private fun remember(key: Any, bitmap: Bitmap) {
        cache[key] = bitmap
        var total = cache.values.sumOf { it.allocationByteCount.toLong() }
        val oldest = cache.entries.iterator()
        // Evicted bitmaps are left to the collector because a frame may still be showing them.
        while (total > budget && cache.size > 1 && oldest.hasNext()) {
            val entry = oldest.next()
            if (entry.value === bitmap) continue
            total -= entry.value.allocationByteCount
            oldest.remove()
        }
    }

    private suspend fun source(uri: String, maxPixels: Int): Bitmap {
        val key = uri to maxPixels
        cache[key]?.let { return it }
        return ImageCodec.decode(context, Uri.parse(uri), maxPixels).bitmap.also { remember(key, it) }
    }

    private suspend fun processed(layer: ImageLayer, maxPixels: Int): Bitmap {
        val decoded = source(layer.uri, maxPixels)
        if (layer.treatment == ImageTreatment()) return decoded
        val key = Triple(layer.uri, layer.treatment, maxPixels)
        cache[key]?.let { return it }
        return Treatments.apply(decoded, layer.treatment).also { remember(key, it) }
    }

    /** Unscaled size of a layer in canvas pixels. */
    fun size(layer: Layer): Pair<Float, Float> = when (layer) {
        is ImageLayer -> layer.size.let { it.first.toFloat() to it.second.toFloat() }
        is TextLayer -> layoutText(layer).let { it.width to it.height }
        is StickerLayer -> Stickers.SIZE to Stickers.SIZE
        is DrawLayer -> layer.width to layer.height
        is ObscureLayer -> layer.width to layer.height
        // Thin shapes such as a line still get a box big enough to grab.
        is ShapeLayer -> max(layer.width, 40f) + layer.strokeWidth to max(layer.height, 40f) + layer.strokeWidth
    }

    /**
     * @param scale output pixels per canvas pixel.
     * @param maxSourcePixels the most pixels any one photo is decoded to.
     * @param skip a layer left out, for example while it is being edited on screen.
     */
    suspend fun render(
        document: PhotoDocument,
        scale: Float,
        maxSourcePixels: Int,
        skip: Int? = null,
    ): Bitmap = withContext(Dispatchers.Default) {
        lock.withLock {
            val width = max(1, (document.width * scale).roundToInt())
            val height = max(1, (document.height * scale).roundToInt())
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            drawBackdrop(canvas, document.backdrop, width, height)
            for (layer in document.layers) {
                ensureActive()
                if (!layer.visible || layer.opacity <= 0f || layer.id == skip) continue
                if (layer is ObscureLayer) {
                    obscure(out, canvas, layer, scale, max(document.width, document.height) * scale / 1000f)
                    continue
                }
                val picture = if (layer is ImageLayer) processed(layer, maxSourcePixels) else null
                canvas.save()
                canvas.scale(scale, scale)
                place(canvas, layer.transform)
                draw(canvas, layer, picture)
                canvas.restore()
            }
            out
        }
    }

    /** One layer's content on a transparent bitmap, [scale] pixels per layer unit. */
    suspend fun sprite(layer: Layer, scale: Float, maxSourcePixels: Int): Bitmap = withContext(Dispatchers.Default) {
        lock.withLock {
            val (w, h) = size(layer)
            val k = min(scale, SPRITE_LIMIT / max(1f, max(w, h)))
            val width = max(1, ceil(w * k).toInt())
            val height = max(1, ceil(h * k).toInt())
            val picture = if (layer is ImageLayer) processed(layer, maxSourcePixels) else null
            val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            canvas.scale(width / w, height / h)
            canvas.translate(w / 2, h / 2)
            draw(canvas, layer.update(opacity = 1f), picture)
            out
        }
    }

    private fun drawBackdrop(canvas: Canvas, backdrop: Backdrop, width: Int, height: Int) {
        backdrop.gradient?.let {
            GradientShaders.fill(canvas, it, RectF(0f, 0f, width.toFloat(), height.toFloat()))
            return
        }
        val color = backdrop.color ?: return
        val second = backdrop.color2
        if (second == null) {
            canvas.drawColor(color)
            return
        }
        val paint = Paint()
        paint.shader = LinearGradient(0f, 0f, width * 0.4f, height.toFloat(), color, second, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
    }

    private fun place(canvas: Canvas, t: Transform) {
        canvas.translate(t.x, t.y)
        canvas.rotate(t.rotation)
        canvas.scale(t.scaleX, t.scaleY)
    }

    private fun draw(canvas: Canvas, layer: Layer, picture: Bitmap?) {
        val alpha = (layer.opacity.coerceIn(0f, 1f) * 255).roundToInt()
        if (layer is ImageLayer) {
            val (w, h) = size(layer)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            paint.alpha = alpha
            canvas.drawBitmap(picture ?: return, null, RectF(-w / 2, -h / 2, w / 2, h / 2), paint)
            return
        }
        val grouped = alpha < 255 || layer is DrawLayer
        if (grouped) canvas.saveLayer(null, Paint().apply { this.alpha = alpha })
        when (layer) {
            is TextLayer -> drawText(canvas, layer)
            is StickerLayer -> {
                val half = Stickers.SIZE / 2
                canvas.translate(-half, -half)
                Stickers.of(layer.sticker)?.let { com.mediastudio.image.draw.StickerCanvas.draw(it, canvas) { id -> typefaces.get(id) } }
            }
            is DrawLayer -> layer.strokes.forEach { BrushPainter.paint(canvas, it) }
            is ShapeLayer -> drawShape(canvas, layer)
            else -> Unit
        }
        if (grouped) canvas.restore()
    }

    /** A shape in its colour, or in its gradient: the outline and fill are drawn as a mask, then the gradient is kept inside it. */
    private fun drawShape(canvas: Canvas, layer: ShapeLayer) {
        val gradient = layer.gradient
        if (gradient == null) {
            BrushPainter.paint(canvas, layer.stroke())
            return
        }
        val reach = layer.strokeWidth + 2f
        val bounds = RectF(-layer.width / 2 - reach, -layer.height / 2 - reach, layer.width / 2 + reach, layer.height / 2 + reach)
        canvas.saveLayer(bounds, null)
        BrushPainter.paint(canvas, layer.stroke().copy(color = -1, opacity = 1f))
        val paint = Paint()
        paint.shader = GradientShaders.create(gradient, bounds)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawRect(bounds, paint)
        canvas.restore()
    }

    private fun obscure(out: Bitmap, canvas: Canvas, layer: ObscureLayer, scale: Float, unit: Float) {
        if (layer.strokes.isEmpty()) return
        var left = Float.MAX_VALUE
        var top = Float.MAX_VALUE
        var right = -Float.MAX_VALUE
        var bottom = -Float.MAX_VALUE
        for (stroke in layer.strokes) {
            val reach = stroke.width * max(abs(layer.transform.scaleX), abs(layer.transform.scaleY)) * scale
            for (i in 0 until stroke.count) {
                val (x, y) = layer.transform.toCanvas(stroke.points[i * 2], stroke.points[i * 2 + 1])
                left = min(left, x * scale - reach)
                top = min(top, y * scale - reach)
                right = max(right, x * scale + reach)
                bottom = max(bottom, y * scale + reach)
            }
        }
        val blur = layer.style == ObscureStyle.BLUR
        val size = max(2, (layer.strength.coerceIn(0.05f, 1f) * (if (blur) 40f else 60f) * unit).roundToInt())
        val margin = if (blur) size * 2 else 0
        var x0 = floor(left).toInt() - margin
        var y0 = floor(top).toInt() - margin
        // Blocks stay fixed to the picture while more strokes are added.
        if (!blur) {
            x0 = Math.floorDiv(x0, size) * size
            y0 = Math.floorDiv(y0, size) * size
        }
        x0 = x0.coerceIn(0, out.width - 1)
        y0 = y0.coerceIn(0, out.height - 1)
        val w = (ceil(right).toInt() + margin + size - x0).coerceAtMost(out.width - x0)
        val h = (ceil(bottom).toInt() + margin + size - y0).coerceAtMost(out.height - y0)
        if (w < 1 || h < 1) return
        val pixels = IntArray(w * h)
        out.getPixels(pixels, 0, w, x0, y0, w, h)
        if (blur) Spatial.blur(pixels, w, h, size) else Effects.pixelate(pixels, w, h, size)
        val patch = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        patch.setPixels(pixels, 0, w, 0, 0, w, h)

        val bounds = RectF(x0.toFloat(), y0.toFloat(), (x0 + w).toFloat(), (y0 + h).toFloat())
        canvas.saveLayer(bounds, Paint().apply { alpha = (layer.opacity * 255).roundToInt() })
        canvas.save()
        canvas.scale(scale, scale)
        place(canvas, layer.transform)
        // First the painted shape as a mask, then the processed pixels kept only inside it.
        layer.strokes.forEach { BrushPainter.paint(canvas, it.copy(color = -1, opacity = 1f)) }
        canvas.restore()
        val keep = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN) }
        canvas.drawBitmap(patch, x0.toFloat(), y0.toFloat(), keep)
        canvas.restore()
        patch.recycle()
    }

    private class TextLayout(
        val paint: Paint, val lines: List<String>, val widths: List<Float>,
        val width: Float, val height: Float, val pad: Float, val lineHeight: Float,
    )

    private fun layoutText(layer: TextLayer): TextLayout {
        val style = layer.style
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG)
        paint.typeface = typefaces.get(style.font, style.bold, style.italic)
        paint.textSize = style.size
        paint.letterSpacing = style.letterSpacing
        val lines = layer.text.ifEmpty { " " }.split('\n')
        val widths = lines.map { paint.measureText(it) }
        // Room for outlines, shadows and slanted letters.
        val pad = style.size * (0.28f + style.outline + style.shadow * 0.25f)
        val lineHeight = style.size * style.lineSpacing
        return TextLayout(
            paint, lines, widths, (widths.maxOrNull() ?: 0f) + pad * 2,
            lines.size * lineHeight + pad * 2, pad, lineHeight,
        )
    }

    private fun drawText(canvas: Canvas, layer: TextLayer) {
        val style = layer.style
        val layout = layoutText(layer)
        val paint = layout.paint
        val left = -layout.width / 2
        val top = -layout.height / 2
        style.boxColor?.let {
            val inset = layout.pad * 0.2f
            val radius = style.size * 0.22f
            paint.color = it
            canvas.drawRoundRect(
                RectF(left + inset, top + inset, -left - inset, -top - inset), radius, radius, paint,
            )
        }
        val metrics = paint.fontMetrics
        fun each(draw: (String, Float, Float) -> Unit) {
            layout.lines.forEachIndexed { i, line ->
                val x = when (style.align) {
                    TextAlignment.LEFT -> left + layout.pad
                    TextAlignment.CENTER -> -layout.widths[i] / 2
                    TextAlignment.RIGHT -> -left - layout.pad - layout.widths[i]
                }
                val centre = top + layout.pad + layout.lineHeight * (i + 0.5f)
                draw(line, x, centre - (metrics.ascent + metrics.descent) / 2)
            }
        }
        val outlineWidth = style.size * style.outline * 2
        if (style.shadow > 0f) {
            val angle = Math.toRadians(style.shadowAngle.toDouble())
            val distance = style.size * style.shadow * 0.22f
            paint.setShadowLayer(
                max(0.5f, style.size * style.shadowBlur),
                (cos(angle) * distance).toFloat(), (sin(angle) * distance).toFloat(), style.shadowColor,
            )
            paint.color = if (outlineWidth > 0f) style.outlineColor else style.color
            paint.style = if (outlineWidth > 0f) Paint.Style.FILL_AND_STROKE else Paint.Style.FILL
            paint.strokeWidth = outlineWidth
            paint.strokeJoin = Paint.Join.ROUND
            each { line, x, y -> canvas.drawText(line, x, y, paint) }
            paint.clearShadowLayer()
        }
        if (outlineWidth > 0f) {
            paint.color = style.outlineColor
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = outlineWidth
            paint.strokeJoin = Paint.Join.ROUND
            each { line, x, y -> canvas.drawText(line, x, y, paint) }
        }
        paint.style = Paint.Style.FILL
        paint.color = style.color
        val gradient = style.gradient
        if (gradient != null) {
            paint.shader = GradientShaders.create(gradient, left + layout.pad, top + layout.pad, -left - layout.pad, -top - layout.pad)
        } else style.color2?.let {
            paint.shader = LinearGradient(
                0f, top + layout.pad, 0f, -top - layout.pad, style.color, it, Shader.TileMode.CLAMP,
            )
        }
        each { line, x, y -> canvas.drawText(line, x, y, paint) }
        paint.shader = null
    }

    suspend fun release() = lock.withLock { cache.clear() }

    private companion object {
        const val SPRITE_LIMIT = 2048f
    }
}

/** Paints brush strokes. */
object BrushPainter {
    fun paint(canvas: Canvas, stroke: Stroke) {
        if (stroke.count == 0) return
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeJoin = Paint.Join.ROUND
        paint.strokeWidth = stroke.width
        paint.color = stroke.color
        val alpha = ((stroke.color ushr 24) * stroke.opacity.coerceIn(0f, 1f)).roundToInt()
        paint.alpha = alpha
        val width = stroke.width
        if (stroke.fill && stroke.count > 2 && stroke.brush != BrushKind.ERASER) fillShape(canvas, stroke, alpha)
        when (stroke.brush) {
            BrushKind.PEN -> line(canvas, stroke, paint)
            BrushKind.ERASER -> {
                paint.alpha = 255
                paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
                line(canvas, stroke, paint)
            }
            BrushKind.MARKER -> {
                paint.alpha = alpha * 85 / 100
                paint.strokeCap = Paint.Cap.SQUARE
                line(canvas, stroke, paint)
            }
            BrushKind.SOFT -> {
                paint.strokeWidth = width * 0.65f
                paint.maskFilter = BlurMaskFilter(max(0.5f, width * 0.3f), BlurMaskFilter.Blur.NORMAL)
                line(canvas, stroke, paint)
            }
            BrushKind.HIGHLIGHTER -> {
                paint.alpha = alpha * 40 / 100
                paint.strokeCap = Paint.Cap.SQUARE
                line(canvas, stroke, paint)
            }
            BrushKind.NEON -> {
                paint.maskFilter = BlurMaskFilter(max(0.5f, width * 0.6f), BlurMaskFilter.Blur.NORMAL)
                line(canvas, stroke, paint)
                line(canvas, stroke, paint)
                paint.maskFilter = null
                paint.color = -1
                paint.alpha = alpha
                paint.strokeWidth = width * 0.34f
                line(canvas, stroke, paint)
            }
            BrushKind.DASHED -> {
                paint.pathEffect = DashPathEffect(floatArrayOf(width * 1.6f, width * 1.9f), 0f)
                line(canvas, stroke, paint)
            }
            BrushKind.DOTTED -> {
                paint.style = Paint.Style.FILL
                stroke.spaced(width * 1.8f).forEach { (x, y) -> canvas.drawCircle(x, y, width / 2, paint) }
            }
            BrushKind.SPARKLE, BrushKind.HEARTS -> {
                val painter = AndroidPainter(canvas, { android.graphics.Typeface.DEFAULT })
                val color = (stroke.color and 0xFFFFFF) or (alpha shl 24)
                stroke.spaced(width * 1.5f).forEachIndexed { i, (x, y) ->
                    val size = width * (0.7f + noise(i, 3) * 0.75f)
                    val dx = (noise(i, 1) - 0.5f) * width
                    val dy = (noise(i, 2) - 0.5f) * width
                    val shape = if (stroke.brush == BrushKind.SPARKLE) VPath().sparkle(x + dx, y + dy, size * 0.8f, 0.18f)
                    else VPath().heart(x + dx, y + dy, size)
                    painter.fill(shape, Ink.Solid(color))
                }
            }
        }
    }

    /** The inside of a closed shape, in the stroke's colour. */
    private fun fillShape(canvas: Canvas, stroke: Stroke, alpha: Int) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.style = Paint.Style.FILL
        paint.color = stroke.color
        paint.alpha = alpha
        val p = stroke.points
        val path = Path()
        path.moveTo(p[0], p[1])
        for (i in 1 until stroke.count) path.lineTo(p[i * 2], p[i * 2 + 1])
        path.close()
        canvas.drawPath(path, paint)
    }

    private fun line(canvas: Canvas, stroke: Stroke, paint: Paint) {
        val p = stroke.points
        if (stroke.count == 1) {
            val style = paint.style
            paint.style = Paint.Style.FILL
            canvas.drawCircle(p[0], p[1], paint.strokeWidth / 2, paint)
            paint.style = style
            return
        }
        val path = Path()
        path.moveTo(p[0], p[1])
        if (stroke.sharp) {
            for (i in 1 until stroke.count) path.lineTo(p[i * 2], p[i * 2 + 1])
            canvas.drawPath(path, paint)
            return
        }
        // Curves through the midpoints smooth out the finger's jitter.
        for (i in 1 until stroke.count - 1) {
            val x = p[i * 2]
            val y = p[i * 2 + 1]
            path.quadTo(x, y, (x + p[i * 2 + 2]) / 2, (y + p[i * 2 + 3]) / 2)
        }
        path.lineTo(p[p.size - 2], p[p.size - 1])
        canvas.drawPath(path, paint)
    }
}
