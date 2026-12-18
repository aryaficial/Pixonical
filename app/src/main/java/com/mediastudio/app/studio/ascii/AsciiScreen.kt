package com.mediastudio.app.studio.ascii

import androidx.compose.foundation.shape.RoundedCornerShape
import com.mediastudio.app.studio.rememberPicker

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mediastudio.app.R
import com.mediastudio.app.studio.Busy
import com.mediastudio.app.studio.Chip
import com.mediastudio.app.studio.ChipRow
import com.mediastudio.app.studio.ColorPicker
import com.mediastudio.app.studio.ConfirmDialog
import com.mediastudio.app.studio.EditorPanel
import com.mediastudio.app.studio.EditorTopBar
import com.mediastudio.app.studio.ExportPanel
import com.mediastudio.app.studio.StartCard
import com.mediastudio.app.studio.ToolEntry
import com.mediastudio.app.studio.ToolStrip
import com.mediastudio.app.studio.rememberMultiPicker
import com.mediastudio.app.studio.video.ActionGrid
import com.mediastudio.app.studio.video.ActionRow
import com.mediastudio.app.studio.video.GridAction
import com.mediastudio.app.ui.AppButton
import com.mediastudio.app.ui.ChoiceTiles
import com.mediastudio.app.ui.Hint
import com.mediastudio.app.ui.IconPicture
import com.mediastudio.app.ui.Label
import com.mediastudio.app.ui.OptionChips
import com.mediastudio.app.ui.RatioShape
import com.mediastudio.app.ui.ShapeGlyph
import com.mediastudio.app.ui.SliderRow
import com.mediastudio.app.ui.TextInput
import com.mediastudio.app.ui.ToggleRow
import com.mediastudio.app.ui.TopBar
import com.mediastudio.app.ui.Ui
import com.mediastudio.image.ImageFormat
import com.mediastudio.image.collage.CellShape
import com.mediastudio.image.collage.CellShapes
import com.mediastudio.image.collage.CellView
import com.mediastudio.image.collage.CollageAspect
import com.mediastudio.image.collage.CollageBackground
import com.mediastudio.image.collage.CollageGeometry
import com.mediastudio.image.collage.CollageRenderer
import com.mediastudio.image.collage.CollageStyle
import com.mediastudio.image.collage.CollageTemplates
import com.mediastudio.image.collage.FreeLayout
import com.mediastudio.image.collage.Template
import kotlin.math.max
import kotlin.math.roundToInt
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mediastudio.app.MediaStudioApp
import com.mediastudio.app.Services
import com.mediastudio.app.ui.loadPreview
import com.mediastudio.app.ui.ToggleChip
import com.mediastudio.core.Errors
import com.mediastudio.core.Format
import com.mediastudio.core.SourceFiles
import com.mediastudio.image.ImageCodec
import com.mediastudio.image.fx.AsciiArt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext

private val PICTURES = listOf("image/*")

enum class AsciiPanel { CHARACTERS, SIZE, LOOK, EXPORT }

class AsciiModel(app: Application) : AndroidViewModel(app) {
    val services: Services = (app as MediaStudioApp).services

    var uri by mutableStateOf<String?>(null)
        private set
    var picture by mutableStateOf<Bitmap?>(null)
        private set
    var busy by mutableStateOf(false)
        private set
    var message by mutableStateOf<String?>(null)
    var panel by mutableStateOf<AsciiPanel?>(null)

    var set by mutableIntStateOf(0)
    var custom by mutableStateOf("")
    var size by mutableFloatStateOf(0.4f)
    var contrast by mutableFloatStateOf(0.6f)
    var colour by mutableStateOf(true)
    var invert by mutableStateOf(false)
    var paper by mutableStateOf(false)

    // Export settings.
    var asText by mutableStateOf(false)
    var format by mutableStateOf(ImageFormat.PNG)
    var longSide by mutableIntStateOf(2048)
    var columns by mutableFloatStateOf(120f)
    var name by mutableStateOf("ascii")

    val chars: String get() = AsciiArt.chars(set, custom)

    fun cell(longest: Int) = ((5 + size * 22) * longest / 1000f).toInt().coerceAtLeast(6)

    fun load(picked: Uri) {
        viewModelScope.launch {
            busy = true
            try {
                val context = getApplication<Application>()
                picture = loadPreview(context, picked, 1_000_000) ?: error("This picture could not be read.")
                uri = picked.toString()
                name = SourceFiles.describe(context, picked).name.substringBeforeLast('.') + "-ascii"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                message = Errors.describe(e)
            } finally {
                busy = false
            }
        }
    }

    fun export(): Boolean {
        val source = uri ?: return false
        val context = getApplication<Application>()
        val text = asText
        val kind = format
        val side = longSide
        val columnCount = columns.toInt()
        val characters = chars
        val title = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "ascii" }
        val cellOf = { longest: Int -> cell(longest) }
        val color = colour; val inv = invert; val pap = paper; val con = contrast
        return services.jobs.start(TOOL, "ASCII maker", title, side.toLong() * side) {
            progress.stage("Reading the picture")
            val bitmap = runBlocking { ImageCodec.decode(context, Uri.parse(source), if (text) 1_500_000 else side * side * 6 / 10).bitmap }
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            if (text) {
                progress.stage("Writing text")
                val file = newOutput("$title.txt")
                file.writeText(AsciiArt.toText(pixels, bitmap.width, bitmap.height, columnCount, characters, invert = inv))
                note("$columnCount characters wide · ${Format.bytes(file.length())}")
            } else {
                progress.stage("Drawing characters")
                AsciiArt.apply(pixels, bitmap.width, bitmap.height, cellOf(maxOf(bitmap.width, bitmap.height)), characters, color, inv, pap, con)
                val out = Bitmap.createBitmap(pixels, bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                val file = newOutput("$title.${kind.extension}")
                file.outputStream().buffered().use { ImageCodec.encode(out, kind, 92, it) }
                note("${out.width} × ${out.height} · ${Format.bytes(file.length())}")
                out.recycle()
            }
            bitmap.recycle()
        }
    }

    companion object { const val TOOL = "ascii" }
}

@Composable
fun AsciiScreen(onClose: () -> Unit) {
    val model: AsciiModel = viewModel()
    val pick = rememberPicker { model.load(it) }
    if (model.picture == null) {
        Column(Modifier.fillMaxSize().background(Ui.Background)) {
            TopBar("ASCII maker", onClose)
            Box(Modifier.weight(1f).fillMaxWidth().padding(20.dp), contentAlignment = Alignment.Center) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    StartCard(R.drawable.ic_t_ascii, "Choose a picture", "Turn it into letters, numbers and symbols") { pick(PICTURES) }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("Colour or mono", "Any characters", "Picture or text").forEach { tag ->
                            Box(Modifier.clip(Ui.Pill).background(Ui.Surface).padding(horizontal = 12.dp, vertical = 6.dp)) {
                                Label(tag, size = 12, color = Ui.Muted, maxLines = 1)
                            }
                        }
                    }
                    model.message?.let { Label(it, color = Ui.Red, size = 13) }
                }
            }
        }
    } else AsciiWorkspace(model, pick, onClose)
    if (model.busy) Busy("Reading picture")
}

@Composable
private fun GlyphPicture(sample: String, on: Boolean) {
    Box(
        Modifier.size(width = 62.dp, height = 46.dp).background(if (on) Ui.AccentSoft else Ui.Raised, RoundedCornerShape(12.dp))
            .border(if (on) 2.dp else 0.dp, if (on) Ui.Accent else Color.Transparent, RoundedCornerShape(12.dp)),
        contentAlignment = Alignment.Center,
    ) {
        androidx.compose.foundation.text.BasicText(
            sample, maxLines = 1,
            style = androidx.compose.ui.text.TextStyle(
                fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 13.sp, color = if (on) Ui.Accent else Ui.Text,
            ),
        )
    }
}

@Composable
private fun AsciiWorkspace(model: AsciiModel, pick: (List<String>) -> Unit, onClose: () -> Unit) {
    BackHandler { if (model.panel != null) model.panel = null else onClose() }
    Column(Modifier.fillMaxSize().background(Ui.Stage)) {
        EditorTopBar(onClose, false, false, {}, {}, { model.panel = AsciiPanel.EXPORT }, true)
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { AsciiPreview(model) }
        when (model.panel) {
            AsciiPanel.CHARACTERS -> EditorPanel("Characters", { model.panel = null }, maxHeight = 360) {
                Hint("Pick a style. Characters are ranked by how much ink they use, from light to dense.")
                ChoiceTiles(AsciiArt.sets, AsciiArt.sets[model.set.coerceIn(0, AsciiArt.sets.lastIndex)], { it.name }, { model.set = it.id }) { s, on ->
                    GlyphPicture(if (s.id == AsciiArt.CUSTOM) "abc" else s.chars.trim().take(4), on)
                }
                if (model.set == AsciiArt.CUSTOM) {
                    TextInput("Your characters", model.custom, { model.custom = it.take(40) }, numbersOnly = false, placeholder = "Letters, numbers, symbols")
                }
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Ui.Raised).padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Label("Light", size = 11, color = Ui.Muted)
                    androidx.compose.foundation.text.BasicText(
                        model.chars.trim().ifEmpty { "-" }.take(24), maxLines = 1, modifier = Modifier.weight(1f),
                        style = androidx.compose.ui.text.TextStyle(
                            fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 15.sp, color = Ui.Text,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        ),
                    )
                    Label("Dense", size = 11, color = Ui.Muted)
                }
            }
            AsciiPanel.SIZE -> EditorPanel("Size and contrast", { model.panel = null }, maxHeight = 260) {
                SliderRow("Character size", model.size, { model.size = it }, text = if (model.size < 0.34f) "Fine" else if (model.size < 0.67f) "Medium" else "Bold")
                SliderRow("Contrast", model.contrast, { model.contrast = it }, text = "${(model.contrast * 100).toInt()}%")
                Hint("Smaller characters keep more detail; larger ones look more graphic.")
            }
            AsciiPanel.LOOK -> EditorPanel("Look", { model.panel = null }, maxHeight = 300) {
                ToggleRow("Colour", model.colour, { model.colour = it })
                Hint("Tint each character with the colour of the picture. Off gives plain white characters.")
                ToggleRow("Invert", model.invert, { model.invert = it })
                Hint("Swap light and dark characters.")
                ToggleRow("Paper", model.paper, { model.paper = it })
                Hint("Dark characters on a light page, like a printout.")
            }
            AsciiPanel.EXPORT -> ExportPanel(model.services, AsciiModel.TOOL, { model.panel = null }, "Save", true, { model.export() }) {
                OptionChips(listOf(false, true), model.asText, { model.asText = it }, { if (it) "Text file" else "Picture" }, title = "Save as")
                if (model.asText) SliderRow("Characters across", model.columns, { model.columns = it }, 40f..300f, text = "${model.columns.toInt()}")
                else {
                    OptionChips(listOf(ImageFormat.PNG, ImageFormat.JPEG, ImageFormat.WEBP), model.format, { model.format = it }, { it.label }, title = "Format")
                    OptionChips(listOf(1080, 2048, 3000, 4096), model.longSide, { model.longSide = it }, { "$it px" }, title = "Longest side")
                }
                TextInput("File name", model.name, { model.name = it }, numbersOnly = false, placeholder = "ascii")
            }
            null -> ToolStrip(
                listOf(
                    ToolEntry(R.drawable.ic_t_ascii, "Characters") { model.panel = AsciiPanel.CHARACTERS },
                    ToolEntry(R.drawable.ic_t_zoom, "Size") { model.panel = AsciiPanel.SIZE },
                    ToolEntry(R.drawable.ic_t_palette, "Look") { model.panel = AsciiPanel.LOOK },
                    ToolEntry(R.drawable.ic_t_replace, "Picture") { pick(PICTURES) },
                ),
                spread = true,
            )
        }
    }
}

@Composable
private fun AsciiPreview(model: AsciiModel) {
    val source = model.picture ?: return
    val chars = model.chars
    val rendered by produceState<Bitmap?>(null, source, chars, model.size, model.contrast, model.colour, model.invert, model.paper) {
        value = withContext(Dispatchers.Default) {
            val pixels = IntArray(source.width * source.height)
            source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            AsciiArt.apply(pixels, source.width, source.height, model.cell(maxOf(source.width, source.height)), chars, model.colour, model.invert, model.paper, model.contrast)
            Bitmap.createBitmap(pixels, source.width, source.height, Bitmap.Config.ARGB_8888)
        }
    }
    var comparing by remember { mutableStateOf(false) }
    val shown = rendered
    val cell = model.cell(maxOf(source.width, source.height))
    Box(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.fillMaxSize().clip(RoundedCornerShape(18.dp)).background(if (model.paper) Color(0xFFF4F1EA) else Color(0xFF0A0C10))
                .border(1.dp, Ui.Line, RoundedCornerShape(18.dp))
                .pointerInput(Unit) { detectTapGestures(onPress = { comparing = true; tryAwaitRelease(); comparing = false }) },
            contentAlignment = Alignment.Center,
        ) {
            if (comparing) Image(source.asImageBitmap(), "Original picture", Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit)
            else if (shown != null) Image(shown.asImageBitmap(), "ASCII picture", Modifier.fillMaxSize().padding(10.dp), contentScale = ContentScale.Fit)
            else androidx.compose.material3.CircularProgressIndicator(Modifier.size(28.dp), color = Ui.Accent)
            Row(
                Modifier.align(Alignment.BottomCenter).padding(10.dp).clip(Ui.Pill).background(Color(0xCC000000)).padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Label(if (comparing) "Original" else "About ${source.width / cell} × ${source.height / cell} characters", size = 11, color = Color.White, maxLines = 1)
                if (!comparing) Label("Hold to compare", size = 11, color = Color(0xFFB0B6C0), maxLines = 1)
            }
        }
    }
}
