package com.mediastudio.app.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.Input
import com.mediastudio.app.MediaStudioApp
import com.mediastudio.app.R
import com.mediastudio.app.Services
import com.mediastudio.app.Tool
import com.mediastudio.app.studio.FileInfoDialog
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.JobState
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import com.mediastudio.core.forEach
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/** Selected files and editor settings of one open tool. Survives rotation. */
class ToolModel(app: Application) : AndroidViewModel(app) {
    val services: Services = (app as MediaStudioApp).services
    var files by mutableStateOf<List<SourceFile>>(emptyList())
        private set
    var loading by mutableStateOf(false)
        private set
    /** The playing point of the file on the canvas, in seconds; trim bars draw it. */
    var playhead by mutableFloatStateOf(0f)
    var error by mutableStateOf<String?>(null)
    private var loadJob: Job? = null
    private val states = HashMap<String, MutableState<*>>()
    private val resources = HashMap<String, Pair<Any, (Any) -> Unit>>()

    /** A setting remembered while the tool is open. Include the file in [key] when it depends on it. */
    @Suppress("UNCHECKED_CAST")
    fun <T> state(key: String, default: () -> T): MutableState<T> =
        states.getOrPut(key) { mutableStateOf(default()) } as MutableState<T>

    /** An object that must be closed when it is replaced or the tool is left. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Any> resource(slot: String, key: String, create: () -> T, close: (T) -> Unit): T {
        val id = "$slot|$key"
        resources[id]?.let { return it.first as T }
        resources.keys.filter { it.startsWith("$slot|") }.forEach { old ->
            resources.remove(old)?.let { it.second(it.first) }
        }
        val value = create()
        resources[id] = (value as Any) to { item -> close(item as T) }
        return value
    }

    override fun onCleared() {
        resources.values.forEach { it.second(it.first) }
        resources.clear()
    }

    /** Reads the chosen documents, replacing or extending the current selection. */
    fun add(uris: List<Uri>, replace: Boolean) {
        if (uris.isEmpty()) return
        services.jobs.reset()
        val previous = loadJob
        if (replace) previous?.cancel()
        loadJob = viewModelScope.launch {
            if (!replace) previous?.join()
            loading = true
            error = null
            if (replace) files = emptyList()
            val problems = ArrayList<String>()
            val added = ArrayList<SourceFile>()
            for (uri in uris) {
                try {
                    added.add(SourceFiles.describe(getApplication<Application>(), uri))
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    problems.add(Errors.describe(e))
                }
            }
            files = files + added
            if (problems.isNotEmpty()) error = "${problems.size} file(s) could not be added. ${problems.first()}"
            loading = false
        }
    }

    fun removeAt(index: Int) {
        services.jobs.reset()
        files = files.filterIndexed { i, _ -> i != index }
    }
}

/** What the main button of a tool does. */
class Action(
    val label: String,
    val enabled: Boolean = true,
    val run: suspend JobContext.(List<SourceFile>) -> Unit,
)

/** An action that handles each selected file separately. */
fun perFile(label: String, enabled: Boolean = true, block: suspend JobContext.(SourceFile) -> Unit) =
    Action(label, enabled) { files -> forEach(files, { it.name }) { block(it) } }

@Composable
fun ScreenFrame(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(Modifier.fillMaxSize().background(Ui.Background)) {
        TopBar(title, onBack, actions)
        Column(
            Modifier.weight(1f).fillMaxWidth().imePadding().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = content,
            )
        }
    }
}

/** One group of controls in the editor's dock, opened from its icon. */
class Panel(@androidx.annotation.DrawableRes val icon: Int, val label: String, val content: @Composable ColumnScope.() -> Unit)

/**
 * What a tool shows: the groups of controls it offers, the one thing it does, and optionally its own
 * canvas. Without [stage] the editor shows the chosen file itself.
 */
class Editor(
    val panels: List<Panel>,
    val action: Action?,
    val stage: (@Composable BoxScope.() -> Unit)? = null,
)

/**
 * Every tool is a small editor: the file on the canvas, its controls in a dock below as icons, and an
 * Output tab where the result is played, seen, saved or shared. The first thing a tool does is open the
 * media browser, and leaving it without a choice returns to the list.
 */
@Composable
fun ToolScreen(
    tool: Tool,
    model: ToolModel,
    onBack: () -> Unit,
    content: @Composable (List<SourceFile>) -> Editor?,
) {
    val services = model.services
    val state by services.jobs.state.collectAsStateWithLifecycle()
    val running = state is JobState.Running
    val phase = when (state) {
        is JobState.Running -> 1
        is JobState.Done -> 2
        is JobState.Failed, is JobState.Cancelled -> 3
        else -> 0
    }
    val multiple = tool.input == Input.BATCH
    var replace by remember { mutableStateOf(true) }
    var inspecting by remember { mutableStateOf<SourceFile?>(null) }
    var selected by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    var tab by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    // Which output is shown when a job made several files.
    var shownOutput by androidx.compose.runtime.saveable.rememberSaveable { mutableIntStateOf(0) }
    val pick = com.mediastudio.app.picker.rememberFilePicker(
        multiple,
        onCancel = { if (model.files.isEmpty() && !model.loading) onBack() },
        onPick = { uris -> model.add(uris, replace) },
    )
    fun choose(replacing: Boolean) {
        replace = replacing
        pick(tool.mimes)
    }
    var asked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!asked && model.files.isEmpty() && !model.loading) {
            asked = true
            choose(true)
        }
    }
    inspecting?.let { FileInfoDialog(it) { inspecting = null } }
    val files = model.files
    val focus = files.getOrNull(selected.coerceIn(0, (files.size - 1).coerceAtLeast(0)))

    androidx.compose.runtime.CompositionLocalProvider(LocalRowIcons provides true) {
        Column(Modifier.fillMaxSize().background(Ui.Background).imePadding()) {
            val editor = if (files.isNotEmpty() && !model.loading) content(files) else null
            val outputIndex = editor?.panels?.size ?: 0
            // A finished or started job brings the Output tab forward.
            LaunchedEffect(phase) { if (phase != 0 && editor != null) tab = outputIndex }
            val main = editor?.action
            // On the Output tab the canvas shows only the finished result, so the original and the result never
            // play at the same time.
            val finished = (state as? JobState.Done)?.takeIf { it.toolId == tool.name }
            LaunchedEffect(finished?.outputs) { shownOutput = 0 }
            val resultFile = if (editor != null && tab.coerceIn(0, outputIndex) == outputIndex && finished != null) {
                finished.outputs.getOrNull(shownOutput.coerceIn(0, (finished.outputs.size - 1).coerceAtLeast(0)))
            } else null

            val runMain: () -> Unit = {
                if (main != null) {
                    val list = model.files
                    val started = services.jobs.start(
                        tool.name, tool.title, list.first().name, list.sumOf { it.size.coerceAtLeast(0) },
                    ) { main.run(this, list) }
                    model.error = if (started) null else "Another task is still running."
                }
            }

            Row(
                Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(R.drawable.ic_t_back, "Back", onBack)
                Label(tool.title, Modifier.weight(1f).padding(start = 2.dp), size = 15, bold = true, maxLines = 1)
                if (focus != null) {
                    IconButton(R.drawable.ic_t_info, "Information about ${focus.name}", { inspecting = focus })
                    IconButton(R.drawable.ic_t_replace, "Choose another file", { choose(true) }, !running)
                    if (multiple) IconButton(R.drawable.ic_t_plus, "Add more files", { choose(false) }, !running)
                }
                if (main != null) Box(
                    Modifier.padding(start = 4.dp, end = 6.dp).size(40.dp).clip(Ui.Pill)
                        .background(if (main.enabled && !running) Ui.Text else Ui.Raised)
                        .clickable(enabled = main.enabled && !running, onClickLabel = main.label, role = Role.Button) { runMain() },
                    contentAlignment = Alignment.Center,
                ) {
                    if (running) androidx.compose.material3.CircularProgressIndicator(Modifier.size(20.dp), color = Ui.Text, strokeWidth = 2.dp)
                    else Icon(R.drawable.ic_t_export, main.label, size = 20, color = if (main.enabled) Ui.Background else Ui.Muted)
                }
            }

            val customStage = editor?.stage
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val dockMax = maxHeight * 0.42f
                Column(Modifier.fillMaxSize()) {
                    // The canvas.
                    Box(Modifier.weight(1f).fillMaxWidth().background(Ui.Stage), contentAlignment = Alignment.Center) {
                        when {
                            model.loading -> Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), color = Ui.Text, strokeWidth = 2.dp)
                                Hint("Reading files")
                            }
                            files.isEmpty() -> Column(
                                Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(tool.icon, null, size = 32, color = Ui.Muted)
                                model.error?.let { Label(it, color = Ui.Red, size = 13) }
                                IconButton(R.drawable.ic_t_folder, "Choose a file", { choose(true) })
                            }
                            resultFile != null -> androidx.compose.runtime.key(resultFile.path) {
                                ResultView(resultFile, Modifier.fillMaxSize())
                            }
                            customStage != null -> customStage(this)
                            focus != null -> DefaultStage(focus, model)
                        }
                        model.error?.takeIf { files.isNotEmpty() }?.let {
                            Box(Modifier.align(Alignment.TopCenter).padding(8.dp).clip(Ui.Corner).background(Ui.Surface).padding(10.dp)) {
                                Label(it, color = Ui.Red, size = 12)
                            }
                        }
                    }
                    if (multiple && files.size > 1) FileStrip(files, selected.coerceIn(0, files.lastIndex), { selected = it }, { model.removeAt(it) }, !running)
                    if (editor != null) Dock(
                        tool, model, editor, tab.coerceIn(0, outputIndex), { tab = it }, dockMax, state, running, runMain,
                        shownOutput, { shownOutput = it },
                    )
                }
            }
        }
    }
}

@Composable
private fun DefaultStage(file: SourceFile, model: ToolModel) {
    val mime = file.mime
    when {
        mime.startsWith("video/") -> VideoStage(file.uri, Modifier.fillMaxSize()) { model.playhead = it }
        mime.startsWith("audio/") -> {
            val context = androidx.compose.ui.platform.LocalContext.current
            val duration by androidx.compose.runtime.produceState(0L, file.uri) { value = readDurationUs(context, file.uri) }
            AudioStage(file.uri, rememberSoundOutline(file.uri, duration), Modifier.fillMaxSize()) { model.playhead = it }
        }
        mime.startsWith("image/") -> {
            val bitmap = rememberPreview(file.uri)
            if (bitmap != null) Image(bitmap.asImageBitmap(), file.name, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit)
        }
        mime == "application/pdf" -> rememberPdfThumbnail(file.uri)?.let {
            Image(it.asImageBitmap(), file.name, Modifier.fillMaxSize().padding(6.dp), contentScale = ContentScale.Fit)
        }
        else -> Icon(R.drawable.ic_t_folder, null, size = 36, color = Ui.Muted)
    }
}

@Composable
private fun FileStrip(files: List<SourceFile>, selected: Int, onSelect: (Int) -> Unit, onRemove: (Int) -> Unit, enabled: Boolean) {
    androidx.compose.foundation.lazy.LazyRow(
        Modifier.fillMaxWidth().background(Ui.Surface).padding(vertical = 6.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        itemsIndexed(files) { index, file ->
            Box(
                Modifier.size(50.dp).clip(Ui.Corner).background(Ui.Stage)
                    .border(if (index == selected) 2.dp else 0.dp, if (index == selected) Ui.Text else Color.Transparent, Ui.Corner)
                    .clickable(role = Role.Button, onClickLabel = file.name) { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                val thumb = if (file.mime.startsWith("image/")) rememberPreview(file.uri, 30_000) else null
                if (thumb != null) Image(thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Icon(
                    if (file.mime.startsWith("audio/")) R.drawable.ic_t_audio else if (file.mime.startsWith("video/")) R.drawable.ic_t_video else R.drawable.ic_t_image,
                    null, color = Ui.Muted,
                )
                if (enabled) Box(
                    Modifier.align(Alignment.TopEnd).size(18.dp).clip(CircleShape).background(Color(0xAA000000))
                        .clickable(onClickLabel = "Remove ${file.name}", role = Role.Button) { onRemove(index) },
                    contentAlignment = Alignment.Center,
                ) { Icon(R.drawable.ic_t_close, null, size = 12, color = Color.White) }
            }
        }
    }
}

/** The controls of the open group, and below them the icons that choose the group. */
@Composable
private fun Dock(
    tool: Tool,
    model: ToolModel,
    editor: Editor,
    tab: Int,
    onTab: (Int) -> Unit,
    maxHeight: androidx.compose.ui.unit.Dp,
    state: JobState,
    running: Boolean,
    run: () -> Unit,
    shownOutput: Int,
    onShowOutput: (Int) -> Unit,
) {
    val outputIndex = editor.panels.size
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)).background(Ui.Surface)) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = maxHeight).verticalScroll(rememberScrollState()).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (tab == outputIndex) OutputPanel(tool, model, state, shownOutput, onShowOutput)
            else editor.panels[tab].content(this)
            // The one thing the tool does has its own named button, not only an icon in the top bar.
            editor.action?.let { action ->
                if (tab != outputIndex || state is JobState.Idle) AppButton(
                    action.label, run, Modifier.fillMaxWidth(), enabled = action.enabled && !running, primary = true,
                    icon = R.drawable.ic_t_check,
                )
            }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            editor.panels.forEachIndexed { index, panel -> DockTab(panel.icon, panel.label, index == tab) { onTab(index) } }
            DockTab(
                R.drawable.ic_t_save, "Output", tab == outputIndex, badge = state is JobState.Done && (state as JobState.Done).toolId == tool.name,
            ) { onTab(outputIndex) }
        }
    }
}

@Composable
private fun DockTab(@androidx.annotation.DrawableRes icon: Int, label: String, on: Boolean, badge: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(min = 64.dp).clip(Ui.Corner).clickable(role = Role.Tab, onClickLabel = label, onClick = onClick).padding(horizontal = 10.dp, vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Box {
            Icon(icon, label, size = 22, color = if (on) Ui.Text else Ui.Muted)
            if (badge) Box(Modifier.align(Alignment.TopEnd).size(8.dp).clip(CircleShape).background(Ui.Green))
        }
        Label(label, size = 10, bold = on, color = if (on) Ui.Text else Ui.Muted, maxLines = 1)
        Box(Modifier.size(width = 18.dp, height = 2.dp).background(if (on) Ui.Text else Color.Transparent))
    }
}

/** Progress while the job runs; afterwards the result, which can be played or seen here, saved, opened or shared. */
@Composable
private fun ColumnScope.OutputPanel(tool: Tool, model: ToolModel, state: JobState, shown: Int, onShow: (Int) -> Unit) {
    val services = model.services
    val actions = rememberOutputActions()
    when (val s = state) {
        is JobState.Running -> {
            var now by remember(s.startedAt) { mutableLongStateOf(SystemClock.elapsedRealtime()) }
            LaunchedEffect(s.startedAt) {
                while (true) {
                    now = SystemClock.elapsedRealtime()
                    delay(500)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Label(if (s.toolId == tool.name) s.stage else "Another task is running: ${s.title}", size = 13, maxLines = 2)
                    ProgressBar(s.fraction)
                    Hint((s.fraction?.let { "${(it * 100).toInt()}%  ·  " } ?: "") + Format.duration((now - s.startedAt).coerceAtLeast(0)))
                }
                IconButton(R.drawable.ic_t_close, "Cancel", { services.jobs.cancel() })
            }
        }
        is JobState.Done -> if (s.toolId == tool.name) {
            val files = s.outputs
            val autoSaved = AutoSaveOutputs(files, actions)
            if (autoSaved) Label("Also saved to your device.", size = 12, color = Ui.Green)
            val file = files.getOrNull(shown.coerceIn(0, (files.size - 1).coerceAtLeast(0)))
            if (files.size > 1) androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(files) { index, each ->
                    Label(
                        each.name,
                        Modifier.clip(Ui.Pill).background(if (index == shown) Ui.Text else Ui.Raised).clickable(role = Role.Tab) { onShow(index) }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        size = 11, color = if (index == shown) Ui.Background else Ui.Text, maxLines = 1,
                    )
                }
            }
            file?.let { Hint("${it.name}  ·  ${Format.bytes(it.length())}  ·  ${"%.1f".format(s.elapsedMs / 1000.0)} s") }
            s.note?.let { Label(it, size = 12) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                if (files.size == 1) {
                    OutputIcon(R.drawable.ic_t_save, "Save") { actions.save(files[0]) }
                    OutputIcon(R.drawable.ic_t_eye, "Open") { actions.open(files[0]) }
                    OutputIcon(R.drawable.ic_t_share, "Share") { actions.share(files) }
                } else {
                    OutputIcon(R.drawable.ic_t_save, "Save all") { actions.saveAll(files) }
                    OutputIcon(R.drawable.ic_t_folder, "ZIP") { actions.saveZip(files) }
                    OutputIcon(R.drawable.ic_t_share, "Share") { actions.share(files.take(50)) }
                    file?.let { OutputIcon(R.drawable.ic_t_eye, "Open") { actions.open(it) } }
                }
            }
        }
        is JobState.Failed -> if (s.toolId == tool.name) Label(s.message, color = Ui.Red, size = 13)
        is JobState.Cancelled -> if (s.toolId == tool.name) Hint("Cancelled. No output was kept.")
        JobState.Idle -> Column(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(R.drawable.ic_t_save, null, size = 26, color = Ui.Muted)
            Hint("The result appears here, ready to play, save or share.")
        }
    }
}

@Composable
private fun OutputIcon(@androidx.annotation.DrawableRes icon: Int, label: String, onClick: () -> Unit) {
    Column(
        Modifier.clip(Ui.Corner).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(Modifier.size(46.dp).clip(CircleShape).background(Ui.Raised), contentAlignment = Alignment.Center) { Icon(icon, label, size = 22, color = Ui.Text) }
        Label(label, size = 11, color = Ui.Muted, maxLines = 1)
    }
}

@Composable
fun OutputButtons(files: List<File>, actions: OutputActions) {
    if (files.size == 1) {
        Buttons {
            AppButton("Save", { actions.save(files[0]) }, primary = true)
            AppButton("Open", { actions.open(files[0]) })
            AppButton("Share", { actions.share(files) })
        }
    } else {
        Buttons {
            AppButton("Save all", { actions.saveAll(files) }, primary = true)
            AppButton("Save ZIP", { actions.saveZip(files) })
            AppButton("Share", { actions.share(files.take(50)) })
        }
        Hint("Single files can be opened and saved from History.")
    }
}
