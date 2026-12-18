package com.mediastudio.image

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MetadataTest {
    private fun segment(marker: Int, payload: ByteArray) =
        byteArrayOf(-1, marker.toByte(), ((payload.size + 2) shr 8).toByte(), (payload.size + 2).toByte()) + payload

    private fun text(s: String) = s.toByteArray(Charsets.ISO_8859_1)

    @Test
    fun jpegLosesMetadataButKeepsOrientationAndData() {
        val scan = byteArrayOf(1, 2, -1, 0, 3, -1, -48, 4)
        val jpeg = byteArrayOf(-1, -40) +
            segment(0xE1, text("Exif\u0000\u0000") + MetadataStripper.orientationTiff(6)) +
            segment(0xFE, text("secret comment")) +
            segment(0xDB, byteArrayOf(9, 9)) +
            segment(0xDA, byteArrayOf(1)) + scan + byteArrayOf(-1, -39) + text("appended video")
        val result = MetadataStripper.strip(jpeg)
        val out = String(result.bytes, Charsets.ISO_8859_1)
        assertTrue(!out.contains("secret") && !out.contains("appended"))
        assertTrue(out.contains("Exif"))
        assertTrue(out.contains(String(scan, Charsets.ISO_8859_1)))
        assertEquals(-39, result.bytes.last().toInt())
        assertTrue("Comment" in result.removed)
        // Stripping again keeps exactly the same bytes.
        assertTrue(MetadataStripper.strip(result.bytes).bytes.contentEquals(result.bytes))
    }

    @Test(expected = MetadataStripper.Malformed::class)
    fun truncatedJpegIsRejected() {
        MetadataStripper.strip(byteArrayOf(-1, -40, -1, -31, 127, 0, 1))
    }

    @Test
    fun pngDropsTextChunks() {
        fun chunk(type: String, data: ByteArray) =
            ByteBuffer.allocate(12 + data.size).putInt(data.size).put(text(type)).put(data).putInt(0).array()
        val png = byteArrayOf(-119, 80, 78, 71, 13, 10, 26, 10) + chunk("IHDR", ByteArray(13)) +
            chunk("tEXt", text("Author\u0000me")) + chunk("IDAT", byteArrayOf(5)) + chunk("IEND", ByteArray(0))
        val result = MetadataStripper.strip(png)
        assertEquals(png.size - 21, result.bytes.size)
        assertEquals(listOf("Text notes"), result.removed)
    }

    @Test
    fun webpClearsFlagsAndFixesSize() {
        fun chunk(type: String, data: ByteArray) =
            text(type) + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(data.size).array() + data +
                ByteArray(data.size and 1)
        val body = chunk("VP8X", byteArrayOf(0x0C, 0, 0, 0, 0, 0, 0, 0, 0, 0)) +
            chunk("VP8 ", byteArrayOf(1, 2, 3)) + chunk("XMP ", text("<x/>"))
        val webp = text("RIFF") + ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(body.size + 4).array() +
            text("WEBP") + body
        val result = MetadataStripper.strip(webp).bytes
        assertEquals(0, result[20].toInt())
        assertEquals(result.size - 8, ByteBuffer.wrap(result, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int)
        assertTrue(!String(result, Charsets.ISO_8859_1).contains("XMP"))
    }
}
