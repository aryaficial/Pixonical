package com.mediastudio.app.studio.video

import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.Snapping
import com.mediastudio.app.studio.drawSnap
import com.mediastudio.app.studio.photo.layerName
import com.mediastudio.core.Box as GuideBox
import com.mediastudio.core.GuideTarget
import com.mediastudio.core.SmartGuides
import com.mediastudio.core.Snap
import com.mediastudio.app.ui.Ui
import com.mediastudio.image.studio.Layer
import com.mediastudio.video.timeline.Overlay
import com.mediastudio.video.timeline.VideoPreview
import com.mediastudio.video.timeline.VideoProject
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/** The surface the preview draws on. */
@Composable
private fun Screen(preview: VideoPreview, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            SurfaceView(context).apply {
                holder.addCallback(object : SurfaceHolder.Callback {
                    private var attached = false
                    override fun surfaceCreated(holder: SurfaceHolder) = Unit

                    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                        if (attached) preview.resize(width, height)
                        else preview.attach(holder.surface, width, height)
                        attached = true
                    }

                    override fun surfaceDestroyed(holder: SurfaceHolder) {
                        attached = false
                        preview.detach()
                    }
                })
            }
        },
        modifier = modifier,
    )
}

private enum class Grab { NONE, MOVE, HANDLE, DELETE, FRAME }

private fun corners(model: VideoModel, layer: Layer, toView: Float): List<Offset> {
    val (w, h) = model.measure.size(layer)
    val t = layer.transform
    return listOf(-w / 2 to -h / 2, w / 2 to -h / 2, w / 2 to h / 2, -w / 2 to h / 2).map { (x, y) ->
        val (cx, cy) = t.toCanvas(x, y)
        Offset(cx * toView, cy * toView)
    }
}

/** Guides for moving [moving]: the frame, plus every other overlay showing at [now]. */
private fun guidesFor(model: VideoModel, moving: Overlay, now: Long, threshold: Float): SmartGuides {
    val targets = model.project.overlaysAt(now).filter { it.id != moving.id }.map { other ->
        GuideTarget(GuideBox.of(corners(model, other.layer, 1f).map { it.x to it.y }), layerName(other.layer))
    }
    return SmartGuides(
        VideoProject.REFERENCE, model.project.referenceHeight, targets, threshold,
        enabled = Snapping.enabled, showDistances = Snapping.distances,
    )
}

private fun contains(model: VideoModel, overlay: Overlay, x: Float, y: Float): Boolean {
    val (w, h) = model.measure.size(overlay.layer)
    val (lx, ly) = overlay.layer.transform.toLocal(x, y)
    return abs(lx) <= w / 2 && abs(ly) <= h / 2
}

/**
 * The video itself with direct handling on top: tap to play or to pick an overlay, drag and pinch
 * to place it, and in the crop and position tool drag and pinch the clip.
 */
@Composable
fun VideoStage(model: VideoModel, modifier: Modifier = Modifier) {
    val position by model.preview.position.collectAsStateWithLifecycle()
    val preparing by model.preview.preparing.collectAsStateWithLifecycle()
    val project = model.project
    var snap by remember { mutableStateOf<Snap?>(null) }
    Snapping.load(androidx.compose.ui.platform.LocalContext.current)
    Box(modifier.background(Ui.Stage).padding(8.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(project.ratio)) {
            Screen(model.preview, Modifier.fillMaxSize())
            Canvas(
                Modifier.fillMaxSize().semantics { contentDescription = "Video preview" }.pointerInput(model) {
                    val d = 1.dp.toPx()
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val toView = size.width / VideoProject.REFERENCE
                        val x = down.position.x / toView
                        val y = down.position.y / toView
                        val now = model.time
                        val playing = model.preview.playing.value
                        val framing = model.panel == VideoPanel.FRAMING
                        val chosen = model.overlay?.takeIf { !playing && now >= it.startUs && now < it.endUs }
                        var overlay: Overlay? = null
                        var grab = Grab.NONE
                        if (framing) grab = Grab.FRAME
                        else if (chosen != null) {
                            val points = corners(model, chosen.layer, toView)
                            when {
                                (points[0] - down.position).getDistance() < 24 * d -> grab = Grab.DELETE
                                (points[2] - down.position).getDistance() < 28 * d -> {
                                    grab = Grab.HANDLE
                                    overlay = chosen
                                }
                                contains(model, chosen, x, y) -> {
                                    grab = Grab.MOVE
                                    overlay = chosen
                                }
                            }
                        }
                        val under = if (framing || playing) null
                        else model.project.overlaysAt(now).lastOrNull { contains(model, it, x, y) }
                        if (grab == Grab.NONE && under != null) {
                            grab = Grab.MOVE
                            overlay = under
                        }
                        val clip = model.clip
                        var moved = false
                        var pinching = false
                        var zoom = 1f
                        var turn = 0f
                        var shift = Offset.Zero
                        var pinched: Overlay? = null
                        while (true) {
                            val event = awaitPointerEvent()
                            val pressed = event.changes.filter { it.pressed }
                            if (pressed.isEmpty()) break
                            event.changes.forEach { it.consume() }
                            if (pressed.size > 1) {
                                if (!pinching) {
                                    pinching = true
                                    // Whatever one finger already did is kept as the starting point.
                                    model.commit()
                                    pinched = model.overlay
                                }
                                zoom *= event.calculateZoom()
                                turn += event.calculateRotation()
                                shift += event.calculatePan()
                                moved = true
                                if (framing) {
                                    val base = model.committed.clip(clip?.id) ?: continue
                                    val f = base.framing
                                    model.adjust {
                                        it.update(
                                            base.copy(
                                                framing = f.copy(
                                                    scale = (f.scale * zoom).coerceIn(0.2f, 5f),
                                                    x = (f.x + shift.x / size.width).coerceIn(-1f, 1f),
                                                    y = (f.y + shift.y / size.height).coerceIn(-1f, 1f),
                                                )
                                            )
                                        )
                                    }
                                } else {
                                    val base = pinched ?: continue
                                    val t = base.layer.transform
                                    val next = t.copy(
                                        x = t.x + shift.x / toView, y = t.y + shift.y / toView,
                                        scale = (t.scale * zoom).coerceIn(0.05f, 20f), rotation = t.rotation + turn,
                                    )
                                    model.adjust { it.update(base.copy(layer = base.layer.update(transform = next))) }
                                }
                                continue
                            }
                            if (pinching) continue
                            val p = pressed[0].position
                            val total = p - down.position
                            if (!moved && total.getDistance() < viewConfiguration.touchSlop) continue
                            if (!moved && grab != Grab.NONE) {
                                model.preview.pause()
                                overlay?.let { model.select(it.id) }
                            }
                            moved = true
                            when (grab) {
                                Grab.FRAME -> {
                                    val base = model.committed.clip(clip?.id) ?: continue
                                    val f = base.framing
                                    model.adjust {
                                        it.update(
                                            base.copy(
                                                framing = f.copy(
                                                    x = (f.x + total.x / size.width).coerceIn(-1f, 1f),
                                                    y = (f.y + total.y / size.height).coerceIn(-1f, 1f),
                                                )
                                            )
                                        )
                                    }
                                }
                                Grab.MOVE -> {
                                    val base = overlay ?: continue
                                    val t = base.layer.transform
                                    var nx = t.x + total.x / toView
                                    var ny = t.y + total.y / toView
                                    // Centres, edges, other overlays and equal spacing attract.
                                    val dx = nx - t.x
                                    val dy = ny - t.y
                                    val box = GuideBox.of(corners(model, base.layer, toView).map { (it.x / toView + dx) to (it.y / toView + dy) })
                                    val found = guidesFor(model, base, now, 8 * d / toView).move(box)
                                    nx += found.dx
                                    ny += found.dy
                                    snap = found.takeIf { it.lines.isNotEmpty() || it.measures.isNotEmpty() }
                                    model.adjust {
                                        it.update(base.copy(layer = base.layer.update(transform = t.copy(x = nx, y = ny))))
                                    }
                                }
                                Grab.HANDLE -> {
                                    val base = overlay ?: continue
                                    val t = base.layer.transform
                                    val centre = Offset(t.x * toView, t.y * toView)
                                    val before = down.position - centre
                                    val after = p - centre
                                    val factor = hypot(after.x, after.y) / hypot(before.x, before.y).coerceAtLeast(1f)
                                    val guides = guidesFor(model, base, now, 8 * d / toView)
                                    // Level and 45 degree angles attract.
                                    val (angle, angleHint) = guides.angle(
                                        t.rotation + Math.toDegrees((atan2(after.y, after.x) - atan2(before.y, before.x)).toDouble()).toFloat()
                                    )
                                    var scale = (t.scale * factor).coerceIn(0.05f, 20f)
                                    fun footprint(s: Float) = GuideBox.of(
                                        corners(model, base.layer.update(transform = t.copy(scale = s, rotation = angle)), toView)
                                            .map { it.x / toView to it.y / toView }
                                    )
                                    val grown = footprint(scale)
                                    val sized = guides.scale(t.x, t.y, grown.width / 2, grown.height / 2)
                                    scale = (scale * sized.factor).coerceIn(0.05f, 20f)
                                    snap = Snap(
                                        lines = sized.lines, measures = guides.measures(footprint(scale)),
                                        hints = sized.hints + listOfNotNull(angleHint),
                                    )
                                    val next = t.copy(scale = scale, rotation = angle)
                                    model.adjust { it.update(base.copy(layer = base.layer.update(transform = next))) }
                                }
                                else -> Unit
                            }
                        }
                        snap = null
                        when {
                            moved -> model.commit()
                            grab == Grab.DELETE -> model.delete()
                            framing -> model.preview.toggle()
                            under != null -> model.select(under.id)
                            grab != Grab.NONE -> Unit
                            model.overlay != null && !playing -> model.select(null)
                            else -> model.preview.toggle()
                        }
                    }
                }
            ) {
                val d = 1.dp.toPx()
                snap?.let { found ->
                    val k = size.width / VideoProject.REFERENCE
                    drawSnap(found, { x, y -> Offset(x * k, y * k) }, d)
                }
                val overlay = model.overlay ?: return@Canvas
                if (position < overlay.startUs || position >= overlay.endUs) return@Canvas
                val toView = size.width / VideoProject.REFERENCE
                val points = corners(model, overlay.layer, toView)
                for (i in 0..3) {
                    drawLine(Color.White, points[i], points[(i + 1) % 4], 3.5f * d)
                    drawLine(Ui.Accent, points[i], points[(i + 1) % 4], 1.5f * d)
                }
                // Delete, top left.
                val a = points[0]
                drawCircle(Ui.Red, 12 * d, a)
                val k = 4.5f * d
                drawLine(Color.White, a - Offset(k, k), a + Offset(k, k), 2 * d)
                drawLine(Color.White, a - Offset(k, -k), a + Offset(k, -k), 2 * d)
                // Size and angle, bottom right.
                val b = points[2]
                drawCircle(Color.White, 12 * d, b)
                drawCircle(Ui.Accent, 12 * d, b, style = Stroke(2 * d))
                val angle = Math.toRadians(45.0)
                val reach = Offset((cos(angle) * 5 * d).toFloat(), (sin(angle) * 5 * d).toFloat())
                drawLine(Ui.Accent, b - reach, b + reach, 2.5f * d)
            }
        }
        if (preparing) Busy("Preparing sound")
    }
}
