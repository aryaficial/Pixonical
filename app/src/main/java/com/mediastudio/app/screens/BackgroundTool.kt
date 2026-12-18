package com.mediastudio.app.screens

import com.mediastudio.app.ui.IconButton
import com.mediastudio.app.R
import com.mediastudio.app.studio.video.IconAction
import androidx.compose.foundation.layout.fillMaxWidth
import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke as LineStyle
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Editor
import com.mediastudio.app.ui.OptionChips
import com.mediastudio.app.ui.Panel
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import com.mediastudio.app.ui.Advanced
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Card
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.FittedBox
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.Strip
import com.mediastudio.app.ui.Swatches
import com.mediastudio.app.ui.ToolModel
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.Viewport
import com.mediastudio.app.ui.checkerboard
import com.mediastudio.app.ui.editorGestures
import com.mediastudio.app.ui.perFile
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.SourceFile
import com.mediastudio.core.Undo
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.bg.BackgroundRemover
import com.mediastudio.image.bg.CutoutSpec
import com.mediastudio.image.bg.MaskEdit
import com.mediastudio.image.bg.RefineParams
import com.mediastudio.image.bg.Stroke
import com.mediastudio.image.bg.SubjectBox
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Brush(val label: String, val icon: Int) {
    BOX("Box", R.drawable.ic_t_freecrop), ERASE("Erase", R.drawable.ic_t_cutout),
    RESTORE("Restore", R.drawable.ic_t_restore), WAND("Magic tap", R.drawable.ic_t_star),
    SMART("Smart brush", R.drawable.ic_t_draw),
}

/** Nothing removed yet: the picture as it is, ready for any tool. */
private val UNTOUCHED = CutoutSpec(auto = false)

private enum class View(val label: String) { RESULT("Result"), ORIGINAL("Original"), MASK("Mask") }

/** The loaded picture and its latest preview. */
private class CutoutSession {
    var remover by mutableStateOf<BackgroundRemover?>(null)
    var original by mutableStateOf<Bitmap?>(null)
    var result by mutableStateOf<Bitmap?>(null)
    var working by mutableStateOf(false)
    var problem by mutableStateOf<String?>(null)
    var closed = false
        private set

    fun close() {
        closed = true
        val old = remover ?: return
        remover = null
        CoroutineScope(Dispatchers.Default).launch { old.release() }
    }
}

private val BACKDROPS = listOf(
    0, 0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFFE9ECEF.toInt(), 0xFF2563EB.toInt(),
    0xFF16A34A.toInt(), 0xFFDC2626.toInt(), 0xFFFACC15.toInt(),
)

private suspend fun JobContext.saveCutout(
    model: ToolModel, file: SourceFile, remover: BackgroundRemover, spec: CutoutSpec, params: RefineParams,
    backdrop: Int, format: ImageFormat,
) {
    var result = remover.export(spec, params, progress)
    if (backdrop != 0) {
        val filled = ImageCodec.flatten(result, backdrop)
        if (filled !== result) result.recycle()
        result = filled
    }
    progress.stage("Saving ${format.label}")
    val output = newOutput("${Format.baseName(file.name)}-cutout.${format.extension}")
    output.outputStream().buffered().use { ImageCodec.encode(result, format, 95, it) }
    note("${result.width} × ${result.height} · ${Format.bytes(output.length())}")
    result.recycle()
}

@Composable
fun backgroundTool(model: ToolModel, files: List<SourceFile>): Editor {
    var backdrop by model.state("backdrop") { 0 }
    var format by model.state("format") { ImageFormat.PNG }
    var edge by model.state("edge") { RefineParams().edge }
    var smoothing by model.state("smoothing") { RefineParams().smoothing }
    var cleanup by model.state("cleanup") { RefineParams().cleanup }
    var colorFix by model.state("colorFix") { RefineParams().decontaminate }
    val params = RefineParams(edge, smoothing, cleanup, colorFix)
    val formats = if (backdrop == 0) listOf(ImageFormat.PNG, ImageFormat.WEBP_LOSSLESS)
    else listOf(ImageFormat.PNG, ImageFormat.WEBP_LOSSLESS, ImageFormat.JPEG)
    val saveAs = if (format in formats) format else ImageFormat.PNG
    val color = backdrop
    val services = model.services

    val backdropPanel = Panel(R.drawable.ic_t_palette, "Backdrop") {
        OptionChips(listOf(0), backdrop, { backdrop = 0 }, { "Transparent" })
        Swatches(BACKDROPS.drop(1), backdrop) { backdrop = it }
    }
    val refinePanel = Panel(R.drawable.ic_t_adjust, "Refine") {
        SliderRow("Edge position (tighter ↔ looser)", edge, { edge = it })
        SliderRow("Edge softness", smoothing, { smoothing = it })
        SliderRow("Remove specks and fill gaps", cleanup, { cleanup = it })
        SliderRow("Remove background colour fringe", colorFix, { colorFix = it })
        OptionChips(formats, saveAs, { format = it }, { it.label })
        Hint(
            "This uses on-device image analysis, not AI. Hair, glass and subjects coloured like their " +
                "background need touching up with Erase and Restore."
        )
    }

    if (files.size > 1) {
        val context = LocalContext.current.applicationContext
        return Editor(
            panels = listOf(
                Panel(R.drawable.ic_t_batch, "Batch") {
                    Hint(
                        "Several pictures are cut out automatically. This works best on plain backgrounds. " +
                            "For accurate results, open one picture at a time and draw a box around the subject."
                    )
                },
                backdropPanel, refinePanel,
            ),
            action = perFile("Remove backgrounds") { item ->
                progress.stage("Opening picture")
                val decoded = ImageCodec.decode(context, item.uri, services.device.maxImagePixels())
                val remover = BackgroundRemover(decoded.bitmap, services.settings.current.processingMode)
                try {
                    saveCutout(model, item, remover, CutoutSpec(), params, color, saveAs)
                } finally {
                    remover.release()
                    decoded.bitmap.recycle()
                }
            },
        )
    }

    val file = files.first()
    var history by model.state("spec:${file.uri}") { Undo(UNTOUCHED) }
    var brush by model.state("brush") { Brush.BOX }
    var keep by model.state("keep") { false }
    var size by model.state("size") { 0.025f }
    var tolerance by model.state("tolerance") { 0.35f }
    var view by model.state("view") { View.RESULT }
    val session = model.resource("cutout", file.uri.toString(), { CutoutSession() }, { it.close() })
    val spec = history.present
    val context = LocalContext.current.applicationContext

    LaunchedEffect(session) {
        if (session.remover != null) return@LaunchedEffect
        session.working = true
        try {
            val decoded = ImageCodec.decode(context, file.uri, services.device.maxImagePixels())
            val mode = services.settings.current.processingMode
            val remover = withContext(Dispatchers.Default) { BackgroundRemover(decoded.bitmap, mode) }
            session.original = withContext(Dispatchers.Default) {
                Bitmap.createScaledBitmap(decoded.bitmap, remover.previewWidth, remover.previewHeight, true)
            }
            if (session.closed) remover.release() else session.remover = remover
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            session.problem = Errors.describe(e)
            session.working = false
        }
    }
    val remover = session.remover
    LaunchedEffect(remover, spec, params) {
        val engine = remover ?: return@LaunchedEffect
        delay(120)
        session.working = true
        session.problem = null
        try {
            session.result = engine.preview(spec, params)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            session.result = null
            session.problem = Errors.describe(e)
        }
        session.working = false
    }

    val result = session.result
    val mask by produceState<Bitmap?>(null, result, view) {
        val source = result
        if (view != View.MASK || source == null) return@produceState
        value = withContext(Dispatchers.Default) {
            val pixels = IntArray(source.width * source.height)
            source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            for (i in pixels.indices) {
                val a = pixels[i] ushr 24
                pixels[i] = (255 shl 24) or (a shl 16) or (a shl 8) or a
            }
            Bitmap.createBitmap(pixels, source.width, source.height, Bitmap.Config.ARGB_8888)
        }
    }

    val viewport = model.resource("viewport", file.uri.toString(), { Viewport() }, {})
    var trail by remember { mutableStateOf<List<Offset>>(emptyList()) }
    var boxStart by remember { mutableStateOf(Offset.Zero) }
    var draft by remember { mutableStateOf<SubjectBox?>(null) }

    val stage: @Composable BoxScope.() -> Unit = {
        val original = session.original
        if (original == null) {
            if (session.problem == null) Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Hint("Opening picture…")
                Box(Modifier.width(160.dp)) { ProgressBar(null) }
            }
        } else {
            val shown = when (view) {
                View.ORIGINAL -> original
                View.MASK -> mask
                View.RESULT -> result
            } ?: original
            val image = remember(shown) { shown.asImageBitmap() }
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            FittedBox(original.width, original.height, maxHeight = this.maxHeight.value.toInt()) {
                Box(
                    Modifier.fillMaxSize().pointerInput(file.uri, brush, keep, size, tolerance) {
                        val w = this.size.width.toFloat()
                        val h = this.size.height.toFloat()
                        fun x(p: Offset) = (p.x / w).coerceIn(0f, 1f)
                        fun y(p: Offset) = (p.y / h).coerceIn(0f, 1f)
                        editorGestures(
                            viewport,
                            onStart = { p ->
                                if (brush == Brush.BOX) boxStart = p
                                else if (brush != Brush.WAND) trail = listOf(p)
                            },
                            onDrag = { p ->
                                if (brush == Brush.BOX) {
                                    draft = SubjectBox(
                                        min(x(boxStart), x(p)), min(y(boxStart), y(p)),
                                        max(x(boxStart), x(p)), max(y(boxStart), y(p)),
                                    )
                                } else if (brush != Brush.WAND) trail = trail + p
                            },
                            onEnd = {
                                if (brush == Brush.BOX) {
                                    draft?.takeIf { it.isUsable }?.let {
                                        // A new box starts a new selection.
                                        history = history.push(CutoutSpec(it))
                                        view = View.RESULT
                                    }
                                } else if (trail.isNotEmpty()) {
                                    val adds = brush == Brush.RESTORE || (brush == Brush.SMART && keep)
                                    // The radius is relative to the picture width; zooming in gives a finer brush.
                                    val stroke = Stroke(trail.map { x(it) to y(it) }, size / viewport.zoom, adds)
                                    val edit = if (brush == Brush.SMART) MaskEdit.Hint(stroke) else MaskEdit.Paint(stroke)
                                    history = history.push(history.present.copy(edits = history.present.edits + edit))
                                }
                                draft = null
                                trail = emptyList()
                            },
                            onCancel = {
                                draft = null
                                trail = emptyList()
                            },
                            onTap = { p ->
                                if (brush == Brush.WAND) {
                                    val edit = MaskEdit.Tap(x(p), y(p), tolerance, keep)
                                    history = history.push(history.present.copy(edits = history.present.edits + edit))
                                } else if (brush != Brush.BOX) {
                                    val adds = brush == Brush.RESTORE || (brush == Brush.SMART && keep)
                                    val stroke = Stroke(listOf(x(p) to y(p)), size / viewport.zoom, adds)
                                    val edit = if (brush == Brush.SMART) MaskEdit.Hint(stroke) else MaskEdit.Paint(stroke)
                                    history = history.push(history.present.copy(edits = history.present.edits + edit))
                                }
                            },
                        )
                    }
                ) {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            scaleX = viewport.zoom
                            scaleY = viewport.zoom
                            translationX = viewport.offset.x
                            translationY = viewport.offset.y
                            transformOrigin = TransformOrigin(0f, 0f)
                        }
                    ) {
                        if (view == View.RESULT) {
                            if (color == 0) Canvas(Modifier.fillMaxSize()) { checkerboard() }
                            else Box(Modifier.fillMaxSize().background(Color(color)))
                        }
                        Image(image, "Cut-out preview", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
                        Canvas(Modifier.fillMaxSize()) {
                            val box = draft ?: spec.box.takeIf { brush == Brush.BOX && view == View.ORIGINAL }
                            if (box != null) {
                                drawRect(
                                    Color(0xFFFFD60A), Offset(box.left * this.size.width, box.top * this.size.height),
                                    Size(
                                        (box.right - box.left) * this.size.width,
                                        (box.bottom - box.top) * this.size.height,
                                    ),
                                    style = LineStyle(2.dp.toPx() / viewport.zoom),
                                )
                            }
                            if (trail.isNotEmpty()) {
                                val adds = brush == Brush.RESTORE || (brush == Brush.SMART && keep)
                                val tint = if (adds) Color(0x9922C55E) else Color(0x99EF4444)
                                val radius = size / viewport.zoom * this.size.width
                                if (trail.size == 1) drawCircle(tint, radius, trail[0])
                                else {
                                    val path = Path()
                                    path.moveTo(trail[0].x, trail[0].y)
                                    trail.drop(1).forEach { path.lineTo(it.x, it.y) }
                                    drawPath(
                                        path, tint,
                                        style = LineStyle(radius * 2, cap = StrokeCap.Round, join = StrokeJoin.Round),
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
            if (session.working) Box(Modifier.align(Alignment.TopCenter).width(120.dp).padding(top = 6.dp)) { ProgressBar(null) }
        }
        session.problem?.let { Label(it, Modifier.align(Alignment.BottomCenter).padding(8.dp), size = 13, color = Ui.Red) }
    }

    val toolsPanel = Panel(R.drawable.ic_t_draw, "Tools") {
        if (!spec.auto && spec.box == null) {
            AppButton(
                "Remove background", {
                    history = history.push(history.present.copy(auto = true))
                    view = View.RESULT
                },
                Modifier.fillMaxWidth(), enabled = remover != null, primary = true, icon = R.drawable.ic_t_background,
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Brush.entries.forEach { tool ->
                IconAction(tool.icon, tool.label, Modifier.weight(1f), on = brush == tool) {
                    brush = tool
                    if (tool == Brush.BOX) view = View.ORIGINAL else if (view == View.ORIGINAL) view = View.RESULT
                }
            }
        }
        Hint(
            when (brush) {
                Brush.BOX -> "Drag a box tightly around the subject to cut it out."
                Brush.ERASE -> "Paint over leftover background. Exactly what you paint is removed."
                Brush.RESTORE -> "Paint to bring back missing parts. Exactly what you paint is restored."
                Brush.WAND -> "Tap an area of one colour to remove or restore all of it."
                Brush.SMART -> "Draw a rough line; the edge is recalculated around it."
            } + " Pinch to zoom for fine work."
        )
        if (brush == Brush.WAND || brush == Brush.SMART) {
            OptionChips(listOf(false, true), keep, { keep = it }, { if (it) "Keep" else "Remove" })
        }
        if (brush == Brush.ERASE || brush == Brush.RESTORE || brush == Brush.SMART) {
            SliderRow("Brush size", size, { size = it }, 0.005f..0.1f, text = "${(size * 1000).roundToInt()}")
        }
        if (brush == Brush.WAND) {
            SliderRow("Colour range", tolerance, { tolerance = it }, 0.05f..1f)
        }
        Row {
            IconButton(R.drawable.ic_t_undo, "Undo", { history = history.undo() }, history.canUndo)
            IconButton(R.drawable.ic_t_redo, "Redo", { history = history.redo() }, history.canRedo)
            IconButton(R.drawable.ic_t_reset, "Start over", { history = history.push(UNTOUCHED) }, spec != UNTOUCHED)
            IconButton(R.drawable.ic_t_zoom, "Fit view", { viewport.reset() }, viewport.zoom > 1f)
        }
    }
    val viewPanel = Panel(R.drawable.ic_t_eye, "View") {
        OptionChips(View.entries, view, { view = it }, { it.label })
        Hint("Result shows the cut-out, Original the picture as it was, Mask what is kept in white.")
    }
    return Editor(
        panels = listOf(toolsPanel, viewPanel, backdropPanel, refinePanel),
        action = perFile("Save cut-out", remover != null && result != null && spec != UNTOUCHED) { item ->
            val engine = remover ?: return@perFile
            saveCutout(model, item, engine, spec, params, color, saveAs)
        },
        stage = stage,
    )
}
