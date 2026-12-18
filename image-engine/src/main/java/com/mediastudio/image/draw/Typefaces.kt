package com.mediastudio.image.draw

import android.content.Context
import android.graphics.Typeface

/** Loads and caches the bundled fonts. Safe to call from several threads. */
class Typefaces(private val context: Context) {
    private val cache = HashMap<String, Typeface>()

    @Synchronized
    fun get(id: String, bold: Boolean = false, italic: Boolean = false): Typeface {
        val key = "$id|$bold|$italic"
        cache[key]?.let { return it }
        val entry = FontCatalog.of(id)
        val style = (if (bold) Typeface.BOLD else 0) or (if (italic) Typeface.ITALIC else 0)
        val file = entry.file
        val result = if (file == null) {
            val family = when (entry.id) {
                "condensed" -> "sans-serif-condensed"
                "cursive" -> "cursive"
                "casual" -> "casual"
                else -> "sans-serif"
            }
            Typeface.create(family, style)
        } else {
            val italicFile = if (italic) entry.italicFile else null
            val boldFile = if (bold && italicFile == null) entry.boldFile else null
            val path = "fonts/" + (italicFile ?: boldFile ?: file)
            val loaded = try {
                if (entry.variable) {
                    Typeface.Builder(context.assets, path)
                        .setFontVariationSettings("'wght' ${if (bold) 750 else 450}").build()
                } else Typeface.createFromAsset(context.assets, path)
            } catch (_: RuntimeException) {
                Typeface.DEFAULT
            }
            // Android synthesises whatever the files do not provide.
            var fake = 0
            if (bold && boldFile == null && !entry.variable) fake = fake or Typeface.BOLD
            if (italic && italicFile == null) fake = fake or Typeface.ITALIC
            if (fake != 0) Typeface.create(loaded, fake) else loaded
        }
        cache[key] = result
        return result
    }
}
