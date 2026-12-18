package com.mediastudio.image.draw

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Checks the bundled sticker collection's files; run from the project or module folder. */
class PackAssetsTest {
    private fun root() = listOf(File("src/main/assets/stickers/pack"), File("image-engine/src/main/assets/stickers/pack")).firstOrNull { it.isDirectory }

    @Test
    fun everyFolderHasPicturesAndNamesAreUnique() {
        val root = root() ?: return
        val folders = root.listFiles { f -> f.isDirectory }!!.sortedBy { it.name }
        assertTrue(folders.size >= 30)
        val stems = folders.flatMap { dir -> dir.listFiles { f -> f.extension == "webp" }!!.map { it.nameWithoutExtension } }
        assertTrue(stems.size >= 650)
        assertEquals(stems.size, stems.toSet().size)
        assertTrue(folders.all { it.listFiles()!!.isNotEmpty() })
    }

    @Test
    fun theCollectionStaysCompact() {
        val root = root() ?: return
        val bytes = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
        assertTrue("pack is $bytes bytes", bytes < 20_000_000)
    }
}
