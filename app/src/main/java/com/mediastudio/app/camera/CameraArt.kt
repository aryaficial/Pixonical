package com.mediastudio.app.camera

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.nativeCanvas
import com.mediastudio.image.camera.Body
import com.mediastudio.image.camera.DigicamCamera

/** Colours of one camera model: the body, a second tone for trim, and the small printed label. */
private class Paintwork(val body: Color, val trim: Color, val label: String = "", val labelColor: Color = Color(0xFF6B6F76))

private fun c(hex: Long) = Color(0xFF000000 or hex)

private val WORK: Map<String, Paintwork> = mapOf(
    "fujix" to Paintwork(c(0x1B1C1F), c(0xC9CCD1), "", Color.White),
    "sr45" to Paintwork(c(0x474B52), c(0x8A8F98), "SR45", Color(0xFFD9DCE1)),
    "nokia" to Paintwork(c(0xE8E9EC), c(0xC62E3A), "NOKIA", c(0x1F4E9C)),
    "s5" to Paintwork(c(0xF2F2F0), c(0xD9B98F)),
    "s4" to Paintwork(c(0xF7F7F7), c(0xB7BBC2)),
    "motorola" to Paintwork(c(0xB8BCC4), c(0x2A2C31), "M", Color.White),
    "fino35" to Paintwork(c(0xEFE3C8), c(0x2B2B2B), "KAPI", c(0x7A6A48)),
    "dv" to Paintwork(c(0x5D6168), c(0x3D4046), "DV", Color(0xFFD9DCE1)),
    "canon" to Paintwork(c(0xCFD2D8), c(0x8B909A), "Canon", c(0x555A63)),
    "sx40" to Paintwork(c(0x8E96B8), c(0x2E3350), "MEGA PIXEL", Color(0xFF2E3350)),
    "ccd" to Paintwork(c(0xE9EAEE), c(0x9CA1AB), "CCD", c(0x4A4F58)),
    "fsa" to Paintwork(c(0x1E1E20), c(0xE8B33A), "KAPI", Color.White),
    "kodaka1" to Paintwork(c(0xF4F4F1), c(0xC9CBD0), "KAPI", c(0x2C2F36)),
    "gr2" to Paintwork(c(0x8C9097), c(0x2A2C31), "GR", c(0xD62F3A)),
    "pola" to Paintwork(c(0x7F8FA0), c(0x2C3440), "KAPI", Color.White),
    "konica" to Paintwork(c(0xD8D2C4), c(0x6C6659), "KAPI", c(0x4D473A)),
    "kodak200" to Paintwork(c(0xF2C230), c(0x2E7D32), "200", c(0x7A1F1F)),
    "dcr" to Paintwork(c(0x9FA4AC), c(0x30343B), "DCR", c(0x30343B)),
    "mm8" to Paintwork(c(0xE9A21F), c(0x3A2A12), "8mm", Color.White),
    "webcam" to Paintwork(c(0xE5E6E9), c(0x3C3F46)),
    "slr90" to Paintwork(c(0x1A1B1E), c(0xB9BDC4), "SLR", Color.White),
    "slim" to Paintwork(c(0xC4C8D0), c(0x7E838D), "SLIM", c(0x40454E)),
    "flip2" to Paintwork(c(0xC94A7A), c(0x2A2C31), "", Color.White),
    "nightccd" to Paintwork(c(0x2A2E3A), c(0x7E86A8), "NIGHT", Color(0xFFB8C0E0)),
    "booth" to Paintwork(c(0xE7E3DA), c(0x2C2C2C), "", Color.White),
    "silver" to Paintwork(c(0xD8DBE0), c(0x9BA0AA)),
    "teal" to Paintwork(c(0x2F8F8B), c(0x1A2D2C), "KAPI", Color.White),
    "sleepover" to Paintwork(c(0xE86AA4), c(0x7F3A5E), "FUN", Color.White),
    "minipola" to Paintwork(c(0xF0A6C4), c(0xFFFFFF), "mini", Color.White),
    "zoom60" to Paintwork(c(0x3E5C9A), c(0xC9CEDA), "60x", Color.White),
    "hk90s" to Paintwork(c(0xEA9A92), c(0xC8625A), "HD", Color.White),
    "q10" to Paintwork(c(0x8FCBB8), c(0x2C5E52), "13:14", c(0x2C5E52)),
    "hdc" to Paintwork(c(0xF2F3F5), c(0x2E3036), "KAPI", c(0x6B6F76)),
    "preel" to Paintwork(c(0xC8312B), c(0xF2F2F2), "Photo-Reel", Color.White),
)

private fun workOf(camera: DigicamCamera): Paintwork = WORK[camera.id] ?: Paintwork(c(0xD0D3D8), c(0x4A4F58))

/** A small illustration of a camera, in the colours of its model. Drawn, not tinted, so it keeps its colours. */
@Composable
fun CameraArt(camera: DigicamCamera, modifier: Modifier = Modifier) {
    val work = workOf(camera)
    val body = camera.body
    Canvas(modifier.aspectRatio(1.25f)) {
        val u = size.width / 100f
        Sketch(this, u).draw(body, work)
    }
}

private class Sketch(val s: DrawScope, val u: Float) {
    fun o(x: Float, y: Float) = Offset(x * u, y * u)
    fun sz(w: Float, h: Float) = Size(w * u, h * u)

    fun shade(base: Color, by: Float): Color {
        fun ch(v: Float) = (v * by).coerceIn(0f, 1f)
        return Color(ch(base.red), ch(base.green), ch(base.blue), base.alpha)
    }

    /** A body part with a soft vertical gradient and a thin highlight along its top edge. */
    fun slab(x: Float, y: Float, w: Float, h: Float, r: Float, color: Color) {
        s.drawRoundRect(
            Brush.verticalGradient(listOf(shade(color, 1.12f), color, shade(color, 0.82f)), startY = y * u, endY = (y + h) * u),
            o(x, y), sz(w, h), CornerRadius(r * u),
        )
        s.drawRoundRect(
            Color.White.copy(alpha = 0.28f), o(x + r * 0.5f, y + 0.8f), sz(w - r, 1.2f), CornerRadius(0.6f * u),
        )
    }

    fun shadowUnder(x: Float, y: Float, w: Float, h: Float) {
        s.drawOval(Color.Black.copy(alpha = 0.18f), o(x, y), sz(w, h))
    }

    /** A lens with metal rings, deep glass and a reflection. */
    fun lens(cx: Float, cy: Float, r: Float, ring: Color = Color(0xFFB9BDC4)) {
        s.drawCircle(Color(0xFF111215), r * u, o(cx, cy))
        s.drawCircle(
            Brush.linearGradient(listOf(shade(ring, 1.2f), shade(ring, 0.6f)), o(cx - r, cy - r), o(cx + r, cy + r)),
            r * 0.9f * u, o(cx, cy),
        )
        s.drawCircle(Color(0xFF15161A), r * 0.72f * u, o(cx, cy))
        s.drawCircle(
            Brush.radialGradient(
                listOf(Color(0xFF3B5BA8), Color(0xFF1A2347), Color(0xFF0B0D16)),
                center = o(cx - r * 0.1f, cy - r * 0.1f), radius = r * 0.6f * u,
            ),
            r * 0.55f * u, o(cx, cy),
        )
        s.drawCircle(Color.White.copy(alpha = 0.75f), r * 0.14f * u, o(cx - r * 0.25f, cy - r * 0.28f))
        s.drawCircle(Color(0xFF7F8FD0).copy(alpha = 0.5f), r * 0.08f * u, o(cx + r * 0.22f, cy + r * 0.2f))
    }

    fun text(text: String, x: Float, y: Float, size: Float, color: Color, bold: Boolean = true, center: Boolean = true) {
        if (text.isEmpty()) return
        val paint = android.graphics.Paint().apply {
            isAntiAlias = true
            textSize = size * u
            this.color = android.graphics.Color.argb(
                (color.alpha * 255).toInt(), (color.red * 255).toInt(), (color.green * 255).toInt(), (color.blue * 255).toInt(),
            )
            typeface = if (bold) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
            textAlign = if (center) android.graphics.Paint.Align.CENTER else android.graphics.Paint.Align.LEFT
        }
        s.drawContext.canvas.nativeCanvas.drawText(text, x * u, y * u, paint)
    }

    fun led(x: Float, y: Float, color: Color) {
        s.drawCircle(color, 1.6f * u, o(x, y))
    }

    fun draw(body: Body, w: Paintwork) {
        when (body) {
            Body.RANGEFINDER -> rangefinder(w)
            Body.HANDYCAM -> handycam(w)
            Body.DV -> dv(w)
            Body.CANDYBAR -> candybar(w)
            Body.QWERTY -> qwerty(w)
            Body.SLAB -> slabPhone(w)
            Body.FLIP -> flip(w)
            Body.FILM_COMPACT -> filmCompact(w)
            Body.COMPACT -> compact(w)
            Body.DISPOSABLE -> disposable(w)
            Body.PREMIUM -> premium(w)
            Body.INSTANT -> instant(w)
            Body.SUPER8 -> super8(w)
            Body.WEBCAM -> webcam(w)
            Body.SLR -> slr(w)
            Body.VIEWER -> viewer(w)
        }
    }

    private fun rangefinder(w: Paintwork) {
        shadowUnder(10f, 74f, 80f, 5f)
        slab(8f, 26f, 84f, 46f, 6f, w.body)
        slab(8f, 20f, 84f, 14f, 4f, w.trim)
        s.drawCircle(Color(0xFFD33A3A), 4f * u, o(24f, 14f)); s.drawCircle(Color.White.copy(alpha = 0.4f), 1.3f * u, o(23f, 12.8f))
        slab(60f, 14f, 20f, 8f, 2f, w.trim)
        slab(14f, 38f, 12f, 8f, 2f, shade(w.trim, 0.7f))
        lens(52f, 52f, 22f, w.trim)
        slab(72f, 38f, 14f, 8f, 2f, Color(0xFF2A2C31))
    }

    private fun handycam(w: Paintwork) {
        shadowUnder(8f, 74f, 84f, 5f)
        slab(30f, 22f, 60f, 46f, 8f, w.body)
        slab(52f, 16f, 30f, 10f, 4f, shade(w.body, 0.9f))
        slab(6f, 28f, 34f, 34f, 10f, shade(w.body, 0.88f))
        lens(23f, 45f, 15f, w.trim)
        slab(64f, 28f, 24f, 26f, 4f, w.trim)
        s.drawRoundRect(Color(0xFF101114), o(66f, 30.5f), sz(20f, 21f), CornerRadius(2.5f * u))
        s.drawRoundRect(Color.White.copy(alpha = 0.12f), o(67f, 31.5f), sz(8f, 19f), CornerRadius(2f * u))
        text(w.label, 62f, 63f, 5.2f, w.labelColor)
        led(84f, 22f, Color(0xFFE5483B))
        slab(42f, 62f, 40f, 5f, 2f, shade(w.body, 0.78f))
    }

    private fun dv(w: Paintwork) {
        shadowUnder(8f, 74f, 84f, 5f)
        slab(44f, 24f, 46f, 42f, 9f, w.trim)
        slab(8f, 14f, 44f, 54f, 18f, w.body)
        lens(30f, 40f, 19f, Color(0xFF9AA0AA))
        text("60x", 28f, 18f, 5f, w.labelColor)
        text(w.label, 70f, 42f, 8f, w.labelColor)
        s.drawRoundRect(Color(0xFF111215), o(58f, 50f), sz(24f, 7f), CornerRadius(2f * u))
    }

    private fun candybar(w: Paintwork) {
        shadowUnder(30f, 76f, 40f, 4f)
        slab(31f, 4f, 38f, 70f, 8f, w.body)
        s.drawRoundRect(Color(0xFF1F4E9C), o(35f, 11f), sz(30f, 24f), CornerRadius(3f * u))
        s.drawRoundRect(Color.White.copy(alpha = 0.9f), o(36.5f, 12.5f), sz(27f, 21f), CornerRadius(2f * u))
        text(w.label, 50f, 26f, 5.5f, w.labelColor)
        s.drawCircle(shade(w.body, 0.7f), 7f * u, o(50f, 49f))
        s.drawCircle(shade(w.body, 0.95f), 5.2f * u, o(50f, 49f))
        for (i in 0..2) for (j in 0..1) slab(38f + i * 8.5f, 60f + j * 6f, 7f, 4.5f, 1.5f, shade(w.body, 0.78f))
        slab(31f, 36f, 38f, 3f, 1f, w.trim)
        s.drawCircle(Color(0xFF111215), 3f * u, o(50f, 7f))
    }

    private fun qwerty(w: Paintwork) {
        shadowUnder(18f, 76f, 64f, 4f)
        slab(18f, 6f, 64f, 68f, 8f, w.body)
        s.drawRoundRect(Color(0xFF0D1B1A), o(23f, 10f), sz(54f, 30f), CornerRadius(3f * u))
        s.drawRoundRect(
            Brush.verticalGradient(listOf(Color(0xFFB7E3D4), Color(0xFF6FB39E)), startY = 11f * u, endY = 38f * u),
            o(24.5f, 11.5f), sz(51f, 27f), CornerRadius(2f * u),
        )
        text(w.label, 50f, 28f, 10f, w.labelColor)
        text("KAPI", 50f, 35f, 4f, w.labelColor, bold = false)
        for (row in 0..2) for (col in 0..4) {
            slab(23f + col * 11f, 45f + row * 8.5f, 9f, 6.5f, 2f, shade(w.body, if ((row + col) % 2 == 0) 0.85f else 0.78f))
        }
    }

    private fun slabPhone(w: Paintwork) {
        shadowUnder(30f, 76f, 40f, 4f)
        slab(28f, 4f, 44f, 70f, 10f, w.body)
        s.drawRoundRect(w.trim.copy(alpha = 0.85f), o(31f, 40f), sz(38f, 31f), CornerRadius(6f * u))
        lens(41f, 17f, 7.5f, Color(0xFFB9BDC4))
        s.drawCircle(Color(0xFFFFF3C4), 2.4f * u, o(58f, 12f))
        s.drawCircle(Color(0xFF6B6F76).copy(alpha = 0.5f), 1.2f * u, o(58f, 20f))
        text("KAPI", 50f, 58f, 5f, Color.White.copy(alpha = 0.7f))
    }

    private fun flip(w: Paintwork) {
        shadowUnder(30f, 76f, 40f, 4f)
        slab(32f, 38f, 36f, 36f, 6f, shade(w.body, 0.92f))
        slab(31f, 4f, 38f, 38f, 7f, w.body)
        s.drawRoundRect(Color(0xFF14151A), o(37f, 9f), sz(26f, 16f), CornerRadius(2f * u))
        lens(50f, 33f, 4.5f, w.trim)
        for (i in 0..2) for (j in 0..2) slab(37f + i * 9f, 47f + j * 7f, 8f, 5f, 2f, w.trim.copy(alpha = 0.9f))
        s.drawRoundRect(Color(0xFF2A2C31), o(44f, 41f), sz(12f, 3f), CornerRadius(1.5f * u))
    }

    private fun filmCompact(w: Paintwork) {
        shadowUnder(8f, 74f, 84f, 5f)
        slab(8f, 20f, 84f, 50f, 8f, w.body)
        slab(8f, 16f, 84f, 9f, 3f, shade(w.body, 0.92f))
        s.drawRoundRect(Color(0xFF9A8A5E), o(14f, 28f), sz(16f, 10f), CornerRadius(2f * u))
        s.drawRoundRect(Color.White.copy(alpha = 0.5f), o(15f, 29f), sz(14f, 4f), CornerRadius(1.5f * u))
        lens(50f, 46f, 19f, Color(0xFF3A3A3C))
        s.drawRoundRect(Color(0xFFE9E1CD), o(70f, 28f), sz(18f, 9f), CornerRadius(2f * u))
        text(w.label, 78f, 60f, 5f, w.labelColor)
        s.drawCircle(Color(0xFFC73B2E), 3.2f * u, o(22f, 14f))
    }

    private fun compact(w: Paintwork) {
        shadowUnder(8f, 74f, 84f, 5f)
        slab(8f, 20f, 84f, 50f, 7f, w.body)
        slab(8f, 20f, 84f, 8f, 4f, shade(w.body, 1.05f))
        lens(38f, 47f, 18f, w.trim)
        s.drawRoundRect(Color(0xFFF3F1E8), o(66f, 26f), sz(16f, 8f), CornerRadius(2f * u))
        s.drawRoundRect(Color(0xFF14151A), o(64f, 40f), sz(20f, 16f), CornerRadius(2.5f * u))
        s.drawRoundRect(Color(0xFF2A4B7A).copy(alpha = 0.5f), o(65.5f, 41.5f), sz(17f, 13f), CornerRadius(2f * u))
        text(w.label, 74f, 65f, 4.8f, w.labelColor)
        s.drawCircle(Color(0xFFD33A3A), 2.6f * u, o(80f, 15f))
    }

    private fun disposable(w: Paintwork) {
        shadowUnder(10f, 74f, 80f, 5f)
        slab(8f, 18f, 84f, 52f, 6f, w.trim)
        slab(12f, 22f, 76f, 44f, 4f, w.body)
        slab(34f, 10f, 32f, 12f, 3f, Color(0xFF2A2C31))
        s.drawRoundRect(Color(0xFFF3F1E8), o(14f, 25f), sz(18f, 9f), CornerRadius(2f * u))
        lens(50f, 46f, 15f, Color(0xFF3A3A3C))
        text(w.label, 77f, 38f, 8f, w.labelColor)
        s.drawRoundRect(w.labelColor.copy(alpha = 0.5f), o(66f, 52f), sz(20f, 2f), CornerRadius(1f * u))
        s.drawCircle(Color(0xFFD9D9D9), 4f * u, o(84f, 14f))
    }

    private fun premium(w: Paintwork) {
        shadowUnder(8f, 74f, 84f, 5f)
        slab(8f, 22f, 84f, 48f, 5f, w.trim)
        slab(8f, 22f, 36f, 48f, 5f, w.body)
        slab(30f, 12f, 22f, 12f, 2f, shade(w.trim, 1.1f))
        lens(58f, 47f, 20f, Color(0xFF9A9EA6))
        s.drawCircle(Color(0xFFD62F3A), 22f * u, o(58f, 47f), style = androidx.compose.ui.graphics.drawscope.Stroke(1.2f * u))
        text(w.label, 18f, 62f, 8f, w.labelColor)
        s.drawCircle(Color(0xFFE5483B), 2.2f * u, o(86f, 18f))
    }

    private fun instant(w: Paintwork) {
        shadowUnder(10f, 76f, 80f, 4f)
        slab(10f, 24f, 80f, 48f, 8f, Color(0xFFF1F1F1))
        slab(10f, 12f, 80f, 20f, 6f, w.body)
        s.drawRoundRect(Color(0xFF111215), o(18f, 15f), sz(14f, 9f), CornerRadius(2f * u))
        s.drawRoundRect(Color(0xFFFFE9A8), o(68f, 15f), sz(14f, 9f), CornerRadius(2f * u))
        lens(50f, 48f, 19f, w.trim)
        val rainbow = listOf(0xE5483B, 0xF2A33A, 0xF2D83A, 0x5BBF6A, 0x3A7BD5)
        rainbow.forEachIndexed { i, col -> s.drawRect(c(col.toLong()), o(10f, 27f + i * 1.4f), sz(14f, 1.4f)) }
        text(w.label, 77f, 64f, 5f, Color(0xFF6B6F76))
    }

    private fun super8(w: Paintwork) {
        shadowUnder(10f, 76f, 80f, 4f)
        slab(10f, 26f, 56f, 40f, 8f, w.body)
        slab(62f, 28f, 22f, 30f, 6f, shade(w.body, 0.9f))
        lens(78f, 44f, 12f, Color(0xFFB9BDC4))
        slab(12f, 62f, 22f, 12f, 3f, w.trim)
        s.drawCircle(Color(0xFFD33A3A), 7f * u, o(26f, 44f))
        s.drawCircle(Color(0xFF8E1F1F), 4f * u, o(26f, 44f))
        text(w.label, 46f, 40f, 8f, w.labelColor)
        s.drawCircle(shade(w.body, 0.7f), 11f * u, o(28f, 18f)); s.drawCircle(w.trim, 7.5f * u, o(28f, 18f))
        s.drawCircle(shade(w.body, 0.7f), 11f * u, o(50f, 16f)); s.drawCircle(w.trim, 7.5f * u, o(50f, 16f))
    }

    private fun webcam(w: Paintwork) {
        shadowUnder(24f, 76f, 52f, 4f)
        slab(32f, 56f, 36f, 16f, 6f, w.trim)
        slab(42f, 46f, 16f, 14f, 3f, shade(w.body, 0.8f))
        s.drawCircle(w.body, 26f * u, o(50f, 28f))
        s.drawCircle(Color(0xFFB9BDC4), 20f * u, o(50f, 28f))
        lens(50f, 28f, 16f, Color(0xFF3A3A3C))
        led(50f, 7f, Color(0xFF5BD39A))
    }

    private fun slr(w: Paintwork) {
        shadowUnder(6f, 74f, 88f, 5f)
        slab(6f, 28f, 88f, 42f, 6f, w.body)
        slab(34f, 10f, 32f, 22f, 6f, shade(w.body, 1.15f))
        slab(6f, 28f, 88f, 8f, 3f, w.trim)
        slab(10f, 36f, 14f, 30f, 4f, shade(w.body, 0.75f))
        lens(50f, 50f, 22f, w.trim)
        s.drawRoundRect(Color(0xFFD33A3A), o(78f, 22f), sz(8f, 5f), CornerRadius(2f * u))
        text(w.label, 80f, 48f, 6f, w.labelColor)
        s.drawRoundRect(Color(0xFFFFF3C4), o(44f, 12f), sz(12f, 5f), CornerRadius(1.5f * u))
    }

    private fun viewer(w: Paintwork) {
        shadowUnder(10f, 76f, 80f, 4f)
        slab(10f, 22f, 80f, 48f, 14f, w.body)
        s.drawRoundRect(w.trim, o(14f, 14f), sz(72f, 12f), CornerRadius(6f * u))
        s.drawRoundRect(Color(0xFF3A1210), o(20f, 36f), sz(24f, 14f), CornerRadius(3f * u))
        s.drawRoundRect(Color(0xFF3A1210), o(56f, 36f), sz(24f, 14f), CornerRadius(3f * u))
        s.drawRoundRect(Color.White.copy(alpha = 0.18f), o(22f, 38f), sz(10f, 10f), CornerRadius(2f * u))
        s.drawRoundRect(Color.White.copy(alpha = 0.18f), o(58f, 38f), sz(10f, 10f), CornerRadius(2f * u))
        text(w.label, 50f, 63f, 6f, w.labelColor)
        s.drawCircle(w.trim, 4f * u, o(14f, 16f))
        slab(44f, 4f, 12f, 12f, 4f, shade(w.body, 0.8f))
    }
}
