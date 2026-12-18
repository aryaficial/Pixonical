package com.mediastudio.image.collage

import kotlin.math.max
import kotlin.math.min

/** The outline of a picture cell. */
enum class CellShape(val label: String) {
    RECT("Rounded"), CIRCLE("Circle"), HEART("Heart"), STAR("Star"), HEXAGON("Hexagon"),
    DIAMOND("Diamond"), ARCH("Arch"), POLAROID("Polaroid");

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name }
    }
}

/** A cell of a template, as fractions of the collage area: left, top, width, height. */
data class Slot(
    val x: Float, val y: Float, val w: Float, val h: Float,
    val shape: CellShape = CellShape.RECT,
    /** Degrees; tilted cells may overlap their neighbours. */
    val rotation: Float = 0f,
)

/** A cell in pixels. */
data class CellRect(
    val left: Float, val top: Float, val right: Float, val bottom: Float,
    val shape: CellShape = CellShape.RECT, val rotation: Float = 0f,
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
}

/** How the cells are arranged. Slots cover the whole area with no gaps; spacing is added by [CollageGeometry]. */
class Template(val id: String, val name: String, val slots: List<Slot>, val group: String = "Grid") {
    val count: Int get() = slots.size
}

/** The shape of the finished picture. */
enum class CollageAspect(val label: String, val ratio: Float) {
    SQUARE("1:1", 1f),
    PORTRAIT("4:5", 4f / 5f),
    STORY("9:16", 9f / 16f),
    TALL("3:4", 3f / 4f),
    WIDE("16:9", 16f / 9f),
    LANDSCAPE("4:3", 4f / 3f),
    A4("A4", 210f / 297f),
    TWO_THREE("2:3", 2f / 3f),
    THREE_TWO("3:2", 3f / 2f),
    CINEMA("21:9", 21f / 9f),
}

/** Colour or two-colour gradient behind the pictures (ARGB ints; [bottom] null for one flat colour). */
data class CollageBackground(val top: Int, val bottom: Int? = null)

/** What the person can change about the look; sizes are fractions of the shorter side of the collage. */
data class CollageStyle(
    val aspect: CollageAspect = CollageAspect.SQUARE,
    /** Space between pictures. */
    val gap: Float = 0.012f,
    /** Space between the pictures and the edge, in addition to half a gap. */
    val margin: Float = 0.012f,
    /** 0 square corners, 1 fully round (as much as the cell allows). */
    val corner: Float = 0.12f,
    val background: CollageBackground = CollageBackground(0xFFFFFFFF.toInt()),
    /** Draws every picture in this outline instead of the one the layout chose. */
    val shape: CellShape? = null,
    /** A soft shadow under tilted or free pictures. */
    val shadow: Boolean = true,
) {
    companion object {
        const val MAX_GAP = 0.06f
        const val MAX_MARGIN = 0.1f
    }
}

/** Zoom and position of one picture inside its cell. Zoom 1 fills the cell; pan runs from -1 to 1. */
data class CellView(val zoom: Float = 1f, val panX: Float = 0f, val panY: Float = 0f) {
    fun normalised() = CellView(zoom.coerceIn(1f, MAX_ZOOM), panX.coerceIn(-1f, 1f), panY.coerceIn(-1f, 1f))

    companion object {
        const val MAX_ZOOM = 5f
    }
}

object CollageGeometry {
    /** The canvas size for a long side of [longSide] pixels. */
    fun canvas(aspect: CollageAspect, longSide: Int): Pair<Int, Int> {
        val r = aspect.ratio
        return if (r >= 1f) longSide to max(1, (longSide / r).toInt()) else max(1, (longSide * r).toInt()) to longSide
    }

    /** Pixel rectangles of every cell of [template] on a canvas of [width] by [height]. */
    fun cells(template: Template, style: CollageStyle, width: Int, height: Int): List<CellRect> {
        val side = min(width, height).toFloat()
        val gap = style.gap.coerceIn(0f, CollageStyle.MAX_GAP) * side
        val margin = style.margin.coerceIn(0f, CollageStyle.MAX_MARGIN) * side
        val left = margin
        val top = margin
        val w = max(1f, width - 2 * margin)
        val h = max(1f, height - 2 * margin)
        return template.slots.map { s ->
            val l = left + s.x * w + gap / 2
            val t = top + s.y * h + gap / 2
            val r = left + (s.x + s.w) * w - gap / 2
            val b = top + (s.y + s.h) * h - gap / 2
            // Cells never collapse, however much spacing is asked for.
            CellRect(l, t, max(l + 1f, r), max(t + 1f, b), style.shape ?: s.shape, s.rotation)
        }
    }

    /** Corner radius in pixels for a cell. */
    fun radius(style: CollageStyle, cell: CellRect): Float =
        style.corner.coerceIn(0f, 1f) * min(cell.width, cell.height) / 2f

    /**
     * The part of a [sw] by [sh] picture shown in a [dw] by [dh] cell: left, top, right, bottom in picture pixels.
     * The picture always covers the cell.
     */
    fun crop(sw: Int, sh: Int, dw: Float, dh: Float, view: CellView): FloatArray {
        val v = view.normalised()
        val scale = max(dw / sw, dh / sh) * v.zoom
        val vw = min(sw.toFloat(), dw / scale)
        val vh = min(sh.toFloat(), dh / scale)
        val cx = sw / 2f + v.panX * (sw - vw) / 2f
        val cy = sh / 2f + v.panY * (sh - vh) / 2f
        val l = (cx - vw / 2f).coerceIn(0f, sw - vw)
        val t = (cy - vh / 2f).coerceIn(0f, sh - vh)
        return floatArrayOf(l, t, l + vw, t + vh)
    }

    /** The pan that results from dragging by [dx], [dy] screen pixels in a cell of [cell] size on the screen. */
    fun dragged(view: CellView, sw: Int, sh: Int, cell: CellRect, dx: Float, dy: Float): CellView {
        val v = view.normalised()
        val scale = max(cell.width / sw, cell.height / sh) * v.zoom
        val vw = min(sw.toFloat(), cell.width / scale)
        val vh = min(sh.toFloat(), cell.height / scale)
        val rangeX = (sw - vw) / 2f
        val rangeY = (sh - vh) / 2f
        // Dragging right moves the picture right, so the window moves left in the picture.
        val px = if (rangeX > 0.5f) v.panX - dx / scale / rangeX else v.panX
        val py = if (rangeY > 0.5f) v.panY - dy / scale / rangeY else v.panY
        return v.copy(panX = px, panY = py).normalised()
    }

    /** The index of the cell under a point, or -1. */
    fun hit(cells: List<CellRect>, x: Float, y: Float): Int =
        cells.indexOfFirst { x >= it.left && x <= it.right && y >= it.top && y <= it.bottom }
}


/** A picture placed freely on the collage: centre and width are fractions of the canvas, [rotation] is in degrees. */
data class FreeItem(
    val cx: Float = 0.5f,
    val cy: Float = 0.5f,
    val width: Float = 0.42f,
    /** Width divided by height of the frame. */
    val ratio: Float = 0.85f,
    val rotation: Float = 0f,
    val shape: CellShape = CellShape.POLAROID,
) {
    companion object {
        const val MIN_WIDTH = 0.12f
        const val MAX_WIDTH = 1.4f
    }

    fun normalised() = copy(
        cx = cx.coerceIn(-0.1f, 1.1f), cy = cy.coerceIn(-0.1f, 1.1f),
        width = width.coerceIn(MIN_WIDTH, MAX_WIDTH), ratio = ratio.coerceIn(0.3f, 3f),
        rotation = ((rotation % 360f) + 540f) % 360f - 180f,
    )
}

/** Where pictures sit on a freestyle collage. */
object FreeLayout {
    /** A pleasant starting place for the [index]th of [count] pictures: a loose, slightly tilted fan. */
    fun scatter(index: Int, count: Int, ratio: Float = 0.85f): FreeItem {
        val n = count.coerceAtLeast(1)
        val t = if (n == 1) 0.5f else index / (n - 1f)
        val width = (0.62f - 0.05f * n).coerceIn(0.3f, 0.6f)
        val tilt = ((index * 37) % 17 - 8).toFloat()
        return FreeItem(
            cx = 0.25f + 0.5f * t + (if (index % 2 == 0) -0.04f else 0.04f),
            cy = 0.3f + 0.4f * ((index * 5 % n) / n.toFloat()) + 0.05f,
            width = width, ratio = ratio, rotation = tilt, shape = CellShape.POLAROID,
        )
    }

    /** The unrotated frame of an item in pixels. */
    fun frame(item: FreeItem, width: Int, height: Int): CellRect {
        val w = item.width * width
        val h = w / item.ratio
        val cx = item.cx * width
        val cy = item.cy * height
        return CellRect(cx - w / 2, cy - h / 2, cx + w / 2, cy + h / 2, item.shape, item.rotation)
    }

    fun placed(items: List<FreeItem>, width: Int, height: Int): List<CellRect> = items.map { frame(it, width, height) }

    /** The topmost item under a point, or -1. Items later in the list are in front. */
    fun hit(cells: List<CellRect>, x: Float, y: Float): Int {
        for (i in cells.indices.reversed()) {
            val c = cells[i]
            val cx = (c.left + c.right) / 2
            val cy = (c.top + c.bottom) / 2
            val a = -Math.toRadians(c.rotation.toDouble())
            val dx = x - cx
            val dy = y - cy
            val lx = (dx * Math.cos(a) - dy * Math.sin(a)).toFloat()
            val ly = (dx * Math.sin(a) + dy * Math.cos(a)).toFloat()
            if (kotlin.math.abs(lx) <= c.width / 2 && kotlin.math.abs(ly) <= c.height / 2) return i
        }
        return -1
    }
}

/** Every layout offered for a number of pictures. */
object CollageTemplates {
    private sealed interface Node
    private data object Leaf : Node
    private class Group(val across: Boolean, val weights: List<Float>, val children: List<Node>) : Node

    private fun row(vararg children: Node, w: List<Float> = children.map { 1f }) = Group(true, w, children.toList())
    private fun col(vararg children: Node, w: List<Float> = children.map { 1f }) = Group(false, w, children.toList())
    private fun leaves(n: Int) = Array<Node>(n) { Leaf }
    private fun cols(n: Int) = row(*leaves(n))
    private fun rows(n: Int) = col(*leaves(n))

    /** Rows of the given lengths, e.g. grid(2, 3) is two on top and three below. */
    private fun grid(vararg lengths: Int) = col(*lengths.map { cols(it) as Node }.toTypedArray())

    /** Columns holding the given numbers of pictures. */
    private fun stacks(vararg lengths: Int) = row(*lengths.map { rows(it) as Node }.toTypedArray())

    private fun flatten(node: Node, x: Float, y: Float, w: Float, h: Float, out: MutableList<Slot>) {
        when (node) {
            Leaf -> out.add(Slot(x, y, w, h))
            is Group -> {
                val total = node.weights.sum()
                var at = 0f
                node.children.forEachIndexed { i, child ->
                    val share = node.weights[i] / total
                    if (node.across) flatten(child, x + at * w, y, share * w, h, out)
                    else flatten(child, x, y + at * h, w, share * h, out)
                    at += share
                }
            }
        }
    }

    private fun make(id: String, name: String, node: Node, shape: CellShape = CellShape.RECT, group: String = "Grid"): Template {
        val out = ArrayList<Slot>()
        flatten(node, 0f, 0f, 1f, 1f, out)
        return Template(id, name, if (shape == CellShape.RECT) out else out.map { it.copy(shape = shape) }, group)
    }

    /** Loose, tilted cells: x, y, size and tilt of each, as fractions. */
    private fun pile(id: String, name: String, shape: CellShape, vararg cells: FloatArray): Template {
        val slots = cells.map { c ->
            val w = c[2]
            val h = if (shape == CellShape.POLAROID) w * 1.18f else w
            Slot(c[0] - w / 2, c[1] - h / 2, w, h, shape, c[3])
        }
        return Template(id, name, slots, "Scatter")
    }

    private fun spot(x: Float, y: Float, size: Float, tilt: Float) = floatArrayOf(x, y, size, tilt)

    const val MIN = 1
    const val MAX = 9

    val all: List<Template> = listOf(
        make("1-full", "Single", Leaf),

        make("2-side", "Side by side", cols(2)),
        make("2-stack", "Stacked", rows(2)),
        make("2-wide-left", "Wide left", row(Leaf, Leaf, w = listOf(2f, 1f))),
        make("2-tall-top", "Tall top", col(Leaf, Leaf, w = listOf(2f, 1f))),

        make("3-cols", "Three columns", cols(3)),
        make("3-rows", "Three rows", rows(3)),
        make("3-hero-top", "Hero on top", col(Leaf, cols(2), w = listOf(3f, 2f))),
        make("3-hero-left", "Hero on the left", row(Leaf, rows(2), w = listOf(3f, 2f))),
        make("3-hero-right", "Hero on the right", row(rows(2), Leaf, w = listOf(2f, 3f))),
        make("3-hero-bottom", "Hero below", col(cols(2), Leaf, w = listOf(2f, 3f))),

        make("4-grid", "Grid", grid(2, 2)),
        make("4-columns", "Four columns", cols(4)),
        make("4-hero-top", "Hero and strip", col(Leaf, cols(3), w = listOf(2f, 1f))),
        make("4-hero-left", "Tall and stack", row(Leaf, rows(3), w = listOf(2f, 1f))),
        make("4-pyramid", "Pyramid", grid(1, 3)),
        make("4-wide-mid", "Wide middle", col(cols(2), Leaf, w = listOf(1f, 1f))),

        make("5-hero-grid", "Hero and four", col(Leaf, grid(2, 2), w = listOf(1f, 1f))),
        make("5-two-three", "Two over three", grid(2, 3)),
        make("5-three-two", "Three over two", grid(3, 2)),
        make("5-side-grid", "Big left, four right", row(Leaf, col(cols(2), cols(2)), w = listOf(1f, 1f))),
        make("5-strip", "Hero and strip", col(Leaf, cols(4), w = listOf(3f, 1f))),

        make("6-grid-2x3", "Two by three", grid(3, 3)),
        make("6-grid-3x2", "Three by two", grid(2, 2, 2)),
        make("6-hero-five", "Hero and five", col(row(Leaf, rows(2), w = listOf(2f, 1f)), cols(3), w = listOf(2f, 1f))),
        make("6-stairs", "Stairs", grid(1, 2, 3)),
        make("6-columns", "Staggered columns", stacks(2, 1, 2, 1)),

        make("7-hero", "Hero and six", col(Leaf, grid(3, 3), w = listOf(2f, 2f))),
        make("7-rows", "Two, three, two", grid(2, 3, 2)),
        make("7-three-four", "Three over four", grid(3, 4)),
        make("7-columns", "Seven columns of mixed height", stacks(2, 1, 2, 1, 1)),

        make("8-grid-2x4", "Two by four", grid(4, 4)),
        make("8-grid-4x2", "Four by two", grid(2, 2, 2, 2)),
        make("8-three", "Three, two, three", grid(3, 2, 3)),
        make("8-hero", "Hero and seven", col(Leaf, grid(3, 4), w = listOf(2f, 1.2f))),

        make("9-grid", "Three by three", grid(3, 3, 3)),
        make("9-pyramid", "Pyramid", grid(2, 3, 4)),
        make("9-hero", "Hero and eight", col(Leaf, grid(4, 4), w = listOf(2f, 1.2f))),
        make("9-rows", "Four, one, four", grid(4, 1, 4)),

        // Shapes: the same structures with other outlines.
        make("1-circle", "Circle", Leaf, CellShape.CIRCLE, "Shapes"),
        make("1-heart", "Heart", Leaf, CellShape.HEART, "Shapes"),
        make("1-arch", "Arch", Leaf, CellShape.ARCH, "Shapes"),
        make("1-star", "Star", Leaf, CellShape.STAR, "Shapes"),
        make("1-polaroid", "Polaroid", Leaf, CellShape.POLAROID, "Shapes"),
        make("2-circles", "Two circles", cols(2), CellShape.CIRCLE, "Shapes"),
        make("2-hearts", "Two hearts", cols(2), CellShape.HEART, "Shapes"),
        make("2-arches", "Two arches", cols(2), CellShape.ARCH, "Shapes"),
        make("2-wide-right", "Wide right", row(Leaf, Leaf, w = listOf(1f, 2f))),
        make("2-tall-bottom", "Tall bottom", col(Leaf, Leaf, w = listOf(1f, 2f))),
        make("3-circles", "Three circles", cols(3), CellShape.CIRCLE, "Shapes"),
        make("3-arches", "Three arches", cols(3), CellShape.ARCH, "Shapes"),
        make("3-hearts", "Three hearts", cols(3), CellShape.HEART, "Shapes"),
        make("3-mid-wide", "Wide middle", col(Leaf, Leaf, Leaf, w = listOf(1f, 2f, 1f))),
        make("3-mid-column", "Wide centre column", row(Leaf, Leaf, Leaf, w = listOf(1f, 2f, 1f))),
        make("4-circles", "Four circles", grid(2, 2), CellShape.CIRCLE, "Shapes"),
        make("4-diamonds", "Diamonds", grid(2, 2), CellShape.DIAMOND, "Shapes"),
        make("4-hexagons", "Hexagons", grid(2, 2), CellShape.HEXAGON, "Shapes"),
        make("4-hearts", "Four hearts", grid(2, 2), CellShape.HEART, "Shapes"),
        make("4-magazine", "Magazine", row(col(Leaf, Leaf, w = listOf(2f, 1f)), col(Leaf, Leaf, w = listOf(1f, 2f)))),
        make("5-magazine", "Magazine five", row(col(Leaf, Leaf), col(Leaf, Leaf, Leaf, w = listOf(2f, 1f, 1f)), w = listOf(2f, 1f))),
        make("5-circles", "Five circles", grid(2, 3), CellShape.CIRCLE, "Shapes"),
        make("6-hexagons", "Six hexagons", grid(3, 3), CellShape.HEXAGON, "Shapes"),
        make("6-circles", "Six circles", grid(3, 3), CellShape.CIRCLE, "Shapes"),
        make("6-hearts", "Six hearts", grid(3, 3), CellShape.HEART, "Shapes"),
        make("7-film", "Film strip", cols(7), CellShape.RECT),
        make("8-stars", "Eight stars", grid(4, 4), CellShape.STAR, "Shapes"),
        make("9-circles", "Nine circles", grid(3, 3, 3), CellShape.CIRCLE, "Shapes"),
        make("9-hearts", "Nine hearts", grid(3, 3, 3), CellShape.HEART, "Shapes"),
        make("9-diamonds", "Nine diamonds", grid(3, 3, 3), CellShape.DIAMOND, "Shapes"),

        // Scatter: tilted cards lying on the page.
        pile("2-card-pair", "Two cards", CellShape.POLAROID, spot(0.32f, 0.42f, 0.5f, -6f), spot(0.68f, 0.58f, 0.5f, 5f)),
        pile("3-card-fan", "Card fan", CellShape.POLAROID, spot(0.28f, 0.5f, 0.42f, -10f), spot(0.5f, 0.45f, 0.42f, 2f), spot(0.72f, 0.5f, 0.42f, 9f)),
        pile("3-card-stack", "Card stack", CellShape.POLAROID, spot(0.5f, 0.5f, 0.55f, -8f), spot(0.5f, 0.5f, 0.55f, 4f), spot(0.5f, 0.5f, 0.55f, 14f)),
        pile("4-card-corners", "Corner cards", CellShape.POLAROID, spot(0.28f, 0.3f, 0.4f, -7f), spot(0.72f, 0.3f, 0.4f, 6f), spot(0.28f, 0.7f, 0.4f, 5f), spot(0.72f, 0.7f, 0.4f, -5f)),
        pile("5-card-scatter", "Scattered cards", CellShape.POLAROID, spot(0.27f, 0.27f, 0.36f, -8f), spot(0.73f, 0.25f, 0.36f, 7f), spot(0.5f, 0.5f, 0.38f, -2f), spot(0.27f, 0.74f, 0.36f, 6f), spot(0.74f, 0.74f, 0.36f, -6f)),
        pile("6-card-table", "Card table", CellShape.POLAROID, spot(0.22f, 0.27f, 0.3f, -6f), spot(0.5f, 0.24f, 0.3f, 4f), spot(0.78f, 0.28f, 0.3f, -3f), spot(0.22f, 0.72f, 0.3f, 5f), spot(0.5f, 0.76f, 0.3f, -5f), spot(0.78f, 0.72f, 0.3f, 6f)),
        pile("4-tilted-squares", "Tilted squares", CellShape.RECT, spot(0.3f, 0.3f, 0.38f, -8f), spot(0.7f, 0.32f, 0.38f, 7f), spot(0.32f, 0.7f, 0.38f, 6f), spot(0.7f, 0.7f, 0.38f, -6f)),
    )

    fun forCount(count: Int): List<Template> = all.filter { it.count == count.coerceIn(MIN, MAX) }

    fun byId(id: String?): Template? = all.firstOrNull { it.id == id }

    /** The layout to start with, or the closest one when the number of pictures changes. */
    fun pick(count: Int, previousId: String? = null): Template {
        val options = forCount(count)
        val index = byId(previousId)?.let { previous -> forCount(previous.count).indexOf(previous) } ?: 0
        return options[index.coerceIn(0, options.lastIndex)]
    }
}
