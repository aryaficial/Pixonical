package com.mediastudio.image.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CamerasTest {
    @Test fun thirtySixCameras() = assertEquals(36, Cameras.all.size)

    @Test fun namesAndIdsAreUnique() {
        assertEquals(36, Cameras.all.map { it.id }.toSet().size)
        assertEquals(36, Cameras.all.map { it.name }.toSet().size)
    }

    @Test fun requestedCamerasArePresent() {
        val names = Cameras.all.map { it.name }
        for (n in listOf("FUJI-X", "SR45", "NOKIA", "5S", "4S", "Motorola", "FiNO35", "DV", "Canon", "SX40", "CCD", "FSA", "GR2", "Kodak A1", "POLA")) {
            assertTrue(n, n in names)
        }
    }

    @Test fun everyLookIsDistinct() {
        // Two cameras never share the same recipe.
        val recipes = Cameras.all.map { it.look.copy(id = "", name = "") }
        assertEquals(recipes.size, recipes.toSet().size)
    }

    @Test fun defaultBorderIsOffered() {
        for (c in Cameras.all) assertTrue(c.name, c.defaultBorder in c.borders)
    }

    @Test fun lookNamesMatchTheCamera() {
        for (c in Cameras.all) assertEquals(c.name, c.look.name)
    }

    @Test fun lookupFallsBackToTheFirst() = assertEquals("fujix", Cameras.of("nothing").id)
}
