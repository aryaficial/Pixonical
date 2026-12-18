package com.mediastudio.image

import com.mediastudio.image.bg.MaskOps
import com.mediastudio.core.Undo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageLogicTest {
    @Test
    fun resizeKeepsAspect() {
        val src = Dimensions(4000, 3000)
        assertEquals(Dimensions(800, 600), ResizeMath.fromWidth(src, 800))
        assertEquals(Dimensions(800, 600), ResizeMath.fromHeight(src, 600))
        assertEquals(Dimensions(2000, 1500), ResizeMath.percent(src, 50.0))
        assertEquals(Dimensions(1440, 1080), ResizeMath.fit(src, Dimensions(1920, 1080)))
        assertNull(ResizeMath.problem(Dimensions(100, 100), 1_000_000))
        assertNotNull(ResizeMath.problem(Dimensions(0, 10), 1_000_000))
        assertNotNull(ResizeMath.problem(Dimensions(5000, 5000), 1_000_000))
    }

    /** A stand-in encoder whose output grows with quality and pixel count. */
    private fun fakeSize(q: Int, s: Float) = (1_000_000L * s * s * (0.1 + q / 100.0)).toLong()

    @Test
    fun targetSearchPrefersQualityOverScale() {
        var calls = 0
        val result = TargetSizeSearch.search(600_000, true) { q, s -> calls++; fakeSize(q, s) }
        assertTrue(result.met)
        assertEquals(1f, result.scale)
        assertTrue(result.bytes in 540_000..600_000)
        assertTrue(calls <= 10)
    }

    @Test
    fun targetSearchScalesWhenNeeded() {
        val result = TargetSizeSearch.search(50_000, true, ::fakeSize)
        assertTrue(result.met)
        assertTrue(result.scale < 1f)
        val lossless = TargetSizeSearch.search(100_000, false) { _, s -> (900_000 * s * s).toLong() }
        assertTrue(lossless.met)
    }

    @Test
    fun targetSearchReportsImpossibleTargets() {
        var calls = 0
        val result = TargetSizeSearch.search(10, true) { _, _ -> calls++; 5_000L }
        assertFalse(result.met)
        assertTrue(calls <= 12)
    }

    @Test
    fun cleanupRemovesSpecksAndFillsSmallHoles() {
        val w = 20
        val mask = ByteArray(w * w)
        for (y in 4..14) for (x in 4..14) mask[y * w + x] = 1
        mask[9 * w + 9] = 0 // pin hole
        mask[1 * w + 18] = 1 // speck
        MaskOps.cleanup(mask, w, w, minIsland = 5, maxHole = 5)
        assertEquals(1, mask[9 * w + 9].toInt())
        assertEquals(0, mask[1 * w + 18].toInt())
        assertEquals(1, mask[5 * w + 5].toInt())
    }

    @Test
    fun cleanupRespectsUserStrokesAndLargeHoles() {
        val w = 20
        val mask = ByteArray(w * w)
        for (y in 2..17) for (x in 2..17) mask[y * w + x] = 1
        for (y in 6..12) for (x in 6..12) mask[y * w + x] = 0
        mask[0] = 1
        val protect = ByteArray(w * w).also { it[0] = 1 }
        MaskOps.cleanup(mask, w, w, minIsland = 5, maxHole = 10, protect = protect)
        assertEquals(0, mask[9 * w + 9].toInt())
        assertEquals(1, mask[0].toInt())
    }

    @Test
    fun decontaminationRecoversForeground() {
        // 50% red over a green background.
        assertEquals(200, MaskOps.decontaminate(100, 0f, 0.5f, 1f))
        assertEquals(0, MaskOps.decontaminate(100, 200f, 0.5f, 1f))
        assertEquals(100, MaskOps.decontaminate(100, 0f, 1f, 1f))
    }

    @Test
    fun undoRedo() {
        var h = Undo(0).push(1).push(2)
        h = h.undo()
        assertEquals(1, h.present)
        assertTrue(h.canRedo)
        h = h.redo()
        assertEquals(2, h.present)
        h = h.undo().push(5)
        assertFalse(h.canRedo)
        assertEquals(1, h.undo().present)
    }
}
