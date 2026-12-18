package com.mediastudio.image.studio

import com.mediastudio.image.Region
import com.mediastudio.image.draw.TextAlignment
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Placement of a layer: its centre in canvas pixels, then rotation, size and mirroring. */
data class Transform(
    val x: Float,
    val y: Float,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val stretchX: Float = 1f,
    val stretchY: Float = 1f,
    val flipX: Boolean = false,
    val flipY: Boolean = false,
) {
    val scaleX get() = scale * stretchX * if (flipX) -1f else 1f
    val scaleY get() = scale * stretchY * if (flipY) -1f else 1f

    /** A point of the layer (relative to its centre) in canvas pixels. */
    fun toCanvas(lx: Float, ly: Float): Pair<Float, Float> {
        val a = Math.toRadians(rotation.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val px = lx * scaleX
        val py = ly * scaleY
        return (x + px * c - py * s) to (y + px * s + py * c)
    }

    /** A canvas point relative to the layer's centre, before its scaling. */
    fun toLocal(cx: Float, cy: Float): Pair<Float, Float> {
        val a = Math.toRadians(rotation.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        val dx = cx - x
        val dy = cy - y
        return ((dx * c + dy * s) / scaleX) to ((-dx * s + dy * c) / scaleY)
    }
}

enum class BrushKind(val label: String) {
    PEN("Pen"), MARKER("Marker"), SOFT("Soft"), HIGHLIGHTER("Highlight"), NEON("Neon"),
    DASHED("Dashed"), DOTTED("Dotted"), SPARKLE("Sparkle"), HEARTS("Hearts"), ERASER("Eraser"),
}

/** One finger stroke. [points] holds x, y pairs in layer coordinates. */
data class Stroke(
    val points: List<Float>,
    val width: Float,
    val color: Int = -1,
    val brush: BrushKind = BrushKind.PEN,
    val opacity: Float = 1f,
    /** Corners stay sharp instead of being smoothed; for shapes. */
    val sharp: Boolean = false,
    /** A closed shape is also filled with its colour. */
    val fill: Boolean = false,
) {
    val count get() = points.size / 2
}

data class TextStyle(
    val font: String = "poppins",
    val size: Float = 96f,
    val color: Int = -1,
    /** When set, the letters fade from [color] to this colour from top to bottom. */
    val color2: Int? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val align: TextAlignment = TextAlignment.CENTER,
    val outlineColor: Int = -16777216,
    /** Outline thickness as a share of the text size; 0 for none. */
    val outline: Float = 0f,
    val shadowColor: Int = -1728053248,
    /** 0 for no shadow. */
    val shadow: Float = 0f,
    val shadowBlur: Float = 0.08f,
    val shadowAngle: Float = 45f,
    val boxColor: Int? = null,
    val letterSpacing: Float = 0f,
    val lineSpacing: Float = 1.15f,
    /** Fills the letters with a gradient; takes the place of [color2] when set. */
    val gradient: com.mediastudio.core.ColorGradient? = null,
)

sealed interface Layer {
    val id: Int
    val visible: Boolean
    val opacity: Float
    val transform: Transform
    val locked: Boolean

    fun update(
        id: Int = this.id,
        visible: Boolean = this.visible,
        opacity: Float = this.opacity,
        transform: Transform = this.transform,
        locked: Boolean = this.locked,
    ): Layer
}

/** The processing applied to a photo, in the order listed. */
data class ImageTreatment(
    val quad: Quad = Quad(),
    val crop: Region = Region.FULL,
    val look: Look = Look(),
    val effects: List<EffectUse> = emptyList(),
    /** Brush distortion made with the Stretch tool, applied after the crop. */
    val warp: WarpField? = null,
) {
    /** Size in pixels of the result for a source of the given size. */
    fun size(width: Int, height: Int): Pair<Int, Int> {
        val (w, h) = if (quad.isFull) width to height else Perspective.outputSize(quad, width, height)
        val r = crop.pixels(w, h)
        return r[2] to r[3]
    }
}

data class ImageLayer(
    override val id: Int,
    val uri: String,
    val sourceWidth: Int,
    val sourceHeight: Int,
    override val transform: Transform,
    val treatment: ImageTreatment = ImageTreatment(),
    override val visible: Boolean = true,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
) : Layer {
    val size get() = treatment.size(sourceWidth, sourceHeight)
    override fun update(id: Int, visible: Boolean, opacity: Float, transform: Transform, locked: Boolean) =
        copy(id = id, visible = visible, opacity = opacity, transform = transform, locked = locked)
}

data class TextLayer(
    override val id: Int,
    val text: String,
    val style: TextStyle,
    override val transform: Transform,
    override val visible: Boolean = true,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
) : Layer {
    override fun update(id: Int, visible: Boolean, opacity: Float, transform: Transform, locked: Boolean) =
        copy(id = id, visible = visible, opacity = opacity, transform = transform, locked = locked)
}

data class StickerLayer(
    override val id: Int,
    val sticker: String,
    override val transform: Transform,
    override val visible: Boolean = true,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
) : Layer {
    override fun update(id: Int, visible: Boolean, opacity: Float, transform: Transform, locked: Boolean) =
        copy(id = id, visible = visible, opacity = opacity, transform = transform, locked = locked)
}

/** Free hand drawing covering the canvas. */
data class DrawLayer(
    override val id: Int,
    val width: Float,
    val height: Float,
    val strokes: List<Stroke>,
    override val transform: Transform,
    override val visible: Boolean = true,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
) : Layer {
    override fun update(id: Int, visible: Boolean, opacity: Float, transform: Transform, locked: Boolean) =
        copy(id = id, visible = visible, opacity = opacity, transform = transform, locked = locked)
}

/** A shape that stays an object: it can be moved, turned, resized and restyled after it is drawn. */
data class ShapeLayer(
    override val id: Int,
    val shape: DrawShape,
    /** Size of the box the shape fills, before the layer's own scaling. */
    val width: Float,
    val height: Float,
    val color: Int,
    val strokeWidth: Float,
    val fill: Boolean,
    override val transform: Transform,
    override val visible: Boolean = true,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
    /** Paints the shape with a gradient instead of [color]. */
    val gradient: com.mediastudio.core.ColorGradient? = null,
) : Layer {
    /** The outline in the layer's own coordinates, centred on the origin. */
    fun stroke() = Stroke(
        ShapeDraw.outline(shape, -width / 2, -height / 2, width / 2, height / 2), strokeWidth, color, BrushKind.PEN,
        sharp = true, fill = fill && shape != DrawShape.LINE && shape != DrawShape.ARROW,
    )

    override fun update(id: Int, visible: Boolean, opacity: Float, transform: Transform, locked: Boolean) =
        copy(id = id, visible = visible, opacity = opacity, transform = transform, locked = locked)
}

enum class ObscureStyle(val label: String) { BLUR("Blur"), PIXELATE("Pixelate") }

/** Blurs or pixelates whatever lies below the painted strokes. */
data class ObscureLayer(
    override val id: Int,
    val width: Float,
    val height: Float,
    val style: ObscureStyle,
    val strength: Float,
    val strokes: List<Stroke>,
    override val transform: Transform,
    override val visible: Boolean = true,
    override val opacity: Float = 1f,
    override val locked: Boolean = false,
) : Layer {
    override fun update(id: Int, visible: Boolean, opacity: Float, transform: Transform, locked: Boolean) =
        copy(id = id, visible = visible, opacity = opacity, transform = transform, locked = locked)
}

/** Canvas background. A null [color] is transparent. */
data class Backdrop(
    val color: Int? = null,
    val color2: Int? = null,
    /** When set it is painted instead of [color] and [color2]. */
    val gradient: com.mediastudio.core.ColorGradient? = null,
)

enum class CanvasShape(val label: String, val width: Int, val height: Int) {
    SQUARE("1:1", 1, 1), PORTRAIT("4:5", 4, 5), STORY("9:16", 9, 16), WIDE("16:9", 16, 9),
    CLASSIC("4:3", 4, 3), TALL("3:4", 3, 4), PHOTO("3:2", 3, 2),
}

/** A layered picture. Layers are listed bottom first. */
data class PhotoDocument(
    val width: Int,
    val height: Int,
    val layers: List<Layer>,
    val backdrop: Backdrop = Backdrop(),
    val nextId: Int = 1,
) {
    fun layer(id: Int?) = layers.firstOrNull { it.id == id }

    fun centre(scale: Float = 1f) = Transform(width / 2f, height / 2f, scale)

    /** Adds the layer built by [make] on top. The new layer's id is `nextId - 1` afterwards. */
    fun add(make: (id: Int) -> Layer) = copy(layers = layers + make(nextId), nextId = nextId + 1)

    fun replace(layer: Layer) = copy(layers = layers.map { if (it.id == layer.id) layer else it })

    fun remove(id: Int) = copy(layers = layers.filterNot { it.id == id })

    fun duplicate(id: Int): PhotoDocument {
        val original = layer(id) ?: return this
        val offset = min(width, height) * 0.04f
        val t = original.transform
        val copy = original.update(id = nextId, transform = t.copy(x = t.x + offset, y = t.y + offset), locked = false)
        val at = layers.indexOf(original)
        return copy(layers = layers.toMutableList().also { it.add(at + 1, copy) }, nextId = nextId + 1)
    }

    /** Moves a layer [by] places towards the top (positive) or bottom. */
    fun reorder(id: Int, by: Int): PhotoDocument {
        val from = layers.indexOfFirst { it.id == id }
        if (from < 0) return this
        val to = (from + by).coerceIn(0, layers.size - 1)
        if (to == from) return this
        return copy(layers = layers.toMutableList().also { it.add(to, it.removeAt(from)) })
    }

    private fun mapTransforms(width: Int, height: Int, change: (Transform) -> Transform) = copy(
        width = width,
        height = height,
        layers = layers.map { it.update(transform = change(it.transform)) },
    )

    /** Keeps only [region] of the canvas. */
    fun crop(region: Region): PhotoDocument {
        val r = region.pixels(width, height)
        return mapTransforms(r[2], r[3]) { it.copy(x = it.x - r[0], y = it.y - r[1]) }
    }

    /** Changes the canvas size around its centre without scaling the layers. */
    fun extend(newWidth: Int, newHeight: Int): PhotoDocument {
        val dx = (newWidth - width) / 2f
        val dy = (newHeight - height) / 2f
        return mapTransforms(newWidth, newHeight) { it.copy(x = it.x + dx, y = it.y + dy) }
    }

    /** A canvas of the given shape which contains the whole current canvas. */
    fun reshape(shape: CanvasShape): PhotoDocument {
        val ratio = shape.width.toFloat() / shape.height
        val w = max(width.toFloat(), height * ratio)
        return extend(w.roundToInt(), (w / ratio).roundToInt())
    }

    fun rotate(clockwise: Boolean): PhotoDocument = mapTransforms(height, width) {
        if (clockwise) it.copy(x = height - it.y, y = it.x, rotation = turn(it.rotation + 90))
        else it.copy(x = it.y, y = width - it.x, rotation = turn(it.rotation - 90))
    }

    fun flip(horizontal: Boolean): PhotoDocument = mapTransforms(width, height) {
        if (horizontal) it.copy(x = width - it.x, rotation = turn(-it.rotation), flipX = !it.flipX)
        else it.copy(y = height - it.y, rotation = turn(-it.rotation), flipY = !it.flipY)
    }

    /** Resizes the whole picture, stretching it when the shape changes. */
    fun resize(newWidth: Int, newHeight: Int): PhotoDocument {
        val sx = newWidth.toFloat() / width
        val sy = newHeight.toFloat() / height
        return mapTransforms(newWidth, newHeight) {
            val quarter = ((it.rotation / 90f).roundToInt())
            val square = abs(it.rotation - quarter * 90f) < 0.5f
            val moved = it.copy(x = it.x * sx, y = it.y * sy)
            val even = sqrt(sx * sy)
            when {
                !square -> moved.copy(scale = moved.scale * even)
                // A layer turned a quarter turn has its axes swapped.
                quarter % 2 != 0 -> stretch(moved, sy, sx)
                else -> stretch(moved, sx, sy)
            }
        }
    }

    private fun stretch(t: Transform, sx: Float, sy: Float): Transform {
        val even = sqrt(sx * sy)
        return t.copy(scale = t.scale * even, stretchX = t.stretchX * sx / even, stretchY = t.stretchY * sy / even)
    }

    /**
     * The topmost visible, unlocked layer under a canvas point. [size] returns a layer's unscaled
     * size. Drawing and blur layers are only picked on their painted strokes.
     */
    fun hit(x: Float, y: Float, slack: Float = 0f, size: (Layer) -> Pair<Float, Float>): Layer? =
        layers.asReversed().firstOrNull { layer ->
            if (!layer.visible || layer.locked) return@firstOrNull false
            val (lx, ly) = layer.transform.toLocal(x, y)
            val extra = slack / max(0.01f, abs(layer.transform.scale))
            when (layer) {
                is DrawLayer -> layer.strokes.any { it.brush != BrushKind.ERASER && it.near(lx, ly, extra) }
                is ObscureLayer -> layer.strokes.any { it.near(lx, ly, extra) }
                else -> {
                    val (w, h) = size(layer)
                    abs(lx) <= w / 2 + extra && abs(ly) <= h / 2 + extra
                }
            }
        }

    companion object {
        fun turn(degrees: Float): Float {
            val d = ((degrees % 360f) + 360f) % 360f
            return if (d > 180f) d - 360f else d
        }

        /** A document the size of its first photo. */
        fun of(uri: String, width: Int, height: Int) = PhotoDocument(
            width, height,
            listOf(ImageLayer(1, uri, width, height, Transform(width / 2f, height / 2f))),
            nextId = 2,
        )

        fun blank(width: Int, height: Int, color: Int?) =
            PhotoDocument(width, height, emptyList(), Backdrop(color))
    }
}

/** Whether a point lies within a stroke. */
fun Stroke.near(x: Float, y: Float, slack: Float = 0f): Boolean {
    val reach = width / 2 + slack
    if (count == 1) return square(x - points[0]) + square(y - points[1]) <= reach * reach
    for (i in 0 until count - 1) {
        val ax = points[i * 2]
        val ay = points[i * 2 + 1]
        val dx = points[i * 2 + 2] - ax
        val dy = points[i * 2 + 3] - ay
        val length = dx * dx + dy * dy
        val t = if (length == 0f) 0f else (((x - ax) * dx + (y - ay) * dy) / length).coerceIn(0f, 1f)
        if (square(x - ax - dx * t) + square(y - ay - dy * t) <= reach * reach) return true
    }
    return false
}

private fun square(v: Float) = v * v

/** Points spaced evenly along a stroke, for stamp and dot brushes. */
fun Stroke.spaced(spacing: Float): List<Pair<Float, Float>> {
    if (count == 0 || spacing <= 0f) return emptyList()
    val out = ArrayList<Pair<Float, Float>>()
    out.add(points[0] to points[1])
    var carried = 0f
    for (i in 0 until count - 1) {
        val ax = points[i * 2]
        val ay = points[i * 2 + 1]
        val dx = points[i * 2 + 2] - ax
        val dy = points[i * 2 + 3] - ay
        val length = sqrt(dx * dx + dy * dy)
        var at = spacing - carried
        while (at <= length && out.size < 4000) {
            out.add((ax + dx * at / length) to (ay + dy * at / length))
            at += spacing
        }
        carried = length - (at - spacing)
    }
    return out
}
