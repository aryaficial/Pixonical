package com.mediastudio.app.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.mediastudio.app.ui.Editor
import com.mediastudio.app.ui.OptionChips
import com.mediastudio.app.ui.Panel
import com.mediastudio.app.R
import com.mediastudio.app.ui.Advanced
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.Buttons
import com.mediastudio.app.ui.Card
import com.mediastudio.app.ui.Choice
import com.mediastudio.app.ui.CompareImages
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.Picture
import com.mediastudio.app.ui.ProgressBar
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.ToolModel
import com.mediastudio.app.ui.perFile
import com.mediastudio.app.ui.rememberPreview
import com.mediastudio.core.Format
import com.mediastudio.core.InfoSection
import com.mediastudio.core.MediaException
import com.mediastudio.core.MediaInspector
import com.mediastudio.core.SourceFile
import com.mediastudio.image.CompressRequest
import com.mediastudio.image.Dimensions
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.ImageInfo
import com.mediastudio.image.ImageOps
import com.mediastudio.image.Orientation
import com.mediastudio.image.Resampling
import com.mediastudio.image.ResizeMath
import com.mediastudio.image.ResizeRequest
import com.mediastudio.image.SaveOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

@Composable
fun rememberImageInfo(file: SourceFile): ImageInfo? {
    val context = LocalContext.current
    val info by produceState<ImageInfo?>(null, file.uri) {
        value = null
        value = try {
            ImageCodec.info(context, file.uri)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            null
        }
    }
    return info
}

private fun defaultFormat(model: ToolModel) = ImageFormat.of(model.services.settings.current.imageFormat)

@Composable
fun imageCompress(model: ToolModel, file: SourceFile): Editor {
    var format by model.state("format") { defaultFormat(model) }
    var quality by model.state("quality") { model.services.settings.current.imageQuality.toFloat() }
    var target by model.state("target") { "" }
    val info = rememberImageInfo(file)
    val kilobytes = target.toLongOrNull()?.takeIf { it > 0 }
    val request = CompressRequest(format, quality.toInt(), kilobytes?.let { it * 1024 })
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_compress, "Quality") {
                OptionChips(ImageFormat.entries, format, { format = it }, { it.label })
                if (format.lossy) SliderRow("Quality", quality, { quality = it }, 5f..100f, text = "${quality.toInt()}")
                else Hint("This format keeps every pixel, so there is no quality setting.")
                if (info != null) Hint("Original ${info.width} × ${info.height} · ${Format.bytes(file.size)}")
            },
            Panel(R.drawable.ic_t_storage, "Target size") {
                TextInput("Target size in KB (optional)", target, { target = it }, placeholder = "No target")
                Hint("With a target, the quality is chosen automatically to fit under it.")
            },
        ),
        action = perFile("Compress image") { model.services.imageTools.compress(this, it, request) },
    )
}

private enum class SizeMode(val label: String) { PERCENT("Percent"), WIDTH("Width"), HEIGHT("Height"), BOX("Exact / fit") }

/** "Same as original" or a specific format. */
@Composable
fun FormatPicker(format: ImageFormat?, onChange: (ImageFormat?) -> Unit) {
    Choice("Save as", listOf<ImageFormat?>(null) + ImageFormat.entries, format, onChange) { it?.label ?: "Same as original" }
}

@Composable
fun imageConvert(model: ToolModel, file: SourceFile): Editor {
    var format by model.state("format") { defaultFormat(model) }
    var quality by model.state("quality") { 92f }
    val info = rememberImageInfo(file)
    val chosen = format
    val q = quality.toInt()
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_convert, "Format") {
                OptionChips(ImageFormat.entries, format, { format = it }, { it.label })
                if (format.lossy) SliderRow("Quality", quality, { quality = it }, 5f..100f, text = "${quality.toInt()}")
                if (!format.alpha) Hint("Transparent areas become white.")
                info?.let { Hint("${it.mime.substringAfter('/').uppercase()} · ${it.width} × ${it.height} · ${Format.bytes(file.size)}") }
            },
        ),
        action = perFile("Convert image") { item ->
            model.services.imageEditor.apply(this, item, SaveOptions(chosen, q), "-converted") { it }
        },
    )
}

@Composable
fun imageMetadata(model: ToolModel, files: List<SourceFile>): Editor {
    val file = files.first()
    val context = LocalContext.current
    val details by produceState<List<InfoSection>?>(null, file.uri) {
        value = try {
            MediaInspector.inspect(context, file).filter { it.title.startsWith("Camera") }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
            emptyList()
        }
    }
    return Editor(
        panels = listOf(
            Panel(R.drawable.ic_t_meta, "Found") {
                val found = details
                if (found == null) ProgressBar(null)
                else if (found.isEmpty()) Hint("No common camera or location tags were found. Other hidden data is removed too.")
                else found.forEach { InfoRows(it) }
            },
            Panel(R.drawable.ic_t_shield, "Removes") {
                Hint(
                    "Removes location, camera details, dates, comments and embedded thumbnails. JPEG, PNG and WebP " +
                        "pictures are not re-compressed. The original file is not changed."
                )
            },
        ),
        action = perFile("Remove metadata") { model.services.imageEditor.removeMetadata(this, it) },
    )
}
