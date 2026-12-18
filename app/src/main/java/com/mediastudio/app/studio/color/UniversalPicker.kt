package com.mediastudio.app.studio.color

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mediastudio.app.R
import com.mediastudio.app.studio.Chip
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.PaletteFromFile
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.toast
import com.mediastudio.core.ColorGradient
import com.mediastudio.core.GradientStop
import kotlinx.coroutines.delay

private enum class Tab(val label: String) { COLOURS("Colours"), WHEEL("Wheel"), GRADIENT("Gradient"), PHOTO("Photo") }

/** A colour tile with a tick when it is the chosen one; press and hold, where [onLongClick] is given, for its extra action. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ColorSwatch(color: Int, selected: Boolean, onClick: () -> Unit, onLongClick: (() -> Unit)? = null, size: Int = 32) {
    Box(
        Modifier.size(size.dp).clip(Ui.Pill).background(Color(color))
            .border(if (selected) 2.5.dp else 1.dp, if (selected) Color.White else Ui.Line, Ui.Pill)
            .combinedClickable(onClickLabel = "Choose ${hexOf(color)}", role = Role.Button, onLongClick = onLongClick, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            val light = Color(color).luminance() > 0.6f
            Icon(R.drawable.ic_t_check, null, size = 16, color = if (light) Color.Black else Color.White)
        }
    }
}

/** Two or more short, evenly spaced tabs with an underline, the way the other compact panels are labelled. */
@Composable
fun UnderTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth()) {
        labels.forEachIndexed { i, label ->
            val on = i == selected
            Column(
                Modifier.weight(1f).clickable(role = Role.Tab, onClickLabel = label) { onSelect(i) }.padding(top = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Label(label, size = 13, bold = on, color = if (on) Ui.Text else Ui.Muted, maxLines = 1)
                Box(Modifier.padding(top = 6.dp).fillMaxWidth(0.7f).height(2.dp).background(if (on) Ui.Accent else Color.Transparent))
            }
        }
    }
}

private val RAINBOW = listOf(
    Color(0xFFFF3B30), Color(0xFFFF9500), Color(0xFFFFCC00), Color(0xFF34C759), Color(0xFF32ADE6), Color(0xFF5856D6), Color(0xFFFF2D92), Color(0xFFFF3B30),
)

/**
 * The one colour picker every tool uses. In the panel it is a single scrolling line: all colours, the
 * eyedropper, recent colours and a row of presets. "All colours" opens the full picker with recent and document
 * colours, saved colours, every palette, a colour wheel with HEX and RGB, colours from a picture and, where the
 * tool can use one, gradients.
 *
 * A tool that takes gradients passes [onFill], which is told the colour and the gradient together (the gradient
 * is null for a plain colour) so both change in one step. Other tools use [onChange] and never see gradients.
 * [onDone] reports a finished choice, for committing it to the undo history.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UniversalPicker(
    selected: Int?,
    onChange: (Int) -> Unit,
    onDone: () -> Unit,
    none: String? = null,
    onNone: () -> Unit = {},
    gradient: ColorGradient? = null,
    onFill: ((Int, ColorGradient?) -> Unit)? = null,
    presets: List<Int> = ColorPalettes.BASICS.colors,
) {
    val context = LocalContext.current
    val view = LocalView.current
    var sheet by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(Tab.COLOURS) }
    var capturing by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    @Suppress("UNUSED_VARIABLE") val revision = ColorLibrary.revision
    val base = selected ?: Color.White.toArgb()

    fun solid(c: Int) {
        if (onFill != null) onFill(c, null) else onChange(c)
    }
    fun withGradient(g: ColorGradient) {
        onFill?.invoke(selected ?: base, g)
    }
    fun choose(c: Int) {
        solid(c)
        ColorLibrary.remember(context, c)
        onDone()
    }

    LaunchedEffect(capturing) {
        if (!capturing) return@LaunchedEffect
        // Give the picker a moment to leave the screen so it is not in the picture.
        delay(250)
        frame = captureWindow(context, view)
        capturing = false
        if (frame == null) toast(context, "The screen could not be read")
    }
    frame?.let {
        EyedropperOverlay(it, onPick = { c -> frame = null; choose(c) }, onCancel = { frame = null })
    }

    val recent = remember(ColorLibrary.revision) { ColorLibrary.recent(context) }
    val strip = remember(recent, presets) { (recent.take(3) + presets).distinct() }
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (none != null) Chip(none, selected == null && gradient == null, { onNone(); onDone() })
        // All colours: opens the full picker. It shows the gradient when one is in use.
        Box(
            Modifier.size(32.dp).clip(Ui.Pill)
                .background(if (gradient != null) gradientBrush(gradient) else Brush.sweepGradient(RAINBOW))
                .border(1.dp, Ui.Line, Ui.Pill)
                .clickable(onClickLabel = "All colours", role = Role.Button) { tab = Tab.COLOURS; sheet = true },
        )
        Box(
            Modifier.size(32.dp).clip(Ui.Pill).background(Ui.Raised)
                .clickable(onClickLabel = "Pick a colour from the screen", role = Role.Button) { capturing = true },
            contentAlignment = Alignment.Center,
        ) { Icon(R.drawable.ic_t_eyedropper, "Eyedropper", size = 18) }
        // A colour that is not in the strip (from the wheel or the eyedropper) is shown first so the choice is visible.
        if (selected != null && gradient == null && selected !in strip) ColorSwatch(selected, true, { choose(selected) })
        strip.forEach { c -> ColorSwatch(c, c == selected && gradient == null, { choose(c) }) }
    }

    if (!sheet) return
    fun close() {
        sheet = false
        onDone()
    }
    Dialog(onDismissRequest = { close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(
            Modifier.fillMaxSize().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().heightIn(max = 520.dp)
                    .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(Ui.Surface)
                    .pointerInput(Unit) { detectTapGestures { } }
                    .padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.align(Alignment.CenterHorizontally).size(width = 36.dp, height = 4.dp).clip(Ui.Pill).background(Ui.Line))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(32.dp).clip(Ui.Pill)
                            .background(if (gradient != null) gradientBrush(gradient) else Brush.linearGradient(listOf(Color(base), Color(base))))
                            .border(1.dp, Ui.Line, Ui.Pill),
                    )
                    Label(
                        if (gradient != null) "${gradient.type.label} · ${gradient.stops.size} colours" else if (selected == null) "No colour" else hexOf(selected),
                        Modifier.weight(1f), bold = true,
                    )
                    Box(
                        Modifier.size(36.dp).clip(Ui.Pill).background(Ui.Raised)
                            .clickable(onClickLabel = "Pick a colour from the screen", role = Role.Button) { sheet = false; capturing = true },
                        contentAlignment = Alignment.Center,
                    ) { Icon(R.drawable.ic_t_eyedropper, "Eyedropper", size = 20) }
                    Box(
                        Modifier.size(36.dp).clip(Ui.Pill).background(Ui.AccentFill).clickable(onClickLabel = "Done", role = Role.Button) { close() },
                        contentAlignment = Alignment.Center,
                    ) { Icon(R.drawable.ic_t_check, "Done", size = 20, color = Color.White) }
                }
                val tabs = Tab.values().filter { it != Tab.GRADIENT || onFill != null }
                UnderTabs(tabs.map { it.label }, tabs.indexOf(tab).coerceAtLeast(0), { tab = tabs[it] })
                Column(
                    Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    when (tab) {
                        Tab.COLOURS -> ColoursTab(selected, gradient, none, onNone, ::choose, ::close)
                        Tab.WHEEL -> {
                            WheelPanel(base, { solid(it) }, { ColorLibrary.remember(context, it); onDone() })
                            AppButton("Save this colour", { ColorLibrary.save(context, base); toast(context, "Saved ${hexOf(base)}") }, icon = R.drawable.ic_t_plus)
                        }
                        Tab.GRADIENT -> {
                            if (gradient == null) {
                                Hint("Start from your colour, or choose a ready-made gradient.")
                                AppButton("Gradient from this colour", {
                                    val hsv = hsvOf(base)
                                    val other = fromHsv(hsv[0] + 40f, hsv[1], if (hsv[2] > 0.5f) hsv[2] * 0.55f else minOf(1f, hsv[2] + 0.5f))
                                    withGradient(ColorGradient(stops = listOf(GradientStop(0f, base), GradientStop(1f, other)), angle = 45f))
                                    onDone()
                                })
                                androidx.compose.foundation.layout.FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    ColorGradient.PRESETS.forEach { g -> GradientChip(g, false, "Use gradient", { withGradient(g); onDone() }) }
                                }
                                val saved = remember(ColorLibrary.revision) { ColorLibrary.gradients(context) }
                                if (saved.isNotEmpty()) {
                                    Label("Your gradients", size = 12, color = Ui.Muted)
                                    androidx.compose.foundation.layout.FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        saved.forEach { g -> GradientChip(g, false, "Use saved gradient", { withGradient(g); onDone() }, { ColorLibrary.forgetGradient(context, g) }) }
                                    }
                                }
                            } else {
                                GradientEditor(gradient, { withGradient(it) }, { withGradient(it); onDone() })
                                AppButton("Use a plain colour instead", { solid(selected ?: base); onDone() })
                            }
                        }
                        Tab.PHOTO -> PaletteFromFile({ choose(it) }, selected)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColoursTab(
    selected: Int?, gradient: ColorGradient?, none: String?, onNone: () -> Unit,
    choose: (Int) -> Unit, close: () -> Unit,
) {
    val context = LocalContext.current
    val documentColours = com.mediastudio.app.studio.color.LocalDocumentColors.current
    val revision = ColorLibrary.revision
    val recent = remember(revision) { ColorLibrary.recent(context) }
    val saved = remember(revision) { ColorLibrary.saved(context) }
    val inDocument = remember(revision) { documentColours().distinct().take(24) }
    fun on(c: Int) = c == selected && gradient == null
    @Composable
    fun Swatches(colors: List<Int>, hold: ((Int) -> Unit)? = null) = FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
    ) { colors.forEach { c -> ColorSwatch(c, on(c), { choose(c) }, hold?.let { h -> { h(c) } }) } }

    if (none != null) Chip(none, selected == null && gradient == null, { onNone(); close() })
    if (recent.isNotEmpty()) {
        Label("Recent", size = 12, color = Ui.Muted)
        Swatches(recent)
    }
    if (inDocument.isNotEmpty()) {
        Label("Colours in this project", size = 12, color = Ui.Muted)
        Swatches(inDocument)
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Label("Your colours", Modifier.weight(1f), size = 12, color = Ui.Muted)
        if (selected != null && gradient == null && selected !in saved) {
            AppButton("Save ${hexOf(selected)}", { ColorLibrary.save(context, selected) }, icon = R.drawable.ic_t_plus)
        }
    }
    if (saved.isEmpty()) Hint("Colours you save appear here. Press and hold one to remove it.")
    else {
        Swatches(saved) { ColorLibrary.forget(context, it) }
        Hint("Press and hold a saved colour to remove it.")
    }
    ColorPalettes.ALL.forEach { palette ->
        Label(palette.name, size = 12, color = Ui.Muted)
        Swatches(palette.colors)
    }
    Label("Every hue", size = 12, color = Ui.Muted)
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        ColorPalettes.GRID.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                row.forEach { c ->
                    Box(
                        Modifier.weight(1f).aspectRatio(1f).clip(RoundedCornerShape(6.dp)).background(Color(c))
                            .border(if (on(c)) 2.dp else 0.dp, if (on(c)) Ui.Accent else Color.Transparent, RoundedCornerShape(6.dp))
                            .clickable(onClickLabel = "Choose ${hexOf(c)}", role = Role.Button) { choose(c) },
                    )
                }
            }
        }
    }
}
