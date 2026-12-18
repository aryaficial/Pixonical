package com.mediastudio.image.draw

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* Original word art, collage paper and scrapbook pieces. */

private fun of(category: StickerCategory, tags: String, also: List<StickerCategory> = emptyList()) =
    { id: String, name: String, draw: Painter.() -> Unit -> Sticker(id, name, category, also, tags, draw = draw) }

/** One or two lines of lettering with a thick coloured edge. */
private fun Painter.lettering(
    lines: List<String>, font: String, size: Float, color: Long, edge: Long = INK, tilt: Float = -4f,
    second: Long = color,
) = group {
    translate(100f, 100f)
    rotate(tilt)
    lines.forEachIndexed { i, line ->
        val y = (i - (lines.size - 1) / 2f) * size * 1.02f + size * 0.34f
        text(line, 0f, y, size, Ink.Solid((if (i == 0) color else second).toInt()), font, outline = Ink.Solid(edge.toInt()), outlineWidth = size * 0.2f)
    }
}

internal val typeStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.TYPOGRAPHY, "word text lettering")
    listOf(
        s("ty_hello", "Hello script") { lettering(listOf("hello!"), "chorus", 60f, WHITE, HOT, -8f) },
        s("ty_memories", "Memories") { lettering(listOf("sweet", "memories"), "chorus", 42f, CREAM_TEXT, 0xFF6B3F26) },
        s("ty_summer", "Summer") {
            lettering(listOf("SUMMER"), "bonum", 40f, YELLOW, ORANGE, 0f)
            for (k in 0..2) edged(listOf(ORANGE, HOT, PURPLE)[k], 6f) { moveTo(40f + k * 16f, 136f + k * 15f); lineTo(160f - k * 16f, 136f + k * 15f) }
        },
        s("ty_weekend", "Weekend") { lettering(listOf("week", "END"), "anton", 58f, WHITE, PURPLE, -6f, LIME) },
        s("ty_cheers", "Cheers") { lettering(listOf("cheers"), "bubble", 54f, PINK, WHITE, 6f); shine(34f, 56f, 15f); shine(168f, 144f, 12f) },
        s("ty_birthday", "Happy birthday") { lettering(listOf("happy", "birthday!"), "bubble", 38f, YELLOW, INK, -5f, PINK) },
        s("ty_love_this", "Love this") { lettering(listOf("love", "this"), "comic", 54f, WHITE, RED) },
        s("ty_best_day", "Best day") {
            cut(WHITE) { roundRect(16f, 50f, 168f, 100f, 8f) }
            label("the best", 100f, 90f, 30f, INK, "schola")
            label("DAY EVER", 100f, 128f, 28f, HOT, "archivo")
        },
        s("ty_wish", "Wish you were here") {
            lettering(listOf("wish you", "were here"), "casual", 36f, WHITE, BLUE, -7f)
        },
        s("ty_chapter", "New chapter") {
            cut(0xFF2B2836) { roundRect(14f, 62f, 172f, 76f, 4f) }
            line(0xFFFFE9C9, 2f) { rect(22f, 70f, 156f, 60f) }
            label("a new", 100f, 94f, 18f, 0xFFFFE9C9, "cursor")
            label("CHAPTER", 100f, 120f, 27f, 0xFFFFE9C9, "cardo")
        },
        s("ty_sunday", "Slow sunday") { lettering(listOf("slow", "sunday"), "lora", 44f, 0xFF6C4AB6, 0xFFFFF0D6, 0f) },
        s("ty_dreamy", "Dreamy") { lettering(listOf("dreamy"), "chorus", 56f, LILAC, 0xFF4B2E83, -4f); shine(30f, 62f, 12f); shine(166f, 64f, 17f); shine(108f, 144f, 9f) },
        s("ty_besties", "Besties") { lettering(listOf("BESTIES"), "anton", 44f, CYAN, INK, -8f); cut(HOT) { heart(100f, 148f, 20f) } },
        s("ty_volume", "Volume one") {
            cut(YELLOW) { circle(100f, 100f, 78f) }
            line(INK, 3f) { circle(100f, 100f, 66f) }
            label("VOL.", 100f, 84f, 28f, INK, "bitter")
            label("01", 100f, 136f, 58f, INK, "anton")
        },
        s("ty_yum", "Yum") { lettering(listOf("yum!"), "bubble", 66f, ORANGE, WHITE, 8f) },
        s("ty_adventure", "Adventure") {
            lettering(listOf("go", "explore"), "archivo", 34f, WHITE, 0xFF1F7A55, 0f)
            cut(0xFF2FBF71) { polygon(64f, 168f, 84f, 142f, 96f, 156f, 114f, 134f, 138f, 168f) }
        },
    )
}

private const val CREAM_TEXT = 0xFFFFF0D6

/** A strip with ragged ends, like torn paper or tape. */
private fun VPath.torn(left: Float, top: Float, right: Float, bottom: Float, ragged: Float = 7f): VPath {
    val steps = 7
    moveTo(left, top)
    lineTo(right, top)
    for (i in 1..steps) lineTo(right + if (i % 2 == 1) ragged else -ragged * 0.3f, top + (bottom - top) * i / steps)
    lineTo(left, bottom)
    for (i in steps - 1 downTo 0) lineTo(left - if (i % 2 == 0) ragged * 0.3f else ragged, top + (bottom - top) * i / steps)
    return close()
}

private fun Painter.washi(base: Long, pattern: Painter.() -> Unit) = group {
    translate(100f, 100f)
    rotate(-14f)
    val shape = VPath().torn(-84f, -28f, 84f, 28f)
    fill(shape, Ink.Solid(base.toInt()))
    group {
        clip(shape)
        pattern()
    }
}

private fun Painter.ransom(word: String) {
    val looks = listOf(
        Triple(WHITE, INK, "anton"), Triple(INK, WHITE, "schola"), Triple(RED, WHITE, "archivo"),
        Triple(YELLOW, INK, "bitter"), Triple(SKY, INK, "anonymous"),
    )
    val width = minOf(58f, 180f / word.length)
    val left = 100f - width * word.length / 2
    word.forEachIndexed { i, c ->
        val (paper, ink, font) = looks[(i + word.length) % looks.size]
        group {
            translate(left + width * (i + 0.5f), 100f + if (i % 2 == 0) -5f else 7f)
            rotate(if (i % 2 == 0) -8f else 7f)
            cut(paper) { polygon(-width * 0.46f, -36f, width * 0.46f, -33f, width * 0.42f, 34f, -width * 0.44f, 37f) }
            text(c.toString(), 0f, width * 0.36f, width, Ink.Solid(ink.toInt()), font)
        }
    }
}

internal val collageStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.COLLAGE, "collage paper tape cutout")
    val both = of(StickerCategory.COLLAGE, "collage paper tape washi", listOf(StickerCategory.SCRAPBOOK))
    listOf(
        s("co_torn_pink", "Torn pink paper") {
            cut(0xFFFFB3CF) { torn(30f, 44f, 170f, 156f, 12f) }
            for (k in 0..3) line(0x44B02464, 2.5f) { moveTo(40f, 68f + k * 22f); lineTo(160f, 66f + k * 22f) }
        },
        s("co_torn_grid", "Torn grid paper") {
            cut(WHITE) { torn(30f, 36f, 170f, 164f, 10f) }
            group {
                clip(VPath().torn(30f, 36f, 170f, 164f, 10f))
                for (k in 0..9) { line(0xFFB7CBEA, 2f) { moveTo(34f + k * 16f, 30f); lineTo(34f + k * 16f, 170f) }; line(0xFFB7CBEA, 2f) { moveTo(16f, 46f + k * 16f); lineTo(186f, 46f + k * 16f) } }
            }
        },
        s("co_torn_kraft", "Torn kraft paper") {
            group {
                translate(100f, 100f); rotate(6f)
                cut(0xFFC89B6A) { torn(-76f, -50f, 76f, 50f, 14f) }
                for (k in 0 until 46) fill(0x55603D1F) { circle(-70f + (k * 37) % 141, -42f + (k * 53) % 85, 1.3f + k % 3 * 0.5f) }
            }
        },
        s("co_newsprint", "Newsprint scrap") {
            cut(0xFFEDE6D6) { polygon(28f, 34f, 170f, 24f, 178f, 168f, 36f, 176f, 46f, 108f) }
            fill(0xFF3B362D) { rect(52f, 46f, 104f, 14f) }
            for (col in 0..1) for (row in 0..8) fill(0xFF8B8373) { rect(54f + col * 56f, 72f + row * 10f, if (row % 4 == 3) 30f else 48f, 3.5f) }
        },
        both("co_tape_dots", "Polka dot tape") { washi(0xDDFF8FC0) { for (r in 0..2) for (c in -6..6) fill(WHITE) { circle(c * 15f + if (r == 1) 7f else 0f, -18f + r * 18f, 4.5f) } } },
        both("co_tape_stripes", "Striped tape") { washi(0xDD9BE3D0) { for (c in -9..9) line(0xCCFFFFFF, 6f) { moveTo(c * 18f - 22f, 34f); lineTo(c * 18f + 22f, -34f) } } },
        both("co_tape_check", "Gingham tape") { washi(0xDDFFF1C9) { for (r in 0..3) for (c in -7..6) if ((r + c).mod(2) == 0) fill(0x99F2A93B) { rect(c * 14f, -28f + r * 14f, 14f, 14f) }; Unit } },
        both("co_tape_hearts", "Heart tape") { washi(0xDDCDB9FF) { for (c in -3..3) fill(WHITE) { heart(c * 24f, if (c % 2 == 0) -4f else 6f, 9f) } } },
        s("co_ransom_wow", "Cut-out WOW") { ransom("WOW") },
        s("co_ransom_yes", "Cut-out YES") { ransom("YES!") },
        s("co_ransom_fun", "Cut-out FUN") { ransom("FUN") },
        s("co_halftone", "Halftone circle") {
            for (r in 0..11) for (c in 0..11) {
                val x = 23f + c * 14f
                val y = 23f + r * 14f
                val d = kotlin.math.hypot(x - 100f, y - 100f)
                if (d < 80f) fill(INK) { circle(x, y, (7f - d * 0.07f).coerceAtLeast(1.2f)) }
            }
        },
        s("co_arch", "Colour arches") {
            listOf(ORANGE, YELLOW, PINK, PURPLE).forEachIndexed { i, c -> cut(c, i == 0) { val w = 76f - i * 18f; moveTo(100f - w, 172f); lineTo(100f - w, 104f); cubicTo(100f - w, 104f - w * 1.32f, 100f + w, 104f - w * 1.32f, 100f + w, 104f); lineTo(100f + w, 172f); close() } }
        },
        s("co_blob", "Paper blobs") {
            cut(0xFFFF8F6B) { moveTo(40f, 60f); cubicTo(80f, 10f, 150f, 40f, 130f, 90f); cubicTo(110f, 140f, 10f, 120f, 40f, 60f); close() }
            cut(0xFF7BC8A4) { moveTo(110f, 100f); cubicTo(170f, 80f, 196f, 140f, 158f, 168f); cubicTo(110f, 196f, 70f, 130f, 110f, 100f); close() }
            cut(0xFFFFD166) { circle(54f, 152f, 28f) }
        },
        s("co_swatches", "Paint chips") {
            listOf(0xFFF6A5C0, 0xFFF8D49B, 0xFFB5D8B7, 0xFF9FC5E8).forEachIndexed { i, c -> group { translate(100f, 176f); rotate(-36f + i * 24f); cut(WHITE) { roundRect(-24f, -150f, 48f, 150f, 6f) }; fill(c) { rect(-17f, -143f, 34f, 104f) }; fill(0xFF8D8798) { rect(-17f, -30f, 24f, 5f) } } }
            part(SILVER) { circle(100f, 166f, 7f) }
        },
    )
}

internal val scrapbookStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.SCRAPBOOK, "scrapbook journal")
    listOf(
        s("sb_paperclip", "Paper clip") {
            group {
                translate(100f, 100f); rotate(32f)
                val wire = VPath().apply {
                    moveTo(14f, -44f); lineTo(14f, 52f); cubicTo(14f, 74f, -22f, 74f, -22f, 52f); lineTo(-22f, -58f)
                    cubicTo(-22f, -94f, 36f, -94f, 36f, -58f); lineTo(36f, 54f); cubicTo(36f, 104f, -44f, 104f, -44f, 54f); lineTo(-44f, -34f)
                }
                stroke(wire, Ink.Solid(INK.toInt()), 15f)
                stroke(wire, chrome(-80f, 80f), 10f)
            }
        },
        s("sb_pin", "Push pin") {
            line(0x44000000, 10f) { moveTo(108f, 148f); lineTo(144f, 176f) }
            line(INK, 9f) { moveTo(96f, 120f); lineTo(104f, 184f) }
            line(SILVER, 4f) { moveTo(96f, 120f); lineTo(104f, 184f) }
            cut(RED) { moveTo(54f, 34f); lineTo(130f, 20f); lineTo(118f, 50f); lineTo(124f, 90f); lineTo(158f, 108f); lineTo(46f, 128f); lineTo(70f, 96f); lineTo(70f, 60f); close() }
            line(0xAAFFFFFF, 7f) { moveTo(84f, 48f); lineTo(86f, 92f) }
        },
        s("sb_sticky", "Sticky note") {
            group {
                translate(100f, 100f); rotate(-6f)
                cut(0xFFFFEF7A) { polygon(-72f, -72f, 72f, -72f, 72f, 42f, 42f, 72f, -72f, 72f) }
                part(0xFFEFD93F) { polygon(72f, 42f, 42f, 72f, 40f, 40f) }
                for (k in 0..3) line(0x667A6A1A, 3f) { moveTo(-54f, -32f + k * 26f); lineTo(if (k == 3) 12f else 52f, -34f + k * 26f) }
                label("to do:", -24f, -46f, 22f, INK, "casual")
            }
        },
        s("sb_tag", "Luggage tag") {
            edged(0xFF8A6A45, 4f) { moveTo(48f, 62f); cubicTo(14f, 30f, 36f, 12f, 66f, 34f) }
            cut(0xFFE9CFA6) { polygon(60f, 40f, 182f, 76f, 156f, 164f, 34f, 128f, 32f, 78f) }
            part(WHITE) { circle(56f, 76f, 10f) }
            group { translate(112f, 108f); rotate(16f); label("this trip", 0f, 8f, 25f, 0xFF6B4526, "casual") }
        },
        s("sb_stamp", "Postage stamp") {
            cut(WHITE) { rect(34f, 22f, 132f, 156f) }
            for (k in 0..8) for ((x, y) in listOf(34f + k * 16.5f to 22f, 34f + k * 16.5f to 178f)) fill(INK) { circle(x, y, 4.5f) }
            for (k in 1..9) for (x in listOf(34f, 166f)) fill(INK) { circle(x, 22f + k * 15.6f, 4.5f) }
            part(SKY) { rect(48f, 36f, 104f, 106f) }
            fill(YELLOW) { circle(122f, 66f, 17f) }
            fill(0xFF4E9F6D) { polygon(48f, 142f, 86f, 88f, 108f, 118f, 126f, 100f, 152f, 142f) }
            label("POST 25", 100f, 164f, 17f, INK, "cardo")
        },
        s("sb_ticket", "Ticket stub") {
            group {
                translate(100f, 100f); rotate(-9f)
                cut(0xFFFF9F5A) { moveTo(-88f, -44f); lineTo(88f, -44f); lineTo(88f, -14f); cubicTo(70f, -14f, 70f, 14f, 88f, 14f); lineTo(88f, 44f); lineTo(-88f, 44f); lineTo(-88f, 14f); cubicTo(-70f, 14f, -70f, -14f, -88f, -14f); close() }
                stroke(VPath().dashes(listOf(38f to -36f, 38f to 38f), 8f, 6f), Ink.Solid(INK.toInt()), 3f)
                label("ADMIT ONE", -20f, 2f, 20f, INK, "anton")
                label("good times", -20f, 26f, 15f, INK, "cursor")
                label("07", 59f, 8f, 22f, INK, "anton")
            }
        },
        s("sb_envelope", "Envelope") {
            cut(0xFFFFF0D6) { roundRect(18f, 52f, 164f, 112f, 6f) }
            line(0xFFC9A876, 4f) { moveTo(22f, 160f); lineTo(84f, 108f); moveTo(178f, 160f); lineTo(116f, 108f) }
            part(0xFFF6E2BC) { polygon(18f, 54f, 182f, 54f, 100f, 122f) }
            cut(RED, false) { circle(100f, 112f, 19f) }
            fill(WHITE) { heart(100f, 113f, 10f) }
        },
        s("sb_index_card", "Index card") {
            group {
                translate(100f, 100f); rotate(4f)
                cut(WHITE) { rect(-86f, -58f, 172f, 116f) }
                line(RED, 3f) { moveTo(-86f, -30f); lineTo(86f, -30f) }
                for (k in 0..4) line(0xFFA9C6EE, 2f) { moveTo(-86f, -10f + k * 15f); lineTo(86f, -10f + k * 15f) }
                label("notes", -52f, -37f, 17f, INK, "cursor")
            }
        },
        s("sb_pressed", "Pressed flower") {
            edged(0xFF6E8B4E, 5f) { moveTo(120f, 188f); cubicTo(112f, 150f, 96f, 120f, 92f, 76f) }
            for ((x, y, a) in listOf(Triple(108f, 144f, 50f), Triple(104f, 120f, -52f))) group { translate(x, y); rotate(a); cut(0xFF8FAA68) { moveTo(0f, 0f); quadTo(-18f, -30f, 0f, -50f); quadTo(18f, -30f, 0f, 0f); close() } }
            for (k in 0 until 5) group { translate(88f, 62f); rotate(k * 72f + 10f); cut(0xFFE7A6B8) { moveTo(0f, -6f); cubicTo(-34f, -24f, -22f, -58f, 0f, -46f); cubicTo(22f, -58f, 34f, -24f, 0f, -6f); close() } }
            part(0xFFC98A3C) { circle(88f, 62f, 11f) }
        },
        s("sb_button", "Sewing button") {
            cut(glow(72f, 70f, 120f, 0xFFB7E4FF, 0xFF4C9BE8)) { circle(100f, 100f, 76f) }
            line(0x55000000, 5f) { circle(100f, 100f, 56f) }
            for (x in listOf(82f, 118f)) for (y in listOf(82f, 118f)) part(INK) { circle(x, y, 9f) }
            edged(RED, 6f) { moveTo(82f, 82f); lineTo(118f, 118f); moveTo(118f, 82f); lineTo(82f, 118f) }
        },
        s("sb_safety_pin", "Safety pin") {
            group {
                translate(100f, 100f); rotate(-24f)
                val wire = VPath().apply {
                    moveTo(60f, -22f); lineTo(-58f, -10f); cubicTo(-92f, -6f, -92f, 36f, -58f, 26f); cubicTo(-38f, 20f, -48f, -6f, -62f, 4f)
                    moveTo(-54f, 26f); lineTo(70f, 14f)
                }
                stroke(wire, Ink.Solid(INK.toInt()), 14f)
                stroke(wire, Ink.Solid(SILVER.toInt()), 8f)
                cut(SILVER) { roundRect(52f, -34f, 36f, 58f, 16f) }
            }
        },
        s("sb_date", "Date stamp") {
            group {
                translate(100f, 100f); rotate(-10f)
                line(WHITE, 16f) { circle(0f, 0f, 72f) }
                fill(0xEEFFFFFF) { circle(0f, 0f, 70f) }
                line(0xFF5B3FA0, 6f) { circle(0f, 0f, 72f) }
                line(0xFF5B3FA0, 3f) { circle(0f, 0f, 58f); moveTo(-56f, -17f); lineTo(56f, -17f); moveTo(-56f, 19f); lineTo(56f, 19f) }
                label("A GOOD", 0f, -27f, 17f, 0xFF5B3FA0, "archivo")
                label("TODAY", 0f, 12f, 30f, 0xFF5B3FA0, "anton")
                label("FOR SURE", 0f, 40f, 15f, 0xFF5B3FA0, "archivo")
            }
        },
        s("sb_binder", "Binder clip") {
            edged(0xFF9AA3B8, 6f) { moveTo(70f, 92f); cubicTo(30f, 10f, 170f, 10f, 130f, 92f) }
            cut(0xFF2F2B3E) { polygon(42f, 88f, 158f, 88f, 176f, 166f, 24f, 166f) }
            part(0xFF4C4764) { rect(40f, 88f, 120f, 14f) }
            line(0x55FFFFFF, 6f) { moveTo(48f, 112f); lineTo(40f, 150f) }
        },
        s("sb_label", "Label tape") {
            group {
                translate(100f, 100f); rotate(-8f)
                cut(0xFF1F1C28) { rect(-90f, -26f, 180f, 52f) }
                text("MEMORIES", 0f, 12f, 31f, Ink.Solid(-1), "anonymous")
            }
        },
    )
}
