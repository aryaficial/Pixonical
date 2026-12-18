package com.mediastudio.image.draw

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* Original hearts, stars, butterflies and chrome pieces. */

private fun of(category: StickerCategory, tags: String, also: List<StickerCategory> = emptyList()) =
    { id: String, name: String, draw: Painter.() -> Unit -> Sticker(id, name, category, also, tags, draw = draw) }

/** Polished metal: hard bands of light and shade from top to bottom. */
internal fun chrome(top: Float = 20f, bottom: Float = 180f) = gradient(
    70f, top, 130f, bottom, 0xFFFFFFFF, 0xFFC6D2EA, 0xFF55628A, 0xFFE4EDFF, 0xFFFFFFFF, 0xFF7483AA, 0xFFEAF2FF,
)

/** Draws rows of square pixels from a text picture, centred in the box. */
internal fun Painter.pixels(rows: List<String>, colors: Map<Char, Long>) {
    val cell = 168f / maxOf(rows.maxOf { it.length }, rows.size)
    val left = 100f - rows[0].length * cell / 2
    val top = 100f - rows.size * cell / 2
    for ((r, row) in rows.withIndex()) for ((c, key) in row.withIndex()) {
        if (key != '.') line(WHITE, 15f) { rect(left + c * cell, top + r * cell, cell, cell) }
    }
    for ((r, row) in rows.withIndex()) for ((c, key) in row.withIndex()) {
        colors[key]?.let { color -> fill(color) { rect(left + c * cell, top + r * cell, cell + 0.6f, cell + 0.6f) } }
    }
}

/** A line with a white edge, so it reads on any picture. */
internal fun Painter.edged(color: Long, width: Float, build: VPath.() -> Unit) {
    val path = VPath().apply(build)
    stroke(path, Ink.Solid(WHITE.toInt()), width + 10f)
    stroke(path, Ink.Solid(color.toInt()), width)
}

/** Short dashes along the segments between the given points. */
internal fun VPath.dashes(points: List<Pair<Float, Float>>, dash: Float, gap: Float): VPath {
    var on = true
    var left = dash
    for (i in 1 until points.size) {
        var (x, y) = points[i - 1]
        val (tx, ty) = points[i]
        var remaining = kotlin.math.hypot(tx - x, ty - y)
        if (remaining <= 0f) continue
        val ux = (tx - x) / remaining
        val uy = (ty - y) / remaining
        while (remaining > 0.01f) {
            val step = minOf(left, remaining)
            if (on) {
                moveTo(x, y)
                lineTo(x + ux * step, y + uy * step)
            }
            x += ux * step
            y += uy * step
            remaining -= step
            left -= step
            if (left <= 0.01f) {
                on = !on
                left = if (on) dash else gap
            }
        }
    }
    return this
}

/** Points along a heart outline. */
internal fun heartPoints(cx: Float, cy: Float, s: Float, steps: Int = 120): List<Pair<Float, Float>> =
    (0..steps).map { i ->
        val t = 2 * PI * i / steps
        val x = 16 * sin(t) * sin(t) * sin(t)
        val y = 13 * cos(t) - 5 * cos(2 * t) - 2 * cos(3 * t) - cos(4 * t)
        (cx + x.toFloat() * s / 16) to (cy - y.toFloat() * s / 16)
    }

internal val heartStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.HEARTS, "heart love")
    listOf(
        s("he_neon", "Neon heart") {
            val path = VPath().heart(100f, 104f, 78f)
            stroke(path, Ink.Solid(0x44FF2E88), 34f)
            stroke(path, Ink.Solid(0x99FF2E88.toInt()), 20f)
            stroke(path, Ink.Solid(HOT.toInt()), 11f)
            stroke(path, Ink.Solid(0xFFFFE3F0.toInt()), 4f)
        },
        s("he_double", "Double hearts") {
            cut(LILAC) { heart(76f, 84f, 56f) }
            cut(HOT) { heart(126f, 124f, 56f) }
            shine(52f, 62f, 13f); shine(104f, 102f, 13f)
        },
        s("he_checker", "Checker heart") {
            cut(WHITE) { heart(100f, 104f, 82f) }
            group {
                clip(VPath().heart(100f, 104f, 79f))
                for (r in 0..7) for (c in 0..7) if ((r + c) % 2 == 0) fill(HOT) { rect(12f + c * 22f, 20f + r * 22f, 22f, 22f) }
            }
            line(INK, 5f) { heart(100f, 104f, 80f) }
        },
        s("he_stripe", "Candy stripe heart") {
            cut(WHITE) { heart(100f, 104f, 82f) }
            group {
                clip(VPath().heart(100f, 104f, 79f))
                listOf(PINK, YELLOW, CYAN, LILAC, ORANGE).forEachIndexed { i, c -> line(c, 20f) { moveTo(-10f, 40f + i * 36f); lineTo(210f, -14f + i * 36f) } }
            }
            line(INK, 5f) { heart(100f, 104f, 80f) }
        },
        s("he_stitch", "Stitched heart") {
            cut(RED) { heart(100f, 104f, 82f) }
            stroke(VPath().dashes(heartPoints(100f, 98f, 60f), 13f, 9f), Ink.Solid(-1), 5f)
        },
        s("he_balloon", "Heart balloon") {
            line(WHITE, 13f) { moveTo(100f, 130f); quadTo(124f, 150f, 100f, 166f); quadTo(82f, 178f, 100f, 192f) }
            line(INK, 4f) { moveTo(100f, 130f); quadTo(124f, 150f, 100f, 166f); quadTo(82f, 178f, 100f, 192f) }
            cut(glow(76f, 48f, 100f, 0xFFFF9EC2, HOT, 0xFFC2105C)) { heart(100f, 72f, 62f) }
            cut(HOT) { polygon(90f, 134f, 100f, 120f, 110f, 134f) }
            fill(0xBBFFFFFF) { oval(70f, 48f, 12f, 17f) }
        },
        s("he_flame", "Heart on fire") {
            cut(gradient(100f, 6f, 100f, 130f, YELLOW, ORANGE, RED)) { moveTo(44f, 106f); cubicTo(20f, 64f, 50f, 50f, 50f, 30f); cubicTo(70f, 44f, 72f, 54f, 74f, 60f); cubicTo(74f, 30f, 96f, 22f, 104f, 6f); cubicTo(106f, 34f, 130f, 40f, 132f, 62f); cubicTo(142f, 54f, 148f, 44f, 148f, 32f); cubicTo(176f, 58f, 180f, 84f, 156f, 106f); close() }
            cut(HOT) { heart(100f, 128f, 58f) }
            shine(72f, 112f, 13f)
        },
        s("he_banner", "Heart banner") {
            cut(PINK) { heart(100f, 96f, 80f) }
            cut(YELLOW) { polygon(8f, 94f, 192f, 76f, 180f, 96f, 192f, 118f, 8f, 136f, 22f, 116f) }
            word("xoxo", 100f, 118f, 34f, HOT, "bubble")
        },
        s("he_doodle", "Scribbled heart") {
            for ((i, size) in listOf(76f, 68f).withIndex()) group {
                translate(100f, 100f); rotate(if (i == 0) -4f else 5f)
                edged(HOT, 6f) { heart(0f, 4f, size) }
            }
        },
    )
}

internal val starStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.STARS, "star sparkle")
    listOf(
        s("st_glint", "Tall glint") {
            cut(gradient(100f, 10f, 100f, 190f, WHITE, 0xFFFFF27A, WHITE)) { moveTo(100f, 8f); quadTo(112f, 88f, 160f, 100f); quadTo(112f, 112f, 100f, 192f); quadTo(88f, 112f, 40f, 100f); quadTo(88f, 88f, 100f, 8f); close() }
        },
        s("st_eight", "Eight point star") {
            cut(PURPLE) { star(100f, 100f, 90f, 36f, 8) }
            part(LILAC) { star(100f, 100f, 46f, 20f, 8, 22.5f) }
            fill(WHITE) { circle(100f, 100f, 10f) }
        },
        s("st_outline", "Double outline star") {
            edged(YELLOW, 9f) { star(100f, 106f, 90f, 42f, 5) }
            edged(PINK, 7f) { star(100f, 106f, 52f, 24f, 5) }
        },
        s("st_shooting", "Shooting star") {
            listOf(HOT to 0f, ORANGE to 20f, YELLOW to 40f, CYAN to 60f).forEach { (c, o) -> edged(c, 9f) { moveTo(10f + o * 0.4f, 138f + o * 0.75f); quadTo(60f + o * 0.5f, 100f + o * 0.7f, 120f + o * 0.2f, 66f + o * 0.55f) } }
            cut(YELLOW) { star(136f, 68f, 56f, 27f, 5, 18f) }
            shine(122f, 50f, 12f)
        },
        s("st_pixel", "Pixel star") {
            pixels(
                listOf("......#......", ".....#o#.....", ".....#o#.....", "....#ooo#....", "#####ooo#####", "#ooooooooooo#", ".#ooo#o#ooo#.", "..#oo#o#oo#..", "...#ooooo#...", "..#ooooooo#..", "..#ooo#ooo#..", ".#oo#...#oo#.", ".###.....###."),
                mapOf('#' to INK, 'o' to YELLOW),
            )
        },
        s("st_gold", "Gold star sticker") {
            cut(0xFFFFE58A) { star(100f, 100f, 90f, 76f, 24) }
            part(0xFFFFC928) { circle(100f, 100f, 62f) }
            part(WHITE) { star(100f, 92f, 36f, 16f, 5) }
            label("GOOD JOB", 100f, 146f, 17f, INK, "archivo")
        },
        s("st_asterisk", "Retro asterisk") {
            for (k in 0..5) group {
                translate(100f, 100f); rotate(k * 60f)
                cut(ORANGE) { moveTo(-9f, 0f); lineTo(-20f, -72f); cubicTo(-18f, -92f, 18f, -92f, 20f, -72f); lineTo(9f, 0f); close() }
            }
            cut(YELLOW) { circle(100f, 100f, 24f) }
        },
        s("st_stack", "Star stack") {
            cut(CYAN) { star(62f, 62f, 52f, 25f, 5, -14f) }
            cut(YELLOW) { star(132f, 98f, 56f, 27f, 5, 10f) }
            cut(PINK) { star(82f, 144f, 46f, 22f, 5, -6f) }
        },
        s("st_halftone", "Dotted star") {
            cut(BLUE) { star(100f, 106f, 90f, 46f, 5) }
            group {
                clip(VPath().star(100f, 106f, 86f, 43f, 5))
                for (r in 0..10) for (c in 0..10) fill(0x88FFFFFF) { circle(14f + c * 18f + if (r % 2 == 0) 0f else 9f, 18f + r * 18f, 1.5f + r * 0.5f) }
            }
        },
        s("st_constellation", "Constellation") {
            val points = listOf(28f to 150f, 62f to 100f, 108f to 118f, 126f to 62f, 172f to 40f, 160f to 130f)
            edged(LILAC, 3f) { moveTo(points[0].first, points[0].second); for (i in listOf(1, 2, 3, 4)) lineTo(points[i].first, points[i].second); moveTo(108f, 118f); lineTo(160f, 130f) }
            points.forEachIndexed { i, (x, y) -> cut(if (i % 2 == 0) YELLOW else WHITE) { sparkle(x, y, if (i % 2 == 0) 22f else 17f, 0.24f) } }
        },
    )
}

private class Wings(val top: Long, val bottom: Long, val vein: Long, val dot: Long)

private fun VPath.upperWing(side: Float, style: Int): VPath {
    fun x(v: Float) = 100f + side * v
    moveTo(x(5f), 96f)
    when (style) {
        0 -> { cubicTo(x(18f), 30f, x(82f), 8f, x(90f), 40f); cubicTo(x(96f), 76f, x(60f), 106f, x(8f), 108f) }
        1 -> { cubicTo(x(30f), 52f, x(64f), 22f, x(94f), 20f); cubicTo(x(90f), 58f, x(78f), 100f, x(8f), 108f) }
        else -> { cubicTo(x(6f), 36f, x(58f), 18f, x(76f), 40f); cubicTo(x(98f), 66f, x(76f), 108f, x(8f), 108f) }
    }
    return close()
}

private fun VPath.lowerWing(side: Float, style: Int): VPath {
    fun x(v: Float) = 100f + side * v
    moveTo(x(7f), 108f)
    when (style) {
        0 -> { cubicTo(x(70f), 104f, x(84f), 140f, x(62f), 164f); cubicTo(x(40f), 184f, x(10f), 154f, x(5f), 124f) }
        1 -> { cubicTo(x(56f), 110f, x(72f), 130f, x(58f), 148f); quadTo(x(52f), 168f, x(62f), 188f); quadTo(x(36f), 174f, x(36f), 156f); cubicTo(x(22f), 154f, x(10f), 140f, x(5f), 124f) }
        else -> { cubicTo(x(58f), 102f, x(80f), 126f, x(70f), 150f); cubicTo(x(56f), 180f, x(8f), 170f, x(5f), 124f) }
    }
    return close()
}

private fun Painter.butterfly(wings: Wings, style: Int, upper: Ink, lower: Ink) {
    for (side in listOf(-1f, 1f)) {
        cut(upper) { upperWing(side, style) }
        cut(lower) { lowerWing(side, style) }
    }
    for (side in listOf(-1f, 1f)) {
        fun x(v: Float) = 100f + side * v
        for ((tx, ty) in listOf(66f to 46f, 70f to 72f, 52f to 142f, 38f to 154f)) {
            line(wings.vein, 3.5f) { moveTo(x(9f), if (ty < 100) 100f else 112f); quadTo(x(tx * 0.5f), ty + if (ty < 100) 24f else -14f, x(tx), ty) }
        }
        for ((dx, dy) in listOf(72f to 44f, 76f to 62f, 58f to 150f)) fill(wings.dot) { circle(x(dx), dy, 5f) }
    }
    part(INK) { roundRect(94f, 76f, 12f, 82f, 6f) }
    part(INK) { circle(100f, 72f, 9f) }
    for (side in listOf(-1f, 1f)) {
        edged(INK, 3.5f) { moveTo(100f + side * 4f, 66f); quadTo(100f + side * 14f, 36f, 100f + side * 32f, 28f) }
        fill(INK) { circle(100f + side * 32f, 28f, 5f) }
    }
}

internal val butterflyStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.BUTTERFLIES, "butterfly wings")
    fun flat(id: String, name: String, w: Wings, style: Int) =
        s(id, name) { butterfly(w, style, Ink.Solid(w.top.toInt()), Ink.Solid(w.bottom.toInt())) }
    listOf(
        flat("bf_morpho", "Blue butterfly", Wings(0xFF2F7BF5, 0xFF35C4F0, 0xFF12326E, WHITE), 0),
        flat("bf_sunset", "Orange butterfly", Wings(0xFFFF8A2A, 0xFFFFB43A, 0xFF3A1E12, 0xFFFFF3D6), 1),
        flat("bf_rose", "Rose butterfly", Wings(0xFFFF6FB0, 0xFFFFA9CF, 0xFFB02464, WHITE), 2),
        flat("bf_mint", "Mint butterfly", Wings(0xFF8FE3B8, 0xFFC8F4DA, 0xFF1F7A55, WHITE), 0),
        flat("bf_swallow", "Yellow swallowtail", Wings(0xFFFFDE3B, 0xFFFFC928, INK, 0xFF4C7DFF), 1),
        s("bf_dusk", "Dusk butterfly") {
            val w = Wings(PURPLE, HOT, 0x88FFFFFF, YELLOW)
            butterfly(w, 0, gradient(10f, 20f, 190f, 110f, HOT, PURPLE, BLUE, PURPLE, HOT), gradient(30f, 110f, 170f, 180f, ORANGE, HOT, ORANGE))
        },
        s("bf_glass", "Glass butterfly") {
            val w = Wings(0, 0, 0x99FFFFFF, WHITE)
            butterfly(w, 2, gradient(20f, 20f, 180f, 120f, 0xAAE3F6FF, 0x88D9C2FF, 0xAAFFE3F0), gradient(20f, 110f, 180f, 180f, 0x88BDEBFF, 0xAAD9FFD9))
        },
        s("bf_pixel", "Pixel butterfly") {
            pixels(
                listOf("###.......###", "#oo##...##oo#", "#ooo##.##ooo#", "#oyoo###ooyo#", ".#ooo###ooo#.", "..##o###o##..", ".#ppp###ppp#.", "#ppyp###pypp#", "#pppp#.#pppp#", ".####...####."),
                mapOf('#' to INK, 'o' to PINK, 'y' to YELLOW, 'p' to PURPLE),
            )
        },
        s("bf_line", "Line butterfly") {
            for (side in listOf(-1f, 1f)) {
                edged(PINK, 6f) { upperWing(side, 0) }
                edged(PINK, 6f) { lowerWing(side, 2) }
                edged(PINK, 4f) { moveTo(100f, 74f); quadTo(100f + side * 12f, 40f, 100f + side * 30f, 32f) }
            }
            edged(HOT, 7f) { moveTo(100f, 76f); lineTo(100f, 156f) }
        },
        s("bf_trio", "Butterfly trio") {
            listOf(Triple(62f, 68f, -18f), Triple(142f, 92f, 22f), Triple(76f, 148f, 8f)).forEachIndexed { i, (x, y, a) ->
                group {
                    translate(x, y); rotate(a); val k = if (i == 1) 0.5f else 0.4f; scale(k, k); translate(-100f, -100f)
                    val c = listOf(CYAN, PINK, LILAC)[i]
                    butterfly(Wings(c, c, INK, WHITE), i, Ink.Solid(c.toInt()), Ink.Solid(c.toInt()))
                }
            }
        },
        Sticker("bf_chrome", "Chrome butterfly", StickerCategory.CHROME, listOf(StickerCategory.BUTTERFLIES), "butterfly metal silver") {
            butterfly(Wings(SILVER, SILVER, 0x99FFFFFF.toLong(), WHITE), 1, chrome(20f, 130f), chrome(105f, 190f))
            shine(40f, 44f, 15f); shine(168f, 150f, 11f)
        },
    )
}

internal val chromeStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.CHROME, "chrome metal silver y2k", listOf(StickerCategory.Y2K))
    listOf(
        s("ch_sparkle", "Chrome sparkle") {
            cut(chrome()) { sparkle(100f, 100f, 90f, 0.16f) }
            shine(100f, 100f, 24f)
        },
        s("ch_flame", "Chrome flame") {
            cut(chrome(10f, 190f)) { moveTo(100f, 188f); cubicTo(34f, 184f, 18f, 128f, 42f, 80f); cubicTo(50f, 104f, 60f, 108f, 68f, 108f); cubicTo(52f, 60f, 90f, 34f, 128f, 10f); cubicTo(112f, 58f, 152f, 66f, 144f, 108f); cubicTo(158f, 102f, 166f, 88f, 164f, 70f); cubicTo(194f, 124f, 168f, 186f, 100f, 188f); close() }
            shine(70f, 134f, 16f)
        },
        s("ch_blob", "Chrome blob") {
            cut(chrome(24f, 176f)) { moveTo(60f, 34f); cubicTo(108f, 8f, 108f, 66f, 146f, 52f); cubicTo(200f, 36f, 196f, 118f, 160f, 124f); cubicTo(124f, 132f, 168f, 188f, 104f, 180f); cubicTo(48f, 176f, 76f, 132f, 40f, 128f); cubicTo(-4f, 118f, 18f, 56f, 60f, 34f); close() }
            line(0xCCFFFFFF, 8f) { moveTo(48f, 70f); quadTo(60f, 44f, 84f, 40f) }
            shine(150f, 80f, 14f)
        },
        s("ch_bolt", "Chrome bolt") {
            cut(chrome()) { polygon(112f, 8f, 44f, 112f, 90f, 112f, 70f, 192f, 160f, 76f, 108f, 76f, 142f, 8f) }
            shine(118f, 34f, 14f)
        },
        s("ch_moon", "Chrome moon") {
            cut(chrome()) { moveTo(132f, 16f); cubicTo(60f, 14f, 22f, 68f, 28f, 116f); cubicTo(40f, 190f, 134f, 208f, 178f, 142f); cubicTo(104f, 162f, 62f, 70f, 132f, 16f); close() }
            shine(160f, 56f, 20f)
        },
        s("ch_flower", "Chrome flower") {
            cut(chrome()) {
                moveTo(100f, 44f)
                for (k in 0 until 6) {
                    val a = k * 60f * PI.toFloat() / 180 - PI.toFloat() / 2
                    val b = a + PI.toFloat() / 3
                    cubicTo(
                        100f + 112f * cos(a + 0.12f), 100f + 112f * sin(a + 0.12f),
                        100f + 112f * cos(b - 0.12f), 100f + 112f * sin(b - 0.12f),
                        100f + 56f * cos(b), 100f + 56f * sin(b),
                    )
                }
                close()
            }
            part(PINK) { circle(100f, 100f, 25f) }
            shine(92f, 90f, 11f)
        },
        s("ch_ring", "Chrome ring") {
            line(WHITE, 52f) { oval(100f, 100f, 74f, 62f) }
            line(INK, 42f) { oval(100f, 100f, 74f, 62f) }
            stroke(VPath().oval(100f, 100f, 74f, 62f), chrome(30f, 170f), 34f)
            shine(44f, 58f, 22f); shine(158f, 146f, 14f)
        },
        s("ch_cross", "Chrome spikes") {
            cut(chrome()) { star(100f, 100f, 94f, 20f, 4) }
            cut(chrome(60f, 140f), false) { star(100f, 100f, 54f, 17f, 4, 45f) }
        },
        s("ch_xo", "Chrome XO") {
            text("XO", 100f, 136f, 104f, chrome(60f, 140f), "archivo", outline = Ink.Solid(INK.toInt()), outlineWidth = 11f)
            shine(40f, 56f, 17f); shine(170f, 140f, 13f)
        },
        s("ch_bubble", "Chrome speech bubble") {
            cut(chrome(30f, 170f)) { moveTo(100f, 30f); cubicTo(206f, 30f, 206f, 146f, 100f, 146f); quadTo(86f, 146f, 74f, 142f); lineTo(36f, 174f); lineTo(46f, 130f); cubicTo(-14f, 94f, 20f, 30f, 100f, 30f); close() }
            text("2000", 100f, 103f, 46f, Ink.Solid(-1), "anton", outline = Ink.Solid(INK.toInt()), outlineWidth = 6f)
        },
    )
}
