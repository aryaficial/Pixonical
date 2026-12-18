package com.mediastudio.app.ui

import android.graphics.Bitmap
import android.media.MediaPlayer
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mediastudio.app.R
import com.mediastudio.core.Format
import kotlinx.coroutines.delay
import java.io.File
import kotlin.math.max

/** Play or pause, the time, and a thin position slider. */
@Composable
private fun Transport(playing: Boolean, position: Float, length: Float, onToggle: () -> Unit, onSeek: (Float) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(Color(0x99000000))
                .clickable(onClickLabel = if (playing) "Pause" else "Play", role = Role.Button, enabled = length > 0, onClick = onToggle),
            contentAlignment = Alignment.Center,
        ) { Icon(if (playing) R.drawable.ic_t_pause else R.drawable.ic_t_play, null, size = 20, color = Color.White) }
        Slider(
            value = position.coerceIn(0f, max(length, 1f)), onValueChange = onSeek, valueRange = 0f..max(length, 1f),
            enabled = length > 0, modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color.White, inactiveTrackColor = Color(0x55FFFFFF)),
        )
        Label("${Format.duration(position.toLong())} / ${Format.duration(length.toLong())}", size = 11, color = Color.White, maxLines = 1)
    }
}

/** A video that fills its space. Tap to play or pause. [onTime] reports the playing point in seconds. */
@Composable
fun VideoStage(uri: Uri, modifier: Modifier = Modifier, onTime: (Float) -> Unit = {}) {
    var view by remember(uri) { mutableStateOf<VideoView?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }
    var position by remember(uri) { mutableFloatStateOf(0f) }
    var length by remember(uri) { mutableFloatStateOf(0f) }
    var failed by remember(uri) { mutableStateOf(false) }
    val report by rememberUpdatedState(onTime)
    LaunchedEffect(uri, playing) {
        while (playing) {
            delay(100)
            position = view?.currentPosition?.toFloat() ?: 0f
            report(position / 1000f)
            if (view?.isPlaying != true) playing = false
        }
    }
    fun toggle() {
        val v = view ?: return
        if (playing) v.pause() else v.start()
        playing = !playing
    }
    Box(modifier.background(Color.Black), contentAlignment = Alignment.Center) {
        androidx.compose.runtime.key(uri) {
            AndroidView(
                factory = { context ->
                    VideoView(context).apply {
                        setOnPreparedListener { player -> length = player.duration.toFloat(); seekTo(1) }
                        setOnErrorListener { _, _, _ -> failed = true; true }
                        setVideoURI(uri)
                        view = this
                    }
                },
                onRelease = { it.stopPlayback() },
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(Modifier.fillMaxSize().clickable(onClickLabel = "Play or pause", role = Role.Button) { toggle() })
        if (failed) Label("This video cannot be played here.", color = Color.White, size = 13)
        Transport(
            playing, position, length, { toggle() },
            { value -> position = value; view?.seekTo(value.toInt()); report(value / 1000f) },
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
        )
    }
}

/** A sound drawn as a waveform with play controls. */
@Composable
fun AudioStage(uri: Uri, outline: FloatArray, modifier: Modifier = Modifier, onTime: (Float) -> Unit = {}) {
    val context = LocalContext.current
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }
    var position by remember(uri) { mutableFloatStateOf(0f) }
    var failed by remember(uri) { mutableStateOf(false) }
    val report by rememberUpdatedState(onTime)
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
        onDispose { player = null; p.release() }
    }
    LaunchedEffect(playing, player) {
        while (playing) {
            position = player?.currentPosition?.toFloat() ?: 0f
            report(position / 1000f)
            delay(100)
        }
    }
    val ready = player
    val length = ready?.duration?.toFloat() ?: 0f
    Column(modifier.background(Ui.Stage), verticalArrangement = Arrangement.Center) {
        Box(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            Canvas(Modifier.fillMaxSize()) {
                val step = 3.dp.toPx()
                val count = max(1, (size.width / step).toInt())
                val done = if (length > 0) position / length else 0f
                for (i in 0 until count) {
                    val v = if (outline.isEmpty()) 0.08f else {
                        val from = (i.toLong() * outline.size / count).toInt()
                        val to = max(from + 1, ((i + 1).toLong() * outline.size / count).toInt()).coerceAtMost(outline.size)
                        var loud = 0f
                        for (k in from until to) if (outline[k] > loud) loud = outline[k]
                        loud
                    }
                    val h = max(3.dp.toPx(), v * size.height)
                    drawRoundRect(
                        if (i.toFloat() / count <= done) Color.White else Color(0xFF6A6F7A),
                        Offset(i * step, (size.height - h) / 2), Size(step - 1.dp.toPx(), h), CornerRadius(1.dp.toPx()),
                    )
                }
            }
            if (failed) Label("This audio cannot be played here.", Modifier.align(Alignment.Center), color = Ui.Red, size = 13)
        }
        Transport(
            playing, position, length,
            { ready?.let { if (playing) it.pause() else it.start(); playing = !playing } },
            { value -> position = value; ready?.seekTo(value.toInt()); report(value / 1000f) },
            Modifier.padding(bottom = 8.dp),
        )
    }
}

/** A finished output, shown by its type. */
@Composable
fun ResultView(file: File, modifier: Modifier = Modifier) {
    val mime = Format.mimeForName(file.name)
    val uri = remember(file) { Uri.fromFile(file) }
    Box(modifier.background(Ui.Stage), contentAlignment = Alignment.Center) {
        when {
            mime.startsWith("video/") -> VideoStage(uri, Modifier.fillMaxSize())
            mime.startsWith("audio/") -> {
                val context = LocalContext.current
                val duration by androidx.compose.runtime.produceState(0L, uri) { value = readDurationUs(context, uri) }
                AudioStage(uri, rememberSoundOutline(uri, duration), Modifier.fillMaxSize())
            }
            mime == "image/gif" -> {
                val bitmap = rememberPreview(uri)
                bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            mime.startsWith("image/") -> {
                val bitmap = rememberPreview(uri)
                bitmap?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
            }
            mime == "application/pdf" -> PdfFirstPage(uri)
            else -> Icon(R.drawable.ic_t_folder, null, size = 36, color = Ui.Muted)
        }
    }
}

@Composable
private fun PdfFirstPage(uri: Uri) {
    val shown: Bitmap? = com.mediastudio.app.ui.rememberPdfThumbnail(uri)
    shown?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
}

/** The length of a sound or video in microseconds, or 0 when it cannot be read. */
suspend fun readDurationUs(context: android.content.Context, uri: Uri): Long = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
    try {
        val r = android.media.MediaMetadataRetriever()
        try {
            r.setDataSource(context, uri)
            (r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
        } finally {
            r.release()
        }
    } catch (_: Throwable) {
        0L
    }
}
