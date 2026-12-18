package com.mediastudio.app.camera

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.camera.core.ImageCapture
import androidx.compose.runtime.remember
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.image.camera.BorderStyle
import com.mediastudio.image.camera.CameraShape
import com.mediastudio.image.camera.Cameras
import com.mediastudio.image.camera.DigicamCamera
import com.mediastudio.image.camera.Stamp
import com.mediastudio.image.camera.StampFormat
import com.mediastudio.image.camera.LightKind

/** The camera's own palette: always dark, with one yellow for whatever is chosen. */
internal object Cam {
    val Yellow = Color(0xFFF6E96B)
    val Sheet = Color(0xFF232323)
    val Tile = Color(0xFF171717)
    val Frame = Color(0xFF0C0C0C)
    val Edge = Color(0xFF2B2B2B)
    val Dim = Color(0xFF8E8E8E)
}

@Composable
internal fun CamIcon(@DrawableRes icon: Int, color: Color, size: Int = 24) {
    Image(painterResource(icon), null, Modifier.size(size.dp), colorFilter = ColorFilter.tint(color))
}

/** A round dark button with one icon. */
@Composable
internal fun CamRound(@DrawableRes icon: Int, description: String, onClick: () -> Unit, enabled: Boolean = true) {
    Box(
        Modifier.size(46.dp).clip(CircleShape).background(Color(0xFF242424))
            .clickable(enabled = enabled, onClickLabel = description, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { CamIcon(icon, if (enabled) Color.White else Cam.Dim, 22) }
}

@Composable
private fun ToolIcon(@DrawableRes icon: Int, description: String, active: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).clip(CircleShape).clickable(onClickLabel = description, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { CamIcon(icon, if (active) Cam.Yellow else Color.White, 26) }
}

/** Close, flash, timer, picture shape, gridlines and settings, in a strip above the viewfinder. */
@Composable
internal fun ToolsRow(model: CameraModel, onClose: () -> Unit, onSettings: () -> Unit) {
    val options = model.options
    val abilities = model.controller.abilities
    Row(
        Modifier.fillMaxWidth().height(52.dp).padding(horizontal = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToolIcon(R.drawable.ic_t_close, "Close the camera", false, onClose)
        if (abilities?.flash == true) {
            val icon = when (options.flash) {
                ImageCapture.FLASH_MODE_ON -> R.drawable.ic_t_flash
                ImageCapture.FLASH_MODE_AUTO -> R.drawable.ic_t_flashauto
                else -> R.drawable.ic_t_flashoff
            }
            ToolIcon(icon, "Flash", options.flash != ImageCapture.FLASH_MODE_OFF) {
                model.change {
                    it.copy(
                        flash = when (it.flash) {
                            ImageCapture.FLASH_MODE_OFF -> ImageCapture.FLASH_MODE_AUTO
                            ImageCapture.FLASH_MODE_AUTO -> ImageCapture.FLASH_MODE_ON
                            else -> ImageCapture.FLASH_MODE_OFF
                        }
                    )
                }
            }
        }
        // Each press moves on: off, 3, 5, 10 seconds.
        Row(
            Modifier.height(48.dp).clip(CircleShape)
                .clickable(onClickLabel = "Timer", role = Role.Button) {
                    model.change {
                        it.copy(timer = when (it.timer) { 0 -> 3; 3 -> 5; 5 -> 10; else -> 0 })
                    }
                }.padding(horizontal = 11.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            val on = options.timer != 0
            CamIcon(R.drawable.ic_t_timer, if (on) Cam.Yellow else Color.White, 24)
            if (on) Label("${options.timer}s", size = 13, bold = true, color = Cam.Yellow)
        }
        Box(
            Modifier.height(30.dp).width(50.dp).clip(RoundedCornerShape(7.dp))
                .border(1.6.dp, Color.White, RoundedCornerShape(7.dp))
                .clickable(onClickLabel = "Picture shape", role = Role.Button) {
                    model.change { it.copy(shape = CameraShape.entries[(it.shape.ordinal + 1) % CameraShape.entries.size]) }
                },
            contentAlignment = Alignment.Center,
        ) { Label(options.shape.label, size = 12, bold = true, color = Color.White, maxLines = 1) }
        ToolIcon(R.drawable.ic_t_gridlines, "Gridlines", options.grid) { model.change { it.copy(grid = !it.grid) } }
        ToolIcon(R.drawable.ic_t_settings, "Settings", false, onSettings)
    }
}

/** Video and Photo, as plain words. */
@Composable
internal fun ModeSelector(model: CameraModel) {
    val current = if (model.options.video) 0 else 1
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(34.dp, Alignment.CenterHorizontally)) {
        listOf("Video", "Photo").forEachIndexed { index, name ->
            val on = index == current
            Label(
                name, Modifier.clip(RoundedCornerShape(8.dp)).clickable(role = Role.Tab) { model.setMode(index) }.padding(horizontal = 6.dp, vertical = 8.dp),
                size = 19, bold = on, color = if (on) Color.White else Cam.Dim,
            )
        }
    }
}

/**
 * Gallery on the left with the way to import a phone photo under it, the shutter in the middle, and the chosen
 * filter on the right with the way to switch cameras under it. Tapping the filter opens the filter sheet.
 */
@Composable
internal fun CameraControls(
    model: CameraModel,
    ready: Boolean,
    onShutter: () -> Unit,
    onGallery: () -> Unit,
    onImport: () -> Unit,
    onFilters: () -> Unit,
) {
    val video = model.options.video
    Column(Modifier.fillMaxWidth().padding(horizontal = 26.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Box(
                Modifier.size(62.dp).clip(RoundedCornerShape(16.dp)).background(Cam.Tile).border(1.dp, Cam.Edge, RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button, onClickLabel = "Digicam gallery", onClick = onGallery),
                contentAlignment = Alignment.Center,
            ) {
                val last = model.lastPhoto
                if (last != null) Image(last.asImageBitmap(), "Digicam gallery", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else CamIcon(R.drawable.ic_t_gallery, Color.White, 26)
            }
            // The shutter never changes while a picture is being saved, so the camera stays steady.
            Box(
                Modifier.size(84.dp).clip(CircleShape).background(Color(0xFF1C1C1C)).border(2.dp, Color(0xFF343434), CircleShape)
                    .clickable(
                        enabled = ready, role = Role.Button,
                        onClickLabel = when {
                            video && model.recording -> "Stop recording"
                            video -> "Start recording"
                            model.countdown > 0 -> "Stop the timer"
                            else -> "Take photo"
                        },
                    ) { onShutter() },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier.size(66.dp).clip(CircleShape).background(
                        Brush.verticalGradient(
                            listOf(
                                if (video) Color(0xFFE5483B) else Color(0xFF4A4A4A),
                                if (video) Color(0xFFB02A20) else Color(0xFF2A2A2A),
                            )
                        )
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (model.countdown > 0 || model.recording) Box(Modifier.size(22.dp).background(Color.White, RoundedCornerShape(5.dp)))
                }
            }
            Box(
                Modifier.width(78.dp).height(62.dp).clip(RoundedCornerShape(16.dp))
                    .clickable(role = Role.Button, onClickLabel = "Filters, ${model.camera.name}", onClick = onFilters),
                contentAlignment = Alignment.Center,
            ) { CameraArt(model.camera, Modifier.height(58.dp)) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            CamRound(R.drawable.ic_t_addphoto, "Choose a photo from this phone", onImport, model.busy == null && !model.recording)
            if (model.controller.abilities?.canSwitch == true) {
                CamRound(
                    R.drawable.ic_t_switchcam, "Switch camera", { model.change { it.copy(front = !it.front) } },
                    model.countdown == 0 && model.busy == null && !model.recording,
                )
            } else Spacer(Modifier.size(46.dp))
        }
    }
}

/** One filter: its illustrated camera above its name; the chosen one has its name in a yellow pill. */
@Composable
internal fun FilterCard(
    camera: DigicamCamera, chosen: Boolean, modifier: Modifier = Modifier,
    favourite: Boolean? = null, onFavourite: () -> Unit = {}, onClick: () -> Unit,
) {
    Box(modifier) {
    Column(
        modifier.clip(RoundedCornerShape(14.dp)).clickable(role = Role.Button, onClickLabel = camera.name, onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.height(64.dp), contentAlignment = Alignment.Center) { CameraArt(camera, Modifier.height(60.dp)) }
        Box(
            Modifier.clip(CircleShape).background(if (chosen) Cam.Yellow else Color.Transparent).padding(horizontal = 12.dp, vertical = 3.dp),
        ) { Label(camera.name, size = 15, bold = chosen, color = if (chosen) Color.Black else Color.White, maxLines = 1) }
    }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Label(title, size = 17, color = Cam.Dim)
        Canvas(Modifier.weight(1f).height(2.dp)) {
            drawLine(
                Color(0xFF3A3A3A), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 1.5.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8.dp.toPx(), 6.dp.toPx())),
            )
        }
    }
}

@Composable
internal fun EffectTile(@DrawableRes icon: Int, label: String, active: Boolean, onClick: () -> Unit) {
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).clickable(role = Role.Button, onClickLabel = label, onClick = onClick).padding(2.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(68.dp).clip(RoundedCornerShape(16.dp)).background(Cam.Tile), contentAlignment = Alignment.Center) {
            CamIcon(icon, if (active) Cam.Yellow else Color.White, 30)
        }
        Label(label, size = 15, color = if (active) Cam.Yellow else Cam.Dim, maxLines = 1)
    }
}

@Composable
private fun <T> Chips(options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            val on = option == selected
            Box(
                Modifier.clip(CircleShape).background(if (on) Cam.Yellow else Cam.Tile).clickable(role = Role.Tab) { onSelect(option) }
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            ) { Label(name(option), size = 14, bold = on, color = if (on) Color.Black else Color.White, maxLines = 1) }
        }
    }
}

private fun stampColor(stamp: Stamp): Color = when (stamp) {
    Stamp.ORANGE -> Color(0xFFFF9A1F)
    Stamp.YELLOW -> Color(0xFFFFE14A)
    Stamp.RED -> Color(0xFFFF4B2E)
    Stamp.GREEN -> Color(0xFF5BFF7A)
    Stamp.CYAN -> Color(0xFF4FE3FF)
    Stamp.PINK -> Color(0xFFFF6FC8)
    else -> Color(0xFFF4F4EE)
}

/** The controls of one effect, shown under the effect tiles. */
@Composable
internal fun EffectDetail(
    panel: String, camera: DigicamCamera, setup: CameraSetup, strength: Float,
    changeSetup: ((CameraSetup) -> CameraSetup) -> Unit, changeStrength: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (panel) {
            "strength" -> SliderRow("Strength", strength, { v -> changeStrength(v) })
            "border" -> {
                Chips(camera.borders, setup.border, { it.label }) { b -> changeSetup { it.copy(border = b) } }
                if (setup.border != BorderStyle.NONE) SliderRow("Thickness", setup.thickness, { v -> changeSetup { it.copy(thickness = v) } })
            }
            "light" -> {
                Chips(LightKind.entries, setup.light, { it.label }) { k -> changeSetup { it.copy(light = k) } }
                if (setup.light != LightKind.OFF) {
                    SliderRow("Amount", setup.lightAmount, { v -> changeSetup { it.copy(lightAmount = v) } })
                    Label("Follows the light in front of the camera: it moves with the brightest part, takes its colour and fades in dim rooms.", size = 12, color = Cam.Dim)
                }
            }
            "date" -> {
                Chips(listOf(false, true), setup.stamp, { if (it) "Date on" else "Date off" }) { on -> changeSetup { it.copy(stamp = on) } }
                if (setup.stamp) {
                    Label("Style", size = 13, color = Cam.Dim)
                    Chips(StampFormat.entries, setup.stampFormat, { it.label }) { f -> changeSetup { it.copy(stampFormat = f) } }
                    Label("Colour", size = 13, color = Cam.Dim)
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        listOf(Stamp.ORANGE, Stamp.YELLOW, Stamp.RED, Stamp.WHITE, Stamp.GREEN, Stamp.CYAN, Stamp.PINK).forEach { colour ->
                            Box(
                                Modifier.size(36.dp).clip(CircleShape).background(stampColor(colour))
                                    .border(if (colour == setup.stampColour) 3.dp else 1.dp, if (colour == setup.stampColour) Color.White else Cam.Edge, CircleShape)
                                    .clickable(onClickLabel = colour.name, role = Role.Button) { changeSetup { it.copy(stampColour = colour) } },
                            )
                        }
                    }
                    Label("Position", size = 13, color = Cam.Dim)
                    Chips(listOf(0, 1, 4, 2, 3, 5), setup.corner, { listOf("Bottom right", "Bottom left", "Top right", "Top left", "Bottom middle", "Top middle")[it] }) { c ->
                        changeSetup { it.copy(corner = c) }
                    }
                }
            }
        }
    }
}

/**
 * The filter sheet: the quick row of filters, then the effects of the chosen one. Used over the viewfinder
 * ([onClose] set) and under a photo that is being reviewed.
 */
@Composable
internal fun FilterSheet(model: CameraModel, onAll: () -> Unit, onClose: (() -> Unit)?, modifier: Modifier = Modifier) {
    val chosen = model.camera
    var panel by rememberSaveable { mutableStateOf("") }
    // Every filter, with the ticked favourites first.
    val quick = remember(model.frequent) {
        model.frequent.mapNotNull { id -> Cameras.all.firstOrNull { it.id == id } } + Cameras.all.filter { it.id !in model.frequent }
    }
    val state = rememberLazyListState()
    LaunchedEffect(chosen.id) {
        val at = quick.indexOfFirst { it.id == chosen.id }
        if (at > 1) state.animateScrollToItem(at - 1)
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)).background(Cam.Sheet)
            .verticalScroll(rememberScrollState()).padding(bottom = 18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(34.dp).clickable(enabled = onClose != null, onClickLabel = "Close filters") { onClose?.invoke() },
            contentAlignment = Alignment.Center,
        ) { if (onClose != null) CamIcon(R.drawable.ic_t_down, Cam.Dim, 30) }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Row(
                Modifier.clip(CircleShape).border(1.dp, Cam.Edge, CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                CameraArt(chosen, Modifier.height(24.dp))
                Label(chosen.name.uppercase(), size = 16, color = Color.White, maxLines = 1)
                Box(
                    Modifier.size(28.dp).clip(CircleShape)
                        .clickable(onClickLabel = "Favourite ${chosen.name}", role = Role.Checkbox) { model.toggleFrequent(chosen.id) },
                    contentAlignment = Alignment.Center,
                ) { CamIcon(R.drawable.ic_t_heart, if (chosen.id in model.frequent) Cam.Yellow else Cam.Dim, 20) }
            }
            Row(
                Modifier.clip(CircleShape).border(1.dp, Cam.Edge, CircleShape).clickable(role = Role.Button, onClickLabel = "All filters", onClick = onAll)
                    .padding(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Label("ALL", size = 16, color = Color.White)
                CamIcon(R.drawable.ic_t_right, Color.White, 20)
            }
        }
        SectionHeader(if (model.frequent.isEmpty()) "${Cameras.all.size} Filters · tap the heart to favourite" else "${model.frequent.size} favourites first · ${Cameras.all.size} Filters")
        LazyRow(Modifier.fillMaxWidth(), state = state, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(quick, key = { it.id }) { camera ->
                FilterCard(
                    camera, camera.id == chosen.id, Modifier.width(92.dp),
                    favourite = camera.id in model.frequent, onFavourite = { model.toggleFrequent(camera.id) },
                ) { model.change { it.copy(camera = camera.id) } }
            }
        }
        SectionHeader("Effects")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            EffectTile(R.drawable.ic_t_reset, "Reset", false) { model.resetCamera(); panel = "" }
            EffectTile(R.drawable.ic_t_strength, "Strength", panel == "strength" || model.options.strength < 1f) {
                panel = if (panel == "strength") "" else "strength"
            }
            EffectTile(R.drawable.ic_t_bulb, "Light", panel == "light" || model.setup.light != LightKind.OFF) {
                panel = if (panel == "light") "" else "light"
            }
            EffectTile(R.drawable.ic_t_frames, "Border", panel == "border" || model.setup.border != BorderStyle.NONE) {
                panel = if (panel == "border") "" else "border"
            }
            EffectTile(R.drawable.ic_t_history, "Date", panel == "date" || model.setup.stamp) {
                panel = if (panel == "date") "" else "date"
            }
            if (chosen.fisheye) EffectTile(R.drawable.ic_t_zoom, "Fisheye", model.setup.fisheye) {
                model.changeSetup { it.copy(fisheye = !it.fisheye) }
            }
        }
        if (panel.isNotEmpty()) EffectDetail(
            panel, model.camera, model.setup, model.options.strength,
            { change -> model.changeSetup(change) }, { v -> model.change { it.copy(strength = v) } },
        )
    }
}

/** Every filter in a grid. The tick puts a filter in the quick row; tapping the picture chooses it. */
@Composable
internal fun AllFilters(model: CameraModel, onClose: () -> Unit) {
    BackHandler { onClose() }
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.align(Alignment.CenterStart)) { CamRound(R.drawable.ic_t_back, "Back to the camera", onClose) }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label("All Filters", size = 22, bold = true, color = Color.White)
                Label("${model.frequent.size} favourites come first, newest on top", size = 14, color = Color.White)
            }
        }
        LazyVerticalGrid(
            GridCells.Fixed(3), Modifier.fillMaxSize().padding(horizontal = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
        ) {
            gridItems(Cameras.all, key = { it.id }) { camera ->
                val picked = camera.id == model.options.camera
                Box(
                    Modifier.clip(RoundedCornerShape(22.dp)).background(Color(0xFF161616))
                        .border(2.dp, if (picked) Cam.Yellow else Color.Transparent, RoundedCornerShape(22.dp))
                        .clickable(role = Role.Button, onClickLabel = camera.name) {
                            model.change { it.copy(camera = camera.id) }
                            onClose()
                        },
                ) {
                    Column(
                        Modifier.fillMaxWidth().padding(top = 26.dp, bottom = 18.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(Modifier.height(66.dp), contentAlignment = Alignment.Center) { CameraArt(camera, Modifier.height(62.dp)) }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Label(camera.name, size = 17, color = if (picked) Cam.Yellow else Color.White, maxLines = 1)
                            CamIcon(R.drawable.ic_t_right, if (picked) Cam.Yellow else Color.White, 18)
                        }
                    }
                    val inRow = camera.id in model.frequent
                    Box(
                        Modifier.align(Alignment.TopEnd).padding(10.dp).size(34.dp).clip(CircleShape)
                            .background(if (inRow) Cam.Yellow else Color.Transparent)
                            .border(1.5.dp, if (inRow) Cam.Yellow else Cam.Dim, CircleShape)
                            .clickable(onClickLabel = "Favourite ${camera.name}", role = Role.Checkbox) { model.toggleFrequent(camera.id) },
                        contentAlignment = Alignment.Center,
                    ) { CamIcon(R.drawable.ic_t_heart, if (inRow) Color.Black else Cam.Dim, 20) }
                }
            }
        }
    }
}
