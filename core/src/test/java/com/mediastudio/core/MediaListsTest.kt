package com.mediastudio.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaListsTest {
    private fun item(id: Long, name: String, folder: String, added: Long, size: Long = 0, duration: Long = 0) =
        MediaItem(id, "content://m/$id", name, folder, folder.lowercase(), added, size, duration)

    private val items = listOf(
        item(1, "beach.jpg", "Camera", 10, 500, 3),
        item(2, "Cat.png", "Downloads", 30, 100, 9),
        item(3, "dinner.jpg", "Camera", 20, 900, 1),
    )

    @Test
    fun foldersAreCountedNewestFirst() {
        val folders = MediaLists.folders(items)
        assertEquals(listOf("Downloads", "Camera"), folders.map { it.name })
        assertEquals(2, folders[1].count)
        assertEquals(3L, folders[1].cover.id)
    }

    @Test
    fun sortingAndSearching() {
        fun ids(folder: String? = null, search: String = "", sort: MediaSort = MediaSort.NEWEST) =
            MediaLists.view(items, folder, search, sort).map { it.id }
        assertEquals(listOf(2L, 3L, 1L), ids())
        assertEquals(listOf(1L, 3L, 2L), ids(sort = MediaSort.OLDEST))
        assertEquals(listOf(1L, 2L, 3L), ids(sort = MediaSort.NAME))
        assertEquals(listOf(3L, 1L, 2L), ids(sort = MediaSort.LARGEST))
        assertEquals(listOf(2L, 1L, 3L), ids(sort = MediaSort.LONGEST))
        assertEquals(listOf(3L, 1L), ids(folder = "camera"))
        assertEquals(listOf(2L), ids(search = "  cat "))
        assertEquals(listOf(3L), ids(search = "camera din"))
        assertEquals(emptyList<Long>(), ids(folder = "camera", search = "cat"))
    }

    @Test
    fun selectionKeepsTheOrderTapped() {
        var chosen = emptyList<Int>()
        for (n in listOf(3, 1, 2, 1)) chosen = MediaLists.toggle(chosen, n)
        assertEquals(listOf(3, 2), chosen)
    }

    @Test
    fun customCanvasSizes() {
        val max = 20_000_000L
        assertEquals(CanvasSize(800, 600), CanvasSizes.custom("800", "600", CanvasUnit.PIXELS, 300, max))
        assertEquals(CanvasSize(1200, 1800), CanvasSizes.custom("4", "6", CanvasUnit.INCHES, 300, max))
        assertEquals(CanvasSize(413, 531), CanvasSizes.custom("35", "45", CanvasUnit.MILLIMETRES, 300, max))
        assertEquals(CanvasSize(300, 300), CanvasSizes.custom("2,54", "2.54", CanvasUnit.CENTIMETRES, 300, max))
        for (bad in listOf("" to "5", "abc" to "100", "0" to "100", "-4" to "100", "10" to "100", "9000" to "100",
            "6000" to "6000", "1e30" to "100")) {
            assertNotNull(bad.toString(), CanvasSizes.custom(bad.first, bad.second, CanvasUnit.PIXELS, 300, max).error)
        }
    }

    @Test
    fun canvasFromARatio() {
        val max = 20_000_000L
        assertEquals(CanvasSize(1600, 2000), CanvasSizes.ratio("4", "5", "2000", max))
        assertEquals(CanvasSize(1920, 1080), CanvasSizes.ratio("16", "9", "1920", max))
        assertNotNull(CanvasSizes.ratio("100", "1", "1000", max).error)
        assertNotNull(CanvasSizes.ratio("", "1", "1000", max).error)
    }

    @Test
    fun everyPresetIsAllowed() {
        for (p in CanvasSizes.presets) {
            val made = CanvasSizes.custom("${p.width}", "${p.height}", CanvasUnit.PIXELS, 300, 20_000_000)
            assertNull(p.name, made.error)
        }
        assertTrue(CanvasSizes.presets.map { it.name }.toSet().size == CanvasSizes.presets.size)
    }
}
