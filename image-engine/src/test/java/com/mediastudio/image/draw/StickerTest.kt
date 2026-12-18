package com.mediastudio.image.draw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File

class StickerTest {
    /** Notes what a sticker draws, without a screen. */
    private class Recorder : Painter {
        var shapes = 0
        var depth = 0
        var low = Float.MAX_VALUE
        var high = -Float.MAX_VALUE
        private var transformed = 0

        private fun see(path: VPath) {
            shapes++
            // Coordinates inside a moved or turned group are relative, so only the others are bounded.
            if (transformed > 0) return
            for (op in path.ops) for (v in op.v) {
                low = minOf(low, v)
                high = maxOf(high, v)
            }
        }

        override fun fill(path: VPath, ink: Ink) = see(path)
        override fun stroke(path: VPath, ink: Ink, width: Float) = see(path)
        override fun text(
            text: String, x: Float, y: Float, size: Float, ink: Ink, font: String,
            align: TextAlignment, outline: Ink?, outlineWidth: Float,
        ) {
            shapes++
            assertTrue("unknown font $font", FontCatalog.fonts.any { it.id == font })
        }

        override fun picture(x: Float, y: Float, width: Float, height: Float) = Unit
        override fun save() {
            depth++
            if (transformed > 0) transformed++
        }

        override fun restore() {
            depth--
            if (transformed > 0) transformed--
        }

        private fun move() {
            if (transformed == 0) transformed = 1
        }

        override fun translate(x: Float, y: Float) = move()
        override fun rotate(degrees: Float) = move()
        override fun scale(x: Float, y: Float) = move()
        override fun clip(path: VPath) = Unit
    }

    companion object {
        private const val PACK = "src/main/assets/stickers/twemoji.txt"

        fun packFile(): File = listOf(File(PACK), File("image-engine/$PACK")).first { it.isFile }

        @BeforeClass
        @JvmStatic
        fun install() {
            Stickers.install { packFile().readText() }
        }
    }

    @Test
    fun everyCategoryIsWellStocked() {
        for (category in StickerCategory.entries) {
            assertTrue("${category.label} is thin", Stickers.inCategory(category).size >= 12)
        }
        assertTrue(Stickers.drawn.count { it.category == StickerCategory.CAT_MEMES } >= 16)
        assertTrue(Stickers.drawn.count { it.category == StickerCategory.DOG_MEMES } >= 14)
        assertEquals(Stickers.all.size, Stickers.all.map { it.id }.toSet().size)
    }

    @Test
    fun everyStickerDrawsInsideItsBox() {
        for (sticker in Stickers.all) {
            val record = Recorder()
            sticker.draw(record)
            assertTrue("${sticker.id} draws nothing", record.shapes > 0)
            assertEquals("${sticker.id} leaves the canvas changed", 0, record.depth)
            if (record.low != Float.MAX_VALUE) {
                assertTrue("${sticker.id} spills out: ${record.low}..${record.high}", record.low >= -30f && record.high <= 230f)
            }
        }
    }

    @Test
    fun emojiPackIsComplete() {
        val text = packFile().readText()
        val pack = EmojiPack.parse(text)
        assertEquals(text.lineSequence().count { it.startsWith("@") }, pack.size)
        assertTrue(pack.size >= 250)
        assertTrue(pack.all { it.source == StickerSource.TWEMOJI })
        assertTrue(Stickers.drawn.all { it.source == StickerSource.ORIGINAL })
        for (line in text.lineSequence().filter { it.isNotBlank() && !it.startsWith("@") }) {
            val (_, path) = EmojiPack.shape(line)
            // Curve control points may lie a little outside the box.
            assertTrue(path.ops.all { op -> op.v.all { it in -30f..230f } })
        }
    }

    @Test
    fun damagedPackEntriesAreSkipped() {
        assertTrue(EmojiPack.parse("").isEmpty())
        assertTrue(EmojiPack.parse("@a|b\nFF000000 N M 0 0 Z\n@c|d|NOT_A_CATEGORY\nFF000000 N M 0 0 Z").isEmpty())
    }

    @Test
    fun searchMatchesWordStarts() {
        assertEquals("cat_shock", Stickers.search("Shocked cat").first { it.source == StickerSource.ORIGINAL }.id)
        assertTrue(Stickers.search("butter").any { it.id == "bf_morpho" })
        assertTrue(Stickers.search("pizza").any { it.source == StickerSource.TWEMOJI })
        assertTrue(Stickers.search("qqqzz").isEmpty())
        assertEquals(Stickers.all.size, Stickers.search("   ").size)
    }

    @Test
    fun recentAndFavouriteLists() {
        var recents = emptyList<String>()
        for (i in 0 until 50) recents = StickerLists.used(recents, "s$i")
        assertEquals(StickerLists.RECENT_LIMIT, recents.size)
        assertEquals("s49", recents.first())
        recents = StickerLists.used(recents, "s30")
        assertEquals("s30", recents.first())
        assertEquals(recents.size, recents.toSet().size)
        val once = StickerLists.toggle(emptyList(), "a")
        assertEquals(listOf("a"), once)
        assertTrue(StickerLists.toggle(once, "a").isEmpty())
        assertEquals(recents, StickerLists.decode(StickerLists.encode(recents)))
        assertTrue(StickerLists.decode(null).isEmpty())
    }
}
