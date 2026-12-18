package com.mediastudio.app.ui

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.mediastudio.core.Errors
import com.mediastudio.core.Exporter
import com.mediastudio.core.Format
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

fun toast(context: Context, text: String) = Toast.makeText(context, text, Toast.LENGTH_LONG).show()

class OutputActions(
    /** Saves one file to the save location (Downloads unless Settings says otherwise). */
    val save: (File) -> Unit,
    /** Saves every file to the save location. */
    val saveAll: (List<File>) -> Unit,
    /** Bundles the files into one archive in the save location. */
    val saveZip: (List<File>) -> Unit,
    val share: (List<File>) -> Unit,
    val open: (File) -> Unit,
)

@Composable
fun rememberOutputActions(): OutputActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val app = context.applicationContext as com.mediastudio.app.MediaStudioApp

    /** Saves without a picker: the folder chosen in Settings, otherwise Downloads/Pixonical. */
    fun run(done: (String) -> String, block: suspend (String?) -> String) {
        scope.launch {
            try {
                val where = block(app.services.settings.current.exportFolder)
                toast(context, done(where))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                toast(context, Errors.describe(e))
            }
        }
    }

    fun uriFor(file: File) = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    fun start(intent: Intent) {
        try {
            context.startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            toast(context, "No installed app can handle this file.")
        }
    }

    fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: ActivityNotFoundException) {
            toast(context, "Nothing can open this right now.")
        } catch (e: IllegalArgumentException) {
            toast(context, "This file is no longer available.")
        }
    }

    return OutputActions(
        save = { file ->
            if (!file.isFile) toast(context, "The output no longer exists.")
            else run({ "Saved ${file.name} to $it" }) { tree -> Exporter.saveAuto(context, listOf(file), tree) }
        },
        saveAll = { list ->
            run({ "Saved ${list.size} files to $it" }) { tree -> Exporter.saveAuto(context, list, tree) }
        },
        saveZip = { list ->
            val first = list.firstOrNull()?.nameWithoutExtension?.substringBeforeLast("-p") ?: "pages"
            run({ "Saved $first.zip to $it" }) { tree -> Exporter.saveZipAuto(context, list, "$first.zip", tree) }
        },
        share = { list ->
            guarded {
                val uris = ArrayList(list.filter { it.isFile }.map { uriFor(it) })
                if (uris.isEmpty()) {
                    toast(context, "The output no longer exists.")
                } else {
                    val types = list.map { Format.mimeForName(it.name) }.distinct()
                    val intent = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE)
                    intent.type = types.singleOrNull() ?: "*/*"
                    if (uris.size == 1) intent.putExtra(Intent.EXTRA_STREAM, uris[0])
                    else intent.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                    val clip = ClipData.newRawUri(null, uris[0])
                    uris.drop(1).forEach { clip.addItem(ClipData.Item(it)) }
                    intent.clipData = clip
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    start(Intent.createChooser(intent, "Share"))
                }
            }
        },
        open = { file ->
            guarded {
                if (!file.isFile) {
                    toast(context, "The output no longer exists.")
                } else {
                    start(
                        Intent(Intent.ACTION_VIEW)
                            .setDataAndType(uriFor(file), Format.mimeForName(file.name))
                            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    )
                }
            }
        },
    )
}

private val autoSaved: MutableSet<String> = java.util.Collections.synchronizedSet(HashSet())

/**
 * Saves a just-finished export to the device on its own when "Save exports to the device automatically" is on
 * (the default). Each finished set of files is saved once, however often the screen redraws. Returns whether
 * the setting is on, so the screen can say so.
 */
@Composable
fun AutoSaveOutputs(files: List<File>, actions: OutputActions): Boolean {
    val app = LocalContext.current.applicationContext as com.mediastudio.app.MediaStudioApp
    val on = app.services.settings.flow.collectAsStateWithLifecycle().value.autoSaveExports
    val key = files.joinToString("|") { "${it.absolutePath}:${it.lastModified()}" }
    LaunchedEffect(key, on) {
        if (on && files.isNotEmpty() && files.all { it.isFile } && autoSaved.add(key)) actions.saveAll(files)
    }
    return on
}
