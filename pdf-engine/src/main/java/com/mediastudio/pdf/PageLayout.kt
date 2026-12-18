package com.mediastudio.pdf

import kotlin.math.max
import kotlin.math.min

/** Sizes are in PDF points (1/72 inch), portrait. FIT_IMAGE makes each page match its image. */
enum class PageSize(val label: String, val width: Float, val height: Float) {
    A4("A4", 595.28f, 841.89f),
    LETTER("Letter", 612f, 792f),
    LEGAL("Legal", 612f, 1008f),
    A3("A3", 841.89f, 1190.55f),
    A5("A5", 419.53f, 595.28f),
    FIT_IMAGE("Fit image", 0f, 0f),
}

enum class Orientation(val label: String) { AUTO("Auto"), PORTRAIT("Portrait"), LANDSCAPE("Landscape") }

enum class FitMode(val label: String) { FIT("Fit"), CROP("Crop to fill") }

data class Placement(val page: PdfRect, val image: PdfRect, val clip: PdfRect?)

object PageLayout {
    private const val IMAGE_PAGE_DPI = 150f

    /** [imageWidth] and [imageHeight] are as displayed (after EXIF rotation). */
    fun place(
        imageWidth: Int, imageHeight: Int, size: PageSize, orientation: Orientation,
        marginMm: Float, fit: FitMode,
    ): Placement {
        require(imageWidth > 0 && imageHeight > 0) { "Empty image" }
        val margin = marginMm.coerceAtLeast(0f) * 72f / 25.4f
        if (size == PageSize.FIT_IMAGE) {
            // Keep pages within the 200 inch limit of the PDF format.
            val natural = 72f / IMAGE_PAGE_DPI
            val scale = min(natural, 14000f / max(imageWidth, imageHeight))
            val w = max(imageWidth * scale, 3f)
            val h = max(imageHeight * scale, 3f)
            val page = PdfRect(0f, 0f, w + 2 * margin, h + 2 * margin)
            return Placement(page, PdfRect(margin, margin, w, h), null)
        }
        val landscape = when (orientation) {
            Orientation.AUTO -> imageWidth > imageHeight
            Orientation.LANDSCAPE -> true
            Orientation.PORTRAIT -> false
        }
        val pw = if (landscape) size.height else size.width
        val ph = if (landscape) size.width else size.height
        val safeMargin = min(margin, min(pw, ph) / 2 - 18f).coerceAtLeast(0f)
        val area = PdfRect(safeMargin, safeMargin, pw - 2 * safeMargin, ph - 2 * safeMargin)
        val sx = area.width / imageWidth
        val sy = area.height / imageHeight
        val scale = if (fit == FitMode.FIT) min(sx, sy) else max(sx, sy)
        val w = imageWidth * scale
        val h = imageHeight * scale
        val image = PdfRect(area.x + (area.width - w) / 2, area.y + (area.height - h) / 2, w, h)
        return Placement(PdfRect(0f, 0f, pw, ph), image, if (fit == FitMode.CROP) area else null)
    }

    /**
     * Matrix that draws stored image data into [r] while applying an EXIF orientation (1..8),
     * so rotated photographs need no re-encoding.
     */
    fun matrix(r: PdfRect, orientation: Int): PdfMatrix {
        // u, v are PDF image coordinates: u to the right, v upward.
        fun map(u: Float, v: Float): Pair<Float, Float> {
            val p = u
            val q = 1 - v // source position measured from the top
            val (s, t) = when (orientation) {
                2 -> (1 - p) to q
                3 -> (1 - p) to (1 - q)
                4 -> p to (1 - q)
                5 -> q to p
                6 -> (1 - q) to p
                7 -> (1 - q) to (1 - p)
                8 -> q to (1 - p)
                else -> p to q
            }
            return (r.x + s * r.width) to (r.y + (1 - t) * r.height)
        }
        val origin = map(0f, 0f)
        val right = map(1f, 0f)
        val up = map(0f, 1f)
        return PdfMatrix(
            right.first - origin.first, right.second - origin.second,
            up.first - origin.first, up.second - origin.second,
            origin.first, origin.second,
        )
    }
}

data class JpegHeader(val width: Int, val height: Int, val components: Int, val precision: Int)

object JpegHeaders {
    /** Reads the frame header. Returns null for anything that cannot be embedded safely. */
    fun read(input: java.io.InputStream): JpegHeader? {
        val data = java.io.DataInputStream(input.buffered())
        return try {
            if (data.readUnsignedShort() != 0xFFD8) return null
            while (true) {
                if (data.readUnsignedByte() != 0xFF) return null
                var marker = data.readUnsignedByte()
                while (marker == 0xFF) marker = data.readUnsignedByte()
                if (marker == 0xD9 || marker == 0xDA) return null
                if (marker == 0x01 || marker in 0xD0..0xD7) continue
                val length = data.readUnsignedShort()
                if (length < 2) return null
                // Baseline, extended and progressive Huffman frames are valid in PDF.
                if (marker in 0xC0..0xC2) {
                    val precision = data.readUnsignedByte()
                    val height = data.readUnsignedShort()
                    val width = data.readUnsignedShort()
                    val components = data.readUnsignedByte()
                    return if (width > 0 && height > 0 && precision == 8 && (components == 1 || components == 3)) {
                        JpegHeader(width, height, components, precision)
                    } else null
                }
                if (marker in 0xC3..0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) return null
                var remaining = length - 2
                while (remaining > 0) {
                    val skipped = data.skipBytes(remaining)
                    if (skipped <= 0) return null
                    remaining -= skipped
                }
            }
            @Suppress("UNREACHABLE_CODE")
            null
        } catch (_: java.io.EOFException) {
            null
        }
    }
}
