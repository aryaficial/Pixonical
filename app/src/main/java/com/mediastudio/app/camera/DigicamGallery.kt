package com.mediastudio.app.camera

import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import com.mediastudio.app.studio.video.IconAction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.viewinterop.AndroidView
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.widget.VideoView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.lazy.items as rowItems
import com.mediastudio.app.studio.RoundButton
import com.mediastudio.image.camera.Cameras
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.rememberOutputActions
import com.mediastudio.app.ui.rememberPreview
import com.mediastudio.app.ui.toast
import com.mediastudio.core.Errors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withPermit
import java.text.DateFormat
import java.util.Date

/** Pictures of the gallery kept in memory, read a few at a time, so scrolling back and forth never decodes twice. */
private object GalleryThumbs {
    private val cache = object : android.util.LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 8 / 1024).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount / 1024
    }
    private val gate = kotlinx.coroutines.sync.Semaphore(3)

    private fun key(photo: DigicamPhoto, pixels: Int) = "${photo.uri}:${photo.taken}:$pixels"

    fun peek(photo: DigicamPhoto, pixels: Int): Bitmap? = cache.get(key(photo, pixels))

    suspend fun load(context: Context, photo: DigicamPhoto, pixels: Int): Bitmap? {
        peek(photo, pixels)?.let { return it }
        return gate.withPermit {
            peek(photo, pixels) ?: (if (photo.video) frame(photo) else com.mediastudio.app.ui.loadPreview(context, photo.uri, pixels))
                ?.also { cache.put(key(photo, pixels), it) }
        }
    }

    private suspend fun frame(photo: DigicamPhoto): Bitmap? = withContext(Dispatchers.IO) {
        val reader = MediaMetadataRetriever()
        try {
            val path = photo.file?.absolutePath ?: return@withContext null
            reader.setDataSource(path)
            val first = reader.getFrameAtTime(0) ?: return@withContext null
            val k = 320f / maxOf(first.width, first.height)
            if (k >= 1f) first else Bitmap.createScaledBitmap(first, maxOf(1, (first.width * k).toInt()), maxOf(1, (first.height * k).toInt()), true)
                .also { first.recycle() }
        } catch (_: Exception) {
            null
        } finally {
            reader.release()
        }
    }
}

/** The picture of a photo, or the first frame of a clip. Kept in memory; shown at once when already read. */
@Composable
private fun rememberThumb(photo: DigicamPhoto, pixels: Int): Bitmap? {
    val context = LocalContext.current
    val bitmap by produceState(GalleryThumbs.peek(photo, pixels), photo.uri, pixels) {
        if (value == null) value = GalleryThumbs.load(context, photo, pixels)
    }
    return bitmap
}

/**
 * Every photo and video the Digicam has made, newest first or grouped by camera. Pictures kept inside the
 * app can be copied to the phone's gallery at any time.
 */
@Composable
fun DigicamGallery(onClose: () -> Unit, onEdit: (Uri) -> Unit, onImport: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val actions = rememberOutputActions()
    var refresh by remember { mutableIntStateOf(0) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var album by rememberSaveable { mutableStateOf<String?>(null) }
    var open by remember { mutableStateOf<String?>(null) }
    var deleting by remember { mutableStateOf<List<DigicamPhoto>?>(null) }
    var selecting by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf(setOf<String>()) }
    var working by remember { mutableStateOf(false) }
    fun stopSelecting() {
        selecting = false
        picked = emptySet()
    }
    fun toggle(photo: DigicamPhoto) {
        val id = photo.uri.toString()
        picked = if (id in picked) picked - id else picked + id
    }
    val photos by produceState<List<DigicamPhoto>?>(null, refresh, DigicamStore.revision) { value = DigicamStore.list(context) }
    // Android may ask the person to confirm before it deletes a file from the phone's gallery.
    var confirming by remember { mutableStateOf<List<DigicamPhoto>?>(null) }
    var consent by remember { mutableStateOf<androidx.activity.result.IntentSenderRequest?>(null) }
    fun remove(list: List<DigicamPhoto>) {
        scope.launch {
            working = true
            try {
                val request = DigicamStore.delete(context, list)
                if (request != null) {
                    confirming = list
                    consent = androidx.activity.result.IntentSenderRequest.Builder(request).build()
                } else {
                    stopSelecting()
                    refresh++
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, Errors.describe(e))
                refresh++
            } finally {
                working = false
            }
        }
    }
    fun saveAll(list: List<DigicamPhoto>) {
        scope.launch {
            working = true
            var saved = 0
            var already = 0
            try {
                for (photo in list) {
                    if (DigicamStore.isOnDevice(context, photo)) already++ else {
                        DigicamStore.exportToDevice(context, photo)
                        saved++
                    }
                }
                toast(context, "Saved $saved to the phone's gallery" + if (already > 0) ", $already already there" else "")
                stopSelecting()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(context, "Saved $saved. ${Errors.describe(e)}")
            } finally {
                working = false
                refresh++
            }
        }
    }
    val askSystem = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        val list = confirming
        confirming = null
        // Asking again removes the app's own files now that the gallery copies are gone.
        if (result.resultCode == android.app.Activity.RESULT_OK && list != null) remove(list) else refresh++
    }
    LaunchedEffect(consent) { consent?.let { consent = null; askSystem.launch(it) } }
    BackHandler {
        if (open != null) open = null else if (selecting) stopSelecting() else if (album != null) album = null else onClose()
    }

    val all = photos
    val shown = if (all == null) null else if (album != null) all.filter { it.camera == album } else all

    Column(Modifier.fillMaxSize().background(Ui.Stage)) {
        val title = if (selecting) "${picked.size} selected"
        else album?.let { id -> Cameras.all.firstOrNull { it.id == id }?.name } ?: "Digicam"
        TopBar(title, { if (selecting) stopSelecting() else if (album != null) album = null else onClose() }) {
            if (selecting) {
                val every = shown.orEmpty().map { it.uri.toString() }.toSet()
                AppButton(if (picked.containsAll(every)) "None" else "All", {
                    picked = if (picked.containsAll(every)) emptySet() else every
                })
            } else {
                if (!shown.isNullOrEmpty() && (tab == 0 || album != null)) AppButton("Select", { selecting = true })
                com.mediastudio.app.ui.IconButton(R.drawable.ic_t_addphoto, "Develop a photo from this phone", onImport)
            }
        }
        if (album == null) Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            listOf("Recent", "Album").forEachIndexed { index, name ->
                Column(
                    Modifier.clickable(role = Role.Tab) { tab = index; stopSelecting() }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Label(name, size = 15, bold = tab == index, color = if (tab == index) Ui.Text else Ui.Muted)
                    Box(Modifier.width(24.dp).height(3.dp).background(if (tab == index) Ui.Accent else Color.Transparent))
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                shown == null -> Hint("Loading")
                shown.isEmpty() && DigicamStore.pending.isEmpty() -> Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(R.drawable.ic_t_camera, null, size = 36, color = Ui.Muted)
                    Label("Nothing here yet", size = 16, bold = true)
                    Hint("Photos and videos made with the Digicam appear here.")
                }
                tab == 1 && album == null -> {
                    val groups = Cameras.all.mapNotNull { camera ->
                        val own = shown.filter { it.camera == camera.id }
                        if (own.isEmpty()) null else camera to own
                    }
                    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        rowItems(groups, key = { it.first.id }) { (camera, own) ->
                            Row(
                                Modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Surface)
                                    .clickable(role = Role.Button, onClickLabel = camera.name) { album = camera.id }.padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(Modifier.size(64.dp).clip(Ui.Corner).background(Ui.Raised)) { Cell(own[0], Modifier.fillMaxSize()) {} }
                                CameraArt(camera, Modifier.height(36.dp))
                                Column(Modifier.weight(1f)) {
                                    Label(camera.name, size = 15, bold = true, maxLines = 1)
                                    Hint("${own.size} ${if (own.size == 1) "item" else "items"}")
                                }
                            }
                        }
                        val other = shown.filter { it.camera == null }
                        if (other.isNotEmpty()) item {
                            Hint("${other.size} more are in the Recent tab.")
                        }
                    }
                }
                else -> LazyVerticalGrid(
                    GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.spacedBy(3.dp), verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    // A new shot looks like any other picture; it is replaced by its file without a gap.
                    val listed = shown.map { it.uri }.toSet()
                    val waiting = DigicamStore.pending.filter { it.uri == null || it.uri !in listed }
                    if (album == null && !selecting) items(waiting, key = { it.id }) { shot ->
                        Image(
                            shot.preview.asImageBitmap(), "New shot", Modifier.fillMaxWidth().aspectRatio(1f),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    items(shown, key = { it.uri.toString() }) { photo ->
                        val id = photo.uri.toString()
                        Cell(
                            photo, Modifier.fillMaxWidth().aspectRatio(1f),
                            checked = if (selecting) id in picked else null,
                            onHold = { selecting = true; toggle(photo) },
                        ) { if (selecting) toggle(photo) else open = id }
                    }
                }
            }
        }
        if (selecting) {
            val chosen = shown.orEmpty().filter { it.uri.toString() in picked }
            Row(
                Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                val enabled = chosen.isNotEmpty() && !working
                IconAction(R.drawable.ic_t_save, if (working) "Working" else "Save", Modifier.width(110.dp)) { if (enabled) saveAll(chosen) }
                IconAction(R.drawable.ic_t_trash, "Delete", Modifier.width(110.dp)) { if (enabled) deleting = chosen }
            }
        }
    }

    val list = shown
    val startAt = open
    // Nothing left to show: leave the viewer.
    LaunchedEffect(list?.size) { if (list != null && list.isEmpty()) open = null }
    if (startAt != null && list != null && list.isNotEmpty()) {
        val pager = androidx.compose.foundation.pager.rememberPagerState(
            initialPage = list.indexOfFirst { it.uri.toString() == startAt }.coerceAtLeast(0),
        ) { list.size }
        val strip = rememberLazyListState()
        // While a picture is zoomed, a drag moves the picture instead of turning the page.
        var zoomed by remember { mutableStateOf(false) }
        val current = pager.currentPage.coerceIn(0, list.lastIndex)
        LaunchedEffect(current) { strip.animateScrollToItem((current - 2).coerceAtLeast(0)) }
        Column(Modifier.fillMaxSize().background(Color.Black)) {
            val photo = list[current]
            val camera = Cameras.all.firstOrNull { it.id == photo.camera }
            Row(
                Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoundButton(R.drawable.ic_t_back, "Back to the gallery", { open = null })
                if (camera != null) CameraArt(camera, Modifier.height(30.dp))
                Column(Modifier.weight(1f)) {
                    Label(camera?.name ?: "Digicam", size = 14, bold = true, maxLines = 1)
                    Hint(DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(photo.taken)))
                }
            }
            androidx.compose.foundation.pager.HorizontalPager(
                pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = !zoomed,
                key = { index -> list.getOrNull(index)?.uri?.toString() ?: index },
            ) { page ->
                list.getOrNull(page)?.let { item -> Page(item) { zoomed = it } }
            }
            LazyRow(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), state = strip,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                items(list.size, key = { list[it].uri.toString() }) { index ->
                    Box(
                        Modifier.size(46.dp).clip(RoundedCornerShape(6.dp))
                            .border(2.dp, if (index == current) Ui.Accent else Color.Transparent, RoundedCornerShape(6.dp))
                            .clickable(role = Role.Button) { scope.launch { pager.animateScrollToPage(index) } },
                    ) { Cell(list[index], Modifier.fillMaxSize()) { scope.launch { pager.animateScrollToPage(index) } } }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
            ) {
                if (!photo.video) RoundButton(R.drawable.ic_t_adjust, "Edit", { open = null; onEdit(photo.uri) })
                RoundButton(R.drawable.ic_t_share, "Share", {
                    if (photo.file != null) actions.share(listOf(photo.file)) else shareFromGallery(context, photo)
                })
                if (photo.file != null) RoundButton(R.drawable.ic_t_save, "Save to the phone's gallery", {
                    scope.launch {
                        try {
                            DigicamStore.exportToDevice(context, photo)
                            toast(context, "Saved to the phone's gallery")
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            toast(context, Errors.describe(e))
                        }
                    }
                })
                RoundButton(R.drawable.ic_t_trash, "Delete", { deleting = listOf(photo) })
            }
        }
    }
    deleting?.let { list ->
        val what = if (list.size > 1) "${list.size} items" else if (list[0].video) "video" else "photo"
        ConfirmDialog(
            if (list.size > 1) "Delete $what?" else "Delete this $what?",
            "Removed from the app and from the phone's gallery, including copies saved from here. This cannot be undone.",
            "Delete",
            {
                deleting = null
                remove(list)
            },
            { deleting = null },
        )
    }
}

private fun shareFromGallery(context: Context, photo: DigicamPhoto) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType(if (photo.video) "video/mp4" else "image/jpeg")
        .putExtra(android.content.Intent.EXTRA_STREAM, photo.uri)
        .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try {
        context.startActivity(android.content.Intent.createChooser(send, "Share"))
    } catch (e: android.content.ActivityNotFoundException) {
        toast(context, "No app can share this.")
    }
}

/**
 * One page of the viewer: a photo, or a clip that plays inside the app. Pinch to zoom up to six times, drag to
 * look around when zoomed, double tap to zoom in and out. Videos zoom the same way while they play.
 */
@Composable
private fun Page(item: DigicamPhoto, onZoomed: (Boolean) -> Unit) {
    var playing by remember(item.uri) { mutableStateOf(false) }
    val picture = rememberThumb(item, 2_000_000)
    var scale by remember(item.uri) { mutableStateOf(1f) }
    var offset by remember(item.uri) { mutableStateOf(Offset.Zero) }
    LaunchedEffect(scale > 1.01f) { onZoomed(scale > 1.01f) }
    DisposableEffect(item.uri) { onDispose { onZoomed(false) } }
    fun limit(o: Offset, s: Float, w: Float, h: Float) =
        Offset(o.x.coerceIn(-w * (s - 1) / 2, w * (s - 1) / 2), o.y.coerceIn(-h * (s - 1) / 2, h * (s - 1) / 2))
    Box(
        Modifier.fillMaxSize().clipToBounds()
            .pointerInput(item.uri) {
                detectTapGestures(onDoubleTap = { p ->
                    if (scale > 1.01f) {
                        scale = 1f
                        offset = Offset.Zero
                    } else {
                        scale = 2.5f
                        // Zoom towards the tapped point.
                        offset = limit((Offset(size.width / 2f, size.height / 2f) - p) * 1.5f, 2.5f, size.width.toFloat(), size.height.toFloat())
                    }
                })
            }
            .pointerInput(item.uri) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val fingers = event.changes.count { it.pressed }
                        // One finger on an unzoomed picture is left to the pager, so swiping between pictures still works.
                        if (fingers >= 2 || scale > 1.01f) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            val next = (scale * zoom).coerceIn(1f, 6f)
                            offset = if (next <= 1.01f) Offset.Zero else limit(offset + pan, next, size.width.toFloat(), size.height.toFloat())
                            scale = next
                            event.changes.forEach { if (it.positionChange() != Offset.Zero) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val zoomLayer = Modifier.graphicsLayer(scaleX = scale, scaleY = scale, translationX = offset.x, translationY = offset.y)
        if (item.video && playing && item.file != null) {
            // A texture view, unlike the plain video view, can be scaled and moved with the rest of the page.
            var ratio by remember(item.uri) { mutableStateOf(16f / 9f) }
            AndroidView(
                { ctx ->
                    android.view.TextureView(ctx).apply {
                        surfaceTextureListener = object : android.view.TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(st: android.graphics.SurfaceTexture, w: Int, h: Int) {
                                val player = android.media.MediaPlayer()
                                tag = player
                                try {
                                    player.setDataSource(item.file.absolutePath)
                                    player.setSurface(android.view.Surface(st))
                                    player.isLooping = true
                                    player.setOnVideoSizeChangedListener { _, vw, vh -> if (vw > 0 && vh > 0) ratio = vw.toFloat() / vh }
                                    player.setOnPreparedListener { it.start() }
                                    player.prepareAsync()
                                } catch (_: Exception) {
                                    player.release()
                                    tag = null
                                }
                            }
                            override fun onSurfaceTextureSizeChanged(st: android.graphics.SurfaceTexture, w: Int, h: Int) = Unit
                            override fun onSurfaceTextureDestroyed(st: android.graphics.SurfaceTexture): Boolean {
                                (tag as? android.media.MediaPlayer)?.release()
                                tag = null
                                return true
                            }
                            override fun onSurfaceTextureUpdated(st: android.graphics.SurfaceTexture) = Unit
                        }
                    }
                },
                zoomLayer.fillMaxWidth().aspectRatio(ratio),
            )
        } else {
            if (picture != null) Image(
                picture.asImageBitmap(), item.name, zoomLayer.fillMaxSize(), contentScale = ContentScale.Fit,
            ) else Hint("Loading")
            if (item.video) Box(
                Modifier.size(64.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.55f))
                    .clickable(role = Role.Button, onClickLabel = "Play") { playing = true },
                contentAlignment = Alignment.Center,
            ) { Icon(R.drawable.ic_t_play, null, size = 32, color = Color.White) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Cell(
    photo: DigicamPhoto, modifier: Modifier, checked: Boolean? = null, onHold: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    // Until the file's thumbnail is read, a shot just taken shows the picture already in memory.
    val picture = rememberThumb(photo, 120_000) ?: DigicamStore.pending.firstOrNull { it.uri == photo.uri }?.preview
    Box(
        modifier.background(Ui.Raised)
            .combinedClickable(role = Role.Button, onClickLabel = photo.name, onLongClick = onHold, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (picture != null) Image(picture.asImageBitmap(), photo.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(R.drawable.ic_t_image, photo.name, size = 26, color = Ui.Muted)
        if (photo.video) Box(Modifier.align(Alignment.BottomEnd).padding(4.dp)) {
            Icon(R.drawable.ic_t_video, null, size = 16, color = Color.White)
        }
        if (checked != null) {
            if (checked) Box(Modifier.fillMaxSize().border(3.dp, Ui.Accent))
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).size(22.dp).clip(CircleShape)
                    .background(if (checked) Ui.Accent else Color.Black.copy(alpha = 0.45f))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center,
            ) { if (checked) Label("✓", size = 13, bold = true, color = Color.White) }
        }
    }
}
