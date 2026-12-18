package com.mediastudio.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class PdfLogicTest {
    @Test
    fun fitStaysInsideMargins() {
        val p = PageLayout.place(4000, 2000, PageSize.A4, Orientation.AUTO, 10f, FitMode.FIT)
        assertTrue(p.page.width > p.page.height)
        assertTrue(p.image.x >= 28f && p.image.y >= 28f)
        assertTrue(p.image.x + p.image.width <= p.page.width - 28f)
        assertEquals(2f, p.image.width / p.image.height, 0.001f)
        assertNull(p.clip)
    }

    @Test
    fun cropCoversTheArea() {
        val p = PageLayout.place(1000, 1000, PageSize.A4, Orientation.PORTRAIT, 0f, FitMode.CROP)
        assertNotNull(p.clip)
        assertTrue(p.image.width >= p.page.width - 0.01f && p.image.height >= p.page.height - 0.01f)
    }

    @Test
    fun orientationMatrices() {
        val r = PdfRect(10f, 20f, 100f, 200f)
        assertEquals(PdfMatrix(100f, 0f, 0f, 200f, 10f, 20f), PageLayout.matrix(r, 1))
        // Rotating by 180 degrees flips both axes.
        assertEquals(PdfMatrix(-100f, 0f, 0f, -200f, 110f, 220f), PageLayout.matrix(r, 3))
    }

    @Test
    fun writesWellFormedDocument() {
        val out = ByteArrayOutputStream()
        val jpeg = byteArrayOf(-1, -40, -1, -39)
        PdfWriter(out).use {
            it.addJpegPage(PdfRect(0f, 0f, 100f, 100f), 1, 1, 3, 4, PdfMatrix(1f, 0f, 0f, 1f, 0f, 0f), null) { s ->
                s.write(jpeg)
            }
            it.finish()
        }
        val text = out.toString("ISO-8859-1")
        assertTrue(text.startsWith("%PDF-1.5"))
        assertTrue(text.trimEnd().endsWith("%%EOF"))
        val xref = text.substringAfter("startxref\n").substringBefore("\n").toInt()
        assertTrue(text.substring(xref).startsWith("xref"))
    }

    @Test
    fun readsJpegHeader() {
        val data = byteArrayOf(
            -1, -40, -1, -64, 0, 17, 8, 0, 32, 0, 64, 3, 1, 34, 0, 2, 17, 1, 3, 17, 1,
        )
        assertEquals(JpegHeader(64, 32, 3, 8), JpegHeaders.read(ByteArrayInputStream(data)))
        assertNull(JpegHeaders.read(ByteArrayInputStream(byteArrayOf(1, 2, 3))))
    }
}
