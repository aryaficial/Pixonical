package com.mediastudio.image.draw

enum class StickerCategory(val label: String) {
    CAT_MEMES("Cat memes"), DOG_MEMES("Dog memes"), ANIMALS("Animal reactions"), INTERNET("Internet reactions"),
    SOCIAL("Social reactions"), FUNNY("Funny"), CUTE("Cute"), EMOJI("Emoji style"), HEARTS("Hearts"),
    STARS("Stars"), BUTTERFLIES("Butterflies"), Y2K("Y2K"), RETRO("Retro"), CHROME("Chrome"),
    TYPOGRAPHY("Typography"), ARROWS("Arrows"), FRAMES("Frames"), DOODLES("Doodles"), DECORATIVE("Decorative"),
    SEASONAL("Seasonal"), FOOD("Food"), OBJECTS("Objects"), COLLAGE("Collage"), SCRAPBOOK("Scrapbook"),
}

/** Where a sticker's artwork comes from, which decides the credit it needs. */
enum class StickerSource(val label: String) {
    ORIGINAL("Drawn for Pixonical"), TWEMOJI("Twemoji, CC BY 4.0"),
}

/** A vector sticker drawn in a 200 x 200 box. */
class Sticker(
    val id: String,
    val name: String,
    val category: StickerCategory,
    /** Other categories that also list this sticker. */
    val also: List<StickerCategory> = emptyList(),
    /** Extra words that find it in a search. */
    val tags: String = "",
    val source: StickerSource = StickerSource.ORIGINAL,
    /** Whether the shading finish applies. Stickers made from photos switch it off. */
    val finish: Boolean = true,
    val draw: Painter.() -> Unit,
) {
    val categories: List<StickerCategory> get() = (listOf(category) + also).distinct()

    fun with(extra: List<StickerCategory>) =
        Sticker(id, name, category, also + extra, tags, source, finish, draw)
}

internal const val INK = 0xFF24123F
internal const val WHITE = 0xFFFFFFFF
internal const val PINK = 0xFFFF5FB2
internal const val HOT = 0xFFFF2E88
internal const val BLUSH = 0xFFFFC2E2
internal const val CYAN = 0xFF36D6E7
internal const val BLUE = 0xFF4C7DFF
internal const val SKY = 0xFFBDEBFF
internal const val LIME = 0xFFB6F23C
internal const val GREEN = 0xFF2FBF71
internal const val YELLOW = 0xFFFFDE3B
internal const val ORANGE = 0xFFFF8A2A
internal const val RED = 0xFFF0384B
internal const val PURPLE = 0xFF9B5CFF
internal const val LILAC = 0xFFD9C2FF
internal const val SILVER = 0xFFC9D2E3
internal const val GREY = 0xFF7C849B

/** A die-cut shape: white border, dark outline, then the fill. */
internal fun Painter.cut(ink: Ink, border: Boolean = true, build: VPath.() -> Unit) {
    val path = VPath().apply(build)
    if (border) stroke(path, Ink.Solid(WHITE.toInt()), 17f)
    stroke(path, Ink.Solid(INK.toInt()), 8f)
    fill(path, ink)
}

internal fun Painter.cut(color: Long, border: Boolean = true, build: VPath.() -> Unit) =
    cut(Ink.Solid(color.toInt()), border, build)

/** An inner part with a thin outline. */
internal fun Painter.part(color: Long, build: VPath.() -> Unit) {
    val path = VPath().apply(build)
    fill(path, Ink.Solid(color.toInt()))
    stroke(path, Ink.Solid(INK.toInt()), 3.5f)
}

internal fun Painter.shine(x: Float, y: Float, r: Float) = fill(0xFFFFFFFF) { sparkle(x, y, r) }

internal fun Painter.word(text: String, x: Float, y: Float, size: Float, color: Long, font: String = "archivo") =
    text(
        text, x, y, size, Ink.Solid(color.toInt()), font, TextAlignment.CENTER, Ink.Solid(INK.toInt()),
        size * if (font == "pixel" || font == "racer") 0.09f else 0.16f,
    )

internal fun Painter.label(text: String, x: Float, y: Float, size: Float, color: Long = INK, font: String = "pixel") =
    text(text, x, y, size, Ink.Solid(color.toInt()), font)

internal fun Painter.face(cx: Float, cy: Float, s: Float, wink: Boolean = false) {
    fill(INK) { oval(cx - s * 0.45f, cy - s * 0.2f, s * 0.12f, s * 0.2f) }
    if (wink) line(INK, s * 0.12f) { moveTo(cx + s * 0.28f, cy - s * 0.2f); quadTo(cx + s * 0.46f, cy - s * 0.38f, cx + s * 0.64f, cy - s * 0.2f) }
    else fill(INK) { oval(cx + s * 0.45f, cy - s * 0.2f, s * 0.12f, s * 0.2f) }
    line(INK, s * 0.12f) { moveTo(cx - s * 0.5f, cy + s * 0.22f); quadTo(cx, cy + s * 0.78f, cx + s * 0.5f, cy + s * 0.22f) }
    fill(0x88FF5F8F) { oval(cx - s * 0.75f, cy + s * 0.15f, s * 0.17f, s * 0.11f) }
    fill(0x88FF5F8F) { oval(cx + s * 0.75f, cy + s * 0.15f, s * 0.17f, s * 0.11f) }
}

internal fun Painter.bubble(text: String, fill: Long, color: Long, size: Float = 52f, font: String = "archivo") {
    cut(fill) {
        moveTo(55f, 45f); lineTo(145f, 45f); cubicTo(180f, 45f, 188f, 70f, 188f, 95f)
        cubicTo(188f, 125f, 175f, 142f, 145f, 142f); lineTo(95f, 142f); lineTo(52f, 175f); lineTo(62f, 141f)
        cubicTo(28f, 139f, 12f, 122f, 12f, 95f); cubicTo(12f, 62f, 28f, 45f, 55f, 45f); close()
    }
    word(text, 100f, 95f + size * 0.36f, size, color, font)
}

internal fun Painter.burst(text: String, fill: Long, color: Long, points: Int, size: Float) {
    cut(fill) { star(100f, 100f, 88f, 66f, points) }
    word(text, 100f, 100f + size * 0.36f, size, color)
}

internal fun Painter.tag(top: String, bottom: String, ink: Ink, color: Long, font: String) {
    cut(ink) { roundRect(16f, 52f, 168f, 96f, 24f) }
    word(top, 100f, 99f, if (top.length > 5) 33f else 42f, color, font)
    word(bottom, 100f, 134f, if (bottom.length > 8) 22f else 27f, YELLOW, font)
    shine(34f, 64f, 11f)
    shine(170f, 138f, 8f)
}

private fun y(id: String, name: String, draw: Painter.() -> Unit) = Sticker(id, name, StickerCategory.Y2K, draw = draw)
private fun t(id: String, name: String, draw: Painter.() -> Unit) = Sticker(id, name, StickerCategory.RETRO, draw = draw)
private fun w(id: String, name: String, draw: Painter.() -> Unit) = Sticker(id, name, StickerCategory.TYPOGRAPHY, draw = draw)
private fun l(id: String, name: String, draw: Painter.() -> Unit) = Sticker(id, name, StickerCategory.HEARTS, draw = draw)
private fun n(id: String, name: String, draw: Painter.() -> Unit) = Sticker(id, name, StickerCategory.CUTE, draw = draw)
private fun d(id: String, name: String, draw: Painter.() -> Unit) = Sticker(id, name, StickerCategory.DECORATIVE, draw = draw)

private val y2k = listOf(
    y("sparkle", "Sparkle") {
        cut(gradient(40f, 20f, 160f, 180f, WHITE, SKY, LILAC)) { sparkle(100f, 100f, 86f, 0.22f) }
        shine(80f, 82f, 14f)
    },
    y("sparkle_trio", "Sparkle trio") {
        cut(PINK) { sparkle(78f, 112f, 66f, 0.2f) }
        cut(CYAN) { sparkle(148f, 58f, 40f, 0.2f) }
        cut(YELLOW) { sparkle(150f, 150f, 28f, 0.2f) }
    },
    y("chrome_star", "Chrome star") {
        cut(gradient(100f, 15f, 100f, 185f, WHITE, SILVER, 0xFF6E7FA8, SKY, WHITE)) { star(100f, 106f, 90f, 40f, 5) }
        shine(80f, 70f, 20f); shine(138f, 128f, 10f)
    },
    y("puffy_star", "Puffy star") {
        cut(gradient(60f, 30f, 150f, 170f, 0xFFFFF27A, ORANGE)) { star(100f, 106f, 88f, 50f, 5) }
        face(100f, 112f, 30f)
    },
    y("butterfly", "Butterfly") {
        val wing = gradient(10f, 30f, 190f, 170f, CYAN, LILAC, PINK)
        cut(wing) { moveTo(96f, 100f); cubicTo(70f, 20f, 10f, 20f, 18f, 70f); cubicTo(22f, 105f, 55f, 108f, 90f, 108f); cubicTo(40f, 112f, 30f, 150f, 55f, 168f); cubicTo(80f, 182f, 95f, 145f, 98f, 120f); close() }
        cut(wing) { moveTo(104f, 100f); cubicTo(130f, 20f, 190f, 20f, 182f, 70f); cubicTo(178f, 105f, 145f, 108f, 110f, 108f); cubicTo(160f, 112f, 170f, 150f, 145f, 168f); cubicTo(120f, 182f, 105f, 145f, 102f, 120f); close() }
        listOf(48f to 62f, 152f to 62f, 62f to 147f, 138f to 147f).forEach { (x, yy) -> part(WHITE) { circle(x, yy, 11f) } }
        part(INK) { roundRect(93f, 70f, 14f, 85f, 7f) }
        line(INK, 4f) { moveTo(97f, 74f); quadTo(85f, 45f, 70f, 40f) }
        line(INK, 4f) { moveTo(103f, 74f); quadTo(115f, 45f, 130f, 40f) }
    },
    y("cd", "Compact disc") {
        cut(gradient(30f, 30f, 170f, 170f, SKY, LILAC, BLUSH, 0xFFE8FFB0, SKY)) { circle(100f, 100f, 84f) }
        part(0x66FFFFFF) { moveTo(100f, 100f); lineTo(40f, 42f); quadTo(70f, 16f, 112f, 17f); close() }
        part(SILVER) { circle(100f, 100f, 28f) }
        part(INK) { circle(100f, 100f, 11f) }
    },
    y("smiley", "Smiley") {
        cut(gradient(60f, 30f, 140f, 180f, 0xFFFFF59A, YELLOW)) { circle(100f, 100f, 82f) }
        face(100f, 102f, 54f)
        shine(65f, 55f, 13f)
    },
    y("wink", "Winky") {
        cut(gradient(60f, 30f, 140f, 180f, BLUSH, PINK)) { circle(100f, 100f, 82f) }
        face(100f, 102f, 54f, wink = true)
    },
    y("cherries", "Cherries") {
        line(WHITE, 17f) { moveTo(62f, 125f); quadTo(80f, 60f, 128f, 30f); quadTo(130f, 80f, 142f, 118f) }
        line(0xFF197A45, 8f) { moveTo(62f, 125f); quadTo(80f, 60f, 128f, 30f); quadTo(130f, 80f, 142f, 118f) }
        cut(GREEN) { moveTo(128f, 30f); quadTo(165f, 12f, 184f, 42f); quadTo(150f, 62f, 128f, 30f); close() }
        cut(glow(48f, 128f, 50f, 0xFFFF8098, RED)) { circle(62f, 142f, 37f) }
        cut(glow(130f, 120f, 50f, 0xFFFF8098, RED)) { circle(143f, 133f, 37f) }
        shine(48f, 128f, 10f); shine(128f, 118f, 10f)
    },
    y("lips", "Kiss") {
        cut(gradient(100f, 55f, 100f, 150f, HOT, 0xFFB8004F)) { moveTo(14f, 96f); cubicTo(45f, 88f, 60f, 45f, 100f, 70f); cubicTo(140f, 45f, 155f, 88f, 186f, 96f); cubicTo(160f, 145f, 130f, 160f, 100f, 160f); cubicTo(70f, 160f, 40f, 145f, 14f, 96f); close() }
        line(INK, 5f) { moveTo(18f, 97f); cubicTo(55f, 110f, 75f, 93f, 100f, 102f); cubicTo(125f, 93f, 145f, 110f, 182f, 97f) }
        shine(135f, 128f, 13f)
    },
    y("flame", "Flame") {
        cut(gradient(100f, 10f, 100f, 185f, HOT, ORANGE, YELLOW)) { moveTo(100f, 186f); cubicTo(40f, 182f, 22f, 130f, 48f, 88f); cubicTo(52f, 108f, 62f, 115f, 70f, 115f); cubicTo(55f, 70f, 85f, 35f, 122f, 12f); cubicTo(108f, 55f, 150f, 70f, 145f, 105f); cubicTo(156f, 100f, 162f, 88f, 160f, 76f); cubicTo(190f, 125f, 165f, 184f, 100f, 186f); close() }
        fill(0xFFFFF6A8) { moveTo(100f, 175f); cubicTo(65f, 170f, 65f, 135f, 98f, 105f); cubicTo(96f, 130f, 125f, 132f, 125f, 150f); cubicTo(125f, 165f, 115f, 174f, 100f, 175f); close() }
    },
    y("flip_phone", "Flip phone") {
        cut(gradient(60f, 10f, 140f, 190f, BLUSH, PINK, HOT)) { roundRect(58f, 12f, 84f, 88f, 22f) }
        cut(gradient(60f, 100f, 140f, 190f, PINK, HOT)) { roundRect(58f, 104f, 84f, 84f, 20f) }
        part(CYAN) { roundRect(70f, 26f, 60f, 58f, 8f) }
        fill(WHITE) { heart(100f, 55f, 17f) }
        for (r in 0..2) for (c in 0..2) part(WHITE) { roundRect(72f + c * 21f, 124f + r * 18f, 15f, 11f, 5f) }
        part(YELLOW) { circle(100f, 112f, 5f) }
        shine(135f, 24f, 14f)
    },
    y("yin_yang", "Balance") {
        cut(WHITE) { circle(100f, 100f, 80f) }
        fill(INK) { moveTo(100f, 20f); cubicTo(144f, 20f, 180f, 56f, 180f, 100f); cubicTo(180f, 144f, 144f, 180f, 100f, 180f); cubicTo(78f, 180f, 60f, 162f, 60f, 140f); cubicTo(60f, 118f, 78f, 100f, 100f, 100f); cubicTo(122f, 100f, 140f, 82f, 140f, 60f); cubicTo(140f, 38f, 122f, 20f, 100f, 20f); close() }
        fill(INK) { circle(100f, 60f, 12f) }
        fill(WHITE) { circle(100f, 140f, 12f) }
    },
    y("peace", "Peace") {
        cut(gradient(30f, 30f, 170f, 170f, LIME, CYAN, PURPLE)) { circle(100f, 100f, 82f) }
        line(WHITE, 15f) { circle(100f, 100f, 52f) }
        line(WHITE, 15f) { moveTo(100f, 48f); lineTo(100f, 152f); moveTo(100f, 100f); lineTo(63f, 137f); moveTo(100f, 100f); lineTo(137f, 137f) }
    },
    y("disco", "Disco ball") {
        line(INK, 6f) { moveTo(100f, 4f); lineTo(100f, 35f) }
        cut(glow(75f, 80f, 100f, WHITE, SILVER, GREY)) { circle(100f, 108f, 74f) }
        group {
            clip(VPath().circle(100f, 108f, 70f))
            for (k in 1..6) line(0x9924123F, 2f) { moveTo(26f, 34f + k * 21f); lineTo(174f, 34f + k * 21f) }
            for (k in -3..3) line(0x9924123F, 2f) { moveTo(100f + k * 12f, 34f); quadTo(100f + k * 38f, 108f, 100f + k * 12f, 182f) }
            listOf(Triple(66f, 80f, PINK), Triple(128f, 124f, CYAN), Triple(92f, 148f, YELLOW), Triple(140f, 72f, LILAC)).forEach { (x, yy, c) -> fill(c) { rect(x, yy, 15f, 17f) } }
        }
        shine(62f, 62f, 24f); shine(160f, 160f, 14f)
    },
    y("angel_wings", "Wings") {
        val feather = gradient(100f, 40f, 100f, 170f, WHITE, SKY)
        for (side in listOf(-1f, 1f)) group {
            translate(100f, 0f); scale(side, 1f)
            cut(feather) { moveTo(6f, 100f); cubicTo(20f, 45f, 60f, 30f, 94f, 38f); cubicTo(88f, 55f, 80f, 60f, 70f, 64f); cubicTo(84f, 68f, 88f, 76f, 90f, 82f); cubicTo(76f, 90f, 66f, 90f, 56f, 90f); cubicTo(68f, 98f, 70f, 106f, 70f, 112f); cubicTo(52f, 122f, 30f, 120f, 6f, 100f); close() }
        }
        cut(PINK) { heart(100f, 108f, 24f) }
    },
)

private val tech = listOf(
    t("floppy", "Floppy disk") {
        cut(gradient(30f, 20f, 170f, 180f, BLUE, PURPLE)) { polygon(28f, 24f, 154f, 24f, 176f, 46f, 176f, 176f, 28f, 176f) }
        part(SILVER) { rect(62f, 24f, 82f, 50f) }
        part(INK) { rect(112f, 32f, 18f, 34f) }
        part(WHITE) { roundRect(48f, 96f, 108f, 80f, 6f) }
        for (k in 0..2) line(PINK, 4f) { moveTo(58f, 118f + k * 18f); lineTo(146f, 118f + k * 18f) }
        label("SAVE ME", 102f, 115f, 20f)
    },
    t("cassette", "Cassette") {
        cut(gradient(10f, 45f, 190f, 155f, ORANGE, HOT)) { roundRect(12f, 46f, 176f, 112f, 14f) }
        part(0xFFFFF4D6) { roundRect(28f, 58f, 144f, 66f, 8f) }
        label("MIX TAPE", 100f, 80f, 22f)
        part(INK) { roundRect(52f, 88f, 96f, 28f, 14f) }
        for (x in listOf(68f, 132f)) { part(WHITE) { circle(x, 102f, 11f) }; fill(INK) { star(x, 102f, 9f, 4f, 6) } }
        part(PURPLE) { polygon(54f, 158f, 66f, 134f, 134f, 134f, 146f, 158f) }
    },
    t("boombox", "Boombox") {
        line(WHITE, 19f) { moveTo(52f, 62f); lineTo(52f, 34f); lineTo(148f, 34f); lineTo(148f, 62f) }
        line(INK, 10f) { moveTo(52f, 62f); lineTo(52f, 34f); lineTo(148f, 34f); lineTo(148f, 62f) }
        cut(SILVER) { roundRect(10f, 60f, 180f, 108f, 12f) }
        for (x in listOf(50f, 150f)) { part(INK) { circle(x, 122f, 33f) }; part(CYAN) { circle(x, 122f, 18f) }; part(INK) { circle(x, 122f, 6f) } }
        part(PINK) { rect(80f, 72f, 40f, 16f) }
        part(WHITE) { rect(84f, 98f, 32f, 44f) }
        for (k in 0..3) part(if (k == 0) RED else GREY) { rect(82f + k * 10f, 148f, 7f, 12f) }
    },
    t("crt", "CRT monitor") {
        cut(0xFFE9DFC8) { roundRect(20f, 20f, 160f, 128f, 16f) }
        part(0xFF0E2E2A) { roundRect(36f, 34f, 128f, 92f, 12f) }
        text("> hello_", 46f, 66f, 22f, Ink.Solid(LIME.toInt()), "pixel", TextAlignment.LEFT)
        text("> :)", 46f, 96f, 22f, Ink.Solid(LIME.toInt()), "pixel", TextAlignment.LEFT)
        part(GREEN) { circle(154f, 137f, 4f) }
        cut(0xFFD5C9AC) { polygon(70f, 152f, 130f, 152f, 146f, 180f, 54f, 180f) }
    },
    t("controller", "Game pad") {
        cut(gradient(20f, 60f, 180f, 160f, PURPLE, BLUE)) { moveTo(60f, 55f); lineTo(140f, 55f); cubicTo(180f, 55f, 196f, 120f, 188f, 150f); cubicTo(178f, 175f, 155f, 165f, 135f, 132f); lineTo(65f, 132f); cubicTo(45f, 165f, 22f, 175f, 12f, 150f); cubicTo(4f, 120f, 20f, 55f, 60f, 55f); close() }
        part(INK) { rect(46f, 76f, 14f, 40f) }; part(INK) { rect(33f, 89f, 40f, 14f) }; fill(INK) { rect(47f, 90f, 12f, 12f) }
        part(YELLOW) { circle(146f, 80f, 9f) }; part(RED) { circle(164f, 96f, 9f) }; part(LIME) { circle(128f, 96f, 9f) }; part(CYAN) { circle(146f, 112f, 9f) }
        part(WHITE) { roundRect(84f, 78f, 32f, 9f, 4f) }
    },
    t("handheld", "Handheld") {
        cut(gradient(10f, 55f, 190f, 145f, LIME, GREEN)) { roundRect(10f, 56f, 180f, 90f, 42f) }
        part(INK) { roundRect(62f, 68f, 76f, 66f, 8f) }
        part(0xFF3E4A78) { rect(70f, 75f, 60f, 52f) }
        fill(YELLOW) { star(100f, 101f, 18f, 8f, 5) }
        part(INK) { circle(37f, 101f, 15f) }; part(SILVER) { circle(37f, 101f, 7f) }
        part(HOT) { circle(164f, 88f, 9f) }; part(CYAN) { circle(164f, 115f, 9f) }
        shine(172f, 52f, 17f)
    },
    t("pager", "Pager") {
        cut(gradient(20f, 50f, 180f, 150f, CYAN, BLUE)) { roundRect(16f, 50f, 168f, 100f, 22f) }
        part(0xFFC6E28A) { roundRect(36f, 66f, 128f, 42f, 6f) }
        label("143  <3", 100f, 96f, 26f)
        for (k in 0..2) part(if (k == 1) PINK else WHITE) { circle(60f + k * 40f, 128f, 10f) }
    },
    t("cursor", "Cursor") {
        cut(WHITE) { polygon(55f, 18f, 55f, 152f, 88f, 122f, 112f, 178f, 140f, 166f, 115f, 112f, 160f, 110f) }
        shine(150f, 50f, 22f); shine(172f, 82f, 12f)
    },
    t("window", "Pop-up window") {
        cut(SILVER) { rect(14f, 40f, 172f, 120f) }
        part(0xFF2438B8) { rect(22f, 48f, 156f, 24f) }
        text("love.exe", 28f, 66f, 17f, Ink.Solid(WHITE.toInt()), "pixel", TextAlignment.LEFT)
        part(SILVER) { rect(156f, 51f, 18f, 18f) }
        line(INK, 3f) { moveTo(160f, 55f); lineTo(170f, 65f); moveTo(170f, 55f); lineTo(160f, 65f) }
        fill(HOT) { heart(52f, 102f, 18f) }
        text("u r cute", 122f, 108f, 19f, Ink.Solid(INK.toInt()), "pixel")
        part(0xFFE3E8F2) { rect(66f, 126f, 68f, 24f) }
        label("OK", 100f, 145f, 20f)
    },
    t("loading", "Loading bar") {
        cut(WHITE) { roundRect(10f, 62f, 180f, 76f, 12f) }
        label("LOADING...", 100f, 92f, 24f)
        part(0xFFE3E8F2) { rect(26f, 104f, 148f, 20f) }
        for (k in 0..6) fill(if (k % 2 == 0) PINK else PURPLE) { rect(29f + k * 16f, 107f, 13f, 14f) }
    },
    t("battery", "Battery") {
        cut(WHITE) { roundRect(22f, 60f, 140f, 80f, 12f) }
        cut(INK) { roundRect(166f, 84f, 16f, 32f, 4f) }
        for (k in 0..2) part(LIME) { rect(36f + k * 40f, 74f, 32f, 52f) }
        fill(YELLOW) { polygon(104f, 52f, 72f, 106f, 96f, 106f, 86f, 150f, 128f, 90f, 102f, 90f) }
        line(INK, 4f) { polygon(104f, 52f, 72f, 106f, 96f, 106f, 86f, 150f, 128f, 90f, 102f, 90f) }
    },
    t("camera", "Digicam") {
        cut(gradient(15f, 45f, 185f, 160f, WHITE, SILVER, GREY)) { roundRect(14f, 52f, 172f, 108f, 18f) }
        part(PINK) { rect(36f, 38f, 44f, 14f) }
        part(INK) { circle(116f, 108f, 42f) }
        part(0xFF2C3560) { circle(116f, 108f, 30f) }
        fill(CYAN) { circle(106f, 98f, 9f) }
        part(YELLOW) { roundRect(28f, 66f, 34f, 22f, 5f) }
        shine(172f, 40f, 24f)
    },
    t("headphones", "Headphones") {
        line(WHITE, 30f) { moveTo(40f, 130f); cubicTo(25f, 10f, 175f, 10f, 160f, 130f) }
        line(INK, 21f) { moveTo(40f, 130f); cubicTo(25f, 10f, 175f, 10f, 160f, 130f) }
        line(LILAC, 12f) { moveTo(40f, 130f); cubicTo(25f, 10f, 175f, 10f, 160f, 130f) }
        cut(PINK) { roundRect(18f, 102f, 46f, 76f, 20f) }
        cut(PINK) { roundRect(136f, 102f, 46f, 76f, 20f) }
        shine(32f, 118f, 10f)
    },
)

private val words = listOf(
    w("omg", "OMG") { bubble("OMG!", HOT, WHITE, 54f) },
    w("xoxo", "XOXO") { bubble("XOXO", LILAC, HOT, 48f, "bubble") },
    w("lol", "LOL") { bubble("LOL", YELLOW, WHITE, 62f) },
    w("bff", "BFF") { burst("BFF", PINK, WHITE, 14, 48f) },
    w("wow", "WOW") { burst("WOW", CYAN, YELLOW, 10, 46f) },
    w("cool", "COOL") { burst("COOL", PURPLE, LIME, 18, 40f) },
    w("yay", "YAY") { burst("YAY!", ORANGE, WHITE, 12, 42f) },
    w("noway", "NO WAY") { tag("NO WAY", "for real", gradient(16f, 50f, 184f, 150f, BLUE, PURPLE), WHITE, "archivo") },
    w("lovesu", "LUV U") { tag("LUV U", "so much", gradient(16f, 50f, 184f, 150f, PINK, RED), WHITE, "bubble") },
    w("y2000", "Y2K") { tag("Y2K", "forever", gradient(16f, 50f, 184f, 150f, SILVER, 0xFF5A6CA8), CYAN, "racer") },
    w("sogood", "SO CUTE") { tag("SO CUTE", "omg", gradient(16f, 50f, 184f, 150f, CYAN, BLUE), WHITE, "pixel") },
    w("vibes", "GOOD VIBES") { tag("GOOD", "VIBES ONLY", gradient(16f, 50f, 184f, 150f, ORANGE, PINK), WHITE, "bonum") },
    w("hello", "Name badge") {
        cut(WHITE) { roundRect(16f, 42f, 168f, 120f, 14f) }
        fill(RED) { rect(20f, 46f, 160f, 40f) }
        text("HELLO", 100f, 74f, 28f, Ink.Solid(WHITE.toInt()), "archivo")
        text("it's me", 100f, 132f, 34f, Ink.Solid(INK.toInt()), "chorus")
    },
    w("rec", "REC") {
        cut(INK) { roundRect(30f, 70f, 140f, 60f, 30f) }
        fill(RED) { circle(66f, 100f, 15f) }
        text("REC", 122f, 113f, 36f, Ink.Solid(WHITE.toInt()), "pixel")
    },
    w("new", "NEW") { burst("NEW", LIME, HOT, 22, 46f) },
)

private val love = listOf(
    l("heart", "Heart") { cut(glow(70f, 65f, 130f, 0xFFFF9AC0, RED)) { heart(100f, 102f, 84f) }; shine(60f, 65f, 17f) },
    l("heart_chrome", "Chrome heart") {
        cut(gradient(40f, 25f, 160f, 180f, WHITE, SILVER, 0xFF76639E, BLUSH, WHITE)) { heart(100f, 102f, 84f) }
        shine(66f, 68f, 20f); shine(145f, 105f, 10f)
    },
    l("heart_pixel", "Pixel heart") {
        val rows = listOf("0110110", "1111111", "1111111", "0111110", "0011100", "0001000")
        val block = VPath()
        rows.forEachIndexed { r, s -> s.forEachIndexed { c, v -> if (v == '1') block.rect(23f + c * 22f, 36f + r * 22f, 22f, 22f) } }
        stroke(block, Ink.Solid(WHITE.toInt()), 18f)
        stroke(block, Ink.Solid(INK.toInt()), 9f)
        fill(block, Ink.Solid(RED.toInt()))
        fill(WHITE) { rect(48f, 60f, 18f, 18f) }
    },
    l("heart_trio", "Hearts") { cut(PINK) { heart(75f, 118f, 58f) }; cut(RED) { heart(140f, 68f, 40f) }; cut(LILAC) { heart(150f, 150f, 28f) } },
    l("heart_arrow", "Struck heart") {
        line(WHITE, 19f) { moveTo(14f, 150f); lineTo(186f, 50f) }
        line(INK, 9f) { moveTo(14f, 150f); lineTo(186f, 50f) }
        cut(HOT) { heart(100f, 105f, 66f) }
        cut(YELLOW) { polygon(190f, 46f, 154f, 48f, 172f, 78f) }
        cut(CYAN) { polygon(10f, 152f, 30f, 120f, 50f, 128f, 36f, 150f, 48f, 168f, 24f, 176f) }
    },
    l("heart_lock", "Heart lock") {
        line(WHITE, 30f) { moveTo(65f, 90f); cubicTo(60f, 5f, 140f, 5f, 135f, 90f) }
        line(INK, 21f) { moveTo(65f, 90f); cubicTo(60f, 5f, 140f, 5f, 135f, 90f) }
        line(SILVER, 12f) { moveTo(65f, 90f); cubicTo(60f, 5f, 140f, 5f, 135f, 90f) }
        cut(gradient(40f, 60f, 160f, 180f, 0xFFFFF0A0, ORANGE)) { heart(100f, 126f, 64f) }
        fill(INK) { circle(100f, 110f, 12f); polygon(94f, 112f, 106f, 112f, 112f, 140f, 88f, 140f) }
    },
    l("love_letter", "Love letter") {
        cut(WHITE) { rect(18f, 52f, 164f, 108f) }
        line(INK, 4f) { moveTo(18f, 52f); lineTo(100f, 116f); lineTo(182f, 52f); moveTo(18f, 160f); lineTo(76f, 98f); moveTo(182f, 160f); lineTo(124f, 98f) }
        cut(RED, false) { heart(100f, 112f, 24f) }
    },
    l("winged_heart", "Flying heart") {
        for (side in listOf(-1f, 1f)) group {
            translate(100f, 0f); scale(side, 1f)
            cut(WHITE) { moveTo(30f, 95f); cubicTo(45f, 45f, 80f, 40f, 96f, 48f); quadTo(88f, 62f, 76f, 66f); quadTo(90f, 70f, 92f, 78f); quadTo(78f, 90f, 66f, 90f); quadTo(76f, 98f, 76f, 106f); quadTo(55f, 118f, 30f, 95f); close() }
        }
        cut(glow(85f, 85f, 70f, 0xFFFF9AC0, HOT)) { heart(100f, 110f, 48f) }
        shine(80f, 94f, 9f)
    },
    l("broken", "Broken heart") {
        cut(PURPLE) { heart(100f, 102f, 82f) }
        line(WHITE, 9f) { moveTo(100f, 66f); lineTo(80f, 96f); lineTo(114f, 118f); lineTo(90f, 146f); lineTo(100f, 168f) }
    },
    l("candy", "Candy heart") { cut(BLUSH) { heart(100f, 102f, 84f) }; word("BE MINE", 100f, 100f, 30f, HOT) },
)

private val nature = listOf(
    n("daisy", "Daisy") {
        for (k in 0 until 8) group { translate(100f, 100f); rotate(k * 45f); cut(WHITE, false) { oval(0f, -52f, 24f, 38f) } }
        cut(YELLOW, false) { circle(100f, 100f, 34f) }
        face(100f, 101f, 22f)
    },
    n("flower_power", "Groovy flower") {
        for (k in 0 until 5) group { translate(100f, 102f); rotate(k * 72f); cut(HOT) { circle(0f, -48f, 38f) } }
        cut(ORANGE, false) { circle(100f, 102f, 38f) }
        cut(YELLOW, false) { circle(100f, 102f, 18f) }
    },
    n("rainbow", "Rainbow") {
        line(WHITE, 92f) { moveTo(42f, 150f); cubicTo(42f, 40f, 158f, 40f, 158f, 150f) }
        listOf(RED, ORANGE, YELLOW, LIME, CYAN, PURPLE).forEachIndexed { i, c ->
            val o = i * 12f
            line(c, 13f) { moveTo(12f + o, 150f); cubicTo(12f + o, 8f + o * 1.3f, 188f - o, 8f + o * 1.3f, 188f - o, 150f) }
        }
        for (x in listOf(40f, 160f)) cut(WHITE) { moveTo(x - 30f, 168f); cubicTo(x - 42f, 135f, x - 10f, 128f, x, 142f); cubicTo(x + 12f, 125f, x + 40f, 140f, x + 30f, 168f); close() }
    },
    n("cloud", "Happy cloud") {
        cut(gradient(100f, 50f, 100f, 160f, WHITE, SKY)) { moveTo(48f, 152f); cubicTo(10f, 152f, 8f, 100f, 46f, 98f); cubicTo(44f, 58f, 102f, 40f, 120f, 76f); cubicTo(146f, 58f, 172f, 80f, 164f, 102f); cubicTo(198f, 108f, 190f, 152f, 156f, 152f); close() }
        face(102f, 116f, 26f)
    },
    n("sun", "Sunny") {
        cut(ORANGE) { star(100f, 100f, 90f, 62f, 12) }
        cut(YELLOW) { circle(100f, 100f, 50f) }
        face(100f, 102f, 32f, wink = true)
    },
    n("moon", "Moon") {
        cut(gradient(40f, 30f, 150f, 170f, 0xFFFFF7B8, YELLOW)) { moveTo(122f, 18f); cubicTo(70f, 22f, 34f, 62f, 34f, 106f); cubicTo(34f, 152f, 72f, 184f, 116f, 184f); cubicTo(142f, 184f, 164f, 172f, 178f, 154f); cubicTo(112f, 166f, 72f, 96f, 122f, 18f); close() }
        line(INK, 5f) { moveTo(58f, 100f); quadTo(68f, 112f, 80f, 100f) }
        cut(WHITE) { sparkle(155f, 65f, 28f) }
    },
    n("planet", "Planet") {
        cut(glow(75f, 75f, 80f, LILAC, PURPLE)) { circle(100f, 100f, 58f) }
        group {
            translate(100f, 104f); rotate(-18f)
            line(WHITE, 25f) { moveTo(-62f, -12f); cubicTo(-110f, 4f, -80f, 30f, 0f, 28f); cubicTo(80f, 26f, 115f, -2f, 62f, -16f) }
            line(INK, 17f) { moveTo(-62f, -12f); cubicTo(-110f, 4f, -80f, 30f, 0f, 28f); cubicTo(80f, 26f, 115f, -2f, 62f, -16f) }
            line(CYAN, 9f) { moveTo(-62f, -12f); cubicTo(-110f, 4f, -80f, 30f, 0f, 28f); cubicTo(80f, 26f, 115f, -2f, 62f, -16f) }
        }
        shine(165f, 40f, 17f); shine(35f, 165f, 11f)
    },
    n("mushroom", "Mushroom") {
        cut(0xFFFFF1DC) { moveTo(70f, 105f); lineTo(130f, 105f); cubicTo(150f, 190f, 50f, 190f, 70f, 105f); close() }
        cut(RED) { moveTo(18f, 112f); cubicTo(20f, 2f, 180f, 2f, 182f, 112f); quadTo(100f, 135f, 18f, 112f); close() }
        part(WHITE) { circle(60f, 76f, 17f) }; part(WHITE) { circle(122f, 52f, 14f) }; part(WHITE) { circle(148f, 94f, 11f) }
        face(100f, 150f, 19f)
    },
    n("leaf", "Leaf") {
        cut(gradient(30f, 170f, 170f, 30f, GREEN, LIME)) { moveTo(34f, 166f); cubicTo(18f, 70f, 90f, 18f, 180f, 24f); cubicTo(184f, 120f, 130f, 182f, 34f, 166f); close() }
        line(INK, 5f) { moveTo(30f, 176f); quadTo(100f, 120f, 148f, 56f); moveTo(82f, 128f); lineTo(76f, 94f); moveTo(112f, 98f); lineTo(146f, 106f) }
    },
    n("star_cluster", "Wishing stars") {
        line(WHITE, 17f) { moveTo(20f, 178f); lineTo(95f, 105f) }
        line(PINK, 8f) { moveTo(20f, 178f); lineTo(95f, 105f); moveTo(48f, 184f); lineTo(104f, 130f); moveTo(14f, 144f); lineTo(70f, 92f) }
        cut(YELLOW) { star(128f, 74f, 62f, 30f, 5, 14f) }
    },
    n("bubbles", "Bubbles") {
        for ((x, yy, r) in listOf(Triple(78f, 118f, 55f), Triple(144f, 62f, 36f), Triple(156f, 148f, 22f))) {
            fill(VPath().circle(x, yy, r), glow(x - r * 0.3f, yy - r * 0.3f, r * 1.3f, 0x22FFFFFF, 0x667AD8FF, 0xCCCB9CFF))
            line(WHITE, 5f) { circle(x, yy, r) }
            shine(x - r * 0.45f, yy - r * 0.45f, r * 0.28f)
        }
    },
    n("bunny", "Bunny") {
        cut(WHITE, false) { oval(70f, 52f, 20f, 48f) }; cut(WHITE, false) { oval(130f, 52f, 20f, 48f) }
        fill(BLUSH) { oval(70f, 52f, 9f, 32f); oval(130f, 52f, 9f, 32f) }
        cut(WHITE, false) { oval(100f, 128f, 68f, 56f) }
        face(100f, 126f, 38f)
        cut(PINK, false) { heart(146f, 82f, 18f) }
    },
    n("kitty", "Kitty") {
        cut(LILAC) { moveTo(30f, 100f); lineTo(34f, 28f); lineTo(76f, 56f); quadTo(100f, 50f, 124f, 56f); lineTo(166f, 28f); lineTo(170f, 100f); cubicTo(184f, 190f, 16f, 190f, 30f, 100f); close() }
        face(100f, 112f, 42f)
        line(INK, 4f) { moveTo(14f, 112f); lineTo(48f, 118f); moveTo(14f, 134f); lineTo(48f, 130f); moveTo(186f, 112f); lineTo(152f, 118f); moveTo(186f, 134f); lineTo(152f, 130f) }
    },
)

private val deco = listOf(
    d("starburst", "Starburst") { cut(YELLOW) { star(100f, 100f, 90f, 50f, 16) } },
    d("crown", "Crown") {
        cut(gradient(100f, 40f, 100f, 160f, 0xFFFFF59A, ORANGE)) { polygon(24f, 154f, 16f, 60f, 62f, 96f, 100f, 34f, 138f, 96f, 184f, 60f, 176f, 154f) }
        part(HOT) { circle(100f, 124f, 15f) }; part(CYAN) { circle(54f, 130f, 10f) }; part(CYAN) { circle(146f, 130f, 10f) }
        shine(150f, 40f, 17f)
    },
    d("diamond", "Gem") {
        cut(gradient(30f, 40f, 170f, 170f, WHITE, CYAN, BLUE)) { polygon(54f, 42f, 146f, 42f, 184f, 86f, 100f, 176f, 16f, 86f) }
        line(WHITE, 4f) { moveTo(16f, 86f); lineTo(184f, 86f); moveTo(54f, 42f); lineTo(72f, 86f); lineTo(100f, 176f); lineTo(128f, 86f); lineTo(146f, 42f); moveTo(72f, 86f); lineTo(100f, 42f); lineTo(128f, 86f) }
        shine(46f, 58f, 17f)
    },
    d("bolt", "Lightning") { cut(gradient(60f, 15f, 140f, 185f, YELLOW, ORANGE)) { polygon(116f, 10f, 40f, 114f, 90f, 114f, 72f, 190f, 164f, 78f, 110f, 78f, 150f, 10f) } },
    d("arrow", "Doodle arrow") {
        line(WHITE, 28f) { moveTo(22f, 150f); cubicTo(40f, 40f, 110f, 160f, 160f, 60f) }
        line(PINK, 15f) { moveTo(22f, 150f); cubicTo(40f, 40f, 110f, 160f, 160f, 60f) }
        cut(PINK) { polygon(182f, 24f, 184f, 90f, 130f, 62f) }
    },
    d("squiggle", "Squiggle") {
        line(WHITE, 34f) { moveTo(18f, 120f); quadTo(46f, 40f, 74f, 100f); quadTo(100f, 160f, 128f, 100f); quadTo(155f, 42f, 182f, 82f) }
        line(CYAN, 20f) { moveTo(18f, 120f); quadTo(46f, 40f, 74f, 100f); quadTo(100f, 160f, 128f, 100f); quadTo(155f, 42f, 182f, 82f) }
    },
    d("checker", "Checker flag") {
        cut(WHITE) { roundRect(22f, 40f, 156f, 120f, 8f) }
        for (r in 0..3) for (c in 0..4) if ((r + c) % 2 == 0) fill(INK) { rect(25f + c * 30f, 43f + r * 28.5f, 30f, 28.5f) }
    },
    d("tape", "Washi tape") {
        group {
            translate(100f, 100f); rotate(-12f)
            fill(0xDDFF9ECF) { polygon(-92f, -30f, 92f, -30f, 82f, -15f, 94f, 0f, 82f, 15f, 92f, 30f, -92f, 30f, -82f, 15f, -94f, 0f, -82f, -15f) }
            for (k in -3..3) fill(0xAAFFFFFF) { heart(k * 25f, 0f, 8f) }
        }
    },
    d("tape_grid", "Grid tape") {
        group {
            translate(100f, 100f); rotate(14f)
            fill(0xDDA8E6FF) { rect(-92f, -28f, 184f, 56f) }
            for (k in -5..5) line(0xBBFFFFFF, 3f) { moveTo(k * 17f, -28f); lineTo(k * 17f, 28f) }
            line(0xBBFFFFFF, 3f) { moveTo(-92f, -9f); lineTo(92f, -9f); moveTo(-92f, 10f); lineTo(92f, 10f) }
        }
    },
    d("frame", "Window frame") {
        line(WHITE, 24f) { roundRect(22f, 22f, 156f, 156f, 20f) }
        line(PINK, 13f) { roundRect(22f, 22f, 156f, 156f, 20f) }
        cut(YELLOW) { sparkle(170f, 32f, 28f) }
        cut(CYAN) { heart(32f, 168f, 20f) }
    },
    d("halo", "Halo") {
        line(WHITE, 34f) { oval(100f, 100f, 76f, 28f) }
        line(INK, 24f) { oval(100f, 100f, 76f, 28f) }
        line(YELLOW, 15f) { oval(100f, 100f, 76f, 28f) }
        shine(170f, 66f, 19f); shine(42f, 140f, 12f)
    },
    d("speed", "Speed lines") {
        for ((i, c) in listOf(HOT, ORANGE, YELLOW, CYAN).withIndex()) {
            line(WHITE, 24f) { moveTo(20f + i * 12f, 52f + i * 32f); lineTo(150f + i * 10f, 52f + i * 32f) }
            line(c, 14f) { moveTo(20f + i * 12f, 52f + i * 32f); lineTo(150f + i * 10f, 52f + i * 32f) }
        }
    },
    d("target", "Target") {
        listOf(86f to RED, 66f to WHITE, 46f to RED, 26f to WHITE, 9f to RED).forEachIndexed { i, (r, c) -> if (i == 0) cut(c) { circle(100f, 100f, r) } else part(c) { circle(100f, 100f, r) } }
    },
    d("globe", "Wireframe globe") {
        cut(INK) { circle(100f, 100f, 82f) }
        for (rx in listOf(78f, 52f, 24f)) line(LIME, 3.5f) { oval(100f, 100f, rx, 78f) }
        for (yy in listOf(-48f, -16f, 16f, 48f)) { val half = kotlin.math.sqrt(78f * 78f - yy * yy); line(LIME, 3.5f) { moveTo(100f - half, 100f + yy); lineTo(100f + half, 100f + yy) } }
    },
)

/** Further categories for the first sets of stickers, which were each drawn for one. */
private val ALSO: Map<String, List<StickerCategory>> = buildMap {
    fun add(category: StickerCategory, vararg ids: String) = ids.forEach { put(it, (get(it) ?: emptyList()) + category) }
    add(StickerCategory.STARS, "sparkle", "sparkle_trio", "chrome_star", "puffy_star", "star_cluster", "starburst")
    add(StickerCategory.CHROME, "chrome_star", "heart_chrome", "cd", "disco")
    add(StickerCategory.BUTTERFLIES, "butterfly")
    add(StickerCategory.RETRO, "cd", "disco", "flip_phone")
    add(StickerCategory.EMOJI, "smiley", "wink")
    add(StickerCategory.CUTE, "puffy_star", "cherries")
    add(StickerCategory.FOOD, "cherries")
    add(StickerCategory.DECORATIVE, "lips", "angel_wings")
    add(StickerCategory.OBJECTS, "camera", "headphones", "crown", "diamond")
    add(StickerCategory.INTERNET, "omg", "lol", "wow", "noway", "cool", "yay", "sogood", "vibes")
    add(StickerCategory.SEASONAL, "daisy", "flower_power", "sun", "moon", "leaf")
    add(StickerCategory.ANIMALS, "bunny", "kitty")
    add(StickerCategory.ARROWS, "arrow")
    add(StickerCategory.DOODLES, "squiggle", "arrow")
    add(StickerCategory.COLLAGE, "tape", "tape_grid", "checker")
    add(StickerCategory.SCRAPBOOK, "tape", "tape_grid", "hello", "love_letter")
    add(StickerCategory.FRAMES, "frame")
}

object Stickers {
    /** The artwork drawn in code. */
    val drawn: List<Sticker> by lazy {
        val first = (y2k + tech + words + love + nature + deco).map { ALSO[it.id]?.let(it::with) ?: it }
        first + catStickers + dogStickers + internetStickers + socialStickers + funnyStickers + cuteStickers +
            heartStickers + starStickers + butterflyStickers + chromeStickers + retroStickers + arrowStickers +
            frameStickers + doodleStickers + typeStickers + collageStickers + scrapbookStickers
    }

    @Volatile private var packSource: (() -> String?)? = null
    private val pack: List<Sticker> by lazy { packSource?.invoke()?.let(EmojiPack::parse) ?: emptyList() }

    /**
     * Tells the catalogue where the bundled emoji pack is. Call once, before the catalogue is first
     * used; the file itself is only read when a sticker is actually needed.
     */
    fun install(source: () -> String?) {
        packSource = source
    }

    val all: List<Sticker> by lazy { drawn + pack }
    private val index by lazy { all.associateBy { it.id } }

    /** Where stickers the user made are looked up; set by the app, so this file stays plain Kotlin. */
    @Volatile var made: ((String) -> Sticker?)? = null

    fun of(id: String): Sticker? = index[id] ?: made?.invoke(id)

    fun inCategory(category: StickerCategory): List<Sticker> = all.filter { category in it.categories }

    /** The stickers of one shelf group; every sticker is in exactly one. */
    fun inGroup(group: StickerGroup): List<Sticker> = all.filter { StickerGroups.of(it) == group }

    /** Stickers whose name, categories or tags have a word starting with each word of [query]. */
    fun search(query: String, among: List<Sticker> = all): List<Sticker> {
        val wanted = words(query)
        if (wanted.isEmpty()) return among
        return among.filter { sticker ->
            val have = words(sticker.name + " " + sticker.tags + " " + sticker.categories.joinToString(" ") { it.label })
            wanted.all { w -> have.any { it.startsWith(w) } }
        }.sortedByDescending { sticker -> words(sticker.name).count { n -> wanted.any { n.startsWith(it) } } }
    }

    private fun words(text: String) = text.lowercase().split(Regex("[^\\p{L}\\p{N}]+")).filter { it.isNotEmpty() }

    const val SIZE = 200f
}
