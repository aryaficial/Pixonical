package com.mediastudio.app.studio.video

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.MediaStudioApp
import com.mediastudio.app.Services
import com.mediastudio.app.studio.SoundFx
import com.mediastudio.app.studio.Working
import com.mediastudio.audio.AudioDecoder
import com.mediastudio.audio.AudioOutput
import com.mediastudio.audio.MixLibrary
import com.mediastudio.audio.SoundEffect
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFiles
import com.mediastudio.core.ToolSession
import com.mediastudio.core.Undo
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.studio.ImageLayer
import com.mediastudio.image.studio.Layer
import com.mediastudio.image.studio.Look
import com.mediastudio.image.studio.PhotoRenderer
import com.mediastudio.image.studio.StickerLayer
import com.mediastudio.image.studio.TextLayer
import com.mediastudio.image.studio.TextStyle
import com.mediastudio.image.studio.Transform
import com.mediastudio.video.Dither
import com.mediastudio.video.VideoMath
import com.mediastudio.video.VideoSize
import com.mediastudio.video.timeline.AudioClip
import com.mediastudio.video.timeline.Clip
import com.mediastudio.video.timeline.MediaRef
import com.mediastudio.video.timeline.Overlay
import com.mediastudio.video.timeline.ReverseOrigin
import com.mediastudio.video.timeline.TimelineExporter
import com.mediastudio.video.timeline.VideoExportSettings
import com.mediastudio.video.timeline.VideoPreview
import com.mediastudio.video.timeline.VideoProject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

enum class VideoPanel(val title: String) {
    TRIM("Trim"), SPEED("Speed"), VOLUME("Volume"), FRAMING("Crop & position"), ADJUST("Adjust"),
    FILTERS("Filters"), EFFECTS("Effects"), ANIMATION("Animation"), TRANSITION("Transition"),
    TEXT("Text"), STICKERS("Stickers"), TIMING("Timing"), OPACITY("Opacity"), RATIO("Shape"),
    BACKGROUND("Background"), SOUND_FX("Sound effects"), BEATS("Beat marker"), EXPORT("Export"),
}

enum class ExportKind(val label: String) { VIDEO("Video"), GIF("GIF"), FRAME("This frame"), SOUND("Sound only") }

/** The state of one video editing session. */
class VideoModel(app: Application) : AndroidViewModel(app) {
    val services: Services = (app as MediaStudioApp).services
    private val directory = File(app.cacheDir, "editor/video-${System.nanoTime()}")

    /** Measures overlays for the interface. The preview has a renderer of its own. */
    val measure = PhotoRenderer(app)
    private val screen = PhotoRenderer(app)
    private val library = MixLibrary(app, File(directory, "sound"))
    val preview = VideoPreview(app, screen, library)
    val art = TimelineArt(app, viewModelScope, library)

    var history by mutableStateOf(Undo(VideoProject()))
        private set
    private var draft by mutableStateOf<VideoProject?>(null)

    /** The project as it should be shown now. */
    val project: VideoProject get() = draft ?: working ?: history.present

    /** The last finished state; inside a tool this includes what the tool has done so far. */
    val committed: VideoProject get() = working ?: history.present

    /**
     * Everything done inside one tool, from opening it to Apply, is one step of the history. The
     * tool's own steps are kept in [tool]; see [ToolSession].
     */
    private var tool by mutableStateOf<ToolSession<VideoProject>?>(null)
    private val working: VideoProject? get() = tool?.working

    val canUndo get() = tool?.canUndo == true || history.canUndo
    val canRedo get() = tool?.canRedo == true || (history.canRedo && working == null)

    /** The id of the selected clip, overlay or sound; they share one numbering. */
    var selected by mutableStateOf<Int?>(null)
        private set
    var panel by mutableStateOf<VideoPanel?>(null)
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var name by mutableStateOf("video")
        private set
    var saved by mutableStateOf(false)
        private set
    var reversing by mutableStateOf<Working?>(null)
        private set
    private var reverseJob: Job? = null

    /** Timeline zoom, in screen independent pixels per second. */
    var zoom by mutableFloatStateOf(48f)

    /** While an edge is being dragged the timeline stays here instead of following the playhead. */
    var anchor by mutableStateOf<Long?>(null)

    var exportKind by mutableStateOf(ExportKind.VIDEO)
    var exportSettings by mutableStateOf(VideoExportSettings())
    var targetMegabytes by mutableStateOf("")
    var gifWidth by mutableIntStateOf(480)
    var gifFps by mutableIntStateOf(12)
    var gifDither by mutableStateOf(Dither.STABLE)
    var gifLoop by mutableStateOf(true)
    var frameSide by mutableIntStateOf(1080)
    var soundFormat by mutableStateOf(AudioOutput.M4A)
    var exportTime by mutableLongStateOf(0L)
        private set

    val clip: Clip? get() = project.clip(selected)
    val overlay: Overlay? get() = project.overlay(selected)
    val sound: AudioClip? get() = project.sound(selected)
    val time: Long get() = preview.position.value
    val changed get() = (history.canUndo && !saved) || working != null

    // ------------------------------------------------------------ history

    private fun refresh() = preview.show(project)

    /** Shows a change without recording it, for example while a slider moves. */
    fun adjust(change: (VideoProject) -> VideoProject) {
        draft = change(committed)
        refresh()
    }

    /** True while the nudge pad is showing for the selected overlay. */
    var nudging by mutableStateOf(false)
    private var nudgedX = 0f
    private var nudgedY = 0f

    /** One nudge step in frame units: small, and the same for every overlay in this project. */
    val nudgeStep: Float get() = VideoProject.REFERENCE / 270f

    /** Moves the selected overlay one step along an axis (-1, 0 or 1). A held arrow calls this repeatedly. */
    fun nudge(sx: Int, sy: Int) {
        val base = committed.overlay(selected) ?: return
        if (base.layer.locked) return
        nudgedX += sx * nudgeStep
        nudgedY += sy * nudgeStep
        val t = base.layer.transform
        val moved = base.copy(layer = base.layer.update(transform = t.copy(x = t.x + nudgedX, y = t.y + nudgedY)))
        adjust { it.update(moved) }
    }

    /** Ends a burst of nudges so it counts as a single edit. */
    fun nudgeEnd() {
        if (nudgedX != 0f || nudgedY != 0f) commit()
        nudgedX = 0f
        nudgedY = 0f
    }

    /** Records whatever [adjust] last showed. */
    fun commit() {
        val next = draft ?: return
        val open = tool
        if (open != null) {
            tool = open.record(next)
        } else {
            history = history.push(next)
            saved = false
        }
        draft = null
        refresh()
    }

    private fun beginSession() {
        if (tool == null) tool = ToolSession.begin(history.present)
    }

    /** Records everything the tool did as a single step. */
    private fun finishSession() {
        val result = working
        tool = null
        if (result != null) {
            history = history.push(result)
            saved = false
        }
    }

    /** Drops everything the tool did since it was opened. */
    private fun discardSession() {
        tool = null
        draft = null
    }

    fun edit(change: (VideoProject) -> VideoProject) {
        commit()
        adjust(change)
        commit()
    }

    fun undo() {
        // Inside a tool, undo first takes back what the tool did; it stays open.
        val open = tool
        if (open != null && (open.canUndo || draft != null)) {
            if (draft == null) tool = open.undo()
            draft = null
            preview.pause()
            refresh()
            return
        }
        travel { it.undo() }
    }

    fun redo() {
        val open = tool
        if (open != null && open.canRedo) {
            tool = open.redo()
            draft = null
            preview.pause()
            refresh()
            return
        }
        travel { it.redo() }
    }

    private fun travel(step: (Undo<VideoProject>) -> Undo<VideoProject>) {
        preview.pause()
        draft = null
        finishSession()
        history = step(history)
        saved = false
        val id = selected
        if (id != null && project.clip(id) == null && project.overlay(id) == null && project.sound(id) == null) {
            selected = null
            panel = null
        }
        if (panel != null && panel != VideoPanel.EXPORT) beginSession()
        refresh()
    }

    // ------------------------------------------------------------ selection and panels

    fun select(id: Int?) {
        commit()
        if (id != selected) {
            if (panel != null) finishSession()
            panel = null
        }
        selected = id
    }

    /** The clip that clip tools act on: the selected one, otherwise the one at the playhead. */
    private fun targetClip(): Clip? = clip ?: project.at(time)?.clip?.clip

    fun open(next: VideoPanel) {
        nudging = false
        commit()
        finishSession()
        // The animation library needs something to animate: take the clip at the playhead.
        if (next == VideoPanel.ANIMATION && clip == null && overlay == null) {
            targetClip()?.let {
                preview.pause()
                selected = it.id
                showClip(it.id)
            }
        }
        when (next) {
            VideoPanel.ADJUST, VideoPanel.FILTERS, VideoPanel.EFFECTS, VideoPanel.FRAMING, VideoPanel.TRIM -> {
                val target = targetClip()
                if (target == null) {
                    if (next != VideoPanel.TRIM || sound == null) return
                } else {
                    preview.pause()
                    selected = target.id
                    showClip(target.id)
                }
            }
            VideoPanel.TRANSITION -> {
                val placed = project.timeline
                if (placed.size < 2) {
                    message = "Add a second clip to use transitions."
                    return
                }
                val chosen = clip?.let { c -> placed.firstOrNull { it.clip.id == c.id } }?.takeIf { it.index > 0 }
                    ?: placed.drop(1).minByOrNull { kotlin.math.abs(it.startUs - time) }!!
                selected = chosen.clip.id
            }
            VideoPanel.EXPORT -> {
                preview.pause()
                exportTime = time
                if (!services.jobs.isBusy) services.jobs.reset()
            }
            else -> Unit
        }
        panel = next
        if (next != VideoPanel.EXPORT) beginSession()
    }

    fun done() {
        commit()
        finishSession()
        panel = null
    }

    /** Leaves the panel and drops everything done in it since it was opened. */
    fun cancel() {
        discardSession()
        panel = null
        refresh()
    }

    /** Moves the playhead onto a clip so that changes to it can be seen. */
    private fun showClip(id: Int) {
        val p = project.placed(id) ?: return
        val inside = time >= p.startUs + p.overlapUs && time < p.endUs
        if (!inside) preview.seek(p.startUs + min(p.overlapUs + 1000, p.clip.durationUs - 1))
    }

    /** Plays a short stretch, for judging an animation or transition. */
    fun playFrom(timeUs: Long) {
        commit()
        preview.seek(timeUs)
        preview.play()
    }

    /** While held, shows the selected clip without its colour changes and effects. */
    fun compare(original: Boolean) {
        val target = clip ?: return
        preview.show(
            if (original) project.update(target.copy(look = Look(), effect = null)) else project
        )
    }

    // ------------------------------------------------------------ adding media

    private fun load(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        viewModelScope.launch {
            busy = label
            message = null
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                busy = null
            }
        }
    }

    private suspend fun read(uri: Uri): MediaRef {
        val context = getApplication<Application>()
        val file = SourceFiles.describe(context, uri)
        if (file.mime.startsWith("image/")) {
            val info = ImageCodec.info(context, uri)
            return MediaRef(uri.toString(), file.name, false, info.width, info.height)
        }
        val info = services.videoTools.probe(uri)
        if (info.durationUs <= 0) throw MediaException("The length of this video could not be read.")
        return MediaRef(
            uri.toString(), file.name, true, info.display.width, info.display.height, info.durationUs,
            info.rotation, info.audio != null,
        )
    }

    /** Adds videos and pictures after the selected clip, or at the end. */
    fun addClips(uris: List<Uri>) = load("Adding media") {
        val found = ArrayList<MediaRef>()
        var failure: String? = null
        for (uri in uris) {
            try {
                found.add(read(uri))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                failure = Errors.describe(e)
            }
        }
        message = failure
        if (found.isEmpty()) return@load
        val first = committed.clips.isEmpty()
        val index = committed.clips.indexOfFirst { it.id == selected }
        val newId = committed.nextId
        edit { it.addClips(found, if (index < 0) it.clips.size else index + 1) }
        if (first) {
            name = Format.baseName(found.first().name)
            preview.seek(0)
        } else committed.placed(newId)?.let { preview.seek(it.startUs + it.overlapUs) }
    }

    private suspend fun soundOf(uri: Uri): Pair<String, Long> {
        val context = getApplication<Application>()
        val info = withContext(Dispatchers.IO) { AudioDecoder.probe(context, uri) }
            ?: throw MediaException("This file has no sound.")
        if (info.durationUs <= 0) throw MediaException("The length of this sound could not be read.")
        return SourceFiles.describe(context, uri).name to info.durationUs
    }

    /** Adds sound at the playhead, from an audio file or from the sound of a video. */
    fun addAudio(uri: Uri) = load("Adding sound") {
        val (title, length) = soundOf(uri)
        val id = committed.nextId
        edit { it.addAudio(uri.toString(), title, length, time) }
        select(id)
    }

    /** Puts a library sound effect on the timeline at the playhead. */
    fun addEffect(effect: SoundEffect) = load("Adding sound effect") {
        val (uri, length) = SoundFx.prepare(getApplication(), effect)
        edit { it.addAudio(uri, effect.name, length, time) }
    }

    /** Silences everything else and lays this sound under the whole video. */
    fun replaceAllSound(uri: Uri) = load("Replacing sound") {
        val (title, length) = soundOf(uri)
        val id = committed.nextId
        edit { it.replaceSound(uri.toString(), title, length) }
        select(id)
    }

    fun replaceSound(id: Int, uri: Uri) = load("Replacing sound") {
        val (title, length) = soundOf(uri)
        edit { p ->
            val old = p.sound(id) ?: return@edit p
            val wanted = old.outUs - old.inUs
            p.update(old.copy(uri = uri.toString(), name = title, sourceUs = length, inUs = 0, outUs = min(wanted, length)))
        }
    }

    fun replaceClip(id: Int, uri: Uri) = load("Replacing clip") {
        val media = read(uri)
        edit { it.replace(id, media) }
    }

    private fun addLayer(make: (Int) -> Layer) {
        if (committed.clips.isEmpty()) {
            message = "Add a video or picture first."
            return
        }
        preview.pause()
        val id = committed.nextId
        edit { it.addOverlay(time) { next -> make(next) } }
        selected = id
        // The new item is shown from here, even at the very end of the video.
        committed.overlay(id)?.let { if (time < it.startUs || time >= it.endUs) preview.seek(it.startUs) }
    }

    private fun centre(scale: Float) =
        Transform(VideoProject.REFERENCE / 2, committed.referenceHeight / 2, scale)

    fun addText() {
        addLayer { TextLayer(it, "Your text", TextStyle(size = 90f, outline = 0.06f), centre(1f)) }
        if (overlay != null) {
            panel = VideoPanel.TEXT
            beginSession()
        }
    }

    fun addSticker(sticker: String) {
        addLayer { StickerLayer(it, sticker, centre(1.4f)) }
    }

    /** Mirrors the selected sticker or picture. */
    fun flipOverlay() {
        val target = overlay ?: return
        val t = target.layer.transform
        adjust { it.update(target.copy(layer = target.layer.update(transform = t.copy(flipX = !t.flipX)))) }
        commit()
    }

    fun addPicture(uri: Uri) = load("Adding picture") {
        val info = ImageCodec.info(getApplication<Application>(), uri)
        val fit = min(
            VideoProject.REFERENCE * 0.5f / info.width, committed.referenceHeight * 0.6f / info.height,
        )
        addLayer { ImageLayer(it, uri.toString(), info.width, info.height, centre(fit)) }
    }

    // ------------------------------------------------------------ editing

    fun split() {
        commit()
        val now = time
        val audio = sound
        val next = if (audio != null) committed.splitAudio(audio.id, now) else {
            val here = clip?.takeIf { c -> committed.placed(c.id)?.let { now > it.startUs && now < it.endUs } == true }
                ?: committed.at(now)?.clip?.clip ?: return
            committed.split(here.id, now)
        }
        if (next === committed) message = "Move the playhead further inside the item to split it."
        else edit { next }
    }

    // ------------------------------------------------------------ beat marks

    val beats: List<Long> get() = project.beats

    /** Marks a beat at the playhead; while playing it allows for the delay of a finger. */
    fun markBeat() {
        val at = (time - if (preview.playing.value) 60_000L else 0L).coerceAtLeast(0)
        edit { it.copy(beats = com.mediastudio.audio.BeatTrack.add(it.beats, at)) }
    }

    fun deleteBeatHere() {
        val index = com.mediastudio.audio.BeatTrack.nearest(project.beats, time)
        if (index >= 0) edit { it.copy(beats = com.mediastudio.audio.BeatTrack.remove(it.beats, index)) }
    }

    fun clearBeats() = edit { it.copy(beats = emptyList()) }

    fun jumpBeat(direction: Int) {
        val list = project.beats
        val target = if (direction < 0) list.lastOrNull { it < time - 5_000 } else list.firstOrNull { it > time + 5_000 }
        if (target != null) { preview.pause(); preview.seek(target) }
    }

    /** Reads marks saved by the audio editor's Beat marker (JSON, CSV or a list of seconds). */
    fun importBeats(uri: Uri) {
        viewModelScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    getApplication<Application>().contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }.orEmpty()
                }
                val found = com.mediastudio.audio.BeatTrack.parse(text)
                if (found.isEmpty()) message = "No beat marks were found in this file."
                else {
                    edit { it.copy(beats = found) }
                    message = "${found.size} beats added."
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            }
        }
    }

    /** Cuts the clips at every [every]th beat, so that cuts fall on the music. */
    fun cutOnBeats(every: Int) {
        commit()
        var next = committed
        var cuts = 0
        next.beats.forEachIndexed { i, t ->
            if (i % every.coerceAtLeast(1) != 0) return@forEachIndexed
            val clip = next.at(t)?.clip?.clip ?: return@forEachIndexed
            val after = next.split(clip.id, t)
            if (after !== next) { next = after; cuts++ }
        }
        if (cuts == 0) message = "No clip could be cut at the beats."
        else { edit { next }; message = "$cuts cut${if (cuts == 1) "" else "s"} made." }
    }

    fun duplicate() {
        commit()
        val id = selected ?: return
        val newId = committed.nextId
        edit {
            when {
                it.clip(id) != null -> it.duplicate(id)
                it.overlay(id) != null -> it.duplicateOverlay(id)
                else -> it.duplicateAudio(id)
            }
        }
        selected = newId
    }

    fun delete() {
        val id = selected ?: return
        preview.pause()
        edit {
            when {
                it.clip(id) != null -> it.remove(id)
                it.overlay(id) != null -> it.removeOverlay(id)
                else -> it.removeAudio(id)
            }
        }
        selected = null
        finishSession()
        panel = null
    }

    /** Moves the selected clip one place, or an overlay one step in front of or behind others. */
    fun shift(by: Int) {
        val id = selected ?: return
        edit { p ->
            val index = p.clips.indexOfFirst { it.id == id }
            if (index >= 0) p.move(id, index + by) else {
                val list = p.overlays.toMutableList()
                val from = list.indexOfFirst { it.id == id }
                val to = from + by
                if (from < 0 || to !in list.indices) p else {
                    list.add(to, list.removeAt(from))
                    p.copy(overlays = list)
                }
            }
        }
        project.placed(id)?.let { preview.seek(it.startUs + it.overlapUs) }
    }

    fun extractAudio() {
        val target = clip ?: return
        if (!target.media.isVideo || !target.media.hasAudio) {
            message = "This clip has no sound."
            return
        }
        val id = committed.nextId
        edit { it.extractAudio(target.id) }
        select(id)
    }

    fun muteAll(muted: Boolean) = edit { p -> p.copy(clips = p.clips.map { it.copy(muted = muted) }) }

    /** Turns the selected clip around, or back again. */
    fun reverse() {
        commit()
        val target = clip ?: return
        val origin = target.reversedFrom
        if (origin != null) {
            // The same stretch of the picture, in the original's own time.
            val length = max(1, origin.media.durationUs)
            val from = (origin.outUs - target.outUs).coerceIn(0, length - 1)
            val to = (origin.outUs - target.inUs).coerceIn(from + 1, length)
            preview.pause()
            edit { it.update(target.copy(media = origin.media, inUs = from, outUs = to, reversedFrom = null)) }
            return
        }
        if (!target.media.isVideo) {
            message = "Only video clips can be reversed."
            return
        }
        if (services.jobs.isBusy || reversing != null) {
            message = "Wait for the current task to finish first."
            return
        }
        preview.suspendDecoders()
        val state = Working("Reversing the clip")
        reversing = state
        reverseJob = viewModelScope.launch {
            val nano = System.nanoTime()
            val temp = File(directory, "reverse-$nano")
            val file = File(directory, "reversed-$nano.mp4")
            var kept = false
            try {
                temp.mkdirs()
                services.videoTools.reverseRange(
                    JobContext(temp, state), Uri.parse(target.media.uri), target.media.hasAudio,
                    target.inUs, target.outUs,
                ) { file }
                val uri = Uri.fromFile(file)
                val info = services.videoTools.probe(uri)
                val media = MediaRef(
                    uri.toString(), target.media.name, true, info.display.width, info.display.height,
                    info.durationUs, info.rotation, info.audio != null,
                )
                val current = committed.clip(target.id)
                if (current != null && current.media == target.media) {
                    edit {
                        it.update(
                            current.copy(
                                media = media, inUs = 0, outUs = max(VideoProject.MIN_CLIP_US, media.durationUs),
                                reversedFrom = ReverseOrigin(target.media, target.inUs, target.outUs),
                            )
                        )
                    }
                    kept = true
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                if (!kept) file.delete()
                temp.deleteRecursively()
                reversing = null
            }
        }
    }

    fun cancelReverse() {
        reverseJob?.cancel()
    }

    // ------------------------------------------------------------ export

    /** The expected size of the video export in bytes. */
    fun estimate(): Long {
        val settings = exportSettings
        target()?.let { return it }
        val (w, h) = committed.size(settings.shortSide)
        val rate = VideoMath.bitrate(VideoSize(w, h), settings.fps.toDouble(), settings.quality, settings.hevc)
        return VideoMath.estimateBytes(rate, 128_000, committed.durationUs / 1_000_000.0)
    }

    private fun target(): Long? =
        targetMegabytes.toFloatOrNull()?.takeIf { it > 0f }?.let { (it * 1024 * 1024).toLong() }

    fun export(): Boolean {
        commit()
        val project = committed
        if (project.clips.isEmpty()) return false
        preview.suspendDecoders()
        val context = getApplication<Application>()
        val videoTools = services.videoTools
        val title = "$name-edit"
        val kind = exportKind
        val settings = exportSettings.copy(targetBytes = target())
        val width = gifWidth
        val fps = gifFps
        val dither = gifDither
        val loop = gifLoop
        val side = frameSide
        val format = soundFormat
        val at = exportTime
        val expected = if (kind == ExportKind.VIDEO) estimate() * 2 else 50L * 1024 * 1024
        val started = services.jobs.start(TOOL, "Video editor", name, expected) {
            val renderer = PhotoRenderer(context)
            val own = MixLibrary(context, File(tempDir, "sound"))
            try {
                val exporter = TimelineExporter(context, videoTools, renderer, own)
                when (kind) {
                    ExportKind.VIDEO -> exporter.video(this, project, settings, title)
                    ExportKind.GIF -> exporter.gif(this, project, width, fps, dither, loop, title)
                    ExportKind.FRAME -> exporter.still(this, project, at, side, title)
                    ExportKind.SOUND -> exporter.audio(this, project, format, title)
                }
            } finally {
                renderer.release()
            }
        }
        if (started && kind == ExportKind.VIDEO) saved = true
        return started
    }

    override fun onCleared() {
        reverseJob?.cancel()
        art.close()
        preview.release()
        val folder = directory
        // A running export may still be reading reversed clips; leftovers are removed at the next start.
        if (!services.jobs.isBusy) CoroutineScope(Dispatchers.IO).launch { folder.deleteRecursively() }
    }

    companion object {
        const val TOOL = "video-editor"
    }
}
