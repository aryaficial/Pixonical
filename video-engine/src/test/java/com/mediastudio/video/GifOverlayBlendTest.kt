package com.mediastudio.video

import org.junit.Assert.assertEquals
import org.junit.Test

class GifOverlayBlendTest {
    @Test fun transparentLeavesBase() {
        val base = intArrayOf(0xFF102030.toInt())
        GifBlend.over(base, intArrayOf(0))
        assertEquals(0xFF102030.toInt(), base[0])
    }
    @Test fun opaqueReplaces() {
        val base = intArrayOf(0xFF000000.toInt())
        GifBlend.over(base, intArrayOf(0xFFFFFFFF.toInt()))
        assertEquals(0xFFFFFFFF.toInt(), base[0])
    }
    @Test fun halfBlends() {
        val base = intArrayOf(0xFF000000.toInt())
        GifBlend.over(base, intArrayOf(0x80FFFFFF.toInt()))
        assertEquals(0xFF808080.toInt(), base[0])
    }
}
