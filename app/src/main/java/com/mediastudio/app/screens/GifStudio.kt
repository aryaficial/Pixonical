package com.mediastudio.app.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Action
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.Editor
import com.mediastudio.app.ui.OptionChips
import com.mediastudio.app.ui.Panel
import com.mediastudio.app.ui.ToggleChip
import com.mediastudio.app.ui.Advanced
import com.mediastudio.app.R
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.IconButton
import com.mediastudio.app.ui.Card
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.Swatches
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.ToolModel
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.rememberPreview
import com.mediastudio.core.Format
import com.mediastudio.core.SourceFile
import com.mediastudio.video.Dither
import com.mediastudio.video.GifLabel
import com.mediastudio.video.GifRequest
import com.mediastudio.video.PhotoGifRequest
import com.mediastudio.video.makeGif
import com.mediastudio.video.makePhotoGif
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.min

private const val MAX_FRAMES = 900

/** GIF Maker: one video clip, or several pictures. */
@Composable
fun gifMaker(model: ToolModel, files: List<SourceFile>): Editor {
    val pictures = files.filter { it.mime.startsWith("image/") }
    if (pictures.isNotEmpty() && pictures.size != files.size) {
        return Editor(
            listOf(Panel(R.drawable.ic_t_gif, "GIF") { Label("Choose either one video or several pictures, not both.", color = Ui.Red, size = 13) }),
            action = null,
        )
    }
    return if (pictures.isNotEmpty()) pictureGif(model, files) else videoGif(model, files.first())
}

@Composable
private fun videoGif(model: ToolModel, file: SourceFile): Editor {
    val probe = probeVideo(model, file)
    var range by model.state<Pair<Float, Float>?>("range:${file.uri}") { null }
    var width by model.state("width") { 480 }
    var fps by model.state("fps") { 12 }
    var dither by model.state("dither") { Dither.STABLE }
    var loop by model.state("loop") { true }
    val info = probe.info
    if (info == null || info.seconds <= 0) {
        return Editor(
            listOf(Panel(R.drawable.ic_t_info, "Video") { if (probe.problem != null) Label(probe.problem, color = Ui.Red, size = 13) else ProgressBar(null) }),
            action = null,
        )
    }
    val length = info.seconds.toFloat()
    val (start, end) = range ?: (0f to min(length, 6f))
    val frames = ceil((end - start) * fps).toInt()
    val request = GifRequest(start, end, width, fps, dither, loop, emptyList())
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_trim, "Range") {
                VideoRange(model, file, start, end, length, { a, b -> range = a to b })
                Hint(describe(info, file.size))
            },
            Panel(R.drawable.ic_t_videoresize, "Size") {
                OptionChips(listOf(240, 360, 480, 640, 800), width, { width = it }, { "$it px" }, title = "Width")
                OptionChips(listOf(8, 12, 15, 20, 25), fps, { fps = it }, { "$it fps" }, title = "Frame rate")
                if (frames > MAX_FRAMES) Label("Too long: choose at most ${MAX_FRAMES / fps} seconds.", color = Ui.Red, size = 13)
                else Hint("$frames frames. Shorter, smaller and slower GIFs make much smaller files.")
            },
            Panel(R.drawable.ic_t_tools, "Options") {
                OptionChips(Dither.entries, dither, { dither = it }, { it.label }, title = "Colour smoothing")
                Row { ToggleChip(R.drawable.ic_t_keep, "Loop", loop, { loop = it }) }
            },
        ),
        action = Action("Make GIF", frames in 1..MAX_FRAMES) { chosen ->
            model.services.videoTools.makeGif(this, chosen.first(), request)
        },
    )
}

@Composable
private fun pictureGif(model: ToolModel, files: List<SourceFile>): Editor {
    var width by model.state("pwidth") { 480 }
    var seconds by model.state("seconds") { 1f }
    var dither by model.state("pdither") { Dither.STABLE }
    var loop by model.state("ploop") { true }
    var order by model.state("order:${files.joinToString { it.uri.toString() }}") { files.indices.toList() }
    if (files.size < 2) {
        return Editor(
            listOf(Panel(R.drawable.ic_t_gif, "Pictures") { Hint("Choose at least two pictures to make an animation. Use the plus at the top to add more.") }),
            action = null,
        )
    }
    val request = PhotoGifRequest(width, seconds, dither, loop, emptyList())
    val chosen = order.mapNotNull { files.getOrNull(it) }
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_reorder, "Order") {
                Hint("Pictures play from top to bottom.")
                order.forEachIndexed { position, index ->
                    val file = files.getOrNull(index) ?: return@forEachIndexed
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val thumb = rememberPreview(file.uri, 20_000)
                        if (thumb != null) Image(thumb.asImageBitmap(), null, Modifier.size(32.dp), contentScale = ContentScale.Crop)
                        Label("${position + 1}. ${file.name}", Modifier.weight(1f), size = 13, maxLines = 1)
                        IconButton(R.drawable.ic_t_up, "Move up", {
                            order = order.toMutableList().also { it.add(position - 1, it.removeAt(position)) }
                        }, position > 0)
                        IconButton(R.drawable.ic_t_down, "Move down", {
                            order = order.toMutableList().also { it.add(position + 1, it.removeAt(position)) }
                        }, position < order.lastIndex)
                    }
                }
            },
            Panel(R.drawable.ic_t_duration, "Timing") {
                OptionChips(listOf(240, 360, 480, 640, 800), width, { width = it }, { "$it px" }, title = "Width")
                OptionChips(listOf(0.2f, 0.5f, 1f, 2f, 3f), seconds, { seconds = it }, { "$it s" }, title = "Each picture stays")
                Hint("${files.size} pictures · about ${Format.duration((files.size * seconds * 1000).toLong())} long.")
            },
            Panel(R.drawable.ic_t_tools, "Options") {
                OptionChips(Dither.entries, dither, { dither = it }, { it.label }, title = "Colour smoothing")
                Row { ToggleChip(R.drawable.ic_t_keep, "Loop", loop, { loop = it }) }
            },
        ),
        action = Action("Make GIF", files.size in 2..200) { _ ->
            model.services.videoTools.makePhotoGif(this, chosen, request)
        },
    )
}
