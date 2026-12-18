package com.mediastudio.image.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PerspectiveFitTest {
    @Test fun `homography inverse returns the starting point`() {
        val q = Quad.keystone(0.7f, -0.3f)
        val h = Homography.fromUnitSquare(DoubleArray(8) { q.p[it].toDouble() })
        for (u in listOf(0.1, 0.5, 0.9)) for (v in listOf(0.2, 0.6, 0.95)) {
            val (bu, bv) = h.inverse(h.x(u, v), h.y(u, v))
            assertEquals(u, bu, 1e-6)
            assertEquals(v, bv, 1e-6)
        }
    }

    @Test fun `untouched picture needs no change`() {
        assertTrue(PerspectiveFit.sourceQuad(Quad(), 1000, 800).isFull)
    }

    @Test fun `inscribed rectangle of a trapezoid lies inside it and is upright`() {
        val trapezoid = Quad.keystone(1f, 0f)
        val box = PerspectiveFit.inscribed(trapezoid)
        // The left edge runs from x = reach at the top to 0 at the bottom, the right edge mirrors it.
        val edge = Quad.REACH * (1f - box.top)
        assertTrue(box.left >= edge - 1e-3f)
        assertTrue(box.right <= 1f - edge + 1e-3f)
        assertTrue(box.height > 0.5f)
    }

    @Test fun `source area stays inside the picture and is a valid shape`() {
        for (v in -10..10 step 5) for (h in -10..10 step 5) {
            val q = PerspectiveFit.sourceQuad(Quad.keystone(v / 10f, h / 10f), 4000, 3000)
            q.p.forEach { assertTrue(it in 0f..1f) }
            if (v != 0 || h != 0) assertTrue("$v $h", q.isValid)
        }
    }

    @Test fun `result keeps the shape that was previewed`() {
        val q = PerspectiveFit.sourceQuad(Quad.keystone(0.6f, 0f), 4000, 3000)
        val box = PerspectiveFit.inscribed(Quad.keystone(0.6f, 0f))
        val (w, h) = Perspective.outputSize(q, 4000, 3000)
        assertEquals(box.width * 4000 / (box.height * 3000), w.toFloat() / h, 0.02f)
    }
}
