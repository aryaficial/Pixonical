package com.mediastudio.app.studio.audio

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
import com.mediastudio.app.studio.video.TimelineArt
import com.mediastudio.audio.AudioDecoder
import com.mediastudio.audio.AudioOutput
import com.mediastudio.audio.AudioProject
import com.mediastudio.audio.AudioSource
import com.mediastudio.audio.DenoiseParams
import com.mediastudio.audio.DenoisePreview
import com.mediastudio.audio.MixLibrary
import com.mediastudio.audio.MixPlayer
import com.mediastudio.audio.SoundEffect
import com.mediastudio.audio.SoundMix
import com.mediastudio.audio.SoundNeed
import com.mediastudio.audio.mixExtension
import com.mediastudio.audio.mixSink
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.JobContext
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import com.mediastudio.core.Undo
import com.mediastudio.core.forEach
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

enum class AudioPanel(val title: String) {
    VOLUME("Volume"), FADES("Fades"), SPEED("Speed"), EFFECTS("Sound effects"),
    BEATS("Beat marker"), BEAT_EXPORT("Save markers"), EXPORT("Export"),
}

/** The state of one audio editing session. */
class AudioModel(app: Application) : AndroidViewModel(app) {
    val services: Services = (app as MediaStudioApp).services
    private val directory = File(app.cacheDir, "editor/audio-${System.nanoTime()}")
    private val library = MixLibrary(app, File(directory, "sound"))
    private val player = MixPlayer()
    val art = TimelineArt(app, viewModelScope, library)

    var history by mutableStateOf(Undo(AudioProject()))
        private set
    private var draft by mutableStateOf<AudioProject?>(null)
    val project: AudioProject get() = draft ?: history.present
    val committed: AudioProject get() = history.present

    var selected by mutableStateOf<Int?>(null)

    /** The sound effect picked on the timeline, if any. */
    var selectedEffect by mutableStateOf<Int?>(null)
    var panel by mutableStateOf<AudioPanel?>(null)
        private set

    /** A selected stretch of time, in order. */
    var range by mutableStateOf<Pair<Long, Long>?>(null)
    var position by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var preparing by mutableStateOf(false)
        private set

    /**
     * The length of sound that fits across the screen. It stays the same as the project grows, so a long
     * recording scrolls sideways like a video timeline instead of being squeezed to fit.
     */
    var window by mutableLongStateOf(DEFAULT_WINDOW_US)

    /** How far the wave is magnified (1 shows everything) and the time at its left edge. */
    var zoom: Float
        get() {
            val total = project.durationUs
            return if (total <= 0) 1f else (total.toFloat() / min(window, total).coerceAtLeast(1)).coerceAtLeast(1f)
        }
        set(value) {
            val total = project.durationUs
            if (total > 0) window = (total / value.coerceAtLeast(1f)).toLong().coerceIn(MIN_WINDOW_US, max(total, MIN_WINDOW_US))
        }
    var left by mutableLongStateOf(0L)

    /** The piece being dragged along the timeline and how far (in time) it has been pulled. */
    var dragId by mutableStateOf<Int?>(null)
    var dragShift by mutableLongStateOf(0L)

    /** The layer the dragged piece is over. */
    var dragTrack by mutableIntStateOf(0)

    /** How wide a second is on the timeline, in dp. The playhead stays in the middle and the timeline moves under it. */
    var scale by mutableFloatStateOf(DEFAULT_SCALE)

    /** The width of the timeline on screen, in dp, as last measured. */
    var viewWidth by mutableFloatStateOf(360f)

    /** Magnifies or reduces the timeline around the playhead. */
    fun zoomBy(factor: Float) {
        scale = (scale * factor).coerceIn(MIN_SCALE, MAX_SCALE)
    }

    /** Fits the whole sound across the timeline. */
    fun zoomFit() {
        val seconds = project.durationUs / 1_000_000f
        if (seconds <= 0f) return
        scale = ((viewWidth - 90f) / seconds).coerceIn(MIN_SCALE, MAX_SCALE)
        position = 0
    }

    /** Switches a layer on or off. */
    fun toggleMute(track: Int) = edit { it.toggleMute(track) }

    /** Set when the next sound added should open a layer of its own. */
    var newLayerNext = false

    /** Drops the dragged piece on the layer and time where it now lies. */
    fun dropDragged() {
        val id = dragId ?: return
        val shift = dragShift
        val track = dragTrack
        dragId = null
        dragShift = 0
        val placed = committed.placed(id) ?: return
        val start = placed.startUs + shift
        if (track != placed.piece.track || committed.placement(id, track, start) != placed.startUs) {
            edit { it.moveTo(id, track, start) }
            selected = id
            committed.placed(id)?.let { position = it.startUs }
        }
    }

    /** Cuts the selected piece at the playhead, keeping what is after it (start) or before it (end). */
    fun trimHere(start: Boolean) {
        commit()
        val id = target?.id ?: return
        val placed = committed.placed(id) ?: return
        if (position <= placed.startUs + 50_000 || position >= placed.endUs - 50_000) {
            message = "Move the playhead inside the selected piece first."
            return
        }
        selected = id
        if (start) edit { it.trimStartBy(id, position - placed.startUs) }
        else edit { it.trimEndBy(id, position - placed.endUs) }
    }


    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var name by mutableStateOf("audio")
        private set
    var saved by mutableStateOf(false)
        private set
    var working by mutableStateOf<Working?>(null)
        private set
    private var task: Job? = null
    private var playJob: Job? = null
    private var mix: SoundMix? = null
    private var mixed: List<SoundNeed>? = null

    // Noise removal settings.
    /** 0 off, 1 steady noise, 2 voice focus. */
    var noiseMode by mutableIntStateOf(2)
    var strength by mutableFloatStateOf(0.75f)
    var highPass by mutableIntStateOf(80)
    var lowPass by mutableIntStateOf(0)
    var gate by mutableStateOf(false)
    var gateDb by mutableFloatStateOf(-50f)
    var noiseFromSelection by mutableStateOf(false)
    var comparison by mutableStateOf<DenoisePreview?>(null)
        private set

    var exportFormat by mutableStateOf(AudioOutput.M4A)

    val changed get() = history.canUndo && !saved

    /** The piece that piece tools act on: the selected one, otherwise the one at the playhead. */
    val target get() = project.piece(selected) ?: project.at(position)?.piece ?: project.pieces.firstOrNull()

    // ------------------------------------------------------------ history

    fun adjust(change: (AudioProject) -> AudioProject) {
        if (playing) pause()
        draft = change(history.present)
    }

    fun commit() {
        val next = draft ?: return
        history = history.push(next)
        draft = null
        saved = false
        tidy()
    }

    fun edit(change: (AudioProject) -> AudioProject) {
        commit()
        adjust(change)
        commit()
    }

    fun undo() = travel { it.undo() }

    fun redo() = travel { it.redo() }

    private fun travel(step: (Undo<AudioProject>) -> Undo<AudioProject>) {
        pause()
        draft = null
        history = step(history)
        saved = false
        tidy()
    }

    /** Keeps positions inside the project after it changes. */
    private fun tidy() {
        val length = project.durationUs
        position = position.coerceIn(0, length)
        range = range?.takeIf { it.first < length }?.let { it.first to min(it.second, length) }
        if (project.piece(selected) == null) selected = null
        if (project.effect(selectedEffect) == null) selectedEffect = null
        left = left.coerceIn(0, max(0, length - (length / zoom).toLong()))
    }

    fun open(next: AudioPanel) {
        commit()
        pause()
        if (next == AudioPanel.VOLUME || next == AudioPanel.SPEED) {
            val piece = target ?: return
            selected = piece.id
        }
        if (next == AudioPanel.EXPORT && !services.jobs.isBusy) services.jobs.reset()
        comparison = null
        panel = next
    }

    fun done() {
        commit()
        comparison = null
        panel = null
    }

    // ------------------------------------------------------------ playing

    fun seek(timeUs: Long) {
        pause()
        position = timeUs.coerceIn(0, project.durationUs)
    }

    /** Updates the playhead while the timeline is being dragged, without repeatedly pausing playback. */
    fun setTimelinePosition(timeUs: Long) {
        position = timeUs.coerceIn(0L, project.durationUs)
    }

    fun toggle() = if (playing) pause() else play()

    /** Plays from the playhead, or only the part up to [until]. */
    fun play(until: Long? = null) {
        commit()
        val current = project
        if (current.durationUs <= 0) return
        pause()
        val end = until ?: current.durationUs
        if (position >= end - 30_000) position = 0
        playing = true
        playJob = viewModelScope.launch {
            try {
                val needs = current.needs()
                var ready = mix
                if (ready == null || needs != mixed || ready.failure != null) {
                    preparing = true
                    val next = library.mix(needs, streaming = true)
                    mix?.close()
                    mix = next
                    mixed = needs
                    ready = next
                }
                preparing = false
                player.play(ready, position, end)
                while (true) {
                    delay(33)
                    ready.failure?.let { throw MediaException("The sound could not be read to the end.", it) }
                    preparing = player.buffering
                    val now = player.positionUs()
                    position = now
                    // A magnified view follows the playhead.
                    val visible = (current.durationUs / zoom).toLong()
                    if (now > left + visible || now < left) {
                        left = (now - visible / 10).coerceIn(0, max(0, current.durationUs - visible))
                    }
                    if (now >= end) break
                }
                player.stop()
                preparing = false
                playing = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = Errors.describe(e)
                pause()
            }
        }
    }

    fun playRange() {
        val (from, to) = range ?: return
        pause()
        position = from
        play(to)
    }

    fun pause() {
        playJob?.cancel()
        playJob = null
        player.stop()
        preparing = false
        playing = false
    }

    // ------------------------------------------------------------ editing

    private suspend fun read(uri: Uri): AudioSource {
        val context = getApplication<Application>()
        val info = withContext(Dispatchers.IO) { AudioDecoder.probe(context, uri) }
            ?: throw MediaException("This file has no sound.")
        if (info.durationUs <= 0) throw MediaException("The length of this sound could not be read.")
        return AudioSource(uri.toString(), SourceFiles.describe(context, uri).name, info.durationUs)
    }

    /** Adds sound files, or the sound of videos, after the selected piece. */
    fun add(uris: List<Uri>) {
        if (busy != null) return
        viewModelScope.launch {
            busy = "Reading sound"
            message = null
            val found = ArrayList<AudioSource>()
            try {
                for (uri in uris) {
                    try {
                        found.add(read(uri))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        message = Errors.describe(e)
                    }
                }
                if (found.isNotEmpty()) {
                    if (committed.pieces.isEmpty()) name = Format.baseName(found.first().name)
                    val first = found.first()
                    val id = committed.nextId
                    // New sound goes at the playhead, on the first layer with room (a new layer if none has).
                    val layer = newLayerNext
                    newLayerNext = false
                    edit { it.addAt(found, if (it.pieces.isEmpty()) 0 else position, layer) }
                    selected = id
                    if (first.name.isNotEmpty()) scrollToStart(id)
                }
            } finally {
                busy = null
            }
        }
    }

    fun split() {
        commit()
        val id = target?.id
        val next = if (id == null) committed else committed.splitPiece(id, position)
        if (next === committed) message = "Move the playhead further inside the selected clip to split it."
        else edit { next }
    }

    private fun scrollToStart(id: Int) {
        val placed = committed.placed(id) ?: return
        position = placed.startUs.coerceIn(0, committed.durationUs)
    }

    fun cutRange() {
        val (from, to) = range ?: return
        edit { it.cut(from, to) }
        range = null
        position = from.coerceAtMost(project.durationUs)
    }

    fun keepRange() {
        val (from, to) = range ?: return
        edit { it.keep(from, to) }
        range = null
        position = 0
        left = 0
    }

    /** Puts a library effect on the timeline at the playhead. */
    fun addEffect(effect: SoundEffect) {
        if (committed.pieces.isEmpty()) return
        viewModelScope.launch {
            try {
                val (uri, length) = SoundFx.prepare(getApplication(), effect)
                val id = committed.nextId
                val at = position
                edit { it.addEffect(effect.id, effect.name, uri, length, at) }
                selectedEffect = id
                selected = null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            }
        }
    }

    fun pickEffect(id: Int?) {
        selectedEffect = id
        if (id != null) {
            selected = null
            project.effect(id)?.let { position = it.startUs.coerceIn(0, project.durationUs) }
        }
    }

    fun removeEffect() {
        val id = selectedEffect ?: return
        edit { it.removeEffect(id) }
        selectedEffect = null
    }

    fun duplicate() {
        val piece = target ?: return
        val id = committed.nextId
        edit { it.duplicate(piece.id) }
        selected = id
    }

    fun delete() {
        val piece = target ?: return
        edit { it.remove(piece.id) }
        selected = null
    }

    fun shift(by: Int) {
        val piece = target ?: return
        val index = committed.pieces.indexOfFirst { it.id == piece.id }
        edit { it.move(piece.id, index + by) }
        selected = piece.id
        committed.placed(piece.id)?.let { position = it.startUs }
    }

    /** Sets the selected piece's volume so that its loudest moment just fits. */
    fun normalize() {
        val piece = target ?: return
        // Starts measuring if the waveform has not been drawn yet.
        art.outline(piece.source.uri, piece.source.durationUs)
        val outline = art.measured(piece.source.uri)
        if (outline == null || outline.isEmpty()) {
            message = "The sound is still being measured. Try again in a moment."
            return
        }
        val length = max(1, piece.source.durationUs)
        val first = (piece.inUs * outline.size / length).toInt().coerceIn(0, outline.size - 1)
        val last = (piece.outUs * outline.size / length).toInt().coerceIn(first, outline.size - 1)
        var peak = 0f
        for (i in first..last) peak = max(peak, outline[i])
        if (peak < 0.002f) {
            message = "This piece is silent."
            return
        }
        edit { it.update(piece.copy(volume = (0.97f / peak).coerceAtMost(AudioProject.MAX_VOLUME))) }
    }

    // ------------------------------------------------------------ noise removal

    /** A preview no longer matches once the settings change. */
    fun dropComparison() {
        comparison = null
    }

    private fun params(): DenoiseParams {
        val piece = target
        val selection = range
        val noise = if (noiseFromSelection && piece != null && selection != null) {
            val placed = project.placed(piece.id)!!
            val from = placed.sourceUs(selection.first)
            val to = placed.sourceUs(selection.second)
            if (to - from < 100_000) {
                throw MediaException("Select at least 0.1 seconds of noise inside this piece.")
            }
            from / 1_000_000f..to / 1_000_000f
        } else null
        return DenoiseParams(strength, highPass, lowPass, if (gate) gateDb else null, noise, noiseMode == 2)
    }

    private fun long(title: String, block: suspend (JobContext, File) -> Unit) {
        if (working != null) return
        if (services.jobs.isBusy) {
            message = "Wait for the current task to finish first."
            return
        }
        pause()
        val state = Working(title)
        working = state
        task = viewModelScope.launch {
            val temp = File(directory, "work-${System.nanoTime()}")
            try {
                temp.mkdirs()
                block(JobContext(temp, state), temp)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                working = null
                temp.deleteRecursively()
            }
        }
    }

    fun cancelTask() {
        task?.cancel()
    }

    /** Makes two short excerpts, as it is and cleaned, to listen to. */
    fun previewNoise() {
        val piece = target ?: return
        val placed = project.placed(piece.id) ?: return
        val from = if (position >= placed.startUs && position < placed.endUs) placed.sourceUs(position) else piece.inUs
        comparison = null
        long("Preparing a preview") { _, _ ->
            directory.mkdirs()
            val source = SourceFile(Uri.parse(piece.source.uri), piece.source.name, 0, "audio/*")
            comparison = services.audioTools.preview(
                source, directory, from / 1_000_000f, params(), services.settings.current.processingMode,
            )
        }
    }

    /** Replaces every use of the selected piece's file with a cleaned copy. */
    fun applyNoise() {
        val piece = target ?: return
        long("Removing noise") { job, _ ->
            val file = File(directory, "clean-${System.nanoTime()}.wav")
            var kept = false
            try {
                services.audioTools.cleaned(
                    job, Uri.parse(piece.source.uri), params(), file, services.settings.current.processingMode,
                )
                val source = AudioSource(
                    Uri.fromFile(file).toString(),
                    if (piece.source.name.endsWith("(cleaned)")) piece.source.name else "${piece.source.name} (cleaned)",
                    piece.source.durationUs,
                )
                edit { it.swap(piece.source.uri, source) }
                kept = true
                comparison = null
                panel = null
            } finally {
                if (!kept) file.delete()
            }
        }
    }

    // ------------------------------------------------------------ export

    fun export(): Boolean {
        commit()
        pause()
        val project = committed
        if (project.pieces.isEmpty()) return false
        val context = getApplication<Application>()
        val format = exportFormat
        val title = "$name-edit"
        // Stereo 16 bit sound is the largest form the result can take.
        val expected = project.durationUs / 1000 * 192
        val started = services.jobs.start(TOOL, "Audio editor", name, expected) {
            val own = MixLibrary(context, File(tempDir, "sound"))
            progress.stage("Reading sound")
            own.mix(project.needs()) { progress.update(it) }.use { mix ->
                progress.stage("Saving sound")
                mixSink(newOutput("$title.${format.mixExtension}"), format).use { sink ->
                    own.write(mix, project.durationUs, sink) { progress.update(it) }
                }
            }
        }
        if (started) saved = true
        return started
    }

    /** Saves other files in the chosen format, one after another. */
    fun convertOthers(uris: List<Uri>): Boolean {
        val context = getApplication<Application>()
        val format = exportFormat
        val tools = services.audioTools
        return services.jobs.start(TOOL, "Batch audio conversion", "${uris.size} files") {
            val files = uris.map { SourceFiles.describe(context, it) }
            forEach(files, { it.name }) { tools.convert(this, it, format) }
        }
    }

    override fun onCleared() {
        pause()
        art.close()
        mix?.close()
        mix = null
        val folder = directory
        if (!services.jobs.isBusy) CoroutineScope(Dispatchers.IO).launch { folder.deleteRecursively() }
    }


    // ------------------------------------------------------------ beat marks

    val beats: List<Long> get() = project.beats

    /** The mark at or very near the playhead, or -1. */
    val currentBeat: Int get() = com.mediastudio.audio.BeatTrack.nearest(project.beats, position)

    /** How loud the track is over its length, in [bins] steps, for snapping and suggesting marks. */
    fun envelope(bins: Int = 1200): FloatArray {
        val total = project.durationUs
        if (total <= 0) return FloatArray(0)
        return FloatArray(bins) { i ->
            val t = ((i + 0.5) / bins * total).toLong()
            val placed = project.at(t) ?: return@FloatArray 0f
            val outline = art.measured(placed.piece.source.uri) ?: return@FloatArray 0f
            if (outline.isEmpty() || placed.piece.source.durationUs <= 0) return@FloatArray 0f
            val at = (placed.sourceUs(t).toDouble() / placed.piece.source.durationUs * outline.size).toInt().coerceIn(0, outline.size - 1)
            outline[at] * placed.piece.volume
        }
    }

    /** Scrolls a magnified view to the playhead. */
    private fun follow() {
        val visible = (project.durationUs / zoom).toLong()
        if (position > left + visible || position < left) left = (position - visible / 10).coerceIn(0, max(0, project.durationUs - visible))
    }

    private fun beatEdit(change: (List<Long>) -> List<Long>) = edit { it.copy(beats = change(it.beats)) }

    /** Marks a beat at the playhead; while playing it allows for the delay of a finger. */
    fun markBeat() {
        val delay = if (playing) 60_000L else 0L
        val at = (position - delay).coerceAtLeast(0)
        beatEdit { com.mediastudio.audio.BeatTrack.add(it, at) }
    }

    fun jumpBeat(direction: Int) {
        val list = project.beats
        val target = if (direction < 0) list.lastOrNull { it < position - 5_000 } else list.firstOrNull { it > position + 5_000 }
        if (target != null) { pause(); position = target; follow() }
    }

    fun nudgeBeat(deltaUs: Long) {
        val index = currentBeat
        if (index < 0) return
        pause()
        var moved = position
        beatEdit { list ->
            val (next, _) = com.mediastudio.audio.BeatTrack.move(list, index, list[index] + deltaUs, project.durationUs)
            moved = next[index]
            next
        }
        position = moved
        follow()
    }

    fun snapBeat() {
        val index = currentBeat
        val envelope = envelope()
        if (index < 0 || envelope.isEmpty()) return
        pause()
        var moved = position
        beatEdit { list ->
            val to = com.mediastudio.audio.BeatTrack.snapToPeak(envelope, project.durationUs, list[index])
            val (next, _) = com.mediastudio.audio.BeatTrack.move(list, index, to, project.durationUs)
            moved = next[index]
            next
        }
        position = moved
        follow()
    }

    fun deleteBeat() {
        val index = currentBeat
        if (index >= 0) beatEdit { com.mediastudio.audio.BeatTrack.remove(it, index) }
    }

    fun clearBeats() = beatEdit { emptyList() }

    /** Adds guessed marks (sudden rises in loudness) to the ones already there. */
    fun suggestBeats(sensitivity: Float): Int {
        val found = com.mediastudio.audio.BeatTrack.suggest(envelope(), project.durationUs, sensitivity)
        var added = 0
        beatEdit { list ->
            var out = list
            for (t in found) {
                val next = com.mediastudio.audio.BeatTrack.add(out, t)
                if (next.size > out.size) added++
                out = next
            }
            out
        }
        return added
    }

    /** Fills the whole track with marks at the tempo of the marks already placed. */
    fun fillByTempo(): Boolean {
        val list = project.beats
        val bpm = com.mediastudio.audio.BeatTrack.bpm(list) ?: return false
        val first = list.first()
        // Marks placed by hand stay; the grid fills the rest.
        beatEdit { current ->
            var out = current
            for (t in com.mediastudio.audio.BeatTrack.grid(first, bpm, project.durationUs)) out = com.mediastudio.audio.BeatTrack.add(out, t)
            out
        }
        return true
    }

    /** Writes the marks to a file ("json", "csv" or "txt"). */
    fun exportBeats(kind: String, name: String): Boolean {
        val list = project.beats
        if (list.isEmpty()) return false
        val title = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "beats" }
        return services.jobs.start(TOOL, "Beat markers", title, 1_000L) {
            val file = newOutput("$title.$kind")
            val text = when (kind) {
                "csv" -> com.mediastudio.audio.BeatTrack.toCsv(list)
                "txt" -> com.mediastudio.audio.BeatTrack.toText(list)
                else -> com.mediastudio.audio.BeatTrack.toJson(list, title)
            }
            file.writeText(text)
            note("${list.size} beats")
        }
    }

    companion object {
        const val DEFAULT_SCALE = 48f
        const val MIN_SCALE = 3f
        const val MAX_SCALE = 900f
        const val DEFAULT_WINDOW_US = 10_000_000L
        const val MIN_WINDOW_US = 400_000L
        const val TOOL = "audio-editor"
    }
}
