package com.mediastudio.app.studio.visual

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.MediaStudioApp
import com.mediastudio.app.Services
import com.mediastudio.audio.AudioDecoder
import com.mediastudio.audio.FilePcmSource
import com.mediastudio.audio.MixLibrary
import com.mediastudio.audio.MixPlayer
import com.mediastudio.audio.Mixer
import com.mediastudio.audio.SoundMix
import com.mediastudio.audio.SoundNeed
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFiles
import com.mediastudio.core.Undo
import com.mediastudio.core.forEach
import com.mediastudio.video.visual.SoundAnalysis
import com.mediastudio.video.visual.VisualArtwork
import com.mediastudio.video.visual.VisualConfig
import com.mediastudio.video.visual.VisualExportSettings
import com.mediastudio.video.visual.VisualExporter
import com.mediastudio.video.visual.VisualRenderer
import com.mediastudio.video.visual.VisualStyle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class VisualPanel(val title: String) {
    STYLE("Style"), COLORS("Colours"), BACKGROUND("Background"), PLACE("Position & motion"),
    TEXT("Titles"), SHAPE("Shape"), EXPORT("Export"),
}

/** A finished preview picture; [number] changes with every one. */
class PreviewFrame(val bitmap: Bitmap, val number: Int)

private data class Wanted(val config: VisualConfig, val timeUs: Long, val still: Boolean, val number: Int)

/** The state of one audio visualiser session. */
class VisualModel(app: Application) : AndroidViewModel(app) {
    val services: Services = (app as MediaStudioApp).services
    private val directory = File(app.cacheDir, "editor/visual-${System.nanoTime()}")
    private val library = MixLibrary(app, File(directory, "sound"))
    private val player = MixPlayer()

    @OptIn(ExperimentalCoroutinesApi::class)
    private val drawing = Dispatchers.Default.limitedParallelism(1)
    private val renderer = VisualRenderer(app)

    var history by mutableStateOf(Undo(VisualConfig()))
        private set
    private var draft by mutableStateOf<VisualConfig?>(null)
    val config: VisualConfig get() = draft ?: history.present

    var audio by mutableStateOf<String?>(null)
        private set
    var title by mutableStateOf("audio")
        private set
    var durationUs by mutableLongStateOf(0L)
        private set
    var position by mutableLongStateOf(0L)
        private set
    var playing by mutableStateOf(false)
        private set
    var panel by mutableStateOf<VisualPanel?>(null)
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var preview by mutableStateOf<PreviewFrame?>(null)
        private set
    var thumbnails by mutableStateOf<Map<VisualStyle, Bitmap>>(emptyMap())
        private set
    var measuring by mutableStateOf(false)

    /** Playback is waiting for sound that is still being read. */
    var buffering by mutableStateOf(false)
        private set
    var saved by mutableStateOf(false)
        private set
    var exportSettings by mutableStateOf(VisualExportSettings())
    private var frames by mutableIntStateOf(0)

    private var analysis: SoundAnalysis? = null
    private var analysed = -1f
    private var analysisJob: Job? = null
    private var artwork: VisualArtwork? = null
    private var mix: SoundMix? = null
    private var playJob: Job? = null
    private val wanted = MutableStateFlow<Wanted?>(null)

    // Three buffers used in turn, so that a picture being shown is never drawn into.
    private val buffers = arrayOfNulls<Bitmap>(3)
    private var drawn = 0

    val changed get() = history.canUndo && !saved

    init {
        viewModelScope.launch {
            wanted.filterNotNull().collect { request ->
                try {
                    val picture = withContext(drawing) { render(request) }
                    preview = PreviewFrame(picture, request.number)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    message = Errors.describe(e)
                }
            }
        }
    }

    private suspend fun render(request: Wanted): Bitmap {
        val config = request.config
        val image = config.image
        if (image != null && artwork?.uri != image) artwork = renderer.artwork(image)
        val (width, height) = config.size(PREVIEW_SIDE)
        val slot = drawn++ % buffers.size
        var bitmap = buffers[slot]
        if (bitmap == null || bitmap.width != width || bitmap.height != height) {
            bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            buffers[slot] = bitmap
        }
        val measured = analysis
        // Before anything is played, an example shows what the style looks like in action.
        val example = measured == null || request.still
        val frame = if (example) SoundAnalysis.example(2f) else measured!!.at(request.timeUs)
        val time = if (example) 2f else request.timeUs / 1_000_000f
        val progress = if (durationUs > 0) request.timeUs.toFloat() / durationUs else 0f
        renderer.draw(Canvas(bitmap), width, height, config, artwork, frame, time, if (example) 0.35f else progress)
        return bitmap
    }

    private fun refresh() {
        frames++
        wanted.value = Wanted(config, position, !playing && position == 0L, frames)
    }

    // ------------------------------------------------------------ history

    fun adjust(change: (VisualConfig) -> VisualConfig) {
        draft = change(history.present)
        refresh()
    }

    fun commit() {
        val next = draft ?: return
        history = history.push(next)
        draft = null
        saved = false
        refresh()
        measure()
    }

    fun edit(change: (VisualConfig) -> VisualConfig) {
        commit()
        adjust(change)
        commit()
    }

    fun undo() = travel { it.undo() }

    fun redo() = travel { it.redo() }

    private fun travel(step: (Undo<VisualConfig>) -> Undo<VisualConfig>) {
        draft = null
        history = step(history)
        saved = false
        refresh()
        measure()
    }

    fun open(next: VisualPanel) {
        commit()
        if (next == VisualPanel.EXPORT) {
            pause()
            if (!services.jobs.isBusy) services.jobs.reset()
        }
        panel = next
        if (next == VisualPanel.STYLE) drawThumbnails()
    }

    fun done() {
        commit()
        panel = null
    }

    // ------------------------------------------------------------ sound

    fun open(uri: Uri) {
        if (busy != null) return
        viewModelScope.launch {
            busy = "Reading sound"
            message = null
            try {
                val context = getApplication<Application>()
                val info = withContext(Dispatchers.IO) { AudioDecoder.probe(context, uri) }
                    ?: throw MediaException("This file has no sound.")
                val file = SourceFiles.describe(context, uri)
                // The editor opens at once when the file states its length; the sound is then
                // read in the background. Otherwise it has to be read to find out.
                val length = if (info.durationUs > 0) info.durationUs else {
                    val raw = library.raw(uri.toString()) ?: throw MediaException("This file has no sound.")
                    Mixer.timeUs(raw.length() / 4)
                }
                if (length <= 0) throw MediaException("This sound file is empty.")
                pause()
                mix?.close()
                mix = null
                analysis = null
                analysed = -1f
                position = 0
                durationUs = length
                title = Format.baseName(file.name)
                audio = uri.toString()
                if (history.present.title.isBlank() && !history.canUndo) {
                    history = Undo(history.present.copy(title = title.take(60)))
                }
                refresh()
                measure()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                busy = null
            }
        }
    }

    /** Measures the sound for the preview. Needed again only when the smoothing changes. */
    private fun measure() {
        val uri = audio ?: return
        val smoothing = history.present.smoothing
        if (smoothing == analysed) return
        analysed = smoothing
        analysisJob?.cancel()
        analysisJob = viewModelScope.launch {
            measuring = true
            try {
                val raw = library.raw(uri) ?: return@launch
                analysis = withContext(Dispatchers.Default) {
                    val context = currentCoroutineContext()
                    FilePcmSource(raw).use { source ->
                        SoundAnalysis.of(source, PREVIEW_FPS, smoothing) { context.ensureActive() }
                    }
                }
                measuring = false
                refresh()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                measuring = false
                analysed = -1f
                message = Errors.describe(e)
            }
        }
    }

    fun setImage(uri: Uri) {
        viewModelScope.launch {
            try {
                // Opening it once reports an unreadable picture straight away.
                artwork = withContext(drawing) { renderer.artwork(uri.toString()) }
                edit { it.copy(image = uri.toString()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            }
        }
    }

    private fun drawThumbnails() {
        val base = config.copy(image = null, title = "", subtitle = "", progressBar = false, x = 0.5f, y = 0.5f, size = 1f)
        viewModelScope.launch {
            thumbnails = withContext(drawing) {
                val example = SoundAnalysis.example(2f)
                VisualStyle.entries.associateWith { style ->
                    val bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888)
                    renderer.draw(Canvas(bitmap), 160, 160, base.copy(style = style), null, example, 2f, 0f)
                    bitmap
                }
            }
        }
    }

    // ------------------------------------------------------------ playing

    /** True while the sound is still being measured: the picture is not yet complete, so nothing plays. */
    val building: Boolean get() = measuring || busy != null

    fun seek(timeUs: Long) {
        if (building) return
        pause()
        position = timeUs.coerceIn(0, durationUs)
        refresh()
    }

    fun toggle() { if (playing) pause() else if (!building) play() }

    private fun play() {
        val uri = audio ?: return
        commit()
        if (position >= durationUs - 50_000) position = 0
        playing = true
        playJob = viewModelScope.launch {
            try {
                val needs = listOf(SoundNeed(uri, 0, 0, durationUs, keepPitch = false))
                val kept = mix?.takeIf { it.failure == null }
                val ready = kept ?: library.mix(needs, streaming = true).also {
                    mix?.close()
                    mix = it
                }
                player.play(ready, position, durationUs)
                while (position < durationUs) {
                    ready.failure?.let { throw MediaException("The sound could not be read to the end.", it) }
                    buffering = player.buffering
                    position = player.positionUs()
                    refresh()
                    delay(1000L / PREVIEW_FPS)
                }
                player.stop()
                buffering = false
                playing = false
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = Errors.describe(e)
                pause()
            }
        }
    }

    fun pause() {
        playJob?.cancel()
        playJob = null
        player.stop()
        buffering = false
        playing = false
    }

    // ------------------------------------------------------------ export

    fun export(): Boolean {
        commit()
        pause()
        val uri = audio ?: return false
        val config = config
        val settings = exportSettings
        val context = getApplication<Application>()
        val videoTools = services.videoTools
        val name = "$title-visual"
        val (w, h) = config.size(settings.shortSide)
        val expected = durationUs / 1_000_000 * w * h * settings.fps / 40
        val started = services.jobs.start(TOOL, "Audio visualiser", title, expected) {
            val own = MixLibrary(context, File(tempDir, "sound"))
            VisualExporter(context, videoTools, own).export(this, uri, config, settings, name)
        }
        if (started) saved = true
        return started
    }

    /** Makes videos from more sound files with the same design, each titled after its file. */
    fun exportOthers(uris: List<Uri>): Boolean {
        commit()
        pause()
        val config = config
        val settings = exportSettings
        val context = getApplication<Application>()
        val videoTools = services.videoTools
        val titled = config.title.isNotBlank()
        return services.jobs.start(TOOL, "Batch visualiser", "${uris.size} files") {
            val files = uris.map { SourceFiles.describe(context, it) }
            forEach(files, { it.name }) { file ->
                val base = Format.baseName(file.name)
                val own = MixLibrary(context, File(tempDir, "sound"))
                val design = if (titled) config.copy(title = base.take(60)) else config
                try {
                    VisualExporter(context, videoTools, own)
                        .export(this, file.uri.toString(), design, settings, "$base-visual")
                } finally {
                    own.clear()
                }
            }
        }
    }

    override fun onCleared() {
        pause()
        mix?.close()
        mix = null
        val folder = directory
        val old = renderer
        val busy = services.jobs.isBusy
        CoroutineScope(drawing).launch {
            old.close()
            if (!busy) withContext(Dispatchers.IO) { folder.deleteRecursively() }
        }
    }

    companion object {
        const val TOOL = "visualiser"
        private const val PREVIEW_SIDE = 540
        private const val PREVIEW_FPS = 30
    }
}
