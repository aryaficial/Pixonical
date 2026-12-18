package com.mediastudio.app.studio.collage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.R
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.Chip
import com.mediastudio.app.studio.ChipRow
import com.mediastudio.app.studio.ColorPicker
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.studio.EditorPanel
import com.mediastudio.app.studio.EditorTopBar
import com.mediastudio.app.studio.ExportPanel
import com.mediastudio.app.studio.StartCard
import com.mediastudio.app.studio.ToolEntry
import com.mediastudio.app.studio.ToolStrip
import com.mediastudio.app.studio.rememberMultiPicker
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.OptionChips
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import com.mediastudio.app.studio.video.ActionGrid
import com.mediastudio.app.studio.video.ActionRow
import com.mediastudio.app.studio.video.GridAction
import com.mediastudio.app.ui.ChoiceTiles
import com.mediastudio.app.ui.IconPicture
import com.mediastudio.app.ui.RatioShape
import com.mediastudio.app.ui.ShapeGlyph
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.image.collage.CellShape
import com.mediastudio.image.collage.CellShapes
import com.mediastudio.image.collage.CollageRenderer
import com.mediastudio.image.collage.FreeLayout
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.collage.CellView
import com.mediastudio.image.collage.CollageAspect
import com.mediastudio.image.collage.CollageBackground
import com.mediastudio.image.collage.CollageGeometry
import com.mediastudio.image.collage.CollageStyle
import com.mediastudio.image.collage.CollageTemplates
import com.mediastudio.image.collage.Template
import kotlin.math.max
import kotlin.math.roundToInt

private val PICTURES = listOf("image/*")

private val GRADIENTS = listOf(
    "Sunset" to CollageBackground(0xFFFFB199.toInt(), 0xFFFF0844.toInt()),
    "Ocean" to CollageBackground(0xFF74EBD5.toInt(), 0xFF3A6EA5.toInt()),
    "Mint" to CollageBackground(0xFFE0F7E9.toInt(), 0xFF8FD3B6.toInt()),
    "Peach" to CollageBackground(0xFFFFF1E6.toInt(), 0xFFF6B7A0.toInt()),
    "Dusk" to CollageBackground(0xFF8E7CC3.toInt(), 0xFF2B1B4D.toInt()),
    "Night" to CollageBackground(0xFF2C3E50.toInt(), 0xFF0B0F14.toInt()),
    "Paper" to CollageBackground(0xFFFFFFFF.toInt(), 0xFFE7E2D8.toInt()),
)

@Composable
fun CollageScreen(onClose: () -> Unit) {
    val model: CollageModel = viewModel()
    val pick = rememberMultiPicker { model.add(it) }
    if (model.committed.uris.isEmpty() && !model.history.canUndo && !model.busy) {
        Column(Modifier.fillMaxSize().background(Ui.Background)) {
            TopBar("Collage maker", onClose)
            Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    StartCard(R.drawable.ic_t_layers, "Choose pictures", "Pick 1 to 9 pictures, then choose a layout") {
                        model.replacing = -1
                        pick(PICTURES)
                    }
                    model.message?.let { Label(it, color = Ui.Red, size = 13) }
                }
            }
        }
    } else CollageWorkspace(model, pick, onClose)
    if (model.busy) Busy("Reading pictures")
}

@Composable
private fun CollageWorkspace(model: CollageModel, pick: (List<String>) -> Unit, onClose: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    fun close() {
        if (model.changed) leaving = true else onClose()
    }
    BackHandler {
        when {
            model.panel != null -> {
                model.commit()
                model.panel = null
            }
            model.selected >= 0 -> model.selected = -1
            else -> close()
        }
    }
    val state = model.state
    Column(Modifier.fillMaxSize().background(Ui.Stage)) {
        EditorTopBar(
            ::close, model.history.canUndo, model.history.canRedo, { model.undo() }, { model.redo() },
            { model.panel = CollagePanel.EXPORT }, state.uris.isNotEmpty(),
        )
        Box(Modifier.weight(1f).fillMaxWidth()) {
            CollageCanvas(model)
            model.message?.let { text ->
                Box(Modifier.align(Alignment.TopCenter).padding(10.dp)) {
                    Column(
                        Modifier.clip(Ui.Corner).background(Ui.Surface).border(1.dp, Ui.Line, Ui.Corner).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Label(text, color = Ui.Red, size = 13)
                        AppButton("Dismiss", { model.message = null })
                    }
                }
            }
        }
        val selected = model.selected
        if (selected in state.uris.indices && model.panel == null) {
            ToolStrip(
                buildList {
                    add(ToolEntry(R.drawable.ic_t_replace, "Replace") { model.replacing = selected; pick(PICTURES) })
                    add(ToolEntry(R.drawable.ic_t_trash, "Remove") { model.remove(selected) })
                    if (state.free) {
                        add(ToolEntry(R.drawable.ic_t_front, "Front") { model.toFront(selected) })
                        add(ToolEntry(R.drawable.ic_t_back, "Back") { model.toBack(selected) })
                        add(ToolEntry(R.drawable.ic_t_rotate, "Straighten") { model.changeItem(selected) { it.copy(rotation = 0f) } })
                    } else {
                        add(ToolEntry(R.drawable.ic_t_left, "Earlier", selected > 0) { model.move(selected, -1) })
                        add(ToolEntry(R.drawable.ic_t_right, "Later", selected < state.uris.lastIndex) { model.move(selected, 1) })
                        add(ToolEntry(R.drawable.ic_t_reset, "Reset zoom") { model.resetView(selected) })
                    }
                },
            )
        }
        when (model.panel) {
            CollagePanel.LAYOUT -> LayoutPanel(model)
            CollagePanel.PHOTOS -> PhotosPanel(model, pick)
            CollagePanel.STYLE -> StylePanel(model)
            CollagePanel.BACKGROUND -> BackgroundPanel(model)
            CollagePanel.RATIO -> RatioPanel(model)
            CollagePanel.CELLS -> OutlinePanel(model)
            CollagePanel.EXPORT -> CollageExportPanel(model)
            null -> ToolStrip(
                listOf(
                    ToolEntry(R.drawable.ic_t_layers, "Layout") { model.panel = CollagePanel.LAYOUT },
                    ToolEntry(R.drawable.ic_t_addphoto, "Photos") { model.panel = CollagePanel.PHOTOS },
                    ToolEntry(R.drawable.ic_t_gap, "Spacing", !state.free) { model.panel = CollagePanel.STYLE },
                    ToolEntry(R.drawable.ic_t_shape_circle, "Outline") { model.panel = CollagePanel.CELLS },
                    ToolEntry(R.drawable.ic_t_palette, "Background") { model.panel = CollagePanel.BACKGROUND },
                    ToolEntry(R.drawable.ic_t_ratio, "Canvas") { model.panel = CollagePanel.RATIO },
                )
            )
        }
    }
    if (leaving) {
        ConfirmDialog(
            "Leave without saving?", "The collage has not been exported. Your pictures are not affected.", "Leave",
            { leaving = false; onClose() }, { leaving = false },
        )
    }
}

/**
 * The collage itself. In a layout, tap a picture to select it, drag to move it inside its cell, pinch to zoom,
 * double tap to reset. In freestyle, drag a picture to move it and pinch or twist with two fingers to size and turn it.
 */
@Composable
private fun CollageCanvas(model: CollageModel) {
    val state = model.state
    val style = state.style
    val density = LocalDensity.current
    val slop = LocalViewConfiguration.current.touchSlop
    BoxWithConstraints(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        val ratio = style.aspect.ratio
        val fitW = if (maxWidth / maxHeight > ratio) maxHeight * ratio else maxWidth
        val fitH = fitW / ratio
        val wPx = with(density) { fitW.toPx() }.roundToInt().coerceAtLeast(1)
        val hPx = with(density) { fitH.toPx() }.roundToInt().coerceAtLeast(1)
        val template = state.template
        val cells = if (state.free) {
            FreeLayout.placed(state.items, wPx, hPx).map { c -> style.shape?.let { c.copy(shape = it) } ?: c }
        } else remember(template, style, wPx, hPx) { CollageGeometry.cells(template, style, wPx, hPx) }
        val bitmaps = state.uris.map { model.previews[it] }
        val images = bitmaps.map { it?.asImageBitmap() }
        val accent = Ui.Accent
        val stroke = with(density) { 3.dp.toPx() }
        // The latest state, read by the gesture code without restarting it.
        val latest by androidx.compose.runtime.rememberUpdatedState(state)
        val latestImages by androidx.compose.runtime.rememberUpdatedState(images)
        val latestCells by androidx.compose.runtime.rememberUpdatedState(cells)
        fun hit(x: Float, y: Float) =
            if (latest.free) FreeLayout.hit(latestCells, x, y) else CollageGeometry.hit(latestCells, x, y)
        Canvas(
            Modifier.size(fitW, fitH)
                .pointerInput(Unit) {
                    detectTapGestures(
                        onTap = { p ->
                            val found = hit(p.x, p.y)
                            model.selected = if (latest.free) found else if (found == model.selected) -1 else found
                        },
                        onDoubleTap = { p ->
                            val found = hit(p.x, p.y)
                            if (found >= 0) {
                                if (latest.free) model.changeItem(found) { it.copy(rotation = 0f) } else model.resetView(found)
                            }
                        },
                    )
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!latest.free) return@awaitEachGesture
                        val index = hit(down.position.x, down.position.y)
                        if (index < 0) return@awaitEachGesture
                        model.selected = index
                        var travelled = 0f
                        var started = false
                        do {
                            val event = awaitPointerEvent()
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val turn = event.calculateRotation()
                            travelled += pan.getDistance()
                            if (started || travelled > slop || zoom != 1f || turn != 0f) {
                                started = true
                                val item = latest.items.getOrNull(index)
                                if (item != null) {
                                    model.freeing(
                                        index,
                                        item.copy(
                                            cx = item.cx + pan.x / size.width, cy = item.cy + pan.y / size.height,
                                            width = item.width * zoom, rotation = item.rotation + turn,
                                        ),
                                    )
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (started) model.commit()
                    }
                }
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (latest.free) return@awaitEachGesture
                        val index = model.selected
                        if (index !in latestCells.indices || CollageGeometry.hit(latestCells, down.position.x, down.position.y) != index) return@awaitEachGesture
                        var travelled = 0f
                        var started = false
                        do {
                            val event = awaitPointerEvent()
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            travelled += pan.getDistance()
                            if (started || travelled > slop || zoom != 1f) {
                                started = true
                                val s = latest
                                val image = latestImages.getOrNull(index)
                                val view = s.views.getOrNull(index)
                                if (image != null && view != null) {
                                    val moved = CollageGeometry.dragged(view, image.width, image.height, latestCells[index], pan.x, pan.y)
                                    model.viewing(index, moved.copy(zoom = (moved.zoom * zoom)).normalised())
                                }
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (started) model.commit()
                    }
                },
        ) {
            drawIntoCanvas { c ->
                CollageRenderer.paint(
                    c.nativeCanvas, size.width.roundToInt(), size.height.roundToInt(), style, cells, state.views,
                    { i, _, _ -> bitmaps.getOrNull(i) }, tilted = state.free,
                )
            }
            val chosen = cells.getOrNull(model.selected)
            if (chosen != null) {
                val rect = android.graphics.RectF(chosen.left, chosen.top, chosen.right, chosen.bottom)
                val outline = CellShapes.path(chosen.shape, rect, CollageGeometry.radius(style, chosen)).asComposePath()
                rotate(chosen.rotation, Offset(rect.centerX(), rect.centerY())) {
                    drawPath(outline, accent, style = Stroke(stroke))
                }
            }
        }
    }
}

@Composable
private fun LayoutPanel(model: CollageModel) {
    val state = model.state
    val count = state.uris.size.coerceAtLeast(1)
    EditorPanel("Layout", { model.panel = null }, maxHeight = 330) {
        OptionChips(
            listOf(false, true), state.free, { model.free(it) }, { if (it) "Freestyle" else "Layouts" },
            icon = { if (it) R.drawable.ic_t_freestyle else R.drawable.ic_t_grid },
        )
        if (state.free) {
            Hint("Drag a picture to move it. Pinch or twist with two fingers to resize and turn it.")
            ActionRow(
                GridAction(R.drawable.ic_t_reorder, "Scatter again", enabled = state.uris.size > 1) { model.scatter() },
                GridAction(R.drawable.ic_t_front, "Bring front", enabled = model.selected in state.uris.indices) { model.toFront(model.selected) },
                GridAction(R.drawable.ic_t_back, "Send back", enabled = model.selected in state.uris.indices) { model.toBack(model.selected) },
                GridAction(R.drawable.ic_t_rotate, "Straighten", enabled = model.selected in state.uris.indices) {
                    model.changeItem(model.selected) { it.copy(rotation = 0f) }
                },
            )
            Label("Frame", size = 12, color = Ui.Muted)
            ChoiceTiles(
                CellShape.entries.toList(),
                state.items.getOrNull(model.selected)?.shape,
                { it.label }, { shape ->
                    if (model.selected in state.items.indices) model.changeItem(model.selected) { it.copy(shape = shape) }
                },
            ) { shape, on -> ShapeGlyph(shape, on) }
        } else {
            Hint("Layouts for $count picture${if (count == 1) "" else "s"}. Add or remove pictures to see others.")
            CollageTemplates.forCount(count).groupBy { it.group }.forEach { (group, list) ->
                Label(group, size = 12, color = Ui.Muted)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    list.forEach { t -> TemplateThumb(t, t.id == state.templateId) { model.template(t.id) } }
                }
            }
        }
    }
}

@Composable
private fun TemplateThumb(template: Template, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(Ui.Corner).clickable(onClickLabel = template.name, onClick = onClick).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        val line = if (selected) Ui.Accent else Ui.Line
        val fill = if (selected) Ui.Accent else Ui.Muted
        Canvas(Modifier.size(64.dp).border(if (selected) 2.dp else 1.dp, line, Ui.Corner).padding(5.dp)) {
            template.slots.forEach { s ->
                val gap = 2.dp.toPx()
                val rect = android.graphics.RectF(
                    s.x * size.width + gap, s.y * size.height + gap,
                    (s.x + s.w) * size.width - gap, (s.y + s.h) * size.height - gap,
                )
                val outline = CellShapes.path(s.shape, rect, 3.dp.toPx()).asComposePath()
                rotate(s.rotation, Offset(rect.centerX(), rect.centerY())) {
                    drawPath(outline, fill.copy(alpha = 0.75f))
                }
            }
        }
        Label(template.name, size = 10, color = if (selected) Ui.Text else Ui.Muted, maxLines = 1, modifier = Modifier.size(width = 72.dp, height = 14.dp))
    }
}

@Composable
private fun PhotosPanel(model: CollageModel, pick: (List<String>) -> Unit) {
    val state = model.state
    EditorPanel("Photos", { model.panel = null }, maxHeight = 260) {
        Hint("Tap a picture, then move or replace it. ${state.uris.size} of ${CollageTemplates.MAX} used.")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            state.uris.forEachIndexed { i, uri ->
                val bitmap = model.previews[uri]
                Box(
                    Modifier.size(62.dp).clip(Ui.Corner).background(Ui.Raised)
                        .border(if (i == model.selected) 3.dp else 1.dp, if (i == model.selected) Ui.Accent else Ui.Line, Ui.Corner)
                        .clickable(onClickLabel = state.names.getOrNull(i) ?: "Picture ${i + 1}") { model.selected = if (i == model.selected) -1 else i },
                ) {
                    if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    Box(Modifier.align(Alignment.TopStart).padding(3.dp).clip(Ui.Pill).background(Color(0xAA000000)).padding(horizontal = 6.dp)) {
                        Label("${i + 1}", size = 10, color = Color.White)
                    }
                }
            }
        }
        val selected = model.selected
        val on = selected in state.uris.indices
        ActionGrid(
            listOf(
                GridAction(R.drawable.ic_t_addphoto, "Add", enabled = state.uris.size < CollageTemplates.MAX) { model.replacing = -1; pick(PICTURES) },
                GridAction(R.drawable.ic_t_replace, "Replace", enabled = on) { model.replacing = selected; pick(PICTURES) },
                GridAction(R.drawable.ic_t_trash, "Remove", enabled = on) { model.remove(selected) },
                GridAction(R.drawable.ic_t_left, "Earlier", enabled = selected > 0) { model.move(selected, -1) },
                GridAction(R.drawable.ic_t_right, "Later", enabled = selected in 0 until state.uris.lastIndex) { model.move(selected, 1) },
                GridAction(R.drawable.ic_t_reorder, "Shuffle", enabled = state.uris.size > 1) { model.shuffle() },
            ),
            columns = 6,
        )
    }
}

@Composable
private fun OutlinePanel(model: CollageModel) {
    val style = model.state.style
    EditorPanel("Outline", { model.commit(); model.panel = null }, maxHeight = 260) {
        Hint("Draw every picture in one shape, or let each layout choose.")
        ChoiceTiles(
            listOf<CellShape?>(null) + CellShape.entries, style.shape, { it?.label ?: "Layout's own" }, { model.outline(it) },
        ) { shape, on -> if (shape == null) IconPicture(R.drawable.ic_t_original, on) else ShapeGlyph(shape, on) }
        SliderRow("Rounded corners", style.corner, { model.styling(style.copy(corner = it)) }, onDone = { model.commit() })
        ToggleRow("Soft shadows", style.shadow, { model.style(style.copy(shadow = it)) })
    }
}

@Composable
private fun StylePanel(model: CollageModel) {
    val style = model.state.style
    fun pct(v: Float, max: Float) = "${(v / max * 100).roundToInt()}%"
    EditorPanel("Spacing", { model.commit(); model.panel = null }, maxHeight = 240) {
        SliderRow(
            "Space between", style.gap, { model.styling(style.copy(gap = it)) }, 0f..CollageStyle.MAX_GAP,
            pct(style.gap, CollageStyle.MAX_GAP), onDone = { model.commit() },
        )
        SliderRow(
            "Edge margin", style.margin, { model.styling(style.copy(margin = it)) }, 0f..CollageStyle.MAX_MARGIN,
            pct(style.margin, CollageStyle.MAX_MARGIN), onDone = { model.commit() },
        )
        SliderRow("Rounded corners", style.corner, { model.styling(style.copy(corner = it)) }, onDone = { model.commit() })
    }
}

@Composable
private fun BackgroundPanel(model: CollageModel) {
    val bg = model.state.style.background
    EditorPanel("Background", { model.commit(); model.panel = null }, maxHeight = 240) {
        Label("Colour", size = 12, color = Ui.Muted)
        ColorPicker(
            bg.top.takeIf { bg.bottom == null },
            { model.styling(model.state.style.copy(background = CollageBackground(it))) },
            { model.commit() },
        )
        Label("Gradient", size = 12, color = Ui.Muted)
        ChipRow(GRADIENTS, GRADIENTS.firstOrNull { it.second == bg }, { it.first }) { model.background(it.second) }
    }
}

@Composable
private fun RatioPanel(model: CollageModel) {
    EditorPanel("Canvas", { model.panel = null }, maxHeight = 200) {
        Hint("The shape of the finished picture.")
        ChoiceTiles(
            CollageAspect.entries.toList(), model.state.style.aspect, { it.label }, { model.aspect(it) },
        ) { aspect, on ->
            val r = aspect.ratio
            RatioShape(if (r >= 1f) r else 1f, if (r >= 1f) 1f else 1f / r, on)
        }
    }
}

@Composable
private fun CollageExportPanel(model: CollageModel) {
    ExportPanel(
        model.services, CollageModel.TOOL, { model.panel = null }, "Save collage",
        model.committed.uris.isNotEmpty(), { model.export() },
    ) {
        OptionChips(
            listOf(ImageFormat.JPEG, ImageFormat.PNG, ImageFormat.WEBP), model.format, { model.format = it }, { it.label },
            title = "Format",
        )
        if (model.format.lossy) {
            SliderRow("Quality", model.quality, { model.quality = it }, 40f..100f, text = "${model.quality.toInt()}")
        }
        OptionChips(listOf(1080, 2048, 3000, 4096), model.longSide, { model.longSide = it }, { "$it px" }, title = "Longest side")
        TextInput("File name", model.name, { model.name = it }, numbersOnly = false, placeholder = "collage")
    }
}
