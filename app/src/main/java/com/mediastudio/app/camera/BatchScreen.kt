package com.mediastudio.app.camera

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.verticalScroll
import com.mediastudio.image.camera.BorderStyle
import com.mediastudio.image.camera.LightKind
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.ui.AppDialog
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.image.camera.Cameras

/**
 * One photo or several, each with its own camera, strength, light, border and date: a big preview, the photos in a strip, the cameras in a row and the
 * effects. "Apply all" (several photos only) gives the current photo's look to every photo; the tick develops and saves them and opens the gallery.
 */
@Composable
internal fun BatchScreen(model: CameraModel, onAdd: () -> Unit) {
    val items = model.batch ?: return
    val index = model.batchAt.coerceIn(0, items.size - 1)
    val item = items[index]
    var comparing by remember { mutableStateOf(false) }
    var panel by remember { mutableStateOf("") }
    val multi = items.size > 1
    var leaving by remember { mutableStateOf(false) }
    BackHandler { leaving = true }

    val order = remember(model.frequent) {
        model.frequent.mapNotNull { id -> Cameras.all.firstOrNull { it.id == id } } + Cameras.all.filter { it.id !in model.frequent }
    }
    val carousel = rememberLazyListState()
    // Only a move to another photo scrolls the row; choosing a camera never jumps it away from the finger.
    LaunchedEffect(index) {
        val at = order.indexOfFirst { it.id == item.camera }
        if (at > 1) carousel.scrollToItem(at - 1)
    }
    val strip = rememberLazyListState()
    LaunchedEffect(index) { strip.animateScrollToItem(maxOf(0, index - 1)) }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            CamRound(R.drawable.ic_t_back, "Leave", { leaving = true })
            Label("${index + 1} / ${items.size}", size = 15, color = Cam.Dim)
            Box(
                Modifier.size(46.dp).clip(CircleShape).background(Cam.Yellow)
                    .clickable(enabled = model.busy == null, role = Role.Button, onClickLabel = "Save all ${items.size} photos") { model.batchSave() },
                contentAlignment = Alignment.Center,
            ) { CamIcon(R.drawable.ic_t_check, Color.Black, 24) }
        }
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp), contentAlignment = Alignment.Center) {
            val shown = if (comparing) (model.batchOriginal ?: model.batchPreview) else model.batchPreview
            if (shown != null) Image(shown.asImageBitmap(), "Photo ${index + 1}", Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            // Hold the button to see the photo as it was.
            Box(
                Modifier.align(Alignment.BottomEnd).padding(10.dp).size(46.dp).clip(CircleShape)
                    .background(if (comparing) Cam.Yellow else Color(0xCC242424))
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            awaitFirstDown()
                            comparing = true
                            waitForUpOrCancellation()
                            comparing = false
                        }
                    },
                contentAlignment = Alignment.Center,
            ) { CamIcon(R.drawable.ic_t_compare, if (comparing) Color.Black else Color.White, 22) }
            if (item.video) Label(
                "Video · the look is applied to every frame when saved", size = 12, color = Color.White,
                modifier = Modifier.align(Alignment.TopStart).padding(8.dp).background(Color(0x99000000), RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 4.dp),
            )
            model.busy?.let { Label(it, size = 16, bold = true, color = Color.White) }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.padding(start = 12.dp).size(56.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF242424))
                    .clickable(role = Role.Button, onClickLabel = "Add more", onClick = onAdd),
                contentAlignment = Alignment.Center,
            ) { CamIcon(R.drawable.ic_t_plus, Color.White, 24) }
            LazyRow(Modifier.weight(1f), state = strip, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(items, key = { _, each -> each.id }) { at, each ->
                    Box(
                        Modifier.size(56.dp).clip(RoundedCornerShape(10.dp))
                            .border(if (at == index) 3.dp else 0.dp, if (at == index) Cam.Yellow else Color.Transparent, RoundedCornerShape(10.dp))
                            .clickable(role = Role.Button, onClickLabel = "Photo ${at + 1}") { model.batchSelect(at) },
                    ) {
                        Image(each.thumb.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            }
            // With one photo there is nothing to copy the look to, so the button waits for a second.
            Box(
                Modifier.padding(end = 12.dp).clip(CircleShape).background(if (multi) Cam.Yellow else Color(0xFF2E2E2E))
                    .clickable(enabled = multi, role = Role.Button, onClickLabel = "Use this look for every photo") { model.batchApplyAll() }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) { Label("Apply all", size = 15, bold = true, color = if (multi) Color.Black else Cam.Dim, maxLines = 1) }
        }
        Column(
            Modifier.fillMaxWidth().heightIn(max = 380.dp).background(Cam.Sheet, RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                .verticalScroll(rememberScrollState()).padding(top = 14.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            LazyRow(Modifier.fillMaxWidth(), state = carousel, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(order, key = { it.id }) { camera ->
                    FilterCard(camera, camera.id == item.camera, Modifier.width(92.dp)) { model.batchPick(camera.id) }
                }
            }
            Label("Effects", size = 16, color = Cam.Dim, modifier = Modifier.padding(horizontal = 18.dp))
            val camera = Cameras.of(item.camera)
            val setup = item.setup
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 14.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                EffectTile(R.drawable.ic_t_reset, "Reset", false) { panel = ""; model.batchReset() }
                if (multi) EffectTile(R.drawable.ic_t_trash, "Remove", false) { panel = ""; model.batchRemove(index) }
                EffectTile(R.drawable.ic_t_strength, "Strength", panel == "strength" || item.strength < 1f) { panel = if (panel == "strength") "" else "strength" }
                EffectTile(R.drawable.ic_t_bulb, "Light", panel == "light" || setup.light != LightKind.OFF) { panel = if (panel == "light") "" else "light" }
                EffectTile(R.drawable.ic_t_frames, "Border", panel == "border" || setup.border != BorderStyle.NONE) { panel = if (panel == "border") "" else "border" }
                EffectTile(R.drawable.ic_t_history, "Date", panel == "date" || setup.stamp) { panel = if (panel == "date") "" else "date" }
                if (camera.fisheye) EffectTile(R.drawable.ic_t_zoom, "Fisheye", setup.fisheye) { model.batchSetup { it.copy(fisheye = !it.fisheye) } }
            }
            if (panel.isNotEmpty()) EffectDetail(
                panel, camera, setup, item.strength,
                { change -> model.batchSetup(change) }, { v -> model.batchStrength(v) },
            )
        }
    }
    if (leaving) AppDialog("Leave without saving?", { leaving = false }) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label("The ${items.size} ${if (item.video) "videos" else "photos"} and the cameras you chose are dropped. Your original files are not touched.", size = 14)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.mediastudio.app.ui.AppButton("Keep editing", { leaving = false })
                com.mediastudio.app.ui.AppButton("Leave", { leaving = false; model.batchClose() }, primary = true)
            }
        }
    }
}
