package com.mediastudio.image.camera

import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** The time shown on the screens of cameras that print one. */
data class Clock(val year: Int, val month: Int, val day: Int, val hour: Int, val minute: Int, val second: Int) {
    private fun two(v: Int) = v.toString().padStart(2, '0')
    val time get() = "${two(hour)}:${two(minute)}"
    val timeSeconds get() = "${two(hour)}:${two(minute)}:${two(second)}"
    val date get() = "${two(day)}-${two(month)}-$year"
    val dateMonth get() = "${MONTHS[(month - 1).coerceIn(0, 11)]} ${two(day)} $year"

    companion object {
        private val MONTHS = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")

        fun now(): Clock {
            val c = java.util.Calendar.getInstance()
            return Clock(
                c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH),
                c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE), c.get(java.util.Calendar.SECOND),
            )
        }
    }
}

/** A five by seven pixel font, for the screens of old cameras. */
internal object PixelFont {
    private val GLYPHS = HashMap<Char, IntArray>().apply {
        fun g(c: Char, vararg rows: Int) { put(c, rows) }
        g('A', 0x0E, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11); g('B', 0x1E, 0x11, 0x11, 0x1E, 0x11, 0x11, 0x1E)
        g('C', 0x0E, 0x11, 0x10, 0x10, 0x10, 0x11, 0x0E); g('D', 0x1E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x1E)
        g('E', 0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x1F); g('F', 0x1F, 0x10, 0x10, 0x1E, 0x10, 0x10, 0x10)
        g('G', 0x0E, 0x11, 0x10, 0x17, 0x11, 0x11, 0x0F); g('H', 0x11, 0x11, 0x11, 0x1F, 0x11, 0x11, 0x11)
        g('I', 0x0E, 0x04, 0x04, 0x04, 0x04, 0x04, 0x0E); g('J', 0x07, 0x02, 0x02, 0x02, 0x02, 0x12, 0x0C)
        g('K', 0x11, 0x12, 0x14, 0x18, 0x14, 0x12, 0x11); g('L', 0x10, 0x10, 0x10, 0x10, 0x10, 0x10, 0x1F)
        g('M', 0x11, 0x1B, 0x15, 0x15, 0x11, 0x11, 0x11); g('N', 0x11, 0x11, 0x19, 0x15, 0x13, 0x11, 0x11)
        g('O', 0x0E, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E); g('P', 0x1E, 0x11, 0x11, 0x1E, 0x10, 0x10, 0x10)
        g('Q', 0x0E, 0x11, 0x11, 0x11, 0x15, 0x12, 0x0D); g('R', 0x1E, 0x11, 0x11, 0x1E, 0x14, 0x12, 0x11)
        g('S', 0x0F, 0x10, 0x10, 0x0E, 0x01, 0x01, 0x1E); g('T', 0x1F, 0x04, 0x04, 0x04, 0x04, 0x04, 0x04)
        g('U', 0x11, 0x11, 0x11, 0x11, 0x11, 0x11, 0x0E); g('V', 0x11, 0x11, 0x11, 0x11, 0x11, 0x0A, 0x04)
        g('W', 0x11, 0x11, 0x11, 0x15, 0x15, 0x15, 0x0A); g('X', 0x11, 0x11, 0x0A, 0x04, 0x0A, 0x11, 0x11)
        g('Y', 0x11, 0x11, 0x11, 0x0A, 0x04, 0x04, 0x04); g('Z', 0x1F, 0x01, 0x02, 0x04, 0x08, 0x10, 0x1F)
        g('0', 0x0E, 0x11, 0x13, 0x15, 0x19, 0x11, 0x0E); g('1', 0x04, 0x0C, 0x04, 0x04, 0x04, 0x04, 0x0E)
        g('2', 0x0E, 0x11, 0x01, 0x02, 0x04, 0x08, 0x1F); g('3', 0x1F, 0x02, 0x04, 0x02, 0x01, 0x11, 0x0E)
        g('4', 0x02, 0x06, 0x0A, 0x12, 0x1F, 0x02, 0x02); g('5', 0x1F, 0x10, 0x1E, 0x01, 0x01, 0x11, 0x0E)
        g('6', 0x06, 0x08, 0x10, 0x1E, 0x11, 0x11, 0x0E); g('7', 0x1F, 0x01, 0x02, 0x04, 0x08, 0x08, 0x08)
        g('8', 0x0E, 0x11, 0x11, 0x0E, 0x11, 0x11, 0x0E); g('9', 0x0E, 0x11, 0x11, 0x0F, 0x01, 0x02, 0x0C)
        g(':', 0x00, 0x04, 0x00, 0x00, 0x00, 0x04, 0x00); g('-', 0x00, 0x00, 0x00, 0x1F, 0x00, 0x00, 0x00)
        g('/', 0x01, 0x01, 0x02, 0x04, 0x08, 0x10, 0x10); g('.', 0x00, 0x00, 0x00, 0x00, 0x00, 0x0C, 0x0C)
        g('+', 0x00, 0x04, 0x04, 0x1F, 0x04, 0x04, 0x00); g('>', 0x08, 0x04, 0x02, 0x01, 0x02, 0x04, 0x08)
        g('"', 0x0A, 0x0A, 0x00, 0x00, 0x00, 0x00, 0x00); g('%', 0x18, 0x19, 0x02, 0x04, 0x08, 0x13, 0x03)
        g(' ', 0, 0, 0, 0, 0, 0, 0)
    }

    fun width(text: String, px: Int) = max(0, text.length * 6 * px - px)
    fun height(px: Int) = 7 * px
    fun rows(c: Char): IntArray = GLYPHS[c.uppercaseChar()] ?: GLYPHS[' ']!!
}

/** Everything a camera screen is drawn with: pixels laid over a picture. The size of the picture is kept. */
internal class Sketch(val p: IntArray, val w: Int, val h: Int) {
    fun blend(x: Int, y: Int, colour: Int, alpha: Float = 1f) {
        if (x < 0 || y < 0 || x >= w || y >= h) return
        val a = ((colour ushr 24) / 255f) * alpha
        if (a >= 0.999f) { p[y * w + x] = colour or (0xFF shl 24); return }
        val under = p[y * w + x]
        var out = 0xFF shl 24
        for (s in intArrayOf(16, 8, 0)) {
            val u = (under shr s) and 255
            val o = (colour shr s) and 255
            out = out or ((u + (o - u) * a).roundToInt().coerceIn(0, 255) shl s)
        }
        p[y * w + x] = out
    }

    fun rect(x0: Int, y0: Int, x1: Int, y1: Int, colour: Int, alpha: Float = 1f) {
        for (y in max(0, y0) until min(h, y1)) for (x in max(0, x0) until min(w, x1)) blend(x, y, colour, alpha)
    }

    fun disc(cx: Float, cy: Float, r: Float, colour: Int, alpha: Float = 1f) {
        for (y in (cy - r - 1).toInt()..(cy + r + 1).toInt()) for (x in (cx - r - 1).toInt()..(cx + r + 1).toInt()) {
            val d = sqrt((x + 0.5f - cx) * (x + 0.5f - cx) + (y + 0.5f - cy) * (y + 0.5f - cy))
            val cover = (r - d + 0.5f).coerceIn(0f, 1f)
            if (cover > 0f) blend(x, y, colour, alpha * cover)
        }
    }

    /** A rectangle with rounded corners. */
    fun round(x0: Int, y0: Int, x1: Int, y1: Int, radius: Float, colour: Int, alpha: Float = 1f) {
        for (y in max(0, y0) until min(h, y1)) for (x in max(0, x0) until min(w, x1)) {
            val cx = min(x + 0.5f - x0, x1 - x - 0.5f)
            val cy = min(y + 0.5f - y0, y1 - y - 0.5f)
            val cover = if (cx >= radius || cy >= radius) 1f else {
                val dx = radius - cx
                val dy = radius - cy
                (radius - sqrt(dx * dx + dy * dy) + 0.5f).coerceIn(0f, 1f)
            }
            if (cover > 0f) blend(x, y, colour, alpha * cover)
        }
    }

    /** A triangle pointing right, [size] tall. */
    fun play(x: Int, y: Int, size: Int, colour: Int) {
        for (dy in 0 until size) {
            val half = if (dy < size / 2) dy else size - 1 - dy
            rect(x, y + dy, x + max(1, half * 2 * 2 / 3 + 1), y + dy + 1, colour)
        }
    }

    fun text(s: String, x: Int, y: Int, px: Int, colour: Int, shadow: Boolean = true) {
        if (shadow) draw(s, x + max(1, px / 2), y + max(1, px / 2), px, 0xFF000000.toInt(), 0.55f)
        draw(s, x, y, px, colour, 1f)
    }

    /** Text whose right edge is at [right]. */
    fun textRight(s: String, right: Int, y: Int, px: Int, colour: Int, shadow: Boolean = true) =
        text(s, right - PixelFont.width(s, px), y, px, colour, shadow)

    fun textCentre(s: String, centre: Int, y: Int, px: Int, colour: Int, shadow: Boolean = true) =
        text(s, centre - PixelFont.width(s, px) / 2, y, px, colour, shadow)

    private fun draw(s: String, x: Int, y: Int, px: Int, colour: Int, alpha: Float) {
        var at = x
        for (c in s) {
            val rows = PixelFont.rows(c)
            for (r in 0 until 7) for (b in 0 until 5) {
                if (rows[r] and (1 shl (4 - b)) != 0) rect(at + b * px, y + r * px, at + (b + 1) * px, y + (r + 1) * px, colour, alpha)
            }
            at += 6 * px
        }
    }

    /** A battery, [full] of three bars lit. */
    fun battery(x: Int, y: Int, bw: Int, colour: Int, full: Int = 3) {
        val bh = max(6, bw / 2)
        val th = max(1, bw / 14)
        rect(x, y, x + bw, y + th, colour); rect(x, y + bh - th, x + bw, y + bh, colour)
        rect(x, y, x + th, y + bh, colour); rect(x + bw - th, y, x + bw, y + bh, colour)
        rect(x + bw, y + bh / 3, x + bw + th * 2, y + bh - bh / 3, colour)
        val bar = (bw - th * 4) / 3
        for (i in 0 until full) rect(x + th * 2 + i * (bar + 1), y + th * 2, x + th * 2 + i * (bar + 1) + bar - 1, y + bh - th * 2, colour)
    }

    /** Corner brackets of a box. */
    fun brackets(x0: Int, y0: Int, x1: Int, y1: Int, arm: Int, th: Int, colour: Int) {
        for (fx in 0..1) for (fy in 0..1) {
            val x = if (fx == 0) x0 else x1 - arm
            val y = if (fy == 0) y0 else y1 - th
            rect(x, y, x + arm, y + th, colour)
            val vy = if (fy == 0) y0 else y1 - arm
            val vx = if (fx == 0) x0 else x1 - th
            rect(vx, vy, vx + th, vy + arm, colour)
        }
    }
}

/** Frames and camera screens drawn over a picture. */
internal object Borders {
    private const val WHITE = 0xFFFFFFFF.toInt()
    private val INK = 0xFF000000.toInt()

    fun draw(s: Sketch, style: BorderStyle, thickness: Float, clock: Clock) {
        val t = thickness.coerceIn(0f, 1f)
        when (style) {
            BorderStyle.NONE -> Unit
            BorderStyle.PHOTO_WHITE -> print(s, 0xFFFFFFFF.toInt(), t, 1f)
            BorderStyle.PHOTO_BLACK -> print(s, 0xFF0B0B0B.toInt(), t, 1f)
            BorderStyle.INSTANT -> print(s, 0xFFF6F1E6.toInt(), t, 3.4f)
            BorderStyle.SLIDE -> slide(s, t)
            BorderStyle.FILM -> film(s, t)
            BorderStyle.VHS -> vhs(s, t, clock)
            BorderStyle.HANDYCAM -> handycam(s, t, clock)
            BorderStyle.DV -> dv(s, t, clock)
            BorderStyle.DIGICAM -> digicam(s, t)
            BorderStyle.SECURITY -> security(s, t, clock)
            BorderStyle.VIEWFINDER -> viewfinder(s, t)
        }
    }

    private fun unit(s: Sketch) = min(s.w, s.h)

    /**
     * Sizes for two texts that share a row, each no bigger than asked and both small enough that they fit in
     * [avail] with [gap] between, so that neither runs into the other or off the picture.
     */
    private fun fit2(a: String, apx: Int, b: String, bpx: Int, avail: Int, gap: Int): Pair<Int, Int> {
        var x = apx
        var y = bpx
        while ((x > 1 || y > 1) && PixelFont.width(a, x) + PixelFont.width(b, y) + gap > avail) {
            if (x > 1) x--
            if (y > 1) y--
        }
        return x to y
    }

    /** The biggest size up to [px] at which [text] fits in [avail]. */
    private fun fit1(text: String, px: Int, avail: Int): Int {
        var x = px
        while (x > 1 && PixelFont.width(text, x) > avail) x--
        return x
    }

    /** The size of one pixel of the screen font, so that the writing is about the same size on every picture. */
    private fun px(s: Sketch, t: Float, base: Float) = max(1, (unit(s) / 160f * base * (0.8f + 0.5f * t)).roundToInt())

    /** An even frame; [bottom] times as thick below, as on instant prints. */
    private fun print(s: Sketch, colour: Int, t: Float, bottom: Float) {
        val e = max(2, (unit(s) * (0.025f + 0.06f * t)).roundToInt())
        val b = (e * bottom).roundToInt()
        s.rect(0, 0, s.w, e, colour); s.rect(0, s.h - b, s.w, s.h, colour)
        s.rect(0, 0, e, s.h, colour); s.rect(s.w - e, 0, s.w, s.h, colour)
        if (bottom > 1f) {
            // The edge of the picture on instant film is slightly shadowed.
            s.rect(e, e, s.w - e, e + max(1, e / 10), 0xFF000000.toInt(), 0.12f)
        }
    }

    private fun slide(s: Sketch, t: Float) {
        val e = max(3, (unit(s) * (0.04f + 0.07f * t)).roundToInt())
        val colour = 0xFFEDEDE6.toInt()
        val radius = e * 0.9f
        // The mount: everything outside a rounded window.
        for (y in 0 until s.h) for (x in 0 until s.w) {
            val inside = x >= e && y >= e && x < s.w - e && y < s.h - e
            if (!inside) { s.p[y * s.w + x] = colour; continue }
            val cx = min(x + 0.5f - e, s.w - e - x - 0.5f)
            val cy = min(y + 0.5f - e, s.h - e - y - 0.5f)
            if (cx < radius && cy < radius) {
                val dx = radius - cx
                val dy = radius - cy
                val cover = (radius - sqrt(dx * dx + dy * dy) + 0.5f).coerceIn(0f, 1f)
                if (cover < 1f) s.blend(x, y, colour, 1f - cover)
            }
        }
        val p = max(1, e / 9)
        s.text("23", e + p * 2, s.h - e + (e - 7 * p) / 2, p, 0xFF55554F.toInt(), shadow = false)
    }

    private fun film(s: Sketch, t: Float) {
        val side = max(6, (unit(s) * (0.075f + 0.05f * t)).roundToInt())
        val edge = max(2, side / 4)
        val strip = 0xFF160F0A.toInt()
        val hole = 0xFFEDE6D0.toInt()
        val amber = 0xFFE8A33D.toInt()
        s.rect(0, 0, side, s.h, strip); s.rect(s.w - side, 0, s.w, s.h, strip)
        s.rect(0, 0, s.w, edge, strip); s.rect(0, s.h - edge * 2, s.w, s.h, strip)
        // Square holes with rounded corners along both long sides.
        val hw = max(3, (side * 0.46f).roundToInt())
        val hh = (hw * 1.3f).roundToInt()
        val pitch = (hh * 1.9f).roundToInt()
        val inset = (side - hw) / 2
        var y = pitch / 2
        while (y + hh < s.h) {
            s.round(inset, y, inset + hw, y + hh, hw * 0.25f, hole)
            s.round(s.w - side + inset, y, s.w - side + inset + hw, y + hh, hw * 0.25f, hole)
            y += pitch
        }
        // The printing along the edge of colour film: a frame number and an arrow.
        var p = max(1, edge * 2 / 7)
        // The three pieces of printing must fit between the two rows of holes; if not, the middle one goes.
        val room = s.w - 2 * side - p * 6
        while (p > 1 && PixelFont.width("> 12", p) + PixelFont.width("12A", p) + p * 8 > room) p--
        val base = s.h - edge * 2 + (edge * 2 - 7 * p) / 2
        s.text("> 12", side + p * 3, base, p, amber, shadow = false)
        s.textRight("12A", s.w - side - p * 3, base, p, amber, shadow = false)
        if (PixelFont.width("> 12", p) + PixelFont.width("SAFETY FILM 400", p) + PixelFont.width("12A", p) + p * 18 <= room) {
            s.textCentre("SAFETY FILM 400", s.w / 2, base, p, amber, shadow = false)
        }
    }

    private fun vhs(s: Sketch, t: Float, c: Clock) {
        val m = (unit(s) * 0.05f).roundToInt()
        var big = px(s, t, 2.6f)
        val small = px(s, t, 1.4f)
        val lime = 0xFFD6FF3A.toInt()
        // The play mark sits in the middle of the top; the word on the left and the clock on the right share the rest.
        val ph = PixelFont.height(small) + small * 2
        val middle = ph * 2 + small * 6
        val room = (s.w - 2 * m - middle) / 2 - small * 2
        big = fit1("CAM", big, room)
        val clockPx = fit1(c.timeSeconds, small * 2, room)
        s.text("CAM", m, m, big, lime)
        s.text("SP", m, m + PixelFont.height(big) + small * 2, small, WHITE)
        s.play(s.w / 2 - ph * 2, m, ph, WHITE)
        s.rect(s.w / 2, m, s.w / 2 + small * 2, m + ph, WHITE); s.rect(s.w / 2 + small * 4, m, s.w / 2 + small * 6, m + ph, WHITE)
        s.textRight(c.timeSeconds, s.w - m, m, clockPx, WHITE)
        val dateY = m + PixelFont.height(clockPx) + small * 2
        s.textRight(c.dateMonth, s.w - m, dateY, fit1(c.dateMonth, small, room), WHITE)
        s.battery(s.w - m - small * 14, dateY + PixelFont.height(small) + small * 3, small * 12, WHITE)
        // The exposure scale along the bottom, and the sensitivity; they share the row.
        val (scalePx, isoPx) = fit2("3..2..1..0..1..2..3", small, "ISO AUTO", small, s.w - 2 * m, small * 4)
        s.text("3..2..1..0..1..2..3", m, s.h - m - PixelFont.height(scalePx), scalePx, WHITE)
        s.textRight("ISO AUTO", s.w - m, s.h - m - PixelFont.height(isoPx), isoPx, WHITE)
    }

    private fun handycam(s: Sketch, t: Float, c: Clock) {
        val m = (unit(s) * 0.05f).roundToInt()
        val big = px(s, t, 2.2f)
        val small = px(s, t, 1.4f)
        val stby = fit1("STBY", big, s.w - 2 * m - small * 16)
        s.text("STBY", m, m, stby, 0xFF5CFF86.toInt())
        s.battery(s.w - m - small * 14, m, small * 12, WHITE)
        s.textRight("65min", s.w - m, m + small * 9, small, WHITE)
        s.text("SP", m, s.h - m - PixelFont.height(big), big, WHITE)
        s.textRight(c.time, s.w - m, s.h - m - PixelFont.height(small * 2) - PixelFont.height(small) - small * 5, small * 2, WHITE)
        s.textRight(c.date, s.w - m, s.h - m - PixelFont.height(small), small, WHITE)
        // Little brackets for the focus.
        val cx = s.w / 2
        val cy = s.h / 2
        val r = unit(s) / 9
        s.brackets(cx - r, cy - r, cx + r, cy + r, r / 2, max(1, small / 2), WHITE)
    }

    private fun dv(s: Sketch, t: Float, c: Clock) {
        val m = (unit(s) * 0.05f).roundToInt()
        val big = px(s, t, 2.2f)
        val small = px(s, t, 1.4f)
        val red = 0xFFFF3B30.toInt()
        val (recPx, clockPx) = fit2("REC", big, c.timeSeconds, small * 2, s.w - 2 * m - big * 6, big * 2)
        s.disc(m + recPx * 2f, m + PixelFont.height(recPx) / 2f, recPx * 2f, red)
        s.text("REC", m + recPx * 6, m, recPx, red)
        s.textRight(c.timeSeconds, s.w - m, m, clockPx, WHITE)
        s.text("DV", m, s.h - m - PixelFont.height(small * 2), small * 2, WHITE)
        s.textRight("60MIN SP", s.w - m, s.h - m - PixelFont.height(small), fit1("60MIN SP", small, s.w - 2 * m - small * 14), WHITE)
        s.battery(s.w - m - small * 14, m + PixelFont.height(clockPx) + small * 3, small * 12, WHITE)
        val cx = s.w / 2
        val cy = s.h / 2
        val arm = unit(s) / 40
        s.rect(cx - arm, cy, cx + arm, cy + max(1, small / 2), WHITE); s.rect(cx, cy - arm, cx + max(1, small / 2), cy + arm, WHITE)
    }

    private fun digicam(s: Sketch, t: Float) {
        val m = (unit(s) * 0.05f).roundToInt()
        val small = px(s, t, 1.6f)
        val yellow = 0xFFFFE14A.toInt()
        // A little camera, then the size and quality of the picture.
        val cw = small * 10
        val ch = small * 6
        s.round(m, m + small, m + cw, m + small + ch, small.toFloat(), WHITE)
        s.rect(m + small * 2, m, m + small * 5, m + small + 1, WHITE)
        s.disc(m + cw / 2f, m + small + ch / 2f, small * 2f, 0xFF202020.toInt())
        val shots = small * 14
        val sizeText = fit1("9M", small, (s.w - 2 * m - cw - shots - PixelFont.width("1214", small) - small * 8) / 2)
        s.text("9M", m + cw + small * 2, m + small, sizeText, WHITE)
        s.text("S", m + cw + small * 2 + PixelFont.width("9M", sizeText) + small * 2, m + small, sizeText, yellow)
        s.battery(s.w - m - small * 12, m + small, small * 10, WHITE)
        s.textRight("1214", s.w - m - small * 14, m + small, small, WHITE)
        // The focus frame.
        val cx = s.w / 2
        val cy = s.h / 2
        val r = (unit(s) * 0.13f).roundToInt()
        s.brackets(cx - r, cy - r, cx + r, cy + r, r / 2, max(1, small / 2), yellow)
        val (expPx, isoPx) = fit2("F2.8  1/60", small, "ISO 100", small, s.w - 2 * m, small * 8)
        s.text("F2.8  1/60", m, s.h - m - PixelFont.height(expPx), expPx, WHITE)
        s.textRight("ISO 100", s.w - m, s.h - m - PixelFont.height(isoPx), isoPx, WHITE)
    }

    private fun security(s: Sketch, t: Float, c: Clock) {
        val m = (unit(s) * 0.045f).roundToInt()
        val small = px(s, t, 1.7f)
        val stamp = c.date + "  " + c.timeSeconds
        val namePx = fit1("CAM 01", small * 2, s.w - 2 * m)
        s.text("CAM 01", m, m, namePx, WHITE)
        s.text(stamp, m, m + PixelFont.height(namePx) + small * 2, fit1(stamp, small, s.w - 2 * m), WHITE)
        s.disc(m + small * 2f, s.h - m - PixelFont.height(small) / 2f, small * 2f, 0xFFFF3B30.toInt())
        val (recPx, chPx) = fit2("REC", small, "CH 01", small, s.w - 2 * m - small * 6, small * 3)
        s.text("REC", m + small * 6, s.h - m - PixelFont.height(recPx), recPx, WHITE)
        s.textRight("CH 01", s.w - m, s.h - m - PixelFont.height(chPx), chPx, WHITE)
        // Faint scan lines.
        var y = 0
        while (y < s.h) { s.rect(0, y, s.w, y + 1, INK, 0.12f); y += max(2, small) }
    }

    private fun viewfinder(s: Sketch, t: Float) {
        val short = unit(s)
        val inset = (short * 0.05f).roundToInt()
        val arm = (short * (0.07f + 0.05f * t)).roundToInt()
        val th = max(2, (short * 0.005f).roundToInt())
        s.brackets(inset, inset, s.w - inset, s.h - inset, arm, th, WHITE)
        val c = max(3, arm / 4)
        s.rect(s.w / 2 - c, s.h / 2 - th / 2, s.w / 2 + c, s.h / 2 + th - th / 2, WHITE)
        s.rect(s.w / 2 - th / 2, s.h / 2 - c, s.w / 2 + th - th / 2, s.h / 2 + c, WHITE)
        val dot = max(3, (short * 0.018f).roundToInt())
        s.disc((inset + arm / 2 + dot).toFloat(), (inset + arm / 2 + dot * 2).toFloat(), dot.toFloat(), 0xFFE53935.toInt())
        s.battery(s.w - inset - arm / 2 - max(12, (short * 0.07f).roundToInt()), inset + arm / 2 + dot, max(12, (short * 0.07f).roundToInt()), WHITE)
    }
}
