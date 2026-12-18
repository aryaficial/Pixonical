package com.mediastudio.pdf

import java.io.Closeable
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

/** Affine transform in PDF order: x' = a*u + c*v + e, y' = b*u + d*v + f. */
data class PdfMatrix(val a: Float, val b: Float, val c: Float, val d: Float, val e: Float, val f: Float)

data class PdfRect(val x: Float, val y: Float, val width: Float, val height: Float)

/**
 * A minimal streaming PDF writer for image pages. Each page is written to disk immediately,
 * so memory use does not grow with the page count. JPEG sources are embedded byte for byte,
 * which keeps their original quality.
 */
class PdfWriter(output: OutputStream) : Closeable {
    private class Counter(out: OutputStream) : FilterOutputStream(out) {
        var count = 0L
        override fun write(b: Int) {
            out.write(b)
            count++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            count += len
        }
    }

    private val out = Counter(output)
    private val offsets = HashMap<Int, Long>()
    private val pages = ArrayList<Int>()
    private var nextId = 3 // 1 is the catalog, 2 is the page tree
    private var finished = false

    init {
        text("%PDF-1.5\n")
        out.write(byteArrayOf('%'.code.toByte(), -30, -29, -49, -45, '\n'.code.toByte()))
    }

    private fun text(s: String) = out.write(s.toByteArray(Charsets.ISO_8859_1))

    private fun begin(id: Int) {
        offsets[id] = out.count
        text("$id 0 obj\n")
    }

    private fun end() = text("endobj\n")

    /** Embeds JPEG data. [components] is 1 for grayscale or 3 for colour. */
    fun addJpegPage(
        page: PdfRect, width: Int, height: Int, components: Int, length: Long,
        matrix: PdfMatrix, clip: PdfRect?, data: (OutputStream) -> Unit,
    ) {
        require(components == 1 || components == 3) { "Unsupported JPEG colour layout" }
        val imageId = nextId++
        begin(imageId)
        val space = if (components == 1) "/DeviceGray" else "/DeviceRGB"
        text(
            "<< /Type /XObject /Subtype /Image /Width $width /Height $height /ColorSpace $space " +
                "/BitsPerComponent 8 /Filter /DCTDecode /Length $length >>\nstream\n"
        )
        val start = out.count
        data(out)
        check(out.count - start == length) { "The image changed while it was being written" }
        text("\nendstream\n")
        end()
        addPage(page, imageId, matrix, clip)
    }

    /**
     * Embeds lossless RGB pixels. [rows] must write exactly width*3 bytes per row, top first.
     * The compressed stream is buffered in [scratch] because its length is needed up front.
     */
    fun addRgbPage(
        page: PdfRect, width: Int, height: Int, matrix: PdfMatrix, clip: PdfRect?,
        scratch: File, rows: (OutputStream) -> Unit,
    ) {
        val deflater = Deflater(6)
        try {
            DeflaterOutputStream(scratch.outputStream().buffered(), deflater, 1 shl 16).use(rows)
        } finally {
            deflater.end()
        }
        val imageId = nextId++
        begin(imageId)
        text(
            "<< /Type /XObject /Subtype /Image /Width $width /Height $height /ColorSpace /DeviceRGB " +
                "/BitsPerComponent 8 /Filter /FlateDecode /Length ${scratch.length()} >>\nstream\n"
        )
        scratch.inputStream().use { it.copyTo(out) }
        text("\nendstream\n")
        end()
        scratch.delete()
        addPage(page, imageId, matrix, clip)
    }

    private fun addPage(page: PdfRect, imageId: Int, m: PdfMatrix, clip: PdfRect?) {
        val content = buildString {
            append("q\n")
            if (clip != null) {
                append("${n(clip.x)} ${n(clip.y)} ${n(clip.width)} ${n(clip.height)} re W n\n")
            }
            append("${n(m.a)} ${n(m.b)} ${n(m.c)} ${n(m.d)} ${n(m.e)} ${n(m.f)} cm\n/Im0 Do\nQ\n")
        }
        val contentId = nextId++
        begin(contentId)
        text("<< /Length ${content.length} >>\nstream\n$content\nendstream\n")
        end()
        val pageId = nextId++
        begin(pageId)
        text(
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${n(page.width)} ${n(page.height)}] " +
                "/Resources << /XObject << /Im0 $imageId 0 R >> >> /Contents $contentId 0 R >>\n"
        )
        end()
        pages.add(pageId)
    }

    private fun n(v: Float) = String.format(Locale.US, "%.4f", v)

    /** Writes the page tree and cross-reference table. */
    fun finish() {
        if (finished) return
        check(pages.isNotEmpty()) { "A PDF needs at least one page" }
        begin(1)
        text("<< /Type /Catalog /Pages 2 0 R >>\n")
        end()
        begin(2)
        text("<< /Type /Pages /Count ${pages.size} /Kids [${pages.joinToString(" ") { "$it 0 R" }}] >>\n")
        end()
        val xref = out.count
        text("xref\n0 $nextId\n0000000000 65535 f \n")
        for (id in 1 until nextId) {
            text(String.format(Locale.US, "%010d 00000 n \n", offsets.getValue(id)))
        }
        text("trailer\n<< /Size $nextId /Root 1 0 R >>\nstartxref\n$xref\n%%EOF\n")
        out.flush()
        finished = true
    }

    override fun close() = out.close()
}
