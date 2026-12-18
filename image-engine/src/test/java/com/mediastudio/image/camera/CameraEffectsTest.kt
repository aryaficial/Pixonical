package com.mediastudio.image.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraEffectsTest {
    private fun grey(w: Int, h: Int, v: Int = 0x80) = Pixels(IntArray(w * h) { (255 shl 24) or (v shl 16) or (v shl 8) or v }, w, h)

    @Test fun noBorderReturnsTheSame() {
        val p = grey(10, 10)
        assertSame(p, CameraEffects.border(p, BorderStyle.NONE, 0.5f))
    }

    @Test fun borderKeepsTheSizeAndFramesTheEdge() {
        val p = grey(100, 80, 0x10)
        val out = CameraEffects.border(p, BorderStyle.PHOTO_WHITE, 0.5f)
        assertEquals(100, out.width)
        assertEquals(80, out.height)
        assertEquals(0xFFFFFFFF.toInt(), out.data[0])
        assertEquals(p.data[40 * 100 + 50], out.data[40 * 100 + 50])
    }

    @Test fun blackPrintIsBlackAtTheEdge() {
        val out = CameraEffects.border(grey(100, 100), BorderStyle.PHOTO_BLACK, 0.5f)
        assertTrue((out.data[0] and 255) < 0x20)
    }

    @Test fun overlayIsClearInTheMiddleAndMatchesTheBorder() {
        val w = 120
        val h = 90
        val clock = Clock(2026, 12, 7, 10, 30, 0)
        val over = CameraEffects.overlay(w, h, BorderStyle.PHOTO_WHITE, 0.5f, clock, null, null, 0)
        assertEquals(0, over[(h / 2) * w + w / 2])
        // Laying the overlay over a picture gives what drawing the border on it gives.
        val picture = grey(w, h, 0x30)
        val direct = CameraEffects.border(picture, BorderStyle.PHOTO_WHITE, 0.5f, clock)
        for (i in intArrayOf(0, 5 * w + 5, (h / 2) * w + w / 2, w * h - 1)) {
            val o = over[i]
            val a = (o ushr 24) / 255f
            val r = (0x30 * (1 - a) + ((o shr 16) and 255)).toInt().coerceIn(0, 255)
            assertTrue(kotlin.math.abs(r - ((direct.data[i] shr 16) and 255)) <= 2)
        }
    }

    @Test fun everyBorderKeepsTheSizeAndAddsSomething() {
        for (style in BorderStyle.entries.filter { it != BorderStyle.NONE }) {
            val out = CameraEffects.border(grey(160, 120), style, 0.5f, Clock(2026, 12, 7, 10, 30, 5))
            assertEquals(160, out.width)
            assertEquals(120, out.height)
            assertTrue("$style changes nothing", out.data.any { it != grey(1, 1).data[0] })
        }
    }

    @Test fun fisheyeKeepsSizeAndCentre() {
        val p = grey(64, 48, 0x40)
        val out = CameraEffects.fisheye(p, 0.8f)
        assertEquals(64, out.width)
        assertEquals(48, out.height)
        assertEquals(p.data[24 * 64 + 32], out.data[24 * 64 + 32])
    }

    @Test fun fisheyeWithNoStrengthIsUntouched() {
        val p = grey(8, 8)
        assertSame(p, CameraEffects.fisheye(p, 0f))
    }
}
