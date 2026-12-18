package com.mediastudio.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mediastudio.core.Format
import com.mediastudio.image.ImageCodec
import com.mediastudio.pdf.PdfDocumentReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.roundToInt

/** Grey squares that make transparent pixels visible. */
fun DrawScope.checkerboard() {
    val cell = 10.dp.toPx()
    drawRect(Color.White)
    var y = 0f
    var row = 0
    while (y < size.height) {
        var x = if (row % 2 == 0) 0f else cell
        while (x < size.width) {
            drawRect(
                Color(0xFFCBCFD6), Offset(x, y),
                Size(minOf(cell, size.width - x), minOf(cell, size.height - y)),
            )
            x += cell * 2
        }
        y += cell
        row++
    }
}

/** A screen-sized copy of an image, or null while loading or when it cannot be read. */
@Composable
fun rememberPreview(uri: Uri, maxPixels: Int = 1_500_000): Bitmap? {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, uri) {
        value = null
        value = loadPreview(context, uri, maxPixels)
    }
    return bitmap
}

suspend fun loadPreview(context: Context, uri: Uri, maxPixels: Int = 1_500_000): Bitmap? = try {
    ImageCodec.decode(context, uri, maxPixels).bitmap
} catch (e: CancellationException) {
    throw e
} catch (_: Throwable) {
    null
}

@Composable
fun Picture(bitmap: Bitmap, modifier: Modifier = Modifier, maxHeight: Int = 300, description: String = "Preview") {
    Box(modifier.fillMaxWidth().background(Ui.Stage), contentAlignment = Alignment.Center) {
        Box {
            if (bitmap.hasAlpha()) Canvas(Modifier.matchParentSize()) { checkerboard() }
            Image(
                bitmap.asImageBitmap(), description,
                Modifier.heightIn(max = maxHeight.dp), contentScale = ContentScale.Fit,
            )
        }
    }
}

/**
 * A box with exactly the aspect ratio of a [width] × [height] picture, so that touch positions
 * inside it map directly to picture coordinates.
 */
@Composable
fun FittedBox(width: Int, height: Int, maxHeight: Int = 380, content: @Composable BoxScope.() -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().background(Ui.Stage), contentAlignment = Alignment.Center) {
        val ratio = width.coerceAtLeast(1).toFloat() / height.coerceAtLeast(1)
        var w = this.maxWidth
        var h = w / ratio
        if (h > maxHeight.dp) {
            h = maxHeight.dp
            w = h * ratio
        }
        Box(Modifier.size(w, h).clipToBounds(), content = content)
    }
}

/** Zoom and pan of an editor canvas. Screen position = content position × zoom + offset. */
class Viewport {
    var zoom by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set

    fun transform(centre: Offset, pan: Offset, change: Float, width: Float, height: Float) {
        val next = (zoom * change).coerceIn(1f, 8f)
        val moved = centre - (centre - offset) * (next / zoom) + pan
        zoom = next
        offset = Offset(
            moved.x.coerceIn(width * (1 - next), 0f),
            moved.y.coerceIn(height * (1 - next), 0f),
        )
    }

    fun toContent(screen: Offset) = (screen - offset) / zoom

    fun reset() {
        zoom = 1f
        offset = Offset.Zero
    }
}

/**
 * One finger drives the current tool; two fingers zoom and pan. All positions are reported in
 * unzoomed picture-box coordinates. Events are consumed so the page does not scroll meanwhile.
 */
suspend fun PointerInputScope.editorGestures(
    viewport: Viewport,
    onStart: (Offset) -> Unit,
    onDrag: (Offset) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit = onEnd,
    onTap: (Offset) -> Unit = {},
) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        var zooming = false
        var dragging = false
        while (true) {
            val event = awaitPointerEvent()
            val pressed = event.changes.count { it.pressed }
            if (pressed >= 2) {
                if (dragging) onCancel()
                dragging = false
                zooming = true
                viewport.transform(
                    event.calculateCentroid(useCurrent = false), event.calculatePan(), event.calculateZoom(),
                    size.width.toFloat(), size.height.toFloat(),
                )
            } else if (!zooming) {
                val change = event.changes.firstOrNull { it.id == down.id }
                if (change != null && change.pressed) {
                    if (!dragging && (change.position - down.position).getDistance() > viewConfiguration.touchSlop / 2) {
                        dragging = true
                        onStart(viewport.toContent(down.position))
                    }
                    if (dragging) onDrag(viewport.toContent(change.position))
                }
            }
            event.changes.forEach { it.consume() }
            if (pressed == 0) break
        }
        if (!zooming) {
            if (dragging) onEnd() else onTap(viewport.toContent(down.position))
        }
    }
}

/** Two pictures on top of each other with a divider that follows the finger. Pinch to zoom. */
@Composable
fun CompareImages(before: Bitmap, after: Bitmap) {
    val viewport = remember(before, after) { Viewport() }
    var split by remember(before, after) { mutableFloatStateOf(0.5f) }
    var boxWidth by remember { mutableFloatStateOf(1f) }
    Row(Modifier.fillMaxWidth()) {
        Label("◀ Original", Modifier.weight(1f), size = 12, bold = true)
        Label("Processed ▶", size = 12, bold = true)
    }
    FittedBox(after.width, after.height) {
        val first = remember(before) { before.asImageBitmap() }
        val second = remember(after) { after.asImageBitmap() }
        Canvas(
            Modifier.fillMaxSize().pointerInput(before, after) {
                boxWidth = size.width.toFloat()
                fun move(p: Offset) {
                    // The divider is tracked in screen coordinates.
                    split = ((p.x * viewport.zoom + viewport.offset.x) / boxWidth).coerceIn(0f, 1f)
                }
                editorGestures(viewport, onStart = ::move, onDrag = ::move, onEnd = {}, onTap = ::move)
            }
        ) {
            checkerboard()
            val offset = viewport.offset
            val zoom = viewport.zoom
            fun draw(image: androidx.compose.ui.graphics.ImageBitmap) {
                val fit = minOf(size.width / image.width, size.height / image.height)
                val w = image.width * fit * zoom
                val h = image.height * fit * zoom
                drawImage(
                    image,
                    dstOffset = IntOffset(
                        (offset.x + (size.width * zoom - w) / 2).roundToInt(),
                        (offset.y + (size.height * zoom - h) / 2).roundToInt(),
                    ),
                    dstSize = IntSize(w.roundToInt().coerceAtLeast(1), h.roundToInt().coerceAtLeast(1)),
                )
            }
            val divider = split * size.width
            clipRect(left = divider) { draw(second) }
            clipRect(right = divider) { draw(first) }
            drawRect(Color.White, Offset(divider - 1.5f, 0f), Size(3f, size.height))
            drawCircle(Color.White, 10.dp.toPx(), Offset(divider, size.height / 2))
            drawCircle(Ui.Accent, 7.dp.toPx(), Offset(divider, size.height / 2))
        }
    }
    Hint("Slide to compare. Pinch with two fingers to zoom in.")
}

/** The original left of a divider and the processed picture right of it. Fits the space it gets. */
@Composable
fun SplitCompare(original: ImageBitmap, processed: ImageBitmap, modifier: Modifier = Modifier) {
    var split by remember { mutableFloatStateOf(0.5f) }
    Box(modifier) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(processed.width, processed.height) {
                fun move(x: Float) {
                    val fit = minOf(size.width.toFloat() / processed.width, size.height.toFloat() / processed.height)
                    val width = processed.width * fit
                    split = ((x - (size.width - width) / 2) / width).coerceIn(0f, 1f)
                }
                awaitEachGesture {
                    move(awaitFirstDown().position.x)
                    do {
                        val event = awaitPointerEvent()
                        event.changes.forEach {
                            move(it.position.x)
                            it.consume()
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
        ) {
            val fit = minOf(size.width / processed.width, size.height / processed.height)
            val width = processed.width * fit
            val height = processed.height * fit
            val left = (size.width - width) / 2
            val top = (size.height - height) / 2
            // Each keeps its own shape, so a cropped result is not stretched over the original.
            fun draw(image: ImageBitmap) {
                val scale = minOf(size.width / image.width, size.height / image.height)
                val w = (image.width * scale).roundToInt().coerceAtLeast(1)
                val h = (image.height * scale).roundToInt().coerceAtLeast(1)
                drawImage(
                    image,
                    dstOffset = IntOffset(((size.width - w) / 2).roundToInt(), ((size.height - h) / 2).roundToInt()),
                    dstSize = IntSize(w, h),
                )
            }
            val divider = left + split * width
            clipRect(left = divider) { draw(processed) }
            clipRect(right = divider) { draw(original) }
            drawRect(Color.White, Offset(divider - 1.5f, top), Size(3f, height))
            drawCircle(Color.White, 11.dp.toPx(), Offset(divider, size.height / 2))
            drawCircle(Ui.AccentFill, 8.dp.toPx(), Offset(divider, size.height / 2))
        }
        CompareTag("Original", Modifier.align(Alignment.TopStart))
        CompareTag("Processed", Modifier.align(Alignment.TopEnd))
    }
}

@Composable
fun CompareTag(text: String, modifier: Modifier = Modifier) {
    Box(modifier.padding(8.dp).clip(Ui.Pill).background(Ui.Surface).padding(horizontal = 10.dp, vertical = 5.dp)) {
        Label(text, size = 11, bold = true)
    }
}

@Composable
fun AudioPlayer(uri: Uri, label: String = "Play") {
    val context = LocalContext.current
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }
    var position by remember(uri) { mutableFloatStateOf(0f) }
    var failed by remember(uri) { mutableStateOf(false) }

    DisposableEffect(uri) {
        val p = MediaPlayer()
        try {
            p.setDataSource(context, uri)
            p.setOnPreparedListener { player = p }
            p.setOnCompletionListener { playing = false }
            p.setOnErrorListener { _, _, _ -> failed = true; playing = false; true }
            p.prepareAsync()
        } catch (_: Exception) {
            failed = true
        }
        onDispose {
            player = null
            p.release()
        }
    }
    LaunchedEffect(playing, player) {
        while (playing) {
            position = player?.currentPosition?.toFloat() ?: 0f
            delay(200)
        }
    }
    val ready = player
    if (failed) {
        Label("This audio cannot be played here.", color = Ui.Red, size = 13)
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppButton(if (playing) "Pause" else label, {
            ready?.let {
                if (playing) it.pause() else it.start()
                playing = !playing
            }
        }, enabled = ready != null)
        Hint("${Format.duration(position.toLong())} / ${Format.duration(ready?.duration?.toLong() ?: 0)}")
    }
    SliderRow(
        "Position", position, { position = it; ready?.seekTo(it.toInt()) },
        range = 0f..(ready?.duration?.toFloat()?.coerceAtLeast(1f) ?: 1f), text = "", enabled = ready != null,
    )
}

/** Plays two recordings and keeps the position when switching between them. */
@Composable
fun CompareAudio(before: Uri, after: Uri, beforeName: String = "Before", afterName: String = "After") {
    val context = LocalContext.current
    val players = remember(before, after) { listOf(MediaPlayer(), MediaPlayer()) }
    var chosen by remember(before, after) { mutableStateOf(1) }
    var playing by remember(before, after) { mutableStateOf(false) }
    var prepared by remember(before, after) { mutableStateOf(0) }
    var failed by remember(before, after) { mutableStateOf(false) }

    DisposableEffect(before, after) {
        try {
            listOf(before, after).forEachIndexed { i, uri ->
                players[i].setDataSource(context, uri)
                players[i].setOnPreparedListener { prepared++ }
                players[i].setOnCompletionListener { playing = false }
                players[i].setOnErrorListener { _, _, _ -> failed = true; true }
                players[i].prepareAsync()
            }
        } catch (_: Exception) {
            failed = true
        }
        onDispose { players.forEach { it.release() } }
    }
    if (failed) {
        Label("These files cannot be played here.", color = Ui.Red, size = 13)
        return
    }
    val ready = prepared >= 2
    Buttons {
        AppButton(if (playing) "Pause" else "Play", {
            if (playing) players[chosen].pause() else players[chosen].start()
            playing = !playing
        }, enabled = ready, primary = true)
        listOf(beforeName, afterName).forEachIndexed { i, name ->
            AppButton(name, {
                if (i != chosen) {
                    val position = players[chosen].currentPosition
                    if (playing) players[chosen].pause()
                    chosen = i
                    players[i].seekTo(minOf(position, players[i].duration))
                    if (playing) players[i].start()
                }
            }, selected = chosen == i, enabled = ready)
        }
    }
}

/** A video with simple play and seek controls. */
@Composable
fun VideoPlayer(uri: Uri) = VideoGroup(listOf("" to uri))

/** One or two videos sharing the same play, pause and position controls. */
@Composable
fun VideoGroup(videos: List<Pair<String, Uri>>) {
    val key = videos.map { it.second }
    val views = remember(key) { arrayOfNulls<VideoView>(videos.size) }
    var playing by remember(key) { mutableStateOf(false) }
    var position by remember(key) { mutableFloatStateOf(0f) }
    var length by remember(key) { mutableFloatStateOf(0f) }
    var failed by remember(key) { mutableStateOf(false) }

    LaunchedEffect(key, playing) {
        while (playing) {
            delay(200)
            position = views[0]?.currentPosition?.toFloat() ?: 0f
            if (views.none { it?.isPlaying == true }) playing = false
        }
    }
    videos.forEachIndexed { index, (label, uri) ->
        if (label.isNotEmpty()) Label(label, size = 12, bold = true)
        Box(Modifier.fillMaxWidth().height(if (videos.size > 1) 190.dp else 240.dp).background(Ui.Stage), contentAlignment = Alignment.Center) {
            androidx.compose.runtime.key(key, index) {
                AndroidView(
                    factory = { context ->
                        VideoView(context).apply {
                            views[index] = this
                            setOnPreparedListener { player ->
                                length = maxOf(length, player.duration.toFloat())
                                // The comparison plays one soundtrack only.
                                if (index > 0) player.setVolume(0f, 0f)
                                seekTo(1)
                            }
                            setOnErrorListener { _, _, _ -> failed = true; true }
                            setVideoURI(uri)
                        }
                    },
                    onRelease = { it.stopPlayback() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
    if (failed) Label("This video cannot be played here. Use Open to view it.", color = Ui.Red, size = 13)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AppButton(if (playing) "Pause" else "Play", {
            views.forEach { view -> if (playing) view?.pause() else view?.start() }
            playing = !playing
        }, enabled = length > 0)
        Hint("${Format.duration(position.toLong())} / ${Format.duration(length.toLong())}")
    }
    SliderRow(
        "Position", position,
        { value ->
            position = value
            views.forEach { it?.seekTo(value.toInt()) }
        },
        range = 0f..length.coerceAtLeast(1f), text = "", enabled = length > 0,
    )
}

fun canCompare(originalMime: String, result: File): Boolean {
    val kind = Format.mimeForName(result.name).substringBefore('/')
    return kind == originalMime.substringBefore('/') && kind in listOf("image", "video", "audio")
}

/** Before/after view chosen by the type of the files. */
@Composable
fun CompareView(before: Uri, after: Uri, mime: String) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            mime.startsWith("image/") -> {
                val first = rememberPreview(before, 3_000_000)
                val second = rememberPreview(after, 3_000_000)
                if (first != null && second != null) CompareImages(first, second) else ProgressBar(null)
            }
            mime.startsWith("video/") -> VideoGroup(listOf("Before" to before, "After" to after))
            mime.startsWith("audio/") -> CompareAudio(before, after)
            else -> Hint("These files cannot be compared visually.")
        }
    }
}

/** First page of a PDF. */
@Composable
fun PdfPreview(uri: Uri) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, uri) {
        value = try {
            val dir = File(context.cacheDir, "work/preview-${System.nanoTime()}").apply { mkdirs() }
            val reader = PdfDocumentReader.open(context, uri, dir)
            try {
                reader.thumbnail(0, 700)
            } finally {
                reader.close()
                dir.deleteRecursively()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
    bitmap?.let { Picture(it) }
}

/** Preview of a finished output, chosen by its type. */
@Composable
fun ResultPreview(file: File) {
    val mime = Format.mimeForName(file.name)
    val uri = remember(file) { Uri.fromFile(file) }
    when {
        mime.startsWith("video/") -> VideoPlayer(uri)
        mime.startsWith("audio/") -> AudioPlayer(uri)
        mime.startsWith("image/") -> {
            val bitmap = rememberPreview(uri)
            bitmap?.let { Picture(it) }
            if (mime == "image/gif") Hint("Use Open to watch the animation.")
        }
        mime == "application/pdf" -> PdfPreview(uri)
    }
}

/** The first page of a PDF as a picture, or null while it is read or when it cannot be. */
@Composable
fun rememberPdfThumbnail(uri: Uri, width: Int = 900): Bitmap? {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, uri) {
        value = try {
            val dir = File(context.cacheDir, "work/preview-${System.nanoTime()}").apply { mkdirs() }
            val reader = PdfDocumentReader.open(context, uri, dir)
            try {
                reader.thumbnail(0, width)
            } finally {
                reader.close()
                dir.deleteRecursively()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
    return bitmap
}
