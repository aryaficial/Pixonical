package com.mediastudio.app.studio.color

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.studio.Chip
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.ColorGradient
import com.mediastudio.core.GradientType
import com.mediastudio.image.studio.GradientShaders
import kotlin.math.abs
import kotlin.math.roundToInt

/** The same shader the renderers use, so a preview matches what ends up on the canvas. */
fun gradientBrush(g: ColorGradient): Brush = object : ShaderBrush() {
    override fun createShader(size: Size): Shader = GradientShaders.create(g, 0f, 0f, size.width, size.height)
}

/** A small rounded sample of a gradient. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GradientChip(g: ColorGradient, selected: Boolean, description: String, onClick: () -> Unit, onLongClick: (() -> Unit)? = null) {
    Box(
        Modifier.size(34.dp).clip(Ui.Pill).background(gradientBrush(g))
            .border(if (selected) 3.dp else 1.dp, if (selected) Ui.Accent else Ui.Line, Ui.Pill)
            .combinedClickable(onClickLabel = description, role = Role.Button, onLongClick = onLongClick, onClick = onClick),
    )
}

/** The strip with a marker for each colour: drag a marker to move it, tap the strip to add one. */
@Composable
private fun StopBar(g: ColorGradient, selected: Int, onSelect: (Int) -> Unit, onChange: (ColorGradient) -> Unit, onEnd: () -> Unit) {
    val ordered = g.ordered
    val strip = Brush.horizontalGradient(
        colorStops = ordered.map { it.position to Color(it.color) }.toTypedArray(),
    )
    val now by androidx.compose.runtime.rememberUpdatedState(g)
    Box(Modifier.fillMaxWidth().height(64.dp)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(top = 6.dp).height(26.dp).clip(Ui.Pill).background(strip).border(1.dp, Ui.Line, Ui.Pill))
        Canvas(
            Modifier.fillMaxWidth().height(64.dp).semantics { contentDescription = "Gradient colour stops" }.pointerInput(g.stops.size) {
                val inset = 14.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val g = now
                    fun position(x: Float) = ((x - inset) / (size.width - 2 * inset)).coerceIn(0f, 1f)
                    val hit = g.stops.withIndex().minByOrNull { abs(inset + it.value.position * (size.width - 2 * inset) - down.position.x) }
                    val near = hit != null && abs(inset + hit.value.position * (size.width - 2 * inset) - down.position.x) < 24.dp.toPx()
                    var index = if (near) hit!!.index else -1
                    var moved = false
                    var latest = g
                    if (index >= 0) onSelect(index)
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        change.consume()
                        if (index >= 0 && abs(change.position.x - down.position.x) > 4.dp.toPx()) moved = true
                        if (index >= 0 && moved) {
                            latest = latest.moveStop(index, position(change.position.x))
                            onChange(latest)
                        }
                        if (!change.pressed) break
                    }
                    if (index < 0) {
                        // A tap on empty strip adds a colour right there.
                        val added = g.addStop(position(down.position.x))
                        onChange(added)
                        onSelect(added.stops.lastIndex)
                    }
                    onEnd()
                }
            },
        ) {
            val inset = 14.dp.toPx()
            g.stops.forEachIndexed { i, stop ->
                val x = inset + stop.position * (size.width - 2 * inset)
                val on = i == selected
                val top = 36.dp.toPx()
                drawCircle(Color.White, if (on) 13.dp.toPx() else 11.dp.toPx(), Offset(x, top))
                drawCircle(Color(stop.color), if (on) 9.dp.toPx() else 7.dp.toPx(), Offset(x, top))
                drawCircle(if (on) Color(0xFF2F7BFF) else Color(0x66000000), if (on) 13.dp.toPx() else 11.dp.toPx(), Offset(x, top), style = Stroke(if (on) 2.5.dp.toPx() else 1.dp.toPx()))
            }
        }
    }
}

/**
 * The gradient tab: kind, colour stops, direction, opacity and intensity, then ready-made and saved gradients.
 * Everything calls [onChange] straight away so the canvas follows, and [onEnd] when an edit is finished.
 */
@Composable
fun GradientEditor(gradient: ColorGradient, onChange: (ColorGradient) -> Unit, onEnd: (ColorGradient) -> Unit) {
    val context = LocalContext.current
    var selected by remember { mutableIntStateOf(0) }
    val index = selected.coerceIn(0, gradient.stops.lastIndex)
    var latest by remember { androidx.compose.runtime.mutableStateOf(gradient) }
    latest = gradient
    fun change(next: ColorGradient) {
        latest = next
        onChange(next)
    }
    @Suppress("UNUSED_VARIABLE") val revision = ColorLibrary.revision
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth().height(70.dp).clip(Ui.Corner).background(gradientBrush(gradient)).border(1.dp, Ui.Line, Ui.Corner))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            GradientType.values().forEach { t -> Chip(t.label, gradient.type == t, { val n = gradient.copy(type = t); change(n); onEnd(n) }) }
        }
        StopBar(gradient, index, { selected = it }, { change(it) }, { onEnd(latest) })
        Hint("Drag a dot to move it, tap the strip to add a colour.")
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(22.dp).clip(Ui.Pill).background(Color(gradient.stops[index].color)).border(1.dp, Ui.Line, Ui.Pill))
            Label("Colour ${index + 1} of ${gradient.stops.size} · ${(gradient.stops[index].position * 100).roundToInt()}%", Modifier.weight(1f), size = 13)
            AppButton("Remove", { val n = gradient.removeStop(index); selected = 0; change(n); onEnd(n) }, enabled = gradient.stops.size > 2)
        }
        WheelPanel(gradient.stops[index].color, { change(latest.recolour(index, it)) }, { onEnd(latest) })
        if (gradient.type != GradientType.RADIAL) {
            SliderRow("Angle", gradient.angle, { change(latest.copy(angle = it.roundToInt().toFloat())) }, 0f..360f, "${gradient.angle.roundToInt()}°", onDone = { onEnd(latest) })
        }
        SliderRow("Opacity", gradient.opacity, { change(latest.copy(opacity = it)) }, 0f..1f, onDone = { onEnd(latest) })
        SliderRow("Intensity", gradient.intensity, { change(latest.copy(intensity = it.coerceAtLeast(0.1f))) }, 0.1f..1f, onDone = { onEnd(latest) })
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AppButton("Reverse", { val n = gradient.reversed(); change(n); onEnd(n) }, icon = R.drawable.ic_t_reverse)
            AppButton("Save gradient", { ColorLibrary.saveGradient(context, gradient) }, icon = R.drawable.ic_t_plus)
        }
        val saved = remember(ColorLibrary.revision) { ColorLibrary.gradients(context) }
        if (saved.isNotEmpty()) {
            Label("Your gradients", size = 12, color = Ui.Muted)
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                saved.forEach { g ->
                    GradientChip(g, g == gradient, "Use saved gradient. Press and hold to delete.", { change(g); onEnd(g) }, { ColorLibrary.forgetGradient(context, g) })
                }
            }
            Hint("Press and hold a saved gradient to delete it.")
        }
        Label("Gradients", size = 12, color = Ui.Muted)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ColorGradient.PRESETS.forEach { g ->
                GradientChip(g, g == gradient, "Use gradient", { selected = 0; change(g); onEnd(g) })
            }
        }
    }
}
