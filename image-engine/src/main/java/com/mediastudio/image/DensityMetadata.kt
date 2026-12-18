package com.mediastudio.image

import java.nio.ByteBuffer
import java.util.zip.CRC32
import kotlin.math.roundToInt

/** Writes print-resolution (DPI) metadata into already encoded JPEG or PNG data. */
object DensityMetadata {
    fun jpeg(data: ByteArray, dpi: Int): ByteArray {
        require(data.size > 4 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()) { "Not a JPEG" }
        val d = dpi.coerceIn(1, 65535)
        val hasJfif = data.size > 20 && data[2] == 0xFF.toByte() && data[3] == 0xE0.toByte() &&
            String(data, 6, 4, Charsets.US_ASCII) == "JFIF"
        if (hasJfif) {
            val out = data.copyOf()
            out[13] = 1 // dots per inch
            out[14] = (d shr 8).toByte(); out[15] = d.toByte()
            out[16] = (d shr 8).toByte(); out[17] = d.toByte()
            return out
        }
        val segment = byteArrayOf(
            0xFF.toByte(), 0xE0.toByte(), 0, 16,
            'J'.code.toByte(), 'F'.code.toByte(), 'I'.code.toByte(), 'F'.code.toByte(), 0, 1, 1, 1,
            (d shr 8).toByte(), d.toByte(), (d shr 8).toByte(), d.toByte(), 0, 0,
        )
        return data.copyOfRange(0, 2) + segment + data.copyOfRange(2, data.size)
    }

    fun png(data: ByteArray, dpi: Int): ByteArray {
        require(data.size > 33 && data[1] == 'P'.code.toByte() && data[2] == 'N'.code.toByte()) { "Not a PNG" }
        val perMetre = (dpi.coerceIn(1, 65535) / 0.0254).roundToInt()
        val body = ByteBuffer.allocate(13)
            .put("pHYs".toByteArray(Charsets.US_ASCII)).putInt(perMetre).putInt(perMetre).put(1).array()
        val crc = CRC32().apply { update(body) }.value.toInt()
        val chunk = ByteBuffer.allocate(21).putInt(9).put(body).putInt(crc).array()

        val out = java.io.ByteArrayOutputStream(data.size + chunk.size)
        out.write(data, 0, 8)
        var pos = 8
        while (pos + 12 <= data.size) {
            val length = ByteBuffer.wrap(data, pos, 4).int
            val total = length + 12
            require(length >= 0 && total <= data.size - pos) { "Damaged PNG" }
            val type = String(data, pos + 4, 4, Charsets.US_ASCII)
            if (type != "pHYs") out.write(data, pos, total)
            if (type == "IHDR") out.write(chunk)
            pos += total
        }
        return out.toByteArray()
    }
}
