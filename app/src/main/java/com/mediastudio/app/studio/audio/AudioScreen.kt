package com.mediastudio.app.studio.audio

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.OptionChips
import com.mediastudio.app.studio.video.ActionRow
import com.mediastudio.app.studio.video.GridAction
import com.mediastudio.app.studio.video.IconAction
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.R
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.studio.Dial
import com.mediastudio.app.studio.EditorPanel
import com.mediastudio.app.studio.EditorTopBar
import com.mediastudio.app.studio.ExportPanel
import com.mediastudio.app.studio.InfoDialog
import com.mediastudio.app.studio.RoundButton
import com.mediastudio.app.studio.StartCard
import com.mediastudio.app.studio.ToolEntry
import com.mediastudio.app.studio.ToolStrip
import com.mediastudio.app.picker.AudioBrowser
import com.mediastudio.app.studio.StartMessage
import com.mediastudio.app.studio.WorkingDialog
import com.mediastudio.app.studio.rememberMultiPicker
import com.mediastudio.app.studio.video.trimZeros
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.CompareAudio
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.TopBar
import com.mediastudio.audio.AudioProject
import com.mediastudio.audio.MIX_OUTPUTS
import com.mediastudio.core.Format
import com.mediastudio.core.InfoSection
import com.mediastudio.core.MediaException
import com.mediastudio.core.MediaInspector
import com.mediastudio.core.SourceFiles
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private val SOUNDS = listOf("audio/*", "video/*")

private fun clock(us: Long) = "${Format.duration(us / 1000)}.${(us / 100_000) % 10}"

private fun seconds(us: Long) = String.format(java.util.Locale.US, "%.1f s", us / 1_000_000.0)

@Composable
fun AudioScreen(onClose: () -> Unit) {
    val model: AudioModel = viewModel()
    LaunchedEffect(model) {
        val waiting = model.services.pendingAudio
        if (waiting != null) {
            model.services.pendingAudio = null
            model.add(listOf(waiting))
        }
    }
    val add = rememberMultiPicker { model.add(it) }
    if (model.committed.pieces.isEmpty() && !model.history.canUndo && !model.history.canRedo) {
        Box(Modifier.fillMaxSize().background(Ui.Background)) {
            AudioBrowser("Audio editor", { model.add(it) }, onClose)
            model.message?.let { StartMessage(it) { model.message = null } }
            model.busy?.let { Busy(it) }
        }
    } else AudioWorkspace(model, { add(SOUNDS) }, onClose)
}

@Composable
private fun AudioWorkspace(model: AudioModel, add: () -> Unit, onClose: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    fun close() {
        if (model.changed) leaving = true else onClose()
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.pause() }
    BackHandler {
        when {
            model.panel != null -> model.done()
            model.range != null -> model.range = null
            model.selectedEffect != null -> model.selectedEffect = null
            model.selected != null -> model.selected = null
            else -> close()
        }
    }
    Column(Modifier.fillMaxSize().background(Ui.Stage)) {
        EditorTopBar(
            ::close, model.history.canUndo, model.history.canRedo, { model.undo() }, { model.redo() },
            { model.open(AudioPanel.EXPORT) }, model.busy == null && model.committed.pieces.isNotEmpty(),
        ) {
            RoundButton(R.drawable.ic_t_info, "Information", { info = true }, model.target != null)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            AudioTimeline(model, { model.newLayerNext = true; add() }, Modifier.fillMaxSize())
            if (model.project.pieces.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    AppButton("Add sound", add, primary = true)
                }
            }
            model.busy?.let { Busy(it) }
            if (model.preparing) Busy("Preparing sound")
            model.message?.let { text ->
                Box(Modifier.align(Alignment.TopCenter).padding(10.dp)) {
                    Column(
                        Modifier.clip(Ui.Corner).background(Ui.Surface).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Label(text, color = Ui.Red, size = 13)
                        AppButton("Dismiss", { model.message = null })
                    }
                }
            }
        }
        if (model.panel != AudioPanel.EXPORT) {
            Row(
                Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Label(clock(model.position), size = 15, bold = true)
                    Label("  /  " + clock(model.project.durationUs), size = 12, color = Ui.Muted)
                }
                RoundButton(
                    if (model.playing) R.drawable.ic_t_pause else R.drawable.ic_t_play,
                    if (model.playing) "Pause" else "Play",
                    { model.toggle() }, model.project.durationUs > 0, filled = true,
                )
                Row(
                    Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundButton(R.drawable.ic_t_minus, "Zoom out", { model.zoomBy(0.6f) }, model.project.pieces.isNotEmpty())
                    RoundButton(R.drawable.ic_t_fit, "Show everything", { model.zoomFit() }, model.project.pieces.isNotEmpty())
                    RoundButton(R.drawable.ic_t_plus, "Zoom in", { model.zoomBy(1.7f) }, model.project.pieces.isNotEmpty())
                }
            }
            val range = model.range
            Box(Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 4.dp)) {
                if (range == null) {
                    Hint(
                        if (model.project.piece(model.selected) != null)
                            "Drag the white handles to trim. Drag the clip to move it, or onto another layer. Tools are below."
                        else "Drag the timeline to scrub. Tap a clip to select it, pinch to zoom, touch and hold to select a part. Tap a layer number to mute it."
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Hint("Selected ${clock(range.first)} – ${clock(range.second)}")
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            val each = Modifier.weight(1f)
                            IconAction(R.drawable.ic_t_keep, "Keep only", each) { model.keepRange() }
                            IconAction(R.drawable.ic_t_scissors, "Cut out", each) { model.cutRange() }
                            IconAction(R.drawable.ic_t_play, "Play it", each) { model.playRange() }
                            IconAction(R.drawable.ic_t_close, "Clear", each) { model.range = null }
                        }
                    }
                }
            }
        }
        AnimatedContent(model.panel, label = "audio panel") { panel ->
            if (panel == null) AudioToolbar(model, add) else AudioPanelContent(model, panel)
        }
    }
    model.working?.let { WorkingDialog(it) { model.cancelTask() } }
    if (leaving) ConfirmDialog(
        "Leave without exporting?", "Your edits to this sound will be lost. The original files stay as they are.",
        "Leave",
        {
            leaving = false
            onClose()
        },
        { leaving = false },
    )
    if (info) AudioInfoDialog(model) { info = false }
}

@Composable
private fun AudioToolbar(model: AudioModel, add: () -> Unit) {
    val piece = model.project.piece(model.selected)
    val effect = model.project.effect(model.selectedEffect)
    fun panel(icon: Int, label: String, panel: AudioPanel) = ToolEntry(icon, label) { model.open(panel) }
    val add = ToolEntry(R.drawable.ic_t_plus, "Add") { add() }
    val beats = ToolEntry(R.drawable.ic_t_beat, "Beats", model.project.pieces.isNotEmpty()) { model.open(AudioPanel.BEATS) }
    // The tools that fit what is selected: a clip, a sound effect, or nothing yet.
    ToolStrip(
        when {
            piece != null -> listOf(
                ToolEntry(R.drawable.ic_t_split, "Split") { model.split() },
                ToolEntry(R.drawable.ic_t_scissors, "Trim start") { model.trimHere(true) },
                ToolEntry(R.drawable.ic_t_scissors, "Trim end") { model.trimHere(false) },
                panel(R.drawable.ic_t_volume, "Volume", AudioPanel.VOLUME),
                panel(R.drawable.ic_t_fadein, "Fades", AudioPanel.FADES),
                panel(R.drawable.ic_t_speed, "Speed", AudioPanel.SPEED),
                ToolEntry(R.drawable.ic_t_copy, "Duplicate") { model.duplicate() },
                ToolEntry(R.drawable.ic_t_trash, "Delete") { model.delete() },
                add,
                beats,
            )
            effect != null -> listOf(
                ToolEntry(R.drawable.ic_t_trash, "Delete") { model.removeEffect() },
                add,
            )
            else -> listOf(add, beats)
        }
    )
}

@Composable
private fun AudioPanelContent(model: AudioModel, panel: AudioPanel) {
    if (panel == AudioPanel.EXPORT) {
        AudioExport(model)
        return
    }
    if (panel == AudioPanel.BEATS) {
        BeatPanel(model)
        return
    }
    if (panel == AudioPanel.BEAT_EXPORT) {
        BeatExport(model)
        return
    }
    EditorPanel(panel.title, { model.done() }, maxHeight = if (panel == AudioPanel.EFFECTS) 340 else 240) {
        val piece = model.project.piece(model.selected) ?: model.target
        if (piece == null) {
            Hint("Add some sound first.")
            return@EditorPanel
        }
        val number = model.project.pieces.indexOfFirst { it.id == piece.id } + 1
        when (panel) {
            AudioPanel.VOLUME -> {
                Hint("Piece $number of ${model.project.pieces.size}")
                Dial(
                    "Volume", piece.volume, 0f..AudioProject.MAX_VOLUME, 1f,
                    { v -> model.adjust { it.update(piece.copy(volume = v)) } },
                    { model.commit() },
                )
                ActionRow(
                    GridAction(R.drawable.ic_t_volumeup, "Loudest") { model.normalize() },
                    GridAction(R.drawable.ic_t_copy, "Same for all", enabled = model.project.pieces.size > 1) {
                        model.edit { p -> p.copy(pieces = p.pieces.map { it.copy(volume = piece.volume) }) }
                    },
                )
                Hint("Orange bars on the wave show where loud peaks will be softened.")
            }
            AudioPanel.FADES -> {
                Hint("Piece $number of ${model.project.pieces.size}")
                val most = min(10f, piece.durationUs / 1_000_000f).coerceAtLeast(0.1f)
                SliderRow(
                    "Fade in", (piece.fadeInUs / 1_000_000f).coerceAtMost(most),
                    { v -> model.adjust { it.update(piece.copy(fadeInUs = (v * 1_000_000).toLong())) } },
                    0f..most, seconds(piece.fadeInUs), onDone = { model.commit() },
                )
                SliderRow(
                    "Fade out", (piece.fadeOutUs / 1_000_000f).coerceAtMost(most),
                    { v -> model.adjust { it.update(piece.copy(fadeOutUs = (v * 1_000_000).toLong())) } },
                    0f..most, seconds(piece.fadeOutUs), onDone = { model.commit() },
                )
                ActionRow(GridAction(R.drawable.ic_t_fade, "Fade both ends 2 s") {
                    model.edit { it.fadeEnds(2_000_000, 2_000_000) }
                })
            }
            AudioPanel.SPEED -> {
                Hint("Piece $number of ${model.project.pieces.size}")
                val low = ln(AudioProject.MIN_SPEED)
                val high = ln(AudioProject.MAX_SPEED)
                fun apply(v: Float) = model.adjust {
                    it.update(piece.copy(speed = v.coerceIn(AudioProject.MIN_SPEED, AudioProject.MAX_SPEED)))
                }
                SliderRow(
                    "Speed", (ln(piece.speed) - low) / (high - low),
                    { v -> apply((Math.E.toFloat().pow(low + v * (high - low)) * 20).roundToInt() / 20f) },
                    text = "${trimZeros(piece.speed)}×", onDone = { model.commit() },
                )
                OptionChips(
                    listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f), piece.speed,
                    { apply(it); model.commit() }, { "${trimZeros(it)}×" }, title = "Common speeds",
                )
                ToggleRow("Keep the pitch", piece.keepPitch, { keep ->
                    model.edit { it.update(piece.copy(keepPitch = keep)) }
                })
                Hint("New length: ${clock(piece.durationUs)}")
            }
            AudioPanel.EFFECTS -> Unit
            AudioPanel.EXPORT -> Unit
            AudioPanel.BEATS, AudioPanel.BEAT_EXPORT -> Unit
        }
    }
}

@Composable
private fun AudioExport(model: AudioModel) {
    val others = rememberMultiPicker { uris ->
        if (!model.convertOthers(uris)) model.message = "Another task is still running."
    }
    ExportPanel(
        model.services, AudioModel.TOOL, { model.done() },
        button = "Export sound",
        enabled = model.project.pieces.isNotEmpty(),
        onExport = { model.export() },
    ) {
        Choice("Format", MIX_OUTPUTS, model.exportFormat, { model.exportFormat = it }, { it.label })
        val length = model.project.durationUs / 1_000_000
        val rate = when (model.exportFormat.name) {
            "WAV" -> 192_000L
            "FLAC" -> 110_000L
            else -> 24_000L
        }
        Hint("${clock(model.project.durationUs)} · about ${Format.bytes(max(1, length) * rate)} · 48 kHz stereo")
        ActionRow(GridAction(R.drawable.ic_t_convert, "Convert other files") { others(SOUNDS) })
    }
}

@Composable
private fun AudioInfoDialog(model: AudioModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val piece = model.target
    val sections by produceState<List<InfoSection>?>(null, piece?.source?.uri) {
        val result = ArrayList<InfoSection>()
        result.add(
            InfoSection(
                "Project",
                listOf("Length" to clock(model.project.durationUs), "Pieces" to "${model.project.pieces.size}"),
            )
        )
        if (piece != null) {
            try {
                result.addAll(
                    MediaInspector.inspect(context, SourceFiles.describe(context, Uri.parse(piece.source.uri)))
                )
            } catch (e: MediaException) {
                result.add(InfoSection("Source file", listOf("Details" to (e.message ?: "Not available"))))
            }
        }
        value = result
    }
    InfoDialog("Information", sections, onClose)
}

/** Marking beats: tap while the music plays, then fine tune each mark. */
@Composable
private fun BeatPanel(model: AudioModel) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val beats = model.beats
    val bpm = com.mediastudio.audio.BeatTrack.bpm(beats)
    val onMark = model.currentBeat >= 0
    EditorPanel("Beat marker", { model.done() }, maxHeight = 400) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            // The big tap pad: marks a beat at the playhead.
            Box(
                Modifier.size(92.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Ui.Accent)
                    .clickable(onClickLabel = "Mark a beat", role = androidx.compose.ui.semantics.Role.Button) {
                        model.markBeat()
                        haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                    },
                contentAlignment = Alignment.Center,
            ) { Icon(R.drawable.ic_t_tap, null, size = 44, color = Color.White) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Label("${beats.size} beat${if (beats.size == 1) "" else "s"}" + (bpm?.let { " · about ${it.toInt()} BPM" } ?: ""), bold = true, size = 15)
                Hint("Play the music and tap the pad on every beat. Tap the pause button to fine tune.")
                ActionRow(
                    GridAction(if (model.playing) R.drawable.ic_t_pause else R.drawable.ic_t_play, if (model.playing) "Pause" else "Play") { model.toggle() },
                )
            }
        }
        ActionRow(
            GridAction(R.drawable.ic_t_left, "Previous", enabled = beats.isNotEmpty()) { model.jumpBeat(-1) },
            GridAction(R.drawable.ic_t_right, "Next", enabled = beats.isNotEmpty()) { model.jumpBeat(1) },
            GridAction(R.drawable.ic_t_plus, "Add here") { model.markBeat() },
            GridAction(R.drawable.ic_t_trash, "Delete", enabled = onMark) { model.deleteBeat() },
        )
        ActionRow(
            GridAction(R.drawable.ic_t_rewind10, "Earlier", enabled = onMark) { model.nudgeBeat(-10_000) },
            GridAction(R.drawable.ic_t_forward10, "Later", enabled = onMark) { model.nudgeBeat(10_000) },
            GridAction(R.drawable.ic_t_marker, "Snap to peak", enabled = onMark) { model.snapBeat() },
            GridAction(R.drawable.ic_t_beat, "Suggest") { val n = model.suggestBeats(0.6f); model.message = if (n == 0) "No clear beats were found." else null },
        )
        ActionRow(
            GridAction(R.drawable.ic_t_reorder, "Fill by tempo", enabled = bpm != null) { model.fillByTempo() },
            GridAction(R.drawable.ic_t_close, "Clear all", enabled = beats.isNotEmpty()) { model.clearBeats() },
            GridAction(R.drawable.ic_t_save, "Save markers", enabled = beats.isNotEmpty()) { model.open(AudioPanel.BEAT_EXPORT) },
        )
    }
}

@Composable
private fun BeatExport(model: AudioModel) {
    var kind by remember { mutableStateOf("json") }
    var name by remember { mutableStateOf("beats") }
    ExportPanel(
        model.services, AudioModel.TOOL, { model.open(AudioPanel.BEATS) },
        button = "Save markers", enabled = model.beats.isNotEmpty(), onExport = { model.exportBeats(kind, name) },
    ) {
        OptionChips(listOf("json", "csv", "txt"), kind, { kind = it }, { when (it) { "json" -> "JSON"; "csv" -> "CSV"; else -> "Seconds list" } }, title = "Format")
        Hint("The Video editor can read these files to cut clips on the beat.")
        TextInput("File name", name, { name = it }, numbersOnly = false, placeholder = "beats")
    }
}
