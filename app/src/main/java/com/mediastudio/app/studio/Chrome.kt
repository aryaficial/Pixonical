package com.mediastudio.app.studio

import com.mediastudio.core.PanelSnap
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.mutableIntStateOf
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mediastudio.app.R
import com.mediastudio.app.Services
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.AppDialog
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.EditorIcon
import com.mediastudio.app.ui.IconBadge
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.OutputButtons
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.rememberOutputActions
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.InfoSection
import com.mediastudio.core.JobState
import com.mediastudio.core.MediaInspector
import com.mediastudio.core.Progress
import com.mediastudio.core.SourceFile
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
fun RoundButton(
    @DrawableRes icon: Int,
    description: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    filled: Boolean = false,
) {
    Box(
        Modifier.size(42.dp).clip(Ui.Pill).background(if (filled) Ui.AccentFill else Ui.Raised)
            .clickable(enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, size = 20, color = when {
            !enabled -> Ui.Line
            filled -> Color.White
            else -> Ui.Text
        })
    }
}

/** The bar every editor shares: close on the left, history in the middle, export on the right. */
@Composable
fun EditorTopBar(
    onClose: () -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onExport: () -> Unit,
    exportEnabled: Boolean,
    extra: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        RoundButton(R.drawable.ic_t_close, "Close editor", onClose)
        Spacer(Modifier.weight(1f))
        RoundButton(R.drawable.ic_t_undo, "Undo", onUndo, canUndo)
        RoundButton(R.drawable.ic_t_redo, "Redo", onRedo, canRedo)
        extra()
        Spacer(Modifier.weight(1f))
        RoundButton(R.drawable.ic_t_export, "Export", onExport, exportEnabled, filled = exportEnabled)
    }
}

class ToolEntry(
    @DrawableRes val icon: Int,
    val label: String,
    val enabled: Boolean = true,
    val selected: Boolean = false,
    val onClick: () -> Unit,
)

@Composable
private fun ToolButton(tool: ToolEntry, modifier: Modifier = Modifier) {
    val color = when {
        !tool.enabled -> Ui.Line
        tool.selected -> Ui.Accent
        else -> Ui.Text
    }
    Column(
        modifier.widthIn(min = 66.dp).clip(Ui.Corner)
            .clickable(enabled = tool.enabled, role = Role.Button, onClick = tool.onClick)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        EditorIcon(tool.icon, 26, tool.enabled, tool.selected)
        Label(tool.label, size = 11, color = if (tool.enabled) color else Ui.Muted, maxLines = 1)
    }
}

/**
 * The scrolling toolbar at the bottom of an editor. [onBack] adds a fixed button which leaves a
 * contextual toolbar. With [spread] a short list is spread evenly across the width.
 */
@Composable
fun ToolStrip(tools: List<ToolEntry>, onBack: (() -> Unit)? = null, spread: Boolean = false) {
    Row(
        Modifier.fillMaxWidth().background(Ui.Surface).padding(vertical = 4.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            RoundButton(R.drawable.ic_t_left, "Back to all tools", onBack)
            Spacer(Modifier.width(4.dp))
        }
        if (spread) {
            // A few tools share the whole width evenly instead of bunching at the left.
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
                tools.forEach { ToolButton(it, Modifier.weight(1f)) }
            }
        } else AnimatedContent(tools.map { it.label }, Modifier.weight(1f), label = "tools") { labels ->
            // The outgoing row keeps its own labels while the new one fades in.
            val current = tools.map { it.label } == labels
            val scroll = rememberScrollState()
            Row(
                Modifier.fillMaxWidth().horizontalScroll(scroll),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                if (current) tools.forEach { ToolButton(it) }
            }
        }
    }
}

/**
 * Controls of one tool, shown in place of the toolbar. The body has a fixed height, so changing category
 * inside a tool never moves anything; longer content scrolls. Dragging the handle or title up expands the
 * panel, down collapses it, and down again closes it (the same as the tick). Touches on the controls
 * themselves never move the panel.
 *
 * [scroll] is false for content that fills the body and scrolls by itself, such as the sticker grid.
 */
@Composable
fun EditorPanel(
    title: String,
    onDone: () -> Unit,
    onCancel: (() -> Unit)? = null,
    maxHeight: Int = 280,
    doneEnabled: Boolean = true,
    scroll: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    var state by remember(title) { mutableIntStateOf(PanelSnap.NORMAL) }
    var dragged by remember { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val screen = LocalConfiguration.current.screenHeightDp
    val typing = WindowInsets.ime.getBottom(density) > 0
    val normal = minOf(maxHeight, (screen * 0.48f).toInt())
    // With the keyboard up there is less room.
    val body = when {
        state == PanelSnap.COLLAPSED -> 0
        typing -> minOf(normal, 140)
        state == PanelSnap.EXPANDED -> maxOf(normal, minOf(normal * 17 / 10, (screen * 0.58f).toInt()))
        else -> normal
    }
    val height by animateDpAsState(body.dp, tween(180), label = "panel height")
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(Ui.Surface),
    ) {
        Column(
            Modifier.fillMaxWidth().draggable(
                rememberDraggableState { dragged += with(density) { it.toDp().value } },
                Orientation.Vertical,
                onDragStarted = { dragged = 0f },
                onDragStopped = {
                    val next = PanelSnap.target(state, dragged)
                    if (next == PanelSnap.DISMISS) {
                        if (doneEnabled) onDone()
                    } else state = next
                },
            ),
        ) {
            Box(
                Modifier.fillMaxWidth().height(18.dp)
                    .clickable(onClickLabel = if (state == PanelSnap.NORMAL) "Expand panel" else "Restore panel") {
                        state = if (state == PanelSnap.NORMAL) PanelSnap.EXPANDED else PanelSnap.NORMAL
                    },
                contentAlignment = Alignment.Center,
            ) { Box(Modifier.size(width = 36.dp, height = 4.dp).clip(Ui.Pill).background(Ui.Line)) }
            Row(
                Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onCancel != null) RoundButton(R.drawable.ic_t_close, "Cancel", onCancel)
                Label(title, Modifier.weight(1f).padding(start = 8.dp), size = 15, bold = true, maxLines = 1)
                RoundButton(R.drawable.ic_t_check, "Done", onDone, doneEnabled, filled = doneEnabled)
            }
        }
        val scrolled = rememberScrollState()
        Column(
            Modifier.fillMaxWidth().height(height)
                .then(if (scroll) Modifier.verticalScroll(scrolled) else Modifier)
                .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.clip(Ui.Pill).background(if (selected) Ui.AccentFill else Ui.Raised)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Label(
            text, size = 12, bold = selected, maxLines = 1,
            color = if (selected) Color.White else if (enabled) Ui.Text else Ui.Muted,
        )
    }
}

/** One scrolling line of rounded choices. */
@Composable
fun <T> ChipRow(options: List<T>, selected: T?, name: (T) -> String, onSelect: (T) -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { option -> Chip(name(option), option == selected, { onSelect(option) }) }
    }
}

/** A slider for a value with a natural resting position, which a tap on "Reset" restores. */
@Composable
fun Dial(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    rest: Float,
    onChange: (Float) -> Unit,
    onDone: () -> Unit,
    text: String = "${(value * 100).roundToInt()}",
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { SliderRow(label, value, onChange, range, text, onDone = onDone) }
        if (kotlin.math.abs(value - rest) > 0.001f) {
            Label(
                "Reset",
                Modifier.clip(Ui.Corner).clickable(role = Role.Button) {
                    onChange(rest)
                    onDone()
                }.padding(8.dp),
                size = 12, color = Ui.Accent,
            )
        }
    }
}

val SWATCHES = listOf(
    0xFFFFFFFF, 0xFF000000, 0xFF8A8F9C, 0xFFFF3B5C, 0xFFFF7A3D, 0xFFFFC83D, 0xFFFFF27A, 0xFF7BE05A,
    0xFF1FC8A9, 0xFF45D5FF, 0xFF2F7BFF, 0xFF5B3DF5, 0xFFA855F7, 0xFFFF6AD5, 0xFFFFB3C7, 0xFF7A4A2B,
).map { it.toInt() }

/**
 * The colour picker every tool shares: presets, recent and project colours, a wheel with HEX and RGB, the
 * eyedropper, colours from a picture and, for tools that pass [onFill], gradients. See [UniversalPicker].
 */
@Composable
fun ColorPicker(
    selected: Int?,
    onChange: (Int) -> Unit,
    onDone: () -> Unit,
    none: String? = null,
    onNone: () -> Unit = {},
    gradient: com.mediastudio.core.ColorGradient? = null,
    onFill: ((Int, com.mediastudio.core.ColorGradient?) -> Unit)? = null,
) = com.mediastudio.app.studio.color.UniversalPicker(
    selected, onChange, onDone, none, onNone, gradient, onFill, SWATCHES,
)

/** A dimmed layer with a spinner, shown while a preview is being prepared. */
@Composable
fun Busy(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Row(
            Modifier.clip(Ui.Pill).background(Ui.Surface).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), color = Ui.Accent, strokeWidth = 2.dp)
            Label(text, size = 13)
        }
    }
}

/** An error shown over a selection screen until it is dismissed. */
@Composable
fun StartMessage(text: String, onDismiss: () -> Unit) {
    Box(Modifier.fillMaxSize().padding(20.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.clip(Ui.Corner).background(Ui.Raised).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label(text, color = Ui.Red, size = 13)
            AppButton("Dismiss", onDismiss)
        }
    }
}

/** Progress of a long step inside an editor, such as reversing a clip or removing noise. */
class Working(val title: String) : Progress {
    var stage by mutableStateOf("Preparing")
        private set
    var fraction by mutableStateOf<Float?>(null)
        private set

    override fun stage(name: String) {
        stage = name
        fraction = null
    }

    override fun update(fraction: Float?) {
        this.fraction = fraction?.coerceIn(0f, 1f)
    }
}

@Composable
fun WorkingDialog(working: Working, onCancel: () -> Unit) {
    // Only the button cancels, so a stray tap cannot throw the work away.
    AppDialog(working.title, {}) {
        Label(working.stage, size = 13)
        ProgressBar(working.fraction)
        AppButton("Cancel", onCancel, Modifier.fillMaxWidth())
    }
}

/** The settings of an export, then its progress and the finished files. */
@Composable
fun ExportPanel(
    services: Services,
    toolId: String,
    onClose: () -> Unit,
    button: String,
    enabled: Boolean,
    onExport: () -> Boolean,
    settings: @Composable ColumnScope.() -> Unit,
) {
    val state by services.jobs.state.collectAsStateWithLifecycle()
    val actions = rememberOutputActions()
    var busy by remember { mutableStateOf(false) }
    val running = state as? JobState.Running
    EditorPanel("Export", onClose, maxHeight = 420) {
        val mine = when (val s = state) {
            is JobState.Running -> s.toolId == toolId
            is JobState.Done -> s.toolId == toolId
            is JobState.Failed -> s.toolId == toolId
            is JobState.Cancelled -> s.toolId == toolId
            JobState.Idle -> false
        }
        if (running != null && mine) {
            var now by remember(running.startedAt) { mutableLongStateOf(android.os.SystemClock.elapsedRealtime()) }
            LaunchedEffect(running.startedAt) {
                while (true) {
                    now = android.os.SystemClock.elapsedRealtime()
                    delay(500)
                }
            }
            Label(running.stage, bold = true)
            ProgressBar(running.fraction)
            Hint(
                (running.fraction?.let { "${(it * 100).toInt()}%  ·  " } ?: "") +
                    Format.duration((now - running.startedAt).coerceAtLeast(0))
            )
            AppButton("Cancel", { services.jobs.cancel() }, Modifier.fillMaxWidth())
            return@EditorPanel
        }
        when (val s = state) {
            is JobState.Done -> if (mine) {
                val auto = com.mediastudio.app.ui.AutoSaveOutputs(s.outputs, actions)
                Label(
                    if (auto) "Saved in the app and on your device." else "Saved in the app. Choose where else it should go.",
                    color = Ui.Green, bold = true, size = 13,
                )
                s.outputs.take(4).forEach { Label("${it.name}  ·  ${Format.bytes(it.length())}", size = 12) }
                if (s.outputs.size > 4) Hint("…and ${s.outputs.size - 4} more")
                s.note?.let { Hint(it) }
                OutputButtons(s.outputs, actions)
                AppButton("Export again", { services.jobs.reset() }, Modifier.fillMaxWidth())
                return@EditorPanel
            }
            is JobState.Failed -> if (mine) Label(s.message, color = Ui.Red, size = 13)
            is JobState.Cancelled -> if (mine) Hint("Cancelled. Nothing was saved.")
            else -> Unit
        }
        settings()
        if (busy || running != null) Label("Another task is still running.", color = Ui.Red, size = 13)
        AppButton(button, { busy = !onExport() }, Modifier.fillMaxWidth(), enabled = enabled, primary = true)
    }
}

@Composable
fun ConfirmDialog(title: String, text: String, confirm: String, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AppDialog(title, onCancel) {
        Label(text, size = 14)
        Buttons {
            AppButton("Cancel", onCancel)
            AppButton(confirm, onConfirm, primary = true)
        }
    }
}

@Composable
fun InfoDialog(title: String, sections: List<InfoSection>?, onClose: () -> Unit) {
    AppDialog(title, onClose) {
        if (sections == null) ProgressBar(null)
        else sections.forEach { section ->
            Label(section.title, bold = true, size = 14, color = Ui.Accent)
            section.rows.forEach { (name, value) ->
                Row {
                    Label(name, Modifier.weight(1f), size = 12, color = Ui.Muted)
                    Label(value, Modifier.weight(1.4f), size = 12)
                }
            }
        }
        AppButton("Close", onClose, Modifier.fillMaxWidth())
    }
}

/** Reads a file's details and shows them. */
@Composable
fun FileInfoDialog(file: SourceFile, onClose: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val sections by produceState<List<InfoSection>?>(null, file.uri) {
        value = try {
            MediaInspector.inspect(context, file)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            listOf(InfoSection("File", listOf("Problem" to Errors.describe(e))))
        }
    }
    InfoDialog(file.name, sections, onClose)
}

/** A button of the empty state of an editor. */
@Composable
fun StartCard(@DrawableRes icon: Int, title: String, description: String, onClick: () -> Unit) {
    Row(
        Modifier.widthIn(max = 420.dp).fillMaxWidth().clip(Ui.Corner).background(Ui.Surface)
            .border(1.dp, Ui.Line, Ui.Corner).clickable(role = Role.Button, onClick = onClick).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconBadge(icon, 42)
        Column(Modifier.weight(1f)) {
            Label(title, bold = true, size = 15)
            Label(description, size = 12, color = Ui.Muted)
        }
    }
}

/** Asks for one file with the app's own browser (the system picker for documents). */
@Composable
fun rememberPicker(onPick: (android.net.Uri) -> Unit): (List<String>) -> Unit =
    com.mediastudio.app.picker.rememberFilePicker(false) { onPick(it.first()) }

/** Asks for several files with the app's own browser (the system picker for documents). */
@Composable
fun rememberMultiPicker(onPick: (List<android.net.Uri>) -> Unit): (List<String>) -> Unit =
    com.mediastudio.app.picker.rememberFilePicker(true, onPick = onPick)

/** The icon of an adjustment slider, by its name. */
fun gradeIcon(label: String): Int = when (label) {
    "Brightness" -> R.drawable.ic_t_brightness
    "Contrast" -> R.drawable.ic_t_contrast
    "Exposure" -> R.drawable.ic_t_exposure
    "Saturation" -> R.drawable.ic_t_saturation
    "Highlights" -> R.drawable.ic_t_highlights
    "Shadows" -> R.drawable.ic_t_shadows
    "Sharpness" -> R.drawable.ic_t_sharpness
    "Warmth" -> R.drawable.ic_t_temperature
    "Tint" -> R.drawable.ic_t_tint
    "Vibrance" -> R.drawable.ic_t_vibrance
    "Hue" -> R.drawable.ic_t_hue
    "Fade" -> R.drawable.ic_t_fadeadj
    "Vignette" -> R.drawable.ic_t_vignette
    "Grain" -> R.drawable.ic_t_grain
    else -> R.drawable.ic_t_adjust
}

/** A button which opens the tools that do not fit on the toolbar, one per row. */
@Composable
fun MoreMenu(items: List<ToolEntry>) {
    var open by remember { mutableStateOf(false) }
    RoundButton(R.drawable.ic_t_more, "More tools", { open = true })
    if (open) com.mediastudio.app.ui.AppDialog("More", { open = false }) {
        items.forEach { item ->
            Row(
                Modifier.fillMaxWidth().clip(Ui.Corner).clickable(enabled = item.enabled, role = Role.Button) {
                    open = false
                    item.onClick()
                }.padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                EditorIcon(item.icon, 24, item.enabled, item.selected)
                Label(item.label, size = 14, color = if (item.enabled) Ui.Text else Ui.Muted)
            }
        }
    }
}
