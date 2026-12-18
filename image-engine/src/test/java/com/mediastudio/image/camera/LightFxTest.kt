package com.mediastudio.image.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LightFxTest {
    private val w = 96
    private val h = 72

    /** A dark picture with one bright lamp at ([cx], [cy]) in 0 to 1 units. */
    private fun lamp(cx: Float, cy: Float): IntArray = IntArray(w * h) { i ->
        val x = (i % w) / w.toFloat()
        val y = (i / w) / h.toFloat()
        val d = kotlin.math.hypot((x - cx) * 1.33f, y - cy)
        val v = if (d < 0.07f) 255 else 20
        (255 shl 24) or (v shl 16) or (v shl 8) or v
    }

    @Test fun findsWhereTheLampIs() {
        val scene = LightFx.analyse(lamp(0.75f, 0.25f), w, h)
        assertTrue(scene.sources.isNotEmpty())
        val s = scene.sources[0]
        assertEquals(0.75f, s.x, 0.1f)
        assertEquals(0.25f, s.y, 0.1f)
    }

    @Test fun aDarkPictureHasNoLight() {
        val scene = LightFx.analyse(IntArray(w * h) { 0xFF101010.toInt() }, w, h)
        assertTrue(scene.sources.isEmpty())
    }

    @Test fun noMoreThanTheMaximumAreKept() {
        val many = IntArray(w * h) { i ->
            val on = (i % w) % 16 < 3 && (i / w) % 16 < 3
            if (on) 0xFFFFFFFF.toInt() else 0xFF101010.toInt()
        }
        assertTrue(LightFx.analyse(many, w, h).sources.size <= LightFx.MAX)
    }

    @Test fun glowFollowsTheLampAndBrightensNearIt() {
        val src = lamp(0.75f, 0.25f)
        val scene = LightFx.analyse(src, w, h)
        val out = src.copyOf()
        LightFx.apply(out, w, h, LightKind.GLOW, scene, 1f, 0.25f)
        val near = out[(0.25f * h).toInt() * w + (0.62f * w).toInt()] and 255
        val far = out[(0.8f * h).toInt() * w + (0.1f * w).toInt()] and 255
        assertTrue(near > (src[(0.25f * h).toInt() * w + (0.62f * w).toInt()] and 255))
        assertTrue(near > far)
    }

    @Test fun offOrZeroAmountChangesNothing() {
        val src = lamp(0.5f, 0.5f)
        val scene = LightFx.analyse(src, w, h)
        val a = src.copyOf()
        LightFx.apply(a, w, h, LightKind.OFF, scene, 1f, 0f)
        assertTrue(a.contentEquals(src))
        LightFx.apply(a, w, h, LightKind.RAYS, scene, 0f, 0f)
        assertTrue(a.contentEquals(src))
    }

    @Test fun movingLightIsEasedNotJumped() {
        val a = LightFx.analyse(lamp(0.4f, 0.5f), w, h)
        val b = LightFx.analyse(lamp(0.55f, 0.5f), w, h)
        val mid = a.toward(b, 0.5f)
        assertTrue(mid.sources.isNotEmpty())
        assertTrue(mid.sources[0].x > 0.42f && mid.sources[0].x < 0.53f)
    }
}
