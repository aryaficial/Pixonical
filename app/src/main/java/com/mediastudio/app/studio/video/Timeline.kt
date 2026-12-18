package com.mediastudio.app.studio.video

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.Format
import com.mediastudio.image.studio.ImageLayer
import com.mediastudio.image.studio.StickerLayer
import com.mediastudio.image.studio.TextLayer
import com.mediastudio.video.timeline.AudioClip
import com.mediastudio.video.timeline.Overlay
import com.mediastudio.video.timeline.Placed
import com.mediastudio.video.timeline.TimelineMath
import com.mediastudio.video.timeline.VideoProject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

const val TIMELINE_HEIGHT = 172

private const val RULER = 20f
private const val VIDEO = 54f
private const val OVERLAY_ROW = 26f
private const val SOUND_ROW = 32f
private const val GAP = 4f

private enum class Kind { CLIP, OVERLAY, SOUND }

private enum class Part { BODY, LEFT, RIGHT, TRANSITION, ADD, RULER, NOTHING }

/** One block of the timeline; [top] and [height] are in pixels, before vertical scrolling. */
private class Item(val kind: Kind, val id: Int, val startUs: Long, val endUs: Long, val top: Float, val height: Float)

private class Hit(val part: Part, val item: Item? = null)

private enum class Mode { UNDECIDED, SCRUB, SCROLL, PINCH, MOVE, TRIM, LIFT }

/** Clips are drawn meeting in the middle of a transition. */
private fun spanOf(project: VideoProject, placed: Placed): Pair<Long, Long> {
    val next = project.timeline.getOrNull(placed.index + 1)
    return placed.startUs + placed.overlapUs / 2 to placed.endUs - (next?.overlapUs ?: 0) / 2
}

private fun layout(project: VideoProject, d: Float): List<Item> {
    val items = ArrayList<Item>()
    project.timeline.forEach { p ->
        val (start, end) = spanOf(project, p)
        items.add(Item(Kind.CLIP, p.clip.id, start, end, (RULER + GAP) * d, VIDEO * d))
    }
    var top = (RULER + VIDEO + GAP * 2) * d
    val overlayLanes = TimelineMath.lanes(project.overlays.map { it.startUs to it.endUs })
    project.overlays.forEachIndexed { i, o ->
        items.add(
            Item(Kind.OVERLAY, o.id, o.startUs, o.endUs, top + overlayLanes[i] * (OVERLAY_ROW + GAP) * d, OVERLAY_ROW * d)
        )
    }
    if (project.overlays.isNotEmpty()) top += ((overlayLanes.maxOrNull() ?: 0) + 1) * (OVERLAY_ROW + GAP) * d
    val soundLanes = TimelineMath.lanes(project.audio.map { it.startUs to it.endUs })
    project.audio.forEachIndexed { i, s ->
        items.add(
            Item(Kind.SOUND, s.id, s.startUs, s.endUs, top + soundLanes[i] * (SOUND_ROW + GAP) * d, SOUND_ROW * d)
        )
    }
    return items
}

private class View(val width: Float, val positionUs: Long, val pixelsPerSecond: Float) {
    fun x(timeUs: Long) = width / 2 + (timeUs - positionUs) / 1_000_000f * pixelsPerSecond
    fun time(x: Float) = positionUs + ((x - width / 2) / pixelsPerSecond * 1_000_000f).toLong()
    fun length(pixels: Float) = (pixels / pixelsPerSecond * 1_000_000f).toLong()
}

private fun hitTest(
    project: VideoProject, items: List<Item>, p: Offset, view: View, d: Float, scroll: Float, selected: Int?,
): Hit {
    if (p.y < RULER * d) return Hit(Part.RULER)
    // The video row stays put; the rows below it scroll.
    fun top(item: Item) = if (item.kind == Kind.CLIP) item.top else item.top - scroll
    fun inRow(item: Item) = p.y >= top(item) - 3 * d && p.y <= top(item) + item.height + 3 * d
    val chosen = items.firstOrNull { it.id == selected }
    if (chosen != null && inRow(chosen)) {
        val left = view.x(chosen.startUs)
        val right = view.x(chosen.endUs)
        // Short items keep a middle part that can still be grabbed.
        val inner = min(10f * d, (right - left) / 4)
        if (p.x >= left - 28 * d && p.x <= left + inner) return Hit(Part.LEFT, chosen)
        if (p.x >= right - inner && p.x <= right + 28 * d) return Hit(Part.RIGHT, chosen)
    }
    val videoMiddle = (RULER + GAP + VIDEO / 2) * d
    project.timeline.drop(1).forEach { placed ->
        val x = view.x(placed.startUs + placed.overlapUs / 2)
        if (abs(p.x - x) < 16 * d && abs(p.y - videoMiddle) < 18 * d) {
            return Hit(Part.TRANSITION, items.first { it.id == placed.clip.id })
        }
    }
    val end = view.x(project.durationUs)
    if (p.x >= end + 8 * d && p.x <= end + 62 * d && p.y <= (RULER + VIDEO + GAP) * d) return Hit(Part.ADD)
    val found = items.lastOrNull { inRow(it) && p.x >= view.x(it.startUs) && p.x <= view.x(it.endUs) }
    return if (found != null) Hit(Part.BODY, found) else Hit(Part.NOTHING)
}

/** Drags one edge of an item by [byUs]. */
private fun trimmed(base: VideoProject, item: Item, left: Boolean, byUs: Long): VideoProject {
    when (item.kind) {
        Kind.CLIP -> {
            val clip = base.clip(item.id) ?: return base
            val by = (byUs * clip.speed.toDouble()).toLong()
            val least = (VideoProject.MIN_CLIP_US * clip.speed).toLong()
            return when {
                // A still picture only has a length.
                !clip.media.isVideo -> base.trim(item.id, 0, clip.outUs - clip.inUs + if (left) -by else by)
                left -> base.trim(item.id, (clip.inUs + by).coerceIn(0, max(0, clip.outUs - least)), clip.outUs)
                else -> base.trim(item.id, clip.inUs, max(clip.inUs + least, clip.outUs + by))
            }
        }
        Kind.OVERLAY -> {
            val o = base.overlay(item.id) ?: return base
            return if (left) base.timeOverlay(item.id, o.startUs + byUs, o.endUs)
            else base.timeOverlay(item.id, o.startUs, o.endUs + byUs)
        }
        Kind.SOUND -> {
            val s = base.sound(item.id) ?: return base
            return if (left) base.trimAudioStart(item.id, s.startUs + byUs)
            else base.trimAudioEnd(item.id, s.endUs + byUs)
        }
    }
}

/**
 * The tracks of the project under a fixed playhead. Drag to move through the video, pinch to zoom,
 * drag the ends of the selected item to trim it, and press and hold an item to move it.
 */
@Composable
fun Timeline(model: VideoModel, onAdd: () -> Unit, modifier: Modifier = Modifier) {
    val position by model.preview.position.collectAsStateWithLifecycle()
    val add by rememberUpdatedState(onAdd)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    var scroll by remember { mutableFloatStateOf(0f) }
    /** Where a picked up clip is being held. */
    var held by remember { mutableStateOf<Offset?>(null) }
    val momentum = remember { arrayOfNulls<Job>(1) }
    val text = remember { Paint(Paint.ANTI_ALIAS_FLAG) }

    Canvas(
        modifier.fillMaxWidth().height(TIMELINE_HEIGHT.dp).background(Ui.Surface).clipToBounds()
            .semantics { contentDescription = "Timeline" }
            .pointerInput(model) {
                val d = 1.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    momentum[0]?.cancel()
                    model.commit()
                    val base = model.project
                    val items = layout(base, d)
                    val width = size.width.toFloat()
                    val basePosition = model.time
                    val view = View(width, basePosition, model.zoom * d)
                    val hit = hitTest(base, items, down.position, view, d, scroll, model.selected)
                    val scrollStart = scroll
                    val lowest = items.maxOfOrNull { it.top + it.height } ?: 0f
                    val most = max(0f, lowest + GAP * d - size.height)
                    var mode = Mode.UNDECIDED
                    if (hit.part == Part.LEFT || hit.part == Part.RIGHT) {
                        mode = Mode.TRIM
                        model.preview.pause()
                        model.anchor = basePosition
                    }
                    var holding = mode == Mode.UNDECIDED && hit.part == Part.BODY
                    var latest = down.uptimeMillis
                    var last = down.position
                    var speed = 0f
                    var moved = false
                    val marks = ArrayList<Long>().apply {
                        add(0L)
                        add(base.durationUs)
                        add(basePosition)
                        base.timeline.forEach { add(it.startUs) }
                    }

                    fun slide(item: Item, byUs: Long) {
                        val reach = view.length(8 * d)
                        val wanted = item.startUs + byUs
                        val atStart = TimelineMath.snap(wanted, marks, reach)
                        val atEnd = TimelineMath.snap(wanted + item.endUs - item.startUs, marks, reach)
                        val start = if (atStart != wanted) atStart else atEnd - (item.endUs - item.startUs)
                        model.adjust {
                            if (item.kind == Kind.OVERLAY) it.moveOverlay(item.id, start) else it.moveAudio(item.id, start)
                        }
                    }

                    while (true) {
                        val event = if (holding) {
                            val left = viewConfiguration.longPressTimeoutMillis - (latest - down.uptimeMillis)
                            withTimeoutOrNull(max(1L, left)) { awaitPointerEvent() }
                        } else awaitPointerEvent()
                        val item = hit.item
                        if (event == null) {
                            holding = false
                            if (item != null) {
                                mode = Mode.LIFT
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                model.preview.pause()
                                model.select(item.id)
                                model.anchor = basePosition
                                if (item.kind == Kind.CLIP) held = down.position
                            }
                            continue
                        }
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        latest = pressed[0].uptimeMillis
                        if (pressed.size > 1 && (mode == Mode.UNDECIDED || mode == Mode.SCRUB || mode == Mode.PINCH)) {
                            mode = Mode.PINCH
                            holding = false
                            model.zoom = (model.zoom * event.calculateZoom()).coerceIn(6f, 320f)
                            event.changes.forEach { it.consume() }
                            continue
                        }
                        val change = pressed[0]
                        change.consume()
                        val p = change.position
                        val total = p - down.position
                        if (mode == Mode.UNDECIDED && total.getDistance() > viewConfiguration.touchSlop) {
                            holding = false
                            mode = when {
                                item != null && item.kind != Kind.CLIP && item.id == model.selected -> Mode.MOVE
                                abs(total.y) > abs(total.x) && most > 0f -> Mode.SCROLL
                                else -> Mode.SCRUB
                            }
                            model.preview.pause()
                            if (mode == Mode.MOVE) model.anchor = basePosition
                        }
                        when (mode) {
                            Mode.SCRUB -> {
                                val dt = (change.uptimeMillis - change.previousUptimeMillis).coerceAtLeast(1)
                                speed = speed * 0.4f + (p.x - last.x) / dt * 0.6f
                                model.preview.seek(basePosition - view.length(total.x))
                            }
                            Mode.SCROLL -> scroll = (scrollStart - total.y).coerceIn(0f, most)
                            Mode.MOVE -> if (item != null) slide(item, view.length(total.x))
                            Mode.TRIM -> if (item != null && (moved || abs(total.x) > viewConfiguration.touchSlop / 2)) {
                                moved = true
                                val left = hit.part == Part.LEFT
                                var by = view.length(total.x)
                                if (item.kind != Kind.CLIP) {
                                    val edge = if (left) item.startUs else item.endUs
                                    by = TimelineMath.snap(edge + by, marks, view.length(8 * d)) - edge
                                }
                                val next = trimmed(base, item, left, by)
                                model.adjust { next }
                                val clip = next.placed(item.id)
                                if (clip != null) {
                                    // The edge that is not being dragged stays where it is on screen.
                                    if (left) {
                                        val before = base.placed(item.id)!!.clip.durationUs
                                        model.anchor = basePosition + clip.clip.durationUs - before
                                    }
                                    model.preview.seek(
                                        if (left) clip.startUs + clip.overlapUs + 1000 else clip.endUs - 1000
                                    )
                                } else {
                                    val o = next.overlay(item.id)
                                    if (o != null) model.preview.seek(if (left) o.startUs else o.endUs - 1000)
                                }
                            }
                            Mode.LIFT -> if (item != null) {
                                if (total.getDistance() > viewConfiguration.touchSlop) moved = true
                                if (item.kind == Kind.CLIP) held = p
                                else if (moved) slide(item, view.length(total.x))
                            }
                            else -> Unit
                        }
                        last = p
                    }

                    val item = hit.item
                    when (mode) {
                        Mode.UNDECIDED -> when (hit.part) {
                            Part.ADD -> add()
                            Part.TRANSITION -> {
                                model.select(item!!.id)
                                model.open(VideoPanel.TRANSITION)
                            }
                            Part.BODY -> model.select(if (model.selected == item!!.id) null else item.id)
                            Part.RULER -> model.preview.seek(view.time(down.position.x))
                            else -> model.select(null)
                        }
                        Mode.TRIM, Mode.MOVE -> model.commit()
                        Mode.LIFT -> {
                            val at = held
                            if (item != null && item.kind == Kind.CLIP && at != null && moved) {
                                val target = TimelineMath.dropIndex(base, item.id, view.time(at.x))
                                model.edit { it.move(item.id, target) }
                                model.committed.placed(item.id)?.let { model.preview.seek(it.startUs + it.overlapUs) }
                            } else model.commit()
                        }
                        Mode.SCRUB -> if (abs(speed) > 0.25f * d) {
                            var velocity = speed
                            momentum[0] = scope.launch {
                                while (abs(velocity) > 0.04f * d) {
                                    delay(16)
                                    model.preview.seek(model.time - view.length(velocity * 16))
                                    if (model.time <= 0 || model.time >= model.project.durationUs) break
                                    velocity *= 0.92f
                                }
                            }
                        }
                        else -> Unit
                    }
                    held = null
                    model.anchor = null
                }
            }
    ) {
        val d = 1.dp.toPx()
        val project = model.project
        val view = View(size.width, model.anchor ?: position, model.zoom * d)
        val items = layout(project, d)
        // Reading the version redraws the timeline when another thumbnail is ready.
        model.art.version
        ruler(view, text, d)

        clipRect(top = (RULER + VIDEO + GAP) * d + 1) {
            items.filter { it.kind != Kind.CLIP }.forEach { item ->
                val left = view.x(item.startUs)
                val right = view.x(item.endUs)
                val top = item.top - scroll
                if (right < 0 || left > size.width) return@forEach
                if (item.kind == Kind.OVERLAY) {
                    project.overlay(item.id)?.let { overlayBlock(it, left, right, top, item.height, text, d) }
                } else {
                    project.sound(item.id)?.let { soundBlock(model, it, view, left, right, top, item.height, text, d) }
                }
                if (item.id == model.selected) selection(left, right, top, item.height, d)
            }
        }

        items.filter { it.kind == Kind.CLIP }.forEach { item ->
            val left = view.x(item.startUs)
            val right = view.x(item.endUs)
            if (right < 0 || left > size.width) return@forEach
            val placed = project.placed(item.id) ?: return@forEach
            clipBlock(model, placed, view, left, right, item.top, item.height, text, d)
        }
        project.timeline.drop(1).forEach { placed ->
            val x = view.x(placed.startUs + placed.overlapUs / 2)
            if (x > -20 * d && x < size.width + 20 * d) {
                marker(x, (RULER + GAP + VIDEO / 2) * d, placed.clip.transition != null, d)
            }
        }
        items.firstOrNull { it.kind == Kind.CLIP && it.id == model.selected }?.let {
            selection(view.x(it.startUs), view.x(it.endUs), it.top, it.height, d)
        }

        // The button that adds more clips follows the last one.
        val end = view.x(project.durationUs) + 12 * d
        if (end < size.width) {
            val top = (RULER + GAP + 4) * d
            drawRoundRect(Ui.Accent, Offset(end, top), Size(46 * d, 46 * d), CornerRadius(12 * d))
            val cx = end + 23 * d
            val cy = top + 23 * d
            drawLine(Color.White, Offset(cx - 9 * d, cy), Offset(cx + 9 * d, cy), 2.5f * d)
            drawLine(Color.White, Offset(cx, cy - 9 * d), Offset(cx, cy + 9 * d), 2.5f * d)
        }

        // A picked up clip follows the finger, with a line where it would land.
        val at = held
        val moving = model.selected
        if (at != null && moving != null && project.placed(moving) != null) {
            val index = TimelineMath.dropIndex(project, moving, view.time(at.x))
            val others = project.timeline.filter { it.clip.id != moving }
            val line = view.x(others.getOrNull(index)?.startUs ?: project.durationUs)
            drawLine(
                Ui.Highlight, Offset(line, RULER * d), Offset(line, (RULER + VIDEO + GAP * 2) * d), 4 * d,
            )
            drawRoundRect(
                Ui.Accent.copy(alpha = 0.55f), Offset(at.x - 34 * d, at.y - 24 * d), Size(68 * d, 48 * d),
                CornerRadius(10 * d),
            )
        }

        // Beat marks run through every track, with a flag on the ruler.
        project.beats.forEach { t ->
            val bx = view.x(t)
            if (bx < -8 * d || bx > size.width + 8 * d) return@forEach
            drawLine(Ui.Highlight, Offset(bx, (RULER - 4) * d), Offset(bx, size.height), 1.5f * d)
            val flag = androidx.compose.ui.graphics.Path().apply {
                moveTo(bx - 5 * d, (RULER - 9) * d); lineTo(bx + 5 * d, (RULER - 9) * d); lineTo(bx, (RULER - 2) * d); close()
            }
            drawPath(flag, Ui.Highlight)
        }

        val centre = size.width / 2
        drawLine(Color.Black.copy(alpha = 0.35f), Offset(centre, 2 * d), Offset(centre, size.height), 4 * d)
        drawLine(Ui.Text, Offset(centre, 2 * d), Offset(centre, size.height), 2 * d)
        drawCircle(Ui.Text, 4 * d, Offset(centre, 4 * d))
    }
}

private fun DrawScope.write(text: String, x: Float, baseline: Float, paint: Paint, color: Color, points: Float) {
    paint.color = color.toArgb()
    paint.textSize = points * density
    drawIntoCanvas { it.nativeCanvas.drawText(text, x, baseline, paint) }
}

private fun DrawScope.ruler(view: View, paint: Paint, d: Float) {
    val step = TimelineMath.rulerStep(view.pixelsPerSecond, 64 * d)
    var time = max(0L, view.time(0f) / step * step)
    val until = view.time(size.width)
    while (time <= until) {
        val x = view.x(time)
        val label = if (step < 1_000_000) {
            "${Format.duration(time / 1000)}.${(time / 100_000) % 10}"
        } else Format.duration(time / 1000)
        write(label, x + 3 * d, 13 * d, paint, Ui.Muted, 9.5f)
        drawCircle(Ui.Line, 2 * d, Offset(view.x(time + step / 2), 9 * d))
        time += step
    }
}

private fun DrawScope.clipBlock(
    model: VideoModel, placed: Placed, view: View, left: Float, right: Float, top: Float, height: Float,
    paint: Paint, d: Float,
) {
    val clip = placed.clip
    val from = left + d
    val to = max(from + 1, right - d)
    clipRect(max(0f, from), top, min(size.width, to), top + height) {
        drawRect(Ui.Raised, Offset(from, top), Size(to - from, height))
        val tile = height
        var k = max(0, ((-left) / tile).toInt())
        val secondsPerTile = view.length(tile)
        val step = max(500_000L, (secondsPerTile * clip.speed.toDouble()).toLong())
        while (left + k * tile < min(right, size.width)) {
            val x = left + k * tile
            val time = placed.startUs + placed.overlapUs / 2 + view.length(k * tile)
            val source = placed.sourceUs(time) / step * step
            val picture = model.art.picture(clip.media, source)
            if (picture != null) {
                val side = min(picture.width, picture.height)
                drawImage(
                    picture.asImageBitmap(),
                    srcOffset = IntOffset((picture.width - side) / 2, (picture.height - side) / 2),
                    srcSize = IntSize(side, side),
                    dstOffset = IntOffset(x.roundToInt(), top.roundToInt()),
                    dstSize = IntSize(tile.roundToInt() + 1, height.roundToInt()),
                )
            }
            k++
        }
        val badges = buildList {
            add(Format.duration(clip.durationUs / 1000))
            if (clip.speed != 1f) add("${trimZeros(clip.speed)}×")
            if (clip.muted && clip.media.hasAudio) add("muted")
            if (clip.reversedFrom != null) add("reversed")
        }.joinToString("  ")
        paint.textSize = 10 * density
        val width = paint.measureText(badges)
        val x = max(from, 0f) + 4 * d
        drawRoundRect(
            Color.Black.copy(alpha = 0.55f), Offset(x, top + height - 17 * d), Size(width + 8 * d, 14 * d),
            CornerRadius(4 * d),
        )
        write(badges, x + 4 * d, top + height - 6.5f * d, paint, Color.White, 10f)
    }
}

fun trimZeros(value: Float): String =
    String.format(java.util.Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')

private fun DrawScope.overlayBlock(
    overlay: Overlay, left: Float, right: Float, top: Float, height: Float, paint: Paint, d: Float,
) {
    val (color, label) = when (val layer = overlay.layer) {
        is TextLayer -> Ui.Accent to layer.text.replace('\n', ' ')
        is StickerLayer -> Ui.Highlight to "Sticker"
        is ImageLayer -> Ui.Green to "Picture"
        else -> Ui.Line to "Layer"
    }
    val width = max(2 * d, right - left - d)
    drawRoundRect(color.copy(alpha = 0.85f), Offset(left, top), Size(width, height), CornerRadius(7 * d))
    clipRect(max(0f, left), max(0f, top), max(0f, min(size.width, left + width - 4 * d)), top + height) {
        write(label.take(60), max(left, 0f) + 7 * d, top + height / 2 + 4 * d, paint, Color.White, 11f)
    }
}

private fun DrawScope.soundBlock(
    model: VideoModel, sound: AudioClip, view: View, left: Float, right: Float, top: Float, height: Float,
    paint: Paint, d: Float,
) {
    val width = max(2 * d, right - left - d)
    val color = if (sound.muted) Ui.Line else Ui.Green
    drawRoundRect(color.copy(alpha = 0.28f), Offset(left, top), Size(width, height), CornerRadius(7 * d))
    val outline = model.art.outline(sound.uri, sound.sourceUs)
    if (outline != null && outline.isNotEmpty() && sound.sourceUs > 0) {
        var x = max(left + 2 * d, 0f)
        val stop = min(left + width - 2 * d, size.width)
        while (x < stop) {
            val source = sound.inUs + ((view.time(x) - sound.startUs) * sound.speed.toDouble()).toLong()
            val index = (source.toDouble() / sound.sourceUs * outline.size).toInt().coerceIn(0, outline.size - 1)
            val half = max(d * 0.5f, outline[index] * (height / 2 - 3 * d))
            drawLine(color, Offset(x, top + height / 2 - half), Offset(x, top + height / 2 + half), 1.6f * d)
            x += 3 * d
        }
    }
    clipRect(max(0f, left), max(0f, top), max(0f, min(size.width, left + width - 4 * d)), top + height) {
        write(sound.name.take(60), max(left, 0f) + 6 * d, top + 11 * d, paint, Ui.Text, 9.5f)
    }
}

private fun DrawScope.selection(left: Float, right: Float, top: Float, height: Float, d: Float) {
    drawRoundRect(
        Ui.Accent, Offset(left, top), Size(max(1f, right - left), height), CornerRadius(7 * d),
        style = Stroke(2.5f * d),
    )
    for (x in listOf(left - 13 * d, right)) {
        drawRoundRect(Ui.Accent, Offset(x, top), Size(13 * d, height), CornerRadius(5 * d))
        drawLine(
            Color.White, Offset(x + 6.5f * d, top + height * 0.3f), Offset(x + 6.5f * d, top + height * 0.7f), 2 * d,
        )
    }
}

/** The mark between two clips, filled when a transition is set. */
private fun DrawScope.marker(x: Float, y: Float, set: Boolean, d: Float) {
    val side = 20 * d
    drawRoundRect(
        if (set) Ui.Accent else Color.White, Offset(x - side / 2, y - side / 2), Size(side, side), CornerRadius(6 * d),
    )
    val ink = if (set) Color.White else Color.Black
    drawLine(ink, Offset(x - 5 * d, y - 5 * d), Offset(x + 5 * d, y + 5 * d), 1.8f * d)
    drawLine(ink, Offset(x - 5 * d, y + 5 * d), Offset(x + 5 * d, y - 5 * d), 1.8f * d)
}
