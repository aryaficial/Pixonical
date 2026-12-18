package com.mediastudio.image.draw

/** A selectable typeface. [file] is the asset name, or null for a font built into Android. */
data class FontEntry(
    val id: String,
    val label: String,
    val group: String,
    val file: String?,
    /** Asset used for bold, when the family ships one. */
    val boldFile: String? = null,
    /** The file has a weight axis, so bold is a variation setting. */
    val variable: Boolean = false,
    val italicFile: String? = null,
)

object FontCatalog {
    val fonts: List<FontEntry> = listOf(
        FontEntry("poppins", "Poppins", "Modern", "poppins.ttf", "poppins_bold.ttf"),
        FontEntry("montserrat", "Montserrat", "Modern", "montserrat.ttf", variable = true),
        FontEntry("dmsans", "DM Sans", "Modern", "dmsans.ttf", variable = true),
        FontEntry("fira", "Fira Sans", "Modern", "fira.ttf", "fira_black.ttf"),
        FontEntry("adventor", "Adventor", "Modern", "gyre_adventor.otf", "gyre_adventor_bold.otf"),
        FontEntry("system", "System", "Modern", null),
        FontEntry("thin", "Fira Thin", "Modern", "fira_thin.ttf"),
        FontEntry("anton", "Anton", "Bold", "anton.ttf"),
        FontEntry("archivo", "Archivo Black", "Bold", "archivo_black.ttf"),
        FontEntry("fira_black", "Fira Black", "Bold", "fira_black.ttf"),
        FontEntry("condensed", "Condensed", "Bold", null),
        FontEntry("bonum", "Bonum Retro", "Retro", "gyre_bonum_bold.otf"),
        FontEntry("pixel", "Studio Pixel", "Retro", "studio_pixel.ttf"),
        FontEntry("dot", "Studio Dot", "Retro", "studio_dot.ttf"),
        FontEntry("bubble", "Studio Bubble", "Retro", "studio_bubble.ttf"),
        FontEntry("racer", "Studio Racer", "Retro", "studio_racer.ttf"),
        FontEntry("cursor", "Typewriter", "Retro", "gyre_cursor.otf"),
        FontEntry("anonymous", "Terminal", "Retro", "anonymous.ttf", "anonymous_bold.ttf"),
        FontEntry("lora", "Lora", "Serif", "lora.ttf", variable = true, italicFile = "lora_italic.ttf"),
        FontEntry("bitter", "Bitter", "Serif", "bitter.ttf", variable = true),
        FontEntry("crimson", "Crimson", "Serif", "crimson.ttf", "crimson_bold.ttf"),
        FontEntry("cardo", "Cardo", "Serif", "cardo.ttf"),
        FontEntry("gelasio", "Gelasio", "Serif", "gelasio.ttf", variable = true),
        FontEntry("schola", "Schola", "Serif", "gyre_schola.otf"),
        FontEntry("chorus", "Chancery", "Script", "gyre_chorus.otf"),
        FontEntry("comic", "Comic", "Script", "comic.ttf", "comic_bold.ttf"),
        FontEntry("cursive", "Handwriting", "Script", null),
        FontEntry("casual", "Casual", "Script", null),
    )

    fun of(id: String) = fonts.firstOrNull { it.id == id } ?: fonts[0]
}
