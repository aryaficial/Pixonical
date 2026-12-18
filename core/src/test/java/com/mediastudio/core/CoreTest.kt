package com.mediastudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {
    @Test
    fun formatsSizesAndDurations() {
        assertEquals("512 B", Format.bytes(512))
        assertEquals("1.5 KB", Format.bytes(1536))
        assertEquals("2.00 MB", Format.bytes(2L * 1024 * 1024))
        assertEquals("1:05", Format.duration(65_000))
        assertEquals("1:00:01", Format.duration(3_601_000))
    }

    @Test
    fun sanitisesNames() {
        assertEquals("a_b", Format.baseName("a:b.jpg"))
        assertEquals("file", Format.baseName("   .png"))
    }

    @Test
    fun estimatorLearnsAndWarns() {
        assertNull(Estimator.blend(null, 10.0, 0.1))
        assertEquals(5.0, Estimator.blend(null, 10.0, 2.0)!!, 1e-9)
        assertEquals(7.0, Estimator.blend(5.0, 20.0, 2.0)!!, 1e-9)
        assertTrue(Estimator.describe(45.0, true).contains("Over the 30 s budget"))
    }

    @Test
    fun errorsNeverLeakInternals() {
        assertEquals("Bad file.", Errors.describe(MediaException("Bad file.")))
        val full = Errors.describe(java.io.IOException("write failed: ENOSPC"))
        assertTrue(full.startsWith("Storage is full"))
    }
}
