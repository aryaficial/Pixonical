package com.mediastudio.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.mediastudio.audio.AudioDecoder
import com.mediastudio.video.VideoTools
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private val Gold = Color(0xFFFFD60A)

private enum class Grab { NONE, START, END, WINDOW }

/**
 * Chooses a part of a video or a sound the way music is chosen in a story: the whole length is drawn as
 * pictures or a waveform, and a gold window marks what is kept. Drag the window to move it, drag its edges
 * to make it longer or shorter, or tap the strip to jump the window there.
 *
 * @param thumbs pictures spread evenly over the whole length (videos), or null.
 * @param wave loudness from 0 to 1 spread evenly over the whole length (sounds), or null.
 * @param position the playing point in seconds, drawn as a white line, or null.
 */
@Composable
fun TrimBar(
    length: Float,
    start: Float,
    end: Float,
    onChange: (Float, Float) -> Unit,
    modifier: Modifier = Modifier,
    thumbs: List<Bitmap?>? = null,
    wave: FloatArray? = null,
    position: Float? = null,
    minLength: Float = 0.1f,
    maxLength: Float = Float.MAX_VALUE,
    onDone: () -> Unit = {},
) {
    val total = max(length, 0.1f)
    val minimum = min(minLength, total)
    val maximum = max(minimum, min(maxLength, total))
    val latestStart by rememberUpdatedState(start)
    val latestEnd by rememberUpdatedState(end)
    val latestChange by rememberUpdatedState(onChange)
    val latestDone by rememberUpdatedState(onDone)
    val density = LocalDensity.current
    // Compact: a slim strip with room on both sides, so the handles can still be grabbed when the window
    // reaches either end. Dragging an edge upwards, away from the strip, slows it down for fine control.
    val edge = 14.dp
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
    BoxWithConstraints(Modifier.widthIn(max = 380.dp).fillMaxWidth().padding(horizontal = 18.dp).height(46.dp)) {
        val widthPx = with(density) { maxWidth.toPx() }
        val edgePx = with(density) { edge.toPx() }
        val perSecond = widthPx / total
        fun x(seconds: Float) = seconds * perSecond
        var grab by remember { mutableStateOf(Grab.NONE) }

        // The strip: pictures, or a waveform, on a dark band.
        Box(Modifier.fillMaxSize().clip(RoundedCornerShape(10.dp)).background(Color(0xFF1B1C20))) {
            if (thumbs != null && thumbs.isNotEmpty()) Row(Modifier.fillMaxSize()) {
                thumbs.forEach { picture ->
                    Box(Modifier.weight(1f).fillMaxHeight().background(Color(0xFF26272C))) {
                        if (picture != null) Image(picture.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
            } else Canvas(Modifier.fillMaxSize()) {
                val bars = wave
                if (bars == null || bars.isEmpty()) {
                    drawLine(Color(0xFF3A3B42), Offset(0f, size.height / 2), Offset(size.width, size.height / 2), 2.dp.toPx())
                    return@Canvas
                }
                val step = 3.dp.toPx()
                val count = max(1, (size.width / step).toInt())
                for (i in 0 until count) {
                    val from = (i.toLong() * bars.size / count).toInt()
                    val to = max(from + 1, ((i + 1).toLong() * bars.size / count).toInt()).coerceAtMost(bars.size)
                    var loudest = 0f
                    for (k in from until to) if (bars[k] > loudest) loudest = bars[k]
                    val h = max(2.dp.toPx(), loudest.coerceIn(0f, 1f) * size.height * 0.86f)
                    drawRoundRect(
                        Color(0xFF8E93A0), Offset(i * step, (size.height - h) / 2), Size(step - 1.dp.toPx(), h),
                        CornerRadius(1.dp.toPx()),
                    )
                }
            }
        }

        // Everything outside the window is dimmed.
        Canvas(Modifier.fillMaxSize()) {
            val a = x(start)
            val b = x(end)
            val dim = Color(0xAA000000)
            drawRect(dim, Offset(0f, 0f), Size(a.coerceAtLeast(0f), size.height))
            drawRect(dim, Offset(b, 0f), Size((size.width - b).coerceAtLeast(0f), size.height))
        }

        // The gold window with a handle at each end.
        val windowLeft = x(start)
        val windowWidth = max(x(end - start), with(density) { (edge * 2).toPx() })
        Box(
            Modifier.offset { IntOffset(windowLeft.roundToInt(), 0) }.width(with(density) { windowWidth.toDp() }).fillMaxHeight()
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Transparent),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val line = 3.dp.toPx()
                val handle = edge.toPx()
                drawRoundRect(Gold, Offset(0f, 0f), Size(size.width, size.height), CornerRadius(10.dp.toPx()), style = androidx.compose.ui.graphics.drawscope.Stroke(line * 2))
                drawRect(Gold, Offset(0f, 0f), Size(handle, size.height))
                drawRect(Gold, Offset(size.width - handle, 0f), Size(handle, size.height))
                val grip = Color(0xFF111111)
                val gx = 3.dp.toPx()
                val gh = size.height * 0.34f
                drawRoundRect(grip, Offset(handle / 2 - gx / 2, (size.height - gh) / 2), Size(gx, gh), CornerRadius(gx / 2))
                drawRoundRect(grip, Offset(size.width - handle / 2 - gx / 2, (size.height - gh) / 2), Size(gx, gh), CornerRadius(gx / 2))
            }
            Box(
                Modifier.align(Alignment.TopCenter).padding(top = 6.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xCC000000))
                    .padding(horizontal = 7.dp, vertical = 2.dp),
            ) { Label(seconds(end - start), size = 12, bold = true, color = Color.White, maxLines = 1) }
        }

        position?.let { playing ->
            if (playing in 0f..total) Box(
                Modifier.offset { IntOffset((x(playing) - 1.dp.toPx()).roundToInt(), 0) }.width(2.dp).fillMaxHeight().background(Color.White),
            )
        }

        // One gesture handles the edges, the window and a tap on the bare strip.
        Box(
            Modifier.fillMaxSize().pointerInput(total, widthPx) {
                detectTapGestures { at ->
                    val span = latestEnd - latestStart
                    val s = (at.x / perSecond - span / 2).coerceIn(0f, total - span)
                    latestChange(s, s + span)
                    latestDone()
                }
            }.pointerInput(total, minimum, maximum, widthPx) {
                detectDragGestures(
                    onDragStart = { at ->
                        val a = latestStart * perSecond
                        val b = latestEnd * perSecond
                        grab = when {
                            abs(at.x - a) <= edgePx * 1.8f && abs(at.x - a) <= abs(at.x - b) -> Grab.START
                            abs(at.x - b) <= edgePx * 1.8f -> Grab.END
                            at.x in a..b -> Grab.WINDOW
                            else -> {
                                // Jump the window so that it is centred on the touch.
                                val span = latestEnd - latestStart
                                val s = (at.x / perSecond - span / 2).coerceIn(0f, total - span)
                                latestChange(s, s + span)
                                Grab.WINDOW
                            }
                        }
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        val fine = change.position.y < -24.dp.toPx()
                        val delta = drag.x / perSecond * (if (fine && grab != Grab.WINDOW) 0.25f else 1f)
                        val s = latestStart
                        val e = latestEnd
                        when (grab) {
                            Grab.START -> {
                                val ns = (s + delta).coerceIn(max(0f, e - maximum), e - minimum)
                                latestChange(ns, e)
                            }
                            Grab.END -> {
                                val ne = (e + delta).coerceIn(s + minimum, min(total, s + maximum))
                                latestChange(s, ne)
                            }
                            Grab.WINDOW -> {
                                val span = e - s
                                val ns = (s + delta).coerceIn(0f, total - span)
                                latestChange(ns, ns + span)
                            }
                            Grab.NONE -> Unit
                        }
                    },
                    onDragEnd = { grab = Grab.NONE; latestDone() },
                    onDragCancel = { grab = Grab.NONE; latestDone() },
                )
            },
        )
    }
    }
}

/** For example 5.6s, or 1:05.2 for longer ones. */
fun seconds(value: Float): String {
    val v = max(0f, value)
    return if (v < 60f) String.format(java.util.Locale.US, "%.1fs", v)
    else String.format(java.util.Locale.US, "%d:%04.1f", (v / 60).toInt(), v % 60)
}

/** Pictures spread over a video, filled in as they are read. */
@Composable
fun rememberFilmstrip(videoTools: VideoTools, uri: Uri, length: Float, count: Int = 10): List<Bitmap?> {
    val frames by produceState<List<Bitmap?>>(List(count) { null }, uri, length, count) {
        value = List(count) { null }
        if (length <= 0f) return@produceState
        val found = arrayOfNulls<Bitmap>(count)
        for (i in 0 until count) {
            try {
                found[i] = videoTools.frame(uri, length * (i + 0.5f) / count, 160)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
            }
            value = found.toList()
        }
    }
    return frames
}

/** The loudness of a sound, from 0 to 1, in [buckets] equal parts. Empty while it is being measured or when it cannot be. */
@Composable
fun rememberSoundOutline(uri: Uri, durationUs: Long, buckets: Int = 240): FloatArray {
    val context = LocalContext.current.applicationContext
    val outline by produceState(FloatArray(0), uri, durationUs) {
        value = try {
            soundOutline(context, uri, durationUs, buckets)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            FloatArray(0)
        }
    }
    return outline
}

private suspend fun soundOutline(context: Context, uri: Uri, durationUs: Long, buckets: Int): FloatArray =
    withContext(Dispatchers.IO) {
        if (durationUs <= 0) return@withContext FloatArray(0)
        val peaks = FloatArray(buckets)
        var rate = 44100
        var channels = 2
        var frames = 0L
        AudioDecoder.decode(
            context, uri,
            onFormat = { r, c -> rate = r; channels = max(1, c) },
            onPcm = { samples, count ->
                val total = durationUs / 1_000_000.0 * rate
                var i = 0
                while (i + channels <= count) {
                    var loud = 0
                    for (k in 0 until channels) loud = max(loud, abs(samples[i + k].toInt()))
                    val bucket = min(buckets - 1, (frames / total * buckets).toInt())
                    val v = loud / 32768f
                    if (bucket >= 0 && v > peaks[bucket]) peaks[bucket] = v
                    frames++
                    i += channels
                }
            },
        )
        val loudest = peaks.maxOrNull() ?: 0f
        if (loudest > 0f) for (i in peaks.indices) peaks[i] = peaks[i] / loudest
        peaks
    }
