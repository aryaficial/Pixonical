package com.mediastudio.image.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DigicamTest {
    private val w = 96
    private val h = 128
    private val picture = IntArray(w * h) { i ->
        val x = i % w
        val y = i / w
        val r = (x * 255) / (w - 1)
        val g = (y * 255) / (h - 1)
        val b = if ((x / 12 + y / 12) % 2 == 0) 220 else 40
        (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun difference(a: IntArray, b: IntArray): Double {
        var sum = 0L
        for (i in a.indices) for (shift in intArrayOf(0, 8, 16)) {
            sum += abs(((a[i] shr shift) and 255) - ((b[i] shr shift) and 255))
        }
        return sum.toDouble() / (a.size * 3)
    }

    @Test
    fun atLeastFortyLooksWithUniqueNames() {
        assertTrue(Digicam.presets.size >= 40)
        assertEquals(Digicam.presets.size, Digicam.presets.map { it.id }.toSet().size)
        assertEquals(Digicam.presets.size, Digicam.presets.map { it.name }.toSet().size)
        assertEquals(LookGroup.entries.toSet(), Digicam.presets.map { it.group }.toSet())
    }

    @Test
    fun everyLookChangesThePictureAndDiffersFromTheOthers() {
        val results = Digicam.presets.map { DigicamEngine.apply(picture, w, h, it) }
        results.forEachIndexed { i, r ->
            assertTrue(Digicam.presets[i].name, difference(picture, r) > 2.0)
        }
        for (i in results.indices) for (j in i + 1 until results.size) {
            assertTrue(
                "${Digicam.presets[i].name} and ${Digicam.presets[j].name}",
                difference(results[i], results[j]) > 1.5,
            )
        }
    }

    @Test
    fun theOriginalIsKeptAndResultsRepeat() {
        val before = picture.copyOf()
        for (look in Digicam.presets) {
            val a = DigicamEngine.apply(picture, w, h, look, seed = 5)
            assertArrayEquals(a, DigicamEngine.apply(picture, w, h, look, seed = 5))
            assertTrue(a.all { it ushr 24 == 255 })
        }
        assertArrayEquals(before, picture)
    }

    @Test
    fun strengthBlendsFromTheOriginal() {
        val look = Digicam.of("hard_flash")
        assertArrayEquals(picture, DigicamEngine.apply(picture, w, h, look, strength = 0f))
        val half = difference(picture, DigicamEngine.apply(picture, w, h, look, strength = 0.5f))
        val full = difference(picture, DigicamEngine.apply(picture, w, h, look, strength = 1f))
        assertTrue(half > 1 && half < full * 0.65)
    }

    @Test
    fun noiseChangesWithTheSeed() {
        val look = Digicam.of("high_iso")
        val a = DigicamEngine.apply(picture, w, h, look, seed = 1)
        val b = DigicamEngine.apply(picture, w, h, look, seed = 2)
        assertTrue(difference(a, b) > 1.0)
    }

    @Test
    fun theDateStampStaysInTheLowerRightCorner() {
        val side = 400
        val flat = IntArray(side * side) { 0xFF202020.toInt() }
        val look = Digicam.of("pocket2002")
        val plain = DigicamEngine.apply(flat, side, side, look, strength = 0f)
        val dated = DigicamEngine.apply(flat, side, side, look, strength = 0f, date = "'26 11 30")
        var changed = 0
        for (i in plain.indices) if (plain[i] != dated[i]) {
            changed++
            assertTrue(i % side > side / 2 && i / side > side * 3 / 4)
        }
        assertTrue(changed > 100)
    }

    @Test
    fun dateTextHasTwoDigitParts() {
        assertTrue(DateStamp.text(0L).matches(Regex("'\\d\\d \\d\\d \\d\\d")))
    }

    @Test
    fun tinyPicturesDoNotFail() {
        for ((tw, th) in listOf(1 to 1, 2 to 3, 17 to 1, 1 to 40)) {
            val tiny = IntArray(tw * th) { 0xFF8899AA.toInt() }
            for (look in Digicam.presets) {
                assertEquals(tw * th, DigicamEngine.apply(tiny, tw, th, look, date = "'26 11 30").size)
            }
        }
    }

    @Test
    fun lowResolutionLooksLoseFineDetail() {
        val side = 1000
        val stripes = IntArray(side * side) { if ((it % side) % 2 == 0) -1 else 0xFF000000.toInt() }
        val out = DigicamEngine.apply(stripes, side, side, Digicam.of("webcam"))
        var jumps = 0
        val row = side / 2
        for (x in 1 until side) if (abs((out[row * side + x] and 255) - (out[row * side + x - 1] and 255)) > 120) jumps++
        assertFalse(jumps > 100)
    }

    @Test
    fun compressionRunsAtTheSensorSizeAndScalesWithStrength() {
        val side = 1000
        val flat = IntArray(side * side) { 0xFF808080.toInt() }
        val seen = ArrayList<Triple<Int, Int, Int>>()
        val look = Digicam.of("flip_vga")
        for (strength in floatArrayOf(1f, 0.5f)) {
            DigicamEngine.apply(flat, side, side, look, strength) { _, cw, ch, q -> seen.add(Triple(cw, ch, q)) }
        }
        assertEquals(listOf(Triple(400, 400, 40), Triple(400, 400, 70)), seen)
    }
}
