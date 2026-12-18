package com.mediastudio.app.picker

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.mediastudio.app.R
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.IconButton
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.core.Format
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/** One PDF found on the phone. */
class PdfItem(val uri: String, val name: String, val folder: String, val size: Long, val modified: Long)

private enum class PdfSort(val label: String) { NEWEST("Newest first"), NAME("Name"), LARGEST("Largest first") }

/** Lists the PDFs of the phone: from the media index where the system allows it, by walking the storage where the person allowed all files. */
object PdfLibrary {
    /** "Download/" becomes "Downloads"; a path ending in one folder is named after it. */
    fun categoryOf(path: String): String {
        val last = path.trim('/').substringAfterLast('/').ifBlank { "Phone storage" }
        return when (last.lowercase()) {
            "download", "downloads" -> "Downloads"
            "documents" -> "Documents"
            "dcim" -> "Camera"
            "" -> "Phone storage"
            else -> last
        }
    }

    fun hasAllFiles(): Boolean = Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()

    fun hasIndexAccess(context: Context): Boolean =
        Build.VERSION.SDK_INT <= 32 &&
            context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED

    suspend fun load(context: Context): List<PdfItem> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, PdfItem>()
        if (hasAllFiles()) {
            walk(Environment.getExternalStorageDirectory(), 0, found)
        } else {
            try {
                val collection = MediaStore.Files.getContentUri("external")
                val columns = arrayOf("_id", "_display_name", "_size", "date_modified", "relative_path")
                context.contentResolver.query(
                    collection, columns, "mime_type = ?", arrayOf("application/pdf"), "date_modified DESC",
                )?.use { c ->
                    while (c.moveToNext()) {
                        val id = c.getLong(0)
                        val uri = ContentUris.withAppendedId(collection, id).toString()
                        found[uri] = PdfItem(
                            uri, c.getString(1).orEmpty(), categoryOf(c.getString(4).orEmpty()), c.getLong(2), c.getLong(3) * 1000,
                        )
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // The index may refuse; the person can still browse with the system picker.
            }
        }
        found.values.toList()
    }

    private fun walk(dir: File, depth: Int, out: MutableMap<String, PdfItem>) {
        if (depth > 9 || out.size > 5000) return
        val children = dir.listFiles() ?: return
        for (child in children) {
            if (child.name.startsWith(".")) continue
            if (child.isDirectory) {
                val path = child.absolutePath
                // Other apps' private folders cannot be read, and their caches are not documents.
                if (path.endsWith("/Android/data") || path.endsWith("/Android/obb")) continue
                walk(child, depth + 1, out)
            } else if (child.name.endsWith(".pdf", ignoreCase = true) && child.length() > 0) {
                val uri = Uri.fromFile(child).toString()
                out[uri] = PdfItem(uri, child.name, categoryOf(dir.name), child.length(), child.lastModified())
            }
        }
    }
}

/**
 * Chooses PDFs inside the app. The phone's folders become the categories (Downloads, Documents, WhatsApp
 * and so on), with search and sorting; PDFs can be ticked in the order they are wanted.
 */
@Composable
fun PdfBrowser(multiple: Boolean, onPick: (List<Uri>) -> Unit, onClose: () -> Unit) {
    val context = LocalContext.current
    var category by rememberSaveable { mutableStateOf<String?>(null) }
    var search by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var sort by rememberSaveable { mutableStateOf(PdfSort.NEWEST) }
    var chosen by rememberSaveable { mutableStateOf("") }
    val selection = chosen.split('\n').filter { it.isNotEmpty() }
    var refresh by remember { mutableIntStateOf(0) }
    var sorting by remember { mutableStateOf(false) }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh++ }
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onPick(listOf(uri)) }
    val several = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris -> if (uris.isNotEmpty()) onPick(uris) }
    fun browse() = if (multiple) several.launch(arrayOf("application/pdf")) else one.launch(arrayOf("application/pdf"))
    fun allowEverything() {
        if (Build.VERSION.SDK_INT >= 30) {
            val intent = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.fromParts("package", context.packageName, null))
            try {
                context.startActivity(intent)
            } catch (_: Exception) {
                context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            }
        } else permission.launch(AppAccess.mediaPermissions())
    }
    // The person may have allowed access in the system settings meanwhile.
    LifecycleResumeEffect(Unit) {
        refresh++
        onPauseOrDispose {}
    }
    // Reading starts again whenever access changes, and until it finishes the screen says it is looking,
    // never "no PDFs" from an earlier, empty answer.
    val items by produceState<List<PdfItem>?>(null, refresh) {
        value = null
        var found = PdfLibrary.load(context)
        // The system can report the new access a moment after returning from its settings page.
        if (found.isEmpty() && PdfLibrary.hasAllFiles()) {
            kotlinx.coroutines.delay(400)
            found = PdfLibrary.load(context)
        }
        value = found
    }
    val listed = items

    Column(Modifier.fillMaxSize().background(Ui.Background)) {
        TopBar("Choose PDF", onClose) {
            IconButton(R.drawable.ic_t_search, "Search", { searching = !searching; if (!searching) search = "" })
            IconButton(R.drawable.ic_t_sort, "Sort", { sorting = true })
            IconButton(R.drawable.ic_t_folder, "Browse other locations", { browse() })
        }
        if (searching) Box(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
            TextInput("", search, { search = it }, numbersOnly = false, placeholder = "Search by name or folder")
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                listed == null -> CircularProgressIndicator(Modifier.size(30.dp), color = Ui.Text)
                listed.isEmpty() -> Column(
                    Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(R.drawable.ic_t_pdf, null, size = 34, color = Ui.Muted)
                    Label("Show your PDFs here", size = 16, bold = true)
                    Hint(
                        if (PdfLibrary.hasAllFiles() || PdfLibrary.hasIndexAccess(context)) "No PDF files were found on this phone."
                        else "Android only lets an app list documents when you allow it. Nothing is copied or uploaded."
                    )
                    if (!PdfLibrary.hasAllFiles()) AppButton("Allow access to files", { allowEverything() }, primary = true, icon = R.drawable.ic_t_folder)
                    AppButton("Browse other locations", { browse() }, icon = R.drawable.ic_t_folder)
                }
                else -> Column(Modifier.fillMaxSize()) {
                    val categories = remember(listed) {
                        listed.groupBy { it.folder }.map { it.key to it.value.size }.sortedByDescending { it.second }
                    }
                    LazyRow(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        item { CategoryChip("All", listed.size, category == null) { category = null } }
                        items(categories, key = { it.first }) { (name, count) ->
                            CategoryChip(name, count, category == name) { category = name }
                        }
                    }
                    val shown = remember(listed, category, search, sort) {
                        val q = search.trim().lowercase()
                        listed.filter { (category == null || it.folder == category) && (q.isEmpty() || q in it.name.lowercase() || q in it.folder.lowercase()) }
                            .let {
                                when (sort) {
                                    PdfSort.NEWEST -> it.sortedByDescending { f -> f.modified }
                                    PdfSort.NAME -> it.sortedBy { f -> f.name.lowercase() }
                                    PdfSort.LARGEST -> it.sortedByDescending { f -> f.size }
                                }
                            }
                    }
                    if (shown.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { Hint("Nothing matches.") }
                    else LazyColumn(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        items(shown, key = { it.uri }) { item ->
                            PdfRow(item, selection.indexOf(item.uri) + 1) {
                                if (multiple) {
                                    chosen = (if (item.uri in selection) selection - item.uri else selection + item.uri).joinToString("\n")
                                } else onPick(listOf(Uri.parse(item.uri)))
                            }
                        }
                    }
                    if (!PdfLibrary.hasAllFiles() && !PdfLibrary.hasIndexAccess(context) && Build.VERSION.SDK_INT >= 30) Row(
                        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label("Only some PDFs are listed.", Modifier.weight(1f), size = 12, color = Ui.Muted)
                        AppButton("Allow all", { allowEverything() })
                    }
                }
            }
        }
        if (multiple && selection.isNotEmpty()) Row(
            Modifier.fillMaxWidth().background(Ui.Surface).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Label("${selection.size} selected", Modifier.weight(1f), bold = true)
            IconButton(R.drawable.ic_t_close, "Clear selection", { chosen = "" })
            AppButton("Add ${selection.size}", { onPick(selection.map { Uri.parse(it) }); chosen = "" }, primary = true, icon = R.drawable.ic_t_check)
        }
    }
    if (sorting) com.mediastudio.app.ui.AppDialog("Sort by", { sorting = false }) {
        PdfSort.entries.forEach { option ->
            Label(
                option.label,
                Modifier.fillMaxWidth().clickable(role = Role.Button) { sort = option; sorting = false }.padding(vertical = 12.dp),
                bold = option == sort,
            )
        }
    }
}

@Composable
private fun CategoryChip(name: String, count: Int, chosen: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.clip(Ui.Pill).background(if (chosen) Ui.Text else Ui.Surface).clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Label(name, size = 12, bold = chosen, color = if (chosen) Ui.Background else Ui.Text, maxLines = 1)
        Label("$count", size = 12, color = if (chosen) Ui.Background else Ui.Muted)
    }
}

@Composable
private fun PdfRow(item: PdfItem, number: Int, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(if (number > 0) Ui.Raised else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = item.name, onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFDE4B36)), contentAlignment = Alignment.Center) {
            Icon(R.drawable.ic_t_pdf, null, size = 22, color = Color.White)
        }
        Column(Modifier.weight(1f)) {
            Label(item.name, size = 14, bold = true, maxLines = 1)
            Hint("${item.folder} · ${Format.bytes(item.size)} · ${DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(item.modified))}")
        }
        if (number > 0) Box(Modifier.size(26.dp).clip(CircleShape).background(Ui.Text), contentAlignment = Alignment.Center) {
            Label("$number", size = 12, bold = true, color = Ui.Background)
        }
    }
}
