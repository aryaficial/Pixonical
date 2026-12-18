package com.mediastudio.image.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Every camera must look like itself: no two may give nearly the same picture. */
class CameraVarietyTest {
    private val w = 192
    private val h = 144

    /** A made up scene: sky, ground, a bright lamp, a flat grey wall, a hard edge and some strong colours. */
    private fun scene(): IntArray {
        val p = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            var r: Int; var g: Int; var b: Int
            when {
                y < h / 3 -> { r = 120 + x / 4; g = 160 + y; b = 215 }
                x < w / 4 -> { r = 128; g = 128; b = 128 }
                x < w / 2 -> { r = 200; g = 60 + y / 2; b = 50 }
                x < 3 * w / 4 -> { r = 50; g = 150 + y / 4; b = 70 }
                else -> { r = 235; g = 215; b = 150 }
            }
            if ((x - 150) * (x - 150) + (y - 90) * (y - 90) < 100) { r = 255; g = 250; b = 235 }
            if (y > 2 * h / 3 && x % 24 < 12) { r = r / 3; g = g / 3; b = b / 3 }
            p[y * w + x] = (255 shl 24) or (r.coerceIn(0, 255) shl 16) or (g.coerceIn(0, 255) shl 8) or b.coerceIn(0, 255)
        }
        return p
    }

    /** Colour, contrast, saturation, tonal ends, grain, softness; all roughly 0 to 1. */
    fun signature(look: DigicamLook): DoubleArray {
        val out = DigicamEngine.apply(scene(), w, h, look, 1f, null, 3, Stamp.NONE, 0, null)
        var sr = 0.0; var sg = 0.0; var sb = 0.0; var sat = 0.0
        val lum = DoubleArray(w * h)
        for (i in out.indices) {
            val r = ((out[i] shr 16) and 255) / 255.0
            val g = ((out[i] shr 8) and 255) / 255.0
            val b = (out[i] and 255) / 255.0
            sr += r; sg += g; sb += b
            lum[i] = 0.299 * r + 0.587 * g + 0.114 * b
            val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
            sat += if (mx > 0) (mx - mn) / mx else 0.0
        }
        val n = out.size.toDouble()
        val mean = lum.average()
        val std = sqrt(lum.sumOf { (it - mean) * (it - mean) } / n)
        val sorted = lum.sorted()
        // Grain: how much the flat grey wall varies.
        var noise = 0.0; var count = 0
        for (y in h / 3 + 4 until h * 2 / 3 - 4) for (x in 4 until w / 4 - 4) {
            var m = 0.0
            for (dy in -1..1) for (dx in -1..1) m += lum[(y + dy) * w + x + dx]
            noise += abs(lum[y * w + x] - m / 9); count++
        }
        // Softness: the step across the hard edge between the wall and the red block.
        val y = h / 2
        var edge = 0.0
        for (x in w / 4 - 3 until w / 4 + 3) edge = max(edge, abs(lum[y * w + x + 1] - lum[y * w + x]))
        return doubleArrayOf(
            sr / n, sg / n, sb / n, std, sat / n, sorted[(n * 0.05).toInt()], sorted[(n * 0.95).toInt()], noise / count, edge,
        )
    }

    private val weight = doubleArrayOf(3.0, 3.0, 3.0, 3.0, 3.0, 2.0, 2.0, 12.0, 2.0)

    private fun distance(a: DoubleArray, b: DoubleArray) =
        sqrt(a.indices.sumOf { (weight[it] * (a[it] - b[it])).let { d -> d * d } })

    @Test fun everyCameraIsDifferent() {
        val cameras = Cameras.all
        val sigs = cameras.map { signature(it.look) }
        val pairs = ArrayList<Triple<Double, String, String>>()
        for (i in cameras.indices) for (j in i + 1 until cameras.size) pairs.add(Triple(distance(sigs[i], sigs[j]), cameras[i].id, cameras[j].id))
        pairs.sortBy { it.first }
        println("closest: " + pairs.take(10).joinToString { "%s/%s %.3f".format(it.second, it.third, it.first) })
        assertTrue("closest ${pairs.first()}", pairs.first().first > 0.1)
    }

    @Test fun ownLightsAndStampsAreSpread() {
        val kinds = Cameras.all.map { it.light }.toSet()
        assertTrue(kinds.size >= 5)
        assertEquals(36, Cameras.all.size)
        assertTrue(Cameras.all.all { it.borders.size == BorderStyle.entries.size })
    }
}
