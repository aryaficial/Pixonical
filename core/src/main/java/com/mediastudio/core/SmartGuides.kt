package com.mediastudio.core

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** An axis-aligned rectangle in canvas units: the footprint of an object, a selection or a group. */
data class Box(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val cx get() = (left + right) / 2
    val cy get() = (top + bottom) / 2

    fun shifted(dx: Float, dy: Float) = Box(left + dx, top + dy, right + dx, bottom + dy)

    companion object {
        fun around(cx: Float, cy: Float, halfWidth: Float, halfHeight: Float) =
            Box(cx - halfWidth, cy - halfHeight, cx + halfWidth, cy + halfHeight)

        /** The smallest box holding every point; handy for rotated objects (pass their corners). */
        fun of(points: List<Pair<Float, Float>>): Box {
            require(points.isNotEmpty())
            return Box(points.minOf { it.first }, points.minOf { it.second }, points.maxOf { it.first }, points.maxOf { it.second })
        }

        /** The smallest box holding all of [boxes], for moving a multiple selection or a group as one. */
        fun union(boxes: List<Box>): Box {
            require(boxes.isNotEmpty())
            return Box(boxes.minOf { it.left }, boxes.minOf { it.top }, boxes.maxOf { it.right }, boxes.maxOf { it.bottom })
        }
    }
}

/** Something the moving object can line up with. */
class GuideTarget(val box: Box, val name: String)

enum class GuideKind { CANVAS_CENTRE, CANVAS_EDGE, OBJECT }

/** A line to draw: vertical lines sit at an x position, horizontal ones at a y position. */
data class GuideLine(val vertical: Boolean, val position: Float, val from: Float, val to: Float, val kind: GuideKind)

/** A distance to draw, from (x1, y1) to (x2, y2) in canvas units; [equal] marks equal spacing. */
data class Measure(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val value: Float, val equal: Boolean = false)

/** What snapping decided: how far to shift the object, and what to show about it. */
data class Snap(
    val dx: Float = 0f,
    val dy: Float = 0f,
    val lines: List<GuideLine> = emptyList(),
    val measures: List<Measure> = emptyList(),
    val hints: List<String> = emptyList(),
) {
    val snapped get() = lines.isNotEmpty() || measures.any { it.equal }

    companion object {
        val NONE = Snap()
    }
}

/** The outcome of snapping a resize: the factor to scale by, plus what to show. */
data class ScaleSnap(val factor: Float = 1f, val lines: List<GuideLine> = emptyList(), val hints: List<String> = emptyList())

/**
 * Smart guides: works out where an object sits on the canvas and among the other objects, snaps it
 * to centres, edges and equal spacing, and describes what it found. It knows nothing about screens,
 * so the photo and the video editor share it.
 *
 * [threshold] is how close, in canvas units, counts as near enough to snap (about 6 screen pixels
 * divided by the zoom). With [enabled] false nothing snaps and nothing is drawn, but distances to
 * the neighbours are still available through [measures] when [showDistances] is on.
 */
class SmartGuides(
    private val width: Float,
    private val height: Float,
    private val targets: List<GuideTarget>,
    private val threshold: Float,
    private val enabled: Boolean = true,
    private val showDistances: Boolean = true,
) {
    private val eps = max(threshold * 0.05f, 0.001f)

    /** One candidate alignment on one axis. [delta] is how far the object must move to meet it. */
    private class Candidate(
        val delta: Float, val line: Float, val kind: GuideKind, val owner: GuideTarget?, val spacing: Boolean = false,
        val gapA: Pair<Box, Box>? = null, val gapB: Pair<Box, Box>? = null, val gap: Float = 0f,
    )

    /** Snaps a whole-object drag. */
    fun move(box: Box): Snap {
        if (!enabled) return Snap(measures = if (showDistances) measures(box) else emptyList())
        val bx = best(candidates(box, horizontal = true))
        val by = best(candidates(box, horizontal = false))
        val dx = bx?.delta ?: 0f
        val dy = by?.delta ?: 0f
        val at = box.shifted(dx, dy)
        val lines = ArrayList<GuideLine>()
        val hints = LinkedHashSet<String>()
        collect(at, horizontal = true, lines, hints)
        collect(at, horizontal = false, lines, hints)
        val measures = if (showDistances) measures(at) else emptyList()
        val equalSpacing = (bx?.spacing == true || by?.spacing == true)
        val equal = if (equalSpacing) markEqual(measures) else measures
        if (equalSpacing || equal.count { it.equal } >= 2) hints += "Equal spacing detected"
        if (hints.any { it == "Aligned to canvas centre" } &&
            lines.count { it.kind == GuideKind.CANVAS_CENTRE } >= 2
        ) {
            hints -= "Aligned to canvas centre"
            hints += "Centred on the canvas"
        }
        return Snap(dx, dy, lines, equal, hints.toList())
    }

    /**
     * Snaps a resize that grows or shrinks the object about its centre by a factor. [halfWidth] and
     * [halfHeight] are the footprint's half sizes at the current scale; the returned factor makes an edge
     * meet the nearest guide, if one is close enough.
     */
    fun scale(cx: Float, cy: Float, halfWidth: Float, halfHeight: Float): ScaleSnap {
        if (!enabled || halfWidth <= 0f || halfHeight <= 0f) return ScaleSnap()
        var bestFactor = 1f
        var bestMove = Float.MAX_VALUE
        fun consider(line: Float, centre: Float, half: Float) {
            val required = abs(line - centre)
            val shift = abs(required - half)
            if (required > 1f && shift <= threshold && shift < bestMove) {
                bestMove = shift
                bestFactor = required / half
            }
        }
        for ((x, _, _) in verticalLines()) consider(x, cx, halfWidth)
        for ((y, _, _) in horizontalLines()) consider(y, cy, halfHeight)
        if (bestMove == Float.MAX_VALUE) return ScaleSnap()
        val at = Box.around(cx, cy, halfWidth * bestFactor, halfHeight * bestFactor)
        val lines = ArrayList<GuideLine>()
        val hints = LinkedHashSet<String>()
        collect(at, horizontal = true, lines, hints, moving = setOf(at.left, at.right))
        collect(at, horizontal = false, lines, hints, moving = setOf(at.top, at.bottom))
        return ScaleSnap(bestFactor, lines, hints.toList())
    }

    /** Settles a turn on the nearest multiple of 45 degrees when within [tolerance]; returns the angle and a hint. */
    fun angle(degrees: Float, tolerance: Float = 3f): Pair<Float, String?> {
        val turned = ((degrees % 360f) + 540f) % 360f - 180f
        if (!enabled) return turned to null
        val nearest = (turned / 45f).roundToInt() * 45f
        return if (abs(turned - nearest) <= tolerance) {
            val shown = ((nearest % 360f) + 360f) % 360f
            nearest to "Angle ${shown.roundToInt()}°"
        } else turned to null
    }

    // ------------------------------------------------------------------ lines and candidates

    private fun verticalLines(): List<Triple<Float, GuideKind, GuideTarget?>> = buildList {
        add(Triple(0f, GuideKind.CANVAS_EDGE, null))
        add(Triple(width / 2, GuideKind.CANVAS_CENTRE, null))
        add(Triple(width, GuideKind.CANVAS_EDGE, null))
        for (t in targets) {
            add(Triple(t.box.left, GuideKind.OBJECT, t)); add(Triple(t.box.cx, GuideKind.OBJECT, t)); add(Triple(t.box.right, GuideKind.OBJECT, t))
        }
    }

    private fun horizontalLines(): List<Triple<Float, GuideKind, GuideTarget?>> = buildList {
        add(Triple(0f, GuideKind.CANVAS_EDGE, null))
        add(Triple(height / 2, GuideKind.CANVAS_CENTRE, null))
        add(Triple(height, GuideKind.CANVAS_EDGE, null))
        for (t in targets) {
            add(Triple(t.box.top, GuideKind.OBJECT, t)); add(Triple(t.box.cy, GuideKind.OBJECT, t)); add(Triple(t.box.bottom, GuideKind.OBJECT, t))
        }
    }

    private fun candidates(box: Box, horizontal: Boolean): List<Candidate> {
        val own = if (horizontal) listOf(box.left, box.cx, box.right) else listOf(box.top, box.cy, box.bottom)
        val lines = if (horizontal) verticalLines() else horizontalLines()
        val out = ArrayList<Candidate>()
        for ((at, kind, owner) in lines) for (p in own) {
            val d = at - p
            if (abs(d) <= threshold) out += Candidate(d, at, kind, owner)
        }
        spacing(box, horizontal, out)
        return out
    }

    /** Prefers alignment over spacing when both are equally close, then the nearest, then canvas lines. */
    private fun best(list: List<Candidate>): Candidate? =
        list.minWithOrNull(
            compareBy<Candidate> { abs(it.delta) + if (it.spacing) eps * 2 else 0f }
                .thenBy { if (it.kind == GuideKind.CANVAS_CENTRE) 0 else if (it.kind == GuideKind.CANVAS_EDGE) 1 else 2 },
        )

    /** Spacing that matches the gap between two other objects, or splits the room between them evenly. */
    private fun spacing(box: Box, horizontal: Boolean, out: MutableList<Candidate>) {
        val near = targets.filter { overlapsAcross(box, it.box, horizontal) }
        if (near.size < 2) return
        fun lo(b: Box) = if (horizontal) b.left else b.top
        fun hi(b: Box) = if (horizontal) b.right else b.bottom
        val size = if (horizontal) box.width else box.height
        val start = if (horizontal) box.left else box.top
        val sorted = near.sortedBy { lo(it.box) }
        for (i in sorted.indices) for (j in i + 1 until sorted.size) {
            val a = sorted[i].box
            val b = sorted[j].box
            val gap = lo(b) - hi(a)
            if (gap < 0f) continue
            // Centred between the two.
            val mid = (hi(a) + lo(b) - size) / 2
            if (mid >= hi(a) - eps && mid + size <= lo(b) + eps) addSpacing(out, mid - start, mid, a to box, box to b, (lo(b) - hi(a) - size) / 2)
            // The same gap again, after the pair or before it.
            if (gap > 0f) {
                val after = hi(b) + gap
                addSpacing(out, after - start, after, a to b, b to box, gap)
                val before = lo(a) - gap - size
                addSpacing(out, before - start, before, box to a, a to b, gap)
            }
        }
    }

    private fun addSpacing(out: MutableList<Candidate>, delta: Float, at: Float, x: Pair<Box, Box>, y: Pair<Box, Box>, gap: Float) {
        if (abs(delta) <= threshold) out += Candidate(delta, at, GuideKind.OBJECT, null, true, x, y, gap)
    }

    private fun overlapsAcross(a: Box, b: Box, horizontal: Boolean) =
        if (horizontal) min(a.bottom, b.bottom) > max(a.top, b.top) else min(a.right, b.right) > max(a.left, b.left)

    // ------------------------------------------------------------------ what to draw

    private fun collect(
        at: Box, horizontal: Boolean, lines: MutableList<GuideLine>, hints: MutableSet<String>,
        moving: Set<Float>? = null,
    ) {
        val own = moving ?: if (horizontal) setOf(at.left, at.cx, at.right) else setOf(at.top, at.cy, at.bottom)
        val all = if (horizontal) verticalLines() else horizontalLines()
        val seen = HashSet<Pair<Float, GuideKind>>()
        for ((line, kind, owner) in all) {
            if (own.none { abs(it - line) <= eps }) continue
            if (owner == null && !seen.add(line to kind)) continue
            // Canvas lines run the full canvas; object lines only span the two objects they join.
            val from = if (owner == null) 0f else if (horizontal) min(at.top, owner.box.top) else min(at.left, owner.box.left)
            val to = if (owner == null) (if (horizontal) height else width)
            else if (horizontal) max(at.bottom, owner.box.bottom) else max(at.right, owner.box.right)
            lines += GuideLine(vertical = horizontal, position = line, from = from, to = to, kind = kind)
            when (kind) {
                GuideKind.CANVAS_CENTRE -> hints += "Aligned to canvas centre"
                GuideKind.CANVAS_EDGE -> hints += "Aligned to canvas edge"
                GuideKind.OBJECT -> owner?.let {
                    hints += if (horizontal) "Same vertical alignment as ${it.name}" else "Same horizontal alignment as ${it.name}"
                }
            }
        }
    }

    /** Distances from the object to whatever is next to it on each side. */
    fun measures(at: Box): List<Measure> {
        val out = ArrayList<Measure>()
        // Left and right: nearest object that overlaps in height, otherwise the canvas edge.
        val row = targets.filter { overlapsAcross(at, it.box, true) }
        val left = row.filter { it.box.right <= at.left + eps }.maxByOrNull { it.box.right }
        val right = row.filter { it.box.left >= at.right - eps }.minByOrNull { it.box.left }
        val y = at.cy
        out += Measure(left?.box?.right ?: 0f, y, at.left, y, at.left - (left?.box?.right ?: 0f))
        out += Measure(at.right, y, right?.box?.left ?: width, y, (right?.box?.left ?: width) - at.right)
        val column = targets.filter { overlapsAcross(at, it.box, false) }
        val above = column.filter { it.box.bottom <= at.top + eps }.maxByOrNull { it.box.bottom }
        val below = column.filter { it.box.top >= at.bottom - eps }.minByOrNull { it.box.top }
        val x = at.cx
        out += Measure(x, above?.box?.bottom ?: 0f, x, at.top, at.top - (above?.box?.bottom ?: 0f))
        out += Measure(x, at.bottom, x, below?.box?.top ?: height, (below?.box?.top ?: height) - at.bottom)
        return out.filter { it.value > eps }
    }

    /** Marks the measures that are equal to another on the same axis, which is what equal spacing looks like. */
    private fun markEqual(measures: List<Measure>): List<Measure> {
        val horizontal = measures.filter { it.y1 == it.y2 }
        val vertical = measures.filter { it.x1 == it.x2 }
        fun equals(group: List<Measure>) = group.filter { m -> group.count { abs(it.value - m.value) <= eps * 2 } >= 2 }.toSet()
        val equal = equals(horizontal) + equals(vertical)
        return measures.map { if (it in equal) it.copy(equal = true) else it }
    }
}
