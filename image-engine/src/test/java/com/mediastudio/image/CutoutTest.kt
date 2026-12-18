package com.mediastudio.image

import com.mediastudio.image.bg.ColorClusters
import com.mediastudio.image.bg.ColorGuide
import com.mediastudio.image.bg.Overrides
import com.mediastudio.image.bg.Segmentation
import com.mediastudio.image.bg.Stroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CutoutTest {
    @Test
    fun clustersFindDistinctColours() {
        val samples = FloatArray(600) { i -> if (i / 3 < 100) 20f else 200f }
        val model = ColorClusters.fit(samples, 2)
        assertTrue(model.distance(20f, 20f, 20f) < 1f)
        assertTrue(model.distance(200f, 200f, 200f) < 1f)
        assertTrue(model.distance(110f, 110f, 110f) > 50f)
    }

    @Test
    fun clustersHandleFewerSamplesThanClusters() {
        val model = ColorClusters.fit(floatArrayOf(1f, 2f, 3f), 8)
        assertEquals(1, model.size)
    }

    @Test
    fun backdropFillKeepsEnclosedMatchingColour() {
        val w = 20
        val distance = FloatArray(w * w)
        // A ring of subject colour with backdrop colour inside it.
        for (y in 5..14) for (x in 5..14) if (x == 5 || x == 14 || y == 5 || y == 14) distance[y * w + x] = 100f
        val mask = Segmentation.plainBackdrop(distance, FloatArray(w * w), w, w, 10f, 5f, 55f)
        assertEquals(0, mask[0].toInt())
        assertEquals(1, mask[10 * w + 10].toInt())
        assertEquals(1, mask[5 * w + 5].toInt())
    }

    @Test
    fun seedNeverMarksSubjectAtTheBottomEdgeAsCertainBackground() {
        val w = 40
        val distance = FloatArray(w * w) { 40f }
        val strips = Segmentation.borderStrips(w, w)
        val sides = strips.map { strip -> FloatArray(strip.size) { 40f } }
        val seed = Segmentation.detailedSeed(distance, sides, w, w)
        assertTrue(seed[(w - 1) * w + w / 2] != Segmentation.BGD)
        assertEquals(Segmentation.BGD, seed[0])
        assertEquals(Segmentation.FGD, seed[22 * w + 20])
    }

    @Test
    fun brushOverridesExactlyAndLaterStrokeWins() {
        val o = Overrides(50, 50)
        o.paint(Stroke(listOf(0.2f to 0.5f, 0.8f to 0.5f), 0.1f, true))
        val centre = 25 * 50 + 25
        assertEquals(1f, o.alpha(centre, 0f), 0.001f)
        assertEquals(0f, o.alpha(0, 0f), 0.001f)
        o.paint(Stroke(listOf(0.5f to 0.5f), 0.1f, false))
        assertEquals(0f, o.alpha(centre, 1f), 0.001f)
    }

    @Test
    fun tapRestoresOnlyConnectedSimilarColour() {
        val w = 10
        val pixels = IntArray(w * w) { if (it % w in 3..5) 0xFF101010.toInt() else 0xFFF0F0F0.toInt() }
        pixels[8] = 0xFF101010.toInt() // same colour, not connected
        val o = Overrides(w, w)
        o.tap(pixels, FloatArray(w * w), 0.45f, 0.5f, 0.2f, true)
        assertEquals(1f, o.alpha(5 * w + 4, 0f), 0.001f)
        assertEquals(0f, o.alpha(8, 0f), 0.001f)
        assertEquals(0f, o.alpha(5 * w, 0f), 0.001f)
    }

    @Test
    fun colourGuideSolvesLinearRelation() {
        val out = Array(3) { FloatArray(1) }
        // Unit variance on red only, mask follows red with slope 0.5.
        ColorGuide.solve(1f, 0f, 0f, 1f, 0f, 1f, 0.5f, 0f, 0f, 0f, out, 0)
        assertEquals(0.5f, out[0][0], 1e-5f)
        assertEquals(0f, out[1][0], 1e-5f)
    }
}
