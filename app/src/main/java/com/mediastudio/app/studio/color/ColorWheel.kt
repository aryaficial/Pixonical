package com.mediastudio.app.studio.color

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.Ui
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** A horizontal slider whose track is a [brush], for hue, brightness and similar values from 0 to 1. */
@Composable
fun TrackSlider(label: String, value: Float, brush: Brush, onChange: (Float) -> Unit, onEnd: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(30.dp).clip(Ui.Pill).background(brush)
            .border(1.dp, Ui.Line, Ui.Pill)
            .semantics { contentDescription = label }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    onChange((down.position.x / size.width).coerceIn(0f, 1f))
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull() ?: break
                        change.consume()
                        onChange((change.position.x / size.width).coerceIn(0f, 1f))
                        if (!change.pressed) break
                    }
                    onEnd()
                }
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(30.dp)) {
            val x = value.coerceIn(0f, 1f) * size.width
            drawCircle(Color.White, 12.dp.toPx(), Offset(x.coerceIn(12.dp.toPx(), size.width - 12.dp.toPx()), size.height / 2), style = Stroke(3.dp.toPx()))
            drawCircle(Color(0x55000000), 13.5.dp.toPx(), Offset(x.coerceIn(12.dp.toPx(), size.width - 12.dp.toPx()), size.height / 2), style = Stroke(1.dp.toPx()))
        }
    }
}

/** The colour wheel: the angle is the hue and the distance from the middle is the strength. */
@Composable
fun ColorWheel(hue: Float, saturation: Float, value: Float, onChange: (Float, Float) -> Unit, onEnd: () -> Unit, modifier: Modifier = Modifier) {
    val hues = remember { (0..12).map { Color(fromHsv(it * 30f, 1f, 1f)) } }
    Canvas(
        modifier.aspectRatio(1f).semantics { contentDescription = "Colour wheel" }.pointerInput(Unit) {
            awaitEachGesture {
                fun send(p: Offset) {
                    val c = Offset(size.width / 2f, size.height / 2f)
                    val r = min(size.width, size.height) / 2f
                    val dx = p.x - c.x
                    val dy = p.y - c.y
                    val h = (Math.toDegrees(atan2(dy, dx).toDouble()).toFloat() + 360f) % 360f
                    onChange(h, (hypot(dx, dy) / r).coerceIn(0f, 1f))
                }
                val down = awaitFirstDown()
                send(down.position)
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull() ?: break
                    change.consume()
                    send(change.position)
                    if (!change.pressed) break
                }
                onEnd()
            }
        },
    ) {
        val r = min(size.width, size.height) / 2f
        val c = Offset(size.width / 2, size.height / 2)
        drawCircle(Brush.sweepGradient(hues, c), r, c)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.Transparent), c, r), r, c)
        drawCircle(Color.Black.copy(alpha = 1f - value.coerceIn(0f, 1f)), r, c)
        val a = Math.toRadians(hue.toDouble())
        val p = Offset(c.x + (cos(a) * saturation * r).toFloat(), c.y + (sin(a) * saturation * r).toFloat())
        drawCircle(Color(fromHsv(hue, saturation, value)), 11.dp.toPx(), p)
        drawCircle(Color.White, 11.dp.toPx(), p, style = Stroke(3.dp.toPx()))
        drawCircle(Color(0x66000000), 12.5.dp.toPx(), p, style = Stroke(1.dp.toPx()))
    }
}

/**
 * Wheel, brightness slider, HEX and RGB boxes for one colour. [onChange] runs while the colour moves and
 * [onEnd] when the person lets go or finishes typing a whole colour.
 */
@Composable
fun WheelPanel(color: Int, onChange: (Int) -> Unit, onEnd: (Int) -> Unit) {
    var hsv by remember { mutableStateOf(hsvOf(color)) }
    var emitted by remember { mutableIntStateOf(color) }
    // A colour that arrives from outside (typed, sampled, a swatch) replaces the wheel position.
    if (color != emitted) {
        hsv = hsvOf(color)
        emitted = color
    }
    fun move(h: Float, s: Float, v: Float) {
        hsv = floatArrayOf(h, s, v)
        val c = fromHsv(h, s, v)
        emitted = c
        onChange(c)
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ColorWheel(
                hsv[0], hsv[1], hsv[2], { h, s -> move(h, s, hsv[2]) }, { onEnd(emitted) },
                Modifier.widthIn(max = 230.dp).fillMaxWidth(),
            )
        }
        TrackSlider(
            "Brightness", hsv[2], Brush.horizontalGradient(listOf(Color.Black, Color(fromHsv(hsv[0], hsv[1], 1f)))),
            { move(hsv[0], hsv[1], it) }, { onEnd(emitted) },
        )
        ColorFields(color, { onChange(it) }, onEnd)
    }
}

/** HEX and red, green and blue boxes; each applies as soon as it holds a valid value. */
@Composable
fun ColorFields(color: Int, onChange: (Int) -> Unit, onEnd: (Int) -> Unit) {
    var hex by remember(color) { mutableStateOf(hexOf(color).removePrefix("#")) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
        TextInput(
            "HEX", hex,
            { text ->
                val clean = text.removePrefix("#").filter { it.isLetterOrDigit() }.take(6).uppercase()
                hex = clean
                parseHex(clean)?.takeIf { clean.length == 6 }?.let { onChange(it); onEnd(it) }
            },
            Modifier.weight(1.5f), numbersOnly = false, placeholder = "RRGGBB",
        )
        val channels = listOf("R" to 16, "G" to 8, "B" to 0)
        for ((name, shift) in channels) {
            var text by remember(color) { mutableStateOf(((color ushr shift) and 255).toString()) }
            TextInput(
                name, text,
                { t ->
                    val clean = t.filter { it.isDigit() }.take(3)
                    text = clean
                    clean.toIntOrNull()?.takeIf { it in 0..255 }?.let { v ->
                        val next = (color and (255 shl shift).inv()) or (v shl shift) or (0xFF shl 24)
                        onChange(next)
                        onEnd(next)
                    }
                },
                Modifier.weight(1f),
            )
        }
    }
}
