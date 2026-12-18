package com.mediastudio.app.studio.pdf

import com.mediastudio.app.ui.OptionChips
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.R
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.Chip
import com.mediastudio.app.studio.ChipRow
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.studio.EditorPanel
import com.mediastudio.app.studio.EditorTopBar
import com.mediastudio.app.studio.ExportPanel
import com.mediastudio.app.studio.FileInfoDialog
import com.mediastudio.app.studio.RoundButton
import com.mediastudio.app.studio.StartCard
import com.mediastudio.app.studio.ToolEntry
import com.mediastudio.app.studio.ToolStrip
import com.mediastudio.app.studio.rememberMultiPicker
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import com.mediastudio.pdf.FitMode
import com.mediastudio.pdf.Orientation
import com.mediastudio.pdf.PageFormat
import com.mediastudio.pdf.PageSize
import com.mediastudio.pdf.PdfPageItem
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val PICTURES = listOf("image/*")
private val DOCUMENTS = listOf("application/pdf")
private val EITHER = listOf("application/pdf", "image/*")

@Composable
fun PdfScreen(onClose: () -> Unit) {
    val model: PdfModel = viewModel()
    val add = rememberMultiPicker { model.add(it) }
    if (model.committed.pages.isEmpty() && !model.history.canUndo && !model.history.canRedo) {
        fun choose(purpose: PdfStart, types: List<String>) {
            model.begin(purpose)
            add(types)
        }
        Column(Modifier.fillMaxSize().background(Ui.Background)) {
            TopBar("PDF workspace", onClose)
            Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    StartCard(R.drawable.ic_t_imagespdf, "Pictures to PDF", "Make a document, one picture per page") {
                        choose(PdfStart.CREATE, PICTURES)
                    }
                    StartCard(R.drawable.ic_t_pdfmerge, "Merge and arrange", "Join PDFs, then reorder, turn or delete pages") {
                        choose(PdfStart.ORGANISE, DOCUMENTS)
                    }
                    StartCard(R.drawable.ic_t_pdfimages, "Extract from a PDF", "Save its pictures, or its pages as pictures") {
                        choose(PdfStart.EXTRACT, DOCUMENTS)
                    }
                    model.message?.let { Label(it, color = Ui.Red, size = 13) }
                }
                model.busy?.let { Busy(it) }
            }
        }
    } else PdfWorkspace(model, add, onClose)
}

@Composable
private fun PdfWorkspace(model: PdfModel, add: (List<String>) -> Unit, onClose: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    fun close() {
        if (model.changed) leaving = true else onClose()
    }
    BackHandler {
        when {
            model.viewing != null -> model.viewing = null
            model.panel != null -> model.done()
            model.selected.isNotEmpty() -> model.selected = emptySet()
            else -> close()
        }
    }
    val project = model.project
    Box(Modifier.fillMaxSize().background(Ui.Stage)) {
        Column(Modifier.fillMaxSize()) {
            EditorTopBar(
                ::close, model.history.canUndo, model.history.canRedo, { model.undo() }, { model.redo() },
                { model.open(PdfPanel.EXPORT) }, model.busy == null && model.committed.pages.isNotEmpty(),
            ) {
                RoundButton(R.drawable.ic_t_info, "Information", { info = true }, project.pages.isNotEmpty())
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val chosen = model.selected.size
                Label(
                    "${project.pages.size} page(s)" + if (chosen > 0) "  ·  $chosen selected" else "",
                    Modifier.weight(1f), size = 13, color = Ui.Muted,
                )
                val all = chosen == project.pages.size && chosen > 0
                Chip(if (all) "Clear" else "Select all", false, {
                    if (all) model.selected = emptySet() else model.selectAll()
                }, project.pages.isNotEmpty())
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (project.pages.isEmpty()) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        AppButton("Add pages", { add(EITHER) }, primary = true)
                    }
                } else PageGrid(model)
                model.busy?.let { Busy(it) }
                model.message?.let { text ->
                    Box(Modifier.align(Alignment.TopCenter).padding(10.dp)) {
                        Column(
                            Modifier.clip(Ui.Corner).background(Ui.Surface).border(1.dp, Ui.Line, Ui.Corner)
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Label(text, color = Ui.Red, size = 13)
                            AppButton("Dismiss", { model.message = null })
                        }
                    }
                }
            }
            when (model.panel) {
                PdfPanel.PAPER -> PaperPanel(model)
                PdfPanel.EXPORT -> PdfExportPanel(model)
                null -> PdfTools(model, add)
            }
        }
        model.viewing?.let { PageViewer(model, it) }
    }
    if (leaving) {
        ConfirmDialog(
            "Leave without saving?", "The page changes have not been saved as a PDF. Your files are not affected.",
            "Leave", {
                leaving = false
                onClose()
            }, { leaving = false },
        )
    }
    if (info) PageSourceInfo(model) { info = false }
}

@Composable
private fun PdfTools(model: PdfModel, add: (List<String>) -> Unit) {
    val ids = model.selected
    if (ids.isEmpty()) {
        val any = model.project.pages.isNotEmpty()
        ToolStrip(
            listOf(
                ToolEntry(R.drawable.ic_t_pdfmerge, "Add PDF") { add(DOCUMENTS) },
                ToolEntry(R.drawable.ic_t_addphoto, "Add picture") { add(PICTURES) },
                ToolEntry(R.drawable.ic_t_imagespdf, "Paper", any) { model.open(PdfPanel.PAPER) },
                ToolEntry(R.drawable.ic_t_reorder, "Reverse", model.project.pages.size > 1) { model.reverse() },
                ToolEntry(R.drawable.ic_t_extractpage, "Extract", any) {
                    model.output = if (model.project.pages.any { model.project.source(it).isPdf }) {
                        PdfOutput.EMBEDDED
                    } else PdfOutput.PICTURES
                    model.open(PdfPanel.EXPORT)
                },
                ToolEntry(R.drawable.ic_t_export, "Save PDF", any) {
                    model.output = PdfOutput.DOCUMENT
                    model.open(PdfPanel.EXPORT)
                },
            )
        )
    } else {
        val first = model.project.pages.firstOrNull { it.id in ids }
        ToolStrip(
            listOf(
                ToolEntry(R.drawable.ic_t_eye, "View", first != null) { model.viewing = first?.id },
                ToolEntry(R.drawable.ic_t_rotateleft, "Turn left") { model.rotate(-1) },
                ToolEntry(R.drawable.ic_t_rotate, "Turn right") { model.rotate(1) },
                ToolEntry(R.drawable.ic_t_left, "Earlier") { model.shift(-1) },
                ToolEntry(R.drawable.ic_t_right, "Later") { model.shift(1) },
                ToolEntry(R.drawable.ic_t_up, "To start") { model.gather(true) },
                ToolEntry(R.drawable.ic_t_down, "To end") { model.gather(false) },
                ToolEntry(R.drawable.ic_t_copypage, "Duplicate") { model.duplicate() },
                ToolEntry(R.drawable.ic_t_reorder, "Reverse", ids.size > 1) { model.reverse() },
                ToolEntry(R.drawable.ic_t_deletepage, "Delete") { model.delete() },
                ToolEntry(R.drawable.ic_t_extractpage, "Save these") { model.open(PdfPanel.EXPORT) },
            ),
            onBack = { model.selected = emptySet() },
        )
    }
}

/** The key of the page under [position], measured from the grid's top left corner. */
private fun LazyGridState.pageAt(position: Offset) = layoutInfo.visibleItemsInfo.firstOrNull {
    val x = position.x - it.offset.x
    val y = position.y + layoutInfo.viewportStartOffset - it.offset.y
    x >= 0 && y >= 0 && x < it.size.width && y < it.size.height
}

@Composable
private fun PageGrid(model: PdfModel) {
    val grid = rememberLazyGridState()
    var dragged by remember { mutableStateOf<Int?>(null) }
    var finger by remember { mutableStateOf(Offset.Zero) }
    var height by remember { mutableStateOf(0) }
    val haptic = LocalHapticFeedback.current

    fun reorder() {
        val id = dragged ?: return
        val over = grid.pageAt(finger) ?: return
        if (over.key != id) model.adjust { it.move(id, over.index) }
    }
    // Scrolls while a page is held near the top or bottom edge.
    LaunchedEffect(dragged) {
        while (dragged != null) {
            val edge = height / 7f
            val speed = when {
                finger.y < edge -> finger.y - edge
                finger.y > height - edge -> finger.y - (height - edge)
                else -> 0f
            }
            if (speed != 0f) {
                grid.scrollBy(speed / 4)
                reorder()
            }
            delay(16)
        }
    }
    fun drop() {
        dragged = null
        model.commit()
    }
    Box(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp),
            Modifier.fillMaxSize().pointerInput(model) {
                height = size.height
                detectDragGesturesAfterLongPress(
                    onDragStart = { position ->
                        height = size.height
                        finger = position
                        dragged = grid.pageAt(position)?.key as? Int
                        if (dragged != null) haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    },
                    onDragEnd = { drop() },
                    onDragCancel = { drop() },
                ) { change, _ ->
                    change.consume()
                    finger = change.position
                    reorder()
                }
            },
            state = grid,
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(model.project.pages, key = { it.id }) { item ->
                val number = model.project.pages.indexOf(item) + 1
                PageCell(
                    model, item, number, item.id in model.selected, item.id == dragged, Modifier.animateItem(),
                )
            }
        }
    }
}

/** A page picture with the extra rotation applied. The box is square, so turning never clips. */
@Composable
private fun PagePicture(model: PdfModel, item: PdfPageItem, side: Int, description: String, modifier: Modifier) {
    val source = model.project.source(item)
    val bitmap by produceState(
        if (side <= PdfModel.THUMBNAIL_SIDE) model.cached(item) else null, source.uri, item.page, side,
    ) {
        value = model.picture(item, side)
    }
    // Turns by the shortest way round, so the fourth quarter turn does not spin back.
    var target by remember(item.id) { mutableFloatStateOf(item.turns * 90f) }
    LaunchedEffect(item.turns) {
        target += (item.turns * 90f - target).mod(360f).let { if (it > 180f) it - 360f else it }
    }
    val angle by animateFloatAsState(target, label = "turn")
    Box(modifier, contentAlignment = Alignment.Center) {
        val shown = bitmap
        if (shown == null) Label("…", color = Ui.Muted)
        else Image(
            shown.asImageBitmap(), description,
            Modifier.fillMaxSize().graphicsLayer { rotationZ = angle }, contentScale = ContentScale.Fit,
        )
    }
}

@Composable
private fun PageCell(
    model: PdfModel, item: PdfPageItem, number: Int, chosen: Boolean, held: Boolean, modifier: Modifier,
) {
    Column(
        modifier.graphicsLayer {
            scaleX = if (held) 1.08f else 1f
            scaleY = if (held) 1.08f else 1f
            alpha = if (held) 0.85f else 1f
        }.clip(Ui.Corner).background(if (chosen || held) Ui.AccentSoft else Ui.Surface)
            .border(if (chosen || held) 2.dp else 1.dp, if (chosen || held) Ui.Accent else Ui.Line, Ui.Corner)
            .clickable(onClickLabel = "Select page $number", role = Role.Checkbox) { model.toggle(item.id) }
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        PagePicture(model, item, PdfModel.THUMBNAIL_SIDE, "Page $number", Modifier.fillMaxWidth().aspectRatio(1f))
        Label("$number", size = 12, bold = chosen, color = if (chosen) Ui.Accent else Ui.Text)
        Label(model.project.source(item).name, size = 10, color = Ui.Muted, maxLines = 1)
    }
}

@Composable
private fun PageViewer(model: PdfModel, id: Int) {
    val pages = model.project.pages
    val index = pages.indexOfFirst { it.id == id }
    if (index < 0) return
    val item = pages[index]
    Column(
        // Takes all taps, so nothing behind can be pressed.
        Modifier.fillMaxSize().background(Ui.Stage).pointerInput(Unit) {},
    ) {
        Row(
            Modifier.fillMaxWidth().background(Ui.Surface).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            RoundButton(R.drawable.ic_t_close, "Close page view", { model.viewing = null })
            Label("Page ${index + 1} of ${pages.size}", Modifier.weight(1f).padding(start = 6.dp), bold = true)
            RoundButton(R.drawable.ic_t_rotate, "Turn page", { model.edit { it.rotate(setOf(id), 1) } })
        }
        PagePicture(model, item, 1600, "Page ${index + 1}", Modifier.weight(1f).fillMaxWidth().padding(12.dp))
        Row(
            Modifier.fillMaxWidth().background(Ui.Surface).padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            RoundButton(R.drawable.ic_t_left, "Previous page", { model.viewing = pages[index - 1].id }, index > 0)
            Label(model.project.source(item).name, Modifier.weight(1f).padding(10.dp), size = 12, maxLines = 1)
            RoundButton(
                R.drawable.ic_t_right, "Next page", { model.viewing = pages[index + 1].id }, index < pages.lastIndex,
            )
        }
    }
}

@Composable
private fun PaperSettings(model: PdfModel) {
    val options = model.options
    OptionChips(PageSize.entries, options.size, { model.options = options.copy(size = it) }, { it.label }, title = "Paper size")
    if (options.size != PageSize.FIT_IMAGE) {
        OptionChips(Orientation.entries, options.orientation, { model.options = options.copy(orientation = it) }, { it.label }, title = "Direction")
        OptionChips(FitMode.entries, options.fit, { model.options = options.copy(fit = it) }, { it.label }, title = "Picture placement")
    }
    SliderRow(
        "Margins", options.marginMm, { model.options = options.copy(marginMm = it) }, 0f..30f,
        text = "${options.marginMm.roundToInt()} mm",
    )
    OptionChips(
        listOf(0, 3000, 2000, 1200), options.maxSide, { model.options = options.copy(maxSide = it) },
        { if (it == 0) "Full quality" else "$it px" }, title = "Picture size limit",
    )
}

@Composable
private fun PaperPanel(model: PdfModel) {
    EditorPanel("Paper for picture pages", { model.done() }, maxHeight = 320) {
        PaperSettings(model)
        Hint("These settings shape pages made from pictures. Pages from PDFs keep their own size.")
    }
}

@Composable
private fun PdfExportPanel(model: PdfModel) {
    val project = model.committed
    val items = model.exportPages()
    val hasPdf = items.any { project.source(it).isPdf }
    val possible = items.isNotEmpty() && (model.output != PdfOutput.EMBEDDED || hasPdf)
    ExportPanel(
        model.services, PdfModel.TOOL, { model.done() }, "${model.output.button} (${items.size} page(s))",
        possible, { model.export() },
    ) {
        OptionChips(PdfOutput.entries, model.output, { model.output = it }, { it.label })
        if (model.selected.isNotEmpty() && model.selected.size < project.pages.size) {
            OptionChips(listOf(true, false), model.onlySelected, { model.onlySelected = it }, { if (it) "Selected pages" else "All pages" })
        }
        TextInput("File name", model.name, { model.name = it }, numbersOnly = false, placeholder = "document")
        when (model.output) {
            PdfOutput.DOCUMENT -> if (items.any { !project.source(it).isPdf }) PaperSettings(model)
            else Hint("Pages are copied as they are, so text stays selectable and pictures keep their quality.")
            PdfOutput.PICTURES -> {
                OptionChips(PageFormat.entries, model.format, { model.format = it }, { it.label }, title = "Format")
                if (hasPdf) {
                    OptionChips(listOf(100, 150, 200, 300), model.dpi, { model.dpi = it }, { "$it DPI" }, title = "Sharpness of PDF pages")
                }
                if (model.format != PageFormat.PNG) {
                    SliderRow(
                        "Quality", model.quality, { model.quality = it }, 40f..100f,
                        text = "${model.quality.toInt()}",
                    )
                }
            }
            PdfOutput.EMBEDDED -> Hint(
                if (hasPdf) {
                    "Saves the pictures stored in the PDF at their own resolution. JPEG pictures are copied " +
                        "unchanged; others are saved as PNG."
                } else "None of these pages came from a PDF."
            )
        }
    }
}

@Composable
private fun PageSourceInfo(model: PdfModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val project = model.project
    val item = project.pages.firstOrNull { it.id in model.selected } ?: project.pages.firstOrNull()
    if (item == null) {
        onClose()
        return
    }
    val source = project.source(item)
    val file by produceState<SourceFile?>(null, source.uri) {
        value = try {
            SourceFiles.describe(context, Uri.parse(source.uri))
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
    file?.let { FileInfoDialog(it, onClose) }
}
