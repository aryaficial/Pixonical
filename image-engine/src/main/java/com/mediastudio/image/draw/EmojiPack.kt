package com.mediastudio.image.draw

/**
 * Reads the bundled emoji drawings (Twemoji, CC BY 4.0; made by tools in the project from the
 * original vector art). Each sticker is a header line `@id|Name|CATEGORY,CATEGORY` followed by one
 * line per shape: `AARRGGBB N|E path`, with coordinates in tenths of a unit of the 200 x 200 box.
 * Outlines are only decoded when a sticker is first drawn.
 */
object EmojiPack {
    /** Width of the white die-cut edge around each drawing. */
    private const val BORDER = 13f

    fun parse(text: String): List<Sticker> {
        val out = ArrayList<Sticker>(320)
        var header: List<String>? = null
        var shapes = ArrayList<String>()
        fun finish() {
            val h = header ?: return
            val categories = h[2].split(',').mapNotNull { name -> StickerCategory.entries.find { it.name == name } }
            if (categories.isNotEmpty() && shapes.isNotEmpty()) {
                out += sticker(h[0], h[1], categories, shapes)
            }
        }
        for (line in text.lineSequence()) {
            if (line.startsWith("@")) {
                finish()
                header = line.substring(1).split('|').takeIf { it.size == 3 }
                shapes = ArrayList()
            } else if (line.isNotBlank()) shapes.add(line)
        }
        finish()
        return out
    }

    private fun sticker(id: String, name: String, categories: List<StickerCategory>, lines: List<String>): Sticker {
        val shapes by lazy { lines.map(::shape) }
        return Sticker(id, name, categories[0], categories.drop(1), "emoji", StickerSource.TWEMOJI) {
            val edge = Ink.Solid(-1)
            for ((_, path) in shapes) stroke(path, edge, BORDER)
            for ((ink, path) in shapes) fill(path, ink)
        }
    }

    /** One shape line as its colour and outline. */
    fun shape(line: String): Pair<Ink, VPath> {
        val parts = line.split(' ')
        val ink = Ink.Solid(parts[0].toLong(16).toInt())
        val path = VPath()
        path.evenOdd = parts[1] == "E"
        var i = 2
        fun next() = parts[i++].toInt() / 10f
        while (i < parts.size) {
            when (parts[i++]) {
                "M" -> path.moveTo(next(), next())
                "L" -> path.lineTo(next(), next())
                "C" -> path.cubicTo(next(), next(), next(), next(), next(), next())
                "Z" -> path.close()
                else -> throw IllegalArgumentException("Unknown path command")
            }
        }
        return ink to path
    }
}
