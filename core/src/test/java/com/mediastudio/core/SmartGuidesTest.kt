package com.mediastudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmartGuidesTest {
    private fun guides(vararg t: GuideTarget, enabled: Boolean = true) =
        SmartGuides(1000f, 800f, t.toList(), threshold = 8f, enabled = enabled)

    @Test
    fun snapsCentreToCanvasCentre() {
        val s = guides().move(Box.around(496f, 405f, 50f, 50f))
        assertEquals(4f, s.dx, 0.01f)
        assertEquals(-5f, s.dy, 0.01f)
        assertTrue("Centred on the canvas" in s.hints)
        assertEquals(2, s.lines.count { it.kind == GuideKind.CANVAS_CENTRE })
    }

    @Test
    fun snapsEdgeToCanvasEdge() {
        val s = guides().move(Box(5f, 100f, 105f, 200f))
        assertEquals(-5f, s.dx, 0.01f)
        assertEquals(0f, s.dy, 0.01f)
        assertTrue("Aligned to canvas edge" in s.hints)
    }

    @Test
    fun nothingBeyondThreshold() {
        val s = guides().move(Box(100f, 100f, 200f, 200f))
        assertEquals(0f, s.dx, 0f); assertEquals(0f, s.dy, 0f)
        assertFalse(s.snapped)
        assertTrue(s.hints.isEmpty())
    }

    @Test
    fun sameAlignmentNamesTheOtherObject() {
        val other = GuideTarget(Box(600f, 100f, 700f, 200f), "Object 2")
        val s = guides(other).move(Box(100f, 103f, 200f, 203f))
        assertEquals(-3f, s.dy, 0.01f)
        assertTrue("Same horizontal alignment as Object 2" in s.hints)
    }

    @Test
    fun equalSpacingBetweenTwoObjects() {
        val a = GuideTarget(Box(100f, 100f, 200f, 200f), "A")
        val b = GuideTarget(Box(500f, 100f, 600f, 200f), "B")
        // The room between them is 300; a 100 wide box centred leaves 100 each side, so left = 300.
        val s = guides(a, b).move(Box(304f, 100f, 404f, 200f))
        assertEquals(-4f, s.dx, 0.01f)
        assertTrue("Equal spacing detected" in s.hints)
        assertTrue(s.measures.any { it.equal })
    }

    @Test
    fun sameGapAfterAPair() {
        val a = GuideTarget(Box(100f, 100f, 200f, 200f), "A")
        val b = GuideTarget(Box(260f, 100f, 360f, 200f), "B")
        val s = guides(a, b).move(Box(423f, 100f, 523f, 200f))
        assertEquals(-3f, s.dx, 0.01f)
        assertTrue("Equal spacing detected" in s.hints)
    }

    @Test
    fun disabledNeverSnapsOrDraws() {
        val s = guides(enabled = false).move(Box.around(498f, 400f, 50f, 50f))
        assertEquals(0f, s.dx, 0f); assertEquals(0f, s.dy, 0f)
        assertTrue(s.lines.isEmpty()); assertTrue(s.hints.isEmpty())
    }

    @Test
    fun distancesToCanvasEdges() {
        val s = guides().move(Box(100f, 300f, 200f, 400f))
        assertTrue(s.measures.any { it.value == 100f })
    }

    @Test
    fun scaleMeetsCanvasEdge() {
        // Centred on the canvas, half width 495: the right edge is 5 short of 500, so grow to meet it.
        val r = guides().scale(500f, 400f, 495f, 100f)
        assertEquals(500f / 495f, r.factor, 0.001f)
        assertTrue(r.lines.isNotEmpty())
    }

    @Test
    fun scaleLeavesFarSizesAlone() {
        val r = guides().scale(500f, 400f, 200f, 100f)
        assertEquals(1f, r.factor, 0f)
    }

    @Test
    fun angleSnapsNear45s() {
        val g = guides()
        assertEquals(90f, g.angle(88.5f).first, 0.01f)
        assertEquals("Angle 90°", g.angle(88.5f).second)
        assertEquals(20f, g.angle(20f).first, 0.01f)
        assertNull(g.angle(20f).second)
            }

    @Test
    fun unionAndPointsBoxes() {
        val u = Box.union(listOf(Box(0f, 0f, 10f, 10f), Box(20f, 5f, 30f, 40f)))
        assertEquals(Box(0f, 0f, 30f, 40f), u)
        assertEquals(Box(1f, 2f, 5f, 9f), Box.of(listOf(1f to 9f, 5f to 2f, 3f to 4f)))
    }
}
