package com.mediastudio.app.studio.color

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.mediastudio.core.ColorGradient

/** "#RRGGBB" for a colour, ignoring its alpha. */
fun hexOf(argb: Int): String = "#%06X".format(argb and 0xFFFFFF)

/** Reads "RGB", "RRGGBB" or either with a leading "#"; null if it is not a colour. The result is opaque. */
fun parseHex(text: String): Int? {
    val t = text.trim().removePrefix("#")
    val full = when (t.length) {
        3 -> t.map { "$it$it" }.joinToString("")
        6 -> t
        else -> return null
    }
    val v = full.toLongOrNull(16) ?: return null
    return (0xFF000000 or v).toInt()
}

/** Hue (0-360), saturation and value (0-1) of a colour. */
fun hsvOf(argb: Int): FloatArray = FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) }

fun fromHsv(h: Float, s: Float, v: Float): Int =
    android.graphics.Color.HSVToColor(floatArrayOf(((h % 360f) + 360f) % 360f, s.coerceIn(0f, 1f), v.coerceIn(0f, 1f)))

/**
 * The colours the person keeps between sessions: the ones used last, ones saved on purpose, and saved
 * gradients. [revision] changes whenever any of them does, so a screen that reads it redraws.
 */
object ColorLibrary {
    private const val RECENT_LIMIT = 18
    private const val SAVED_LIMIT = 60

    var revision by mutableIntStateOf(0)
        private set

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("colors", Context.MODE_PRIVATE)

    private fun read(context: Context, key: String): List<Int> =
        prefs(context).getString(key, null).orEmpty().split(',').mapNotNull { it.toLongOrNull(16)?.toInt() }

    private fun write(context: Context, key: String, list: List<Int>) {
        prefs(context).edit().putString(key, list.joinToString(",") { (it.toLong() and 0xFFFFFFFFL).toString(16) }).apply()
        revision++
    }

    fun recent(context: Context): List<Int> = read(context, "recent")

    /** Remembers a colour the person chose; the newest comes first and repeats move to the front. */
    fun remember(context: Context, color: Int) {
        val c = color or (0xFF shl 24)
        write(context, "recent", (listOf(c) + recent(context).filter { it != c }).take(RECENT_LIMIT))
    }

    fun saved(context: Context): List<Int> = read(context, "saved")

    fun save(context: Context, color: Int) {
        val c = color or (0xFF shl 24)
        if (c in saved(context)) return
        write(context, "saved", (listOf(c) + saved(context)).take(SAVED_LIMIT))
    }

    fun forget(context: Context, color: Int) = write(context, "saved", saved(context).filter { it != (color or (0xFF shl 24)) })

    fun gradients(context: Context): List<ColorGradient> =
        prefs(context).getString("gradients", null).orEmpty().split('\n').mapNotNull { ColorGradient.decode(it) }

    private fun writeGradients(context: Context, list: List<ColorGradient>) {
        prefs(context).edit().putString("gradients", list.joinToString("\n") { it.encode() }).apply()
        revision++
    }

    fun saveGradient(context: Context, gradient: ColorGradient) {
        if (gradient in gradients(context)) return
        writeGradients(context, (listOf(gradient) + gradients(context)).take(SAVED_LIMIT))
    }

    fun forgetGradient(context: Context, gradient: ColorGradient) = writeGradients(context, gradients(context).filter { it != gradient })
}

/**
 * The colours already used in whatever is open, for the "Document colours" row. An editor provides its own;
 * tools without a document leave it empty and the row is not shown.
 */
val LocalDocumentColors = staticCompositionLocalOf<() -> List<Int>> { { emptyList() } }

class PaletteSet(val name: String, val colors: List<Int>)

/** Preset colours in named palettes, plus a grid of every hue in several tones. */
object ColorPalettes {
    private fun p(name: String, vararg c: Long) = PaletteSet(name, c.map { it.toInt() })

    val BASICS = p(
        "Basics",
        0xFFFFFFFF, 0xFF000000, 0xFF8A8F9C, 0xFFFF3B5C, 0xFFFF7A3D, 0xFFFFC83D, 0xFFFFF27A, 0xFF7BE05A,
        0xFF1FC8A9, 0xFF45D5FF, 0xFF2F7BFF, 0xFF5B3DF5, 0xFFA855F7, 0xFFFF6AD5, 0xFFFFB3C7, 0xFF7A4A2B,
    )

    val ALL: List<PaletteSet> = listOf(
        BASICS,
        p("Greys", 0xFFFFFFFF, 0xFFF2F2F2, 0xFFE0E0E0, 0xFFC7C7C7, 0xFFADADAD, 0xFF8A8A8A, 0xFF6B6B6B, 0xFF4D4D4D, 0xFF333333, 0xFF1F1F1F, 0xFF0D0D0D, 0xFF000000),
        p("Pastel", 0xFFFFD6E0, 0xFFFFE5D0, 0xFFFFF4C2, 0xFFE2F5C8, 0xFFC9F2E4, 0xFFC8EBFF, 0xFFD4D9FF, 0xFFE6D4FF, 0xFFFAD1F0, 0xFFF1E4D6, 0xFFDCE6E0, 0xFFEDEDF5),
        p("Vivid", 0xFFFF1744, 0xFFFF6D00, 0xFFFFD600, 0xFF76FF03, 0xFF00E676, 0xFF00E5FF, 0xFF2979FF, 0xFF651FFF, 0xFFD500F9, 0xFFFF4081, 0xFFC6FF00, 0xFF1DE9B6),
        p("Warm", 0xFF7F1D1D, 0xFFB91C1C, 0xFFEF4444, 0xFFF97316, 0xFFFB923C, 0xFFF59E0B, 0xFFFBBF24, 0xFFFDE68A, 0xFFFECACA, 0xFFFDBA74, 0xFFD97706, 0xFF92400E),
        p("Cool", 0xFF0C4A6E, 0xFF0369A1, 0xFF0EA5E9, 0xFF38BDF8, 0xFF7DD3FC, 0xFF14B8A6, 0xFF5EEAD4, 0xFF4F46E5, 0xFF818CF8, 0xFFA5B4FC, 0xFF1E3A8A, 0xFF312E81),
        p("Nature", 0xFF14532D, 0xFF166534, 0xFF16A34A, 0xFF4ADE80, 0xFF86EFAC, 0xFF65A30D, 0xFFA3E635, 0xFF78350F, 0xFFA16207, 0xFFCA8A04, 0xFF0F766E, 0xFF99F6E4),
        p("Earth", 0xFF3E2723, 0xFF5D4037, 0xFF795548, 0xFF8D6E63, 0xFFA1887F, 0xFFBCAAA4, 0xFFD7CCC8, 0xFFE8DCCB, 0xFFC2A878, 0xFF8B7355, 0xFF6B705C, 0xFFA5A58D),
        p("Neon", 0xFFFF00E5, 0xFFFF0080, 0xFFFF3131, 0xFFFF9100, 0xFFFFEA00, 0xFFB6FF00, 0xFF39FF14, 0xFF00FFC8, 0xFF00F0FF, 0xFF0080FF, 0xFF7B2FFF, 0xFFBC13FE),
        p("Retro", 0xFFE63946, 0xFFF1FAEE, 0xFFA8DADC, 0xFF457B9D, 0xFF1D3557, 0xFFFFB703, 0xFFFB8500, 0xFF8ECAE6, 0xFF219EBC, 0xFF023047, 0xFFD62828, 0xFFF77F00),
        p("Sunset", 0xFF2D1B4E, 0xFF5B2A86, 0xFF9B2F8F, 0xFFD6336C, 0xFFFF5E5B, 0xFFFF8A4C, 0xFFFFB347, 0xFFFFD27F, 0xFFFFE8B0, 0xFFC44569, 0xFF8E2D6B, 0xFF3B1F5C),
        p("Ocean", 0xFF03045E, 0xFF023E8A, 0xFF0077B6, 0xFF0096C7, 0xFF00B4D8, 0xFF48CAE4, 0xFF90E0EF, 0xFFADE8F4, 0xFFCAF0F8, 0xFF1B4965, 0xFF5FA8D3, 0xFFBEE9E8),
        p("Skin tones", 0xFFFFE0CC, 0xFFF8D2B8, 0xFFF1C27D, 0xFFE0AC69, 0xFFC68642, 0xFFB5744A, 0xFF8D5524, 0xFF6F4426, 0xFF5A3825, 0xFF3F2518, 0xFFFFCBA4, 0xFFD9A07A),
    )

    /** Every hue in six tones, from tints through to shades, as rows of twelve. */
    val GRID: List<List<Int>> = listOf(
        0.25f to 1f, 0.45f to 1f, 0.7f to 1f, 1f to 1f, 1f to 0.75f, 1f to 0.5f,
    ).map { (s, v) -> (0 until 12).map { fromHsv(it * 30f, s, v) } }
}
