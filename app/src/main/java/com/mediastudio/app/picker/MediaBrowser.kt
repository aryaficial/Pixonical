package com.mediastudio.app.picker

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mediastudio.app.R
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.AppDialog
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.IconButton
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.MediaItem
import com.mediastudio.core.MediaLists
import com.mediastudio.core.MediaSort
import kotlinx.coroutines.CancellationException

private sealed class Library {
    object Loading : Library()
    class Ready(val kind: MediaKind, val items: List<MediaItem>) : Library()
    class Failed(val reason: String) : Library()
}

/**
 * The selection screen of an editor: recent files and folders with thumbnails, search and sorting.
 * Without library access the system's own file picker still works.
 *
 * @param multiple several files are ticked and confirmed together, in the order tapped.
 * @param header shown above the library, such as the blank canvas choice.
 */
@Composable
fun MediaBrowser(
    title: String,
    kinds: List<MediaKind>,
    multiple: Boolean,
    onPick: (List<Uri>) -> Unit,
    onClose: () -> Unit,
    extraTypes: List<String> = emptyList(),
    header: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    var kind by rememberSaveable { mutableStateOf(kinds.first()) }
    var folder by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(MediaSort.NEWEST) }
    var sorting by remember { mutableStateOf(false) }
    // Selected addresses, one per line, so that they survive the screen being recreated.
    var chosen by rememberSaveable { mutableStateOf("") }
    val selection = chosen.split('\n').filter { it.isNotEmpty() }
    var access by remember(kind) { mutableStateOf(MediaLibrary.access(context, kind)) }
    var refresh by remember { mutableIntStateOf(0) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        access = MediaLibrary.access(context, kind)
        refresh++
    }
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPick(listOf(uri))
    }
    val several = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onPick(uris)
    }
    fun browse() {
        val types = kinds.flatMap {
            when (it) {
                MediaKind.PHOTOS -> listOf("image/*")
                MediaKind.VIDEOS -> listOf("video/*")
                MediaKind.ALL -> listOf("image/*", "video/*")
            }
        }.plus(extraTypes).distinct().toTypedArray()
        if (multiple) several.launch(types) else one.launch(types)
    }
    // Files may have been added, or access changed in the system settings, while away.
    // The first resume is the screen opening, which already loads; only a return from elsewhere reloads.
    var opened by remember { mutableStateOf(false) }
    LifecycleResumeEffect(kind) {
        access = MediaLibrary.access(context, kind)
        if (opened) refresh++ else opened = true
        onPauseOrDispose {}
    }
    val library by produceState<Library>(
        MediaLibrary.cached(kind)?.let { Library.Ready(kind, it) } ?: Library.Loading, kind, access, refresh,
    ) {
        if (access == MediaAccess.NONE) return@produceState
        // A refresh keeps showing the old list until the new one has arrived.
        val before = value
        if (before is Library.Ready && before.kind != kind) {
            value = MediaLibrary.cached(kind)?.let { Library.Ready(kind, it) } ?: Library.Loading
        }
        value = try {
            Library.Ready(kind, MediaLibrary.load(context, kind))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Library.Failed(Errors.describe(e))
        }
    }

    Column(Modifier.fillMaxSize().background(Ui.Background)) {
        TopBar(title, onClose) {
            Row {
                if (access != MediaAccess.NONE) {
                    IconButton(R.drawable.ic_t_search, "Search", {
                        searching = !searching
                        if (!searching) search = ""
                    })
                    IconButton(R.drawable.ic_t_sort, "Sort", { sorting = true })
                }
                IconButton(R.drawable.ic_t_folder, "Browse files with the system picker", { browse() })
            }
        }
        header()
        if (kinds.size > 1) Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            kinds.forEach { each ->
                AppButton(
                    each.label,
                    {
                        kind = each
                        folder = null
                    },
                    Modifier.weight(1f), selected = each == kind,
                    icon = when (each) {
                        MediaKind.PHOTOS -> R.drawable.ic_t_image
                        MediaKind.VIDEOS -> R.drawable.ic_t_video
                        MediaKind.ALL -> R.drawable.ic_t_gallery
                    },
                )
            }
        }
        if (searching && access != MediaAccess.NONE) Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            TextInput("", search, { search = it }, numbersOnly = false, placeholder = "Search by name or folder")
        }
        val state = library
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                access == MediaAccess.NONE -> Notice(
                    "Show your ${kind.label.lowercase()} here",
                    "Access is used to list your files on this screen. Nothing is copied or uploaded.",
                ) {
                    AppButton("Allow access", { AppAccess.ask(context, permission) }, primary = true)
                    AppButton("Browse files instead", { browse() }, icon = R.drawable.ic_t_folder)
                    // After two refusals Android no longer shows the question.
                    AppButton("Open app settings", {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.fromParts("package", context.packageName, null),
                            )
                        )
                    })
                }
                state is Library.Loading -> CircularProgressIndicator(Modifier.size(32.dp), color = Ui.Accent)
                state is Library.Failed -> Notice("Could not load the library", state.reason) {
                    AppButton("Try again", { refresh++ }, primary = true)
                    AppButton("Browse files instead", { browse() }, icon = R.drawable.ic_t_folder)
                }
                state is Library.Ready -> Column(Modifier.fillMaxSize()) {
                    val folders = remember(state) { MediaLists.folders(state.items) }
                    val shown = remember(state, folder, search, sort) {
                        MediaLists.view(state.items, folder, search, sort)
                    }
                    if (access == MediaAccess.PARTIAL) Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label(
                            "Only the files you selected are listed.", Modifier.weight(1f), size = 12, color = Ui.Muted,
                        )
                        AppButton("Change", { AppAccess.ask(context, permission) })
                    }
                    LazyRow(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(listOf("")) { FolderChip("Recent", state.items.size, folder == null) { folder = null } }
                        items(folders, key = { it.id }) { each ->
                            FolderChip(each.name, each.count, folder == each.id) { folder = each.id }
                        }
                    }
                    if (shown.isEmpty()) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                            Notice(
                                if (state.items.isEmpty()) "No ${kind.label.lowercase()} found" else "Nothing matches",
                                if (state.items.isEmpty()) "Files saved on this phone appear here."
                                else "Try another name or folder.",
                            ) {
                                if (state.items.isEmpty()) {
                                    AppButton("Browse files", { browse() }, icon = R.drawable.ic_t_folder)
                                }
                            }
                        }
                    } else {
                        LazyVerticalGrid(
                            GridCells.Adaptive(104.dp), Modifier.weight(1f).fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            items(shown, key = { it.uri }) { item ->
                                Tile(item, selection.indexOf(item.uri) + 1) {
                                    if (multiple) chosen = MediaLists.toggle(selection, item.uri).joinToString("\n")
                                    else onPick(listOf(Uri.parse(item.uri)))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (multiple && selection.isNotEmpty()) Row(
            Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Label("${selection.size} selected", Modifier.weight(1f), bold = true)
            AppButton("Clear", { chosen = "" })
            AppButton(
                "Add ${selection.size}",
                {
                    onPick(selection.map { Uri.parse(it) })
                    chosen = ""
                },
                primary = true, icon = R.drawable.ic_t_check,
            )
        }
    }
    if (sorting) AppDialog("Sort by", { sorting = false }) {
        val options = MediaSort.entries.filter { it != MediaSort.LONGEST || kind != MediaKind.PHOTOS }
        Choice("", options, sort, {
            sort = it
            sorting = false
        }, { it.label })
    }
}

@Composable
private fun Notice(title: String, text: String, actions: @Composable () -> Unit) {
    Column(
        Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Label(title, size = 16, bold = true)
        Hint(text)
        actions()
    }
}

@Composable
private fun FolderChip(name: String, count: Int, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(Ui.Pill).background(if (chosen) Ui.AccentSoft else Ui.Surface)
            .clickable(role = Role.Tab, onClick = onClick).padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Label(name, size = 12, bold = chosen, color = if (chosen) Ui.Accent else Ui.Text, maxLines = 1)
        Label("$count", size = 12, color = Ui.Muted)
    }
}

@Composable
private fun Tile(item: MediaItem, number: Int, onClick: () -> Unit) {
    val context = LocalContext.current
    val picture by produceState(Thumbnails.cached(item), item.uri) {
        if (value == null) value = Thumbnails.load(context, item)
    }
    Box(
        Modifier.fillMaxWidth().aspectRatio(1f).background(Ui.Raised)
            .border(if (number > 0) 3.dp else 0.dp, if (number > 0) Ui.Accent else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = item.name, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val shown = picture
        if (shown != null) {
            Image(shown.asImageBitmap(), item.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Icon(if (item.video) R.drawable.ic_t_video else R.drawable.ic_t_image, item.name, size = 26, color = Ui.Muted)
        }
        if (item.video && item.durationMs > 0) Box(
            Modifier.align(Alignment.BottomEnd).padding(4.dp).clip(RoundedCornerShape(6.dp))
                .background(Color.Black.copy(alpha = 0.65f)).padding(horizontal = 5.dp, vertical = 2.dp),
        ) { Label(Format.duration(item.durationMs), size = 11, color = Color.White) }
        if (number > 0) Box(
            Modifier.align(Alignment.TopEnd).padding(5.dp).size(24.dp).clip(CircleShape).background(Ui.AccentFill),
            contentAlignment = Alignment.Center,
        ) { Label("$number", size = 12, bold = true, color = Color.White) }
    }
}
