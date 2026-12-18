package com.mediastudio.app.studio.photo

import com.mediastudio.app.ui.Icon
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.mediastudio.app.ui.CompareTag
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.Image
import com.mediastudio.app.ui.SplitCompare
import com.mediastudio.app.ui.AppButton
import androidx.compose.foundation.layout.Row
import com.mediastudio.app.picker.MediaKind
import com.mediastudio.app.picker.MediaBrowser
import com.mediastudio.app.picker.BlankCanvasScreen
import com.mediastudio.app.picker.BlankCanvasRow
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.R
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.studio.EditorTopBar
import com.mediastudio.app.studio.InfoDialog
import com.mediastudio.app.studio.MoreMenu
import com.mediastudio.app.studio.RoundButton
import com.mediastudio.app.studio.StartMessage
import com.mediastudio.app.studio.ToolEntry
import com.mediastudio.app.studio.NudgeBar
import com.mediastudio.app.studio.Snapping
import com.mediastudio.app.studio.ToolStrip
import com.mediastudio.app.studio.rememberPicker
import com.mediastudio.app.ui.Label
import com.mediastudio.app.studio.color.usedColors
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.ViewState
import com.mediastudio.core.InfoSection
import com.mediastudio.core.MediaInspector
import com.mediastudio.core.SourceFiles
import com.mediastudio.image.studio.DrawLayer
import com.mediastudio.image.studio.ImageLayer
import com.mediastudio.image.studio.ObscureLayer
import com.mediastudio.image.studio.ShapeLayer
import com.mediastudio.image.studio.StickerLayer
import com.mediastudio.image.studio.TextLayer

private val IMAGES = listOf("image/*")

@Composable
fun PhotoScreen(onClose: () -> Unit) {
    val model: PhotoModel = viewModel()
    androidx.compose.runtime.CompositionLocalProvider(
        com.mediastudio.app.studio.color.LocalDocumentColors provides { model.committed?.usedColors().orEmpty() },
    ) { PhotoScreenContent(onClose) }
}

@Composable
private fun PhotoScreenContent(onClose: () -> Unit) {
    val model: PhotoModel = viewModel()
    LaunchedEffect(model) {
        val waiting = model.services.pendingPhoto
        if (waiting != null) {
            model.services.pendingPhoto = null
            model.open(waiting)
        }
    }
    if (model.committed == null) PhotoStart(model, onClose) else PhotoWorkspace(model, onClose)
}

@Composable
private fun PhotoStart(model: PhotoModel, onClose: () -> Unit) {
    var blank by rememberSaveable { mutableStateOf(false) }
    Box(Modifier.fillMaxSize().background(Ui.Background)) {
        if (blank) {
            val limit = remember { model.services.device.maxImagePixels().toLong() }
            BlankCanvasScreen(limit, { width, height, color -> model.blank(width, height, color) }) { blank = false }
        } else {
            MediaBrowser(
                "Photo editor", listOf(MediaKind.PHOTOS), multiple = false,
                onPick = { model.open(it.first()) }, onClose = onClose,
            ) { BlankCanvasRow { blank = true } }
        }
        model.busy?.let { Busy(it) }
        model.message?.let { StartMessage(it) { model.message = null } }
    }
}

@Composable
private fun PhotoWorkspace(model: PhotoModel, onClose: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var split by remember { mutableStateOf(false) }
    var held by remember { mutableStateOf(false) }
    val view = remember { ViewState() }
    val add = rememberPicker { model.addPhoto(it) }
    fun close() {
        if (model.changed) leaving = true else onClose()
    }
    BackHandler {
        val panel = model.panel
        when {
            panel == PhotoPanel.CROP || panel == PhotoPanel.PERSPECTIVE || panel == PhotoPanel.CUTOUT ||
                panel == PhotoPanel.EXPORT -> model.close()
            panel != null -> model.done()
            model.selected != null -> model.selected = null
            else -> close()
        }
    }
    Column(Modifier.fillMaxSize().background(Ui.Stage).imePadding()) {
        EditorTopBar(
            ::close, model.canUndo, model.canRedo, { model.undo() }, { model.redo() },
            { model.open(PhotoPanel.EXPORT) }, model.busy == null,
        ) {
            MoreMenu(
                listOf(
                    ToolEntry(R.drawable.ic_t_customsize, "Canvas size", model.document != null) { model.open(PhotoPanel.CANVAS) },
                    ToolEntry(R.drawable.ic_t_compare, if (split) "Close comparison slider" else "Compare with a slider",
                        model.original != null && model.preview != null && model.canUndo, split) { split = !split },
                    ToolEntry(R.drawable.ic_t_grid, if (Snapping.enabled) "Snapping guides: on" else "Snapping guides: off",
                        true, Snapping.enabled) { Snapping.updateEnabled(!Snapping.enabled) },
                    ToolEntry(R.drawable.ic_t_move, if (Snapping.distances) "Distances: shown" else "Distances: hidden",
                        true, Snapping.distances) { Snapping.updateDistances(!Snapping.distances) },
                    ToolEntry(R.drawable.ic_t_info, "Picture information") { info = true },
                )
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            PhotoCanvas(model, view)
            // Contextual utilities float over the canvas.
            if (model.panel != PhotoPanel.CROP && model.panel != PhotoPanel.PERSPECTIVE && model.panel != PhotoPanel.CUTOUT) {
                val original = model.original
                val processed = model.preview
                val comparable = original != null && processed != null && model.canUndo
                if (split && comparable) {
                    SplitCompare(
                        remember(original) { original!!.asImageBitmap() },
                        remember(processed) { processed!!.asImageBitmap() },
                        Modifier.fillMaxSize().background(Ui.Stage).padding(14.dp),
                    )
                }
                if (held && comparable) {
                    Box(Modifier.fillMaxSize().background(Ui.Stage), contentAlignment = Alignment.Center) {
                        Image(original!!.asImageBitmap(), "Original picture", Modifier.fillMaxSize().padding(18.dp))
                        CompareTag("Original", Modifier.align(Alignment.TopStart))
                    }
                }
                if (comparable) Row(
                    Modifier.align(Alignment.BottomStart).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!split) CompareButton { held = it }
                }
            }
            if (view.zoom != 1f || view.pan != androidx.compose.ui.geometry.Offset.Zero) {
                Box(Modifier.align(Alignment.BottomEnd).padding(10.dp)) {
                    RoundButton(R.drawable.ic_t_zoom, "Reset zoom", { view.reset() })
                }
            }
            model.busy?.let { Busy(it) }
            model.message?.let { message ->
                Box(Modifier.align(Alignment.TopCenter).padding(10.dp)) {
                    Box(Modifier.clip(Ui.Corner).background(Ui.Surface).padding(12.dp)) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Label(message, color = Ui.Red, size = 13)
                            AppButton("Dismiss", { model.message = null })
                        }
                    }
                }
            }
        }
        AnimatedContent(model.panel, label = "photo panel") { panel ->
            if (panel == null) PhotoTools(model) { add(IMAGES) }
            else PhotoPanelContent(model, panel)
        }
    }
    if (leaving) ConfirmDialog(
        "Leave without exporting?", "Your edits to this picture will be lost.", "Leave",
        {
            leaving = false
            onClose()
        },
        { leaving = false },
    )
    if (info) PhotoInfo(model) { info = false }
}

/** Reports true while a finger rests on it. */
@Composable
private fun CompareButton(onHold: (Boolean) -> Unit) {
    var held by remember { mutableStateOf(false) }
    Box(
        Modifier.clip(Ui.Pill).background(if (held) Ui.AccentFill else Ui.Surface).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown().consume()
                held = true
                onHold(true)
                try {
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach { it.consume() }
                    } while (event.changes.any { it.pressed })
                } finally {
                    held = false
                    onHold(false)
                }
            }
        }.size(44.dp).semantics { contentDescription = "Hold to see the original" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(R.drawable.ic_t_eye, null, size = 22, color = if (held) Color.White else Ui.Text)
    }
}

@Composable
private fun PhotoInfo(model: PhotoModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val document = model.committed
    val sections by produceState<List<InfoSection>?>(null, document) {
        val d = document ?: return@produceState
        val result = ArrayList<InfoSection>()
        result.add(
            InfoSection(
                "Canvas",
                listOf("Size" to "${d.width} × ${d.height}", "Layers" to "${d.layers.size}"),
            )
        )
        val photo = model.targetImage
        if (photo != null) {
            try {
                val uri = android.net.Uri.parse(photo.uri)
                result.addAll(MediaInspector.inspect(context, SourceFiles.describe(context, uri)))
            } catch (e: com.mediastudio.core.MediaException) {
                result.add(InfoSection("Source photo", listOf("Details" to (e.message ?: "Not available"))))
            }
        }
        value = result
    }
    InfoDialog("Picture information", sections, onClose)
}

@Composable
private fun PhotoTools(model: PhotoModel, addPhoto: () -> Unit) {
    val layer = model.layer
    androidx.compose.runtime.LaunchedEffect(layer?.id) { model.nudging = false }
    fun entry(icon: Int, label: String, panel: PhotoPanel, enabled: Boolean = true) =
        ToolEntry(icon, label, enabled) { model.open(panel) }
    val hasPhoto = model.targetImage != null
    val delete = ToolEntry(R.drawable.ic_t_trash, "Delete") {
        val id = model.selected ?: return@ToolEntry
        model.edit { it.remove(id) }
        model.selected = null
    }
    val duplicate = ToolEntry(R.drawable.ic_t_copy, "Duplicate") {
        val id = model.selected ?: return@ToolEntry
        model.edit { it.duplicate(id) }
        model.selected = model.document?.let { it.nextId - 1 }
    }
    val raise = ToolEntry(R.drawable.ic_t_up, "Forward") { model.selected?.let { id -> model.edit { it.reorder(id, 1) } } }
    val lower = ToolEntry(R.drawable.ic_t_down, "Backward") { model.selected?.let { id -> model.edit { it.reorder(id, -1) } } }
    val transform = entry(R.drawable.ic_t_move, "Transform", PhotoPanel.TRANSFORM)
    val opacity = entry(R.drawable.ic_t_opacity, "Opacity", PhotoPanel.OPACITY)
    val nudge = ToolEntry(R.drawable.ic_t_move, "Nudge", layer?.locked == false) { model.nudging = true }
    val common = listOf(transform, nudge, opacity, raise, lower, duplicate, delete)
    val tools = when (layer) {
        null -> listOf(
            ToolEntry(R.drawable.ic_t_addphoto, "Add photo", onClick = addPhoto),
            entry(R.drawable.ic_t_crop, "Crop", PhotoPanel.CROP),
            entry(R.drawable.ic_t_adjust, "Adjust", PhotoPanel.ADJUST, hasPhoto),
            entry(R.drawable.ic_t_filters, "Filters", PhotoPanel.FILTERS, hasPhoto),
            entry(R.drawable.ic_t_effects, "Effects", PhotoPanel.EFFECTS, hasPhoto),
            ToolEntry(R.drawable.ic_t_text, "Text") { model.addText() },
            entry(R.drawable.ic_t_sticker, "Stickers", PhotoPanel.STICKERS),
            entry(R.drawable.ic_t_cutout, "Remove BG", PhotoPanel.CUTOUT, hasPhoto),
            entry(R.drawable.ic_t_draw, "Draw", PhotoPanel.DRAW),
            entry(R.drawable.ic_t_blur, "Blur", PhotoPanel.BLUR),
            entry(R.drawable.ic_t_perspective, "Perspective", PhotoPanel.PERSPECTIVE, hasPhoto),
            entry(R.drawable.ic_t_stretch, "Stretch", PhotoPanel.STRETCH, hasPhoto),
            entry(R.drawable.ic_t_background, "Background", PhotoPanel.BACKGROUND),
            entry(R.drawable.ic_t_layers, "Layers", PhotoPanel.LAYERS),
            entry(R.drawable.ic_t_compress, "Compress", PhotoPanel.EXPORT),
        )
        is ImageLayer -> listOf(
            entry(R.drawable.ic_t_crop, "Crop", PhotoPanel.CROP),
            entry(R.drawable.ic_t_adjust, "Adjust", PhotoPanel.ADJUST),
            entry(R.drawable.ic_t_filters, "Filters", PhotoPanel.FILTERS),
            entry(R.drawable.ic_t_effects, "Effects", PhotoPanel.EFFECTS),
            entry(R.drawable.ic_t_cutout, "Remove BG", PhotoPanel.CUTOUT),
            entry(R.drawable.ic_t_perspective, "Perspective", PhotoPanel.PERSPECTIVE),
            entry(R.drawable.ic_t_stretch, "Stretch", PhotoPanel.STRETCH),
        ) + common
        is TextLayer -> listOf(entry(R.drawable.ic_t_text, "Edit text", PhotoPanel.TEXT)) + common
        is StickerLayer -> listOf(entry(R.drawable.ic_t_sticker, "Stickers", PhotoPanel.STICKERS)) + common
        is ShapeLayer -> listOf(entry(R.drawable.ic_s_rect, "Shape", PhotoPanel.SHAPE)) + common
        is DrawLayer, is ObscureLayer -> listOf(opacity, raise, lower, duplicate, delete)
    }
    if (layer != null && model.nudging && layer !is DrawLayer && layer !is ObscureLayer) {
        NudgeBar("${model.nudgeStep.toInt()} px a step", model::nudge, model::nudgeEnd) { model.nudging = false }
        return
    }
    ToolStrip(tools, if (layer == null) null else {
        { model.selected = null }
    })
}
