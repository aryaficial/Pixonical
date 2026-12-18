package com.mediastudio.image.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GrainCapTest {
    @Test
    fun noCameraKeepsMoreThanTheCap() {
        for (camera in Cameras.all) {
            val look = camera.look.tamed()
            assertTrue(camera.id, look.noise <= 0.25f + 1e-6f)
            assertTrue(camera.id, look.chroma <= 0.25f + 1e-6f)
            assertTrue(camera.id, look.texture <= 0.25f + 1e-6f)
        }
    }

    @Test
    fun aCleanLookStaysClean() {
        val clean = Cameras.all.first().look.copy(noise = 0f, chroma = 0f, texture = 0f)
        val tamed = clean.tamed()
        assertEquals(0f, tamed.noise, 0f)
        assertEquals(0f, tamed.chroma, 0f)
        assertEquals(0f, tamed.texture, 0f)
    }

    @Test
    fun grainIsOnlyEverReduced() {
        for (camera in Cameras.all) {
            val look = camera.look
            val tamed = look.tamed()
            assertTrue(tamed.noise <= look.noise + 1e-6f)
            assertTrue(tamed.chroma <= look.chroma + 1e-6f)
            assertTrue(tamed.texture <= look.texture + 1e-6f)
        }
    }

    @Test
    fun theLoudestLookIsStillLouderThanTheQuietest() {
        val noises = Cameras.all.map { it.look.tamed().noise }
        assertTrue(noises.max() > noises.min())
    }
}
