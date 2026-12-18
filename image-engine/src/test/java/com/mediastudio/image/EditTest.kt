package com.mediastudio.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class EditTest {
    @Test
    fun centredCropHasRequestedPixelRatio() {
        val r = CropMath.centred(1f, 400, 200)
        assertEquals(200, r.pixels(400, 200)[2])
        assertEquals(200, r.pixels(400, 200)[3])
    }

    @Test
    fun cropDragStaysInsideAndKeepsRatio() {
        val r = CropMath.drag(Region(0.2f, 0.2f, 0.6f, 0.6f), false, false, 5f, 0.7f, 2f)
        assertTrue(r.right <= 1.0001f && r.bottom <= 1.0001f)
        assertEquals(2f, r.width / r.height, 0.001f)
        val moved = CropMath.move(r, 5f, -5f)
        assertEquals(1f, moved.right, 0.001f)
        assertEquals(0f, moved.top, 0.001f)
    }

    @Test
    fun straighteningShrinksButKeepsAspect() {
        assertEquals(Dimensions(400, 200), CropMath.straightenedSize(400, 200, 0f))
        val s = CropMath.straightenedSize(400, 200, 10f)
        assertTrue(s.width < 400 && abs(s.width.toFloat() / s.height - 2f) < 0.03f)
    }
}
