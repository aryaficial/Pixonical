package com.mediastudio.app.studio.visual

import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.size
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.R
import com.mediastudio.app.studio.video.GridAction
import com.mediastudio.app.studio.video.ActionRow
import com.mediastudio.app.studio.video.IconAction
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.ChipRow
import com.mediastudio.app.studio.ColorPicker
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.studio.Dial
import com.mediastudio.app.studio.EditorPanel
import com.mediastudio.app.studio.EditorTopBar
import com.mediastudio.app.studio.ExportPanel
import com.mediastudio.app.studio.InfoDialog
import com.mediastudio.app.studio.RoundButton
import com.mediastudio.app.studio.StartCard
import com.mediastudio.app.studio.ToolEntry
import com.mediastudio.app.studio.ToolStrip
import com.mediastudio.app.studio.photo.Thumbnail
import com.mediastudio.app.studio.rememberMultiPicker
import com.mediastudio.app.studio.rememberPicker
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.Format
import com.mediastudio.core.InfoSection
import com.mediastudio.core.MediaException
import com.mediastudio.core.MediaInspector
import com.mediastudio.core.SourceFiles
import com.mediastudio.image.draw.FontCatalog
import com.mediastudio.video.VideoQuality
import com.mediastudio.video.visual.VisualAspect
import com.mediastudio.video.visual.VisualStyle

private val SOUNDS = listOf("audio/*", "video/*")
private val PICTURES = listOf("image/*")

@Composable
fun VisualScreen(onClose: () -> Unit) {
    val model: VisualModel = viewModel()
    val sound = rememberPicker { model.open(it) }
    if (model.audio == null) {
        Column(Modifier.fillMaxSize().background(Ui.Background)) {
            TopBar("Audio visualiser", onClose)
            Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    StartCard(
                        R.drawable.ic_t_visual, "Choose a sound",
                        "Turn music or speech into an animated video",
                    ) { sound(SOUNDS) }
                    model.message?.let { Label(it, color = Ui.Red, size = 13) }
                }
                model.busy?.let { Busy(it) }
            }
        }
    } else VisualWorkspace(model, { sound(SOUNDS) }, onClose)
}

@Composable
private fun VisualWorkspace(model: VisualModel, changeSound: () -> Unit, onClose: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    fun close() {
        if (model.changed) leaving = true else onClose()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.pause() }
    BackHandler { if (model.panel != null) model.done() else close() }
    Column(Modifier.fillMaxSize().background(Ui.Stage).imePadding()) {
        EditorTopBar(
            ::close, model.history.canUndo, model.history.canRedo, { model.undo() }, { model.redo() },
            { model.open(VisualPanel.EXPORT) }, !model.building,
        ) {
            RoundButton(R.drawable.ic_t_info, "Information", { info = true })
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(8.dp), contentAlignment = Alignment.Center) {
            Stage(model)
            if (model.building) Building()
            else if (model.buffering) Busy("Preparing sound")
            model.message?.let { text ->
                Box(Modifier.align(Alignment.TopCenter).padding(10.dp)) {
                    Column(
                        Modifier.clip(Ui.Corner).background(Ui.Surface).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Label(text, color = Ui.Red, size = 13)
                        AppButton("Dismiss", { model.message = null })
                    }
                }
            }
        }
        if (model.panel != VisualPanel.EXPORT) {
            Row(
                Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoundButton(
                    if (model.playing) R.drawable.ic_t_pause else R.drawable.ic_t_play,
                    if (model.playing) "Pause" else "Play", { model.toggle() }, filled = true,
                    enabled = !model.building,
                )
                Box(Modifier.weight(1f)) {
                    SliderRow(
                        "",
                        model.position / 1_000_000f, { model.seek((it * 1_000_000).toLong()) },
                        0f..(model.durationUs / 1_000_000f).coerceAtLeast(0.1f),
                        "${Format.duration(model.position / 1000)} / ${Format.duration(model.durationUs / 1000)}",
                    )
                }
            }
        }
        AnimatedContent(model.panel, label = "visualiser panel") { panel ->
            if (panel == null) {
                fun tool(icon: Int, label: String, target: VisualPanel) = ToolEntry(icon, label) { model.open(target) }
                ToolStrip(
                    listOf(
                        tool(R.drawable.ic_t_visual, "Style", VisualPanel.STYLE),
                        tool(R.drawable.ic_t_palette, "Colours", VisualPanel.COLORS),
                        tool(R.drawable.ic_t_background, "Background", VisualPanel.BACKGROUND),
                        tool(R.drawable.ic_t_move, "Position", VisualPanel.PLACE),
                        tool(R.drawable.ic_t_text, "Titles", VisualPanel.TEXT),
                        tool(R.drawable.ic_t_ratio, "Shape", VisualPanel.SHAPE),
                        ToolEntry(R.drawable.ic_t_replace, "Sound") { changeSound() },
                    )
                )
            } else VisualPanelContent(model, panel)
        }
    }
    if (leaving) ConfirmDialog(
        "Leave without exporting?", "This design will be lost.", "Leave",
        {
            leaving = false
            onClose()
        },
        { leaving = false },
    )
    if (info) SoundInfo(model) { info = false }
}

/** The preview. Drag to move the visual and pinch to size it. */
@Composable
private fun Stage(model: VisualModel) {
    val config = model.config
    Box(
        Modifier.aspectRatio(config.aspect.width.toFloat() / config.aspect.height).clip(Ui.Corner)
            .background(Ui.Raised).pointerInput(model) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    model.commit()
                    val base = model.config
                    var moved = false
                    var pan = androidx.compose.ui.geometry.Offset.Zero
                    var zoom = 1f
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        event.changes.forEach { it.consume() }
                        pan += event.calculatePan()
                        zoom *= event.calculateZoom()
                        if (!moved && pan.getDistance() < viewConfiguration.touchSlop && zoom == 1f) continue
                        moved = true
                        var x = (base.x + pan.x / size.width).coerceIn(0f, 1f)
                        var y = (base.y + pan.y / size.height).coerceIn(0f, 1f)
                        // The middle attracts.
                        if (kotlin.math.abs(x - 0.5f) < 0.02f) x = 0.5f
                        if (kotlin.math.abs(y - 0.5f) < 0.02f) y = 0.5f
                        model.adjust { it.copy(x = x, y = y, size = (base.size * zoom).coerceIn(0.3f, 2.5f)) }
                    }
                    if (moved) model.commit() else model.toggle()
                }
            },
    ) {
        val frame = model.preview
        if (frame != null) {
            // A new wrapper for every frame makes the changed picture redraw.
            val image = remember(frame.number) { frame.bitmap.asImageBitmap() }
            Image(image, "Visualiser preview", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        }
    }
}

@Composable
private fun VisualPanelContent(model: VisualModel, panel: VisualPanel) {
    if (panel == VisualPanel.EXPORT) {
        VisualExport(model)
        return
    }
    EditorPanel(panel.title, { model.done() }, maxHeight = 260) {
        val config = model.config
        when (panel) {
            VisualPanel.STYLE -> {
                var group by remember { mutableStateOf(config.style.group) }
                ChipRow(VisualStyle.entries.map { it.group }.distinct(), group, { it }) { group = it }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    VisualStyle.entries.filter { it.group == group }.forEach { style ->
                        Thumbnail(model.thumbnails[style], style.label, style == config.style) {
                            model.edit { it.copy(style = style) }
                        }
                    }
                }
                Hint("Press play to see it move with your sound.")
            }
            VisualPanel.COLORS -> {
                var second by remember { mutableStateOf(false) }
                ChipRow(listOf(false, true), second, { if (it) "Second colour" else "Main colour" }) { second = it }
                ColorPicker(
                    if (second) config.color2 else config.color,
                    { c -> model.adjust { if (second) it.copy(color2 = c) else it.copy(color = c) } },
                    { model.commit() },
                )
                Label("Palettes", size = 13)
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PRESETS.forEach { (label, colors) ->
                        val chosen = config.color == colors[0].toInt() && config.color2 == colors[1].toInt() &&
                            config.background == colors[2].toInt() && config.background2 == colors[3].toInt()
                        Column(
                            Modifier.clickable(role = Role.Button) {
                                model.edit {
                                    it.copy(
                                        color = colors[0].toInt(), color2 = colors[1].toInt(),
                                        background = colors[2].toInt(), background2 = colors[3].toInt(),
                                    )
                                }
                            },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            // The background gradient with the two drawing colours as bars on it.
                            Row(
                                Modifier.size(width = 64.dp, height = 48.dp).clip(Ui.Corner)
                                    .background(Brush.verticalGradient(listOf(Color(colors[2].toInt()), Color(colors[3].toInt()))))
                                    .border(2.dp, if (chosen) Ui.Accent else Ui.Line, Ui.Corner),
                                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                listOf(14 to 0, 28 to 1, 20 to 0).forEach { (tall, which) ->
                                    Box(Modifier.size(width = 6.dp, height = tall.dp).background(Color(colors[which].toInt()), Ui.Pill))
                                }
                            }
                            Label(label, size = 11, color = if (chosen) Ui.Accent else Ui.Muted)
                        }
                    }
                }
            }
            VisualPanel.BACKGROUND -> BackgroundControls(model)
            VisualPanel.PLACE -> {
                Hint("You can also drag and pinch the preview.")
                Dial("Across", config.x, 0f..1f, 0.5f, { v -> model.adjust { it.copy(x = v) } }, { model.commit() })
                Dial("Down", config.y, 0f..1f, 0.5f, { v -> model.adjust { it.copy(y = v) } }, { model.commit() })
                Dial("Size", config.size, 0.3f..2.5f, 1f, { v -> model.adjust { it.copy(size = v) } }, { model.commit() })
                Dial(
                    "Reaction", config.strength, 0.3f..2f, 1f, { v -> model.adjust { it.copy(strength = v) } },
                    { model.commit() },
                )
                Dial(
                    "Smoothness", config.smoothing, 0f..1f, 0.5f, { v -> model.adjust { it.copy(smoothing = v) } },
                    { model.commit() },
                )
            }
            VisualPanel.TEXT -> {
                TextInput(
                    "Title", config.title, { v -> model.adjust { it.copy(title = v.take(60)) } },
                    numbersOnly = false, placeholder = "No title",
                )
                TextInput(
                    "Second line", config.subtitle, { v -> model.adjust { it.copy(subtitle = v.take(80)) } },
                    numbersOnly = false, placeholder = "Artist, episode…",
                )
                Label("Font", size = 13)
                val context = LocalContext.current
                val faces = remember { com.mediastudio.image.draw.Typefaces(context.applicationContext) }
                androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(FontCatalog.fonts.size) { index ->
                        val font = FontCatalog.fonts[index]
                        val chosen = font.id == FontCatalog.of(config.font).id
                        val family = remember(font.id) { androidx.compose.ui.text.font.FontFamily(faces.get(font.id)) }
                        Column(
                            Modifier.size(width = 72.dp, height = 58.dp).clip(Ui.Corner)
                                .background(if (chosen) Ui.AccentSoft else Ui.Raised)
                                .border(2.dp, if (chosen) Ui.Accent else Color.Transparent, Ui.Corner)
                                .clickable(role = Role.Button) { model.edit { it.copy(font = font.id) } }.padding(4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            androidx.compose.material3.Text("Ag", color = Ui.Text, fontFamily = family, fontSize = 22.sp, maxLines = 1)
                            Label(font.label, size = 10, color = Ui.Muted, maxLines = 1)
                        }
                    }
                }
                Label("Title colour", size = 13)
                ColorPicker(config.titleColor, { c -> model.adjust { it.copy(titleColor = c) } }, { model.commit() })
                SliderRow(
                    "Height of titles", config.titleY, { v -> model.adjust { it.copy(titleY = v) } }, 0.05f..0.92f,
                    onDone = { model.commit() },
                )
            }
            VisualPanel.SHAPE -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VisualAspect.entries.forEach { aspect ->
                        ShapeTile(aspect, config.aspect == aspect, Modifier.weight(1f)) {
                            model.edit { it.copy(aspect = aspect) }
                        }
                    }
                    IconAction(
                        R.drawable.ic_t_timeline, "Progress", Modifier.weight(1f), on = config.progressBar,
                    ) { model.edit { it.copy(progressBar = !config.progressBar) } }
                }
            }
            VisualPanel.EXPORT -> Unit
        }
    }
}

/** Main, second, background and second background colour. */
private val PRESETS = listOf(
    "Azure" to longArrayOf(0xFF6EA8FF, 0xFFA8E4FF, 0xFF0D0F14, 0xFF112447),
    "Dusk" to longArrayOf(0xFF8B7BFF, 0xFFFF7AA8, 0xFF0E0F1A, 0xFF2A1B4A),
    "Ocean" to longArrayOf(0xFF45D5FF, 0xFF1FC8A9, 0xFF04121F, 0xFF0B3A55),
    "Ember" to longArrayOf(0xFFFFC83D, 0xFFFF3B5C, 0xFF170705, 0xFF451308),
    "Neon" to longArrayOf(0xFF39FF9C, 0xFFFF2BD6, 0xFF050008, 0xFF140026),
    "Paper" to longArrayOf(0xFF23242F, 0xFF6B5BFF, 0xFFF6F1E7, 0xFFE8DFCF),
    "Mono" to longArrayOf(0xFFFFFFFF, 0xFF9EA3B5, 0xFF000000, 0xFF1B1C22),
)

@Composable
private fun BackgroundControls(model: VisualModel) {
    val config = model.config
    val pick = rememberPicker { model.setImage(it) }
    var second by remember { mutableStateOf(false) }
    ActionRow(
        GridAction(R.drawable.ic_t_image, if (config.image == null) "Choose picture" else "Change picture") { pick(PICTURES) },
        GridAction(R.drawable.ic_t_trash, "Remove picture", enabled = config.image != null) { model.edit { it.copy(image = null) } },
    )
    if (config.image != null) {
        SliderRow(
            "Blur", config.imageBlur, { v -> model.adjust { it.copy(imageBlur = v) } }, onDone = { model.commit() },
        )
        SliderRow(
            "Darken", config.imageDim, { v -> model.adjust { it.copy(imageDim = v) } }, onDone = { model.commit() },
        )
        Hint("Round styles also show the picture in their centre.")
    } else {
        ChipRow(listOf(false, true), second, { if (it) "Bottom colour" else "Top colour" }) { second = it }
        if (second) ColorPicker(
            config.background2,
            { c -> model.adjust { it.copy(background2 = c) } }, { model.commit() },
            none = "Same as top", onNone = { model.adjust { it.copy(background2 = null) } },
        ) else ColorPicker(
            config.background, { c -> model.adjust { it.copy(background = c) } }, { model.commit() },
        )
    }
}

@Composable
private fun VisualExport(model: VisualModel) {
    val others = rememberMultiPicker { uris ->
        if (!model.exportOthers(uris)) model.message = "Another task is still running."
    }
    ExportPanel(
        model.services, VisualModel.TOOL, { model.done() },
        button = "Export video", enabled = model.audio != null, onExport = { model.export() },
    ) {
        val settings = model.exportSettings
        Choice("Resolution", listOf(480, 720, 1080, 1440), settings.shortSide, {
            model.exportSettings = settings.copy(shortSide = it)
        }, { "${it}p" })
        Choice("Frames per second", listOf(24, 30, 60), settings.fps, {
            model.exportSettings = settings.copy(fps = it)
        }, { "$it" })
        Choice("Quality", VideoQuality.entries, settings.quality, {
            model.exportSettings = settings.copy(quality = it)
        }, { it.label })
        ToggleRow("HEVC (smaller files, newer players)", settings.hevc, {
            model.exportSettings = settings.copy(hevc = it)
        })
        val (w, h) = model.config.size(settings.shortSide)
        Hint("$w × $h · ${Format.duration(model.durationUs / 1000)}")
        ActionRow(GridAction(R.drawable.ic_t_batch, "Use on more sounds") { others(SOUNDS) })
    }
}

@Composable
private fun SoundInfo(model: VisualModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val sections by produceState<List<InfoSection>?>(null, model.audio) {
        val uri = model.audio ?: return@produceState
        value = try {
            MediaInspector.inspect(context, SourceFiles.describe(context, android.net.Uri.parse(uri)))
        } catch (e: MediaException) {
            listOf(InfoSection("Sound", listOf("Details" to (e.message ?: "Not available"))))
        }
    }
    InfoDialog("Information", sections, onClose)
}

/** Shown over the picture while the visualisation is built; playing waits until it is done. */
@Composable
private fun Building() {
    val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "building")
    val phase by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = androidx.compose.animation.core.infiniteRepeatable(
            animation = androidx.compose.animation.core.tween(
                durationMillis = 1100,
                easing = androidx.compose.animation.core.LinearEasing,
            ),
        ),
        label = "bars",
    )
    Box(
        Modifier.fillMaxSize().background(Ui.Stage.copy(alpha = 0.82f))
            .clickable(onClick = {}),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            androidx.compose.foundation.Canvas(Modifier.size(width = 120.dp, height = 64.dp)) {
                val bars = 9
                val gap = size.width / bars
                for (i in 0 until bars) {
                    val level = 0.2f + 0.8f * kotlin.math.abs(kotlin.math.sin((phase * 2f * Math.PI + i * 0.65).toFloat()))
                    val h = size.height * level
                    drawRoundRect(
                        Ui.Accent, androidx.compose.ui.geometry.Offset(i * gap + gap * 0.18f, (size.height - h) / 2f),
                        androidx.compose.ui.geometry.Size(gap * 0.64f, h),
                        androidx.compose.ui.geometry.CornerRadius(gap * 0.32f),
                    )
                }
            }
            Label("Building your visualisation", bold = true)
            Label("Playback starts when it is ready", size = 12, color = Ui.Muted)
        }
    }
}

/** A picture shape drawn as a small frame of its own proportions, over its name. */
@Composable
private fun ShapeTile(aspect: VisualAspect, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colour = if (on) Ui.Accent else Ui.Text
    Column(
        modifier.clip(Ui.Corner).background(if (on) Ui.AccentSoft else Ui.Raised)
            .selectable(on, role = androidx.compose.ui.semantics.Role.Button, onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
            val box = 18.dp.toPx()
            val ratio = aspect.width.toFloat() / aspect.height
            val w = if (ratio >= 1f) box else box * ratio
            val h = if (ratio >= 1f) box / ratio else box
            drawRoundRect(
                colour, androidx.compose.ui.geometry.Offset((size.width - w) / 2, (size.height - h) / 2),
                androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(2.5.dp.toPx()),
                style = androidx.compose.ui.graphics.drawscope.Stroke(1.8.dp.toPx()),
            )
        }
        Label(aspect.label, size = 10, color = if (on) Ui.Accent else Ui.Muted, maxLines = 1)
    }
}
