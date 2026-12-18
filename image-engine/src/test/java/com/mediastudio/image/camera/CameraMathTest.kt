package com.mediastudio.image.camera

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraMathTest {
    // 4 wide, 3 high, inside rows of 5; each value says where it came from.
    private val stride = 5
    private val source = IntArray(15) { it }

    private fun orient(degrees: Int, mirror: Boolean = false) =
        CameraMath.orient(source, stride, 4, 3, degrees, mirror, CameraShape.CLASSIC, 100)

    @Test
    fun uprightFramesSkipTheRowPadding() {
        val f = orient(0)
        assertEquals(4 to 3, f.width to f.height)
        assertArrayEquals(intArrayOf(0, 1, 2, 3, 5, 6, 7, 8, 10, 11, 12, 13), f.pixels)
    }

    @Test
    fun quarterTurns() {
        val right = orient(90)
        assertEquals(3 to 4, right.width to right.height)
        assertArrayEquals(intArrayOf(10, 5, 0, 11, 6, 1, 12, 7, 2, 13, 8, 3), right.pixels)
        val left = orient(270)
        assertArrayEquals(intArrayOf(3, 8, 13, 2, 7, 12, 1, 6, 11, 0, 5, 10), left.pixels)
        val half = orient(180)
        assertArrayEquals(intArrayOf(13, 12, 11, 10, 8, 7, 6, 5, 3, 2, 1, 0), half.pixels)
    }

    @Test
    fun mirroringFlipsLeftAndRight() {
        assertArrayEquals(intArrayOf(3, 2, 1, 0, 8, 7, 6, 5, 13, 12, 11, 10), orient(0, true).pixels)
        assertArrayEquals(intArrayOf(0, 5, 10, 1, 6, 11, 2, 7, 12, 3, 8, 13), orient(90, true).pixels)
    }

    @Test
    fun cropKeepsOrientationAndCentres() {
        assertEquals(Box(500, 0, 3000, 3000), CameraMath.crop(4000, 3000, CameraShape.SQUARE))
        assertEquals(Box(0, 375, 4000, 2250), CameraMath.crop(4000, 3000, CameraShape.WIDE))
        assertEquals(Box(375, 0, 2250, 4000), CameraMath.crop(3000, 4000, CameraShape.WIDE))
        assertEquals(Box(0, 0, 3000, 4000), CameraMath.crop(3000, 4000, CameraShape.CLASSIC))
        assertEquals(Box(0, 1156, 3000, 1687), CameraMath.crop(3000, 4000, CameraShape.CINEMA))
    }

    @Test
    fun framesAreLimitedToTheLongSide() {
        val big = IntArray(640 * 480)
        val f = CameraMath.orient(big, 640, 640, 480, 90, false, CameraShape.CLASSIC, 320)
        assertEquals(240 to 320, f.width to f.height)
        val again = CameraMath.orient(big, 640, 640, 480, 90, false, CameraShape.CLASSIC, 320, f.pixels)
        assertTrue(again.pixels === f.pixels)
    }

    @Test
    fun redAndBlueSwap() {
        val p = intArrayOf(0x80112233.toInt())
        CameraMath.swapRedBlue(p)
        assertEquals(0x80332211.toInt(), p[0])
    }

    @Test
    fun zoomButtonsFollowTheCamera() {
        assertEquals(emptyList<Float>(), CameraMath.zoomSteps(1f, 1f))
        assertEquals(listOf(1f, 2f, 4f, 8f), CameraMath.zoomSteps(1f, 10f))
        assertEquals(listOf(0.5f, 1f, 2f), CameraMath.zoomSteps(0.5f, 3f))
        assertEquals(listOf(1f, 1.5f), CameraMath.zoomSteps(1f, 1.5f))
    }

    @Test
    fun outputSizesNeverExceedTheSensor() {
        val sizes = CameraMath.outputSizes(12_000_000)
        assertEquals("full", sizes[0].id)
        assertEquals("Full (12 MP)", sizes[0].label)
        assertTrue(sizes.all { it.maxPixels <= 12_000_000 })
        assertEquals(1, CameraMath.outputSizes(300_000).size)
        val (w, h) = CameraMath.limit(4000, 3000, 3_000_000)
        assertTrue(w.toLong() * h <= 3_000_000 && w == 2000 && h == 1500)
        assertTrue(CameraMath.memoryPixels(512L shl 20) in 12_000_000..14_000_000)
    }
}
