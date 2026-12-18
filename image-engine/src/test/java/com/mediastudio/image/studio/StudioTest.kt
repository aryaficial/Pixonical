package com.mediastudio.image.studio

import com.mediastudio.image.Region
import com.mediastudio.image.draw.FontCatalog
import com.mediastudio.image.draw.Stickers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class StudioTest {
    private val sticker = { id: Int -> StickerLayer(id, "x", Transform(100f, 50f, rotation = 30f)) }
    private val document = PhotoDocument.of("u", 400, 200).add(sticker)

    private fun Transform.near(o: Transform) = abs(x - o.x) < 0.01f && abs(y - o.y) < 0.01f &&
        abs(PhotoDocument.turn(rotation - o.rotation)) < 0.01f && abs(scaleX - o.scaleX) < 0.001f &&
        abs(scaleY - o.scaleY) < 0.001f

    /** A fixed point of a layer, to check that canvas operations move pixels correctly. */
    private fun PhotoDocument.probe() = layer(2)!!.transform.toCanvas(40f, 10f)

    private fun assertPoint(expected: Pair<Float, Float>, actual: Pair<Float, Float>) {
        assertEquals(expected.first, actual.first, 0.01f)
        assertEquals(expected.second, actual.second, 0.01f)
    }

    @Test
    fun canvasOperationsMoveEveryPointCorrectly() {
        val (x, y) = document.probe()
        assertPoint((200 - y) to x, document.rotate(true).probe())
        assertPoint(y to (400 - x), document.rotate(false).probe())
        assertPoint((400 - x) to y, document.flip(true).probe())
        assertPoint(x to (200 - y), document.flip(false).probe())
        assertPoint((x - 100) to (y - 50), document.crop(Region(0.25f, 0.25f, 0.75f, 0.75f)).probe())
        assertPoint((x + 50) to (y + 20), document.extend(500, 240).probe())
        assertPoint(x * 2 to y * 2, document.resize(800, 400).probe())
        val back = document.rotate(true).rotate(false)
        assertTrue(back.layers.zip(document.layers).all { (a, b) -> a.transform.near(b.transform) })
    }

    @Test
    fun stretchingAQuarterTurnedLayerSwapsAxes() {
        val turned = document.replace(document.layer(2)!!.update(transform = Transform(100f, 50f, rotation = 90f)))
        val wide = turned.resize(800, 200)
        assertPoint(turned.probe().let { it.first * 2 to it.second }, wide.probe())
    }

    @Test
    fun layersCanBeOrderedDuplicatedAndPicked() {
        assertEquals(listOf(2, 1), document.reorder(2, -1).layers.map { it.id })
        assertEquals(listOf(1, 2), document.reorder(2, 5).layers.map { it.id })
        val copy = document.duplicate(2)
        assertEquals(listOf(1, 2, 3), copy.layers.map { it.id })
        assertEquals(4, copy.nextId)
        val size = { layer: Layer -> if (layer is ImageLayer) 400f to 200f else 40f to 40f }
        assertEquals(2, document.hit(100f, 50f, size = size)!!.id)
        assertEquals(1, document.hit(300f, 150f, size = size)!!.id)
        assertNull(document.hit(500f, 150f, size = size))
    }

    @Test
    fun treatmentSizeFollowsCropAndPerspective() {
        assertEquals(200 to 100, ImageTreatment(crop = Region(0f, 0f, 0.5f, 0.5f)).size(400, 200))
        val quad = Quad(listOf(0f, 0f, 0.5f, 0f, 0.5f, 1f, 0f, 1f))
        assertEquals(200 to 200, ImageTreatment(quad).size(400, 200))
        assertTrue(Quad().isValid)
        assertTrue(!Quad(listOf(0f, 0f, 1f, 1f, 1f, 0f, 0f, 1f)).isValid)
    }

    @Test
    fun strokesReportNearPointsAndEvenSpacing() {
        val stroke = Stroke(listOf(0f, 0f, 100f, 0f), 10f)
        assertTrue(stroke.near(50f, 4f))
        assertTrue(!stroke.near(50f, 9f))
        assertEquals(listOf(0f, 30f, 60f, 90f), stroke.spaced(30f).map { it.first })
        val joined = Stroke(listOf(0f, 0f, 45f, 0f, 100f, 0f), 10f).spaced(30f)
        assertEquals(listOf(0f, 30f, 60f, 90f), joined.map { Math.round(it.first).toFloat() })
    }

    @Test
    fun colourTableMatchesTheDirectCalculation() {
        for (filter in Filters.all) {
            val look = Look(Grade(contrast = 0.3f, shadows = -0.4f, vibrance = 0.5f), filter.id, 0.7f)
            val lut = ColorLut.build(look)
            for (c in 0 until 0x1000000 step 40009) {
                val pixel = intArrayOf(c or -0x1000000)
                lut.apply(pixel)
                val v = floatArrayOf(((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f)
                ColorMath.apply(v, look)
                for (i in 0..2) {
                    val got = (pixel[0] shr (16 - i * 8)) and 255
                    assertTrue(filter.id, abs(got - v[i] * 255) <= 6f)
                }
            }
        }
    }

    @Test
    fun neutralLookChangesNothingAndAlphaSurvives() {
        assertTrue(Look().isNeutral && Look().keepsColor)
        val pixels = intArrayOf(0x40123456, 0, -1)
        val copy = pixels.copyOf()
        ColorLut.build(Look()).apply(copy)
        assertEquals(pixels.toList(), copy.toList())
        ColorLut.build(Look(filterId = "negative")).apply(copy)
        assertEquals(0x40, copy[0] ushr 24)
    }

    @Test
    fun everyEffectHandlesAnySize() {
        for (effect in Effect.entries) for ((w, h) in listOf(2 to 2, 3 to 70, 90 to 3, 64 to 64)) {
            Effects.apply(IntArray(w * h) { it * 12345 or -0x1000000 }, w, h, EffectUse(effect, 1f))
        }
    }

    @Test
    fun blurKeepsFlatColourAndTransparency() {
        val flat = IntArray(100 * 80) { 0xFF336699.toInt() }
        Spatial.blur(flat, 100, 80, 9)
        assertTrue(flat.all { it == 0xFF336699.toInt() })
        // Colour next to transparency keeps its hue.
        val half = IntArray(100 * 80) { if (it % 100 < 50) 0xFFFF0000.toInt() else 0 }
        Spatial.blur(half, 100, 80, 6)
        val edge = half[40 * 100 + 50]
        assertTrue((edge ushr 24) in 40..215)
        assertTrue(((edge shr 16) and 255) > 245)
    }

    @Test
    fun cataloguesAreComplete() {
        assertTrue(Stickers.all.size >= 50)
        assertEquals(Stickers.all.size, Stickers.all.map { it.id }.toSet().size)
        assertEquals(FontCatalog.fonts.size, FontCatalog.fonts.map { it.id }.toSet().size)
        assertEquals(Filters.all.size, Filters.all.map { it.id }.toSet().size)
    }
}
