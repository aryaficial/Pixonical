package com.mediastudio.image.draw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test

class StickerGroupTest {
    companion object {
        @BeforeClass
        @JvmStatic
        fun install() = StickerTest.install()
    }

    @Test
    fun everyStickerIsInExactlyOneGroup() {
        val counted = StickerGroup.entries.sumOf { Stickers.inGroup(it).size }
        assertEquals(Stickers.all.size, counted)
    }

    @Test
    fun noGroupIsThin() {
        for (g in StickerGroup.entries) assertTrue("${g.label} has ${Stickers.inGroup(g).size}", Stickers.inGroup(g).size >= 15)
    }

    @Test
    fun animalsAreNotMixedIntoTheCatAndDogShelves() {
        assertTrue(Stickers.inGroup(StickerGroup.CATS).none { it.id.startsWith("dog_") })
        assertTrue(Stickers.inGroup(StickerGroup.DOGS).none { it.id.startsWith("cat_") })
        assertTrue(Stickers.of("emoji_1f355").let { StickerGroups.of(it!!) } == StickerGroup.FOOD)
    }

    @Test
    fun theFinishLeavesWhiteBordersAlone() {
        val seen = ArrayList<Ink>()
        val p = object : Painter {
            override fun fill(path: VPath, ink: Ink) { seen += ink }
            override fun stroke(path: VPath, ink: Ink, width: Float) = Unit
            override fun text(text: String, x: Float, y: Float, size: Float, ink: Ink, font: String, align: TextAlignment, outline: Ink?, outlineWidth: Float) = Unit
            override fun picture(x: Float, y: Float, width: Float, height: Float) = Unit
            override fun save() = Unit
            override fun restore() = Unit
            override fun translate(x: Float, y: Float) = Unit
            override fun rotate(degrees: Float) = Unit
            override fun scale(x: Float, y: Float) = Unit
            override fun clip(path: VPath) = Unit
        }
        val s = ShadingPainter(p)
        s.fill(VPath().circle(100f, 100f, 80f), Ink.Solid(0xFFFFFFFF.toInt()))
        assertTrue(seen.single() is Ink.Solid)
        seen.clear()
        s.fill(VPath().circle(100f, 100f, 80f), Ink.Solid(0xFFE0457B.toInt()))
        assertTrue(seen.first() is Ink.Linear && seen.any { it is Ink.Radial })
    }
}
