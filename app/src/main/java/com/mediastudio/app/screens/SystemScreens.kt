package com.mediastudio.app.screens

import com.mediastudio.app.ui.Icon
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.compose.BackHandler
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.mediastudio.app.BuildConfig
import com.mediastudio.app.studio.video.IconAction
import com.mediastudio.app.ui.IconButton
import com.mediastudio.app.ui.loadPreview
import kotlinx.coroutines.CancellationException
import android.net.Uri
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mediastudio.app.R
import com.mediastudio.app.Services
import com.mediastudio.app.studio.FileInfoDialog
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.AppDialog
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Card
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.OutputActions
import com.mediastudio.app.ui.ScreenFrame
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.rememberOutputActions
import com.mediastudio.app.ui.toast
import com.mediastudio.audio.AudioOutput
import com.mediastudio.core.Format
import com.mediastudio.core.HistoryEntry
import com.mediastudio.core.JobState
import com.mediastudio.core.JobStatus
import com.mediastudio.core.ProcessingMode
import com.mediastudio.core.SourceFile
import com.mediastudio.core.ThemeChoice
import com.mediastudio.image.ImageFormat
import com.mediastudio.video.VideoQuality
import java.io.File
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ------------------------------------------------------------------ history

@Composable
fun HistoryScreen(services: Services, onBack: () -> Unit) {
    val entries by services.history.entries.collectAsStateWithLifecycle()
    val actions = rememberOutputActions()
    var deleting by remember { mutableStateOf<HistoryEntry?>(null) }

    Column(Modifier.fillMaxSize().background(Ui.Background)) {
        TopBar("History", onBack)
        if (entries.isEmpty()) {
            Label("Nothing has been processed yet.", Modifier.padding(16.dp), color = Ui.Muted)
        }
        LazyColumn(
            Modifier.weight(1f).widthIn(max = 720.dp).fillMaxWidth().align(Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            items(entries, key = { it.id }) { entry ->
                HistoryRow(entry, actions) { deleting = entry }
            }
        }
    }

    deleting?.let { entry ->
        val hasFile = entry.path?.let { File(it).isFile } == true
        AppDialog("Delete", { deleting = null }) {
            Label(
                if (hasFile) {
                    "Delete \"${entry.fileName}\" from the app? Copies you saved elsewhere and your " +
                        "original files are not touched."
                } else "Remove this entry from History?"
            )
            Buttons {
                AppButton("Delete", {
                    services.history.delete(entry)
                    deleting = null
                })
                AppButton("Cancel", { deleting = null }, primary = true)
            }
        }
    }
}

/** One line per result: a small picture of it, its name, and the actions behind one button. */
@Composable
private fun HistoryRow(entry: HistoryEntry, actions: OutputActions, onDelete: () -> Unit) {
    val context = LocalContext.current
    val file = entry.path?.let { File(it) }
    val available = file?.isFile == true
    val date = remember(entry.date) {
        "${DateFormat.getMediumDateFormat(context).format(Date(entry.date))} " +
            DateFormat.getTimeFormat(context).format(Date(entry.date))
    }
    var inspecting by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    if (inspecting && file != null) {
        FileInfoDialog(SourceFile(Uri.fromFile(file), file.name, file.length(), Format.mimeForName(file.name))) {
            inspecting = false
        }
    }
    val status = when (entry.status) {
        JobStatus.COMPLETED -> if (available) Format.bytes(entry.size) else "File no longer present"
        JobStatus.FAILED -> "Failed"
        JobStatus.CANCELLED -> "Cancelled"
    }
    Row(
        Modifier.padding(horizontal = 10.dp).fillMaxWidth().clip(Ui.Corner).background(Ui.Surface)
            .border(1.dp, Ui.Line, Ui.Corner)
            .clickable(role = Role.Button, onClickLabel = if (available) "Open" else "Options") {
                if (available && file != null) actions.open(file) else menu = true
            }
            .padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HistoryThumb(if (available) file else null, entry.fileName)
        Column(Modifier.weight(1f)) {
            Label(entry.fileName, size = 13, bold = true, maxLines = 1)
            Label("${entry.operation} · $date", size = 11, color = Ui.Muted, maxLines = 1)
            Label(
                status, size = 11, maxLines = 1,
                color = if (entry.status == JobStatus.COMPLETED) Ui.Muted else Ui.Red,
            )
        }
        if (available && file != null) IconButton(R.drawable.ic_t_share, "Share ${entry.fileName}", { actions.share(listOf(file)) })
        IconButton(R.drawable.ic_t_more, "More for ${entry.fileName}", { menu = true })
    }
    if (menu) AppDialog(entry.fileName, { menu = false }) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            val each = Modifier.weight(1f)
            if (available && file != null) {
                IconAction(R.drawable.ic_t_folder, "Open", each) { menu = false; actions.open(file) }
                IconAction(R.drawable.ic_t_save, "Save", each) { menu = false; actions.save(file) }
                IconAction(R.drawable.ic_t_info, "Details", each) { menu = false; inspecting = true }
            }
            IconAction(R.drawable.ic_t_trash, "Delete", each) { menu = false; onDelete() }
        }
    }
}

/** A picture of a result: the image itself, a frame of a video, or the icon of its kind. */
@Composable
private fun HistoryThumb(file: File?, name: String) {
    val context = LocalContext.current
    val mime = Format.mimeForName(name)
    val picture by produceState<Bitmap?>(null, file?.path) {
        value = if (file == null) null else withContext(Dispatchers.IO) {
            try {
                when {
                    mime.startsWith("image/") -> loadPreview(context, Uri.fromFile(file), 30_000)
                    mime.startsWith("video/") -> videoThumb(file)
                    mime == "application/pdf" -> pdfThumb(file)
                    else -> null
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Throwable) {
                null
            }
        }
    }
    Box(Modifier.size(52.dp).clip(Ui.Corner).background(Ui.Raised), contentAlignment = Alignment.Center) {
        val shown = picture
        if (shown != null) Image(shown.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        else Icon(
            when {
                mime.startsWith("video/") -> R.drawable.ic_t_video
                mime.startsWith("audio/") -> R.drawable.ic_t_audio
                mime.startsWith("image/") -> R.drawable.ic_t_image
                mime == "application/pdf" -> R.drawable.ic_t_pdf
                else -> R.drawable.ic_t_utility
            }, null, size = 22, color = Ui.Muted,
        )
    }
}

private fun videoThumb(file: File): Bitmap? {
    val reader = MediaMetadataRetriever()
    return try {
        reader.setDataSource(file.absolutePath)
        reader.getFrameAtTime(0)?.let { frame ->
            val scale = 160f / maxOf(frame.width, frame.height)
            Bitmap.createScaledBitmap(
                frame, (frame.width * scale).toInt().coerceAtLeast(1), (frame.height * scale).toInt().coerceAtLeast(1), true,
            )
        }
    } finally {
        reader.release()
    }
}

/** The first page of a PDF, drawn small on white. */
private fun pdfThumb(file: File): Bitmap? =
    ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            if (renderer.pageCount == 0) null else renderer.openPage(0).use { page ->
                val scale = 160f / maxOf(page.width, page.height)
                val out = Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                out.eraseColor(android.graphics.Color.WHITE)
                page.render(out, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                out
            }
        }
    }

// ------------------------------------------------------------------ settings

@Composable
fun SettingsScreen(services: Services, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by services.settings.flow.collectAsStateWithLifecycle()
    val state by services.jobs.state.collectAsStateWithLifecycle()
    var quality by remember { mutableFloatStateOf(settings.imageQuality.toFloat()) }
    var refresh by remember { mutableIntStateOf(0) }
    val tempSize by produceState<Long?>(null, refresh, state) {
        value = withContext(Dispatchers.IO) { services.workspace.tempSize() }
    }
    val outputSize by produceState<Long?>(null) {
        value = withContext(Dispatchers.IO) {
            services.workspace.outputDir.listFiles()?.sumOf { it.length() } ?: 0L
        }
    }
    val device = remember { services.device.summary() }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
                releaseFolder(context, services.settings.current.exportFolder, keep = uri)
                services.settings.update { it.copy(exportFolder = uri.toString()) }
            } catch (_: SecurityException) {
                toast(context, "That folder cannot be used. Choose another one.")
            }
        }
    }
    val busy = state is JobState.Running

    var page by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(page != null) { page = null }
    val camera = remember { context.getSharedPreferences("camera", android.content.Context.MODE_PRIVATE) }
    var saveTo by remember { mutableStateOf(camera.getString("saveTo", "DEVICE") ?: "DEVICE") }
    var keepOriginal by remember { mutableStateOf(camera.getBoolean("keepOriginal", false)) }
    var gridlines by remember { mutableStateOf(camera.getBoolean("grid", false)) }
    var mirror by remember { mutableStateOf(camera.getBoolean("mirror", true)) }
    var shutterSound by remember { mutableStateOf(camera.getBoolean("shutterSound", false)) }

    ScreenFrame(if (page == null) "Settings" else SETTINGS_PAGES.first { it.id == page }.title, { if (page != null) page = null else onBack() }) {
        when (page) {
            null -> SETTINGS_PAGES.forEach { entry ->
                SettingsRow(entry.icon, entry.title, entry.summary) { page = entry.id }
            }
            "photo" -> {
        Card("Saving photos") {
            Choice(
                "Default output format", ImageFormat.entries, ImageFormat.of(settings.imageFormat),
                { chosen -> services.settings.update { it.copy(imageFormat = chosen.name) } },
            ) { it.label }
            SliderRow(
                "Default quality", quality, { quality = it }, 1f..100f, text = "${quality.toInt()}",
                onDone = { services.settings.update { it.copy(imageQuality = quality.toInt()) } },
            )
        }
            }
            "video" -> {
        Card("Saving video") {
            Choice(
                "Default quality", VideoQuality.entries, VideoQuality.of(settings.videoQuality),
                { chosen -> services.settings.update { it.copy(videoQuality = chosen.name) } },
            ) { it.label }
            ToggleRow(
                "Prefer H.265 when the device supports it", settings.videoHevc,
                { value -> services.settings.update { it.copy(videoHevc = value) } },
            )
        }
        Card("Audio in the video editor and tools") {
            Choice(
                "Default output format", AudioOutput.entries, AudioOutput.of(settings.audioFormat),
                { chosen -> services.settings.update { it.copy(audioFormat = chosen.name) } },
            ) { it.label }
        }
            }
            "digicam" -> Card("Saving photos") {
                Choice(
                    "Save new photos to", listOf("DEVICE", "APP"), saveTo,
                    { chosen ->
                        saveTo = chosen
                        camera.edit().putString("saveTo", chosen).apply()
                    },
                ) { if (it == "DEVICE") "Phone gallery" else "Digicam gallery inside the app" }
                Hint("Photos kept inside the app can be copied to the phone's gallery from the Digicam gallery at any time.")
                ToggleRow(
                    "Also keep the untouched original", keepOriginal,
                    { value ->
                        keepOriginal = value
                        camera.edit().putBoolean("keepOriginal", value).apply()
                    },
                )
                ToggleRow("Gridlines", gridlines, { v -> gridlines = v; camera.edit().putBoolean("grid", v).apply() })
                ToggleRow("Mirror front camera", mirror, { v -> mirror = v; camera.edit().putBoolean("mirror", v).apply() })
                ToggleRow("Camera shutter sound", shutterSound, { v -> shutterSound = v; camera.edit().putBoolean("shutterSound", v).apply() })
                Hint("The camera, its effects and the timer are chosen on the camera screen and remembered.")
            }
            "appearance" -> {
        Card("Appearance") {
            Choice(
                "Theme", ThemeChoice.entries, settings.theme,
                { chosen -> services.settings.update { it.copy(theme = chosen) } },
            ) { it.label }
        }
            }
            "storage" -> {
        Card("Save location") {
            ToggleRow(
                "Save exports to the device automatically", settings.autoSaveExports,
                { on -> services.settings.update { it.copy(autoSaveExports = on) } },
            )
            Hint("When on, a finished export is saved straight to the location below. Turn off to save only when you tap Save.")
            val folder = settings.exportFolder
            Label(
                if (folder == null) "Saved files go to Downloads/Pixonical on this device."
                else "Saved files go to: ${folderName(folder)}",
                size = 13,
            )
            Buttons {
                AppButton("Choose another folder", {
                    try {
                        folderPicker.launch(null)
                    } catch (_: android.content.ActivityNotFoundException) {
                        toast(context, "The system file picker is not available.")
                    }
                })
                if (folder != null) {
                    AppButton("Use Downloads", {
                        releaseFolder(context, folder, keep = null)
                        services.settings.update { it.copy(exportFolder = null) }
                    })
                }
            }
        }
        Card("Storage") {
            Label("Temporary files: ${tempSize?.let { Format.bytes(it) } ?: "…"}", size = 13)
            Label("Saved results:   ${outputSize?.let { Format.bytes(it) } ?: "…"}", size = 13)
            AppButton(
                "Clear temporary files",
                {
                    if (!services.jobs.isBusy) {
                        services.workspace.clearTemp()
                        refresh++
                        toast(context, "Temporary files cleared")
                    }
                },
                enabled = !busy,
            )
            Label("Results are removed only when you delete them in History.", size = 12)
        }
            }
            "performance" -> {
        Card("Processing") {
            Choice(
                "Speed or quality for background removal", ProcessingMode.entries, settings.processingMode,
                { chosen -> services.settings.update { it.copy(processingMode = chosen) } },
            ) { it.label }
            ToggleRow(
                "Keep the screen on while processing", settings.keepScreenOn,
                { value -> services.settings.update { it.copy(keepScreenOn = value) } },
            )
        }
        Card("This device") {
            Label(device, size = 12)
        }
            }
            "about" -> {
        Card("Developer") {
            SettingsRow(R.drawable.ic_t_info, "@aryaficial", "github.com/aryaficial") {
                try {
                    // Opened by the phone's browser: the app itself has no internet access.
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(DEVELOPER_URL)))
                } catch (_: android.content.ActivityNotFoundException) {
                    toast(context, "No browser can open this link.")
                }
            }
        }
        Card("Pixonical ${BuildConfig.VERSION_NAME}") {
            Label(PRIVACY, size = 13)
            Hint(
                "Background removal uses classical signal processing, not AI. Long or 4K " +
                    "videos take time; keep the app open while they process."
            )
            Hint(
                "Open source: OpenCV, PdfBox-Android and CameraX (Apache License 2.0), Android Jetpack, Kotlin. " +
                    "Fonts under the SIL Open Font License and their other bundled licences."
            )
            Hint(TWEMOJI_CREDIT)
        }
            }
        }
    }
}

private class SettingsPage(val id: String, val icon: Int, val title: String, val summary: String)

private val SETTINGS_PAGES = listOf(
    SettingsPage("photo", R.drawable.ic_t_image, "Photo editor", "Default format and quality"),
    SettingsPage("video", R.drawable.ic_t_video, "Video and audio", "Quality, H.265, audio format"),
    SettingsPage("digicam", R.drawable.ic_t_camera, "Digicam", "Where photos are saved"),
    SettingsPage("appearance", R.drawable.ic_t_theme, "Appearance", "Dark, light or follow the device"),
    SettingsPage("storage", R.drawable.ic_t_storage, "Media and storage", "Save location, temporary files"),
    SettingsPage("performance", R.drawable.ic_t_speed, "Performance", "Speed or quality, screen on"),
    SettingsPage("about", R.drawable.ic_t_info, "About and privacy", "Developer, licences and your data"),
)

@Composable
private fun SettingsRow(icon: Int, title: String, summary: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Surface).border(1.dp, Ui.Line, Ui.Corner)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, null, size = 24, color = Ui.Text)
        Column(Modifier.weight(1f)) {
            Label(title, size = 15, bold = true, maxLines = 1)
            Label(summary, size = 12, color = Ui.Muted, maxLines = 1)
        }
        Icon(R.drawable.ic_t_right, null, size = 18, color = Ui.Muted)
    }
}

private fun releaseFolder(context: android.content.Context, old: String?, keep: Uri?) {
    val uri = old?.let { Uri.parse(it) } ?: return
    if (uri == keep) return
    try {
        context.contentResolver.releasePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
    } catch (_: SecurityException) {
        // The permission was already gone.
    }
}

private fun folderName(tree: String): String =
    Uri.decode(tree.substringAfterLast('/')).orEmpty().substringAfter(':').ifBlank { "storage root" }

private const val DEVELOPER_URL = "https://github.com/aryaficial"

private const val TWEMOJI_CREDIT =
    "Emoji stickers: Twemoji, copyright 2019 Twitter, Inc and other contributors, licensed under " +
        "CC BY 4.0 (creativecommons.org/licenses/by/4.0). Changed here: redrawn from the vector art " +
        "with a white sticker edge. All other stickers were drawn for Pixonical."

private const val PRIVACY =
    "All processing happens on this device. The app does not request internet access, has no " +
        "accounts, advertising, analytics or tracking, and collects nothing. If you allow photo and video " +
        "access, the selection screens list your library on this device; the system file picker works " +
        "without it. The camera is used only on the camera screen. Your originals are never changed. " +
        "So that waveforms open quickly, their loudness values are kept in the app cache under coded names. " +
        "The developer link under About opens in your browser."
