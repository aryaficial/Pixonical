package com.mediastudio.app.screens

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import com.mediastudio.app.ui.IconButton
import com.mediastudio.app.R
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Action
import com.mediastudio.app.ui.Editor
import com.mediastudio.app.ui.OptionChips
import com.mediastudio.app.ui.Panel
import com.mediastudio.app.ui.ToggleChip
import com.mediastudio.app.ui.TrimBar
import com.mediastudio.app.ui.rememberFilmstrip
import com.mediastudio.app.ui.seconds
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.graphics.asImageBitmap
import com.mediastudio.app.ui.Advanced
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Card
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.Picture
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.Swatches
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.ToolModel
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.VideoPlayer
import com.mediastudio.app.ui.perFile
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import com.mediastudio.image.ImageFormat
import com.mediastudio.video.CompressVideo
import com.mediastudio.video.Dither
import com.mediastudio.video.FrameSelection
import com.mediastudio.video.FrameTimes
import com.mediastudio.video.GifVideoRequest
import com.mediastudio.video.ResizeVideo
import com.mediastudio.video.ScaleMode
import com.mediastudio.video.VideoInfo
import com.mediastudio.video.VideoMath
import com.mediastudio.video.VideoOptions
import com.mediastudio.video.VideoQuality
import com.mediastudio.video.VideoSize
import com.mediastudio.video.extractFrames
import com.mediastudio.video.gifToVideo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** Details of a video, or the reason it cannot be used. */
class Probe(val info: VideoInfo? = null, val problem: String? = null)

@Composable
fun probeVideo(model: ToolModel, file: SourceFile): Probe {
    val probe by produceState(Probe(), file.uri) {
        value = Probe()
        value = try {
            Probe(model.services.videoTools.probe(file.uri))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Probe(problem = Errors.describe(e))
        }
    }
    return probe
}

fun describe(info: VideoInfo, size: Long): String =
    "${info.display.width} × ${info.display.height} · ${Format.duration((info.seconds * 1000).toLong())} · " +
        "${info.fps.roundToInt()} fps" + (if (size > 0) " · ${Format.bytes(size)}" else "") +
        if (info.audio == null) " · no sound" else ""

/** A preview picture of the video at [seconds]. */
@Composable
fun VideoStill(model: ToolModel, file: SourceFile, seconds: Float, maxHeight: Int = 220) {
    var bitmap by remember(file.uri) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(file.uri) { mutableStateOf(false) }
    LaunchedEffect(file.uri, seconds) {
        // Wait for the slider to rest before decoding.
        delay(150)
        try {
            bitmap = model.services.videoTools.frame(file.uri, seconds)
            failed = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            failed = true
        }
    }
    val shown = bitmap
    if (shown != null) Picture(shown, maxHeight = maxHeight)
    else if (failed) Hint("No preview is available.")
    else ProgressBar(null)
}

/** Preview and details shown at the top of most video tools. */
@Composable
fun VideoHeader(model: ToolModel, file: SourceFile, probe: Probe, play: Boolean = false) {
    Card {
        if (probe.problem != null) Label(probe.problem, color = Ui.Red, size = 13)
        else if (play) VideoPlayer(file.uri)
        else VideoStill(model, file, 0f)
        probe.info?.let { Hint(describe(it, file.size)) }
    }
}

private val SHORT_SIDES = listOf<Int?>(null, 2160, 1080, 720, 480, 360)

private fun sizeName(side: Int?) = if (side == null) "Keep" else "${side}p"

@Composable
fun videoCompress(model: ToolModel, files: List<SourceFile>): Editor {
    val file = files.first()
    var quality by model.state("quality") { VideoQuality.of(model.services.settings.current.videoQuality) }
    var side by model.state<Int?>("side") { null }
    var target by model.state("target") { "" }
    var bitrate by model.state("bitrate") { "" }
    var fps by model.state<Int?>("fps") { null }
    var hevc by model.state("hevc") { model.services.settings.current.videoHevc }
    var audio by model.state("audio") { true }
    val probe = probeVideo(model, file)

    val request = CompressVideo(
        side, quality, bitrate.toIntOrNull()?.takeIf { it > 0 },
        target.toLongOrNull()?.takeIf { it > 0 }?.let { it * 1024 * 1024 },
        VideoOptions(hevc, audio, fps),
    )
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_videocompress, "Quality") {
                OptionChips(VideoQuality.entries, quality, { quality = it }, { it.label })
                val info = probe.info
                if (probe.problem != null) Label(probe.problem, color = Ui.Red, size = 13)
                else if (info != null) {
                    val small = min(info.display.width, info.display.height)
                    val chosen = side
                    val shown = if (chosen != null && chosen < small) VideoMath.forShortSide(info.display, chosen) else info.display
                    val rate = fps?.let { min(it.toDouble(), info.fps) } ?: info.fps
                    val planned = model.services.videoTools.plannedBitrate(info, request, shown, rate)
                    if (planned == null) Label("The target size is too small for this video.", size = 13, color = Ui.Red)
                    else {
                        val sound = if (audio && info.audio != null) 128_000 else 0
                        val bytes = VideoMath.estimateBytes(planned, sound, info.seconds)
                        Label("About ${Format.bytes(bytes)} · ${describe(info, file.size)}", size = 12, color = Ui.Muted)
                    }
                }
            },
            Panel(R.drawable.ic_t_videoresize, "Size") {
                OptionChips(SHORT_SIDES, side, { side = it }, ::sizeName, title = "Picture size")
                OptionChips(listOf<Int?>(null, 60, 30, 24), fps, { fps = it }, { it?.let { v -> "$v fps" } ?: "Keep fps" }, title = "Frame rate")
            },
            Panel(R.drawable.ic_t_storage, "Target") {
                TextInput("Target size in MB (optional)", target, { target = it }, placeholder = "No target")
                TextInput("Video bitrate in kbit/s (optional)", bitrate, { bitrate = it }, placeholder = "Automatic")
            },
            Panel(R.drawable.ic_t_tools, "Options") {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToggleChip(R.drawable.ic_t_volume, "Sound", audio, { audio = it })
                    ToggleChip(R.drawable.ic_t_shield, "H.265", hevc, { hevc = it })
                }
                Hint("H.265 makes smaller files that some older players cannot open.")
            },
        ),
        action = perFile("Compress video", probe.problem == null || files.size > 1) {
            model.services.videoTools.compress(this, it, request)
        },
    )
}

private enum class Preset(val label: String, val width: Int, val height: Int) {
    LANDSCAPE_1080("1920 × 1080", 1920, 1080), LANDSCAPE_720("1280 × 720", 1280, 720),
    LANDSCAPE_480("854 × 480", 854, 480), PORTRAIT("1080 × 1920", 1080, 1920),
    SQUARE("1080 × 1080", 1080, 1080), FEED("1080 × 1350", 1080, 1350), CUSTOM("Custom", 0, 0),
}

@Composable
fun videoFrameRate(model: ToolModel, files: List<SourceFile>): Editor {
    val file = files.first()
    var fps by model.state("fps") { 30 }
    var custom by model.state("custom") { "" }
    var hevc by model.state("hevc") { model.services.settings.current.videoHevc }
    val probe = probeVideo(model, file)
    val chosen = custom.toIntOrNull() ?: fps
    val encodeHevc = hevc
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_fps, "Rate") {
                OptionChips(listOf(15, 24, 25, 30, 50, 60), if (custom.isEmpty()) fps else 0, { fps = it; custom = "" }, { "$it fps" }, title = "Frame rate")
                probe.info?.let { Label("${it.fps.roundToInt()} fps  →  $chosen fps", size = 13, bold = true) }
                Hint("The length and speed stay the same. Frames are dropped or repeated.")
            },
            Panel(R.drawable.ic_t_customsize, "Custom") {
                TextInput("Other frame rate (1–120)", custom, { custom = it }, placeholder = "Use the slider in Rate")
            },
            Panel(R.drawable.ic_t_tools, "Options") {
                Row { ToggleChip(R.drawable.ic_t_shield, "H.265", hevc, { hevc = it }) }
                Hint("H.265 makes smaller files that some older players cannot open.")
            },
        ),
        action = perFile("Change frame rate", chosen in 1..120) {
            model.services.videoTools.changeFrameRate(this, it, chosen, encodeHevc)
        },
    )
}

/**
 * The part of a video that is kept, chosen on a strip of its own pictures: drag the gold window, or its
 * edges, the way a song is chosen for a story. The playing point of the canvas shows as a white line.
 */
@Composable
fun VideoRange(
    model: ToolModel, file: SourceFile, start: Float, end: Float, length: Float, onChange: (Float, Float) -> Unit,
    minLength: Float = 0.1f, maxLength: Float = Float.MAX_VALUE,
) {
    val frames = rememberFilmstrip(model.services.videoTools, file.uri, length)
    TrimBar(
        length = length, start = start, end = end, onChange = onChange, thumbs = frames, position = model.playhead,
        minLength = minLength, maxLength = maxLength,
    )
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Hint("${seconds(start)} – ${seconds(end)}")
        Row {
            IconButton(R.drawable.ic_t_left, "Move the selection 0.1 seconds earlier", {
                val span = end - start
                val s = (start - 0.1f).coerceAtLeast(0f)
                onChange(s, s + span)
            })
            IconButton(R.drawable.ic_t_right, "Move the selection 0.1 seconds later", {
                val span = end - start
                val s = (start + 0.1f).coerceAtMost(length - span)
                onChange(s, s + span)
            })
        }
    }
}

private enum class Pick(val label: String) { ONE("One moment"), EVERY("Every few seconds"), COUNT("A number of frames") }

/** The picture at one moment of a video, filling the canvas. */
@Composable
private fun FrameStage(model: ToolModel, file: SourceFile, seconds: Float) {
    var bitmap by remember(file.uri) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file.uri, seconds) {
        delay(120)
        try {
            bitmap = model.services.videoTools.frame(file.uri, seconds)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }
    val shown = bitmap
    if (shown != null) androidx.compose.foundation.Image(
        shown.asImageBitmap(), null, Modifier.fillMaxSize().padding(6.dp), contentScale = androidx.compose.ui.layout.ContentScale.Fit,
    ) else ProgressBar(null)
}

@Composable
fun videoFrames(model: ToolModel, file: SourceFile): Editor {
    val probe = probeVideo(model, file)
    var pick by model.state("pick") { Pick.ONE }
    var moment by model.state("moment:${file.uri}") { 0f }
    var interval by model.state("interval") { 5f }
    var count by model.state("count") { 9f }
    var format by model.state("format") { ImageFormat.JPEG }
    var quality by model.state("quality") { 95f }
    val info = probe.info
    if (info == null || info.seconds <= 0) {
        return Editor(
            panels = listOf(
                Panel(R.drawable.ic_t_info, "Video") {
                    if (probe.problem != null) Label(probe.problem, color = Ui.Red, size = 13) else ProgressBar(null)
                },
            ),
            action = null,
        )
    }
    val length = info.seconds.toFloat()
    val selection = when (pick) {
        Pick.ONE -> FrameSelection.Single(moment)
        Pick.EVERY -> FrameSelection.Every(interval)
        Pick.COUNT -> FrameSelection.Count(count.roundToInt())
    }
    val total = FrameTimes.of(selection, info.durationUs).size
    val chosen = format
    val q = quality.toInt()
    val frameStage: @Composable BoxScope.() -> Unit = { FrameStage(model, file, moment) }
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_frames, "Frames") {
                OptionChips(Pick.entries, pick, { pick = it }, { it.label })
                if (pick == Pick.ONE) {
                    SliderRow("Moment", moment, { moment = it }, 0f..length, text = "${(moment * 10).roundToInt() / 10f} s")
                    Row {
                        val step = (1 / info.fps).toFloat()
                        IconButton(R.drawable.ic_t_left, "Previous frame", { moment = (moment - step).coerceAtLeast(0f) })
                        IconButton(R.drawable.ic_t_right, "Next frame", { moment = (moment + step).coerceAtMost(length) })
                    }
                }
                if (pick == Pick.EVERY) SliderRow("Interval", interval, { interval = (it * 2).roundToInt() / 2f }, 0.5f..60f, text = "$interval s")
                if (pick == Pick.COUNT) SliderRow("Frames", count, { count = it }, 2f..60f, text = "${count.roundToInt()}")
                if (total > FrameTimes.LIMIT) Label("Too many pictures. Use a longer interval.", color = Ui.Red, size = 13)
                else Hint("$total picture(s) will be saved. ${describe(info, file.size)}")
            },
            Panel(R.drawable.ic_t_image, "Format") {
                OptionChips(listOf(ImageFormat.JPEG, ImageFormat.PNG, ImageFormat.WEBP), format, { format = it }, { it.label })
                if (format.lossy) SliderRow("Quality", quality, { quality = it }, 50f..100f, text = "${quality.toInt()}")
            },
        ),
        action = Action("Save pictures", total in 1..FrameTimes.LIMIT) { files ->
            model.services.videoTools.extractFrames(this, files.first(), selection, chosen, q)
        },
        stage = if (pick == Pick.ONE) frameStage else null,
    )
}

@Composable
fun gifToVideo(model: ToolModel, file: SourceFile): Editor {
    var plays by model.state("plays") { 1 }
    var background by model.state("background") { 0xFFFFFFFF.toInt() }
    var hevc by model.state("hevc") { false }
    val request = GifVideoRequest(plays, background, hevc)
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_gifvideo, "Plays") {
                OptionChips(listOf(1, 2, 3, 5, 10), plays, { plays = it }, { if (it == 1) "Once" else "$it times" }, title = "Plays")
                Hint("The video keeps the timing of every GIF frame.")
            },
            Panel(R.drawable.ic_t_palette, "Background") {
                Label("Colour behind transparent areas", size = 13)
                Swatches(listOf(0xFFFFFFFF.toInt(), 0xFF000000.toInt(), 0xFF808080.toInt(), 0xFF16A34A.toInt()), background) { background = it }
            },
            Panel(R.drawable.ic_t_tools, "Options") {
                Row { ToggleChip(R.drawable.ic_t_shield, "H.265", hevc, { hevc = it }) }
            },
        ),
        action = perFile("Make video") { model.services.videoTools.gifToVideo(this, it, request) },
    )
}
