package com.mediastudio.app.studio.video

import androidx.compose.animation.core.animateFloat

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Ui
import androidx.compose.ui.Modifier
import com.mediastudio.app.ui.TrimBar
import com.mediastudio.app.ui.OptionChips
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.mediastudio.app.R
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.graphics.Bitmap
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.pointer.pointerInput
import com.mediastudio.app.studio.Chip
import com.mediastudio.app.studio.ChipRow
import com.mediastudio.app.studio.gradeIcon
import com.mediastudio.app.ui.ChoiceTiles
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.EditorIcon
import com.mediastudio.app.ui.IconBadge
import com.mediastudio.app.studio.ColorPicker
import com.mediastudio.app.studio.Dial
import com.mediastudio.app.studio.EditorPanel
import com.mediastudio.app.studio.FxExtras
import com.mediastudio.app.studio.ExportPanel
import com.mediastudio.app.studio.StickerShelf
import com.mediastudio.app.studio.TextControls
import com.mediastudio.app.studio.photo.Thumbnail
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.audio.MIX_OUTPUTS
import com.mediastudio.core.Format
import com.mediastudio.image.CropMath
import com.mediastudio.image.Region
import com.mediastudio.image.studio.Effect
import com.mediastudio.image.studio.EffectUse
import com.mediastudio.image.studio.Filters
import com.mediastudio.image.studio.GRADE_CONTROLS
import com.mediastudio.image.studio.Grade
import com.mediastudio.image.studio.ImageTreatment
import com.mediastudio.image.studio.Look
import com.mediastudio.image.studio.TextLayer
import com.mediastudio.image.studio.Treatments
import com.mediastudio.video.Dither
import com.mediastudio.video.VideoQuality
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import com.mediastudio.video.timeline.AnimKind
import com.mediastudio.video.timeline.Loop
import com.mediastudio.video.timeline.LoopKind
import com.mediastudio.video.timeline.Animation
import com.mediastudio.video.timeline.Aspect
import com.mediastudio.video.timeline.AudioClip
import com.mediastudio.video.timeline.Clip
import com.mediastudio.video.timeline.Fit
import com.mediastudio.video.timeline.Framing
import com.mediastudio.video.timeline.Overlay
import com.mediastudio.video.timeline.Transition
import com.mediastudio.video.timeline.TransitionType
import com.mediastudio.video.timeline.VideoProject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

private fun seconds(us: Long): String = String.format(java.util.Locale.US, "%.1f s", us / 1_000_000.0)

private fun clock(us: Long): String = "${Format.duration(us / 1000)}.${(us / 100_000) % 10}"

@Composable
fun VideoPanelContent(model: VideoModel, panel: VideoPanel, room: Int = 300) {
    if (panel == VideoPanel.EXPORT) {
        VideoExport(model)
        return
    }
    val cancel: (() -> Unit) = { model.cancel() }
    // The panel never needs more than the fixed area it is given.
    val height = room
    EditorPanel(panel.title, { model.done() }, cancel, maxHeight = height, scroll = panel != VideoPanel.STICKERS) {
        when (panel) {
            VideoPanel.TRIM -> TrimControls(model)
            VideoPanel.SPEED -> SpeedControls(model)
            VideoPanel.VOLUME -> VolumeControls(model)
            VideoPanel.FRAMING -> FramingControls(model)
            VideoPanel.ADJUST -> AdjustControls(model)
            VideoPanel.FILTERS -> FilterControls(model)
            VideoPanel.EFFECTS -> EffectControls(model)
            VideoPanel.ANIMATION -> AnimationControls(model)
            VideoPanel.TRANSITION -> TransitionControls(model)
            VideoPanel.TEXT -> {
                val overlay = model.overlay
                val layer = overlay?.layer as? TextLayer
                if (overlay == null || layer == null) Hint("Select a text to edit it.")
                else TextControls(
                    layer, model.measure.typefaces,
                    { next -> model.adjust { it.update(overlay.copy(layer = next)) } },
                    { model.commit() },
                )
            }
            VideoPanel.STICKERS -> StickerShelf { model.addSticker(it) }
            VideoPanel.TIMING -> TimingControls(model)
            VideoPanel.OPACITY -> OpacityControls(model)
            VideoPanel.RATIO -> RatioControls(model)
            VideoPanel.BACKGROUND -> {
                Hint("Shown around pictures that do not fill the frame.")
                ColorPicker(
                    model.project.background,
                    { color -> model.adjust { it.copy(background = color or 0xFF000000.toInt()) } },
                    { model.commit() },
                )
            }
            VideoPanel.SOUND_FX -> Unit
            VideoPanel.BEATS -> BeatControls(model)
            VideoPanel.EXPORT -> Unit
        }
    }
}

/** Changes the selected clip; the change is shown until [VideoModel.commit]. */
private fun VideoModel.change(change: (Clip) -> Clip) {
    val current = clip ?: return
    adjust { it.update(change(current)) }
}

private fun VideoModel.set(change: (Clip) -> Clip) {
    change(change)
    commit()
}

private fun VideoModel.changeSound(change: (AudioClip) -> AudioClip) {
    val current = sound ?: return
    adjust { it.update(change(current)) }
}

private fun VideoModel.changeOverlay(change: (Overlay) -> Overlay) {
    val current = overlay ?: return
    adjust { it.update(change(current)) }
}

@Composable
private fun TrimControls(model: VideoModel) {
    val clip = model.clip
    val sound = model.sound
    if (clip != null) {
        if (!clip.media.isVideo) {
            val length = (clip.outUs - clip.inUs) / 1_000_000f
            SliderRow(
                "Length", length.coerceAtMost(30f),
                { v -> model.adjust { it.trim(clip.id, 0, (v * 1_000_000).toLong()) } },
                0.2f..30f, seconds(clip.outUs - clip.inUs), onDone = { model.commit() },
            )
            return
        }
        val total = max(1f, clip.media.durationUs / 1_000_000f)
        val frame = 1_000_000L / 30
        val strip = com.mediastudio.app.ui.rememberFilmstrip(
            model.services.videoTools, android.net.Uri.parse(clip.media.uri), total,
        )
        com.mediastudio.app.ui.TrimBar(
            length = total, start = clip.inUs / 1_000_000f, end = clip.outUs / 1_000_000f,
            onChange = { s, e ->
                model.adjust {
                    it.trim(clip.id, (s * 1_000_000).toLong(), max((e * 1_000_000).toLong(), (s * 1_000_000).toLong() + VideoProject.MIN_CLIP_US))
                }
                model.preview.seek(model.project.placed(clip.id)?.let { it.startUs + it.overlapUs + 1000 } ?: 0)
            },
            thumbs = strip, minLength = VideoProject.MIN_CLIP_US / 1_000_000f, onDone = { model.commit() },
        )
        ActionRow(
            GridAction(R.drawable.ic_t_left, "−1 frame") { model.adjust { it.trim(clip.id, max(0L, clip.inUs - frame), clip.outUs) }; model.commit() },
            GridAction(R.drawable.ic_t_right, "+1 frame") { model.adjust { it.trim(clip.id, min(clip.inUs + frame, clip.outUs - VideoProject.MIN_CLIP_US), clip.outUs) }; model.commit() },
        )
        Hint("Kept: ${clock(clip.durationUs)}. The file itself is not changed.")
    } else if (sound != null) {
        val total = max(1f, sound.sourceUs / 1_000_000f)
        val outline = com.mediastudio.app.ui.rememberSoundOutline(android.net.Uri.parse(sound.uri), sound.sourceUs)
        com.mediastudio.app.ui.TrimBar(
            length = total, start = sound.inUs / 1_000_000f, end = sound.outUs / 1_000_000f,
            onChange = { s, e ->
                model.changeSound {
                    val inUs = (s * 1_000_000).toLong().coerceAtLeast(0)
                    it.copy(inUs = inUs, outUs = max((e * 1_000_000).toLong(), inUs + VideoProject.MIN_CLIP_US).coerceAtMost(max(it.sourceUs, inUs + VideoProject.MIN_CLIP_US)))
                }
            },
            wave = outline, minLength = VideoProject.MIN_CLIP_US / 1_000_000f, onDone = { model.commit() },
        )
        Hint("Kept: ${clock(sound.outUs - sound.inUs)}. The file itself is not changed.")
    }
}

@Composable
private fun Nudge(earlier: () -> Unit, later: () -> Unit) {
    ActionRow(GridAction(R.drawable.ic_t_left, "−1 frame") { earlier() }, GridAction(R.drawable.ic_t_right, "+1 frame") { later() })
}

private val SPEEDS = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f, 3f, 4f, 8f)

@Composable
private fun SpeedControls(model: VideoModel) {
    val clip = model.clip
    val sound = model.sound
    val speed = clip?.speed ?: sound?.speed ?: run {
        Hint("Select a video clip or sound.")
        return
    }
    if (clip != null && !clip.media.isVideo) {
        Hint("A still picture has no speed. Change its length with Trim.")
        return
    }
    fun apply(value: Float) {
        val v = value.coerceIn(VideoProject.MIN_SPEED, VideoProject.MAX_SPEED)
        if (clip != null) model.change { it.copy(speed = v) } else model.changeSound { it.copy(speed = v) }
    }
    ChipRow(SPEEDS, SPEEDS.firstOrNull { abs(it - speed) < 0.001f }, { "${trimZeros(it)}×" }) {
        apply(it)
        model.commit()
    }
    // A logarithmic slider gives slow and fast speeds equal room.
    val low = ln(VideoProject.MIN_SPEED)
    val high = ln(VideoProject.MAX_SPEED)
    SliderRow(
        "Speed", (ln(speed) - low) / (high - low),
        { v -> apply((Math.E.toFloat().pow(low + v * (high - low)) * 20).roundToInt() / 20f) },
        text = "${trimZeros(speed)}×", onDone = { model.commit() },
    )
    ToggleRow("Keep voices at their normal pitch", clip?.keepPitch ?: sound!!.keepPitch, { keep ->
        if (clip != null) model.change { it.copy(keepPitch = keep) }
        else model.changeSound { it.copy(keepPitch = keep) }
        model.commit()
    })
    Hint("New length: ${clock(clip?.durationUs ?: sound!!.durationUs)}")
}

@Composable
private fun VolumeControls(model: VideoModel) {
    val clip = model.clip
    val sound = model.sound
    if (clip != null) {
        if (!clip.media.hasAudio) {
            Hint("This clip has no sound of its own.")
            return
        }
        SliderRow(
            "Volume", clip.volume, { v -> model.change { it.copy(volume = v, muted = false) } }, 0f..2f,
            onDone = { model.commit() },
        )
        ToggleRow("Mute", clip.muted, { m -> model.set { it.copy(muted = m) } })
        ActionRow(GridAction(R.drawable.ic_t_copy, "Same for all clips") {
            model.edit { p -> p.copy(clips = p.clips.map { it.copy(volume = clip.volume, muted = clip.muted) }) }
        })
    } else if (sound != null) {
        SliderRow(
            "Volume", sound.volume, { v -> model.changeSound { it.copy(volume = v, muted = false) } }, 0f..2f,
            onDone = { model.commit() },
        )
        ToggleRow("Mute", sound.muted, { m ->
            model.changeSound { it.copy(muted = m) }
            model.commit()
        })
        val most = min(8f, sound.durationUs / 1_000_000f).coerceAtLeast(0.1f)
        SliderRow(
            "Fade in", (sound.fadeInUs / 1_000_000f).coerceAtMost(most),
            { v -> model.changeSound { it.copy(fadeInUs = (v * 1_000_000).toLong()) } },
            0f..most, seconds(sound.fadeInUs), onDone = { model.commit() },
        )
        SliderRow(
            "Fade out", (sound.fadeOutUs / 1_000_000f).coerceAtMost(most),
            { v -> model.changeSound { it.copy(fadeOutUs = (v * 1_000_000).toLong()) } },
            0f..most, seconds(sound.fadeOutUs), onDone = { model.commit() },
        )
    } else Hint("Select a clip or sound.")
}

private val SHAPES = listOf("Whole" to null, "1:1" to 1f, "4:5" to 0.8f, "9:16" to 9f / 16, "16:9" to 16f / 9, "4:3" to 4f / 3)

@Composable
private fun FramingControls(model: VideoModel) {
    val clip = model.clip ?: run {
        Hint("Select a clip.")
        return
    }
    val f = clip.framing
    var cropping by remember { mutableStateOf(false) }
    fun set(next: Framing) = model.change { it.copy(framing = next) }
    ChipRow(listOf(false, true), cropping, { if (it) "Crop" else "Position" }) { cropping = it }
    if (cropping) {
        CropBox(model, clip.media.uri, clip.media.width, clip.media.height, f.crop) { set(f.copy(crop = it)) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            SHAPES.forEach { (label, ratio) ->
                val crop = ratio?.let { CropMath.centred(it, clip.media.width, clip.media.height) } ?: Region.FULL
                LibraryTile(label, f.crop == crop, Modifier.weight(1f), { set(f.copy(crop = crop)) }) {
                    ShapeSample(ratio, f.crop == crop)
                }
            }
        }
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconAction(R.drawable.ic_t_rotate, "Turn 90°", Modifier.weight(1f)) {
                var next = f.rotation + 90f
                if (next > 180f) next -= 360f
                set(f.copy(rotation = next))
            }
            IconAction(R.drawable.ic_t_flip, "Mirror", Modifier.weight(1f), f.flipX) { set(f.copy(flipX = !f.flipX)) }
            IconAction(R.drawable.ic_t_flipv, "Upside down", Modifier.weight(1f), f.flipY) { set(f.copy(flipY = !f.flipY)) }
            IconAction(R.drawable.ic_t_reset, "Reset", Modifier.weight(1f)) { set(Framing()) }
        }
        ChipRow(Fit.entries, f.fit, { it.label }) { set(f.copy(fit = it, scale = 1f, x = 0f, y = 0f)) }
        Dial("Size", f.scale, 0.2f..5f, 1f, { set(f.copy(scale = it)) }, {}, "${(f.scale * 100).roundToInt()}%")
        Dial("Across", f.x, -1f..1f, 0f, { set(f.copy(x = it)) }, {})
        Dial("Down", f.y, -1f..1f, 0f, { set(f.copy(y = it)) }, {})
        Dial("Angle", f.rotation, -180f..180f, 0f, { set(f.copy(rotation = it)) }, {}, "${f.rotation.roundToInt()}°")
        Hint("You can also drag and pinch the video.")
    }
    ActionRow(GridAction(R.drawable.ic_t_copy, "Same for all clips") {
        val framing = clip.framing
        model.edit { p -> p.copy(clips = p.clips.map { it.copy(framing = framing.copy(crop = it.framing.crop)) }) }
    })
}

/** Shows the clip without colour changes while pressed. */
@Composable
private fun HoldToCompare(model: VideoModel) {
    var held by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { if (held) model.compare(false) } }
    Box(
        Modifier.clip(Ui.Pill).background(if (held) Ui.AccentFill else Ui.Raised).pointerInput(model) {
            awaitEachGesture {
                awaitFirstDown().consume()
                held = true
                model.compare(true)
                do {
                    val event = awaitPointerEvent()
                    event.changes.forEach { it.consume() }
                } while (event.changes.any { it.pressed })
                held = false
                model.compare(false)
            }
        }.size(44.dp).semantics { contentDescription = "Hold to see the original" },
        contentAlignment = Alignment.Center,
    ) {
        Icon(R.drawable.ic_t_eye, null, size = 22, color = if (held) Color.White else Ui.Text)
    }
}

/** Copies the selected clip's colours and effect to every clip. */
@Composable
private fun LookFooter(model: VideoModel, clip: Clip) {
    Buttons {
        HoldToCompare(model)
        if (model.project.clips.size > 1) IconAction(R.drawable.ic_t_copy, "All clips", Modifier.width(84.dp)) {
            model.edit { p -> p.copy(clips = p.clips.map { it.copy(look = clip.look, effect = clip.effect) }) }
        }
    }
}

@Composable
private fun AdjustControls(model: VideoModel) {
    val clip = model.clip ?: return
    var index by remember { mutableStateOf(0) }
    val control = GRADE_CONTROLS[index]
    ChoiceTiles(GRADE_CONTROLS.indices.toList(), index, { GRADE_CONTROLS[it].label }, { index = it }) { i, chosen ->
        EditorIcon(gradeIcon(GRADE_CONTROLS[i].label), 26, selected = chosen)
    }
    val grade = clip.look.grade
    Dial(
        control.label, control.read(grade), control.min..1f, 0f,
        { v -> model.change { it.copy(look = it.look.copy(grade = control.write(grade, v))) } },
        { model.commit() },
    )
    if (!grade.isNeutral) ActionRow(GridAction(R.drawable.ic_t_reset, "Reset adjustments") {
        model.set { it.copy(look = it.look.copy(grade = Grade())) }
    })
    LookFooter(model, clip)
}

@Composable
private fun FilterControls(model: VideoModel) {
    val clip = model.clip ?: return
    val look = clip.look
    val shown = Filters.all
    val row = rememberLazyListState(maxOf(0, shown.indexOfFirst { it.id == look.filterId } - 1))
    val scope = rememberCoroutineScope()
    val group by remember { derivedStateOf { shown.getOrNull(row.firstVisibleItemIndex)?.group } }
    ChipRow(shown.map { it.group }.distinct(), group, { it }) { chosen ->
        scope.launch { row.animateScrollToItem(shown.indexOfFirst { it.group == chosen }.coerceAtLeast(0)) }
    }
    val base by produceState<Bitmap?>(null, clip.media.uri, clip.inUs) {
        // The timeline's own pictures serve as the samples.
        var picture: Bitmap? = null
        var tries = 0
        while (picture == null && tries++ < 40) {
            picture = model.art.picture(clip.media, clip.inUs)
            if (picture == null) kotlinx.coroutines.delay(100)
        }
        value = picture
    }
    LazyRow(Modifier.fillMaxWidth(), state = row, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(shown, key = { it.id }) { filter ->
            val sample = base
            val thumb by produceState<Bitmap?>(null, sample, filter.id) {
                if (sample != null) value = withContext(Dispatchers.Default) {
                    Treatments.apply(
                        sample.copy(Bitmap.Config.ARGB_8888, false),
                        ImageTreatment(look = Look(filterId = filter.id)),
                    )
                }
            }
            Thumbnail(thumb, filter.label, look.filterId == filter.id) {
                // Filters are one choice: this replaces the last one, and tapping it again clears it.
                val clear = filter.id == "none" || look.filterId == filter.id
                model.set { it.copy(look = it.look.copy(filterId = if (clear) "none" else filter.id)) }
            }
        }
    }
    if (look.filterId != "none") {
        SliderRow(
            "Strength", look.amount, { v -> model.change { it.copy(look = it.look.copy(amount = v)) } },
            onDone = { model.commit() },
        )
    }
    LookFooter(model, clip)
}

@Composable
private fun EffectControls(model: VideoModel) {
    val clip = model.clip ?: return
    val use = clip.effect
    var group by remember { mutableStateOf(use?.effect?.group ?: Effect.entries.first().group) }
    ChipRow(Effect.entries.map { it.group }.distinct(), group, { it }) { group = it }
    val base by produceState<Bitmap?>(null, clip.media.uri, clip.inUs) {
        var tries = 0
        while (value == null && tries++ < 40) {
            value = model.art.picture(clip.media, clip.inUs)
            if (value == null) kotlinx.coroutines.delay(100)
        }
    }
    LazyRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Thumbnail(base, "None", use == null) { model.set { it.copy(effect = null) } } }
        items(Effect.entries.filter { it.group == group }, key = { it.name }) { effect ->
            val sample = base
            val thumb by produceState<Bitmap?>(null, sample, effect) {
                if (sample != null) value = withContext(Dispatchers.Default) {
                    Treatments.apply(
                        sample.copy(Bitmap.Config.ARGB_8888, false),
                        ImageTreatment(effects = listOf(EffectUse(effect))),
                    )
                }
            }
            Thumbnail(thumb, effect.label, use?.effect == effect) {
                // One effect at a time: this replaces the last one, and tapping it again clears it.
                model.set { it.copy(effect = if (use?.effect == effect) null else EffectUse(effect, effect.defaultAmount)) }
            }
        }
    }
    if (use != null) SliderRow(
        use.effect.label, use.amount, { v -> model.change { it.copy(effect = use.copy(amount = v)) } },
        onDone = { model.commit() },
    )
    if (use != null) FxExtras(use, { next -> model.change { it.copy(effect = next) } }) { model.commit() }
    LookFooter(model, clip)
}

@Composable
private fun AnimationControls(model: VideoModel) {
    val clip = model.clip
    val overlay = model.overlay
    if (clip == null && overlay == null) {
        Hint("Select a clip or an item on top of the video.")
        return
    }
    var leaving by remember { mutableStateOf(false) }
    var always by remember { mutableStateOf(false) }
    ChipRow(listOf(0, 1, 2), if (always) 2 else if (leaving) 1 else 0, { listOf("In", "Out", "Always")[it] }) {
        always = it == 2
        leaving = it == 1
    }
    if (always) {
        LoopControls(model)
        return
    }
    val current = if (leaving) clip?.animOut ?: overlay!!.animOut else clip?.animIn ?: overlay!!.animIn
    fun apply(next: Animation) {
        if (clip != null) model.change { if (leaving) it.copy(animOut = next) else it.copy(animIn = next) }
        else model.changeOverlay { if (leaving) it.copy(animOut = next) else it.copy(animIn = next) }
    }
    fun play() {
        val start = clip?.let { model.project.placed(it.id)?.startUs } ?: overlay?.startUs ?: 0
        val end = clip?.let { model.project.placed(it.id)?.endUs } ?: overlay?.endUs ?: 0
        model.playFrom(if (leaving) max(start, end - current.durationUs - 700_000) else start)
    }
    val sampleClock = rememberLoop()
    TileGrid(AnimKind.entries, 4) { kind, place ->
        LibraryTile(kind.label, current.kind == kind, place, {
            apply(current.copy(kind = kind))
            model.commit()
            if (kind != AnimKind.NONE) play()
        }) { AnimationSample(kind, leaving, sampleClock) }
    }
    if (current.kind != AnimKind.NONE) {
        SliderRow(
            "Duration", current.durationUs / 1_000_000f,
            { v -> apply(current.copy(durationUs = (v * 1_000_000).toLong())) },
            0.1f..3f, seconds(current.durationUs), onDone = { model.commit() },
        )
        ActionRow(GridAction(R.drawable.ic_t_play, "Play it") { play() })
    }
}

/** Movements that keep going for as long as the clip or item is on screen. */
@Composable
private fun LoopControls(model: VideoModel) {
    val clip = model.clip
    val overlay = model.overlay
    val current = clip?.loop ?: overlay?.loop ?: return
    fun apply(next: Loop) {
        if (clip != null) model.change { it.copy(loop = next) } else model.changeOverlay { it.copy(loop = next) }
    }
    fun play() {
        val start = clip?.let { model.project.placed(it.id)?.startUs } ?: overlay?.startUs ?: 0
        model.playFrom(start)
    }
    val sampleClock = rememberInfiniteTransition(label = "loops").animateFloat(
        0f, 6f, infiniteRepeatable(tween(6000, easing = LinearEasing), RepeatMode.Restart), label = "loopClock",
    )
    TileGrid(LoopKind.entries, 4) { kind, place ->
        LibraryTile(kind.label, current.kind == kind, place, {
            apply(current.copy(kind = kind))
            model.commit()
            if (kind != LoopKind.NONE) play()
        }) { LoopSample(kind, sampleClock) }
    }
    if (current.kind != LoopKind.NONE) {
        SliderRow(
            "Speed", current.speed, { v -> apply(current.copy(speed = v)) },
            0.2f..4f, String.format("%.1fx", current.speed), onDone = { model.commit() },
        )
        ActionRow(GridAction(R.drawable.ic_t_play, "Play it") { play() })
    }
}

@Composable
private fun TransitionControls(model: VideoModel) {
    val clip = model.clip ?: return
    val placed = model.project.placed(clip.id) ?: return
    if (placed.index == 0) {
        Hint("Select a later clip: a transition leads into a clip from the one before.")
        return
    }
    val current = clip.transition
    fun play() {
        val p = model.committed.placed(clip.id) ?: return
        model.playFrom(max(0, p.startUs - 700_000))
    }
    Hint("Into clip ${placed.index + 1} from clip ${placed.index}.")
    val sampleClock = rememberLoop()
    TileGrid(listOf<TransitionType?>(null) + TransitionType.entries, 4) { type, place ->
        LibraryTile(type?.label ?: "None", current?.type == type, place, {
            if (type == null) model.edit { it.setTransition(clip.id, null) }
            else {
                model.edit { it.setTransition(clip.id, Transition(type, current?.durationUs ?: 600_000)) }
                play()
            }
        }) { TransitionSample(type, sampleClock) }
    }
    if (current != null) {
        SliderRow(
            "Duration", current.durationUs / 1_000_000f,
            { v -> model.adjust { it.setTransition(clip.id, current.copy(durationUs = (v * 1_000_000).toLong())) } },
            0.2f..2.5f, seconds(placed.overlapUs), onDone = { model.commit() },
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconAction(R.drawable.ic_t_play, "Play it", Modifier.weight(1f)) { play() }
            IconAction(R.drawable.ic_t_copy, "Use at every cut", Modifier.weight(1f)) {
                model.edit { it.setTransition(clip.id, current, everywhere = true) }
            }
        }
    }
}

/**
 * When an item on top of the video is shown: a window on the whole length which can be dragged or
 * stretched, common lengths in one row, and fine steps for the start and the length.
 */
@Composable
private fun TimingControls(model: VideoModel) {
    val overlay = model.overlay ?: run {
        Hint("Select an item on top of the video.")
        return
    }
    val end = model.project.durationUs
    val total = max(0.1f, end / 1_000_000f)
    val start = (overlay.startUs / 1_000_000f).coerceIn(0f, total)
    val stop = (overlay.endUs / 1_000_000f).coerceIn(start, total)
    val length = stop - start
    val shortest = VideoProject.MIN_CLIP_US / 1_000_000f

    /** Moves the item so that it starts at [from] and lasts [lasting], staying inside the video. */
    fun place(from: Float, lasting: Float) {
        val span = lasting.coerceIn(shortest, total)
        val begin = from.coerceIn(0f, total - span)
        model.edit {
            it.timeOverlay(overlay.id, (begin * 1_000_000).toLong(), ((begin + span) * 1_000_000).toLong())
        }
        model.preview.seek((begin * 1_000_000).toLong())
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Hint("Starts ${clock(overlay.startUs)}")
        Label("Shows for ${tenths(length)}", size = 13, bold = true)
        Hint("Ends ${clock(overlay.endUs)}")
    }
    TrimBar(
        total, start, stop,
        { a, b ->
            model.adjust { it.timeOverlay(overlay.id, (a * 1_000_000).toLong(), (b * 1_000_000).toLong()) }
            model.preview.seek((a * 1_000_000).toLong())
        },
        minLength = shortest, onDone = { model.commit() },
    )
    val presets = listOf(1f, 2f, 3f, 5f, 10f).filter { it < total } + total
    OptionChips(
        presets.map { LengthChoice(it) }, presets.firstOrNull { abs(it - length) < 0.05f }?.let { LengthChoice(it) } ?: LengthChoice(-1f),
        { place(start, it.seconds) }, { if (it.seconds == total) "All" else "${it.seconds.toInt()}s" },
    )
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stepper("Start", tenths(start), Modifier.weight(1f), { place(start - 0.1f, length) }, { place(start + 0.1f, length) })
        Stepper("Length", tenths(length), Modifier.weight(1f), { place(start, length - 0.1f) }, { place(start, length + 0.1f) })
    }
}

private data class LengthChoice(val seconds: Float)

private fun tenths(seconds: Float) = String.format(java.util.Locale.US, "%.1f s", seconds)

/** A value with a step down and a step up on either side of it. */
@Composable
private fun Stepper(name: String, value: String, modifier: Modifier, down: () -> Unit, up: () -> Unit) {
    Row(
        modifier.clip(Ui.Corner).background(Ui.Raised).padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(38.dp).clip(Ui.Pill).clickable(role = Role.Button, onClickLabel = "$name earlier or shorter", onClick = down),
            contentAlignment = Alignment.Center,
        ) { Label("−", size = 20) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Label(name, size = 10, color = Ui.Muted)
            Label(value, size = 13, bold = true, maxLines = 1)
        }
        Box(
            Modifier.size(38.dp).clip(Ui.Pill).clickable(role = Role.Button, onClickLabel = "$name later or longer", onClick = up),
            contentAlignment = Alignment.Center,
        ) { Label("+", size = 20) }
    }
}

@Composable
private fun OpacityControls(model: VideoModel) {
    val clip = model.clip
    val overlay = model.overlay
    val value = clip?.opacity ?: overlay?.layer?.opacity ?: return
    SliderRow(
        "Opacity", value,
        { v ->
            if (clip != null) model.change { it.copy(opacity = v) }
            else model.changeOverlay { it.copy(layer = it.layer.update(opacity = v)) }
        },
        onDone = { model.commit() },
    )
}

@Composable
private fun RatioControls(model: VideoModel) {
    val project = model.project
    val selected = Aspect.entries.firstOrNull {
        it != Aspect.ORIGINAL && it.width * project.aspectHeight == it.height * project.aspectWidth
    }
    ChoiceTiles(Aspect.entries.toList(), selected, { it.label }, { aspect ->
        if (aspect != Aspect.ORIGINAL) model.edit { it.reshape(aspect.width, aspect.height) }
        else {
            val media = project.clips.firstOrNull()?.media
            if (media != null && media.width > 0 && media.height > 0) {
                model.edit { it.reshape(media.width, media.height) }
            }
        }
    }) { aspect, chosen ->
        ShapeSample(if (aspect == Aspect.ORIGINAL) null else aspect.width.toFloat() / aspect.height, chosen)
    }
    Hint("Pictures keep their shape. Use Position to fill the new frame.")
    ActionRow(
        GridAction(R.drawable.ic_t_original, "Fit all clips") {
            model.edit { p -> p.copy(clips = p.clips.map { it.copy(framing = it.framing.copy(fit = Fit.FIT, scale = 1f, x = 0f, y = 0f)) }) }
        },
        GridAction(R.drawable.ic_t_stretch, "Fill with all clips") {
            model.edit { p -> p.copy(clips = p.clips.map { it.copy(framing = it.framing.copy(fit = Fit.FILL, scale = 1f, x = 0f, y = 0f)) }) }
        },
    )
}

private val SIZES = listOf(480, 720, 1080, 1440, 2160)
private val RATES = listOf(24, 25, 30, 50, 60)

@Composable
private fun VideoExport(model: VideoModel) {
    ExportPanel(
        model.services, VideoModel.TOOL, { model.done() },
        button = "Export ${model.exportKind.label.lowercase()}",
        enabled = model.project.clips.isNotEmpty(),
        onExport = { model.export() },
    ) {
        ChipRow(ExportKind.entries, model.exportKind, { it.label }) { model.exportKind = it }
        val settings = model.exportSettings
        when (model.exportKind) {
            ExportKind.VIDEO -> {
                Choice("Resolution", SIZES, settings.shortSide, { model.exportSettings = settings.copy(shortSide = it) }, { "${it}p" })
                Choice("Frames per second", RATES, settings.fps, { model.exportSettings = settings.copy(fps = it) }, { "$it" })
                Choice("Quality", VideoQuality.entries, settings.quality, { model.exportSettings = settings.copy(quality = it) }, { it.label })
                ToggleRow("HEVC (smaller files, newer players)", settings.hevc, {
                    model.exportSettings = settings.copy(hevc = it)
                })
                TextInput(
                    "Target size in MB (optional)", model.targetMegabytes, { model.targetMegabytes = it },
                    numbersOnly = true, placeholder = "Leave empty to use quality",
                )
                val (w, h) = model.project.size(settings.shortSide)
                Hint("$w × $h · about ${Format.bytes(model.estimate())}")
            }
            ExportKind.GIF -> {
                Choice("Width", listOf(240, 360, 480, 640, 800), model.gifWidth, { model.gifWidth = it }, { "$it px" })
                Choice("Frames per second", listOf(8, 10, 12, 15, 20, 25), model.gifFps, { model.gifFps = it }, { "$it" })
                Choice("Dithering", Dither.entries, model.gifDither, { model.gifDither = it }, { it.label })
                ToggleRow("Play in a loop", model.gifLoop, { model.gifLoop = it })
                Hint("GIFs have no sound and grow quickly with length.")
            }
            ExportKind.FRAME -> {
                Choice("Resolution", SIZES, model.frameSide, { model.frameSide = it }, { "${it}p" })
                Hint("Saves the picture at ${clock(model.exportTime)} as a PNG.")
            }
            ExportKind.SOUND -> {
                Choice("Format", MIX_OUTPUTS, model.soundFormat, { model.soundFormat = it }, { it.label })
                Hint("The mix of all clips and added sound, without the picture.")
            }
        }
    }
}

/** Marking the music's beats in the video: tap on the beat, import marks, and cut the clips to them. */
@Composable
private fun BeatControls(model: VideoModel) {
    val haptic = androidx.compose.ui.platform.LocalHapticFeedback.current
    val playing by model.preview.playing.collectAsState()
    val beats = model.beats
    var every by remember { mutableStateOf(1) }
    val import = com.mediastudio.app.studio.rememberPicker { model.importBeats(it) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.size(84.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Ui.Accent)
                .clickable(onClickLabel = "Mark a beat", role = androidx.compose.ui.semantics.Role.Button) {
                    model.markBeat()
                    haptic.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
                },
            contentAlignment = Alignment.Center,
        ) { com.mediastudio.app.ui.Icon(R.drawable.ic_t_tap, null, size = 40, color = Color.White) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val bpm = com.mediastudio.audio.BeatTrack.bpm(beats)
            com.mediastudio.app.ui.Label("${beats.size} beat${if (beats.size == 1) "" else "s"}" + (bpm?.let { " · about ${it.toInt()} BPM" } ?: ""), bold = true, size = 15)
            com.mediastudio.app.ui.Hint("Play the video and tap on every beat, or import marks made in the Audio editor.")
        }
    }
    ActionRow(
        GridAction(if (playing) R.drawable.ic_t_pause else R.drawable.ic_t_play, if (playing) "Pause" else "Play") { model.preview.toggle() },
        GridAction(R.drawable.ic_t_left, "Previous", enabled = beats.isNotEmpty()) { model.jumpBeat(-1) },
        GridAction(R.drawable.ic_t_right, "Next", enabled = beats.isNotEmpty()) { model.jumpBeat(1) },
        GridAction(R.drawable.ic_t_trash, "Delete here", enabled = beats.isNotEmpty()) { model.deleteBeatHere() },
    )
    ActionRow(
        GridAction(R.drawable.ic_t_import, "Import marks") { import(listOf("*/*")) },
        GridAction(R.drawable.ic_t_close, "Clear all", enabled = beats.isNotEmpty()) { model.clearBeats() },
    )
    com.mediastudio.app.ui.OptionChips(listOf(1, 2, 4, 8), every, { every = it }, { if (it == 1) "Every beat" else "Every ${it}th" }, title = "Cut the clips")
    ActionRow(GridAction(R.drawable.ic_t_split, "Cut on beats", enabled = beats.isNotEmpty() && model.project.clips.isNotEmpty()) { model.cutOnBeats(every) })
}
