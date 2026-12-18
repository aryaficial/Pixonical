package com.mediastudio.image

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.CRC32

/**
 * Removes metadata from JPEG, PNG and WebP files without re-encoding any pixels. Colour profiles
 * and the orientation flag are kept so the picture still looks the same.
 */
object MetadataStripper {
    class Result(val bytes: ByteArray, val removed: List<String>)

    class Malformed(message: String) : Exception(message)

    fun supports(data: ByteArray) = isJpeg(data) || isPng(data) || isWebp(data)

    fun strip(data: ByteArray): Result = try {
        when {
            isJpeg(data) -> jpeg(data)
            isPng(data) -> png(data)
            isWebp(data) -> webp(data)
            else -> throw Malformed("Unsupported format")
        }
    } catch (e: IndexOutOfBoundsException) {
        throw Malformed("The file is truncated or damaged")
    } catch (e: IllegalArgumentException) {
        throw Malformed("The file is truncated or damaged")
    }

    private fun isJpeg(d: ByteArray) = d.size > 4 && d[0] == 0xFF.toByte() && d[1] == 0xD8.toByte()
    private fun isPng(d: ByteArray) = d.size > 8 && d[0] == 0x89.toByte() && ascii(d, 1, 3) == "PNG"
    private fun isWebp(d: ByteArray) = d.size > 16 && ascii(d, 0, 4) == "RIFF" && ascii(d, 8, 4) == "WEBP"

    private fun ascii(d: ByteArray, at: Int, length: Int) =
        if (at + length > d.size) "" else String(d, at, length, Charsets.ISO_8859_1)

    private fun u(d: ByteArray, at: Int) = d[at].toInt() and 255

    private class Exif(val orientation: Int, val hasLocation: Boolean)

    /** Reads the first directory of a TIFF block starting at [from]. */
    private fun readTiff(d: ByteArray, from: Int, to: Int): Exif {
        if (to - from < 8) return Exif(1, false)
        val buffer = ByteBuffer.wrap(d, from, to - from).slice()
        buffer.order(if (d[from] == 'I'.code.toByte()) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
        val directory = buffer.getInt(4)
        if (directory < 8 || directory + 2 > buffer.limit()) return Exif(1, false)
        val count = buffer.getShort(directory).toInt() and 0xFFFF
        var orientation = 1
        var location = false
        for (i in 0 until count) {
            val entry = directory + 2 + i * 12
            if (entry + 12 > buffer.limit()) break
            when (buffer.getShort(entry).toInt() and 0xFFFF) {
                0x0112 -> orientation = buffer.getShort(entry + 8).toInt() and 0xFFFF
                0x8825 -> location = true
            }
        }
        return Exif(if (orientation in 1..8) orientation else 1, location)
    }

    /** A TIFF block holding nothing but the orientation tag. */
    fun orientationTiff(orientation: Int): ByteArray =
        ByteBuffer.allocate(26).order(ByteOrder.BIG_ENDIAN)
            .put('M'.code.toByte()).put('M'.code.toByte()).putShort(42).putInt(8)
            .putShort(1)
            .putShort(0x0112).putShort(3).putInt(1).putShort(orientation.toShort()).putShort(0)
            .putInt(0).array()

    private fun jpeg(d: ByteArray): Result {
        val body = ByteArrayOutputStream(d.size)
        val removed = LinkedHashSet<String>()
        var orientation = 1
        var insertAt = 2
        var i = 2
        body.write(d, 0, 2)
        var ended = false
        while (i + 1 < d.size && !ended) {
            if (d[i] != 0xFF.toByte()) throw Malformed("Unexpected data between JPEG segments")
            val marker = u(d, i + 1)
            if (marker == 0xFF) { // fill byte
                i++
                continue
            }
            if (marker == 0xD9) {
                body.write(d, i, 2)
                i += 2
                ended = true
                continue
            }
            if (marker == 0x01 || marker in 0xD0..0xD7) {
                body.write(d, i, 2)
                i += 2
                continue
            }
            val length = (u(d, i + 2) shl 8) or u(d, i + 3)
            val end = i + 2 + length
            if (length < 2 || end > d.size) throw Malformed("The file is truncated or damaged")
            val payload = i + 4
            var keep = true
            when (marker) {
                0xE0 -> {
                    keep = ascii(d, payload, 5) == "JFIF\u0000"
                    if (!keep) removed.add("Embedded thumbnail")
                }
                0xE1 -> {
                    keep = false
                    if (ascii(d, payload, 6) == "Exif\u0000\u0000") {
                        val exif = readTiff(d, payload + 6, end)
                        orientation = exif.orientation
                        removed.add("EXIF (camera, date and settings)")
                        if (exif.hasLocation) removed.add("GPS location")
                    } else removed.add("XMP")
                }
                0xE2 -> {
                    keep = ascii(d, payload, 12) == "ICC_PROFILE\u0000"
                    if (!keep) removed.add("Extra picture data")
                }
                0xEE -> keep = ascii(d, payload, 5) == "Adobe"
                0xED -> {
                    keep = false
                    removed.add("IPTC / Photoshop data")
                }
                0xFE -> {
                    keep = false
                    removed.add("Comment")
                }
                in 0xE3..0xEF -> {
                    keep = false
                    removed.add("Application data")
                }
            }
            if (keep) {
                body.write(d, i, end - i)
                if (marker == 0xE0) insertAt = body.size()
            }
            i = end
            if (marker == 0xDA) { // compressed data runs until the next real marker
                var j = i
                while (j + 1 < d.size) {
                    if (d[j] == 0xFF.toByte()) {
                        val next = u(d, j + 1)
                        if (next != 0 && next != 0xFF && next !in 0xD0..0xD7) break
                    }
                    j++
                }
                if (j + 1 >= d.size) throw Malformed("The JPEG data ends unexpectedly")
                body.write(d, i, j - i)
                i = j
            }
        }
        if (!ended) throw Malformed("The JPEG data ends unexpectedly")
        if (i < d.size) removed.add("Data appended after the picture")
        var bytes = body.toByteArray()
        if (orientation != 1) {
            val tiff = orientationTiff(orientation)
            val length = 2 + 6 + tiff.size
            val segment = byteArrayOf(0xFF.toByte(), 0xE1.toByte(), (length shr 8).toByte(), length.toByte()) +
                "Exif\u0000\u0000".toByteArray(Charsets.ISO_8859_1) + tiff
            bytes = bytes.copyOfRange(0, insertAt) + segment + bytes.copyOfRange(insertAt, bytes.size)
        }
        return Result(bytes, removed.toList())
    }

    private val PNG_KEEP = setOf(
        "IHDR", "PLTE", "IDAT", "IEND", "tRNS", "gAMA", "cHRM", "sRGB", "iCCP", "sBIT", "bKGD", "pHYs",
        "sPLT", "hIST", "cICP", "acTL", "fcTL", "fdAT",
    )

    private fun pngChunk(type: String, data: ByteArray): ByteArray {
        val name = type.toByteArray(Charsets.ISO_8859_1)
        val crc = CRC32().apply {
            update(name)
            update(data)
        }
        return ByteBuffer.allocate(12 + data.size).putInt(data.size).put(name).put(data).putInt(crc.value.toInt()).array()
    }

    private fun png(d: ByteArray): Result {
        val out = ByteArrayOutputStream(d.size)
        val removed = LinkedHashSet<String>()
        out.write(d, 0, 8)
        var i = 8
        var ended = false
        var orientation = 1
        while (i + 12 <= d.size && !ended) {
            val length = ByteBuffer.wrap(d, i, 4).int
            if (length < 0 || length > d.size - i - 12) throw Malformed("The file is truncated or damaged")
            val type = ascii(d, i + 4, 4)
            if (type == "IEND" && orientation != 1) orientation = 1
            if (type in PNG_KEEP) {
                out.write(d, i, length + 12)
            } else when (type) {
                "tEXt", "zTXt", "iTXt" -> removed.add("Text notes")
                "tIME" -> removed.add("Modification time")
                "eXIf" -> {
                    val exif = readTiff(d, i + 8, i + 8 + length)
                    removed.add("EXIF")
                    if (exif.hasLocation) removed.add("GPS location")
                    if (exif.orientation != 1) out.write(pngChunk("eXIf", orientationTiff(exif.orientation)))
                }
                else -> removed.add("Extra data ($type)")
            }
            ended = type == "IEND"
            i += length + 12
        }
        if (!ended) throw Malformed("The PNG data ends unexpectedly")
        if (i < d.size) removed.add("Data appended after the picture")
        return Result(out.toByteArray(), removed.toList())
    }

    private fun webp(d: ByteArray): Result {
        val chunks = ByteArrayOutputStream(d.size)
        val removed = LinkedHashSet<String>()
        val declared = ByteBuffer.wrap(d, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        val limit = minOf(d.size.toLong(), declared.toLong() + 8).toInt()
        var i = 12
        var orientation = 1
        var flagsAt = -1
        while (i + 8 <= limit) {
            val type = ascii(d, i, 4)
            val length = ByteBuffer.wrap(d, i + 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
            if (length < 0 || length > d.size - i - 8) throw Malformed("The file is truncated or damaged")
            val padded = minOf(length + (length and 1), d.size - i - 8)
            when (type) {
                "EXIF" -> {
                    var from = i + 8
                    if (ascii(d, from, 4) == "Exif") from += 6
                    val exif = readTiff(d, from, i + 8 + length)
                    orientation = exif.orientation
                    removed.add("EXIF")
                    if (exif.hasLocation) removed.add("GPS location")
                }
                "XMP " -> removed.add("XMP")
                "VP8X", "VP8 ", "VP8L", "ALPH", "ANIM", "ANMF", "ICCP" -> {
                    if (type == "VP8X") flagsAt = chunks.size() + 8
                    chunks.write(d, i, 8 + padded)
                    if (padded and 1 == 1) chunks.write(0)
                }
                else -> removed.add("Extra data")
            }
            i += 8 + padded
        }
        if (d.size > limit) removed.add("Data appended after the picture")
        val keepOrientation = orientation != 1 && flagsAt >= 0
        if (keepOrientation) {
            val tiff = orientationTiff(orientation)
            chunks.write("EXIF".toByteArray())
            chunks.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(tiff.size).array())
            chunks.write(tiff)
        }
        val body = chunks.toByteArray()
        if (flagsAt >= 0) {
            var flags = u(body, flagsAt) and 0x0C.inv()
            if (keepOrientation) flags = flags or 0x08
            body[flagsAt] = flags.toByte()
        }
        val header = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(body.size + 4).put("WEBP".toByteArray()).array()
        return Result(header + body, removed.toList())
    }
}
