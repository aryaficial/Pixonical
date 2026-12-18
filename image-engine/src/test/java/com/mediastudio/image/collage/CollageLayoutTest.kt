package com.mediastudio.image.collage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CollageLayoutTest {
    @Test fun everyCountHasChoices() {
        for (n in 1..9) assertTrue("count $n", CollageTemplates.forCount(n).size >= (if (n == 1) 1 else 4))
    }

    @Test fun slotsCoverTheAreaExactlyWithoutOverlap() {
        CollageTemplates.all.filter { it.group != "Scatter" }.forEach { t ->
            val area = t.slots.sumOf { (it.w * it.h).toDouble() }
            assertEquals(t.id, 1.0, area, 1e-4)
            t.slots.forEach {
                assertTrue(t.id, it.x >= -1e-5f && it.y >= -1e-5f && it.x + it.w <= 1.00001f && it.y + it.h <= 1.00001f)
                assertTrue(t.id, it.w > 0.05f && it.h > 0.05f)
            }
            for (i in t.slots.indices) for (j in i + 1 until t.slots.size) {
                val a = t.slots[i]
                val b = t.slots[j]
                val ox = minOf(a.x + a.w, b.x + b.w) - maxOf(a.x, b.x)
                val oy = minOf(a.y + a.h, b.y + b.h) - maxOf(a.y, b.y)
                assertTrue("${t.id} overlaps", ox <= 1e-4f || oy <= 1e-4f)
            }
        }
    }

    @Test fun idsAreUnique() {
        assertEquals(CollageTemplates.all.size, CollageTemplates.all.map { it.id }.toSet().size)
    }

    @Test fun counts() {
        assertEquals(4, CollageTemplates.byId("4-grid")!!.count)
        assertEquals(9, CollageTemplates.byId("9-grid")!!.count)
        assertEquals(6, CollageTemplates.byId("6-hero-five")!!.count)
        assertEquals(5, CollageTemplates.byId("5-hero-grid")!!.count)
        assertEquals(8, CollageTemplates.byId("8-three")!!.count)
        assertEquals(7, CollageTemplates.byId("7-columns")!!.count)
    }

    @Test fun cellsLeaveGapsAndMargins() {
        val t = CollageTemplates.byId("2-side")!!
        val style = CollageStyle(gap = 0.02f, margin = 0.05f)
        val cells = CollageGeometry.cells(t, style, 1000, 1000)
        assertEquals(50f + 10f, cells[0].left, 0.01f)
        assertEquals(20f, cells[1].left - cells[0].right, 0.01f)
        assertEquals(1000f - 50f - 10f, cells[1].right, 0.01f)
    }

    @Test fun zeroSpacingTilesWithoutGap() {
        val cells = CollageGeometry.cells(CollageTemplates.byId("4-grid")!!, CollageStyle(gap = 0f, margin = 0f), 800, 600)
        assertEquals(cells[0].right, cells[1].left, 0.01f)
        assertEquals(cells[0].bottom, cells[2].top, 0.01f)
        assertEquals(800f, cells[3].right, 0.01f)
    }

    @Test fun canvasKeepsTheRatio() {
        CollageAspect.entries.forEach { a ->
            val (w, h) = CollageGeometry.canvas(a, 2000)
            assertEquals(2000, maxOf(w, h))
            assertTrue(a.name, abs(w.toFloat() / h - a.ratio) < 0.01f)
        }
    }

    @Test fun cropAlwaysCoversTheCell() {
        val sw = 4000
        val sh = 3000
        for (zoom in listOf(1f, 1.7f, 5f)) for (pan in listOf(-1f, 0f, 1f)) {
            val c = CollageGeometry.crop(sw, sh, 300f, 500f, CellView(zoom, pan, -pan))
            assertTrue(c[0] >= 0f && c[1] >= 0f && c[2] <= sw && c[3] <= sh)
            val ratio = (c[2] - c[0]) / (c[3] - c[1])
            assertEquals(300f / 500f, ratio, 0.01f)
        }
    }

    @Test fun zoomShowsLess() {
        val a = CollageGeometry.crop(1000, 1000, 400f, 400f, CellView(1f))
        val b = CollageGeometry.crop(1000, 1000, 400f, 400f, CellView(2f))
        assertEquals(1000f, a[2] - a[0], 0.01f)
        assertEquals(500f, b[2] - b[0], 0.01f)
    }

    @Test fun dragMovesThePictureWithTheFinger() {
        val cell = CellRect(0f, 0f, 400f, 400f)
        val start = CellView(2f)
        val moved = CollageGeometry.dragged(start, 1000, 1000, cell, 100f, 0f)
        assertTrue(moved.panX < 0f) // the picture follows the finger to the right, so the window moves left
        val before = CollageGeometry.crop(1000, 1000, 400f, 400f, start)
        val after = CollageGeometry.crop(1000, 1000, 400f, 400f, moved)
        assertTrue(after[0] < before[0])
        // A picture that already fits exactly does not move on that axis.
        val still = CollageGeometry.dragged(CellView(1f), 1000, 1000, cell, 50f, 50f)
        assertEquals(0f, still.panX, 1e-4f)
    }

    @Test fun hitFindsTheCell() {
        val cells = CollageGeometry.cells(CollageTemplates.byId("2-side")!!, CollageStyle(), 1000, 1000)
        assertEquals(0, CollageGeometry.hit(cells, 100f, 500f))
        assertEquals(1, CollageGeometry.hit(cells, 900f, 500f))
        assertEquals(-1, CollageGeometry.hit(cells, -5f, 500f))
    }

    @Test fun pickKeepsPositionInTheList() {
        val second = CollageTemplates.forCount(4)[2]
        assertEquals(CollageTemplates.forCount(5)[2].id, CollageTemplates.pick(5, second.id).id)
        val last = CollageTemplates.forCount(6).last()
        val keep = CollageTemplates.forCount(6).indexOf(last).coerceAtMost(CollageTemplates.forCount(2).lastIndex)
        assertEquals(CollageTemplates.forCount(2)[keep].id, CollageTemplates.pick(2, last.id).id)
    }
}
