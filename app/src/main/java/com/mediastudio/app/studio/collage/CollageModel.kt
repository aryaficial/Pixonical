package com.mediastudio.app.studio.collage

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.MediaStudioApp
import com.mediastudio.app.Services
import com.mediastudio.app.ui.loadPreview
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.SourceFiles
import com.mediastudio.core.Undo
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.collage.CellView
import com.mediastudio.image.collage.CellShape
import com.mediastudio.image.collage.CollageAspect
import com.mediastudio.image.collage.FreeItem
import com.mediastudio.image.collage.FreeLayout
import com.mediastudio.image.collage.CollageBackground
import com.mediastudio.image.collage.CollageGeometry
import com.mediastudio.image.collage.CollageRenderer
import com.mediastudio.image.collage.CollageStyle
import com.mediastudio.image.collage.CollageTemplates
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.math.max

/** Everything that makes up the collage and can be undone. */
data class CollageState(
    val uris: List<String> = emptyList(),
    val names: List<String> = emptyList(),
    val views: List<CellView> = emptyList(),
    val templateId: String = CollageTemplates.pick(1).id,
    val style: CollageStyle = CollageStyle(),
    /** Freestyle: the pictures lie loose on the page instead of filling the cells of a layout. */
    val free: Boolean = false,
    /** One per picture, in the same order; later pictures are in front. */
    val items: List<FreeItem> = emptyList(),
) {
    val template get() = CollageTemplates.byId(templateId) ?: CollageTemplates.pick(uris.size.coerceAtLeast(1))
}

enum class CollagePanel(val title: String) {
    LAYOUT("Layout"), PHOTOS("Photos"), STYLE("Spacing"), BACKGROUND("Background"), RATIO("Canvas"), CELLS("Outline"), EXPORT("Export")
}

class CollageModel(app: Application) : AndroidViewModel(app) {
    val services: Services = (app as MediaStudioApp).services

    var history by mutableStateOf(Undo(CollageState()))
        private set
    private var draft by mutableStateOf<CollageState?>(null)
    val state: CollageState get() = draft ?: history.present
    val committed: CollageState get() = history.present

    var selected by mutableIntStateOf(-1)
    var panel by mutableStateOf<CollagePanel?>(null)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
        private set
    private var saved = false
    val changed get() = history.canUndo && !saved

    /** Pictures for the screen, by address. */
    val previews = mutableStateMapOf<String, Bitmap>()

    // Export settings.
    var format by mutableStateOf(ImageFormat.JPEG)
    var quality by mutableFloatStateOf(92f)
    var longSide by mutableIntStateOf(2048)
    var name by mutableStateOf("collage")

    /** Which cell a picture picker is filling: -1 adds new pictures. */
    var replacing by mutableIntStateOf(-1)

    // ------------------------------------------------------------ history

    /** Keeps one freestyle item for every picture. */
    private fun synced(state: CollageState): CollageState {
        val n = state.uris.size
        if (state.items.size == n) return state
        val items = if (state.items.size > n) state.items.take(n)
        else state.items + (state.items.size until n).map { FreeLayout.scatter(it, n) }
        return state.copy(items = items)
    }

    private fun push(next: CollageState) {
        draft = null
        history = history.push(synced(next))
        saved = false
    }

    /** Makes the draft permanent; call when a drag or slider is released. */
    fun commit() {
        draft?.let { push(it) }
    }

    fun undo() {
        draft = null
        history = history.undo()
        selected = selected.coerceAtMost(history.present.uris.lastIndex)
    }

    fun redo() {
        draft = null
        history = history.redo()
        selected = selected.coerceAtMost(history.present.uris.lastIndex)
    }

    // ------------------------------------------------------------ pictures

    fun add(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val replace = replacing
        replacing = -1
        viewModelScope.launch {
            busy = true
            try {
                val context = getApplication<Application>()
                var now = committed
                if (replace in now.uris.indices) {
                    val uri = uris.first()
                    val file = SourceFiles.describe(context, uri)
                    load(uri.toString())
                    now = now.copy(
                        uris = now.uris.toMutableList().also { it[replace] = uri.toString() },
                        names = now.names.toMutableList().also { it[replace] = file.name },
                        views = now.views.toMutableList().also { it[replace] = CellView() },
                    )
                } else {
                    val room = CollageTemplates.MAX - now.uris.size
                    if (room <= 0) {
                        message = "A collage holds up to ${CollageTemplates.MAX} pictures."
                        return@launch
                    }
                    val taken = uris.take(room)
                    if (uris.size > room) message = "Only the first $room pictures were added. A collage holds up to ${CollageTemplates.MAX}."
                    val names = taken.map { SourceFiles.describe(context, it).name }
                    taken.forEach { load(it.toString()) }
                    val all = now.uris + taken.map { it.toString() }
                    now = now.copy(
                        uris = all,
                        names = now.names + names,
                        views = now.views + taken.map { CellView() },
                        templateId = CollageTemplates.pick(all.size, now.templateId.takeIf { now.uris.isNotEmpty() }).id,
                    )
                }
                push(now)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                busy = false
            }
        }
    }

    private suspend fun load(uri: String) {
        if (previews.containsKey(uri)) return
        val bitmap = loadPreview(getApplication(), Uri.parse(uri), PREVIEW_PIXELS)
            ?: throw com.mediastudio.core.MediaException("A picture could not be read.")
        previews[uri] = bitmap
    }

    fun remove(index: Int) {
        val now = committed
        if (index !in now.uris.indices) return
        val uris = now.uris.filterIndexed { i, _ -> i != index }
        selected = -1
        if (uris.isEmpty()) {
            push(CollageState(style = now.style))
            return
        }
        push(
            now.copy(
                uris = uris,
                names = now.names.filterIndexed { i, _ -> i != index },
                views = now.views.filterIndexed { i, _ -> i != index },
                items = now.items.filterIndexed { i, _ -> i != index },
                templateId = CollageTemplates.pick(uris.size, now.templateId).id,
            )
        )
    }

    /** Moves the picture in cell [index] by [step] places; its zoom and position go with it. */
    fun move(index: Int, step: Int) {
        val now = committed
        val to = index + step
        if (index !in now.uris.indices || to !in now.uris.indices) return
        fun <T> List<T>.swapped() = toMutableList().also { val t = it[index]; it[index] = it[to]; it[to] = t }
        push(now.copy(uris = now.uris.swapped(), names = now.names.swapped(), views = now.views.swapped(), items = now.items.swapped()))
        selected = to
    }

    fun shuffle() {
        val now = committed
        if (now.uris.size < 2) return
        val order = now.uris.indices.shuffled()
        push(
            now.copy(
                uris = order.map { now.uris[it] },
                names = order.map { now.names[it] },
                views = order.map { now.views[it] },
                items = order.map { now.items.getOrElse(it) { FreeItem() } },
            )
        )
        selected = -1
    }

    // ------------------------------------------------------------ freestyle

    fun free(on: Boolean) {
        if (committed.free == on) return
        selected = -1
        push(committed.copy(free = on))
    }

    /** Places the pictures again in a fresh loose arrangement. */
    fun scatter() {
        val now = committed
        val n = now.uris.size
        push(now.copy(items = (0 until n).map { FreeLayout.scatter((it + (System.nanoTime() % 5).toInt()) % n, n).copy(rotation = ((it * 53 + System.nanoTime() % 23) % 17 - 8).toFloat()) }))
    }

    /** Moves, turns or resizes one freestyle picture while the fingers are down. */
    fun freeing(index: Int, item: FreeItem) {
        val now = draft ?: committed
        if (index !in now.items.indices) return
        draft = now.copy(items = now.items.toMutableList().also { it[index] = item.normalised() })
    }

    fun changeItem(index: Int, change: (FreeItem) -> FreeItem) {
        val now = committed
        if (index !in now.items.indices) return
        push(now.copy(items = now.items.toMutableList().also { it[index] = change(it[index]).normalised() }))
    }

    /** Brings a picture in front of all the others. */
    fun toFront(index: Int) {
        val now = committed
        if (index !in now.uris.indices || index == now.uris.lastIndex) return
        val order = now.uris.indices.filter { it != index } + index
        push(
            now.copy(
                uris = order.map { now.uris[it] }, names = order.map { now.names[it] },
                views = order.map { now.views[it] }, items = order.map { now.items[it] },
            )
        )
        selected = now.uris.lastIndex
    }

    fun toBack(index: Int) {
        val now = committed
        if (index !in now.uris.indices || index == 0) return
        val order = listOf(index) + now.uris.indices.filter { it != index }
        push(
            now.copy(
                uris = order.map { now.uris[it] }, names = order.map { now.names[it] },
                views = order.map { now.views[it] }, items = order.map { now.items[it] },
            )
        )
        selected = 0
    }

    /** Draws every picture in one outline, or each as its layout says when [shape] is null. */
    fun outline(shape: CellShape?) = style(committed.style.copy(shape = shape))

    // ------------------------------------------------------------ look

    fun template(id: String) {
        push(committed.copy(templateId = id))
    }

    /** Changes the style while a slider moves; [commit] keeps it. */
    fun styling(style: CollageStyle) {
        draft = committed.copy(style = style)
    }

    fun style(style: CollageStyle) {
        push(committed.copy(style = style))
    }

    fun background(background: CollageBackground) = style(committed.style.copy(background = background))

    fun aspect(aspect: CollageAspect) = style(committed.style.copy(aspect = aspect))

    /** Moves or zooms a picture inside its cell while the fingers are down. */
    fun viewing(index: Int, view: CellView) {
        val now = draft ?: committed
        if (index !in now.views.indices) return
        draft = now.copy(views = now.views.toMutableList().also { it[index] = view.normalised() })
    }

    fun resetView(index: Int) {
        val now = committed
        if (index !in now.views.indices) return
        push(now.copy(views = now.views.toMutableList().also { it[index] = CellView() }))
    }

    // ------------------------------------------------------------ export

    fun export(): Boolean {
        commit()
        val now = committed
        if (now.uris.isEmpty()) return false
        val context = getApplication<Application>()
        val side = longSide
        val kind = format
        val q = quality.toInt()
        val title = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "collage" }
        val started = services.jobs.start(TOOL, "Collage", title, side.toLong() * side * 2) {
            progress.stage("Building the collage")
            val (w, h) = CollageGeometry.canvas(now.style.aspect, side)
            val template = now.template
            var drawn = 0
            val bitmap = CollageRenderer.render(
                template, now.style, now.views, w, h,
                items = if (now.free) now.items else null,
                load = { i, cell, view ->
                    progress.update(drawn.toFloat() / now.uris.size)
                    drawn++
                    val pixels = (cell.width * cell.height * max(1f, view.zoom * view.zoom) * 1.4f).toInt().coerceIn(400_000, 9_000_000)
                    runBlocking { ImageCodec.decode(context, Uri.parse(now.uris[i]), pixels).bitmap }
                },
                release = { if (!it.isRecycled) it.recycle() },
            )
            progress.stage("Saving")
            val file = newOutput("$title.${kind.extension}")
            file.outputStream().buffered().use { ImageCodec.encode(bitmap, kind, q, it) }
            bitmap.recycle()
            note("${w} × ${h} · ${Format.bytes(file.length())}")
        }
        if (started) saved = true
        return started
    }

    companion object {
        const val TOOL = "collage"
        private const val PREVIEW_PIXELS = 1_200_000
    }
}
