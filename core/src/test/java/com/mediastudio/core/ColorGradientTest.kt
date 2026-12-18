package com.mediastudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorGradientTest {
    private val red = 0xFFFF0000.toInt()
    private val blue = 0xFF0000FF.toInt()
    private val two = ColorGradient(stops = listOf(GradientStop(0f, red), GradientStop(1f, blue)))

    @Test
    fun colourAtInterpolatesBetweenStops() {
        assertEquals(red, two.colorAt(0f))
        assertEquals(blue, two.colorAt(1f))
        assertEquals(0xFF800080.toInt(), two.colorAt(0.5f))
    }

    @Test
    fun addingAStopKeepsTheLookAndRemovingNeedsTwo() {
        val three = two.addStop(0.5f)
        assertEquals(3, three.stops.size)
        assertEquals(two.colorAt(0.5f), three.colorAt(0.5f))
        assertEquals(2, two.removeStop(0).stops.size)
        assertEquals(2, three.removeStop(2).stops.size)
    }

    @Test
    fun opacityScalesAlphaAndIntensityTightensTheBlend() {
        val faded = two.copy(opacity = 0.5f).resolved()
        assertEquals(128, faded.colors[0] ushr 24)
        val tight = two.copy(intensity = 0.4f).resolved()
        assertEquals(0.3f, tight.positions[0], 0.001f)
        assertEquals(0.7f, tight.positions[1], 0.001f)
        val full = two.resolved()
        assertEquals(0f, full.positions[0], 0f)
        assertEquals(1f, full.positions[1], 0f)
    }

    @Test
    fun positionsNeverGoBackwards() {
        val odd = ColorGradient(stops = listOf(GradientStop(0.8f, red), GradientStop(0.2f, blue), GradientStop(0.5f, red)))
        val p = odd.resolved().positions
        assertTrue(p[0] <= p[1] && p[1] <= p[2])
    }

    @Test
    fun linearAxisSpansTheBoxAtAnyAngle() {
        val flat = two.copy(angle = 0f).axis(200f, 100f)
        assertEquals(-100f, flat.x0, 0.01f); assertEquals(100f, flat.x1, 0.01f)
        val down = two.copy(angle = 90f).axis(200f, 100f)
        assertEquals(-50f, down.y0, 0.01f); assertEquals(50f, down.y1, 0.01f)
        val mirrored = two.copy(type = GradientType.MIRRORED, angle = 0f).axis(200f, 100f)
        assertEquals(0f, mirrored.x0, 0f)
    }

    @Test
    fun reverseSwapsTheEnds() {
        assertEquals(blue, two.reversed().colorAt(0f))
        assertEquals(red, two.reversed().colorAt(1f))
    }

    @Test
    fun encodeRoundTripsAndBadTextIsIgnored() {
        for (g in ColorGradient.PRESETS) assertEquals(g, ColorGradient.decode(g.encode()))
        val custom = two.addStop(0.3f).copy(type = GradientType.RADIAL, angle = 33f, opacity = 0.8f, intensity = 0.6f)
        assertEquals(custom, ColorGradient.decode(custom.encode()))
        assertNull(ColorGradient.decode(""))
        assertNull(ColorGradient.decode("nonsense"))
        assertNull(ColorGradient.decode("g1;LINEAR;1;1;1;0.0:zz,1.0:ff"))
        assertNotNull(ColorGradient.decode(two.encode()))
    }

    @Test
    fun presetsCoverEveryType() {
        assertTrue(GradientType.values().all { t -> ColorGradient.PRESETS.any { it.type == t } })
        assertTrue(ColorGradient.PRESETS.size >= 20)
    }
}
