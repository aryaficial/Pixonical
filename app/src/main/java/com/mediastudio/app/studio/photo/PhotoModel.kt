package com.mediastudio.app.studio.photo

import com.mediastudio.image.studio.Transform
import com.mediastudio.image.studio.Liquify
import com.mediastudio.image.studio.WarpBrush
import com.mediastudio.image.studio.LiquifyEditor
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.mutableIntStateOf
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.MediaStudioApp
import com.mediastudio.app.Services
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.SourceFiles
import com.mediastudio.core.ToolSession
import com.mediastudio.core.Undo
import com.mediastudio.core.forEach
import com.mediastudio.image.CropAspect
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.Region
import com.mediastudio.image.bg.BackgroundRemover
import com.mediastudio.image.bg.CutoutSpec
import com.mediastudio.image.bg.RefineParams
import com.mediastudio.image.studio.BrushKind
import com.mediastudio.image.studio.DrawLayer
import com.mediastudio.image.studio.Effect
import com.mediastudio.image.studio.ImageLayer
import com.mediastudio.image.studio.ImageTreatment
import com.mediastudio.image.studio.Layer
import com.mediastudio.image.studio.ObscureLayer
import com.mediastudio.image.studio.ObscureStyle
import com.mediastudio.image.studio.PerspectiveFit
import com.mediastudio.image.studio.PhotoDocument
import com.mediastudio.image.studio.PhotoExportSettings
import com.mediastudio.image.studio.PhotoExporter
import com.mediastudio.image.studio.PhotoRenderer
import com.mediastudio.image.studio.Quad
import com.mediastudio.image.studio.StickerLayer
import com.mediastudio.image.studio.Stroke
import com.mediastudio.image.studio.TextLayer
import com.mediastudio.image.studio.TextStyle
import com.mediastudio.image.studio.Treatments
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class PhotoPanel(val title: String) {
    CROP("Crop"), PERSPECTIVE("Perspective"), ADJUST("Adjust"), FILTERS("Filters"), EFFECTS("Effects"),
    TEXT("Text"), STICKERS("Stickers"), DRAW("Draw"), BLUR("Blur & pixelate"), CUTOUT("Remove background"),
    TRANSFORM("Size & rotation"), OPACITY("Opacity"), LAYERS("Layers"), CANVAS("Canvas size"),
    BACKGROUND("Background"), EXPORT("Export"), STRETCH("Stretch"), SHAPE("Shape"),
}

/** Tools that keep their own work and record it themselves when applied. */
private val SELF_RECORDING = setOf(
    PhotoPanel.CROP, PhotoPanel.PERSPECTIVE, PhotoPanel.STRETCH, PhotoPanel.CUTOUT, PhotoPanel.EXPORT,
)

enum class CutBrush(val label: String) {
    BOX("Box"), ERASE("Erase"), RESTORE("Restore"), WAND("Magic tap"), SMART_KEEP("Smart keep"),
    SMART_REMOVE("Smart remove"),
}

/** A crop in progress: of the whole canvas when [layer] is null, otherwise of one photo. */
class CropSession(val layer: Int?, val picture: Bitmap)

class PerspectiveSession(val layer: Int, val picture: Bitmap)

/**
 * The Stretch tool's workspace: a working copy of the photo that the brushes push around. Only the
 * small displacement field is kept as the edit, so the result can be redone at full size.
 */
class LiquifySession(
    val layer: Int,
    private val base: IntArray,
    val width: Int,
    val height: Int,
    val editor: LiquifyEditor,
    val shown: Bitmap,
) {
    private val current = base.copyOf()
    var version by mutableIntStateOf(0)
        private set
    var brush by mutableStateOf(WarpBrush.WARP)
    /** Brush radius as a share of the picture's width. */
    var size by mutableFloatStateOf(0.1f)
    var strength by mutableFloatStateOf(0.6f)
    /** Where a finger is, in picture pixels, while one is down. */
    var touch by mutableStateOf<Offset?>(null)

    val aspect get() = height.toFloat() / width

    /** Applies the brush, then redraws only the part of the picture it reached. */
    fun dab(x: Float, y: Float, moveX: Float, moveY: Float, zoom: Float) {
        val radius = size / zoom
        val area = editor.brush(brush, x, y, radius, strength, moveX, moveY) ?: return
        redraw(
            (area[0] * width).toInt() - 2, (area[1] * width).toInt() - 2,
            (area[2] * width).toInt() + 3, (area[3] * width).toInt() + 3,
        )
    }

    fun redraw(x0: Int = 0, y0: Int = 0, x1: Int = width, y1: Int = height) {
        val a = max(0, x0)
        val b = max(0, y0)
        val c = min(width, x1)
        val d = min(height, y1)
        if (c <= a || d <= b) return
        Liquify.renderArea(base, width, height, editor.field(), current, a, b, c, d)
        shown.setPixels(current, b * width + a, width, a, b, c - a, d - b)
        version++
    }
}

/** Background removal of one photo layer in progress. */
class CutoutSession(val layer: Int) {
    var remover by mutableStateOf<BackgroundRemover?>(null)
    var original by mutableStateOf<Bitmap?>(null)
    var result by mutableStateOf<Bitmap?>(null)
    var spec by mutableStateOf(Undo(CutoutSpec(auto = false)))
    var params by mutableStateOf(RefineParams())
    var brush by mutableStateOf(CutBrush.BOX)
    var size by mutableFloatStateOf(0.03f)
    var tolerance by mutableFloatStateOf(0.35f)
    var showOriginal by mutableStateOf(false)
    var working by mutableStateOf(true)
    var problem by mutableStateOf<String?>(null)
    var closed = false
        private set
    var job: Job? = null

    fun close() {
        closed = true
        job?.cancel()
        val old = remover ?: return
        remover = null
        CoroutineScope(Dispatchers.Default).launch { old.release() }
    }
}

private data class RenderRequest(val document: PhotoDocument, val side: Int)

/** The state of one photo editing session. */
class PhotoModel(app: Application) : AndroidViewModel(app) {
    val services: Services = (app as MediaStudioApp).services
    val renderer = PhotoRenderer(app)
    private val directory = File(app.cacheDir, "editor/photo-${System.nanoTime()}")

    var history by mutableStateOf<Undo<PhotoDocument>?>(null)
        private set
    private var draft by mutableStateOf<PhotoDocument?>(null)

    /** The picture as it should be shown now. */
    val document: PhotoDocument? get() = draft ?: working ?: history?.present

    /** The last finished state, which unfinished changes start from. */
    val committed: PhotoDocument? get() = working ?: history?.present

    /**
     * Everything done inside one tool, from opening it to Apply, is one step of the history. While a
     * tool is open its changes live in [tool], a [ToolSession], and reach the history only on Apply.
     */
    private var tool by mutableStateOf<ToolSession<PhotoDocument>?>(null)
    private val working: PhotoDocument? get() = tool?.working

    val canUndo get() = tool?.canUndo == true || history?.canUndo == true
    val canRedo get() = tool?.canRedo == true || (history?.canRedo == true && working == null)

    var selected by mutableStateOf<Int?>(null)
    var panel by mutableStateOf<PhotoPanel?>(null)
        private set
    var preview by mutableStateOf<Bitmap?>(null)
        private set
    var original by mutableStateOf<Bitmap?>(null)
        private set
    var busy by mutableStateOf<String?>(null)
        private set
    var message by mutableStateOf<String?>(null)
    var name by mutableStateOf("photo")
        private set
    var saved by mutableStateOf(false)

    var crop by mutableStateOf<CropSession?>(null)
        private set
    var cropRegion by mutableStateOf(Region.FULL)
    /** The shape the crop corners keep. */
    var cropAspect by mutableStateOf(CropAspect.FREE)
    var perspective by mutableStateOf<PerspectiveSession?>(null)
    var liquify by mutableStateOf<LiquifySession?>(null)
        private set
    var quad by mutableStateOf(Quad())
    var cutout by mutableStateOf<CutoutSession?>(null)
        private set

    // Brush settings are kept between visits.
    var brush by mutableStateOf(BrushKind.PEN)
    /** What a drag draws: the finger's path or a shape. */
    var drawShape by mutableStateOf(com.mediastudio.image.studio.DrawShape.FREE)
    var shapeFill by mutableStateOf(false)
    var brushColor by mutableStateOf(0xFF2F7BFF.toInt())
    var brushSize by mutableFloatStateOf(0.012f)
    var brushOpacity by mutableFloatStateOf(1f)
    var obscureStyle by mutableStateOf(ObscureStyle.BLUR)
    var obscureStrength by mutableFloatStateOf(0.5f)
    var obscureSize by mutableFloatStateOf(0.07f)
    private var drawingLayer: Int? = null

    var exportSettings by mutableStateOf(PhotoExportSettings())

    private val requests = MutableStateFlow<RenderRequest?>(null)

    /** Longest side of the on-screen preview. */
    private var previewSide = 1280

    init {
        viewModelScope.launch {
            // A state flow keeps only the newest value, so slow renders skip stale requests.
            requests.filterNotNull().collect { request ->
                try {
                    preview = render(request.document, request.side)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    message = Errors.describe(e)
                }
            }
        }
    }

    private suspend fun render(document: PhotoDocument, side: Int): Bitmap {
        val scale = min(1f, side.toFloat() / max(document.width, document.height))
        return renderer.render(document, scale, min(services.device.maxImagePixels(), side * side))
    }

    private fun refresh() {
        val current = document ?: return
        requests.value = RenderRequest(current, previewSide)
    }

    val layer: Layer? get() = document?.layer(selected)

    /** The photo that picture-wide tools act on: the selected one, otherwise the lowest. */
    val targetImage: ImageLayer?
        get() = (layer as? ImageLayer) ?: document?.layers?.filterIsInstance<ImageLayer>()?.firstOrNull()

    val changed get() = (history?.canUndo == true && !saved) || working != null

    // ------------------------------------------------------------ history

    private fun start(next: PhotoDocument) {
        history = Undo(next)
        draft = null
        tool = null
        selected = null
        panel = null
        opened = next
        comparing?.cancel()
        comparing = null
        original = null
        refresh()
    }

    private var opened: PhotoDocument? = null
    private var comparing: Job? = null

    /**
     * Draws the picture as it was opened, for comparing. This waits for the first change, so that
     * opening a photo renders it only once.
     */
    private fun prepareOriginal() {
        val first = opened ?: return
        if (comparing != null) return
        comparing = viewModelScope.launch { original = render(first, previewSide) }
    }

    /** Shows a change without recording it, for example while a slider moves. */
    fun adjust(change: (PhotoDocument) -> PhotoDocument) {
        val base = committed ?: return
        draft = change(base)
        refresh()
    }

    /** True while the nudge pad is showing for the selected layer. */
    var nudging by mutableStateOf(false)
    private var nudgedX = 0f
    private var nudgedY = 0f

    /** One nudge step in canvas pixels: small, and the same for every object on this canvas. */
    val nudgeStep: Float get() = document?.let { maxOf(1, minOf(it.width, it.height) / 270).toFloat() } ?: 1f

    /** Moves the selected layer one step along an axis (-1, 0 or 1). A held arrow calls this repeatedly. */
    fun nudge(sx: Int, sy: Int) {
        val id = selected ?: return
        val base = committed?.layer(id) ?: return
        if (base.locked) return
        nudgedX += sx * nudgeStep
        nudgedY += sy * nudgeStep
        val t = base.transform
        val moved = base.update(transform = t.copy(x = t.x + nudgedX, y = t.y + nudgedY))
        adjust { it.replace(moved) }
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
            history = history?.push(next)
            saved = false
        }
        draft = null
        refresh()
        prepareOriginal()
    }

    /** Starts one history step that lasts until the tool is applied or cancelled. */
    private fun beginSession() {
        if (tool == null) tool = history?.present?.let { ToolSession.begin(it) }
    }

    /** Records everything the tool did as a single step. */
    private fun finishSession() {
        val result = working
        tool = null
        if (result != null) {
            history = history?.push(result)
            saved = false
        }
    }

    /** Drops everything the tool did since it was opened. */
    private fun discardSession() {
        tool = null
        draft = null
        refresh()
    }

    fun edit(change: (PhotoDocument) -> PhotoDocument) {
        adjust(change)
        commit()
    }

    fun undo() {
        // Inside a tool, undo first takes back what the tool did; it stays open.
        val open = tool
        if (open != null && (open.canUndo || draft != null)) {
            if (draft == null) tool = open.undo()
            draft = null
            refresh()
            return
        }
        finishSession()
        closeSessions()
        draft = null
        drawingLayer = null
        history = history?.undo()
        if (document?.layer(selected) == null) selected = null
        refresh()
        if (panel != null && panel !in SELF_RECORDING) beginSession()
    }

    fun redo() {
        val open = tool
        if (open != null && open.canRedo) {
            tool = open.redo()
            draft = null
            refresh()
            return
        }
        finishSession()
        closeSessions()
        draft = null
        drawingLayer = null
        history = history?.redo()
        if (document?.layer(selected) == null) selected = null
        refresh()
        if (panel != null && panel !in SELF_RECORDING) beginSession()
    }

    // ------------------------------------------------------------ opening and adding

    private fun load(label: String, block: suspend () -> Unit) {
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

    fun open(uri: Uri) = load("Opening photo") {
        val context = getApplication<Application>()
        val file = SourceFiles.describe(context, uri)
        val info = ImageCodec.info(context, uri)
        name = Format.baseName(file.name)
        start(PhotoDocument.of(uri.toString(), info.width, info.height))
    }

    /** Starts an empty design; a null [color] leaves the background transparent. */
    fun blank(width: Int, height: Int, color: Int?) {
        name = "design"
        start(PhotoDocument.blank(width, height, color))
    }

    fun addPhoto(uri: Uri) = load("Adding photo") {
        val info = ImageCodec.info(getApplication<Application>(), uri)
        edit { d ->
            val fit = min(d.width * 0.7f / info.width, d.height * 0.7f / info.height)
            d.add { id -> ImageLayer(id, uri.toString(), info.width, info.height, d.centre(fit)) }
        }
        selected = document?.layers?.lastOrNull()?.id
    }

    fun addText() {
        edit { d ->
            val size = min(d.width, d.height) * 0.09f
            d.add { id -> TextLayer(id, "Your text", TextStyle(size = size, outline = 0.06f), d.centre()) }
        }
        selected = document?.layers?.lastOrNull()?.id
        panel = PhotoPanel.TEXT
        beginSession()
    }

    fun addSticker(sticker: String) {
        edit { d ->
            val scale = min(d.width, d.height) * 0.3f / 200f
            d.add { id -> StickerLayer(id, sticker, d.centre(scale)) }
        }
        selected = document?.layers?.lastOrNull()?.id
    }


    // ------------------------------------------------------------ panels

    fun open(next: PhotoPanel) {
        nudging = false
        commit()
        finishSession()
        closeSessions()
        drawingLayer = null
        when (next) {
            PhotoPanel.CROP -> startCrop(layer as? ImageLayer)
            PhotoPanel.PERSPECTIVE -> targetImage?.let { startPerspective(it) } ?: return
            PhotoPanel.STRETCH -> targetImage?.let { startLiquify(it) } ?: return
            PhotoPanel.CUTOUT -> targetImage?.let { startCutout(it) } ?: return
            PhotoPanel.DRAW, PhotoPanel.BLUR -> selected = null
            PhotoPanel.ADJUST, PhotoPanel.FILTERS, PhotoPanel.EFFECTS -> targetImage?.let { selected = it.id } ?: return
            PhotoPanel.EXPORT -> if (!services.jobs.isBusy) services.jobs.reset()
            else -> Unit
        }
        panel = next
        if (next !in SELF_RECORDING) beginSession()
    }

    /** Keeps the open tool's result and closes it. */
    fun done() {
        when (panel) {
            PhotoPanel.CROP -> applyCrop()
            PhotoPanel.PERSPECTIVE -> applyPerspective()
            PhotoPanel.STRETCH -> applyLiquify()
            PhotoPanel.CUTOUT -> {
                applyCutout()
                return
            }
            else -> {
                commit()
                finishSession()
            }
        }
        close()
    }

    /** Leaves the open tool, dropping changes that were not recorded yet. */
    fun close() {
        closeSessions()
        drawingLayer = null
        discardSession()
        panel = null
    }

    private fun closeSessions() {
        crop = null
        perspective = null
        liquify = null
        cutout?.close()
        cutout = null
        if (panel == PhotoPanel.CROP || panel == PhotoPanel.PERSPECTIVE || panel == PhotoPanel.CUTOUT || panel == PhotoPanel.STRETCH) panel = null
    }

    // ------------------------------------------------------------ crop and perspective

    /** True when a photo covers the canvas exactly, so the canvas should follow its shape. */
    private fun fills(d: PhotoDocument, layer: ImageLayer): Boolean {
        val t = layer.transform
        val (w, h) = layer.size
        return d.layers.firstOrNull()?.id == layer.id && t.rotation == 0f && t.scale == 1f &&
            t.stretchX == 1f && t.stretchY == 1f && w == d.width && h == d.height &&
            kotlin.math.abs(t.x - d.width / 2f) < 1f && kotlin.math.abs(t.y - d.height / 2f) < 1f
    }

    private fun replaceImage(d: PhotoDocument, old: ImageLayer, next: ImageLayer): PhotoDocument {
        if (!fills(d, old)) return d.replace(next)
        val (w, h) = next.size
        val resized = d.extend(w, h)
        return resized.replace(next.update(transform = next.transform.copy(x = w / 2f, y = h / 2f)))
    }

    private fun startCrop(target: ImageLayer?) {
        val current = history?.present ?: return
        cropRegion = Region.FULL
        cropAspect = CropAspect.FREE
        load("Preparing") {
            // A photo that is the whole canvas is cropped as the canvas, which also trims other layers.
            if (target != null && !fills(current, target)) {
                val picture = withContext(Dispatchers.Default) {
                    val decoded = ImageCodec.decode(getApplication(), Uri.parse(target.uri), PREVIEW_PIXELS).bitmap
                    Treatments.apply(decoded, ImageTreatment(quad = target.treatment.quad,
                        look = target.treatment.look, effects = target.treatment.effects))
                }
                cropRegion = target.treatment.crop
                crop = CropSession(target.id, picture)
            } else {
                crop = CropSession(null, render(current, previewSide))
            }
        }
    }

    private fun startLiquify(target: ImageLayer) {
        selected = target.id
        load("Preparing") {
            val session = withContext(Dispatchers.Default) {
                val decoded = ImageCodec.decode(getApplication(), Uri.parse(target.uri), LIQUIFY_PIXELS).bitmap
                // The picture as it looks without the distortion; the field is applied on top of it.
                val flat = Treatments.apply(decoded, target.treatment.copy(warp = null))
                val w = flat.width
                val h = flat.height
                val pixels = IntArray(w * h)
                flat.getPixels(pixels, 0, w, 0, 0, w, h)
                val old = target.treatment.warp
                val (cols, rows) = if (old != null) old.cols to old.rows else LiquifyEditor.grid(w, h)
                val editor = LiquifyEditor(cols, rows, h.toFloat() / w, old)
                val shown = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                LiquifySession(target.id, pixels, w, h, editor, shown).also { it.redraw() }
            }
            liquify = session
        }
    }

    /** Stores the distortion with the photo; the full size picture is warped when it is rendered. */
    private fun applyLiquify() {
        val session = liquify ?: return
        val field = session.editor.field().takeUnless { it.isIdentity }
        edit { d ->
            val old = d.layer(session.layer) as? ImageLayer ?: return@edit d
            if (old.treatment.warp == null && field == null) d
            else d.replace(old.copy(treatment = old.treatment.copy(warp = field)))
        }
    }

    private fun applyCrop() {
        val session = crop ?: return
        val region = cropRegion
        edit { d ->
            val id = session.layer
            if (id == null) d.crop(region)
            else {
                val old = d.layer(id) as? ImageLayer ?: return@edit d
                d.replace(old.copy(treatment = old.treatment.copy(crop = region, warp = null)))
            }
        }
    }

    private fun startPerspective(target: ImageLayer) {
        selected = target.id
        // The corners start on the picture's own corners; applying replaces any earlier perspective.
        quad = Quad()
        load("Preparing") {
            val picture = ImageCodec.decode(getApplication(), Uri.parse(target.uri), PREVIEW_PIXELS).bitmap
            perspective = PerspectiveSession(target.id, picture)
        }
    }

    private fun applyPerspective() {
        val session = perspective ?: return
        if (!quad.isValid) {
            message = "Those corners cross over, so the perspective was not changed."
            return
        }
        val next = PerspectiveFit.sourceQuad(quad, session.picture.width, session.picture.height)
        edit { d ->
            val old = d.layer(session.layer) as? ImageLayer ?: return@edit d
            if (old.treatment.quad == next) d
            else replaceImage(d, old, old.copy(treatment = old.treatment.copy(quad = next, crop = Region.FULL, warp = null)))
        }
    }

    // ------------------------------------------------------------ background removal

    private fun startCutout(target: ImageLayer) {
        selected = target.id
        val session = CutoutSession(target.id)
        cutout = session
        viewModelScope.launch {
            try {
                val decoded = ImageCodec.decode(getApplication(), Uri.parse(target.uri), services.device.maxImagePixels())
                val mode = services.settings.current.processingMode
                val remover = withContext(Dispatchers.Default) { BackgroundRemover(decoded.bitmap, mode) }
                session.original = withContext(Dispatchers.Default) {
                    Bitmap.createScaledBitmap(decoded.bitmap, remover.previewWidth, remover.previewHeight, true)
                }
                if (session.closed) remover.release()
                else {
                    session.remover = remover
                    refreshCutout()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                session.problem = Errors.describe(e)
                session.working = false
            }
        }
    }

    fun refreshCutout() {
        val session = cutout ?: return
        val engine = session.remover ?: return
        session.job?.cancel()
        session.job = viewModelScope.launch {
            delay(80)
            session.working = true
            session.problem = null
            try {
                session.result = engine.preview(session.spec.present, session.params)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                session.problem = Errors.describe(e)
            }
            session.working = false
        }
    }

    private fun applyCutout() {
        val session = cutout ?: return
        val engine = session.remover ?: return
        load("Removing background") {
            val result = engine.export(session.spec.present, session.params)
            val width = result.width
            val height = result.height
            val file = withContext(Dispatchers.IO) {
                directory.mkdirs()
                File(directory, "cutout-${System.nanoTime()}.png").also { target ->
                    target.outputStream().buffered().use { ImageCodec.encode(result, ImageFormat.PNG, 100, it) }
                    result.recycle()
                }
            }
            if (cutout !== session) return@load
            edit { d ->
                val old = d.layer(session.layer) as? ImageLayer ?: return@edit d
                // The cut-out may be smaller than the original on devices with little memory.
                val keep = old.sourceWidth.toFloat() / width
                d.replace(
                    old.copy(
                        uri = Uri.fromFile(file).toString(), sourceWidth = width, sourceHeight = height,
                        transform = old.transform.copy(scale = old.transform.scale * keep),
                    )
                )
            }
            close()
        }
    }

    // ------------------------------------------------------------ drawing

    /** Adds a shape dragged from ([x0], [y0]) to ([x1], [y1]) in canvas pixels as an object that can still be edited. */
    fun addShape(shape: com.mediastudio.image.studio.DrawShape, x0: Float, y0: Float, x1: Float, y1: Float, widthPx: Float) {
        val w = kotlin.math.abs(x1 - x0)
        val h = kotlin.math.abs(y1 - y0)
        val shapeLayer = { id: Int, centre: Transform ->
            com.mediastudio.image.studio.ShapeLayer(
                id, shape, w, h, brushColor, widthPx, shapeFill, centre.copy(
                    flipX = x1 < x0 && (shape == com.mediastudio.image.studio.DrawShape.LINE || shape == com.mediastudio.image.studio.DrawShape.ARROW),
                    flipY = y1 < y0 && (shape == com.mediastudio.image.studio.DrawShape.LINE || shape == com.mediastudio.image.studio.DrawShape.ARROW),
                ), opacity = brushOpacity,
            )
        }
        edit { d -> d.add { id -> shapeLayer(id, Transform((x0 + x1) / 2f, (y0 + y1) / 2f)) } }
        selected = document?.let { it.nextId - 1 }
        panel = PhotoPanel.SHAPE
    }

    /** Changes the selected shape; shown at once, kept on [commit]. */
    fun changeShape(change: (com.mediastudio.image.studio.ShapeLayer) -> com.mediastudio.image.studio.ShapeLayer) {
        val id = selected ?: return
        adjust { d ->
            val old = d.layer(id) as? com.mediastudio.image.studio.ShapeLayer ?: return@adjust d
            d.replace(change(old))
        }
    }

    /** Adds a finished stroke, given in canvas coordinates, to the drawing or blur layer. */
    fun paint(stroke: Stroke) {
        val obscure = panel == PhotoPanel.BLUR
        edit { d ->
            val existing = d.layer(drawingLayer)
            val fits = if (obscure) existing is ObscureLayer && existing.style == obscureStyle &&
                existing.strength == obscureStrength else existing is DrawLayer
            val target = if (fits) existing!! else {
                val next = d.add { id ->
                    if (obscure) ObscureLayer(
                        id, d.width.toFloat(), d.height.toFloat(), obscureStyle, obscureStrength, emptyList(), d.centre(),
                    ) else DrawLayer(id, d.width.toFloat(), d.height.toFloat(), emptyList(), d.centre())
                }
                drawingLayer = d.nextId
                return@edit next.replace(append(next.layers.last(), stroke))
            }
            d.replace(append(target, stroke))
        }
    }

    /** Converts canvas points into the layer's own coordinates and appends the stroke. */
    private fun append(layer: Layer, stroke: Stroke): Layer {
        val points = ArrayList<Float>(stroke.points.size)
        for (i in 0 until stroke.count) {
            val (x, y) = layer.transform.toLocal(stroke.points[i * 2], stroke.points[i * 2 + 1])
            points.add(x)
            points.add(y)
        }
        val local = stroke.copy(points = points, width = stroke.width / max(0.01f, kotlin.math.abs(layer.transform.scale)))
        return when (layer) {
            is DrawLayer -> layer.copy(strokes = layer.strokes + local)
            is ObscureLayer -> layer.copy(strokes = layer.strokes + local)
            else -> layer
        }
    }

    // ------------------------------------------------------------ treatments

    fun treat(change: (ImageTreatment) -> ImageTreatment) {
        val id = selected ?: return
        adjust { d ->
            val old = d.layer(id) as? ImageLayer ?: return@adjust d
            d.replace(old.copy(treatment = change(old.treatment)))
        }
    }

    /**
     * Chooses the effect of the selected photo. Effects work like radio buttons: the new one replaces
     * whatever was chosen before, and choosing the same one again, or null, clears it.
     */
    fun chooseEffect(effect: Effect?) {
        treat { t ->
            val chosen = t.effects.singleOrNull()?.effect
            t.copy(
                effects = if (effect == null || chosen == effect) emptyList()
                else listOf(com.mediastudio.image.studio.EffectUse(effect, effect.defaultAmount)),
            )
        }
        commit()
    }

    /** Chooses the filter of the selected photo; choosing the same one again clears it. */
    fun chooseFilter(id: String) {
        treat { t ->
            val clear = id == "none" || t.look.filterId == id
            t.copy(look = t.look.copy(filterId = if (clear) "none" else id))
        }
        commit()
    }

    // ------------------------------------------------------------ export and batch

    fun export(): Boolean {
        val target = committed ?: return false
        val settings = exportSettings
        val device = services.device
        val context = getApplication<Application>()
        val title = name
        val started = services.jobs.start(TOOL, "Photo editor", title, target.width.toLong() * target.height * 2) {
            val own = PhotoRenderer(context)
            try {
                PhotoExporter(own, device).export(this, target, settings, "$title-edited")
            } finally {
                own.release()
            }
        }
        if (started) saved = true
        return started
    }

    /** Applies the selected photo's colours and effects to other files and saves them. */
    fun applyToOthers(uris: List<Uri>): Boolean {
        val source = targetImage ?: return false
        val treatment = ImageTreatment(look = source.treatment.look, effects = source.treatment.effects)
        val settings = exportSettings
        val device = services.device
        val context = getApplication<Application>()
        return services.jobs.start(TOOL, "Batch photo look", "${uris.size} photos") {
            val files = uris.map { SourceFiles.describe(context, it) }
            forEach(files, { it.name }) { file ->
                progress.stage("Editing ${file.name}")
                val maxPixels = device.maxImagePixels()
                val decoded = ImageCodec.decode(context, file.uri, maxPixels).bitmap
                val result = withContext(Dispatchers.Default) { Treatments.apply(decoded, treatment) }
                val wanted = settings.longEdge?.let { it.toFloat() / max(result.width, result.height) } ?: 1f
                val scaled = if (wanted < 1f) Bitmap.createScaledBitmap(
                    result, max(1, (result.width * wanted).toInt()), max(1, (result.height * wanted).toInt()), true,
                ) else result
                val format = settings.format
                val output = newOutput("${Format.baseName(file.name)}-edited.${format.extension}")
                output.outputStream().buffered().use { ImageCodec.encode(scaled, format, settings.quality, it) }
                if (scaled !== result) scaled.recycle()
                if (result !== decoded) result.recycle()
                decoded.recycle()
            }
        }
    }

    /** A small copy of the target photo before colour changes, for filter thumbnails. */
    suspend fun thumbnail(layer: ImageLayer): Bitmap = withContext(Dispatchers.Default) {
        val decoded = ImageCodec.decode(getApplication(), Uri.parse(layer.uri), 60_000).bitmap
        val shaped = Treatments.apply(decoded, ImageTreatment(layer.treatment.quad, layer.treatment.crop))
        val side = 132
        val scale = side.toFloat() / sqrt(shaped.width.toFloat() * shaped.height).coerceAtLeast(1f)
        Bitmap.createScaledBitmap(
            shaped, max(1, (shaped.width * scale).toInt()), max(1, (shaped.height * scale).toInt()), true,
        )
    }

    override fun onCleared() {
        cutout?.close()
        val folder = directory
        // A running export may still be reading edited pictures; leftovers are removed at the next start.
        if (!services.jobs.isBusy) CoroutineScope(Dispatchers.IO).launch { folder.deleteRecursively() }
    }

    companion object {
        const val TOOL = "photo-editor"
        private const val PREVIEW_PIXELS = 1_600_000
        private const val LIQUIFY_PIXELS = 1_000_000
    }
}
