package com.mediastudio.image.draw

/*
 * Original cat and dog reaction stickers. Every animal is drawn here from simple shapes; none of
 * them copies a photograph, a character or a published meme picture, and the captions are our own.
 */

private enum class Eyes { ROUND, HUGE, LID, HAPPY, CLOSED, ANGRY, HEARTS, TEARS, SHADES, SPECS, SPIRAL, SPARKLE, SIDE, CROSSED, BEG }

private enum class Mouth { CAT, OPEN, SMIRK, FROWN, HISS, TONGUE, GRIN, FLAT, O, PANT, WOBBLE }

private enum class Markings { PLAIN, TABBY, TUXEDO, PATCHES, MASK, BLAZE, SPOTS, WRINKLES }

private class Coat(val base: Long, val mark: Long, val muzzle: Long, val markings: Markings = Markings.PLAIN)

private val GINGER = Coat(0xFFFFB45C, 0xFFE07B22, 0xFFFFE6C4, Markings.TABBY)
private val GREY_TABBY = Coat(0xFFB9C0CF, 0xFF6F778C, 0xFFEDF0F6, Markings.TABBY)
private val CREAM = Coat(0xFFFFE9C9, 0xFFE9BE86, 0xFFFFF8EC)
private val SNOW = Coat(0xFFFDFDFF, 0xFFDCE2F0, 0xFFFFFFFF)
private val TUXEDO = Coat(0xFF3C3A4D, 0xFFFFFFFF, 0xFFFFFFFF, Markings.TUXEDO)
private val CALICO = Coat(0xFFFFF4E6, 0xFFF08A32, 0xFFFFFFFF, Markings.PATCHES)
private val SIAMESE = Coat(0xFFF6E3CB, 0xFF8A6154, 0xFFA97F6D, Markings.MASK)
private val VOID = Coat(0xFF2A2638, 0xFF4A4460, 0xFF3A354B)

private val GOLDEN = Coat(0xFFF6C16B, 0xFFC9842F, 0xFFFFE9C4)
private val CHOCOLATE = Coat(0xFF9C6644, 0xFF6B3F26, 0xFFE2BC98, Markings.BLAZE)
private val CORGI = Coat(0xFFF29A45, 0xFFD2761F, 0xFFFFFFFF, Markings.BLAZE)
private val HUSKY = Coat(0xFF8C96AD, 0xFF596077, 0xFFFFFFFF, Markings.MASK)
private val DALMATIAN = Coat(0xFFFDFDFF, 0xFF33303F, 0xFFFFFFFF, Markings.SPOTS)
private val PUG = Coat(0xFFEBCB9C, 0xFF5B463F, 0xFF6D544B, Markings.WRINKLES)
private val SHIBA = Coat(0xFFEFA45A, 0xFFC97C32, 0xFFFFF1DC, Markings.MASK)
private val BEAGLE = Coat(0xFFFFFFFF, 0xFFB9743C, 0xFFFFFFFF, Markings.PATCHES)

private const val NOSE_PINK = 0xFFFF8FB0
private const val TONGUE_PINK = 0xFFFF7E9D
private const val GOLD = 0xFFFFC928

/** Where the eyes sit relative to the head centre. */
private const val EYE_X = 26f
private const val EYE_Y = -6f

private fun Painter.eyes(cx: Float, cy: Float, kind: Eyes, dark: Boolean) {
    val y = cy + EYE_Y
    val rim = if (dark) GOLD else INK
    for (side in listOf(-1f, 1f)) {
        val x = cx + side * EYE_X
        when (kind) {
            Eyes.ROUND -> {
                if (dark) part(GOLD) { circle(x, y, 13f) }
                fill(INK) { oval(x, y, 7.5f, 10f) }
                fill(WHITE) { circle(x + 2.5f, y - 4f, 3f) }
            }
            Eyes.HUGE -> {
                part(if (dark) GOLD else WHITE) { circle(x, y, 18f) }
                fill(INK) { circle(x, y + 1f, 12.5f) }
                fill(WHITE) { circle(x + 4.5f, y - 4f, 4.5f) }
                fill(WHITE) { circle(x - 4f, y + 6f, 2f) }
            }
            Eyes.LID -> {
                part(if (dark) GOLD else WHITE) {
                    moveTo(x - 14f, y - 1f); lineTo(x + 14f, y - 1f); cubicTo(x + 14f, y + 15f, x - 14f, y + 15f, x - 14f, y - 1f); close()
                }
                fill(INK) { oval(x + 2f, y + 4f, 5f, 5.5f) }
                line(rim, 5f) { moveTo(x - 16f, y - 2f); lineTo(x + 16f, y - 2f) }
            }
            Eyes.HAPPY -> line(rim, 6f) { moveTo(x - 12f, y + 4f); quadTo(x, y - 13f, x + 12f, y + 4f) }
            Eyes.CLOSED -> line(rim, 5f) { moveTo(x - 12f, y - 1f); quadTo(x, y + 10f, x + 12f, y - 1f) }
            Eyes.ANGRY -> {
                if (dark) part(GOLD) { circle(x, y + 3f, 10f) }
                fill(INK) { circle(x, y + 3f, 6.5f) }
                line(rim, 6f) { moveTo(x + side * 14f, y - 16f); lineTo(x - side * 12f, y - 5f) }
            }
            Eyes.HEARTS -> part(HOT) { heart(x, y + 2f, 16f) }
            Eyes.TEARS -> {
                part(if (dark) GOLD else WHITE) { circle(x, y, 15f) }
                fill(INK) { circle(x, y - 1f, 10f) }
                fill(WHITE) { circle(x + 3f, y - 5f, 4f) }
                fill(0xFF9FDCFF) { oval(x - 1f, y + 7f, 8f, 3.5f) }
                part(0xFF7CCBFF) {
                    moveTo(x + side * 4f, y + 15f); cubicTo(x + side * 19f, y + 36f, x + side * 15f, y + 50f, x + side * 6f, y + 49f)
                    cubicTo(x - side * 5f, y + 47f, x - side * 3f, y + 32f, x + side * 4f, y + 15f); close()
                }
            }
            Eyes.SPECS -> {
                fill(INK) { circle(x, y, 5.5f) }
                line(rim, 4f) { circle(x, y, 17f) }
            }
            Eyes.SPIRAL -> line(rim, 3.5f) {
                moveTo(x, y); quadTo(x + 7f, y - 3f, x + 4f, y + 5f); quadTo(x - 6f, y + 11f, x - 8f, y - 1f)
                quadTo(x - 6f, y - 14f, x + 6f, y - 11f); quadTo(x + 17f, y - 3f, x + 11f, y + 10f)
            }
            Eyes.SPARKLE -> {
                part(INK) { circle(x, y, 15f) }
                fill(WHITE) { sparkle(x + 3f, y - 3f, 10f, 0.24f) }
                fill(WHITE) { circle(x - 6f, y + 6f, 3f) }
            }
            Eyes.SIDE -> {
                part(if (dark) GOLD else WHITE) { oval(x, y, 15f, 11f) }
                fill(INK) { circle(x + 7f, y + 1f, 6.5f) }
                line(rim, 4f) { moveTo(x - 15f, y - 12f); lineTo(x + 15f, y - 12f + if (side > 0) -5f else 0f) }
            }
            Eyes.CROSSED -> {
                part(WHITE) { circle(x, y, 14f) }
                fill(INK) { circle(x - side * 6f, y + if (side > 0) -4f else 5f, 5.5f) }
            }
            Eyes.BEG -> {
                part(INK) { oval(x, y + 2f, 11f, 13f) }
                fill(WHITE) { circle(x + 3f, y - 3f, 4.5f) }
                fill(WHITE) { circle(x - 3f, y + 8f, 2.5f) }
                line(rim, 4.5f) { moveTo(x - side * 12f, y - 22f); quadTo(x, y - 20f, x + side * 11f, y - 13f) }
            }
            Eyes.SHADES -> Unit
        }
    }
    if (kind == Eyes.SPECS) line(rim, 4f) { moveTo(cx - 9f, y); quadTo(cx, y - 7f, cx + 9f, y) }
    if (kind == Eyes.SHADES) {
        part(INK) {
            moveTo(cx - 54f, y - 13f); lineTo(cx + 54f, y - 13f); lineTo(cx + 50f, y)
            cubicTo(cx + 46f, y + 24f, cx + 12f, y + 24f, cx + 8f, y); lineTo(cx - 8f, y)
            cubicTo(cx - 12f, y + 24f, cx - 46f, y + 24f, cx - 50f, y); close()
        }
        line(0xCCFFFFFF, 4f) { moveTo(cx - 42f, y - 5f); lineTo(cx - 30f, y + 10f) }
        line(0xCCFFFFFF, 4f) { moveTo(cx + 20f, y - 5f); lineTo(cx + 32f, y + 10f) }
    }
}

/** The mouth, hanging from the point under the nose at (x, y). */
private fun Painter.mouth(x: Float, y: Float, kind: Mouth, color: Long) {
    when (kind) {
        Mouth.CAT -> line(color, 4f) {
            moveTo(x - 15f, y + 6f); quadTo(x - 8f, y + 15f, x, y + 5f); quadTo(x + 8f, y + 15f, x + 15f, y + 6f)
        }
        Mouth.OPEN -> {
            part(0xFF8E2547) {
                moveTo(x - 15f, y + 4f); quadTo(x, y + 1f, x + 15f, y + 4f)
                cubicTo(x + 14f, y + 32f, x - 14f, y + 32f, x - 15f, y + 4f); close()
            }
            fill(TONGUE_PINK) { oval(x, y + 20f, 8f, 5f) }
        }
        Mouth.SMIRK -> line(color, 4.5f) { moveTo(x - 14f, y + 11f); quadTo(x + 4f, y + 16f, x + 19f, y + 1f) }
        Mouth.FROWN -> line(color, 4.5f) { moveTo(x - 14f, y + 15f); quadTo(x, y + 2f, x + 14f, y + 15f) }
        Mouth.HISS -> {
            part(0xFF8E2547) { moveTo(x - 20f, y + 7f); quadTo(x, y - 1f, x + 20f, y + 7f); quadTo(x + 12f, y + 28f, x, y + 28f); quadTo(x - 12f, y + 28f, x - 20f, y + 7f); close() }
            for (s in listOf(-1f, 1f)) fill(WHITE) { polygon(x + s * 14f, y + 6f, x + s * 6f, y + 4f, x + s * 10f, y + 16f) }
        }
        Mouth.TONGUE -> {
            part(TONGUE_PINK) { moveTo(x - 8f, y + 9f); lineTo(x + 8f, y + 9f); cubicTo(x + 11f, y + 27f, x - 11f, y + 27f, x - 8f, y + 9f); close() }
            line(color, 4f) { moveTo(x - 15f, y + 6f); quadTo(x - 8f, y + 14f, x, y + 6f); quadTo(x + 8f, y + 14f, x + 15f, y + 6f) }
        }
        Mouth.GRIN -> {
            part(WHITE) { moveTo(x - 24f, y + 5f); quadTo(x, y + 10f, x + 24f, y + 5f); cubicTo(x + 18f, y + 28f, x - 18f, y + 28f, x - 24f, y + 5f); close() }
            line(INK, 2.5f) { moveTo(x - 18f, y + 15f); quadTo(x, y + 20f, x + 18f, y + 15f) }
        }
        Mouth.FLAT -> line(color, 4.5f) { moveTo(x - 13f, y + 10f); lineTo(x + 13f, y + 10f) }
        Mouth.O -> part(0xFF8E2547) { oval(x, y + 14f, 7.5f, 10f) }
        Mouth.PANT -> {
            part(0xFF8E2547) { moveTo(x - 19f, y + 5f); quadTo(x, y + 9f, x + 19f, y + 5f); cubicTo(x + 16f, y + 26f, x - 16f, y + 26f, x - 19f, y + 5f); close() }
            part(TONGUE_PINK) { moveTo(x - 10f, y + 15f); quadTo(x, y + 12f, x + 10f, y + 15f); cubicTo(x + 13f, y + 38f, x - 13f, y + 38f, x - 10f, y + 15f); close() }
            line(0xFFD9526F, 2.5f) { moveTo(x, y + 18f); lineTo(x, y + 27f) }
        }
        Mouth.WOBBLE -> line(color, 4f) {
            moveTo(x - 18f, y + 12f); quadTo(x - 12f, y + 4f, x - 6f, y + 12f); quadTo(x, y + 19f, x + 6f, y + 12f)
            quadTo(x + 12f, y + 4f, x + 18f, y + 12f)
        }
    }
}

private fun VPath.catHead(cx: Float, cy: Float): VPath {
    moveTo(cx - 62f, cy - 6f)
    cubicTo(cx - 64f, cy - 30f, cx - 62f, cy - 50f, cx - 56f, cy - 70f)
    quadTo(cx - 53f, cy - 77f, cx - 46f, cy - 72f)
    cubicTo(cx - 36f, cy - 65f, cx - 28f, cy - 56f, cx - 22f, cy - 49f)
    quadTo(cx, cy - 55f, cx + 22f, cy - 49f)
    cubicTo(cx + 28f, cy - 56f, cx + 36f, cy - 65f, cx + 46f, cy - 72f)
    quadTo(cx + 53f, cy - 77f, cx + 56f, cy - 70f)
    cubicTo(cx + 62f, cy - 50f, cx + 64f, cy - 30f, cx + 62f, cy - 6f)
    cubicTo(cx + 78f, cy + 26f, cx + 56f, cy + 56f, cx, cy + 56f)
    cubicTo(cx - 56f, cy + 56f, cx - 78f, cy + 26f, cx - 62f, cy - 6f)
    return close()
}

/** A cat's head centred on (cx, cy), about 150 wide and 135 tall. */
private fun Painter.cat(coat: Coat, eyes: Eyes, mouth: Mouth, cx: Float = 100f, cy: Float = 92f) {
    val dark = coat === VOID || coat === TUXEDO
    cut(coat.base) { catHead(cx, cy) }
    group {
        clip(VPath().catHead(cx, cy))
        when (coat.markings) {
            Markings.TABBY -> {
                for (k in -1..1) line(coat.mark, 7f) { moveTo(cx + k * 15f, cy - 54f); lineTo(cx + k * 11f, cy - 32f + 5f * kotlin.math.abs(k)) }
                for (s in listOf(-1f, 1f)) for (k in 0..1) line(coat.mark, 6f) { moveTo(cx + s * 72f, cy + 2f + k * 16f); lineTo(cx + s * 50f, cy + 7f + k * 14f) }
                fill(coat.muzzle) { oval(cx, cy + 30f, 30f, 22f) }
            }
            Markings.TUXEDO -> fill(coat.muzzle) { moveTo(cx, cy - 30f); cubicTo(cx + 10f, cy + 4f, cx + 48f, cy + 14f, cx + 40f, cy + 60f); lineTo(cx - 40f, cy + 60f); cubicTo(cx - 48f, cy + 14f, cx - 10f, cy + 4f, cx, cy - 30f); close() }
            Markings.PATCHES -> {
                fill(coat.mark) { oval(cx - 42f, cy - 40f, 36f, 40f) }
                fill(0xFF4A4158) { oval(cx + 46f, cy - 36f, 30f, 36f) }
                fill(coat.mark) { oval(cx + 58f, cy + 26f, 20f, 24f) }
            }
            Markings.MASK -> {
                fill(coat.mark) { oval(cx, cy + 8f, 44f, 36f) }
                for (s in listOf(-1f, 1f)) fill(coat.mark) { polygon(cx + s * 70f, cy - 80f, cx + s * 20f, cy - 56f, cx + s * 66f, cy - 30f) }
            }
            else -> if (coat !== VOID) fill(coat.muzzle) { oval(cx, cy + 30f, 30f, 22f) }
        }
    }
    line(INK, 3.5f) { catHead(cx, cy) }
    for (s in listOf(-1f, 1f)) {
        fill(NOSE_PINK) { polygon(cx + s * 52f, cy - 62f, cx + s * 32f, cy - 50f, cx + s * 55f, cy - 34f) }
    }
    eyes(cx, cy, eyes, dark || coat === SIAMESE)
    val ink = if (coat === VOID) 0xFFF2EEFF else INK
    part(NOSE_PINK) { moveTo(cx - 7f, cy + 13f); quadTo(cx, cy + 10f, cx + 7f, cy + 13f); quadTo(cx + 3f, cy + 21f, cx, cy + 21f); quadTo(cx - 3f, cy + 21f, cx - 7f, cy + 13f); close() }
    mouth(cx, cy + 18f, mouth, if (coat === SIAMESE) WHITE else ink)
    val whisker = if (coat === VOID) 0xFFF2EEFF else INK
    for (s in listOf(-1f, 1f)) {
        line(whisker, 2.5f) { moveTo(cx + s * 40f, cy + 18f); lineTo(cx + s * 82f, cy + 11f) }
        line(whisker, 2.5f) { moveTo(cx + s * 40f, cy + 27f); lineTo(cx + s * 80f, cy + 32f) }
    }
}

private enum class Ears { FLOPPY, POINTY, ONE_UP, SMALL }

private fun VPath.dogHead(cx: Float, cy: Float): VPath {
    moveTo(cx - 56f, cy - 18f)
    cubicTo(cx - 54f, cy - 66f, cx + 54f, cy - 66f, cx + 56f, cy - 18f)
    cubicTo(cx + 58f, cy + 6f, cx + 66f, cy + 16f, cx + 56f, cy + 34f)
    cubicTo(cx + 42f, cy + 62f, cx - 42f, cy + 62f, cx - 56f, cy + 34f)
    cubicTo(cx - 66f, cy + 16f, cx - 58f, cy + 6f, cx - 56f, cy - 18f)
    return close()
}

private fun Painter.floppyEar(coat: Coat, cx: Float, cy: Float, side: Float) {
    cut(coat.mark) {
        moveTo(cx + side * 34f, cy - 46f)
        cubicTo(cx + side * 70f, cy - 60f, cx + side * 90f, cy - 6f, cx + side * 76f, cy + 24f)
        cubicTo(cx + side * 66f, cy + 44f, cx + side * 46f, cy + 26f, cx + side * 46f, cy - 2f)
        close()
    }
}

private fun Painter.pointyEar(coat: Coat, cx: Float, cy: Float, side: Float) {
    cut(if (coat === CORGI || coat === SHIBA) coat.base else coat.mark) {
        moveTo(cx + side * 16f, cy - 44f)
        quadTo(cx + side * 40f, cy - 80f, cx + side * 56f, cy - 84f)
        quadTo(cx + side * 66f, cy - 60f, cx + side * 56f, cy - 18f)
        close()
    }
    fill(0xFFFFB7C4) { moveTo(cx + side * 30f, cy - 46f); lineTo(cx + side * 52f, cy - 70f); lineTo(cx + side * 53f, cy - 36f); close() }
}

/** A dog's head centred on (cx, cy), about 170 wide and 135 tall. */
private fun Painter.dog(coat: Coat, ears: Ears, eyes: Eyes, mouth: Mouth, cx: Float = 100f, cy: Float = 94f) {
    if (ears == Ears.POINTY) listOf(-1f, 1f).forEach { pointyEar(coat, cx, cy, it) }
    if (ears == Ears.ONE_UP) pointyEar(coat, cx, cy, 1f)
    cut(coat.base) { dogHead(cx, cy) }
    group {
        clip(VPath().dogHead(cx, cy))
        when (coat.markings) {
            Markings.BLAZE -> fill(coat.muzzle) { moveTo(cx - 5f, cy - 66f); lineTo(cx + 5f, cy - 66f); cubicTo(cx + 12f, cy - 20f, cx + 50f, cy + 20f, cx + 36f, cy + 62f); lineTo(cx - 36f, cy + 62f); cubicTo(cx - 50f, cy + 20f, cx - 12f, cy - 20f, cx - 5f, cy - 66f); close() }
            Markings.MASK -> {
                fill(coat.muzzle) { oval(cx, cy + 30f, 48f, 40f) }
                for (s in listOf(-1f, 1f)) fill(coat.muzzle) { oval(cx + s * 26f, cy - 10f, 21f, 24f) }
            }
            Markings.SPOTS -> listOf(-38f to -34f, 18f to -44f, 46f to 8f, -50f to 20f, -14f to -28f).forEachIndexed { i, (x, y) ->
                fill(coat.mark) { oval(cx + x, cy + y, 9f + i % 3 * 3f, 8f + i % 2 * 4f) }
            }
            Markings.PATCHES -> {
                fill(coat.mark) { oval(cx - 40f, cy - 26f, 36f, 42f) }
                fill(coat.mark) { oval(cx + 40f, cy - 26f, 36f, 42f) }
            }
            Markings.WRINKLES -> {
                fill(coat.muzzle) { oval(cx, cy + 28f, 36f, 29f) }
                for (k in 0..2) line(0xFFB08C66, 3.5f) { moveTo(cx - 20f + k * 5f, cy - 44f + k * 9f); quadTo(cx, cy - 51f + k * 9f, cx + 20f - k * 5f, cy - 44f + k * 9f) }
            }
            else -> fill(coat.muzzle) { oval(cx, cy + 28f, 34f, 28f) }
        }
    }
    line(INK, 3.5f) { dogHead(cx, cy) }
    if (ears == Ears.FLOPPY) listOf(-1f, 1f).forEach { floppyEar(coat, cx, cy, it) }
    if (ears == Ears.ONE_UP) floppyEar(coat, cx, cy, -1f)
    if (ears == Ears.SMALL) for (s in listOf(-1f, 1f)) cut(coat.mark) {
        moveTo(cx + s * 26f, cy - 48f); quadTo(cx + s * 66f, cy - 66f, cx + s * 66f, cy - 20f); quadTo(cx + s * 46f, cy - 20f, cx + s * 26f, cy - 48f); close()
    }
    eyes(cx, cy - 2f, eyes, false)
    mouth(cx, cy + 24f, mouth, if (coat.markings == Markings.WRINKLES) WHITE else INK)
    part(INK) { moveTo(cx - 13f, cy + 13f); quadTo(cx, cy + 7f, cx + 13f, cy + 13f); cubicTo(cx + 13f, cy + 24f, cx + 4f, cy + 28f, cx, cy + 28f); cubicTo(cx - 4f, cy + 28f, cx - 13f, cy + 24f, cx - 13f, cy + 13f); close() }
    fill(0xCCFFFFFF) { oval(cx - 4f, cy + 14f, 4f, 2f) }
}

/** The caption strip under a reaction. */
private fun Painter.caption(text: String, color: Long = WHITE, ink: Long = INK) {
    val size = when {
        text.length <= 7 -> 27f
        text.length <= 11 -> 22f
        else -> 17f
    }
    val half = (text.length * size * 0.36f + 16f).coerceIn(44f, 90f)
    cut(color) { roundRect(100f - half, 154f, half * 2, 34f, 17f) }
    label(text, 100f, 171f + size * 0.35f, size, ink, "archivo")
}

private fun Painter.zees(x: Float, y: Float) {
    listOf(Triple(0f, 0f, 20f), Triple(18f, -18f, 26f), Triple(40f, -34f, 15f)).forEach { (dx, dy, s) ->
        word("z", x + dx, y + dy, s, WHITE)
    }
}

private fun Painter.angerMark(x: Float, y: Float) {
    for (a in 0..3) group {
        translate(x, y)
        rotate(a * 90f)
        line(WHITE, 10f) { moveTo(5f, 17f); quadTo(5f, 5f, 17f, 5f) }
        line(RED, 5.5f) { moveTo(5f, 17f); quadTo(5f, 5f, 17f, 5f) }
    }
}

private fun Painter.sweat(x: Float, y: Float) = cut(0xFF7CCBFF) {
    moveTo(x, y - 18f); cubicTo(x + 16f, y + 4f, x + 14f, y + 16f, x, y + 16f); cubicTo(x - 14f, y + 16f, x - 16f, y + 4f, x, y - 18f); close()
}

private fun Painter.partyHat(x: Float, y: Float, tilt: Float) = group {
    translate(x, y)
    rotate(tilt)
    cut(CYAN) { polygon(-24f, 8f, 0f, -42f, 24f, 8f) }
    for (k in 0..1) line(HOT, 6f) { moveTo(-16f + k * 5f, -8f - k * 15f); lineTo(15f - k * 6f, -1f - k * 17f) }
    cut(YELLOW) { circle(0f, -44f, 8f) }
}

private fun Painter.paw(x: Float, y: Float, color: Long, toes: Boolean = true) {
    cut(color) { oval(x, y, 18f, 13f) }
    if (toes) for (k in -1..1) line(INK, 2.5f) { moveTo(x + k * 8f, y + 3f); lineTo(x + k * 8f, y + 12f) }
}

private fun cm(id: String, name: String, tags: String, draw: Painter.() -> Unit) =
    Sticker(id, name, StickerCategory.CAT_MEMES, listOf(StickerCategory.ANIMALS), "cat kitten meme reaction $tags", draw = draw)

private fun dm(id: String, name: String, tags: String, draw: Painter.() -> Unit) =
    Sticker(id, name, StickerCategory.DOG_MEMES, listOf(StickerCategory.ANIMALS), "dog puppy meme reaction $tags", draw = draw)

internal val catStickers: List<Sticker> by lazy {
    listOf(
        cm("cat_judging", "Judging cat", "excuse side eye annoyed") {
            cat(GREY_TABBY, Eyes.LID, Mouth.FLAT)
            line(INK, 6f) { moveTo(60f, 70f); lineTo(88f, 76f) }
            line(INK, 6f) { moveTo(112f, 68f); quadTo(126f, 54f, 142f, 62f) }
            caption("excuse me?")
        },
        cm("cat_shock", "Shocked cat", "what surprised wow") {
            cat(GINGER, Eyes.HUGE, Mouth.O)
            line(WHITE, 11f) { moveTo(16f, 40f); lineTo(30f, 52f); moveTo(184f, 40f); lineTo(170f, 52f); moveTo(8f, 72f); lineTo(24f, 76f) }
            line(INK, 5f) { moveTo(16f, 40f); lineTo(30f, 52f); moveTo(184f, 40f); lineTo(170f, 52f); moveTo(8f, 72f); lineTo(24f, 76f) }
            caption("WHAT.", YELLOW)
        },
        cm("cat_crying", "Crying cat", "sad why tears") {
            cat(CREAM, Eyes.TEARS, Mouth.WOBBLE)
            caption("but why", SKY)
        },
        cm("cat_smug", "Smug cat", "told you smirk") {
            cat(TUXEDO, Eyes.LID, Mouth.SMIRK)
            shine(164f, 40f, 17f)
            caption("told you", LILAC)
        },
        cm("cat_sleepy", "Sleepy cat", "tired nap sleep morning") {
            cat(SIAMESE, Eyes.CLOSED, Mouth.CAT)
            zees(150f, 56f)
            caption("5 more min")
        },
        cm("cat_angry", "Angry cat", "no mad hiss") {
            cat(VOID, Eyes.ANGRY, Mouth.HISS)
            angerMark(164f, 34f)
            caption("absolutely no", RED, WHITE)
        },
        cm("cat_love", "Smitten cat", "love heart cute") {
            cat(SNOW, Eyes.HEARTS, Mouth.CAT)
            cut(HOT) { heart(26f, 40f, 15f) }
            cut(PINK) { heart(176f, 58f, 11f) }
            caption("adore u", BLUSH)
        },
        cm("cat_cool", "Cool cat", "sunglasses style") {
            cat(GINGER, Eyes.SHADES, Mouth.SMIRK)
            caption("too cool", CYAN)
        },
        cm("cat_loaf", "Loaf cat", "bread cosy sit") {
            cut(GINGER.base) { moveTo(26f, 148f); cubicTo(14f, 84f, 62f, 70f, 100f, 74f); cubicTo(156f, 68f, 190f, 92f, 176f, 148f); close() }
            for (k in 0..2) line(GINGER.mark, 7f) { moveTo(138f + k * 12f, 86f + k * 7f); lineTo(132f + k * 11f, 106f + k * 7f) }
            group {
                translate(76f, 90f); scale(0.66f, 0.66f)
                cat(GINGER, Eyes.HAPPY, Mouth.CAT, 0f, 0f)
            }
            paw(66f, 146f, GINGER.muzzle)
            paw(108f, 146f, GINGER.muzzle)
            caption("loaf mode")
        },
        cm("cat_box", "Box cat", "mine cardboard hide") {
            group {
                translate(100f, 78f); scale(0.78f, 0.78f)
                cat(CALICO, Eyes.ROUND, Mouth.CAT, 0f, 0f)
            }
            cut(0xFFD9A066) { polygon(32f, 106f, 168f, 106f, 158f, 152f, 42f, 152f) }
            cut(0xFFE8B880) { polygon(32f, 106f, 12f, 86f, 46f, 90f, 58f, 106f) }
            cut(0xFFE8B880) { polygon(168f, 106f, 188f, 86f, 154f, 90f, 142f, 106f) }
            paw(70f, 106f, CALICO.base)
            paw(130f, 106f, CALICO.base)
            label("MINE", 100f, 140f, 19f, 0xFF6B4526, "archivo")
            caption("my box now", CREAM.base)
        },
        cm("cat_peek", "Peeking cat", "hi hello hiding") {
            group {
                clip(VPath().rect(0f, 0f, 200f, 120f))
                translate(100f, 108f)
                cat(TUXEDO, Eyes.HUGE, Mouth.CAT, 0f, 0f)
            }
            cut(PINK) { roundRect(8f, 116f, 184f, 22f, 11f) }
            paw(54f, 122f, SNOW.base)
            paw(146f, 122f, SNOW.base)
            caption("oh. hi")
        },
        cm("cat_dizzy", "Buffering cat", "confused loading brain") {
            cat(GREY_TABBY, Eyes.SPIRAL, Mouth.WOBBLE)
            for (k in 0..7) {
                val a = k * 0.785f
                fill((0x22 + k * 0x1C).toLong() shl 24 or 0x00FFFFFF) { circle(166f + 17f * kotlin.math.cos(a), 34f + 17f * kotlin.math.sin(a), 5f) }
            }
            caption("buffering…")
        },
        cm("cat_hungry", "Hungry cat", "food fish dinner") {
            cat(CALICO, Eyes.SPARKLE, Mouth.TONGUE)
            cut(CYAN) { moveTo(134f, 140f); quadTo(158f, 116f, 180f, 136f); lineTo(194f, 124f); lineTo(192f, 154f); lineTo(180f, 142f); quadTo(158f, 162f, 134f, 140f); close() }
            fill(INK) { circle(146f, 136f, 3.5f) }
            caption("feed me", YELLOW)
        },
        cm("cat_party", "Party cat", "birthday celebrate") {
            cat(CREAM, Eyes.HAPPY, Mouth.OPEN)
            partyHat(112f, 38f, 14f)
            listOf(Triple(22f, 36f, HOT), Triple(180f, 70f, CYAN), Triple(34f, 128f, LIME), Triple(178f, 126f, PURPLE)).forEach { (x, y, c) -> cut(c, false) { star(x, y, 10f, 4.5f, 5) } }
            caption("party time", HOT, WHITE)
        },
        cm("cat_work", "Office cat", "work meeting email serious") {
            cat(GREY_TABBY, Eyes.SPECS, Mouth.FLAT, cy = 79f)
            cut(WHITE) { polygon(68f, 126f, 100f, 136f, 132f, 126f, 140f, 154f, 60f, 154f) }
            cut(RED) { polygon(93f, 131f, 107f, 131f, 114f, 150f, 100f, 158f, 86f, 150f) }
            caption("per my last meow")
        },
        cm("cat_void", "Void cat", "black stare night") {
            cat(VOID, Eyes.HUGE, Mouth.FLAT)
            shine(28f, 36f, 12f); shine(174f, 124f, 9f)
            caption("the void", 0xFF2A2638, WHITE)
        },
        cm("cat_blep", "Blep cat", "tongue silly") {
            cat(SNOW, Eyes.ROUND, Mouth.TONGUE)
            caption("blep", BLUSH)
        },
        cm("cat_stare", "Deadpan cat", "silent really unimpressed") {
            cat(SIAMESE, Eyes.SIDE, Mouth.FLAT)
            caption(". . .")
        },
        cm("cat_proud", "Proud cat", "winner crown boss") {
            cat(GINGER, Eyes.HAPPY, Mouth.SMIRK, cy = 98f)
            cut(GOLD) { polygon(70f, 48f, 66f, 14f, 84f, 30f, 100f, 6f, 116f, 30f, 134f, 14f, 130f, 48f) }
            caption("royal me", YELLOW)
        },
        cm("cat_plot", "Plotting cat", "scheme idea mischief") {
            cat(VOID, Eyes.LID, Mouth.GRIN)
            cut(YELLOW) { circle(168f, 32f, 18f) }
            part(SILVER) { roundRect(160f, 46f, 16f, 11f, 3f) }
            caption("i have a plan")
        },
    )
}

internal val dogStickers: List<Sticker> by lazy {
    listOf(
        dm("dog_happy", "Happy dog", "good day smile") {
            dog(GOLDEN, Ears.FLOPPY, Eyes.HAPPY, Mouth.PANT)
            caption("good day!", YELLOW)
        },
        dm("dog_side", "Side-eye dog", "hmm suspicious doubt") {
            dog(BEAGLE, Ears.FLOPPY, Eyes.SIDE, Mouth.FLAT)
            caption("hmm...")
        },
        dm("dog_confused", "Confused dog", "huh question") {
            group {
                translate(100f, 92f); rotate(-14f)
                dog(CHOCOLATE, Ears.ONE_UP, Eyes.ROUND, Mouth.FLAT, 0f, 0f)
            }
            word("?", 172f, 52f, 54f, YELLOW)
            caption("huh??")
        },
        dm("dog_guilty", "Guilty dog", "not me innocent oops") {
            dog(PUG, Ears.SMALL, Eyes.SIDE, Mouth.WOBBLE)
            sweat(168f, 40f)
            caption("wasn't me")
        },
        dm("dog_excited", "Excited dog", "walk outside yes") {
            dog(CORGI, Ears.POINTY, Eyes.SPARKLE, Mouth.PANT)
            shine(24f, 44f, 17f); shine(178f, 112f, 13f)
            caption("WALKIES?!", LIME)
        },
        dm("dog_sad", "Pleading dog", "sad treat please") {
            dog(GOLDEN, Ears.FLOPPY, Eyes.BEG, Mouth.FROWN)
            caption("no treat?", SKY)
        },
        dm("dog_sleep", "Sleeping dog", "nap tired night") {
            dog(BEAGLE, Ears.FLOPPY, Eyes.CLOSED, Mouth.CAT)
            zees(144f, 52f)
            caption("do not wake")
        },
        dm("dog_sunny", "Sunglasses dog", "cool summer vibe") {
            dog(SHIBA, Ears.POINTY, Eyes.SHADES, Mouth.PANT)
            caption("just vibin'", CYAN)
        },
        dm("dog_fine", "Nervous dog", "okay worried stress") {
            dog(DALMATIAN, Ears.FLOPPY, Eyes.HUGE, Mouth.GRIN)
            sweat(26f, 52f); sweat(174f, 44f)
            caption("all good!!")
        },
        dm("dog_derp", "Derp dog", "silly goofy") {
            dog(CORGI, Ears.ONE_UP, Eyes.CROSSED, Mouth.PANT)
            caption("derp", LILAC)
        },
        dm("dog_love", "Loving dog", "best friend heart") {
            dog(CHOCOLATE, Ears.FLOPPY, Eyes.HEARTS, Mouth.PANT)
            cut(HOT) { heart(28f, 38f, 14f) }
            cut(PINK) { heart(172f, 36f, 18f) }
            caption("bestie!", BLUSH)
        },
        dm("dog_angry", "Grumpy dog", "grr mad") {
            dog(HUSKY, Ears.POINTY, Eyes.ANGRY, Mouth.HISS)
            angerMark(24f, 38f)
            caption("grrr", RED, WHITE)
        },
        dm("dog_ball", "Ball dog", "fetch play throw") {
            dog(GOLDEN, Ears.ONE_UP, Eyes.SPARKLE, Mouth.OPEN, cy = 88f)
            cut(LIME) { circle(154f, 130f, 22f) }
            line(WHITE, 4f) { moveTo(138f, 116f); quadTo(156f, 132f, 140f, 146f) }
            caption("throw it!")
        },
        dm("dog_party", "Birthday dog", "party celebrate cake") {
            dog(DALMATIAN, Ears.FLOPPY, Eyes.HAPPY, Mouth.PANT, cy = 98f)
            partyHat(100f, 46f, -8f)
            listOf(Triple(24f, 40f, HOT), Triple(176f, 44f, CYAN), Triple(30f, 134f, YELLOW)).forEach { (x, y, c) -> cut(c, false) { star(x, y, 11f, 5f, 5) } }
            caption("pup party", HOT, WHITE)
        },
        dm("dog_study", "Clever dog", "smart study glasses think") {
            dog(SHIBA, Ears.POINTY, Eyes.SPECS, Mouth.SMIRK)
            shine(176f, 100f, 14f)
            caption("big brain")
        },
        dm("dog_boop", "Boop dog", "nose touch") {
            dog(HUSKY, Ears.POINTY, Eyes.CROSSED, Mouth.CAT)
            cut(WHITE) { moveTo(190f, 154f); lineTo(126f, 130f); cubicTo(106f, 122f, 112f, 108f, 130f, 114f); lineTo(196f, 134f); close() }
            line(WHITE, 8f) { moveTo(76f, 102f); lineTo(64f, 96f) }
            caption("boop", PINK, WHITE)
        },
        dm("dog_howl", "Singing dog", "howl music loud") {
            group {
                translate(100f, 96f); rotate(10f)
                dog(HUSKY, Ears.POINTY, Eyes.CLOSED, Mouth.O, 0f, 0f)
            }
            for ((x, y) in listOf(24f to 52f, 176f to 40f)) {
                line(WHITE, 12f) { moveTo(x, y); lineTo(x, y - 28f); lineTo(x + 14f, y - 22f) }
                line(INK, 5f) { moveTo(x, y); lineTo(x, y - 28f); lineTo(x + 14f, y - 22f) }
                cut(YELLOW) { oval(x - 6f, y + 2f, 9f, 7f) }
            }
            caption("aroooo")
        },
        dm("dog_melt", "Melting dog", "hot tired done") {
            cut(PUG.base) { moveTo(18f, 150f); cubicTo(20f, 120f, 50f, 128f, 52f, 108f); lineTo(148f, 108f); cubicTo(150f, 128f, 186f, 118f, 182f, 150f); close() }
            group {
                translate(100f, 88f); scale(0.92f, 0.86f)
                dog(PUG, Ears.SMALL, Eyes.LID, Mouth.PANT, 0f, 0f)
            }
            caption("i am puddle")
        },
    )
}
