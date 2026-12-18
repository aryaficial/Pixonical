package com.mediastudio.image.draw

/* Original internet and social reactions, funny props and cute characters. */

private fun of(category: StickerCategory, tags: String) = { id: String, name: String, draw: Painter.() -> Unit ->
    Sticker(id, name, category, tags = tags, draw = draw)
}

/** A rounded label of one line, sized to the card rather than the text. */
private fun Painter.pill(text: String, fill: Long, color: Long, size: Float, font: String = "archivo", y: Float = 100f) {
    cut(fill) { roundRect(14f, y - 34f, 172f, 68f, 34f) }
    text(text, 100f, y + size * 0.35f, size, Ink.Solid(color.toInt()), font)
}

private fun Painter.card(fill: Long, y: Float = 52f, height: Float = 96f) =
    cut(fill) { roundRect(14f, y, 172f, height, 22f) }

internal val internetStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.INTERNET, "reaction text meme")
    listOf(
        s("in_sus", "Sus eyes") {
            card(YELLOW, 38f, 126f)
            for (x in listOf(66f, 134f)) {
                part(WHITE) { oval(x, 82f, 24f, 22f) }
                fill(INK) { circle(x + 13f, 86f, 10f) }
                line(INK, 7f) { moveTo(x - 27f, 64f); lineTo(x + 27f, 64f) }
            }
            word("SUS", 100f, 150f, 40f, HOT)
        },
        s("in_slay", "Slay") {
            cut(gradient(20f, 50f, 180f, 150f, HOT, PINK, LILAC)) { roundRect(14f, 54f, 172f, 92f, 46f) }
            text("slay", 100f, 122f, 62f, Ink.Solid(-1), "chorus", outline = Ink.Solid(INK.toInt()), outlineWidth = 7f)
            shine(32f, 54f, 18f); shine(166f, 146f, 14f); shine(172f, 52f, 9f)
        },
        s("in_mood", "Mood") { bubble("MOOD", LILAC, WHITE, 44f) },
        s("in_yikes", "Big yikes") {
            cut(ORANGE) { star(100f, 100f, 92f, 72f, 14) }
            word("BIG", 100f, 90f, 32f, WHITE)
            word("YIKES", 100f, 130f, 38f, YELLOW)
        },
        s("in_nocap", "No cap") {
            card(INK)
            cut(RED, false) { moveTo(58f, 84f); cubicTo(62f, 54f, 120f, 54f, 124f, 84f); lineTo(152f, 90f); lineTo(60f, 90f); close() }
            line(WHITE, 7f) { moveTo(54f, 58f); lineTo(146f, 96f) }
            word("NO CAP", 100f, 132f, 30f, WHITE)
        },
        s("in_w", "Big W") {
            cut(gradient(40f, 20f, 160f, 180f, 0xFFFFF3A6, 0xFFFFC928, 0xFFF59E0B)) { moveTo(40f, 24f); lineTo(160f, 24f); cubicTo(162f, 100f, 138f, 124f, 116f, 130f); lineTo(116f, 152f); lineTo(144f, 176f); lineTo(56f, 176f); lineTo(84f, 152f); lineTo(84f, 130f); cubicTo(62f, 124f, 38f, 100f, 40f, 24f); close() }
            word("W", 100f, 96f, 62f, WHITE)
            shine(64f, 46f, 14f)
        },
        s("in_l", "Little L") {
            cut(SILVER) { circle(100f, 100f, 78f) }
            word("L", 100f, 126f, 76f, 0xFF4A5168)
            sweat(160f, 52f)
        },
        s("in_frfr", "For real") {
            cut(LIME) { polygon(18f, 66f, 182f, 46f, 176f, 140f, 24f, 154f) }
            word("FR FR", 100f, 116f, 46f, WHITE)
        },
        s("in_iykyk", "If you know") {
            card(WHITE, 62f, 76f)
            label("if u know", 100f, 94f, 22f, INK, "pixel")
            label("u know ;)", 100f, 122f, 22f, HOT, "pixel")
        },
        s("in_oof", "Oof") { burst("OOF", CYAN, WHITE, 10, 48f) },
        s("in_bruh", "Bruh") {
            cut(WHITE) { moveTo(20f, 48f); lineTo(180f, 48f); lineTo(180f, 134f); lineTo(96f, 134f); lineTo(66f, 170f); lineTo(70f, 134f); lineTo(20f, 134f); close() }
            label("bruh.", 100f, 106f, 46f, INK, "comic")
        },
        s("in_pov", "Point of view") {
            card(INK, 58f, 84f)
            label("POV:", 100f, 102f, 38f, YELLOW, "anton")
            label("it's your day", 100f, 128f, 19f, WHITE, "poppins")
        },
        s("in_seen", "Seen") {
            pill("seen", SKY, INK, 34f, "poppins", 92f)
            for (x in listOf(124f, 146f)) { line(WHITE, 14f) { moveTo(x - 14f, 142f); lineTo(x, 156f); lineTo(x + 28f, 126f) }; line(BLUE, 7f) { moveTo(x - 14f, 142f); lineTo(x, 156f); lineTo(x + 28f, 126f) } }
        },
        s("in_real", "Real stamp") {
            group {
                translate(100f, 100f); rotate(-14f)
                cut(WHITE) { roundRect(-82f, -42f, 164f, 84f, 12f) }
                line(RED, 5f) { roundRect(-72f, -32f, 144f, 64f, 8f) }
                label("SO REAL", 0f, 12f, 33f, RED, "anton")
            }
        },
        s("in_nvm", "Never mind") {
            card(0xFFFFE9C9, 66f, 68f)
            label("nvm", 100f, 114f, 44f, 0xFF7A5B3A, "casual")
            line(0xFF7A5B3A, 5f) { moveTo(50f, 102f); lineTo(150f, 98f) }
        },
        s("in_afk", "Away") {
            cut(0xFF1B1830) { roundRect(16f, 46f, 168f, 108f, 10f) }
            part(PURPLE) { rect(24f, 54f, 152f, 22f) }
            for (k in 0..2) part(listOf(RED, YELLOW, GREEN)[k]) { circle(136f + k * 15f, 65f, 5f) }
            label("> AFK_", 100f, 122f, 34f, LIME, "pixel")
        },
        s("in_delulu", "Daydreaming") {
            cut(gradient(30f, 40f, 170f, 160f, BLUSH, SKY, LILAC)) { moveTo(52f, 152f); cubicTo(10f, 152f, 6f, 100f, 42f, 94f); cubicTo(36f, 48f, 100f, 28f, 120f, 66f); cubicTo(156f, 48f, 190f, 80f, 168f, 104f); cubicTo(198f, 116f, 188f, 154f, 154f, 152f); close() }
            word("delulu", 100f, 122f, 36f, WHITE, "bubble")
            shine(30f, 56f, 12f); shine(172f, 48f, 15f)
        },
        s("in_ratio", "Hot take") {
            card(RED, 54f, 92f)
            word("HOT TAKE", 100f, 112f, 28f, WHITE)
            cut(ORANGE, false) { moveTo(100f, 20f); cubicTo(126f, 38f, 120f, 62f, 100f, 62f); cubicTo(78f, 62f, 76f, 38f, 92f, 32f); cubicTo(92f, 44f, 102f, 44f, 100f, 20f); close() }
        },
        s("in_iconic", "Iconic") {
            cut(gradient(100f, 56f, 100f, 144f, WHITE, SILVER, 0xFF6E7FA8, SILVER, WHITE)) { roundRect(10f, 62f, 180f, 76f, 14f) }
            text("ICONIC", 100f, 118f, 42f, Ink.Solid(-1), "racer", outline = Ink.Solid(INK.toInt()), outlineWidth = 6f)
            shine(26f, 60f, 17f); shine(176f, 138f, 12f)
        },
        s("in_crying", "I'm crying") {
            pill("I'M CRYING", WHITE, BLUE, 25f, y = 90f)
            sweat(52f, 154f); sweat(100f, 164f); sweat(148f, 154f)
        },
    )
}

internal val socialStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.SOCIAL, "social post like comment")
    fun Painter.note(color: Long, build: Painter.() -> Unit) {
        cut(color) { moveTo(34f, 50f); lineTo(166f, 50f); cubicTo(180f, 50f, 188f, 60f, 188f, 74f); lineTo(188f, 112f); cubicTo(188f, 128f, 178f, 136f, 166f, 136f); lineTo(118f, 136f); lineTo(100f, 162f); lineTo(82f, 136f); lineTo(34f, 136f); cubicTo(20f, 136f, 12f, 126f, 12f, 112f); lineTo(12f, 74f); cubicTo(12f, 58f, 22f, 50f, 34f, 50f); close() }
        build()
    }
    listOf(
        s("so_likes", "Likes bubble") {
            note(HOT) { fill(WHITE) { heart(54f, 94f, 24f) }; label("999+", 128f, 108f, 38f, WHITE, "archivo") }
        },
        s("so_thumbs", "Approval bubble") {
            note(BLUE) {
                fill(WHITE) { moveTo(34f, 92f); lineTo(48f, 92f); lineTo(60f, 68f); cubicTo(72f, 64f, 76f, 76f, 70f, 88f); lineTo(86f, 88f); cubicTo(96f, 90f, 92f, 120f, 80f, 120f); lineTo(34f, 120f); close() }
                label("1.2K", 136f, 106f, 34f, WHITE, "archivo")
            }
        },
        s("so_typing", "Typing dots") {
            note(WHITE) { for ((i, x) in listOf(58f, 100f, 142f).withIndex()) part(listOf(0xFFC9CEDB, 0xFF8D94A8, 0xFF565D73)[i]) { circle(x, 94f, 14f) } }
        },
        s("so_follow", "Follow button") {
            pill("+ FOLLOW", PINK, WHITE, 30f)
            shine(170f, 62f, 17f)
        },
        s("so_live", "Live badge") {
            card(RED, 62f, 76f)
            fill(WHITE) { circle(48f, 100f, 12f) }
            line(WHITE, 4f) { circle(48f, 100f, 21f) }
            label("LIVE", 124f, 115f, 42f, WHITE, "archivo")
        },
        s("so_bell", "Notification bell") {
            cut(YELLOW) { moveTo(40f, 142f); cubicTo(60f, 122f, 52f, 60f, 100f, 52f); cubicTo(148f, 60f, 140f, 122f, 160f, 142f); close() }
            cut(YELLOW) { circle(100f, 44f, 9f) }
            cut(ORANGE) { moveTo(82f, 150f); cubicTo(84f, 178f, 116f, 178f, 118f, 150f); close() }
            cut(RED) { circle(150f, 60f, 28f) }
            label("3", 150f, 72f, 34f, WHITE, "archivo")
        },
        s("so_poll", "This or that") {
            card(WHITE, 42f, 120f)
            label("pick one!", 100f, 70f, 20f, INK, "poppins")
            part(PINK) { roundRect(30f, 84f, 140f, 28f, 14f) }
            part(SKY) { roundRect(30f, 120f, 140f, 28f, 14f) }
            label("this", 100f, 105f, 19f, WHITE, "archivo")
            label("that", 100f, 141f, 19f, INK, "archivo")
        },
        s("so_rating", "Five stars") {
            card(INK, 66f, 68f)
            for (k in 0..4) part(YELLOW) { star(42f + k * 29f, 101f, 15f, 7f, 5) }
        },
        s("so_ten", "Ten out of ten") {
            cut(WHITE) { circle(100f, 100f, 76f) }
            line(RED, 7f) { circle(100f, 100f, 62f) }
            label("10/10", 100f, 114f, 38f, RED, "anton")
        },
        s("so_pinned", "Pinned") {
            pill("pinned", CYAN, INK, 32f, "poppins", 112f)
            cut(RED) { circle(100f, 50f, 20f) }
            line(INK, 6f) { moveTo(100f, 70f); lineTo(100f, 88f) }
        },
        s("so_reply", "Reply") {
            cut(LILAC) { moveTo(18f, 96f); lineTo(76f, 42f); lineTo(76f, 74f); cubicTo(150f, 72f, 186f, 108f, 184f, 164f); cubicTo(160f, 126f, 130f, 118f, 76f, 120f); lineTo(76f, 150f); close() }
            label("reply", 106f, 106f, 20f, INK, "archivo")
        },
        s("so_new_post", "New post") {
            cut(gradient(30f, 50f, 170f, 150f, PURPLE, HOT, ORANGE)) { roundRect(22f, 44f, 156f, 112f, 26f) }
            word("NEW", 100f, 96f, 38f, WHITE)
            word("POST!", 100f, 136f, 32f, YELLOW)
        },
        s("so_save", "Save this") {
            cut(YELLOW) { polygon(62f, 20f, 138f, 20f, 138f, 134f, 100f, 108f, 62f, 134f) }
            pill("save this", INK, WHITE, 28f, "poppins", 150f)
        },
        s("so_tap", "Tap here") {
            line(WHITE, 12f) { circle(86f, 66f, 34f) }
            line(HOT, 6f) { circle(86f, 66f, 34f) }
            cut(0xFFFFD9B8) { moveTo(76f, 70f); cubicTo(76f, 56f, 98f, 56f, 98f, 70f); lineTo(98f, 100f); cubicTo(130f, 96f, 150f, 110f, 144f, 140f); lineTo(136f, 168f); lineTo(88f, 168f); lineTo(58f, 124f); cubicTo(56f, 108f, 72f, 108f, 76f, 118f); close() }
        },
    )
}

internal val funnyStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.FUNNY, "funny prop face overlay")
    listOf(
        s("fu_googly", "Googly eyes") {
            for ((x, px) in listOf(58f to 70f, 142f to 132f)) {
                cut(WHITE) { circle(x, 100f, 38f) }
                fill(INK) { circle(px, if (x < 100) 114f else 90f, 17f) }
                fill(WHITE) { circle(px + 6f, if (x < 100) 108f else 84f, 5f) }
            }
        },
        s("fu_moustache", "Moustache") {
            cut(0xFF4A2F22) { moveTo(100f, 92f); cubicTo(122f, 70f, 150f, 84f, 160f, 104f); cubicTo(170f, 120f, 188f, 112f, 188f, 90f); cubicTo(200f, 134f, 150f, 152f, 100f, 112f); cubicTo(50f, 152f, 0f, 134f, 12f, 90f); cubicTo(12f, 112f, 30f, 120f, 40f, 104f); cubicTo(50f, 84f, 78f, 70f, 100f, 92f); close() }
        },
        s("fu_pixel_shades", "Pixel shades") {
            cut(INK) { polygon(8f, 74f, 192f, 74f, 192f, 92f, 180f, 92f, 180f, 110f, 164f, 110f, 164f, 124f, 120f, 124f, 120f, 110f, 108f, 110f, 108f, 92f, 92f, 92f, 92f, 110f, 80f, 110f, 80f, 124f, 36f, 124f, 36f, 110f, 20f, 110f, 20f, 92f, 8f, 92f) }
            for (x in listOf(34f, 134f)) { fill(WHITE) { rect(x, 82f, 10f, 10f) }; fill(WHITE) { rect(x + 12f, 94f, 10f, 10f) } }
        },
        s("fu_monocle", "Monocle") {
            line(WHITE, 12f) { moveTo(138f, 112f); quadTo(170f, 150f, 120f, 182f) }
            line(0xFFC9962C, 5f) { moveTo(138f, 112f); quadTo(170f, 150f, 120f, 182f) }
            line(WHITE, 28f) { circle(94f, 78f, 56f) }
            line(INK, 20f) { circle(94f, 78f, 56f) }
            line(0xFFFFC928, 12f) { circle(94f, 78f, 56f) }
            fill(0x449FDCFF) { circle(94f, 78f, 50f) }
            line(WHITE, 7f) { moveTo(62f, 68f); quadTo(68f, 46f, 90f, 40f) }
        },
        s("fu_clown_nose", "Clown nose") {
            cut(glow(80f, 76f, 90f, 0xFFFF8A8A, RED, 0xFFB00020)) { circle(100f, 100f, 66f) }
            fill(0xCCFFFFFF) { oval(76f, 74f, 18f, 12f) }
        },
        s("fu_party_hat", "Party hat") {
            cut(PURPLE) { polygon(44f, 166f, 100f, 34f, 156f, 166f) }
            group {
                clip(VPath().polygon(44f, 166f, 100f, 34f, 156f, 166f))
                for (k in 0..3) line(YELLOW, 11f) { moveTo(20f, 90f + k * 32f); lineTo(180f, 54f + k * 32f) }
            }
            cut(PINK) { star(100f, 32f, 24f, 14f, 9) }
        },
        s("fu_anger", "Anger mark") {
            for (a in 0..3) group {
                translate(100f, 100f); rotate(a * 90f)
                line(WHITE, 34f) { moveTo(18f, 72f); quadTo(16f, 16f, 72f, 18f) }
                line(RED, 20f) { moveTo(18f, 72f); quadTo(16f, 16f, 72f, 18f) }
            }
        },
        s("fu_sweat", "Giant sweat drop") {
            cut(gradient(60f, 20f, 140f, 180f, 0xFFDDF4FF, 0xFF6EC6FF)) { moveTo(100f, 16f); cubicTo(160f, 90f, 168f, 128f, 150f, 154f); cubicTo(122f, 192f, 78f, 192f, 50f, 154f); cubicTo(32f, 128f, 40f, 90f, 100f, 16f); close() }
            line(WHITE, 10f) { moveTo(68f, 114f); quadTo(58f, 146f, 82f, 160f) }
        },
        s("fu_tears", "Anime tears") {
            for (side in listOf(-1f, 1f)) cut(0xFF8FD3FF) {
                moveTo(100f + side * 26f, 30f); cubicTo(100f + side * 44f, 70f, 100f + side * 88f, 100f, 100f + side * 84f, 178f)
                quadTo(100f + side * 66f, 166f, 100f + side * 48f, 178f); cubicTo(100f + side * 52f, 118f, 100f + side * 22f, 86f, 100f + side * 18f, 36f); close()
            }
        },
        s("fu_blush", "Blush marks") {
            for (x in listOf(52f, 148f)) {
                fill(0x99FF6F9F) { oval(x, 100f, 42f, 25f) }
                for (k in -1..1) line(0xFFE2336B, 5f) { moveTo(x + k * 17f - 6f, 112f); lineTo(x + k * 17f + 6f, 90f) }
            }
        },
        s("fu_dizzy", "Seeing stars") {
            line(WHITE, 12f) { oval(100f, 100f, 78f, 30f) }
            line(PURPLE, 5f) { oval(100f, 100f, 78f, 30f) }
            cut(YELLOW) { star(28f, 92f, 25f, 12f, 5) }
            cut(CYAN) { star(110f, 130f, 22f, 10f, 5) }
            cut(PINK) { star(160f, 74f, 27f, 13f, 5) }
        },
        s("fu_nerd", "Nerd glasses") {
            for (x in listOf(54f, 146f)) {
                line(WHITE, 24f) { roundRect(x - 36f, 70f, 72f, 62f, 20f) }
                fill(0x559FDCFF) { roundRect(x - 36f, 70f, 72f, 62f, 20f) }
                line(INK, 12f) { roundRect(x - 36f, 70f, 72f, 62f, 20f) }
            }
            line(INK, 9f) { moveTo(88f, 92f); quadTo(100f, 82f, 112f, 92f) }
            part(WHITE) { roundRect(91f, 78f, 18f, 22f, 3f) }
        },
        s("fu_surprise", "Surprise marks") {
            for ((x, tilt) in listOf(54f to -16f, 100f to 0f, 146f to 16f)) group {
                translate(x, 100f); rotate(tilt)
                cut(YELLOW) { polygon(-14f, -68f, 14f, -68f, 7f, 22f, -7f, 22f) }
                cut(YELLOW) { circle(0f, 52f, 13f) }
            }
        },
        s("fu_grin", "Cheeky grin") {
            cut(WHITE) { moveTo(16f, 76f); quadTo(100f, 100f, 184f, 76f); cubicTo(170f, 168f, 30f, 168f, 16f, 76f); close() }
            line(INK, 4f) { moveTo(28f, 112f); quadTo(100f, 134f, 172f, 112f) }
            for (x in listOf(52f, 76f, 100f, 124f, 148f)) line(INK, 3.5f) { moveTo(x, 87f); lineTo(x, 142f) }
            fill(YELLOW) { polygon(79f, 89f, 97f, 90f, 97f, 121f, 79f, 118f) }
        },
        s("fu_tongue", "Cheeky tongue") {
            cut(0xFF8E2547) { moveTo(24f, 62f); quadTo(100f, 78f, 176f, 62f); cubicTo(166f, 126f, 34f, 126f, 24f, 62f); close() }
            cut(0xFFFF7E9D) { moveTo(62f, 98f); quadTo(100f, 86f, 138f, 98f); cubicTo(148f, 192f, 52f, 192f, 62f, 98f); close() }
            line(0xFFD9526F, 6f) { moveTo(100f, 106f); lineTo(100f, 142f) }
        },
        s("fu_horns", "Little horns") {
            for (side in listOf(-1f, 1f)) cut(gradient(100f, 40f, 100f, 160f, 0xFFFF7A7A, RED, 0xFF9E0F28)) {
                moveTo(100f + side * 22f, 150f); cubicTo(100f + side * 18f, 96f, 100f + side * 48f, 62f, 100f + side * 84f, 44f)
                cubicTo(100f + side * 70f, 80f, 100f + side * 80f, 118f, 100f + side * 66f, 150f); close()
            }
        },
    )
}

private fun Painter.sweat(x: Float, y: Float) = cut(0xFF7CCBFF) {
    moveTo(x, y - 18f); cubicTo(x + 15f, y + 3f, x + 13f, y + 15f, x, y + 15f); cubicTo(x - 13f, y + 15f, x - 15f, y + 3f, x, y - 18f); close()
}

internal val cuteStickers: List<Sticker> by lazy {
    val s = of(StickerCategory.CUTE, "cute kawaii friend")
    listOf(
        s("cu_boba", "Boba buddy") {
            line(WHITE, 24f) { moveTo(116f, 60f); lineTo(134f, 10f) }
            line(HOT, 11f) { moveTo(116f, 60f); lineTo(134f, 10f) }
            cut(0xFFE8C39E) { polygon(48f, 62f, 152f, 62f, 138f, 182f, 62f, 182f) }
            cut(0xFFFFF4E6) { roundRect(40f, 46f, 120f, 22f, 11f) }
            face(100f, 110f, 34f)
            for ((x, y) in listOf(76f to 164f, 96f to 170f, 118f to 163f, 86f to 150f, 126f to 148f)) fill(INK) { circle(x, y, 8f) }
        },
        s("cu_toast", "Happy toast") {
            cut(0xFFD9944E) { moveTo(40f, 176f); lineTo(40f, 90f); cubicTo(4f, 76f, 22f, 28f, 62f, 34f); cubicTo(80f, 18f, 120f, 18f, 138f, 34f); cubicTo(178f, 28f, 196f, 76f, 160f, 90f); lineTo(160f, 176f); close() }
            fill(0xFFFFE3B0) { moveTo(52f, 164f); lineTo(52f, 82f); cubicTo(28f, 70f, 40f, 40f, 68f, 48f); cubicTo(84f, 32f, 116f, 32f, 132f, 48f); cubicTo(160f, 40f, 172f, 70f, 148f, 82f); lineTo(148f, 164f); close() }
            part(YELLOW) { roundRect(82f, 56f, 38f, 28f, 6f) }
            face(100f, 120f, 36f)
        },
        s("cu_milk", "Milk carton") {
            cut(WHITE) { polygon(52f, 64f, 78f, 28f, 122f, 28f, 148f, 64f, 148f, 180f, 52f, 180f) }
            part(SKY) { rect(52f, 64f, 96f, 38f) }
            part(WHITE) { rect(78f, 20f, 44f, 12f) }
            label("MILK", 100f, 91f, 24f, BLUE, "archivo")
            face(100f, 136f, 32f, true)
        },
        s("cu_berry", "Strawberry pal") {
            cut(gradient(60f, 50f, 140f, 180f, 0xFFFF7A8A, RED)) { moveTo(100f, 184f); cubicTo(50f, 160f, 20f, 112f, 30f, 74f); cubicTo(44f, 40f, 84f, 50f, 100f, 60f); cubicTo(116f, 50f, 156f, 40f, 170f, 74f); cubicTo(180f, 112f, 150f, 160f, 100f, 184f); close() }
            cut(GREEN) { moveTo(100f, 62f); lineTo(56f, 44f); lineTo(84f, 42f); lineTo(76f, 18f); lineTo(100f, 36f); lineTo(124f, 18f); lineTo(116f, 42f); lineTo(144f, 44f); close() }
            for ((x, y) in listOf(52f to 84f, 148f to 84f, 66f to 140f, 134f to 140f, 100f to 160f, 100f to 80f)) fill(YELLOW) { oval(x, y, 3.5f, 5f) }
            face(100f, 114f, 34f)
        },
        s("cu_ghost", "Shy ghost") {
            cut(WHITE) { moveTo(38f, 178f); lineTo(38f, 90f); cubicTo(38f, 6f, 162f, 6f, 162f, 90f); lineTo(162f, 178f); quadTo(146f, 154f, 130f, 176f); quadTo(115f, 154f, 100f, 176f); quadTo(85f, 154f, 70f, 176f); quadTo(54f, 154f, 38f, 178f); close() }
            for (x in listOf(76f, 124f)) fill(INK) { oval(x, 88f, 9f, 13f) }
            part(0xFF8E2547) { oval(100f, 118f, 8f, 10f) }
            for (x in listOf(60f, 140f)) fill(0x99FF8FB0) { oval(x, 112f, 13f, 8f) }
        },
        s("cu_avocado", "Avocado") {
            cut(0xFF4E8F34) { moveTo(100f, 14f); cubicTo(132f, 16f, 140f, 56f, 154f, 90f); cubicTo(190f, 160f, 142f, 188f, 100f, 188f); cubicTo(58f, 188f, 10f, 160f, 46f, 90f); cubicTo(60f, 56f, 68f, 16f, 100f, 14f); close() }
            fill(0xFFDDEE8C) { moveTo(100f, 30f); cubicTo(122f, 32f, 128f, 64f, 142f, 98f); cubicTo(170f, 152f, 134f, 174f, 100f, 174f); cubicTo(66f, 174f, 30f, 152f, 58f, 98f); cubicTo(72f, 64f, 78f, 32f, 100f, 30f); close() }
            part(0xFF8A5A34) { circle(100f, 132f, 30f) }
            face(100f, 80f, 28f)
            face(100f, 134f, 18f)
        },
        s("cu_onigiri", "Rice ball") {
            cut(WHITE) { moveTo(100f, 22f); cubicTo(128f, 22f, 186f, 124f, 178f, 152f); cubicTo(170f, 184f, 30f, 184f, 22f, 152f); cubicTo(14f, 124f, 72f, 22f, 100f, 22f); close() }
            part(0xFF2E3A33) { roundRect(70f, 134f, 60f, 44f, 4f) }
            face(100f, 98f, 34f)
        },
        s("cu_frog", "Frog friend") {
            for (x in listOf(58f, 142f)) cut(0xFF83D65A) { circle(x, 60f, 32f) }
            cut(0xFF83D65A) { oval(100f, 116f, 82f, 62f) }
            for (x in listOf(58f, 142f)) { part(WHITE) { circle(x, 58f, 19f) }; fill(INK) { circle(x, 60f, 11f) }; fill(WHITE) { circle(x + 4f, 55f, 4f) } }
            line(INK, 5f) { moveTo(58f, 118f); quadTo(100f, 150f, 142f, 118f) }
            for (x in listOf(46f, 154f)) fill(0x99FF8FB0) { oval(x, 126f, 14f, 9f) }
        },
        s("cu_cactus", "Potted cactus") {
            cut(0xFF5FBF74) { moveTo(76f, 132f); lineTo(76f, 110f); cubicTo(30f, 114f, 28f, 62f, 50f, 62f); cubicTo(70f, 62f, 56f, 90f, 76f, 88f); lineTo(76f, 46f); cubicTo(76f, 12f, 124f, 12f, 124f, 46f); lineTo(124f, 72f); cubicTo(144f, 74f, 130f, 46f, 150f, 46f); cubicTo(172f, 46f, 170f, 98f, 124f, 96f); lineTo(124f, 132f); close() }
            cut(ORANGE) { polygon(58f, 130f, 142f, 130f, 128f, 182f, 72f, 182f) }
            cut(PINK) { star(100f, 24f, 17f, 9f, 7) }
            face(100f, 74f, 22f)
        },
        s("cu_sleep_moon", "Dozing moon") {
            cut(gradient(40f, 30f, 150f, 170f, 0xFFFFF5B8, 0xFFFFCF4D)) { moveTo(124f, 18f); cubicTo(52f, 22f, 18f, 76f, 28f, 122f); cubicTo(44f, 188f, 130f, 200f, 174f, 140f); cubicTo(112f, 158f, 68f, 76f, 124f, 18f); close() }
            line(INK, 5f) { moveTo(52f, 100f); quadTo(62f, 110f, 74f, 102f) }
            line(INK, 4f) { moveTo(76f, 134f); quadTo(86f, 142f, 94f, 134f) }
            word("z", 142f, 74f, 30f, WHITE); word("z", 166f, 46f, 22f, WHITE)
        },
        s("cu_egg", "Egg friend") {
            cut(WHITE) { moveTo(44f, 54f); cubicTo(90f, 8f, 140f, 36f, 148f, 62f); cubicTo(196f, 84f, 188f, 150f, 146f, 154f); cubicTo(124f, 190f, 60f, 186f, 50f, 152f); cubicTo(6f, 142f, 10f, 80f, 44f, 54f); close() }
            cut(YELLOW, false) { circle(100f, 104f, 42f) }
            face(100f, 108f, 30f)
        },
        s("cu_heart_pal", "Hugging heart") {
            cut(PINK) { heart(100f, 100f, 76f) }
            face(100f, 90f, 36f)
            line(WHITE, 20f) { moveTo(38f, 108f); quadTo(14f, 130f, 36f, 150f); moveTo(162f, 108f); quadTo(186f, 130f, 164f, 150f) }
            line(HOT, 9f) { moveTo(38f, 108f); quadTo(14f, 130f, 36f, 150f); moveTo(162f, 108f); quadTo(186f, 130f, 164f, 150f) }
        },
    )
}
