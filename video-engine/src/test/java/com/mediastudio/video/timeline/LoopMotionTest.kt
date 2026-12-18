package com.mediastudio.video.timeline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class LoopMotionTest {
    @Test fun noneDoesNothing() {
        assertEquals(AnimState(), Motion.loop(Loop(LoopKind.NONE), 3.3f))
    }

    @Test fun everyLoopActuallyMovesAndStaysInRange() {
        LoopKind.entries.filter { it != LoopKind.NONE }.forEach { k ->
            var moved = false
            for (i in 0..400) {
                val s = Motion.loop(Loop(k, 1f), i * 0.01f)
                if (s != AnimState()) moved = true
                assertTrue("$k alpha", s.alpha in 0f..1f)
                assertTrue("$k scale", s.scale in 0.5f..1.5f)
                assertTrue("$k offset", abs(s.dx) < 0.1f && abs(s.dy) < 0.1f)
            }
            assertTrue("$k never moves", moved)
        }
    }

    @Test fun repeatingLoopsComeBackAfterOneCycle() {
        listOf(LoopKind.PULSE, LoopKind.HEARTBEAT, LoopKind.SWAY, LoopKind.SPIN, LoopKind.JELLY).forEach { k ->
            val a = Motion.loop(Loop(k, 2f), 0.13f)
            val b = Motion.loop(Loop(k, 2f), 0.63f)
            assertEquals("$k scale", a.scale, b.scale, 0.001f)
            assertEquals("$k rotation", a.rotation % 360f, b.rotation % 360f, 0.01f)
        }
    }

    @Test fun joinsTheArrivalAnimation() {
        val s = Motion.at(Animation(AnimKind.FADE, 1_000_000), Animation(), 500_000, 10_000_000, Loop(LoopKind.SWAY, 0.25f))
        assertEquals(0.5f, s.alpha, 0.001f)
        assertTrue(s.rotation != 0f)
        assertEquals(1f, Motion.at(Animation(), Animation(), 500_000, 10_000_000).scale, 0f)
    }
}
