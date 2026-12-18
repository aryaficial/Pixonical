package com.mediastudio.app.studio.video

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.ui.platform.LocalConfiguration
import com.mediastudio.app.picker.MediaKind
import com.mediastudio.app.picker.MediaBrowser
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.R
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.studio.EditorTopBar
import com.mediastudio.app.studio.InfoDialog
import com.mediastudio.app.studio.MoreMenu
import com.mediastudio.app.studio.NudgeBar
import com.mediastudio.app.studio.Snapping
import com.mediastudio.app.studio.RoundButton
import com.mediastudio.app.studio.StartMessage
import com.mediastudio.app.studio.ToolEntry
import com.mediastudio.app.studio.ToolStrip
import com.mediastudio.app.studio.WorkingDialog
import com.mediastudio.app.studio.rememberMultiPicker
import com.mediastudio.app.studio.rememberPicker
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Label
import com.mediastudio.app.studio.color.usedColors
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.Format
import com.mediastudio.core.InfoSection
import com.mediastudio.core.MediaException
import com.mediastudio.core.MediaInspector
import com.mediastudio.core.SourceFiles
import com.mediastudio.image.studio.TextLayer

private val VISUAL = listOf("video/*", "image/*")
private val PICTURES = listOf("image/*")
private val AUDIO = listOf("audio/*")
private val FILM = listOf("video/*")

/** What the file picker's next result is used for. */
private class Pickers(
    val clips: () -> Unit,
    val sound: () -> Unit,
    val soundFromVideo: () -> Unit,
    val allSound: () -> Unit,
    val picture: () -> Unit,
    val replaceClip: () -> Unit,
    val replaceSound: () -> Unit,
)

@Composable
private fun rememberPickers(model: VideoModel): Pickers {
    val clips = rememberMultiPicker { model.addClips(it) }
    val sound = rememberPicker { model.addAudio(it) }
    val film = rememberPicker { model.addAudio(it) }
    val all = rememberPicker { model.replaceAllSound(it) }
    val picture = rememberPicker { model.addPicture(it) }
    val clip = rememberPicker { uri -> model.clip?.let { model.replaceClip(it.id, uri) } }
    val replace = rememberPicker { uri -> model.sound?.let { model.replaceSound(it.id, uri) } }
    return Pickers(
        { clips(VISUAL) }, { sound(AUDIO) }, { film(FILM) }, { all(AUDIO + FILM) }, { picture(PICTURES) },
        { clip(VISUAL) }, { replace(AUDIO + FILM) },
    )
}

@Composable
fun VideoScreen(onClose: () -> Unit) {
    val model: VideoModel = viewModel()
    androidx.compose.runtime.CompositionLocalProvider(
        com.mediastudio.app.studio.color.LocalDocumentColors provides { model.project.usedColors() },
    ) { VideoScreenContent(onClose) }
}

@Composable
private fun VideoScreenContent(onClose: () -> Unit) {
    val model: VideoModel = viewModel()
    val pickers = rememberPickers(model)
    LaunchedEffect(model) {
        val waiting = model.services.pendingVideo
        if (waiting != null) {
            model.services.pendingVideo = null
            model.addClips(listOf(waiting))
        }
    }
    if (model.committed.clips.isEmpty() && !model.canUndo && !model.canRedo) {
        VideoStart(model, onClose)
    } else VideoWorkspace(model, pickers, onClose)
}

@Composable
private fun VideoStart(model: VideoModel, onClose: () -> Unit) {
    Box(Modifier.fillMaxSize().background(Ui.Background)) {
        MediaBrowser(
            "New video", listOf(MediaKind.ALL, MediaKind.PHOTOS, MediaKind.VIDEOS), multiple = true,
            onPick = { model.addClips(it) }, onClose = onClose,
        )
        model.busy?.let { Busy(it) }
        model.message?.let { StartMessage(it) { model.message = null } }
    }
}

@Composable
private fun VideoWorkspace(model: VideoModel, pickers: Pickers, onClose: () -> Unit) {
    var leaving by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    var soundMenu by remember { mutableStateOf(false) }
    val playing by model.preview.playing.collectAsStateWithLifecycle()
    val problem by model.preview.problem.collectAsStateWithLifecycle()
    fun close() {
        if (model.changed) leaving = true else onClose()
    }
    // Decoders are shared with the rest of the device and are given back when the app is left.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { model.preview.suspendDecoders() }
    BackHandler {
        when {
            model.panel != null -> model.done()
            model.selected != null -> model.select(null)
            soundMenu -> soundMenu = false
            else -> close()
        }
    }
    Column(Modifier.fillMaxSize().background(Ui.Stage).imePadding()) {
        EditorTopBar(
            ::close, model.canUndo, model.canRedo, { model.undo() }, { model.redo() },
            { model.open(VideoPanel.EXPORT) }, model.busy == null && model.committed.clips.isNotEmpty(),
        ) {
            MoreMenu(videoMore(model, pickers) { info = true })
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            VideoStage(model, Modifier.fillMaxSize())
            model.busy?.let { Busy(it) }
            (model.message ?: problem)?.let { text ->
                Box(Modifier.align(Alignment.TopCenter).padding(10.dp)) {
                    Column(
                        Modifier.clip(Ui.Corner).background(Ui.Surface).padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Label(text, color = Ui.Red, size = 13)
                        if (model.message != null) AppButton("Dismiss", { model.message = null })
                    }
                }
            }
        }
        if (model.panel != VideoPanel.EXPORT) Transport(model, playing)
        // The area below the preview has one fixed height, so the preview does not move or change
        // size when a tool opens or closes. Its content is anchored to the bottom.
        val reserve = minOf(330, (LocalConfiguration.current.screenHeightDp * 0.46f).toInt())
        Column(Modifier.fillMaxWidth().heightIn(min = reserve.dp), verticalArrangement = Arrangement.Bottom) {
            // Tools that work with the timeline keep it on screen; the others need the room.
            val panel = model.panel
            if (panel == null || panel == VideoPanel.TRANSITION || panel == VideoPanel.ANIMATION) {
                Timeline(model, pickers.clips)
            }
            AnimatedContent(model.panel, label = "video panel") { shown ->
                if (shown != null) // Tools shown under the timeline are shorter; the heights depend only on the tool.
                    VideoPanelContent(
                        model, shown,
                        if (shown == VideoPanel.TRANSITION || shown == VideoPanel.ANIMATION) 184 else maxOf(120, reserve - 70),
                    )
                else VideoTools(model, pickers, soundMenu) { soundMenu = it }
            }
        }
    }
    model.reversing?.let { WorkingDialog(it) { model.cancelReverse() } }
    if (leaving) ConfirmDialog(
        "Leave without exporting?", "This video project will be lost. Your original files stay as they are.", "Leave",
        {
            leaving = false
            onClose()
        },
        { leaving = false },
    )
    if (info) VideoInfoDialog(model) { info = false }
}

@Composable
private fun Transport(model: VideoModel, playing: Boolean) {
    val position by model.preview.position.collectAsStateWithLifecycle()
    Row(
        Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(
            "${Format.duration(position / 1000)}.${(position / 100_000) % 10}",
            Modifier.weight(1f), size = 13, bold = true,
        )
        RoundButton(
            if (playing) R.drawable.ic_t_pause else R.drawable.ic_t_play, if (playing) "Pause" else "Play",
            { model.preview.toggle() }, model.project.durationUs > 0, filled = true,
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Label(Format.duration(model.project.durationUs / 1000), size = 13, color = Ui.Muted)
        }
    }
}

/** The toolbar that fits the current selection. */
@Composable
private fun VideoTools(model: VideoModel, pickers: Pickers, soundMenu: Boolean, showSound: (Boolean) -> Unit) {
    val clip = model.clip
    val overlay = model.overlay
    val sound = model.sound
    val any = model.project.clips.isNotEmpty()
    androidx.compose.runtime.LaunchedEffect(overlay?.id) { model.nudging = false }
    fun tool(icon: Int, label: String, enabled: Boolean = true, selected: Boolean = false, action: () -> Unit) =
        ToolEntry(icon, label, enabled, selected, action)
    fun panel(icon: Int, label: String, panel: VideoPanel, enabled: Boolean = true) =
        tool(icon, label, enabled) { model.open(panel) }
    when {
        clip != null -> {
            val video = clip.media.isVideo
            val index = model.project.clips.indexOfFirst { it.id == clip.id }
            ToolStrip(
                listOf(
                    tool(R.drawable.ic_t_split, "Split") { model.split() },
                    panel(R.drawable.ic_t_scissors, "Trim", VideoPanel.TRIM),
                    panel(R.drawable.ic_t_crop, "Crop", VideoPanel.FRAMING),
                    panel(R.drawable.ic_t_adjust, "Adjust", VideoPanel.ADJUST),
                    panel(R.drawable.ic_t_filters, "Filters", VideoPanel.FILTERS),
                    panel(R.drawable.ic_t_effects, "Effects", VideoPanel.EFFECTS),
                    panel(R.drawable.ic_t_animate, "Animation", VideoPanel.ANIMATION),
                    panel(R.drawable.ic_t_transition, "Transition", VideoPanel.TRANSITION, index > 0),
                    panel(R.drawable.ic_t_opacity, "Opacity", VideoPanel.OPACITY),
                    tool(R.drawable.ic_t_copy, "Duplicate") { model.duplicate() },
                    tool(R.drawable.ic_t_reverse, "Reverse", video, clip.reversedFrom != null) { model.reverse() },
                    tool(R.drawable.ic_t_extract, "Extract audio", video && clip.media.hasAudio && !clip.muted) {
                        model.extractAudio()
                    },
                    tool(R.drawable.ic_t_replace, "Replace") { pickers.replaceClip() },
                    tool(R.drawable.ic_t_left, "Move earlier", index > 0) { model.shift(-1) },
                    tool(R.drawable.ic_t_right, "Move later", index < model.project.clips.lastIndex) { model.shift(1) },
                    tool(R.drawable.ic_t_trash, "Delete") { model.delete() },
                ),
                onBack = { model.select(null) },
            )
        }
        overlay != null && model.nudging -> {
            NudgeBar("${model.nudgeStep.toInt()} units a step", model::nudge, model::nudgeEnd) { model.nudging = false }
        }
        overlay != null -> {
            val text = overlay.layer is TextLayer
            ToolStrip(
                listOfNotNull(
                    if (text) panel(R.drawable.ic_t_text, "Edit text", VideoPanel.TEXT) else null,
                    panel(R.drawable.ic_t_animate, "Animation", VideoPanel.ANIMATION),
                    panel(R.drawable.ic_t_duration, "Timing", VideoPanel.TIMING),
                    panel(R.drawable.ic_t_opacity, "Opacity", VideoPanel.OPACITY),
                    tool(R.drawable.ic_t_move, "Nudge", !overlay.layer.locked) { model.nudging = true },
                    if (text) null else tool(R.drawable.ic_t_flip, "Flip") { model.flipOverlay() },
                    tool(R.drawable.ic_t_copy, "Duplicate") { model.duplicate() },
                    tool(R.drawable.ic_t_layers, "Bring forward") { model.shift(1) },
                    tool(R.drawable.ic_t_down, "Send back") { model.shift(-1) },
                    tool(R.drawable.ic_t_trash, "Delete") { model.delete() },
                ),
                onBack = { model.select(null) },
            )
        }
        sound != null -> ToolStrip(
            listOf(
                tool(R.drawable.ic_t_split, "Split") { model.split() },
                panel(R.drawable.ic_t_scissors, "Trim", VideoPanel.TRIM),
                tool(R.drawable.ic_t_replace, "Replace") { pickers.replaceSound() },
                tool(R.drawable.ic_t_copy, "Duplicate") { model.duplicate() },
                tool(R.drawable.ic_t_trash, "Delete") { model.delete() },
            ),
            onBack = { model.select(null) },
        )
        soundMenu -> {
            ToolStrip(
                listOf(
                    tool(R.drawable.ic_t_music, "Add sound", any) { pickers.sound() },
                    tool(R.drawable.ic_t_extract, "From a video", any) { pickers.soundFromVideo() },
                    tool(R.drawable.ic_t_replace, "Replace all", any) { pickers.allSound() },
                ),
                onBack = { showSound(false) },
            )
        }
        else -> ToolStrip(
            listOf(
                tool(R.drawable.ic_t_plus, "Add clip") { pickers.clips() },
                tool(R.drawable.ic_t_scissors, "Edit clip", any) {
                    model.select(model.project.at(model.time)?.clip?.clip?.id)
                },
                tool(R.drawable.ic_t_music, "Audio", any) { showSound(true) },
                tool(R.drawable.ic_t_text, "Text", any) { model.addText() },
                panel(R.drawable.ic_t_sticker, "Stickers", VideoPanel.STICKERS, any),
                tool(R.drawable.ic_t_overlay, "Picture", any) { pickers.picture() },
                panel(R.drawable.ic_t_adjust, "Adjust", VideoPanel.ADJUST, any),
                panel(R.drawable.ic_t_filters, "Filters", VideoPanel.FILTERS, any),
                panel(R.drawable.ic_t_effects, "Effects", VideoPanel.EFFECTS, any),
                panel(R.drawable.ic_t_transition, "Transitions", VideoPanel.TRANSITION, model.project.clips.size > 1),
                panel(R.drawable.ic_t_palette, "Background", VideoPanel.BACKGROUND, any),
            ),
        )
    }
}

/** Facts about the project and the file behind the selected item. */
@Composable
private fun VideoInfoDialog(model: VideoModel, onClose: () -> Unit) {
    val context = LocalContext.current
    val project = model.committed
    val uri = model.clip?.media?.uri ?: model.sound?.uri ?: project.clips.firstOrNull()?.media?.uri
    val sections by produceState<List<InfoSection>?>(null, project, uri) {
        val result = ArrayList<InfoSection>()
        val (w, h) = project.size(model.exportSettings.shortSide)
        result.add(
            InfoSection(
                "Project",
                listOf(
                    "Length" to Format.duration(project.durationUs / 1000),
                    "Clips" to "${project.clips.size}",
                    "Added items" to "${project.overlays.size}",
                    "Added sounds" to "${project.audio.size}",
                    "Export size" to "$w × $h",
                ),
            )
        )
        if (uri != null) {
            try {
                result.addAll(MediaInspector.inspect(context, SourceFiles.describe(context, Uri.parse(uri))))
            } catch (e: MediaException) {
                result.add(InfoSection("Source file", listOf("Details" to (e.message ?: "Not available"))))
            }
        }
        value = result
    }
    InfoDialog("Information", sections, onClose)
}

/** Tools kept off the toolbar: they apply to whatever is selected, or to the whole video. */
private fun videoMore(model: VideoModel, pickers: Pickers, info: () -> Unit): List<ToolEntry> {
    val clip = model.clip
    val sound = model.sound
    val any = model.project.clips.isNotEmpty()
    val silenced = any && model.project.clips.all { it.muted }
    return buildList {
        if (clip != null) {
            add(ToolEntry(R.drawable.ic_t_speed, "Speed", clip.media.isVideo) { model.open(VideoPanel.SPEED) })
            add(ToolEntry(R.drawable.ic_t_volume, "Volume", clip.media.hasAudio) { model.open(VideoPanel.VOLUME) })
        }
        if (sound != null) {
            add(ToolEntry(R.drawable.ic_t_volume, "Volume & fades") { model.open(VideoPanel.VOLUME) })
            add(ToolEntry(R.drawable.ic_t_speed, "Speed") { model.open(VideoPanel.SPEED) })
        }
        add(ToolEntry(R.drawable.ic_t_beat, "Beat marker", any) { model.open(VideoPanel.BEATS) })
        add(ToolEntry(R.drawable.ic_t_ratio, "Video shape and size", any) { model.open(VideoPanel.RATIO) })
        add(ToolEntry(R.drawable.ic_t_volume, if (silenced) "Unmute all clips" else "Mute all clips", any, silenced) {
            model.muteAll(!silenced)
        })
        add(ToolEntry(R.drawable.ic_t_grid, if (Snapping.enabled) "Snapping guides: on" else "Snapping guides: off",
            true, Snapping.enabled) { Snapping.updateEnabled(!Snapping.enabled) })
        add(ToolEntry(R.drawable.ic_t_move, if (Snapping.distances) "Distances: shown" else "Distances: hidden",
            true, Snapping.distances) { Snapping.updateDistances(!Snapping.distances) })
        add(ToolEntry(R.drawable.ic_t_info, "Video information") { info() })
    }
}
