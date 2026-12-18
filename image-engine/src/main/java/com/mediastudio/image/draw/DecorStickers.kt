package com.mediastudio.image.draw

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/* Original retro objects, arrows, frames and doodles. */

private fun of(category: StickerCategory, tags: String, also: List<StickerCategory> = emptyList()) =
    { id: String, name: String, draw: Painter.() -> Unit -> Sticker(id, name, category, also, tags, draw = draw) }

internal val retroStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.RETRO, "retro vintage nostalgia")
    listOf(
        s("re_vinyl", "Vinyl record") {
            cut(0xFF1F1C28) { circle(100f, 100f, 86f) }
            for (r in listOf(72f, 62f, 52f, 43f)) line(0xFF4A4560, 2f) { circle(100f, 100f, r) }
            part(ORANGE) { circle(100f, 100f, 32f) }
            fill(YELLOW) { rect(80f, 82f, 40f, 7f) }
            part(WHITE) { circle(100f, 100f, 6f) }
            line(0x77FFFFFF, 8f) { moveTo(36f, 70f); quadTo(48f, 46f, 74f, 34f) }
        },
        s("re_vhs", "Video tape") {
            cut(0xFF2B2836) { roundRect(12f, 52f, 176f, 102f, 8f) }
            part(WHITE) { rect(28f, 62f, 144f, 34f) }
            fill(HOT) { rect(28f, 84f, 144f, 6f) }
            fill(CYAN) { rect(28f, 90f, 144f, 6f) }
            label("HOME VIDEO", 100f, 80f, 16f, INK, "archivo")
            part(0xFF55506A) { roundRect(44f, 108f, 112f, 34f, 5f) }
            for (x in listOf(66f, 134f)) { part(WHITE) { circle(x, 125f, 11f) }; fill(INK) { star(x, 125f, 8f, 3f, 6) } }
        },
        s("re_phone", "Rotary phone") {
            cut(RED) { moveTo(46f, 90f); lineTo(154f, 90f); lineTo(176f, 168f); lineTo(24f, 168f); close() }
            cut(RED) { moveTo(18f, 68f); cubicTo(30f, 30f, 170f, 30f, 182f, 68f); lineTo(182f, 86f); lineTo(142f, 86f); lineTo(142f, 66f); lineTo(58f, 66f); lineTo(58f, 86f); lineTo(18f, 86f); close() }
            part(WHITE) { circle(100f, 128f, 32f) }
            for (k in 0..7) { val a = k * PI.toFloat() / 4; fill(INK) { circle(100f + 21f * cos(a), 128f + 21f * sin(a), 5f) } }
            part(YELLOW) { circle(100f, 128f, 9f) }
        },
        s("re_film", "Film strip") {
            group {
                translate(100f, 100f); rotate(-10f)
                cut(0xFF23202C) { rect(-92f, -48f, 184f, 96f) }
                for (k in 0..8) for (y in listOf(-42f, 31f)) fill(WHITE) { roundRect(-86f + k * 20f, y, 11f, 11f, 2f) }
                listOf(SKY, BLUSH, 0xFFFFF0B0).forEachIndexed { i, c -> fill(c) { rect(-86f + i * 59f, -24f, 54f, 48f) } }
                fill(YELLOW) { circle(-44f, -10f, 8f) }
                fill(GREEN) { polygon(-27f, 24f, -2f, -2f, 23f, 24f) }
                fill(PURPLE) { star(60f, 0f, 18f, 8f, 5) }
            }
        },
        s("re_instant", "Instant camera") {
            cut(0xFFF4EEE2) { roundRect(24f, 40f, 152f, 128f, 20f) }
            part(0xFF3A3648) { roundRect(36f, 52f, 40f, 24f, 6f) }
            part(WHITE) { roundRect(132f, 52f, 30f, 22f, 5f) }
            listOf(RED, ORANGE, YELLOW, GREEN, BLUE).forEachIndexed { i, c -> fill(c) { rect(90f + i * 5f, 42f, 5f, 124f) } }
            cut(0xFF2B2836, false) { circle(100f, 112f, 42f) }
            part(0xFF45617E) { circle(100f, 112f, 27f) }
            part(0xFF16202E) { circle(100f, 112f, 14f) }
            fill(WHITE) { circle(92f, 103f, 6f) }
            part(0xFF3A3648) { rect(52f, 150f, 96f, 8f) }
        },
        s("re_arcade", "Arcade machine") {
            cut(PURPLE) { polygon(50f, 14f, 150f, 14f, 144f, 82f, 164f, 112f, 150f, 188f, 50f, 188f, 36f, 112f, 56f, 82f) }
            part(YELLOW) { rect(58f, 22f, 84f, 22f) }
            label("PLAY", 100f, 39f, 17f, INK, "pixel")
            part(0xFF17142A) { rect(64f, 50f, 72f, 46f) }
            fill(LIME) { star(100f, 72f, 15f, 7f, 5) }
            part(PINK) { polygon(48f, 108f, 152f, 108f, 144f, 128f, 56f, 128f) }
            line(INK, 6f) { moveTo(76f, 116f); lineTo(76f, 100f) }
            part(RED) { circle(76f, 99f, 8f) }
            for (x in listOf(108f, 128f)) part(CYAN) { circle(x, 118f, 6f) }
        },
        s("re_skate", "Roller skate") {
            cut(CYAN) { moveTo(58f, 22f); lineTo(112f, 22f); lineTo(114f, 86f); cubicTo(150f, 92f, 182f, 108f, 180f, 138f); lineTo(46f, 138f); cubicTo(42f, 100f, 54f, 60f, 58f, 22f); close() }
            for (k in 0..3) line(WHITE, 5f) { moveTo(74f, 40f + k * 17f); lineTo(104f, 46f + k * 17f) }
            part(ORANGE) { rect(46f, 128f, 134f, 14f) }
            for (x in listOf(70f, 152f)) { cut(PINK) { circle(x, 164f, 22f) }; part(WHITE) { circle(x, 164f, 8f) } }
            cut(YELLOW) { circle(184f, 140f, 9f) }
        },
        s("re_sunset", "Striped sunset") {
            cut(gradient(100f, 20f, 100f, 150f, YELLOW, ORANGE, HOT, PURPLE)) { moveTo(16f, 144f); cubicTo(16f, 32f, 184f, 32f, 184f, 144f); close() }
            for ((y, h) in listOf(94f to 4f, 108f to 6f, 124f to 8f)) fill(INK) { rect(20f, y, 160f, h) }
            for ((i, y) in listOf(154f, 168f, 182f).withIndex()) edged(listOf(CYAN, BLUE, PURPLE)[i], 7f) { moveTo(26f + i * 18f, y); lineTo(174f - i * 18f, y) }
        },
        s("re_retro_word", "Retro banner") {
            for ((i, c) in listOf(PURPLE, HOT, ORANGE, YELLOW).withIndex()) cut(c, i == 0) { roundRect(14f + i * 4f, 52f + i * 8f, 172f - i * 8f, 96f - i * 16f, 48f - i * 8f) }
            word("RETRO", 100f, 115f, 38f, WHITE, "bonum")
        },
    )
}

/** A filled arrow head whose tip is at (x, y), pointing along [degrees] (0 is to the right). */
private fun Painter.head(x: Float, y: Float, degrees: Float, color: Long, size: Float = 30f) = group {
    translate(x, y)
    rotate(degrees)
    cut(color) { polygon(6f, 0f, -size, -size * 0.72f, -size * 0.7f, 0f, -size, size * 0.72f) }
}

internal val arrowStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.ARROWS, "arrow pointer direction")
    listOf(
        s("ar_block", "Block arrow") { cut(HOT) { polygon(14f, 74f, 112f, 74f, 112f, 36f, 188f, 100f, 112f, 164f, 112f, 126f, 14f, 126f) } },
        s("ar_curve", "Curved arrow") {
            edged(YELLOW, 15f) { moveTo(28f, 164f); cubicTo(22f, 60f, 100f, 30f, 152f, 66f) }
            head(172f, 84f, 40f, YELLOW, 46f)
        },
        s("ar_loop", "Loop arrow") {
            edged(CYAN, 12f) { moveTo(14f, 150f); cubicTo(70f, 160f, 128f, 100f, 100f, 62f); cubicTo(72f, 30f, 48f, 92f, 92f, 116f); cubicTo(120f, 132f, 148f, 118f, 164f, 96f) }
            head(182f, 68f, -57f, CYAN, 40f)
        },
        s("ar_double", "Two way arrow") { cut(PURPLE) { polygon(12f, 100f, 62f, 52f, 62f, 80f, 138f, 80f, 138f, 52f, 188f, 100f, 138f, 148f, 138f, 120f, 62f, 120f, 62f, 148f) } },
        s("ar_dashed", "Dashed arrow") {
            val points = (0..40).map { i -> val t = i / 40f; (20f + t * 128f) to (150f - 100f * sin(t * PI.toFloat() * 0.62f)) }
            val path = VPath().dashes(points, 17f, 13f)
            stroke(path, Ink.Solid(WHITE.toInt()), 20f)
            stroke(path, Ink.Solid(HOT.toInt()), 10f)
            head(186f, 54f, 10f, HOT, 40f)
        },
        s("ar_scribble", "Hand drawn arrow") {
            edged(INK, 7f) { moveTo(26f, 40f); cubicTo(90f, 40f, 140f, 72f, 154f, 150f) }
            edged(INK, 7f) { moveTo(118f, 128f); quadTo(144f, 142f, 156f, 164f); quadTo(164f, 138f, 182f, 118f) }
        },
        s("ar_uturn", "U turn arrow") {
            edged(ORANGE, 24f) { moveTo(58f, 170f); lineTo(58f, 92f); cubicTo(58f, 26f, 146f, 26f, 146f, 92f); lineTo(146f, 114f) }
            head(146f, 172f, 90f, ORANGE, 54f)
        },
        s("ar_zigzag", "Zigzag arrow") {
            edged(LIME, 14f) { moveTo(16f, 160f); lineTo(60f, 102f); lineTo(94f, 136f); lineTo(150f, 66f) }
            head(184f, 26f, -49f, LIME, 48f)
        },
        s("ar_spiral", "Spiral arrow") {
            edged(PINK, 10f) {
                for (i in 0..60) {
                    val a = i / 60f * 4.2f * PI.toFloat()
                    val r = 6f + i * 1.05f
                    val x = 94f + r * cos(a)
                    val y = 104f + r * sin(a)
                    if (i == 0) moveTo(x, y) else lineTo(x, y)
                }
            }
            val end = 4.2f * PI.toFloat()
            head(94f + 69f * cos(end) - 5f, 104f + 69f * sin(end) + 8f, end * 180f / PI.toFloat() + 96f, PINK, 32f)
        },
        s("ar_chevrons", "Chevrons") {
            listOf(LILAC, PURPLE, HOT).forEachIndexed { i, c -> cut(c) { polygon(22f + i * 52f, 42f, 56f + i * 52f, 42f, 90f + i * 52f, 100f, 56f + i * 52f, 158f, 22f + i * 52f, 158f, 56f + i * 52f, 100f) } }
        },
        s("ar_this", "This one arrow") {
            word("this one!", 100f, 54f, 32f, WHITE, "comic")
            cut(YELLOW) { polygon(80f, 72f, 120f, 72f, 120f, 122f, 148f, 122f, 100f, 184f, 52f, 122f, 80f, 122f) }
        },
        s("ar_cursor", "Pixel pointer") {
            pixels(
                listOf("#.........", "##........", "#o#.......", "#oo#......", "#ooo#.....", "#oooo#....", "#ooooo#...", "#oooooo#..", "#ooooooo#.", "#oooo#####", "#oo#o#....", "#o#.#o#...", "##..#o#...", "#....#o#..", ".....###.."),
                mapOf('#' to INK, 'o' to WHITE),
            )
        },
    )
}

/** A thick border with a white outer and inner edge; the middle stays clear. */
private fun Painter.ring(color: Long, width: Float, build: VPath.() -> Unit) {
    val path = VPath().apply(build)
    stroke(path, Ink.Solid(INK.toInt()), width + 12f)
    stroke(path, Ink.Solid(WHITE.toInt()), width + 6f)
    stroke(path, Ink.Solid(color.toInt()), width)
}

internal val frameStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.FRAMES, "frame border")
    listOf(
        s("fr_instant", "Instant photo frame") {
            // Four separate sides keep the window clear.
            line(0x33000000, 4f) { roundRect(19f, 11f, 168f, 186f, 3f) }
            fill(WHITE) { rect(16f, 8f, 168f, 18f) }
            fill(WHITE) { rect(16f, 150f, 168f, 44f) }
            fill(WHITE) { rect(16f, 25f, 16f, 126f) }
            fill(WHITE) { rect(168f, 25f, 16f, 126f) }
            line(0xFFB9B4C4, 2f) { rect(32f, 26f, 136f, 124f); rect(16f, 8f, 168f, 186f) }
        },
        s("fr_film", "Film frame") {
            line(0xFF201D2A, 30f) { rect(22f, 22f, 156f, 156f) }
            for (k in 0..7) for (side in 0..1) {
                val a = 18f + k * 22f
                fill(WHITE) { roundRect(a, if (side == 0) 14f else 174f, 10f, 12f, 2f) }
            }
            line(YELLOW, 3f) { rect(37f, 37f, 126f, 126f) }
        },
        s("fr_heart", "Heart frame") { ring(HOT, 18f) { heart(100f, 104f, 84f) } },
        s("fr_circle", "Scalloped frame") {
            for (k in 0 until 18) { val a = k * 2 * PI.toFloat() / 18; cut(PINK) { circle(100f + 78f * cos(a), 100f + 78f * sin(a), 14f) } }
            line(PINK, 18f) { circle(100f, 100f, 76f) }
            line(WHITE, 4f) { circle(100f, 100f, 66f) }
        },
        s("fr_dashed", "Stitched frame") {
            ring(LILAC, 14f) { roundRect(20f, 20f, 160f, 160f, 28f) }
            val inner = listOf(40f to 40f, 160f to 40f, 160f to 160f, 40f to 160f, 40f to 40f)
            val path = VPath().dashes(inner, 14f, 10f)
            stroke(path, Ink.Solid(WHITE.toInt()), 8f)
            stroke(path, Ink.Solid(PURPLE.toInt()), 4f)
        },
        s("fr_browser", "Browser frame") {
            ring(SKY, 10f) { rect(18f, 34f, 164f, 148f) }
            cut(SKY, false) { rect(13f, 14f, 174f, 32f) }
            listOf(RED, YELLOW, GREEN).forEachIndexed { i, c -> part(c) { circle(30f + i * 19f, 30f, 6f) } }
            part(WHITE) { roundRect(92f, 22f, 84f, 16f, 8f) }
        },
        s("fr_star", "Star frame") { ring(YELLOW, 15f) { star(100f, 108f, 90f, 52f, 5) } },
        s("fr_tape", "Taped corners") {
            line(0xFFFFFFFF, 4f) { rect(28f, 28f, 144f, 144f) }
            for ((x, y, a) in listOf(Triple(32f, 32f, -45f), Triple(168f, 32f, 45f), Triple(32f, 168f, 45f), Triple(168f, 168f, -45f))) group {
                translate(x, y); rotate(a)
                fill(0xCCFFE08A) { rect(-34f, -12f, 68f, 24f) }
                for (k in -2..2) line(0x66FFFFFF, 4f) { moveTo(k * 13f - 4f, -12f); lineTo(k * 13f + 4f, 12f) }
            }
        },
        s("fr_corners", "Photo corners") {
            for (sx in listOf(-1f, 1f)) for (sy in listOf(-1f, 1f)) group {
                translate(100f, 100f); scale(sx, sy)
                cut(0xFF2F2A3D) { polygon(86f, 86f, 28f, 86f, 86f, 28f) }
                line(0xFFFFC928, 4f) { moveTo(40f, 80f); lineTo(80f, 40f) }
            }
        },
        s("fr_cloud", "Cloud frame") {
            val spots = listOf(40f to 36f, 80f to 24f, 124f to 26f, 164f to 40f, 172f to 80f, 170f to 124f, 160f to 162f, 120f to 176f, 78f to 174f, 38f to 160f, 28f to 122f, 28f to 76f)
            for ((x, y) in spots) line(INK, 7f) { circle(x, y, 27f) }
            for ((x, y) in spots) fill(WHITE) { circle(x, y, 26f) }
        },
        s("fr_double", "Double line frame") {
            edged(INK, 5f) { rect(18f, 18f, 164f, 164f) }
            edged(INK, 2.5f) { rect(32f, 32f, 136f, 136f) }
            for ((x, y) in listOf(25f to 25f, 175f to 25f, 25f to 175f, 175f to 175f)) cut(YELLOW) { sparkle(x, y, 17f, 0.26f) }
        },
        s("fr_checker", "Checker frame") {
            for (k in 0 until 10) for (j in 0 until 10) if (k == 0 || j == 0 || k == 9 || j == 9) {
                fill(if ((k + j) % 2 == 0) INK else WHITE) { rect(10f + k * 18f, 10f + j * 18f, 18.4f, 18.4f) }
            }
            line(INK, 3f) { rect(10f, 10f, 180f, 180f); rect(28f, 28f, 144f, 144f) }
        },
    )
}

internal val doodleStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.DOODLES, "doodle hand drawn scribble")
    /** A white pen line with a soft dark edge. */
    fun Painter.pen(width: Float = 7f, color: Long = WHITE, build: VPath.() -> Unit) {
        val path = VPath().apply(build)
        stroke(path, Ink.Solid(0x66000000), width + 5f)
        stroke(path, Ink.Solid(color.toInt()), width)
    }
    listOf(
        s("do_underline", "Double underline") {
            pen(9f) { moveTo(14f, 96f); quadTo(96f, 74f, 186f, 90f) }
            pen(7f) { moveTo(40f, 128f); quadTo(106f, 112f, 168f, 120f) }
        },
        s("do_circle", "Circle it") { pen { moveTo(150f, 50f); cubicTo(80f, 16f, 10f, 56f, 16f, 108f); cubicTo(24f, 168f, 150f, 182f, 180f, 120f); cubicTo(204f, 64f, 130f, 26f, 66f, 44f) } },
        s("do_exclaim", "Exclamations") {
            for ((i, x) in listOf(56f, 100f, 144f).withIndex()) {
                pen(13f, YELLOW) { moveTo(x + 14f, 38f + i * 4f); lineTo(x - 4f, 122f) }
                pen(15f, YELLOW) { moveTo(x - 10f, 154f); lineTo(x - 11f, 156f) }
            }
        },
        s("do_rays", "Burst rays") {
            for (k in 0 until 10) { val a = k * PI.toFloat() / 5 + 0.2f; pen(8f) { moveTo(100f + 44f * cos(a), 100f + 44f * sin(a)); lineTo(100f + (if (k % 2 == 0) 90f else 70f) * cos(a), 100f + (if (k % 2 == 0) 90f else 70f) * sin(a)) } }
        },
        s("do_crown", "Doodle crown") {
            pen { moveTo(38f, 142f); lineTo(24f, 62f); lineTo(68f, 100f); lineTo(100f, 40f); lineTo(134f, 100f); lineTo(178f, 60f); lineTo(162f, 142f); close() }
            pen { moveTo(42f, 164f); quadTo(100f, 154f, 160f, 162f) }
        },
        s("do_spiral", "Doodle spiral") {
            pen {
                for (i in 0..90) {
                    val a = i / 90f * 6f * PI.toFloat()
                    val r = 4f + i * 0.88f
                    if (i == 0) moveTo(100f + r, 100f) else lineTo(100f + r * cos(a), 100f + r * sin(a))
                }
            }
        },
        s("do_flower", "Doodle flower") {
            for (k in 0 until 6) group {
                translate(100f, 76f); rotate(k * 60f)
                pen(6f) { moveTo(0f, -15f); cubicTo(-30f, -66f, 30f, -66f, 0f, -15f) }
            }
            pen(6f, YELLOW) { circle(100f, 76f, 12f) }
            pen(6f) { moveTo(100f, 126f); quadTo(92f, 160f, 104f, 190f) }
            pen(6f) { moveTo(99f, 164f); quadTo(124f, 134f, 150f, 146f); quadTo(128f, 172f, 99f, 164f) }
        },
        s("do_bolt", "Doodle bolt") { pen { moveTo(124f, 14f); lineTo(52f, 112f); lineTo(94f, 110f); lineTo(72f, 188f); lineTo(156f, 82f); lineTo(110f, 84f); lineTo(142f, 14f); close() } },
        s("do_smile", "Doodle smile") {
            pen { moveTo(160f, 56f); cubicTo(112f, 4f, 22f, 36f, 22f, 104f); cubicTo(24f, 188f, 176f, 194f, 178f, 102f); quadTo(178f, 76f, 164f, 62f) }
            pen(12f) { moveTo(74f, 76f); lineTo(74f, 88f); moveTo(126f, 76f); lineTo(126f, 88f) }
            pen { moveTo(60f, 122f); quadTo(100f, 164f, 142f, 118f) }
        },
        s("do_wave", "Doodle waves") {
            for (k in 0..2) pen(8f, listOf(CYAN, WHITE, PINK)[k]) { moveTo(16f, 62f + k * 38f); quadTo(37f, 34f + k * 38f, 58f, 62f + k * 38f); quadTo(79f, 90f + k * 38f, 100f, 62f + k * 38f); quadTo(121f, 34f + k * 38f, 142f, 62f + k * 38f); quadTo(163f, 90f + k * 38f, 184f, 62f + k * 38f) }
        },
        s("do_hearts", "Doodle hearts") {
            pen(6f, PINK) { heart(66f, 70f, 40f) }
            pen(5f, PINK) { heart(140f, 108f, 29f) }
            pen(4f, PINK) { heart(84f, 148f, 20f) }
        },
        s("do_music", "Doodle notes") {
            pen { moveTo(58f, 140f); lineTo(58f, 52f); lineTo(136f, 34f); lineTo(136f, 122f) }
            pen { moveTo(58f, 72f); lineTo(136f, 54f) }
            pen(8f) { oval(40f, 144f, 18f, 13f) }
            pen(8f) { oval(118f, 126f, 18f, 13f) }
        },
        s("do_sun", "Doodle sun") {
            pen(7f, YELLOW) { circle(100f, 100f, 38f) }
            for (k in 0 until 9) { val a = k * 2 * PI.toFloat() / 9; pen(7f, YELLOW) { moveTo(100f + 55f * cos(a), 100f + 55f * sin(a)); quadTo(100f + 68f * cos(a + 0.2f), 100f + 68f * sin(a + 0.2f), 100f + 85f * cos(a), 100f + 85f * sin(a)) } }
        },
        s("do_hatch", "Highlight strokes") {
            for (k in 0..5) pen(8f, LIME) { moveTo(20f + k * 26f, 146f); lineTo(56f + k * 26f, 54f) }
        },
    )
}
