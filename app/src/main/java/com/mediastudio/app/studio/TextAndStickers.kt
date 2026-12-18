package com.mediastudio.app.studio

import com.mediastudio.app.R
import com.mediastudio.app.ui.Icon
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.Ui
import com.mediastudio.image.draw.FontCatalog
import com.mediastudio.image.draw.TextAlignment
import com.mediastudio.image.draw.Typefaces
import com.mediastudio.image.studio.TextLayer
import kotlin.math.roundToInt

private enum class TextTab(val label: String, val icon: Int) {
    WORDS("Words", R.drawable.ic_t_text), FONT("Font", R.drawable.ic_t_customsize),
    STYLE("Style", R.drawable.ic_t_adjust), COLOR("Colour", R.drawable.ic_t_palette),
    OUTLINE("Outline", R.drawable.ic_t_square), SHADOW("Shadow", R.drawable.ic_t_shadows),
}

@Composable
private fun TextTabs(selected: TextTab, onSelect: (TextTab) -> Unit) {
    Row(Modifier.fillMaxWidth()) {
        TextTab.entries.forEach { tab ->
            val on = tab == selected
            Column(
                Modifier.weight(1f).clip(Ui.Corner).background(if (on) Ui.AccentSoft else Color.Transparent)
                    .selectable(on, role = Role.Tab) { onSelect(tab) }.padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(tab.icon, null, size = 20, color = if (on) Ui.Accent else Ui.Muted)
                Label(tab.label, size = 10, color = if (on) Ui.Accent else Ui.Muted, maxLines = 1)
            }
        }
    }
}

/** A square formatting button: a letter styled as its effect, or lines showing an alignment. */
@Composable
private fun FormatButton(description: String, on: Boolean, onClick: () -> Unit, content: @Composable (Color) -> Unit) {
    Box(
        Modifier.size(44.dp).clip(Ui.Corner).background(if (on) Ui.AccentFill else Ui.Raised)
            .selectable(on, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content(if (on) Color.White else Ui.Text) }
}

@Composable
private fun AlignmentLines(align: TextAlignment, color: Color) {
    Canvas(Modifier.size(20.dp)) {
        listOf(1f, 0.6f, 0.85f, 0.5f).forEachIndexed { row, share ->
            val length = size.width * share
            val start = when (align.name) {
                "LEFT", "START" -> 0f
                "RIGHT", "END" -> size.width - length
                else -> (size.width - length) / 2
            }
            val y = size.height * (0.14f + row * 0.24f)
            drawLine(color, Offset(start, y), Offset(start + length, y), 2.dp.toPx(), StrokeCap.Round)
        }
    }
}

/**
 * Everything that can be changed about a text. [onChange] shows a change and [onDone] records it.
 * Used by both the photo and the video editor.
 */
@Composable
fun TextControls(layer: TextLayer, typefaces: Typefaces, onChange: (TextLayer) -> Unit, onDone: () -> Unit) {
    var tab by rememberSaveable { mutableStateOf(TextTab.WORDS) }
    TextTabs(tab) { tab = it }
    val style = layer.style
    fun set(next: com.mediastudio.image.studio.TextStyle) = onChange(layer.copy(style = next))
    fun apply(next: com.mediastudio.image.studio.TextStyle) {
        set(next)
        onDone()
    }
    when (tab) {
        TextTab.WORDS -> {
            Box(Modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Raised).padding(12.dp)) {
                BasicTextField(
                    value = layer.text,
                    // Typing is recorded as one step when the panel is closed or another setting changes.
                    onValueChange = { onChange(layer.copy(text = it.take(500))) },
                    textStyle = TextStyle(color = Ui.Text, fontSize = 16.sp),
                    cursorBrush = SolidColor(Ui.Accent),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp),
                )
            }
            Hint("Press enter for a new line. Drag the text on the preview to move it.")
        }
        TextTab.FONT -> {
            var group by remember { mutableStateOf(FontCatalog.of(style.font).group) }
            ChipRow(FontCatalog.fonts.map { it.group }.distinct(), group, { it }) { group = it }
            // Three cards to a row, each showing the face itself.
            FontCatalog.fonts.filter { it.group == group }.chunked(3).forEach { line ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    line.forEach { font ->
                        val selected = font.id == style.font
                        val family = remember(font.id) { FontFamily(typefaces.get(font.id)) }
                        Column(
                            Modifier.weight(1f).clip(Ui.Corner).background(if (selected) Ui.AccentSoft else Ui.Raised)
                                .border(2.dp, if (selected) Ui.Accent else Color.Transparent, Ui.Corner)
                                .selectable(selected, role = Role.Button) { apply(style.copy(font = font.id)) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text("Ag", color = Ui.Text, fontSize = 24.sp, fontFamily = family, maxLines = 1)
                            Label(font.label, size = 10, color = Ui.Muted, maxLines = 1)
                        }
                    }
                    repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        TextTab.STYLE -> {
            SliderRow(
                "Text size", style.size, { set(style.copy(size = it)) }, 8f..maxOf(400f, style.size),
                "${style.size.roundToInt()}", onDone = onDone,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FormatButton("Bold", style.bold, { apply(style.copy(bold = !style.bold)) }) {
                    Text("B", color = it, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
                FormatButton("Italic", style.italic, { apply(style.copy(italic = !style.italic)) }) {
                    Text("I", color = it, fontSize = 20.sp, fontStyle = FontStyle.Italic, fontFamily = FontFamily.Serif)
                }
                Spacer(Modifier.weight(1f))
                TextAlignment.entries.forEach { align ->
                    FormatButton("Align ${align.name.lowercase()}", style.align == align, { apply(style.copy(align = align)) }) {
                        AlignmentLines(align, it)
                    }
                }
            }
            Dial("Letter spacing", style.letterSpacing, -0.1f..0.6f, 0f, { set(style.copy(letterSpacing = it)) }, onDone)
            Dial("Line spacing", style.lineSpacing, 0.7f..2.2f, 1.15f, { set(style.copy(lineSpacing = it)) }, onDone)
            ToggleRow("Mirror text", layer.transform.flipX, {
                onChange(layer.copy(transform = layer.transform.copy(flipX = it)))
                onDone()
            })
            Dial(
                "Rotation", layer.transform.rotation, -180f..180f, 0f,
                { onChange(layer.copy(transform = layer.transform.copy(rotation = it))) }, onDone,
                "${layer.transform.rotation.roundToInt()}°",
            )
        }
        TextTab.COLOR -> {
            // One compact picker for one thing at a time, chosen by the tabs above it.
            var target by rememberSaveable { mutableStateOf(0) }
            com.mediastudio.app.studio.color.UnderTabs(listOf("Letters", "Fade to", "Box"), target, { target = it })
            when (target) {
                0 -> ColorPicker(
                    style.color, { set(style.copy(color = it, gradient = null)) }, onDone,
                    gradient = style.gradient, onFill = { c, g -> set(style.copy(color = c, gradient = g)) },
                )
                1 -> {
                    ColorPicker(
                        style.color2, { set(style.copy(color2 = it)) }, onDone,
                        none = "Plain", onNone = { set(style.copy(color2 = null)) },
                    )
                    Hint("The letters fade from their colour into this one.")
                }
                else -> ColorPicker(
                    style.boxColor, { set(style.copy(boxColor = it)) }, onDone,
                    none = "No box", onNone = { set(style.copy(boxColor = null)) },
                )
            }
        }
        TextTab.OUTLINE -> {
            SliderRow("Thickness", style.outline, { set(style.copy(outline = it)) }, 0f..0.3f, "${(style.outline * 100).roundToInt()}", onDone = onDone)
            ColorPicker(style.outlineColor, {
                set(style.copy(outlineColor = it, outline = if (style.outline == 0f) 0.08f else style.outline))
            }, onDone)
        }
        TextTab.SHADOW -> {
            SliderRow("Distance", style.shadow, { set(style.copy(shadow = it)) }, 0f..0.4f, "${(style.shadow * 100).roundToInt()}", onDone = onDone)
            SliderRow("Blur", style.shadowBlur, { set(style.copy(shadowBlur = it)) }, 0f..0.4f, "${(style.shadowBlur * 100).roundToInt()}", onDone = onDone)
            SliderRow("Direction", style.shadowAngle, { set(style.copy(shadowAngle = it)) }, 0f..360f, "${style.shadowAngle.roundToInt()}°", onDone = onDone)
            ColorPicker(style.shadowColor, {
                set(style.copy(shadowColor = it, shadow = if (style.shadow == 0f) 0.07f else style.shadow))
            }, onDone)
        }
    }
}
