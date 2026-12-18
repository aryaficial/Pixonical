package com.mediastudio.app.screens

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.ui.Action
import com.mediastudio.app.ui.Editor
import com.mediastudio.app.ui.OptionChips
import com.mediastudio.app.ui.Panel
import com.mediastudio.app.ui.ToggleChip
import com.mediastudio.app.ui.TrimBar
import com.mediastudio.app.ui.rememberSoundOutline
import com.mediastudio.app.R
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Advanced
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.AudioPlayer
import com.mediastudio.app.ui.Card
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.CompareAudio
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.ToolModel
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.perFile
import com.mediastudio.audio.AudioDecoder
import com.mediastudio.audio.AudioInfo
import com.mediastudio.audio.AudioOutput
import com.mediastudio.audio.DenoiseParams
import com.mediastudio.audio.DenoisePreview
import com.mediastudio.audio.VolumeRequest
import com.mediastudio.audio.volume
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.SourceFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

private class SoundProbe(val info: AudioInfo? = null, val problem: String? = null, val loaded: Boolean = false)

@Composable
private fun probeSound(file: SourceFile): SoundProbe {
    val context = LocalContext.current
    val probe by produceState(SoundProbe(), file.uri) {
        value = SoundProbe()
        value = try {
            val info = withContext(Dispatchers.IO) { AudioDecoder.probe(context, file.uri) }
            if (info == null) SoundProbe(problem = "This file has no audio track.", loaded = true)
            else SoundProbe(info, loaded = true)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            SoundProbe(problem = Errors.describe(e), loaded = true)
        }
    }
    return probe
}

private fun describe(info: AudioInfo, size: Long): String =
    "${Format.duration(info.durationUs / 1000)} · ${info.sampleRate} Hz · " +
        (if (info.channels == 1) "mono" else "${info.channels} channels") +
        if (size > 0) " · ${Format.bytes(size)}" else ""

@Composable
private fun SoundHeader(file: SourceFile, probe: SoundProbe) {
    Card {
        if (probe.problem != null) Label(probe.problem, color = Ui.Red, size = 13)
        else AudioPlayer(file.uri)
        probe.info?.let { Hint(describe(it, file.size)) }
    }
}

private val ENCODED = listOf(AudioOutput.M4A, AudioOutput.WAV, AudioOutput.FLAC)

private fun encodedDefault(model: ToolModel) =
    AudioOutput.of(model.services.settings.current.audioFormat).takeIf { it in ENCODED } ?: AudioOutput.M4A

@Composable
private fun FormatCard(format: AudioOutput, options: List<AudioOutput>, onChange: (AudioOutput) -> Unit) {
    Choice("Save as", options, format, onChange) { it.label }
}

@Composable
fun audioConvert(model: ToolModel, files: List<SourceFile>): Editor {
    val file = files.first()
    var format by model.state("format") { AudioOutput.of(model.services.settings.current.audioFormat) }
    val probe = probeSound(file)
    val chosen = format
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_audioconvert, "Format") {
                OptionChips(AudioOutput.entries, format, { format = it }, { it.label })
                Hint(
                    when (format) {
                        AudioOutput.ORIGINAL -> "Copies the sound exactly as stored where possible. Fastest, no quality loss."
                        AudioOutput.M4A -> "Small files that play almost everywhere."
                        AudioOutput.WAV -> "Uncompressed. Large files."
                        AudioOutput.FLAC -> "Compressed without quality loss."
                    }
                )
            },
            Panel(R.drawable.ic_t_info, "Details") {
                if (probe.problem != null) Label(probe.problem, color = Ui.Red, size = 13)
                else probe.info?.let { Hint(describe(it, file.size)) } ?: ProgressBar(null)
            },
        ),
        action = perFile("Convert audio", probe.problem == null || files.size > 1) {
            model.services.audioTools.convert(this, it, chosen)
        },
    )
}
