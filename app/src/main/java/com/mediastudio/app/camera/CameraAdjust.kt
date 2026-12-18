package com.mediastudio.app.camera

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.ui.Label
import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private enum class CamTool(val title: String) {
    ISO("ISO"), SHUTTER("Shutter"), COLOUR("Temp & hue"), BEAUTY("Beauty"), LIGHT("Light"),
}

/** The height of the bar never changes, so opening a control never resizes the viewfinder. */
private val BAR = 76.dp

/** Calls [onAt] with the finger's place, 0 to 1 across and down, for as long as it stays down. */
private fun Modifier.drag(onAt: () -> (Float, Float) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        var change = awaitFirstDown()
        while (change.pressed) {
            onAt()(
                (change.position.x / size.width).coerceIn(0f, 1f),
                (change.position.y / size.height).coerceIn(0f, 1f),
            )
            change.consume()
            change = awaitPointerEvent().changes.firstOrNull { it.id == change.id } ?: break
        }
    }
}

/** A pill-shaped track with a yellow thumb. */
@Composable
private fun CamSlider(value: Float, onChange: (Float) -> Unit, description: String, modifier: Modifier = Modifier) {
    val change by rememberUpdatedState(onChange)
    Canvas(
        modifier.height(30.dp).semantics { contentDescription = description }
            .drag { { x, _ -> change(x) } },
    ) {
        val track = 20.dp.toPx()
        val thumb = 16.dp.toPx()
        drawRoundRect(
            Color(0xFF262626), Offset(0f, (size.height - track) / 2), Size(size.width, track), CornerRadius(track / 2),
        )
        drawRoundRect(
            Cam.Yellow, Offset(value.coerceIn(0f, 1f) * (size.width - thumb), (size.height - track - 4.dp.toPx()) / 2),
            Size(thumb, track + 4.dp.toPx()), CornerRadius(thumb / 2),
        )
    }
}

@Composable
private fun RoundTool(
    @DrawableRes icon: Int?, text: String?, description: String, active: Boolean, onClick: () -> Unit,
) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).background(Color(0xFF242424))
            .clickable(onClickLabel = description, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        val colour = if (active) Cam.Yellow else Color.White
        if (icon != null) Image(painterResource(icon), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(colour))
        else Label(text.orEmpty(), size = 12, bold = true, color = colour)
    }
}

private fun toolIcon(tool: CamTool): Int? = when (tool) {
    CamTool.COLOUR -> R.drawable.ic_t_temperature
    CamTool.BEAUTY -> R.drawable.ic_t_beauty
    CamTool.LIGHT -> R.drawable.ic_t_brightness
    CamTool.SHUTTER -> R.drawable.ic_t_aperture
    CamTool.ISO -> null
}

private fun changed(model: CameraModel, tool: CamTool): Boolean = when (tool) {
    CamTool.ISO -> model.controller.iso != null
    CamTool.SHUTTER -> model.controller.shutter != null
    CamTool.COLOUR -> model.options.temperature != 0f || model.options.tint != 0f
    CamTool.BEAUTY -> model.options.smooth > 0f || model.options.glow > 0f
    CamTool.LIGHT -> model.controller.exposure != 0
}

private fun time(nanos: Long): String =
    if (nanos >= 1_000_000_000L) String.format(Locale.US, "%.1fs", nanos / 1e9)
    else "1/${(1e9 / nanos).roundToInt()}s"

/**
 * ISO, shutter speed, temperature and hue, beauty and brightness under the viewfinder: a row of
 * tools, or the control of the chosen one with a button that puts it back to automatic.
 */
@Composable
internal fun AdjustBar(model: CameraModel) {
    var name by rememberSaveable { mutableStateOf("") }
    val tool = CamTool.entries.firstOrNull { it.name == name }
    Box(Modifier.fillMaxWidth().height(BAR).padding(horizontal = 14.dp), contentAlignment = Alignment.Center) {
        if (tool == null) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                CamTool.entries.forEach { entry ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        RoundTool(toolIcon(entry), "ISO", entry.title, changed(model, entry)) { name = entry.name }
                        Label(entry.title, size = 10, color = Cam.Dim, maxLines = 1)
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoundTool(toolIcon(tool), "ISO", "Close ${tool.title}", true) { name = "" }
                Box(Modifier.weight(1f).height(BAR), contentAlignment = Alignment.Center) { Control(model, tool) }
                RoundTool(null, "A", "${tool.title} back to automatic", !changed(model, tool)) {
                    when (tool) {
                        CamTool.ISO -> model.controller.updateIso(null)
                        CamTool.SHUTTER -> model.controller.updateShutter(null)
                        CamTool.COLOUR -> model.change { it.copy(temperature = 0f, tint = 0f) }
                        CamTool.BEAUTY -> model.change { it.copy(smooth = 0f, glow = 0f) }
                        CamTool.LIGHT -> model.controller.exposeAt(0)
                    }
                }
            }
        }
    }
}

/** A slider between two named ends with the present value above it. */
@Composable
private fun Ranged(value: String, low: String, high: String, position: Float, description: String, onChange: (Float) -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(value, size = 12, bold = true, color = Color.White, maxLines = 1)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Label(low, size = 11, color = Cam.Dim, maxLines = 1)
            CamSlider(position, onChange, description, Modifier.weight(1f))
            Label(high, size = 11, color = Cam.Dim, maxLines = 1)
        }
    }
}

@Composable
private fun Control(model: CameraModel, tool: CamTool) {
    val controller = model.controller
    val abilities = controller.abilities
    val options = model.options
    when (tool) {
        // Both are chosen on a scale of equal ratios, as a camera's dials are.
        CamTool.ISO -> {
            val range = abilities?.iso
            if (range == null || range.first < 1 || range.last <= range.first) {
                Label("This camera does not allow ISO to be set.", size = 12, color = Cam.Dim)
                return
            }
            val span = ln(range.last.toFloat() / range.first)
            val chosen = controller.iso
            Ranged(
                chosen?.toString() ?: "Auto", "${range.first}", "${range.last}",
                ln((chosen ?: controller.autoIso).coerceIn(range.first, range.last).toFloat() / range.first) / span,
                "ISO",
            ) { controller.updateIso((range.first * (range.last.toFloat() / range.first).pow(it)).roundToInt()) }
        }
        CamTool.SHUTTER -> {
            val range = abilities?.shutter
            if (range == null) {
                Label("This camera does not allow the shutter speed to be set.", size = 12, color = Cam.Dim)
                return
            }
            // The slowest time is on the left.
            val ratio = range.last.toDouble() / range.first
            val chosen = controller.shutter
            val now = (chosen ?: controller.autoShutter).coerceIn(range.first, range.last)
            Ranged(
                chosen?.let(::time) ?: "Auto", time(range.last), time(range.first),
                (ln(range.last.toDouble() / now) / ln(ratio)).toFloat(), "Shutter speed",
            ) { controller.updateShutter((range.last / ratio.pow(it.toDouble())).roundToLong()) }
        }
        CamTool.COLOUR -> ColourPad(model)
        CamTool.BEAUTY -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Smooth" to options.smooth, "Glow" to options.glow).forEach { (label, value) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Label(label, Modifier.width(48.dp), size = 12, color = Color.White, maxLines = 1)
                    CamSlider(value, { v ->
                        val amount = if (v < 0.04f) 0f else v
                        model.change { if (label == "Smooth") it.copy(smooth = amount) else it.copy(glow = amount) }
                    }, label, Modifier.weight(1f))
                }
            }
        }
        CamTool.LIGHT -> {
            val range = abilities?.exposure
            if (range == null || range.last <= range.first || controller.iso != null) {
                Label(
                    if (controller.iso != null) "Set ISO and shutter to A to change brightness."
                    else "This camera does not allow brightness to be set.",
                    size = 12, color = Cam.Dim,
                )
                return
            }
            val steps = range.last - range.first
            Ranged(
                String.format(Locale.US, "%+.1f EV", controller.exposure * abilities.exposureStep), "−", "+",
                (controller.exposure - range.first).toFloat() / steps, "Brightness",
            ) { controller.exposeAt(range.first + (it * steps).roundToInt()) }
        }
    }
}

/** Temperature across, hue up and down, with two ready settings beside it. */
@Composable
private fun ColourPad(model: CameraModel) {
    val options = model.options
    val change by rememberUpdatedState { x: Float, y: Float ->
        var temperature = x * 2f - 1f
        var tint = 1f - y * 2f
        // The middle catches, so that neutral is easy to return to.
        if (temperature in -0.08f..0.08f) temperature = 0f
        if (tint in -0.12f..0.12f) tint = 0f
        model.change { it.copy(temperature = temperature, tint = tint) }
    }
    Row(
        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        BoxWithConstraints(
            Modifier.weight(1f).height(56.dp).clip(RoundedCornerShape(12.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(Color(0xFF35A8FF), Color(0xFF9FE8C8), Color(0xFFFFE27A), Color(0xFFFF9B45)),
                    ),
                )
                .background(
                    Brush.verticalGradient(
                        listOf(Color(0xB0FF4FD8), Color(0x00FFFFFF), Color(0xB030E070)),
                    ),
                )
                .semantics { contentDescription = "Temperature and hue" }
                .drag { change },
        ) {
            val dot = 20.dp
            Box(
                Modifier.padding(
                    start = (maxWidth - dot) * ((options.temperature + 1f) / 2f),
                    top = (maxHeight - dot) * ((1f - options.tint) / 2f),
                ).size(dot).background(Color.White, CircleShape).border(2.dp, Color(0x66000000), CircleShape),
            )
        }
        RoundTool(R.drawable.ic_t_bulb, null, "Indoor lamp light", options.temperature == -0.5f) {
            model.change { it.copy(temperature = -0.5f, tint = 0f) }
        }
        RoundTool(R.drawable.ic_t_sun, null, "Warm daylight", options.temperature == 0.3f) {
            model.change { it.copy(temperature = 0.3f, tint = 0f) }
        }
    }
}
