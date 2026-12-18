package com.mediastudio.app.picker

import android.content.res.Resources
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.IconBadge
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.RatioShape
import com.mediastudio.app.ui.Swatches
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.CanvasPreset
import com.mediastudio.core.CanvasSize
import com.mediastudio.core.CanvasSizes
import com.mediastudio.core.CanvasUnit

/** The entry above the photo library. */
@Composable
fun BlankCanvasRow(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).clip(Ui.Corner).background(Ui.Surface)
            .clickable(role = Role.Button, onClick = onClick).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBadge(R.drawable.ic_t_canvas, 40)
        Column(Modifier.weight(1f)) {
            Label("Blank canvas", bold = true)
            Hint("Square, story, wallpaper, print or your own size")
        }
        Label("›", size = 22, color = Ui.Muted)
    }
}

private const val CUSTOM_SIZE = "Width and height"
private const val CUSTOM_RATIO = "Aspect ratio"

/**
 * Chooses the size and background of a new design.
 *
 * @param onCreate receives the size and the background colour, or null for a transparent one.
 */
@Composable
fun BlankCanvasScreen(maxPixels: Long, onCreate: (Int, Int, Int?) -> Unit, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    var transparent by rememberSaveable { mutableStateOf(false) }
    var color by rememberSaveable { mutableStateOf(-1) }
    var mode by rememberSaveable { mutableStateOf(CUSTOM_SIZE) }
    var width by rememberSaveable { mutableStateOf("1080") }
    var height by rememberSaveable { mutableStateOf("1080") }
    var unit by rememberSaveable { mutableStateOf(CanvasUnit.PIXELS) }
    var dpi by rememberSaveable { mutableStateOf(300) }
    var ratioWidth by rememberSaveable { mutableStateOf("4") }
    var ratioHeight by rememberSaveable { mutableStateOf("5") }
    var long by rememberSaveable { mutableStateOf("2000") }
    val screen = remember {
        val m = Resources.getSystem().displayMetrics
        CanvasPreset(
            "Wallpaper", "This screen", minOf(m.widthPixels, m.heightPixels), maxOf(m.widthPixels, m.heightPixels),
            "${minOf(m.widthPixels, m.heightPixels)} × ${maxOf(m.widthPixels, m.heightPixels)}",
        )
    }
    val groups = remember(screen) { (CanvasSizes.presets + screen).groupBy { it.group } }
    fun create(w: Int, h: Int) = onCreate(w, h, if (transparent) null else color)

    Column(Modifier.fillMaxSize().background(Ui.Background).imePadding()) {
        TopBar("Blank canvas", onBack)
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Label("Background", bold = true)
            if (!transparent) Swatches(
                listOf(-1, -0x1000000, -0x0A0A0B, -0x321C, -0x2B71, -0x3A2A07, -0x2D0A25, -0xE7E6E3),
                color,
            ) { color = it }
            AppButton(
                "Transparent", { transparent = !transparent }, selected = transparent, icon = R.drawable.ic_t_opacity,
            )
            groups.forEach { (group, presets) ->
                Label(group, bold = true)
                com.mediastudio.app.ui.Buttons {
                    presets.forEach { preset -> PresetTile(preset) { create(preset.width, preset.height) } }
                }
            }
            Label("Custom", bold = true)
            Choice("", listOf(CUSTOM_SIZE, CUSTOM_RATIO), mode, { mode = it })
            val result: CanvasSize
            if (mode == CUSTOM_SIZE) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    val pixels = unit == CanvasUnit.PIXELS
                    TextInput("Width", width, { width = it }, Modifier.weight(1f), numbersOnly = pixels)
                    TextInput("Height", height, { height = it }, Modifier.weight(1f), numbersOnly = pixels)
                }
                Choice("Unit", CanvasUnit.entries, unit, { unit = it }, { it.label })
                if (unit != CanvasUnit.PIXELS) {
                    Choice("Print resolution", listOf(72, 150, 300), dpi, { dpi = it }, { "$it dpi" })
                }
                result = CanvasSizes.custom(width, height, unit, dpi, maxPixels)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TextInput("Ratio width", ratioWidth, { ratioWidth = it }, Modifier.weight(1f), numbersOnly = false)
                    TextInput("Ratio height", ratioHeight, { ratioHeight = it }, Modifier.weight(1f), numbersOnly = false)
                }
                TextInput("Longer side in pixels", long, { long = it })
                result = CanvasSizes.ratio(ratioWidth, ratioHeight, long, maxPixels)
            }
            val error = result.error
            if (error != null) Label(error, color = Ui.Red, size = 13)
            else Hint("The canvas will be ${result.width} × ${result.height} pixels.")
            AppButton(
                "Create canvas", { create(result.width, result.height) }, Modifier.fillMaxWidth(),
                enabled = error == null, primary = true, icon = R.drawable.ic_t_check,
            )
        }
    }
}

@Composable
private fun PresetTile(preset: CanvasPreset, onClick: () -> Unit) {
    Column(
        Modifier.widthIn(min = 84.dp).clip(Ui.Corner).background(Ui.Surface)
            .clickable(role = Role.Button, onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Box { RatioShape(preset.width.toFloat(), preset.height.toFloat(), false) }
        Label(preset.name, size = 12, bold = true, maxLines = 1)
        Label(preset.note, size = 10, color = Ui.Muted, maxLines = 1)
    }
}
