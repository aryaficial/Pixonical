package com.mediastudio.app.ui

import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Slider
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.height
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * One choice out of a few, without a wall of buttons. A row of numbers becomes a slider which stops at
 * each of them; anything else becomes one joined bar, as wide as the panel or scrolling when it is long.
 */
@Composable
fun <T> OptionChips(
    options: List<T>,
    selected: T,
    onSelect: (T) -> Unit,
    name: (T) -> String = { it.toString() },
    icon: (T) -> Int? = { null },
    enabled: Boolean = true,
    title: String? = null,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (options.size >= 4 && options.all { it == null || it is Number }) {
            StepSlider(title.orEmpty(), options, selected, onSelect, name, enabled)
        } else {
            if (title != null) Label(title, size = 13)
            Segments(options, selected, onSelect, name, icon, enabled)
        }
    }
}

@Composable
private fun <T> StepSlider(
    title: String, options: List<T>, selected: T, onSelect: (T) -> Unit, name: (T) -> String, enabled: Boolean,
) {
    val index = options.indexOf(selected)
    Row(verticalAlignment = Alignment.CenterVertically) {
        Label(title, Modifier.weight(1f), size = 13)
        Label(if (index < 0) "Custom" else name(options[index]), size = 13, bold = true)
    }
    Slider(
        value = index.coerceAtLeast(0).toFloat(),
        onValueChange = { onSelect(options[it.roundToInt().coerceIn(0, options.lastIndex)]) },
        valueRange = 0f..options.lastIndex.toFloat(),
        steps = options.size - 2,
        enabled = enabled,
        modifier = Modifier.height(32.dp),
        colors = SliderDefaults.colors(
            thumbColor = Ui.AccentFill, activeTrackColor = Ui.AccentFill, inactiveTrackColor = Ui.Line,
            activeTickColor = Color.White, inactiveTickColor = Ui.Muted,
        ),
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Label(name(options.first()), size = 10, color = Ui.Muted)
        Label(name(options.last()), size = 10, color = Ui.Muted)
    }
}

@Composable
private fun <T> Segments(
    options: List<T>, selected: T, onSelect: (T) -> Unit, name: (T) -> String, icon: (T) -> Int?, enabled: Boolean,
) {
    val fits = options.size <= 4 && options.all { name(it).length <= 14 } ||
        options.size <= 6 && options.all { name(it).length <= 4 }
    Row(
        Modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Raised)
            .then(if (fits) Modifier else Modifier.horizontalScroll(rememberScrollState()))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        options.forEach { option ->
            val on = option == selected
            val glyph = icon(option)
            Column(
                (if (fits) Modifier.weight(1f) else Modifier).clip(Ui.Corner)
                    .background(if (on) Ui.AccentFill else Color.Transparent)
                    .selectable(on, enabled = enabled, role = Role.Tab) { onSelect(option) }
                    .padding(horizontal = if (fits) 4.dp else 12.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (glyph != null) Icon(glyph, null, size = 18, color = if (on) Color.White else Ui.Text)
                Label(name(option), size = 12, bold = on, color = if (on) Color.White else Ui.Text, maxLines = 1)
            }
        }
    }
}

/** A square icon button that can be on or off, with a short name under it. */
@Composable
fun ToggleChip(@DrawableRes icon: Int, label: String, on: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Column(
        Modifier.clip(Ui.Corner).clickable(enabled = enabled, role = Role.Switch) { onChange(!on) }.padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        androidx.compose.foundation.layout.Box(
            Modifier.size(46.dp).clip(Ui.Corner).background(if (on) Ui.Text else Ui.Raised),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, label, size = 22, color = if (on) Ui.Background else if (enabled) Ui.Text else Ui.Muted) }
        Label(label, size = 10, color = if (on) Ui.Text else Ui.Muted, maxLines = 1)
    }
}

/** A short line that says what the group does. */
@Composable
fun PanelNote(text: String) = Hint(text)
