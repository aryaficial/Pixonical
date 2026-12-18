package com.mediastudio.image.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeystoneTest {
    @Test fun `centre position leaves the picture whole`() {
        assertEquals(Quad(), Quad.keystone(0f, 0f))
    }

    @Test fun `vertical slider moves only the top or the bottom corners inward`() {
        val up = Quad.keystone(1f, 0f)
        assertEquals(Quad.REACH, up.p[0], 1e-6f)
        assertEquals(1f - Quad.REACH, up.p[2], 1e-6f)
        assertEquals(0f, up.p[6], 1e-6f)
        val down = Quad.keystone(-1f, 0f)
        assertEquals(Quad.REACH, down.p[6], 1e-6f)
        assertEquals(0f, down.p[0], 1e-6f)
    }

    @Test fun `horizontal slider moves the side corners inward`() {
        val q = Quad.keystone(0f, 1f)
        assertEquals(Quad.REACH, q.p[1], 1e-6f)
        assertEquals(1f - Quad.REACH, q.p[7], 1e-6f)
        assertEquals(1f, q.p[5], 1e-6f)
    }

    @Test fun `every slider position gives a usable area`() {
        for (v in -10..10) for (h in -10..10) assertTrue("$v $h", Quad.keystone(v / 10f, h / 10f).isValid)
    }
}
