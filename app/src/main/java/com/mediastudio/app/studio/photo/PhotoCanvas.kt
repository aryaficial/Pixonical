package com.mediastudio.app.studio.photo

import com.mediastudio.image.studio.WarpBrush
import kotlinx.coroutines.withTimeoutOrNull
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as Line
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.SettleEffect
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.ViewState
import com.mediastudio.app.ui.checkerboard
import com.mediastudio.image.CropMath
import com.mediastudio.image.Region
import com.mediastudio.image.bg.CutoutSpec
import com.mediastudio.image.bg.MaskEdit
import com.mediastudio.image.bg.SubjectBox
import com.mediastudio.image.studio.BrushKind
import com.mediastudio.image.studio.BrushPainter
import androidx.compose.ui.platform.LocalContext
import com.mediastudio.app.studio.Snapping
import com.mediastudio.app.studio.drawSnap
import com.mediastudio.core.Box
import com.mediastudio.core.GuideTarget
import com.mediastudio.core.Snap
import com.mediastudio.core.SmartGuides
import com.mediastudio.image.studio.DrawLayer
import com.mediastudio.image.studio.ImageLayer
import com.mediastudio.image.studio.Layer
import com.mediastudio.image.studio.ObscureLayer
import com.mediastudio.image.studio.PerspectiveFit
import com.mediastudio.image.studio.PhotoDocument
import com.mediastudio.image.studio.Stroke
import com.mediastudio.image.studio.TextLayer
import com.mediastudio.image.studio.Transform
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import com.mediastudio.image.bg.Stroke as CutStroke

/** Maps picture coordinates onto the screen. */
private class Fit(val origin: Offset, val scale: Float) {
    fun screen(x: Float, y: Float) = Offset(origin.x + x * scale, origin.y + y * scale)
    fun x(p: Offset) = (p.x - origin.x) / scale
    fun y(p: Offset) = (p.y - origin.y) / scale
}

private enum class Drag { NONE, VIEW, MOVE, HANDLE, PAINT, CROP_MOVE, CROP_CORNER, CORNER, LIQUIFY }

private const val MARGIN = 18f

private fun fit(width: Float, height: Float, contentW: Int, contentH: Int, view: ViewState, density: Float): Fit {
    val margin = MARGIN * density
    val base = min((width - margin * 2) / max(1, contentW), (height - margin * 2) / max(1, contentH))
    val scale = max(0.0001f, base * view.zoom)
    return Fit(
        Offset(width / 2 - contentW * scale / 2 + view.pan.x, height / 2 - contentH * scale / 2 + view.pan.y),
        scale,
    )
}

private fun content(model: PhotoModel): Pair<Int, Int>? {
    model.crop?.let { return it.picture.width to it.picture.height }
    model.perspective?.let { return it.picture.width to it.picture.height }
    model.liquify?.let { return it.width to it.height }
    model.cutout?.let { session -> return session.original?.let { it.width to it.height } }
    val d = model.document ?: return null
    return d.width to d.height
}

private fun corners(model: PhotoModel, layer: Layer): List<Pair<Float, Float>> {
    val (w, h) = model.renderer.size(layer)
    val t = layer.transform
    return listOf(t.toCanvas(-w / 2, -h / 2), t.toCanvas(w / 2, -h / 2), t.toCanvas(w / 2, h / 2), t.toCanvas(-w / 2, h / 2))
}

/** True while layers may be picked and moved on the canvas. */
/** The guides for moving or resizing [layer]: every other visible layer is something to line up with. */
private fun guidesFor(model: PhotoModel, document: PhotoDocument, layer: Layer, threshold: Float): SmartGuides {
    val targets = document.layers
        .filter { it.id != layer.id && it.visible && it !is DrawLayer && it !is ObscureLayer }
        .map { GuideTarget(Box.of(corners(model, it)), layerName(it)) }
    return SmartGuides(
        document.width.toFloat(), document.height.toFloat(), targets, threshold,
        enabled = Snapping.enabled, showDistances = Snapping.distances,
    )
}

private fun movable(panel: PhotoPanel?) = panel == null || panel == PhotoPanel.TEXT || panel == PhotoPanel.STICKERS ||
    panel == PhotoPanel.TRANSFORM || panel == PhotoPanel.OPACITY || panel == PhotoPanel.LAYERS || panel == PhotoPanel.SHAPE

private fun boxed(layer: Layer?) = layer != null && layer !is DrawLayer && layer !is ObscureLayer && !layer.locked

/** The editing surface: shows the picture and turns touches into edits for the open tool. */
@Composable
fun PhotoCanvas(model: PhotoModel, view: ViewState, modifier: Modifier = Modifier) {
    // Touch feedback that exists only while a finger is down.
    var trail by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var snap by remember { mutableStateOf<Snap?>(null) }
    Snapping.load(LocalContext.current)
    var draftBox by remember { mutableStateOf<SubjectBox?>(null) }

    SettleEffect(view)
    Canvas(
        modifier.fillMaxSize().clipToBounds().pointerInput(model) {
            val density = 1.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val size = content(model) ?: return@awaitEachGesture
                var at = fit(this.size.width.toFloat(), this.size.height.toFloat(), size.first, size.second, view, density)
                val first = down.position
                val startX = at.x(first)
                val startY = at.y(first)
                val panel = model.panel
                var drag = Drag.NONE
                var corner = 0
                var cropStart = model.cropRegion
                var moving: Layer? = null
                var pinching = false
                var pinchZoom = 1f
                var pinchTurn = 0f
                var pinchPan = Offset.Zero
                var pinched: Layer? = null

                fun painting() = panel == PhotoPanel.DRAW || panel == PhotoPanel.BLUR ||
                    (panel == PhotoPanel.CUTOUT && model.cutout?.brush != CutBrush.WAND)

                fun begin() {
                    val layer = model.layer
                    drag = when {
                        panel == PhotoPanel.STRETCH && model.liquify != null -> {
                            model.liquify?.editor?.beginStroke()
                            Drag.LIQUIFY
                        }
                        painting() -> {
                            trail = listOf(first)
                            Drag.PAINT
                        }
                        panel == PhotoPanel.CROP -> {
                            val r = model.cropRegion
                            cropStart = r
                            val points = listOf(
                                at.screen(r.left * size.first, r.top * size.second),
                                at.screen(r.right * size.first, r.top * size.second),
                                at.screen(r.right * size.first, r.bottom * size.second),
                                at.screen(r.left * size.first, r.bottom * size.second),
                            )
                            val near = points.indices.minByOrNull { (points[it] - first).getDistance() } ?: 0
                            val x = startX / size.first
                            val y = startY / size.second
                            when {
                                (points[near] - first).getDistance() < 40 * density -> {
                                    corner = near
                                    Drag.CROP_CORNER
                                }
                                x in r.left..r.right && y in r.top..r.bottom -> Drag.CROP_MOVE
                                else -> Drag.VIEW
                            }
                        }
                        panel == PhotoPanel.PERSPECTIVE -> {
                            val q = model.quad.p
                            val near = (0..3).minByOrNull {
                                (at.screen(q[it * 2] * size.first, q[it * 2 + 1] * size.second) - first).getDistance()
                            } ?: 0
                            val point = at.screen(q[near * 2] * size.first, q[near * 2 + 1] * size.second)
                            if ((point - first).getDistance() < 56 * density) {
                                corner = near
                                Drag.CORNER
                            } else Drag.VIEW
                        }
                        movable(panel) -> {
                            val document = model.document
                            val handle = layer?.takeIf { boxed(it) }?.let { corners(model, it)[2] }
                            if (layer != null && handle != null &&
                                (at.screen(handle.first, handle.second) - first).getDistance() < 28 * density
                            ) {
                                moving = layer
                                Drag.HANDLE
                            } else {
                                val inside = layer?.takeIf { boxed(it) }?.let {
                                    val (w, h) = model.renderer.size(it)
                                    val (lx, ly) = it.transform.toLocal(startX, startY)
                                    abs(lx) <= w / 2 && abs(ly) <= h / 2
                                } == true
                                // A drag moves the selected layer, or picks up an added one. The base
                                // photo only moves once it has been selected, so the view can be panned.
                                val hit = if (inside) layer else document?.hit(startX, startY, 8 * density / at.scale) {
                                    model.renderer.size(it)
                                }
                                val base = hit != null && hit === document?.layers?.firstOrNull() && hit is ImageLayer
                                if (hit != null && boxed(hit) && (inside || !base)) {
                                    moving = hit
                                    model.selected = hit.id
                                    Drag.MOVE
                                } else Drag.VIEW
                            }
                        }
                        else -> Drag.VIEW
                    }
                }

                fun brushAt(p: Offset, previous: Offset) {
                    val session = model.liquify ?: return
                    val w = size.first.toFloat()
                    session.touch = Offset(at.x(p), at.y(p))
                    session.dab(
                        at.x(p) / w, at.y(p) / w, (at.x(p) - at.x(previous)) / w, (at.y(p) - at.y(previous)) / w, view.zoom,
                    )
                }

                fun move(p: Offset, previous: Offset) {
                    when (drag) {
                        Drag.LIQUIFY -> brushAt(p, previous)
                        Drag.PAINT -> {
                            val cut = model.cutout
                            if (panel == PhotoPanel.CUTOUT && cut?.brush == CutBrush.BOX) {
                                fun fx(v: Offset) = (at.x(v) / size.first).coerceIn(0f, 1f)
                                fun fy(v: Offset) = (at.y(v) / size.second).coerceIn(0f, 1f)
                                draftBox = SubjectBox(
                                    min(fx(first), fx(p)), min(fy(first), fy(p)), max(fx(first), fx(p)), max(fy(first), fy(p)),
                                )
                            } else trail = trail + p
                        }
                        Drag.VIEW -> view.pan = view.pan + (p - previous)
                        Drag.CROP_MOVE -> model.cropRegion = CropMath.move(
                            cropStart, (at.x(p) - startX) / size.first, (at.y(p) - startY) / size.second,
                        )
                        Drag.CROP_CORNER -> {
                            val x = (at.x(p) / size.first).coerceIn(0f, 1f)
                            val y = (at.y(p) / size.second).coerceIn(0f, 1f)
                            val ratio = model.cropAspect.resolve(size.first, size.second)
                            val relative = ratio?.let { it * size.second / size.first }
                            model.cropRegion = CropMath.drag(
                                model.cropRegion, corner == 0 || corner == 3, corner < 2, x, y, relative,
                            )
                        }
                        Drag.CORNER -> {
                            val x = at.x(p) / size.first
                            val y = at.y(p) / size.second
                            model.quad = model.quad.with(corner, x, y)
                        }
                        Drag.MOVE -> {
                            val layer = moving ?: return
                            val document = model.committed ?: return
                            var x = layer.transform.x + at.x(p) - startX
                            var y = layer.transform.y + at.y(p) - startY
                            val guides = guidesFor(model, document, layer, 7 * density / at.scale)
                            val dx = x - layer.transform.x
                            val dy = y - layer.transform.y
                            val box = Box.of(corners(model, layer).map { it.first + dx to it.second + dy })
                            val found = guides.move(box)
                            x += found.dx
                            y += found.dy
                            snap = found.takeIf { it.lines.isNotEmpty() || it.measures.isNotEmpty() }
                            model.adjust { it.replace(layer.update(transform = layer.transform.copy(x = x, y = y))) }
                        }
                        Drag.HANDLE -> {
                            val layer = moving ?: return
                            val t = layer.transform
                            val centre = at.screen(t.x, t.y)
                            val before = hypot(first.x - centre.x, first.y - centre.y).coerceAtLeast(1f)
                            val now = hypot(p.x - centre.x, p.y - centre.y)
                            val turn = Math.toDegrees(
                                (atan2(p.y - centre.y, p.x - centre.x) - atan2(first.y - centre.y, first.x - centre.x)).toDouble()
                            ).toFloat()
                            val document = model.committed ?: return
                            val guides = guidesFor(model, document, layer, 7 * density / at.scale)
                            // Settle on right angles and 45 degree steps.
                            val (rotation, angleHint) = guides.angle(PhotoDocument.turn(t.rotation + turn))
                            var scale = (t.scale * now / before).coerceIn(0.02f, 40f)
                            fun footprint(s: Float) = Box.of(
                                corners(model, layer.update(transform = t.copy(scale = s, rotation = rotation)))
                            )
                            val grown = footprint(scale)
                            val sized = guides.scale(t.x, t.y, grown.width / 2, grown.height / 2)
                            scale = (scale * sized.factor).coerceIn(0.02f, 40f)
                            val box = footprint(scale)
                            snap = Snap(
                                lines = sized.lines, measures = guides.measures(box),
                                hints = sized.hints + listOfNotNull(angleHint),
                            )
                            model.adjust { it.replace(layer.update(transform = t.copy(scale = scale, rotation = rotation))) }
                        }
                        Drag.NONE -> Unit
                    }
                }

                fun finish() {
                    when (drag) {
                        Drag.PAINT -> {
                            if (panel == PhotoPanel.CUTOUT) {
                                finishCutout(model, trail.map { at.x(it) / size.first to at.y(it) / size.second }, draftBox, view.zoom)
                            } else if (trail.isNotEmpty()) {
                                paintStroke(model, trail, at)
                            }
                        }
                        Drag.MOVE, Drag.HANDLE -> model.commit()
                        else -> Unit
                    }
                    model.liquify?.touch = null
                    trail = emptyList()
                    draftBox = null
                    snap = null
                }

                var started = false
                var last = first
                while (true) {
                    // The swirl, squeeze and inflate brushes keep working while the finger rests.
                    val event = if (started && drag == Drag.LIQUIFY) {
                        withTimeoutOrNull(40) { awaitPointerEvent() }
                    } else awaitPointerEvent()
                    if (event == null) {
                        brushAt(last, last)
                        continue
                    }
                    val pressed = event.changes.count { it.pressed }
                    if (pressed >= 2) {
                        if (!pinching) {
                            pinching = true
                            // A second finger turns the gesture into a pinch; an unfinished stroke is dropped.
                            if (started && (drag == Drag.MOVE || drag == Drag.HANDLE)) model.commit()
                            trail = emptyList()
                            draftBox = null
                            drag = Drag.NONE
                            pinched = model.layer?.takeIf { boxed(it) && movable(panel) }
                        }
                        val zoom = event.calculateZoom()
                        val pan = event.calculatePan()
                        val layer = pinched
                        if (layer != null) {
                            pinchZoom *= zoom
                            pinchTurn += event.calculateRotation()
                            pinchPan += pan
                            val t = layer.transform
                            val next = t.copy(
                                x = t.x + pinchPan.x / at.scale, y = t.y + pinchPan.y / at.scale,
                                scale = (t.scale * pinchZoom).coerceIn(0.02f, 40f),
                                rotation = PhotoDocument.turn(t.rotation + pinchTurn),
                            )
                            model.adjust { it.replace(layer.update(transform = next)) }
                        } else {
                            view.pinch(
                                zoom, event.calculateCentroid(useCurrent = false),
                                Offset(this.size.width / 2f, this.size.height / 2f), pan,
                            )
                            at = fit(this.size.width.toFloat(), this.size.height.toFloat(), size.first, size.second, view, density)
                        }
                    } else if (!pinching) {
                        val change = event.changes.firstOrNull { it.id == down.id }
                        if (change != null && change.pressed) {
                            if (!started && (change.position - first).getDistance() > viewConfiguration.touchSlop / 2) {
                                started = true
                                begin()
                            }
                            if (started) {
                                move(change.position, last)
                                last = change.position
                            }
                        }
                    }
                    event.changes.forEach { it.consume() }
                    if (pressed == 0) break
                }
                if (pinching) {
                    if (pinched != null) model.commit() else view.lift()
                    return@awaitEachGesture
                }
                if (started) {
                    finish()
                    return@awaitEachGesture
                }
                // A tap.
                when {
                    panel == PhotoPanel.STRETCH -> model.liquify?.let { session ->
                        session.editor.beginStroke()
                        val w = size.first.toFloat()
                        repeat(if (session.brush == WarpBrush.WARP) 1 else 6) {
                            session.dab(startX / w, startY / w, 0f, 0f, view.zoom)
                        }
                    }
                    panel == PhotoPanel.CUTOUT -> tapCutout(model, startX / size.first, startY / size.second, view.zoom)
                    painting() -> paintStroke(model, listOf(first), at)
                    movable(panel) -> {
                        val layer = model.layer?.takeIf { boxed(it) }
                        val delete = layer?.let { corners(model, it)[0] }
                        if (layer != null && delete != null &&
                            (at.screen(delete.first, delete.second) - first).getDistance() < 24 * density
                        ) {
                            model.edit { it.remove(layer.id) }
                            model.selected = null
                        } else {
                            val hit = model.document?.hit(startX, startY, 8 * density / at.scale) { model.renderer.size(it) }
                            // Tapping selected text again opens its settings.
                            if (hit != null && hit.id == model.selected && hit is TextLayer) model.open(PhotoPanel.TEXT)
                            model.selected = hit?.id
                        }
                    }
                }
            }
        }
    ) {
        val density = 1.dp.toPx()
        val area = content(model) ?: return@Canvas
        val at = fit(size.width, size.height, area.first, area.second, view, density)
        val cut = model.cutout
        val picture: Bitmap? = model.crop?.picture ?: model.perspective?.picture ?: model.liquify?.let { it.version; it.shown }
            ?: if (cut != null) { if (cut.showOriginal) cut.original else cut.result ?: cut.original } else model.preview
        val end = at.screen(area.first.toFloat(), area.second.toFloat())
        // Straightening is judged against a plain dark surround, as in other editors, never a checkerboard.
        if (model.perspective != null) drawRect(Color(0xFF0B0B0C))
        else clipRect(at.origin.x, at.origin.y, end.x, end.y) {
            checkerboard()
        }
        if (picture != null && model.perspective == null) {
            drawImage(
                picture.asImageBitmap(),
                dstOffset = IntOffset(at.origin.x.roundToInt(), at.origin.y.roundToInt()),
                dstSize = IntSize(
                    (end.x - at.origin.x).roundToInt().coerceAtLeast(1), (end.y - at.origin.y).roundToInt().coerceAtLeast(1),
                ),
            )
        }
        when {
            model.crop != null -> drawCrop(model.cropRegion, area, at)
            model.perspective != null -> drawQuad(model, picture, area, at)
            model.liquify != null -> model.liquify?.touch?.let { t ->
                // The brush ring has the size the brush really has, at the touch point.
                val s = model.liquify ?: return@let
                val radius = s.size / view.zoom * area.first * at.scale
                val centre = at.screen(t.x, t.y)
                drawCircle(Color.White, radius, centre, style = Line(1.5f * density))
                drawCircle(Color(0x55000000), radius + 1.5f * density, centre, style = Line(1f * density))
            }
            cut != null -> {
                val box = draftBox ?: cut.spec.present.box.takeIf { cut.brush == CutBrush.BOX }
                if (box != null) {
                    val a = at.screen(box.left * area.first, box.top * area.second)
                    val b = at.screen(box.right * area.first, box.bottom * area.second)
                    drawRect(Color(0xFFFFD60A), a, Size(b.x - a.x, b.y - a.y), style = Line(2 * density))
                }
                if (trail.isNotEmpty() && cut.brush != CutBrush.BOX) {
                    val adds = cut.brush == CutBrush.RESTORE || cut.brush == CutBrush.SMART_KEEP
                    // The stored radius shrinks with zoom, so on screen it keeps one size.
                    val radius = cut.size * area.first * at.scale / view.zoom
                    drawTrail(trail, if (adds) Color(0x9922C55E) else Color(0x99EF4444), radius * 2)
                }
            }
            else -> {
                if (trail.isNotEmpty()) drawLiveStroke(model, trail, at)
                val layer = model.layer
                if (movable(model.panel) && layer != null && layer !is DrawLayer && layer !is ObscureLayer) {
                    drawSelection(corners(model, layer).map { at.screen(it.first, it.second) }, layer.locked)
                }
                snap?.let { found -> drawSnap(found, { x, y -> at.screen(x, y) }, density) }
            }
        }
    }
}

private fun strokeFor(model: PhotoModel, points: List<Float>): Stroke? {
    val document = model.committed ?: return null
    val short = min(document.width, document.height).toFloat()
    return if (model.panel == PhotoPanel.BLUR) Stroke(points, model.obscureSize * short)
    else Stroke(points, model.brushSize * short, model.brushColor, model.brush, model.brushOpacity)
}

/** The stroke for a drag: the finger's own path, or the shape between where it began and where it is now. */
private fun dragStroke(model: PhotoModel, trail: List<Offset>, at: Fit): Stroke? {
    val shaped = model.drawShape != com.mediastudio.image.studio.DrawShape.FREE && model.panel != PhotoPanel.BLUR &&
        model.brush != BrushKind.ERASER
    if (shaped) {
        if (trail.size < 2) return null
        val a = trail.first()
        val b = trail.last()
        val x0 = at.x(a)
        val y0 = at.y(a)
        val x1 = at.x(b)
        val y1 = at.y(b)
        val document = model.committed ?: return null
        val short = min(document.width, document.height).toFloat()
        if (!com.mediastudio.image.studio.ShapeDraw.big(x0, y0, x1, y1, short * 0.01f)) return null
        val points = com.mediastudio.image.studio.ShapeDraw.outline(model.drawShape, x0, y0, x1, y1)
        val closed = model.drawShape != com.mediastudio.image.studio.DrawShape.LINE &&
            model.drawShape != com.mediastudio.image.studio.DrawShape.ARROW
        return Stroke(
            points, model.brushSize * short, model.brushColor, model.brush, model.brushOpacity,
            sharp = true, fill = model.shapeFill && closed,
        )
    }
    val points = ArrayList<Float>(trail.size * 2)
    trail.forEach {
        points.add(at.x(it))
        points.add(at.y(it))
    }
    return strokeFor(model, points)
}

private fun paintStroke(model: PhotoModel, trail: List<Offset>, at: Fit) {
    val shape = model.drawShape
    if (shape != com.mediastudio.image.studio.DrawShape.FREE && model.panel == PhotoPanel.DRAW && model.brush != BrushKind.ERASER) {
        // A shape becomes an object of its own, so it can be moved and changed afterwards.
        val stroke = dragStroke(model, trail, at) ?: return
        val a = trail.first()
        val b = trail.last()
        model.addShape(shape, at.x(a), at.y(a), at.x(b), at.y(b), stroke.width)
        return
    }
    dragStroke(model, trail, at)?.let { model.paint(it) }
}

private fun DrawScope.drawLiveStroke(model: PhotoModel, trail: List<Offset>, at: Fit) {
    val stroke = dragStroke(model, trail, at) ?: return
    // Erasing and blurring show where the finger has been; the result appears on release.
    val shown = if (model.panel == PhotoPanel.BLUR || stroke.brush == BrushKind.ERASER) {
        stroke.copy(color = -1, brush = BrushKind.PEN, opacity = 0.45f)
    } else stroke
    drawIntoCanvas { canvas ->
        val native = canvas.nativeCanvas
        native.save()
        native.translate(at.origin.x, at.origin.y)
        native.scale(at.scale, at.scale)
        BrushPainter.paint(native, shown)
        native.restore()
    }
}

private fun DrawScope.drawTrail(trail: List<Offset>, color: Color, width: Float) {
    if (trail.size == 1) drawCircle(color, width / 2, trail[0])
    else for (i in 1 until trail.size) {
        drawLine(color, trail[i - 1], trail[i], width, androidx.compose.ui.graphics.StrokeCap.Round)
    }
}

private fun cutStroke(session: CutoutSession, points: List<Pair<Float, Float>>, zoom: Float): MaskEdit {
    val keep = session.brush == CutBrush.RESTORE || session.brush == CutBrush.SMART_KEEP
    val stroke = CutStroke(
        points.map { it.first.coerceIn(0f, 1f) to it.second.coerceIn(0f, 1f) }, session.size / zoom, keep,
    )
    return if (session.brush == CutBrush.SMART_KEEP || session.brush == CutBrush.SMART_REMOVE) MaskEdit.Hint(stroke)
    else MaskEdit.Paint(stroke)
}

private fun finishCutout(model: PhotoModel, points: List<Pair<Float, Float>>, box: SubjectBox?, zoom: Float) {
    val session = model.cutout ?: return
    if (session.brush == CutBrush.BOX) {
        // A new box starts a new selection.
        if (box == null || !box.isUsable) return
        session.spec = session.spec.push(CutoutSpec(box))
        session.showOriginal = false
    } else if (points.isNotEmpty()) {
        val edit = cutStroke(session, points, zoom)
        session.spec = session.spec.push(session.spec.present.copy(edits = session.spec.present.edits + edit))
    }
    model.refreshCutout()
}

private fun tapCutout(model: PhotoModel, x: Float, y: Float, zoom: Float) {
    val session = model.cutout ?: return
    if (x !in 0f..1f || y !in 0f..1f || session.brush == CutBrush.BOX) return
    if (session.brush == CutBrush.WAND) {
        // The wand removes an area that is visible and restores one that is already removed.
        val result = session.result
        val keep = result != null && (result.getPixel(
            (x * (result.width - 1)).roundToInt(), (y * (result.height - 1)).roundToInt(),
        ) ushr 24) < 128
        val edit = MaskEdit.Tap(x, y, session.tolerance, keep)
        session.spec = session.spec.push(session.spec.present.copy(edits = session.spec.present.edits + edit))
        model.refreshCutout()
    } else finishCutout(model, listOf(x to y), null, zoom)
}

private fun DrawScope.drawSelection(points: List<Offset>, locked: Boolean) {
    val d = 1.dp.toPx()
    for (i in 0..3) {
        drawLine(Color(0x66000000), points[i], points[(i + 1) % 4], 3 * d)
        drawLine(Color.White, points[i], points[(i + 1) % 4], 1.5f * d)
    }
    if (locked) return
    // Delete at the top left.
    drawCircle(Color(0xFFE5484D), 11 * d, points[0])
    val a = 4 * d
    drawLine(Color.White, points[0] + Offset(-a, -a), points[0] + Offset(a, a), 2 * d)
    drawLine(Color.White, points[0] + Offset(-a, a), points[0] + Offset(a, -a), 2 * d)
    // Size and rotation at the bottom right.
    drawCircle(Color.White, 11 * d, points[2])
    drawCircle(Ui.Accent, 7 * d, points[2])
}

private fun DrawScope.drawCrop(region: Region, area: Pair<Int, Int>, at: Fit) {
    val d = 1.dp.toPx()
    val a = at.screen(region.left * area.first, region.top * area.second)
    val b = at.screen(region.right * area.first, region.bottom * area.second)
    val start = at.origin
    val end = at.screen(area.first.toFloat(), area.second.toFloat())
    val shade = Color(0xAA000000)
    drawRect(shade, start, Size(end.x - start.x, a.y - start.y))
    drawRect(shade, Offset(start.x, b.y), Size(end.x - start.x, end.y - b.y))
    drawRect(shade, Offset(start.x, a.y), Size(a.x - start.x, b.y - a.y))
    drawRect(shade, Offset(b.x, a.y), Size(end.x - b.x, b.y - a.y))
    drawRect(Color.White, a, Size(b.x - a.x, b.y - a.y), style = Line(1.5f * d))
    for (i in 1..2) {
        val x = a.x + (b.x - a.x) * i / 3
        val y = a.y + (b.y - a.y) * i / 3
        drawLine(Color(0x66FFFFFF), Offset(x, a.y), Offset(x, b.y), d)
        drawLine(Color(0x66FFFFFF), Offset(a.x, y), Offset(b.x, y), d)
    }
    for (corner in listOf(a, Offset(b.x, a.y), b, Offset(a.x, b.y))) drawCircle(Color.White, 8 * d, corner)
}

/**
 * The picture itself is bent as the four corners are dragged, so what is shown is what the result
 * will look like. The white rectangle inside is the part that is kept.
 */
private fun DrawScope.drawQuad(model: PhotoModel, picture: Bitmap?, area: Pair<Int, Int>, at: Fit) {
    val d = 1.dp.toPx()
    val q = model.quad.p
    val points = (0..3).map { at.screen(q[it * 2] * area.first, q[it * 2 + 1] * area.second) }
    val valid = model.quad.isValid
    if (picture != null && valid) drawIntoCanvas { canvas ->
        val source = floatArrayOf(
            0f, 0f, picture.width.toFloat(), 0f, picture.width.toFloat(), picture.height.toFloat(), 0f, picture.height.toFloat(),
        )
        val target = FloatArray(8) { if (it % 2 == 0) points[it / 2].x else points[it / 2].y }
        val matrix = android.graphics.Matrix()
        if (matrix.setPolyToPoly(source, 0, target, 0, 4)) {
            canvas.nativeCanvas.drawBitmap(picture, matrix, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        }
    }
    val color = if (valid) Color.White else Color(0xFFE5484D)
    // The kept area: the whole picture until it is bent, then the largest upright rectangle inside it.
    val box = if (valid && !model.quad.isFull) PerspectiveFit.inscribed(model.quad) else null
    val a = if (box != null) at.screen(box.left * area.first, box.top * area.second) else at.origin
    val b = if (box != null) at.screen(box.right * area.first, box.bottom * area.second) else at.screen(area.first.toFloat(), area.second.toFloat())
    val dim = Color(0x99000000)
    drawRect(dim, Offset.Zero, Size(size.width, a.y))
    drawRect(dim, Offset(0f, b.y), Size(size.width, size.height - b.y))
    drawRect(dim, Offset(0f, a.y), Size(a.x, b.y - a.y))
    drawRect(dim, Offset(b.x, a.y), Size(size.width - b.x, b.y - a.y))
    // A 6 × 6 grid, a thin frame, heavy corner brackets and bars in the middle of each side.
    val faint = Color(0x88FFFFFF)
    for (i in 1..5) {
        val x = a.x + (b.x - a.x) * i / 6f
        val y = a.y + (b.y - a.y) * i / 6f
        drawLine(faint, Offset(x, a.y), Offset(x, b.y), 1f * d)
        drawLine(faint, Offset(a.x, y), Offset(b.x, y), 1f * d)
    }
    drawRect(Color.White, a, Size(b.x - a.x, b.y - a.y), style = Line(1f * d))
    val arm = 20 * d
    val heavy = 3.5f * d
    for ((cx, sx) in listOf(a.x to 1f, b.x to -1f)) for ((cy, sy) in listOf(a.y to 1f, b.y to -1f)) {
        drawLine(Color.White, Offset(cx - sx * heavy / 2, cy), Offset(cx + sx * arm, cy), heavy)
        drawLine(Color.White, Offset(cx, cy - sy * heavy / 2), Offset(cx, cy + sy * arm), heavy)
    }
    val midX = (a.x + b.x) / 2f
    val midY = (a.y + b.y) / 2f
    drawLine(Color.White, Offset(midX - 18 * d, a.y), Offset(midX + 18 * d, a.y), heavy)
    drawLine(Color.White, Offset(midX - 18 * d, b.y), Offset(midX + 18 * d, b.y), heavy)
    drawLine(Color.White, Offset(a.x, midY - 18 * d), Offset(a.x, midY + 18 * d), heavy)
    drawLine(Color.White, Offset(b.x, midY - 18 * d), Offset(b.x, midY + 18 * d), heavy)
    // The four corners of the picture, which can each be dragged.
    if (!model.quad.isFull) for (i in 0..3) drawLine(color, points[i], points[(i + 1) % 4], 1f * d)
    points.forEach {
        drawCircle(color, 9 * d, it)
        drawCircle(Ui.Accent, 5 * d, it)
    }
}

/** Resets a layer to the middle of the canvas, either fitting inside it or covering it. */
fun placed(model: PhotoModel, layer: Layer, document: PhotoDocument, cover: Boolean): Transform {
    val (w, h) = model.renderer.size(layer)
    val sx = document.width / (w * abs(layer.transform.stretchX).coerceAtLeast(0.01f))
    val sy = document.height / (h * abs(layer.transform.stretchY).coerceAtLeast(0.01f))
    return layer.transform.copy(
        x = document.width / 2f, y = document.height / 2f, rotation = 0f, scale = if (cover) max(sx, sy) else min(sx, sy),
    )
}
