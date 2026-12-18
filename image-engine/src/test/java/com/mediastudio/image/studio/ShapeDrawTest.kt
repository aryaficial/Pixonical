package com.mediastudio.image.studio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ShapeDrawTest {
    @Test fun closedShapesEndWhereTheyBegan() {
        for (s in listOf(DrawShape.RECTANGLE, DrawShape.ELLIPSE, DrawShape.TRIANGLE, DrawShape.DIAMOND, DrawShape.STAR, DrawShape.HEART)) {
            val p = ShapeDraw.outline(s, 10f, 20f, 110f, 90f)
            assertEquals("$s", p[0], p[p.size - 2], 0.01f)
            assertEquals("$s", p[1], p[p.size - 1], 0.01f)
        }
    }

    @Test fun everyShapeStaysInsideItsBox() {
        for (s in DrawShape.entries.filter { it != DrawShape.ARROW && it != DrawShape.FREE }) {
            val p = ShapeDraw.outline(s, 110f, 90f, 10f, 20f)
            for (i in p.indices step 2) {
                assertTrue("$s x ${p[i]}", p[i] in 9.9f..110.1f)
                assertTrue("$s y ${p[i + 1]}", p[i + 1] in 19.9f..90.1f)
            }
        }
    }

    @Test fun arrowHasAHeadAtTheEnd() {
        val p = ShapeDraw.outline(DrawShape.ARROW, 0f, 0f, 100f, 0f)
        assertEquals(100f, p[2], 0.01f)
        assertEquals(12, p.size)
        assertTrue(p[4] < 100f)
    }

    @Test fun tinyDragsAreNotShapes() {
        assertTrue(!ShapeDraw.big(0f, 0f, 2f, 2f, 10f))
        assertTrue(ShapeDraw.big(0f, 0f, 20f, 2f, 10f))
    }
}

class ShapeLayerTest {
    @org.junit.Test fun outlineIsCentredAndMovesWithTheLayer() {
        val layer = ShapeLayer(1, DrawShape.RECTANGLE, 100f, 60f, -1, 4f, false, Transform(200f, 150f))
        val s = layer.stroke()
        org.junit.Assert.assertEquals(-50f, s.points[0], 0.001f)
        org.junit.Assert.assertEquals(-30f, s.points[1], 0.001f)
        val (x, y) = layer.transform.toCanvas(s.points[0], s.points[1])
        org.junit.Assert.assertEquals(150f, x, 0.001f)
        org.junit.Assert.assertEquals(120f, y, 0.001f)
        org.junit.Assert.assertFalse(layer.copy(shape = DrawShape.LINE, fill = true).stroke().fill)
    }
}
