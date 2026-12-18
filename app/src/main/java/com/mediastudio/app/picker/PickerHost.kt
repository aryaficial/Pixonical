package com.mediastudio.app.picker

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Ui

/** One request to choose files; the answer goes to [onPick]. */
class PickRequest(
    val types: List<String>, val multiple: Boolean, val onCancel: (() -> Unit)? = null, val onPick: (List<Uri>) -> Unit,
)

/**
 * Lets any screen ask for media. The same in-app browser (photos, videos, sounds with thumbnails, search
 * and sorting) opens whatever the screen, so the choice looks and works alike everywhere.
 */
@Stable
class PickerHost {
    var request by mutableStateOf<PickRequest?>(null)
}

val LocalPickerHost = compositionLocalOf<PickerHost?> { null }

private fun hasPhotos(types: List<String>) = types.any { it.startsWith("image/") }
private fun hasVideos(types: List<String>) = types.any { it.startsWith("video/") }
private fun hasSound(types: List<String>) = types.any { it.startsWith("audio/") }
private fun hasDocuments(types: List<String>) = types.any { it == "application/pdf" || it == "*/*" }

/** True when the in-app browser can list these kinds of file. PDFs have their own in-app browser. */
fun browsable(types: List<String>) = hasSound(types) || hasPhotos(types) || hasVideos(types) || types.any { it == "application/pdf" }

/** Draws the browser above the app while a request is open. Place it once, at the top of the app. */
@Composable
fun PickerOverlay(host: PickerHost) {
    val request = host.request ?: return
    val types = request.types
    var documents by remember(request) { mutableStateOf(false) }
    val finish = { uris: List<Uri> ->
        host.request = null
        if (uris.isNotEmpty()) request.onPick(uris)
    }
    val close = {
        host.request = null
        request.onCancel?.invoke()
        Unit
    }
    BackHandler { if (documents && (hasPhotos(types) || hasVideos(types))) documents = false else close() }
    Box(Modifier.fillMaxSize().background(Ui.Background)) {
        when {
            // Only PDFs, or the PDF list chosen from the media browser.
            hasDocuments(types) && !hasPhotos(types) && !hasVideos(types) && !hasSound(types) ||
                documents -> PdfBrowser(request.multiple, finish, { if (documents && (hasPhotos(types) || hasVideos(types))) documents = false else close() })
            hasSound(types) && !hasPhotos(types) -> AudioBrowser(if (request.multiple) "Choose sounds" else "Choose sound", finish, close, request.multiple)
            else -> {
                val kinds = when {
                    hasPhotos(types) && hasVideos(types) -> listOf(MediaKind.ALL, MediaKind.PHOTOS, MediaKind.VIDEOS)
                    hasVideos(types) -> listOf(MediaKind.VIDEOS)
                    else -> listOf(MediaKind.PHOTOS)
                }
                MediaBrowser(
                    title = when {
                        kinds.size > 1 -> "Choose media"
                        kinds.first() == MediaKind.VIDEOS -> "Choose videos"
                        else -> "Choose pictures"
                    },
                    kinds = kinds, multiple = request.multiple, onPick = finish, onClose = close,
                    extraTypes = types.filter { it == "application/pdf" },
                    header = {
                        if (types.any { it == "application/pdf" }) Row(Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                            AppButton("PDF files", { documents = true }, icon = R.drawable.ic_t_pdf)
                        }
                    },
                )
            }
        }
    }
}

/** Opens the system picker directly: for documents the media library cannot list. */
@Composable
internal fun rememberSystemPicker(multiple: Boolean, onPick: (List<Uri>) -> Unit): (List<String>) -> Unit {
    val one = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onPick(listOf(uri))
    }
    val many = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) onPick(uris)
    }
    return { types -> if (multiple) many.launch(types.toTypedArray()) else one.launch(types.toTypedArray()) }
}

/** Asks for files: the in-app browser for pictures, videos and sounds, the system picker for documents. */
@Composable
fun rememberFilePicker(multiple: Boolean, onCancel: (() -> Unit)? = null, onPick: (List<Uri>) -> Unit): (List<String>) -> Unit {
    val host = LocalPickerHost.current
    val system = rememberSystemPicker(multiple, onPick)
    val latest by rememberUpdatedState(onPick)
    val cancelled by rememberUpdatedState(onCancel)
    return { types ->
        if (host != null && browsable(types)) host.request = PickRequest(types, multiple, { cancelled?.invoke() }) { latest(it) }
        else system(types)
    }
}
