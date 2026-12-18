package com.mediastudio.video

/** Pixel compositing for GIF overlays. */
object GifBlend {
    fun over(base: IntArray, top: IntArray) {
        for (i in 0 until minOf(base.size, top.size)) {
            val t = top[i]
            val a = t ushr 24
            if (a == 0) continue
            if (a == 255) { base[i] = t; continue }
            val b = base[i]
            val inv = 255 - a
            val r = (((t shr 16) and 255) * a + ((b shr 16) and 255) * inv) / 255
            val g = (((t shr 8) and 255) * a + ((b shr 8) and 255) * inv) / 255
            val bl = ((t and 255) * a + (b and 255) * inv) / 255
            base[i] = (255 shl 24) or (r shl 16) or (g shl 8) or bl
        }
    }
}
