package com.mediastudio.app.screens

import com.mediastudio.app.ui.IconBadge
import androidx.compose.ui.res.painterResource
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mediastudio.app.Category
import com.mediastudio.app.R
import com.mediastudio.app.Services
import com.mediastudio.app.Studio
import com.mediastudio.app.Tool
import com.mediastudio.app.studio.Chip
import com.mediastudio.app.studio.ChipRow
import com.mediastudio.app.studio.StartCard
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.AppDialog
import com.mediastudio.core.HistoryEntry
import com.mediastudio.app.ui.Card
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Icon
import com.mediastudio.app.ui.IconButton
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.OutputActions
import com.mediastudio.app.ui.OutputButtons
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.app.ui.rememberOutputActions
import com.mediastudio.app.ui.rememberPreview
import com.mediastudio.core.Format
import com.mediastudio.core.JobState
import com.mediastudio.core.JobStatus
import java.io.File

private val QUICK = listOf(
    Tool.BACKGROUND, Tool.VIDEO_COMPRESS, Tool.IMAGE_COMPRESS, Tool.GIF_MAKER, Tool.GIF_TO_VIDEO,
    Tool.VIDEO_TO_AUDIO,
)

/** The editors first, then shortcuts to single tools and recent work. */
@Composable
fun HomeScreen(services: Services, open: (String) -> Unit) {
    Column(Modifier.fillMaxSize().background(Ui.Background)) {
        Row(
            Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                // The supplied wordmark; a pale variant of the same lettering reads on dark.
                Image(
                    painterResource(if (Ui.dark) R.drawable.wordmark_dark else R.drawable.wordmark_light),
                    "Pixonical", Modifier.height(40.dp).width(150.dp),
                    contentScale = ContentScale.Fit, alignment = Alignment.CenterStart,
                )
            }
            IconButton(R.drawable.ic_t_history, "History", { open("history") })
            IconButton(R.drawable.ic_t_settings, "Settings", { open("settings") })
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.widthIn(max = 720.dp).fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                JobCard(services)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Hero(Studio.PHOTO, Color(0xFF9E1553), Color(0xFFE4547F), Modifier.weight(1f), open)
                    Hero(Studio.VIDEO, Color(0xFF14507A), Color(0xFF0E8579), Modifier.weight(1f), open)
                }
                DigicamCard { open("camera") }
                listOf(Studio.COLLAGE, Studio.ASCII, Studio.AUDIO, Studio.PDF, Studio.VISUAL).forEach { studio ->
                    StartCard(studio.icon, studio.title, studio.description) { open(studio.route) }
                }
                Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("Quick tools", Modifier.weight(1f), size = 16, bold = true)
                    Chip("All tools", false, { open("tools") })
                }
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    QUICK.forEach { tool ->
                        Column(
                            Modifier.width(86.dp).clip(Ui.Corner)
                                .clickable(role = Role.Button) { open("tool/${tool.name}") }.padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            IconBadge(tool.icon, 50)
                            Label(shortName(tool), Modifier.fillMaxWidth(), size = 11, maxLines = 2, center = true)
                        }
                    }
                }
                Recent(services, open)
                Spacer(Modifier.height(8.dp))
            }
        }
    }
}

private fun shortName(tool: Tool) = when (tool) {
    Tool.BACKGROUND -> "Remove background"
    Tool.VIDEO_COMPRESS -> "Compress video"
    Tool.IMAGE_COMPRESS -> "Compress picture"
    Tool.GIF_MAKER -> "Make GIF"
    Tool.GIF_TO_VIDEO -> "GIF to video"
    Tool.VIDEO_TO_AUDIO -> "Video to audio"
    else -> tool.title
}

/** The way into the camera: a card like the two editors above it, across the full width. */
@Composable
private fun DigicamCard(open: () -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    Row(
        Modifier.fillMaxWidth().graphicsLayer {
            scaleX = if (pressed) 0.98f else 1f
            scaleY = if (pressed) 0.98f else 1f
        }.clip(Ui.Corner).background(Brush.linearGradient(listOf(Color(0xFF26315C), Color(0xFF4A5FB8))))
            .clickable(touches, null, role = Role.Button, onClickLabel = "Open the Digicam", onClick = open)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(Ui.Pill).background(Color.White.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) { Icon(R.drawable.ic_t_camera, null, size = 26, color = Color.White) }
        Column(Modifier.weight(1f)) {
            Label("Digicam", size = 17, bold = true, color = Color.White, maxLines = 1)
            Label("Some moments deserve to outlive time", size = 11, color = Color.White, maxLines = 2)
        }
        Icon(R.drawable.ic_t_right, null, size = 20, color = Color.White)
    }
}

/** One of the two main editors, as a large card which sinks a little when pressed. */
@Composable
private fun Hero(studio: Studio, from: Color, to: Color, modifier: Modifier, open: (String) -> Unit) {
    val touches = remember { MutableInteractionSource() }
    val pressed by touches.collectIsPressedAsState()
    Column(
        modifier.height(132.dp).graphicsLayer {
            scaleX = if (pressed) 0.96f else 1f
            scaleY = if (pressed) 0.96f else 1f
        }.clip(Ui.Corner).background(Brush.linearGradient(listOf(from, to)))
            .clickable(touches, null, role = Role.Button) { open(studio.route) }.padding(14.dp),
    ) {
        Box(
            Modifier.size(46.dp).clip(Ui.Pill).background(Color.White.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center,
        ) { Icon(studio.icon, null, size = 26, color = Color.White) }
        Spacer(Modifier.weight(1f))
        Label(studio.title, size = 17, bold = true, color = Color.White, maxLines = 1)
        Label(studio.description, size = 11, color = Color.White, maxLines = 2)
    }
}

/** The running task and its result, so that nothing is lost after an editor is closed. */
@Composable
private fun JobCard(services: Services) {
    val state by services.jobs.state.collectAsStateWithLifecycle()
    val actions = rememberOutputActions()
    when (val s = state) {
        is JobState.Running -> Card(s.title) {
            Label(s.stage, size = 13)
            ProgressBar(s.fraction)
            AppButton("Cancel", { services.jobs.cancel() })
        }
        // A finished job is listed under Recent exports; no extra card is shown.
        is JobState.Done -> Unit
        is JobState.Failed -> Card("Could not finish") {
            Label(s.message, color = Ui.Red, size = 13)
            AppButton("Dismiss", { services.jobs.reset() })
        }
        is JobState.Cancelled, JobState.Idle -> Unit
    }
}

@Composable
private fun Recent(services: Services, open: (String) -> Unit) {
    val entries by services.history.entries.collectAsStateWithLifecycle()
    val actions = rememberOutputActions()
    val recent = remember(entries) {
        entries.asSequence().filter { it.status == JobStatus.COMPLETED }
            .mapNotNull { entry -> entry.path?.let { File(it) }?.takeIf { it.isFile }?.let { entry to it } }
            .take(5).toList()
    }
    var deleting by remember { mutableStateOf<Pair<HistoryEntry, File>?>(null) }
    if (recent.isEmpty()) return
    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Label("Recent exports", Modifier.weight(1f), size = 16, bold = true)
        Chip("History", false, { open("history") })
    }
    recent.forEach { (entry, file) ->
        RecentRow(file, actions, { deleting = entry to file }) {
            val uri = Uri.fromFile(file)
            when (Format.mimeForName(file.name).substringBefore('/')) {
                "image" -> { services.pendingPhoto = uri; open(Studio.PHOTO.route) }
                "video" -> { services.pendingVideo = uri; open(Studio.VIDEO.route) }
                "audio" -> { services.pendingAudio = uri; open(Studio.AUDIO.route) }
                else -> actions.open(file)
            }
        }
    }
    deleting?.let { (entry, file) ->
        AppDialog("Delete ${file.name}?", { deleting = null }) {
            Hint("The file is removed from this phone. This cannot be undone.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton("Cancel", { deleting = null })
                AppButton("Delete", { services.history.delete(entry); deleting = null }, primary = true)
            }
        }
    }
}

@Composable
private fun RecentRow(file: File, actions: OutputActions, onDelete: () -> Unit, onEdit: () -> Unit) {
    val mime = Format.mimeForName(file.name)
    Row(
        Modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Surface).border(1.dp, Ui.Line, Ui.Corner)
            .clickable(onClickLabel = "Open in editor", role = Role.Button, onClick = onEdit).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val picture = if (mime.startsWith("image/")) rememberPreview(Uri.fromFile(file), 30_000) else null
        if (picture != null) {
            Image(
                picture.asImageBitmap(), null, Modifier.size(46.dp).clip(Ui.Corner),
                contentScale = ContentScale.Crop,
            )
        } else IconBadge(
            when (mime.substringBefore('/')) {
                "video" -> R.drawable.ic_t_video
                "audio" -> R.drawable.ic_t_audio
                "image" -> R.drawable.ic_t_image
                else -> if (mime == "application/pdf") R.drawable.ic_t_pdf else R.drawable.ic_t_utility
            }, 40,
        )
        Column(Modifier.weight(1f)) {
            Label(file.name, size = 13, bold = true, maxLines = 1)
            Label(Format.bytes(file.length()), size = 11, color = Ui.Muted)
        }
        IconButton(R.drawable.ic_t_export, "Share ${file.name}", { actions.share(listOf(file)) })
        IconButton(R.drawable.ic_t_trash, "Delete ${file.name}", onDelete)
    }
}

/** A studio or a tool, as listed on the tools screen. */
private class Entry(val route: String, val title: String, val description: String, @DrawableRes val icon: Int)

private enum class Filter(val label: String, val category: Category?) {
    ALL("All", null), IMAGE("Image", Category.IMAGE), VIDEO("Video", Category.VIDEO),
    AUDIO("Audio", Category.AUDIO),
}

/** Single purpose tools, with search. */
@Composable
fun ToolsScreen(open: (String) -> Unit, onBack: () -> Unit) {
    var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    val tools = if (searching) Tool.search(query)
    else Tool.entries.filter { filter.category == null || it.category == filter.category }
    // A search also finds the editors, where many jobs are done.
    val studios = if (searching) Studio.search(query) else emptyList()
    val entries = studios.map { Entry(it.route, it.title, it.description, it.icon) } +
        tools.map { Entry("tool/${it.name}", it.title, it.description, it.icon) }

    Column(Modifier.fillMaxSize().background(Ui.Background)) {
        TopBar("Tools", onBack)
        Column(
            Modifier.fillMaxWidth().background(Ui.Surface).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextInput(
                    "", query, { query = it }, Modifier.weight(1f), numbersOnly = false,
                    placeholder = "Search tools and editors",
                )
                if (searching) IconButton(R.drawable.ic_t_close, "Clear search", { query = "" })
            }
            if (!searching) ChipRow(Filter.entries, filter, { it.label }) { filter = it }
        }
        AnimatedContent(filter, Modifier.weight(1f).fillMaxWidth(), label = "tools") { shown ->
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                // The outgoing page stays empty while the new one fades in.
                val current = shown == filter
                if (current && entries.isEmpty()) {
                    Label("Nothing matches \"$query\".", Modifier.padding(24.dp), color = Ui.Muted)
                }
                LazyVerticalGrid(
                    GridCells.Adaptive(156.dp),
                    Modifier.widthIn(max = 920.dp).fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(if (current) entries else emptyList(), key = { it.route }) { entry ->
                        Column(
                            Modifier.fillMaxWidth().height(138.dp).clip(Ui.Corner).background(Ui.Surface)
                                .border(1.dp, Ui.Line, Ui.Corner)
                                .clickable(role = Role.Button) { open(entry.route) }.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            IconBadge(entry.icon, 40)
                            Spacer(Modifier.weight(1f))
                            Label(entry.title, size = 13, bold = true, maxLines = 2)
                            Label(entry.description, size = 11, color = Ui.Muted, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
