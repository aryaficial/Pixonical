package com.mediastudio.app.studio.pdf

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.MediaStudioApp
import com.mediastudio.app.Services
import com.mediastudio.app.ui.loadPreview
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.MediaException
import com.mediastudio.core.SourceFile
import com.mediastudio.core.SourceFiles
import com.mediastudio.core.Undo
import com.mediastudio.image.ImageCodec
import com.mediastudio.pdf.PageFormat
import com.mediastudio.pdf.PdfDocumentReader
import com.mediastudio.pdf.PdfOptions
import com.mediastudio.pdf.PdfPageItem
import com.mediastudio.pdf.PdfProject
import com.mediastudio.pdf.PdfSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File

enum class PdfPanel { PAPER, EXPORT }

enum class PdfOutput(val label: String, val button: String) {
    DOCUMENT("PDF", "Save PDF"),
    PICTURES("Pages as pictures", "Save pictures"),
    EMBEDDED("Pictures inside", "Extract pictures"),
}

/** What the person set out to do, which decides the first export choice. */
enum class PdfStart { CREATE, ORGANISE, EXTRACT }

/** The state of one PDF editing session. */
class PdfModel(app: Application) : AndroidViewModel(app) {
    val services: Services = (app as MediaStudioApp).services
    private val directory = File(app.cacheDir, "editor/pdf-${System.nanoTime()}")

    var history by mutableStateOf(Undo(PdfProject()))
        private set
    private var draft by mutableStateOf<PdfProject?>(null)
    val project: PdfProject get() = draft ?: history.present
    val committed: PdfProject get() = history.present

    var selected by mutableStateOf<Set<Int>>(emptySet())
    var panel by mutableStateOf<PdfPanel?>(null)
        private set

    /** The page shown full size, if any. */
    var viewing by mutableStateOf<Int?>(null)

    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var saved by mutableStateOf(false)
        private set

    var options by mutableStateOf(PdfOptions())
    var output by mutableStateOf(PdfOutput.DOCUMENT)
    var onlySelected by mutableStateOf(false)
    var name by mutableStateOf("document")
    var dpi by mutableIntStateOf(200)
    var format by mutableStateOf(PageFormat.PNG)
    var quality by mutableFloatStateOf(92f)
    private var start = PdfStart.ORGANISE

    val changed get() = history.canUndo && !saved

    private val sizes = HashMap<String, Long>()

    // One open reader per document. PdfRenderer needs a private copy of each file.
    private val readers = HashMap<String, PdfDocumentReader>()
    private val opening = Mutex()
    private var folders = 0
    private var cleared = false

    private val pictures = object : LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > THUMBNAILS
    }

    private suspend fun reader(uri: String): PdfDocumentReader = opening.withLock {
        if (cleared) throw CancellationException()
        readers[uri] ?: run {
            val folder = File(directory, "pdf-${folders++}").apply { mkdirs() }
            PdfDocumentReader.open(getApplication(), Uri.parse(uri), folder).also { readers[uri] = it }
        }
    }

    private fun key(source: PdfSource, item: PdfPageItem) = "${source.uri}#${item.page}"

    /** A thumbnail which is already in memory. */
    fun cached(item: PdfPageItem): Bitmap? = project.sources.getOrNull(item.source)?.let { pictures[key(it, item)] }

    /** The page before any extra rotation, no larger than [side] pixels along an edge. */
    suspend fun picture(item: PdfPageItem, side: Int): Bitmap? {
        // The page may have been undone away just before this was called.
        val source = project.sources.getOrNull(item.source) ?: return null
        val small = side <= THUMBNAIL_SIDE
        if (small) pictures[key(source, item)]?.let { return it }
        val bitmap = try {
            if (source.isPdf) reader(source.uri).thumbnail(item.page, side)
            else loadPreview(getApplication(), Uri.parse(source.uri), side * side)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            message = Errors.describe(e)
            null
        }
        if (small && bitmap != null) pictures[key(source, item)] = bitmap
        return bitmap
    }

    // ------------------------------------------------------------ history

    fun adjust(change: (PdfProject) -> PdfProject) {
        draft = change(project)
    }

    fun commit() {
        val next = draft ?: return
        draft = null
        push(next)
    }

    fun edit(change: (PdfProject) -> PdfProject) {
        commit()
        push(change(committed))
    }

    private fun push(next: PdfProject) {
        if (next == committed) return
        history = history.push(next)
        saved = false
        tidy()
    }

    fun undo() = travel { it.undo() }

    fun redo() = travel { it.redo() }

    private fun travel(step: (Undo<PdfProject>) -> Undo<PdfProject>) {
        draft = null
        history = step(history)
        saved = false
        tidy()
    }

    private fun tidy() {
        val present = project.pages.mapTo(HashSet()) { it.id }
        selected = selected.filterTo(HashSet()) { it in present }
        if (viewing !in present) viewing = null
    }

    fun toggle(id: Int) {
        selected = if (id in selected) selected - id else selected + id
    }

    fun selectAll() {
        selected = project.pages.mapTo(HashSet()) { it.id }
    }

    // ------------------------------------------------------------ page tools

    fun rotate(quarterTurns: Int) {
        val ids = selected
        edit { it.rotate(ids, quarterTurns) }
    }

    fun shift(direction: Int) {
        val ids = selected
        edit { it.shift(ids, direction) }
    }

    fun gather(toStart: Boolean) {
        val ids = selected
        edit { it.gather(ids, toStart) }
    }

    fun duplicate() {
        val ids = selected
        edit { it.duplicate(ids) }
    }

    fun delete() {
        val ids = selected
        edit { it.remove(ids) }
    }

    fun reverse() {
        val ids = selected
        edit { it.reverse(ids) }
    }

    // ------------------------------------------------------------ files

    private suspend fun read(uri: Uri): PdfSource {
        val context = getApplication<Application>()
        val file: SourceFile = SourceFiles.describe(context, uri)
        sizes[uri.toString()] = file.size.coerceAtLeast(0)
        val isPdf = file.mime == "application/pdf" || file.name.endsWith(".pdf", ignoreCase = true)
        return try {
            if (isPdf) {
                PdfSource(uri.toString(), file.name, true, reader(uri.toString()).pageCount)
            } else {
                // Fails here, rather than at export, if the file is not a picture.
                ImageCodec.info(context, uri)
                PdfSource(uri.toString(), file.name, false)
            }
        } catch (e: MediaException) {
            throw MediaException("${file.name}: ${e.message}", e)
        }
    }

    fun begin(purpose: PdfStart) {
        start = purpose
    }

    fun add(uris: List<Uri>) {
        if (busy != null) return
        viewModelScope.launch {
            busy = "Reading files"
            message = null
            val found = ArrayList<PdfSource>()
            try {
                for ((index, uri) in uris.withIndex()) {
                    if (uris.size > 1) busy = "Reading file ${index + 1} of ${uris.size}"
                    try {
                        found.add(read(uri))
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Throwable) {
                        message = Errors.describe(e)
                    }
                }
                if (found.isNotEmpty()) {
                    val first = committed.pages.isEmpty() && !history.canUndo
                    if (first) {
                        name = Format.baseName(found.first().name)
                        if (found.size > 1 && found.all { it.isPdf }) name += "-merged"
                    }
                    // New files follow the last selected page, or go to the end.
                    val after = committed.pages.indexOfLast { it.id in selected }
                    edit { it.add(found, if (after >= 0) after + 1 else it.pages.size) }
                    if (first && start == PdfStart.EXTRACT) {
                        output = PdfOutput.EMBEDDED
                        open(PdfPanel.EXPORT)
                    }
                }
            } finally {
                busy = null
            }
        }
    }

    // ------------------------------------------------------------ export

    fun open(next: PdfPanel) {
        commit()
        if (next == PdfPanel.EXPORT) {
            if (!services.jobs.isBusy) services.jobs.reset()
            onlySelected = selected.isNotEmpty()
        }
        panel = next
    }

    fun done() {
        panel = null
    }

    /** The pages the export will cover, in document order. */
    fun exportPages(): List<PdfPageItem> =
        committed.chosen(if (onlySelected) selected else emptySet())

    fun export(): Boolean {
        commit()
        val project = committed
        val items = exportPages()
        if (items.isEmpty()) return false
        val kind = output
        val settings = options
        val resolution = dpi
        val pictureFormat = format
        val pictureQuality = quality.toInt()
        val title = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "document" }
        val studio = services.pdfStudio
        val expected = items.map { project.source(it).uri }.distinct().sumOf { sizes[it] ?: 0L } * 2
        val started = services.jobs.start(TOOL, "PDF: ${kind.label}", title, expected) {
            when (kind) {
                PdfOutput.DOCUMENT -> studio.export(this, project, items, settings, title)
                PdfOutput.PICTURES ->
                    studio.pictures(this, project, items, resolution, pictureFormat, pictureQuality, title)
                PdfOutput.EMBEDDED -> studio.embedded(this, project, items, title)
            }
        }
        if (started && kind == PdfOutput.DOCUMENT && items.size == project.pages.size) saved = true
        return started
    }

    override fun onCleared() {
        cleared = true
        val open = readers.values.toList()
        readers.clear()
        val folder = directory
        // Export jobs open their own copies, so these can go at once.
        CoroutineScope(Dispatchers.IO).launch {
            open.forEach { it.close() }
            folder.deleteRecursively()
        }
    }

    companion object {
        const val TOOL = "pdf-editor"
        const val THUMBNAIL_SIDE = 320
        private const val THUMBNAILS = 60
    }
}
