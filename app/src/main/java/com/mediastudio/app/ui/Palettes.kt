package com.mediastudio.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.mediastudio.app.R
import com.mediastudio.image.fx.ColorExtractor
import com.mediastudio.image.fx.PaletteColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The palettes the person saved or looked at last, newest first, kept on the phone. */
object PaletteStore {
    private const val KEEP = 12

    private fun prefs(context: Context) = context.getSharedPreferences("palettes", Context.MODE_PRIVATE)

    fun recent(context: Context): List<List<Int>> =
        prefs(context).getString("list", null).orEmpty().split(';').filter { it.isNotBlank() }.mapNotNull { line ->
            line.split(',').mapNotNull { ColorExtractor.parse(it) }.takeIf { it.isNotEmpty() }
        }

    fun save(context: Context, colors: List<Int>) {
        if (colors.isEmpty()) return
        val line = colors.joinToString(",") { ColorExtractor.hex(it) }
        val all = listOf(line) + prefs(context).getString("list", null).orEmpty().split(';').filter { it.isNotBlank() && it != line }
        prefs(context).edit().putString("list", all.take(KEEP).joinToString(";")).apply()
    }
}

/** The colours of a palette as tiles. Tap one to choose it; its HEX and RGB appear below with copy buttons. */
@Composable
fun PaletteView(colors: List<PaletteColor>, onPick: ((Int) -> Unit)? = null, selected: Int? = null) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var shown by remember(colors) { mutableIntStateOf(0) }
    val current = colors.getOrNull(shown.coerceIn(0, (colors.size - 1).coerceAtLeast(0)))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(12.dp))) {
            colors.forEachIndexed { i, c ->
                Box(
                    Modifier.weight(maxOf(0.3f, c.share + 0.15f)).height(58.dp).background(Color(c.argb))
                        .border(if (i == shown) 3.dp else 0.dp, if (i == shown) Ui.Accent else Color.Transparent)
                        .clickable(role = Role.Button, onClickLabel = c.hex) {
                            shown = i
                            onPick?.invoke(c.argb)
                        },
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    if (c.argb == selected) Icon(R.drawable.ic_t_check, null, size = 16, color = Color(c.onColor))
                }
            }
        }
        if (current != null) Row(
            Modifier.fillMaxWidth().clip(Ui.Corner).background(Ui.Raised).padding(start = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(22.dp).clip(RoundedCornerShape(6.dp)).background(Color(current.argb)).border(1.dp, Ui.Line, RoundedCornerShape(6.dp)))
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Label(current.hex, bold = true, size = 14)
                Label("${current.rgb} · ${(current.share * 100).toInt().coerceAtLeast(1)}%", size = 11, color = Ui.Muted)
            }
            IconButton(R.drawable.ic_t_copy, "Copy HEX", { clipboard.setText(AnnotatedString(current.hex)); toast(context, "Copied ${current.hex}") })
            IconButton(R.drawable.ic_t_copyhex, "Copy RGB", { clipboard.setText(AnnotatedString(current.rgb)); toast(context, "Copied ${current.rgb}") })
        }
    }
}

/** Reads the main colours of a picture. */
suspend fun extractPalette(bitmap: Bitmap, count: Int): List<PaletteColor> = withContext(Dispatchers.Default) {
    val small = if (bitmap.width * bitmap.height > 90_000) {
        val k = Math.sqrt(90_000.0 / (bitmap.width * bitmap.height))
        Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * k).toInt()), maxOf(1, (bitmap.height * k).toInt()), true)
    } else bitmap
    val pixels = IntArray(small.width * small.height)
    small.getPixels(pixels, 0, small.width, 0, 0, small.width, small.height)
    ColorExtractor.extract(pixels, small.width, small.height, count)
}

/**
 * Pick colours from a picture. [source] is the picture, or null to ask for one with [pickPicture]; [onPick] gets a
 * colour when a tile is tapped. The palette can be saved and earlier palettes are offered again.
 */
@Composable
fun PaletteExtractor(source: Bitmap?, onPick: (Int) -> Unit, pickPicture: (() -> Unit)? = null, selected: Int? = null) {
    val context = LocalContext.current
    var count by remember { mutableIntStateOf(6) }
    var revision by remember { mutableIntStateOf(0) }
    val colors by produceState(emptyList<PaletteColor>(), source, count) {
        value = if (source == null) emptyList() else extractPalette(source, count)
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (source == null) {
            Hint("Choose a picture to find its main colours.")
            if (pickPicture != null) AppButton("Choose picture", pickPicture, Modifier.fillMaxWidth(), icon = R.drawable.ic_t_eyedropper)
        } else {
            if (colors.isEmpty()) Hint("Reading colours…") else PaletteView(colors, onPick, selected)
            SliderRow("Colours", count.toFloat(), { count = it.toInt() }, 2f..10f, "$count")
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AppButton("Save palette", { PaletteStore.save(context, colors.map { it.argb }); revision++; toast(context, "Palette saved") }, Modifier.weight(1f), enabled = colors.isNotEmpty(), icon = R.drawable.ic_t_save)
                if (pickPicture != null) AppButton("Other picture", pickPicture, Modifier.weight(1f), icon = R.drawable.ic_t_replace)
            }
        }
        val saved = remember(revision) { PaletteStore.recent(context) }
        if (saved.isNotEmpty()) {
            Label("Saved palettes", size = 12, color = Ui.Muted)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                saved.take(4).forEach { palette ->
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        palette.forEach { argb ->
                            Box(
                                Modifier.size(width = 44.dp, height = 34.dp).clip(RoundedCornerShape(8.dp)).background(Color(argb))
                                    .border(1.dp, Ui.Line, RoundedCornerShape(8.dp))
                                    .clickable(role = Role.Button, onClickLabel = ColorExtractor.hex(argb)) { onPick(argb) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** A palette picker which first asks for a picture and then reads it; for places with no picture of their own. */
@Composable
fun PaletteFromFile(onPick: (Int) -> Unit, selected: Int? = null) {
    val context = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var uri by remember { mutableStateOf<Uri?>(null) }
    val pick = com.mediastudio.app.studio.rememberPicker { uri = it }
    androidx.compose.runtime.LaunchedEffect(uri) {
        val chosen = uri ?: return@LaunchedEffect
        bitmap = loadPreview(context, chosen, 160_000)
    }
    PaletteExtractor(bitmap, onPick, { pick(listOf("image/*")) }, selected)
}
