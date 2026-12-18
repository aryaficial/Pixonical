package com.mediastudio.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.selection.toggleable
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.Image
import com.mediastudio.app.R

/** One complete set of interface colours. */
class Palette(
    val background: Color,
    /** Bars and cards. */
    val surface: Color,
    /** Controls resting on a surface. */
    val raised: Color,
    val line: Color,
    val text: Color,
    val muted: Color,
    val accent: Color,
    val accentSoft: Color,
    /** Behind white text on primary actions. */
    val accentFill: Color,
    val green: Color,
    val red: Color,
    /** Behind the picture or video being edited. */
    val stage: Color,
)

// A clean blue over neutral graphite. Blue marks what is active or primary; everything else stays neutral.
private val DARK = Palette(
    background = Color(0xFF101012), surface = Color(0xFF18191D), raised = Color(0xFF232429),
    line = Color(0xFF35363D), text = Color(0xFFF5F3F5), muted = Color(0xFFA6A3AC),
    accent = Color(0xFF6EA8FF), accentSoft = Color(0xFF1B2A45), accentFill = Color(0xFF2563EB),
    green = Color(0xFF5BD39A), red = Color(0xFFFF8A70), stage = Color(0xFF09090A),
)

private val LIGHT = Palette(
    background = Color(0xFFF6F5F7), surface = Color(0xFFFFFFFF), raised = Color(0xFFEFEDF1),
    line = Color(0xFFDFDCE3), text = Color(0xFF1B191E), muted = Color(0xFF615D69),
    accent = Color(0xFF1D56D6), accentSoft = Color(0xFFE2ECFD), accentFill = Color(0xFF1D56D6),
    green = Color(0xFF1D7346), red = Color(0xFFB3351E), stage = Color(0xFFE4E2E7),
)

/** The active colours. Reading one inside a composable or a draw block follows theme changes. */
object Ui {
    var dark by mutableStateOf(true)
    /** Set while a screen that is always dark, such as the camera, is open. */
    var forceDark by mutableStateOf(false)
    val isDark get() = dark || forceDark
    private val palette get() = if (isDark) DARK else LIGHT
    val Background get() = palette.background
    val Surface get() = palette.surface
    val Raised get() = palette.raised
    val Line get() = palette.line
    val Text get() = palette.text
    val Muted get() = palette.muted
    val Accent get() = palette.accent
    val AccentSoft get() = palette.accentSoft
    val AccentFill get() = palette.accentFill
    val Green get() = palette.green
    val Red get() = palette.red
    val Stage get() = palette.stage
    /** A lighter blue for selections and guides drawn over the stage. */
    val Highlight = Color(0xFF58B7FF)
    /** Warns that sound is too loud. */
    val Warning = Color(0xFFFFB84D)
    val Corner = RoundedCornerShape(14.dp)
    val Pill = RoundedCornerShape(100.dp)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    val onAccent = Color.White
    val scheme = if (Ui.isDark) darkColorScheme(
        primary = Ui.AccentFill, onPrimary = onAccent, surface = Ui.Surface, onSurface = Ui.Text,
        background = Ui.Background, onBackground = Ui.Text, surfaceVariant = Ui.Raised, outline = Ui.Line,
    ) else lightColorScheme(
        primary = Ui.AccentFill, onPrimary = onAccent, surface = Ui.Surface, onSurface = Ui.Text,
        background = Ui.Background, onBackground = Ui.Text, surfaceVariant = Ui.Raised, outline = Ui.Line,
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: Int = 14,
    bold: Boolean = false,
    color: Color = Ui.Text,
    maxLines: Int = Int.MAX_VALUE,
    center: Boolean = false,
) {
    Text(
        text = text,
        modifier = modifier,
        textAlign = if (center) androidx.compose.ui.text.style.TextAlign.Center else null,
        color = color,
        fontSize = size.sp,
        lineHeight = (size * 1.3f).sp,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

/** Secondary explanation text. */
@Composable
fun Hint(text: String) = Label(text, size = 12, color = Ui.Muted)

@Composable
fun Icon(@DrawableRes icon: Int, description: String?, size: Int = 22, color: Color = Ui.Text) {
    Image(
        painterResource(icon), description, Modifier.size(size.dp),
        colorFilter = ColorFilter.tint(color),
    )
}

@Composable
fun IconButton(@DrawableRes icon: Int, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.size(44.dp).clip(Ui.Corner)
            .clickable(enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, color = if (enabled) Ui.Text else Ui.Line) }
}

@Composable
fun AppButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
    primary: Boolean = false,
    @DrawableRes icon: Int? = null,
) {
    val filled = primary && enabled
    Row(
        modifier
            .defaultMinSize(minWidth = 48.dp, minHeight = 40.dp)
            .clip(Ui.Corner)
            .background(if (filled) Ui.Text else if (selected) Ui.Raised else Ui.Raised)
            .border(1.dp, if (filled || selected) Ui.Text else Ui.Raised, Ui.Corner)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(
                icon, null, size = 18,
                color = if (!enabled) Ui.Muted else if (filled) Ui.Background else Ui.Text,
            )
            Spacer(Modifier.width(7.dp))
        }
        Label(
            text,
            color = when {
                !enabled -> Ui.Muted
                filled -> Ui.Background
                else -> Ui.Text
            },
            bold = primary || selected, maxLines = 2,
        )
    }
}

/** A block grouping related controls. */
@Composable
fun Card(title: String? = null, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Surface).border(1.dp, Ui.Line, Ui.Corner)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (title != null) Label(title, bold = true, size = 13)
        content()
    }
}

/** Settings most people never need; closed until asked for. */
@Composable
fun Advanced(content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Label(
        if (open) "Advanced  ▴" else "Advanced  ▾",
        Modifier.fillMaxWidth().clickable(role = Role.Button) { open = !open }.padding(vertical = 6.dp),
        size = 13, color = Ui.Muted, bold = true,
    )
    if (open) Column(verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

/** Buttons laid out in a wrapping row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Buttons(content: @Composable () -> Unit) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

/**
 * Pick one of several. Up to three short options become a segmented control; more open a list from a
 * settings row, so that long option lists never turn into a wall of buttons.
 */
@Composable
fun <T> Choice(
    label: String,
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    name: (T) -> String = { it.toString() },
) {
    val icon = labelIcon(label)
    if (options.size <= 3 && options.all { name(it).length <= 12 }) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (label.isNotEmpty()) RowHead(icon, label)
            Row(Modifier.fillMaxWidth().clip(Ui.Corner).border(1.dp, Ui.Line, Ui.Corner)) {
                options.forEachIndexed { index, option ->
                    val on = option == selected
                    Box(
                        Modifier.weight(1f).defaultMinSize(minHeight = 40.dp)
                            .background(if (on) Ui.Text else Color.Transparent)
                            .clickable(role = Role.Tab) { onSelect(option) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Label(name(option), color = if (on) Ui.Background else Ui.Text, bold = on, size = 13)
                    }
                }
            }
        }
    } else {
        var open by rememberSaveable { mutableStateOf(false) }
        OptionRow(icon, label, name(selected)) { open = true }
        if (open) AppDialog(label, { open = false }) {
            options.forEach { option ->
                val on = option == selected
                Row(
                    Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
                        .clickable(role = Role.Tab) { onSelect(option); open = false },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label(name(option), Modifier.weight(1f), color = Ui.Text, bold = on)
                    if (on) Image(
                        painterResource(R.drawable.ic_t_check), "Selected", Modifier.size(20.dp),
                        colorFilter = ColorFilter.tint(Ui.Text),
                    )
                }
            }
        }
    }
}

/** A single scrolling line of choices, for editor toolbars. */
@Composable
fun <T> Strip(options: List<T>, selected: T, onSelect: (T) -> Unit, name: (T) -> String) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        options.forEach { AppButton(name(it), { onSelect(it) }, selected = it == selected) }
    }
}

@Composable
fun SliderRow(
    label: String,
    value: Float,
    onChange: (Float) -> Unit,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    text: String = "${(value * 100).toInt()}%",
    enabled: Boolean = true,
    onDone: () -> Unit = {},
) {
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (LocalRowIcons.current) RowHead(labelIcon(label), label, Modifier.weight(1f), enabled)
            else Label(label, Modifier.weight(1f), size = 13)
            Label(text, size = 13, color = Ui.Muted)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            onValueChangeFinished = onDone,
            valueRange = range,
            enabled = enabled,
            modifier = Modifier.height(32.dp),
            colors = SliderDefaults.colors(
                thumbColor = Ui.Text, activeTrackColor = Ui.Text, inactiveTrackColor = Ui.Line,
            ),
            // A thin neutral track and a small thumb; the accent colour is kept for chosen things.
            thumb = {
                Box(Modifier.size(16.dp).clip(CircleShape).background(if (enabled) Ui.Text else Ui.Line))
            },
            track = { state ->
                val span = (state.valueRange.endInclusive - state.valueRange.start).coerceAtLeast(0.0001f)
                val fraction = ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().height(2.dp).background(Ui.Line)) {
                    Box(Modifier.fillMaxWidth(fraction).height(2.dp).background(if (enabled) Ui.Text else Ui.Line))
                }
            },
        )
    }
}

/** Tool screens show an icon at the start of every slider; the editors have their own. */
val LocalRowIcons = androidx.compose.runtime.compositionLocalOf { false }

/** A drawable which suits a setting, found from its name, so that every setting wears the same kind of icon. */
@DrawableRes
fun labelIcon(label: String): Int {
    val l = label.lowercase()
    fun has(vararg w: String) = w.any { it in l }
    return when {
        has("width", "height", "size", "dimension", "resolution", "scale") -> R.drawable.ic_t_resize
        has("frame rate", "frames per", "fps") -> R.drawable.ic_t_fps
        has("quality", "strength", "intensity", "level") -> R.drawable.ic_t_strength
        has("format", "type", "convert") -> R.drawable.ic_t_convert
        has("dither", "grain", "noise") -> R.drawable.ic_t_grain
        has("time", "duration", "seconds", "length") -> R.drawable.ic_t_duration
        has("speed") -> R.drawable.ic_t_speed
        has("repeat", "loop") -> R.drawable.ic_t_reorder
        has("aspect", "shape", "ratio") -> R.drawable.ic_t_ratio
        has("sound", "audio", "bitrate", "channel") -> R.drawable.ic_t_audio
        has("volume") -> R.drawable.ic_t_volume
        has("colour", "color") -> R.drawable.ic_t_palette
        has("save", "keep", "output", "folder", "name") -> R.drawable.ic_t_storage
        has("metadata", "location", "private") -> R.drawable.ic_t_shield
        has("background") -> R.drawable.ic_t_cutout
        has("edge", "smooth", "feather", "sharp") -> R.drawable.ic_t_sharpness
        has("page", "pdf") -> R.drawable.ic_t_pdf
        has("rotate", "turn") -> R.drawable.ic_t_rotate
        else -> R.drawable.ic_t_adjust
    }
}

/** The icon and name that start every settings row. */
@Composable
private fun RowHead(@DrawableRes icon: Int, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Image(
            painterResource(icon), null, Modifier.size(20.dp),
            colorFilter = ColorFilter.tint(if (enabled) Ui.Text else Ui.Muted),
        )
        Label(label, color = if (enabled) Ui.Text else Ui.Muted)
    }
}

/** One setting on a line: icon, name, current value; tapping opens its choices. */
@Composable
fun OptionRow(@DrawableRes icon: Int, label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp).clickable(role = Role.Button, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowHead(icon, label, Modifier.weight(1f))
        Label(value, color = Ui.Text, bold = true, size = 14)
        Spacer(Modifier.width(4.dp))
        Image(painterResource(R.drawable.ic_t_right), null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(Ui.Muted))
    }
}

/**
 * The one switch of the app. It only shows the state: the row around it takes the touch, so the whole line
 * is the target and screen readers meet a single control.
 */
@Composable
private fun AppSwitch(checked: Boolean, enabled: Boolean) {
    val track by animateColorAsState(
        when {
            checked -> Ui.AccentFill
            Ui.isDark -> Color(0xFF45464F)
            else -> Color(0xFFC9C6CF)
        },
        tween(160), label = "track",
    )
    val offset by animateDpAsState(if (checked) 21.dp else 3.dp, tween(160), label = "thumb")
    val thumb = if (checked || !Ui.isDark) Color.White else Color(0xFFD9D8DE)
    Box(
        Modifier.size(width = 44.dp, height = 26.dp).clip(Ui.Pill)
            .background(if (enabled) track else track.copy(alpha = 0.4f)),
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(Modifier.offset(x = offset).size(20.dp).clip(Ui.Pill).background(if (enabled) thumb else thumb.copy(alpha = 0.7f)))
    }
}

@Composable
fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(
        Modifier.fillMaxWidth().defaultMinSize(minHeight = 44.dp)
            .toggleable(checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RowHead(labelIcon(label), label, Modifier.weight(1f), enabled)
        Spacer(Modifier.width(8.dp))
        AppSwitch(checked, enabled)
    }
}

@Composable
fun TextInput(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    numbersOnly: Boolean = true,
    placeholder: String = "",
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (label.isNotEmpty()) Label(label, size = 13)
        Box(
            Modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Raised).border(1.dp, Ui.Line, Ui.Corner)
                .padding(10.dp),
        ) {
            if (value.isEmpty() && placeholder.isNotEmpty()) Label(placeholder, color = Ui.Muted, size = 15)
            BasicTextField(
                value = value,
                onValueChange = { input ->
                    onChange(if (numbersOnly) input.filter { it.isDigit() }.take(7) else input.take(100))
                },
                singleLine = true,
                textStyle = TextStyle(color = Ui.Text, fontSize = 15.sp),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (numbersOnly) KeyboardType.Number else KeyboardType.Text,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

/** Measured progress, or an animated bar when progress cannot be measured. */
@Composable
fun ProgressBar(fraction: Float?) {
    val modifier = Modifier.fillMaxWidth().height(6.dp)
    if (fraction == null) LinearProgressIndicator(modifier = modifier, color = Ui.Text, trackColor = Ui.Line)
    else LinearProgressIndicator(
        progress = { fraction }, modifier = modifier, color = Ui.Text, trackColor = Ui.Line,
    )
}

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconButton(R.drawable.ic_t_back, "Back", onBack)
        else Spacer(Modifier.width(12.dp))
        Label(title, Modifier.weight(1f).padding(start = 4.dp, top = 10.dp, bottom = 10.dp), size = 18, bold = true, maxLines = 1)
        actions()
    }
}

@Composable
fun AppDialog(title: String, onClose: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onClose) {
        Column(
            Modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Surface)
                .verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Label(title, size = 17, bold = true)
            content()
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Swatches(colors: List<Int>, selected: Int, onSelect: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            colors.forEach { value ->
                Box(
                    Modifier.size(38.dp).clip(Ui.Corner).background(Color(value))
                        .border(if (value == selected) 3.dp else 1.dp, if (value == selected) Ui.Accent else Ui.Line, Ui.Corner)
                        .clickable(onClickLabel = "Choose colour", role = Role.Button) { onSelect(value) },
                )
            }
        }
        // Wheel, HEX and RGB, the eyedropper, recent colours and the rest of the shared picker.
        com.mediastudio.app.studio.color.UniversalPicker(selected, onSelect, {}, presets = emptyList())
    }
}
