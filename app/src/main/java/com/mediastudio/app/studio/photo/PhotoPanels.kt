package com.mediastudio.app.studio.photo

import com.mediastudio.app.studio.video.GridAction
import com.mediastudio.app.studio.video.ActionGrid
import com.mediastudio.app.studio.video.ActionRow
import com.mediastudio.app.studio.video.IconAction
import com.mediastudio.app.ui.IconButton
import androidx.compose.ui.graphics.Color
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.studio.Chip
import com.mediastudio.app.studio.ChipRow
import com.mediastudio.app.studio.gradeIcon
import com.mediastudio.app.ui.ChoiceTiles
import com.mediastudio.app.ui.EditorIcon
import com.mediastudio.app.ui.IconBadge
import com.mediastudio.app.ui.RatioShape
import com.mediastudio.app.studio.ColorPicker
import com.mediastudio.app.studio.Dial
import com.mediastudio.app.studio.EditorPanel
import com.mediastudio.app.studio.ExportPanel
import com.mediastudio.app.studio.RoundButton
import com.mediastudio.app.studio.StickerShelf
import com.mediastudio.app.studio.TextControls
import com.mediastudio.app.studio.rememberMultiPicker
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.Ui
import com.mediastudio.image.CropAspect
import com.mediastudio.image.CropMath
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.Region
import com.mediastudio.image.bg.CutoutSpec
import com.mediastudio.image.studio.WarpBrush
import com.mediastudio.image.studio.Backdrop
import com.mediastudio.image.studio.BrushKind
import com.mediastudio.image.studio.CanvasShape
import com.mediastudio.image.studio.DrawLayer
import com.mediastudio.image.studio.Effect
import com.mediastudio.image.studio.Effects
import com.mediastudio.image.studio.Filters
import com.mediastudio.image.studio.GRADE_CONTROLS
import com.mediastudio.image.studio.Grade
import com.mediastudio.image.studio.ImageLayer
import com.mediastudio.image.studio.Layer
import com.mediastudio.image.studio.Look
import com.mediastudio.image.studio.ObscureLayer
import com.mediastudio.image.studio.ObscureStyle
import com.mediastudio.image.studio.PhotoExportSettings
import com.mediastudio.image.studio.Quad
import com.mediastudio.image.studio.StickerLayer
import com.mediastudio.image.studio.TextLayer
import com.mediastudio.image.studio.Transform
import com.mediastudio.image.studio.Treatments
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The controls of the open tool. */
@Composable
fun PhotoPanelContent(model: PhotoModel, panel: PhotoPanel) {
    if (panel == PhotoPanel.EXPORT) {
        PhotoExport(model)
        return
    }
    val cancel: (() -> Unit) = { model.close() }
    val ready = when (panel) {
        PhotoPanel.CROP -> model.crop != null
        PhotoPanel.PERSPECTIVE -> model.perspective != null
        PhotoPanel.STRETCH -> model.liquify != null
        PhotoPanel.CUTOUT -> model.cutout?.result != null && model.busy == null
        else -> true
    }
    val tall = panel == PhotoPanel.TEXT || panel == PhotoPanel.STICKERS || panel == PhotoPanel.LAYERS || panel == PhotoPanel.EFFECTS
    EditorPanel(
        panel.title, { model.done() }, cancel, if (panel == PhotoPanel.STICKERS) 460 else if (tall) 300 else 240, ready,
        scroll = panel != PhotoPanel.STICKERS,
    ) {
        when (panel) {
            PhotoPanel.CROP -> CropControls(model)
            PhotoPanel.PERSPECTIVE -> {
                var vertical by remember { mutableStateOf(0f) }
                var horizontal by remember { mutableStateOf(0f) }
                var axis by remember { mutableStateOf(0) }
                val value = if (axis == 0) vertical else horizontal
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        SliderRow(
                            if (axis == 0) "Vertical" else "Horizontal", value,
                            {
                                if (axis == 0) vertical = it else horizontal = it
                                model.quad = Quad.keystone(vertical, horizontal)
                            },
                            -1f..1f, "${(value * 100).roundToInt()}",
                        )
                    }
                    IconButton(R.drawable.ic_t_reset, "Reset", { vertical = 0f; horizontal = 0f; model.quad = Quad() }, !model.quad.isFull)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
                    for ((index, icon) in listOf(R.drawable.ic_t_flipv, R.drawable.ic_t_flip).withIndex()) {
                        Box(
                            Modifier.size(52.dp).clip(Ui.Corner)
                                .background(if (axis == index) Ui.Accent else Ui.Raised)
                                .clickable(role = Role.Tab) { axis = index },
                            contentAlignment = Alignment.Center,
                        ) { Icon(icon, if (index == 0) "Vertical" else "Horizontal", color = if (axis == index) Color.White else Ui.Text) }
                    }
                }
            }
            PhotoPanel.ADJUST -> AdjustControls(model)
            PhotoPanel.FILTERS -> FilterControls(model)
            PhotoPanel.EFFECTS -> EffectControls(model)
            PhotoPanel.TEXT -> {
                val layer = model.layer as? TextLayer
                if (layer == null) {
                    Hint("Tap a text on the picture to edit it, or add a new one.")
                    ActionRow(GridAction(R.drawable.ic_t_text, "Add text") { model.addText() })
                } else {
                    TextControls(
                        layer, model.renderer.typefaces,
                        { next -> model.adjust { it.replace(next) } }, { model.commit() },
                    )
                    ActionRow(GridAction(R.drawable.ic_t_plus, "Add another text") { model.addText() })
                }
            }
            PhotoPanel.STICKERS -> StickerShelf { model.addSticker(it) }
            PhotoPanel.DRAW -> DrawControls(model)
            PhotoPanel.SHAPE -> ShapeControls(model)
            PhotoPanel.BLUR -> {
                ChipRow(BLUR_PRESETS, BLUR_PRESETS.firstOrNull { it.style == model.obscureStyle && it.strength == model.obscureStrength }, { it.label }) {
                    model.obscureStyle = it.style
                    model.obscureStrength = it.strength
                }
                ChipRow(ObscureStyle.entries, model.obscureStyle, { it.label }) { model.obscureStyle = it }
                SliderRow("Brush size", model.obscureSize, { model.obscureSize = it }, 0.02f..0.25f, "${(model.obscureSize * 100).roundToInt()}")
                SliderRow("Strength", model.obscureStrength, { model.obscureStrength = it }, 0.1f..1f)
                Hint("Paint over faces, plates or anything private. Use Undo to take back a stroke.")
            }
            PhotoPanel.CUTOUT -> CutoutControls(model)
            PhotoPanel.TRANSFORM -> TransformControls(model)
            PhotoPanel.STRETCH -> StretchControls(model)
            PhotoPanel.OPACITY -> {
                val layer = model.layer
                if (layer == null) Hint("Select a layer first.")
                else SliderRow(
                    "Opacity", layer.opacity,
                    { v -> model.adjust { it.replace(layer.update(opacity = v)) } }, onDone = { model.commit() },
                )
            }
            PhotoPanel.LAYERS -> LayerList(model)
            PhotoPanel.CANVAS -> CanvasControls(model)
            PhotoPanel.BACKGROUND -> BackgroundControls(model)
            PhotoPanel.EXPORT -> Unit
        }
    }
}

@Composable
private fun CropControls(model: PhotoModel) {
    val session = model.crop
    if (session == null) {
        ProgressBar(null)
        return
    }
    val w = session.picture.width
    val h = session.picture.height
    ChoiceTiles(CropAspect.entries, model.cropAspect, { it.label }, {
        model.cropAspect = it
        model.cropRegion = if (it == CropAspect.FREE) Region.FULL else CropMath.centred(it.resolve(w, h), w, h)
    }) { aspect, chosen ->
        val ratio = aspect.ratio
        if (ratio != null) RatioShape(ratio, 1f, chosen)
        else EditorIcon(
            if (aspect == CropAspect.FREE) R.drawable.ic_t_freecrop else R.drawable.ic_t_original, 26,
            selected = chosen,
        )
    }
    ActionRow(GridAction(R.drawable.ic_t_reset, "Reset") {
        model.cropAspect = CropAspect.FREE
        model.cropRegion = Region.FULL
    })
    Hint(
        if (session.layer == null) "Drag the corners. This crops the whole picture, including every layer."
        else "Drag the corners. Only the selected photo is cropped."
    )
}

@Composable
private fun AdjustControls(model: PhotoModel) {
    val layer = model.layer as? ImageLayer ?: run {
        Hint("Select a photo layer to adjust.")
        return
    }
    var index by remember { mutableStateOf(0) }
    val control = GRADE_CONTROLS[index]
    val grade = layer.treatment.look.grade
    ChoiceTiles(GRADE_CONTROLS.indices.toList(), index, {
        val item = GRADE_CONTROLS[it]
        item.label + if (item.read(grade) != 0f) " •" else ""
    }, { index = it }) { i, chosen -> EditorIcon(gradeIcon(GRADE_CONTROLS[i].label), 26, selected = chosen) }
    Dial(
        control.label, control.read(grade), control.min..1f, 0f,
        { v -> model.treat { t -> t.copy(look = t.look.copy(grade = control.write(t.look.grade, v))) } },
        { model.commit() },
    )
    ActionRow(GridAction(R.drawable.ic_t_reset, "Reset all", enabled = !grade.isNeutral) {
        model.treat { t -> t.copy(look = t.look.copy(grade = Grade())) }
        model.commit()
    })
    BatchRow(model)
}

@Composable
private fun BatchRow(model: PhotoModel) {
    val pick = rememberMultiPicker { uris ->
        if (!model.applyToOthers(uris)) model.message = "Another task is still running."
        else model.open(PhotoPanel.EXPORT)
    }
    ActionRow(GridAction(R.drawable.ic_t_batch, "Apply to other photos") { pick(listOf("image/*")) })
}

@Composable
private fun FilterControls(model: PhotoModel) {
    val layer = model.layer as? ImageLayer ?: run {
        Hint("Select a photo layer to filter.")
        return
    }
    val look = layer.treatment.look
    var group by remember { mutableStateOf(Filters.of(look.filterId).group) }
    ChipRow(Filters.all.map { it.group }.distinct(), group, { it }) { group = it }
    val base by produceState<Bitmap?>(null, layer.uri, layer.treatment.crop, layer.treatment.quad) {
        value = runCatching { model.thumbnail(layer) }.getOrNull()
    }
    val shown = Filters.all.filter { it.group == group || it.id == "none" }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        shown.forEach { filter ->
            val source = base
            val thumb by produceState<Bitmap?>(null, source, filter.id) {
                val picture = source ?: return@produceState
                value = withContext(Dispatchers.Default) {
                    val pixels = IntArray(picture.width * picture.height)
                    picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
                    Treatments.colour(pixels, picture.width, picture.height, Look(filterId = filter.id), emptyList())
                    Bitmap.createBitmap(pixels, picture.width, picture.height, Bitmap.Config.ARGB_8888)
                }
            }
            val selected = look.filterId == filter.id
            Thumbnail(thumb, filter.label, selected) {
                model.chooseFilter(filter.id)
            }
        }
    }
    if (look.filterId != "none") {
        SliderRow(
            "Strength", look.amount, { v -> model.treat { t -> t.copy(look = t.look.copy(amount = v)) } },
            onDone = { model.commit() },
        )
    }
    BatchRow(model)
}

@Composable
fun Thumbnail(picture: Bitmap?, label: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clickable(role = Role.Button, onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            Modifier.size(68.dp).clip(Ui.Corner).background(Ui.Raised)
                .border(if (selected) 3.dp else 0.dp, if (selected) Ui.Accent else Ui.Raised, Ui.Corner),
        ) {
            if (picture != null) Image(
                picture.asImageBitmap(), label, Modifier.size(68.dp), contentScale = ContentScale.Crop,
            )
        }
        Label(label, size = 11, color = if (selected) Ui.Accent else Ui.Muted, maxLines = 1)
    }
}

@Composable
private fun EffectControls(model: PhotoModel) {
    val layer = model.layer as? ImageLayer ?: run {
        Hint("Select a photo layer for effects.")
        return
    }
    val uses = layer.treatment.effects
    val use = uses.lastOrNull()
    var group by remember { mutableStateOf(use?.effect?.group ?: Effect.entries.first().group) }
    ChipRow(Effect.entries.map { it.group }.distinct(), group, { it }) { group = it }
    // Each tile is the photo itself with that effect at its usual strength, so it shows what it does.
    val base by produceState<Bitmap?>(null, layer.uri, layer.treatment.crop, layer.treatment.quad) {
        value = runCatching { model.thumbnail(layer) }.getOrNull()
    }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Thumbnail(base, "None", use == null) { model.chooseEffect(null) }
        Effect.entries.filter { it.group == group }.forEach { effect ->
            val source = base
            val thumb by produceState<Bitmap?>(null, source, effect) {
                val picture = source ?: return@produceState
                value = withContext(Dispatchers.Default) {
                    val pixels = IntArray(picture.width * picture.height)
                    picture.getPixels(pixels, 0, picture.width, 0, 0, picture.width, picture.height)
                    Effects.apply(pixels, picture.width, picture.height, com.mediastudio.image.studio.EffectUse(effect))
                    Bitmap.createBitmap(pixels, picture.width, picture.height, Bitmap.Config.ARGB_8888)
                }
            }
            Thumbnail(thumb, effect.label, use?.effect == effect) { model.chooseEffect(effect) }
        }
    }
    if (use == null) Hint("Tap an effect to see it on your photo. Tap it again, or None, to clear it.")
    else {
        SliderRow(
            use.effect.label, use.amount,
            { v ->
                model.treat { t ->
                    t.copy(effects = t.effects.map { if (it.effect == use.effect) it.copy(amount = v) else it })
                }
            },
            onDone = { model.commit() },
        )
        com.mediastudio.app.studio.FxExtras(
            use,
            { next -> model.treat { t -> t.copy(effects = t.effects.map { if (it.effect == use.effect) next else it }) } },
        ) { model.commit() }
        ActionRow(GridAction(R.drawable.ic_t_reset, "Clear effect") { model.chooseEffect(null) })
    }
    BatchRow(model)
}

@Composable
private fun DrawControls(model: PhotoModel) {
    val brushIcon = { brush: BrushKind ->
        when (brush) {
            BrushKind.PEN -> R.drawable.ic_t_draw
            BrushKind.MARKER -> R.drawable.ic_b_marker
            BrushKind.SOFT -> R.drawable.ic_b_soft
            BrushKind.HIGHLIGHTER -> R.drawable.ic_b_highlight
            BrushKind.NEON -> R.drawable.ic_b_neon
            BrushKind.DASHED -> R.drawable.ic_b_dashed
            BrushKind.DOTTED -> R.drawable.ic_b_dotted
            BrushKind.SPARKLE -> R.drawable.ic_b_sparkle
            BrushKind.HEARTS -> R.drawable.ic_t_heart
            BrushKind.ERASER -> R.drawable.ic_b_eraser
        }
    }
    val free = model.drawShape == com.mediastudio.image.studio.DrawShape.FREE
    val eraser = free && model.brush == BrushKind.ERASER
    // Top to bottom: what is drawn with (colour), how it is drawn (width, opacity), then the tools in one line.
    if (!eraser) ColorPicker(model.brushColor, { model.brushColor = it }, {})
    com.mediastudio.app.studio.color.UnderTabs(
        listOf("Brush", "Shapes"), if (free) 0 else 1,
        { brush ->
            model.drawShape = if (brush == 0) com.mediastudio.image.studio.DrawShape.FREE else com.mediastudio.image.studio.DrawShape.RECTANGLE
            if (brush == 1 && model.brush == BrushKind.ERASER) model.brush = BrushKind.PEN
        },
    )
    SliderRow(if (free) "Width" else "Line width", model.brushSize, { model.brushSize = it }, 0.002f..0.12f, "${(model.brushSize * 1000).roundToInt()}")
    if (!eraser) SliderRow("Opacity", model.brushOpacity, { model.brushOpacity = it }, 0.05f..1f)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (free) {
            BrushKind.entries.forEach { b ->
                IconAction(brushIcon(b), b.label, Modifier.width(68.dp), model.brush == b) { model.brush = b }
            }
        } else {
            com.mediastudio.image.studio.DrawShape.entries.filter { it != com.mediastudio.image.studio.DrawShape.FREE }.forEach { s ->
                IconAction(shapeIcon(s), s.label, Modifier.width(68.dp), model.drawShape == s) { model.drawShape = s }
            }
        }
    }
    if (!free) ToggleRow("Filled", model.shapeFill, { model.shapeFill = it })
}

private fun shapeIcon(shape: com.mediastudio.image.studio.DrawShape) = when (shape) {
    com.mediastudio.image.studio.DrawShape.FREE -> R.drawable.ic_s_free
    com.mediastudio.image.studio.DrawShape.LINE -> R.drawable.ic_s_line
    com.mediastudio.image.studio.DrawShape.ARROW -> R.drawable.ic_s_arrow
    com.mediastudio.image.studio.DrawShape.RECTANGLE -> R.drawable.ic_s_rect
    com.mediastudio.image.studio.DrawShape.ELLIPSE -> R.drawable.ic_s_ellipse
    com.mediastudio.image.studio.DrawShape.TRIANGLE -> R.drawable.ic_s_triangle
    com.mediastudio.image.studio.DrawShape.DIAMOND -> R.drawable.ic_s_diamond
    com.mediastudio.image.studio.DrawShape.STAR -> R.drawable.ic_s_star5
    com.mediastudio.image.studio.DrawShape.HEART -> R.drawable.ic_t_heart
}

/** Restyles the selected shape. Drag it on the picture to move it, use the corner handle to resize. */
@Composable
private fun ShapeControls(model: PhotoModel) {
    val layer = model.layer as? com.mediastudio.image.studio.ShapeLayer
    if (layer == null) {
        Hint("Select a shape to change it.")
        return
    }
    ActionGrid(
        com.mediastudio.image.studio.DrawShape.entries.filter { it != com.mediastudio.image.studio.DrawShape.FREE }.map { s ->
            GridAction(shapeIcon(s), s.label, layer.shape == s) { model.changeShape { it.copy(shape = s) }; model.commit() }
        },
        columns = 4,
    )
    ToggleRow("Filled", layer.fill, { f -> model.changeShape { it.copy(fill = f) }; model.commit() })
    ColorPicker(
        layer.color, { c -> model.changeShape { it.copy(color = c, gradient = null) } }, { model.commit() },
        gradient = layer.gradient, onFill = { c, g -> model.changeShape { it.copy(color = c, gradient = g) } },
    )
    SliderRow(
        "Line width", layer.strokeWidth, { v -> model.changeShape { it.copy(strokeWidth = v) } },
        1f..60f, "${layer.strokeWidth.roundToInt()}", onDone = { model.commit() },
    )
}

@Composable
private fun CutoutControls(model: PhotoModel) {
    val session = model.cutout ?: return
    if (session.working) ProgressBar(null)
    session.problem?.let { Label(it, size = 13, color = Ui.Red) }
    if (!session.spec.present.auto && session.spec.present.box == null) {
        AppButton(
            "Remove background", {
                session.spec = session.spec.push(session.spec.present.copy(auto = true))
                session.showOriginal = false
                model.refreshCutout()
            },
            Modifier.fillMaxWidth(), enabled = session.remover != null, primary = true, icon = R.drawable.ic_t_background,
        )
    }
    ActionGrid(
        CutBrush.entries.map { tool ->
            val icon = when (tool) {
                CutBrush.BOX -> R.drawable.ic_t_freecrop
                CutBrush.ERASE -> R.drawable.ic_t_cutout
                CutBrush.RESTORE -> R.drawable.ic_t_restore
                CutBrush.WAND -> R.drawable.ic_t_star
                CutBrush.SMART_KEEP -> R.drawable.ic_t_keep
                CutBrush.SMART_REMOVE -> R.drawable.ic_t_draw
            }
            GridAction(icon, tool.label, on = session.brush == tool) {
                session.brush = tool
                session.showOriginal = tool == CutBrush.BOX
            }
        },
        columns = 3,
    )
    Hint(
        when (session.brush) {
            CutBrush.BOX -> "Best first step: drag a box tightly around the whole subject."
            CutBrush.ERASE -> "Paint over leftover background. Exactly what you paint is removed."
            CutBrush.RESTORE -> "Paint to bring back missing parts."
            CutBrush.WAND -> "Tap an area of one colour to remove it, or tap a removed area to restore it."
            CutBrush.SMART_KEEP -> "Draw a rough line over what to keep; the edge is worked out again."
            CutBrush.SMART_REMOVE -> "Draw a rough line over background; the edge is worked out again."
        } + " Pinch to zoom."
    )
    when (session.brush) {
        CutBrush.BOX -> Unit
        CutBrush.WAND -> SliderRow("Colour range", session.tolerance, { session.tolerance = it }, 0.05f..1f)
        else -> SliderRow("Brush size", session.size, { session.size = it }, 0.005f..0.12f, "${(session.size * 1000).roundToInt()}")
    }
    val p = session.params
    SliderRow("Edge: tighter ↔ looser", p.edge, { session.params = p.copy(edge = it) }, onDone = { model.refreshCutout() })
    SliderRow("Edge softness", p.smoothing, { session.params = p.copy(smoothing = it) }, onDone = { model.refreshCutout() })
    SliderRow("Clean specks and gaps", p.cleanup, { session.params = p.copy(cleanup = it) }, onDone = { model.refreshCutout() })
    SliderRow("Remove colour fringe", p.decontaminate, { session.params = p.copy(decontaminate = it) }, onDone = { model.refreshCutout() })
    ActionGrid(
        listOf(
            GridAction(R.drawable.ic_t_eye, "Original", on = session.showOriginal) { session.showOriginal = !session.showOriginal },
            GridAction(R.drawable.ic_t_undo, "Undo", enabled = session.spec.canUndo) {
                session.spec = session.spec.undo()
                model.refreshCutout()
            },
            GridAction(R.drawable.ic_t_reset, "Start over", enabled = session.spec.present != CutoutSpec(auto = false)) {
                session.spec = session.spec.push(CutoutSpec(auto = false))
                model.refreshCutout()
            },
        ),
        columns = 3,
    )
    Hint("Works from colour and edges on this device, without AI. Hair and look-alike colours may need touching up.")
}

@Composable
private fun TransformControls(model: PhotoModel) {
    val layer = model.layer
    val document = model.document
    if (layer == null || document == null || layer is DrawLayer || layer is ObscureLayer) {
        Hint("Tap a photo, text or sticker to size and turn it.")
        return
    }
    val t = layer.transform
    fun change(next: Transform) = model.adjust { it.replace(layer.update(transform = next)) }
    fun apply(next: Transform) {
        change(next)
        model.commit()
    }
    Dial("Size", t.scale, 0.05f..maxOf(4f, t.scale), 1f, { change(t.copy(scale = it)) }, { model.commit() }, "${(t.scale * 100).roundToInt()}%")
    Dial("Rotation", t.rotation, -180f..180f, 0f, { change(t.copy(rotation = it)) }, { model.commit() }, "${t.rotation.roundToInt()}°")
    Dial("Stretch width", t.stretchX, 0.25f..4f, 1f, { change(t.copy(stretchX = it)) }, { model.commit() }, "${(t.stretchX * 100).roundToInt()}%")
    Dial("Stretch height", t.stretchY, 0.25f..4f, 1f, { change(t.copy(stretchY = it)) }, { model.commit() }, "${(t.stretchY * 100).roundToInt()}%")
    ActionGrid(
        listOf(
            GridAction(R.drawable.ic_t_flip, "Flip across") { apply(t.copy(flipX = !t.flipX)) },
            GridAction(R.drawable.ic_t_flipv, "Flip down") { apply(t.copy(flipY = !t.flipY)) },
            GridAction(R.drawable.ic_t_rotate, "Turn 90°") {
                apply(t.copy(rotation = com.mediastudio.image.studio.PhotoDocument.turn(t.rotation + 90)))
            },
            GridAction(R.drawable.ic_t_straighten, "Straighten", enabled = t.rotation != 0f) { apply(t.copy(rotation = 0f)) },
            GridAction(R.drawable.ic_t_resize, "Fit canvas") { apply(placed(model, layer, document, false)) },
            GridAction(R.drawable.ic_t_stretch, "Fill canvas") { apply(placed(model, layer, document, true)) },
            GridAction(R.drawable.ic_t_move, "Centre") { apply(t.copy(x = document.width / 2f, y = document.height / 2f)) },
        ),
    )
}

fun layerName(layer: Layer): String = when (layer) {
    is ImageLayer -> "Photo"
    is TextLayer -> layer.text.replace('\n', ' ').take(24).ifBlank { "Text" }
    is StickerLayer -> com.mediastudio.image.draw.Stickers.of(layer.sticker)?.name ?: "Sticker"
    is DrawLayer -> "Drawing"
    is ObscureLayer -> layer.style.label
    is com.mediastudio.image.studio.ShapeLayer -> layer.shape.label
}

@Composable
private fun LayerList(model: PhotoModel) {
    val document = model.document ?: return
    if (document.layers.isEmpty()) Hint("No layers yet. Add a photo, text or a sticker.")
    document.layers.asReversed().forEachIndexed { row, layer ->
        val selected = layer.id == model.selected
        Row(
            Modifier.fillMaxWidth().clip(Ui.Corner).background(if (selected) Ui.AccentSoft else Ui.Raised)
                .clickable(role = Role.Button) { model.selected = layer.id }.padding(start = 10.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                when (layer) {
                    is ImageLayer -> R.drawable.ic_t_image
                    is TextLayer -> R.drawable.ic_t_text
                    is StickerLayer -> R.drawable.ic_t_sticker
                    is DrawLayer -> R.drawable.ic_t_draw
                    is ObscureLayer -> R.drawable.ic_t_blur
                    is com.mediastudio.image.studio.ShapeLayer -> R.drawable.ic_s_rect
                }, null, size = 18, color = Ui.Muted,
            )
            Label(layerName(layer), Modifier.weight(1f), size = 13, maxLines = 1)
            RoundButton(
                if (layer.visible) R.drawable.ic_t_eye else R.drawable.ic_t_eyeoff,
                if (layer.visible) "Hide layer" else "Show layer",
                { model.edit { it.replace(layer.update(visible = !layer.visible)) } },
            )
            RoundButton(
                if (layer.locked) R.drawable.ic_t_lock else R.drawable.ic_t_unlock,
                if (layer.locked) "Unlock layer" else "Lock layer",
                { model.edit { it.replace(layer.update(locked = !layer.locked)) } },
            )
            RoundButton(R.drawable.ic_t_up, "Move layer up", { model.edit { it.reorder(layer.id, 1) } }, row > 0)
            RoundButton(
                R.drawable.ic_t_down, "Move layer down", { model.edit { it.reorder(layer.id, -1) } },
                row < document.layers.size - 1,
            )
        }
    }
    val layer = model.layer
    if (layer != null) {
        SliderRow(
            "Opacity", layer.opacity, { v -> model.adjust { it.replace(layer.update(opacity = v)) } },
            onDone = { model.commit() },
        )
        ActionGrid(
            listOf(
                GridAction(R.drawable.ic_t_copy, "Duplicate") { model.edit { it.duplicate(layer.id) } },
                GridAction(R.drawable.ic_t_trash, "Delete") {
                    model.edit { it.remove(layer.id) }
                    model.selected = null
                },
            ),
        )
    }
}

@Composable
private fun CanvasControls(model: PhotoModel) {
    val document = model.document ?: return
    Label("${document.width} × ${document.height} pixels", bold = true, size = 13)
    Label("Shape (adds space around the picture)", size = 13)
    ChoiceTiles(CanvasShape.entries, null, { it.label }, { shape -> model.edit { it.reshape(shape) } }) { shape, _ ->
        RatioShape(shape.width.toFloat(), shape.height.toFloat(), false)
    }
    var width by remember(document.width, document.height) { mutableStateOf(document.width.toString()) }
    var height by remember(document.width, document.height) { mutableStateOf(document.height.toString()) }
    var linked by remember { mutableStateOf(true) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextInput("Width", width, {
            width = it
            val v = it.toIntOrNull()
            if (linked && v != null) height = max(1, (v.toLong() * document.height / document.width).toInt()).toString()
        }, Modifier.weight(1f))
        TextInput("Height", height, {
            height = it
            val v = it.toIntOrNull()
            if (linked && v != null) width = max(1, (v.toLong() * document.width / document.height).toInt()).toString()
        }, Modifier.weight(1f))
    }
    ToggleRow("Keep proportions (turn off to stretch)", linked, { linked = it })
    val w = width.toIntOrNull()
    val h = height.toIntOrNull()
    val valid = w != null && h != null && w in 16..12000 && h in 16..12000
    ActionRow(
        GridAction(R.drawable.ic_t_resize, "Resize picture", enabled = valid) { model.edit { it.resize(w!!, h!!) } },
        GridAction(R.drawable.ic_t_canvas, "Canvas only", enabled = valid) { model.edit { it.extend(w!!, h!!) } },
    )
    ActionGrid(
        listOf(
            GridAction(R.drawable.ic_t_rotateleft, "Rotate left") { model.edit { it.rotate(false) } },
            GridAction(R.drawable.ic_t_rotate, "Rotate right") { model.edit { it.rotate(true) } },
            GridAction(R.drawable.ic_t_flip, "Flip across") { model.edit { it.flip(true) } },
            GridAction(R.drawable.ic_t_flipv, "Flip down") { model.edit { it.flip(false) } },
        ),
    )
}

@Composable
private fun BackgroundControls(model: PhotoModel) {
    val document = model.document ?: return
    val backdrop = document.backdrop
    Label("Colour behind the layers", size = 13)
    ColorPicker(
        backdrop.color, { color -> model.adjust { it.copy(backdrop = it.backdrop.copy(color = color, gradient = null)) } },
        { model.commit() }, none = "Transparent",
        onNone = { model.adjust { it.copy(backdrop = Backdrop()) } },
        gradient = backdrop.gradient,
        onFill = { color, g -> model.adjust { it.copy(backdrop = it.backdrop.copy(color = color, gradient = g)) } },
    )
    if (backdrop.color != null && backdrop.gradient == null) {
        Label("Fade to a second colour", size = 13)
        ColorPicker(
            backdrop.color2, { color -> model.adjust { it.copy(backdrop = it.backdrop.copy(color2 = color)) } },
            { model.commit() }, none = "Plain",
            onNone = { model.adjust { it.copy(backdrop = it.backdrop.copy(color2 = null)) } },
        )
    }
    Hint("Visible wherever no photo covers the canvas, for example behind a cut-out.")
}

private val SIZES = listOf<Int?>(null, 4096, 2048, 1920, 1080, 720)

@Composable
private fun ColumnScope.PhotoExportFields(model: PhotoModel) {
    val s = model.exportSettings
    val document = model.committed ?: return
    fun set(next: PhotoExportSettings) {
        model.exportSettings = next
    }
    Label("Format", size = 13)
    ChipRow(ImageFormat.entries, s.format, { it.label }) { set(s.copy(format = it)) }
    Label("Longest side", size = 13)
    ChipRow(SIZES, s.longEdge, { it?.toString() ?: "Full size" }) { set(s.copy(longEdge = it)) }
    val scale = s.scale(document, model.services.device.maxImagePixels())
    Hint("${(document.width * scale).roundToInt()} × ${(document.height * scale).roundToInt()} pixels")
    var target by remember { mutableStateOf(s.targetBytes?.let { (it / 1024).toString() } ?: "") }
    if (s.format.lossy && target.isEmpty()) {
        SliderRow("Quality", s.quality.toFloat(), { set(s.copy(quality = it.roundToInt())) }, 30f..100f, "${s.quality}")
    }
    TextInput("Compress to at most (KB, optional)", target, {
        target = it
        set(model.exportSettings.copy(targetBytes = it.toLongOrNull()?.takeIf { v -> v > 0 }?.times(1024)))
    }, placeholder = "No limit")
    Hint("Saved pictures contain no location, camera or other metadata.")
}

@Composable
private fun PhotoExport(model: PhotoModel) {
    ExportPanel(
        model.services, PhotoModel.TOOL, { model.close() }, "Export picture", model.committed != null,
        { model.export() },
    ) { PhotoExportFields(model) }
}

/** Ready-made looks for the blur brush; the sliders below still allow any value. */
private class BlurPreset(val label: String, val style: ObscureStyle, val strength: Float)

private val BLUR_PRESETS = listOf(
    BlurPreset("Soft", ObscureStyle.BLUR, 0.25f),
    BlurPreset("Medium", ObscureStyle.BLUR, 0.55f),
    BlurPreset("Heavy", ObscureStyle.BLUR, 0.9f),
    BlurPreset("Fine pixels", ObscureStyle.PIXELATE, 0.25f),
    BlurPreset("Mosaic", ObscureStyle.PIXELATE, 0.7f),
)

/** The Stretch tool: brushes that push, turn, pinch and swell the picture, plus undo and restore. */
@Composable
private fun StretchControls(model: PhotoModel) {
    val session = model.liquify
    if (session == null) {
        Hint("Preparing the picture")
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        STRETCH_BRUSHES.forEach { (kind, label, icon) ->
            val on = session.brush == kind
            Column(
                Modifier.weight(1f).clip(Ui.Corner).background(if (on) Ui.AccentSoft else androidx.compose.ui.graphics.Color.Transparent)
                    .clickable(role = Role.Tab, onClickLabel = label) { session.brush = kind }
                    .padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(icon, null, size = 24, color = if (on) Ui.Accent else Ui.Text)
                Label(label, size = 10, color = if (on) Ui.Accent else Ui.Muted, maxLines = 1)
            }
        }
    }
    SliderRow("Size", session.size, { session.size = it }, 0.03f..0.3f, "${(session.size * 100).roundToInt()}")
    SliderRow("Strength", session.strength, { session.strength = it }, 0.1f..1f, "${(session.strength * 100).roundToInt()}")
    var tick by remember { mutableStateOf(0) }
    ActionGrid(
        listOf(
            GridAction(R.drawable.ic_t_undo, "Undo", enabled = session.editor.canUndo || tick < 0) {
                if (session.editor.undo()) session.redraw()
                tick++
            },
            GridAction(R.drawable.ic_t_redo, "Redo", enabled = session.editor.canRedo || tick < 0) {
                if (session.editor.redo()) session.redraw()
                tick++
            },
            GridAction(R.drawable.ic_t_reset, "Reset") {
                session.editor.reset()
                session.redraw()
                tick++
            },
        ),
        columns = 3,
    )
}

private val STRETCH_BRUSHES = listOf(
    Triple(WarpBrush.WARP, "Warp", R.drawable.ic_t_warp),
    Triple(WarpBrush.SWIRL_CCW, "Swirl CCW", R.drawable.ic_t_swirlccw),
    Triple(WarpBrush.SWIRL_CW, "Swirl CW", R.drawable.ic_t_swirlcw),
    Triple(WarpBrush.SQUEEZE, "Squeeze", R.drawable.ic_t_squeeze),
    Triple(WarpBrush.INFLATE, "Inflate", R.drawable.ic_t_inflate),
    Triple(WarpBrush.RESTORE, "Restore", R.drawable.ic_t_restore),
)
