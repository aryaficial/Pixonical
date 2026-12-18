package com.mediastudio.image.studio

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LiquifyTest {
    private val w = 120
    private val h = 90

    /** Pixels whose colour encodes their own position, so every move can be seen. */
    private fun grid() = IntArray(w * h) { (0xFF shl 24) or ((it % w) shl 8) or (it / w) }

    private fun editor(): LiquifyEditor {
        val (c, r) = LiquifyEditor.grid(w, h)
        return LiquifyEditor(c, r, h.toFloat() / w)
    }

    @Test fun `an untouched field leaves the picture as it was`() {
        val e = editor()
        assertTrue(e.field().isIdentity)
        assertArrayEquals(grid(), Liquify.render(grid(), w, h, e.field()))
    }

    @Test fun `warp drags the colour under the brush along with the finger`() {
        val e = editor()
        e.beginStroke()
        repeat(12) { e.brush(WarpBrush.WARP, 0.5f, 0.375f, 0.3f, 1f, 0.01f, 0f) }
        val out = Liquify.render(grid(), w, h, e.field())
        // The centre now shows what used to be to its left, so its x coordinate is smaller.
        val centre = out[45 * w + 60]
        assertTrue("x ${(centre shr 8) and 0xFF}", ((centre shr 8) and 0xFF) < 58)
        // Far from the brush nothing moved.
        assertEquals(grid()[2 * w + 2], out[2 * w + 2])
    }

    @Test fun `squeeze and inflate move colours in opposite directions`() {
        val squeeze = editor()
        val inflate = editor()
        repeat(10) {
            squeeze.brush(WarpBrush.SQUEEZE, 0.5f, 0.375f, 0.3f, 1f)
            inflate.brush(WarpBrush.INFLATE, 0.5f, 0.375f, 0.3f, 1f)
        }
        val a = Liquify.render(grid(), w, h, squeeze.field())[45 * w + 80]
        val b = Liquify.render(grid(), w, h, inflate.field())[45 * w + 80]
        // A point right of the centre reads from further out when squeezed, nearer in when inflated.
        assertTrue(((a shr 8) and 0xFF) > 80)
        assertTrue(((b shr 8) and 0xFF) < 80)
    }

    @Test fun `swirl directions turn the picture opposite ways`() {
        val cw = editor()
        val ccw = editor()
        repeat(10) {
            cw.brush(WarpBrush.SWIRL_CW, 0.5f, 0.375f, 0.3f, 1f)
            ccw.brush(WarpBrush.SWIRL_CCW, 0.5f, 0.375f, 0.3f, 1f)
        }
        val a = Liquify.render(grid(), w, h, cw.field())[45 * w + 80]
        val b = Liquify.render(grid(), w, h, ccw.field())[45 * w + 80]
        assertNotEquals(a, b)
        val ay = a and 0xFF
        val by = b and 0xFF
        assertTrue("$ay $by", (ay - 45) * (by - 45) < 0)
    }

    @Test fun `restore brings the original back`() {
        val e = editor()
        repeat(10) { e.brush(WarpBrush.SQUEEZE, 0.5f, 0.375f, 0.3f, 1f) }
        assertFalse(e.field().isIdentity)
        repeat(80) { e.brush(WarpBrush.RESTORE, 0.5f, 0.375f, 0.35f, 1f) }
        assertTrue(e.field().dx.all { kotlin.math.abs(it) < 0.002f })
    }

    @Test fun `undo and redo step through whole strokes`() {
        val e = editor()
        e.beginStroke()
        repeat(5) { e.brush(WarpBrush.WARP, 0.5f, 0.375f, 0.3f, 1f, 0.02f, 0f) }
        val after = e.field()
        assertTrue(e.canUndo)
        assertTrue(e.undo())
        assertTrue(e.field().isIdentity)
        assertTrue(e.redo())
        assertArrayEquals(after.dx, e.field().dx, 0f)
        e.reset()
        assertTrue(e.field().isIdentity)
        assertTrue(e.undo())
        assertArrayEquals(after.dx, e.field().dx, 0f)
    }

    @Test fun `partial render matches the full render`() {
        val e = editor()
        repeat(6) { e.brush(WarpBrush.SWIRL_CW, 0.4f, 0.3f, 0.25f, 1f) }
        val full = Liquify.render(grid(), w, h, e.field())
        val part = grid()
        Liquify.renderArea(grid(), w, h, e.field(), part, 20, 10, 80, 60)
        for (y in 10 until 60) for (x in 20 until 80) assertEquals(full[y * w + x], part[y * w + x])
    }

    @Test fun `brush far from the picture changes nothing`() {
        assertEquals(null, editor().brush(WarpBrush.WARP, 5f, 5f, 0.1f, 1f, 0.1f, 0f))
    }

    @Test fun `grid size is limited`() {
        val (c, r) = LiquifyEditor.grid(8000, 6000)
        assertTrue(c <= 120 && r <= 120 && c >= 12 && r >= 12)
    }
}
