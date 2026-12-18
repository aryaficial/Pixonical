package com.mediastudio.app.studio.audio

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Ui
import com.mediastudio.audio.PlacedPiece
import com.mediastudio.core.Format
import com.mediastudio.video.timeline.TimelineMath
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlinx.coroutines.withTimeoutOrNull

// Layout, in dp. Like the video editor the playhead stays in the middle and the timeline moves under it, so
// the very beginning and end of every clip can always be brought to the middle and reached comfortably.
private const val HEADER = 48f
private const val RULER = 30f
private const val LANE = 76f
private const val SPACE = 6f
private const val GRAB = 30f
private const val MIN_CHIP = 34f

private val LAYERS = listOf(
    Color(0xFFEE7FA3), Color(0xFF6EDBA7), Color(0xFFA68CF5), Color(0xFFF2B54E), Color(0xFF5FAEF7), Color(0xFFF08A63),
)

private enum class Touch { NONE, PAN, SELECT, START, END, PINCH, MOVE }

/** The colour of a layer. */
fun layerColour(track: Int): Color = LAYERS[track % LAYERS.size]

/**
 * The audio workspace: a multitrack timeline built like the video editor's. Every layer is a lane with its own
 * header (number, on/off); every clip is a coloured block holding its waveform. The playhead stays in the
 * middle: drag the timeline to scrub, or play and watch it travel. Tap a clip to select it; drag its white
 * handles to trim, or drag the clip to move it in time or onto another layer. Pinch to zoom, touch and hold to
 * select a stretch. The last row adds another layer.
 */
@Composable
fun AudioTimeline(model: AudioModel, onAddLayer: () -> Unit, modifier: Modifier = Modifier) {
    val text = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val scroll = remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current.density
    // While playing, the picture moves every frame between the player's position reports.
    var shown by remember { mutableLongStateOf(model.position) }
    LaunchedEffect(model.position, model.playing) {
        shown = model.position
        if (model.playing) {
            val begin = withFrameNanos { it }
            val base = model.position
            while (true) {
                val now = withFrameNanos { it }
                shown = (base + (now - begin) / 1000).coerceIn(0, model.project.durationUs)
            }
        }
    }
    Canvas(
        modifier.clipToBounds().semantics { contentDescription = "Audio timeline" }
            .onSizeChanged { model.viewWidth = it.width / density }
            .pointerInput(model) {
                val d = 1.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val total = model.project.durationUs
                    if (total <= 0) return@awaitEachGesture
                    val width = size.width.toFloat()
                    val height = size.height.toFloat()
                    val x0 = HEADER * d
                    val centre = x0 + (width - x0) / 2
                    val ruler = RULER * d
                    val laneH = (LANE + SPACE) * d
                    fun pps() = model.scale * d
                    fun time(x: Float) = model.position + ((x - centre) / pps() * 1_000_000f).toLong()
                    fun place(t: Long) = centre + (t - model.position) / 1_000_000f * pps()
                    fun laneAt(y: Float) = floor((y + scroll.floatValue - ruler) / laneH).toInt()
                    val layers = model.project.trackCount
                    val effectLane = layers + 1
                    fun maxScroll(): Float {
                        val lanes = layers + 1 + (if (model.project.effects.isEmpty()) 0 else 1)
                        return max(0f, ruler + lanes * laneH + 8 * d - height)
                    }
                    val selection = model.range
                    val first = down.position.x
                    val firstY = down.position.y
                    val firstTime = time(first)

                    // Sound effects sit in their own lane: touching one picks it, dragging moves it.
                    if (model.project.effects.isNotEmpty() && laneAt(firstY) == effectLane && first >= x0) {
                        val minTime = (MIN_CHIP * d / pps() * 1_000_000f).toLong()
                        val hit = model.project.effects.lastOrNull { firstTime >= it.startUs && firstTime <= it.startUs + max(it.lengthUs, minTime) }
                        if (hit != null) {
                            val offset = firstTime - hit.startUs
                            var moved = false
                            model.pickEffect(hit.id)
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                event.changes.forEach { it.consume() }
                                val x = pressed[0].position.x
                                if (!moved && abs(x - first) > viewConfiguration.touchSlop) {
                                    moved = true
                                    model.pause()
                                }
                                if (moved) model.adjust { it.moveEffect(hit.id, time(x) - offset) }
                            }
                            if (moved) model.commit()
                            return@awaitEachGesture
                        }
                    }

                    // The chosen clip has handles at both ends: dragging one trims it.
                    val chosenPiece = model.project.placed(model.selected)
                    val inChosenLane = chosenPiece != null && laneAt(firstY) == chosenPiece.piece.track && firstY > ruler && first >= x0
                    if (chosenPiece != null && selection == null && inChosenLane) {
                        val startX = place(chosenPiece.startUs)
                        val endX = place(chosenPiece.endUs)
                        val id = chosenPiece.piece.id
                        val nearStart = abs(startX - first) < GRAB * d
                        val nearEnd = abs(endX - first) < GRAB * d
                        if (nearStart || nearEnd) {
                            val useStart = if (nearStart && nearEnd) abs(startX - first) < abs(endX - first) else nearStart
                            val grabbed = (if (useStart) chosenPiece.startUs else chosenPiece.endUs) - firstTime
                            model.pause()
                            var moved = false
                            while (true) {
                                val event = awaitPointerEvent()
                                val pressed = event.changes.filter { it.pressed }
                                if (pressed.isEmpty()) break
                                event.changes.forEach { it.consume() }
                                val x = pressed[0].position.x
                                if (!moved && abs(x - first) > viewConfiguration.touchSlop) moved = true
                                if (moved) {
                                    // Near the edge of the screen the timeline follows the finger.
                                    val step = (4_000_000L / max(model.scale, 1f)).toLong().coerceAtLeast(20_000L)
                                    if (x > width - 22 * d) model.setTimelinePosition((model.position + step).coerceAtMost(total))
                                    if (x < x0 + 22 * d) model.setTimelinePosition((model.position - step).coerceAtLeast(0L))
                                    val target = time(x) + grabbed
                                    val edge = if (useStart) chosenPiece.startUs else chosenPiece.endUs
                                    val delta = target - edge
                                    model.adjust { if (useStart) it.trimStartBy(id, delta) else it.trimEndBy(id, delta) }
                                }
                            }
                            if (moved) model.commit()
                            return@awaitEachGesture
                        }
                    }
                    val onChosen = chosenPiece != null && selection == null && inChosenLane &&
                        firstTime >= chosenPiece.startUs && firstTime < chosenPiece.endUs
                    var touch = Touch.NONE
                    var fixed = firstTime
                    if (selection != null && first >= x0) {
                        if (abs(place(selection.first) - first) < 22 * d) {
                            touch = Touch.START
                            fixed = selection.second
                        } else if (abs(place(selection.second) - first) < 22 * d) {
                            touch = Touch.END
                            fixed = selection.first
                        }
                    }
                    if (touch == Touch.NONE) {
                        // Holding still turns the touch into a selection; moving at once scrolls or drags instead.
                        val outcome = withTimeoutOrNull<Int>(viewConfiguration.longPressTimeoutMillis) {
                            while (true) {
                                val event = awaitPointerEvent()
                                val held = event.changes.filter { it.pressed }
                                if (held.isEmpty()) return@withTimeoutOrNull 2
                                val p = held[0].position
                                if (held.size > 1 || abs(p.x - first) > viewConfiguration.touchSlop ||
                                    abs(p.y - firstY) > viewConfiguration.touchSlop
                                ) return@withTimeoutOrNull 1
                                event.changes.forEach { it.consume() }
                            }
                            @Suppress("UNREACHABLE_CODE") 0
                        }
                        if (outcome == 2) {
                            tap(model, first, firstY, firstTime, laneAt(firstY), x0, ruler, onAddLayer)
                            return@awaitEachGesture
                        }
                        if (outcome == null && first >= x0 && firstY > ruler) {
                            touch = Touch.SELECT
                            fixed = firstTime.coerceIn(0, total)
                            model.pause()
                            model.range = fixed to fixed
                        }
                    }
                    var lastX = first
                    var lastY = firstY
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) break
                        event.changes.forEach { it.consume() }
                        if (pressed.size > 1) {
                            // A second finger turns the gesture into zooming; a selection or move just begun is undone.
                            if (touch == Touch.SELECT) model.range = selection
                            if (touch == Touch.MOVE) {
                                model.dragId = null
                                model.dragShift = 0
                            }
                            touch = Touch.PINCH
                            val zoom = event.calculateZoom()
                            if (!zoom.isNaN() && zoom > 0f) model.scale = (model.scale * zoom).coerceIn(AudioModel.MIN_SCALE, AudioModel.MAX_SCALE)
                            continue
                        }
                        if (touch == Touch.PINCH) continue
                        val x = pressed[0].position.x
                        val y = pressed[0].position.y
                        if (touch == Touch.NONE) {
                            touch = if (onChosen) Touch.MOVE else Touch.PAN
                            if (touch == Touch.MOVE) {
                                model.pause()
                                model.dragId = chosenPiece!!.piece.id
                                model.dragTrack = chosenPiece.piece.track
                            }
                        }
                        when (touch) {
                            Touch.MOVE -> {
                                // At the edge of the screen the timeline carries on, so a clip can go further.
                                val step = (4_000_000L / max(model.scale, 1f)).toLong().coerceAtLeast(20_000L)
                                if (x > width - 22 * d) model.setTimelinePosition((model.position + step).coerceAtMost(total))
                                if (x < x0 + 22 * d) model.setTimelinePosition((model.position - step).coerceAtLeast(0L))
                                model.dragShift = time(x) - firstTime
                                model.dragTrack = laneAt(y).coerceIn(0, layers)
                            }
                            Touch.PAN -> {
                                // Dragging the timeline scrubs: the sound under the middle line is what is heard.
                                val moved = -((x - lastX) / pps() * 1_000_000f).toLong()
                                model.seek((model.position + moved).coerceIn(0, total))
                                scroll.floatValue = (scroll.floatValue - (y - lastY)).coerceIn(0f, maxScroll())
                                lastX = x
                                lastY = y
                            }
                            else -> {
                                val step = (2_000_000L / max(model.scale, 1f)).toLong().coerceAtLeast(10_000L)
                                if (x > width - 14 * d) model.setTimelinePosition((model.position + step).coerceAtMost(total))
                                if (x < x0 + 14 * d) model.setTimelinePosition((model.position - step).coerceAtLeast(0L))
                                val now = time(x).coerceIn(0, total)
                                model.range = min(fixed, now) to max(fixed, now)
                            }
                        }
                    }
                    when (touch) {
                        Touch.MOVE -> model.dropDragged()
                        Touch.NONE -> tap(model, first, firstY, firstTime, laneAt(firstY), x0, ruler, onAddLayer)
                        Touch.PAN, Touch.PINCH -> Unit
                        else -> {
                            model.dragId = null
                            val chosen = model.range
                            if (chosen != null && chosen.second - chosen.first < 50_000) model.range = null
                        }
                    }
                }
            }
    ) {
        val d = 1.dp.toPx()
        val project = model.project
        val total = project.durationUs
        if (total <= 0) return@Canvas
        model.art.version
        val pos = shown
        val x0 = HEADER * d
        val centre = x0 + (size.width - x0) / 2
        val pps = model.scale * d
        val ruler = RULER * d
        val laneH = (LANE + SPACE) * d
        val layers = project.trackCount
        val dragging = model.dragId != null
        val lanes = layers + 1
        val maxScroll = max(0f, ruler + (lanes + (if (project.effects.isEmpty()) 0 else 1)) * laneH + 8 * d - size.height)
        val scrollY = scroll.floatValue.coerceIn(0f, maxScroll)
        fun x(t: Long) = centre + (t - pos) / 1_000_000f * pps
        fun top(lane: Int) = ruler + lane * laneH - scrollY
        fun time(px: Float) = pos + ((px - centre) / pps * 1_000_000f).toLong()

        clipRect(left = x0) {
            // Lanes.
            for (lane in 0 until lanes) {
                val y = top(lane)
                if (y > size.height || y + laneH < ruler) continue
                if (lane == layers) {
                    drawRoundRect(
                        Ui.Accent.copy(alpha = if (dragging && model.dragTrack == lane) 0.95f else 0.35f), Offset(x0 + 8 * d, y + 3 * d),
                        Size(size.width - x0 - 16 * d, LANE * d - 6 * d), CornerRadius(12 * d),
                        style = Stroke(1.5f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10 * d, 8 * d))),
                    )
                    text.color = Ui.Muted.toArgb()
                    text.textSize = 13 * density
                    text.textAlign = Paint.Align.CENTER
                    val label = if (dragging) "Drop here for a new layer" else "+  Add audio layer"
                    drawIntoCanvas { it.nativeCanvas.drawText(label, (x0 + size.width) / 2, y + LANE * d / 2 + 5 * d, text) }
                    text.textAlign = Paint.Align.LEFT
                    continue
                }
                val tint = layerColour(lane)
                drawRect(
                    if (dragging && model.dragTrack == lane) tint.copy(alpha = 0.16f) else Ui.Surface.copy(alpha = 0.5f),
                    Offset(x0, y), Size(size.width - x0, LANE * d),
                )
            }
            // Before the start and after the end of the sound.
            val begin = x(0)
            val end = x(total)
            val shade = Color.Black.copy(alpha = 0.35f)
            if (begin > x0) drawRect(shade, Offset(x0, ruler), Size(begin - x0, size.height - ruler))
            if (end < size.width) drawRect(shade, Offset(end, ruler), Size(size.width - end, size.height - ruler))

            // Ruler.
            drawRect(Ui.Stage, Offset(x0, 0f), Size(size.width - x0, ruler))
            val step = TimelineMath.rulerStep(pps, 64 * d)
            text.textSize = 10 * density
            text.color = Ui.Muted.toArgb()
            val span = ((size.width - x0) / pps * 1_000_000f).toLong()
            var mark = max(0L, pos - span / 2 - step) / step * step
            while (mark <= pos + span / 2 + step) {
                val label = if (step < 1_000_000) "${Format.duration(mark / 1000)}.${(mark / 100_000) % 10}" else Format.duration(mark / 1000)
                val at = x(mark)
                drawIntoCanvas { it.nativeCanvas.drawText(label, at + 3 * d, 13 * d, text) }
                drawLine(Ui.Line, Offset(at, 16 * d), Offset(at, ruler), d)
                for (k in 1 until 5) {
                    val minor = x(mark + step * k / 5)
                    drawLine(Ui.Line, Offset(minor, ruler - 5 * d), Offset(minor, ruler), d)
                }
                mark += step
            }
            drawLine(Ui.Line, Offset(x0, ruler), Offset(size.width, ruler), d)

            fun clip(placed: PlacedPiece, begin: Long, lane: Int, lifted: Boolean) {
                val piece = placed.piece
                val a = x(begin)
                val b = x(begin + piece.durationUs)
                val y = top(lane) + 4 * d
                val h = (LANE - 8) * d
                if (b < x0 - 30 * d || a > size.width + 30 * d || y > size.height || y + h < ruler) return
                val tint = layerColour(piece.track)
                val off = project.isMuted(piece.track)
                val chosen = piece.id == model.selected
                val width = max(d, b - a)
                drawRoundRect(tint.copy(alpha = if (lifted) 0.55f else if (off) 0.12f else 0.30f), Offset(a, y), Size(width, h), CornerRadius(8 * d))
                val fadeIn = (piece.fadeInUs / 1_000_000f * pps).coerceAtMost(width)
                val fadeOut = (piece.fadeOutUs / 1_000_000f * pps).coerceAtMost(width)
                if (fadeIn > 2 * d) drawPath(
                    Path().apply { moveTo(a, y + h); lineTo(a + fadeIn, y + 18 * d); lineTo(a, y + 18 * d); close() },
                    Color.Black.copy(alpha = 0.25f),
                )
                if (fadeOut > 2 * d) drawPath(
                    Path().apply { moveTo(b, y + h); lineTo(b - fadeOut, y + 18 * d); lineTo(b, y + 18 * d); close() },
                    Color.Black.copy(alpha = 0.25f),
                )
                val outline = model.art.outline(piece.source.uri, piece.source.durationUs)
                val waveTop = y + 18 * d
                val waveH = h - 22 * d
                val middle = waveTop + waveH / 2
                if (outline != null && outline.isNotEmpty() && piece.source.durationUs > 0) {
                    var px = max(a + 2 * d, x0 - 10 * d)
                    val stop = min(b - 2 * d, size.width)
                    val bar = 3 * d
                    val shift = begin - placed.startUs
                    while (px < stop) {
                        val t0 = time(px) - shift
                        val t1 = time(px + bar) - shift
                        val i0 = (placed.sourceUs(t0).toDouble() / piece.source.durationUs * outline.size).toInt().coerceIn(0, outline.size - 1)
                        val i1 = (placed.sourceUs(t1).toDouble() / piece.source.durationUs * outline.size).toInt().coerceIn(i0, outline.size - 1)
                        var peak = 0f
                        for (i in i0..i1) peak = max(peak, outline[i])
                        val local = t0 - placed.startUs
                        var gain = piece.volume
                        if (local < piece.fadeInUs) gain *= max(0L, local).toFloat() / piece.fadeInUs
                        val remaining = piece.durationUs - local
                        if (remaining < piece.fadeOutUs) gain *= max(0L, remaining).toFloat() / piece.fadeOutUs
                        val loud = peak * gain
                        val half = max(d * 0.6f, min(1f, loud) * waveH / 2)
                        drawLine(
                            if (off) tint.copy(alpha = 0.35f) else if (loud > 1f) Ui.Warning else tint,
                            Offset(px, middle - half), Offset(px, middle + half), 2 * d,
                        )
                        px += bar
                    }
                }
                val label = piece.source.name
                if (width > 40 * d) {
                    text.color = Ui.Text.toArgb()
                    text.textSize = 11 * density
                    val from = max(a, x0)
                    val fits = text.breakText(label, true, min(b, size.width) - from - 14 * d, null)
                    if (fits > 0) drawIntoCanvas { it.nativeCanvas.drawText(label.take(fits), from + 8 * d, y + 13 * d, text) }
                }
                if (chosen || lifted) {
                    drawRoundRect(Color.White, Offset(a, y), Size(width, h), CornerRadius(8 * d), style = Stroke(2 * d))
                }
                if (chosen && !lifted) {
                    // Wide, rounded handles on the clip edges: outside the clip when it is narrow so they stay reachable.
                    val narrow = width < 64 * d
                    for ((edge, outward) in listOf(a to -1f, b to 1f)) {
                        val w = 18 * d
                        val left = if (narrow) (if (outward < 0) edge - w else edge) else (if (outward < 0) edge - 3 * d else edge - w + 3 * d)
                        drawRoundRect(Color.White, Offset(left, y + 4 * d), Size(w, h - 8 * d), CornerRadius(8 * d))
                        val cx = left + w / 2
                        drawLine(Ui.Background, Offset(cx - 2.5f * d, y + h / 2 - 9 * d), Offset(cx - 2.5f * d, y + h / 2 + 9 * d), 2 * d)
                        drawLine(Ui.Background, Offset(cx + 2.5f * d, y + h / 2 - 9 * d), Offset(cx + 2.5f * d, y + h / 2 + 9 * d), 2 * d)
                    }
                }
            }
            project.timeline.forEach { placed ->
                if (placed.piece.id != model.dragId) clip(placed, placed.startUs, placed.piece.track, false)
            }
            model.dragId?.let { id ->
                project.placed(id)?.let { placed ->
                    val landing = project.placement(id, model.dragTrack, placed.startUs + model.dragShift)
                    val y = top(model.dragTrack) + 4 * d
                    drawRoundRect(
                        Color.White.copy(alpha = 0.7f), Offset(x(landing), y),
                        Size(max(d, x(landing + placed.piece.durationUs) - x(landing)), (LANE - 8) * d),
                        CornerRadius(8 * d), style = Stroke(1.5f * d, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8 * d, 6 * d))),
                    )
                    clip(placed, placed.startUs + model.dragShift, model.dragTrack, true)
                }
            }

            // The sound effects lane.
            if (project.effects.isNotEmpty()) {
                val y = top(layers + 1)
                drawRect(Ui.Surface.copy(alpha = 0.5f), Offset(x0, y), Size(size.width - x0, 40 * d))
                project.effects.forEach { fx ->
                    val a = x(fx.startUs)
                    val b = max(x(fx.endUs), a + MIN_CHIP * d)
                    if (b < x0 || a > size.width) return@forEach
                    val chosen = fx.id == model.selectedEffect
                    drawRoundRect(if (chosen) Ui.Highlight else Ui.AccentSoft, Offset(a, y + 4 * d), Size(b - a, 32 * d), CornerRadius(8 * d))
                    drawRoundRect(Ui.Accent, Offset(a, y + 4 * d), Size(b - a, 32 * d), CornerRadius(8 * d), style = Stroke(if (chosen) 2 * d else d))
                    text.color = Ui.Text.toArgb()
                    text.textSize = 11 * density
                    val fits = text.breakText(fx.name, true, b - a - 10 * d, null)
                    if (fits > 0) drawIntoCanvas { it.nativeCanvas.drawText(fx.name.take(fits), a + 5 * d, y + 24 * d, text) }
                }
            }

            model.range?.let { (from, to) ->
                val a = x(from)
                val b = x(to)
                drawRect(Ui.Highlight.copy(alpha = 0.22f), Offset(a, ruler), Size(b - a, size.height - ruler))
                for (edge in listOf(a, b)) {
                    drawLine(Ui.Highlight, Offset(edge, ruler), Offset(edge, size.height), 2 * d)
                    drawRoundRect(Ui.Highlight, Offset(edge - 7 * d, ruler + 8 * d), Size(14 * d, 36 * d), CornerRadius(7 * d))
                }
            }

            val current = model.currentBeat
            project.beats.forEachIndexed { i, t ->
                val bx = x(t)
                if (bx < x0 - 10 * d || bx > size.width + 10 * d) return@forEachIndexed
                val on = i == current
                val colour = if (on) Ui.Accent else Ui.Highlight
                drawLine(colour, Offset(bx, 16 * d), Offset(bx, size.height), if (on) 2.5f * d else 1.2f * d)
                val flag = Path().apply { moveTo(bx - 5 * d, 14 * d); lineTo(bx + 5 * d, 14 * d); lineTo(bx, 22 * d); close() }
                drawPath(flag, colour)
            }

            // The playhead: always in the middle, across every layer.
            drawLine(Color.White, Offset(centre, ruler - 6 * d), Offset(centre, size.height), 2 * d)
            drawPath(
                Path().apply { moveTo(centre - 7 * d, 4 * d); lineTo(centre + 7 * d, 4 * d); lineTo(centre, ruler - 2 * d); close() },
                Color.White,
            )
        }

        // Layer headers, over the left edge: the layer number and its on/off switch.
        drawRect(Ui.Stage, Offset(0f, 0f), Size(x0, size.height))
        for (lane in 0 until layers) {
            val y = top(lane)
            if (y > size.height || y + laneH < ruler) continue
            val tint = layerColour(lane)
            val off = project.isMuted(lane)
            drawRoundRect(tint.copy(alpha = if (off) 0.35f else 0.95f), Offset(5 * d, y + 4 * d), Size((HEADER - 10) * d, 26 * d), CornerRadius(9 * d))
            text.color = Ui.Background.toArgb()
            text.textSize = 13 * density
            text.textAlign = Paint.Align.CENTER
            drawIntoCanvas { it.nativeCanvas.drawText("${lane + 1}", HEADER * d / 2, y + 22 * d, text) }
            text.textAlign = Paint.Align.LEFT
            // Speaker.
            val cx = HEADER * d / 2 - 3 * d
            val cy = y + 52 * d
            val ink = if (off) Ui.Muted else Ui.Text
            drawPath(
                Path().apply {
                    moveTo(cx - 7 * d, cy - 3.5f * d); lineTo(cx - 3 * d, cy - 3.5f * d); lineTo(cx + 2 * d, cy - 8 * d)
                    lineTo(cx + 2 * d, cy + 8 * d); lineTo(cx - 3 * d, cy + 3.5f * d); lineTo(cx - 7 * d, cy + 3.5f * d); close()
                },
                ink,
            )
            if (off) drawLine(Ui.Red, Offset(cx - 8 * d, cy + 9 * d), Offset(cx + 10 * d, cy - 9 * d), 2 * d)
            else {
                drawArc(ink, -40f, 80f, false, Offset(cx - 2 * d, cy - 6 * d), Size(12 * d, 12 * d), style = Stroke(1.8f * d))
            }
        }
        drawLine(Ui.Line, Offset(x0, 0f), Offset(x0, size.height), d)
    }
}

/** A plain touch: ruler seeks, header switches a layer, the last row adds a layer, a clip is picked. */
private fun tap(
    model: AudioModel, x: Float, y: Float, timeUs: Long, lane: Int, headerEnd: Float, ruler: Float, onAddLayer: () -> Unit,
) {
    val layers = model.project.trackCount
    when {
        y < ruler -> if (x >= headerEnd) model.seek(timeUs.coerceIn(0, model.project.durationUs))
        x < headerEnd -> if (lane in 0 until layers) model.toggleMute(lane)
        lane == layers -> onAddLayer()
        else -> {
            val hit = model.project.timeline.firstOrNull { it.piece.track == lane && timeUs >= it.startUs && timeUs < it.endUs }
            model.selected = hit?.piece?.id
            if (hit != null) model.selectedEffect = null
        }
    }
}
