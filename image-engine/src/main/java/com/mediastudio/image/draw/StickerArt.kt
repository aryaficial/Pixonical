package com.mediastudio.image.draw

/**
 * Gives flat sticker art a finish: big solid areas become soft light-to-shade gradients and large
 * ones get a gloss highlight, so stickers read as slightly rounded, glossy cut-outs instead of flat
 * colour. White, near-black and see-through fills (borders, outlines, shadows) are left alone.
 */
class ShadingPainter(private val inner: Painter) : Painter by inner {
    override fun fill(path: VPath, ink: Ink) {
        val solid = ink as? Ink.Solid
        val box = if (solid != null && shadeable(solid.color)) bounds(path) else null
        if (solid == null || box == null || box[2] - box[0] < MIN || box[3] - box[1] < MIN) {
            inner.fill(path, ink)
            return
        }
        val x0 = box[0]; val y0 = box[1]; val w = box[2] - x0; val h = box[3] - y0
        inner.fill(path, Ink.Linear(x0 + w * 0.2f, y0, x0 + w * 0.8f, y0 + h, intArrayOf(mix(solid.color, 0xFFFFFFFF.toInt(), 0.16f), solid.color, mix(solid.color, 0xFF000000.toInt(), 0.16f))))
        if (w >= GLOSS && h >= GLOSS) {
            inner.save()
            inner.clip(path)
            val r = maxOf(w, h) * 0.55f
            inner.fill(VPath().rect(x0 - 2, y0 - 2, w + 4, h + 4), Ink.Radial(x0 + w * 0.3f, y0 + h * 0.2f, r, intArrayOf(0x4DFFFFFF, 0x00FFFFFF)))
            inner.restore()
        }
    }

    private fun shadeable(c: Int): Boolean {
        val a = c ushr 24
        val r = (c shr 16) and 255; val g = (c shr 8) and 255; val b = c and 255
        if (a < 250) return false
        if (r > 238 && g > 238 && b > 238) return false
        if (r < 40 && g < 40 && b < 40) return false
        return true
    }

    private fun bounds(p: VPath): FloatArray? {
        var x0 = Float.MAX_VALUE; var y0 = Float.MAX_VALUE; var x1 = -Float.MAX_VALUE; var y1 = -Float.MAX_VALUE
        var any = false
        for (op in p.ops) {
            var i = 0
            while (i + 1 < op.v.size) {
                any = true
                x0 = minOf(x0, op.v[i]); x1 = maxOf(x1, op.v[i]); y0 = minOf(y0, op.v[i + 1]); y1 = maxOf(y1, op.v[i + 1])
                i += 2
            }
        }
        return if (any) floatArrayOf(x0, y0, x1, y1) else null
    }

    private fun mix(a: Int, b: Int, t: Float): Int {
        fun ch(s: Int) = ((((a shr s) and 255) * (1 - t) + ((b shr s) and 255) * t).toInt()).coerceIn(0, 255)
        return (a and 0xFF000000.toInt()) or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    private companion object {
        const val MIN = 26f
        const val GLOSS = 56f
    }
}

object StickerArt {
    /** Draws [sticker] with its finish. Hand-drawn art and the emoji pack get it; made stickers are bitmaps and don't. */
    fun draw(sticker: Sticker, painter: Painter) {
        val target = if (sticker.finish) ShadingPainter(painter) else painter
        sticker.draw.invoke(target)
    }
}
