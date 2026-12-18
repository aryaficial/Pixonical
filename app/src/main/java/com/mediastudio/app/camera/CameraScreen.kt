package com.mediastudio.app.camera

import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.Surface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.camera.core.ImageCapture
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.R
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.studio.RoundButton
import com.mediastudio.app.studio.rememberMultiPicker
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.AppDialog
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.CompareTag
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.SplitCompare
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.ToolColors
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.toast
import com.mediastudio.image.camera.CameraMath
import com.mediastudio.image.camera.CameraShape
import com.mediastudio.image.camera.Body
import com.mediastudio.image.camera.BorderStyle
import com.mediastudio.image.camera.Cameras
import com.mediastudio.image.camera.DigicamCamera
import com.mediastudio.image.camera.Stamp
import com.mediastudio.image.camera.StampFormat
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val IMAGE_TYPES = listOf("image/*")
/**
 * Opens the phone's pictures for the Digicam: several photos, or several videos, never both together.
 * With nothing open it asks which; with a batch open it adds more of the same kind.
 */
@Composable
internal fun rememberImporter(model: CameraModel): () -> Unit {
    var asking by remember { mutableStateOf(false) }
    var video by remember { mutableStateOf(false) }
    val pick = rememberMultiPicker { model.importMany(it, video) }
    if (asking) ImportChooser(
        onPhotos = { asking = false; video = false; pick(listOf("image/*")) },
        onVideos = { asking = false; video = true; pick(listOf("video/*")) },
        onDismiss = { asking = false },
    )
    return {
        val open = model.batch
        if (open == null) asking = true
        else {
            video = open.first().video
            pick(listOf(if (video) "video/*" else "image/*"))
        }
    }
}

/** The retro digicam: live looks, capture, review and saving. */
@Composable
fun CameraScreen(onClose: () -> Unit, onEdit: (Uri) -> Unit) {
    val model: CameraModel = viewModel()
    val view = LocalView.current
    // A camera looks and reads best on black, whichever theme the app uses.
    DisposableEffect(Unit) {
        Ui.forceDark = true
        view.keepScreenOn = true
        onDispose {
            Ui.forceDark = false
            view.keepScreenOn = false
        }
    }
    var settings by rememberSaveable { mutableStateOf(false) }
    val shot = model.shot
    val pickMore = rememberImporter(model)
    // A finished batch opens the Digicam gallery, which lists the new pictures.
    var seen by rememberSaveable { mutableIntStateOf(model.galleryRequest) }
    var openGallery by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(model.galleryRequest) {
        if (model.galleryRequest != seen) {
            seen = model.galleryRequest
            openGallery = true
        }
    }
    when {
        model.batch != null -> {
            BatchScreen(model) { pickMore() }
            model.message?.let { text ->
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) { Message(text) { model.message = null } }
            }
        }
        shot == null -> LiveCamera(model, onClose, onEdit, openGallery, { openGallery = false }) { settings = true }
        else -> Review(model, shot, onEdit) { settings = true }
    }
    if (settings) CameraSettings(model) { settings = false }
    model.importing?.let { ImportOverlay(it) { model.cancelImport() } }
}

private fun granted(context: Context, permission: String) =
    ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED


@Composable
private fun LiveCamera(
    model: CameraModel, onClose: () -> Unit, onEdit: (Uri) -> Unit, startGallery: Boolean, galleryShown: () -> Unit, onSettings: () -> Unit,
) {
    var gallery by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(startGallery) {
        if (startGallery) {
            gallery = true
            galleryShown()
        }
    }
    var all by rememberSaveable { mutableStateOf(false) }
    // Registered first, so the sheet, the gallery and the filter list take Back before it.
    BackHandler { onClose() }
    val context = LocalContext.current
    // Before Android 10 the phone's gallery can only be written with a permission.
    val storage = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) model.shutter() else model.message = "Saving to the phone's gallery needs the storage permission. You can also save inside the app, in the camera settings."
    }
    val microphone = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        model.toggleRecording(ok)
    }
    fun shoot() {
        if (model.options.video) {
            // Sound is recorded only when the microphone is allowed; the clip is made either way.
            if (model.recording || granted(context, Manifest.permission.RECORD_AUDIO)) {
                model.toggleRecording(granted(context, Manifest.permission.RECORD_AUDIO))
            } else microphone.launch(Manifest.permission.RECORD_AUDIO)
            return
        }
        if (model.countdown == 0 && model.options.saveTo == SaveTarget.DEVICE && Gallery.needsPermission &&
            !granted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        ) storage.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE) else model.shutter()
    }
    val controller = model.controller
    var allowed by remember { mutableStateOf(granted(context, Manifest.permission.CAMERA)) }
    var asked by rememberSaveable { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed = it }
    val pick = rememberImporter(model)

    // The permission is asked for when the camera is first opened, not at app start.
    LaunchedEffect(Unit) {
        if (!allowed && !asked) {
            asked = true
            request.launch(Manifest.permission.CAMERA)
        }
    }
    // It may have been granted in the system settings meanwhile.
    LifecycleResumeEffect(Unit) {
        allowed = granted(context, Manifest.permission.CAMERA)
        onPauseOrDispose {}
    }
    if (allowed) BoundCamera(model, attempt)
    BackHandler(enabled = model.countdown > 0) { model.shutter() }

    var sheetOpen by rememberSaveable { mutableStateOf(false) }
    val ready = allowed && controller.abilities != null && model.busy == null
    BackHandler(enabled = sheetOpen) { sheetOpen = false }

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val wide = maxWidth > maxHeight
        val screenHeight = maxHeight
        val frame: @Composable (Modifier) -> Unit = { modifier ->
            Column(
                modifier.clip(RoundedCornerShape(30.dp)).background(Cam.Frame).border(1.dp, Cam.Edge, RoundedCornerShape(30.dp)),
            ) {
                ToolsRow(model, onClose, onSettings)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        !allowed -> PermissionPanel(
                            onAllow = { request.launch(Manifest.permission.CAMERA) },
                            onImport = { pick() },
                        )
                        controller.error != null -> Column(
                            Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Label(controller.error!!, size = 14)
                            AppButton("Try again", { attempt++ }, primary = true)
                            AppButton("Choose a photo instead", { pick() }, icon = R.drawable.ic_t_gallery)
                        }
                        else -> Viewfinder(model)
                    }
                    model.busy?.let { Busy(it) }
                    model.message?.let { Message(it) { model.message = null } }
                }
                AdjustBar(model)
            }
        }
        val lower: @Composable () -> Unit = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeSelector(model)
                CameraControls(
                    model, ready, ::shoot, { gallery = true }, { pick() }, { sheetOpen = true },
                )
            }
        }
        if (wide) {
            Row(Modifier.fillMaxSize().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    frame(Modifier.fillMaxSize())
                    ShutterBlink(model.exposures, Modifier.matchParentSize())
                }
                Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) { lower() }
            }
        } else {
            Column(Modifier.fillMaxSize().padding(top = 8.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    frame(Modifier.fillMaxSize().padding(horizontal = 8.dp))
                    ShutterBlink(model.exposures, Modifier.matchParentSize().padding(horizontal = 8.dp))
                }
                lower()
            }
        }
        if (sheetOpen) Box(Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().clickable(onClickLabel = "Close filters") { sheetOpen = false })
            FilterSheet(model, { all = true }, { sheetOpen = false }, Modifier.align(Alignment.BottomCenter).heightIn(max = screenHeight * 0.62f))
        }
        if (all) AllFilters(model) { all = false }
        if (gallery) DigicamGallery({ gallery = false; model.refreshLastPhoto() }, { gallery = false; onEdit(it) }, { pick() })
    }
}

@Composable
private fun BoundCamera(model: CameraModel, attempt: Int) {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val view = LocalView.current
    val controller = model.controller
    val configuration = LocalConfiguration.current
    val rotation = remember(configuration) { view.display?.rotation ?: Surface.ROTATION_0 }
    val front = model.options.front
    val video = model.options.video
    val size = model.options.size
    DisposableEffect(owner, front, rotation, attempt, video, size) {
        controller.requestSample()
        controller.bind(owner, front, model.options.flash, rotation, model.options.video, model.captureSize())
        onDispose { controller.unbind() }
    }
    LaunchedEffect(controller.abilities?.front) { model.cameraReady() }
    DisposableEffect(context) {
        val listener = object : OrientationEventListener(context) {
            override fun onOrientationChanged(orientation: Int) {
                if (orientation == ORIENTATION_UNKNOWN) return
                controller.setCaptureRotation(
                    when (orientation) {
                        in 45..134 -> Surface.ROTATION_270
                        in 135..224 -> Surface.ROTATION_180
                        in 225..314 -> Surface.ROTATION_90
                        else -> Surface.ROTATION_0
                    }
                )
            }
        }
        listener.enable()
        onDispose { listener.disable() }
    }
}


@Composable
private fun Viewfinder(model: CameraModel) {
    val controller = model.controller
    val frame = controller.frame
    val aspect = controller.aspect
    if (aspect <= 0f) {
        Label("Starting the camera…", color = Ui.Muted, size = 13)
        return
    }
    // Touching the picture shows a ring with an exposure slider beside it, which fades after a few seconds.
    var ring by remember { mutableStateOf<Offset?>(null) }
    var ringKeep by remember { mutableStateOf(0) }
    var ringFade by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(ringKeep, ring != null) {
        ringFade = false
        if (ring != null) {
            kotlinx.coroutines.delay(2800)
            ringFade = true
            kotlinx.coroutines.delay(450)
            ring = null
            ringFade = false
        }
    }
    Box(
        Modifier.aspectRatio(aspect)
            .pointerInput(Unit) {
                detectTransformGestures { _, _, change, _ ->
                    if (change != 1f) controller.zoomTo(controller.zoom * change)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { ring = it; ringKeep++ },
                    // A second double tap, while the control is showing, puts the brightness back to normal.
                    onDoubleTap = {
                        if (ring != null && controller.exposure != 0) controller.exposeAt(0)
                        ring = it
                        ringKeep++
                    },
                )
            }
    ) {
        if (controller.onScreen) {
            // The graphics processor draws the finished frames straight onto this surface.
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { context ->
                    android.view.TextureView(context).apply {
                        surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                            private var surface: android.view.Surface? = null
                            override fun onSurfaceTextureAvailable(texture: android.graphics.SurfaceTexture, width: Int, height: Int) {
                                surface = android.view.Surface(texture)
                                controller.showOn(surface)
                            }

                            override fun onSurfaceTextureSizeChanged(texture: android.graphics.SurfaceTexture, width: Int, height: Int) = Unit

                            override fun onSurfaceTextureDestroyed(texture: android.graphics.SurfaceTexture): Boolean {
                                controller.showOn(null)
                                val gone = surface
                                surface = null
                                // Released a moment later, once the camera thread has let go of it.
                                postDelayed({ gone?.release(); texture.release() }, 300)
                                return false
                            }

                            override fun onSurfaceTextureUpdated(texture: android.graphics.SurfaceTexture) = Unit
                        }
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else if (frame != null) {
            Image(
                frame.asImageBitmap(), "Camera preview", Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds,
            )
        }
        if (model.options.grid) Canvas(Modifier.fillMaxSize()) {
            val line = Color.White.copy(alpha = 0.45f)
            for (i in 1..2) {
                val x = size.width * i / 3
                val y = size.height * i / 3
                drawLine(line, Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                drawLine(line, Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
            }
        }
        if (model.countdown > 0) {
            Label("${model.countdown}", Modifier.align(Alignment.Center), size = 96, bold = true, color = Color.White)
        }
        if (model.recording) Row(
            Modifier.align(Alignment.TopCenter).padding(10.dp).clip(Ui.Pill).background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(Modifier.size(10.dp).background(Ui.Red, CircleShape))
            Label(String.format(Locale.US, "%d:%02d", model.recordSeconds / 60, model.recordSeconds % 60), size = 13, bold = true, color = Color.White)
        }
        val abilities = controller.abilities
        val steps = if (abilities == null) emptyList()
        else CameraMath.zoomSteps(abilities.minZoom, abilities.maxZoom)
        if (steps.isNotEmpty() && abilities != null) ZoomSlider(
            controller.zoom, abilities.minZoom, abilities.maxZoom, steps,
            { controller.zoomTo(it) }, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp),
        )
        val spot = ring
        if (spot != null) ExposureRing(spot, controller, ringFade) { ringKeep++ }
    }
}

/**
 * Where the picture was touched: a focus ring that settles in with a small bounce, and beside it a sun on a thin
 * line that slides to change the brightness, with the value next to it. Dragging anywhere on the strip works.
 */
@Composable
private fun ExposureRing(spot: Offset, controller: CameraController, fading: Boolean, kept: () -> Unit) {
    val density = androidx.compose.ui.platform.LocalDensity.current
    val d = density.density
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val range = controller.abilities?.exposure
    val step = controller.abilities?.exposureStep ?: 0f
    val usable = range != null && range.last > range.first && controller.iso == null
    val yellow = Color(0xFFFFD60A)
    val trackH = 170f
    val grow = remember(spot) { androidx.compose.animation.core.Animatable(1.35f) }
    androidx.compose.runtime.LaunchedEffect(spot) {
        grow.animateTo(
            1f,
            androidx.compose.animation.core.spring(
                dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy,
                stiffness = androidx.compose.animation.core.Spring.StiffnessMedium,
            ),
        )
    }
    val alpha by androidx.compose.animation.core.animateFloatAsState(
        if (fading) 0f else 1f, androidx.compose.animation.core.tween(if (fading) 420 else 120), label = "exposure ring",
    )
    val shade = Color.Black.copy(alpha = 0.35f)
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG) }
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
        Canvas(Modifier.fillMaxSize()) {
            val r = 32.dp.toPx() * grow.value
            // A soft dark edge under the yellow keeps it readable on bright pictures.
            drawCircle(shade, r, spot, style = androidx.compose.ui.graphics.drawscope.Stroke(3.6f.dp.toPx()))
            drawCircle(yellow, r, spot, style = androidx.compose.ui.graphics.drawscope.Stroke(1.6f.dp.toPx()))
            for (k in 0 until 4) {
                val a = k * Math.PI / 2
                val c = Math.cos(a).toFloat()
                val sn = Math.sin(a).toFloat()
                drawLine(
                    yellow, Offset(spot.x + (r - 7.dp.toPx()) * c, spot.y + (r - 7.dp.toPx()) * sn),
                    Offset(spot.x + r * c, spot.y + r * sn), 1.6f.dp.toPx(),
                )
            }
        }
        if (usable && range != null) {
            val wide = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp
            val xDp = if (spot.x / d > wide - 120f) spot.x / d - 86f else spot.x / d + 44f
            val yDp = spot.y / d - trackH / 2f
            Box(
                Modifier.offset(x = xDp.dp, y = yDp.dp).size(42.dp, trackH.dp)
                    .pointerInput(range) {
                        var carry = 0f
                        detectVerticalDragGestures(onDragStart = { kept() }) { change: androidx.compose.ui.input.pointer.PointerInputChange, dy: Float ->
                            change.consume()
                            kept()
                            // The whole strip is the whole range of the camera.
                            carry += -dy / (trackH * d) * (range.last - range.first).toFloat()
                            val whole = carry.toInt()
                            if (whole != 0) {
                                carry -= whole
                                val before = controller.exposure
                                controller.exposeAt(before + whole)
                                if (controller.exposure != before) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
                            }
                        }
                    },
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val cx = 12.dp.toPx()
                    val fraction = (controller.exposure - range.first).toFloat() / (range.last - range.first)
                    val y = size.height * (1f - fraction)
                    val gap = 17.dp.toPx()
                    for ((from, to) in listOf(0f to (y - gap), (y + gap) to size.height)) {
                        if (to > from) {
                            drawLine(shade, Offset(cx, from), Offset(cx, to), 3.6f.dp.toPx())
                            drawLine(yellow, Offset(cx, from), Offset(cx, to), 1.6f.dp.toPx())
                        }
                    }
                    // The sun.
                    drawCircle(shade, 6.8f.dp.toPx(), Offset(cx, y))
                    drawCircle(yellow, 5.4f.dp.toPx(), Offset(cx, y))
                    for (k in 0 until 8) {
                        val a = k * Math.PI / 4
                        val c = Math.cos(a).toFloat()
                        val sn = Math.sin(a).toFloat()
                        drawLine(yellow, Offset(cx + 9.dp.toPx() * c, y + 9.dp.toPx() * sn), Offset(cx + 13.dp.toPx() * c, y + 13.dp.toPx() * sn), 1.8f.dp.toPx())
                    }
                    // The value, next to the sun.
                    val ev = controller.exposure * step
                    val text = if (controller.exposure == 0) "0" else String.format(Locale.US, "%+.1f", ev)
                    paint.textSize = 12.dp.toPx()
                    paint.isFakeBoldText = true
                    paint.setShadowLayer(3.dp.toPx(), 0f, 0f, android.graphics.Color.BLACK)
                    paint.color = android.graphics.Color.rgb(255, 214, 10)
                    drawContext.canvas.nativeCanvas.drawText(text, cx + 20.dp.toPx(), y + 4.dp.toPx(), paint)
                }
            }
        }
    }
}

/**
 * Zoom as a slider on a glass-like pill. The camera's own steps are written along it, the nearest lit; the thumb is
 * a plain dot, and while it is held a bubble above shows the exact zoom. Dragging moves smoothly on a scale of equal
 * ratios; touching a number glides to it.
 */
@Composable
private fun ZoomSlider(zoom: Float, min: Float, max: Float, steps: List<Float>, onZoom: (Float) -> Unit, modifier: Modifier = Modifier) {
    val paint = remember { android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { textAlign = android.graphics.Paint.Align.CENTER } }
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val span = kotlin.math.ln(max / min).coerceAtLeast(0.001f)
    val yellow = Color(0xFFFFD60A)
    fun fraction(z: Float) = (kotlin.math.ln(z.coerceIn(min, max) / min) / span).coerceIn(0f, 1f)
    var held by remember { mutableStateOf(false) }
    var glide by remember { mutableStateOf<Float?>(null) }
    androidx.compose.runtime.LaunchedEffect(glide) {
        val goal = glide ?: return@LaunchedEffect
        val from = fraction(zoom)
        val to = fraction(goal)
        androidx.compose.animation.core.animate(from, to, animationSpec = androidx.compose.animation.core.tween(260)) { v, _ ->
            onZoom(min * kotlin.math.exp(span * v))
        }
        onZoom(goal)
        glide = null
    }
    val lit = steps.minByOrNull { abs(fraction(it) - fraction(zoom)) }
    var last by remember { mutableStateOf(lit) }
    if (lit != last) {
        last = lit
        if (held) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
    }
    Box(
        modifier.fillMaxWidth(0.8f).height(52.dp)
            .pointerInput(min, max) {
                val pad = 24.dp.toPx()
                detectTapGestures { p: Offset ->
                    val z = min * kotlin.math.exp(span * ((p.x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f))
                    val near = steps.minByOrNull { abs(fraction(it) - fraction(z)) }
                    glide = if (near != null && abs(fraction(near) - fraction(z)) < 0.07f) near else z
                }
            }
            .pointerInput(min, max) {
                val pad = 24.dp.toPx()
                detectHorizontalDragGestures(onDragStart = { held = true; glide = null }, onDragEnd = { held = false }, onDragCancel = { held = false }) {
                    change: androidx.compose.ui.input.pointer.PointerInputChange, _: Float ->
                    change.consume()
                    onZoom(min * kotlin.math.exp(span * ((change.position.x - pad) / (size.width - 2 * pad)).coerceIn(0f, 1f)))
                }
            }
            .semantics { contentDescription = "Zoom ${zoomText(zoom)}" },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val pad = 24.dp.toPx()
            val w = size.width - 2 * pad
            val pillTop = size.height - 36.dp.toPx()
            val mid = pillTop + 18.dp.toPx()
            drawRoundRect(
                Color.Black.copy(alpha = 0.42f), Offset(0f, pillTop), Size(size.width, 36.dp.toPx()),
                androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()),
            )
            drawRoundRect(
                Color.White.copy(alpha = 0.14f), Offset(0f, pillTop), Size(size.width, 36.dp.toPx()),
                androidx.compose.ui.geometry.CornerRadius(18.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()),
            )
            // Track and the part already travelled.
            val base = mid + 8.dp.toPx()
            drawLine(Color.White.copy(alpha = 0.22f), Offset(pad, base), Offset(pad + w, base), 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            drawLine(Color.White.copy(alpha = 0.85f), Offset(pad, base), Offset(pad + w * fraction(zoom), base), 2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round)
            // The steps, written along the top.
            paint.isFakeBoldText = false
            paint.clearShadowLayer()
            steps.forEach { step ->
                val x = pad + w * fraction(step)
                val on = step == lit
                paint.textSize = 11.dp.toPx()
                paint.isFakeBoldText = on
                paint.color = if (on) android.graphics.Color.rgb(255, 214, 10) else android.graphics.Color.argb(190, 255, 255, 255)
                drawContext.canvas.nativeCanvas.drawText(zoomText(step), x, mid - 3.dp.toPx(), paint)
                drawLine(Color.White.copy(alpha = 0.5f), Offset(x, base - 3.dp.toPx()), Offset(x, base + 3.dp.toPx()), 1.dp.toPx())
            }
            val tx = pad + w * fraction(zoom)
            drawCircle(Color.Black.copy(alpha = 0.3f), 8.dp.toPx(), Offset(tx, base))
            drawCircle(Color.White, 6.dp.toPx(), Offset(tx, base))
            if (held) {
                val label = zoomText(zoom)
                paint.textSize = 14.dp.toPx()
                paint.isFakeBoldText = true
                val bw = paint.measureText(label) + 20.dp.toPx()
                val left = (tx - bw / 2).coerceIn(0f, size.width - bw)
                drawRoundRect(Color.Black.copy(alpha = 0.7f), Offset(left, 0f), Size(bw, 26.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(13.dp.toPx()))
                paint.color = android.graphics.Color.rgb(255, 214, 10)
                drawContext.canvas.nativeCanvas.drawText(label, left + bw / 2, 18.dp.toPx(), paint)
            }
        }
    }
}

private fun zoomText(value: Float): String =
    if (abs(value - value.roundToInt()) < 0.05f) "${value.roundToInt()}×"
    else String.format(Locale.US, "%.1f×", value)

/** Reports true while a finger rests on it. */

@Composable
private fun PermissionPanel(onAllow: () -> Unit, onImport: () -> Unit) {
    val context = LocalContext.current
    Column(
        Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(R.drawable.ic_t_camera, null, size = 40, color = Ui.Accent)
        Label("Camera access is needed", size = 17, bold = true)
        Hint("Photos are processed on this phone only. Nothing is uploaded.")
        AppButton("Allow camera", onAllow, primary = true)
        AppButton("Open app settings", {
            context.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", context.packageName, null),
                )
            )
        })
        AppButton("Choose a photo instead", onImport, icon = R.drawable.ic_t_gallery)
    }
}


/** The icon of a camera body, drawn in one colour. */
fun bodyIcon(body: Body): Int = when (body) {
    Body.RANGEFINDER -> R.drawable.ic_cam_rangefinder
    Body.HANDYCAM -> R.drawable.ic_cam_handycam
    Body.DV -> R.drawable.ic_cam_dv
    Body.CANDYBAR -> R.drawable.ic_cam_candybar
    Body.SLAB -> R.drawable.ic_cam_slab
    Body.FLIP -> R.drawable.ic_cam_flip
    Body.FILM_COMPACT -> R.drawable.ic_cam_film_compact
    Body.COMPACT -> R.drawable.ic_cam_compact
    Body.DISPOSABLE -> R.drawable.ic_cam_disposable
    Body.PREMIUM -> R.drawable.ic_cam_premium
    Body.INSTANT -> R.drawable.ic_cam_instant
    Body.SUPER8 -> R.drawable.ic_cam_super8
    Body.WEBCAM -> R.drawable.ic_cam_webcam
    Body.SLR -> R.drawable.ic_cam_slr
    Body.QWERTY -> R.drawable.ic_cam_candybar
    Body.VIEWER -> R.drawable.ic_cam_super8
}

@Composable
private fun Message(text: String, onDismiss: () -> Unit) {
    Column(
        Modifier.padding(20.dp).clip(Ui.Corner).background(Ui.Surface).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Label(text, color = Ui.Red, size = 13)
        AppButton("Dismiss", onDismiss)
    }
}


@Composable
private fun Review(model: CameraModel, shot: Shot, onEdit: (Uri) -> Unit, onSettings: () -> Unit) {
    val context = LocalContext.current
    var discard by remember { mutableStateOf(false) }
    var all by rememberSaveable { mutableStateOf(false) }
    val saved = model.saved
    val developed = model.developed
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) model.save() else model.message = "Saving to the gallery needs the storage permission."
    }
    fun save() {
        if (model.options.saveTo == SaveTarget.DEVICE && Gallery.needsPermission && !granted(context, Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
            permission.launch(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        } else {
            model.save()
        }
    }
    fun leave() {
        if (saved == null) discard = true else model.retake()
    }
    BackHandler { leave() }

    BoxWithConstraints(Modifier.fillMaxSize().background(Ui.Stage)) {
        val wide = maxWidth > maxHeight
        val picture: @Composable (Modifier) -> Unit = { modifier ->
            Box(modifier.padding(8.dp), contentAlignment = Alignment.Center) {
                if (developed != null) Image(developed.asImageBitmap(), "Developed photo", Modifier.fillMaxSize())
                else Busy("Opening photo")
                model.busy?.let { Busy(it) }
                model.message?.let { Message(it) { model.message = null } }
            }
        }
        val bar: @Composable () -> Unit = {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RoundButton(R.drawable.ic_t_back, "Back to the camera", { leave() })
                Label(
                    if (saved != null) "Saved" else "Your photo",
                    Modifier.weight(1f), size = 14, bold = true, color = if (saved != null) Ui.Green else Ui.Text,
                    maxLines = 1,
                )
                RoundButton(R.drawable.ic_t_settings, "Settings", onSettings)
            }
        }
        val actions: @Composable () -> Unit = {
            Row(
                Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
            ) {
                AppButton("Retake", { leave() }, icon = R.drawable.ic_t_retake, enabled = model.busy == null)
                if (saved == null) {
                    AppButton(
                        "Save", { save() }, icon = R.drawable.ic_t_save, primary = true,
                        enabled = developed != null && model.busy == null,
                    )
                } else if (saved != Uri.EMPTY) {
                    AppButton("Share", { share(context, saved) }, icon = R.drawable.ic_t_share)
                    AppButton("Edit", { onEdit(saved) }, icon = R.drawable.ic_t_adjust, primary = true)
                }
            }
        }
        val sheet: @Composable () -> Unit = { FilterSheet(model, { all = true }, null, Modifier.heightIn(max = 340.dp)) }
        if (wide) {
            Row(Modifier.fillMaxSize()) {
                picture(Modifier.weight(1f).fillMaxHeight())
                Column(Modifier.width(320.dp).fillMaxHeight().verticalScroll(rememberScrollState())) {
                    bar()
                    sheet()
                    actions()
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                bar()
                picture(Modifier.weight(1f).fillMaxWidth())
                sheet()
                actions()
            }
        }
        if (all) AllFilters(model) { all = false }
    }
    if (discard) ConfirmDialog(
        "Discard this photo?", "It has not been saved.", "Discard",
        {
            discard = false
            model.retake()
        },
        { discard = false },
    )
}

private fun share(context: Context, uri: Uri) {
    // Other apps may not be handed a file path; the app's own files go through its file provider.
    val shared = if (uri.scheme != "file") uri else androidx.core.content.FileProvider.getUriForFile(
        context, "${context.packageName}.files", java.io.File(uri.path.orEmpty()),
    )
    val intent = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, shared)
        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(Intent.createChooser(intent, "Share"))
    } catch (_: android.content.ActivityNotFoundException) {
        toast(context, "No installed app can share this photo.")
    }
}

@Composable
private fun CameraSettings(model: CameraModel, onClose: () -> Unit) {
    val options = model.options
    val controller = model.controller
    val abilities = controller.abilities
    AppDialog("Camera settings", onClose) {
        ToggleRow("Gridlines", options.grid, { on -> model.change { it.copy(grid = on) } })
        ToggleRow(
            "Auto save to phone gallery", options.saveTo == SaveTarget.DEVICE,
            { on -> model.change { it.copy(saveTo = if (on) SaveTarget.DEVICE else SaveTarget.APP) } },
        )
        Hint(
            if (options.saveTo == SaveTarget.DEVICE) "Every photo and video is also copied to Pictures/${Gallery.FOLDER} in the phone's gallery."
            else "Pictures stay private inside the app's Digicam gallery until you save them to the phone.",
        )
        ToggleRow(
            "Save original image", options.keepOriginal,
            { on -> model.change { it.copy(keepOriginal = on) } },
        )
        ToggleRow("Mirror front camera", options.mirrorSelfie, { on -> model.change { it.copy(mirrorSelfie = on) } })
        ToggleRow("Camera shutter sound", options.shutterSound, { on -> model.change { it.copy(shutterSound = on) } })
        val exposure = abilities?.exposure
        if (exposure != null && exposure.last > exposure.first) {
            val stops = controller.exposure * abilities.exposureStep
            SliderRow(
                "Exposure", controller.exposure.toFloat(), { controller.exposeAt(it.roundToInt()) },
                range = exposure.first.toFloat()..exposure.last.toFloat(),
                text = String.format(Locale.US, "%+.1f EV", stops),
            )
        }
        // The sizes depend on the camera, so they are offered while it is running.
        if (abilities != null && abilities.sensorPixels > 0) {
            val sizes = CameraMath.outputSizes(
                minOf(abilities.sensorPixels, CameraMath.memoryPixels(Runtime.getRuntime().maxMemory())),
            )
            Choice(
                "Photo size", sizes, sizes.firstOrNull { it.id == options.size } ?: sizes[0],
                { size -> model.change { it.copy(size = size.id) } }, { it.label },
            )
        }
        Hint("No watermark or location data is added.")
        AppButton("Done", onClose, primary = true)
    }
}
