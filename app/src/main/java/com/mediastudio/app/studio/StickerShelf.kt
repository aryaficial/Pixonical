package com.mediastudio.app.studio

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.ui.graphics.Color
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.AppDialog
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.Ui
import com.mediastudio.image.draw.CustomStickers
import com.mediastudio.image.draw.StickerCanvas
import com.mediastudio.image.draw.PackStickers
import com.mediastudio.image.draw.StickerGroups
import com.mediastudio.image.draw.StickerMaker
import com.mediastudio.image.draw.Sticker
import com.mediastudio.image.draw.StickerCategory
import com.mediastudio.image.draw.StickerLists
import com.mediastudio.image.draw.Stickers
import com.mediastudio.image.draw.Typefaces
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val THUMBNAIL = 192
private const val PREVIEW = 480

/** Which stickers the shelf is listing: one of the user's own lists, or a category. */
private const val ALL = "all"
private const val RECENT = "recent"
private const val FAVOURITES = "favourites"
private const val MINE = "mine"
private const val CLASSIC = "classic"
private const val PACK = "pk:"

/** Thumbnails kept between openings of the shelf, limited by memory rather than count. */
private val thumbnails = object : LruCache<String, Bitmap>(12 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

private fun picture(sticker: Sticker, typefaces: Typefaces, side: Int): Bitmap {
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(side / Stickers.SIZE, side / Stickers.SIZE)
    StickerCanvas.draw(sticker, canvas) { typefaces.get(it) }
    return bitmap
}

private fun thumbnail(sticker: Sticker, typefaces: Typefaces): Bitmap =
    thumbnails.get(sticker.id) ?: picture(sticker, typefaces, THUMBNAIL).also { thumbnails.put(sticker.id, it) }

/**
 * Every bundled sticker: search, categories, favourites and recently used. A tap places a sticker;
 * holding it shows it large. Used by both the photo and the video editor.
 */
@Composable
fun StickerShelf(onPick: (String) -> Unit) = Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val context = LocalContext.current
    val typefaces = remember { Typefaces(context.applicationContext) }
    val store = remember { context.applicationContext.getSharedPreferences("stickers", Context.MODE_PRIVATE) }
    var favourites by remember { mutableStateOf(StickerLists.decode(store.getString(FAVOURITES, ""))) }
    var recents by remember { mutableStateOf(StickerLists.decode(store.getString(RECENT, ""))) }
    var query by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(ALL) }
    var mine by remember { mutableStateOf(CustomStickers.list()) }
    var making by remember { mutableStateOf<android.net.Uri?>(null) }
    val choosePhoto = rememberPicker { making = it }
    var preview by remember { mutableStateOf<Sticker?>(null) }
    var added by remember { mutableStateOf<String?>(null) }
    // The emoji pack is read from the app's files the first time, away from the screen's thread.
    val catalogue by produceState<List<Sticker>?>(null) { value = withContext(Dispatchers.Default) { Stickers.all } }
    val packs by produceState<List<PackStickers.Group>>(emptyList()) { value = withContext(Dispatchers.Default) { PackStickers.groups() } }

    fun pick(sticker: Sticker) {
        recents = StickerLists.used(recents, sticker.id)
        store.edit().putString(RECENT, StickerLists.encode(recents)).apply()
        added = sticker.id
        onPick(sticker.id)
    }

    fun star(sticker: Sticker) {
        favourites = StickerLists.toggle(favourites, sticker.id)
        store.edit().putString(FAVOURITES, StickerLists.encode(favourites)).apply()
    }

    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextInput("", query, { query = it }, Modifier.weight(1f), numbersOnly = false, placeholder = "Search stickers")
        AppButton("Create", { choosePhoto(listOf("image/*")) }, icon = R.drawable.ic_t_plus)
    }
    val tabs = remember(packs) { listOf(ALL, RECENT, FAVOURITES, MINE) + packs.map { PACK + it.key } + CLASSIC }
    if (query.isBlank()) {
        ChipRow(tabs, tab, { key ->
            when (key) {
                ALL -> "All"
                RECENT -> "Recent"
                FAVOURITES -> "Favourites"
                MINE -> "My stickers"
                CLASSIC -> "Classic"
                else -> packs.firstOrNull { PACK + it.key == key }?.label ?: key
            }
        }) { tab = it }
    }
    val all = catalogue
    if (all == null) {
        Hint("Loading stickers…")
        return@Column
    }
    // Each category starts at its first sticker.
    val grid = remember(tab, query) { LazyGridState() }
    // The recent list only changes order when the tab is opened again, so a tap does not move tiles.
    val recentAtOpen = remember(tab, query) { recents }
    val shown = remember(all, packs, query, tab, favourites, recentAtOpen, mine) {
        val packed = packs.flatMap { it.stickers }
        when {
            query.isNotBlank() -> search(query, mine + packed) + Stickers.search(query, all)
            tab == RECENT -> recentAtOpen.mapNotNull(Stickers::of)
            tab == FAVOURITES -> favourites.mapNotNull(Stickers::of)
            tab == ALL -> mine + packed + all
            tab == CLASSIC -> all
            tab == MINE -> mine
            else -> packs.firstOrNull { PACK + it.key == tab }?.stickers.orEmpty()
        }
    }
    if (shown.isEmpty()) {
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Hint(
            when {
                query.isNotBlank() -> "No stickers match “${query.trim()}”."
                tab == RECENT -> "Stickers you use will appear here."
                tab == MINE -> "Tap Create to turn a photo into a sticker."
                else -> "Hold any sticker and choose Favourite to keep it here."
            }
        ) }
    } else {
        LazyVerticalGrid(
            GridCells.Adaptive(68.dp), Modifier.fillMaxWidth().weight(1f), state = grid,
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(shown, key = { it.id }) { sticker ->
                StickerTile(
                    sticker, typefaces, sticker.id in favourites, sticker.id == added,
                    { pick(sticker) }, { preview = sticker },
                )
            }
        }
    }

    making?.let { uri ->
        StickerMakerDialog(uri, { making = null }, { chooseAnother -> if (chooseAnother) choosePhoto(listOf("image/*")) else making = null }) { made ->
            mine = CustomStickers.list()
            tab = MINE
            making = null
            added = made.id
        }
    }

    preview?.let { sticker ->
        val favourite = sticker.id in favourites
        AppDialog(sticker.name, { preview = null }) {
            val large by produceState<Bitmap?>(null, sticker.id) {
                value = withContext(Dispatchers.Default) { picture(sticker, typefaces, PREVIEW) }
            }
            Box(
                Modifier.fillMaxWidth().aspectRatio(1f).clip(Ui.Corner).background(Ui.Stage).padding(16.dp),
                contentAlignment = Alignment.Center,
            ) {
                large?.let { Image(it.asImageBitmap(), sticker.name, Modifier.fillMaxWidth().aspectRatio(1f)) }
            }
            if (sticker.id.startsWith(CustomStickers.PREFIX)) Hint("Made by you")
            else if (sticker.id.startsWith("pk_")) Hint("Your sticker collection")
            else {
                Hint(StickerGroups.of(sticker).label)
                Hint(sticker.source.label)
            }
            Buttons {
                AppButton("Add", {
                    preview = null
                    pick(sticker)
                }, primary = true)
                AppButton(
                    if (favourite) "Unfavourite" else "Favourite", { star(sticker) },
                    selected = favourite, icon = R.drawable.ic_t_heart,
                )
                if (sticker.id.startsWith(CustomStickers.PREFIX)) AppButton("Delete", {
                    CustomStickers.remove(sticker.id)
                    thumbnails.remove(sticker.id)
                    mine = CustomStickers.list()
                    preview = null
                })
                AppButton("Close", { preview = null })
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun StickerTile(
    sticker: Sticker, typefaces: Typefaces, favourite: Boolean, chosen: Boolean,
    onPick: () -> Unit, onHold: () -> Unit,
) {
    Box(
        Modifier.aspectRatio(1f).clip(Ui.Corner).background(if (chosen) Ui.AccentSoft else Ui.Raised)
            .border(2.dp, if (chosen) Ui.Accent else Color.Transparent, Ui.Corner).combinedClickable(
            onClickLabel = "Add ${sticker.name}", onLongClickLabel = "Preview ${sticker.name}", role = Role.Button,
            onLongClick = onHold, onClick = onPick,
        ).padding(6.dp),
        contentAlignment = Alignment.Center,
    ) {
        val image by produceState(thumbnails.get(sticker.id), sticker.id) {
            if (value == null) value = withContext(Dispatchers.Default) { thumbnail(sticker, typefaces) }
        }
        image?.let { Image(it.asImageBitmap(), sticker.name, Modifier.fillMaxWidth().aspectRatio(1f)) }
        if (favourite) {
            Icon(
                painterResource(R.drawable.ic_t_heart), "Favourite",
                Modifier.align(Alignment.TopEnd).size(14.dp), tint = Ui.Accent,
            )
        }
    }
}

/** Turns one photo into a sticker: optionally removes its background, shows the result, saves it on request. */
@Composable
private fun StickerMakerDialog(
    uri: android.net.Uri, onClose: () -> Unit, onAnother: (Boolean) -> Unit, onSaved: (Sticker) -> Unit,
) {
    val context = LocalContext.current
    val services = remember { (context.applicationContext as com.mediastudio.app.MediaStudioApp).services }
    var removeBackground by rememberSaveable { mutableStateOf(true) }
    var name by rememberSaveable { mutableStateOf("") }
    var problem by remember(uri) { mutableStateOf<String?>(null) }
    val made by produceState<Bitmap?>(null, uri, removeBackground) {
        value = null
        problem = null
        value = try {
            withContext(Dispatchers.Default) {
                val decoded = com.mediastudio.image.ImageCodec.decode(
                    context, uri, minOf(services.device.maxImagePixels(), 2_000_000),
                )
                var subject = decoded.bitmap
                if (removeBackground) {
                    val remover = com.mediastudio.image.bg.BackgroundRemover(subject, services.settings.current.processingMode)
                    try {
                        subject = remover.export(com.mediastudio.image.bg.CutoutSpec(), com.mediastudio.image.bg.RefineParams())
                    } finally {
                        remover.release()
                    }
                }
                StickerMaker.build(subject, keepBackground = !removeBackground)
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            problem = com.mediastudio.core.Errors.describe(e)
            null
        }
    }
    // A full screen of its own, not a pop-up: preview on top, options below, one clear action at the bottom.
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(Modifier.fillMaxSize().background(Ui.Background).statusBarsPadding().navigationBarsPadding()) {
            com.mediastudio.app.ui.TopBar("New sticker", onClose)
            Box(
                Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp)).background(Ui.Stage),
                contentAlignment = Alignment.Center,
            ) {
                val shown = made
                if (shown != null) Image(shown.asImageBitmap(), "Your sticker", Modifier.fillMaxSize().padding(20.dp))
                else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (problem == null) androidx.compose.material3.CircularProgressIndicator(Modifier.size(30.dp), color = Ui.Accent)
                    Hint(problem ?: if (removeBackground) "Cutting out the subject…" else "Making your sticker…")
                }
            }
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(
                    Modifier.fillMaxWidth().clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp)).background(Ui.Surface)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                    ToggleRow("Remove background", removeBackground, { removeBackground = it })
                    Hint("Cuts the subject out of the photo. Turn off to keep the whole picture.")
                }
                TextInput("Name (optional)", name, { name = it }, Modifier.fillMaxWidth(), numbersOnly = false, placeholder = "My sticker")
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    AppButton("Other photo", { onAnother(true) }, modifier = Modifier.weight(1f))
                    AppButton("Save sticker", {
                        val art = made ?: return@AppButton
                        CustomStickers.add(art, name)?.let(onSaved)
                    }, primary = true, enabled = made != null, modifier = Modifier.weight(1.4f))
                }
            }
        }
    }
}

/** Stickers whose name has a word starting with every word typed. */
private fun search(query: String, list: List<Sticker>): List<Sticker> {
    val words = query.lowercase().split(' ', '_').filter { it.isNotBlank() }
    if (words.isEmpty()) return emptyList()
    return list.filter { s ->
        val have = s.name.lowercase().split(' ', '_')
        words.all { w -> have.any { it.startsWith(w) } }
    }
}
