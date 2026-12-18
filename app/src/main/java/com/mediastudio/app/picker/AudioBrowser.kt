package com.mediastudio.app.picker

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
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
import com.mediastudio.core.AudioItem
import com.mediastudio.core.AudioLists
import com.mediastudio.core.AudioSort
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.MediaException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Reads the phone's sound index. It only lists what is there; no file is copied. */
object AudioLibrary {
    private fun permission() =
        if (Build.VERSION.SDK_INT >= 33) Manifest.permission.READ_MEDIA_AUDIO
        else Manifest.permission.READ_EXTERNAL_STORAGE

    fun permissions(): Array<String> = AppAccess.mediaPermissions()

    fun allowed(context: Context): Boolean =
        (android.os.Build.VERSION.SDK_INT >= 30 && android.os.Environment.isExternalStorageManager()) ||
        androidx.core.content.ContextCompat.checkSelfPermission(context, permission()) == PackageManager.PERMISSION_GRANTED

    suspend fun load(context: Context): List<AudioItem> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val columns = arrayOf("_id", "title", "artist", "_display_name", "bucket_display_name", "date_added", "_size", "duration")
        val found = ArrayList<AudioItem>()
        try {
            val cursor = context.contentResolver.query(collection, columns, "is_music != 0 OR duration > 0", null, "date_added DESC")
                ?: throw MediaException("The sound library is not available.")
            cursor.use { c ->
                while (c.moveToNext()) {
                    val id = c.getLong(0)
                    val artist = c.getString(2).orEmpty().takeIf { it != "<unknown>" }.orEmpty()
                    found.add(
                        AudioItem(
                            id, ContentUris.withAppendedId(collection, id).toString(),
                            c.getString(1).orEmpty().ifBlank { c.getString(3).orEmpty() },
                            artist, c.getString(4).orEmpty(), c.getLong(5), c.getLong(6), c.getLong(7),
                        )
                    )
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: SecurityException) {
            throw MediaException("Access to the sound library was withdrawn.", e)
        } catch (e: IllegalArgumentException) {
            throw MediaException("The sound library could not be read.", e)
        }
        found.filter { it.durationMs > 0 }
    }
}

private sealed class Sounds {
    object Loading : Sounds()
    class Ready(val items: List<AudioItem>) : Sounds()
    class Failed(val reason: String) : Sounds()
}

/**
 * The sound selection screen: the phone's sounds with search, sorting, a preview button on every
 * row and several selections. The system file picker can also take sounds from videos.
 */
@Composable
fun AudioBrowser(title: String, onPick: (List<Uri>) -> Unit, onClose: () -> Unit, multiple: Boolean = true) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(AudioLibrary.allowed(context)) }
    var refresh by remember { mutableIntStateOf(0) }
    var search by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(AudioSort.NEWEST) }
    var sorting by remember { mutableStateOf(false) }
    var chosen by rememberSaveable { mutableStateOf("") }
    val selection = chosen.split('\n').filter { it.isNotEmpty() }
    val preview = remember { Preview(context) }
    DisposableEffect(Unit) { onDispose { preview.release() } }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { preview.stop() }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        allowed = AudioLibrary.allowed(context)
        refresh++
    }
    val system = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onPick(uris)
    }
    fun browse() = system.launch(arrayOf("audio/*", "video/*"))
    LifecycleResumeEffect(Unit) {
        allowed = AudioLibrary.allowed(context)
        refresh++
        onPauseOrDispose {}
    }
    val library by produceState<Sounds>(Sounds.Loading, allowed, refresh) {
        if (!allowed) return@produceState
        value = try {
            Sounds.Ready(AudioLibrary.load(context))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Sounds.Failed(Errors.describe(e))
        }
    }

    Column(Modifier.fillMaxSize().background(Ui.Background)) {
        TopBar(title, onClose) {
            Row {
                if (allowed) {
                    IconButton(R.drawable.ic_t_search, "Search", {
                        searching = !searching
                        if (!searching) search = ""
                    })
                    IconButton(R.drawable.ic_t_sort, "Sort", { sorting = true })
                }
                IconButton(R.drawable.ic_t_folder, "Browse files, or take sound from a video", { browse() })
            }
        }
        if (searching && allowed) Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            TextInput("", search, { search = it }, numbersOnly = false, placeholder = "Search by title, artist or folder")
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val state = library
            when {
                !allowed -> Message("Show your sounds here", "Access is used to list your sound files on this screen. Nothing is copied or uploaded.") {
                    AppButton("Allow access", { AppAccess.ask(context, permission) }, primary = true)
                    AppButton("Browse files instead", { browse() }, icon = R.drawable.ic_t_folder)
                    AppButton("Open app settings", {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        )
                    })
                }
                state is Sounds.Loading -> CircularProgressIndicator(Modifier.size(32.dp), color = Ui.Accent)
                state is Sounds.Failed -> Message("Could not load the sounds", state.reason) {
                    AppButton("Try again", { refresh++ }, primary = true)
                    AppButton("Browse files instead", { browse() }, icon = R.drawable.ic_t_folder)
                }
                state is Sounds.Ready -> {
                    val shown = remember(state, search, sort) { AudioLists.view(state.items, search, sort) }
                    if (shown.isEmpty()) Message(
                        if (state.items.isEmpty()) "No sounds found" else "Nothing matches",
                        if (state.items.isEmpty()) "Music and recordings saved on this phone appear here." else "Try another title, artist or folder.",
                    ) { if (state.items.isEmpty()) AppButton("Browse files", { browse() }, icon = R.drawable.ic_t_folder) }
                    else LazyColumn(Modifier.fillMaxSize()) {
                        items(shown, key = { it.uri }) { item ->
                            SoundRow(item, selection.indexOf(item.uri) + 1, preview) {
                                if (multiple) chosen = com.mediastudio.core.MediaLists.toggle(selection, item.uri).joinToString("\n")
                                else {
                                    // One sound wanted: tapping it opens it straight away.
                                    preview.stop()
                                    onPick(listOf(Uri.parse(item.uri)))
                                }
                            }
                        }
                    }
                }
            }
        }
        if (selection.isNotEmpty()) Row(
            Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Label("${selection.size} selected", Modifier.weight(1f), bold = true)
            AppButton("Clear", { chosen = "" })
            AppButton("Add ${selection.size}", {
                preview.stop()
                onPick(selection.map { Uri.parse(it) })
                chosen = ""
            }, primary = true, icon = R.drawable.ic_t_check)
        }
    }
    if (sorting) AppDialog("Sort by", { sorting = false }) {
        Choice("", AudioSort.entries, sort, { sort = it; sorting = false }, { it.label })
    }
}

/** One short preview at a time. */
private class Preview(private val context: Context) {
    var playing by mutableStateOf<String?>(null)
        private set
    var position by mutableIntStateOf(0)
        private set
    var length by mutableIntStateOf(1)
        private set
    var failed by mutableStateOf(false)
    private var player: MediaPlayer? = null

    fun toggle(item: AudioItem) {
        if (playing == item.uri) {
            stop()
            return
        }
        stop()
        failed = false
        try {
            val next = MediaPlayer()
            player = next
            next.setDataSource(context, Uri.parse(item.uri))
            next.setOnPreparedListener {
                if (player === next) {
                    length = maxOf(1, next.duration)
                    next.start()
                    playing = item.uri
                }
            }
            next.setOnCompletionListener { if (player === next) stop() }
            next.setOnErrorListener { _, _, _ ->
                if (player === next) {
                    stop()
                    failed = true
                }
                true
            }
            next.prepareAsync()
        } catch (_: Exception) {
            stop()
            failed = true
        }
    }

    fun tick() {
        val p = player ?: return
        position = try { p.currentPosition } catch (_: IllegalStateException) { 0 }
    }

    fun stop() {
        val p = player
        player = null
        playing = null
        position = 0
        try { p?.release() } catch (_: Exception) { }
    }

    fun release() = stop()
}

@Composable
private fun SoundRow(item: AudioItem, number: Int, preview: Preview, onClick: () -> Unit) {
    val playing = preview.playing == item.uri
    LaunchedEffect(playing) {
        while (playing) {
            preview.tick()
            delay(200)
        }
    }
    Column(Modifier.fillMaxWidth().background(if (number > 0) Ui.AccentSoft else Ui.Background)) {
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Checkbox, onClickLabel = item.title, onClick = onClick)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                Modifier.size(42.dp).clip(CircleShape).background(if (playing) Ui.AccentFill else Ui.Raised)
                    .clickable(role = Role.Button, onClickLabel = if (playing) "Stop preview" else "Preview") { preview.toggle(item) },
                contentAlignment = Alignment.Center,
            ) {
                Icon(if (playing) R.drawable.ic_t_pause else R.drawable.ic_t_play, null, size = 22, color = if (playing) androidx.compose.ui.graphics.Color.White else Ui.Text)
            }
            Column(Modifier.weight(1f)) {
                Label(item.title, size = 14, bold = true, maxLines = 1)
                Label(
                    listOf(item.artist, item.folder).filter { it.isNotBlank() }.joinToString("  ·  "),
                    size = 12, color = Ui.Muted, maxLines = 1,
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Label(Format.duration(item.durationMs), size = 12, bold = true)
                Label(Format.bytes(item.size), size = 11, color = Ui.Muted)
            }
            if (number > 0) Box(
                Modifier.size(24.dp).clip(CircleShape).background(Ui.AccentFill), contentAlignment = Alignment.Center,
            ) { Label("$number", size = 12, bold = true, color = androidx.compose.ui.graphics.Color.White) }
        }
        if (playing) Box(Modifier.fillMaxWidth().height(2.dp).background(Ui.Line)) {
            Box(Modifier.fillMaxWidth(preview.position.toFloat() / preview.length).height(2.dp).background(Ui.AccentFill))
        }
    }
}

@Composable
private fun Message(title: String, text: String, actions: @Composable () -> Unit) {
    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Label(title, size = 16, bold = true)
        Hint(text)
        actions()
    }
}
