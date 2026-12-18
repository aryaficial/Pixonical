package com.mediastudio.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfProjectTest {
    private val document = PdfSource("content://a", "a.pdf", true, 3)
    private val picture = PdfSource("content://b", "b.jpg", false)
    private val other = PdfSource("content://c", "c.pdf", true, 2)

    private fun PdfProject.order() = pages.map { it.id }

    @Test
    fun addingExpandsDocumentsIntoPages() {
        val project = PdfProject().add(listOf(document, picture))
        assertEquals(listOf(1, 2, 3, 4), project.order())
        assertEquals(listOf(0, 1, 2, 0), project.pages.map { it.page })
        assertEquals("b.jpg", project.source(project.pages.last()).name)
        val inserted = project.add(listOf(other), at = 1)
        assertEquals(listOf(1, 5, 6, 2, 3, 4), inserted.order())
    }

    @Test
    fun emptyDocumentsAreIgnored() {
        val project = PdfProject().add(listOf(document.copy(pageCount = 0)))
        assertTrue(project.pages.isEmpty())
        assertTrue(project.sources.isEmpty())
    }

    @Test
    fun rotationWrapsAround() {
        val project = PdfProject().add(listOf(document))
        assertEquals(3, project.rotate(setOf(1), -1).pages[0].turns)
        assertEquals(0, project.rotate(setOf(1), 4).pages[0].turns)
        assertEquals(0, project.rotate(setOf(1), -1).pages[1].turns)
    }

    @Test
    fun duplicateAndRemove() {
        val project = PdfProject().add(listOf(document)).duplicate(setOf(2))
        assertEquals(listOf(1, 2, 4, 3), project.order())
        assertEquals(listOf(0, 1, 1, 2), project.pages.map { it.page })
        assertEquals(listOf(1, 3), project.remove(setOf(2, 4)).order())
    }

    @Test
    fun shiftingMovesBlocksWithoutPassingEachOther() {
        val project = PdfProject().add(listOf(document, other))
        assertEquals(listOf(2, 3, 1, 4, 5), project.shift(setOf(2, 3), -1).order())
        assertEquals(listOf(1, 2, 3, 4, 5), project.shift(setOf(1, 2), -1).order())
        assertEquals(listOf(1, 2, 3, 4, 5), project.shift(setOf(4, 5), 1).order())
        assertEquals(listOf(2, 1, 3, 5, 4), project.shift(setOf(1, 4), 1).order())
    }

    @Test
    fun movingGatheringAndReversing() {
        val project = PdfProject().add(listOf(document, other))
        assertEquals(listOf(2, 3, 1, 4, 5), project.move(1, 2).order())
        assertEquals(listOf(5, 1, 2, 3, 4), project.move(5, -4).order())
        assertEquals(listOf(2, 4, 1, 3, 5), project.gather(setOf(2, 4), toStart = true).order())
        assertEquals(listOf(1, 3, 5, 2, 4), project.gather(setOf(2, 4), toStart = false).order())
        assertEquals(listOf(5, 4, 3, 2, 1), project.reverse().order())
        assertEquals(listOf(5, 2, 3, 4, 1), project.reverse(setOf(1, 5)).order())
    }

    @Test
    fun chosenKeepsDocumentOrder() {
        val project = PdfProject().add(listOf(document))
        assertEquals(listOf(1, 3), project.chosen(setOf(3, 1)).map { it.id })
        assertEquals(3, project.chosen(emptySet()).size)
    }

    @Test
    fun onlyWholeUntouchedDocumentsAreAPlainMerge() {
        val project = PdfProject().add(listOf(document, other))
        assertTrue(PdfProject.isPlainMerge(project, project.pages))
        val swapped = project.gather(setOf(4, 5), toStart = true)
        assertTrue(PdfProject.isPlainMerge(swapped, swapped.pages))
        assertFalse(PdfProject.isPlainMerge(project, project.pages.take(3)))
        assertFalse(PdfProject.isPlainMerge(project, project.pages.dropLast(1)))
        val turned = project.rotate(setOf(2), 1)
        assertFalse(PdfProject.isPlainMerge(turned, turned.pages))
        val moved = project.move(2, 0)
        assertFalse(PdfProject.isPlainMerge(moved, moved.pages))
        val withPicture = project.add(listOf(picture))
        assertFalse(PdfProject.isPlainMerge(withPicture, withPicture.pages))
    }

    @Test
    fun onlyPlainJpegStreamsAreCopiedUnchanged() {
        assertEquals("jpg", EmbeddedImages.rawExtension(listOf("DCTDecode"), false))
        assertNull(EmbeddedImages.rawExtension(listOf("DCTDecode"), true))
        assertNull(EmbeddedImages.rawExtension(listOf("FlateDecode", "DCTDecode"), false))
        assertNull(EmbeddedImages.rawExtension(listOf("FlateDecode"), false))
    }
}
