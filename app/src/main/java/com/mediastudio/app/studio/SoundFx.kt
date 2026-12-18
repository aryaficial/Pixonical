package com.mediastudio.app.studio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.studio.video.IconAction
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.Ui
import com.mediastudio.audio.EffectGroup
import com.mediastudio.audio.SoundEffect
import com.mediastudio.audio.SoundEffects
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

/** Turns library effects into files the editors can mix, and plays them for a preview. */
object SoundFx {
    private val worker = Executors.newSingleThreadExecutor { r -> Thread(r, "sound-fx").also { it.isDaemon = true } }
    private var track: AudioTrack? = null

    /** The effect as a file, and its length. Made once; later calls reuse the file. */
    suspend fun prepare(context: Context, effect: SoundEffect): Pair<String, Long> = withContext(Dispatchers.IO) {
        val folder = File(context.applicationContext.cacheDir, "fx").also { it.mkdirs() }
        val file = File(folder, "${effect.id}.wav")
        val samples = SoundEffects.render(effect.id)
        if (!file.exists() || file.length() != 44L + samples.size * 2) {
            val part = File(folder, "${effect.id}.part")
            part.writeBytes(SoundEffects.wav(samples))
            if (!part.renameTo(file)) {
                file.delete()
                part.renameTo(file)
            }
        }
        Uri.fromFile(file).toString() to samples.size * 1_000_000L / SoundEffects.RATE
    }

    /** Plays the effect once, replacing any preview still sounding. */
    fun preview(effect: SoundEffect) {
        worker.execute {
            try {
                stopNow()
                val samples = SoundEffects.render(effect.id)
                val next = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(SoundEffects.RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build()
                    )
                    .setBufferSizeInBytes(samples.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                next.write(samples, 0, samples.size)
                next.play()
                track = next
            } catch (_: Throwable) {
                track = null
            }
        }
    }

    fun stop() {
        worker.execute { stopNow() }
    }

    private fun stopNow() {
        track?.let {
            try {
                it.stop()
            } catch (_: Throwable) {
            }
            it.release()
        }
        track = null
    }
}

/** Peaks of an effect, 40 bars of 0..1, worked out once on a background thread. */
private object Peaks {
    private val cache = HashMap<String, FloatArray>()
    fun of(id: String): FloatArray? = synchronized(cache) { cache[id] }
    fun compute(id: String): FloatArray {
        val s = SoundEffects.render(id)
        val bars = 40
        val out = FloatArray(bars)
        val step = (s.size / bars).coerceAtLeast(1)
        for (b in 0 until bars) {
            var m = 0
            val from = b * step
            val to = minOf(s.size, from + step)
            for (i in from until to) m = maxOf(m, kotlin.math.abs(s[i].toInt()))
            out[b] = m / 32767f
        }
        synchronized(cache) { cache[id] = out }
        return out
    }
}

/**
 * The effects, a group at a time, as rows with the shape of the sound. Tap a row to hear it; the plus puts the
 * chosen one on the timeline at the playhead.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun EffectShelf(addEnabled: Boolean, onAdd: (SoundEffect) -> Unit) {
    var group by remember { mutableStateOf(EffectGroup.MEME) }
    var chosen by remember { mutableStateOf<SoundEffect?>(null) }
    DisposableEffect(Unit) { onDispose { SoundFx.stop() } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.weight(1f)) {
            ChipRow(EffectGroup.values().toList(), group, { it.label }) { group = it }
        }
        IconAction(R.drawable.ic_t_plus, "Add", Modifier.width(64.dp), enabled = addEnabled && chosen != null) {
            chosen?.let(onAdd)
        }
    }
    Hint(chosen?.let { "${it.name} - tap + to put it at the playhead" } ?: "Tap a sound to hear it.")
    Column(Modifier.fillMaxWidth().heightIn(max = 280.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        SoundEffects.byGroup(group).forEach { effect ->
            val on = effect == chosen
            var peaks by remember(effect.id) { mutableStateOf(Peaks.of(effect.id)) }
            LaunchedEffect(effect.id) {
                if (peaks == null) peaks = withContext(Dispatchers.Default) { Peaks.compute(effect.id) }
            }
            Row(
                Modifier.fillMaxWidth().clip(Ui.Corner).background(if (on) Ui.AccentSoft else Ui.Raised)
                    .clickable(role = Role.Button) {
                        chosen = effect
                        SoundFx.preview(effect)
                    }.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(R.drawable.ic_t_play, null, size = 18, color = if (on) Ui.Accent else Ui.Text)
                Box(Modifier.width(112.dp)) { Label(effect.name, size = 13, color = if (on) Ui.Accent else Ui.Text, maxLines = 1) }
                val color = if (on) Ui.Accent else Ui.Muted
                Canvas(Modifier.weight(1f).height(22.dp)) {
                    val p = peaks ?: return@Canvas
                    val w = size.width / p.size
                    p.forEachIndexed { i, v ->
                        val h = (size.height * (0.12f + 0.88f * v)).coerceAtMost(size.height)
                        drawRect(color, Offset(i * w + w * 0.15f, (size.height - h) / 2), Size(w * 0.7f, h))
                    }
                }
            }
        }
    }
}
